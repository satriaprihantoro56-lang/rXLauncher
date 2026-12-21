// hlgs_export.cpp — Etapa B2 terpadu: drop-in ABI libhlgs.so menggantikan libbt4gsx.so
// tanpa mengubah libun5.so atau un5_main.cpp.
// Mengekspor seluruh simbol Bt4Gsx_* dengan layout Bt4GsxArgs persis sama seperti hl_gsx.cpp.
//
// Pilihan backend lewat env HL_GS_MODE:
//   "rr-vulkan" : RrBackend(CreateDiligentGSBackend("vulkan")) — default jika HLGS_HAS_RR && PS2X_HAS_DILIGENT_GS
//   "rr-cpu"    : RrBackend(GSCpuBackend) — referensi eksak dengan swizzle VRAM 4 MB PS2 (jika HLGS_HAS_RR)
//   "vulkan"    : VkBackend mandiri (jika HLGS_HAS_VULKAN)
//   "soft"      : SoftBackend CPU referensi mandiri (tanpa dependensi eksternal)
//   "survey"    : SurveyBackend (hitung vertex per state saja)
#include <atomic>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <unistd.h>

#include "hlgs_frontend.h"
#include "hlgs_null_backend.h"
#include "hlgs_ring.h"
#include "hlgs_soft_backend.h"
#include "hlgs_stream.h"
#include "hlgs_vk_backend.h"
#include "ps2_live_ring.h"

#if defined(HLGS_HAS_RR)
#include "hlgs_rr_backend.h"
#include "runtime/gs/gs_cpu_backend.h"
#if defined(PS2X_HAS_DILIGENT_GS)
#include "runtime/gs/gs_diligent_backend.h"
#endif
#endif

namespace
{
    std::atomic<bool> g_stop{false};
    std::atomic<bool> g_hold{false};
    std::atomic<bool> g_wideCamera{false};
    std::atomic<bool> g_liveFight{false};
    std::atomic<int> g_zeroFg{0};
    std::mutex g_vkLock;
    hlgs::VkBackend *g_vk = nullptr;

    std::string chooseMode()
    {
        if (const char *m = std::getenv("HL_GS_MODE"))
        {
            if (m[0]) return m;
        }
#if defined(HLGS_HAS_RR) && defined(PS2X_HAS_DILIGENT_GS)
        return "rr-vulkan";
#elif defined(HLGS_HAS_VULKAN)
        return "vulkan";
#elif defined(HLGS_HAS_RR)
        return "rr-cpu";
#else
        return "survey";
#endif
    }

    std::unique_ptr<hlgs::Backend> makeBackend(const std::string &mode, void *window, int width, int height,
                                               const char *root, float upscale, hlgs::VkBackend **vkOut)
    {
        const int w = width > 0 ? width : 640;
        const int h = height > 0 ? height : 448;
        if (vkOut) *vkOut = nullptr;

#if defined(HLGS_HAS_RR)
#if defined(PS2X_HAS_DILIGENT_GS)
        if (mode == "rr-vulkan")
        {
            auto raster = CreateDiligentGSBackend("vulkan");
            if (raster)
                return std::make_unique<hlgs::RrBackend>(std::move(raster));
            std::fprintf(stderr, "hlgs: CreateDiligentGSBackend(\"vulkan\") failed, falling back to rr-cpu\n");
            return std::make_unique<hlgs::RrBackend>(std::make_unique<GSCpuBackend>());
        }
#endif
        if (mode == "rr-cpu")
            return std::make_unique<hlgs::RrBackend>(std::make_unique<GSCpuBackend>());
#endif

        if (mode == "vulkan")
        {
            hlgs::VkBackendConfig cfg;
            cfg.nativeWindow = window;
            cfg.width = w;
            cfg.height = h;
            cfg.upscale = upscale > 0.0f ? upscale : 1.0f;
            if (root && root[0])
                cfg.shaderDir = std::string(root) + "/shaders";
            auto vk = std::make_unique<hlgs::VkBackend>(cfg);
            if (vk->init())
            {
                if (vkOut) *vkOut = vk.get();
                return vk;
            }
            std::fprintf(stderr, "hlgs: standalone Vulkan init failed, falling back to survey mode\n");
        }

        if (mode == "soft")
            return std::make_unique<hlgs::SoftBackend>(w, h);

        return std::make_unique<hlgs::SurveyBackend>();
    }
} // namespace

