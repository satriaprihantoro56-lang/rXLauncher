#include "gfx/gfx.h"

#include <cstdio>

#if defined(__ANDROID__) || defined(__linux__)
#include <dlfcn.h>
#endif

#if defined(HL_SEAM_EMBED_GSOWN)
extern "C" {
    int Nsun5Gsx_Run(const void *args);
    void Nsun5Gsx_SurfaceChanged(void *window, int width, int height);
    void Nsun5Gsx_SurfaceDestroyed(void);
    void Nsun5Gsx_Stop(void);
    void Nsun5Gsx_SetVideo(const void *video);
    void Nsun5Gsx_SetZeroFg(int multiplier);
    int Nsun5Gsx_PresentRate(void);
    bool Nsun5Gsx_NativeOn(void);
    void Nsun5Gsx_LiveFight(bool live);
    void Nsun5Gsx_WideCamera(bool wide);
    void Nsun5Gsx_GsDump(const char *base, int frames);
}
#endif

namespace hl::gfx
{
    namespace
    {
        struct GsxArgsAbi
        {
            void *ring;
            void *window;
            int width;
            int height;
            const char *root;
            const char *ini;
            const char *renderer;
            float upscale;
            const char *driverDir;
            const char *driverLib;
            const char *hookDir;
        };

        struct GsxVideoAbi
        {
            float upscale;
            int filter;
            float aspect;
            float hudScale;
            int fpsMode;
        };

        class LegacyGsxRenderer final : public Renderer
        {
        public:
            ~LegacyGsxRenderer() override
            {
#if defined(HL_SEAM_LEGACY_GSX) && (defined(__ANDROID__) || defined(__linux__))
                if (m_handle != nullptr)
                {
                    dlclose(m_handle);
                    m_handle = nullptr;
                }
#endif
            }

            bool load(const char *libDir) override
            {
#if defined(HL_SEAM_EMBED_GSOWN)
                (void)libDir;
                m_run = reinterpret_cast<int (*)(const GsxArgsAbi *)>(&Nsun5Gsx_Run);
                m_surfaceChanged = &Nsun5Gsx_SurfaceChanged;
                m_surfaceDestroyed = &Nsun5Gsx_SurfaceDestroyed;
                m_stop = &Nsun5Gsx_Stop;
                m_setVideo = reinterpret_cast<void (*)(const GsxVideoAbi *)>(&Nsun5Gsx_SetVideo);
                m_setZeroFg = &Nsun5Gsx_SetZeroFg;
                m_presentRate = &Nsun5Gsx_PresentRate;
                m_nativeOn = &Nsun5Gsx_NativeOn;
                m_liveFight = &Nsun5Gsx_LiveFight;
                m_wideCamera = &Nsun5Gsx_WideCamera;
                m_gsDump = &Nsun5Gsx_GsDump;
                return true;
#elif defined(HL_SEAM_LEGACY_GSX) && (defined(__ANDROID__) || defined(__linux__))
                if (m_handle != nullptr)
                    return true;
                const char *dir = (libDir != nullptr && libDir[0] != '\0') ? libDir : ".";
                char path[512];
                const char *candidates[] = {
#if defined(HL_JP)
                    "libnsac2port.so",
#else
                    "libnsun5port.so",
#endif
                    "libnsun5.so" };
                for (const char *name : candidates)
                {
                    std::snprintf(path, sizeof(path), "%s/%s", dir, name);
                    m_handle = dlopen(path, RTLD_NOW | RTLD_LOCAL);
                    if (m_handle != nullptr)
                        break;
                }
                if (m_handle == nullptr)
                {
                    std::fprintf(stderr, "[hl::gfx] dlopen renderer failed in %s: %s\n", dir, dlerror());
                    return false;
                }
                m_run = reinterpret_cast<int (*)(const GsxArgsAbi *)>(dlsym(m_handle, "Nsun5Gsx_Run"));
                m_surfaceChanged = reinterpret_cast<void (*)(void *, int, int)>(dlsym(m_handle, "Nsun5Gsx_SurfaceChanged"));
                m_surfaceDestroyed = reinterpret_cast<void (*)()>(dlsym(m_handle, "Nsun5Gsx_SurfaceDestroyed"));
                m_stop = reinterpret_cast<void (*)()>(dlsym(m_handle, "Nsun5Gsx_Stop"));
                m_setVideo = reinterpret_cast<void (*)(const GsxVideoAbi *)>(dlsym(m_handle, "Nsun5Gsx_SetVideo"));
                m_setZeroFg = reinterpret_cast<void (*)(int)>(dlsym(m_handle, "Nsun5Gsx_SetZeroFg"));
                m_presentRate = reinterpret_cast<int (*)()>(dlsym(m_handle, "Nsun5Gsx_PresentRate"));
                m_nativeOn = reinterpret_cast<bool (*)()>(dlsym(m_handle, "Nsun5Gsx_NativeOn"));
                m_liveFight = reinterpret_cast<void (*)(bool)>(dlsym(m_handle, "Nsun5Gsx_LiveFight"));
                m_wideCamera = reinterpret_cast<void (*)(bool)>(dlsym(m_handle, "Nsun5Gsx_WideCamera"));
                m_gsDump = reinterpret_cast<void (*)(const char *, int)>(dlsym(m_handle, "Nsun5Gsx_GsDump"));
                return m_run != nullptr && m_surfaceChanged != nullptr && m_surfaceDestroyed != nullptr && m_stop != nullptr;
#else
                (void)libDir;
                return false;
#endif
            }

