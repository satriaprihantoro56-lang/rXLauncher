#include "stubs.h"
#include "ps2_vu_fast.cpp"
// usage: dump <code.bin>... : every block reachable from address 0 (and after each branch / E-bit) of each program
int main(int argc, char **argv)
{
    for (int f = 1; f < argc; ++f)
    {
        static uint8_t code[16384], data[16384];
        FILE *in = std::fopen(argv[f], "rb"); if (!in || !std::fread(code, 1, sizeof code, in)) return 1; std::fclose(in);
        hl_nvu1::g_vu1Code = code;
        auto *mem = (PS2Memory *)calloc(1, sizeof(PS2Memory)); auto *gs = (GS *)calloc(1, sizeof(GS));
        auto vu = std::make_unique<VU1Interpreter>();
        vu->reset();
        vu->fastExecute(code, sizeof code, data, sizeof data, *gs, mem, 1);
        auto &img = *vu->m_fastImage;
        std::vector<uint32_t> work{0u}; { uint32_t a; memcpy(&a, code + 16, 4); if (!a) work.push_back(768u); }
        for (uint32_t p = 0; p < 2048; ++p) // starts after an E-bit pair or a branch, and branch targets
        {
            uint32_t lo, up; memcpy(&lo, code + p * 8, 4); memcpy(&up, code + p * 8 + 4, 4);
            if (!lo && !up) continue;
            const uint32_t op = lo >> 25;
            if (up & 0x40000000u) work.push_back(p + 2);
            if (!(up & 0x80000000u) && op >= 0x20 && op <= 0x2F)
            {
                work.push_back(p + 2);
                int32_t imm = static_cast<int32_t>(lo << 21) >> 21;
                work.push_back((p + 1 + imm) & 2047);
            }
        }
        std::vector<char> seen(2048, 0);
        while (!work.empty())
        {
            const uint32_t p = work.back() & 2047; work.pop_back();
            if (seen[p]) continue;
            seen[p] = 1;
            uint32_t lo, up; memcpy(&lo, code + p * 8, 4); memcpy(&up, code + p * 8 + 4, 4);
            if (!lo && !up) continue;
            if (img.entry[p] < 0) vu->fastTranslate(img, p);
            std::printf("block %u\n", p);
            for (size_t i = img.entry[p];; ++i)
            {
                const FOp &o = img.ops[i];
                int k = 0; while (k < kKinds && g_labels[k] != o.label) ++k;
                std::printf("op %d %u %u %u %u %d %u %d\n", k, o.a, o.b, o.c, o.d, o.imm, o.off, o.x);
                if (k == kEnd) work.push_back(o.x);
                if (k == kEnd || k == kEndProgram || k == kToInterpreter) break;
            }
        }
    }
}
