#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Phil Schatzmann
"""Desugars lambdas and method references (invokedynamic with
LambdaMetafactory) into ordinary classes, so the JVM needs no
invokedynamic, method handles or class spinning at run time.

    python3 tools/lambdas.py DIR...   (rewrites the .class files in place)

For each invokedynamic call site of class Outer a class Outer$$Lambda$N is
written: final fields for the captured values, a constructor, a static
factory create(captured) and the interface method (plus the bridges of
altMetafactory), which loads the fields and its arguments, adapts them
(checkcast, boxing, unboxing, widening) to the implementation method and
calls it. The 5-byte invokedynamic becomes invokestatic create + 2 nops, so
no offsets move (stack map frames stay valid: the stack effect is the same).

Private implementation methods (javac's lambda$main$0) are made package
private when static; private instance methods are called through a static
bridge method added to Outer (invokespecial must stay inside Outer).
The generated classes have no branches, so they need no StackMapTable and
pass the HotSpot verifier: the host runs the same desugared classes.
"""
import glob
import os
import struct
import sys

LMF = "java/lang/invoke/LambdaMetafactory"
WRAP = {"Z": "java/lang/Boolean", "B": "java/lang/Byte", "C": "java/lang/Character",
        "S": "java/lang/Short", "I": "java/lang/Integer", "J": "java/lang/Long",
        "F": "java/lang/Float", "D": "java/lang/Double"}
UNWRAP = {"L" + v + ";": k for k, v in WRAP.items()}
PRIM_VALUE = {"Z": "booleanValue", "B": "byteValue", "C": "charValue", "S": "shortValue",
              "I": "intValue", "J": "longValue", "F": "floatValue", "D": "doubleValue"}
WIDEN = {("I", "J"): 0x85, ("I", "F"): 0x86, ("I", "D"): 0x87, ("J", "F"): 0x89,
         ("J", "D"): 0x8a, ("F", "D"): 0x8d}


def parse_desc(d):
    """'(I[JLx;)V' -> (['I', '[J', 'Lx;'], 'V')"""
    args, i = [], 1
    while d[i] != ")":
        j = i
        while d[j] == "[":
            j += 1
        j = d.index(";", j) + 1 if d[j] == "L" else j + 1
        args.append(d[i:j])
        i = j
    return args, d[i + 1:]


def words(t):
    return 0 if t == "V" else 2 if t in ("J", "D") else 1


def stack_kind(t):
    """I for boolean/byte/char/short/int, else the type letter (L for refs)."""
    return "I" if t in "ZBCSI" else "L" if t[0] in "L[" else t


def class_of(t):
    """Class constant name of a reference descriptor."""
    return t[1:-1] if t[0] == "L" else t


class ConstPool:
    """Constant pool of a class file: parsed entries plus appended ones."""

    def __init__(self, entries=None):
        self.e = entries if entries is not None else [None]   # [tag, value] or None
        self.idx = {}

    def _add(self, key, raw):
        if key in self.idx:
            return self.idx[key]
        self.e.append(raw)
        self.idx[key] = len(self.e) - 1
        return self.idx[key]

    def utf8(self, s):
        return self._add(("u", s), (1, s))

    def int(self, v):
        return self._add(("i", v), (3, v))

    def cls(self, n):
        return self._add(("c", n), (7, self.utf8(n)))

    def nat(self, n, d):
        return self._add(("n", n, d), (12, (self.utf8(n), self.utf8(d))))

    def ref(self, tag, c, n, d):
        return self._add(("r", tag, c, n, d), (tag, (self.cls(c), self.nat(n, d))))

    def get_utf8(self, i):
        return self.e[i][1]

    def get_cls(self, i):
        return self.get_utf8(self.e[i][1])

    def get_ref(self, i):
        """(tag, class, name, desc) of a Field/Method/InterfaceMethodref"""
        tag, (c, nt) = self.e[i]
        n, d = self.e[nt][1]
        return tag, self.get_cls(c), self.get_utf8(n), self.get_utf8(d)

    def encode(self):
        out = bytearray(struct.pack(">H", len(self.e)))
        for ent in self.e[1:]:
            if ent is None:                     # second slot of a long/double
                continue
            tag, v = ent
            out.append(tag)
            if tag == 1:
                b = v.encode("utf-8", "surrogateescape")
                out += struct.pack(">H", len(b)) + b
            elif tag in (3, 4):
                out += struct.pack(">I", v)
            elif tag in (5, 6):
                out += struct.pack(">Q", v)
            elif tag in (7, 8, 16, 19, 20):
                out += struct.pack(">H", v)
            elif tag == 15:
                out += struct.pack(">BH", *v)
            else:                               # 9 10 11 12 17 18: two u2
                out += struct.pack(">HH", *v)
        return bytes(out)


