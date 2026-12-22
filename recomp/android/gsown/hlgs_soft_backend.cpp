#include "hlgs_soft_backend.h"
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include "hlgs_regs.h"

namespace hlgs
{
    namespace
    {
        inline uint8_t clampU8(float v)
        {
            if (v <= 0.0f) return 0;
            if (v >= 255.0f) return 255;
            return static_cast<uint8_t>(v + 0.5f);
        }

        inline int32_t wrapCoord(int32_t c, int32_t size, WrapMode mode, int32_t mn, int32_t mx)
        {
            if (size <= 0) return 0;
            switch (mode)
            {
            case WrapMode::Clamp:
                return std::clamp(c, 0, size - 1);
            case WrapMode::RegionClamp:
                return std::clamp(std::clamp(c, mn, mx), 0, size - 1);
            case WrapMode::RegionRepeat:
            {
                const int32_t m = ((c & mn) | mx);
                return std::clamp(m, 0, size - 1);
            }
            case WrapMode::Repeat:
            default:
                if ((size & (size - 1)) == 0)
                    return c & (size - 1);
                return ((c % size) + size) % size;
            }
        }

        inline void sampleImage(const uint8_t *rgba, int32_t w, int32_t h, float u, float v,
                                const TexInfo &ti, float &r, float &g, float &b, float &a)
        {
            if (!rgba || w <= 0 || h <= 0)
            {
                r = g = b = 255.0f;
                a = 128.0f;
                return;
            }
            const float fx = u * static_cast<float>(w);
            const float fy = v * static_cast<float>(h);
            // Fast 1-tap nearest sampling for CPU SoftBackend (4x fewer memory reads + no bilerp overhead).
            (void)ti.bilinear;
            {
                const int32_t ix = wrapCoord(static_cast<int32_t>(fx), w, ti.wms, ti.minu, ti.maxu);
                const int32_t iy = wrapCoord(static_cast<int32_t>(fy), h, ti.wmt, ti.minv, ti.maxv);
                const uint8_t *p = rgba + (static_cast<size_t>(iy) * w + ix) * 4u;
                r = p[0]; g = p[1]; b = p[2]; a = p[3];
                return;
            }
            const int32_t x0 = static_cast<int32_t>(std::floor(fx));
            const int32_t y0 = static_cast<int32_t>(std::floor(fy));
            const float tx = fx - static_cast<float>(x0);
            const float ty = fy - static_cast<float>(y0);
            const int32_t sx0 = wrapCoord(x0, w, ti.wms, ti.minu, ti.maxu);
            const int32_t sx1 = wrapCoord(x0 + 1, w, ti.wms, ti.minu, ti.maxu);
            const int32_t sy0 = wrapCoord(y0, h, ti.wmt, ti.minv, ti.maxv);
            const int32_t sy1 = wrapCoord(y0 + 1, h, ti.wmt, ti.minv, ti.maxv);
            const uint8_t *p00 = rgba + (static_cast<size_t>(sy0) * w + sx0) * 4u;
            const uint8_t *p10 = rgba + (static_cast<size_t>(sy0) * w + sx1) * 4u;
            const uint8_t *p01 = rgba + (static_cast<size_t>(sy1) * w + sx0) * 4u;
            const uint8_t *p11 = rgba + (static_cast<size_t>(sy1) * w + sx1) * 4u;
            auto bilerp = [&](int c) {
                const float top = p00[c] * (1.0f - tx) + p10[c] * tx;
                const float bot = p01[c] * (1.0f - tx) + p11[c] * tx;
                return top * (1.0f - ty) + bot * ty;
            };
            r = bilerp(0); g = bilerp(1); b = bilerp(2); a = bilerp(3);
        }

        inline bool testAlpha(uint8_t a, const hl::gfx::AlphaTestState &at)
        {
            if (!at.enable) return true;
            switch (at.op)
            {
            case hl::gfx::AlphaCompare::Never: return false;
            case hl::gfx::AlphaCompare::Always: return true;
            case hl::gfx::AlphaCompare::Less: return a < at.ref;
            case hl::gfx::AlphaCompare::Lequal: return a <= at.ref;
            case hl::gfx::AlphaCompare::Equal: return a == at.ref;
            case hl::gfx::AlphaCompare::Gequal: return a >= at.ref;
            case hl::gfx::AlphaCompare::Greater: return a > at.ref;
            case hl::gfx::AlphaCompare::NotEqual: return a != at.ref;
            }
            return true;
        }

        inline bool testDepth(uint32_t z, uint32_t dstZ, hl::gfx::CompareOp op)
        {
            switch (op)
            {
            case hl::gfx::CompareOp::Never: return false;
            case hl::gfx::CompareOp::Always: return true;
            case hl::gfx::CompareOp::Gequal: return z >= dstZ;
            case hl::gfx::CompareOp::Greater: return z > dstZ;
            }
            return true;
        }

