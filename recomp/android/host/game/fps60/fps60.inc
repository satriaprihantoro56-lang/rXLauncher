// Implementation of game/fps60/ (included by hl_game.cpp so build.yml cache stays untouched).
#include "game/fps60/fps60.h"
#include <chrono>
#include <cstdlib>
#include <dlfcn.h>
#include <string>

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
        Governor g_gov60{}; // v2.19: 60 pictures a second, or 30 when the phone cannot keep up
        int g_hz = 0; // 0 = PAL 50, else the fight's vblank: 60 or 120
        Governor g_gov120{}; // v2.21: 120 pictures a second, else 60 (g_gov60), else 30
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

        // v2.18: faster vblank only while a fight is really running; films, loading and menus stay on PAL 50 Hz
        // (forcing 60 Hz everywhere blacked out the intro in v2.15).
        void setHz(::PS2Runtime *runtime, int hz)
        {
            if (hz == g_hz || runtime == nullptr)
                return;
            static const char *s_boot = std::getenv("HL_VBLANK_US"); // a value from hl_env.txt comes back afterwards
            static const std::string s_bootUs = s_boot ? s_boot : "";
            if (hz == 120)
                setenv("HL_VBLANK_US", "8333", 1);
            else if (s_bootUs.empty())
                unsetenv("HL_VBLANK_US");
            else
                setenv("HL_VBLANK_US", s_bootUs.c_str(), 1);
            g_hz = hz;
            runtime->eeScheduler().setVideoMode(hz != 0 ? 2u : 3u);
            // frame generation must time its extra pictures with the new vblank
            if (auto set = reinterpret_cast<void (*)(int)>(dlsym(RTLD_DEFAULT, "Nsun5Gsx_SetVblankUs")))
                set(hz == 120 ? 8333 : hz == 60 ? 16667 : 0);
        }

        void resetGovernors()
        {
            g_gov60 = Governor{};
            g_gov60.limit = 19.0;
            g_gov120 = Governor{};
            g_gov120.nominal = g_gov120.avg = 1000.0 / 120.0;
            g_gov120.limit = 9.8;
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

        // 0x311680 returns a fighter's speed factor. At 60 pictures a second it has to be 50/60 of the PAL one.
        // Only the call that stores it (returns to 0x254CCC): the other caller compares it with 1.0.
        ::PS2Runtime::RecompiledFunction g_speedOrig = nullptr;

        void speedHook(uint8_t *rdram, R5900Context *ctx, ::PS2Runtime *runtime)
        {
            const bool ours = ctx->pc == 0x311680u && GPR_U32(ctx, 31) == 0x254CCCu;
            g_speedOrig(rdram, ctx, runtime);
            if (ours && g_hz != 0 && ctx->pc == 0x254CCCu && raiden() == nullptr)
                ctx->f[0] *= 50.0f / static_cast<float>(g_hz);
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
            if (ctx->pc == 0x22F1C0u && g_on && (g_hz != 0 || g_step == 1u) && ctx->f[13] == 0.04f)
            {
                ctx->f[13] = g_hz == 0 ? 0.02f : static_cast<float>(g_step) / static_cast<float>(g_hz);
                static bool s_said = false;
                if (!s_said)
                {
                    s_said = true;
                    std::fprintf(stderr, "[fps60] dt 0x22f1c0: 0.04 -> %g\n", static_cast<double>(ctx->f[13]));
                }
            }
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
        std::fprintf(stderr, "[fps60] v2.48 (menu60=%d), hook 0x105EE0 %s, speed %s\n", enabled() ? 1 : 0,
                     g_divGetterOrig ? "terpasang" : "GAGAL", g_speedOrig ? "terpasang" : "GAGAL");
    }

    void onVsync(uint8_t *rdram, uint32_t gfxPtr, int overlay, uint64_t tick, uint64_t divFrom, int envDivider, ::PS2Runtime *runtime, bool live, bool adventure)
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
        // v2.34: menus, films and talks stay on the game's own pace (lighter); everything inside a fight still
        // follows the FPS setting. HL_FPS_ALL=1 = the setting on every offline screen (v2.24-v2.33).
        static const bool s_all = [] { const char *e = std::getenv("HL_FPS_ALL"); return e && e[0] == '1'; }();
        // v2.48: a fight that is not running (its opening, ultimate jutsu, pause) is left as the game had it, as in
        // v1.3x: forcing 60 Hz there broke the camera at the start of a battle.
        static int s_wasLive = -1;
        if (inFight && s_wasLive != (live ? 1 : 0))
            std::fprintf(stderr, "[fps60] fight %s (tick %llu)\n", live ? "running: 60 Hz field" : "intro/pause: original pace",
                         static_cast<unsigned long long>(tick));
        s_wasLive = inFight ? (live ? 1 : 0) : -1;
        if (s_all && !hl_online::active() && !(inFight && live))
        {
            if (!inFight)
            {
                resetGovernors();
                g_meter = 0u;
            }
            // v2.39: as v2.19, a fight that the phone cannot run at 60 stays at 30 (true speed, not slow motion)
            const bool full = enabled() && g_gov60.full;
            const int hz = full && g_gov120.full && hl_game::g_want120.load(std::memory_order_relaxed) ? 120 : 60;
            setHz(runtime, hz);
            if (runtime != nullptr)
                runtime->eeScheduler().setVideoMode(2u); // the game's own video reset may have put PAL back
            if (!g_on)
                g_saved = divider;
            g_on = true;
            g_step = full ? 1u : 2u;
            divider = g_step;
            // game code (fight, adventure) gets the patch points; menus and films are left as they are
            if (raiden())
                raiden()(overlay == 1 || overlay == 2 ? hz / g_step : 0, g_step == 1u || (tick & 1u) == 0u);
            return;
        }
        if (!inFight)
        {
            resetGovernors();
            g_meter = 0u;
            // v2.47: v2.46 put these screens on 60 Hz and the boot stopped on a black screen after the opening film
            // (as v2.15 did). PAL again; HL_HZ60=1 only for testing.
            static const bool s_ntsc = [] { const char *e = std::getenv("HL_HZ60"); return e && e[0] == '1'; }();
            const bool ntsc = s_ntsc && !hl_online::active();
            setHz(runtime, ntsc ? 60 : 0);
            if (ntsc && runtime != nullptr)
                runtime->eeScheduler().setVideoMode(2u); // the game's own video reset may have put PAL back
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
        const PaceResult pr = g_pacer.tick(enabled(), /*isEvent=*/false, nowMs(), /*periodMs=*/40.0);
        if (!g_on)
            g_saved = divider;
        // Offline, a running fight is always on the 60 Hz field: one vblank per picture (60) or two (30).
        // Never PAL's 25 or 50. Game speed is corrected in speedHook and dtUserHook.
        if (live && !hl_online::active())
        {
            const bool try120 = enabled() && g_gov120.full && hl_game::g_want120.load(std::memory_order_relaxed);
            setHz(runtime, try120 ? 120 : 60);
            g_on = true;
            g_step = (enabled() && g_gov60.full) ? 1u : 2u; // v2.39: 30 when 60 cannot be kept
            divider = g_step;
            if (raiden())
                raiden()(g_hz / g_step, g_step == 1u || (tick & 1u) == 0u);
            return;
        }
        setHz(runtime, 0);
        if (raiden())
            raiden()(0, 1);
        if (hl_online::active() && pr.waitDiv != 2u)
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
        if (g_meter == 0u || (fighterAddr != g_meter && now - g_meterAt > 500.0))
            g_meter = fighterAddr;
        if (fighterAddr == g_meter)
        {
            g_meterAt = now;
            // only the tier that is running is measured; the other one waits for its retry time
            if (g_hz == 120)
                g_gov120.frame(now);
            else
            {
                g_gov60.frame(now);
                if (!g_gov120.full && hl_game::g_want120.load(std::memory_order_relaxed))
                    g_gov120.frame(now);
            }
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
        std::fprintf(stderr, "[fps60] t=%llu on=%d hz=%d step=%u behind=%.1f c1c4=%u c4c4=%u anim=%.1f\n",
                     static_cast<unsigned long long>(tick), g_on ? 1 : 0, g_hz, static_cast<unsigned>(g_step),
                     g_pacer.gp.behind, a, b, static_cast<double>(anim));
    }
}
