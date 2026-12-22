# Tools

The scripts in `tools/` turn Java sources into images the hardware can
load, generate the tables shared by the Verilog core and the Java runtime,
and run and check the simulations. The Makefile calls most of them. This
page describes each tool, where it fits and how to run it by hand.

All Python tools need Python 3 and nothing beyond the standard library.
Run them from the repository root.

## Overview

```
 Java sources (java/lib, java/boot, your program)
      | javac --release 8 -g:none
      v
 .class files --lambdas.py--> desugared .class files (no invokedynamic)
      |
      +--pack_classes.py--> ROM.BIN --make_rom.py--> rom.hex + rom.hex.b0..b* --> rtl/rom_src.v (block RAM)
      |                         \
      |                          +--> flash.bin --> on-board SPI flash (make flash-image)
      |
      +--make_boot_card.py--> BOOT.CFG + CLASSES.PAK --make_sd_image.sh--> sd.img (SD card)

 java/lib/tinyjvm/Rt.java --natives.py--> rtl/natives.vh + native table in Rt.java

 routed design (jvm_pnr.json) + rom.hex --patch_rom.py--> new jvm_pnr.json --gowin_pack.py--> bitstream

 Tests: core_test.py (Java on tb_core), loader_ref.py (class loader), muldiv_vectors.py (muldiv)
```

