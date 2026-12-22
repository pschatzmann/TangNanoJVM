// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// CH9350L keyboard/mouse receiver (working state 2: fixed-length frames
// without checksum, see docs/SPEC.md "Mouse and keyboard via a CH9350 module").
//
//   57 AB 01 + 8 bytes   keyboard boot report (modifiers, reserved, 6 keys)
//   57 AB 02 + 4 bytes   relative mouse (buttons, dx, dy, wheel; signed)
//   57 AB 80 + 1 byte    status (ignored)
//
// Mouse frames move a cursor position clamped to [0, xmax] x [0, ymax] in
// hardware. Keyboard frames, and mouse frames whose buttons changed or whose
// wheel moved, go into a 16-word event FIFO:
//   keyboard: {8'h01, mod, key1, key2}, then {key3, key4, key5, key6}
//   mouse:    {8'h02, buttons, wheel, 8'h00}
// A keyboard event is only pushed when both of its words fit.
module km_rx #(
    parameter integer CLKS_PER_BIT = 469          // 115200 baud at 54 MHz
) (
    input  wire        clk,
    input  wire        rst,
    input  wire        rx,                        // synchronised to clk
    input  wire        en,
    // cursor
    input  wire        warp,                      // set the position
    input  wire [11:0] warp_x, warp_y,
    input  wire        lim_we,
    input  wire [11:0] lim_x, lim_y,
    output reg  [11:0] mx, my,
    output reg  [7:0]  mbtn,
    // event FIFO
    input  wire        pop,
    output wire [31:0] ev_data,                   // the oldest event when ev_ok
    output wire        ev_ok,
    output wire [4:0]  ev_count
);
    wire [7:0] b;
    wire       bv;
    uart_rx #(.CLKS_PER_BIT(CLKS_PER_BIT)) u_rx (
        .clk(clk), .rst(rst || !en), .rx(rx), .data(b), .valid(bv));

    // ---- frame parser
    localparam P_57 = 2'd0, P_AB = 2'd1, P_TY = 2'd2, P_DATA = 2'd3;
    reg [1:0]  ps;
    reg [7:0]  ty;
    reg [3:0]  n;                                 // payload bytes received
    reg [63:0] pay;                               // payload, first byte in 7:0
    reg        done;                              // frame complete (one cycle)

    wire [3:0] len = ty == 8'h01 ? 4'd8 : ty == 8'h02 ? 4'd4 : 4'd1;

    always @(posedge clk) begin
        done <= 1'b0;
        if (rst || !en) begin
            ps <= P_57;
        end else if (bv) begin
            case (ps)
            P_57: if (b == 8'h57) ps <= P_AB;
            P_AB: ps <= b == 8'hAB ? P_TY : b == 8'h57 ? P_AB : P_57;
            P_TY: begin
                if (b == 8'h01 || b == 8'h02 || b == 8'h80) begin
                    ty <= b;
                    n  <= 4'd0;
                    ps <= P_DATA;
                end else
                    ps <= b == 8'h57 ? P_AB : P_57;
            end
            P_DATA: begin
                pay <= {b, pay[63:8]};
                n   <= n + 1'b1;
                if (n + 1'b1 == len) begin
                    done <= 1'b1;
                    ps   <= P_57;
                end
            end
            endcase
        end
    end

    // payload aligned: byte i of the frame in f[i]
    wire [7:0] f0 = ty == 8'h01 ? pay[7:0]   : pay[39:32];
    wire [7:0] f1 = ty == 8'h01 ? pay[15:8]  : pay[47:40];
    wire [7:0] f2 = ty == 8'h01 ? pay[23:16] : pay[55:48];
    wire [7:0] f3 = ty == 8'h01 ? pay[31:24] : pay[63:56];
    wire [7:0] k5 = pay[47:40], k6 = pay[55:48], k7 = pay[63:56], k4 = pay[39:32];

    // ---- cursor
    reg [11:0] xmax, ymax;
    wire signed [13:0] nx = $signed({2'b00, mx}) + $signed(f1);
    wire signed [13:0] ny = $signed({2'b00, my}) + $signed(f2);

    // ---- event FIFO (16 x 32 in a block RAM: one address, the write
    // pointer when pushing, else the read pointer; ev_ok when the output
    // register holds the entry at rp)
    reg [4:0]  wp, rp;
    reg        push2;                             // second keyboard word pending
    reg [31:0] w2;
    assign ev_count = wp - rp;

    wire push_k = !push2 && done && ty == 8'h01 && ev_count < 5'd15;     // room for both words
    wire push_m = !push2 && done && ty == 8'h02 &&
                  (f0 != mbtn || f3 != 8'd0) && ev_count != 5'd16;
    wire        fw = !rst && (push2 || push_k || push_m);
    wire [31:0] fd = push2 ? w2 : push_k ? {8'h01, f0, f2, f3} : {8'h02, f0, f3, 8'h00};
    wire [8:0]  fa = fw ? {5'd0, wp[3:0]} : {5'd0, rp[3:0]};
    reg  [31:0] fmem [0:511];
    reg  [31:0] fq;
    reg  [3:0]  fqa;
    reg         fqw;
    always @(posedge clk) begin
        if (fw) fmem[fa] <= fd;
        fq  <= fmem[fa];
        fqa <= fa[3:0];
        fqw <= fw;
    end
    assign ev_data = fq;
    assign ev_ok   = !fqw && fqa == rp[3:0];

    always @(posedge clk) begin
        if (rst) begin
            mx    <= 12'd0;
            my    <= 12'd0;
            mbtn  <= 8'd0;
            xmax  <= 12'd639;
            ymax  <= 12'd479;
            wp    <= 5'd0;
            rp    <= 5'd0;
            push2 <= 1'b0;
        end else begin
            if (pop && ev_count != 0) rp <= rp + 1'b1;
            if (lim_we) begin
                xmax <= lim_x;
                ymax <= lim_y;
            end
            if (warp) begin
                mx <= warp_x;
                my <= warp_y;
            end
            if (push2) begin
                wp    <= wp + 1'b1;
                push2 <= 1'b0;
            end else if (push_k) begin
                w2    <= {k4, k5, k6, k7};
                wp    <= wp + 1'b1;
                push2 <= 1'b1;
            end else if (done && ty == 8'h02) begin
                mbtn <= f0;
                if (!warp) begin
                    mx <= nx < 0 ? 12'd0 : nx > $signed({2'b00, xmax}) ? xmax : nx[11:0];
                    my <= ny < 0 ? 12'd0 : ny > $signed({2'b00, ymax}) ? ymax : ny[11:0];
                end
                if (push_m) wp <= wp + 1'b1;
            end
        end
    end
endmodule
