# Tahap 3 — Peta Fallback `classify()` di `hl_native.cpp`

Hasil pemeriksaan `recomp/android/gsx/hl_native.cpp` (baris 668–765):

## Penyebab utama menu, HUD, dan campaign kembali ke GS ARMSX2

1. **Alamat frame buffer (`fbp` / `fbw`) terkunci ke adegan pertarungan**
   `classify()` hanya menerima `kSceneFbp`, `postFbp()`, `halfFbp()`, `quarterFbp()`, dan `kDisplayFbp` dengan `fpsm == PSM_CT32`. Semua `fbp` lain (termasuk buffer sementara menu/campaign atau refleksi air) langsung masuk `TO_GS("frame buffer")`.
   - Di dalam kode sudah tersedia env var bawaan **`HL_NATIVE_LOGFBP=<hex>`** untuk mencetak daftar `(prim, zbp, tex0, count)` setiap 250 vsync pada `fbp` tertentu.
2. **State GS yang belum ditangani**
   - `prim type` selain `3, 4, 5, 6` (`TRIANGLE`, `TRISTRIP`, `TRIFAN`, `SPRITE`) → `TO_GS("prim type")`
   - `AA1` aktif → `TO_GS("AA1")`
   - `PRMODECONT` bernilai 0 (`PRMODE`) → `TO_GS("PRMODE")`
   - `fbmsk` selain `0`, `0xFF000000`, atau `0x00FFFFFF` → `TO_GS("FBMSK")`
   - `PABE`, `FBA`, `DTHE`, atau `COLCLAMP == 0` → `TO_GS("PABE/FBA/DTHE/COLCLAMP")`
   - `DATE` aktif (`(test >> 14) & 1u`) → `TO_GS("DATE")`

## Urutan kerja Tahap 3 yang paling aman di HP

1. Aktifkan `HL_NATIVE=1` dan rekam `fbp` yang lolos ke GS saat di **menu**, **HUD pertarungan**, dan **campaign (`ADV`)**.
2. Mulai dari **`SPRITE` (2D/HUD)** dengan `fpsm == PSM_CT32` dan `fbp == kDisplayFbp` — paling cepat memberi hasil visual dan mengurangi peralihan bolak-balik antara jalur native dan GS ARMSX2.
3. Tambahkan dukungan **`DATE`** sederhana dan **`PRMODE`** setelah draw 2D menu stabil di 4:3, 16:9, dan 20:9.
4. Uji layar kemenangan dan efek chakra merah Naruto (dua bug aktif yang tercatat di `docs/plano.md`) sambil mencatat apakah keduanya hilang saat masuk jalur `TO_GS(...)` atau saat digambar jalur native.
