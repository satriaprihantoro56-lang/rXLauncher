#pragma once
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
        DropZCopy,
        DropAlphaOnly,
        DropAlphaTestNever,
        Count
    };

    enum class Target : uint8_t { None, Scene, Shadow, Bloom, Half, Quarter, Display };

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

    class FallbackStats
    {
    public:
        void add(const Result &r);
        uint64_t count(Reason r) const { return m_count[static_cast<size_t>(r)]; }
        uint64_t total() const { return m_total; }
        std::string report() const;
        void clear();

    private:
        uint64_t m_count[static_cast<size_t>(Reason::Count)] = {};
        uint64_t m_total = 0;
    };
}
