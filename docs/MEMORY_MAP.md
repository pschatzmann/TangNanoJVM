# TangNanoJVM memory map

Addresses, table formats, register maps and resource use of the design;
the behaviour is specified in [SPEC.md](SPEC.md). Values here are the
defaults; most are top-level parameters.

## Clocks
| Clock | Frequency | Source |
|---|---|---|
| Board crystal | 27 MHz | pin 4 |
| Core / SDRAM controller | 54 MHz | rPLL: IDIV 0, FBDIV 1, ODIV 16 (VCO 864 MHz) |
| SDRAM clock | 54 MHz, 180° | rPLL CLKOUTP |
| Audio clock (`i2s_out` BCLK, not in HDMI builds) | 73.29 MHz (27 × 19 / 7) | second rPLL (`pll_audio`): IDIV 6, FBDIV 18, ODIV 8 (VCO 586 MHz) |
| Pixel clock (HDMI builds) | 25.2 MHz, serial 126 MHz | second rPLL (`hdmi_phy`): IDIV 2, FBDIV 13, ODIV 4, `CLKDIV` /5 |

## SDRAM (embedded 64 Mbit, 2M x 32)
Organisation: 4 banks x 2048 rows x 256 columns of 32-bit words.
Word address = `{row[10:0], bank[1:0], column[7:0]}` (21 bits); byte address = word address x 4.
Byte order within a word is little-endian: byte address `b` is lane `b[1:0]`
(bits `8*b[1:0] +: 8`) of word `b[22:2]`. Java `byte[]` payloads are packed
this way, and `byte_src_mux` reads class bytes from SDRAM in this order.

Controller ([rtl/sdram_ctrl.v](../rtl/sdram_ctrl.v)): closed page, auto precharge, CL 3.

| Access | Cycles at 54 MHz (measured in `tb_sdram`) |
|---|---|
| Single-word write (byte masks via DQM) | 14 per word, request to ack |
| 8-word line read (burst) | 24 per line |
| Code fetch hit in the line cache | 1 per word (`mem_bridge`) |

Layout (byte addresses):

| Range | Size | Use |
|---|---|---|
| `0x000000 - 0x000FFF` | 4 KB | reserved: words 0..31 are overwritten by the read calibration at reset |
| `0x001000 - 0x2FFFFF` | 3 MB | class area: raw class bytes, constant-pool offset tables, class/method/field records, resolved-cache words, reference bitmaps (`class_loader` CLASS_END; error 4 when full). A class takes about 2-3 times its file size here |
| `0x300000 - 0x30FFFF` | 64 KB | static field area |
| `0x310000 - 0x31FFFF` | 64 KB | GC mark stack (`Rt.collect`; on overflow the heap is rescanned) |
| `0x320000 - 0x33FFFF` | 128 KB | GC object-start bitmap (1 bit per 8-byte granule, covers the full 8 MB; lets the conservative scan tell object starts from other words) |
| `0x340000 - 0x37FFFF` | 256 KB | thread stacks: 64K slots (`STACK_WORDS`), slot a at `0x340000 + 4a`, behind the core's block-RAM stack cache |
| `0x380000 - 0x7FFFF7` | 4.5 MB | heap (8-byte granules): the core bumps a pointer up to a limit; when an object does not fit, `Rt.allocFail` takes a free block or collects. HDMI builds (`HDMI=1`): the heap ends at `0x600000` (2.5 MB) |
| `0x600000 - 0x6EFFFF` | 960 KB | HDMI builds: frame buffer 0 (640 x 480 RGB565, line L at `0x600000 + 2048 L`, left pixel in bits 15:0 of a word) |
| `0x6F0000 - 0x7DFFFF` | 960 KB | HDMI builds: frame buffer 1 |
| `0x7FFFF8 - 0x7FFFFF` | 8 B | header of the `int[]` memory view passed to `tinyjvm.Rt`: `{static slots, class count}`, length `0x200000`. Its elements start at address 0 (the address wraps), so `m[a >>> 2]` is the word at byte address a |

