// Jembatan thread game ke thread render: paket GIF masuk, frame utuh keluar.
#pragma once
#include <map>
#include <memory>
#include <mutex>
#include <utility>
#include "Gif.h"
#include "Texture.h"

namespace gs {
using Pixels = std::shared_ptr<const std::vector<uint32_t>>;
struct Frame {
    std::vector<Vertex> vertices;
    std::vector<Batch> batches;
    std::vector<Pixels> textures;  // satu per batch, kosong bila tanpa tekstur
};

// Objek besar (memori GS 4 MB): alokasikan di heap.
struct Link {
    Assembler draw;
    Memory memory;
    Gif gif{draw, memory};
    std::map<std::pair<uint64_t, uint64_t>, Pixels> cache;
    std::vector<Pixels> textures;
    std::mutex lock;
    Frame ready;
    bool fresh = false;

    // Tekstur di-decode saat batch dibuat, sebelum upload berikutnya menimpanya.
    Pixels texture(const State &s) {
        const uint64_t tx = s[1], ta = s[8];
        TextureInfo i{};
        i.bp = tx & 0x3FFF; i.bw = (tx >> 14) & 63; i.psm = (tx >> 20) & 63;
        i.width = 1u << std::min<uint32_t>((tx >> 26) & 15, 10);
        i.height = 1u << std::min<uint32_t>((tx >> 30) & 15, 10);
        i.cbp = (tx >> 37) & 0x3FFF; i.cpsm = (tx >> 51) & 15;
        i.ta0 = ta & 0xFF; i.aem = (ta >> 15) & 1; i.ta1 = (ta >> 32) & 0xFF;
        if (!(s[0] & 16) || !bits(i.psm)) return {};
        Pixels &p = cache[{tx, ta}];
        if (!p) p = std::make_shared<const std::vector<uint32_t>>(decode(memory, i));
        return p;
    }

    void feed(const uint8_t *data, size_t qwords) {
        for (size_t n = 0; n < qwords; ++n, data += 16) {
            const bool image = gif.left && gif.format >= 2;
            gif.feed(data, 1);
            if (image) cache.clear();
            while (textures.size() < draw.batches.size())
                textures.push_back(texture(draw.batches[textures.size()].state));
        }
    }

    void vsync() {
        std::lock_guard<std::mutex> guard(lock);
        ready.vertices.swap(draw.out);
        ready.batches.swap(draw.batches);
        ready.textures.swap(textures);
        textures.clear();
        draw.clear();
        fresh = true;
    }

    bool take(Frame &out) {
        std::lock_guard<std::mutex> guard(lock);
        if (!fresh) return false;
        std::swap(out, ready);
        fresh = false;
        return true;
    }
};
} // namespace gs
