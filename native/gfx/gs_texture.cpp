#include "gfx/gs_texture.h"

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
        const uint32_t dbp = (bb >> 32) & 0x3FFFu, dpsm = (bb >> 56) & 63u;
        m_current = nullptr;
        m_need = 0;
        const int cls = psmClass(dpsm);
        if (cls < 0)
            return;
        Upload &u = m_slots[cls][dbp];
        u.bitbltbuf = bb;
        u.trxpos = trxpos;
        u.trxreg = trxreg;
        u.w = trxreg & 0xFFFu;
        u.h = (trxreg >> 32) & 0xFFFu;
        u.psm = dpsm;
        u.bytes.clear();
        u.complete = false;
        m_need = (static_cast<size_t>(u.w) * u.h * bitsPerPixel(dpsm) + 7u) / 8u;
        m_current = &u;
    }

    bool UploadTracker::receive(const uint8_t *data, size_t size)
    {
        if (!m_current)
            return false;
        Upload &u = *m_current;
        const size_t at = u.bytes.size();
        u.bytes.resize(at + size);
        std::memcpy(u.bytes.data() + at, data, size);
        if (u.bytes.size() >= m_need)
        {
            u.complete = true;
            // (8 bytes at a step: far cheaper than decoding and sending the texture to the GPU again)
            uint64_t h = 0x9e3779b97f4a7c15ull ^ u.trxpos ^ (u.trxreg << 1) ^ (static_cast<uint64_t>(u.psm) << 56);
            const size_t n = u.bytes.size();
            for (size_t i = 0; i < n; i += 8)
            {
                uint64_t v = 0;
                std::memcpy(&v, u.bytes.data() + i, n - i < 8 ? n - i : 8);
                h = (h ^ v) * 0xff51afd7ed558ccdull;
                h ^= h >> 29;
            }
            u.hash = h;
            m_current = nullptr;
            return true;
        }
        return false;
    }

    const Upload *UploadTracker::find(int cls, uint32_t dbp) const
    {
        if (cls < 0 || cls >= 8)
            return nullptr;
        const auto it = m_slots[cls].find(dbp);
        return it == m_slots[cls].end() ? nullptr : &it->second;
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
                        if (rowBase + x >= totalBytes) break;
                        rowOut[x] = map[from[rowBase + x]];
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
                        if ((n >> 1) >= totalBytes) break;
                        const uint8_t b = from[n >> 1];
                        rowOut[x] = entry(base + ((n & 1u) ? (b >> 4) : (b & 15u)));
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
