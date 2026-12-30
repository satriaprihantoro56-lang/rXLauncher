#!/usr/bin/env python3
"""apply.py <generated-code dir> <ELF|BTL|ADV|ETC>: puts un5k.cpppatch into the recompiled C++ (GPL-3, see NOTICE.md).
A point whose instruction cannot be found is skipped and counted, never guessed."""
import os, re, sys

here = os.path.dirname(os.path.abspath(__file__))
src_dir, unit = sys.argv[1], sys.argv[2].upper()
entries = []
for line in open(os.path.join(here, "un5k.cpppatch"), encoding="utf-8").read().split("\n"):
    if line.startswith("@"):
        m = re.match(r"@(\w+) (?:(\w+):)?0x([0-9a-f]+)$", line)
        entries.append((m[1], m[2] or "ELF", int(m[3], 16), []))
    elif line.startswith("    ") and entries:
        entries[-1][3].append(line)
todo = [e for e in entries if e[1] == unit]

funcs = []
for name in os.listdir(src_dir):
    if name.endswith(".cpp"):
        with open(os.path.join(src_dir, name), encoding="utf-8", errors="replace") as f:
            m = re.search(r"Address:\s*0x([0-9a-fA-F]+)\s*-\s*0x([0-9a-fA-F]+)", f.read(4000))
        if m:
            funcs.append((int(m[1], 16), int(m[2], 16), name))

by_file, missed = {}, 0
for e in todo:
    hit = [f for f in funcs if f[0] <= e[2] < f[1]]
    if hit:
        by_file.setdefault(max(hit)[2], []).append(e)
    else:
        missed += 1

end = re.compile(r"^\s*(// 0x[0-9a-f]+: |ctx->in_delay_slot = false;|ctx->pc = 0x)|^label_|^}")
done = 0
for name, list_ in by_file.items():
    path = os.path.join(src_dir, name)
    lines = open(path, encoding="utf-8", errors="replace").read().split("\n")
    if '#include "un5k.h"' in lines:
        sys.exit("un5k: %s is already patched" % name)
    changed = False
    for kind, _, addr, body in list_:
        if kind == "cond":
            pat = "const bool branch_taken_0x%x = (" % addr
            at = [i for i, l in enumerate(lines) if pat in l]
            if len(at) != 1:
                missed += 1
                continue
            lines[at[0]] = lines[at[0]].split(pat)[0] + pat + " ".join(b.strip() for b in body) + ");"
        else:
            com = re.compile(r"^\s*// 0x%x: " % addr)
            at = [i for i, l in enumerate(lines) if com.match(l)]
            if len(at) != 1:
                missed += 1
                continue
            j = at[0] + 1
            if j < len(lines) and lines[j].strip().lower() == "ctx->pc = 0x%xu;" % addr:
                j += 1
            k = j
            while k < len(lines) and not end.match(lines[k]):
                k += 1
            jumps = any(t in l for l in lines[j:k] for t in ("branch_taken_", "dispatchGuestBranch", "jumpTarget"))
            if kind != "before" and jumps:
                missed += 1
                continue
            if kind == "before":
                lines[j:j] = body
            elif kind == "after":
                lines[k:k] = body
            else:
                lines[j:k] = body
        done += 1
        changed = True
    if changed:
        # at the very top: a later #include in the file must not put the declarations below their first use
        lines[0:0] = ['#include "un5k.h"', "#include <algorithm>"]
        open(path, "w", encoding="utf-8").write("\n".join(lines))
print("un5k %s: %d applied, %d skipped, of %d" % (unit, done, missed, len(todo)))

# v2.88: the VU1 fast path looked for a compiled block BEFORE fusing the matrix transforms, but games/nsun5/vu1_native was
# generated from fused blocks (tools/vu_native/dump.cpp), so no block with a transform ever matched: fuse first.
def vu_fuse_first(code):
    head, tail = "    if (vuFuseEnabled())\n    {\n", "    static const bool s_native = []\n"
    if code.count(head) != 1 or code.count(tail) != 1:
        sys.exit("un5k: ps2_vu_fast.cpp is not as expected (fuse/native)")
    a = code.index(head)
    b = code.index("\n    }\n", a) + len("\n    }\n")
    t = code.index(tail)
    if a < t:
        return code
    fuse = code[a:b]
    code = code[:a] + code[b:]
    return code[:t] + fuse + "\n" + code[t:]


if unit == "ELF":
    path = os.path.join(src_dir, "..", "lib", "vu", "ps2_vu_fast.cpp")
    if os.path.isfile(path):
        code = vu_fuse_first(open(path, encoding="utf-8").read())
        open(path, "w", encoding="utf-8").write(code)
