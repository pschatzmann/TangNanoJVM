// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Thread stacks: 32-bit slots holding operands, locals and frame records.
//
// One "pair" port accesses the two consecutive slots addr and addr+1 in the
// same cycle (lane 0 = addr, lane 1 = addr+1); each lane has its own write
// enable. Reads have one cycle of latency.
//
// Implementation: two single-port BSRAM banks, even and odd slots, so
// a pair always touches one slot per bank (nextpnr's Gowin backend has no
// placement for true dual-port DPX9 here). Slot addresses are absolute
// (thread region base included).
module jvm_stack #(
    parameter integer WORDS = 1024
) (
    input  wire                     clk,
    input  wire [$clog2(WORDS)-1:0] addr,
    input  wire                     we0,
    input  wire                     we1,
    input  wire [31:0]              wdata0,
    input  wire [31:0]              wdata1,
    output reg  [31:0]              rdata0,      // two cycles after addr
    output reg  [31:0]              rdata1
);
    localparam integer AW = $clog2(WORDS);

    wire [AW-1:0] addr1 = addr + 1'b1;
    wire          sw    = addr[0];                    // lane 0 is in the odd bank
    // row of each bank's slot
    wire [AW-2:0] ea = sw ? addr1[AW-1:1] : addr[AW-1:1];
    wire [AW-2:0] oa = addr[AW-1:1];

    wire          e_we = sw ? we1 : we0;
    wire          o_we = sw ? we0 : we1;
    wire [31:0]   e_wd = sw ? wdata1 : wdata0;
    wire [31:0]   o_wd = sw ? wdata0 : wdata1;

    // Each bank is built from 512 x 32 blocks (row = low 9 bits, block =
    // the bits above). On the board (apycula) BSRAM address pins AD[3:0]
    // have no effect, so only the 36-bit-wide mode (address AD[13:5]) works;
    // a plain 2048-deep array maps to 2048 x 9 blocks and mis-addresses on
    // hardware while passing simulation.
    localparam integer BW = AW - 1;                   // bank address width
    localparam integer RW = BW > 9 ? 9 : BW;          // row bits per block
    localparam integer NB = 1 << (BW - RW);           // blocks per bank
    localparam integer SB = BW > RW ? BW - RW : 1;    // block-select width

    wire [SB-1:0] eb = BW > RW ? ea >> RW : 0;
    wire [SB-1:0] ob = BW > RW ? oa >> RW : 0;
    reg  [SB-1:0] eb_q, ob_q;
    wire [32*NB-1:0] eqv, oqv;                        // block read registers

    genvar b;
    generate for (b = 0; b < NB; b = b + 1) begin : g_blk
        reg [31:0] em [0:(1 << RW)-1];
        reg [31:0] om [0:(1 << RW)-1];
        reg [31:0] eq, oq;
        always @(posedge clk) begin
            if (e_we && eb == b) em[ea[RW-1:0]] <= e_wd;
            eq <= em[ea[RW-1:0]];
        end
        always @(posedge clk) begin
            if (o_we && ob == b) om[oa[RW-1:0]] <= o_wd;
            oq <= om[oa[RW-1:0]];
        end
        assign eqv[32*b +: 32] = eq;
        assign oqv[32*b +: 32] = oq;
    end endgenerate

    always @(posedge clk) begin
        eb_q <= eb;
        ob_q <= ob;
    end
    wire [31:0] e_q = eqv[32*eb_q +: 32];
    wire [31:0] o_q = oqv[32*ob_q +: 32];
    reg        sw_q;

    always @(posedge clk) sw_q <= sw;

    // output register: keeps the lane mux away from the core's capture
    // registers (nextpnr could not route those nets next to the BSRAM)
    always @(posedge clk) begin
        rdata0 <= sw_q ? o_q : e_q;
        rdata1 <= sw_q ? e_q : o_q;
    end
endmodule
