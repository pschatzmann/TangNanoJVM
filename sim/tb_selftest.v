// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Step 2 testbench: rtl/selftest_sys.v (SDRAM self-test over UART) with a
// reduced word count. Decodes the UART lines and checks
//   - the calibration line, then two "pass .... ok" lines
//   - with -DFAULT: a stuck data bit is injected in the SDRAM model and the
//     test must report "FAIL"
`timescale 1ns/1ps
module tb_selftest;
    localparam real    HALF = 9.259;           // 54 MHz
    localparam integer BAUD = 3_000_000;       // fast UART for simulation
    localparam integer CPB  = 54_000_000 / BAUD;

    reg clk = 0, rst = 1;
    always #(HALF) clk = ~clk;

    wire        ras_n, cas_n, we_n, tx;
    wire [10:0] a;
    wire [1:0]  ba;
    wire [3:0]  dqm;
    wire [31:0] dq;
    wire [5:0]  led;

    selftest_sys #(.CLK_HZ(54_000_000), .BAUD(BAUD), .WORDS(4096)) dut (
        .clk(clk), .rst(rst), .uart_tx(tx), .led(led),
        .sd_ras_n(ras_n), .sd_cas_n(cas_n), .sd_we_n(we_n),
        .sd_addr(a), .sd_ba(ba), .sd_dqm(dqm), .sd_dq(dq));

`ifdef FAULT
    localparam [31:0] STUCK = 32'h0000_0400;
`else
    localparam [31:0] STUCK = 32'h0;
`endif
    sdram_model #(.STUCK1(STUCK)) mem (
        .clk(~clk), .cke(1'b1), .cs_n(1'b0),
        .ras_n(ras_n), .cas_n(cas_n), .we_n(we_n),
        .ba(ba), .a(a), .dqm(dqm), .dq(dq));

    reg [8*80-1:0] line = 0;
    reg [7:0]      ch;
    integer        i, nlines = 0, n_ok = 0, n_fail = 0, n_cal = 0;

    initial forever begin
        @(negedge tx);
        repeat (CPB / 2) @(posedge clk);
        for (i = 0; i < 8; i = i + 1) begin
            repeat (CPB) @(posedge clk);
            ch[i] = tx;
        end
        repeat (CPB) @(posedge clk);
        if (ch == 8'h0A) begin
            $display("uart: %0s", line);
            nlines = nlines + 1;
            line = 0;
        end else if (ch != 8'h0D) begin
            line = {line[8*79-1:0], ch};
            // classify lines by fixed substrings as they arrive
            if (line[8*9-1:0] == "cal bits=") n_cal = n_cal + 1;
            if (line[8*7-1:0] == " ok   t")   n_ok = n_ok + 1;
            if (line[8*6-1:0] == " FAIL ")    n_fail = n_fail + 1;
        end
    end

    initial begin
        repeat (10) @(posedge clk);
        rst = 0;
        wait (nlines >= 3);
`ifdef FAULT
        if (n_cal == 1 && n_fail >= 1 && led[4]) $display("PASS tb_selftest (fault detected)");
        else $display("FAIL tb_selftest: fault not reported (cal %0d fail %0d)", n_cal, n_fail);
`else
        if (n_cal == 1 && n_ok == 2 && n_fail == 0 && !led[4] && mem.errors == 0)
            $display("PASS tb_selftest");
        else
            $display("FAIL tb_selftest: cal %0d ok %0d fail %0d led %b sdram errors %0d",
                     n_cal, n_ok, n_fail, led, mem.errors);
`endif
        $finish;
    end

    initial begin
        #100_000_000;
        $display("FAIL tb_selftest: timeout");
        $finish;
    end
endmodule
