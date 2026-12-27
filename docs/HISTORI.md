# Arsip catatan lama (sampai v1.54). Baca hanya kalau perlu.

# POINT.md: serah terima project NSUN5 port Android

Terakhir diubah: 26 Desember 2026 (v1.46). **Baca file ini dulu sebelum mengubah apa pun.**

## DAFTAR KERJA (27 Des 2026). Satu daftar, tanpa tahap versi. Berlaku kalau bertentangan dengan catatan di bawahnya
Kerjakan langsung di kode. Jangan cuma menambah log. Jangan klaim beres sebelum dites di HP.

### Laporan tes v1.52 (27 Des 2026)
- [ ] (kode 1.53, belum dites) Tombol ditekan sekali jadi nyangkut: gestur menu 1.51c menelan sentuhan. Sekarang hanya mengamati tap di area kosong di luar fight.
- [ ] Hitam di tekstur/karakter saat bergerak. Bedakan: framegen=0, lalu HL_VUNATIVE=0 di hl_env.txt.
- [ ] Loading pindah area Master Mode tidak full screen (aset tergeser, kosong di kanan).
- [ ] Layar WINNER: kanan-kiri terpotong (gambar asli 4:3).
- [ ] Master Mode berat (VU1 rata-rata log 14 ms, v1.50 8 ms, adegan berbeda). Game PAL aslinya 25 fps.
- [ ] Dialog cerita masih Inggris (bukan di TEXT*.BIN yang sudah diterjemahkan; perlu cari file datanya).

### Sudah diubah di kode, BELUM di-compile/dites
- [ ] v1.54: "Bahasa Game" ada di Tampilan (launcher dan menu game); setting bahasa launcher jadi "Bahasa Aplikasi".
- [ ] v1.54: batas panjang terjemahan 400 -> 1200 huruf, supaya teks cerita panjang tidak tetap Inggris.
- [ ] res/ APK normal lagi (obfuscate aapt2 dihapus, android.enableResourceOptimizations=false).
- [ ] Kamera fight tidak lompat 4:3 <-> lebar (log v1.50: 17 kali ganti dalam fight).
- [ ] Frame Generation hanya aktif saat game full speed; batas FPS dikali 2x/3x/4x.
- [ ] Teks game default Indonesia (setting lama "Inggris" yang tersimpan tetap dipakai).

### Tampilan
- [ ] Gambar melar / berubah jadi 4:3 sendiri padahal setting 21:9 (cek juga di luar fight).
- [ ] Adegan cerita setelah Free Battle: tepi kanan-kiri tidak rata, lingkaran matahari gepeng.
- [ ] Loading Master Mode terpotong dan belum full screen di 21:9.
- [ ] Ultimate Jutsu: karakter kecil, belum full screen.
- [ ] HUD/menu tidak boleh ketarik (acuan v1.7).
- [ ] Tekstur mulut karakter hilang (Ino).
- [ ] Tekstur Rasengan hilang; cek Konohamaru dan Select Character.
- [ ] Tekstur/karakter lain yang hilang atau hitam.
- [ ] Tampilan menu yang masih salah, icon app.
- [ ] Anti-aliasing.

### Performa (paling penting)
Uji: Helio G99, Mali-G57 MC2, 2436x1080 resolusi asli, tidak boleh diturunkan.
- [ ] 40-60 FPS stabil di battle dan Master Mode (waktu per vsync di bawah 20 ms).
- [ ] Master Mode berat (18-21 FPS; VU1 sekitar 28 ms).
- [ ] Lonjakan EE (log v1.50: 493 ms, 2 FPS).
- [ ] Versi sekarang terasa lebih berat dari versi sebelumnya: bandingkan dan cari penyebabnya.
- [ ] Frame Generation 2x/3x/4x mulus, tanpa bayangan atau karakter melar.
- [ ] Limit FPS 30/60/90/120/240 sesuai setting (maksimal refresh layar).
- [ ] FPS asli di atas 25/30: riset timestep, game tidak boleh jadi cepat.
- PGO SUDAH aktif sejak v1.3x. Jangan minta rekam ulang.

