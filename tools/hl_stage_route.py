#!/usr/bin/env python3
import sys
base=open(sys.argv[1]).read().strip().split(',')
k=int(sys.argv[2]); sel=int(sys.argv[3]) if len(sys.argv)>3 else 4715; gap=24
out=[]
for s in base:
    at,words=s.split(':',1)
    if at.startswith('@'): out.append(s); continue
    v=int(at)
    if v==sel:
        for i in range(k): out.append(f'{sel+i*gap}:DOWN')
        out.append(f'{sel+k*gap}:{words}')
    elif v>sel: out.append(f'{v+k*gap}:{words}')
    else: out.append(s)
print(','.join(out))
