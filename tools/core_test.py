#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Phil Schatzmann
"""Run Java test programs on the simulated JVM (sim/tb_core.v).

For each test: compile it against the runtime library, run it on the host
JVM (with java/host stand-ins for the natives) to get the expected output,
pack it into a ROM image after tinyjvm/Rt (class 0) and before the
runtime-library classes it can reach, run
the testbench and compare the console output. A test that must halt with a
panic says so in a comment: "// EXPECT_PANIC: n"; its expected output is
the host's stdout (which stops at the corresponding exception). For panic
13 (uncaught exception) the output must continue with the runtime's
'Exception in thread "main" <class>...' line, with the class the host
reports on stderr (messages are not compared: the JDK's carry details such
as the array index that the runtime does not have).

A test marked "// UART_IN: text" gets text (with \\n escapes) on its serial
input, and the host JVM gets it on stdin. A test marked "// SD_DATA" boots
from the ROM with a card holding DATA/HELLO.TXT and DATA/BIG.BIN (the host
JVM runs in a directory with the same files).
"// KM_IN: 57 AB 01 ..." lines (hex bytes, concatenated) are sent by the
testbench's CH9350 model on GPIO 8 once the program enables io 26; the host
JVM gets them as -Dkm.in=<hex> (java/host/tinyjvm/Io.java parses them).
A test marked "// FB_CHECK" draws with the blitter (tinyjvm.Video, tinyjvm.gui):
the testbench hashes frame buffer 1 at the end ("fb <hash>", +fbsum) and
the host stand-in (java/host/tinyjvm/Io.java, which emulates the blitter)
writes the hash of its own rendering; both must agree.
"// HOST_OPTS: options" are passed to the host JVM (e.g. -Xmx16m).
"// MAX_CYCLES: n" raises the testbench's cycle limit for a long test.
A test marked "// I2S_CHECK" prints "i2s <frames> <sum>" for the audio it
wrote; the testbench's I2S receiver must report the same (silent frames are
not counted, samples are summed as 16-bit unsigned).
A test marked "// SD_BOOT" boots from the simulated SD card: the ROM holds
tinyjvm/Rt and java/boot/Boot.java (with the library classes they reach),
and the card image (tools/make_sd_image.sh) holds /BOOT.CFG naming the test
and /CLASSES.PAK with every test and library class (make_boot_card.py).

    tools/core_test.py --build build --vvp build/tb_core.vvp [-j 4] java/tests/core/*.java
"""
import argparse
import concurrent.futures
import glob
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "tools"))
import lambdas  # noqa: E402
import make_boot_card  # noqa: E402
import pack_classes  # noqa: E402
ROM_BYTES = 73728                       # block-RAM boot ROM (jvm_system ROM_BYTES)
JAVAC = ["javac", "--release", "8", "-nowarn", "-Xlint:-options", "-g:none"]


SD_MAX_CYCLES = 150_000_000                    # cycle limit of SD_BOOT tests


