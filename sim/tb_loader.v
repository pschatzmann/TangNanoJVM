// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Step 4 testbench: rtl/class_loader.v with the real byte sources.
//  1. start_image: the ROM image (tools/pack_classes.py) through rom_src
//  2. start_one: one class read from SDRAM through byte_src_mux (the
//     ClassLoader.defineClass0 path); its bytes come from ONE_HEX
//  3. dump: the class area is written to loader_dump.txt and the loader
//     status to loader_status.txt; tools/loader_ref.py checks every word
//  4. error paths: bad magic (1), class shorter than declared (3), class
//     longer than declared (3)
`timescale 1ns/1ps
`ifndef ROM_HEX
`define ROM_HEX "loader_test/rom.hex"
`endif
`ifndef ONE_HEX
`define ONE_HEX "loader_test/one.hex"
`endif
`ifndef ONE_LEN
`define ONE_LEN 0
`endif
`ifndef ONE_CLASSES
`define ONE_CLASSES 7          // classes loaded before the error tests
`endif
module tb_loader;
    localparam real    HALF = 9.259;
    localparam integer ROM_BYTES = 32768;
    localparam [22:0]  ONE_ADDR = 23'h400000;     // where the "byte[]" lives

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

    // ports: 0 loader, 1 byte_src_mux reader, 2 testbench writer
    wire        l_req, l_we, r_req, r_we;
    wire [20:0] l_addr, r_addr;
    wire [31:0] l_wdata, r_wdata;
    wire [3:0]  l_wmask, r_wmask;
    reg         w_req = 0;
    reg  [20:0] w_addr = 0;
    reg  [31:0] w_wdata = 0;
    wire [2:0]  d_ack;
    wire [31:0] d_rdata;

    mem_bridge #(.NPORTS(3)) u_bridge (
        .clk(clk), .rst(rst),
        .d_req({w_req, r_req, l_req}), .d_we({1'b1, r_we, l_we}),
        .d_addr({w_addr, r_addr, l_addr}), .d_wdata({w_wdata, r_wdata, l_wdata}),
        .d_wmask({4'hF, r_wmask, l_wmask}), .d_ack(d_ack), .d_rdata(d_rdata),
        .i_req(1'b0), .i_addr(21'd0), .i_ack(), .i_rdata(), .i_flush(1'b0),
        .m_req(m_req), .m_we(m_we), .m_addr(m_addr), .m_wdata(m_wdata),
        .m_wmask(m_wmask), .m_ack(m_ack), .m_rd_valid(m_rd_valid),
        .m_rd_idx(m_rd_idx), .m_rd_data(m_rd_data),
        .stat_hits(), .stat_misses());

    // ---------------- byte sources ----------------
    reg         seek = 0;
    wire [7:0]  rom_data;
    wire        rom_valid, rom_ready;

    rom_src #(.ROM_BYTES(ROM_BYTES), .ROM_FILE(`ROM_HEX)) u_rom (
        .clk(clk), .rst(rst), .seek(seek), .seek_addr(15'd0),
        .data(rom_data), .valid(rom_valid), .ready(rom_ready), .ptr());

    reg         sel = 0, mem_start = 0;
    reg  [22:0] mem_addr = 0, mem_len = 0;
    wire [7:0]  s_data;
    wire        s_valid, s_ready;

    byte_src_mux u_mux (
        .clk(clk), .rst(rst), .sel(sel),
        .rom_data(rom_data), .rom_valid(rom_valid), .rom_ready(rom_ready),
        .mem_start(mem_start), .mem_addr(mem_addr), .mem_len(mem_len), .mem_busy(),
        .d_req(r_req), .d_we(r_we), .d_addr(r_addr), .d_wdata(r_wdata), .d_wmask(r_wmask),
        .d_ack(d_ack[1]), .d_rdata(d_rdata),
        .out_data(s_data), .out_valid(s_valid), .out_ready(s_ready));

    // ---------------- loader ----------------
    reg         start_image = 0, start_one = 0;
    reg  [22:0] one_len = 0;
    wire        busy, done;
    wire [3:0]  error;
    wire [15:0] last_id, class_count, static_used;
    wire [22:0] cursor;

    class_loader dut (
        .clk(clk), .rst(rst),
        .start_image(start_image), .start_one(start_one), .one_len(one_len),
        .busy(busy), .done(done), .error(error), .last_id(last_id),
        .class_count(class_count), .static_used(static_used), .cursor(cursor),
        .in_data(s_data), .in_valid(s_valid), .in_ready(s_ready),
        .d_req(l_req), .d_we(l_we), .d_addr(l_addr), .d_wdata(l_wdata), .d_wmask(l_wmask),
        .d_ack(d_ack[0]), .d_rdata(d_rdata));

    // ---------------- helpers ----------------
    integer errors = 0;
    reg [7:0] one [0:65535];

    task wr_word(input [22:0] ad, input [31:0] w);
        begin
            @(posedge clk);
            w_req <= 1; w_addr <= ad[22:2]; w_wdata <= w;
            @(posedge clk);
            while (!d_ack[2]) @(posedge clk);
            w_req <= 0;
        end
    endtask

    // copy `n` bytes of one[] to SDRAM at `ad` (little-endian lanes)
    task put_bytes(input [22:0] ad, input integer n);
        integer k;
        for (k = 0; k < n; k = k + 4)
            wr_word(ad + k, {one[k + 3], one[k + 2], one[k + 1], one[k]});
    endtask

    task load_one(input [22:0] ad, input [22:0] n, output [3:0] err_out);
        begin
            sel = 1;
            @(posedge clk) begin mem_start <= 1; mem_addr <= ad; mem_len <= n; end
            @(posedge clk) mem_start <= 0;
            @(posedge clk) begin start_one <= 1; one_len <= n; end
            @(posedge clk) start_one <= 0;
            while (!done) @(posedge clk);
            err_out = error;
        end
    endtask

    integer i, fd, t0;
    reg [22:0] saved_cursor;
    reg [15:0] saved_statics;
    reg [3:0] e;
    reg [7:0] saved [0:3];
    initial begin
        for (i = 0; i < 65536; i = i + 1) one[i] = 0;
        $readmemh(`ONE_HEX, one);
        repeat (5) @(posedge clk);
        rst <= 0;                       // non-blocking: no race with the clock edge
        wait (ready);

        // 1. ROM image
        t0 = $time;
        @(posedge clk) start_image <= 1;
        @(posedge clk) start_image <= 0;
        while (!done) @(posedge clk);
        $display("%s  ROM image: %0d classes, error %0d, %0d us", error ? "FAIL:" : "ok:  ",
                 class_count, error, ($time - t0) / 1000);
        if (error) errors = errors + 1;

        // 2. defineClass0 path
        put_bytes(ONE_ADDR, `ONE_LEN);
        load_one(ONE_ADDR, `ONE_LEN, e);
        $display("%s  class from SDRAM: id %0d, error %0d", e ? "FAIL:" : "ok:  ", last_id, e);
        if (e) errors = errors + 1;

        // 3. dump
        fd = $fopen("loader_dump.txt", "w");
        for (i = 23'h001000; i < cursor; i = i + 4)
            $fdisplay(fd, "%06x %08x", i, mem.mem[i >> 2]);
        $fclose(fd);
        fd = $fopen("loader_status.txt", "w");
        $fdisplay(fd, "class_count=%0d cursor=0x%06x static_used=%0d error=%0d",
                  class_count, cursor, static_used, error);
        $fclose(fd);

        // 4. error paths (each failed load leaves the tables unchanged)
        saved_cursor  = cursor;
        saved_statics = static_used;
        for (i = 0; i < 4; i = i + 1) saved[i] = one[i];
        one[0] = 8'hCA; one[1] = 8'hFE; one[2] = 8'hBA; one[3] = 8'hBF;
        put_bytes(ONE_ADDR, `ONE_LEN);
        load_one(ONE_ADDR, `ONE_LEN, e);
        if (e != 1) begin $display("FAIL: bad magic gave error %0d", e); errors = errors + 1; end
        for (i = 0; i < 4; i = i + 1) one[i] = saved[i];
        put_bytes(ONE_ADDR, `ONE_LEN);
        load_one(ONE_ADDR, `ONE_LEN - 9, e);
        if (e != 3) begin $display("FAIL: short class gave error %0d", e); errors = errors + 1; end
        load_one(ONE_ADDR, `ONE_LEN + 5, e);
        if (e != 3) begin $display("FAIL: long class gave error %0d", e); errors = errors + 1; end
        // failed loads must not allocate anything
        if (class_count != `ONE_CLASSES || cursor != saved_cursor || static_used != saved_statics) begin
            $display("FAIL: failed loads changed the allocation (classes %0d, cursor %h, statics %0d)",
                     class_count, cursor, static_used);
            errors = errors + 1;
        end
        if (errors == 0) $display("ok:   error paths (bad magic, short, long), allocation unchanged");

        if (mem.errors != 0) begin
            $display("FAIL: %0d SDRAM protocol errors", mem.errors); errors = errors + mem.errors;
        end
        if (errors == 0) $display("PASS tb_loader");
        else             $display("FAIL tb_loader (%0d errors)", errors);
        $finish;
    end

    initial begin
        #400_000_000;
        $display("FAIL tb_loader: timeout (loader state %0d)", dut.state);
        $finish;
    end
endmodule
