#include <cstdio>
#include "gfx/gs_texture.h"

#include <algorithm>
#include <cstring>

namespace hl::gfx
{
    int UploadTracker::psmClass(uint32_t psm)
    {
        switch (psm)
        {
        case kPsmCt32: return 0;
        case kPsmT8: return 1;
        case kPsmT4: return 2;
        case kPsmT8H: return 3;
        case kPsmT4HH: return 4;
        case kPsmT4HL: return 5;
        case kPsmCt24: return 6;
        case kPsmCt16:
        case kPsmCt16S: return 7;
        default: return -1;
        }
    }

    uint32_t UploadTracker::bitsPerPixel(uint32_t psm)
    {
        switch (psm)
        {
        case kPsmCt32: return 32;
        case kPsmCt24: return 24;
        case kPsmCt16:
        case kPsmCt16S: return 16;
        case kPsmT8:
        case kPsmT8H: return 8;
        default: return 4;
        }
    }

    void UploadTracker::begin(uint64_t bb, uint64_t trxpos, uint64_t trxreg)
    {
        const uint32_t dbp = (bb >> 32) & 0x3FFFu;
        const uint32_t dbw = static_cast<uint32_t>(((bb >> 48) & 0x3Fu) * 64u);
        const uint32_t dpsm = (bb >> 56) & 63u;
        m_current = nullptr;
        m_need = 0;
        const int cls = psmClass(dpsm);
        if (cls < 0)
            return;

        Upload &u = m_slots[cls][dbp];
        m_stripBb = bb;
        m_stripTrxpos = trxpos;
        m_stripTrxreg = trxreg;
        m_stripW = static_cast<uint32_t>(trxreg & 0xFFFu);
        m_stripH = static_cast<uint32_t>((trxreg >> 32) & 0xFFFu);
        m_stripDsax = static_cast<uint32_t>((trxpos >> 32) & 0x7FFu);
        m_stripDsay = static_cast<uint32_t>((trxpos >> 48) & 0x7FFu);
        m_stripDbw = dbw;
        m_stripPsm = dpsm;
        m_stripBytes.clear();

        m_need = (static_cast<size_t>(m_stripW) * m_stripH * bitsPerPixel(dpsm) + 7u) / 8u;
        if (m_need > 0 && m_need <= 16u * 1024u * 1024u)
            m_stripBytes.reserve(m_need);
        m_current = &u;
    }

