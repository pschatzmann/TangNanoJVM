// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Behavioural stand-in for rtl/sdram_ctrl.v (same module name and request
// port) for fast functional simulation: `make sim-core` uses it instead of
// the real controller plus sim/sdram_model.v (CORE_SDRAM=model for those).
// Same protocol as the real controller: reads are 8-word bursts from the
// aligned address (rd_valid/rd_idx per word, then ack), writes are single
// words with byte enables (ack when done); just with less latency and no
// refresh or calibration. The SDRAM pins are idle. The video page-burst
// read and the fill burst write take one cycle per word plus a few.
module sdram_ctrl #(
    parameter integer CLK_HZ = 54_000_000,
    parameter integer CL     = 3,
    parameter [31:0]  DATA_MASK = 32'hFFFF_FFFF,
    parameter integer CAL    = 1            // unused (no calibration here)
) (
    input  wire        clk,
    input  wire        rst,
    output wire        sd_ras_n,
    output wire        sd_cas_n,
    output wire        sd_we_n,
    output wire [10:0] sd_addr,
    output wire [1:0]  sd_ba,
    output wire [3:0]  sd_dqm,
    inout  wire [31:0] sd_dq,
    output reg         ready,
    output wire        cal_fail,
    output wire [31:0] cal_bit_ok,
    output wire [63:0] cal_sel,
    input  wire        req,
    input  wire        we,
    input  wire [20:0] addr,
    input  wire [31:0] wdata,
    input  wire [3:0]  wmask,
    output reg         ack,
    output reg         rd_valid,
    output reg  [2:0]  rd_idx,
    output reg  [31:0] rd_data,
    input  wire        vreq,
    input  wire [20:0] vaddr,
    input  wire [8:0]  vlen,
    output reg         vack,
    output reg         v_valid,
    input  wire        freq,
    input  wire [20:0] faddr,
    input  wire [8:0]  flen,
    input  wire [31:0] fwdata,
    input  wire [3:0]  fmask,
    output wire        f_next,
    output reg         fack
);
    assign {sd_ras_n, sd_cas_n, sd_we_n} = 3'b111;
    assign sd_addr = 11'd0;
    assign sd_ba = 2'd0;
    assign sd_dqm = 4'hF;
    assign sd_dq = 32'bz;
    assign cal_fail = 1'b0;
    assign cal_bit_ok = 32'hFFFF_FFFF;
    assign cal_sel = 64'd0;

    reg [31:0] mem [0:(1 << 21) - 1];
    integer i;
    initial for (i = 0; i < (1 << 21); i = i + 1) mem[i] = 32'd0;

    reg [3:0] st;            // 0 idle, 1..8 burst word st-1, 9 ack, 10 gap
    reg [20:0] base;
    reg [8:0]  vi;
    reg [3:0]  fm;
    assign f_next = st == 4'd12 && vi != flen;
    always @(posedge clk) begin
        ack      <= 1'b0;
        rd_valid <= 1'b0;
        vack     <= 1'b0;
        v_valid  <= 1'b0;
        fack     <= 1'b0;
        if (rst) begin
            ready <= 1'b0;
            st    <= 4'd0;
        end else begin
            ready <= 1'b1;
            case (st)
            4'd0:
                if (vreq && ready && !vack) begin
                    base <= {vaddr[20:3], 3'd0};
                    vi   <= 9'd0;
                    st   <= 4'd11;
                end else if (freq && ready && !fack) begin
                    base <= faddr;
                    vi   <= 9'd0;
                    st   <= 4'd12;
                end else if (req && ready) begin
                    if (we) begin
                        if (wmask[0]) mem[addr][7:0]   <= wdata[7:0];
                        if (wmask[1]) mem[addr][15:8]  <= wdata[15:8];
                        if (wmask[2]) mem[addr][23:16] <= wdata[23:16];
                        if (wmask[3]) mem[addr][31:24] <= wdata[31:24];
                        st <= 4'd9;
                    end else begin
                        base <= {addr[20:3], 3'd0};
                        st   <= 4'd1;
                    end
                end
            4'd9: begin
                ack <= 1'b1;
                st  <= 4'd10;
            end
            4'd10: st <= 4'd0;   // req drops the cycle after ack
            4'd11:               // video burst
                if (vi == vlen) begin
                    vack <= 1'b1;
                    st   <= 4'd10;
                end else begin
                    v_valid <= 1'b1;
                    rd_data <= mem[base + vi];
                    vi      <= vi + 1'b1;
                end
            4'd12:               // fill
                if (vi == flen) begin
                    fack <= 1'b1;
                    st   <= 4'd10;
                end else begin
                    fm = fmask;
                    if (fm[0]) mem[base + vi][7:0]   <= fwdata[7:0];
                    if (fm[1]) mem[base + vi][15:8]  <= fwdata[15:8];
                    if (fm[2]) mem[base + vi][23:16] <= fwdata[23:16];
                    if (fm[3]) mem[base + vi][31:24] <= fwdata[31:24];
                    vi <= vi + 1'b1;
                end
            default: begin       // burst word st-1
                rd_valid <= 1'b1;
                rd_idx   <= st - 1'b1;
                rd_data  <= mem[base + st - 1'b1];
                st       <= st + 1'b1;
            end
            endcase
        end
    end
endmodule
