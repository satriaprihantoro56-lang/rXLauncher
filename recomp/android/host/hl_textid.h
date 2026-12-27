// Indonesian text in guest memory (the files are never changed).
// A translation that fits is written over the English one. A longer one is put in free low memory and the
// module's pointers to the English string are redirected to it. Turning the setting off puts everything back.
#pragma once
#include "hl_text_id.h"
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <map>
#include <string>
#include <unordered_map>

namespace hl_textid
{
    constexpr uint32_t kModule = 0x8F3D00u;   // where PRG/TEXT*.BIN is loaded
    constexpr uint32_t kArena = 0x90000u;     // above the syscall mirror, below the game's program
    constexpr uint32_t kArenaEnd = 0xF0000u;  // (the online menu strings are at 0xFE000)

    struct State
    {
        std::map<size_t, std::string> english;            // table index -> English bytes overwritten in place
        std::map<uint32_t, std::pair<uint32_t, uint32_t>> words; // module offset -> {English address, new address}
        bool scanned = false, arenaChecked = false, arenaFree = false;
    };

    inline uint32_t rd32(const uint8_t *p) { uint32_t v; std::memcpy(&v, p, 4); return v; }
    inline void wr32(uint8_t *p, uint32_t v) { std::memcpy(p, &v, 4); }
    inline bool isText(const uint8_t *base) { return std::memcmp(base, "MWo3", 4) == 0 && rd32(base + 4) == 4u; } // 4 = TextEng

    inline bool stillEnglish(const uint8_t *p, const HlTextId &t)
    {
        if (p[t.oldLen] != 0 || std::memchr(p, 0, t.oldLen) != nullptr)
            return false;
        uint32_t h = 2166136261u;
        for (uint32_t i = 0; i < t.oldLen; ++i)
            h = (h ^ p[i]) * 16777619u;
        return h == t.oldHash;
    }

    inline void restore(uint8_t *rdram, State &s, const HlTextId *table)
    {
        uint8_t *base = rdram + kModule;
        if (isText(base))
        {
            for (const auto &e : s.english)
            {
                const HlTextId &t = table[e.first];
                if (std::strcmp(reinterpret_cast<char *>(base + t.at), t.text) == 0)
                {
                    std::memset(base + t.at, 0, t.cap + 1u);
                    std::memcpy(base + t.at, e.second.data(), e.second.size());
                }
            }
            for (const auto &w : s.words)
                if (rd32(base + w.first) == w.second.second)
                    wr32(base + w.first, w.second.first);
        }
        s.english.clear();
        s.words.clear();
        s.scanned = false;
    }

    inline void apply(uint8_t *rdram, State &s, const HlTextId *table, size_t count)
    {
        uint8_t *base = rdram + kModule;
        if (!isText(base))
            return;
        int inPlace = 0;
        uint32_t need = 0, last = 0;
        for (size_t i = 0; i < count; ++i)
        {
            const HlTextId &t = table[i];
            const size_t n = std::strlen(t.text);
            if (t.at + t.oldLen + 1u > last)
                last = t.at + t.oldLen + 1u;
            if (n > t.cap)
            {
                need += static_cast<uint32_t>(n + 1u);
                continue;
            }
            uint8_t *p = base + t.at;
            if (t.oldLen == 0 || !stillEnglish(p, t))
                continue;
            s.english[i].assign(reinterpret_cast<char *>(p), t.oldLen);
            std::memcpy(p, t.text, n);
            std::memset(p + n, 0, t.cap + 1u - n);
            ++inPlace;
        }

        // Longer strings. Look for pointers again only when the module is new (just loaded or reloaded).
        bool stale = !s.scanned || inPlace > 0;
        if (!stale && !s.words.empty())
            stale = rd32(base + s.words.begin()->first) != s.words.begin()->second.second;
        int moved = 0, left = 0;
        if (need > 0 && stale)
        {
            if (!s.arenaChecked)
            {
                s.arenaChecked = true;
                s.arenaFree = need <= kArenaEnd - kArena;
                for (uint32_t i = 0; s.arenaFree && i < need; ++i)
                    s.arenaFree = rdram[kArena + i] == 0;
                if (!s.arenaFree)
                    std::fprintf(stderr, "[text] no free memory for long strings (%u bytes)\n", need);
            }
            if (s.arenaFree)
            {
                std::unordered_map<uint32_t, std::pair<uint32_t, bool>> wanted; // English address -> {new, found}
                uint32_t at = kArena;
                for (size_t i = 0; i < count; ++i)
                {
                    const HlTextId &t = table[i];
                    const size_t n = std::strlen(t.text);
                    if (n <= t.cap)
                        continue;
                    std::memcpy(rdram + at, t.text, n + 1u);
                    if (stillEnglish(base + t.at, t))
                        wanted[kModule + t.at] = {at, false};
                    at += static_cast<uint32_t>(n + 1u);
                }
                // the module's size from its header (text + data), but at least up to the last string
                uint32_t size = 0x40u + rd32(base + 12) + rd32(base + 16);
                if (size < last || size > 0x200000u)
                    size = last;
                for (uint32_t o = 0x40u; o + 4u <= size; o += 4u)
                {
                    const auto f = wanted.find(rd32(base + o));
                    if (f == wanted.end())
                        continue;
                    s.words[o] = {f->first, f->second.first};
                    wr32(base + o, f->second.first);
                    if (!f->second.second)
                        ++moved;
                    f->second.second = true;
                }
                for (const auto &w : wanted)
                    left += w.second.second ? 0 : 1;
            }
        }
        s.scanned = true;
        if (inPlace > 0 || moved > 0)
            std::fprintf(stderr, "[text] Indonesian: %d in place, %d moved, %d kept English (no pointer found)\n", inPlace, moved, left);
    }
}
