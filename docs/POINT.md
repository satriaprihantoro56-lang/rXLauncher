# Log texture ditolak (2027-01-01) - belum di-build

## 2027-01-01: build CI #258 gagal (runner putus)
- Gejala: "hosted runner lost communication" setelah 51 menit, di branch full-native. Dugaan RAM habis; langkah yang mati belum diketahui.
- Perubahan: swap 12 GB dipasang sebelum build libnsun5port.so, JOBS=3, thinlto-jobs=2 untuk semua build (build.yml, android/CMakeLists.txt).
- [BELUM] belum diuji di GitHub Actions.

- Log HP 14:59: saat fight, per 300 frame sekitar 300 draw ditolak "format" dan 300 "belum di-upload" (render target); rtSamp=0. Belum tahu texture mana.
- Ditambah baris `[texmiss]` (sekali per texture berbeda). HP cukup main biasa lalu Export Log.
- Log yang sama: sebagian fight hanya 30 gambar/dtk; app memaksa dr_fps60=0 (GameActivity.kt).

# Geser untuk hapus + renderer Referensi (2027-01-01) - belum di-build Android / dites HP
- Texture Pack, Disc Manager, antrean musik: tombol hapus diganti geser (gamepad: X), sama dengan driver (`SwipeDelete.kt`).
- Pengaturan > Grafis > Renderer: Vulkan / Referensi (`GSCpuBackend`), untuk diagnosis texture. Berlaku setelah aplikasi dibuka ulang.
[NEXT TARGET] CI hijau; HP: geser-hapus di tiga tempat; screenshot texture rusak di kedua renderer.

---

# Jepang jadi addon (2027-01-01) - belum di-build / dites HP
APK hanya mesin Eropa. libnsac2port.so -> NSUN5-japan-addon.zip (aset rilis). APK menyimpan SHA-256 + URL di assets/jp_addon.txt (ditulis CI), jadi hanya addon dari build yang sama yang dipasang. Dipasang ke filesDir/addon/japan (JapanAddon.kt, JapanAddonSheet.kt): download atau dari file.
[NEXT TARGET] CI hijau; HP: pasang addon (download & file), main Jepang, hapus addon, update APK.

---

# Kalah lalu layar melar di menu (2027-01-01) - belum di-build / dites HP
Log HP: "P2 wins", lalu petarung diam tapi wide=1 terus. Latch kamera lebar sekarang lepas setelah KO + 3 dtk tanpa petarung (PAL camera.inc dan JP japan_camera.inc).

---

# Perubahan setelah v3.04 (2027-01-01) - belum di-build Android / dites HP
- Jepang ultrawide: kamera lebar dulu aktif begitu overlay BTL termuat (Game Modes, Ninja Select ikut). Sekarang menunggu petarung bergerak (fighter input JP 0x217320 = PAL 0x21E660). Log: "[cam] jp hooks".
- Menu: penjelasan di baris pengaturan dihapus; Kecerahan Game dihapus (selalu ikut HP).
- Driver GPU: tombol cek/hapus per driver dihapus; geser baris untuk hapus (gamepad: X); hasil Cek Driver lebih lengkap + Salin.
[VERIFIED] PC: hl_game.cpp cek sintaks PAL dan HL_JP; simulasi logika kamera JP. Kotlin BELUM di-compile.
[NEXT TARGET] CI (pastikan libnsac2port.so jadi). HP: ISO Jepang - menu, Ninja Select, fight, Jutsu, keluar fight lewat pause.

---

# v3.04 (2026-12-31)
[VERIFIED HP, log user] v3.03: disc Jepang modifikasi jalan (249 fungsi diinterpretasi, 60 fps). Crash SIGSEGV di vkGetRefreshCycleDurationGOOGLE saat surface lepas (import ISO di Disc Manager): followDisplay dipanggil tanpa swapchain. Sudah dijaga; belum dites di HP.

---

# v3.03 (2026-12-31)
kotlin-check v3.02 gagal hanya di LogExport.kt (gabung dua Array<out File>); diperbaiki, belum di-build ulang. Lanjutannya sama dengan v3.02 di bawah.

---

# SERAH TERIMA SESI (2026-12-31, source v3.02) - BACA INI DULU

## v3.02 - belum di-build / dites HP
PERMINTAAN USER: ISO modifikasi di-import sebagai DISC (bukan lewat menu Mod), tanpa perlu disc asli.
- tools/basesig.py + runtime/hl_base_sig.h: sidik jari kode asli (16 bit per 8 byte). games/nsun5/runtime/hl_base_sig.cpp = Eropa (dibuat alat itu); gen.sh menimpanya dengan Jepang.
- hl_interp/nsun5_overlays memakai sidik jari; HL_MOD_CODE tidak dipakai lagi. Game asli: tidak ada yang diubah.
- GameDataInstaller: ISO modifikasi Eropa/Jepang diterima; nama program boot disesuaikan.
[VERIFIED] PC: asli 0 blok beda; 5 Plus, 2.28, Evolution terdeteksi; 3D kode sama. Cek sintaks hl_interp, overlays, main (PAL+JP). Kotlin dan jalannya di HP BELUM.
[NEXT TARGET] CI (libnsac2port.so harus jadi). HP: import ISO 2.28 sebagai disc, kirim nsun5.log ([interp]).

---

# Serah terima v3.01 (lama)

## v3.01 - belum di-build / dites HP
Mod disc Jepang disambungkan (tahap C8 di peta):
- nsun5_main.cpp: engine JP membaca mod_aktif.txt; mod dipilah lewat `region=jp` di mod.properties; kode mod selalu dibandingkan per fungsi.
- Mods.kt: dasar = disc Jepang asli (dicek hash); program mod disimpan sebagai SLPS_258.37.
- GameDataInstaller.kt: disc Jepang yang filenya beda dari asli ditolak -> dipasang lewat menu Mod.
[VERIFIED] PC: nsun5_main.cpp cek sintaks PAL dan HL_JP (header tiruan, tanpa fault handler). Kotlin BELUM di-compile.
[BELUM] libnsac2port.so belum pernah dipastikan jadi di CI (step continue-on-error). Disc Jepang asli belum dites di HP. Evolution: segmen 0x8f2000 belum diperiksa bentrok memorinya.
[NEXT TARGET] CI: step "Generate Japanese game code" + "Build libnsac2port.so". HP: disc Jepang asli, lalu 2.28 lewat menu Mod, kirim nsun5.log.

---

# Serah terima v3.00 (lama)

## v3.00 - belum di-build Android / dites HP
Mod berkode (disc Eropa) sekarang disambungkan ke interpreter:
- `nsun5_main.cpp`: program mod dengan kode beda DIPAKAI (dulu ditolak); `HL_MOD_CODE`=folder boot asli. Matikan: `HL_MODINTERP=0` di hl_env.txt.
- `hl_interp.cpp` patchModCode: fungsi tabel utama yang word-nya beda dari ELF asli -> `hlInterpRun`.
- `nsun5_overlays.cpp`: fungsi overlay dibandingkan dengan PRG asli saat resident; overlay dikenali dari header MWo3 kalau signature diubah mod; alamat tanpa fungsi (kode tambahan mod) -> interpreter.
- `control_flow_emitter.cpp`: `J` ke fungsi lain lewat tabel saat `g_hlCodePatched`.
[VERIFIED] PC: simulasi fungsi diubah -> J ke kode baru -> kembali; overlay diubah/tidak; titik resume tanpa slot. Cek sintaks hl_interp, overlays, emitter (clang x86). nsun5_main.cpp dan ps2_runtime.cpp TIDAK bisa dicek sintaks di sini.
[BELUM] Jepang (2.28, Evolution): engine JP belum membaca mod. Hook game (FPS 60, teks Indonesia, un5k) hilang di fungsi yang diinterpretasi dan bisa bentrok dengan mod. Kecepatan belum diukur.
[NEXT TARGET] CI build; HP: 5 Plus aktif (bahasa bukan Indonesia, FPS 60 mati dulu), kirim nsun5.log (cari "[interp]" dan "[nsun5] overlay"). Lalu matikan mod, pastikan game asli normal.

## PETA SAMPAI SEMUA JALAN (berlaku mulai v3.00; menggantikan "Peta kerja" lama di bawah)
Urut. Satu tahap selesai = sudah dites di HP, bukan cuma ditulis.

A. Build dan game asli aman
1. [ ] Push v3.00, CI hijau (v2.96-v3.00 belum pernah di-build). Gagal: kirim log CI.
2. [ ] HP tanpa mod: migrasi folder aman (ISO, save, mod, tekstur, setting, tombol sentuh), game asli normal. Backup save dulu.

B. Mod berkode Eropa
3. [ ] 5 Plus (bahasa bukan Indonesia, FPS 60 mati): menu, fight, Master Mode. Kirim nsun5.log ([interp], [nsun5] overlay).
4. [ ] Perbaiki crash/hitam dari log itu. Ulang sampai satu match tamat.
5. [ ] Mod 3D dan mod data (tekstur, model, suara): tetap jalan.
6. [ ] 5 Plus + FPS 60 + teks Indonesia: tentukan bentrok atau tidak (hook hilang di fungsi yang diinterpretasi, TEXT*.BIN mod).

C. Mod Jepang (Accel 2.28, Evolution)
7. [ ] CI: libnsac2port.so jadi; HP: disc Jepang asli jalan.
8. [ ] Engine Jepang membaca folder mod (sekarang `mod_aktif.txt` hanya untuk HL_ELF Eropa) dan memakai HL_MOD_CODE.
9. [ ] 2.28 dites (termasuk folder 228/, 228.BIN dimuat saat jalan).
10. [ ] Evolution dites (segmen tambahan 0x8f2000, PKG.BIN, RET.BIN).

D. Kecepatan
11. [ ] Ukur di HP fungsi mod mana yang paling sering diinterpretasi.
12. [ ] Kalau lambat: percepat interpreter (decode disimpan), baru sesudah itu convert MIPS->ARM64 + cache saat import.
13. [ ] Target 40-60 fps di HP low-end (EE+VU1 < 16,7 ms), frame gen sesuai setting.

E. Sisa game (laporan lama, cek ulang setelah build)
14. [ ] Tekstur pengganti (mod/_textures) terbaca renderer native; tekstur/Rasengan hilang; bayangan hitam; teks tembus.
15. [ ] Suara: film bising, sesudah film terpotong, Kyubi brebet.
16. [ ] Layout title/fight/VS/winner/loading (celah 4:3).
17. [ ] Indonesia penuh termasuk cerita, menu online, setting tanpa istilah teknis/dobel.
18. [ ] Addon Jepang (libnsac2port.so keluar dari APK, import zip).

