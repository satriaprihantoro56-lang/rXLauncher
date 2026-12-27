#!/usr/bin/env python3
"""Pindai statis. Pakai: scan.py rpc <modul IOP...> | scan.py frame <file EE:base...>
Hasil 'frame' adalah KANDIDAT (pola statis), belum dibuktikan saat jalan."""
import sys, re, struct
LOADS = {0x20,0x21,0x23,0x24,0x25,0x31}; STORES = {0x28,0x29,0x2b,0x39}

def fields(w): return w>>26, (w>>21)&31, (w>>16)&31, w&0xffff
def s16(x): return x-0x10000 if x&0x8000 else x

def rpc(path):
    data = open(path,'rb').read()
    offs = [m.start() for m in re.finditer(b'\x7fELF', data)]
    for i,o in enumerate(offs):
        d = data[o:offs[i+1] if i+1 < len(offs) else len(data)]
        phoff = struct.unpack_from('<I',d,0x1c)[0]; phn = struct.unpack_from('<H',d,0x2c)[0]
        base = None; name = ''
        for k in range(phn):
            t,off,va,_,size = struct.unpack_from('<5I',d,phoff+k*32)
            if t == 1: base, text, tsize = va, off, size
            if t == 0x70000080: name = d[off+26:off+66].split(b'\0')[0].decode('latin1')
        if base is None: continue
        words = struct.unpack_from('<%dI'%(tsize//4), d, text)
        stub = None
        for p,w in enumerate(words):
            if w == 0x41e00000 and d[text+p*4+12:text+p*4+18] == b'sifcmd':
                q = p+5
                while q+1 < len(words) and words[q] == 0x03e00008:
                    if words[q+1]&0xffff == 17: stub = base+q*4   # sceSifRegisterRpc
                    q += 2
        if stub is None: continue
        jal = 0x0c000000 | (stub>>2)
        for p,w in enumerate(words):
            if w != jal: continue
            reg = {0:0}
            for x in words[max(0,p-24):p] + words[p+1:p+2]:
                op,rs,rt,imm = fields(x)
                if op == 0x0f: reg[rt] = imm<<16
                elif op in (9,0x0d):
                    if rs in reg: reg[rt] = ((reg[rs]|imm) if op == 0x0d else (reg[rs]+s16(imm))) & 0xffffffff
                    else: reg.pop(rt,None)
                elif op == 0 and (x&63) in (0x21,0x25,0x2d):
                    rd = (x>>11)&31
                    if rs in reg and rt in reg: reg[rd] = (reg[rs]+reg[rt]) & 0xffffffff
                    else: reg.pop(rd,None)
                elif op in LOADS and op != 0x31: reg.pop(rt,None)
            sid = reg.get(5)
            print(f'| {path.split("/")[-1]} | {name or "-"} | {"?" if sid is None else hex(sid)} |')

def frame(arg):
    path, base = arg.split(':'); base = int(base,16)
    d = open(path,'rb').read(); words = struct.unpack('<%dI'%(len(d)//4), d[:len(d)//4*4])
    cnt, flt = [], []
    for p,w in enumerate(words):
        op,rs,rt,imm = fields(w)
        if op not in LOADS: continue
        val = rt; changed = None
        for x in words[p+1:p+8]:
            o2,rs2,rt2,im2 = fields(x)
            if op != 0x31 and o2 in (9,0x19) and rs2 == val and s16(im2) in (1,-1):
                val = rt2; changed = 'int'
            elif op == 0x31 and o2 == 0x11 and rs2 == 16 and (x&63) in (0,1) and val in ((x>>11)&31, rt2):
                val = (x>>6)&31; changed = 'float'
            elif changed and o2 in STORES and rs2 == rs and im2 == imm and rt2 == val:
                (cnt if changed == 'int' else flt).append((base+p*4, imm)); break
    getter = sum(1 for w in words if w == (0x0c000000 | (0x105ee0>>2)))
    print(f'## {path.split("/")[-1]}\n- penghitung +-1 per frame: {len(cnt)}\n- akumulator float: {len(flt)}\n- panggilan getter pembagi (0x105ee0): {getter}\n')
    for title, lst in (('penghitung',cnt),('float',flt)):
        print(f'### {title} (alamat, offset field)\n```')
        for i in range(0,len(lst),4): print('  '.join(f'{a:06x}+{o:04x}' for a,o in lst[i:i+4]))
        print('```')

if __name__ == '__main__':
    for a in sys.argv[2:]: (rpc if sys.argv[1] == 'rpc' else frame)(a)
