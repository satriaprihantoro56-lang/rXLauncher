#!/usr/bin/env python3
"""ntsc.py <in.elf> <out.elf> [ELF|BTL]: NTSC 60 Hz exactly as NSUN5 PLUS does it (video mode, 448 lines,
PAL's one-sixth time compensation removed). Every word is checked first; any mismatch stops the build."""
import struct
import sys

UNIT = sys.argv[3].upper() if len(sys.argv) > 3 else "ELF"


def magic_zero(*sites):
    # lui rX,0x2AAA (the /6, /48 reciprocal) -> lui rX,0, as PLUS
    return {a: (0x2AAA, None) for a in sites}


PATCH = {
    "ELF": {
        0x10674C: (None, (0x36100001, 0x00000000)),  # ori s0,s0,1 -> nop
        0x106750: (None, (0x24040003, 0x24040002)),  # video mode 3 -> 2
        0x1074D0: (None, (0x24100200, 0x241001C0)),  # height 512 -> 448
        0x10B54C: (None, (0x3C049249, 0x3C048000)),  # /28 -> /32 (512 -> 448 lines)
        **magic_zero(0x362CA4, 0x362F3C, 0x3630A0, 0x363270, 0x3653B4, 0x367860, 0x367D3C, 0x37CC60, 0x37CCB4,
                     0x37CE20, 0x37CE74, 0x37CF70, 0x37CFC4, 0x37D0C8, 0x37D11C, 0x37EC80, 0x37EE90),
    },
    "BTL": {
        0x7288BC: (0x3E2A, None),  # float 1/6 -> 0
        0x7288C0: (0xAAAB, None),
        0x7349C8: (0x2AAA, None),
        0x7349CC: (0xAAAB, None),
        0x743100: (0x3E2A, None),
        0x743104: (0xAAAB, None),
    },
}[UNIT]

data = bytearray(open(sys.argv[1], "rb").read())
phoff = struct.unpack_from("<I", data, 28)[0]
phnum = struct.unpack_from("<H", data, 44)[0]
loads = [struct.unpack_from("<5I", data, phoff + 32 * i) for i in range(phnum)]
done = 0
for addr, (imm, words) in PATCH.items():
    hits = [off + addr - va for t, off, va, _, size in loads if t == 1 and va <= addr < va + size]
    if len(hits) != 1:
        sys.exit("[ntsc] %s 0x%x: not in exactly one segment (%d)" % (UNIT, addr, len(hits)))
    old = struct.unpack_from("<I", data, hits[0])[0]
    if words:
        if old != words[0]:
            sys.exit("[ntsc] %s 0x%x: found %08x, expected %08x" % (UNIT, addr, old, words[0]))
        new = words[1]
    else:
        if old & 0xFFFF != imm:
            sys.exit("[ntsc] %s 0x%x: found %08x, expected immediate %04x" % (UNIT, addr, old, imm))
        new = old & 0xFFFF0000
    struct.pack_into("<I", data, hits[0], new)
    done += 1
open(sys.argv[2], "wb").write(data)
print("[ntsc] %s: %d words patched" % (UNIT, done))
