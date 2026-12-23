// hlgs_texcache: cache tekstur di atas hl::gfx::UploadTracker + resolveTexture.
// Menjaga tekstur RGBA hasil decode agar tidak di-decode ulang tiap draw, dengan batas memori LRU
// dan pelacakan halaman render target (FBP) agar tekstur yang sebenarnya render target bisa dikenali backend.
#pragma once
#include <cstdint>
#include <list>
#include <unordered_map>
#include <unordered_set>
#include "hlgs_types.h"
#include "gs_texture.h"

namespace hlgs
{
    struct CachedTexture
    {
        uint64_t keyHash = 0;
        int w = 0, h = 0;
        uint64_t generation = 0;
        uint64_t byteSize = 0;
        std::vector<uint8_t> rgba; // alpha tetap skala GS (0x80 = 1.0)
    };

    class TextureCache
    {
    public:
        explicit TextureCache(size_t maxBytes = 64u * 1024u * 1024u);

        void beginUpload(const Transfer &t);
        void upload(const uint8_t *data, uint32_t size);
        void endUpload();
        void localToLocal(const Transfer &t);
        void flush(); // TEXFLUSH

        // Menandai FBP pernah dipakai sebagai render target (untuk mengenali RT-as-texture di backend GPU).
        void markRenderTarget(uint32_t fbp);
        bool isRenderTarget(uint32_t tbp) const;

        // Mengambil tekstur yang cocok untuk TEX0 + TEXA. Mengembalikan nullptr jika gagal (mis. RT/format belum didukung).
        const CachedTexture *getOrDecode(uint64_t tex0, const hl::gfx::Texa &texa, hl::gfx::TexResult *status = nullptr);

        size_t entryCount() const { return m_entries.size(); }
        size_t byteUsage() const { return m_bytesUsed; }
        uint64_t hits() const { return m_hits; }
        uint64_t uploadSeq() const { return m_uploadSeq; }
        uint64_t misses() const { return m_misses; }

    private:
        struct Entry
        {
            CachedTexture tex;
            std::list<uint64_t>::iterator lruIt;
        };

        void evictIfNeeded();
        static uint64_t makeKey(uint64_t tex0, const hl::gfx::Texa &texa);

        hl::gfx::UploadTracker m_tracker;
        size_t m_maxBytes;
        size_t m_bytesUsed = 0;
        uint64_t m_hits = 0, m_misses = 0;
        uint64_t m_uploadSeq = 1;
        std::list<uint64_t> m_lru;
        std::unordered_map<uint64_t, Entry> m_entries;
        std::unordered_set<uint32_t> m_rtPages; // TBP-aligned: fbp * 32
    };
} // namespace hlgs
