#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Phil Schatzmann
"""Generate the hardware / runtime interface tables.

1. The native table goes into tinyjvm.Rt.resolve and Rt.dispatch
   (java/lib/tinyjvm/Rt.java, between each pair of BEGIN/END NATIVES markers): natives are recognised there by
   (class name hash, member hash), with the loader's hashes (djb2a over the
   modified UTF-8 bytes, member hash = hash(name) ^ rotl16(hash(descriptor))),
   and the id (1..511) goes into the Methodref cache.
2. rtl/natives.vh gets the native ids (jvm_core dispatches on them) and the
   method-table index of every Rt method the core calls (boot, resolve, and
   the trap method of each opcode it does not implement). The indices come
   from the compiled Rt.class, so Rt.java is compiled here.

    python3 tools/natives.py rtl/natives.vh
"""
import os
import re
import subprocess
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from loader_ref import ClassFile  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RT_JAVA = os.path.join(ROOT, "java/lib/tinyjvm/Rt.java")

# id, class, name, descriptor (several entries may share an id)
NATIVES = [
    (1, "tinyjvm/Uart", "write", "(I)V"),
    # no-op (pops the receiver): constructors work without an Object class
    (2, "java/lang/Object", "<init>", "()V"),
    (3, "tinyjvm/Rt", "pack", "(II)J"),          # no-op: two ints become a long
    (4, "tinyjvm/Rt", "panic", "(I)V"),
    (5, "tinyjvm/Rt", "invoke", "(II)V"),        # call method entry (m2, m3)
    (5, "tinyjvm/Rt", "invoke1", "(Ljava/lang/Object;II)V"),
    (6, "tinyjvm/Rt", "mem", "()[I"),            # the int[] memory view
    (7, "tinyjvm/Rt", "frame", "()I"),           # fr of the calling method
    (8, "tinyjvm/Rt", "stk", "(I)I"),            # read a stack slot
    (9, "tinyjvm/Rt", "stkw", "(II)V"),          # write a stack slot
    (10, "tinyjvm/Rt", "resume", "(IIII)V"),     # continue in frame (cls|pc, lb|fr, meth, cp)
    (3, "tinyjvm/Rt", "addr", "(Ljava/lang/Object;)I"),  # no-op: a reference as int
    (1, "tinyjvm/Rt", "putc", "(I)V"),           # = Uart.write, for Rt itself
    (11, "tinyjvm/Io", "io", "(II)I"),           # I/O bus transaction (jvm_system decodes addr)
    (11, "tinyjvm/Rt", "io", "(II)I"),           # = Io.io, for Rt itself
    (12, "tinyjvm/Rt", "heap", "(II)I"),         # op bit 0: limit (else pointer), bit 1: write, bit 2: stack limit
    (3, "java/lang/Float", "floatToRawIntBits", "(F)I"),   # no-op: a float is its bits
    (3, "java/lang/Float", "intBitsToFloat", "(I)F"),
    (3, "java/lang/Double", "raw", "(D)J"),               # no-op: {float bits, 0}
    (3, "java/lang/Double", "fromRaw", "(J)D"),
]

# Rt methods the core calls directly: symbol -> method name
CALLS = {"T_START": "start", "T_RESOLVE": "resolve", "T_DISPATCH": "dispatch",
         "T_HWTHROW": "hwthrow", "T_ALLOC": "allocFail",
         "T_TICK": "tick", "T_LDCCLASS": "ldcClass"}

# opcodes the core hands to an Rt method (operands as arguments)
TRAPS = {
    0x61: "ladd", 0x65: "lsub", 0x69: "lmul", 0x6d: "ldiv", 0x71: "lrem", 0x75: "lneg",
    0x79: "lshl", 0x7b: "lshr", 0x7d: "lushr", 0x7f: "land", 0x81: "lor", 0x83: "lxor",
    0x94: "lcmp", 0xc0: "checkcast", 0xc1: "instanceOf", 0xbf: "athrow",
    0xaa: "tableswitch", 0xab: "lookupswitch", 0xc2: "monitorEnter", 0xc3: "monitorExit",
    # float (soft float in Rt) and double (held as float)
    0x62: "fadd", 0x66: "fsub", 0x6a: "fmul", 0x6e: "fdiv", 0x72: "frem", 0x76: "fneg",
    0x63: "dadd", 0x67: "dsub", 0x6b: "dmul", 0x6f: "ddiv", 0x73: "drem", 0x77: "dneg",
    0x86: "i2f", 0x87: "i2d", 0x89: "l2f", 0x8a: "l2d", 0x8b: "f2i", 0x8c: "f2l", 0x8d: "f2d",
    0x8e: "d2i", 0x8f: "d2l", 0x90: "d2f",
    0x95: "fcmpl", 0x96: "fcmpg", 0x97: "dcmpl", 0x98: "dcmpg",
    0xc5: "multianewarray2",   # + dims - 2: multianewarray3, multianewarray4 follow
}


