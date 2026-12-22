# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Phil Schatzmann
# TangNanoJVM - Java bytecode engine in Verilog for the Tang Nano 20K.
# Open source flow: yosys -> nextpnr-himbaechel -> gowin_pack -> openFPGALoader
#
#   make            build the bitstream (build/jvm.fs)
#   make load       load into SRAM (lost at power off)
#   make prog       same as load
#   make flash      write to the onboard SPI flash (persistent)
#   make sim        run all iverilog testbenches
#   make BAUD=921600 ...  use another UART speed
#   make SMOKE=1    build the step 1 UART/LED smoke test instead
#   make ROMDUMP=1  debug: dump the first 4 KB of the boot ROM over the UART
#   make JVM=1      build the JVM system; it reads its boot image from the
#                   SPI flash at FLASH_ADDR (the bitstream does not depend on
#                   PROG; no size limit; no block RAM used for it)
#   make flash-image PROG=...  write PROG's boot image to the SPI flash at
#                   FLASH_ADDR (the bitstream at 0 is not touched; default
#                   PROG java/examples/FibOut.java; output on the UART)
#   make JVM=1 FLASH=  build PROG into a block-RAM boot ROM instead (at most
#                   72 KB, uses up to 36 BSRAM; leaves 1 BSRAM free)

DEVICE  = GW2AR-LV18QN88C8/I7
FAMILY  = GW2A-18C
BAUD   ?= 115200
FREQ   ?= 54
# placement seed: try another one if routing fails ("Failed to find a route")
SEED   ?= 7
CST     = constraints/tangnano20k.cst
BUILD   = build

SMOKE  ?=
HDMI_TEST ?=
HDMI   ?=
# NOCAL=1: fixed SDRAM read capture point instead of calibration (smaller, but
# failed on the board: calibration picks different points per placement)
NOCAL  ?=
JVM    ?=
PROG   ?= java/examples/FibOut.java
ROMDUMP ?=
FLASH  ?= 1
FLASH_ADDR = 0x100000
DEFS    = -DBAUD=$(BAUD) $(if $(HDMI_TEST),-DHDMI_TEST) $(if $(HDMI),-DHDMI) $(if $(NOCAL),-DSDRAM_NOCAL) $(if $(SMOKE),-DSMOKE) $(if $(JVM),-DJVM) $(if $(ROMDUMP),-DROMDUMP) \
          $(if $(JVM),$(if $(FLASH),-DFLASH))
# the block-RAM boot ROM (JVM=1 FLASH=, or ROMDUMP=1)
BRAM_ROM = $(if $(ROMDUMP),1,$(if $(JVM),$(if $(FLASH),,1)))

# JVM system without the SDRAM controller, bridge and uart_tx
JVM_RTL = rtl/jvm_system.v rtl/jvm_core.v rtl/jvm_stack.v rtl/muldiv.v \
          rtl/jvm_console.v rtl/class_loader.v rtl/rom_src.v rtl/byte_src_mux.v \
          rtl/spi_master.v rtl/i2s_out.v rtl/flash_src.v rtl/km_rx.v \
          rtl/video.v rtl/blitter.v rtl/hdmi_out.v rtl/tmds_enc.v

RTL_MAIN = rtl/top.v rtl/pll.v rtl/smoke.v rtl/uart_rx.v rtl/uart_tx.v \
      rtl/sdram_ctrl.v rtl/mem_bridge.v rtl/sdram_selftest.v rtl/selftest_sys.v \
      $(if $(JVM),$(JVM_RTL)) $(if $(HDMI),rtl/hdmi_phy.v) $(if $(ROMDUMP),rtl/rom_dump.v rtl/rom_src.v)
HDMI_RTL = rtl/hdmi_out.v rtl/tmds_enc.v rtl/hdmi_phy.v
# HDMI_TEST=1: colour bars on the HDMI socket (rtl/hdmi_test.v), nothing else
RTL = $(if $(HDMI_TEST),rtl/hdmi_test.v $(HDMI_RTL),$(RTL_MAIN))

# -g:none: no debug attributes (the ROM is the scarce resource)
JAVAC    = javac --release 8 -nowarn -Xlint:-options -g:none
LIB_JAVA = $(sort $(shell find java/lib -name '*.java'))

IVERILOG = iverilog -g2012 -Wall -Wno-timescale -Wno-sensitivity-entire-array

all: $(BUILD)/jvm.fs

