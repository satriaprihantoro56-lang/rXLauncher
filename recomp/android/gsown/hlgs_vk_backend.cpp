#include "hlgs_vk_backend.h"
#if defined(HLGS_HAS_ADRENOTOOLS) && defined(__ANDROID__)
#include <adrenotools/driver.h>
#endif
#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <limits>
#include <mutex>
#include <string>
#include <thread>
#include <unordered_map>
#include <vector>
#include "hlgs_regs.h"
#if defined(HLGS_HAS_VULKAN) && __has_include("hlgs_shaders_spv.h")
#include "hlgs_shaders_spv.h"
#define HLGS_VK_HAS_EMBEDDED_SPV 1
#endif

#if defined(HLGS_HAS_VULKAN)
#ifndef VK_NO_PROTOTYPES
#define VK_NO_PROTOTYPES
#endif
#include <dlfcn.h>
#include <vulkan/vulkan.h>
#if defined(__ANDROID__)
#include <android/log.h>
#include <android/native_window.h>
#include <vulkan/vulkan_android.h>
#define HLGS_VK_LOGI(...) do { __android_log_print(ANDROID_LOG_INFO, "HLGS_VK", __VA_ARGS__); std::fprintf(stderr, "I/HLGS_VK: " __VA_ARGS__); std::fputc('\n', stderr); std::fflush(stderr); } while (0)
#define HLGS_VK_LOGW(...) do { __android_log_print(ANDROID_LOG_WARN, "HLGS_VK", __VA_ARGS__); std::fprintf(stderr, "W/HLGS_VK: " __VA_ARGS__); std::fputc('\n', stderr); std::fflush(stderr); } while (0)
#define HLGS_VK_LOGE(...) do { __android_log_print(ANDROID_LOG_ERROR, "HLGS_VK", __VA_ARGS__); std::fprintf(stderr, "E/HLGS_VK: " __VA_ARGS__); std::fputc('\n', stderr); std::fflush(stderr); } while (0)
#else
#define HLGS_VK_LOGI(...) do { std::fprintf(stderr, "I/HLGS_VK: " __VA_ARGS__); std::fputc('\n', stderr); } while (0)
#define HLGS_VK_LOGW(...) do { std::fprintf(stderr, "W/HLGS_VK: " __VA_ARGS__); std::fputc('\n', stderr); } while (0)
#define HLGS_VK_LOGE(...) do { std::fprintf(stderr, "E/HLGS_VK: " __VA_ARGS__); std::fputc('\n', stderr); } while (0)
#endif
#endif

namespace hlgs
{
    VkPushConstants VkBackend::makePushConstants(const DrawParams &p, int32_t targetW, int32_t targetH)
    {
        VkPushConstants pc{};
        pc.invTargetSize[0] = targetW > 0 ? (1.0f / static_cast<float>(targetW)) : (1.0f / 640.0f);
        pc.invTargetSize[1] = targetH > 0 ? (1.0f / static_cast<float>(targetH)) : (1.0f / 448.0f);
        pc.flags = 0;
        if (p.key.tme) pc.flags |= 1u << 0;
        if (p.key.tcc) pc.flags |= 1u << 1;
        if (p.key.fge) pc.flags |= 1u << 2;
        if (p.key.fst) pc.flags |= 1u << 3;
        if (p.key.alphaTestEnable) pc.flags |= 1u << 4;
        pc.tfx = static_cast<uint32_t>(p.key.tfx);
        pc.fogColor[0] = static_cast<float>(p.fogR);
        pc.fogColor[1] = static_cast<float>(p.fogG);
        pc.fogColor[2] = static_cast<float>(p.fogB);
        pc.alphaRef = static_cast<float>(p.drawState.alphaTest.ref);
        pc.alphaOp = static_cast<uint32_t>(p.drawState.alphaTest.op);
        pc.fba = p.fba ? 1u : 0u;
        return pc;
    }

#if defined(HLGS_HAS_VULKAN)
    namespace
    {
        constexpr uint32_t kMaxFramesInFlight = 2u;
        constexpr VkDeviceSize kInitialVbBytes = 4u * 1024u * 1024u;
        constexpr VkDeviceSize kInitialStagingBytes = 8u * 1024u * 1024u;
        constexpr uint32_t kMaxGpuTextures = 512u;
        constexpr uint32_t kMaxOffscreenRTs = 8u;
        constexpr uint32_t kMaxDescriptorSets = 4u * kMaxGpuTextures + 2u * kMaxOffscreenRTs + 4u;

        VkBlendFactor toVkBlendFactor(hl::gfx::BlendFactor f)
        {
            switch (f)
            {
            case hl::gfx::BlendFactor::Zero: return VK_BLEND_FACTOR_ZERO;
            case hl::gfx::BlendFactor::One: return VK_BLEND_FACTOR_ONE;
            case hl::gfx::BlendFactor::SrcAlpha: return VK_BLEND_FACTOR_SRC_ALPHA;
            case hl::gfx::BlendFactor::OneMinusSrcAlpha: return VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
            case hl::gfx::BlendFactor::DstAlpha: return VK_BLEND_FACTOR_DST_ALPHA;
            case hl::gfx::BlendFactor::OneMinusDstAlpha: return VK_BLEND_FACTOR_ONE_MINUS_DST_ALPHA;
            case hl::gfx::BlendFactor::ConstAlpha: return VK_BLEND_FACTOR_CONSTANT_ALPHA;
            case hl::gfx::BlendFactor::OneMinusConstAlpha: return VK_BLEND_FACTOR_ONE_MINUS_CONSTANT_ALPHA;
            }
            return VK_BLEND_FACTOR_ONE;
        }

        VkBlendOp toVkBlendOp(hl::gfx::BlendOp op)
        {
            switch (op)
            {
            case hl::gfx::BlendOp::Add: return VK_BLEND_OP_ADD;
            case hl::gfx::BlendOp::Subtract: return VK_BLEND_OP_SUBTRACT;
            case hl::gfx::BlendOp::ReverseSubtract: return VK_BLEND_OP_REVERSE_SUBTRACT;
            }
            return VK_BLEND_OP_ADD;
        }

        VkCompareOp toVkCompareOp(hl::gfx::CompareOp op)
        {
            switch (op)
            {
            case hl::gfx::CompareOp::Never: return VK_COMPARE_OP_NEVER;
            case hl::gfx::CompareOp::Always: return VK_COMPARE_OP_ALWAYS;
            case hl::gfx::CompareOp::Gequal: return VK_COMPARE_OP_GREATER_OR_EQUAL;
            case hl::gfx::CompareOp::Greater: return VK_COMPARE_OP_GREATER;
            }
            return VK_COMPARE_OP_ALWAYS;
        }

        VkPrimitiveTopology toVkTopology(DrawKind k)
        {
            switch (k)
            {
            case DrawKind::Point: return VK_PRIMITIVE_TOPOLOGY_POINT_LIST;
            case DrawKind::Line: return VK_PRIMITIVE_TOPOLOGY_LINE_LIST;
            case DrawKind::Triangle:
            case DrawKind::Sprite:
            default: return VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
            }
        }

        std::vector<uint32_t> loadSpirv(const std::string &path)
        {
            std::ifstream f(path, std::ios::binary | std::ios::ate);
            if (!f) return {};
            const auto sz = f.tellg();
            if (sz <= 0 || (sz % 4) != 0) return {};
            std::vector<uint32_t> out(static_cast<size_t>(sz) / 4u);
            f.seekg(0);
            f.read(reinterpret_cast<char *>(out.data()), sz);
            return out;
        }

        struct PendingDraw
        {
            PipelineKey key{};
            VkPushConstants pc{};
            uint32_t firstVertex = 0;
            uint32_t vertexCount = 0;
            uint64_t texKey = 0;
            uint64_t texGen = 0;
            int32_t texW = 0;
            int32_t texH = 0;
            bool texBilinear = false;
            bool texRepeatU = false;
            bool texRepeatV = false;
            float blendFix = 0.0f;
            int32_t scissorX0 = 0;
            int32_t scissorY0 = 0;
            int32_t scissorX1 = 640;
            int32_t scissorY1 = 512;
            uint32_t texUploadIdx = UINT32_MAX;
            uint32_t fbp = 0;
            uint32_t tbp = UINT32_MAX;
            uint8_t texPsm = 0;
            bool isBlackModulate = false;
            bool textured = false;
        };

        struct PendingTexUpload
        {
            uint64_t keyHash = 0;
            uint64_t generation = 0;
            int32_t w = 0;
            int32_t h = 0;
            bool bilinear = false;
            size_t dataOffset = 0;
            size_t dataSize = 0;
        };

        struct GpuTex
        {
            VkImage image = VK_NULL_HANDLE;
            VkDeviceMemory memory = VK_NULL_HANDLE;
            VkImageView view = VK_NULL_HANDLE;
            VkDescriptorSet descNearest = VK_NULL_HANDLE;
            VkDescriptorSet descLinear = VK_NULL_HANDLE;
            VkDescriptorSet descNearestRepeat = VK_NULL_HANDLE;
            VkDescriptorSet descLinearRepeat = VK_NULL_HANDLE;
            int32_t w = 0;
            int32_t h = 0;
            uint64_t generation = 0;
            uint64_t lastUsedFrame = 0;
        };

        struct OffscreenRT
        {
            VkImage image = VK_NULL_HANDLE;
            VkDeviceMemory memory = VK_NULL_HANDLE;
            VkImageView view = VK_NULL_HANDLE;
            VkFramebuffer fb = VK_NULL_HANDLE;
            VkDescriptorSet descNearest = VK_NULL_HANDLE;
            VkDescriptorSet descLinear = VK_NULL_HANDLE;
            uint32_t fbp = 0;
            int32_t w = 512;
            int32_t h = 448;
            bool valid = false;
            uint64_t lastUsedFrame = 0;
        };

        struct HostBuffer
        {
            VkBuffer buf = VK_NULL_HANDLE;
            VkDeviceMemory mem = VK_NULL_HANDLE;
            void *mapped = nullptr;
            VkDeviceSize capacity = 0;
        };
    }

    struct VkBackend::Impl
    {
        std::mutex stateMtx;
        struct VkProcs
        {
            void *lib = nullptr;
            PFN_vkGetInstanceProcAddr vkGetInstanceProcAddr = nullptr;
            PFN_vkCreateInstance vkCreateInstance = nullptr;
            PFN_vkDestroyInstance vkDestroyInstance = nullptr;
            PFN_vkEnumeratePhysicalDevices vkEnumeratePhysicalDevices = nullptr;
            PFN_vkGetPhysicalDeviceProperties vkGetPhysicalDeviceProperties = nullptr;
            PFN_vkGetPhysicalDeviceQueueFamilyProperties vkGetPhysicalDeviceQueueFamilyProperties = nullptr;
            PFN_vkGetPhysicalDeviceFormatProperties vkGetPhysicalDeviceFormatProperties = nullptr;
            PFN_vkGetPhysicalDeviceMemoryProperties vkGetPhysicalDeviceMemoryProperties = nullptr;
            PFN_vkGetPhysicalDeviceSurfaceSupportKHR vkGetPhysicalDeviceSurfaceSupportKHR = nullptr;
            PFN_vkGetPhysicalDeviceSurfaceCapabilitiesKHR vkGetPhysicalDeviceSurfaceCapabilitiesKHR = nullptr;
            PFN_vkGetPhysicalDeviceSurfaceFormatsKHR vkGetPhysicalDeviceSurfaceFormatsKHR = nullptr;
            PFN_vkGetPhysicalDeviceSurfacePresentModesKHR vkGetPhysicalDeviceSurfacePresentModesKHR = nullptr;
#if defined(__ANDROID__)
            PFN_vkCreateAndroidSurfaceKHR vkCreateAndroidSurfaceKHR = nullptr;
#endif
            PFN_vkDestroySurfaceKHR vkDestroySurfaceKHR = nullptr;
            PFN_vkCreateDevice vkCreateDevice = nullptr;
            PFN_vkGetDeviceProcAddr vkGetDeviceProcAddr = nullptr;
            PFN_vkAcquireNextImageKHR vkAcquireNextImageKHR = nullptr;
            PFN_vkAllocateCommandBuffers vkAllocateCommandBuffers = nullptr;
            PFN_vkAllocateDescriptorSets vkAllocateDescriptorSets = nullptr;
            PFN_vkAllocateMemory vkAllocateMemory = nullptr;
            PFN_vkBeginCommandBuffer vkBeginCommandBuffer = nullptr;
            PFN_vkBindBufferMemory vkBindBufferMemory = nullptr;
            PFN_vkBindImageMemory vkBindImageMemory = nullptr;
            PFN_vkCmdBeginRenderPass vkCmdBeginRenderPass = nullptr;
            PFN_vkCmdBindDescriptorSets vkCmdBindDescriptorSets = nullptr;
            PFN_vkCmdBindPipeline vkCmdBindPipeline = nullptr;
            PFN_vkCmdBindVertexBuffers vkCmdBindVertexBuffers = nullptr;
            PFN_vkCmdBlitImage vkCmdBlitImage = nullptr;
            PFN_vkCmdCopyBufferToImage vkCmdCopyBufferToImage = nullptr;
            PFN_vkCmdCopyImage vkCmdCopyImage = nullptr;
            PFN_vkCmdDraw vkCmdDraw = nullptr;
            PFN_vkCmdEndRenderPass vkCmdEndRenderPass = nullptr;
            PFN_vkCmdPipelineBarrier vkCmdPipelineBarrier = nullptr;
            PFN_vkCmdPushConstants vkCmdPushConstants = nullptr;
            PFN_vkCmdSetBlendConstants vkCmdSetBlendConstants = nullptr;
            PFN_vkCmdSetScissor vkCmdSetScissor = nullptr;
            PFN_vkCmdSetViewport vkCmdSetViewport = nullptr;
            PFN_vkCreateBuffer vkCreateBuffer = nullptr;
            PFN_vkCreateCommandPool vkCreateCommandPool = nullptr;
            PFN_vkCreateDescriptorPool vkCreateDescriptorPool = nullptr;
            PFN_vkCreateDescriptorSetLayout vkCreateDescriptorSetLayout = nullptr;
            PFN_vkCreateFence vkCreateFence = nullptr;
            PFN_vkCreateFramebuffer vkCreateFramebuffer = nullptr;
            PFN_vkCreateGraphicsPipelines vkCreateGraphicsPipelines = nullptr;
            PFN_vkDestroyPipelineCache vkDestroyPipelineCache = nullptr;
            PFN_vkGetPipelineCacheData vkGetPipelineCacheData = nullptr;
            PFN_vkCreatePipelineCache vkCreatePipelineCache = nullptr;
            PFN_vkCreateImage vkCreateImage = nullptr;
            PFN_vkCreateImageView vkCreateImageView = nullptr;
            PFN_vkCreatePipelineLayout vkCreatePipelineLayout = nullptr;
            PFN_vkCreateRenderPass vkCreateRenderPass = nullptr;
            PFN_vkCreateSampler vkCreateSampler = nullptr;
            PFN_vkCreateSemaphore vkCreateSemaphore = nullptr;
            PFN_vkCreateShaderModule vkCreateShaderModule = nullptr;
            PFN_vkCreateSwapchainKHR vkCreateSwapchainKHR = nullptr;
            PFN_vkDestroyBuffer vkDestroyBuffer = nullptr;
            PFN_vkDestroyCommandPool vkDestroyCommandPool = nullptr;
            PFN_vkDestroyDescriptorPool vkDestroyDescriptorPool = nullptr;
            PFN_vkDestroyDescriptorSetLayout vkDestroyDescriptorSetLayout = nullptr;
            PFN_vkDestroyDevice vkDestroyDevice = nullptr;
            PFN_vkDestroyFence vkDestroyFence = nullptr;
            PFN_vkDestroyFramebuffer vkDestroyFramebuffer = nullptr;
            PFN_vkDestroyImage vkDestroyImage = nullptr;
            PFN_vkDestroyImageView vkDestroyImageView = nullptr;
            PFN_vkDestroyPipeline vkDestroyPipeline = nullptr;
            PFN_vkDestroyPipelineLayout vkDestroyPipelineLayout = nullptr;
            PFN_vkDestroyRenderPass vkDestroyRenderPass = nullptr;
            PFN_vkDestroySampler vkDestroySampler = nullptr;
            PFN_vkDestroySemaphore vkDestroySemaphore = nullptr;
            PFN_vkDestroyShaderModule vkDestroyShaderModule = nullptr;
            PFN_vkDestroySwapchainKHR vkDestroySwapchainKHR = nullptr;
            PFN_vkDeviceWaitIdle vkDeviceWaitIdle = nullptr;
            PFN_vkEndCommandBuffer vkEndCommandBuffer = nullptr;
            PFN_vkFreeDescriptorSets vkFreeDescriptorSets = nullptr;
            PFN_vkFreeMemory vkFreeMemory = nullptr;
            PFN_vkGetBufferMemoryRequirements vkGetBufferMemoryRequirements = nullptr;
            PFN_vkGetDeviceQueue vkGetDeviceQueue = nullptr;
            PFN_vkGetImageMemoryRequirements vkGetImageMemoryRequirements = nullptr;
            PFN_vkGetSwapchainImagesKHR vkGetSwapchainImagesKHR = nullptr;
            PFN_vkMapMemory vkMapMemory = nullptr;
            PFN_vkQueuePresentKHR vkQueuePresentKHR = nullptr;
            PFN_vkQueueSubmit vkQueueSubmit = nullptr;
            PFN_vkQueueWaitIdle vkQueueWaitIdle = nullptr;
            PFN_vkResetCommandBuffer vkResetCommandBuffer = nullptr;
            PFN_vkResetFences vkResetFences = nullptr;
            PFN_vkUnmapMemory vkUnmapMemory = nullptr;
            PFN_vkUpdateDescriptorSets vkUpdateDescriptorSets = nullptr;
            PFN_vkWaitForFences vkWaitForFences = nullptr;

            bool usingCustomDriver = false;

            void resetGlobal()
            {
                if (lib)
                {
                    dlclose(lib);
                    lib = nullptr;
                }
                vkGetInstanceProcAddr = nullptr;
                vkCreateInstance = nullptr;
                usingCustomDriver = false;
            }

            bool tryLoadIcd(const char *path)
            {
                if (!path || !path[0]) return false;
                dlerror(); // clear stale error
                void *h = dlopen(path, RTLD_NOW | RTLD_LOCAL);
                if (!h)
                {
                    const char *e1 = dlerror();
                    HLGS_VK_LOGW("custom driver dlopen(LOCAL %s) failed: %s", path, e1 ? e1 : "unknown");
                    dlerror();
                    h = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
                    if (!h)
                    {
                        const char *e2 = dlerror();
                        HLGS_VK_LOGW("custom driver dlopen(GLOBAL %s) failed: %s", path, e2 ? e2 : "unknown");
                        return false;
                    }
                }
                using PFN_Neg = VkResult (*)(uint32_t *);
                auto neg = reinterpret_cast<PFN_Neg>(dlsym(h, "vk_icdNegotiateLoaderICDInterfaceVersion"));
                if (neg)
                {
                    uint32_t ver = 5;
                    VkResult nr = neg(&ver);
                    HLGS_VK_LOGI("custom driver ICD negotiate: ver=%u res=%d", ver, static_cast<int>(nr));
                }
                auto gipa = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(h, "vk_icdGetInstanceProcAddr"));
                if (!gipa)
                    gipa = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(h, "vkGetInstanceProcAddr"));
                if (!gipa)
                {
                    HLGS_VK_LOGW("custom driver missing vk_icdGetInstanceProcAddr / vkGetInstanceProcAddr");
                    dlclose(h);
                    return false;
                }
                auto ciFn = reinterpret_cast<PFN_vkCreateInstance>(gipa(VK_NULL_HANDLE, "vkCreateInstance"));
                if (!ciFn)
                {
                    HLGS_VK_LOGW("custom driver failed to resolve vkCreateInstance");
                    dlclose(h);
                    return false;
                }
                lib = h;
                vkGetInstanceProcAddr = gipa;
                vkCreateInstance = ciFn;
                usingCustomDriver = true;
                HLGS_VK_LOGI("custom Vulkan ICD loaded directly: %s", path);
                return true;
            }

            bool tryLoadAdrenoTools(const char *driverDir, const char *driverLib, const char *hookDir)
            {
#if defined(HLGS_HAS_ADRENOTOOLS) && defined(__ANDROID__)
                if (!driverDir || !driverDir[0] || !driverLib || !driverLib[0] || !hookDir || !hookDir[0])
                    return false;
                void *h = adrenotools_open_libvulkan(
                    RTLD_NOW | RTLD_LOCAL,
                    ADRENOTOOLS_DRIVER_CUSTOM,
                    nullptr,
                    hookDir,
                    driverDir,
                    driverLib,
                    nullptr,
                    nullptr
                );
                if (!h)
                {
                    HLGS_VK_LOGW("adrenotools_open_libvulkan(%s%s, hooks=%s) failed", driverDir, driverLib, hookDir);
                    return false;
                }
                auto gipa = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(h, "vkGetInstanceProcAddr"));
                if (!gipa)
                    gipa = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(h, "vk_icdGetInstanceProcAddr"));
                if (!gipa)
                {
                    HLGS_VK_LOGW("adrenotools handle missing vkGetInstanceProcAddr");
                    dlclose(h);
                    return false;
                }
                auto ciFn = reinterpret_cast<PFN_vkCreateInstance>(gipa(VK_NULL_HANDLE, "vkCreateInstance"));
                if (!ciFn)
                {
                    HLGS_VK_LOGW("adrenotools failed to resolve vkCreateInstance");
                    dlclose(h);
                    return false;
                }
                lib = h;
                vkGetInstanceProcAddr = gipa;
                vkCreateInstance = ciFn;
                usingCustomDriver = true;
                HLGS_VK_LOGI("custom Vulkan driver loaded via adrenotools: %s%s", driverDir, driverLib);
                return true;
#else
                (void)driverDir; (void)driverLib; (void)hookDir;
                return false;