        inline float blendFactorVal(hl::gfx::BlendFactor f, float srcA, float dstA, float fix)
        {
            switch (f)
            {
            case hl::gfx::BlendFactor::Zero: return 0.0f;
            case hl::gfx::BlendFactor::One: return 1.0f;
            case hl::gfx::BlendFactor::SrcAlpha: return srcA / 128.0f;
            case hl::gfx::BlendFactor::OneMinusSrcAlpha: return 1.0f - (srcA / 128.0f);
            case hl::gfx::BlendFactor::DstAlpha: return dstA / 128.0f;
            case hl::gfx::BlendFactor::OneMinusDstAlpha: return 1.0f - (dstA / 128.0f);
            case hl::gfx::BlendFactor::ConstAlpha: return fix / 128.0f;
            case hl::gfx::BlendFactor::OneMinusConstAlpha: return 1.0f - (fix / 128.0f);
            }
            return 1.0f;
        }
    } // namespace

    SoftBackend::SoftBackend(int32_t defaultW, int32_t defaultH, size_t texCacheBytes)
        : m_defaultW(defaultW), m_defaultH(defaultH), m_tex(texCacheBytes)
    {
    }

    SoftBuffer &SoftBackend::getOrCreateBuffer(uint32_t fbp, int32_t w, int32_t h)
    {
        auto it = m_fbs.find(fbp);
        if (it == m_fbs.end())
        {
            SoftBuffer b;
            b.fbp = fbp;
            b.w = w > 0 ? w : m_defaultW;
            b.h = h > 0 ? h : m_defaultH;
            b.rgba.assign(static_cast<size_t>(b.w) * b.h * 4u, 0);
            it = m_fbs.emplace(fbp, std::move(b)).first;
        }
        return it->second;
    }

    SoftDepth &SoftBackend::getOrCreateDepth(uint32_t zbp, int32_t w, int32_t h)
    {
        auto it = m_zbs.find(zbp);
        if (it == m_zbs.end())
        {
            SoftDepth d;
            d.zbp = zbp;
            d.w = w > 0 ? w : m_defaultW;
            d.h = h > 0 ? h : m_defaultH;
            d.z.assign(static_cast<size_t>(d.w) * d.h, 0);
            it = m_zbs.emplace(zbp, std::move(d)).first;
        }
        return it->second;
    }

    void SoftBackend::beginUpload(const Transfer &t)
    {
        ++m_stats.uploads;
        m_tex.beginUpload(t);
    }

    void SoftBackend::upload(const uint8_t *data, uint32_t size)
    {
        m_tex.upload(data, size);
    }

    void SoftBackend::endUpload()
    {
        m_tex.endUpload();
    }

    void SoftBackend::textureFlush()
    {
        m_tex.flush();
    }

    void SoftBackend::localToLocal(const Transfer &t)
    {
        ++m_stats.copies;
        const uint32_t srcFbp = t.sbp / 32u;
        const uint32_t dstFbp = t.dbp / 32u;
        auto sit = m_fbs.find(srcFbp);
        if (sit == m_fbs.end())
            return;
        SoftBuffer &dst = getOrCreateBuffer(dstFbp, sit->second.w, sit->second.h);
        const SoftBuffer &src = sit->second;
        const int32_t w = static_cast<int32_t>(t.rrw);
        const int32_t h = static_cast<int32_t>(t.rrh);
        const int32_t sx0 = static_cast<int32_t>(t.ssax);
        const int32_t dx0 = static_cast<int32_t>(t.dsax);
        const int32_t copyX0 = std::max({0, -sx0, -dx0});
        const int32_t copyX1 = std::min({w, src.w - sx0, dst.w - dx0});
        if (copyX1 <= copyX0) return;
        const size_t rowBytes = static_cast<size_t>(copyX1 - copyX0) * 4u;
        for (int32_t y = 0; y < h; ++y)
        {
            const int32_t sy = static_cast<int32_t>(t.ssay) + y;
            const int32_t dy = static_cast<int32_t>(t.dsay) + y;
            if (sy < 0 || sy >= src.h || dy < 0 || dy >= dst.h) continue;
            const uint8_t *sp = src.rgba.data() + (static_cast<size_t>(sy) * src.w + (sx0 + copyX0)) * 4u;
            uint8_t *dp = dst.rgba.data() + (static_cast<size_t>(dy) * dst.w + (dx0 + copyX0)) * 4u;
            std::memcpy(dp, sp, rowBytes);
        }
    }

