// Fingerprints of the original game code (tools/basesig.py): 16 bits for each 8 bytes. They tell which code a
// modified disc changed, without the original disc and without carrying game code.
#pragma once
#include <cstddef>
#include <cstdint>
#include <cstring>

struct HlBaseSig
{
    const char *name; // "ELF" (one entry per code range) or the overlay: "adv", "btl", "etc"
    uint32_t addr;
    uint32_t bytes;    // code covered, a multiple of 8
    uint32_t fileSize; // of the whole original file
    const uint16_t *hash;
};

extern const HlBaseSig g_hlBaseSig[];
extern const size_t g_hlBaseSigCount;

inline uint16_t hlBlockHash(const uint8_t *p)
{
    uint64_t v;
    std::memcpy(&v, p, 8);
    return static_cast<uint16_t>((v * 0x9E3779B97F4A7C15ull) >> 48);
}
