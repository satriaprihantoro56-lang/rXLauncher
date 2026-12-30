// NSUN5: the VU's fast path. The interpreter (ps2_vu1_core.cpp) models every pipeline cycle by cycle, at about 1 us per
// pair on the phones; a fight runs some 350 000 pairs per frame. Since a read of a register that is still being written
// stalls until it is ready, the registers behave sequentially; only the Q and P registers and the MAC flags can be seen
// "late", and those depend on the cycle count. So the code is translated, when first run, into a list of small operations:
//   - the stalls are worked out once, per block (cycle offset of each pair), with the interpreter's own usage tables;
//   - the FMAC arithmetic runs under round-to-zero with flush-to-zero, which gives the VU's results for finite operands;
//     a result that comes out Inf/NaN means a special operand: it is redone with the operands normalized;
//   - the MAC flags are computed only when something can read them;
//   - XGKICK sends its packet at once.
// Anything else (CLIP and FC* flags, D/T bits, a branch in a delay slot) leaves to the interpreter at that block.
// HL_VUFAST=0 turns it off. HL_VUVERIFY=1 runs the interpreter on a copy first and compares (state, memory, GS packets).
#include "runtime/ps2_vu1.h"
#include "runtime/gs/ps2_gif_arbiter.h"
#include "runtime/gs/gs_frontend.h"
#include "runtime/ps2_memory.h"
#include "ps2_vu1_detail.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <limits>
#include <map>
#include <memory>
#include <vector>

#if defined(__aarch64__)
#include <arm_neon.h>
#else
#include <immintrin.h>
#endif

#define HL_UNLIKELY(x) __builtin_expect(!!(x), 0)

namespace
{
#if defined(__aarch64__)
    using Vec = float32x4_t;
    inline Vec LD(const float *p) { return vld1q_f32(p); }
    inline void ST(float *p, Vec v) { vst1q_f32(p, v); }
    inline Vec LD1(const float *p) { return vld1q_dup_f32(p); }
    inline Vec SET1(float f) { return vdupq_n_f32(f); }
    inline Vec ADD(Vec a, Vec b) { return vaddq_f32(a, b); }
    inline Vec SUB(Vec a, Vec b) { return vsubq_f32(a, b); }
    inline Vec MUL(Vec a, Vec b) { return vmulq_f32(a, b); }
    inline bool anySpecial(Vec r)
    {
        const uint32x4_t e = vdupq_n_u32(0x7F800000u);
        return vmaxvq_u32(vceqq_u32(vandq_u32(vreinterpretq_u32_f32(r), e), e)) != 0u;
    }
    inline Vec normOperand(Vec v)
    {
        const uint32x4_t e = vdupq_n_u32(0x7F800000u);
        const uint32x4_t bits = vreinterpretq_u32_f32(v);
        const uint32x4_t exp = vandq_u32(bits, e);
        const uint32x4_t sign = vandq_u32(bits, vdupq_n_u32(0x80000000u));
        uint32x4_t out = vbslq_u32(vceqq_u32(exp, e), vorrq_u32(sign, vdupq_n_u32(0x7F7FFFFFu)), bits);
        out = vbslq_u32(vceqzq_u32(exp), sign, out);
        return vreinterpretq_f32_u32(out);
    }
    inline uint32_t macOf(Vec r, uint8_t dest)
    {
        static const uint32_t lanes[4] = {8u, 4u, 2u, 1u};
        const uint32x4_t lane = vld1q_u32(lanes);
        const uint32x4_t bits = vreinterpretq_u32_f32(r);
        const uint32x4_t magnitude = vandq_u32(bits, vdupq_n_u32(0x7FFFFFFFu));
        const uint32_t z = vaddvq_u32(vandq_u32(vceqzq_u32(magnitude), lane));
        const uint32_t s = vaddvq_u32(vandq_u32(lane, vreinterpretq_u32_s32(vshrq_n_s32(vreinterpretq_s32_u32(bits), 31))));
        const uint32_t o = vaddvq_u32(vandq_u32(vceqq_u32(magnitude, vdupq_n_u32(0x7F7FFFFFu)), lane));
        return (z | (s << 4) | (o << 12)) & (dest * 0x1111u);
    }
#else
    using Vec = __m128;
    inline Vec LD(const float *p) { return _mm_loadu_ps(p); }
    inline void ST(float *p, Vec v) { _mm_storeu_ps(p, v); }
    inline Vec LD1(const float *p) { return _mm_load1_ps(p); }
    inline Vec SET1(float f) { return _mm_set1_ps(f); }
    inline Vec ADD(Vec a, Vec b) { return _mm_add_ps(a, b); }
    inline Vec SUB(Vec a, Vec b) { return _mm_sub_ps(a, b); }
    inline Vec MUL(Vec a, Vec b) { return _mm_mul_ps(a, b); }
    inline bool anySpecial(Vec r)
    {
        const __m128i e = _mm_set1_epi32(0x7F800000);
        return _mm_movemask_epi8(_mm_cmpeq_epi32(_mm_and_si128(_mm_castps_si128(r), e), e)) != 0;
    }
    inline Vec normOperand(Vec v)
    {
        const __m128i e = _mm_set1_epi32(0x7F800000);
        const __m128i bits = _mm_castps_si128(v);
        const __m128i exp = _mm_and_si128(bits, e);
        const __m128i sign = _mm_and_si128(bits, _mm_set1_epi32(static_cast<int>(0x80000000u)));
        const __m128i isSpecial = _mm_cmpeq_epi32(exp, e);
        __m128i out = _mm_or_si128(_mm_and_si128(isSpecial, _mm_or_si128(sign, _mm_set1_epi32(0x7F7FFFFF))), _mm_andnot_si128(isSpecial, bits));
        const __m128i isZero = _mm_cmpeq_epi32(exp, _mm_setzero_si128());
        out = _mm_or_si128(_mm_and_si128(isZero, sign), _mm_andnot_si128(isZero, out));
        return _mm_castsi128_ps(out);
    }
    inline uint32_t macOf(Vec r, uint8_t dest)
    {
        static const uint8_t rev[16] = {0, 8, 4, 12, 2, 10, 6, 14, 1, 9, 5, 13, 3, 11, 7, 15};
        const __m128i bits = _mm_castps_si128(r);
        const __m128i magnitude = _mm_and_si128(bits, _mm_set1_epi32(0x7FFFFFFF));
        const uint32_t z = rev[_mm_movemask_ps(_mm_castsi128_ps(_mm_cmpeq_epi32(magnitude, _mm_setzero_si128())))];
        const uint32_t s = rev[_mm_movemask_ps(r)];
        const uint32_t o = rev[_mm_movemask_ps(_mm_castsi128_ps(_mm_cmpeq_epi32(magnitude, _mm_set1_epi32(0x7F7FFFFF))))];
        return (z | (s << 4) | (o << 12)) & (dest * 0x1111u);
    }
#endif

    // the rounding of the VU: toward zero, denormals to zero
    struct VuFpMode
    {
#if defined(__aarch64__)
        uint64_t saved;
        VuFpMode()
        {
            __asm__ volatile("mrs %0, fpcr" : "=r"(saved));
            const uint64_t mode = (saved & ~(3ull << 22)) | (3ull << 22) | (1ull << 24);
            __asm__ volatile("msr fpcr, %0" : : "r"(mode));
        }
        ~VuFpMode() { __asm__ volatile("msr fpcr, %0" : : "r"(saved)); }
#else
        unsigned saved;
        VuFpMode()
        {
            saved = _mm_getcsr();
            _mm_setcsr((saved & ~0x6000u) | 0x6000u | 0x8000u | 0x0040u);
        }
        ~VuFpMode() { _mm_setcsr(saved); }
#endif
    };

    alignas(16) const uint32_t kDestMask[16][4] = {
        {0, 0, 0, 0}, {0, 0, 0, ~0u}, {0, 0, ~0u, 0}, {0, 0, ~0u, ~0u},
        {0, ~0u, 0, 0}, {0, ~0u, 0, ~0u}, {0, ~0u, ~0u, 0}, {0, ~0u, ~0u, ~0u},
        {~0u, 0, 0, 0}, {~0u, 0, 0, ~0u}, {~0u, 0, ~0u, 0}, {~0u, 0, ~0u, ~0u},
        {~0u, ~0u, 0, 0}, {~0u, ~0u, 0, ~0u}, {~0u, ~0u, ~0u, 0}, {~0u, ~0u, ~0u, ~0u}};

    inline void storeMasked(float *dst, Vec r, uint8_t dest)
    {
#if defined(__aarch64__)
        ST(dst, vbslq_f32(vld1q_u32(kDestMask[dest]), r, LD(dst)));
#else
        const __m128 m = _mm_load_ps(reinterpret_cast<const float *>(kDestMask[dest]));
        ST(dst, _mm_or_ps(_mm_and_ps(m, r), _mm_andnot_ps(m, LD(dst))));
#endif
    }

    inline float normScalar(float value)
    {
        uint32_t bits;
        std::memcpy(&bits, &value, sizeof(bits));
        const uint32_t exponent = (bits >> 23) & 0xFFu;
        if (exponent == 0u)
            bits &= 0x80000000u;
        else if (exponent == 0xFFu)
            bits = (bits & 0x80000000u) | 0x7F7FFFFFu;
        std::memcpy(&value, &bits, sizeof(value));
        return value;
    }

    inline int32_t maxRaw(int32_t a, int32_t b) { return (a < 0 && b < 0) ? std::min(a, b) : std::max(a, b); }
    inline int32_t minRaw(int32_t a, int32_t b) { return (a < 0 && b < 0) ? std::max(a, b) : std::min(a, b); }

    inline uint64_t codeHash(const uint8_t *code, uint32_t size)
    {
        uint64_t h = 1469598103934665603ull;
        for (uint32_t i = 0; i + 8u <= size; i += 8u)
        {
            uint64_t word;
            std::memcpy(&word, code + i, sizeof(word));
            h = (h ^ word) * 1099511628211ull;
            h ^= h >> 29;
        }
        return h;
    }

    // registers of the fast path: vf[0..31], then these
    constexpr uint8_t kVfTemp = 32u, kVfAcc = 33u, kVfDiscard = 34u, kVfCount = 35u;
    constexpr uint8_t kViBackup = 16u;

    enum FmacOp : uint8_t { kAdd, kSub, kMul, kMadd, kMsub, kFmacOps };
    enum FmacSrc : uint8_t { kFull, kBcX, kBcY, kBcZ, kBcW, kQ, kI, kFmacSrcs };

    // Other kinds, after the FMAC block (kFmacOps * kFmacSrcs * 4 of them)
    enum Kind : uint16_t
    {
        kFmacFirst = 0,
        kOpm = kFmacOps * kFmacSrcs * 4,
        kMaxMin, kItof, kFtoi, kAbs, kMove, kMr32, kSetI,
        kLq, kLqPost, kLqPre, kSq, kSqPost, kSqPre, kIlw, kIlwr, kIsw, kIswr,
        kIaddiu, kIsubiu, kIadd, kIsub, kIaddi, kIand, kIor, kMtir, kMfir, kXtop, kXitop, kSaveVi,
        kFmand, kFmor, kFmeq, kFsand, kFsset,
        kDiv, kSqrt, kRsqrt, kWaitQ, kEfu, kWaitP, kMfp, kXgkick,
        kBranch, kJump, kEnd, kEndProgram, kToInterpreter,
        kXform, // NSUN5: MULAx+MADDAy+MADDAz+MADDw as one op; the four originals follow it
        kKinds
    };

