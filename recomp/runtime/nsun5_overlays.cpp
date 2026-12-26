#include "ps2_runtime.h"
#include "runtime/ps2_memory.h"

#include <cstdint>
#include <cstring>
#include <iostream>

struct SigWindow
{
    uint32_t offset;
    uint8_t bytes[32];
};

struct Nsun5Overlay
{
    const char *name;
    uint32_t id;
    uint32_t addr;
    uint32_t codeSize;
    PS2Runtime::RecompiledFunction *table;
    const uint32_t *tableBase;
    const uint32_t *tableSlots;
    SigWindow sig[3];
    int sigCount;
};

#include "nsun5_overlay_list.inc"

namespace
{
    constexpr size_t kOverlayCount = sizeof(kOverlays) / sizeof(kOverlays[0]);
    constexpr int kResidentSlots = 16;
    const Nsun5Overlay *g_resident[kResidentSlots] = {};
    uint32_t g_residentAddr[kResidentSlots] = {};

    bool resident(const uint8_t *rdram, const Nsun5Overlay &o)
    {
        if (o.sigCount <= 0)
            return false;
        for (int i = 0; i < o.sigCount; ++i)
        {
            const uint32_t at = (o.addr + o.sig[i].offset) & 0x1FFFFFFu;
            if (std::memcmp(rdram + at, o.sig[i].bytes, sizeof(o.sig[i].bytes)) != 0)
            {
                return false;
            }
        }
        return true;
    }

    PS2Runtime::RecompiledFunction lookupIn(const Nsun5Overlay &o, uint32_t address)
    {
        if (address < *o.tableBase || (address & 3u) != 0u)
        {
            return nullptr;
        }
        const uint32_t slot = (address - *o.tableBase) >> 2;
        return slot < *o.tableSlots ? o.table[slot] : nullptr;
    }

    int cacheIndex(uint32_t addr)
    {
        for (int i = 0; i < kResidentSlots; ++i)
        {
            if (g_residentAddr[i] == addr || g_residentAddr[i] == 0u)
            {
                g_residentAddr[i] = addr;
                return i;
            }
        }
        return 0;
    }

    PS2Runtime::RecompiledFunction resolve(PS2Runtime *runtime, uint32_t address)
    {
        address &= 0x1FFFFFFFu;
        const uint8_t *rdram = runtime->memory().getRDRAM();
        for (size_t i = 0; i < kOverlayCount; ++i)
        {
            const Nsun5Overlay &o = kOverlays[i];
            if (address < o.addr || address >= o.addr + o.codeSize)
            {
                continue;
            }
            const int c = cacheIndex(o.addr);
            if (g_resident[c] != nullptr && address >= g_resident[c]->addr && address < g_resident[c]->addr + g_resident[c]->codeSize &&
                resident(rdram, *g_resident[c]))
            {
                return lookupIn(*g_resident[c], address);
            }
            if (resident(rdram, o))
            {
                if (g_resident[c] != &o)
                {
                    std::cerr << "[nsun5] overlay " << o.name << " (id " << o.id << ") resident at 0x" << std::hex << o.addr << std::dec << std::endl;
                }
                g_resident[c] = &o;
                return lookupIn(o, address);
            }
        }
        static uint32_t s_lastMiss = 0u;
        if (address >= 0x6C6D00u && address < 0x8F3D00u && address != s_lastMiss)
        {
            s_lastMiss = address;
            const uint8_t *hdr = rdram + (0x6C6D00u & 0x1FFFFFFu);
            const uint32_t rawId = (std::memcmp(hdr, "MWo3", 4) == 0) ? *reinterpret_cast<const uint32_t *>(hdr + 4) : 0u;
            std::cerr << "[nsun5] overlay miss addr=0x" << std::hex << address << std::dec << " rawId=" << rawId << std::endl;
        }
        return nullptr;
    }

    struct Install
    {
        Install() { g_ps2OverlayResolver = &resolve; }
    } install;
}
