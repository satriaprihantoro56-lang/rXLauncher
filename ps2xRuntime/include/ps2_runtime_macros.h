#ifndef PS2_RUNTIME_MACROS_H
#define PS2_RUNTIME_MACROS_H
#include <cstdint>
#include <cmath>
#include <cstring>
#include <bit>
#if defined(_MSC_VER)
#include <intrin.h>
#elif defined(USE_SSE2NEON)
#include "sse2neon.h"
#else
#include <immintrin.h> // For SSE/AVX intrinsics
#endif

#include "ps2_runtime.h"

static inline int32_t Ps2ExtractEpi32(__m128i v, int index)
{
    switch (index & 3)
    {
    case 0:
        return _mm_extract_epi32(v, 0);
    case 1:
        return _mm_extract_epi32(v, 1);
    case 2:
        return _mm_extract_epi32(v, 2);
    default:
        return _mm_extract_epi32(v, 3);
    }
}

static inline int64_t Ps2ExtractEpi64(__m128i v, int index)
{
    if ((index & 1) == 0)
    {
        return _mm_cvtsi128_si64(v);
    }
    else
    {
        return _mm_extract_epi64(v, 1);
    }
}

static inline uint32_t ps2_clz32(uint32_t x)
{
    return static_cast<uint32_t>(std::countl_zero(x));
}

static inline uint64_t Ps2HiLoToU64(uint64_t hi, uint64_t lo)
{
    return ((hi & 0xFFFFFFFFull) << 32) | (lo & 0xFFFFFFFFull);
}

static inline uint64_t Ps2SignExt32ToU64(uint32_t v)
{
    return (uint64_t)(int64_t)(int32_t)v;
}

// PLZCW: Count leading bits that match the sign bit, minus 1.
// For positive values: count leading zeros minus 1 (excludes sign bit).
// For negative values: count leading ones minus 1 (excludes sign bit).
// Special cases: 0x00000000 -> 31, 0xFFFFFFFF -> 31.
static inline uint32_t ps2_plzcw32(uint32_t x)
{
    if (x == 0 || x == 0xFFFFFFFF)
        return 31;
    if (x & 0x80000000u)
        x = ~x; // If sign bit set, invert to count leading ones as zeros
    return static_cast<uint32_t>(std::countl_zero(x)) - 1;
}

#define PS2_BLENDV_PS(a, b, mask) _mm_blendv_ps((a), (b), (mask))
#define PS2_MIN_EPI32(a, b) _mm_min_epi32((a), (b))
#define PS2_MAX_EPI32(a, b) _mm_max_epi32((a), (b))
#define PS2_SHUFFLE_EPI8(v, mask) _mm_shuffle_epi8((v), (mask))

#define PS2_EXTRACT_EPI32(v, i) Ps2ExtractEpi32((v), (i))
#define PS2_EXTRACT_EPI64(v, i) Ps2ExtractEpi64((v), (i))

#define PS2_EXTRACT_EPI32_0(v) Ps2ExtractEpi32((v), 0)
#define PS2_EXTRACT_EPI32_1(v) Ps2ExtractEpi32((v), 1)
#define PS2_EXTRACT_EPI32_2(v) Ps2ExtractEpi32((v), 2)
#define PS2_EXTRACT_EPI32_3(v) Ps2ExtractEpi32((v), 3)

#define PS2_EXTRACT_EPI64_0(v) Ps2ExtractEpi64((v), 0)
#define PS2_EXTRACT_EPI64_1(v) Ps2ExtractEpi64((v), 1)

// Basic MIPS arithmetic operations
#define ADD32(a, b) ((uint32_t)((a) + (b)))
#define ADD32_OV(rs, rt, result32, overflow)              \
    do                                                    \
    {                                                     \
        int32_t _a = (int32_t)(rs);                       \
        int32_t _b = (int32_t)(rt);                       \
        int32_t _r = _a + _b;                             \
        overflow = (((_a ^ _b) >= 0) && ((_a ^ _r) < 0)); \
        result32 = (uint32_t)_r;                          \
    } while (0);
#define SUB32(a, b) ((uint32_t)((a) - (b)))
#define SUB32_OV(rs, rt, result32, overflow)             \
    do                                                   \
    {                                                    \
        int32_t _a = (int32_t)(rs);                      \
        int32_t _b = (int32_t)(rt);                      \
        int32_t _r = _a - _b;                            \
        overflow = (((_a ^ _b) < 0) && ((_a ^ _r) < 0)); \
        result32 = (uint32_t)_r;                         \
    } while (0);
#define MUL32(a, b) ((uint32_t)((a) * (b)))
#define DIV32(a, b) ((uint32_t)((a) / (b)))
#define AND32(a, b) ((uint32_t)((a) & (b)))
#define OR32(a, b) ((uint32_t)((a) | (b)))
#define XOR32(a, b) ((uint32_t)((a) ^ (b)))
#define NOR32(a, b) ((uint32_t)(~((a) | (b))))
#define SLL32(a, b) ((uint32_t)((a) << (b)))
#define SRL32(a, b) ((uint32_t)((a) >> (b)))
#define SRA32(a, b) ((uint32_t)((int32_t)(a) >> (b)))
#define SLT32(a, b) ((uint32_t)((int32_t)(a) < (int32_t)(b) ? 1 : 0))
#define SLTU32(a, b) ((uint32_t)((a) < (b) ? 1 : 0))

// PS2-specific 128-bit MMI operations
#define PS2_PEXTLW(a, b) _mm_unpacklo_epi32((__m128i)(b), (__m128i)(a))
#define PS2_PEXTUW(a, b) _mm_unpackhi_epi32((__m128i)(b), (__m128i)(a))
#define PS2_PEXTLH(a, b) _mm_unpacklo_epi16((__m128i)(b), (__m128i)(a))
#define PS2_PEXTUH(a, b) _mm_unpackhi_epi16((__m128i)(b), (__m128i)(a))
#define PS2_PEXTLB(a, b) _mm_unpacklo_epi8((__m128i)(b), (__m128i)(a))
#define PS2_PEXTUB(a, b) _mm_unpackhi_epi8((__m128i)(b), (__m128i)(a))
#define PS2_PADDW(a, b) _mm_add_epi32((__m128i)(a), (__m128i)(b))
#define PS2_PSUBW(a, b) _mm_sub_epi32((__m128i)(a), (__m128i)(b))
#define PS2_PMAXW(a, b) PS2_MAX_EPI32((__m128i)(a), (__m128i)(b))
#define PS2_PMINW(a, b) PS2_MIN_EPI32((__m128i)(a), (__m128i)(b))
#define PS2_PADDH(a, b) _mm_add_epi16((__m128i)(a), (__m128i)(b))
#define PS2_PSUBH(a, b) _mm_sub_epi16((__m128i)(a), (__m128i)(b))
#define PS2_PMAXH(a, b) _mm_max_epi16((__m128i)(a), (__m128i)(b))
#define PS2_PMINH(a, b) _mm_min_epi16((__m128i)(a), (__m128i)(b))
#define PS2_PADDB(a, b) _mm_add_epi8((__m128i)(a), (__m128i)(b))
#define PS2_PSUBB(a, b) _mm_sub_epi8((__m128i)(a), (__m128i)(b))
#define PS2_PAND(a, b) _mm_and_si128((__m128i)(a), (__m128i)(b))
#define PS2_POR(a, b) _mm_or_si128((__m128i)(a), (__m128i)(b))
#define PS2_PXOR(a, b) _mm_xor_si128((__m128i)(a), (__m128i)(b))
#define PS2_PNOR(a, b) _mm_xor_si128(_mm_or_si128((__m128i)(a), (__m128i)(b)), _mm_set1_epi32(0xFFFFFFFF))

// PS2 float semantics (EE FPU and VU0 macro mode). The PS2 format has no Inf, NaN or denormals:
//   - exponent 255 is an ordinary exponent, so 0x7F800000 is 2^128 and the largest value is 0x7FFFFFFF;
//   - exponent 0 is zero whatever the mantissa holds;
//   - a result of 2^129 or more saturates to +-0x7FFFFFFF, one below 2^-126 becomes +-0;
//   - x/0 gives +-0x7FFFFFFF.
// A host float cannot hold the exponent-255 values, so anything that touches them is computed in double.
// That path is rare and kept out of line; the inline part is the host operation and a range check.
// One case is left to the host: ADD.S/SUB.S/MUL.S and the vector operations do not look for an operand with
// exponent 0 and a non-zero mantissa, so it takes part with its tiny host value instead of as zero.
// Checked against the hardware results in ps2autotests (tests/cpu/ee_fpu).
#if defined(_MSC_VER)
#define PS2_FLOAT_NOINLINE __declspec(noinline)
#else
#define PS2_FLOAT_NOINLINE __attribute__((noinline))
#endif