            bool init(const InitParams &params) override
            {
                m_args = GsxArgsAbi{
                    params.ring, params.window, params.width, params.height, params.root, params.ini,
                    params.renderer, params.upscale, params.driverDir, params.driverLib, params.hookDir,
                };
                if (m_run == nullptr && !load(params.libDir))
                    return false;
                return m_run != nullptr;
            }

            int run() override { return m_run ? m_run(&m_args) : -1; }
            void stop() override
            {
                if (m_stop)
                    m_stop();
            }
            void onSurfaceChanged(void *window, int width, int height) override
            {
                if (m_surfaceChanged)
                    m_surfaceChanged(window, width, height);
            }
            void onSurfaceDestroyed() override
            {
                if (m_surfaceDestroyed)
                    m_surfaceDestroyed();
            }
            void setVideo(const VideoConfig &cfg) override
            {
                if (!m_setVideo)
                    return;
                const GsxVideoAbi abi{cfg.upscale, cfg.filter, cfg.aspect, cfg.hudScale, cfg.fpsMode};
                m_setVideo(&abi);
            }
            void setZeroFg(int multiplier) override
            {
                if (m_setZeroFg)
                    m_setZeroFg(multiplier);
            }
            int presentRate() const override { return m_presentRate ? m_presentRate() : 50; }
            bool isNativeSceneActive() const override { return m_nativeOn ? m_nativeOn() : false; }
            void setLiveFight(bool live) override
            {
                if (m_liveFight)
                    m_liveFight(live);
            }
            void setWideCamera(bool wide) override
            {
                if (m_wideCamera)
                    m_wideCamera(wide);
            }
            void requestGsDump(const char *base, int frames) override
            {
                if (m_gsDump)
                    m_gsDump(base, frames);
            }
            HostCallbacks callbacks() const override
            {
                return HostCallbacks{m_nativeOn, m_liveFight, m_wideCamera, m_gsDump};
            }

        private:
#if defined(HL_SEAM_LEGACY_GSX) && (defined(__ANDROID__) || defined(__linux__))
            void *m_handle = nullptr;
#endif
            GsxArgsAbi m_args{};
            int (*m_run)(const GsxArgsAbi *) = nullptr;
            void (*m_surfaceChanged)(void *, int, int) = nullptr;
            void (*m_surfaceDestroyed)() = nullptr;
            void (*m_stop)() = nullptr;
            void (*m_setVideo)(const GsxVideoAbi *) = nullptr;
            void (*m_setZeroFg)(int) = nullptr;
            int (*m_presentRate)() = nullptr;
            bool (*m_nativeOn)() = nullptr;
            void (*m_liveFight)(bool) = nullptr;
            void (*m_wideCamera)(bool) = nullptr;
            void (*m_gsDump)(const char *, int) = nullptr;
        };
    }

    std::unique_ptr<Renderer> makeLegacyGsxRenderer()
    {
        return std::make_unique<LegacyGsxRenderer>();
    }
}