    struct FOp
    {
        const void *label;
        uint8_t a, b, c, d;
        int32_t imm;
        uint32_t off;
        int32_t x;
    };

    // NSUN5: blocks of the heaviest microprograms, compiled ahead (ps2_vu_native_*.inc). A translated block whose ops
    // are exactly those of a compiled one runs the compiled code; anything else runs op by op as before.
    struct NativeKey { uint64_t hash; uint16_t id; uint16_t ops; };
    constexpr NativeKey kNativeKeys[] = {
#include "ps2_vu_native_keys.inc"
    };
}

#include "hl_vu_native_frame.inc"
#include "hl_vu_native_decls.inc"

namespace
{
    using NativeFn = bool (VU1Interpreter::*)(HlNativeFrame &);
}

struct VU1Interpreter::FastImage
{
    struct Stalls;
    std::vector<FOp> ops;
    std::vector<int32_t> entry; // pair -> index of its block's first op, -1 not translated
    std::vector<uint8_t> code;
    uint32_t pairs = 0;
    bool statusLive = false; // some FS* reader in the code: the FMACs give the status flags too
    bool stickyLive = false; // one of them can see a sticky bit: every FMAC counts. (Those it cannot: only the ones read
                             // before being replaced, like the MAC. A later program reading stickies it did not clear
                             // would see too few; in this game each one clears them with FSSET first.)

    struct Stalls
    {
        int16_t vf[32][4];
        int16_t vi[16];
        int16_t acc[4];
        int16_t fdiv;
        int16_t efu;
        int16_t efuResource;
    };
    struct Block
    {
        Stalls in;
        bool emitted = false;
    };
    std::map<uint32_t, Block> blocks;
};

struct VU1Interpreter::FastSimResult
{
    std::vector<uint32_t> pairs;
    std::vector<int32_t> cycles;
    FastImage::Stalls exit{};
    int32_t total = 0;
    uint32_t next = 0;
    uint32_t branchPair = 0;
    bool hasBranch = false;
    bool ends = false;
    bool toInterpreter = false;
};

namespace
{
    bool vuFastEnabled()
    {
        static const bool on = []
        {
            const char *v = std::getenv("HL_VUFAST");
            return !(v && v[0] == '0');
        }();
        return on;
    }
    bool vuVerifyEnabled()
    {
        static const bool on = std::getenv("HL_VUVERIFY") != nullptr;
        return on;
    }
    const void *const *g_labels = nullptr;

    bool pairNeedsInterpreter(uint32_t lower, uint32_t upper, bool reservedUpper, bool reservedLower)
    {
        if (reservedUpper || reservedLower || (upper & 0x18000000u) != 0u)
            return true;
        const uint8_t op = upper & 0x3Fu;
        if (op >= 0x3Cu && ((upper & 3u) | ((upper >> 4) & 0x7Cu)) == 0x1Fu)
            return true; // CLIP
        if ((upper & 0x80000000u) != 0u)
            return false;
        const uint8_t opHi = (lower >> 25) & 0x7Fu;
        if (lower == 0u || lower == 0x8000033Cu)
            return false;
        if (opHi >= 0x10u && opHi <= 0x13u)
            return true; // FC*
        // FS*: only the zero and sign flags are kept here (no underflow, and overflow only roughly); the game reads those
        if (opHi == 0x14u || opHi == 0x17u)
            return true; // FSEQ, FSOR
        if (opHi == 0x16u && ((((lower >> 21) & 1u) << 11 | (lower & 0x7FFu)) & ~0x0C3u) != 0u)
            return true; // FSAND of other flags
        if (opHi == 0x1Cu)
            return true; // FCGET
        if (opHi == 0x40u && (lower & 0x3Fu) >= 0x3Cu)
        {
            const uint8_t special = (lower & 3u) | ((lower >> 4) & 0x7Cu);
            if (special >= 0x40u && special <= 0x43u)
                return true; // R*
        }
        return false;
    }
    bool lowerIsBranch(uint32_t lower, uint32_t upper)
    {
        if ((upper & 0x80000000u) != 0u || lower == 0x8000033Cu)
            return false;
        const uint8_t opHi = (lower >> 25) & 0x7Fu;
        return opHi >= 0x20u && opHi <= 0x2Fu;
    }
}

VU1Interpreter::~VU1Interpreter() = default;

// ---------------------------------------------------------------------------------------------------------------------
// Translation
// ---------------------------------------------------------------------------------------------------------------------

// One pass of the stall model over a block: fills `cycles` (offset of each pair) when asked; returns the state at its end.
void VU1Interpreter::fastSimulate(FastImage &image, uint32_t start, FastSimResult &out)
{
    FastImage::Block &block = image.blocks[start];
    int32_t vf[32][4], vi[16], acc[4];
    for (int r = 0; r < 32; ++r)
        for (int c = 0; c < 4; ++c)
            vf[r][c] = block.in.vf[r][c];
    for (int r = 0; r < 16; ++r)
        vi[r] = block.in.vi[r];
    for (int c = 0; c < 4; ++c)
        acc[c] = block.in.acc[c];
    int32_t fdiv = block.in.fdiv, efu = block.in.efu, efuRes = block.in.efuResource;

    const uint32_t n = image.pairs;
    int32_t cycle = 0;
    uint32_t k = start;
    out = {};
    bool endAfterNext = false, ending = false;
    for (uint32_t count = 0; count < 512u; ++count)
    {
        const DecodedInstructionPair d = decodeInstructionPair(image.code.data(), k * 8u);
        if (pairNeedsInterpreter(d.lower, d.upper, d.upperUsage.reserved, d.lowerUsage.reserved) ||
            (endAfterNext && (d.eBit || lowerIsBranch(d.lower, d.upper))))
        {
            out.toInterpreter = true;
            return;
        }

        int32_t ready = cycle;
        const InstructionUsage *usages[2] = {&d.upperUsage, &d.lowerUsage};
        for (const InstructionUsage *usage : usages)
        {
            for (uint32_t index = 0; index < usage->vfReadCount; ++index)
            {
                const VfAccess &access = usage->vfRead[index];
                for (uint32_t c = 0; c < 4u; ++c)
                    if ((access.lanes & (8u >> c)) != 0u)
                        ready = std::max(ready, vf[access.reg][c]);
            }
            for (uint32_t r = 1; r < 16u; ++r)
                if ((usage->viRead & (1u << r)) != 0u)
                    ready = std::max(ready, vi[r]);
            for (uint32_t c = 0; c < 4u; ++c)
                if ((usage->accRead & (8u >> c)) != 0u)
                    ready = std::max(ready, acc[c]);
        }
        if (d.lowerUsage.pipeline == PipelineFdiv || d.lowerUsage.waitQ)
            ready = std::max(ready, fdiv);
        if (d.lowerUsage.pipeline == PipelineEfu)
            ready = std::max(ready, efuRes);
        if (d.lowerUsage.waitP)
            ready = std::max(ready, efu);
        cycle = ready;

        out.pairs.push_back(k);
        out.cycles.push_back(cycle);

        // what this pair leaves in the pipelines (markPairWrites)
        const VfAccess lowerWrite = d.lowerUsage.vfWrite;
        if (lowerWrite.reg != 0u && d.suppressedLowerVf != lowerWrite.reg)
        {
            const int32_t latency = d.lowerUsage.vfLatency != 0u ? d.lowerUsage.vfLatency : d.lowerUsage.latency;
            for (uint32_t c = 0; c < 4u; ++c)
                if ((lowerWrite.lanes & (8u >> c)) != 0u)
                    vf[lowerWrite.reg][c] = cycle + latency;
        }
        const VfAccess upperWrite = d.upperUsage.vfWrite;
        if (upperWrite.reg != 0u)
        {
            const int32_t latency = d.upperUsage.vfLatency != 0u ? d.upperUsage.vfLatency : d.upperUsage.latency;
            for (uint32_t c = 0; c < 4u; ++c)
                if ((upperWrite.lanes & (8u >> c)) != 0u)
                    vf[upperWrite.reg][c] = cycle + latency;
        }
        for (uint32_t r = 1; r < 16u; ++r)
            if ((d.lowerUsage.viWrite & (1u << r)) != 0u)
                vi[r] = cycle + (d.lowerUsage.viLatency != 0u ? d.lowerUsage.viLatency : d.lowerUsage.latency);
        for (uint32_t c = 0; c < 4u; ++c)
            if ((d.upperUsage.accWrite & (8u >> c)) != 0u)
                acc[c] = cycle + kAccForwardLatency;
        if (d.lowerUsage.pipeline == PipelineFdiv && !d.lowerUsage.waitQ)
            fdiv = cycle + d.lowerUsage.latency;
        if (d.lowerUsage.pipeline == PipelineEfu && !d.lowerUsage.waitP)
        {
            efu = cycle + d.lowerUsage.latency;
            efuRes = cycle + (d.lowerUsage.latency > 0u ? d.lowerUsage.latency - 1 : 0);
        }
        ++cycle;

        if (ending)
            break;
        if (endAfterNext)
        {
            ending = false;
            break;
        }
        if (d.eBit)
        {
            out.ends = true;
            endAfterNext = true;
        }
        else if (lowerIsBranch(d.lower, d.upper))
        {
            endAfterNext = true;
            out.branchPair = k;
            out.hasBranch = true;
        }
        k = (k + 1u) % n;
    }
    out.next = (k + 1u) % n;
    out.total = cycle;

    FastImage::Stalls &end = out.exit;
    const auto rel = [cycle](int32_t v) { return static_cast<int16_t>(std::max(0, v - cycle)); };
    for (int r = 0; r < 32; ++r)
        for (int c = 0; c < 4; ++c)
            end.vf[r][c] = rel(vf[r][c]);
    for (int r = 0; r < 16; ++r)
        end.vi[r] = rel(vi[r]);
    for (int c = 0; c < 4; ++c)
        end.acc[c] = rel(acc[c]);
    end.fdiv = rel(fdiv);
    end.efu = rel(efu);
    end.efuResource = rel(efuRes);
}

namespace
{
    int32_t fmacKind(FmacOp op, FmacSrc src, bool masked, bool mac)
    {
        return (static_cast<int32_t>(op) * kFmacSrcs + src) * 4 + (masked ? 2 : 0) + (mac ? 1 : 0);
    }

