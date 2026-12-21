#include "vu1/vu1_skin.h"

#include <algorithm>
#include <cmath>

namespace hl::vu1::math
{
    Vec4 mulVec4Mat4(const Vec4 &v, const Mat4 &m)
    {
        Vec4 out{};
        out.x = v.x * m.row[0].x + v.y * m.row[1].x + v.z * m.row[2].x + v.w * m.row[3].x;
        out.y = v.x * m.row[0].y + v.y * m.row[1].y + v.z * m.row[2].y + v.w * m.row[3].y;
        out.z = v.x * m.row[0].z + v.y * m.row[1].z + v.z * m.row[2].z + v.w * m.row[3].z;
        out.w = v.x * m.row[0].w + v.y * m.row[1].w + v.z * m.row[2].w + v.w * m.row[3].w;
        return out;
    }

    void transformBatch(const Vec4 *inPos, Vec4 *outClip, size_t count, const Mat4 &mvp)
    {
        if (inPos == nullptr || outClip == nullptr)
            return;
        for (size_t i = 0; i < count; ++i)
        {
            outClip[i] = mulVec4Mat4(inPos[i], mvp);
        }
    }

    void skin2BoneBatch(const Vec4 *inPos,
                        const uint8_t *boneA, const uint8_t *boneB,
                        const float *weightA,
                        const Mat4 *palette, size_t paletteCount,
                        Vec4 *outPos, size_t count)
    {
        if (!inPos || !boneA || !boneB || !weightA || !palette || !outPos || paletteCount == 0)
            return;
        for (size_t i = 0; i < count; ++i)
        {
            const size_t ia = std::min<size_t>(boneA[i], paletteCount - 1);
            const size_t ib = std::min<size_t>(boneB[i], paletteCount - 1);
            const float wa = weightA[i];
            const float wb = 1.0f - wa;
            const Vec4 a = mulVec4Mat4(inPos[i], palette[ia]);
            const Vec4 b = mulVec4Mat4(inPos[i], palette[ib]);
            outPos[i] = Vec4{
                a.x * wa + b.x * wb,
                a.y * wa + b.y * wb,
                a.z * wa + b.z * wb,
                1.0f,
            };
        }
    }

    GsXyzf clipToGsXyzf(const Vec4 &clip, float offsetX, float offsetY, float scaleX, float scaleY, float scaleZ, float fog, bool adc)
    {
        const float invW = (std::fabs(clip.w) > 1e-12f) ? (1.0f / clip.w) : 0.0f;
        const float sx = offsetX + clip.x * invW * scaleX;
        const float sy = offsetY + clip.y * invW * scaleY;
        const float sz = clip.z * invW * scaleZ;

        GsXyzf out{};
        out.x_fp4 = static_cast<uint16_t>(std::clamp(std::lrint(sx * 16.0f), 0L, 65535L));
        out.y_fp4 = static_cast<uint16_t>(std::clamp(std::lrint(sy * 16.0f), 0L, 65535L));
        out.z = static_cast<uint32_t>(std::clamp(std::llround(sz), 0LL, 0x00FFFFFFLL));
        out.fog = static_cast<uint8_t>(std::clamp(std::lrint(fog), 0L, 255L));
        out.adc = adc;
        return out;
    }
} // namespace hl::vu1::math