def run(cmd, **kw):
    return subprocess.run(cmd, check=True, **kw)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--build", default="build")
    ap.add_argument("--vvp", default="build/tb_core.vvp")
    ap.add_argument("--flash", action="store_true",
                    help="boot image from the SPI flash model (testbench built with -DFLASH_ROM): "
                         "core_test/flash.hex, no 72 KB limit")
    ap.add_argument("--vvp-flash",
                    help="testbench built with -DFLASH_ROM, used for images larger than the "
                         "block-RAM ROM")
    ap.add_argument("-j", "--jobs", type=int, default=min(4, os.cpu_count() or 1),
                    help="simulations run in parallel")
    ap.add_argument("tests", nargs="+")
    a = ap.parse_args()

    work = os.path.abspath(os.path.join(a.build, "core_test"))
    lib, host, cls = (os.path.join(work, d) for d in ("lib", "host", "classes"))
    for d in (lib, host, cls):
        os.makedirs(d, exist_ok=True)
    libsrc = sorted(glob.glob(os.path.join(ROOT, "java/lib/**/*.java"), recursive=True))
    hostsrc = sorted(glob.glob(os.path.join(ROOT, "java/host/**/*.java"), recursive=True))
    run(JAVAC + ["-d", lib] + libsrc)
    # host build: the library with the host stand-ins replacing the natives
    hostnames = {os.path.relpath(p, os.path.join(ROOT, "java/host")) for p in hostsrc}
    # (java/lib/java/*: our java.lang etc.; the host uses the JDK's)
    run(JAVAC + ["-d", host] + hostsrc +
        [p for p in libsrc if os.path.relpath(p, os.path.join(ROOT, "java/lib")) not in hostnames
         and not os.path.relpath(p, os.path.join(ROOT, "java/lib")).startswith("java" + os.sep)])
    lambdas.desugar_dir(lib)                    # invokedynamic -> generated classes
    lambdas.desugar_dir(host)
    rt = os.path.join(lib, "tinyjvm", "Rt.class")
    boot_cls = None
    sd_tests = set()
    i2s_tests = set()                           # "// I2S_CHECK": audio output compared
    cycles = {}                                 # "// MAX_CYCLES: n": name -> limit
    fb_tests = {}                               # "// FB_CHECK": name -> host frame buffer hash
    sdlib = None                                # stripped library classes for SD cards
    libclasses = sorted(p for p in glob.glob(os.path.join(lib, "**/*.class"), recursive=True)
                        if p != rt)

    # card data for "// SD_DATA" tests; the host JVM runs in this directory, so
    # relative paths ("DATA/HELLO.TXT") name the same files on both sides
    sddata = os.path.join(work, "sddata")
    os.makedirs(os.path.join(sddata, "DATA"), exist_ok=True)
    data_files = {"DATA/HELLO.TXT": b"Hello from the SD card\nsecond line\n",
                  "DATA/BIG.BIN": bytes((i * 7 + (i >> 8)) & 255 for i in range(5000))}
    for rel, content in data_files.items():
        open(os.path.join(sddata, rel), "wb").write(content)

    failed = []
    flash_tests = set()                 # images over ROM_BYTES, run with --vvp-flash
    jobs = []                           # (name, run dir, expected, uncaught, panic code)
    for src in a.tests:                 # compile, host run, ROM image: one by one
        name = os.path.splitext(os.path.basename(src))[0]
        m = re.search(r"EXPECT_PANIC:\s*(\d+)", open(src).read())
        want_code = int(m.group(1)) if m else 0
        sd_boot = "SD_BOOT" in open(src).read()
        if sd_boot:
            sd_tests.add(name)
        if "I2S_CHECK" in open(src).read():
            i2s_tests.add(name)
        tcls = os.path.join(cls, name)              # this test's classes only
        os.makedirs(tcls, exist_ok=True)
        run(JAVAC + ["-cp", lib, "-d", tcls, src])
        lambdas.desugar_dir(tcls)               # (the host runs the desugared classes too)
        # java.base only: javax.sound.sampled then comes from our library (host stand-ins below it)
        src_text = open(src).read()
        um = re.search(r"UART_IN:\s*(.*)", src_text)       # serial input, \n escapes
        uart_in = um.group(1).rstrip().replace("\\n", "\n").encode() if um else b""
        sd_data = "SD_DATA" in src_text
        cm = re.search(r"^// MAX_CYCLES:\s*(\d+)", src_text, re.M)
        if cm:
            cycles[name] = int(cm.group(1))
        hm = re.search(r"HOST_OPTS:\s*(.*)", src_text)      # e.g. -Xmx16m
        host_opts = hm.group(1).split() if hm else []
        fb_file = os.path.join(work, name + ".fb")
        if "FB_CHECK" in src_text:
            host_opts = host_opts + ["-Dfb.out=" + fb_file]
        km_in = bytes.fromhex("".join(re.findall(r"KM_IN:\s*(.*)", src_text)))
        if km_in:
            host_opts = host_opts + ["-Dkm.in=" + km_in.hex()]
        r = subprocess.run(["java", "--limit-modules", "java.base"] + host_opts + ["-cp", f"{host}:{tcls}", name],
                           capture_output=True, input=uart_in, cwd=sddata)
        if (r.returncode != 0) != (want_code != 0):
            print(f"{name}: host JVM exit code {r.returncode}, expected panic {want_code}")
            failed.append(name)
            continue
        expected = r.stdout
        if "FB_CHECK" in src_text:
            fb_tests[name] = open(fb_file).read().strip() if os.path.exists(fb_file) else "?"
        uncaught = b""
        if want_code == 13:
            um = re.search(rb'Exception in thread "main" [\w.$]+', r.stderr)
            uncaught = um.group(0) if um else b"?"
        open(os.path.join(work, name + ".expected"), "wb").write(expected)
        main_cls = os.path.join(tcls, name + ".class")
        others = sorted(p for p in glob.glob(os.path.join(tcls, "**/*.class"), recursive=True)
                        if p != main_cls)
        # each test runs in its own directory: the testbench reads
        # core_test/rom.hex and writes core_out.txt relative to it
        rdir = os.path.join(work, "run", name)
        os.makedirs(os.path.join(rdir, "core_test"), exist_ok=True)
        rom_bin = os.path.join(rdir, "ROM.BIN")
        sd_img = os.path.join(rdir, "sd.img")
        if sd_boot:
            if boot_cls is None:
                bdir = os.path.join(work, "boot")
                os.makedirs(bdir, exist_ok=True)
                run(JAVAC + ["-cp", lib, "-d", bdir, os.path.join(ROOT, "java/boot/Boot.java")])
                boot_cls = os.path.join(bdir, "Boot.class")
                sdlib = make_boot_card.collect([lib])   # stripped, once for all tests
            run([sys.executable, os.path.join(ROOT, "tools/pack_classes.py"), "-o", rom_bin, rt,
                 boot_cls, "--whole", "--lib"] + libclasses, stdout=subprocess.DEVNULL)
            cfg = os.path.join(rdir, "BOOT.CFG")
            open(cfg, "w").write(name + "\n")
            pak = os.path.join(rdir, "CLASSES.PAK")
            make_boot_card.write_pak(pak, make_boot_card.collect([tcls]) + sdlib)
            run([os.path.join(ROOT, "tools/make_sd_image.sh"), sd_img, f"{cfg}:/BOOT.CFG",
                 f"{pak}:/CLASSES.PAK"], stdout=subprocess.DEVNULL)
        elif sd_data:                               # data files only, the ROM boots the test
            run([os.path.join(ROOT, "tools/make_sd_image.sh"), sd_img] +
                [f"{os.path.join(sddata, rel)}:/{rel}" for rel in data_files], stdout=subprocess.DEVNULL)
        else:
            open(sd_img, "wb").close()              # no card content
        if not sd_boot:
            run([sys.executable, os.path.join(ROOT, "tools/pack_classes.py"), "-o", rom_bin, rt,
                 main_cls] + others + ["--lib"] + libclasses, stdout=subprocess.DEVNULL)
        big = os.path.getsize(rom_bin) > ROM_BYTES and a.vvp_flash and not a.flash
        if big:                                     # too large for block RAM: from the flash model
            flash_tests.add(name)
        if a.flash or big:                          # one byte per line for the flash model
            with open(os.path.join(rdir, "core_test", "flash.hex"), "w") as fh:
                fh.write("\n".join(f"{b:02x}" for b in open(rom_bin, "rb").read()) + "\n")
        else:
            run([sys.executable, os.path.join(ROOT, "tools/make_rom.py"), rom_bin,
                 os.path.join(rdir, "core_test", "rom.hex"), "--size", str(ROM_BYTES), "--words"],
                stdout=subprocess.DEVNULL)
        uin = os.path.join(rdir, "uart_in.txt")
        if uart_in:
            open(uin, "wb").write(uart_in)
        elif os.path.exists(uin):
            os.remove(uin)
        kin = os.path.join(rdir, "km_in.txt")      # one hex byte per line
        if km_in:
            open(kin, "w").write("".join(f"{b:02x}\n" for b in km_in))
        elif os.path.exists(kin):
            os.remove(kin)
        jobs.append((name, rdir, expected, uncaught, want_code))

    vvp = os.path.abspath(a.vvp)

    def simulate(job):
        cmd = ["vvp", "-n", os.path.abspath(a.vvp_flash) if job[0] in flash_tests else vvp]
        cmd += os.environ.get("CORE_PLUSARGS", "").split()   # e.g. +ring (sim/tb_core.v)
        if job[0] in fb_tests:
            cmd.append("+fbsum")
        if job[0] in cycles:
            cmd.append(f"+max_cycles={cycles[job[0]]}")
        elif job[0] in sd_tests:          # class loading from the card takes long
            cmd.append(f"+max_cycles={SD_MAX_CYCLES}")
        return subprocess.run(cmd, cwd=job[1], capture_output=True, text=True).stdout

    with concurrent.futures.ThreadPoolExecutor(max_workers=a.jobs) as pool:
        logs = pool.map(simulate, jobs)
        for (name, rdir, expected, uncaught, want_code), log in zip(jobs, logs):
            open(os.path.join(work, name + ".log"), "w").write(log)
            out = os.path.join(rdir, "core_out.txt")
            got = open(out, "rb").read() if os.path.exists(out) else b""
            open(os.path.join(work, name + ".out"), "wb").write(got)
            cm = re.search(r"halted with code (\d+)", log)
            code = int(cm.group(1)) if cm else (0 if "PASS tb_core" in log else -1)
            stats = re.search(r"run (\d+) cycles", log)
            if uncaught:                    # stdout, then the exception line
                rest = got[len(expected):]
                same = (got.startswith(expected) and rest.startswith(uncaught)
                        and rest[len(uncaught):len(uncaught) + 1] in (b":", b"\n"))
            else:
                same = got == expected
            ok = same and code == want_code and (code != 0 or "PASS tb_core" in log)
            if ok and name in i2s_tests:   # what the program wrote = what the receiver decoded
                wrote = re.search(rb"^i2s (\d+) (\d+)$", got, re.M)
                heard = re.search(r"^i2s (\d+) (\d+)$", log, re.M)
                ok = bool(wrote and heard and wrote.groups() == tuple(g.encode() for g in heard.groups()))
                if not ok:
                    print(f"    i2s: program {wrote.group(0) if wrote else None}, "
                          f"receiver {heard.group(0) if heard else None}")
            if ok and name in fb_tests:    # the blitter drew what the host emulation drew
                fm = re.search(r"^fb ([0-9a-f]{8})$", log, re.M)
                ok = bool(fm) and fm.group(1) == fb_tests[name]
                if not ok:
                    print(f"    fb: testbench {fm.group(1) if fm else None}, host {fb_tests[name]}")
            print(f"{name}: {'ok' if ok else 'FAIL'} ({len(got)} bytes, code {code}, "
                  f"{stats.group(1) if stats else '?'} cycles)", flush=True)
            if not ok:
                failed.append(name)
                for line in log.splitlines()[-4:]:
                    print("   ", line)
    if failed:
        print("FAIL core tests:", " ".join(failed))
        sys.exit(1)
    print(f"PASS core tests ({len(a.tests)})")


if __name__ == "__main__":
    main()
