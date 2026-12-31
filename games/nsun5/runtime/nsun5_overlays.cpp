#include "ps2_runtime.h"
#include "runtime/ps2_memory.h"
#include "runtime/hl_base_sig.h"

#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <iostream>
#include <string>
#include <unordered_set>
#include <vector>

void hlInterpRun(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime);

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
        // a mod may have changed the very bytes of the signature: the MWo3 header in front of the code still names it
        if (g_hlCodePatched && o.addr >= 0x40u)
        {
            const uint8_t *header = rdram + ((o.addr - 0x40u) & 0x1FFFFFFu);
            uint32_t id = 0;
            std::memcpy(&id, header + 4, 4);
            if (std::memcmp(header, "MWo3", 4) == 0)
                return id == o.id;
        }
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

    // Code mod: which slots of a resident overlay differ from the original code (runtime/hl_base_sig.h).
    struct Changed
    {
        const Nsun5Overlay *overlay = nullptr;
        std::vector<uint8_t> slot;
    };
    Changed g_changed[kResidentSlots];

    void findChanged(const uint8_t *rdram, const Nsun5Overlay &o, Changed &out)
    {
        out.overlay = &o;
        out.slot.assign(*o.tableSlots, 0u);
        const HlBaseSig *sig = nullptr;
        for (size_t i = 0; i < g_hlBaseSigCount; ++i)
            if (std::strcmp(g_hlBaseSig[i].name, o.name) == 0)
                sig = &g_hlBaseSig[i];
        if (sig == nullptr)
        {
            std::cerr << "[interp] mod code: no fingerprint for overlay " << o.name << std::endl;
            return;
        }
        std::unordered_set<PS2Runtime::RecompiledFunction> changed;
        PS2Runtime::RecompiledFunction owner = nullptr;
        for (uint32_t i = 0; i < *o.tableSlots; ++i)
        {
            if (o.table[i] != nullptr)
                owner = o.table[i];
            const uint32_t address = *o.tableBase + i * 4u;
            if (owner == nullptr || address < o.addr)
                continue;
            const uint32_t at = (address - sig->addr) & ~7u;
            if (address >= sig->addr && at < sig->bytes && hlBlockHash(rdram + ((sig->addr + at) & 0x1FFFFFFu)) != sig->hash[at / 8u])
                changed.insert(owner);
        }
        for (uint32_t i = 0; i < *o.tableSlots; ++i)
            out.slot[i] = o.table[i] != nullptr && changed.count(o.table[i]) != 0;
        std::cerr << "[interp] mod code: " << changed.size() << " functions of overlay " << o.name << " interpreted" << std::endl;
    }

    PS2Runtime::RecompiledFunction pick(const uint8_t *rdram, int c, const Nsun5Overlay &o, uint32_t address, bool fresh)
    {
        PS2Runtime::RecompiledFunction fn = lookupIn(o, address);
        if (!g_hlCodePatched)
            return fn;
        if (fresh || g_changed[c].overlay != &o)
            findChanged(rdram, o, g_changed[c]);
        if (fn == nullptr || g_changed[c].slot[(address - *o.tableBase) >> 2] != 0u)
            return &hlInterpRun;
        return fn;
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
                return pick(rdram, c, *g_resident[c], address, false);
            }
            if (resident(rdram, o))
            {
                const bool fresh = g_resident[c] != &o;
                if (fresh)
                {
                    std::cerr << "[nsun5] overlay " << o.name << " (id " << o.id << ") resident at 0x" << std::hex << o.addr << std::dec << std::endl;
                }
                g_resident[c] = &o;
                return pick(rdram, c, o, address, fresh);
            }
        }
        // code a mod added (its own segment or file) has no recompiled function anywhere
        if (g_hlCodePatched && (address & 3u) == 0u && address >= 0x100000u && address < 0x2000000u)
            return &hlInterpRun;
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