// NSUN5: with HL_FLOAT_LOG=1, the float operations whose PS2 result needs care are counted by the host address
// in the recompiled function (an operand or result with exponent 255, a zero divisor, a compare with an exponent-255
// operand, which the host sees as Inf or NaN, and a cvt.w.s the host rounds where the EE truncates); the counts go to
// the log every 300 vsyncs (hl_float_report). where == nullptr takes the caller of hl_float_note
enum class HlFloatEvent : uint8_t
{
    Exp255,
    DivZero,
    Compare255,
    CvtRound,
    CvtRange,
    VuDivZero,
    VuSqrtNeg,
    Count
};
void hl_float_note(HlFloatEvent kind, const void *where = nullptr);
void hl_float_report(uint64_t vsyncTick);

constexpr uint32_t PS2_FLOAT_MAX_BITS = 0x7FFFFFFFu;
constexpr uint32_t PS2_FLOAT_EXP_MASK = 0x7F800000u;
constexpr uint32_t PS2_FLOAT_SIGN_MASK = 0x80000000u;

// True when a host float operation cannot be trusted with x: exponent 255, or exponent 0 with a mantissa.
inline bool ps2_fspecial(float x)
{
    const uint32_t t = std::bit_cast<uint32_t>(x) & 0x7FFFFFFFu;
    return t != 0u && (t - 0x00800000u) >= 0x7F000000u;
}

inline bool ps2_fexp255(float x)
{
    return (std::bit_cast<uint32_t>(x) & 0x7F800000u) == 0x7F800000u;
}

// HL_FLOAT_LOG: a compare with an exponent-255 operand (Inf or NaN to the host, a big number to the PS2)
inline void ps2_fcmp_audit(float a, float b)
{
    if (ps2_fexp255(a) | ps2_fexp255(b))
        hl_float_note(HlFloatEvent::Compare255);
}

// cvt.w.s on the EE: always truncates, whatever the rounding mode, and saturates out of range (exponent 158 and up,
// Inf and NaN patterns included) by the sign of the operand.
inline int32_t ps2_cvt_w_s(float a)
{
    const uint32_t bits = std::bit_cast<uint32_t>(a);
    if ((bits & 0x7F800000u) >= 0x4F000000u)
    {
        hl_float_note(HlFloatEvent::CvtRange);
        return (bits & 0x80000000u) != 0u ? INT32_MIN : INT32_MAX;
    }
    return static_cast<int32_t>(a);
}

inline double ps2_to_double(float x)
{
    uint32_t b = std::bit_cast<uint32_t>(x);
    const uint32_t exponent = b & PS2_FLOAT_EXP_MASK;
    if (exponent == 0u)
        return static_cast<double>(std::bit_cast<float>(b & PS2_FLOAT_SIGN_MASK));
    if (exponent == PS2_FLOAT_EXP_MASK)
        return static_cast<double>(std::bit_cast<float>(b - 0x00800000u)) * 2.0;
    return static_cast<double>(x);
}

// Rounding. The EE's FPU and the VU round toward zero (PCSX2: the EE's and the VUs' MXCSR in Chop mode, Pcsx2Config.cpp; the
// hardware the same), with denormal operands taken as zero. Only the FPU's DIV.S rounds to nearest (PCSX2's FPUDivFPCR).
// The host computes to nearest; the helpers below take its result and, when it went away from zero, step it one unit back
// toward zero. That is done per operation, never in the thread's MXCSR/FPCR: the BT3-Recomp saw a global round-toward-
// zero break menus and loading (docs/plano.md, "Correto primeiro").
inline float ps2_step_toward_zero(float r)
{
    // r is finite and not zero: one unit less in magnitude is one less in the pattern, whatever the sign
    return std::bit_cast<float>(std::bit_cast<uint32_t>(r) - 1u);
}

// x with exponent 0 is +-0 (the PS2 and PCSX2's DAZ)
inline float ps2_daz(float x)
{
    const uint32_t b = std::bit_cast<uint32_t>(x);
    return (b & PS2_FLOAT_EXP_MASK) == 0u ? std::bit_cast<float>(b & PS2_FLOAT_SIGN_MASK) : x;
}

// The EE's adder has a single guard bit: the smaller operand loses the mantissa bits that would be shifted past it
// (PCSX2 iFPU.cpp FPU_ADD_SUB, on by default). Exponents 25 or more apart leave the smaller one as its sign alone.
// Only for ADD.S/SUB.S and the additions of MADD/MSUB; the VU's adder is not emulated so by PCSX2.
inline void ps2_guard_mask(uint32_t &a, uint32_t &b)
{
    const int d = static_cast<int>((a >> 23) & 0xFFu) - static_cast<int>((b >> 23) & 0xFFu);
    if (d >= 25)
        b &= PS2_FLOAT_SIGN_MASK;
    else if (d > 0)
        b &= 0xFFFFFFFFu << (d - 1);
    else if (d <= -25)
        a &= PS2_FLOAT_SIGN_MASK;
    else if (d < 0)
        a &= 0xFFFFFFFFu << (-d - 1);
}

inline float ps2_from_double(double d, bool nearest = false)
{
    const double magnitude = std::fabs(d);
    const uint32_t sign = std::signbit(d) ? PS2_FLOAT_SIGN_MASK : 0u;
    if (magnitude >= 0x1p129)
        return std::bit_cast<float>(sign | PS2_FLOAT_MAX_BITS);
    if (magnitude < 0x1p-126)
        return std::bit_cast<float>(sign);
    if (magnitude >= 0x1p128)
    {
        // Convert one exponent lower, then put the exponent back as 255.
        float h = static_cast<float>(d * 0.5);
        if (!nearest && std::fabs(static_cast<double>(h)) > magnitude * 0.5)
            h = ps2_step_toward_zero(h);
        const uint32_t b = std::bit_cast<uint32_t>(h);
        if ((b & PS2_FLOAT_EXP_MASK) == PS2_FLOAT_EXP_MASK)
            return std::bit_cast<float>(sign | PS2_FLOAT_MAX_BITS);
        return std::bit_cast<float>(b + 0x00800000u);
    }
    float f = static_cast<float>(d);
    if (!nearest && std::fabs(static_cast<double>(f)) > magnitude)
    {
        // (the host's Inf from rounding up to 2^128 steps back to the largest float below it)
        f = ps2_step_toward_zero(f);
        if ((std::bit_cast<uint32_t>(f) & PS2_FLOAT_EXP_MASK) == 0u)
            return std::bit_cast<float>(sign);
    }
    // A value that rounds up to 2^128 comes out as the host's Inf pattern, which is 2^128 on the PS2.
    return f;
}

PS2_FLOAT_NOINLINE inline float ps2_fadd_slow(float a, float b)
{
    // Zero operands and results end up here too; the host result is right for them.
    const float r = a + b;
    if (!(ps2_fspecial(a) | ps2_fspecial(b) | ps2_fspecial(r)))
        return r;
    if (ps2_fexp255(a) | ps2_fexp255(b) | ps2_fexp255(r))
        hl_float_note(HlFloatEvent::Exp255, __builtin_return_address(0));
    return ps2_from_double(ps2_to_double(ps2_daz(a)) + ps2_to_double(ps2_daz(b)));
}

PS2_FLOAT_NOINLINE inline float ps2_fsub_slow(float a, float b)
{
    // Zero operands and results end up here too; the host result is right for them.
    const float r = a - b;
    if (!(ps2_fspecial(a) | ps2_fspecial(b) | ps2_fspecial(r)))
        return r;
    if (ps2_fexp255(a) | ps2_fexp255(b) | ps2_fexp255(r))
        hl_float_note(HlFloatEvent::Exp255, __builtin_return_address(0));
    return ps2_from_double(ps2_to_double(ps2_daz(a)) - ps2_to_double(ps2_daz(b)));
}

PS2_FLOAT_NOINLINE inline float ps2_fmul_slow(float a, float b)
{
    // Zero operands and results end up here too; the host result is right for them.
    const float r = a * b;
    if (!(ps2_fspecial(a) | ps2_fspecial(b) | ps2_fspecial(r)))
        return r;
    if (ps2_fexp255(a) | ps2_fexp255(b) | ps2_fexp255(r))
        hl_float_note(HlFloatEvent::Exp255, __builtin_return_address(0));
    return ps2_from_double(ps2_to_double(ps2_daz(a)) * ps2_to_double(ps2_daz(b)));
}

// A zero divisor gives +-max with the sign of fs xor ft. nearest: the FPU's DIV.S; otherwise toward zero (the VU's DIV).
PS2_FLOAT_NOINLINE inline float ps2_fdiv_slow(float a, float b, bool nearest = true)
{
    const uint32_t ua = std::bit_cast<uint32_t>(a);
    const uint32_t ub = std::bit_cast<uint32_t>(b);
    if ((ub & PS2_FLOAT_EXP_MASK) == 0u)
    {
        hl_float_note(HlFloatEvent::DivZero, __builtin_return_address(0));
        return std::bit_cast<float>(((ua ^ ub) & PS2_FLOAT_SIGN_MASK) | PS2_FLOAT_MAX_BITS);
    }
    if ((ua & PS2_FLOAT_EXP_MASK) == 0u)
        return std::bit_cast<float>((ua ^ ub) & PS2_FLOAT_SIGN_MASK);
    if (ps2_fexp255(a) | ps2_fexp255(b))
        hl_float_note(HlFloatEvent::Exp255, __builtin_return_address(0));
    return ps2_from_double(ps2_to_double(a) / ps2_to_double(b), nearest);
}

