#pragma once

#include <cstdint>
#include <vector>

namespace hl::gfx::ui2d
{
    struct Vertex
    {
        float x = 0.0f;
        float y = 0.0f;
        float z = 0.0f;
        float u = 0.0f;
        float v = 0.0f;
        uint32_t rgba = 0xFFFFFFFFu;
    };

    struct ScissorRect
    {
        int32_t x0 = 0;
        int32_t y0 = 0;
        int32_t x1 = 512;
        int32_t y1 = 448;
    };

    struct SpriteKey
    {
        uint64_t textureKey = 0;
        uint8_t blendMode = 0; // 0 = opaque, 1 = standard alpha, 2 = additive
        bool textured = true;
        ScissorRect scissor{};

        bool operator==(const SpriteKey &o) const
        {
            return textureKey == o.textureKey && blendMode == o.blendMode && textured == o.textured &&
                   scissor.x0 == o.scissor.x0 && scissor.y0 == o.scissor.y0 &&
                   scissor.x1 == o.scissor.x1 && scissor.y1 == o.scissor.y1;
        }
    };

    struct BatchCmd
    {
        SpriteKey key{};
        uint32_t firstIndex = 0;
        uint32_t indexCount = 0;
    };

    // Converts PS2 SPRITE (prim type 6) two-corner rectangles into indexed triangle lists for Vulkan/GLES.
    class SpriteBatch
    {
    public:
        void clear();
        void pushSprite(const SpriteKey &key,
                        float x0, float y0, float x1, float y1, float z,
                        float u0, float v0, float u1, float v1,
                        uint32_t rgba);
        // Helper for PS2 12.4 fixed-point XYZ coordinates and FST (12.4) texels normalized by texture size.
        void pushPs2Sprite(const SpriteKey &key,
                           int32_t x0_fp4, int32_t y0_fp4, int32_t x1_fp4, int32_t y1_fp4, float z,
                           int32_t u0_fp4, int32_t v0_fp4, int32_t u1_fp4, int32_t v1_fp4,
                           float texW, float texH, uint32_t rgba);

        const std::vector<Vertex> &vertices() const { return m_vertices; }
        const std::vector<uint32_t> &indices() const { return m_indices; }
        const std::vector<BatchCmd> &commands() const { return m_commands; }
        bool empty() const { return m_commands.empty(); }

    private:
        std::vector<Vertex> m_vertices;
        std::vector<uint32_t> m_indices;
        std::vector<BatchCmd> m_commands;
    };
} // namespace hl::gfx::ui2d
