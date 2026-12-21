// gfx/gs_draw_state against the GS equation, by numbers: for every A, B, C, D and a grid of colours and alphas, the fixed-function
// blend the mapping returns must give what the GS gives, clamped. Where it says "unsupported" the GS result must indeed be one that no
// src*sf op dst*df can produce (a factor of 1 + C), and that case is listed.
#include "gfx/gs_draw_state.h"

#include <algorithm>
#include <cmath>
#include <cstdio>

using namespace hl::gfx;

static int g_fail = 0;
static void expect(bool ok, const char *what)
{
    if (!ok) { std::fprintf(stderr, "FAIL: %s\n", what); ++g_fail; }
}

static double clamp01(double x) { return std::min(1.0, std::max(0.0, x)); }

static double factor(BlendFactor f, double as, double ad, double fix)
{
    switch (f)
    {
    case BlendFactor::Zero: return 0.0;
    case BlendFactor::One: return 1.0;
    case BlendFactor::SrcAlpha: return as;
    case BlendFactor::OneMinusSrcAlpha: return 1.0 - as;
    case BlendFactor::DstAlpha: return ad;
    case BlendFactor::OneMinusDstAlpha: return 1.0 - ad;
    case BlendFactor::ConstAlpha: return fix;
    case BlendFactor::OneMinusConstAlpha: return 1.0 - fix;
    }
    return 0.0;
}

// what the hardware blend produces
static double hw(const BlendState &s, double cs, double cd, double as, double ad)
{
    const double fix = s.fix / 128.0;
    const double a = cs * factor(s.src, as, ad, fix), b = cd * factor(s.dst, as, ad, fix);
    switch (s.op)
    {
    case BlendOp::Add: return clamp01(a + b);
    case BlendOp::Subtract: return clamp01(a - b);
    case BlendOp::ReverseSubtract: return clamp01(b - a);
    }
    return 0.0;
}

// what the GS computes: (A - B) * C + D, clamped (all in 0..1, alpha 0x80 = 1.0)
static double gs(uint32_t a, uint32_t b, uint32_t c, uint32_t d, double cs, double cd, double as, double ad, double fix)
{
    auto pick = [&](uint32_t sel) { return sel == 0 ? cs : (sel == 1 ? cd : 0.0); };
    const double cc = c == 0 ? as : (c == 1 ? ad : fix);
    return clamp01((pick(a) - pick(b)) * cc + pick(d));
}

