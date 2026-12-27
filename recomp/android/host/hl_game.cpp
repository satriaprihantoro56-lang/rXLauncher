#include "hl_game.h"
#include "hl_fpsprobe.h"
#include "hl_textid.h"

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
    std::atomic<uint32_t> g_vsync{0u};
    std::atomic<bool> g_unlockAll{false};
    std::atomic<bool> g_textId{true};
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

    void checkFightWinner(bool roundEndPanel)
    {
        const int curFight = hl_game::g_fightCount.load(std::memory_order_relaxed);
        if (curFight <= 0)
            return;
        if (g_p1Hp > 0.05f && g_p1Hp <= 1.5f && g_p2Hp > 0.05f && g_p2Hp <= 1.5f)
            g_bothAlive = true;
        if (!g_bothAlive || g_winnerRecordedFight == curFight)
            return;
        if (g_p1Hp >= -0.05f && g_p1Hp <= 0.001f && g_p2Hp > 0.001f && g_p2Hp <= 1.5f)
        {
            g_winnerRecordedFight = curFight;
            hl_game::g_lastWinner.store(2, std::memory_order_release);
            hl_game::g_lastWinFight.store(curFight, std::memory_order_release);
            std::fprintf(stderr, "[ranked] fight %d KO: P2 wins (p1Hp=%.4f p2Hp=%.4f)\n", curFight, g_p1Hp, g_p2Hp);
        }
        else if (g_p2Hp >= -0.05f && g_p2Hp <= 0.001f && g_p1Hp > 0.001f && g_p1Hp <= 1.5f)
        {
            g_winnerRecordedFight = curFight;
            hl_game::g_lastWinner.store(1, std::memory_order_release);
            hl_game::g_lastWinFight.store(curFight, std::memory_order_release);
            std::fprintf(stderr, "[ranked] fight %d KO: P1 wins (p1Hp=%.4f p2Hp=%.4f)\n", curFight, g_p1Hp, g_p2Hp);
        }
        else if (roundEndPanel && g_p1Hp >= -0.05f && g_p1Hp <= 1.5f && g_p2Hp >= -0.05f && g_p2Hp <= 1.5f)
        {
            if (g_p1Hp > g_p2Hp + 0.002f)
            {
                g_winnerRecordedFight = curFight;
                hl_game::g_lastWinner.store(1, std::memory_order_release);
                hl_game::g_lastWinFight.store(curFight, std::memory_order_release);
                std::fprintf(stderr, "[ranked] fight %d round-end: P1 wins (p1Hp=%.4f p2Hp=%.4f)\n", curFight, g_p1Hp, g_p2Hp);
            }
            else if (g_p2Hp > g_p1Hp + 0.002f)
            {
                g_winnerRecordedFight = curFight;
                hl_game::g_lastWinner.store(2, std::memory_order_release);
                hl_game::g_lastWinFight.store(curFight, std::memory_order_release);
                std::fprintf(stderr, "[ranked] fight %d round-end: P2 wins (p1Hp=%.4f p2Hp=%.4f)\n", curFight, g_p1Hp, g_p2Hp);
            }
        }
    }

    void noteFightStart()
    {
        static const uint64_t s_gap = std::getenv("HL_FIGHT_GAP") ? std::strtoull(std::getenv("HL_FIGHT_GAP"), nullptr, 10) : 1500u;
        const uint64_t live = g_fighterTick > g_ougiTick ? g_fighterTick : g_ougiTick;
        if (live != 0u && g_tick - live <= s_gap)
            return;
        g_fightStarts.push_back(g_tick);
        g_p1Fighter = 0u;
        g_p2Fighter = 0u;
        g_p1Human = false;
        g_p2Human = false;
        g_p1Hp = -1.0f;
        g_p2Hp = -1.0f;
        g_bothAlive = false;
        hl_game::g_fightCount.store(static_cast<int>(g_fightStarts.size()), std::memory_order_release);
        std::fprintf(stderr, "[route] v%llu fight %zu begins\n", static_cast<unsigned long long>(g_tick), g_fightStarts.size());
    }

    bool ougiOnScreen();
    bool wideCamera()
    {
        // Once a fight is seen, stay wide until the fight overlay or round ends. Pauses, hit stops and
        // Jutsu stop the fighter tick for a while, and the picture must not jump to 4:3 and back.
        static bool s_inFight = false;
        const int mode = hl_game::overlay();
        if (mode != 1 || read32(kRoundEndPanel) != 0u)
        {
            s_inFight = false;
            return mode == 2;
        }
        if ((g_fighterTick != 0u && g_tick - g_fighterTick < 6u) || ougiOnScreen())
            s_inFight = true;
        return s_inFight;
    }

    void cameraScale(uint8_t *rdram, uint32_t camera)
    {
        const bool wide = wideCamera();
        // A loading loop can update cameras without running the per-tick hook: keep both sides equal here,
        // or the picture is narrowed twice (camera and HUD).
        if (hl_game::g_wideCameraOut != nullptr)
            hl_game::g_wideCameraOut(wide);
        const float scale = wide ? hl_game::g_cameraXScale.load(std::memory_order_relaxed) : 1.0f;
        static float s_last = 1.0f;
        if (scale != s_last)
        {
            s_last = scale;
            std::fprintf(stderr, "[cam] v%llu x %.3f\n", static_cast<unsigned long long>(g_tick), scale);
        }
        static const bool s_camLog = std::getenv("HL_CAM_LOG") != nullptr;
        if (s_camLog)
        {
            static int s_n = 0;
            float before;
            std::memcpy(&before, rdram + ((camera + kCameraXScale) & 0x1FFFFFFu), 4);
            if (s_n < 40 && before != scale)
            {
                ++s_n;
                std::fprintf(stderr, "[cam] v%llu camera 0x%x +0x274 was %g, now %g\n", static_cast<unsigned long long>(g_tick), camera, before, scale);
            }
        }
        static uint32_t s_cameras[16];
        static float s_own[16];
        static uint32_t s_count = 0u;
        if (scale != 1.0f)
        {
            bool known = false;
            for (uint32_t i = 0; i < s_count; ++i)
                known = known || s_cameras[i] == camera;
            if (!known && s_count < 16u)
            {
                float own;
                std::memcpy(&own, rdram + ((camera + kCameraXScale) & 0x1FFFFFFu), 4);
                if (!(own >= 0.25f && own <= 4.0f))
                    own = 1.0f;
                s_own[s_count] = own;
                s_cameras[s_count++] = camera;
                if (s_camLog)
                    std::fprintf(stderr, "[cam] v%llu camera 0x%x made wide, its own scale %g\n", static_cast<unsigned long long>(g_tick), camera, own);
            }
            std::memcpy(rdram + ((camera + kCameraXScale) & 0x1FFFFFFu), &scale, 4);
        }
        else if (s_count != 0u)
        {
            const float wide = hl_game::g_cameraXScale.load(std::memory_order_relaxed);
            uint32_t live[64];
            uint32_t liveCount = 0u;
            for (uint32_t c = read32(kCameraList); c != 0u && liveCount < 64u; c = read32(c + kCameraNext))
            {
                if ((c & 3u) != 0u || c < 0x100000u || c >= 0x2000000u)
                    break;
                live[liveCount++] = c;
            }
            uint32_t back = 0u;
            for (uint32_t i = 0; i < s_count; ++i)
            {
                bool isLive = false;
                for (uint32_t j = 0; j < liveCount; ++j)
                    isLive = isLive || live[j] == s_cameras[i];
                if (!isLive)
                    continue;
                uint8_t *field = rdram + ((s_cameras[i] + kCameraXScale) & 0x1FFFFFFu);
                float now;
                std::memcpy(&now, field, 4);
                if (now == wide)
                {
                    std::memcpy(field, &s_own[i], 4);
                    ++back;
                }
            }
            std::fprintf(stderr, "[cam] v%llu %u of %u cameras back to the game's scale (%u cameras live)\n", static_cast<unsigned long long>(g_tick), back,
                         s_count, liveCount);
            s_count = 0u;
        }
    }

#if defined(HL_WATCH_BUILD)
    constexpr uint32_t kHeapFree = 0x1181B0u;
    PS2Runtime::RecompiledFunction g_freeOriginal = nullptr;
    int g_freeCheck = 0;

    void heapFree(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t p = GPR_U32(ctx, 4);
        if (p != 0u)
        {
            const uint32_t h = p - 0x10u;
            auto ok = [](uint32_t a) { return (a & 15u) == 0u && a >= 0x100000u && a < 0x2000000u; };
            const uint32_t before = read32(h), after = read32(h + 4u);
            const bool linked = ok(h) && ok(before) && ok(after) && read32(before + 4u) == h && read32(after) == h;
            if (!linked)
            {
                static int s_count = 0;
                if (s_count++ < 60)
                {
                    const uint32_t sp = GPR_U32(ctx, 29);
                    char calls[256];
                    int n = 0, found = 0;
                    calls[0] = 0;
                    for (uint32_t o = 0; o < 0x200u && found < 10 && n < 200; o += 4u)
                    {
                        const uint32_t w = read32(sp + o);
                        if (w >= 0x100008u && w < 0x3d5760u && (w & 3u) == 0u)
                        {
                            n += std::snprintf(calls + n, sizeof(calls) - n, " sp+%x:%x", o, w);
                            ++found;
                        }
                    }
                    std::fprintf(stderr, "[free] v%llu bad free 0x%08x: header %08x %08x %08x %08x, ra 0x%x, sp 0x%x, thread %d%s; stack%s\n",
                                 static_cast<unsigned long long>(g_tick), p, before, after, read32(h + 8u), read32(h + 12u),
                                 GPR_U32(ctx, 31), sp, runtime->eeScheduler().currentThreadId(), g_freeCheck >= 2 ? " (skipped)" : "", calls);
                }
                if (g_freeCheck >= 2)
                {
                    ctx->pc = GPR_U32(ctx, 31);
                    return;
                }
            }
        }
        g_freeOriginal(rdram, ctx, runtime);
    }

    void stackCalls(uint32_t sp, char *out, size_t size);
    constexpr uint32_t kListFree = 0x18DB30u;
    PS2Runtime::RecompiledFunction g_listFreeOriginal = nullptr;

    void listFree(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t obj = GPR_U32(ctx, 4);
        auto ok = [](uint32_t a) { return a == 0u || ((a & 15u) == 0u && a >= 0x100000u && a < 0x2000000u); };
        static int s_logged = 0;
        if (obj != 0u && ok(obj) && s_logged < 20)
        {
            uint32_t nodes[64];
            int n = 0;
            uint32_t q = read32(obj + 0x14u);
            while (q != 0u && ok(q) && n < 64)
            {
                nodes[n++] = q;
                q = read32(q + 0x9Cu);
            }
            if (q != 0u && n < 64)
            {
                ++s_logged;
                char list[64 * 10 + 1];
                int m = 0;
                list[0] = 0;
                for (int i = 0; i < n && m < static_cast<int>(sizeof(list)) - 10; ++i)
                    m += std::snprintf(list + m, sizeof(list) - m, " %x", nodes[i]);
                char calls[200];
                stackCalls(GPR_U32(ctx, 29), calls, sizeof(calls));
                std::fprintf(stderr, "[listfree] v%llu obj 0x%08x (header %08x %08x %08x %08x): %d nodes%s, then 0x%08x; stack%s\n",
                             static_cast<unsigned long long>(g_tick), obj, read32(obj - 0x10u), read32(obj - 0xCu), read32(obj - 8u),
                             read32(obj - 4u), n, list, q, calls);
                const uint32_t last = n > 0 ? nodes[n - 1] : obj;
                for (uint32_t a = last - 0x10u; a < last + 0xC0u; a += 16u)
                    std::fprintf(stderr, "[listfree]   %08x: %08x %08x %08x %08x\n", a, read32(a), read32(a + 4u), read32(a + 8u), read32(a + 12u));
            }
        }
        g_listFreeOriginal(rdram, ctx, runtime);
    }

    constexpr uint32_t kListAppend = 0x18D410u;
    PS2Runtime::RecompiledFunction g_appendOriginal = nullptr;

    void stackCalls(uint32_t sp, char *out, size_t size)
    {
        int n = 0, found = 0;
        out[0] = 0;
        for (uint32_t o = 0; o < 0x200u && found < 8 && n < static_cast<int>(size) - 24; o += 4u)
        {
            const uint32_t w = read32(sp + o);
            if (w >= 0x100008u && w < 0x3d5760u && (w & 3u) == 0u)
            {
                n += std::snprintf(out + n, size - n, " %x", w);
                ++found;
            }
        }
    }

    void listAppend(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t list = GPR_U32(ctx, 5);
        const uint32_t tail = read32(list + 8u);
        const uint32_t at = read32(tail);
        static int s_logged = 0, s_seen = 0;
        ++s_seen;
        if ((at != 0u || s_seen <= 3) && s_logged < 60)
        {
            ++s_logged;
            char calls[200];
            stackCalls(GPR_U32(ctx, 29), calls, sizeof(calls));
            std::fprintf(stderr, "[list] v%llu append #%d: owner 0x%08x list 0x%08x tail 0x%08x holds 0x%08x%s, ra 0x%x, thread %d; stack%s\n",
                         static_cast<unsigned long long>(g_tick), s_seen, GPR_U32(ctx, 4), list, tail, at, at != 0u ? " (STALE TAIL)" : "",
                         GPR_U32(ctx, 31), runtime->eeScheduler().currentThreadId(), calls);
        }
        g_appendOriginal(rdram, ctx, runtime);
    }
