// v1.74 F3 delta-time patch sites for BTL.BIN (base 0x6c6d00).
// Confirmed static divider reads (SLES_556.05 / BTL.BIN):
//   0x105ee0  divider getter (lbu v0, 1(a0) from *(0x617AFC))
//   0x105bb0  stores frame step into *(*(0x617B3C) + 0)
//   0x113e20  subtracts divider from counter
//   0x19ec38  reads gfx+1 directly as float delta multiplier (cvt.s.w f22, f0)
//   0x19f274  reads gfx+1 directly
//   0x703d38  BTL.BIN: computes 5s ring buffer capacity = 250 / divider
//
// Live [fps] capture from TECNO LI7 (Helio G99, nsun5.log.txt, fighter 0xd69a80, 250 samples):
//   Continuous float accumulators / motion channels:
//     +0x1c8 (229/250, avg 1.9127), +0x1cc (231/250, avg 1.9091), +0x1d0 (231/250, avg 1.9221)
//     +0x1ec (224/250, avg 2.2133), +0x1f0 (232/250, avg 2.1956), +0x1f4 (232/250, avg 2.2542)
//     +0x1f8 (170/250, avg 0.3492), +0x030 (167/250, avg 11.8212)
//     +0x2d0 (185/250, avg 11.5107), +0x32c (180/250, avg 12.9760)
//     +0x330 (180/250, avg 13.8164), +0x334 (64/250, avg 13.2506), +0x338 (68/250, avg 2.0079)
//   Counters / phase integers:
//     +0x1c0 (220/250), +0x1c4 (222/250), +0x1e4 (165/250), +0x1e8 (170/250), +0x4c4 (243/250)
namespace
{
    constexpr uint32_t kFpsFloatOffsets[] = {
        0x1c8u, 0x1ccu, 0x1d0u,
        0x1ecu, 0x1f0u, 0x1f4u,
    };
    constexpr std::size_t kFpsFloatCount = sizeof(kFpsFloatOffsets) / sizeof(kFpsFloatOffsets[0]);

    struct FighterDeltaState
    {
        uint32_t addr = 0u;
        float prev[kFpsFloatCount]{};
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
                s.addr = addr;
                s.init = false;
                return s;
            }
        g_deltaStates[0].addr = addr;
        g_deltaStates[0].init = false;
        return g_deltaStates[0];
    }
}

static inline void applyFighterDeltaHooks(uint8_t *rdram, uint32_t fighterAddr, float scale)
{
    if (rdram == nullptr || fighterAddr == 0u || fighterAddr >= 0x1F00000u - 0x500u)
        return;
    if (scale >= 0.99f || scale <= 0.05f)
        return;

    FighterDeltaState &st = stateFor(fighterAddr);
    for (std::size_t i = 0; i < kFpsFloatCount; ++i)
    {
        const uint32_t off = (fighterAddr + kFpsFloatOffsets[i]) & 0x1FFFFFFu;
        float cur = 0.0f;
        std::memcpy(&cur, rdram + off, sizeof(float));
        if (!std::isfinite(cur))
            continue;
        if (!st.init)
        {
            st.prev[i] = cur;
            continue;
        }
        const float delta = cur - st.prev[i];
        // Guard against teleports, KO resets, or animation switches.
        if (std::fabs(delta) > 0.0001f && std::fabs(delta) < 20.0f)
        {
            const float damped = st.prev[i] + delta * scale;
            std::memcpy(rdram + off, &damped, sizeof(float));
            st.prev[i] = damped;
        }
        else
        {
            st.prev[i] = cur;
        }
    }
    st.init = true;
}
