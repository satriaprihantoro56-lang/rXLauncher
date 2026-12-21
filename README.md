# rX Labs (rXL)

Game Space & Virtual Engine untuk Android. UI bergaya iOS / deck PC: minimalis, clean, liquid glass.

## Build

- Build otomatis lewat GitHub Actions setiap push ke `main`.
- APK rilis dan debug ditandatangani dengan keystore yang sama (`keystore/rxl.jks`), jadi update bisa langsung ditimpa tanpa uninstall.
- Hasil: tab Actions (artifact) dan halaman Releases (`rXL-v<versi>.apk`).

## Push ke GitHub (Termux)

```bash
bash push.sh rXLauncher
```

Pesan commit kustom / paksa build tanpa perubahan:

```bash
bash push.sh rXLauncher "pesan commit"
```

`push.sh` otomatis menaikkan versi, mengisi `update_repo`, commit, lalu push.

## Keystore

- File: `keystore/rxl.jks`, konfigurasi: `keystore/keystore.properties` (alias `rxl`).
- Jangan diganti dan jangan dihapus. Ganti keystore = APK baru tidak bisa menimpa yang lama.
- Simpan cadangan `rxl.jks` di tempat aman.
- Keystore ada di repo agar CI memakai kunci yang sama. Jaga repo tetap **private**.

## Pembaruan dalam aplikasi

Pengaturan > Pembaruan memeriksa rilis terbaru di GitHub Releases, lalu mengunduh dengan progress bar dan ukuran file. Fitur ini membaca API GitHub tanpa token, jadi hanya jalan jika repo **public**. Repo private: pasang APK manual dari Releases.

## Struktur

- `app/src/main/java/com/rxlabs/app` source Kotlin
- `version.properties` versi (dinaikkan otomatis oleh `push.sh`)
- `point.md` catatan dan rincian update tiap build
