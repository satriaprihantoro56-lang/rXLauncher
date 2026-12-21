# GS mandiri Hidden Leaf (terpadu: Etapa A + A2 + B0 Rumble Racing + B1 + B2)

Dokumen ini menggabungkan dua jalur renderer di balik satu front-end GIF/GS (`hlgs::Frontend`) dan satu shim ABI
`libhlgs.so` (`hlgs_export.cpp` mengekspor seluruh simbol `Bt4Gsx_*` milik `libbt4gsx.so`):

1. **Jalur Rumble Racing (`hlgs_rr_backend`, direkomendasikan untuk HP):** menerjemahkan `DrawCall`/`Transfer`/`vsync`
   ke `GSRasterBackend` milik Rumble Racing Android (`CreateDiligentGSBackend("vulkan")` untuk HP, `GSCpuBackend` dengan
   swizzle VRAM 4 MB PS2 asli untuk golden PC). Source engine diambil terpisah oleh `tools/rr_engine.sh` ke `build/rr-engine`.
2. **Jalur standalone (`hlgs_state` / `hlgs_texcache` / `hlgs_vertex` / `hlgs_soft_backend` / `hlgs_vk_backend`):**
   mandiri penuh tanpa dependensi luar, berguna untuk pengujian PC cepat (`tests/run_gsown.sh`) dan cadangan jika ingin lepas
   dari `build/rr-engine`.

## Isi `recomp/android/gsown/`

| File | Peran |
|---|---|
| `hlgs_frontend.{h,cpp}`, `hlgs_backend.h`, `hlgs_regs.h`, `hlgs_types.h` | Etapa A: decode GIF (PACKED/REGLIST/IMAGE), register GS, rakitan primitif, upload/download/ReadFIFO2 |
| `hlgs_stream.{h,cpp}`, `hlgs_ring.h`, `hlgs_null_backend.h` | Etapa A: pembaca stream dump `.gs` / ring `ps2_live_ring.h` dan `SurveyBackend` |
| `hlgs_tap.{h,cpp}` | Etapa A2: tap di `hl_gsx.cpp` (`HL_GS_OWN=survey`) + `tools/hl_fallback_report.py --compare` |
| `hlgs_rr_backend.{h,cpp}` | Etapa B0: bridge `hlgs::Backend` → `GSRasterBackend` Rumble Racing (`GSCpuBackend` / Diligent Vulkan) |
| `hlgs_state.{h,cpp}`, `hlgs_texcache.{h,cpp}`, `hlgs_vertex.{h,cpp}` | Etapa B1 standalone: `PipelineKey`, cache tekstur LRU (`native/gfx/gs_texture`), ekspansi vertex |
| `hlgs_soft_backend.{h,cpp}` | Etapa B1 standalone: rasterizer CPU referensi (Z-buffer, blend, CT32/T8+CLUT, `localToLocal`, `ReadFIFO2`, PPM) |
| `shaders/gs_tfx.{vert,frag}`, `hlgs_vk_backend.{h,cpp}` | Etapa B1 standalone: kerangka Vulkan + shader GLSL 450 (`-DHLGS_HAS_VULKAN=1`) |
| `hlgs_export.cpp` | Etapa B2: drop-in `libhlgs.so` (`Bt4Gsx_*`), memilih backend lewat `HL_GS_MODE=rr-vulkan|rr-cpu|vulkan|soft|survey` |
| `CMakeLists.txt`, `build_hlgs.sh` | Build CMake terpadu + skrip NDK (`MODE=rr` default atau `MODE=standalone`) |

## Status verifikasi

- **Terverifikasi di PC (ASan + UBSan, zero warning):** `bash tests/run_gsown.sh` (`test_gsown` + `test_gsown_b1`,
  mencakup `hlgs_export.cpp` dan seluruh inti Etapa A/A2/B1/B2).
- **Belum diverifikasi di sandbox (butuh internet / Android NDK / HP):**
  - `tools/rr_engine.sh` + `tests/run_gsown_rr.sh` (butuh clone PS2Recomp `14b1e5c` + Rumble Racing `55d2d21`)
  - `MODE=rr bash recomp/android/gsown/build_hlgs.sh` (build `libhlgs.so` dengan DiligentCore Vulkan di NDK)
  - Validasi stream game nyata: `HL_GS_OWN=survey` + `python3 tools/hl_fallback_report.py run.log --compare`

## Catatan penting (`test_gsown_rr`)

- `TEST_1 = 0` berarti `ZTST = NEVER` (tidak ada piksel yang digambar). Stream/test yang tidak menulis `TEST` harus menyetel
  `ZTE=1, ZTST=ALWAYS` (`0x30000`).
- `COLCLAMP = 0` membuat `hl::gfx::mapBlend` menganggap blend tidak didukung pada jalur standalone; stream nyata menyetel `COLCLAMP = 1`.
- Lisensi: GPL-3.0. Kredit untuk jalur Rumble Racing: Cholifbima (`Rumble-Racing-Android`), ran-j (`PS2Recomp`), Diligent Core (Apache-2.0).
