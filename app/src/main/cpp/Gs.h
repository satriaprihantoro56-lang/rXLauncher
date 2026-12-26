// Register GS menjadi daftar segitiga per batch. Titik dan garis jadi quad selebar 1 piksel.
#pragma once
#include <algorithm>
#include <array>
#include <cstdint>
#include <cstring>
#include <vector>

namespace gs {
struct Vertex { float x, y; uint32_t z; float s, t, q; uint16_t u, v; uint32_t rgba; uint8_t fog; };
// attr, tex0, clamp, scissor, alpha, test, frame, zbuf, texa, fogcol
using State = std::array<uint64_t, 10>;
struct Batch { State state; uint32_t first, count; };

struct Assembler {
    uint64_t reg[128] = {};
    std::vector<Vertex> out;
    std::vector<Batch> batches;
    uint32_t culled = 0;
    Vertex q[3] = {};
    int n = 0;
    bool split = true;

    Assembler() { reg[0x1A] = 1; }
    void barrier() { split = true; }  // panggil setelah upload tekstur
    void clear() { out.clear(); batches.clear(); culled = 0; split = true; }

    void write(uint8_t r, uint64_t v) {
        r &= 127;
        reg[r] = v;
        if (r == 0x00) n = 0;
        else if (r == 0x04 || r == 0x0C) kick(v, true, r == 0x04);
        else if (r == 0x05 || r == 0x0D) kick(v, false, r == 0x05);
    }

    void kick(uint64_t v, bool fogged, bool draw) {
        const uint32_t type = reg[0] & 7;
        const uint64_t attr = (reg[0x1A] & 1) ? reg[0] : reg[0x1B];
        const uint64_t off = reg[0x18 + ((attr >> 9) & 1)];
        Vertex p{};
        p.x = (int(v & 0xFFFF) - int(off & 0xFFFF)) / 16.0f;
        p.y = (int((v >> 16) & 0xFFFF) - int((off >> 32) & 0xFFFF)) / 16.0f;
        p.z = fogged ? uint32_t(v >> 32) & 0xFFFFFF : uint32_t(v >> 32);
        p.fog = fogged ? uint8_t(v >> 56) : uint8_t(reg[0x0A] >> 56);
        const uint32_t s = uint32_t(reg[2]), t = uint32_t(reg[2] >> 32), qq = uint32_t(reg[1] >> 32);
        std::memcpy(&p.s, &s, 4); std::memcpy(&p.t, &t, 4); std::memcpy(&p.q, &qq, 4);
        p.u = reg[3] & 0x3FFF; p.v = (reg[3] >> 16) & 0x3FFF;
        p.rgba = uint32_t(reg[1]);

        const int need = type == 0 ? 1 : (type <= 2 || type == 6) ? 2 : 3;
        if (type == 7) return;
        q[n++] = p;
        if (n < need) return;
        if (draw) emit(type, attr);
        if (type == 4) { q[0] = q[1]; q[1] = q[2]; n = 2; }
        else if (type == 5) { q[1] = q[2]; n = 2; }
        else if (type == 2) { q[0] = q[1]; n = 1; }
        else n = 0;
    }

    void emit(uint32_t type, uint64_t attr) {
        const int c = (attr >> 9) & 1;
        const uint64_t sc = reg[0x40 + c], frame = reg[0x4C + c], zbuf = reg[0x4E + c];
        const int last = type == 0 ? 0 : (type <= 2 || type == 6) ? 1 : 2;
        float x0 = q[0].x, x1 = x0, y0 = q[0].y, y1 = y0;
        for (int i = 1; i <= last; ++i) {
            x0 = std::min(x0, q[i].x); x1 = std::max(x1, q[i].x);
            y0 = std::min(y0, q[i].y); y1 = std::max(y1, q[i].y);
        }
        const int l = sc & 0x7FF, r = (sc >> 16) & 0x7FF, t = (sc >> 32) & 0x7FF, b = (sc >> 48) & 0x7FF;
        const bool noWrite = uint32_t(frame >> 32) == 0xFFFFFFFFu && ((zbuf >> 32) & 1);
        if (noWrite || l > r || t > b || x1 < l || x0 > r + 1 || y1 < t || y0 > b + 1) { ++culled; return; }

        const State st{attr & 0x3F8, reg[0x06 + c], reg[0x08 + c], sc, reg[0x42 + c],
                       reg[0x47 + c], frame, zbuf, reg[0x3B], reg[0x3D]};
        if (split || batches.empty() || batches.back().state != st) {
            batches.push_back({st, uint32_t(out.size()), 0});
            split = false;
        }
        if (type <= 2) {
            Vertex a = q[0], d = q[last];
            if (!(attr & 8)) a.rgba = d.rgba;  // flat shading
            // Tebal 1 piksel pada sumbu pendek; titik melebar di kedua sumbu.
            const float w = d.x - a.x, h = d.y - a.y;
            const bool point = type == 0, steep = !point && h * h > w * w;
            const float ox = point || steep ? 1.0f : 0.0f, oy = point || !steep ? 1.0f : 0.0f;
            Vertex a2 = a, d2 = d;
            if (point) {
                Vertex tr = a, bl = a;
                d2 = a;
                tr.x += 1; bl.y += 1; d2.x += 1; d2.y += 1;
                for (const Vertex &p : {a, tr, bl, bl, tr, d2}) out.push_back(p);
            } else {
                a2.x += ox; a2.y += oy; d2.x += ox; d2.y += oy;
                for (const Vertex &p : {a, d, a2, a2, d, d2}) out.push_back(p);
            }
            batches.back().count += 6;
        } else if (type == 6) {
            Vertex a = q[0], d = q[1];
            a.z = d.z; a.q = d.q; a.rgba = d.rgba; a.fog = d.fog;
            Vertex tr = d, bl = d;
            tr.y = a.y; tr.t = a.t; tr.v = a.v;
            bl.x = a.x; bl.s = a.s; bl.u = a.u;
            for (const Vertex &p : {a, tr, bl, bl, tr, d}) out.push_back(p);
            batches.back().count += 6;
        } else {
            for (int i = 0; i < 3; ++i) {
                Vertex p = q[i];
                if (!(attr & 8)) p.rgba = q[2].rgba;  // flat shading
                out.push_back(p);
            }
            batches.back().count += 3;
        }
    }
};
} // namespace gs