    void SoftBackend::beginDownload(const Transfer &t)
    {
        ++m_stats.downloads;
        m_dl = t;
        m_dlCursor = 0;
        m_dlActive = true;
    }

    uint32_t SoftBackend::download(uint8_t *dst, uint32_t maxBytes)
    {
        if (!m_dlActive || !dst || maxBytes == 0)
            return 0;
        const uint32_t srcFbp = m_dl.sbp / 32u;
        const SoftBuffer *src = findBuffer(srcFbp);
        if (!src || m_dl.rrw == 0 || m_dl.rrh == 0)
            return 0;
        const uint32_t bpp = (m_dl.spsm == 0x01) ? 3u : 4u;
        const uint64_t total = static_cast<uint64_t>(m_dl.rrw) * m_dl.rrh * bpp;
        uint32_t written = 0;
        while (written < maxBytes && m_dlCursor < total)
        {
            const uint64_t pixIdx = m_dlCursor / bpp;
            const uint32_t comp = static_cast<uint32_t>(m_dlCursor % bpp);
            const int32_t x = static_cast<int32_t>(m_dl.ssax + (pixIdx % m_dl.rrw));
            const int32_t y = static_cast<int32_t>(m_dl.ssay + (pixIdx / m_dl.rrw));
            uint8_t val = 0;
            if (x >= 0 && x < src->w && y >= 0 && y < src->h)
                val = src->rgba[(static_cast<size_t>(y) * src->w + x) * 4u + comp];
            dst[written++] = val;
            ++m_dlCursor;
        }
        return written;
    }

    void SoftBackend::vsync(uint8_t, const PrivRegs &priv)
    {
        ++m_stats.vsyncs;
        if (priv.en1())
            m_lastFbp = static_cast<uint32_t>(bits(priv.dispfb1, 0, 9));
        else if (priv.en2())
            m_lastFbp = static_cast<uint32_t>(bits(priv.dispfb2, 0, 9));
    }

    const SoftBuffer *SoftBackend::findBuffer(uint32_t fbp) const
    {
        auto it = m_fbs.find(fbp);
        return it != m_fbs.end() ? &it->second : nullptr;
    }

    const SoftBuffer *SoftBackend::displayBuffer() const
    {
        if (const SoftBuffer *b = findBuffer(m_lastFbp))
            return b;
        return m_fbs.empty() ? nullptr : &m_fbs.begin()->second;
    }

    int32_t SoftBackend::displayActiveWidth(const SoftBuffer *fb) const
    {
        if (!fb) return 0;
        // SLES-55605 renders some screens (e.g. language select) at 512px width inside a 640px buffer.
        // Present 512px when all non-black drawn pixels stay within x <= 519; expand to full width (640px)
        // automatically on screens that draw past 512px so nothing is ever clipped.
        if (fb->w > 512 && fb->maxDrawnX > 0 && fb->maxDrawnX <= 520)
            return 512;
        return fb->w;
    }

    bool SoftBackend::writePpm(uint32_t fbp, const std::string &path) const
    {
        const SoftBuffer *b = findBuffer(fbp);
        if (!b) return false;
        std::FILE *f = std::fopen(path.c_str(), "wb");
        if (!f) return false;
        std::fprintf(f, "P6\n%d %d\n255\n", b->w, b->h);
        for (int32_t i = 0; i < b->w * b->h; ++i)
        {
            const uint8_t *p = b->rgba.data() + static_cast<size_t>(i) * 4u;
            std::fwrite(p, 1, 3, f);
        }
        std::fclose(f);
        return true;
    }

