// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// 2D drawing into an RGB565 frame buffer (the layout of rtl/video.v: line
// stride 512 words, two pixels per word, left pixel in bits 15:0), through
// the burst-write port of sdram_ctrl. Everything is clipped to the clip
// rectangle.
//
//   FILL  w x h pixels at (x, y) with the colour.
//   GLYPH a w-pixel-wide (1..32) anti-aliased glyph at (x, y): the rows
//         follow as ROW writes (2 bits per pixel, 16 pixels per word, pixel
//         0 in bits 1:0; ceil(w / 16) words per row). Alpha 0 leaves the
//         pixel, 1 and 2 write the AA colours, 3 the colour; each row is
//         drawn when its last word arrives and the next row goes one line
//         down. The AA colours (1/3 and 2/3 of the way from the background
//         to the colour) are computed by the caller.
//
// Register writes (reg, value), see the I/O table in jvm_system:
//   0 target (byte address), 1 clip origin {y[27:16], x[11:0]},
//   2 clip end (exclusive), 3 colour, 4 AA colours {c2[31:16], c1[15:0]},
//   5 position {y, x} (signed 12 bit), 6 FILL {h, w}, 7 GLYPH w, 8 ROW.
// Registers must only be written while ready is high (jvm_system waits).
module blitter (
    input  wire        clk,
    input  wire        rst,
    input  wire        we,
    input  wire [3:0]  reg_n,
    input  wire [31:0] wdata,
    output wire        ready,              // accepts a command
    output wire        busy,               // drawing
    // burst-write port of sdram_ctrl
    output reg         freq,
    output reg  [20:0] faddr,
    output reg  [8:0]  flen,
    output wire [31:0] fwdata,
    output wire [3:0]  fmask,
    input  wire        f_next,
    input  wire        fack
);
    reg  [20:0] target;
    reg  [9:0]  cx0, cy0, cx1, cy1;
    reg  [15:0] col, c1, c2;
    reg  signed [11:0] px, py;
    reg  [11:0] w, h, row;
    reg         glyph;
    reg  [63:0] bits;                      // glyph row, 32 pixels
    reg         half;                      // first ROW word of a wide row received

    localparam [2:0] B_IDLE = 3'd0, B_GWAIT = 3'd1, B_ROW = 3'd2, B_BURST = 3'd3, B_NEXT = 3'd4;
    reg  [2:0]  st;
    assign ready = st == B_IDLE || st == B_GWAIT;
    assign busy  = !ready;

    // row geometry
    wire signed [12:0] y  = py + (glyph ? 12'sd0 : $signed(row));
    wire signed [12:0] xs = px;
    wire signed [12:0] xe = px + $signed({1'b0, w});
    wire signed [12:0] xa = xs > $signed({3'b000, cx0}) ? xs : $signed({3'b000, cx0});
    wire signed [12:0] xb = xe < $signed({3'b000, cx1}) ? xe : $signed({3'b000, cx1});
    wire        row_vis = y >= $signed({3'b000, cy0}) && y < $signed({3'b000, cy1}) && xa < xb;
    wire [8:0]  wa = xa[9:1];
    wire [8:0]  wb = xb[9:0] - 1'b1 >> 1;
    reg  [8:0]  cw, wend;                  // current word, last word of this burst

    // the word cw: which pixels are inside, and their colours
    // cw runs from wa to wb, so only the first word can start at an odd pixel
    // and only the last word can end before its second pixel
    wire        in0 = !(cw == wa && xa[0]);
    wire        in1 = !(cw == wb && xb[0]);
    wire [4:0]  g0 = {cw[3:0], 1'b0} - xs[4:0];   // index in the glyph row (mod 32)
    wire [4:0]  g1 = {cw[3:0], 1'b1} - xs[4:0];
    wire [1:0]  a0 = glyph ? bits[{g0, 1'b0} +: 2] : 2'd3;
    wire [1:0]  a1 = glyph ? bits[{g1, 1'b0} +: 2] : 2'd3;
    // (colours as arguments: a simulator re-evaluates the assign only when
    // an argument changes)
    function [15:0] pick(input [1:0] a, input [15:0] k3, input [15:0] k2, input [15:0] k1);
        pick = a == 2'd3 ? k3 : a == 2'd2 ? k2 : k1;
    endfunction
    assign fwdata = {pick(a1, col, c2, c1), pick(a0, col, c2, c1)};
    assign fmask  = {{2{in1 && a1 != 0}}, {2{in0 && a0 != 0}}};

    always @(posedge clk) begin
        if (rst) begin
            st     <= B_IDLE;
            freq   <= 1'b0;
            target <= 21'd0;
            cx0 <= 10'd0;   cy0 <= 10'd0;
            cx1 <= 10'd640; cy1 <= 10'd480;
        end else begin
            if (we)
                case (reg_n)
                4'd0: target <= wdata[22:2];
                4'd1: begin cx0 <= wdata[9:0];  cy0 <= wdata[25:16]; end
                4'd2: begin cx1 <= wdata[9:0];  cy1 <= wdata[25:16]; end
                4'd3: col <= wdata[15:0];
                4'd4: begin c1 <= wdata[15:0]; c2 <= wdata[31:16]; end
                4'd5: begin px <= wdata[11:0]; py <= wdata[27:16]; end
                4'd6: if (ready) begin
                    w     <= wdata[11:0];
                    h     <= wdata[27:16];
                    row   <= 12'd0;
                    glyph <= 1'b0;
                    st    <= wdata[11:0] == 0 || wdata[27:16] == 0 ? B_IDLE : B_ROW;
                end
                4'd7: if (ready) begin
                    w     <= {6'd0, wdata[5:0]};
                    glyph <= 1'b1;
                    half  <= 1'b0;
                    st    <= B_GWAIT;
                end
                4'd8: if (st == B_GWAIT) begin
                    if (w > 12'd16 && !half) begin
                        bits[31:0] <= wdata;
                        half       <= 1'b1;
                    end else begin
                        if (w > 12'd16) bits[63:32] <= wdata;
                        else            bits[31:0]  <= wdata;
                        half <= 1'b0;
                        st   <= B_ROW;
                    end
                end
                default: ;
                endcase

            case (st)
            B_ROW:
                if (!row_vis || y > 12'sd479) st <= B_NEXT;
                else begin
                    cw    <= wa;
                    wend  <= wa < 9'd256 && wb >= 9'd256 ? 9'd255 : wb;
                    faddr <= target + {y[9:0], 9'd0} + wa;
                    flen  <= (wa < 9'd256 && wb >= 9'd256 ? 9'd255 : wb) - wa + 1'b1;
                    freq  <= 1'b1;
                    st    <= B_BURST;
                end
            B_BURST: begin
                if (f_next) cw <= cw + 1'b1;
                if (fack) begin
                    if (wend != wb) begin          // second part, from word 256
                        wend  <= wb;
                        faddr <= target + {y[9:0], 9'd0} + 9'd256;
                        flen  <= wb - 9'd255;
                    end else begin
                        freq <= 1'b0;
                        st   <= B_NEXT;
                    end
                end
            end
            B_NEXT:
                if (glyph) begin
                    py <= py + 1'b1;
                    st <= B_GWAIT;
                end else if (row + 1'b1 == h) st <= B_IDLE;
                else begin
                    row <= row + 1'b1;
                    st  <= B_ROW;
                end
            default: ;
            endcase
        end
    end
endmodule