def djb2a(data):
    h = 5381
    for b in data:
        h = ((h * 33) ^ b) & 0xFFFFFFFF
    return h


def rotl16(x):
    return ((x << 16) | (x >> 16)) & 0xFFFFFFFF


def member(name, desc):
    return djb2a(name.encode()) ^ rotl16(djb2a(desc.encode()))


def update_rt():
    """Write the native table into Rt.java (only if it changed)."""
    seen = set()
    rows = []
    for nid, cls, name, desc in NATIVES:
        key = (djb2a(cls.encode()), member(name, desc))
        assert key not in seen and 0 < nid < 512
        seen.add(key)
        rows.append(f"if (ch == 0x{key[0]:08x} && mh == 0x{key[1]:08x}) nid = {nid};"
                    f"  // {cls}.{name}{desc}\n")
    src = open(RT_JAVA).read()

    def fill(m):    # rows indented like the BEGIN marker
        ind = m.group(1)
        return m.group(1) + m.group(2) + "".join(ind + r for r in rows) + ind + m.group(4)

    new, n = re.subn(r"([ \t]*)(// BEGIN NATIVES[^\n]*\n)(.*?)[ \t]*(// END NATIVES)", fill, src,
                     flags=re.S)
    assert n >= 1, "NATIVES markers missing in Rt.java"
    if new != src:
        open(RT_JAVA, "w").write(new)


def rt_methods():
    with tempfile.TemporaryDirectory() as d:
        subprocess.run(["javac", "--release", "8", "-nowarn", "-Xlint:-options", "-d", d, RT_JAVA],
                       check=True)
        cf = ClassFile(os.path.join(d, "tinyjvm", "Rt.class"))
        return [cf.utf8(m["name"]).decode() for m in cf.methods]


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "rtl/natives.vh"
    update_rt()
    methods = rt_methods()

    def index(name):
        assert methods.count(name) == 1, f"Rt.{name}: not found or overloaded"
        return methods.index(name)

    lines = ["// Generated by tools/natives.py - do not edit.", "",
             "// native ids (Methodref cache w3[31:23])"]
    done = set()
    for nid, cls, name, desc in NATIVES:
        base = re.sub(r"\W", "", name).upper()
        sym = f"N_{cls.split('/')[-1].upper()}_{base}"
        if nid not in done:
            lines.append(f"localparam [8:0] {sym} = 9'd{nid};  // {cls}.{name}{desc}")
            done.add(nid)
    lines += ["", "// tinyjvm/Rt method-table indices (Rt is class 0)"]
    for sym, name in CALLS.items():
        lines.append(f"localparam [8:0] {sym} = 9'd{index(name)};  // Rt.{name}")
    for k in (3, 4):                # the core adds dims - 2 to the index
        assert index(f"multianewarray{k}") == index("multianewarray2") + k - 2, \
            "Rt.multianewarray2..4 must be declared in this order"
    lines += ["", "// opcode -> Rt trap method index; 0 = unsupported opcode",
              "function [8:0] trap_idx(input [7:0] op);",
              "    case (op)"]
    for op, name in sorted(TRAPS.items()):
        lines.append(f"    8'h{op:02x}: trap_idx = 9'd{index(name)};  // {name}")
    lines += ["    default: trap_idx = 9'd0;", "    endcase", "endfunction", ""]
    text = "\n".join(lines)
    if not os.path.exists(out) or open(out).read() != text:
        open(out, "w").write(text)


if __name__ == "__main__":
    main()
