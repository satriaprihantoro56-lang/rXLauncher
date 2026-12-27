#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <vector>
#include "../../recomp/android/host/game/iop_native/snd_base.inc"
int main()
{
    std::vector<uint8_t> ram(0x2000000);
    const uint32_t args[4] = {0x16e080, 0, 0x2f40, 0x7cac0};
    std::memcpy(&ram[0x1000], args, sizeof args);
    hl_snd_native::handleSndBaseNative(ram.data(), 0x9210, 0x1000, 0x2000, 64);
    uint32_t reply;
    std::memcpy(&reply, &ram[0x2000], 4);
    hl_snd_native::handleSndBaseNative(ram.data(), 0x9053, 0x1000, 0x2000, 64);
    const bool ok = reply == 0x7cac0 && hl_snd_native::g_snd.cmdCounts[6] == 2;
    std::puts(ok ? "snd_test OK" : "snd_test GAGAL");
    return ok ? 0 : 1;
}
