// "Rekam Bug": while files/rekam.flag exists, log every distinct large draw once (game coordinates,
// before any widescreen rule touches them). Transient glitches are caught without timing a button.
#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <unordered_set>
#include <unistd.h>

namespace hlgs::bugrec
{
    struct Info
    {
        uint64_t frame;
        uint32_t fbp, tbp;
        int tme, fromRt, blend, src, dst, zw, wide, stretch;
        int sx0, sy0, sx1, sy1;
    };

    template <class V>
    void record(const V &v, const Info &i)
    {
        static std::unordered_set<uint64_t> seen;
        static uint64_t checked = ~0ull;
        static bool on = false;
        if (i.frame != checked && (checked == ~0ull || i.frame - checked >= 50u))
        {
            checked = i.frame;
            const bool now = ::access("/sdcard/Android/data/nsun5.port/files/rekam.flag", F_OK) == 0;
            if (now && !on)
                seen.clear();
            on = now;
        }
        if (!on || v.empty() || seen.size() >= 1500u)
            return;
        float x0 = v[0].x, x1 = x0, y0 = v[0].y, y1 = y0;
        for (const auto &p : v)
        {
            x0 = std::min<float>(x0, p.x);
            x1 = std::max<float>(x1, p.x);
            y0 = std::min<float>(y0, p.y);
            y1 = std::max<float>(y1, p.y);
        }
        if (x1 - x0 < 200.0f || y1 - y0 < 160.0f)
            return;
        uint64_t h = 1469598103934665603ull;
        const auto mix = [&h](int64_t n) { h = (h ^ static_cast<uint64_t>(n)) * 1099511628211ull; };
        for (int n : {static_cast<int>(i.fbp), static_cast<int>(i.tbp), i.blend, i.src, i.dst, i.zw, i.wide, i.stretch,
                      static_cast<int>(x0 / 16), static_cast<int>(x1 / 16), static_cast<int>(y0 / 16), static_cast<int>(y1 / 16),
                      static_cast<int>(v[0].r / 64), static_cast<int>(v[0].g / 64), static_cast<int>(v[0].b / 64),
                      static_cast<int>(v[0].a / 64), static_cast<int>(v.size())})
            mix(n);
        if (!seen.insert(h).second)
            return;
        std::fprintf(stderr,
                     "[rekam] f=%llu fbp=%u tbp=%u tme=%d rt=%d bl=%d(%d,%d) zw=%d wide=%d str=%d n=%zu "
                     "rgba=%.0f,%.0f,%.0f,%.0f x=%.1f..%.1f y=%.1f..%.1f sc=%d,%d..%d,%d\n",
                     static_cast<unsigned long long>(i.frame), i.fbp, i.tbp, i.tme, i.fromRt, i.blend, i.src, i.dst, i.zw,
                     i.wide, i.stretch, v.size(), static_cast<double>(v[0].r), static_cast<double>(v[0].g),
                     static_cast<double>(v[0].b), static_cast<double>(v[0].a), static_cast<double>(x0), static_cast<double>(x1),
                     static_cast<double>(y0), static_cast<double>(y1), i.sx0, i.sy0, i.sx1, i.sy1);
    }
}
