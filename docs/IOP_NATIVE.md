# IOP native (SLES_556.05)

## Modul di disc (`cdrom0:\MODULES\`)
| File | Ukuran | Isi |
|---|---|---|
| MODULES.BIN | 315392 | gabungan modul; dimuat lewat buffer, jadi sekarang diinterpretasi. Daftar isinya belum diketahui (I1) |
| SNDBASE.IRX | 36336 | driver suara game |
| CRI_ADXI.IRX | 76869 | streaming ADX (CRI) |
| IOPRP300.IMG | 278305 | image reboot IOP (modul Sony) |

## RPC yang di-bind EE (fungsi bind = 0x162808)
| SID | Lokasi panggilan | Layanan |
|---|---|---|
| 0x80000001 | 0x1639e4 | FILEIO |
| 0x80000003 | 0x166d9c | heap IOP |
| 0x80000006 | 0x1672d4 | LOADFILE |
| 0x80000100 / 101 | 0x174ebc / 0x174f10 | pad |
| 0x80000400 | 0x176580 | kartu memori |
| 0x80000592..59c | 0x17348c..0x1741a8 | CDVD |
| 0x80000701 | 0x16adc4 | sdrdrv (libsd jarak jauh) |
| 0x12346, 0x12347 | 0x1dfac0 (tabel 0x416170) | SNDBASE (`SND_RPC2`) |
| 0x90000200 | 0x142be4 (nilai di 0x3FDE84) | diduga CRI ADXI, pastikan di I1 |

Nama layanan SID sistem = konvensi SDK PS2. Siapa yang melayani tiap SID saat jalan (modul asli atau
layanan runtime) belum dicek; `HL_RPC_LOG=1` (patch 0008/0060) mencatat sid, fno, ukuran, awal data.
`HL_RPC_LOG=<sid hex>` hanya satu layanan, plus isi balasan.

## Yang sudah ada di ps2xIOP
HLE generik: mcserv, libsd (tipis), dbcman. Tidak ada SNDBASE atau CRI: harus ditulis sendiri.

## Hasil I1 statis (`tools/re/scan.py rpc`)
MODULES.BIN berisi: sio2man, padman, mcman, mcserv, libsd, sdrdrv, modmidi, modhsyn, cdvdstm.
SNDBASE.IRX mengimpor modmidi (5 fungsi), modhsyn (12), libsd (1): pengganti native-nya
harus mencakup bagian synth/sequencer yang dipakai, bukan cuma RPC.

| Berkas | Modul | SID server |
|---|---|---|
| SNDBASE.IRX | - | 0x12346 |
| SNDBASE.IRX | - | 0x12347 |
| CRI_ADXI.IRX | CRI_ADX_Driver | ? |
| MODULES.BIN | padman | 0x80000100 |
| MODULES.BIN | padman | 0x80000101 |
| MODULES.BIN | mcserv | 0x80000400 |
| MODULES.BIN | sdr_driver | 0x80000701 |

CRI_ADXI: SID tidak terbaca statis. `fno` semua server masih butuh log `HL_RPC_LOG=1`.

## Status modul IOP (dicek di kode patch 0003 + iop_module_manager.cpp)
- Sudah native (IRX tidak dijalankan): sio2man, padman, mcman, mcserv.
- Masih diinterpretasi: libsd, sdrdrv, modmidi, modhsyn, cdvdstm, SNDBASE, CRI_ADXI. Semuanya suara/streaming.
