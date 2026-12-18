# Format mod rX-Labs

Semua mod bersifat **per game**: di-import dari menu game tertentu dan hanya berlaku untuk game itu.

## Mod zip (struktur ala modul Magisk)

```
mod.zip
├── module.prop      id, name, version, author, description, package (opsional)
├── customize.sh     dijalankan sekali saat import
├── service.sh       dijalankan saat game dibuka (mod harus ON)
├── restore.sh       dijalankan saat kembali ke launcher
├── action.sh        tombol Run (jika mod tanpa WebUI) / dipanggil dari WebUI
├── uninstall.sh     dijalankan saat mod dihapus
├── webroot/         WebUI layar penuh (webui/ juga diterima)
│   └── index.html
└── (file lain bebas)
```

- Valid jika ada `module.prop` atau salah satu skrip. Satu folder pembungkus di dalam zip otomatis dilepas.
- Skrip dijalankan dengan `sh` lewat Shizuku/Root (batas waktu: customize 60 dtk, service/restore 30, action 60).
- Variabel skrip: `MODDIR`, `MODPATH` (folder mod), `GAME_PKG`, dan `RX_<key>` (nilai tersimpan dari WebUI, per game).
  Pakai `${RX_fov:-90}` untuk nilai bawaan karena mod yang belum pernah dibuka tidak punya nilai.
- Lokasi: `files/.dump/modules/<id>/` (internal app). Setelan: `modv:<id>:<pkg>:<key>`.

## WebUI

`webroot/index.html` dibuka dari baris mod (ketuk). Dilayani dari `https://rx.mod/`; hanya file di folder `webroot/` yang bisa diakses, jaringan lain diblokir.
Launcher menyisipkan `window.rx` dan gaya dasar gelap otomatis. Kit komponen opsional: `<link rel="stylesheet" href="/_rx/rx.css">`.

Tanpa JS (atribut HTML):

| Atribut | Fungsi |
|---|---|
| `data-rx-key="k"` | ikat `<input>` (checkbox/range/select/text) ke nilai `k`; tersimpan otomatis |
| `data-rx-show="k"` | tampilkan nilai `k` secara langsung |
| `data-rx-run="skrip.sh"` | tombol yang menjalankan skrip modul; keluaran jadi toast |

Dengan JS:

| API | Keterangan |
|---|---|
| `rx.get(k, def)` / `rx.set(k, v)` | nilai string, per modul dan per game |
| `rx.getBool/setBool/getNum` | pembantu tipe |
| `rx.getAll()` | semua nilai sebagai objek |
| `rx.info()` | `{pkg, mod, name, version, lang, env, envReady}` |
| `rx.run(skrip, args)` | Promise berisi keluaran; `args` menjadi `RX_<k>`, menimpa nilai tersimpan |
| `rx.toast(s)`, `rx.close()` | |

`rx.run` hanya menjalankan file di dalam folder mod itu sendiri.

## Mod .so

Satu file ELF (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`). Tanpa menu: hanya switch ON/OFF per game.
Dimuat lewat `LD_PRELOAD` (jalur normal) atau di proses guest (jalur virtual). Lokasi: `<external app>/Android/data/<pkg>/mods/`.
Dimatikan dengan rename ke `.so.disabled`.

## Contoh

`examples/example-webui-mod/` (zip: `example-webui-mod.zip`).
