// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Build step 1: toolchain smoke test (no JVM yet).
//   - sends a banner line over the UART once per second, with a counter
//   - echoes every received byte back
//   - LED0 blinks at 1 Hz, LED1 flashes on UART RX, LED2/LED3 show the buttons
// Clock-agnostic so the same module runs under iverilog (sim/tb_smoke.v).
// LEDs are active low on the Tang Nano 20K; `led` here is active high and
// top.v inverts it.
module smoke #(
    parameter integer CLK_HZ = 54_000_000,
    parameter integer BAUD   = 115200
) (
    input  wire       clk,
    input  wire       rst,
    input  wire       uart_rx_raw,
    output wire       uart_tx,
    input  wire [1:0] btn,          // already synchronised, 1 = pressed
    output wire [5:0] led
);
    localparam integer CLKS_PER_BIT = CLK_HZ / BAUD;

    // ---------------- UART ----------------
    reg [1:0] rx_sync = 2'b11;
    always @(posedge clk) rx_sync <= {rx_sync[0], uart_rx_raw};

    wire [7:0] rx_data;
    wire       rx_valid;
    uart_rx #(.CLKS_PER_BIT(CLKS_PER_BIT)) u_rx (
        .clk(clk), .rst(rst), .rx(rx_sync[1]), .data(rx_data), .valid(rx_valid));

    reg  [7:0] tx_data;
    reg        tx_valid;
    wire       tx_ready;
    uart_tx #(.CLKS_PER_BIT(CLKS_PER_BIT)) u_tx (
        .clk(clk), .rst(rst), .data(tx_data), .valid(tx_valid),
        .ready(tx_ready), .tx(uart_tx));

    // ---------------- 1 Hz tick ----------------
    localparam integer TW = $clog2(CLK_HZ);
    reg [TW-1:0] tick_cnt;
    reg          tick;
    reg          blink;
    always @(posedge clk) begin
        tick <= 1'b0;
        if (rst) begin
            tick_cnt <= 0;
            blink    <= 1'b0;
        end else if (tick_cnt == CLK_HZ - 1) begin
            tick_cnt <= 0;
            tick     <= 1'b1;
            blink    <= ~blink;
        end else
            tick_cnt <= tick_cnt + 1'b1;
    end

    // ---------------- banner ROM ----------------
    // "TangNanoJVM smoke " + 4 hex digits of the counter + "\r\n"
    localparam integer MSG_LEN = 18;
    function [7:0] msg_char(input [4:0] i);
        case (i)
            5'd0:  msg_char = "T";  5'd1:  msg_char = "a";
            5'd2:  msg_char = "n";  5'd3:  msg_char = "g";
            5'd4:  msg_char = "N";  5'd5:  msg_char = "a";
            5'd6:  msg_char = "n";  5'd7:  msg_char = "o";
            5'd8:  msg_char = "J";  5'd9:  msg_char = "V";
            5'd10: msg_char = "M";  5'd11: msg_char = " ";
            5'd12: msg_char = "s";  5'd13: msg_char = "m";
            5'd14: msg_char = "o";  5'd15: msg_char = "k";
            5'd16: msg_char = "e";  5'd17: msg_char = " ";
            default: msg_char = "?";
        endcase
    endfunction

    function [7:0] hex(input [3:0] n);
        hex = (n < 10) ? ("0" + n) : ("A" + n - 10);
    endfunction

    // ---------------- TX sequencer ----------------
    // Banner bytes 0..MSG_LEN-1, then 4 hex digits, CR, LF.
    localparam integer SEQ_END = MSG_LEN + 6;
    reg [4:0]  seq;          // position in the line
    reg        sending;
    reg [15:0] count;
    reg        echo_pending;
    reg [7:0]  echo_byte;

    always @(posedge clk) begin
        tx_valid <= 1'b0;
        if (rst) begin
            seq          <= 0;
            sending      <= 1'b0;
            count        <= 0;
            echo_pending <= 1'b0;
        end else begin
            if (rx_valid) begin
                echo_pending <= 1'b1;
                echo_byte    <= rx_data;
            end
            if (tick && !sending) begin
                sending <= 1'b1;
                seq     <= 0;
            end
            // one byte per handshake; tx_valid is a single-cycle strobe and
            // uart_tx drops ready in the cycle after it accepts the byte
            if (tx_ready && !tx_valid) begin
                if (sending) begin
                    tx_valid <= 1'b1;
                    if (seq < MSG_LEN)            tx_data <= msg_char(seq);
                    else if (seq == MSG_LEN)      tx_data <= hex(count[15:12]);
                    else if (seq == MSG_LEN + 1)  tx_data <= hex(count[11:8]);
                    else if (seq == MSG_LEN + 2)  tx_data <= hex(count[7:4]);
                    else if (seq == MSG_LEN + 3)  tx_data <= hex(count[3:0]);
                    else if (seq == MSG_LEN + 4)  tx_data <= 8'h0D;
                    else                          tx_data <= 8'h0A;
                    if (seq == SEQ_END - 1) begin
                        sending <= 1'b0;
                        count   <= count + 1'b1;
                    end else
                        seq <= seq + 1'b1;
                end else if (echo_pending && !rx_valid) begin
                    tx_valid     <= 1'b1;
                    tx_data      <= echo_byte;
                    echo_pending <= 1'b0;
                end
            end
        end
    end

    // ---------------- LEDs ----------------
    localparam integer FLASH = CLK_HZ / 20;          // 50 ms
    reg [$clog2(FLASH+1)-1:0] rx_flash;
    always @(posedge clk)
        if (rst)                 rx_flash <= 0;
        else if (rx_valid)       rx_flash <= FLASH;
        else if (rx_flash != 0)  rx_flash <= rx_flash - 1'b1;

    assign led = {2'b00, btn[1], btn[0], rx_flash != 0, blink};
endmodule
