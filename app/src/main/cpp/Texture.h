// Decode tekstur dari memori GS ke RGBA8. Alpha tetap skala PS2 (0x80 = 1.0).
#pragma once
#include "Memory.h"

namespace gs {
struct TextureInfo {
    uint32_t psm, bp, bw, width, height;
    uint32_t cbp = 0, cpsm = CT32;           // palet (CSM1)
    uint8_t ta0 = 0, ta1 = 0x80;             // register TEXA
    bool aem = false;
};

inline uint32_t color(uint32_t psm, uint32_t v, const TextureInfo &t) {
    if (psm == CT32) return v;
    if (psm == CT24) return v | uint32_t(t.aem && !v ? 0 : t.ta0) << 24;
    const uint32_t a = (v & 0x8000) ? t.ta1 : (t.aem && !v ? 0 : t.ta0);
    return (v & 31) << 3 | ((v >> 5) & 31) << 11 | ((v >> 10) & 31) << 19 | a << 24;
}

inline std::vector<uint32_t> decode(const Memory &m, const TextureInfo &t) {
    std::vector<uint32_t> out(size_t(t.width) * t.height);
    const uint32_t n = bits(t.psm);
    uint32_t clut[256] = {};
    if (n <= 8) {
        for (uint32_t i = 0; i < (1u << n); ++i) {
            const uint32_t p = n == 8 ? (i & 0xE7) | (i & 8) << 1 | (i & 16) >> 1 : i;
            const uint32_t cw = n == 8 ? 16 : 8;
            clut[i] = color(t.cpsm, m.read(t.cpsm, t.cbp, 1, p % cw, p / cw), t);
        }
    }
    for (uint32_t y = 0; y < t.height; ++y)
        for (uint32_t x = 0; x < t.width; ++x) {
            const uint32_t v = m.read(t.psm, t.bp, t.bw, x, y);
            out[size_t(y) * t.width + x] = n <= 8 ? clut[v] : color(t.psm, v, t);
        }
    return out;
}
} // namespace gs
