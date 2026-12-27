#!/usr/bin/env python3
"""Daftar handler RPC CRI_ADXI. Pakai: cri_fno.py CRI_ADXI.IRX (kolom: alamat panggil, slot, handler, objek)"""
import sys,struct; import os; sys.path.insert(0,os.path.join(os.path.dirname(__file__),'..','re'))
from irxdis import load
raw,w,imp=load(sys.argv[1])
for p,x in enumerate(w):
    if x==(0x0c000000|(0xdf0>>2)):
        r={0:0}
        for y in list(w[max(0,p-6):p])+[w[p+1]]:
            op,rs,rt,im=y>>26,(y>>21)&31,(y>>16)&31,y&0xffff
            s=im-0x10000 if im&0x8000 else im
            if op==15:r[rt]=im<<16
            elif op==9 and rs in r:r[rt]=(r[rs]+s)&0xffffffff
        print(hex(p*4), r.get(4), hex(r[5]) if 5 in r else '?', hex(r[6]) if 6 in r else '?')
