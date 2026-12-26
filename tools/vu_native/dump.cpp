#include "stubs.h"
#include "ps2_vu_fast.cpp"
int main(int argc, char **argv)
{
    static uint8_t code[16384];
    FILE *f = std::fopen(argv[1], "rb"); if (!std::fread(code, 1, sizeof code, f)) return 1; std::fclose(f);
    hl_nvu1::g_vu1Code = code;
    auto *mem = (PS2Memory *)calloc(1, sizeof(PS2Memory));
    auto *gs = (GS *)calloc(1, sizeof(GS));
    static uint8_t data[16384];
    auto vu = std::make_unique<VU1Interpreter>();
    vu->reset();
    vu->fastExecute(code, sizeof code, data, sizeof data, *gs, mem, 1); // builds the image and labels
    auto &img = *vu->m_fastImage;
    for (int i = 2; i < argc; ++i)
    {
        uint32_t p = strtoul(argv[i], 0, 0) / 8;
        if (img.entry[p] < 0) vu->fastTranslate(img, p);
    }
    std::printf("image %016llx status %d sticky %d\n", (unsigned long long)codeHash(code, sizeof code), img.statusLive, img.stickyLive);
    int total = 0;
    for (uint32_t p = 0; p < img.pairs; ++p)
    {
        if (img.entry[p] < 0) continue;
        std::printf("block %u\n", p);
        for (size_t i = img.entry[p];; ++i)
        {
            const FOp &o = img.ops[i];
            int k = 0; while (k < kKinds && g_labels[k] != o.label) ++k;
            std::printf("op %d %u %u %u %u %d %u %d\n", k, o.a, o.b, o.c, o.d, o.imm, o.off, o.x);
            ++total;
            if (k == kEnd || k == kEndProgram || k == kToInterpreter) break;
        }
    }
    std::fprintf(stderr, "ops %d, kOpm=%d kKinds=%d\n", total, (int)kOpm, (int)kKinds);
}
