#pragma once
#include <algorithm>
#include <cstdint>
#include <cstring>
#include <mutex>

#if defined(__ANDROID__)
#include <android/log.h>
#include <android/native_window.h>
#include <cstdio>
#define HLGS_PRES_LOGI(...) do { __android_log_print(ANDROID_LOG_INFO, "HLGS", __VA_ARGS__); std::fprintf(stderr, "I/HLGS: " __VA_ARGS__); std::fputc('\n', stderr); std::fflush(stderr); } while (0)
#define HLGS_PRES_LOGW(...) do { __android_log_print(ANDROID_LOG_WARN, "HLGS", __VA_ARGS__); std::fprintf(stderr, "W/HLGS: " __VA_ARGS__); std::fputc('\n', stderr); std::fflush(stderr); } while (0)
#else
#define HLGS_PRES_LOGI(...) do {} while (0)
#define HLGS_PRES_LOGW(...) do {} while (0)
#endif

namespace hlgs::present
{
    inline std::mutex lock;
    inline void *window = nullptr; // ANativeWindow*
    inline int lastW = 0;
    inline int lastH = 0;
    inline int lastFailLog = 0;
    inline unsigned long long presentedFrames = 0;

    inline void setWindow(void *w)
    {
        std::lock_guard<std::mutex> g(lock);
        if (window == w) return;
#if defined(__ANDROID__)
        if (window)
        {
            ANativeWindow_release(static_cast<ANativeWindow *>(window));
        }
        window = w;
        if (window)
        {
            ANativeWindow_acquire(static_cast<ANativeWindow *>(window));
            HLGS_PRES_LOGI("present: surface attached (%dx%d)",
                           ANativeWindow_getWidth(static_cast<ANativeWindow *>(window)),
                           ANativeWindow_getHeight(static_cast<ANativeWindow *>(window)));
        }
        else
        {
            HLGS_PRES_LOGI("present: surface detached");
        }
#else
        window = w;
#endif
        lastW = 0;
        lastH = 0;
        lastFailLog = 0;
    }

    inline bool hasWindow()
    {
        std::lock_guard<std::mutex> g(lock);
        return window != nullptr;
    }

    inline unsigned long long frameCount()
    {
        std::lock_guard<std::mutex> g(lock);
        return presentedFrames;
    }

    inline void frame(const uint8_t *rgba, int w, int h, int activeW = 0)
    {
        std::lock_guard<std::mutex> g(lock);
        if (!window || !rgba || w <= 0 || h <= 0) return;

#if defined(__ANDROID__)
        auto *win = static_cast<ANativeWindow *>(window);
        // Present the full framebuffer as rendered by the GS backend (no destructive 512x512 crop
        // and no per-frame CPU pixel scan). Aspect ratio scaling is handled by GameActivity's SurfaceView.
        const int srcW = w;
        const int presW = (activeW > 0 && activeW <= w) ? activeW : w;
        // Only reconfigure buffer geometry when resolution actually changes.
        // Calling ANativeWindow_setBuffersGeometry every frame resets SurfaceFlinger
        // buffers and causes severe frame drops & flicker on low-end Android devices.
        if (presW != lastW || h != lastH)
        {
            const int fmtRes = ANativeWindow_setBuffersGeometry(win, presW, h, WINDOW_FORMAT_RGBX_8888);
            if (fmtRes != 0)
            {
                if (lastFailLog < 3)
                {
                    HLGS_PRES_LOGW("present: setBuffersGeometry(%dx%d) failed: %d", presW, h, fmtRes);
                    ++lastFailLog;
                }
                return;
            }
            lastW = presW;
            lastH = h;
            HLGS_PRES_LOGI("present: buffer geometry set to %dx%d (srcW=%d, RGBX_8888)", presW, h, srcW);
        }

        ANativeWindow_Buffer b;
        const int lockRes = ANativeWindow_lock(win, &b, nullptr);
        if (lockRes != 0 || !b.bits)
        {
            if (lastFailLog < 3)
            {
                HLGS_PRES_LOGW("present: ANativeWindow_lock failed: %d", lockRes);
                ++lastFailLog;
            }
            return;
        }

        const int rows = std::min(h, static_cast<int>(b.height));
        const int copyW = std::min(presW, static_cast<int>(b.width));
        const size_t rowBytes = 4u * static_cast<size_t>(copyW);
        auto *dst = static_cast<uint8_t *>(b.bits);

        if (b.stride == presW && copyW == presW && presW == srcW)
        {
            // Fast contiguous single-copy path (PotatoRecomp-style zero-overhead blit)
            std::memcpy(dst, rgba, rowBytes * static_cast<size_t>(rows));
        }
        else
        {
            const size_t dstStrideBytes = 4u * static_cast<size_t>(b.stride);
            const size_t srcStrideBytes = 4u * static_cast<size_t>(srcW);
            for (int y = 0; y < rows; ++y)
            {
                std::memcpy(dst + dstStrideBytes * static_cast<size_t>(y),
                            rgba + srcStrideBytes * static_cast<size_t>(y),
                            rowBytes);
            }
        }

        ANativeWindow_unlockAndPost(win);
        ++presentedFrames;
        if (presentedFrames == 1)
        {
            HLGS_PRES_LOGI("present: first frame posted (%dx%d, srcW=%d)", presW, h, srcW);
        }
#endif
    }
} // namespace hlgs::present
