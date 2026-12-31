// make test: ./run.sh test
#include <random>
#include <vector>
#include "ps2recomp/Translators/mmi_translator.h"
#include "ps2recomp/Translators/vu_translator.h"
#include "ps2recomp/code_generator.h"
#include "ps2recomp/instructions.h"
#include "ps2recomp/types.h"

#include <cstdio>
#include <new>
#include <regex>
#include <string>

using namespace ps2recomp;

namespace ps2recomp
{
    std::string CodeGenerator::emitUnhandledInstruction(const Instruction &, const std::string &) { return {}; }
}

static void replace(std::string &s, const std::string &from, const std::string &to)
{
    for (size_t at = s.find(from); at != std::string::npos; at = s.find(from, at + to.size()))
        s.replace(at, from.size(), to);
}


// The differential test's first half: writes one "recompiled" function per random MMI/COP2 word.
int main()
{
    alignas(CodeGenerator) static unsigned char storage[sizeof(CodeGenerator)];
    CodeGenerator &cg = *reinterpret_cast<CodeGenerator *>(storage);
    MmiTranslator mmi(cg);
    VuTranslator vu(cg);
    std::mt19937 rng(12345);
    std::printf("#include \"ps2_runtime_macros.h\"\n#include \"ps2_runtime.h\"\n#include <climits>\n#include <cstring>\n"
                "using Fn = void (*)(uint8_t *, R5900Context *, PS2Runtime *);\n");
    std::vector<uint32_t> words;
    for (int n = 0; n < 60000; ++n)
    {
        const bool isMmi = (n & 1) != 0;
        uint32_t w = (rng() & 0x03FFFFFFu) | ((isMmi ? 0x1Cu : 0x12u) << 26);
        if (!isMmi && (rng() & 3u) != 0u)
            w |= 1u << 25; // mostly macro mode
        if (!isMmi && ((w >> 21) & 31u) < 16u)
            w = (w & ~(31u << 21)) | (((const uint32_t[]){1, 2, 5, 6})[rng() & 3u] << 21);
        Instruction i{};
        i.raw = w;
        i.opcode = w >> 26;
        i.rs = (w >> 21) & 31u; i.rt = (w >> 16) & 31u; i.rd = (w >> 11) & 31u; i.sa = (w >> 6) & 31u; i.function = w & 63u;
        if (!isMmi && i.rs >= 16u)
        {
            // as R5900Decoder::decodeCOP2
            const uint32_t f = i.function >= 0x3C ? (((w >> 6) & 31u) << 2 | (w & 3u)) : i.function;
            i.vectorInfo.vectorField = (w >> 21) & 0xF;
            if (f == VU0_S2_VDIV || f == VU0_S2_VRSQRT || f == VU0_S2_VMTIR || f == VU0_S2_VRINIT || f == VU0_S2_VRXOR)
                i.vectorInfo.fsf = (w >> 21) & 3;
            if (f == VU0_S2_VDIV || f == VU0_S2_VSQRT || f == VU0_S2_VRSQRT)
                i.vectorInfo.ftf = (w >> 23) & 3;
            // VI registers above 15 do not exist
            if (std::regex_search(vu.translate(i), std::regex("vi\\[(1[6-9]|2\\d|3[01])\\]")))
                continue;
        }
        std::string body = isMmi ? mmi.translate(i) : vu.translate(i);
        if (body.empty())
            continue;
        body = std::regex_replace(body, std::regex("//[^\n]*"), "");
        std::printf("static void f%zu(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime) { (void)rdram; (void)runtime; %s }\n",
                    words.size(), body.c_str());
        words.push_back(w);
    }
    std::printf("extern const unsigned kCount = %zu;\nextern const uint32_t kWords[] = {", words.size());
    for (uint32_t w : words) std::printf("%uu,", w);
    std::printf("};\nextern const Fn kFns[] = {");
    for (size_t k = 0; k < words.size(); ++k) std::printf("f%zu,", k);
    std::printf("};\n");
    std::fprintf(stderr, "%zu words\n", words.size());
}
