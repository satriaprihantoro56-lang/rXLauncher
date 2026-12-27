#include <cstdio>
#include "../../recomp/android/host/game/iop_native/sndbank.h"
// pakai: bank_test SNDDATA.BIN
int main(int argc, char **argv)
{
    FILE *f = argc > 1 ? std::fopen(argv[1], "rb") : nullptr;
    if (!f) { std::puts("pakai: bank_test SNDDATA.BIN"); return 2; }
    std::vector<uint8_t> d;
    uint8_t buf[65536];
    for (size_t n; (n = std::fread(buf, 1, sizeof buf, f)) > 0;) d.insert(d.end(), buf, buf + n);
    std::fclose(f);
    size_t banks = 0, bad = 0, samples = 0, empty = 0, pcm = 0, programs = 0, tones = 0;
    for (size_t at = 0; at + 0x50 <= d.size(); at += 16)
    {
        if (std::memcmp(&d[at], "IECSsreV", 8) != 0) continue;
        hl_bank::Bank b;
        if (!hl_bank::parse(d.data(), d.size(), at, b)) { ++bad; continue; }
        ++banks;
        const size_t body = at + ((size_t(b.headerSize) + 0x7ff) & ~size_t(0x7ff));
        for (uint32_t prog = 0; prog < 128; ++prog)
        {
            size_t here = 0;
            for (uint32_t note = 0; note < 128; ++note)
                here += hl_bank::resolve(d.data(), b, prog, uint8_t(note), 100).size();
            programs += here != 0;
            tones += here;
        }
        for (const auto &s : b.samples)
        {
            if (!s.bytes) { ++empty; continue; }
            const auto out = hl_bank::decode(&d[body + s.offset], s.bytes);
            ++samples; pcm += out.size();
            if (out.empty()) ++empty;
        }
    }
    // ukuran dari argumen RPC 9210/9400 di log HP
    hl_bank::Bank a, c;
    const bool ok = hl_bank::parse(d.data(), d.size(), 0, a) && a.headerSize == 0x2f40 && a.bodySize == 0x7cac0 &&
                    hl_bank::parse(d.data(), d.size(), 0x80000, c) && c.headerSize == 0x2040 && c.bodySize == 0x63920;
    std::printf("bank=%zu gagal=%zu sampel=%zu kosong=%zu pcm=%zu program=%zu nada=%zu cocok_log=%s\n",
                banks, bad, samples, empty, pcm, programs, tones, ok ? "ya" : "TIDAK");
    return (ok && banks && !bad && programs) ? 0 : 1;
}
