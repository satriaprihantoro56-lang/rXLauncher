#!/usr/bin/env python3
"""Disassembler IRX: panggilan impor diberi nama lib#nomor. Pakai: irxdis.py <file.IRX> [awal akhir]"""
import sys,struct
from mipsdis import one
def load(path):
    d=open(path,'rb').read()
    ph=struct.unpack_from('<I',d,0x1c)[0]; n=struct.unpack_from('<H',d,0x2c)[0]
    for k in range(n):
        t,off,va,_,sz=struct.unpack_from('<5I',d,ph+k*32)
        if t==1: break
    w=struct.unpack_from('<%dI'%(sz//4),d,off); imp={}
    for p,x in enumerate(w):
        if x==0x41e00000:
            lib=d[off+p*4+12:off+p*4+20].split(b'\0')[0].decode(); q=p+5
            while q+1<len(w) and w[q]==0x03e00008:
                imp[q*4]=f'{lib}#{w[q+1]&0xffff}'; q+=2
    return d[off:off+sz],w,imp
if __name__=='__main__':
    raw,w,imp=load(sys.argv[1])
    a=int(sys.argv[2],16) if len(sys.argv)>2 else 0
    b=int(sys.argv[3],16) if len(sys.argv)>3 else len(w)*4
    for x in range(a,b,4):
        t=one(x,w[x//4])
        if w[x//4]>>26==3:
            tgt=(w[x//4]&0x3ffffff)<<2
            if tgt in imp: t+=f'   ; {imp[tgt]}'
        print(f'{x:05x}  {t}')