F. Sebelum publik
19. [ ] keystore/, tools/disc/*.zip keluar dari repo publik; repo privat.

Batasan: "semua mod apa pun" tidak bisa dijamin. Mod aneh (ubah kode yang di-hook engine, ubah VU1/modul IOP, kode yang menimpa diri sendiri) diperbaiki per kasus dari log.

---

# Serah terima v2.99 (lama)

## v2.99 - belum di-build Android / dites HP
[VERIFIED] PC: interpreter EE engine (`games/nsun5/runtime/hl_interp.cpp`) sekarang punya semua MMI + COP2/VU0 macro. Kasus itu ada di `hl_interp_vu.cpp`, DIBUAT OTOMATIS dari penerjemah recompiler (`tools/interp_gen/run.sh`, jangan edit manual). `run.sh test`: 36166 kata acak, 144664 run, 0 beda dibanding kode recompiled (vf0/vi0 dinormalkan). g++ dan clang lolos cek sintaks (x86, bukan NDK/sse2neon).
- `android/host/interp/` (inti interpreter kedua, sesi lalu) DIHAPUS: dobel dengan yang sudah ada di engine.
- Interpreter tetap mati (hanya lewat env `HL_INTERP`), gameplay tidak berubah.
[TEMUAN] JAL/JALR lewat tabel (dispatchGuestBranch), bisa dialihkan ke interpreter. `J` ke fungsi lain = panggilan C++ langsung (`emitDirectFunctionJumpIfAvailable` di control_flow_emitter.cpp): fungsi mod yang dicapai lewat J akan terlewat.
[NEXT TARGET] Sambungkan ke mod: saat import/boot, bandingkan kode dengan asli; fungsi yang berubah diarahkan ke `hlInterpRun` (sekarang hanya lewat HL_INTERP + map + keep); urus kasus `J` langsung. Lalu tes 5 Plus di HP.
Langkah 5 di peta kerja di bawah: SELESAI.

---

# Serah terima v2.98 (lama)

## Status
- Belum ada yang di-build atau dites HP sejak v2.96: perubahan v2.96-v2.98 dan interpreter.
- Dites di PC saja: tools/modscan.py, android/host/interp (test_interp.cpp lolos).

## Permintaan user (jangan ditanya ulang)
- APK hanya Eropa; Jepang jadi addon yang diunduh lalu di-import.
- Kode mod yang berubah/baru diolah otomatis saat import (target ARM64), tanpa addon per mod; mod apa pun, bukan daftar tertentu.
- files/ (Android/data): disc/ mod/ save/ cache/ sistem/ nsun5.cfg nsun5.log. Internal: addon/, cache/ kode.
- Full native, ringan di HP low-end, size APK jangan bengkak. Jawaban singkat, bahasa sederhana.

## Peta kerja (urut)
1. [ ] Push v2.98, build CI. Cek kompilasi Kotlin + native.
2. [ ] HP: migrasi folder (ISO, save, mod, tekstur, setting, tombol sentuh tidak hilang). Backup saves dulu.
3. [ ] HP: disc Jepang asli (SLPS-25837) jalan? Accel 2.28 bisa di-import? Kirim nsun5.log. Laporan "mod jalan tapi hitam" belum tahu mod mana.
4. [ ] Cek tekstur: renderer native belum ketemu membaca textures/ (sekarang mod/_textures); pastikan tekstur pengganti berfungsi.
5. [x] Interpreter: tambah COP2/VU0 (+lqc2/sqc2), FPU akumulator, MMI, COP0. Pakai ulang semantik ps2xRecomp/runtime, tes per instruksi.
6. [x] Sambungkan interpreter ke engine: replaceFunction/overlay resolver untuk fungsi yang berubah. Cek dulu apakah kode generated memanggil fungsi C++ langsung (lewati tabel).
7. [ ] Deteksi kode mod saat import (dari tools/modscan.py, batas fungsi masih tebakan dari jr $ra; perlu pakai peta fungsi recompiler).
8. [ ] Tes 5 Plus, lalu 2.28 (228.BIN dimuat saat jalan), lalu Evolution (tambahan 4,4 MB + PKG.BIN; belum diukur). 3D belum terukur.
9. [ ] Addon Jepang: libnsac2port.so keluar dari APK, import zip ke internal, cek versi.
10. [ ] Sesudah interpreter stabil: JIT/convert MIPS->ARM64 + cache (belum ada sama sekali).
11. [ ] FPS 60 kecepatan normal, 40-60 di HP low-end (EE+VU1 harus < 16,7 ms), frame gen sesuai setting.
12. [ ] Suara: bising film, sesudah film dipotong, Kyubi brebet.
13. [ ] Layout layar title/fight/VS/winner (laporan 2026-12-28).
14. [ ] Cek: Vulkan native non-hybrid, Indonesia penuh termasuk cerita, Master Mode, menu online, setting tanpa istilah teknis/dobel.
15. [ ] Sebelum publik: keystore/, tools/disc/*.zip, repo privat.

## Alat / data
- Repo github.com/satriaprihantoro56-lang/rXLauncher branch full-native, folder Termux ~/n5.
- Data mod: cekmod.zip (buat ulang dengan cekmod.py milik user; unggah lagi di sesi baru).

## v2.98 - belum di-build / dites HP
[IN PROGRESS] files/ = disc, mod, save, cache, sistem, nsun5.cfg, nsun5.log. Migrasi otomatis di GamePaths (rename). Tekstur di mod/_textures.
[NEXT TARGET] HP: setting, ISO, mod, tekstur, save, kontrol sentuh tetap ada setelah update. Lalu addon Jepang (internal).

## v2.97 - belum di-build / dites HP
[IN PROGRESS] Susunan baru tahap 1: files/disc, files/mod, files/save (folder lama di-rename otomatis).
[NEXT TARGET] addon/ dan cache/ di internal (boot pindah ke cache, native harus menerima filesDir); tekstur ke mod/; addon Jepang; deteksi kode mod; translator MIPS->ARM64 (belum ada sama sekali).

## v2.96 - belum di-build / dites HP
[VERIFIED] cekmod: Accel 2.28 = mod JP yang program-nya dinamai SLES_556.05 (tanpa TEXT*.BIN) -> dulu dianggap PAL. Accel 2 Evolution = ELF 9878784 byte (ada kode tambahan 4,6 MB) -> layar hitam di engine JP.
[IN PROGRESS] GameDataInstaller: deteksi JP dari isi disc; SLES_556.05 disalin sebagai SLPS_258.37; mod berkode tambahan ditolak dengan pesan.
[BUG / BLOCKER] Kode mod (2.28: 13117 word beda, folder 228/; Evolution) tidak jalan tanpa recompile per mod. 2.28 memakai kode asli: isi tambahan mod tidak muncul, bisa juga hitam/crash.
[NEXT TARGET] HP: import 2.28 dan Accel 2 asli, kirim log. Kalau Accel 2 asli juga hitam = bug engine JP.

## v2.95 - belum di-build / dites HP
[IN PROGRESS] Jepang (SLPS-25837) original tanpa hook PAL: libnsac2port.so (HL_JP) di build.yml; tools/jp/gen.sh menyusun pohon PS2Recomp JP. Tanpa FPS 60, teks Indonesia, mod, Online, buka semua. App memilih library sesuai disc teratas.
[VERIFIED] PC: tahap ELF gen.sh, sintaks skrip + yaml. Generate C++, compile NDK dan Kotlin BELUM dites.
[NEXT TARGET] CI: cek "Generate Japanese game code" dan "Build libnsac2port.so" (continue-on-error, APK PAL tetap jadi). HP: import ISO JP, kirim log.

## v2.94 - Jepang tahap 1, belum dijalankan di CI
[VERIFIED] PC: prepelf + ovlelf SLPS-25837 (ADV, BTL, ETC di 0x6b3f00) berhasil. Stub padanan: 0x166180, 0x158998, 0x1589a8.
[IN PROGRESS] tools/disc/jp_code.zip, tools/jp/gen.sh, workflow jp-code.yml (generate C++ saja). Build APK Eropa tidak berubah.
[BUG / BLOCKER] Disc Jepang belum bisa dimainkan: hook android/host masih alamat Eropa, belum ada libnsun5port untuk JP.
[NEXT TARGET] Jalankan jp-code, periksa recomp.log; lalu porting alamat hook dan library kedua.

## v2.93 - belum di-build / dites HP
[VERIFIED] Log: saat reset film, 1 paket suara film lama (4077 byte, ganjil) masih tertahan lalu terkirim ke film ke-2 ("[pkt] f1 n1 taken 0" sebelum sceCdStStart). Sesudahnya film ke-2 rms 0.4 = bising.
[IN PROGRESS] MPEG.cpp: paket yang sedang jalan saat reset tidak ditawarkan ulang (g_hlAudioStale).
[IN PROGRESS] 60 FPS: Governor diukur tiap vsync, juga di menu; turun ke 30 bila > 18,2 ms; coba 60 lagi sesudah 5-30 dtk.
[IN PROGRESS] Pop up semua liquid (banner + dialog oranye dihapus). Disc Manager (DiscLibrary.kt): ISO disalin ke files/discs, pilihan hapus file asal, urutan, hapus.
[BUG / BLOCKER] Disc Jepang hanya bisa disimpan, belum bisa dimainkan: perlu PRG/*.BIN Jepang + recompile terpisah. Suara Kyubi brebet belum diperbaiki.
[NEXT TARGET] CI (kotlin-check + build). HP: Lewati Intro Mati (dengar film 2), FPS 60 di Mode Select, import ISO, kirim log.

## v2.92
[DONE] Antrean suara habis -> diam sampai terisi 80 ms (dulu tersisa 1 frame, "kosong" tetap 0, putus di tiap callback). Simulasi PC: putus turun; belum dites di HP.
[DONE] HL_EE_DUMP, HL_SND_ONSET, HL_RPC_LOG mati saat main biasa (balasan ADXI sudah ada di log v2.89 milik user; simpan).
[BUG / BLOCKER] Bising film (rms 0,53-0,56, antrean penuh) BUKAN dari antrean habis; sebab belum diketahui. FPS fight berat: GS + VU1, belum diubah.
[NEXT TARGET] HP: Lewati Intro nyala, FPS 30, satu fight; cek baris "[snd] habis" dan [perf].
[TECHNICAL NOTES] android/native/audio/aaudio_backend.cpp (kRefill=3840).

## v2.91 - belum di-build / dites HP
[VERIFIED] Log: skip nyala, film ke-3 (646 paket) tetap diputar, rms 0.55 (rusak).
[IN PROGRESS] Skip berakhir sesudah 180 vsync tanpa gambar (dulu 8); START hanya ditekan saat film bergambar.
[BUG / BLOCKER] Sebab suara rusak sesudah film dipotong belum diketahui.

## v2.90 - belum di-build / dites
[VERIFIED] 54/54 file dasar cocok hash dengan index patch. ps2x* = e563698 + patch urutan CI.
[IN PROGRESS] Struktur baru: ps2x*, android/, games/nsun5/, tools/, docs/. recomp/ dan patches/ dihapus.
[NEXT TARGET] Build CI. Sebelum publik: tools/disc/*.zip, keystore/, repo baru.

## v2.89 - belum di-build / dites HP
[IN PROGRESS] IOP native tahap 1: rekam RPC CRI ADXI (0x90000200) berikut balasannya (HL_RPC_LOG, maks 1500 baris). Perilaku game tidak diubah.
[NEXT TARGET] Dari log: tulis balasan ADXI native + sambungkan decoder cri_adxi.inc, di belakang saklar. Lalu SNDBASE (21 perintah), sdrdrv (9), baru lepas emulator.

## v2.88 - belum di-build / dites HP
[VERIFIED] VU1 native: blok dicari SEBELUM fuse matriks, padahal keys dari blok yang sudah di-fuse -> 182 dari 780 blok tidak pernah cocok (598/780; sesudah fix 780/780, mikrokode NSUN5P). Uji x86: 6450 kasus identik dengan jalur lama; bench sintetis 1.595 -> 1.091 s.
[IN PROGRESS] apply.py (elf) memindahkan fuse ke depan.
[NEXT TARGET] HP: fight berat, bandingkan [perf] VU1; cek grafis. hl_env HL_VUNATIVE=0 untuk membandingkan. IOP 0 ms, bukan beban.

## v2.87 - belum di-build
[IN PROGRESS] Profil PGO dari HP (recomp/android/pgo/nsun5_1798610091.profraw). Selalu ikutkan file ini di zip berikutnya.
[NEXT TARGET] Bandingkan [perf] EE/VU1 fight dengan log v2.84 (EE 20-24, VU1 18-21 ms). Lalu data VU1.

## v2.86 - build PEREKAM PGO, belum di-build
[IN PROGRESS] recomp/android/pgo/RECORD aktif. User main 10+ menit, Export Log, kirim Download/nsun5log/*.profraw.
[NEXT TARGET] v2.87: taruh profraw di recomp/android/pgo/ (build dioptimasi), bandingkan [perf] EE/VU1.
[VERIFIED] Log: GPU bukan hambatan (fence ~1 ms); EE 20-24, VU1 18-21 ms.

## v2.85 - belum di-build / dites HP
[VERIFIED] Log v2.84: fight ~35 vsync/dtk (EE 20-24 ms, VU1 18-21 ms), antrean suara hampir kosong. Suara film hujan sudah aman (laporan user).
[IN PROGRESS] Fallback 30 dikembalikan untuk fight, coba 60 lagi 1-3 dtk. Menu di overlay battle dipaksa 60 seperti v1.96.
[BUG / BLOCKER] 60 penuh di fight butuh EE+VU1 di bawah 16.7 ms.

## v2.84 - belum di-build / dites HP
[VERIFIED] v2.83 macet: JALR target 0 di 0x74b4c4 (un5FpsActorUpdate). Titik fight v2.83 dicabut (dasar v2.82). Log: setelan FPS jadi 30 di tengah sesi (limit 30).
[IN PROGRESS] FPS 60 tanpa kunci 30 (bisa slow motion). Suara dibuang selama skip intro.
[NEXT TARGET] HP: setel FPS 60 lalu restart; satu fight. Lewati Intro Nyala: dengarkan.

## v2.82 - belum di-build / dites HP
[VERIFIED] Build memakai Pad.cpp dari 0111 (skip Hidden Leaf + fast forward), bukan 0096.
[IN PROGRESS] Lewati Intro = 3 film seperti Hidden Leaf (Kyubi ikut dilewati saat Nyala), bawaan Mati. Perbaikan syarat berhenti pada film terakhir.
[NEXT TARGET] HP: Nyala -> langsung ke judul, suara normal. Mati -> semua film, suara normal.

## v2.81 - belum di-build / dites HP
[VERIFIED] Log: skip_intro=0 -> film logo ke-2 rms maks 0.044 (asli 0.045). Laporan user: bising hanya saat Lewati Intro nyala. Sebab di dalam kode belum diketahui.
[IN PROGRESS] Lewati Intro bawaan Mati. 0118 kembali 6 vsync (v2.80 membuat layar hitam lama).
[BUG / BLOCKER] Lewati Intro Nyala masih bising.

## v2.80 - belum di-build / dites HP
[VERIFIED] 0070 sama persis dengan v1.96; beda jalur data suara film hanya 0118 (v2.70). Output (aaudio/spu2) beda tapi rms sudah rusak sebelum output.
[IN PROGRESS] 0118: video jalan sendiri hanya sesudah macet 300 vsync (dulu 6), jadi perilaku normal = v1.96.
[NEXT TARGET] HP: film logo ke-2 dan Kyubi. Risiko: layar hitam ~5 dtk (dulu alasan 0118).

## v2.79 - diagnostik, belum di-build / dites HP
[VERIFIED] v2.78: "repeated and skipped: 0", tetap bising. Dugaan paket dobel salah.
[IN PROGRESS] Log [pkt] 120 paket pertama tiap film (sum paket asli vs saat callback), untuk dicocokkan dengan film2.pss.
[BUG / BLOCKER] Bising mulai saat "video starved -> video goes on" (film ke-2). Belum terbukti sebabnya.

## v2.78 - belum di-build / dites HP
[VERIFIED] film2.pss asli bersih (rms maks 0.045, PCM16 44.1k stereo, 216 paket); geser 1 byte = rms 0.58, mirip log (0.5). Log: 243 paket diantre > 216.
[IN PROGRESS] Paket suara yang ditawarkan dua kali dilewati (0070). Dugaan penyebab: demux mengulang paket.
[NEXT TARGET] HP: film logo ke-2; cek baris "repeated and skipped" di log.

## v2.77 - belum di-build / dites HP
[IN PROGRESS] Suara film: paket ditahan dibandingkan seluruh byte (dulu 64 byte pertama); reset film membuang antrean film lama walau callback sedang jalan. Belum terbukti ini sebab suara hujan. Semua isi v2.76.
[NEXT TARGET] HP: Lewati Intro Mati, dengar film logo ke-2. Kalau masih bising: kirim film2.pss (skip=582921 count=1657) dan log.

## v2.76 - belum di-build / dites HP
[IN PROGRESS] Mode 60 hanya memaksa divider di fight (petarung bergerak) dan adventure; menu memakai divider asli game. Dugaan: setengah langkah 0.02 di menu yang aslinya sudah 1 vblank membuat menu lambat (60x0.02 vs v1.96 50x0.04).
[NEXT TARGET] HP: geser menu di FPS 60 bandingkan v1.96; satu fight. Film logo ke-2 (sektor 582921, 1657 sektor) suara bising: ambil file aslinya untuk dibandingkan.
[BUG / BLOCKER] Log v2.75: film ke-2 rms 0.5 peak 0.98, "kosong 0" (bukan antrean habis). Sebab belum terbukti.

## v2.75 - belum di-build / dites HP
[IN PROGRESS] Lewati Intro hanya melewati 2 film logo (HL_SKIP_INTRO=2); film ke-3 (lbn 0x8eb82) diputar. Anggapan: animasi Naruto jadi Kyubi ada di film ke-3, belum diverifikasi.
[NEXT TARGET] HP: Lewati Intro Nyala, film Kyubi harus tampil utuh dengan suara.

## v2.74 - belum di-build / dites HP
[DONE] Dari log: antrean suara mentok ~115 KB saat vsync 159/dtk (suara dibuang), dan turun ke 0-10 KB saat vsync 43-57/dtk di fight (suara putus).
[IN PROGRESS] hl_spu2: selagi ada bunyi, produksi menunggu output (maks 40 ms per potongan); loading hening tetap dipercepat. Semua isi v2.73.
[NEXT TARGET] HP: suara intro dan fight/ultimate jutsu; cek "[snd] ... kosong".
[BUG / BLOCKER] Kresek saat game lebih lambat dari waktu nyata hanya hilang kalau game sanggup kecepatan penuh (FPS 30 v2.73 belum dites).

## v2.73 - belum di-build / dites HP
[DONE] Ditemukan: mig_245 (GameActivity) mematikan Frame Gen dan memaksa 30; v1.96 pemilik memakai Frame Gen 2x. Log v2.72: mode 60 di fight gagal 8 vsync sesudah dicoba lagi.
[IN PROGRESS] mig_273 sekali: FPS 30 + Frame Gen 2x. Batas waktu nyata v2.71 dicabut (runtime sudah punya pacer; batas itu mematikan percepatan Lewati Intro dan mencegah kejar vsync telat). Log "[snd] ... kosong N".
[NEXT TARGET] HP: loading intro, menu, fight, ultimate jutsu, suara. Kalau kresek: cek "kosong" naik atau tidak.
[BUG / BLOCKER] Sebab suara kresek/telat belum terbukti. Frame Gen di renderer sekarang belum pernah dites pemilik.

## v2.72 - belum di-build / dites HP
[DONE] Dibandingkan: di log v1.96 fight = 25 gambar asli/dtk (125 per 5 dtk), angka lebih tinggi dari Frame Gen 2x (framegen=2). Config sekarang framegen=1.
[IN PROGRESS] Semua isi v2.71. Fight tidak lagi terkunci 30 sesudah 2 kali gagal; 60 dicoba lagi (jeda 3 s.d. 30 dtk).
[NEXT TARGET] HP: satu fight dengan Frame Gen Mati, satu dengan 2x. Log "[fps60] ... gambar".
[BUG / BLOCKER] 30-60 bebas belum bisa: logika jalan per langkah tetap, gambar 40/dtk di langkah 60 = gerak lambat.

## v2.71 - belum di-build / dites HP
[DONE] v2.70 di HP: layar hitam lewat (laporan pemilik + log).
[IN PROGRESS] Batas waktu nyata 59,94 vsync/dtk (log v2.70: loading/awal film 117-300/dtk). Turun 30 di overlay battle direset kalau tidak ada petarung 2 dtk (log: divider 2 dari v6000 sampai v13500, "60 fps" = vsync, gambar 30). Demux video-dulu hanya sesudah 6 vsync tanpa gambar.
[NEXT TARGET] HP: boot, loading, suara intro, menu (rasa 60), satu fight. Log: "[fps60] ... gambar 30/dtk", "[demux]", "[snd-on]", "[mpeg-pic]".
[BUG / BLOCKER] Sebab suara intro telat belum terbukti. Menu yang menggerakkan model petarung masih bisa turun 30.
[TECHNICAL NOTES] Uji A/B: HL_REALTIME=0 = tanpa batas.

## v2.70 - belum di-build / dites HP
[DONE] Dianalisis dari log v2.69 vs v1.96: film logo ke-2 (lbn 0x8e509) berhenti sesudah 6 baca CD; thread 36 selalu di sceMpegDemuxPssRing (ra 0x1042cc), thread 37 di GetPicture (ra 0x101cb4). Film ke-3 tidak pernah mulai.
[IN PROGRESS] Patch 0118: paket suara tertahan tidak lagi menghentikan demux selama tidak ada gambar terdekode (antrean maks 512 paket, tidak ada yang dibuang). Log "[demux]" di dua jalur penolakan. Dugaan sebab belum terbukti di HP.
[NEXT TARGET] HP: boot, 30 detik, Export Log. Cek "[demux]": "video goes on" (jalur suara) atau "runtime took no data" (jalur lain, perlu diperbaiki).
[TECHNICAL NOTES] Uji A/B: HL_MPEG_VIDEO_FIRST=0 = cara lama.

## v2.69 - diagnosis layar hitam, belum di-build / dites HP
[BUG / BLOCKER] v2.68 di HP (TECNO LI7, Mali-G57): masih hitam sesudah film, 60 fps, 0.00 MB/f, "[ntsc-data] 7243 applied". Tabel NTSC bukan obatnya. v2.46 juga hitam hanya dengan vblank 60, jadi pemicunya jalur 60 Hz di runtime.
[IN PROGRESS] Semua isi v2.68 tetap. Tambahan log saja: "[ee-dump]" (HL_EE_DUMP=1) dan "[layar]".
[NEXT TARGET] HP: buka, biarkan hitam 30 detik, Export Log. Cari thread mana menunggu apa (pc/ra dipetakan dengan nsun5_map.csv).
[TECHNICAL NOTES] v1.96 tidak hitam karena masih video mode 3 (PAL 50 Hz).

## v2.68 - belum di-build / dites HP
[DONE] Diuji di PC: recomp/runtime/nsun5_ntsc_data.cpp pada SLES asli = 7243 word diterapkan, sama persis dengan NSUN5 PLUS, 0 salah, 0 bentrok teks Indonesia. Teks menu 25/50 PAL (tidak terpakai) dihapus.
[IN PROGRESS] Koreksi tabel NTSC PLUS di RAM sesudah ELF dimuat (pengali 1,2 -> 1,0, waktu /1,2, jumlah frame). v2.67 hanya mengubah kode, jadi tabel disc masih PAL: klaim "FPS 30 = PLUS" di v2.67 salah.
[BUG / BLOCKER] Layar hitam setelah film (v2.62) belum diketahui sebabnya. MOD.BIN milik PLUS (overlay tambahan) tidak dipakai. Titik un5fps 60 FPS belum lengkap. Lompatan kode PLUS 0x3d3ff4 tidak diambil. Data ADV PLUS tidak diambil (versi Jepang = PAL di 128/132 word).
[NEXT TARGET] CI ([ntsc] ELF: 21, BTL: 6). HP: log "[ntsc-data] 7243 applied", "[gs-crt] video mode 2"; boot, film pembuka, menu, fight 30, lalu 60.
[TECHNICAL NOTES] Buat ulang tabel: tools/re/ntsc_data_gen.py PAL PLUS JP out.cpp. Uji A/B: HL_NTSC_DATA=0 di hl_env.txt.

## v2.67 - belum di-build / dites HP
[IN PROGRESS] NTSC seperti NSUN5 PLUS: recomp/patches/ntsc.py (ELF 21 word termasuk pencabutan koreksi 1/6 PAL, BTL 6 word). PAL 25/50 DILARANG. FPS 30 = permainan PLUS tanpa hook. FPS 60 = semua layar divider 1, titik un5fps k = 2, dt 0.02; fight turun ke 30 kalau HP tidak kuat.
[BUG / BLOCKER] Layar hitam setelah film (v2.62) BELUM terbukti beres. Titik un5fps belum lengkap.
[NEXT TARGET] CI ([ntsc] ELF: 21, BTL: 6, un5k applied). HP: boot, film pembuka, menu, fight di 30 lalu 60.
[TECHNICAL NOTES] Log HP: "[gs-crt] video mode 2". Kalau hitam: Export Log, jangan balik ke PAL.

## v2.66 - belum di-build / dites HP
[IN PROGRESS] Frame Generation v1.96 diport ke renderer sekarang (hlgs_interp.h, hlgs_layout.h, presentVsync, display timing, Nsun5Gsx_SetFrameGen) + Nsun5Gsx_SetVblankUs untuk fight 60 Hz. Renderer Vulkan belum di-compile (cek CI).
[NEXT TARGET] Build CI. Frame Gen Mati dulu (boot, menu, fight), lalu 2x: artefak, teks, ultrawide, pilih karakter, kecepatan.

## v2.65 - belum di-build / dites HP
[IN PROGRESS] Layar di overlay battle tanpa petarung jalan (pilih karakter, pembuka, jeda) ikut pacing v1.96 saat FPS 60: divider 1, tetap PAL (50 gambar/detik). Sebab 25: sejak v2.48 layar ini dibiarkan divider 2 (log: "gfx divider 2 overlay 1").
[NEXT TARGET] Cek pilih karakter, pembuka fight, ultimate jutsu, jeda: angka FPS, kecepatan animasi, suara, kamera.
[BUG / BLOCKER] Adventure/story (overlay 2) belum diubah.

## v2.64 - belum di-build / dites HP
[IN PROGRESS] Batas FPS tidak lagi menidurkan game (cara v1.96: gambar kelebihan dibuang). [NEXT TARGET] Cek waktu boot, loading, film, menu, satu fight.

## v2.63 - belum di-build / dites HP
[BUG] v2.62 (ELF NTSC): layar hitam setelah film pembuka, log HP 60 lalu 30 fps, 0.00 MB/f, EE ~1.3 ms (sama seperti v2.15/v2.46). Penyebab belum diketahui.
[IN PROGRESS] ntsc.py dihapus: boot/menu/film PAL lagi. Fight tetap vblank 60 (30 atau 60) dengan dt/faktor saat pacer aktif saja.
[NEXT TARGET] Cek boot normal. Lalu loading awal (dipercepat hanya saat loading). NTSC penuh baru setelah jalur film diselidiki.

## v2.62 - belum di-build / dites HP
[IN PROGRESS] FPS 30 = cara PLUS (NTSC 60 Hz, 2 vblank per gambar), tanpa titik un5fps; dt 1/30 dan faktor 25/30. FPS 60 = 1 vblank saat fight + recomp/un5fps (aktif lagi) + dt 1/60. PAL 25/50 dibuang, online juga NTSC.
[BUG / BLOCKER] Belum terbukti: kecepatan, film/audio di 60 Hz. Master Mode tetap ikut pembagi game (belum 60). Titik un5fps belum lengkap (842/1764).
[NEXT TARGET] Boot + film + menu + fight di FPS 30, lalu fight di FPS 60.
[TECHNICAL NOTES] Cek CI: "[ntsc]" dan "un5k ...: N applied". Log HP: "[gs-crt] video mode 2", "[fps60] dt 0x22f1c0".

## v2.61 - belum di-build / dites HP
[IN PROGRESS] Mode video NTSC di ELF sebelum recompile (recomp/patches/ntsc.py, 3 word: 0x10674c, 0x106750, 0x1074d0), sama dengan Ninja 5 PLUS. Menu/film jadi 60 Hz, tinggi 448.
[BUG / BLOCKER] Risiko: kecepatan di luar fight bisa 1,2x, sinkron film, layout 2D yang mengira tinggi 512. Online harus sama-sama v2.61.
[NEXT TARGET] Tes boot, film pembuka, menu, satu fight. Baru koreksi kecepatan (titik UN5-Recomp + cara God Hand).
[TECHNICAL NOTES] Cek log "[ntsc]" di CI dan "[gs-crt] video mode 2" di HP. Batal: hapus recomp/patches/ntsc.py. PLUS tidak punya koreksi timing di ELF/BTL/ADV/MOD (DATA belum dicek).

## v2.60 - belum di-build / dites HP
[IN PROGRESS] Teks pilih karakter kadang melar: satu batch berisi teks di sudut-sudut lolos sebagai latar penuh (dari baca kode, belum terbukti di HP). Latar penuh sekarang wajib menutup >= 60% layar. Termasuk isi v2.59 (v2.59 belum pernah dipasang; log 12:07 masih v2.58).
[NEXT TARGET] Pilih karakter, title, WINNER, latar menu (tidak boleh muncul sisi kosong). Master Mode.

## v2.59 - belum di-build / dites HP
[IN PROGRESS] WINNER kepotong: renderer v1.20 tidak punya Nsun5Gsx_Stretch, sinyal "tarik penuh" terbuang. Sekarang ada. Pilih karakter dikenali dari scissor 0..235 / 276..511: selalu bentuk 4:3, tanpa tarik.
[BUG / BLOCKER] Menu sesudah WINNER kemungkinan ikut melar sampai pilih karakter / fight baru. Master Mode belum dicek. Log "quad" masih ada.
[NEXT TARGET] Tes WINNER, pilih karakter sesudah fight, Master Mode.

## v2.58 - belum di-build / dites HP
[IN PROGRESS] Grafik asli (v2.57). Log "quad ..." (1 frame tiap 120, quad besar, maks 6000); log v2.56 gagal karena penuh geometri 3D.
[NEXT TARGET] Aturan sisi putih/hitam dari log quad.

## v2.57 - belum di-build / dites HP
[IN PROGRESS] Grafik menu/loading/load game kembali ke asli disc; teks Indonesia tetap. Log lapisan dibuang (log HP v2.56 sudah diterima).
[NEXT TARGET] Sisi putih/hitam dari log lapisan.

## v2.56 - diagnosis, belum di-build / dites HP
[IN PROGRESS] Log "layer ..." per lapisan 2D (maks 2500). Tampilan sama dengan v2.55.
[NEXT TARGET] Dari log: regangkan hanya lapisan latar yang menyisakan sisi putih/hitam. Buang log sesudahnya.

## v2.55 - belum di-build / dites HP
[IN PROGRESS] Rasio menu/loading/hasil kembali persis v2.51 (perubahan "menu penuh" v2.52 dibuang). Teks Indonesia v2.54 tetap.
[BUG] Masalah sisi putih/hitam/WINNER kepotong dari v2.51 ikut kembali.
[NEXT TARGET] Cek 21:9 di menu dan fight.

## v2.54 - belum di-build / dites HP
[IN PROGRESS] Bahasa Game Indonesia: label di SLES ditulis ke salinan indo/SLES_556.05 (153 byte teks), dipakai kalau tidak ada mod ELF.
[NEXT TARGET] Cek log "nsun5: indo program used" dan tombol Kembali/Simpan.

## v2.53 - belum di-build / dites HP
[IN PROGRESS] TEXTIND.BIN diambil ulang dari NSUN5I.iso (109 potongan): tambah grafik menu + 3 teks. Kode lain sama dengan v2.52.
[NEXT TARGET] Cek title, pilih mode/karakter/map, shop, option, gauge.

## v2.52 - belum di-build / dites HP
[DONE] v2.51 (renderer v1.20) normal di HP.
[IN PROGRESS] Menu/loading/hasil = penuh, agak melar (pilihan user). HL_MENU_43=1 = lama. HUD fight tidak diubah.
[BUG / BLOCKER] Texture nembus (belum ada screenshot di v2.51). Audio menu. Menu 25/50. Frame gen tidak ada di renderer ini.
[NEXT TARGET] Hasil tes v2.52, lalu satu masalah saja.

## v2.51 - tes renderer, belum di-build / dites HP
[IN PROGRESS] recomp/android/gsown = persis v1.20 (hlgs_vk_backend, export, ring). VU1 native nyala. Verifikasi VU1 dibuang.
[BUG / BLOCKER] Texture hilang/hitam/putih. Frame gen, Akurat, Stretch tidak ada di renderer v1.20. Tes VU1 mati belum pernah jalan (log masih v2.48).
[NEXT TARGET] Normal: pindahkan perbaikan ultrawide dari v2.x sedikit-sedikit. Masih rusak: penyebab di luar renderer.
[TECHNICAL NOTES] tools/gsown_test ditulis untuk renderer baru, jangan dipakai untuk build ini.

## v2.50 - build diagnosis, belum di-build / dites HP
[IN PROGRESS] Texture nembus. VU1 native TETAP nyala (permintaan user); HL_VUVERIFY=1 membandingkan dengan interpreter.
[NEXT TARGET] Ada "[vufast] VU1 MISMATCH": perbaiki blok itu. "0 mismatches": bukan VU1, uji renderer v1.20.
[TECHNICAL NOTES] Sangat lambat saat verifikasi. Buang setenv ini sebelum rilis.

## v2.49 - build tes, belum di-build / dites HP
[IN PROGRESS] Texture nembus saat fight. v2.48 (intro) tidak memperbaiki. Tes 1: VU1 native mati (HL_VUNATIVE=0).
[NEXT TARGET] Kalau masih nembus: tes 2 pasang renderer gsown v1.20 (beda hanya hlgs_vk_backend, export, ring).
[TECHNICAL NOTES] v1.20 tidak punya recomp/vu1_native. VU1 mati = lebih berat.

## v2.48 - belum di-build / dites HP
[DONE] Intro/jeda/jutsu dalam fight tidak disentuh pacer (seperti v1.3x). Log: "[fps60] fight ...".
[IN PROGRESS] Kamera start battle: dugaan dari pacing paksa, belum terbukti di HP.
[BUG / BLOCKER] Menu 50/25 (60 Hz = layar hitam, v2.46). Audio menu sumbang. Frame gen: artefak bayangan.
[NEXT TARGET] Audio (satu masalah per sesi, TARGET.md).
[TECHNICAL NOTES] [iop-native] snd=0: driver suara belum native. Antrean audio di log 100-117 KB (target 61 KB).

## v2.47 - belum di-build / dites HP
- v2.46 (60 Hz di luar fight) = layar hitam setelah film pembuka di HP (log: 60 fps, 0 MB/f). Dikembalikan ke PAL. Jangan dipaksa lagi tanpa memperbaiki jalur film/loading.

## v2.46 - belum di-build / dites HP
- Permintaan user: di luar fight 25->30 dan 50->60 (vblank 60 Hz, divider game dibiarkan). HL_HZ50=1 = PAL. Online tetap PAL.
- Akibat: kecepatan logika di layar itu 1,2x. Risiko: sinkron suara film. Cek intro, film, percakapan, Master Mode.

## v2.45 - kandidat rilis stabil, belum di-build / dites HP
- Bawaan FPS 30 + Frame Gen mati (direset sekali). Fight dan jutsu 30 di vblank 60 (bukan 25 lagi). 60 = uji. 120 dibuang.
- Patch Raiden tidak ikut build (recomp/un5fps.off). Menu, film, Master Mode = kecepatan asli PAL (25/50).
- Alasan: log v2.44 Master Mode 7-23 fps; kecepatan 60/120 belum benar; audio identik v2.19, jadi suara rusak berasal dari pacing.

## v2.44
- Memisahkan setting **FPS** (`30`, `60`, `120`) dan **Frame Generation** (`Mati`/`1`, `2x`, `3x`, `4x`) secara total. Menghapus label `25 asli`, `60 halus`, dan kode `90`; `minFrameGen()` selalu `1`; `g_want60` kembali aktif pada `fps_mode >= 60`.

## v2.43 - terverifikasi test pacer PC, belum di-build APK / dites HP
- Bug Frame Gen "60 halus" diperbaiki: FrameGenGovernor sekarang menerima minMult (2x saat fps_mode=60), langsung mulai di 2x dan tidak turun ke 1x (25 fps) saat adegan berat.
- Bug "60 asli (uji)" (fps_mode=90) diperbaiki: effectiveTargetFps() memetakan 90 -> 60 agar limiter/followDisplay/vsync target tidak memakai 90 FPS (11,1 ms).
- Bug crash SIGSEGV di libvulkan.so saat surface detached (nsun5_log.1.txt) diperbaiki: guard attachedWindow/device/swapchain sebelum vkGetRefreshCycleDurationGOOGLE di followDisplay().
- Log banner fps60.inc disamakan ke v2.43.
- BELUM: optimasi VU1 16-19 ms di Master Mode, sisa titik patch Raiden (222/1764), full native GS/VU1/IOP, story Indo penuh.

## v2.42 - belum di-build / dites HP
- Keluhan: audio/animasi kecepetan tapi game lambat, terasa 25. Log: HP tidak kuat vblank 60 (turun ke 30 logika), Master Mode 25, Frame Gen 1x, koreksi kecepatan Raiden belum lengkap.
- "FPS 60 halus" (bawaan) = logika PAL asli 25 + Frame Gen minimal 2x (tampil +-50). "60 asli (uji)" = perilaku 60 lama. "120 asli (uji)" tetap.
- BELUM: VU1 16 ms di Master Mode (vsync 38-50), koreksi 60/120 asli, full native.

## v2.41 - belum di-build / dites HP
- Membatalkan v2.40 dan bagian Raiden v2.39: opsi 120 dan patch Raiden (recomp/un5fps) aktif lagi (permintaan user: dibenerin, jangan dibuang).
- 120 MASIH terlalu cepat: 157 titik fight (non-widescreen) belum masuk, butuh fungsi dari un5_fps.cpp. Port bertahap.

## v2.40 - belum di-build / dites HP
- Batas FPS hanya 30 dan 60 (120 logika asli jalan jauh terlalu cepat). 120 = 60 + Frame Gen 2x, layar 120 Hz.
- Sisa: koreksi kecepatan belum lengkap (butuh NTSCMode.pnach + port un5_fps), VU1/GS berat, full native.

## v2.39 - belum di-build / dites HP
- Log HP: fight 41-51 gambar/detik padahal target 60 (slow motion). Dikembalikan ke perilaku v2.19:
  fight turun ke 30 kalau 60 tidak kuat, frame gen dikurangi saat lambat ("Paksa" tetap), audio buffer 140/300/160 ms mode NONE.
- Patch Raiden dikeluarkan dari build (folder jadi recomp/un5fps.off). Kembalikan nama folder + HL_RAIDEN=1 untuk memakainya.
- Ini membatalkan keputusan v2.27 (tanpa penurunan otomatis).

## v2.38 - belum di-build / dites HP
- 16:9 / 21:9 tidak lagi sama dengan Penuh di luar fight: 2D disempitkan lagi (latar penuh tetap penuh). HL_2D_43=0 = v2.37.
- Kamera lebar di menu (v2.36) dimatikan supaya tidak sempit dua kali. HL_WIDE_MENU=1 = v2.36.
- Layar WINNER ikut ultrawide (scissor tetap dibuka). HL_WINNER_STRETCH=1 = ditarik penuh (v1.88). Cek potongan tajam pada gambar latar.
- Risiko (alasan v2.17): pilar samping, celah panel geser, lingkaran loading berubah ukuran. Perlu dicek di HP.

## v2.37 - belum di-build / dites HP
- assets/ hanya TEXTIND.BIN (dulu indo.pak). Font -> res/font, gambar menu -> res/drawable-nodpi, dibaca lewat AppRes.
- res/ di APK release dipendekkan (enableResourceOptimizations=true); baseline.prof dimatikan.
- BELUM: transisi Start Battle rusak (745256.jpg), butuh rekaman + log.

## v2.36 - belum di-build / dites HP
- Ultrawide beda dengan Penuh (permintaan user): menu dll. di luar fight ikut kamera lebar dan aturan 2D 21:9. HL_WIDE_MENU=0 = v2.35.
- Risiko belum dicek: latar/elemen 2D menu bisa menyisakan tepi kosong atau garis.

## v2.35 - belum di-build / dites HP
- Menu, intro, loading kembali mengikuti Rasio Layar (21:9 penuh, gambar 2D melar). Kotak 4:3 v2.33 hanya dengan HL_2D_BOX=1.
- Belum dicek: meter "1 FPS" di Mode Select (screenshot user), butuh Export Log.

## v2.34 - belum di-build / dites HP
- Teks Indonesia lama dibuang (tools/textid, hl_text*, hl_story*). Teks baru dari disc sub Indo: app/src/main/assets/indo.pak (menu + story, ditimpa saat baca disc, patch 0117) dan hl_indo_elf.h (teks di program). Butuh disc PAL SLES-55605. Ganti "Bahasa Game" berlaku setelah game dibuka ulang.
- Menu, film, percakapan kembali ke kecepatan asli (menu berat di v2.24-v2.33). Fight ikut setting FPS. HL_FPS_ALL=1 = semua layar ikut setting.

## v2.31 - belum di-build / dites HP
- CI v2.30 gagal: 'SHELL:-include' tidak berlaku di properti per-file (dan membuat unity build mati, 22737 langkah). Blok itu dibuang.
- Helper patch pindah ke un5k.h (salinan per file akan bentrok di unity build).

## v2.30 - belum di-build / dites HP\n- CI sebelumnya GAGAL: sub_005E4E70.cpp 'g_un5FpsShift' tidak dideklarasikan. Include dipindah ke atas file + force include di CMake.\n- Story: repack blok dinyalakan lagi (baris pendek meminjamkan ruang). Log CI mencetak jumlah baris yang tampil Indonesia. Kalau NPC macet, matikan lagi.\n\n## v2.29 - belum di-build / dites HP
- Menu: "FPS Jutsu & Jeda" dan "Rekam Bug" dibuang (user: menu jangan diisi opsi tidak berguna). Jutsu ikut FPS. Export Log tetap ada.

## v2.28 - belum di-build / dites HP
- Menu GRAFIS: "FPS Jutsu & Jeda" (Ikut FPS / 30), menggantikan HL_JUTSU30 di hl_env.txt. User tidak mau mengatur lewat file.

## v2.27 - belum di-build / dites HP
- Permintaan user: TIDAK ADA penurunan otomatis. FPS, Frame Gen, resolusi = sesuai setting (membatalkan otomatis v2.25/v2.26). HP tidak kuat = slow motion.
- Jutsu/pembuka/jeda fight ikut setting juga (HL_JUTSU30=1 = 30 lagi; risiko suara tidak pas).
- Resolusi otomatis hanya dengan HL_GS_AUTORES=1.

## v2.26 - tes PC, belum di-build / dites HP
- Vulkan: resolusi otomatis 100 -> 75 -> 50 saat lambat; dikembalikan kalau tidak membantu (CPU). HL_GS_AUTORES=0 = mati.
- Frame Generation "2x Paksa" (nilai 12): governor tidak mematikan gambar tambahan.
- Belum: VU1/GS/EE lebih ringan, IOP snd/adxi/cdvd native.

## v2.25 - tes governor + pacer di PC, belum di-build / dites HP
- Menu, film, Master Mode: turun 120 -> 60 -> 30 kalau gambar asli dari renderer < 85% target selama 3 detik (dulu slow motion). Coba naik lagi setelah 10-80 detik.
- Fight: tidak berubah. Di bawah 30 fps masih slow motion.

## v2.24 - belum di-build / dites HP
- Semua layar offline ikut setting FPS (intro, menu, film, Master Mode, fight). Ultimate jutsu/pembuka/jeda fight = 30. Online tetap asli.
- HL_FPS_ALL=0 = perilaku v2.23. Belum terbukti: film dan audio di 60 Hz (v2.15 pernah layar hitam), kecepatan menu.

## v2.23 - belum di-build / dites HP
- Master Mode jalan bebas: vblank 60 Hz + divider 2 = 30 (dulu PAL 25). Percakapan, film, menu tetap PAL.

## v2.22 - belum di-build CI / dites HP
- recomp/un5fps: 842 dari 1764 titik patch UN5-Recomp (GPL-3) + modul sendiri, faktor = gambar per detik / 25. Aktif hanya saat fight. HL_RAIDEN=0 = cara v2.21. Hapus folder itu = build tanpa patch.
- Log CI `un5k ...: N applied, M skipped` menunjukkan berapa yang benar-benar menempel.
- Belum: titik yang butuh modul asli (222), widescreen tidak diambil, mode di luar fight.

## v2.21 - belum di-compile Android / dites HP
- Menu FPS 120 (uji): fight di vblank 120 Hz, divider 1, dt 1/120, faktor 0x311680 x 50/120; turun ke 60 lalu 30.
- patches/0116: HL_VBLANK_US juga mengubah periode siklus EE.
- Kecepatan hanya dikoreksi di dua titik: timer/efek per frame bisa kecepetan. Di luar fight tetap PAL. Belum: konversi NTSC + patch per fungsi (cara Bit.Raiden).

## v2.20 - belum di-compile Android / dites HP
- Frame gen ikut vblank 60 Hz saat fight (dulu selalu dihitung 20000 us). 60 + 2x = 120 gambar/detik di layar 120 Hz; logika tetap 60.
- 120 fps logika asli belum: butuh konversi PAL->NTSC + patch per fungsi (UN5-Recomp), dan HP masih 20-35 fps di fight.

## v2.19 - cek compile + tes pacer di PC, belum di-build APK / dites HP
- Fight offline selalu di vblank 60 Hz: menu 60 = divider 1 (turun ke 30 kalau HP tidak kuat), menu 30 = divider 2. Tidak ada 25/50 di fight.
- Di luar fight tetap PAL. Koreksi kecepatan: dt 1/60 atau 1/30, faktor 0x311680 x 50/60. Belum terbukti lengkap.
- HP di bawah 30 fps = slow motion (belum ada delta time penuh).

## v2.18 - cek compile hl_game.cpp + tes pacer di PC, belum di-build APK / dites HP
- 60 FPS saat fight (menu FPS 60): vblank 60 Hz + divider 1 hanya selagi fighter jalan; intro/film/loading/menu tetap 50 Hz.
- Kecepatan: dt 0x22f1c0 = 1/60, faktor 0x311680 (yang disimpan ke +0x1AC) x 50/60. BELUM terbukti mencakup semua gerak.
- HP tidak kuat: turun ke 50 (step 1), lalu ke 25 asli. Online selalu asli. Menu FPS 30 = mati.
- Cek log: `[fps60] v2.18 ... speed terpasang`, `[gs-crt] video mode 2`, `[fps60] t=... hz60=1 step=1`.

## v2.17 - tes layout/story di PC, belum di-build / dites HP
- Layar 2D (loading, VS, transisi, menu) tidak lagi disempitkan ke 4:3 per draw: sekarang penuh (melebar). Adegan 3D non-wide ikut melebar. HL_2D_43=1 = perilaku lama.
- Perekam PGO: profraw tidak lagi menumpuk (tulis ke .part lalu ganti).
- Log `[story]` menambah headRefs/headRefAt (data untuk memindahkan blok dialog). Teks story BELUM bertambah.
- Belum: Rasengan/objek hilang, bayangan hitam, teks tembus, story Indonesia penuh, 60 FPS.

## v2.16 - belum di-build / dites HP
- Eksperimen 60 Hz (fps60.py + vblank 60) dicabut: log HP v2.15 layar hitam di intro, bacaan film kedua berhenti di lbn 0x8e5a9. Penyebab belum terbukti.
- Build lama (log 11.09, vblank 50 Hz) sampai ke fight. Kalau v2.16 masih hitam, periksa perubahan v2.07-v2.14.
- Masih PEREKAM PGO. profraw dari v2.15 jangan dipakai (hanya intro).

## v2.15 - tes skrip di PC, belum di-build / dites HP
- story.py: baris yang kepanjangan dipendekkan (kata baku) supaya muat; jumlahnya tercetak di log CI. Repack tetap mati.
- recomp/android/pgo/RECORD dikembalikan (build ini PEREKAM, lebih lambat). Branch fps60 masuk pemicu CI.
- BuildInfo.kt disamakan lagi dengan version.properties (sebelumnya 2.08).

## v2.14 - belum di-build / dites
- Menu: hanya FPS (30/60) + Frame Generation. "Unlock 60 FPS" dihapus, pacer lama selalu mati.

## v2.13 - EKSPERIMEN 60 Hz, belum di-build / dites
- recomp/patches/fps60.py (3 kata ELF) + vblank 60 Hz di build.yml. Unlock 60 di menu harus Mati.
- Belum: skala overlay/cutscene; mode divider 2 jalan 1,2x; HP lambat = slow motion.

## v2.12 - build PEREKAM PGO (lebih lambat, sementara)
- Frame berat: EE ~36 ms (kode game hasil recomp), build belum pernah pakai PGO.
- Alur: main 1 fight, salin files/pgo/*.profraw terbaru, gzip ke recomp/android/pgo/, hapus RECORD, push.
- 60 fps belum: logika PAL 50 Hz.

## v2.11 - belum di-build / dites HP
- HP user: menu 50 fps, fight 20-35 tidak stabil, audio kresek.
- Fight dikunci 25 setelah 2x gagal 50. AAudio melambat saat antrean tipis (anti kresek).
- Belum: kurangi beban VU1/GS (perlu profil HL_PERF saat fight), IOP native.

## v2.10 - tes governor PC, belum di-build / dites HP
- 60 FPS: pacer lama mengukur vsync (selalu 20 ms) sehingga HP lambat jadi slow motion. Sekarang `Governor` mengukur frame logika; 50 fps bila sanggup, selain itu 25 fps asli.
- Belum: IOP native (pemutar bank/sequencer), delta time penuh.

## v2.09 - belum di-compile / dites HP
- Rasio dipaksa "Penuh" sekali (`fill_v209`) supaya aturan 21:9 per-draw tidak jalan. Gambar jadi melar.
- Menu Online: daftar satu kolom, lebih kecil, tema oranye menu utama.
- Belum: stuck NPC, 60 FPS, story Indonesia, full native.

## v2.08 - cek tipe Kotlin (stub) lulus, belum di-build APK / dites HP
- Menu pengaturan dibuat ulang mengikuti mockup 1344x756 (`MenuSkin.kt`, `assets/menu/`). Layar lebih lebar: kiri rata kiri, kanan rata kanan.
- Musik jadi ikon sendiri di kanan atas, tidak ada lagi di MANAGER. TAMPILAN: rasio, FPS, bahasa; opsi grafis pindah ke GRAFIS. L1/R1 kini ganti tab.

## v2.07 - belum di-compile Android / dites HP
- MANAGER > Rekam Bug: log `[rekam]` tiap draw besar yang berbeda (dipakai untuk memperbaiki kotak putih, Winner, Start Battle, loading).
- Musik: satu baris di MANAGER, langsung buka pemutar. `MusicTab.kt` dihapus.
- Belum: perbaikan gambar rusak, stuck NPC, FPS, story penuh.

## v2.06 - belum di-compile
- TAMPILAN memuat resolusi, batas FPS, unlock 60, frame generation. Label ganda dibuang.
- Log `[box]` untuk kotak putih (kuota sendiri, termasuk bertekstur). Tag pacer kini v2.06.

## v2.05 - belum di-compile
- Quad putih polos setinggi layar saat fight dibuang (bukan dilebarkan). Kalau kotak putih masih ada, sumbernya draw bertekstur.

## v2.04 - tes layout PC lulus, belum di-compile Android / dites HP
- Paksaan v2.03 (Penuh, frame gen mati) dibatalkan.
- 21:9: salinan frame yang di-zoom/goyang dan scissor kotak 4:3 dilebarkan; garis gelap loading >=16 px tidak disempitkan.
- Frame gen mulai 1x, naik hanya kalau HP sanggup.
- Belum terbukti: tanpa data gambar momen itu, aturan 21:9 berdasarkan ukuran di screenshot.

## v2.03 - belum di-compile
- Default Penuh + frame gen mati + render 1x, diterapkan sekali lewat `mig_203` (GameActivity). Menghindari kotak 4:3 dan garis loading dari penyempitan 21:9.
- Belum: 21:9 tanpa kotak, FPS 60 stabil (VU1/GS).

## v2.02 - belum di-compile
- Log [mm-diag] dibuang. Story repack dimatikan (dugaan stuck NPC). Island tanpa izin overlay. Setting 6 tab ringkas.
- Belum: tengah layar putih/4:3 (ultimate, winner, start battle, jutsu), garis loading Master Mode, FPS stabil, frame gen.

## v2.01 - belum di-compile
- Menu game: layar penuh, tab dan nilai pakai ‹ ›, petunjuk tombol PS2, tab Musik (`engine/MusicTab.kt`). Tema tetap oranye.
- Belum: tulis ulang Dynamic Island + pemutar penuh, hapus sisa liquid glass.

## v2.01 - belum di-compile
- Menu game: layar penuh, tab dan nilai pakai ‹ ›, petunjuk tombol PS2, tab Musik (`engine/MusicTab.kt`). Tema tetap oranye.
- Belum: tulis ulang Dynamic Island + pemutar penuh, hapus sisa liquid glass.

## v2.00 (2026-12-27) - cek sintaks di PC, BELUM di-compile Android / dites HP
- Banding PAL vs JP (SLPS_258.37): setter vsync per gambar PAL `0x1076a0` = JP `0x107560`; keduanya mengisi 2 di tempat yang sama (PAL `0x1e6dac`, JP `0x1e11c4`). Secara statis JP juga 30 fps di mode itu, jadi kode JP bukan jalan pintas ke 60.
- Konstanta waktu beda hanya di ELF: `0x267e9c`, `0x27c85c`, `0x2fa7d0` (1/25 vs 1/30, argumen f13 ke `0x22f1c0`), `0x1e59a4` (1/50 vs 1/60, belum ditangani). BTL/ADV/ETC tidak ada yang cocok beda.
- `fps60.inc`: hook `0x22f1c0`, dt 0.04 -> 0.02 saat step=1. Cek log `[fps60] dt 0x22f1c0`.

## v1.99 (2026-12-27) - lulus tes PC, BELUM di-compile Android / dites HP
- Story Indonesia: `hl_story.h` menyusun ulang tiap blok dialog (panjang blok tetap), sisa ruang baris pendek dipakai baris panjang. Baris yang tetap tidak muat tetap Inggris. Tes: `tools/textid/test/story_test.cpp`.
- Asumsi: game membaca baris berurutan lewat `#` (log v1.96: refs=0). Kalau dialog tertukar/kacau di HP, ini penyebabnya.
- Temuan: `hl_nominum_vu1.cpp` tidak dipakai (log `[nvu1] stubbed`), jadi optimasi memcmp 16 KB di sana TIDAK berguna. Coret dari daftar.
- Cek HP: log `[story] ... repack replaced=N long=M`, tag `[fps60] pacer v1.99`.

## v1.98 (2026-12-27)
- **Tampilan Menu Game (`GameMenuHost.kt`) diubah dari liquid glass ke matte oranye ala lobby:** hapus `RenderEffect.createBlurEffect(28f)` dan lapisan putih transparan; ganti ke panel solid matte `#140F12 → #0E0A0C` dengan border oranye `#55FF8A1E` dan indikator tab aktif oranye solid `#FF9B3A → #FF8A1E`. Selain sesuai tema oranye, ini juga menghilangkan beban blur GPU saat membuka menu.
- **Otomasi `tools/disc/jp_elf.zip` di CI (`.github/workflows/build.yml`):** ditambah langkah ekstrak & cek lokal `tools/disc/jp_elf.zip` ke `build/disc_jp/` setelah `un5_code.zip`.
- **Audit mutex `surface detached` (`hlgs_vk_backend.cpp`):** terverifikasi bahwa `surfaceChanged()`, `surfaceDestroyed()`, dan `vsync()` (yang memanggil `vkAcquireNextImageKHR` & `vkQueuePresentKHR`) sudah sama-sama memegang `m_impl->stateMtx` (baris 3792, 3821, 4324), sehingga tidak ditambah kunci ganda yang berisiko deadlock.
- **Tag `fps60.inc` dinaikkan ke `v1.98`.**
- **Catatan jujur (belum tuntas di v1.98):**
  - WINNER (`744904.jpg`): potongan tajam pada portrait iblis hijau/oranye berasal dari batas quad/UV asli PS2; butuh capture log draw WINNER (`tbp`/`xy`/`uv`) khusus untuk menentukan apakah perlu fade alpha di tepi quad atau penyesuaian UV.
  - Belum dikerjakan: tekstur Rasengan hilang (`744903.jpg`), menu memantul ke menu utama, aspek lingkaran VS yang berubah-ubah, patch per-alamat `fps60_sites.h` memakai data `[fps]` v1.96, optimasi VU1/`GS_CSR`, mixing native IOP/SNDBASE, dan relokasi pointer teks Story supaya `> 1.383` baris muat bahasa Indonesia.

## v1.97 (2026-12-27)
- **Fix `dr_fps60=1` tetap `unlock=0` di log v1.96:** `fps60.inc` tidak lagi menyimpan `static const bool on` dari `getenv("HL_FPS60")` (yang bisa macet di `0` saat activity relaunch dalam proses yang sama). `nsun5_main.cpp` sekarang menimpa `HL_FPS60` dengan `overwrite=1` dari `nsun5_config.txt` dan mencatat `nsun5: dr_fps60=%d -> HL_FPS60=%s`. Tag log dinaikkan ke `[fps60] pacer v1.97`.
- **Fix Start Battle putih solid bawah & siluet karakter (`744883.jpg` / `W[1253]`):** pada log v1.96, quad `W[1253]` (`tme=0 zw=0 rgba=(255,255,255,255) x=0..512 y=0..447.9`) lolos karena `inOpeningFight` melewati pelembutan sementara `isStartBattleWhiteVeil` hanya mengecek `a < 128`. Sekarang `isStartBattleWhiteVeil` juga menjatuhkan veil putih solid (`a >= 220`, `!tme`, `!depthWrite`, `pendingDraws >= 8`) selama 240 frame awal fight. Ditambah tes regresi `W[1253]` di `layout_test.cpp`.
- **Fix Ultimate Jutsu flash putih (`744902.jpg` / `whiteTri[0][v16]`):** pada log v1.96, `whiteTri[0][v16]` sudah melebar ke `x=0..512` (`y=-47.5..400.4`), tetapi `a=0` dengan `blend=1 (src=2, dst=3)` tidak ikut dilembutkan dan quad yang bergeser vertikal bisa diperas saat `wideCam=0`. Sekarang pelembutan ikut mencakup `blendSrc=2 && blendDst=3` dan `isFullBg` mencakup tinggi `>= 432`.
- **Catatan jujur hasil tes v1.96:**
  - Story sudah tampil bahasa Indonesia (`744905.jpg`: "Nenek: Apa kamu sempat melihat anak kecil di sekitar sini?"), tetapi sebagian kalimat masih Inggris karena baru `1383/4223` terjemahan yang muat di panjang byte asli.
  - WINNER (`744904.jpg`): latar kuning sudah penuh 21:9 (`[winner] v9510 tarik penuh ON`), tetapi potongan tajam pada portrait iblis hijau/oranye berasal dari batas quad/UV asli PS2 (bukan scissor 4:3).
  - Belum selesai (cicilan berikutnya): patch per-alamat `fps60_sites.h` memakai data `[fps]` v1.96, optimasi VU1/`GS_CSR`, mixing native IOP/SNDBASE, otomasi `jp_elf.zip` di CI, dan mutex penuh surface detached (`libvulkan.so+0x2bdd0`).

## v1.96
- **`jp_elf.zip` (`SLPS_258.37` + `SYSTEM.CNF`) lokal di source:** disalin ke `tools/disc/jp_elf.zip` berdampingan dengan `un5_code.zip` untuk referensi/tooling patch 60 Hz NTSC→PAL. Belum dipakai otomatis oleh `build.yml`.
- **Versi:** `version.properties` dan `BuildInfo.kt` naik ke `1.96` / `96`.

## v1.95
- **`dialog.zip` & `un5_code.zip` lokal di source:** disalin ke `tools/textid/dialog.zip` (126 KB) dan `tools/disc/un5_code.zip` (2.8 MB). `.github/workflows/build.yml` sekarang membaca file lokal terlebih dulu dan hanya fallback ke release `iso-private` kalau tidak ada. Release `iso-private` aman dihapus untuk repo private (hapus kedua file lagi sebelum rilis publik).
- **Versi:** `version.properties` dan `BuildInfo.kt` naik ke `1.95` / `95`.

## v1.94
- **IOP/SNDBASE native slot table (`recomp/android/host/game/iop_native/snd_base.inc`):** ditambah tabel `BankSlot slots[16]` yang mencatat `headerAddr`, `headerSize`, `bodySize`, `param16`, status `loaded` / `bound` pada perintah `0x9210`, `0x9400`, `0x9050`, dan `0x00a0`, lengkap dengan helper `activeSlotCount()`.
- **Unit test baru (`tools/iop_test/snd_base_test.cpp`):** lolos di PC (`ALL PASS`) menguji `sdrdrv 0x8010`, `SNDBASE 0x9212`, `0x9052`, dan `0x00a2` dengan ukuran bank 0 nyata dari `SNDDATA.BIN` (`0x0007CAC0`).
- **Audit `hl_nominum_vu1.cpp`:** ditemukan `memcmp`/`memcpy` 16 KB per transfer VIF1 saat `!sharedCode`/`!sharedData`, sengaja belum diubah tanpa flag `codeDirty` yang terverifikasi agar tidak memicu bug tekstur/geometri basi.
- **Versi:** `version.properties` dan `BuildInfo.kt` naik ke `1.94` / `94`.

## v1.93
- **Tabel patch 60 FPS PAL terstruktur (`recomp/android/host/game/fps60/fps60_sites.h`):** seluruh **1.417** kandidat site ELF (`SLES-55605`) dan **1.432** kandidat site Battle overlay dimasukkan sebagai tabel C++ terverifikasi (`kElfSites`, `kBtlSites`) plus helper `hl_fps60::deltaScale(actualPeriodMs, basePeriodMs)` (clamp `[0.25, 2.0]`) sebagai fondasi migrasi bertahap delta-time tanpa asal menimpa semua alamat.
- **Tema warna orange menyeluruh:** `MenuTheme.kt` (`0xFFFF9426`), `GameMenuHost.kt` (`0xFFFF8A1E`), dan `RxlUi.kt` (`0xFFFF8A1E`) sudah orange. Latar `colors_launcher.xml` ikut diganti dari biru gelap (`#04091A`) ke gelap hangat (`#0E0A0C`).
- **Versi:** `version.properties` dan `BuildInfo.kt` naik ke `1.93` / `93`.

## v1.92
- **Bersih-bersih total (sesuai permintaan):**
  - Folder `app/src/main/java/nsun5/port/launcher/` (22+ file Kotlin UI loby lama yang tidak dipakai) **dihapus** setelah diverifikasi 0 referensi dari luar `launcher/`.
  - Semua icon biru lama (`*blue*`) **dihapus**, `MainActivityBlue` / `MainActivityOrange` alias dihapus. `nsun5.port.MainActivity` sekarang langsung menjadi `MAIN/LAUNCHER` dengan icon **orange** tunggal.
  - Semua font `kanit_*.ttf` dipindahkan ke **1 tempat**: `app/src/main/assets/fonts/`, folder `app/src/main/res/font/` dihapus, dan 5 file Kotlin (`RxlUi.kt`, `NinjaPadView.kt`, `MainActivity.kt`, `TrainingQueue.kt`, `OnlineGame.kt`) diubah ke `Typeface.createFromAsset`.
- **Unlock 60 FPS tersambung langsung ke menu:** `SettingDefs.kt` sekarang menampilkan toggle **Unlock 60 FPS** (`dr_fps60`), dan `nsun5_main.cpp` memetakan `dr_fps60` ke `HL_FPS60` (dipakai pacer GodHand `fps60.inc` dengan hook `0x105EE0` yang selalu terpasang sejak v1.91).
- **Terjemahan Story Bahasa Indonesia tanpa batas waktu sempit:** `tools/textid/story.py` menerima `HL_TEXT_MINUTES=0` (tanpa potong waktu) dan `.github/workflows/build.yml` diset `HL_TEXT_MINUTES: "0"` dengan `timeout-minutes: 45`.
- **Versi:** `version.properties` dan `BuildInfo.kt` naik ke `1.92` / `92`.

## v1.91
- **Langsung masuk ke game tanpa loby:** `AndroidManifest.xml` sekarang mengarahkan kedua launcher alias (`MainActivityBlue` / `MainActivityOrange`) langsung ke `nsun5.port.MainActivity` (layar engine yang otomatis minta ISO pertama kali lalu langsung masuk game). Kode Kotlin loby lama belum dihapus fisik agar build GitHub Actions tidak putus.
- **Perbaikan hook `fps60` / GodHand catch-up:** `recomp/android/host/game/fps60/fps60.inc` sebelumnya langsung `return` saat `HL_FPS60=0`, sehingga `0x105EE0` tidak pernah ter-hook bahkan ketika catch-up `waitDiv=1 / step=2` aktif. Sekarang hook `0x105EE0` selalu terpasang dengan aman (hanya override return value saat `g_on == true`).
- **Terjemahan Story Bahasa Indonesia di GitHub Actions:** `tools/textid/story.py` sudah terverifikasi mencocokkan **4.295 baris dialog** dari `dialog.zip` dan sudah terpasang di `.github/workflows/build.yml` (cache `story-v1-*`). Waktu per run dinaikkan dari 4 menit menjadi 8 menit (`HL_TEXT_MINUTES: "8"`). Pastikan `dialog.zip` ada di release `iso-private`.
- **Versi:** `version.properties` dan `BuildInfo.kt` naik ke `1.91` / `91`.

## v1.90
- **Akar masalah versi selalu `1.50` di Settings**: `app/src/main/java/nsun5/port/BuildInfo.kt` masih hardcoded `ENGINE_VERSION = "1.50"` dan `VERSION_CODE = 87`, dan `version.properties` ternyata kosong (0 byte). Keduanya sekarang diisi `1.90` / `90`.
- **Akar masalah di `nsun5.log.txt` terbaru**: log HP masih berasal dari build lama (~v1.81/1.82: terlihat `diag_v180.try`, `diag_v181.done`, `[mm-choose] v9216`). Perubahan v1.88–v1.89 belum sempat ter-compile/ter-install di HP.
- **Bug #4 (kotak putih Ultimate Jutsu)**: ditemukan tepat di log `whiteTri[0][v16]: p0=(111.2,-47.5) p1=(111.2,400.4) p2=(623.2,-47.5)`. Karena `y1=400.4 < 440`, `unnarrowFullScreen` melewatinya. Sekarang syarat tinggi memakai `y1 - y0 >= 432` dengan batas `y0 <= 8 && y1 >= 392` sehingga flash yang tergeser kembali melebar penuh `0..512` (menutup sisi merah gelap kiri/kanan).
- **Bug #9 (pilihan Batas FPS)**: `SettingDefs.kt` sekarang hanya menampilkan `30` dan `60` (FPS lebih tinggi dicapai lewat pengali Frame Generation `2x/3x/4x`). `GameActivity.kt` tetap memilih refresh rate layar sesuai `fps_mode * framegen` (maks 144 Hz).
- **Pengujian PC**: `layout_test.cpp` (termasuk regresi eksak `whiteTri[0][v16]`), `fps60_pace_test.cpp`, `run_pace_test.sh`, `run_bank_test.sh` lolos. Full APK/Kotlin/Vulkan belum dikompilasi di PC ini.
- **Belum diubah di v1.90**: konsolidasi ulang seluruh UI launcher ke dalam menu setting in-game (risiko tinggi memutus build Kotlin tanpa compiler Android di sandbox); optimasi `GS_CSR` ala GodHand masih tahap rencana berikutnya.

## v1.89 (tes PC lolos, belum di-compile Android / dites HP)
Adaptasi arsitektur pacing 60 FPS dari `GodHand-PS2Recomp-main` (tanpa copas kode, disesuaikan ke PAL 50 Hz NSUN5):
- **`host/game/fps60/fps60.h` + `fps60.inc` (`hl_fps60::Pacer`)**:
  - **Mode unlock (`HL_FPS60=1`):** jalan di `step=1` (50 Hz native saat fight). Jika jam dinding tertinggal `> 8 ms`, otomatis turun sementara ke `step=2` supaya game tidak pernah slow-motion.
  - **Mode normal (30 / 25 fps, `divider=2`):** jika HP tertinggal, hanya membuang vblank kosong duplikat (`waitDiv=1`, `step` tetap `2`) agar kecepatan dunia tetap 1.0x tanpa merusak fisika.
  - **State `gp` vs `ev` dipisah** agar cutscene tidak melompat di depan audio ADX.
  - Lonjakan pause/loading `>= 100 ms` diabaikan agar tidak memicu catch-up burst.
- **Tes baru:** `tools/gsown_test/fps60_pace_test.cpp` (**ALL PASS**, `-Wall -Wextra`).
- Semua perbaikan **v1.88** (Bug #1–#6, `hl_story_id.h` 12 baris pembuka Konoha, `bank_test` 73/73 bank `SNDDATA.BIN`) ikut terbawa.
- **Belum beres (jujur):**
  - Menukar mesin FPS Eropa pakai versi Jepang 60 Hz membutuhkan **file ELF/ISO versi Jepang** (belum ada di arsip).
  - Delta-time penuh per field (`fps60_sites_BTL.csv`: timer ronde, hitstun, posisi vs kecepatan) belum dipetakan satu per satu.
  - IOP full native 100% (lepas `ps2xIOP`) masih menunggu penyambungan pemutar bank `SNDDATA.BIN` ke mixer `modhsyn`.
  - Sisa ~4.283 baris dialog cerita perlu diterjemahkan CI (`tools/textid/story.py`).
  - Kompilasi Android APK + profil VU1 di HP belum dilakukan.

## v1.88 (tes PC lolos, belum di-compile Android / dites HP)
Perbaikan langsung dari 6 screenshot (`744722`–`744776`) + `TEST.zip` (base v1.87) + `SNDDATA.BIN`:
- **Bug #1 (transisi Mode Select):** `host/game/mode_select.inc` memajukan `state=6->7` saat `msgId==0` agar tidak memantul ulang ke menu pemilihan mode saat masuk Master Mode.
- **Bug #2 (WINNER `744776.jpg` terpotong vertikal):** `hlgs_layout.h` (`expandResultScissor`) + `hlgs_vk_backend.cpp` membuka scissor 4:3 ke `0..511` saat `stretch` aktif supaya potret hijau/oranye tidak terpotong di batas 4:3.
- **Bug #3 (Start Battle `744772.jpg` putih transparan):** `hlgs_vk_backend.cpp` tidak lagi melembutkan quad putih saat `inOpeningFight` (240 frame awal fight) dan `isStartBattleWhiteVeil` memeriksa `d.key.blendEnable` (menangkap selubung putih bawaan maupun hasil konversi).
- **Bug #4 (Ultimate Jutsu `744775.jpg`/`744774.jpg`):** `unnarrowFullScreen` tetap melebarkan kilatan tengah ke `0..512` tanpa menulis `depthWrite=true`.
- **Bug #5 (Master Mode loading `744723.jpg` garis hitam kiri-kanan):** `isLoadingHorizontalWipe` mencegah bar hitam tepi layar dijepit oleh `hs` ke tengah 4:3.
- **Bug #6 (Story masih Inggris `744722.jpg`):** `hl_story_id.h` di v1.87 ternyata kosong (7 baris). Di v1.88 sudah diisi 12 baris pembuka Konoha/Old Lady terverifikasi dari `dialog.zip` (`gz_11108000.bin`, hash FNV-1a cocok, `len <= orig_len`) + `tools/textid/story.tsv`. Sisa ~4.283 baris diterjemahkan CI (`tools/textid/story.py`).
- **IOP / SNDDATA.BIN:** `tools/iop_test/run_bank_test.sh` diverifikasi pada `SNDDATA.BIN` (22 MB): **73 bank, 0 gagal, 3.035 sampel, 2.325 program, 198.340 nada, `cocok_log=ya`**. Masih perlu penyambungan pemutar bank ke `modhsyn`/mixer dan pelepasan `ps2xIOP`.
- **60 FPS native:** masih memakai dasar v1.87 (`fps60.inc`, default mati `HL_FPS60`). Tahap 2 butuh pemetaan penulis offset posisi vs kecepatan di `BTL.BIN` (`fps60_sites_BTL.csv`).

# POINT.md: serah terima NSUN5 port Android (v1.79, 27 Des 2026)

## v1.84 (belum di-compile Android / dites HP)
- IOP: `iop_native/sndbank.h` (pembaca HD/BD + decoder PS-ADPCM). Tes PC: 73 bank, 3035 sampel; ukuran cocok dengan argumen 9210/9400 di log. Belum dipakai game.
- `snd_base.inc`: perintah = `fno & 0xfff0`; balasan muat bank = byte sampel (hanya jalur `HL_IOP_AUDIO_FULL=1`, jangan dinyalakan di HP: belum ada pemutar). Log `[snd]` argumen perintah SNDBASE.
- Dari SNDBASE.IRX: 00/20 modmidi#15 (nyala/mati), 30 modmidi#16, 110 = #16 lalu nyala, 40 pesan lewat modmidi#6, b0 modhsyn#10, 100 modhsyn#18. Nama fungsi Sony belum dipastikan.
- Berikutnya: pemutar (baca Prog/Sset/Smpl) + sequencer pengganti modhsyn/modmidi. IRX asli masih jalan.

## v1.87 (belum di-compile / dites di HP)
- 60 fps tahap 1 (pola God Hand, bukan datanya): `HL_FPS60=1` di hl_env.txt -> pembagi asli 1 saat fight (PAL: 50 gambar/dtk), tanpa menimpa memori; mundur otomatis kalau < 45 vsync/dtk. `hooks.inc` dan `dr_fps60` dibuang.
- Log `[fps60] ... c1c4 c4c4 anim` tiap detik: field yang naik 2x lipat dari normal perlu setengah langkah (tahap 2: sisip per instruksi di hasil recompile, mengikuti `config/fps60.toml` God Hand).

## v1.86 (belum di-compile / dites di HP)
- Dialog story ada di CCSF dalam DATA.CVM (63 berkas, ~4300 baris). `tools/textid/story.py` + `hl_story.h`; CI mengunduh `dialog.zip` dari release iso-private.
- Hanya terjemahan yang tidak lebih panjang dari Inggris yang dipasang. Log `[story]` (sep, refs) menentukan cara memasang yang panjang.
- Loading Master Mode: latar kuning berhenti di x~448 dari 512. Log `[white]` sekarang mencatat kuning juga.

## v1.85 (belum di-compile / dites)
- `sndbank.h`: `resolve(program, not, velocity)` (Prog/Sset/Smpl). Tes PC ke SNDDATA.BIN. Satuan detune dan ADSR belum diuji bunyi. Belum dipakai game.
- Log `[white]` untuk quad putih selayar (bug transisi, start battle, ultimate jutsu).
- Foto terbaru pemilik tampaknya dari sebelum v1.82: WINNER dan putih harus dites ulang di build baru.

## v1.83 (belum di-compile / dites)
- Selubung putih transparan saat start battle dibuang (240 gambar pertama fight). "Karakter nembus" belum disentuh.
- Bug transisi mode dan loading Master Mode: log `[2d]` cuma tiap 150 gambar, momen bug terlewat.

## v1.82 (belum di-compile / dites)
- WINNER: tarik penuh ditahan dari panel akhir ronde sampai fight baru / ganti overlay. Menu sesudah fight di overlay 1 mungkin ikut tertarik.
- Kilatan putih polos yang tidak sampai pinggir dilebarkan (`hlgs_vk_backend.cpp`).
- Laporan tes v1.81 yang BELUM beres: transisi menu->mode, start battle putih transparan + karakter tembus, loading Master Mode, dialog story Inggris (kalimatnya tidak ada di ELF/ADV/TEXTENG; cari file sumbernya di ISO), IOP native.
- `[diag]` fighter SELESAI direkam (6 sampel): bahan 60 fps sudah ada.

## v1.81 (belum di-compile / dites)
- v1.80 bikin 1-4 fps: `HL_VUVERIFY=1` menjalankan interpreter di tiap run VU. Dibuang. Jangan nyalakan otomatis lagi.
- Hasil v1.80: VU1 0 beda dari 180rb run. VU0 ada beda di entry 0xc00 (vf21, lebih dari 1 ulp): belum diselidiki.
- Lookup salah 0x105bb0/0x113e20 di fps60.inc dibuang. Rekaman fighter diulang (`diag_v181`).

## v1.80 (belum di-compile Android / dites HP)
- Layar hasil (panel akhir ronde): HUD/latar tidak dipersempit ke 4:3, ditarik penuh. Log `[winner]`. Pemilik mau lihat dulu; kalau tidak cocok, kembalikan (hapus `!m_impl->stretch...` di `hlgs_vk_backend.cpp`).
- Diagnostik sekali jalan (`diag_v180.*`): `HL_VUVERIFY=1` + `game/diag_fight.inc`. Mati setelah satu fight terekam atau 3 kali buka. Hapus kodenya setelah log diterima.
- Log `[rpc]`: argumen RPC suara, sekali per (sid, fno). IOP masih emulasi.
Baca file ini saja. Riwayat lama ada di `docs/HISTORI.md` (buka kalau perlu).

## Peta Update Resmi (disesuaikan per permintaan pemilik)
| Versi | Target | Status Jujur |
|---|---|---|
| **v1.74** | 50/60 FPS Asli Gerak Fighter (F3) | Kode selesai (`game/fps60/hooks.inc` diisi offset fighter `0xd69a80`, `.uppercase()` nilai `< ... >`, Frame Generation kembali, editor HUD toolbar baru). **Belum dites fight penuh di HP dengan delta-time aktif.** |
| **v1.75** | Sinkronisasi Waktu & Efek Battle (F4) | Hook C++ `0x105EE0` aktif di log HP (`[fps60] hooked divider getter 0x105EE0`), batas FPS maks `144` & pembulatan Hz (`60/90/120/144`). **Perluasan delta-time ke timer ronde/hitstun/QTE & uji stopwatch belum selesai.** |
| **v1.76** | IOP Audio Native Tahap 1 (I6 `sdrdrv` + I4 `SNDBASE`) | Telemetri & binding RPC `0x80000701` (`sdrdrv`), `0x12346` (`SNDBASE`), `0x90000200` (`CRI_ADXI`) **terkonfirmasi jalan di HP** (`sdr=2195 snd=12 adxi=43`). **Bypass `0x80d0/0x80e0` dicabut di v1.77 karena belum isi `recv`/`end_func` (potensi stall intro). IRX asli belum dimatikan.** |
| **v1.77** | IOP Streaming Native (I5 `CRI_ADXI`) & Lepas Emulator (I7) + Fix Kritis | **Update ini (belum di-compile Android / dites HP):** (1) Setting klik 1x pindah highlight biru, klik ke-2 baru ubah nilai (`SettingsScreenView.kt`); (2) Hapus setting FPS dobel (`Logika FPS Native` / `25 Asli`) — sisa **1 `Batas FPS` (30–144)** + **1 `Frame Generation` (Mati/2x/3x/4x)**; (3) Cabut bypass kosong `sdrdrv` `0x80d0/0x80e0` di `iop_audio.inc` agar intro FMV tidak stuck; (4) Guard `surfaceWindow = nullptr` & cek `attachedWindow/surface/swapchain` sebelum `vkAcquireNextImageKHR` & `vkQueuePresentKHR` (fix crash `libvulkan.so+0x2bdd0` saat `surface detached`). **Decoder ADX native & lepas `ps2xIOP/emulator` masih dalam tahap lanjut.** |
| **v1.78** | Perbaikan dari foto + log, verifikasi ADX | Lihat "v1.78" di bawah. Belum di-compile Android / dites HP. |
| **v1.79** | Frame Generation ala game PC, stabil di HP lemah | Lihat "v1.79". Belum di-compile Android / dites HP. |
| **v1.80** | Polish & persiapan rilis | Belum: sentuh langsung menu, edit layout + online dari launcher, keystore keluar repo, flag debug/auto-release, lisensi/kredit. |

## v1.79 (belum di-compile Android / dites HP)
**Arti setting (keputusan pemilik):** Batas FPS = gambar asli dari game, Frame Generation = pengali. 30 + 2x = sampai 60. Jangan diubah lagi.
- Dulu limit 30 mematikan Frame Generation. Diperbaiki.
- Dulu pilihan Frame Generation tidak terbaca saat game dibuka (env dibaca sebelum di-set; selalu 2x). Diperbaiki di `nsun5_main.cpp`.
- Layar diminta refresh sesuai limit x pengali (`GameActivity.preferRefresh`, `followDisplay`).
- HP lemah: pengali turun satu tingkat (4x->3x->2x->1x) kalau game melambat, naik lagi pelan-pelan (`FrameGenGovernor` di `hlgs_layout.h`). Adegan berat karena VU1 tetap dapat gambar tambahan.
- Fight (game 25 gambar/dtk): 2x=50, 3x=75, 4x=100 (kalau layar dan HP sanggup). Menu 50/dtk dengan limit 30: 2x=60.
- Tes PC: `tools/gsown_test/run_pace_test.sh` (kode pacing asli, jam simulasi) + `layout_test.cpp`. Log HP: baris `[pace]` menulis `framegen aktif/diminta`.

**Performa (dari log HP):** adegan berat 37-46 vsync/dtk (game melambat), VU1 14-18 ms, EE 5-10 ms, GS 6-8 ms. Penghambat utama VU1. Belum dioptimasi: perlu profil di HP.

## v1.78 (belum di-compile Android / dites HP)
Sudah (diuji g++ di PC):
- Kilatan/efek layar penuh yang tergencet ke kotak 4:3 saat fight dilebarkan lagi (`gsown/hlgs_layout.h`; dulu hanya 1 kotak yang pas). Tes: `tools/gsown_test/layout_test.cpp`.
- Batas FPS 144 dulu diam-diam jadi 60 (`nsun5_main.cpp`, `hlgs_export.cpp`, backend). Diperbaiki.
- Meter melewati batas (foto 171 FPS): pembatas sekarang pakai waktu nyata, juga untuk gambar tambahan.
- Decoder ADX (`cri_adxi.inc`) cocok bit per bit dengan acuan (ffmpeg, konvensi scale+1): `tools/iop_test/run_adx_test.sh`. Belum disambungkan ke streaming.

Belum beres (jangan dianggap selesai):
- **60 fps logika asli mati** (`HL_FPS60` saja). Skala di `fps60/hooks.inc` juga mengecilkan impuls kecepatan (lompat/pukulan bisa jadi lemah) karena offset posisi dan kecepatan belum dibedakan. Berikutnya: petakan penulis offset itu di BTL.BIN, skala hanya integrator.
- Fight tetap 25 gambar/dtk dari game (arti limit/pengali: lihat v1.79).
- IOP: SNDBASE/sdrdrv/ADXI masih emulasi; FILEIO/CDVD dan `ps2xIOP/emulator` belum dilepas. Perlu argumen RPC (belum diketahui).
- WINNER: gambar latarnya memang 4:3, tidak dilebarkan (nanti ketarik). Hitam di karakter, Master Mode berat, loading Master Mode: belum disentuh.

Tes HP: Ultimate Jutsu (kilatan putih & efek abu-abu penuh?), HUD tidak berubah, Batas FPS 144, meter tidak melewati batas.

## Aturan pemilik
- Balas bahasa Indonesia santai. Kirim **full source satu zip** + perintah push. POINT.md selalu diperbarui.
- Kerja **dicicil**, yang penting dulu. Tiap push harus terasa hasilnya; jangan push cuma untuk log/bug kecil.
- Build Actions jangan lama. Performa stabil, jangan naik turun, jangan terkunci 25 fps.
- Target **full native**. Jangan klaim beres sebelum dites di HP; bilang kalau belum di-compile.
- 100% = resolusi asli HP (2436x1080), jangan diturunkan. HUD/menu tidak boleh ketarik (acuan v1.7).
- Untuk performa jangan ambil dari Hidden Leaf. PotatoRecomp contoh cara saja, jangan copas.
- Setting bernama seperti game PC, tanpa dobel/istilah teknis. **Bahasa Game di Tampilan.** Launcher (`EngineRows.kt`) = menu game (`GameMenuHost.buildGraphicsTab`).

## Perangkat uji
TECNO LI7, Helio G99, Mali-G57 MC2, Android 15, RAM 12 GB, 2436x1080. Game: PAL (logika 50 Hz, gambar 25 fps saat fight).

## Peta kode
| Bagian | File |
|---|---|
| Recompile game (PS2Recomp `e563698` + patch) | `recomp/patches/`, `.github/workflows/build.yml` |
| Host, hook game, kamera | `recomp/android/host/nsun5_main.cpp`, `hl_game.cpp` |
| Renderer Vulkan (dipakai) | `recomp/android/gsown/hlgs_vk_backend.cpp` |
| VU1 native | `recomp/vu1_native/*.inc`, alat `tools/vu_native/` |
| IOP (suara/CD) | masih emulasi (ps2xIOP) |
| Teks Indonesia | `tools/textid/` (auto.py di CI), `host/hl_textid.h` |
| UI Android | `app/src/main/java/nsun5/port/` |
Butuh `un5_code.zip` di release `iso-private`.

## Mulai sesi baru (baca ini, jangan ulang riset)
1. Lampirkan zip full source terbaru, `un5_code.zip`, dan log/screenshot tes. Tulis: "Baca POINT.md, lanjut cicilan berikutnya."
2. Kerjakan **satu cicilan** yang belum dicentang (urutan di bawah). Yang sudah [x] jangan dikerjakan ulang.
3. **Tiap selesai build:** kirim zip full source, centang cicilan, tulis progres (apa yang berubah, sudah/belum dites), tulis "Berikutnya", perintah push.

**v1.61:** perekam field fighter `HL_FPSPROBE=1` (`host/hl_fpsprobe.h`, dites g++ di PC, belum di-compile Android / dites HP). Gameplay tidak berubah.
`0x223b80`/`0x223d40` = cek tabrakan, bukan integrator gerak. Alat: `tools/re/mipsdis.py`.
**Berikutnya:** baca log `[fps]` -> cari penulis offset tersebut -> hook delta time pertama (F3, default mati).

**Aturan push (27 Des):** build 30-60 menit, jadi JANGAN suruh push untuk perubahan kecil/alat. Kumpulkan sampai ada yang terasa.
Waktu terjemahan di CI dibatasi 4 menit (`HL_TEXT_MINUTES`). Mengubah build.yml membuat cache kode game dibuat ulang sekali.
Modul IOP tersisa cuma suara/streaming (lihat `docs/IOP_NATIVE.md`).

**v1.62:** log HP (APK lama, Frame Generation dinyalakan): gambar tambahan bikin game turun ke 41-47 vsync/dtk. Sekarang gambar tambahan mati 10 dtk kalau game melambat di atas 4%. Belum di-compile/dites.
**v1.63 (belum di-compile Android / dites HP):**
- Preset **Mode HP Kentang** dihapus dari launcher (`EngineRows.kt`) dan menu dalam game (`GameMenuHost.kt`). Semua pengaturan grafis manual.
- Jalur cepat rendah-beban di `hlgs_vk_backend.cpp`: saat `holdOff > 2` (game lagi melambat), renderer langsung `flushAndPresent()` tanpa swap/deep-copy `prevVerts`/`curVerts`/`curDraws`; saat `!extraNow` juga tidak lagi memanggil `motion.apply(1.0f)`.
- Saklar uji `HL_LOGIC50=1` di `hl_game.cpp` (default **mati**) untuk mengunci `gfx+1 = 1` (50 Hz native) saat battle (`overlay() == 1`). Belum ada delta-time per penghitung (`BTL.BIN` masih butuh log `HL_FPSPROBE=1`), jadi tanpa `HL_LOGIC50=1` kecepatan tetap 1.0x normal.
- Verifikasi statis `iop_modules.zip` selesai + I1 live dari log `nsun5_20261227_140025`.
**v1.64 (belum di-compile Android / dites HP):**
- Fix bug **layar putih stuck saat Ultimate Jutsu** (`hlgs_vk_backend.cpp`): hapus override `wAllOpaqueZ0 -> d.key.depthWrite = true` yang menimpa Z-buffer di `z=0` pada quad flash putih (padahal game menyetel `zmsk=1` / `depthWrite=false`). Sekaligus pastikan flash putih penuh (`bMinY<=8 && bMaxY>=440`) tidak menyusut jadi kotak 4:3 di tengah pillar merah.
- Semua perubahan v1.63 ikut terbawa: hapus preset **Mode HP Kentang** (`EngineRows.kt` & `GameMenuHost.kt`), jalur cepat *zero-copy* Vulkan saat `holdOff > 2`, skip `motion.apply(1.0f)`, dan saklar uji `HL_LOGIC50=1` (default mati).
Log `[rpc]` cuma dapat 200 baris (berhenti sebelum fight).

**v1.65 (belum di-compile Android / dites HP):** v1.64 + tabel handler CRI dan `tools/iop/cri_fno.py`. Override depth quad putih dikembalikan, bisa dimatikan dengan `HL_WHITEZ=0` di `hl_env.txt` (default 1). Fix `isFullWidthBar` tetap. Catatan v1.64 soal penghapusan override diganti oleh ini; penyebab layar putih **belum terbukti**.
Tes: Ultimate Jutsu dengan default, lalu `HL_WHITEZ=0`; bandingkan.
**Berikutnya:** hasil tes itu; I5 (handler CRI); log `[fps]` untuk F3; batas 200 baris `[rpc]`.

**v1.66 (belum di-compile / dites):** pemilik tidak mau isi `hl_env.txt` manual. Saklar di launcher tab Lanjutan: TES 1 (fix layar putih = `HL_WHITEZ=0`), TES 2 (`HL_FPSPROBE`), TES 3 (`HL_RPC_LOG`). Saklar uji baru selalu dibuat di launcher.

**v1.67 (belum di-compile / dites):** tes `HL_WHITEZ=0` di HP malah memunculkan lapisan putih, jadi renderer + `hl_game.cpp` kembali persis v1.62 dan semua saklar TES dibuang. Layar putih Ultimate Jutsu **belum fix**; `HL_LOGIC50` dan jalur holdOff v1.64 ikut dibuang.
UI: tab launcher = menu game (Tampilan, Grafis, Driver, Kontrol, Sistem), cadangkan save dibuang, sentuh layar game mati, ukuran 100% = skala 1.3 lama, opasitas bawaan 50%, editor HUD bergrid + snap, toolbar besar di tengah.
FPS 25: game PAL; gambar tambahan mati kalau game melambat (log `[pace]` 0-2 interpolasi). Belum diubah.

**v1.68:** font Inter pindah dari `assets/fonts` ke `res/font`; workflow `kotlin-check.yml` memberi tahu error Kotlin lebih cepat.

**v1.69 (belum di-compile):** satu font saja (Kanit, `res/font`); Inter dan Shojumaru dibuang.

**v1.70:** langkah 1 susunan ala HCTP/God Hand: `hl_game.cpp` dipecah ke `host/game/` dan `host/common/` (.inc, satu unit compile, isi identik byte per byte; perilaku tidak berubah, jangan push cuma untuk ini).
**Berikutnya:** (2) satu daftar setting untuk launcher dan menu game, (3) `host/game/fps60/`. Referensi = susunan engine, bukan copas.

## Target pemilik
Full native. Game tidak terkunci 25 fps: FPS mengikuti Batas FPS di pengaturan, waktu dan kecepatan tetap normal (delta time).

## Progres sekarang
| Bagian | Keadaan |
|---|---|
| FPS tampil ikut Batas FPS | v1.58, belum di-compile/dites. Gambar tambahan hasil interpolasi |
| Logika game di atas 25 langkah/dtk (delta time asli) | **Belum ada** |
| VU1 native | Selesai di kode (v1.56), belum dites HP |
| IOP native | I0 selesai (peta RPC + pengambil modul). Modul masih emulasi |
| D-pad baru + ikon, loading Master Mode | v1.57, belum dites |

**v1.60: hanya analisis (APK tidak berubah).** I1 bagian statis selesai, F2 baru daftar kandidat (`docs/FPS_DELTA.md`: BTL 705 penghitung +-1, 1405 akumulator float).
Permintaan pemilik 27 Des: IOP dan komponen lain full native 100%; buka kunci 25 fps dengan delta time, kecepatan tetap normal.

I1 masih menunggu log `HL_RPC_LOG=1`.

## Cicilan IOP native (prioritas pemilik sekarang, harus selesai)
Rincian dan alamat: `docs/IOP_NATIVE.md`. Modul dianggap selesai kalau: kode native aktif, IRX aslinya tidak dimuat, dan sudah dites di HP (suara/baca CD normal).
- [x] I0 (v1.59). Peta RPC dari ELF + `tools/iop/extract_modules.py` (dites dengan ISO tiruan).
- [x] I1 (27 Des, log `nsun5_20261227_140025`). SID `CRI_ADXI` terkonfirmasi `0x90000200` + seluruh `fno` aktif `0x12346`, `0x80000701`, `0x90000200` sudah dicatat di `docs/IOP_NATIVE.md`.
- [x] I2. Kartu memori sudah native sejak patch 0003 (mcman/mcserv HLE), begitu juga sio2man/padman.
- [ ] I3. Pad, FILEIO/LOADFILE/heap, CDVD (0x80000100, 1, 3, 6, 59x): pastikan semuanya native.
- [ ] I4. SNDBASE (0x12346, 0x12347) ditulis ulang native: bank SNDDATA.BIN, efek, voice SPU2.
  - Statis sudah (`docs/SNDBASE.md`): peta fno -> impor. Driver memakai 5 fungsi modmidi (4,6,14,15,16), modhsyn (4,6,7,10-15,18), libsd#11. Kurang: fno yang benar-benar dipakai + arti argumen (log RPC, APK yang sekarang sudah bisa).
- [ ] I5. CRI_ADXI (diduga 0x90000200): streaming ADX native (musik, suara).
- [ ] I6. sdrdrv/libsd (0x80000701) langsung ke SPU2 native.
- [ ] I7. Interpreter R3000 (`ps2xIOP/emulator`) tidak dipakai lagi dan thread IOP dibuang.

## Cicilan FPS (prioritas 2)
- [x] F1 (v1.58). Batas FPS = gambar per detik di layar. Setting Frame Generation dihapus (dobel). Game PAL 25 gambar/dtk, jadi hasilnya kelipatan 25 yang tidak melewati batas: 30 -> gambar asli saja, 60 -> 50, 90 -> 75, 120/240 -> 100 (tergantung refresh layar). Saat game tidak full speed, gambar tambahan mati. `HL_FRAMEGEN=1` di `hl_env.txt` mematikan.
- [ ] F2. Petakan loop update battle di `BTL.BIN` (base 0x6c6d00): penghitung per frame (`addiu +-1` ke struct), konstanta kecepatan/gravitasi/animasi. Hasil: daftar alamat di `docs/FPS_DELTA.md` + skrip di `tools/fps/`.
- [ ] F3. Hook delta time: skala = 25 / langkah per detik. Mulai dari gerak + animasi fighter, di balik `HL_LOGIC50=1` (default mati).
- [ ] F4. Skala penghitung waktu: timer ronde, cooldown, hitstun, efek, kamera, cerita/QTE. Uji durasi ronde = stopwatch.
- [ ] F5. Master Mode (ADV.BIN) dan menu (ETC.BIN).
- [ ] F6. Jadi default hanya kalau waktu per vsync cukup (di bawah 20 ms) dan kecepatan terbukti normal di HP.

### Hasil riset F1 (ELF SLES_556.05)
- gp = 0x617EF0. Struct grafis: `*(0x617AFC)`; byte +1 = vsync per gambar (2 = 25 fps).
- Getter pembagi: fungsi 0x105ee0. Dipakai di 0x105bb0 (disimpan sebagai langkah frame global `*(*(0x617B3C)+0)`) dan 0x113e20 (kurangi penghitung sebesar langkah).
- Langkah global itu cuma terbaca sekali (0x10561c, pola lewat gp). BTL/ADV/ETC tidak membacanya lewat pola itu.
- Fungsi 0x19ebf0 / 0x19f200 mengalikan gerak dengan pembagi (sudah sadar delta).
- Kesimpulan (dari pola statis, belum dibuktikan saat jalan): sebagian besar logika battle melangkah tetap per frame. Itu sebabnya pembagi=1 (v1.24) bikin free battle 2x. Delta time asli = patch per penghitung (F2-F4), bukan satu saklar. Hasilnya belum pasti bisa 100%.

## Cicilan lain (setelah FPS, atau kalau ada laporan tes)
1. [ ] **Hitam di karakter/tekstur.** Tes HP: Batas FPS 30 (tanpa gambar tambahan); lalu `HL_VUFAST=0` di `hl_env.txt`. Kalau hilang: cari blok jalur cepat yang beda dari interpreter (`HL_VUVERIFY`, `ps2_vu_fast.cpp`). Kalau tidak: penyebabnya di luar VU1 (GS/renderer).
2. [ ] FPS/delta time: lihat cicilan F di atas. VU1 Master Mode (log 14-28 ms per vsync) tetap harus diturunkan.
3. [x] VU1 native penuh (v1.56, belum dites HP). Tujuan lompatan JR yang tidak ada di dump masih diterjemahkan saat jalan.
4. [ ] Loading Master Mode: aturan kolom diubah di v1.57, tunggu tes HP + `psm` di log `[2d]`.
5. [ ] Layar WINNER terpotong kanan-kiri (gambar 4:3 di tengah).
6. [ ] Dialog cerita Inggris: cek screenshot + log CI "Translate game text"; di ADV.BIN tidak ada kalimat Inggris, TEXTENG.BIN berisi sebagian cerita.
7. [ ] Sentuh langsung semua menu; edit posisi tombol dan online dari launcher.
8. [ ] IOP native (ganti modul IRX satu per satu).
9. [ ] Sebelum publik: keystore keluar repo, HL_PERF dan auto release mati, lisensi/kredit.

## Tes HP yang ditunggu
- **Untuk I1:** (a) di Termux: `python3 tools/iop/extract_modules.py <ISO UN5> /sdcard/Download/iop_modules.zip`; (b) isi `HL_RPC_LOG=1` di `hl_env.txt`, main menu + 1 fight + Master Mode sebentar, Export Log, lalu hapus lagi baris itu (log besar, game melambat).
- v1.58: Batas FPS 30 lalu 60: angka/kehalusan, kecepatan game sama? bayangan/karakter melar?
- v1.57: D-pad baru; loading pindah area (kirim log `[2d]`).
- v1.56: hitam di karakter: `HL_VUFAST=0` di `hl_env.txt`.

## Riwayat singkat
- v1.59: hanya alat dan dokumen IOP (I0). APK tidak berubah, tidak perlu build.
- v1.58: Batas FPS mengatur gambar di layar; setting Frame Generation dihapus. Belum di-compile Android / dites.
- v1.57 (belum dites):
- Ikon pack baru (Naruto Storm, dengan badge tombol). L1 = gambar Kunai, R1 = gambar Support; fungsi tetap L1/R1.
- D-pad PS2 digital baru (`Ctl.CROSS_PAD`) di atas analog (fight dan campaign), 8 arah, bisa digeser/diedit. Analog tetap seperti dulu (arah + stik).
- Tombol menu dan pause diberi jarak (dulu menempel di layar 2436 px).
- Loading Master Mode: kolom 64 px di grid 64 diregangkan penuh walau tekstur bukan 32-bit. **Dugaan** (format tekstur belum terbukti); log `[2d]` sekarang menulis `psm`.
Tes HP: (a) D-pad baru di fight dan menu game; (b) layar loading pindah area, kalau masih kosong kirim log (baris `[2d]`); (c) HUD/menu tidak berubah.


## Kondisi v1.56 (semua BELUM di-compile Android / dites di HP)
- **VU1: 780 blok dari 48 program jadi fungsi native** (dulu 237). Satu fungsi per blok, `recomp/vu1_native/hl_vu_native_*.cpp` + patch 0115. Di PC x86: hasil identik dengan jalur cepat tanpa native (14.700 kasus, 0 beda), sekitar 17% lebih cepat dari tanpa native (belum dibandingkan dengan 237 blok). Regenerasi: `tools/vu_native/gen.py` (dump dengan `HL_VUNATIVE=0`).
- **Temuan penting:** harness PC menunjukkan jalur cepat VU beda dari interpreter (15% kasus yang tidak kena batas siklus). Belum dipastikan bug asli atau artefak harness (verifier bawaan PS2Recomp mengklaim sama). Tes HP: `HL_VUFAST=0` (lambat) lalu lihat hitamnya.
- Build: kode game di-cache (digenerate ulang hanya kalau patch/generator/file game berubah), cache link ThinLTO, renderer RR/DiligentCore tidak di-build, terjemahan tidak diulang. Build pertama tetap lama (mengisi cache); waktu sesudahnya belum diukur.
- v1.54: Bahasa Game pindah ke Tampilan; batas terjemahan 1200 huruf (teks cerita panjang).
- v1.53: tombol nyangkut diperbaiki (gestur menu hanya mengamati tap di area kosong di luar fight).

## Temuan sesi 27 Des (biar tidak diulang)
- Semua patch (kecuali 0111/0112) bisa di-apply ke zip PS2Recomp pemilik, jadi `ps2_vu_fast.cpp` bisa dipelajari/dites di PC.
- Di container PC hanya ada g++ x86 (tanpa clang/NDK): kode ARM tidak bisa di-compile di sana.
- Microcode VU1: 48 program di `SLES_556.05` (`tools/vu_native/extract.py`; satu program dimuat di alamat 768).

## Push
```bash
cd ~/n5 &&
unzip -qo /sdcard/Download/NSUN5-v1_79-full-source.zip &&
git add -A && git commit -m "v1.79" &&
git push origin full-native
```
`unzip` tidak menghapus file lama; file yang dihapus perlu `git rm`. v1.79 tidak menghapus file.

## Update v1.71 (27 Des 2026, belum di-compile Android / dites HP)
- **Step 2 (Setting tunggal):** `app/src/main/java/nsun5/port/data/SettingDefs.kt` jadi satu-satunya sumber daftar setting untuk launcher (`EngineRows.kt`) dan menu dalam game (`GameMenuHost.kt`). Mode HP Kentang tetap tidak ada.
- **Step 3 (`game/fps60/`):** tambah modul terisolasi `recomp/android/host/game/fps60/` (`fps60.h`, `fps60.inc`, `hooks.inc`) mengikuti pola God Hand `src/fps60/` tanpa mengubah `build.yml` (cache CI aman). Disambungkan ke `game/vsync.inc` di balik `HL_LOGIC50=1` / `HL_FPS60=1` (default mati).
- **Merge fix v1.64 ke v1.70 (`hlgs_vk_backend.cpp`):**
  - Hapus override `wAllOpaqueZ0 -> d.key.depthWrite = true` (fix layar putih stuck saat Ultimate Jutsu) dan pastikan quad flash putih layar penuh tidak menyusut jadi kotak 4:3.
  - Jalur *zero-copy* langsung `flushAndPresent()` saat `holdOff > 2` + skip `motion.apply(1.0f)` saat `!extraNow`.
- **I1 selesai (log HP `nsun5_20261227_140025`):** `CRI_ADXI` SID terkonfirmasi `0x90000200`, seluruh `fno` aktif `0x12346`, `0x80000701`, `0x90000200` sudah tercatat.

## Update v1.72 (27 Des 2026, belum di-compile Android / dites HP)
- **Tanpa `hl_env.txt`:** perekam `[fps]` di `game/input.inc` sekarang **jalan otomatis 1 window saja (250 sampel ~10 detik saat fight pertama)** lalu **langsung mati sendiri**. Pemilik cukup main 1 fight lalu Export Log, tidak perlu edit file env apa pun.

## Update v1.73 (27 Des 2026, belum di-compile Android / dites HP)
- **Export Log dirapikan (`LogExport.kt`):** selalu simpan ke **`sdcard/Download/nsun5.log`**. Log lama dihapus dulu lewat `MediaStore` sebelum ditulis ulang agar selalu menimpa dan tidak pernah dobel (`nsun5 (1).log`). Label di `GameMenuHost.kt` & `MainActivity.kt` diperbarui.
## v1.74 (Native Battle FPS & Delta Time F3 + UI/Grafis Fix)
- **F3 `game/fps60/`**: `hooks.inc` diisi offset `[fps]` asli dari `nsun5.log.txt` (fighter `0xd69a80`: `+0x1c8, +0x1cc, +0x1d0, +0x1ec, +0x1f0, +0x1f4`, plus catatan counter `+0x1c0, +0x1c4, +0x1e4, +0x1e8, +0x4c4`) dengan redaman delta aman saat `HL_LOGIC50=1` / `HL_FPS60=1`. `hl_fps60::onFighterTick(...)` dipasang di `game/input.inc`.
- **Setting UI (`SettingsScreenView.kt`)**:
  - Klik baris langsung mengubah nilai di klik pertama sekaligus memindahkan highlight biru (tanpa harus klik 2x).
  - Semua teks di dalam `< ... >` dipaksa huruf kapital (`.uppercase()`).
  - Area sentuh tombol `<`, `>`, dan teks nilai diperlebar agar tidak meleset.
- **Frame Generation (`SettingDefs.kt`, `hlgs_vk_backend.cpp`)**:
  - Opsi **Frame Generation** (`Mati`, `2x`, `3x`, `4x`, default `2x`) dikembalikan ke `SettingDefs.GRAPHICS` sehingga muncul lagi di launcher & menu dalam game.
  - `frameGen()` sekarang benar-benar membaca `g_liveFrameGen` dari setting aplikasi (sebelumnya diabaikan).
  - Ambang jitter & hold-off dilonggarkan (`102%/104%` → `120%/130%`, `500` → `75` vsync) agar interpolasi tidak terus mati di Helio G99.
- **HUD Layout Editor (`NinjaPadView.kt`)**:
  - Toolbar editor didesain ulang jadi pill glass gelap di atas-tengah (tidak menutupi tombol), dengan grup **UKURAN** (`− 100% +`) dan **OPASITAS** (`− 60% +`), tombol `TAMPIL/SEMBUNYI`, `RESET`, dan `SELESAI` hijau.
- **Perbaikan kliping 4:3 (`hlgs_vk_backend.cpp`)**:
  - Melonggarkan `isFullBg`, `isFullWidthBar`, dan `isFmvStrip` agar background layar penuh / cut-in (Title, WINNER, START BATTLE, close-up & flash Ultimate Jutsu) tidak terjepit ke kotak 4:3.
- **Status build**: perubahan kode belum di-compile / di-test di HP dalam container Linux ini.
## v1.75 (Native C++ 50/60 FPS Hook ala God Hand + Max 144 Hz + Fix Cut Putih/Texture)
- **Hook C++ Native ala God Hand (`game/fps60/fps60.h`, `fps60.inc`, `vsync.inc`)**:
  - `hl_fps60::installHooks(runtime)` dipasang di inisialisasi `game/vsync.inc`, meng-hook langsung fungsi getter divider `SLES_556.05` (`0x105EE0`) via `runtime->registerFunction` tanpa modifikasi ISO.
  - Menambahkan pilihan **Logika FPS Native** (`25 Asli`, `50 Native`, `60 Native`) di `SettingDefs.kt` (`dr_fps60=0/1/2`) sehingga tidak perlu edit `hl_env.txt`.
  - Memperbaiki urutan `#include "game/fps60/fps60.inc"` sebelum `game/input.inc` di `hl_game.cpp`.
- **Pembulatan Hz & batas maks 144 FPS (`SettingDefs.kt`, `GameActivity.kt`, `Fx.kt`, `hlgs_vk_backend.cpp`)**:
  - `Batas FPS` sekarang: `30`, `60`, `90`, `120`, `144` (opsi `240` dan `Maks` dihapus).
  - Pemilihan refresh rate layar dibulatkan ke mode terdekat yang cocok (`60/90/120/144 Hz`) dan dibatasi maks `144 Hz`.
  - Menghapus refleksi `preferredMinDisplayRefreshRate` yang memicu peringatan `hiddenapi` di log.
- **Fix cut putih & texture/loading (`hlgs_vk_backend.cpp`)**:
  - Quad flash putih tanpa tekstur (`tme=0`, `rgba>=245`, `a>=220`, `zw=0`, lebar >=480, tinggi >=120) dibatasi alpha-nya (`<=80`) dengan blending `SrcAlpha -> OneMinusSrcAlpha` saat digambar di atas scene, supaya flash Ultimate Jutsu & transisi START BATTLE tetap ber-efek tanpa menutup layar putih polos.
  - Ambang `coversScreen` dilonggarkan (`45` → `36`) agar background multi-tile di Title/Loading/WINNER tidak terjepit ke 4:3.
- **Status build**: perubahan kode belum di-compile / di-test di Android pada container Linux ini.
## v1.76 (IOP Audio Native Phase 1: sdrdrv + SNDBASE & Telemetry CRI_ADXI)
- **Modul baru `recomp/android/host/game/iop_native/iop_audio.inc`**:
  - Melacak binding `SifRpcClientData -> SID` langsung di `sifBindRpc` (tanpa menebak offset struct SDK).
  - Menangani/melacak panggilan RPC audio **`0x80000701` (`sdrdrv`)**, **`0x12346` (`SNDBASE`)**, dan **`0x90000200` (`CRI_ADXI`)** langsung di C++ dalam `sifCallRpc`.
  - Mode hybrid aman: poll status `sdrdrv` (`0x80d0`, `0x80e0`) langsung di-bypass di C++ untuk mengurangi stall emulator IOP, sementara panggilan DMA/stream suara asli tetap diteruskan agar suara game tidak hilang. (Mode bypass penuh tersedia lewat `HL_IOP_AUDIO_FULL=1` untuk uji lanjut.)
  - Logging `[iop-native]` periodik tiap 250 RPC agar terpantau di `nsun5.log`.
- **Modul `game/fps60/`**: logging vblank target (`20000 us` untuk 50 Hz / `16666 us` untuk 60 Hz) di `installHooks`.
- **Target berikutnya (v1.77)**: `CRI_ADXI` (`0x90000200`) streaming native & pelepasan `ps2xIOP/emulator` (I5 + I7).
- **Status build**: perubahan kode belum di-compile / di-test di Android pada container Linux ini.

### Detail Implementasi v1.77 (dites `g++` PC `-Wall -Wextra`: `ALL_TESTS_PASSED`, belum di-compile Android / dites HP)
- **`game/fps60/hooks.inc` (F3/F4):** diperluas ke **semua 13 float offset** gerak/animasi (`+0x1c8, +0x1cc, +0x1d0, +0x1ec, +0x1f0, +0x1f4, +0x1f8, +0x030, +0x2d0, +0x32c, +0x330, +0x334, +0x338`) + **akumulator fraksional untuk 5 counter integer** (`+0x1c0, +0x1c4, +0x1e4, +0x1e8, +0x4c4`).
- **`game/iop_native/snd_base.inc` (I6 `sdrdrv` + I4 `SNDBASE`):** handler state untuk semua `fno` aktif `0x80000701` (`0x8000..0x8131`, baca master volume) dan `0x12346` (`0x00a0..0x9400`, baca path `cdrom0:\DATA\` di `0x1340` & `snddata.bin` di `0x1350`).
- **`game/iop_native/cri_adxi.inc` (I5 `CRI_ADXI`):** decoder ADPCM CRI ADX C++ murni (`computeCoefs` Q12 + `decodeFrame` 18 byte -> 32 sampel PCM 16-bit) + state machine semua 7 `fno` aktif (`0x2, 0x400, 0x403, 0x408, 0x40a, 0x40c` 48 kHz, `0x422`).
- **Belum selesai (tahan versi di `1.77`, belum naik ke `1.78`):** pematian IRX asli + koneksi buffer PCM ADX ke `hl_spu2` + penghapusan `ps2xIOP/emulator` (I7) dan validasi stopwatch di HP.
