#include "../app/src/main/cpp/Gs.h"
#include <cassert>
#include <cstdio>
int main() {
    gs::Assembler a;
    auto xy = [](uint64_t x, uint64_t y) { return (x * 16) | (y * 16) << 16; };
    a.write(0x40, 639ull << 16 | 447ull << 48);
    a.write(0x00, 4);  // triangle strip
    for (auto p : {xy(0, 0), xy(10, 0), xy(0, 10), xy(10, 10)}) a.write(0x05, p);
    assert(a.batches.size() == 1 && a.out.size() == 6);
    a.write(0x00, 6);  // sprite
    a.write(0x05, xy(0, 0)); a.write(0x05, xy(32, 32));
    assert(a.batches.size() == 1 && a.out.size() == 12);
    a.write(0x05, xy(700, 0)); a.write(0x05, xy(800, 32));
    assert(a.culled == 1 && a.out.size() == 12);
    a.barrier();
    a.write(0x05, xy(0, 0)); a.write(0x05, xy(8, 8));
    assert(a.batches.size() == 2);
    a.clear();
    a.write(0x00, 0); a.write(0x01, 0x11); a.write(0x05, xy(5, 5));
    assert(a.out.size() == 6 && a.out[5].x == 6 && a.out[5].y == 6);
    a.write(0x00, 1); a.write(0x05, xy(0, 0)); a.write(0x05, xy(10, 2));  // garis landai
    assert(a.out.size() == 12 && a.out[11].x == 10 && a.out[11].y == 3);
    a.write(0x00, 2);  // line strip curam
    a.write(0x05, xy(0, 0)); a.write(0x05, xy(2, 10)); a.write(0x05, xy(4, 20));
    assert(a.out.size() == 24 && a.out[23].x == 5 && a.out[23].y == 20);
    std::puts("OK");
}
