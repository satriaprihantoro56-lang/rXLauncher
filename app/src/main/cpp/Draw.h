// Menggambar batch dari Gs.h ke render-target, lalu menyalin hasilnya ke swapchain.
#pragma once
#include <cstddef>
#include <cstring>
#include <vector>
#include <map>
#include "Gs.h"
#include "Texture.h"

#define D(n) auto n = reinterpret_cast<PFN_##n>(gdpa(dev, #n))

struct Push { int32_t tcc, atst; float aref; };
struct Point { float x, y, z; uint32_t rgba; float s, t, q; };
struct Buffer { VkBuffer buf{}; VkDeviceMemory mem{}; };
struct Image {
    VkImage image{}; VkDeviceMemory mem{}; VkImageView view{};
    Buffer staging; VkDescriptorSet set{}; uint32_t w = 0, h = 0; bool uploaded = false;
};

struct Draw {
    VkPhysicalDeviceMemoryProperties memory{};
    VkDescriptorSetLayout setLayout{};
    VkDescriptorPool pool{};
    VkSampler samplers[4]{};
    std::vector<Image> textures;
    std::vector<VkDescriptorSet> used;  // tekstur atau render-target per batch
    VkDevice dev{};
    PFN_vkGetDeviceProcAddr gdpa{};
    VkExtent2D size{};
    VkRenderPass pass{};
    VkPipelineLayout layout{};
    std::map<uint32_t, VkPipeline> pipes;
    VkShaderModule vsm{}, fsm{};
    struct Target { uint32_t fbp; Image color, z; VkFramebuffer fb{}; };
    std::vector<Target> targets;
    std::vector<VkImage> screen;
    uint32_t display = 0;
    bool cleared = false;
    VkBuffer vbo{};
    VkDeviceMemory mem{};
    std::vector<gs::Batch> batches;

