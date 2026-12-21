// The state machine of hl_android_native.h on the PC: window hand-over, the surface-lost handshake, event order.
#include "../recomp/android/host/hl_android_native.h"

#include <cstdlib>
#include <thread>

using namespace hl::native_platform;

namespace hl::native_platform
{
    void showError(const char *) {}
}

static int g_failed = 0;
#define CHECK(c) do { if (!(c)) { std::fprintf(stderr, "FAIL %s:%d %s\n", __FILE__, __LINE__, #c); ++g_failed; } } while (0)

static int g_released = 0;
static void release(void *) { ++g_released; }

int main()
{
    State &s = State::instance();
    int w = 0, h = 0;

    // no window yet: waiting times out
    CHECK(s.waitForWindow(20, &w, &h) == nullptr);

    // the window comes from another thread while the engine waits
    int a = 1, b = 2;
    std::thread ui([&] { delayMs(30); s.setWindow(&a, 1920, 1080, release); });
    CHECK(s.waitForWindow(2000, &w, &h) == &a && w == 1920 && h == 1080);
    ui.join();
    Event ev;
    CHECK(s.pollEvent(ev) && ev.type == EventType::Resize && ev.width == 1920);
    CHECK(!s.pollEvent(ev));

    // a resize swaps the window: the old reference is given back
    s.setWindow(&b, 1080, 1920, release);
    CHECK(g_released == 1);
    CHECK(s.window(&w, &h) == &b && w == 1080 && h == 1920);
    CHECK(s.pollEvent(ev) && ev.type == EventType::Resize && ev.height == 1920);

    // surfaceLost while the GS does not hold the surface: no wait, the window is let go at once
    CHECK(s.surfaceLost(50));
    CHECK(g_released == 2 && s.window(nullptr, nullptr) == nullptr);
    CHECK(!s.pollEvent(ev));

    // surfaceLost while the GS holds it: the UI thread waits for the engine's ack
    s.setWindow(&a, 1920, 1080, release);
    s.pollEvent(ev);
    s.setSurfaceInUse(true);
    std::atomic<bool> uiReturned{false};
    std::thread ui2([&] { CHECK(s.surfaceLost(2000)); uiReturned = true; });
    while (!s.pollEvent(ev)) delayMs(1);
    CHECK(ev.type == EventType::Background);
    delayMs(30);
    CHECK(!uiReturned.load());        // still waiting: the engine has not stopped presenting
    CHECK(s.window(nullptr, nullptr) == &a); // and the window is still valid for it
    s.ackSurfaceLost();
    ui2.join();
    CHECK(uiReturned.load() && g_released == 3 && s.window(nullptr, nullptr) == nullptr);

    // an engine that never answers does not hang the UI thread
    s.setWindow(&b, 100, 100, release);
    s.pollEvent(ev);
    s.setSurfaceInUse(true);
    const uint64_t t0 = ticksMs();
    CHECK(!s.surfaceLost(60));
    CHECK(ticksMs() - t0 >= 50 && ticksMs() - t0 < 1000);

    // lifecycle events keep their order (the Background the timed-out wait left in the queue goes first)
    while (s.pollEvent(ev)) {}
    s.pushEvent(EventType::Background);
    s.pushEvent(EventType::Foreground);
    s.pushEvent(EventType::Quit);
    s.pollEvent(ev); CHECK(ev.type == EventType::Background);
    s.pollEvent(ev); CHECK(ev.type == EventType::Foreground);
    s.pollEvent(ev); CHECK(ev.type == EventType::Quit);

    if (g_failed == 0) std::puts("test_android_native: ok");
    return g_failed ? 1 : 0;
}
