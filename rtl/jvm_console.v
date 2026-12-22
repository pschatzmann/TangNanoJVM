// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Console: a 16-byte FIFO from the core's output native to uart_tx, and
// the halt report. When the system halts with a non-zero code, the
// console sends (after the pending output)
//     "\r\n!PANIC c op hh pc hhhhhh\r\n"
// c = panic code (hex): 1 unsupported opcode, 2 division by zero,
// 3 stack overflow, 4 no such class/field/method, 5 unsupported constant,
// 6 unknown native, 7 class loader error (op = loader error code),
// 8 out of memory, 9 negative array size, a null pointer,
// b array index out of bounds, c class cast, d uncaught exception (after
// Rt printed it), e array store (System.arraycopy type mismatch),
// f deadlock (every thread waits, none sleeps); 2, 9-c
// and e become exceptions when the class is loaded. Panics raised by the Java
// runtime (tinyjvm.Rt) report the Rt call site as op/pc.
module jvm_console #(
    parameter integer CLKS_PER_BIT = 469      // 54 MHz / 115200
) (
    input  wire        clk,
    input  wire        rst,
    input  wire        in_valid,
    input  wire [7:0]  in_byte,
    output wire        in_ready,
    input  wire        halted,
    input  wire [3:0]  code,
    input  wire [7:0]  op,
    input  wire [22:0] pc,
    output wire        tx
);
    reg [7:0] fifo [0:15];
    reg [4:0] wp, rp;
    wire      empty = wp == rp;
    assign in_ready = (wp - rp) != 5'd16;

    reg       reported;
    reg [4:0] mi;                             // message index
    wire      msg = halted && code != 0 && !reported && empty;

    function [7:0] hex(input [3:0] v);
        hex = v < 10 ? 8'h30 + v : 8'h57 + v;
    endfunction

    wire [23:0] pcx = {1'b0, pc};
    reg  [7:0]  mch;
    always @(*)
        case (mi)
        5'd0:  mch = 8'h0d;  5'd1:  mch = 8'h0a;  5'd2:  mch = "!";  5'd3:  mch = "P";
        5'd4:  mch = "A";    5'd5:  mch = "N";    5'd6:  mch = "I";  5'd7:  mch = "C";
        5'd8:  mch = " ";    5'd9:  mch = hex(code);                 5'd10: mch = " ";
        5'd11: mch = "o";    5'd12: mch = "p";    5'd13: mch = " ";
        5'd14: mch = hex(op[7:4]);                5'd15: mch = hex(op[3:0]);
        5'd16: mch = " ";    5'd17: mch = "p";    5'd18: mch = "c";  5'd19: mch = " ";
        5'd20: mch = hex(pcx[23:20]);             5'd21: mch = hex(pcx[19:16]);
        5'd22: mch = hex(pcx[15:12]);             5'd23: mch = hex(pcx[11:8]);
        5'd24: mch = hex(pcx[7:4]);               5'd25: mch = hex(pcx[3:0]);
        5'd26: mch = 8'h0d;
        default: mch = 8'h0a;
        endcase

    wire       tx_ready;
    wire       tx_valid = msg || !empty;
    wire [7:0] tx_data  = msg ? mch : fifo[rp[3:0]];

    uart_tx #(.CLKS_PER_BIT(CLKS_PER_BIT)) u_tx (
        .clk(clk), .rst(rst), .data(tx_data), .valid(tx_valid), .ready(tx_ready), .tx(tx));

    always @(posedge clk) begin
        if (rst) begin
            wp <= 0; rp <= 0; reported <= 1'b0; mi <= 0;
        end else begin
            if (in_valid && in_ready) begin
                fifo[wp[3:0]] <= in_byte;
                wp <= wp + 1'b1;
            end
            if (tx_valid && tx_ready) begin
                if (msg) begin
                    mi <= mi + 1'b1;
                    if (mi == 5'd27) reported <= 1'b1;
                end else
                    rp <= rp + 1'b1;
            end
        end
    end
endmodule
