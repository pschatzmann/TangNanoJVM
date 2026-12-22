#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Phil Schatzmann
"""Replace the boot ROM contents in a routed nextpnr JSON (no re-synthesis).

usage: patch_rom.py in_pnr.json rom.hex out_pnr.json
rom.hex.b0 ... (tools/make_rom.py --words) give the 512 x 32 words of each
2 KB block. INIT_RAM_xx rows hold 8 words each at a 36-bit stride (data in
bits 31:0 of each 36-bit slot), word 0 in the low bits.
"""
import json, re, sys

src, rom, dst = sys.argv[1:4]
d = json.load(open(src))
mod = d['modules'][next(iter(d['modules']))]
cells = mod['cells']
pat = re.compile(r'u_jvm\.g_bram\.u_rom\.g_blk\[(\d+)\]\.g_mem\.m\.0\.0$')
have = {int(m.group(1)): n for n in cells for m in [pat.search(n)] if m}

def words(b):
    c = str(b) if b < 10 else chr(ord('a') + b - 10)
    try:
        ws = [int(l, 16) for l in open(f'{rom}.b{c}') if l.strip()]
    except FileNotFoundError:
        return None
    return ws + [0] * (512 - len(ws))

b = 0
while True:
    ws = words(b)
    if ws is None:
        break
    if b not in have:
        if any(ws):
            sys.exit(f'block {b} has content but no BSRAM cell in the design')
    else:
        p = cells[have[b]]['parameters']
        for r in range(64):
            v = 0
            for k in range(8):
                v |= ws[8 * r + k] << (36 * k)
            p['INIT_RAM_%02X' % r] = format(v, '0288b')
    b += 1
for k in have:
    if k >= b:
        sys.exit(f'design has block {k}, the image only {b}')
json.dump(d, open(dst, 'w'))
print(f'patched {len(have)} blocks')
