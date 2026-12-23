#include "hlgs_state.h"
#include "hlgs_regs.h"
#include <algorithm>

namespace hlgs
{
    namespace
    {
        inline uint64_t mix64(uint64_t h, uint64_t v)
        {
            h ^= v + 0x9e3779b97f4a7c15ull + (h << 6) + (h >> 2);
            return h;
        }
    } // namespace

    size_t PipelineKeyHash::operator()(const PipelineKey &k) const noexcept
    {
        uint64_t h = 0x517cc1b727220a95ull;
        uint64_t packed = 0;
        packed |= static_cast<uint64_t>(k.kind) << 0;
        packed |= static_cast<uint64_t>(k.tme ? 1 : 0) << 2;
        packed |= static_cast<uint64_t>(k.tcc ? 1 : 0) << 3;
        packed |= static_cast<uint64_t>(k.fge ? 1 : 0) << 4;
        packed |= static_cast<uint64_t>(k.fst ? 1 : 0) << 5;
        packed |= static_cast<uint64_t>(k.tfx) << 6;
        packed |= static_cast<uint64_t>(k.alphaTestEnable ? 1 : 0) << 8;
        packed |= static_cast<uint64_t>(k.alphaOp) << 9;
        packed |= static_cast<uint64_t>(k.alphaFail) << 12;
        packed |= static_cast<uint64_t>(k.blendEnable ? 1 : 0) << 14;
        packed |= static_cast<uint64_t>(k.blendOp) << 15;
        packed |= static_cast<uint64_t>(k.blendSrc) << 17;
        packed |= static_cast<uint64_t>(k.blendDst) << 21;
        packed |= static_cast<uint64_t>(k.depthOp) << 25;
        packed |= static_cast<uint64_t>(k.depthWrite ? 1 : 0) << 28;
        packed |= static_cast<uint64_t>(k.maskR ? 1 : 0) << 29;
        packed |= static_cast<uint64_t>(k.maskG ? 1 : 0) << 30;
        packed |= static_cast<uint64_t>(k.maskB ? 1 : 0) << 31;
        packed |= static_cast<uint64_t>(k.maskA ? 1 : 0) << 32;
        packed |= static_cast<uint64_t>(k.dstHasAlpha ? 1 : 0) << 33;
        return static_cast<size_t>(mix64(h, packed));
    }

    FrameInfo decodeFrame(uint64_t reg)
    {
        FrameInfo f;
        f.fbp = static_cast<uint32_t>(bits(reg, 0, 9));
        f.fbw = static_cast<uint32_t>(bits(reg, 16, 6)) * 64u;
        f.psm = static_cast<uint32_t>(bits(reg, 24, 6));
        f.fbmsk = static_cast<uint32_t>(bits(reg, 32, 32));
        return f;
    }

    ZbufInfo decodeZbuf(uint64_t reg)
    {
        ZbufInfo z;
        z.zbp = static_cast<uint32_t>(bits(reg, 0, 9));
        z.psm = static_cast<uint32_t>(bits(reg, 24, 4));
        z.zmsk = bits(reg, 32, 1) != 0;
        return z;
    }

    ScissorRect decodeScissor(uint64_t reg)
    {
        ScissorRect r;
        r.x0 = static_cast<int32_t>(bits(reg, 0, 11));
        r.x1 = static_cast<int32_t>(bits(reg, 16, 11));
        r.y0 = static_cast<int32_t>(bits(reg, 32, 11));
        r.y1 = static_cast<int32_t>(bits(reg, 48, 11));
        return r;
    }

