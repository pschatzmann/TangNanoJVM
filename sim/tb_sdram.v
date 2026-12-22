// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Step 2 testbench: rtl/sdram_ctrl.v against sim/sdram_model.v at 54 MHz.
//   1. calibration completes without failure
//   2. 4096 words (spread over all banks and many rows) written with full masks
//   3. 3000 random byte-masked writes
//   4. every 8-word line read back as a burst and compared with a shadow copy
//   5. random mix of reads and writes
//   6. the video/fill ports: fills of a whole bank row and of a masked span
//      and a single byte, then page-burst reads of 256 and 64 words
// The SDRAM model also checks protocol timing and reports errors.
// make sim-sdram SIM_DEFS=-DSD_DELAY=3.0 simulates another output delay.
`timescale 1ns/1ps
`ifndef SD_DELAY
`define SD_DELAY 1.0
`endif
module tb_sdram;
    localparam real HALF = 9.259;     // 54 MHz

    reg clk = 0, rst = 1;
    always #(HALF) clk = ~clk;

    wire        ras_n, cas_n, we_n;
    wire [10:0] a;
    wire [1:0]  ba;
    wire [3:0]  dqm;
    wire [31:0] dq;

    reg         req = 0, we = 0;
    reg  [20:0] addr = 0;
    reg  [31:0] wdata = 0;
    reg  [3:0]  wmask = 0;
    wire        ack, rd_valid, ready, cal_fail;
    wire [2:0]  rd_idx;
    wire [31:0] rd_data, cal_bit_ok;

    reg         vreq = 0, freq = 0;
    reg  [20:0] vaddr = 0, faddr = 0;
    reg  [8:0]  vlen = 0, flen = 0;
    reg  [31:0] fwdata = 0;
    reg  [3:0]  fm1 = 0, fm2 = 0;
    wire        vack, v_valid, fack, f_next;
    integer     fi = 0;                    // fill source: word index
    always @(posedge clk) if (!freq) fi <= 0; else if (f_next) fi <= fi + 1;
    wire [3:0]  fmask = fi == 0 ? fm1 : fi == flen - 1 ? fm2 : 4'hF;

