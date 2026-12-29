// Implementation of game/fps60/ (included by hl_game.cpp so build.yml cache stays untouched).
#include "game/fps60/fps60.h"
#include <chrono>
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
        Pacer g_pacer{};
        std::chrono::steady_clock::time_point g_t0{};

        double nowMs()
        {
            const auto n = std::chrono::steady_clock::now();
            if (g_t0.time_since_epoch().count() == 0)
                g_t0 = n;
            return std::chrono::duration<double, std::milli>(n - g_t0).count();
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
            if (ctx->pc == 0x22F1C0u && g_on && g_step == 1u && ctx->f[13] == 0.04f)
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
        std::fprintf(stderr, "[fps60] v2.82 pacer v1.96 NTSC (fps60=%d), hook 0x105EE0 %s, speed %s\n", enabled() ? 1 : 0,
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
        if (hl_online::active()) // both sides must run the same steps
        {
            if (raiden())
                raiden()(0, 1);
            if (g_on)
            {
                divider = g_saved ? g_saved : 2u;
                g_on = false;
                g_step = 2u;
            }
            return;
        }
        // v2.82: the v1.96 way. Menus keep the game's own dividers; only fights are paced.
        if (overlay != 1)
        {
            if (g_on)
            {
                divider = g_saved ? g_saved : 2u;
                g_on = false;
                g_step = 2u;
            }
            if (raiden())
                raiden()(0, 1);
            return;
        }
        // The v1.96 Pacer, with the NTSC picture time (PAL was 40 ms).
        const PaceResult pr = g_pacer.tick(enabled(), /*isEvent=*/false, nowMs(), /*periodMs=*/33.367);
        if (!g_on)
            g_saved = divider;
        if (enabled() || pr.waitDiv != 2u)
        {
            g_on = true;
            g_step = pr.step;
            divider = pr.waitDiv;
        }
        else if (g_on)
        {
            divider = g_saved ? g_saved : 2u;
            g_on = false;
            g_step = 2u;
        }
        if (raiden())
            raiden()(g_on && g_step == 1u ? 60 : 0, 1);
    }

    // Once a second: the first fighter's frame counters. Twice the usual rise per second means that
    // field ignores the divider and needs its own half step (stage 2).
    void onFighterTick(uint8_t *rdram, uint32_t fighterAddr, uint64_t tick)
    {
        if (!enabled() || rdram == nullptr || fighterAddr == 0u || fighterAddr > 0x2000000u - 0x4c8u)
            return;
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
