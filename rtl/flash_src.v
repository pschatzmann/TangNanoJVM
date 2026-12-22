// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Boot ROM image streamed from the on-board SPI NOR flash (the chip that also
// holds the bitstream), instead of block RAM (rom_src): `make JVM=1 FLASH=1`.
// The image (tools/pack_classes.py ROM.BIN) is written to the flash at
// FLASH_ADDR by `make flash-image`, so a new program needs no new bitstream
// and the image is not limited to 72 KB.
//
// After reset: "release from deep power-down" (ABh) as a precaution, a short
// wait, then one Read Data command (03h, 24-bit address) and an endless
// byte stream, SPI mode 0. SCLK = clk / (2 * (DIV + 1)); it pauses (low)
// while a received byte waits for `ready`, which SPI flash allows. The
// image format ([u32 len][class]... [u32 0]) tells the class loader where
// it ends; the stream simply stops being read.
//
// Stream: valid/ready like rom_src; `data` is held while valid.
module flash_src #(
    parameter [23:0]  FLASH_ADDR = 24'h100000,
    parameter integer DIV        = 1,            // 13.5 MHz SCLK at 54 MHz
    parameter integer WAKE_CLKS  = 2048          // after ABh (tRES1 is a few us)
) (
    input  wire       clk,
    input  wire       rst,
    output reg  [7:0] data,
    output reg        valid,
    input  wire       ready,
    output reg        flash_cs_n,
    output reg        flash_sclk,
    output reg        flash_mosi,
    input  wire       flash_miso
);
    // ---------------- byte engine ----------------
    reg        go, busy, done;
    reg  [7:0] tx, rx;
    reg  [2:0] bitn;
    reg  [7:0] div;
    always @(posedge clk) begin
        done <= 1'b0;
        if (rst) begin
            busy       <= 1'b0;
            flash_sclk <= 1'b0;
            flash_mosi <= 1'b0;
        end else if (go && !busy) begin
            busy       <= 1'b1;
            tx         <= {txb[6:0], 1'b0};
            flash_mosi <= txb[7];
            bitn       <= 0;
            div        <= 0;
        end else if (busy) begin
            if (div == DIV) begin
                div <= 0;
                if (!flash_sclk) begin                  // rising edge: sample
                    flash_sclk <= 1'b1;
                    rx <= {rx[6:0], flash_miso};
                end else begin                          // falling edge: next bit
                    flash_sclk <= 1'b0;
                    if (bitn == 3'd7) begin
                        busy <= 1'b0;
                        done <= 1'b1;
                    end else begin
                        bitn       <= bitn + 1'b1;
                        flash_mosi <= tx[7];
                        tx         <= {tx[6:0], 1'b0};
                    end
                end
            end else div <= div + 1'b1;
        end
    end

    // ---------------- sequence ----------------
    localparam [2:0] S_WAKE = 3'd0, S_WAIT = 3'd1, S_CMD = 3'd2, S_DATA = 3'd3, S_HOLD = 3'd4;
    reg [2:0]  st;
    reg [1:0]  k;                       // command byte index
    reg [11:0] wait_cnt;
    reg [7:0]  txb;

    always @(*) begin
        case (k)
        2'd0:    txb = st == S_WAKE ? 8'hAB : 8'h03;
        2'd1:    txb = FLASH_ADDR[23:16];
        2'd2:    txb = FLASH_ADDR[15:8];
        default: txb = FLASH_ADDR[7:0];
        endcase
        if (st == S_DATA || st == S_HOLD) txb = 8'h00;
    end

    wire fire = valid && ready;

    always @(posedge clk) begin
        go <= 1'b0;
        if (fire) valid <= 1'b0;
        if (rst) begin
            st         <= S_WAKE;
            k          <= 0;
            flash_cs_n <= 1'b1;
            valid      <= 1'b0;
            wait_cnt   <= 0;
        end else case (st)
        S_WAKE:                                         // ABh, then deselect
            if (flash_cs_n) begin
                flash_cs_n <= 1'b0;
                go         <= 1'b1;
            end else if (done) begin
                flash_cs_n <= 1'b1;
                st         <= S_WAIT;
            end
        S_WAIT:
            if (wait_cnt == WAKE_CLKS[11:0]) begin
                flash_cs_n <= 1'b0;
                k          <= 0;
                go         <= 1'b1;
                st         <= S_CMD;
            end else wait_cnt <= wait_cnt + 1'b1;
        S_CMD:                                          // 03h, address
            if (done) begin
                go <= 1'b1;
                if (k == 2'd3) st <= S_DATA;
                else k <= k + 1'b1;
            end
        S_DATA:
            if (done) begin
                if (!valid || fire) begin               // hand over, read the next
                    data  <= rx;
                    valid <= 1'b1;
                    go    <= 1'b1;
                end else st <= S_HOLD;                  // SCLK pauses
            end
        S_HOLD:
            if (fire) begin
                data  <= rx;
                valid <= 1'b1;
                go    <= 1'b1;
                st    <= S_DATA;
            end
        default: st <= S_WAKE;
        endcase
    end
endmodule
