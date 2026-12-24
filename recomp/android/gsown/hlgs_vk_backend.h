// hlgs_vk_backend: backend Vulkan mandiri (Etapa B1) untuk menggantikan GSDeviceVK ARMSX2.
// Memakai hlgs_state (PipelineKey + DrawParams), hlgs_texcache (LRU RGBA), hlgs_vertex (GpuVertex),
// dan shader shaders/gs_tfx.{vert,frag}.spv.
//
// Dikompilasi dengan -DHLGS_HAS_VULKAN=1 pada Android NDK (atau PC dengan Vulkan SDK).
// Tanpa HLGS_HAS_VULKAN, kelas tetap bisa di-link sebagai stub non-aktif agar build/tes PC tidak gagal.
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
    struct VkBackendConfig
    {
        void *nativeWindow = nullptr; // ANativeWindow* di Android
        int32_t width = 640;
        int32_t height = 448;
        float upscale = 1.0f;
        std::string shaderDir;        // folder berisi gs_tfx.vert.spv & gs_tfx.frag.spv
        bool enableValidation = false;
        size_t texCacheBytes = 64u * 1024u * 1024u;
    };

    struct VkPushConstants
    {
        float invTargetSize[2];
        uint32_t flags;     // bit 0: TME, bit 1: TCC, bit 2: FGE, bit 3: FST, bit 4: alphaTestEnable
        uint32_t tfx;
        float fogColor[3];
        float alphaRef;
        uint32_t alphaOp;
        uint32_t fba;
    };

    static_assert(sizeof(VkPushConstants) == 40, "VkPushConstants must match shaders/gs_tfx.* layout");

    class VkBackend final : public Backend
    {
    public:
        explicit VkBackend(const VkBackendConfig &cfg);
        ~VkBackend() override;

        bool init();
        void shutdown();
        void surfaceChanged(void *nativeWindow, int32_t width, int32_t height);
        void surfaceDestroyed();
        void setAspect(float aspect); // 0 = full screen / ultrawide, >0 = target W/H ratio
        void setWideCamera(bool wide); // true in 3D fights (true widescreen), false in 2D menus (squeeze HUD to 4:3)
        void setHudScale(float hudScale); // (4/3)/effAspect to keep 2D UI proportional on ultrawide
        void setFilter(int filter);   // 0=bilinear, 1=sharp, 2=FXAA, 3=CAS
        void setResPct(int pct);      // 35..200% internal resolution (Vulkan offscreen RT + linear blit)
        void setTargetFps(int fps);   // 0=unlock, or 30/60/90/120/240 Hz cap/pace
        void setVsync(bool enabled); // true=FIFO, false=IMMEDIATE/MAILBOX (recreates swapchain lazily)
        void setFxOff(uint32_t mask); // bit 0=shadow, bit 1=particles, bit 3=glow
        int measuredPresentFps() const;
        bool isReady() const { return m_ready; }

        void draw(const DrawCall &call) override;
        void beginUpload(const Transfer &t) override;
        void upload(const uint8_t *data, uint32_t size) override;
        void endUpload() override;
        void localToLocal(const Transfer &t) override;
        void beginDownload(const Transfer &t) override;
        uint32_t download(uint8_t *dst, uint32_t maxBytes) override;
        void textureFlush() override;
        void vsync(uint8_t field, const PrivRegs &priv) override;
        void flush() override;

        static VkPushConstants makePushConstants(const DrawParams &p, int32_t targetW, int32_t targetH);

    private:
        struct Impl;
        VkBackendConfig m_cfg;
        TextureCache m_tex;
        std::vector<GpuVertex> m_verts;
        bool m_ready = false;
        Impl *m_impl = nullptr;
    };
} // namespace hlgs
