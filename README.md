# NSUN5 base 1.0

Sudah ada: app baru (pilih ISO, layar game, gambar tombol), engine Vulkan dasar (swapchain, frame loop).

Belum: inti game, renderer GS, input tombol, pengaturan.

`bawaan/` berisi online dan import mod/texture dari proyek lama. Belum dikompilasi.

Engine 1.1: `Memory.h` (memori GS, upload) dan `Texture.h` (decode tekstur). Dites di `tests/`. Belum dipakai oleh APK.

Engine 1.2: `Gs.h` (register GS ke segitiga, culling, batching). Dites di `tests/gs_test.cpp`. Belum dipakai oleh APK.

Engine 1.3: `Draw.h` menggambar adegan uji (segitiga dan kotak). Belum dites di HP.

Engine 1.4: tekstur GS (decode, upload, sampler). Belum dites di HP.

Engine 1.5: blend, depth test, alpha test. Belum dites di HP.

Engine 1.6: render-target offscreen dan tampil lewat blit. Belum dites di HP.

Engine 1.7: `Gif.h` (paket GIF dan upload tekstur). Dites di `tests/gif_test.cpp`, belum dipakai APK.

Engine 1.8: `recomp/` (patches, runtime, overlays.py) dan `tools/nsun5.py` diambil dari project lama untuk inti game saja. Belum ikut di-build.

Engine 1.9: workflow `core.yml` membuat kode C++ inti game. Belum pernah dijalankan.

Engine 1.10: `Link.h` (penampung frame game ke render). Dites di `tests/link_test.cpp`, belum dipakai APK.

Engine 1.11: `core.yml` juga meng-compile kode game ke arm64. Belum pernah dijalankan.

Engine 1.12: cache ccache untuk compile kode game.
Engine 1.13: cache tekstur LRU di `Link.h`; log progres compile di `core.yml`. Belum dites di HP.
Engine 1.14: notifikasi engine belum selesai; perbaikan alpha primitif tanpa tekstur; core.yml hanya jalan bila inti game berubah. Belum dites di HP.
Engine 1.15: layar game hitam polos (adegan uji, tombol, dan notifikasi tidak ditampilkan). Belum dites di HP.
Engine 1.16: titik dan garis GS digambar (`Gs.h`). Dites di host saja.
