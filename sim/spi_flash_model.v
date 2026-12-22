// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Behavioural SPI NOR flash, mode 0: ABh (release from power-down, ignored)
// and 03h Read Data (24-bit address, then bytes until CS rises). Contents
// from IMAGE ($readmemh, one byte per line) placed at BASE; elsewhere FFh.
module spi_flash_model #(
    parameter         IMAGE = "flash.hex",
    parameter integer BASE  = 24'h100000,
    parameter integer BYTES = 4 * 1024 * 1024    // image area modelled
) (
    input  wire sclk,
    input  wire cs_n,
    input  wire mosi,
    output reg  miso
);
    reg [7:0] mem [0:BYTES-1];
    integer i;
    initial begin
        for (i = 0; i < BYTES; i = i + 1) mem[i] = 8'hFF;
        $readmemh(IMAGE, mem);
        miso = 1'b1;
    end

    reg [7:0]  sh;
    reg [5:0]  nbits;                    // bits received in this transaction (saturates)
    reg [7:0]  cmd;
    reg [23:0] addr;
    reg [7:0]  out;
    reg [2:0]  obit;
    reg        reading;

    function [7:0] rd(input [23:0] a);
        rd = (a >= BASE && a - BASE < BYTES) ? mem[a - BASE] : 8'hFF;
    endfunction

    always @(negedge cs_n) begin
        nbits   = 0;
        reading = 1'b0;
    end

    always @(posedge sclk) if (!cs_n) begin
        sh = {sh[6:0], mosi};
        if (nbits < 6'd40) nbits = nbits + 1'b1;
        if (nbits == 8) cmd = sh;
        if (nbits == 32 && cmd == 8'h03) begin
            addr    = {addr[15:0], sh};
            reading = 1'b1;
            out     = rd(addr);
            obit    = 0;
        end else if (nbits > 8 && nbits < 32) begin
            if (nbits[2:0] == 3'd0) addr = {addr[15:0], sh};
        end
    end

    // data out: changes on the falling edge (the first bit after the last address bit)
    always @(negedge sclk) if (!cs_n && reading) begin
        miso = out[7 - obit];
        if (obit == 3'd7) begin
            addr = addr + 1'b1;
            out  = rd(addr);
        end
        obit = obit + 1'b1;
    end

    always @(posedge cs_n) begin
        reading = 1'b0;
        miso    = 1'b1;
    end
endmodule
