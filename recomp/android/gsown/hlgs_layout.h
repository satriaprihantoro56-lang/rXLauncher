// Screen-layout and present-pacing rules of the Vulkan backend. No Vulkan here, so they are unit
// tested on a PC: tools/gsown_test/layout_test.cpp. Game picture units are 512x448.
#pragma once
#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace hlgs::layout
{
    // In a wide fight the game narrows everything drawn through its cameras by `hs` around x=256. A
    // full-screen flash or post effect then shows as a 4:3 box. Widen such pictures back to 0..512.
    // HUD, menus and characters never cover the full height in rectangles, so they are left alone.
    template <class V>
    bool unnarrowFullScreen(std::vector<V> &v, float hs, bool textured, bool fromRenderTarget)
    {
        const std::size_t n = v.size();
        if (hs >= 0.995f || hs <= 0.25f || !(n == 4u || (n >= 6u && n % 6u == 0u)))
            return false;
        const std::size_t group = n == 4u ? 4u : 6u;
        float lo = v[0].x, hi = v[0].x;
        bool flat = true;
        for (std::size_t g = 0; g < n; g += group)
        {
            float x0 = v[g].x, x1 = v[g].x, y0 = v[g].y, y1 = v[g].y;
            for (std::size_t i = g; i < g + group; ++i)
            {
                x0 = std::min<float>(x0, v[i].x);
                x1 = std::max<float>(x1, v[i].x);
                y0 = std::min<float>(y0, v[i].y);
                y1 = std::max<float>(y1, v[i].y);
                flat = flat && v[i].r == v[0].r && v[i].g == v[0].g && v[i].b == v[0].b;
            }
            // Allow vertically shifted full-screen flashes (e.g. Ultimate Jutsu y=-47.5..400.4).
            if (y1 - y0 < 432.0f || y0 > 8.0f || y1 < 392.0f || x1 - x0 < 2.0f)
                return false;
            for (std::size_t i = g; i < g + group; ++i)
            {
                const bool onX = std::fabs(v[i].x - x0) <= 1.5f || std::fabs(v[i].x - x1) <= 1.5f;
                const bool onY = std::fabs(v[i].y - y0) <= 1.5f || std::fabs(v[i].y - y1) <= 1.5f;
                if (!onX || !onY)
                    return false;
            }
            lo = std::min(lo, x0);
            hi = std::max(hi, x1);
        }
        if (lo <= 2.0f && hi >= 510.0f)
            return false; // already the whole screen

        const float left = 256.0f * (1.0f - hs), right = 256.0f * (1.0f + hs);
        // 1. exactly the narrowed 4:3 box
        const bool box = std::fabs(lo - left) <= 14.0f && std::fabs(hi - right) <= 14.0f;
        // 2. a one-colour flash that also zooms or shakes: wider than the box, over the middle
        const bool flash = !textured && flat && hi - lo >= hs * 512.0f - 14.0f && lo <= 160.0f && hi >= 352.0f;
        // zoom or shake copies of the frame (jutsu cut-ins): wider than the box, over the middle
        const bool zoom = textured && fromRenderTarget && hi - lo >= hs * 512.0f - 14.0f && lo <= 160.0f && hi >= 352.0f;
        if (zoom)
        {
            for (auto &p : v)
                p.x = std::clamp(256.0f + (p.x - 256.0f) / hs, 0.0f, 512.0f);
            return true;
        }
        if (box || flash)
        {
            const float k = 512.0f / (hi - lo);
            for (auto &p : v)
                p.x = (p.x - lo) * k;
            return true;
        }
        // 3. one column of a post effect that copies the frame, drawn call by call
        if (textured && fromRenderTarget && lo >= left - 14.0f && hi <= right + 14.0f)
        {
            for (auto &p : v)
                p.x = std::clamp(256.0f + (p.x - 256.0f) / hs, 0.0f, 512.0f);
            return true;
        }
        return false;
    }

    // "Batas FPS" as a token bucket fed with real time. Fed with game vsyncs instead, a game catching up
    // after a stall (many vsyncs in a few ms) showed far more pictures than the limit.
    struct PresentLimiter
    {
        int64_t credit = 0;

        void elapsed(int64_t us, int64_t targetUs)
        {
            credit = std::min(credit + std::max<int64_t>(us, 0), targetUs * 4);
        }

        // false: this picture is over the limit, do not show it
        bool take(int64_t targetUs)
        {
            if (credit < targetUs * 95 / 100)
                return false;
            credit = std::max<int64_t>(0, credit - targetUs);
            return true;
        }
    };

    // How many pictures to show per game picture this vsync (Frame Generation: 1 = off, 2..4).
    // On a weak phone it steps down one at a time and comes back slowly, instead of jumping between
    // all and nothing. When the game is slow even without extra pictures (heavy VU1 scene), the extra
    // pictures are not the cause, so they are allowed again against that slower speed.
    struct FrameGenGovernor
    {
        int current = 0, requested = 0;
        int cooldown = 0, good = 0, wait = 250, sinceRaise = 100000;
        int64_t baselineUs = 0; // vsync length measured with no extra pictures, while slow

        int update(int want, int64_t stepUs, int64_t vsyncUs, int minMult = 1)
        {
            want = std::clamp(want, 1, 4);
            minMult = std::clamp(minMult, 1, want);
            if (want != requested)
            {
                *this = FrameGenGovernor{};
                requested = want;
                current = minMult;
                wait = 100;
                cooldown = 75;
            }
            if (current < minMult)
                current = minMult;
            if (sinceRaise < 100000)
                ++sinceRaise;
            if (stepUs <= vsyncUs * 104 / 100)
                baselineUs = 0;
            if (cooldown > 0)
            {
                --cooldown; // the average needs a moment after a change
                return current;
            }
            const bool slow = stepUs > std::max(vsyncUs * 112 / 100, baselineUs * 108 / 100);
            if (slow)
            {
                good = 0;
                if (current > minMult)
                {
                    if (sinceRaise < 200)
                        wait = std::min(wait * 2, 4000); // that step up was too much: try later
                    --current;
                    cooldown = 75;
                }
                else
                    baselineUs = stepUs;
                return current;
            }
            if (current < requested && ++good >= wait)
            {
                ++current;
                good = 0;
                sinceRaise = 0;
                cooldown = 75;
            }
            return current;
        }
    };

    // v2.26: lower the render resolution while the game is slow (100 = as set, then 75, 50). If a lower
    // resolution does not make the pictures faster, the phone is CPU bound: give the sharpness back.
    struct AutoRes
    {
        int cap = 100, slow = 0, fine = 0, hold = 0;
        int64_t before = 0; // vsync length before the last step down

        int update(int64_t stepUs, int64_t vsyncUs)
        {
            if (hold > 0)
                --hold;
            const bool late = stepUs > vsyncUs * 112 / 100;
            slow = late ? slow + 1 : 0;
            fine = stepUs <= vsyncUs * 104 / 100 ? fine + 1 : 0;
            if (before != 0 && slow >= 90) // judged before the next step (100)
            {
                if (stepUs > before * 92 / 100) // no gain
                {
                    cap = cap == 50 ? 75 : 100;
                    hold = 1500;
                    slow = 0;
                }
                before = 0;
            }
            if (slow >= 100 && cap > 50 && hold == 0)
            {
                before = stepUs;
                cap -= 25;
                slow = 0;
            }
            else if (fine >= 600 && cap < 100)
            {
                cap += 25;
                fine = 0;
                before = 0;
            }
            return cap;
        }
    };

    // Extra pictures the panel cannot show are not rendered.
    inline int fitToRefresh(int pictures, int64_t gamePictureUs, int64_t refreshUs)
    {
        if (refreshUs <= 0)
            return pictures;
        return std::clamp(static_cast<int>((gamePictureUs + refreshUs / 4) / refreshUs), 1, pictures);
    }

    // Master Mode / area loading screens draw horizontal wipe or black fade strips that must not be
    // squeezed into the 4:3 center (which causes jagged black horizontal streaks on the left/right edges).
    inline bool isLoadingHorizontalWipe(bool textured, float minX, float maxX, float minY, float maxY,
                                        float r, float g, float b)
    {
        const float w = maxX - minX;
        const float h = maxY - minY;
        const bool isDarkBar = !textured && r <= 12.0f && g <= 12.0f && b <= 12.0f;
        const bool touchesEdge = (minX <= 8.0f || maxX >= 504.0f);
        if (isDarkBar && touchesEdge && w >= 16.0f && h >= 1.0f && h <= 448.0f)
            return true;
        if (textured && w >= 240.0f && minY <= 12.0f && maxY >= 436.0f)
            return true;
        return false;
    }

    // Start Battle emits a full-screen white veil (alpha < 128). Whether natively blended or converted
    // from an opaque fade quad, drop it during the opening frames of a fight so the arena stays clear.
    inline bool isStartBattleWhiteVeil(bool textured, bool blendEnable, bool depthWrite,
                                       float minX, float maxX, float minY, float maxY,
                                       bool allWhiteLowAlpha, bool inOpeningWindow,
                                       bool allWhiteOpaque = false)
    {
        return inOpeningWindow && !textured && !depthWrite &&
               (allWhiteOpaque || (blendEnable && allWhiteLowAlpha)) &&
               minX <= 2.0f && maxX >= 510.0f && minY <= 8.0f && maxY >= 440.0f;
    }

    // In result/WINNER stretch mode, expand any narrowed 4:3 scissor to full screen so background
    // portraits (e.g. demon/summon art) are never sliced vertically at the 4:3 border.
    inline void expandResultScissor(bool stretchMode, int32_t &scissorX0, int32_t &scissorX1)
    {
        if (stretchMode)
        {
            scissorX0 = 0;
            scissorX1 = 511;
        }
    }

    inline int sanitizeFps(int fps)
    {
        return (fps == 0 || fps == 30 || fps == 60 || fps == 90 || fps == 120 || fps == 144 || fps == 240) ? fps : 60;
    }
}
