// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Build step 2 system: sdram_ctrl + mem_bridge + sdram_selftest.
// Everything except the PLL, so sim/tb_selftest.v can run it.
module selftest_sys #(
    parameter integer CLK_HZ = 54_000_000,
    parameter integer BAUD   = 115200,
    parameter integer WORDS  = 1 << 21
) (
    input  wire        clk,
    input  wire        rst,
    output wire        uart_tx,
    output wire [5:0]  led,          // active high

    output wire        sd_ras_n,
    output wire        sd_cas_n,
    output wire        sd_we_n,
    output wire [10:0] sd_addr,
    output wire [1:0]  sd_ba,
    output wire [3:0]  sd_dqm,
    inout  wire [31:0] sd_dq
);
    wire        ready, cal_fail;
    wire [31:0] cal_bit_ok;
    wire [63:0] cal_sel;

    wire        m_req, m_we, m_ack, m_rd_valid;
    wire [20:0] m_addr;
    wire [31:0] m_wdata, m_rd_data;
    wire [3:0]  m_wmask;
    wire [2:0]  m_rd_idx;

    sdram_ctrl #(.CLK_HZ(CLK_HZ)) u_ctrl (
        .clk(clk), .rst(rst),
        .sd_ras_n(sd_ras_n), .sd_cas_n(sd_cas_n), .sd_we_n(sd_we_n),
        .sd_addr(sd_addr), .sd_ba(sd_ba), .sd_dqm(sd_dqm), .sd_dq(sd_dq),
        .ready(ready), .cal_fail(cal_fail), .cal_bit_ok(cal_bit_ok), .cal_sel(cal_sel),
        .req(m_req), .we(m_we), .addr(m_addr), .wdata(m_wdata), .wmask(m_wmask),
        .ack(m_ack), .rd_valid(m_rd_valid), .rd_idx(m_rd_idx), .rd_data(m_rd_data),
        .vreq(1'b0), .vaddr(21'd0), .vlen(9'd0), .vack(), .v_valid(),
        .freq(1'b0), .faddr(21'd0), .flen(9'd0), .fwdata(32'd0), .fmask(4'd0),
        .f_next(), .fack());

    wire        d_req, d_we, d_ack, i_req, i_ack;
    wire [20:0] d_addr, i_addr;
    wire [31:0] d_wdata, d_rdata, i_rdata;

    mem_bridge #(.NPORTS(1)) u_bridge (
        .clk(clk), .rst(rst),
        .d_req(d_req), .d_we(d_we), .d_addr(d_addr), .d_wdata(d_wdata),
        .d_wmask(4'hF), .d_ack(d_ack), .d_rdata(d_rdata),
        .i_req(i_req), .i_addr(i_addr), .i_ack(i_ack), .i_rdata(i_rdata),
        .i_flush(1'b0),
        .m_req(m_req), .m_we(m_we), .m_addr(m_addr), .m_wdata(m_wdata),
        .m_wmask(m_wmask), .m_ack(m_ack), .m_rd_valid(m_rd_valid),
        .m_rd_idx(m_rd_idx), .m_rd_data(m_rd_data),
        .stat_hits(), .stat_misses());

    wire busy, error;
    sdram_selftest #(.CLK_HZ(CLK_HZ), .BAUD(BAUD), .WORDS(WORDS)) u_test (
        .clk(clk), .rst(rst), .uart_tx(uart_tx),
        .cal_ready(ready), .cal_fail(cal_fail), .cal_bit_ok(cal_bit_ok),
        .cal_sel(cal_sel),
        .d_req(d_req), .d_we(d_we), .d_addr(d_addr), .d_wdata(d_wdata), .d_ack(d_ack),
        .i_req(i_req), .i_addr(i_addr), .i_ack(i_ack), .i_rdata(i_rdata),
        .st_busy(busy), .st_error(error));

    reg [25:0] hb;
    always @(posedge clk) hb <= hb + 1'b1;

    // LED0 heartbeat, LED1 calibrated, LED2 test pass running, LED4 error
    assign led = {1'b0, error, 1'b0, busy, ready, hb[25]};
endmodule
