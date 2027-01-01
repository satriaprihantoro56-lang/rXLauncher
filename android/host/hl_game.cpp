#include "hl_game.h"
#include "hl_fpsprobe.h"
#include "hl_indo_elf.h"
#include "online/hl_online.h"

#if defined(HL_NO_SDL3)
#include "hl_android_native.h"
#define HL_TICKS() hl::native_platform::ticksMs()
#else
#include <SDL3/SDL.h>
#define HL_TICKS() SDL_GetTicks()
#endif

#include "ps2_runtime.h"
#include "ps2_runtime_macros.h"
#include "runtime/hl_vif_dump.h"
#include "runtime/ee_scheduler.h"

#include <algorithm>
#include <array>
#include <utility>
#include <cctype>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <sys/stat.h>
#include <iostream>
#include <string>
#if defined(__ANDROID__)
#include <sys/system_properties.h>
#endif
#include <thread>
#include <unordered_map>
#include <vector>

extern uint64_t (*g_hlFightStart)(uint32_t);

#if defined(HL_WATCH_BUILD)
namespace hl_watch
{
    extern PS2Runtime *g_runtime;
}
#endif
namespace hl_game
{
    std::atomic<int> g_paused{0};
    std::atomic<float> g_cameraXScale{1.0f};
    std::atomic<bool> g_want60{false};
    std::atomic<bool> g_want120{false};
    std::atomic<uint32_t> g_vsync{0u};
    std::atomic<bool> g_unlockAll{false};
    std::atomic<bool> g_textId{true};
    std::atomic<bool> g_appIndo{true};
    std::atomic<bool> g_specialOn{false};
    std::atomic<uint32_t> g_specialMask{0x20u};
    std::atomic<int> g_mashPercent{100};
    std::atomic<bool> g_menuOnline{false};
    std::atomic<int> g_onlineMenu{0};
    std::atomic<int> g_p1CharId{0};
    std::atomic<int> g_p2CharId{0};
    std::atomic<int> g_fightCount{0};
    std::atomic<int> g_lastWinFight{0};
    std::atomic<int> g_lastWinner{0};
    bool (*g_nativeOn)() = nullptr;
    void (*g_liveFight)(bool) = nullptr;
    void (*g_wideCameraOut)(bool) = nullptr;
    void (*g_stretchOut)(bool) = nullptr;
    void (*g_gsDump)(const char *, int) = nullptr;
    std::string g_gsDumpDir;
    std::string g_vifDumpDir;
}

extern PS2Runtime::RecompiledFunction nsun5_btl_table[] __attribute__((weak));
extern const uint32_t nsun5_btl_base __attribute__((weak));
extern const uint32_t nsun5_btl_slots __attribute__((weak));
extern PS2Runtime::RecompiledFunction nsun5_adv_table[] __attribute__((weak));
extern const uint32_t nsun5_adv_base __attribute__((weak));
extern const uint32_t nsun5_adv_slots __attribute__((weak));

namespace
{
    constexpr uint32_t kOverlayBase = 0x6C6D00u;
    constexpr uint32_t kSavePointer = 0x617CF8u;
    constexpr uint32_t kSaveMatrix = 0x38u, kSaveMatrixBytes = 0x8D0u, kSaveRoster = 0x909u, kSaveRosterEnd = 0x970u;
    constexpr uint32_t kSaveTables = 0x990u, kSaveTablesEnd = 0xB6Cu, kSaveProgress = 0xE68u, kSaveProgressMax = 0x6Eu;
    constexpr uint32_t kGfxPointer = 0x617AFCu;
    constexpr uint32_t kCameraMatrices = 0x10DD00u;
    constexpr uint32_t kCameraXScale = 0x274u;
    constexpr uint32_t kCameraList = 0x617ACCu;
    constexpr uint32_t kCameraNext = 0x268u;
    constexpr uint32_t kRoundEndPanel = 0x617D3Cu;

    uint8_t *g_rdram = nullptr;
    PS2Runtime::RecompiledFunction g_cameraOriginal = nullptr;
    int g_divider = 0;

    inline uint32_t read32(uint32_t address)
    {
        uint32_t v;
        std::memcpy(&v, g_rdram + (address & 0x1FFFFFFu), 4);
        return v;
    }
    inline float readf(uint32_t address)
    {
        float v;
        std::memcpy(&v, g_rdram + (address & 0x1FFFFFFu), 4);
        return v;
    }
    inline uint16_t read16(uint32_t address)
    {
        uint16_t v;
        std::memcpy(&v, g_rdram + (address & 0x1FFFFFFu), 2);
        return v;
    }

    uint64_t g_tick = 0u;
    uint64_t g_fighterTick = 0u;
    uint64_t g_ougiTick = 0u;
    uint64_t g_koTick = 0u; // last tick a fighter was seen with no health left