$(BUILD)/jvm.json: $(RTL) Makefile $(BUILD)/options $(if $(JVM)$(ROMDUMP),rtl/natives.vh) \
                   $(if $(BRAM_ROM),$(BUILD)/rom/rom.hex) | $(BUILD)
	yosys -q -l $(BUILD)/yosys.log -p "read_verilog -Irtl $(DEFS) \
	  $(if $(BRAM_ROM),$(BUILD)/rom/rom_path.vh) $(RTL); \
	  synth_gowin -nowidelut -top top; simplemap t:\$$buf; opt_clean; \
	  tee -o $(BUILD)/utilization.txt stat; write_json $@"

$(BUILD)/jvm_pnr.json: $(BUILD)/jvm.json $(CST)
	nextpnr-himbaechel --json $< --write $@ --device $(DEVICE) \
	  --vopt family=$(FAMILY) --vopt cst=$(CST) --freq $(FREQ) --seed $(SEED) \
	  --log $(BUILD)/nextpnr.log --report $(BUILD)/report.json

$(BUILD)/jvm.fs: $(BUILD)/jvm_pnr.json
	PYTHONWARNINGS="ignore::UserWarning" python3 tools/gowin_pack.py -d $(FAMILY) -o $@ $<

$(BUILD):
	mkdir -p $@

