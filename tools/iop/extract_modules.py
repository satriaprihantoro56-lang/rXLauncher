#!/usr/bin/env python3
"""Ambil modul IOP (IRX) dari ISO UN5 milik sendiri, dikemas jadi iop_modules.zip.

    python3 extract_modules.py /sdcard/Download/UN5.iso [hasil.zip]

Hasilnya berisi file game: jangan dibagikan atau di-commit ke repo.
"""
import struct
import sys
import zipfile

SECTOR = 2048


def read_at(f, lba, size):
    f.seek(lba * SECTOR)
    data = f.read(size)
    if len(data) != size:
        raise SystemExit("ISO terpotong")
    return data


def entries(f, lba, size):
    data = read_at(f, lba, size)
    i = 0
    while i < len(data):
        n = data[i]
        if n == 0:  # records never cross a sector: go to the next one
            i = (i // SECTOR + 1) * SECTOR
            continue
        rec = data[i:i + n]
        i += n
        name = rec[33:33 + rec[32]]
        if name in (b"\0", b"\1"):
            continue
        yield (name.decode("ascii", "replace").split(";")[0],
               struct.unpack_from("<I", rec, 2)[0],
               struct.unpack_from("<I", rec, 10)[0],
               bool(rec[25] & 2))


def irx_names(blob):
    """Names of the IRX modules inside a blob (.iopmod section of each ELF)."""
    out = []
    at = blob.find(b"\x7fELF")
    while at >= 0:
        name = "?"
        try:
            shoff = struct.unpack_from("<I", blob, at + 32)[0]
            shentsize, shnum = struct.unpack_from("<HH", blob, at + 46)
            for s in range(shnum):
                sh = at + shoff + s * shentsize
                kind, _, _, off, size = struct.unpack_from("<IIIII", blob, sh + 4)
                if kind == 0x70000080:  # SHT_LOPROC + 0x80 = .iopmod
                    raw = blob[at + off + 26:at + off + size]
                    name = raw.split(b"\0")[0].decode("ascii", "replace")
        except struct.error:
            pass
        out.append((at, name))
        at = blob.find(b"\x7fELF", at + 4)
    return out


def main():
    if len(sys.argv) < 2:
        raise SystemExit(__doc__)
    out = sys.argv[2] if len(sys.argv) > 2 else "iop_modules.zip"
    with open(sys.argv[1], "rb") as f:
        pvd = read_at(f, 16, SECTOR)
        if pvd[1:6] != b"CD001":
            raise SystemExit("bukan ISO9660 (file harus .iso, bukan .chd/.cso)")
        root = pvd[156:190]
        root_lba = struct.unpack_from("<I", root, 2)[0]
        root_size = struct.unpack_from("<I", root, 10)[0]
        for name, lba, size, is_dir in entries(f, root_lba, root_size):
            if is_dir and name.upper() == "MODULES":
                break
        else:
            raise SystemExit("folder MODULES tidak ada di ISO ini")
        report = []
        with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
            for fname, flba, fsize, fdir in entries(f, lba, size):
                if fdir:
                    continue
                blob = read_at(f, flba, fsize)
                z.writestr("MODULES/" + fname, blob)
                report.append("%s %d" % (fname, fsize))
                report += ["  +0x%x %s" % m for m in irx_names(blob)]
            z.writestr("modules.txt", "\n".join(report) + "\n")
    print("\n".join(report))
    print("->", out)


if __name__ == "__main__":
    main()
