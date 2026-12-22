// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm;

/**
 * The runtime: the parts of the JVM that run as Java code on the core
 * instead of as logic (docs/SPEC.md, "Hardware / Java split").
 *
 * <p>Rt is always class 0 of the boot ROM. The core calls its methods by
 * their index in the method table (tools/natives.py generates the indices
 * into rtl/natives.vh, so the order of the methods here is free):
 * <ul>
 * <li>{@link #start} at boot (the bottom frame; when it returns the core halts),
 * <li>{@link #resolve} when an instruction finds its cp cache unresolved,
 *     {@link #dispatch} on an inline-cache miss of a virtual or interface
 *     call (the instruction is executed again afterwards),
 * <li>a trap method for each opcode the hardware does not implement (long
 *     arithmetic, checkcast, instanceof, athrow, switches, monitors): the stack operands become the
 *     arguments, followed by (mem, operand bytes, cp table) for opcodes
 *     with operand bytes; the result is pushed.
 * </ul>
 *
 * <p>{@code m} is an int[] view of the whole memory: the core passes a fake
 * array whose elements start at address 0, so {@code m[a >>> 2]} is the word
 * at byte address a. Its header word holds the loader results
 * ({@code {static slots, class count}}).
 *
 * <p>Restrictions: {@link #resolve} runs while a cp entry is unresolved, so
 * the path that resolves a Methodref to a native or to a static method of
 * Rt itself must not use anything that needs resolution (no field access,
 * no new, no calls except to natives); other paths may call Rt helpers.
 * The long traps must not use long arithmetic. Rt must compile against
 * the JDK alone (tools/natives.py compiles it by itself), so it uses only
 * JDK API and its own natives.
 */
public final class Rt {
    private Rt() {}

    // memory map (docs/MEMORY_MAP.md), as word indices
    private static final int CLASS_TAB = 0x1000 >>> 2;
    private static final int STATICS = 0x300000 >>> 2;
    private static final int INFO = 0x7FFFF8 >>> 2;     // {static slots, class count}
    private static final int H_MAIN = 0xd5bcec3b;      // main([Ljava/lang/String;)V
    private static final int H_OBJECT = 0x67ceb7c8;    // java/lang/Object
    private static final int H_CLASS = 0x5189f873;     // java/lang/Class
    private static final int MIN = 0x80000000;
    private static final int PC = 0x7FFFFF;            // pc bits of a frame record word

    // ---------------------------------------------------------------- natives

    /** Leaves its two int arguments on the stack as a long (lo, hi). */
    static native long pack(int lo, int hi);

    /** Halts the core with a panic code. */
    static native void panic(int code);

    /** Calls method entry {@code m2 = {class id, entry address}} with cp table m3. */
    static native void invoke(int m2, int m3);

    /** Same as {@link #invoke}, with one argument for the callee. */
    static native void invoke1(Object arg, int m2, int m3);

    /** The int[] view of the memory. */
    public static native int[] mem();

    /** Frame pointer (stack slot of the frame record) of the calling method. */
    static native int frame();

    /** Reads stack slot s. */
    static native int stk(int s);

    /** Writes stack slot s. */
    static native void stkw(int s, int v);

    /**
     * Continues execution in another frame: pc and class {cls, pc}, frame
     * {lb, fr}, method entry, cp table, with an operand stack of one slot (fr+4).
     */
    static native void resume(int clsPc, int lbFr, int meth, int cpb);

    /** The address of an object (a no-op on the core). */
    public static native int addr(Object o);

    /** One byte to the console (same native as Uart.write). */
    static native void putc(int b);

    /** I/O bus transaction (same native as Io.io; addresses in tinyjvm.Io). */
    static native int io(int addr, int value);

    /**
     * Allocation pointer and limit of the core: op 0 reads the pointer, 1
     * the limit, 2 and 3 set them to value; returns the old value.
     */
    static native int heap(int op, int value);

    // ---------------------------------------------------------------- boot

    /** Clears the statics, runs the static initialisers and calls main. */
    static void start(int[] m) {
        int ncls = m[INFO] & 0xFFFF;
        for (int i = m[INFO] >>> 16; --i >= 0; ) m[STATICS + i] = 0;
        // static initialisers, eagerly: Rt's own first (monitor tables),
        // then in reverse load order (library first, main class last),
        // instead of on first use
        for (int k = 0; k < ncls; k++) {
            int c = k == 0 ? 0 : ncls - k;             // 0, then ncls-1 .. 1
            int rec = m[CLASS_TAB + 2 * c] >>> 2;
            int ci = m[rec + 10] & 0xFFFF;
            if (ci != 0) invoke((c << 23) | (m[rec + 9] + 32 * (ci - 1)), m[rec + 2]);
        }
        // main of the first class that has one
        for (int c = 1; c < ncls; c++) {
            int rec = m[CLASS_TAB + 2 * c] >>> 2;
            int mt = m[rec + 9] >>> 2;
            for (int n = m[rec + 10] >>> 16; --n >= 0; mt += 8) {
                if (m[mt + 7] == H_MAIN) {
                    invoke1(new Object[0], (c << 23) | (mt << 2), m[rec + 2]);   // args: empty
                    mainEnd();                        // the other threads end first
                    return;
                }
            }
        }
        panic(4);
    }

    // ---------------------------------------------------------------- class loading

    /**
     * Supplies class files that are not in the boot ROM (tinyjvm.sd.Boot reads
     * them from the SD card). find returns the class file as {length in
     * bytes, then the bytes packed little-endian, 4 per int}, or null.
     */
    public interface ClassSource {
        int[] find(String name);
    }

    private static ClassSource source;

    /** Sets the source for classes that resolution does not find loaded. */
    public static void setSource(ClassSource s) {
        source = s;
    }

    /**
     * The id of class name ("java/util/ArrayList"), loading it (and its
     * supertypes) from the class source if needed; -1 if there is none.
     */
    public static int loadClass(String name) {
        int[] m = mem();
        int id = findClass(m, hash(name));
        if (id >= 0 || source == null) return id;
        lock++;                                       // one SD transfer at a time
        int[] data = source.find(name);
        id = data == null ? -1 : define(data);
        lock--;
        return id;
    }

    /**
     * Loads a class file ({length, bytes...} as for ClassSource) with the
     * hardware loader, clears its statics, loads its superclass and
     * interfaces and runs its static initialiser. Returns the class id.
     * A loader error halts with panic 7.
     */
    public static int define(int[] data) {
        int[] m = mem();
        io(5, addr(data) + 12);                       // the bytes after data[0]
        int r = io(6, data[0]);
        if ((r >>> 16) != 0) panic(7);
        int id = r & 0xFFFF;
        m[INFO] = (m[INFO] & 0xFFFF0000) | (id + 1);
        int rec = classRec(m, id);
        int st = m[rec + 11];                         // {static slots, first slot}
        for (int i = st >>> 16; --i >= 0; ) m[STATICS + (st & 0xFFFF) + i] = 0;
        int cp = m[rec + 2] >>> 2;
        int sidx = m[rec + 4] & 0xFFFF;
        if (sidx != 0) loadClass(className(m, cp, sidx));
        int t = m[rec + 6] >>> 2;
        for (int n = m[rec + 5] >>> 16; --n >= 0; t++) loadClass(className(m, cp, m[t]));
        int ci = m[rec + 10] & 0xFFFF;
        if (ci != 0) invoke((id << 23) | (m[rec + 9] + 32 * (ci - 1)), m[rec + 2]);
        return id;
    }

    // name of Class cp entry idx of the cp table at word index cp
    private static String className(int[] m, int cp, int idx) {
        int u = cp + ((m[cp + (idx << 2) + 1] & 0xFFFF) << 2);
        return utf8(m, (m[u] & 0x7FFFFF) + 2, m[u + 1] & 0xFFFF, false);
    }

    /** djb2a hash of the modified UTF-8 bytes of s (class and member names). */
    public static int hash(String s) {
        int h = 5381;
        for (int i = 0; i < s.length(); i++) {
            int c = s.charAt(i);
            if (c != 0 && c < 0x80) {
                h = (h * 33) ^ c;
            } else if (c < 0x800) {
                h = (h * 33) ^ (0xC0 | (c >>> 6));
                h = (h * 33) ^ (0x80 | (c & 0x3F));
            } else {
                h = (h * 33) ^ (0xE0 | (c >>> 12));
                h = (h * 33) ^ (0x80 | ((c >>> 6) & 0x3F));
                h = (h * 33) ^ (0x80 | (c & 0x3F));
            }
        }
        return h;
    }

    // reports what resolution or dispatch did not find (Utf8 cp entries at
    // word indices: class name, then member name and descriptor or 0), panic 4
    private static void notFound(int[] m, int cls, int name, int desc) {
        print("\n!NOT FOUND ");
        print(utf8(m, (m[cls] & 0x7FFFFF) + 2, m[cls + 1] & 0xFFFF, true));
        if (name != 0) {
            putc('.');
            print(utf8(m, (m[name] & 0x7FFFFF) + 2, m[name + 1] & 0xFFFF, false));
            print(utf8(m, (m[desc] & 0x7FFFFF) + 2, m[desc + 1] & 0xFFFF, false));
        }
        putc('\n');
        panic(4);
    }

    /** Loads class name ("com.example.Hello" or with '/') and calls its main(String[]). */
    public static void runMain(String name) {
        int[] m = mem();
        int id = loadClass(name.replace('.', '/'));
        if (id < 0) panic(4);
        int rec = classRec(m, id);
        int mt = m[rec + 9] >>> 2;
        for (int n = m[rec + 10] >>> 16; --n >= 0; mt += 8) {
            if (m[mt + 7] == H_MAIN) {
                invoke1(new Object[0], (id << 23) | (mt << 2), m[rec + 2]);
                mainEnd();
                return;
            }
        }
        panic(4);
    }

    // ---------------------------------------------------------------- linking