#endif

    PS2Runtime::RecompiledFunction g_camSetOriginal = nullptr;
    void cameraSetScale(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        static int s_n = 0;
        if (s_n < 60)
        {
            ++s_n;
            std::fprintf(stderr, "[camset] v%llu camera 0x%x scale %g ra 0x%x, init called from 0x%x\n", static_cast<unsigned long long>(g_tick),
                         GPR_U32(ctx, 4), ctx->f[12], GPR_U32(ctx, 31), read32(GPR_U32(ctx, 29) + 0x40u));
        }
        g_camSetOriginal(rdram, ctx, runtime);
    }

    PS2Runtime::RecompiledFunction g_mallocOriginal = nullptr;
    void gameMalloc(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t size = GPR_U32(ctx, 4), ra = GPR_U32(ctx, 31);
        const bool pool = ra == 0x118D3Cu || ra == 0x118D58u;
        if (pool)
            SET_GPR_U32(ctx, 4, size + 0x10u);
        g_mallocOriginal(rdram, ctx, runtime);
        if (pool && GPR_U32(ctx, 2) != 0u)
            SET_GPR_U32(ctx, 2, GPR_U32(ctx, 2) + 0x10u);
        static const bool s_log = std::getenv("HL_CAM_LOG") != nullptr;
        static int s_n = 0;
        if (s_log && (s_n++ < 4 || GPR_U32(ctx, 2) != 0u))
            std::fprintf(stderr, "[malloc] v%llu size 0x%x ra 0x%x -> 0x%x\n", static_cast<unsigned long long>(g_tick), size, ra, GPR_U32(ctx, 2));
    }

    constexpr uint32_t kSifSendCmdCall = 0x161E10u, kSifSendCmdOriginal = 0x161CB0u;
    uint32_t g_codeHeader = 0u;
    void modCodeTable()
    {
        if (g_codeHeader == 0u)
        {
            g_codeHeader = 1u;
            const uint32_t jal = read32(kSifSendCmdCall);
            const uint32_t target = (jal & 0x03FFFFFFu) << 2;
            if ((jal >> 26) == 3u && target != kSifSendCmdOriginal && (read32(target) & 0xFFFF0000u) == 0x3C0C0000u &&
                (read32(target + 4u) & 0xFFFF0000u) == 0x358C0000u)
            {
                g_codeHeader = (read32(target) << 16) | (read32(target + 4u) & 0xFFFFu);
                std::fprintf(stderr, "[codes] the mod's code table at 0x%x (engine 0x%x)\n", g_codeHeader, target);
            }
        }
        if (g_codeHeader == 1u)
            return;
        const uint32_t header = read32(g_codeHeader);
        uint32_t entry = (header >> 7) & 0x1FFFFFFu;
        for (uint32_t n = (header & 0x7Fu) + 1u; n != 0u; --n, entry += 8u)
        {
            const uint32_t where = read32(entry), value = read32(entry + 4u);
            uint32_t store = read32(g_codeHeader - (where & 0x7Fu));
            if ((store & 0xFFFF0000u) == 0x10000000u)
                store = read32(g_codeHeader - (where & 0x7Fu) + 4u);
            uint8_t *p = g_rdram + ((where >> 7) & 0x1FFFFFFu);
            switch (store >> 26)
            {
            case 0x28: *p = static_cast<uint8_t>(value); break;
            case 0x29: { const uint16_t v = static_cast<uint16_t>(value); std::memcpy(p, &v, 2); break; }
            case 0x2B: std::memcpy(p, &value, 4); break;
            default: break;
            }
        }
    }
    PS2Runtime::RecompiledFunction g_callRpcOriginal = nullptr, g_bindRpcOriginal = nullptr;
    void sifCallRpc(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        modCodeTable();
        g_callRpcOriginal(rdram, ctx, runtime);
    }
    void sifBindRpc(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        modCodeTable();
        g_bindRpcOriginal(rdram, ctx, runtime);
    }

    void cameraMatrices(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        cameraScale(rdram, GPR_U32(ctx, 4));
        g_cameraOriginal(rdram, ctx, runtime);
    }

    void unlockEverything()
    {
        const uint32_t save = read32(kSavePointer);
        if (save < 0x100000u || save > 0x1F00000u)
            return;
        uint8_t *const state = g_rdram + save;
        if ((state[kSaveMatrix] & 3u) != 3u)
            return;
        std::memset(state + kSaveMatrix, 0xFF, kSaveMatrixBytes);
        std::memset(state + kSaveRoster, 3, 0x968u - kSaveRoster);
        std::memset(state + 0x968u, 0xFF, 8u);
        std::memset(state + 0x970u, 3, 0x20u);
        for (uint32_t i = kSaveTables; i < kSaveTablesEnd; ++i)
            if (state[i] < 3u)
                state[i] = 3u;
        std::memset(state + 0xDF4u, 0xFF, 4u);
        for (uint32_t i = 0x130Cu; i < 0x138Cu; ++i)
            if (state[i] < 3u)
                state[i] = 3u;
        const uint32_t maxRyo = 99999999u;
        std::memcpy(state + 0x34u, &maxRyo, 4);
        uint32_t progress;
        std::memcpy(&progress, state + kSaveProgress, 4);
        if (progress < kSaveProgressMax)
        {
            progress = kSaveProgressMax;
            std::memcpy(state + kSaveProgress, &progress, 4);
        }
        constexpr uint32_t kSaveStoryProgress = 0x1C5Cu;
        uint32_t storyProg;
        std::memcpy(&storyProg, state + kSaveStoryProgress, 4);
        if (storyProg < kSaveProgressMax)
        {
            storyProg = kSaveProgressMax;
            std::memcpy(state + kSaveStoryProgress, &storyProg, 4);
        }
    }

    PS2Runtime::RecompiledFunction g_inputOriginal = nullptr;

    constexpr uint32_t kPadRead = 0x113910u, kFighterInput = 0x21E660u, kSequenceStep = 0x36E690u, kPromptPressed = 0x6C99B0u;
    constexpr uint32_t kPadCurrent = 0x64u, kPadPressed = 0x68u, kPadRepeat = 0x70u;
    constexpr uint32_t kFighterAction = 0x18Eu, kFighterController = 0x24u, kFighterKind = 0x60u, kFighterChakra = 0x70u, kFighterWord = 0x338u;
    constexpr uint32_t kFighterMove = 0xA4Cu, kFighterDispute = 0xB00u;
    constexpr uint32_t kMoveOugi = 0x00F00000u;
    constexpr uint32_t kInChakra = 0x08000000u, kInAttack = 0x40001000u, kInDirections = 0xFFFu;
    constexpr uint32_t kPadFace = 0x00F0u, kPadDirections = 0xF000u, kPadCircle = 0x20u;
    constexpr uint32_t kChakraTap = 5u;

    PS2Runtime::RecompiledFunction g_padOriginal = nullptr;
    uint32_t g_fighters[4] = {};
    uint32_t g_padTapped[2] = {};
    uint32_t g_padAdded[2] = {};
    int g_padCredit[2] = {};
    uint32_t g_padSynthetic[2] = {};
    uint32_t g_padSpecialDown[2] = {};
    uint64_t g_padSpecialTick[2] = {};
    uint64_t g_padDirTick[2] = {};
    int g_testTap = 0;
    int g_testCpu = 0;
    uint64_t g_nextCpu = 0u;

    struct Sequence
    {
        uint32_t fighter;
        int step, length;
        float chakra;
    };
    Sequence g_sequence[4] = {};

    int fighterSlot(uint32_t f)
    {
        for (int i = 0; i < 4; ++i)
        {
            if (g_fighters[i] == f)
                return i;
            if (g_fighters[i] == 0u)
            {
                g_fighters[i] = f;
                g_sequence[i] = Sequence{f, -1, 0, 0.0f};
                return i;
            }
        }
        std::memset(g_fighters, 0, sizeof(g_fighters));
        for (int i = 0; i < 4; ++i)
            g_sequence[i] = Sequence{0u, -1, 0, 0.0f};
        g_fighters[0] = f;
        g_sequence[0] = Sequence{f, -1, 0, 0.0f};
        return 0;
    }

    inline bool validAddress(uint32_t a) { return a >= 0x100000u && a < 0x1F00000u; }

    inline bool humanFighter(uint32_t f) { return ((read16(f + kFighterKind) >> 5) & 0xFu) == 0u; }

    bool ougiOnScreen()
    {
        if (hl_game::overlay() != 1)
            return false;
        if (read32(kRoundEndPanel) != 0u)
            return false;
        const uint64_t live = g_fighterTick > g_ougiTick ? g_fighterTick : g_ougiTick;
        if (live == 0u || g_tick - live > 25u)
            return false;
        for (int i = 0; i < 4; ++i)
        {
            const uint32_t f = g_fighters[i];
            if (!validAddress(f))
                continue;
            if ((read32(f + kFighterDispute) & 0xFF00u) != 0u)
                return true;
            const uint32_t move = read32(f + kFighterMove);
            if (read16(f + kFighterAction) == 8u && validAddress(move) && (read32(move + 0x10u) & kMoveOugi) != 0u)
                return true;
        }
        return false;
    }

    uint32_t attackBit(uint32_t player)
    {
        const uint32_t table = 0x6C5550u + 16u * (player + 1u);
        const uint32_t bit = read16(table + 2u);
        return bit != 0u ? bit : kPadCircle;
    }

    PS2Runtime::RecompiledFunction g_sequenceOriginal = nullptr;
    void sequenceStep(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        static constexpr uint32_t kBits[8] = {0x10u, 0x40u, 0x20u, 0x80u, 0x1000u, 0x4000u, 0x2000u, 0x8000u};
        const uint32_t obj = GPR_U32(ctx, 4);
        const uint32_t gfx = read32(kGfxPointer);
        g_ougiTick = g_tick;
        uint32_t saved[2] = {};
        const bool on = hl_game::g_specialOn.load(std::memory_order_relaxed);
        for (uint32_t p = 0; on && p < 2u; ++p)
        {
            const uint32_t pad = gfx + 0x1Cu + p * 0x78u;
            saved[p] = read32(pad + kPadPressed);
            uint32_t pressed = saved[p] & ~g_padSynthetic[p];
            if (g_padSpecialDown[p] != 0u && rdram[(obj + 0x1Au + p) & 0x1FFFFFFu] == 0u)
            {
                const int16_t at = static_cast<int16_t>(read16(obj + 0x312u + p * 2u));
                const int code = static_cast<int8_t>(rdram[(obj + 0x112u + (p << 8) + static_cast<uint32_t>(at)) & 0x1FFFFFFu]);
                if (at >= 0 && at < 0x100 && code >= 0 && code < 8)
                    pressed = kBits[code];
            }
            std::memcpy(rdram + pad + kPadPressed, &pressed, 4);
        }
        g_sequenceOriginal(rdram, ctx, runtime);
        static const bool s_seqLog = std::getenv("HL_SP_LOG") != nullptr;
        static int s_lastWant[2] = {-2, -2};
        for (uint32_t p = 0; s_seqLog && p < 2u; ++p)
        {
            const int16_t at = static_cast<int16_t>(read16(obj + 0x312u + p * 2u));
            const int code = at >= 0 && at < 0x100 ? static_cast<int8_t>(rdram[(obj + 0x112u + (p << 8) + static_cast<uint32_t>(at)) & 0x1FFFFFFu]) : -1;
            const int want = rdram[(obj + 0x1Au + p) & 0x1FFFFFFu] == 0u ? (at << 4) | (code & 15) : -1;
            if (want != s_lastWant[p])
            {
                s_lastWant[p] = want;
                if (want >= 0 && code >= 0 && code < 8)
                    std::fprintf(stderr, "[sp] v%llu pad %u step %d wants %d\n", static_cast<unsigned long long>(g_tick), p, static_cast<int>(at), code);
            }
        }
        for (uint32_t p = 0; on && p < 2u; ++p)
            std::memcpy(rdram + gfx + 0x1Cu + p * 0x78u + kPadPressed, &saved[p], 4);
    }

    PS2Runtime::RecompiledFunction g_promptOriginal = nullptr;
    void promptPressed(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t obj = GPR_U32(ctx, 4);
        g_ougiTick = g_tick;
        g_promptOriginal(rdram, ctx, runtime);
        const uint32_t pad = read16(obj + 0x28u);
        if (GPR_U32(ctx, 2) == 0u && pad < 2u && g_padSpecialDown[pad] != 0u && rdram[(obj + 0x2Eu) & 0x1FFFFFFu] != 1u && hl_game::g_specialOn.load(std::memory_order_relaxed))
            SET_GPR_U32(ctx, 2, 1u);
    }

    constexpr int kCountMax = 16384;
    PS2Runtime::RecompiledFunction g_countOriginal[kCountMax] = {};
    uint32_t g_countAddress[kCountMax] = {}, g_countCalls[kCountMax] = {};
    int g_countUsed = 0;
    uint32_t g_chgAddress = 0u, g_chgLast = 0u;
    template <int I>
    void countCall(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        ++g_countCalls[I];
        const uint32_t ra = GPR_U32(ctx, 31);
        g_countOriginal[I](rdram, ctx, runtime);
        if (g_chgAddress != 0u)
        {
            uint32_t now;
            std::memcpy(&now, rdram + g_chgAddress, 4);
            if (now != g_chgLast)
            {
                std::fprintf(stderr, "[fnchg] v%llu fn %x (ra %x): %08x -> %08x\n", static_cast<unsigned long long>(g_tick), g_countAddress[I], ra, g_chgLast, now);
                g_chgLast = now;
            }
        }
    }
    template <int... I>
    constexpr std::array<PS2Runtime::RecompiledFunction, sizeof...(I)> countCalls(std::integer_sequence<int, I...>) { return {&countCall<I>...}; }
    void hookCounts()
    {
        static bool s_done = false;
        const char *list = std::getenv("HL_FNCOUNT");
        if (s_done || list == nullptr || &nsun5_adv_table == nullptr)
            return;
        s_done = true;
        static constexpr auto kCalls = countCalls(std::make_integer_sequence<int, kCountMax>{});
        if (const char *c = std::getenv("HL_FNCHG"))
            g_chgAddress = static_cast<uint32_t>(std::strtoul(c, nullptr, 16)) & 0x1FFFFFFu;
        const bool btl = std::strstr(list, "btl") != nullptr && &nsun5_btl_table != nullptr;
        const bool elf = std::strstr(list, "elf") != nullptr;
        if (btl || elf)
        {
            std::unordered_map<PS2Runtime::RecompiledFunction, int> seen;
            auto wrap = [&](PS2Runtime::RecompiledFunction *table, uint32_t base, uint32_t slots) {
                for (uint32_t slot = 0; slot < slots; ++slot)
                    if (table[slot] != nullptr)
                    {
                        auto [it, fresh] = seen.try_emplace(table[slot], g_countUsed);
                        if (fresh)
                        {
                            if (g_countUsed >= kCountMax)
                                break;
                            g_countOriginal[g_countUsed] = table[slot];
                            g_countAddress[g_countUsed] = base + slot * 4u;
                            ++g_countUsed;
                        }
                        table[slot] = kCalls[it->second];
                    }
            };
            if (btl)
                wrap(nsun5_btl_table, nsun5_btl_base, nsun5_btl_slots);
            if (elf)
                wrap(g_ps2RecompiledFunctionTable, g_ps2RecompiledFunctionTableBase, g_ps2RecompiledFunctionTableSlotCount);
            std::fprintf(stderr, "[fn] counting %d functions (%s%s)\n", g_countUsed, btl ? "BTL " : "", elf ? "ELF" : "");
            return;
        }
        if (std::strcmp(list, "all") == 0)
        {
            for (uint32_t slot = 0; slot < nsun5_adv_slots && g_countUsed < kCountMax; ++slot)
                if (nsun5_adv_table[slot] != nullptr)
                {
                    g_countOriginal[g_countUsed] = nsun5_adv_table[slot];
                    g_countAddress[g_countUsed] = nsun5_adv_base + slot * 4u;
                    nsun5_adv_table[slot] = kCalls[g_countUsed];
                    ++g_countUsed;
                }
            list = "";
        }
        for (const char *p = list; *p && g_countUsed < kCountMax;)
        {
            char *e;
            const uint32_t addr = static_cast<uint32_t>(std::strtoul(p, &e, 16));
            p = *e ? e + 1 : e;
            const uint32_t slot = (addr - nsun5_adv_base) >> 2;
            if (addr < nsun5_adv_base || slot >= nsun5_adv_slots || nsun5_adv_table[slot] == nullptr)
            {
                std::fprintf(stderr, "[fn] %x is not an ADV function\n", addr);
                continue;
            }
            g_countOriginal[g_countUsed] = nsun5_adv_table[slot];
            g_countAddress[g_countUsed] = addr;
            nsun5_adv_table[slot] = kCalls[g_countUsed];
            ++g_countUsed;
        }
        std::fprintf(stderr, "[fn] counting %d ADV functions\n", g_countUsed);
    }
    void logCounts(uint64_t tick)
    {
        if (g_countUsed == 0)
            return;
        static uint64_t s_win[4] = {};
        static const bool s_windows = [] {
            const char *w = std::getenv("HL_FNCOUNT_WIN");
            unsigned long long v[4];
            if (w == nullptr || std::sscanf(w, "%llu:%llu,%llu:%llu", &v[0], &v[1], &v[2], &v[3]) != 4)
                return false;
            for (int i = 0; i < 4; ++i)
                s_win[i] = v[i];
            return true;
        }();
        if (s_windows)
        {
            static uint32_t s_a[kCountMax];
            if (tick == s_win[0] || tick == s_win[2])
                std::fill(g_countCalls, g_countCalls + g_countUsed, 0u);
            else if (tick == s_win[1])
                std::copy(g_countCalls, g_countCalls + g_countUsed, s_a);
            else if (tick == s_win[3])
            {
                for (int i = 0; i < g_countUsed; ++i)
                    if ((s_a[i] == 0u) != (g_countCalls[i] == 0u))
                        std::fprintf(stderr, "[fn] only %s %x: %u calls\n", s_a[i] != 0u ? "A" : "B", g_countAddress[i], s_a[i] + g_countCalls[i]);
                std::fprintf(stderr, "[fn] windows done\n");
            }
            return;
        }
        if (tick % 50u != 0u)
            return;
        std::string line;
        for (int i = 0; i < g_countUsed; ++i)
            if (g_countCalls[i] != 0u)
            {
                char item[32];
                std::snprintf(item, sizeof(item), " %x:%u", g_countAddress[i], g_countCalls[i]);
                line += item;
                g_countCalls[i] = 0u;
            }
        std::fprintf(stderr, "[fn] v%llu%s\n", static_cast<unsigned long long>(tick), line.c_str());
    }

    constexpr uint32_t kAdvFree = 0x723970u;
    PS2Runtime::RecompiledFunction g_advFreeOriginal = nullptr;
    uint64_t g_advFreeTick = 0;
    std::atomic<uint32_t> g_area{0u}, g_advFreeArea{~0u};
    void advFree(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        g_advFreeTick = g_tick;
        g_advFreeArea.store(g_area.load(std::memory_order_relaxed), std::memory_order_relaxed);
        g_advFreeOriginal(rdram, ctx, runtime);
    }
    constexpr uint32_t kAdvTalk = 0x7F3F60u;
    PS2Runtime::RecompiledFunction g_advTalkOriginal = nullptr;
    uint64_t g_advTalkTick = 0;
    void advTalk(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        g_advTalkTick = g_tick;
        g_advTalkOriginal(rdram, ctx, runtime);
    }

    void hookAdv(uint32_t address, PS2Runtime::RecompiledFunction &original, PS2Runtime::RecompiledFunction hook)
    {
        if (&nsun5_adv_table == nullptr || original != nullptr || address < nsun5_adv_base)
            return;
        const uint32_t slot = (address - nsun5_adv_base) >> 2;
        if (slot < nsun5_adv_slots && nsun5_adv_table[slot] != nullptr)
        {
            original = nsun5_adv_table[slot];
            nsun5_adv_table[slot] = hook;
        }
    }

    void hookOverlay()
    {
        static bool s_loggedAdv = false;
        hookAdv(kAdvFree, g_advFreeOriginal, advFree);
        hookAdv(kAdvTalk, g_advTalkOriginal, advTalk);
        if (!s_loggedAdv)
        {
            s_loggedAdv = true;
            const bool advLinked = (&nsun5_adv_table != nullptr);
            std::fprintf(stderr, "[overlay] advLinked=%d advBase=0x%x advSlots=%u advFree=%d advTalk=%d btlLinked=%d\n",
                         advLinked ? 1 : 0,
                         advLinked ? nsun5_adv_base : 0u,
                         advLinked ? nsun5_adv_slots : 0u,
                         g_advFreeOriginal != nullptr ? 1 : 0,
                         g_advTalkOriginal != nullptr ? 1 : 0,
                         (&nsun5_btl_table != nullptr) ? 1 : 0);
        }
        if (&nsun5_btl_table == nullptr || g_promptOriginal != nullptr)
            return;
        const uint32_t slot = (kPromptPressed - nsun5_btl_base) >> 2;
        if (slot < nsun5_btl_slots && nsun5_btl_table[slot] != nullptr)
        {
            g_promptOriginal = nsun5_btl_table[slot];
            nsun5_btl_table[slot] = promptPressed;
        }
    }

    constexpr uint32_t kMsBuildList = 0x395CE0u, kMsChoose = 0x395DC0u, kMsUnavailable = 0x395F20u, kModeText = 0x3D1850u, kMenuText = 0x3D18A0u;
    constexpr uint32_t kPlaySound = 0x1DD470u;
    constexpr uint32_t kMsCount = 0x04u, kMsIds = 0x08u, kMsCursor = 0x24u, kMsMax = 7u;
    constexpr uint32_t kOnlineMode = 3u, kUnavailableText = 4u;
    constexpr uint32_t kSoundRefused = 0x3Fu, kSoundChosen = 0x58u;
    constexpr uint32_t kTextOverlay = 0x8F3D00u;
    constexpr uint32_t kOnlineStrings = 0xFE000u, kOnlineStringMax = 0x100u;
    std::atomic<bool> g_menuOnlineEnv{std::getenv("HL_MENU_ONLINE") != nullptr && std::getenv("HL_MENU_ONLINE")[0] == '1'};
    PS2Runtime::RecompiledFunction g_msBuildOriginal = nullptr, g_msChooseOriginal = nullptr, g_msUnavailableOriginal = nullptr, g_modeTextOriginal = nullptr,
                                   g_menuTextOriginal = nullptr, g_playSoundOriginal = nullptr;
    bool g_onlineSound = false;
    uint64_t g_onlineSoundTick = 0u;
    int g_onlineStringsOk = -1;
    std::atomic<uint32_t> g_modeSelectObj{0u};
    std::atomic<uint64_t> g_modeSelectTick{0u};
    std::atomic<uint64_t> g_modeTextTick{0u};

    bool menuOnline()
    {
        return g_menuOnlineEnv.load(std::memory_order_relaxed) || hl_game::g_menuOnline.load(std::memory_order_relaxed);
    }
    int textLanguage()
    {
        if (std::memcmp(g_rdram + kTextOverlay, "MWo3", 4) != 0)
            return 0;
        const uint32_t id = read32(kTextOverlay + 4u);
        return id >= 4u && id <= 8u ? static_cast<int>(id - 4u) : 0;
    }
    // Indonesian text (hl_textid.h). Called a few times a second; switching it off restores the English text.
    void applyTextId(uint8_t *rdram, bool on)
    {
        static hl_textid::State s_text;
        if (on)
            hl_textid::apply(rdram, s_text, kHlTextId, sizeof(kHlTextId) / sizeof(kHlTextId[0]));
        else if (s_text.scanned)
            hl_textid::restore(rdram, s_text, kHlTextId);
    }

    const char *const kOnlineDescription[5] = {
        "<color00FFFF>Naruto Online<WHITE>: fight other players over the internet.",
        "<color00FFFF>Naruto Online<WHITE> : combattez d'autres joueurs sur Internet.",
        "<color00FFFF>Naruto Online<WHITE>: kaempfe gegen andere Spieler im Internet.",
        "<color00FFFF>Naruto Online<WHITE>: sfida altri giocatori su Internet.",
        "<color00FFFF>Naruto Online<WHITE>: lucha contra otros jugadores por Internet.",
    };
    const char *const kOnlineMessage[5] = {
        "<color080860>Naruto Online<BLACK><br>Quick Match, Create Room or Join Room.",
        "<color080860>Naruto Online<BLACK><br>Partie rapide, creer ou rejoindre une salle.",
        "<color080860>Naruto Online<BLACK><br>Schnelles Spiel, Raum erstellen oder beitreten.",
        "<color080860>Naruto Online<BLACK><br>Partita rapida, crea o entra in una stanza.",
        "<color080860>Naruto Online<BLACK><br>Partida rapida, crear o unirse a una sala.",
    };
    uint32_t onlineString(int slot, const char *text)
    {
        const uint32_t at = kOnlineStrings + static_cast<uint32_t>(slot) * kOnlineStringMax;
        if (g_onlineStringsOk < 0)
        {
            const uint8_t *p = g_rdram + kOnlineStrings;
            g_onlineStringsOk = std::all_of(p, p + 2u * kOnlineStringMax, [](uint8_t b) { return b == 0u; }) ? 1 : 0;
            std::fprintf(stderr, "[online] strings at %x: %s\n", kOnlineStrings, g_onlineStringsOk ? "free" : "in use, menu text left alone");
        }
        if (g_onlineStringsOk == 0)
            return 0u;
        const size_t n = std::min(std::strlen(text), static_cast<size_t>(kOnlineStringMax - 1u));
        std::memcpy(g_rdram + at, text, n);
        std::memset(g_rdram + at + n, 0, kOnlineStringMax - n);
        return at;
    }
    uint32_t msEntry(uint32_t menu, uint32_t i) { return read32(menu + kMsIds + i * 4u); }

    struct LabelPiece
    {
        uint16_t band, a, b, r0, r1;
    };
    constexpr uint32_t kLabelOptions = 176u, kLabelCollection = 224u, kLabelEmpty = 320u, kLabelFree = 416u, kLabelRows = 48u;
    constexpr uint32_t kLabelWidth = 256u, kLabelBytes = 256u * 512u;
    constexpr LabelPiece kOnlineLabel[][2] = {
        {{kLabelOptions, 50, 88, 0, 48}, {}},
        {{kLabelCollection, 200, 232, 0, 48}, {}},
        {{kLabelCollection, 86, 100, 0, 48}, {}},
        {{kLabelCollection, 86, 100, 0, 27}, {kLabelCollection, 170, 184, 33, 46}},
        {{kLabelCollection, 200, 232, 0, 48}, {}},
        {{kLabelFree, 217, 248, 0, 48}, {}},
    };
    uint32_t labelTexture()
    {
        static const char kName[] = "TEX_modesel02";
        const uint8_t *ram = g_rdram;
        for (const uint8_t *p = ram + 0x100000u; (p = static_cast<const uint8_t *>(memmem(p, (ram + (32u << 20)) - p, kName, sizeof(kName)))) != nullptr; ++p)
        {
            const uint32_t entry = static_cast<uint32_t>(p - ram);
            if ((entry & 7u) != 0u)
                continue;
            const uint32_t object = read32(entry + 0x2Cu);
            if (object < 0x100000u || object >= (32u << 20) || read32(object) != entry)
                continue;
            const uint32_t upload = read32(object + 0x28u);
            if (upload < 0x100000u || upload >= (32u << 20))
                continue;
            const uint32_t pixels = read32(upload + 4u);
            if (read32(upload + 8u) == kLabelBytes / 16u && pixels >= 0x100000u && pixels + kLabelBytes <= (32u << 20))
                return pixels;
        }
        return 0u;
    }
    void writeOnlineLabel()
    {
        const uint32_t pixels = labelTexture();
        if (pixels == 0u)
        {
            std::fprintf(stderr, "[online] the boards' names (TEX_modesel02) not found: the board stays empty\n");
            return;
        }
        uint8_t *tex = g_rdram + pixels;
        uint8_t *empty = tex + kLabelEmpty * kLabelWidth;
        if (!std::all_of(empty, empty + kLabelRows * kLabelWidth, [](uint8_t b) { return b == 0u; }))
            return;

        auto isShadow = [](uint8_t v) { return v >= 28u && v <= 33u; };

        struct Glyph
        {
            uint8_t px[kLabelRows][kLabelWidth] = {};
            int minU = kLabelWidth;
            int maxU = -1;
            int width() const { return maxU >= minU ? (maxU - minU + 1) : 0; }
        };

        std::array<Glyph, 6> glyphs = {};
        for (size_t li = 0; li < 6; ++li)
        {
            Glyph &g = glyphs[li];
            const auto &letter = kOnlineLabel[li];
            for (size_t pi = 0; pi < 2; ++pi)
            {
                const LabelPiece &piece = letter[pi];
                if (piece.r1 <= piece.r0 || piece.b <= piece.a)
                    continue;
                int pMinU = kLabelWidth, pMaxU = -1;
                for (uint32_t row = piece.r0; row < piece.r1 && row < kLabelRows; ++row)
                {
                    const int shift = static_cast<int>(0.15f * static_cast<float>(row) + 0.5f);
                    const uint8_t *rowSrc = tex + (piece.band + row) * kLabelWidth;
                    for (int c = piece.a; c < piece.b; ++c)
                    {
                        const int sx = c + shift;
                        if (sx < 0 || sx >= static_cast<int>(kLabelWidth))
                            continue;
                        const uint8_t v = rowSrc[sx];
                        if (v == 0u)
                            continue;
                        const int u = c - piece.a;
                        if (u < 0 || u >= static_cast<int>(kLabelWidth))
                            continue;
                        if (pi == 0)
                        {
                            g.px[row][u] = v;
                            if (u < g.minU) g.minU = u;
                            if (u > g.maxU) g.maxU = u;
                        }
                        else
                        {
                            if (u < pMinU) pMinU = u;
                            if (u > pMaxU) pMaxU = u;
                        }
                    }
                }
                if (pi == 1 && pMaxU >= pMinU && g.maxU >= g.minU)
                {
                    const int stemCenter = (g.minU + g.maxU) / 2;
                    const int dotCenter = (pMinU + pMaxU) / 2;
                    const int offset = stemCenter - dotCenter;
                    for (uint32_t row = piece.r0; row < piece.r1 && row < kLabelRows; ++row)
                    {
                        const int shift = static_cast<int>(0.15f * static_cast<float>(row) + 0.5f);
                        const uint8_t *rowSrc = tex + (piece.band + row) * kLabelWidth;
                        for (int c = piece.a; c < piece.b; ++c)
                        {
                            const int sx = c + shift;
                            if (sx < 0 || sx >= static_cast<int>(kLabelWidth))
                                continue;
                            const uint8_t v = rowSrc[sx];
                            if (v == 0u)
                                continue;
                            const int u = (c - piece.a) + offset;
                            if (u >= 0 && u < static_cast<int>(kLabelWidth))
                            {
                                if (g.px[row][u] == 0u || (isShadow(g.px[row][u]) && !isShadow(v)))
                                    g.px[row][u] = v;
                            }
                        }
                    }
                }
            }
        }

        static constexpr int kGap[6] = {-2, -2, -2, -2, -2, 0};
        int totalW = 0;
        for (size_t li = 0; li < 6; ++li)
            totalW += glyphs[li].width() + kGap[li];

        int cursor = (static_cast<int>(kLabelWidth) - totalW) / 2;
        for (size_t li = 0; li < 6; ++li)
        {
            const Glyph &g = glyphs[li];
            const int gw = g.width();
            if (gw <= 0)
                continue;
            for (uint32_t row = 0; row < kLabelRows; ++row)
            {
                const int shift = static_cast<int>(0.15f * static_cast<float>(row) + 0.5f);
                uint8_t *dst = empty + row * kLabelWidth;
                for (int u = g.minU; u <= g.maxU; ++u)
                {
                    const uint8_t v = g.px[row][u];
                    if (v == 0u)
                        continue;
                    const int tx = cursor + (u - g.minU) + shift;
                    if (tx < 0 || tx >= static_cast<int>(kLabelWidth))
                        continue;
                    if (dst[tx] == 0u || (isShadow(dst[tx]) && !isShadow(v)))
                        dst[tx] = v;
                }
            }
            cursor += gw + kGap[li];
        }
        std::fprintf(stderr, "[online] board name (native raw glyphs + tight kerning) written into %x (totalW=%d)\n",
                     pixels, totalW);
    }

    void msBuildList(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t menu = GPR_U32(ctx, 4);
        g_msBuildOriginal(rdram, ctx, runtime);
        g_modeSelectObj.store(menu, std::memory_order_relaxed);
        g_modeSelectTick.store(g_tick, std::memory_order_relaxed);
        if (!menuOnline())
            return;
        const uint32_t count = read32(menu + kMsCount);
        if (count >= kMsMax)
            return;
        uint32_t at = count;
        for (uint32_t i = 0; i < count; ++i)
        {
            if (msEntry(menu, i) == kOnlineMode)
                return;
            if (msEntry(menu, i) == 1u)
                at = i + 1u;
        }
        for (uint32_t i = count; i > at; --i)
        {
            const uint32_t v = msEntry(menu, i - 1u);
            std::memcpy(rdram + ((menu + kMsIds + i * 4u) & 0x1FFFFFFu), &v, 4);
        }
        std::memcpy(rdram + ((menu + kMsIds + at * 4u) & 0x1FFFFFFu), &kOnlineMode, 4);
        const uint32_t n = count + 1u;
        std::memcpy(rdram + ((menu + kMsCount) & 0x1FFFFFFu), &n, 4);
        std::fprintf(stderr, "[online] Mode Select at %x: Naruto Online is entry %u of %u (ids:", menu, at, n);
        for (uint32_t i = 0; i < n; ++i)
            std::fprintf(stderr, " %u", msEntry(menu, i));
        std::fprintf(stderr, ") flags=");
        for (uint32_t i = 0; i < 7u; ++i)
            std::fprintf(stderr, "%d%s", static_cast<int32_t>(read32(0x5DC300u + i * 4u)), i < 6u ? "," : "");
        std::fprintf(stderr, "\n");
        writeOnlineLabel();
    }
    void msChoose(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t menu = GPR_U32(ctx, 4);
        const uint32_t cursor = validAddress(menu) ? read32(menu + kMsCursor) : 0xFFFFFFFFu;
        const uint32_t modeId = cursor < kMsMax ? msEntry(menu, cursor) : 0xFFFFFFFFu;
        if (modeId == 0u)
        {
            const uint32_t slotAddr = (menu + kMsIds + cursor * 4u) & 0x1FFFFFFu;
            const uint32_t freeBattleId = 1u;
            const uint32_t masterModeId = 0u;
            std::memcpy(rdram + slotAddr, &freeBattleId, 4);
            g_msChooseOriginal(rdram, ctx, runtime);
            std::memcpy(rdram + slotAddr, &masterModeId, 4);
            const uint32_t afterGp = read32(0x6119D8u);
            const uint32_t afterState = read32(menu + 0x00u);
            if (afterGp == freeBattleId)
                std::memcpy(rdram + (0x6119D8u & 0x1FFFFFFu), &masterModeId, 4);
            std::fprintf(stderr, "[mm-choose] v%llu Master Mode via Free Battle exit -> state=%u gp=%u->%u objC8=%x\n",
                         static_cast<unsigned long long>(g_tick), afterState, afterGp, read32(0x6119D8u), read32(menu + 0xC8u));
            return;
        }
        g_msChooseOriginal(rdram, ctx, runtime);
    }
    void msUnavailable(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t menu = GPR_U32(ctx, 4);
        const uint32_t cursor = read32(menu + kMsCursor);
        const uint32_t modeId = cursor < kMsMax ? msEntry(menu, cursor) : 0xFFFFFFFFu;
        const bool ours = menuOnline() && GPR_U32(ctx, 5) == 1u && modeId == kOnlineMode;
        if (!ours)
            std::fprintf(stderr, "[online] msUnavailable pass-through cursor=%u modeId=%u arg5=%u\n", cursor, modeId, GPR_U32(ctx, 5));
        if (ours)
        {
            std::fprintf(stderr, "[online] menu chosen (v%llu)\n", static_cast<unsigned long long>(g_tick));
            hl_game::g_onlineMenu.fetch_add(1, std::memory_order_relaxed);
            if (hl_game::g_menuOnline.load(std::memory_order_relaxed))
            {
                const R5900Context saved = *ctx;
                SET_GPR_U32(ctx, 4, kSoundChosen);
                g_playSoundOriginal(rdram, ctx, runtime);
                *ctx = saved;
                return;
            }
            g_onlineSound = true;
            g_onlineSoundTick = g_tick;
        }
        g_msUnavailableOriginal(rdram, ctx, runtime);
        g_onlineSound = false;
    }
    void playSound(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        if (g_onlineSound && g_onlineSoundTick == g_tick && GPR_U32(ctx, 4) == kSoundRefused)
            SET_GPR_U32(ctx, 4, kSoundChosen);
        g_playSoundOriginal(rdram, ctx, runtime);
    }
    void modeText(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        g_modeTextTick.store(g_tick, std::memory_order_relaxed);
        if (menuOnline() && GPR_U32(ctx, 4) == kOnlineMode)
            if (const uint32_t at = onlineString(0, kOnlineDescription[textLanguage()]))
            {
                SET_GPR_U32(ctx, 2, at);
                ctx->pc = GPR_U32(ctx, 31);
                return;
            }
        g_modeTextOriginal(rdram, ctx, runtime);
    }
    void menuText(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        if (menuOnline() && GPR_U32(ctx, 4) == kUnavailableText)
            if (const uint32_t at = onlineString(1, kOnlineMessage[textLanguage()]))
            {
                SET_GPR_U32(ctx, 2, at);
                ctx->pc = GPR_U32(ctx, 31);
                return;
            }
        g_menuTextOriginal(rdram, ctx, runtime);
    }
    void hookModeSelect(PS2Runtime *runtime)
    {
        const std::pair<uint32_t, uint32_t> sign[] = {{0x395CE0u, 0xAC800004u}, {0x395D04u, 0x2463C300u}, {0x395F30u, 0x24020005u},
                                                      {0x3D1870u, 0x2442A810u}, {0x3D18C0u, 0x2442A830u}, {0x1DD470u, 0x27BDFFD0u}};
        for (const auto &[address, word] : sign)
            if (read32(address) != word)
            {
                std::fprintf(stderr, "[online] not the European Mode Select (%x): no Naruto Online in the menu\n", address);
                return;
            }
        const std::pair<uint32_t, std::pair<PS2Runtime::RecompiledFunction *, PS2Runtime::RecompiledFunction>> hooks[] = {
            {kMsBuildList, {&g_msBuildOriginal, msBuildList}}, {kMsChoose, {&g_msChooseOriginal, msChoose}},
            {kMsUnavailable, {&g_msUnavailableOriginal, msUnavailable}},
            {kModeText, {&g_modeTextOriginal, modeText}},      {kMenuText, {&g_menuTextOriginal, menuText}},
            {kPlaySound, {&g_playSoundOriginal, playSound}}};
        for (const auto &[address, hook] : hooks)
            if ((*hook.first = runtime->lookupFunction(address)) != nullptr)
                runtime->registerFunction(address, hook.second);
        std::fprintf(stderr, "[mm-hook] 0x395DC0 hooked=%d\n", g_msChooseOriginal != nullptr ? 1 : 0);
    }

    void padRead(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t pad = GPR_U32(ctx, 4);
        const uint32_t gfx = read32(kGfxPointer);
        const uint32_t index = (pad - gfx - 0x1Cu) / 0x78u;
        const bool known = index < 2u && pad == gfx + 0x1Cu + index * 0x78u;
        if (known && g_padAdded[index] != 0u)
        {
            const uint32_t held = read32(pad + kPadCurrent) & ~g_padAdded[index];
            std::memcpy(rdram + pad + kPadCurrent, &held, 4);
            g_padAdded[index] = 0u;
        }
        g_padOriginal(rdram, ctx, runtime);
        if (!known || !hl_game::g_specialOn.load(std::memory_order_relaxed))
            return;
        const uint32_t mask = hl_game::g_specialMask.load(std::memory_order_relaxed);
        uint32_t pressed = read32(pad + kPadPressed);
        uint32_t current = read32(pad + kPadCurrent);
        static uint64_t s_once = std::getenv("HL_SP_ONCE") ? std::strtoull(std::getenv("HL_SP_ONCE"), nullptr, 10) : 0u;
        if (s_once != 0u && g_tick >= s_once && index == 0u && g_fighters[0] != 0u && read16(g_fighters[0] + kFighterAction) == 0u)
        {
            s_once = 0u;
            pressed |= mask;
            current |= mask;
            g_padAdded[index] |= mask;
            std::memcpy(rdram + pad + kPadPressed, &pressed, 4);
            std::memcpy(rdram + pad + kPadCurrent, &current, 4);
        }
        if (g_testTap > 0 && index == 0u && g_tick >= 5700u && g_tick % static_cast<uint64_t>(g_testTap) < 2u)
        {
            pressed |= mask;
            current |= mask;
            g_padAdded[index] |= mask;
        }
        if ((current & kPadDirections) != 0u)
            g_padDirTick[index] = g_tick;
        const bool tapped = (pressed & mask) != 0u;
        if (tapped)
        {
            g_padTapped[index] = 1u;
            g_padSpecialDown[index] = 1u;
            g_padSpecialTick[index] = g_tick;
        }
        else if (g_padSpecialTick[index] != g_tick)
        {
            g_padTapped[index] = 0u;
            g_padSpecialDown[index] = 0u;
        }
        g_padSynthetic[index] = 0u;
        if (!ougiOnScreen())
        {
            g_padCredit[index] = 0;
            if (g_testTap > 0 && index == 0u)
            {
                std::memcpy(rdram + pad + kPadPressed, &pressed, 4);
                std::memcpy(rdram + pad + kPadCurrent, &current, 4);
            }
            return;
        }
        if (tapped)
            g_padCredit[index] += hl_game::g_mashPercent.load(std::memory_order_relaxed);
        if (g_padCredit[index] >= 100)
        {
            g_padCredit[index] -= 100;
            const uint32_t answer = attackBit(index);
            g_padAdded[index] |= answer & ~current;
            g_padSynthetic[index] = answer & ~pressed;
            pressed |= answer;
            current |= answer;
            const uint32_t repeat = read32(pad + kPadRepeat) | answer;
            std::memcpy(rdram + pad + kPadRepeat, &repeat, 4);
            static const bool s_log = std::getenv("HL_SP_LOG") != nullptr;
            if (s_log)
                std::fprintf(stderr, "[sp] v%llu pad %u answer (credit %d)\n", static_cast<unsigned long long>(g_tick), index, g_padCredit[index]);
        }
        std::memcpy(rdram + pad + kPadPressed, &pressed, 4);
        std::memcpy(rdram + pad + kPadCurrent, &current, 4);
    }

    void special(uint32_t f)
    {
        static const uint32_t kJutsu[] = {kInChakra, kInChakra, 0u, kInAttack, kInAttack, 0u};
        constexpr int kOugiLength = 9;
        const int slot = fighterSlot(f);
        Sequence &q = g_sequence[slot];
        const uint32_t controller = read32(f + kFighterController);
        bool start = false;
        if (validAddress(controller) && humanFighter(f) && hl_game::g_specialOn.load(std::memory_order_relaxed))
        {
            const uint32_t pad = read32(controller + 0x64u);
            const uint32_t gfx = read32(kGfxPointer);
            const uint32_t index = (pad - gfx - 0x1Cu) / 0x78u;
            if (index < 2u && pad == gfx + 0x1Cu + index * 0x78u && g_padTapped[index] != 0u)
            {
                g_padTapped[index] = 0u;
                const uint32_t mask = hl_game::g_specialMask.load(std::memory_order_relaxed);
                const uint32_t action = read16(f + kFighterAction);
                const bool recentDir = g_padDirTick[index] != 0u && (g_tick - g_padDirTick[index] <= 10u);
                const bool plain = mask != kPadCircle || ((read32(pad + kPadCurrent) & kPadDirections) == 0u && !recentDir);
                start = q.step < 0 && (action == 0u || (action == 1u && mask != kPadCircle)) && plain && readf(f + kFighterChakra) >= static_cast<float>(kChakraTap);
            }
        }
        else if (g_testCpu > 0 && !humanFighter(f) && q.step < 0 && g_tick >= g_nextCpu && read16(f + kFighterAction) == 0u && readf(f + kFighterChakra) >= 10.0f)
        {
            g_nextCpu = g_tick + g_testCpu;
            start = true;
        }
        uint32_t word = read32(f + kFighterWord);
        if (start)
        {
            q.step = 0;
            q.length = readf(f + kFighterChakra) >= static_cast<float>(2u * kChakraTap) ? kOugiLength : 6;
            q.chakra = readf(f + kFighterChakra);
            static const bool s_log = std::getenv("HL_SP_LOG") != nullptr;
            if (s_log)
                std::fprintf(stderr, "[sp] v%llu fighter %x %s, chakra %.1f\n", static_cast<unsigned long long>(g_tick), f, q.length != 6 ? "ougi" : "jutsu", q.chakra);
        }
        if (q.step < 0)
            return;
        const uint32_t curAction = read16(f + kFighterAction);
        if ((q.step > 0 && curAction != 0u && curAction != 1u && curAction != 8u) ||
            (q.step == 2 && readf(f + kFighterChakra) >= q.chakra))
        {
            q.step = -1;
            return;
        }
        const int t = q.length - q.step;
        const uint32_t bits = q.length == 6 ? kJutsu[q.step] : (q.step < 2 || (t <= 5 && t >= 4)) ? kInChakra : (t <= 3 && t >= 2) ? kInAttack : 0u;
        word |= bits;
        std::memcpy(g_rdram + f + kFighterWord, &word, 4);
        if (++q.step >= q.length)
            q.step = -1;
    }

    void cpuHealthRoute(uint32_t f)
    {
        struct At
        {
            uint64_t at;
            uint32_t fight;
        };
        static std::vector<At> s_at;
        static size_t s_next = 0;
        static bool s_read = false;
        if (!s_read)
        {
            s_read = true;
            if (const char *v = std::getenv("HL_CPU_HP"))
                for (const char *c = v; *c != 0;)
                {
                    At a{0u, 0u};
                    char *end = nullptr;
                    if (*c == '@')
                    {
                        a.fight = static_cast<uint32_t>(std::strtoul(c + 1, &end, 10));
                        if (*end == '+')
                            a.at = std::strtoull(end + 1, &end, 10);
                    }
                    else
                    {
                        a.at = std::strtoull(c, &end, 10);
                        if (end == c)
                            break;
                    }
                    s_at.push_back(a);
                    c = *end == ',' ? end + 1 : end;
                }
        }
        while (s_next < s_at.size() && s_at[s_next].fight != 0u && fightStart(s_at[s_next].fight + 1u) != 0u)
            ++s_next;
        if (s_next >= s_at.size() || (read32(f + kFighterKind) & 0x1E0u) == 0u)
            return;
        uint64_t due = s_at[s_next].at;
        if (s_at[s_next].fight != 0u)
        {
            const uint64_t start = fightStart(s_at[s_next].fight);
            if (start == 0u)
                return;
            due += start;
        }
        if (g_tick < due)
            return;
        const float hp = 0.0115f;
        std::memcpy(g_rdram + f + 0x6Cu, &hp, 4);
        std::fprintf(stderr, "[route] v%llu CPU fighter 0x%x: health %.4f\n", static_cast<unsigned long long>(g_tick), f, hp);
        ++s_next;
    }

    void fighterInput(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t f = GPR_U32(ctx, 4);
        g_inputOriginal(rdram, ctx, runtime);
        noteFightStart();
        {
            const uint16_t kind = read16(f + kFighterKind);
            const uint32_t cid = read32(f + 0x68u);
            const float hp = readf(f + 0x6Cu);
            const bool isHuman = humanFighter(f);
            int playerIdx = -1;
            if (isHuman)
            {
                const uint32_t ctrl = read32(f + kFighterController);
                const uint32_t gfx = read32(kGfxPointer);
                if (validAddress(ctrl) && validAddress(gfx))
                {
                    const uint32_t pad = read32(ctrl + 0x64u);
                    const uint32_t idx = (pad - gfx - 0x1Cu) / 0x78u;
                    if (idx < 2u && pad == gfx + 0x1Cu + idx * 0x78u)
                        playerIdx = static_cast<int>(idx);
                }
                if (playerIdx < 0)
                    playerIdx = (kind & 1u) == 0u ? 0 : 1;
            }
            else
            {
                const int guess = (kind & 1u) == 0u ? 0 : 1;
                if ((guess == 0 && !g_p1Human) || (guess == 1 && !g_p2Human))
                    playerIdx = guess;
            }
            if (playerIdx == 0)
            {
                if (isHuman)
                    g_p1Human = true;
                g_p1Fighter = f;
                if (cid > 0u && cid < 256u)
                    hl_game::g_p1CharId.store(static_cast<int>(cid), std::memory_order_relaxed);
                g_p1Hp = hp;
            }
            else if (playerIdx == 1)
            {
                if (isHuman)
                    g_p2Human = true;
                g_p2Fighter = f;
                if (cid > 0u && cid < 256u)
                    hl_game::g_p2CharId.store(static_cast<int>(cid), std::memory_order_relaxed);
                g_p2Hp = hp;
            }
            checkFightWinner(false);
        }
        {
            static const bool s_probe = std::getenv("HL_FPSPROBE") != nullptr;
            static hl_fpsprobe::State s_state;
            static uint64_t s_tick = 0u;
            if (s_probe && f == g_p1Fighter && g_tick != s_tick && validAddress(f) && f < 0x1F00000u - hl_fpsprobe::kBytes)
            {
                s_tick = g_tick;
                hl_fpsprobe::sample(s_state, f, g_rdram + f, stderr);
            }
        }
        {
            static const bool s_spLog = std::getenv("HL_SP_LOG") != nullptr;
            if (s_spLog && humanFighter(f) && g_tick % 25u < 2u && g_tick != g_fighterTick)
                std::fprintf(stderr, "[sp] v%llu human fighter 0x%x chakra %.1f action %u move 0x%x\n", static_cast<unsigned long long>(g_tick), f,
                             static_cast<double>(readf(f + kFighterChakra)), read16(f + kFighterAction), read32(f + kFighterMove));
        }
        g_fighterTick = g_tick;
        special(f);
        cpuHealthRoute(f);
        static const uint64_t s_p1At = std::getenv("HL_P1_HP") ? std::strtoull(std::getenv("HL_P1_HP"), nullptr, 10) : 0u;
        static uint32_t s_p1Done[4] = {};
        if (s_p1At != 0u && g_tick >= s_p1At && s_p1Done[0] != f && s_p1Done[1] != f && s_p1Done[3] == 0u)
        {
            for (uint32_t &d : s_p1Done)
                if (d == 0u) { d = f; break; }
            const float hp = std::getenv("HL_P1_HP_VAL") ? static_cast<float>(std::atof(std::getenv("HL_P1_HP_VAL"))) : 0.12f;
            std::memcpy(g_rdram + f + 0x6Cu, &hp, 4);
            std::fprintf(stderr, "[route] v%llu fighter 0x%x (kind %x): health %.2f\n", static_cast<unsigned long long>(g_tick), f, read32(f + kFighterKind), hp);
        }
        static const bool s_trace = std::getenv("HL_FTRACE") != nullptr;
        if (!s_trace)
            return;
        static uint32_t s_f[4];
        static uint32_t s_last[4][8];
        int i = 0;
        for (; i < 4 && s_f[i] != f && s_f[i] != 0u; ++i) {}
        if (i == 4)
            return;
        if (s_f[i] == 0u)
        {
            s_f[i] = f;
            std::fprintf(stderr, "[ft] fighter %d @%x f60 %08x moves %x n %d\n", i, f, read32(f + 0x60u), read32(f + 0xA54u), static_cast<int16_t>(read16(f + 0xA38u)));
            const uint32_t t = read32(f + 0xA54u);
            const int n = static_cast<int16_t>(read16(f + 0xA38u));
            for (int m = 0; t != 0u && m < n && m < 64; ++m)
            {
                const uint32_t e = t + m * 0x54u;
                std::fprintf(stderr, "[ft]  move %d fl %08x %08x nx %d %08x cost %.1f\n", m, read32(e + 0x10u), read32(e + 0x14u), static_cast<int8_t>(g_rdram[e + 0x18u]), read32(e + 0x1Cu), readf(e + 0x20u));
            }
        }
        const uint32_t mv = read32(f + 0xA4Cu);
        const uint32_t v[8] = {read16(f + 0x18Eu), read16(f + 0x190u), read32(f + 0x338u) & 0xFFFFFF00u, read32(f + 0xB00u), mv, read16(f + 0xB08u), static_cast<uint32_t>(readf(f + 0x70u) / 5.0f), read32(f + 0x254u)};
        if (std::memcmp(v, s_last[i], sizeof(v)) != 0)
        {
            const uint32_t gfx = read32(kGfxPointer);
            std::fprintf(stderr, "[ft] v%llu f%d act %x %x in %08x b00 %x b08 %x chakra %.1f 254 %x mv %x fl %08x pad %08x %08x hp %d %d\n", static_cast<unsigned long long>(g_tick), i, v[0], v[1], read32(f + 0x338u), v[3], v[5], readf(f + 0x70u), v[7], mv,
                         mv ? read32(mv + 0x10u) : 0u, read32(gfx + 0x80u), read32(gfx + 0x84u), static_cast<int16_t>(read16(f + 0x324u)), static_cast<int16_t>(read16(f + 0x9F6u)));
            std::memcpy(s_last[i], v, sizeof(v));
        }
    }

    enum class DumpBy { Vsync, FightStart, OugiHuman, OugiCpu };
    struct DumpScene
    {
        const char *name;
        DumpBy by;
        uint64_t at;
        int overlayNeeded;
    };
    const DumpScene kDumpScenes[] = {
        {"logos", DumpBy::Vsync, 1200u, 0},         {"filme", DumpBy::Vsync, 2000u, 0},
        {"titulo", DumpBy::Vsync, 3000u, 0},        {"menu", DumpBy::Vsync, 3800u, 0},
        {"selecao", DumpBy::Vsync, 4700u, 0},       {"luta_inicio", DumpBy::FightStart, 0u, 1},
        {"ougi_jogador", DumpBy::OugiHuman, 0u, 1}, {"ougi_cpu", DumpBy::OugiCpu, 0u, 1},
        {"ko", DumpBy::Vsync, 7880u, 1},            {"winner", DumpBy::Vsync, 8540u, 0},
        {"resultado", DumpBy::Vsync, 8950u, 0},     {"campanha_vila", DumpBy::Vsync, 8150u, 2},
        {"campanha_cortina", DumpBy::Vsync, 9080u, 2},
    };

    struct DumpWanted
    {
        DumpScene scene;
        bool done;
        bool vif;
    };
    std::vector<DumpWanted> g_dumpWanted;
    int g_dumpFrames = 300, g_vifDumpFrames = 300;
    std::string g_dumpDevice;

    void dumpSetup()
    {
        const char *gsList = std::getenv("HL_GS_DUMP");
        const char *vifList = std::getenv("HL_VIF_DUMP");
        if ((gsList == nullptr || gsList[0] == '\0') && (vifList == nullptr || vifList[0] == '\0'))
            return;
        if (const char *f = std::getenv("HL_GS_DUMP_FRAMES"))
            g_dumpFrames = std::max(1, std::atoi(f));
        if (const char *f = std::getenv("HL_VIF_DUMP_FRAMES"))
            g_vifDumpFrames = std::max(1, std::atoi(f));
        if (const char *d = std::getenv("HL_GS_DUMP_DEVICE"); d != nullptr && d[0] != '\0')
            g_dumpDevice = d;
        else
        {
#if defined(__ANDROID__)
            char model[PROP_VALUE_MAX] = {};
            __system_property_get("ro.product.model", model);
#else
            const char model[] = "pc";
#endif
            for (const char *c = model; *c; ++c)
                g_dumpDevice += std::isalnum(static_cast<unsigned char>(*c)) ? static_cast<char>(std::tolower(static_cast<unsigned char>(*c))) : '_';
            if (g_dumpDevice.empty())
                g_dumpDevice = "android";
        }
        for (int vif = 0; vif < 2; ++vif)
        {
            const char *list = vif ? vifList : gsList;
            if (list == nullptr)
                continue;
            std::string text = list;
            size_t pos = 0;
            while (pos <= text.size())
            {
                const size_t comma = std::min(text.find(',', pos), text.size());
                std::string item = text.substr(pos, comma - pos);
                pos = comma + 1;
                if (item.empty())
                    continue;
                uint64_t at = 0u;
                const size_t atSign = item.find('@');
                if (atSign != std::string::npos)
                {
                    at = std::strtoull(item.c_str() + atSign + 1, nullptr, 10);
                    item.resize(atSign);
                }
                bool known = false;
                for (const DumpScene &s : kDumpScenes)
                    if (item == s.name)
                    {
                        DumpWanted w{s, false, vif != 0};
                        if (at != 0u)
                        {
                            w.scene.by = DumpBy::Vsync;
                            w.scene.at = at;
                        }
                        g_dumpWanted.push_back(w);
                        known = true;
                    }
                if (!known)
                    std::fprintf(stderr, "[gsdump] unknown scene '%s'\n", item.c_str());
            }
        }
        std::fprintf(stderr, "[gsdump] %zu scenes (GS %d vsyncs each into %s, VIF %d into %s), device %s\n", g_dumpWanted.size(), g_dumpFrames,
                     hl_game::g_gsDumpDir.c_str(), g_vifDumpFrames, hl_game::g_vifDumpDir.c_str(), g_dumpDevice.c_str());
    }

    int ougiBy()
    {
        int who = 0;
        for (int i = 0; i < 4; ++i)
        {
            const uint32_t f = g_fighters[i];
            if (!validAddress(f))
                continue;
            const uint32_t move = read32(f + kFighterMove);
            if (read16(f + kFighterAction) == 8u && validAddress(move) && (read32(move + 0x10u) & kMoveOugi) != 0u)
                who |= humanFighter(f) ? 1 : 2;
        }
        return who;
    }

    void dumpTick(uint64_t tick)
    {
        if (g_dumpWanted.empty())
            return;
        const int mode = hl_game::overlay();
        const int ougi = mode == 1 ? ougiBy() : 0;
        const bool fighting = mode == 1 && g_fighterTick != 0u && tick - g_fighterTick < 2u;
        for (DumpWanted &w : g_dumpWanted)
        {
            if (w.done)
                continue;
            bool now = false;
            switch (w.scene.by)
            {
            case DumpBy::Vsync: now = tick >= w.scene.at; break;
            case DumpBy::FightStart: now = fighting; break;
            case DumpBy::OugiHuman: now = (ougi & 1) != 0; break;
            case DumpBy::OugiCpu: now = (ougi & 2) != 0; break;
            }
            if (!now)
                continue;
            w.done = true;
            if (w.scene.overlayNeeded != 0 && mode != w.scene.overlayNeeded)
            {
                std::fprintf(stderr, "[gsdump] v%llu %s skipped: overlay %d, not %d (another route?)\n", static_cast<unsigned long long>(tick), w.scene.name, mode,
                             w.scene.overlayNeeded);
                continue;
            }
            if (w.vif)
            {
                const std::string base = hl_game::g_vifDumpDir + "/" + g_dumpDevice + "_" + w.scene.name;
                std::fprintf(stderr, "[vifdump] v%llu %s (%s) overlay %d scene %d -> %s.vif/.gif, %d vsyncs\n", static_cast<unsigned long long>(tick),
                             w.scene.name, w.scene.by == DumpBy::Vsync ? "route vsync" : "detector", mode, hl_game::scene(), base.c_str(), g_vifDumpFrames);
                hl_vifdump::start(base.c_str(), w.scene.name, g_dumpDevice.c_str(), tick, g_vifDumpFrames);
                continue;
            }
            const std::string base = hl_game::g_gsDumpDir + "/" + g_dumpDevice + "_" + w.scene.name;
            std::fprintf(stderr, "[gsdump] v%llu %s (%s) overlay %d scene %d -> %s.gs.zst, %d vsyncs\n", static_cast<unsigned long long>(tick), w.scene.name,
                         w.scene.by == DumpBy::Vsync ? "route vsync" : "detector", mode, hl_game::scene(), base.c_str(), g_dumpFrames);
            if (hl_game::g_gsDump != nullptr)
                hl_game::g_gsDump(base.c_str(), g_dumpFrames);
            else
                std::fprintf(stderr, "[gsdump] libnsun5port has no Nsun5Gsx_GsDump: nothing recorded\n");
        }
    }

    PS2Runtime::RecompiledFunction g_dmaKickOriginal = nullptr, g_dmaHandlerOriginal = nullptr, g_dmaPacketOriginal = nullptr;
    int g_dmahLines = 0;
    uint64_t g_dmahFrom = 0;
    bool dmahLog() { return g_tick >= g_dmahFrom && g_dmahLines++ < 400; }
    uint32_t dmahFlag(R5900Context *ctx) { return g_rdram[(GPR_U32(ctx, 28) - 0x3F0u) & 0x1FFFFFFu]; }
    void dmaKick(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t obj = GPR_U32(ctx, 4);
        g_dmaKickOriginal(rdram, ctx, runtime);
        if (dmahLog())
            std::fprintf(stderr, "[dmah] v%llu kick obj %x list %x flag %u CHCR %08x MADR %08x TADR %08x\n", static_cast<unsigned long long>(g_tick), obj,
                         read32(obj + 0x1D0u), dmahFlag(ctx), runtime->memory().readIORegister(0x10009000u), runtime->memory().readIORegister(0x10009010u),
                         runtime->memory().readIORegister(0x10009030u));
    }
    void dmaHandler(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        auto &m = runtime->memory();
        const uint32_t chcr = m.readIORegister(0x10009000u), madr = m.readIORegister(0x10009010u), tadr = m.readIORegister(0x10009030u),
                       asr0 = m.readIORegister(0x10009040u), stat = m.readIORegister(0x1000E010u);
        g_dmaHandlerOriginal(rdram, ctx, runtime);
        if (dmahLog())
            std::fprintf(stderr, "[dmah] v%llu handler CHCR %08x MADR %08x TADR %08x ASR0 %08x STAT %08x -> v0 %d flag %u, now CHCR %08x\n",
                         static_cast<unsigned long long>(g_tick), chcr, madr, tadr, asr0, stat, static_cast<int>(GPR_U32(ctx, 2)), dmahFlag(ctx),
                         m.readIORegister(0x10009000u));
    }
    void dmaPacket(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t pkt = GPR_U32(ctx, 4), asp = GPR_U32(ctx, 6);
        const uint32_t w0 = read32(pkt), w1 = read32(pkt + 4u), w2 = read32(pkt + 8u), w3 = read32(pkt + 12u), cb = read32(pkt + 0x18u);
        g_dmaPacketOriginal(rdram, ctx, runtime);
        if (dmahLog())
            std::fprintf(stderr, "[dmah] v%llu packet %x tag %08x %08x %08x %08x cb %x asp %u -> v0 %d\n", static_cast<unsigned long long>(g_tick), pkt, w0, w1,
                         w2, w3, cb, asp, static_cast<int>(GPR_U32(ctx, 2)));
    }

    void onVsync(PS2Runtime *runtime, uint64_t tick)
    {
        if (g_rdram == nullptr)
        {
            dumpSetup();
            g_rdram = runtime->memory().getRDRAM();
#if defined(HL_WATCH_BUILD)
            hl_watch::g_runtime = runtime;
#endif
            g_cameraOriginal = runtime->lookupFunction(kCameraMatrices);
            if (g_cameraOriginal != nullptr)
                runtime->registerFunction(kCameraMatrices, cameraMatrices);
            if (std::getenv("HL_CAM_LOG") != nullptr && (g_camSetOriginal = runtime->lookupFunction(0x10EED0u)) != nullptr)
                runtime->registerFunction(0x10EED0u, cameraSetScale);
            if (const char *dmah = std::getenv("HL_DMAH_LOG"))
            {
                g_dmahFrom = std::strtoull(dmah, nullptr, 10);
                if ((g_dmaKickOriginal = runtime->lookupFunction(0x107A20u)) != nullptr)
                    runtime->registerFunction(0x107A20u, dmaKick);
                if ((g_dmaHandlerOriginal = runtime->lookupFunction(0x108D10u)) != nullptr)
                    runtime->registerFunction(0x108D10u, dmaHandler);
                if ((g_dmaPacketOriginal = runtime->lookupFunction(0x108F00u)) != nullptr)
                    runtime->registerFunction(0x108F00u, dmaPacket);
            }
            if ((g_mallocOriginal = runtime->lookupFunction(0x17A610u)) != nullptr)
                runtime->registerFunction(0x17A610u, gameMalloc);
            if ((g_callRpcOriginal = runtime->lookupFunction(0x1629E8u)) != nullptr)
                runtime->registerFunction(0x1629E8u, sifCallRpc);
            if ((g_bindRpcOriginal = runtime->lookupFunction(0x162808u)) != nullptr)
                runtime->registerFunction(0x162808u, sifBindRpc);
            g_inputOriginal = runtime->lookupFunction(kFighterInput);
            ::g_hlFightStart = &fightStart;
            if (g_inputOriginal != nullptr)
                runtime->registerFunction(kFighterInput, fighterInput);
            g_sequenceOriginal = runtime->lookupFunction(kSequenceStep);
            if (g_sequenceOriginal != nullptr)
                runtime->registerFunction(kSequenceStep, sequenceStep);
            hookModeSelect(runtime);
            hookOverlay();
            hookCounts();
#if defined(HL_WATCH_BUILD)
            if (const char *f = std::getenv("HL_FREECHECK"))
                g_freeCheck = std::atoi(f);
            const char *listCheck = std::getenv("HL_LISTCHECK");
            if (listCheck != nullptr && listCheck[0] == '2' && (g_listFreeOriginal = runtime->lookupFunction(kListFree)) != nullptr)
            {
                runtime->registerFunction(kListFree, listFree);
                std::fprintf(stderr, "[listfree] checking the lists 0x18DB30 frees\n");
            }
            else if (listCheck != nullptr && (g_appendOriginal = runtime->lookupFunction(kListAppend)) != nullptr)
            {
                runtime->registerFunction(kListAppend, listAppend);
                std::fprintf(stderr, "[list] checking the appends of 0x18D410\n");
            }
            if (g_freeCheck > 0 && (g_freeOriginal = runtime->lookupFunction(kHeapFree)) != nullptr)
            {
                runtime->registerFunction(kHeapFree, heapFree);
                std::fprintf(stderr, "[free] checking the game's frees (0x1181B0)%s\n", g_freeCheck >= 2 ? ", skipping the bad ones" : "");
            }
#endif
            g_padOriginal = runtime->lookupFunction(kPadRead);
            if (g_padOriginal != nullptr)
                runtime->registerFunction(kPadRead, padRead);
            if (const char *t = std::getenv("HL_SP_TAP"))
                g_testTap = std::atoi(t);
            if (const char *t = std::getenv("HL_SP_CPU"))
                g_testCpu = std::atoi(t);
            if (const char *w = std::getenv("HL_CAM_X"))
                hl_game::g_cameraXScale = static_cast<float>(std::atof(w));
        }
        g_tick = tick;
        hl_game::g_vsync.store(static_cast<uint32_t>(tick), std::memory_order_relaxed);
        {
            static bool s_nativeWas = false;
            const bool on = hl_game::g_nativeOn != nullptr && hl_game::g_nativeOn();
            if (on && !s_nativeWas)
                g_area.fetch_add(1u, std::memory_order_relaxed);
            s_nativeWas = on;
        }
        logCounts(tick);
        dumpTick(tick);
        static const bool s_privLog = std::getenv("HL_PRIV_LOG") != nullptr;
        if (s_privLog)
        {
            const GSRegisters &r = runtime->memory().gs();
            const uint64_t now[7] = {r.pmode, r.smode2, r.dispfb1, r.display1, r.dispfb2, r.display2, r.bgcolor};
            static uint64_t s_last[7] = {~0ull, ~0ull, ~0ull, ~0ull, ~0ull, ~0ull, ~0ull};
            if (std::memcmp(now, s_last, sizeof(now)) != 0)
            {
                std::fprintf(stderr, "[priv] v%llu pmode %llx smode2 %llx dispfb1 %llx display1 %llx dispfb2 %llx display2 %llx bgcolor %llx\n",
                             static_cast<unsigned long long>(tick), static_cast<unsigned long long>(now[0]), static_cast<unsigned long long>(now[1]),
                             static_cast<unsigned long long>(now[2]), static_cast<unsigned long long>(now[3]), static_cast<unsigned long long>(now[4]),
                             static_cast<unsigned long long>(now[5]), static_cast<unsigned long long>(now[6]));
                std::memcpy(s_last, now, sizeof(now));
            }
        }
        if (tick % 5u == 0u)
            applyTextId(g_rdram, hl_game::g_textId.load(std::memory_order_relaxed));
        if (hl_game::g_unlockAll.load(std::memory_order_relaxed) && tick % 50u == 0u)
            unlockEverything();
        {
            static std::vector<uint64_t> s_ramAt = [] {
                std::vector<uint64_t> at;
                if (const char *v = std::getenv("HL_RAM_DUMP"))
                    for (const char *p = v; *p;)
                    {
                        char *e;
                        at.push_back(std::strtoull(p, &e, 10));
                        p = *e ? e + 1 : e;
                    }
                return at;
            }();
            static std::vector<std::pair<uint32_t, uint32_t>> s_watch = [] {
                std::vector<std::pair<uint32_t, uint32_t>> w;
                if (const char *v = std::getenv("HL_WATCH"))
                    for (const char *p = v; *p;)
                    {
                        char *e;
                        w.emplace_back(static_cast<uint32_t>(std::strtoul(p, &e, 16)), 0xDEADBEEFu);
                        p = *e ? e + 1 : e;
                    }
                return w;
            }();
            static std::vector<std::pair<uint32_t, uint32_t>> s_poke = [] {
                std::vector<std::pair<uint32_t, uint32_t>> w;
                if (const char *v = std::getenv("HL_POKE"))
                    for (const char *p = v; *p;)
                    {
                        char *e;
                        const uint32_t a = static_cast<uint32_t>(std::strtoul(p, &e, 16));
                        const uint32_t x = *e == '=' ? static_cast<uint32_t>(std::strtoul(e + 1, &e, 16)) : 0u;
                        w.emplace_back(a & 0x1FFFFFCu, x);
                        p = *e ? e + 1 : e;
                    }
                return w;
            }();
            for (const auto &[addr, value] : s_poke)
                std::memcpy(g_rdram + addr, &value, 4);
            for (auto &[addr, last] : s_watch)
                if (const uint32_t now = read32(addr); now != last)
                {
                    std::fprintf(stderr, "[watch] v%llu %07x %08x -> %08x (overlay %d)\n", static_cast<unsigned long long>(tick), addr, last, now, hl_game::overlay());
                    last = now;
                }
            for (uint64_t &at : s_ramAt)
                if (at != 0u && tick >= at)
                {
                    const char *dir = std::getenv("HL_RAM_DUMP_DIR");
                    const std::string base = std::string(dir ? dir : "/sdcard/Android/data/nsun5.port/files") + "/ramdumps";
                    ::mkdir(base.c_str(), 0775);
                    const std::string name = base + "/ram_" + std::to_string(tick) + ".bin";
                    if (FILE *f = std::fopen(name.c_str(), "wb"))
                    {
                        std::fwrite(g_rdram, 1, 32u << 20, f);
                        std::fclose(f);
                    }
                    std::fprintf(stderr, "[ram] v%llu %s\n", static_cast<unsigned long long>(tick), name.c_str());
                    at = 0u;
                }
        }
        if (hl_game::overlay() == 1 && g_bothAlive)
        {
            const int curFight = hl_game::g_fightCount.load(std::memory_order_relaxed);
            const bool roundEnd = read32(kRoundEndPanel) != 0u;
            if (curFight > 0 && g_winnerRecordedFight != curFight &&
                ((g_fighterTick != 0u && tick - g_fighterTick < 150u) || ougiOnScreen() || roundEnd))
            {
                if (validAddress(g_p1Fighter))
                {
                    const float hp1 = readf(g_p1Fighter + 0x6Cu);
                    if (hp1 >= -0.05f && hp1 <= 1.5f)
                        g_p1Hp = hp1;
                }
                if (validAddress(g_p2Fighter))
                {
                    const float hp2 = readf(g_p2Fighter + 0x6Cu);
                    if (hp2 >= -0.05f && hp2 <= 1.5f)
                        g_p2Hp = hp2;
                }
                checkFightWinner(roundEnd);
            }
        }
        if (hl_game::g_wideCameraOut != nullptr)
            hl_game::g_wideCameraOut(wideCamera());
        if (hl_game::g_liveFight != nullptr)
            hl_game::g_liveFight(hl_game::overlay() == 1 && g_fighterTick != 0u && tick - g_fighterTick <= 30u && !ougiOnScreen());
        static const bool s_spLog = std::getenv("HL_SP_LOG") != nullptr;
        if (s_spLog && tick % 50u == 0u && hl_game::overlay() == 1)
            std::fprintf(stderr, "[sp] v%llu ages: fighter %lld ougi %lld, on screen %d, scene %d\n", static_cast<unsigned long long>(tick),
                         g_fighterTick ? static_cast<long long>(tick - g_fighterTick) : -1ll, g_ougiTick ? static_cast<long long>(tick - g_ougiTick) : -1ll,
                         ougiOnScreen() ? 1 : 0, hl_game::scene());
        const uint32_t gfx = read32(kGfxPointer);
        if (gfx != 0u)
        {
            static const uint64_t s_divFrom = std::getenv("HL_GFX_DIV_FROM") ? std::strtoull(std::getenv("HL_GFX_DIV_FROM"), nullptr, 10) : 0u;
            static const bool s_logic50 = std::getenv("HL_LOGIC50") != nullptr && std::atoi(std::getenv("HL_LOGIC50")) != 0;
            if (s_logic50 && hl_game::overlay() == 1 && tick >= s_divFrom)
                g_rdram[(gfx + 1u) & 0x1FFFFFFu] = 1u;
            else if (g_divider > 0 && tick >= s_divFrom)
                g_rdram[(gfx + 1u) & 0x1FFFFFFu] = static_cast<uint8_t>(g_divider);
            static int s_lastOvl = -1;
            const int curOvl = hl_game::overlay();
            if (curOvl != s_lastOvl)
            {
                s_lastOvl = curOvl;
                std::fprintf(stderr, "[hl_game] v%llu overlay changed -> %d (raw id=%u)\n", static_cast<unsigned long long>(tick), curOvl,
                             std::memcmp(g_rdram + kOverlayBase, "MWo3", 4) == 0 ? read32(kOverlayBase + 4u) : 0u);
            }
            if (tick % 500u == 0u)
                std::fprintf(stderr, "[hl_game] v%llu gfx divider %u overlay %u\n", static_cast<unsigned long long>(tick), g_rdram[(gfx + 1u) & 0x1FFFFFFu], curOvl);
            const uint32_t msMenu = g_modeSelectObj.load(std::memory_order_relaxed);
            if (msMenu != 0u && validAddress(msMenu))
            {
                const uint32_t msState = read32(msMenu + 0x00u);
                const uint32_t msCnt = read32(msMenu + kMsCount);
                const uint32_t msCur = read32(msMenu + kMsCursor);
                const uint32_t msId = msCur < kMsMax ? msEntry(msMenu, msCur) : 0xFFFFFFFFu;
                const uint32_t rawId = std::memcmp(g_rdram + kOverlayBase, "MWo3", 4) == 0 ? read32(kOverlayBase + 4u) : 0u;
                static uint32_t s_lastState = 0xDEADBEEFu, s_lastCnt = 0xDEADBEEFu, s_lastCur = 0xDEADBEEFu, s_lastId = 0xDEADBEEFu, s_lastRaw = 0xDEADBEEFu;
                if (msState != s_lastState || msCnt != s_lastCnt || msCur != s_lastCur || msId != s_lastId || rawId != s_lastRaw)
                {
                    s_lastState = msState;
                    s_lastCnt = msCnt;
                    s_lastCur = msCur;
                    s_lastId = msId;
                    s_lastRaw = rawId;
                    std::fprintf(stderr, "[mm-diag] v%llu menu=%x state=%u count=%u cursor=%u modeId=%u ovl=%d rawId=%u\n",
                                 static_cast<unsigned long long>(tick), msMenu, msState, msCnt, msCur, msId, curOvl, rawId);
                }
                static uint64_t s_state6Start = 0u;
                static bool s_state6Dumped = false;
                if (msState == 6u && msId == 0u && curOvl == 1)
                {
                    if (s_state6Start == 0u) s_state6Start = tick;
                    if (!s_state6Dumped && tick - s_state6Start >= 60u)
                    {
                        s_state6Dumped = true;
                        std::fprintf(stderr, "[mm-stall] v%llu state=6 gp=%u msgId=%u obj0=%x obj4=%u obj24=%u objC4=%u objC8=%x\n",
                                     static_cast<unsigned long long>(tick), read32(0x6119D8u), read32(msMenu + 0xC4u),
                                     read32(msMenu), read32(msMenu + 4u), read32(msMenu + 0x24u),
                                     read32(msMenu + 0xC4u), read32(msMenu + 0xC8u));
                    }
                }
                else
                {
                    s_state6Start = 0u;
                    s_state6Dumped = false;
                }
            }
        }
        while (hl_game::g_paused.load(std::memory_order_acquire) != 0)
            std::this_thread::sleep_for(std::chrono::milliseconds(10));
    }

    void (*g_prevVsync)(PS2Runtime *, uint64_t) = nullptr;
    void onVsyncChained(PS2Runtime *runtime, uint64_t tick)
    {
        if (g_prevVsync)
            g_prevVsync(runtime, tick);
        onVsync(runtime, tick);
    }

    struct Install
    {
        Install()
        {
            g_prevVsync = g_hlVsyncHook;
            g_hlVsyncHook = &onVsyncChained;
        }
    } g_install;
}

int hl_game::overlay()
{
    if (g_rdram == nullptr || std::memcmp(g_rdram + kOverlayBase, "MWo3", 4) != 0)
        return 0;
    const uint32_t id = read32(kOverlayBase + 4u);
    return id == 1u || id == 2u ? static_cast<int>(id) : 3;
}

int hl_game::divider()
{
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
