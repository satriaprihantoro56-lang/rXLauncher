#pragma once
#include <cstdint>

// Fight at the game's full logic rate (50 pictures a second on PAL). Experimental, HL_FPS60=1 in hl_env.txt.
// Stage 1: the game's own frame divider only, no memory is scaled. Falls back when the phone cannot keep up.
namespace hl_fps60
{
    bool enabled();
    void installHooks(::PS2Runtime *runtime);
    void onVsync(uint8_t *rdram, uint32_t gfxPtr, int overlay, uint64_t tick, uint64_t divFrom, int envDivider);
    void onFighterTick(uint8_t *rdram, uint32_t fighterAddr, uint64_t tick);
}