    /**
     * Resolves the cp entry at byte address ent of the cp table at cpb and
     * writes the cache words w2, w3 (docs/MEMORY_MAP.md, "Resolved cache").
     * Classes and members are matched by hash. Fields and methods are
     * searched up the superclass chain; a superclass that is not loaded
     * (java/lang/Object) ends it.
     */
    static void resolve(int[] m, int ent, int cpb) {
        int e = ent >>> 2;
        int cp = cpb >>> 2;
        int tag = m[e] >>> 24;
        int w1 = m[e + 1];
        int ncls = m[INFO] & 0xFFFF;
        int ch;
        int un;                                    // Utf8 entry of the class name
        int mh = 0;
        if (tag == 11) tag = 10;                   // InterfaceMethodref: a method
        if (tag == 7) {
            un = cp + ((w1 & 0xFFFF) << 2);
            ch = m[un + 3];
        } else if (tag == 9 || tag == 10) {
            un = cp + ((m[cp + ((w1 >>> 16) << 2) + 1] & 0xFFFF) << 2);
            // a method of an array class ("[I".clone()): java/lang/Object
            ch = (m[un + 2] >>> 24) == '[' ? H_OBJECT : m[un + 3];
            int nat = m[cp + ((w1 & 0xFFFF) << 2) + 1];
            int dh = m[cp + ((nat & 0xFFFF) << 2) + 3];
            mh = m[cp + ((nat >>> 16) << 2) + 3] ^ ((dh << 16) | (dh >>> 16));
            if (tag == 10) {
                int nid = 0;
                // BEGIN NATIVES (generated by tools/natives.py)
                if (ch == 0x21f1bc63 && mh == 0xc66dd4c8) nid = 1;  // tinyjvm/Uart.write(I)V
                if (ch == 0x67ceb7c8 && mh == 0xaaa7a75b) nid = 2;  // java/lang/Object.<init>()V
                if (ch == 0xda2f00d7 && mh == 0x89dbd7d5) nid = 3;  // tinyjvm/Rt.pack(II)J
                if (ch == 0xda2f00d7 && mh == 0xc60b6080) nid = 4;  // tinyjvm/Rt.panic(I)V
                if (ch == 0xda2f00d7 && mh == 0xaa051d3c) nid = 5;  // tinyjvm/Rt.invoke(II)V
                if (ch == 0xda2f00d7 && mh == 0xbcf2ae7b) nid = 5;  // tinyjvm/Rt.invoke1(Ljava/lang/Object;II)V
                if (ch == 0xda2f00d7 && mh == 0x4871386f) nid = 6;  // tinyjvm/Rt.mem()[I
                if (ch == 0xda2f00d7 && mh == 0x4df881fe) nid = 7;  // tinyjvm/Rt.frame()I
                if (ch == 0xda2f00d7 && mh == 0xc6a3f119) nid = 8;  // tinyjvm/Rt.stk(I)I
                if (ch == 0xda2f00d7 && mh == 0x89cb3077) nid = 9;  // tinyjvm/Rt.stkw(II)V
                if (ch == 0xda2f00d7 && mh == 0xf504f1d7) nid = 10;  // tinyjvm/Rt.resume(IIII)V
                if (ch == 0xda2f00d7 && mh == 0x62fac7f1) nid = 3;  // tinyjvm/Rt.addr(Ljava/lang/Object;)I
                if (ch == 0xda2f00d7 && mh == 0xb14e02c7) nid = 1;  // tinyjvm/Rt.putc(I)V
                if (ch == 0xda2f0337 && mh == 0xf5f4694a) nid = 11;  // tinyjvm/Io.io(II)I
                if (ch == 0xda2f00d7 && mh == 0xf5f4694a) nid = 11;  // tinyjvm/Rt.io(II)I
                if (ch == 0xda2f00d7 && mh == 0x89dc5b90) nid = 12;  // tinyjvm/Rt.heap(II)I
                if (ch == 0x513514ed && mh == 0x3fedfd85) nid = 3;  // java/lang/Float.floatToRawIntBits(F)I
                if (ch == 0x513514ed && mh == 0xb822b6c1) nid = 3;  // java/lang/Float.intBitsToFloat(I)F
                if (ch == 0x7ca7d0a8 && mh == 0xe36df7b1) nid = 3;  // java/lang/Double.raw(D)J
                if (ch == 0x7ca7d0a8 && mh == 0x8c014627) nid = 3;  // java/lang/Double.fromRaw(J)D
                // END NATIVES
                if (nid != 0) {
                    m[e + 3] = nid << 23;
                    m[e + 2] = -1;
                    return;
                }
            }
        } else if (tag == 8) {
            // String constant: w2 = the String object (created once per cp entry)
            int u = cp + ((w1 & 0xFFFF) << 2);
            m[e + 2] = addr(utf8(m, (m[u] & 0x7FFFFF) + 2, m[u + 1] & 0xFFFF, false));
            return;
        } else {
            panic(5);
            return;
        }

        // the class
        int id = -1;
        for (int i = 0; i < ncls; i++) {
            if (m[CLASS_TAB + 2 * i + 1] == ch) {
                id = i;
                break;
            }
        }
        if (id < 0 && source != null) {
            // not loaded: ask the class source (SD card), loading its supertypes too
            id = loadClass(utf8(m, (m[un] & 0x7FFFFF) + 2, m[un + 1] & 0xFFFF, false));
            ncls = m[INFO] & 0xFFFF;
        }
        if (id < 0) notFound(m, un, 0, 0);
        int rec = m[CLASS_TAB + 2 * id] >>> 2;
        int id0 = id;

        // the member: field table (4 words, hash in w3) or method table
        // (8 words, hash in w7), this class first, then the superclasses
        int me = 0;
        while (tag != 7) {
            int stride = tag == 10 ? 8 : 4;
            int p = m[rec + (tag == 10 ? 9 : 7)] >>> 2;
            for (int n = m[rec + (tag == 10 ? 10 : 8)] >>> 16; --n >= 0; p += stride) {
                if (m[p + stride - 1] == mh) {
                    me = p;
                    break;
                }
            }
            if (me != 0) break;
            // superclass: {this idx, super idx} -> Class -> name hash
            int sidx = m[rec + 4] & 0xFFFF;
            int scp = m[rec + 2] >>> 2;
            int sh = sidx == 0 ? 0 : m[scp + ((m[scp + (sidx << 2) + 1] & 0xFFFF) << 2) + 3];
            id = -1;
            for (int i = 0; sidx != 0 && i < ncls; i++) {
                if (m[CLASS_TAB + 2 * i + 1] == sh) {
                    id = i;
                    break;
                }
            }
            if (id < 0) {
                // a method not in the class chain: the superinterfaces (JVMS
                // 5.4.3.3). Calling helpers is fine here: resolving a call to
                // one of them never gets to this point.
                for (int c = id0; tag == 10 && me == 0 && c >= 0; c = superId(m, c)) {
                    me = findInIfaces(m, classRec(m, c), mh, true);
                }
                if (me == 0) {
                    int nat = m[cp + ((w1 & 0xFFFF) << 2) + 1];
                    notFound(m, un, cp + ((nat >>> 16) << 2), cp + ((nat & 0xFFFF) << 2));
                }
                id = (me >>> 23) & 0x1FF;
                me &= 0x7FFFFF;
                rec = m[CLASS_TAB + 2 * id] >>> 2;
                break;
            }
            rec = m[CLASS_TAB + 2 * id] >>> 2;
        }

        int w2;
        int w3;
        int slot = 0;
        if (tag == 10) {
            if ((m[me] & 0x01000000) != 0) panic(6);   // ACC_NATIVE, not in the table
            w2 = (id << 23) | (me << 2);
            w3 = m[rec + 2];
        } else {
            w3 = id;
            if (tag == 9) {
                int t = m[me + 2];
                slot = t & 0xFFFF;
                w2 = (t >>> 24) == 'J' || (t >>> 24) == 'D' ? 0x40000000 : 0;
                if ((m[me] & 0x00080000) != 0) {      // ACC_STATIC
                    m[e + 3] = w3;
                    m[e + 2] = w2 | MIN | ((STATICS << 2) + 4 * slot);
                    return;
                }
            } else {
                w2 = MIN | (id << 16);
                w3 = rec << 2;
                slot = m[rec + 8] & 0xFFFF;
            }
            // instance slot base: link the class (sum of the superclass slots,
            // cached in r15, r14 bit 31 = linked)
            int base = 0;
            if (m[rec + 14] < 0) {
                base = m[rec + 15];
            } else {
                int s = rec;
                while (true) {
                    int sidx = m[s + 4] & 0xFFFF;
                    if (sidx == 0) break;
                    int scp = m[s + 2] >>> 2;
                    int sh = m[scp + ((m[scp + (sidx << 2) + 1] & 0xFFFF) << 2) + 3];
                    int sid = -1;
                    for (int i = 0; i < ncls; i++) {
                        if (m[CLASS_TAB + 2 * i + 1] == sh) {
                            sid = i;
                            break;
                        }
                    }
                    if (sid < 0) break;                   // not loaded: java/lang/Object
                    s = m[CLASS_TAB + 2 * sid] >>> 2;
                    base += m[s + 8] & 0xFFFF;
                    if (m[s + 14] < 0) {
                        base += m[s + 15];
                        break;
                    }
                }
                m[rec + 15] = base;
                m[rec + 14] = MIN;
            }
            w2 |= tag == 9 ? 8 + 4 * (base + slot) : base + slot;
        }
        m[e + 3] = w3;
        m[e + 2] = w2;
    }

    // ---------------------------------------------------------------- virtual calls

