#pragma once
#include <cstdint>

class PS2Runtime;

// Native 50/60 FPS logic module for NSUN5 (God Hand-style C++ hook pattern).
// Zero ISO edits required; hooks live in game/fps60/hooks.inc and game/fps60/fps60.inc.
namespace hl_fps60
{
    // 0 = 25 Asli (PAL default), 1 = 50 Native, 2 = 60 Native
    int mode();
    bool enabled();
    float stepScale();
    int64_t vblankUs();
    void installHooks(PS2Runtime *runtime);
    void onVsync(uint8_t *rdram, uint32_t gfxPtr, int overlay, uint64_t tick, uint64_t divFrom, int envDivider);
    void onFighterTick(uint8_t *rdram, uint32_t fighterAddr, uint64_t tick);
}