## mem_bridge ports
| Port | Priority | User |
|---|---|---|
| data 0 | highest | class loader |
| data 1 | | byte_src_mux reader (class bytes from a heap `byte[]`) |
| data 2 | | core data (cp entries, method entries, heap, statics) |
| code | lowest | core code fetch, one 32-byte line cache, write-through coherent |

The GC runs in Java on data port 2, like the rest of Rt.

## BSRAM budget (GW2AR-18: 46 blocks of 18 Kbit, i.e. 2 KB of data each)
| Use | Size | Blocks |
|---|---|---|
| Stack cache (`CACHE_WORDS`; the stacks are in SDRAM) | 16 KB (4K slots) | 8 |
| Boot image | in the SPI flash (default) | 0 |
| Audio FIFO (`i2s_out`, not in HDMI builds; the ring buffer is an `int[]` in SDRAM) | 2 KB (512 x 32) | 1 |
| Serial input FIFO (io 14) | 512 bytes (one per 32-bit word) | 1 |
| Keyboard/mouse event FIFO (`km_rx`) | 16 x 32 | 1 |
| Video line buffers (`video`, HDMI builds) | 2 x 2 KB (two lines of 320 words) | 2 |
| **Total, default build** (`make JVM=1`) | | **11 of 46** |
| **Total, HDMI build** (`make JVM=1 HDMI=1`) | | **12 of 46** |
| *Block-RAM boot ROM instead* (`FLASH=`) | *about 58 KB, at most 72 KB* | *1 per 2 KB used (up to 36) + the above* |

The boot image is read only once, at reset: the class loader copies the
classes into SDRAM and code runs from there. Keeping it in the SPI flash
therefore costs nothing at run time. The stacks are in SDRAM too; only
their cache is block RAM (2 blocks per 1K slots, `CACHE_WORDS`, a power of
two). The two small FIFOs use block RAM although they need only a fraction
of it: block RAM is plentiful, LUT RAM (8 LUTs per 16 x 4) is not.
34 block RAMs are free.

## Boot ROM image (`rom_src`)
`tools/pack_classes.py` writes `[u32 len][raw class bytes]...[u32 0]`, all
integers big-endian, boot class first. It strips the classes to what the
loader reads (ConstantValue, Code without its sub-attributes,
BootstrapMethods; the constant pool is unchanged), and the Makefile
compiles with `javac -g:none`; together that is about 30% smaller. `tools/make_rom.py --words` turns it
into `rom.hex` (32-bit words, byte 4w in bits 7:0) plus one `$readmemh` file
per 2 KB block (`rom.hex.b0` ... `rom.hex.b9`, `rom.hex.ba` ... `rom.hex.bv`), padded to `ROM_BYTES`
(default 72 KB). Blocks holding only padding are optimised away.

`rom_src` is a prefetching stream: the 512 x 32 blocks are addressed with
the next read address (they register it themselves), their outputs pass a
two-stage registered mux (groups of 8 blocks, then the groups), and the
bytes go into an 8-byte FIFO. A byte is valid three cycles after a seek,
then one per cycle. The block address must not come straight from a
flip-flop: nextpnr then reports hold violations (-0.12 ns) on the BSRAM
address pins and writes no bitstream.

**Block RAM rule (open-source flow on the GW2AR-18):** on the board the BSRAM
address pins AD[3:0] have no effect. Those pins carry address bits in the
1/2/4/9/18-bit modes, so only the 36-bit mode (512 x 32, address AD[13:5])
works for random access. `rom_src` and `jvm_stack` are built from explicit
512 x 32 blocks. A 32-bit array deeper than 512 is not safe: yosys maps it to
2048 x 9 blocks, which pass every simulation and fail on the board. Any new block RAM (e.g. the SPI
buffer) must be 32 bits wide and at most 512 deep per memory; after synthesis
every SPX9 cell in `jvm.json` must have `BIT_WIDTH` 36. Found with
`make ROMDUMP=1` (dumps all 72 KB as hex; compare with `ROM.BIN`).

