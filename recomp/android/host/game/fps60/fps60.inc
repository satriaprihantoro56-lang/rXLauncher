// Native game-rate FPS control (included by hl_game.cpp so build.yml cache stays untouched).
#include "game/fps60/fps60.h"
#include <chrono>
#include <cmath>
#include <cstdlib>
#include <dlfcn.h>

namespace hl_fps60
{
    namespace
    {
        ::PS2Runtime::RecompiledFunction g_divGetterOrig = nullptr;
        bool g_on = false;       // custom pacing (step 1 or catch-up waitDiv 1) active
        uint8_t g_step = 2u;     // step returned to game logic via 0x105EE0
        uint8_t g_saved = 0u;    // original divider before we changed it
        uint32_t g_fighter = 0u;
        uint64_t g_fighterSeen = 0u; // v2.71: the vsync a fighter last moved
        Governor g_gov60{}; // v2.19: 60 pictures a second, or 30 when the phone cannot keep up
        uint32_t g_meter = 0u;
        double g_meterAt = 0.0;
        std::chrono::steady_clock::time_point g_t0{};

        double nowMs()
        {
            const auto n = std::chrono::steady_clock::now();
            if (g_t0.time_since_epoch().count() == 0)
                g_t0 = n;
            return std::chrono::duration<double, std::milli>(n - g_t0).count();
        }

        void resetGovernors()
        {
            g_gov60 = Governor{};
            g_gov60.limit = 19.0;
        }

        // v2.22: the Raiden-style patch points (recomp/un5fps), when built in. HL_RAIDEN=0 goes back to v2.21.
        void (*raiden())(int, int)
        {
            static const auto f = [] {
                const char *e = std::getenv("HL_RAIDEN");
                return e && e[0] == '0' ? nullptr : reinterpret_cast<void (*)(int, int)>(dlsym(RTLD_DEFAULT, "Nsun5_Un5Fps"));
            }();
            return f;
        }

        // v2.67: the game is NTSC the way NSUN5 PLUS is. FPS 30 = untouched. FPS 60 = two pictures for each of
        // PLUS's one, so the speed factor and the time step are halved.
        ::PS2Runtime::RecompiledFunction g_speedOrig = nullptr;

        void speedHook(uint8_t *rdram, R5900Context *ctx, ::PS2Runtime *runtime)
        {
            const bool ours = ctx->pc == 0x311680u && GPR_U32(ctx, 31) == 0x254CCCu;
            g_speedOrig(rdram, ctx, runtime);
            const bool points = g_on && g_step == 1u && raiden() != nullptr;
            if (ours && !points && g_on && g_step == 1u && ctx->pc == 0x254CCCu)
                ctx->f[0] *= 0.5f;
        }

        void dividerGetterHook(uint8_t *rdram, R5900Context *ctx, ::PS2Runtime *runtime)
        {
            g_divGetterOrig(rdram, ctx, runtime);
            if (g_on)
                SET_GPR_U32(ctx, 2, static_cast<uint32_t>(g_step));
        }

        // The game passes 0.04 s per picture to 0x22f1c0, also in PLUS. Halved at 60.
        ::PS2Runtime::RecompiledFunction g_dtUserOrig = nullptr;

        void dtUserHook(uint8_t *rdram, R5900Context *ctx, ::PS2Runtime *runtime)
        {
            // Only on entry: the runtime can re-enter this function to resume it.
            if (ctx->pc == 0x22F1C0u && g_on && g_step == 1u && std::fabs(ctx->f[13] - 0.04f) < 0.00001f)
                ctx->f[13] = 0.02f;
            g_dtUserOrig(rdram, ctx, runtime);
        }
    }

    bool enabled()
    {
        // Menu "FPS 60" (30 = the game as it was). Never online: both sides must run the same steps.
        return hl_game::g_want60.load(std::memory_order_relaxed) && !hl_online::active();
    }

    void installHooks(::PS2Runtime *runtime)
    {
        if (runtime == nullptr || g_divGetterOrig != nullptr)
            return;
        g_divGetterOrig = runtime->lookupFunction(0x105EE0u);
        if (g_divGetterOrig != nullptr)
            runtime->registerFunction(0x105EE0u, dividerGetterHook);
        g_dtUserOrig = runtime->lookupFunction(0x22F1C0u);
        if (g_dtUserOrig != nullptr)
            runtime->registerFunction(0x22F1C0u, dtUserHook);
        g_speedOrig = runtime->lookupFunction(0x311680u);
        if (g_speedOrig != nullptr)
            runtime->registerFunction(0x311680u, speedHook);
        resetGovernors();
        std::fprintf(stderr, "[fps60] v2.67 NTSC (menu60=%d), hook 0x105EE0 %s, speed %s\n", enabled() ? 1 : 0,
                     g_divGetterOrig ? "terpasang" : "GAGAL", g_speedOrig ? "terpasang" : "GAGAL");
    }

