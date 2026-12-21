#pragma once
// On with the native renderer (HL_NATIVE_SURVEY=0 turns it off): outside a fight hl_native only observes the GS stream (observe()). This counts, per draw state, the
// vertices the game sends there, so that the first things worth drawing natively (menu, HUD, campaign) are known by
// numbers and not by guessing. It only counts: nothing is drawn or changed. Header only, so tests/test_survey.cpp can run it.
#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <map>
#include <utility>
#include <vector>

namespace hl_survey
{
    // The registers of the draw's context (FRAME_x, TEST_x, TEX0_x) and PRIM, as hl_native.cpp holds them.
    inline uint64_t makeKey(uint64_t frame, uint64_t test, uint64_t tex0, uint32_t prim)
    {
        const uint64_t fbp = frame & 0x1FFu, fbw = (frame >> 16) & 0x3Fu, fpsm = (frame >> 24) & 0x3Fu;
        const uint64_t type = prim & 7u, fge = (prim >> 5) & 1u, tme = (prim >> 4) & 1u, abe = (prim >> 6) & 1u;
        const uint64_t ate = test & 1u, zte = (test >> 16) & 1u, ztst = (test >> 17) & 3u;
        const uint64_t tpsm = tme ? ((tex0 >> 20) & 0x3Fu) : 0u;
        return fbp | (fbw << 9) | (fpsm << 15) | (type << 21) | (tme << 24) | (zte << 25) | (ztst << 26) | (abe << 28) |
               (ate << 29) | (fge << 30) | (tpsm << 31);
    }

    inline int format(char *out, size_t size, uint64_t vsync, uint64_t key, uint64_t vertices, const char *tag = "survey")
    {
        return std::snprintf(out, size, "[%s] v%llu fbp=%llx fbw=%llu fpsm=%llx prim=%llu tme=%llu tpsm=%llx zte=%llu ztst=%llu abe=%llu ate=%llu fge=%llu n=%llu",
                             tag, static_cast<unsigned long long>(vsync), static_cast<unsigned long long>(key & 0x1FFu),
                             static_cast<unsigned long long>((key >> 9) & 0x3Fu), static_cast<unsigned long long>((key >> 15) & 0x3Fu),
                             static_cast<unsigned long long>((key >> 21) & 7u), static_cast<unsigned long long>((key >> 24) & 1u),
                             static_cast<unsigned long long>((key >> 31) & 0x3Fu), static_cast<unsigned long long>((key >> 25) & 1u),
                             static_cast<unsigned long long>((key >> 26) & 3u), static_cast<unsigned long long>((key >> 28) & 1u),
                             static_cast<unsigned long long>((key >> 29) & 1u), static_cast<unsigned long long>((key >> 30) & 1u),
                             static_cast<unsigned long long>(vertices));
    }

    class Survey
    {
    public:
        void add(uint64_t key, uint32_t vertices) { m_count[key] += vertices; }
        void clear() { m_count.clear(); }
        bool empty() const { return m_count.empty(); }
        // The `top` biggest states, biggest first, one line each.
        void report(std::FILE *out, uint64_t vsync, size_t top, const char *tag = "survey") const
        {
            std::vector<std::pair<uint64_t, uint64_t>> rows(m_count.begin(), m_count.end());
            std::sort(rows.begin(), rows.end(), [](const auto &a, const auto &b) { return a.second > b.second; });
            char line[256];
            for (size_t i = 0; i < rows.size() && i < top; ++i)
            {
                format(line, sizeof(line), vsync, rows[i].first, rows[i].second, tag);
                std::fprintf(out, "%s\n", line);
            }
        }

    private:
        std::map<uint64_t, uint64_t> m_count;
    };
} // namespace hl_survey