    bool UploadTracker::receive(const uint8_t *data, size_t size)
    {
        if (!m_current)
            return false;
        const size_t at = m_stripBytes.size();
        m_stripBytes.resize(at + size);
        std::memcpy(m_stripBytes.data() + at, data, size);
        if (m_stripBytes.size() < m_need)
            return false;

        Upload &u = *m_current;
        const uint32_t bpp = bitsPerPixel(m_stripPsm);
        // Only composite genuine multi-tile/strip direct-color uploads (e.g. FMV 16x16 macroblocks or 128x256 strips into dbw >= 256).
        // NEVER widen or composite CLUT uploads (<= 4px tall, or small <= 16px uploads with dbw < 256 such as 16x16 CT32 palettes).
        const bool isTileOffset = (m_stripDsax != 0u || m_stripDsay != 0u);
        const bool isClutSized = !isTileOffset &&
                                 ((m_stripH <= 4u) ||
                                  (m_stripDbw < 256u && m_stripW <= 16u && m_stripH <= 16u));
        const bool isSubStripOfDbw = !isClutSized && m_stripDbw >= 256u &&
                                     m_stripW >= 16u && m_stripH >= 16u &&
                                     (m_stripW < m_stripDbw || m_stripH <= 32u);
        static uint32_t s_fmvDiagLogged = 0;
        const bool isDirectColor = (m_stripPsm <= 2u || m_stripPsm == 10u);
        const bool isLikelyFmv = isTileOffset || (isDirectColor && (m_need >= 4096u || m_stripDbw >= 256u));
        if (s_fmvDiagLogged < 24u && !isClutSized && isLikelyFmv &&
            !(m_stripW == 64u && m_stripH == 32u && !isTileOffset))
        {
            ++s_fmvDiagLogged;
            std::fprintf(stderr, "[hlgs::tex] fmvStrip[%u]: dbw=%u w=%u h=%u dsax=%u dsay=%u dpsm=%u bytes=%zu tile=%d sub=%d next=%d prev=%ux%u(tiled=%d)\n",
                         s_fmvDiagLogged - 1u, m_stripDbw, m_stripW, m_stripH, m_stripDsax, m_stripDsay, m_stripPsm,
                         m_need, isTileOffset ? 1 : 0, isSubStripOfDbw ? 1 : 0,
                         (u.complete && u.tiled && u.psm == m_stripPsm) ? 1 : 0, u.w, u.h, u.tiled ? 1 : 0);
        }
        const bool isNextFrameStrip0 = u.complete && u.tiled && !isClutSized &&
                                       u.psm == m_stripPsm &&
                                       (m_stripDbw == 0u || u.dbw == m_stripDbw) &&
                                       (m_stripW < u.w || m_stripH < u.h) &&
                                       (m_stripW <= u.w && m_stripH <= u.h) &&
                                       (m_stripDbw >= 64u || u.dbw >= 64u);
        const bool canComposite = (bpp >= 8u) && !isClutSized;

        if ((isTileOffset || isSubStripOfDbw || isNextFrameStrip0) && canComposite && m_stripW > 0u && m_stripH > 0u)
        {
            const uint32_t reqW = std::max(m_stripDsax + m_stripW, (m_stripDbw > 0u ? m_stripDbw : m_stripW));
            const uint32_t reqH = m_stripDsay + m_stripH;
            const bool sameCanvas = u.complete && u.psm == m_stripPsm && u.w > 0u && u.h > 0u;
            // Pre-grow FMV canvas height in 256px chunks (min 512 when tiling vertically) to avoid
            // reallocating and memcpying the whole buffer on every 16x16 macroblock strip.
            const uint32_t paddedReqH = (isTileOffset && m_stripH <= 32u && reqH > 16u)
                ? std::max<uint32_t>(512u, ((reqH + 255u) / 256u) * 256u)
                : reqH;
            const uint32_t newW = std::min<uint32_t>(2048u, sameCanvas ? std::max(u.w, reqW) : reqW);
            const uint32_t newH = std::min<uint32_t>(2048u, sameCanvas ? std::max(u.h, paddedReqH) : paddedReqH);

            if (newW > 0u && newH > 0u)
            {
                const size_t dstRowBytes = (static_cast<size_t>(newW) * bpp) / 8u;
                const size_t dstTotalBytes = dstRowBytes * newH;
                if (!sameCanvas || u.w != newW || u.h != newH || u.bytes.size() != dstTotalBytes)
                {
                    std::vector<uint8_t> resized(dstTotalBytes, 0);
                    if (sameCanvas && !u.bytes.empty())
                    {
                        const size_t oldRowBytes = (static_cast<size_t>(u.w) * bpp) / 8u;
                        const size_t copyRow = std::min(oldRowBytes, dstRowBytes);
                        const uint32_t copyRows = std::min(u.h, newH);
                        for (uint32_t y = 0; y < copyRows; ++y)
                        {
                            if (static_cast<size_t>(y) * oldRowBytes + copyRow <= u.bytes.size())
                                std::memcpy(resized.data() + static_cast<size_t>(y) * dstRowBytes,
                                            u.bytes.data() + static_cast<size_t>(y) * oldRowBytes, copyRow);
                        }
                    }
                    u.bytes.swap(resized);
                }

                const size_t srcRowBytes = (static_cast<size_t>(m_stripW) * bpp + 7u) / 8u;
                const size_t dstOffX = (static_cast<size_t>(m_stripDsax) * bpp) / 8u;
                if (m_stripDsax < newW && m_stripDsay < newH)
                {
                    const uint32_t copyW = std::min(m_stripW, newW - m_stripDsax);
                    const uint32_t copyH = std::min(m_stripH, newH - m_stripDsay);
                    const size_t copyBytes = (static_cast<size_t>(copyW) * bpp) / 8u;
                    for (uint32_t y = 0; y < copyH; ++y)
                    {
                        const size_t srcOff = static_cast<size_t>(y) * srcRowBytes;
                        const size_t dstOff = static_cast<size_t>(m_stripDsay + y) * dstRowBytes + dstOffX;
                        if (srcOff + copyBytes <= m_stripBytes.size() && dstOff + copyBytes <= u.bytes.size())
                            std::memcpy(u.bytes.data() + dstOff, m_stripBytes.data() + srcOff, copyBytes);
                    }
                }
                u.bitbltbuf = m_stripBb;
                u.trxpos = 0; // Canvas is now normalized to origin (0,0)
                u.trxreg = static_cast<uint64_t>(newW) | (static_cast<uint64_t>(newH) << 32);
                u.w = newW;
                u.h = newH;
                u.psm = m_stripPsm;
                u.dbw = m_stripDbw;
                u.tiled = true;
                u.complete = true;
            }
        }
        else
        {
            // Fast path: full texture upload replacing previous slot contents directly.
            u.bitbltbuf = m_stripBb;
            u.trxpos = m_stripTrxpos;
            u.trxreg = m_stripTrxreg;
            u.w = m_stripW;
            u.h = m_stripH;
            u.psm = m_stripPsm;
            u.dbw = m_stripDbw;
            u.tiled = false;
            u.bytes.swap(m_stripBytes);
            u.complete = true;
        }

        // Fast hash: incremental for small 16x16 tiled FMV strips so we never re-hash the entire
        // canvas dozens of times per frame (major CPU reduction during FMV audio playback).
        if (u.tiled && isTileOffset && m_stripW <= 32u && m_stripH <= 32u && m_stripBytes.size() <= 4096u)
        {
            uint64_t h = u.hash ^ (static_cast<uint64_t>(m_stripDsax) << 16) ^ (static_cast<uint64_t>(m_stripDsay) << 32) ^ u.trxreg;
            const size_t sn = m_stripBytes.size();
            for (size_t i = 0; i < sn; i += 8u)
            {
                uint64_t v = 0;
                std::memcpy(&v, m_stripBytes.data() + i, sn - i < 8 ? sn - i : 8);
                h = (h ^ v) * 0xff51afd7ed558ccdull;
                h ^= h >> 29;
            }
            u.hash = h;
        }
        else
        {
            uint64_t h = 0x9e3779b97f4a7c15ull ^ u.trxpos ^ (u.trxreg << 1) ^ (static_cast<uint64_t>(u.psm) << 56);
            const size_t n = u.bytes.size();
            const size_t step = (u.tiled && n > 65536u) ? 64u : 8u;
            for (size_t i = 0; i < n; i += step)
            {
                uint64_t v = 0;
                std::memcpy(&v, u.bytes.data() + i, n - i < 8 ? n - i : 8);
                h = (h ^ v) * 0xff51afd7ed558ccdull;
                h ^= h >> 29;
            }
            u.hash = h;
        }
        m_current = nullptr;
        return true;
    }

