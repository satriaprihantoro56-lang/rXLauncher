// Pembaca bank suara SNDDATA.BIN (format HD/BD Sony: "IECSsreV").
#pragma once
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <vector>
namespace hl_bank
{
    struct Sample { uint32_t offset, bytes, rate; bool loop; };
    struct Bank { size_t at = 0; uint32_t headerSize = 0, bodySize = 0; std::vector<Sample> samples; };

    inline uint32_t u32(const uint8_t *p) { uint32_t v; std::memcpy(&v, p, 4); return v; }

    // false: bukan bank atau datanya keluar batas
    inline bool parse(const uint8_t *d, size_t size, size_t at, Bank &out)
    {
        if (at + 0x50 > size || std::memcmp(d + at, "IECSsreV", 8) != 0 || std::memcmp(d + at + 0x10, "IECSdaeH", 8) != 0)
            return false;
        const uint8_t *h = d + at;
        out = Bank{};
        out.at = at;
        out.headerSize = u32(h + 0x1c);
        out.bodySize = u32(h + 0x20);
        const uint32_t vagi = u32(h + 0x30);
        const size_t body = at + ((static_cast<size_t>(out.headerSize) + 0x7ff) & ~static_cast<size_t>(0x7ff));
        if (out.headerSize > size || body + out.bodySize > size || vagi + 16u > out.headerSize ||
            std::memcmp(h + vagi, "IECSigaV", 8) != 0)
            return false;
        const uint32_t count = u32(h + vagi + 12) + 1u; // indeks terakhir + 1
        if (count > 4096u || vagi + 16u + count * 4u > out.headerSize)
            return false;
        for (uint32_t i = 0; i < count; ++i)
        {
            const uint32_t rel = u32(h + vagi + 16 + i * 4);
            if (rel == 0xffffffffu || vagi + rel + 8u > out.headerSize)
            {
                out.samples.push_back({0, 0, 0, false});
                continue;
            }
            const uint8_t *e = h + vagi + rel;
            uint16_t rate;
            std::memcpy(&rate, e + 4, 2);
            out.samples.push_back({u32(e), 0, rate, e[6] != 0});
        }
        // panjang = jarak ke awal sampel berikutnya
        for (auto &s : out.samples)
        {
            if (s.rate == 0 || s.offset >= out.bodySize)
                continue;
            uint32_t next = out.bodySize;
            for (const auto &o : out.samples)
                if (o.rate != 0 && o.offset > s.offset && o.offset < next)
                    next = o.offset;
            s.bytes = next - s.offset;
        }
        return true;
    }

    // Satu suara yang harus dibunyikan untuk (program, not, velocity).
    struct Tone { uint32_t sample; uint8_t baseNote, pan, volume; int8_t detune; uint16_t adsr1, adsr2; };

    // Entri ke-`index` dari chunk berindeks (Prog/Sset/Smpl) di header bank; nullptr: tidak ada.
    inline const uint8_t *entry(const uint8_t *d, const Bank &b, uint32_t headerField, const char *tag,
                                uint32_t index, uint32_t need)
    {
        const uint8_t *h = d + b.at;
        const uint32_t chunk = u32(h + headerField);
        if (chunk > b.headerSize || b.headerSize - chunk < 16u || std::memcmp(h + chunk, tag, 8) != 0)
            return nullptr;
        const uint32_t last = u32(h + chunk + 12);
        if (index > last || index >= 4096u || b.headerSize - chunk < 20u + index * 4u)
            return nullptr;
        const uint32_t rel = u32(h + chunk + 16 + index * 4);
        if (rel == 0xffffffffu || rel > b.headerSize - chunk || b.headerSize - chunk - rel < need)
            return nullptr;
        return h + chunk + rel;
    }

    // Prog -> split (rentang not) -> sample set -> sample (rentang velocity). `b` hasil parse().
    inline std::vector<Tone> resolve(const uint8_t *d, const Bank &b, uint32_t program, uint8_t note, uint8_t velocity)
    {
        std::vector<Tone> out;
        const uint8_t *prog = entry(d, b, 0x24, "IECSgorP", program, 8);
        if (!prog)
            return out;
        const uint8_t *const end = d + b.at + b.headerSize;
        const uint32_t splitAt = u32(prog), splits = prog[4], splitSize = prog[5];
        for (uint32_t i = 0; i < splits && splitSize >= 5u; ++i)
        {
            const size_t rel = static_cast<size_t>(splitAt) + static_cast<size_t>(i) * splitSize;
            if (rel + 5u > static_cast<size_t>(end - prog))
                break;
            const uint8_t *sp = prog + rel;
            if (note < (sp[2] & 127) || note > (sp[4] & 127))
                continue;
            const uint8_t *set = entry(d, b, 0x28, "IECStesS", uint32_t(sp[0]) | uint32_t(sp[1]) << 8, 4);
            if (!set || static_cast<size_t>(end - set) < 4u + set[3] * 2u)
                continue;
            for (uint32_t k = 0; k < set[3]; ++k)
            {
                const uint8_t *sm = entry(d, b, 0x2c, "IECSlpmS", uint32_t(set[4 + k * 2]) | uint32_t(set[5 + k * 2]) << 8, 42);
                if (!sm || velocity < (sm[2] & 127) || velocity > (sm[4] & 127))
                    continue;
                const uint32_t vag = uint32_t(sm[0]) | uint32_t(sm[1]) << 8;
                if (vag >= b.samples.size() || b.samples[vag].rate == 0)
                    continue;
                out.push_back({vag, sm[11], sm[13], sm[16], static_cast<int8_t>(sm[12]),
                               static_cast<uint16_t>(sm[18] | sm[19] << 8), static_cast<uint16_t>(sm[20] | sm[21] << 8)});
            }
        }
        return out;
    }

    // PS-ADPCM: blok 16 byte menjadi 28 sampel
    inline std::vector<int16_t> decode(const uint8_t *p, size_t bytes)
    {
        static const int f[5][2] = {{0, 0}, {60, 0}, {115, -52}, {98, -55}, {122, -60}};
        std::vector<int16_t> out;
        int h1 = 0, h2 = 0;
        for (size_t b = 0; b + 16 <= bytes; b += 16)
        {
            const int shift = p[b] & 15, filter = p[b] >> 4, flags = p[b + 1];
            if (flags == 7 || filter > 4)
                break;
            for (int i = 0; i < 28; ++i)
            {
                const int nib = (p[b + 2 + i / 2] >> ((i & 1) * 4)) & 15;
                int s = static_cast<int16_t>(static_cast<uint16_t>(nib << 12)) >> shift;
                s += (h1 * f[filter][0] + h2 * f[filter][1]) >> 6;
                s = s > 32767 ? 32767 : (s < -32768 ? -32768 : s);
                out.push_back(static_cast<int16_t>(s));
                h2 = h1;
                h1 = s;
            }
            if (flags & 1)
                break;
        }
        return out;
    }
}
