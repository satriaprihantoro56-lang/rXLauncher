#include "hlgs_texcache.h"

namespace hlgs
{
    namespace
    {
        inline uint64_t packBitbltbuf(const Transfer &t)
        {
            uint64_t v = 0;
            v |= (static_cast<uint64_t>(t.sbp) & 0x3FFFull) << 0;
            v |= (static_cast<uint64_t>(t.sbw) & 0x3Full) << 16;
            v |= (static_cast<uint64_t>(t.spsm) & 0x3Full) << 24;
            v |= (static_cast<uint64_t>(t.dbp) & 0x3FFFull) << 32;
            v |= (static_cast<uint64_t>(t.dbw) & 0x3Full) << 48;
            v |= (static_cast<uint64_t>(t.dpsm) & 0x3Full) << 56;
            return v;
        }

        inline uint64_t packTrxpos(const Transfer &t)
        {
            uint64_t v = 0;
            v |= (static_cast<uint64_t>(t.ssax) & 0x7FFull) << 0;
            v |= (static_cast<uint64_t>(t.ssay) & 0x7FFull) << 16;
            v |= (static_cast<uint64_t>(t.dsax) & 0x7FFull) << 32;
            v |= (static_cast<uint64_t>(t.dsay) & 0x7FFull) << 48;
            v |= (static_cast<uint64_t>(t.dir) & 0x3ull) << 59;
            return v;
        }

        inline uint64_t packTrxreg(const Transfer &t)
        {
            uint64_t v = 0;
            v |= (static_cast<uint64_t>(t.rrw) & 0xFFFull) << 0;
            v |= (static_cast<uint64_t>(t.rrh) & 0xFFFull) << 32;
            return v;
        }
    } // namespace

    TextureCache::TextureCache(size_t maxBytes) : m_maxBytes(maxBytes) {}

    void TextureCache::beginUpload(const Transfer &t)
    {
        ++m_uploadSeq;
        m_tracker.begin(packBitbltbuf(t), packTrxpos(t), packTrxreg(t));
    }

    void TextureCache::upload(const uint8_t *data, uint32_t size)
    {
        ++m_uploadSeq;
        m_tracker.receive(data, size);
    }

    void TextureCache::endUpload()
    {
        // Upload yang belum lengkap ditolak oleh getOrDecode.
    }

    void TextureCache::localToLocal(const Transfer &t)
    {
        if (m_tracker.copySlot(t.sbp, t.spsm, t.dbp, t.dpsm))
            ++m_uploadSeq;
    }

    void TextureCache::flush()
    {
        // TEXFLUSH only empties the GS's page buffer. Cache entries are keyed by content, so nothing goes stale here.
    }

    void TextureCache::markRenderTarget(uint32_t fbp)
    {
        // Satu halaman FRAME (FBP) = 32 blok TEX0 (TBP).
        m_rtPages.insert(fbp * 32u);
    }

    bool TextureCache::isRenderTarget(uint32_t tbp) const
    {
        return m_rtPages.count(tbp) != 0;
    }

    uint64_t TextureCache::makeKey(uint64_t tex0, const hl::gfx::Texa &texa)
    {
        // Abaikan bit TFx (35..36) dan TCC (34) agar tekstur yang sama dengan fungsi blend berbeda berbagi entri cache.
        constexpr uint64_t kIgnoreMask = (0x7ull << 34);
        uint64_t h = tex0 & ~kIgnoreMask;
        h ^= (static_cast<uint64_t>(texa.ta0) | (static_cast<uint64_t>(texa.ta1) << 8) |
              (static_cast<uint64_t>(texa.aem ? 1u : 0u) << 16)) * 0x9e3779b97f4a7c15ull;
        return h;
    }

    void TextureCache::evictIfNeeded()
    {
        while (m_bytesUsed > m_maxBytes && !m_lru.empty())
        {
            const uint64_t oldest = m_lru.back();
            m_lru.pop_back();
            auto it = m_entries.find(oldest);
            if (it != m_entries.end())
            {
                m_bytesUsed -= static_cast<size_t>(it->second.tex.byteSize);
                m_entries.erase(it);
            }
        }
    }

    const CachedTexture *TextureCache::getOrDecode(uint64_t tex0, const hl::gfx::Texa &texa, hl::gfx::TexResult *status)
    {
        // Kunci = TEX0 + TEXA + isi upload (tekstur dan CLUT): isi sama tidak di-decode ulang, palet yang
        // bergantian dalam satu frame mendapat entri sendiri-sendiri.
        uint64_t key = makeKey(tex0, texa);
        const uint32_t psm = (tex0 >> 20) & 63u;
        const int cls = hl::gfx::UploadTracker::psmClass(psm);
        const uint32_t tbp = tex0 & 0x3FFFu;
        const hl::gfx::Upload *src = cls < 0 ? nullptr : m_tracker.find(cls, tbp);
        if (!src && (psm == hl::gfx::kPsmT8H || psm == hl::gfx::kPsmT4HH || psm == hl::gfx::kPsmT4HL))
            src = m_tracker.find(0, tbp);
        bool ready = src && src->complete;
        if (ready)
        {
            key = (key ^ src->hash) * 0xc4ceb9fe1a85ec53ull;
            if (cls >= 1 && cls <= 5)
            {
                const uint32_t cpsm = (tex0 >> 51) & 15u;
                const int clutCls = (cpsm == hl::gfx::kPsmCt16 || cpsm == hl::gfx::kPsmCt16S) ? 7 : 0;
                const hl::gfx::Upload *clut = m_tracker.find(clutCls, (tex0 >> 37) & 0x3FFFu);
                ready = clut && clut->complete;
                if (ready)
                    key = (key ^ clut->hash) * 0x9e3779b97f4a7c15ull;
            }
        }
        auto it = m_entries.find(key);
        if (ready && it != m_entries.end())
        {
            ++m_hits;
            m_lru.splice(m_lru.begin(), m_lru, it->second.lruIt);
            if (status)
                *status = hl::gfx::TexResult::Ok;
            return &it->second.tex;
        }

        hl::gfx::Texture decoded;
        const hl::gfx::TexResult res = hl::gfx::resolveTexture(m_tracker, tex0, texa, decoded);
        if (status)
            *status = res;
        if (res != hl::gfx::TexResult::Ok || !ready)
            return nullptr;

        ++m_misses;
        if (it != m_entries.end())
        {
            m_bytesUsed -= static_cast<size_t>(it->second.tex.byteSize);
            m_lru.erase(it->second.lruIt);
            m_entries.erase(it);
        }

        const uint64_t sz = decoded.rgba.size();
        m_lru.push_front(key);
        Entry e;
        e.tex.keyHash = key;
        e.tex.w = decoded.w;
        e.tex.h = decoded.h;
        e.tex.generation = 1;
        e.tex.byteSize = sz;
        e.tex.rgba = std::move(decoded.rgba);
        e.lruIt = m_lru.begin();

        auto [insIt, ok] = m_entries.emplace(key, std::move(e));
        (void)ok;
        m_bytesUsed += static_cast<size_t>(sz);
        evictIfNeeded();
        auto checkIt = m_entries.find(key);
        return checkIt != m_entries.end() ? &checkIt->second.tex : nullptr;
    }
} // namespace hlgs
