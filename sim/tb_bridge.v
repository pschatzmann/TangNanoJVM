// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Step 2 testbench: rtl/mem_bridge.v + rtl/sdram_ctrl.v + sim/sdram_model.v.
//   1. data ports 0 and 1 run random reads/writes concurrently, each on its
//      own region, while the code port streams through a third region
//   2. coherence: a data write to the cached line is seen by the next fetch
//   3. i_flush forces a refill
`timescale 1ns/1ps
module tb_bridge;
    localparam real HALF = 9.259;     // 54 MHz
    localparam integer N = 2;         // words per region = 1 << RB
    localparam integer RB = 10;

    reg clk = 0, rst = 1;
    always #(HALF) clk = ~clk;

    wire        ras_n, cas_n, we_n;
    wire [10:0] a;
    wire [1:0]  ba;
    wire [3:0]  dqm;
    wire [31:0] dq;

    wire        m_req, m_we, m_ack, m_rd_valid, ready, cal_fail;
    wire [20:0] m_addr;
    wire [31:0] m_wdata, m_rd_data, cal_bit_ok;
    wire [3:0]  m_wmask;
    wire [2:0]  m_rd_idx;

    sdram_ctrl #(.CLK_HZ(54_000_000)) u_ctrl (
        .clk(clk), .rst(rst),
        .sd_ras_n(ras_n), .sd_cas_n(cas_n), .sd_we_n(we_n),
        .sd_addr(a), .sd_ba(ba), .sd_dqm(dqm), .sd_dq(dq),
        .ready(ready), .cal_fail(cal_fail), .cal_bit_ok(cal_bit_ok), .cal_sel(),
        .req(m_req), .we(m_we), .addr(m_addr), .wdata(m_wdata), .wmask(m_wmask),
        .ack(m_ack), .rd_valid(m_rd_valid), .rd_idx(m_rd_idx), .rd_data(m_rd_data),
        .vreq(1'b0), .vaddr(21'd0), .vlen(9'd0), .vack(), .v_valid(),
        .freq(1'b0), .faddr(21'd0), .flen(9'd0), .fwdata(32'd0), .fmask(4'd0),
        .f_next(), .fack());

    sdram_model mem (
        .clk(~clk), .cke(1'b1), .cs_n(1'b0),
        .ras_n(ras_n), .cas_n(cas_n), .we_n(we_n),
        .ba(ba), .a(a), .dqm(dqm), .dq(dq));

    reg  [N-1:0]    d_req = 0, d_we = 0;
    reg  [N*21-1:0] d_addr = 0;
    reg  [N*32-1:0] d_wdata = 0;
    reg  [N*4-1:0]  d_wmask = 0;
    wire [N-1:0]    d_ack;
    wire [31:0]     d_rdata;
    reg             i_req = 0, i_flush = 0;
    reg  [20:0]     i_addr = 0;
    wire            i_ack;
    wire [31:0]     i_rdata, hits, misses;

    mem_bridge #(.NPORTS(N)) dut (
        .clk(clk), .rst(rst),
        .d_req(d_req), .d_we(d_we), .d_addr(d_addr), .d_wdata(d_wdata),
        .d_wmask(d_wmask), .d_ack(d_ack), .d_rdata(d_rdata),
        .i_req(i_req), .i_addr(i_addr), .i_ack(i_ack), .i_rdata(i_rdata),
        .i_flush(i_flush),
        .m_req(m_req), .m_we(m_we), .m_addr(m_addr), .m_wdata(m_wdata),
        .m_wmask(m_wmask), .m_ack(m_ack), .m_rd_valid(m_rd_valid),
        .m_rd_idx(m_rd_idx), .m_rd_data(m_rd_data),
        .stat_hits(hits), .stat_misses(misses));

    // region r (0, 1: data ports, 2: code) base address; spread over banks
    function [20:0] base(input integer r);
        base = r * 21'h4_0100;
    endfunction

    reg [31:0] shadow [0:3*(1<<RB)-1];
    integer errors = 0;

    task automatic dwrite(input integer p, input [20:0] ad, input [31:0] v, input [3:0] m);
        begin
            @(posedge clk);
            d_req[p] <= 1; d_we[p] <= 1;
            d_addr[p*21 +: 21] <= ad; d_wdata[p*32 +: 32] <= v; d_wmask[p*4 +: 4] <= m;
            @(posedge clk);
            while (!d_ack[p]) @(posedge clk);
            d_req[p] <= 0;
        end
    endtask

    task automatic dread(input integer p, input [20:0] ad, output [31:0] v);
        begin
            @(posedge clk);
            d_req[p] <= 1; d_we[p] <= 0; d_addr[p*21 +: 21] <= ad;
            @(posedge clk);
            while (!d_ack[p]) @(posedge clk);
            v = d_rdata;
            d_req[p] <= 0;
        end
    endtask

    task automatic iread(input [20:0] ad, output [31:0] v);
        begin
            @(posedge clk);
            i_req <= 1; i_addr <= ad;
            @(posedge clk);
            while (!i_ack) @(posedge clk);
            v = i_rdata;
            i_req <= 0;
        end
    endtask

    // shadow update with byte mask
    task automatic sh_write(input integer ix, input [31:0] v, input [3:0] m);
        integer n;
        for (n = 0; n < 4; n = n + 1)
            if (m[n]) shadow[ix][8*n +: 8] = v[8*n +: 8];
    endtask

    // random traffic on data port p over region p
    task automatic traffic(input integer p, input integer count, input integer seed0);
        integer i, seed, off;
        reg [31:0] v, got;
        reg [3:0] m;
        begin
            seed = seed0;
            for (i = 0; i < count; i = i + 1) begin
                off = $random(seed) & ((1 << RB) - 1);
                if ($random(seed) & 1) begin
                    v = $random(seed); m = $random(seed);
                    dwrite(p, base(p) + off, v, m);
                    sh_write(p * (1 << RB) + off, v, m);
                end else begin
                    dread(p, base(p) + off, got);
                    if (got !== shadow[p * (1 << RB) + off]) begin
                        if (errors < 10) $display("FAIL: port %0d word %0d got %h want %h",
                                                  p, off, got, shadow[p * (1 << RB) + off]);
                        errors = errors + 1;
                    end
                end
            end
        end
    endtask

    task automatic code_stream(input integer passes);
        integer i, k;
        reg [31:0] got;
        for (k = 0; k < passes; k = k + 1)
            for (i = 0; i < (1 << RB); i = i + 1) begin
                iread(base(2) + i, got);
                if (got !== shadow[2 * (1 << RB) + i]) begin
                    if (errors < 10) $display("FAIL: code word %0d got %h want %h",
                                              i, got, shadow[2 * (1 << RB) + i]);
                    errors = errors + 1;
                end
            end
    endtask

    integer i, seed = 7;
    reg [31:0] v, got;
    initial begin
        repeat (10) @(posedge clk);
        rst <= 0;                       // non-blocking: no race with the clock edge
        wait (ready);
        if (cal_fail) begin $display("FAIL: calibration"); errors = errors + 1; end

        // fill all three regions through port 0
        for (i = 0; i < 3 * (1 << RB); i = i + 1) begin
            v = $random(seed);
            dwrite(0, base(i >> RB) + (i & ((1 << RB) - 1)), v, 4'hF);
            shadow[i] = v;
        end
        $display("ok:   regions filled");

        fork
            traffic(0, 3000, 11);
            traffic(1, 3000, 22);
            code_stream(2);
        join
        $display("%s  concurrent traffic (code hits %0d, misses %0d)",
                 errors ? "FAIL:" : "ok:  ", hits, misses);
        if (misses > 2 * (1 << RB) / 8 + 4) begin
            $display("FAIL: too many line misses"); errors = errors + 1;
        end

        // coherence: cache a line, write into it, fetch again
        for (i = 0; i < 50; i = i + 1) begin
            iread(base(2) + 8 * i, got);
            v = $random(seed);
            dwrite(1, base(2) + 8 * i + 3, v, 4'b0101);
            sh_write(2 * (1 << RB) + 8 * i + 3, v, 4'b0101);
            iread(base(2) + 8 * i + 3, got);
            if (got !== shadow[2 * (1 << RB) + 8 * i + 3]) begin
                $display("FAIL: coherence line %0d got %h want %h", i, got,
                         shadow[2 * (1 << RB) + 8 * i + 3]);
                errors = errors + 1;
            end
        end
        $display("%s  write-through coherence", errors ? "FAIL:" : "ok:  ");

        // flush forces a refill
        iread(base(2), got);
        v = misses;
        @(posedge clk) i_flush <= 1;
        @(posedge clk) i_flush <= 0;
        iread(base(2), got);
        if (misses != v + 1) begin
            $display("FAIL: flush did not refill"); errors = errors + 1;
        end else
            $display("ok:   flush");

        if (mem.errors != 0) begin
            $display("FAIL: %0d SDRAM protocol errors", mem.errors);
            errors = errors + mem.errors;
        end
        if (errors == 0) $display("PASS tb_bridge");
        else             $display("FAIL tb_bridge (%0d errors)", errors);
        $finish;
    end

    initial begin
        #200_000_000;
        $display("FAIL tb_bridge: timeout");
        $finish;
    end
endmodule
