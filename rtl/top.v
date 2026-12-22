// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// TangNanoJVM top level for the Tang Nano 20K (GW2AR-LV18QN88C8/I7).
//
// Default build: the step 2 SDRAM self-test over UART (rtl/selftest_sys.v).
// `make SMOKE=1` builds the step 1 UART/LED smoke test (rtl/smoke.v),
// `make JVM=1` the JVM system (rtl/jvm_system.v) running the ROM image
// ROM_HEX (default build/rom/rom.hex; the Makefile defines it as
// $(BUILD)/rom/rom.hex through rom_path.vh, made from PROG).
// `make JVM=1 FLASH=1` reads the image from the SPI flash at 0x100000
// instead (written by `make flash-image`), so the bitstream does not
// depend on the program.
// LEDs in the JVM build: 0 classes loaded, 1 running, 2 halted,
// 3 halted with a panic, 5 SDRAM calibration failed.
//
// Host link: the onboard BL616 USB-UART bridge, 8N1 at BAUD.
`ifndef BAUD
`define BAUD 115200
`endif
`ifndef ROM_HEX
`define ROM_HEX "build/rom/rom.hex"
`endif

module top (
    input  wire        clk_27m,
    input  wire        uart_rx,
    output wire        uart_tx,
    output wire [5:0]  led,          // active low
    input  wire        btn_s1,       // pin 88
    input  wire        btn_s2,       // pin 87

    // microSD slot in SPI mode (raw SPI master from step 3 on)
    output wire        sd_sclk,
    output wire        sd_mosi,
    input  wire        sd_miso,
    output wire        sd_cs_n,

    // on-board SPI flash (bitstream; boot image with FLASH)
    output wire        flash_cs_n,   // pin 60
    output wire        flash_sclk,   // pin 59
    output wire        flash_mosi,   // pin 61
    input  wire        flash_miso,   // pin 62

    // on-board MAX98357A I2S amplifier
    output wire        i2s_bclk,     // pin 56
    output wire        i2s_ws,       // pin 55
    output wire        i2s_din,      // pin 54
    output wire        i2s_pa_en,    // pin 51

    // header GPIO 0-15 (pins 73 74 75 77 27 28 25 26 29 30 31 76 42 41 48 49;
    // pull-ups in the .cst; Arduino pins 8-23)
    inout  wire [15:0] gpio,
`ifdef HDMI
    // HDMI socket (JVM=1 HDMI=1): DVI 640 x 480
    output wire        tmds_clk_p,
    output wire        tmds_clk_n,
    output wire [2:0]  tmds_d_p,
    output wire [2:0]  tmds_d_n,
`endif

    // Embedded SDRAM - these exact port names are what nextpnr's Gowin
    // backend binds to the in-package SDRAM; they are not in the .cst file.
    output wire        O_sdram_clk,
    output wire        O_sdram_cke,
    output wire        O_sdram_cs_n,
    output wire        O_sdram_cas_n,
    output wire        O_sdram_ras_n,
    output wire        O_sdram_wen_n,
    output wire [3:0]  O_sdram_dqm,
    output wire [10:0] O_sdram_addr,
    output wire [1:0]  O_sdram_ba,
    inout  wire [31:0] IO_sdram_dq
);
    localparam integer CLK_HZ = 54_000_000;

    wire clk, clk_p, lock;
    pll u_pll (.clkin(clk_27m), .clkout(clk), .clkoutp(clk_p), .lock(lock));

    // Reset held until the PLL has locked
    reg [3:0] rst_sr = 4'hF;
    always @(posedge clk or negedge lock)
        if (!lock) rst_sr <= 4'hF;
        else       rst_sr <= {rst_sr[2:0], 1'b0};
    wire rst = rst_sr[3];

    // Button synchronisers (the Tang Nano 20K buttons read 1 when pressed)
    reg [1:0] b0, b1;
    always @(posedge clk) begin
        b0 <= {b0[0], btn_s1};
        b1 <= {b1[0], btn_s2};
    end

    assign O_sdram_clk  = clk_p;
    assign O_sdram_cke  = 1'b1;
    assign O_sdram_cs_n = 1'b0;

    wire [5:0] led_on;

`ifdef SMOKE
    smoke #(.CLK_HZ(CLK_HZ), .BAUD(`BAUD)) u_smoke (
        .clk(clk), .rst(rst),
        .uart_rx_raw(uart_rx), .uart_tx(uart_tx),
        .btn({b1[1], b0[1]}),
        .led(led_on));

    assign O_sdram_ras_n = 1'b1;
    assign O_sdram_cas_n = 1'b1;
    assign O_sdram_wen_n = 1'b1;
    assign O_sdram_dqm   = 4'hF;
    assign O_sdram_addr  = 11'd0;
    assign O_sdram_ba    = 2'd0;
    assign IO_sdram_dq   = 32'bz;
