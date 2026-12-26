#pragma once
// Delta-time pictures: the game keeps its own 50 Hz / 25 fps, the renderer draws extra pictures between.
// v1.31: motion is found per VERTEX and every vertex that shares a position in the current picture moves by the
// same amount, so interpolation cannot open cracks (the black wedges and black silhouettes of v1.28-v1.30).
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <vector>

namespace hlgs
{
    // Time the GS thread spent waiting for the game (ring empty). Tells a slow renderer from a slow game.
    inline std::atomic<uint64_t> g_gsIdleUs{0};

    class MotionField
    {
    public:
        static constexpr float kRadius = 32.0f; // 512x448 pixels per game picture; further is a cut

        // false: too little in common (a cut, a menu change): show the current picture as it is.
        template <class V, class D>
        bool build(const std::vector<V> &prevV, const std::vector<D> &prevD,
                   const std::vector<V> &curV, const std::vector<D> &curD)
        {
            m_ready = false;
            const std::size_t np = prevV.size(), nc = curV.size();
            if (np == 0 || nc == 0 || prevD.empty() || curD.empty())
                return false;
            for (const D &d : prevD)
                if (std::size_t(d.firstVertex) + d.vertexCount > np)
                    return false;

            // current vertices grouped by exact position: a group moves as one, so shared corners stay shared
            reset(m_posHead, m_posMask, nc);
            m_groups.clear();
            m_groups.reserve(nc);
            m_groupOf.assign(nc, -1);
            for (const D &d : curD)
            {
                if (std::size_t(d.firstVertex) + d.vertexCount > nc)
                    return false;
                for (uint32_t k = 0; k < d.vertexCount; ++k)
                {
                    const uint32_t v = d.firstVertex + k;
                    const V &c = curV[v];
                    const uint32_t bx = bits(c.x), by = bits(c.y), bz = bits(c.z), fbp = d.fbp;
                    const uint32_t h = hash((uint64_t(fbp) << 32) | bz, int32_t(bx), int32_t(by), 0, 0) & m_posMask;
                    int32_t g = m_posHead[h];
                    while (g >= 0 && !(m_groups[g].bx == bx && m_groups[g].by == by && m_groups[g].bz == bz && m_groups[g].fbp == fbp))
                        g = m_groups[g].next;
                    if (g < 0)
                    {
                        g = static_cast<int32_t>(m_groups.size());
                        m_groups.push_back({bx, by, bz, fbp, m_posHead[h]});
                        m_posHead[h] = g;
                    }
                    m_groupOf[v] = g;
                }
            }

            // 1) Cheap and exact for most of the scene: the same draw again (size, surface, texture coordinates).
            std::size_t matched = 0, next = 0;
            m_used.assign(prevD.size(), 0);
            m_open.clear();
            for (std::size_t i = 0; i < curD.size(); ++i)
            {
                const D &d = curD[i];
                if (d.vertexCount == 0)
                    continue;
                const uint64_t surf = surface(d);
                const std::size_t end = std::min(next + 48, prevD.size());
                std::size_t j = next;
                for (; j < end; ++j)
                {
                    const D &a = prevD[j];
                    if (a.vertexCount != d.vertexCount || surface(a) != surf)
                        continue;
                    bool same = true;
                    for (const uint32_t k : {0u, d.vertexCount / 2, d.vertexCount - 1})
                        same = same && partner(prevV[a.firstVertex + k], curV[d.firstVertex + k]);
                    if (same)
                        break;
                }
                if (j == end)
                {
                    m_open.push_back(static_cast<uint32_t>(i));
                    continue;
                }
                const D &a = prevD[j];
                m_used[j] = 1;
                next = j + 1;
                for (uint32_t k = 0; k < d.vertexCount; ++k)
                {
                    Group &g = m_groups[m_groupOf[d.firstVertex + k]];
                    if (!g.direct && partner(prevV[a.firstVertex + k], curV[d.firstVertex + k]))
                        take(g, prevV[a.firstVertex + k], curV[d.firstVertex + k], matched);
                }
            }

            // 2) The rest (clipped or culled differently): search vertex by vertex, only if anything is left.
            if (!m_open.empty())
                search(prevV, prevD, curV, curD, matched);
            if (matched * 100 < m_groups.size() * 35)
                return false;

            // vertices with no partner (new at a clip edge) follow the rest of their triangle
            for (const D &d : curD)
                for (uint32_t k = 0; k + 2 < d.vertexCount; k += 3)
                {
                    float sx = 0, sy = 0, sz = 0;
                    int n = 0;
                    for (uint32_t j = 0; j < 3; ++j)
                    {
                        const Group &g = m_groups[m_groupOf[d.firstVertex + k + j]];
                        if (g.direct)
                            sx += g.dx, sy += g.dy, sz += g.dz, ++n;
                    }
                    if (n == 0 || n == 3)
                        continue;
                    for (uint32_t j = 0; j < 3; ++j)
                    {
                        Group &g = m_groups[m_groupOf[d.firstVertex + k + j]];
                        if (!g.direct)
                            g.ax += sx / n, g.ay += sy / n, g.az += sz / n, ++g.mates;
                    }
                }
            for (Group &g : m_groups)
                if (!g.direct && g.mates > 0)
                    g.dx = g.ax / g.mates, g.dy = g.ay / g.mates, g.dz = g.az / g.mates;
            m_ready = true;
            return true;
        }

