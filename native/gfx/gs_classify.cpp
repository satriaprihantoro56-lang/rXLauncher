#include "gfx/gs_classify.h"

#include <algorithm>
#include <cstdio>
#include <utility>
#include <vector>

namespace hl::gfx
{
    namespace
    {
        constexpr uint32_t kPsmCt32 = 0x00;
        Result toGs(Reason r) { return Result{Verdict::ToGs, r, Target::None}; }
        Result drop(Reason r) { return Result{Verdict::Drop, r, Target::None}; }
    } // namespace

    Result classify(const GsState &gs, const Layout &L)
    {
        const uint32_t prim = gs.prim;
        const uint32_t type = prim & 7u;
        const bool tme = (prim >> 4) & 1u;

        if (type != 3u && type != 4u && type != 5u && type != 6u)
            return toGs(Reason::PrimType);
        if ((prim >> 7) & 1u)
            return toGs(Reason::AA1);
        if (gs.prmodecontSeen && !(gs.prmodecont & 1u))
            return toGs(Reason::PrMode);

        const uint32_t fbp = gs.frame & 0x1FFu, fbw = (gs.frame >> 16) & 63u, fpsm = (gs.frame >> 24) & 63u;
        const uint32_t fbmsk = static_cast<uint32_t>(gs.frame >> 32);

        // the copy of the scene's Z for the shadows
        if (fbp == L.halfFbp() && fbw == 4u && fpsm == 0x31u && tme && (gs.tex0 & 0x3FFFu) == Layout::kSceneZbp * 32u)
            return drop(Reason::DropZCopy);
        if (fbmsk == 0x00FFFFFFu)
            return drop(Reason::DropAlphaOnly);

        if (fpsm != kPsmCt32)
            return toGs(Reason::FrameBuffer);

        Target target;
        if (fbp == Layout::kSceneFbp && fbw == Layout::kSceneFbw)
            target = Target::Scene;
        else if (fbp == L.postFbp() && fbw == 4u)
            target = tme ? Target::Bloom : Target::Shadow;
        else if (fbp == L.halfFbp() && fbw == 2u)
            target = Target::Half;
        else if (fbp == L.quarterFbp() && fbw == 1u)
            target = Target::Quarter;
        else if (fbp == Layout::kDisplayFbp && fbw == Layout::kSceneFbw)
            target = Target::Display;
        else
            return toGs(Reason::FrameBuffer);

        if (fbmsk != 0u && fbmsk != 0xFF000000u)
            return toGs(Reason::FbMsk);
        if ((gs.pabe & 1u) || (gs.fba & 1u) || (gs.dthe & 1u) || (gs.colclampSeen && !(gs.colclamp & 1u)))
            return toGs(Reason::Pabe);

        const uint64_t test = gs.test;
        const bool ate = test & 1u;
        const uint32_t atst = (test >> 1) & 7u, afail = (test >> 12) & 3u;
        const bool zte = (test >> 16) & 1u;
        const uint32_t ztst = (test >> 17) & 3u;
        const bool zmsk = (gs.zbuf >> 32) & 1u;
        if ((test >> 14) & 1u)
            return toGs(Reason::Date);
        const bool sceneZ = (gs.zbuf & 0x1FFu) == Layout::kSceneZbp;
        if (((gs.zbuf >> 24) & 15u) != 1u && sceneZ)
            return toGs(Reason::ZFormat);
        if ((!zte || ztst == 0u) && target != Target::Display)
            return toGs(Reason::ZTest);

        if (target == Target::Scene)
        {
            if (!sceneZ && (!zmsk || ztst != 1u))
                return toGs(Reason::ZBuffer);
        }
        else if (target != Target::Display)
        {
            const bool shadowTest = target == Target::Shadow && ztst == 3u && (gs.zbuf & 0x1FFu) == L.halfFbp();
            if (!zmsk || (ztst != 1u && !shadowTest))
                return toGs(Reason::ZBuffer);
        }

        if (ate && atst == 0u && afail == 0u)
            return Result{Verdict::Drop, Reason::DropAlphaTestNever, target};
        return Result{Verdict::Native, Reason::None, target};
    }

    const char *reasonName(Reason r)
    {
        switch (r)
        {
        case Reason::None: return "none";
        case Reason::PrimType: return "prim type";
        case Reason::AA1: return "AA1";
        case Reason::PrMode: return "PRMODE";
        case Reason::FrameBuffer: return "frame buffer";
        case Reason::FbMsk: return "FBMSK";
        case Reason::Pabe: return "PABE/FBA/DTHE/COLCLAMP";
        case Reason::Date: return "DATE";
        case Reason::ZFormat: return "Z format";
        case Reason::ZTest: return "Z test";
        case Reason::ZBuffer: return "Z buffer";
        case Reason::DropZCopy: return "drop: Z copy";
        case Reason::DropAlphaOnly: return "drop: alpha only";
        case Reason::DropAlphaTestNever: return "drop: alpha test never";
        default: return "?";
        }
    }

    void FallbackStats::add(const Result &r)
    {
        ++m_total;
        ++m_count[static_cast<size_t>(r.reason)];
    }

    void FallbackStats::clear()
    {
        std::fill(std::begin(m_count), std::end(m_count), 0ull);
        m_total = 0;
    }

    std::string FallbackStats::report() const
    {
        std::vector<std::pair<uint64_t, Reason>> rows;
        for (size_t i = 1; i < static_cast<size_t>(Reason::Count); ++i)
            if (m_count[i])
                rows.emplace_back(m_count[i], static_cast<Reason>(i));
        std::sort(rows.begin(), rows.end(), [](const auto &a, const auto &b) { return a.first > b.first; });
        std::string out;
        char line[96];
        for (const auto &row : rows)
        {
            std::snprintf(line, sizeof(line), "%-26s %llu\n", reasonName(row.second), static_cast<unsigned long long>(row.first));
            out += line;
        }
        std::snprintf(line, sizeof(line), "%-26s %llu\n", "total draws", static_cast<unsigned long long>(m_total));
        out += line;
        return out;
    }
} // namespace hl::gfx
