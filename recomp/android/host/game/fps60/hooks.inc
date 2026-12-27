// v1.74/v1.75 F3+F4 native delta-time hooks for BTL.BIN (base 0x6c6d00).
// Confirmed static divider reads (SLES_556.05 / BTL.BIN):
//   0x105ee0  divider getter (lbu v0, 1(a0) from *(0x617AFC)) -- hooked via C++ in fps60.inc
//   0x105bb0  stores frame step into *(*(0x617B3C) + 0)
//   0x113e20  subtracts divider from counter
//   0x19ec38  reads gfx+1 directly as float delta multiplier (cvt.s.w f22, f0)
//   0x19f274  reads gfx+1 directly
//   0x703d38  BTL.BIN: computes 5s ring buffer capacity = 250 / divider
//
// Live [fps] capture from TECNO LI7 (Helio G99, nsun5.log.txt, fighter 0xd69a80, 250 samples):
//   All 13 continuous float motion/jump/gravity/animation channels:
//     +0x1c8, +0x1cc, +0x1d0, +0x1ec, +0x1f0, +0x1f4,
//     +0x1f8, +0x030, +0x2d0, +0x32c, +0x330, +0x334, +0x338
//   All 5 integer phase/hitstun/cooldown/timer counters:
//     +0x1c0, +0x1c4, +0x1e4, +0x1e8, +0x4c4
namespace
{
    constexpr uint32_t kFpsFloatOffsets[] = {
        0x1c8u, 0x1ccu, 0x1d0u,
        0x1ecu, 0x1f0u, 0x1f4u,
        0x1f8u, 0x030u, 0x2d0u,
        0x32cu, 0x330u, 0x334u, 0x338u,
    };
    constexpr std::size_t kFpsFloatCount = sizeof(kFpsFloatOffsets) / sizeof(kFpsFloatOffsets[0]);

    constexpr uint32_t kFpsIntOffsets[] = {
        0x1c0u, 0x1c4u, 0x1e4u, 0x1e8u, 0x4c4u,
    };
    constexpr std::size_t kFpsIntCount = sizeof(kFpsIntOffsets) / sizeof(kFpsIntOffsets[0]);

    struct FighterDeltaState
    {
        uint32_t addr = 0u;
        float prevFloat[kFpsFloatCount]{};
        int32_t prevInt[kFpsIntCount]{};
        float fracInt[kFpsIntCount]{};
        bool init = false;
    };

    FighterDeltaState g_deltaStates[4]{};

    FighterDeltaState &stateFor(uint32_t addr)
    {
        for (auto &s : g_deltaStates)
            if (s.addr == addr)
                return s;
        for (auto &s : g_deltaStates)
            if (s.addr == 0u)
            {
                s = FighterDeltaState{};
                s.addr = addr;
                return s;
            }
        g_deltaStates[0] = FighterDeltaState{};
        g_deltaStates[0].addr = addr;
        return g_deltaStates[0];
    }
}

static inline void applyFighterDeltaHooks(uint8_t *rdram, uint32_t fighterAddr, float scale)
{
    if (rdram == nullptr || fighterAddr == 0u || fighterAddr >= 0x1F00000u - 0x600u)
        return;
    if (scale >= 0.99f || scale <= 0.05f)
        return;

    FighterDeltaState &st = stateFor(fighterAddr);

    // 1. Scale continuous float channels (velocity, position delta, jump/gravity, anim blend).
    for (std::size_t i = 0; i < kFpsFloatCount; ++i)
    {
        const uint32_t off = (fighterAddr + kFpsFloatOffsets[i]) & 0x1FFFFFFu;
        float cur = 0.0f;
        std::memcpy(&cur, rdram + off, sizeof(float));
        if (!std::isfinite(cur))
            continue;
        if (!st.init)
        {
            st.prevFloat[i] = cur;
            continue;
        }
        const float delta = cur - st.prevFloat[i];
        // Guard against teleports, KO resets, or animation clip switches.
        if (std::fabs(delta) > 0.0001f && std::fabs(delta) < 25.0f)
        {
            const float damped = st.prevFloat[i] + delta * scale;
            std::memcpy(rdram + off, &damped, sizeof(float));
            st.prevFloat[i] = damped;
        }
        else
        {
            st.prevFloat[i] = cur;
        }
    }

    // 2. Fractional accumulator scaling for integer counters (phase, hitstun, cooldown, timers).
    // Only damps small per-tick steps (|delta| <= 4) so large resets/state jumps pass untouched.
    for (std::size_t i = 0; i < kFpsIntCount; ++i)
    {
        const uint32_t off = (fighterAddr + kFpsIntOffsets[i]) & 0x1FFFFFFu;
        int32_t cur = 0;
        std::memcpy(&cur, rdram + off, sizeof(int32_t));
        if (!st.init)
        {
            st.prevInt[i] = cur;
            st.fracInt[i] = 0.0f;
            continue;
        }
        const int32_t delta = cur - st.prevInt[i];
        if (delta != 0 && delta >= -4 && delta <= 4)
        {
            st.fracInt[i] += static_cast<float>(delta) * scale;
            const int32_t emit = static_cast<int32_t>(st.fracInt[i]);
            st.fracInt[i] -= static_cast<float>(emit);
            const int32_t damped = st.prevInt[i] + emit;
            std::memcpy(rdram + off, &damped, sizeof(int32_t));
            st.prevInt[i] = damped;
        }
        else
        {
            st.prevInt[i] = cur;
            if (delta != 0)
                st.fracInt[i] = 0.0f;
        }
    }

    st.init = true;
}
