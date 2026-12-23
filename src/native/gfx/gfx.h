#pragma once

#include <cstdint>
#include <memory>

namespace hl::gfx
{
    struct InitParams
    {
        void *ring = nullptr;
        void *window = nullptr;
        int width = 0;
        int height = 0;
        const char *root = nullptr;
        const char *ini = nullptr;
        const char *renderer = nullptr;
        float upscale = 1.0f;
        const char *driverDir = nullptr;
        const char *driverLib = nullptr;
        const char *hookDir = nullptr;
        const char *libDir = nullptr;
    };

    struct VideoConfig
    {
        float upscale = 1.0f;
        int filter = 0;
        float aspect = 0.0f;
        float hudScale = 1.0f;
        int fpsMode = 0;
    };

    struct HostCallbacks
    {
        bool (*nativeOn)() = nullptr;
        void (*liveFight)(bool live) = nullptr;
        void (*wideCamera)(bool wide) = nullptr;
        void (*gsDump)(const char *base, int frames) = nullptr;
    };

    class Renderer
    {
    public:
        virtual ~Renderer() = default;

        // Opens the backend library and resolves its entry points (before init, so the host can wire callbacks early).
        virtual bool load(const char *libDir) = 0;
        virtual bool init(const InitParams &params) = 0;
        virtual int run() = 0;
        virtual void stop() = 0;

        virtual void onSurfaceChanged(void *window, int width, int height) = 0;
        virtual void onSurfaceDestroyed() = 0;

        virtual void setVideo(const VideoConfig &cfg) = 0;
        virtual void setZeroFg(int multiplier) = 0;
        virtual int presentRate() const = 0;

        virtual bool isNativeSceneActive() const = 0;
        virtual void setLiveFight(bool live) = 0;
        virtual void setWideCamera(bool wide) = 0;
        virtual void requestGsDump(const char *base, int frames) = 0;

        virtual HostCallbacks callbacks() const = 0;
    };

    std::unique_ptr<Renderer> makeLegacyGsxRenderer();
} // namespace hl::gfx