Hold rule (nextpnr): a flip-flop wired straight to BSRAM address or
write-enable pins fails the hold check (-0.12 ns) and nextpnr writes no
bitstream. `rom_src` addresses its blocks with the next-address mux,
`i2s_out` gates its write enable (`wpend && !rst`).

## SPI flash (`flash_src`, the default boot image source)
| Offset | Content |
|---|---|
| `0x000000` | bitstream (written by `make flash`) |
| `0x100000` | boot image, the same format as `ROM.BIN` (`make flash-image PROG=...`) |

Pins 59 SCLK, 60 CS, 61 MOSI, 62 MISO. After reset `flash_src` sends ABh
(release from power-down), waits 2048 clocks, sends 03h with the address and
then streams the image at clk / (2 (FLASH_DIV + 1)), 13.5 MHz by default.

## SD card SPI (`spi_master`)
SCLK = 54 MHz / (2 x (div + 1)): reset value div = 67 (397 kHz) for card
init, div = 1 (13.5 MHz) for data. Mode 0, MSB first. Block transfers use a
512-byte buffer and exchange bytes in place (optionally sending 0xFF).

The same engine also drives `arduino.SPI` on the GPIO header (io 21-25): each
transfer selects the SD pins or the header pins together with their divider
and mode (`{LSB first, CPOL, CPHA}`; the SD card always uses mode 0, MSB
first). The header pins come from the GPIO numbers in io 21; while the
header is enabled, SCK and MOSI override the GPIO output register, and MISO
is read straight from the pin (without the synchroniser). Header SCLK goes
up to 13.5 MHz (div 1); CPHA 1 needs div >= 1 (the Java side uses >= 2).

## Video (`video`, `blitter`, HDMI builds)
`sdram_ctrl` has two more ports, served before the request port: a
page-burst read (one ACTIVATE, a READ every 8 cycles, about 271 cycles for
256 words) for the scanout and the audio ring fetch of `i2s_out` (8-32-word
bursts; an arbiter in `jvm_system` serves video first), and a burst write with a word stream for the
blitter (one WRITE per cycle). A 640-pixel line is 320 words: 256 in one
bank row and 64 in the next bank, two page bursts, about 360 of the 1715
cycles of a line. `video` fetches line y + 2 while it feeds line y + 1 from
the other of two 512 x 32 line buffers (BSRAM) into a 16-word FIFO (LUT
RAM, Gray-coded pointers) towards the 25.2 MHz pixel clock domain, where
`hdmi_out` encodes TMDS (`tmds_enc`) and `hdmi_phy` serialises it (second
rPLL at 126 MHz, `CLKDIV` /5, `OSER10`, `TLVDS_OBUF` on pins 33-40).
The mouse pointer is a 16 x 16 hardware cursor overlaid in the pixel
domain at the position kept by `km_rx`.

## Class area (written by `class_loader`)
All addresses are SDRAM byte addresses. Tables are 16-byte aligned, so a
32-byte cache line holds two cp or field entries, or one method entry.
Checked word by word by `tools/loader_ref.py` in `make sim-loader`.

Hashes are djb2a over the raw (modified UTF-8) bytes: `h = 5381; h = (h * 33) ^ byte`.
A member hash is `hash(name) ^ rotl(hash(descriptor), 16)`.

**Class table** at `0x001000`, 8 bytes per class id (max 512 classes): w0 class record
address, w1 class name hash (scanned by the resolver).

**Per class**, allocated in this order from the class-area cursor:

| Part | Size | Content |
|---|---|---|
| record | 16 words | see below |
| raw bytes | class length, padded | the `.class` file verbatim; code is fetched from here |
| cp table | 16 B x cp_count | entry 0 unused |
| interface table | 4 B per interface | cp index of the interface's Class entry |
| field table | 16 B per field | |
| reference bitmap | 4 B per 16 fields (reserved) | 1 bit per instance slot of this class |
| method table | 32 B per method | |

**Constant-pool entry** (4 words):

