#include "../app/src/main/cpp/Link.h"
#include <cassert>
#include <cstdio>
int main() {
    auto l = std::make_unique<gs::Link>();
    std::vector<uint64_t> d;
    auto ad = [&](uint64_t v, uint64_t r) { d.push_back(v); d.push_back(r); };
    ad(5 | 1ull << 60, 0xE);
    ad(639ull << 16 | 447ull << 48, 0x40);
    ad(6 | 16 | 256, 0x00);
    ad(0x2800ull | 1ull << 14 | 3ull << 26 | 3ull << 30, 0x06);
    ad(0, 0x05); ad(160 | 160ull << 16, 0x05);
    l->feed(reinterpret_cast<const uint8_t *>(d.data()), d.size() / 2);
    gs::Frame f;
    assert(!l->take(f));
    l->vsync();
    assert(l->take(f) && f.batches.size() == 1 && f.vertices.size() == 6);
    assert(f.textures.size() == 1 && f.textures[0] && f.textures[0]->size() == 64);
    assert(!l->take(f));
    std::puts("OK");
}
