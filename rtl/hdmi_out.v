// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// DVI video output, 640 x 480 at 60 Hz (VGA timing, 25.2 MHz pixel clock,
// 800 x 525 total, negative sync pulses), in the pixel clock domain.
//
// x / y / active name the pixel whose colour must be on rgb LAT cycles
// later (the pixel source's latency); sync and DE are delayed to match.
// The three 10-bit TMDS words go to hdmi_phy (OSER10 sends bit 0 first).
module hdmi_out #(
    parameter integer LAT = 1
) (
    input  wire        clk,                // pixel clock
    input  wire        rst,
    output reg  [9:0]  x,
    output reg  [9:0]  y,
    output wire        active,             // x < 640 && y < 480
    output wire        frame,              // first cycle of a frame (x = y = 0)
    output wire        vblank,             // y >= 480
    input  wire [23:0] rgb,                // {r, g, b}
    output wire [9:0]  tmds_r,
    output wire [9:0]  tmds_g,
    output wire [9:0]  tmds_b
);
    localparam H_ACT = 640, H_FP = 16, H_SYNC = 96, H_BP = 48;
    localparam V_ACT = 480, V_FP = 10, V_SYNC = 2, V_BP = 33;
    localparam H_TOT = H_ACT + H_FP + H_SYNC + H_BP;   // 800
    localparam V_TOT = V_ACT + V_FP + V_SYNC + V_BP;   // 525

    // the counters, and flags for the ranges (set and cleared at equality
    // points: range compares would be ALU chains)
    reg h_act, v_act, hs, vs;              // x < 640, y < 480, sync pulses (active low)
    always @(posedge clk) begin
        if (rst) begin
            x     <= 10'd0;
            y     <= 10'd0;
            h_act <= 1'b1;
            v_act <= 1'b1;
            hs    <= 1'b1;
            vs    <= 1'b1;
        end else begin
            if (x == H_TOT - 1) begin
                x     <= 10'd0;
                h_act <= 1'b1;
                if (y == V_TOT - 1) begin
                    y     <= 10'd0;
                    v_act <= 1'b1;
                end else
                    y <= y + 1'b1;
                if (y == V_ACT - 1)                  v_act <= 1'b0;
                if (y == V_ACT + V_FP - 1)           vs    <= 1'b0;
                if (y == V_ACT + V_FP + V_SYNC - 1)  vs    <= 1'b1;
            end else
                x <= x + 1'b1;
            if (x == H_ACT - 1)                      h_act <= 1'b0;
            if (x == H_ACT + H_FP - 1)               hs    <= 1'b0;
            if (x == H_ACT + H_FP + H_SYNC - 1)      hs    <= 1'b1;
        end
    end

    assign active = h_act && v_act;
    assign frame  = x == 0 && y == 0;
    assign vblank = !v_act;

    // delay DE and sync by the source latency
    reg [LAT*3+2:0] dl;                    // 3 more bits than needed: no empty slice
    always @(posedge clk)
        if (rst) dl <= {(LAT+1){3'b011}};
        else     dl <= {dl[LAT*3-1:0], active, vs, hs};
    wire de_d = dl[LAT*3-1], vs_d = dl[LAT*3-2], hs_d = dl[LAT*3-3];

    tmds_enc u_b (.clk(clk), .rst(rst), .de(de_d), .d(rgb[7:0]),   .c({vs_d, hs_d}), .q(tmds_b));
    tmds_enc u_g (.clk(clk), .rst(rst), .de(de_d), .d(rgb[15:8]),  .c(2'b00),        .q(tmds_g));
    tmds_enc u_r (.clk(clk), .rst(rst), .de(de_d), .d(rgb[23:16]), .c(2'b00),        .q(tmds_r));
endmodule
