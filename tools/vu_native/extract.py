#!/usr/bin/env python3
"""Writes the VU1 microprograms of SLES_556.05 to ./code/*.bin. Usage: extract.py SLES_556.05"""
import struct,hashlib,sys,os
d=open(sys.argv[1],'rb').read(); found=[]
for o in range(4,len(d)-8,8):
    w=struct.unpack_from('<I',d,o)[0]
    if (w>>24)&0x7f!=0x4a: continue
    num=(w>>16)&255 or 256; ad=w&0xffff
    if ad+num>2048 or o+4+num*8>len(d) or num<2: continue
    found.append((o,ad,num))
progs=[]
for o,ad,num in found:
    p=progs[-1] if progs else None
    if p and o>=p['end'] and o-p['end']<=40 and ad==p['next']:
        p['parts'].append((ad,d[o+4:o+4+num*8])); p['end']=o+4+num*8; p['next']=ad+num
    elif not p or o>=p['end']:
        progs.append({'off':o,'base':ad,'parts':[(ad,d[o+4:o+4+num*8])],'end':o+4+num*8,'next':ad+num})
os.makedirs('code',exist_ok=True)
for i,p in enumerate(progs):
    b=bytearray(16384)
    for ad,c in p['parts']: b[ad*8:ad*8+len(c)]=c
    open(f'code/{i:02d}_{p["base"]}.bin','wb').write(b)
# keep the real programs (the other hits are data that only looks like MPG)
import glob
for f in glob.glob('code/*.bin'):
    if not f.endswith(('_0.bin','_768.bin')): os.remove(f)
for f in glob.glob('code/*_768.bin'):
    b=bytearray(open(f,'rb').read()); b[0:16]=struct.pack('<IIII',0x8000033c,0x400002ff,0x8000033c,0x400002ff); b[16:768*8]=bytes(768*8-16); open(f,'wb').write(b)
print(len(progs),[(p['base'],p['next']-p['base']) for p in progs])
