#!/usr/bin/env python3
import sys, argparse
p = argparse.ArgumentParser()
p.add_argument('base'); p.add_argument('--char', default=''); p.add_argument('--char-at', type=int, default=4373)
p.add_argument('--mix', action='store_true')
a = p.parse_args()
steps = open(a.base).read().strip().split(',')
MIX = ['CIRCLE', 'CIRCLE', 'RIGHT*18', 'CIRCLE', 'SQUARE', 'CROSS', 'CIRCLE', 'TRIANGLE', 'CIRCLE', 'R2*18', 'R1',
       'SQUARE', 'LEFT*18', 'CIRCLE', 'CROSS CIRCLE', 'TRIANGLE CIRCLE', 'L1', 'SQUARE', 'RIGHT*30', 'CIRCLE']
out = []; fights = {}
for s in steps:
    at, words = s.split(':', 1)
    if at.startswith('@'):
        n, off = at[1:].split('+'); fights.setdefault(n, []).append(int(off))
        if not a.mix: out.append(s)
        continue
    if a.char and int(at) == a.char_at: words = a.char + ' ' + words
    out.append(f'{at}:{words}')
if a.mix:
    for n, offs in fights.items():
        v = min(offs); i = 0
        while v <= max(offs):
            w = MIX[i % len(MIX)]; out.append(f'@{n}+{v}:{w}')
            hold = max([int(x.split('*')[1]) for x in w.split() if '*' in x] or [6])
            v += max(12, hold + 6) * len(w.split()); i += 1
print(','.join(out))