| Tag | w0 | w1 | w2 | w3 |
|---|---|---|---|---|
| all | `{tag[7:0], 0, address of the data after the tag}` | | | |
| 1 Utf8 | | `{0, length}` | `{first char, return char, return slots, arg slots}` (descriptor parse) | hash |
| 3 Integer, 4 Float | | value | resolved cache (0) | resolved cache (0) |
| 5 Long | | high word | low word | 0 |
| 6 Double | | high word | low word | value as float (binary32, round to nearest even) |
| 7 Class, 8 String, 16 MethodType | | index | resolved cache | resolved cache |
| 9/10/11 refs, 12 NameAndType, 17/18 (Invoke)Dynamic | | `{a, b}` | resolved cache | resolved cache |
| 15 MethodHandle | | `{kind, index}` | resolved cache | resolved cache |

The unusable entry after a Long/Double is all zero. "Resolved cache" words
start at 0 (unresolved) and are owned by the resolver.

**Field entry** (4 words): `{access, name_idx}`, `{desc_idx, ConstantValue cp index or 0}`,
`{type char, 0, slot}`, member hash. Static fields: slot = static slot index
(address `0x300000 + 4 * slot`). Instance fields: slot within this class only;
the resolver adds the superclass slot count. long/double take two slots.

**Method entry** (8 words): `{access, name_idx}`, `{desc_idx, return char, arg slots}`
(receiver not counted), code address (0: no Code attribute), `{max_stack, max_locals}`,
code length, exception-table address (first 8-byte entry, big-endian, read from
the raw bytes), `{exception entries, return slots, 0}`, member hash.

**Class record** (16 words):

| Word | Content | Word | Content |
|---|---|---|---|
| r0 | raw base | r8 | `{field count, instance slots of this class}` |
| r1 | raw length | r9 | method table |
| r2 | cp table | r10 | `{method count, <clinit> index + 1 (0: none)}` |
| r3 | `{cp count, access}` | r11 | `{static slot count, first static slot}` |
| r4 | `{this idx, super idx}` | r12 | reference bitmap |
| r5 | `{interface count, 0}` | r13 | class name hash |
| r6 | interface table | r14 | 0, filled at link time (super class id, state) |
| r7 | field table | r15 | 0, filled at link time (instance slot base) |

Linking (`Rt.resolve`, on the first Class or instance Fieldref resolution that needs
it) sums the instance slots of all superclasses into r15 and sets r14 bit 31.
A superclass that is not loaded (`java/lang/Object`) ends the chain.

## Logic budget (GW2AR-18: 20736 LUT4)
Synthesis uses `synth_gowin -nowidelut`: without it yosys adds a
pass-through LUT1 for every wide-mux input (thousands of LUTs in this
design). The figures are nextpnr's after place and route. Its LUT4 count
includes the ALU cells and 8 LUTs per RAM16SDP4 (LUT RAM), because both
occupy LUT positions.

| Build | LUT4 | of which ALU | DFF | BSRAM | rPLL | Fmax (target 54 MHz) |
|---|---|---|---|---|---|---|
| `make JVM=1` | 16.2K (78 %) | 3.7K | 5.7K | 11 | 2 | 67-93 MHz |
| `make JVM=1 HDMI=1` | 17.7K (86 %) | 4.4K | 5.9K | 12 | 2 | 63-81 MHz |

The HDMI build is about the most nextpnr places on this device: designs
of 18.0K LUT4 and more fail placement with every seed. That is why HDMI
builds leave out the I2S engine and the LED PWM. Both builds share these
area savings:

- the UART and keyboard FIFOs are in block RAM;
- the SDRAM read calibration compares its capture registers directly;
- the tick timer counts down;
- `hdmi_out` keeps its ranges in flags instead of comparators.

The Fmax range depends on the seed. nextpnr's router sometimes leaves one
connection unrouted at this size: try another `SEED` (the Makefile default
is the one that worked last).