// sqrt(|ft|); the result is never negative, sqrt(-0) is +0. nearest: the FPU's SQRT.S (PCSX2 iFPU.cpp recSQRT_S_xmm
// switches to nearest for it); otherwise toward zero (the VU's SQRT)
PS2_FLOAT_NOINLINE inline float ps2_fsqrt_slow(float a, bool nearest = false)
{
    if ((std::bit_cast<uint32_t>(a) & PS2_FLOAT_EXP_MASK) == 0u)
        return 0.0f;
    return ps2_from_double(std::sqrt(std::fabs(ps2_to_double(a))), nearest);
}

// fs / sqrt(|ft|). The sign of ft is ignored everywhere, so a zero ft gives +-max with the sign of fs alone.
PS2_FLOAT_NOINLINE inline float ps2_frsqrt_slow(float a, float b)
{
    if ((std::bit_cast<uint32_t>(b) & PS2_FLOAT_EXP_MASK) == 0u)
        return std::bit_cast<float>((std::bit_cast<uint32_t>(a) & PS2_FLOAT_SIGN_MASK) | PS2_FLOAT_MAX_BITS);
    if ((std::bit_cast<uint32_t>(a) & PS2_FLOAT_EXP_MASK) == 0u)
        return std::bit_cast<float>(std::bit_cast<uint32_t>(a) & PS2_FLOAT_SIGN_MASK);
    // The root is rounded to a float before the division, as on the hardware; both toward zero.
    const float root = ps2_from_double(std::sqrt(std::fabs(ps2_to_double(b))));
    return ps2_from_double(ps2_to_double(a) / static_cast<double>(root));
}

// True when a, b and the host result r are all normal numbers, so r is also the PS2 result.
inline bool ps2_fall_normal(float a, float b, float r)
{
    // Doubling drops the sign; adding one exponent step wraps exponent 255 round to 0 next to exponent 0.
    const uint32_t sa = std::bit_cast<uint32_t>(a) * 2u + 0x01000000u;
    const uint32_t sb = std::bit_cast<uint32_t>(b) * 2u + 0x01000000u;
    const uint32_t sr = std::bit_cast<uint32_t>(r) * 2u + 0x01000000u;
    uint32_t lowest = sa < sb ? sa : sb;
    lowest = lowest < sr ? lowest : sr;
    return lowest >= 0x02000000u;
}

// The same test on the result alone. An exponent-255 operand always leaves exponent 255 in the host result
// of an addition, subtraction or multiplication (Inf or NaN), so this finds those operands as well.
inline bool ps2_fnormal(float r)
{
    return (std::bit_cast<uint32_t>(r) * 2u + 0x01000000u) >= 0x02000000u;
}

// r = a + b to nearest (both normal or zero, r normal): toward zero instead. TwoSum gives the exact error.
inline float ps2_chop_sum(float a, float b, float r)
{
    const float bb = r - a;
    const float err = (a - (r - bb)) + (b - bb);
    if (err != 0.0f && std::signbit(err) != std::signbit(r))
    {
        r = ps2_step_toward_zero(r);
        if ((std::bit_cast<uint32_t>(r) & PS2_FLOAT_EXP_MASK) == 0u)
            return std::bit_cast<float>(std::bit_cast<uint32_t>(r) & PS2_FLOAT_SIGN_MASK);
    }
    return r;
}

// r = a * b to nearest, r normal: toward zero instead (the fused a*b - r is exact while it is not below the denormals;
// for small results the product is taken exactly in double instead)
inline float ps2_chop_product(float a, float b, float r)
{
    if ((std::bit_cast<uint32_t>(r) & PS2_FLOAT_EXP_MASK) < (48u << 23))
        return ps2_from_double(static_cast<double>(a) * static_cast<double>(b));
    const float err = std::fma(a, b, -r);
    if (err != 0.0f && std::signbit(err) != std::signbit(r))
    {
        r = ps2_step_toward_zero(r);
        if ((std::bit_cast<uint32_t>(r) & PS2_FLOAT_EXP_MASK) == 0u)
            return std::bit_cast<float>(std::bit_cast<uint32_t>(r) & PS2_FLOAT_SIGN_MASK);
    }
    return r;
}

// r = a / b to nearest, r normal: toward zero instead (the remainder a - r*b is exact while it is not below the
// denormals; a small a is scaled up together with b first, which leaves the quotient as it is)
inline float ps2_chop_quotient(float a, float b, float r)
{
    if ((std::bit_cast<uint32_t>(a) & PS2_FLOAT_EXP_MASK) < (48u << 23))
    {
        if ((std::bit_cast<uint32_t>(b) & PS2_FLOAT_EXP_MASK) > (190u << 23))
            return std::bit_cast<float>(std::bit_cast<uint32_t>(r) & PS2_FLOAT_SIGN_MASK); // |a/b| < 2^-126
        a *= 0x1p64f;
        b *= 0x1p64f;
    }
    const float rem = std::fma(-r, b, a);
    if (rem != 0.0f && (std::signbit(rem) != std::signbit(b)) != std::signbit(r))
    {
        r = ps2_step_toward_zero(r);
        if ((std::bit_cast<uint32_t>(r) & PS2_FLOAT_EXP_MASK) == 0u)
            return std::bit_cast<float>(std::bit_cast<uint32_t>(r) & PS2_FLOAT_SIGN_MASK);
    }
    return r;
}

// sqrt(x) of a normal x >= 0 toward zero (r*r is exact in double)
inline float ps2_chop_root(float x)
{
    float r = std::sqrt(x);
    if (static_cast<double>(r) * static_cast<double>(r) > static_cast<double>(x))
        r = ps2_step_toward_zero(r);
    return r;
}

// The plain operations with denormal operands as zero and rounded toward zero (vector lanes and the FPU's MUL)
inline float ps2_fadd_rz(float a, float b)
{
    a = ps2_daz(a);
    b = ps2_daz(b);
    const float r = a + b;
    return ps2_fnormal(r) ? ps2_chop_sum(a, b, r) : ps2_fadd_slow(a, b);
}

inline float ps2_fadd(float a, float b)
{
    uint32_t ua = std::bit_cast<uint32_t>(a), ub = std::bit_cast<uint32_t>(b);
    ps2_guard_mask(ua, ub);
    return ps2_fadd_rz(std::bit_cast<float>(ua), std::bit_cast<float>(ub));
}

inline float ps2_fsub(float a, float b)
{
    uint32_t ua = std::bit_cast<uint32_t>(a), ub = std::bit_cast<uint32_t>(b);
    ps2_guard_mask(ua, ub);
    return ps2_fadd_rz(std::bit_cast<float>(ua), std::bit_cast<float>(ub ^ PS2_FLOAT_SIGN_MASK));
}

inline float ps2_fmul(float a, float b)
{
    a = ps2_daz(a);
    b = ps2_daz(b);
    const float r = a * b;
    return ps2_fnormal(r) ? ps2_chop_product(a, b, r) : ps2_fmul_slow(a, b);
}

// DIV.S: to nearest
inline float ps2_fdiv(float a, float b)
{
    const float r = a / b;
    return ps2_fall_normal(a, b, r) ? r : ps2_fdiv_slow(a, b);
}

// the VU's DIV: toward zero
inline float ps2_vu_div(float a, float b)
{
    const float r = a / b;
    return ps2_fall_normal(a, b, r) ? ps2_chop_quotient(a, b, r) : ps2_fdiv_slow(a, b, false);
}

// SQRT.S: to nearest
inline float ps2_fsqrt(float a)
{
    const float x = std::fabs(a);
    return ps2_fall_normal(x, x, x) ? std::sqrt(x) : ps2_fsqrt_slow(a, true);
}

// the VU's SQRT: toward zero
inline float ps2_vu_sqrt(float a)
{
    const float x = std::fabs(a);
    return ps2_fall_normal(x, x, x) ? ps2_chop_root(x) : ps2_fsqrt_slow(a);
}

inline float ps2_frsqrt(float a, float b)
{
    const float x = std::fabs(b);
    if (!ps2_fall_normal(a, x, x))
        return ps2_frsqrt_slow(a, b);
    const float root = ps2_chop_root(x);
    const float r = a / root;
    return ps2_fnormal(r) ? ps2_chop_quotient(a, root, r) : ps2_frsqrt_slow(a, b);
}

