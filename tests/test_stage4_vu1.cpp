#include "vu1/vu1_golden.h"
#include "vu1/vu1_skin.h"

#include <cassert>
#include <cmath>
#include <cstdio>

using hl::vu1::math::Mat4;
using hl::vu1::math::Vec4;

int main()
{
    // 1. Identity + translation matrix transform
    Mat4 m{};
    m.row[0] = {1, 0, 0, 0};
    m.row[1] = {0, 1, 0, 0};
    m.row[2] = {0, 0, 1, 0};
    m.row[3] = {10, -5, 2, 1};

    const Vec4 in[2] = {{1, 2, 3, 1}, {-4, 5, 0, 1}};
    Vec4 out[2]{};
    hl::vu1::math::transformBatch(in, out, 2, m);

    const Vec4 expected[2] = {{11, -3, 5, 1}, {6, 0, 2, 1}};
    auto r1 = hl::vu1::golden::compareVec4Buffer(expected, out, 2, 1e-5f);
    assert(r1.ok && r1.mismatchCount == 0);

    // 2. Dual-bone skinning (50/50 blend between translation X=+10 and X=+20 -> X=+15)
    Mat4 pal[2]{};
    pal[0].row[0] = {1, 0, 0, 0}; pal[0].row[1] = {0, 1, 0, 0}; pal[0].row[2] = {0, 0, 1, 0}; pal[0].row[3] = {10, 0, 0, 1};
    pal[1].row[0] = {1, 0, 0, 0}; pal[1].row[1] = {0, 1, 0, 0}; pal[1].row[2] = {0, 0, 1, 0}; pal[1].row[3] = {20, 0, 0, 1};
    const uint8_t bA[1] = {0}, bB[1] = {1};
    const float wA[1] = {0.5f};
    const Vec4 pIn[1] = {{0, 1, 2, 1}};
    Vec4 pOut[1]{};
    hl::vu1::math::skin2BoneBatch(pIn, bA, bB, wA, pal, 2, pOut, 1);
    const Vec4 pExp[1] = {{15, 1, 2, 1}};
    auto r2 = hl::vu1::golden::compareVec4Buffer(pExp, pOut, 1, 1e-5f);
    assert(r2.ok);

    // 3. GS XYZF 12.4 fixed-point conversion with perspective divide
    const auto g = hl::vu1::math::clipToGsXyzf(Vec4{2.0f, -2.0f, 4.0f, 2.0f}, 2048.0f, 2048.0f, 256.0f, 224.0f, 1000.0f, 128.0f, false);
    assert(g.x_fp4 == static_cast<uint16_t>(2304 * 16));
    assert(g.y_fp4 == static_cast<uint16_t>(1824 * 16));
    assert(g.z == 2000u && g.fog == 128u && !g.adc);

    // 4. Golden comparator catches intentional mismatch accurately
    Vec4 bad[2] = {expected[0], expected[1]};
    bad[1].y += 0.25f;
    auto r3 = hl::vu1::golden::compareVec4Buffer(expected, bad, 2, 1e-4f);
    assert(!r3.ok && r3.firstMismatchIndex == 1 && r3.component == 'y' && r3.mismatchCount == 1);
    assert(std::fabs(r3.maxAbsDelta - 0.25f) < 1e-5f);

    std::puts("STAGE4_VU1_TESTS_PASSED");
    return 0;
}