    std::vector<uint64_t> g_fightStarts;
    uint64_t fightStart(uint32_t n)
    {
        return n >= 1u && n <= g_fightStarts.size() ? g_fightStarts[n - 1u] : 0u;
    }
    uint32_t g_p1Fighter = 0u;
    uint32_t g_p2Fighter = 0u;
    bool g_p1Human = false;
    bool g_p2Human = false;
    float g_p1Hp = -1.0f;
    float g_p2Hp = -1.0f;
    bool g_bothAlive = false;
    int g_winnerRecordedFight = 0;

#include "game/fight.inc" // hasil ronde dan awal fight
#include "game/camera.inc" // kamera layar lebar
#include "common/watch.inc" // alat lab HL_WATCH
#include "game/engine_hooks.inc" // hook kamera, malloc, tabel mod, SIF
#include "game/unlock.inc" // buka semua
#include "game/sequence.inc" // jurus rahasia dan tombol QTE
#include "common/call_count.inc" // hitung panggilan fungsi
#include "game/adventure.inc" // overlay Master Mode
#include "game/online_text.inc" // label Online dan bahasa
#include "game/mode_select.inc" // menu pilih mode
#include "game/fps60/fps60.inc" // modul 50/60 FPS native + delta time (F3)
#include "game/diag_fight.inc"
#include "game/input.inc" // pad dan input fighter
#include "common/scene_dump.inc" // rekam adegan untuk debug
#include "game/vsync.inc" // kerja tiap vsync
    void onVsyncChained(PS2Runtime *runtime, uint64_t tick)
    {
        if (g_prevVsync)
            g_prevVsync(runtime, tick);
        onVsync(runtime, tick);
    }

#if defined(HL_JP)
#include "game/japan_camera.inc"
#endif

    struct Install
    {
        Install()
        {
            g_prevVsync = g_hlVsyncHook;
#if defined(HL_JP) // Japan: only the wide camera (every other hook uses European addresses)
            g_hlVsyncHook = &japan::onVsync;
#else
            g_hlVsyncHook = &onVsyncChained;
#endif
        }
    } g_install;
}

int hl_game::overlay()
{
#if defined(HL_JP)
    return 0;
#endif
    if (g_rdram == nullptr || std::memcmp(g_rdram + kOverlayBase, "MWo3", 4) != 0)
        return 0;
    const uint32_t id = read32(kOverlayBase + 4u);
    return id == 1u || id == 2u ? static_cast<int>(id) : 3;
}

int hl_game::divider()
{
#if defined(HL_JP)
    return 2; // kGfxPointer is a European address
#endif
    if (g_rdram == nullptr)
        return 2;
    const uint32_t gfx = read32(kGfxPointer);
    return gfx != 0u ? g_rdram[(gfx + 1u) & 0x1FFFFFFu] : 2;
}

bool hl_game::inFightDeterministic()
{
    if (g_rdram == nullptr || overlay() != 1)
        return false;
    const uint64_t tick = g_tick;
    return (g_fighterTick != 0u && tick - g_fighterTick < 60u) ||
           (g_ougiTick != 0u && tick - g_ougiTick < 60u) ||
           ougiOnScreen();
}

int hl_game::scene()
{
    if (g_rdram == nullptr)
        return 0;
    static int s_scene = 1;
    static uint64_t s_lastOn = 0;
    const uint64_t now = HL_TICKS();
    const int mode = overlay();
    const uint64_t tick = g_tick;
    const bool fighting = mode == 1 && ((g_fighterTick != 0u && tick - g_fighterTick < 150u) || (g_ougiTick != 0u && tick - g_ougiTick < 150u) || ougiOnScreen());
    if (fighting)
    {
        s_scene = 2;
        s_lastOn = now;
    }
    else if (g_nativeOn != nullptr && g_nativeOn() && (mode == 1 || mode == 2))
    {
        s_scene = mode == 1 ? 2 : 3;
        s_lastOn = now;
    }
    else if (s_scene != 1 && (now - s_lastOn > (s_scene == 2 ? 2000u : 8000u) || (s_scene == 2 ? mode != 1 : mode != 2)))
        s_scene = 1;
    static const bool s_talkOff = std::getenv("HL_TALK_OFF") != nullptr;
    if (s_scene == 3 && mode == 2 && !s_talkOff)
    {
        if (g_advTalkOriginal != nullptr && g_advTalkTick != 0u && tick - g_advTalkTick <= 15u)
            return 4;
        if (g_advFreeOriginal != nullptr && tick - g_advFreeTick > 15u &&
            g_advFreeArea.load(std::memory_order_relaxed) == g_area.load(std::memory_order_relaxed))
            return 4;
    }
    return s_scene;
}

int hl_game::menuTap(float nx, float ny)
{
    const uint64_t modeTick = g_modeTextTick.load(std::memory_order_relaxed);
    const bool onModeSelect = g_modeSelectObj.load(std::memory_order_relaxed) != 0u &&
                              modeTick != 0u && (g_tick >= modeTick) && (g_tick - modeTick <= 30u);
    if (!onModeSelect || inFightDeterministic() || overlay() == 2)
        return 0;
    const float xScale = g_cameraXScale.load(std::memory_order_relaxed);
    const float x43 = xScale > 0.01f && xScale < 0.999f ? 0.5f + (nx - 0.5f) / xScale : nx;
    if (x43 >= 0.08f && x43 <= 0.58f)
    {
        if (ny >= 0.16f && ny < 0.37f) return 1;
        if (ny >= 0.37f && ny <= 0.64f) return 2;
        if (ny > 0.64f && ny <= 0.86f) return 3;
    }
    return 0;
}

extern "C" void hl_game_set_divider(int div)
{
    g_divider = div;
}
