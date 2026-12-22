// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Iterative multiplier / divider for imul, idiv, irem (Java semantics):
//   * product: low 32 bits (two's complement, so no sign handling)
//   * quotient truncates toward zero, remainder has the dividend's sign,
//     MIN_VALUE / -1 = MIN_VALUE (no exception), division by zero sets div0
// One bit per cycle (32 cycles) plus a few cycles for the signs, all on one
// shared 33-bit adder/subtractor to keep the area small. lmul/ldiv/lrem are
// Java code (tinyjvm.Rt).
module muldiv (
    input  wire        clk,
    input  wire        rst,
    input  wire        start,
    input  wire [1:0]  op,          // 0 mul, 1 div, 2 rem
    input  wire [31:0] a,           // first operand (dividend)
    input  wire [31:0] b,           // second operand (divisor)
    output wire        busy,
    output reg         done,        // one cycle, result/div0 valid
    output reg  [31:0] result,
    output reg         div0
);
    localparam [2:0] S_IDLE = 3'd0, S_NEGA = 3'd1, S_NEGB = 3'd2, S_RUN = 3'd3,
                     S_FIX = 3'd4, S_OUT = 3'd5;
    reg [2:0]  state;
    reg [1:0]  opr;
    reg [31:0] x;                   // mul: shifted multiplicand / div: dividend -> quotient
    reg [31:0] y;                   // mul: multiplier / div: divisor
    reg [31:0] acc;                 // mul: product / div: partial remainder
    reg [5:0]  n;
    reg        neg_q, neg_r;

    assign busy = state != S_IDLE;

    // the shared adder: p + q + cin
    reg  [32:0] p, q;
    reg         cin;
    wire [32:0] sum = p + q + {32'd0, cin};

    // divide step: shift in the next dividend bit, try to subtract
    wire [32:0] rem_sh = {acc, x[31]};

    always @(*) begin
        p = 33'd0; q = 33'd0; cin = 1'b0;
        case (state)
        S_NEGA:  begin p = {1'b0, ~x}; cin = 1'b1; end                 // x = -x
        S_NEGB:  begin p = {1'b0, ~y}; cin = 1'b1; end                 // y = -y
        S_RUN:
            if (opr == 2'd0) begin p = {1'b0, acc}; q = {1'b0, x}; end   // acc += x
            else begin p = rem_sh; q = ~{1'b0, y}; cin = 1'b1; end       // rem - y
        S_FIX:   begin p = {1'b0, ~(opr == 2'd2 ? acc : x)}; cin = 1'b1; end
        default: ;
        endcase
    end

    always @(posedge clk) begin
        done <= 1'b0;
        if (rst) state <= S_IDLE;
        else case (state)
        S_IDLE:
            if (start) begin
                opr   <= op;
                div0  <= 1'b0;
                acc   <= 32'd0;
                n     <= 6'd32;
                x     <= a;
                y     <= b;
                neg_q <= a[31] ^ b[31];
                neg_r <= a[31];
                if (op == 2'd0) state <= S_RUN;
                else if (b == 32'd0) begin
                    div0  <= 1'b1;
                    state <= S_OUT;
                end else state <= a[31] ? S_NEGA : b[31] ? S_NEGB : S_RUN;
            end
        S_NEGA: begin
            x     <= sum[31:0];
            state <= y[31] ? S_NEGB : S_RUN;
        end
        S_NEGB: begin
            y     <= sum[31:0];
            state <= S_RUN;
        end
        S_RUN: begin
            n <= n - 1'b1;
            if (opr == 2'd0) begin
                if (y[0]) acc <= sum[31:0];
                x <= {x[30:0], 1'b0};
                y <= {1'b0, y[31:1]};
            end else begin
                // sum = rem_sh - y (both < 2^32): sum[32] set means negative
                if (!sum[32]) begin
                    acc <= sum[31:0];
                    x   <= {x[30:0], 1'b1};
                end else begin
                    acc <= rem_sh[31:0];
                    x   <= {x[30:0], 1'b0};
                end
            end
            if (n == 1)
                state <= (opr != 2'd0 && (opr == 2'd2 ? neg_r : neg_q)) ? S_FIX : S_OUT;
        end
        S_FIX: begin
            if (opr == 2'd2) acc <= sum[31:0];
            else             x   <= sum[31:0];
            state <= S_OUT;
        end
        S_OUT: begin
            result <= div0 ? 32'd0 : (opr == 2'd1) ? x : acc;
            done   <= 1'b1;
            state  <= S_IDLE;
        end
        default: state <= S_IDLE;
        endcase
    end
endmodule
