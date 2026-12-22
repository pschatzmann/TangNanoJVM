# Installing the prerequisites

This page lists everything needed to build TangNanoJVM, run its
simulations and load the Tang Nano 20K, and shows how to install it. The
commands are for Debian, Ubuntu and their derivatives. The project was
developed on Linux Mint 22.3 (Ubuntu 24.04 base); other Linux
distributions work with their own package names.

## What is needed

| Tool | Needed for | Tested version |
|---|---|---|
| `make` | every build and test target | GNU Make 4.3 |
| `yosys` | synthesis | 0.33 |
| `nextpnr-himbaechel` with the Gowin uarch | place and route | nextpnr-0.11.1 |
| apycula (`gowin_pack`) | bitstream; also the chip database for nextpnr | 0.33 |
| `openFPGALoader` | loading the board | 0.12.0 |
| `iverilog` / `vvp` | all simulations | 12.0 |
| JDK 9 or newer (`javac`, `java`, `javap`) | compiling with `--release 8`; the host JVM gives the expected test output | 21 |
| Python 3 | all scripts in `tools/` (standard library only) | 3.13 |
| `mkfs.vfat`, `fsck.vfat` (dosfstools) | SD card images, checking them | |
| `mcopy`, `mmd` (mtools) | copying files into SD card images | |
| `git` | getting the sources (and nextpnr) | |

A JDK 8 is not enough: the build compiles with `javac --release 8`, an
option that only JDK 9 and newer have.

Not everything is needed for every task:

- **Simulation only** (`make sim`, `make sim-core`): make, iverilog, the
  JDK, Python 3, dosfstools and mtools. No board, yosys or nextpnr.
- **Bitstreams:** additionally yosys, nextpnr-himbaechel and apycula.
- **Loading the board:** additionally openFPGALoader and access to the
  USB device.

## Option A: distribution packages plus nextpnr from source

### 1. Packages

```
sudo apt update
sudo apt install make git python3 python3-pip python3-venv \
    default-jdk iverilog yosys openfpgaloader dosfstools mtools
```

Ubuntu 24.04 provides yosys 0.33, iverilog 12 and openFPGALoader 0.12, the
versions the project was tested with. `default-jdk` installs a current
OpenJDK; any JDK from 9 on works.

The Ubuntu `nextpnr` packages do not include the himbaechel Gowin backend
for the GW2AR-18, so build nextpnr yourself (step 3).

### 2. apycula

apycula provides `gowin_pack` and the Gowin chip database that nextpnr
needs at build time. Install it into a virtual environment, so the system
Python stays untouched:

```
python3 -m venv ~/venvs/gowin
~/venvs/gowin/bin/pip install apycula
```

Put `~/venvs/gowin/bin` on your `PATH`, or activate the environment before
building, so that `gowin_pack` and the `python3` that nextpnr's build
uses both see apycula:

```
source ~/venvs/gowin/bin/activate
```

### 3. nextpnr-himbaechel with the Gowin uarch

```
sudo apt install cmake g++ libboost-dev libboost-filesystem-dev \
    libboost-thread-dev libboost-program-options-dev libboost-iostreams-dev \
    libeigen3-dev python3-dev

source ~/venvs/gowin/bin/activate          # cmake must find apycula
git clone --recursive https://github.com/YosysHQ/nextpnr.git
cd nextpnr
cmake -B build -DARCH=himbaechel -DHIMBAECHEL_UARCH=gowin
cmake --build build -j$(nproc)
sudo cmake --install build                 # or link build/nextpnr-himbaechel into ~/bin
```

The build generates the chip databases from apycula, so it takes a while.
If nextpnr later rejects the design with chip-database errors, the apycula
and nextpnr versions do not match: update both, or rebuild nextpnr after
changing apycula.

## Option B: OSS CAD Suite

The [OSS CAD Suite](https://github.com/YosysHQ/oss-cad-suite-build/releases)
is a prebuilt bundle. It contains yosys, `nextpnr-himbaechel` with Gowin
support, apycula (`gowin_pack`), iverilog and openFPGALoader. Download the
archive for your platform, unpack it and load its environment in every
shell you build from:

```
tar xzf oss-cad-suite-linux-x64-*.tgz -C ~/tools
source ~/tools/oss-cad-suite/environment
```

You still need `make`, a JDK, Python 3, dosfstools and mtools from your
distribution:

```
sudo apt install make git default-jdk python3 dosfstools mtools
```

The bundle carries newer tool versions than the tested ones in the table.
They should work, but the known toolchain quirks (see
[MEMORY_MAP.md](MEMORY_MAP.md), "Block RAM rule") were found with the
versions above.

## Board access

openFPGALoader talks to the board's on-board debugger (BL616) over USB,
and the console runs on its second serial port (usually `/dev/ttyUSB1`).

- **Serial port:** add yourself to the `dialout` group, then log out and in
  again:

  ```
  sudo usermod -aG dialout $USER
  ```

- **USB without sudo:** openFPGALoader ships udev rules. When it only works
  with `sudo`, install them from its source tree
  (`99-openfpgaloader.rules`) into `/etc/udev/rules.d/`, then run
  `sudo udevadm control --reload && sudo udevadm trigger`.

## Checking the installation

```
make --version | head -1
yosys -V
nextpnr-himbaechel --version
gowin_pack -h | head -1
openFPGALoader -V
iverilog -V | head -1
javac -version
python3 --version
mkfs.vfat --help 2>&1 | head -1
mcopy -V | head -1
```

Then, from the repository root:

```
make sim-muldiv        # quick: iverilog and Python work
make sim-core CORE_TESTS=java/tests/core/Arith.java   # JDK, tools/, the whole core
make JVM=1             # synthesis, place and route, bitstream (about an hour or more)
make flash-image PROG=java/examples/FibOut.java   # boot image to the SPI flash
make JVM=1 prog        # load the bitstream into the board's SRAM
```

`make sim-core` with all tests takes several hours; see
[TOOLS.md](TOOLS.md) for the test runner and the other scripts.