    // upper code -> arithmetic + operand, for both the fd group and the ACC group (same numbering)
    bool decodeFmac(uint8_t code, FmacOp &op, FmacSrc &src)
    {
        const auto bc = [](uint8_t c) { return static_cast<FmacSrc>(kBcX + (c & 3u)); };
        if (code <= 0x03u) { op = kAdd; src = bc(code); return true; }
        if (code <= 0x07u) { op = kSub; src = bc(code); return true; }
        if (code <= 0x0Bu) { op = kMadd; src = bc(code); return true; }
        if (code <= 0x0Fu) { op = kMsub; src = bc(code); return true; }
        if (code >= 0x18u && code <= 0x1Bu) { op = kMul; src = bc(code); return true; }
        switch (code)
        {
        case 0x1C: op = kMul; src = kQ; return true;
        case 0x1E: op = kMul; src = kI; return true;
        case 0x20: op = kAdd; src = kQ; return true;
        case 0x21: op = kMadd; src = kQ; return true;
        case 0x22: op = kAdd; src = kI; return true;
        case 0x23: op = kMadd; src = kI; return true;
        case 0x24: op = kSub; src = kQ; return true;
        case 0x25: op = kMsub; src = kQ; return true;
        case 0x26: op = kSub; src = kI; return true;
        case 0x27: op = kMsub; src = kI; return true;
        case 0x28: op = kAdd; src = kFull; return true;
        case 0x29: op = kMadd; src = kFull; return true;
        case 0x2A: op = kMul; src = kFull; return true;
        case 0x2C: op = kSub; src = kFull; return true;
        case 0x2D: op = kMsub; src = kFull; return true;
        default: return false;
        }
    }

    bool vuFuseEnabled()
    {
        static const bool on = []
        {
            const char *v = std::getenv("HL_VUFUSE");
            return !(v && v[0] == '0');
        }();
        return on;
    }

    // The matrix transform: MULAx, MADDAy, MADDAz, MADDw with the same dest. Lower ops may sit between them; the four
    // are done together at the MADDw, so none of those may write a register the chain reads, read the MAC flags of the
    // chain, or push flags. Returns the number of chains fused in ops[first..end).
    int fuseTransforms(std::vector<FOp> &ops, size_t first, const void *const *labels)
    {
        static const FmacOp kChainOp[4] = {kMul, kMadd, kMadd, kMadd};
        static const FmacSrc kChainSrc[4] = {kBcX, kBcY, kBcZ, kBcW};
        const auto isStep = [&](const FOp &o, int step, bool &mac) -> bool
        {
            for (int masked = 0; masked < 2; ++masked)
                for (int flags = 0; flags < 2; ++flags)
                    if (o.label == labels[fmacKind(kChainOp[step], kChainSrc[step], masked != 0, flags != 0)])
                    {
                        mac = flags != 0;
                        return true;
                    }
            return false;
        };
        const auto is = [&](const FOp &o, std::initializer_list<int> kinds) -> bool
        {
            for (int k : kinds)
                if (o.label == labels[k])
                    return true;
            return false;
        };
        int fused = 0;
        for (size_t i = first; i < ops.size(); ++i)
        {
            bool mac = false;
            if (!isStep(ops[i], 0, mac) || ops[i].a != kVfAcc)
                continue;
            size_t at[4] = {i, 0, 0, 0};
            int32_t live = mac ? 1 : 0;
            int step = 1;
            bool readsFlags = false;
            std::vector<uint8_t> written;
            size_t j = i + 1;
            for (; j < ops.size() && step < 4; ++j)
            {
                const FOp &o = ops[j];
                if (isStep(o, step, mac) && (step == 3 || o.a == kVfAcc) && o.d == ops[i].d)
                {
                    at[step] = j;
                    live |= (mac ? 1 : 0) << step;
                    ++step;
                }
                else if (is(o, {kLq, kLqPost, kLqPre, kMove, kMr32, kMfir}))
                    written.push_back(o.a);
                else if (is(o, {kFmand, kFmeq, kFmor, kFsand}))
                    readsFlags = true;
                else if (!is(o, {kSq, kSqPost, kSqPre, kIlw, kIlwr, kIsw, kIswr, kIaddiu, kIsubiu, kIadd, kIsub, kIaddi, kIand, kIor, kMtir, kSaveVi}))
                    break;
            }
            if (step != 4 || (readsFlags && live != 0))
                continue;
            bool clash = false;
            for (int n = 0; n < 4; ++n)
                for (uint8_t reg : written)
                    clash = clash || reg == ops[at[n]].b || reg == ops[at[n]].c;
            if (clash)
                continue;
            // [others..., kXform, MULAx, MADDAy, MADDAz, MADDw]
            std::vector<FOp> others, chain;
            for (size_t k = i, n = 0; k <= at[3]; ++k)
            {
                if (n < 4 && k == at[n])
                {
                    chain.push_back(ops[k]);
                    ++n;
                }
                else
                    others.push_back(ops[k]);
            }
            const FOp head{labels[kXform], 0, 0, 0, ops[i].d, 0, 0, live};
            others.push_back(head);
            others.insert(others.end(), chain.begin(), chain.end());
            ops.erase(ops.begin() + static_cast<std::ptrdiff_t>(i), ops.begin() + static_cast<std::ptrdiff_t>(at[3] + 1));
            ops.insert(ops.begin() + static_cast<std::ptrdiff_t>(i), others.begin(), others.end());
            i += others.size() - 1;
            ++fused;
        }
        return fused;
    }

    bool upperWritesFlags(uint32_t upper, uint8_t &dest)
    {
        const uint8_t op = upper & 0x3Fu;
        dest = DEST(upper);
        FmacOp fop;
        FmacSrc src;
        if (op < 0x3Cu)
            return dest != 0u && (decodeFmac(op, fop, src) || op == 0x2Eu);
        const uint8_t special = (upper & 3u) | ((upper >> 4) & 0x7Cu);
        return dest != 0u && (decodeFmac(special, fop, src) || special == 0x2Eu);
    }

    bool lowerReadsMac(uint32_t lower, uint32_t upper)
    {
        if ((upper & 0x80000000u) != 0u)
            return false;
        const uint8_t opHi = (lower >> 25) & 0x7Fu;
        return opHi == 0x18u || opHi == 0x1Au || opHi == 0x1Bu || opHi == 0x16u; // (FSAND of current bits, when it gets here)
    }
}

