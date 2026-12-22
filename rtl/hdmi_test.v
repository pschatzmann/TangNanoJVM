// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// HDMI step 1 (make HDMI_TEST=1): 640 x 480 colour bars with a white frame
// and a square that bounces once per frame, so a monitor shows whether the
// TMDS output works. LED 0 blinks at about 1.5 Hz from the pixel clock,
// LED 1 is on while the HDMI PLL is locked.
module top (
    input  wire       clk_27m,
    output wire [5:0] led,                 // active low
    output wire       tmds_clk_p,
    output wire       tmds_clk_n,
    output wire [2:0] tmds_d_p,
    output wire [2:0] tmds_d_n
);
    wire       clk_pix, lock;
    reg  [3:0] rst_cnt = 4'd15;
    wire       rst = rst_cnt != 0;
    always @(posedge clk_pix)
        if (!lock) rst_cnt <= 4'd15;
        else if (rst_cnt != 0) rst_cnt <= rst_cnt - 1'b1;

    wire [9:0] x, y, tr, tg, tb;
    wire       active, frame;
    reg [23:0] rgb;

    // bouncing 64 x 64 square
    reg [9:0] sx = 10'd100, sy = 10'd100;
    reg       dx = 1'b1, dy = 1'b1;
    always @(posedge clk_pix)
        if (frame) begin
            sx <= dx ? sx + 2'd2 : sx - 2'd2;
            sy <= dy ? sy + 2'd2 : sy - 2'd2;
            if (dx && sx >= 10'd640 - 10'd64 - 10'd2) dx <= 1'b0;
            if (!dx && sx <= 10'd2) dx <= 1'b1;
            if (dy && sy >= 10'd480 - 10'd64 - 10'd2) dy <= 1'b0;
            if (!dy && sy <= 10'd2) dy <= 1'b1;
        end

    // pixel source, latency 1: eight bars of 80 pixels, a grey ramp below
    wire [2:0] bar = x < 80 ? 3'd0 : x < 160 ? 3'd1 : x < 240 ? 3'd2 : x < 320 ? 3'd3 :
                     x < 400 ? 3'd4 : x < 480 ? 3'd5 : x < 560 ? 3'd6 : 3'd7;
    wire border = x == 0 || x == 639 || y == 0 || y == 479;
    wire square = x >= sx && x < sx + 10'd64 && y >= sy && y < sy + 10'd64;
    always @(posedge clk_pix)
        if (border)        rgb <= 24'hFFFFFF;
        else if (square)   rgb <= 24'hFF8000;
        else if (y >= 400) rgb <= {3{x[9:2]}};
        else case (bar)
            3'd0: rgb <= 24'hFFFFFF;
            3'd1: rgb <= 24'hFFFF00;
            3'd2: rgb <= 24'h00FFFF;
            3'd3: rgb <= 24'h00FF00;
            3'd4: rgb <= 24'hFF00FF;
            3'd5: rgb <= 24'hFF0000;
            3'd6: rgb <= 24'h0000FF;
            default: rgb <= 24'h000000;
        endcase

    hdmi_out #(.LAT(1)) u_out (
        .clk(clk_pix), .rst(rst), .x(x), .y(y), .active(active), .frame(frame), .vblank(),
        .rgb(rgb), .tmds_r(tr), .tmds_g(tg), .tmds_b(tb));

    hdmi_phy u_phy (
        .clk_27m(clk_27m), .clk_pix(clk_pix), .lock(lock), .rst(rst),
        .tmds_r(tr), .tmds_g(tg), .tmds_b(tb),
        .tmds_clk_p(tmds_clk_p), .tmds_clk_n(tmds_clk_n), .tmds_d_p(tmds_d_p), .tmds_d_n(tmds_d_n));

    reg [23:0] blink;
    always @(posedge clk_pix) blink <= blink + 1'b1;
    assign led = ~{4'b0000, lock, blink[23]};
endmodule
