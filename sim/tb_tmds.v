// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// hdmi_out: decodes the three TMDS channels back and checks, for one full
// frame and the start of the next, the control symbols (blue carries
// HSYNC/VSYNC, negative pulses of 96 pixels and 2 lines at the VGA
// positions), DE (640 x 480), every pixel against the source pattern, and
// the running DC balance of each channel.
`timescale 1ns/1ps
module tb_tmds;
    reg clk = 0, rst = 1;
    always #2 clk = ~clk;

    wire [9:0] x, y, tr, tg, tb;
    wire       active, frame;
    reg [23:0] rgb;
    function [23:0] pat(input [9:0] px, input [9:0] py);
        pat = {px[7:0] ^ py[7:0], px[9:2], py[8:1] + px[3:0]};
    endfunction
    always @(posedge clk) rgb <= pat(x, y);         // latency 1

    hdmi_out #(.LAT(1)) dut (.clk(clk), .rst(rst), .x(x), .y(y), .active(active),
        .frame(frame), .vblank(), .rgb(rgb), .tmds_r(tr), .tmds_g(tg), .tmds_b(tb));

    // decoder
    function [9:0] dec(input [9:0] q);          // {is_ctrl, c[1:0] or 0, data[7:0]} packed below
        reg [7:0] v, d;
        integer i;
        begin
            case (q)
            10'b1101010100: dec = {1'b1, 1'b0, 8'd0};
            10'b0010101011: dec = {1'b1, 1'b0, 8'd1};
            10'b0101010100: dec = {1'b1, 1'b0, 8'd2};
            10'b1010101011: dec = {1'b1, 1'b0, 8'd3};
            default: begin
                v = q[9] ? ~q[7:0] : q[7:0];
                d[0] = v[0];
                for (i = 1; i < 8; i = i + 1) d[i] = q[8] ? v[i] ^ v[i-1] : ~(v[i] ^ v[i-1]);
                dec = {1'b0, 1'b0, d};
            end
            endcase
        end
    endfunction
    function integer bal(input [9:0] q);         // ones - zeros
        integer i;
        begin
            bal = 0;
            for (i = 0; i < 10; i = i + 1) bal = bal + (q[i] ? 1 : -1);
        end
    endfunction

    // the words of pixel (x, y) appear LAT + 1 = 2 cycles after x, y
    reg [9:0] x1, y1, x2, y2;
    always @(posedge clk) begin x1 <= x; y1 <= y; x2 <= x1; y2 <= y1; end

    integer errors = 0, cyc = 0, frames = 0, db = 0, dg = 0, dr = 0, maxd = 0;
    integer hs_len = 0, hs_start = -1, vs_lines = 0, de_px = 0;
    reg [9:0] b, g, r;
    reg [23:0] want;
    reg        hsn, vsn, prev_hs = 1;
    always @(posedge clk) if (!rst) begin
        cyc = cyc + 1;
        if (cyc > 3) begin
            b = dec(tb); g = dec(tg); r = dec(tr);
            if (x2 < 640 && y2 < 480) begin
                want = pat(x2, y2);
                de_px = de_px + 1;
                if (b[9] || g[9] || r[9] || {r[7:0], g[7:0], b[7:0]} !== want) begin
                    if (errors < 10) $display("FAIL pixel %0d,%0d: %h %h %h want %h", x2, y2, tr, tg, tb, want);
                    errors = errors + 1;
                end
                db = db + bal(tb); dg = dg + bal(tg); dr = dr + bal(tr);
                if (db > maxd) maxd = db; if (-db > maxd) maxd = -db;
                if (dg > maxd) maxd = dg; if (-dg > maxd) maxd = -dg;
                if (dr > maxd) maxd = dr; if (-dr > maxd) maxd = -dr;
            end else begin
                db = 0; dg = 0; dr = 0;
                if (!b[9] || !g[9] || !r[9] || g[1:0] != 0 || r[1:0] != 0) begin
                    if (errors < 10) $display("FAIL blank %0d,%0d: not a control symbol %h %h %h", x2, y2, tr, tg, tb);
                    errors = errors + 1;
                end
                hsn = b[0];
                vsn = b[1];
                if (hsn !== (x2 < 656 || x2 >= 752)) begin
                    if (errors < 10) $display("FAIL hsync at %0d,%0d", x2, y2);
                    errors = errors + 1;
                end
                if (vsn !== (y2 < 490 || y2 >= 492)) begin
                    if (errors < 10) $display("FAIL vsync at %0d,%0d", x2, y2);
                    errors = errors + 1;
                end
                if (!vsn && x2 == 700) vs_lines = vs_lines + 1;
            end
            if (x2 == 799 && y2 == 524) frames = frames + 1;
        end
    end

    initial begin
        repeat (3) @(posedge clk);
        rst = 0;
        wait (frames == 1);
        repeat (2000) @(posedge clk);
        if (de_px < 640 * 480) begin
            $display("FAIL: %0d DE pixels", de_px);
            errors = errors + 1;
        end
        if (vs_lines != 2) begin
            $display("FAIL: vsync %0d lines", vs_lines);
            errors = errors + 1;
        end
        if (maxd > 20) begin
            $display("FAIL: DC balance drifts to %0d", maxd);
            errors = errors + 1;
        end
        $display("frame %0d cycles, max disparity in a line %0d", cyc, maxd);
        if (errors == 0) $display("PASS");
        else $display("FAIL (%0d errors)", errors);
        $finish;
    end
endmodule
