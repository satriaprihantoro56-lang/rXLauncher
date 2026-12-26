// Parser paket GIF: register dan upload gambar. Data boleh datang terpotong per qword.
#pragma once
#include "Gs.h"
#include "Memory.h"

namespace gs {
struct Gif {
    Assembler &draw;
    Memory &memory;
    Upload up{};
    uint64_t regs = 0;
    uint32_t left = 0, index = 0, count = 0, format = 0;
    uint32_t q = 0x3F800000;

    void write(uint8_t r, uint64_t v) {
        draw.write(r, v);
        if (r != 0x53 || (v & 3) != 0) return;  // hanya host ke memori GS
        const uint64_t buf = draw.reg[0x50], pos = draw.reg[0x51], size = draw.reg[0x52];
        up = Upload{uint32_t(buf >> 56) & 63, uint32_t(buf >> 32) & 0x3FFF, uint32_t(buf >> 48) & 63,
                    uint32_t(pos >> 32) & 0x7FF, uint32_t(pos >> 48) & 0x7FF,
                    uint32_t(size) & 0xFFF, uint32_t(size >> 32) & 0xFFF};
        draw.barrier();
    }

    void packed(uint32_t d, uint64_t lo, uint64_t hi) {
        const uint64_t xy = (lo & 0xFFFF) | ((lo >> 32) & 0xFFFF) << 16;
        const bool noDraw = hi >> 47 & 1;
        switch (d) {
            case 1:
                write(0x01, (lo & 0xFF) | ((lo >> 32) & 0xFF) << 8 | (hi & 0xFF) << 16 |
                                ((hi >> 32) & 0xFF) << 24 | uint64_t(q) << 32);
                break;
            case 2: q = uint32_t(hi); write(0x02, lo); break;
            case 3: write(0x03, (lo & 0x3FFF) | ((lo >> 32) & 0x3FFF) << 16); break;
            case 4:
                write(noDraw ? 0x0C : 0x04, xy | ((hi >> 4) & 0xFFFFFF) << 32 | ((hi >> 36) & 0xFF) << 56);
                break;
            case 5: write(noDraw ? 0x0D : 0x05, xy | (hi & 0xFFFFFFFF) << 32); break;
            case 0xA: write(0x0A, ((hi >> 36) & 0xFF) << 56); break;
            case 0xE: write(hi & 0x7F, lo); break;
            case 0xF: break;
            default: write(d, lo);
        }
    }

    void feed(const uint8_t *data, size_t qwords) {
        for (size_t i = 0; i < qwords; ++i, data += 16) {
            uint64_t lo, hi;
            std::memcpy(&lo, data, 8);
            std::memcpy(&hi, data + 8, 8);
            if (!left) {  // GIFtag
                const uint32_t loops = lo & 0x7FFF;
                format = (lo >> 58) & 3;
                count = (lo >> 60) ? uint32_t(lo >> 60) : 16;
                regs = hi;
                index = 0;
                q = 0x3F800000;
                left = format >= 2 ? loops : loops * count;
                if (format == 0 && (lo >> 46 & 1) && loops) write(0x00, (lo >> 47) & 0x7FF);
                continue;
            }
            auto next = [&] { const uint32_t d = (regs >> (index * 4)) & 15; index = (index + 1) % count; return d; };
            if (format == 0) {
                packed(next(), lo, hi);
                --left;
            } else if (format == 1) {
                for (uint64_t v : {lo, hi}) {
                    if (!left) break;
                    const uint32_t d = next();
                    if (d < 0xE) write(d, v);
                    --left;
                }
            } else {
                up.feed(memory, data, 16);
                --left;
            }
        }
    }
};
} // namespace gs
