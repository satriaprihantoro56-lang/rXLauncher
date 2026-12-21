// hlgs_vertex: mengonversi DrawCall dari Frontend menjadi array GpuVertex seragam (Sprite -> 2 segitiga)
// siap dikirim ke Vulkan vertex buffer maupun rasterizer software referensi.
#pragma once
#include <cstdint>
#include <vector>
#include "hlgs_types.h"
#include "hlgs_state.h"

namespace hlgs
{
    struct GpuVertex
    {
        float x = 0.0f, y = 0.0f;   // piksel layar (sudah dikurangi XYOFFSET)
        float z = 0.0f;             // raw Z GS (0..2^32-1) sebagai float
        float r = 0.0f, g = 0.0f, b = 0.0f, a = 0.0f; // RGBA skala GS: 128.0 = 1.0 (dibagi 128 di shader/raster)
        float s = 0.0f, t = 0.0f, q = 1.0f;           // koordinat tekstur (STQ atau U/W, V/H, 1.0 saat FST)
        float fog = 0.0f;           // 0..1 (255 = tidak berkabut? sesuai konvensi GS: factor f/255)
    };

    // Mengonversi seluruh primitif di `call` menjadi daftar titik/garis/segitiga siap gambar.
    // Sprite (2 vertex) diekspansi menjadi 6 vertex (2 segitiga) dengan warna, Z, dan fog flat dari vertex kedua.
    void expandVertices(const DrawCall &call, const DrawParams &params, std::vector<GpuVertex> &out);

    // Memotong scissor ke batas [0, w-1] x [0, h-1]. Mengembalikan false jika area kosong.
    bool clampScissor(const ScissorRect &sc, int32_t w, int32_t h, ScissorRect &out);
} // namespace hlgs
