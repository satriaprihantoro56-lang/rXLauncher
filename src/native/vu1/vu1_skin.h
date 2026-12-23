#pragma once

#include <cstddef>
#include <cstdint>

namespace hl::vu1::math
{
    struct Vec4
    {
        float x = 0.0f;
        float y = 0.0f;
        float z = 0.0f;
        float w = 1.0f;
    };

    // Row-vector 4x4 matrix matching PS2 VU1 vf[r] * M convention (MULAx/MADDAy/MADDAz/MADDw).
    struct Mat4
    {
        Vec4 row[4];
    };

    struct GsXyzf
    {
        uint16_t x_fp4 = 0;
        uint16_t y_fp4 = 0;
        uint32_t z = 0;
        uint8_t fog = 0;
        bool adc = false;
    };

    Vec4 mulVec4Mat4(const Vec4 &v, const Mat4 &m);

    // Transforms a vertex array through a view-projection matrix into clip space.
    void transformBatch(const Vec4 *inPos, Vec4 *outClip, size_t count, const Mat4 &mvp);

    // Transforms vertices with 2-bone linear blend skinning (weights expected to sum to ~1.0).
    void skin2BoneBatch(const Vec4 *inPos,
                        const uint8_t *boneA, const uint8_t *boneB,
                        const float *weightA,
                        const Mat4 *palette, size_t paletteCount,
                        Vec4 *outPos, size_t count);

    // Converts clip-space vertex to PS2 GS 12.4 fixed-point XYZF (after perspective divide).
    GsXyzf clipToGsXyzf(const Vec4 &clip, float offsetX, float offsetY, float scaleX, float scaleY, float scaleZ, float fog, bool adc);
} // namespace hl::vu1::math
