#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Phil Schatzmann
"""Convert ROM.BIN into a $readmemh file for rtl/rom_src.v.

One byte per line (two hex digits), padded with zeros to --size bytes so
the whole BSRAM is initialised. Fails if the image does not fit.

With --words (the rom_src format) the output is one 32-bit word per line
(byte 4w in bits 7:0 of word w, used by testbenches as the reference), and
OUTPUT.b0, ..., OUTPUT.b9, OUTPUT.ba, ... OUTPUT.bv (one character: 0-9,
then a-z, as in rom_src) hold the same words split into blocks of 512 words
(2 KB), one file per BSRAM block of rom_src; at most 36 blocks (72 KB).

usage: make_rom.py ROM.BIN rom.hex [--size 32768] [--words]
"""
import argparse
import sys


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("input")
    ap.add_argument("output")
    ap.add_argument("--size", type=int, default=32768,
                    help="ROM size in bytes (rom_src ROM_BYTES)")
    ap.add_argument("--words", action="store_true",
                    help="32-bit little-endian words per line (rom_src)")
    a = ap.parse_args()

    data = open(a.input, "rb").read()
    if len(data) > a.size:
        sys.exit(f"make_rom: image is {len(data)} bytes, ROM holds {a.size}")
    data += bytes(a.size - len(data))
    if a.words and (a.size % 2048 or a.size > 36 * 2048):
        sys.exit("make_rom: --words needs a multiple of 2048 bytes, at most 72 KB")
    with open(a.output, "w") as fh:
        if a.words:
            for k in range(0, len(data), 4):
                fh.write(f"{int.from_bytes(data[k:k + 4], 'little'):08x}\n")
        else:
            for b in data:
                fh.write(f"{b:02x}\n")
    if a.words:
        for blk in range(a.size // 2048):
            c = "0123456789abcdefghijklmnopqrstuvwxyz"[blk]
            with open(f"{a.output}.b{c}", "w") as fb:
                for k in range(blk * 2048, (blk + 1) * 2048, 4):
                    fb.write(f"{int.from_bytes(data[k:k + 4], 'little'):08x}\n")
    print(f"make_rom: {a.input} -> {a.output} ({len(open(a.input, 'rb').read())} of {a.size} bytes)")


if __name__ == "__main__":
    main()
