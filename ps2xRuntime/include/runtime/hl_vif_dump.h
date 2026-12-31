// NSUN5: HL_VIF_DUMP, the VIF1 stream and the GIF that the VIF1/VU1 interpreters make of it, for N vsyncs from a scene
// (src/lib/hl_vif_dump.cpp; the format is in NSUN5's docs/vifdump.md). Off unless start() is called.
#pragma once

#include <atomic>
#include <cstdint>

class PS2Memory;
struct VU1State;

namespace hl_vifdump
{
    // what the start snapshot reads (PS2Runtime, once its VU1 is made)
    void bind(PS2Memory *memory, VU1State *vu1);

    // two files, <base>.vif and <base>.gif, from the next command on the VIF1/GIF thread, for `frames` vsyncs; several at once
    // is fine. From the game thread.
    void start(const char *base, const char *scene, const char *device, uint64_t tick, int frames);

    extern std::atomic<int> g_active; // (sessions open: the hooks below cost one load when it is 0)

    // the hooks, wherever the runtime does each thing
    void vif1Begin(const uint8_t *data, uint32_t size); // PS2Memory::processVIF1Data, before the codes
    void vif1End();
    void gif(int path, const uint8_t *data, uint32_t size, bool directHl); // PS2Memory::submitGifPacket
    void privileged(uint32_t reg, uint64_t value);                      // a GS privileged register write (hl_gs_live)
    void vsync(const uint8_t *privRegs, uint32_t size);                 // hl_gs_live's vsync, in the stream's order

    inline bool active() { return g_active.load(std::memory_order_relaxed) != 0; }
}