| Tool | Purpose | Called by |
|---|---|---|
| [lambdas.py](#lambdaspy) | rewrites lambdas and method references into ordinary classes | Makefile (ROM, flash, card), core_test.py |
| [pack_classes.py](#pack_classespy) | packs and strips classes into a boot image | Makefile, core_test.py |
| [make_rom.py](#make_rompy) | turns a boot image into `$readmemh` files for the block-RAM ROM | Makefile, core_test.py |
| [make_boot_card.py](#make_boot_cardpy) | builds the SD card files `BOOT.CFG` and `CLASSES.PAK` | `make card`, core_test.py |
| [make_sd_image.sh](#make_sd_imagesh) | builds a FAT32 SD card image (MBR + partition) | make_boot_card.py, core_test.py, `make sd-image` |
| [natives.py](#nativespy) | generates `rtl/natives.vh` and the native table in `Rt.java` | Makefile (whenever `Rt.java` changes) |
| [fonts.py](#fontspy) | converts TinyFonts fonts into the `tinyjvm.gui.Lato*` classes | by hand (the classes are checked in) |
| [patch_rom.py](#patch_rompy) | swaps the ROM contents of a routed design without place and route | by hand |
| [gowin_pack.py](#gowin_packpy) | apycula's `gowin_pack` with a fix for the left-hand PLL | Makefile (every bitstream) |
| [core_test.py](#core_testpy) | runs Java test programs on the simulated JVM and compares with the host JVM | `make sim-core` |
| [loader_ref.py](#loader_refpy) | reference model that checks the hardware class loader word by word | `make sim-loader` |
| [muldiv_vectors.py](#muldiv_vectorspy) | test vectors for the multiply/divide unit | `make sim-muldiv` |

## Image building

### lambdas.py

Removes `invokedynamic` for lambdas and method references at build time,
so the JVM needs no method handles or class spinning at run time.

```
python3 tools/lambdas.py DIR...
```

The tool rewrites the `.class` files under each directory in place. For
each `LambdaMetafactory` call site in a class `Outer`, it writes a class
`Outer$$Lambda$N`. That class holds:

- the captured values as final fields;
- a constructor and a static factory `create(captures)`;
- the interface method, plus any bridge methods `altMetafactory` asks for.

The interface method adapts its arguments to the implementation method
(checkcast, boxing, unboxing, widening) and calls it.

The 5-byte `invokedynamic` becomes `invokestatic create` plus two `nop`s,
so no branch offsets move and stack map frames stay valid. The tool
changes javac's private implementation methods as follows:

- A private static one (such as `lambda$main$0`) becomes package-private.
- A private instance method is called through a static bridge added to
  `Outer`, because `invokespecial` must stay inside `Outer`.

The generated classes have no branches, so they pass the HotSpot verifier,
and the host JVM runs the same desugared classes in the tests. Other uses
of `invokedynamic` are not handled; Java 9+ string concatenation is avoided
by compiling with `--release 8`.

Run it on every javac output directory before packing. The Makefile and
`core_test.py` do this.

### pack_classes.py

Concatenates `.class` files into a boot image for the hardware class
loader.

```
python3 tools/pack_classes.py -o ROM.BIN [--boot Boot.class] [--keep]
                              [--lib DIR-or-files ...] [--whole] [-v] files-or-dirs...
```

Image format (big-endian, like class files):
`[u32 length][class bytes]` repeated, then `[u32 0]`. The first class is
the boot class; the Makefile puts `tinyjvm/Rt` first (class 0).

| Option | Effect |
|---|---|
| `-o FILE` | output image (required) |
| `--boot CLASS` | class placed first |
| `--lib ...` | library pool: only what the inputs can reach is packed, method by method (a library method is kept if kept code calls its name and descriptor) |
| `--whole` | with `--lib`: keep the selected library classes complete. Used for the SD-boot ROM, whose classes are also used by classes loaded later from the card |
| `--keep` | do not strip; with `--lib`, reachability is per class (named in a Class constant) |
| `-v` | list the packed classes and their sizes |

Stripping keeps only what the loader reads:

- **Fields:** the `ConstantValue` attribute.
- **Methods:** the `Code` attribute, without its sub-attributes.
- **Classes:** the `BootstrapMethods` attribute.

The constant pool is unchanged, so constant-pool indices stay valid.
Together with `javac -g:none` this saves about 30%.

`synchronized` methods are rewritten to lock in their own code. Static ones
lock a `"<lock>"` String constant appended to the constant pool.

### make_rom.py

Turns a boot image into `$readmemh` files for `rtl/rom_src.v`.

```
python3 tools/make_rom.py ROM.BIN rom.hex [--size 73728] [--words]
```

With `--words` it writes 32-bit words (byte 4w in bits 7:0) to `rom.hex`,
plus one file per 2 KB block: `rom.hex.b0` ... `rom.hex.b9`, then
`rom.hex.ba` ... `rom.hex.bz` (up to 36 blocks). The image is padded to
`--size` bytes; the block-RAM ROM is 72 KB (`73728`). It stops with a
message if the image is larger, and with `--words` the size must be a
multiple of 2048 bytes, at most 72 KB. Blocks that hold only padding are
optimised away by synthesis.

Without `--words` it writes one byte per line. The loader testbench uses
this form for a single class.

### make_boot_card.py

Builds what `java/boot/Boot.java` reads from an SD card.

```
python3 tools/make_boot_card.py -o sd.img --main Hello build/card/app build/card/lib
python3 tools/make_boot_card.py --dir build/card/files --main Hello build/card/app ...
```

- `/BOOT.CFG` holds the main class name.
- `/CLASSES.PAK` holds every class of the given directories (package
  roots), stripped like the boot ROM.

With `-o` it writes a complete card image through `make_sd_image.sh`, to
use with `dd` or `sim/sd_model.v`. With `--dir` it writes only the two
files, to copy onto the root of an existing FAT32 card; other files on the
card are left alone.

`CLASSES.PAK` format (little-endian 32-bit words):

- the class count N;
- N entries `{djb2a hash of the binary name, first sector, length}`.

The index is padded to a full sector and every class starts on its own
512-byte sector. Boot finds a class with one index search and reads it with
whole-sector reads; scanning large FAT directories in Java is slow.

`make card APP=java/examples/Features.java` runs this tool for you
(output in `build/card`).

### make_sd_image.sh

Builds a FAT32 card image laid out like a real card: an MBR with one
FAT32 LBA partition (type 0x0C) starting at sector 2048.

```
tools/make_sd_image.sh [-s size_mb] [-c cluster_sectors] image.img [src[:dest]]...
tools/make_sd_image.sh sd.img build/Hello.class:/classes/com/example/Hello.class BOOT.CFG:/BOOT.CFG
```

- `dest` is the path on the card (default `/basename`). Directories are
  created as needed, and long names are allowed.
- `-s` sets the size in MB (default 40; FAT32 needs at least 65525
  clusters).
- `-c` sets the sectors per cluster (default 1: small clusters exercise
  the FAT chain code).

Needs `mkfs.vfat` (dosfstools) and `mcopy`/`mmd` (mtools).

## Generated interface

### natives.py

Generates the tables that the Verilog core and the Java runtime share.

```
python3 tools/natives.py rtl/natives.vh
```

1. **Native table** in `java/lib/tinyjvm/Rt.java`, between each pair of
   `BEGIN/END NATIVES` markers. `Rt.resolve` and `Rt.dispatch` recognise
   natives there by (class name hash, member hash). These are the loader's
   hashes: djb2a over the modified UTF-8 bytes, and for members
   `hash(name) ^ rotl16(hash(descriptor))`. The native id (1..511) goes into
   the Methodref cache.
2. **`rtl/natives.vh`**: the native ids `jvm_core` dispatches on, and the
   method-table index of every Rt method the core calls. Those are the
   boot (`T_START`), resolution, dispatch and the trap method of each
   opcode the core does not implement (`T_LDCCLASS`, `T_ATHROW`, ...).

The indices come from the compiled `Rt.class`, so the tool compiles
`Rt.java` by itself; Rt must therefore compile against the JDK alone. The
Makefile reruns it whenever `Rt.java` changes. The bitstream and the boot
image must come from the same `natives.vh`: adding, removing or reordering
Rt methods changes the indices.

### fonts.py

Converts TinyFonts fonts (TNF1, 2 bits per pixel) into Java classes for
`tinyjvm.gui.Font`.

```
python3 tools/fonts.py [--tinyfonts DIR] [--out java/lib/tinyjvm/gui] Lato12 Lato16 Lato32
```

`--tinyfonts` defaults to the TinyFonts Arduino library under
`~/Development/Arduino/libraries`. Only the characters 0x20-0x7E,
0xA0-0xFF and the euro sign are kept, with the kerning pairs between
them. Each class holds String constants (16 bits per char): the glyph
table, the kerning table, and the glyph rows already in the format of the
blitter's ROW register (16 pixels of 2 bits per word, pixel 0 in the low
bits), split into chunks because a class-file constant is limited to
65535 bytes. Lato is under the SIL Open Font License
(`licenses/Lato-OFL.txt`).

## Hardware debugging

### patch_rom.py

Replaces the boot ROM contents of an already routed design, so a different
program can run on the board without a new synthesis and place-and-route
run (minutes instead of about two hours).
Only for the block-RAM ROM build (`make JVM=1 FLASH=`); with the default
flash boot a new program needs only `make flash-image PROG=...`.

```
python3 tools/patch_rom.py build/jvm_pnr.json path/rom.hex out_pnr.json
python3 tools/gowin_pack.py -d GW2A-18C -o out.fs out_pnr.json
openFPGALoader -b tangnano20k out.fs          # SRAM load, nothing is written to flash
```

`rom.hex` is the base name of the `make_rom.py --words` output (the
`.b0` ... files must exist next to it). The tool rewrites the
`INIT_RAM_00` ... `INIT_RAM_3F` parameters of the ROM's block RAM cells
(`u_jvm.g_bram.u_rom.g_blk[N]`). Each 288-bit row holds 8 words at a 36-bit
stride, with the data in bits 31:0 of each slot.

Limits:

- The new image may not need more 2 KB blocks than the routed design has;
  blocks that held only padding were removed by synthesis. The tool stops
  with a message in that case.
- The bitstream's `natives.vh` must match the image's `Rt` (see
  natives.py).

Check: patching a design with its own `rom.hex` reproduces the original
bitstream byte for byte.

Related: `make ROMDUMP=1 PROG=...` builds a small design that sends the
whole 72 KB ROM over the UART as hex, to check what the block RAMs return
on the board.

### gowin_pack.py

```
python3 tools/gowin_pack.py -d GW2A-18C -o out.fs out_pnr.json   # same options as gowin_pack
```

apycula 0.33 fails with `UnboundLocalError: ... 'offx'` on GW2A designs
that use the left-hand rPLL (X0Y45): its `get_pll_bels` handles only the
right-hand one. The HDMI build uses both PLLs (system and pixel clock), and
nextpnr may put either one on the left. The script replaces that method at
run time (stepping right from the left PLL, as apycula does for the
GW1N-9) and then runs `gowin_pack` unchanged; the installed package is not
modified. Verified on the board: the JVM runs from the left PLL.

## Test tools

### core_test.py

Runs Java test programs on the simulated JVM (`sim/tb_core.v`) and compares
the console output with the host JVM. `make sim-core` calls it.

```
python3 tools/core_test.py --build build --vvp build/tb_core.vvp \
    [--vvp-flash build/tb_core_flash.vvp | --flash] [-j 4] java/tests/core/*.java
make sim-core CORE_TESTS="java/tests/core/Enums.java java/tests/core/Gpio.java"
```

Each test goes through these steps:

1. Compile it against the runtime library and desugar it with
   `lambdas.py`.
2. Run it on the host JVM with the stand-ins in `java/host` to get the
   expected output.
3. Pack a ROM image: `tinyjvm/Rt` first, then the test, then the library
   classes it reaches.
4. Run the testbench and compare the console output byte for byte.

Run results go to `build/core_test/run/<Test>/`:

- `core_out.txt`: the console output;
- `ROM.BIN` and `core_test/rom.hex*`: the image;
- `sd.img`: the card image.

| Option | Effect |
|---|---|
| `--build DIR` | build directory |
| `--vvp FILE` | the compiled testbench (block-RAM ROM) |
| `--vvp-flash FILE` | testbench built with `-DFLASH_ROM`: images larger than 72 KB run on it |
| `--flash` | run every image from the SPI flash model (`make sim-core CORE_FLASH=1`) |
| `-j N` | simulations in parallel (default: up to 4) |

Results are printed in the order of the command line. A long test holds
back the lines of the tests after it, even when those have finished.

Markers in a test's source:

| Marker | Meaning |
|---|---|
| `// EXPECT_PANIC: n` | the test must halt with panic n; for 13 (uncaught exception) the `Exception in thread "main" <class>` line must name the host's class (messages are not compared) |
| `// UART_IN: text` | text (with `\n` escapes) on the serial input; the host JVM gets it on stdin |
| `// SD_DATA` | boots from the ROM with a card holding `DATA/HELLO.TXT` and `DATA/BIG.BIN`; the host runs in a directory with the same files |
| `// SD_BOOT` | boots from the simulated card: the ROM holds `Rt` and `Boot`, the card `BOOT.CFG` and `CLASSES.PAK` (cycle limit 150 M) |
| `// HOST_OPTS: options` | options for the host JVM, e.g. `-Xmx16m` |
| `// I2S_CHECK` | the test prints `i2s <frames> <sum>`; the testbench's I2S receiver must report the same |
| `// KM_IN: 57AB01 ...` | hex bytes (all such lines, concatenated) sent by the testbench's CH9350 model on GPIO 8 once the program enables the receiver (io 26), paced so the receiver's 16-word FIFO never overflows; the host stand-in gets them as `-Dkm.in=` |
| `// MAX_CYCLES: n` | cycle limit for a long test (default 20 M; Gfx, StackOverflow, Threads) |
| `// FB_CHECK` | the testbench hashes frame buffer 1 at the end (`+fbsum`, `fb <hash>`); it must equal the hash of the host stand-in's blitter emulation |

The environment variable `CORE_PLUSARGS` passes extra plusargs to every
simulation, for example `CORE_PLUSARGS=+ring`. The testbench's debug
plusargs are:

| Plusarg | Output |
|---|---|
| `+trace=N` | class, method entry and pc every N cycles |
| `+calls=N` | every change of the current method from cycle N on |
| `+ring` | the last 64 method changes, printed at the end (halt or timeout) |
| `+ring_stop=<entry>` | freezes the ring when the method with this entry address (decimal) is entered |
| `+max_cycles=N` | cycle limit |
| `+iotrace` | I/O bus accesses (address, value, answer; up to 400 lines, repeats of one address shown once) |
| `+kmtrace` | bytes and frames of the CH9350 receiver |

`make sim-core CORE_JOBS=n` runs n simulations in parallel (default up to 4).

Method entries are byte addresses in the method tables. For `tinyjvm/Rt`,
`(entry - base) / 32` is the method index in `Rt.class`. Find `base` with
`+calls=0`: the first method called is `Rt.start`, index 14.

### loader_ref.py

Reference model for `rtl/class_loader.v`, used by `make sim-loader`.

```
python3 tools/loader_ref.py --dump loader_dump.txt [--status status.txt] [--javap] classes...
```

It parses the classes (in load order) independently and replays the
loader's allocation. It then compares every word the loader wrote with the
SDRAM dump from `sim/tb_loader.v` (`aaaaaa dddddddd` per line): the class
table, class records, raw bytes, constant pool, interface, field, bitmap
and method tables. `--javap` also cross-checks its own parse against
`javap -v`.

### muldiv_vectors.py

Writes test vectors for `rtl/muldiv.v` with Java semantics (`imul`, `idiv`,
`irem`: truncating division, division by zero flagged, `MIN_VALUE / -1`
wraps). Edge values and random operands, one line per case in hex:
`op a b expected div0`.

```
python3 tools/muldiv_vectors.py build/muldiv_vectors.txt
```

## External tools

| Tool | Used for |
|---|---|
| `javac` / `java` (JDK 11 or newer) | compiling with `--release 8`; the host JVM gives the expected test output |
| `yosys` | synthesis (`synth_gowin -nowidelut`) |
| `nextpnr-himbaechel` | place and route for the GW2AR-18 |
| `gowin_pack` (apycula) | bitstream, through `tools/gowin_pack.py` (same options; replaces apycula 0.33's GW2A PLL cell lookup at run time, which fails for the left-hand PLL) |
| `openFPGALoader` | loading the board (SRAM, or flash with `-f`) |
| `iverilog` / `vvp` | all simulations |
| `mkfs.vfat`, `mtools` | SD card images |
| `fsck.vfat` | checking card images after FAT32 writes (by hand) |
