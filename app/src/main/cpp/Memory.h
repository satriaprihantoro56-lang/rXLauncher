// Memori grafis PS2 (GS): 4 MB dengan susunan page, block, dan column.
#pragma once
#include <cstdint>
#include <vector>

namespace gs {
enum Psm : uint32_t { CT32 = 0x00, CT24 = 0x01, CT16 = 0x02, CT16S = 0x0A, T8 = 0x13, T4 = 0x14,
                      T8H = 0x1B, T4HL = 0x24, T4HH = 0x2C };

constexpr uint32_t kBytes = 4u << 20;

inline uint32_t bits(uint32_t psm) {
    switch (psm) {
        case CT32: return 32; case CT24: return 24; case CT16: case CT16S: return 16;
        case T8: case T8H: return 8; case T4: case T4HL: case T4HH: return 4;
        default: return 0;
    }
}

// Alamat piksel dalam satuan elemen format: word (32), halfword (16), byte (8), nibble (4).
// bp dalam block 256 byte, bw dalam 64 piksel.
inline uint32_t address(uint32_t psm, uint32_t bp, uint32_t bw, uint32_t x, uint32_t y) {
    static constexpr uint8_t b32[4][8] = {{0,1,4,5,16,17,20,21},{2,3,6,7,18,19,22,23},
                                          {8,9,12,13,24,25,28,29},{10,11,14,15,26,27,30,31}};
    static constexpr uint8_t b16[8][4] = {{0,2,8,10},{1,3,9,11},{4,6,12,14},{5,7,13,15},
                                          {16,18,24,26},{17,19,25,27},{20,22,28,30},{21,23,29,31}};
    static constexpr uint8_t b16s[8][4] = {{0,2,16,18},{1,3,17,19},{8,10,24,26},{9,11,25,27},
                                           {4,6,20,22},{5,7,21,23},{12,14,28,30},{13,15,29,31}};
    const bool wide = psm == T8 || psm == T4;
    const uint32_t pw = wide ? 128 : 64;
    const uint32_t ph = psm == T4 ? 128 : (psm == T8 || psm == CT16 || psm == CT16S) ? 64 : 32;
    uint32_t pages = bw * 64 / pw;
    if (!pages) pages = 1;
    const uint32_t page = (y / ph) * pages + x / pw;
    const uint32_t px = x % pw, py = y % ph;
    uint32_t block, elem, perBlock;
    if (psm == CT16 || psm == CT16S) {
        static constexpr uint8_t col[8] = {0,2,8,10,16,18,24,26};
        block = (psm == CT16 ? b16 : b16s)[py / 8][px / 16];
        elem = (py % 8 / 2) * 32 + col[x % 8] + (x % 16) / 8 + (y % 2) * 4;
        perBlock = 128;
    } else if (psm == T8) {
        static constexpr uint8_t col[8] = {0,4,16,20,32,36,48,52};
        const uint32_t c = py % 16 / 4, r = y % 4;
        uint32_t v = col[x % 8] + (x % 16) / 8 * 2 + (r & 1) * 8 + (r >> 1);
        v ^= ((r >> 1) ^ (c & 1)) * 32;
        block = b32[py / 16][px / 16];
        elem = c * 64 + v;
        perBlock = 256;
    } else if (psm == T4) {
        static constexpr uint8_t col[8] = {0,8,32,40,64,72,96,104};
        const uint32_t c = py % 16 / 4, r = y % 4;
        uint32_t v = col[x % 8] + (x % 32) / 8 * 2 + (r & 1) * 16 + (r >> 1);
        v ^= ((r >> 1) ^ (c & 1)) * 64;
        block = b16[py / 16][px / 32];
        elem = c * 128 + v;
        perBlock = 512;
    } else { // keluarga 32-bit
        static constexpr uint8_t col[8] = {0,1,4,5,8,9,12,13};
        block = b32[py / 8][px / 8];
        elem = (py % 8 / 2) * 16 + col[x % 8] + (y % 2) * 2;
        perBlock = 64;
    }
    return ((bp + page * 32 + block) & 0x3FFF) * perBlock + elem;
}

struct Memory {
    std::vector<uint32_t> words = std::vector<uint32_t>(kBytes / 4);

    uint32_t read(uint32_t psm, uint32_t bp, uint32_t bw, uint32_t x, uint32_t y) const {
        const uint32_t a = address(psm, bp, bw, x, y);
        switch (psm) {
            case CT32: return words[a];
            case CT24: return words[a] & 0xFFFFFF;
            case CT16: case CT16S: return (words[a / 2] >> (a % 2 * 16)) & 0xFFFF;
            case T8: return (words[a / 4] >> (a % 4 * 8)) & 0xFF;
            case T4: return (words[a / 8] >> (a % 8 * 4)) & 0xF;
            case T8H: return words[a] >> 24;
            case T4HL: return (words[a] >> 24) & 0xF;
            case T4HH: return words[a] >> 28;
            default: return 0;
        }
    }

    void write(uint32_t psm, uint32_t bp, uint32_t bw, uint32_t x, uint32_t y, uint32_t v) {
        const uint32_t a = address(psm, bp, bw, x, y);
        auto put = [&](uint32_t i, uint32_t shift, uint32_t mask) {
            words[i] = (words[i] & ~(mask << shift)) | ((v & mask) << shift);
        };
        switch (psm) {
            case CT32: words[a] = v; break;
            case CT24: put(a, 0, 0xFFFFFF); break;
            case CT16: case CT16S: put(a / 2, a % 2 * 16, 0xFFFF); break;
            case T8: put(a / 4, a % 4 * 8, 0xFF); break;
            case T4: put(a / 8, a % 8 * 4, 0xF); break;
            case T8H: put(a, 24, 0xFF); break;
            case T4HL: put(a, 24, 0xF); break;
            case T4HH: put(a, 28, 0xF); break;
            default: break;
        }
    }
};

// Kirim data dari EE ke memori GS. Data boleh datang terpotong-potong.
struct Upload {
    uint32_t psm, bp, bw, x, y, w, h;
    uint32_t done = 0, pending = 0, have = 0;

    void feed(Memory &m, const uint8_t *data, size_t size) {
        const uint32_t n = bits(psm);
        if (!n) return;
        auto emit = [&](uint32_t v) {
            if (done >= w * h) return;
            m.write(psm, bp, bw, (x + done % w) & 2047, (y + done / w) & 2047, v);
            ++done;
        };
        for (size_t i = 0; i < size; ++i) {
            if (n == 4) { emit(data[i] & 15); emit(data[i] >> 4); continue; }
            pending |= uint32_t(data[i]) << have;
            have += 8;
            if (have == n) { emit(pending); pending = have = 0; }
        }
    }
};
} // namespace gs
