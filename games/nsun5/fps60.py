#!/usr/bin/env python3
"""EXPERIMENTAL 60 fps for SLES-55605: patches the ELF before recompiling. Delete this call to undo."""
import struct, sys
# address: (original, patched). 0x3ED5xxxx = 25/60 = 0.416
SITES = {0x1E6DA8: (0x24050002, 0x24050001),   # wait 1 vblank per picture
         0x3116AC: (0x00000000, 0x3C083ED5),   # lui t0, 0.416
         0x3117BC: (0xC7B40000, 0x4488A000)}   # mtc1 t0, f20 (battle/training speed)
p = sys.argv[1]
e = bytearray(open(p, "rb").read())
off, n = struct.unpack_from("<I", e, 28)[0], struct.unpack_from("<H", e, 44)[0]
done = 0
for i in range(n):
    t, o, v, _, size = struct.unpack_from("<5I", e, off + 32 * i)
    for a, (old, new) in SITES.items():
        if t == 1 and v <= a < v + size:
            at = o + a - v
            have = struct.unpack_from("<I", e, at)[0]
            if have not in (old, new):
                sys.exit(f"fps60: {a:#x} is {have:#010x}, not the expected {old:#010x}")
            struct.pack_into("<I", e, at, new)
            done += 1
if done != len(SITES):
    sys.exit(f"fps60: only {done}/{len(SITES)} addresses found")
open(p, "wb").write(e)
print("fps60: patched", done, "words")
