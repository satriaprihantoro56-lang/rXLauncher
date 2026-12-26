#include "stubs.h"
#include <chrono>
#include <random>
#include SRC
// usage: test <code.bin> <cases> <seed> <mode: run|interp|bench> entries...
int main(int argc, char **argv)
{
    static uint8_t code[16384], data[16384];
    FILE *f = std::fopen(argv[1], "rb"); if (!std::fread(code, 1, sizeof code, f)) return 1; std::fclose(f);
    const int cases = atoi(argv[2]); const std::string mode = argv[4];
    std::vector<uint32_t> entries; for (int i = 5; i < argc; ++i) entries.push_back(atoi(argv[i]));
    std::mt19937 rng(atoi(argv[3]));
    hl_nvu1::g_vu1Code = code;
    auto *mem = (PS2Memory *)calloc(1, sizeof(PS2Memory)); auto *gs = (GS *)calloc(1, sizeof(GS));
    auto vu = std::make_unique<VU1Interpreter>();
    std::vector<uint8_t> kicks;
    vu->m_fastOff = mode == "interp";
    auto word = [&]() -> uint32_t {
        uint32_t r = rng();
        if (rng() % 200 == 0) return r;                                      // anything: Inf, NaN, denormals
        return ((110u + r % 35u) << 23) | (r & 0x807F0000u) | ((r >> 8) % 24u); // a plain float, small low half
    };
    double seconds = 0; long ended = 0;
    for (int n = 0; n < cases; ++n)
    {
        vu->reset(); vu->m_kickCapture = &kicks; vu->m_kickDry = true; kicks.clear();
        for (int i = 0; i < 16384; i += 4) { uint32_t w = word(); memcpy(data + i, &w, 4); }
        for (auto &r : vu->m_state.vf) for (float &v : r) { uint32_t w = word(); memcpy(&v, &w, 4); }
        for (float &v : vu->m_state.acc) { uint32_t w = word(); memcpy(&v, &w, 4); }
        for (int i = 1; i < 16; ++i) vu->m_state.vi[i] = rng() % 200;
        vu->m_state.vf[0][0] = vu->m_state.vf[0][1] = vu->m_state.vf[0][2] = 0; vu->m_state.vf[0][3] = 1;
        uint32_t e = entries[rng() % entries.size()], top = rng() % 1024, itop = rng() % 1024;
        auto t0 = std::chrono::steady_clock::now();
        vu->execute(code, 16384, data, 16384, *gs, mem, e, top, itop, 65536);
        seconds += std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
        if (mode == "bench") continue;
        uint64_t h = 1469598103934665603ull;
        auto add = [&](const void *p, size_t len) { for (size_t i = 0; i < len; ++i) h = (h ^ ((const uint8_t *)p)[i]) * 1099511628211ull; };
        VU1State &s = vu->m_state;
        add(s.vf, sizeof s.vf); add(s.vi, sizeof s.vi);
        printf("%d e%u vf %016llx", n, e, (unsigned long long)h);
        h = 0; add(data, 16384); printf(" data %016llx", (unsigned long long)h);
        h = 0; add(kicks.data(), kicks.size()); printf(" kick %zu %016llx", kicks.size(), (unsigned long long)h);
        if (mode == "run") { h = 0; add(s.acc, sizeof s.acc); printf(" acc %016llx q %a p %a mac %x st %x pc %x cyc %llu", (unsigned long long)h, s.q, s.p, s.mac, s.status, s.pc, (unsigned long long)vu->m_cycle); }
        printf("\n");
    }
    int native = 0, blocks = 0;
    if (vu->m_fastImage)
        for (uint32_t p = 0; p < 2048; ++p)
        {
            int i = vu->m_fastImage->entry[p]; if (i < 0) continue; ++blocks;
            int k = 0; while (g_labels[k] != vu->m_fastImage->ops[i].label) ++k;
            native += k >= (int)kKinds;
        }
    fprintf(stderr, "%s: %.3f s, native blocks %d/%d\n", mode.c_str(), seconds, native, blocks);
}
