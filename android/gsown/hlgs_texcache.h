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
        std::vector<uint8_t> rgba;
    };

    class TextureCache
    {
    public:
        explicit TextureCache(size_t maxBytes = 64u * 1024u * 1024u);

        void beginUpload(const Transfer &t);
        void upload(const uint8_t *data, uint32_t size);
        void endUpload();
        void localToLocal(const Transfer &t);
        void flush();

        void markRenderTarget(uint32_t fbp);
        bool isRenderTarget(uint32_t tbp) const;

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
        std::unordered_set<uint32_t> m_rtPages;
    };
}