### Sentuh, menu, bahasa
- [ ] (kode 1.51c, belum dites) Sentuhan menu dulu mati karena deteksi layar dimatikan `if (false && ...)` di NinjaPadView.
- [ ] Sentuh layar belum lengkap: ketuk langsung item di SEMUA menu game (baru menu pilih mode), tombol HUD tetap jalan.
- [ ] Menu setting menyatu dengan menu game; pilihan bahasa ada di Tampilan; tanpa setting dobel/istilah teknis.
- [ ] Edit posisi tombol dan online dari launcher.
- [ ] Semua teks Indonesia, tidak terpotong; termasuk gambar bertulisan.
- [ ] Save 100% berfungsi.
- [ ] Launcher: PLAY, semua setting, Manager (texture pack, mod, save, log), data lama, 120 Hz.

### Full native
- [ ] Semua program VU1 jadi kode native.
- [ ] Modul IOP (suara/CD) diganti kode native.
- Sebelum dua ini selesai, project masih hybrid.

### Full native: cicilan (prioritas pemilik)
Tiap build, perbarui bagian ini dan POINT.md.
Keadaan sekarang:
- VU1: blok native dibuat tools/vu_native (dump.cpp -> gen.py), dikunci dengan hash isi blok (patch 0114). Sekitar 169 blok; sisanya diterjemahkan saat jalan.
- IOP: modul IRX asli masih diemulasi (ps2xIOP). Belum ada yang diganti.
Cicilan:
- [x] 1. (48 program ada di SLES_556.05, paket VIF MPG) Ambil semua microprogram VU1 dari un5_code.zip (ELF), tanpa rekaman dari HP kalau bisa.
- [ ] 2. (237 dari 773 blok terpasang di recomp/vu1_native; di PC 48 program x 2 seed hasilnya sama. Sisanya belum: fungsi tunggal terlalu besar untuk di-compile, perlu dipecah) Hasilkan blok native untuk semuanya, cocokkan hasilnya dengan interpreter di PC (tools/vu_native/test.cpp).
- [ ] 3. Tes di HP: tampilan sama, waktu VU1 turun (acuan sekitar 28 ms).
- [ ] 4. Data daftar modul IRX yang dimuat dan fungsinya.
- [ ] 5. Ganti modul IOP satu per satu (mulai dari yang paling mahal), tes suara dan baca CD tiap ganti.
Yang dibutuhkan untuk cicilan 1: un5_code.zip (ada di HP pemilik dan release iso-private) diunggah ke sesi.

### Sebelum rilis publik
- [ ] keystore/ keluar dari repo dan kunci diganti.
- [ ] HL_PERF dan release otomatis dimatikan.
- [ ] File game tidak ikut tersebar; lisensi dan kredit (izin kode Hidden Leaf).
- [ ] Tes online, gambar bertulisan Indonesia, HP low-end lain.

### Push
```bash
cd ~/n5 &&
unzip -qo /sdcard/Download/NSUN5-v1_50_1-full-source.zip &&
rm -f recomp/android/pgo/RECORD tools/textid/id.tsv &&
git add -A && git commit -m "v1.50.1" &&
git push origin full-native
```

### Aturan setting (permintaan pemilik, v1.49)
- Nama seperti game PC. Tanpa istilah teknis dan tanpa setting dobel.
- Tampilan: Rasio Layar, Tampilkan FPS. Grafis: Resolusi Render, Batas FPS, Frame Generation, VSync, Filter Tekstur, Bayangan, Akurasi Grafis.
- Tampilan juga berisi Bahasa Game.
- Sistem: Bahasa Aplikasi, Tema, Suara, Lewati Intro, Cadangkan Save, Pasang Save 100%, Export Log.
- Manager HANYA texture pack dan mod; 3 tombol kanan atas; pencarian mencari nama.
- Launcher (`EngineRows.kt`) dan menu dalam game (`GameMenuHost.buildGraphicsTab`) harus sama.

### Permintaan pemilik soal cara kerja
- Balas bahasa Indonesia santai. Kirim zip source penuh. Jangan klaim sudah jalan kalau belum dites.

## Cara lanjut di sesi baru
Lampirkan zip full source terbaru dan log game terbaru, lalu tulis:

