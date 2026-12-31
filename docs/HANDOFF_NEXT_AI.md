# NSUN5 Full-Native Android Port — Handoff Lengkap (v1.98)

## 1. Identitas Project & Device Test
- **Game:** *Naruto Shippuden: Ultimate Ninja 5* (PAL `SLES-55605`), full-native Vulkan port (PS2Recomp).
- **Repo branch:** `full-native` (folder Termux: `~/n5`).
- **Versi saat ini:** `v1.98` (`VERSION_CODE=98`, `VERSION_NAME=1.0`, `ENGINE_VERSION=1.98`).
- **Build APK:** GitHub Actions (`.github/workflows/build.yml`, `:app:assembleRelease`). Sandbox lokal tidak punya NDK/Gradle/Vulkan.
- **Device test user:** TECNO LI7 (Helio G99 / MT6789), Mali-G57 MC2, Android 15 (API 35), 2436x1080, RAM 12 GB.
- **Config aktif user (`nsun5_config.txt`):** `aspect_milli=2333`, `res_pct=100`, `scale4=4`, `scale=1`, `gpu_api=0`, `dr_lang=0`, `dr_fps60=1`, `framegen=2`, `meter=1`.

## 2. Aturan & Preferensi User (WAJIB IKUTI)
- Bahasa Indonesia santai, langsung ke inti, **tanpa gimmick/klaim palsu**.
- Bedakan tegas mana yang **sudah lulus tes PC** vs **belum diuji di Android**.
- Tema **oranye matte** (tanpa biru, tanpa lobby lama, tanpa *liquid glass* blur).
- Pilihan `Batas FPS` hanya `30` dan `60` (FPS lebih tinggi lewat Frame Gen multiplier).
- Selalu update `version.properties`, `app/src/main/java/nsun5/port/BuildInfo.kt`, dan `POINT.md` bersamaan.
- Paketkan hasil sebagai **1 zip full source** + **perintah push Termux**:
  ```bash
  cd ~/n5 && \
  rm -rf app recomp native online tools docs .github && \
  unzip -qo /storage/emulated/0/Download/NSUN5-v1_XX-full-source.zip -d . && \
  git add -A && \
  git commit -m "v1.XX" && \
  git push origin full-native
  ```

## 3. Yang SUDAH Selesai sampai v1.98 (Terverifikasi PC / CI)
- **v1.90–v1.96 (sudah build hijau di CI `v1.96 #187`, 81.79 MB):**
  - Hapus folder `launcher/` (21 file) & 18 icon biru; manifest langsung ke `nsun5.port.MainActivity` (tema oranye).
  - Font disatukan di `assets/fonts/kanit_*.ttf`.
  - Bundel lokal di source: `tools/disc/un5_code.zip`, `tools/disc/jp_elf.zip`, `tools/textid/dialog.zip`.
  - `fps60_sites.h` (1.417 ELF + 1.432 BTL site) + `deltaScale()`.
  - `BankSlot[16]` di `recomp/android/host/game/iop_native/snd_base.inc`.
  - Story bahasa Indonesia aktif (`4223` terjemahan, `1383` muat di tempat asli).
- **v1.97 (sudah lulus tes PC, belum diuji di HP):**
  - Fix `dr_fps60=1` tetap `unlock=0`: hapus `static const bool on` di `recomp/android/host/game/fps60/fps60.inc`, ubah `setenv("HL_FPS60", ..., 1)` di `recomp/android/host/nsun5_main.cpp` + log `nsun5: dr_fps60=%d -> HL_FPS60=%s`.
  - Fix Start Battle putih solid (`W[1253]`): `isStartBattleWhiteVeil` di `hlgs_layout.h` & `hlgs_vk_backend.cpp` menjatuhkan veil putih solid (`a>=220`, `!tme`, `!depthWrite`, `pendingDraws>=8`) pada 240 frame awal fight.
  - Fix Ultimate Jutsu (`whiteTri[0][v16]`): pelembutan ikut mencakup `blendSrc=2 && blendDst=3` dan `isFullBg` mencakup tinggi `>= 432`.
- **v1.98 (sudah lulus tes PC, belum diuji di HP):**
  - `app/src/main/java/nsun5/port/engine/GameMenuHost.kt`: ubah dari *liquid glass* (`RenderEffect.createBlurEffect(28f)` + sheen putih) ke panel solid matte `#140F12 -> #0E0A0C` dengan border & indikator tab oranye `#FF8A1E`.
  - `.github/workflows/build.yml`: tambah step ekstrak & cek `tools/disc/jp_elf.zip` ke `build/disc_jp/`.
  - Audit `surface detached` (`libvulkan.so+0x2bdd0`): `surfaceChanged()`, `surfaceDestroyed()`, dan `vsync()` di `hlgs_vk_backend.cpp` sudah sama-sama memegang `m_impl->stateMtx` (baris `3792`, `3821`, `4324`).