    void onVsync(uint8_t *rdram, uint32_t gfxPtr, int overlay, uint64_t tick, uint64_t divFrom, int envDivider, ::PS2Runtime *runtime, bool live, bool adventure)
    {
        (void)runtime;
        (void)live;
        (void)adventure;
        if (rdram == nullptr || gfxPtr == 0u)
            return;
        uint8_t &divider = rdram[(gfxPtr + 1u) & 0x1FFFFFFu];
        if (envDivider > 0)
        {
            if (tick >= divFrom)
                divider = static_cast<uint8_t>(envDivider);
            return;
        }
        // v2.78: FPS 60 is a native game-rate mode across every offline screen, not only
        // battle/adventure. This is important for menus, login and FMV transitions too.
        // The NTSC conversion is already applied to the game image; step=1 plus the speed/dt
        // hooks below keeps the simulation at real time. Online is excluded by enabled().
        const bool want60 = enabled();
        if (!want60)
        {
            if (raiden())
                raiden()(0, 1);
            resetGovernors();
            if (g_on)
            {
                divider = g_saved ? g_saved : 2u;
                g_on = false;
                g_step = 2u;
            }
            return;
        }
        // Reset the fight governor after leaving the battle overlay. A slow previous fight
        // must not leave the next menu/login/intro or the next fight permanently at 30.
        static int s_lastOverlay = -1;
        if (overlay != s_lastOverlay)
        {
            if (overlay != 1)
                resetGovernors();
            s_lastOverlay = overlay;
        }
        // FPS 60: one game picture per NTSC vblank on all offline overlays.
        // Keep native 60 selected in every offline overlay. A slow renderer can miss a
        // presentation deadline; it must not change the game's simulation step to 30.
        const bool full = useNative60Step(want60, overlay, true);
        if (!g_on)
            g_saved = divider;
        g_on = true;
        g_step = full ? 1u : 2u;
        divider = g_step;
        {
            static uint8_t s_last = 0u;
            static uint32_t s_lines = 0u;
            if (g_step != s_last && s_lines < 80u)
            {
                s_last = g_step;
                ++s_lines;
                std::fprintf(stderr, "[fps60] v%llu native=%d gambar/dtk overlay=%d petarung=%s mode=%s\n",
                             static_cast<unsigned long long>(tick), g_step == 1u ? 60 : 30, overlay,
                             tick > g_fighterSeen + 120u ? "diam" : "gerak",
                             "native-60");
            }
        }
        if (raiden())
            raiden()((overlay == 1 || overlay == 2) && g_step == 1u ? 60 : 0, 1);
    }

    // Once a second: the first fighter's frame counters. Twice the usual rise per second means that
    // field ignores the divider and needs its own half step (stage 2).
    void onFighterTick(uint8_t *rdram, uint32_t fighterAddr, uint64_t tick)
    {
        if (!enabled() || rdram == nullptr || fighterAddr == 0u || fighterAddr > 0x2000000u - 0x4c8u)
            return;
        g_fighterSeen = tick;
        const double now = nowMs();
        if (g_meter == 0u || (fighterAddr != g_meter && now - g_meterAt > 500.0))
            g_meter = fighterAddr;
        if (fighterAddr == g_meter)
        {
            g_meterAt = now;
            g_gov60.frame(now);
        }
        if (g_fighter == 0u)
            g_fighter = fighterAddr;
        static uint64_t s_next = 0u;
        static uint32_t s_lines = 0u;
        if (fighterAddr != g_fighter || tick < s_next || s_lines >= 120u)
        {
            if (fighterAddr != g_fighter && tick > s_next + 200u)
                g_fighter = fighterAddr;
            return;
        }
        s_next = tick + 50u;
        ++s_lines;
        const uint8_t *f = rdram + fighterAddr;
        uint32_t a, b;
        float anim;
        std::memcpy(&a, f + 0x1c4, 4);
        std::memcpy(&b, f + 0x4c4, 4);
        std::memcpy(&anim, f + 0x1c8, 4);
        std::fprintf(stderr, "[fps60] t=%llu on=%d step=%u c1c4=%u c4c4=%u anim=%.1f\n",
                     static_cast<unsigned long long>(tick), g_on ? 1 : 0, static_cast<unsigned>(g_step),
                     a, b, static_cast<double>(anim));
    }
}