> Baca POINT.md di zip ini, ikuti aturannya, lanjutkan dari "Langkah berikutnya".

## Tujuan
- Port Android **full native** Naruto Shippuden: Ultimate Ninja 5 (PAL, SLES-55605), playable di HP kelas menengah.
- Cara kerjanya meniru port PotatoRecomp, dibuat untuk engine NSUN5 sendiri.
- Akan di-open-source dan dirilis di GitHub **setelah semuanya matang**.

## Target project (dari pemilik, 26 Des 2026)
**NSUN5 port Android, full native, Vulkan.** Urutan di bawah = urutan pengerjaan.
Status: SEBAGIAN = ada di kode tapi belum lengkap/terbukti di HP. BELUM = belum ada.

### A. Lancar dan playable di HP low/mid (dikerjakan paling dulu)
| Target | Penjelasan | Status | Dianggap selesai kalau |
|---|---|---|---|
| 40-60 fps di HP low/mid | Battle dan Master Mode tanpa drop parah | SEBAGIAN | Log `[perf]` fight stabil di HP uji |
| Beban CPU/GPU ringan | CPU yang utama: VU1, GS, logika game (EE). Langkah: VU1 native, PGO, renderer di thread sendiri | SEBAGIAN (VU1 169 blok, v1.33) | Waktu per vsync di bawah 20 ms saat fight |
| Tekstur/bayangan hitam | Cari sumbernya: VU1 native, renderer, atau interpolasi | BELUM terbukti | Screenshot fight bersih |
| Master Mode | Cari bagian yang berat dari log, baru optimasi | BELUM | Master Mode bisa dimainkan |

### B. FPS
| Target | Penjelasan | Status | Catatan |
|---|---|---|---|
| Unlock 60 fps ke atas | Game asli PAL: logika 50 Hz, gambar 25/30 fps saat fight. Logika TIDAK boleh dipercepat (v1.24: game jadi 2x) | SEBAGIAN | Gambar di atas asli dibuat lewat interpolasi |
| Ikut setting Limit FPS | 30/60/90/120/240 | SEBAGIAN (v1.32) | Maksimal sebatas refresh layar HP |
| Frame generation | Pengali gambar, misal 60 terasa 120 | SEBAGIAN ("Frame Tambahan") | Perlu layar 120 Hz dan HP masih longgar; kalau berat tidak aktif |

### C. Full native 100%
| Komponen | Sekarang | Target |
|---|---|---|
| Kode game (EE) | Sudah recompile ke C++ | Tambah PGO |
| Renderer | Vulkan buatan sendiri | Selesaikan bug tampilan |
| VU1 | Sebagian native, sisanya diterjemahkan saat jalan | Semua program native |
| IOP (modul suara/CD) | Diemulasi | Ganti dengan kode native |

Selama VU1 dan IOP belum selesai, project ini masih **hybrid**, jangan disebut 100% native.

### D. Fitur dan tampilan
| Target | Penjelasan | Status |
|---|---|---|
| Game bahasa Indonesia | Terjemahkan teks game (`PRG/TEXT*.BIN`), dipasang sebagai pilihan bahasa. Teks yang berupa gambar dan suara tidak termasuk | BELUM |
| Setting grafik dan online di dalam game | Jadi bagian menu game, bukan overlay terpisah | BELUM (menu sekarang masih overlay Android) |
| UI app sesuai foto referensi, tema NSUN5 | Gaya seragam dengan UI musik | BELUM, foto referensi belum ada di project |
| Sentuh layar langsung | Menu game bisa disentuh tanpa tombol HUD; tombol controller tetap bisa dipakai, jadi dua-duanya | SEBAGIAN (`nativeMenuTap`, belum semua menu) |

### Aturan untuk setiap update
- Harus ada perubahan yang terasa di HP, bukan cuma log atau catatan.
- Cek dulu di PC kalau bisa, dan tulis apa yang belum di-compile/dites.
- Tabel status ini diperbarui sesuai kenyataan.

