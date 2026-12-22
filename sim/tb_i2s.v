// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// i2s_out test: samples come from a 64-word ring in a model of the
// sdram_ctrl page-burst port; an I2S receiver model decodes DIN and checks
// stereo and mono sample order across the ring wrap, silence and the
// underrun count, the frame rate (BCLK from the audio clock, every half
// period the same length), the ring and FIFO limits and disable.
`timescale 1ns / 1ps
module tb_i2s;
    localparam integer CLK_HZ = 54_000_000;
    reg clk = 0, rst = 1;
    always #9.259 clk = !clk;
    // audio clock: 27 MHz x 19 / 7 = 73.29 MHz, as rtl/pll.v
    localparam integer AUDIO_HZ = 73_285_714;
    reg clk_a = 0;
    always #6.8226 clk_a = !clk_a;

    reg         enable = 0, mono = 0, clr = 0;
    reg  [7:0]  div = 0;
    reg  [15:0] wi = 0;
    wire [15:0] ri, ucnt;
    wire [16:0] queued;
    wire        bclk, ws, din, pa_en;
    localparam [15:0] BASE = 16'h0080;          // ring at word 0x1000
    localparam [3:0]  LG   = 4'd6;              // 64 words
    wire        vreq, vack, v_valid;
    wire [20:0] vaddr;
    wire [8:0]  vlen;
    wire [31:0] v_data;

    i2s_out dut (.clk(clk), .rst(rst), .clk_a(clk_a), .enable(enable), .mono(mono), .div(div),
                 .base(BASE), .lg(LG), .wi(wi), .ri(ri), .queued(queued), .clr(clr), .ucnt(ucnt),
                 .vreq(vreq), .vaddr(vaddr), .vlen(vlen), .vack(vack), .v_valid(v_valid), .v_data(v_data),
                 .bclk(bclk), .ws(ws), .din(din), .pa_en(pa_en));

    // ---------------- receiver model ----------------
    // bit n after a WS change (n = 0 is the last bit of the previous slot);
    // bits 1..16 are the sample, MSB first
    reg        ws_d = 1;
    integer    cnt = 0;
    reg [15:0] sr;
    reg [15:0] left;
    integer    frames = 0;           // frames received
    reg [15:0] rx_l [0:4095];
    reg [15:0] rx_r [0:4095];
    integer    errors = 0;
    integer    t_first = 0, t_last = 0;
    integer    cyc = 0;
    always @(posedge clk) cyc <= cyc + 1;

    // BCLK half periods must all be div clk_a cycles long (no jitter)
    integer ha = 0;
    reg     bclk_d = 0;
    always @(posedge clk_a) begin
        if (!dut.en_a2) ha = 0;      // a restart is not jitter
        else if (bclk != bclk_d) begin
            if (ha != 0 && div != 0 && ha != div) begin
                $display("FAIL: BCLK half period %0d clk_a cycles, expected %0d", ha, div);
                errors = errors + 1;
            end
            ha = 1;
        end else if (ha != 0) ha = ha + 1;
        bclk_d <= bclk;
    end

    always @(posedge bclk) begin
        if (ws != ws_d) cnt = 0; else cnt = cnt + 1;
        ws_d <= ws;
        if (cnt >= 1 && cnt <= 16) sr = {sr[14:0], din};
        if (cnt > 16 && cnt < 32 && din) begin
            $display("FAIL: DIN high in the unused slot bits");
            errors = errors + 1;
        end
        if (cnt == 16) begin
            if (!ws) left = sr;
            else begin
                rx_l[frames] = left;
                rx_r[frames] = sr;
                if (frames == 0) t_first = cyc;
                t_last = cyc;
                frames = frames + 1;
            end
        end
    end

    // ---------------- SDRAM page-burst port model ----------------
    // after a request: 6 cycles, vlen words one per cycle, 3 cycles, vack
    reg [31:0] ram [0:8191];
    reg        m_valid = 0, m_ack = 0;
    reg [31:0] m_data;
    assign v_valid = m_valid;
    assign v_data  = m_data;
    assign vack    = m_ack;
    integer    bursts = 0;
    integer    j;
    initial forever begin
        @(posedge clk);
        if (vreq && !m_ack) begin
            if (vlen == 0 || vlen > 32 || vlen % 8 != 0 || vaddr % 8 != 0
                || vaddr / 32 != (vaddr + vlen - 1) / 32
                || vaddr < 21'h1000 || vaddr + vlen > 21'h1040) begin
                $display("FAIL: burst %h + %0d", vaddr, vlen); errors = errors + 1;
            end
            bursts = bursts + 1;
            repeat (6) @(posedge clk);
            for (j = 0; j < vlen; j = j + 1) begin
                m_valid <= 1; m_data <= ram[vaddr + j];
                @(posedge clk);
            end
            m_valid <= 0;
            repeat (3) @(posedge clk);
            m_ack <= 1;
            @(posedge clk);
            m_ack <= 0;
        end
    end

    // queue one word in the ring (waits while it is full)
    task push(input [31:0] w);
        begin
            @(negedge clk);
            while (16'(wi - ri) >= 16'd64) @(negedge clk);
            ram[21'h1000 + (wi & 16'd63)] = w;
            wi = wi + 1'b1;
        end
    endtask

    // first received frame index whose left sample is v
    function integer find(input [15:0] v, input integer from);
        integer k;
        begin
            find = -1;
            for (k = from; k < frames && find < 0; k = k + 1)
                if (rx_l[k] == v) find = k;
        end
    endfunction

    integer i, k, f0, start;
    reg [15:0] el, er;
    initial begin
        repeat (5) @(negedge clk);
        rst <= 0;                       // non-blocking: no race with the clock edge
        div = (AUDIO_HZ + 64 * 48000) / (128 * 48000);   // 12: 47712 Hz

        // ---- stereo: 80 frames (the ring wraps) ----
        enable = 1;
        if (!pa_en) begin $display("FAIL: pa_en"); errors = errors + 1; end
        repeat (1132 * 3) @(posedge clk);       // silence before the data
        if (ucnt != 0) begin $display("FAIL: underruns counted before the data"); errors = errors + 1; end
        for (i = 0; i < 80; i = i + 1)
            push({16'h8000 ^ 16'(i * 777), 16'(16'h1234 + i * 3001)});
        repeat (1132 * 86) @(posedge clk);
        f0 = find(16'h1234, 0);
        if (f0 < 0) begin $display("FAIL: first stereo frame not received"); errors = errors + 1; end
        else begin
            for (i = 0; i < f0; i = i + 1)
                if (rx_l[i] != 0 || rx_r[i] != 0) begin
                    $display("FAIL: frame %0d before the data is not silent", i); errors = errors + 1;
                end
            for (i = 0; i < 80; i = i + 1) begin
                el = 16'h1234 + i * 16'd3001; er = 16'h8000 ^ (i * 16'd777);
                if (rx_l[f0 + i] !== el || rx_r[f0 + i] !== er) begin
                    $display("FAIL: stereo frame %0d: %h %h, expected %h %h",
                             i, rx_l[f0 + i], rx_r[f0 + i], el, er);
                    errors = errors + 1;
                end
            end
            // underrun: silence after the data
            for (i = f0 + 80; i < frames; i = i + 1)
                if (rx_l[i] != 0 || rx_r[i] != 0) begin
                    $display("FAIL: underrun frame %0d not silent", i); errors = errors + 1;
                end
            if (frames - f0 - 80 < 2) begin $display("FAIL: no underrun frames seen"); errors = errors + 1; end
            if (ucnt == 0) begin $display("FAIL: underruns not counted"); errors = errors + 1; end
        end
        $display("stereo: %0d bursts, %0d underrun frames counted", bursts, ucnt);
        @(negedge clk); clr = 1; @(negedge clk); clr = 0;
        repeat (1132 * 3) @(posedge clk);
        if (ucnt != 0) begin $display("FAIL: clr"); errors = errors + 1; end
        // rate: clocks per frame
        k = (t_last - t_first) / (frames - 1);
        $display("stereo: %0d frames, %0d clocks per frame (expected 1132)", frames, k);
        if (k < 1131 || k > 1133) begin $display("FAIL: frame rate"); errors = errors + 1; end
        if (queued != 0) begin $display("FAIL: %0d words queued after playing", queued); errors = errors + 1; end

        // ---- mono: 30 words = 60 samples, padded to 32 words ----
        // (mono may change only while disabled)
        enable = 0;
        repeat (20) @(negedge clk);
        mono = 1;
        enable = 1;
        start = frames;
        for (i = 0; i < 32; i = i + 1)
            push(i < 30 ? ((32'h4000 + 2 * i + 1) << 16) | (32'h4000 + 2 * i) : 0);
        repeat (1132 * 66) @(posedge clk);
        f0 = find(16'h4000, start);
        if (f0 < 0) begin $display("FAIL: first mono sample not received"); errors = errors + 1; end
        else for (i = 0; i < 60; i = i + 1)
            if (rx_l[f0 + i] !== 16'h4000 + i || rx_r[f0 + i] !== 16'h4000 + i) begin
                $display("FAIL: mono sample %0d: %h %h", i, rx_l[f0 + i], rx_r[f0 + i]);
                errors = errors + 1;
            end
        $display("mono: %0d frames", frames - start);

        // ---- ring and FIFO limits, disable ----
        enable = 0;
        repeat (20) @(negedge clk);
        div = 0;                     // stop the clock: nothing is played
        enable = 1;
        fork
            for (i = 0; i < 1000; i = i + 1) push(i + 1);
            repeat (40000) @(negedge clk);
        join_any
        disable fork;
        $display("limit: %0d words queued (ring 64 + FIFO 481..512)", queued);
        if (queued < 64 + 481 || queued > 64 + 512 || 16'(wi - ri) != 64) begin
            $display("FAIL: limits"); errors = errors + 1;
        end
        enable = 0;
        repeat (40) @(negedge clk);
        if (queued != 0 || pa_en || ri != wi) begin $display("FAIL: disable does not empty the FIFO and the ring"); errors = errors + 1; end

        if (errors == 0) $display("PASS tb_i2s");
        else $display("FAIL tb_i2s: %0d errors", errors);
        $finish;
    end
endmodule
