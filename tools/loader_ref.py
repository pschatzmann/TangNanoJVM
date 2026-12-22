#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Phil Schatzmann
"""Reference model for rtl/class_loader.v.

Parses .class files independently, replays the loader's allocation and
compares every word the loader writes (class table, class records, raw
bytes, constant-pool, interface, field, bitmap and method tables) with an
SDRAM dump written by sim/tb_loader.v ("aaaaaa dddddddd" per line, byte
address and word). Also cross-checks the parse against `javap -v`.

usage: loader_ref.py --dump loader_dump.txt [--status status.txt] [--javap] classes...
       (classes in load order)
"""
import argparse
import ctypes
import re
import struct
import subprocess
import sys

CLASS_TAB = 0x001000
CLASS_HEAP = 0x002000

H_CLINIT = None  # set below


def djb2a(data):
    h = 5381
    for b in data:
        h = ((h * 33) ^ b) & 0xFFFFFFFF
    return h


H_CLINIT = djb2a(b"<clinit>")
H_CODE = djb2a(b"Code")
H_CONSTVAL = djb2a(b"ConstantValue")


def rotl16(x):
    return ((x << 16) | (x >> 16)) & 0xFFFFFFFF


def align16(a):
    return (a + 15) & ~15


def desc_info(data):
    """Same state machine as S_CP_UBYTES: {first, ret char, ret slots, arg slots}."""
    dst, arg, ret_ch, ret_slots = 0, 0, 0, 0
    first = data[0] if data else 0
    for c in data:
        ch = chr(c)
        if dst == 0:
            dst = 1 if ch == "(" else 5
        elif dst in (1, 3):
            if ch == ")" and dst == 1:
                dst = 4
            elif ch == "L":
                if dst == 1:
                    arg += 1
                dst = 2
            elif ch == "[":
                if dst == 1:
                    arg += 1
                dst = 3
            elif dst == 1:
                arg += 2 if ch in "JD" else 1
            else:
                dst = 1
        elif dst == 2:
            if ch == ";":
                dst = 1
        elif dst == 4:
            ret_ch = c
            ret_slots = 0 if ch == "V" else 2 if ch in "JD" else 1
            dst = 5
    return (first << 24) | (ret_ch << 16) | ((ret_slots & 0xFF) << 8) | (arg & 0xFF)


def d2f_bits(hi, lo):
    d = struct.unpack(">d", struct.pack(">II", hi, lo))[0]
    return struct.unpack(">I", struct.pack(">f", ctypes.c_float(d).value))[0]


class Reader:
    def __init__(self, data):
        self.d, self.p = data, 0

    def u1(self):
        v = self.d[self.p]
        self.p += 1
        return v

    def u2(self):
        v = struct.unpack_from(">H", self.d, self.p)[0]
        self.p += 2
        return v

    def u4(self):
        v = struct.unpack_from(">I", self.d, self.p)[0]
        self.p += 4
        return v


class ClassFile:
    """Plain class-file parser (independent of the RTL)."""

    def __init__(self, path):
        self.path = path
        self.data = open(path, "rb").read()
        r = Reader(self.data)
        assert r.u4() == 0xCAFEBABE
        r.u4()
        self.cp_count = r.u2()
        self.cp = [None] * self.cp_count  # (tag, data_offset, payload)
        k = 1
        while k < self.cp_count:
            tag = r.u1()
            off = r.p
            if tag == 1:
                n = r.u2()
                payload = self.data[r.p:r.p + n]
                r.p += n
            elif tag in (3, 4):
                payload = r.u4()
            elif tag in (5, 6):
                payload = (r.u4(), r.u4())
            elif tag in (7, 8, 16, 19, 20):
                payload = r.u2()
            elif tag in (9, 10, 11, 12, 17, 18):
                payload = (r.u2(), r.u2())
            elif tag == 15:
                payload = (r.u1(), r.u2())
            else:
                raise ValueError(f"{path}: cp tag {tag}")
            self.cp[k] = (tag, off, payload)
            k += 2 if tag in (5, 6) else 1
        self.access, self.this_idx, self.super_idx = r.u2(), r.u2(), r.u2()
        self.ifaces = [r.u2() for _ in range(r.u2())]
        self.fields = [self.member(r, False) for _ in range(r.u2())]
        self.methods = [self.member(r, True) for _ in range(r.u2())]
        for _ in range(r.u2()):
            r.u2()
            n = r.u4()          # not r.p += r.u4(): r.p would be read before u4() moves it
            r.p += n
        assert r.p == len(self.data)

    def utf8(self, k):
        t = self.cp[k]
        assert t[0] == 1
        return t[2]

    def member(self, r, is_method):
        m = {"acc": r.u2(), "name": r.u2(), "desc": r.u2(), "const": 0,
             "code_off": None, "code_len": 0, "max_s": 0, "max_l": 0,
             "ex_off": None, "ex_cnt": 0}
        for _ in range(r.u2()):
            an = self.utf8(r.u2())
            alen = r.u4()
            end = r.p + alen
            if not is_method and an == b"ConstantValue" and alen == 2:
                m["const"] = r.u2()
            elif is_method and an == b"Code":
                m["max_s"], m["max_l"] = r.u2(), r.u2()
                m["code_len"] = r.u4()
                m["code_off"] = r.p
                r.p += m["code_len"]
                m["ex_cnt"] = r.u2()
                m["ex_off"] = r.p
            r.p = end
        return m


