// NSUN5 render engine 1.0: loader, swapchain, dan frame loop.
#define VK_NO_PROTOTYPES
#define VK_USE_PLATFORM_ANDROID_KHR
#include <vulkan/vulkan.h>
#include <android/log.h>
#include <android/native_window_jni.h>
#include <dlfcn.h>
#include <jni.h>
#include <algorithm>
#include <atomic>
#include <thread>
#include <vector>
#include "Draw.h"

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "nsun5engine", __VA_ARGS__)
#define GLOBAL(n) auto n = reinterpret_cast<PFN_##n>(gipa(nullptr, #n))
#define INST(n) auto n = reinterpret_cast<PFN_##n>(gipa(inst, #n))
#define DEV(n) auto n = reinterpret_cast<PFN_##n>(vkGetDeviceProcAddr(dev, #n))

namespace {
// Adegan uji sampai inti game tersambung.
gs::Assembler testScene() {
    gs::Assembler a;
    auto xy = [](uint64_t x, uint64_t y) { return x * 16 | (y * 16) << 16; };
    a.write(0x40, 639ull << 16 | 447ull << 48);
    // Gambar kotak ke render-target kedua (FBP 0x100), dipakai lagi sebagai tekstur di bawah.
    a.write(0x4C, 0x100 | 10ull << 16);
    a.write(0x00, 6);
    a.write(0x01, 0x80208040); a.write(0x05, xy(0, 0)); a.write(0x05, xy(640, 448));
    a.write(0x01, 0x80FFFFFF); a.write(0x05, xy(160, 112)); a.write(0x05, xy(480, 336));
    a.write(0x4C, 10ull << 16);  // kembali ke layar, lalu isi latar
    a.write(0x01, 0x80120805); a.write(0x05, xy(0, 0)); a.write(0x05, xy(640, 448));
    a.write(0x00, 3 | 8);  // segitiga, warna gradasi
    a.write(0x01, 0x800000FF); a.write(0x05, xy(320, 60));
    a.write(0x01, 0x8000FF00); a.write(0x05, xy(520, 360));
    a.write(0x01, 0x80FF0000); a.write(0x05, xy(120, 360));
    a.write(0x00, 6);  // sprite
    a.write(0x01, 0x8000A0FF); a.write(0x05, xy(24, 24)); a.write(0x05, xy(120, 88));
    a.write(0x06, 0x2800ull | 1ull << 14 | 6ull << 26 | 6ull << 30);  // TEX0 64x64 CT32
    a.write(0x00, 6 | 16 | 256);  // sprite bertekstur, UV
    a.write(0x01, 0x80808080);
    a.write(0x03, 0); a.write(0x05, xy(490, 24));
    a.write(0x03, 1024 | 1024u << 16); a.write(0x05, xy(618, 152));
    // Kotak setengah tembus di depan segitiga, lalu kotak lebih jauh yang harus tertutup olehnya.
    auto xyz = [&](uint64_t x, uint64_t y, uint64_t z) { return xy(x, y) | z << 32; };
    a.write(0x47, 1ull << 16 | 2ull << 17);  // depth test GEQUAL
    a.write(0x42, 0x44);                     // (Cs-Cd)*As+Cd
    a.write(0x00, 6 | 64);
    a.write(0x01, 0x40FFFFFF); a.write(0x05, xyz(250, 200, 200)); a.write(0x05, xyz(390, 300, 200));
    a.write(0x00, 6);
    a.write(0x01, 0x8000FFFF); a.write(0x05, xyz(360, 270, 100)); a.write(0x05, xyz(440, 340, 100));
    a.write(0x06, (0x100ull * 32) | 10ull << 14 | 10ull << 26 | 9ull << 30);  // TEX0 = render-target
    a.write(0x00, 6 | 16 | 256);
    a.write(0x01, 0x80808080);
    a.write(0x03, 0); a.write(0x05, xy(24, 320));
    a.write(0x03, 640 * 16 | uint64_t(448 * 16) << 16); a.write(0x05, xy(184, 432));
    return a;
}

gs::Memory testMemory() {
    gs::Memory m;
    for (uint32_t y = 0; y < 64; ++y)
        for (uint32_t x = 0; x < 64; ++x)
            m.write(gs::CT32, 0x2800, 1, x, y, ((x ^ y) & 8) ? 0x80FFFFFF : 0x802060E0);
    return m;
}
constexpr uint32_t kFrames = 2;
std::atomic<bool> g_run{false};
std::thread g_thread;

void render(ANativeWindow *win, bool vsync) {
    void *lib = dlopen("libvulkan.so", RTLD_NOW);
    if (!lib) return;
    auto gipa = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(lib, "vkGetInstanceProcAddr"));
    GLOBAL(vkCreateInstance);