    void SoftBackend::draw(const DrawCall &call)
    {
        ++m_stats.drawCalls;
        const DrawParams p = decodeDrawParams(call);
        if (p.drop)
        {
            ++m_stats.droppedDraws;
            return;
        }

        // SLES-55605 (PAL) sets FRAME.FBW=8 (512px) while drawing across 0..639.
        // Never allocate a framebuffer narrower than m_defaultW (640), or clampScissor
        // clips the right 128px (e.g. "Free Battle" / "Press START button to save").
        const int32_t fbW = std::max(m_defaultW, static_cast<int32_t>(p.frame.fbw));
        const int32_t fbH = m_defaultH;
        SoftBuffer &fb = getOrCreateBuffer(p.frame.fbp, fbW, fbH);
        SoftDepth &zb = getOrCreateDepth(p.zbuf.zbp, fb.w, fb.h);
        m_lastFbp = p.frame.fbp;
        m_tex.markRenderTarget(p.frame.fbp);

        const CachedTexture *tex = nullptr;
        const SoftBuffer *rtTex = nullptr;
        if (p.key.tme)
        {
            hl::gfx::Texa ta{p.texa.ta0, p.texa.ta1, p.texa.aem};
            hl::gfx::TexResult st = hl::gfx::TexResult::Ok;
            tex = m_tex.getOrDecode(p.rawTex0, ta, &st);
            if (!tex)
            {
                if (m_tex.isRenderTarget(p.tex.tbp))
                {
                    rtTex = findBuffer(p.tex.tbp / 32u);
                    if (rtTex) ++m_stats.rtTextureHits;
                }
                if (!rtTex) ++m_stats.missingTextures;
            }
        }

        expandVertices(call, p, m_verts);
        if (call.kind == DrawKind::Sprite)
        {
            // expandVertices emits [v0, v1, v2, v1, v3, v2] per axis-aligned GS sprite.
            for (size_t i = 0; i + 5u < m_verts.size(); i += 6u)
            {
                m_stats.triangles += 2u;
                rasterSprite(m_verts[i], m_verts[i + 4], p, fb, zb, tex, rtTex);
            }
        }
        else if (call.kind == DrawKind::Triangle)
        {
            for (size_t i = 0; i + 2u < m_verts.size(); i += 3u)
            {
                ++m_stats.triangles;
                rasterTriangle(m_verts[i], m_verts[i + 1], m_verts[i + 2], p, fb, zb, tex, rtTex);
            }
        }
        else if (call.kind == DrawKind::Line)
        {
            for (size_t i = 0; i + 1u < m_verts.size(); i += 2u)
                rasterLine(m_verts[i], m_verts[i + 1], p, fb, zb, tex, rtTex);
        }
        else
        {
            for (const GpuVertex &v : m_verts)
                rasterPoint(v, p, fb, zb, tex, rtTex);
        }
    }

    void SoftBackend::shadePixel(int32_t x, int32_t y, uint32_t zval,
                                 float r, float g, float b, float a,
                                 float u, float v, float fog,
                                 const DrawParams &p, SoftBuffer &fb, SoftDepth &zb,
                                 const CachedTexture *tex, const SoftBuffer *rtTex)
    {
        const size_t idx = static_cast<size_t>(y) * fb.w + x;
        const bool alphaTestOn = p.drawState.alphaTest.enable;
        // Early-Z reject BEFORE texture sampling & fog when alpha test is off.
        if (!alphaTestOn)
        {
            if (!testDepth(zval, zb.z[idx], p.drawState.depth.test))
            {
                ++m_stats.pixelsFailedZ;
                return;
            }
        }
        if (p.key.tme)
        {
            float tr = 255.0f, tg = 255.0f, tb = 255.0f, ta = 128.0f;
            if (tex)
                sampleImage(tex->rgba.data(), tex->w, tex->h, u, v, p.tex, tr, tg, tb, ta);
            else if (rtTex)
                sampleImage(rtTex->rgba.data(), rtTex->w, rtTex->h, u, v, p.tex, tr, tg, tb, ta);
            switch (p.key.tfx)
            {
            case TexFunc::Modulate:
                r = (tr * r) / 128.0f;
                g = (tg * g) / 128.0f;
                b = (tb * b) / 128.0f;
                a = p.key.tcc ? (ta * a) / 128.0f : a;
                break;
            case TexFunc::Decal:
                r = tr; g = tg; b = tb;
                a = p.key.tcc ? ta : a;
                break;
            case TexFunc::Highlight:
                r = (tr * r) / 128.0f + a;
                g = (tg * g) / 128.0f + a;
                b = (tb * b) / 128.0f + a;
                a = p.key.tcc ? (ta + a) : a;
                break;
            case TexFunc::Highlight2:
                r = (tr * r) / 128.0f + a;
                g = (tg * g) / 128.0f + a;
                b = (tb * b) / 128.0f + a;
                a = p.key.tcc ? ta : a;
                break;
            }
        }

        if (p.key.fge)
        {
            const float f = std::clamp(fog, 0.0f, 1.0f);
            r = r * f + p.fogR * (1.0f - f);
            g = g * f + p.fogG * (1.0f - f);
            b = b * f + p.fogB * (1.0f - f);
        }

        const uint8_t srcA = clampU8(a);
        const bool alphaOk = testAlpha(srcA, p.drawState.alphaTest);
        bool writeFb = true, writeZ = p.drawState.depth.write, writeAlpha = p.drawState.mask.a;
        if (!alphaOk)
        {
            ++m_stats.pixelsFailedAlpha;
            switch (p.drawState.alphaTest.fail)
            {
            case hl::gfx::AlphaFail::Keep: return;
            case hl::gfx::AlphaFail::FbOnly: writeZ = false; break;
            case hl::gfx::AlphaFail::ZbOnly: writeFb = false; break;
            case hl::gfx::AlphaFail::RgbOnly: writeZ = false; writeAlpha = false; break;
            }
        }

        if (alphaTestOn && !testDepth(zval, zb.z[idx], p.drawState.depth.test))
        {
            ++m_stats.pixelsFailedZ;
            return;
        }
        if (writeZ)
            zb.z[idx] = zval;
        if (!writeFb)
            return;

        uint8_t *dst = fb.rgba.data() + idx * 4u;
        float outR = r, outG = g, outB = b, outA = static_cast<float>(srcA);
        if (p.drawState.blend.enable && !p.drawState.blend.unsupported)
        {
            const float dstA = p.frame.hasAlpha() ? static_cast<float>(dst[3]) : 128.0f;
            const float sf = blendFactorVal(p.drawState.blend.src, outA, dstA, p.blendFix);
            const float df = blendFactorVal(p.drawState.blend.dst, outA, dstA, p.blendFix);
            auto combine = [&](float s, float d) {
                switch (p.drawState.blend.op)
                {
                case hl::gfx::BlendOp::Add: return s * sf + d * df;
                case hl::gfx::BlendOp::Subtract: return s * sf - d * df;
                case hl::gfx::BlendOp::ReverseSubtract: return d * df - s * sf;
                }
                return s;
            };
            outR = combine(outR, dst[0]);
            outG = combine(outG, dst[1]);
            outB = combine(outB, dst[2]);
        }

        if (p.drawState.mask.r) dst[0] = clampU8(outR);
        if (p.drawState.mask.g) dst[1] = clampU8(outG);
        if (p.drawState.mask.b) dst[2] = clampU8(outB);
        if (writeAlpha && p.frame.hasAlpha())
        {
            uint8_t finalA = clampU8(outA);
            if (p.fba) finalA |= 0x80u;
            dst[3] = finalA;
        }
        ++m_stats.pixelsWritten;
    }