class Checker:
    def __init__(self, dump):
        self.mem = dump
        self.errors = 0
        self.checked = 0

    def word(self, addr, want, what):
        self.checked += 1
        got = self.mem.get(addr)
        if got != want:
            self.errors += 1
            if self.errors <= 25:
                g = "missing" if got is None else f"{got:08x}"
                print(f"MISMATCH {what} @{addr:06x}: got {g} want {want:08x}")


def check(classes, dump, status):
    ck = Checker(dump)
    cursor = CLASS_HEAP
    static_ptr = 0
    for cid, cf in enumerate(classes):
        name = cf.path
        rec = cursor
        raw = rec + 64
        tab = align16(raw + len(cf.data))
        ck.word(CLASS_TAB + 8 * cid, rec, f"{name} class table")

        # raw bytes (little-endian lanes, last word zero padded)
        padded = cf.data + bytes((-len(cf.data)) % 4)
        for k in range(0, len(padded), 4):
            ck.word(raw + k, struct.unpack_from("<I", padded, k)[0], f"{name} raw +{k}")

        cp_base = tab
        tab += 16 * cf.cp_count
        hashes = {}
        for k in range(1, cf.cp_count):
            e = cf.cp[k]
            a = cp_base + 16 * k
            if e is None:                      # second slot of long/double
                for w in range(4):
                    ck.word(a + 4 * w, 0, f"{name} cp#{k} (unusable) w{w}")
                continue
            tag, off, p = e
            w = [(tag << 24) | (raw + off), 0, 0, 0]
            if tag == 1:
                w[1] = len(p)
                w[2] = desc_info(p)
                w[3] = djb2a(p)
                hashes[k] = (w[3], w[2])
            elif tag in (3, 4):
                w[1] = p
            elif tag in (5, 6):
                w[1], w[2] = p
                if tag == 6:
                    w[3] = d2f_bits(*p)
            elif tag in (7, 8, 16, 19, 20):
                w[1] = p
            elif tag in (9, 10, 11, 12, 17, 18):
                w[1] = (p[0] << 16) | p[1]
            elif tag == 15:
                w[1] = (p[0] << 16) | p[1]
            for n in range(4):
                ck.word(a + 4 * n, w[n], f"{name} cp#{k} tag {tag} w{n}")

        iface_base = tab
        for n, ix in enumerate(cf.ifaces):
            ck.word(iface_base + 4 * n, ix, f"{name} iface {n}")
        tab = align16(tab + 4 * len(cf.ifaces))

        nf = len(cf.fields)
        field_base = tab
        bm_base = tab + 16 * nf
        tab = align16(tab + 16 * nf + 4 * ((nf + 15) >> 4))
        static_first = static_ptr
        inst = 0
        bitmap = 0
        for n, f in enumerate(cf.fields):
            nh, _ = hashes[f["name"]]
            dh, di = hashes[f["desc"]]
            t = di >> 24
            wide = chr(t) in "JD"
            if f["acc"] & 0x0008:
                slot = static_ptr
                static_ptr += 2 if wide else 1
            else:
                slot = inst
                if chr(t) in "L[":
                    bitmap |= 1 << inst
                inst += 2 if wide else 1
            a = field_base + 16 * n
            ck.word(a, (f["acc"] << 16) | f["name"], f"{name} field {n} w0")
            ck.word(a + 4, (f["desc"] << 16) | f["const"], f"{name} field {n} w1")
            ck.word(a + 8, (t << 24) | slot, f"{name} field {n} w2")
            ck.word(a + 12, nh ^ rotl16(dh), f"{name} field {n} w3")
        for n in range((inst + 31) // 32):
            ck.word(bm_base + 4 * n, (bitmap >> (32 * n)) & 0xFFFFFFFF, f"{name} bitmap {n}")

        method_base = tab
        tab += 32 * len(cf.methods)
        clinit = 0
        for n, m in enumerate(cf.methods):
            nh, _ = hashes[m["name"]]
            dh, di = hashes[m["desc"]]
            if nh == H_CLINIT:
                clinit = n + 1
            a = method_base + 32 * n
            code = raw + m["code_off"] if m["code_off"] is not None else 0
            ex = raw + m["ex_off"] if m["ex_off"] is not None else 0
            w = [(m["acc"] << 16) | m["name"],
                 (m["desc"] << 16) | (((di >> 16) & 0xFF) << 8) | (di & 0xFF),
                 code, (m["max_s"] << 16) | m["max_l"], m["code_len"], ex,
                 (m["ex_cnt"] << 16) | (((di >> 8) & 0xFF) << 8),
                 nh ^ rotl16(dh)]
            for k in range(8):
                ck.word(a + 4 * k, w[k], f"{name} method {n} w{k}")

        name_idx = cf.cp[cf.this_idx][2]
        r = [raw, len(cf.data), cp_base, (cf.cp_count << 16) | cf.access,
             (cf.this_idx << 16) | cf.super_idx, len(cf.ifaces) << 16, iface_base,
             field_base, (nf << 16) | inst, method_base, (len(cf.methods) << 16) | clinit,
             ((static_ptr - static_first) << 16) | static_first, bm_base,
             hashes[name_idx][0], 0, 0]
        for k in range(16):
            ck.word(rec + 4 * k, r[k], f"{name} record r{k}")
        ck.word(CLASS_TAB + 8 * cid + 4, r[13], f"{name} class table hash")
        cursor = tab

    if status is not None:
        want = {"class_count": len(classes), "cursor": cursor, "static_used": static_ptr, "error": 0}
        for k, v in want.items():
            ck.checked += 1
            if status.get(k) != v:
                ck.errors += 1
                print(f"MISMATCH status {k}: got {status.get(k)} want {v}")
    return ck


TAGS = {"Utf8": 1, "Integer": 3, "Float": 4, "Long": 5, "Double": 6, "Class": 7, "String": 8,
        "Fieldref": 9, "Methodref": 10, "InterfaceMethodref": 11, "NameAndType": 12,
        "MethodHandle": 15, "MethodType": 16, "Dynamic": 17, "InvokeDynamic": 18}


def javap_check(cf):
    """Cross-check the Python parse against javap -v."""
    out = subprocess.run(["javap", "-v", "-p", cf.path], capture_output=True, text=True,
                         check=True).stdout
    errs = 0
    for m in re.finditer(r"^\s+#(\d+) = (\w+)", out, re.M):
        k, tag = int(m.group(1)), TAGS.get(m.group(2))
        if cf.cp[k] is None or cf.cp[k][0] != tag:
            print(f"JAVAP {cf.path}: cp#{k} {m.group(2)}")
            errs += 1
    code = [m for m in cf.methods if m["code_off"] is not None]
    found = re.findall(r"stack=(\d+), locals=(\d+), args_size=(\d+)", out)
    if len(found) != len(code):
        print(f"JAVAP {cf.path}: {len(found)} Code attributes, parsed {len(code)}")
        errs += 1
    for m, (st, lo, ar) in zip(code, found):
        # javap's args_size counts parameters (+ this), not slots
        params = re.findall(r"\[*(?:L[^;]*;|[BCDFIJSZ])", cf.utf8(m["desc"]).decode().split(")")[0][1:])
        args = len(params) + (0 if m["acc"] & 0x0008 else 1)
        # the slot count must still cover the parameters (max_locals >= slots)
        di = desc_info(cf.utf8(m["desc"]))
        slots = (di & 0xFF) + (0 if m["acc"] & 0x0008 else 1)
        if slots > m["max_l"] or slots != args + sum(p in ("J", "D") for p in params):
            print(f"JAVAP {cf.path}: {cf.utf8(m['name'])} slot count {slots} inconsistent")
            errs += 1
        if (m["max_s"], m["max_l"], args) != (int(st), int(lo), int(ar)):
            print(f"JAVAP {cf.path}: {cf.utf8(m['name'])} stack/locals/args "
                  f"{m['max_s']}/{m['max_l']}/{args} vs {st}/{lo}/{ar}")
            errs += 1
    return errs


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dump", required=True)
    ap.add_argument("--status")
    ap.add_argument("--javap", action="store_true")
    ap.add_argument("classes", nargs="+")
    a = ap.parse_args()

    dump = {}
    for line in open(a.dump):
        parts = line.split()
        if len(parts) == 2 and "x" not in parts[1].lower():
            dump[int(parts[0], 16)] = int(parts[1], 16)
    status = None
    if a.status:
        status = {}
        for line in open(a.status):
            for kv in line.split():
                if "=" in kv:
                    k, v = kv.split("=")
                    status[k] = int(v, 0)

    classes = [ClassFile(p) for p in a.classes]
    errs = 0
    if a.javap:
        for cf in classes:
            errs += javap_check(cf)
        print(f"javap cross-check: {len(classes)} classes, {errs} differences")
    ck = check(classes, dump, status)
    errs += ck.errors
    print(f"loader_ref: {len(classes)} classes, {ck.checked} words checked, {ck.errors} mismatches")
    print("PASS loader_ref" if errs == 0 else "FAIL loader_ref")
    sys.exit(0 if errs == 0 else 1)


if __name__ == "__main__":
    main()