// CVT.S.W toward zero (an int above 2^24 loses its low bits by truncation)
inline float ps2_cvt_s_w(int32_t v)
{
    float f = static_cast<float>(v);
    if (std::fabs(static_cast<double>(f)) > std::fabs(static_cast<double>(v)))
        f = ps2_step_toward_zero(f);
    return f;
}

// C.EQ/LT/LE: the patterns compare as sign and magnitude, exponent 0 being zero (+0 == -0) and exponent 255 an ordinary,
// largest exponent (the host would see Inf or NaN)
inline int32_t ps2_fcmp_key(float x)
{
    const uint32_t b = std::bit_cast<uint32_t>(x);
    const int32_t m = (b & PS2_FLOAT_EXP_MASK) == 0u ? 0 : static_cast<int32_t>(b & 0x7FFFFFFFu);
    return (b & PS2_FLOAT_SIGN_MASK) != 0u ? -m : m;
}

enum class Ps2VecOp
{
    Add,
    Sub,
    Mul
};

// Lane by lane through the scalar helpers; reached when a result lane has exponent 255 (and for small products).
PS2_FLOAT_NOINLINE inline __m128 ps2_vslow(__m128 a, __m128 b, Ps2VecOp op)
{
    alignas(16) float la[4], lb[4], lr[4];
    _mm_store_ps(la, a);
    _mm_store_ps(lb, b);
    // (the scalar helpers note exponent 255 themselves)
    for (int i = 0; i < 4; ++i)
    {
        switch (op)
        {
        case Ps2VecOp::Add:
            lr[i] = ps2_fadd_rz(la[i], lb[i]);
            break;
        case Ps2VecOp::Sub:
            lr[i] = ps2_fadd_rz(la[i], -lb[i]);
            break;
        default:
            lr[i] = ps2_fmul(la[i], lb[i]);
            break;
        }
    }
    return _mm_load_ps(lr);
}

// Lanes with exponent 0 become +-0 (denormal operands are zero on the VU too)
inline __m128 ps2_vdaz(__m128 x)
{
    const __m128i bits = _mm_castps_si128(x);
    const __m128i zeroExp = _mm_cmpeq_epi32(_mm_and_si128(bits, _mm_set1_epi32(0x7F800000)), _mm_setzero_si128());
    return _mm_castsi128_ps(_mm_andnot_si128(_mm_and_si128(zeroExp, _mm_set1_epi32(0x7FFFFFFF)), bits));
}

// r: the host result to nearest; err: the exact error of it (a op b - r). The lanes that went away from zero step one
// unit back; then exponent-0 results are flushed to +-0.
inline __m128 ps2_vchop(__m128 r, __m128 err)
{
    const __m128i rb = _mm_castps_si128(r);
    const __m128i nonzero = _mm_castps_si128(_mm_cmpneq_ps(err, _mm_setzero_ps()));
    const __m128i opposite = _mm_srai_epi32(_mm_xor_si128(_mm_castps_si128(err), rb), 31);
    __m128i out = _mm_add_epi32(rb, _mm_and_si128(nonzero, opposite)); // + (-1)
    const __m128i zeroExp = _mm_cmpeq_epi32(_mm_and_si128(out, _mm_set1_epi32(0x7F800000)), _mm_setzero_si128());
    return _mm_castsi128_ps(_mm_andnot_si128(_mm_and_si128(zeroExp, _mm_set1_epi32(0x7FFFFFFF)), out));
}

// NSUN5: a lane of a compare's result is set. On arm64 one UMAXV: the NEON shim's _mm_movemask_epi8 is ten
// instructions, and the VU0 macro ADD/MUL ran it once or twice each (13000 of them in the game's code, 2026-11-12)
inline bool ps2_vany(__m128i m)
{
#if defined(__aarch64__)
    return vmaxvq_u32(vreinterpretq_u32_s64(m)) != 0u;
#else
    return _mm_movemask_epi8(m) != 0;
#endif
}

inline __m128i ps2_vexp255(__m128 r)
{
    const __m128i expMask = _mm_set1_epi32(0x7F800000);
    const __m128i rexp = _mm_and_si128(_mm_castps_si128(r), expMask);
    return _mm_cmpeq_epi32(rexp, expMask);
}

inline bool ps2_vany_exp255(__m128 r)
{
    return ps2_vany(ps2_vexp255(r));
}

// VU0 macro ADD/SUB/MUL: denormal operands as zero, rounded toward zero (PCSX2's VU0 MXCSR), exponent 255 as on the
// hardware (the double path), exponent-0 results flushed
inline __m128 ps2_vadd(__m128 a, __m128 b)
{
    a = ps2_vdaz(a);
    b = ps2_vdaz(b);
    const __m128 r = _mm_add_ps(a, b);
    if (ps2_vany_exp255(r))
        return ps2_vslow(a, b, Ps2VecOp::Add);
    const __m128 bb = _mm_sub_ps(r, a);
    const __m128 err = _mm_add_ps(_mm_sub_ps(a, _mm_sub_ps(r, bb)), _mm_sub_ps(b, bb));
    return ps2_vchop(r, err);
}

inline __m128 ps2_vsub(__m128 a, __m128 b)
{
    return ps2_vadd(a, _mm_xor_ps(b, _mm_castsi128_ps(_mm_set1_epi32(static_cast<int>(0x80000000u)))));
}

inline __m128 ps2_vmul(__m128 a, __m128 b)
{
    a = ps2_vdaz(a);
    b = ps2_vdaz(b);
    const __m128 r = _mm_mul_ps(a, b);
    // exponent 255, or a small non-zero result (its exact error would fall below the denormals): lane by lane
    const __m128i rabs = _mm_and_si128(_mm_castps_si128(r), _mm_set1_epi32(0x7FFFFFFF));
    const __m128i small = _mm_andnot_si128(_mm_cmpeq_epi32(rabs, _mm_setzero_si128()),
                                           _mm_cmplt_epi32(rabs, _mm_set1_epi32(48 << 23)));
    if (ps2_vany(_mm_or_si128(ps2_vexp255(r), small)))
        return ps2_vslow(a, b, Ps2VecOp::Mul);
#if defined(__aarch64__)
    // (Android: the SSE names come from a NEON shim without _mm_fmadd_ps; vfmaq_f32 is the same fused a * b - r)
    const __m128 err = vfmaq_f32(vnegq_f32(r), a, b);
#elif defined(__FMA__)
    const __m128 err = _mm_fmadd_ps(a, b, _mm_xor_ps(r, _mm_castsi128_ps(_mm_set1_epi32(static_cast<int>(0x80000000u)))));
#else
    alignas(16) float la[4], lb[4], lr[4], le[4];
    _mm_store_ps(la, a);
    _mm_store_ps(lb, b);
    _mm_store_ps(lr, r);
    for (int i = 0; i < 4; ++i)
        le[i] = std::fma(la[i], lb[i], -lr[i]);
    const __m128 err = _mm_load_ps(le);
#endif
    return ps2_vchop(r, err);
}

// PS2 VU (Vector Unit) operations
#define PS2_VADD(a, b) ps2_vadd((__m128)(a), (__m128)(b))
#define PS2_VSUB(a, b) ps2_vsub((__m128)(a), (__m128)(b))
#define PS2_VMUL(a, b) ps2_vmul((__m128)(a), (__m128)(b))
#define PS2_VDIV(a, b) _mm_div_ps((__m128)(a), (__m128)(b))

// VFTOI: truncates and saturates by the sign of the operand; the host gives 0x80000000 for every overflow.
inline __m128 ps2_vftoi(__m128 src, float scale)
{
    const __m128i host = _mm_cvttps_epi32(_mm_mul_ps(src, _mm_set1_ps(scale)));
    const __m128i overflow = _mm_cmpeq_epi32(host, _mm_set1_epi32(INT32_MIN));
    const __m128i negative = _mm_srai_epi32(_mm_castps_si128(src), 31);
    return _mm_castsi128_ps(_mm_xor_si128(host, _mm_andnot_si128(negative, overflow)));
}
#define PS2_VMULQ(a, q) _mm_mul_ps((__m128)(a), _mm_set1_ps(q))
#define PS2_VBLEND(a, b, mask) PS2_BLENDV_PS((__m128)(a), (__m128)(b), (__m128)(mask))

// Memory access helpers - Hybrid Fast/Slow Path
// Fast path: Direct RDRAM access (masked).
// Slow path: Full runtime->Load/Store

// NSUN5: always, since the guest RAM has 64 bytes past its 32 MB (PS2Memory::initialize). An aligned access never
// crosses the end; an unaligned one across it (no game does that) lands in those bytes instead of wrapping to address 0.
// The test was a compare and a branch on every load and store of the generated code (2026-11-12).
static inline bool Ps2FastRangeIsContiguous(uint32_t offset, uint32_t bytes)
{
    (void)offset;
    (void)bytes;
    return true;
}

static inline uint8_t Ps2FastRead8(const uint8_t *rdram, uint32_t addr)
{
    return rdram[addr & PS2_RAM_MASK];
}