## Aturan dari pemilik project
1. Kirim **full source dalam satu zip**, bukan potongan file.
2. Engine boleh dirombak atau dibangun ulang.
3. PotatoRecomp dipakai sebagai contoh cara, **jangan copas**: beda game, beda engine.
4. Untuk performa, jangan ambil dari Hidden Leaf.
5. Layar dikunci di **Ultrawide**, HUD/menu tidak boleh ketarik (acuan: kode v1.7).
6. Save 100% harus berfungsi (tombol seperti di Hidden Leaf).
7. Balas dalam bahasa Indonesia santai. Sertakan perintah push.
8. Bilang terus terang kalau belum di-compile atau belum dites.
9. **100% = resolusi asli HP (2436x1080).** Targetnya lancar di resolusi itu; jangan diturunkan atau diubah artinya.

## Perintah push (Termux)
```bash
cd ~/n5 &&
unzip -qo /sdcard/Download/NSUN5-vX_Y-full-source.zip &&
git add -A && git commit -m "vX.Y" &&
git push origin full-native
```
`unzip` tidak menghapus file lama. Kalau ada file yang dihapus di versi baru, tambahkan `git rm`.
Cek file yang ada di repo tapi tidak ada di zip:
```bash
git ls-files | grep -vxFf <(unzip -Z1 /sdcard/Download/NSUN5-vX_Y-full-source.zip)
```

## Perangkat uji
TECNO LI7, Helio G99 (MT6789), Mali-G57 MC2, Android 15, RAM 12 GB, layar 2436x1080.

## Arsitektur sekarang
| Bagian | Isi | File utama |
|---|---|---|
| Kode game | Recompile statis MIPS ke C++ (PS2Recomp `e563698` + patch) | `recomp/patches/`, `.github/workflows/build.yml` |
| Host/engine | Setting, aspect, pad, thread | `recomp/android/host/nsun5_main.cpp` |
| Hook game | Unlock, kamera widescreen, input | `recomp/android/host/hl_game.cpp` |
| Renderer aktif | Backend Vulkan buatan sendiri | `recomp/android/gsown/hlgs_vk_backend.cpp` |
| Renderer RR | Engine Rumble Racing (commit `55d2d21`), ikut ke-build, **tidak dipakai** | `tools/rr_engine.sh`, `gsown/hlgs_rr_backend.cpp` |
| VU1 | Runtime umum PS2Recomp; Nominum dikosongkan (stub) | `build.yml` |
| IOP | Modul IRX asli diemulasi (ps2xIOP) | |
| Suara | SPU2 dari ARMSX2 + AAudio | `recomp/android/spu2/`, `native/audio/` |
| UI Android | Kotlin | `app/src/main/java/nsun5/port/` |

Belum "100% native": VU1 belum jadi kode native khusus game, IOP masih diemulasi.

Build: GitHub Actions, butuh `un5_code.zip` di release `iso-private` pada repo yang sama.
Versi engine: `version.properties` (`ENGINE_VERSION`). `VERSION_NAME` masih 1.0, jadi APK bernama v1.0.

