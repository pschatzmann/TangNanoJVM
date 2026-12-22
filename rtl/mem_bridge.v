// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// SDRAM arbiter for the JVM.
//
// * NPORTS data ports (word access, byte masks on write), fixed priority:
//   port 0 is the highest. Intended users: class loader, core data
//   (heap/static/class tables), GC, natives/DMA.
// * One code-fetch port served from a one-line (8 words = 32 bytes) read
//   cache. A hit is answered in the cycle after the request; a miss fills
//   the whole line with one SDRAM burst. The code port has the lowest
//   priority.
// * Writes from any data port that hit the cached line update it, so code
//   written by the class loader is never stale.
//
// All addresses are word addresses (21 bits = 2M words = 8 MB). Every
// port uses the same handshake as sdram_ctrl: hold req and the inputs until
// ack (one cycle); rdata is valid while ack is high.
module mem_bridge #(
    parameter integer NPORTS = 4
) (
    input  wire                 clk,
    input  wire                 rst,

    // data ports (flattened: port p uses bits [p*W +: W])
    input  wire [NPORTS-1:0]    d_req,
    input  wire [NPORTS-1:0]    d_we,
    input  wire [NPORTS*21-1:0] d_addr,
    input  wire [NPORTS*32-1:0] d_wdata,
    input  wire [NPORTS*4-1:0]  d_wmask,
    output reg  [NPORTS-1:0]    d_ack,
    output reg  [31:0]          d_rdata,     // shared by all data ports

    // code fetch port (read only)
    input  wire                 i_req,
    input  wire [20:0]          i_addr,
    output reg                  i_ack,
    output reg  [31:0]          i_rdata,
    input  wire                 i_flush,     // invalidate the line

    // sdram_ctrl request side
    output reg                  m_req,
    output reg                  m_we,
    output reg  [20:0]          m_addr,
    output reg  [31:0]          m_wdata,
    output reg  [3:0]           m_wmask,
    input  wire                 m_ack,
    input  wire                 m_rd_valid,
    input  wire [2:0]           m_rd_idx,
    input  wire [31:0]          m_rd_data,

    // statistics
    output reg  [31:0]          stat_hits,
    output reg  [31:0]          stat_misses
);
    localparam integer PW = (NPORTS > 1) ? $clog2(NPORTS) : 1;

    // ---------------- line cache ----------------
    reg [255:0] line;                 // 8 words, word w at [32*w +: 32]
    reg [17:0] line_tag;              // word address [20:3]
    reg        line_valid;

    wire i_hit = line_valid && line_tag == i_addr[20:3];

    // ---------------- arbiter ----------------
    localparam [1:0] A_IDLE = 2'd0, A_DATA = 2'd1, A_FILL = 2'd2;
    reg [1:0]    astate;
    reg [PW-1:0] cur;                 // granted data port
    reg [2:0]    want_idx;            // word wanted by the data read
    reg          fill_ok;             // no write hit the line during the fill

    // highest priority requesting data port (ack guard: the requester
    // drops req in the cycle after ack)
    // (all indices below are loop constants: yosys builds huge logic for
    // variable part-selects, especially on the write side)
    reg          d_any;
    reg [PW-1:0] d_sel;
    reg          s_we;
    reg [20:0]   s_addr;
    reg [31:0]   s_wdata;
    reg [3:0]    s_wmask;
    integer p, w, bb;
    always @(*) begin
        d_any   = 1'b0;
        d_sel   = 0;
        s_we    = d_we[0];
        s_addr  = d_addr[20:0];
        s_wdata = d_wdata[31:0];
        s_wmask = d_wmask[3:0];
        for (p = NPORTS - 1; p >= 0; p = p - 1)
            if (d_req[p] && !d_ack[p]) begin
                d_any   = 1'b1;
                d_sel   = p;
                s_we    = d_we[p];
                s_addr  = d_addr[p*21 +: 21];
                s_wdata = d_wdata[p*32 +: 32];
                s_wmask = d_wmask[p*4 +: 4];
            end
    end

    // line storage: burst fill, or write-through of a data write hitting it
    wire fill_we = astate == A_FILL && m_rd_valid;
    wire wt_we   = astate == A_DATA && m_ack && m_we && line_tag == m_addr[20:3];
    always @(posedge clk)
        for (w = 0; w < 8; w = w + 1)
            for (bb = 0; bb < 4; bb = bb + 1)
                if (fill_we && m_rd_idx == w)
                    line[32*w + 8*bb +: 8] <= m_rd_data[8*bb +: 8];
                else if (wt_we && m_addr[2:0] == w && m_wmask[bb])
                    line[32*w + 8*bb +: 8] <= m_wdata[8*bb +: 8];

    reg [31:0] line_word;             // word i_addr[2:0] of the line
    always @(*) begin
        line_word = line[31:0];
        for (w = 1; w < 8; w = w + 1)
            if (i_addr[2:0] == w) line_word = line[32*w +: 32];
    end

    always @(posedge clk) begin
        d_ack <= 0;
        i_ack <= 1'b0;
        if (rst) begin
            astate      <= A_IDLE;
            m_req       <= 1'b0;
            line_valid  <= 1'b0;
            stat_hits   <= 0;
            stat_misses <= 0;
        end else begin
            case (astate)
            A_IDLE:
                if (d_any) begin
                    cur      <= d_sel;
                    m_req    <= 1'b1;
                    m_we     <= s_we;
                    m_addr   <= s_addr;
                    m_wdata  <= s_wdata;
                    m_wmask  <= s_wmask;
                    want_idx <= s_addr[2:0];
                    astate   <= A_DATA;
                end else if (i_req && !i_ack) begin
                    if (i_hit) begin
                        i_ack     <= 1'b1;
                        i_rdata   <= line_word;
                        stat_hits <= stat_hits + 1'b1;
                    end else begin
                        m_req       <= 1'b1;
                        m_we        <= 1'b0;
                        m_addr      <= i_addr;
                        line_valid  <= 1'b0;
                        line_tag    <= i_addr[20:3];
                        fill_ok     <= 1'b1;
                        astate      <= A_FILL;
                        stat_misses <= stat_misses + 1'b1;
                    end
                end
            A_DATA: begin
                if (m_rd_valid && m_rd_idx == want_idx)
                    d_rdata <= m_rd_data;
                if (m_ack) begin
                    m_req      <= 1'b0;
                    d_ack[cur] <= 1'b1;
                    astate     <= A_IDLE;
                end
            end
            A_FILL: begin
                if (m_rd_valid && m_rd_idx == m_addr[2:0])
                    i_rdata <= m_rd_data;
                if (m_ack) begin
                    m_req      <= 1'b0;
                    i_ack      <= 1'b1;
                    line_valid <= fill_ok;
                    astate     <= A_IDLE;
                end
            end
            default: astate <= A_IDLE;
            endcase

            if (i_flush) begin
                line_valid <= 1'b0;
                fill_ok    <= 1'b0;
            end
        end
    end
endmodule
