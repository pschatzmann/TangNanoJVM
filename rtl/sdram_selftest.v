// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Build step 2: SDRAM self-test over UART (no JVM yet).
// After calibration it prints
//     SDRAM cal bits=FFFFFFFF sel=xxxxxxxxxxxxxxxx
// then loops forever: writes a pattern to WORDS words through a data port of
// mem_bridge, reads them back through the code port (line cache), and prints
//     pass 0001 ok   t=wwwwwwww/rrrrrrrr        (write/read cycles)
// or, for the first mismatch of a pass,
//     pass 0001 FAIL a=00012345 r=DEADBEEF e=CAFEBABE
// The pattern changes every pass (seed), so stale data is caught.
module sdram_selftest #(
    parameter integer CLK_HZ = 54_000_000,
    parameter integer BAUD   = 115200,
    parameter integer WORDS  = 1 << 21
) (
    input  wire        clk,
    input  wire        rst,
    output wire        uart_tx,

    input  wire        cal_ready,
    input  wire        cal_fail,
    input  wire [31:0] cal_bit_ok,
    input  wire [63:0] cal_sel,

    // one data port of mem_bridge
    output reg         d_req,
    output reg         d_we,
    output reg  [20:0] d_addr,
    output reg  [31:0] d_wdata,
    input  wire        d_ack,

    // code port of mem_bridge
    output reg         i_req,
    output reg  [20:0] i_addr,
    input  wire        i_ack,
    input  wire [31:0] i_rdata,

    output reg         st_busy,
    output reg         st_error
);
    // ---------------- UART ----------------
    reg  [7:0] tx_data;
    reg        tx_valid;
    wire       tx_ready;
    uart_tx #(.CLKS_PER_BIT(CLK_HZ / BAUD)) u_tx (
        .clk(clk), .rst(rst), .data(tx_data), .valid(tx_valid),
        .ready(tx_ready), .tx(uart_tx));

    // ---------------- message formatter ----------------
    // Templates are plain ASCII with placeholders (all codes < 8'h80, since
    // iverilog mangles string literals holding bytes >= 8'h80):
    //   \001..\004  8 hex digits of v0..v3
    //   \005        4 hex digits of v0[15:0]
    //   end of message = past the template length
    localparam [1:0] M_CAL = 2'd0, M_OK = 2'd1, M_FAIL = 2'd2;
    reg  [1:0]  msg;
    reg  [5:0]  mpos;
    reg  [2:0]  dig;                   // digit within a placeholder
    reg         msending;
    reg  [31:0] v0, v1, v2, v3;

    // length of a right-aligned string literal in a 64-byte register
    function integer len(input [8*64-1:0] str);
        integer k;
        begin
            len = 0;
            for (k = 0; k < 64; k = k + 1)
                if (str[8*k +: 8] != 8'h00) len = k + 1;
        end
    endfunction

    localparam [8*64-1:0] S_CAL  = "SDRAM cal bits=\002 sel=\003\004\015\012";
    localparam [8*64-1:0] S_OK   = "pass \005 ok   t=\002/\003\015\012";
    localparam [8*64-1:0] S_FAIL = "pass \005 FAIL a=\002 r=\003 e=\004\015\012";
    localparam integer L_CAL  = len(S_CAL);
    localparam integer L_OK   = len(S_OK);
    localparam integer L_FAIL = len(S_FAIL);

    function [7:0] tpl(input [1:0] m, input [5:0] i);
        case (m)
        M_CAL:   tpl = (i < L_CAL)  ? S_CAL [8*(L_CAL  - 1 - i) +: 8] : 8'h00;
        M_OK:    tpl = (i < L_OK)   ? S_OK  [8*(L_OK   - 1 - i) +: 8] : 8'h00;
        default: tpl = (i < L_FAIL) ? S_FAIL[8*(L_FAIL - 1 - i) +: 8] : 8'h00;
        endcase
    endfunction

    function [7:0] hex(input [3:0] n);
        hex = (n < 10) ? ("0" + n) : ("A" + n - 10);
    endfunction

    wire [7:0]  tc     = tpl(msg, mpos);
    wire        is_ph  = tc >= 8'd1 && tc <= 8'd5;
    wire        short  = tc == 8'd5;
    wire [31:0] word   = (tc == 8'd2) ? v1 : (tc == 8'd3) ? v2 : (tc == 8'd4) ? v3 : v0;
    wire [2:0]  d      = short ? dig + 3'd4 : dig;
    wire [3:0]  nib    = word[4 * (7 - d) +: 4];
    wire        last_d = short ? dig == 3'd3 : dig == 3'd7;

    always @(posedge clk) begin
        tx_valid <= 1'b0;
        if (rst) begin
            mpos <= 0;
            dig  <= 0;
        end else if (msending && tx_ready && !tx_valid) begin
            if (tc == 8'h00)
                mpos <= 0;
            else begin
                tx_valid <= 1'b1;
                if (is_ph) begin
                    tx_data <= hex(nib);
                    dig     <= last_d ? 3'd0 : dig + 3'd1;
                    if (last_d) mpos <= mpos + 1'b1;
                end else begin
                    tx_data <= tc;
                    mpos    <= mpos + 1'b1;
                end
            end
        end
    end
    wire msg_done = msending && tx_ready && !tx_valid && tc == 8'h00;

    // ---------------- test sequencer ----------------
    localparam [2:0] T_WAITCAL = 3'd0, T_MSG = 3'd1, T_WRITE = 3'd2,
                     T_READ = 3'd3, T_REPORT = 3'd4;
    reg [2:0]  tstate, after_msg;
    reg [20:0] n;
    reg [15:0] pass;
    reg [31:0] seed;
    reg [31:0] cyc, t_wr;
    reg        failed;

    function [31:0] pattern(input [20:0] a, input [31:0] s);
        pattern = {~a[10:0], a} ^ s;
    endfunction

    always @(posedge clk) begin
        if (rst) begin
            tstate   <= T_WAITCAL;
            msending <= 1'b0;
            d_req    <= 1'b0;
            i_req    <= 1'b0;
            pass     <= 0;
            seed     <= 32'h0000_0000;
            st_busy  <= 1'b0;
            st_error <= 1'b0;
        end else begin
            cyc <= cyc + 1'b1;
            case (tstate)
            T_WAITCAL:
                if (cal_ready) begin
                    msg       <= M_CAL;
                    v1        <= cal_bit_ok;
                    v2        <= cal_sel[63:32];
                    v3        <= cal_sel[31:0];
                    msending  <= 1'b1;
                    st_error  <= cal_fail;
                    tstate    <= T_MSG;
                    after_msg <= T_WRITE;
                    n         <= 0;
                    cyc       <= 0;
                end
            T_MSG:
                if (msg_done) begin
                    msending <= 1'b0;
                    tstate   <= after_msg;
                    n        <= 0;
                    cyc      <= 0;
                    failed   <= 1'b0;
                    st_busy  <= 1'b1;
                end
            T_WRITE: begin
                d_req   <= 1'b1;
                d_we    <= 1'b1;
                d_addr  <= n;
                d_wdata <= pattern(n, seed);
                if (d_ack) begin
                    d_req <= 1'b0;
                    if (n == WORDS - 1) begin
                        n      <= 0;
                        t_wr   <= cyc;
                        cyc    <= 0;
                        tstate <= T_READ;
                    end else
                        n <= n + 1'b1;
                end
            end
            T_READ: begin
                i_req  <= 1'b1;
                i_addr <= n;
                if (i_ack) begin
                    i_req <= 1'b0;
                    if (i_rdata !== pattern(n, seed) && !failed) begin
                        failed <= 1'b1;
                        v1     <= n;
                        v2     <= i_rdata;
                        v3     <= pattern(n, seed);
                    end
                    if (n == WORDS - 1) tstate <= T_REPORT;
                    else n <= n + 1'b1;
                end
            end
            T_REPORT: begin
                pass      <= pass + 1'b1;
                v0        <= {16'd0, pass + 16'd1};
                msg       <= failed ? M_FAIL : M_OK;
                if (!failed) begin
                    v1 <= t_wr;
                    v2 <= cyc;
                end
                if (failed) st_error <= 1'b1;
                st_busy   <= 1'b0;
                msending  <= 1'b1;
                tstate    <= T_MSG;
                after_msg <= T_WRITE;
                // next pass: rotate and invert the seed
                seed      <= ~{seed[26:0], seed[31:27]} ^ {16'd0, pass};
            end
            default: tstate <= T_WAITCAL;
            endcase
        end
    end
endmodule
