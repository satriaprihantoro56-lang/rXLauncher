# point.md

Catatan dan instruksi tiap build. Build terbaru di atas.

## Instruksi setiap build selesai

1. Jalankan `bash push.sh rXLauncher` di folder project (Termux).
2. Tunggu GitHub Actions selesai, unduh APK dari Releases.
3. Pasang langsung menimpa versi lama (keystore sama, tanpa uninstall).
4. Tambahkan rincian update di bawah sebelum push berikutnya.

## Build 2.0.x

Tampilan
- Semua layar portrait memakai satu helper inset (`fitBars`): Pengaturan, Konfigurasi Game, Musik, Now Playing tidak lagi tertabrak top bar HP.
- Game Deck: jam/baterai/jaringan/volume di kanan atas dihapus, diganti tombol Play.
- Game Deck: semua tab muat dalam satu layar tanpa scroll (konten otomatis menyesuaikan tinggi).
- Game Deck: fitur bloat diganti "Nonaktifkan App Boros" (hentikan app boros RAM di belakang layar) dan RAM Boost Otomatis; pemilih app dan chip berwarna dihapus.
- Activation Center diganti menjadi Environment dengan tampilan sama seperti menu utama (liquid glass, baris ikon, tombol pill).
- Game Deck memakai kaca, aksen, switch dan backdrop yang sama dengan menu utama (palet Gamer/angular lama dan DeckSwitch dihapus, aksen mengikuti warna tema aplikasi, judul tidak lagi huruf kapital semua).
- Efek sentuh liquid glass: highlight tepi kaca mengikuti jari, pegas lebih hidup saat ditahan.

Fitur
- Menu Multi App dihapus. Virtual Mode di Konfigurasi Game sekarang adalah multi app.
- Saat Virtual Mode diaktifkan, Google Services (GMS) dipasang otomatis dengan overlay progress.
- Pembaruan: cek otomatis saat aplikasi dibuka dan manual di Pengaturan; dialog update, unduhan dengan progress bar + ukuran, lalu pasang lewat PackageInstaller.

Build dan kode
- Keystore tetap `keystore/rxl.jks` untuk release dan debug.
- Workflow membuat GitHub Release otomatis berisi APK.
- Semua komentar dihapus, import tak terpakai, fungsi dan kelas mati dibersihkan (MultiApp, ActivationCenter, GamerBackdrop, GamerSwitch, LiquidSlider, helper bloat lama).
- Folder examples dan docs dihapus.
- Belum dikompilasi di sandbox (tidak ada Gradle/Kotlin di sana); build pertama di GitHub Actions perlu dicek.
