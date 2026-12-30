#pragma once
#include <cstdint>

namespace hl::gfx
{
    enum class BlendFactor : uint8_t { Zero, One, SrcAlpha, OneMinusSrcAlpha, DstAlpha, OneMinusDstAlpha, ConstAlpha, OneMinusConstAlpha };
    enum class BlendOp : uint8_t { Add, Subtract , ReverseSubtract  };

    struct BlendState
    {
        bool enable = false;
        bool unsupported = false;
        BlendOp op = BlendOp::Add;
        BlendFactor src = BlendFactor::One, dst = BlendFactor::Zero;
        uint8_t fix = 0;
    };

    enum class CompareOp : uint8_t { Never, Always, Gequal, Greater };

    struct DepthState
    {
        CompareOp test = CompareOp::Always;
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
        bool neverWritesAnything = false;
    };

    struct ColorMask
    {
        bool r = true, g = true, b = true, a = true;
        bool unsupported = false;
    };

    struct DrawRegs
    {
        uint64_t alpha = 0, test = 0, zbuf = 0, frame = 0;
        bool abe = false;
        bool dstHasAlpha = true;
        bool colclamp = true;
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
}