## 4. Data Penting dari Log HP v1.96 (`handoff_logs/nsun5_v196.log.txt`)
- `[fps60] pacer v1.91 (unlock=0), hook 0x105EE0 terpasang` (akar bug sudah dibetulkan di v1.97/v1.98).
- **Start Battle `W[1253]`:** `fbp=0 kind=2 v=6 tme=0 tbp=4294967295 psm=0 fst=1 tfx=0 fge=0 at=0(op=0,ref=0) afail=0 b=1(2->3) zop=1 zw=0 m=1111 rgba=(255,255,255,255) x=[0.0..512.0] y=[0.0..447.9] z=[0..0]`
- **Ultimate Jutsu `whiteTri[0][v16]`:** `fbp=0 kind=2 v=6 rgba=(255,255,255,0) blend=1 src=2 dst=3 zop=1 zw=0 p0=(0.0,-47.5) p1=(0.0,400.4) p2=(512.0,-47.5)`
- **Data `[fps]` fighter asli (untuk patch `fps60_sites.h`):**
  - `0xd69a80 +0x030 float 117/250 rata 17.7884`
  - `0xd69a80 +0x038 float 70/250 rata 14.4841`
  - `0xd69a80 +0x1c0 hitung 217/250`
  - `0xd69a80 +0x1c4 hitung 221/250`
  - `0xd69a80 +0x1c8 float 235/250 rata 1.8449`
  - `0xd69a80 +0x1cc float 238/250 rata 1.8422`
  - `0xd69a80 +0x1d0 float 238/250 rata 1.8661`
  - `0xd69a80 +0x1e4 hitung 170/250`
  - `0xd69a80 +0x1e8 hitung 179/250`
  - `0xd69a80 +0x1ec float 227/250 rata 2.1257`
  - `0xd69a80 +0x1f0 float 239/250 rata 2.1112`
  - `0xd69a80 +0x1f4 float 239/250 rata 2.2100`
  - `0xd69a80 +0x1f8 float 150/250 rata 0.3768`
  - `0xd69a80 +0x4c4 hitung 243/250`
- **Performa heavy fight:** `13.5 fps | EE 11.3 VU0 0.8 VU1 32.1 GS 47.7 waitGS 35.8 waitVU 62.0 | draws 1384`.
- **WINNER:** `[winner] v9510 tarik penuh ON` (latar kuning penuh 21:9, tapi portrait iblis hijau/oranye terpotong tajam pada batas quad/UV asli PS2).

## 5. Daftar Tugas yang BELUM Selesai (Urutan Prioritas)
1. **Verifikasi log HP v1.98** (kirim user setelah build): pastikan `nsun5: dr_fps60=1 -> HL_FPS60=1`, `[fps60] pacer v1.98 (unlock=1)`, dan Start Battle / Ultimate Jutsu tidak lagi putih solid.
2. **60 FPS native tahap 2 (`fps60_sites.h`):** gunakan data `[fps]` di atas untuk memetakan penulis posisi vs kecepatan di `BTL.BIN`, lalu terapkan scaling delta hanya pada integrator/animasi/timer ronde (jangan mengecilkan impuls lompat/serang).
3. **Optimasi VU1 & `GS_CSR`:** hapus `memcmp`/`memcpy` 16 KB per transfer VIF1 di `hl_nominum_vu1.cpp` (implementasikan flag `codeDirty` yang saat ini masih `nullptr`) dan kurangi readback `GS_CSR` ala GodHand.
4. **Tekstur Rasengan hilang (`744903.jpg`):** lacak draw/blend/RT/alpha-test efek Rasengan saat Naruto menyerang.
5. **Potongan portrait iblis WINNER (`744904.jpg`):** tambah log draw sementara (`tbp`, `xy`, `uv`, `scissor`) saat `stretch=1` (WINNER), lalu perhalus tepi atau perbaiki quad/UV tanpa membuat gambar melar.
6. **Bug UI/flow game:**
   - Saat masuk menu kadang memantul ke menu utama dulu baru masuk menu tujuan.
   - Lingkaran VS yang berputar di battle setting kadang berubah aspek rasionya.
7. **IOP / SNDBASE full native:** lanjutkan dari `BankSlot[16]` + parser `SNDDATA.BIN` ke voice playback/mixing native pengganti penuh modul IRX.
8. **Bahasa Story penuh (>1.383/4.223 baris):** buat relokasi pointer teks di `tools/textid/story.py` / runtime agar baris terjemahan yang lebih panjang dari byte asli (`long=87`, dll.) tidak fallback ke Inggris.

## 6. Perintah Tes PC Wajib Sebelum Rilis Zip Baru
```bash
g++ -std=c++17 -Wall -Wextra -I recomp/android/gsown tools/gsown_test/layout_test.cpp -o /tmp/layout_test && /tmp/layout_test
g++ -std=c++17 -Wall -Wextra -DHL_FPS60_PURE_HEADER -I recomp/android/host tools/gsown_test/fps60_pace_test.cpp -o /tmp/fps60_test && /tmp/fps60_test
g++ -std=c++17 -Wall -Wextra -I recomp/android/host/game/iop_native tools/iop_test/snd_base_test.cpp -o /tmp/snd_base_test && /tmp/snd_base_test
python3 -m py_compile tools/textid/story.py
python3 -c 'import xml.etree.ElementTree as ET; ET.parse("app/src/main/AndroidManifest.xml"); print("OK")'
```