def read_cp(d):
    n = struct.unpack_from(">H", d, 8)[0]
    e, p, i = [None], 10, 1
    while i < n:
        tag = d[p]
        if tag == 1:
            ln = struct.unpack_from(">H", d, p + 1)[0]
            # (surrogateescape: modified UTF-8 round-trips unchanged)
            e.append((1, d[p + 3:p + 3 + ln].decode("utf-8", "surrogateescape")))
            p += 3 + ln
        elif tag in (3, 4):
            e.append((tag, struct.unpack_from(">I", d, p + 1)[0]))
            p += 5
        elif tag in (5, 6):
            e += [(tag, struct.unpack_from(">Q", d, p + 1)[0]), None]
            p += 9
            i += 1
        elif tag in (7, 8, 16, 19, 20):
            e.append((tag, struct.unpack_from(">H", d, p + 1)[0]))
            p += 3
        elif tag == 15:
            e.append((tag, struct.unpack_from(">BH", d, p + 1)))
            p += 4
        else:
            e.append((tag, struct.unpack_from(">HH", d, p + 1)))
            p += 5
        i += 1
    return e, p


def read_attrs(d, p):
    n = struct.unpack_from(">H", d, p)[0]
    p += 2
    out = []
    for _ in range(n):
        ni, ln = struct.unpack_from(">HI", d, p)
        out.append([ni, bytearray(d[p + 6:p + 6 + ln])])
        p += 6 + ln
    return out, p


def write_attrs(attrs):
    out = bytearray(struct.pack(">H", len(attrs)))
    for ni, b in attrs:
        out += struct.pack(">HI", ni, len(b)) + b
    return out


class ClassFile:
    def __init__(self, d):
        self.minor, self.major = struct.unpack_from(">HH", d, 4)
        entries, p = read_cp(d)
        self.cp = ConstPool(entries)
        self.access, self.this, self.super, ni = struct.unpack_from(">HHHH", d, p)
        p += 8
        self.ifaces = list(struct.unpack_from(">%dH" % ni, d, p))
        p += 2 * ni
        self.fields, p = self._members(d, p)
        self.methods, p = self._members(d, p)
        self.attrs, p = read_attrs(d, p)

    @staticmethod
    def _members(d, p):
        n = struct.unpack_from(">H", d, p)[0]
        p += 2
        out = []
        for _ in range(n):
            acc, ni, di = struct.unpack_from(">HHH", d, p)
            attrs, p = read_attrs(d, p + 6)
            out.append([acc, ni, di, attrs])
        return out, p

    def name(self):
        return self.cp.get_cls(self.this)

    def attr(self, attrs, name):
        for a in attrs:
            if self.cp.get_utf8(a[0]) == name:
                return a
        return None

    def encode(self):
        out = bytearray(struct.pack(">IHH", 0xCAFEBABE, self.minor, self.major))
        out += self.cp.encode()
        out += struct.pack(">HHHH", self.access, self.this, self.super, len(self.ifaces))
        out += struct.pack(">%dH" % len(self.ifaces), *self.ifaces)
        for ms in (self.fields, self.methods):
            out += struct.pack(">H", len(ms))
            for acc, ni, di, attrs in ms:
                out += struct.pack(">HHH", acc, ni, di) + write_attrs(attrs)
        out += write_attrs(self.attrs)
        return bytes(out)