int main()
{
    const double vals[] = {0.0, 0.25, 0.5, 0.75, 1.0};
    int supported = 0, unsupported = 0;
    for (uint32_t a = 0; a < 3; ++a)
    for (uint32_t b = 0; b < 3; ++b)
    for (uint32_t c = 0; c < 3; ++c)
    for (uint32_t d = 0; d < 3; ++d)
    for (int fixv : {0, 0x20, 0x80})
    for (bool dstAlpha : {true, false})
    {
        const uint64_t reg = a | (b << 2) | (c << 4) | (d << 6) | (static_cast<uint64_t>(fixv) << 32);
        const BlendState s = mapBlend(reg, true, dstAlpha, true);
        expect(s.enable, "abe set: blending is on");
        if (s.unsupported)
        {
            ++unsupported;
            // it must really be a case with a factor of 1 + C: A - B = +-1 selector pair with D equal to A or B's partner
            const bool plusC = (d == 1 && a == 1 && b != 1) || (d == 0 && a == 0 && b != 0);
            expect(plusC, "unsupported only for the (1 + C) cases");
            continue;
        }
        ++supported;
        for (double cs : vals) for (double cd : vals) for (double as : vals) for (double ad : vals)
        {
            const double ad2 = dstAlpha ? ad : 1.0; // a 24 bit target reads 0x80
            const double want = gs(a, b, c, d, cs, cd, as, ad2, fixv / 128.0);
            const double got = hw(s, cs, cd, as, ad2);
            if (std::fabs(want - got) > 1e-9)
            {
                std::fprintf(stderr, "blend A=%u B=%u C=%u D=%u fix=%x dstAlpha=%d: cs=%.2f cd=%.2f as=%.2f ad=%.2f want %.4f got %.4f\n", a, b, c, d, fixv, dstAlpha, cs, cd, as, ad2, want, got);
                ++g_fail;
                goto next; // one report per combination is enough
            }
        }
    next:;
    }
    std::printf("blend: %d combinations match the GS equation, %d need the shader\n", supported, unsupported);
    expect(unsupported == 72, "exactly the (1 + C) combinations need the shader: 2 B values x 2 D values x 3 C x 3 FIX x 2 targets");

    // the three modes classify() has today
    {
        BlendState alpha = mapBlend(0 | (1 << 2) | (0 << 4) | (1 << 6), true, true, true);
        expect(alpha.op == BlendOp::Add && alpha.src == BlendFactor::SrcAlpha && alpha.dst == BlendFactor::OneMinusSrcAlpha, "Cs*As + Cd*(1-As)");
        BlendState add = mapBlend(0 | (2 << 2) | (0 << 4) | (1 << 6), true, true, true);
        expect(add.op == BlendOp::Add && add.src == BlendFactor::SrcAlpha && add.dst == BlendFactor::One, "Cs*As + Cd");
        BlendState sub = mapBlend(2 | (0 << 2) | (0 << 4) | (1 << 6), true, true, true);
        expect(sub.op == BlendOp::ReverseSubtract && sub.src == BlendFactor::SrcAlpha && sub.dst == BlendFactor::One, "Cd - Cs*As");
        expect(!mapBlend(0, false, true, true).enable, "ABE off: no blend");
        BlendState fixc = mapBlend(0 | (1 << 2) | (2 << 4) | (1 << 6) | (0x40ull << 32), true, true, true);
        expect(fixc.src == BlendFactor::ConstAlpha && fixc.fix == 0x40, "C = FIX uses the constant");
        // colclamp off: a negative result wraps, which the hardware blend cannot do
        expect(mapBlend(0 | (1 << 2) | (0 << 4) | (1 << 6), true, true, false).unsupported, "COLCLAMP=0 wraps: the shader's");
        expect(!mapBlend(0, false, true, false).unsupported, "no blend: COLCLAMP does not matter here");
    }
    {   // depth: ZTST 0 never, 1 always, 2 gequal, 3 greater; ZTE off = always; ZMSK set = no write
        auto t = [](bool zte, uint32_t ztst) { return (static_cast<uint64_t>(zte) << 16) | (static_cast<uint64_t>(ztst) << 17); };
        expect(mapDepth(t(true, 2), 0).test == CompareOp::Gequal && mapDepth(t(true, 2), 0).write, "GEQUAL writes Z");
        expect(mapDepth(t(true, 3), 1ull << 32).test == CompareOp::Greater && !mapDepth(t(true, 3), 1ull << 32).write, "GREATER with ZMSK: no write");
        expect(mapDepth(t(false, 3), 0).test == CompareOp::Always, "ZTE off: test always");
        expect(mapDepth(t(true, 0), 0).test == CompareOp::Never && mapDepth(t(true, 1), 0).test == CompareOp::Always, "NEVER / ALWAYS");
    }
    {   // alpha test
        auto t = [](uint32_t atst, uint32_t aref, uint32_t afail) { return 1ull | (uint64_t(atst) << 1) | (uint64_t(aref) << 4) | (uint64_t(afail) << 12); };
        AlphaTestState s = mapAlphaTest(t(5, 0x40, 0));
        expect(s.enable && s.op == AlphaCompare::Gequal && s.ref == 0x40 && s.fail == AlphaFail::Keep && !s.neverWritesAnything, "GEQUAL 0x40 KEEP");
        expect(mapAlphaTest(t(0, 0, 0)).neverWritesAnything, "NEVER + KEEP writes nothing (the CLUT-load draw)");
        expect(!mapAlphaTest(t(0, 0, 1)).neverWritesAnything && mapAlphaTest(t(0, 0, 1)).fail == AlphaFail::FbOnly, "NEVER + FB_ONLY writes colour");
        expect(!mapAlphaTest(t(1, 0, 0)).enable, "ALWAYS is no test");
        expect(!mapAlphaTest(0).enable, "ATE off");
        expect(mapAlphaTest(t(7, 1, 3)).fail == AlphaFail::RgbOnly && mapAlphaTest(t(7, 1, 2)).fail == AlphaFail::ZbOnly, "AFAIL values");
    }
    {   // colour mask from FBMSK
        auto f = [](uint32_t m) { return static_cast<uint64_t>(m) << 32; };
        ColorMask m = mapColorMask(f(0xFF000000u), true);
        expect(m.r && m.g && m.b && !m.a && !m.unsupported, "FBMSK 0xFF000000: write RGB only");
        m = mapColorMask(f(0x00FFFFFFu), true);
        expect(!m.r && !m.g && !m.b && m.a && !m.unsupported, "FBMSK 0x00FFFFFF: alpha only");
        m = mapColorMask(f(0x0000F000u), true);
        expect(m.unsupported, "a partial byte is not a colour write mask");
        expect(!mapColorMask(0, false).a, "a 24 bit target has no alpha to write");
        DrawRegs r; r.alpha = 0 | (1 << 2) | (0 << 4) | (1 << 6); r.abe = true; r.test = (1ull << 16) | (2ull << 17); r.frame = f(0xFF000000u);
        expect(mapDraw(r).supported(), "a plain alpha-blended draw is supported");
        r.alpha = 1 | (2 << 2) | (0 << 4) | (1 << 6);
        expect(!mapDraw(r).supported(), "Cd*(1+As) is not");
    }
    if (g_fail == 0) std::puts("test_gs_draw_state: OK");
    return g_fail == 0 ? 0 : 1;
}
