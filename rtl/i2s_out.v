// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// I2S master for the on-board MAX98357A amplifier (no MCLK needed).
//
// Frame: 64 BCLK periods, WS low = left, high = right, each channel a 32-bit
// slot holding a 16-bit sample MSB first (Philips format: the MSB follows
// one BCLK after the WS change; the remaining 16 bits are 0). DIN and WS
// change on the falling BCLK edge, the receiver samples on the rising one.
//
// Clocks: the FIFO and the bus side run on clk; BCLK, WS and DIN are made
// in the clk_a domain (a PLL output of its own, AUDIO_HZ), so every BCLK
// half period is exactly `div` clk_a cycles. The MAX98357A derives its
// internal clock from BCLK and crackles on any jitter, which a fractional
// divider on clk would add. Sample rate = AUDIO_HZ / (128 div); div = 0
// stops the clock. div and mono may only change while enable is 0.
//
// Clock crossing: one FIFO word at a time in a holding register (xw) with a
// toggle handshake: clk sets xw and flips xt; the clk_a side sees xt after
// a 2-FF synchroniser, takes xw (stable by then) and flips at back. At most
// one word per frame (at least 128 clk_a cycles) crosses.
//
// Samples come from a ring buffer in SDRAM (an int[] of tinyjvm.Audio):
// 2^lg words (lg 5..15) at a 32-word aligned word address {base, 5'b0}.
// Java writes the samples and then the free-running write index wi (io 13);
// this module keeps the read index ri and fetches whole 8-word groups, in
// page bursts of 8..32 words that never cross a 32-word boundary (the
// sdram_ctrl v* port, shared with video), into a 512-word FIFO in one block
// RAM (512 x 32, the block RAM rule). A word left over below a multiple of
// 8 waits for more (Audio.drain pads with silence).
//   stereo: one word = one frame, left in bits 15:0, right in 31:16
//   mono:   one word = two samples, the one in bits 15:0 first; each sample
//           goes to both channels
// That is the memory order of 16-bit little-endian PCM read as int.
// On underrun the frame is silent; ucnt counts those frames from the first
// frame with data after enable or clr (16 bits, saturating). enable = 0
// stops the clock, empties the FIFO and the ring (ri = wi) and turns the
// amplifier off (pa_en).
module i2s_out (
    input  wire        clk,
    input  wire        rst,
    input  wire        clk_a,        // audio clock (AUDIO_HZ)
    input  wire        enable,
    input  wire        mono,
    input  wire [7:0]  div,          // BCLK half period in clk_a cycles (0 = stop)
    input  wire [15:0] base,         // ring word address [20:5]
    input  wire [3:0]  lg,           // ring size 2^lg words
    input  wire [15:0] wi,           // ring write index (free running)
    output reg  [15:0] ri,           // ring read index: words fetched
    output wire [16:0] queued,       // words in the ring and the FIFO
    input  wire        clr,          // ucnt = 0, counting stops until the next data frame
    output reg  [15:0] ucnt,         // underrun frames
    // SDRAM page-burst reads (sdram_ctrl v*)
    output reg         vreq,
    output wire [20:0] vaddr,
    output reg  [8:0]  vlen,
    input  wire        vack,
    input  wire        v_valid,
    input  wire [31:0] v_data,
    output reg         bclk,
    output reg         ws,
    output reg         din,
    output wire        pa_en
);
    assign pa_en = enable;

    // ---------------- FIFO (clk) ----------------
    // Single-port block RAM (nextpnr cannot place simple-dual-port BSRAM
    // here): a write is latched and done in the next cycle; every other
    // cycle reads mem[rp] into q.
    reg [31:0] mem [0:511];
    reg [9:0]  wp, rp, wc;           // write, read, committed write pointer
    reg [31:0] q, wbuf;
    reg [8:0]  waddr, q_rp;
    reg        wpend, q_good;
    wire [9:0] level = wp - rp;      // words in the FIFO (0..512)
    wire [15:0] ravail = wi - ri;
    assign queued = {1'b0, ravail} + level;

    // ---------------- ring fetch ----------------
    wire [15:0] mask = 16'hFFFF >> (5'd16 - lg);
    wire [15:0] off  = ri & mask;    // a multiple of 8
    wire [5:0]  to32 = 6'd32 - off[4:0];
    wire [15:0] n8   = ravail & 16'hFFF8;
    wire [5:0]  blen = (n8 < to32) ? n8[5:0] : to32;
    assign vaddr = {base, 5'd0} + {5'd0, off};
    wire        wr    = vreq && v_valid && enable;
    wire [31:0] wdata = v_data;
    wire full  = level[9];
    // q holds the word at rp, read after it was written
    wire avail = q_good && q_rp == rp[8:0];

    // one address for both (otherwise yosys infers a dual-port SDPX9)
    wire [8:0]  ma = wpend ? waddr : rp[8:0];
    reg  [31:0] mq;
    // write enable through a LUT: wpend wired straight to the BSRAM
    // write-enable pins fails nextpnr's hold check (-0.12 ns)
    wire        we = wpend && !rst;
    always @(posedge clk) begin
        if (we) mem[ma] <= wbuf;
        mq <= mem[ma];
    end
    reg rd_d;                        // mq is a read of rp (not a write cycle)
    reg [8:0] q_rp_n;
    reg       q_good_n;
    always @(posedge clk) begin
        rd_d <= !wpend;
        if (rd_d) begin
            q      <= mq;
            q_rp   <= q_rp_n;
            q_good <= q_good_n;
        end
        q_rp_n   <= rp[8:0];
        q_good_n <= wc != rp;
    end

    // ---------------- handshake, clk side ----------------
    reg [31:0] xw;                   // word handed to the clk_a side
    reg        xt;                   // flips when xw holds a new word
    reg        at;                   // acknowledge toggle (clk_a domain)
    reg        at_s1, at_s2;         // at, synchronised to clk
    reg        pop;
    always @(posedge clk) begin
        at_s1 <= at;
        at_s2 <= at_s1;
    end

    always @(posedge clk) begin
        pop   <= 1'b0;
        wpend <= wr && !full;
        if (wpend) wc <= wc + 1'b1;
        if (wr && !full) begin
            wp    <= wp + 1'b1;
            wbuf  <= wdata;
            waddr <= wp[8:0];
        end
        if (pop) rp <= rp + 1'b1;
        if (vreq) begin
            if (vack) begin
                vreq <= 1'b0;
                ri   <= ri + vlen;
            end
        end else if (!enable) begin
            ri <= wi;                // empty the ring
        end else if (blen != 0 && level <= 10'd480) begin
            vreq <= 1'b1;            // vaddr follows ri, which holds still
            vlen <= {3'd0, blen};
        end
        if (rst) begin
            vreq  <= 1'b0;
            ri    <= 0;
            wp    <= 0;
            rp    <= 0;
            wc    <= 0;
            wpend <= 1'b0;
            xt    <= 1'b0;
        end else if (!enable) begin
            rp <= wp;                // flush
        end else if (at_s2 == xt && avail && !pop) begin
            xw  <= q;
            xt  <= !xt;
            pop <= 1'b1;
        end
    end

    // underrun count: clk_a flips ut for a silent frame (no data), dt for
    // a frame with data
    reg ut = 1'b0, dt = 1'b0;
    reg [2:0] ut_s = 3'd0, dt_s = 3'd0;
    reg       armed;
    always @(posedge clk) begin
        ut_s <= {ut_s[1:0], ut};
        dt_s <= {dt_s[1:0], dt};
        if (dt_s[2] != dt_s[1]) armed <= 1'b1;
        if (ut_s[2] != ut_s[1] && armed && ucnt != 16'hFFFF) ucnt <= ucnt + 1'b1;
        if (clr || !enable) armed <= 1'b0;
        if (clr) ucnt <= 0;
        if (rst) begin
            armed <= 1'b0;
            ucnt  <= 0;
        end
    end

    // ---------------- clk_a side: BCLK, WS, DIN ----------------
    reg       en_a1, en_a2, xt_a1, xt_a2;
    always @(posedge clk_a) begin
        en_a1 <= enable && !rst;
        en_a2 <= en_a1;
        xt_a1 <= xt;
        xt_a2 <= xt_a1;
    end

    reg [7:0]  cnt;                  // clk_a cycles left in this BCLK half period
    reg [5:0]  b;                    // bit of the frame on DIN now
    wire [5:0] nb = b + 1'b1;
    reg [31:0] frm;                  // {right, left} of the current frame
    reg [15:0] sh;                   // sample bits still to send
    reg [15:0] hi;                   // mono: second sample of the last word
    reg        have_hi;

    always @(posedge clk_a) begin
        if (!en_a2) begin
            cnt     <= 0;
            bclk    <= 1'b0;
            ws      <= 1'b1;
            din     <= 1'b0;
            b       <= 6'd63;        // the first falling edge starts a frame
            frm     <= 0;
            sh      <= 0;
            have_hi <= 1'b0;
            at      <= xt_a2;        // drop a word handed over before the flush
        end else if (div != 0) begin
            if (cnt > 1) cnt <= cnt - 1'b1;
            else begin
                cnt  <= div;
                bclk <= !bclk;
                if (bclk) begin      // falling edge: next bit
                    b  <= nb;
                    ws <= nb[5];
                    if (nb == 6'd0) begin
                        // load the next frame (DIN sends the right slot's last bit, 0)
                        if (mono && have_hi) begin
                            frm     <= {hi, hi};
                            have_hi <= 1'b0;
                            dt      <= !dt;
                        end else if (xt_a2 != at) begin
                            at <= xt_a2;
                            dt <= !dt;
                            if (mono) begin
                                frm     <= {xw[15:0], xw[15:0]};
                                hi      <= xw[31:16];
                                have_hi <= 1'b1;
                            end else frm <= xw;
                        end else begin
                            frm <= 0;
                            ut  <= !ut;
                        end
                    end
                    if (nb == 6'd1) begin
                        din <= frm[15];
                        sh  <= {frm[14:0], 1'b0};
                    end else if (nb == 6'd33) begin
                        din <= frm[31];
                        sh  <= {frm[30:16], 1'b0};
                    end else begin
                        din <= sh[15];
                        sh  <= {sh[14:0], 1'b0};
                    end
                end
            end
        end
    end
endmodule
