// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Step 3 testbench for rtl/spi_master.v.
//  A. loopback (MOSI wired to MISO): byte transfers at several dividers,
//     SCLK period check, 512-byte block exchange, block with 0xFF fill
//  B. sim/sd_model.v backed by an image from tools/make_sd_image.sh: the SD
//     SPI-mode init sequence (CMD0, CMD8, CMD55/ACMD41, CMD58) at 400 kHz,
//     then at 13.5 MHz: CMD17 of the MBR and the FAT32 boot sector, CMD24
//     of a scratch sector and read back.
// The SD steps mirror what java/lib/tinyjvm/sd/SdCard.java will do.
`timescale 1ns/1ps
`ifndef SD_IMAGE
`define SD_IMAGE "sd/sd.img"
`endif
module tb_spi;
    localparam real HALF = 9.259;     // 54 MHz

    reg clk = 0, rst = 1;
    always #(HALF) clk = ~clk;

    reg        cs_we = 0, cs = 0;
    reg  [7:0] div = 0;
    reg  [2:0] mode = 0;                     // {LSB first, CPOL, CPHA}
    reg        xfer_start = 0, blk_start = 0, blk_fill = 0;
    reg  [7:0] xfer_tx = 0;
    reg  [9:0] blk_len = 0;
    reg        buf_we = 0;
    reg  [8:0] buf_addr = 0;
    reg  [7:0] buf_wdata = 0;
    wire [7:0] xfer_rx, buf_rdata;
    wire       busy, done, sclk, mosi, cs_n;

    reg        use_sd = 0;
    wire       sd_miso;
    wire       miso = use_sd ? sd_miso : mosi;

    spi_master dut (
        .clk(clk), .rst(rst),
        .div(div), .mode(mode), .cs_we(cs_we), .cs(cs),
        .xfer_start(xfer_start), .xfer_tx(xfer_tx), .xfer_rx(xfer_rx),
        .blk_start(blk_start), .blk_len(blk_len), .blk_fill(blk_fill),
        .busy(busy), .done(done),
        .buf_we(buf_we), .buf_addr(buf_addr), .buf_wdata(buf_wdata), .buf_rdata(buf_rdata),
        .sclk(sclk), .mosi(mosi), .miso(miso), .cs_n(cs_n));

    // the card only sees the clock in part B
    sd_model #(.IMAGE(`SD_IMAGE)) card (
        .sclk(use_sd & sclk), .mosi(mosi), .miso(sd_miso), .cs_n(use_sd ? cs_n : 1'b1));

    integer errors = 0;
    task check(input cond, input [8*64-1:0] what);
        if (!cond) begin
            errors = errors + 1;
            $display("FAIL: %0s", what);
        end
    endtask

    // ---------------- host-side helpers (what the natives will do) ----------------
    task set_div(input [7:0] d);
        begin @(posedge clk) div <= d; @(posedge clk); end
    endtask
    task set_cs(input c);
        begin @(posedge clk) begin cs_we <= 1; cs <= c; end @(posedge clk) cs_we <= 0; @(posedge clk); end
    endtask
    task xfer(input [7:0] tx, output [7:0] rx);
        begin
            @(posedge clk) begin xfer_start <= 1; xfer_tx <= tx; end
            @(posedge clk) xfer_start <= 0;
            while (!done) @(posedge clk);
            rx = xfer_rx;
        end
    endtask
    task blk(input [9:0] len, input fill);
        begin
            @(posedge clk) begin blk_start <= 1; blk_len <= len; blk_fill <= fill; end
            @(posedge clk) blk_start <= 0;
            while (!done) @(posedge clk);
        end
    endtask
    task buf_wr(input [8:0] a, input [7:0] d);
        begin @(posedge clk) begin buf_we <= 1; buf_addr <= a; buf_wdata <= d; end @(posedge clk) buf_we <= 0; end
    endtask
    task buf_rd(input [8:0] a, output [7:0] d);
        begin @(posedge clk) buf_addr <= a; @(posedge clk); @(negedge clk) d = buf_rdata; end
    endtask

    // ---------------- SD helpers ----------------
    reg [7:0] r;
    task sd_cmd(input [5:0] c, input [31:0] arg, input [7:0] crc, output [7:0] r1);
        integer n;
        begin
            xfer(8'hFF, r);                  // gap byte
            xfer({2'b01, c}, r);
            xfer(arg[31:24], r); xfer(arg[23:16], r); xfer(arg[15:8], r); xfer(arg[7:0], r);
            xfer(crc, r);
            r1 = 8'hFF;
            for (n = 0; n < 10 && r1 == 8'hFF; n = n + 1) xfer(8'hFF, r1);
        end
    endtask

    reg [7:0] sec [0:511];
    task sd_read(input [31:0] lba, output ok);
        integer n;
        begin
            ok = 1;
            sd_cmd(17, lba, 8'hFF, r);
            if (r != 8'h00) ok = 0;
            r = 8'hFF;
            for (n = 0; n < 100 && r == 8'hFF; n = n + 1) xfer(8'hFF, r);
            if (r != 8'hFE) ok = 0;
            blk(512, 1);                     // Spi.transferBlock(null, ..., rx, ..., 512)
            xfer(8'hFF, r); xfer(8'hFF, r);  // CRC
            for (n = 0; n < 512; n = n + 1) buf_rd(n, sec[n]);
        end
    endtask

    task sd_write(input [31:0] lba, output ok);
        integer n;
        begin
            ok = 1;
            sd_cmd(24, lba, 8'hFF, r);
            if (r != 8'h00) ok = 0;
            xfer(8'hFF, r);
            xfer(8'hFE, r);                  // data token
            for (n = 0; n < 512; n = n + 1) buf_wr(n, sec[n]);
            blk(512, 0);
            xfer(8'hFF, r); xfer(8'hFF, r);  // CRC
            xfer(8'hFF, r);
            if ((r & 8'h1F) != 8'h05) ok = 0;
            r = 8'h00;
            for (n = 0; n < 1000 && r != 8'hFF; n = n + 1) xfer(8'hFF, r);   // busy
            if (r != 8'hFF) ok = 0;
        end
    endtask

    // ---------------- slave model for the modes: MOSI at the sampling edge ----------------
    // CPHA 0 samples at the leading edge (SCLK leaves the CPOL level), CPHA 1
    // at the trailing edge (back to CPOL)
    reg [7:0] smp = 0;
    always @(sclk)
        if (!rst && ((sclk !== mode[1]) ^ mode[0]))
            smp = mode[2] ? {mosi, smp[7:1]} : {smp[6:0], mosi};

    // ---------------- SCLK period measurement ----------------
    realtime t_rise = 0, period = 0;
    always @(posedge sclk) begin
        period = $realtime - t_rise;
        t_rise = $realtime;
    end

    integer i, k, ok;
    reg [7:0] v, rx;
    reg [7:0] wpat [0:511];
    integer divs [0:3];
    initial begin
        divs[0] = 0; divs[1] = 1; divs[2] = 5; divs[3] = 67;
        repeat (5) @(posedge clk);
        rst = 0;
        check(cs_n === 1'b1 && sclk === 1'b0, "idle levels after reset");

        // ---------------- A: loopback ----------------
        for (k = 0; k < 4; k = k + 1) begin
            set_div(divs[k]);
            for (i = 0; i < 20; i = i + 1) begin
                v = $random;
                xfer(v, rx);
                if (rx !== v) begin
                    errors = errors + 1;
                    $display("FAIL: div %0d loopback %h -> %h", divs[k], v, rx);
                end
            end
            if (period < 2 * (divs[k] + 1) * 2 * HALF - 0.1 ||
                period > 2 * (divs[k] + 1) * 2 * HALF + 0.1) begin
                errors = errors + 1;
                $display("FAIL: div %0d SCLK period %0.1f ns", divs[k], period);
            end
        end
        $display("%s  loopback bytes at div 0, 1, 5, 67", errors ? "FAIL:" : "ok:  ");

        // ---------------- A2: SPI modes 0-3, MSB and LSB first ----------------
        for (k = 0; k < 8; k = k + 1) begin
            mode = k;
            set_div((k < 4 || k[0]) ? 1 : 0);    // div 0 only for CPHA 0 (CPHA 1 samples too early at 27 MHz)
            @(posedge clk);
            check(sclk === mode[1], "SCLK idle level is CPOL");
            for (i = 0; i < 10; i = i + 1) begin
                v = $random;
                xfer(v, rx);
                if (rx !== v || smp !== v) begin
                    errors = errors + 1;
                    $display("FAIL: mode %0d lsb %0d: sent %h, slave saw %h, loopback %h",
                             k & 3, k >> 2, v, smp, rx);
                end
            end
        end
        mode = 0;
        set_div(0);
        $display("%s  SPI modes 0-3, MSB and LSB first (slave sampling edge, loopback)",
                 errors ? "FAIL:" : "ok:  ");

        set_cs(1);
        check(cs_n === 1'b0, "CS asserted");
        set_cs(0);
        check(cs_n === 1'b1, "CS released");

        set_div(1);
        for (i = 0; i < 512; i = i + 1) begin
            wpat[i] = $random;
            buf_wr(i, wpat[i]);
        end
        blk(512, 0);
        for (i = 0; i < 512; i = i + 1) begin
            buf_rd(i, v);
            if (v !== wpat[i]) begin
                if (errors < 10) $display("FAIL: block byte %0d %h -> %h", i, wpat[i], v);
                errors = errors + 1;
            end
        end
        blk(7, 1);
        for (i = 0; i < 8; i = i + 1) begin
            buf_rd(i, v);
            check(i < 7 ? v === 8'hFF : v === wpat[7], "block fill");
        end
        $display("%s  block exchange 512 B and fill", errors ? "FAIL:" : "ok:  ");

        // ---------------- B: SD card ----------------
        use_sd = 1;
        set_div(67);                          // 397 kHz
        set_cs(0);
        for (i = 0; i < 10; i = i + 1) xfer(8'hFF, rx);   // >= 74 clocks, CS high
        set_cs(1);

        sd_cmd(0, 0, 8'h95, r);
        check(r == 8'h01, "CMD0 -> 0x01");
        sd_cmd(8, 32'h1AA, 8'h87, r);
        check(r == 8'h01, "CMD8 R1");
        xfer(8'hFF, v); xfer(8'hFF, v); xfer(8'hFF, v); xfer(8'hFF, rx);
        check(v == 8'h01 && rx == 8'hAA, "CMD8 echo 0x1AA");
        r = 8'h01;
        for (i = 0; i < 20 && r != 8'h00; i = i + 1) begin
            sd_cmd(55, 0, 8'hFF, r);
            sd_cmd(41, 32'h4000_0000, 8'hFF, r);
        end
        check(r == 8'h00, "ACMD41 leaves idle state");
        sd_cmd(58, 0, 8'hFF, r);
        xfer(8'hFF, v); xfer(8'hFF, rx); xfer(8'hFF, rx); xfer(8'hFF, rx);
        check(r == 8'h00 && v[7] && v[6], "CMD58: powered up, SDHC (CCS)");
        $display("%s  SD init (%0d ACMD41 tries)", errors ? "FAIL:" : "ok:  ", i);

        set_div(1);                           // 13.5 MHz
        sd_read(0, ok);
        check(ok, "CMD17 sector 0");
        check(sec[510] == 8'h55 && sec[511] == 8'hAA, "MBR signature");
        check(sec[9'h1C2] == 8'h0C, "partition type 0x0C");
        check({sec[9'h1C9], sec[9'h1C8], sec[9'h1C7], sec[9'h1C6]} == 2048, "partition at LBA 2048");
        sd_read(2048, ok);
        check(ok, "CMD17 boot sector");
        check({sec[82], sec[83], sec[84], sec[85], sec[86]} == "FAT32", "FAT32 boot sector");
        check(sec[510] == 8'h55 && sec[511] == 8'hAA, "boot sector signature");
        $display("%s  CMD17: MBR and FAT32 boot sector", errors ? "FAIL:" : "ok:  ");

        for (i = 0; i < 512; i = i + 1) begin wpat[i] = i ^ 8'h5A; sec[i] = wpat[i]; end
        sd_write(1, ok);                      // sector 1: unused gap before the partition
        check(ok, "CMD24 sector 1");
        for (i = 0; i < 512; i = i + 1) sec[i] = 0;
        sd_read(1, ok);
        check(ok, "CMD17 sector 1");
        for (i = 0; i < 512; i = i + 1)
            if (sec[i] !== wpat[i]) begin
                if (errors < 10) $display("FAIL: write/read byte %0d %h != %h", i, sec[i], wpat[i]);
                errors = errors + 1;
            end
        $display("%s  CMD24 write and read back", errors ? "FAIL:" : "ok:  ");

        if (card.errors != 0) begin
            $display("FAIL: %0d SD model errors", card.errors);
            errors = errors + card.errors;
        end
        if (errors == 0) $display("PASS tb_spi");
        else             $display("FAIL tb_spi (%0d errors)", errors);
        $finish;
    end

    initial begin
        #500_000_000;
        $display("FAIL tb_spi: timeout");
        $finish;
    end
endmodule