# boot ROM for JVM=1: tinyjvm/Rt (class 0), PROG's classes (main class
# first) and the rest of the runtime library; rom.hex only changes when its
# content does
ROMDIR  = $(BUILD)/rom
PROG_CL = $(basename $(notdir $(PROG)))
$(BUILD)/rom/rom.hex: $(PROG) $(LIB_JAVA) tools/pack_classes.py tools/make_rom.py FORCE | $(BUILD)
	mkdir -p $(ROMDIR)/lib $(ROMDIR)/prog
	$(JAVAC) -d $(ROMDIR)/lib $(LIB_JAVA)
	$(JAVAC) -cp $(ROMDIR)/lib -sourcepath $(dir $(PROG)) -d $(ROMDIR)/prog $(PROG)
	python3 tools/lambdas.py $(ROMDIR)/lib $(ROMDIR)/prog
	python3 tools/pack_classes.py -o $(ROMDIR)/ROM.BIN $(ROMDIR)/lib/tinyjvm/Rt.class \
	  $(ROMDIR)/prog/$(PROG_CL).class \
	  $$(find $(ROMDIR)/prog -name '*.class' ! -name $(PROG_CL).class | sort) \
	  --lib $(ROMDIR)/lib $(if $(filter Boot,$(PROG_CL)),--whole)
	python3 tools/make_rom.py $(ROMDIR)/ROM.BIN $(ROMDIR)/rom.new --size 73728 --words
	cmp -s $(ROMDIR)/rom.new $@ || { for f in $(ROMDIR)/rom.new.b*; do \
	  cp $$f $@.$${f##*.}; done; cp $(ROMDIR)/rom.new $@; }
	printf '`define ROM_HEX "%s"\n' $@ > $(ROMDIR)/rom_path.vh

# rebuild when the options change
$(BUILD)/options: FORCE | $(BUILD)
	@echo "$(DEFS)" | cmp -s - $@ || echo "$(DEFS)" > $@

FORCE:

prog load: $(BUILD)/jvm.fs
	openFPGALoader -b tangnano20k $<

flash: $(BUILD)/jvm.fs
	openFPGALoader -b tangnano20k -f $<

# boot image for FLASH=1 bitstreams: packed like the block-RAM ROM, but
# without the 72 KB limit (the class area holds about 1 MB of classes)
$(ROMDIR)/flash.bin: $(PROG) $(LIB_JAVA) tools/pack_classes.py FORCE | $(BUILD)
	mkdir -p $(ROMDIR)/lib $(ROMDIR)/prog
	$(JAVAC) -d $(ROMDIR)/lib $(LIB_JAVA)
	$(JAVAC) -cp $(ROMDIR)/lib -sourcepath $(dir $(PROG)) -d $(ROMDIR)/prog $(PROG)
	python3 tools/lambdas.py $(ROMDIR)/lib $(ROMDIR)/prog
	python3 tools/pack_classes.py -o $@ $(ROMDIR)/lib/tinyjvm/Rt.class \
	  $(ROMDIR)/prog/$(PROG_CL).class \
	  $$(find $(ROMDIR)/prog -name '*.class' ! -name $(PROG_CL).class | sort) \
	  --lib $(ROMDIR)/lib $(if $(filter Boot,$(PROG_CL)),--whole)

flash-image: $(ROMDIR)/flash.bin
	openFPGALoader -b tangnano20k -f -o $(FLASH_ADDR) $<

# ---------------- simulation ----------------
# make sim-sdram SIM_DEFS=-DSD_DELAY=3.0  simulates another SDRAM output delay (ns)
SIMS = smoke sdram bridge selftest selftest_fault spi bytesrc loader muldiv i2s km tmds video blit core

SDRAM_RTL = rtl/sdram_ctrl.v rtl/mem_bridge.v

sim: $(addprefix sim-,$(SIMS))
	@echo "all simulations passed"

# $(call run_tb,name,sources,extra defines)
define run_tb
	$(IVERILOG) $(SIM_DEFS) $(3) -o $(BUILD)/tb_$(1).vvp $(2)
	cd $(BUILD) && vvp -n tb_$(1).vvp > tb_$(1).log; tail -n 12 tb_$(1).log; grep -q '^PASS' tb_$(1).log
endef

sim-smoke: | $(BUILD)
	$(call run_tb,smoke,sim/tb_smoke.v rtl/smoke.v rtl/uart_tx.v rtl/uart_rx.v)

sim-sdram: | $(BUILD)
	$(call run_tb,sdram,sim/tb_sdram.v sim/sdram_model.v rtl/sdram_ctrl.v)

sim-bridge: | $(BUILD)
	$(call run_tb,bridge,sim/tb_bridge.v sim/sdram_model.v $(SDRAM_RTL))

SELFTEST_SRC = sim/tb_selftest.v sim/sdram_model.v rtl/selftest_sys.v \
               rtl/sdram_selftest.v rtl/uart_tx.v $(SDRAM_RTL)

sim-selftest: | $(BUILD)
	$(call run_tb,selftest,$(SELFTEST_SRC))

sim-selftest_fault: | $(BUILD)
	$(call run_tb,selftest_fault,$(SELFTEST_SRC),-DFAULT)

# SD card image for sim/sd_model.v: a text file in the root and a binary
# with a long name in a subdirectory. Rebuilt for every run because tb_spi
# writes a sector.
SDTEST = $(BUILD)/sd
sd-image: | $(BUILD)
	mkdir -p $(SDTEST)
	printf 'Hello from the SD card\n' > $(SDTEST)/hello.txt
	head -c 3000 /dev/urandom > $(SDTEST)/big.bin
	tools/make_sd_image.sh $(SDTEST)/sd.img $(SDTEST)/hello.txt:/HELLO.TXT \
	  "$(SDTEST)/big.bin:/data/A long file name.bin"

# bootable card for PROG=java/boot/Boot.java: APP's classes and the runtime
# library under /classes, /BOOT.CFG = APP's main class: dd sd.img to a card,
# or copy the contents of files/ to the root of a FAT32 card
APP  ?= java/examples/Features.java
CARD  = $(BUILD)/card
card: | $(BUILD)
	mkdir -p $(CARD)/lib $(CARD)/app
	$(JAVAC) -d $(CARD)/lib $(LIB_JAVA)
	$(JAVAC) -cp $(CARD)/lib -d $(CARD)/app $(APP)
	python3 tools/lambdas.py $(CARD)/lib $(CARD)/app
	python3 tools/make_boot_card.py -o $(CARD)/sd.img --dir $(CARD)/files --main $(basename $(notdir $(APP))) \
	  $(CARD)/app $(CARD)/lib

sim-i2s: | $(BUILD)
	$(call run_tb,i2s,sim/tb_i2s.v rtl/i2s_out.v)

sim-spi: sd-image
	$(call run_tb,spi,sim/tb_spi.v sim/sd_model.v rtl/spi_master.v)

# test ROM: the example classes, packed and converted for rom_src
ROMTEST = $(BUILD)/rom_test
$(ROMTEST)/rom.hex: java/examples/Hello.java java/examples/Fib.java tools/pack_classes.py tools/make_rom.py
	mkdir -p $(ROMTEST)
	$(JAVAC) -d $(ROMTEST) java/examples/Hello.java java/examples/Fib.java
	python3 tools/pack_classes.py -o $(ROMTEST)/ROM.BIN --boot $(ROMTEST)/Hello.class $(ROMTEST)
	python3 tools/make_rom.py $(ROMTEST)/ROM.BIN $@ --size 4096 --words

sim-tmds: | $(BUILD)
	$(call run_tb,tmds,sim/tb_tmds.v rtl/hdmi_out.v rtl/tmds_enc.v)

sim-video: | $(BUILD)
	$(call run_tb,video,sim/tb_video.v sim/sdram_fast.v rtl/video.v rtl/hdmi_out.v rtl/tmds_enc.v)

sim-blit: | $(BUILD)
	$(call run_tb,blit,sim/tb_blit.v sim/sdram_fast.v rtl/blitter.v)

sim-km: | $(BUILD)
	$(call run_tb,km,sim/tb_km.v rtl/km_rx.v rtl/uart_rx.v)

sim-muldiv: | $(BUILD)
	python3 tools/muldiv_vectors.py $(BUILD)/muldiv_vectors.txt
	$(call run_tb,muldiv,sim/tb_muldiv.v rtl/muldiv.v)

sim-bytesrc: $(ROMTEST)/rom.hex
	$(call run_tb,bytesrc,sim/tb_bytesrc.v sim/sdram_model.v $(SDRAM_RTL) rtl/rom_src.v rtl/byte_src_mux.v)

# class loader: ROM image of the test classes (all but Fib), Fib.class loaded
# from SDRAM like defineClass0; tools/loader_ref.py checks the SDRAM dump
LDTEST  = $(BUILD)/loader_test
LD_JAVA = $(wildcard java/tests/loader/*.java) java/examples/Hello.java java/examples/Fib.java
# expanded by the shell at recipe time (the classes do not exist at parse time)
LD_ROM  = $$(ls $(CURDIR)/$(LDTEST)/*.class | grep -v /Fib.class)
FIB_LEN = $$(stat -c %s $(LDTEST)/Fib.class)

$(LDTEST)/stamp: $(LD_JAVA)
	mkdir -p $(LDTEST)
	$(JAVAC) -d $(LDTEST) $(LD_JAVA)
	touch $@

sim-loader: $(LDTEST)/stamp
	python3 tools/pack_classes.py --keep -o $(LDTEST)/ROM.BIN $(LD_ROM)
	python3 tools/make_rom.py $(LDTEST)/ROM.BIN $(LDTEST)/rom.hex --size 32768 --words
	python3 tools/make_rom.py $(LDTEST)/Fib.class $(LDTEST)/one.hex --size $(FIB_LEN)
	$(call run_tb,loader,sim/tb_loader.v sim/sdram_model.v $(SDRAM_RTL) rtl/rom_src.v \
	  rtl/byte_src_mux.v rtl/class_loader.v,-DONE_LEN=$(FIB_LEN))
	cd $(BUILD) && python3 ../tools/loader_ref.py --javap --dump loader_dump.txt \
	  --status loader_status.txt $(LD_ROM) $(CURDIR)/$(LDTEST)/Fib.class

# JVM core: whole system (rtl/jvm_system.v) running java/tests/core/*.java,
# output compared with the host JVM (tools/core_test.py)
# CORE_JOBS=n: parallel simulations (default: up to 4)
CORE_TESTS ?= $(sort $(wildcard java/tests/core/*.java))

# native table (into Rt.java) and the Rt method indices (from Rt.class)
rtl/natives.vh: tools/natives.py java/lib/tinyjvm/Rt.java
	python3 tools/natives.py $@

# (behavioural SDRAM by default; CORE_SDRAM=model: real controller + chip model;
# CORE_FLASH=1: boot image from the SPI flash model instead of block RAM)
# (images larger than the block-RAM ROM run on a second testbench with the
# flash model)
CORE_SRC = sim/tb_core.v sim/sdram_model.v sim/sd_model.v sim/spi_flash_model.v sim/i2c_slave_model.v \
	  $(JVM_RTL) rtl/uart_tx.v rtl/uart_rx.v rtl/mem_bridge.v \
	  $(if $(filter model,$(CORE_SDRAM)),rtl/sdram_ctrl.v,sim/sdram_fast.v)
sim-core: rtl/natives.vh | $(BUILD)
	mkdir -p $(BUILD)/core_test
	$(IVERILOG) $(SIM_DEFS) $(if $(filter model,$(CORE_SDRAM)),-DCORE_SDRAM_MODEL) $(if $(CORE_FLASH),-DFLASH_ROM) -I rtl -o $(BUILD)/tb_core.vvp $(CORE_SRC)
	$(if $(CORE_FLASH),,$(IVERILOG) $(SIM_DEFS) $(if $(filter model,$(CORE_SDRAM)),-DCORE_SDRAM_MODEL) -DFLASH_ROM -I rtl -o $(BUILD)/tb_core_flash.vvp $(CORE_SRC))
	python3 tools/core_test.py $(if $(CORE_JOBS),-j $(CORE_JOBS)) --build $(BUILD) --vvp $(BUILD)/tb_core.vvp \
	  $(if $(CORE_FLASH),--flash,--vvp-flash $(BUILD)/tb_core_flash.vvp) $(CORE_TESTS)

clean:
	rm -rf $(BUILD)

.PHONY: all load prog flash flash-image sim $(addprefix sim-,$(SIMS)) sd-image card clean FORCE