#endif
            }

            bool loadGlobal(const char *customDriverPath = nullptr,
                            const char *customDriverDir = nullptr,
                            const char *customDriverLib = nullptr,
                            const char *customHookDir = nullptr)
            {
                if (vkCreateInstance) return true;
                if (customDriverDir && customDriverDir[0] && customDriverLib && customDriverLib[0])
                {
                    if (tryLoadAdrenoTools(customDriverDir, customDriverLib, customHookDir))
                        return true;
                }
                if (customDriverPath && customDriverPath[0])
                {
                    if (tryLoadIcd(customDriverPath))
                        return true;
                    HLGS_VK_LOGW("falling back to system libvulkan.so");
                }
                if (!lib)
                {
                    lib = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
                    if (!lib)
                    {
                        HLGS_VK_LOGE("dlopen(libvulkan.so) failed: %s", dlerror());
                        return false;
                    }
                }
                vkGetInstanceProcAddr = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(lib, "vkGetInstanceProcAddr"));
                if (!vkGetInstanceProcAddr)
                {
                    HLGS_VK_LOGE("dlsym(vkGetInstanceProcAddr) failed");
                    return false;
                }
                vkCreateInstance = reinterpret_cast<PFN_vkCreateInstance>(vkGetInstanceProcAddr(VK_NULL_HANDLE, "vkCreateInstance"));
                if (!vkCreateInstance)
                {
                    HLGS_VK_LOGE("vkGetInstanceProcAddr(vkCreateInstance) failed");
                    return false;
                }
                return true;
            }

            bool loadInstance(VkInstance inst)
            {
                if (!vkGetInstanceProcAddr || inst == VK_NULL_HANDLE) return false;
                vkDestroyInstance = reinterpret_cast<PFN_vkDestroyInstance>(vkGetInstanceProcAddr(inst, "vkDestroyInstance"));
                vkEnumeratePhysicalDevices = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(vkGetInstanceProcAddr(inst, "vkEnumeratePhysicalDevices"));
                vkGetPhysicalDeviceProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(vkGetInstanceProcAddr(inst, "vkGetPhysicalDeviceProperties"));
                vkGetPhysicalDeviceQueueFamilyProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceQueueFamilyProperties>(vkGetInstanceProcAddr(inst, "vkGetPhysicalDeviceQueueFamilyProperties"));
                vkGetPhysicalDeviceFormatProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceFormatProperties>(vkGetInstanceProcAddr(inst, "vkGetPhysicalDeviceFormatProperties"));
                vkGetPhysicalDeviceMemoryProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceMemoryProperties>(vkGetInstanceProcAddr(inst, "vkGetPhysicalDeviceMemoryProperties"));
                vkGetPhysicalDeviceSurfaceSupportKHR = reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceSupportKHR>(vkGetInstanceProcAddr(inst, "vkGetPhysicalDeviceSurfaceSupportKHR"));
                vkGetPhysicalDeviceSurfaceCapabilitiesKHR = reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceCapabilitiesKHR>(vkGetInstanceProcAddr(inst, "vkGetPhysicalDeviceSurfaceCapabilitiesKHR"));
                vkGetPhysicalDeviceSurfaceFormatsKHR = reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceFormatsKHR>(vkGetInstanceProcAddr(inst, "vkGetPhysicalDeviceSurfaceFormatsKHR"));
                vkGetPhysicalDeviceSurfacePresentModesKHR = reinterpret_cast<PFN_vkGetPhysicalDeviceSurfacePresentModesKHR>(vkGetInstanceProcAddr(inst, "vkGetPhysicalDeviceSurfacePresentModesKHR"));
#if defined(__ANDROID__)
                vkCreateAndroidSurfaceKHR = reinterpret_cast<PFN_vkCreateAndroidSurfaceKHR>(vkGetInstanceProcAddr(inst, "vkCreateAndroidSurfaceKHR"));
#endif
                vkDestroySurfaceKHR = reinterpret_cast<PFN_vkDestroySurfaceKHR>(vkGetInstanceProcAddr(inst, "vkDestroySurfaceKHR"));
                vkCreateDevice = reinterpret_cast<PFN_vkCreateDevice>(vkGetInstanceProcAddr(inst, "vkCreateDevice"));
                vkGetDeviceProcAddr = reinterpret_cast<PFN_vkGetDeviceProcAddr>(vkGetInstanceProcAddr(inst, "vkGetDeviceProcAddr"));
                const bool ok = vkDestroyInstance && vkEnumeratePhysicalDevices && vkGetPhysicalDeviceProperties && vkGetPhysicalDeviceQueueFamilyProperties && vkGetPhysicalDeviceFormatProperties && vkGetPhysicalDeviceMemoryProperties && vkGetPhysicalDeviceSurfaceSupportKHR && vkGetPhysicalDeviceSurfaceCapabilitiesKHR && vkGetPhysicalDeviceSurfaceFormatsKHR && vkDestroySurfaceKHR && vkCreateDevice && vkGetDeviceProcAddr;
#if defined(__ANDROID__)
                if (!vkCreateAndroidSurfaceKHR) { HLGS_VK_LOGE("missing vkCreateAndroidSurfaceKHR"); return false; }
#endif
                if (!ok) HLGS_VK_LOGE("failed to resolve one or more Vulkan instance functions");
                return ok;
            }

            bool loadDevice(VkDevice dev)
            {
                if (!vkGetDeviceProcAddr || dev == VK_NULL_HANDLE) return false;
                vkAcquireNextImageKHR = reinterpret_cast<PFN_vkAcquireNextImageKHR>(vkGetDeviceProcAddr(dev, "vkAcquireNextImageKHR"));
                vkAllocateCommandBuffers = reinterpret_cast<PFN_vkAllocateCommandBuffers>(vkGetDeviceProcAddr(dev, "vkAllocateCommandBuffers"));
                vkAllocateDescriptorSets = reinterpret_cast<PFN_vkAllocateDescriptorSets>(vkGetDeviceProcAddr(dev, "vkAllocateDescriptorSets"));
                vkAllocateMemory = reinterpret_cast<PFN_vkAllocateMemory>(vkGetDeviceProcAddr(dev, "vkAllocateMemory"));
                vkBeginCommandBuffer = reinterpret_cast<PFN_vkBeginCommandBuffer>(vkGetDeviceProcAddr(dev, "vkBeginCommandBuffer"));
                vkBindBufferMemory = reinterpret_cast<PFN_vkBindBufferMemory>(vkGetDeviceProcAddr(dev, "vkBindBufferMemory"));
                vkBindImageMemory = reinterpret_cast<PFN_vkBindImageMemory>(vkGetDeviceProcAddr(dev, "vkBindImageMemory"));
                vkCmdBeginRenderPass = reinterpret_cast<PFN_vkCmdBeginRenderPass>(vkGetDeviceProcAddr(dev, "vkCmdBeginRenderPass"));
                vkCmdBindDescriptorSets = reinterpret_cast<PFN_vkCmdBindDescriptorSets>(vkGetDeviceProcAddr(dev, "vkCmdBindDescriptorSets"));
                vkCmdBindPipeline = reinterpret_cast<PFN_vkCmdBindPipeline>(vkGetDeviceProcAddr(dev, "vkCmdBindPipeline"));
                vkCmdBindVertexBuffers = reinterpret_cast<PFN_vkCmdBindVertexBuffers>(vkGetDeviceProcAddr(dev, "vkCmdBindVertexBuffers"));
                vkCmdBlitImage = reinterpret_cast<PFN_vkCmdBlitImage>(vkGetDeviceProcAddr(dev, "vkCmdBlitImage"));
                vkCmdCopyBufferToImage = reinterpret_cast<PFN_vkCmdCopyBufferToImage>(vkGetDeviceProcAddr(dev, "vkCmdCopyBufferToImage"));
                vkCmdCopyImage = reinterpret_cast<PFN_vkCmdCopyImage>(vkGetDeviceProcAddr(dev, "vkCmdCopyImage"));
                vkCmdDraw = reinterpret_cast<PFN_vkCmdDraw>(vkGetDeviceProcAddr(dev, "vkCmdDraw"));
                vkCmdEndRenderPass = reinterpret_cast<PFN_vkCmdEndRenderPass>(vkGetDeviceProcAddr(dev, "vkCmdEndRenderPass"));
                vkCmdPipelineBarrier = reinterpret_cast<PFN_vkCmdPipelineBarrier>(vkGetDeviceProcAddr(dev, "vkCmdPipelineBarrier"));
                vkCmdPushConstants = reinterpret_cast<PFN_vkCmdPushConstants>(vkGetDeviceProcAddr(dev, "vkCmdPushConstants"));
                vkCmdSetBlendConstants = reinterpret_cast<PFN_vkCmdSetBlendConstants>(vkGetDeviceProcAddr(dev, "vkCmdSetBlendConstants"));
                vkCmdSetScissor = reinterpret_cast<PFN_vkCmdSetScissor>(vkGetDeviceProcAddr(dev, "vkCmdSetScissor"));
                vkCmdSetViewport = reinterpret_cast<PFN_vkCmdSetViewport>(vkGetDeviceProcAddr(dev, "vkCmdSetViewport"));
                vkCreateBuffer = reinterpret_cast<PFN_vkCreateBuffer>(vkGetDeviceProcAddr(dev, "vkCreateBuffer"));
                vkCreateCommandPool = reinterpret_cast<PFN_vkCreateCommandPool>(vkGetDeviceProcAddr(dev, "vkCreateCommandPool"));
                vkCreateDescriptorPool = reinterpret_cast<PFN_vkCreateDescriptorPool>(vkGetDeviceProcAddr(dev, "vkCreateDescriptorPool"));
                vkCreateDescriptorSetLayout = reinterpret_cast<PFN_vkCreateDescriptorSetLayout>(vkGetDeviceProcAddr(dev, "vkCreateDescriptorSetLayout"));
                vkCreateFence = reinterpret_cast<PFN_vkCreateFence>(vkGetDeviceProcAddr(dev, "vkCreateFence"));
                vkCreateFramebuffer = reinterpret_cast<PFN_vkCreateFramebuffer>(vkGetDeviceProcAddr(dev, "vkCreateFramebuffer"));
                vkCreateGraphicsPipelines = reinterpret_cast<PFN_vkCreateGraphicsPipelines>(vkGetDeviceProcAddr(dev, "vkCreateGraphicsPipelines"));
                vkDestroyPipelineCache = reinterpret_cast<PFN_vkDestroyPipelineCache>(vkGetDeviceProcAddr(dev, "vkDestroyPipelineCache"));
                vkGetPipelineCacheData = reinterpret_cast<PFN_vkGetPipelineCacheData>(vkGetDeviceProcAddr(dev, "vkGetPipelineCacheData"));
                vkCreatePipelineCache = reinterpret_cast<PFN_vkCreatePipelineCache>(vkGetDeviceProcAddr(dev, "vkCreatePipelineCache"));
                vkCreateImage = reinterpret_cast<PFN_vkCreateImage>(vkGetDeviceProcAddr(dev, "vkCreateImage"));
                vkCreateImageView = reinterpret_cast<PFN_vkCreateImageView>(vkGetDeviceProcAddr(dev, "vkCreateImageView"));
                vkCreatePipelineLayout = reinterpret_cast<PFN_vkCreatePipelineLayout>(vkGetDeviceProcAddr(dev, "vkCreatePipelineLayout"));
                vkCreateRenderPass = reinterpret_cast<PFN_vkCreateRenderPass>(vkGetDeviceProcAddr(dev, "vkCreateRenderPass"));
                vkCreateSampler = reinterpret_cast<PFN_vkCreateSampler>(vkGetDeviceProcAddr(dev, "vkCreateSampler"));
                vkCreateSemaphore = reinterpret_cast<PFN_vkCreateSemaphore>(vkGetDeviceProcAddr(dev, "vkCreateSemaphore"));
                vkCreateShaderModule = reinterpret_cast<PFN_vkCreateShaderModule>(vkGetDeviceProcAddr(dev, "vkCreateShaderModule"));
                vkCreateSwapchainKHR = reinterpret_cast<PFN_vkCreateSwapchainKHR>(vkGetDeviceProcAddr(dev, "vkCreateSwapchainKHR"));
                vkDestroyBuffer = reinterpret_cast<PFN_vkDestroyBuffer>(vkGetDeviceProcAddr(dev, "vkDestroyBuffer"));
                vkDestroyCommandPool = reinterpret_cast<PFN_vkDestroyCommandPool>(vkGetDeviceProcAddr(dev, "vkDestroyCommandPool"));
                vkDestroyDescriptorPool = reinterpret_cast<PFN_vkDestroyDescriptorPool>(vkGetDeviceProcAddr(dev, "vkDestroyDescriptorPool"));
                vkDestroyDescriptorSetLayout = reinterpret_cast<PFN_vkDestroyDescriptorSetLayout>(vkGetDeviceProcAddr(dev, "vkDestroyDescriptorSetLayout"));
                vkDestroyDevice = reinterpret_cast<PFN_vkDestroyDevice>(vkGetDeviceProcAddr(dev, "vkDestroyDevice"));
                vkDestroyFence = reinterpret_cast<PFN_vkDestroyFence>(vkGetDeviceProcAddr(dev, "vkDestroyFence"));
                vkDestroyFramebuffer = reinterpret_cast<PFN_vkDestroyFramebuffer>(vkGetDeviceProcAddr(dev, "vkDestroyFramebuffer"));
                vkDestroyImage = reinterpret_cast<PFN_vkDestroyImage>(vkGetDeviceProcAddr(dev, "vkDestroyImage"));
                vkDestroyImageView = reinterpret_cast<PFN_vkDestroyImageView>(vkGetDeviceProcAddr(dev, "vkDestroyImageView"));
                vkDestroyPipeline = reinterpret_cast<PFN_vkDestroyPipeline>(vkGetDeviceProcAddr(dev, "vkDestroyPipeline"));
                vkDestroyPipelineLayout = reinterpret_cast<PFN_vkDestroyPipelineLayout>(vkGetDeviceProcAddr(dev, "vkDestroyPipelineLayout"));
                vkDestroyRenderPass = reinterpret_cast<PFN_vkDestroyRenderPass>(vkGetDeviceProcAddr(dev, "vkDestroyRenderPass"));
                vkDestroySampler = reinterpret_cast<PFN_vkDestroySampler>(vkGetDeviceProcAddr(dev, "vkDestroySampler"));
                vkDestroySemaphore = reinterpret_cast<PFN_vkDestroySemaphore>(vkGetDeviceProcAddr(dev, "vkDestroySemaphore"));
                vkDestroyShaderModule = reinterpret_cast<PFN_vkDestroyShaderModule>(vkGetDeviceProcAddr(dev, "vkDestroyShaderModule"));
                vkDestroySwapchainKHR = reinterpret_cast<PFN_vkDestroySwapchainKHR>(vkGetDeviceProcAddr(dev, "vkDestroySwapchainKHR"));
                vkDeviceWaitIdle = reinterpret_cast<PFN_vkDeviceWaitIdle>(vkGetDeviceProcAddr(dev, "vkDeviceWaitIdle"));
                vkEndCommandBuffer = reinterpret_cast<PFN_vkEndCommandBuffer>(vkGetDeviceProcAddr(dev, "vkEndCommandBuffer"));
                vkFreeDescriptorSets = reinterpret_cast<PFN_vkFreeDescriptorSets>(vkGetDeviceProcAddr(dev, "vkFreeDescriptorSets"));
                vkFreeMemory = reinterpret_cast<PFN_vkFreeMemory>(vkGetDeviceProcAddr(dev, "vkFreeMemory"));
                vkGetBufferMemoryRequirements = reinterpret_cast<PFN_vkGetBufferMemoryRequirements>(vkGetDeviceProcAddr(dev, "vkGetBufferMemoryRequirements"));
                vkGetDeviceQueue = reinterpret_cast<PFN_vkGetDeviceQueue>(vkGetDeviceProcAddr(dev, "vkGetDeviceQueue"));
                vkGetImageMemoryRequirements = reinterpret_cast<PFN_vkGetImageMemoryRequirements>(vkGetDeviceProcAddr(dev, "vkGetImageMemoryRequirements"));
                vkGetSwapchainImagesKHR = reinterpret_cast<PFN_vkGetSwapchainImagesKHR>(vkGetDeviceProcAddr(dev, "vkGetSwapchainImagesKHR"));
                vkMapMemory = reinterpret_cast<PFN_vkMapMemory>(vkGetDeviceProcAddr(dev, "vkMapMemory"));
                vkQueuePresentKHR = reinterpret_cast<PFN_vkQueuePresentKHR>(vkGetDeviceProcAddr(dev, "vkQueuePresentKHR"));
                vkQueueSubmit = reinterpret_cast<PFN_vkQueueSubmit>(vkGetDeviceProcAddr(dev, "vkQueueSubmit"));
                vkQueueWaitIdle = reinterpret_cast<PFN_vkQueueWaitIdle>(vkGetDeviceProcAddr(dev, "vkQueueWaitIdle"));
                vkResetCommandBuffer = reinterpret_cast<PFN_vkResetCommandBuffer>(vkGetDeviceProcAddr(dev, "vkResetCommandBuffer"));
                vkResetFences = reinterpret_cast<PFN_vkResetFences>(vkGetDeviceProcAddr(dev, "vkResetFences"));
                vkUnmapMemory = reinterpret_cast<PFN_vkUnmapMemory>(vkGetDeviceProcAddr(dev, "vkUnmapMemory"));
                vkUpdateDescriptorSets = reinterpret_cast<PFN_vkUpdateDescriptorSets>(vkGetDeviceProcAddr(dev, "vkUpdateDescriptorSets"));
                vkWaitForFences = reinterpret_cast<PFN_vkWaitForFences>(vkGetDeviceProcAddr(dev, "vkWaitForFences"));
                const bool ok = vkAcquireNextImageKHR &&
                                vkAllocateCommandBuffers &&
                                vkAllocateDescriptorSets &&
                                vkAllocateMemory &&
                                vkBeginCommandBuffer &&
                                vkBindBufferMemory &&
                                vkBindImageMemory &&
                                vkCmdBeginRenderPass &&
                                vkCmdBindDescriptorSets &&
                                vkCmdBindPipeline &&
                                vkCmdBindVertexBuffers &&
                                vkCmdCopyBufferToImage &&
                                vkCmdDraw &&
                                vkCmdEndRenderPass &&
                                vkCmdPipelineBarrier &&
                                vkCmdPushConstants &&
                                vkCmdSetBlendConstants &&
                                vkCmdSetScissor &&
                                vkCmdSetViewport &&
                                vkCreateBuffer &&
                                vkCreateCommandPool &&
                                vkCreateDescriptorPool &&
                                vkCreateDescriptorSetLayout &&
                                vkCreateFence &&
                                vkCreateFramebuffer &&
                                vkCreateGraphicsPipelines &&
                                vkCreateImage &&
                                vkCreateImageView &&
                                vkCreatePipelineLayout &&
                                vkCreateRenderPass &&
                                vkCreateSampler &&
                                vkCreateSemaphore &&
                                vkCreateShaderModule &&
                                vkCreateSwapchainKHR &&
                                vkDestroyBuffer &&
                                vkDestroyCommandPool &&
                                vkDestroyDescriptorPool &&
                                vkDestroyDescriptorSetLayout &&
                                vkDestroyDevice &&
                                vkDestroyFence &&
                                vkDestroyFramebuffer &&
                                vkDestroyImage &&
                                vkDestroyImageView &&
                                vkDestroyPipeline &&
                                vkDestroyPipelineLayout &&
                                vkDestroyRenderPass &&
                                vkDestroySampler &&
                                vkDestroySemaphore &&
                                vkDestroyShaderModule &&
                                vkDestroySwapchainKHR &&
                                vkDeviceWaitIdle &&
                                vkEndCommandBuffer &&
                                vkFreeDescriptorSets &&
                                vkFreeMemory &&
                                vkGetBufferMemoryRequirements &&
                                vkGetDeviceQueue &&
                                vkGetImageMemoryRequirements &&
                                vkGetSwapchainImagesKHR &&
                                vkMapMemory &&
                                vkQueuePresentKHR &&
                                vkQueueSubmit &&
                                vkQueueWaitIdle &&
                                vkResetCommandBuffer &&
                                vkResetFences &&
                                vkUnmapMemory &&
                                vkUpdateDescriptorSets &&
                                vkWaitForFences;
                if (!ok) HLGS_VK_LOGE("failed to resolve one or more Vulkan device functions");
                return ok;
            }

            void unload()
            {
                if (lib) { dlclose(lib); lib = nullptr; }
                vkGetInstanceProcAddr = nullptr;
                vkCreateInstance = nullptr;
            }
        };
        VkProcs vk{};

        VkInstance instance = VK_NULL_HANDLE;
        VkPhysicalDevice phys = VK_NULL_HANDLE;
        VkDevice device = VK_NULL_HANDLE;
        uint32_t queueFamily = 0;
        VkQueue queue = VK_NULL_HANDLE;

        VkSurfaceKHR surface = VK_NULL_HANDLE;
        void *attachedWindow = nullptr;
        bool swapchainDirty = false;
        int32_t pendingWidth = 640;
        int32_t pendingHeight = 448;

        VkSwapchainKHR swapchain = VK_NULL_HANDLE;
        VkFormat swapFormat = VK_FORMAT_B8G8R8A8_UNORM;
        VkExtent2D swapExtent{640, 448};
        bool swapCanTransferDst = false;
        VkFormat depthFormat = VK_FORMAT_UNDEFINED;
        VkImage depthImage = VK_NULL_HANDLE;
        VkDeviceMemory depthMemory = VK_NULL_HANDLE;
        VkImageView depthView = VK_NULL_HANDLE;

        VkImage scaledColorImage = VK_NULL_HANDLE;
        VkDeviceMemory scaledColorMemory = VK_NULL_HANDLE;
        VkImageView scaledColorView = VK_NULL_HANDLE;
        VkImage scaledDepthImage = VK_NULL_HANDLE;
        VkDeviceMemory scaledDepthMemory = VK_NULL_HANDLE;
        VkImageView scaledDepthView = VK_NULL_HANDLE;
        VkRenderPass scaledRenderPass = VK_NULL_HANDLE;
        VkFramebuffer scaledFb = VK_NULL_HANDLE;
        VkExtent2D scaledExtent{0, 0};
        int scaledBuiltPct = 100;
        VkFormat scaledColorFmt = VK_FORMAT_UNDEFINED;
        VkFormat scaledDepthFmt = VK_FORMAT_UNDEFINED;
        bool scaledHasDepth = false;

        VkRenderPass renderPass = VK_NULL_HANDLE;
        VkFormat renderPassColorFmt = VK_FORMAT_UNDEFINED;
        VkFormat renderPassDepthFmt = VK_FORMAT_UNDEFINED;
        bool renderPassHasDepth = false;
        bool suboptimalLogged = false;
        VkCommandPool cmdPool = VK_NULL_HANDLE;
        std::array<VkCommandBuffer, kMaxFramesInFlight> cmdBufs{};
        std::array<VkSemaphore, kMaxFramesInFlight> imgAvailable{};
        std::array<VkSemaphore, kMaxFramesInFlight> renderFinished{};
        std::array<VkFence, kMaxFramesInFlight> inFlight{};
        std::array<HostBuffer, kMaxFramesInFlight> vbs{};
        std::array<HostBuffer, kMaxFramesInFlight> staging{};
        uint32_t frameSlot = 0;

        VkPipelineCache pipelineCache = VK_NULL_HANDLE;
        std::string pipelineCachePath;
        bool pipelineCacheDirty = false;
        uint64_t lastCacheSave = 0;

        double statFenceMs = 0.0, statAcquireMs = 0.0;
        uint64_t statDraws = 0, statUploads = 0, statUploadBytes = 0, statNewPipes = 0, statFrames = 0;

        VkDescriptorSetLayout descLayout = VK_NULL_HANDLE;
        VkDescriptorPool descPool = VK_NULL_HANDLE;
        VkPipelineLayout pipeLayout = VK_NULL_HANDLE;
        VkShaderModule vertMod = VK_NULL_HANDLE;
        VkShaderModule fragMod = VK_NULL_HANDLE;
        VkSampler samplerNearest = VK_NULL_HANDLE;
        VkSampler samplerLinear = VK_NULL_HANDLE;
        VkSampler samplerNearestRepeat = VK_NULL_HANDLE;
        VkSampler samplerLinearRepeat = VK_NULL_HANDLE;
        uint32_t blackBoxLoggedCount = 0;
        uint32_t rtSampLoggedCount = 0;
        uint32_t whiteTriLoggedCount = 0;
        uint32_t sbDiagFrames = 0;
        uint64_t sbDiagLastFrame = 0;
        bool sbPrevWide = false;
        uint64_t sbWideOnFrame = 0;
        uint32_t sbFightDiagFrames = 0;
        uint64_t sbFightDiagLastFrame = 0;

        GpuTex whiteTex{};
        std::unordered_map<uint64_t, GpuTex> gpuTextures;

        VkRenderPass offscreenRenderPass = VK_NULL_HANDLE;
        VkImage offscreenDepthImage = VK_NULL_HANDLE;
        VkDeviceMemory offscreenDepthMemory = VK_NULL_HANDLE;
        VkImageView offscreenDepthView = VK_NULL_HANDLE;
        std::unordered_map<uint32_t, OffscreenRT> offscreenRTs;

        std::vector<GpuVertex> pendingVerts;
        std::vector<PendingDraw> pendingDraws;
        std::vector<uint8_t> pendingTexBytes;
        std::vector<PendingTexUpload> pendingUploads;
        std::unordered_map<uint64_t, uint32_t> pendingUploadByKey;
        int32_t logicalW = 512;
        int32_t logicalH = 448;
        int32_t maxDrawnX = 0;
        int32_t maxDrawnY = 0;
        float aspectRatio = 0.0f;
        std::atomic<bool> wideCam{false};
        std::atomic<float> hudScale{1.0f};
        std::atomic<int> activeFilter{0};
        std::atomic<int> resPct{100};
        std::atomic<int> targetFps{60};
        std::atomic<bool> vsyncEnabled{false};
        std::atomic<uint32_t> fxOffMask{0};
        std::atomic<int> zeroFgMult{0};
        VkImage prevColorImage = VK_NULL_HANDLE;
        VkDeviceMemory prevColorMemory = VK_NULL_HANDLE;
        VkImageView prevColorView = VK_NULL_HANDLE;
        bool prevColorValid = false;
        VkShaderModule postVertMod = VK_NULL_HANDLE;
        VkShaderModule postFragMod = VK_NULL_HANDLE;
        VkDescriptorSetLayout postDescLayout = VK_NULL_HANDLE;
        VkPipelineLayout postPipeLayout = VK_NULL_HANDLE;
        VkDescriptorPool postDescPool = VK_NULL_HANDLE;
        VkDescriptorSet postDescSet = VK_NULL_HANDLE;
        VkPipeline postPipeline = VK_NULL_HANDLE;
        VkRenderPass postPipeRenderPass = VK_NULL_HANDLE;
        bool postReady = false;
        struct PostPushConstants {
            float invTexSize[2];
            uint32_t filterMode;
            float blendPrev;
            float sharpness;
        };
        static_assert(sizeof(PostPushConstants) == 20, "PostPushConstants must match post.frag");
        std::chrono::steady_clock::time_point lastPresentTime{};
        std::chrono::steady_clock::time_point fpsWindowStart{};
        uint32_t fpsWindowFrames = 0;
        std::atomic<int> measuredFps{0};

        std::vector<VkImage> swapImages;
        std::vector<VkImageView> swapViews;
        std::vector<VkFramebuffer> framebuffers;
        std::unordered_map<PipelineKey, VkPipeline, PipelineKeyHash> pipelines;

        uint32_t lastFbp = 0;
        uint32_t seenDisplayFbps[4] = {};
        uint32_t seenDisplayFbpCount = 0;
        uint64_t statSkippedOffscreen = 0;
        uint64_t statOffscreenRtDraws = 0;
        uint64_t statOffscreenRtSampled = 0;
        uint64_t statSkippedMissingTex = 0;
        uint64_t statTexMissRt = 0;
        uint64_t statTexMissBadFmt = 0;
        uint64_t statTexMissNotUp = 0;
        uint64_t statTexMissIncomp = 0;
        uint64_t statTexMissNoClut = 0;
        uint64_t statEarlyDrop = 0;
        uint64_t statEarlyNoMask = 0;
        uint64_t statEarlyEmptyVerts = 0;
        uint64_t statLocalToLocal = 0;
        uint64_t statAfailTwoPass = 0;
        uint64_t statWhiteDraws = 0;
        uint32_t l2lLoggedCount = 0;
        uint32_t whiteLoggedCount = 0;
        bool lastLoggedWideCam = false;
        bool hasLoggedWideCam = false;
        float lastLoggedAspect = -1.0f;

        uint32_t seenDrawFbps[4] = {};
        uint32_t seenDrawFbpCount = 0;
        uint64_t lastDrawTex0 = 0;
        uint32_t lastDrawTexaKey = 0;
        uint64_t lastDrawUploadSeq = 0;
        const CachedTexture *lastDecodedTex = nullptr;
        uint32_t imageIndex = 0;

        void recordDisplayFbp(uint32_t fbp)
        {
            for (uint32_t i = 0; i < seenDisplayFbpCount; ++i)
                if (seenDisplayFbps[i] == fbp) return;
            if (seenDisplayFbpCount < 4)
            {
                seenDisplayFbps[seenDisplayFbpCount++] = fbp;
            }
            else
            {
                seenDisplayFbps[0] = seenDisplayFbps[1];
                seenDisplayFbps[1] = seenDisplayFbps[2];
                seenDisplayFbps[2] = seenDisplayFbps[3];
                seenDisplayFbps[3] = fbp;
            }
        }

        bool isDisplayFbp(uint32_t fbp) const
        {
            for (uint32_t i = 0; i < seenDisplayFbpCount; ++i)
                if (seenDisplayFbps[i] == fbp) return true;
            return false;
        }

        void recordDrawFbp(uint32_t fbp)
        {
            for (uint32_t i = 0; i < seenDrawFbpCount; ++i)
                if (seenDrawFbps[i] == fbp) return;
            if (seenDrawFbpCount < 4)
                seenDrawFbps[seenDrawFbpCount++] = fbp;
        }
        uint64_t presentedFrames = 0;
        uint64_t frameCounter = 1;

        uint32_t findMemoryType(uint32_t typeBits, VkMemoryPropertyFlags props) const
        {
            VkPhysicalDeviceMemoryProperties mp{};
            vk.vkGetPhysicalDeviceMemoryProperties(phys, &mp);
            for (uint32_t i = 0; i < mp.memoryTypeCount; ++i)
            {
                if ((typeBits & (1u << i)) && (mp.memoryTypes[i].propertyFlags & props) == props)
                    return i;
            }
            return UINT32_MAX;
        }

        VkFormat chooseDepthFormat() const
        {
            const VkFormat candidates[] = {
                VK_FORMAT_D32_SFLOAT,
                VK_FORMAT_D24_UNORM_S8_UINT,
                VK_FORMAT_D16_UNORM,
            };
            for (VkFormat fmt : candidates)
            {
                VkFormatProperties props{};
                vk.vkGetPhysicalDeviceFormatProperties(phys, fmt, &props);
                if (props.optimalTilingFeatures & VK_FORMAT_FEATURE_DEPTH_STENCIL_ATTACHMENT_BIT)
                    return fmt;
            }
            return VK_FORMAT_UNDEFINED;
        }

        bool ensureHostBuffer(HostBuffer &hb, VkDeviceSize needed, VkBufferUsageFlags usage)
        {
            if (hb.buf != VK_NULL_HANDLE && hb.capacity >= needed)
                return true;
            destroyHostBuffer(hb);

            VkDeviceSize cap = std::max(needed, usage & VK_BUFFER_USAGE_VERTEX_BUFFER_BIT ? kInitialVbBytes : kInitialStagingBytes);
            VkBufferCreateInfo bci{};
            bci.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
            bci.size = cap;
            bci.usage = usage;
            bci.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
            if (vk.vkCreateBuffer(device, &bci, nullptr, &hb.buf) != VK_SUCCESS)
                return false;

            VkMemoryRequirements mr{};
            vk.vkGetBufferMemoryRequirements(device, hb.buf, &mr);
            const uint32_t memType = findMemoryType(
                mr.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
            if (memType == UINT32_MAX)
            {
                destroyHostBuffer(hb);
                return false;
            }
            VkMemoryAllocateInfo mai{};
            mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
            mai.allocationSize = mr.size;
            mai.memoryTypeIndex = memType;
            if (vk.vkAllocateMemory(device, &mai, nullptr, &hb.mem) != VK_SUCCESS)
            {
                destroyHostBuffer(hb);
                return false;
            }
            if (vk.vkBindBufferMemory(device, hb.buf, hb.mem, 0) != VK_SUCCESS)
            {
                destroyHostBuffer(hb);
                return false;
            }
            if (vk.vkMapMemory(device, hb.mem, 0, cap, 0, &hb.mapped) != VK_SUCCESS)
            {
                destroyHostBuffer(hb);
                return false;
            }
            hb.capacity = cap;
            return true;
        }

        void destroyHostBuffer(HostBuffer &hb)
        {
            if (device == VK_NULL_HANDLE) return;
            if (hb.mapped && hb.mem)
            {
                vk.vkUnmapMemory(device, hb.mem);
                hb.mapped = nullptr;
            }
            if (hb.buf) { vk.vkDestroyBuffer(device, hb.buf, nullptr); hb.buf = VK_NULL_HANDLE; }
            if (hb.mem) { vk.vkFreeMemory(device, hb.mem, nullptr); hb.mem = VK_NULL_HANDLE; }
            hb.capacity = 0;
        }

        VkDescriptorSet allocTextureDescriptor(VkImageView view, VkSampler sampler)
        {
            if (descPool == VK_NULL_HANDLE || descLayout == VK_NULL_HANDLE || view == VK_NULL_HANDLE || sampler == VK_NULL_HANDLE)
                return VK_NULL_HANDLE;

            VkDescriptorSetAllocateInfo ai{};
            ai.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
            ai.descriptorPool = descPool;
            ai.descriptorSetCount = 1;
            ai.pSetLayouts = &descLayout;
            VkDescriptorSet ds = VK_NULL_HANDLE;
            if (vk.vkAllocateDescriptorSets(device, &ai, &ds) != VK_SUCCESS)
                return VK_NULL_HANDLE;

            VkDescriptorImageInfo ii{};
            ii.sampler = sampler;
            ii.imageView = view;
            ii.imageLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;

            VkWriteDescriptorSet w{};
            w.sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
            w.dstSet = ds;
            w.dstBinding = 0;
            w.descriptorCount = 1;
            w.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
            w.pImageInfo = &ii;
            vk.vkUpdateDescriptorSets(device, 1, &w, 0, nullptr);
            return ds;
        }

        void destroyGpuTex(GpuTex &gt)
        {
            if (device == VK_NULL_HANDLE) return;
            if (descPool)
            {
                if (gt.descNearest) { vk.vkFreeDescriptorSets(device, descPool, 1, &gt.descNearest); gt.descNearest = VK_NULL_HANDLE; }
                if (gt.descLinear) { vk.vkFreeDescriptorSets(device, descPool, 1, &gt.descLinear); gt.descLinear = VK_NULL_HANDLE; }
                if (gt.descNearestRepeat) { vk.vkFreeDescriptorSets(device, descPool, 1, &gt.descNearestRepeat); gt.descNearestRepeat = VK_NULL_HANDLE; }
                if (gt.descLinearRepeat) { vk.vkFreeDescriptorSets(device, descPool, 1, &gt.descLinearRepeat); gt.descLinearRepeat = VK_NULL_HANDLE; }
            }
            if (gt.view) { vk.vkDestroyImageView(device, gt.view, nullptr); gt.view = VK_NULL_HANDLE; }
            if (gt.image) { vk.vkDestroyImage(device, gt.image, nullptr); gt.image = VK_NULL_HANDLE; }
            if (gt.memory) { vk.vkFreeMemory(device, gt.memory, nullptr); gt.memory = VK_NULL_HANDLE; }
            gt.w = 0;
            gt.h = 0;
            gt.generation = 0;
        }

        void destroyAllGpuTextures()
        {
            for (auto &kv : gpuTextures)
                destroyGpuTex(kv.second);
            gpuTextures.clear();
            destroyGpuTex(whiteTex);
        }

        void destroyOffscreenRT(OffscreenRT &rt)
        {
            if (device == VK_NULL_HANDLE) return;
            if (rt.fb) { vk.vkDestroyFramebuffer(device, rt.fb, nullptr); rt.fb = VK_NULL_HANDLE; }
            if (descPool)
            {
                if (rt.descNearest) { vk.vkFreeDescriptorSets(device, descPool, 1, &rt.descNearest); rt.descNearest = VK_NULL_HANDLE; }
                if (rt.descLinear) { vk.vkFreeDescriptorSets(device, descPool, 1, &rt.descLinear); rt.descLinear = VK_NULL_HANDLE; }
            }
            if (rt.view) { vk.vkDestroyImageView(device, rt.view, nullptr); rt.view = VK_NULL_HANDLE; }
            if (rt.image) { vk.vkDestroyImage(device, rt.image, nullptr); rt.image = VK_NULL_HANDLE; }
            if (rt.memory) { vk.vkFreeMemory(device, rt.memory, nullptr); rt.memory = VK_NULL_HANDLE; }
            rt.valid = false;
        }

        void destroyOffscreenResources()
        {
            if (device == VK_NULL_HANDLE) return;
            for (auto &kv : offscreenRTs)
                destroyOffscreenRT(kv.second);
            offscreenRTs.clear();
            if (offscreenDepthView) { vk.vkDestroyImageView(device, offscreenDepthView, nullptr); offscreenDepthView = VK_NULL_HANDLE; }
            if (offscreenDepthImage) { vk.vkDestroyImage(device, offscreenDepthImage, nullptr); offscreenDepthImage = VK_NULL_HANDLE; }
            if (offscreenDepthMemory) { vk.vkFreeMemory(device, offscreenDepthMemory, nullptr); offscreenDepthMemory = VK_NULL_HANDLE; }
            if (offscreenRenderPass) { vk.vkDestroyRenderPass(device, offscreenRenderPass, nullptr); offscreenRenderPass = VK_NULL_HANDLE; }
        }

        bool ensureOffscreenResources()
        {
            if (device == VK_NULL_HANDLE || renderPass == VK_NULL_HANDLE)
                return false;
            if (offscreenRenderPass != VK_NULL_HANDLE)
                return true;

            const bool useDepth = (depthView != VK_NULL_HANDLE && depthFormat != VK_FORMAT_UNDEFINED);
            if (useDepth)
            {
                VkImageCreateInfo dici{};
                dici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
                dici.imageType = VK_IMAGE_TYPE_2D;
                dici.format = depthFormat;
                dici.extent = {512u, 448u, 1u};
                dici.mipLevels = 1;
                dici.arrayLayers = 1;
                dici.samples = VK_SAMPLE_COUNT_1_BIT;
                dici.tiling = VK_IMAGE_TILING_OPTIMAL;
                dici.usage = VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT;
                dici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
                dici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
                if (vk.vkCreateImage(device, &dici, nullptr, &offscreenDepthImage) != VK_SUCCESS)
                {
                    destroyOffscreenResources();
                    return false;
                }
                VkMemoryRequirements mr{};
                vk.vkGetImageMemoryRequirements(device, offscreenDepthImage, &mr);
                const uint32_t memType = findMemoryType(mr.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
                if (memType == UINT32_MAX)
                {
                    destroyOffscreenResources();
                    return false;
                }
                VkMemoryAllocateInfo mai{};
                mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
                mai.allocationSize = mr.size;
                mai.memoryTypeIndex = memType;
                if (vk.vkAllocateMemory(device, &mai, nullptr, &offscreenDepthMemory) != VK_SUCCESS ||
                    vk.vkBindImageMemory(device, offscreenDepthImage, offscreenDepthMemory, 0) != VK_SUCCESS)
                {
                    destroyOffscreenResources();
                    return false;
                }
                VkImageViewCreateInfo ivci{};
                ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
                ivci.image = offscreenDepthImage;
                ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
                ivci.format = depthFormat;
                ivci.subresourceRange.aspectMask = VK_IMAGE_ASPECT_DEPTH_BIT;
                ivci.subresourceRange.levelCount = 1;
                ivci.subresourceRange.layerCount = 1;
                if (vk.vkCreateImageView(device, &ivci, nullptr, &offscreenDepthView) != VK_SUCCESS)
                {
                    destroyOffscreenResources();
                    return false;
                }
            }

            std::vector<VkAttachmentDescription> atts;
            VkAttachmentDescription colorAtt{};
            colorAtt.format = swapFormat;
            colorAtt.samples = VK_SAMPLE_COUNT_1_BIT;
            colorAtt.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
            colorAtt.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
            colorAtt.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
            colorAtt.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
            colorAtt.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
            colorAtt.finalLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
            atts.push_back(colorAtt);

            VkAttachmentReference colorRef{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
            VkAttachmentReference depthRef{1, VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL};
            if (useDepth)
            {
                VkAttachmentDescription depthAtt{};
                depthAtt.format = depthFormat;
                depthAtt.samples = VK_SAMPLE_COUNT_1_BIT;
                depthAtt.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
                depthAtt.storeOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
                depthAtt.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
                depthAtt.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
                depthAtt.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
                depthAtt.finalLayout = VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL;
                atts.push_back(depthAtt);
            }

            VkSubpassDescription subpass{};
            subpass.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
            subpass.colorAttachmentCount = 1;
            subpass.pColorAttachments = &colorRef;
            subpass.pDepthStencilAttachment = useDepth ? &depthRef : nullptr;

            VkSubpassDependency dep{};
            dep.srcSubpass = 0;
            dep.dstSubpass = VK_SUBPASS_EXTERNAL;
            dep.srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
            dep.dstStageMask = VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT;
            dep.srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
            dep.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;

            VkRenderPassCreateInfo rpci{};
            rpci.sType = VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO;
            rpci.attachmentCount = static_cast<uint32_t>(atts.size());
            rpci.pAttachments = atts.data();
            rpci.subpassCount = 1;
            rpci.pSubpasses = &subpass;
            rpci.dependencyCount = 1;
            rpci.pDependencies = &dep;
            if (vk.vkCreateRenderPass(device, &rpci, nullptr, &offscreenRenderPass) != VK_SUCCESS)
            {
                destroyOffscreenResources();
                return false;
            }
            return true;
        }

        OffscreenRT *getOrCreateOffscreenRT(uint32_t fbp)
        {
            auto it = offscreenRTs.find(fbp);
            if (it != offscreenRTs.end())
                return &it->second;
            if (offscreenRTs.size() >= kMaxOffscreenRTs)
                return nullptr;
            if (!ensureOffscreenResources())
                return nullptr;

            OffscreenRT rt{};
            rt.fbp = fbp;
            rt.w = 512;
            rt.h = 448;

            VkImageCreateInfo ici{};
            ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
            ici.imageType = VK_IMAGE_TYPE_2D;
            ici.format = swapFormat;
            ici.extent = {static_cast<uint32_t>(rt.w), static_cast<uint32_t>(rt.h), 1u};
            ici.mipLevels = 1;
            ici.arrayLayers = 1;
            ici.samples = VK_SAMPLE_COUNT_1_BIT;
            ici.tiling = VK_IMAGE_TILING_OPTIMAL;
            ici.usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
            ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
            ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
            if (vk.vkCreateImage(device, &ici, nullptr, &rt.image) != VK_SUCCESS)
                return nullptr;

            VkMemoryRequirements mr{};
            vk.vkGetImageMemoryRequirements(device, rt.image, &mr);
            const uint32_t memType = findMemoryType(mr.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
            if (memType == UINT32_MAX)
            {
                destroyOffscreenRT(rt);
                return nullptr;
            }
            VkMemoryAllocateInfo mai{};
            mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
            mai.allocationSize = mr.size;
            mai.memoryTypeIndex = memType;
            if (vk.vkAllocateMemory(device, &mai, nullptr, &rt.memory) != VK_SUCCESS ||
                vk.vkBindImageMemory(device, rt.image, rt.memory, 0) != VK_SUCCESS)
            {
                destroyOffscreenRT(rt);
                return nullptr;
            }

            VkImageViewCreateInfo ivci{};
            ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
            ivci.image = rt.image;
            ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
            ivci.format = swapFormat;
            ivci.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
            ivci.subresourceRange.levelCount = 1;
            ivci.subresourceRange.layerCount = 1;
            if (vk.vkCreateImageView(device, &ivci, nullptr, &rt.view) != VK_SUCCESS)
            {
                destroyOffscreenRT(rt);
                return nullptr;
            }

            VkImageView atts[2] = {rt.view, offscreenDepthView};
            VkFramebufferCreateInfo fbci{};
            fbci.sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO;
            fbci.renderPass = offscreenRenderPass;
            fbci.attachmentCount = (offscreenDepthView != VK_NULL_HANDLE) ? 2u : 1u;
            fbci.pAttachments = atts;
            fbci.width = static_cast<uint32_t>(rt.w);
            fbci.height = static_cast<uint32_t>(rt.h);
            fbci.layers = 1;
            if (vk.vkCreateFramebuffer(device, &fbci, nullptr, &rt.fb) != VK_SUCCESS)
            {
                destroyOffscreenRT(rt);
                return nullptr;
            }

            rt.descNearest = allocTextureDescriptor(rt.view, samplerNearest);
            rt.descLinear = allocTextureDescriptor(rt.view, samplerLinear);
            if (rt.descNearest == VK_NULL_HANDLE && rt.descLinear == VK_NULL_HANDLE)
            {
                destroyOffscreenRT(rt);
                return nullptr;
            }

            auto res = offscreenRTs.emplace(fbp, rt);
            return &res.first->second;
        }

        void evictGpuTexturesIfNeeded()
        {
            while (gpuTextures.size() >= kMaxGpuTextures)
            {
                auto oldest = gpuTextures.end();
                for (auto it = gpuTextures.begin(); it != gpuTextures.end(); ++it)
                {
                    if (it->second.lastUsedFrame + kMaxFramesInFlight <= frameCounter)
                    {
                        if (oldest == gpuTextures.end() || it->second.lastUsedFrame < oldest->second.lastUsedFrame)
                            oldest = it;
                    }
                }
                if (oldest == gpuTextures.end())
                    break;
                destroyGpuTex(oldest->second);
                gpuTextures.erase(oldest);
            }
        }

        bool createGpuImage2D(int32_t w, int32_t h, GpuTex &out)
        {
            destroyGpuTex(out);
            VkImageCreateInfo ici{};
            ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
            ici.imageType = VK_IMAGE_TYPE_2D;
            ici.format = VK_FORMAT_R8G8B8A8_UNORM;
            ici.extent = {static_cast<uint32_t>(w), static_cast<uint32_t>(h), 1};
            ici.mipLevels = 1;
            ici.arrayLayers = 1;
            ici.samples = VK_SAMPLE_COUNT_1_BIT;
            ici.tiling = VK_IMAGE_TILING_OPTIMAL;
            ici.usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
            ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
            ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
            if (vk.vkCreateImage(device, &ici, nullptr, &out.image) != VK_SUCCESS)
                return false;

            VkMemoryRequirements mr{};
            vk.vkGetImageMemoryRequirements(device, out.image, &mr);
            const uint32_t memType = findMemoryType(mr.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
            if (memType == UINT32_MAX)
            {
                destroyGpuTex(out);
                return false;
            }
            VkMemoryAllocateInfo mai{};
            mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
            mai.allocationSize = mr.size;
            mai.memoryTypeIndex = memType;
            if (vk.vkAllocateMemory(device, &mai, nullptr, &out.memory) != VK_SUCCESS)
            {
                destroyGpuTex(out);
                return false;
            }
            if (vk.vkBindImageMemory(device, out.image, out.memory, 0) != VK_SUCCESS)
            {
                destroyGpuTex(out);
                return false;
            }

            VkImageViewCreateInfo ivci{};
            ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
            ivci.image = out.image;
            ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
            ivci.format = VK_FORMAT_R8G8B8A8_UNORM;
            ivci.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
            ivci.subresourceRange.levelCount = 1;
            ivci.subresourceRange.layerCount = 1;
            if (vk.vkCreateImageView(device, &ivci, nullptr, &out.view) != VK_SUCCESS)
            {
                destroyGpuTex(out);
                return false;
            }

            out.descNearest = allocTextureDescriptor(out.view, samplerNearest);
            out.descLinear = allocTextureDescriptor(out.view, samplerLinear);
            out.w = w;
            out.h = h;
            return out.descNearest != VK_NULL_HANDLE;
        }

        void recordImageUpload(VkCommandBuffer cmd, VkImage image, int32_t w, int32_t h, VkDeviceSize stagingOffset)
        {
            VkImageMemoryBarrier toTransfer{};
            toTransfer.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
            toTransfer.srcAccessMask = 0;
            toTransfer.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
            toTransfer.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
            toTransfer.newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
            toTransfer.image = image;
            toTransfer.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
            toTransfer.subresourceRange.levelCount = 1;
            toTransfer.subresourceRange.layerCount = 1;
            vk.vkCmdPipelineBarrier(cmd,
                                 VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,
                                 VK_PIPELINE_STAGE_TRANSFER_BIT,
                                 0, 0, nullptr, 0, nullptr, 1, &toTransfer);

            VkBufferImageCopy region{};
            region.bufferOffset = stagingOffset;
            region.imageSubresource.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
            region.imageSubresource.layerCount = 1;
            region.imageExtent = {static_cast<uint32_t>(w), static_cast<uint32_t>(h), 1};
            vk.vkCmdCopyBufferToImage(cmd, staging[frameSlot].buf, image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &region);

            VkImageMemoryBarrier toShader{};
            toShader.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
            toShader.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
            toShader.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
            toShader.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
            toShader.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
            toShader.image = image;
            toShader.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
            toShader.subresourceRange.levelCount = 1;
            toShader.subresourceRange.layerCount = 1;
            vk.vkCmdPipelineBarrier(cmd,
                                 VK_PIPELINE_STAGE_TRANSFER_BIT,
                                 VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                                 0, 0, nullptr, 0, nullptr, 1, &toShader);
        }

        bool createWhiteFallbackTexture()
        {
            if (whiteTex.image != VK_NULL_HANDLE)
                return true;
            if (!createGpuImage2D(1, 1, whiteTex))
                return false;
            if (!ensureHostBuffer(staging[frameSlot], 4, VK_BUFFER_USAGE_TRANSFER_SRC_BIT))
                return false;
            const uint8_t px[4] = {255, 255, 255, 128};
            std::memcpy(staging[frameSlot].mapped, px, 4);

            VkCommandBuffer cmd = cmdBufs[0];
            vk.vkResetCommandBuffer(cmd, 0);
            VkCommandBufferBeginInfo bi{};
            bi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
            bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
            vk.vkBeginCommandBuffer(cmd, &bi);
            recordImageUpload(cmd, whiteTex.image, 1, 1, 0);
            vk.vkEndCommandBuffer(cmd);

            VkSubmitInfo si{};
            si.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
            si.commandBufferCount = 1;
            si.pCommandBuffers = &cmd;
            vk.vkQueueSubmit(queue, 1, &si, VK_NULL_HANDLE);
            vk.vkQueueWaitIdle(queue);
            return true;
        }

        bool createInstance(bool validation, const std::string &customDriverPath,
                            const std::string &customDriverDir,
                            const std::string &customDriverLib,
                            const std::string &customHookDir)
        {
            VkApplicationInfo app{};
            app.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
            app.pApplicationName = "NSUN5PortGS";
            app.apiVersion = VK_API_VERSION_1_1;

            std::vector<const char *> exts;
            exts.push_back(VK_KHR_SURFACE_EXTENSION_NAME);
#if defined(__ANDROID__)
            exts.push_back(VK_KHR_ANDROID_SURFACE_EXTENSION_NAME);
#endif
            const char *valLayer = "VK_LAYER_KHRONOS_validation";
            VkInstanceCreateInfo ci{};
            ci.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
            ci.pApplicationInfo = &app;
            ci.enabledExtensionCount = static_cast<uint32_t>(exts.size());
            ci.ppEnabledExtensionNames = exts.data();
            if (validation)
            {
                ci.enabledLayerCount = 1;
                ci.ppEnabledLayerNames = &valLayer;
            }
            const char *customPath = customDriverPath.empty() ? nullptr : customDriverPath.c_str();
            const char *cDir = customDriverDir.empty() ? nullptr : customDriverDir.c_str();
            const char *cLib = customDriverLib.empty() ? nullptr : customDriverLib.c_str();
            const char *cHook = customHookDir.empty() ? nullptr : customHookDir.c_str();
            if (!vk.loadGlobal(customPath, cDir, cLib, cHook))
                return false;
            VkResult res = vk.vkCreateInstance(&ci, nullptr, &instance);
            if (res != VK_SUCCESS && vk.usingCustomDriver)
            {
                HLGS_VK_LOGW("custom driver vkCreateInstance failed (%d); falling back to libvulkan.so", static_cast<int>(res));
                vk.resetGlobal();
                if (!vk.loadGlobal(nullptr))
                    return false;
                res = vk.vkCreateInstance(&ci, nullptr, &instance);
            }
            if (res != VK_SUCCESS)
            {
                HLGS_VK_LOGE("vkCreateInstance failed: %d", static_cast<int>(res));
                return false;
            }
            if (!vk.loadInstance(instance))
            {
                if (vk.vkDestroyInstance)
                    vk.vkDestroyInstance(instance, nullptr);
                instance = VK_NULL_HANDLE;
                return false;
            }
            HLGS_VK_LOGI("Vulkan loaded via %s", vk.usingCustomDriver ? "custom ICD dlopen" : "system libvulkan.so");
            return true;
        }

        bool pickDevice()
        {
            uint32_t count = 0;
            if (vk.vkEnumeratePhysicalDevices(instance, &count, nullptr) != VK_SUCCESS || count == 0)
            {
                HLGS_VK_LOGE("no Vulkan physical devices found");
                return false;
            }
            std::vector<VkPhysicalDevice> devs(count);
            vk.vkEnumeratePhysicalDevices(instance, &count, devs.data());
            int bestScore = -1;
            VkPhysicalDevice bestPhys = VK_NULL_HANDLE;
            for (VkPhysicalDevice cand : devs)
            {
                VkPhysicalDeviceProperties cp{};
                vk.vkGetPhysicalDeviceProperties(cand, &cp);
                if (cp.deviceType == VK_PHYSICAL_DEVICE_TYPE_CPU)
                {
                    HLGS_VK_LOGW("skipping CPU software Vulkan device: %s", cp.deviceName);
                    continue;
                }
                int score = 1;
                if (cp.deviceType == VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU) score = 100;
                else if (cp.deviceType == VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU) score = 80;
                else if (cp.deviceType == VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU) score = 40;
                if (score > bestScore)
                {
                    bestScore = score;
                    bestPhys = cand;
                }
            }
            if (bestPhys == VK_NULL_HANDLE)
            {
                HLGS_VK_LOGE("no hardware Vulkan GPU found (CPU/SwiftShader rejected)");
                return false;
            }
            phys = bestPhys;

            VkPhysicalDeviceProperties props{};
            vk.vkGetPhysicalDeviceProperties(phys, &props);
            HLGS_VK_LOGI("GPU: %s (API %u.%u.%u, driver %u)",
                         props.deviceName,
                         VK_VERSION_MAJOR(props.apiVersion),
                         VK_VERSION_MINOR(props.apiVersion),
                         VK_VERSION_PATCH(props.apiVersion),
                         props.driverVersion);

            uint32_t qCount = 0;
            vk.vkGetPhysicalDeviceQueueFamilyProperties(phys, &qCount, nullptr);
            std::vector<VkQueueFamilyProperties> qProps(qCount);
            vk.vkGetPhysicalDeviceQueueFamilyProperties(phys, &qCount, qProps.data());
            bool foundQueue = false;
            for (uint32_t i = 0; i < qCount; ++i)
            {
                if (qProps[i].queueFlags & VK_QUEUE_GRAPHICS_BIT)
                {
                    queueFamily = i;
                    foundQueue = true;
                    break;
                }
            }
            if (!foundQueue)
            {
                HLGS_VK_LOGE("no graphics queue family found");
                return false;
            }

            float prio = 1.0f;
            VkDeviceQueueCreateInfo qci{};
            qci.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
            qci.queueFamilyIndex = queueFamily;
            qci.queueCount = 1;
            qci.pQueuePriorities = &prio;

            VkPhysicalDeviceFeatures enabledFeatures{};
            const char *devExts[] = {VK_KHR_SWAPCHAIN_EXTENSION_NAME};
            VkDeviceCreateInfo dci{};
            dci.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
            dci.queueCreateInfoCount = 1;
            dci.pQueueCreateInfos = &qci;
            dci.enabledExtensionCount = 1;
            dci.ppEnabledExtensionNames = devExts;
            dci.pEnabledFeatures = &enabledFeatures;
            const VkResult res = vk.vkCreateDevice(phys, &dci, nullptr, &device);
            if (res != VK_SUCCESS)
            {
                HLGS_VK_LOGE("vkCreateDevice failed: %d", static_cast<int>(res));
                return false;
            }
            if (!vk.loadDevice(device))
            {
                if (vk.vkDestroyDevice)
                    vk.vkDestroyDevice(device, nullptr);
                device = VK_NULL_HANDLE;
                return false;
            }
            vk.vkGetDeviceQueue(device, queueFamily, 0, &queue);
            depthFormat = chooseDepthFormat();
            return true;
        }

        bool createSyncAndCommands()
        {
            VkCommandPoolCreateInfo cpci{};
            cpci.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
            cpci.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
            cpci.queueFamilyIndex = queueFamily;
            if (vk.vkCreateCommandPool(device, &cpci, nullptr, &cmdPool) != VK_SUCCESS)
                return false;

            VkCommandBufferAllocateInfo cbai{};
            cbai.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
            cbai.commandPool = cmdPool;
            cbai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
            cbai.commandBufferCount = kMaxFramesInFlight;
            if (vk.vkAllocateCommandBuffers(device, &cbai, cmdBufs.data()) != VK_SUCCESS)
                return false;

            VkSemaphoreCreateInfo sci{};
            sci.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
            VkFenceCreateInfo fci{};
            fci.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
            fci.flags = VK_FENCE_CREATE_SIGNALED_BIT;

            for (uint32_t i = 0; i < kMaxFramesInFlight; ++i)
            {
                if (vk.vkCreateSemaphore(device, &sci, nullptr, &imgAvailable[i]) != VK_SUCCESS ||
                    vk.vkCreateSemaphore(device, &sci, nullptr, &renderFinished[i]) != VK_SUCCESS ||
                    vk.vkCreateFence(device, &fci, nullptr, &inFlight[i]) != VK_SUCCESS)
                    return false;
                if (!ensureHostBuffer(vbs[i], kInitialVbBytes, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT))
                    return false;
                if (!ensureHostBuffer(staging[i], kInitialStagingBytes, VK_BUFFER_USAGE_TRANSFER_SRC_BIT))
                    return false;
            }
            return true;
        }

        void destroySyncAndCommands()
        {
            if (device == VK_NULL_HANDLE) return;
            for (uint32_t i = 0; i < kMaxFramesInFlight; ++i)
            {
                destroyHostBuffer(vbs[i]);
                destroyHostBuffer(staging[i]);
                if (imgAvailable[i]) { vk.vkDestroySemaphore(device, imgAvailable[i], nullptr); imgAvailable[i] = VK_NULL_HANDLE; }
                if (renderFinished[i]) { vk.vkDestroySemaphore(device, renderFinished[i], nullptr); renderFinished[i] = VK_NULL_HANDLE; }
                if (inFlight[i]) { vk.vkDestroyFence(device, inFlight[i], nullptr); inFlight[i] = VK_NULL_HANDLE; }
            }
            if (cmdPool)
            {
                vk.vkDestroyCommandPool(device, cmdPool, nullptr);
                cmdPool = VK_NULL_HANDLE;
                cmdBufs.fill(VK_NULL_HANDLE);
            }
        }

        bool createSamplersAndPool()
        {
            VkSamplerCreateInfo si{};
            si.sType = VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO;
            si.magFilter = VK_FILTER_NEAREST;
            si.minFilter = VK_FILTER_NEAREST;
            si.addressModeU = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
            si.addressModeV = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
            si.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
            si.maxLod = 1.0f;
            if (vk.vkCreateSampler(device, &si, nullptr, &samplerNearest) != VK_SUCCESS)
                return false;
            si.magFilter = VK_FILTER_LINEAR;
            si.minFilter = VK_FILTER_LINEAR;
            if (vk.vkCreateSampler(device, &si, nullptr, &samplerLinear) != VK_SUCCESS)
                return false;
            si.addressModeU = VK_SAMPLER_ADDRESS_MODE_REPEAT;
            si.addressModeV = VK_SAMPLER_ADDRESS_MODE_REPEAT;
            si.addressModeW = VK_SAMPLER_ADDRESS_MODE_REPEAT;
            si.magFilter = VK_FILTER_NEAREST;
            si.minFilter = VK_FILTER_NEAREST;
            if (vk.vkCreateSampler(device, &si, nullptr, &samplerNearestRepeat) != VK_SUCCESS)
                return false;
            si.magFilter = VK_FILTER_LINEAR;
            si.minFilter = VK_FILTER_LINEAR;
            if (vk.vkCreateSampler(device, &si, nullptr, &samplerLinearRepeat) != VK_SUCCESS)
                return false;

            VkDescriptorPoolSize ps{};
            ps.type = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
            ps.descriptorCount = kMaxDescriptorSets;

            VkDescriptorPoolCreateInfo dpci{};
            dpci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
            dpci.flags = VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT;
            dpci.maxSets = kMaxDescriptorSets;
            dpci.poolSizeCount = 1;
            dpci.pPoolSizes = &ps;
            return vk.vkCreateDescriptorPool(device, &dpci, nullptr, &descPool) == VK_SUCCESS;
        }

        void destroySamplersAndPool()
        {
            if (device == VK_NULL_HANDLE) return;
            destroyOffscreenResources();
            destroyAllGpuTextures();
            if (descPool) { vk.vkDestroyDescriptorPool(device, descPool, nullptr); descPool = VK_NULL_HANDLE; }
            if (samplerNearest) { vk.vkDestroySampler(device, samplerNearest, nullptr); samplerNearest = VK_NULL_HANDLE; }
            if (samplerLinear) { vk.vkDestroySampler(device, samplerLinear, nullptr); samplerLinear = VK_NULL_HANDLE; }
            if (samplerNearestRepeat) { vk.vkDestroySampler(device, samplerNearestRepeat, nullptr); samplerNearestRepeat = VK_NULL_HANDLE; }
            if (samplerLinearRepeat) { vk.vkDestroySampler(device, samplerLinearRepeat, nullptr); samplerLinearRepeat = VK_NULL_HANDLE; }
        }

        bool createSurfaceForWindow(void *nativeWindow)
        {
            destroySurface();
            if (!nativeWindow || instance == VK_NULL_HANDLE)
                return false;
#if defined(__ANDROID__)
            VkAndroidSurfaceCreateInfoKHR sci{};
            sci.sType = VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR;
            sci.window = static_cast<ANativeWindow *>(nativeWindow);
            const VkResult res = vk.vkCreateAndroidSurfaceKHR(instance, &sci, nullptr, &surface);
            if (res != VK_SUCCESS)
            {
                HLGS_VK_LOGE("vkCreateAndroidSurfaceKHR failed: %d", static_cast<int>(res));
                surface = VK_NULL_HANDLE;
                return false;
            }
            attachedWindow = nativeWindow;
            HLGS_VK_LOGI("Android VkSurfaceKHR created");
            return true;
#else
            (void)nativeWindow;
            return false;
#endif
        }

        void destroySurface()
        {
            destroySwapchain(false);
            if (surface != VK_NULL_HANDLE && instance != VK_NULL_HANDLE)
            {
                vk.vkDestroySurfaceKHR(instance, surface, nullptr);
                surface = VK_NULL_HANDLE;
            }
            attachedWindow = nullptr;
        }

        bool createDepthResources()
        {
            if (depthFormat == VK_FORMAT_UNDEFINED)
                return true;

            VkImageCreateInfo ici{};
            ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
            ici.imageType = VK_IMAGE_TYPE_2D;
            ici.format = depthFormat;
            ici.extent = {swapExtent.width, swapExtent.height, 1};
            ici.mipLevels = 1;
            ici.arrayLayers = 1;
            ici.samples = VK_SAMPLE_COUNT_1_BIT;
            ici.tiling = VK_IMAGE_TILING_OPTIMAL;
            ici.usage = VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT;
            ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
            ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
            if (vk.vkCreateImage(device, &ici, nullptr, &depthImage) != VK_SUCCESS)
                return false;

            VkMemoryRequirements mr{};
            vk.vkGetImageMemoryRequirements(device, depthImage, &mr);
            const uint32_t memType = findMemoryType(mr.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
            if (memType == UINT32_MAX)
                return false;

            VkMemoryAllocateInfo mai{};
            mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
            mai.allocationSize = mr.size;
            mai.memoryTypeIndex = memType;
            if (vk.vkAllocateMemory(device, &mai, nullptr, &depthMemory) != VK_SUCCESS)
                return false;
            if (vk.vkBindImageMemory(device, depthImage, depthMemory, 0) != VK_SUCCESS)
                return false;

            VkImageViewCreateInfo ivci{};
            ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
            ivci.image = depthImage;
            ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
            ivci.format = depthFormat;
            ivci.subresourceRange.aspectMask = VK_IMAGE_ASPECT_DEPTH_BIT;
            ivci.subresourceRange.levelCount = 1;
            ivci.subresourceRange.layerCount = 1;
            return vk.vkCreateImageView(device, &ivci, nullptr, &depthView) == VK_SUCCESS;
        }

        void destroyDepthResources()
        {
            if (device == VK_NULL_HANDLE) return;
            if (depthView) { vk.vkDestroyImageView(device, depthView, nullptr); depthView = VK_NULL_HANDLE; }
            if (depthImage) { vk.vkDestroyImage(device, depthImage, nullptr); depthImage = VK_NULL_HANDLE; }
            if (depthMemory) { vk.vkFreeMemory(device, depthMemory, nullptr); depthMemory = VK_NULL_HANDLE; }
        }

        void destroyScaledResources(bool keepRenderPass = false)
        {
            if (device == VK_NULL_HANDLE) return;
            if (scaledFb) { vk.vkDestroyFramebuffer(device, scaledFb, nullptr); scaledFb = VK_NULL_HANDLE; }
            if (scaledDepthView) { vk.vkDestroyImageView(device, scaledDepthView, nullptr); scaledDepthView = VK_NULL_HANDLE; }
            if (scaledDepthImage) { vk.vkDestroyImage(device, scaledDepthImage, nullptr); scaledDepthImage = VK_NULL_HANDLE; }
            if (scaledDepthMemory) { vk.vkFreeMemory(device, scaledDepthMemory, nullptr); scaledDepthMemory = VK_NULL_HANDLE; }
            if (prevColorView) { vk.vkDestroyImageView(device, prevColorView, nullptr); prevColorView = VK_NULL_HANDLE; }
            if (prevColorImage) { vk.vkDestroyImage(device, prevColorImage, nullptr); prevColorImage = VK_NULL_HANDLE; }
            if (prevColorMemory) { vk.vkFreeMemory(device, prevColorMemory, nullptr); prevColorMemory = VK_NULL_HANDLE; }
            prevColorValid = false;
            if (scaledColorView) { vk.vkDestroyImageView(device, scaledColorView, nullptr); scaledColorView = VK_NULL_HANDLE; }
            if (scaledColorImage) { vk.vkDestroyImage(device, scaledColorImage, nullptr); scaledColorImage = VK_NULL_HANDLE; }
            if (scaledColorMemory) { vk.vkFreeMemory(device, scaledColorMemory, nullptr); scaledColorMemory = VK_NULL_HANDLE; }
            if (!keepRenderPass && scaledRenderPass)
            {
                vk.vkDestroyRenderPass(device, scaledRenderPass, nullptr);
                scaledRenderPass = VK_NULL_HANDLE;
                scaledColorFmt = VK_FORMAT_UNDEFINED;
                scaledDepthFmt = VK_FORMAT_UNDEFINED;
                scaledHasDepth = false;
            }
            scaledExtent = {0, 0};
            scaledBuiltPct = 100;
        }

        bool ensureScaledTarget(int pct)
        {
            if (!swapCanTransferDst || !vk.vkCmdBlitImage || swapExtent.width == 0 || swapExtent.height == 0)
                return false;
            const double s = static_cast<double>(std::clamp(pct, 50, 200)) / 100.0;
            uint32_t w = static_cast<uint32_t>(std::lround(static_cast<double>(swapExtent.width) * s));
            uint32_t h = static_cast<uint32_t>(std::lround(static_cast<double>(swapExtent.height) * s));
            if (w > 4096u || h > 4096u)
            {
                const double k = std::min(4096.0 / static_cast<double>(w), 4096.0 / static_cast<double>(h));
                w = static_cast<uint32_t>(std::lround(static_cast<double>(w) * k));
                h = static_cast<uint32_t>(std::lround(static_cast<double>(h) * k));
            }
            w = std::max(320u, w & ~1u);
            h = std::max(180u, h & ~1u);
            const bool wantDepth = (depthView != VK_NULL_HANDLE && depthFormat != VK_FORMAT_UNDEFINED);
            if (scaledFb != VK_NULL_HANDLE && scaledRenderPass != VK_NULL_HANDLE &&
                scaledExtent.width == w && scaledExtent.height == h &&
                scaledColorFmt == swapFormat && scaledDepthFmt == depthFormat && scaledHasDepth == wantDepth)
                return true;

            vk.vkDeviceWaitIdle(device);
            const bool rpCompat = (scaledRenderPass != VK_NULL_HANDLE &&
                                   scaledColorFmt == swapFormat &&
                                   scaledDepthFmt == depthFormat &&
                                   scaledHasDepth == wantDepth);
            destroyScaledResources(rpCompat);

            VkImageCreateInfo ici{};
            ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
            ici.imageType = VK_IMAGE_TYPE_2D;
            ici.format = swapFormat;
            ici.extent = {w, h, 1};
            ici.mipLevels = 1;
            ici.arrayLayers = 1;
            ici.samples = VK_SAMPLE_COUNT_1_BIT;
            ici.tiling = VK_IMAGE_TILING_OPTIMAL;
            ici.usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
            ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
            ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
            if (vk.vkCreateImage(device, &ici, nullptr, &scaledColorImage) != VK_SUCCESS)
            {
                destroyScaledResources(false);
                return false;
            }
            VkMemoryRequirements mr{};
            vk.vkGetImageMemoryRequirements(device, scaledColorImage, &mr);
            const uint32_t cMem = findMemoryType(mr.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
            if (cMem == UINT32_MAX)
            {
                destroyScaledResources(false);
                return false;
            }
            VkMemoryAllocateInfo mai{};
            mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
            mai.allocationSize = mr.size;
            mai.memoryTypeIndex = cMem;
            if (vk.vkAllocateMemory(device, &mai, nullptr, &scaledColorMemory) != VK_SUCCESS ||
                vk.vkBindImageMemory(device, scaledColorImage, scaledColorMemory, 0) != VK_SUCCESS)
            {
                destroyScaledResources(false);
                return false;
            }
            VkImageViewCreateInfo ivci{};
            ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
            ivci.image = scaledColorImage;
            ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
            ivci.format = swapFormat;
            ivci.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
            ivci.subresourceRange.levelCount = 1;
            ivci.subresourceRange.layerCount = 1;
            if (vk.vkCreateImageView(device, &ivci, nullptr, &scaledColorView) != VK_SUCCESS)
            {
                destroyScaledResources(false);
                return false;
            }
            // Previous frame image for lightweight ZeroFG blending (optional; failures fall back cleanly).
            {
                VkImageCreateInfo pici = ici;
                pici.usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
                if (vk.vkCreateImage(device, &pici, nullptr, &prevColorImage) == VK_SUCCESS)
                {
                    VkMemoryRequirements pmr{};
                    vk.vkGetImageMemoryRequirements(device, prevColorImage, &pmr);
                    const uint32_t pMem = findMemoryType(pmr.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
                    VkMemoryAllocateInfo pmai{};
                    pmai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
                    pmai.allocationSize = pmr.size;
                    pmai.memoryTypeIndex = pMem;
                    if (pMem != UINT32_MAX &&
                        vk.vkAllocateMemory(device, &pmai, nullptr, &prevColorMemory) == VK_SUCCESS &&
                        vk.vkBindImageMemory(device, prevColorImage, prevColorMemory, 0) == VK_SUCCESS)
                    {
                        VkImageViewCreateInfo pivci = ivci;
                        pivci.image = prevColorImage;
                        if (vk.vkCreateImageView(device, &pivci, nullptr, &prevColorView) != VK_SUCCESS)
                        {
                            vk.vkDestroyImage(device, prevColorImage, nullptr);
                            prevColorImage = VK_NULL_HANDLE;
                            vk.vkFreeMemory(device, prevColorMemory, nullptr);
                            prevColorMemory = VK_NULL_HANDLE;
                        }
                    }
                    else
                    {
                        vk.vkDestroyImage(device, prevColorImage, nullptr);
                        prevColorImage = VK_NULL_HANDLE;
                        if (prevColorMemory) { vk.vkFreeMemory(device, prevColorMemory, nullptr); prevColorMemory = VK_NULL_HANDLE; }
                    }
                }
                prevColorValid = false;
            }

            if (wantDepth)
            {
                VkImageCreateInfo dici{};
                dici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
                dici.imageType = VK_IMAGE_TYPE_2D;
                dici.format = depthFormat;
                dici.extent = {w, h, 1};
                dici.mipLevels = 1;
                dici.arrayLayers = 1;
                dici.samples = VK_SAMPLE_COUNT_1_BIT;
                dici.tiling = VK_IMAGE_TILING_OPTIMAL;
                dici.usage = VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT;
                dici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
                dici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
                if (vk.vkCreateImage(device, &dici, nullptr, &scaledDepthImage) != VK_SUCCESS)
                {
                    destroyScaledResources(false);
                    return false;
                }
                VkMemoryRequirements dmr{};
                vk.vkGetImageMemoryRequirements(device, scaledDepthImage, &dmr);
                const uint32_t dMem = findMemoryType(dmr.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
                if (dMem == UINT32_MAX)
                {
                    destroyScaledResources(false);
                    return false;
                }
                VkMemoryAllocateInfo dmai{};
                dmai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
                dmai.allocationSize = dmr.size;
                dmai.memoryTypeIndex = dMem;
                if (vk.vkAllocateMemory(device, &dmai, nullptr, &scaledDepthMemory) != VK_SUCCESS ||
                    vk.vkBindImageMemory(device, scaledDepthImage, scaledDepthMemory, 0) != VK_SUCCESS)
                {
                    destroyScaledResources(false);
                    return false;
                }
                VkImageViewCreateInfo divci{};
                divci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
                divci.image = scaledDepthImage;
                divci.viewType = VK_IMAGE_VIEW_TYPE_2D;
                divci.format = depthFormat;
                divci.subresourceRange.aspectMask = VK_IMAGE_ASPECT_DEPTH_BIT;
                divci.subresourceRange.levelCount = 1;
                divci.subresourceRange.layerCount = 1;
                if (vk.vkCreateImageView(device, &divci, nullptr, &scaledDepthView) != VK_SUCCESS)
                {
                    destroyScaledResources(false);
                    return false;
                }
            }

            if (scaledRenderPass == VK_NULL_HANDLE)
            {
                std::vector<VkAttachmentDescription> atts;
                VkAttachmentDescription colorAtt{};
                colorAtt.format = swapFormat;
                colorAtt.samples = VK_SAMPLE_COUNT_1_BIT;
                colorAtt.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
                colorAtt.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
                colorAtt.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
                colorAtt.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
                colorAtt.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
                colorAtt.finalLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
                atts.push_back(colorAtt);
                VkAttachmentReference colorRef{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
                VkAttachmentReference depthRef{1, VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL};
                if (wantDepth)
                {
                    VkAttachmentDescription depthAtt{};
                    depthAtt.format = depthFormat;
                    depthAtt.samples = VK_SAMPLE_COUNT_1_BIT;
                    depthAtt.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
                    depthAtt.storeOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
                    depthAtt.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
                    depthAtt.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
                    depthAtt.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
                    depthAtt.finalLayout = VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL;
                    atts.push_back(depthAtt);
                }
                VkSubpassDescription subpass{};
                subpass.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
                subpass.colorAttachmentCount = 1;
                subpass.pColorAttachments = &colorRef;
                subpass.pDepthStencilAttachment = wantDepth ? &depthRef : nullptr;
                VkSubpassDependency dep{};
                dep.srcSubpass = VK_SUBPASS_EXTERNAL;
                dep.dstSubpass = 0;
                dep.srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT |
                                   (wantDepth ? VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT : 0u);
                dep.dstStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT |
                                   (wantDepth ? VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT : 0u);
                dep.dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT |
                                    (wantDepth ? VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT : 0u);
                VkRenderPassCreateInfo rpci{};
                rpci.sType = VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO;
                rpci.attachmentCount = static_cast<uint32_t>(atts.size());
                rpci.pAttachments = atts.data();
                rpci.subpassCount = 1;
                rpci.pSubpasses = &subpass;
                rpci.dependencyCount = 1;
                rpci.pDependencies = &dep;
                if (vk.vkCreateRenderPass(device, &rpci, nullptr, &scaledRenderPass) != VK_SUCCESS)
                {
                    destroyScaledResources(false);
                    return false;
                }
                scaledColorFmt = swapFormat;
                scaledDepthFmt = depthFormat;
                scaledHasDepth = wantDepth;
            }

            VkImageView views[2] = {scaledColorView, scaledDepthView};
            VkFramebufferCreateInfo fbci{};
            fbci.sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO;
            fbci.renderPass = scaledRenderPass;
            fbci.attachmentCount = wantDepth ? 2u : 1u;
            fbci.pAttachments = views;
            fbci.width = w;
            fbci.height = h;
            fbci.layers = 1;
            if (vk.vkCreateFramebuffer(device, &fbci, nullptr, &scaledFb) != VK_SUCCESS)
            {
                destroyScaledResources(false);
                return false;
            }
            scaledExtent = {w, h};
            scaledBuiltPct = pct;
            HLGS_VK_LOGI("scaled RT ready: %d%% -> %ux%u (swap=%ux%u)",
                         pct, w, h, swapExtent.width, swapExtent.height);
            return true;
        }

        bool ensurePostPipeline()
        {
#if defined(HLGS_VK_HAS_EMBEDDED_SPV)
            if (postReady && postPipeline != VK_NULL_HANDLE && postPipeRenderPass == renderPass)
                return true;
            if (postPipeline) { vk.vkDestroyPipeline(device, postPipeline, nullptr); postPipeline = VK_NULL_HANDLE; }
            if (renderPass == VK_NULL_HANDLE || device == VK_NULL_HANDLE)
                return false;

            if (postVertMod == VK_NULL_HANDLE || postFragMod == VK_NULL_HANDLE)
            {
                auto mkMod = [&](const uint32_t *code, size_t words, VkShaderModule &out) {
                    VkShaderModuleCreateInfo ci{};
                    ci.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
                    ci.codeSize = words * 4u;
                    ci.pCode = code;
                    return vk.vkCreateShaderModule(device, &ci, nullptr, &out) == VK_SUCCESS;
                };
                if (!mkMod(kPostVertSpv, kPostVertSpvWords, postVertMod) ||
                    !mkMod(kPostFragSpv, kPostFragSpvWords, postFragMod))
                {
                    HLGS_VK_LOGW("post shader module create failed; falling back to blit");
                    return false;
                }
            }
            if (postDescLayout == VK_NULL_HANDLE)
            {
                VkDescriptorSetLayoutBinding bindings[2]{};
                bindings[0].binding = 0;
                bindings[0].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
                bindings[0].descriptorCount = 1;
                bindings[0].stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT;
                bindings[1].binding = 1;
                bindings[1].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
                bindings[1].descriptorCount = 1;
                bindings[1].stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT;
                VkDescriptorSetLayoutCreateInfo dsl{};
                dsl.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
                dsl.bindingCount = 2;
                dsl.pBindings = bindings;
                if (vk.vkCreateDescriptorSetLayout(device, &dsl, nullptr, &postDescLayout) != VK_SUCCESS)
                    return false;
            }
            if (postPipeLayout == VK_NULL_HANDLE)
            {
                VkPushConstantRange pcr{};
                pcr.stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT;
                pcr.offset = 0;
                pcr.size = sizeof(PostPushConstants);
                VkPipelineLayoutCreateInfo plci{};
                plci.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
                plci.setLayoutCount = 1;
                plci.pSetLayouts = &postDescLayout;
                plci.pushConstantRangeCount = 1;
                plci.pPushConstantRanges = &pcr;
                if (vk.vkCreatePipelineLayout(device, &plci, nullptr, &postPipeLayout) != VK_SUCCESS)
                    return false;
            }
            if (postDescPool == VK_NULL_HANDLE)
            {
                VkDescriptorPoolSize ps{};
                ps.type = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
                ps.descriptorCount = 2;
                VkDescriptorPoolCreateInfo dpci{};
                dpci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
                dpci.maxSets = 1;
                dpci.poolSizeCount = 1;
                dpci.pPoolSizes = &ps;
                if (vk.vkCreateDescriptorPool(device, &dpci, nullptr, &postDescPool) != VK_SUCCESS)
                    return false;
            }
            if (postDescSet == VK_NULL_HANDLE)
            {
                VkDescriptorSetAllocateInfo dsai{};
                dsai.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
                dsai.descriptorPool = postDescPool;
                dsai.descriptorSetCount = 1;
                dsai.pSetLayouts = &postDescLayout;
                if (vk.vkAllocateDescriptorSets(device, &dsai, &postDescSet) != VK_SUCCESS)
                    return false;
            }

            VkPipelineShaderStageCreateInfo stages[2]{};
            stages[0].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
            stages[0].stage = VK_SHADER_STAGE_VERTEX_BIT;
            stages[0].module = postVertMod;
            stages[0].pName = "main";
            stages[1].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
            stages[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT;
            stages[1].module = postFragMod;
            stages[1].pName = "main";

            VkPipelineVertexInputStateCreateInfo vi{};
            vi.sType = VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO;
            VkPipelineInputAssemblyStateCreateInfo ia{};
            ia.sType = VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO;
            ia.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
            VkPipelineViewportStateCreateInfo vp{};
            vp.sType = VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO;
            vp.viewportCount = 1;
            vp.scissorCount = 1;
            VkPipelineRasterizationStateCreateInfo rs{};
            rs.sType = VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO;
            rs.polygonMode = VK_POLYGON_MODE_FILL;
            rs.cullMode = VK_CULL_MODE_NONE;
            rs.lineWidth = 1.0f;
            VkPipelineMultisampleStateCreateInfo ms{};
            ms.sType = VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO;
            ms.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;
            VkPipelineDepthStencilStateCreateInfo ds{};
            ds.sType = VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO;
            ds.depthTestEnable = VK_FALSE;
            ds.depthWriteEnable = VK_FALSE;
            VkPipelineColorBlendAttachmentState cba{};
            cba.colorWriteMask = VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT | VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT;
            VkPipelineColorBlendStateCreateInfo cb{};
            cb.sType = VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO;
            cb.attachmentCount = 1;
            cb.pAttachments = &cba;
            VkDynamicState dynStates[2] = {VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR};
            VkPipelineDynamicStateCreateInfo dyn{};
            dyn.sType = VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO;
            dyn.dynamicStateCount = 2;
            dyn.pDynamicStates = dynStates;

            VkGraphicsPipelineCreateInfo gpci{};
            gpci.sType = VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO;
            gpci.stageCount = 2;
            gpci.pStages = stages;
            gpci.pVertexInputState = &vi;
            gpci.pInputAssemblyState = &ia;
            gpci.pViewportState = &vp;
            gpci.pRasterizationState = &rs;
            gpci.pMultisampleState = &ms;
            gpci.pDepthStencilState = &ds;
            gpci.pColorBlendState = &cb;
            gpci.pDynamicState = &dyn;
            gpci.layout = postPipeLayout;
            gpci.renderPass = renderPass;
            gpci.subpass = 0;

            if (vk.vkCreateGraphicsPipelines(device, VK_NULL_HANDLE, 1, &gpci, nullptr, &postPipeline) != VK_SUCCESS)
            {
                HLGS_VK_LOGW("post pipeline create failed; falling back to blit");
                return false;
            }
            postPipeRenderPass = renderPass;
            postReady = true;
            HLGS_VK_LOGI("post-process pipeline ready (Sharp/FXAA/CAS + ZeroFG blend)");
            return true;
#else
            return false;
#endif
        }

        bool createRenderPass()
        {
            std::vector<VkAttachmentDescription> atts;
            VkAttachmentDescription colorAtt{};
            colorAtt.format = swapFormat;
            colorAtt.samples = VK_SAMPLE_COUNT_1_BIT;
            colorAtt.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
            colorAtt.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
            colorAtt.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
            colorAtt.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
            colorAtt.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
            colorAtt.finalLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
            atts.push_back(colorAtt);

            VkAttachmentReference colorRef{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
            VkAttachmentReference depthRef{1, VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL};

            const bool useDepth = (depthView != VK_NULL_HANDLE && depthFormat != VK_FORMAT_UNDEFINED);
            if (useDepth)
            {
                VkAttachmentDescription depthAtt{};
                depthAtt.format = depthFormat;
                depthAtt.samples = VK_SAMPLE_COUNT_1_BIT;
                depthAtt.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
                depthAtt.storeOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
                depthAtt.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
                depthAtt.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
                depthAtt.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
                depthAtt.finalLayout = VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL;
                atts.push_back(depthAtt);
            }

            VkSubpassDescription subpass{};
            subpass.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
            subpass.colorAttachmentCount = 1;
            subpass.pColorAttachments = &colorRef;
            subpass.pDepthStencilAttachment = useDepth ? &depthRef : nullptr;

            VkSubpassDependency dep{};
            dep.srcSubpass = VK_SUBPASS_EXTERNAL;
            dep.dstSubpass = 0;
            dep.srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT |
                               (useDepth ? VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT : 0u);
            dep.dstStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT |
                               (useDepth ? VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT : 0u);
            dep.dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT |
                                (useDepth ? VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT : 0u);

            VkRenderPassCreateInfo rpci{};
            rpci.sType = VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO;
            rpci.attachmentCount = static_cast<uint32_t>(atts.size());
            rpci.pAttachments = atts.data();
            rpci.subpassCount = 1;
            rpci.pSubpasses = &subpass;
            rpci.dependencyCount = 1;
            rpci.pDependencies = &dep;
            return vk.vkCreateRenderPass(device, &rpci, nullptr, &renderPass) == VK_SUCCESS;
        }

        bool createSwapchain(int32_t reqW, int32_t reqH)
        {
            if (device == VK_NULL_HANDLE || surface == VK_NULL_HANDLE)
                return false;

            vk.vkDeviceWaitIdle(device);
            destroySwapchain(true);

            VkBool32 presentSupport = VK_FALSE;
            vk.vkGetPhysicalDeviceSurfaceSupportKHR(phys, queueFamily, surface, &presentSupport);
            if (!presentSupport)
            {
                HLGS_VK_LOGE("queue family %u does not support surface present", queueFamily);
                return false;
            }

            VkSurfaceCapabilitiesKHR caps{};
            if (vk.vkGetPhysicalDeviceSurfaceCapabilitiesKHR(phys, surface, &caps) != VK_SUCCESS)
                return false;

            uint32_t fmtCount = 0;
            vk.vkGetPhysicalDeviceSurfaceFormatsKHR(phys, surface, &fmtCount, nullptr);
            if (fmtCount == 0) return false;
            std::vector<VkSurfaceFormatKHR> fmts(fmtCount);
            vk.vkGetPhysicalDeviceSurfaceFormatsKHR(phys, surface, &fmtCount, fmts.data());

            VkSurfaceFormatKHR chosenFmt = fmts[0];
            for (const auto &f : fmts)
            {
                if (f.format == VK_FORMAT_R8G8B8A8_UNORM && f.colorSpace == VK_COLOR_SPACE_SRGB_NONLINEAR_KHR)
                {
                    chosenFmt = f;
                    break;
                }
                if (f.format == VK_FORMAT_B8G8R8A8_UNORM && f.colorSpace == VK_COLOR_SPACE_SRGB_NONLINEAR_KHR)
                {
                    chosenFmt = f;
                }
            }
            swapFormat = chosenFmt.format;

            if (caps.currentExtent.width != UINT32_MAX && caps.currentExtent.height != UINT32_MAX)
            {
                swapExtent = caps.currentExtent;
            }
            else
            {
                const uint32_t w = reqW > 0 ? static_cast<uint32_t>(reqW) : 640u;
                const uint32_t h = reqH > 0 ? static_cast<uint32_t>(reqH) : 448u;
                swapExtent.width = std::clamp(w, caps.minImageExtent.width, caps.maxImageExtent.width);
                swapExtent.height = std::clamp(h, caps.minImageExtent.height, caps.maxImageExtent.height);
            }

            uint32_t imageCount = std::max(caps.minImageCount, 3u);
            if (imageCount > 3u)
                imageCount = std::max(caps.minImageCount, 3u);
            if (caps.maxImageCount > 0 && imageCount > caps.maxImageCount)
                imageCount = caps.maxImageCount;

            VkCompositeAlphaFlagBitsKHR compositeAlpha = VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR;
            if (!(caps.supportedCompositeAlpha & compositeAlpha))
            {
                if (caps.supportedCompositeAlpha & VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR)
                    compositeAlpha = VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR;
            }

            VkSurfaceTransformFlagBitsKHR preTransform =
                (caps.supportedTransforms & VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR)
                    ? VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR
                    : caps.currentTransform;

            VkPresentModeKHR presentMode = VK_PRESENT_MODE_FIFO_KHR;
            if (!vsyncEnabled.load(std::memory_order_relaxed) && vk.vkGetPhysicalDeviceSurfacePresentModesKHR)
            {
                uint32_t pmCount = 0;
                vk.vkGetPhysicalDeviceSurfacePresentModesKHR(phys, surface, &pmCount, nullptr);
                if (pmCount > 0)
                {
                    std::vector<VkPresentModeKHR> pms(pmCount);
                    vk.vkGetPhysicalDeviceSurfacePresentModesKHR(phys, surface, &pmCount, pms.data());
                    for (auto m : pms)
                    {
                        if (m == VK_PRESENT_MODE_IMMEDIATE_KHR)
                        {
                            presentMode = m;
                            break;
                        }
                        if (m == VK_PRESENT_MODE_MAILBOX_KHR && presentMode == VK_PRESENT_MODE_FIFO_KHR)
                            presentMode = m;
                    }
                }
            }

            VkSwapchainCreateInfoKHR sci{};
            sci.sType = VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR;
            sci.surface = surface;
            sci.minImageCount = imageCount;
            sci.imageFormat = chosenFmt.format;
            sci.imageColorSpace = chosenFmt.colorSpace;
            sci.imageExtent = swapExtent;
            sci.imageArrayLayers = 1;
            swapCanTransferDst = (caps.supportedUsageFlags & VK_IMAGE_USAGE_TRANSFER_DST_BIT) != 0;
            sci.imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT |
                             (swapCanTransferDst ? VK_IMAGE_USAGE_TRANSFER_DST_BIT : 0u);
            sci.imageSharingMode = VK_SHARING_MODE_EXCLUSIVE;
            sci.preTransform = preTransform;
            sci.compositeAlpha = compositeAlpha;
            sci.presentMode = presentMode;
            sci.clipped = VK_TRUE;

            const VkResult res = vk.vkCreateSwapchainKHR(device, &sci, nullptr, &swapchain);
            if (res != VK_SUCCESS)
            {
                HLGS_VK_LOGE("vkCreateSwapchainKHR(%ux%u) failed: %d", swapExtent.width, swapExtent.height, static_cast<int>(res));
                return false;
            }

            uint32_t scCount = 0;
            vk.vkGetSwapchainImagesKHR(device, swapchain, &scCount, nullptr);
            swapImages.resize(scCount);
            vk.vkGetSwapchainImagesKHR(device, swapchain, &scCount, swapImages.data());

            swapViews.resize(scCount, VK_NULL_HANDLE);
            for (uint32_t i = 0; i < scCount; ++i)
            {
                VkImageViewCreateInfo ivci{};
                ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
                ivci.image = swapImages[i];
                ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
                ivci.format = swapFormat;
                ivci.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
                ivci.subresourceRange.levelCount = 1;
                ivci.subresourceRange.layerCount = 1;
                if (vk.vkCreateImageView(device, &ivci, nullptr, &swapViews[i]) != VK_SUCCESS)
                {
                    destroySwapchain();
                    return false;
                }
            }

            if (!createDepthResources())
            {
                HLGS_VK_LOGW("depth buffer creation failed; continuing without depth attachment");
                destroyDepthResources();
            }

            const bool wantDepth = (depthView != VK_NULL_HANDLE && depthFormat != VK_FORMAT_UNDEFINED);
            const bool rpCompatible = (renderPass != VK_NULL_HANDLE &&
                                       renderPassColorFmt == swapFormat &&
                                       renderPassDepthFmt == depthFormat &&
                                       renderPassHasDepth == wantDepth);
            if (!rpCompatible)
            {
                destroyPipelines();
                if (renderPass) { vk.vkDestroyRenderPass(device, renderPass, nullptr); renderPass = VK_NULL_HANDLE; }
                if (!createRenderPass())
                {
                    destroySwapchain(false);
                    return false;
                }
                renderPassColorFmt = swapFormat;
                renderPassDepthFmt = depthFormat;
                renderPassHasDepth = wantDepth;
            }

            framebuffers.resize(scCount, VK_NULL_HANDLE);
            for (uint32_t i = 0; i < scCount; ++i)
            {
                VkImageView views[2] = {swapViews[i], depthView};
                VkFramebufferCreateInfo fbci{};
                fbci.sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO;
                fbci.renderPass = renderPass;
                fbci.attachmentCount = (depthView != VK_NULL_HANDLE) ? 2u : 1u;
                fbci.pAttachments = views;
                fbci.width = swapExtent.width;
                fbci.height = swapExtent.height;
                fbci.layers = 1;
                if (vk.vkCreateFramebuffer(device, &fbci, nullptr, &framebuffers[i]) != VK_SUCCESS)
                {
                    destroySwapchain();
                    return false;
                }
            }

            swapchainDirty = false;
            suboptimalLogged = false;
            HLGS_VK_LOGI("swapchain ready: %ux%u, %u images, fmt=%d, pm=%d, xform=%u (cur=%u)",
                         swapExtent.width, swapExtent.height, scCount, static_cast<int>(swapFormat),
                         static_cast<int>(presentMode), static_cast<unsigned>(preTransform),
                         static_cast<unsigned>(caps.currentTransform));
            return true;
        }

        void destroySwapchain(bool keepPipelines = false)
        {
            if (device == VK_NULL_HANDLE) return;
            if (!keepPipelines)
                destroyPipelines();
            for (VkFramebuffer fb : framebuffers)
                if (fb) vk.vkDestroyFramebuffer(device, fb, nullptr);
            framebuffers.clear();
            if (!keepPipelines)
                destroyOffscreenResources();
            if (!keepPipelines && renderPass)
            {
                vk.vkDestroyRenderPass(device, renderPass, nullptr);
                renderPass = VK_NULL_HANDLE;
                renderPassColorFmt = VK_FORMAT_UNDEFINED;
                renderPassDepthFmt = VK_FORMAT_UNDEFINED;
                renderPassHasDepth = false;
            }
            destroyScaledResources(keepPipelines);
            destroyDepthResources();
            for (VkImageView iv : swapViews)
                if (iv) vk.vkDestroyImageView(device, iv, nullptr);
            swapViews.clear();
            swapImages.clear();
            if (swapchain) { vk.vkDestroySwapchainKHR(device, swapchain, nullptr); swapchain = VK_NULL_HANDLE; }
        }

        bool ensureSwapchain()
        {
            if (swapchain != VK_NULL_HANDLE && !swapchainDirty)
                return true;
            if (surface == VK_NULL_HANDLE)
                return false;
            return createSwapchain(pendingWidth, pendingHeight);
        }

        void clearPendingFrame()
        {
            pendingVerts.clear();
            pendingDraws.clear();
            pendingTexBytes.clear();
            pendingUploads.clear();
            maxDrawnX = 0;
            maxDrawnY = 0;
            pendingUploadByKey.clear();
        }

        void flushAndPresent()
        {
            if (pendingDraws.empty() && presentedFrames > 0)
            {
                clearPendingFrame();
                return;
            }
            if (!ensureSwapchain())
            {
                clearPendingFrame();
                return;
            }

            const uint32_t slot = frameSlot;
            const auto t0 = std::chrono::steady_clock::now();
            vk.vkWaitForFences(device, 1, &inFlight[slot], VK_TRUE, UINT64_MAX);
            const auto t1 = std::chrono::steady_clock::now();

            const VkResult acq = vk.vkAcquireNextImageKHR(
                device, swapchain, UINT64_MAX, imgAvailable[slot], VK_NULL_HANDLE, &imageIndex);
            statFenceMs += std::chrono::duration<double, std::milli>(t1 - t0).count();
            statAcquireMs += std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t1).count();
            if (acq == VK_ERROR_OUT_OF_DATE_KHR)
            {
                swapchainDirty = true;
                clearPendingFrame();
                return;
            }
            if (acq != VK_SUCCESS && acq != VK_SUBOPTIMAL_KHR)
            {
                HLGS_VK_LOGW("vkAcquireNextImageKHR failed: %d", static_cast<int>(acq));
                clearPendingFrame();
                return;
            }

            if (!pendingVerts.empty())
            {
                const VkDeviceSize vbBytes = static_cast<VkDeviceSize>(pendingVerts.size()) * sizeof(GpuVertex);
                if (ensureHostBuffer(vbs[slot], vbBytes, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT))
                    std::memcpy(vbs[slot].mapped, pendingVerts.data(), static_cast<size_t>(vbBytes));
            }

            size_t totalTexUploadBytes = pendingTexBytes.size();
            bool canUploadTextures = false;
            if (totalTexUploadBytes > 0 && ensureHostBuffer(staging[slot], totalTexUploadBytes, VK_BUFFER_USAGE_TRANSFER_SRC_BIT))
            {
                std::memcpy(staging[slot].mapped, pendingTexBytes.data(), totalTexUploadBytes);
                canUploadTextures = true;
            }

            vk.vkResetFences(device, 1, &inFlight[slot]);
            VkCommandBuffer cmd = cmdBufs[slot];
            vk.vkResetCommandBuffer(cmd, 0);

            VkCommandBufferBeginInfo bi{};
            bi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
            bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
            if (vk.vkBeginCommandBuffer(cmd, &bi) != VK_SUCCESS)
            {
                clearPendingFrame();
                return;
            }

            uint32_t fbpKeys[8] = {};
            uint32_t fbpCounts[8] = {};
            uint32_t fbpUnique = 0;
            uint32_t mainFbp = 0;
            uint32_t mainFbpDraws = 0;
            for (const auto &d : pendingDraws)
            {
                uint32_t idx = fbpUnique;
                for (uint32_t i = 0; i < fbpUnique; ++i)
                {
                    if (fbpKeys[i] == d.fbp) { idx = i; break; }
                }
                if (idx == fbpUnique)
                {
                    if (fbpUnique < 8)
                    {
                        fbpKeys[fbpUnique] = d.fbp;
                        fbpCounts[fbpUnique] = 1;
                        ++fbpUnique;
                    }
                }
                else
                {
                    ++fbpCounts[idx];
                }
            }
            uint32_t fbp0Draws = 0;
            for (uint32_t i = 0; i < fbpUnique; ++i)
            {
                recordDrawFbp(fbpKeys[i]);
                if (fbpKeys[i] == 0) fbp0Draws = fbpCounts[i];
                if (fbpCounts[i] > mainFbpDraws || (fbpCounts[i] == mainFbpDraws && fbpKeys[i] == 0))
                {
                    mainFbpDraws = fbpCounts[i];
                    mainFbp = fbpKeys[i];
                }
            }
            auto isAuxFbp = [](uint32_t fbp) -> bool {
                return fbp == 384u || fbp == 448u || fbp == 480u || fbp == 488u;
            };
            if (fbp0Draws >= 4 || (fbp0Draws >= 1 && isAuxFbp(mainFbp)))
            {
                mainFbp = 0;
                mainFbpDraws = fbp0Draws;
            }
            const bool filterOffscreen = (fbpUnique > 1) && (mainFbpDraws >= 4 || isAuxFbp(mainFbp));
            auto isTargetFbp = [&](uint32_t fbp) -> bool {
                return fbp == mainFbp;
            };

            uint64_t prevMarkTexKey = 0;
            for (const auto &d : pendingDraws)
            {
                if (d.texKey == 0 || d.texKey == prevMarkTexKey) continue;
                if (filterOffscreen && !isTargetFbp(d.fbp) && !isAuxFbp(d.fbp)) continue;
                prevMarkTexKey = d.texKey;
                auto it = gpuTextures.find(d.texKey);
                if (it != gpuTextures.end())
                    it->second.lastUsedFrame = frameCounter;
            }

            if (canUploadTextures)
            {
                for (const auto &up : pendingUploads)
                {
                    if (up.w <= 0 || up.h <= 0 || up.dataSize == 0) continue;
                    auto it = gpuTextures.find(up.keyHash);
                    if (it == gpuTextures.end() || it->second.w != up.w || it->second.h != up.h)
                    {
                        evictGpuTexturesIfNeeded();
                        GpuTex nt{};
                        if (!createGpuImage2D(up.w, up.h, nt))
                            continue;
                        nt.generation = up.generation;
                        nt.lastUsedFrame = frameCounter;
                        it = gpuTextures.insert_or_assign(up.keyHash, nt).first;
                    }
                    else
                    {
                        it->second.generation = up.generation;
                        it->second.lastUsedFrame = frameCounter;
                    }
                    recordImageUpload(cmd, it->second.image, up.w, up.h, static_cast<VkDeviceSize>(up.dataOffset));
                }
            }

            if (filterOffscreen && !pendingVerts.empty() && vbs[slot].buf != VK_NULL_HANDLE)
            {
                uint32_t auxFbps[kMaxOffscreenRTs] = {};
                uint32_t auxCount = 0;
                for (const auto &d : pendingDraws)
                {
                    if (d.vertexCount == 0 || !isAuxFbp(d.fbp)) continue;
                    bool seen = false;
                    for (uint32_t i = 0; i < auxCount; ++i)
                        if (auxFbps[i] == d.fbp) { seen = true; break; }
                    if (!seen && auxCount < kMaxOffscreenRTs)
                        auxFbps[auxCount++] = d.fbp;
                }
                const bool skipGlowFx = (fxOffMask.load(std::memory_order_relaxed) & 8u) != 0u;
                if (!skipGlowFx && auxCount > 0 && ensureOffscreenResources())
                {
                    VkDeviceSize offVbZero = 0;
                    vk.vkCmdBindVertexBuffers(cmd, 0, 1, &vbs[slot].buf, &offVbZero);
                    const int rtFilter = activeFilter.load(std::memory_order_relaxed);
                    for (uint32_t ai = 0; ai < auxCount; ++ai)
                    {
                        const uint32_t afbp = auxFbps[ai];
                        OffscreenRT *rt = getOrCreateOffscreenRT(afbp);
                        if (!rt || rt->fb == VK_NULL_HANDLE) continue;

                        VkClearValue rtClears[2]{};
                        rtClears[0].color = {{0.0f, 0.0f, 0.0f, 0.0f}};
                        rtClears[1].depthStencil = {0.0f, 0};
                        VkRenderPassBeginInfo rrpbi{};
                        rrpbi.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
                        rrpbi.renderPass = offscreenRenderPass;
                        rrpbi.framebuffer = rt->fb;
                        rrpbi.renderArea.offset = {0, 0};
                        rrpbi.renderArea.extent = {static_cast<uint32_t>(rt->w), static_cast<uint32_t>(rt->h)};
                        rrpbi.clearValueCount = (offscreenDepthView != VK_NULL_HANDLE) ? 2u : 1u;
                        rrpbi.pClearValues = rtClears;
                        vk.vkCmdBeginRenderPass(cmd, &rrpbi, VK_SUBPASS_CONTENTS_INLINE);

                        VkViewport rvp{0.0f, 0.0f, static_cast<float>(rt->w), static_cast<float>(rt->h), 0.0f, 1.0f};
                        vk.vkCmdSetViewport(cmd, 0, 1, &rvp);

                        VkPipeline rtLastPipe = VK_NULL_HANDLE;
                        PipelineKey rtLastPk{};
                        bool rtHasPk = false;
                        VkDescriptorSet rtLastDs = VK_NULL_HANDLE;
                        VkRect2D rtLastSc{{-1, -1}, {0, 0}};
                        float rtLastFix = -1.0f;

                        for (const auto &d : pendingDraws)
                        {
                            if (d.vertexCount == 0 || d.fbp != afbp) continue;
                            const int32_t x0 = std::clamp(d.scissorX0, 0, rt->w);
                            const int32_t y0 = std::clamp(d.scissorY0, 0, rt->h);
                            const int32_t x1 = std::clamp(d.scissorX1 + 1, x0, rt->w);
                            const int32_t y1 = std::clamp(d.scissorY1 + 1, y0, rt->h);
                            if (x1 <= x0 || y1 <= y0) continue;

                            const bool useLinear = (rtFilter == 1) ? false : d.texBilinear;
                            VkDescriptorSet ds = useLinear ? whiteTex.descLinear : whiteTex.descNearest;
                            if (d.textured)
                            {
                                if (d.texKey != 0)
                                {
                                    auto git = gpuTextures.find(d.texKey);
                                    if (git == gpuTextures.end()) continue;
                                    git->second.lastUsedFrame = frameCounter;
                                    ds = (useLinear && git->second.descLinear) ? git->second.descLinear : git->second.descNearest;
                                }
                                else if (d.tbp != UINT32_MAX && (d.tbp % 32u) == 0u)
                                {
                                    auto oit = offscreenRTs.find(d.tbp / 32u);
                                    if (oit == offscreenRTs.end() || !oit->second.valid || oit->first == afbp) continue;
                                    ds = (useLinear && oit->second.descLinear) ? oit->second.descLinear : oit->second.descNearest;
                                }
                                else
                                {
                                    continue;
                                }
                            }

                            VkPipeline pipe = rtLastPipe;
                            if (!rtHasPk || !(d.key == rtLastPk))
                            {
                                pipe = getOrCreatePipeline(d.key);
                                rtLastPk = d.key;
                                rtHasPk = true;
                            }
                            if (pipe == VK_NULL_HANDLE) continue;
                            if (pipe != rtLastPipe)
                            {
                                vk.vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipe);
                                rtLastPipe = pipe;
                            }
                            if (ds != VK_NULL_HANDLE && ds != rtLastDs)
                            {
                                vk.vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeLayout, 0, 1, &ds, 0, nullptr);
                                rtLastDs = ds;
                            }
                            VkRect2D rsc{{x0, y0}, {static_cast<uint32_t>(x1 - x0), static_cast<uint32_t>(y1 - y0)}};
                            if (rsc.offset.x != rtLastSc.offset.x || rsc.offset.y != rtLastSc.offset.y ||
                                rsc.extent.width != rtLastSc.extent.width || rsc.extent.height != rtLastSc.extent.height)
                            {
                                vk.vkCmdSetScissor(cmd, 0, 1, &rsc);
                                rtLastSc = rsc;
                            }
                            const float fixAlpha = std::clamp(d.blendFix / 128.0f, 0.0f, 1.0f);
                            if (fixAlpha != rtLastFix)
                            {
                                const float bc[4] = {fixAlpha, fixAlpha, fixAlpha, fixAlpha};
                                vk.vkCmdSetBlendConstants(cmd, bc);
                                rtLastFix = fixAlpha;
                            }
                            VkPushConstants rpc = d.pc;
                            rpc.invTargetSize[0] = 1.0f / static_cast<float>(rt->w);
                            rpc.invTargetSize[1] = 1.0f / static_cast<float>(rt->h);
                            vk.vkCmdPushConstants(cmd, pipeLayout, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT,
                                                  0, sizeof(VkPushConstants), &rpc);
                            vk.vkCmdDraw(cmd, d.vertexCount, 1, d.firstVertex, 0);
                            ++statOffscreenRtDraws;
                        }
                        vk.vkCmdEndRenderPass(cmd);
                        rt->valid = true;
                        rt->lastUsedFrame = frameCounter;
                    }
                }
            }

            const int curResPct = resPct.load(std::memory_order_relaxed);
            const int curFilter = activeFilter.load(std::memory_order_relaxed);
            const int curFg = zeroFgMult.load(std::memory_order_relaxed);
            const bool needPostPass = (curFilter >= 2 || curFg >= 2);
            const bool useScaled = (curResPct != 100 || needPostPass) && ensureScaledTarget(curResPct);
            const VkExtent2D targetExtent = useScaled ? scaledExtent : swapExtent;

            VkClearValue clears[2]{};
            clears[0].color = {{0.0f, 0.0f, 0.0f, 1.0f}};
            clears[1].depthStencil = {0.0f, 0};

            VkRenderPassBeginInfo rpbi{};
            rpbi.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
            rpbi.renderPass = useScaled ? scaledRenderPass : renderPass;
            rpbi.framebuffer = useScaled ? scaledFb : framebuffers[imageIndex];
            rpbi.renderArea.offset = {0, 0};
            rpbi.renderArea.extent = targetExtent;
            rpbi.clearValueCount = (depthView != VK_NULL_HANDLE) ? 2u : 1u;
            rpbi.pClearValues = clears;
            vk.vkCmdBeginRenderPass(cmd, &rpbi, VK_SUBPASS_CONTENTS_INLINE);

            const float sw = static_cast<float>(targetExtent.width);
            const float sh = static_cast<float>(targetExtent.height);
            float vpX = 0.0f, vpY = 0.0f, vpW = sw, vpH = sh;
            float effAspect = aspectRatio;
            if (effAspect > 0.1f && sh > 1.0f)
            {
                const float screenAsp = sw / sh;
                if (effAspect < screenAsp)
                {
                    vpW = sh * effAspect;
                    vpX = (sw - vpW) * 0.5f;
                }
                else if (effAspect > screenAsp)
                {
                    vpH = sw / effAspect;
                    vpY = (sh - vpH) * 0.5f;
                }
            }
            const bool curWide = wideCam.load(std::memory_order_relaxed);
            if (!hasLoggedWideCam || curWide != lastLoggedWideCam || std::fabs(effAspect - lastLoggedAspect) > 0.005f)
            {
                hasLoggedWideCam = true;
                lastLoggedWideCam = curWide;
                lastLoggedAspect = effAspect;
                HLGS_VK_LOGI("viewport: wideCam=%d effAspect=%.3f vp=%.0fx%.0f @ %.0f,%.0f (swap=%ux%u)",
                             curWide ? 1 : 0, static_cast<double>(effAspect),
                             static_cast<double>(vpW), static_cast<double>(vpH),
                             static_cast<double>(vpX), static_cast<double>(vpY),
                             swapExtent.width, swapExtent.height);
            }
            VkViewport vp{vpX, vpY, vpW, vpH, 0.0f, 1.0f};
            vk.vkCmdSetViewport(cmd, 0, 1, &vp);

            const int32_t activeW = 512;
            const int32_t activeH = 448;
            const float invActiveW = 1.0f / static_cast<float>(activeW);
            const float invActiveH = 1.0f / static_cast<float>(activeH);
            const float sx = vpW * invActiveW;
            const float sy = vpH * invActiveH;

            if (!pendingDraws.empty() && vbs[slot].buf != VK_NULL_HANDLE && pipeLayout != VK_NULL_HANDLE)
            {
                VkDeviceSize zeroOffset = 0;
                vk.vkCmdBindVertexBuffers(cmd, 0, 1, &vbs[slot].buf, &zeroOffset);

                VkPipeline lastPipe = VK_NULL_HANDLE;
                PipelineKey lastPipeKey{};
                bool hasLastPipeKey = false;
                uint64_t lastTexKey = UINT64_MAX;
                GpuTex *lastGpuTex = nullptr;
                VkDescriptorSet lastDesc = VK_NULL_HANDLE;
                VkRect2D lastScissor{{-1, -1}, {0, 0}};
                float lastBlendFix = -1.0f;
                VkPushConstants lastPc{};
                bool hasLastPc = false;
                uint32_t runFirstVertex = 0;
                uint32_t runVertexCount = 0;
                auto flushRun = [&]() {
                    if (runVertexCount > 0)
                    {
                        vk.vkCmdDraw(cmd, runVertexCount, 1, runFirstVertex, 0);
                        runVertexCount = 0;
                    }
                };
                const int liveFilter = activeFilter.load(std::memory_order_relaxed);
                const int32_t vpMinX = std::max(0, static_cast<int32_t>(vpX));
                const int32_t vpMinY = std::max(0, static_cast<int32_t>(vpY));
                const int32_t vpMaxX = std::min(static_cast<int32_t>(targetExtent.width), static_cast<int32_t>(vpX + vpW));
                const int32_t vpMaxY = std::min(static_cast<int32_t>(targetExtent.height), static_cast<int32_t>(vpY + vpH));

                for (const auto &d : pendingDraws)
                {
                    if (d.vertexCount == 0) continue;
                    if (filterOffscreen && !isTargetFbp(d.fbp))
                    {
                        ++statSkippedOffscreen;
                        continue;
                    }

                    const int32_t x0 = std::clamp(static_cast<int32_t>(vpX + d.scissorX0 * sx), vpMinX, vpMaxX);
                    const int32_t y0 = std::clamp(static_cast<int32_t>(vpY + d.scissorY0 * sy), vpMinY, vpMaxY);
                    const int32_t x1 = std::clamp(static_cast<int32_t>(vpX + (d.scissorX1 + 1) * sx), x0, vpMaxX);
                    const int32_t y1 = std::clamp(static_cast<int32_t>(vpY + (d.scissorY1 + 1) * sy), y0, vpMaxY);
                    if (x1 <= x0 || y1 <= y0) continue;

                    const bool useLinear = (liveFilter == 1) ? false : d.texBilinear;
                    VkDescriptorSet ds = useLinear ? whiteTex.descLinear : whiteTex.descNearest;
                    if (d.textured)
                    {
                        if (d.texKey == 0)
                        {
                            bool boundRt = false;
                            if (d.tbp != UINT32_MAX && (d.tbp % 32u) == 0u)
                            {
                                auto oit = offscreenRTs.find(d.tbp / 32u);
                                if (oit != offscreenRTs.end() && oit->second.valid)
                                {
                                    if (rtSampLoggedCount < 12u)
                                    {
                                        ++rtSampLoggedCount;
                                        HLGS_VK_LOGI("rtSample[%u]: fbp=%u rtFbp=%u psm=%u v=%u blackMod=%d blend=%d sc=(%d,%d)-(%d,%d)",
                                                     rtSampLoggedCount - 1u, d.fbp, oit->first, static_cast<unsigned>(d.texPsm),
                                                     d.vertexCount, d.isBlackModulate ? 1 : 0, d.key.blendEnable ? 1 : 0,
                                                     d.scissorX0, d.scissorY0, d.scissorX1, d.scissorY1);
                                    }
                                    if (d.texPsm == 1u && d.isBlackModulate && oit->first != 0u)
                                    {
                                        continue;
                                    }
                                    ds = (useLinear && oit->second.descLinear) ? oit->second.descLinear : oit->second.descNearest;
                                    boundRt = (ds != VK_NULL_HANDLE);
                                    if (boundRt)
                                    {
                                        oit->second.lastUsedFrame = frameCounter;
                                        ++statOffscreenRtSampled;
                                    }
                                }
                            }
                            if (!boundRt)
                            {
                                ++statSkippedMissingTex;
                                continue;
                            }
                        }
                        else
                        {
                            if (d.texKey != lastTexKey)
                            {
                                lastTexKey = d.texKey;
                                auto it = gpuTextures.find(d.texKey);
                                lastGpuTex = (it != gpuTextures.end()) ? &it->second : nullptr;
                            }
                            if (!lastGpuTex)
                            {
                                ++statSkippedMissingTex;
                                continue;
                            }
                            lastGpuTex->lastUsedFrame = frameCounter;
                            const bool isFmvColumnStrip = (d.texPsm == 0u && lastGpuTex->w == 64 && lastGpuTex->h >= 256);
                            const bool wantRepeat = (d.texRepeatU || d.texRepeatV) && !isFmvColumnStrip;
                            if (wantRepeat)
                            {
                                if (useLinear && !lastGpuTex->descLinearRepeat && samplerLinearRepeat)
                                    lastGpuTex->descLinearRepeat = allocTextureDescriptor(lastGpuTex->view, samplerLinearRepeat);
                                if (!useLinear && !lastGpuTex->descNearestRepeat && samplerNearestRepeat)
                                    lastGpuTex->descNearestRepeat = allocTextureDescriptor(lastGpuTex->view, samplerNearestRepeat);
                                if (useLinear && lastGpuTex->descLinearRepeat)
                                    ds = lastGpuTex->descLinearRepeat;
                                else if (!useLinear && lastGpuTex->descNearestRepeat)
                                    ds = lastGpuTex->descNearestRepeat;
                                else
                                    ds = (useLinear && lastGpuTex->descLinear) ? lastGpuTex->descLinear : lastGpuTex->descNearest;
                            }
                            else
                            {
                                ds = (useLinear && lastGpuTex->descLinear) ? lastGpuTex->descLinear : lastGpuTex->descNearest;
                            }
                        }
                    }

                    VkRect2D sc{{x0, y0}, {static_cast<uint32_t>(x1 - x0), static_cast<uint32_t>(y1 - y0)}};
                    const float fixAlpha = std::clamp(d.blendFix / 128.0f, 0.0f, 1.0f);
                    VkPushConstants pcBase = d.pc;
                    pcBase.invTargetSize[0] = invActiveW;
                    pcBase.invTargetSize[1] = invActiveH;

                    auto emitPass = [&](const PipelineKey &pk, const VkPushConstants &pcDraw) {
                        VkPipeline pipe = lastPipe;
                        if (!hasLastPipeKey || !(pk == lastPipeKey))
                        {
                            pipe = getOrCreatePipeline(pk);
                            lastPipeKey = pk;
                            hasLastPipeKey = true;
                        }
                        if (pipe == VK_NULL_HANDLE) return;
                        const bool pipeChanged = (pipe != lastPipe);
                        const bool descChanged = (ds != VK_NULL_HANDLE && ds != lastDesc);
                        const bool scissorChanged = (sc.offset.x != lastScissor.offset.x || sc.offset.y != lastScissor.offset.y ||
                                                     sc.extent.width != lastScissor.extent.width || sc.extent.height != lastScissor.extent.height);
                        const bool blendChanged = (fixAlpha != lastBlendFix);
                        const bool pcChanged = (!hasLastPc || std::memcmp(&pcDraw, &lastPc, sizeof(VkPushConstants)) != 0);

                        const bool canMerge = !pipeChanged && !descChanged && !scissorChanged && !blendChanged && !pcChanged &&
                                              runVertexCount > 0 && d.firstVertex == (runFirstVertex + runVertexCount);
                        if (canMerge)
                        {
                            runVertexCount += d.vertexCount;
                            return;
                        }

                        flushRun();
                        if (pipeChanged)
                        {
                            vk.vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipe);
                            lastPipe = pipe;
                        }
                        if (descChanged)
                        {
                            vk.vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeLayout, 0, 1, &ds, 0, nullptr);
                            lastDesc = ds;
                        }
                        if (scissorChanged)
                        {
                            vk.vkCmdSetScissor(cmd, 0, 1, &sc);
                            lastScissor = sc;
                        }
                        if (blendChanged)
                        {
                            const float bc[4] = {fixAlpha, fixAlpha, fixAlpha, fixAlpha};
                            vk.vkCmdSetBlendConstants(cmd, bc);
                            lastBlendFix = fixAlpha;
                        }
                        if (pcChanged)
                        {
                            vk.vkCmdPushConstants(cmd, pipeLayout, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT,
                                                  0, sizeof(VkPushConstants), &pcDraw);
                            lastPc = pcDraw;
                            hasLastPc = true;
                        }
                        runFirstVertex = d.firstVertex;
                        runVertexCount = d.vertexCount;
                    };

                    if (d.key.alphaTestEnable && d.key.alphaFail != hl::gfx::AlphaFail::Keep && pendingDraws.size() <= 300)
                    {
                        ++statAfailTwoPass;
                        const bool hasRgb = d.key.maskR || d.key.maskG || d.key.maskB;
                        const bool hasRgba = hasRgb || d.key.maskA;
                        VkPushConstants pcNoAt = pcBase;
                        pcNoAt.flags &= ~(1u << 4);
                        if (d.key.alphaFail == hl::gfx::AlphaFail::FbOnly)
                        {
                            if (d.key.depthWrite && d.key.depthOp != hl::gfx::CompareOp::Always)
                            {
                                if (hasRgba)
                                {
                                    emitPass(d.key, pcBase);
                                    PipelineKey k2 = d.key;
                                    k2.alphaTestEnable = false;
                                    k2.depthWrite = false;
                                    emitPass(k2, pcNoAt);
                                }
                                else
                                {
                                    PipelineKey k2 = d.key;
                                    k2.maskR = k2.maskG = k2.maskB = k2.maskA = false;
                                    emitPass(k2, pcBase);
                                }
                            }
                            else
                            {
                                if (hasRgba)
                                {
                                    PipelineKey k1 = d.key;
                                    k1.alphaTestEnable = false;
                                    k1.depthWrite = false;
                                    emitPass(k1, pcNoAt);
                                }
                                if (d.key.depthWrite)
                                {
                                    PipelineKey k2 = d.key;
                                    k2.maskR = k2.maskG = k2.maskB = k2.maskA = false;
                                    emitPass(k2, pcBase);
                                }
                            }
                        }
                        else if (d.key.alphaFail == hl::gfx::AlphaFail::ZbOnly)
                        {
                            if (hasRgba)
                            {
                                PipelineKey k1 = d.key;
                                k1.depthWrite = false;
                                emitPass(k1, pcBase);
                            }
                            if (d.key.depthWrite)
                            {
                                PipelineKey k2 = d.key;
                                k2.alphaTestEnable = false;
                                k2.maskR = k2.maskG = k2.maskB = k2.maskA = false;
                                emitPass(k2, pcNoAt);
                            }
                        }
                        else
                        {
                            if (hasRgb)
                            {
                                PipelineKey k1 = d.key;
                                k1.alphaTestEnable = false;
                                k1.maskA = false;
                                k1.depthWrite = false;
                                emitPass(k1, pcNoAt);
                            }
                            if (d.key.maskA || d.key.depthWrite)
                            {
                                PipelineKey k2 = d.key;
                                k2.maskR = k2.maskG = k2.maskB = false;
                                emitPass(k2, pcBase);
                            }
                        }
                    }
                    else
                    {
                        emitPass(d.key, pcBase);
                    }
                }
                flushRun();
            }

            vk.vkCmdEndRenderPass(cmd);
            if (useScaled && needPostPass && scaledColorView != VK_NULL_HANDLE &&
                samplerLinear != VK_NULL_HANDLE && ensurePostPipeline())
            {
                // Transition scaledColorImage -> SHADER_READ_ONLY_OPTIMAL
                VkImageMemoryBarrier toRead{};
                toRead.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
                toRead.srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
                toRead.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
                toRead.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
                toRead.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
                toRead.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                toRead.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                toRead.image = scaledColorImage;
                toRead.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
                vk.vkCmdPipelineBarrier(cmd,
                                        VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
                                        VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                                        0, 0, nullptr, 0, nullptr, 1, &toRead);

                VkDescriptorImageInfo curInfo{};
                curInfo.sampler = samplerLinear;
                curInfo.imageView = scaledColorView;
                curInfo.imageLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
                VkDescriptorImageInfo prevInfo{};
                prevInfo.sampler = samplerLinear;
                prevInfo.imageView = (curFg >= 2 && prevColorValid && prevColorView != VK_NULL_HANDLE) ? prevColorView : scaledColorView;
                prevInfo.imageLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
                VkWriteDescriptorSet writes[2]{};
                writes[0].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
                writes[0].dstSet = postDescSet;
                writes[0].dstBinding = 0;
                writes[0].descriptorCount = 1;
                writes[0].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
                writes[0].pImageInfo = &curInfo;
                writes[1].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
                writes[1].dstSet = postDescSet;
                writes[1].dstBinding = 1;
                writes[1].descriptorCount = 1;
                writes[1].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
                writes[1].pImageInfo = &prevInfo;
                vk.vkUpdateDescriptorSets(device, 2, writes, 0, nullptr);

                VkRenderPassBeginInfo postRp{};
                postRp.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
                postRp.renderPass = renderPass;
                postRp.framebuffer = framebuffers[imageIndex];
                postRp.renderArea.offset = {0, 0};
                postRp.renderArea.extent = swapExtent;
                postRp.clearValueCount = renderPassHasDepth ? 2u : 1u;
                postRp.pClearValues = clears;
                vk.vkCmdBeginRenderPass(cmd, &postRp, VK_SUBPASS_CONTENTS_INLINE);

                VkViewport pvp{0.0f, 0.0f, static_cast<float>(swapExtent.width), static_cast<float>(swapExtent.height), 0.0f, 1.0f};
                VkRect2D psc{{0, 0}, swapExtent};
                vk.vkCmdSetViewport(cmd, 0, 1, &pvp);
                vk.vkCmdSetScissor(cmd, 0, 1, &psc);
                vk.vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, postPipeline);
                vk.vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, postPipeLayout, 0, 1, &postDescSet, 0, nullptr);

                PostPushConstants ppc{};
                ppc.invTexSize[0] = 1.0f / static_cast<float>(scaledExtent.width ? scaledExtent.width : 1u);
                ppc.invTexSize[1] = 1.0f / static_cast<float>(scaledExtent.height ? scaledExtent.height : 1u);
                ppc.filterMode = static_cast<uint32_t>(curFilter);
                ppc.blendPrev = (curFg >= 2 && prevColorValid) ? (curFg == 2 ? 0.35f : (curFg == 3 ? 0.45f : 0.55f)) : 0.0f;
                ppc.sharpness = 0.6f;
                vk.vkCmdPushConstants(cmd, postPipeLayout, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(ppc), &ppc);
                vk.vkCmdDraw(cmd, 3, 1, 0, 0);
                vk.vkCmdEndRenderPass(cmd);

                // Update prevColorImage for next frame if ZeroFG is enabled
                if (curFg >= 2 && prevColorImage != VK_NULL_HANDLE && vk.vkCmdCopyImage != nullptr)
                {
                    VkImageMemoryBarrier cpBars[2]{};
                    cpBars[0].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
                    cpBars[0].srcAccessMask = VK_ACCESS_SHADER_READ_BIT;
                    cpBars[0].dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
                    cpBars[0].oldLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
                    cpBars[0].newLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
                    cpBars[0].srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                    cpBars[0].dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                    cpBars[0].image = scaledColorImage;
                    cpBars[0].subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};

                    cpBars[1].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
                    cpBars[1].srcAccessMask = prevColorValid ? VK_ACCESS_SHADER_READ_BIT : 0u;
                    cpBars[1].dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
                    cpBars[1].oldLayout = prevColorValid ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : VK_IMAGE_LAYOUT_UNDEFINED;
                    cpBars[1].newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
                    cpBars[1].srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                    cpBars[1].dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                    cpBars[1].image = prevColorImage;
                    cpBars[1].subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};

                    vk.vkCmdPipelineBarrier(cmd,
                                            VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                                            VK_PIPELINE_STAGE_TRANSFER_BIT,
                                            0, 0, nullptr, 0, nullptr, 2, cpBars);

                    VkImageCopy ic{};
                    ic.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
                    ic.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
                    ic.extent = {scaledExtent.width, scaledExtent.height, 1};
                    vk.vkCmdCopyImage(cmd,
                                      scaledColorImage, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                                      prevColorImage, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                                      1, &ic);

                    VkImageMemoryBarrier toPrevRead{};
                    toPrevRead.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
                    toPrevRead.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
                    toPrevRead.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
                    toPrevRead.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
                    toPrevRead.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
                    toPrevRead.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                    toPrevRead.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                    toPrevRead.image = prevColorImage;
                    toPrevRead.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
                    vk.vkCmdPipelineBarrier(cmd,
                                            VK_PIPELINE_STAGE_TRANSFER_BIT,
                                            VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                                            0, 0, nullptr, 0, nullptr, 1, &toPrevRead);
                    prevColorValid = true;
                }
            }
            else if (useScaled)
            {
                VkImageMemoryBarrier bars[2]{};
                bars[0].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
                bars[0].srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
                bars[0].dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
                bars[0].oldLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
                bars[0].newLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
                bars[0].srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                bars[0].dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                bars[0].image = scaledColorImage;
                bars[0].subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};

                bars[1].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
                bars[1].srcAccessMask = 0;
                bars[1].dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
                bars[1].oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
                bars[1].newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
                bars[1].srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                bars[1].dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                bars[1].image = swapImages[imageIndex];
                bars[1].subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};

                vk.vkCmdPipelineBarrier(cmd,
                                        VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
                                        VK_PIPELINE_STAGE_TRANSFER_BIT,
                                        0, 0, nullptr, 0, nullptr, 2, bars);

                VkImageBlit blit{};
                blit.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
                blit.srcOffsets[0] = {0, 0, 0};
                blit.srcOffsets[1] = {static_cast<int32_t>(scaledExtent.width), static_cast<int32_t>(scaledExtent.height), 1};
                blit.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
                blit.dstOffsets[0] = {0, 0, 0};
                blit.dstOffsets[1] = {static_cast<int32_t>(swapExtent.width), static_cast<int32_t>(swapExtent.height), 1};
                const VkFilter blitFilter = (activeFilter.load(std::memory_order_relaxed) == 1)
                                                ? VK_FILTER_NEAREST
                                                : VK_FILTER_LINEAR;
                vk.vkCmdBlitImage(cmd,
                                  scaledColorImage, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                                  swapImages[imageIndex], VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                                  1, &blit, blitFilter);

                VkImageMemoryBarrier toPresent{};
                toPresent.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
                toPresent.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
                toPresent.dstAccessMask = 0;
                toPresent.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
                toPresent.newLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
                toPresent.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                toPresent.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                toPresent.image = swapImages[imageIndex];
                toPresent.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
                vk.vkCmdPipelineBarrier(cmd,
                                        VK_PIPELINE_STAGE_TRANSFER_BIT,
                                        VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,
                                        0, 0, nullptr, 0, nullptr, 1, &toPresent);
            }
            if (vk.vkEndCommandBuffer(cmd) != VK_SUCCESS)
            {
                clearPendingFrame();
                return;
            }

            VkPipelineStageFlags waitStage = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
            VkSubmitInfo si{};
            si.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
            si.waitSemaphoreCount = 1;
            si.pWaitSemaphores = &imgAvailable[slot];
            si.pWaitDstStageMask = &waitStage;
            si.commandBufferCount = 1;
            si.pCommandBuffers = &cmd;
            si.signalSemaphoreCount = 1;
            si.pSignalSemaphores = &renderFinished[slot];

            const VkResult sub = vk.vkQueueSubmit(queue, 1, &si, inFlight[slot]);
            if (sub != VK_SUCCESS)
            {
                HLGS_VK_LOGW("vkQueueSubmit failed: %d", static_cast<int>(sub));
                clearPendingFrame();
                return;
            }

            VkPresentInfoKHR pi{};
            pi.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
            pi.waitSemaphoreCount = 1;
            pi.pWaitSemaphores = &renderFinished[slot];
            pi.swapchainCount = 1;
            pi.pSwapchains = &swapchain;
            pi.pImageIndices = &imageIndex;

            const VkResult pres = vk.vkQueuePresentKHR(queue, &pi);
            if (pres == VK_ERROR_OUT_OF_DATE_KHR)
            {
                swapchainDirty = true;
            }
            else if (pres != VK_SUCCESS && pres != VK_SUBOPTIMAL_KHR)
            {
                HLGS_VK_LOGW("vkQueuePresentKHR failed: %d", static_cast<int>(pres));
            }
            else
            {
                if (pres == VK_SUBOPTIMAL_KHR && !suboptimalLogged)
                {
                    suboptimalLogged = true;
                    HLGS_VK_LOGI("vkQueuePresentKHR returned VK_SUBOPTIMAL_KHR (expected with IDENTITY preTransform on rotated displays); keeping swapchain");
                }
                ++presentedFrames;
                const auto fpsNow = std::chrono::steady_clock::now();
                if (fpsWindowStart.time_since_epoch().count() == 0)
                    fpsWindowStart = fpsNow;
                ++fpsWindowFrames;
                const auto elapsedMs = std::chrono::duration_cast<std::chrono::milliseconds>(fpsNow - fpsWindowStart).count();
                if (elapsedMs >= 1000)
                {
                    measuredFps.store(static_cast<int>(fpsWindowFrames * 1000LL / elapsedMs), std::memory_order_relaxed);
                    fpsWindowFrames = 0;
                    fpsWindowStart = fpsNow;
                }
                if (presentedFrames == 1)
                {
                    HLGS_VK_LOGI("first Vulkan frame presented (%ux%u, draws=%zu, verts=%zu)",
                                 swapExtent.width, swapExtent.height, pendingDraws.size(), pendingVerts.size());
                }
            }

            const int fpsLimit = targetFps.load(std::memory_order_relaxed);
            if (fpsLimit > 0)
            {
                const auto budget = std::chrono::nanoseconds(1000000000LL / fpsLimit);
                const auto nowP = std::chrono::steady_clock::now();
                if (lastPresentTime.time_since_epoch().count() > 0)
                {
                    const auto nextAt = lastPresentTime + budget;
                    if (nowP < nextAt)
                    {
                        std::this_thread::sleep_until(nextAt);
                        lastPresentTime = nextAt;
                    }
                    else
                    {
                        lastPresentTime = nowP;
                    }
                }
                else
                {
                    lastPresentTime = nowP;
                }
            }
            else
            {
                lastPresentTime = std::chrono::steady_clock::now();
            }

            statDraws += pendingDraws.size();
            statUploads += pendingUploads.size();
            statUploadBytes += pendingTexBytes.size();
            const bool sbCurWide = wideCam.load(std::memory_order_relaxed);
            if (sbCurWide && !sbPrevWide)
                sbWideOnFrame = frameCounter;
            sbPrevWide = sbCurWide;
            static const bool s_diagSb = std::getenv("HL_VK_DIAG") != nullptr;
            if (s_diagSb && sbWideOnFrame > 0u && frameCounter >= sbWideOnFrame + 15u && frameCounter <= sbWideOnFrame + 240u &&
                sbFightDiagFrames < 2u && (sbFightDiagFrames == 0u || frameCounter >= sbFightDiagLastFrame + 25u) &&
                pendingDraws.size() >= 25u)
            {
                uint32_t f0Total = 0, f0Tex = 0, f0White = 0, f0Afail = 0, f0Blend = 0, f0Zw = 0;
                bool hasWhiteMain = false;
                for (const auto &sd : pendingDraws)
                {
                    if (sd.fbp != 0u || sd.vertexCount == 0u || sd.firstVertex >= pendingVerts.size()) continue;
                    ++f0Total;
                    if (sd.key.tme) ++f0Tex;
                    if (sd.key.alphaTestEnable && sd.key.alphaFail != hl::gfx::AlphaFail::Keep) ++f0Afail;
                    if (sd.key.blendEnable) ++f0Blend;
                    if (sd.key.depthWrite) ++f0Zw;
                    const GpuVertex &v0 = pendingVerts[sd.firstVertex];
                    if (!sd.key.tme && v0.r >= 240.0f && v0.g >= 240.0f && v0.b >= 240.0f)
                    {
                        ++f0White;
                        hasWhiteMain = true;
                    }
                }
                if (hasWhiteMain && f0Total >= 20u)
                {
                    sbFightDiagLastFrame = frameCounter;
                    ++sbFightDiagFrames;
                    std::fprintf(stderr, "[hlgs::vk] sbFight[v18] f%llu (wide=%d +%llu): total=%zu fbp0=%u tex=%u white=%u afail=%u blend=%u zw=%u\n",
                                 static_cast<unsigned long long>(frameCounter), sbCurWide ? 1 : 0,
                                 static_cast<unsigned long long>(frameCounter - sbWideOnFrame),
                                 pendingDraws.size(), f0Total, f0Tex, f0White, f0Afail, f0Blend, f0Zw);
                    auto logDraw = [&](const char *tag, size_t si, const PendingDraw &sd) {
                        float minX = 0, maxX = 0, minY = 0, maxY = 0, minZ = 0, maxZ = 0, r0 = 0, g0 = 0, b0 = 0, a0 = 0;
                        if (sd.firstVertex < pendingVerts.size() && sd.vertexCount > 0)
                        {
                            const GpuVertex &v0 = pendingVerts[sd.firstVertex];
                            minX = maxX = v0.x; minY = maxY = v0.y; minZ = maxZ = v0.z;
                            r0 = v0.r; g0 = v0.g; b0 = v0.b; a0 = v0.a;
                            const size_t endV = std::min<size_t>(pendingVerts.size(), sd.firstVertex + sd.vertexCount);
                            for (size_t vi = sd.firstVertex; vi < endV; ++vi)
                            {
                                const auto &vv = pendingVerts[vi];
                                if (vv.x < minX) minX = vv.x; if (vv.x > maxX) maxX = vv.x;
                                if (vv.y < minY) minY = vv.y; if (vv.y > maxY) maxY = vv.y;
                                if (vv.z < minZ) minZ = vv.z; if (vv.z > maxZ) maxZ = vv.z;
                            }
                        }
                        std::fprintf(stderr, "[hlgs::vk] sbFight[v18] %s[%zu]: fbp=%u kind=%u v=%u tme=%d tbp=%u psm=%u fst=%d tfx=%u fge=%d at=%d(op=%u,ref=%.0f) afail=%u b=%d(%u->%u) zop=%u zw=%d m=%d%d%d%d rgba=(%.0f,%.0f,%.0f,%.0f) x=[%.1f..%.1f] y=[%.1f..%.1f] z=[%.0f..%.0f]\n",
                                     tag, si, sd.fbp, static_cast<unsigned>(sd.key.kind),
                                     sd.vertexCount, sd.key.tme ? 1 : 0, sd.tbp, static_cast<unsigned>(sd.texPsm),
                                     sd.key.fst ? 1 : 0, static_cast<unsigned>(sd.key.tfx), sd.key.fge ? 1 : 0,
                                     sd.key.alphaTestEnable ? 1 : 0, sd.pc.alphaOp, static_cast<double>(sd.pc.alphaRef),
                                     static_cast<unsigned>(sd.key.alphaFail),
                                     sd.key.blendEnable ? 1 : 0, static_cast<unsigned>(sd.key.blendSrc), static_cast<unsigned>(sd.key.blendDst),
                                     static_cast<unsigned>(sd.key.depthOp), sd.key.depthWrite ? 1 : 0,
                                     sd.key.maskR ? 1 : 0, sd.key.maskG ? 1 : 0, sd.key.maskB ? 1 : 0, sd.key.maskA ? 1 : 0,
                                     r0, g0, b0, a0, minX, maxX, minY, maxY, minZ, maxZ);
                    };
                    uint32_t loggedWhite = 0, loggedWideTex = 0, loggedTail = 0;
                    for (size_t si = 0; si < pendingDraws.size(); ++si)
                    {
                        const auto &sd = pendingDraws[si];
                        if (sd.fbp != 0u || sd.vertexCount == 0u || sd.firstVertex >= pendingVerts.size()) continue;
                        const GpuVertex &v0 = pendingVerts[sd.firstVertex];
                        if (!sd.key.tme && v0.r >= 240.0f && v0.g >= 240.0f && v0.b >= 240.0f && loggedWhite < 16u)
                        {
                            logDraw("W", si, sd);
                            ++loggedWhite;
                        }
                        else if (sd.key.tme && loggedWideTex < 16u)
                        {
                            float minX = v0.x, maxX = v0.x;
                            const size_t endV = std::min<size_t>(pendingVerts.size(), sd.firstVertex + sd.vertexCount);
                            for (size_t vi = sd.firstVertex; vi < endV; ++vi)
                            {
                                if (pendingVerts[vi].x < minX) minX = pendingVerts[vi].x;
                                if (pendingVerts[vi].x > maxX) maxX = pendingVerts[vi].x;
                            }
                            if (maxX - minX >= 300.0f)
                            {
                                logDraw("DOOR", si, sd);
                                ++loggedWideTex;
                            }
                        }
                    }
                    for (size_t si = pendingDraws.size(); si > 0u && loggedTail < 10u; --si)
                    {
                        const auto &sd = pendingDraws[si - 1u];
                        if (sd.fbp != 0u || sd.vertexCount == 0u || sd.firstVertex >= pendingVerts.size()) continue;
                        logDraw("TAIL", si - 1u, sd);
                        ++loggedTail;
                    }
                }
            }
            if (++statFrames == 300)
            {
                char dispBuf[48] = {};
                for (uint32_t i = 0, n = 0; i < seenDisplayFbpCount && n < 40; ++i)
                    n += std::snprintf(dispBuf + n, sizeof(dispBuf) - n, "%s%u", i ? "," : "", seenDisplayFbps[i]);
                char drawBuf[96] = {};
                for (uint32_t i = 0, n = 0; i < fbpUnique && n < 80; ++i)
                    n += std::snprintf(drawBuf + n, sizeof(drawBuf) - n, "%s%u:%u", i ? "," : "", fbpKeys[i], fbpCounts[i]);
                std::fprintf(stderr, "[hlgs::vk] 300 frames, per frame: fence %.1f ms, acquire %.1f ms, draws %.0f (skipOff %.0f, rtDraw %.0f, rtSamp %.0f, skipTex %.0f [rt=%llu bad=%llu nup=%llu inc=%llu clut=%llu], afail2p=%.0f, l2l=%llu, white=%llu, main=%u, disp=[%s], draw=[%s]), "
                                     "tex uploads %.1f (%.0f KB); new pipelines %llu\n",
                             statFenceMs / 300.0, statAcquireMs / 300.0, statDraws / 300.0, statSkippedOffscreen / 300.0,
                             statOffscreenRtDraws / 300.0, statOffscreenRtSampled / 300.0, statSkippedMissingTex / 300.0,
                             static_cast<unsigned long long>(statTexMissRt),
                             static_cast<unsigned long long>(statTexMissBadFmt),
                             static_cast<unsigned long long>(statTexMissNotUp),
                             static_cast<unsigned long long>(statTexMissIncomp),
                             static_cast<unsigned long long>(statTexMissNoClut),
                             statAfailTwoPass / 300.0,
                             static_cast<unsigned long long>(statLocalToLocal),
                             static_cast<unsigned long long>(statWhiteDraws),
                             mainFbp, dispBuf, drawBuf, statUploads / 300.0,
                             statUploadBytes / 300.0 / 1024.0, static_cast<unsigned long long>(statNewPipes));
                statFenceMs = statAcquireMs = 0.0;
                statDraws = statSkippedOffscreen = statOffscreenRtDraws = statOffscreenRtSampled = statSkippedMissingTex = statUploads = statUploadBytes = statNewPipes = statFrames = 0;
                statAfailTwoPass = statLocalToLocal = statWhiteDraws = 0;
                if (pendingDraws.size() <= 150)
                {
                    uint32_t nTex = 0, nAt = 0, nAfail = 0, nBlend = 0, nZtest = 0, nZwrite = 0;
                    for (const auto &md : pendingDraws)
                    {
                        if (md.textured) ++nTex;
                        if (md.key.alphaTestEnable) ++nAt;
                        if (md.key.alphaTestEnable && md.key.alphaFail != hl::gfx::AlphaFail::Keep) ++nAfail;
                        if (md.key.blendEnable) ++nBlend;
                        if (md.key.depthOp != hl::gfx::CompareOp::Always) ++nZtest;
                        if (md.key.depthWrite) ++nZwrite;
                    }
                    std::fprintf(stderr, "[hlgs::vk] menuDiag: total=%zu tex=%u at=%u afail=%u blend=%u ztest=%u zwrite=%u drop=%llu nomask=%llu emptyv=%llu\n",
                                 pendingDraws.size(), nTex, nAt, nAfail, nBlend, nZtest, nZwrite,
                                 static_cast<unsigned long long>(statEarlyDrop),
                                 static_cast<unsigned long long>(statEarlyNoMask),
                                 static_cast<unsigned long long>(statEarlyEmptyVerts));
                    if (pendingDraws.size() >= 30 && pendingDraws.size() <= 140)
                    {
                        uint32_t logged = 0;
                        for (size_t mi = 0; mi < pendingDraws.size() && logged < 12; ++mi)
                        {
                            const auto &md = pendingDraws[mi];
                            if (md.key.tme && md.key.depthOp != hl::gfx::CompareOp::Always && md.key.depthWrite)
                            {
                                HLGS_VK_LOGI("menu3D[%zu]: fbp=%u tex=%llu at=%d afail=%u blend=%d zop=%u zw=%d sc=(%d,%d)-(%d,%d) v=%u",
                                             mi, md.fbp, static_cast<unsigned long long>(md.texKey),
                                             md.key.alphaTestEnable ? 1 : 0, static_cast<unsigned>(md.key.alphaFail),
                                             md.key.blendEnable ? 1 : 0, static_cast<unsigned>(md.key.depthOp),
                                             md.key.depthWrite ? 1 : 0, md.scissorX0, md.scissorY0, md.scissorX1, md.scissorY1,
                                             md.vertexCount);
                                if (logged == 0 && md.firstVertex < pendingVerts.size())
                                {
                                    const GpuVertex &mv = pendingVerts[md.firstVertex];
                                    HLGS_VK_LOGI("menu3D_detail: bOp=%u bSrc=%u bDst=%u fix=%.1f aOp=%u aRef=%.1f mask=%d%d%d%d v0=(%.1f,%.1f,z=%.0f) rgba=(%.0f,%.0f,%.0f,%.0f) stq=(%.6f,%.6f,%.6f)",
                                                 static_cast<unsigned>(md.key.blendOp),
                                                 static_cast<unsigned>(md.key.blendSrc),
                                                 static_cast<unsigned>(md.key.blendDst),
                                                 static_cast<double>(md.blendFix),
                                                 md.pc.alphaOp, static_cast<double>(md.pc.alphaRef),
                                                 md.key.maskR ? 1 : 0, md.key.maskG ? 1 : 0, md.key.maskB ? 1 : 0, md.key.maskA ? 1 : 0,
                                                 static_cast<double>(mv.x), static_cast<double>(mv.y), static_cast<double>(mv.z),
                                                 static_cast<double>(mv.r), static_cast<double>(mv.g), static_cast<double>(mv.b), static_cast<double>(mv.a),
                                                 static_cast<double>(mv.s), static_cast<double>(mv.t), static_cast<double>(mv.q));
                                }
                                ++logged;
                            }
                        }
                    }
                    statEarlyDrop = statEarlyNoMask = statEarlyEmptyVerts = 0;
                }
                statTexMissRt = statTexMissBadFmt = statTexMissNotUp = statTexMissIncomp = statTexMissNoClut = 0;
                seenDrawFbpCount = 0;
            }
            if (pipelineCacheDirty && (frameCounter - lastCacheSave >= 120 || statNewPipes >= 8))
                savePipelineCache();

            clearPendingFrame();
            frameSlot = (frameSlot + 1u) % kMaxFramesInFlight;
            ++frameCounter;
        }

        bool createShadersAndLayout(const std::string &shaderDir)
        {
            std::vector<uint32_t> vspv;
            std::vector<uint32_t> fspv;
#if defined(HLGS_VK_HAS_EMBEDDED_SPV)
            vspv.assign(kGsTfxVertSpv, kGsTfxVertSpv + kGsTfxVertSpvWords);
            fspv.assign(kGsTfxFragSpv, kGsTfxFragSpv + kGsTfxFragSpvWords);
            HLGS_VK_LOGI("using embedded SPIR-V shaders (vert=%zu, frag=%zu words)", vspv.size(), fspv.size());
#endif
            if ((vspv.empty() || fspv.empty()) && !shaderDir.empty())
            {
                vspv = loadSpirv(shaderDir + "/gs_tfx.vert.spv");
                fspv = loadSpirv(shaderDir + "/gs_tfx.frag.spv");
            }
            if (vspv.empty() || fspv.empty())
            {
                HLGS_VK_LOGW("SPIR-V shaders missing (embedded & %s)", shaderDir.c_str());
                return false;
            }
            auto mkMod = [&](const std::vector<uint32_t> &code, VkShaderModule &out) {
                VkShaderModuleCreateInfo ci{};
                ci.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
                ci.codeSize = code.size() * 4u;
                ci.pCode = code.data();
                return vk.vkCreateShaderModule(device, &ci, nullptr, &out) == VK_SUCCESS;
            };
            if (!mkMod(vspv, vertMod) || !mkMod(fspv, fragMod))
                return false;

            VkDescriptorSetLayoutBinding b{};
            b.binding = 0;
            b.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
            b.descriptorCount = 1;
            b.stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT;
            VkDescriptorSetLayoutCreateInfo dsl{};
            dsl.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
            dsl.bindingCount = 1;
            dsl.pBindings = &b;
            if (vk.vkCreateDescriptorSetLayout(device, &dsl, nullptr, &descLayout) != VK_SUCCESS)
                return false;

            VkPushConstantRange pcr{};
            pcr.stageFlags = VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT;
            pcr.offset = 0;
            pcr.size = sizeof(VkPushConstants);

            VkPipelineLayoutCreateInfo pl{};
            pl.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
            pl.setLayoutCount = 1;
            pl.pSetLayouts = &descLayout;
            pl.pushConstantRangeCount = 1;
            pl.pPushConstantRanges = &pcr;
            return vk.vkCreatePipelineLayout(device, &pl, nullptr, &pipeLayout) == VK_SUCCESS;
        }

        VkPipeline getOrCreatePipeline(const PipelineKey &key)
        {
            auto it = pipelines.find(key);
            if (it != pipelines.end())
                return it->second;
            if (renderPass == VK_NULL_HANDLE || vertMod == VK_NULL_HANDLE || fragMod == VK_NULL_HANDLE || pipeLayout == VK_NULL_HANDLE)
                return VK_NULL_HANDLE;

            VkPipelineShaderStageCreateInfo stages[2]{};
            stages[0].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
            stages[0].stage = VK_SHADER_STAGE_VERTEX_BIT;
            stages[0].module = vertMod;
            stages[0].pName = "main";
            stages[1].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
            stages[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT;
            stages[1].module = fragMod;
            stages[1].pName = "main";

            VkVertexInputBindingDescription bind{};
            bind.binding = 0;
            bind.stride = sizeof(GpuVertex);
            bind.inputRate = VK_VERTEX_INPUT_RATE_VERTEX;

            VkVertexInputAttributeDescription attrs[5]{};
            attrs[0] = {0, 0, VK_FORMAT_R32G32_SFLOAT, offsetof(GpuVertex, x)};
            attrs[1] = {1, 0, VK_FORMAT_R32_SFLOAT, offsetof(GpuVertex, z)};
            attrs[2] = {2, 0, VK_FORMAT_R32G32B32A32_SFLOAT, offsetof(GpuVertex, r)};
            attrs[3] = {3, 0, VK_FORMAT_R32G32B32_SFLOAT, offsetof(GpuVertex, s)};
            attrs[4] = {4, 0, VK_FORMAT_R32_SFLOAT, offsetof(GpuVertex, fog)};

            VkPipelineVertexInputStateCreateInfo vi{};
            vi.sType = VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO;
            vi.vertexBindingDescriptionCount = 1;
            vi.pVertexBindingDescriptions = &bind;
            vi.vertexAttributeDescriptionCount = 5;
            vi.pVertexAttributeDescriptions = attrs;

            VkPipelineInputAssemblyStateCreateInfo ia{};
            ia.sType = VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO;
            ia.topology = toVkTopology(key.kind);

            VkPipelineViewportStateCreateInfo vp{};
            vp.sType = VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO;
            vp.viewportCount = 1;
            vp.scissorCount = 1;

            VkPipelineRasterizationStateCreateInfo rs{};
            rs.sType = VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO;
            rs.polygonMode = VK_POLYGON_MODE_FILL;
            rs.cullMode = VK_CULL_MODE_NONE;
            rs.frontFace = VK_FRONT_FACE_CLOCKWISE;
            rs.lineWidth = 1.0f;

            VkPipelineMultisampleStateCreateInfo ms{};
            ms.sType = VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO;
            ms.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;

            VkPipelineDepthStencilStateCreateInfo ds{};
            ds.sType = VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO;
            ds.depthWriteEnable = (depthView != VK_NULL_HANDLE && key.depthWrite) ? VK_TRUE : VK_FALSE;
            ds.depthTestEnable = (depthView != VK_NULL_HANDLE && (key.depthOp != hl::gfx::CompareOp::Always || key.depthWrite)) ? VK_TRUE : VK_FALSE;
            ds.depthCompareOp = toVkCompareOp(key.depthOp);

            VkPipelineColorBlendAttachmentState cba{};
            cba.blendEnable = key.blendEnable ? VK_TRUE : VK_FALSE;
            cba.colorBlendOp = toVkBlendOp(key.blendOp);
            cba.srcColorBlendFactor = toVkBlendFactor(key.blendSrc);
            cba.dstColorBlendFactor = toVkBlendFactor(key.blendDst);
            cba.alphaBlendOp = VK_BLEND_OP_ADD;
            cba.srcAlphaBlendFactor = VK_BLEND_FACTOR_ONE;
            cba.dstAlphaBlendFactor = VK_BLEND_FACTOR_ZERO;
            cba.colorWriteMask = (key.maskR ? VK_COLOR_COMPONENT_R_BIT : 0) |
                                 (key.maskG ? VK_COLOR_COMPONENT_G_BIT : 0) |
                                 (key.maskB ? VK_COLOR_COMPONENT_B_BIT : 0) |
                                 (key.maskA ? VK_COLOR_COMPONENT_A_BIT : 0);

            VkPipelineColorBlendStateCreateInfo cb{};
            cb.sType = VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO;
            cb.attachmentCount = 1;
            cb.pAttachments = &cba;

            VkDynamicState dyns[] = {VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR, VK_DYNAMIC_STATE_BLEND_CONSTANTS};
            VkPipelineDynamicStateCreateInfo dsi{};
            dsi.sType = VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO;
            dsi.dynamicStateCount = 3;
            dsi.pDynamicStates = dyns;

            VkGraphicsPipelineCreateInfo gpi{};
            gpi.sType = VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO;
            gpi.stageCount = 2;
            gpi.pStages = stages;
            gpi.pVertexInputState = &vi;
            gpi.pInputAssemblyState = &ia;
            gpi.pViewportState = &vp;
            gpi.pRasterizationState = &rs;
            gpi.pMultisampleState = &ms;
            gpi.pDepthStencilState = &ds;
            gpi.pColorBlendState = &cb;
            gpi.pDynamicState = &dsi;
            gpi.layout = pipeLayout;
            gpi.renderPass = renderPass;

            VkPipeline pipe = VK_NULL_HANDLE;
            if (vk.vkCreateGraphicsPipelines(device, pipelineCache, 1, &gpi, nullptr, &pipe) != VK_SUCCESS)
                return VK_NULL_HANDLE;
            pipelines.emplace(key, pipe);
            pipelineCacheDirty = true;
            ++statNewPipes;
            return pipe;
        }

        void createPipelineCache(const std::string &path)
        {
            if (!vk.vkCreatePipelineCache)
                return;
            pipelineCachePath = path;
            std::vector<char> data;
            if (!path.empty())
                if (FILE *f = std::fopen(path.c_str(), "rb"))
                {
                    char chunk[4096];
                    for (size_t n; (n = std::fread(chunk, 1, sizeof(chunk), f)) > 0;)
                        data.insert(data.end(), chunk, chunk + n);
                    std::fclose(f);
                }
            VkPipelineCacheCreateInfo ci{};
            ci.sType = VK_STRUCTURE_TYPE_PIPELINE_CACHE_CREATE_INFO;
            ci.initialDataSize = data.size();
            ci.pInitialData = data.empty() ? nullptr : data.data();
            if (vk.vkCreatePipelineCache(device, &ci, nullptr, &pipelineCache) != VK_SUCCESS)
                pipelineCache = VK_NULL_HANDLE;
        }

        void savePipelineCache()
        {
            pipelineCacheDirty = false;
            lastCacheSave = frameCounter;
            if (!pipelineCache || pipelineCachePath.empty() || !vk.vkGetPipelineCacheData)
                return;
            size_t size = 0;
            if (vk.vkGetPipelineCacheData(device, pipelineCache, &size, nullptr) != VK_SUCCESS || size == 0)
                return;
            std::vector<char> data(size);
            if (vk.vkGetPipelineCacheData(device, pipelineCache, &size, data.data()) != VK_SUCCESS)
                return;
            const std::string tmp = pipelineCachePath + ".tmp";
            if (FILE *f = std::fopen(tmp.c_str(), "wb"))
            {
                const bool ok = std::fwrite(data.data(), 1, size, f) == size;
                if (std::fclose(f) == 0 && ok)
                    std::rename(tmp.c_str(), pipelineCachePath.c_str());
            }
        }

        void destroyPipelines()
        {
            for (auto &kv : pipelines)
                vk.vkDestroyPipeline(device, kv.second, nullptr);
            pipelines.clear();
        }
    };

    VkBackend::VkBackend(const VkBackendConfig &cfg) : m_cfg(cfg), m_tex(cfg.texCacheBytes), m_impl(new Impl()) {}
    VkBackend::~VkBackend() { shutdown(); delete m_impl; }

    bool VkBackend::init()
    {
        if (m_ready) return true;
        std::lock_guard<std::mutex> lk(m_impl->stateMtx);
        m_impl->pendingWidth = m_cfg.width;
        m_impl->pendingHeight = m_cfg.height;

        if (!m_impl->createInstance(m_cfg.enableValidation, m_cfg.customDriverPath, m_cfg.customDriverDir, m_cfg.customDriverLib, m_cfg.customHookDir) ||
            !m_impl->pickDevice() ||
            !m_impl->createSyncAndCommands() ||
            !m_impl->createSamplersAndPool())
        {
            HLGS_VK_LOGE("failed to initialize Vulkan device/sync/samplers");
            return false;
        }
        m_impl->createShadersAndLayout(m_cfg.shaderDir);
        m_impl->createPipelineCache(m_cfg.shaderDir.empty() ? std::string() : m_cfg.shaderDir + ".pipecache");

        m_impl->pendingVerts.reserve(8192);
        m_impl->pendingDraws.reserve(2048);
        m_impl->pendingUploads.reserve(256);
        m_impl->pendingTexBytes.reserve(1024u * 1024u);
        m_impl->createWhiteFallbackTexture();

        if (m_cfg.nativeWindow)
        {
            if (m_impl->createSurfaceForWindow(m_cfg.nativeWindow))
                m_impl->createSwapchain(m_cfg.width, m_cfg.height);
        }

        m_ready = true;
        HLGS_VK_LOGI("Stage 2 VkBackend initialized (ready=%d, swapchain=%s, shaders=%s)",
                     m_ready ? 1 : 0,
                     m_impl->swapchain ? "active" : "deferred",
                     (m_impl->vertMod && m_impl->fragMod) ? "loaded" : "missing");
        return true;
    }

    void VkBackend::shutdown()
    {
        if (!m_impl)
            return;
        std::lock_guard<std::mutex> lk(m_impl->stateMtx);
        if (m_impl->device != VK_NULL_HANDLE)
        {
            if (m_impl->vk.vkDeviceWaitIdle)
                m_impl->vk.vkDeviceWaitIdle(m_impl->device);
            m_impl->clearPendingFrame();
            m_impl->destroySurface();
            m_impl->destroySamplersAndPool();
            m_impl->destroySyncAndCommands();
            m_impl->savePipelineCache();
            if (m_impl->pipelineCache && m_impl->vk.vkDestroyPipelineCache) { m_impl->vk.vkDestroyPipelineCache(m_impl->device, m_impl->pipelineCache, nullptr); m_impl->pipelineCache = VK_NULL_HANDLE; }
            if (m_impl->pipeLayout && m_impl->vk.vkDestroyPipelineLayout) { m_impl->vk.vkDestroyPipelineLayout(m_impl->device, m_impl->pipeLayout, nullptr); m_impl->pipeLayout = VK_NULL_HANDLE; }
            if (m_impl->descLayout && m_impl->vk.vkDestroyDescriptorSetLayout) { m_impl->vk.vkDestroyDescriptorSetLayout(m_impl->device, m_impl->descLayout, nullptr); m_impl->descLayout = VK_NULL_HANDLE; }
            if (m_impl->vertMod && m_impl->vk.vkDestroyShaderModule) { m_impl->vk.vkDestroyShaderModule(m_impl->device, m_impl->vertMod, nullptr); m_impl->vertMod = VK_NULL_HANDLE; }
            if (m_impl->fragMod && m_impl->vk.vkDestroyShaderModule) { m_impl->vk.vkDestroyShaderModule(m_impl->device, m_impl->fragMod, nullptr); m_impl->fragMod = VK_NULL_HANDLE; }
            if (m_impl->vk.vkDestroyDevice)
                m_impl->vk.vkDestroyDevice(m_impl->device, nullptr);
            m_impl->device = VK_NULL_HANDLE;
        }
        if (m_impl->instance != VK_NULL_HANDLE)
        {
            if (m_impl->vk.vkDestroyInstance)
                m_impl->vk.vkDestroyInstance(m_impl->instance, nullptr);
            m_impl->instance = VK_NULL_HANDLE;
        }
        m_impl->vk.unload();
        m_ready = false;
    }

    void VkBackend::surfaceChanged(void *nativeWindow, int32_t width, int32_t height)
    {
        std::lock_guard<std::mutex> lk(m_impl->stateMtx);
        m_cfg.nativeWindow = nativeWindow;
        m_cfg.width = width;
        m_cfg.height = height;
        m_impl->pendingWidth = width;
        m_impl->pendingHeight = height;

        if (!m_ready || m_impl->device == VK_NULL_HANDLE)
            return;
        if (!nativeWindow)
        {
            m_impl->vk.vkDeviceWaitIdle(m_impl->device);
            m_impl->destroySurface();
            return;
        }
        if (m_impl->attachedWindow != nativeWindow)
        {
            m_impl->vk.vkDeviceWaitIdle(m_impl->device);
            if (m_impl->createSurfaceForWindow(nativeWindow))
                m_impl->createSwapchain(width, height);
        }
        else
        {
            m_impl->swapchainDirty = true;
        }
    }

    void VkBackend::surfaceDestroyed()
    {
        std::lock_guard<std::mutex> lk(m_impl->stateMtx);
        m_cfg.nativeWindow = nullptr;
        if (m_impl->device != VK_NULL_HANDLE)
            m_impl->vk.vkDeviceWaitIdle(m_impl->device);
        m_impl->destroySurface();
    }

    void VkBackend::setAspect(float aspect)
    {
        std::lock_guard<std::mutex> lk(m_impl->stateMtx);
        m_impl->aspectRatio = (aspect > 0.1f) ? aspect : 0.0f;
    }

    void VkBackend::setWideCamera(bool wide)
    {
        if (!m_impl) return;
        const bool prev = m_impl->wideCam.exchange(wide, std::memory_order_relaxed);
        if (prev != wide)
            HLGS_VK_LOGI("wideCam updated: %d (%s)", wide ? 1 : 0, wide ? "3D widescreen" : "2D 4:3");
    }

    void VkBackend::setHudScale(float hudScale)
    {
        if (!m_impl) return;
        const float clamped = (hudScale > 0.25f && hudScale <= 1.0f) ? hudScale : 1.0f;
        const float prev = m_impl->hudScale.exchange(clamped, std::memory_order_relaxed);
        if (std::fabs(prev - clamped) > 0.005f)
            HLGS_VK_LOGI("hudScale updated: %.3f", static_cast<double>(clamped));
    }

    void VkBackend::setFilter(int filter)
    {
        const int clamped = std::clamp(filter, 0, 3);
        if (m_impl->activeFilter.exchange(clamped, std::memory_order_relaxed) != clamped)
            HLGS_VK_LOGI("filter updated: %d (0=Bilinear,1=Sharp,2=FXAA*,3=CAS*)", clamped);
    }

    void VkBackend::setResPct(int pct)
    {
        if (!m_impl) return;
        const int clamped = std::clamp(pct, 50, 200);
        const int prev = m_impl->resPct.exchange(clamped, std::memory_order_relaxed);
        if (prev != clamped)
            HLGS_VK_LOGI("resPct updated: %d%% (offscreen RT + linear blit)", clamped);
    }

    void VkBackend::setTargetFps(int fps)
    {
        if (!m_impl) return;
        const int clamped = (fps == 0 || fps == 30 || fps == 50 || fps == 60 || fps == 90 || fps == 120 || fps == 240) ? fps : 50;
        m_impl->targetFps.store(clamped, std::memory_order_relaxed);
        HLGS_VK_LOGI("targetFps updated: %d Hz (0=unlock)", clamped);
    }

    void VkBackend::setVsync(bool enabled)
    {
        if (!m_impl) return;
        const bool prev = m_impl->vsyncEnabled.exchange(enabled, std::memory_order_relaxed);
        if (prev != enabled)
        {
            m_impl->swapchainDirty = true;
            HLGS_VK_LOGI("vsync updated: %d (swapchain marked dirty)", enabled ? 1 : 0);
        }
    }

    void VkBackend::setZeroFg(int multiplier)
    {
        if (!m_impl) return;
        const int eff = (multiplier >= 2 && multiplier <= 4) ? multiplier : 0;
        const int prev = m_impl->zeroFgMult.exchange(eff, std::memory_order_relaxed);
        if (prev != eff)
            HLGS_VK_LOGI("zeroFg updated: %dx (post-process frame blend)", eff);
    }

    void VkBackend::setFxOff(uint32_t mask)
    {
        if (!m_impl) return;
        const uint32_t prev = m_impl->fxOffMask.exchange(mask, std::memory_order_relaxed);
        if (prev != mask)
            HLGS_VK_LOGI("fxOff updated: 0x%x (shadow=%d particles=%d glow=%d)",
                         mask, (mask & 1u) ? 0 : 1, (mask & 2u) ? 0 : 1, (mask & 8u) ? 0 : 1);
    }

    int VkBackend::measuredPresentFps() const
    {
        return m_impl ? m_impl->measuredFps.load(std::memory_order_relaxed) : 0;
    }

    void VkBackend::draw(const DrawCall &call)
    {
        if (!m_ready) return;
        const DrawParams p = decodeDrawParams(call);
        if (p.drop) { ++m_impl->statEarlyDrop; return; }
        if (!p.key.maskR && !p.key.maskG && !p.key.maskB && !p.key.maskA && !p.key.depthWrite)
        {
            ++m_impl->statEarlyNoMask;
            return;
        }

        const uint32_t earlyFxOff = m_impl->fxOffMask.load(std::memory_order_relaxed);
        if ((earlyFxOff & 8u) != 0u && m_impl->wideCam.load(std::memory_order_relaxed) &&
            (p.frame.fbp == 384u || p.frame.fbp == 448u || p.frame.fbp == 480u || p.frame.fbp == 488u))
        {
            ++m_impl->statSkippedOffscreen;
            return;
        }
        m_tex.markRenderTarget(p.frame.fbp);
        expandVertices(call, p, m_verts);
        if (m_verts.empty()) { ++m_impl->statEarlyEmptyVerts; return; }

        const uint32_t fxOff = m_impl->fxOffMask.load(std::memory_order_relaxed);
        if (fxOff != 0u && p.frame.fbp == 0u && m_impl->wideCam.load(std::memory_order_relaxed) &&
            p.key.blendEnable && !p.key.depthWrite)
        {
            const auto &v0 = m_verts[0];
            if ((fxOff & 1u) != 0u && !p.key.tme &&
                v0.r <= 40.0f && v0.g <= 40.0f && v0.b <= 40.0f && v0.a < 220.0f)
            {
                ++m_impl->statEarlyDrop;
                return;
            }
            if ((fxOff & 2u) != 0u && p.key.tme && m_verts.size() <= 6u)
            {
                float pMinX = v0.x, pMaxX = v0.x, pMinY = v0.y, pMaxY = v0.y;
                for (const auto &vv : m_verts)
                {
                    if (vv.x < pMinX) pMinX = vv.x;
                    if (vv.x > pMaxX) pMaxX = vv.x;
                    if (vv.y < pMinY) pMinY = vv.y;
                    if (vv.y > pMaxY) pMaxY = vv.y;
                }
                const float pw = pMaxX - pMinX;
                const float ph = pMaxY - pMinY;
                const bool inHudBand = (pMaxY <= 110.0f) || (pMinY >= 340.0f);
                const bool isFullQuad = (pw >= 400.0f && ph >= 320.0f);
                if (!inHudBand && !isFullQuad && pw <= 192.0f && ph <= 192.0f)
                {
                    ++m_impl->statEarlyDrop;
                    return;
                }
            }
        }

        bool isWhiteClear = false;
        const float zScale = (p.zbuf.psm == 1u) ? 256.0f : ((p.zbuf.psm == 2u || p.zbuf.psm == 10u) ? 65536.0f : 1.0f);
        if (zScale != 1.0f)
        {
            for (auto &v : m_verts)
                v.z = std::min(v.z * zScale, 4294967295.0f);
        }

        const int32_t targetW = 512;
        const int32_t targetH = 448;

        PendingDraw d{};
        d.key = p.key;
        d.pc = makePushConstants(p, targetW, targetH);
        d.blendFix = p.blendFix;
        d.scissorX0 = p.scissor.x0;
        d.scissorY0 = p.scissor.y0;
        d.scissorX1 = p.scissor.x1;
        d.scissorY1 = p.scissor.y1;
        d.texBilinear = p.tex.bilinear;
        d.texRepeatU = (p.tex.wms == WrapMode::Repeat || p.tex.wms == WrapMode::RegionRepeat);
        d.texRepeatV = (p.tex.wmt == WrapMode::Repeat || p.tex.wmt == WrapMode::RegionRepeat);
        d.fbp = p.frame.fbp;
        d.tbp = p.key.tme ? static_cast<uint32_t>(p.rawTex0 & 0x3FFFu) : UINT32_MAX;
        d.texPsm = p.key.tme ? static_cast<uint8_t>((p.rawTex0 >> 20) & 0x3Fu) : 0u;
        d.isBlackModulate = p.key.tme && p.tex.tfx == TexFunc::Modulate && p.key.blendEnable &&
                            m_verts[0].r <= 8.0f && m_verts[0].g <= 8.0f && m_verts[0].b <= 8.0f;
        d.textured = p.key.tme;
        if (p.frame.fbp == 0u && !p.key.tme && !d.key.depthWrite &&
            d.key.depthOp == hl::gfx::CompareOp::Always &&
            d.key.maskR && d.key.maskG && d.key.maskB &&
            m_verts.size() == 6u &&
            m_verts[0].r >= 254.0f && m_verts[0].g >= 254.0f &&
            m_verts[0].b >= 254.0f && m_verts[0].a >= 254.0f &&
            m_verts[0].z <= 1.0f &&
            p.scissor.x0 <= 2 && p.scissor.y0 <= 2 && p.scissor.x1 >= 509 && p.scissor.y1 >= 445)
        {
            float wMinX = m_verts[0].x, wMaxX = m_verts[0].x;
            float wMinY = m_verts[0].y, wMaxY = m_verts[0].y;
            bool wAllOpaqueZ0 = true;
            for (const auto &vv : m_verts)
            {
                if (vv.x < wMinX) wMinX = vv.x;
                if (vv.x > wMaxX) wMaxX = vv.x;
                if (vv.y < wMinY) wMinY = vv.y;
                if (vv.y > wMaxY) wMaxY = vv.y;
                if (vv.r < 254.0f || vv.g < 254.0f || vv.b < 254.0f || vv.a < 254.0f || vv.z > 1.0f)
                    wAllOpaqueZ0 = false;
            }
            if (wAllOpaqueZ0 && wMinX <= 2.0f && wMinY <= 2.0f && wMaxX >= 508.0f && wMaxY >= 444.0f)
            {
                d.key.depthWrite = true;
                isWhiteClear = true;
            }
        }

        const float hs = m_impl->hudScale.load(std::memory_order_relaxed);
        if (p.frame.fbp == 0u && !m_impl->wideCam.load(std::memory_order_relaxed) && hs < 0.995f && !m_verts.empty())
        {
            float bMinX = m_verts[0].x, bMaxX = m_verts[0].x;
            float bMinY = m_verts[0].y, bMaxY = m_verts[0].y;
            for (const auto &vv : m_verts)
            {
                if (vv.x < bMinX) bMinX = vv.x;
                if (vv.x > bMaxX) bMaxX = vv.x;
                if (vv.y < bMinY) bMinY = vv.y;
                if (vv.y > bMaxY) bMaxY = vv.y;
            }
            const bool isFullBg = (bMinX <= 8.0f && bMaxX >= 504.0f && (bMaxY - bMinY) >= 400.0f);
            const bool isFullWidthBar = (!p.key.tme && bMinX <= 4.0f && bMaxX >= 508.0f);
            const bool isFmvStrip = (p.key.tme && d.texPsm == 0u && bMinY <= 8.0f && bMaxY >= 440.0f &&
                                     (bMaxX - bMinX) >= 32.0f && (bMaxX - bMinX) <= 72.0f);
            // Full-screen white fades/clears must fill the entire viewport (never squeeze into centered box with black sidebars).
            if (!isWhiteClear && !isFullBg && !isFullWidthBar && !isFmvStrip)
            {
                constexpr float kCx = 256.0f;
                for (auto &vv : m_verts)
                    vv.x = kCx + (vv.x - kCx) * hs;
                if (d.scissorX0 > 2 || d.scissorX1 < 509)
                {
                    d.scissorX0 = static_cast<int32_t>(std::floor(kCx + (static_cast<float>(d.scissorX0) - kCx) * hs));
                    d.scissorX1 = static_cast<int32_t>(std::ceil(kCx + (static_cast<float>(d.scissorX1) - kCx) * hs));
                }
            }
        }
        else if (p.frame.fbp == 0u && m_impl->wideCam.load(std::memory_order_relaxed) && hs < 0.995f &&
                 (m_verts.size() == 4u || m_verts.size() == 6u))
        {
            float bMinX = m_verts[0].x, bMaxX = m_verts[0].x;
            float bMinY = m_verts[0].y, bMaxY = m_verts[0].y;
            for (const auto &vv : m_verts)
            {
                if (vv.x < bMinX) bMinX = vv.x;
                if (vv.x > bMaxX) bMaxX = vv.x;
                if (vv.y < bMinY) bMinY = vv.y;
                if (vv.y > bMaxY) bMaxY = vv.y;
            }
            const float expectedL = 256.0f * (1.0f - hs);
            const float expectedR = 256.0f * (1.0f + hs);
            if (bMinY <= 8.0f && bMaxY >= 440.0f &&
                std::fabs(bMinX - expectedL) <= 14.0f && std::fabs(bMaxX - expectedR) <= 14.0f)
            {
                bool isRect = true;
                for (const auto &vv : m_verts)
                {
                    const bool onX = (std::fabs(vv.x - bMinX) <= 1.5f) || (std::fabs(vv.x - bMaxX) <= 1.5f);
                    const bool onY = (std::fabs(vv.y - bMinY) <= 1.5f) || (std::fabs(vv.y - bMaxY) <= 1.5f);
                    if (!onX || !onY) { isRect = false; break; }
                }
                if (isRect)
                {
                    for (auto &vv : m_verts)
                        vv.x = (std::fabs(vv.x - bMinX) <= 1.5f) ? 0.0f : 512.0f;
                    d.scissorX0 = 0;
                    d.scissorX1 = 511;
                }
            }
        }

        std::lock_guard<std::mutex> lk(m_impl->stateMtx);
        m_impl->logicalW = targetW;
        m_impl->logicalH = targetH;
        const bool isBlackSolid = !p.key.tme && m_verts[0].r < 1.0f && m_verts[0].g < 1.0f && m_verts[0].b < 1.0f;
        if (!p.key.tme && m_verts[0].r >= 240.0f && m_verts[0].g >= 240.0f && m_verts[0].b >= 240.0f)
        {
            ++m_impl->statWhiteDraws;
            if (m_impl->frameCounter >= 1200u && m_impl->pendingDraws.size() >= 8u && m_impl->whiteTriLoggedCount < 16u)
            {
                const float x1 = (m_verts.size() > 1) ? m_verts[1].x : 0.0f;
                const float y1 = (m_verts.size() > 1) ? m_verts[1].y : 0.0f;
                const float x2 = (m_verts.size() > 2) ? m_verts[2].x : 0.0f;
                const float y2 = (m_verts.size() > 2) ? m_verts[2].y : 0.0f;
                float minX = m_verts[0].x, maxX = m_verts[0].x;
                float minY = m_verts[0].y, maxY = m_verts[0].y;
                for (const auto &vv : m_verts)
                {
                    if (vv.x < minX) minX = vv.x;
                    if (vv.x > maxX) maxX = vv.x;
                    if (vv.y < minY) minY = vv.y;
                    if (vv.y > maxY) maxY = vv.y;
                }
                const bool isFullFade = (m_verts.size() == 6u && minX <= 2.0f && minY <= 2.0f &&
                                         maxX >= 508.0f && maxY >= 444.0f);
                if (!isFullFade)
                {
                ++m_impl->whiteTriLoggedCount;
                HLGS_VK_LOGI("whiteTri[%u][v16]: fbp=%u kind=%u v=%u rgba=(%.0f,%.0f,%.0f,%.0f) blend=%d src=%u dst=%u zop=%u zw=%d p0=(%.1f,%.1f) p1=(%.1f,%.1f) p2=(%.1f,%.1f)",
                             m_impl->whiteTriLoggedCount - 1u, p.frame.fbp, static_cast<unsigned>(call.kind),
                             static_cast<unsigned>(m_verts.size()),
                             m_verts[0].r, m_verts[0].g, m_verts[0].b, m_verts[0].a,
                             p.key.blendEnable ? 1 : 0, static_cast<unsigned>(p.key.blendSrc),
                             static_cast<unsigned>(p.key.blendDst), static_cast<unsigned>(p.key.depthOp),
                             p.key.depthWrite ? 1 : 0,
                             static_cast<double>(m_verts[0].x), static_cast<double>(m_verts[0].y),
                             static_cast<double>(x1), static_cast<double>(y1),
                             static_cast<double>(x2), static_cast<double>(y2));
                }
            }
            static const bool s_diagWhite = std::getenv("HL_VK_DIAG") != nullptr;
            if (s_diagWhite && m_impl->whiteLoggedCount < 24u)
            {
                ++m_impl->whiteLoggedCount;
                HLGS_VK_LOGI("whiteDraw: fbp=%u zbp=%u kind=%u verts=%u rgba=(%.0f,%.0f,%.0f,%.0f) blend=%d op=%u src=%u dst=%u at=%d afail=%u zop=%u zw=%d sc=(%d,%d)-(%d,%d) mask=%d%d%d%d",
                             p.frame.fbp, p.zbuf.zbp, static_cast<unsigned>(call.kind),
                             static_cast<unsigned>(m_verts.size()),
                             m_verts[0].r, m_verts[0].g, m_verts[0].b, m_verts[0].a,
                             p.key.blendEnable ? 1 : 0, static_cast<unsigned>(p.key.blendOp),
                             static_cast<unsigned>(p.key.blendSrc), static_cast<unsigned>(p.key.blendDst),
                             p.key.alphaTestEnable ? 1 : 0, static_cast<unsigned>(p.key.alphaFail),
                             static_cast<unsigned>(p.key.depthOp), p.key.depthWrite ? 1 : 0,
                             p.scissor.x0, p.scissor.y0, p.scissor.x1, p.scissor.y1,
                             p.key.maskR ? 1 : 0, p.key.maskG ? 1 : 0, p.key.maskB ? 1 : 0, p.key.maskA ? 1 : 0);
            }
        }
        static const bool s_diagBlack = std::getenv("HL_VK_DIAG") != nullptr;
        if (s_diagBlack && p.frame.fbp == 0u && m_impl->blackBoxLoggedCount < 8u && m_impl->pendingDraws.size() >= 300u &&
            m_verts[0].r <= 8.0f && m_verts[0].g <= 8.0f && m_verts[0].b <= 8.0f &&
            p.scissor.x0 <= 4 && p.scissor.y0 <= 4 && p.scissor.x1 >= 200 && p.scissor.y1 >= 180)
        {
            ++m_impl->blackBoxLoggedCount;
            HLGS_VK_LOGI("blackBox: fbp=%u tme=%d rawTex0=%llu tbp=%u v=%u rgba=(%.0f,%.0f,%.0f,%.0f) blend=%d op=%u src=%u dst=%u zop=%u zw=%d sc=(%d,%d)-(%d,%d) pos0=(%.1f,%.1f,z=%.0f)",
                         p.frame.fbp, p.key.tme ? 1 : 0, static_cast<unsigned long long>(p.rawTex0), d.tbp,
                         static_cast<unsigned>(m_verts.size()),
                         m_verts[0].r, m_verts[0].g, m_verts[0].b, m_verts[0].a,
                         p.key.blendEnable ? 1 : 0, static_cast<unsigned>(p.key.blendOp),
                         static_cast<unsigned>(p.key.blendSrc), static_cast<unsigned>(p.key.blendDst),
                         static_cast<unsigned>(p.key.depthOp), p.key.depthWrite ? 1 : 0,
                         p.scissor.x0, p.scissor.y0, p.scissor.x1, p.scissor.y1,
                         static_cast<double>(m_verts[0].x), static_cast<double>(m_verts[0].y), static_cast<double>(m_verts[0].z));
        }
        if (!isBlackSolid && (p.scissor.x1 + 1) > m_impl->maxDrawnX)
            m_impl->maxDrawnX = p.scissor.x1 + 1;
        if (!isBlackSolid && (p.scissor.y1 + 1) > m_impl->maxDrawnY)
            m_impl->maxDrawnY = p.scissor.y1 + 1;

        if (p.key.tme)
        {
            hl::gfx::Texa ta{p.texa.ta0, p.texa.ta1, p.texa.aem};
            const uint32_t texaKey = static_cast<uint32_t>(ta.ta0) | (static_cast<uint32_t>(ta.ta1) << 8) | (ta.aem ? 0x10000u : 0u);
            const uint64_t upSeq = m_tex.uploadSeq();
            const CachedTexture *tex = nullptr;
            if (m_impl->lastDrawUploadSeq == upSeq && m_impl->lastDrawTex0 == p.rawTex0 && m_impl->lastDrawTexaKey == texaKey)
            {
                tex = m_impl->lastDecodedTex;
            }
            else
            {
                hl::gfx::TexResult st = hl::gfx::TexResult::Ok;
                tex = m_tex.getOrDecode(p.rawTex0, ta, &st);
                if (!tex)
                {
                    const uint32_t tbp = static_cast<uint32_t>(p.rawTex0 & 0x3FFFu);
                    const bool isRt = m_tex.isRenderTarget(tbp);
                    if (isRt) ++m_impl->statTexMissRt;
                    switch (st)
                    {
                    case hl::gfx::TexResult::BadFormat: ++m_impl->statTexMissBadFmt; break;
                    case hl::gfx::TexResult::NotUploaded: ++m_impl->statTexMissNotUp; break;
                    case hl::gfx::TexResult::Incomplete: ++m_impl->statTexMissIncomp; break;
                    case hl::gfx::TexResult::NoClut: ++m_impl->statTexMissNoClut; break;
                    default: break;
                    }

                }
                m_impl->lastDrawUploadSeq = upSeq;
                m_impl->lastDrawTex0 = p.rawTex0;
                m_impl->lastDrawTexaKey = texaKey;
                m_impl->lastDecodedTex = tex;
            }
            if (tex)
            {
                if (tex->w > 0 && tex->h > 0 && !tex->rgba.empty())
                {
                    d.texKey = tex->keyHash;
                    d.texGen = tex->generation;
                    d.texW = tex->w;
                    d.texH = tex->h;

                    auto git = m_impl->gpuTextures.find(tex->keyHash);
                    const bool needsUpload = (git == m_impl->gpuTextures.end() ||
                                              git->second.generation != tex->generation ||
                                              git->second.w != tex->w ||
                                              git->second.h != tex->h);
                    if (needsUpload && m_impl->pendingUploadByKey.find(tex->keyHash) == m_impl->pendingUploadByKey.end())
                    {
                        const size_t offset = m_impl->pendingTexBytes.size();
                        const size_t sz = tex->rgba.size();
                        m_impl->pendingTexBytes.insert(m_impl->pendingTexBytes.end(), tex->rgba.begin(), tex->rgba.end());

                        PendingTexUpload up{};
                        up.keyHash = tex->keyHash;
                        up.generation = tex->generation;
                        up.w = tex->w;
                        up.h = tex->h;
                        up.bilinear = p.tex.bilinear;
                        up.dataOffset = offset;
                        up.dataSize = sz;
                        m_impl->pendingUploadByKey.emplace(tex->keyHash, static_cast<uint32_t>(m_impl->pendingUploads.size()));
                        m_impl->pendingUploads.push_back(up);
                    }
                }
            }
        }

        d.firstVertex = static_cast<uint32_t>(m_impl->pendingVerts.size());
        d.vertexCount = static_cast<uint32_t>(m_verts.size());
        m_impl->pendingVerts.insert(m_impl->pendingVerts.end(), m_verts.begin(), m_verts.end());
        m_impl->pendingDraws.push_back(d);
    }

    void VkBackend::beginUpload(const Transfer &t) { m_tex.beginUpload(t); }
    void VkBackend::upload(const uint8_t *data, uint32_t size) { m_tex.upload(data, size); }
    void VkBackend::endUpload() { m_tex.endUpload(); }
    void VkBackend::localToLocal(const Transfer &t)
    {
        m_tex.localToLocal(t);
        if (m_impl)
        {
            std::lock_guard<std::mutex> lk(m_impl->stateMtx);
            m_impl->lastDecodedTex = nullptr;
            m_impl->lastDrawUploadSeq = 0;
            ++m_impl->statLocalToLocal;
            if (m_impl->l2lLoggedCount < 24u)
            {
                ++m_impl->l2lLoggedCount;
                HLGS_VK_LOGI("localToLocal: sbp=%u(psm=%u) -> dbp=%u(psm=%u) size=%ux%u",
                             t.sbp, t.spsm, t.dbp, t.dpsm, t.rrw, t.rrh);
            }
        }
    }
    void VkBackend::beginDownload(const Transfer &) {}
    uint32_t VkBackend::download(uint8_t *, uint32_t) { return 0; }
    void VkBackend::textureFlush() { m_tex.flush(); if (m_impl) { std::lock_guard<std::mutex> lk(m_impl->stateMtx); m_impl->lastDecodedTex = nullptr; m_impl->lastDrawUploadSeq = 0; } }

    void VkBackend::vsync(uint8_t, const PrivRegs &priv)
    {
        if (!m_ready) return;
        std::lock_guard<std::mutex> lk(m_impl->stateMtx);
        if (priv.en1()) m_impl->recordDisplayFbp(static_cast<uint32_t>(priv.dispfb1 & 0x1FFu));
        if (priv.en2()) m_impl->recordDisplayFbp(static_cast<uint32_t>(priv.dispfb2 & 0x1FFu));
        m_impl->flushAndPresent();
    }

    void VkBackend::flush()
    {
        if (!m_ready) return;
        std::lock_guard<std::mutex> lk(m_impl->stateMtx);
        if (!m_impl->pendingDraws.empty())
            m_impl->flushAndPresent();
    }
#else
    struct VkBackend::Impl {};
    VkBackend::VkBackend(const VkBackendConfig &cfg) : m_cfg(cfg), m_tex(cfg.texCacheBytes), m_impl(new Impl()) {}
    VkBackend::~VkBackend() { delete m_impl; }
    bool VkBackend::init() { m_ready = false; return false; }
    void VkBackend::shutdown() { m_ready = false; }
    void VkBackend::surfaceChanged(void *w, int32_t width, int32_t height) { m_cfg.nativeWindow = w; m_cfg.width = width; m_cfg.height = height; }
    void VkBackend::surfaceDestroyed() { m_cfg.nativeWindow = nullptr; }
    void VkBackend::setAspect(float) {}
    void VkBackend::setWideCamera(bool) {}
    void VkBackend::setHudScale(float) {}
    void VkBackend::setFilter(int) {}
    void VkBackend::setResPct(int) {}
    void VkBackend::setTargetFps(int) {}
    void VkBackend::setVsync(bool) {}
    void VkBackend::setFxOff(uint32_t) {}
    void VkBackend::setZeroFg(int) {}
    int VkBackend::measuredPresentFps() const { return 0; }
    void VkBackend::draw(const DrawCall &call)
    {
        const DrawParams p = decodeDrawParams(call);
        if (!p.drop) expandVertices(call, p, m_verts);
    }
    void VkBackend::beginUpload(const Transfer &t) { m_tex.beginUpload(t); }
    void VkBackend::upload(const uint8_t *data, uint32_t size) { m_tex.upload(data, size); }
    void VkBackend::endUpload() { m_tex.endUpload(); }
    void VkBackend::localToLocal(const Transfer &) {}
    void VkBackend::beginDownload(const Transfer &) {}
    uint32_t VkBackend::download(uint8_t *, uint32_t) { return 0; }
    void VkBackend::textureFlush() { m_tex.flush(); }
    void VkBackend::vsync(uint8_t, const PrivRegs &) {}
    void VkBackend::flush() {}
#endif
}
