# NSUN5 Android Launcher (UI — Kotlin Murni)

Tampilan awal (UI) aplikasi **Naruto Shippuden: Ultimate Ninja 5** untuk Android (`com.nsun5.app`) yang dibuat dengan **Kotlin murni + Android View / Canvas standar (tanpa Jetpack Compose)** dan siap di-build otomatis melalui **GitHub Actions**.

## Pembaruan Terbaru
- **Package Name**: `com.nsun5.app` (versi `0.2.0-ui`).
- **Navigasi Lebih Tinggi**: posisi daftar menu (`MAIN`, `MANAGER`, `PENGATURAN`) dinaikkan agar lebih nyaman dan tidak terlalu mepet ke bawah.
- **Kontrol Sentuh 2x Klik**: sentuhan pertama pada menu hanya memindahkan sorotan (highlight) ke menu tersebut; sentuhan kedua pada menu yang aktif akan membukanya.
- **Background HD Tajam**: `bg_artwork.jpg` ditingkatkan resolusinya ke **2560x1440 (QHD)** dengan penajaman tepi garis anime dan pengurangan artefak JPEG.
- **Bahasa & Tema di Tab Lanjutan**: pengaturan **Bahasa** dipindah dari `TAMPILAN` ke `LANJUTAN`, ditambah pilihan **Tema & Ikon** (**Biru** bawaan atau **Oranye** khas NSUN5 PS2).
- **Pergantian Ikon Aplikasi Otomatis**: menggunakan `activity-alias` (`MainActivityBlue` & `MainActivityOrange`) dengan desain ikon identik yang hanya berbeda warna antara biru dan oranye.
- **Tautan Sosial Terhubung**:
  - YouTube: `https://youtube.com/@strprhntr?si=tK-2OHOAROQszLfA`
  - Telegram: `https://t.me/strlav2`
  - GitHub: `https://github.com/satriaprihantoro56-lang`
- **Audio Ambient Ketenangan**: loop ambient stereo bergaya tenang (`res/raw/ambient_calm.ogg`, ~137 KB) yang otomatis diputar lembut dan bisa diaktifkan/dimatikan lewat **ikon Musik** di sebelah kiri ikon YouTube.

## Cara Build Otomatis dengan GitHub Actions
1. Upload atau push isi folder `NSUN5Launcher/` ke repository GitHub (branch `main`, `master`, atau `nsun5-ui`).
2. Buka tab **Actions** → pilih workflow **Build Android APK**.
3. Setelah selesai, unduh APK dari bagian **Artifacts** (`NSUN5-UI-Debug-APK`).

## Cara Build Lokal
```bash
chmod +x ./gradlew
./gradlew assembleDebug
```
Hasil APK debug: `app/build/outputs/apk/debug/app-debug.apk`
