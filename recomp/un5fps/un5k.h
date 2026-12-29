// Our own small runtime for the fps patch points. K = game pictures a second / 30 (NTSC, as NSUN5 PLUS). K == 1 changes nothing.
#pragma once
#include <cmath>
#include <cstdint>
#include <cstring>
#include <type_traits>
#include <cstddef>
struct R5900Context;

struct Un5K
{
    float k = 1.0f;
    explicit operator bool() const { return k > 1.0f; }
};
extern Un5K g_un5FpsShift; // keeps the name the patch points use
extern uint64_t g_un5Frame; // game pictures since the fight's pace started

// The fight helpers (un5k_fight.cpp).
class PS2Runtime;
namespace un5h
{
extern int g_un5FpsSkill;
int un5FpsActorAnimHeld();
int un5FpsActorGone();
void un5FpsActorUpdate(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime);
float un5FpsCharDt(uint8_t *rdram, uint32_t ch);
void un5FpsCutInAnim(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime);
float un5FpsGridAcc(const uint8_t *rdram, uint32_t accAddr, float dt, bool first = false);
void un5FpsHitboxPlace(uint8_t *rdram, uint32_t fighter, uint32_t center);
void un5FpsObjAnimOpen(uint8_t *rdram, uint32_t obj, int base);
int un5FpsObjBegin(uint32_t obj);
void un5FpsObjEnd();
void un5FpsObjHold(uint32_t obj, int32_t n);
int un5FpsObjOwned(uint32_t obj);
int un5FpsObjRanNow(uint32_t obj, int site);
int un5FpsObjRun(uint32_t obj, int site);
int un5FpsObjStep(uint8_t *rdram, uint32_t obj, int first = 0);
void un5FpsObjTargetSync(uint8_t *rdram, uint32_t obj, int run);
void un5FpsObjTrack(uint32_t obj, uint32_t skill);
int un5FpsObjTracked(uint32_t obj);
void un5FpsPushBegin(uint8_t *rdram, uint32_t skill);
void un5FpsPushEnd(uint8_t *rdram, uint32_t skill);
float un5FpsPushScale();
void un5FpsSkillClock(uint8_t *rdram, uint32_t skill, int hide);
int un5FpsSkillClockHold();
int un5FpsSkillForceFull(uint32_t skill);
void un5FpsSkillNew(uint32_t skill);
void un5FpsSkillSpheres(uint8_t *rdram, uint32_t skill);
int un5FpsSkillTick(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime, uint32_t skill, int full);
void un5FpsSkillTrigger(uint32_t skill, int which, uint32_t held, uint32_t asked);
extern int g_un5FpsShift;
}
using un5h::g_un5FpsSkill;
using un5h::un5FpsActorAnimHeld;
using un5h::un5FpsActorGone;
using un5h::un5FpsActorUpdate;
using un5h::un5FpsCharDt;
using un5h::un5FpsCutInAnim;
using un5h::un5FpsGridAcc;
using un5h::un5FpsHitboxPlace;
using un5h::un5FpsObjAnimOpen;
using un5h::un5FpsObjBegin;
using un5h::un5FpsObjEnd;
using un5h::un5FpsObjHold;
using un5h::un5FpsObjOwned;
using un5h::un5FpsObjRanNow;
using un5h::un5FpsObjRun;
using un5h::un5FpsObjStep;
using un5h::un5FpsObjTargetSync;
using un5h::un5FpsObjTrack;
using un5h::un5FpsObjTracked;
using un5h::un5FpsPushBegin;
using un5h::un5FpsPushEnd;
using un5h::un5FpsPushScale;
using un5h::un5FpsSkillClock;
using un5h::un5FpsSkillClockHold;
using un5h::un5FpsSkillForceFull;
using un5h::un5FpsSkillNew;
using un5h::un5FpsSkillSpheres;
using un5h::un5FpsSkillTick;
using un5h::un5FpsSkillTrigger;
inline int un5Shift() { return g_un5FpsShift.k >= 1.9f ? 1 : 0; }
inline bool operator==(Un5K s, int shift) { return (s.k >= 1.9f ? 1 : 0) == shift; }
inline bool operator!=(Un5K s, int shift) { return !(s == shift); }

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
