// Our own small runtime for the fps patch points. K = game pictures a second / 30 (NTSC, as NSUN5 PLUS). K == 1 changes nothing.
#pragma once
#include <cmath>
#include <cstdint>
#include <cstring>
#include <type_traits>
struct R5900Context;

struct Un5K
{
    float k = 1.0f;
    explicit operator bool() const { return k > 1.0f; }
};
extern Un5K g_un5FpsShift; // keeps the name the patch points use
extern uint64_t g_un5Frame; // game pictures since the fight's pace started

// "n frames at 25" <-> "n frames now"
template <class I, class = std::enable_if_t<std::is_integral_v<I>>>
inline I operator<<(I n, Un5K s) { return static_cast<I>(std::llround(static_cast<double>(n) * s.k)); }
template <class I, class = std::enable_if_t<std::is_integral_v<I>>>
inline I operator>>(I n, Un5K s) { return static_cast<I>(std::floor(static_cast<double>(n) / s.k + 1e-4)); }

inline float un5K() { return g_un5FpsShift.k; }
inline float un5FpsAdvScale() { return 1.0f / un5K(); }
inline float un5FpsWidgetScale() { return 1.0f / un5K(); }
// 1 on the pictures where something that counts 25 times a second has to move
inline int un5FpsFrameStep()
{
    if (!g_un5FpsShift)
        return 1;
    const double a = 1.0 / static_cast<double>(un5K());
    return std::floor((g_un5Frame + 1u) * a + 1e-9) != std::floor(g_un5Frame * a + 1e-9) ? 1 : 0;
}
inline int un5FpsHitStep() { return un5FpsFrameStep(); }
inline int un5FpsEtcStep() { return un5FpsFrameStep(); }
inline Un5K un5FpsEtcShift() { return g_un5FpsShift; }
inline float un5FpsLerpK(float f)
{
    return !g_un5FpsShift || f <= 0.0f || f >= 1.0f ? f : 1.0f - std::pow(1.0f - f, 1.0f / un5K());
}
inline float un5FpsRetainK(float r) { return !g_un5FpsShift || r <= 0.0f ? r : std::pow(r, 1.0f / un5K()); }
inline uint32_t un5FpsScaleBits(uint32_t bits)
{
    if (!g_un5FpsShift || !(bits & 0x7F800000u))
        return bits;
    float f;
    std::memcpy(&f, &bits, 4);
    f /= un5K();
    std::memcpy(&bits, &f, 4);
    return bits;
}
inline uint32_t un5FpsActorDtBits(uint32_t bits) { return un5FpsScaleBits(bits); }
inline int un5FpsCmdWindow(int w) { return w << g_un5FpsShift; }
// cutscene script: PAL keeps its own 5/6, then counts K pictures for each of its frames
inline int32_t un5EvFrames(int32_t v, int32_t div, int32_t rem, int perFrame)
{
    if (!g_un5FpsShift || !perFrame)
        return v - div;
    return ((v - div + rem) << g_un5FpsShift) - rem;
}
inline uint32_t un5EvSpeedBits(int perFrame)
{
    float f = 1.2f;
    if (perFrame)
        f /= un5K();
    uint32_t bits;
    std::memcpy(&bits, &f, 4);
    return bits;
}
bool un5FpsOnce(uint32_t site, uint32_t obj);
inline int un5FpsMapSw(int) { return 1; }
inline constexpr int g_un5FpsActorDt = 1;
inline constexpr int g_un5FpsAnimFull = 0;
// used by patch points
static inline int un5ItemAge(int c) { return !g_un5FpsShift || g_un5FpsActorDt == 0 ? c : un5FpsFrameStep() ? c >> g_un5FpsShift : -1; }
static inline int un5TrackLife(int n) { return n < 2 ? n : n << g_un5FpsShift; }
static inline int un5TrackPoints(int n) { return n < 2 ? n : ((n - 1) << g_un5FpsShift) + 1; }
static inline int un5TrackSub(int n) { const int s = ((n + 1) >> g_un5FpsShift) - 1; return s < 0 ? 0 : s; }
