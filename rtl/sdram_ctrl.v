// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Random-access SDRAM controller for the GW2AR-18's embedded 64 Mbit SDR
// SDRAM (2M x 32: 4 banks x 2048 rows x 256 columns), adapted from
// TangNanoLogicAnalyzer/rtl/sdram_ctrl.v (same init sequence and per-bit read
// capture calibration, which is proven on the Tang Nano 20K).
//
// * Closed-page policy: every access is ACTIVATE + READ/WRITE with auto
//   precharge. Simple and predictable; the line cache in mem_bridge hides
//   most of the latency for code fetch.
// * Reads are always 8-word bursts (one 32-byte line) starting at the
//   8-word aligned address. Words come out as rd_valid strobes with their
//   index rd_idx (0..7); ack follows the last word.
// * Writes are single words with byte enables (wmask, 1 = write the byte),
//   driven onto DQM. ack when the write has completed.
// * Auto refresh every ~7.8 us.
// * Read capture calibration, per data bit: after initialisation, pairs of
//   complementary words are written and read back while the bus was driven
//   with the complement just before, so a capture that is too early or too
//   late sees wrong data. Each bit is captured at four candidate points
//   (rising/falling edge, CL and CL+1 cycles). Per bit: the middle of three
//   passing neighbours, else the falling edge at CL, CL+1, and the rising
//   edge at CL last (it passed calibration but failed in use on hardware).
//
// Word address mapping: {row[10:0], bank[1:0], column[7:0]}.
//
// Two more ports for the video output (served before the request port):
// * page-burst read (v*): ACTIVATE once, then a READ every 8 cycles
//   through vlen words (a multiple of 8) of one bank row starting at the
//   8-word aligned vaddr; the last READ auto-precharges. Words come out as
//   v_valid strobes on rd_data (about vlen + 12 cycles for the request).
// * burst write (f*): flen consecutive words (1..256, within one bank row)
//   from faddr, one WRITE per cycle; the source presents each word on
//   fwdata with its byte enables fmask and advances on f_next.
module sdram_ctrl #(
    parameter integer CLK_HZ = 54_000_000,
    parameter integer CL     = 3,
    parameter [31:0]  DATA_MASK = 32'hFFFF_FFFF,
    // 0: no read calibration, every bit is captured on the falling edge at
    // CL (what calibration chose for all 32 bits on the board, sel = 5555..);
    // saves about 400 flip-flops for builds that are short of room (HDMI)
    parameter integer CAL    = 1
) (
    input  wire        clk,
    input  wire        rst,

    // SDRAM pins (SDRAM clock = clk shifted by 180 degrees, generated outside)
    output reg         sd_ras_n,
    output reg         sd_cas_n,
    output reg         sd_we_n,
    output reg  [10:0] sd_addr,
    output reg  [1:0]  sd_ba,
    output reg  [3:0]  sd_dqm,
    inout  wire [31:0] sd_dq,

    // status
    output reg         ready,       // initialised and calibrated
    output reg         cal_fail,
    output reg  [31:0] cal_bit_ok,
    output reg  [63:0] cal_sel,     // per bit 0..31: selected capture point

    // request port: hold req (and the other inputs) until ack
    input  wire        req,
    input  wire        we,
    input  wire [20:0] addr,        // word address
    input  wire [31:0] wdata,
    input  wire [3:0]  wmask,
    output reg         ack,         // one cycle: request complete
    output reg         rd_valid,    // one cycle per burst word
    output reg  [2:0]  rd_idx,
    output reg  [31:0] rd_data,

    // video page-burst read
    input  wire        vreq,
    input  wire [20:0] vaddr,
    input  wire [8:0]  vlen,
    output reg         vack,
    output reg         v_valid,
    // fill burst write
    input  wire        freq,
    input  wire [20:0] faddr,
    input  wire [8:0]  flen,
    input  wire [31:0] fwdata,
    input  wire [3:0]  fmask,
    output wire        f_next,      // the word on fwdata is taken this cycle
    output reg         fack
);
    // ------------------------------------------------------------------
    // Timing in cycles (54 MHz = 18.5 ns; rounded up generously so the
    // same values also work at ~100 MHz)
    // ------------------------------------------------------------------
    localparam integer T_RP   = 3;
    localparam integer T_RCD  = 3;
    localparam integer T_WR   = 3;
    localparam integer T_RFC  = 8;
    localparam integer T_MRD  = 3;
    localparam integer BL     = 8;
    localparam integer T_INIT = CLK_HZ / 5000 + 100;           // 200 us
    localparam integer T_REFI = CLK_HZ / 1_000_000 * 78 / 10;  // 7.8 us
    localparam integer CAL_PAIRS = 16;

    localparam [2:0] C_NOP = 3'b111, C_ACT = 3'b011, C_RD = 3'b101,
                     C_WR  = 3'b100, C_PRE = 3'b010, C_REF = 3'b001,
                     C_MRS = 3'b000;

    // ------------------------------------------------------------------
    // DQ: tristate output and capture registers
    // ------------------------------------------------------------------
    reg  [31:0] dq_out;
    reg         dq_oe;
    assign sd_dq = dq_oe ? dq_out : 32'bz;

    reg  [31:0] dq_p, dq_n;            // sampled on rising / falling edge
    always @(posedge clk) dq_p <= sd_dq;
    always @(negedge clk) dq_n <= sd_dq;

    // two-deep pipeline: {p2, n2} = capture at CL, {p1, n1} = at CL + 1
    reg  [31:0] p1, n1, p2, n2;
    always @(posedge clk) begin
        p1 <= dq_p; n1 <= dq_n;
        p2 <= p1;   n2 <= n1;
    end

    reg  [31:0] cap;                   // word assembled with cal_sel
    integer b, k;
    always @(*) begin
        for (b = 0; b < 32; b = b + 1)
            if (!CAL) cap[b] = n2[b];
            else case (cal_sel[2*b +: 2])
                2'd0: cap[b] = p2[b];
                2'd1: cap[b] = n2[b];
                2'd2: cap[b] = p1[b];
                default: cap[b] = n1[b];
            endcase
    end

    // ------------------------------------------------------------------
    // State machine
    // ------------------------------------------------------------------
    localparam [3:0] S_INIT    = 4'd0,
                     S_IPRE    = 4'd1,
                     S_IREF    = 4'd2,
                     S_IMRS    = 4'd3,
                     S_WAIT    = 4'd4,
                     S_IDLE    = 4'd5,
                     S_WR      = 4'd6,
                     S_RD      = 4'd7,
                     S_RDWAIT  = 4'd8,
                     S_CALWR   = 4'd9,
                     S_CALCLOSE= 4'd10,
                     S_CALNEXT = 4'd11,
                     S_DONE    = 4'd12,
                     S_VRD     = 4'd13,
                     S_FWR     = 4'd14;
    reg [3:0]  state, ret_state;
    reg [15:0] wait_cnt;
    reg [3:0]  init_refs;
    reg        init_done;

    reg [9:0]  refi_cnt;
    reg        ref_req;

    reg        rd_cal;
    reg [20:0] rd_a;
    reg [4:0]  rd_cnt;
    reg [31:0] cal_ok [0:3];
    reg [5:0]  cal_i;
    reg        wr_drive;               // keep DQ driven while a write row is open
    reg [9:0]  vc;                     // cycles since the first video READ / fill WRITE
    reg [8:0]  vn;                     // words of the video / fill request
    reg [7:0]  vcol;
    assign f_next = state == S_FWR && vc < {1'b0, vn};

    function [31:0] cal_pattern(input [3:0] i);
        cal_pattern = {4{i, ~i}} ^ (32'h0000_0001 << i) ^ (32'h8000_0000 >> (i + 4'd1));
    endfunction
    wire [31:0] cal_exp = cal_pattern(cal_i[3:0]);

    reg [31:0] cal_ok_next [0:3];
    always @(*)
        for (k = 0; k < 4; k = k + 1)
            for (b = 0; b < 32; b = b + 1)
                cal_ok_next[k][b] = cal_ok[k][b] &&
                    (k == 0 ? p2[b] : k == 1 ? n2[b] : k == 2 ? p1[b] : n1[b]) === cal_exp[b];

    // Refresh interval timer
    always @(posedge clk) begin
        if (rst || !init_done) begin
            refi_cnt <= 0;
            ref_req  <= 1'b0;
        end else begin
            if (refi_cnt == T_REFI - 1) begin
                refi_cnt <= 0;
                ref_req  <= 1'b1;
            end else
                refi_cnt <= refi_cnt + 1'b1;
            if (state == S_IDLE && ref_req) ref_req <= 1'b0;
        end
    end

    always @(posedge clk) begin
        {sd_ras_n, sd_cas_n, sd_we_n} <= C_NOP;
        sd_dqm   <= 4'b0000;
        dq_oe    <= wr_drive;
        ack      <= 1'b0;
        rd_valid <= 1'b0;
        vack     <= 1'b0;
        v_valid  <= 1'b0;
        fack     <= 1'b0;

        if (rst) begin
            state      <= S_INIT;
            wait_cnt   <= T_INIT;
            ready      <= 1'b0;
            cal_fail   <= 1'b0;
            cal_sel    <= 64'd0;
            cal_bit_ok <= 32'd0;
            init_done  <= 1'b0;
            wr_drive   <= 1'b0;
            dq_oe      <= 1'b0;
        end else begin
            case (state)
            // ---------------- initialisation -------------------------
            S_INIT:
                if (wait_cnt == 0) state <= S_IPRE;
                else wait_cnt <= wait_cnt - 1'b1;
            S_IPRE: begin
                {sd_ras_n, sd_cas_n, sd_we_n} <= C_PRE;
                sd_addr[10] <= 1'b1;
                init_refs   <= 4'd8;
                wait_cnt    <= T_RP - 1;
                state       <= S_WAIT;
                ret_state   <= S_IREF;
            end
            S_IREF: begin
                {sd_ras_n, sd_cas_n, sd_we_n} <= C_REF;
                init_refs <= init_refs - 1'b1;
                wait_cnt  <= T_RFC - 1;
                state     <= S_WAIT;
                ret_state <= (init_refs == 1) ? S_IMRS : S_IREF;
            end
            S_IMRS: begin
                {sd_ras_n, sd_cas_n, sd_we_n} <= C_MRS;
                sd_ba   <= 2'b00;
                // burst read length 8 sequential, single location writes, CL
                sd_addr <= {1'b0, 1'b1, 2'b00, CL[2:0], 1'b0, 3'b011};
                wait_cnt  <= T_MRD - 1;
                state     <= S_WAIT;
                ret_state <= CAL ? S_CALWR : S_IDLE;
                cal_i     <= 0;
                init_done <= 1'b1;
                if (!CAL) begin
                    ready   <= 1'b1;
                    cal_sel <= {32{2'd1}};
                end
            end
            // ---------------- calibration ----------------------------
            // word 2i = P(i), word 2i+1 = ~P(i) at the start of bank 0 row 0
            S_CALWR: begin
                if (cal_i == 0) begin
                    {sd_ras_n, sd_cas_n, sd_we_n} <= C_ACT;
                    sd_ba    <= 2'd0;
                    sd_addr  <= 11'd0;
                    cal_i    <= 1;
                    wr_drive <= 1'b1;
                    dq_oe    <= 1'b1;
                    wait_cnt  <= T_RCD - 1;
                    state     <= S_WAIT;
                    ret_state <= S_CALWR;
                end else if (cal_i <= 2 * CAL_PAIRS) begin
                    {sd_ras_n, sd_cas_n, sd_we_n} <= C_WR;
                    sd_addr <= {6'd0, cal_i[4:0] - 5'd1};
                    dq_out  <= (cal_i[0] ? 32'd0 : 32'hFFFF_FFFF)
                               ^ cal_pattern(cal_i[4:1] - {3'd0, ~cal_i[0]});
                    cal_i   <= cal_i + 1'b1;
                end else begin
                    wait_cnt  <= T_WR - 1;
                    state     <= S_WAIT;
                    ret_state <= S_CALCLOSE;
                    cal_i     <= 0;
                    for (k = 0; k < 4; k = k + 1) cal_ok[k] <= 32'hFFFF_FFFF;
                end
            end
            S_CALCLOSE: begin
                {sd_ras_n, sd_cas_n, sd_we_n} <= C_PRE;
                sd_addr[10] <= 1'b1;
                wr_drive  <= 1'b0;
                dq_oe     <= 1'b0;
                wait_cnt  <= T_RP - 1;
                state     <= S_WAIT;
                ret_state <= S_IDLE;
            end
            S_CALNEXT: begin
                cal_i <= cal_i + 1'b1;
                state <= S_IDLE;
                if (CAL && cal_i == CAL_PAIRS - 1) begin
                    ready <= 1'b1;
                    for (b = 0; b < 32; b = b + 1) begin
                        // middle of three passing neighbours, else the
                        // falling edge at CL, then CL+1, and the rising
                        // edge at CL only as a last resort: on hardware
                        // bits that passed calibration there (DQ3, DQ11,
                        // DQ29, varying between runs) failed in use
                        cal_sel[2*b +: 2] <=
                            (cal_ok[1][b] && cal_ok[2][b] && cal_ok[3][b]) ? 2'd2 :
                            cal_ok[1][b] ? 2'd1 :
                            cal_ok[2][b] ? 2'd2 :
                            cal_ok[0][b] ? 2'd0 : 2'd3;
                        cal_bit_ok[b] <= cal_ok[0][b] | cal_ok[1][b] |
                                         cal_ok[2][b] | cal_ok[3][b];
                    end
                    cal_fail <= ((cal_ok[0] | cal_ok[1] |
                                  cal_ok[2] | cal_ok[3]) & DATA_MASK) != DATA_MASK;
                end
            end
            // ---------------- normal operation -----------------------
            S_IDLE: begin
                if (ref_req) begin
                    {sd_ras_n, sd_cas_n, sd_we_n} <= C_REF;
                    wait_cnt  <= T_RFC - 1;
                    state     <= S_WAIT;
                    ret_state <= S_IDLE;
                end else if (CAL && !ready) begin
                    // calibration read of words 2*cal_i, 2*cal_i+1
                    rd_cal  <= 1'b1;
                    rd_a    <= {16'd0, cal_i[3:0], 1'b0};
                    {sd_ras_n, sd_cas_n, sd_we_n} <= C_ACT;
                    sd_ba   <= 2'd0;
                    sd_addr <= 11'd0;
                    wait_cnt  <= T_RCD - 1;
                    state     <= S_WAIT;
                    ret_state <= S_RD;
                end else if (vreq && !vack) begin
                    {sd_ras_n, sd_cas_n, sd_we_n} <= C_ACT;
                    sd_ba   <= vaddr[9:8];
                    sd_addr <= vaddr[20:10];
                    vcol    <= {vaddr[7:3], 3'b000};
                    vn      <= vlen;
                    vc      <= 10'd0;
                    wait_cnt  <= T_RCD - 1;
                    state     <= S_WAIT;
                    ret_state <= S_VRD;
                end else if (freq && !fack) begin
                    {sd_ras_n, sd_cas_n, sd_we_n} <= C_ACT;
                    sd_ba   <= faddr[9:8];
                    sd_addr <= faddr[20:10];
                    vcol    <= faddr[7:0];
                    vn      <= flen;
                    vc      <= 10'd0;
                    wr_drive <= 1'b1;
                    dq_oe   <= 1'b1;
                    wait_cnt  <= T_RCD - 1;
                    state     <= S_WAIT;
                    ret_state <= S_FWR;
                end else if (req && !ack) begin
                    {sd_ras_n, sd_cas_n, sd_we_n} <= C_ACT;
                    sd_ba   <= addr[9:8];
                    sd_addr <= addr[20:10];
                    rd_cal  <= 1'b0;
                    rd_a    <= {addr[20:3], 3'b000};
                    wait_cnt  <= T_RCD - 1;
                    state     <= S_WAIT;
                    if (we) begin
                        // drive DQ from ACTIVATE to the end of the write: on
                        // the real chip some DQ output enables turn on late
                        // (see the LogicAnalyzer controller)
                        dq_out    <= wdata;
                        wr_drive  <= 1'b1;
                        dq_oe     <= 1'b1;
                        ret_state <= S_WR;
                    end else
                        ret_state <= S_RD;
                end
            end
            S_WR: begin
                {sd_ras_n, sd_cas_n, sd_we_n} <= C_WR;
                sd_ba   <= addr[9:8];
                sd_addr <= {3'b100, addr[7:0]};           // A10=1: auto precharge
                sd_dqm  <= ~wmask;
                wait_cnt  <= T_WR + T_RP - 1;
                state     <= S_WAIT;
                ret_state <= S_DONE;
            end
            S_DONE: begin
                wr_drive <= 1'b0;
                dq_oe    <= 1'b0;
                ack      <= 1'b1;
                state    <= S_IDLE;
            end
            S_RD: begin
                {sd_ras_n, sd_cas_n, sd_we_n} <= C_RD;
                sd_ba   <= rd_a[9:8];
                sd_addr <= {3'b100, rd_a[7:0]};           // A10=1: auto precharge
                rd_cnt  <= 5'd1;
                state   <= S_RDWAIT;
                if (CAL && rd_cal) begin
                    // pre-charge the bus with the complement of the expected
                    // data, so a capture before the data is valid fails
                    dq_out <= ~cal_exp;
                    dq_oe  <= 1'b1;
                end
            end
            S_RDWAIT: begin
                // rd_cnt = rising edges since the READ command was issued.
                // At edge CL+3+j, {p2,n2} hold the capture points at CL+j and
                // {p1,n1} those at CL+1+j for burst word j.
                rd_cnt <= rd_cnt + 1'b1;
                if (CAL && rd_cal) begin
                    if (rd_cnt == CL + 3) begin
                        // compare the four capture points now (no copies)
                        for (k = 0; k < 4; k = k + 1) cal_ok[k] <= cal_ok_next[k];
                    end
                    if (rd_cnt == CL + 3 + BL + T_RP)
                        state <= S_CALNEXT;
                end else begin
                    if (rd_cnt >= CL + 3 && rd_cnt < CL + 3 + BL) begin
                        rd_valid <= 1'b1;
                        rd_idx   <= rd_cnt - (CL + 3);
                        rd_data  <= cap;
                    end
                    if (rd_cnt == CL + 3 + BL + T_RP) begin
                        ack   <= 1'b1;
                        state <= S_IDLE;
                    end
                end
            end
            // video: READ every 8 cycles, data continuous from CL + 3
            S_VRD: begin
                vc <= vc + 1'b1;
                if (vc[2:0] == 3'd0 && vc < {1'b0, vn}) begin
                    {sd_ras_n, sd_cas_n, sd_we_n} <= C_RD;
                    sd_addr <= {vc + 10'd8 >= {1'b0, vn}, 2'b00, vcol + vc[7:0]};  // A10: auto precharge on the last
                end
                if (vc >= CL + 3 && vc < CL + 3 + vn) begin
                    v_valid <= 1'b1;
                    rd_data <= cap;
                end
                if (vc == CL + 3 + vn + T_RP) begin
                    vack  <= 1'b1;
                    state <= S_IDLE;
                end
            end
            // fill: one WRITE per cycle, the last with auto precharge
            S_FWR: begin
                vc <= vc + 1'b1;
                if (vc < vn) begin
                    {sd_ras_n, sd_cas_n, sd_we_n} <= C_WR;
                    sd_addr <= {vc + 1'b1 == {1'b0, vn}, 2'b00, vcol + vc[7:0]};
                    sd_dqm  <= ~fmask;
                    dq_out  <= fwdata;
                end
                if (vc == {1'b0, vn} + T_WR + T_RP) begin
                    wr_drive <= 1'b0;
                    dq_oe    <= 1'b0;
                    fack     <= 1'b1;
                    state    <= S_IDLE;
                end
            end
            S_WAIT:
                if (wait_cnt == 0) state <= ret_state;
                else wait_cnt <= wait_cnt - 1'b1;
            default: state <= S_IDLE;
            endcase
        end
    end
endmodule
