// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Behavioural I2C slave like a 24C02 EEPROM (simulation only): 7-bit
// address ADDR, 256 bytes, a byte pointer. Write: address byte, pointer,
// data bytes (stored at the pointer, which increments). Read: the bytes
// from the pointer on until the master NACKs. sda_low: the slave pulls SDA
// low (the bus is wired-AND with pull-ups in the testbench).
module i2c_slave_model #(
    parameter [6:0] ADDR = 7'h50
) (
    input  wire scl,
    input  wire sda,
    output reg  sda_low
);
    reg [7:0] mem [0:255];
    reg [7:0] ptr, sh;
    reg [3:0] bitn;
    reg       active, rw, first, sending;
    reg       first_data = 1'b0, ackph = 1'b0;
    integer   i;

    initial begin
        sda_low = 1'b0;
        active  = 1'b0;
        ptr     = 8'd0;
        for (i = 0; i < 256; i = i + 1) mem[i] = i[7:0] ^ 8'hA5;
    end

    // START / repeated START: SDA falls while SCL is high
    always @(negedge sda) if (scl === 1'b1) begin
        active  <= 1'b1;
        bitn    <= 4'd0;
        first   <= 1'b1;            // next byte is the address
        sending <= 1'b0;
        ackph   <= 1'b0;
        sda_low <= 1'b0;
    end

    // STOP: SDA rises while SCL is high
    always @(posedge sda) if (scl === 1'b1) begin
        active  <= 1'b0;
        sda_low <= 1'b0;
    end

    always @(posedge scl) if (active) begin
        if (bitn < 4'd8) begin
            if (!sending) sh <= {sh[6:0], sda};
            bitn <= bitn + 1'b1;
        end else begin                              // 9th clock: acknowledge
            bitn <= 4'd0;
            if (sending && sda) begin               // master NACK: done
                sending <= 1'b0;
                active  <= 1'b0;
            end
        end
    end

    always @(negedge scl) if (active) begin
        if (!sending) begin
            if (bitn == 4'd8) begin                 // 8 bits received: ACK?
                if (first) begin
                    if (sh[7:1] == ADDR) begin
                        sda_low <= 1'b1;
                        ackph   <= 1'b1;
                        rw      <= sh[0];
                    end else
                        active <= 1'b0;             // not us
                end else begin
                    sda_low <= 1'b1;
                    ackph   <= 1'b1;
                    if (first_data) ptr <= sh;      // first byte written: pointer
                    else begin
                        mem[ptr] <= sh;
                        ptr      <= ptr + 1'b1;
                    end
                end
            end else if (ackph) begin               // end of our ACK clock
                ackph   <= 1'b0;
                sda_low <= 1'b0;
                if (first) begin
                    first      <= 1'b0;
                    first_data <= 1'b1;
                    if (rw) begin                   // read: drive the first bit
                        sending <= 1'b1;
                        sh      <= mem[ptr];
                        sda_low <= !mem[ptr][7];
                        ptr     <= ptr + 1'b1;
                    end
                end else
                    first_data <= 1'b0;
            end
        end else begin                              // sending
            if (bitn == 4'd8) sda_low <= 1'b0;      // release for the master's ACK
            else if (bitn == 4'd0) begin            // ACKed: next byte
                sh      <= mem[ptr];
                sda_low <= !mem[ptr][7];
                ptr     <= ptr + 1'b1;
            end else
                sda_low <= !sh[7 - bitn];
        end
    end

endmodule