    const Upload *UploadTracker::find(int cls, uint32_t dbp) const
    {
        if (cls < 0 || cls >= 8)
            return nullptr;
        const auto it = m_slots[cls].find(dbp);
        return it == m_slots[cls].end() ? nullptr : &it->second;
    }

    bool UploadTracker::copySlot(uint32_t sbp, uint32_t spsm, uint32_t dbp, uint32_t dpsm)
    {
        const int scls = psmClass(spsm);
        const int dcls = psmClass(dpsm);
        if (scls < 0 || dcls < 0 || scls != dcls)
            return false;
        const auto it = m_slots[scls].find(sbp);
        if (it == m_slots[scls].end() || !it->second.complete || it->second.bytes.empty())
            return false;
        if (sbp == dbp)
            return true;
        Upload dst = it->second;
        m_slots[dcls][dbp] = std::move(dst);
        return true;
    }

    namespace
    {
        // alpha of a 16 bit or 24 bit pixel (TEXA): AEM makes a black pixel transparent
        inline uint8_t alphaFor(bool bit, uint32_t rgb, const Texa &t)
        {
            if (t.aem && rgb == 0)
                return 0;
            return bit ? t.ta1 : t.ta0;
        }

        void decodeDirect(const Upload &u, uint32_t psm, int w, int h, const Texa &texa, uint8_t *out)
        {
            const uint8_t *from = u.bytes.data();
            const int copyW = (static_cast<uint32_t>(w) < u.w) ? w : static_cast<int>(u.w);
            const int copyH = (static_cast<uint32_t>(h) < u.h) ? h : static_cast<int>(u.h);
            const size_t bpp = (psm == kPsmCt32) ? 4u : ((psm == kPsmCt24) ? 3u : 2u);
            const size_t totalBytes = u.bytes.size();
            for (int y = 0; y < copyH; ++y)
            {
                uint8_t *rowOut = out + static_cast<size_t>(y) * w * 4u;
                for (int x = 0; x < copyW; ++x)
                {
                    const size_t n = static_cast<size_t>(y) * u.w + x;
                    if ((n + 1u) * bpp > totalBytes) break;
                    if (psm == kPsmCt32)
                    {
                        std::memcpy(rowOut, from + n * 4u, 4); // R, G, B, A as the GS holds them
                    }
                    else if (psm == kPsmCt24)
                    {
                        rowOut[0] = from[n * 3u];
                        rowOut[1] = from[n * 3u + 1u];
                        rowOut[2] = from[n * 3u + 2u];
                        rowOut[3] = alphaFor(false, static_cast<uint32_t>(rowOut[0]) | (static_cast<uint32_t>(rowOut[1]) << 8) | (static_cast<uint32_t>(rowOut[2]) << 16), texa);
                    }
                    else
                    {
                        const uint16_t v = static_cast<uint16_t>(from[n * 2u] | (from[n * 2u + 1u] << 8));
                        rowOut[0] = static_cast<uint8_t>((v & 31u) << 3);
                        rowOut[1] = static_cast<uint8_t>(((v >> 5) & 31u) << 3);
                        rowOut[2] = static_cast<uint8_t>(((v >> 10) & 31u) << 3);
                        rowOut[3] = alphaFor((v >> 15) & 1u, v & 0x7FFFu, texa);
                    }
                    rowOut += 4;
                }
            }
        }