## Thread stacks (SDRAM, cached in `jvm_stack` BSRAM)
32-bit slots, 64K of them (`STACK_WORDS`, the most the 16-bit fields of the
frame record can address) = 256 KB of SDRAM at `0x340000`. The core reaches
them through a 4K-slot cache (`CACHE_WORDS`, 8 BSRAM): direct mapped, 32-slot
lines, slot a at cache address a mod 4096; two copies of the tag RAM
(16 x RAM16SDP4, asynchronous read) give the tags of both slots of a pair in
the cycle of the access. A miss in `S_RD`/`S_WR` (nothing is written before
the check) writes the old line back (always, there are no dirty bits) and
fills the new one through the core's data port, then retries the access:
about 32 x 2 single-word SDRAM accesses, 1-1.5k cycles. Calls and returns
within 4K slots of each other, and short thread switches, do not miss; deep
recursion misses once per 32 slots in each direction. At reset every line
holds tag 0 (slots 0-4095).

The stacks are shared by all threads: the main thread keeps the lower half
(32K slots), every other thread gets a region of the upper half, from slot
32K + 1K, when it starts (`Rt.startThread`, first fit). The size is
`Rt.DEF_STACK` = 2304 slots, or the `stackSize` of
the four-argument `Thread` constructor (bytes, rounded up to 256 words, at
least 512 words); at most `Rt.MAX_THREADS` = 32 threads, main included.
The 1K offset and the odd default size put the stack bottoms of the main
thread and the next threads on different cache lines: regions 4K slots
apart would share lines and evict each other at every thread switch.
A region is free again when its thread has ended. The core checks pushes
against `stk_lim`, which Rt sets on every switch (native 12, bit 2), and
stops with panic 3 above it. Two banks (even/odd slots) of
single-port BSRAM in the cache, each made of 512 x 32 blocks (4 per bank), so the core reads or writes two consecutive slots
per cycle. One frame:

| Slots | Content |
|---|---|
| `lb ..` | locals (`max_locals`, arguments first) |
| `fr+0` | `{caller class id[8:0], return pc[22:0]}` (return pc 0 = bottom frame: halt) |
| `fr+1` | `{caller lb[15:0], caller fr[15:0]}` |
| `fr+2` | caller method entry address |
| `fr+3` | caller cp table address |
| `fr+4 ..` | operand stack (`max_stack`), `sp` = next free slot |

`fr = lb + max_locals`. An invoke turns the caller's argument slots into the
callee's first locals (`lb = sp - arg slots`); a return writes the result at
the callee's `lb`. Long/double take two slots, low word first; a double is
stored as a float in the low slot.

## Resolved cache (cp entry w2/w3, written by `tinyjvm.Rt`)
w2 = 0 means unresolved. The core then calls `Rt.resolve(mem, entry, cp)` and
executes the instruction again.

| Tag | w2 | w3 |
|---|---|---|
| 7 Class | `{1, 0, class id[8:0], instance slots incl. superclasses[15:0]}` | class record address |
| 8 String | the `java.lang.String` object (created by `Rt.resolve` on the first `ldc`) | unused |
| 9 Fieldref | `{static, wide (J/D), 0, address[22:0]}`: static = absolute address of the static slot, instance = byte offset in the object (header included) | class id of the declaring class |
| 10 Methodref, 11 InterfaceMethodref | `{class id[8:0], method entry address[22:0]}`; all ones for a native | native: `{native id[8:0], 0}`; else `{receiver class id[8:0] (1FF: any array), callee cp table address[22:0]}` |

For `invokevirtual`/`invokeinterface` the entry is a monomorphic inline
cache. It is valid when the receiver's class id (from its header) equals w3[31:23];
class 0 (`tinyjvm.Rt`, never instantiated) means "no receiver class yet". On a
miss the core calls `Rt.dispatch(mem, entry, cp, receiver)`, which looks the
method up for the receiver's class (superclass chain, then interface default
methods), rewrites w2/w3 and lets the instruction run again. Natives are
cached for any receiver. `invokestatic`/`invokespecial` ignore w3[31:23].

## Heap objects
Allocated from `0x380000` by the core (bump pointer up to a limit), 8-byte
granules, zeroed on allocation. When an object does not fit below the limit
the core calls `Rt.allocFail`, which reuses a free block (first fit) or runs
the mark/sweep collector and sets a new pointer and limit. A free block has
h0 = `0x40000000 | granules` and h1 = next free block. A reference is the byte address of the header; null is 0.

