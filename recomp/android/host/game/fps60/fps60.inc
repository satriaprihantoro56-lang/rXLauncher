// Implementation of game/fps60/ (included by hl_game.cpp so build.yml cache stays untouched).
#include "game/fps60/fps60.h"
#include <chrono>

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
        Governor g_gov{};
        uint32_t g_meter = 0u;
        std::chrono::steady_clock::time_point g_t0{};

        double nowMs()
        {
            const auto n = std::chrono::steady_clock::now();
            if (g_t0.time_since_epoch().count() == 0)
                g_t0 = n;
            return std::chrono::duration<double, std::milli>(n - g_t0).count();
        }

        void dividerGetterHook(uint8_t *rdram, R5900Context *ctx, ::PS2Runtime *runtime)
        {
            g_divGetterOrig(rdram, ctx, runtime);
            if (g_on)
                SET_GPR_U32(ctx, 2, static_cast<uint32_t>(g_step));
        }

        // PAL passes 1/25 s per picture to 0x22f1c0 (the JP disc passes 1/30 at the same three places).
        // With one step per picture at 50 Hz that time step must be halved.
        ::PS2Runtime::RecompiledFunction g_dtUserOrig = nullptr;

        void dtUserHook(uint8_t *rdram, R5900Context *ctx, ::PS2Runtime *runtime)
        {
            // Only on entry: the runtime can re-enter this function to resume it.
            if (ctx->pc == 0x22F1C0u && g_on && g_step == 1u && ctx->f[13] == 0.04f)
            {
                ctx->f[13] = 0.02f;
                static bool s_said = false;
                if (!s_said)
                {
                    s_said = true;
                    std::fprintf(stderr, "[fps60] dt 0x22f1c0: 0.04 -> 0.02\n");
                }
            }
            g_dtUserOrig(rdram, ctx, runtime);
        }
    }

    bool enabled()
    {
        const char *env = std::getenv("HL_FPS60");
        return env != nullptr && std::atoi(env) != 0;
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
        std::fprintf(stderr, "[fps60] pacer v2.06 (unlock=%d), hook 0x105EE0 %s\n",
                     enabled() ? 1 : 0, g_divGetterOrig ? "terpasang" : "GAGAL");
    }

    void onVsync(uint8_t *rdram, uint32_t gfxPtr, int overlay, uint64_t tick, uint64_t divFrom, int envDivider)
    {
        if (rdram == nullptr || gfxPtr == 0u)
            return;
        uint8_t &divider = rdram[(gfxPtr + 1u) & 0x1FFFFFFu];
        if (envDivider > 0)
        {
            if (tick >= divFrom)
                divider = static_cast<uint8_t>(envDivider);
            return;
        }
        const bool inFight = (overlay == 1);
        if (!inFight)
        {
            g_gov = Governor{};
            g_meter = 0u;
            if (g_on)
            {
                divider = g_saved ? g_saved : 2u;
                g_on = false;
                g_step = 2u;
            }
            return;
        }
        const PaceResult pr = g_pacer.tick(enabled(), /*isEvent=*/false, nowMs(), /*periodMs=*/40.0);
        if (!g_on)
            g_saved = divider;
        if (enabled())
        {
            g_on = true;
            g_step = g_gov.full ? 1u : 2u;
            divider = g_step; // step and wait always match, so game speed stays 1x
        }
        else if (pr.waitDiv != 2u)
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
    }

    // Once a second: the first fighter's frame counters. Twice the usual rise per second means that
    // field ignores the divider and needs its own half step (stage 2).
    void onFighterTick(uint8_t *rdram, uint32_t fighterAddr, uint64_t tick)
    {
        if (!enabled() || rdram == nullptr || fighterAddr == 0u || fighterAddr > 0x2000000u - 0x4c8u)
            return;
        const double now = nowMs();
        if (g_meter == 0u || (fighterAddr != g_meter && now - g_gov.last > 500.0))
            g_meter = fighterAddr;
        if (fighterAddr == g_meter)
            g_gov.frame(now);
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
        std::fprintf(stderr, "[fps60] t=%llu on=%d step=%u behind=%.1f c1c4=%u c4c4=%u anim=%.1f\n",
                     static_cast<unsigned long long>(tick), g_on ? 1 : 0, static_cast<unsigned>(g_step),
                     g_pacer.gp.behind, a, b, static_cast<double>(anim));
    }
}