        // Decode a 16-bit CT16/CT16S CLUT entry into RGBA8888 (GS alpha 0x80 = 1.0).
        inline uint32_t unpackClut16(const uint8_t *bytes, uint32_t idx, const Texa &texa)
        {
            const uint16_t v = static_cast<uint16_t>(bytes[idx * 2u] | (bytes[idx * 2u + 1u] << 8));
            const uint8_t r = static_cast<uint8_t>((v & 31u) << 3);
            const uint8_t g = static_cast<uint8_t>(((v >> 5) & 31u) << 3);
            const uint8_t b = static_cast<uint8_t>(((v >> 10) & 31u) << 3);
            const uint8_t a = alphaFor((v >> 15) & 1u, v & 0x7FFFu, texa);
            return static_cast<uint32_t>(r) | (static_cast<uint32_t>(g) << 8) |
                   (static_cast<uint32_t>(b) << 16) | (static_cast<uint32_t>(a) << 24);
        }

        // The indexed formats, as hl_native.cpp's decode(): the 8 bit CLUT's own order of blocks swaps bits 3 and 4 of the index.
        void decodeIndexed(const Upload &tex, const Upload &clut, uint32_t psm, uint32_t cpsm, uint32_t csa, const Texa &texa, int w, int h, uint8_t *out)
        {
            const bool is16 = (cpsm == kPsmCt16 || cpsm == kPsmCt16S);
            const uint32_t *palette32 = reinterpret_cast<const uint32_t *>(clut.bytes.data());
            auto entry = [&](uint32_t idx) -> uint32_t {
                return is16 ? unpackClut16(clut.bytes.data(), idx, texa) : palette32[idx];
            };
            uint32_t *to = reinterpret_cast<uint32_t *>(out);
            const uint8_t *from = tex.bytes.data();
            const int copyW = (static_cast<uint32_t>(w) < tex.w) ? w : static_cast<int>(tex.w);
            const int copyH = (static_cast<uint32_t>(h) < tex.h) ? h : static_cast<int>(tex.h);
            const size_t totalBytes = tex.bytes.size();
            const bool fromCt32 = (tex.psm == kPsmCt32) &&
                                  (psm == kPsmT8H || psm == kPsmT4HH || psm == kPsmT4HL);
            if (psm == kPsmT8 || psm == kPsmT8H)
            {
                uint32_t map[256];
                for (uint32_t i = 0; i < 256u; ++i)
                    map[i] = entry((i & 0xE7u) | ((i & 8u) << 1) | ((i & 16u) >> 1));
                for (int y = 0; y < copyH; ++y)
                {
                    const size_t rowBase = static_cast<size_t>(y) * tex.w;
                    uint32_t *rowOut = to + static_cast<size_t>(y) * w;
                    for (int x = 0; x < copyW; ++x)
                    {
                        if (fromCt32)
                        {
                            const size_t off = (rowBase + x) * 4u + 3u;
                            if (off >= totalBytes) break;
                            rowOut[x] = map[from[off]];
                        }
                        else
                        {
                            if (rowBase + x >= totalBytes) break;
                            rowOut[x] = map[from[rowBase + x]];
                        }
                    }
                }
            }
            else
            {
                const uint32_t base = csa * 16u;
                for (int y = 0; y < copyH; ++y)
                {
                    uint32_t *rowOut = to + static_cast<size_t>(y) * w;
                    for (int x = 0; x < copyW; ++x)
                    {
                        const size_t n = static_cast<size_t>(y) * tex.w + x;
                        if (fromCt32)
                        {
                            const size_t off = n * 4u + 3u;
                            if (off >= totalBytes) break;
                            const uint8_t b = from[off];
                            const uint32_t idx = (psm == kPsmT4HH) ? ((b >> 4) & 15u) : (b & 15u);
                            rowOut[x] = entry(base + idx);
                        }
                        else
                        {
                            if ((n >> 1) >= totalBytes) break;
                            const uint8_t b = from[n >> 1];
                            rowOut[x] = entry(base + ((n & 1u) ? (b >> 4) : (b & 15u)));
                        }
                    }
                }
            }
        }
    } // namespace