## Riwayat
| Versi | Perubahan | Status |
|---|---|---|
| v1.7 | Ultrawide dengan HUD/menu tidak ketarik | Acuan layar |
| v1.8 | Aspect dikunci 2333; kode anti-tarik HUD terbuang | Layar salah |
| v1.9 | Menghapus batas lebar layar | **Jangan dipakai** |
| v1.10 | Kode HUD v1.7 dikembalikan; tombol "Pasang Save 100%" di tab Sistem | Belum dikonfirmasi |
| v1.11 | `HL_PERF=1` default (catatan waktu per frame) | Belum dikonfirmasi |
| v1.12 | ThinLTO untuk kode game, runtime, SPU2, renderer (`ps2_vu_fast.cpp` sengaja tanpa LTO) | Belum dikonfirmasi |
| v1.13 | Menambah POINT.md (kode sama dengan v1.12) | |
| v1.14 | Mengubah arti 100% jadi 448 baris (**ditolak pemilik, jangan dipakai**); latar putih penuh tidak dipersempit; rekam program VU1 (`HL_VUCENSUS`) | |
| v1.15 | 100% kembali = resolusi asli HP; perbaikan v1.14 lainnya tetap | Belum dikonfirmasi |
| v1.16 | Fragment shader jadi varian per pipeline (specialization constant); `discard` hanya ada di pipeline yang butuh alpha test | Belum di-compile, belum dites |
| v1.17 | Export log menyertakan semua program VU1 (sebelumnya hanya 24 pertama) | Belum di-compile |
| v1.18 | VU1: rantai matriks (MULAx+MADDAy+MADDAz+MADDw) jadi satu op NEON (`patches/0113`) | Logika diuji di x86 (400 ribu kasus, sama persis); belum di-build untuk ARM, belum dites di HP |
| v1.19 | CI ikut build `libnsun5port_v80.so` (HP ARMv8.0; sebelumnya tidak pernah di-build); perekam VU1 mati secara default | Belum di-compile, belum dites |
| v1.20 | VU1 native untuk `27d901fa3e8d04bc` dan `4d6733dafb975924` (`patches/0114`, `HL_VUNATIVE=0` mematikan) | x86: hasil identik dengan v1.19 pada input acak, 1,8x dan 1,4x lebih cepat. Belum di-build ARM, belum dites di HP |
| v1.21 | Saringan "Partikel" (`fx_off` bit 2) dicopot: menebak dari ukuran, tersangka bagian karakter hilang | Belum di-build, belum dites |
| v1.22 | Glow mati: gambar ke target glow dibuang sebelum diolah CPU | Belum di-build, belum dites |
| v1.23 | Build ARMv8.0 (`_v80`) dihapus: hanya HP ARMv8.2+ yang didukung | Belum di-build |
| v1.24 | `HL_UNLOCK60=1`: pembagi frame 1 + patch kecepatan Master Mode (`tools/unlock60.py`). Free battle masih 2x | Belum di-build |
| v1.25 | `HL_SMOOTH60=1`: interpolasi posisi di `hlgs_interp.h` (ide dari `hl_native` Hidden Leaf), kecepatan game tetap | Logika cocok-gambar dites di PC; renderer belum di-compile |
| v1.26 | Interpolasi aktif otomatis, vblank 60 Hz tanpa tergantung Limit FPS; `HL_UNLOCK60` dan `HL_GFX_DIV` dibuang | Belum di-build |
| v1.28 | Interpolasi berbasis waktu: game 50 Hz asli, 60/90/120 gambar; gambar dilewati kalau renderer ketinggalan | Timing dan pencocokan disimulasikan di PC; belum di-build untuk Android |\n
| v1.29 | Mode hemat (Limit FPS 30): tanpa interpolasi, frameskip maksimal 1 gambar berturut-turut saat ketinggalan | Potongan renderer dites dengan tiruan; belum di-build untuk Android |
| v1.30 | Limit FPS = gambar per detik (30/60/90/120) pada kecepatan asli; frameskip saat ketinggalan di semua limit | Disimulasikan di PC; belum di-build untuk Android |
| v1.31 | Interpolasi per titik (tanpa celah/bayangan hitam), frameskip hanya kalau renderer yang lambat, waktu nyata (delta time), pacing lewat VK_GOOGLE_display_timing | Algoritma dan pacing dites di PC (tiruan); renderer BELUM di-compile untuk Android, belum dites di HP || v1.32 | Frameskip otomatis dibuang (v1.31 memotong hampir separuh gambar saat fight). Interpolasi jadi opsi "Frame Tambahan" (default mati, hanya pakai waktu luang). Refresh layar dibaca ulang tiap detik + `ANativeWindow_setFrameRate`. Saklar "VU1 Native" | Governor dan limit dites di PC (tiruan); BELUM di-compile untuk Android, belum dites di HP || v1.33 | VU1 native 94 -> 169 blok (dua program terberat). Di PC x86: 17-30% lebih cepat dari v1.32 pada dua program itu, output identik dengan non-native (62 program, 124 run) | Belum di-build ARM, belum dites di HP || v1.34 | Thread renderer ("CPU Thread") ditaruh di core besar + prioritas (penempatan lama hanya mengenal nama "GS"); Frame Tambahan mati saat game di bawah kecepatan penuh; `-mtune=cortex-a76` | Fungsi penempatan dites di Linux; belum di-build ARM, belum dites di HP |
| v1.35 | PGO dua tahap: `recomp/android/pgo/RECORD` = build perekam; `pgo/*.profraw` = build dioptimasi. Profil ikut tersimpan saat Export Log | Potongan C++ perekam dites di PC (tiruan); CMake dan Kotlin BELUM di-build, belum dites di HP |
| v1.36 | Teks game bahasa Indonesia (saklar di Grafik > Tampilan): 503 teks menu/sistem/tutorial (target: semua teks, bertahap), diganti di memori. Sumber `tools/textid/id.tsv`. Cerita, dialog, nama jurus, dan teks berupa gambar belum | Penggantian dites di PC pada TEXTENG.BIN asli; belum di-build ARM, belum dites di HP. v1.39: `tools/textid/auto.py` menerjemahkan sisanya otomatis di Termux (belum dicoba dengan Google asli) |
| v1.41 | Terjemahan manual (`id.tsv`) dihapus atas permintaan; semua teks diterjemahkan `tools/textid/auto.py` di GitHub Actions | Diuji dengan penerjemah tiruan; Google asli dan Actions belum dicoba |
"Belum dikonfirmasi" = belum ada hasil build Actions atau tes HP yang dilaporkan.

