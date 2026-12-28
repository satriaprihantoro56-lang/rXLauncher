#include <algorithm>
#include <atomic>
#include <cctype>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <exception>
#include <future>
#include <memory>
#include <thread>
#include <mutex>
#include <string>
#include <unistd.h>

#if defined(__ANDROID__)
#include <android/log.h>
#include <sys/system_properties.h>
#define HLGS_LOGI(...) do { __android_log_print(ANDROID_LOG_INFO, "HLGS", __VA_ARGS__); std::fprintf(stderr, "I/HLGS: " __VA_ARGS__); std::fputc('\n', stderr); std::fflush(stderr); } while (0)
#define HLGS_LOGW(...) do { __android_log_print(ANDROID_LOG_WARN, "HLGS", __VA_ARGS__); std::fprintf(stderr, "W/HLGS: " __VA_ARGS__); std::fputc('\n', stderr); std::fflush(stderr); } while (0)
#define HLGS_LOGE(...) do { __android_log_print(ANDROID_LOG_ERROR, "HLGS", __VA_ARGS__); std::fprintf(stderr, "E/HLGS: " __VA_ARGS__); std::fputc('\n', stderr); std::fflush(stderr); } while (0)
#else
#define HLGS_LOGI(...) do { std::fprintf(stderr, "I/HLGS: " __VA_ARGS__); std::fputc('\n', stderr); } while (0)
#define HLGS_LOGW(...) do { std::fprintf(stderr, "W/HLGS: " __VA_ARGS__); std::fputc('\n', stderr); } while (0)
#define HLGS_LOGE(...) do { std::fprintf(stderr, "E/HLGS: " __VA_ARGS__); std::fputc('\n', stderr); } while (0)
#endif

#include "hlgs_layout.h"
#include "hlgs_frontend.h"
#include "hlgs_null_backend.h"
#include "hlgs_present.h"
#include "hlgs_ring.h"
#include "hlgs_soft_backend.h"
#include "hlgs_stream.h"
#include "hlgs_vk_backend.h"
#include "ps2_live_ring.h"

#if defined(HLGS_HAS_RR)
#include "hlgs_rr_backend.h"
#include "runtime/gs/gs_cpu_backend.h"
#if defined(PS2X_HAS_DILIGENT_GS)
#if __has_include("runtime/gs/gs_diligent_backend.h")
#include "runtime/gs/gs_diligent_backend.h"
#endif
std::unique_ptr<GSRasterBackend> CreateDiligentGSBackend(const char *api);
#endif
#endif

namespace hlgs
{
    extern std::atomic<int> g_liveFrameGen;
    extern std::atomic<int> g_liveVblankUs;
    extern std::atomic<uint32_t> g_gamePictures;
    extern std::atomic<bool> g_liveAccurate;
}

namespace
{
    std::atomic<bool> g_stop{false};
    std::atomic<bool> g_hold{false};
    std::atomic<bool> g_wideCamera{false};
    std::string g_customDriverPath;
    std::string g_customDriverDir;
    std::string g_customDriverLib;
    std::string g_customHookDir;
    std::atomic<bool> g_liveFight{false};
    std::atomic<int> g_zeroFg{0};
    std::atomic<bool> g_dynRes{true};
    std::atomic<float> g_resScale{1.0f};
    std::atomic<float> g_videoAspect{0.0f};
    std::atomic<float> g_videoHudScale{1.0f};
    std::atomic<int> g_videoFilter{0};
    std::atomic<int> g_videoFpsMode{60};
    std::atomic<int> g_videoResPct{100};
    std::atomic<int> g_videoVsync{0};
    std::atomic<uint32_t> g_videoFxOff{0};
    std::atomic<int> g_maxFramesInFlight{2};

    std::mutex g_vkLock;
    hlgs::VkBackend *g_vk = nullptr;

    struct DynResController
    {
        float currentScale = 1.0f;
        float minScale = 0.5f;
        float maxScale = 1.0f;
        double emaFrameMs = 16.6;
        int framesSinceAdjust = 0;

        void configure(float baseScale, bool enabled)
        {
            maxScale = std::clamp(baseScale, 0.5f, 3.0f);
            minScale = std::min(maxScale, 0.5f);
            currentScale = enabled ? std::min(maxScale, 1.0f) : maxScale;
            emaFrameMs = 16.6;
            framesSinceAdjust = 0;
        }

