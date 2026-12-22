# Building and running

Install the tools first: [INSTALL.md](INSTALL.md).

## Bitstream and program

The JVM reads its boot image (the program plus the runtime library in
`java/lib`) from the on-board SPI flash at `0x100000`, above the bitstream,
which is not touched. The bitstream does not depend on the program:

```sh
make JVM=1 prog                                   # once: build and load the bitstream (SRAM)
make flash-image PROG=java/examples/FibOut.java   # per program: image to the flash
make JVM=1 prog                                   # reload: the image is read at reset
```

- The program's main class becomes class 0. The image can be about 1 MB
  (the class area in SDRAM is 3 MB).
- The image is read at reset, so load the bitstream again after writing a
  new image; writing the flash can also make the FPGA restart from the
  bitstream stored in the flash.
- To boot at power-up, store the bitstream itself in the flash:
  `make JVM=1 flash`.
- Building the bitstream (synthesis, place and route) takes about an hour.

## Output and status

Open the board's second serial port (on Linux usually `/dev/ttyUSB1`) at
115200 baud, 8N1. Example output of `java/examples/FibOut.java`:

```
0
1
1
2
...
6765
```

The LEDs show: 0 classes loaded, 1 running, 2 halted, 3 halted with a
panic, 5 SDRAM calibration failed. A runtime error prints
`!PANIC code op pc` (codes in `rtl/jvm_console.v`).

## Running from an SD card

The boot image then holds the runtime and `java/boot/Boot.java`, which mounts
the card, reads the main class name from `/BOOT.CFG` and loads every class
it needs from `/CLASSES.PAK`:

```sh
make flash-image PROG=java/boot/Boot.java         # boot program (once)
make JVM=1 prog
make card APP=java/examples/Features.java         # build/card: sd.img and files/
```

Copy `BOOT.CFG` and `CLASSES.PAK` from `build/card/files` to the root of a
FAT32 card (other files on the card are left alone), or write
`build/card/sd.img` to a whole card with `dd`. Without a card, `Boot`
prints `Boot: no SD card`; without the files, `Boot: no /BOOT.CFG`.
Loading takes under 1 ms per 512-byte sector.

## Boot image in block RAM

`make JVM=1 FLASH= PROG=...` builds the program into a block-RAM boot ROM
instead. The ROM holds at most 72 KB, takes up to 36 block RAMs, and every
program needs a new bitstream; `tools/patch_rom.py` can swap images into a
routed design without a new place and route (see [TOOLS.md](TOOLS.md)).

## HDMI

```sh
make HDMI_TEST=1                      # colour bars and a moving square on the HDMI socket, nothing else
make JVM=1 HDMI=1                     # the JVM with video: tinyjvm.Video, tinyjvm.gui
make flash-image PROG=java/examples/gui/Launcher.java   # the TinyJVM UI demos
```

The HDMI build is full (86 % of the LUTs): it has no audio engine
(`tinyjvm.Audio` drops the samples) and the LEDs are only on or off. If
nextpnr reports "Unable to find legal placement" or a hold violation after
a change, try another `SEED=`. Packing goes through `tools/gowin_pack.py`
(apycula 0.33 fails on designs that use the left-hand PLL, which the HDMI
build needs).

The video output is 640 x 480 at 60 Hz (DVI signalling, so any HDMI
monitor shows it). A USB keyboard and mouse connect through a CH9350L
module in working state 2 (S0 low) at 115200 baud: its TXD goes to header
GPIO 0 (pin 73; `Canvas.setInputPin` or `tinyjvm.Hid.begin` for another),
its RXD to GND, and it is powered from the board's 5 V. The fonts in
`java/lib/tinyjvm/gui/Lato*.java` are generated from TinyFonts with
`tools/fonts.py`.

## Other builds

```sh
make                       # SDRAM self-test (prints pass/fail lines on the UART)
make SMOKE=1               # UART/LED smoke test
make ROMDUMP=1             # debug: dump the 72 KB block-RAM boot ROM over the UART (hex)
make BAUD=921600 ...       # another UART speed
make BUILD=dir ...         # another build directory (default build/)
```
