// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// rtl/blitter.v with the behavioural SDRAM: FILLs (odd edges, a span
// across word 256 of the line = the bank boundary, clipping, negative
// positions, empty sizes) and GLYPHs (16 and 32 pixels wide, all four alpha
// levels, clipped at the left and the bottom) drawn into a frame buffer,
// compared pixel by pixel with a reference model.
`timescale 1ns/1ps
module tb_blit;
    reg clk = 0, rst = 1;
    always #9.259 clk = ~clk;

    localparam [20:0] FB = 21'h180000;          // word address (byte 0x600000)
    localparam integer ROWS = 64;               // lines compared

    reg         we = 0;
    reg  [3:0]  reg_n = 0;
    reg  [31:0] wdata = 0;
    wire        ready, busy;
    wire        freq, f_next, fack;
    wire [20:0] faddr;
    wire [8:0]  flen;
    wire [31:0] fwdata;
    wire [3:0]  fmask;
    wire        ack, rd_valid, mready;
    wire [2:0]  rd_idx;
    wire [31:0] rd_data;

    sdram_ctrl mem (
        .clk(clk), .rst(rst), .sd_ras_n(), .sd_cas_n(), .sd_we_n(), .sd_addr(), .sd_ba(),
        .sd_dqm(), .sd_dq(), .ready(mready), .cal_fail(), .cal_bit_ok(), .cal_sel(),
        .req(1'b0), .we(1'b0), .addr(21'd0), .wdata(32'd0), .wmask(4'd0),
        .ack(ack), .rd_valid(rd_valid), .rd_idx(rd_idx), .rd_data(rd_data),
        .vreq(1'b0), .vaddr(21'd0), .vlen(9'd0), .vack(), .v_valid(),
        .freq(freq), .faddr(faddr), .flen(flen), .fwdata(fwdata), .fmask(fmask),
        .f_next(f_next), .fack(fack));

    blitter dut (.clk(clk), .rst(rst), .we(we), .reg_n(reg_n), .wdata(wdata),
        .ready(ready), .busy(busy), .freq(freq), .faddr(faddr), .flen(flen),
        .fwdata(fwdata), .fmask(fmask), .f_next(f_next), .fack(fack));

    // reference
    reg [15:0] ref_fb [0:ROWS * 640 - 1];
    integer cx0 = 0, cy0 = 0, cx1 = 640, cy1 = 480, px = 0, py = 0, gw = 0;
    reg [15:0] col = 0, c1 = 0, c2 = 0;
    integer i, j;
    task rset(input integer x, input integer y, input [15:0] c);
        if (x >= cx0 && x < cx1 && y >= cy0 && y < cy1 && y < ROWS && x >= 0 && y >= 0)
            ref_fb[y * 640 + x] = c;
    endtask

    task wr(input [3:0] r, input [31:0] v);
        begin
            @(posedge clk);
            while (!ready) @(posedge clk);
            we <= 1; reg_n <= r; wdata <= v;
            @(posedge clk);
            we <= 0;
        end
    endtask
    task clip(input integer x0, input integer y0, input integer x1, input integer y1);
        begin
            wr(1, {y0[15:0], x0[15:0]});
            wr(2, {y1[15:0], x1[15:0]});
            cx0 = x0; cy0 = y0; cx1 = x1; cy1 = y1;
        end
    endtask
    task fill(input integer x, input integer y, input integer w, input integer h, input [15:0] c);
        begin
            wr(3, c);
            wr(5, {y[15:0] & 16'h0FFF, x[15:0] & 16'h0FFF});
            wr(6, {h[15:0], w[15:0]});
            for (j = y; j < y + h; j = j + 1)
                for (i = x; i < x + w; i = i + 1) rset(i, j, c);
        end
    endtask
    // glyph: rows of 2-bit alphas from a formula
    function [1:0] ga(input integer gx, input integer gy, input integer n);
        ga = (gx * 3 + gy * 5 + n) % 4;
    endfunction
    task glyph(input integer x, input integer y, input integer w, input integer h, input integer n);
        reg [63:0] r;
        begin
            wr(3, 16'hF800); wr(4, {16'h07E0, 16'h001F});
            col = 16'hF800; c2 = 16'h07E0; c1 = 16'h001F;
            wr(5, {y[15:0] & 16'h0FFF, x[15:0] & 16'h0FFF});
            wr(7, w);
            for (j = 0; j < h; j = j + 1) begin
                r = 0;
                for (i = 0; i < w; i = i + 1) begin
                    r[2 * i +: 2] = ga(i, j, n);
                    if (ga(i, j, n) != 0)
                        rset(x + i, y + j, ga(i, j, n) == 3 ? col : ga(i, j, n) == 2 ? c2 : c1);
                end
                wr(8, r[31:0]);
                if (w > 16) wr(8, r[63:32]);
            end
        end
    endtask

    integer errors = 0, x, y;
    reg [31:0] wv;
    initial begin
        for (i = 0; i < ROWS * 640; i = i + 1) ref_fb[i] = 0;
        repeat (4) @(posedge clk);
        rst <= 0;
        wait (mready);
        wr(0, 32'h600000);
        fill(0, 0, 640, ROWS, 16'h1234);            // background
        fill(3, 2, 7, 3, 16'hAAAA);                 // odd start, odd end
        fill(500, 5, 30, 4, 16'h5555);              // across word 256 (pixel 512)
        fill(-5, 10, 12, 2, 16'h0F0F);              // negative x
        fill(630, 12, 20, 1, 16'hF0F0);             // beyond the right edge
        fill(100, 14, 0, 5, 16'hFFFF);              // empty
        clip(50, 20, 91, 30);
        fill(40, 15, 100, 100, 16'h7777);           // clipped on all sides
        clip(0, 0, 640, 480);
        glyph(200, 31, 16, 10, 0);
        glyph(301, 31, 32, 12, 1);                  // two words per row, odd x
        clip(410, 0, 640, 50);
        glyph(400, 44, 20, 12, 2);                  // clipped left and bottom
        clip(0, 0, 640, 480);
        glyph(-7, 50, 14, 5, 3);                    // off the left edge
        wait (ready && !busy);
        repeat (10) @(posedge clk);

        for (y = 0; y < ROWS; y = y + 1)
            for (x = 0; x < 640; x = x + 2) begin
                wv = mem.mem[FB + y * 512 + x / 2];
                if (wv !== {ref_fb[y * 640 + x + 1], ref_fb[y * 640 + x]}) begin
                    if (errors < 12) $display("FAIL %0d,%0d: %h want %h", x, y, wv,
                                              {ref_fb[y * 640 + x + 1], ref_fb[y * 640 + x]});
                    errors = errors + 1;
                end
            end
        if (errors == 0) $display("PASS");
        else $display("FAIL (%0d errors)", errors);
        $finish;
    end
endmodule
