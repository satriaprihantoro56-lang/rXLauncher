// Indonesian story dialog. The text sits in CCSF files from DATA.CVM as "N##DUMMY##Yes##No#name#line#...".
// Lines are replaced in guest memory without moving anything: a translation no longer than the English is
// written over it and padded with spaces. Longer ones stay English until the game's pointers are known.
#pragma once
#include "hl_story_id.h"
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <unordered_map>

namespace hl_story
{
    constexpr uint32_t kRam = 0x2000000u;
    constexpr uint32_t kStep = 0x200000u; // scanned per call, so one call stays cheap

    struct State
    {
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
            std::fprintf(stderr, "[story] block=0x%x sep=%s replaced=%u long=%u refs=%u\n", at,
                         sep ? "#" : "nul", done, tooLong, refs);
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
