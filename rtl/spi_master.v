// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Raw SPI master, shared by the microSD slot (SD-over-SPI wiring: CLK,
// CMD = MOSI, DAT0 = MISO, DAT3 = CS) and arduino.SPI on the GPIO header
// (jvm_system routes the pins). SPI modes 0-3 (mode[1] = CPOL, mode[0] =
// CPHA), MSB or LSB first (mode[2]). Shift logic adapted from
// arduino-tangnano20k/gateware/src/spi_master.v; the SD protocol itself is
// Java code (java/lib/tinyjvm/sd/SdCard.java) driving the natives
//   divider, mode          -> div, mode (inputs, held by jvm_system per target)
//   Spi.setCs(boolean)    -> cs_we / cs          (true = selected, CS low)
//   Spi.transfer(int)     -> xfer_start / xfer_tx -> done, xfer_rx
//   Spi.transferBlock(..) -> block transfer through the 512 B buffer
//
// SCLK = clk / (2 * (div + 1)): at 54 MHz div = 67 gives 397 kHz (card
// init), div = 1 gives 13.5 MHz. MISO is sampled at the end of the first
// half of each bit (just before the trailing clock edge): for CPHA 0 the
// slave's output has then been stable longest, for CPHA 1 the slave changed
// it at the leading edge, half a bit earlier. MOSI changes at the trailing
// edge (CPHA 0, the first bit before the first edge) or at the leading edge
// (CPHA 1). div = 0 (27 MHz) leaves too little margin for a real card.
//
// Block transfer: blk_start with blk_len (1..512) exchanges buffer bytes
// 0..blk_len-1 in place: byte i is sent and replaced by the received byte.
// blk_fill sends 0xFF instead of the buffer content (SD sector reads).
// The host fills/reads the buffer through buf_* while the engine is idle
// (accesses during a transfer are ignored); buf_rdata follows buf_addr
// with one cycle of latency.
module spi_master (
    input  wire       clk,
    input  wire       rst,

    input  wire [7:0] div,
    input  wire [2:0] mode,         // {LSB first, CPOL, CPHA}
    input  wire       cs_we,
    input  wire       cs,

    input  wire       xfer_start,
    input  wire [7:0] xfer_tx,
    output reg  [7:0] xfer_rx,

    input  wire       blk_start,
    input  wire [9:0] blk_len,
    input  wire       blk_fill,

    output wire       busy,
    output reg        done,         // one cycle at the end of a byte or block

    input  wire       buf_we,
    input  wire [8:0] buf_addr,
    input  wire [7:0] buf_wdata,
    output reg  [7:0] buf_rdata,

    output wire       sclk,
    output reg        mosi,
    input  wire       miso,
    output reg        cs_n
);
    // ---------------- configuration ----------------
    wire [7:0] divr = div;
    wire       cpha = mode[0];
    wire       lsb  = mode[2];
    reg        sck;                    // clock before the polarity
    assign sclk = sck ^ mode[1];
    always @(posedge clk)
        if (rst) cs_n <= 1'b1;
        else if (cs_we) cs_n <= !cs;

    reg miso_r;                        // input register
    always @(posedge clk) miso_r <= miso;

    // ---------------- block buffer (single port) ----------------
    localparam [2:0] S_IDLE = 3'd0, S_LOAD = 3'd1, S_LOAD2 = 3'd2,
                     S_LOW = 3'd3, S_HIGH = 3'd4, S_STORE = 3'd5;
    reg [2:0] state;
    reg  [7:0] buffer [0:511];
    reg        e_we;                   // engine write
    reg  [8:0] e_addr;
    reg  [7:0] e_wdata;
    wire       eng   = state != S_IDLE;
    wire       m_we  = eng ? e_we    : buf_we;
    wire [8:0] m_a   = eng ? e_addr  : buf_addr;
    wire [7:0] m_d   = eng ? e_wdata : buf_wdata;
    always @(posedge clk) begin
        if (m_we) buffer[m_a] <= m_d;
        buf_rdata <= buffer[m_a];
    end

    // ---------------- engine ----------------
    reg [7:0] cnt;
    reg [7:0] shreg, rx;
    reg [2:0] bitn;
    reg       blk, fill;
    reg [9:0] len;

    assign busy = state != S_IDLE;
    wire       bit_out = lsb ? shreg[0] : shreg[7];
    wire [7:0] shr     = lsb ? {1'b1, shreg[7:1]} : {shreg[6:0], 1'b1};   // next bit in place
    wire [7:0] rx_byte = lsb ? {miso_r, rx[7:1]} : {rx[6:0], miso_r};
    // MOSI: the current bit from the leading edge (CPHA 1) or from the
    // trailing edge before it (CPHA 0); high between transfers
    wire       first   = lsb ? xfer_tx[0] : xfer_tx[7];

    always @(posedge clk) begin
        done <= 1'b0;
        e_we <= 1'b0;
        if (rst) begin
            state <= S_IDLE;
            sck   <= 1'b0;
            mosi  <= 1'b1;
        end else case (state)
            S_IDLE:
                if (xfer_start) begin
                    shreg <= xfer_tx;
                    if (!cpha) mosi <= first;
                    blk   <= 1'b0;
                    bitn  <= 3'd7;
                    cnt   <= divr;
                    state <= S_LOW;
                end else if (blk_start && blk_len != 0) begin
                    blk    <= 1'b1;
                    fill   <= blk_fill;
                    len    <= blk_len;
                    e_addr <= 9'd0;
                    state  <= S_LOAD;
                end
            S_LOAD:                     // buffer read of byte e_addr in flight
                state <= S_LOAD2;
            S_LOAD2: begin
                shreg <= fill ? 8'hFF : buf_rdata;
                if (!cpha) mosi <= fill ? 1'b1 : (lsb ? buf_rdata[0] : buf_rdata[7]);
                bitn  <= 3'd7;
                cnt   <= divr;
                state <= S_LOW;
            end
            S_LOW:
                if (cnt == 0) begin
                    sck   <= 1'b1;      // leading edge: CPHA 0 slaves sample MOSI
                    if (cpha) mosi <= bit_out;
                    cnt   <= divr;
                    state <= S_HIGH;
                end else
                    cnt <= cnt - 1'b1;
            S_HIGH:
                if (cnt == 0) begin
                    sck   <= 1'b0;      // trailing edge: next bit out (CPHA 0)
                    rx    <= rx_byte;
                    shreg <= shr;
                    if (!cpha) mosi <= bitn != 0 ? (lsb ? shreg[1] : shreg[6]) : 1'b1;
                    cnt   <= divr;
                    if (bitn != 0) begin
                        bitn  <= bitn - 1'b1;
                        state <= S_LOW;
                    end else if (!blk) begin
                        xfer_rx <= rx_byte;  // (CPHA 1: MOSI holds the last bit)
                        done    <= 1'b1;
                        state   <= S_IDLE;
                    end else begin
                        e_we    <= 1'b1;
                        e_wdata <= rx_byte;
                        state   <= S_STORE;
                    end
                end else
                    cnt <= cnt - 1'b1;
            S_STORE:                    // rx byte written to e_addr
                if (e_addr == len - 1) begin
                    done  <= 1'b1;
                    state <= S_IDLE;
                end else begin
                    e_addr <= e_addr + 1'b1;
                    state  <= S_LOAD;
                end
            default: state <= S_IDLE;
        endcase
    end
endmodule
