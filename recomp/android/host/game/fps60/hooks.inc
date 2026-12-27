// F3 delta-time patch sites for BTL.BIN (base 0x6c6d00).
// Confirmed static divider reads (SLES_556.05 / BTL.BIN):
//   0x105ee0  divider getter (lbu v0, 1(a0) from *(0x617AFC))
//   0x105bb0  stores frame step into *(*(0x617B3C) + 0)
//   0x113e20  subtracts divider from counter
//   0x19ec38  reads gfx+1 directly as float delta multiplier (cvt.s.w f22, f0)
//   0x19f274  reads gfx+1 directly
//   0x703d38  BTL.BIN: computes 5s ring buffer capacity = 250 / divider
//
// Runtime fighter field hooks will be plugged in here once HL_FPSPROBE=1 captures fight offsets.
static inline void applyFighterDeltaHooks(uint8_t * /*rdram*/, uint32_t /*fighterAddr*/, float /*scale*/)
{
    // Intentionally empty until HL_FPSPROBE=1 confirms exact motion/animation accumulator offsets.
}