    TexResult resolveTexture(const UploadTracker &uploads, uint64_t tex0, const Texa &texa, Texture &out)
    {
        const uint32_t tbp = tex0 & 0x3FFFu, psm = (tex0 >> 20) & 63u, tw = (tex0 >> 26) & 15u, th = (tex0 >> 30) & 15u;
        const uint32_t cbp = (tex0 >> 37) & 0x3FFFu, cpsm = (tex0 >> 51) & 15u, csm = (tex0 >> 55) & 1u, csa = (tex0 >> 56) & 31u;
        const int cls = UploadTracker::psmClass(psm);
        if (cls < 0 || tw > 10u || th > 10u)
            return TexResult::BadFormat;
        const int w = 1 << tw, h = 1 << th;
        const Upload *tex = uploads.find(cls, tbp);
        if (!tex && (psm == kPsmT8H || psm == kPsmT4HH || psm == kPsmT4HL))
            tex = uploads.find(0, tbp); // upper byte/nibbles stored inside CT32 alpha
        if (!tex)
            return TexResult::NotUploaded;
        if (!tex->complete || tex->w == 0u || tex->h == 0u || tex->bytes.empty())
            return TexResult::Incomplete;
        const bool indexed = cls >= 1 && cls <= 5;
        out.w = w;
        out.h = h;
        out.rgba.assign(static_cast<size_t>(w) * h * 4u, 0);
        if (!indexed)
        {
            decodeDirect(*tex, psm, w, h, texa, out.rgba.data());
            return TexResult::Ok;
        }
        const bool clut16 = (cpsm == kPsmCt16 || cpsm == kPsmCt16S);
        if (csm != 0u || (cpsm != kPsmCt32 && !clut16))
            return TexResult::NoClut; // CSM2 layout is not read here
        const Upload *clut = uploads.find(clut16 ? 7 : 0, cbp);
        if (!clut)
            return TexResult::NoClut;
        const bool eight = psm == kPsmT8 || psm == kPsmT8H;
        const size_t bpe = clut16 ? 2u : 4u;
        const size_t needClut = (eight ? 256u : (csa * 16u + 16u)) * bpe;
        if (!clut->complete || clut->trxpos != 0u || clut->bytes.size() < needClut)
            return TexResult::Incomplete;
        decodeIndexed(*tex, *clut, psm, cpsm, csa, texa, w, h, out.rgba.data());
        return TexResult::Ok;
    }

    const char *texResultName(TexResult r)
    {
        switch (r)
        {
        case TexResult::Ok: return "ok";
        case TexResult::BadFormat: return "format";
        case TexResult::NotUploaded: return "not uploaded";
        case TexResult::Incomplete: return "incomplete upload";
        case TexResult::NoClut: return "no readable CLUT";
        }
        return "?";
    }
} // namespace hl::gfx