def op_len(code, pc):
    """Length of the instruction at pc."""
    op = code[pc]
    if op in (0xaa, 0xab):                       # tableswitch, lookupswitch
        p = (pc + 4) & ~3
        if op == 0xaa:
            lo, hi = struct.unpack_from(">ii", code, p + 4)
            return p + 12 + 4 * (hi - lo + 1) - pc
        n = struct.unpack_from(">i", code, p + 4)[0]
        return p + 8 + 8 * n - pc
    if op == 0xc4:                               # wide
        return 6 if code[pc + 1] == 0x84 else 4
    if op in (0x10, 0x12, 0x15, 0x16, 0x17, 0x18, 0x19, 0x36, 0x37, 0x38, 0x39, 0x3a,
              0xa9, 0xbc):
        return 2
    if op in (0x11, 0x13, 0x14, 0x84, 0xb2, 0xb3, 0xb4, 0xb5, 0xb6, 0xb7, 0xb8, 0xbb,
              0xbd, 0xc0, 0xc1, 0xa7, 0xa8, 0xc6, 0xc7) or 0x99 <= op <= 0xa6:
        return 3
    if op == 0xc5:
        return 4
    if op in (0xb9, 0xba, 0xc8, 0xc9):
        return 5
    return 1


class Code:
    """Bytecode assembler for straight-line code."""

    def __init__(self, cp):
        self.cp, self.b = cp, bytearray()

    def op(self, *bs):
        self.b += bytes(bs)

    def u2op(self, op, i):
        self.b += struct.pack(">BH", op, i)

    def load(self, t, slot):
        self.op({"I": 0x15, "J": 0x16, "F": 0x17, "D": 0x18, "L": 0x19}[stack_kind(t)], slot)

    def ret(self, t):
        self.op(0xb1 if t == "V" else
                {"I": 0xac, "J": 0xad, "F": 0xae, "D": 0xaf, "L": 0xb0}[stack_kind(t)])

    def checkcast(self, t):
        if t != "Ljava/lang/Object;":
            self.u2op(0xc0, self.cp.cls(class_of(t)))

    def box(self, p):
        w = WRAP[p]
        self.u2op(0xb8, self.cp.ref(10, w, "valueOf", "(%s)L%s;" % (p, w)))

    def unbox(self, p):
        w = WRAP[p]
        self.u2op(0xb6, self.cp.ref(10, w, PRIM_VALUE[p], "()" + p))

    def widen(self, s, d):
        s, d = stack_kind(s), stack_kind(d)
        if s != d:
            self.op(WIDEN[(s, d)])

    def adapt(self, s, d):
        """Converts the value of type s on the stack to type d."""
        if s == d or d == "V":
            return
        sref, dref = s[0] in "L[", d[0] in "L["
        if sref and dref:
            self.checkcast(d)
        elif sref:                               # unbox, maybe widen
            if s in UNWRAP:
                self.unbox(UNWRAP[s])
                self.widen(UNWRAP[s], d)
            else:
                self.checkcast("L" + WRAP[d] + ";")
                self.unbox(d)
        elif dref:                               # box
            self.box(s)
            if d not in ("Ljava/lang/Object;", "L" + WRAP[s] + ";",
                         "Ljava/lang/Number;", "Ljava/io/Serializable;",
                         "Ljava/lang/Comparable;"):
                self.checkcast(d)
        else:
            self.widen(s, d)


def code_attr(cp, code, max_stack, max_locals):
    return [cp.utf8("Code"),
            bytearray(struct.pack(">HHI", max_stack, max_locals, len(code.b)) + code.b +
                      struct.pack(">HH", 0, 0))]


