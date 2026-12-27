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
| 0x90000200 | 0x142be4 (nilai di 0x3FDE84) | CRI ADXI (pasti) |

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

CRI_ADXI: SID 0x90000200 (data IRX 0xD6C4).

## Status modul IOP (dicek di kode patch 0003 + iop_module_manager.cpp)
- Sudah native (IRX tidak dijalankan): sio2man, padman, mcman, mcserv.
- Masih diinterpretasi: libsd, sdrdrv, modmidi, modhsyn, cdvdstm, SNDBASE, CRI_ADXI. Semuanya suara/streaming.

## Hasil I1 LIVE (`nsun5_20261227_140025`, 27 Des 2026)
- **SID `0x90000200` (`CRI_ADXI.IRX`) TERKONFIRMASI LIVE** (juga ada di file offset `0xd764` dalam `CRI_ADXI.IRX`).
- `MODULES.BIN` terkonfirmasi berisi: `sio2man`, `padman`, `mcman`, `mcserv`, `Sound_Device_Library` (`libsd`), `sdr_driver`, `Midi_Sequencer_Module` (`modmidi`), `SPU2_Synthesizer_Module` (`modhsyn`), `cdvd_st_driver`.

### `fno` aktif yang tercatat di HP (267 baris `[rpc]`)
| SID | Layanan | `fno` terpakai | Catatan payload |
|---|---|---|---|
| `0x12346` | SNDBASE | `0xa0..a3`, `0xb0`, `0xb2`, `0x100`, `0x140`, `0x310`, `0x320`, `0x1340`, `0x1350`, `0x8010`, `0x8100`, `0x9050..9053`, `0x9210`, `0x9400` | `0x1340` = `"cdrom0:\DATA\"`, `0x1350` = `"snddata.bin"` |
| `0x12347` | SNDBASE 2 | (hanya `BindRpc`, belum ada `CallRpc`) | - |
| `0x80000701` | sdrdrv | `0x8000` (2x), `0x8010` (40x), `0x8050` (4x), `0x8070` (4x), `0x80d0` (3x), `0x80e0` (6x), `0x8100` (73x), `0x8130` (2x), `0x8131` (2x) | Terbanyak `0x8100` (transfer voice) & `0x8010` (set param) |
| `0x90000200` | CRI_ADXI | `0x2` (3x), `0x400` (20x), `0x403` (2x), `0x408` (6x), `0x40a` (1x), `0x40c` (2x), `0x422` (20x) | `0x40c` mulai dengan `0xbb80` = 48000 Hz |

## CRI_ADXI (SID 0x90000200), statis, `tools/iop/cri_fno.py`
Dispatcher di IRX 0x720: fno 2 -> 0x9d0 (4 argumen), fno 3 -> 0xae8, fno 0x400+slot -> tabel handler.
| fno | handler (offset IRX) |
|---|---|
| 0x408..0x412 | 1238 1350 1388 1414 1448 14b0 14ec 1528 1564 15a4 15e4 |
| 0x420..0x42a | 8ee0 8f20 8f5c 8f9c 8fd4 9044 907c 90d4 9124 9174 91b8 |
| 0x401..0x403 | 960c 9618 9628 |

fno 0x400 (slot 0) -> handler 954c. Arti tiap fno belum diketahui.
