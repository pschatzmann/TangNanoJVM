// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Step 1 testbench: runs rtl/smoke.v with a scaled-down clock rate so that
// one "second" is 20000 cycles, decodes the UART output and checks
//   1. two banner lines "TangNanoJVM smoke 0000" / "...0001"
//   2. a byte sent to RX is echoed back
`timescale 1ns/1ps
module tb_smoke;
    localparam integer TICK = 20_000;         // cycles per "second"
    localparam integer CPB  = 20;             // clocks per UART bit

    reg clk = 0, rst = 1;
    always #5 clk = ~clk;

    reg  rx = 1'b1;
    wire tx;
    wire [5:0] led;

    smoke #(.CLK_HZ(TICK), .BAUD(TICK / CPB)) dut (
        .clk(clk), .rst(rst), .uart_rx_raw(rx), .uart_tx(tx),
        .btn(2'b01), .led(led));

    // ---------------- UART decoder ----------------
    reg [8*64-1:0] line;
    integer        nlines = 0;
    integer        errors = 0;
    reg [7:0]      ch;
    integer        i;
    reg            got_echo = 0;

    task check_line(input [8*64-1:0] got, input [8*64-1:0] want);
        if (got !== want) begin
            $display("FAIL: got '%0s' want '%0s'", got, want);
            errors = errors + 1;
        end else
            $display("ok:   '%0s'", got);
    endtask

    initial begin
        line = 0;
        forever begin
            @(negedge tx);
            repeat (CPB / 2) @(posedge clk);
            for (i = 0; i < 8; i = i + 1) begin
                repeat (CPB) @(posedge clk);
                ch[i] = tx;
            end
            repeat (CPB) @(posedge clk);      // stop bit
            if (ch == "X") got_echo = 1;
            else if (ch == 8'h0A) begin
                nlines = nlines + 1;
                if (nlines == 1) check_line(line, "TangNanoJVM smoke 0000");
                if (nlines == 2) check_line(line, "TangNanoJVM smoke 0001");
                line = 0;
            end else if (ch != 8'h0D)
                line = {line[8*63-1:0], ch};
        end
    end

    // ---------------- UART sender ----------------
    task send(input [7:0] b);
        integer k;
        begin
            rx = 1'b0; repeat (CPB) @(posedge clk);
            for (k = 0; k < 8; k = k + 1) begin
                rx = b[k]; repeat (CPB) @(posedge clk);
            end
            rx = 1'b1; repeat (CPB) @(posedge clk);
        end
    endtask

    initial begin
        repeat (10) @(posedge clk);
        rst = 0;
        repeat (5000) @(posedge clk);
        send("X");
        repeat (45000) @(posedge clk);
        if (nlines < 2) begin
            $display("FAIL: only %0d banner lines", nlines); errors = errors + 1;
        end
        if (!got_echo) begin
            $display("FAIL: no echo"); errors = errors + 1;
        end else
            $display("ok:   echo");
        if (led[0] !== 1'b0 || led[2] !== 1'b1) begin
            $display("FAIL: led=%b", led); errors = errors + 1;
        end
        if (errors == 0) $display("PASS tb_smoke");
        else             $display("FAIL tb_smoke (%0d errors)", errors);
        $finish;
    end
endmodule
