// The AAudio ring's consumer side on the PC: pass-through, drift ratio, underrun (pullFrames, no device needed).
#define private public
#include "../native/audio/aaudio_backend.cpp"
#undef private

#include <cmath>
#include <cstdio>
#include <vector>

static int g_failed = 0;
#define CHECK(c) do { if (!(c)) { std::fprintf(stderr, "FAIL %s:%d %s\n", __FILE__, __LINE__, #c); ++g_failed; } } while (0)

int main()
{
    using namespace hl::audio;
    // a ramp on the left, its negative on the right: any gap or repeat shows as a jump
    auto fill = [](AAudioOutput &o, size_t n, size_t start) {
        std::vector<float> in(n * 2);
        for (size_t i = 0; i < n; ++i) { in[i * 2] = static_cast<float>(start + i) * 0.001f; in[i * 2 + 1] = -in[i * 2]; }
        o.pushFrames(in.data(), n);
    };

    {   // ratio 1: frames as pushed, silence when dry
        AAudioOutput o;
        fill(o, 100, 0);
        std::vector<float> out(160 * 2, 9.0f);
        o.pullFrames(out.data(), 160);
        CHECK(out[0] == 0.0f && std::fabs(out[99 * 2] - 0.099f) < 1e-6f);
        CHECK(out[100 * 2] == 0.0f && out[159 * 2 + 1] == 0.0f);
        CHECK(o.queuedFrames() == 0);
    }
    {   // ratio 1.01: 1% more frames consumed than produced, and the ramp stays smooth (no jumps)
        AAudioOutput o;
        o.setRateRatio(1.01f);
        fill(o, 12000, 0);
        std::vector<float> out(256 * 2);
        float last = -1.0f, maxStep = 0.0f;
        size_t total = 0;
        for (int i = 0; i < 40; ++i) { o.pullFrames(out.data(), 256); for (int k = 0; k < 256; ++k) { if (last >= 0) maxStep = std::max(maxStep, std::fabs(out[k * 2] - last)); last = out[k * 2]; } total += 256; }
        const size_t consumed = 12000 - o.queuedFrames();
        CHECK(consumed >= static_cast<size_t>(total * 1.01) - 2 && consumed <= static_cast<size_t>(total * 1.01) + 2);
        CHECK(maxStep < 0.0011f && maxStep > 0.0009f);
    }
    {   // ratio 0.99 and a dry ring: never reads past what was written, the rest is silence, the phase resets
        AAudioOutput o;
        o.setRateRatio(0.99f);
        fill(o, 50, 0);
        std::vector<float> out(100 * 2, 9.0f);
        o.pullFrames(out.data(), 100);
        CHECK(o.m_read.load() <= o.m_write.load());
        CHECK(out[99 * 2] == 0.0f && out[99 * 2 + 1] == 0.0f);
        CHECK(o.m_phase == 0.0);
    }
    {   // clear drains
        AAudioOutput o;
        fill(o, 500, 0);
        o.clear();
        std::vector<float> out(32 * 2);
        o.pullFrames(out.data(), 32);
        CHECK(o.queuedFrames() == 0 && out[0] == 0.0f);
    }
    if (!g_failed) std::puts("test_aaudio_resample: ok");
    return g_failed ? 1 : 0;
}
