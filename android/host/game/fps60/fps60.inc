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
            g_gov60.nominal = 16.7;
            g_gov60.avg = 16.7;
            g_gov60.limit = 18.2; // ms per vsync; above this a 60 step plays in slow motion
        }

        // v2.22: the Raiden-style patch points (games/nsun5/un5fps), when built in. HL_RAIDEN=0 goes back to v2.21.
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
        // v2.76: only a running fight (battle overlay with fighters moving) and adventure (overlay 2) are forced.
        // Menus keep the game's own divider: many already run one vblank per picture, and halving their
        // time step there made them crawl next to v1.96.
        const bool fighting = overlay == 1 && g_fighterSeen != 0u && tick <= g_fighterSeen + 120u;
        // v2.84: the FPS setting changed to 30 during the game also stops the forcing (the renderer then draws 30)
        // v2.85: as v1.96, the menus of the battle overlay run one vblank a picture too. A screen the game already
        // runs that way is left alone (halving its step there makes it crawl).
        const bool force = ::hl_game::g_want60.load(std::memory_order_relaxed) &&
                           (overlay == 2 || (overlay == 1 && (fighting || g_on || divider >= 2u)));
        if (!enabled() || !force) // FPS 30, online and menus: the game's own dividers
        {
            if (raiden())
                raiden()(0, 1);
            if (!force)
                resetGovernors();
            if (g_on)
            {
                divider = g_saved ? g_saved : 2u;
                g_on = false;
                g_step = 2u;
            }
            return;
        }
        // FPS 60: one vblank per picture. A fight the phone cannot hold at 60 runs at 30
        // (true speed, never slow motion).
        // v2.85: a fight the phone cannot hold runs at 30 for a moment (true speed, so the sound is fed in time),
        // and tries 60 again after 1 to 3 seconds. Menus are never held back.
        // v2.93: measured every vsync, menus too (they were held at 60 even when the phone made 46).
        g_gov60.frame(nowMs());
        const bool full = g_gov60.full;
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
                std::fprintf(stderr, "[fps60] v%llu gambar %d/dtk, overlay %d, petarung %s\n", static_cast<unsigned long long>(tick),
                             g_step == 1u ? 60 : 30, overlay, tick > g_fighterSeen + 120u ? "diam" : "gerak");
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
