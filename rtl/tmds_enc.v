// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// TMDS 8b/10b encoder (DVI 1.0, section 3.2.2): transition minimised data
// with DC balance while de is high, the four control symbols otherwise.
// One cycle latency; q[0] is sent first.
module tmds_enc (
    input  wire       clk,
    input  wire       rst,
    input  wire       de,
    input  wire [7:0] d,
    input  wire [1:0] c,              // {C1, C0}
    output reg  [9:0] q
);
    function [3:0] ones8(input [7:0] v);
        integer i;
        begin
            ones8 = 4'd0;
            for (i = 0; i < 8; i = i + 1) ones8 = ones8 + v[i];
        end
    endfunction

    wire [3:0] n1d = ones8(d);
    wire       use_xnor = n1d > 4'd4 || (n1d == 4'd4 && !d[0]);
    wire [8:0] qm;
    assign qm[0] = d[0];
    genvar i;
    generate
        for (i = 1; i < 8; i = i + 1) begin : g_qm
            assign qm[i] = use_xnor ? ~(qm[i-1] ^ d[i]) : qm[i-1] ^ d[i];
        end
    endgenerate
    assign qm[8] = !use_xnor;

    wire [3:0]        n1q  = ones8(qm[7:0]);
    wire signed [4:0] diff = $signed({1'b0, n1q}) - 5'sd4;   // (n1 - n0) / 2
    reg  signed [4:0] cnt;                                   // disparity / 2

    always @(posedge clk) begin
        if (rst) begin
            q   <= 10'b1101010100;
            cnt <= 5'sd0;
        end else if (!de) begin
            cnt <= 5'sd0;
            case (c)
            2'b00: q <= 10'b1101010100;
            2'b01: q <= 10'b0010101011;
            2'b10: q <= 10'b0101010100;
            2'b11: q <= 10'b1010101011;
            endcase
        end else if (cnt == 0 || diff == 0) begin
            q   <= {~qm[8], qm[8], qm[8] ? qm[7:0] : ~qm[7:0]};
            cnt <= qm[8] ? cnt + diff : cnt - diff;
        end else if ((cnt > 0 && diff > 0) || (cnt < 0 && diff < 0)) begin
            q   <= {1'b1, qm[8], ~qm[7:0]};
            cnt <= cnt + {4'd0, qm[8]} - diff;
        end else begin
            q   <= {1'b0, qm[8], qm[7:0]};
            cnt <= cnt - {4'd0, ~qm[8]} + diff;
        end
    end
endmodule
