// g++ -std=c++17 -Wall -I ../../recomp/android/gsown layout_test.cpp -o /tmp/t && /tmp/t
#include "hlgs_layout.h"
#include <cstdio>
using namespace hlgs::layout;

struct V { float x, y, r = 255, g = 255, b = 255; };
static int fails = 0;
#define CHECK(c) do { if (!(c)) { std::printf("FAIL line %d: %s\n", __LINE__, #c); ++fails; } } while (0)

static void rect(std::vector<V> &v, float x0, float y0, float x1, float y1)
{
    v.insert(v.end(), {{x0, y0}, {x1, y0}, {x0, y1}, {x1, y0}, {x1, y1}, {x0, y1}});
}
static std::pair<float, float> span(const std::vector<V> &v)
{
    float a = 1e9f, b = -1e9f;
    for (auto &p : v) { a = std::min(a, p.x); b = std::max(b, p.x); }
    return {a, b};
}
static bool full(const std::vector<V> &v) { return span(v).first < 0.6f && span(v).second > 511.4f; }

int main()
{
    const float hs = 0.591f; // 2436x1080: (4/3) / 2.2556
    std::vector<V> v;

    // post effect of screenshot 744507 (103..409 of 512)
    rect(v, 104.7f, 0, 407.3f, 448);
    CHECK(unnarrowFullScreen(v, hs, true, false) && full(v));
    // same as 8 strips in one draw (the old rule only took 4 or 6 vertices)
    v.clear();
    for (int i = 0; i < 8; ++i)
        rect(v, 104.7f + i * 37.825f, 0, 104.7f + (i + 1) * 37.825f, 448);
    CHECK(unnarrowFullScreen(v, hs, true, false) && full(v));
    // strips drawn one by one from the frame buffer
    for (int i = 0; i < 8; ++i)
    {
        v.clear();
        rect(v, 104.7f + i * 37.825f, 0, 104.7f + (i + 1) * 37.825f, 448);
        CHECK(unnarrowFullScreen(v, hs, true, true));
        CHECK(std::fabs(span(v).first - i * 64.0f) < 0.6f && std::fabs(span(v).second - (i + 1) * 64.0f) < 0.6f);
    }
    // zoomed white flash of screenshot 744506 (57.9..431.9)
    v.clear();
    rect(v, 57.9f, -10, 431.9f, 460);
    CHECK(unnarrowFullScreen(v, hs, false, false) && full(v));

    // things that must stay as they are
    auto untouched = [&](float x0, float y0, float x1, float y1, bool tex) {
        std::vector<V> u;
        rect(u, x0, y0, x1, y1);
        return !unnarrowFullScreen(u, hs, tex, false) && span(u).first == x0 && span(u).second == x1;
    };
    CHECK(untouched(104.7f, 20, 200, 60, true));     // HUD bar
    CHECK(untouched(120, 100, 390, 300, false));     // middle panel, not full height
    CHECK(untouched(100, 0, 220, 448, false));       // narrow column
    CHECK(untouched(57.9f, 0, 431.9f, 448, true));   // textured picture of another width
    CHECK(untouched(0, 0, 512, 448, false));         // already full
    // a gradient that is not the 4:3 box stays
    v.clear();
    rect(v, 57.9f, 0, 431.9f, 448);
    v[2].r = 0;
    CHECK(!unnarrowFullScreen(v, hs, false, false));
    // not narrowing (hs 1): nothing changes
    v.clear();
    rect(v, 104.7f, 0, 407.3f, 448);
    CHECK(!unnarrowFullScreen(v, 1.0f, false, false));
    // a triangle soup that is not made of rectangles
    v = {{104.7f, 0}, {407.3f, 0}, {256, 448}, {104.7f, 448}, {407.3f, 448}, {256, 0}};
    CHECK(!unnarrowFullScreen(v, hs, false, false));

    // pacing
    CHECK(sanitizeFps(144) == 144 && sanitizeFps(90) == 90 && sanitizeFps(0) == 0 && sanitizeFps(171) == 60);
    auto shown = [](int fps, int gamePerSec, int seconds) {
        PresentLimiter l;
        const int64_t target = 1000000 / fps, step = 1000000 / gamePerSec;
        int n = 0;
        for (int i = 0; i < gamePerSec * seconds; ++i)
        {
            l.elapsed(step, target);
            n += l.take(target) ? 1 : 0;
        }
        return n / seconds;
    };
    CHECK(shown(60, 50, 10) == 50);                          // normal speed: nothing dropped
    CHECK(shown(30, 50, 10) >= 29 && shown(30, 50, 10) <= 31);
    CHECK(shown(60, 200, 10) <= 61);                         // catch-up burst held at the limit
    CHECK(shown(144, 500, 10) <= 145);
    // 25 game pictures, each shown twice (frame generation) under a limit of 60
    PresentLimiter l;
    int n = 0;
    for (int i = 0; i < 500; ++i)
    {
        l.elapsed(20000, 16666);
        if (i % 2 == 0)
            n += (l.take(16666) ? 1 : 0) + (l.take(16666) ? 1 : 0);
    }
    CHECK(n >= 498);

    // Frame Generation on a simulated phone: extra pictures cost time, the game has its own speed
    auto run = [](int want, int64_t gameUs, int64_t perExtraUs, int vsyncs, int *changes = nullptr) {
        FrameGenGovernor g;
        int64_t step = 20000;
        int m = want, last = -1;
        for (int i = 0; i < vsyncs; ++i)
        {
            m = g.update(want, step, 20000);
            const int64_t real = std::max<int64_t>(20000, gameUs + perExtraUs * (m - 1));
            step = (step * 15 + real) / 16;
            if (changes && i > 3000 && last >= 0 && m != last)
                ++*changes;
            last = m;
        }
        return m;
    };
    CHECK(run(2, 12000, 3000, 3000) == 2);  // fast phone keeps what was asked
    CHECK(run(4, 12000, 4000, 1000) == 3);  // 4x too much here: settles on 3x, not off
    int changes = 0;
    CHECK(run(4, 12000, 4000, 15000, &changes) >= 3);
    CHECK(changes <= 8);                    // does not keep jumping (5 minutes of play)
    CHECK(run(2, 12000, 12000, 3000) == 1); // extra pictures unaffordable
    CHECK(run(2, 23800, 100, 4000) == 2);   // heavy scene, extra pictures not the cause: kept
    CHECK(run(1, 12000, 0, 500) == 1);
    CHECK(fitToRefresh(4, 40000, 16666) == 2 && fitToRefresh(4, 40000, 8333) == 4);
    CHECK(fitToRefresh(2, 20000, 16666) == 1 && fitToRefresh(3, 40000, 0) == 3);

    // v1.88: Bug #2 (WINNER scissor), Bug #3 (Start Battle veil), Bug #5 (Master Mode loading wipes)
    int32_t sx0 = 104, sx1 = 407;
    expandResultScissor(false, sx0, sx1);
    CHECK(sx0 == 104 && sx1 == 407);
    expandResultScissor(true, sx0, sx1);
    CHECK(sx0 == 0 && sx1 == 511);

    CHECK(isLoadingHorizontalWipe(false, 0, 120, 40, 48, 0, 0, 0));    // left black streak bar
    CHECK(isLoadingHorizontalWipe(false, 390, 512, 100, 108, 0, 0, 0)); // right black streak bar
    CHECK(!isLoadingHorizontalWipe(false, 120, 390, 100, 120, 0, 0, 0)); // centered dark box untouched
    CHECK(!isLoadingHorizontalWipe(false, 0, 120, 40, 48, 255, 240, 120)); // colored left bar untouched

    CHECK(isStartBattleWhiteVeil(false, true, false, 0, 512, 0, 448, true, true));
    CHECK(!isStartBattleWhiteVeil(false, true, false, 0, 512, 0, 448, true, false)); // after opening window
    CHECK(!isStartBattleWhiteVeil(true, true, false, 0, 512, 0, 448, true, true));   // textured untouched

    // v1.90: exact whiteTri[0][v16] from nsun5.log.txt (Ultimate Jutsu shifted flash)
    {
        std::vector<V> uj = {
            {111.2f, -47.5f, 255, 255, 255},
            {111.2f, 400.4f, 255, 255, 255},
            {623.2f, -47.5f, 255, 255, 255},
            {623.2f, -47.5f, 255, 255, 255},
            {111.2f, 400.4f, 255, 255, 255},
            {623.2f, 400.4f, 255, 255, 255},
        };
        CHECK(unnarrowFullScreen(uj, hs, false, false) && full(uj));
    }

    // v1.97: exact W[1253] opaque Start Battle white veil from v1.96 nsun5.log.txt
    CHECK(isStartBattleWhiteVeil(false, true, false, 0.0f, 512.0f, 0.0f, 447.9f, false, true, true));
    CHECK(isStartBattleWhiteVeil(false, false, false, 0.0f, 512.0f, 0.0f, 447.9f, false, true, true));
    CHECK(!isStartBattleWhiteVeil(false, true, false, 0.0f, 512.0f, 0.0f, 447.9f, false, false, true)); // after opening window
    CHECK(!isStartBattleWhiteVeil(false, true, true, 0.0f, 512.0f, 0.0f, 447.9f, false, true, true));   // depthWrite untouched

    std::printf(fails ? "%d FAILED\n" : "ALL PASS\n", fails);
    return fails != 0;
}
