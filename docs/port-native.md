# Rencana port full native (Android), revisi v3

Status: tahap 1 selesai sebagai kerangka. Tahap 2-5 baru kerangka dan tes sintetis. Belum ada renderer Vulkan.
Tujuan: game berjalan sebagai program ARM biasa yang menggambar lewat Vulkan, tanpa meniru hardware PS2.
Launcher Android (Kotlin) tetap dipakai.

## Titik awal (dibaca dari source)

- Kode CPU (EE/MIPS) sudah jadi C/C++ lewat PS2Recomp (`libun5.so`).
- `recomp/android/gsx/hl_native.cpp` (3099 baris) menggambar pertarungan langsung dari paket GS. Menu, 2D/HUD dan
  campaign (`ADV`, belum pernah diuji dengan renderer native) masih lewat GS ARMSX2.
- VU1 dijalankan Nominum (`hl_nominum_vu1.cpp`, 98 baris: pembungkus; kodenya ada di repo Nominum dengan katalog `vu1rec`).
- Audio (SPU2), video (IPU/PSS), IOP dan CDVD masih kode emulator.

## Keputusan (diambil 2026-12-21, bisa diubah pemilik proyek)

1. **Kode hasil decompile tidak masuk repo.** Dihasilkan lokal ke `build/decompiled/` (diabaikan git, lihat `.gitignore`),
   sama seperti `recomp/` yang dihasilkan dari ELF pemain. Yang masuk repo hanya generator, patch, dan tes. Ini sejalan dengan
   `CLAUDE.md`.
2. **Mod kode tetap lewat jalur legacy.** `libun5_<id>.so` hasil recompile ISO mod (A35, Alpha 1.1X) tidak diganti oleh logika
   native. Akibatnya Tahap 7 berubah: `legacy/` **tidak dibuang**; ia hanya tidak dipakai pada ISO resmi, dan tetap dipakai
   untuk mod kode. Native hanya aktif untuk ISO yang hash-nya dikenal.
3. **Audio: AAudio** (sudah ada), tanpa Oboe. Dan SPU2 ARMSX2 tetap dipakai (lihat bagian prioritas).
4. **Lisensi.** Selama `gs_bridge` (ARMSX2, GPL-3) dipakai, hasil akhir GPL-3.

## Struktur target

Sama dengan rencana awal (platform, game, legacy, gfx, vu1, audio, video, assets, io, tools, tests), ditambah:

- `platform/`: kontrol sentuh per adegan, mode ringan, mode 16:9 dan 20:9, interpolasi 60/120 Hz (Odin 3), save per mod.
- `online/`: fitur online yang sudah ada (`online/worker`, `docs/online.md`) tetap di luar jalur gambar; tentukan antarmukanya.
- `vu0/`: kode EE juga memakai VU0 (macro mode). Rencana awal hanya menyebut VU1.
- `overlay/`: pemuatan overlay `MWo3` (BTL, ADV, ETC, TEXT*) lewat hash file. Berlaku selama `ee_recomp/` ada.

## Target terukur (baseline dari `docs/plano.md`, Fase Android)

| Tahap | Ukuran | Baseline sekarang | Target |
|---|---|---|---|
| 3 | draw yang jatuh ke GS ARMSX2 di menu/HUD/campaign | belum diukur (`FallbackStats`) | turun ke 0 di rute uji |
| 3 | GS ms/frame di Retroid sd480p | 16-17 ms | < 10 ms |
| 3 | pasangan frame > 44 ms (Retroid) | 11-22% | < 5% |
| 2 | fps dengan suara | 50 (Cube), 49,5 (Retroid) | tidak turun |

Setiap tahap dinyatakan selesai hanya dengan rute lengkap yang direkam di 3 aparelh dan di 20:9
(metode di akhir `docs/registro.md`).

## Prioritas menurut biaya terukur (tambahan, dari `docs/plano.md`)

Ukuran RP5 `sd480p` dengan SPU2 ARMSX2 menyala (2026-11-01, ms per frame): EE 11,9, VU0 0,5, **VU1 14,9**, **GS 17,3**,
IOP 3,0 (IOP sudah termasuk SPU2). Registro mencatat "som não custou fps" (suara tidak menurunkan fps). Kesimpulan:

- Mengganti SPU2 dengan buatan sendiri (`audio/spu_mixer`) **tidak meringankan apa pun**: suara hanya ~3 ms dan sudah 50 fps.
  SPU2 buatan sendiri kehilangan Gauss, reverb, dan ketelitian ARMSX2. Nilainya hanya kemandirian dari ARMSX2, bukan performa.
  Jadi mixer ini tetap di belakang flag dan **tidak disambung ke `hl_spu2`** sampai ada alasan dan golden keluaran terhadap ARMSX2.
- Keuntungan nyata ada di **GS (17,3) dan VU1 (14,9)**: total ~32 ms dari ~47 ms. Urutan yang berguna adalah Tahap 3 (menu,
  HUD, campaign di renderer native, mengurangi kerja GS ARMSX2) dan Tahap 4 (VU1), bukan Tahap 2.
- Sebelum pekerjaan grafis apa pun: log fallback per adegan (`tools/hl_fallback_report.py`), karena tanpa itu tidak diketahui
  state GS mana yang harus ditutup dulu.

