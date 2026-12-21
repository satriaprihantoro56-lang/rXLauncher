// Contract for gfx/gs_classify: each row is one GS state and what hl_native.cpp's classify() does with it (read from the source).
#include "gfx/gs_classify.h"

#include <cstdio>

using namespace hl::gfx;

namespace
{
    int g_fail = 0;
    void expect(bool ok, const char *what)
    {
        if (!ok)
        {
            std::fprintf(stderr, "FAIL: %s\n", what);
            ++g_fail;
        }
    }
    constexpr uint64_t frame(uint32_t fbp, uint32_t fbw, uint32_t fpsm, uint32_t fbmsk = 0)
    {
        return fbp | (static_cast<uint64_t>(fbw) << 16) | (static_cast<uint64_t>(fpsm) << 24) | (static_cast<uint64_t>(fbmsk) << 32);
    }
    constexpr uint64_t zbuf(uint32_t zbp, uint32_t zsm, bool zmsk) { return zbp | (static_cast<uint64_t>(zsm) << 24) | (static_cast<uint64_t>(zmsk) << 32); }
    constexpr uint64_t test(bool ate, uint32_t atst, uint32_t afail, bool zte, uint32_t ztst, bool date = false)
    {
        return (ate ? 1u : 0u) | (atst << 1) | (afail << 12) | (static_cast<uint64_t>(date) << 14) | (static_cast<uint64_t>(zte) << 16) | (static_cast<uint64_t>(ztst) << 17);
    }
    // A good scene draw: triangles, scene buffer, Z compare GEQUAL writing the scene Z (24 bit: zsm 1).
    GsState scene()
    {
        GsState g;
        g.prim = 3;
        g.frame = frame(0, 8, 0);
        g.zbuf = zbuf(0xF0, 1, false);
        g.test = test(false, 0, 0, true, 2);
        return g;
    }
} // namespace

