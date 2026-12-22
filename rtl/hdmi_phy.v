// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// HDMI/DVI physical layer for the Tang Nano 20K: a second rPLL makes the
// 5x serial clock (27 MHz * 14 / 3 = 126 MHz, VCO 504 MHz), CLKDIV /5 the
// 25.2 MHz pixel clock; three OSER10 serialisers and four true-LVDS output
// buffers on the HDMI socket (pins 33/34 clock, 35-40 data; LVDS25 in the
// constraints). Primitive usage as in the apicula DVI example.
module hdmi_phy (
    input  wire       clk_27m,
    output wire       clk_pix,
    output wire       lock,
    input  wire       rst,                 // serialiser reset (pixel domain)
    input  wire [9:0] tmds_r,
    input  wire [9:0] tmds_g,
    input  wire [9:0] tmds_b,
    output wire       tmds_clk_p,
    output wire       tmds_clk_n,
    output wire [2:0] tmds_d_p,
    output wire [2:0] tmds_d_n
);
    wire clk_ser;
    rPLL #(
        .FCLKIN("27"),
        .IDIV_SEL(2),
        .FBDIV_SEL(13),
        .ODIV_SEL(4),
        .DYN_IDIV_SEL("false"),
        .DYN_FBDIV_SEL("false"),
        .DYN_ODIV_SEL("false"),
        .DYN_SDIV_SEL(2),
        .DYN_DA_EN("false"),
        .PSDA_SEL("0000"),
        .DUTYDA_SEL("1000"),
        .CLKFB_SEL("internal"),
        .CLKOUT_BYPASS("false"),
        .CLKOUTP_BYPASS("false"),
        .CLKOUTD_BYPASS("false"),
        .CLKOUTD_SRC("CLKOUT"),
        .CLKOUTD3_SRC("CLKOUT"),
        .DEVICE("GW2AR-18C")
    ) u_pll (
        .CLKIN(clk_27m), .CLKFB(1'b0), .RESET(1'b0), .RESET_P(1'b0),
        .FBDSEL(6'b0), .IDSEL(6'b0), .ODSEL(6'b0), .PSDA(4'b0), .DUTYDA(4'b0), .FDLY(4'b0),
        .CLKOUT(clk_ser), .LOCK(lock), .CLKOUTP(), .CLKOUTD(), .CLKOUTD3());

    CLKDIV #(.DIV_MODE("5")) u_div (
        .HCLKIN(clk_ser), .RESETN(lock), .CALIB(1'b0), .CLKOUT(clk_pix));

    wire [2:0] ser;
    wire [9:0] w [0:2];
    assign w[0] = tmds_b;
    assign w[1] = tmds_g;
    assign w[2] = tmds_r;
    genvar i;
    generate
        for (i = 0; i < 3; i = i + 1) begin : g_ser
            OSER10 u_ser (
                .PCLK(clk_pix), .FCLK(clk_ser), .RESET(rst),
                .D0(w[i][0]), .D1(w[i][1]), .D2(w[i][2]), .D3(w[i][3]), .D4(w[i][4]),
                .D5(w[i][5]), .D6(w[i][6]), .D7(w[i][7]), .D8(w[i][8]), .D9(w[i][9]),
                .Q(ser[i]));
        end
    endgenerate

    TLVDS_OBUF u_ck (.I(clk_pix), .O(tmds_clk_p), .OB(tmds_clk_n));
    TLVDS_OBUF u_d0 (.I(ser[0]),  .O(tmds_d_p[0]), .OB(tmds_d_n[0]));
    TLVDS_OBUF u_d1 (.I(ser[1]),  .O(tmds_d_p[1]), .OB(tmds_d_n[1]));
    TLVDS_OBUF u_d2 (.I(ser[2]),  .O(tmds_d_p[2]), .OB(tmds_d_n[2]));
endmodule
