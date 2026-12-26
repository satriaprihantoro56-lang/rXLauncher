#pragma once
// Delta-time pictures (after Hidden Leaf's hl_native): the game keeps its own 50 Hz / 25 fps, the renderer draws
// 60 (or 90, 120) pictures a second, each placed by how much time has passed between the last two game pictures.
#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace hlgs
{
    struct InterpPair
    {
        uint32_t prevFirst, curFirst, count;
    };

    // Draws of the same kind and size, in the same order, are the same things.
    // false: too little in common (a cut, a menu change): do not move anything.
    template <class V, class D>
    bool matchPictures(const std::vector<V> &prevV, const std::vector<D> &prevD, const std::vector<V> &curV,
                       const std::vector<D> &curD, std::vector<InterpPair> &pairs)
    {
        constexpr std::size_t kWindow = 48;
        constexpr float kMaxMove = 48.0f; // in 512x448 pixels; further is another object or a cut
        pairs.clear();
        if (prevD.empty() || curD.empty())
            return false;
        std::size_t next = 0, matched = 0;
        for (const D &b : curD)
        {
            const std::size_t end = std::min(next + kWindow, prevD.size());
            for (std::size_t i = next; i < end; ++i)
            {
                const D &a = prevD[i];
                if (a.vertexCount != b.vertexCount || a.fbp != b.fbp || a.tbp != b.tbp || !(a.key == b.key))
                    continue;
                bool near = true;
                for (std::size_t v = 0; v < b.vertexCount && near; ++v)
                    near = std::fabs(curV[b.firstVertex + v].x - prevV[a.firstVertex + v].x) <= kMaxMove &&
                           std::fabs(curV[b.firstVertex + v].y - prevV[a.firstVertex + v].y) <= kMaxMove;
                if (!near)
                    continue;
                pairs.push_back({a.firstVertex, b.firstVertex, b.vertexCount});
                next = i + 1;
                ++matched;
                break;
            }
        }
        if (matched * 10 >= curD.size() * 6)
            return true;
        pairs.clear();
        return false;
    }

    // out = cur, with the matched vertices placed at alpha between the previous picture (0) and this one (1).
    template <class V>
    void lerpPictures(const std::vector<V> &prevV, const std::vector<V> &curV, const std::vector<InterpPair> &pairs,
                      float alpha, std::vector<V> &out)
    {
        out = curV;
        for (const InterpPair &p : pairs)
            for (uint32_t v = 0; v < p.count; ++v)
            {
                const V &a = prevV[p.prevFirst + v];
                V &o = out[p.curFirst + v];
                o.x = a.x + (o.x - a.x) * alpha;
                o.y = a.y + (o.y - a.y) * alpha;
                o.z = a.z + (o.z - a.z) * alpha;
            }
    }

    // The clock: one tick per emulated vsync, pictures at their own rate on the same time line.
    struct PictureClock
    {
        int64_t now = 0;        // start of the current vsync, us of game time
        int64_t next = 0;       // game time of the next picture
        int64_t frameStart = 0; // when the current game picture arrived
        int64_t frameLength = 40000;
        bool unshown = false; // the current game picture has not been drawn yet

        void newGamePicture(int64_t vsyncUs)
        {
            frameLength = std::clamp(now - frameStart, vsyncUs, vsyncUs * 4);
            frameStart = now;
            unshown = true;
        }

        // Calls draw(alpha) for every picture due in this vsync. late: the renderer is behind, so only the last
        // due picture is drawn (and only for a game picture not yet shown): pictures are skipped, game time is not.
        template <class Draw>
        void tick(int64_t vsyncUs, int64_t pictureUs, bool late, Draw &&draw)
        {
            const int64_t end = now + vsyncUs;
            while (next < end)
            {
                const bool last = next + pictureUs >= end;
                const float alpha = std::clamp(static_cast<float>(next - frameStart) / static_cast<float>(frameLength), 0.0f, 1.0f);
                if (!late || (last && unshown))
                {
                    draw(alpha);
                    unshown = false;
                }
                next += pictureUs;
            }
            now = end;
        }
    };
}
