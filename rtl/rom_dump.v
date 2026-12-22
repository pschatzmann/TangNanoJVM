// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Hardware debug aid (`make ROMDUMP=1`): streams the first DUMP_BYTES of the
// boot ROM (rom_src) over the UART as hex, 32 bytes per line, then "END".
// Checks that the BSRAM initialisation made it into the bitstream.
module rom_dump #(
    parameter integer CLK_HZ     = 54_000_000,
    parameter integer BAUD       = 115200,
    parameter integer ROM_BYTES  = 32768,
    parameter         ROM_FILE   = "",
    parameter integer DUMP_BYTES = 4096
) (
    input  wire clk,
    input  wire rst,
    output wire uart_tx
);
    wire [7:0] data;
    wire       valid;
    reg        take;
    wire [$clog2(ROM_BYTES):0] ptr;

    rom_src #(.ROM_BYTES(ROM_BYTES), .ROM_FILE(ROM_FILE)) u_rom (
        .clk(clk), .rst(rst), .seek(1'b0), .seek_addr({$clog2(ROM_BYTES){1'b0}}),
        .data(data), .valid(valid), .ready(take), .ptr(ptr));

    function [7:0] hex(input [3:0] v);
        hex = v < 10 ? 8'h30 + v : 8'h57 + v;
    endfunction

    reg  [7:0] ch;
    reg        ch_valid;
    wire       tx_ready;
    uart_tx #(.CLKS_PER_BIT(CLK_HZ / BAUD)) u_tx (
        .clk(clk), .rst(rst), .data(ch), .valid(ch_valid), .ready(tx_ready), .tx(uart_tx));

    reg [2:0]  ph;            // 0 high nibble, 1 low nibble, 2 newline, 3 END, 4 idle
    reg [7:0]  b;
    reg [1:0]  ei;
    reg [25:0] delay;         // wait ~1 s so the host can open the port
    always @(posedge clk) begin
        take     <= 1'b0;
        ch_valid <= 1'b0;
        if (rst) begin
            ph <= 0; ei <= 0; delay <= 0;
        end else if (delay != CLK_HZ) begin
            delay <= delay + 1'b1;
        end else if (tx_ready && !ch_valid && !take) begin
            case (ph)
            3'd0: if (valid) begin
                if (ptr >= DUMP_BYTES) ph <= 3'd3;
                else begin
                    b <= data; ch <= hex(data[7:4]); ch_valid <= 1'b1; take <= 1'b1;
                    ph <= 3'd1;
                end
            end
            3'd1: begin
                ch <= hex(b[3:0]); ch_valid <= 1'b1;
                ph <= (ptr[4:0] == 0) ? 3'd2 : 3'd0;
            end
            3'd2: begin ch <= 8'h0a; ch_valid <= 1'b1; ph <= 3'd0; end
            3'd3: begin
                ch <= (ei == 0) ? "E" : (ei == 1) ? "N" : (ei == 2) ? "D" : 8'h0a;
                ch_valid <= 1'b1;
                ei <= ei + 1'b1;
                if (ei == 3) ph <= 3'd4;
            end
            default: ;
            endcase
        end
    end

endmodule