static inline uint16_t Ps2FastRead16(const uint8_t *rdram, uint32_t addr)
{
    const uint32_t offset = addr & PS2_RAM_MASK;
    if (!Ps2FastRangeIsContiguous(offset, sizeof(uint16_t)))
    {
        uint8_t wrapped[sizeof(uint16_t)];
        for (uint32_t i = 0; i < sizeof(uint16_t); ++i)
        {
            wrapped[i] = rdram[(offset + i) & PS2_RAM_MASK];
        }
        uint16_t value;
        std::memcpy(&value, wrapped, sizeof(value));
        return value;
    }

    uint16_t value;
    std::memcpy(&value, rdram + offset, sizeof(value));
    return value;
}

static inline uint32_t Ps2FastRead32(const uint8_t *rdram, uint32_t addr)
{
    const uint32_t offset = addr & PS2_RAM_MASK;
    if (!Ps2FastRangeIsContiguous(offset, sizeof(uint32_t)))
    {
        uint8_t wrapped[sizeof(uint32_t)];
        for (uint32_t i = 0; i < sizeof(uint32_t); ++i)
        {
            wrapped[i] = rdram[(offset + i) & PS2_RAM_MASK];
        }
        uint32_t value;
        std::memcpy(&value, wrapped, sizeof(value));
        return value;
    }

    uint32_t value;
    std::memcpy(&value, rdram + offset, sizeof(value));
    return value;
}

static inline uint64_t Ps2FastRead64(const uint8_t *rdram, uint32_t addr)
{
    const uint32_t offset = addr & PS2_RAM_MASK;
    if (!Ps2FastRangeIsContiguous(offset, sizeof(uint64_t)))
    {
        uint8_t wrapped[sizeof(uint64_t)];
        for (uint32_t i = 0; i < sizeof(uint64_t); ++i)
        {
            wrapped[i] = rdram[(offset + i) & PS2_RAM_MASK];
        }
        uint64_t value;
        std::memcpy(&value, wrapped, sizeof(value));
        return value;
    }

    uint64_t value;
    std::memcpy(&value, rdram + offset, sizeof(value));
    return value;
}

static inline __m128i Ps2FastRead128(const uint8_t *rdram, uint32_t addr)
{
    const uint32_t offset = addr & PS2_RAM_MASK;
    if (!Ps2FastRangeIsContiguous(offset, sizeof(__m128i)))
    {
        alignas(16) uint8_t wrapped[sizeof(__m128i)];
        for (uint32_t i = 0; i < sizeof(__m128i); ++i)
        {
            wrapped[i] = rdram[(offset + i) & PS2_RAM_MASK];
        }
        __m128i value;
        std::memcpy(&value, wrapped, sizeof(value));
        return value;
    }

    __m128i value;
    std::memcpy(&value, rdram + offset, sizeof(value));
    return value;
}

#if defined(HL_WATCH_BUILD)
// NSUN5 (lab builds only): the generated code's fast stores, for HL_WATCH (host/hl_watch.cpp, patch 0061)
namespace hl_watch
{
    extern uint32_t g_addr;
    void hitFast(uint32_t addr, uint32_t size, uint64_t value);
}
#define HL_WATCH_FAST(addr, size, value)                                                         \
    do                                                                                           \
    {                                                                                            \
        const uint32_t hlwA = (addr) & PS2_RAM_MASK;                                             \
        if (hlwA < hl_watch::g_addr + 8u && hlwA + (size) > hl_watch::g_addr)                    \
            hl_watch::hitFast(hlwA, (size), (value));                                            \
    } while (0)
#else
#define HL_WATCH_FAST(addr, size, value) ((void)0)
#endif

static inline void Ps2FastWrite8(uint8_t *rdram, uint32_t addr, uint8_t value)
{
    HL_WATCH_FAST(addr, 1u, value);
    rdram[addr & PS2_RAM_MASK] = value;
}

static inline void Ps2FastWrite16(uint8_t *rdram, uint32_t addr, uint16_t value)
{
    HL_WATCH_FAST(addr, 2u, value);
    const uint32_t offset = addr & PS2_RAM_MASK;
    if (!Ps2FastRangeIsContiguous(offset, sizeof(uint16_t)))
    {
        uint8_t wrapped[sizeof(uint16_t)];
        std::memcpy(wrapped, &value, sizeof(value));
        for (uint32_t i = 0; i < sizeof(uint16_t); ++i)
        {
            rdram[(offset + i) & PS2_RAM_MASK] = wrapped[i];
        }
        return;
    }
    std::memcpy(rdram + offset, &value, sizeof(value));
}

static inline void Ps2FastWrite32(uint8_t *rdram, uint32_t addr, uint32_t value)
{
    HL_WATCH_FAST(addr, 4u, value);
    const uint32_t offset = addr & PS2_RAM_MASK;
    if (!Ps2FastRangeIsContiguous(offset, sizeof(uint32_t)))
    {
        uint8_t wrapped[sizeof(uint32_t)];
        std::memcpy(wrapped, &value, sizeof(value));
        for (uint32_t i = 0; i < sizeof(uint32_t); ++i)
        {
            rdram[(offset + i) & PS2_RAM_MASK] = wrapped[i];
        }
        return;
    }
    std::memcpy(rdram + offset, &value, sizeof(value));
}

static inline void Ps2FastWrite64(uint8_t *rdram, uint32_t addr, uint64_t value)
{
    HL_WATCH_FAST(addr, 8u, value);
    const uint32_t offset = addr & PS2_RAM_MASK;
    if (!Ps2FastRangeIsContiguous(offset, sizeof(uint64_t)))
    {
        uint8_t wrapped[sizeof(uint64_t)];
        std::memcpy(wrapped, &value, sizeof(value));
        for (uint32_t i = 0; i < sizeof(uint64_t); ++i)
        {
            rdram[(offset + i) & PS2_RAM_MASK] = wrapped[i];
        }
        return;
    }
    std::memcpy(rdram + offset, &value, sizeof(value));
}

static inline void Ps2FastWrite128(uint8_t *rdram, uint32_t addr, __m128i value)
{
    HL_WATCH_FAST(addr, 16u, static_cast<uint64_t>(_mm_cvtsi128_si64(value)));
    const uint32_t offset = addr & PS2_RAM_MASK;
    if (!Ps2FastRangeIsContiguous(offset, sizeof(__m128i)))
    {
        alignas(16) uint8_t wrapped[sizeof(__m128i)];
        std::memcpy(wrapped, &value, sizeof(value));
        for (uint32_t i = 0; i < sizeof(__m128i); ++i)
        {
            rdram[(offset + i) & PS2_RAM_MASK] = wrapped[i];
        }
        return;
    }
    std::memcpy(rdram + offset, &value, sizeof(value));
}

#define FAST_READ8(addr) Ps2FastRead8(rdram, (uint32_t)(addr))
#define FAST_READ16(addr) Ps2FastRead16(rdram, (uint32_t)(addr))
#define FAST_READ32(addr) Ps2FastRead32(rdram, (uint32_t)(addr))
#define FAST_READ64(addr) Ps2FastRead64(rdram, (uint32_t)(addr))
#define FAST_READ128(addr) Ps2FastRead128(rdram, (uint32_t)(addr))

#define FAST_WRITE8(addr, val) Ps2FastWrite8(rdram, (uint32_t)(addr), (uint8_t)(val))
#define FAST_WRITE16(addr, val) Ps2FastWrite16(rdram, (uint32_t)(addr), (uint16_t)(val))
#define FAST_WRITE32(addr, val) Ps2FastWrite32(rdram, (uint32_t)(addr), (uint32_t)(val))
#define FAST_WRITE64(addr, val) Ps2FastWrite64(rdram, (uint32_t)(addr), (uint64_t)(val))
#define FAST_WRITE128(addr, val) Ps2FastWrite128(rdram, (uint32_t)(addr), (val))

#define READ8(addr) ([&]() -> uint8_t {                       \
    uint32_t _addr = (uint32_t)(addr);                        \
    return PS2Runtime::isSpecialAddress(_addr)                \
        ? runtime->Load8(rdram, ctx, _addr)                   \
        : FAST_READ8(_addr); }())

#define READ16(addr) ([&]() -> uint16_t {                     \
    uint32_t _addr = (uint32_t)(addr);                        \
    return PS2Runtime::isSpecialAddress(_addr)                \
        ? runtime->Load16(rdram, ctx, _addr)                  \
        : FAST_READ16(_addr); }())

#define READ32(addr) ([&]() -> uint32_t {                     \
    uint32_t _addr = (uint32_t)(addr);                        \
    return PS2Runtime::isSpecialAddress(_addr)                \
        ? runtime->Load32(rdram, ctx, _addr)                  \
        : FAST_READ32(_addr); }())

#define READ64(addr) ([&]() -> uint64_t {                     \
    uint32_t _addr = (uint32_t)(addr);                        \
    return PS2Runtime::isSpecialAddress(_addr)                \
        ? runtime->Load64(rdram, ctx, _addr)                  \
        : FAST_READ64(_addr); }())

