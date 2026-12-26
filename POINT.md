# POINT.md: serah terima project NSUN5 port Android

Terakhir diubah: 26 Desember 2026 (v1.13). **Baca file ini dulu sebelum mengubah apa pun.**

## Cara lanjut di sesi baru
Lampirkan zip full source terbaru dan log game terbaru, lalu tulis:

> Baca POINT.md di zip ini, ikuti aturannya, lanjutkan dari "Langkah berikutnya".

## Tujuan
- Port Android **full native** Naruto Shippuden: Ultimate Ninja 5 (PAL, SLES-55605), playable di HP kelas menengah.
- Cara kerjanya meniru port PotatoRecomp, dibuat untuk engine NSUN5 sendiri.
- Akan di-open-source dan dirilis di GitHub **setelah semuanya matang**.

## Aturan dari pemilik project
1. Kirim **full source dalam satu zip**, bukan potongan file.
2. Engine boleh dirombak atau dibangun ulang.
3. PotatoRecomp dipakai sebagai contoh cara, **jangan copas**: beda game, beda engine.
4. Untuk performa, jangan ambil dari Hidden Leaf.
5. Layar dikunci di **Ultrawide**, HUD/menu tidak boleh ketarik (acuan: kode v1.7).
6. Save 100% harus berfungsi (tombol seperti di Hidden Leaf).
7. Balas dalam bahasa Indonesia santai. Sertakan perintah push.
8. Bilang terus terang kalau belum di-compile atau belum dites.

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

"Belum dikonfirmasi" = belum ada hasil build Actions atau tes HP yang dilaporkan.

## Yang diketahui soal performa
- Keluhan (build sebelum v1.9): loading 15 FPS, menu game 10 FPS.
- Log 26 Des 16:00: renderer backend sendiri, driver custom PanVK `fristonerr v3.7.0`.
  PanVK menulis "not a conformant Vulkan implementation" dan `KBASE_IOCTL_MEM_EXEC_INIT failed`.
- Di log itu `fence 0.0 ms`: GPU tidak kelihatan membuat game menunggu. Dugaan berat di CPU, **belum terbukti**.
- Run terakhir di log itu hanya sampai loading, jadi belum ada data fight.
- Perbandingan dengan **Driver Bawaan HP** (tab Sistem) belum dilaporkan.

## Langkah berikutnya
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
- [ ] Rekam microcode dan input VIF dari HP (`HL_VIF_DUMP`, lihat `nsun5_main.cpp`).
- [ ] Buat generator/kode NEON untuk program NSUN5. Kode VU Rumble tidak bisa dipakai langsung.
- [ ] Aktif hanya kalau hash microcode cocok; bandingkan output dengan interpreter.

### 4. Renderer hardware (cara Rumble: `gs_hw_backend.inl`)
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
