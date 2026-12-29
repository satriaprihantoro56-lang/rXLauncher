#pragma once
#include <algorithm>
#include <cstdint>

// Native 60 FPS mode for offline NTSC game screens. Frame Generation is independent and defaults off.
// v1.89: GodHand-inspired dual-mode pacing (no code copied — adapted design):
//   - When 60/50 Hz unlock is active: steps at divider 1, drops back to divider 2 if wall-clock falls behind
//     (> 8 ms accumulated) so heavy scenes never drag into slow motion.
//   - When running at the game's normal 25/30 fps step (divider 2): drops only the duplicate empty vblank
//     (waitDiv=1 while step stays 2) when behind, keeping real-world speed 1.0x without changing physics.
//   - Separate gameplay vs cutscene/event state so cutscenes never burst ahead of ADX audio.
namespace hl_fps60
{
    // FPS 60 applies to every offline overlay. Never silently switch the game simulation
    // back to 30 in battle: the renderer may drop late presentations, but the simulation
    // step remains deterministic at the selected native rate.
    constexpr bool useNative60Step(bool want60, int, bool)
    {
        return want60;
    }

    struct PaceResult
    {
        uint8_t waitDiv = 2u; // vblanks to wait before the next frame
        uint8_t step = 2u;    // simulation step exposed to the game's divider getter (0x105EE0)
    };

    struct PaceState
    {
        double lastMs = -1.0;
        double behind = 0.0;
        bool catchingUp = false;
        uint8_t cooldown = 0u;
        uint8_t step = 2u;

        void reset() { *this = PaceState{}; }
    };

    // Pure clock-driven pacer (unit-tested on PC via tools/gsown_test/fps60_pace_test.cpp).
    struct Pacer
    {
        PaceState gp{};
        PaceState ev{};
        bool prevWant60 = false;
        bool prevEvent = false;

        // nowMs: monotonic wall clock in milliseconds.
        // periodMs: target duration of one normal (divider-2) frame (PAL: 40.0 ms, NTSC: 33.333 ms).
        PaceResult tick(bool want60, bool isEvent, double nowMs, double periodMs = 40.0)
        {
            const bool eventEntered = isEvent && !prevEvent;
            const bool eventExited = !isEvent && prevEvent;
            const bool modeChanged = (want60 != prevWant60);
            prevEvent = isEvent;
            prevWant60 = want60;

            if (isEvent)
            {
                if (eventEntered) ev.reset();
                return stepNormal(ev, true, nowMs, periodMs);
            }
            if (eventExited || modeChanged)
                gp.reset();

            if (!want60)
                return stepNormal(gp, false, nowMs, periodMs);

            // Unlock 50/60 Hz mode: run at step=1 when keeping up; fall back to step=2 if behind > 8 ms.
            const double dt = (gp.lastMs >= 0.0) ? (nowMs - gp.lastMs) : periodMs;
            gp.lastMs = nowMs;
            if (dt < 0.0 || dt >= 100.0)
                gp.behind = 0.0;
            else
                gp.behind = std::clamp(gp.behind + (dt - periodMs), -16.0, 50.0);

            const uint8_t s = (gp.behind > 8.0) ? 2u : 1u;
            gp.step = s;
            return PaceResult{1u, s};
        }

    private:
        static PaceResult stepNormal(PaceState &st, bool isEvent, double nowMs, double periodMs)
        {
            const double resetMs = isEvent ? 350.0 : 100.0;
            const double maxErr = isEvent ? 120.0 : 22.0;
            const double maxBehind = isEvent ? 120.0 : 60.0;
            const double decay = isEvent ? 2.0 : 3.0;
            const double enterMs = isEvent ? 20.0 : 24.0;
            const double exitMs = isEvent ? 8.0 : 6.0;

            const double dt = (st.lastMs >= 0.0) ? (nowMs - st.lastMs) : periodMs;
            st.lastMs = nowMs;
            if (dt < 0.0 || dt >= resetMs)
            {
                st.behind = 0.0;
                st.catchingUp = false;
                st.cooldown = 0u;
            }
            else
            {
                const double err = std::clamp(dt - periodMs, -18.0, maxErr);
                if (!st.catchingUp && dt <= periodMs + 1.5)
                    st.behind = std::max(0.0, st.behind - decay);
                else
                    st.behind = std::clamp(st.behind + err, 0.0, maxBehind);

                if (!st.catchingUp && st.behind >= enterMs)
                    st.catchingUp = true;
                else if (st.catchingUp && st.behind <= exitMs)
                    st.catchingUp = false;
            }

            uint8_t waitDiv = 2u;
            if (st.cooldown > 0u)
            {
                --st.cooldown;
            }
            else if (st.catchingUp)
            {
                waitDiv = 1u; // drop duplicate empty vblank only; simulation step stays 2!
                if (dt < periodMs * 0.72)
                    st.cooldown = 1u;
            }
            st.step = 2u;
            return PaceResult{waitDiv, 2u};
        }
    };

// v2.10: decides 50 fps (step 1) or the original 25 fps (step 2) from the time between real
// logic frames. Vsync timing cannot see a slow phone: it stays 20 ms however slow the game is.
    struct Governor
    {
        double nominal = 20.0;
        double last = -1.0, avg = 20.0, retryAt = 0.0, backoff = 3000.0, since = 0.0;
        int frames = 0, fails = 0;
        bool full = true;
        double limit = 23.0; // slower than this per logic frame: give up the faster mode

        void frame(double now)
        {
            const double dt = last < 0.0 ? -1.0 : now - last;
            last = now;
            if (!full)
            {
                if (now >= retryAt) // v2.72: always try 60 again (waits 3, 6, 12, 24, 30 s), never locked for the fight
                {
                    full = true;
                    avg = nominal;
                    frames = 0;
                    since = now;
                }
                return;
            }
            if (dt < 0.0 || dt > 150.0) // pause or loading
                return;
            avg += (dt - avg) * 0.15;
            if (++frames >= 8 && avg > limit) // slower than the mode needs: it would play in slow motion
            {
                full = false;
                ++fails;
                if (now - since > 10000.0)
                    backoff = 3000.0;
                retryAt = now + backoff;
                backoff = backoff * 2.0 > 30000.0 ? 30000.0 : backoff * 2.0;
            }
        }
    };

#ifndef HL_FPS60_PURE_HEADER
    bool enabled();
    void installHooks(::PS2Runtime *runtime);
    void onVsync(uint8_t *rdram, uint32_t gfxPtr, int overlay, uint64_t tick, uint64_t divFrom, int envDivider, ::PS2Runtime *runtime, bool live, bool adventure = false);
    void onFighterTick(uint8_t *rdram, uint32_t fighterAddr, uint64_t tick);
#endif
}