## Backend Vulkan mandiri (apa yang sudah dan belum ada)

Temuan: renderer fight sekarang menumpang pada `GSDeviceVK`, texture cache, dan output ARMSX2 (lihat komentar di kepala
`hl_native.cpp`). Untuk tanpa ARMSX2 perlu: (1) device/swapchain, (2) memori lokal GS + swizzle + CLUT, (3) render target, (4) pipeline
per state + shader, (5) output ke layar, (6) pengganti texture cache.

| Bagian | Status |
|---|---|
| 4a. state GS ke state pipeline (blend, depth, alpha test, mask) | `gfx/gs_draw_state`, dites numerik terhadap persamaan GS |
| 2a. tekstur dari upload (T8, T4, CT32, CT24, CT16 + CLUT CT32) | `gfx/gs_texture`: port jalur upload `hl_native.cpp` (terbukti di fight) plus format langsung yang belum dibaca; tanpa tabel swizzle |
| 2b. swizzle PS2 untuk tekstur yang hanya ada di memori GS, CLUT CT16/CSM2 | belum: butuh `GSTables.cpp`/`GSLocalMemory` ARMSX2 sebagai acuan; di backend mandiri sebagian besar jadi image GPU sehingga tidak perlu |
| 4b. shader tfx (modulate/decal, fog, alpha test) | belum: butuh shader `tfx` ARMSX2 sebagai acuan |
| 1, 3, 5, 6. Vulkan device, target, output, cache | belum: butuh header NDK dan uji di HP, bagian demi bagian |

## Tahapan

1. **Kerangka seam.** Selesai: `gfx`, `audio`, `vu1`, `io`, `assets`. Seam gfx tersambung ke `un5_main` lewat patch 0005
   (diuji `patch --dry-run`, belum dikompilasi di NDK).
2. **Audio, video, file.** Sebagian: output AAudio, pembaca ISO/AFS, posix_fs (semua dengan tes sintetis). Dekoder ADPCM SPU2 sudah ada (`audio/spu_adpcm`, tes vektor tangan + round trip, belum dicocokkan dengan SPU2 ARMSX2). Voice SPU2 dan mixer 48 kHz juga ada (`audio/spu_mixer`: ADSR, loop, pitch, volume; linear, tanpa Gauss). Belum:
   registrasi SPU2 (jembatan dari `hl_spu2` ke mixer), DMA ke RAM SPU, reverb, CRI ADX, video PSS/MPEG-2 (`docs/ipu.md`), dan pengganti jalur CDVD/IOP di game.
3. **Menu, HUD, campaign di renderer native.** Mulai: `gfx/gs_classify` (logika fallback yang bisa dites) dan
   `FallbackStats` untuk menghitung alasan fallback di HP. Belum: renderer Vulkan (device, swapchain, pipeline, shader).
   **Koreksi:** modul `hl_native` hanya aktif selama pertarungan (`s_sceneOn`, menunggu deteksi fight; di luar itu paket GS langsung lewat ke ARMSX2). Jadi `[native]` dan `HL_NATIVE_UI_DIAG` hanya merekam draw di dalam fight; log dari menu dan campaign akan kosong. Untuk mengukur menu/campaign perlu mode survei baru (klasifikasikan tiap draw tanpa menggambar, di luar fight), dan Tahap 3 memerlukan model deteksi adegan baru, bukan sekadar melebarkan `classify()`. **Mode survei (patch 0006)** menutup celah itu: menyala otomatis bersama renderer native dan mencetak `[survey]` untuk draw di luar fight. Cukup nyalakan Native renderer di aplikasi, main (menu, campaign, lalu satu fight), ekspor log, dan jalankan `tools/hl_fallback_report.py`. Untuk fight: jalankan `HL_NATIVE=1 HL_NATIVE_UI_DIAG=1` (sebelumnya: per adegan menu, HUD, campaign), ringkas lognya dengan `tools/hl_fallback_report.py`, perbaiki alasan terbesar dulu. (`hl_native.cpp` sudah mencetak alasan fallback di `logStats`; tidak perlu `FallbackStats` di sana.)
4. **VU1 dan VU0.** Hanya matematika dasar (`vu1_skin`). Belum: terjemahan program mikro, tes terhadap dump `vifdump` nyata.
5. **Format aset.** `afs_reader` ada. Belum: model, animasi, tekstur, teks.
6. **Logika game.** Jangan mulai sebelum tahap 1-5 stabil dan keputusan 1-2 di atas dijawab.
7. **Matikan `legacy/` untuk ISO resmi.** `legacy/` tetap ada untuk mod kode (keputusan 2); `gs_bridge` baru bisa dibuang jika mod
   tidak lagi membutuhkannya.

## Aturan

- Setiap fungsi baru punya golden test terhadap versi recompile. Tes sintetis bukan golden test: golden test memakai dump
  nyata (`hl_ram`, `vifdump`, `gsdump`) yang tidak masuk repo.
- Tidak ada aset game dan tidak ada kode turunan ELF di repo.
- Tes jalan lewat `ctest` (`cmake -S native -B build && cmake --build build && ctest --test-dir build`).
- Hasil lebih ringan baru terasa setelah grafik dan audio selesai. Ukur dengan `HL_PERF` sebelum dan sesudah.
