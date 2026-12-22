// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Behavioural microSD card in SPI mode, backed by an image file (built by
// tools/make_sd_image.sh). Enough of the protocol for java/lib/tinyjvm/sd:
//   CMD0  GO_IDLE_STATE        R1 = 0x01
//   CMD8  SEND_IF_COND         R7 = 0x01 + echo of the argument (v2 card)
//   CMD55 APP_CMD / ACMD41     R1 = 0x01 for ACMD41_BUSY tries, then 0x00
//   CMD58 READ_OCR             R3 = R1 + OCR (CCS set when SDHC)
//   CMD16 SET_BLOCKLEN, CMD59 CRC_ON_OFF   R1
//   CMD17 READ_SINGLE_BLOCK    R1, Nac 0xFF bytes, 0xFE, 512 data, 2 CRC
//   CMD24 WRITE_BLOCK          R1, host sends 0xFE + 512 + CRC, data
//                              response 0x05, busy (0x00) bytes
// Anything else answers R1 = 0x04 (illegal command). CRCs are not checked
// except that CMD0 and CMD8 must carry their fixed valid CRCs (0x95, 0x87),
// as a real card in SD mode requires.
// SDHC = 1: block addressing (argument = sector); 0: byte addressing.
// Checks: SCLK above 400 kHz before initialisation is reported, and a
// command before CMD0 is ignored like a card still in SD mode.
`timescale 1ns/1ps
module sd_model #(
    parameter         IMAGE        = "sd.img",
    parameter integer SDHC         = 1,
    parameter integer ACMD41_BUSY  = 3,
    parameter integer NAC          = 4,      // 0xFF bytes before a data token
    parameter integer BUSY_BYTES   = 6,      // busy bytes after a write
    parameter integer WRITABLE     = 1
) (
    input  wire sclk,
    input  wire mosi,
    output wire miso,
    input  wire cs_n
);
    integer fd;
    integer errors = 0;
    integer reads = 0, writes = 0;

    initial begin
        // (two calls: iverilog garbles a ?: between strings of different lengths)
        if (WRITABLE) fd = $fopen(IMAGE, "r+b");
        else fd = $fopen(IMAGE, "rb");
        if (fd == 0) begin
            $display("SD MODEL ERROR: cannot open %0s", IMAGE);
            errors = errors + 1;
        end
    end

    task err(input [8*64-1:0] msg);
        begin
            errors = errors + 1;
            if (errors < 20) $display("%t SD MODEL ERROR: %0s", $time, msg);
        end
    endtask

    // ---------------- output queue ----------------
    reg [7:0] q [0:2047];
    integer   qh = 0, qt = 0;
    task push(input [7:0] b);
        begin
            q[qt] = b;
            qt = (qt + 1) % 2048;
        end
    endtask

    // ---------------- bit level ----------------
    reg [7:0] in_sh = 8'hFF, out_sh = 8'hFF;
    integer   nbits = 0;
    assign miso = cs_n ? 1'bz : out_sh[7];

    always @(posedge cs_n) begin
        nbits = 0;
        out_sh = 8'hFF;
    end

    // speed check before init: time between rising edges
    real    t_last = 0.0;
    reg     init_done = 0;
    always @(posedge sclk) begin
        if (!init_done && t_last > 0.0 && $realtime - t_last < 2400.0)  // < 2.5 us period
            err("SCLK faster than 400 kHz before initialisation");
        t_last = $realtime;
    end

    always @(posedge sclk) if (!cs_n) begin
        in_sh = {in_sh[6:0], mosi};
        nbits = nbits + 1;
        if (nbits == 8) begin
            nbits = 0;
            got_byte(in_sh);
        end
    end

    always @(negedge sclk) if (!cs_n) begin
        if (nbits == 0) begin
            // start of the next byte slot
            if (qh != qt) begin
                out_sh = q[qh];
                qh = (qh + 1) % 2048;
            end else
                out_sh = 8'hFF;
        end else
            out_sh = {out_sh[6:0], 1'b1};
    end

    // ---------------- protocol ----------------
    localparam integer P_CMD = 0, P_WTOKEN = 1, P_WDATA = 2;
    integer   pstate = P_CMD;
    reg [7:0] cmd [0:5];
    integer   ncmd = 0;
    reg       idle = 0;          // CMD0 seen
    reg       app = 0;           // previous command was CMD55
    integer   acmd41_count = 0;
    reg [7:0] sector [0:511];
    integer   wcount = 0;
    reg [31:0] waddr;

    function [31:0] arg_of(input dummy);
        arg_of = {cmd[1], cmd[2], cmd[3], cmd[4]};
    endfunction

    task r1(input [7:0] v);
        begin
            push(8'hFF);         // NCR: one byte before the response
            push(v);
        end
    endtask

    task got_byte(input [7:0] b);
        integer i;
        begin
            case (pstate)
            P_CMD:
                if (ncmd == 0) begin
                    if (b[7:6] == 2'b01) begin
                        cmd[0] = b;
                        ncmd = 1;
                    end
                end else begin
                    cmd[ncmd] = b;
                    ncmd = ncmd + 1;
                    if (ncmd == 6) begin
                        ncmd = 0;
                        command(cmd[0][5:0], arg_of(0), cmd[5]);
                    end
                end
            P_WTOKEN:
                if (b == 8'hFE) begin
                    pstate = P_WDATA;
                    wcount = 0;
                end
            P_WDATA: begin
                if (wcount < 512) sector[wcount] = b;
                wcount = wcount + 1;
                if (wcount == 514) begin            // + 2 CRC bytes
                    if (WRITABLE) begin
                        i = $fseek(fd, waddr, 0);
                        for (i = 0; i < 512; i = i + 1) $fwrite(fd, "%c", sector[i]);
                        $fflush(fd);
                    end
                    writes = writes + 1;
                    push(8'h05);                    // data accepted
                    for (i = 0; i < BUSY_BYTES; i = i + 1) push(8'h00);
                    pstate = P_CMD;
                end
            end
            endcase
        end
    endtask

    task command(input [5:0] c, input [31:0] arg, input [7:0] crc);
        integer i, n;
        reg [31:0] byte_addr;
        begin
            if (!idle && c != 0) begin
                // a card that has not seen CMD0 does not answer in SPI mode
            end else if (app && c == 41) begin
                app = 0;
                acmd41_count = acmd41_count + 1;
                if (acmd41_count > ACMD41_BUSY) begin
                    r1(8'h00);
                    init_done = 1;
                end else
                    r1(8'h01);
            end else begin
                app = 0;
                case (c)
                0: begin
                    if (crc != 8'h95) err("CMD0 without CRC 0x95");
                    idle = 1;
                    init_done = 0;
                    acmd41_count = 0;
                    r1(8'h01);
                end
                8: begin
                    if (crc != 8'h87) err("CMD8 without CRC 0x87");
                    r1(init_done ? 8'h00 : 8'h01);
                    push(8'h00); push(8'h00); push({4'h0, arg[11:8]}); push(arg[7:0]);
                end
                55: begin
                    app = 1;
                    r1(init_done ? 8'h00 : 8'h01);
                end
                58: begin
                    r1(init_done ? 8'h00 : 8'h01);
                    push({init_done, SDHC[0] & init_done, 6'h3F});
                    push(8'h80); push(8'h00); push(8'h00);
                end
                16, 59: r1(init_done ? 8'h00 : 8'h01);
                17: begin
                    if (!init_done) err("CMD17 before initialisation");
                    byte_addr = SDHC ? arg * 512 : arg;
                    r1(8'h00);
                    for (i = 0; i < NAC; i = i + 1) push(8'hFF);
                    push(8'hFE);
                    n = $fseek(fd, byte_addr, 0);
                    n = $fread(sector, fd, 0, 512);
                    if (n != 512) err("read past the end of the image");
                    for (i = 0; i < 512; i = i + 1) push(sector[i]);
                    push(8'hFF); push(8'hFF);       // CRC (not checked)
                    reads = reads + 1;
                end
                24: begin
                    if (!init_done) err("CMD24 before initialisation");
                    waddr  = SDHC ? arg * 512 : arg;
                    r1(8'h00);
                    pstate = P_WTOKEN;
                end
                default: r1(init_done ? 8'h04 : 8'h05);
                endcase
            end
        end
    endtask
endmodule