## Yang diketahui soal performa
- Log 26 Des 16:40 (build dengan `[perf]`, PanVK, sebagian besar di 25% = 608x270):
  menu banyak di 60+, fight kebanyakan 38-61 FPS, terendah sekitar 29.
- Saat fight: VU1 sekitar 6-16 ms dan GS (`replay`) 6-14 ms per frame; EE 4-12 ms.
  Menurunkan resolusi tidak mengurangi waktu CPU ini.
- `waitGS`/`waitVU` tinggi di bagian berat; penyebab persisnya belum diketahui.
- Jalur cepat VU sudah ada (`ps2_vu_fast.cpp`, menerjemahkan microcode saat jalan), belum kode NEON per program.
- Backend aktif sudah menggambar dengan rasterizer GPU, jadi "ganti ke renderer hardware" bukan prioritas.
- Belum ada perbandingan PanVK vs Driver Bawaan HP. Belum ada data fight di resolusi tinggi.
- `saves/` berisi 7 file, tapi belum dikonfirmasi save 100% terbaca di game.

## Hasil tes v1.16 (log 26 Des 17:20, Driver Bawaan HP)
- Free battle di resolusi native playable (laporan pemilik). Master Mode belum dites; biasanya sekitar 10 fps.
- **Angka `fps` di baris `[perf]` adalah vsync per detik (kecepatan game), bukan jumlah gambar.**
  Di dalam game `gfx divider 2`: 1 gambar tiap 2 vsync, jadi meter 30. Catatan lama "fight 38-61 FPS" salah dibaca.
- Fight 25% / 100% / 200%: median 52 / 53 / 49 vsync/s, `waitGS` 0. Bottleneck CPU, bukan GPU.
- Waktu per vsync saat fight: VU1 sekitar 15 ms, GS sekitar 9 ms. Per gambar kira-kira dua kalinya,
  jadi **60 gambar/detik belum mungkin** sebelum VU1 jauh lebih cepat.
- Sensus VU1: 62 program. `27d901fa3e8d04bc` 48% dan `4d6733dafb975924` 27% dari siklus.

## Langkah berikutnya
### v1.32 (tes dulu ini)
- [ ] Actions hijau, log berisi `[pace]`.
- [ ] Fight yang sama, "Frame Tambahan" mati: bandingkan `[perf]`.
- [ ] Tekstur hitam: tes "VU1 Native" mati (mulai ulang game). Sertakan screenshot.
- [ ] Limit 90/120: lihat `refresh` di `[pace]`.
- [ ] v1.34: Master Mode dengan "Renderer di Core Besar" nyala vs mati, bandingkan `GS` dan `VU1` di `[perf]`.
- [ ] v1.35: push, main dengan APK perekam (Master Mode + free battle, minimal 10 menit), Export Log, push `*.profraw` ke `recomp/android/pgo/`, lalu bandingkan `[perf]`.
- Catatan: 442 blok sekaligus (semua program) membuat compile >9 menit; fungsi terpisah per blok compile cepat tapi lebih lambat saat jalan.

