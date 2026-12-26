// Jembatan thread game ke thread render: paket GIF masuk, frame utuh keluar.
#pragma once
#include <list>
#include <memory>
#include <mutex>
#include <unordered_map>
#include "Gif.h"
#include "Texture.h"

namespace gs {
using Pixels = std::shared_ptr<const std::vector<uint32_t>>;
struct Frame {
    std::vector<Vertex> vertices;
    std::vector<Batch> batches;
    std::vector<Pixels> textures;  // satu per batch, kosong bila tanpa tekstur
};

// Cache tekstur LRU. Setelah upload, entri di-decode ulang saat dipakai lagi; bila hasilnya
// sama, pointer lama dipertahankan supaya renderer tidak mengunggah ulang ke GPU.
struct TextureCache {
    struct Key {
        uint64_t tex0, texa;
        bool operator==(const Key &o) const { return tex0 == o.tex0 && texa == o.texa; }
    };
    struct Hash {
        size_t operator()(const Key &k) const { return size_t((k.tex0 * 0x9E3779B97F4A7C15ull) ^ k.texa); }
    };
    struct Entry { Pixels pixels; uint64_t generation; std::list<Key>::iterator age; };
    std::unordered_map<Key, Entry, Hash> entries;
    std::list<Key> order;  // depan = paling baru dipakai
    size_t bytes = 0, limit = 128u << 20;
    uint64_t generation = 0;

    void invalidate() { ++generation; }

    Pixels get(const Key &key, const Memory &memory, const TextureInfo &info) {
        auto it = entries.find(key);
        if (it == entries.end()) {
            order.push_front(key);
            it = entries.emplace(key, Entry{nullptr, 0, order.begin()}).first;
        } else {
            order.splice(order.begin(), order, it->second.age);
        }
        Entry &e = it->second;
        if (!e.pixels || e.generation != generation) {
            std::vector<uint32_t> fresh = decode(memory, info);
            if (!e.pixels || *e.pixels != fresh) {
                if (e.pixels) bytes -= e.pixels->size() * 4;
                bytes += fresh.size() * 4;
                e.pixels = std::make_shared<const std::vector<uint32_t>>(std::move(fresh));
            }
            e.generation = generation;
        }
        Pixels result = e.pixels;
        // Frame yang masih memegang pointer tetap aman setelah entri dibuang.
        while (bytes > limit && order.size() > 1) {
            auto old = entries.find(order.back());
            bytes -= old->second.pixels->size() * 4;
            entries.erase(old);
            order.pop_back();
        }
        return result;
    }
};

// Objek besar (memori GS 4 MB): alokasikan di heap.
struct Link {
    Assembler draw;
    Memory memory;
    Gif gif{draw, memory};
    TextureCache cache;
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
        return cache.get({tx, ta}, memory, i);
    }

    void feed(const uint8_t *data, size_t qwords) {
        for (size_t n = 0; n < qwords; ++n, data += 16) {
            const bool image = gif.left && gif.format >= 2;
            gif.feed(data, 1);
            if (image) cache.invalidate();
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
