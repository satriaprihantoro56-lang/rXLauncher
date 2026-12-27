// Implementation of game/fps60/ (included by hl_game.cpp so build.yml cache stays untouched).
#include "game/fps60/fps60.h"

namespace hl_fps60
{
    namespace
    {
#include "game/fps60/hooks.inc"
        float g_scale = 1.0f;
        int g_mode = -1;
        ::PS2Runtime::RecompiledFunction g_divGetterOrig = nullptr;
        ::PS2Runtime::RecompiledFunction g_frameStepOrig = nullptr;
        ::PS2Runtime::RecompiledFunction g_counterSubOrig = nullptr;

        int readConfigFps60()
        {
            static const char *paths[] = {
                "/sdcard/Android/data/nsun5.port/files/nsun5_config.txt",
                "nsun5_config.txt",
            };
            for (const char *path : paths)
            {
                FILE *f = std::fopen(path, "r");
                if (!f)
                    continue;
                char line[128];
                while (std::fgets(line, sizeof(line), f))
                {
                    if (std::strncmp(line, "dr_fps60=", 9) == 0)
                    {
                        const int v = std::atoi(line + 9);
                        std::fclose(f);
                        return (v == 1 || v == 2) ? v : 0;
                    }
                }
                std::fclose(f);
            }
            return 0;
        }

        // God Hand-style C++ hook on SLES_556.05 divider getter (0x105EE0).
        // Returns 1 frame-step per vsync when native 50/60 Hz logic is enabled in battle.
        void dividerGetterHook(uint8_t *rdram, R5900Context *ctx, ::PS2Runtime *runtime)
        {
            if (g_divGetterOrig != nullptr)
                g_divGetterOrig(rdram, ctx, runtime);
            if (enabled() && hl_game::overlay() == 1)
                SET_GPR_U32(ctx, 2, 1u);
        }

        void frameStepHook(uint8_t *rdram, R5900Context *ctx, ::PS2Runtime *runtime)
        {
            if (g_frameStepOrig != nullptr)
                g_frameStepOrig(rdram, ctx, runtime);
        }

        // Scales integer countdown subtractions (round timer, hitstun, cooldown) when 50/60 Hz logic is active.
        void counterSubHook(uint8_t *rdram, R5900Context *ctx, ::PS2Runtime *runtime)
        {
            if (enabled() && hl_game::overlay() == 1)
            {
                const uint32_t step = GPR_U32(ctx, 5);
                if (step > 1u && step <= 4u)
                {
                    const uint32_t scaled = static_cast<uint32_t>(std::max(1, static_cast<int>(std::lround(step * g_scale))));
                    SET_GPR_U32(ctx, 5, scaled);
                }
            }
            if (g_counterSubOrig != nullptr)
                g_counterSubOrig(rdram, ctx, runtime);
        }
    }

    int mode()
    {
        if (g_mode >= 0)
            return g_mode;
        if (const char *e = std::getenv("HL_FPS60"))
            g_mode = (std::atoi(e) != 0) ? 2 : 0;
        else if (const char *e2 = std::getenv("HL_LOGIC50"))
            g_mode = (std::atoi(e2) != 0) ? 1 : 0;
        else
            g_mode = readConfigFps60();
        return g_mode;
    }

    bool enabled()
    {
        return mode() != 0;
    }

    float stepScale()
    {
        return g_scale;
    }

    int64_t vblankUs()
    {
        return (mode() == 2) ? 16666 : 20000;
    }

    void installHooks(::PS2Runtime *runtime)
    {
        if (runtime == nullptr)
            return;
        if (g_divGetterOrig == nullptr)
        {
            g_divGetterOrig = runtime->lookupFunction(0x105EE0u);
            if (g_divGetterOrig != nullptr)
            {
                runtime->registerFunction(0x105EE0u, dividerGetterHook);
                std::fprintf(stderr, "[fps60] hooked divider getter 0x105EE0 (mode=%d, vblank=%lld us)\n",
                             mode(), static_cast<long long>(vblankUs()));
            }
        }
        if (g_frameStepOrig == nullptr)
        {
            g_frameStepOrig = runtime->lookupFunction(0x105BB0u);
            if (g_frameStepOrig != nullptr)
                runtime->registerFunction(0x105BB0u, frameStepHook);
        }
        if (g_counterSubOrig == nullptr)
        {
            g_counterSubOrig = runtime->lookupFunction(0x113E20u);
            if (g_counterSubOrig != nullptr)
                runtime->registerFunction(0x113E20u, counterSubHook);
        }
    }

    void onVsync(uint8_t *rdram, uint32_t gfxPtr, int overlay, uint64_t tick, uint64_t divFrom, int envDivider)
    {
        if (rdram == nullptr || gfxPtr == 0u || tick < divFrom)
            return;
        const int m = mode();
        if (m != 0 && overlay == 1)
        {
            rdram[(gfxPtr + 1u) & 0x1FFFFFFu] = 1u;
            g_scale = (m == 2) ? (25.0f / 60.0f) : 0.5f;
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
