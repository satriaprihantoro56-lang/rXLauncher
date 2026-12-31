#!/usr/bin/env python3
"""basesig.py eu|jp <folder of the original boot files> <out.cpp>: fingerprints of the original code."""
import struct, sys

GAMES = {  # program name, code ranges (start, end)
    "eu": ("SLES_556.05", [(0x100000, 0x3D5760), (0x40F800, 0x410E00), (0x5E3A00, 0x5E7208)]),
    "jp": ("SLPS_258.37", [(0x100000, 0x3BDD00), (0x3F7900, 0x3F9000), (0x5D6800, 0x5D9D00)]),
}


def main():
    region, folder, out = sys.argv[1:4]
    name, ranges = GAMES[region]
    elf = open(f"{folder}/{name}", "rb").read()
    phoff = struct.unpack_from("<I", elf, 0x1C)[0]
    off, vaddr = struct.unpack_from("<II", elf, phoff + 4)
    parts = [("ELF", a, elf[off + a - vaddr:off + b - vaddr], len(elf)) for a, b in ranges]
    for ovl in ("adv", "btl", "etc"):
        raw = open(f"{folder}/PRG/{ovl.upper()}.BIN", "rb").read()
        load, text = struct.unpack_from("<II", raw, 8)  # MWo3 header: load address, code size
        parts.append((ovl, load + 0x40, raw[0x40:0x40 + text], len(raw)))
    lines = ["// Made by tools/basesig.py; do not edit.", '#include "runtime/hl_base_sig.h"', "", "namespace", "{"]
    entries = []
    for i, (part, addr, data, size) in enumerate(parts):
        data = data[:len(data) & ~7]
        h = [((v * 0x9E3779B97F4A7C15) & 0xFFFFFFFFFFFFFFFF) >> 48 for (v,) in struct.iter_unpack("<Q", data)]
        lines.append(f"    const uint16_t h{i}[] = {{")
        lines += ["        " + ",".join(map(str, h[k:k + 16])) + "," for k in range(0, len(h), 16)]
        lines.append("    };")
        entries.append(f'    {{"{part}", {addr:#x}u, {len(data)}u, {size}u, h{i}}},')
    lines += ["}", "", "const HlBaseSig g_hlBaseSig[] = {", *entries, "};",
              f"const size_t g_hlBaseSigCount = {len(entries)};", ""]
    open(out, "w").write("\n".join(lines))


if __name__ == "__main__":
    main()