    TexInfo decodeTex(uint64_t tex0, uint64_t tex1, uint64_t clamp)
    {
        TexInfo t;
        t.tbp = static_cast<uint32_t>(bits(tex0, 0, 14));
        t.tbw = static_cast<uint32_t>(bits(tex0, 14, 6)) * 64u;
        t.psm = static_cast<uint32_t>(bits(tex0, 20, 6));
        const unsigned tw = std::min<unsigned>(static_cast<unsigned>(bits(tex0, 26, 4)), 10u);
        const unsigned th = std::min<unsigned>(static_cast<unsigned>(bits(tex0, 30, 4)), 10u);
        t.w = 1u << tw;
        t.h = 1u << th;
        t.tcc = bits(tex0, 34, 1) != 0;
        t.tfx = static_cast<TexFunc>(bits(tex0, 35, 2));
        t.cbp = static_cast<uint32_t>(bits(tex0, 37, 14));
        t.cpsm = static_cast<uint32_t>(bits(tex0, 51, 4));
        t.csm = static_cast<uint32_t>(bits(tex0, 55, 1));
        t.csa = static_cast<uint32_t>(bits(tex0, 56, 5));

        t.wms = static_cast<WrapMode>(bits(clamp, 0, 2));
        t.wmt = static_cast<WrapMode>(bits(clamp, 2, 2));
        t.minu = static_cast<uint16_t>(bits(clamp, 4, 10));
        t.maxu = static_cast<uint16_t>(bits(clamp, 14, 10));
        t.minv = static_cast<uint16_t>(bits(clamp, 24, 10));
        t.maxv = static_cast<uint16_t>(bits(clamp, 34, 10));

        // TEX1.MMAG (bit 5): 1 = linear, 0 = nearest
        t.bilinear = bits(tex1, 5, 1) != 0;
        return t;
    }

    TexaInfo decodeTexa(uint64_t texa)
    {
        TexaInfo a;
        a.ta0 = static_cast<uint8_t>(bits(texa, 0, 8));
        a.aem = bits(texa, 15, 1) != 0;
        a.ta1 = static_cast<uint8_t>(bits(texa, 32, 8));
        return a;
    }

    DrawParams decodeDrawParams(const DrawCall &call)
    {
        DrawParams p;
        const Env &env = *call.env;
        const Context &ctx = *call.ctx;

        p.frame = decodeFrame(ctx.frame);
        p.zbuf = decodeZbuf(ctx.zbuf);
        p.offsetX = static_cast<float>(bits(ctx.xyoffset, 0, 16)) / 16.0f;
        p.offsetY = static_cast<float>(bits(ctx.xyoffset, 32, 16)) / 16.0f;
        p.scissor = decodeScissor(ctx.scissor);
        p.tex = decodeTex(ctx.tex0, ctx.tex1, ctx.clamp);
        p.texa = decodeTexa(env.texa);
        p.fogR = static_cast<uint8_t>(bits(env.fogcol, 0, 8));
        p.fogG = static_cast<uint8_t>(bits(env.fogcol, 8, 8));
        p.fogB = static_cast<uint8_t>(bits(env.fogcol, 16, 8));
        p.fba = bits(ctx.fba, 0, 1) != 0;
        p.rawTex0 = ctx.tex0;

        hl::gfx::DrawRegs dr;
        dr.alpha = ctx.alpha;
        dr.test = ctx.test;
        dr.zbuf = ctx.zbuf;
        dr.frame = ctx.frame;
        dr.abe = call.attr.abe;
        dr.dstHasAlpha = p.frame.hasAlpha();
        dr.colclamp = bits(env.colclamp, 0, 1) != 0;
        p.drawState = hl::gfx::mapDraw(dr);
        p.blendFix = p.drawState.blend.fix;
        p.drop = p.drawState.alphaTest.neverWritesAnything;

        PipelineKey &k = p.key;
        k.kind = call.kind;
        k.tme = call.attr.tme;
        k.tcc = p.tex.tcc;
        k.fge = call.attr.fge;
        k.fst = call.attr.fst;
        k.tfx = p.tex.tfx;
        k.alphaTestEnable = p.drawState.alphaTest.enable;
        k.alphaOp = p.drawState.alphaTest.op;
        k.alphaFail = p.drawState.alphaTest.fail;
        k.blendEnable = p.drawState.blend.enable;
        k.blendOp = p.drawState.blend.op;
        k.blendSrc = p.drawState.blend.src;
        k.blendDst = p.drawState.blend.dst;
        k.depthOp = p.drawState.depth.test;
        k.depthWrite = p.drawState.depth.write;
        k.maskR = p.drawState.mask.r;
        k.maskG = p.drawState.mask.g;
        k.maskB = p.drawState.mask.b;
        k.maskA = p.drawState.mask.a;
        k.dstHasAlpha = p.frame.hasAlpha();
        return p;
    }
} // namespace hlgs