        void clear() { m_ready = false; }
        bool ready() const { return m_ready; }

        // out = cur, moved back towards the previous picture: alpha 0 = previous, 1 = current.
        template <class V>
        void apply(const std::vector<V> &curV, float alpha, std::vector<V> &out) const
        {
            out = curV;
            if (!m_ready || alpha >= 1.0f || curV.size() != m_groupOf.size())
                return;
            const float back = 1.0f - alpha;
            for (std::size_t v = 0; v < out.size(); ++v)
            {
                if (m_groupOf[v] < 0)
                    continue;
                const Group &g = m_groups[m_groupOf[v]];
                out[v].x -= g.dx * back;
                out[v].y -= g.dy * back;
                out[v].z -= g.dz * back;
            }
        }

    private:
        struct Id
        {
            uint64_t surf;
            int32_t u, v;
            uint32_t draw;
        };
        struct Group
        {
            uint32_t bx, by, bz, fbp;
            int32_t next;
            float dx = 0, dy = 0, dz = 0;
            float ax = 0, ay = 0, az = 0;
            int mates = 0;
            bool direct = false;
        };
        std::vector<int32_t> m_prevHead, m_prevNext, m_posHead, m_groupOf;
        std::vector<uint8_t> m_used;
        std::vector<uint32_t> m_open;
        std::vector<Id> m_prevId;
        std::vector<Group> m_groups;
        uint32_t m_mask = 0, m_posMask = 0;
        bool m_ready = false;

        template <class V>
        static bool partner(const V &a, const V &c)
        {
            return std::fabs(c.x - a.x) <= kRadius && std::fabs(c.y - a.y) <= kRadius &&
                   std::fabs(c.q - a.q) <= 0.25f * std::max(std::fabs(c.q), std::fabs(a.q)) &&
                   std::abs(coord(c.s, c.q) - coord(a.s, a.q)) <= 2 && std::abs(coord(c.t, c.q) - coord(a.t, a.q)) <= 2;
        }
        template <class G, class V>
        static void take(G &g, const V &a, const V &c, std::size_t &matched)
        {
            g.dx = c.x - a.x;
            g.dy = c.y - a.y;
            g.dz = c.z - a.z;
            g.direct = true;
            ++matched;
        }

        template <class V, class D>
        void search(const std::vector<V> &prevV, const std::vector<D> &prevD, const std::vector<V> &curV,
                    const std::vector<D> &curD, std::size_t &matched)
        {
            // previous vertices not used yet, by (surface, texture coordinate, screen cell)
            std::size_t left = 0;
            for (std::size_t i = 0; i < prevD.size(); ++i)
                left += m_used[i] ? 0 : prevD[i].vertexCount;
            if (left == 0)
                return;
            reset(m_prevHead, m_mask, left);
            m_prevNext.resize(prevV.size());
            m_prevId.resize(prevV.size());
            for (std::size_t i = 0; i < prevD.size(); ++i)
            {
                if (m_used[i])
                    continue;
                const D &d = prevD[i];
                const uint64_t surf = surface(d);
                for (uint32_t k = 0; k < d.vertexCount; ++k)
                {
                    const uint32_t v = d.firstVertex + k;
                    const V &p = prevV[v];
                    const Id id{surf, coord(p.s, p.q), coord(p.t, p.q), static_cast<uint32_t>(i)};
                    m_prevId[v] = id;
                    const uint32_t h = hash(id.surf, id.u, id.v, cell(p.x), cell(p.y)) & m_mask;
                    // triangles repeat their corners: keep each one once, so the chains stay short
                    int32_t e = m_prevHead[h];
                    while (e >= 0 && !(prevV[e].x == p.x && prevV[e].y == p.y && m_prevId[e].u == id.u &&
                                       m_prevId[e].v == id.v && m_prevId[e].surf == id.surf))
                        e = m_prevNext[e];
                    if (e >= 0)
                        continue;
                    m_prevNext[v] = m_prevHead[h];
                    m_prevHead[h] = static_cast<int32_t>(v);
                }
            }
            for (const uint32_t i : m_open)
            {
                const D &d = curD[i];
                const uint64_t surf = surface(d);
                for (uint32_t k = 0; k < d.vertexCount; ++k)
                {
                    const uint32_t v = d.firstVertex + k;
                    Group &g = m_groups[m_groupOf[v]];
                    if (g.direct)
                        continue;
                    const V &c = curV[v];
                    const int32_t u = coord(c.s, c.q), w = coord(c.t, c.q);
                    // the 2x2 cells that the search radius can reach
                    const int32_t cx = cell(c.x - kRadius), cy = cell(c.y - kRadius);
                    float best = 1.0e30f;
                    int32_t found = -1;
                    for (int dy = 0; dy <= 1; ++dy)
                        for (int dx = 0; dx <= 1; ++dx)
                            for (int32_t p = m_prevHead[hash(surf, u, w, cx + dx, cy + dy) & m_mask]; p >= 0; p = m_prevNext[p])
                            {
                                const Id &id = m_prevId[p];
                                const V &a = prevV[p];
                                if (id.surf != surf || id.u != u || id.v != w || !partner(a, c))
                                    continue;
                                const float mx = c.x - a.x, my = c.y - a.y;
                                // draw order is stable from frame to frame: it separates look-alikes (clones, tiles)
                                const float order = std::min(16.0f, 0.25f * std::fabs(float(id.draw) - float(i)));
                                const float score = mx * mx + my * my + order * order;
                                if (score < best)
                                {
                                    best = score;
                                    found = p;
                                }
                            }
                    if (found >= 0)
                        take(g, prevV[found], c, matched);
                }
            }
        }