`ifndef SDRAM_CAL
`define SDRAM_CAL 1
`endif
    sdram_ctrl #(.CLK_HZ(54_000_000), .CAL(`SDRAM_CAL)) dut (
        .clk(clk), .rst(rst),
        .sd_ras_n(ras_n), .sd_cas_n(cas_n), .sd_we_n(we_n),
        .sd_addr(a), .sd_ba(ba), .sd_dqm(dqm), .sd_dq(dq),
        .ready(ready), .cal_fail(cal_fail), .cal_bit_ok(cal_bit_ok), .cal_sel(),
        .req(req), .we(we), .addr(addr), .wdata(wdata), .wmask(wmask),
        .ack(ack), .rd_valid(rd_valid), .rd_idx(rd_idx), .rd_data(rd_data),
        .vreq(vreq), .vaddr(vaddr), .vlen(vlen), .vack(vack), .v_valid(v_valid),
        .freq(freq), .faddr(faddr), .flen(flen), .fwdata(fwdata), .fmask(fmask),
        .f_next(f_next), .fack(fack));

    sdram_model #(.DELAY(`SD_DELAY)) mem (
        .clk(~clk), .cke(1'b1), .cs_n(1'b0),
        .ras_n(ras_n), .cas_n(cas_n), .we_n(we_n),
        .ba(ba), .a(a), .dqm(dqm), .dq(dq));

    // shadow over 4096 test words; index -> address spreads rows and banks
    reg [31:0] shadow [0:4095];
    function [20:0] map(input [11:0] idx);
        map = {idx[11:5], 4'b0000, idx[4:3], 5'b00000, idx[2:0]};
    endfunction

    integer errors = 0;
    integer i, j, seed = 1;
    reg [31:0] line [0:7];
    reg [11:0] idx;
    reg [31:0] d;
    reg [3:0]  m;
    integer    t0, rd_cycles, wr_cycles;

    task do_write(input [11:0] ix, input [31:0] data, input [3:0] mask);
        integer n;
        begin
            @(posedge clk);
            req <= 1; we <= 1; addr <= map(ix); wdata <= data; wmask <= mask;
            @(posedge clk);
            while (!ack) @(posedge clk);
            req <= 0;
            for (n = 0; n < 4; n = n + 1)
                if (mask[n]) shadow[ix][8*n +: 8] = data[8*n +: 8];
        end
    endtask

    localparam [20:0] VBASE = {11'd1000, 2'd1, 8'd0};   // a row the shadow test does not use
    task do_fill(input [7:0] col, input [8:0] n, input [31:0] data, input [3:0] m1, input [3:0] m2);
        begin
            @(posedge clk);
            freq <= 1; faddr <= VBASE + col; flen <= n; fwdata <= data; fm1 <= m1; fm2 <= m2;
            @(posedge clk);
            while (!fack) @(posedge clk);
            freq <= 0;
        end
    endtask
    function [31:0] vexp(input [8:0] w);
        vexp = w == 250 ? 32'h11A51111 : w < 5 || w > 204 ? 32'h11111111 :
               w == 5 ? 32'hA5A51111 : w == 204 ? 32'h11115A5A : 32'hA5A55A5A;
    endfunction
    task do_vread(input [7:0] col, input [8:0] n);
        integer got, c0;
        begin
            @(posedge clk);
            vreq <= 1; vaddr <= VBASE + col; vlen <= n;
            got = 0;
            c0 = $time;
            @(posedge clk);
            while (!vack) begin
                if (v_valid) begin
                    if (rd_data !== vexp(col + got)) begin
                        if (errors < 10) $display("FAIL: video word %0d got %h want %h", col + got, rd_data, vexp(col + got));
                        errors = errors + 1;
                    end
                    got = got + 1;
                end
                @(posedge clk);
            end
            vreq <= 0;
            if (got != n) begin
                $display("FAIL: %0d video words, want %0d", got, n);
                errors = errors + 1;
            end
            $display("      video read of %0d words: %0d cycles", n, ($time - c0) / (2 * HALF));
        end
    endtask

    // read the line holding shadow index ix (ix[2:0] ignored)
    task do_read_check(input [11:0] ix);
        integer n, got;
        begin
            @(posedge clk);
            req <= 1; we <= 0; addr <= map(ix) | 21'd5;   // unaligned on purpose
            got = 0;
            @(posedge clk);
            while (!ack) begin
                if (rd_valid) begin
                    line[rd_idx] = rd_data;
                    got = got + 1;
                end
                @(posedge clk);
            end
            req <= 0;
            if (got != 8) begin
                $display("FAIL: %0d burst words for line %0d", got, ix >> 3);
                errors = errors + 1;
            end
            for (n = 0; n < 8; n = n + 1)
                if (line[n] !== shadow[{ix[11:3], 3'b000} + n]) begin
                    if (errors < 10)
                        $display("FAIL: word %0d got %h want %h", {ix[11:3], 3'b000} + n,
                                 line[n], shadow[{ix[11:3], 3'b000} + n]);
                    errors = errors + 1;
                end
        end
    endtask

    initial begin
        repeat (10) @(posedge clk);
        rst = 0;
        wait (ready);
        if (cal_fail) begin
            $display("FAIL: calibration, bit ok = %h", cal_bit_ok);
            errors = errors + 1;
        end else
            $display("ok:   calibration (bits ok %h, sel %h)", cal_bit_ok, dut.cal_sel);

        t0 = $time;
        for (i = 0; i < 4096; i = i + 1)
            do_write(i, $random(seed), 4'b1111);
        wr_cycles = ($time - t0) / (2 * HALF) / 4096;
        $display("ok:   4096 word writes (%0d cycles each)", wr_cycles);

        for (i = 0; i < 3000; i = i + 1) begin
            idx = $random(seed);
            d   = $random(seed);
            m   = $random(seed);
            do_write(idx, d, m);
        end
        $display("ok:   3000 masked writes");

        t0 = $time;
        for (i = 0; i < 512; i = i + 1)
            do_read_check(i << 3);
        rd_cycles = ($time - t0) / (2 * HALF) / 512;
        $display("%s  512 line reads (%0d cycles each)", errors ? "FAIL:" : "ok:  ", rd_cycles);

        for (i = 0; i < 2000; i = i + 1) begin
            idx = $random(seed);
            if ($random(seed) & 1) do_write(idx, $random(seed), $random(seed));
            else                   do_read_check(idx);
        end
        $display("%s  2000 random accesses", errors ? "FAIL:" : "ok:  ");

        do_fill(8'd0, 9'd256, 32'h11111111, 4'hF, 4'hF);
        do_fill(8'd5, 9'd200, 32'hA5A55A5A, 4'b1100, 4'b0011);
        do_fill(8'd250, 9'd1, 32'hFFA5FFFF, 4'b0100, 4'b0100);
        do_vread(8'd0, 9'd256);
        do_vread(8'd192, 9'd64);
        $display("%s  video fills and page-burst reads", errors ? "FAIL:" : "ok:  ");

        if (mem.errors != 0) begin
            $display("FAIL: %0d SDRAM protocol errors", mem.errors);
            errors = errors + mem.errors;
        end
        $display("      model: %0d writes, %0d reads, %0d refreshes",
                 mem.writes, mem.reads, mem.refreshes);
        if (errors == 0) $display("PASS tb_sdram");
        else             $display("FAIL tb_sdram (%0d errors)", errors);
        $finish;
    end

    initial begin
        #200_000_000;
        $display("FAIL tb_sdram: timeout");
        $finish;
    end
endmodule
