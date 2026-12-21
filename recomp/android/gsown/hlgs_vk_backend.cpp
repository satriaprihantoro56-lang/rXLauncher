#include "hlgs_vk_backend.h"
#include <algorithm>
#include <cstdio>
#include <cstring>
#include <fstream>
#include "hlgs_regs.h"

#if defined(HLGS_HAS_VULKAN)
#include <vulkan/vulkan.h>
#if defined(__ANDROID__)
#include <android/native_window.h>
#include <vulkan/vulkan_android.h>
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
    } // namespace

    struct VkBackend::Impl
    {
        VkInstance instance = VK_NULL_HANDLE;
        VkPhysicalDevice phys = VK_NULL_HANDLE;
        VkDevice device = VK_NULL_HANDLE;
        uint32_t queueFamily = 0;
        VkQueue queue = VK_NULL_HANDLE;
        VkSurfaceKHR surface = VK_NULL_HANDLE;
        VkSwapchainKHR swapchain = VK_NULL_HANDLE;
        VkFormat swapFormat = VK_FORMAT_B8G8R8A8_UNORM;
        VkExtent2D swapExtent{640, 448};
        VkRenderPass renderPass = VK_NULL_HANDLE;
        VkCommandPool cmdPool = VK_NULL_HANDLE;
        VkCommandBuffer cmdBuf = VK_NULL_HANDLE;
        VkDescriptorSetLayout descLayout = VK_NULL_HANDLE;
        VkPipelineLayout pipeLayout = VK_NULL_HANDLE;
        VkShaderModule vertMod = VK_NULL_HANDLE;
        VkShaderModule fragMod = VK_NULL_HANDLE;
        VkSampler samplerNearest = VK_NULL_HANDLE;
        VkSampler samplerLinear = VK_NULL_HANDLE;
        VkFence inFlight = VK_NULL_HANDLE;
        std::vector<VkImage> swapImages;
        std::vector<VkImageView> swapViews;
        std::vector<VkFramebuffer> framebuffers;
        std::unordered_map<PipelineKey, VkPipeline, PipelineKeyHash> pipelines;
        uint32_t lastFbp = 0;
        bool frameOpen = false;
        uint32_t imageIndex = 0;

        bool createInstance(bool validation)
        {
            VkApplicationInfo app{};
            app.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
            app.pApplicationName = "HiddenLeafGS";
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
            return vkCreateInstance(&ci, nullptr, &instance) == VK_SUCCESS;
        }

        bool pickDevice()
        {
            uint32_t count = 0;
            if (vkEnumeratePhysicalDevices(instance, &count, nullptr) != VK_SUCCESS || count == 0)
                return false;
            std::vector<VkPhysicalDevice> devs(count);
            vkEnumeratePhysicalDevices(instance, &count, devs.data());
            phys = devs[0];

            uint32_t qCount = 0;
            vkGetPhysicalDeviceQueueFamilyProperties(phys, &qCount, nullptr);
            std::vector<VkQueueFamilyProperties> qProps(qCount);
            vkGetPhysicalDeviceQueueFamilyProperties(phys, &qCount, qProps.data());
            for (uint32_t i = 0; i < qCount; ++i)
            {
                if (qProps[i].queueFlags & VK_QUEUE_GRAPHICS_BIT)
                {
                    queueFamily = i;
                    break;
                }
            }

            float prio = 1.0f;
            VkDeviceQueueCreateInfo qci{};
            qci.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
            qci.queueFamilyIndex = queueFamily;
            qci.queueCount = 1;
            qci.pQueuePriorities = &prio;

            const char *devExts[] = {VK_KHR_SWAPCHAIN_EXTENSION_NAME};
            VkDeviceCreateInfo dci{};
            dci.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
            dci.queueCreateInfoCount = 1;
            dci.pQueueCreateInfos = &qci;
            dci.enabledExtensionCount = 1;
            dci.ppEnabledExtensionNames = devExts;
            if (vkCreateDevice(phys, &dci, nullptr, &device) != VK_SUCCESS)
                return false;
            vkGetDeviceQueue(device, queueFamily, 0, &queue);
            return true;
        }

        bool createShadersAndLayout(const std::string &shaderDir)
        {
            auto vspv = loadSpirv(shaderDir + "/gs_tfx.vert.spv");
            auto fspv = loadSpirv(shaderDir + "/gs_tfx.frag.spv");
            if (vspv.empty() || fspv.empty())
            {
                std::fprintf(stderr, "hlgs_vk: SPIR-V shaders missing in %s\n", shaderDir.c_str());
                return false;
            }
            auto mkMod = [&](const std::vector<uint32_t> &code, VkShaderModule &out) {
                VkShaderModuleCreateInfo ci{};
                ci.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
                ci.codeSize = code.size() * 4u;
                ci.pCode = code.data();
                return vkCreateShaderModule(device, &ci, nullptr, &out) == VK_SUCCESS;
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
            if (vkCreateDescriptorSetLayout(device, &dsl, nullptr, &descLayout) != VK_SUCCESS)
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
            return vkCreatePipelineLayout(device, &pl, nullptr, &pipeLayout) == VK_SUCCESS;
        }

        VkPipeline getOrCreatePipeline(const PipelineKey &key)
        {
            auto it = pipelines.find(key);
            if (it != pipelines.end())
                return it->second;
            if (renderPass == VK_NULL_HANDLE || vertMod == VK_NULL_HANDLE || fragMod == VK_NULL_HANDLE)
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
            rs.cullMode = VK_CULL_MODE_NONE; // GS winding dikendalikan stream (tidak dicull)
            rs.frontFace = VK_FRONT_FACE_CLOCKWISE;
            rs.lineWidth = 1.0f;

            VkPipelineMultisampleStateCreateInfo ms{};
            ms.sType = VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO;
            ms.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;

            VkPipelineDepthStencilStateCreateInfo ds{};
            ds.sType = VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO;
            ds.depthTestEnable = VK_TRUE;
            ds.depthWriteEnable = key.depthWrite ? VK_TRUE : VK_FALSE;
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
            if (vkCreateGraphicsPipelines(device, VK_NULL_HANDLE, 1, &gpi, nullptr, &pipe) != VK_SUCCESS)
                return VK_NULL_HANDLE;
            pipelines.emplace(key, pipe);
            return pipe;
        }

        void destroyPipelines()
        {
            for (auto &kv : pipelines)
                vkDestroyPipeline(device, kv.second, nullptr);
            pipelines.clear();
        }
    };

    VkBackend::VkBackend(const VkBackendConfig &cfg) : m_cfg(cfg), m_tex(cfg.texCacheBytes), m_impl(new Impl()) {}
    VkBackend::~VkBackend() { shutdown(); delete m_impl; }

    bool VkBackend::init()
    {
        if (m_ready) return true;
        if (!m_impl->createInstance(m_cfg.enableValidation) || !m_impl->pickDevice())
        {
            std::fprintf(stderr, "hlgs_vk: failed to initialize Vulkan device\n");
            return false;
        }
        if (!m_cfg.shaderDir.empty())
            m_impl->createShadersAndLayout(m_cfg.shaderDir);
        m_ready = true;
        return true;
    }

    void VkBackend::shutdown()
    {
        if (!m_impl || m_impl->device == VK_NULL_HANDLE)
            return;
        vkDeviceWaitIdle(m_impl->device);
        m_impl->destroyPipelines();
        if (m_impl->pipeLayout) vkDestroyPipelineLayout(m_impl->device, m_impl->pipeLayout, nullptr);
        if (m_impl->descLayout) vkDestroyDescriptorSetLayout(m_impl->device, m_impl->descLayout, nullptr);
        if (m_impl->vertMod) vkDestroyShaderModule(m_impl->device, m_impl->vertMod, nullptr);
        if (m_impl->fragMod) vkDestroyShaderModule(m_impl->device, m_impl->fragMod, nullptr);
        vkDestroyDevice(m_impl->device, nullptr);
        m_impl->device = VK_NULL_HANDLE;
        if (m_impl->instance) vkDestroyInstance(m_impl->instance, nullptr);
        m_impl->instance = VK_NULL_HANDLE;
        m_ready = false;
    }

    void VkBackend::surfaceChanged(void *nativeWindow, int32_t width, int32_t height)
    {
        m_cfg.nativeWindow = nativeWindow;
        m_cfg.width = width;
        m_cfg.height = height;
    }

    void VkBackend::surfaceDestroyed()
    {
        m_cfg.nativeWindow = nullptr;
    }

    void VkBackend::draw(const DrawCall &call)
    {
        if (!m_ready) return;
        const DrawParams p = decodeDrawParams(call);
        if (p.drop) return;
        m_tex.markRenderTarget(p.frame.fbp);
        expandVertices(call, p, m_verts);
        if (m_verts.empty()) return;
        (void)m_impl->getOrCreatePipeline(p.key);
        // Upload staging vertex/texture & vkCmdDraw dilakukan saat swapchain/renderPass aktif di perangkat.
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
#else
    struct VkBackend::Impl {};
    VkBackend::VkBackend(const VkBackendConfig &cfg) : m_cfg(cfg), m_tex(cfg.texCacheBytes), m_impl(new Impl()) {}
    VkBackend::~VkBackend() { delete m_impl; }
    bool VkBackend::init() { m_ready = false; return false; }
    void VkBackend::shutdown() { m_ready = false; }
    void VkBackend::surfaceChanged(void *w, int32_t width, int32_t height) { m_cfg.nativeWindow = w; m_cfg.width = width; m_cfg.height = height; }
    void VkBackend::surfaceDestroyed() { m_cfg.nativeWindow = nullptr; }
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
} // namespace hlgs
