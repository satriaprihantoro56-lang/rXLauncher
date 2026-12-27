#!/usr/bin/env python3
"""Disassembler MIPS ringkas. Pakai: mipsdis.py <SLES|overlay> <alamat hex> [jumlah] [base overlay]"""
import sys,struct
R='zr at v0 v1 a0 a1 a2 a3 t0 t1 t2 t3 t4 t5 t6 t7 s0 s1 s2 s3 s4 s5 s6 s7 t8 t9 k0 k1 gp sp s8 ra'.split()
def s16(x): return x-0x10000 if x&0x8000 else x
def one(a,w):
    op,rs,rt,rd,sh,fn,im=w>>26,(w>>21)&31,(w>>16)&31,(w>>11)&31,(w>>6)&31,w&63,w&0xffff
    mem={0x20:'lb',0x21:'lh',0x23:'lw',0x24:'lbu',0x25:'lhu',0x28:'sb',0x29:'sh',0x2b:'sw',0x37:'ld',0x3f:'sd',0x1e:'lq',0x1f:'sq'}
    imm={8:'addi',9:'addiu',10:'slti',11:'sltiu',12:'andi',13:'ori',25:'daddiu'}
    br={4:'beq',5:'bne',20:'beql',21:'bnel'}
    if w==0: return 'nop'
    if op in mem: return f'{mem[op]} {R[rt]},{s16(im):#x}({R[rs]})'
    if op in (0x31,0x39): return f"{'lwc1' if op==0x31 else 'swc1'} f{rt},{s16(im):#x}({R[rs]})"
    if op in imm: return f'{imm[op]} {R[rt]},{R[rs]},{s16(im):#x}'
    if op==15: return f'lui {R[rt]},{im:#x}'
    if op in br: return f'{br[op]} {R[rs]},{R[rt]},{a+4+s16(im)*4:#x}'
    if op in (6,7,22,23): return f"{ {6:'blez',7:'bgtz',22:'blezl',23:'bgtzl'}[op]} {R[rs]},{a+4+s16(im)*4:#x}"
    if op==1: return f'regimm{rt} {R[rs]},{a+4+s16(im)*4:#x}'
    if op in (2,3): return f"{'j' if op==2 else 'jal'} {(w&0x3ffffff)<<2:#x}"
    if op==0:
        if fn==8: return f'jr {R[rs]}'
        if fn==9: return f'jalr {R[rs]}'
        n={0:'sll',2:'srl',3:'sra',33:'addu',35:'subu',36:'and',37:'or',42:'slt',43:'sltu',45:'daddu',11:'movn',10:'movz',24:'mult',26:'div'}.get(fn,f'sp{fn}')
        return f'{n} {R[rd]},{R[rt]},{sh}' if fn in(0,2,3) else f'{n} {R[rd]},{R[rs]},{R[rt]}'
    if op==17:
        if rs==0: return f'mfc1 {R[rt]},f{rd}'
        if rs==4: return f'mtc1 {R[rt]},f{rd}'
        if rs==8: return f"bc1{'t' if rt&1 else 'f'} {a+4+s16(im)*4:#x}"
        n={0:'add.s',1:'sub.s',2:'mul.s',3:'div.s',6:'mov.s',7:'neg.s',5:'abs.s',32:'cvt.s.w',36:'cvt.w.s',0x32:'c.eq',0x34:'c.lt',0x36:'c.le'}.get(fn,f'fp{fn}')
        return f'{n} f{sh},f{rd},f{rt}'
    return f'op{op:#x} {w:08x}'
if __name__=='__main__':
    d=open(sys.argv[1],'rb').read(); a=int(sys.argv[2],16); n=int(sys.argv[3]) if len(sys.argv)>3 else 60
    base=int(sys.argv[4],16) if len(sys.argv)>4 else None
    if base is None:
        ph=struct.unpack_from('<I',d,28)[0]; _,off,va=struct.unpack_from('<3I',d,ph); base=va-off
    for i in range(n):
        x=a+i*4; print(f'{x:06x}  {one(x,struct.unpack_from("<I",d,x-base)[0])}')
