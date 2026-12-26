#include "../app/src/main/cpp/Gif.h"
#include <cassert>
#include <cstdio>
#include <vector>
int main() {
    gs::Assembler a;
    gs::Memory m;
    gs::Gif g{a, m};
    std::vector<uint64_t> d;
    auto qw = [&](uint64_t lo, uint64_t hi) { d.push_back(lo); d.push_back(hi); };
    qw(4 | 1ull << 60, 0xE);  // A+D: atur upload CT32 2x2
    qw(uint64_t(0x2800) << 32 | 1ull << 48, 0x50); qw(0, 0x51); qw(2 | 2ull << 32, 0x52); qw(0, 0x53);
    qw(1 | 2ull << 58, 0); qw(0x2222222211111111ull, 0x4444444433333333ull);
    qw(1 | 1ull << 60, 0xE); qw(639ull << 16 | 447ull << 48, 0x40);
    qw(2 | 1ull << 46 | 6ull << 47 | 1ull << 60, 0x5);  // sprite, XYZ2
    qw(0, 0); qw(160 | uint64_t(160) << 32, 0);
    g.feed(reinterpret_cast<const uint8_t *>(d.data()), 3);  // terpotong
    g.feed(reinterpret_cast<const uint8_t *>(d.data() + 6), d.size() / 2 - 3);
    assert(m.read(gs::CT32, 0x2800, 1, 1, 1) == 0x44444444);
    assert(a.out.size() == 6 && a.out[5].x == 10.0f);
    std::puts("OK");
}