    /**
     * Inline-cache miss of invokevirtual / invokeinterface: finds the method
     * for the class of the receiver recv (member hash taken from the method
     * cached in w2) and caches it for that class: w2 = {class id, entry},
     * w3 = {receiver class id, cp table}. The core then executes the call
     * again. Searches the class chain, then default methods of the interfaces.
     * A native target is cached for any receiver (w2 = all ones).
     */
    static void dispatch(int[] m, int ent, int cpb, int recv) {
        int e = ent >>> 2;
        int h0 = m[recv >>> 2];
        int mh = m[((m[e + 2] & 0x7FFFFF) >>> 2) + 7];
        boolean array = (h0 & 0x40000000) != 0;
        int id = array ? findClass(m, H_OBJECT) : (h0 >>> 18) & 0x1FF;
        int cid = id;
        int me = 0;
        while (cid >= 0) {
            me = findMethod(m, cid, mh);
            if (me != 0) break;
            cid = superId(m, cid);
        }
        for (int c = id; me == 0 && c >= 0; c = superId(m, c)) {
            me = findInIfaces(m, classRec(m, c), mh, false);
            cid = (me >>> 23) & 0x1FF;
            me &= 0x7FFFFF;
        }
        if (me == 0) {
            int cp = cpb >>> 2;
            int nat = m[cp + ((m[e + 1] & 0xFFFF) << 2) + 1];
            int rc = classRec(m, id);
            int rcp = m[rc + 2] >>> 2;
            notFound(m, rcp + ((m[rcp + ((m[rc + 4] >>> 16) << 2) + 1] & 0xFFFF) << 2),
                     cp + ((nat >>> 16) << 2), cp + ((nat & 0xFFFF) << 2));
        }
        if ((m[me] & 0x01000000) != 0) {              // ACC_NATIVE
            int ch = m[classRec(m, cid) + 13];
            int nid = 0;
            // BEGIN NATIVES (generated by tools/natives.py)
            if (ch == 0x21f1bc63 && mh == 0xc66dd4c8) nid = 1;  // tinyjvm/Uart.write(I)V
            if (ch == 0x67ceb7c8 && mh == 0xaaa7a75b) nid = 2;  // java/lang/Object.<init>()V
            if (ch == 0xda2f00d7 && mh == 0x89dbd7d5) nid = 3;  // tinyjvm/Rt.pack(II)J
            if (ch == 0xda2f00d7 && mh == 0xc60b6080) nid = 4;  // tinyjvm/Rt.panic(I)V
            if (ch == 0xda2f00d7 && mh == 0xaa051d3c) nid = 5;  // tinyjvm/Rt.invoke(II)V
            if (ch == 0xda2f00d7 && mh == 0xbcf2ae7b) nid = 5;  // tinyjvm/Rt.invoke1(Ljava/lang/Object;II)V
            if (ch == 0xda2f00d7 && mh == 0x4871386f) nid = 6;  // tinyjvm/Rt.mem()[I
            if (ch == 0xda2f00d7 && mh == 0x4df881fe) nid = 7;  // tinyjvm/Rt.frame()I
            if (ch == 0xda2f00d7 && mh == 0xc6a3f119) nid = 8;  // tinyjvm/Rt.stk(I)I
            if (ch == 0xda2f00d7 && mh == 0x89cb3077) nid = 9;  // tinyjvm/Rt.stkw(II)V
            if (ch == 0xda2f00d7 && mh == 0xf504f1d7) nid = 10;  // tinyjvm/Rt.resume(IIII)V
            if (ch == 0xda2f00d7 && mh == 0x62fac7f1) nid = 3;  // tinyjvm/Rt.addr(Ljava/lang/Object;)I
            if (ch == 0xda2f00d7 && mh == 0xb14e02c7) nid = 1;  // tinyjvm/Rt.putc(I)V
            if (ch == 0xda2f0337 && mh == 0xf5f4694a) nid = 11;  // tinyjvm/Io.io(II)I
            if (ch == 0xda2f00d7 && mh == 0xf5f4694a) nid = 11;  // tinyjvm/Rt.io(II)I
            if (ch == 0xda2f00d7 && mh == 0x89dc5b90) nid = 12;  // tinyjvm/Rt.heap(II)I
            if (ch == 0x513514ed && mh == 0x3fedfd85) nid = 3;  // java/lang/Float.floatToRawIntBits(F)I
            if (ch == 0x513514ed && mh == 0xb822b6c1) nid = 3;  // java/lang/Float.intBitsToFloat(I)F
            if (ch == 0x7ca7d0a8 && mh == 0xe36df7b1) nid = 3;  // java/lang/Double.raw(D)J
            if (ch == 0x7ca7d0a8 && mh == 0x8c014627) nid = 3;  // java/lang/Double.fromRaw(J)D
            // END NATIVES
            if (nid == 0) panic(6);
            m[e + 3] = nid << 23;
            m[e + 2] = -1;
            return;
        }
        if (m[me + 2] == 0) {                         // abstract: no implementation
            int cp = cpb >>> 2;
            int nat = m[cp + ((m[e + 1] & 0xFFFF) << 2) + 1];
            int rc = classRec(m, id);
            int rcp = m[rc + 2] >>> 2;
            notFound(m, rcp + ((m[rcp + ((m[rc + 4] >>> 16) << 2) + 1] & 0xFFFF) << 2),
                     cp + ((nat >>> 16) << 2), cp + ((nat & 0xFFFF) << 2));
        }
        m[e + 3] = (array ? 0x1FF << 23 : id << 23) | m[classRec(m, cid) + 2];   // 1FF: arrays
        m[e + 2] = (cid << 23) | (me << 2);
    }

    /** Trap for checkcast (c0): returns ref, throws ClassCastException if it is not an instance. */
    static int checkcast(int ref, int[] m, int idx, int cpb) {
        if (ref != 0 && !isInstance(m, ref, idx, cpb)) hwthrow(12);
        return ref;
    }

    // multianewarray (c5): the core calls multianewarray<dims> (these three
    // must stay in this order: the trap index is that of multianewarray2
    // plus dims - 2); opnd = {cp index of the array class, dims}
    static Object multianewarray2(int c1, int c2, int[] m, int opnd, int cpb) {
        return multi(m, opnd, cpb, c1, c2, 0, 0);
    }

    static Object multianewarray3(int c1, int c2, int c3, int[] m, int opnd, int cpb) {
        return multi(m, opnd, cpb, c1, c2, c3, 0);
    }

    static Object multianewarray4(int c1, int c2, int c3, int c4, int[] m, int opnd, int cpb) {
        return multi(m, opnd, cpb, c1, c2, c3, c4);
    }

    private static Object multi(int[] m, int opnd, int cpb, int c1, int c2, int c3, int c4) {
        int dims = opnd & 0xFF;
        if (c1 < 0 || c2 < 0 || (dims > 2 && c3 < 0) || (dims > 3 && c4 < 0)) hwthrow(9);
        int cp = cpb >>> 2;
        int u = cp + ((m[cp + (((opnd >>> 8) & 0xFFFF) << 2) + 1] & 0xFFFF) << 2);
        int a = (m[u] & 0x7FFFFF) + 2;                // descriptor bytes: "[[I", "[[Ljava/..;"
        return level(m, a, 1, dims, c1, c2, c3, c4);
    }

    // the array at depth k (1 = outermost) of dims given counts
    private static Object level(int[] m, int a, int k, int dims, int c1, int c2, int c3, int c4) {
        int n = k == 1 ? c1 : k == 2 ? c2 : k == 3 ? c3 : c4;
        if (k < dims) {
            Object[] r = new Object[n];
            for (int i = 0; i < n; i++) r[i] = level(m, a, k + 1, dims, c1, c2, c3, c4);
            return r;
        }
        int t = byte8(m, a + k);                      // element type of the innermost arrays
        if (t == 'I') return new int[n];
        if (t == 'J') return new long[n];
        if (t == 'Z') return new boolean[n];
        if (t == 'B') return new byte[n];
        if (t == 'C') return new char[n];
        if (t == 'S') return new short[n];
        if (t == 'F') return new float[n];
        if (t == 'D') return new double[n];
        return new Object[n];                         // references or deeper arrays
    }

    /** Trap for instanceof (c1). */
    static int instanceOf(int ref, int[] m, int idx, int cpb) {
        return ref != 0 && isInstance(m, ref, idx, cpb) ? 1 : 0;
    }

    // is ref an instance of the class or interface of Class cp entry idx?
    // (by name hash; arrays: only Object and array types match, the element
    // type is not checked)
    private static boolean isInstance(int[] m, int ref, int idx, int cpb) {
        int cp = cpb >>> 2;
        int name = m[cp + (idx << 2) + 1] & 0xFFFF;
        int th = m[cp + (name << 2) + 3];
        if (th == H_OBJECT) return true;
        int h0 = m[ref >>> 2];
        if ((h0 & 0x40000000) != 0) return (m[cp + (name << 2) + 2] >>> 24) == '[';
        for (int c = (h0 >>> 18) & 0x1FF; c >= 0; c = superId(m, c)) {
            int rec = classRec(m, c);
            if (m[rec + 13] == th || implementsIface(m, rec, th)) return true;
        }
        return false;
    }

    // does class record rec list interface th, directly or through superinterfaces?
    public static boolean implementsIface(int[] m, int rec, int th) {
        int cp = m[rec + 2] >>> 2;
        int t = m[rec + 6] >>> 2;
        for (int n = m[rec + 5] >>> 16; --n >= 0; t++) {
            int ih = m[cp + ((m[cp + (m[t] << 2) + 1] & 0xFFFF) << 2) + 3];
            if (ih == th) return true;
            int id = findClass(m, ih);
            if (id >= 0 && implementsIface(m, classRec(m, id), th)) return true;
        }
        return false;
    }

    // method mh in the interfaces of rec and their superinterfaces (any:
    // abstract ones too, else only default methods): {class id, entry} or 0
    private static int findInIfaces(int[] m, int rec, int mh, boolean any) {
        int cp = m[rec + 2] >>> 2;
        int t = m[rec + 6] >>> 2;
        for (int n = m[rec + 5] >>> 16; --n >= 0; t++) {
            int id = findClass(m, m[cp + ((m[cp + (m[t] << 2) + 1] & 0xFFFF) << 2) + 3]);
            if (id < 0) continue;
            int me = findMethod(m, id, mh);
            if (me != 0 && (any || m[me + 2] != 0)) return (id << 23) | me;
            me = findInIfaces(m, classRec(m, id), mh, any);
            if (me != 0) return me;
        }
        return 0;
    }

    public static int classRec(int[] m, int id) {
        return m[CLASS_TAB + 2 * id] >>> 2;
    }

    // class id by name hash, -1 if not loaded
    public static int findClass(int[] m, int h) {
        for (int i = m[INFO] & 0xFFFF; --i >= 0; ) {
            if (m[CLASS_TAB + 2 * i + 1] == h) return i;
        }
        return -1;
    }

    // superclass id, -1 if none or not loaded
    public static int superId(int[] m, int id) {
        int rec = classRec(m, id);
        int sidx = m[rec + 4] & 0xFFFF;
        if (sidx == 0) return -1;
        int cp = m[rec + 2] >>> 2;
        return findClass(m, m[cp + ((m[cp + (sidx << 2) + 1] & 0xFFFF) << 2) + 3]);
    }

    // method entry (word address) with member hash mh in class id, 0 if none
    private static int findMethod(int[] m, int id, int mh) {
        int rec = classRec(m, id);
        int p = m[rec + 9] >>> 2;
        for (int n = m[rec + 10] >>> 16; --n >= 0; p += 8) {
            if (m[p + 7] == mh) return p;
        }
        return 0;
    }

    // ---------------------------------------------------------------- exceptions

