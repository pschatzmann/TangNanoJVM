// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Video scanout: 640 x 480 RGB565 frame buffer in SDRAM to hdmi_out.
//
// Frame buffer: line L at word address base + L * 512 (2 KB stride), two
// pixels per word, the left one in bits 15:0. With the word address
// mapping {row, bank, column} a line is 256 words in one bank row and 64
// in the next bank of the same row: two page-burst reads.
//
// 54 MHz side (clk): at the start of the horizontal blanking of line y the
// pixel side flushes its FIFO and sends a toggle. Then this side feeds line
// y + 1 from one line buffer into the FIFO and fetches line y + 2 from SDRAM
// into the other (ping-pong, single-port 512 x 32 BSRAMs: the BSRAM rule).
// The front buffer address is taken before line 0 of each frame is
// fetched, so swapping it (present) never tears.
//
// Pixel side (clk_pix): pops one FIFO word per two pixels, expands RGB565,
// overlays a 16 x 16 arrow cursor at (cur_x, cur_y) and drives hdmi_out.
// The cursor position crosses over once per frame, during the vertical
// blanking. The 16-word FIFO lives in registers with Gray-coded pointers.
module video (
    input  wire        clk,
    input  wire        rst,
    input  wire        clk_pix,
    input  wire        rst_pix,
    // control (clk domain)
    input  wire        en,                // 0: black screen, no SDRAM traffic
    input  wire [20:0] base,              // front buffer, word address
    input  wire        cur_en,
    input  wire [11:0] cur_x,
    input  wire [11:0] cur_y,
    output reg  [15:0] frames,            // frames started (vsync count)
    // SDRAM page-burst port
    output reg         vreq,
    output reg  [20:0] vaddr,
    output reg  [8:0]  vlen,
    input  wire        vack,
    input  wire        v_valid,
    input  wire [31:0] v_data,
    // TMDS words (clk_pix domain)
    output wire [9:0]  tmds_r,
    output wire [9:0]  tmds_g,
    output wire [9:0]  tmds_b
);
    reg  [4:0]  wp, wg;                   // FIFO write pointer (clk), binary and Gray
    reg  [11:0] cur_xs, cur_ys;           // cursor snapshot (clk)
    reg         cur_es;

    // ================= clk_pix side =================
    wire [9:0] x, y;
    wire       active;
    reg  [23:0] rgb;

    hdmi_out #(.LAT(1)) u_out (
        .clk(clk_pix), .rst(rst_pix), .x(x), .y(y), .active(active), .frame(), .vblank(),
        .rgb(rgb), .tmds_r(tmds_r), .tmds_g(tmds_g), .tmds_b(tmds_b));

    function [4:0] g2b(input [4:0] g);
        g2b = {g[4], g[4]^g[3], g[4]^g[3]^g[2], g[4]^g[3]^g[2]^g[1], g[4]^g[3]^g[2]^g[1]^g[0]};
    endfunction

    // FIFO storage (written in clk, read in clk_pix)
    reg  [31:0] fifo [0:15];
    reg  [4:0]  rp, rp_g;                 // read pointer, binary and Gray
    reg  [4:0]  wg_s0, wg_s1;             // write pointer (Gray) synchronised
    reg         ln_tog;                   // toggles at each line's blanking
    reg  [9:0]  ln_y;                     // line that just ended (stable)
    reg         en_p0, en_p1;
    always @(posedge clk_pix) begin
        wg_s0 <= wg;
        wg_s1 <= wg_s0;
        en_p0 <= en;
        en_p1 <= en_p0;
    end
    wire        empty = rp_g == wg_s1;
    wire [31:0] word  = fifo[rp[3:0]];
    wire [15:0] px    = x[0] ? word[31:16] : word[15:0];

    // cursor: 16 x 16 arrow, 2 bits per pixel (0 clear, 1 black, 2 white)
    function [1:0] arrow(input [3:0] cx, input [3:0] cy);
        reg [31:0] r;
        begin
            case (cy)
            4'd0:  r = 32'b01000000000000000000000000000000;
            4'd1:  r = 32'b01010000000000000000000000000000;
            4'd2:  r = 32'b01100100000000000000000000000000;
            4'd3:  r = 32'b01101001000000000000000000000000;
            4'd4:  r = 32'b01101010010000000000000000000000;
            4'd5:  r = 32'b01101010100100000000000000000000;
            4'd6:  r = 32'b01101010101001000000000000000000;
            4'd7:  r = 32'b01101010101010010000000000000000;
            4'd8:  r = 32'b01101010101010100100000000000000;
            4'd9:  r = 32'b01101010101010101001000000000000;
            4'd10: r = 32'b01101010100101010101010000000000;
            4'd11: r = 32'b01101001100100000000000000000000;
            4'd12: r = 32'b01100100011001000000000000000000;
            4'd13: r = 32'b01010000011001000000000000000000;
            4'd14: r = 32'b01000000000110010000000000000000;
            default: r = 32'b00000000000101000000000000000000;
            endcase
            arrow = r[31 - 2 * cx -: 2];
        end
    endfunction
    reg  [11:0] cx_p, cy_p;               // cursor position for this frame
    reg         ce_p;
    wire [11:0] dxc = {2'b00, x} - cx_p;
    wire [11:0] dyc = {2'b00, y} - cy_p;
    wire        in_cur = ce_p && dxc < 16 && dyc < 16;
    wire [1:0]  cur = in_cur ? arrow(dxc[3:0], dyc[3:0]) : 2'd0;

    always @(posedge clk_pix) begin
        if (rst_pix) begin
            rp     <= 5'd0;
            rp_g   <= 5'd0;
            ln_tog <= 1'b0;
            rgb    <= 24'd0;
            ce_p   <= 1'b0;
            cx_p   <= 12'd0;
            cy_p   <= 12'd0;
        end else begin
            if (active) begin
                if (cur == 2'd2)      rgb <= 24'hFFFFFF;
                else if (cur == 2'd1) rgb <= 24'h000000;
                else if (!en_p1 || empty) rgb <= 24'h000000;
                else rgb <= {px[15:11], px[15:13], px[10:5], px[10:9], px[4:0], px[4:2]};
                if (x[0] && !empty) begin
                    rp   <= rp + 1'b1;
                    rp_g <= (rp + 1'b1) ^ ((rp + 1'b1) >> 1);
                end
            end else
                rgb <= 24'h000000;
            if (x == 10'd640) begin       // blanking: drop what is left, then signal
                rp     <= g2b(wg_s1);
                rp_g   <= wg_s1;
            end
            if (x == 10'd642) begin
                ln_tog <= !ln_tog;
                ln_y   <= y;
            end
            if (y == 10'd500 && x == 10'd0) begin   // cursor snapshot is stable now
                cx_p <= cur_xs;
                cy_p <= cur_ys;
                ce_p <= cur_es;
            end
        end
    end

    // ================= clk side =================
    reg  [4:0]  rg_s0, rg_s1;
    reg  [2:0]  lt_s;                     // line toggle synchroniser
    always @(posedge clk) begin
        rg_s0 <= rp_g;
        rg_s1 <= rg_s0;
        lt_s  <= {lt_s[1:0], ln_tog};
    end
    wire        line_ev = lt_s[2] != lt_s[1];
    wire [4:0]  rpb  = g2b(rg_s1);
    wire        full = (wp - rpb) >= 5'd16;

    // cursor snapshot: taken at the line event of line 490 (vertical
    // blanking), read by the pixel side at line 500

    // line buffers
    reg  [8:0]  fidx;                     // feed: next word of the shown line
    reg         feeding, fpar, rd_pend;
    reg  [8:0]  widx;                     // fetch: next word to store
    reg         fetching, wpar, seg2;
    reg  [20:0] fbase;                    // front buffer of this frame
    reg  [9:0]  fline;                    // line being fetched

    wire [9:0]  d_line = ln_y == 10'd524 ? 10'd0 : ln_y + 1'b1;
    wire [9:0]  f_line = ln_y == 10'd523 ? 10'd0 : ln_y == 10'd524 ? 10'd1 : ln_y + 2'd2;

    // BSRAM ports (through logic: the hold rule)
    wire        we_a = fetching && v_valid && !wpar;
    wire        we_b = fetching && v_valid &&  wpar;
    wire [8:0]  ad_a0 = fetching && !wpar ? widx : fidx;
    wire [8:0]  ad_b0 = fetching &&  wpar ? widx : fidx;
    // one more LUT level: the mux alone was too fast for the BSRAM address
    // hold time in some placements (nextpnr hold error, -0.12 ns)
    wire [8:0]  ad_a, ad_b;
`ifdef SYNTHESIS
    genvar gi;
    generate for (gi = 0; gi < 9; gi = gi + 1) begin : g_adbuf
        LUT1 #(.INIT(2'b10)) u_ba (.I0(ad_a0[gi]), .F(ad_a[gi]));
        LUT1 #(.INIT(2'b10)) u_bb (.I0(ad_b0[gi]), .F(ad_b[gi]));
    end endgenerate
`else
    assign ad_a = ad_a0;
    assign ad_b = ad_b0;
`endif
    reg  [31:0] buf_a [0:511];
    reg  [31:0] buf_b [0:511];
    reg  [31:0] qa, qb;
    always @(posedge clk) begin
        if (we_a) buf_a[ad_a] <= v_data;
        qa <= buf_a[ad_a];
    end
    always @(posedge clk) begin
        if (we_b) buf_b[ad_b] <= v_data;
        qb <= buf_b[ad_b];
    end

    always @(posedge clk) begin
        if (rst) begin
            wp       <= 5'd0;
            wg       <= 5'd0;
            feeding  <= 1'b0;
            fetching <= 1'b0;
            rd_pend  <= 1'b0;
            vreq     <= 1'b0;
            frames   <= 16'd0;
            fbase    <= 21'd0;
            cur_es   <= 1'b0;
        end else begin
            // ---- feed the FIFO from the line buffer of the shown line
            rd_pend <= 1'b0;
            if (rd_pend) begin
                fifo[wp[3:0]] <= fpar ? qb : qa;
                wp   <= wp + 1'b1;
                wg   <= (wp + 1'b1) ^ ((wp + 1'b1) >> 1);
                fidx <= fidx + 1'b1;
                if (fidx == 9'd319) feeding <= 1'b0;
            end else if (feeding && !full)
                rd_pend <= 1'b1;          // address fidx is on the port now
            // ---- line event
            if (line_ev) begin
                feeding <= en && d_line < 10'd480;
                fpar    <= d_line[0];
                fidx    <= 9'd0;
                rd_pend <= 1'b0;
                if (d_line == 10'd0) frames <= frames + 1'b1;
                if (f_line == 10'd0) fbase <= base;     // the buffer of the next frame
                if (ln_y == 10'd490) begin
                    cur_xs <= cur_x;
                    cur_ys <= cur_y;
                    cur_es <= cur_en;
                end
                if (en && f_line < 10'd480) begin
                    fetching <= 1'b1;
                    wpar     <= f_line[0];
                    widx     <= 9'd0;
                    seg2     <= 1'b0;
                    fline    <= f_line;
                    vreq     <= 1'b1;
                    vaddr    <= (f_line == 10'd0 ? base : fbase) + {f_line, 9'd0};
                    vlen     <= 9'd256;
                end
            end
            // ---- fetch: two page bursts per line
            if (fetching) begin
                if (v_valid) widx <= widx + 1'b1;
                if (vack) begin
                    if (!seg2) begin
                        seg2  <= 1'b1;
                        vaddr <= vaddr + 21'd256;
                        vlen  <= 9'd64;
                    end else begin
                        vreq     <= 1'b0;
                        fetching <= 1'b0;
                    end
                end
            end
        end
    end
endmodule
