// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Unit test for rtl/muldiv.v: vectors from tools/muldiv_vectors.py (Java
// semantics computed in Python).
`timescale 1ns/1ps
module tb_muldiv;
    reg clk = 0, rst = 1;
    always #5 clk = ~clk;
    reg         start = 0;
    reg  [1:0]  op = 0;
    reg  [31:0] a = 0, b = 0;
    wire        busy, done, div0;
    wire [31:0] result;
    muldiv dut (.clk(clk), .rst(rst), .start(start), .op(op), .a(a), .b(b),
                .busy(busy), .done(done), .result(result), .div0(div0));

    integer fd, n, errors = 0, count = 0, cyc, maxcyc = 0;
    reg [3:0]  vop, vz;
    reg [31:0] va, vb, vr;
    initial begin
        fd = $fopen("muldiv_vectors.txt", "r");
        repeat (3) @(posedge clk);
        rst = 0;
        while ($fscanf(fd, "%h %h %h %h %h\n", vop, va, vb, vr, vz) == 5) begin
            @(posedge clk) begin start <= 1; op <= vop; a <= va; b <= vb; end
            @(posedge clk) start <= 0;
            cyc = 1;
            while (!done) begin @(posedge clk); cyc = cyc + 1; end
            if (cyc > maxcyc) maxcyc = cyc;
            count = count + 1;
            if (result !== vr || div0 !== vz[0]) begin
                errors = errors + 1;
                if (errors < 10) $display("FAIL: op %0d %h %h -> %h div0 %b, want %h %b",
                                          vop, va, vb, result, div0, vr, vz[0]);
            end
        end
        $display("%0d vectors, %0d errors, max %0d cycles", count, errors, maxcyc);
        if (errors == 0 && count > 0) $display("PASS tb_muldiv");
        else $display("FAIL tb_muldiv");
        $finish;
    end
endmodule