#define READ128(addr) ([&]() -> __m128i {                     \
    uint32_t _addr = (uint32_t)(addr);                        \
    return PS2Runtime::isSpecialAddress(_addr)                \
        ? runtime->Load128(rdram, ctx, _addr)                 \
        : FAST_READ128(_addr); }())

#define WRITE8(addr, val)                                                            \
    do                                                                               \
    {                                                                                \
        uint32_t _addr = (addr);                                                     \
        if (PS2Runtime::isSpecialAddress(_addr))                                     \
            runtime->Store8(rdram, ctx, _addr, (val));                               \
        else                                                                         \
        {                                                                            \
            ps2TraceGuestWrite(rdram, _addr, 1u, (uint8_t)(val), 0u, "WRITE8", ctx); \
            FAST_WRITE8(_addr, (val));                                               \
        }                                                                            \
    } while (0)

#define WRITE16(addr, val)                                                             \
    do                                                                                 \
    {                                                                                  \
        uint32_t _addr = (addr);                                                       \
        if (PS2Runtime::isSpecialAddress(_addr))                                       \
            runtime->Store16(rdram, ctx, _addr, (val));                                \
        else                                                                           \
        {                                                                              \
            ps2TraceGuestWrite(rdram, _addr, 2u, (uint16_t)(val), 0u, "WRITE16", ctx); \
            FAST_WRITE16(_addr, (val));                                                \
        }                                                                              \
    } while (0)

#define WRITE32(addr, val)                                                             \
    do                                                                                 \
    {                                                                                  \
        uint32_t _addr = (addr);                                                       \
        if (PS2Runtime::isSpecialAddress(_addr))                                       \
            runtime->Store32(rdram, ctx, _addr, (val));                                \
        else                                                                           \
        {                                                                              \
            ps2TraceGuestWrite(rdram, _addr, 4u, (uint32_t)(val), 0u, "WRITE32", ctx); \
            FAST_WRITE32(_addr, (val));                                                \
        }                                                                              \
    } while (0)

#define WRITE64(addr, val)                                                             \
    do                                                                                 \
    {                                                                                  \
        uint32_t _addr = (addr);                                                       \
        if (PS2Runtime::isSpecialAddress(_addr))                                       \
            runtime->Store64(rdram, ctx, _addr, (val));                                \
        else                                                                           \
        {                                                                              \
            ps2TraceGuestWrite(rdram, _addr, 8u, (uint64_t)(val), 0u, "WRITE64", ctx); \
            FAST_WRITE64(_addr, (val));                                                \
        }                                                                              \
    } while (0)

#define WRITE128(addr, val)                                                          \
    do                                                                               \
    {                                                                                \
        uint32_t _addr = (addr);                                                     \
        __m128i _value = (val);                                                      \
        if (PS2Runtime::isSpecialAddress(_addr))                                     \
            runtime->Store128(rdram, ctx, _addr, _value);                            \
        else                                                                         \
        {                                                                            \
            const uint64_t _lo = static_cast<uint64_t>(PS2_EXTRACT_EPI64_0(_value)); \
            const uint64_t _hi = static_cast<uint64_t>(PS2_EXTRACT_EPI64_1(_value)); \
            ps2TraceGuestWrite(rdram, _addr, 16u, _lo, _hi, "WRITE128", ctx);        \
            FAST_WRITE128(_addr, _value);                                            \
        }                                                                            \
    } while (0)

// Packed Compare Greater Than (PCGT)
#define PS2_PCGTW(a, b) _mm_cmpgt_epi32((__m128i)(a), (__m128i)(b))
#define PS2_PCGTH(a, b) _mm_cmpgt_epi16((__m128i)(a), (__m128i)(b))
#define PS2_PCGTB(a, b) _mm_cmpgt_epi8((__m128i)(a), (__m128i)(b))

// Packed Add with Signed Saturation Word (PADDSW)
inline __m128i ps2_paddsw(__m128i a, __m128i b)
{

    __m128i sum = _mm_add_epi32(a, b);
    // Check for over/underflow. Clamp to either INT32_MIN/INT32_MAX.
    __m128i overflow = _mm_and_si128(_mm_xor_si128(a, sum),
                                     _mm_xor_si128(b, sum));
    // Extract input sign.
    overflow = _mm_srai_epi32(overflow, 31);
    __m128i input_sign = _mm_srai_epi32(a, 31);
    // Select saturation value based on overflow sign.
    #if defined(__SSE4_1__)
    __m128i sat = _mm_blendv_epi8(
        _mm_set1_epi32(INT32_MAX),
        _mm_set1_epi32(INT32_MIN),
        input_sign);
    return _mm_blendv_epi8(sum, sat, overflow);
    #else
    __m128i sat = _mm_or_si128(_mm_and_si128(input_sign, _mm_set1_epi32(INT32_MIN)),
                               _mm_andnot_si128(input_sign, _mm_set1_epi32(INT32_MAX)));
    return _mm_or_si128(_mm_and_si128(overflow, sat),
                        _mm_andnot_si128(overflow, sum));
    #endif
}
#define PS2_PADDSW(a, b) ps2_paddsw((__m128i)(a), (__m128i)(b))

// Packed Subtract with Signed Saturation Word (PSUBSW)
inline __m128i ps2_psubsw(__m128i a, __m128i b)
{
    __m128i diff = _mm_sub_epi32(a, b);
    // Check for over/underflow. Clamp to either INT32_MIN/INT32_MAX.
    __m128i overflow = _mm_and_si128(_mm_xor_si128(a, b),
                                     _mm_xor_si128(a, diff));
    // Extract input sign.
    overflow = _mm_srai_epi32(overflow, 31);
    __m128i input_sign = _mm_srai_epi32(a, 31);
    // Select saturation value based on overflow sign.
    #if defined(__SSE4_1__)
    __m128i sat = _mm_blendv_epi8(
        _mm_set1_epi32(INT32_MAX),
        _mm_set1_epi32(INT32_MIN),
        input_sign);
    return _mm_blendv_epi8(diff, sat, overflow);
    #else
    __m128i sat = _mm_or_si128(_mm_and_si128(input_sign, _mm_set1_epi32(INT32_MIN)),
                               _mm_andnot_si128(input_sign, _mm_set1_epi32(INT32_MAX)));
    return _mm_or_si128(_mm_and_si128(overflow, sat),
                        _mm_andnot_si128(overflow, diff));
    #endif

}
#define PS2_PSUBSW(a, b) ps2_psubsw((__m128i)(a), (__m128i)(b))

// Packed Compare Equal (PCEQ)
#define PS2_PCEQW(a, b) _mm_cmpeq_epi32((__m128i)(a), (__m128i)(b))
#define PS2_PCEQH(a, b) _mm_cmpeq_epi16((__m128i)(a), (__m128i)(b))
#define PS2_PCEQB(a, b) _mm_cmpeq_epi8((__m128i)(a), (__m128i)(b))

// Packed Absolute (PABS)
#define PS2_PABSW(a) _mm_abs_epi32((__m128i)(a))
#define PS2_PABSH(a) _mm_abs_epi16((__m128i)(a))
#define PS2_PABSB(a) _mm_abs_epi8((__m128i)(a))

// Packed Pack (PPAC) - Packs larger elements into smaller ones
inline __m128i ps2_paddu32(__m128i a, __m128i b)
{
    __m128i sum = _mm_add_epi32(a, b);
    __m128i overflow = _mm_cmpgt_epi32(_mm_xor_si128(a, _mm_set1_epi32(INT32_MIN)),
                                       _mm_xor_si128(sum, _mm_set1_epi32(INT32_MIN)));
    return _mm_or_si128(sum, overflow); // overflow lanes become all-1s
}
inline __m128i ps2_psubu32(__m128i a, __m128i b)
{
    __m128i diff = _mm_sub_epi32(a, b);
    // Underflow if a < b (unsigned). Clamp to 0.
    __m128i underflow = _mm_cmpgt_epi32(_mm_xor_si128(b, _mm_set1_epi32(INT32_MIN)),
                                        _mm_xor_si128(a, _mm_set1_epi32(INT32_MIN)));
    return _mm_andnot_si128(underflow, diff); // underflow lanes become 0
}

inline __m128i ps2_ppacw(__m128i rs, __m128i rt)
{
    // rs = [rs3 rs2 rs1 rs0], rt = [rt3 rt2 rt1 rt0]
    return _mm_castps_si128(_mm_shuffle_ps(_mm_castsi128_ps(rt), _mm_castsi128_ps(rs), _MM_SHUFFLE(2, 0, 2, 0)));
}
#define PS2_PPACW(a, b) ps2_ppacw((__m128i)(a), (__m128i)(b))

