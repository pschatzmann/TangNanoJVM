#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Phil Schatzmann
"""Concatenate .class files into a ROM image for the hardware class loader.

Format (all integers big-endian, like the class-file format itself):
    repeat: [u32 length][length bytes of a raw .class file]
    end:    [u32 0]
The boot class must come first; pass it first on the command line or with
--boot. Directories are searched recursively for *.class files.

Classes are stripped to what the loader uses (--keep: verbatim): field
attributes other than ConstantValue, method attributes other than Code, the
attributes inside Code (StackMapTable, LineNumberTable, ...) and class
attributes other than BootstrapMethods are dropped. The constant pool is
kept as it is, so cp indices do not change. Synchronized methods are
rewritten to lock in their code (sync_code); static ones lock a String
constant "<lock>" appended to the class's constant pool.

With --lib, the classes found there (files or directories) form a pool:
only what the inputs can reach is packed, after the inputs, method by
method (select(): a library method is kept if kept code calls its name
and descriptor; unused methods are removed). --whole keeps the selected
classes complete, for a boot ROM whose classes are also used by classes
loaded later from the SD card. With --keep, classes are reachable at class
level (named in a Class constant) and packed verbatim.

usage: pack_classes.py -o ROM.BIN [--boot path/Boot.class] [--keep]
                       [--lib dir-or-files ...] files-or-dirs...
"""
import argparse
import os
import struct
import sys


def collect(paths):
    out = []
    for p in paths:
        if os.path.isdir(p):
            for root, _, files in sorted(os.walk(p)):
                for f in sorted(files):
                    if f.endswith(".class"):
                        out.append(os.path.join(root, f))
        else:
            out.append(p)
    return out


def class_refs(d):
    """(this class name, set of class names in Class constants) of class file d."""
    u2 = lambda p: struct.unpack_from(">H", d, p)[0]
    n = u2(8)
    utf8, classes = {}, {}
    p, k = 10, 1
    while k < n:
        tag = d[p]
        if tag == 1:
            utf8[k] = d[p + 3:p + 3 + u2(p + 1)].decode("utf-8", "replace")
            p += 3 + u2(p + 1)
        else:
            if tag == 7:
                classes[k] = u2(p + 1)
            p += 1 + {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 16: 2, 19: 2, 20: 2, 15: 3}.get(tag, 4)
        k += 2 if tag in (5, 6) else 1
    names = set()
    for idx in classes.values():
        name = utf8[idx].lstrip("[")
        if name.startswith("L") and name.endswith(";"):
            name = name[1:-1]
        names.add(name)
    this = utf8[classes[u2(p + 2)]]
    return this, names - {this}


def reachable(files, pool):
    """The pool files (in pool order) reachable from the class files given."""
    by_name = {}
    for f in pool:
        by_name[class_refs(open(f, "rb").read())[0]] = f
    seen, todo = set(), list(files)
    while todo:
        f = todo.pop()
        for name in class_refs(open(f, "rb").read())[1]:
            g = by_name.get(name)
            if g and g not in seen and g not in files:
                seen.add(g)
                todo.append(g)
    return [f for f in pool if f in seen]


# ---------------------------------------------------------------- method-level selection

def _oplen(code, pc):
    """Length of the instruction at pc."""
    op = code[pc]
    if op == 0xc4:                                   # wide
        return 6 if code[pc + 1] == 0x84 else 4
    if op in (0xaa, 0xab):                           # tableswitch, lookupswitch
        q = pc + 1 + (-(pc + 1) % 4)
        if op == 0xaa:
            lo, hi = struct.unpack_from(">ii", code, q + 4)
            return q + 12 + 4 * (hi - lo + 1) - pc
        n = struct.unpack_from(">i", code, q + 4)[0]
        return q + 8 + 8 * n - pc
    if op in (0x10, 0x12, 0x15, 0x16, 0x17, 0x18, 0x19, 0x36, 0x37, 0x38, 0x39, 0x3a, 0xa9, 0xbc):
        return 2
    if op in (0x11, 0x13, 0x14, 0x84, 0xbb, 0xbd, 0xc0, 0xc1, 0xc6, 0xc7) or 0x99 <= op <= 0xa8 \
            or 0xb2 <= op <= 0xb8:
        return 3
    if op == 0xc5:
        return 4
    if op in (0xb9, 0xba, 0xc8, 0xc9):
        return 5
    return 1