    /**
     * Runtime error found by the core (or by Rt): throws the matching
     * exception, or halts with the code as panic if its class is not loaded.
     */
    static void hwthrow(int code) {
        int[] m = mem();
        int h = code == 2 ? 0x40d8a53a          // java/lang/ArithmeticException
                : code == 3 ? 0x582ac577        // java/lang/StackOverflowError (core: RESERVE)
                : code == 9 ? 0xa92402d5        // java/lang/NegativeArraySizeException
                : code == 10 ? 0xe4781d2a       // java/lang/NullPointerException
                : code == 11 ? 0x6f775eeb       // java/lang/ArrayIndexOutOfBoundsException
                : code == 12 ? 0xc89a5bc1       // java/lang/ClassCastException
                : code == 14 ? 0xad767c4c       // java/lang/ArrayStoreException
                : 0;
        if (h == 0 || findClass(m, h) < 0) {
            // no exception class to throw: the method entries of the callers
            // (innermost first, at most 24), then the panic. Inline and
            // natives only: this may run in the stack overflow reserve
            int f = frame();
            for (int n = 0; n < 24 && (stk(f) & PC) != 0; n++) {
                int me = stk(f + 2);
                putc(n == 0 ? '@' : ' ');
                for (int s = 20; s >= 0; s -= 4) {
                    int d = (me >>> s) & 15;
                    putc(d < 10 ? '0' + d : 'a' - 10 + d);
                }
                f = stk(f + 1) & 0xFFFF;
            }
            putc('\n');
            panic(code);
        }
        if (code == 2) throw new ArithmeticException("/ by zero");
        if (code == 3) throw new StackOverflowError();
        if (code == 9) throw new NegativeArraySizeException();
        if (code == 10) throw new NullPointerException();
        if (code == 11) throw new ArrayIndexOutOfBoundsException();
        if (code == 14) throw new ArrayStoreException();
        throw new ClassCastException();
    }

    /**
     * Trap for athrow (bf): searches the exception tables of the frames from
     * the thrower outwards and continues at the first matching handler with
     * the exception on an empty operand stack. Uncaught: prints it like
     * the JDK does ("Exception in thread "main" ...") and halts with panic 13.
     */
    static void athrow(Throwable t) {
        int ref = addr(t);
        if (ref == 0) hwthrow(10);
        int[] m = mem();
        // frame record of this call = state of the thrower: {cls, pc},
        // {lb, fr}, method entry, cp table
        int f = frame();
        int s0 = stk(f), s1 = stk(f + 1), meth = stk(f + 2), cpb = stk(f + 3);
        while ((s0 & PC) != 0) {
            int me = meth >>> 2;
            int code = m[me + 2];
            int ex = m[me + 5];
            int p = (s0 & PC) - 1 - code;           // inside the throwing / calling instruction
            for (int n = m[me + 6] >>> 16; --n >= 0; ex += 8) {
                if (p >= u16(m, ex) && p < u16(m, ex + 2)) {
                    int ct = u16(m, ex + 6);
                    if (ct == 0 || isInstance(m, ref, ct, cpb)) {
                        stkw((s1 & 0xFFFF) + 4, ref);
                        resume((s0 & ~PC) | (code + u16(m, ex + 4)), s1, meth, cpb);
                        return;
                    }
                }
            }
            f = s1 & 0xFFFF;                         // the caller
            s0 = stk(f);
            s1 = stk(f + 1);
            meth = stk(f + 2);
            cpb = stk(f + 3);
        }
        print("Exception in thread \"main\" ");
        print(t.toString());
        putc('\n');
        panic(13);
    }

    // ---------------------------------------------------------------- threads
    //
    // Green threads. Each thread runs in its own region of the core's stack
    // (the stack limit register, Rt.heap op 4/6, bounds it): the main thread
    // in the lower half, the others in regions of the upper half (first fit,
    // UNIT-word steps; DEF_STACK words unless the Thread was made with a
    // stackSize). A thread
    // switch happens only in park(), which is called with an empty operand
    // stack: the thread is left as it is, and the next one continues with
    // resume() in the method that called its park() (or, for a new thread,
    // at the start of threadMain). The timer tick (Io.TICK) calls tick(),
    // which switches unless lock is set (class loading, GC, scheduler).
    // synchronized methods lock through their code: tools/pack_classes.py
    // rewrites them into monitorenter/monitorexit with a catch-all handler.

    private static final int UNIT = 256;                // thread stack granule (words)
    // Stack slots live in SDRAM behind a direct-mapped cache of 4096 slots
    // (jvm_core CACHE_WORDS): stack bottoms 4096 slots apart share cache
    // lines and evict each other at every switch. So the regions start
    // 1024 slots above the main thread's and the default size is not a
    // multiple of 4096 / 2: the bottoms of successive threads fall on
    // different lines (1024, 3328, 1536, 3840, ... mod 4096).
    private static final int DEF_STACK = 2304;          // words per thread without a stackSize
    private static final int FIRST = 1024;              // first region: half + FIRST
    private static final int MAX_THREADS = 32;          // table slots, main included
    private static final int TICK_US = 5000;            // time slice
    private static final int DEAD = 0, RUN = 1, SLEEP = 2, BLOCKED = 3, WAIT = 4, NEW = 5;

    private static Object[] tObj;      // Thread objects, slot 0 = main
    private static int[] tState, tFr, tWake, tBase, tSize, tCount;
    private static Object[] tOn;       // monitor object a thread is blocked or waiting on
    private static boolean[] tIntr;
    private static int cur;            // running thread slot
    private static int nThreads;       // slots in use (live threads)
    /** Nesting depth of sections that must not be interrupted by a thread switch. */
    public static int lock;
    private static boolean mainEnded;
    private static int stackWords;     // STACK_WORDS of the core

    // monitors: owner slot and entry count per locked object
    private static Object[] monObj = new Object[16];
    private static int[] monOwner = new int[16], monCount = new int[16];

    private static void threadsInit() {
        if (tObj != null) return;
        stackWords = heap(4, 0);                       // the limit is still STACK_WORDS
        int n = (stackWords - stackWords / 2) / UNIT + 1;
        if (n > MAX_THREADS) n = MAX_THREADS;
        tObj = new Object[n];
        tState = new int[n];
        tFr = new int[n];
        tWake = new int[n];
        tBase = new int[n];
        tSize = new int[n];
        tCount = new int[n];
        tOn = new Object[n];
        tIntr = new boolean[n];
        tState[0] = RUN;
        nThreads = 1;
        heap(6, stackWords / 2);                        // main: the lower half
    }

    /**
     * Thread.start: a new thread that runs t.run(), with a stack of
     * stackBytes (0: the default), rounded up to UNIT words, at least 2 UNITs.
     */
    public static void startThread(Thread t, long stackBytes) {
        lock++;
        threadsInit();
        int k = 1;
        while (k < tObj.length && tState[k] != DEAD) k++;
        int half = stackWords / 2;
        int size = stackBytes <= 0 ? DEF_STACK
                 : stackBytes >= (long) (stackWords - half - FIRST) * 4 ? stackWords - half - FIRST
                 : ((int) stackBytes + 4 * UNIT - 1) / (4 * UNIT) * UNIT;
        if (size < 2 * UNIT) size = 2 * UNIT;           // the core keeps 128 words for the StackOverflowError
        // first fit in the upper half: move past every live region that overlaps
        int base = half + FIRST;
        for (int j = 1; k < tObj.length && j < tObj.length; j++) {
            if (tState[j] != DEAD && base < tBase[j] + tSize[j] && tBase[j] < base + size) {
                base = tBase[j] + tSize[j];
                j = 0;                                  // check all again
            }
        }
        if (k == tObj.length || base + size > stackWords) {
            lock--;
            throw new OutOfMemoryError(k == tObj.length ? "too many threads" : "no thread stack space");
        }
        tBase[k] = base;
        tSize[k] = size;
        tObj[k] = t;
        tState[k] = NEW;
        tIntr[k] = false;
        nThreads++;
        io(7, TICK_US);
        lock--;
    }

    /** The current Thread object (the main thread's is made on first use). */
    public static Thread currentThread() {
        threadsInit();
        if (tObj[cur] == null) tObj[cur] = new Thread("main");
        return (Thread) tObj[cur];
    }

    private static int slotOf(Object t) {
        if (tObj == null) return -1;
        for (int i = 0; i < tObj.length; i++) {
            if (tObj[i] == t && tState[i] != DEAD) return i;
        }
        return -1;
    }

    public static boolean isAlive(Thread t) {
        int k = slotOf(t);
        return k >= 0 && tState[k] != NEW;
    }

    // the thread writing audio (tinyjvm.Audio), -1 none: picked first, and
    // woken from a sleep, while fewer than audioLow words are queued
    private static int audioThread = -1, audioLow;

    /**
     * Registers the current thread as the audio writer (low: words queued in
     * the ring and FIFO below which it gets priority), or none (low < 0).
     */
    public static void audioWriter(int low) {
        threadsInit();
        audioThread = low < 0 ? -1 : cur;
        audioLow = low;
    }

    /** Timer tick (called by the core between two instructions). */
    static void tick() {
        if (lock != 0 || nThreads < 2) return;
        lock++;
        park();
        lock--;
    }

    public static void yieldThread() {
        if (nThreads < 2) return;
        lock++;
        park();
        lock--;
    }

    /** Thread.sleep: the current thread sleeps for ms milliseconds. */
    public static void sleep(int ms) throws InterruptedException {
        threadsInit();
        lock++;
        tWake[cur] = io(4, 0) + ms * 1000;
        tState[cur] = SLEEP;
        park();
        lock--;
        checkInterrupt();
    }

    private static void checkInterrupt() throws InterruptedException {
        if (tIntr[cur]) {
            tIntr[cur] = false;
            throw new InterruptedException();
        }
    }

    public static void interrupt(Thread t) {
        int k = slotOf(t);
        if (k < 0) return;
        tIntr[k] = true;
        if (tState[k] == SLEEP || tState[k] == WAIT) tState[k] = RUN;
    }

    public static boolean interrupted(boolean clear) {
        threadsInit();
        boolean b = tIntr[cur];
        if (clear) tIntr[cur] = false;
        return b;
    }

    /** Thread.join: waits until t has ended (ms > 0: at most ms milliseconds). */
    public static void join(Thread t, int ms) throws InterruptedException {
        threadsInit();
        int end = io(4, 0) + ms * 1000;
        while (isAlive(t) || slotOf(t) >= 0) {
            lock++;
            tOn[cur] = t;
            tState[cur] = WAIT;
            tWake[cur] = ms > 0 ? end : 0;
            park();
            tOn[cur] = null;
            lock--;
            checkInterrupt();
            if (ms > 0 && io(4, 0) - end >= 0) return;
        }
    }

