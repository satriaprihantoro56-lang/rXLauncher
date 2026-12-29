// g++ -std=c++17 -Wall -Wextra -DHL_FPS60_PURE_HEADER -I ../../recomp/android/host fps60_pace_test.cpp -o /tmp/t && /tmp/t
#include "game/fps60/fps60.h"
#include "game/fps60/fps60_sites.h"
#include <cstdio>

static int fails = 0;
#define CHECK(c) do { if (!(c)) { std::printf("FAIL line %d: %s\n", __LINE__, #c); ++fails; } } while (0)

int main()
{
    using namespace hl_fps60;

    // v2.79: native 60 remains selected on every offline overlay; no hidden 30 FPS fallback.
    for (int overlay = -1; overlay <= 4; ++overlay)
        CHECK(useNative60Step(true, overlay, true));
    CHECK(!useNative60Step(false, 0, true));
    CHECK(useNative60Step(true, 1, false));
    CHECK(useNative60Step(true, 0, false));
    CHECK(useNative60Step(true, 2, false));

    // 1. Unlock mode on a fast phone (exact 40 ms PAL period): stays at step=1 (full 50 Hz native)
    {
        Pacer p;
        PaceResult r{};
        for (int i = 0; i < 60; ++i)
            r = p.tick(true, false, i * 40.0, 40.0);
        CHECK(r.step == 1u && r.waitDiv == 1u);
    }

    // 2. Unlock mode when phone falls behind (52 ms/period): drops safely to step=2 (no slow motion)
    {
        Pacer p;
        PaceResult r{};
        for (int i = 0; i < 10; ++i)
            r = p.tick(true, false, i * 52.0, 40.0);
        CHECK(r.step == 2u && r.waitDiv == 1u);
    }

    // 3. Normal mode (divider 2) on a slow phone (55 ms/period): drops duplicate empty vblank (waitDiv=1)
    //    while keeping simulation step=2 (zero speed change / zero physics bugs)
    {
        Pacer p;
        PaceResult r{};
        int catchups = 0;
        for (int i = 0; i < 15; ++i)
        {
            r = p.tick(false, false, i * 55.0, 40.0);
            CHECK(r.step == 2u);
            if (r.waitDiv == 1u) ++catchups;
        }
        CHECK(catchups > 0);
    }

    // 4. Cutscene/event isolation: entering event resets lag state
    {
        Pacer p;
        for (int i = 0; i < 10; ++i)
            p.tick(false, false, i * 58.0, 40.0);
        const PaceResult ev = p.tick(false, true, 600.0, 40.0);
        CHECK(ev.step == 2u && ev.waitDiv == 2u);
    }

    // 5. Large pause/load spike (>= 100 ms) does not trigger catch-up burst
    {
        Pacer p;
        p.tick(true, false, 0.0, 40.0);
        const PaceResult r = p.tick(true, false, 250.0, 40.0);
        CHECK(r.step == 1u && p.gp.behind == 0.0);
    }

    // v1.93: deltaScale & verified site table counts
    CHECK(kElfSiteCount == 1417u && kBtlSiteCount == 1432u);
    CHECK(deltaScale(40.0, 40.0) == 1.0);
    CHECK(deltaScale(20.0, 40.0) == 0.5);
    CHECK(deltaScale(1.0, 40.0) == 0.25);
    CHECK(deltaScale(200.0, 40.0) == 2.0);

    std::printf(fails ? "%d FAILED\n" : "ALL PASS\n", fails);
    return fails != 0;
}