### v1.31 (lama)
- [ ] Actions hijau.
- [ ] Log: cari `display timing: yes/no` dan baris `[smooth]` (pictures, interpolated, skipped, interval).
- [ ] Bayangan hitam hilang? Kalau masih: tes `HL_VUNATIVE=0`.
- [ ] Master Mode: kalau game (bukan gambar) masih lambat, bottleneck EE/VU1. Kirim log `[perf]` + `[smooth]`.
### Sekarang
- [ ] Cek karakter hilang di v1.21. Kalau masih: aktifkan "Tekstur Akurat", lalu tes `HL_VUNATIVE=0`.
- [ ] v1.28: Actions hijau, lalu tes di HP (kecepatan, bayangan/karakter melar).
- [ ] Sebelum rilis publik: keluarkan `keystore/` (file kunci + password) dari repo, pindahkan ke GitHub Secrets; matikan `HL_PERF`.
- [ ] Tes v1.20: log harus berisi `[vunative] block pc ... runs compiled`; bandingkan `VU1` di `[perf]` dengan v1.19 di fight yang sama.
- [ ] Regenerasi/uji blok native: `tools/vu_native/` (butuh source PS2Recomp + microcode dari log).
- [ ] `ps2_vu_native_*.inc` di patch 0114 diturunkan dari microcode game: pertimbangkan sebelum repo dipublikkan.
- [x] Langkah awal: gabungkan rantai matriks di jalur cepat VU (v1.18). `HL_VUFUSE=0` mematikan.
- [ ] Ukur `VU1` di `[perf]`: v1.17 vs v1.18 pada fight yang sama. Log harus berisi `matrix chain(s) fused`.
- [ ] Setiap versi yang di-push harus berisi perbaikan nyata, bukan hanya log (build sekitar 20 menit).
- [x] VU1 native untuk dua program terberat (v1.20).
- [ ] Log Master Mode (cek apakah penyebabnya sama dengan fight atau lain).

### Sekarang: tes v1.16 di 100%
- [ ] Actions hijau (shader di-compile `glslc` di sana).
- [ ] Log berisi `frag shader: varian per pipeline (v1.16)`; gambar sama seperti v1.15 (cek rambut, daun, HUD, efek).
- [ ] Fight yang sama di v1.15 dan v1.16, 100%, bandingkan `[perf]`. Besar kenaikannya belum diketahui.
- [ ] Lihat baris `swapchain ready: ... xform=X (cur=Y)`. Kalau beda, layar diputar oleh sistem tiap frame;
      kandidat berikutnya adalah pre-rotation (putar di vertex shader, viewport, dan scissor).

### 0. Pastikan v1.13 jalan
- [ ] Actions hijau. Kalau merah, kirim log Actions (curigai LTO di `recomp/android/CMakeLists.txt` dan `gsown/CMakeLists.txt`).
- [ ] Tes: ultrawide benar, HUD tidak ketarik, Pasang Save 100% lalu restart lalu load.
- [ ] Pakai Driver Bawaan HP, main satu fight minimal 1 menit, kirim log (cari baris `[perf]`).

### 1. Tentukan bottleneck dari baris `[perf]`
Pilih tahap 3 atau 4 dulu berdasarkan angka, bukan tebakan.

### 2. PGO (cara Rumble: `android/configure.ps1`)
- [ ] Build khusus rekam: `-fprofile-generate`, panggil `__llvm_profile_write_file` saat app ke background.
- [ ] Main menu, loading, beberapa fight; ambil `.profraw`; gabung dengan `llvm-profdata`.
- [ ] Simpan `pgo/nsun5.profdata`, build dengan `-fprofile-use`.

### 3. VU1 native khusus NSUN5 (cara Rumble: `tools/vu1gen.py`)
- [ ] Ambil microcode dari log (bagian `vucensus/`, gzip + base64) dan tabel `[vucensus]` (dipasang di v1.14).
- [ ] Buat generator/kode NEON untuk program NSUN5. Kode VU Rumble tidak bisa dipakai langsung.
- [ ] Aktif hanya kalau hash microcode cocok; bandingkan output dengan interpreter.