    VkShaderModule shader(const uint32_t *code, size_t bytes) {
        D(vkCreateShaderModule);
        VkShaderModuleCreateInfo ci{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
        ci.codeSize = bytes; ci.pCode = code;
        VkShaderModule m{};
        vkCreateShaderModule(dev, &ci, nullptr, &m);
        return m;
    }

    static uint32_t pipelineKey(const gs::State &s) {
        const uint64_t attr = s[0], alpha = s[4], test = s[5], frame = s[6], zbuf = s[7];
        uint32_t mode = 0;
        if (attr & 64) {
            const uint32_t abcd = alpha & 0xFF, c = (abcd >> 4) & 3, abd = abcd & 0xCF;
            // A | B<<2 | D<<6 ; kombinasi lain digambar tanpa blend
            if (abd == (0 | 1 << 2 | 1 << 6)) mode = 1;
            else if (abd == (0 | 2 << 2 | 1 << 6)) mode = 2;
            else if (abd == (2 | 0 << 2 | 1 << 6)) mode = 3;
            else if (abd == (0 | 2 << 2 | 2 << 6)) mode = 4;
            if (c == 2 && mode) mode |= 1u << 10;
        }
        const bool zte = test >> 16 & 1;
        const uint32_t ztst = zte ? (test >> 17) & 3 : 1;
        const bool zwrite = zte && !((zbuf >> 32) & 1);
        uint32_t mask = 0;
        for (int i = 0; i < 4; ++i)
            if (((frame >> (32 + i * 8)) & 0xFF) != 0xFF) mask |= 1u << i;
        return mode | ztst << 3 | uint32_t(zwrite) << 5 | mask << 6;
    }

    VkPipeline makePipeline(uint32_t key) {
        D(vkCreateGraphicsPipelines);
        VkPipelineShaderStageCreateInfo stages[2]{};
        for (auto &s : stages) { s.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO; s.pName = "main"; }
        stages[0].stage = VK_SHADER_STAGE_VERTEX_BIT; stages[0].module = vsm;
        stages[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT; stages[1].module = fsm;
        VkVertexInputBindingDescription bind{0, sizeof(Point), VK_VERTEX_INPUT_RATE_VERTEX};
        VkVertexInputAttributeDescription attr[3] = {
            {0, 0, VK_FORMAT_R32G32B32_SFLOAT, offsetof(Point, x)},
            {1, 0, VK_FORMAT_R8G8B8A8_UNORM, offsetof(Point, rgba)},
            {2, 0, VK_FORMAT_R32G32B32_SFLOAT, offsetof(Point, s)}};
        VkPipelineVertexInputStateCreateInfo vin{VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO};
        vin.vertexBindingDescriptionCount = 1; vin.pVertexBindingDescriptions = &bind;
        vin.vertexAttributeDescriptionCount = 3; vin.pVertexAttributeDescriptions = attr;
        VkPipelineInputAssemblyStateCreateInfo ia{VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO};
        ia.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
        VkPipelineViewportStateCreateInfo vp{VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO};
        vp.viewportCount = vp.scissorCount = 1;
        VkPipelineRasterizationStateCreateInfo rs{VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO};
        rs.polygonMode = VK_POLYGON_MODE_FILL; rs.lineWidth = 1.0f;
        VkPipelineMultisampleStateCreateInfo ms{VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO};
        ms.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;
        VkPipelineColorBlendAttachmentState ba{};
        ba.colorWriteMask = (key >> 6) & 15;
        const uint32_t mode = key & 7, ztst = (key >> 3) & 3;
        ba.blendEnable = mode != 0;
        ba.colorBlendOp = mode == 3 ? VK_BLEND_OP_REVERSE_SUBTRACT : VK_BLEND_OP_ADD;
        // 1: antara Cs-Cd, 2: tambah, 3: kurang, 4: Cs*C. Bit 10 = C dari FIX.
        const bool fix = key >> 10 & 1;
        const VkBlendFactor c = fix ? VK_BLEND_FACTOR_CONSTANT_ALPHA : VK_BLEND_FACTOR_SRC_ALPHA;
        ba.srcColorBlendFactor = c;
        ba.dstColorBlendFactor = mode == 1 ? (fix ? VK_BLEND_FACTOR_ONE_MINUS_CONSTANT_ALPHA : VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA)
            : mode == 4 ? VK_BLEND_FACTOR_ZERO : VK_BLEND_FACTOR_ONE;
        ba.srcAlphaBlendFactor = VK_BLEND_FACTOR_ONE;
        ba.dstAlphaBlendFactor = VK_BLEND_FACTOR_ZERO;
        VkPipelineDepthStencilStateCreateInfo zs{VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO};
        zs.depthTestEnable = VK_TRUE;
        zs.depthWriteEnable = (key >> 5) & 1;
        zs.depthCompareOp = ztst == 0 ? VK_COMPARE_OP_NEVER : ztst == 1 ? VK_COMPARE_OP_ALWAYS
            : ztst == 2 ? VK_COMPARE_OP_GREATER_OR_EQUAL : VK_COMPARE_OP_GREATER;
        VkPipelineColorBlendStateCreateInfo cb{VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO};
        cb.attachmentCount = 1; cb.pAttachments = &ba;
        const VkDynamicState dyn[] = {VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR,
                                      VK_DYNAMIC_STATE_BLEND_CONSTANTS};
        VkPipelineDynamicStateCreateInfo ds{VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO};
        ds.dynamicStateCount = 3; ds.pDynamicStates = dyn;
        VkGraphicsPipelineCreateInfo gp{VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO};
        gp.stageCount = 2; gp.pStages = stages; gp.pVertexInputState = &vin;
        gp.pInputAssemblyState = &ia; gp.pViewportState = &vp; gp.pRasterizationState = &rs;
        gp.pMultisampleState = &ms; gp.pColorBlendState = &cb; gp.pDynamicState = &ds;
        gp.pDepthStencilState = &zs;
        gp.layout = layout; gp.renderPass = pass;
        VkPipeline made{};
        if (vkCreateGraphicsPipelines(dev, VK_NULL_HANDLE, 1, &gp, nullptr, &made) != VK_SUCCESS) return VK_NULL_HANDLE;
        return made;
    }

    bool image(Image &t, VkFormat format, uint32_t w, uint32_t h, VkImageUsageFlags usage, VkImageAspectFlags aspect) {
        D(vkCreateImage); D(vkGetImageMemoryRequirements); D(vkAllocateMemory);
        D(vkBindImageMemory); D(vkCreateImageView);
        t.w = w; t.h = h;
        VkImageCreateInfo ci{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        ci.imageType = VK_IMAGE_TYPE_2D; ci.format = format;
        ci.extent = {w, h, 1}; ci.mipLevels = ci.arrayLayers = 1;
        ci.samples = VK_SAMPLE_COUNT_1_BIT; ci.usage = usage;
        if (vkCreateImage(dev, &ci, nullptr, &t.image) != VK_SUCCESS) return false;
        VkMemoryRequirements req{};
        vkGetImageMemoryRequirements(dev, t.image, &req);
        VkMemoryAllocateInfo ai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        ai.allocationSize = req.size;
        ai.memoryTypeIndex = memoryType(req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        if (vkAllocateMemory(dev, &ai, nullptr, &t.mem) != VK_SUCCESS ||
            vkBindImageMemory(dev, t.image, t.mem, 0) != VK_SUCCESS) return false;
        VkImageViewCreateInfo vi{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
        vi.image = t.image; vi.viewType = VK_IMAGE_VIEW_TYPE_2D; vi.format = format;
        vi.subresourceRange = {aspect, 0, 1, 0, 1};
        return vkCreateImageView(dev, &vi, nullptr, &t.view) == VK_SUCCESS;
    }

    bool describe(Image &t, uint32_t wrap, VkImageLayout inLayout) {
        D(vkAllocateDescriptorSets); D(vkUpdateDescriptorSets);
        VkDescriptorSetAllocateInfo di{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
        di.descriptorPool = pool; di.descriptorSetCount = 1; di.pSetLayouts = &setLayout;
        if (vkAllocateDescriptorSets(dev, &di, &t.set) != VK_SUCCESS) return false;
        VkDescriptorImageInfo info{samplers[wrap], t.view, inLayout};
        VkWriteDescriptorSet wr{VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET};
        wr.dstSet = t.set; wr.descriptorCount = 1;
        wr.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER; wr.pImageInfo = &info;
        vkUpdateDescriptorSets(dev, 1, &wr, 0, nullptr);
        return true;
    }

    static uint32_t fbp(const gs::Batch &b) { return b.state[6] & 0x1FF; }

    // Satu gambar 640x448 per alamat FRAME. Lebar FBW lain belum ditiru.
    bool makeTargets() {
        D(vkCreateFramebuffer);
        for (const auto &b : batches) {
            bool found = false;
            for (const auto &t : targets) found = found || t.fbp == fbp(b);
            if (found) continue;
            if (targets.size() >= 16) return false;
            targets.push_back({fbp(b), {}, {}, {}});
            Target &t = targets.back();
            if (!image(t.color, VK_FORMAT_R8G8B8A8_UNORM, 640, 448, VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT |
                       VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT,
                       VK_IMAGE_ASPECT_COLOR_BIT) ||
                !image(t.z, VK_FORMAT_D32_SFLOAT, 640, 448, VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT |
                       VK_IMAGE_USAGE_TRANSFER_DST_BIT, VK_IMAGE_ASPECT_DEPTH_BIT) ||
                !describe(t.color, 3, VK_IMAGE_LAYOUT_GENERAL)) return false;
            const VkImageView both[2] = {t.color.view, t.z.view};
            VkFramebufferCreateInfo fi{VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO};
            fi.renderPass = pass; fi.attachmentCount = 2; fi.pAttachments = both;
            fi.width = 640; fi.height = 448; fi.layers = 1;
            if (vkCreateFramebuffer(dev, &fi, nullptr, &t.fb) != VK_SUCCESS) return false;
        }
        return true;
    }

    bool init(const VkPhysicalDeviceMemoryProperties &props, VkFormat format,
              const std::vector<VkImage> &images, const gs::Assembler &scene, const gs::Memory &m) {
        memory = props;
        if (!samplersAndPool()) return false;
        D(vkCreateRenderPass);
        D(vkCreatePipelineLayout);
        batches = scene.batches;
        screen = images;

        VkAttachmentDescription att{};
        att.format = VK_FORMAT_R8G8B8A8_UNORM; att.samples = VK_SAMPLE_COUNT_1_BIT;
        att.loadOp = VK_ATTACHMENT_LOAD_OP_LOAD; att.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        att.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        att.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        att.initialLayout = att.finalLayout = VK_IMAGE_LAYOUT_GENERAL;
        VkAttachmentReference ref{0, VK_IMAGE_LAYOUT_GENERAL};
        VkAttachmentDescription atts[2] = {att, att};
        atts[1].format = VK_FORMAT_D32_SFLOAT;
                VkAttachmentReference zref{1, VK_IMAGE_LAYOUT_GENERAL};
        VkSubpassDescription sub{};
        sub.colorAttachmentCount = 1; sub.pColorAttachments = &ref;
        sub.pDepthStencilAttachment = &zref;
        VkRenderPassCreateInfo rp{VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO};
        rp.attachmentCount = 2; rp.pAttachments = atts;
        rp.subpassCount = 1; rp.pSubpasses = &sub;
        if (vkCreateRenderPass(dev, &rp, nullptr, &pass) != VK_SUCCESS) return false;

        static const uint32_t vs[] = {
#include "gs.vert.inc"
        };
        static const uint32_t fs[] = {
#include "gs.frag.inc"
        };
        vsm = shader(vs, sizeof(vs));
        fsm = shader(fs, sizeof(fs));
        VkPushConstantRange range{VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(Push)};
        VkPipelineLayoutCreateInfo li{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
        li.pushConstantRangeCount = 1; li.pPushConstantRanges = &range;
        li.setLayoutCount = 1; li.pSetLayouts = &setLayout;
        if (vkCreatePipelineLayout(dev, &li, nullptr, &layout) != VK_SUCCESS) return false;
        if (!prepare(scene, m)) return false;
        for (const auto &bt : batches) {
            const uint32_t key = pipelineKey(bt.state);
            if (!pipes.count(key) && !(pipes[key] = makePipeline(key))) return false;
        }

        return true;
    }

    uint32_t memoryType(uint32_t bitsAllowed, VkMemoryPropertyFlags want) const {
        for (uint32_t i = 0; i < memory.memoryTypeCount; ++i)
            if ((bitsAllowed >> i & 1) && (memory.memoryTypes[i].propertyFlags & want) == want) return i;
        return 0;
    }

    bool buffer(Buffer &out, const void *data, size_t bytes, VkBufferUsageFlags usage) {
        D(vkCreateBuffer); D(vkGetBufferMemoryRequirements); D(vkAllocateMemory);
        D(vkBindBufferMemory); D(vkMapMemory); D(vkUnmapMemory);
        VkBufferCreateInfo bi{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
        bi.size = bytes; bi.usage = usage;
        if (vkCreateBuffer(dev, &bi, nullptr, &out.buf) != VK_SUCCESS) return false;
        VkMemoryRequirements req{};
        vkGetBufferMemoryRequirements(dev, out.buf, &req);
        VkMemoryAllocateInfo ai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        ai.allocationSize = req.size;
        ai.memoryTypeIndex = memoryType(req.memoryTypeBits,
            VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
        void *map = nullptr;
        if (vkAllocateMemory(dev, &ai, nullptr, &out.mem) != VK_SUCCESS ||
            vkBindBufferMemory(dev, out.buf, out.mem, 0) != VK_SUCCESS ||
            vkMapMemory(dev, out.mem, 0, VK_WHOLE_SIZE, 0, &map) != VK_SUCCESS) return false;
        std::memcpy(map, data, bytes);
        vkUnmapMemory(dev, out.mem);
        return true;
    }

    bool texture(uint32_t w, uint32_t h, const std::vector<uint32_t> &pixels, uint32_t wrap) {
        textures.emplace_back();
        Image &t = textures.back();
        t.w = w; t.h = h;
        if (!buffer(t.staging, pixels.data(), pixels.size() * 4, VK_BUFFER_USAGE_TRANSFER_SRC_BIT)) return false;
        return image(t, VK_FORMAT_R8G8B8A8_UNORM, w, h, VK_IMAGE_USAGE_SAMPLED_BIT |
                     VK_IMAGE_USAGE_TRANSFER_DST_BIT, VK_IMAGE_ASPECT_COLOR_BIT) &&
               describe(t, wrap, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
    }

    // Decode tekstur tiap batch dan siapkan vertex. Indeks 0 = abu-abu netral.
    bool prepare(const gs::Assembler &scene, const gs::Memory &m) {
        if (!makeTargets() || !texture(1, 1, {0xFF808080u}, 0)) return false;
        std::map<std::array<uint64_t, 3>, uint32_t> cache;
        std::vector<Point> points;
        for (const auto &b : batches) {
            const uint64_t attr = b.state[0], tx = b.state[1], wm = b.state[2], ta = b.state[8];
            gs::TextureInfo info{};
            info.bp = tx & 0x3FFF; info.bw = (tx >> 14) & 63; info.psm = (tx >> 20) & 63;
            info.width = 1u << std::min<uint32_t>((tx >> 26) & 15, 10);
            info.height = 1u << std::min<uint32_t>((tx >> 30) & 15, 10);
            info.cbp = (tx >> 37) & 0x3FFF; info.cpsm = (tx >> 51) & 15;
            info.ta0 = ta & 0xFF; info.aem = (ta >> 15) & 1; info.ta1 = (ta >> 32) & 0xFF;
            const bool mapped = (attr & 16) && gs::bits(info.psm);
            uint32_t index = 0;
            const Target *source = nullptr;
            for (const auto &t : targets)
                if (mapped && info.bp == t.fbp * 32 && t.fbp != fbp(b)) source = &t;
            if (mapped && !source) {
                const uint32_t wrap = ((wm & 3) ? 1 : 0) | (((wm >> 2) & 3) ? 2 : 0);
                const std::array<uint64_t, 3> key{tx, ta, wrap};
                auto it = cache.find(key);
                if (it != cache.end()) index = it->second;
                else {
                    if (textures.size() >= 64) return false;
                    index = cache[key] = textures.size();
                    if (!texture(info.width, info.height, gs::decode(m, info), wrap)) return false;
                }
            }
            used.push_back(source ? source->color.set : textures[index].set);
            const bool decal = mapped && ((tx >> 35) & 3) == 1;
            for (uint32_t i = b.first; i < b.first + b.count; ++i) {
                const gs::Vertex &v = scene.out[i];
                Point p{v.x, v.y, float(v.z / 4294967296.0), decal ? (v.rgba & 0xFF000000u) | 0x808080u : v.rgba, v.s, v.t, v.q};
                if (!mapped || (attr & 256)) {  // FST: koordinat UV dalam 1/16 texel
                    p.s = v.u / 16.0f / info.width; p.t = v.v / 16.0f / info.height; p.q = 1.0f;
                }
                if (source) { p.s *= info.width / 640.0f; p.t *= info.height / 448.0f; }
                points.push_back(p);
            }
        }
        Buffer out;
        const bool ok = buffer(out, points.data(), points.size() * sizeof(Point), VK_BUFFER_USAGE_VERTEX_BUFFER_BIT);
        vbo = out.buf; mem = out.mem;
        return ok;
    }

    bool samplersAndPool() {
        D(vkCreateSampler); D(vkCreateDescriptorSetLayout); D(vkCreateDescriptorPool);
        for (uint32_t i = 0; i < 4; ++i) {
            VkSamplerCreateInfo si{VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
            si.addressModeU = (i & 1) ? VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE : VK_SAMPLER_ADDRESS_MODE_REPEAT;
            si.addressModeV = (i & 2) ? VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE : VK_SAMPLER_ADDRESS_MODE_REPEAT;
            si.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
            if (vkCreateSampler(dev, &si, nullptr, &samplers[i]) != VK_SUCCESS) return false;
        }
        VkDescriptorSetLayoutBinding lb{0, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_FRAGMENT_BIT};
        VkDescriptorSetLayoutCreateInfo lc{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
        lc.bindingCount = 1; lc.pBindings = &lb;
        if (vkCreateDescriptorSetLayout(dev, &lc, nullptr, &setLayout) != VK_SUCCESS) return false;
        VkDescriptorPoolSize ps{VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 64};
        VkDescriptorPoolCreateInfo pc{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
        pc.maxSets = 64; pc.poolSizeCount = 1; pc.pPoolSizes = &ps;
        return vkCreateDescriptorPool(dev, &pc, nullptr, &pool) == VK_SUCCESS;
    }

    void upload(VkCommandBuffer cmd) {
        D(vkCmdPipelineBarrier); D(vkCmdCopyBufferToImage);
        for (Image &t : textures) {
            if (t.uploaded) continue;
            VkImageMemoryBarrier b{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
            b.image = t.image; b.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
            b.srcQueueFamilyIndex = b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
            b.newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
            b.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
            vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                                 0, 0, nullptr, 0, nullptr, 1, &b);
            VkBufferImageCopy copy{};
            copy.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
            copy.imageExtent = {t.w, t.h, 1};
            vkCmdCopyBufferToImage(cmd, t.staging.buf, t.image, b.newLayout, 1, &copy);
            b.oldLayout = b.newLayout; b.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
            b.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT; b.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
            vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                                 0, 0, nullptr, 0, nullptr, 1, &b);
            t.uploaded = true;
        }
    }

    void record(VkCommandBuffer cmd, uint32_t img) {
        D(vkCmdBeginRenderPass); D(vkCmdEndRenderPass); D(vkCmdBlitImage); D(vkCmdBindPipeline);
        D(vkCmdBindVertexBuffers); D(vkCmdBindDescriptorSets);
        D(vkCmdPushConstants); D(vkCmdSetBlendConstants);
        upload(cmd); D(vkCmdSetViewport); D(vkCmdSetScissor); D(vkCmdDraw);
        clearTargets(cmd);
        uint32_t current = ~0u;
        VkDeviceSize zero = 0;
        for (size_t i = 0; i < batches.size(); ++i) {
            const gs::Batch &b = batches[i];
            if (fbp(b) != current) {
                if (current != ~0u) vkCmdEndRenderPass(cmd);
                current = fbp(b);
                barrier(cmd);
                VkRenderPassBeginInfo bi{VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO};
                bi.renderPass = pass; bi.renderArea.extent = {640, 448};
                for (const auto &t : targets) if (t.fbp == current) bi.framebuffer = t.fb;
                vkCmdBeginRenderPass(cmd, &bi, VK_SUBPASS_CONTENTS_INLINE);
                VkViewport v{0, 0, 640, 448, 0, 1};
                vkCmdSetViewport(cmd, 0, 1, &v);
                vkCmdBindVertexBuffers(cmd, 0, 1, &vbo, &zero);
            }
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, layout, 0, 1,
                                    &used[i], 0, nullptr);
            vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipes[pipelineKey(b.state)]);
            const uint64_t alpha = b.state[4], test = b.state[5];
            const float constants[4] = {0, 0, 0, std::min(((alpha >> 32) & 0xFF) / 128.0f, 1.0f)};
            vkCmdSetBlendConstants(cmd, constants);
            // AFAIL selain KEEP belum ditiru: alpha test dilewati.
            const bool at = (test & 1) && ((test >> 12) & 3) == 0;
            const Push push{int32_t((b.state[1] >> 34) & 1 || !(b.state[0] & 16)),
                            at ? int32_t((test >> 1) & 7) : 1, float((test >> 4) & 0xFF)};
            vkCmdPushConstants(cmd, layout, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(push), &push);
            const uint64_t s = b.state[3];
            const uint32_t l = std::min<uint32_t>(s & 0x7FF, 639), r = std::min<uint32_t>((s >> 16) & 0x7FF, 639);
            const uint32_t t = std::min<uint32_t>((s >> 32) & 0x7FF, 447), u = std::min<uint32_t>((s >> 48) & 0x7FF, 447);
            VkRect2D sc{{int32_t(l), int32_t(t)}, {r >= l ? r - l + 1 : 0, u >= t ? u - t + 1 : 0}};
            vkCmdSetScissor(cmd, 0, 1, &sc);
            vkCmdDraw(cmd, b.count, 1, b.first, 0);
        }
        if (current != ~0u) vkCmdEndRenderPass(cmd);
        barrier(cmd);
        for (const auto &t : targets) {
            if (t.fbp != display) continue;
            layoutTo(cmd, screen[img], VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_UNDEFINED,
                     VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
            VkImageBlit blit{};
            blit.srcSubresource = blit.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
            blit.srcOffsets[1] = {640, 448, 1};
            blit.dstOffsets[1] = {int32_t(size.width), int32_t(size.height), 1};
            vkCmdBlitImage(cmd, t.color.image, VK_IMAGE_LAYOUT_GENERAL, screen[img],
                           VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &blit, VK_FILTER_LINEAR);
            layoutTo(cmd, screen[img], VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                     VK_IMAGE_LAYOUT_PRESENT_SRC_KHR);
        }
    }

    void layoutTo(VkCommandBuffer cmd, VkImage img, VkImageAspectFlags aspect, VkImageLayout from, VkImageLayout to) {
        D(vkCmdPipelineBarrier);
        VkImageMemoryBarrier b{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
        b.image = img; b.subresourceRange = {aspect, 0, 1, 0, 1};
        b.oldLayout = from; b.newLayout = to;
        b.srcQueueFamilyIndex = b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        b.srcAccessMask = VK_ACCESS_MEMORY_WRITE_BIT;
        b.dstAccessMask = VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT;
        vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,
                             0, 0, nullptr, 0, nullptr, 1, &b);
    }

    void barrier(VkCommandBuffer cmd) {
        D(vkCmdPipelineBarrier);
        VkMemoryBarrier b{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
        b.srcAccessMask = VK_ACCESS_MEMORY_WRITE_BIT;
        b.dstAccessMask = VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT;
        vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,
                             0, 1, &b, 0, nullptr, 0, nullptr);
    }

    void clearTargets(VkCommandBuffer cmd) {
        if (cleared) return;
        D(vkCmdClearColorImage); D(vkCmdClearDepthStencilImage);
        const VkClearColorValue black{};
        const VkClearDepthStencilValue far{0.0f, 0};
        for (const auto &t : targets) {
            layoutTo(cmd, t.color.image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL);
            layoutTo(cmd, t.z.image, VK_IMAGE_ASPECT_DEPTH_BIT, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL);
            VkImageSubresourceRange c{VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1}, d{VK_IMAGE_ASPECT_DEPTH_BIT, 0, 1, 0, 1};
            vkCmdClearColorImage(cmd, t.color.image, VK_IMAGE_LAYOUT_GENERAL, &black, 1, &c);
            vkCmdClearDepthStencilImage(cmd, t.z.image, VK_IMAGE_LAYOUT_GENERAL, &far, 1, &d);
        }
        cleared = true;
    }

    void destroy() {
        D(vkDestroyShaderModule); D(vkDestroyBuffer); D(vkFreeMemory); D(vkDestroyPipeline); D(vkDestroyPipelineLayout);
        D(vkDestroyFramebuffer); D(vkDestroyImageView); D(vkDestroyRenderPass);
        D(vkDestroyImage); D(vkDestroySampler); D(vkDestroyDescriptorPool); D(vkDestroyDescriptorSetLayout);
        auto drop = [&](Image &t) {
            if (t.view) vkDestroyImageView(dev, t.view, nullptr);
            if (t.image) vkDestroyImage(dev, t.image, nullptr);
            if (t.mem) vkFreeMemory(dev, t.mem, nullptr);
            if (t.staging.buf) vkDestroyBuffer(dev, t.staging.buf, nullptr);
            if (t.staging.mem) vkFreeMemory(dev, t.staging.mem, nullptr);
        };
        for (auto &t : textures) drop(t);
        for (auto &t : targets) {
            if (t.fb) vkDestroyFramebuffer(dev, t.fb, nullptr);
            drop(t.color); drop(t.z);
        }
        for (auto s : samplers) if (s) vkDestroySampler(dev, s, nullptr);
        if (pool) vkDestroyDescriptorPool(dev, pool, nullptr);
        if (setLayout) vkDestroyDescriptorSetLayout(dev, setLayout, nullptr);
        if (vbo) vkDestroyBuffer(dev, vbo, nullptr);
        if (mem) vkFreeMemory(dev, mem, nullptr);
        for (auto &p : pipes) if (p.second) vkDestroyPipeline(dev, p.second, nullptr);
        if (vsm) vkDestroyShaderModule(dev, vsm, nullptr);
        if (fsm) vkDestroyShaderModule(dev, fsm, nullptr);
        if (layout) vkDestroyPipelineLayout(dev, layout, nullptr);
        if (pass) vkDestroyRenderPass(dev, pass, nullptr);
    }
};
#undef D