    // the thread is suspended here until it is picked again; switches
    // threads with resume(), so it must be called with an empty operand stack
    private static int park() {
        tFr[cur] = frame();
        int now;
        for (;;) {                                       // round robin, idle until one is ready
            int ak = audioThread;                        // the audio writer first while the ring runs low
            if (ak >= 0 && (tState[ak] == RUN || tState[ak] == SLEEP) && io(12, 0) < audioLow) {
                tState[ak] = RUN;
                tWake[ak] = 0;
                if (ak == cur) return 0;
                run(ak);
            }
            now = io(4, 0);
            for (int i = 1; i <= tObj.length; i++) {
                int k = (cur + i) % tObj.length;
                int st = tState[k];
                if ((st == SLEEP || (st == WAIT && tWake[k] != 0)) && now - tWake[k] >= 0) {
                    tState[k] = st = RUN;
                    tWake[k] = 0;
                }
                if (st == RUN || st == NEW) {
                    if (k == cur) return 0;
                    run(k);
                }
            }
            if (!anyTimed()) panic(15);                  // every thread waits: deadlock
        }
    }

    private static boolean anyTimed() {
        for (int k = 0; k < tObj.length; k++) {
            if (tState[k] == SLEEP || (tState[k] == WAIT && tWake[k] != 0)) return true;
        }
        return false;
    }

    // continues thread k (does not return). Until resume this still runs on
    // the stack of the thread that parked, so the new stack limit is set
    // last: after it only natives already resolved may be called (the first
    // call of a native resolves it with an upcall, which is a frame), or a
    // frame above k's region is a stack overflow (panic 3). resume, stkw and
    // addr are resolved by the first switch (main to a new thread, upwards)
    private static void run(int k) {
        int[] m = mem();
        int lim = k == 0 ? stackWords / 2 : tBase[k] + tSize[k];
        if (tState[k] == NEW) {
            int rec = classRec(m, 0);
            int me = findMethod(m, 0, hash("threadMain") ^ rotl16(hash("(Ljava/lang/Object;)V")));
            int lb = tBase[k], fr = lb + (m[me + 3] & 0xFFFF);
            int a = addr(tObj[k]);
            tState[k] = RUN;
            cur = k;
            heap(6, lim);
            stkw(lb, a);
            stkw(fr, 0);                                 // bottom frame: return pc 0
            stkw(fr + 1, (lb << 16) | fr);
            stkw(fr + 2, 0);
            stkw(fr + 3, 0);
            resume(m[me + 2], (lb << 16) | fr, me << 2, m[rec + 2]);
        }
        int f = tFr[k];                                   // its park frame: the caller's state
        int s0 = stk(f), s1 = stk(f + 1), s2 = stk(f + 2), s3 = stk(f + 3);
        cur = k;
        heap(6, lim);
        resume(s0, s1, s2, s3);
    }

    private static int rotl16(int x) {
        return (x << 16) | (x >>> 16);
    }

    // first method of every started thread
    static void threadMain(Object o) {
        lock = 0;
        Thread t = (Thread) o;
        try {
            t.run();
        } catch (Throwable e) {
            print("Exception in thread \"");
            print(t.getName());
            print("\" ");
            print(e.toString());
            putc('\n');
        }
        lock++;
        tState[cur] = DEAD;
        tObj[cur] = null;
        if (audioThread == cur) audioThread = -1;
        nThreads--;
        wakeAll(t);                                      // joiners
        if (mainEnded && !nonDaemonAlive()) {
            tState[0] = RUN;                             // main ends the program
            tOn[0] = null;
        }
        park();                                          // never continues
    }

    private static boolean nonDaemonAlive() {
        for (int k = 1; k < tObj.length; k++) {
            if (tState[k] != DEAD && !((Thread) tObj[k]).isDaemon()) return true;
        }
        return false;
    }

    // after main returned: wait for the other non-daemon threads
    private static void mainEnd() {
        if (tObj == null) return;
        lock++;
        mainEnded = true;
        while (nonDaemonAlive()) {
            tState[0] = WAIT;
            tOn[0] = MAIN_END;
            tWake[0] = 0;
            park();
        }
        io(7, 0);
        lock--;
    }

    private static final Object MAIN_END = new Object();

    // threads waiting on (or blocked by) o become runnable
    private static void wakeAll(Object o) {
        for (int k = 0; k < tObj.length; k++) {
            if (tOn[k] == o && (tState[k] == WAIT || tState[k] == BLOCKED)) tState[k] = RUN;
        }
    }

    private static int monIndex(Object o, boolean make) {
        int free = -1;
        for (int i = 0; i < monObj.length; i++) {
            if (monObj[i] == o) return i;
            if (monObj[i] == null && free < 0) free = i;
        }
        if (!make) return -1;
        if (free < 0) {
            free = monObj.length;
            Object[] a = new Object[free * 2];
            int[] b = new int[free * 2], c = new int[free * 2];
            for (int i = 0; i < free; i++) {
                a[i] = monObj[i];
                b[i] = monOwner[i];
                c[i] = monCount[i];
            }
            monObj = a;
            monOwner = b;
            monCount = c;
        }
        monObj[free] = o;
        monCount[free] = 0;
        return free;
    }

    /** Trap for monitorenter (c2). */
    static void monitorEnter(Object o) {
        if (o == null) hwthrow(10);
        lock++;
        for (;;) {
            int i = monIndex(o, true);
            if (monCount[i] == 0 || monOwner[i] == cur) {
                monOwner[i] = cur;
                monCount[i]++;
                break;
            }
            tOn[cur] = o;                                // owned by another thread
            tState[cur] = BLOCKED;
            park();
            tOn[cur] = null;
        }
        lock--;
    }

    /** Trap for monitorexit (c3). */
    static void monitorExit(Object o) {
        if (o == null) hwthrow(10);
        lock++;
        int i = monIndex(o, false);
        if (i >= 0 && monOwner[i] == cur && --monCount[i] == 0) {
            monObj[i] = null;
            if (tObj != null) wakeAll(o);                // blocked threads try again
        }
        lock--;
    }

    /** Object.wait(ms) (0: no timeout): releases o, waits for notify, takes o again. */
    public static void waitOn(Object o, int ms) throws InterruptedException {
        threadsInit();
        lock++;
        int i = monIndex(o, false);
        if (i < 0 || monOwner[i] != cur) {
            lock--;
            throw new IllegalMonitorStateException();
        }
        int n = monCount[i];
        monObj[i] = null;                                // release completely
        wakeAll(o);
        tOn[cur] = o;
        tState[cur] = WAIT;
        tWake[cur] = ms > 0 ? io(4, 0) + ms * 1000 : 0;
        park();
        tOn[cur] = null;
        for (;;) {                                       // take it back with the same count
            i = monIndex(o, true);
            if (monCount[i] == 0) {
                monOwner[i] = cur;
                monCount[i] = n;
                break;
            }
            tOn[cur] = o;
            tState[cur] = BLOCKED;
            park();
            tOn[cur] = null;
        }
        lock--;
        checkInterrupt();
    }

    /** Object.notify / notifyAll. */
    public static void notifyOn(Object o, boolean all) {
        lock++;
        int i = monIndex(o, false);
        if (i < 0 || monOwner[i] != cur) {
            lock--;
            throw new IllegalMonitorStateException();
        }
        for (int k = 0; tObj != null && k < tObj.length; k++) {
            if (tOn[k] == o && tState[k] == WAIT) {
                tState[k] = BLOCKED;                     // it retakes the monitor when o is free
                if (!all) break;
            }
        }
        lock--;
    }

    // ---------------------------------------------------------------- garbage collector
    //
    // Mark/sweep, non-moving. The core bump-allocates between its pointer and
    // limit (Rt.heap) and calls allocFail when an allocation does not fit;
    // that moves the pointer and limit to the next free chunk that does,
    // collecting first if there is none. Every heap byte belongs to an
    // object or a free block (h0 = array flag | granules, element type 0,
    // h1 = next free block), so the heap can be walked by header sizes,
    // except the unused rest of the current chunk, which is closed first.
    //
    // Roots: the thread stack and the static area (conservatively: any word
    // that is the address of an object start), and the String constants in
    // the cp entries (tag 8, w2). Objects are scanned conservatively too (no
    // per-class reference map yet); arrays of references precisely;
    // primitive arrays not. The collector allocates nothing.

    private static final int HEAP_BASE = 0x380000;      // 0x340000-0x37FFFF: the stacks (64K slots)
    private static final int MARKS = 0x310000 >>> 2;   // mark stack (64 KB)
    private static final int MARKS_N = 0x4000;
    private static final int STARTS = 0x320000 >>> 2;  // object-start bitmap, 1 bit per granule
    private static final int MARK = 0x80000000;
    private static final int FREE_MASK = 0x7FFC0000;   // array, ref array, log2, type
    private static final int FREE = 0x40000000;        // primitive array of type 0
    private static final int MAX_GR = 0x3FFFF;

    private static int heapEnd;        // allocation limit at the first allocFail
    private static int freeList;       // byte address of the first free block, 0: none
    private static int msp;            // mark stack pointer
    private static boolean overflow;   // the mark stack overflowed
    /** Collections so far (debug). */
    public static int gcCount;

    /** Called by the core when an allocation of granules does not fit. */
    static void allocFail(int granules) {
        lock++;
        int[] m = mem();
        if (heapEnd == 0) heapEnd = heap(1, 0);
        close(m);
        if (!take(m, granules)) {
            collect(m);
            if (!take(m, granules)) {
                lock--;
                outOfMemory(m);
            }
        }
        lock--;
    }

    private static boolean oomBusy;    // allocating the OutOfMemoryError itself

    // throws OutOfMemoryError from allocFail (panic 8 if its class is not
    // loaded, or if even the error object does not fit)
    private static void outOfMemory(int[] m) {
        if (oomBusy || findClass(m, 0x3b466ac3) < 0) panic(8);    // java/lang/OutOfMemoryError
        // the core called allocFail to run new again (return pc = the new):
        // point it inside the instruction, so its exception handlers match
        int f = stk(frame() + 1) & 0xFFFF;       // allocFail's frame record
        stkw(f, stk(f) + 1);
        oomBusy = true;
        OutOfMemoryError e = new OutOfMemoryError("Java heap space");
        oomBusy = false;
        throw e;
    }

    /** System.gc(): collects; allocation continues in the first free chunk. */
    public static void gc() {
        lock++;
        int[] m = mem();
        if (heapEnd == 0) heapEnd = heap(1, 0);
        close(m);
        collect(m);
        take(m, 1);
        lock--;
    }