class _Class:
    """What the selection needs from a class file."""

    def __init__(self, path, d):
        self.path, self.data = path, d
        u2 = lambda p: struct.unpack_from(">H", d, p)[0]
        u4 = lambda p: struct.unpack_from(">I", d, p)[0]
        n = u2(8)
        self.utf8, self.cls, self.ref, self.nat = {}, {}, {}, {}
        p, k = 10, 1
        while k < n:
            tag = d[p]
            if tag == 1:
                self.utf8[k] = d[p + 3:p + 3 + u2(p + 1)].decode("utf-8", "replace")
                p += 3 + u2(p + 1)
            else:
                if tag == 7:
                    self.cls[k] = u2(p + 1)
                elif tag in (9, 10, 11):
                    self.ref[k] = (u2(p + 1), u2(p + 3))
                elif tag == 12:
                    self.nat[k] = (u2(p + 1), u2(p + 3))
                p += 1 + {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 16: 2, 19: 2, 20: 2, 15: 3}.get(tag, 4)
            k += 2 if tag in (5, 6) else 1
        self.name = self.cname(u2(p + 2))
        self.supers = [self.cname(u2(p + 4))] if u2(p + 4) else []
        p += 6
        self.supers += [self.cname(u2(p + 2 + 2 * i)) for i in range(u2(p))]
        p += 2 + 2 * u2(p)
        nf, p = u2(p), p + 2
        for _ in range(nf):                          # fields
            p += 8
            for _ in range(u2(p - 2)):
                p += 6 + u4(p + 2)
        self.methods_at = p
        p += 2
        self.methods = []                            # (name, desc, access, code, start, end)
        for _ in range(u2(p - 2)):
            start = p
            acc, name, desc, na = u2(p), self.utf8[u2(p + 2)], self.utf8[u2(p + 4)], u2(p + 6)
            p += 8
            code = None
            for _ in range(na):
                if self.utf8.get(u2(p)) == "Code":
                    code = (p + 6, u4(p + 2))
                p += 6 + u4(p + 2)
            self.methods.append((name, desc, acc, code, start, p))
        self.methods_end = p

    def cname(self, k):
        n = self.utf8[self.cls[k]].lstrip("[")
        return n[1:-1] if n.startswith("L") and n.endswith(";") else n

    def uses(self, m):
        """(set of (name, desc) called, set of class names used) by method m."""
        calls, classes = set(), set()
        if m[3] is None:
            return calls, classes
        d = self.data
        cstart, _ = m[3]
        clen = struct.unpack_from(">I", d, cstart + 4)[0]
        code = d[cstart + 8:cstart + 8 + clen]
        pc = 0
        while pc < clen:
            op = code[pc]
            if op in (0x12, 0x13, 0xbb, 0xbd, 0xc0, 0xc1, 0xc5) or 0xb2 <= op <= 0xb9:
                k = code[pc + 1] if op == 0x12 else struct.unpack_from(">H", code, pc + 1)[0]
                if k in self.cls:
                    classes.add(self.cname(k))
                    if op in (0x12, 0x13):           # ldc Foo.class: Rt.ldcClass
                        classes.add("java/lang/Class")
                elif k in self.ref:
                    ci, ni = self.ref[k]
                    classes.add(self.cname(ci))
                    if op >= 0xb6:                   # invokes
                        nm, ds = self.nat[ni]
                        calls.add((self.utf8[nm], self.utf8[ds]))
            pc += _oplen(code, pc)
        ex = cstart + 8 + clen                       # exception table: catch types
        for i in range(struct.unpack_from(">H", d, ex)[0]):
            t = struct.unpack_from(">H", d, ex + 2 + 8 * i + 6)[0]
            if t:
                classes.add(self.cname(t))
        return calls, classes


def select(files, pool, prune=True):
    """[(path, class bytes)]: the input files (all methods kept) and the pool
    classes that their code can reach, method by method: a method is kept
    if its name and descriptor are called by kept code anywhere (so virtual
    and interface calls stay correct); constructors, static initialisers
    (they run at boot), abstract and native methods are always kept. A
    class is packed if kept code uses it, or it is a supertype of one.
    prune=False packs the selected classes with all their methods (for a
    boot ROM whose classes are also used by classes loaded later)."""
    by = {}
    for f in list(files) + list(pool):
        c = _Class(f, open(f, "rb").read())
        by.setdefault(c.name, c)
    roots = {_Class(f, open(f, "rb").read()).name for f in files}
    chosen, calls, kept = set(), set(), set()
    todo = list(roots)
    changed = True
    while changed:
        changed = False
        while todo:
            n = todo.pop()
            if n in chosen or n not in by:
                continue
            chosen.add(n)
            changed = True
            todo += by[n].supers
        for n in list(chosen):
            c = by[n]
            for i, m in enumerate(c.methods):
                if (n, i) in kept:
                    continue
                if (n in roots or m[0] in ("<init>", "<clinit>") or m[2] & 0x0500
                        or (m[0], m[1]) in calls):
                    kept.add((n, i))
                    changed = True
                    cl, cs = c.uses(m)
                    calls |= cl
                    todo += [x for x in cs if x not in chosen]
    out = []
    for f in list(files) + [f for f in pool if f not in files]:
        c = _Class(f, open(f, "rb").read())
        if c.name not in chosen or by[c.name].path != f:
            continue
        d = c.data
        if prune and c.name not in roots:
            ms = [m for i, m in enumerate(c.methods) if (c.name, i) in kept]
            body = b"".join(d[m[4]:m[5]] for m in ms)
            d = d[:c.methods_at] + struct.pack(">H", len(ms)) + body + d[c.methods_end:]
        out.append((f, d))
    return out


