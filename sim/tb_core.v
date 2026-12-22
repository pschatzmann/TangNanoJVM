// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Step 5 testbench: the whole JVM system (rtl/jvm_system.v) with the SDRAM
// model. The ROM image holds one test program (class 0) and the runtime
// classes. The program's console bytes are written to core_out.txt
// (compared with the host JVM's output by the Makefile). The UART line is
// decoded too and must carry the same bytes (plus the panic report, if
// any). The microSD slot holds sim/sd_model.v with the image sd.img
// (tools/make_sd_image.sh; tools/core_test.py writes an empty one for
// tests that do not boot from the card).
`timescale 1ns/1ps
`ifndef ROM_HEX
`define ROM_HEX "core_test/rom.hex"
`endif
// a small heap (256 KB, from 0x380000) so that the test programs exercise the GC
`ifndef HEAP_END
`define HEAP_END 24'h3C0000
`endif
// +trace=N: print class id, method entry and pc every N cycles (debugging)
`ifndef MAX_CYCLES
`define MAX_CYCLES 20000000
`endif
module tb_core;
    localparam real    HALF = 9.259;
    localparam integer CPB  = 8;              // fast UART for simulation

    reg clk = 0, rst = 1;
    always #(HALF) clk = ~clk;
    // audio clock, 73.29 MHz (rtl/pll.v pll_audio): runs only while the
    // engine is enabled and 64 edges after (so i2s_out sees the disable),
    // which keeps the other tests fast
    reg     clk_audio = 0;
    integer a_idle = 0;
    always begin
        #6.8226;
        if (dut.au_en) a_idle = 0;
        else a_idle = a_idle + 1;
        if (a_idle < 64) clk_audio = ~clk_audio;
        else @(posedge dut.au_en);
    end

    wire        ras_n, cas_n, we_n, tx;
    wire [10:0] a;
    wire [1:0]  ba;
    wire [3:0]  dqm;
    wire [31:0] dq;
    wire        con_valid, loaded, running, halted, cal_fail;
    wire [7:0]  con_byte;
    wire [3:0]  code;
    wire        sclk, mosi, miso, cs_n;
    pullup (miso);

`ifdef FLASH_ROM
    // boot image from the SPI flash model (core_test --flash writes flash.hex)
    localparam integer ROM_FLASH = 1;
    wire f_cs_n, f_sclk, f_mosi, f_miso;
    spi_flash_model #(.IMAGE("core_test/flash.hex"), .BASE(24'h100000)) flash (
        .sclk(f_sclk), .cs_n(f_cs_n), .mosi(f_mosi), .miso(f_miso));
`else
    localparam integer ROM_FLASH = 0;
    wire f_cs_n, f_sclk, f_mosi;
    wire f_miso = 1'b1;
