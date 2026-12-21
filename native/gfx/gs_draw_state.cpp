#include "gfx/gs_draw_state.h"

namespace hl::gfx
{
    namespace
    {
        constexpr uint32_t kCs = 0, kCd = 1, kZero = 2; // A, B, D selectors

        struct Entry { BlendOp op; BlendFactor src, dst; bool ok; };

        // The GS computes (A - B) * C + D, then clamps. For each A, B, D the fixed-function blend that equals it; `c` / `nc` stand for
        // C and 1 - C as blend factors. ok=false: not expressible as src*sf op dst*df (a factor of 1 + C), the shader must do it.
        Entry lookup(uint32_t a, uint32_t b, uint32_t d, BlendFactor c, BlendFactor nc)
        {
            using BF = BlendFactor;
            using BO = BlendOp;
            const Entry none{BO::Add, BF::One, BF::Zero, false};
            if (a > 2 || b > 2 || d > 2)
                return none;
            if (a == b) // (A - B) = 0: the result is D
                return d == kCs ? Entry{BO::Add, BF::One, BF::Zero, true}
                      : d == kCd ? Entry{BO::Add, BF::Zero, BF::One, true}
                                 : Entry{BO::Add, BF::Zero, BF::Zero, true};
            if (d == kCd)
            {
                if (a == kCs && b == kCd) return {BO::Add, c, nc, true};
                if (a == kCs && b == kZero) return {BO::Add, c, BF::One, true};
                if (a == kZero && b == kCs) return {BO::ReverseSubtract, c, BF::One, true};
                if (a == kZero && b == kCd) return {BO::Add, BF::Zero, nc, true};
                return none; // Cd * (1 + C) - Cs * C and Cd * (1 + C)
            }
            if (d == kCs)
            {
                if (a == kCd && b == kCs) return {BO::Add, nc, c, true};
                if (a == kCd && b == kZero) return {BO::Add, BF::One, c, true};
                if (a == kZero && b == kCd) return {BO::Subtract, BF::One, c, true};
                if (a == kZero && b == kCs) return {BO::Add, nc, BF::Zero, true};
                return none; // Cs * (1 + C) - Cd * C and Cs * (1 + C)
            }
            // D = 0
            if (a == kCs && b == kCd) return {BO::Subtract, c, c, true};
            if (a == kCs && b == kZero) return {BO::Add, c, BF::Zero, true};
            if (a == kCd && b == kCs) return {BO::ReverseSubtract, c, c, true};
            if (a == kCd && b == kZero) return {BO::Add, BF::Zero, c, true};
            // 0 - Cs*C, 0 - Cd*C: negative, clamped to 0
            return {BO::Add, BF::Zero, BF::Zero, true};
        }
    } // namespace

    BlendState mapBlend(uint64_t alphaReg, bool abe, bool dstHasAlpha, bool colclamp)
    {
        BlendState s;
        if (!abe)
            return s; // writes Cs
        const uint32_t a = alphaReg & 3u, b = (alphaReg >> 2) & 3u, c = (alphaReg >> 4) & 3u, d = (alphaReg >> 6) & 3u;
        s.fix = static_cast<uint8_t>((alphaReg >> 32) & 0xFFu);
        BlendFactor cf, ncf;
        if (c == 0)
        {
            cf = BlendFactor::SrcAlpha;
            ncf = BlendFactor::OneMinusSrcAlpha;
        }
        else if (c == 1)
        {
            if (dstHasAlpha)
            {
                cf = BlendFactor::DstAlpha;
                ncf = BlendFactor::OneMinusDstAlpha;
            }
            else
            {   // a 24 bit target reads Ad as 0x80: 1.0
                cf = BlendFactor::One;
                ncf = BlendFactor::Zero;
            }
        }
        else if (c == 2)
        {
            cf = BlendFactor::ConstAlpha;
            ncf = BlendFactor::OneMinusConstAlpha;
        }
        else
        {
            s.enable = true;
            s.unsupported = true;
            return s;
        }
        const Entry e = lookup(a, b, d, cf, ncf);
        s.enable = true;
        s.unsupported = !e.ok;
        s.op = e.op;
        s.src = e.src;
        s.dst = e.dst;
        // COLCLAMP=0: the GS wraps a result outside 0..255 instead of clamping it; a hardware blend always clamps. (classify() sends these to the GS too.)
        if (!colclamp)
            s.unsupported = true;
        return s;
    }

    DepthState mapDepth(uint64_t testReg, uint64_t zbufReg)
    {
        DepthState s;
        const bool zte = (testReg >> 16) & 1u;
        const uint32_t ztst = (testReg >> 17) & 3u;
        const bool zmsk = (zbufReg >> 32) & 1u;
        s.test = zte ? static_cast<CompareOp>(ztst) : CompareOp::Always;
        s.write = !zmsk;
        return s;
    }

    AlphaTestState mapAlphaTest(uint64_t testReg)
    {
        AlphaTestState s;
        s.enable = testReg & 1u;
        s.op = static_cast<AlphaCompare>((testReg >> 1) & 7u);
        s.ref = static_cast<uint8_t>((testReg >> 4) & 0xFFu);
        s.fail = static_cast<AlphaFail>((testReg >> 12) & 3u);
        if (s.enable && s.op == AlphaCompare::Never && s.fail == AlphaFail::Keep)
            s.neverWritesAnything = true;
        if (s.enable && s.op == AlphaCompare::Always)
            s.enable = false;
        return s;
    }

    ColorMask mapColorMask(uint64_t frameReg, bool dstHasAlpha)
    {
        ColorMask m;
        const uint32_t fbmsk = static_cast<uint32_t>(frameReg >> 32);
        auto chan = [&](uint32_t shift, bool &out) {
            const uint32_t v = (fbmsk >> shift) & 0xFFu;
            if (v == 0xFFu)
                out = false;
            else if (v != 0u)
                m.unsupported = true;
        };
        chan(0, m.r);
        chan(8, m.g);
        chan(16, m.b);
        chan(24, m.a);
        if (!dstHasAlpha)
            m.a = false;
        return m;
    }

    DrawState mapDraw(const DrawRegs &r)
    {
        DrawState s;
        s.blend = mapBlend(r.alpha, r.abe, r.dstHasAlpha, r.colclamp);
        s.depth = mapDepth(r.test, r.zbuf);
        s.alphaTest = mapAlphaTest(r.test);
        s.mask = mapColorMask(r.frame, r.dstHasAlpha);
        return s;
    }
} // namespace hl::gfx