def sync_code(body, lock):
    """Code attribute body of a synchronized method, rewritten like javac
    compiles a synchronized block: monitorenter on entry, monitorexit before
    every return, and a catch-all handler (monitorexit, athrow) over the
    original code, so an exception leaving the method releases the lock.
    lock: the bytes that push the lock object (aload_0, or ldc_w of the
    class's lock constant). Branch offsets, switch padding and the exception
    table are relocated."""
    max_stack, max_locals, cl = struct.unpack_from(">HHI", body, 0)
    code = body[8:8 + cl]
    ne = struct.unpack_from(">H", body, 8 + cl)[0]
    exc = [struct.unpack_from(">HHHH", body, 10 + cl + 8 * i) for i in range(ne)]
    out = bytearray(lock + b"\xc2")                 # monitorenter
    where = {}                                       # old pc -> new pc
    fix = []                                         # (new op pc, field pos, old target, width)
    pc = 0
    while pc < cl:
        op, n = code[pc], _oplen(code, pc)
        where[pc] = len(out)
        if 0xac <= op <= 0xb1:                       # xreturn: release first
            out += lock + b"\xc3"
            out.append(op)
        elif op in (0xaa, 0xab):                     # switches: new padding
            q = pc + 1 + (-(pc + 1) % 4)
            npc = len(out)
            out.append(op)
            out += bytes(-(npc + 1) % 4)
            body_at = len(out)
            out += code[q:pc + n]
            fix.append((npc, body_at, pc + struct.unpack_from(">i", code, q)[0], 4))
            if op == 0xaa:
                lo, hi = struct.unpack_from(">ii", code, q + 4)
                for i in range(hi - lo + 1):
                    fix.append((npc, body_at + 12 + 4 * i,
                                pc + struct.unpack_from(">i", code, q + 12 + 4 * i)[0], 4))
            else:
                for i in range(struct.unpack_from(">i", code, q + 4)[0]):
                    fix.append((npc, body_at + 12 + 8 * i,
                                pc + struct.unpack_from(">i", code, q + 12 + 8 * i)[0], 4))
        elif 0x99 <= op <= 0xa8 or op in (0xc6, 0xc7):
            fix.append((len(out), len(out) + 1, pc + struct.unpack_from(">h", code, pc + 1)[0], 2))
            out += code[pc:pc + n]
        elif op in (0xc8, 0xc9):
            fix.append((len(out), len(out) + 1, pc + struct.unpack_from(">i", code, pc + 1)[0], 4))
            out += code[pc:pc + n]
        else:
            out += code[pc:pc + n]
        pc += n
    where[cl] = len(out)
    for npc, at, target, width in fix:
        off = where[target] - npc
        if width == 2:
            if not -32768 <= off <= 32767:
                sys.exit("pack_classes: branch out of range after the synchronized rewrite")
            struct.pack_into(">h", out, at, off)
        else:
            struct.pack_into(">i", out, at, off)
    start, end = len(lock) + 1, len(out)
    out += lock + b"\xc3\xbf"                      # handler: monitorexit, athrow
    table = [(where[a], where[b], where[h], t) for a, b, h, t in exc] + [(start, end, end, 0)]
    res = struct.pack(">HHI", max(max_stack + 1, 2), max_locals, len(out)) + out
    res += struct.pack(">H", len(table)) + b"".join(struct.pack(">HHHH", *e) for e in table)
    return res + b"\0\0"


