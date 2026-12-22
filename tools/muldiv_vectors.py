#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Phil Schatzmann
"""Test vectors for rtl/muldiv.v with Java semantics (imul/idiv/irem).
Line format (hex): op a b expected div0"""
import random
import sys


def java(op, w, a, b):
    m = (1 << w) - 1
    sa = a - (1 << w) if a >> (w - 1) else a
    sb = b - (1 << w) if b >> (w - 1) else b
    if op == 0:
        return (sa * sb) & m, 0
    if sb == 0:
        return 0, 1
    q = abs(sa) // abs(sb)
    if (sa < 0) != (sb < 0):
        q = -q
    r = sa - q * sb
    return (q if op == 1 else r) & m, 0


random.seed(int(sys.argv[2]) if len(sys.argv) > 2 else 1)
out = open(sys.argv[1], "w")
for w in (32,):
    m = (1 << w) - 1
    edge = [0, 1, 2, 3, 7, 10, m, m - 1, 1 << (w - 1), (1 << (w - 1)) - 1, (1 << (w - 1)) + 1]
    for op in (0, 1, 2):
        for k in range(4000):
            pick = lambda: random.choice(edge) if random.random() < 0.3 else (
                random.getrandbits(random.choice((4, 8, 16, w // 2, w))) * random.choice((1, m)) & m)
            a, b = pick(), pick()
            r, z = java(op, w, a, b)
            out.write(f"{op:x} {a:08x} {b:08x} {r:08x} {z:x}\n")