    // the unused rest of the current chunk becomes free blocks
    private static void close(int[] m) {
        int p = heap(0, 0);
        int lim = heap(1, 0);
        free(m, p, (lim - p) >>> 3);
        heap(2, lim);
    }

    // free blocks for g granules at byte address a, pushed on the free list
    private static void free(int[] m, int a, int g) {
        while (g > 0) {
            int n = g > MAX_GR ? MAX_GR : g;
            m[a >>> 2] = FREE | n;
            m[(a >>> 2) + 1] = freeList;
            freeList = a;
            a += n << 3;
            g -= n;
        }
    }

    // the first free block of at least g granules becomes the current chunk
    private static boolean take(int[] m, int g) {
        int prev = 0;
        for (int b = freeList; b != 0; b = m[(b >>> 2) + 1]) {
            int n = m[b >>> 2] & MAX_GR;
            if (n >= g) {
                int next = m[(b >>> 2) + 1];
                if (prev == 0) freeList = next;
                else m[(prev >>> 2) + 1] = next;
                heap(3, b + (n << 3));
                heap(2, b);
                return true;
            }
            prev = b;
        }
        return false;
    }

    private static void collect(int[] m) {
        gcCount++;
        // object starts; marks are clear outside a collection
        for (int i = (HEAP_BASE >>> 8), e = (heapEnd >>> 8) + 1; i < e; i++) m[STARTS + i] = 0;
        for (int a = HEAP_BASE; a < heapEnd; ) {
            int h = m[a >>> 2];
            if ((h & FREE_MASK) != FREE) {
                int g = a >>> 3;
                m[STARTS + (g >>> 5)] |= 1 << (g & 31);
            }
            a += (h & MAX_GR) << 3;
        }
        // roots
        msp = 0;
        overflow = false;
        // stacks: the used part of every live thread's region (the slots are
        // in SDRAM behind the core's stack cache, read through stk)
        if (tObj == null) {
            for (int i = frame(); --i >= 0; ) mark(m, stk(i));
        } else {
            for (int k = 0; k < tObj.length; k++) {
                if (tState[k] == DEAD || tState[k] == NEW) continue;
                int top = k == cur ? frame() : tFr[k] + 4;
                for (int i = top; --i >= (k == 0 ? 0 : tBase[k]); ) mark(m, stk(i));
            }
        }
        for (int i = m[INFO] >>> 16; --i >= 0; ) mark(m, m[STATICS + i]);
        for (int c = m[INFO] & 0xFFFF; --c >= 0; ) {
            int rec = classRec(m, c);
            int cp = m[rec + 2] >>> 2;
            for (int i = m[rec + 3] >>> 16; --i > 0; ) {
                int e = cp + (i << 2);
                if ((m[e] >>> 24) == 8) mark(m, m[e + 2]);
            }
        }
        drain(m);
        while (overflow) {                    // rescan marked objects for unmarked children
            overflow = false;
            for (int a = HEAP_BASE; a < heapEnd; ) {
                int h = m[a >>> 2];
                if (h < 0) {
                    children(m, a);
                    drain(m);
                }
                a += (h & MAX_GR) << 3;
            }
        }
        // sweep: unmarked objects and free blocks merge into free blocks
        freeList = 0;
        int run = 0;
        int a = HEAP_BASE;
        while (a < heapEnd) {
            int h = m[a >>> 2];
            int g = h & MAX_GR;
            if (h < 0) {
                m[a >>> 2] = h & ~MARK;
                if (run != 0) free(m, run, (a - run) >>> 3);
                run = 0;
            } else if (run == 0) run = a;
            a += g << 3;
        }
        if (run != 0) free(m, run, (heapEnd - run) >>> 3);
    }

    // marks v if it is the address of an unmarked object, and stacks it
    private static void mark(int[] m, int v) {
        if (v < HEAP_BASE || v >= heapEnd || (v & 7) != 0) return;
        int g = v >>> 3;
        if ((m[STARTS + (g >>> 5)] & (1 << (g & 31))) == 0) return;
        int h = m[v >>> 2];
        if (h < 0) return;
        m[v >>> 2] = h | MARK;
        if (msp < MARKS_N) m[MARKS + msp++] = v;
        else overflow = true;
    }

    private static void drain(int[] m) {
        while (msp > 0) children(m, m[MARKS + --msp]);
    }

    // marks what the object at a refers to
    private static void children(int[] m, int a) {
        int w = a >>> 2;
        int h = m[w];
        if ((h & 0x40000000) == 0) {                  // object: every slot
            for (int i = w + 2, e = w + ((h & MAX_GR) << 1); i < e; i++) mark(m, m[i]);
        } else if ((h & 0x20000000) != 0) {           // array of references
            for (int i = w + 2, e = w + 2 + m[w + 1]; i < e; i++) mark(m, m[i]);
        }
    }

    // ---------------------------------------------------------------- strings, arrays

    /** Is o an array? */
    public static boolean isArray(Object o) {
        return (mem()[addr(o) >>> 2] & 0x40000000) != 0;
    }

    /** Allocated by {@link #clone} after pointing its cp entry at the class to copy. */
    static final class Blank {
        Blank() {}
    }

    private static int blankEntry;     // word index of the Class cp entry of Blank in Rt

    /** Object.clone: a shallow copy of an array or object (no Cloneable check). */
    public static Object clone(Object o) {
        int[] m = mem();
        int a = addr(o) >>> 2;
        int h0 = m[a];
        Object c;
        if ((h0 & 0x40000000) != 0) {
            int n = m[a + 1];
            int t = (h0 >>> 18) & 0x1FF;              // newarray atype; anewarray: 1FF
            if ((h0 & 0x20000000) != 0) c = new Object[n];
            else if (t == 4) c = new boolean[n];
            else if (t == 5) c = new char[n];
            else if (t == 6) c = new float[n];
            else if (t == 7) c = new double[n];
            else if (t == 8) c = new byte[n];
            else if (t == 9) c = new short[n];
            else if (t == 10) c = new int[n];
            else c = new long[n];
            arraycopy(o, 0, c, 0, n);
            return c;
        }
        // object: `new Blank()` with Blank's resolved Class entry rewritten to
        // the class of o (w2 = {1, 0, class id, instance slots}); the
        // constructor of Blank only calls the no-op Object.<init>
        int id = (h0 >>> 18) & 0x1FF;
        int rec = classRec(m, id);
        int slots = m[rec + 15] + (m[rec + 8] & 0xFFFF);   // linked: o exists
        c = blank(m, id, slots);
        int b = addr(c) >>> 2;
        for (int i = 0; i < slots; i++) m[b + 2 + i] = m[a + 2 + i];
        return c;
    }

    // a zeroed instance of class id with the given instance slots, without
    // running a constructor
    private static Object blank(int[] m, int id, int slots) {
        if (blankEntry == 0) {
            int r = classRec(m, 0);
            int cp = m[r + 2] >>> 2;
            for (int i = m[r + 3] >>> 16; --i > 0; ) {
                int e = cp + (i << 2);
                if ((m[e] >>> 24) == 7 && m[cp + ((m[e + 1] & 0xFFFF) << 2) + 3] == 0xcee87d79) {
                    blankEntry = e;                    // tinyjvm/Rt$Blank
                    break;
                }
            }
        }
        m[blankEntry + 2] = MIN | (id << 16) | slots;
        return new Blank();
    }

    // ---------------------------------------------------------------- Class objects

    // Class objects by id: classes 0..511, arrays at 512 + (atype & 15)
    private static Object[] classObjs;

    /**
     * Trap of ldc of a Class constant (Foo.class, int[].class): the Class
     * object for cp entry ent (byte address) of the cp table at cpb.
     */
    static Object ldcClass(int[] m, int ent, int cpb) {
        int e = ent >>> 2;
        int u = (cpb >>> 2) + ((m[e + 1] & 0xFFFF) << 2);
        int b = m[u + 2];
        if ((b >>> 24) == '[') {
            // one-dimensional primitive arrays by atype, the rest as Object[]
            int t = 0x1FF;
            if ((m[u + 1] & 0xFFFF) == 2) {
                int k = byte8(m, (m[u] & 0x7FFFFF) + 3);   // the second byte (w2 holds only the first)
                t = k == 'Z' ? 4 : k == 'C' ? 5 : k == 'F' ? 6 : k == 'D' ? 7
                    : k == 'B' ? 8 : k == 'S' ? 9 : k == 'I' ? 10 : k == 'J' ? 11 : 0x1FF;
            }
            return classObject(-1 - t);
        }
        if (m[e + 2] == 0) resolve(m, ent, cpb);
        return classObject((m[e + 2] >>> 16) & 0x1FF);
    }

    /** Class id of o: its class, or -1 - atype for arrays (Object[]: -1 - 0x1FF). */
    public static int classIdOf(Object o) {
        int h0 = mem()[addr(o) >>> 2];
        int t = (h0 >>> 18) & 0x1FF;
        if ((h0 & 0x40000000) == 0) return t;
        return (h0 & 0x20000000) != 0 ? -1 - 0x1FF : -1 - t;
    }

    /** The java.lang.Class object of class id (see {@link #classIdOf}), created once. */
    public static Object classObject(int id) {
        if (classObjs == null) classObjs = new Object[512 + 16];
        int i = id >= 0 ? id : 512 + ((-1 - id) & 15);
        Object c = classObjs[i];
        if (c == null) {
            int[] m = mem();
            int cid = findClass(m, H_CLASS);
            if (cid < 0) panic(4);
            c = blank(m, cid, m[classRec(m, cid) + 8] & 0xFFFF);  // extends Object
            m[(addr(c) >>> 2) + 2] = id;                         // Class.id (slot 0)
            classObjs[i] = c;
        }
        return c;
    }

    /** Binary name of class id ("java.lang.String", "[I", "[Ljava.lang.Object;"). */
    public static String classNameOf(int id) {
        if (id < 0) {
            int t = -1 - id;
            if (t == 0x1FF) return "[Ljava.lang.Object;";
            return "[" + "ZCFDBSIJ".charAt(t - 4);
        }
        int[] m = mem();
        int rec = classRec(m, id);
        int cp = m[rec + 2] >>> 2;
        int u = cp + ((m[cp + ((m[rec + 4] >>> 16) << 2) + 1] & 0xFFFF) << 2);
        return utf8(m, (m[u] & 0x7FFFFF) + 2, m[u + 1] & 0xFFFF, true);
    }


    /** The binary name of the class of o ("java.lang.String", "[I"). */
    public static String className(Object o) {
        return classNameOf(classIdOf(o));
    }