def make_lambda(outer, lname, iface, captured, sam_name, sam_types, inst, impl):
    """Class file bytes of the lambda class lname.
    sam_types: erased descriptors of the interface method (first: primary)
    inst: instantiated descriptor; impl: (kind, tag, class, name, desc)"""
    cp = ConstPool()
    cf_this, cf_super = cp.cls(lname), cp.cls("java/lang/Object")
    kind, tag, icls, iname, idesc = impl
    fields, methods = [], []
    fnames = ["c%d" % i for i in range(len(captured))]
    for fn, t in zip(fnames, captured):
        fields.append([0x0012, cp.utf8(fn), cp.utf8(t), []])         # private final
    cwords = sum(words(t) for t in captured)

    # <init>(captured)V
    c = Code(cp)
    c.op(0x2a)
    c.u2op(0xb7, cp.ref(10, "java/lang/Object", "<init>", "()V"))
    slot = 1
    for fn, t in zip(fnames, captured):
        c.op(0x2a)
        c.load(t, slot)
        slot += words(t)
        c.u2op(0xb5, cp.ref(9, lname, fn, t))
    c.op(0xb1)
    init_desc = "(" + "".join(captured) + ")V"
    methods.append([0x0002, cp.utf8("<init>"), cp.utf8(init_desc),
                    [code_attr(cp, c, 1 + max(2, cwords), 1 + cwords)]])

    # static create(captured)Iface
    c = Code(cp)
    c.u2op(0xbb, cf_this)
    c.op(0x59)
    slot = 0
    for t in captured:
        c.load(t, slot)
        slot += words(t)
    c.u2op(0xb7, cp.ref(10, lname, "<init>", init_desc))
    c.op(0xb0)
    methods.append([0x0009, cp.utf8("create"),
                    cp.utf8("(" + "".join(captured) + ")L" + iface + ";"),
                    [code_attr(cp, c, 2 + cwords, cwords)]])

    # the interface method and its bridges
    iargs, iret = parse_desc(idesc)
    if kind in (5, 7, 9):                        # receiver first
        iargs = ["L" + icls + ";"] + iargs
    if kind == 8:
        iret = "L" + icls + ";"
    inst_args, inst_ret = parse_desc(inst)
    for sd in sam_types:
        sargs, sret = parse_desc(sd)
        c = Code(cp)
        if kind == 8:
            c.u2op(0xbb, cp.cls(icls))
            c.op(0x59)
        for fn, t, it in zip(fnames, captured, iargs):
            c.op(0x2a)
            c.u2op(0xb4, cp.ref(9, lname, fn, t))
            c.adapt(t, it)
        slot = 1
        for k, s in enumerate(sargs):
            c.load(s, slot)
            slot += words(s)
            t = inst_args[k] if k < len(inst_args) else s
            if s != t and s[0] in "L[" and t[0] in "L[":
                c.checkcast(t)
                s = t
            c.adapt(s, iargs[len(captured) + k])
        if kind == 6:
            c.u2op(0xb8, cp.ref(tag, icls, iname, idesc))
        elif kind in (5, 7):
            c.u2op(0xb6, cp.ref(tag, icls, iname, idesc))
        elif kind == 9:
            n = 1 + sum(words(t) for t in parse_desc(idesc)[0])
            c.u2op(0xb9, cp.ref(11, icls, iname, idesc))
            c.op(n, 0)
        elif kind == 8:
            c.u2op(0xb7, cp.ref(tag, icls, "<init>", idesc))
        else:
            raise ValueError("method handle kind %d" % kind)
        if sret == "V":
            if iret != "V":
                c.op(0x58 if words(iret) == 2 else 0x57)
        else:
            c.adapt(iret, sret)
        c.ret(sret)
        stack = 2 + sum(words(t) for t in iargs) + 2 + words(iret)
        methods.append([0x0001, cp.utf8(sam_name), cp.utf8(sd),
                        [code_attr(cp, c, stack, 1 + sum(words(s) for s in sargs))]])

    cf = ClassFile.__new__(ClassFile)
    cf.minor, cf.major = 0, 52
    cf.cp = cp
    cf.access, cf.this, cf.super = 0x1030, cf_this, cf_super       # final super synthetic
    cf.ifaces = [cp.cls(iface)] + [cp.cls(m) for m in impl_markers.pop(lname, [])]
    cf.fields, cf.methods, cf.attrs = fields, methods, []
    return cf.encode()


impl_markers = {}


