// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Class-loader input selector: one common byte stream {valid, ready, data}
// fed either by
//   sel = 0: the boot ROM stream (rom_src), or
//   sel = 1: a byte range in SDRAM, e.g. the payload of a Java byte[] given
//            to ClassLoader.defineClass0(data, off, len).
// The SDRAM reader uses one mem_bridge data port. Byte order: byte address
// b is lane b[1:0] of word b[22:2] (little-endian within a word), which is
// how byte[] elements are packed on the heap.
//
// mem_start (one cycle, with mem_addr/mem_len) starts the SDRAM reader;
// mem_busy stays high until every byte has been consumed. Each word read
// is prefetched while the previous word is being consumed.
module byte_src_mux (
    input  wire        clk,
    input  wire        rst,
    input  wire        sel,

    // ROM stream in
    input  wire [7:0]  rom_data,
    input  wire        rom_valid,
    output wire        rom_ready,

    // SDRAM reader control
    input  wire        mem_start,
    input  wire [22:0] mem_addr,      // byte address
    input  wire [22:0] mem_len,       // bytes
    output wire        mem_busy,

    // mem_bridge data port
    output reg         d_req,
    output wire        d_we,
    output wire [20:0] d_addr,
    output wire [31:0] d_wdata,
    output wire [3:0]  d_wmask,
    input  wire        d_ack,
    input  wire [31:0] d_rdata,

    // common stream out
    output wire [7:0]  out_data,
    output wire        out_valid,
    input  wire        out_ready
);
    assign d_we    = 1'b0;
    assign d_wdata = 32'd0;
    assign d_wmask = 4'd0;

    // ---------------- SDRAM reader ----------------
    reg  [22:0] rd_ptr;       // next byte address to fetch (word granular)
    reg  [21:0] to_fetch;     // words not yet requested
    reg  [22:0] out_ptr;      // byte address being presented
    reg  [22:0] remain;       // bytes not yet consumed
    reg  [31:0] cur, nxt;     // current word, prefetched word
    reg         cur_v, nxt_v;
    reg  [20:0] fetch_addr;

    assign d_addr   = fetch_addr;
    assign mem_busy = remain != 0;

    wire        m_valid = cur_v && remain != 0;
    wire [7:0]  m_byte  = cur[8 * out_ptr[1:0] +: 8];
    wire        m_fire  = sel && m_valid && out_ready;
    // the current word is used up after its last lane or the last byte
    wire        m_word_end = m_fire && (out_ptr[1:0] == 2'd3 || remain == 1);
    reg         drop;         // discard the ack of a fetch issued before mem_start

    always @(posedge clk) begin
        if (rst) begin
            remain <= 0;
            to_fetch <= 0;
            cur_v  <= 1'b0;
            nxt_v  <= 1'b0;
            d_req  <= 1'b0;
            drop   <= 1'b0;
        end else if (mem_start) begin
            // a fetch in flight must complete its handshake; its data is dropped
            rd_ptr  <= {mem_addr[22:2], 2'b00};
            to_fetch <= ({1'b0, mem_len} + mem_addr[1:0] + 24'd3) >> 2;
            out_ptr <= mem_addr;
            remain  <= mem_len;
            cur_v   <= 1'b0;
            nxt_v   <= 1'b0;
            drop    <= d_req && !d_ack;
            if (d_ack) d_req <= 1'b0;
        end else if (drop) begin
            if (d_ack) begin
                d_req <= 1'b0;
                drop  <= 1'b0;
            end
        end else begin
            // consume
            if (m_fire) begin
                out_ptr <= out_ptr + 1'b1;
                remain  <= remain - 1'b1;
            end
            if (m_word_end) begin
                cur   <= nxt;
                cur_v <= nxt_v;
                nxt_v <= 1'b0;
            end
            // a fetched word lands in the first free slot
            if (d_ack) begin
                d_req <= 1'b0;
                if (!cur_v || (m_word_end && !nxt_v)) begin
                    cur   <= d_rdata;
                    cur_v <= 1'b1;
                end else begin
                    nxt   <= d_rdata;
                    nxt_v <= 1'b1;
                end
            end
            // fetch while a slot is free and the range is not exhausted
            if (!d_req && !d_ack && to_fetch != 0 && !(cur_v && nxt_v)) begin
                d_req      <= 1'b1;
                fetch_addr <= rd_ptr[22:2];
                rd_ptr     <= rd_ptr + 23'd4;
                to_fetch   <= to_fetch - 1'b1;
            end
        end
    end

    // ---------------- output mux ----------------
    assign out_data  = sel ? m_byte  : rom_data;
    assign out_valid = sel ? m_valid : rom_valid;
    assign rom_ready = !sel && out_ready;
endmodule