void VU1Interpreter::fastEmitBlock(FastImage &image, uint32_t start)
{
    const void *const *labels = g_labels;
    FastSimResult sim;
    fastSimulate(image, start, sim);
    image.blocks[start].emitted = true;
    image.entry[start] = static_cast<int32_t>(image.ops.size());
    std::vector<FOp> &ops = image.ops;
    const auto push = [&](int kind, uint8_t a = 0, uint8_t b = 0, uint8_t c = 0, uint8_t d = 0, int32_t imm = 0, uint32_t off = 0, int32_t x = 0) -> FOp &
    {
        ops.push_back(FOp{labels[kind], a, b, c, d, imm, off, x});
        return ops.back();
    };
    if (sim.toInterpreter)
    {
        static int s_said = 0;
        if (s_said < 40)
        {
            ++s_said;
            std::fprintf(stderr, "[vufast] VU%d block at pc 0x%x left to the interpreter\n", m_unit == Unit::VU1 ? 1 : 0, start * 8u);
        }
        push(kToInterpreter, 0, 0, 0, 0, static_cast<int32_t>(start));
        return;
    }

    // MAC flags: which FMAC results can be read before the next one replaces them
    const size_t count = sim.pairs.size();
    std::vector<bool> macLive(count, true);
    {
        int last = -1;
        for (int i = static_cast<int>(count) - 1; i >= 0; --i)
        {
            const uint32_t k = sim.pairs[i];
            uint32_t lower, upper;
            std::memcpy(&lower, image.code.data() + k * 8u, 4);
            std::memcpy(&upper, image.code.data() + k * 8u + 4u, 4);
            uint8_t dest = 0;
            if (!upperWritesFlags(upper, dest))
                continue;
            if (last >= 0)
            {
                const int32_t from = sim.cycles[i] + static_cast<int32_t>(kFmacLatency);
                const int32_t until = sim.cycles[last] + static_cast<int32_t>(kFmacLatency);
                bool read = until > sim.total; // (a reader in the next block could see this one)
                for (size_t j = i; !read && j < count; ++j)
                {
                    uint32_t lo, up;
                    std::memcpy(&lo, image.code.data() + sim.pairs[j] * 8u, 4);
                    std::memcpy(&up, image.code.data() + sim.pairs[j] * 8u + 4u, 4);
                    if (lowerReadsMac(lo, up) && sim.cycles[j] >= from && sim.cycles[j] < until)
                        read = true;
                }
                macLive[i] = read;
            }
            last = i;
        }
    }

    for (size_t index = 0; index < count; ++index)
    {
        const uint32_t k = sim.pairs[index];
        const uint32_t off = static_cast<uint32_t>(sim.cycles[index]);
        const DecodedInstructionPair d = decodeInstructionPair(image.code.data(), k * 8u);

        // ---- the upper instruction's destination
        const uint8_t shadow = d.upperVfShadowReg;
        if (shadow != 0u)
            push(kMove, kVfTemp, shadow, 0, 0xFu);
        const auto vfTarget = [&](uint8_t reg) -> uint8_t
        {
            if (reg == 0u)
                return kVfDiscard;
            return reg == shadow ? kVfTemp : reg;
        };

        const uint32_t up = d.upper;
        const uint8_t dest = DEST(up), ft = FT(up), fs = FS(up), fd = FD(up);
        const uint8_t uop = up & 0x3Fu;
        const uint8_t special = uop >= 0x3Cu ? static_cast<uint8_t>((up & 3u) | ((up >> 4) & 0x7Cu)) : 0xFFu;
        const uint8_t code = uop < 0x3Cu ? uop : special;
        const bool accGroup = uop >= 0x3Cu;
        FmacOp fop;
        FmacSrc fsrc;
        const bool live = macLive[index] || image.stickyLive;
        if (dest != 0u || code == 0x2Fu)
        {
            if (decodeFmac(code, fop, fsrc))
            {
                const uint8_t target = accGroup ? kVfAcc : vfTarget(fd);
                if (!(target == kVfDiscard && !live))
                    push(fmacKind(fop, fsrc, dest != 0xFu, live), target, fs, ft, dest, 0, off);
            }
            else if (code == 0x2Eu)
                push(kOpm, accGroup ? kVfAcc : vfTarget(fd), fs, ft, dest, accGroup ? 1 : 0, off, live ? 1 : 0);
            else if (!accGroup && code >= 0x10u && code <= 0x17u)
                push(kMaxMin, vfTarget(fd), fs, ft, dest, code <= 0x13u ? 1 : 0, 0, code & 3);
            else if (!accGroup && (code == 0x1Du || code == 0x1Fu))
                push(kMaxMin, vfTarget(fd), fs, 0, dest, code == 0x1Du ? 1 : 0, 0, 5);
            else if (!accGroup && (code == 0x2Bu || code == 0x2Fu))
                push(kMaxMin, vfTarget(fd), fs, ft, dest, code == 0x2Bu ? 1 : 0, 0, 4);
            else if (accGroup && special >= 0x10u && special <= 0x13u)
            {
                static const int32_t shifts[4] = {0, 4, 12, 15};
                push(kItof, vfTarget(ft), fs, 0, dest, shifts[special & 3u]);
            }
            else if (accGroup && special >= 0x14u && special <= 0x17u)
            {
                static const int32_t shifts[4] = {0, 4, 12, 15};
                push(kFtoi, vfTarget(ft), fs, 0, dest, shifts[special & 3u]);
            }
            else if (accGroup && special == 0x1Du)
                push(kAbs, vfTarget(ft), fs, 0, dest);
        }

        // ---- the lower instruction
        if (d.iBit)
        {
            int32_t word;
            std::memcpy(&word, &d.lower, 4);
            push(kSetI, 0, 0, 0, 0, word);
        }
        else if (d.lower != 0u && d.lower != 0x8000033Cu)
        {
            const uint32_t lo = d.lower;
            // a branch right after this pair reads the old value of what it writes
            if (d.lowerUsage.delaysNextBranchRead && index + 1u < count)
            {
                uint32_t nextLower, nextUpper;
                std::memcpy(&nextLower, image.code.data() + sim.pairs[index + 1] * 8u, 4);
                std::memcpy(&nextUpper, image.code.data() + sim.pairs[index + 1] * 8u + 4u, 4);
                if (lowerIsBranch(nextLower, nextUpper))
                    for (uint8_t reg = 1; reg < 16u; ++reg)
                        if ((d.lowerUsage.viWrite & (1u << reg)) != 0u)
                        {
                            push(kSaveVi, reg);
                            break;
                        }
            }
            const uint8_t opHi = (lo >> 25) & 0x7Fu;
            const uint8_t ldest = DEST(lo), vfT = FT(lo), vfS = FS(lo), viT = VIT(lo), viS = VIS(lo), viD = VID(lo);
            const int16_t imm11 = IMM11(lo);
            const int32_t imm15 = static_cast<int16_t>(static_cast<int16_t>(lo & 0x7FFu) | static_cast<int32_t>((lo >> 10) & 0x7800u));
            const uint8_t firstLane = (ldest & 8u) ? 0u : (ldest & 4u) ? 1u : (ldest & 2u) ? 2u : 3u;
            // (the previous pair may have written the register a branch reads)
            bool backup = false;
            uint8_t backupReg = 0;
            if (index > 0u)
            {
                const DecodedInstructionPair prev = decodeInstructionPair(image.code.data(), sim.pairs[index - 1] * 8u);
                if (prev.lowerUsage.delaysNextBranchRead)
                    for (uint8_t reg = 1; reg < 16u; ++reg)
                        if ((prev.lowerUsage.viWrite & (1u << reg)) != 0u)
                        {
                            backup = true;
                            backupReg = reg;
                            break;
                        }
            }
            const auto branchVi = [&](uint8_t reg) -> uint8_t { return backup && reg == backupReg ? kViBackup : reg; };
            switch (opHi)
            {
            case 0x00: push(kLq, vfTarget(vfT), viS, 0, ldest, imm11); break;
            case 0x01: push(kSq, 0, vfS, viT, ldest, imm11); break;
            case 0x04: if (viT != 0u) push(kIlw, viT, viS, firstLane, 0, imm11); break;
            case 0x05: push(kIsw, viT, viS, 0, ldest, imm11); break;
            case 0x08: if (viT != 0u) push(kIaddiu, viT, viS, 0, 0, imm15); break;
            case 0x09: if (viT != 0u) push(kIsubiu, viT, viS, 0, 0, imm15); break;
            case 0x15: push(kFsset, 0, 0, 0, 0, static_cast<int32_t>((((lo >> 21) & 1u) << 11) | (lo & 0x7FFu)), off); break;
            case 0x16: if (viT != 0u) push(kFsand, viT, 0, 0, 0, static_cast<int32_t>((((lo >> 21) & 1u) << 11) | (lo & 0x7FFu)), off); break;
            case 0x18: if (viT != 0u) push(kFmeq, viT, viS, 0, 0, 0, off); break;
            case 0x1A: if (viT != 0u) push(kFmand, viT, viS, 0, 0, 0, off); break;
            case 0x1B: if (viT != 0u) push(kFmor, viT, viS, 0, 0, 0, off); break;
            case 0x20: push(kBranch, 0, 0, 0, 0, 0, 0, static_cast<int32_t>((k + 1u + imm11) % image.pairs)); break;
            case 0x21: push(kBranch, viT, 0, 0, 1, static_cast<int32_t>(k + 2u), 0, static_cast<int32_t>((k + 1u + imm11) % image.pairs)); break;
            case 0x24: push(kJump, 0, branchVi(viS), 0, 0, 0); break;
            case 0x25: push(kJump, viT, branchVi(viS), 0, 1, static_cast<int32_t>(k + 2u)); break;
            case 0x28: push(kBranch, branchVi(viT), branchVi(viS), 0, 2, 0, 0, static_cast<int32_t>((k + 1u + imm11) % image.pairs)); break;
            case 0x29: push(kBranch, branchVi(viT), branchVi(viS), 0, 3, 0, 0, static_cast<int32_t>((k + 1u + imm11) % image.pairs)); break;
            case 0x2C: push(kBranch, 0, branchVi(viS), 0, 4, 0, 0, static_cast<int32_t>((k + 1u + imm11) % image.pairs)); break;
            case 0x2D: push(kBranch, 0, branchVi(viS), 0, 5, 0, 0, static_cast<int32_t>((k + 1u + imm11) % image.pairs)); break;
            case 0x2E: push(kBranch, 0, branchVi(viS), 0, 6, 0, 0, static_cast<int32_t>((k + 1u + imm11) % image.pairs)); break;
            case 0x2F: push(kBranch, 0, branchVi(viS), 0, 7, 0, 0, static_cast<int32_t>((k + 1u + imm11) % image.pairs)); break;
            case 0x40:
            {
                const uint8_t funct = lo & 0x3Fu;
                switch (funct)
                {
                case 0x30: if (viD != 0u) push(kIadd, viD, viS, viT); break;
                case 0x31: if (viD != 0u) push(kIsub, viD, viS, viT); break;
                case 0x32: if (viT != 0u) push(kIaddi, viT, viS, 0, 0, static_cast<int32_t>((lo >> 6) & 0x1Fu) << 27 >> 27); break;
                case 0x34: if (viD != 0u) push(kIand, viD, viS, viT); break;
                case 0x35: if (viD != 0u) push(kIor, viD, viS, viT); break;
                default:
                {
                    const uint8_t f2 = (lo & 3u) | ((lo >> 4) & 0x7Cu);
                    switch (f2)
                    {
                    case 0x30: push(kMove, vfTarget(vfT), vfS, 0, ldest); break;
                    case 0x31: push(kMr32, vfTarget(vfT), vfS, 0, ldest); break;
                    case 0x34: push(kLqPost, vfTarget(vfT), viS, 0, ldest); break;
                    case 0x35: push(kSqPost, 0, vfS, viT, ldest); break;
                    case 0x36: push(kLqPre, vfTarget(vfT), viS, 0, ldest); break;
                    case 0x37: push(kSqPre, 0, vfS, viT, ldest); break;
                    case 0x38: push(kDiv, 0, vfS, vfT, static_cast<uint8_t>(((lo >> 21) & 3u) | (((lo >> 23) & 3u) << 2)), 0, off); break;
                    case 0x39: push(kSqrt, 0, 0, vfT, static_cast<uint8_t>(((lo >> 23) & 3u) << 2), 0, off); break;
                    case 0x3A: push(kRsqrt, 0, vfS, vfT, static_cast<uint8_t>(((lo >> 21) & 3u) | (((lo >> 23) & 3u) << 2)), 0, off); break;
                    case 0x3B: push(kWaitQ, 0, 0, 0, 0, 0, off); break;
                    case 0x3C: if (viT != 0u) push(kMtir, viT, vfS, static_cast<uint8_t>((lo >> 21) & 3u)); break;
                    case 0x3D: push(kMfir, vfTarget(vfT), viS, 0, ldest); break;
                    case 0x3E: if (viT != 0u) push(kIlwr, viT, viS, firstLane); break;
                    case 0x3F: push(kIswr, viT, viS, 0, ldest); break;
                    case 0x64: push(kMfp, vfTarget(vfT), 0, 0, ldest, 0, off); break;
                    case 0x68: if (viT != 0u) push(kXtop, viT); break;
                    case 0x69: if (viT != 0u) push(kXitop, viT); break;
                    case 0x6C: push(kXgkick, 0, viS); break;
                    case 0x7B: push(kWaitP, 0, 0, 0, 0, 0, off); break;
                    default: push(kEfu, 0, vfS, 0, 0, static_cast<int32_t>(lo), off); break;
                    }
                    break;
                }
                }
                break;
            }
            default:
                break;
            }
        }
        if (shadow != 0u)
            push(kMove, shadow, kVfTemp, 0, 0xFu);
    }

    if (sim.ends)
        push(kEndProgram, 0, 0, 0, 0, sim.total, 0, static_cast<int32_t>(sim.next));
    else
        push(kEnd, 0, 0, 0, 0, sim.total, 0, static_cast<int32_t>(sim.next));

    if (vuFuseEnabled())
    {
        const int fused = fuseTransforms(ops, static_cast<size_t>(image.entry[start]), labels);
        static int s_total = 0;
        if (fused > 0 && s_total < 40)
        {
            s_total += fused;
            std::fprintf(stderr, "[vufast] %d matrix chain(s) fused at pc 0x%x\n", fused, start * 8u);
        }
    }

    static const bool s_native = []
    {
        const char *v = std::getenv("HL_VUNATIVE");
        return !(v && v[0] == '0');
    }();
    if (s_native)
    {
        const size_t first = static_cast<size_t>(image.entry[start]), size = ops.size() - first;
        uint64_t hash = 1469598103934665603ull;
        for (size_t i = first; i < ops.size(); ++i)
        {
            const FOp &o = ops[i];
            uint32_t kind = 0;
            while (kind < kKinds && labels[kind] != o.label)
                ++kind;
            for (const uint32_t v : {kind, uint32_t{o.a}, uint32_t{o.b}, uint32_t{o.c}, uint32_t{o.d}, static_cast<uint32_t>(o.imm), o.off, static_cast<uint32_t>(o.x)})
                hash = (hash ^ v) * 1099511628211ull;
        }
        for (const NativeKey &key : kNativeKeys)
            if (key.hash == hash && key.ops == size)
            {
                ops[first].label = labels[kKinds];
                ops[first].x = key.id;
                static int s_logged = 0;
                if (s_logged < 40)
                {
                    ++s_logged;
                    std::fprintf(stderr, "[vunative] block pc 0x%x runs compiled\n", start * 8u);
                }
                return;
            }
    }

}

