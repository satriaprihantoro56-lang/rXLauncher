#include "gfx/ui2d/ui2d.h"

#include <cassert>
#include <cmath>
#include <cstdio>

static bool near(float a, float b) { return std::fabs(a - b) < 1e-5f; }

int main()
{
    hl::gfx::ui2d::SpriteBatch batch;
    assert(batch.empty());

    hl::gfx::ui2d::SpriteKey k1{};
    k1.textureKey = 0x1001;
    k1.blendMode = 1;
    k1.textured = true;
    k1.scissor = {0, 0, 512, 448};

    // Two sprites with identical state merge into 1 draw command (12 indices, 8 vertices)
    batch.pushSprite(k1, 10.0f, 20.0f, 110.0f, 70.0f, 0.5f, 0.0f, 0.0f, 1.0f, 1.0f, 0x80FFFFFFu);
    batch.pushPs2Sprite(k1, 200 * 16, 100 * 16, 100 * 16, 20 * 16, 0.25f, 128 * 16, 64 * 16, 0, 0, 128.0f, 64.0f, 0xFFFFFFFFu);

    assert(batch.commands().size() == 1);
    assert(batch.commands()[0].indexCount == 12);
    assert(batch.vertices().size() == 8);
    // Second sprite was reversed (x0 > x1, y0 > y1), verify normalized corners & UVs
    const auto &v4 = batch.vertices()[4];
    const auto &v6 = batch.vertices()[6];
    assert(near(v4.x, 100.0f) && near(v4.y, 20.0f) && near(v4.u, 0.0f) && near(v4.v, 0.0f));
    assert(near(v6.x, 200.0f) && near(v6.y, 100.0f) && near(v6.u, 1.0f) && near(v6.v, 1.0f));

    // Different texture starts a new draw command
    hl::gfx::ui2d::SpriteKey k2 = k1;
    k2.textureKey = 0x2002;
    batch.pushSprite(k2, 0.0f, 0.0f, 64.0f, 64.0f, 0.0f, 0.0f, 0.0f, 1.0f, 1.0f, 0xFFFFFFFFu);
    assert(batch.commands().size() == 2);
    assert(batch.commands()[1].firstIndex == 12 && batch.commands()[1].indexCount == 6);

    // Degenerate zero-area sprite is ignored
    batch.pushSprite(k2, 5.0f, 5.0f, 5.0f, 20.0f, 0.0f, 0.0f, 0.0f, 1.0f, 1.0f, 0xFFFFFFFFu);
    assert(batch.indices().size() == 18);

    batch.clear();
    assert(batch.empty() && batch.vertices().empty() && batch.indices().empty());
    std::puts("STAGE3_UI2D_TESTS_PASSED");
    return 0;
}
