#include "gfx/ui2d/ui2d.h"

#include <algorithm>

namespace hl::gfx::ui2d
{
    void SpriteBatch::clear()
    {
        m_vertices.clear();
        m_indices.clear();
        m_commands.clear();
    }

    void SpriteBatch::pushSprite(const SpriteKey &key,
                                 float x0, float y0, float x1, float y1, float z,
                                 float u0, float v0, float u1, float v1,
                                 uint32_t rgba)
    {
        if (x0 == x1 || y0 == y1)
            return;

        // Normalize corners so winding order is consistent regardless of PS2 flip direction.
        if (x0 > x1)
        {
            std::swap(x0, x1);
            std::swap(u0, u1);
        }
        if (y0 > y1)
        {
            std::swap(y0, y1);
            std::swap(v0, v1);
        }

        const uint32_t base = static_cast<uint32_t>(m_vertices.size());
        m_vertices.push_back(Vertex{x0, y0, z, u0, v0, rgba});
        m_vertices.push_back(Vertex{x1, y0, z, u1, v0, rgba});
        m_vertices.push_back(Vertex{x1, y1, z, u1, v1, rgba});
        m_vertices.push_back(Vertex{x0, y1, z, u0, v1, rgba});

        const uint32_t firstIndex = static_cast<uint32_t>(m_indices.size());
        m_indices.push_back(base + 0);
        m_indices.push_back(base + 1);
        m_indices.push_back(base + 2);
        m_indices.push_back(base + 0);
        m_indices.push_back(base + 2);
        m_indices.push_back(base + 3);

        if (!m_commands.empty() && m_commands.back().key == key)
        {
            m_commands.back().indexCount += 6;
        }
        else
        {
            m_commands.push_back(BatchCmd{key, firstIndex, 6});
        }
    }

    void SpriteBatch::pushPs2Sprite(const SpriteKey &key,
                                    int32_t x0_fp4, int32_t y0_fp4, int32_t x1_fp4, int32_t y1_fp4, float z,
                                    int32_t u0_fp4, int32_t v0_fp4, int32_t u1_fp4, int32_t v1_fp4,
                                    float texW, float texH, uint32_t rgba)
    {
        const float invW = texW > 0.0f ? (1.0f / texW) : 0.0f;
        const float invH = texH > 0.0f ? (1.0f / texH) : 0.0f;
        pushSprite(key,
                   static_cast<float>(x0_fp4) * (1.0f / 16.0f),
                   static_cast<float>(y0_fp4) * (1.0f / 16.0f),
                   static_cast<float>(x1_fp4) * (1.0f / 16.0f),
                   static_cast<float>(y1_fp4) * (1.0f / 16.0f),
                   z,
                   static_cast<float>(u0_fp4) * (1.0f / 16.0f) * invW,
                   static_cast<float>(v0_fp4) * (1.0f / 16.0f) * invH,
                   static_cast<float>(u1_fp4) * (1.0f / 16.0f) * invW,
                   static_cast<float>(v1_fp4) * (1.0f / 16.0f) * invH,
                   rgba);
    }
} // namespace hl::gfx::ui2d
