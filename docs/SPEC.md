# TangNanoJVM specification

TangNanoJVM is a Java virtual machine whose bytecode engine is Verilog on
the Tang Nano 20K: a Gowin GW2AR-18 FPGA with a 27 MHz crystal and 8 MB of
embedded SDRAM. It runs plain `.class` files compiled with
`javac --release 8`. Opcode semantics, slot conventions and the class
library follow TinyJVM (`TinyJVM/src/tinyjvm/detail/Interpreter.h`,
`ClassParser.h`, `Types.h`, `lib/java`), a header-only C++ JVM for
microcontrollers.

This document is the specification: the design rules, what runs where,
and how each subsystem behaves. The exact table formats, addresses and
register bits are in [MEMORY_MAP.md](MEMORY_MAP.md). The supported Java
for program authors is in [FEATURES.md](FEATURES.md), and an overview is
in [ARCHITECTURE.md](ARCHITECTURE.md).

## Contents

- [Design rules](#design-rules)
- [Hardware / Java split](#hardware--java-split)
- [Bytecode coverage](#bytecode-coverage)
- [Core and memory model](#core-and-memory-model)
- [Class loading and boot](#class-loading-and-boot)
- [Runtime in Java](#runtime-in-java)
- [I/O bus and devices](#io-bus-and-devices)
- [Audio output (I2S)](#audio-output-i2s)
- [HDMI graphics and the Material GUI](#hdmi-graphics-and-the-material-gui)
- [Keyboard and mouse (CH9350)](#keyboard-and-mouse-ch9350)
- [Build variants](#build-variants)
- [Source layout](#source-layout)
- [Verification](#verification)
- [Limitations](#limitations)
- [Possible extensions](#possible-extensions)

## Design rules

- **The bytecode engine is hardware.** There is no soft CPU: `jvm_core.v`
  fetches, decodes and executes bytecode.
- **Raw class files.** A hardware loader parses standard `.class` files,
  from the SPI flash, an optional block-RAM ROM, or a Java byte array
  (classes read from the SD card). No ahead-of-time conversion is needed,
  apart from removing debug attributes and desugaring lambdas when the
  classes are packed.
- **Small hardware, the rest in Java.** The hardware does only the hot
  path. Everything that is not on it is Java in `tinyjvm.Rt`
  (`java/lib/tinyjvm/Rt.java`), which runs on the engine itself. This
  includes resolution, exceptions, long and float arithmetic, the garbage
  collector and the thread scheduler. The FPGA has 20.7K LUT4, and the
  design uses 78 % of them (86 % with HDMI).
- **Devices are raw.** The hardware gives an SPI master, a UART, timers,
  GPIO, I2S, video and a keyboard receiver on one I/O bus. Protocols such
  as SD in SPI mode, FAT32, I2C and HID key mapping are Java.
- **SDRAM for everything large.** Classes, statics, heap, thread stacks
  and frame buffers live in SDRAM. Block RAM is used only for caches,
  FIFOs and line buffers.
- **Open-source toolchain only:** yosys, nextpnr-himbaechel, apycula,
  openFPGALoader and iverilog. Every block RAM is an explicit 512 x 32
  single-port instance, because of the toolchain limits described in
  [ARCHITECTURE.md](ARCHITECTURE.md#fpga-notes).

## Hardware / Java split

The hardware runs the hot path: fetch and decode, int arithmetic, locals
and stack, branches, field and array access, allocation, the four invokes
with their caches, returns, and a few natives. Everything else is Java in
`tinyjvm.Rt`. Rt is packed into every image as class 0.

| Feature | Where |
|---|---|
| boot: clear statics, run `<clinit>`s, find and call `main` | `Rt.start`, the bottom frame; the core halts when it returns. Rt's own `<clinit>` runs first, because its statics are used by every other initialiser. The other classes follow in reverse load order |
| cp resolution (Class, Fieldref, Methodref, InterfaceMethodref), linking, native table | `Rt.resolve`, called on an unresolved cp cache entry. The instruction runs again afterwards |
| `invokevirtual`, `invokeinterface` | hardware, with a monomorphic inline cache in the cp entry, valid for one receiver class. `Rt.dispatch` handles a miss |
| long arithmetic (`ladd` ... `lcmp`, `lmul`/`ldiv`/`lrem`), `checkcast`, `instanceof` | trap methods in Rt. An opcode in the core's trap table becomes a call of an Rt method: the stack operands become arguments, opcodes with operand bytes also pass (mem, operand bytes, cp table), and the result is pushed. `muldiv.v` is 32-bit only |
| exceptions | `athrow` is a trap. `Rt.athrow` walks the frame records (natives `frame`, `stk`), matches the exception tables and continues at the handler (`stkw` + `resume`). Division by zero, null pointer, array bounds and negative size call `Rt.hwthrow`, which throws the exception if its class is loaded and panics otherwise. An uncaught exception prints `Exception in thread "main" <toString>` and halts with panic 13 |
| `tableswitch`, `lookupswitch` | traps. Rt reads the operands from the code and jumps by rewriting the return pc in its frame record |
| `monitorenter`, `monitorexit`, `synchronized` methods | traps. `Rt.monitorEnter`/`monitorExit` keep a monitor table `{object, owner thread, count}`, and a contended enter parks the thread. Synchronized methods are rewritten when classes are packed (`pack_classes.sync_code`, also for the SD pack): monitorenter on entry, monitorexit before each return, and a catch-all handler that releases and rethrows, as javac does for a `synchronized` block. Instance methods lock `this`, static ones a String constant `"<lock>"` added to the class's constant pool |
| stack overflow, heap exhausted | the core keeps the last 128 words of a thread's stack region in reserve. The first overflow opens them and calls `Rt.hwthrow(3)`, which throws `StackOverflowError`. The next `resume` (a handler runs) or a new limit closes them; a second overflow on the reserve is panic 3. `Rt.allocFail` throws `OutOfMemoryError("Java heap space")` when a collection does not free enough. It moves the caller's return pc into the `new`, so handlers there match. Panic 8 happens only if even that object does not fit |
| allocation when the heap is full | the core allocates by bumping a pointer up to a limit (`heap_lim`). When the object does not fit, it calls `Rt.allocFail(granules)` and runs `new` again. Rt reuses a free block (first fit) or runs the mark/sweep collector, then sets a new pointer and limit (native `Rt.heap`) |
| float and double: arithmetic, compares, conversions | traps into a soft-float library in Rt (`fadd` ... `l2f`), written in int-only Java with round to nearest even. A double is a float in the first of its two slots. `Float.floatToRawIntBits`/`intBitsToFloat` are no-op natives |
| `multianewarray` | trap. The core picks `Rt.multianewarray2/3/4` by the dimension count (2-4; any other count is panic 1) |
| green threads | the I/O timer raises a tick, and at the next instruction fetch the core calls `Rt.tick`. Rt saves the frame of the current thread, picks the next runnable one round robin and resumes it (`resume`). Each thread has a region of the stack, and the core checks the stack limit set by Rt (native `Rt.heap`, bit 2) |
| `ldc` of a String | the hardware reads the cp entry's w2. If it is 0, `Rt.resolve` builds the String from the Utf8 bytes, stores the reference there, and the `ldc` runs again |
| `ldc` of a Class (`Foo.class`), `getClass()`, enums | the core calls `Rt.ldcClass(mem, entry, cp)` and pushes the result. `Rt.classObject(id)` creates and caches one `java.lang.Class` per class id (arrays: -1 - atype), without running a constructor. `Class` (name, superclass, isInstance) and `Enum` (constants register themselves for `valueOf`/`getEnumConstants`) are Java |
| lambdas, method references | no `invokedynamic` at run time. `tools/lambdas.py` rewrites the class files before packing: each `LambdaMetafactory` call site becomes `invokestatic Outer$$Lambda$N.create(captures)` plus 2 `nop`s, so no offsets move. The generated class holds the captures and implements the interface method, with argument adaptation and altMetafactory bridges. Private instance targets get a static bridge in the outer class |
| files and serial input | `java.io.File`/`FileInputStream`/`FileOutputStream` on `tinyjvm.sd.Volume` (the FAT32 volume Boot mounted, or one mounted on first use; card accesses hold `Rt.lock`). `System.in` is `tinyjvm.SerialIn` on I/O addresses 14/15 |
| GPIO, I2C, SPI | GPIO registers on I/O addresses 17-19 (masked writes, so threads need no lock). `arduino.Wire` bit-bangs I2C in Java. `arduino.SPI` uses the SPI engine on header pins (I/O 21-25) |
| `System.arraycopy`, `Object.hashCode`, `Object.clone`, class names | Java on the memory view (`Rt.arraycopy`, `Rt.addr`, `Rt.clone`, `Rt.className`) |
| natives for devices | one native, `Io.io(addr, value)`, on an I/O bus decoded in `jvm_system` |
| loading classes at run time | `Rt.define` (the hardware loader on a heap array, then statics, supertypes and `<clinit>`). `Rt.resolve` loads a missing class through `Rt.ClassSource`, which `java/boot/Boot.java` implements on the SD card |

### Mechanics

- The core calls Rt methods by their method-table index. `tools/natives.py`
  compiles Rt.java and writes the indices and the opcode trap table into
  `rtl/natives.vh`. It also writes the native table (class hash, member
  hash → id) into Rt.java.
- Rt reads and writes memory through an `int[]` view of all 8 MB: a fake
  array at `0x7FFFF8` whose elements start at address 0, so `m[a >>> 2]`
  is the word at byte address a. Its header word carries the loader
  results (`{static slots, class count}`).
- Natives used by Rt:
  - `pack(II)J`: no-op, two ints become a long;
  - `panic(I)V`;
  - `invoke(II)V` / `invoke1(Ljava/lang/Object;II)V`: call a method entry;
  - `mem()[I`;
  - `frame()I`: its own frame pointer;
  - `stk(I)I` / `stkw(II)V`: read and write stack slots;
  - `resume(IIII)V`: continue in another frame;
  - `heap(II)I`: allocation pointer, heap limit and stack limit.
- Upcalls are ordinary invokes, so they nest. `Rt.resolve` must not need
  resolution itself on the path that resolves calls to natives and to Rt's
  own static methods.
- A panic raised by Rt reports the Rt call site as op/pc. When it cannot
  throw, `Rt.hwthrow` prints a backtrace of method entries before
  panicking.
- The thread switch in `Rt.run` executes on the old thread's stack until
  `resume`. So it sets the new stack limit last and, after that, calls
  only natives that are already resolved (the first call of a native
  resolves it with an upcall, which needs a frame).

## Bytecode coverage

The opcode numbers and semantics follow the TinyJVM `Interpreter.h` switch.

- **In hardware:** constants (`ldc`/`ldc_w`/`ldc2_w` of int, float, long
  and double), locals (including `wide`), stack ops, int arithmetic,
  shifts and logic, `iinc`, conversions `i2l`, `l2i`, `i2b`, `i2c`, `i2s`,
  all conditional branches, `goto`, `goto_w`, `new`, `newarray`,
  `anewarray`, `arraylength`, array loads and stores of every element
  width, `getfield`, `putfield`, `getstatic`, `putstatic`, the four
  invokes, the returns, and natives.
- **Rt traps:** long arithmetic and `lcmp`; float and double arithmetic,
  compares and conversions; `checkcast`, `instanceof`, `athrow`,
  `tableswitch`, `lookupswitch`, `monitorenter`, `monitorexit`,
  `multianewarray` (2-4 dimensions); `ldc` of String and Class constants.
- **Rewritten when packing:** `invokedynamic` for lambdas and method
  references, and `synchronized` methods.
- **Not supported:** other `invokedynamic` uses (Java 9+ string
  concatenation is avoided by `--release 8`), `jsr`/`ret`, and true 64-bit
  double precision. Any unsupported opcode halts with a panic report on
  the UART (`!PANIC c op hh pc hhhhhh`, codes in `rtl/jvm_console.v`).
- **Deviations:** `<clinit>`s run eagerly when a class is defined (at boot
  for the image, in reverse load order with the library first), not on
  first use. `checkcast` and `instanceof` do not check array element
  types.

## Core and memory model

- **Clock:** 54 MHz from an rPLL (27 MHz × 2). The SDRAM runs on the same
  clock.
- **Slots:** 32 bits. A long takes two slots, low word first, as `Slot` in
  TinyJVM's `Types.h`. A double takes two slots, and the value is a float
  in the first one.
- **Thread stacks:** 64K slots (256 KB) in SDRAM, cached in `jvm_stack`:
  4K slots in 8 block RAMs, direct mapped, 32-slot lines, written back on
  eviction, two slots per cycle. A miss costs about 1-1.5k cycles. A stack
  holds operands, locals and frame records (method, pc, locals base, saved
  sp). The main thread has the lower 32K slots. The other threads get
  regions in the upper half, from slot 32K + 1K, so their stack bottoms fall
  on different cache lines. `STACK_WORDS` and `CACHE_WORDS` are top-level
  parameters.
- **Code fetch** goes through a one-line (32-byte) read cache in
  `mem_bridge`.
- **Heap objects** in SDRAM have the header
  `{class_id, size, flags/mark, length, monitor}`, followed by slots.
  Arrays store packed elements. The granule is 8 bytes.
- **SDRAM layout:** class area, statics, heap and, in HDMI builds, the two
  frame buffers; see [MEMORY_MAP.md](MEMORY_MAP.md#sdram-embedded-64-mbit-2m-x-32).
  The heap ends at `0x7FFFF8` (about 4.5 MB), or at `0x600000` in HDMI
  builds (about 2.5 MB).
- **SDRAM controller:** 2M x 32, 8-word burst reads, masked word writes,
  and page-burst reads and writes for video and the blitter. The read data
  is captured with a per-bit calibration at reset. The calibration is
  required: a fixed capture point works in simulation but not on the
  board.
- **Multiply and divide:** `muldiv.v` is an iterative 32-bit unit for
  `imul`, `idiv` and `irem` with Java semantics.
- **Lookup by hash:** classes are found by their name hash, and methods and
  fields by the member hash of name and descriptor (32-bit djb2a each). The
  resolver never compares Utf8 strings. Two names with the same hash would
  bind the wrong class or member. This limit was accepted to keep the
  resolver small.

## Class loading and boot

### Hardware class loader

`class_loader.v` reads each class once from a byte stream (`byte_src_mux`:
the boot image, or a class in memory given by I/O addresses 5/6). It
writes the raw bytes to the class area in SDRAM and builds these index
tables:

- a constant-pool offset table (`cp_index → byte offset`; the sizes follow
  from the tags) with a resolved-cache word per entry (0 = unresolved);
- a per-class record: this/super/interface indices, field table and method
  table pointers, instance-slot count, static-slot base;
- a method table: name and descriptor hashes, flags, `Code` offset,
  max_stack, max_locals, code_len, exception-table offset, and the
  argument slot count computed from the descriptor;
- a field table with slot offsets.

It handles constant-pool tags 1, 3-12. Tags 15-20 (MethodHandle,
MethodType, Dynamic, InvokeDynamic, Module, Package) are recorded but
never resolved. Any other tag is a ClassFormatError. Unknown attributes
are skipped by their length. Superclass linking (instance layout with the
superclass slots first) is done by `Rt`, because classes on the SD card
can arrive before their superclass. The table layout is in
[MEMORY_MAP.md](MEMORY_MAP.md#class-area-written-by-class_loader).

### Boot image

`tools/pack_classes.py` packs the classes as `[u32 len][class bytes]...`,
with Rt first. It compiles with `-g:none`, strips unneeded attributes,
desugars lambdas, rewrites `synchronized` methods, and prunes the
library:

- `--lib` keeps only the library classes a program reaches (by use plus
  their supertypes), and only their reachable methods. Those are the
  methods named by an `invoke*` in kept code (matched by name and
  descriptor, so overrides survive), plus `<init>`, `<clinit>`, abstract
  and native methods. The program's own classes stay complete.
- `--whole` keeps the chosen classes complete. The Boot image needs this,
  because classes loaded from the card call library methods the image
  never used.
- `--keep` turns pruning off.

The image source is:

- **SPI flash (the default):** `rtl/flash_src.v` streams the image from
  the on-board SPI NOR flash at `0x100000` with one 03h read after reset.
  `make flash-image PROG=...` writes it. The bitstream does not depend on
  the program, and the image is limited only by the class area (about
  1 MB of classes).
- **Block-RAM ROM** (`make JVM=1 FLASH=`): `rom_src.v`, initialised in the
  bitstream, up to 72 KB (36 block RAMs; blocks holding only padding are
  optimised away).

Loading the 66 KB Boot image takes about 0.4 M cycles (7 ms).

### SD card boot

When the image's main class is `Boot` (`make JVM=1 PROG=java/boot/Boot.java`
or the default card image):

1. `Boot` initialises the card with `tinyjvm.sd.SdCard` (SD in SPI mode:
   CMD0/CMD8/ACMD41/CMD58, CMD17/CMD24, CRC off, SDHC and SDSC
   addressing). It mounts the first FAT32 partition with `Fat32`
   (MBR/BPB, FAT chains, long file names) and reads the main class name
   from `/BOOT.CFG`.
2. Classes come from `/CLASSES.PAK`, written by `make card APP=...`
   (`tools/make_boot_card.py`). The pack has an index of
   `{name hash, first sector, length}` and the stripped classes, each
   starting on a sector, so a class costs one index search and a few
   sector reads. Plain `/classes/<binary name>.class` files work too, but
   scanning the long names of a large FAT directory in Java takes about
   30k cycles per entry.
3. Lazy loading: when `Rt.resolve` cannot find a class, it asks the
   `Rt.ClassSource` (`Boot.find`), defines the class and its supertypes
   (eagerly, so hash lookups, `instanceof` and dispatch stay correct), runs
   `<clinit>`, and continues.
4. `Boot` then calls the program's `main`, or `setup`/`loop` if present
   (Arduino style).

Without an SD card, the image's own classes run directly. The same FAT32
API serves program files.

## Runtime in Java

### Garbage collector

Mark and sweep in `Rt`, the same strategy as TinyJVM `Heap.h`: non-moving,
with conservative root scanning.

- **Trigger:** an allocation that does not fit, or `System.gc()`. It stops
  the world: the collector runs as an ordinary upcall on the allocating
  thread, and the other threads are parked at instruction boundaries.
- **Roots:** every live thread's stack, scanned conservatively; the
  statics; the String constants held in resolved-cache words; and Rt's
  thread and monitor tables.
- **Mark:** an explicit mark stack. When it overflows, the heap is
  rescanned for marked objects with unmarked children until none remain.
  Objects are scanned conservatively, reference arrays precisely, and
  primitive arrays not at all.
- **Sweep:** a linear walk of the heap by block size. Unmarked blocks are
  freed, adjacent free blocks are coalesced into a first-fit free list
  that splits on allocation, and the marks are cleared in the same pass.
- A conservative scan can keep garbage alive when an integer looks like a
  pointer; TinyJVM accepts the same trade-off. Pauses grow with the heap,
  because the sweep walks all of it.

### Green threads

These mirror TinyJVM `detail/Threads.h`.

- Up to `Rt.MAX_THREADS` (32) threads, main included. Each thread has a
  stack region and a record with its state
  (ready/running/sleeping/blocked/waiting/joining/dead), saved frame,
  wake-up time, pending exception and wait target.
- **Stacks:** main has the lower 32K slots. Every other thread gets 2304
  slots by default, or the `stackSize` of
  `Thread(group, target, name, stackSize)` (rounded up to 256 slots, at
  least 512). The region is allocated at `start()` from the upper half and
  freed when the thread ends.
- **Scheduling:** the timer tick (I/O address 7, 5 ms) makes the core call
  `Rt.tick` at the next instruction fetch. It switches round robin at
  instruction boundaries, without copying stacks.
- **API:** `Thread` (`start`, `run`, `join`, `sleep`, `yield`,
  `currentThread`, `isAlive`, `setDaemon`, `interrupt`), `Runnable`,
  `Object.wait/notify/notifyAll`, `synchronized`. `Thread.sleep` and
  `Arduino.delay` yield the CPU to other threads.
- **Exit:** when `main` returns, Rt waits until no non-daemon thread is
  alive, and then the engine halts.

### Floats and doubles

A soft-float library in Rt implements IEEE-754 single precision: add,
subtract, multiply, divide, remainder, compares and all conversions, with
round to nearest even, NaN, infinities, denormals and Java's saturating
`f2i`/`f2l`. It was checked on the host against the JDK on 30 million
operand pairs, and `Float.toString`/`parseFloat` on 200k values.

`double` is a float stored in the first of its two slots. `ldc2_w`
constants are rounded from binary64 to binary32, and `double[]` has 4-byte
elements. `Double.toString` prints float precision, while
`Double.doubleToLongBits` returns real IEEE double bits.

### Strings and the class library

`java.lang.String` is a heap object holding a `char[]`. String constants
are built by `Rt.resolve` from the Utf8 bytes (a single pass over the
modified UTF-8) once per cp entry. There is no intern table across
classes, so `==` on literals holds within a class. `javac --release 8`
lowers `+` to `StringBuilder` chains.

`java/lib` provides `java.lang` (`Object`, `String`, `StringBuilder`, the
boxes, `Math` including the transcendental functions, `System`,
`String.format`, `Class`, `Enum`, `Thread`, the common exceptions),
`java.io` (`PrintStream`, files, `System.in`), `java.util` (the Apache
Harmony collections from TinyJVM, patched to avoid float math and
serialization, with compact `Arrays` and `Collections`),
`java.util.function`, `javax.sound.sampled`, `arduino.*` and `tinyjvm.*`.
The full library is about 1.6 MB of class files, so most of it is loaded
from the SD card. The list is in [FEATURES.md](FEATURES.md).

## I/O bus and devices

The core reaches all devices through one native, `tinyjvm.Io.io(addr,
value)`. It holds `io_req` with the address and value until the device
acknowledges with its answer, so slow devices (SPI, class loader) simply
acknowledge later. New devices get new addresses, not new natives. The
address map (0-44) is in [MEMORY_MAP.md](MEMORY_MAP.md#io-bus-tinyjvmio-decoded-in-jvm_system).

| Device | Addresses | Behaviour |
|---|---|---|
| SD card SPI | 0-3, 20 | mode 0, clock divider (400 kHz for init, up to 13.5 MHz), chip select, 1-byte and 4-byte transfers |
| microsecond counter | 4 | 32-bit, since reset; `millis`, `micros`, `System.nanoTime` |
| class loader | 5, 6 | loads one class from memory, returns `{error, class id}` |
| timer tick | 7 | period in microseconds, drives the thread switch |
| LEDs | 8, 16 | the six on-board LEDs with 8-bit PWM (about 211 kHz). They show the boot status until a program writes them |
| buttons | 9 | S1, S2 |
| audio | 10-13, 43, 44 | I2S engine with an SDRAM ring buffer, see below |
| console input | 14, 15 | 512-byte receive FIFO in block RAM |
| header GPIO | 17-19 | 16 pins (Arduino pins 8-23), masked direction and output writes, synchronised input, weak pull-ups |
| header SPI | 21-25 | the same SPI engine on any three header GPIOs, modes 0-3, MSB or LSB first |
| keyboard and mouse | 26-30 | CH9350 receiver, see below |
| video and blitter | 31-42 | HDMI builds, see below |

The console UART runs at 115200 baud on the board's second serial port.
Output goes through `tinyjvm.Uart.write(int)` and a 16-byte FIFO in
`jvm_console.v`, which also prints the panic reports.

## Audio output (I2S)

The board has a MAX98357A I2S amplifier on pins 51 (`PA_EN`), 54 (`DIN`),
55 (`WS`) and 56 (`BCLK`). It needs no MCLK.

- **Clock:** BCLK = 64 × the sample rate, from an audio clock of its own,
  so that it has no jitter. The MAX98357A derives its internal clock from
  BCLK, and a fractional divider on the 54 MHz clock (one clock of jitter
  per edge) makes it crackle. The second rPLL (`pll_audio` in
  `rtl/pll.v`) makes 27 × 19 / 7 = 73.29 MHz, and every BCLK half period
  is an integer number n of its cycles, so the rate is 73.29 MHz / (128 n).
  That is 0.13 % off for 44.1/22.05/11.025 kHz and 0.6 % (about 10 cents)
  for 48/32/16/8 kHz (`Audio.actualRate`).
- **Frames (`rtl/i2s_out.v`):** Philips I2S, 2 × 32-bit slots with 16-bit
  samples MSB first, in the audio clock domain. A word crosses from the
  54 MHz side in a holding register with a toggle handshake. Stereo is
  one frame per 32-bit word (left in bits 15:0), mono two samples per
  word (each played on both channels). `PA_EN` is high while the engine
  is enabled.
- **Ring buffer in SDRAM:** the samples are in an `int[]` of
  `tinyjvm.Audio`: 2^k words (32..32768, 8192 by default), aligned to
  128 bytes. Java writes the samples with ordinary array stores and then
  publishes its free-running 16-bit write index (I/O 13), once per 8 words
  or per `write` call. After `open`, `drain` and `flush` it first collects
  64 words, so playback does not start with a few words and run dry. `i2s_out` keeps the read index and fetches whole
  8-word groups in page bursts of 8-32 words that never cross a 32-word
  boundary, through the SDRAM controller's burst-read port (shared with
  video by a small arbiter in `jvm_system`; video goes first), into a
  512-word FIFO in one block RAM. It fetches while the FIFO has room for
  32 words. The default ring holds 186 ms at 44.1 kHz stereo and 743 ms at
  22.05 kHz mono, so garbage collections and SD card reads do not
  interrupt the sound. Disabling the engine empties the FIFO and the ring.
- **Underruns:** a frame without a sample is played as silence. The engine
  counts such frames (I/O 44, 16 bits, saturating) from the first frame
  with data after it was enabled or cleared. `Audio.drain` adds the count
  to a Java total and clears it, so the silence after the end of a sound
  is not counted. `Audio.underruns()` returns the total.
- **Priority:** a thread that waits for ring space (`play`, `writeFully`,
  `drain`) sleeps until about a quarter of the ring is free, and registers
  itself with `Rt.audioWriter`. At every thread switch, Rt checks the
  queued words (I/O 12). While they are below half of the ring and FIFO, it
  runs the audio writer first, and wakes it early from its sleep.
- **I/O bus:** 10 control `{mono, enable}` (returns the audio clock in Hz,
  0 without the engine), 11 the divider n, 12 words queued (ring and
  FIFO), 13 write index (returns the read index), 43 ring address and
  size, 44 underruns (bit 0 = 1 clears).
- **Java:** `tinyjvm.Audio` (`open` with an optional ring size, `put`/
  `play` one word, `write`/`writeFully` PCM bytes, `level`, `available`,
  `drain`, `flush`, `close`, `actualRate`, `underruns`). An array store per
  word and one I/O call per 8 words cost about 1 % of the core at
  22.05 kHz mono. `javax.sound.sampled` (`AudioSystem`, `AudioFormat`,
  `SourceDataLine`) comes from the TinyJVM library, with its
  `SoundNative` written in Java on `tinyjvm.Audio`. It accepts 8- and
  16-bit PCM, signed or unsigned, in either byte order, at 8-96 kHz;
  formats other than 16-bit signed little-endian are converted in Java.
- HDMI builds have no I2S engine (I/O 10 answers 0). `tinyjvm.Audio` then
  uses a 32-word ring that the bus empties at once, so it accepts the
  samples and drops them.

## HDMI graphics and the Material GUI

The Material 3 widget toolkit of TinyJVM (`tinyjvm.gui`: AppBar, Button,
Card, Chip, Dialog, NavigationBar, Slider, Switch, TextField, LineChart and
more) runs on a monitor on the board's HDMI socket. Its programs
(`java/examples/gui`) run unchanged.

### Video mode and frame buffers

- 640 × 480 at 60 Hz (VGA timing, 800 × 525 total), DVI signalling without
  audio data islands, 25.2 MHz pixel clock.
- `rtl/hdmi_phy.v`: a second rPLL makes 126 MHz from the 27 MHz crystal,
  and `CLKDIV` /5 gives the pixel clock. `OSER10` serialisers and
  `TLVDS_OBUF` true-LVDS outputs drive the HDMI pins (33/34 clock, 35-40 data).
- `rtl/hdmi_out.v`: video timing and three TMDS encoders (`tmds_enc.v`,
  8b/10b with DC balance, control symbols for the syncs).
- Two RGB565 frame buffers at `0x600000` and `0x6F0000`, for double
  buffering. A line uses 1280 bytes of a 2 KB stride, so it starts on an
  SDRAM row boundary and never needs more than two row activations.
  The front buffer switches before line 0 of the next frame.

### Scanout (`rtl/video.v`)

`video.v` fetches line y + 2 (320 words, two page bursts: 256 words in one
bank row and 64 in the next bank) while it feeds line y + 1 from the other
of two block-RAM line buffers. The pixels go to the pixel clock domain
through a 16-entry FIFO with Gray-coded pointers. A fetch takes about 360
of the 1715 system cycles of a line, about 21 % of the SDRAM time. The video port has the highest priority in `sdram_ctrl`.
A 16 × 16 hardware mouse cursor (2 bits per pixel, in registers) is
overlaid in the pixel domain, so moving the pointer needs no redraw.

### Blitter (`rtl/blitter.v`)

The blitter draws into the back buffer through the SDRAM controller's
burst-write port, which streams per-word data and byte enables. A span
that crosses the bank boundary of a line (word 256) is split into two
bursts.

- **FILL** x, y, w, h with the colour, clipped to the clip rectangle, with
  byte masks at odd edges. Clearing the whole screen takes about 170k
  cycles (3 ms); the 240 × 320 viewport takes about 45k.
- **GLYPH** takes the glyph rows from the I/O bus (one 32-bit ROW write
  per 16 pixels, 2 bits per pixel) and needs no frame buffer reads. Alpha
  3 writes the colour, and alpha 1 and 2 write two anti-aliasing colours
  that Java computes from the colour and the background.
- Registers on I/O 33-42: target buffer, clip origin and end, colour, AA
  colours, position, size, command, ROW data and busy.

### Fonts

`tools/fonts.py` converts the TinyFonts headers (Lato 12, 16 and 32 px,
2 bits per pixel, Latin-1 and the euro sign, with kerning) into the Java
classes `tinyjvm.gui.Lato12/16/32`. Their String constants hold the glyph
rows already in the blitter's ROW format, so fonts need no flash or SDRAM
area of their own, and only GUI programs load them. The first text of a
program takes about 0.6 s, because the String constants are decoded on
first use. Lato is under the SIL Open Font License.

### Java side

- `tinyjvm.Video` is the low-level API: enable, buffers, vsync count,
  cursor, fill, glyph.
- `tinyjvm.gui.Canvas` keeps the TinyJVM API and adds
  `setViewport(x, y, w, h)`. By default the viewport is the 240 × 320 area
  in the middle of the screen (origin 200, 80). Canvas reports the
  viewport as its size, and offsets and clips every call to it.
  - `fillRoundRect` is drawn as spans, one FILL per corner row.
  - `text` walks the string (UTF-16 to glyph, kerning) and sends one GLYPH
    per character.
  - `text` takes the background from the last filled rectangle under the
    text, since widgets paint their background first.
- `Gui.loop` repaints after input, after `Gui.invalidate()`, or every
  250 ms. A repaint costs milliseconds in the interpreter, so idle repaints
  would starve other threads.
- Input: the mouse and keyboard through the CH9350 (below). The mouse
  position minus the viewport origin and the left button are the
  toolkit's touch.

## Keyboard and mouse (CH9350)

The board has no USB host. A WCH CH9350L module (USB host for HID
keyboards and mice, reports on a UART) connects to one header GPIO.

### Module setup

| Setting | Value |
|---|---|
| Working state | state 2: SEL high (default), S0 (pin 4) low, S1 high |
| Baud rate | 115200 (BAUD1/BAUD0 at their default pull-ups) |
| Link | one-way: the module's TXD goes to a header GPIO (GPIO 0 = pin 73 by default), its RXD to GND |
| Power | from the board's 5 V pin, because the USB sockets need 5 V VBUS. The UART levels are 3.3 V |

State 2 sends fixed-length frames without a checksum:

- keyboard: `57 AB 01` and the 8-byte USB boot keyboard report (modifiers,
  reserved, up to six key codes), on every change;
- relative mouse: `57 AB 02` and buttons, dx, dy, wheel (signed bytes);
- status: `57 AB 80` and one byte, which is ignored.

### Hardware (`rtl/km_rx.v`, I/O bus 26-30)

- The RX pin is any of the 16 header GPIOs, chosen by a register, and is
  read by its own `uart_rx` at 115200.
- A frame parser synchronises on `57 AB`, then reads the type byte and the
  fixed length, and resynchronises after garbage or a lost byte.
- Mouse frames are handled in hardware. dx and dy move a cursor position
  clamped to a programmable rectangle (reset 639 × 479), and the buttons
  are kept. The position drives the HDMI cursor overlay directly, so the
  pointer moves smoothly while Java is busy.
- Keyboard reports, and mouse frames with a button or wheel change, go
  into a 16-word event FIFO in block RAM. A keyboard report takes two
  words.
- Registers: pin select and enable, event read, mouse position and
  buttons, warp, limits.

### Java (`tinyjvm.Hid`)

- `Hid` diffs each keyboard report against the previous one to get key
  down and up events. It applies Shift, Ctrl, AltGr and Caps Lock, and maps
  the codes with a layout table: US by default, or German (QWERTZ) chosen
  at run time.
- Key repeat is done in Java (500 ms delay, 30 Hz), because the reports
  give only the key state.
- Typed text also reaches `System.in` as UTF-8.
- `Canvas.event()` delivers characters, backspace and enter in the format
  `Gui.keyOf` expects.

## Build variants

| Build | Command | Content |
|---|---|---|
| JVM | `make JVM=1` | the JVM with flash boot, SD card, audio, LED PWM, GPIO, SPI, CH9350. 78 % LUT4, 11 block RAMs, both rPLLs (core, audio) |
| JVM with HDMI | `make JVM=1 HDMI=1` | adds video, blitter and cursor (`VIDEO=1`, `HEAP_END` `0x600000`), and leaves out audio (`AUDIO=0`) and LED dimming (`LED_PWM=0`: a LED is on for any duty but 0). 86 % LUT4, 12 block RAMs, both rPLLs (core, video) |
| Block-RAM ROM | `make JVM=1 FLASH= PROG=...` | the boot image in the bitstream instead of the flash |
| HDMI test | `make HDMI_TEST=1` | colour bars on the HDMI socket, without the JVM (`rtl/hdmi_test.v`) |
| SDRAM self-test | `make` | SDRAM test with a report over the UART |
| Smoke test | `make SMOKE=1` | UART hello and LED blink |
| ROM dump | `make ROMDUMP=1` | streams the start of the boot image to the UART |

The HDMI build is close to the placement limit: nextpnr places about 86 %
of the LUT4 (ALUs and LUT RAM included) and fails beyond that. Both builds
close timing at 54 MHz (63-93 MHz depending on the build and the seed;
`SEED=` picks another seed). apycula 0.33 cannot pack a design that uses
the left-hand rPLL, so the Makefile packs through `tools/gowin_pack.py`,
which corrects this at run time. The current figures per module are in
[MEMORY_MAP.md](MEMORY_MAP.md#logic-budget-gw2ar-18-20736-lut4).
[BUILDING.md](BUILDING.md) lists all make variables.

## Source layout

```
rtl/
  top.v            clocks, reset, pins, build options (HDMI or not)
  pll.v            rPLLs: 27 -> 54 MHz (core, SDRAM), 27 -> 73.29 MHz (audio)
  jvm_system.v     the JVM system: SDRAM, loader, core, I/O bus, UART, timers, LEDs, GPIO, devices
  jvm_core.v       interpreter FSM: fetch, decode, execute, invoke, return, traps, natives
  jvm_stack.v      thread-stack cache (4K slots, 8 block RAMs) in front of SDRAM
  muldiv.v         iterative 32-bit multiply and divide
  class_loader.v   streaming class-file parser
  byte_src_mux.v   loader input: boot image stream or a class in memory
  flash_src.v      boot image from the SPI flash at 0x100000
  rom_src.v        boot image from block RAM (FLASH= builds)
  sdram_ctrl.v     SDRAM controller: bursts, page bursts, read calibration
  mem_bridge.v     SDRAM arbiter with the code-fetch line cache
  spi_master.v     SPI engine for the SD card and the header SPI
  i2s_out.v        I2S master and sample FIFO
  km_rx.v          CH9350 receiver, cursor position, event FIFO
  video.v          frame-buffer scanout, line buffer, clock crossing, cursor
  blitter.v        FILL and GLYPH into the back buffer
  hdmi_out.v       video timing and TMDS encoding
  tmds_enc.v       TMDS 8b/10b encoder
  hdmi_phy.v       pixel PLL, OSER10 serialisers, differential outputs
  hdmi_test.v      colour-bar test top level
  jvm_console.v    console output FIFO and panic reports
  uart_tx.v uart_rx.v
  natives.vh       generated by tools/natives.py: Rt method indices, trap table
  smoke.v sdram_selftest.v selftest_sys.v rom_dump.v   board bring-up and debug builds
  jvm_resolve.v    hardware resolver, not used (resolution is in Rt); kept for reference
constraints/tangnano20k.cst
java/lib/          runtime library; tinyjvm/Rt.java is the Java part of the JVM
java/boot/         Boot.java: SD card boot and class source
java/host/         host JVM stand-ins for the natives (expected test output)
java/examples/     example programs, gui/ for the widget toolkit
java/tests/        core/ (one program per feature), loader/
sim/               iverilog testbenches and models (SDRAM, SD card, SPI flash, I2C)
tools/             packing, generated tables, card and ROM images, fonts, test runner
```

The tools are described in [TOOLS.md](TOOLS.md).

## Verification

- **Unit testbenches** (`make sim-<name>`, iverilog): SDRAM controller
  with calibration and page bursts against a chip model with timing
  checks, bridge, self-test, byte sources, class loader (tables compared
  with `javap -v` via `tools/loader_ref.py`), muldiv (generated vectors),
  SPI against an SD card model, I2S with a receiver model (stereo and
  mono order, underrun, frame rate, FIFO limit), TMDS (a whole frame
  decoded: sync, DE, pixels, DC balance), video (two frames with a
  competing requester, a buffer switch mid-frame, the cursor), blitter
  (fills and glyphs against a reference), CH9350 receiver (frames,
  clamping, buttons, wheel, resynchronisation, FIFO overflow).
- **Core tests** (`make sim-core`): every program in `java/tests/core` runs
  through the whole system, loader included. Its console output is
  compared with the same program on the host JVM, where `java/host`
  stands in for the natives. The testbench has models for the SD card,
  the SPI flash, an I2C slave, the I2S pins (`I2S_CHECK` compares frame
  count and sample sum), a CH9350 on a GPIO (`KM_IN:` frames) and a
  frame-buffer hash (`Gfx` against the host's emulation of the blitter).
  [SIMULATION.md](SIMULATION.md) has the details.
- **Synthesis:** `make` must place, route and meet timing at 54 MHz,
  including hold. The resource figures are in MEMORY_MAP.md.
- **Board:** SDRAM self-test, programs from the flash and the SD card,
  LEDs, buttons, and the HDMI build running from the left-hand PLL.

## Limitations

- Hash matching of classes and members (see [Core and memory
  model](#core-and-memory-model)).
- `double` has float precision.
- The garbage collector does not move objects, and a collection stops
  all threads.
- `static synchronized` methods lock a per-class String, not the `Class`
  object.
- `<clinit>`s run when a class is defined, not on first use.
- Object arrays do not record their element type.
- FAT32 only (no FAT16 or exFAT). Writing creates 8.3 names only and no
  directories.
- A stack cache miss costs about 1-1.5k cycles.
- HDMI builds: a 2.5 MB heap, no audio, no LED dimming. Anti-aliased text
  is blended against the last filled rectangle, not the actual pixels.
- The interpreter is slow by design (a few MIPS). Float operations take a
  few hundred cycles, and GUI repaints take milliseconds.

[FEATURES.md](FEATURES.md#limitations) has the full list for program
authors.

## Possible extensions

Ideas that are not implemented. Effort is a rough estimate; "Java only"
means no bitstream change (the code goes into the flash image or onto the
SD card).

Suggested order, by value for the effort:

1. Program upload over the UART (development workflow).
2. A 72 MHz system clock in the normal build (speed).
3. A benchmark suite, then a data cache (speed).
4. Continuous integration (development workflow).
5. An SPI LCD as GUI target (graphics), giving the normal build with audio
   a GUI.

### Speed

- **Higher clock in the normal build** (small, high value). The normal
  build closes timing at 94.7 MHz but runs at 54 MHz. 72 MHz
  (27 × 8 / 3) would make everything about a third faster. It needs the
  PLL setting, the SDRAM timing parameters (refresh interval, tRCD, tRP in
  cycles) and a board test of the read calibration at the new clock. The
  HDMI build (63 MHz worst case) stays at 54 MHz.
- **Data cache for heap, fields and statics** (medium, RTL, high value).
  Every `getfield`, array element and static goes to SDRAM (about 14
  cycles per word). A small write-through cache in a few of the 34 free
  block RAMs, in front of the core's data port, would speed up most
  programs. Writes from the class loader, the byte reader and the audio
  and video ports must keep it coherent (write-through plus invalidation
  on those writes).
- **Long arithmetic in hardware** (small to medium). `ladd`, `lsub`,
  `lcmp`, `land`/`lor`/`lxor` and the long shifts are Rt traps; in the
  core they cost a few hundred LUT and help timing code
  (`System.nanoTime`), hashing and loops with long counters. `lmul`,
  `ldiv` and `lrem` stay in Java.
- **Block copy in hardware** (medium). `System.arraycopy`, `String` and
  `StringBuilder` growth and the collections copy word by word in Java. A
  copy engine on the SDRAM burst ports (one page-burst read, one burst
  write) would move a line of 256 words in a few hundred cycles.
- **Benchmark suite** (small). A CoreMark-like Java benchmark (lists,
  matrices, state machines, CRC) and a few micro benchmarks (calls, field
  access, allocation, float) in `sim-core` and on the board, so that
  changes to the clock, caches and traps are measured.

### Development workflow

- **Program upload over the UART** (small, Java and a host tool, very
  high value). At reset, Boot waits a short time for an image on the
  console UART (a start byte, length, the packed classes, a CRC), stores
  it in SDRAM and runs it through `Rt.define`. `make run PROG=...` would
  then replace writing the flash and reloading the bitstream for every
  program change.
- **Readable stack traces** (small to medium). `printStackTrace()`,
  uncaught exceptions and `Rt.hwthrow` backtraces would print
  `Class.method` (and line numbers, if the packer keeps a compact
  `LineNumberTable`) instead of method entry addresses. Names come from
  the class area; a separate name table keeps the boot image small.
- **Sampling profiler** (small). The 5 ms timer tick records the current
  method entry in a table; `Rt.profile()` prints a histogram of method
  names over the UART.
- **Continuous integration** (small). A GitHub Actions workflow with
  iverilog, a JDK and Python runs the unit testbenches and the core tests
  on every push. Verilator would make the core tests 10-50 times faster
  (the testbench would need a C++ wrapper for its models).

### Java language and runtime

- **Newer javac targets** (medium, high value). With `--release 11` or
  later, javac compiles string concatenation to `invokedynamic`
  (`StringConcatFactory`) and records to `ObjectMethods` bootstraps, and
  uses nestmates for private access. `tools/lambdas.py` could desugar these
  the way it handles lambdas (a `StringBuilder` chain; generated
  `equals`/`hashCode`/`toString`; nestmate access is allowed by the core
  anyway). Then records, `var` and current library code would run.
- **Minimal reflection** (medium). `Class.forName`, `newInstance`,
  `getName` on members, and simple `getMethod(...).invoke(...)` and
  `getField(...).get/set`, on the names and descriptors already in the
  class area (argument boxing in Java). Many libraries and plugin-style
  programs need this.
- **Real `double`** (medium, niche). A soft-double library in Rt as a pack
  option: slow, but exact for programs that need double precision. Doubles
  would then use both of their slots.
- **Lazy `<clinit>`** (small to medium). Run static initialisers on first
  use (the first `new`, static access or static call), as the JVM
  specification requires, instead of when the class is defined. The
  resolver already sees each first use of a class.

### Class loading and storage

- **Uncompressed JAR instead of `CLASSES.PAK`:** a stored (`zip -0`)
  `/APP.JAR` could replace the custom pack. Standard tools could build and
  inspect it, and the manifest's `Main-Class` could replace `/BOOT.CFG`.
  Boot would read the ZIP central directory once into the same hash
  index. `Rt.define` would need a byte-offset argument, because the class
  data follows a variable-length local header. Compressed entries would be
  rejected: an inflater is too large and slow for this core.
- **Virtual memory on the SD card,** only if a program outgrows the
  SDRAM. It needs a TLB on the core's memory path, page tables, and page
  faults as restartable upcalls (the retry already used for resolution
  and allocation). It costs LUTs and memory-path timing that the design
  does not have, and about 1 ms per sector read. Cheaper alternatives are
  dropping the code of unused classes and reloading it from the card, or
  explicit files on the card.
- **File system in the SPI flash** (medium). The flash above the boot
  image could hold a small log-structured file system with wear levelling
  (in the style of LittleFS), for settings and data on boards without an
  SD card, behind the same `java.io.File` API.
- **Fuller FAT32 writing** (small to medium). Creating directories,
  writing long file names, renaming, and updating the FSInfo free count.

### Networking

- **TCP/IP networking (`java.net`):** TinyJVM's `java.net` classes
  (`Socket`, `ServerSocket`, `InetAddress`, `URL`, `URLConnection`, `URI`)
  rest on one native class, `java.net.NetworkSystem` (resolve, connect,
  listen, accept, read, write, ready, close on integer handles). Following
  the hardware / Java split, `NetworkSystem` would be Java with a backend
  chosen at start, so programs run unchanged on either module. `ready()`
  lets a green thread wait for a socket without blocking the others. Setup
  is Arduino style (`Ethernet.begin(mac)`, `WiFi.begin(ssid, pass)`) or a
  configuration file on the SD card. Both backends below are Java on the
  header SPI engine (`arduino.SPI`, I/O 21-25, up to 13.5 MHz), so they
  need no bitstream change. The expected throughput is a few hundred KB/s,
  limited by the interpreter, which is enough for HTTP, MQTT and small
  servers.
  - **Ethernet with a WIZnet W5500 or W5100/W5100S module** (Arduino
    Ethernet Shield 2, WIZ850io, the common W5500 boards, the classic
    Ethernet Shield). The chip implements ARP, IP, TCP and UDP with 4-8
    sockets and 16-32 KB of buffers; the host only reads and writes its
    registers and buffers. Java parts: a driver (registers, socket
    commands, buffer wrap-around, about 400 lines), `NetworkSystem` on it
    (about 300 lines), and DHCP and DNS clients over the chip's UDP
    sockets, ported from the Arduino Ethernet library (about 500 lines).
    Wiring: SCK/MOSI/MISO on three header GPIOs (default GPIO 2/3/4), CS on
    another, RST and INT optional; 3.3 V levels, about 150 mA at 3.3 V.
    ENC28J60 modules are not suitable: they are only a MAC and PHY and
    would need a complete TCP/IP stack in Java.
  - **WiFi with an ESP32 running Arduino's NINA firmware** (`nina-fw`, as
    on the Arduino Nano 33 IoT and MKR WiFi 1010 and Adafruit's AirLift
    boards; it can be flashed onto most ESP32 boards). It has a documented
    SPI command protocol for joining a network, DHCP, DNS, TCP clients and
    servers, UDP and TLS. Java parts: the protocol layer of Arduino's
    `WiFiNINA` library (about 1000 lines of C++). Wiring: the header SPI
    plus GPIOs for CS, READY/BUSY and reset; 3.3 V levels, powered from
    the board's 5 V through the ESP32 board's regulator (transmit peaks
    of 300-500 mA). TLS runs on the ESP32, which makes HTTPS and MQTT over
    TLS possible without a TLS stack on the interpreter.
  - Alternatives: an ESP32 with Espressif's **ESP-AT** firmware
    (`AT+CWJAP`, `AT+CIPSTART`, `+IPD`, SSL connections) over a UART. It
    needs a full-duplex UART on the header pins (about 150 LUT and one
    block RAM for the receive FIFO; the HDMI build may not have room) and
    AT-response parsing in Java, and is slower than SPI. A custom ESP32
    sketch with its own protocol would also work but means maintaining
    firmware on two chips.
  - Tests: the host JVM runs the programs on real sockets; `make sim-core`
    would get a behavioural W5500 model (SPI register file, a TCP echo
    socket, canned DHCP and DNS replies) so the driver is tested before
    it runs on a module.

### Peripherals

- **The on-board WS2812 RGB LED** (small, RTL). A tiny serial driver for
  the board's addressable LED (pin 79) on the I/O bus, with an
  Arduino-style API; it could also drive LED strips on a header pin.
- **General-purpose UART on header GPIOs** (small, RTL, high value). TX
  and RX on any two header pins, with the receive FIFO in block RAM like
  the console's. It enables GPS modules, MIDI, serial sensors and the
  ESP-AT WiFi option (see Networking).
- **Hardware I2C master** (small, RTL). 100 and 400 kHz with clock
  stretching, instead of the bit-banged `arduino.Wire` at about 100 kHz.
- **Pin interrupts** (medium). Edge detection on the header GPIOs sets
  flags that Rt checks at the timer tick or a thread switch and turns into
  calls of an `attachInterrupt` handler on its own thread.
- **Servo and PWM outputs on header GPIOs** (small, RTL). Several hardware
  PWM channels with selectable pins, for servos (50 Hz, 1-2 ms pulses),
  motors and LED dimming.
- **Audio input** (medium). An I2S receive path for a microphone such as
  the INMP441, with a ring buffer written by the engine into SDRAM (the
  reverse of the output ring) and `javax.sound.sampled.TargetDataLine`.
- **External sensors and devices, Java only** (small each). Libraries for
  an SPI ADC (MCP3008, the board has no ADC), a real-time clock (DS3231),
  environmental sensors (BME280) and similar, on the existing SPI and I2C
  APIs.
- **CH9350 working state 0:** module boards differ in
  how S0/S1 and BAUD are brought out. If a module cannot be strapped to
  state 2, state 0 (`57 AB 88` frames with a length and checksum) could be
  parsed in Java.

### Audio

- **Smoother audio reopen:** `Audio.open` stops the bit clock and turns the
  amplifier off to change the divider, so a program that reopens at
  another rate hears a short break. Keeping the amplifier on across the
  reopen, and skipping the restart when the rate and channels do not
  change, would shorten it; a rate change itself always makes the
  MAX98357A detect the new clock again.

### Graphics

- **SPI LCD as GUI target** (medium, Java only, high value). An ILI9341 or
  ST7789 display (240 × 320, the native size of the widget toolkit) on
  the header SPI, optionally with an XPT2046 touch controller, behind
  `tinyjvm.gui.Canvas`. The normal build, which keeps audio and LED
  dimming, would then run the GUI programs; drawing is in Java, so it is
  slower than the HDMI blitter.
- **More blitter operations** (medium, RTL). Rectangle copy and sprites
  from SDRAM (with a transparent colour), and lines; plus BMP and PNG
  decoding from the SD card in Java.
- **Audio in the HDMI build** (medium to hard). The HDMI build is at the
  placement limit. Fitting the I2S engine again needs area cuts elsewhere
  or a smaller video path, for example an RGB332 frame buffer option.

### Standalone use

- **Boot menu** (small, Java). Holding a button at reset lists the
  programs on the SD card (on the UART, or on the screen in HDMI builds)
  and runs the one chosen; otherwise Boot starts `/BOOT.CFG` as now, with
  the flash image as fallback.
- **Watchdog** (small, RTL). An I/O-bus timer that resets the system
  unless the program restarts it in time, for unattended use.