| Word | Content |
|---|---|
| h0 | `{mark (GC only), array, reference array, log2 element size[1:0], class id[8:0], size in granules[17:0]}`; `newarray`: class id = atype, `anewarray`: 1FF (element class not recorded yet) |
| h1 | array length; plain objects: reserved for the monitor |
| from +8 | fields (slot i at +8+4i, long/double in two slots) or array elements |

Array elements: boolean/byte 1 byte, char/short 2, int/float/reference 4,
long 8, double 4 (held as float). The core caches the last array's length,
so loops over one array read the header only once.

## Native ID table
Natives are matched by (class name hash, member hash) in `Rt.resolve` and
`Rt.dispatch`. `tools/natives.py` holds the table, writes it into Rt.java and
generates `rtl/natives.vh` (the ids, plus the Rt method indices and opcode
trap table the core uses).

| Id | Class | Method |
|---|---|---|
| 1 | `tinyjvm/Uart`, `tinyjvm/Rt` | `write(I)V`, `putc(I)V`: one byte to the console UART |
| 2 | `java/lang/Object` | `<init>()V`: no-op, so constructors work without an Object class in the ROM |
| 3 | `tinyjvm/Rt` | `pack(II)J`, `addr(Ljava/lang/Object;)I`: no-ops (the two ints on the stack become a long; a reference becomes an int) |
| 4 | `tinyjvm/Rt` | `panic(I)V`: halt with a panic code |
| 5 | `tinyjvm/Rt` | `invoke(II)V`, `invoke1(Ljava/lang/Object;II)V`: call method entry (w2, w3) with the arguments below them |
| 6 | `tinyjvm/Rt` | `mem()[I`: the int[] memory view |
| 7 | `tinyjvm/Rt` | `frame()I`: frame pointer of the calling method |
| 8, 9 | `tinyjvm/Rt` | `stk(I)I`, `stkw(II)V`: read / write a thread-stack slot |
| 10 | `tinyjvm/Rt` | `resume(IIII)V`: continue at {cls, pc} in frame {lb, fr} with method entry and cp table, operand stack = the one slot at fr+4 (exception handlers) |
| 11 | `tinyjvm/Io`, `tinyjvm/Rt` | `io(II)I`: one I/O bus transaction (address, value) -> answer, see below |
| 12 | `tinyjvm/Rt` | `heap(II)I`: read or write (op bit 1) the allocation pointer, the heap limit (bit 0) or the stack limit (bit 2); returns the old value |
| 3 | `java/lang/Float`, `java/lang/Double` | `floatToRawIntBits(F)I`, `intBitsToFloat(I)F`, `Double.raw(D)J`, `Double.fromRaw(J)D`: no-ops (a float is its bits; a double is `{float bits, 0}`) |

## I/O bus (`tinyjvm.Io`, decoded in `jvm_system`)
The core holds `io_req` with `io_addr`/`io_wdata` until the device acks
with `io_rdata`; slow devices (SPI, class loader) simply ack later. New
devices (LEDs, timers, audio) get new addresses, not new natives.

