// hlgs_state: menerjemahkan DrawCall dari Frontend menjadi PipelineKey (hashable untuk cache VkPipeline)
// dan DrawParams (register FRAME/ZBUF/XYOFFSET/SCISSOR/TEX0/TEX1/CLAMP/TEXA/FOGCOL yang sudah di-decode).
// Memakai hl::gfx::mapDraw dari native/gfx/gs_draw_state.h sehingga logika blend/depth/alpha/mask tunggal.
#pragma once
#include <cstdint>
#include <cstddef>
#include "hlgs_types.h"
#include "gs_draw_state.h"

namespace hlgs
{
    enum class TexFunc : uint8_t { Modulate = 0, Decal = 1, Highlight = 2, Highlight2 = 3 };
    enum class WrapMode : uint8_t { Repeat = 0, Clamp = 1, RegionClamp = 2, RegionRepeat = 3 };

    struct FrameInfo
    {
        uint32_t fbp = 0;   // alamat halaman (word offset = fbp * 2048)
        uint32_t fbw = 64;  // lebar buffer dalam piksel (kelipatan 64)
        uint32_t psm = 0;   // PSM (CT32=0, CT24=1, CT16=2, CT16S=0x0A)
        uint32_t fbmsk = 0;
        bool hasAlpha() const { return psm != 0x01; } // CT24 tidak menyimpan alpha
    };

    struct ZbufInfo
    {
        uint32_t zbp = 0;
        uint32_t psm = 0;
        bool zmsk = false; // true = tulis Z dikunci
    };

    struct ScissorRect
    {
        int32_t x0 = 0, y0 = 0, x1 = 0, y1 = 0; // inklusif di GS
        bool empty() const { return x1 < x0 || y1 < y0; }
    };

    struct TexInfo
    {
        uint32_t tbp = 0, tbw = 0, psm = 0;
        uint32_t w = 1, h = 1; // 1 << tw, 1 << th
        TexFunc tfx = TexFunc::Modulate;
        bool tcc = false;      // true = RGBA, false = RGB (alpha dari fragmen)
        uint32_t cbp = 0, cpsm = 0, csm = 0, csa = 0;
        WrapMode wms = WrapMode::Repeat, wmt = WrapMode::Repeat;
        uint16_t minu = 0, maxu = 0, minv = 0, maxv = 0;
        bool bilinear = false; // TEX1.MMAG != 0
    };

    struct TexaInfo
    {
        uint8_t ta0 = 0, ta1 = 0x80;
        bool aem = false;
    };

    // Kunci pipeline yang bisa di-hash (untuk cache VkPipeline di Vulkan atau dispatch cepat di backend mana pun).
    struct PipelineKey
    {
        DrawKind kind = DrawKind::Triangle;
        bool tme = false;
        bool tcc = false;
        bool fge = false;
        bool fst = false;
        TexFunc tfx = TexFunc::Modulate;
        bool alphaTestEnable = false;
        hl::gfx::AlphaCompare alphaOp = hl::gfx::AlphaCompare::Always;
        hl::gfx::AlphaFail alphaFail = hl::gfx::AlphaFail::Keep;
        bool blendEnable = false;
        hl::gfx::BlendOp blendOp = hl::gfx::BlendOp::Add;
        hl::gfx::BlendFactor blendSrc = hl::gfx::BlendFactor::One;
        hl::gfx::BlendFactor blendDst = hl::gfx::BlendFactor::Zero;
        hl::gfx::CompareOp depthOp = hl::gfx::CompareOp::Always;
        bool depthWrite = false;
        bool maskR = true, maskG = true, maskB = true, maskA = true;
        bool dstHasAlpha = true;

        bool operator==(const PipelineKey &o) const
        {
            return kind == o.kind && tme == o.tme && tcc == o.tcc && fge == o.fge && fst == o.fst &&
                   tfx == o.tfx && alphaTestEnable == o.alphaTestEnable && alphaOp == o.alphaOp &&
                   alphaFail == o.alphaFail && blendEnable == o.blendEnable && blendOp == o.blendOp &&
                   blendSrc == o.blendSrc && blendDst == o.blendDst && depthOp == o.depthOp &&
                   depthWrite == o.depthWrite && maskR == o.maskR && maskG == o.maskG && maskB == o.maskB &&
                   maskA == o.maskA && dstHasAlpha == o.dstHasAlpha;
        }
    };

    struct PipelineKeyHash
    {
        size_t operator()(const PipelineKey &k) const noexcept;
    };

    struct DrawParams
    {
        PipelineKey key;
        hl::gfx::DrawState drawState;
        FrameInfo frame;
        ZbufInfo zbuf;
        float offsetX = 0.0f, offsetY = 0.0f; // XYOFFSET dalam piksel (12.4 -> float)
        ScissorRect scissor;
        TexInfo tex;
        TexaInfo texa;
        uint8_t fogR = 0, fogG = 0, fogB = 0;
        uint8_t blendFix = 0;
        bool fba = false;
        bool drop = false; // true jika alpha test NEVER + KEEP
        uint64_t rawTex0 = 0;
    };

    FrameInfo decodeFrame(uint64_t reg);
    ZbufInfo decodeZbuf(uint64_t reg);
    ScissorRect decodeScissor(uint64_t reg);
    TexInfo decodeTex(uint64_t tex0, uint64_t tex1, uint64_t clamp);
    TexaInfo decodeTexa(uint64_t texa);
    DrawParams decodeDrawParams(const DrawCall &call);
} // namespace hlgs