    void SoftBackend::rasterSprite(const GpuVertex &v0, const GpuVertex &v3,
                                   const DrawParams &p, SoftBuffer &fb, SoftDepth &zb,
                                   const CachedTexture *tex, const SoftBuffer *rtTex)
    {
        ScissorRect sc;
        if (!clampScissor(p.scissor, fb.w, fb.h, sc))
            return;

        float x0f = v0.x, y0f = v0.y, x1f = v3.x, y1f = v3.y;
        float u0 = v0.s, v0t = v0.t, u1 = v3.s, v1t = v3.t;
        if (x1f < x0f) { std::swap(x0f, x1f); std::swap(u0, u1); }
        if (y1f < y0f) { std::swap(y0f, y1f); std::swap(v0t, v1t); }

        const float spanX = x1f - x0f;
        const float spanY = y1f - y0f;
        if (spanX <= 1e-4f || spanY <= 1e-4f)
            return;

        const int32_t minX = std::max(sc.x0, static_cast<int32_t>(std::ceil(x0f - 0.5f)));
        const int32_t maxX = std::min(sc.x1, static_cast<int32_t>(std::floor(x1f - 0.5f)));
        const int32_t minY = std::max(sc.y0, static_cast<int32_t>(std::ceil(y0f - 0.5f)));
        const int32_t maxY = std::min(sc.y1, static_cast<int32_t>(std::floor(y1f - 0.5f)));
        if (minX > maxX || minY > maxY)
            return;

        const uint32_t zval = v3.z <= 0.0f ? 0u : (v3.z >= 4294967295.0f ? 4294967295u : static_cast<uint32_t>(v3.z));
        const bool allMask = p.drawState.mask.r && p.drawState.mask.g && p.drawState.mask.b;
        const bool noFog = !p.key.fge;
        const bool noAlphaTest = !p.drawState.alphaTest.enable;
        const bool noBlend = !p.drawState.blend.enable || p.drawState.blend.unsupported;
        const bool zAlways = p.drawState.depth.test == hl::gfx::CompareOp::Always;
        const bool zWrite = p.drawState.depth.write;

        // Fast path 1: opaque untextured solid rectangle (clears / UI boxes)
        if (!p.key.tme && noFog && noAlphaTest && noBlend && zAlways && allMask && !p.fba)
        {
            const uint8_t cr = clampU8(v3.r);
            const uint8_t cg = clampU8(v3.g);
            const uint8_t cb = clampU8(v3.b);
            const uint8_t ca = clampU8(v3.a);
            if ((cr | cg | cb) != 0 && (maxX + 1) > fb.maxDrawnX)
                fb.maxDrawnX = maxX + 1;
            const uint32_t count = static_cast<uint32_t>(maxX - minX + 1);
            const bool writeA = p.drawState.mask.a && p.frame.hasAlpha();
            for (int32_t y = minY; y <= maxY; ++y)
            {
                const size_t row = static_cast<size_t>(y) * fb.w + minX;
                uint8_t *dst = fb.rgba.data() + row * 4u;
                uint32_t *zrow = zWrite ? (zb.z.data() + row) : nullptr;
                for (uint32_t i = 0; i < count; ++i, dst += 4)
                {
                    dst[0] = cr; dst[1] = cg; dst[2] = cb;
                    if (writeA) dst[3] = ca;
                    if (zrow) zrow[i] = zval;
                }
            }
            m_stats.pixelsWritten += static_cast<uint64_t>(count) * static_cast<uint64_t>(maxY - minY + 1);
            return;
        }

        const uint8_t *srcRgba = tex ? tex->rgba.data() : (rtTex ? rtTex->rgba.data() : nullptr);
        const int32_t srcW = tex ? tex->w : (rtTex ? rtTex->w : 0);
        const int32_t srcH = tex ? tex->h : (rtTex ? rtTex->h : 0);
        const bool isPow2 = srcW > 0 && srcH > 0 && (srcW & (srcW - 1)) == 0 && (srcH & (srcH - 1)) == 0;
        const bool simpleWrap = (p.tex.wms == WrapMode::Repeat || p.tex.wms == WrapMode::Clamp) &&
                                (p.tex.wmt == WrapMode::Repeat || p.tex.wmt == WrapMode::Clamp);

        // Fast path 2: FST textured Decal/Modulate sprite (covers most menus, HUD, splash, 2D layers)
        if (p.key.tme && srcRgba && p.key.fst && noFog && noAlphaTest && noBlend && zAlways && allMask &&
            !p.fba && isPow2 && simpleWrap &&
            (p.key.tfx == TexFunc::Decal || p.key.tfx == TexFunc::Modulate))
        {
            const float du = (u1 - u0) / spanX;
            const float dv = (v1t - v0t) / spanY;
            const float startU = u0 + ((static_cast<float>(minX) + 0.5f) - x0f) * du;
            const float startV = v0t + ((static_cast<float>(minY) + 0.5f) - y0f) * dv;
            const int32_t maskW = srcW - 1;
            const int32_t maskH = srcH - 1;
            const bool clampU = p.tex.wms == WrapMode::Clamp;
            const bool clampV = p.tex.wmt == WrapMode::Clamp;
            const bool isDecal = p.key.tfx == TexFunc::Decal;
            const int32_t cr = std::clamp(static_cast<int32_t>(v3.r + 0.5f), 0, 255);
            const int32_t cg = std::clamp(static_cast<int32_t>(v3.g + 0.5f), 0, 255);
            const int32_t cb = std::clamp(static_cast<int32_t>(v3.b + 0.5f), 0, 255);
            const int32_t ca = std::clamp(static_cast<int32_t>(v3.a + 0.5f), 0, 255);
            const bool writeA = p.drawState.mask.a && p.frame.hasAlpha();
            const bool tcc = p.key.tcc;
            if ((maxX + 1) > fb.maxDrawnX)
                fb.maxDrawnX = maxX + 1;
            const float fSrcW = static_cast<float>(srcW);
            const float fSrcH = static_cast<float>(srcH);
            const int32_t stepUFp = static_cast<int32_t>(du * fSrcW * 65536.0f);
            const int32_t stepVFp = static_cast<int32_t>(dv * fSrcH * 65536.0f);
            const int32_t startUFp = static_cast<int32_t>(startU * fSrcW * 65536.0f);
            int32_t fvFp = static_cast<int32_t>(startV * fSrcH * 65536.0f);

            for (int32_t y = minY; y <= maxY; ++y, fvFp += stepVFp)
            {
                int32_t iy = fvFp >> 16;
                iy = clampV ? std::clamp(iy, 0, maskH) : (iy & maskH);
                const uint8_t *texRow = srcRgba + static_cast<size_t>(iy) * srcW * 4u;
                const size_t fbRow = static_cast<size_t>(y) * fb.w + minX;
                uint8_t *dst = fb.rgba.data() + fbRow * 4u;
                uint32_t *zrow = zWrite ? (zb.z.data() + fbRow) : nullptr;
                int32_t fuFp = startUFp;
                for (int32_t x = minX; x <= maxX; ++x, fuFp += stepUFp, dst += 4)
                {
                    int32_t ix = fuFp >> 16;
                    ix = clampU ? std::clamp(ix, 0, maskW) : (ix & maskW);
                    const uint8_t *tp = texRow + static_cast<size_t>(ix) * 4u;
                    if (isDecal)
                    {
                        dst[0] = tp[0]; dst[1] = tp[1]; dst[2] = tp[2];
                        if (writeA) dst[3] = tcc ? tp[3] : static_cast<uint8_t>(ca);
                    }
                    else
                    {
                        const int32_t r = (static_cast<int32_t>(tp[0]) * cr) >> 7;
                        const int32_t g = (static_cast<int32_t>(tp[1]) * cg) >> 7;
                        const int32_t b = (static_cast<int32_t>(tp[2]) * cb) >> 7;
                        dst[0] = static_cast<uint8_t>(r > 255 ? 255 : r);
                        dst[1] = static_cast<uint8_t>(g > 255 ? 255 : g);
                        dst[2] = static_cast<uint8_t>(b > 255 ? 255 : b);
                        if (writeA)
                        {
                            const int32_t a = tcc ? ((static_cast<int32_t>(tp[3]) * ca) >> 7) : ca;
                            dst[3] = static_cast<uint8_t>(a > 255 ? 255 : a);
                        }
                    }
                    if (zrow) zrow[x - minX] = zval;
                }
            }
            m_stats.pixelsWritten += static_cast<uint64_t>(maxX - minX + 1) * static_cast<uint64_t>(maxY - minY + 1);
            return;
        }

        // General sprite fallback (handles blend, alpha test, fog, Highlight, STQ)
        if ((maxX + 1) > fb.maxDrawnX)
            fb.maxDrawnX = maxX + 1;
        const float du = (u1 - u0) / spanX;
        const float dv = (v1t - v0t) / spanY;
        const float startU = u0 + ((static_cast<float>(minX) + 0.5f) - x0f) * du;
        const float startV = v0t + ((static_cast<float>(minY) + 0.5f) - y0f) * dv;
        float tv = startV;
        for (int32_t y = minY; y <= maxY; ++y, tv += dv)
        {
            float tu = startU;
            for (int32_t x = minX; x <= maxX; ++x, tu += du)
            {
                shadePixel(x, y, zval, v3.r, v3.g, v3.b, v3.a, tu, tv, v3.fog, p, fb, zb, tex, rtTex);
            }
        }
    }

