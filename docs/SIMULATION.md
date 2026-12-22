# Simulation and tests

```sh
make sim                   # every testbench, the core tests included
make sim-core              # the Java test programs on the simulated system
make sim-core CORE_TESTS=java/tests/core/Strings.java   # one test
```

## Unit testbenches

`make sim-<name>` runs one of the iverilog testbenches in `sim/` (`make sim`
runs them all): UART smoke test,
SDRAM controller with a chip model (including the video page-burst and
burst-write ports), memory bridge, SDRAM self-test, SPI master with an SD
card model, I2S output, multiplier/divider, boot byte source and class
loader (checked word by word against a Python reference and `javap`), the
CH9350 keyboard/mouse receiver (`km`), the TMDS encoder and video timing
(`tmds`, decodes a whole frame), the video scanout (`video`, two frames
compared pixel by pixel) and the blitter (`blit`).

## Core tests

`make sim-core` compiles each program in `java/tests/core`, runs it on the
host JVM to get the expected output (`java/host` stands in for the natives
there), packs it into a boot image and simulates the whole system: class
loader, core with the Java runtime, SDRAM, UART. The console output must
match the host byte for byte.

- A test that must stop with a panic declares it with a comment such as
  `// EXPECT_PANIC: 2`; for an uncaught exception (panic 13) the exception
  line must name the same class as the host's. Other markers (SD card
  images, audio and GPIO checks) are described in [TOOLS.md](TOOLS.md).
- Images up to 72 KB boot from a simulated block-RAM ROM, larger ones from
  a simulated SPI flash; `CORE_FLASH=1` boots all of them from the flash.
- By default a behavioural SDRAM (`sim/sdram_fast.v`) is used, about twice
  as fast; `CORE_SDRAM=model` uses the real controller with the chip model.
- The simulated heap is 256 KB, so the tests exercise the garbage
  collector.

The simulations run four at a time (`CORE_JOBS=n` for fewer). iverilog
manages a few thousand cycles per second, so a test takes minutes and the
whole suite several hours. The cycle limit is 20 M; the slow tests (Gfx with
its font tables, StackOverflow and Threads with the SDRAM stack) raise it
with a `// MAX_CYCLES:` comment.
Simulation options (`+trace`, `+calls`, `+max_cycles=`, ...) for debugging
are listed in [TOOLS.md](TOOLS.md).
