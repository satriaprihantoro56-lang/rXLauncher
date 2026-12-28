// Indonesian story dialog. The text sits in CCSF files from DATA.CVM as "N##DUMMY##Yes##No#name#line#...".
// The block is repacked in place: its total length stays the same, so shorter translations lend their room to
// longer ones. No pointer to a line was found (refs=0 in the v1.96 log). Lines that still do not fit stay English.
#pragma once
#include "hl_story_id.h"
#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>
#include <unordered_map>
#include <vector>

namespace hl_story
{
    constexpr uint32_t kRam = 0x2000000u;
    constexpr uint32_t kStep = 0x200000u; // scanned per call, so one call stays cheap

    struct State
    {
        bool repack = true; // v2.30: on again (the NPC freeze was still there with it off)
        std::unordered_map<uint32_t, const HlStoryId *> map;
        uint32_t at = 0x100000u;
        uint32_t logged = 0u;
    };

    inline uint32_t hash(const uint8_t *p, uint32_t n)
    {
        uint32_t h = 2166136261u;
        for (uint32_t i = 0; i < n; ++i)
            h = (h ^ p[i]) * 16777619u;
        return h;
    }

    // '#'-separated block ending in NUL. Returns false if it is not one (the caller then patches line by line).
    inline bool repackBlock(uint8_t *ram, uint32_t at, State &s)
    {
        constexpr uint32_t kMaxBlock = 0x10000u;
        uint32_t end = at;
        while (end < kRam && end - at < kMaxBlock && ram[end] != 0)
            ++end;
        if (end >= kRam || ram[end] != 0)
            return false;

        struct Line { uint32_t p, n; const char *id; int delta; bool use; };
        std::vector<Line> lines;
        std::vector<size_t> order;
        for (uint32_t p = at;;)
        {
            uint32_t e = p;
            while (e < end && ram[e] != '#')
                ++e;
            Line l{p, e - p, nullptr, 0, false};
            const auto f = l.n >= 2u && l.n < 1200u ? s.map.find(hash(ram + p, l.n)) : s.map.end();
            if (f != s.map.end() && f->second->len == l.n && !std::strchr(f->second->text, '#'))
            {
                l.id = f->second->text;
                l.delta = static_cast<int>(std::strlen(l.id)) - static_cast<int>(l.n);
                order.push_back(lines.size());
            }
            lines.push_back(l);
            if (e >= end)
                break;
            p = e + 1u;
        }
        if (order.empty())
            return true;

        // Smallest growth first: the most lines fit.
        std::stable_sort(order.begin(), order.end(), [&](size_t a, size_t b) { return lines[a].delta < lines[b].delta; });
        int used = 0;
        uint32_t done = 0u;
        for (size_t i : order)
            if (used + lines[i].delta <= 0)
            {
                used += lines[i].delta;
                lines[i].use = true;
                ++done;
            }
        if (done == 0u)
            return true;

        std::string out;
        out.reserve(end - at);
        uint32_t spare = static_cast<uint32_t>(-used), left = done;
        for (size_t i = 0; i < lines.size(); ++i)
        {
            const Line &l = lines[i];
            if (i)
                out += '#';
            if (!l.use)
            {
                out.append(reinterpret_cast<const char *>(ram + l.p), l.n);
                continue;
            }
            const uint32_t pad = spare / left; // unused room, spread over the translated lines
            spare -= pad;
            --left;
            out += l.id;
            out.append(pad, ' ');
        }
        if (out.size() != end - at)
            return true; // never write a block of a different size
        std::memcpy(ram + at, out.data(), out.size());
        if (s.logged < 12u)
        {
            ++s.logged;
            std::fprintf(stderr, "[story] block=0x%x repack replaced=%u long=%u\n", at, done,
                         static_cast<unsigned>(order.size() - done));
        }
        return true;
    }

    // `at` = the "DUMMY" of a block. Separators are '#', or NUL if the game has already split the text.
    inline void patchBlock(uint8_t *ram, uint32_t at, State &s)
    {
        if (at < 16u || ram[at - 1] != ram[at - 2] || (ram[at - 1] != '#' && ram[at - 1] != 0))
            return;
        const uint8_t sep = ram[at - 1];
        uint32_t count = 0u, mul = 1u, d = at - 3u;
        for (int i = 0; i < 4 && ram[d] >= '0' && ram[d] <= '9'; ++i, --d, mul *= 10u)
            count += (ram[d] - '0') * mul;
        if (count == 0u || count > 2000u)
            return;
        if (s.repack && sep == '#' && repackBlock(ram, at, s))
            return;
        uint32_t p = at, done = 0u, tooLong = 0u, firstLine = 0u, emptyRun = 0u;
        for (uint32_t k = 0; k < count * 2u + 4u && p < kRam && emptyRun < 3u; ++k)
        {
            uint32_t e = p;
            while (e < kRam && ram[e] != '#' && ram[e] != 0)
                ++e;
            const uint32_t n = e - p;
            emptyRun = n == 0u ? emptyRun + 1u : 0u;
            const auto f = n >= 2u && n < 1200u ? s.map.find(hash(ram + p, n)) : s.map.end();
            if (f != s.map.end() && f->second->len == n)
            {
                const size_t m = std::strlen(f->second->text);
                if (m <= n)
                {
                    std::memcpy(ram + p, f->second->text, m);
                    std::memset(ram + p + m, ' ', n - m);
                    ++done;
                }
                else
                {
                    ++tooLong;
                    if (firstLine == 0u)
                        firstLine = p;
                }
            }
            p = e + 1u;
        }
        if ((done || tooLong) && s.logged < 12u)
        {
            ++s.logged;
            uint32_t refs = 0u; // words that point at a long line: tells how the game holds the text
            for (uint32_t o = 0x100000u; firstLine && o + 4u <= kRam; o += 4u)
            {
                uint32_t v;
                std::memcpy(&v, ram + o, 4);
                refs += (v & 0x1FFFFFFu) == firstLine;
            }
            // Who points at the start of the block (its line count)? Needed to move a whole block elsewhere.
            const uint32_t head = d + 1u;
            uint32_t headRefs = 0u, headRefAt = 0u;
            for (uint32_t o = 0x100000u; o + 4u <= kRam; o += 4u)
            {
                uint32_t v;
                std::memcpy(&v, ram + o, 4);
                if ((v & 0x1FFFFFFu) == head)
                {
                    ++headRefs;
                    headRefAt = o;
                }
            }
            std::fprintf(stderr, "[story] block=0x%x sep=%s replaced=%u long=%u refs=%u headRefs=%u headRefAt=0x%x\n", at,
                         sep ? "#" : "nul", done, tooLong, refs, headRefs, headRefAt);
        }
    }

    inline void apply(uint8_t *ram, State &s, const HlStoryId *table, size_t n)
    {
        if (n <= 1u)
            return;
        if (s.map.empty())
            for (size_t i = 0; i < n; ++i)
                s.map[table[i].hash] = &table[i];
        const uint32_t end = s.at + kStep < kRam ? s.at + kStep : kRam;
        for (uint32_t o = s.at; o + 5u < end; ++o)
        {
            const void *hit = std::memchr(ram + o, 'D', end - 5u - o);
            if (!hit)
                break;
            o = static_cast<uint32_t>(static_cast<const uint8_t *>(hit) - ram);
            if (std::memcmp(ram + o, "DUMMY", 5) == 0)
                patchBlock(ram, o, s);
        }
        s.at = end >= kRam ? 0x100000u : end - 8u;
    }
}