### 4. Renderer hardware Rumble (opsional, prioritas rendah)
- [ ] Sekarang jalur RR memaksa `PS2_GS_HW=0` dan menyalin frame lewat CPU (`hlgs_export.cpp`, `makeRr`).
      Menyalakannya saja tidak cukup dan bisa lebih lambat.
- [ ] Sambungkan presentasi tanpa salin CPU (`AHardwareBuffer`), lalu aspect, ultrawide, HUD.
- [ ] Bandingkan FPS dengan backend sekarang di HP sebelum jadi default.

### 5. Sebelum rilis open source (WAJIB)
- [ ] **Keystore**: `keystore/rxl.jks` dan `keystore.properties` ada di repo dan riwayat git.
      Buat keystore baru, pindahkan ke GitHub Secrets, rilis dari repo baru dengan riwayat bersih.
- [ ] **File game**: release `iso-private` (`un5_code.zip`) tidak boleh ada di repo publik.
      APK berisi kode game hasil recompile, pikirkan cara distribusinya (pemain memakai disc sendiri).
      Workflow sekarang otomatis membuat release APK setiap push: matikan sebelum publik.
- [ ] **Lisensi**: project belum punya file LICENSE. Kode Rumble Racing berlisensi GPL-3.0.
      ARMSX2/PCSX2 juga GPL (cek tiap komponen). Sebagian kode berasal dari Hidden Leaf, dan
      di zip Hidden Leaf tidak ditemukan file LICENSE: minta izin penulisnya atau ganti kodenya.
- [ ] Beri kredit: PS2Recomp, ARMSX2, PotatoRecomp/Rumble Racing, Hidden Leaf, FFmpeg, raylib.
- [ ] Matikan `HL_PERF=1` default dan log diagnostik (`sbFight`).
- [ ] Rapikan `VERSION_NAME`.

## Referensi
- https://github.com/PotatoRecomp/Rumble-Racing-Android (`docs/HOW_IT_WORKS.md`, `docs/JOURNAL.md`)
- https://github.com/PotatoRecomp/HCTP-PS2Recomp (`src/game/vu1_native_overrides.cpp`)
- https://github.com/PotatoRecomp/MotoGP08-PS2Recomp (PGO: `pgo/`)
- SDK `PS2-ELFRecomp` yang dipakai HCTP/MotoGP tidak ada di daftar repo publik PotatoRecomp.

## Kebiasaan memperbarui file ini
Setiap versi baru: tambah baris di Riwayat, centang langkah yang selesai, tulis hasil tes apa adanya.


## Permintaan 27 Desember 2026 (belum selesai kecuali ditandai)
- [x] v1.43: terjemahan dikirim per kelompok (perlu dicoba di Actions); setting Rasio Layar 4:3 / 16:9 / 21:9 / Penuh (belum dites di HP).
- [ ] Loading Master Mode tidak ultrawide dan tampak aneh.
- [ ] Tekstur Rasengan hilang; adegan Ultimate Jutsu kecil dan tidak full screen.
- [ ] Master Mode 18-20 fps; FPS terkunci 25/30 dan tidak stabil dengan Frame Tambahan.
- [ ] Port UI dari NSUN5Launcher-source-v9 (com.nsun5.app) menjadi app utama, package nsun5.port: data/cache lama tetap dipakai, semua setting engine berfungsi, animasi 120 Hz, resource diobfuscate.
- [x] v1.44 (belum di-build): UI NSUN5Launcher v9 jadi layar utama (`app/src/main/java/nsun5/port/launcher`). PLAY membuka `nsun5.port.MainActivity` (pasang ISO / mulai game). Setting ada di `EngineRows.kt`. Tab Online dihapus (online tetap di menu dalam game). Belum: texture pack, mod, dan edit posisi tombol di launcher (masih di menu dalam game), obfuscate resource.
- [x] v1.45 (belum di-build): texture pack dan mod ISO bisa diatur dari Manager; resource diobfuscate di workflow. Masih terbuka: edit posisi tombol dari launcher, loading/Ultimate tidak full, Rasengan hilang, FPS.
- [ ] v1.46: log `[2d]` untuk loading Master Mode yang tidak penuh di 21:9 (dugaan: mode 2 selalu dianggap kamera lebar di `wideCamera()`).
