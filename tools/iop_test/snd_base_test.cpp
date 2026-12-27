// Unit test for native IOP/SNDBASE slot state (no Android/PS2 deps).
// g++ -std=c++17 -O2 -Wall -Wextra tools/iop_test/snd_base_test.cpp -o /tmp/snd_base_test && /tmp/snd_base_test
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <vector>
#include "../../recomp/android/host/game/iop_native/snd_base.inc"

static int fails = 0;
#define CHECK(c) do { if (!(c)) { std::printf("FAIL line %d: %s\n", __LINE__, #c); ++fails; } } while (0)

static void putU32(std::vector<uint8_t> &ram, uint32_t addr, uint32_t val)
{
    std::memcpy(ram.data() + addr, &val, 4);
}

int main()
{
    using namespace hl_snd_native;
    std::vector<uint8_t> ram(0x2000000u, 0);
    g_sdr = SdrState{};
    g_snd = SndBaseState{};

    // 1. sdrdrv master volume (0x8010)
    putU32(ram, 0x1004, 0x2A00u);
    CHECK(handleSdrNative(ram.data(), 0x8010u, 0x1000u, 0x2000u, 8u));
    CHECK(g_sdr.masterVol == 0x2A00 && g_sdr.paramCalls == 1u);

    // 2. SNDBASE load bank (0x9212 -> slot 2)
    putU32(ram, 0x3000, 0x00123400u); // headerAddr
    putU32(ram, 0x3004, 0x00002F40u); // headerSize
    putU32(ram, 0x300C, 0x0007CAC0u); // bodySize (matches real SNDDATA.BIN bank 0!)
    CHECK(handleSndBaseNative(ram.data(), 0x9212u, 0x3000u, 0x4000u, 16u));
    CHECK(g_snd.slots[2].loaded && g_snd.slots[2].bodySize == 0x0007CAC0u);
    CHECK(g_snd.slots[2].headerSize == 0x00002F40u);
    uint32_t reply = 0;
    std::memcpy(&reply, ram.data() + 0x4000u, 4);
    CHECK(reply == 0x0007CAC0u);

    // 3. SNDBASE bind header to slot (0x9052 -> slot 2)
    CHECK(handleSndBaseNative(ram.data(), 0x9052u, 0x3000u, 0x4000u, 16u));
    CHECK(g_snd.slots[2].bound && g_snd.slots[2].headerAddr == 0x00123400u);

    // 4. SNDBASE slot 2-byte param (0x00a2 -> slot 2)
    putU32(ram, 0x3010, 0x0000ABCDu);
    CHECK(handleSndBaseNative(ram.data(), 0x00a2u, 0x3010u, 0x4000u, 16u));
    CHECK(g_snd.slots[2].param16 == 0xABCDu);
    CHECK(activeSlotCount(g_snd) == 1u);

    std::printf(fails ? "%d FAILED\n" : "ALL PASS\n", fails);
    return fails != 0;
}
