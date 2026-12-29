#!/usr/bin/env python3
"""NTSC video mode for SLES-55605 (same three words as Ninja 5 PLUS). Run on the ELF before recompiling.
Undo: delete this file."""
import struct, sys
# address: (PAL original, NTSC)
SITES = {0x10674C: (0x36100001, 0x00000000),   # ori s0,s0,1 -> nop (PAL table index)
         0x106750: (0x24040003, 0x24040002),   # video mode 3 (PAL) -> 2 (NTSC)
         0x1074D0: (0x24100200, 0x241001C0)}   # picture height 512 -> 448
src, dst = sys.argv[1], sys.argv[2]
e = bytearray(open(src, "rb").read())
off, n = struct.unpack_from("<I", e, 28)[0], struct.unpack_from("<H", e, 44)[0]
done = set()
for i in range(n):
    t, o, v, _, size = struct.unpack_from("<5I", e, off + 32 * i)
    for a, (old, new) in SITES.items():
        if t == 1 and a not in done and v <= a < v + size:
            at = o + a - v
            have = struct.unpack_from("<I", e, at)[0]
            if have not in (old, new):
                sys.exit(f"[ntsc] {a:#x} is {have:#010x}, expected {old:#010x}")
            struct.pack_into("<I", e, at, new)
            print(f"[ntsc] {a:#x}: {have:#010x} -> {new:#010x}")
            done.add(a)
if len(done) != len(SITES):
    sys.exit(f"[ntsc] only {len(done)}/{len(SITES)} addresses found")
open(dst, "wb").write(e)
