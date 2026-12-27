// Implementation of game/fps60/ (included by hl_game.cpp so build.yml cache stays untouched).
#include "game/fps60/fps60.h"
#include <chrono>

namespace hl_fps60
{
    namespace
    {
        ::PS2Runtime::RecompiledFunction g_divGetterOrig = nullptr;
        bool g_on = false;      // divider 1 is in force right now
        uint8_t g_saved = 0u;   // the game's divider before we changed it
        uint32_t g_fighter = 0u;

        void dividerGetterHook(uint8_t *rdram, R5900Context *ctx, ::PS2Runtime *runtime)
        {
            g_divGetterOrig(rdram, ctx, runtime);
            if (g_on)
                SET_GPR_U32(ctx, 2, 1u);
        }

        // Too slow at full rate (under 45 of 50 vsyncs a second, 3 seconds in a row): use the game's own
        // divider for a while, so the fight never runs in slow motion for long.
        struct Fallback
        {
            std::chrono::steady_clock::time_point from{};
            int ticks = 0, slow = 0, rest = 0, wait = 10, rate = 50;

            bool update()
            {
                const auto now = std::chrono::steady_clock::now();
                if (from.time_since_epoch().count() == 0)
                    from = now;
                ++ticks;
                const double s = std::chrono::duration<double>(now - from).count();
                if (s >= 1.0)
                {
                    rate = static_cast<int>(ticks / s + 0.5);
                    ticks = 0;
                    from = now;
                    if (rest > 0)
                        --rest;
                    else if (rate >= 45)
                        slow = 0;
                    else if (++slow >= 3)
                    {
                        slow = 0;
                        rest = wait;
                        wait = wait < 80 ? wait * 2 : 80;
                        std::fprintf(stderr, "[fps60] HP tidak kuat (%d vsync/dtk), kembali ke normal %d dtk\n", rate, rest);
                    }
                }
                return rest == 0;
            }
        } g_fallback;
    }

    bool enabled()
    {
        static const bool on = std::getenv("HL_FPS60") != nullptr && std::atoi(std::getenv("HL_FPS60")) != 0;
        return on;
    }

    void installHooks(::PS2Runtime *runtime)
    {
        if (!enabled() || runtime == nullptr || g_divGetterOrig != nullptr)
            return;
        g_divGetterOrig = runtime->lookupFunction(0x105EE0u);
        if (g_divGetterOrig != nullptr)
            runtime->registerFunction(0x105EE0u, dividerGetterHook);
        std::fprintf(stderr, "[fps60] aktif, hook pembagi %s\n", g_divGetterOrig ? "terpasang" : "GAGAL");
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
        const bool want = enabled() && overlay == 1 && g_fallback.update();
        if (want)
        {
            if (!g_on)
                g_saved = divider;
            divider = 1u;
        }
        else if (g_on && divider == 1u) // also when the fight is left
            divider = g_saved;
        g_on = want;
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
                g_fighter = fighterAddr; // a new fight put the fighter elsewhere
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
        std::fprintf(stderr, "[fps60] t=%llu on=%d rate=%d c1c4=%u c4c4=%u anim=%.1f\n",
                     static_cast<unsigned long long>(tick), g_on ? 1 : 0, g_fallback.rate, a, b, static_cast<double>(anim));
    }
}
