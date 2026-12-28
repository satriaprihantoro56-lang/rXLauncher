// Runs the real pacing code of hlgs_vk_backend.cpp (cut out by run_pace_test.sh) on a fake clock.
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <vector>
#include <dlfcn.h>
#include "hlgs_layout.h"

#define HLGS_VK_LOGI(...) ((void)0)
struct ANativeWindow;
struct VkRefreshCycleDurationGOOGLE { uint64_t refreshDuration; };
#define VK_SUCCESS 0
#define VK_NULL_HANDLE 0
struct FakeVk { int vkGetRefreshCycleDurationGOOGLE(int, int, VkRefreshCycleDurationGOOGLE *) { return 1; } };
static int64_t g_fakeUs = 0;
static std::chrono::steady_clock::time_point fakeNow() { return std::chrono::steady_clock::time_point(std::chrono::microseconds(g_fakeUs)); }

namespace hlgs { std::atomic<int> g_liveVblankUs{0}; std::atomic<uint32_t> g_gamePictures{0}; }

namespace hlgs
{
    struct GpuVertex { float x; };
    struct PendingDraw { int n; };
    struct MotionField
    {
        void clear() {}
        bool build(const std::vector<GpuVertex> &, const std::vector<PendingDraw> &, const std::vector<GpuVertex> &, const std::vector<PendingDraw> &) { return true; }
        void apply(const std::vector<GpuVertex> &c, float, std::vector<GpuVertex> &out) { out = c; }
        bool ready() const { return true; }
    };
#include "picture_clock.inc"
    static std::atomic<int> g_liveFrameGen{2};

    struct Impl
    {
        std::vector<GpuVertex> pendingVerts;
        std::vector<PendingDraw> pendingDraws;
        std::atomic<int> targetFps{60};
        int32_t maxDrawnX = 0, maxDrawnY = 0;
        FakeVk vk;
        int device = 0, swapchain = 0;
        void *attachedWindow = nullptr;
        int shown = 0;
        void flushAndPresent()
        {
            if (!pendingDraws.empty())
                ++shown;
            pendingDraws.clear();
            pendingVerts.clear();
        }
#include "pacing.inc"
    };
}

// pictures shown per second: a game drawing `gamePerSec` (50 = menu, 25 = fight) at 50 Hz logic
static int run(int limit, int multiplier, int gamePerSec, int64_t vsyncReal = 20000)
{
    hlgs::Impl im;
    hlgs::g_liveFrameGen = multiplier;
    im.targetFps = limit;
    g_fakeUs = 1000000;
    const int every = 50 / gamePerSec, warm = 700, total = 1700;
    int before = 0;
    int64_t from = 0;
    for (int i = 0; i < total; ++i)
    {
        g_fakeUs += vsyncReal;
        if (i % every == 0)
        {
            im.pendingDraws = {{1}};
            im.pendingVerts = {{1.0f}};
        }
        if (i == warm)
        {
            before = im.shown;
            from = g_fakeUs;
        }
        im.presentVsync();
    }
    return static_cast<int>((im.shown - before) * 1000000.0 / double(g_fakeUs - from) + 0.5);
}

int main()
{
    struct Case { int limit, mult, game, want; };
    const Case cases[] = {
        {30, 1, 50, 30}, {30, 2, 50, 60}, {30, 2, 25, 50}, {30, 3, 25, 75}, {30, 4, 25, 100},
        {60, 1, 25, 50}, {60, 2, 25, 50}, {60, 2, 50, 100}, {144, 1, 50, 50}, {144, 4, 25, 100},
    };
    int fails = 0;
    for (const auto &c : cases)
    {
        const int got = run(c.limit, c.mult, c.game);
        const bool ok = std::abs(got - c.want) <= 2;
        fails += !ok;
        std::printf("limit %3d  x%d  game %2d/s -> %3d shown (expected %3d) %s\n", c.limit, c.mult, c.game, got, c.want, ok ? "" : "FAIL");
    }
    // heavy scene: the game runs at 42 vsyncs a second, extra pictures stay on
    const int heavy = run(30, 2, 25, 23800);
    std::printf("heavy scene (21 game pictures/s) x2 -> %d shown\n", heavy);
    fails += heavy < 39;
    // v2.43: "60 halus" (limit=60) with framegen=1 (Mati) stays >= 2x even in heavy scenes (42 vsyncs/s = 21 game fps -> >= 42 shown)
    const int smoothHeavy = run(60, 1, 25, 23800);
    std::printf("60 halus heavy (21 game fps, fg=1) -> %d shown (expected >= 40)\n", smoothHeavy);
    fails += smoothHeavy < 40;
    // v2.43: "60 asli (uji)" uses fps_mode=90 -> must map to effective 60, not 90
    const int asli60 = run(90, 1, 50, 16667);
    std::printf("60 asli (mode=90, fg=1, game 60/s) -> %d shown (expected 60)\n", asli60);
    fails += std::abs(asli60 - 60) > 2;
    std::printf(fails ? "%d FAILED\n" : "ALL PASS\n", fails);
    return fails != 0;
}