int main()
{
    const Layout L;
    {
        const Result r = classify(scene(), L);
        expect(r.verdict == Verdict::Native && r.target == Target::Scene, "scene triangles are native");
    }
    {
        GsState g = scene(); g.prim = 0; // point
        expect(classify(g, L).reason == Reason::PrimType, "point goes to GS (prim type)");
        g.prim = 1; expect(classify(g, L).reason == Reason::PrimType, "line goes to GS");
        g.prim = 6; expect(classify(g, L).verdict == Verdict::Native, "sprite is native");
        g.prim = 3 | (1u << 7); expect(classify(g, L).reason == Reason::AA1, "AA1 goes to GS");
    }
    {
        GsState g = scene(); g.prmodecontSeen = true; g.prmodecont = 0;
        expect(classify(g, L).reason == Reason::PrMode, "PRMODECONT=0 goes to GS");
        g.prmodecontSeen = false;
        expect(classify(g, L).verdict == Verdict::Native, "PRMODECONT never written is fine");
    }
    {
        GsState g = scene(); g.frame = frame(0, 8, 0x02); // 16 bit
        expect(classify(g, L).reason == Reason::FrameBuffer, "non-CT32 frame goes to GS");
        g = scene(); g.frame = frame(0x123, 8, 0);
        expect(classify(g, L).reason == Reason::FrameBuffer, "unknown fbp goes to GS");
        g = scene(); g.frame = frame(0, 4, 0);
        expect(classify(g, L).reason == Reason::FrameBuffer, "scene fbp with wrong fbw goes to GS");
    }
    {
        GsState g = scene(); g.frame = frame(0, 8, 0, 0x00FFFFFF);
        const Result r = classify(g, L);
        expect(r.verdict == Verdict::Drop && r.reason == Reason::DropAlphaOnly, "alpha-only write is dropped");
        g.frame = frame(0, 8, 0, 0xFF000000);
        expect(classify(g, L).verdict == Verdict::Native, "FBMSK 0xFF000000 is native");
        g.frame = frame(0, 8, 0, 0x0000FF00);
        expect(classify(g, L).reason == Reason::FbMsk, "other FBMSK goes to GS");
    }
    {
        GsState g;
        g.prim = 6 | (1u << 4);
        g.frame = frame(L.halfFbp(), 4, 0x31);
        g.tex0 = Layout::kSceneZbp * 32u;
        g.test = test(false, 0, 0, true, 2);
        expect(classify(g, L).reason == Reason::DropZCopy, "Z copy to the half buffer is dropped");
        Layout swapped; swapped.swap = 0x20;
        g.frame = frame(swapped.halfFbp(), 4, 0x31);
        expect(classify(g, swapped).reason == Reason::DropZCopy, "Z copy follows the swapped layout");
        expect(classify(g, L).reason != Reason::DropZCopy, "...and not the unswapped one");
    }
    {
        GsState g = scene(); g.pabe = 1; expect(classify(g, L).reason == Reason::Pabe, "PABE goes to GS");
        g = scene(); g.colclampSeen = true; g.colclamp = 0; expect(classify(g, L).reason == Reason::Pabe, "COLCLAMP=0 goes to GS");
        g = scene(); g.test = test(false, 0, 0, true, 2, true); expect(classify(g, L).reason == Reason::Date, "DATE goes to GS");
        g = scene(); g.zbuf = zbuf(0xF0, 0, false); expect(classify(g, L).reason == Reason::ZFormat, "scene Z not 24 bit goes to GS");
        g = scene(); g.test = test(false, 0, 0, false, 2); expect(classify(g, L).reason == Reason::ZTest, "Z test off goes to GS");
        g = scene(); g.zbuf = zbuf(0x100, 1, false); expect(classify(g, L).reason == Reason::ZBuffer, "foreign Z buffer written goes to GS");
        g = scene(); g.zbuf = zbuf(0x100, 1, true); g.test = test(false, 0, 0, true, 1);
        expect(classify(g, L).verdict == Verdict::Native, "foreign Z, masked, ALWAYS is native");
    }
    {   // the HUD target: the display buffer needs no Z test
        GsState g;
        g.prim = 6 | (1u << 4);
        g.frame = frame(Layout::kDisplayFbp, 8, 0);
        g.zbuf = zbuf(0x100, 1, true);
        g.test = test(false, 0, 0, false, 0);
        const Result r = classify(g, L);
        expect(r.verdict == Verdict::Native && r.target == Target::Display, "display buffer sprite is native without Z test");
    }
    {
        GsState g = scene(); g.test = test(true, 0, 0, true, 2);
        const Result r = classify(g, L);
        expect(r.verdict == Verdict::Drop && r.reason == Reason::DropAlphaTestNever, "alpha test NEVER with no fail write is dropped");
    }
    {   // shadows: post buffer without texture, tested against the half buffer's Z
        GsState g;
        g.prim = 3;
        g.frame = frame(L.postFbp(), 4, 0);
        g.zbuf = zbuf(L.halfFbp(), 1, true);
        g.test = test(false, 0, 0, true, 3);
        const Result r = classify(g, L);
        expect(r.verdict == Verdict::Native && r.target == Target::Shadow, "shadow volume test GREATER against half Z is native");
    }
    {
        FallbackStats s;
        for (int i = 0; i < 5; ++i) s.add(Result{Verdict::ToGs, Reason::FrameBuffer, Target::None});
        for (int i = 0; i < 2; ++i) s.add(Result{Verdict::ToGs, Reason::Date, Target::None});
        s.add(Result{});
        const std::string rep = s.report();
        expect(s.total() == 8 && s.count(Reason::FrameBuffer) == 5, "stats count");
        expect(rep.find("frame buffer") < rep.find("DATE"), "report sorts biggest first");
        s.clear();
        expect(s.total() == 0, "stats clear");
    }
    if (g_fail == 0)
        std::puts("test_gs_classify: OK");
    return g_fail == 0 ? 0 : 1;
}