inline __m128i ps2_ppach(__m128i rs, __m128i rt)
{
    const __m128i mask = _mm_setr_epi8(
        0, 1, 4, 5, 8, 9, 12, 13,  // from rt: halfwords 0,2,4,6
        0, 1, 4, 5, 8, 9, 12, 13); // from rs: halfwords 0,2,4,6
    __m128i lo = _mm_shuffle_epi8(rt, mask);
    __m128i hi = _mm_shuffle_epi8(rs, mask);
    return _mm_unpacklo_epi64(lo, hi);
}
#define PS2_PPACH(a, b) ps2_ppach((__m128i)(a), (__m128i)(b))

inline __m128i ps2_ppacb(__m128i rs, __m128i rt)
{
    const __m128i mask = _mm_setr_epi8(
        0, 2, 4, 6, 8, 10, 12, 14,  // from rt: bytes 0,2,4,6,8,10,12,14
        0, 2, 4, 6, 8, 10, 12, 14); // from rs
    __m128i lo = _mm_shuffle_epi8(rt, mask);
    __m128i hi = _mm_shuffle_epi8(rs, mask);
    return _mm_unpacklo_epi64(lo, hi);
}
#define PS2_PPACB(a, b) ps2_ppacb((__m128i)(a), (__m128i)(b))

// Packed Interleave (PINT)
#define PS2_PINTH(a, b) _mm_unpacklo_epi16(_mm_shuffle_epi32((__m128i)(b), _MM_SHUFFLE(3, 2, 1, 0)), _mm_shuffle_epi32((__m128i)(a), _MM_SHUFFLE(3, 2, 1, 0)))
#define PS2_PINTEH(a, b) _mm_unpackhi_epi16(_mm_shuffle_epi32((__m128i)(b), _MM_SHUFFLE(3, 2, 1, 0)), _mm_shuffle_epi32((__m128i)(a), _MM_SHUFFLE(3, 2, 1, 0)))

// Packed Multiply-Add (PMADD)
#define PS2_PMADDW(a, b) _mm_add_epi32(_mm_mullo_epi32(_mm_shuffle_epi32((__m128i)(a), _MM_SHUFFLE(1, 0, 3, 2)), _mm_shuffle_epi32((__m128i)(b), _MM_SHUFFLE(1, 0, 3, 2))), _mm_mullo_epi32(_mm_shuffle_epi32((__m128i)(a), _MM_SHUFFLE(3, 2, 1, 0)), _mm_shuffle_epi32((__m128i)(b), _MM_SHUFFLE(3, 2, 1, 0))))

// Packed Variable Shifts
#define PS2_PSLLVW(a, b) _mm_custom_sllv_epi32((__m128i)(a), (__m128i)(b))
#define PS2_PSRLVW(a, b) _mm_custom_srlv_epi32((__m128i)(a), (__m128i)(b))
#define PS2_PSRAVW(a, b) _mm_custom_srav_epi32((__m128i)(a), (__m128i)(b))

inline __m128i _mm_custom_sllv_epi32(__m128i a, __m128i count)
{
    alignas(16) int32_t a_arr[4];
    alignas(16) int32_t count_arr[4];
    alignas(16) int32_t result[4];

    std::memcpy(a_arr, &a, sizeof(a));
    std::memcpy(count_arr, &count, sizeof(count));

    for (int i = 0; i < 4; i++)
    {
        result[i] = a_arr[i] << (count_arr[i] & 0x1F);
    }

    __m128i out;
    std::memcpy(&out, result, sizeof(out));
    return out;
}

inline __m128i _mm_custom_srlv_epi32(__m128i a, __m128i count)
{
    int32_t a_arr[4], count_arr[4], result[4];
    _mm_storeu_si128((__m128i *)a_arr, a);
    _mm_storeu_si128((__m128i *)count_arr, count);
    for (int i = 0; i < 4; i++)
    {
        result[i] = (uint32_t)a_arr[i] >> (count_arr[i] & 0x1F);
    }
    return _mm_loadu_si128((__m128i *)result);
}

inline __m128i _mm_custom_srav_epi32(__m128i a, __m128i count)
{
    int32_t a_arr[4], count_arr[4], result[4];
    _mm_storeu_si128((__m128i *)a_arr, a);
    _mm_storeu_si128((__m128i *)count_arr, count);
    for (int i = 0; i < 4; i++)
    {
        result[i] = a_arr[i] >> (count_arr[i] & 0x1F);
    }
    return _mm_loadu_si128((__m128i *)result);
}

// PMFHL function implementations
inline __m128i ps2_u64_to_epi64_pair(uint64_t value)
{
    return _mm_set1_epi64x(static_cast<long long>(value));
}

#define PS2_PMFHL_LW(hi, lo) _mm_unpacklo_epi64(ps2_u64_to_epi64_pair(lo), ps2_u64_to_epi64_pair(hi))
#define PS2_PMFHL_UW(hi, lo) _mm_unpackhi_epi64(ps2_u64_to_epi64_pair(lo), ps2_u64_to_epi64_pair(hi))
#define PS2_PMFHL_SLW(hi, lo) _mm_packs_epi32(ps2_u64_to_epi64_pair(lo), ps2_u64_to_epi64_pair(hi))
#define PS2_PMFHL_LH(hi, lo) _mm_shuffle_epi32(_mm_packs_epi32(ps2_u64_to_epi64_pair(lo), ps2_u64_to_epi64_pair(hi)), _MM_SHUFFLE(3, 1, 2, 0))
#define PS2_PMFHL_SH(hi, lo) _mm_shufflehi_epi16(_mm_shufflelo_epi16(_mm_packs_epi32(ps2_u64_to_epi64_pair(lo), ps2_u64_to_epi64_pair(hi)), _MM_SHUFFLE(3, 1, 2, 0)), _MM_SHUFFLE(3, 1, 2, 0))

// FPU (COP1) operations
#define FPU_SET_ACC(ctx, res) (ctx->f_acc = res)
#define FPU_ADD_S(a, b) ps2_fadd((float)(a), (float)(b))
#define FPU_SUB_S(a, b) ps2_fsub((float)(a), (float)(b))
#define FPU_MUL_S(a, b) ps2_fmul((float)(a), (float)(b))
#define FPU_DIV_S(a, b) ps2_fdiv((float)(a), (float)(b))
#define FPU_RSQRT_S(a, b) ps2_frsqrt((float)(a), (float)(b))
#define FPU_SQRT_S(a) ps2_fsqrt((float)(a))
#define FPU_ABS_S(a) fabsf((float)(a))
#define FPU_MOV_S(a) ((float)(a))
#define FPU_NEG_S(a) (-(float)(a))
#define FPU_ROUND_L_S(a) ((int64_t)roundf((float)(a)))
#define FPU_TRUNC_L_S(a) ((int64_t)(float)(a))
#define FPU_CEIL_L_S(a) ((int64_t)ceilf((float)(a)))
#define FPU_FLOOR_L_S(a) ((int64_t)floorf((float)(a)))
#define FPU_ROUND_W_S(a) ((int32_t)nearbyintf((float)(a)))
#define FPU_TRUNC_W_S(a) ((int32_t)(float)(a))
#define FPU_CEIL_W_S(a) ((int32_t)ceilf((float)(a)))
#define FPU_FLOOR_W_S(a) ((int32_t)floorf((float)(a)))
#define FPU_CVT_S_W(a) ps2_cvt_s_w((int32_t)(a))
#define FPU_CVT_S_L(a) ((float)(int64_t)(a))
#define FPU_CVT_W_S(a) ps2_cvt_w_s((float)(a))
#define FPU_CVT_L_S(a) ((int64_t)(float)(a))
#define FPU_C_F_S(a, b) (0)
#define FPU_C_UN_S(a, b) (isnan((float)(a)) || isnan((float)(b)))
#define FPU_C_EQ_S(a, b) (ps2_fcmp_audit((float)(a), (float)(b)), ps2_fcmp_key((float)(a)) == ps2_fcmp_key((float)(b)))
#define FPU_C_UEQ_S(a, b) ((float)(a) == (float)(b) || isnan((float)(a)) || isnan((float)(b)))
#define FPU_C_OLT_S(a, b) (ps2_fcmp_audit((float)(a), (float)(b)), ps2_fcmp_key((float)(a)) < ps2_fcmp_key((float)(b)))
#define FPU_C_ULT_S(a, b) ((float)(a) < (float)(b) || isnan((float)(a)) || isnan((float)(b)))
#define FPU_C_OLE_S(a, b) (ps2_fcmp_audit((float)(a), (float)(b)), ps2_fcmp_key((float)(a)) <= ps2_fcmp_key((float)(b)))
#define FPU_C_ULE_S(a, b) ((float)(a) <= (float)(b) || isnan((float)(a)) || isnan((float)(b)))
#define FPU_C_SF_S(a, b) (0)
#define FPU_C_NGLE_S(a, b) (isnan((float)(a)) || isnan((float)(b)))
#define FPU_C_SEQ_S(a, b) (ps2_fcmp_audit((float)(a), (float)(b)), ps2_fcmp_key((float)(a)) == ps2_fcmp_key((float)(b)))
#define FPU_C_NGL_S(a, b) ((float)(a) == (float)(b) || isnan((float)(a)) || isnan((float)(b)))
#define FPU_C_LT_S(a, b) (ps2_fcmp_audit((float)(a), (float)(b)), ps2_fcmp_key((float)(a)) < ps2_fcmp_key((float)(b)))
#define FPU_C_NGE_S(a, b) ((float)(a) < (float)(b) || isnan((float)(a)) || isnan((float)(b)))
#define FPU_C_LE_S(a, b) (ps2_fcmp_audit((float)(a), (float)(b)), ps2_fcmp_key((float)(a)) <= ps2_fcmp_key((float)(b)))
#define FPU_C_NGT_S(a, b) ((float)(a) <= (float)(b) || isnan((float)(a)) || isnan((float)(b)))

