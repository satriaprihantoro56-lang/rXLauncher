# Hidden Leaf — Tahap 1 + Tahap 2 (`native/`)

Paket ini melanjutkan kerangka seam Tahap 1 dengan implementasi awal **Tahap 2** dari `port-native.md`:
- `assets/iso_reader.cpp`: pembaca ISO 9660 langsung (2048-byte sector, PVD `"CD001"`, normalisasi path tanpa `;1`, multi-extent, `pread` thread-safe), mengikuti konvensi `android/.../data/IsoImage.kt`.
- `io/posix_fs.cpp`: backend `FileSystem` dan `MemoryCard` berbasis POSIX (`open`/`pread`/`stat`/`fsync`).
- `audio/aaudio_backend.cpp`: backend output audio 48 kHz stereo float berbasis **AAudio** (dengan ring buffer lock-free SPSC) untuk menggantikan output SDL3/SPU2 secara bertahap di Android (`-DHL_NATIVE_USE_AAUDIO=ON`).
- `tests/test_stage2.cpp`: unit test mandiri untuk memverifikasi `iso_reader` dan `posix_fs` dengan gambar ISO 9660 sintetis.

## Kompilasi & Jalankan Unit Test (Linux / Desktop)
```bash
g++ -std=c++20 -Wall -Wextra -Inative \
  native/assets/iso_reader.cpp native/io/posix_fs.cpp native/audio/aaudio_backend.cpp \
  tests/test_stage2.cpp -o test_stage2
./test_stage2
```

## v3: yang ditambahkan
- `gfx/gfx.h`: `Renderer::load()` dipisah dari `init()` supaya host bisa memasang callback sebelum ring GS siap.
- `patches/0005-un5-main-gfx-seam.patch`: `un5_main.cpp` memakai `hl::gfx` (di atas patch 0003). Diuji `patch --dry-run`; belum dikompilasi di NDK.
- `gfx/gs_classify.{h,cpp}`: port paruh pertama `classify()` dari `hl_native.cpp` sebagai fungsi murni, plus `FallbackStats`.
  Tes: `tests/test_gs_classify.cpp` (kontrak dibaca dari source, belum dicocokkan dengan dump nyata).
- `CMakeLists.txt`: `enable_testing()` dan lima tes terdaftar di `ctest` (desktop saja).
- `docs/port-native.md`: rencana revisi (keputusan terbuka, target terukur, status jujur).
- `tools/hl_fallback_report.py`: meringkas log `[native] ... to the GS alasan=jumlah` (sudah dicetak `hl_native.cpp` tiap `logStats`) dan `[native-ui]` (patch 0004) menjadi peringkat fallback per adegan.
- Catatan: `FallbackStats` di `gs_classify` TIDAK perlu dipasang di `hl_native.cpp`; `hl_native.cpp` sudah menghitung alasan fallback sendiri (`s_stats.why`). Kelas itu hanya dipakai bila `gs_classify` kelak menggantikan `classify()`.
- `audio/spu_adpcm.{h,cpp}`: dekoder ADPCM SPU2/VAG (blok 16 byte jadi 28 sampel, 5 filter prediktor, flag end/loop, clamp). Tes: `tests/test_spu_adpcm.cpp` (vektor hitung tangan + round trip dengan encoder sederhana). Belum dibandingkan dengan keluaran SPU2 ARMSX2 asli.
- `audio/spu_mixer.{h,cpp}`: voz SPU2 (RAM de 2 MB, ADPCM em fluxo, pitch 4.12, flags loop-start/end/loop, ADSR de 5 fases, volume fixo L/R) e mixer de 48 voices a 48 kHz com clamp. Tes: `tests/test_spu_mixer.cpp` (envelope, decay exponencial, reproduksi 57 dB SNR terhadap sumber, pitch 2x dan 0.5x, loop vs one-shot, pan, master, clamp). Belum: interpolasi Gauss, reverb, sweep, noise; belum dibandingkan dengan SPU2 ARMSX2.
- `recomp/android/gsx/hl_survey.h` + patch 0006 (sudah diterapkan ke `hl_native.cpp`): mode survei. Menyala bersama renderer native (`HL_NATIVE_SURVEY=0` mematikan). Di luar fight, `observe()` menghitung vertex per state draw (fbp, fbw, fpsm, prim, tme, tpsm, zte, ztst, abe, ate, fge) dan mencetak 12 teratas tiap 250 vsync sebagai baris `[survey] ...`. Hanya menghitung; tidak menggambar atau mengubah apa pun. `tools/hl_fallback_report.py` meringkasnya. Tes: `tests/test_survey.cpp` (header saja; pemasangan di `hl_native.cpp` belum dikompilasi).
- `gfx/gs_draw_state.{h,cpp}`: pemetaan umum register GS (ALPHA, TEST, ZBUF, FRAME/FBMSK) ke state pipeline (blend, depth, alpha test, color mask), tanpa alamat buffer khusus fight dan tanpa header Vulkan. Pengganti yang lebih umum untuk bagian blend/depth/alpha di `classify()` (yang hanya tahu 3 mode blend). Tes `tests/test_gs_draw_state.cpp` membandingkan blend dengan persamaan GS `(A-B)*C+D` untuk semua A/B/C/D (414 kombinasi cocok secara numerik; 72 kombinasi faktor `1+C` ditandai butuh shader). Belum diverifikasi terhadap ARMSX2: perilaku ZTE=0 dan alpha test gagal (RGB_ONLY/ZB_ONLY).
- `gfx/gs_texture.{h,cpp}`: tekstur dari data upload (BITBLTBUF/TRXPOS/TRXREG + image data), tanpa swizzle: `UploadTracker` (port `beginTransfer`/`receiveImage`) dan `resolveTexture` (port `resolveTexture`/`decode` dari `hl_native.cpp`, termasuk urutan blok CLUT 8-bit) plus format langsung CT32, CT24, CT16 (TEXA/AEM) dan CSA untuk T4. Alpha tetap seperti di GS (0x80 = 1.0). Tidak dibaca: CLUT CT16, CSM2, tekstur yang hanya ada di memori GS. Tes `tests/test_gs_texture.cpp` (cakupan: semua indeks T8 melewati urutan CLUT yang tertukar, nibble T4, CSA, CT24/CT16 dengan AEM, semua penolakan). Acuannya kode produksi di `hl_native.cpp`; belum dibandingkan dengan keluaran ARMSX2 untuk tekstur nyata.
