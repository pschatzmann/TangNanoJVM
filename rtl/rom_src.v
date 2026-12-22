// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// PROGMEM equivalent: a BSRAM initialised in the bitstream, streamed out as
// bytes. tools/make_rom.py --words writes ROM_FILE (32-bit words, used by the
// testbenches) and ROM_FILE.b0, .b1, ... (512 words each), one per block here.
//
// Why 512 x 32 blocks: on the GW2AR-18 the open-source flow leaves the BSRAM
// address pins AD[3:0] without effect (seen on hardware with
// `make ROMDUMP=1`: a byte-wide ROM returned the byte at 2k for 2k+1, a
// 1-bit-wide one repeated every 16th bit). Those pins only carry address
// bits in the 1..18-bit modes; a 512 x 32 memory maps to the 36-bit mode,
// which addresses with AD[13:5].
//
// Stream: first-word-fall-through valid/ready, one byte per cycle. `data`
// is the byte at `ptr` while `valid`; it advances on valid && ready.
// `seek` with seek_addr restarts the stream; the byte is valid three cycles
// later. valid drops at the end of the ROM; the image format itself
// ([u32 len][class]... [u32 0], tools/pack_classes.py) tells the class
// loader where the content ends.
//
// Timing: the block outputs pass a two-stage registered mux (groups of 8
// blocks, then the groups) into an 8-byte prefetch FIFO, so the wide read
// mux of a 36-block ROM is not one long path. Reads are issued only while
// the FIFO has room for everything in flight. The blocks are addressed with
// the next value of ra (they register the address themselves), so their
// output is the word at ra; a flip-flop wired straight to the address pins
// fails nextpnr's hold check (-0.12 ns).
module rom_src #(
    parameter integer ROM_BYTES = 32768,
    parameter         ROM_FILE  = ""
) (
    input  wire                          clk,
    input  wire                          rst,
    input  wire                          seek,
    input  wire [$clog2(ROM_BYTES)-1:0]  seek_addr,
    output wire [7:0]                    data,
    output wire                          valid,
    input  wire                          ready,
    output reg  [$clog2(ROM_BYTES):0]    ptr        // address of `data`
);
    localparam integer AW = $clog2(ROM_BYTES);
    localparam integer NB = (ROM_BYTES + 2047) / 2048;   // 2 KB blocks
    localparam integer NG = (NB + 7) / 8;                // groups of 8 blocks

    reg  [AW:0] ra;                        // next byte address to read
    reg         s1_v, s2_v;                // pipeline stages: group, word
    reg  [AW:0] s1_a, s2_a;
    reg  [7:0]  fifo [0:7];
    reg  [2:0]  wp, rp;
    reg  [3:0]  count;

    wire        pop   = valid && ready;
    wire [3:0]  busy  = count + s1_v + s2_v;
    wire        issue = !seek && ra < ROM_BYTES && busy < 4'd7;
    wire [AW:0] ra_n  = rst ? {(AW+1){1'b0}} : seek ? {1'b0, seek_addr} : ra + issue;

    wire [31:0] q [0:NG*8-1];
    genvar g;
    generate for (g = 0; g < NG * 8; g = g + 1) begin : g_blk
        if (g < NB) begin : g_mem
            localparam [7:0] C = (g < 10) ? "0" + g : "a" + g - 10;
            reg [31:0] m [0:511];
            reg [31:0] r;
            // no file: the module is only being parsed (yosys reads every
            // module with its default parameters first)
            if (ROM_FILE != "") begin : g_init
                initial $readmemh({ROM_FILE, ".b", C}, m);
            end
            always @(posedge clk) r <= m[ra_n[10:2]];
            assign q[g] = r;
        end else begin : g_none
            assign q[g] = 32'd0;
        end
    end endgenerate

    // stage 1: one word per group of 8 blocks
    reg  [31:0] gw [0:NG-1];
    wire [AW+15:0] rax = ra, s1x = s1_a;    // zero-extended (small ROMs)
    wire [2:0]  bsel = rax[13:11];
    generate for (g = 0; g < NG; g = g + 1) begin : g_grp
        always @(posedge clk) gw[g] <= q[g * 8 + bsel];
    end endgenerate

    // stage 2: the group
    reg  [31:0] word;
    wire [AW+15:0] gsel = s1x >> 14;
    always @(posedge clk) word <= gw[gsel];

    assign data  = fifo[rp];
    assign valid = count != 0;

    always @(posedge clk) begin
        ra <= ra_n;
        if (rst || seek) begin
            ptr   <= rst ? {(AW+1){1'b0}} : {1'b0, seek_addr};
            s1_v  <= 1'b0;
            s2_v  <= 1'b0;
            wp    <= 3'd0;
            rp    <= 3'd0;
            count <= 4'd0;
        end else begin
            s1_v <= issue;
            s1_a <= ra;
            s2_v <= s1_v;
            s2_a <= s1_a;
            if (s2_v) begin
                fifo[wp] <= word[8 * s2_a[1:0] +: 8];
                wp       <= wp + 1'b1;
            end
            if (pop) begin
                rp  <= rp + 1'b1;
                ptr <= ptr + 1'b1;
            end
            count <= count + s2_v - pop;
        end
    end
endmodule