    // String from n bytes of modified UTF-8 at byte address a ('/' -> '.' if
    // dots). One pass, one word read per 4 bytes: String constants are
    // decoded here at their first ldc, and a font's bitmaps are tens of
    // thousands of chars.
    private static String utf8(int[] m, int a, int n, boolean dots) {
        char[] c = new char[n];                     // n bytes are at least as many chars
        int k = 0, st = 0, acc = 0;
        int p = a, end = a + n;
        int w = n == 0 ? 0 : m[p >>> 2] >>> ((p & 3) << 3);
        while (p < end) {
            int b = w & 0xFF;
            p++;
            if ((p & 3) != 0) w >>>= 8;
            else if (p < end) w = m[p >>> 2];
            if (st != 0) {                          // continuation byte
                acc = acc << 6 | (b & 0x3F);
                if (--st == 0) c[k++] = (char) acc;
            } else if (b < 0x80) {
                c[k++] = (char) (dots && b == '/' ? '.' : b);
            } else if (b >= 0xE0) {
                acc = b & 0x0F;
                st = 2;
            } else {
                acc = b & 0x1F;
                st = 1;
            }
        }
        return k == n ? new String(c) : new String(c, 0, k);
    }

    // s to the console as UTF-8
    private static void print(String s) {
        for (int i = 0; i < s.length(); i++) {
            int c = s.charAt(i);
            if (c < 0x80) {
                putc(c);
            } else {
                if (c < 0x800) {
                    putc(0xC0 | (c >>> 6));
                } else {
                    putc(0xE0 | (c >>> 12));
                    putc(0x80 | ((c >>> 6) & 0x3F));
                }
                putc(0x80 | (c & 0x3F));
            }
        }
    }

    /**
     * System.arraycopy for every array type, on the memory view: arrays
     * must have the same element size and kind (primitive / reference; the
     * element class is not recorded, so references are not type-checked).
     */
    public static void arraycopy(Object src, int sp, Object dst, int dp, int n) {
        if (src == null || dst == null) hwthrow(10);
        int[] m = mem();
        int s = addr(src), d = addr(dst);
        int hs = m[s >>> 2], hd = m[d >>> 2];
        if ((hs & hd & 0x40000000) == 0 || ((hs ^ hd) & 0x38000000) != 0) hwthrow(14);
        if (n < 0 || sp < 0 || dp < 0 || sp > m[(s >>> 2) + 1] - n || dp > m[(d >>> 2) + 1] - n) {
            hwthrow(11);
        }
        int lg = (hs >>> 27) & 3;
        int bs = s + 8 + (sp << lg), bd = d + 8 + (dp << lg), nb = n << lg;
        if (bs > bd || bs + nb <= bd) {
            // forwards: bytes up to a word boundary, words, then bytes
            if (((bs ^ bd) & 3) == 0) {
                while ((bs & 3) != 0 && nb > 0) {
                    setByte(m, bd++, byte8(m, bs++));
                    nb--;
                }
                int ws = bs >>> 2, wd = bd >>> 2;
                for (int i = nb >>> 2; --i >= 0; ) m[wd++] = m[ws++];
                bs += nb & ~3;
                bd += nb & ~3;
                nb &= 3;
            }
            for (int i = 0; i < nb; i++) setByte(m, bd + i, byte8(m, bs + i));
        } else {
            for (int i = nb; --i >= 0; ) setByte(m, bd + i, byte8(m, bs + i));
        }
    }

    private static void setByte(int[] m, int a, int v) {
        int sh = (a & 3) << 3;
        m[a >>> 2] = (m[a >>> 2] & ~(0xFF << sh)) | (v << sh);
    }

    // ---------------------------------------------------------------- switches

    /** Trap for tableswitch (aa): jumps by rewriting the return pc of this call. */
    static void tableswitch(int key) {
        int[] m = mem();
        int f = frame();
        int s0 = stk(f);
        int op = (s0 & PC) - 1;
        int a = operands(m, op, stk(f + 2));
        int lo = s32(m, a + 4), hi = s32(m, a + 8);
        int off = key < lo || key > hi ? s32(m, a) : s32(m, a + 12 + 4 * (key - lo));
        stkw(f, (s0 & ~PC) | ((op + off) & PC));
    }