    void SoftBackend::rasterTriangle(const GpuVertex &v0, const GpuVertex &v1, const GpuVertex &v2,
                                     const DrawParams &p, SoftBuffer &fb, SoftDepth &zb,
                                     const CachedTexture *tex, const SoftBuffer *rtTex)
    {
        ScissorRect sc;
        if (!clampScissor(p.scissor, fb.w, fb.h, sc))
            return;

        const float area = (v1.x - v0.x) * (v2.y - v0.y) - (v2.x - v0.x) * (v1.y - v0.y);
        if (std::fabs(area) < 1e-6f)
            return;
        const float invArea = 1.0f / area;

        const int32_t minX = std::max(sc.x0, static_cast<int32_t>(std::floor(std::min({v0.x, v1.x, v2.x}))));
        const int32_t maxX = std::min(sc.x1, static_cast<int32_t>(std::ceil(std::max({v0.x, v1.x, v2.x}))));
        const int32_t minY = std::max(sc.y0, static_cast<int32_t>(std::floor(std::min({v0.y, v1.y, v2.y}))));
        const int32_t maxY = std::min(sc.y1, static_cast<int32_t>(std::ceil(std::max({v0.y, v1.y, v2.y}))));

        if (minX > maxX || minY > maxY)
            return;
        if ((maxX + 1) > fb.maxDrawnX)
            fb.maxDrawnX = maxX + 1;

        // Incremental half-space edge stepping (avoids 8 muls + 6 subs per pixel in inner loop).
        const float startX = static_cast<float>(minX) + 0.5f;
        const float startY = static_cast<float>(minY) + 0.5f;
        const float dx0 = (v1.y - v2.y) * invArea;
        const float dy0 = (v2.x - v1.x) * invArea;
        const float dx1 = (v2.y - v0.y) * invArea;
        const float dy1 = (v0.x - v2.x) * invArea;
        float w0Row = ((v1.x - startX) * (v2.y - startY) - (v2.x - startX) * (v1.y - startY)) * invArea;
        float w1Row = ((v2.x - startX) * (v0.y - startY) - (v0.x - startX) * (v2.y - startY)) * invArea;

        const bool useFst = p.key.fst;
        const bool useTex = p.key.tme;
        const bool useFog = p.key.fge;

        for (int32_t y = minY; y <= maxY; ++y, w0Row += dy0, w1Row += dy1)
        {
            float w0 = w0Row;
            float w1 = w1Row;
            for (int32_t x = minX; x <= maxX; ++x, w0 += dx0, w1 += dx1)
            {
                const float w2 = 1.0f - w0 - w1;
                if (w0 < -1e-5f || w1 < -1e-5f || w2 < -1e-5f)
                    continue;

                const float r = w0 * v0.r + w1 * v1.r + w2 * v2.r;
                const float g = w0 * v0.g + w1 * v1.g + w2 * v2.g;
                const float b = w0 * v0.b + w1 * v1.b + w2 * v2.b;
                const float a = w0 * v0.a + w1 * v1.a + w2 * v2.a;
                const float zf = w0 * v0.z + w1 * v1.z + w2 * v2.z;
                const float fog = useFog ? (w0 * v0.fog + w1 * v1.fog + w2 * v2.fog) : 1.0f;

                float u = 0.0f, v = 0.0f;
                if (useTex)
                {
                    if (useFst)
                    {
                        u = w0 * v0.s + w1 * v1.s + w2 * v2.s;
                        v = w0 * v0.t + w1 * v1.t + w2 * v2.t;
                    }
                    else
                    {
                        const float q = w0 * v0.q + w1 * v1.q + w2 * v2.q;
                        const float invQ = (std::fabs(q) > 1e-8f) ? (1.0f / q) : 1.0f;
                        u = (w0 * v0.s + w1 * v1.s + w2 * v2.s) * invQ;
                        v = (w0 * v0.t + w1 * v1.t + w2 * v2.t) * invQ;
                    }
                }
                const uint32_t zval = zf <= 0.0f ? 0u : (zf >= 4294967295.0f ? 4294967295u : static_cast<uint32_t>(zf));
                shadePixel(x, y, zval, r, g, b, a, u, v, fog, p, fb, zb, tex, rtTex);
            }
        }
    }

