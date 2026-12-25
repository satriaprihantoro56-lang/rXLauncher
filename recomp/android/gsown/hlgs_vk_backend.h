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
        void *nativeWindow = nullptr;
        int32_t width = 640;
        int32_t height = 448;
        float upscale = 1.0f;
        std::string shaderDir;
        std::string customDriverPath;
        std::string customDriverDir;
        std::string customDriverLib;
        std::string customHookDir;
        bool enableValidation = false;
        size_t texCacheBytes = 64u * 1024u * 1024u;
    };

    struct VkPushConstants
    {
        float invTargetSize[2];
        uint32_t flags;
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
        void setAspect(float aspect);
        void setWideCamera(bool wide);
        void setHudScale(float hudScale);
        void setFilter(int filter);
        void setResPct(int pct);
        void setTargetFps(int fps);
        void setVsync(bool enabled);
        void setFxOff(uint32_t mask);
        void setZeroFg(int multiplier);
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
}