| Address | Device | Value | Answer |
|---|---|---|---|
| 0 | SPI | byte to send | received byte |
| 1 | SPI | - | 4 bytes read (sending 0xFF), little-endian: first byte in bits 7:0, so an `int[]` holds them in memory order |
| 2 | SPI chip select | 1 selected, 0 deselected | 0 |
| 3 | SPI clock divider | SCLK = clk / (2 (div + 1)) | 0 |
| 4 | microsecond counter | - | 32-bit count since reset |
| 5 | class loader | byte address of a class file | 0 |
| 6 | class loader | length: load one class from memory (byte_src_mux, `start_one`) | `{error[19:16], class id[15:0]}` |
| 7 | timer tick | period in microseconds (0 = off); each period the core calls `Rt.tick` at the next instruction fetch | 0 |
| 8 | user LEDs | `value[5:0]`, 1 = on: sets the PWM duty of each LED to 255 or 0 (after the first write the LEDs stop showing the boot status) | old on/off bits (duty != 0) |
| 9 | buttons | - | `{S2, S1}`, 1 = pressed |
| 10 | audio control (`i2s_out`) | `{mono, enable}`; enable 0 stops BCLK, empties the FIFO and turns the amplifier off. HDMI builds have no engine: 12 answers 0 and 13 always 512 (the samples are dropped) | audio clock in Hz (73285714) |
| 11 | audio rate | BCLK half period n in audio clock cycles (8 bits, 0 = stop): rate = audio clock / (128 n); set only while disabled | 0 |
| 12 | audio level | - | words queued: ring (write index - read index) plus FIFO |
| 13 | audio ring write index | 16-bit free-running index after the last word written. Ring words: stereo `{right[31:16], left[15:0]}`, mono two samples (bits 15:0 first); the engine fetches whole 8-word groups | the read index (words fetched); HDMI builds: the value written |
| 14 | serial input (console UART, 512-byte FIFO) | - | next byte, or -1 if none |
| 15 | serial input | - | bytes waiting (0..512; more are dropped) |
| 16 | LED PWM | `{led[10:8], duty[7:0]}`, 255 = always on (about 211 kHz); HDMI builds: on for any duty but 0 (answer 0 or 255) | old duty |
| 17 | GPIO direction (header GPIO 0-15) | `{mask[31:16], bits[15:0]}`: the bits under the mask are set (1 = output) | old register |
| 18 | GPIO output | `{mask[31:16], bits[15:0]}` like 17 | old register |
| 19 | GPIO input | - | the 16 pin levels (2-FF synchronised; pulled up when not driven) |
| 20 | SPI write 4 | four bytes, bits 7:0 first (SD sector writes) | the 4 bytes received (first in 7:0) |
| 21 | header SPI configuration | `{div[23:16], LSB first[14], CPOL[13], CPHA[12], miso[11:8], mosi[7:4], sck[3:0]}`: GPIO numbers of the three pins, SCLK = clk / (2 (div + 1)) | 0 |
| 22 | header SPI enable | `value[0]` = 1: SCK and MOSI drive their header pins (idle level, overriding io 17/18) | old enable |
| 23 | header SPI | byte to send (like 0) | received byte |
| 24 | header SPI | - (like 1) | 4 bytes read (sending 0xFF) |
| 25 | header SPI write 4 | four bytes (like 20) | the 4 bytes received |
| 26 | keyboard/mouse (CH9350, `km_rx`) | `{enable[8], RX pin[3:0]}` (GPIO number) | old value |
| 27 | keyboard/mouse event | - | next FIFO word, 0 if none: keyboard `{01, modifiers, key1, key2}` then `{key3..key6}`, mouse `{02, buttons, wheel, 00}` |
| 28 | mouse | - | `{buttons[30:28], y[27:16], x[11:0]}` |
| 29 | mouse warp | `{y[27:16], x[11:0]}` | 0 |
| 30 | mouse limits | `{ymax[27:16], xmax[11:0]}` (reset 639 x 479) | 0 |
| 31 | video (HDMI builds) | `{cursor[1], enable[0]}` | frames shown (16 bits) |
| 32 | video front buffer | byte address, taken before line 0 of the next frame | 0 |
| 33-41 | blitter (`rtl/blitter.v`) | 33 target buffer (byte address), 34 clip origin `{y, x}`, 35 clip end (exclusive), 36 colour (RGB565), 37 AA colours `{c2, c1}`, 38 position `{y, x}` (signed 12 bit), 39 FILL `{h, w}`, 40 GLYPH width (1..32), 41 ROW (16 pixels, 2 bits each); every write waits while the blitter draws | 0 |
| 42 | blitter busy | - | 1 while drawing |
| 43 | audio ring | byte address of element 0 of the ring (128-byte aligned) \| log2 of the size in words (5..15, bits 3:0) | 0 |
| 44 | audio underruns | bit 0 = 1: clear (counting restarts at the next frame with data) | frames played as silence since the first frame with data (16 bits, saturating) |