    void SoftBackend::rasterLine(const GpuVertex &v0, const GpuVertex &v1,
                                 const DrawParams &p, SoftBuffer &fb, SoftDepth &zb,
                                 const CachedTexture *tex, const SoftBuffer *rtTex)
    {
        ScissorRect sc;
        if (!clampScissor(p.scissor, fb.w, fb.h, sc))
            return;
        const float dx = v1.x - v0.x, dy = v1.y - v0.y;
        const int32_t steps = std::max(1, static_cast<int32_t>(std::ceil(std::max(std::fabs(dx), std::fabs(dy)))));
        for (int32_t i = 0; i <= steps; ++i)
        {
            const float t = static_cast<float>(i) / static_cast<float>(steps);
            const int32_t x = static_cast<int32_t>(std::floor(v0.x + dx * t));
            const int32_t y = static_cast<int32_t>(std::floor(v0.y + dy * t));
            if (x < sc.x0 || x > sc.x1 || y < sc.y0 || y > sc.y1)
                continue;
            const float r = v0.r + (v1.r - v0.r) * t;
            const float g = v0.g + (v1.g - v0.g) * t;
            const float b = v0.b + (v1.b - v0.b) * t;
            const float a = v0.a + (v1.a - v0.a) * t;
            const float zf = v0.z + (v1.z - v0.z) * t;
            const float q = v0.q + (v1.q - v0.q) * t;
            const float invQ = (p.key.fst || std::fabs(q) < 1e-8f) ? 1.0f : (1.0f / q);
            const float u = (v0.s + (v1.s - v0.s) * t) * invQ;
            const float v = (v0.t + (v1.t - v0.t) * t) * invQ;
            const float fog = v0.fog + (v1.fog - v0.fog) * t;
            const uint32_t zval = static_cast<uint32_t>(std::clamp<double>(zf, 0.0, 4294967295.0));
            shadePixel(x, y, zval, r, g, b, a, u, v, fog, p, fb, zb, tex, rtTex);
        }
    }

    void SoftBackend::rasterPoint(const GpuVertex &v,
                                  const DrawParams &p, SoftBuffer &fb, SoftDepth &zb,
                                  const CachedTexture *tex, const SoftBuffer *rtTex)
    {
        ScissorRect sc;
        if (!clampScissor(p.scissor, fb.w, fb.h, sc))
            return;
        const int32_t x = static_cast<int32_t>(std::floor(v.x));
        const int32_t y = static_cast<int32_t>(std::floor(v.y));
        if (x < sc.x0 || x > sc.x1 || y < sc.y0 || y > sc.y1)
            return;
        const float invQ = (p.key.fst || std::fabs(v.q) < 1e-8f) ? 1.0f : (1.0f / v.q);
        const uint32_t zval = static_cast<uint32_t>(std::clamp<double>(v.z, 0.0, 4294967295.0));
        shadePixel(x, y, zval, v.r, v.g, v.b, v.a, v.s * invQ, v.t * invQ, v.fog, p, fb, zb, tex, rtTex);
    }
} // namespace hlgs