        float update(double frameMs, bool enabled)
        {
            if (!enabled) return maxScale;
            emaFrameMs = emaFrameMs * 0.85 + frameMs * 0.15;
            ++framesSinceAdjust;
            if (framesSinceAdjust < 20) return currentScale;
            framesSinceAdjust = 0;
            if (emaFrameMs > 24.0 && currentScale > minScale)
            {
                currentScale = std::max(minScale, currentScale - 0.125f);
                HLGS_LOGI("dynres: ema=%.1fms -> scale=%.3f", emaFrameMs, static_cast<double>(currentScale));
            }
            else if (emaFrameMs < 13.5 && currentScale < maxScale)
            {
                currentScale = std::min(maxScale, currentScale + 0.125f);
                HLGS_LOGI("dynres: ema=%.1fms -> scale=%.3f", emaFrameMs, static_cast<double>(currentScale));
            }
            return currentScale;
        }
    };

    std::string g_bootLogPath;
    std::mutex g_bootLogMtx;

    void bootLog(const char *msg)
    {
        if (g_bootLogPath.empty() || !msg) return;
        std::lock_guard<std::mutex> lk(g_bootLogMtx);
        if (FILE *fp = std::fopen(g_bootLogPath.c_str(), "a"))
        {
            std::fprintf(fp, "[hlgs] %s\n", msg);
            std::fflush(fp);
            std::fclose(fp);
        }
    }

    std::string baseRoot(const char *root)
    {
        if (!root || !root[0]) return {};
        std::string s(root);
        while (s.size() > 1 && s.back() == '/') s.pop_back();
        const std::string suffix = "/gsx";
        if (s.size() > suffix.size() && s.compare(s.size() - suffix.size(), suffix.size(), suffix) == 0)
            s.resize(s.size() - suffix.size());
        return s;
    }

    void writeActiveRenderer(const char *root, const char *label)
    {
        const std::string base = baseRoot(root);
        if (base.empty() || !label) return;
        const std::string path = base + "/active_renderer.txt";
        if (FILE *fp = std::fopen(path.c_str(), "w"))
        {
            std::fputs(label, fp);
            std::fclose(fp);
        }
    }

    int readVkProbeCache(const char *root)
    {
        if (!root || !root[0]) return 0;
        const std::string base = baseRoot(root); if (base.empty()) return 0; const std::string path = base + "/vk_probe_v6.txt";
        if (FILE *fp = std::fopen(path.c_str(), "r"))
        {
            char buf[32] = {};
            const size_t n = std::fread(buf, 1, sizeof(buf) - 1, fp);
            std::fclose(fp);
            if (n > 0)
            {
                if (std::strncmp(buf, "ok", 2) == 0) return 1;
                if (std::strncmp(buf, "fail2", 5) == 0) return -1;
            }
        }
        return 0;
    }

    void writeVkProbeCache(const char *root, bool ok)
    {
        if (!root || !root[0]) return;
        const std::string base = baseRoot(root); if (base.empty()) return; const std::string path = base + "/vk_probe_v6.txt";
        bool failedBefore = false;
        if (FILE *old = std::fopen(path.c_str(), "r"))
        {
            char b[8] = {};
            failedBefore = std::fread(b, 1, 7, old) >= 4 && std::strncmp(b, "fail", 4) == 0;
            std::fclose(old);
        }
        if (FILE *fp = std::fopen(path.c_str(), "w"))
        {
            std::fputs(ok ? "ok" : (failedBefore ? "fail2" : "fail"), fp);
            std::fclose(fp);
        }
    }

