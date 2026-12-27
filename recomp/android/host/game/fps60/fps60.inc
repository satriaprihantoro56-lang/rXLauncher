// Implementation of game/fps60/ (included by hl_game.cpp so build.yml cache stays untouched).
#include "game/fps60/fps60.h"

namespace hl_fps60
{
    namespace
    {
#include "game/fps60/hooks.inc"
        float g_scale = 1.0f;
    }

    bool enabled()
    {
        static const bool s_on = (std::getenv("HL_LOGIC50") != nullptr && std::atoi(std::getenv("HL_LOGIC50")) != 0) ||
                                 (std::getenv("HL_FPS60") != nullptr && std::atoi(std::getenv("HL_FPS60")) != 0);
        return s_on;
    }

    float stepScale()
    {
        return g_scale;
    }

    void onVsync(uint8_t *rdram, uint32_t gfxPtr, int overlay, uint64_t tick, uint64_t divFrom, int envDivider)
    {
        if (rdram == nullptr || gfxPtr == 0u || tick < divFrom)
            return;
        if (enabled() && overlay == 1)
        {
            rdram[(gfxPtr + 1u) & 0x1FFFFFFu] = 1u;
            g_scale = 0.5f; // 25 Hz baseline -> 50 Hz native step
        }
        else if (envDivider > 0)
        {
            rdram[(gfxPtr + 1u) & 0x1FFFFFFu] = static_cast<uint8_t>(envDivider);
            g_scale = (envDivider == 1) ? 0.5f : 1.0f;
        }
        else
        {
            g_scale = 1.0f;
        }
    }

    void onFighterTick(uint8_t *rdram, uint32_t fighterAddr, uint64_t /*tick*/)
    {
        if (!enabled() || rdram == nullptr || fighterAddr == 0u)
            return;
        applyFighterDeltaHooks(rdram, fighterAddr, g_scale);
    }
}
