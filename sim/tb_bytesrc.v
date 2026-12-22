// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Step 3 testbench: the class-loader byte sources.
//  1. rom_src (initialised from tools/make_rom.py output) streamed through
//     byte_src_mux with random backpressure; the image format
//     [u32 len][class]...[u32 0] is parsed, every class must start with
//     CAFEBABE, and all bytes must match the reference ROM.BIN
//  2. rom_src seek
//  3. SDRAM source: a pattern written through mem_bridge port 1 is read back
//     as byte ranges (unaligned start, odd lengths, single byte) through
//     port 0, including a restart in the middle of a transfer
`timescale 1ns/1ps
`ifndef ROM_HEX
`define ROM_HEX "rom_test/rom.hex"
`endif
`ifndef ROM_CLASSES
`define ROM_CLASSES 2
`endif
module tb_bytesrc;
    localparam real    HALF = 9.259;
    localparam integer ROM_BYTES = 4096;

    reg clk = 0, rst = 1;
    always #(HALF) clk = ~clk;

    // ---------------- SDRAM + bridge ----------------
    wire        ras_n, cas_n, we_n;
    wire [10:0] a;
    wire [1:0]  ba;
    wire [3:0]  dqm;
    wire [31:0] dq;
    wire        m_req, m_we, m_ack, m_rd_valid, ready, cal_fail;
    wire [20:0] m_addr;
    wire [31:0] m_wdata, m_rd_data;
    wire [3:0]  m_wmask;
    wire [2:0]  m_rd_idx;

    sdram_ctrl #(.CLK_HZ(54_000_000)) u_ctrl (
        .clk(clk), .rst(rst),
        .sd_ras_n(ras_n), .sd_cas_n(cas_n), .sd_we_n(we_n),
        .sd_addr(a), .sd_ba(ba), .sd_dqm(dqm), .sd_dq(dq),
        .ready(ready), .cal_fail(cal_fail), .cal_bit_ok(), .cal_sel(),
        .req(m_req), .we(m_we), .addr(m_addr), .wdata(m_wdata), .wmask(m_wmask),
        .ack(m_ack), .rd_valid(m_rd_valid), .rd_idx(m_rd_idx), .rd_data(m_rd_data),
        .vreq(1'b0), .vaddr(21'd0), .vlen(9'd0), .vack(), .v_valid(),
        .freq(1'b0), .faddr(21'd0), .flen(9'd0), .fwdata(32'd0), .fmask(4'd0),
        .f_next(), .fack());

    sdram_model mem (
        .clk(~clk), .cke(1'b1), .cs_n(1'b0),
        .ras_n(ras_n), .cas_n(cas_n), .we_n(we_n),
        .ba(ba), .a(a), .dqm(dqm), .dq(dq));

    // port 0: byte_src_mux reader, port 1: testbench writer
    wire        r_req, r_we;
    wire [20:0] r_addr;
    wire [31:0] r_wdata;
    wire [3:0]  r_wmask;
    reg         w_req = 0;
    reg  [20:0] w_addr = 0;
    reg  [31:0] w_wdata = 0;
    wire [1:0]  d_ack;
    wire [31:0] d_rdata;

    mem_bridge #(.NPORTS(2)) u_bridge (
        .clk(clk), .rst(rst),
        .d_req({w_req, r_req}), .d_we({1'b1, r_we}), .d_addr({w_addr, r_addr}),
        .d_wdata({w_wdata, r_wdata}), .d_wmask({4'hF, r_wmask}),
        .d_ack(d_ack), .d_rdata(d_rdata),
        .i_req(1'b0), .i_addr(21'd0), .i_ack(), .i_rdata(), .i_flush(1'b0),
        .m_req(m_req), .m_we(m_we), .m_addr(m_addr), .m_wdata(m_wdata),
        .m_wmask(m_wmask), .m_ack(m_ack), .m_rd_valid(m_rd_valid),
        .m_rd_idx(m_rd_idx), .m_rd_data(m_rd_data),
        .stat_hits(), .stat_misses());

    // ---------------- DUTs ----------------
    reg         seek = 0;
    reg  [11:0] seek_addr = 0;
    wire [7:0]  rom_data;
    wire        rom_valid, rom_ready;
    wire [12:0] rom_ptr;

    rom_src #(.ROM_BYTES(ROM_BYTES), .ROM_FILE(`ROM_HEX)) u_rom (
        .clk(clk), .rst(rst), .seek(seek), .seek_addr(seek_addr),
        .data(rom_data), .valid(rom_valid), .ready(rom_ready), .ptr(rom_ptr));

    reg         sel = 0;
    reg         mem_start = 0;
    reg  [22:0] mem_addr = 0, mem_len = 0;
    wire        mem_busy;
    wire [7:0]  out_data;
    wire        out_valid;
    reg         out_ready = 0;

    byte_src_mux u_mux (
        .clk(clk), .rst(rst), .sel(sel),
        .rom_data(rom_data), .rom_valid(rom_valid), .rom_ready(rom_ready),
        .mem_start(mem_start), .mem_addr(mem_addr), .mem_len(mem_len), .mem_busy(mem_busy),
        .d_req(r_req), .d_we(r_we), .d_addr(r_addr), .d_wdata(r_wdata), .d_wmask(r_wmask),
        .d_ack(d_ack[0]), .d_rdata(d_rdata),
        .out_data(out_data), .out_valid(out_valid), .out_ready(out_ready));

    // ---------------- helpers ----------------
    integer errors = 0;
    integer seed = 3;
    reg [7:0]  ref_rom [0:ROM_BYTES-1];
    reg [31:0] ref_w [0:ROM_BYTES/4-1];     // rom.hex: 32-bit words, byte 4w in bits 7:0
    integer    rk;

    // take one byte from the common stream, with random stalls
    task get(output [7:0] b);
        begin
            @(posedge clk);
            while ($random(seed) % 3 == 0) begin out_ready <= 0; @(posedge clk); end
            out_ready <= 1;
            @(posedge clk);
            while (!out_valid) @(posedge clk);
            b = out_data;
            out_ready <= 0;
        end
    endtask

    // byte b of the SDRAM test pattern (word w = {~w[15:0], w[15:0]})
    function [7:0] pat(input [22:0] b);
        reg [31:0] w;
        begin
            w = {~b[17:2], 14'd0, b[3:2]} ^ (b[22:2] * 32'h9E37_79B1);
            pat = w[8 * b[1:0] +: 8];
        end
    endfunction

    task wr_word(input [20:0] wa);
        begin
            @(posedge clk);
            w_req <= 1; w_addr <= wa;
            w_wdata <= {pat({wa, 2'd3}), pat({wa, 2'd2}), pat({wa, 2'd1}), pat({wa, 2'd0})};
            @(posedge clk);
            while (!d_ack[1]) @(posedge clk);
            w_req <= 0;
        end
    endtask

    task start_mem(input [22:0] ad, input [22:0] len);
        begin
            @(posedge clk) begin mem_start <= 1; mem_addr <= ad; mem_len <= len; end
            @(posedge clk) mem_start <= 0;
        end
    endtask

    task check_range(input [22:0] ad, input [22:0] len);
        integer n;
        reg [7:0] b;
        begin
            start_mem(ad, len);
            for (n = 0; n < len; n = n + 1) begin
                get(b);
                if (b !== pat(ad + n)) begin
                    if (errors < 10) $display("FAIL: mem byte %h got %h want %h", ad + n, b, pat(ad + n));
                    errors = errors + 1;
                end
            end
            repeat (3) @(posedge clk);
            if (mem_busy || out_valid) begin
                $display("FAIL: reader still busy after %0d bytes", len); errors = errors + 1;
            end
        end
    endtask

    integer i, n, len, nclasses, pos;
    reg [7:0] b0, b1, b2, b3;
    reg       rom_end;
    initial begin
        $readmemh(`ROM_HEX, ref_w);
        for (rk = 0; rk < ROM_BYTES; rk = rk + 1) ref_rom[rk] = ref_w[rk / 4] >> (8 * (rk % 4));
        repeat (5) @(posedge clk);
        rst <= 0;                       // non-blocking: no race with the clock edge

        // ---------------- 1. ROM stream ----------------
        nclasses = 0; pos = 0; rom_end = 0;
        while (!rom_end) begin
            get(b0); get(b1); get(b2); get(b3);
            len = {b0, b1, b2, b3};
            pos = pos + 4;
            if (len == 0)
                rom_end = 1;
            else begin
                for (i = 0; i < len; i = i + 1) begin
                    get(b0);
                    if (b0 !== ref_rom[pos]) begin
                        if (errors < 10) $display("FAIL: rom byte %0d got %h want %h", pos, b0, ref_rom[pos]);
                        errors = errors + 1;
                    end
                    if (i < 4 && b0 !== ((32'hCAFEBABE >> (8 * (3 - i))) & 8'hFF)) begin
                        $display("FAIL: class %0d has no CAFEBABE magic", nclasses); errors = errors + 1;
                    end
                    pos = pos + 1;
                end
                nclasses = nclasses + 1;
            end
        end
        if (nclasses != `ROM_CLASSES) begin
            $display("FAIL: %0d classes in the ROM, want %0d", nclasses, `ROM_CLASSES); errors = errors + 1;
        end
        $display("%s  ROM stream: %0d classes, %0d bytes", errors ? "FAIL:" : "ok:  ", nclasses, pos);

        // ---------------- 2. seek ----------------
        for (i = 0; i < 20; i = i + 1) begin
            n = $random(seed) % pos; if (n < 0) n = -n;
            @(posedge clk) begin seek <= 1; seek_addr <= n; end
            @(posedge clk) seek <= 0;
            get(b0); get(b1);
            if (b0 !== ref_rom[n] || b1 !== ref_rom[n + 1]) begin
                $display("FAIL: seek %0d got %h %h", n, b0, b1); errors = errors + 1;
            end
        end
        $display("%s  ROM seek", errors ? "FAIL:" : "ok:  ");

        // ---------------- 3. SDRAM source ----------------
        wait (ready);
        for (i = 0; i < 256; i = i + 1) wr_word(21'h1000 + i);     // bytes 0x4000..0x43FF
        sel = 1;
        check_range(23'h4000, 64);
        check_range(23'h4001, 1);
        check_range(23'h4003, 2);
        check_range(23'h4005, 333);
        check_range(23'h40FE, 517);
        // restart in the middle of a transfer
        start_mem(23'h4010, 100);
        for (i = 0; i < 9; i = i + 1) get(b0);
        check_range(23'h4202, 77);
        $display("%s  SDRAM byte ranges (unaligned, restart)", errors ? "FAIL:" : "ok:  ");

        // back to the ROM
        sel = 0;
        @(posedge clk) begin seek <= 1; seek_addr <= 0; end
        @(posedge clk) seek <= 0;
        get(b0);
        if (b0 !== ref_rom[0]) begin $display("FAIL: ROM after switching back"); errors = errors + 1; end

        if (mem.errors != 0) begin
            $display("FAIL: %0d SDRAM protocol errors", mem.errors); errors = errors + mem.errors;
        end
        if (errors == 0) $display("PASS tb_bytesrc");
        else             $display("FAIL tb_bytesrc (%0d errors)", errors);
        $finish;
    end

    initial begin
        #100_000_000;
        $display("FAIL tb_bytesrc: timeout");
        $finish;
    end
endmodule
