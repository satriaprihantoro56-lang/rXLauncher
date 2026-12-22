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
            for (int y = 0; y < h; ++y)
            {
                for (int x = 0; x < w; ++x)
                {
                    const size_t n = static_cast<size_t>(y) * u.w + x;
                    if (psm == kPsmCt32)
                    {
                        std::memcpy(out, from + n * 4, 4); // R, G, B, A as the GS holds them
                    }
                    else if (psm == kPsmCt24)
                    {
                        out[0] = from[n * 3];
                        out[1] = from[n * 3 + 1];
                        out[2] = from[n * 3 + 2];
                        out[3] = alphaFor(false, static_cast<uint32_t>(out[0]) | (static_cast<uint32_t>(out[1]) << 8) | (static_cast<uint32_t>(out[2]) << 16), texa);
                    }
                    else
                    {
                        const uint16_t v = static_cast<uint16_t>(from[n * 2] | (from[n * 2 + 1] << 8));
                        out[0] = static_cast<uint8_t>((v & 31u) << 3);
                        out[1] = static_cast<uint8_t>(((v >> 5) & 31u) << 3);
                        out[2] = static_cast<uint8_t>(((v >> 10) & 31u) << 3);
                        out[3] = alphaFor((v >> 15) & 1u, v & 0x7FFFu, texa);
                    }
                    out += 4;
                }
            }
        }

        // The indexed formats, as hl_native.cpp's decode(): the 8 bit CLUT's own order of blocks swaps bits 3 and 4 of the index.
        void decodeIndexed(const Upload &tex, const Upload &clut, uint32_t psm, uint32_t csa, int w, int h, uint8_t *out)
        {
            const uint32_t *palette = reinterpret_cast<const uint32_t *>(clut.bytes.data());
            uint32_t *to = reinterpret_cast<uint32_t *>(out);
            const uint8_t *from = tex.bytes.data();
            if (psm == kPsmT8 || psm == kPsmT8H)
            {
                uint32_t map[256];
                for (uint32_t i = 0; i < 256u; ++i)
                    map[i] = palette[(i & 0xE7u) | ((i & 8u) << 1) | ((i & 16u) >> 1)];
                for (int y = 0; y < h; ++y)
                {
                    const uint8_t *row = from + static_cast<size_t>(y) * tex.w;
                    for (int x = 0; x < w; ++x)
                        *to++ = map[row[x]];
                }
            }
            else
            {
                const uint32_t base = csa * 16u;
                for (int y = 0; y < h; ++y)
                    for (int x = 0; x < w; ++x)
                    {
                        const size_t n = static_cast<size_t>(y) * tex.w + x;
                        const uint8_t b = from[n >> 1];
                        *to++ = palette[base + ((n & 1u) ? (b >> 4) : (b & 15u))];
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
        if (!tex->complete || tex->trxpos != 0u || tex->w < static_cast<uint32_t>(w) || tex->h < static_cast<uint32_t>(h))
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
        if (csm != 0u || cpsm != kPsmCt32)
            return TexResult::NoClut; // CSM2 and 16 bit CLUTs: their layout is not read here
        const Upload *clut = uploads.find(0, cbp);
        if (!clut)
            return TexResult::NoClut;
        const bool eight = psm == kPsmT8 || psm == kPsmT8H;
        if (!clut->complete || clut->trxpos != 0u || clut->bytes.size() < (eight ? 1024u : (csa * 16u + 16u) * 4u))
            return TexResult::Incomplete;
        decodeIndexed(*tex, *clut, psm, csa, w, h, out.rgba.data());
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
