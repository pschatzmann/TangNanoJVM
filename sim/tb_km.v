// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// km_rx: CH9350 state-2 frames (keyboard, mouse moves with clamping,
// buttons, wheel, garbage and a broken frame for resynchronisation).
`timescale 1ns/1ps
module tb_km;
    localparam integer CPB = 8;
    reg clk = 0, rst = 1, rx = 1, en = 1;
    always #5 clk = ~clk;

    reg         warp = 0, lim_we = 0, pop = 0;
    reg  [11:0] warp_x = 0, warp_y = 0, lim_x = 0, lim_y = 0;
    wire [11:0] mx, my;
    wire [7:0]  mbtn;
    wire [31:0] ev;
    wire [4:0]  cnt;
    wire        ev_ok;

    km_rx #(.CLKS_PER_BIT(CPB)) dut (
        .clk(clk), .rst(rst), .rx(rx), .en(en),
        .warp(warp), .warp_x(warp_x), .warp_y(warp_y),
        .lim_we(lim_we), .lim_x(lim_x), .lim_y(lim_y),
        .mx(mx), .my(my), .mbtn(mbtn), .pop(pop), .ev_data(ev), .ev_ok(ev_ok), .ev_count(cnt));

    integer errors = 0, i, j;
    task send(input [7:0] v);
        begin
            rx = 0; repeat (CPB) @(posedge clk);
            for (i = 0; i < 8; i = i + 1) begin rx = v[i]; repeat (CPB) @(posedge clk); end
            rx = 1; repeat (CPB * 2) @(posedge clk);
        end
    endtask
    task kbd(input [63:0] r);                     // report byte 0 in 63:56
        begin
            send(8'h57); send(8'hAB); send(8'h01);
            send(r[63:56]); send(r[55:48]); send(r[47:40]); send(r[39:32]);
            send(r[31:24]); send(r[23:16]); send(r[15:8]); send(r[7:0]);
        end
    endtask
    task mouse(input [7:0] bt, input [7:0] dx, input [7:0] dy, input [7:0] wh);
        begin
            send(8'h57); send(8'hAB); send(8'h02);
            send(bt); send(dx); send(dy); send(wh);
        end
    endtask
    task expect_ev(input [31:0] v);
        begin
            while (!ev_ok) @(negedge clk);        // block RAM output for rp
            if (cnt == 0 || ev !== v) begin
                $display("FAIL event: got %h (count %0d), want %h", ev, cnt, v);
                errors = errors + 1;
            end
            @(negedge clk) pop = 1; @(negedge clk) pop = 0;
        end
    endtask
    task expect_pos(input [11:0] x, input [11:0] y, input [7:0] bt);
        begin
            if (mx !== x || my !== y || mbtn !== bt) begin
                $display("FAIL pos: %0d,%0d btn %h, want %0d,%0d btn %h", mx, my, mbtn, x, y, bt);
                errors = errors + 1;
            end
        end
    endtask

    initial begin
        repeat (4) @(posedge clk);
        rst = 0;
        repeat (4) @(posedge clk);

        // keyboard: 'a' with left shift, then release
        kbd(64'h02_00_04_00_00_00_00_00);
        kbd(64'h00_00_00_00_00_00_00_00);
        expect_ev(32'h01_02_04_00);
        expect_ev(32'h00_00_00_00);
        expect_ev(32'h01_00_00_00);
        expect_ev(32'h00_00_00_00);
        if (cnt != 0) begin $display("FAIL: FIFO not empty"); errors = errors + 1; end

        // all six keys
        kbd(64'h01_00_11_12_13_14_15_16);
        expect_ev(32'h01_01_11_12);
        expect_ev(32'h13_14_15_16);

        // mouse: moves (no events), clamping at 0 and at the limits
        mouse(8'h00, 8'd100, 8'd50, 8'h00);
        expect_pos(100, 50, 0);
        mouse(8'h00, -8'sd120, -8'sd60, 8'h00);
        expect_pos(0, 0, 0);
        if (cnt != 0) begin $display("FAIL: move made an event"); errors = errors + 1; end
        repeat (7) mouse(8'h00, 8'd127, 8'd127, 8'h00);
        expect_pos(639, 479, 0);

        // button press/release and wheel make events
        mouse(8'h01, 8'h00, 8'h00, 8'h00);
        mouse(8'h01, -8'sd5, 8'h00, 8'h00);         // held: no event
        mouse(8'h00, 8'h00, 8'h00, 8'h00);
        mouse(8'h00, 8'h00, 8'h00, 8'hFF);
        expect_pos(634, 479, 0);
        expect_ev(32'h02_01_00_00);
        expect_ev(32'h02_00_00_00);
        expect_ev(32'h02_00_FF_00);

        // garbage, a status frame, a broken frame, then a good one
        send(8'h12); send(8'h57); send(8'h57); send(8'hAB); send(8'h80); send(8'h00);
        send(8'h57); send(8'hAB); send(8'h33);
        send(8'h57); send(8'hAB); send(8'h01); send(8'h00); // cut short ...
        kbd(64'h00_00_05_00_00_00_00_00);
        // the cut frame swallows 8 payload bytes (00 57 AB 01 00 00 05 00),
        // the remaining five zeros are skipped as garbage
        kbd(64'h00_00_06_00_00_00_00_00);
        expect_ev(32'h01_00_AB_01);                    // the swallowed frame
        expect_ev(32'h00_00_05_00);
        expect_ev(32'h01_00_06_00);
        expect_ev(32'h00_00_00_00);

        // warp and limits
        lim_x = 99; lim_y = 49; @(negedge clk) lim_we = 1; @(negedge clk) lim_we = 0;
        warp_x = 10; warp_y = 20; @(negedge clk) warp = 1; @(negedge clk) warp = 0;
        expect_pos(10, 20, 0);
        mouse(8'h00, 8'd127, 8'd127, 8'h00);
        expect_pos(99, 49, 0);

        // overflow: 9 keyboard reports (18 words) into 16 entries: 8 fit
        for (j = 0; j < 9; j = j + 1) kbd({8'h00, 8'h00, 8'h20 + j[7:0], 40'h0});
        if (cnt != 16) begin $display("FAIL: count %0d after overflow, want 16", cnt); errors = errors + 1; end
        for (j = 0; j < 8; j = j + 1) begin
            expect_ev({8'h01, 8'h00, 8'h20 + j[7:0], 8'h00});
            expect_ev(32'h0);
        end

        if (errors == 0) $display("PASS");
        else $display("FAIL (%0d errors)", errors);
        $finish;
    end
endmodule