// QFSRV: Quadword Funnel Shift Right Variable
// Concatenates rs || rt (256 bits) and right-shifts by SA bits, taking lower 128 bits.
inline __m128i ps2_qfsrv(__m128i rs, __m128i rt, uint32_t sa)
{
    if (sa == 0)
        return rt;
    if (sa >= 128)
    {
        if (sa >= 256)
            return _mm_setzero_si128();
        uint32_t shift = sa - 128;
        if (shift == 0)
            return rs;
        // Shift rs right by (sa-128) bits
        uint32_t byteShift = shift / 8;
        uint32_t bitShift = shift % 8;
        // Byte shift rs right
        alignas(16) uint8_t buf[16] = {};
        alignas(16) uint8_t src[16];
        _mm_store_si128((__m128i *)src, rs);
        for (uint32_t i = 0; i + byteShift < 16; i++)
            buf[i] = src[i + byteShift];
        __m128i result = _mm_load_si128((__m128i *)buf);
        if (bitShift > 0)
            result = _mm_or_si128(_mm_srli_epi64(result, bitShift),
                                  _mm_slli_epi64(_mm_bsrli_si128(result, 8), 64 - bitShift));
        return result;
    }
    // sa is 1..127: result = (rs || rt) >> sa, lower 128 bits
    uint32_t byteShift = sa / 8;
    uint32_t bitShift = sa % 8;
    alignas(16) uint8_t combined[32];
    _mm_store_si128((__m128i *)(combined), rt);      // low 128 bits
    _mm_store_si128((__m128i *)(combined + 16), rs); // high 128 bits
    // Shift right by byteShift bytes
    alignas(16) uint8_t shifted[16];
    for (uint32_t i = 0; i < 16; i++)
        shifted[i] = (i + byteShift < 32) ? combined[i + byteShift] : 0;
    __m128i result = _mm_load_si128((__m128i *)shifted);
    if (bitShift > 0)
    {
        uint8_t extra = (byteShift + 16 < 32) ? combined[byteShift + 16] : 0;
        __m128i hi_byte = _mm_insert_epi8(_mm_setzero_si128(), extra, 15);
        alignas(16) uint8_t src32[32];
        for (uint32_t i = 0; i < 32; i++)
            src32[i] = combined[i];
        uint64_t lo0, lo1, hi0, hi1;
        std::memcpy(&lo0, src32, 8);
        std::memcpy(&lo1, src32 + 8, 8);
        std::memcpy(&hi0, src32 + 16, 8);
        std::memcpy(&hi1, src32 + 24, 8);
        // 256-bit right shift by sa bits
        uint64_t r0, r1;
        if (sa < 64)
        {
            r0 = (lo0 >> sa) | (lo1 << (64 - sa));
            r1 = (lo1 >> sa) | (hi0 << (64 - sa));
        }
        else if (sa < 128)
        {
            uint32_t s = sa - 64;
            if (s == 0)
            {
                r0 = lo1;
                r1 = hi0;
            }
            else
            {
                r0 = (lo1 >> s) | (hi0 << (64 - s));
                r1 = (hi0 >> s) | (hi1 << (64 - s));
            }
        }
        else
        {
            r0 = 0;
            r1 = 0; // handled above
        }
        result = _mm_set_epi64x((long long)r1, (long long)r0);
    }
    return result;
}
#define PS2_QFSRV(rs, rt, sa) ps2_qfsrv((__m128i)(rs), (__m128i)(rt), (uint32_t)(sa))
#define PS2_PCPYLD(rs, rt) _mm_unpacklo_epi64(rt, rs)
#define PS2_PEXEH(rs) _mm_shufflelo_epi16(_mm_shufflehi_epi16(rs, _MM_SHUFFLE(2, 3, 0, 1)), _MM_SHUFFLE(2, 3, 0, 1))
#define PS2_PEXEW(rs) _mm_shuffle_epi32(rs, _MM_SHUFFLE(2, 3, 0, 1))
#define PS2_PROT3W(rs) _mm_shuffle_epi32(rs, _MM_SHUFFLE(0, 3, 2, 1))

// Additional VU0 operations
#define PS2_VSQRT(x) sqrtf(x)
#define PS2_VRSQRT(x) (1.0f / sqrtf(x))

// NSUN5: the low 32 or 64 bits of a GPR read and written as plain integers in memory (the host is little-endian,
// so they are the register's first bytes). Taking them out of the 128-bit vector cost a vector load and a move to an
// integer register on every read, and a load, an insert and a 128-bit store on every write (ARM64, sse2neon).
static inline uint32_t Ps2GprLoadU32(const R5900Context *ctx, int reg)
{
    uint32_t v;
    std::memcpy(&v, &ctx->r[reg], sizeof(v));
    return v;
}

static inline uint64_t Ps2GprLoadU64(const R5900Context *ctx, int reg)
{
    uint64_t v;
    std::memcpy(&v, &ctx->r[reg], sizeof(v));
    return v;
}

static inline void Ps2GprStoreU64(R5900Context *ctx, int reg, uint64_t v)
{
    std::memcpy(&ctx->r[reg], &v, sizeof(v));
}

#define GPR_U32(ctx_ptr, reg_idx) ((reg_idx == 0) ? 0U : Ps2GprLoadU32((ctx_ptr), (reg_idx)))
#define GPR_S32(ctx_ptr, reg_idx) ((reg_idx == 0) ? 0 : static_cast<int32_t>(Ps2GprLoadU32((ctx_ptr), (reg_idx))))
#define GPR_U64(ctx_ptr, reg_idx) ((reg_idx == 0) ? 0ULL : Ps2GprLoadU64((ctx_ptr), (reg_idx)))
#define GPR_S64(ctx_ptr, reg_idx) ((reg_idx == 0) ? 0LL : static_cast<int64_t>(Ps2GprLoadU64((ctx_ptr), (reg_idx))))
#define GPR_VEC(ctx_ptr, reg_idx) ((reg_idx == 0) ? _mm_setzero_si128() : ctx_ptr->r[reg_idx])

static inline void Ps2SetGprLow64(R5900Context *ctx, int reg, __m128i new_low)
{
    if (reg != 0)
    {
        Ps2GprStoreU64(ctx, reg, static_cast<uint64_t>(_mm_cvtsi128_si64(new_low)));
    }
}

#define SET_GPR_U32(ctx_ptr, reg_idx, val)                                \
    do                                                                    \
    {                                                                     \
        if ((reg_idx) != 0)                                               \
        {                                                                 \
            Ps2GprStoreU64(ctx_ptr, reg_idx, (uint64_t)(int64_t)(int32_t)(val)); \
        }                                                                 \
    } while (0)


#define SET_GPR_ZE32(ctx_ptr, reg_idx, val)                               \
    do                                                                    \
    {                                                                     \
        if ((reg_idx) != 0)                                               \
        {                                                                 \
            Ps2GprStoreU64(ctx_ptr, reg_idx, (uint64_t)(uint32_t)(val));   \
        }                                                                 \
    } while (0)

#define SET_GPR_S32(ctx_ptr, reg_idx, val)                                \
    do                                                                    \
    {                                                                     \
        if ((reg_idx) != 0)                                               \
        {                                                                 \
            Ps2GprStoreU64(ctx_ptr, reg_idx, (uint64_t)(int64_t)(int32_t)(val)); \
        }                                                                 \
    } while (0)

#define SET_GPR_U64(ctx_ptr, reg_idx, val)                       \
    do                                                           \
    {                                                            \
        if ((reg_idx) != 0)                                      \
        {                                                        \
            Ps2GprStoreU64(ctx_ptr, reg_idx, (uint64_t)(val));      \
        }                                                        \
    } while (0)

#define SET_GPR_S64(ctx_ptr, reg_idx, val) SET_GPR_U64(ctx_ptr, reg_idx, val)

#define SET_GPR_VEC(ctx_ptr, reg_idx, val) \
    do                                     \
    {                                      \
        if (reg_idx != 0)                  \
            ctx_ptr->r[reg_idx] = (val);   \
    } while (0)

#endif // PS2_RUNTIME_MACROS_H