void VU1Interpreter::fastTranslate(FastImage &image, uint32_t start)
{
    // Flow the stall state through the blocks reachable from here, then emit the new ones.
    std::vector<uint32_t> work{start};
    std::vector<uint32_t> region;
    if (image.blocks.find(start) == image.blocks.end())
        image.blocks[start] = FastImage::Block{FastImage::Stalls{}};
    for (size_t guard = 0; !work.empty() && guard < 20000u; ++guard)
    {
        const uint32_t b = work.back();
        work.pop_back();
        if (std::find(region.begin(), region.end(), b) == region.end())
            region.push_back(b);
        FastSimResult sim;
        fastSimulate(image, b, sim);
        if (sim.toInterpreter || sim.ends)
            continue;
        const auto flowTo = [&](uint32_t to)
        {
            auto found = image.blocks.find(to);
            if (found == image.blocks.end())
            {
                image.blocks[to] = FastImage::Block{sim.exit};
                work.push_back(to);
                return;
            }
            if (found->second.emitted)
                return;
            bool changed = false;
            FastImage::Stalls &in = found->second.in;
            const auto join = [&changed](int16_t &slot, int16_t value)
            {
                if (value > slot)
                {
                    slot = value;
                    changed = true;
                }
            };
            for (int r = 0; r < 32; ++r)
                for (int c = 0; c < 4; ++c)
                    join(in.vf[r][c], sim.exit.vf[r][c]);
            for (int r = 0; r < 16; ++r)
                join(in.vi[r], sim.exit.vi[r]);
            for (int c = 0; c < 4; ++c)
                join(in.acc[c], sim.exit.acc[c]);
            join(in.fdiv, sim.exit.fdiv);
            join(in.efu, sim.exit.efu);
            join(in.efuResource, sim.exit.efuResource);
            if (changed)
                work.push_back(to);
        };
        if (!sim.hasBranch)
        {
            flowTo(sim.next);
            continue;
        }
        uint32_t lower;
        std::memcpy(&lower, image.code.data() + sim.branchPair * 8u, 4);
        const uint8_t opHi = (lower >> 25) & 0x7Fu;
        if (opHi == 0x24u || opHi == 0x25u)
            continue; // JR, JALR: wherever they land starts clear
        flowTo((sim.branchPair + 1u + IMM11(lower)) % image.pairs);
        if (opHi != 0x20u && opHi != 0x21u)
            flowTo(sim.next);
    }
    for (uint32_t b : region)
        if (!image.blocks[b].emitted)
            fastEmitBlock(image, b);
}

// ---------------------------------------------------------------------------------------------------------------------
// XGKICK at once
// ---------------------------------------------------------------------------------------------------------------------
void VU1Interpreter::fastKick(uint8_t *data, uint32_t dataSize, uint32_t qwordAddress)
{
    const uint32_t mask = dataSize - 1u;
    uint32_t source = (qwordAddress * 16u) & mask;
    uint32_t total = 0;
    uint8_t *packet = m_xgkick.packet.data();
    for (;;)
    {
        if (total > XgkickPipeline::kBufferSize - 16u)
            return;
        uint64_t tagLo;
        std::memcpy(&tagLo, data + source, sizeof(tagLo));
        const uint32_t nloop = static_cast<uint32_t>(tagLo & 0x7FFFu);
        const uint32_t format = static_cast<uint32_t>((tagLo >> 58) & 3u);
        uint32_t nreg = static_cast<uint32_t>((tagLo >> 60) & 0xFu);
        if (nreg == 0u)
            nreg = 16u;
        uint64_t bytes = 16u;
        if (format == 0u)
            bytes += static_cast<uint64_t>(nloop) * nreg * 16u;
        else if (format == 1u)
            bytes += ((static_cast<uint64_t>(nloop) * nreg + 1u) & ~1ull) * 8u;
        else
            bytes += static_cast<uint64_t>(nloop) * 16u;
        if (bytes > XgkickPipeline::kBufferSize - total)
            return;
        uint32_t left = static_cast<uint32_t>(bytes);
        while (left != 0u)
        {
            const uint32_t chunk = std::min(left, dataSize - source);
            std::memcpy(packet + total, data + source, chunk);
            total += chunk;
            left -= chunk;
            source = (source + chunk) & mask;
        }
        if (((tagLo >> 15) & 1u) != 0u)
            break;
    }
    if (m_kickCapture)
        m_kickCapture->insert(m_kickCapture->end(), packet, packet + total);
    if (m_kickDry)
        return;
    if (m_activeMemory)
        m_activeMemory->submitGifPacket(GifPathId::Path1, packet, total);
    else if (m_activeGs)
        m_activeGs->processGIFPacket(packet, total);
}

// ---------------------------------------------------------------------------------------------------------------------
// Execution
// ---------------------------------------------------------------------------------------------------------------------

