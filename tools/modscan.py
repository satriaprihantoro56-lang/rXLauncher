#!/usr/bin/env python3
"""Lists the code a mod changes. Usage: modscan.py BASE_DIR MOD_DIR
Both folders hold the boot ELF and PRG/*.BIN (the layout made by cekmod.py).
Function limits are estimated from `jr $ra`, so the counts are approximate."""
import glob, os, struct, sys, bisect

JR_RA = 0x03E00008

def words(b):
    return struct.unpack("<%dI" % (len(b) // 4), b[:len(b) // 4 * 4])

def load_elf(d):
    path = [p for p in glob.glob(os.path.join(d, "S[CL]*_*")) if os.path.isfile(p)][0]
    raw = open(path, "rb").read()
    phoff = struct.unpack_from("<I", raw, 28)[0]
    n = struct.unpack_from("<H", raw, 44)[0]
    segs = []
    for i in range(n):
        t, off, va, _, size, _ = struct.unpack_from("<6I", raw, phoff + 32 * i)
        if t == 1 and size:
            segs.append((va, raw[off:off + size]))
    return segs

def ends(w):
    """Index after each function (jr $ra plus its delay slot)."""
    return [i + 2 for i, x in enumerate(w) if x == JR_RA]

def scan(base, mod):
    a, b = words(base), words(mod)
    cut = ends(a)
    changed = [i for i in range(min(len(a), len(b))) if a[i] != b[i]]
    # Only words before the last function can be code; the rest is data.
    limit = cut[-1] if cut else 0
    funcs = {bisect.bisect_right(cut, i) for i in changed if i < limit}
    return len(changed), sum(1 for i in changed if i < limit), len(funcs), max(0, len(b) - len(a))

def main(base_dir, mod_dir):
    bs, ms = load_elf(base_dir), load_elf(mod_dir)
    va, base = bs[0]
    changed, code, funcs, grown = scan(base, ms[0][1])
    end = va + len(base)
    hooks = sum(1 for x, y in zip(words(base), words(ms[0][1]))
                if x != y and y >> 26 in (2, 3) and ((y & 0x3FFFFFF) << 2) >= end)
    extra = [(v, d) for v, d in ms[1:] if d]
    print("  program : %d word beda, %d di area kode, ~%d fungsi, %d lompatan ke kode baru" % (changed, code, funcs, hooks))
    for v, d in extra:
        print("  tambahan: 0x%x, %.1f MB, ~%d fungsi" % (v, len(d) / 1048576, len(ends(words(d)))))
    for p in sorted(glob.glob(os.path.join(mod_dir, "PRG", "*.BIN"))):
        name = os.path.basename(p)
        if name.startswith("TEXT"):
            continue
        q = os.path.join(base_dir, "PRG", name)
        new = open(p, "rb").read()
        if not os.path.exists(q):
            print("  %-8s: file baru, %d KB, ~%d fungsi" % (name, len(new) // 1024, len(ends(words(new)))))
            continue
        c, k, f, g = scan(open(q, "rb").read(), new)
        if c or g:
            print("  %-8s: %d word beda, ~%d fungsi, +%d KB" % (name, c, f, g * 4 // 1024))

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
