// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// rtl/video.v with the behavioural SDRAM (sim/sdram_fast.v) and a second
// requester that keeps the request port busy (8-word reads, as the core's
// cache misses do): every visible pixel of frame 2 is compared with the
// frame buffer A, the front buffer is switched to B in the middle of frame
// 2 (frame 2 must not change), frame 3 is compared with B, and the cursor
// overlay is checked in both frames.
`timescale 1ns/1ps
module tb_video;
    reg clk = 0, clk_pix = 0, rst = 1, rst_pix = 1;
    always #9.259 clk = ~clk;              // 54 MHz
    always #19.841 clk_pix = ~clk_pix;     // 25.2 MHz

    localparam [20:0] FB_A = 21'h180000, FB_B = 21'h1C0000;   // word addresses

    reg         en = 0, cur_en = 0;
    reg  [20:0] base = FB_A;
    reg  [11:0] cur_x = 100, cur_y = 200;
    wire [15:0] frames;
    wire        vreq, vack, v_valid, fack;
    wire [20:0] vaddr;
    wire [8:0]  vlen;
    wire [31:0] rd_data;
    wire [9:0]  tr, tg, tb;

    reg         req = 0;
    reg  [20:0] addr = 0;
    wire        ack, rd_valid, ready;
    wire [2:0]  rd_idx;

    sdram_ctrl mem (
        .clk(clk), .rst(rst), .sd_ras_n(), .sd_cas_n(), .sd_we_n(), .sd_addr(), .sd_ba(),
        .sd_dqm(), .sd_dq(), .ready(ready), .cal_fail(), .cal_bit_ok(), .cal_sel(),
        .req(req), .we(1'b0), .addr(addr), .wdata(32'd0), .wmask(4'd0),
        .ack(ack), .rd_valid(rd_valid), .rd_idx(rd_idx), .rd_data(rd_data),
        .vreq(vreq), .vaddr(vaddr), .vlen(vlen), .vack(vack), .v_valid(v_valid),
        .freq(1'b0), .faddr(21'd0), .flen(9'd0), .fwdata(32'd0), .fmask(4'd0),
        .f_next(), .fack(fack));

    video dut (
        .clk(clk), .rst(rst), .clk_pix(clk_pix), .rst_pix(rst_pix),
        .en(en), .base(base), .cur_en(cur_en), .cur_x(cur_x), .cur_y(cur_y), .frames(frames),
        .vreq(vreq), .vaddr(vaddr), .vlen(vlen), .vack(vack), .v_valid(v_valid), .v_data(rd_data),
        .tmds_r(tr), .tmds_g(tg), .tmds_b(tb));

    // frame buffers: A and B differ in every pixel
    function [15:0] pix(input [20:0] fb, input [9:0] px, input [9:0] py);
        pix = fb == FB_A ? {px[4:0], py[5:0], px[9:5] ^ py[4:0]} : ~{py[4:0], px[5:0], py[8:4]};
    endfunction
    integer i, j;
    initial begin
        #1;
        for (j = 0; j < 480; j = j + 1)
            for (i = 0; i < 320; i = i + 1) begin
                mem.mem[FB_A + j * 512 + i] = {pix(FB_A, 2 * i + 1, j), pix(FB_A, 2 * i, j)};
                mem.mem[FB_B + j * 512 + i] = {pix(FB_B, 2 * i + 1, j), pix(FB_B, 2 * i, j)};
            end
    end

    // competing requester: random 8-word reads back to back
    integer seed = 5;
    always @(posedge clk)
        if (!rst && ready) begin
            if (!req) begin
                req  <= 1'b1;
                addr <= $random(seed) & 21'h0FFFFF;
            end else if (ack)
                req <= 1'b0;
        end

    // compare the RGB of every visible pixel (rgb has latency 1 after x, y)
    reg  [9:0] x1, y1;
    reg        a1;
    always @(posedge clk_pix) begin
        x1 <= dut.x;
        y1 <= dut.y;
        a1 <= dut.active;
    end
    function [23:0] rgb565(input [15:0] p);
        rgb565 = {p[15:11], p[15:13], p[10:5], p[10:9], p[4:0], p[4:2]};
    endfunction
    integer errors = 0, checked = 0, cur_px = 0, cur_ok = 0;
    reg [23:0] want;
    reg [20:0] fb;
    reg [3:0]  cdx, cdy;
    always @(posedge clk_pix)
        if (a1 && (frames == 2 || frames == 3)) begin
            fb   = frames == 2 ? FB_A : FB_B;
            want = rgb565(pix(fb, x1, y1));
            if (x1 >= cur_x && x1 < cur_x + 16 && y1 >= cur_y && y1 < cur_y + 16) begin
                cdx = x1 - cur_x;
                cdy = y1 - cur_y;
                if (dut.arrow(cdx, cdy) != 0) begin
                    cur_px = cur_px + 1;
                    if (dut.rgb == (dut.arrow(cdx, cdy) == 2 ? 24'hFFFFFF : 24'h000000))
                        cur_ok = cur_ok + 1;
                    want = dut.rgb;
                end
            end
            if (dut.rgb !== want) begin
                if (errors < 10) $display("FAIL frame %0d pixel %0d,%0d: %h want %h", frames, x1, y1, dut.rgb, want);
                errors = errors + 1;
            end
            checked = checked + 1;
        end

    initial begin
        repeat (4) @(posedge clk);
        rst <= 0;
        @(posedge clk_pix) rst_pix <= 0;
        en <= 1;
        cur_en <= 1;
        wait (frames == 2);
        wait (dut.y == 240);
        base <= FB_B;                        // present in the middle of frame 2
        wait (frames == 4);
        if (checked != 2 * 640 * 480) begin
            $display("FAIL: %0d pixels checked", checked);
            errors = errors + 1;
        end
        if (cur_px < 80 || cur_ok != cur_px) begin
            $display("FAIL: cursor %0d of %0d pixels", cur_ok, cur_px);
            errors = errors + 1;
        end
        $display("pixels checked %0d, cursor pixels %0d", checked, cur_px);
        if (errors == 0) $display("PASS");
        else $display("FAIL (%0d errors)", errors);
        $finish;
    end
endmodule
