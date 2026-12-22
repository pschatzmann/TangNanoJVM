// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// 27 MHz -> 54 MHz core clock for the Tang Nano 20K (GW2AR-18C).
// Pattern from TangNanoLogicAnalyzer/rtl/pll.v; values from apycula gowin_pll:
//   PFD    = 27 / (IDIV_SEL+1)        = 27 MHz
//   CLKOUT = PFD * (FBDIV_SEL+1)      = 54 MHz
//   VCO    = CLKOUT * ODIV_SEL        = 864 MHz (500..1250 MHz)
// CLKOUTP is the same frequency shifted 180 degrees (SDRAM clock).
module pll (
    input  wire clkin,
    output wire clkout,
    output wire clkoutp,
    output wire lock
);
    rPLL #(
        .FCLKIN("27"),
        .IDIV_SEL(0),
        .FBDIV_SEL(1),
        .ODIV_SEL(16),
        .DYN_IDIV_SEL("false"),
        .DYN_FBDIV_SEL("false"),
        .DYN_ODIV_SEL("false"),
        .DYN_SDIV_SEL(2),
        .DYN_DA_EN("false"),
        .PSDA_SEL("1000"),         // CLKOUTP phase: 8 x 22.5 = 180 degrees
        .DUTYDA_SEL("1000"),
        .CLKFB_SEL("internal"),
        .CLKOUT_BYPASS("false"),
        .CLKOUTP_BYPASS("false"),
        .CLKOUTD_BYPASS("false"),
        .CLKOUTD_SRC("CLKOUT"),
        .CLKOUTD3_SRC("CLKOUT"),
        .DEVICE("GW2AR-18C")
    ) u_pll (
        .CLKIN(clkin),
        .CLKFB(1'b0),
        .RESET(1'b0),
        .RESET_P(1'b0),
        .FBDSEL(6'b0),
        .IDSEL(6'b0),
        .ODSEL(6'b0),
        .PSDA(4'b0),
        .DUTYDA(4'b0),
        .FDLY(4'b0),
        .CLKOUT(clkout),
        .LOCK(lock),
        .CLKOUTP(clkoutp),
        .CLKOUTD(),
        .CLKOUTD3()
    );
endmodule

// 27 MHz -> 73.29 MHz audio clock for i2s_out (the second rPLL; HDMI builds
// use it for video and have no audio):
//   PFD    = 27 / (IDIV_SEL+1)        = 3.857 MHz
//   CLKOUT = PFD * (FBDIV_SEL+1)      = 27 * 19 / 7 = 73.2857 MHz
//   VCO    = CLKOUT * ODIV_SEL        = 586 MHz
// BCLK = CLKOUT / (2 div) with an integer div: 44.1 kHz rates are 0.13 %
// off, 48 kHz rates 0.6 % (div 12: 47712 Hz), but BCLK has no jitter.
module pll_audio (
    input  wire clkin,
    output wire clkout,
    output wire lock
);
    rPLL #(
        .FCLKIN("27"),
        .IDIV_SEL(6),
        .FBDIV_SEL(18),
        .ODIV_SEL(8),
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
        .CLKIN(clkin), .CLKFB(1'b0), .RESET(1'b0), .RESET_P(1'b0),
        .FBDSEL(6'b0), .IDSEL(6'b0), .ODSEL(6'b0), .PSDA(4'b0), .DUTYDA(4'b0), .FDLY(4'b0),
        .CLKOUT(clkout), .LOCK(lock), .CLKOUTP(), .CLKOUTD(), .CLKOUTD3());
endmodule
