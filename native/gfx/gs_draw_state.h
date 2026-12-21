#pragma once
// Tahap 3: the general mapping from GS registers (ALPHA, TEST, ZBUF, FRAME) to what a Vulkan/GLES pipeline needs, with no
// fight-specific buffer addresses. classify() in hl_native.cpp knows three blend modes and a few fixed buffers; a menu, the HUD
// outside a fight or the campaign need all of them. No Vulkan header here: the enums are this file's own, and the backend
// maps them to VkBlendFactor / VkBlendOp / VkCompareOp one to one.
//
// The blend mapping is checked in tests/test_gs_draw_state.cpp against the GS equation itself, for every A/B/C/D, by numbers.
// Depth and alpha test follow the GS manual's tables. NOT verified yet against ARMSX2's output: what the GS does with ZTE=0
// (here: test always, write by ZMSK) and with an alpha test that fails (RGB_ONLY / ZB_ONLY).
#include <cstdint>

namespace hl::gfx
{
    enum class BlendFactor : uint8_t { Zero, One, SrcAlpha, OneMinusSrcAlpha, DstAlpha, OneMinusDstAlpha, ConstAlpha, OneMinusConstAlpha };
    enum class BlendOp : uint8_t { Add, Subtract /* src - dst */, ReverseSubtract /* dst - src */ };

    // out = clamp(src * srcFactor [op] dst * dstFactor). Alphas are in GS units: 0x80 is 1.0. The shader writes As * 2 (clamped) as
    // the alpha it emits, and ConstAlpha is `fix / 128`.
    struct BlendState
    {
        bool enable = false;
        bool unsupported = false; // needs the destination read in the shader (e.g. Cd * (1 + C))
        BlendOp op = BlendOp::Add;
        BlendFactor src = BlendFactor::One, dst = BlendFactor::Zero;
        uint8_t fix = 0; // ALPHA.FIX
    };

    enum class CompareOp : uint8_t { Never, Always, Gequal, Greater };

    struct DepthState
    {
        CompareOp test = CompareOp::Always; // ZTE=0 is Always
        bool write = false;
    };

    enum class AlphaFail : uint8_t { Keep, FbOnly, ZbOnly, RgbOnly };
    enum class AlphaCompare : uint8_t { Never, Always, Less, Lequal, Equal, Gequal, Greater, NotEqual };

    struct AlphaTestState
    {
        bool enable = false;
        AlphaCompare op = AlphaCompare::Always;
        uint8_t ref = 0;
        AlphaFail fail = AlphaFail::Keep;
        bool neverWritesAnything = false; // NEVER + KEEP: the draw can be dropped
    };

    // FBMSK: a bit set protects it. Per channel the mask is only expressible as a colour write mask when it is 0x00 or 0xFF.
    struct ColorMask
    {
        bool r = true, g = true, b = true, a = true;
        bool unsupported = false; // a partial byte mask
    };

    struct DrawRegs
    {
        uint64_t alpha = 0, test = 0, zbuf = 0, frame = 0;
        bool abe = false;         // PRIM.ABE
        bool dstHasAlpha = true;  // false for CT24 targets (Ad reads 0x80)
        bool colclamp = true;     // COLCLAMP.CLAMP
    };

    struct DrawState
    {
        BlendState blend;
        DepthState depth;
        AlphaTestState alphaTest;
        ColorMask mask;
        bool supported() const { return !blend.unsupported && !mask.unsupported; }
    };

    BlendState mapBlend(uint64_t alphaReg, bool abe, bool dstHasAlpha, bool colclamp);
    DepthState mapDepth(uint64_t testReg, uint64_t zbufReg);
    AlphaTestState mapAlphaTest(uint64_t testReg);
    ColorMask mapColorMask(uint64_t frameReg, bool dstHasAlpha);
    DrawState mapDraw(const DrawRegs &regs);
} // namespace hl::gfx