        static void reset(std::vector<int32_t> &head, uint32_t &mask, std::size_t n)
        {
            std::size_t size = 1024;
            while (size < n * 2)
                size *= 2;
            head.assign(size, -1);
            mask = static_cast<uint32_t>(size - 1);
        }
        static uint32_t bits(float f)
        {
            uint32_t u;
            std::memcpy(&u, &f, 4);
            return u;
        }
        static int32_t cell(float p) { return static_cast<int32_t>(std::floor(std::clamp(p, -8192.0f, 8192.0f) / (2.0f * kRadius))); }
        static int32_t coord(float s, float q)
        {
            const float c = std::fabs(q) > 1.0e-20f ? s / q : s;
            return std::isfinite(c) ? static_cast<int32_t>(std::lround(std::clamp(c, -1.0e5f, 1.0e5f) * 2048.0f)) : 0;
        }
        template <class D>
        static uint64_t surface(const D &d)
        {
            return (d.texKey * 0x9E3779B97F4A7C15ull) ^ (uint64_t(d.tbp) << 16) ^ uint64_t(d.fbp);
        }
        static uint32_t hash(uint64_t a, int32_t b, int32_t c, int32_t d, int32_t e)
        {
            uint64_t h = a;
            for (const int32_t x : {b, c, d, e})
                h = (h ^ static_cast<uint32_t>(x)) * 0x100000001B3ull;
            h ^= h >> 33;
            h *= 0xFF51AFD7ED558CCDull; // screen positions have mostly-zero low bits: mix the high ones down
            h ^= h >> 33;
            return static_cast<uint32_t>(h);
        }
    };

    // How many pictures to draw for one game picture. 1 = the game's own picture only. Extra (interpolated)
    // pictures are added only out of time the GS thread really had to spare, so they never slow the game.
    // Game pictures are never dropped to make room (v1.31 did that and halved the frame rate in fights).
    struct PictureGovernor
    {
        int pictures = 1;
        double idleUs = 0; // spare time per game picture, smoothed
        int calm = 0;

        // once per game picture. want: pictures that would reach Limit FPS; idle: GS thread idle time in the
        // last game picture; costUs: what one extra picture costs to draw.
        int update(int want, int64_t idle, int64_t costUs)
        {
            idleUs = idleUs * 0.75 + double(idle) * 0.25;
            const double cost = double(std::max<int64_t>(costUs, 1000));
            // what would be free if no extra picture was drawn now
            const double spare = idleUs + double(pictures - 1) * cost;
            const int fits = 1 + static_cast<int>(spare * 0.7 / cost);
            const int next = std::clamp(std::min(want, fits), 1, 8);
            if (next < pictures)
                pictures = next, calm = 0; // heavy: give the time back at once
            else if (next > pictures && ++calm >= 8)
                ++pictures, calm = 0; // lighter: add one at a time
            else if (next == pictures)
                calm = 0;
            return pictures;
        }
    };

    // Time line in wall-clock microseconds: one tick per emulated vsync, pictures at their own interval.
    struct PictureClock
    {
        int64_t now = 0;
        int64_t next = 0;
        int64_t frameStart = 0;
        int64_t frameLength = 40000;

        void newGamePicture(int64_t stepUs)
        {
            frameLength = std::clamp(now - frameStart, stepUs, stepUs * 4);
            frameStart = now;
        }

        // Calls draw(alpha) for every picture due in this vsync (stepUs: how long a vsync really takes now).
        template <class Draw>
        void tick(int64_t stepUs, int64_t pictureUs, Draw &&draw)
        {
            const int64_t end = now + stepUs;
            if (next < now - pictureUs)
                next = now;
            while (next < end)
            {
                const float alpha = std::clamp(static_cast<float>(next - frameStart) / static_cast<float>(frameLength), 0.0f, 1.0f);
                draw(alpha);
                next += pictureUs;
            }
            now = end;
        }
    };
}