`endif

    // GPIO: pull-ups; an I2C EEPROM model on 0 (SDA) / 1 (SCL); loopbacks
    // 3 -> 4 (SPI MOSI -> MISO) and 6 -> 7; a CH9350 model (km_in.txt) on 8
    wire [15:0] g_o, g_oe;
    reg         km_rxd = 1'b1;               // CH9350 model output
    wire [15:0] g_pin = ~g_oe | g_o;                  // driven or pulled up
    wire        eep_sda_low;
    wire        g_sda = g_pin[0] & !eep_sda_low;
    wire [15:0] g_in = {g_pin[15:9], g_pin[8] & km_rxd, g_pin[6], g_pin[6:5], g_pin[3], g_pin[3:2], g_pin[1], g_sda};
    i2c_slave_model #(.ADDR(7'h50)) eeprom (.scl(g_pin[1]), .sda(g_sda), .sda_low(eep_sda_low));

    jvm_system #(.CLKS_PER_BIT(CPB), .ROM_BYTES(73728), .ROM_FILE(`ROM_HEX),
                 .HEAP_END(`HEAP_END), .ROM_FLASH(ROM_FLASH), .FLASH_DIV(0), .VIDEO(1)) dut (
        .clk(clk), .rst(rst), .clk_audio(clk_audio), .uart_tx(tx), .uart_rx(rxd),
        .sd_ras_n(ras_n), .sd_cas_n(cas_n), .sd_we_n(we_n),
        .sd_addr(a), .sd_ba(ba), .sd_dqm(dqm), .sd_dq(dq),
        .spi_sclk(sclk), .spi_mosi(mosi), .spi_miso(miso), .spi_cs_n(cs_n),
        .con_valid(con_valid), .con_byte(con_byte), .loaded(loaded), .running(running),
        .halted(halted), .code(code), .cal_fail(cal_fail),
        .user_led(), .user_led_en(), .btn(2'b00),
        .i2s_bclk(bclk), .i2s_ws(ws), .i2s_din(din), .i2s_pa_en(),
        .flash_cs_n(f_cs_n), .flash_sclk(f_sclk), .flash_mosi(f_mosi), .flash_miso(f_miso),
        .gpio_o(g_o), .gpio_oe(g_oe), .gpio_i(g_in), .gpio_raw(g_in),
        .clk_pix(1'b0), .rst_pix(1'b1), .tmds_r(), .tmds_g(), .tmds_b());


    // serial input: the bytes of uart_in.txt (if the test has one) are sent
    // once the core runs (8N1, CPB clocks per bit)
    reg     rxd = 1'b1;
    integer fin, ch, bi;
    initial begin
        fin = $fopen("uart_in.txt", "rb");
        if (fin != 0) begin
            wait (running);
            repeat (2000) @(posedge clk);
            ch = $fgetc(fin);
            while (ch >= 0) begin
                rxd = 1'b0;
                repeat (CPB) @(posedge clk);
                for (bi = 0; bi < 8; bi = bi + 1) begin
                    rxd = ch[bi];
                    repeat (CPB) @(posedge clk);
                end
                rxd = 1'b1;
                repeat (CPB * 2) @(posedge clk);
                ch = $fgetc(fin);
            end
        end
    end

    // +iotrace: every I/O bus access (address, written value, answer), up to
    // 400 lines, repeated accesses to the same address shown once
    reg io_trace = 0;
    integer io_lines = 0;
    reg [7:0] io_last = 8'hFF;
    initial io_trace = $test$plusargs("iotrace");
    always @(posedge clk)
        if (io_trace && dut.io_ack && io_lines < 400 && dut.io_addr != io_last) begin
            $display("io %0d @%0t w %08h r %08h", dut.io_addr, $time, dut.io_wdata, dut.io_rdata);
            io_lines = io_lines + 1;
            io_last  = dut.io_addr;
        end

    // +kmtrace: frames the CH9350 receiver completes and FIFO pushes / pops
    reg km_trace = 0;
    initial km_trace = $test$plusargs("kmtrace");
    always @(posedge clk)
        if (km_trace) begin
            if (dut.u_km.done)
                $display("km frame ty %02h pay %016h cnt %0d @%0t", dut.u_km.ty, dut.u_km.pay, dut.u_km.ev_count, $time);
            if (dut.u_km.bv)
                $display("km byte %02h ps %0d @%0t", dut.u_km.b, dut.u_km.ps, $time);
        end

    // CH9350 model: the bytes of km_in.txt (one hex byte per line, if the
    // test has KM_IN lines) are sent on GPIO 8 once the program enables
    // the receiver (io 26), 8N1 at CPB clocks per bit, paced by the FIFO level
    integer kin, kr, kb;
    reg [7:0] kv;
    initial begin
        kin = $fopen("km_in.txt", "r");
        if (kin != 0) begin
            wait (dut.km_en);
            repeat (2000) @(posedge clk);
            kr = $fscanf(kin, "%h", kv);
            while (kr == 1) begin
                // the bytes come much faster than from a real keyboard: hold
                // back while the receiver's FIFO is nearly full (a keyboard
                // frame adds two words, pushed only if fewer than 15)
                wait (dut.u_km.ev_count < 5'd12);
                km_rxd = 1'b0;
                repeat (CPB) @(posedge clk);
                for (kb = 0; kb < 8; kb = kb + 1) begin
                    km_rxd = kv[kb];
                    repeat (CPB) @(posedge clk);
                end
                km_rxd = 1'b1;
                repeat (CPB * 2) @(posedge clk);
                kr = $fscanf(kin, "%h", kv);
            end
        end
    end

    // I2S receiver: counts the frames that are not silent and sums their
    // samples (16-bit, unsigned); reported as "i2s <frames> <sum>" (a test
    // marked I2S_CHECK prints the same line for what it wrote)
    wire       bclk, ws, din;
    reg        ws_d = 1'b1;
    integer    i2s_cnt = 0, i2s_frames = 0, i2s_sum = 0;
    reg [15:0] i2s_sr, i2s_left;
    always @(posedge bclk) begin
        if (ws != ws_d) i2s_cnt = 0; else i2s_cnt = i2s_cnt + 1;
        ws_d <= ws;
        if (i2s_cnt >= 1 && i2s_cnt <= 16) i2s_sr = {i2s_sr[14:0], din};
        if (i2s_cnt == 16) begin
            if (!ws) i2s_left = i2s_sr;
            else if (i2s_left != 0 || i2s_sr != 0) begin
                i2s_frames = i2s_frames + 1;
                i2s_sum    = i2s_sum + i2s_left + i2s_sr;
            end
        end
    end

    sd_model #(.IMAGE("sd.img"), .WRITABLE(1)) card (     // each test has its own image copy
        .sclk(sclk), .mosi(mosi), .miso(miso), .cs_n(cs_n));

    sdram_model mem (
        .clk(~clk), .cke(1'b1), .cs_n(1'b0),
        .ras_n(ras_n), .cas_n(cas_n), .we_n(we_n),
        .ba(ba), .a(a), .dqm(dqm), .dq(dq));

    // program output
    reg [31:0] fb_h;
    integer fo, nout = 0;
    reg [7:0] outbuf [0:65535];
    always @(posedge clk)
        if (con_valid) begin
            begin $fwrite(fo, "%c", con_byte); $fflush(fo); end
            outbuf[nout] = con_byte;
            nout = nout + 1;
        end

    // UART decoder (8N1, CPB clocks per bit)
    integer nuart = 0, mism = 0;
    reg [7:0] ubuf [0:65535];
    reg [7:0] ub;
    integer   k;
    always begin
        @(negedge tx);
        repeat (CPB / 2) @(posedge clk);
        for (k = 0; k < 8; k = k + 1) begin
            repeat (CPB) @(posedge clk);
            ub[k] = tx;
        end
        repeat (CPB) @(posedge clk);
        ubuf[nuart] = ub;
        nuart = nuart + 1;
    end

    integer cyc = 0, t_load = 0, i, max_cycles;
    always @(posedge clk) begin
        cyc = cyc + 1;
        if (loaded && t_load == 0) t_load = cyc;
    end

    initial begin
        fo = $fopen("core_out.txt", "w");
        repeat (5) @(posedge clk);
        rst <= 0;                       // non-blocking: no race with the clock edge
        // +max_cycles=N overrides the limit (tests that load classes from the card)
        if (!$value$plusargs("max_cycles=%d", max_cycles)) max_cycles = `MAX_CYCLES;
        wait (halted || cyc >= max_cycles);
        // let the console drain (incl. the panic report)
        repeat (CPB * 10 * 50) @(posedge clk);
        $fclose(fo);
        dump_ring;
        $display("load %0d cycles, run %0d cycles, %0d output bytes, %0d UART bytes",
                 t_load, cyc - t_load, nout, nuart);
        $display("i2s %0d %0d", i2s_frames, i2s_sum);
`ifndef CORE_SDRAM_MODEL
        // frame buffer 1 (byte 0x6F0000, drawn by the blitter; the pixel
        // clock is stopped here, so there is no scanout): h = 31 h + word
        // over the 320 words of each of the 480 lines
        if ($test$plusargs("fbsum")) begin
            fb_h = 0;
            for (i = 0; i < 480 * 320; i = i + 1)
                fb_h = fb_h * 31 + dut.u_ctrl.mem[21'h1BC000 + (i / 320) * 512 + i % 320];
            $display("fb %08h", fb_h);
        end
`endif
        if (!halted) begin
`ifdef GATE
            $display("FAIL tb_core: timeout");
`else
            $display("FAIL tb_core: timeout (pc %h, state %0d, class %0d, method %h)",
                     dut.u_core.pc, dut.u_core.state, dut.u_core.cls, dut.u_core.meth);
`endif
            $finish;
        end
        for (i = 0; i < nout && i < nuart; i = i + 1)
            if (ubuf[i] !== outbuf[i]) mism = mism + 1;
        if (code != 0) begin
            $write("UART: ");
            for (i = nout; i < nuart; i = i + 1)
                if (ubuf[i] >= 8'h20) $write("%c", ubuf[i]);
            $display("");
`ifdef GATE
            $display("HALT tb_core: halted with code %0d", code);
`else
            $display("HALT tb_core: halted with code %0d (op %h pc %h)", code,
                     dut.u_core.panic_op, dut.u_core.panic_pc);
`endif
        end else if (mism != 0 || nuart != nout)
            $display("FAIL tb_core: UART stream differs (%0d mismatches)", mism);
        else
            $display("PASS tb_core");
        $finish;
    end
`ifndef GATE
    // +ring: keep the last 64 method changes {class, method, pc} and print
    // them at the end (who threw that exception?)
    reg        ring_on = 0;
    reg [40:0] ring [0:63];
    reg [5:0]  ring_p = 0;
    reg [22:0] ring_meth = 0;
    integer ring_stop = -1;          // +ring_stop=<method entry, decimal>: freeze there
    initial ring_on = $test$plusargs("ring");
    initial if (!$value$plusargs("ring_stop=%d", ring_stop)) ring_stop = -1;
    always @(posedge clk) if (ring_on && running && dut.u_core.meth == ring_stop) ring_on <= 1'b0;
    always @(posedge clk) if (ring_on && running && dut.u_core.meth != ring_meth) begin
        ring_meth    <= dut.u_core.meth;
        ring[ring_p] <= {dut.u_core.cls, dut.u_core.meth, dut.u_core.pc[8:0]};
        ring_p       <= ring_p + 1'b1;
    end
    integer ri;
    task dump_ring;
        if (ring_p != 0 || ring_meth != 0)
            for (ri = 0; ri < 64; ri = ri + 1)
                $display("ring cls %0d meth %h pc..%h", ring[(ring_p + ri) & 63][40:32],
                         ring[(ring_p + ri) & 63][31:9], ring[(ring_p + ri) & 63][8:0]);
    endtask
    // +calls=N: print every change of the current method from cycle N on
    integer trace_n = 0, trace_c = 0, calls_from = -1;
    reg [22:0] last_meth = 0;
    initial if (!$value$plusargs("trace=%d", trace_n)) trace_n = 0;
    initial if (!$value$plusargs("calls=%d", calls_from)) calls_from = -1;
    always @(posedge clk) if (calls_from >= 0 && running && cyc >= calls_from
                              && dut.u_core.meth != last_meth) begin
        last_meth <= dut.u_core.meth;
        $display("call %0d cls %0d meth %h", cyc, dut.u_core.cls, dut.u_core.meth);
    end
    always @(posedge clk) if (trace_n > 0 && running) begin
        trace_c = trace_c + 1;
        if (trace_c >= trace_n) begin
            trace_c = 0;
            $display("trace cls %0d meth %h pc %h", dut.u_core.cls, dut.u_core.meth, dut.u_core.pc);
        end
    end
`endif
endmodule
