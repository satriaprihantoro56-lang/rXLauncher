#pragma once
// NSUN5 native high-FPS / delta-time module (modeled after God Hand src/fps60/).
// Kept isolated under game/fps60/ so it can be toggled or tuned without affecting other features.
#include <cstdint>

namespace hl_fps60
{
    // True when native 50 Hz battle logic is requested via HL_LOGIC50=1 or HL_FPS60=1 (default: false).
    bool enabled();
    // Delta scale relative to PAL battle base (25 steps/sec -> 1.0f; 50 steps/sec -> 0.5f).
    float stepScale();
    // Per-vsync update hook: writes the gfx+1 divider when enabled in battle overlay (overlay == 1).
    void onVsync(uint8_t *rdram, uint32_t gfxPtr, int overlay, uint64_t tick, uint64_t divFrom, int envDivider);
    // Optional per-fighter tick hook (populated by hooks.inc once HL_FPSPROBE=1 verifies fighter offsets).
    void onFighterTick(uint8_t *rdram, uint32_t fighterAddr, uint64_t tick);
}