def strip(d):
    """The class file d without the attributes the loader does not read."""
    u2 = lambda p: struct.unpack_from(">H", d, p)[0]
    u4 = lambda p: struct.unpack_from(">I", d, p)[0]
    n = u2(8)
    utf8 = {}
    p, k = 10, 1
    while k < n:
        tag = d[p]
        if tag == 1:
            utf8[k] = d[p + 3:p + 3 + u2(p + 1)]
            p += 3 + u2(p + 1)
        else:
            p += 1 + {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 16: 2, 19: 2, 20: 2, 15: 3}.get(tag, 4)
        k += 2 if tag in (5, 6) else 1
    cp_end = p
    p += 6
    p += 2 + 2 * u2(p)                               # interfaces
    out = bytearray(d[:p])
    static_lock = None                               # ldc_w of the class's lock String

    def lock_for(acc):
        nonlocal static_lock, out
        if not acc & 0x0008:
            return b"\x2a"                          # aload_0: this
        if static_lock is None:                      # append Utf8 + String to the constant pool
            text = b"<lock>"
            entries = b"\x01" + struct.pack(">H", len(text)) + text + b"\x08" + struct.pack(">H", n)
            out = out[:cp_end] + entries + out[cp_end:]
            struct.pack_into(">H", out, 8, n + 2)
            static_lock = b"\x13" + struct.pack(">H", n + 1)
        return static_lock

    def attrs(p, keep, lock=None):                   # -> (kept bytes, new count, end)
        kept, cnt = bytearray(), 0
        total, p = u2(p), p + 2
        for _ in range(total):
            name, ln = utf8.get(u2(p), b""), u4(p + 2)
            body = d[p + 6:p + 6 + ln]
            if name in keep:
                if name == b"Code":                  # drop the Code sub-attributes
                    cl = struct.unpack_from(">I", body, 4)[0]
                    el = struct.unpack_from(">H", body, 8 + cl)[0]
                    body = body[:10 + cl + 8 * el] + b"\0\0"
                    if lock is not None:
                        body = sync_code(body, lock)
                kept += d[p:p + 2] + struct.pack(">I", len(body)) + body
                cnt += 1
            p += 6 + ln
        return kept, cnt, p

    for keep in ((b"ConstantValue",), (b"Code",)):  # fields, methods
        out += d[p:p + 2]
        cnt, p = u2(p), p + 2
        for _ in range(cnt):
            acc = u2(p)
            sync = keep == (b"Code",) and acc & 0x0020 and not acc & 0x0500   # not native/abstract
            kept, c, end = attrs(p + 6, keep, lock_for(acc) if sync else None)
            if sync:                                 # now locked by the code itself
                acc &= ~0x0020
            out += struct.pack(">H", acc) + d[p + 2:p + 6] + struct.pack(">H", c) + kept
            p = end
    kept, c, p = attrs(p, (b"BootstrapMethods",))
    out += struct.pack(">H", c) + kept
    assert p == len(d), "pack_classes: trailing bytes"
    return bytes(out)


def main():
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("-o", "--output", required=True)
    ap.add_argument("--boot", help="boot class, placed first")
    ap.add_argument("--keep", action="store_true", help="do not strip the classes")
    ap.add_argument("--lib", nargs="+", default=[],
                    help="class pool: only the classes reachable from the inputs are packed")
    ap.add_argument("--whole", action="store_true",
                    help="pack the selected library classes with all their methods (boot ROM "
                         "for classes loaded later, e.g. from the SD card)")
    ap.add_argument("-v", "--verbose", action="store_true", help="list the packed classes and sizes")
    ap.add_argument("inputs", nargs="*")
    a = ap.parse_args()

    files = collect(a.inputs)
    if a.boot:
        boot = os.path.abspath(a.boot)
        files = [a.boot] + [f for f in files if os.path.abspath(f) != boot]
    if not files:
        sys.exit("pack_classes: no .class files given")
    if a.lib:
        keep = {os.path.abspath(f) for f in files}
        pool = [f for f in collect(a.lib) if os.path.abspath(f) not in keep]
        if a.keep:                                   # verbatim: class-level reachability
            items = [(f, open(f, "rb").read()) for f in files + reachable(files, pool)]
        else:
            items = select(files, pool, prune=not a.whole)
    else:
        items = [(f, open(f, "rb").read()) for f in files]

    image = bytearray()
    for f, data in items:
        if data[:4] != b"\xca\xfe\xba\xbe":
            sys.exit(f"pack_classes: {f} is not a class file")
        if not a.keep:
            data = strip(data)
        image += struct.pack(">I", len(data)) + data
        if a.verbose:
            print(f"{len(data):7d}  {f}")
    image += struct.pack(">I", 0)

    with open(a.output, "wb") as fh:
        fh.write(image)
    print(f"pack_classes: {len(items)} classes, {len(image)} bytes -> {a.output}")


if __name__ == "__main__":
    main()
