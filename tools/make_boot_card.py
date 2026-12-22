#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Phil Schatzmann
"""Build a bootable SD card image for java/boot/Boot.java.

The image (tools/make_sd_image.sh: MBR + FAT32) holds /BOOT.CFG with the
main class name and /CLASSES.PAK with every class of the given
directories, stripped like the boot ROM (pack_classes.strip). Write it to
a card with dd, or use it with sim/sd_model.v. With --dir the same two
files are written to a directory instead, to copy onto the root of an
existing FAT32 card.

CLASSES.PAK (little-endian 32-bit words): the class count N, then N
entries {djb2a hash of the binary name ("java/util/ArrayList"), first
sector, length in bytes}; the index is padded to a 512-byte sector and
every class starts on a sector of its own, so Boot finds a class with one
index search and reads it with whole-sector reads (scanning large FAT
directories in Java is slow).

    make_boot_card.py -o sd.img --main Hello build/card/app build/card/lib
    make_boot_card.py --dir build/card/files --main Hello build/card/app ...
"""
import argparse
import glob
import os
import subprocess
import sys
import struct
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import pack_classes  # noqa: E402


def djb2a(data):
    h = 5381
    for b in data:
        h = ((h * 33) ^ b) & 0xFFFFFFFF
    return h


def write_pak(path, classes):
    """classes: [(binary name, class bytes)] -> CLASSES.PAK at path."""
    index, body, seen = [], b"", {}
    sec = (4 + 12 * len(classes) + 511) // 512
    for name, data in classes:
        h = djb2a(name.encode())
        if h in seen:
            sys.exit(f"make_boot_card: hash collision {name} / {seen[h]}")
        seen[h] = name
        index.append(struct.pack("<III", h, sec + len(body) // 512, len(data)))
        body += data + bytes(-len(data) % 512)
    head = struct.pack("<I", len(classes)) + b"".join(index)
    open(path, "wb").write(head + bytes(-len(head) % 512) + body)


def collect(dirs):
    """Stripped classes of the package roots dirs: [(binary name, bytes)];
    the first directory wins for a class in several."""
    out, seen = [], set()
    for d in dirs:
        for p in sorted(glob.glob(os.path.join(d, "**/*.class"), recursive=True)):
            name = os.path.relpath(p, d)[:-len(".class")].replace(os.sep, "/")
            if name not in seen:
                seen.add(name)
                out.append((name, pack_classes.strip(open(p, "rb").read())))
    return out


def main():
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("-o", "--output", help="card image to write")
    ap.add_argument("--dir", help="directory to write the card files to")
    ap.add_argument("--main", required=True, help="main class (binary name, dots or slashes)")
    ap.add_argument("dirs", nargs="+", help="class directories (package roots)")
    a = ap.parse_args()
    if not a.output and not a.dir:
        ap.error("give -o and/or --dir")
    classes = collect(a.dirs)
    with tempfile.TemporaryDirectory() as tmp:
        root = a.dir or tmp                                # card root
        os.makedirs(root, exist_ok=True)
        cfg = os.path.join(root, "BOOT.CFG")
        open(cfg, "w").write(a.main + "\n")
        pak = os.path.join(root, "CLASSES.PAK")
        write_pak(pak, classes)
        if a.output:
            subprocess.run([os.path.join(os.path.dirname(os.path.abspath(__file__)), "make_sd_image.sh"),
                            a.output, f"{cfg}:/BOOT.CFG", f"{pak}:/CLASSES.PAK"],
                           check=True, stdout=subprocess.DEVNULL)
    print(f"make_boot_card: {len(classes)} classes, main {a.main} ->",
          " and ".join(x for x in (a.output, a.dir) if x))


if __name__ == "__main__":
    main()
