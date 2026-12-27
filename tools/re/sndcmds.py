#!/usr/bin/env python3
"""Tabel perintah RPC SNDBASE. Pakai: sndcmds.py <SNDBASE.IRX>"""
import sys
from irxdis import load

def s16(x): return x-0x10000 if x&0x8000 else x

def calls(w, imp, start, depth=0, seen=None):
    """impor yang tercapai dari start (ikut cabang lokal, fungsi lokal sampai 2 tingkat)"""
    seen = set() if seen is None else seen
    out, todo = [], [start]
    while todo:
        p = todo.pop()
        while 0 <= p < len(w) and p not in seen:
            seen.add(p); x = w[p]; op = x>>26
            if op == 3:
                t = (x&0x3ffffff)<<2
                if t in imp: out.append(imp[t])
                elif depth < 2: out += calls(w, imp, t//4, depth+1)
            if op in (4,5,6,7,1):
                todo.append(p+1+s16(x&0xffff))
                if x>>16 == 0x1000: break          # beq zr,zr = lompat
            if x == 0x03e00008 or op == 2: break
            p += 1
    return out

def table(w, imp, start, sid):
    print(f'\n## SID {sid}\n| fno (nibble bawah = kanal) | penangan | impor yang dipanggil |\n|---|---|---|')
    reg, rows, p = {}, {}, start//4
    while w[p] != 0x03e00008:
        x = w[p]; op, rs, rt, imm = x>>26, (x>>21)&31, (x>>16)&31, x&0xffff
        if op in (9,0x0d) and rs == 0: reg[rt] = imm
        elif op == 4 and rs in (2,3):
            cmd = 0 if rt == 0 else reg.get(rt)
            if cmd is not None: rows.setdefault(cmd, (p+1+s16(imm))*4)
        p += 1
    for cmd, t in sorted(rows.items()):
        # berhenti di ujung bersama handler: cabang tanpa syarat keluar dari kasus
        q, found, seen = t//4, [], set()
        while q < p and q not in seen:
            seen.add(q); x = w[q]
            if x>>26 == 3:
                a = (x&0x3ffffff)<<2
                found += [imp[a]] if a in imp else calls(w, imp, a//4, 1)
            if x>>16 == 0x1000: break
            q += 1
        uniq = [c for c in dict.fromkeys(found) if not c.startswith(('stdio','sysclib'))]
        print(f'| {cmd:#06x} | {t:#x} | {", ".join(uniq) or "-"} |')

if __name__ == '__main__':
    _, w, imp = load(sys.argv[1])
    print('# Perintah SNDBASE (statis, tools/re/sndcmds.py)\nImpor tanpa mengikuti cabang di dalam kasus: daftar bisa kurang lengkap. Arti tiap perintah belum diketahui.')
    table(w, imp, 0x324, '0x12347'); table(w, imp, 0xa9c, '0x12346')