extern "C"
{
    struct Bt4GsxArgs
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

    __attribute__((visibility("default"))) bool Bt4Gsx_NativeOn() { return true; }
    __attribute__((visibility("default"))) void Bt4Gsx_WideCamera(bool wide) { g_wideCamera.store(wide, std::memory_order_relaxed); }
    __attribute__((visibility("default"))) void Bt4Gsx_LiveFight(bool live) { g_liveFight.store(live, std::memory_order_relaxed); }
    __attribute__((visibility("default"))) int Bt4Gsx_PresentRate() { return 60; }

    __attribute__((visibility("default"))) void Bt4Gsx_SetVideo(const void *) {}

    __attribute__((visibility("default"))) void Bt4Gsx_SetZeroFg(int multiplier)
    {
        g_zeroFg.store(multiplier >= 2 && multiplier <= 4 ? multiplier : 0, std::memory_order_release);
    }

    __attribute__((visibility("default"))) void Bt4Gsx_SurfaceChanged(void *window, int width, int height)
    {
        std::lock_guard<std::mutex> lock(g_vkLock);
        if (g_vk) g_vk->surfaceChanged(window, width, height);
    }

    __attribute__((visibility("default"))) void Bt4Gsx_SurfaceDestroyed(void)
    {
        std::lock_guard<std::mutex> lock(g_vkLock);
        if (g_vk) g_vk->surfaceDestroyed();
    }

    __attribute__((visibility("default"))) int Bt4Gsx_PageSize(void)
    {
        return static_cast<int>(sysconf(_SC_PAGESIZE));
    }

    __attribute__((visibility("default"))) void Bt4Gsx_GsDump(const char *, int) {}

    __attribute__((visibility("default"))) void Bt4Gsx_Hold(int hold)
    {
        g_hold.store(hold != 0, std::memory_order_release);
    }

    __attribute__((visibility("default"))) void Bt4Gsx_Stop(void)
    {
        g_stop.store(true, std::memory_order_release);
    }

    __attribute__((visibility("default"))) int Bt4Gsx_Run(const Bt4GsxArgs *a)
    {
        if (!a || !a->ring)
            return 1;
        auto *ring = static_cast<ps2live::RingHeader *>(a->ring);
        g_stop.store(false, std::memory_order_release);

        const std::string mode = chooseMode();
        std::fprintf(stderr, "hlgs: starting standalone GS (mode=%s, %dx%d, upscale=%.2f)\n",
                     mode.c_str(), a->width, a->height, static_cast<double>(a->upscale));

        hlgs::VkBackend *vkRaw = nullptr;
        std::unique_ptr<hlgs::Backend> owned = makeBackend(mode, a->window, a->width, a->height,
                                                           a->root, a->upscale, &vkRaw);
        {
            std::lock_guard<std::mutex> lock(g_vkLock);
            g_vk = vkRaw;
        }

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
            const auto res = stream.step();
            if (res == hlgs::Stream::Result::Quit)
                break;
            if (res == hlgs::Stream::Result::Idle)
                src.wait(1, 5);
        }

        fe.flush();
        {
            std::lock_guard<std::mutex> lock(g_vkLock);
            g_vk = nullptr;
        }
        std::fprintf(stderr, "hlgs: stopped (tags=%llu kicks=%llu draws=%llu vsyncs=%llu)\n",
                     static_cast<unsigned long long>(fe.stats().tags),
                     static_cast<unsigned long long>(fe.stats().kicks),
                     static_cast<unsigned long long>(fe.stats().drawCalls),
                     static_cast<unsigned long long>(fe.stats().vsyncs));
        return 0;
    }
} // extern "C"
