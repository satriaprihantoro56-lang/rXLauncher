// hlgs_soft_backend: backend rasterizer software referensi (CPU) untuk verifikasi B1 di PC tanpa GPU/NDK.
// Menjalankan jalur data identik dengan backend Vulkan: hlgs_state -> hlgs_texcache -> hlgs_vertex -> rasterizer.
// Mendukung render target per FBP, Z-buffer per ZBP, alpha test (KEEP/FB_ONLY/ZB_ONLY/RGB_ONLY), blending,
// color mask, tekstur (nearest/bilinear, clamp/repeat, TFX), fog, localToLocal, download/ReadFIFO2, dan export PPM.
#pragma once
#include <cstdint>
#include <string>
#include <unordered_map>
#include <vector>
#include "hlgs_backend.h"
#include "hlgs_state.h"
#include "hlgs_texcache.h"
#include "hlgs_vertex.h"

namespace hlgs
{
    struct SoftBuffer
    {
        uint32_t fbp = 0;
        int32_t w = 640, h = 448;
        int32_t maxDrawnX = 0; // max X+1 drawn with non-black content (avoids 128px right black bar on 512px screens)
        std::vector<uint8_t> rgba; // w * h * 4, alpha dalam skala GS (0x80 = 1.0)
    };

    struct SoftDepth
    {
        uint32_t zbp = 0;
        int32_t w = 640, h = 448;
        std::vector<uint32_t> z;
    };

    struct SoftStats
    {
        uint64_t drawCalls = 0, droppedDraws = 0, triangles = 0, pixelsWritten = 0;
        uint64_t pixelsFailedZ = 0, pixelsFailedAlpha = 0, rtTextureHits = 0, missingTextures = 0;
        uint64_t vsyncs = 0, uploads = 0, downloads = 0, copies = 0;
    };

    class SoftBackend final : public Backend
    {
    public:
        SoftBackend(int32_t defaultW = 640, int32_t defaultH = 448, size_t texCacheBytes = 64u * 1024u * 1024u);

        void draw(const DrawCall &call) override;
        void beginUpload(const Transfer &t) override;
        void upload(const uint8_t *data, uint32_t size) override;
        void endUpload() override;
        void localToLocal(const Transfer &t) override;
        void beginDownload(const Transfer &t) override;
        uint32_t download(uint8_t *dst, uint32_t maxBytes) override;
        void textureFlush() override;
        void vsync(uint8_t field, const PrivRegs &priv) override;

        const SoftBuffer *findBuffer(uint32_t fbp) const;
        const SoftBuffer *displayBuffer() const;
        int32_t displayActiveWidth(const SoftBuffer *fb) const;
        bool writePpm(uint32_t fbp, const std::string &path) const;

        const SoftStats &stats() const { return m_stats; }
        const TextureCache &texCache() const { return m_tex; }
        void resetStats() { m_stats = {}; }

    private:
        SoftBuffer &getOrCreateBuffer(uint32_t fbp, int32_t w, int32_t h);
        SoftDepth &getOrCreateDepth(uint32_t zbp, int32_t w, int32_t h);
        void rasterSprite(const GpuVertex &v0, const GpuVertex &v3,
                          const DrawParams &p, SoftBuffer &fb, SoftDepth &zb,
                          const CachedTexture *tex, const SoftBuffer *rtTex);
        void rasterTriangle(const GpuVertex &v0, const GpuVertex &v1, const GpuVertex &v2,
                            const DrawParams &p, SoftBuffer &fb, SoftDepth &zb,
                            const CachedTexture *tex, const SoftBuffer *rtTex);
        void rasterLine(const GpuVertex &v0, const GpuVertex &v1,
                        const DrawParams &p, SoftBuffer &fb, SoftDepth &zb,
                        const CachedTexture *tex, const SoftBuffer *rtTex);
        void rasterPoint(const GpuVertex &v,
                         const DrawParams &p, SoftBuffer &fb, SoftDepth &zb,
                         const CachedTexture *tex, const SoftBuffer *rtTex);
        void shadePixel(int32_t x, int32_t y, uint32_t zval,
                        float r, float g, float b, float a,
                        float u, float v, float fog,
                        const DrawParams &p, SoftBuffer &fb, SoftDepth &zb,
                        const CachedTexture *tex, const SoftBuffer *rtTex);

        int32_t m_defaultW, m_defaultH;
        uint32_t m_lastFbp = 0;
        TextureCache m_tex;
        std::unordered_map<uint32_t, SoftBuffer> m_fbs;
        std::unordered_map<uint32_t, SoftDepth> m_zbs;
        std::vector<GpuVertex> m_verts;
        Transfer m_dl{};
        uint64_t m_dlCursor = 0;
        bool m_dlActive = false;
        SoftStats m_stats;
    };
} // namespace hlgs