// Returns true when the run is over (ended, or out of budget); false to continue in the interpreter at m_state.pc.
bool VU1Interpreter::fastExecute(uint8_t *vuCode, uint32_t codeSize, uint8_t *vuData, uint32_t dataSize, GS &gs, PS2Memory *memory, uint32_t maxCycles)
{
#define FMAC_LABELS_SRC(OP, SRC) &&L_##OP##_##SRC##_FF, &&L_##OP##_##SRC##_FM, &&L_##OP##_##SRC##_MF, &&L_##OP##_##SRC##_MM
#define FMAC_LABELS_OP(OP)                                                                                       \
    FMAC_LABELS_SRC(OP, FULL), FMAC_LABELS_SRC(OP, BCX), FMAC_LABELS_SRC(OP, BCY), FMAC_LABELS_SRC(OP, BCZ),     \
        FMAC_LABELS_SRC(OP, BCW), FMAC_LABELS_SRC(OP, Q), FMAC_LABELS_SRC(OP, I)
    static const void *const labels[] = {
        FMAC_LABELS_OP(ADD_), FMAC_LABELS_OP(SUB_), FMAC_LABELS_OP(MUL_), FMAC_LABELS_OP(MADD_), FMAC_LABELS_OP(MSUB_),
        &&L_Opm, &&L_MaxMin, &&L_Itof, &&L_Ftoi, &&L_Abs, &&L_Move, &&L_Mr32, &&L_SetI,
        &&L_Lq, &&L_LqPost, &&L_LqPre, &&L_Sq, &&L_SqPost, &&L_SqPre, &&L_Ilw, &&L_Ilwr, &&L_Isw, &&L_Iswr,
        &&L_Iaddiu, &&L_Isubiu, &&L_Iadd, &&L_Isub, &&L_Iaddi, &&L_Iand, &&L_Ior, &&L_Mtir, &&L_Mfir, &&L_Xtop, &&L_Xitop, &&L_SaveVi,
        &&L_Fmand, &&L_Fmor, &&L_Fmeq, &&L_Fsand, &&L_Fsset,
        &&L_Div, &&L_Sqrt, &&L_Rsqrt, &&L_WaitQ, &&L_Efu, &&L_WaitP, &&L_Mfp, &&L_Xgkick,
        &&L_Branch, &&L_Jump, &&L_End, &&L_EndProgram, &&L_ToInterpreter, &&L_Xform,
        &&L_Native,
    };
    g_labels = labels;

    // the image of the code now in memory
    const uint64_t generation = m_unit == Unit::VU1 ? memory->getVU1CodeGeneration() : memory->getVU0CodeGeneration();
    if (!m_fastImage || m_fastGeneration != generation)
    {
        m_fastGeneration = generation;
        const uint64_t hash = codeHash(vuCode, codeSize);
        auto found = m_fastImages.find(hash);
        if (found == m_fastImages.end())
        {
            if (m_fastImages.size() >= 512u)
                m_fastImages.clear();
            auto image = std::make_shared<FastImage>();
            image->pairs = codeSize / 8u;
            image->code.assign(vuCode, vuCode + codeSize);
            image->entry.assign(image->pairs, -1);
            image->ops.reserve(4096);
            for (uint32_t k = 0; k < image->pairs; ++k)
            {
                uint32_t lower, upper;
                std::memcpy(&lower, vuCode + k * 8u, 4);
                std::memcpy(&upper, vuCode + k * 8u + 4u, 4);
                const uint8_t opHi = (lower >> 25) & 0x7Fu;
                if ((upper & 0x80000000u) == 0u && (opHi == 0x14u || opHi == 0x16u || opHi == 0x17u))
                {
                    image->statusLive = true;
                    const uint32_t mask = ((lower >> 21) & 1u) << 11 | (lower & 0x7FFu);
                    if (opHi != 0x16u || (mask & 0xFC0u) != 0u)
                        image->stickyLive = true;
                }
            }
            found = m_fastImages.emplace(hash, std::move(image)).first;
        }
        m_fastImage = found->second;
    }
    FastImage &image = *m_fastImage;

    alignas(16) float vf[kVfCount][4];
    int32_t vi[17];
    std::memcpy(vf, m_state.vf, sizeof(m_state.vf));
    std::memcpy(vf[kVfAcc], m_state.acc, sizeof(m_state.acc));
    std::memcpy(vi, m_state.vi, sizeof(m_state.vi));
    vi[kViBackup] = 0;

    uint64_t cyc = m_cycle;
    const uint64_t budget = m_cycle + maxCycles;
    // the flag pipeline: entries in order, each ready 4 cycles after its pair (the interpreter's commit, in ps2_vu1_core.cpp)
    using FlagEntry = HlFlagEntry;
    FlagEntry flagRing[16];
    uint32_t flagHead = 0, flagTail = 0;
    const bool statusLive = image.statusLive;
    const auto applyFlag = [this](const FlagEntry &e)
    {
        if (e.type == 0u)
        {
            m_state.mac = e.mac;
            if (e.status != 0xFFFFu)
                m_state.status = (m_state.status & 0xFF0u) | e.status | ((e.status | e.sticky) << 6);
        }
        else
            m_state.status = (m_state.status & 0x03Fu) | (static_cast<uint32_t>(e.status) & 0xFC0u);
    };
    const auto statusOfMac = [](uint32_t mac) -> uint16_t
    {
        return static_cast<uint16_t>(((mac & 0x000Fu) ? 1u : 0u) | ((mac & 0x00F0u) ? 2u : 0u) | ((mac & 0x0F00u) ? 4u : 0u) | ((mac & 0xF000u) ? 8u : 0u));
    };
#define HL_COMMIT_FLAGS(now) do { while (flagHead != flagTail && flagRing[flagHead & 15u].ready <= (now)) { applyFlag(flagRing[flagHead & 15u]); ++flagHead; } } while (0)
#define HL_PUSH_FLAG(entry) do { if (flagTail - flagHead == 16u) { applyFlag(flagRing[flagHead & 15u]); ++flagHead; } flagRing[flagTail & 15u] = entry; ++flagTail; } while (0)
    const uint32_t dataMask = dataSize - 1u;
    const uint32_t pairMask = image.pairs - 1u;
    int32_t branchTo = -1;
    uint32_t nextPair;
    bool ended = false, toInterpreter = false;
    VuFpMode fpMode;

    const auto commitP = [this](uint64_t now)
    {
        for (ScalarPipelineEntry &entry : m_efu)
            if (entry.valid && entry.readyCycle <= now)
            {
                m_state.p = entry.value;
                entry = {};
            }
    };

#define NEXT do { ++op; goto *op->label; } while (0)
#define NOW (cyc + op->off)
#define COMMIT_Q(now) do { if (m_fdiv.valid && m_fdiv.readyCycle <= (now)) { m_state.q = m_fdiv.value; m_fdiv.valid = false; } } while (0)

    const FOp *op;
    uint32_t pair = (m_state.pc / 8u) & pairMask;
    goto L_Enter;

// --- the FMAC group: 5 operations x 7 kinds of second operand x (dest xyzw or not) x (flags or not)
#define HL_STORE_F ST(vf[op->a], r);
#define HL_STORE_M storeMasked(vf[op->a], r, op->d);
#define HL_MAC_F(OP)
// (product-sum instructions: the product's conditions go to the sticky flags too)
#define HL_STICKY_ADD_ 0u
#define HL_STICKY_SUB_ 0u
#define HL_STICKY_MUL_ 0u
#define HL_STICKY_MADD_ statusOfMac(macOf(MUL(a, b), op->d))
#define HL_STICKY_MSUB_ statusOfMac(macOf(MUL(a, b), op->d))
#define HL_MAC_M(OP)                                                                                                  \
    {                                                                                                                 \
        const uint32_t mac = macOf(r, op->d);                                                                         \
        const FlagEntry entry{NOW + kFmacLatency, mac, statusLive ? statusOfMac(mac) : uint16_t{0},                   \
                              statusLive ? static_cast<uint16_t>(HL_STICKY_##OP) : uint16_t{0}, 0u};                  \
        HL_PUSH_FLAG(entry);                                                                                          \
    }
#define HL_SRC_FULL Vec b = LD(vf[op->c]);
#define HL_SRC_BCX Vec b = LD1(&vf[op->c][0]);
#define HL_SRC_BCY Vec b = LD1(&vf[op->c][1]);
#define HL_SRC_BCZ Vec b = LD1(&vf[op->c][2]);
#define HL_SRC_BCW Vec b = LD1(&vf[op->c][3]);
#define HL_SRC_Q COMMIT_Q(NOW); Vec b = SET1(m_state.q);
#define HL_SRC_I Vec b = SET1(m_state.i);
#define HL_EXPR_ADD_ ADD(a, b)
#define HL_EXPR_SUB_ SUB(a, b)
#define HL_EXPR_MUL_ MUL(a, b)
#define HL_EXPR_MADD_ ADD(LD(vf[kVfAcc]), MUL(a, b))
#define HL_EXPR_MSUB_ SUB(LD(vf[kVfAcc]), MUL(a, b))
#define HL_REDO_ADD_ ADD(a, b)
#define HL_REDO_SUB_ SUB(a, b)
#define HL_REDO_MUL_ MUL(a, b)
#define HL_REDO_MADD_ ADD(normOperand(LD(vf[kVfAcc])), MUL(a, b))
#define HL_REDO_MSUB_ SUB(normOperand(LD(vf[kVfAcc])), MUL(a, b))
#define FMAC_BODY(OP, SRC, MK, MC)                            \
    {                                                         \
        Vec a = LD(vf[op->b]);                                \
        HL_SRC_##SRC                                          \
        Vec r = HL_EXPR_##OP;                                 \
        if (HL_UNLIKELY(anySpecial(r)))                       \
        {                                                     \
            a = normOperand(a);                               \
            b = normOperand(b);                               \
            r = HL_REDO_##OP;                                 \
        }                                                     \
        HL_MAC_##MC(OP)                                       \
        HL_STORE_##MK                                         \
        NEXT;                                                 \
    }                                                        
#define FMAC_ONE(OP, SRC, MK, MC) L_##OP##_##SRC##_##MK##MC: FMAC_BODY(OP, SRC, MK, MC)
#define FMAC_SRC(OP, SRC) FMAC_ONE(OP, SRC, F, F) FMAC_ONE(OP, SRC, F, M) FMAC_ONE(OP, SRC, M, F) FMAC_ONE(OP, SRC, M, M)
#define FMAC_OP(OP) FMAC_SRC(OP, FULL) FMAC_SRC(OP, BCX) FMAC_SRC(OP, BCY) FMAC_SRC(OP, BCZ) FMAC_SRC(OP, BCW) FMAC_SRC(OP, Q) FMAC_SRC(OP, I)
    FMAC_OP(ADD_)
    FMAC_OP(SUB_)
    FMAC_OP(MUL_)
    FMAC_OP(MADD_)
    FMAC_OP(MSUB_)

L_Xform:
{
    const FOp *o = op + 1;
    const Vec a0 = LD(vf[o[0].b]), b0 = LD1(&vf[o[0].c][0]);
    const Vec a1 = LD(vf[o[1].b]), b1 = LD1(&vf[o[1].c][1]);
    const Vec a2 = LD(vf[o[2].b]), b2 = LD1(&vf[o[2].c][2]);
    const Vec a3 = LD(vf[o[3].b]), b3 = LD1(&vf[o[3].c][3]);
    const Vec r0 = MUL(a0, b0);
    const Vec p1 = MUL(a1, b1), p2 = MUL(a2, b2), p3 = MUL(a3, b3);
    const Vec r1 = ADD(r0, p1);
    const Vec r2 = ADD(r1, p2);
    const Vec r3 = ADD(r2, p3);
    // a special value in any step reaches r3: then the four originals (next) do it, operands normalized
    if (HL_UNLIKELY(anySpecial(r3)))
        NEXT;
    if (HL_UNLIKELY(op->x != 0))
    {
        const Vec result[4] = {r0, r1, r2, r3};
        const Vec product[4] = {r0, p1, p2, p3};
        for (int n = 0; n < 4; ++n)
        {
            if ((op->x & (1 << n)) == 0)
                continue;
            const uint32_t mac = macOf(result[n], op->d);
            const uint16_t sticky = (statusLive && n > 0) ? statusOfMac(macOf(product[n], op->d)) : uint16_t{0};
            const FlagEntry entry{cyc + o[n].off + kFmacLatency, mac, statusLive ? statusOfMac(mac) : uint16_t{0}, sticky, 0u};
            HL_PUSH_FLAG(entry);
        }
    }
    if (op->d == 0xFu)
    {
        ST(vf[kVfAcc], r2);
        ST(vf[o[3].a], r3);
    }
    else
    {
        storeMasked(vf[kVfAcc], r2, op->d);
        storeMasked(vf[o[3].a], r3, op->d);
    }
    op += 4;
    NEXT;
}

L_Opm:
{
    // OPMSUB (imm 0): ACC - cross, OPMULA (imm 1): cross; w is 0
    alignas(16) float s[4], t[4], acc[4], res[4];
    ST(s, normOperand(LD(vf[op->b])));
    ST(t, normOperand(LD(vf[op->c])));
    ST(acc, normOperand(LD(vf[kVfAcc])));
    static constexpr uint8_t left[3] = {1u, 2u, 0u}, right[3] = {2u, 0u, 1u};
    uint32_t mac = 0u;
    for (int c = 0; c < 3; ++c)
    {
        // Culling reads the sign of this: as the interpreter, from the exact result (a double holds the product exactly).
        const float product = s[left[c]] * t[right[c]];
        const double exactProduct = static_cast<double>(s[left[c]]) * static_cast<double>(t[right[c]]);
        const double exact = op->imm ? exactProduct : static_cast<double>(acc[c]) - exactProduct;
        float value = op->imm ? product : acc[c] - product;
        const double magnitude = std::fabs(exact);
        const uint32_t lane = 8u >> c;
        uint32_t flags = std::signbit(exact) ? lane << 4 : 0u;
        if (magnitude == 0.0)
        {
            flags |= lane;
            value = std::signbit(exact) ? -0.0f : 0.0f;
        }
        else if (magnitude > static_cast<double>(std::numeric_limits<float>::max()))
        {
            flags |= lane << 12;
            value = std::signbit(exact) ? -std::numeric_limits<float>::max() : std::numeric_limits<float>::max();
        }
        else if (magnitude < static_cast<double>(std::numeric_limits<float>::min()))
        {
            flags |= lane | (lane << 8);
            value = std::signbit(exact) ? -0.0f : 0.0f;
        }
        mac |= flags;
        res[c] = value;
    }
    res[3] = 0.0f;
    mac |= 1u; // (w is an exact zero)
    if (op->x)
    {
        mac &= op->d * 0x1111u;
        const FlagEntry entry{NOW + kFmacLatency, mac, statusLive ? statusOfMac(mac) : uint16_t{0}, 0u, 0u};
        HL_PUSH_FLAG(entry);
    }
    storeMasked(vf[op->a], LD(res), op->d);
    NEXT;
}
L_MaxMin:
{
    // imm: 1 max, 0 min; x: 0..3 broadcast of ft, 4 ft, 5 the I register
    int32_t s[4], t[4], res[4];
    std::memcpy(s, vf[op->b], 16);
    if (op->x <= 3)
        std::memcpy(t, vf[op->c], 16), t[0] = t[1] = t[2] = t[3] = t[op->x];
    else if (op->x == 4)
        std::memcpy(t, vf[op->c], 16);
    else
    {
        std::memcpy(&t[0], &m_state.i, 4);
        t[1] = t[2] = t[3] = t[0];
    }
    for (int c = 0; c < 4; ++c)
        res[c] = op->imm ? maxRaw(s[c], t[c]) : minRaw(s[c], t[c]);
    alignas(16) float out[4];
    std::memcpy(out, res, 16);
    storeMasked(vf[op->a], LD(out), op->d);
    NEXT;
}
L_Itof:
{
    alignas(16) float out[4];
#if defined(__aarch64__)
    const Vec value = vcvtq_f32_s32(vreinterpretq_s32_f32(LD(vf[op->b])));
#else
    const Vec value = _mm_cvtepi32_ps(_mm_castps_si128(LD(vf[op->b])));
#endif
    const Vec r = op->imm ? MUL(value, SET1(1.0f / static_cast<float>(1 << op->imm))) : value;
    ST(out, r);
    storeMasked(vf[op->a], LD(out), op->d);
    NEXT;
}
L_Ftoi:
{
    const Vec value = normOperand(LD(vf[op->b]));
    const Vec scaled = op->imm ? MUL(value, SET1(static_cast<float>(1 << op->imm))) : value;
#if defined(__aarch64__)
    const Vec r = vreinterpretq_f32_s32(vcvtq_s32_f32(scaled));
#else
    alignas(16) int32_t out[4];
    _mm_store_si128(reinterpret_cast<__m128i *>(out), _mm_cvttps_epi32(scaled));
    alignas(16) float in[4];
    ST(in, scaled);
    for (int c = 0; c < 4; ++c)
        if (out[c] == std::numeric_limits<int32_t>::min() && in[c] > 0.0f)
            out[c] = std::numeric_limits<int32_t>::max();
    const Vec r = _mm_castsi128_ps(_mm_load_si128(reinterpret_cast<const __m128i *>(out)));
#endif
    storeMasked(vf[op->a], r, op->d);
    NEXT;
}
L_Abs:
{
    alignas(16) float out[4];
    ST(out, normOperand(LD(vf[op->b])));
    for (float &value : out)
        value = std::fabs(value);
    storeMasked(vf[op->a], LD(out), op->d);
    NEXT;
}
L_Move:
    storeMasked(vf[op->a], LD(vf[op->b]), op->d);
    NEXT;
L_Mr32:
{
    alignas(16) const float out[4] = {vf[op->b][1], vf[op->b][2], vf[op->b][3], vf[op->b][0]};
    storeMasked(vf[op->a], LD(out), op->d);
    NEXT;
}
L_SetI:
{
    float value;
    std::memcpy(&value, &op->imm, 4);
    m_state.i = normScalar(value);
    NEXT;
}

// --- memory
L_Lq:
{
    const uint32_t addr = (static_cast<uint32_t>(vi[op->b] + op->imm) * 16u) & dataMask;
    alignas(16) float value[4];
    std::memcpy(value, vuData + addr, 16);
    storeMasked(vf[op->a], LD(value), op->d);
    NEXT;
}
L_LqPost:
{
    const uint32_t addr = (static_cast<uint32_t>(static_cast<uint16_t>(vi[op->b])) * 16u) & dataMask;
    alignas(16) float value[4];
    std::memcpy(value, vuData + addr, 16);
    storeMasked(vf[op->a], LD(value), op->d);
    if (op->b != 0u)
        vi[op->b] = static_cast<int16_t>(vi[op->b] + 1);
    NEXT;
}
L_LqPre:
{
    if (op->b != 0u)
        vi[op->b] = static_cast<int16_t>(vi[op->b] - 1);
    const uint32_t addr = (static_cast<uint32_t>(static_cast<uint16_t>(vi[op->b])) * 16u) & dataMask;
    alignas(16) float value[4];
    std::memcpy(value, vuData + addr, 16);
    storeMasked(vf[op->a], LD(value), op->d);
    NEXT;
}
#define HL_STORE_QWORD(addr)                                       \
    {                                                              \
        alignas(16) float old[4];                                  \
        std::memcpy(old, vuData + (addr), 16);                     \
        const Vec merged = [&] {                                   \
            alignas(16) float tmp[4];                              \
            std::memcpy(tmp, old, 16);                             \
            storeMasked(tmp, LD(vf[op->b]), op->d);                \
            return LD(tmp);                                        \
        }();                                                       \
        alignas(16) float out[4];                                  \
        ST(out, merged);                                           \
        std::memcpy(vuData + (addr), out, 16);                     \
    }
L_Sq:
{
    const uint32_t addr = (static_cast<uint32_t>(vi[op->c] + op->imm) * 16u) & dataMask;
    HL_STORE_QWORD(addr)
    NEXT;
}
L_SqPost:
{
    const uint32_t addr = (static_cast<uint32_t>(static_cast<uint16_t>(vi[op->c])) * 16u) & dataMask;
    HL_STORE_QWORD(addr)
    if (op->c != 0u)
        vi[op->c] = static_cast<int16_t>(vi[op->c] + 1);
    NEXT;
}
L_SqPre:
{
    if (op->c != 0u)
        vi[op->c] = static_cast<int16_t>(vi[op->c] - 1);
    const uint32_t addr = (static_cast<uint32_t>(static_cast<uint16_t>(vi[op->c])) * 16u) & dataMask;
    HL_STORE_QWORD(addr)
    NEXT;
}
L_Ilw:
{
    const uint32_t addr = (static_cast<uint32_t>(vi[op->b] + op->imm) * 16u) & dataMask;
    uint32_t value;
    std::memcpy(&value, vuData + addr + op->c * 4u, 4);
    vi[op->a] = static_cast<int16_t>(value & 0xFFFFu);
    NEXT;
}
L_Ilwr:
{
    const uint32_t addr = (static_cast<uint32_t>(static_cast<uint16_t>(vi[op->b])) * 16u) & dataMask;
    uint32_t value;
    std::memcpy(&value, vuData + addr + op->c * 4u, 4);
    vi[op->a] = static_cast<int16_t>(value & 0xFFFFu);
    NEXT;
}
L_Isw:
{
    const uint32_t addr = (static_cast<uint32_t>(vi[op->b] + op->imm) * 16u) & dataMask;
    const uint32_t value = static_cast<uint16_t>(vi[op->a]);
    for (int c = 0; c < 4; ++c)
        if ((op->d & (8u >> c)) != 0u)
            std::memcpy(vuData + addr + c * 4, &value, 4);
    NEXT;
}
L_Iswr:
{
    const uint32_t addr = (static_cast<uint32_t>(static_cast<uint16_t>(vi[op->b])) * 16u) & dataMask;
    const uint32_t value = static_cast<uint16_t>(vi[op->a]);
    for (int c = 0; c < 4; ++c)
        if ((op->d & (8u >> c)) != 0u)
            std::memcpy(vuData + addr + c * 4, &value, 4);
    NEXT;
}

// --- integers
L_Iaddiu: vi[op->a] = static_cast<int16_t>(vi[op->b] + op->imm); NEXT;
L_Isubiu: vi[op->a] = static_cast<int16_t>(vi[op->b] - op->imm); NEXT;
L_Iadd: vi[op->a] = static_cast<int16_t>(vi[op->b] + vi[op->c]); NEXT;
L_Isub: vi[op->a] = static_cast<int16_t>(vi[op->b] - vi[op->c]); NEXT;
L_Iaddi: vi[op->a] = static_cast<int16_t>(vi[op->b] + op->imm); NEXT;
L_Iand: vi[op->a] = static_cast<int16_t>(vi[op->b] & vi[op->c]); NEXT;
L_Ior: vi[op->a] = static_cast<int16_t>(vi[op->b] | vi[op->c]); NEXT;
L_Mtir:
{
    uint32_t value;
    std::memcpy(&value, &vf[op->b][op->c], 4);
    vi[op->a] = static_cast<int16_t>(value & 0xFFFFu);
    NEXT;
}
L_Mfir:
{
    const int32_t value = static_cast<int16_t>(vi[op->b]);
    alignas(16) int32_t words[4] = {value, value, value, value};
    alignas(16) float out[4];
    std::memcpy(out, words, 16);
    storeMasked(vf[op->a], LD(out), op->d);
    NEXT;
}
L_Xtop: vi[op->a] = static_cast<int16_t>(m_state.top & 0x3FFu); NEXT;
L_Xitop: vi[op->a] = static_cast<int16_t>(m_state.itop & 0x3FFu); NEXT;
L_SaveVi: vi[kViBackup] = vi[op->a]; NEXT;

// --- flags
L_Fmand:
{
    HL_COMMIT_FLAGS(NOW);
    vi[op->a] = static_cast<int16_t>(m_state.mac & static_cast<uint16_t>(vi[op->b]));
    NEXT;
}
L_Fmor:
{
    HL_COMMIT_FLAGS(NOW);
    vi[op->a] = static_cast<int16_t>(m_state.mac | static_cast<uint16_t>(vi[op->b]));
    NEXT;
}
L_Fmeq:
{
    HL_COMMIT_FLAGS(NOW);
    vi[op->a] = (m_state.mac & 0xFFFFu) == static_cast<uint16_t>(vi[op->b]) ? 1 : 0;
    NEXT;
}
L_Fsand:
{
    HL_COMMIT_FLAGS(NOW);
    vi[op->a] = static_cast<int16_t>((m_state.status & 0xFFFu) & static_cast<uint32_t>(op->imm));
    NEXT;
}
L_Fsset:
{
    // cancels the status of an instruction issued in the same cycle (queueFsset)
    const uint64_t ready = NOW + kFmacLatency;
    if (flagHead != flagTail && flagRing[(flagTail - 1u) & 15u].ready == ready && flagRing[(flagTail - 1u) & 15u].type == 0u)
        flagRing[(flagTail - 1u) & 15u].status = 0xFFFFu;
    const FlagEntry entry{ready, 0u, static_cast<uint16_t>(static_cast<uint32_t>(op->imm) & 0xFC0u), 0u, 1u};
    HL_PUSH_FLAG(entry);
    NEXT;
}

// --- Q and P
L_Div:
{
    if (m_fdiv.valid)
        m_state.q = m_fdiv.value;
    const float num = normScalar(vf[op->b][op->d & 3u]);
    const float den = normScalar(vf[op->c][op->d >> 2]);
    float result;
    if (den == 0.0f)
        result = std::signbit(num) != std::signbit(den) ? -std::numeric_limits<float>::max() : std::numeric_limits<float>::max();
    else
        result = normScalar(num / den);
    m_fdiv.valid = true;
    m_fdiv.readyCycle = NOW + 7u;
    m_fdiv.value = result;
    NEXT;
}
L_Sqrt:
{
    if (m_fdiv.valid)
        m_state.q = m_fdiv.value;
    m_fdiv.valid = true;
    m_fdiv.readyCycle = NOW + 7u;
    m_fdiv.value = normScalar(std::sqrt(std::fabs(normScalar(vf[op->c][op->d >> 2]))));
    NEXT;
}
L_Rsqrt:
{
    if (m_fdiv.valid)
        m_state.q = m_fdiv.value;
    const float num = normScalar(vf[op->b][op->d & 3u]);
    const float den = std::sqrt(std::fabs(normScalar(vf[op->c][op->d >> 2])));
    float result;
    if (den != 0.0f)
        result = normScalar(num / den);
    else
        result = std::signbit(num) ? -std::numeric_limits<float>::max() : std::numeric_limits<float>::max();
    m_fdiv.valid = true;
    m_fdiv.readyCycle = NOW + 13u;
    m_fdiv.value = result;
    NEXT;
}
L_WaitQ:
{
    if (m_fdiv.valid)
    {
        // (a stall the block's model did not foresee moves everything after it)
        if (m_fdiv.readyCycle > NOW)
            cyc += m_fdiv.readyCycle - NOW;
        m_state.q = m_fdiv.value;
        m_fdiv.valid = false;
    }
    NEXT;
}
L_Efu:
{
    // the interpreter's own code, with its P pipeline
    uint32_t word = static_cast<uint32_t>(op->imm);
    std::memcpy(m_state.vf[op->b], vf[op->b], 16);
    m_cycle = NOW;
    commitP(m_cycle);
    execLower(word, vuData, dataSize, gs, memory, 0u);
    NEXT;
}
L_WaitP:
{
    uint64_t last = 0;
    for (const ScalarPipelineEntry &entry : m_efu)
        if (entry.valid)
            last = std::max(last, entry.readyCycle);
    if (last > NOW)
        cyc += last - NOW;
    commitP(NOW);
    NEXT;
}
L_Mfp:
{
    commitP(NOW);
    storeMasked(vf[op->a], SET1(m_state.p), op->d);
    NEXT;
}
L_Xgkick:
    fastKick(vuData, dataSize, static_cast<uint16_t>(vi[op->b]));
    NEXT;

// --- control flow
L_Branch:
{
    bool taken = false;
    switch (op->d)
    {
    case 0: taken = true; break;
    case 1: taken = true; if (op->a != 0u) vi[op->a] = static_cast<int16_t>(op->imm); break;
    case 2: taken = static_cast<int16_t>(vi[op->b]) == static_cast<int16_t>(vi[op->a]); break;
    case 3: taken = static_cast<int16_t>(vi[op->b]) != static_cast<int16_t>(vi[op->a]); break;
    case 4: taken = static_cast<int16_t>(vi[op->b]) < 0; break;
    case 5: taken = static_cast<int16_t>(vi[op->b]) > 0; break;
    case 6: taken = static_cast<int16_t>(vi[op->b]) <= 0; break;
    default: taken = static_cast<int16_t>(vi[op->b]) >= 0; break;
    }
    branchTo = taken ? op->x : -1;
    NEXT;
}
L_Jump:
{
    branchTo = static_cast<int32_t>(static_cast<uint16_t>(vi[op->b]) & pairMask);
    if (op->d == 1u && op->a != 0u)
        vi[op->a] = static_cast<int16_t>(op->imm);
    NEXT;
}
L_End:
    cyc += static_cast<uint32_t>(op->imm);
    nextPair = branchTo >= 0 ? static_cast<uint32_t>(branchTo) : static_cast<uint32_t>(op->x);
    branchTo = -1;
    if (HL_UNLIKELY(cyc >= budget))
    {
        m_state.pc = nextPair * 8u;
        goto L_Out;
    }
    pair = nextPair;
L_Enter:
{
    int32_t index = image.entry[pair];
    if (HL_UNLIKELY(index < 0))
    {
        fastTranslate(image, pair);
        index = image.entry[pair];
    }
    op = image.ops.data() + index;
    goto *op->label;
}
L_EndProgram:
    cyc += static_cast<uint32_t>(op->imm);
    m_state.pc = static_cast<uint32_t>(op->x) * 8u;
    ended = true;
    goto L_Out;
L_ToInterpreter:
    m_state.pc = static_cast<uint32_t>(op->imm) * 8u;
    toInterpreter = true;
    goto L_Out;

// --- the compiled blocks (recomp/vu1_native): run one after another while the next one is compiled too
L_Native:
{
    static const NativeFn s_blocks[] = {
#include "hl_vu_native_table.inc"
    };
    HlNativeFrame F{vf, vi, cyc, budget, branchTo, 0u, pair, flagRing, flagHead, flagTail, statusLive, false, false,
                    dataMask, pairMask, dataSize, vuData, &gs, memory};
    bool more;
    for (;;)
    {
        more = (this->*s_blocks[op->x])(F);
        if (!more)
            break;
        const int32_t index = image.entry[F.pair];
        if (index < 0 || image.ops[index].label != &&L_Native)
            break;
        op = image.ops.data() + index;
    }
    cyc = F.cyc;
    branchTo = F.branchTo;
    flagHead = F.flagHead;
    flagTail = F.flagTail;
    if (more)
    {
        pair = F.pair;
        goto L_Enter;
    }
    ended = F.ended;
    toInterpreter = F.toInterpreter;
    goto L_Out;
}

L_Out:
    std::memcpy(m_state.vf, vf, sizeof(m_state.vf));
    m_state.vf[0][0] = m_state.vf[0][1] = m_state.vf[0][2] = 0.0f;
    m_state.vf[0][3] = 1.0f;
    std::memcpy(m_state.acc, vf[kVfAcc], sizeof(m_state.acc));
    std::memcpy(m_state.vi, vi, sizeof(m_state.vi));
    m_state.vi[0] = 0;
    HL_COMMIT_FLAGS(~0ull);
    m_cycle = cyc;
    if (ended)
    {
        if (m_fdiv.valid)
        {
            m_state.q = m_fdiv.value;
            m_fdiv.valid = false;
        }
        commitP(~0ull);
        m_cycle = cyc;
        m_state.cycles = m_cycle;
        m_state.ebit = false;
        m_state.haltAfterDelaySlot = false;
    }
    return !toInterpreter;
}

// ---------------------------------------------------------------------------------------------------------------------
// Entry from run()
// ---------------------------------------------------------------------------------------------------------------------
bool VU1Interpreter::fastRun(uint8_t *vuCode, uint32_t codeSize, uint8_t *vuData, uint32_t dataSize, GS &gs, PS2Memory *memory, uint32_t maxCycles)
{
    if (!vuFastEnabled() || m_fastOff || memory == nullptr || (m_state.pc & 7u) != 0u)
        return false;
    if ((m_unit == Unit::VU1 && vuCode != memory->getVU1Code()) || (m_unit == Unit::VU0 && vuCode != memory->getVU0Code()))
        return false;
    if (m_state.ebit || m_state.branchPending || m_state.haltAfterDelaySlot || pipelinesPending())
        return false;

    static const bool s_verifyVu0Only = []
    {
        const char *v = std::getenv("HL_VUVERIFY");
        return v && std::strcmp(v, "vu0") == 0;
    }();
    if (!vuVerifyEnabled() || (s_verifyVu0Only && m_unit == Unit::VU1))
        return fastExecute(vuCode, codeSize, vuData, dataSize, gs, memory, maxCycles);

    // HL_VUVERIFY: the interpreter first, on copies
    static uint64_t s_runs = 0, s_bad = 0, s_badVu1 = 0;
    if (!m_verifyShadow)
    {
        m_verifyShadow = std::make_unique<VU1Interpreter>(m_unit);
        m_verifyShadow->m_fastOff = true;
    }
    VU1Interpreter &shadow = *m_verifyShadow;
    const VU1State before = m_state;
    std::vector<uint8_t> dataBefore(vuData, vuData + dataSize);
    std::vector<uint8_t> shadowData = dataBefore;
    std::vector<uint8_t> shadowKicks, fastKicks;
    shadow.m_state = m_state;
    shadow.m_cycle = m_cycle;
    shadow.resetScheduler();
    shadow.m_kickCapture = &shadowKicks;
    shadow.m_kickDry = true;
    shadow.run(vuCode, codeSize, shadowData.data(), dataSize, gs, memory, maxCycles);

    m_kickCapture = &fastKicks;
    const bool over = fastExecute(vuCode, codeSize, vuData, dataSize, gs, memory, maxCycles);
    m_kickCapture = nullptr;
    ++s_runs;
    if (!over)
        return false; // (left to the interpreter: nothing to compare yet)

    char what[256] = {};
    const VU1State &a = shadow.m_state, &b = m_state;
    // (known, not fully explained: VU0's clip test at 0xC00 with 0xFFFFFFFF words as input lands 1 ulp apart near fmax, and the sign
    // of the guard-band test after it can differ, see docs/plano.md. Data that are floats match to the bit.)
    const auto nearMax = [](float x, float y)
    {
        return std::fabs(x) > 3.0e38f && std::fabs(y) > 3.0e38f && std::signbit(x) == std::signbit(y);
    };
    if (std::memcmp(a.vf, b.vf, sizeof(a.vf)) != 0)
    {
        for (int r = 0; r < 32 && !what[0]; ++r)
            for (int c = 0; c < 4 && !what[0]; ++c)
                if (std::memcmp(&a.vf[r][c], &b.vf[r][c], 4) != 0 && !nearMax(a.vf[r][c], b.vf[r][c]))
                {
                    uint32_t x, y;
                    std::memcpy(&x, &a.vf[r][c], 4);
                    std::memcpy(&y, &b.vf[r][c], 4);
                    std::snprintf(what, sizeof(what), "vf%d.%c interp %08x (%g) fast %08x (%g)", r, "xyzw"[c], x, a.vf[r][c], y, b.vf[r][c]);
                }
    }
    if (!what[0] && std::memcmp(a.vi, b.vi, sizeof(a.vi)) != 0)
    {
        for (int r = 0; r < 16 && !what[0]; ++r)
            if (a.vi[r] != b.vi[r])
                std::snprintf(what, sizeof(what), "vi%d interp %d fast %d", r, a.vi[r], b.vi[r]);
    }
    if (what[0])
    {
    }
    else if (std::memcmp(a.acc, b.acc, sizeof(a.acc)) != 0 &&
             !(nearMax(a.acc[0], b.acc[0]) || nearMax(a.acc[1], b.acc[1]) || nearMax(a.acc[2], b.acc[2]) || nearMax(a.acc[3], b.acc[3])))
        std::snprintf(what, sizeof(what), "acc interp %g %g %g %g fast %g %g %g %g", a.acc[0], a.acc[1], a.acc[2], a.acc[3], b.acc[0], b.acc[1], b.acc[2], b.acc[3]);
    else if (std::memcmp(&a.q, &b.q, 4) != 0)
        std::snprintf(what, sizeof(what), "q interp %g fast %g", a.q, b.q);
    else if (std::memcmp(&a.p, &b.p, 4) != 0)
        std::snprintf(what, sizeof(what), "p interp %g fast %g", a.p, b.p);
    else if (std::memcmp(&a.i, &b.i, 4) != 0)
        std::snprintf(what, sizeof(what), "i interp %g fast %g", a.i, b.i);
    else if (a.pc != b.pc)
        std::snprintf(what, sizeof(what), "pc interp 0x%x fast 0x%x", a.pc, b.pc);
    else if (m_fastImage && m_fastImage->statusLive && (a.status & (m_fastImage->stickyLive ? 0x0C3u : 0x003u)) != (b.status & (m_fastImage->stickyLive ? 0x0C3u : 0x003u)))
        std::snprintf(what, sizeof(what), "status interp %03x fast %03x", a.status, b.status);
    else if (std::memcmp(shadowData.data(), vuData, dataSize) != 0)
    {
        uint32_t at = 0;
        while (shadowData[at] == vuData[at])
            ++at;
        std::snprintf(what, sizeof(what), "data at 0x%x interp %02x fast %02x", at, shadowData[at], vuData[at]);
    }
    else if (shadowKicks != fastKicks)
    {
        size_t at = 0;
        while (at < shadowKicks.size() && at < fastKicks.size() && shadowKicks[at] == fastKicks[at])
            ++at;
        std::snprintf(what, sizeof(what), "kicks %zu/%zu bytes, first difference at %zu", shadowKicks.size(), fastKicks.size(), at);
    }

    if (what[0])
    {
        ++s_bad;
        if (m_unit == Unit::VU1)
            ++s_badVu1;
        if (s_bad == 1u)
            if (FILE *dump = std::fopen("hl_vu_mismatch.bin", "wb"))
            {   // the first one: code, data, the state at the start and the two ends
                std::fwrite(vuCode, 1, codeSize, dump);
                std::fwrite(dataBefore.data(), 1, dataSize, dump);
                std::fwrite(&before, sizeof(before), 1, dump);
                std::fwrite(&a, sizeof(a), 1, dump);
                std::fwrite(&b, sizeof(b), 1, dump);
                std::fclose(dump);
                std::fprintf(stderr, "[vufast] dump: code %u data %u state %zu; vf offset %zu acc %zu vi %zu\n", codeSize, dataSize, sizeof(before),
                             offsetof(VU1State, vf), offsetof(VU1State, acc), offsetof(VU1State, vi));
            }
        if (s_bad <= 60u || (m_unit == Unit::VU1 && s_badVu1 <= 60u))
            std::fprintf(stderr, "[vufast] VU%d MISMATCH run %llu entry pc 0x%x: %s\n", m_unit == Unit::VU1 ? 1 : 0, static_cast<unsigned long long>(s_runs), before.pc, what);
    }
    if (s_runs % 20000u == 0u)
        std::fprintf(stderr, "[vufast] %llu runs verified, %llu mismatches (VU1: %llu)\n", static_cast<unsigned long long>(s_runs), static_cast<unsigned long long>(s_bad), static_cast<unsigned long long>(s_badVu1));
    return true;
}
