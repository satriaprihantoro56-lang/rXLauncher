#pragma once
// Tahap 3: the decision "does the native renderer draw this GS draw, or does it go to ARMSX2's GS" as a pure function,
// so it can be tested off the phone and so the fallbacks can be counted and removed one by one.
//
// This is a port of the first half of classify() in recomp/android/gsx/hl_native.cpp (prim type, AA1, PRMODE, the Z copy,
// alpha-only, frame buffer target, FBMSK, PABE/FBA/DTHE/COLCLAMP, DATE, the Z checks and the alpha test that writes
// nothing). What classify() does after that (the blend, texture and fog state of the DrawKey) is NOT mirrored yet: a
// kNative here means "not sent to the GS for any reason above", not "the whole draw is supported".
// Keep it equal to hl_native.cpp: the table in tests/test_gs_classify.cpp is the contract.
#include <cstdint>
#include <string>

namespace hl::gfx
{
    enum class Verdict : uint8_t { Native, Drop, ToGs };

    enum class Reason : uint8_t
    {
        None,
        PrimType,
        AA1,
        PrMode,
        FrameBuffer,
        FbMsk,
        Pabe,
        Date,
        ZFormat,
        ZTest,
        ZBuffer,
        // Not in hl_native.cpp as a reason: why a Drop was chosen.
        DropZCopy,
        DropAlphaOnly,
        DropAlphaTestNever,
        Count
    };

    enum class Target : uint8_t { None, Scene, Shadow, Bloom, Half, Quarter, Display };

    // The GS registers classify() reads, as the game left them (same packing as hl_native.cpp's s_regs).
    struct GsState
    {
        uint32_t prim = 0;
        uint64_t frame = 0, zbuf = 0, test = 0, tex0 = 0;
        bool prmodecontSeen = false;
        uint64_t prmodecont = 1;
        uint64_t pabe = 0, fba = 0, dthe = 0;
        bool colclampSeen = false;
        uint64_t colclamp = 1;
    };

    // Where the game keeps its buffers. swap is hl_native.cpp's s_swap (0 or 0x20).
    struct Layout
    {
        uint32_t swap = 0;
        static constexpr uint32_t kSceneFbp = 0, kSceneFbw = 8, kSceneZbp = 0xF0, kPostFbp = 0x1C0, kHalfFbp = 0x1E0,
                                  kQuarterFbp = 0x1E8, kDisplayFbp = 0x70;
        uint32_t postFbp() const { return kPostFbp ^ swap; }
        uint32_t halfFbp() const { return kHalfFbp ^ swap; }
        uint32_t quarterFbp() const { return kQuarterFbp ^ swap; }
    };

    struct Result
    {
        Verdict verdict = Verdict::Native;
        Reason reason = Reason::None;
        Target target = Target::None;
    };

    Result classify(const GsState &gs, const Layout &layout);
    const char *reasonName(Reason r);

    // Counts why draws went to the GS: feed it every classify() result, print report() every N vsyncs, fix the biggest first.
    class FallbackStats
    {
    public:
        void add(const Result &r);
        uint64_t count(Reason r) const { return m_count[static_cast<size_t>(r)]; }
        uint64_t total() const { return m_total; }
        std::string report() const; // one line per reason, biggest first
        void clear();

    private:
        uint64_t m_count[static_cast<size_t>(Reason::Count)] = {};
        uint64_t m_total = 0;
    };
} // namespace hl::gfx