    const char *iext[] = {VK_KHR_SURFACE_EXTENSION_NAME, VK_KHR_ANDROID_SURFACE_EXTENSION_NAME};
    VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    app.apiVersion = VK_API_VERSION_1_1;
    VkInstanceCreateInfo ici{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    ici.pApplicationInfo = &app;
    ici.enabledExtensionCount = 2;
    ici.ppEnabledExtensionNames = iext;
    VkInstance inst{};
    if (vkCreateInstance(&ici, nullptr, &inst) != VK_SUCCESS) return;

    INST(vkDestroyInstance); INST(vkEnumeratePhysicalDevices); INST(vkCreateAndroidSurfaceKHR);
    INST(vkDestroySurfaceKHR); INST(vkGetPhysicalDeviceQueueFamilyProperties);
    INST(vkGetPhysicalDeviceSurfaceSupportKHR); INST(vkGetPhysicalDeviceSurfaceCapabilitiesKHR);
    INST(vkGetPhysicalDeviceSurfaceFormatsKHR); INST(vkGetPhysicalDeviceSurfacePresentModesKHR);
    INST(vkCreateDevice); INST(vkGetDeviceProcAddr);

    VkAndroidSurfaceCreateInfoKHR asci{VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR};
    asci.window = win;
    VkSurfaceKHR surf{};
    uint32_t n = 1;
    VkPhysicalDevice gpu{};
    vkEnumeratePhysicalDevices(inst, &n, &gpu);
    uint32_t family = UINT32_MAX;
    if (gpu && vkCreateAndroidSurfaceKHR(inst, &asci, nullptr, &surf) == VK_SUCCESS) {
        vkGetPhysicalDeviceQueueFamilyProperties(gpu, &n, nullptr);
        std::vector<VkQueueFamilyProperties> q(n);
        vkGetPhysicalDeviceQueueFamilyProperties(gpu, &n, q.data());
        for (uint32_t i = 0; i < n; ++i) {
            VkBool32 ok = VK_FALSE;
            vkGetPhysicalDeviceSurfaceSupportKHR(gpu, i, surf, &ok);
            if (ok && (q[i].queueFlags & VK_QUEUE_GRAPHICS_BIT)) { family = i; break; }
        }
    }
    VkDevice dev{};
    if (family != UINT32_MAX) {
        float prio = 1.0f;
        VkDeviceQueueCreateInfo qci{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
        qci.queueFamilyIndex = family; qci.queueCount = 1; qci.pQueuePriorities = &prio;
        const char *dext[] = {VK_KHR_SWAPCHAIN_EXTENSION_NAME};
        VkDeviceCreateInfo dci{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
        dci.queueCreateInfoCount = 1; dci.pQueueCreateInfos = &qci;
        dci.enabledExtensionCount = 1; dci.ppEnabledExtensionNames = dext;
        vkCreateDevice(gpu, &dci, nullptr, &dev);
    }
    if (dev) {
        DEV(vkGetDeviceQueue); DEV(vkCreateSwapchainKHR); DEV(vkDestroySwapchainKHR);
        DEV(vkGetSwapchainImagesKHR); DEV(vkAcquireNextImageKHR); DEV(vkQueuePresentKHR);
        DEV(vkCreateCommandPool); DEV(vkDestroyCommandPool); DEV(vkAllocateCommandBuffers);
        DEV(vkBeginCommandBuffer); DEV(vkEndCommandBuffer); 
        DEV(vkQueueSubmit); DEV(vkCreateSemaphore);
        DEV(vkDestroySemaphore); DEV(vkCreateFence); DEV(vkDestroyFence);
        DEV(vkWaitForFences); DEV(vkResetFences); DEV(vkDeviceWaitIdle); DEV(vkDestroyDevice);

        VkQueue queue{};
        vkGetDeviceQueue(dev, family, 0, &queue);

        VkSurfaceCapabilitiesKHR caps{};
        vkGetPhysicalDeviceSurfaceCapabilitiesKHR(gpu, surf, &caps);
        vkGetPhysicalDeviceSurfaceFormatsKHR(gpu, surf, &n, nullptr);
        std::vector<VkSurfaceFormatKHR> fmts(n);
        vkGetPhysicalDeviceSurfaceFormatsKHR(gpu, surf, &n, fmts.data());
        VkPresentModeKHR mode = VK_PRESENT_MODE_FIFO_KHR;
        if (!vsync) {
            vkGetPhysicalDeviceSurfacePresentModesKHR(gpu, surf, &n, nullptr);
            std::vector<VkPresentModeKHR> modes(n);
            vkGetPhysicalDeviceSurfacePresentModesKHR(gpu, surf, &n, modes.data());
            for (auto m : modes) if (m == VK_PRESENT_MODE_MAILBOX_KHR) mode = m;
        }
        VkSwapchainCreateInfoKHR sci{VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR};
        sci.surface = surf;
        sci.minImageCount = std::max(caps.minImageCount, 3u);
        if (caps.maxImageCount) sci.minImageCount = std::min(sci.minImageCount, caps.maxImageCount);
        sci.imageFormat = fmts[0].format;
        sci.imageColorSpace = fmts[0].colorSpace;
        sci.imageExtent = caps.currentExtent;
        sci.imageArrayLayers = 1;
        sci.imageUsage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
        sci.preTransform = (caps.supportedTransforms & VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR)
            ? VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR : caps.currentTransform;
        sci.compositeAlpha = (caps.supportedCompositeAlpha & VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR)
            ? VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR : VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR;
        sci.presentMode = mode;
        sci.clipped = VK_TRUE;
        VkSwapchainKHR swap{};
        if (vkCreateSwapchainKHR(dev, &sci, nullptr, &swap) == VK_SUCCESS) {
            vkGetSwapchainImagesKHR(dev, swap, &n, nullptr);
            std::vector<VkImage> images(n);
            vkGetSwapchainImagesKHR(dev, swap, &n, images.data());

            VkCommandPoolCreateInfo pci{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
            pci.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
            pci.queueFamilyIndex = family;
            VkCommandPool pool{};
            vkCreateCommandPool(dev, &pci, nullptr, &pool);
            VkCommandBufferAllocateInfo cai{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
            cai.commandPool = pool; cai.commandBufferCount = kFrames;
            VkCommandBuffer cmd[kFrames];
            vkAllocateCommandBuffers(dev, &cai, cmd);

            VkSemaphoreCreateInfo semi{VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO};
            VkFenceCreateInfo fci{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
            fci.flags = VK_FENCE_CREATE_SIGNALED_BIT;
            VkSemaphore acquired[kFrames];
            VkFence fence[kFrames];
            std::vector<VkSemaphore> done(images.size()); // satu per image swapchain
            for (uint32_t i = 0; i < kFrames; ++i) {
                vkCreateSemaphore(dev, &semi, nullptr, &acquired[i]);
                vkCreateFence(dev, &fci, nullptr, &fence[i]);
            }
            for (auto &s : done) vkCreateSemaphore(dev, &semi, nullptr, &s);
            LOG("swapchain %ux%u images=%zu mode=%d", sci.imageExtent.width, sci.imageExtent.height, images.size(), mode);

            INST(vkGetPhysicalDeviceMemoryProperties);
            VkPhysicalDeviceMemoryProperties props{};
            vkGetPhysicalDeviceMemoryProperties(gpu, &props);
            Draw draw;
            draw.dev = dev; draw.gdpa = vkGetDeviceProcAddr; draw.size = sci.imageExtent;
            const bool ready = draw.init(props, sci.imageFormat, images, testScene(), testMemory());
            if (!ready) LOG("renderer gagal disiapkan");

            for (uint32_t f = 0; ready && g_run; f = (f + 1) % kFrames) {
                vkWaitForFences(dev, 1, &fence[f], VK_TRUE, UINT64_MAX);
                uint32_t img = 0;
                VkResult r = vkAcquireNextImageKHR(dev, swap, UINT64_MAX, acquired[f], VK_NULL_HANDLE, &img);
                if (r != VK_SUCCESS && r != VK_SUBOPTIMAL_KHR) break;
                vkResetFences(dev, 1, &fence[f]);

                VkCommandBufferBeginInfo bi{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
                vkBeginCommandBuffer(cmd[f], &bi);
                draw.record(cmd[f], img);
                vkEndCommandBuffer(cmd[f]);

                VkPipelineStageFlags wait = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
                VkSubmitInfo si{VK_STRUCTURE_TYPE_SUBMIT_INFO};
                si.waitSemaphoreCount = 1; si.pWaitSemaphores = &acquired[f]; si.pWaitDstStageMask = &wait;
                si.commandBufferCount = 1; si.pCommandBuffers = &cmd[f];
                si.signalSemaphoreCount = 1; si.pSignalSemaphores = &done[img];
                if (vkQueueSubmit(queue, 1, &si, fence[f]) != VK_SUCCESS) break;
                VkPresentInfoKHR pi{VK_STRUCTURE_TYPE_PRESENT_INFO_KHR};
                pi.waitSemaphoreCount = 1; pi.pWaitSemaphores = &done[img];
                pi.swapchainCount = 1; pi.pSwapchains = &swap; pi.pImageIndices = &img;
                r = vkQueuePresentKHR(queue, &pi);
                if (r != VK_SUCCESS && r != VK_SUBOPTIMAL_KHR) break;
            }
            vkDeviceWaitIdle(dev); // hanya saat keluar, bukan di dalam loop
            for (uint32_t i = 0; i < kFrames; ++i) {
                vkDestroySemaphore(dev, acquired[i], nullptr);
                vkDestroyFence(dev, fence[i], nullptr);
            }
            for (auto s : done) vkDestroySemaphore(dev, s, nullptr);
            draw.destroy();
            vkDestroyCommandPool(dev, pool, nullptr);
            vkDestroySwapchainKHR(dev, swap, nullptr);
        }
        vkDestroyDevice(dev, nullptr);
    }
    if (surf) vkDestroySurfaceKHR(inst, surf, nullptr);
    vkDestroyInstance(inst, nullptr);
    dlclose(lib);
}

void stop() {
    g_run = false;
    if (g_thread.joinable()) g_thread.join();
}
} // namespace

extern "C" JNIEXPORT void JNICALL
Java_nsun5_port_Engine_start(JNIEnv *env, jobject, jobject surface, jboolean vsync) {
    stop();
    ANativeWindow *win = ANativeWindow_fromSurface(env, surface);
    if (!win) return;
    g_run = true;
    g_thread = std::thread([win, vsync] { render(win, vsync); ANativeWindow_release(win); });
}

extern "C" JNIEXPORT void JNICALL Java_nsun5_port_Engine_stop(JNIEnv *, jobject) { stop(); }