`elsif ROMDUMP
    rom_dump #(.CLK_HZ(CLK_HZ), .BAUD(`BAUD), .ROM_FILE(`ROM_HEX),
               .ROM_BYTES(73728), .DUMP_BYTES(73728)) u_dump (   // the JVM's ROM size
        .clk(clk), .rst(rst), .uart_tx(uart_tx));

    assign led_on = 6'b000001;
    assign O_sdram_ras_n = 1'b1;
    assign O_sdram_cas_n = 1'b1;
    assign O_sdram_wen_n = 1'b1;
    assign O_sdram_dqm   = 4'hF;
    assign O_sdram_addr  = 11'd0;
    assign O_sdram_ba    = 2'd0;
    assign IO_sdram_dq   = 32'bz;
`elsif JVM
    wire       j_loaded, j_running, j_halted, j_cal_fail, j_user_en;
    wire [5:0] j_user_led;
    wire [3:0] j_code;
    wire [15:0] gpio_o, gpio_oe;
    reg  [15:0] gpio_s0, gpio_s1;

    reg [1:0] rx_s = 2'b11;                // serial input synchroniser
    always @(posedge clk) rx_s <= {rx_s[0], uart_rx};

`ifdef FLASH
    localparam integer ROM_FLASH = 1;                 // boot image from the SPI flash
`else
    localparam integer ROM_FLASH = 0;
`endif
    wire       clk_pix, pix_lock;
    wire [9:0] tm_r, tm_g, tm_b;
`ifdef HDMI
    localparam integer VIDEO = 1;
    localparam [23:0]  HEAP_END = 24'h600000;      // frame buffers above
    localparam integer AUDIO = 0;                  // no room for the I2S engine next to video
    localparam integer SDRAM_CAL = 1;              // (0 saves room but fails on the board)
    localparam integer LED_PWM = 0;                // LEDs on / off only
    reg [3:0] rst_pix_sr = 4'hF;
    always @(posedge clk_pix or negedge pix_lock)
        if (!pix_lock) rst_pix_sr <= 4'hF;
        else           rst_pix_sr <= {rst_pix_sr[2:0], 1'b0};
    hdmi_phy u_hdmi (
        .clk_27m(clk_27m), .clk_pix(clk_pix), .lock(pix_lock), .rst(rst_pix_sr[3]),
        .tmds_r(tm_r), .tmds_g(tm_g), .tmds_b(tm_b),
        .tmds_clk_p(tmds_clk_p), .tmds_clk_n(tmds_clk_n), .tmds_d_p(tmds_d_p), .tmds_d_n(tmds_d_n));
`else
    localparam integer VIDEO = 0;
    localparam [23:0]  HEAP_END = 24'h7FFFF8;
    localparam integer AUDIO = 1;
    localparam integer LED_PWM = 1;
`ifdef SDRAM_NOCAL
    localparam integer SDRAM_CAL = 0;
`else
    localparam integer SDRAM_CAL = 1;
`endif
    assign clk_pix = 1'b0;
    wire [3:0] rst_pix_sr = 4'hF;
`endif
`ifdef HDMI
    wire clk_audio = 1'b0;                         // both rPLLs are taken by the JVM and video
`else
    wire clk_audio;
    pll_audio u_pll_audio (.clkin(clk_27m), .clkout(clk_audio), .lock());
`endif
    jvm_system #(.CLK_HZ(CLK_HZ), .CLKS_PER_BIT(CLK_HZ / `BAUD), .ROM_FILE(`ROM_HEX),
                 .ROM_FLASH(ROM_FLASH), .VIDEO(VIDEO), .AUDIO(AUDIO), .SDRAM_CAL(SDRAM_CAL), .LED_PWM(LED_PWM), .HEAP_END(HEAP_END)) u_jvm (
        .clk(clk), .rst(rst), .clk_audio(clk_audio), .uart_tx(uart_tx), .uart_rx(rx_s[1]),
        .sd_ras_n(O_sdram_ras_n), .sd_cas_n(O_sdram_cas_n), .sd_we_n(O_sdram_wen_n),
        .sd_addr(O_sdram_addr), .sd_ba(O_sdram_ba), .sd_dqm(O_sdram_dqm),
        .sd_dq(IO_sdram_dq),
        .spi_sclk(sd_sclk), .spi_mosi(sd_mosi), .spi_miso(sd_miso), .spi_cs_n(sd_cs_n),
        .con_valid(), .con_byte(), .loaded(j_loaded), .running(j_running),
        .halted(j_halted), .code(j_code), .cal_fail(j_cal_fail),
        .user_led(j_user_led), .user_led_en(j_user_en), .btn({b1[1], b0[1]}),
        .i2s_bclk(i2s_bclk), .i2s_ws(i2s_ws), .i2s_din(i2s_din), .i2s_pa_en(i2s_pa_en),
        .flash_cs_n(flash_cs_n), .flash_sclk(flash_sclk), .flash_mosi(flash_mosi),
        .flash_miso(flash_miso),
        .gpio_o(gpio_o), .gpio_oe(gpio_oe), .gpio_i(gpio_s1), .gpio_raw(gpio),
        .clk_pix(clk_pix), .rst_pix(rst_pix_sr[3]), .tmds_r(tm_r), .tmds_g(tm_g), .tmds_b(tm_b));

    // GPIO: tristate drivers, input synchroniser
    always @(posedge clk) begin
        gpio_s0 <= gpio;
        gpio_s1 <= gpio_s0;
    end
    genvar gi;
    generate
        for (gi = 0; gi < 16; gi = gi + 1) begin : g_gpio
            assign gpio[gi] = gpio_oe[gi] ? gpio_o[gi] : 1'bz;
        end
    endgenerate

    // status display until the program writes the LEDs (io 8)
    assign led_on = j_user_en ? j_user_led
                  : {j_cal_fail, 1'b0, j_halted && j_code != 0, j_halted, j_running, j_loaded};
`else
    selftest_sys #(.CLK_HZ(CLK_HZ), .BAUD(`BAUD)) u_sys (
        .clk(clk), .rst(rst), .uart_tx(uart_tx), .led(led_on),
        .sd_ras_n(O_sdram_ras_n), .sd_cas_n(O_sdram_cas_n), .sd_we_n(O_sdram_wen_n),
        .sd_addr(O_sdram_addr), .sd_ba(O_sdram_ba), .sd_dqm(O_sdram_dqm),
        .sd_dq(IO_sdram_dq));
`endif

    assign led = ~led_on;

`ifndef JVM
    // SD card idle: deselected, clock low, MOSI high
    assign sd_sclk = 1'b0;
    assign sd_mosi = 1'b1;
    assign sd_cs_n = 1'b1;
    // flash deselected
    assign flash_cs_n = 1'b1;
    assign flash_sclk = 1'b0;
    assign flash_mosi = 1'b1;
    // amplifier off
    assign i2s_bclk  = 1'b0;
    assign i2s_ws    = 1'b0;
    assign i2s_din   = 1'b0;
    assign i2s_pa_en = 1'b0;
    assign gpio      = 16'bz;
`endif
endmodule
