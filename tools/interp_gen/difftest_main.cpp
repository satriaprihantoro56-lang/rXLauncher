// The second half: runs every word both ways from the same random state and compares registers and memory.
#include <sstream> // before the define: libstdc++ rejects it
#define private public // the test points the fake runtime at its own VU0 memory
#include "ps2_runtime_macros.h"
#include "ps2_runtime.h"
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <random>
#include <vector>

using Fn = void (*)(uint8_t *, R5900Context *, PS2Runtime *);
extern const unsigned kCount;
extern const uint32_t kWords[];
extern const Fn kFns[];
bool hlInterpSimd(uint32_t w, bool dry, uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime);

static uint32_t g_micro;
void hl_float_note(HlFloatEvent, void const *) {}
void PS2Runtime::Store32(uint8_t *ram, R5900Context *, uint32_t a, uint32_t v) { std::memcpy(ram + (a & PS2_RAM_MASK), &v, 4); }
void PS2Runtime::executeVU0Microprogram(uint8_t *, R5900Context *, uint32_t a) { g_micro = a + 1; }
void PS2Runtime::vu0StartMicroProgram(uint8_t *, R5900Context *, uint32_t a) { g_micro = a + 2; }

int main()
{
    std::mt19937 rng(999);
    std::vector<uint8_t> memA(PS2_RAM_SIZE), memB(PS2_RAM_SIZE), vuA(0x4000), vuB(0x4000);
    alignas(16) static unsigned char start[sizeof(R5900Context)], a[sizeof(R5900Context)], b[sizeof(R5900Context)], rt[sizeof(PS2Runtime)];
    PS2Runtime *runtime = reinterpret_cast<PS2Runtime *>(rt);
    unsigned failed = 0, ran = 0;
    for (unsigned k = 0; k < kCount; ++k)
    {
        for (int round = 0; round < 4; ++round)
        {
            for (size_t i = 0; i < sizeof(start); i += 4)
            {
                uint32_t v = rng();
                if ((rng() & 7u) == 0u) v = (rng() & 1u) ? 0u : 0xFFFFFFFFu; // zeros and -1 reach the divide paths
                std::memcpy(start + i, &v, sizeof(start) - i < 4 ? sizeof(start) - i : 4);
            }
            R5900Context *s = reinterpret_cast<R5900Context *>(start);
            s->r[0] = _mm_setzero_si128();
            s->vu0_vf[0] = _mm_set_ps(1.0f, 0.0f, 0.0f, 0.0f);
            s->vi[0] = 0;
            for (size_t i = 0; i < 0x50000; i += 4) { uint32_t v = rng(); std::memcpy(&memA[i], &v, 4); }
            std::memcpy(memB.data(), memA.data(), 0x50000);
            for (auto &x : vuA) x = static_cast<uint8_t>(rng());
            vuB = vuA;
            std::memcpy(a, start, sizeof(start));
            std::memcpy(b, start, sizeof(start));
            R5900Context *ca = reinterpret_cast<R5900Context *>(a), *cb = reinterpret_cast<R5900Context *>(b);
            g_micro = 0;
            runtime->memory().m_vu0Data = vuA.data();
            kFns[k](memA.data(), ca, runtime);
            const uint32_t microA = g_micro;
            g_micro = 0;
            runtime->memory().m_vu0Data = vuB.data();
            const bool covered = hlInterpSimd(kWords[k], false, memB.data(), cb, runtime);
            ca->vu0_vf[0] = _mm_set_ps(1.0f, 0.0f, 0.0f, 0.0f);
            cb->vu0_vf[0] = ca->vu0_vf[0];
            if ((kWords[k] >> 26) == 0x12 && ((kWords[k] >> 25) & 1))
                ca->vi[0] = cb->vi[0] = 0;
            ++ran;
            if (!covered || microA != g_micro || std::memcmp(a, b, sizeof(a)) != 0 || std::memcmp(memA.data(), memB.data(), 0x50000) != 0 || vuA != vuB)
            {
                if (++failed <= 15)
                    std::printf("DIFF word 0x%08x covered=%d op=0x%x rs=%u fn=0x%x sa=%u\n", kWords[k], covered, kWords[k] >> 26,
                                (kWords[k] >> 21) & 31u, kWords[k] & 63u, (kWords[k] >> 6) & 31u);
                break;
            }
        }
    }
    std::printf("%u words, %u runs, %u words differ\n", kCount, ran, failed);
    return failed != 0;
}