    bool isMaliGpu(const char *root)
    {
        const std::string candidates[2] = {baseRoot(root), root && root[0] ? std::string(root) : std::string()};
        for (const auto &dir : candidates)
        {
            if (dir.empty()) continue;
            const std::string p = dir + "/gpu_name.txt";
            if (FILE *fp = std::fopen(p.c_str(), "r"))
            {
                char buf[256] = {};
                const size_t n = std::fread(buf, 1, sizeof(buf) - 1, fp);
                std::fclose(fp);
                if (n > 0)
                {
                    std::string s(buf, n);
                    std::transform(s.begin(), s.end(), s.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
                    if (s.find("mali") != std::string::npos) return true;
                }
            }
        }
#if defined(__ANDROID__)
        const char *props[2] = {"ro.hardware.egl", "ro.hardware.vulkan"};
        for (const char *pn : props)
        {
            char prop[PROP_VALUE_MAX] = {};
            if (__system_property_get(pn, prop) > 0)
            {
                std::string s(prop);
                std::transform(s.begin(), s.end(), s.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
                if (s.find("mali") != std::string::npos) return true;
            }
        }
#endif
        return false;
    }

    bool envFlag(const char *name, bool defaultVal)
    {
        const char *v = std::getenv(name);
        if (!v || !v[0]) return defaultVal;
        return std::strcmp(v, "1") == 0 || std::strcmp(v, "true") == 0 || std::strcmp(v, "on") == 0;
    }

    std::string chooseMode()
    {
        if (const char *m = std::getenv("HL_GS_MODE"))
        {
            if (m[0]) return m;
        }
#if defined(HLGS_HAS_VULKAN)
        return "vulkan";
#else
        return "soft";
#endif
    }

#if defined(HLGS_HAS_RR)
    std::unique_ptr<hlgs::Backend> makeRr(std::unique_ptr<GSRasterBackend> raster)
    {
        auto rr = std::make_unique<hlgs::RrBackend>(std::move(raster));
        rr->setFrameSink([](const auto &f) {
            hlgs::present::frame(f.pixels.data(), f.width, f.height);
        });
        return rr;
    }
#endif

    std::unique_ptr<hlgs::Backend> makeBackend(const std::string &mode, void *window, int width, int height,
                                               const char *root, float upscale, hlgs::VkBackend **vkOut,
                                               hlgs::SoftBackend **softOut)
    {
        const int w = width > 0 ? width : 640;
        const int h = height > 0 ? height : 448;
        if (vkOut) *vkOut = nullptr;
        if (softOut) *softOut = nullptr;

        if (mode == "survey")
        {
            HLGS_LOGW("explicit survey mode requested (no visual output)");
            return std::make_unique<hlgs::SurveyBackend>();
        }

#if defined(HLGS_HAS_RR)
#if defined(PS2X_HAS_DILIGENT_GS)
        if (mode == "rr-vulkan")
        {
            setenv("PS2_GS_GPU", "vulkan", 0);
            setenv("PS2_GS_HW", "0", 0);
            setenv("PS2_HW_SHARE", "0", 0);
            for (const char *flag : {
                     "PS2_GS_GPU_ASYNC_PRESENT",
                     "PS2_GS_ASYNC_LOCAL_COPY",
                     "PS2_GS_ASYNC_TEXFLUSH",
                     "PS2_GS_DEPTH_PREFETCH",
                     "PS2_GS_NO_DRAW_DEBUG",
                     "PS2_GRAPHICS_THREADS",
                 })
            {
                setenv(flag, "1", 0);
            }
            const bool hwMode = envFlag("PS2_GS_HW", false);
            HLGS_LOGI("rr-vulkan: creating Diligent backend (PS2_GS_HW=%d, PS2_HW_SHARE=%s)",
                      hwMode ? 1 : 0, std::getenv("PS2_HW_SHARE") ? std::getenv("PS2_HW_SHARE") : "unset");

            auto raster = CreateDiligentGSBackend("vulkan");
            if (raster)
            {
                struct InitSlot {
                    std::atomic<bool> abandoned{false};
                    std::mutex mtx;
                    std::unique_ptr<hlgs::Backend> backend;
                    std::string error;
                };
                auto sharedRes = std::make_shared<InitSlot>();
                auto doneFlag = std::make_shared<std::promise<bool>>();
                auto fut = doneFlag->get_future();
                GSRasterBackend *rawPtr = raster.release();
                std::thread([rawPtr, sharedRes, doneFlag]() {
                    try {
                        auto rr = makeRr(std::unique_ptr<GSRasterBackend>(rawPtr));
                        std::lock_guard<std::mutex> lk(sharedRes->mtx);
                        if (!sharedRes->abandoned.load(std::memory_order_acquire)) {
                            sharedRes->backend = std::move(rr);
                        }
                        doneFlag->set_value(true);
                    } catch (const std::exception &e) {
                        {
                            std::lock_guard<std::mutex> lk(sharedRes->mtx);
                            sharedRes->error = e.what() ? e.what() : "std::exception";
                        }
                        try { doneFlag->set_value(false); } catch (...) {}
                    } catch (...) {
                        {
                            std::lock_guard<std::mutex> lk(sharedRes->mtx);
                            sharedRes->error = "unknown non-std exception";
                        }
                        try { doneFlag->set_value(false); } catch (...) {}
                    }
                }).detach();

                const auto tProbeStart = std::chrono::steady_clock::now();
                const int timeoutMs = isMaliGpu(root) ? 20000 : 10000;
                const auto waitStatus = fut.wait_for(std::chrono::milliseconds(timeoutMs));
                const bool initOk = (waitStatus == std::future_status::ready) && fut.get();
                if (initOk)
                {
                    std::lock_guard<std::mutex> lk(sharedRes->mtx);
                    if (sharedRes->backend) {
                        const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - tProbeStart).count();
                        writeVkProbeCache(root, true);
                        writeActiveRenderer(root, hwMode ? "Vulkan HW (GPU)" : "Vulkan (GPU)");
                        HLGS_LOGI("backend active: rr-vulkan (PS2_GS_HW=%d, init %.0f ms)", hwMode ? 1 : 0, ms);
                        bootLog(hwMode ? "rr-vulkan HW active (GPU)" : "rr-vulkan active (GPU)");
                        return std::move(sharedRes->backend);
                    }
                }
                std::string initErr;
                {
                    std::lock_guard<std::mutex> lk(sharedRes->mtx);
                    sharedRes->abandoned.store(true, std::memory_order_release);
                    initErr = sharedRes->error;
                }
                writeVkProbeCache(root, false);
                if (waitStatus == std::future_status::timeout)
                {
                    HLGS_LOGW("rr-vulkan Initialize() timed out (>%dms); cached fail & falling back to soft CPU renderer", timeoutMs);
                    bootLog("rr-vulkan timed out -> SoftBackend CPU");
                }
                else
                {
                    HLGS_LOGE("rr-vulkan Initialize() failed: %s; cached fail & falling back to soft CPU renderer",
                              initErr.empty() ? "unknown error" : initErr.c_str());
                    std::string bmsg = "rr-vulkan failed: " + (initErr.empty() ? std::string("unknown") : initErr);
                    bootLog(bmsg.c_str());
                }
                const int softW = 640;
                const int softH = 512;
                writeActiveRenderer(root, "Software (CPU)");
                HLGS_LOGI("backend active: soft CPU fallback (%dx%d)", softW, softH);
                auto softOwned = std::make_unique<hlgs::SoftBackend>(softW, softH);
                if (softOut) *softOut = softOwned.get();
                return softOwned;
            }
            HLGS_LOGW("CreateDiligentGSBackend(\"vulkan\") failed, trying fallback");
        }
#endif
        if (mode == "rr-cpu")
        {
            HLGS_LOGI("backend active: rr-cpu (GSCpuBackend)");
            return makeRr(std::make_unique<GSCpuBackend>());
        }
#endif

#if defined(HLGS_HAS_VULKAN)
        if (mode == "vulkan")
        {
            hlgs::VkBackendConfig cfg{};
            cfg.nativeWindow = window;
            cfg.width = w;
            cfg.height = h;
            cfg.upscale = upscale;
            if (root && root[0])
                cfg.shaderDir = baseRoot(root) + "/shaders";
            cfg.customDriverPath = g_customDriverPath;
            cfg.customDriverDir = g_customDriverDir;
            cfg.customDriverLib = g_customDriverLib;
            cfg.customHookDir = g_customHookDir;
            cfg.enableValidation = envFlag("HL_VK_VALIDATION", false);

            auto vkOwned = std::make_unique<hlgs::VkBackend>(cfg);
            if (vkOwned->init())
            {
                vkOwned->setAspect(g_videoAspect.load(std::memory_order_relaxed));
                vkOwned->setWideCamera(g_wideCamera.load(std::memory_order_relaxed));
                vkOwned->setHudScale(g_videoHudScale.load(std::memory_order_relaxed));
                vkOwned->setFilter(g_videoFilter.load(std::memory_order_relaxed));
                vkOwned->setResPct(g_videoResPct.load(std::memory_order_relaxed));
                vkOwned->setTargetFps(g_videoFpsMode.load(std::memory_order_relaxed));
                vkOwned->setVsync(g_videoVsync.load(std::memory_order_relaxed) != 0);
                vkOwned->setFxOff(g_videoFxOff.load(std::memory_order_relaxed));
                writeActiveRenderer(root, "Vulkan Standalone (GPU)");
                HLGS_LOGI("backend active: standalone Vulkan GPU (%dx%d)", w, h);
                bootLog("standalone Vulkan GPU active");
                if (vkOut) *vkOut = vkOwned.get();
                return vkOwned;
            }
            HLGS_LOGW("standalone VkBackend init() failed; falling back to SoftBackend CPU");
            bootLog("standalone Vulkan failed -> SoftBackend CPU");
        }
#endif

        const int softW = 640;
        const int softH = 512;
        writeActiveRenderer(root, "Software (CPU)");
        HLGS_LOGI("backend active: soft CPU fallback (%dx%d)", softW, softH);
        auto softOwned = std::make_unique<hlgs::SoftBackend>(softW, softH);
        if (softOut) *softOut = softOwned.get();
        return softOwned;
    }
}

extern "C"
{
    struct Nsun5GsxArgs
    {
        void *ring;
        void *window;
        int width, height;
        const char *root;
        const char *ini;
        const char *renderer;
        float upscale;
        const char *driverDir;
        const char *driverLib;
        const char *hookDir;
    };

    __attribute__((visibility("default"))) bool Nsun5Gsx_NativeOn() { return true; }
    __attribute__((visibility("default"))) void Nsun5Gsx_WideCamera(bool wide)
    {
        g_wideCamera.store(wide, std::memory_order_relaxed);
        std::lock_guard<std::mutex> lock(g_vkLock);
        if (g_vk)
            g_vk->setWideCamera(wide);
    }
    __attribute__((visibility("default"))) void Nsun5Gsx_Stretch(bool on)
    {
        std::lock_guard<std::mutex> lock(g_vkLock);
        if (g_vk)
            g_vk->setStretch(on);
    }
    __attribute__((visibility("default"))) void Nsun5Gsx_LiveFight(bool live) { g_liveFight.store(live, std::memory_order_relaxed); }
    __attribute__((visibility("default"))) int Nsun5Gsx_PresentRate()
    {
        {
            std::lock_guard<std::mutex> lock(g_vkLock);
            if (g_vk)
            {
                const int measured = g_vk->measuredPresentFps();
                if (measured > 0) return measured;
            }
        }
        return g_videoFpsMode.load(std::memory_order_relaxed);
    }

    struct GsxVideoCfg
    {
        float upscale;
        int filter;
        float aspect;
        float hudScale;
        int fpsMode;
    };

    __attribute__((visibility("default"))) void Nsun5Gsx_SetVideo(const void *ptr)
    {
        if (!ptr) return;
        const auto *v = static_cast<const GsxVideoCfg *>(ptr);
        if (v->upscale >= 0.5f && v->upscale <= 8.0f)
            g_resScale.store(v->upscale, std::memory_order_release);
        g_videoFilter.store(v->filter, std::memory_order_release);
        g_videoAspect.store(v->aspect, std::memory_order_release);
        const int fpsMode = hlgs::layout::sanitizeFps(v->fpsMode);
        g_videoFpsMode.store(fpsMode, std::memory_order_release);
        {
            std::lock_guard<std::mutex> lock(g_vkLock);
            if (g_vk)
            {
                g_vk->setAspect(v->aspect);
                g_vk->setHudScale(v->hudScale);
                g_vk->setFilter(v->filter);
                g_vk->setTargetFps(fpsMode);
            }
        }
        g_videoHudScale.store(v->hudScale, std::memory_order_release);
        HLGS_LOGI("SetVideo: scale=%.2f filter=%d aspect=%.3f hudScale=%.3f fps=%d wideCam=%d",
                  static_cast<double>(v->upscale), v->filter,
                  static_cast<double>(v->aspect), static_cast<double>(v->hudScale),
                  v->fpsMode, g_wideCamera.load(std::memory_order_relaxed) ? 1 : 0);
    }

    __attribute__((visibility("default"))) void Nsun5Gsx_SetZeroFg(int multiplier)
    {
        g_zeroFg.store(multiplier >= 2 && multiplier <= 4 ? multiplier : 0, std::memory_order_release);
    }

    __attribute__((visibility("default"))) void Nsun5Gsx_SetResPct(int pct)
    {
        const int eff = std::clamp(pct, 20, 200);
        g_videoResPct.store(eff, std::memory_order_release);
        std::lock_guard<std::mutex> lock(g_vkLock);
        if (g_vk) g_vk->setResPct(eff);
    }

    __attribute__((visibility("default"))) void Nsun5Gsx_SetVsync(int enabled)
    {
        const int eff = enabled != 0 ? 1 : 0;
        g_videoVsync.store(eff, std::memory_order_release);
        std::lock_guard<std::mutex> lock(g_vkLock);
        if (g_vk) g_vk->setVsync(eff != 0);
    }

    __attribute__((visibility("default"))) void Nsun5Gsx_SetFrameGen(int n)
    {
        hlgs::g_liveFrameGen.store((n >= 2 && n <= 4) || (n >= 12 && n <= 14) ? n : 1, std::memory_order_relaxed);
    }

    __attribute__((visibility("default"))) void Nsun5Gsx_SetVblankUs(int us)
    {
        hlgs::g_liveVblankUs.store(us > 0 ? us : 0, std::memory_order_relaxed);
    }

    __attribute__((visibility("default"))) uint32_t Nsun5Gsx_GamePictures()
    {
        return hlgs::g_gamePictures.load(std::memory_order_relaxed);
    }

    __attribute__((visibility("default"))) void Nsun5Gsx_SetAccurate(int on)
    {
        hlgs::g_liveAccurate.store(on != 0, std::memory_order_relaxed);
    }

    __attribute__((visibility("default"))) void Nsun5Gsx_SetFxOff(uint32_t mask)
    {
        g_videoFxOff.store(mask, std::memory_order_release);
        std::lock_guard<std::mutex> lock(g_vkLock);
        if (g_vk) g_vk->setFxOff(mask);
    }

    __attribute__((visibility("default"))) void Nsun5Gsx_SetResolutionScale(float scale)
    {
        g_resScale.store(std::clamp(scale, 0.5f, 3.0f), std::memory_order_release);
    }

    __attribute__((visibility("default"))) void Nsun5Gsx_SetDynamicRes(int enabled)
    {
        g_dynRes.store(enabled != 0, std::memory_order_release);
    }

    __attribute__((visibility("default"))) void Nsun5Gsx_SurfaceChanged(void *window, int width, int height)
    {
        std::lock_guard<std::mutex> lock(g_vkLock);
        hlgs::present::setWindow(window);
        if (g_vk) g_vk->surfaceChanged(window, width, height);
    }

    __attribute__((visibility("default"))) void Nsun5Gsx_SurfaceDestroyed(void)
    {
        std::lock_guard<std::mutex> lock(g_vkLock);
        hlgs::present::setWindow(nullptr);
        if (g_vk) g_vk->surfaceDestroyed();
    }

    __attribute__((visibility("default"))) int Nsun5Gsx_PageSize(void)
    {
        return static_cast<int>(sysconf(_SC_PAGESIZE));
    }

    __attribute__((visibility("default"))) void Nsun5Gsx_GsDump(const char *, int) {}

    __attribute__((visibility("default"))) void Nsun5Gsx_Hold(int hold)
    {
        g_hold.store(hold != 0, std::memory_order_release);
    }

    __attribute__((visibility("default"))) void Nsun5Gsx_Stop(void)
    {
        g_stop.store(true, std::memory_order_release);
    }

    __attribute__((visibility("default"))) int Nsun5Gsx_Run(const Nsun5GsxArgs *a)
    {
        if (!a || !a->ring)
        {
            HLGS_LOGE("Nsun5Gsx_Run called with null args or ring!");
            return 1;
        }
        auto *ring = static_cast<ps2live::RingHeader *>(a->ring);
        g_stop.store(false, std::memory_order_release);

        if (const char *fif = std::getenv("HL_GS_MAX_FRAMES_IN_FLIGHT"))
        {
            const int v = std::atoi(fif);
            if (v >= 1 && v <= 3) g_maxFramesInFlight.store(v, std::memory_order_relaxed);
        }
        const bool dynResOn = envFlag("HL_GS_DYNRES", true);
        g_dynRes.store(dynResOn, std::memory_order_relaxed);

        const float requestedScale = a->upscale > 0.1f ? a->upscale : 1.0f;
        g_resScale.store(requestedScale, std::memory_order_relaxed);

        DynResController dynRes;
        dynRes.configure(requestedScale, dynResOn);

        if (a->root && a->root[0])
        {
            g_bootLogPath = baseRoot(a->root) + "/nsun5_boot.txt";
        }
        g_customDriverPath.clear();
        g_customDriverDir.clear();
        g_customDriverLib.clear();
        g_customHookDir.clear();
        if (a->driverDir && a->driverDir[0] && a->driverLib && a->driverLib[0])
        {
            g_customDriverDir = a->driverDir;
            if (!g_customDriverDir.empty() && g_customDriverDir.back() != '/')
                g_customDriverDir.push_back('/');
            g_customDriverLib = a->driverLib;
            g_customHookDir = (a->hookDir && a->hookDir[0]) ? a->hookDir : "";
            g_customDriverPath = g_customDriverDir + g_customDriverLib;
            HLGS_LOGI("custom driver requested: %s (hooks=%s)", g_customDriverPath.c_str(), g_customHookDir.c_str());
        }
        bootLog("Nsun5Gsx_Run entered");

        std::string mode = chooseMode();
        const char *forcedMode = std::getenv("HL_GS_MODE");
        if ((!forcedMode || !forcedMode[0]) && mode == "rr-vulkan" && isMaliGpu(a->root))
        {
            const int cached = readVkProbeCache(a->root);
            if (cached < 0)
            {
                mode = "soft";
                HLGS_LOGW("Mali GPU: previous rr-vulkan probe failed (cached in vk_probe_v6.txt), using soft CPU backend immediately");
                bootLog("Mali GPU: cached vk_probe=fail -> using soft CPU backend");
            }
            else
            {
                HLGS_LOGI("Mali GPU detected: attempting rr-vulkan with 20s probe timeout (cache=%d)", cached);
                bootLog("Mali GPU: attempting rr-vulkan probe (20s timeout)");
            }
        }
        HLGS_LOGI("starting standalone GS (mode=%s, %dx%d, scale=%.2f, dynres=%d, fif=%d)",
                  mode.c_str(), a->width, a->height, static_cast<double>(requestedScale),
                  dynResOn ? 1 : 0, g_maxFramesInFlight.load(std::memory_order_relaxed));
        {
            char msg[192];
            std::snprintf(msg, sizeof(msg), "mode=%s %dx%d scale=%.2f", mode.c_str(), a->width, a->height, static_cast<double>(requestedScale));
            bootLog(msg);
        }

        hlgs::present::setWindow(a->window);
        hlgs::VkBackend *vkRaw = nullptr;
        hlgs::SoftBackend *soft = nullptr;
        std::unique_ptr<hlgs::Backend> owned = makeBackend(mode, a->window, a->width, a->height,
                                                           a->root, requestedScale, &vkRaw, &soft);
        {
            std::lock_guard<std::mutex> lock(g_vkLock);
            g_vk = vkRaw;
            if (g_vk)
            {
                g_vk->setResPct(g_videoResPct.load(std::memory_order_relaxed));
                g_vk->setTargetFps(g_videoFpsMode.load(std::memory_order_relaxed));
                g_vk->setVsync(g_videoVsync.load(std::memory_order_relaxed) != 0);
                g_vk->setFxOff(g_videoFxOff.load(std::memory_order_relaxed));
            }
        }
        bootLog("backend created, entering GS ring stream loop");
        HLGS_LOGI("entering GS ring stream loop");
        unsigned long long shown = 0;
        unsigned long long lastDrawn = 0;
        auto lastFrameAt = std::chrono::steady_clock::now();
        auto lastDiagAt = lastFrameAt;
        int diagCount = 0;
        bool errLogged = false;
        bool headerReady = false;

        hlgs::Frontend fe(*owned);
        hlgs::RingSource src(ring);
        hlgs::Stream stream(src, fe, [&src](const uint8_t *data, uint32_t bytes) {
            src.readback(data, bytes);
        });

        while (!g_stop.load(std::memory_order_acquire) && !src.quit())
        {
            if (g_hold.load(std::memory_order_acquire))
            {
                usleep(2000);
                continue;
            }
            if (!headerReady)
            {
                headerReady = stream.readHeader();
                if (headerReady)
                {
                    bootLog("GS stream header parsed OK");
                    HLGS_LOGI("GS stream header parsed OK");
                }
                else
                {
                    continue;
                }
            }
            const auto res = stream.step();
            if (res == hlgs::Stream::Result::Error)
            {
                if (!errLogged)
                {
                    errLogged = true;
                    char emsg[256];
                    std::snprintf(emsg, sizeof(emsg),
                                  "stream.step() returned Error (tags=%llu kicks=%llu draws=%llu vsyncs=%llu)",
                                  static_cast<unsigned long long>(fe.stats().tags),
                                  static_cast<unsigned long long>(fe.stats().kicks),
                                  static_cast<unsigned long long>(fe.stats().drawCalls),
                                  static_cast<unsigned long long>(fe.stats().vsyncs));
                    bootLog(emsg);
                    HLGS_LOGE("%s", emsg);
                }
                usleep(10000);
                continue;
            }
            if (hlgs::present::frameCount() == 0 && diagCount < 6)
            {
                const auto nowD = std::chrono::steady_clock::now();
                if (nowD - lastDiagAt >= std::chrono::seconds(2))
                {
                    lastDiagAt = nowD;
                    ++diagCount;
                    {
                        char dmsg[256];
                        std::snprintf(dmsg, sizeof(dmsg),
                                      "diag #%d: res=%d tags=%llu kicks=%llu draws=%llu vsyncs=%llu presented=%llu",
                                      diagCount, static_cast<int>(res),
                                      static_cast<unsigned long long>(fe.stats().tags),
                                      static_cast<unsigned long long>(fe.stats().kicks),
                                      static_cast<unsigned long long>(fe.stats().drawCalls),
                                      static_cast<unsigned long long>(fe.stats().vsyncs),
                                      hlgs::present::frameCount());
                        bootLog(dmsg);
                        HLGS_LOGI("%s", dmsg);
                    }
                }
            }
            if (soft && fe.stats().vsyncs != shown)
            {
                shown = fe.stats().vsyncs;
                const unsigned long long curDrawn = static_cast<unsigned long long>(fe.stats().drawCalls);
                if (curDrawn != lastDrawn || hlgs::present::frameCount() == 0)
                {
                    lastDrawn = curDrawn;
                    if (hlgs::present::hasWindow())
                    {
                        if (const auto *fb = soft->displayBuffer())
                        {
                            hlgs::present::frame(fb->rgba.data(), fb->w, fb->h, soft->displayActiveWidth(fb));
                        }
                    }
                }
                const auto now = std::chrono::steady_clock::now();
                const double frameMs = std::chrono::duration<double, std::milli>(now - lastFrameAt).count();
                lastFrameAt = now;
                const float newScale = dynRes.update(frameMs, g_dynRes.load(std::memory_order_relaxed));
                g_resScale.store(newScale, std::memory_order_relaxed);
            }
            if (res == hlgs::Stream::Result::Quit)
                break;
            if (res == hlgs::Stream::Result::Idle)
                src.wait(1, 4);
        }

        fe.flush();
        {
            std::lock_guard<std::mutex> lock(g_vkLock);
            g_vk = nullptr;
        }
        HLGS_LOGI("stopped (tags=%llu kicks=%llu draws=%llu vsyncs=%llu presented=%llu)",
                  static_cast<unsigned long long>(fe.stats().tags),
                  static_cast<unsigned long long>(fe.stats().kicks),
                  static_cast<unsigned long long>(fe.stats().drawCalls),
                  static_cast<unsigned long long>(fe.stats().vsyncs),
                  hlgs::present::frameCount());
        return 0;
    }
}
