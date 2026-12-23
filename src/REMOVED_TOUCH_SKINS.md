# Touch Button Layout yang Dihapus

Catatan pembersihan layout tombol layar sentuh di `nsun5.port.touch`.

## Yang Dipertahankan (Memakai Skin)
- **`NinjaPadView.kt`** (`TouchLayout.MOBILE`)
  - Memakai **11 aset sprite `skin_*.png`** di `app/src/main/res/drawable-nodpi/`:
    - `skin_attack.png`
    - `skin_chakra.png`
    - `skin_dpad.png`
    - `skin_guard.png`
    - `skin_item.png`
    - `skin_jump.png`
    - `skin_jutsu.png`
    - `skin_l1.png`
    - `skin_r1.png`
    - `skin_menu.png`
    - `skin_start.png`

## Yang Dihapus (Tidak Memakai Skin)
- **`ClassicPadView.kt`** (`TouchLayout.CLASSIC`)
  - Alasan: Tidak menggunakan aset `skin_*.png` (0 referensi; hanya menggambar bentuk tombol generik PS2).
  - Perubahan terkait:
    - `TouchSurface.kt` kini selalu memakai `NinjaPadView`.
    - Opsi toggle `Layout Tombol` (`Mobile (Ninja)` / `Classic (PS2)`) dihapus dari `DeckUi.kt` dan `GameMenuHost.kt`.
  - Nilai enum `TouchLayout.CLASSIC` di `TouchConfig.kt` dibiarkan untuk kompatibilitas deserialisasi file JSON lama (`touch.json`), tetapi runtime selalu merender `NinjaPadView`.
