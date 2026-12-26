#include "../app/src/main/cpp/Texture.h"
#include <cstdio>
#include <cstdlib>
#include <set>
#define CHECK(c) do { if (!(c)) { std::printf("GAGAL baris %d: %s\n", __LINE__, #c); std::exit(1); } } while (0)
using namespace gs;

int main() {
    // Satu page harus terisi penuh tanpa alamat ganda.
    struct { uint32_t psm, w, h; } pages[] = {{CT32,64,32},{CT16,64,64},{CT16S,64,64},{T8,128,64},{T4,128,128}};
    for (auto p : pages) {
        std::set<uint32_t> seen;
        for (uint32_t y = 0; y < p.h; ++y)
            for (uint32_t x = 0; x < p.w; ++x) seen.insert(address(p.psm, 0, p.w / 64, x, y));
        CHECK(seen.size() == p.w * p.h && *seen.rbegin() == p.w * p.h - 1);
    }
    // Titik acuan dari tabel column perangkat keras.
    CHECK(address(CT32, 0, 1, 2, 1) == 6);
    CHECK(address(CT16, 0, 1, 8, 1) == 5);
    CHECK(address(T8, 0, 2, 0, 2) == 33);
    CHECK(address(T8, 0, 2, 0, 4) == 96);
    CHECK(address(T4, 0, 2, 0, 2) == 65);
    CHECK(address(T4, 0, 2, 0, 4) == 192);

    // Upload terpotong per 5 byte lalu dibaca lagi.
    for (uint32_t psm : {CT32, CT24, CT16, T8, T4, T8H, T4HL, T4HH}) {
        Memory m;
        const uint32_t w = 64, h = 32, n = bits(psm);
        std::vector<uint8_t> data(w * h * n / 8);
        for (size_t i = 0; i < data.size(); ++i) data[i] = uint8_t(i * 37 + 11);
        Upload up{psm, 64, 2, 0, 0, w, h};
        for (size_t i = 0; i < data.size(); i += 5)
            up.feed(m, data.data() + i, std::min<size_t>(5, data.size() - i));
        for (uint32_t i = 0; i < w * h; ++i) {
            uint32_t want = 0;
            if (n == 4) want = (data[i / 2] >> (i % 2 * 4)) & 15;
            else for (uint32_t b = 0; b < n / 8; ++b) want |= uint32_t(data[i * n / 8 + b]) << (b * 8);
            CHECK(m.read(psm, 64, 2, i % w, i / w) == want);
        }
    }
    // Palet 8-bit: entri 8 tersimpan di posisi 16.
    Memory m;
    m.write(CT32, 100, 1, 0, 1, 0x80112233);
    m.write(T8, 200, 2, 0, 0, 8);
    TextureInfo t{T8, 200, 2, 1, 1};
    t.cbp = 100;
    CHECK(decode(m, t)[0] == 0x80112233);
    std::puts("SEMUA TES LOLOS");
}