    /** Trap for lookupswitch (ab): binary search over the sorted match values. */
    static void lookupswitch(int key) {
        int[] m = mem();
        int f = frame();
        int s0 = stk(f);
        int op = (s0 & PC) - 1;
        int a = operands(m, op, stk(f + 2));
        int off = s32(m, a);
        int lo = 0, hi = s32(m, a + 4) - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int v = s32(m, a + 8 + 8 * mid);
            if (v == key) {
                off = s32(m, a + 12 + 8 * mid);
                break;
            }
            if (v < key) lo = mid + 1;
            else hi = mid - 1;
        }
        stkw(f, (s0 & ~PC) | ((op + off) & PC));
    }

    // address of the 4-byte aligned operands of the switch at op (method entry meth)
    private static int operands(int[] m, int op, int meth) {
        int code = m[(meth >>> 2) + 2];
        return op + 1 + ((code - op - 1) & 3);
    }

    // big-endian u2 / s4 at byte address a (class-file data)
    private static int u16(int[] m, int a) {
        return (byte8(m, a) << 8) | byte8(m, a + 1);
    }

    private static int s32(int[] m, int a) {
        return (u16(m, a) << 16) | u16(m, a + 2);
    }

    private static int byte8(int[] m, int a) {
        return (m[a >>> 2] >>> ((a & 3) << 3)) & 0xFF;
    }

    // ---------------------------------------------------------------- long traps
    // A long argument arrives as two ints, low word first.

    static long ladd(int al, int ah, int bl, int bh) {
        int l = al + bl;
        return pack(l, ah + bh + ((l ^ MIN) < (al ^ MIN) ? 1 : 0));
    }

    static long lsub(int al, int ah, int bl, int bh) {
        return pack(al - bl, ah - bh - ((al ^ MIN) < (bl ^ MIN) ? 1 : 0));
    }

    static long lneg(int al, int ah) {
        return pack(-al, ~ah + (al == 0 ? 1 : 0));
    }

    static long land(int al, int ah, int bl, int bh) {
        return pack(al & bl, ah & bh);
    }

    static long lor(int al, int ah, int bl, int bh) {
        return pack(al | bl, ah | bh);
    }

    static long lxor(int al, int ah, int bl, int bh) {
        return pack(al ^ bl, ah ^ bh);
    }

    static long lshl(int l, int h, int s) {
        s &= 63;
        if (s == 0) return pack(l, h);
        if (s >= 32) return pack(0, l << (s - 32));
        return pack(l << s, (h << s) | (l >>> (32 - s)));
    }

    static long lshr(int l, int h, int s) {
        s &= 63;
        if (s == 0) return pack(l, h);
        if (s >= 32) return pack(h >> (s - 32), h >> 31);
        return pack((l >>> s) | (h << (32 - s)), h >> s);
    }

    static long lushr(int l, int h, int s) {
        s &= 63;
        if (s == 0) return pack(l, h);
        if (s >= 32) return pack(h >>> (s - 32), 0);
        return pack((l >>> s) | (h << (32 - s)), h >>> s);
    }

    static int lcmp(int al, int ah, int bl, int bh) {
        if (ah != bh) return ah < bh ? -1 : 1;
        if (al == bl) return 0;
        return (al ^ MIN) < (bl ^ MIN) ? -1 : 1;
    }

    static long lmul(int al, int ah, int bl, int bh) {
        // 32 x 32 -> 64 unsigned from 16-bit halves, plus the cross terms
        int a0 = al & 0xFFFF, a1 = al >>> 16, b0 = bl & 0xFFFF, b1 = bl >>> 16;
        int p00 = a0 * b0, p01 = a0 * b1, p10 = a1 * b0;
        int mid = (p00 >>> 16) + (p01 & 0xFFFF) + (p10 & 0xFFFF);
        int h = a1 * b1 + (p01 >>> 16) + (p10 >>> 16) + (mid >>> 16) + al * bh + ah * bl;
        return pack((mid << 16) | (p00 & 0xFFFF), h);
    }

    static long ldiv(int al, int ah, int bl, int bh) {
        return div(al, ah, bl, bh, false);
    }

    static long lrem(int al, int ah, int bl, int bh) {
        return div(al, ah, bl, bh, true);
    }

    // signed division: quotient truncated toward zero, remainder with the
    // dividend's sign, MIN_VALUE / -1 = MIN_VALUE
    private static long div(int al, int ah, int bl, int bh, boolean rem) {
        if ((bl | bh) == 0) hwthrow(2);
        // both fit in an int (except MIN_VALUE / -1): the hardware divider
        if (ah == (al >> 31) && bh == (bl >> 31) && !(al == MIN && bl == -1)) {
            int r = rem ? al % bl : al / bl;
            return pack(r, r >> 31);
        }
        boolean na = ah < 0, nb = bh < 0;
        if (na) {
            al = -al;
            ah = ~ah + (al == 0 ? 1 : 0);
        }
        if (nb) {
            bl = -bl;
            bh = ~bh + (bl == 0 ? 1 : 0);
        }
        int rl = 0, rh = 0;
        if (bh == 0 && (bl >>> 15) == 0) {
            // divisor < 2^15: four 16-bit steps on the hardware divider
            // (remainder < 2^15, so (r << 16 | digit) stays positive)
            int q3 = (ah >>> 16) / bl, r = (ah >>> 16) % bl;
            int t = (r << 16) | (ah & 0xFFFF);
            int q2 = t / bl;
            r = t % bl;
            t = (r << 16) | (al >>> 16);
            int q1 = t / bl;
            r = t % bl;
            t = (r << 16) | (al & 0xFFFF);
            ah = (q3 << 16) | q2;
            al = (q1 << 16) | (t / bl);
            rl = t % bl;
        } else
        // restoring division on the magnitudes: (rh:rl:ah:al) shifted left
        for (int i = 0; i < 64; i++) {
            rh = (rh << 1) | (rl >>> 31);
            rl = (rl << 1) | (ah >>> 31);
            ah = (ah << 1) | (al >>> 31);
            al <<= 1;
            if (rh != bh ? (rh ^ MIN) > (bh ^ MIN) : (rl ^ MIN) >= (bl ^ MIN)) {
                rh = rh - bh - ((rl ^ MIN) < (bl ^ MIN) ? 1 : 0);
                rl -= bl;
                al |= 1;
            }
        }
        boolean neg = rem ? na : na != nb;
        if (rem) {
            al = rl;
            ah = rh;
        }
        if (neg) {
            al = -al;
            ah = ~ah + (al == 0 ? 1 : 0);
        }
        return pack(al, ah);
    }

    // ---------------------------------------------------------------- float traps
    // IEEE 754 single precision in int arithmetic (Rt itself must not use
    // float opcodes), round to nearest even, with subnormals, infinities,
    // signed zeros and NaN (results use the canonical NaN 0x7fc00000).
    // double is held as float: {float bits, 0} in its two slots, so the
    // double traps work on the low word.

    private static final int QNAN = 0x7fc00000;
    private static final int INF = 0x7f800000;

    private static boolean nan(int a) {
        return (a & 0x7FFFFFFF) > INF;
    }

    /** sign | the float bits nearest to m * 2^(e - 156), m > 0 (the low 6 bits are below the float's precision). */
    public static int fround(int sign, int e, int m) {
        while ((m >>> 30) != 0) {
            m = (m >>> 1) | (m & 1);
            e++;
        }
        while (m < (1 << 29) && e > 1) {
            m <<= 1;
            e--;
        }
        if (e < 1) {                                   // subnormal
            int s = 1 - e;
            m = s >= 31 ? (m != 0 ? 1 : 0) : (m >>> s) | ((m & ((1 << s) - 1)) != 0 ? 1 : 0);
            e = 1;
        }
        int r = m & 63;
        m >>>= 6;
        if (r > 32 || (r == 32 && (m & 1) != 0)) m++;
        if (e >= 255) return sign | INF;
        int bits = ((e - 1) << 23) + m;                // a carry moves into the exponent
        return sign | (bits >= INF ? INF : bits);
    }

    static int fadd(int a, int b) {
        int ea = (a >>> 23) & 0xFF, eb = (b >>> 23) & 0xFF;
        if (ea == 255 || eb == 255) {
            if (nan(a) || nan(b)) return QNAN;
            if (ea == 255 && eb == 255) return (a ^ b) < 0 ? QNAN : a;   // inf - inf
            return ea == 255 ? a : b;
        }
        if ((a << 1) == 0) return (b << 1) == 0 ? a & b : b;              // -0 + -0 = -0
        if ((b << 1) == 0) return a;
        if ((a & 0x7FFFFFFF) < (b & 0x7FFFFFFF)) {
            int t = a; a = b; b = t;
            t = ea; ea = eb; eb = t;
        }
        int ma = a & 0x7FFFFF, mb = b & 0x7FFFFF;
        if (ea == 0) ea = 1; else ma |= 0x800000;
        if (eb == 0) eb = 1; else mb |= 0x800000;
        ma <<= 6;
        mb <<= 6;
        int d = ea - eb;
        if (d >= 31) mb = 1;
        else if (d > 0) mb = (mb >>> d) | ((mb & ((1 << d) - 1)) != 0 ? 1 : 0);
        int m = (a ^ b) < 0 ? ma - mb : ma + mb;
        if (m == 0) return 0;                          // x - x = +0
        return fround(a & MIN, ea, m);
    }

    static int fsub(int a, int b) {
        return fadd(a, b ^ MIN);
    }

    static int fneg(int a) {
        return a ^ MIN;
    }

    // {exponent, mantissa} of a finite non-zero float, mantissa in [2^23, 2^24)
    private static int fexp(int a) {
        int e = (a >>> 23) & 0xFF;
        if (e != 0) return e;
        int m = a & 0x7FFFFF;
        e = 1;
        while (m < 0x800000) {
            m <<= 1;
            e--;
        }
        return e;
    }

    private static int fman(int a) {
        int e = (a >>> 23) & 0xFF;
        if (e != 0) return (a & 0x7FFFFF) | 0x800000;
        int m = a & 0x7FFFFF;
        while (m < 0x800000) m <<= 1;
        return m;
    }

    static int fmul(int a, int b) {
        int sign = (a ^ b) & MIN;
        if (nan(a) || nan(b)) return QNAN;
        boolean za = (a << 1) == 0, zb = (b << 1) == 0;
        if (((a >>> 23) & 0xFF) == 255 || ((b >>> 23) & 0xFF) == 255) {
            return za || zb ? QNAN : sign | INF;
        }
        if (za || zb) return sign;
        int ma = fman(a), mb = fman(b);
        // 24 x 24 -> 48 bits from 12-bit halves
        int ah = ma >>> 12, al = ma & 0xFFF, bh = mb >>> 12, bl = mb & 0xFFF;
        int mid = ah * bl + al * bh;
        int low = al * bl + ((mid & 0xFFF) << 12);
        int up = ah * bh + (mid >>> 12) + (low >>> 24);
        low &= 0xFFFFFF;
        int m = (up << 6) | (low >>> 18) | ((low & 0x3FFFF) != 0 ? 1 : 0);
        return fround(sign, fexp(a) + fexp(b) - 126, m);
    }

    static int fdiv(int a, int b) {
        int sign = (a ^ b) & MIN;
        if (nan(a) || nan(b)) return QNAN;
        boolean ia = ((a >>> 23) & 0xFF) == 255, ib = ((b >>> 23) & 0xFF) == 255;
        boolean za = (a << 1) == 0, zb = (b << 1) == 0;
        if (ia) return ib ? QNAN : sign | INF;
        if (ib) return sign;
        if (zb) return za ? QNAN : sign | INF;
        if (za) return sign;
        int r = fman(a), mb = fman(b), q = 0;
        for (int i = 0; i < 31; i++) {
            q <<= 1;
            if (r >= mb) {
                r -= mb;
                q |= 1;
            }
            r <<= 1;
        }
        return fround(sign, fexp(a) - fexp(b) + 126, q | (r != 0 ? 1 : 0));
    }

    static int frem(int a, int b) {
        if (nan(a) || nan(b) || ((a >>> 23) & 0xFF) == 255 || (b << 1) == 0) return QNAN;
        if (((b >>> 23) & 0xFF) == 255 || (a << 1) == 0) return a;
        if ((a & 0x7FFFFFFF) < (b & 0x7FFFFFFF)) return a;
        int ea = fexp(a), eb = fexp(b), r = fman(a), mb = fman(b);
        for (int e = ea; e > eb; e--) {
            if (r >= mb) r -= mb;
            r <<= 1;
        }
        if (r >= mb) r -= mb;
        if (r == 0) return a & MIN;
        return fround(a & MIN, eb, r << 6);            // exact
    }

    static int fcmpl(int a, int b) {
        return nan(a) || nan(b) ? -1 : fcmp(a, b);
    }

    static int fcmpg(int a, int b) {
        return nan(a) || nan(b) ? 1 : fcmp(a, b);
    }

    private static int fcmp(int a, int b) {
        if (((a | b) << 1) == 0) return 0;             // +0 == -0
        a ^= (a >> 31) & 0x7FFFFFFF;                   // sign-magnitude -> ordered
        b ^= (b >> 31) & 0x7FFFFFFF;
        return a < b ? -1 : a == b ? 0 : 1;
    }

    static int i2f(int i) {
        if (i == 0) return 0;
        int sign = i & MIN;
        int m = i < 0 ? -i : i;                        // MIN stays 2^31 (unsigned)
        int e = 156;
        while ((m >>> 30) != 0) {
            m = (m >>> 1) | (m & 1);
            e++;
        }
        return fround(sign, e, m);
    }

    static int f2i(int a) {
        if (nan(a)) return 0;
        int e = (a >>> 23) & 0xFF;
        if (e < 127) return 0;
        if (e >= 158) return a < 0 ? MIN : 0x7FFFFFFF;
        int m = (a & 0x7FFFFF) | 0x800000;
        int v = e >= 150 ? m << (e - 150) : m >>> (150 - e);
        return a < 0 ? -v : v;
    }

    static long f2l(int a) {
        if (nan(a)) return pack(0, 0);
        int e = (a >>> 23) & 0xFF;
        if (e < 127) return pack(0, 0);
        if (e >= 190) return a < 0 ? pack(0, MIN) : pack(-1, 0x7FFFFFFF);
        int m = (a & 0x7FFFFF) | 0x800000;
        int lo, hi;
        if (e <= 150) {
            lo = m >>> (150 - e);
            hi = 0;
        } else {
            int s = e - 150;                          // 1..39
            if (s >= 32) {
                lo = 0;
                hi = m << (s - 32);
            } else {
                lo = m << s;
                hi = m >>> (32 - s);
            }
        }
        if (a < 0) {
            lo = -lo;
            hi = ~hi + (lo == 0 ? 1 : 0);
        }
        return pack(lo, hi);
    }

    static int l2f(int lo, int hi) {
        if ((lo | hi) == 0) return 0;
        int sign = hi & MIN;
        if (hi < 0) {
            lo = -lo;
            hi = ~hi + (lo == 0 ? 1 : 0);              // MIN_VALUE stays 2^63 (unsigned)
        }
        int e = 156;
        while (hi != 0 || (lo >>> 30) != 0) {
            int st = lo & 1;
            lo = (lo >>> 1) | (hi << 31) | st;
            hi >>>= 1;
            e++;
        }
        return fround(sign, e, lo);
    }

    // double as float: the value is the low word
    static long dadd(int al, int ah, int bl, int bh) {
        return pack(fadd(al, bl), 0);
    }

    static long dsub(int al, int ah, int bl, int bh) {
        return pack(fadd(al, bl ^ MIN), 0);
    }

    static long dmul(int al, int ah, int bl, int bh) {
        return pack(fmul(al, bl), 0);
    }

    static long ddiv(int al, int ah, int bl, int bh) {
        return pack(fdiv(al, bl), 0);
    }

    static long drem(int al, int ah, int bl, int bh) {
        return pack(frem(al, bl), 0);
    }

    static long dneg(int al, int ah) {
        return pack(al ^ MIN, 0);
    }

    static int dcmpl(int al, int ah, int bl, int bh) {
        return fcmpl(al, bl);
    }

    static int dcmpg(int al, int ah, int bl, int bh) {
        return fcmpg(al, bl);
    }

    static long i2d(int i) {
        return pack(i2f(i), 0);
    }

    static long l2d(int lo, int hi) {
        return pack(l2f(lo, hi), 0);
    }

    static long f2d(int a) {
        return pack(a, 0);
    }

    static int d2i(int al, int ah) {
        return f2i(al);
    }

    static long d2l(int al, int ah) {
        return f2l(al);
    }

    static int d2f(int al, int ah) {
        return al;
    }
}