def desugar(d, path_for):
    """(new bytes of class d or None if unchanged, {path: bytes} of new classes)
    path_for(name): file path of a class written next to it."""
    if d[:4] != b"\xca\xfe\xba\xbe" or b"LambdaMetafactory" not in d:
        return None, {}
    cf = ClassFile(d)
    cp = cf.cp
    outer = cf.name()
    bsa = cf.attr(cf.attrs, "BootstrapMethods")
    if bsa is None:
        return None, {}
    bsms, p = [], 2
    for _ in range(struct.unpack_from(">H", bsa[1], 0)[0]):
        mh, na = struct.unpack_from(">HH", bsa[1], p)
        bsms.append((mh, list(struct.unpack_from(">%dH" % na, bsa[1], p + 4))))
        p += 4 + 2 * na
    meth_by = {(cp.get_utf8(m[1]), cp.get_utf8(m[2])): m for m in cf.methods}
    new, count, bridges = {}, [0], {}
    added = []                                   # bridge methods for Outer

    def private_target(kind, tag, icls, iname, idesc):
        """impl tuple after handling private methods of Outer"""
        m = meth_by.get((iname, idesc)) if icls == outer else None
        if m is None or not m[0] & 0x0002:
            return kind, tag, icls, iname, idesc
        if kind in (6, 8):                       # static or constructor: package access
            m[0] &= ~0x0002
            return kind, tag, icls, iname, idesc
        key = (iname, idesc)
        if key not in bridges:                   # static bridge with invokespecial
            args, ret = parse_desc(idesc)
            bdesc = "(L" + outer + ";" + "".join(args) + ")" + ret
            bname = "lambda$bridge$%d" % len(bridges)
            c = Code(cp)
            c.op(0x2a)
            slot = 1
            for t in args:
                c.load(t, slot)
                slot += words(t)
            c.u2op(0xb7, cp.ref(tag, outer, iname, idesc))
            c.ret(ret)
            added.append([0x1008, cp.utf8(bname), cp.utf8(bdesc),
                          [code_attr(cp, c, max(1, slot + 1), slot)]])
            bridges[key] = (bname, bdesc)
        bname, bdesc = bridges[key]
        return 6, 10, outer, bname, bdesc

    for m in cf.methods:
        ca = cf.attr(m[3], "Code")
        if ca is None:
            continue
        b = ca[1]
        clen = struct.unpack_from(">I", b, 4)[0]
        code = memoryview(b)[8:8 + clen]
        pc = 0
        while pc < clen:
            if code[pc] == 0xba:
                k = struct.unpack_from(">H", code, pc + 1)[0]
                bi, nt = cp.e[k][1]
                sam_name, idy = (cp.get_utf8(x) for x in cp.e[nt][1])
                mh, args = bsms[bi]
                _, bcls, bname, _ = cp.get_ref(cp.e[mh][1][1])
                if bcls != LMF:
                    raise ValueError("%s: invokedynamic %s.%s is not supported"
                                     % (outer, bcls, bname))
                sam = cp.get_utf8(cp.e[args[0]][1])
                ikind, iref = cp.e[args[1]][1]
                itag, icls, iname, idesc = cp.get_ref(iref)
                inst = cp.get_utf8(cp.e[args[2]][1])
                sams, markers = [sam], []
                if bname == "altMetafactory":
                    flags = cp.e[args[3]][1]
                    j = 4
                    if flags & 2:                # FLAG_MARKERS
                        n = cp.e[args[j]][1]
                        markers = [cp.get_cls(x) for x in args[j + 1:j + 1 + n]]
                        j += 1 + n
                    if flags & 4:                # FLAG_BRIDGES
                        n = cp.e[args[j]][1]
                        sams += [cp.get_utf8(cp.e[x][1]) for x in args[j + 1:j + 1 + n]]
                captured, iface = parse_desc(idy)
                iface = class_of(iface)
                impl = private_target(ikind, itag, icls, iname, idesc)
                lname = "%s$$Lambda$%d" % (outer, count[0])
                count[0] += 1
                impl_markers[lname] = markers
                new[path_for(lname)] = make_lambda(outer, lname, iface, captured, sam_name,
                                                   list(dict.fromkeys(sams)), inst, impl)
                ref = cp.ref(10, lname, "create", idy)
                code[pc:pc + 5] = struct.pack(">BHBB", 0xb8, ref, 0, 0)
            pc += op_len(code, pc)
    if not new:
        return None, {}
    cf.methods += added
    return cf.encode(), new


def desugar_dir(top):
    n = 0
    for f in sorted(glob.glob(os.path.join(top, "**", "*.class"), recursive=True)):
        d = open(f, "rb").read()
        here = os.path.dirname(f)
        out, new = desugar(d, lambda nm: os.path.join(here, nm.rsplit("/", 1)[-1] + ".class"))
        if out is None:
            continue
        open(f, "wb").write(out)
        for p, b in new.items():
            open(p, "wb").write(b)
        n += len(new)
    return n


if __name__ == "__main__":
    for t in sys.argv[1:]:
        desugar_dir(t)
