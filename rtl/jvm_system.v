// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// JVM system: SDRAM controller and bridge, boot ROM, class loader, core
// and console.
//
// Sequence after reset: SDRAM init and calibration, the class loader
// streams the ROM image (tools/pack_classes.py; class 0 = tinyjvm/Rt, then
// the program; from block RAM, or from the SPI flash with ROM_FLASH) into
// the class area, then the core calls Rt.start, which
// runs the static initialisers and main.
//
// mem_bridge data ports: 0 class loader, 1 byte_src_mux reader, 2 core
// data; the code port belongs to the core.
module jvm_system #(
    parameter integer CLK_HZ       = 54_000_000,
    parameter integer CLKS_PER_BIT = 469,
    parameter integer ROM_BYTES    = 73728,            // 36 blocks of 2 KB at most
    parameter         ROM_FILE     = "",
    parameter integer STACK_WORDS  = 65536,            // thread stacks (Rt): slots in SDRAM (256 KB)
    parameter integer CACHE_WORDS  = 4096,             // their BSRAM cache: 2 BSRAM per 1K slots
    parameter [23:0]  HEAP_END     = 24'h7FFFF8,     // end of the heap (the GC collects below it)
    // boot image: 0 = block RAM initialised from ROM_FILE (rom_src, at most
    // ROM_BYTES), 1 = streamed from the SPI flash at FLASH_ADDR (flash_src)
    parameter integer ROM_FLASH    = 0,
    parameter [23:0]  FLASH_ADDR   = 24'h100000,
    parameter integer FLASH_DIV    = 1,
    // 1: HDMI video (rtl/video.v, scanout of a frame buffer in SDRAM) and
    // the blitter, I/O bus 31-42; 0: those addresses answer 0
    parameter integer VIDEO        = 0,
    parameter integer AUDIO        = 1,               // 0: no I2S engine (samples are dropped)
    parameter integer AUDIO_HZ     = 73_285_714,      // clk_audio (rtl/pll.v pll_audio)
    parameter integer SDRAM_CAL    = 1,               // 0: fixed SDRAM read capture point (sdram_ctrl CAL)
    parameter integer LED_PWM      = 1                // 0: LEDs only on (duty != 0) or off
) (
    input  wire        clk,
    input  wire        rst,
    input  wire        clk_audio,     // i2s_out BCLK source (AUDIO = 1)
    output wire        uart_tx,
    input  wire        uart_rx,       // synchronised to clk (io 14/15)

    // SDRAM pins
    output wire        sd_ras_n,
    output wire        sd_cas_n,
    output wire        sd_we_n,
    output wire [10:0] sd_addr,
    output wire [1:0]  sd_ba,
    output wire [3:0]  sd_dqm,
    inout  wire [31:0] sd_dq,

    // on-board SPI flash (ROM_FLASH = 1; idle otherwise)
    output wire        flash_cs_n,
    output wire        flash_sclk,
    output wire        flash_mosi,
    input  wire        flash_miso,

    // microSD slot (SPI mode)
    output wire        spi_sclk,
    output wire        spi_mosi,
    input  wire        spi_miso,
    output wire        spi_cs_n,

    // status
    output wire        con_valid,     // console byte from the program
    output wire [7:0]  con_byte,
    output wire        loaded,
    output wire        running,
    output wire        halted,
    output wire [3:0]  code,          // see jvm_console
    output wire        cal_fail,
    // user LEDs (io 8 on/off, io 16 PWM; user_led_en after the first write)
    // and buttons (io 9)
    output reg  [5:0]  user_led,
    output reg         user_led_en,
    input  wire [1:0]  btn,
    // I2S amplifier (MAX98357A; io 10-13)
    output wire        i2s_bclk,
    output wire        i2s_ws,
    output wire        i2s_din,
    output wire        i2s_pa_en,
    // header GPIO (io 17 direction, 18 output: masked writes; 19 input);
    // gpio_i synchronised to clk, gpio_raw the pins themselves (SPI MISO,
    // registered once in spi_master)
    output wire [15:0] gpio_o,
    output wire [15:0] gpio_oe,
    input  wire [15:0] gpio_i,
    input  wire [15:0] gpio_raw,
    // video (VIDEO = 1): pixel clock domain, TMDS words for hdmi_phy
    input  wire        clk_pix,
    input  wire        rst_pix,
    output wire [9:0]  tmds_r,
    output wire [9:0]  tmds_g,
    output wire [9:0]  tmds_b
);
    // ---------------- SDRAM ----------------
    wire        m_req, m_we, m_ack, m_rd_valid, ready;
    wire [20:0] m_addr;
    wire [31:0] m_wdata, m_rd_data;
    wire [3:0]  m_wmask;
    wire [2:0]  m_rd_idx;

    // video scanout and blitter ports
    wire        v_req, v_ack, v_valid, f_req, f_next, f_ack;
    wire [20:0] v_addr, f_addr;
    wire [8:0]  v_len, f_len;
    wire [31:0] f_wdata;
    wire [3:0]  f_mask;

    sdram_ctrl #(.CLK_HZ(CLK_HZ), .CAL(SDRAM_CAL)) u_ctrl (
        .clk(clk), .rst(rst),
        .sd_ras_n(sd_ras_n), .sd_cas_n(sd_cas_n), .sd_we_n(sd_we_n),
        .sd_addr(sd_addr), .sd_ba(sd_ba), .sd_dqm(sd_dqm), .sd_dq(sd_dq),
        .ready(ready), .cal_fail(cal_fail), .cal_bit_ok(), .cal_sel(),
        .req(m_req), .we(m_we), .addr(m_addr), .wdata(m_wdata), .wmask(m_wmask),
        .ack(m_ack), .rd_valid(m_rd_valid), .rd_idx(m_rd_idx), .rd_data(m_rd_data),
        .vreq(v_req), .vaddr(v_addr), .vlen(v_len), .vack(v_ack), .v_valid(v_valid),
        .freq(f_req), .faddr(f_addr), .flen(f_len), .fwdata(f_wdata), .fmask(f_mask),
        .f_next(f_next), .fack(f_ack));

    wire        l_req, l_we, x_req, x_we, c_req, c_we;
    wire [20:0] l_addr, x_addr, c_addr;
    wire [31:0] l_wdata, x_wdata, c_wdata;
    wire [3:0]  l_wmask, x_wmask, c_wmask;
    wire [2:0]  d_ack;
    wire [31:0] d_rdata;
    wire        i_req, i_ack;
    wire [20:0] i_addr;
    wire [31:0] i_rdata;

    mem_bridge #(.NPORTS(3)) u_bridge (
        .clk(clk), .rst(rst),
        .d_req({c_req, x_req, l_req}), .d_we({c_we, x_we, l_we}),
        .d_addr({c_addr, x_addr, l_addr}),
        .d_wdata({c_wdata, x_wdata, l_wdata}),
        .d_wmask({c_wmask, x_wmask, l_wmask}),
        .d_ack(d_ack), .d_rdata(d_rdata),
        .i_req(i_req), .i_addr(i_addr), .i_ack(i_ack), .i_rdata(i_rdata), .i_flush(1'b0),
        .m_req(m_req), .m_we(m_we), .m_addr(m_addr), .m_wdata(m_wdata),
        .m_wmask(m_wmask), .m_ack(m_ack), .m_rd_valid(m_rd_valid),
        .m_rd_idx(m_rd_idx), .m_rd_data(m_rd_data),
        .stat_hits(), .stat_misses());

    // ---------------- class bytes ----------------
    wire [7:0] rom_data, s_data;
    wire       rom_valid, rom_ready, s_valid, s_ready;

    generate if (ROM_FLASH) begin : g_flash
        flash_src #(.FLASH_ADDR(FLASH_ADDR), .DIV(FLASH_DIV)) u_rom (
            .clk(clk), .rst(rst), .data(rom_data), .valid(rom_valid), .ready(rom_ready),
            .flash_cs_n(flash_cs_n), .flash_sclk(flash_sclk), .flash_mosi(flash_mosi),
            .flash_miso(flash_miso));
    end else begin : g_bram
        rom_src #(.ROM_BYTES(ROM_BYTES), .ROM_FILE(ROM_FILE)) u_rom (
            .clk(clk), .rst(rst), .seek(1'b0), .seek_addr({$clog2(ROM_BYTES){1'b0}}),
            .data(rom_data), .valid(rom_valid), .ready(rom_ready), .ptr());
        assign flash_cs_n = 1'b1;
        assign flash_sclk = 1'b0;
        assign flash_mosi = 1'b1;
    end endgenerate

    reg         src_mem;               // loader input: 0 ROM, 1 heap (io 6)
    reg         def_start;
    reg  [22:0] def_addr, def_len;

    byte_src_mux u_mux (
        .clk(clk), .rst(rst), .sel(src_mem),
        .rom_data(rom_data), .rom_valid(rom_valid), .rom_ready(rom_ready),
        .mem_start(def_start), .mem_addr(def_addr), .mem_len(def_len), .mem_busy(),
        .d_req(x_req), .d_we(x_we), .d_addr(x_addr), .d_wdata(x_wdata), .d_wmask(x_wmask),
        .d_ack(d_ack[1]), .d_rdata(d_rdata),
        .out_data(s_data), .out_valid(s_valid), .out_ready(s_ready));

    // ---------------- class loader ----------------
    reg         start_image;
    wire        ld_done;
    wire [3:0]  ld_error;
    wire [15:0] class_count, static_used, ld_last;

    class_loader u_loader (
        .clk(clk), .rst(rst),
        .start_image(start_image), .start_one(def_start), .one_len(def_len),
        .busy(), .done(ld_done), .error(ld_error), .last_id(ld_last),
        .class_count(class_count), .static_used(static_used), .cursor(),
        .in_data(s_data), .in_valid(s_valid), .in_ready(s_ready),
        .d_req(l_req), .d_we(l_we), .d_addr(l_addr), .d_wdata(l_wdata), .d_wmask(l_wmask),
        .d_ack(d_ack[0]), .d_rdata(d_rdata));

    // ---------------- core ----------------
    reg         core_start;
    wire        c_halted, out_ready;
    wire [3:0]  c_panic;
    wire [7:0]  c_op;
    wire [22:0] c_pc;

    wire        io_req;
    wire [7:0]  io_addr;
    wire [31:0] io_wdata;
    reg         io_ack;
    reg  [31:0] io_rdata;
    wire        irq_ack;
    reg         irq;                       // tick pending (period in microseconds, 0 = off)

    jvm_core #(.STACK_WORDS(STACK_WORDS), .CACHE_WORDS(CACHE_WORDS), .HEAP_END(HEAP_END)) u_core (
        .clk(clk), .rst(rst), .start(core_start), .static_used(static_used),
        .class_count(class_count),
        .i_req(i_req), .i_addr(i_addr), .i_ack(i_ack), .i_rdata(i_rdata),
        .d_req(c_req), .d_we(c_we), .d_addr(c_addr), .d_wdata(c_wdata), .d_wmask(c_wmask),
        .d_ack(d_ack[2]), .d_rdata(d_rdata),
        .out_valid(con_valid), .out_byte(con_byte), .out_ready(out_ready),
        .io_req(io_req), .io_addr(io_addr), .io_wdata(io_wdata), .io_ack(io_ack), .io_rdata(io_rdata),
        .irq(irq), .irq_ack(irq_ack),
        .running(running), .halted(c_halted), .panic(c_panic),
        .panic_op(c_op), .panic_pc(c_pc));

    // ---------------- I/O devices (tinyjvm.Io) ----------------
    //   0 SPI: exchange one byte (value[7:0]), returns the received byte
    //   1 SPI: read 4 bytes (sending 0xFF), returns them little-endian
    //     (first byte in bits 7:0, i.e. memory order when stored to an int[])
    //   2 SPI chip select (value[0] = 1: selected)    3 SPI clock divider
    //   4 microsecond counter (wraps after 71 minutes)
    //   5 class bytes: byte address     6 load one class of value bytes from
    //     that address; returns {error[3:0], class id[15:0]} (class_loader)
    //   7 timer tick period in microseconds (0 = off): the core calls Rt.tick
    //   8 user LEDs: value[5:0] (1 = on; the status display is replaced), returns the old value
    //   9 buttons: {S2, S1} (1 = pressed)
    //  10 audio control: {mono, enable} (enable 0 empties the FIFO, amplifier
    //     off); returns the clock in Hz
    //  11 audio rate: BCLK phase increment, (rate << 31) / clock
    //  12 audio level: returns the words in the FIFO (0..512)
    //  13 audio data: push one word (stereo {right, left}, mono two samples,
    //     bits 15:0 first); returns the free words before the push (0: full,
    //     the word was dropped)
    //  14 serial input: returns the next received byte, or -1 if none
    //  15 serial input: returns the bytes waiting (0..64; more are dropped)
    //  20 SPI write 4 bytes of the value, LSB first; returns the bytes received
    //  21 header SPI configuration: {div[23:16], LSB first[14], CPOL[13],
    //     CPHA[12], MISO pin[11:8], MOSI pin[7:4], SCK pin[3:0]} (GPIO numbers)
    //  22 header SPI enable: value[0] = 1: SCK and MOSI drive their header
    //     pins (between transfers SCK rests at CPOL, MOSI high); returns the
    //     old value
    //  23, 24, 25 header SPI: like 0 (exchange one byte), 1 (read 4) and 20
    //     (write 4), on the pins of io 21. The engine is shared: io 0-3 and 20
    //     are the SD card (mode 0, CS io 2, divider io 3); each call selects
    //     its target, so the two need no locking
    //  16 LED PWM: value = {led[10:8], duty[7:0]} (255 = always on); returns
    //     the old duty. io 8 sets the duties to 0 / 255.
    //  26 keyboard/mouse (CH9350, km_rx): value = {enable[8], RX pin[3:0]}
    //     (GPIO number); returns the old value
    //  27 keyboard/mouse event: returns the next FIFO word, 0 if empty
    //     (keyboard {01, mod, key1, key2} then {key3..key6}; mouse
    //     {02, buttons, wheel, 00})
    //  28 mouse: returns {buttons[30:28], y[27:16], x[11:0]}
    //  29 mouse warp: value = {y[27:16], x[11:0]}
    //  30 mouse limits: value = {ymax[27:16], xmax[11:0]} (reset 639 x 479)
    // Other addresses return 0. The core waits for io_ack.
    reg        spi_start, spi_cs_we;
    reg  [7:0] spi_tx;
    wire [7:0] spi_rx;
    wire       spi_done;
    // one engine, two targets: the SD card (mode 0, its own divider) and the
    // header pins of io 21
    reg  [7:0] sd_div;
    reg  [3:0] hs_sck, hs_mosi, hs_miso;
    reg  [2:0] hs_mode;                    // {LSB first, CPOL, CPHA}
    reg  [7:0] hs_div;
    reg        hs_sel, hs_en;
    wire       e_sclk, e_mosi;
    reg  [15:0] gpio_or, gpio_oer;          // io 17/18 registers

    spi_master u_spi (
        .clk(clk), .rst(rst),
        .div(hs_sel ? hs_div : sd_div), .mode(hs_sel ? hs_mode : 3'b000),
        .cs_we(spi_cs_we), .cs(io_wdata[0]),
        .xfer_start(spi_start), .xfer_tx(spi_tx), .xfer_rx(spi_rx),
        .blk_start(1'b0), .blk_len(10'd0), .blk_fill(1'b0), .busy(), .done(spi_done),
        .buf_we(1'b0), .buf_addr(9'd0), .buf_wdata(8'd0), .buf_rdata(),
        .sclk(e_sclk), .mosi(e_mosi), .miso(hs_sel ? gpio_raw[hs_miso] : spi_miso),
        .cs_n(spi_cs_n));

    assign spi_sclk = hs_sel ? 1'b0 : e_sclk;
    assign spi_mosi = hs_sel ? 1'b1 : e_mosi;
    wire [15:0] hs_mask = hs_en ? (16'd1 << hs_sck) | (16'd1 << hs_mosi) : 16'd0;
    wire [15:0] hs_val  = ((hs_sel ? e_sclk : hs_mode[1]) ? 16'd1 << hs_sck : 16'd0)
                        | ((hs_sel ? e_mosi : 1'b1) ? 16'd1 << hs_mosi : 16'd0);
    assign gpio_o  = (gpio_or & ~hs_mask) | (hs_val & hs_mask);
    assign gpio_oe = gpio_oer | hs_mask;

    // keyboard/mouse (CH9350 state 2) on a header pin
    reg  [3:0]  km_pin;
    reg         km_en, km_pop, km_warp, km_lim;
    wire [11:0] km_x, km_y;
    wire [7:0]  km_btn;
    wire [31:0] km_ev;
    wire [4:0]  km_count;
    wire        km_ok;
    km_rx #(.CLKS_PER_BIT(CLKS_PER_BIT)) u_km (
        .clk(clk), .rst(rst), .rx(gpio_i[km_pin]), .en(km_en),
        .warp(km_warp), .warp_x(io_wdata[11:0]), .warp_y(io_wdata[27:16]),
        .lim_we(km_lim), .lim_x(io_wdata[11:0]), .lim_y(io_wdata[27:16]),
        .mx(km_x), .my(km_y), .mbtn(km_btn),
        .pop(km_pop), .ev_data(km_ev), .ev_ok(km_ok), .ev_count(km_count));

    // sdram_ctrl page-burst port: video scanout (first) and the audio ring
    // fetch share it; a burst runs to its vack
    wire        vv_req, au_vreq;
    wire [20:0] vv_addr, au_vaddr;
    wire [8:0]  vv_len, au_vlen;
    reg         vp_busy, vp_au;
    always @(posedge clk) begin
        if (rst) vp_busy <= 1'b0;
        else if (!vp_busy) begin
            if (vv_req)       begin vp_busy <= 1'b1; vp_au <= 1'b0; end
            else if (au_vreq) begin vp_busy <= 1'b1; vp_au <= 1'b1; end
        end else if (v_ack) vp_busy <= 1'b0;
    end
    assign v_req  = vp_busy && (vp_au ? au_vreq : vv_req);
    assign v_addr = vp_au ? au_vaddr : vv_addr;
    assign v_len  = vp_au ? au_vlen : vv_len;
    wire   vv_ack   = v_ack && vp_busy && !vp_au;
    wire   vv_valid = v_valid && vp_busy && !vp_au;
    wire   au_vack  = v_ack && vp_busy && vp_au;
    wire   au_valid = v_valid && vp_busy && vp_au;

    // video and blitter (VIDEO = 1)
    reg         vid_en, vid_cur;
    reg  [20:0] vid_base;
    wire [15:0] vid_frames;
    reg         bl_we;
    reg  [3:0]  bl_reg;
    wire        bl_ready, bl_busy;
    generate if (VIDEO) begin : g_video
        video u_video (
            .clk(clk), .rst(rst), .clk_pix(clk_pix), .rst_pix(rst_pix),
            .en(vid_en), .base(vid_base), .cur_en(vid_cur), .cur_x(km_x), .cur_y(km_y),
            .frames(vid_frames),
            .vreq(vv_req), .vaddr(vv_addr), .vlen(vv_len), .vack(vv_ack), .v_valid(vv_valid),
            .v_data(m_rd_data),
            .tmds_r(tmds_r), .tmds_g(tmds_g), .tmds_b(tmds_b));
        blitter u_blit (
            .clk(clk), .rst(rst), .we(bl_we), .reg_n(bl_reg), .wdata(io_wdata),
            .ready(bl_ready), .busy(bl_busy),
            .freq(f_req), .faddr(f_addr), .flen(f_len), .fwdata(f_wdata), .fmask(f_mask),
            .f_next(f_next), .fack(f_ack));
    end else begin : g_novideo
        assign vid_frames = 16'd0;
        assign {vv_req, vv_addr, vv_len} = 0;
        assign {f_req, f_addr, f_len, f_wdata, f_mask} = 0;
        assign {tmds_r, tmds_g, tmds_b} = 30'd0;
        assign bl_ready = 1'b1;
        assign bl_busy  = 1'b0;
    end endgenerate

    reg [31:0] tick_period, tick_cnt;
    wire       tick_load;                  // io 7 (set where io_st is declared)

    // serial input: receiver and a 512-byte FIFO in a block RAM (one
    // address: the write pointer when a byte arrives, else the read
    // pointer, so rx_q shows the oldest byte; rx_ok: rx_q is for rx_rp)
    wire [7:0]  rx_data;
    wire        rx_valid;
    reg  [31:0] rx_mem [0:511];
    reg  [9:0]  rx_wp, rx_rp;
    reg         rx_pop;
    wire [9:0]  rx_count = rx_wp - rx_rp;
    wire        rx_we = rx_valid && !rx_count[9] && !rst;
    wire [8:0]  rx_ma = rx_we ? rx_wp[8:0] : rx_rp[8:0];
    reg  [31:0] rx_q;
    reg  [8:0]  rx_qa;
    reg         rx_qw;
    wire        rx_ok = !rx_qw && rx_qa == rx_rp[8:0];
    always @(posedge clk) begin
        if (rx_we) rx_mem[rx_ma] <= {24'd0, rx_data};
        rx_q  <= rx_mem[rx_ma];
        rx_qa <= rx_ma;
        rx_qw <= rx_we;
    end

    uart_rx #(.CLKS_PER_BIT(CLKS_PER_BIT)) u_rx (
        .clk(clk), .rst(rst), .rx(uart_rx), .data(rx_data), .valid(rx_valid));

    always @(posedge clk)
        if (rst) begin
            rx_wp <= 0;
            rx_rp <= 0;
        end else begin
            if (rx_we) rx_wp <= rx_wp + 1'b1;
            if (rx_pop) rx_rp <= rx_rp + 1'b1;
        end

    // LED PWM: 8-bit duty per LED, about 211 kHz at 54 MHz
    reg [7:0] duty [0:5];
    reg [7:0] pwm_cnt;
    integer   li, lj;
    always @(posedge clk) begin
        pwm_cnt <= pwm_cnt + 1'b1;
        for (li = 0; li < 6; li = li + 1)
            user_led[li] <= LED_PWM ? duty[li] == 8'hFF || pwm_cnt < duty[li] : duty[li] != 8'd0;
    end

    reg         au_en, au_mono, au_clr;
    reg  [7:0]  au_div;
    reg  [15:0] au_base, au_wi;
    reg  [3:0]  au_lg;
    wire [15:0] au_ri, au_ucnt;
    wire [16:0] au_queued;

    generate if (AUDIO) begin : g_audio
        i2s_out u_i2s (
            .clk(clk), .rst(rst), .clk_a(clk_audio), .enable(au_en), .mono(au_mono), .div(au_div),
            .base(au_base), .lg(au_lg), .wi(au_wi), .ri(au_ri), .queued(au_queued),
            .clr(au_clr), .ucnt(au_ucnt),
            .vreq(au_vreq), .vaddr(au_vaddr), .vlen(au_vlen), .vack(au_vack),
            .v_valid(au_valid), .v_data(m_rd_data),
            .bclk(i2s_bclk), .ws(i2s_ws), .din(i2s_din), .pa_en(i2s_pa_en));
    end else begin : g_noaudio
        // the ring is always empty (io 13 answers the written index), so
        // Audio.write never blocks
        assign au_ri     = au_wi;
        assign au_ucnt   = 16'd0;
        assign au_queued = 17'd0;
        assign {au_vreq, au_vaddr, au_vlen} = 0;
        assign i2s_bclk  = 1'b0;
        assign i2s_ws    = 1'b0;
        assign i2s_din   = 1'b0;
        assign i2s_pa_en = 1'b0;
    end endgenerate

    localparam integer US_DIV = CLK_HZ / 1_000_000;
    reg [$clog2(US_DIV)-1:0] us_pre;
    reg [31:0] us;
    always @(posedge clk)
        if (rst) begin
            us_pre <= 0;
            us     <= 0;
        end else if (us_pre == US_DIV - 1) begin
            us_pre <= 0;
            us     <= us + 1'b1;
        end else us_pre <= us_pre + 1'b1;

    always @(posedge clk)
        if (rst) begin
            irq      <= 1'b0;
            tick_cnt <= 0;
        end else begin
            if (irq_ack) irq <= 1'b0;
            // counts down from the period (io 7 loads it): irq every
            // tick_period microseconds, the first one a period after io 7
            if (tick_load) tick_cnt <= io_wdata;
            else if (tick_period != 0 && us_pre == US_DIV - 1) begin
                if (tick_cnt <= 32'd1) begin
                    tick_cnt <= tick_period;
                    irq      <= 1'b1;
                end else tick_cnt <= tick_cnt - 1'b1;
            end
        end

    localparam [2:0] IO_IDLE = 3'd0, IO_SPI = 3'd1, IO_LOAD = 3'd2, IO_END = 3'd3, IO_GAP = 3'd4,
                     IO_SPS = 3'd5,           // SPI target selected, start the engine
                     IO_BLT = 3'd6;           // blitter command waits until it is ready
    reg [2:0] io_st;
    assign tick_load = io_st == IO_IDLE && io_req && io_addr == 8'd7;
    reg [1:0] io_n;                        // bytes left - 1 (4-byte read)
    reg       io_one;                      // single-byte exchange
    reg       io_wr4;                      // 4-byte write (io 20)
    reg [23:0] io_sh;                      // bytes still to send
    always @(posedge clk) begin
        io_ack     <= 1'b0;
        spi_start  <= 1'b0;
        spi_cs_we  <= 1'b0;
        def_start  <= 1'b0;
        au_clr     <= 1'b0;
        rx_pop     <= 1'b0;
        km_pop     <= 1'b0;
        km_warp    <= 1'b0;
        km_lim     <= 1'b0;
        bl_we      <= 1'b0;
        if (rst) begin
            vid_en   <= 1'b0;
            vid_cur  <= 1'b0;
            vid_base <= 21'h180000;          // byte 0x600000
            km_en   <= 1'b0;
            km_pin  <= 4'd0;
            au_en   <= 1'b0;
            au_mono <= 1'b0;
            au_div  <= 8'd0;
            au_base <= 16'd0;
            au_lg   <= 4'd5;
            au_wi   <= 16'd0;
            io_st   <= IO_IDLE;
            src_mem <= 1'b0;
            tick_period <= 0;
            user_led_en <= 1'b0;
            for (lj = 0; lj < 6; lj = lj + 1) duty[lj] <= 8'd0;
            gpio_or  <= 16'd0;
            gpio_oer <= 16'd0;
            sd_div   <= 8'd67;
            hs_sel   <= 1'b0;
            hs_en    <= 1'b0;
            hs_mode  <= 3'd0;
            hs_div   <= 8'd1;
        end else case (io_st)
        IO_IDLE:
            // FIFO reads wait until the block RAM output is for the read pointer
            if (io_req && !(io_addr == 8'd14 && !rx_ok) && !(io_addr == 8'd27 && !km_ok)) begin
                io_rdata <= 32'd0;
                io_st    <= IO_END;        // ack next cycle unless a device waits
                case (io_addr)
                8'd0, 8'd1, 8'd23, 8'd24: begin    // exchange 1 / read 4
                    spi_tx    <= io_addr == 8'd1 || io_addr == 8'd24 ? 8'hFF : io_wdata[7:0];
                    io_n      <= io_addr == 8'd1 || io_addr == 8'd24 ? 2'd3 : 2'd0;
                    io_one    <= io_addr == 8'd0 || io_addr == 8'd23;
                    io_wr4    <= 1'b0;
                    hs_sel    <= io_addr[4];
                    io_st     <= IO_SPS;
                end
                8'd20, 8'd25: begin
                    spi_tx    <= io_wdata[7:0];
                    io_sh     <= io_wdata[31:8];
                    io_n      <= 2'd3;
                    io_one    <= 1'b0;
                    io_wr4    <= 1'b1;
                    hs_sel    <= io_addr == 8'd25;
                    io_st     <= IO_SPS;
                end
                8'd2: spi_cs_we <= 1'b1;
                8'd3: sd_div <= io_wdata[7:0];
                8'd21: begin
                    hs_sck  <= io_wdata[3:0];
                    hs_mosi <= io_wdata[7:4];
                    hs_miso <= io_wdata[11:8];
                    hs_mode <= io_wdata[14:12];
                    hs_div  <= io_wdata[23:16];
                end
                8'd22: begin
                    io_rdata <= {31'd0, hs_en};
                    hs_en    <= io_wdata[0];
                end
                8'd4: io_rdata <= us;
                8'd7: tick_period <= io_wdata;
                8'd8: begin
                    for (lj = 0; lj < 6; lj = lj + 1) begin
                        duty[lj]     <= io_wdata[lj] ? 8'hFF : 8'h00;
                        io_rdata[lj] <= duty[lj] != 0;
                    end
                    user_led_en <= 1'b1;
                end
                8'd9: io_rdata <= {30'd0, btn};
                8'd16: begin
                    if (io_wdata[10:8] < 3'd6) begin
                        io_rdata <= {24'd0, duty[io_wdata[10:8]]};
                        duty[io_wdata[10:8]] <= LED_PWM ? io_wdata[7:0]
                                              : {8{io_wdata[7:0] != 8'd0}};   // on / off
                    end
                    user_led_en <= 1'b1;
                end
                8'd10: begin
                    au_en    <= io_wdata[0];
                    au_mono  <= io_wdata[1];
                    io_rdata <= AUDIO ? AUDIO_HZ : 0;
                end
                8'd11: au_div <= io_wdata[7:0];
                8'd12: io_rdata <= {15'd0, au_queued};
                8'd43: begin
                    au_base <= io_wdata[22:7];
                    au_lg   <= io_wdata[3:0];
                end
                8'd44: begin
                    io_rdata <= {16'd0, au_ucnt};
                    au_clr   <= io_wdata[0];
                end
                8'd14:
                    if (rx_count == 0) io_rdata <= 32'hFFFFFFFF;
                    else begin
                        io_rdata <= {24'd0, rx_q[7:0]};
                        rx_pop   <= 1'b1;
                    end
                8'd15: io_rdata <= {22'd0, rx_count};
                // {mask, value}: bits under mask set to value; returns the old register
                8'd17: begin
                    io_rdata <= {16'd0, gpio_oer};
                    gpio_oer <= (gpio_oer & ~io_wdata[31:16]) | (io_wdata[15:0] & io_wdata[31:16]);
                end
                8'd18: begin
                    io_rdata <= {16'd0, gpio_or};
                    gpio_or  <= (gpio_or & ~io_wdata[31:16]) | (io_wdata[15:0] & io_wdata[31:16]);
                end
                8'd19: io_rdata <= {16'd0, gpio_i};
                8'd26: begin
                    io_rdata <= {23'd0, km_en, 4'd0, km_pin};
                    km_en    <= io_wdata[8];
                    km_pin   <= io_wdata[3:0];
                end
                8'd27:                         // (waits for km_ok, see IO_IDLE)
                    if (km_count != 0) begin
                        io_rdata <= km_ev;
                        km_pop   <= 1'b1;
                    end
                8'd28: io_rdata <= {1'b0, km_btn[2:0], km_y, 4'd0, km_x};
                8'd29: km_warp <= 1'b1;
                8'd30: km_lim  <= 1'b1;
                8'd31: begin
                    io_rdata <= {16'd0, vid_frames};
                    vid_en   <= io_wdata[0] && VIDEO != 0;
                    vid_cur  <= io_wdata[1];
                end
                8'd32: vid_base <= io_wdata[22:2];
                8'd33, 8'd34, 8'd35, 8'd36, 8'd37, 8'd38, 8'd39, 8'd40, 8'd41: begin
                    bl_reg <= io_addr[3:0] - 4'd1;  // 33 -> 0 ... 41 -> 8
                    if (!bl_ready) io_st <= IO_BLT;     // wait while it draws
                    else bl_we <= 1'b1;
                end
                8'd42: io_rdata <= {31'd0, bl_busy};
                8'd13: begin
                    au_wi    <= io_wdata[15:0];
                    io_rdata <= AUDIO ? {16'd0, au_ri} : {16'd0, io_wdata[15:0]};
                end
                8'd5: def_addr <= io_wdata[22:0];
                8'd6: begin
                    def_len   <= io_wdata[22:0];
                    def_start <= 1'b1;
                    src_mem   <= 1'b1;
                    io_st     <= IO_LOAD;
                end
                default: ;
                endcase
            end
        IO_BLT:
            if (bl_ready) begin
                bl_we <= 1'b1;
                io_st <= IO_END;
            end
        IO_SPS: begin                      // div and mode follow hs_sel now
            spi_start <= 1'b1;
            io_st     <= IO_SPI;
        end
        IO_SPI:
            if (spi_done) begin
                // 4-byte read: shifts in from the top, the first byte ends in 7:0
                io_rdata <= io_one ? {24'd0, spi_rx} : {spi_rx, io_rdata[31:8]};
                if (io_n == 0) io_st <= IO_END;
                else begin
                    io_n      <= io_n - 1'b1;
                    spi_start <= 1'b1;
                    if (io_wr4) begin
                        spi_tx <= io_sh[7:0];
                        io_sh  <= {8'd0, io_sh[23:8]};
                    end
                end
            end
        IO_LOAD:
            if (ld_done) begin
                src_mem  <= 1'b0;
                io_rdata <= {12'd0, ld_error, ld_last};
                io_st    <= IO_END;
            end
        IO_END: begin
            io_ack <= 1'b1;
            io_st  <= IO_GAP;
        end
        default: io_st <= IO_IDLE;         // IO_GAP: the core drops io_req now
        endcase
    end

    // ---------------- boot sequence ----------------
    localparam [1:0] B_WAIT = 2'd0, B_LOAD = 2'd1, B_RUN = 2'd2, B_FAIL = 2'd3;
    reg [1:0] bstate;
    reg [3:0] lerr;

    always @(posedge clk) begin
        start_image <= 1'b0;
        core_start  <= 1'b0;
        if (rst) begin
            bstate <= B_WAIT;
            lerr   <= 0;
        end else case (bstate)
        B_WAIT:
            if (ready) begin
                start_image <= 1'b1;
                bstate      <= B_LOAD;
            end
        B_LOAD:
            if (ld_done) begin
                lerr <= ld_error;
                if (ld_error != 0) bstate <= B_FAIL;
                else begin
                    core_start <= 1'b1;
                    bstate     <= B_RUN;
                end
            end
        default: ;
        endcase
    end

    assign loaded = bstate == B_RUN;
    assign halted = c_halted || bstate == B_FAIL;
    assign code   = bstate == B_FAIL ? 4'd7 : c_panic;

    // ---------------- console ----------------
    jvm_console #(.CLKS_PER_BIT(CLKS_PER_BIT)) u_console (
        .clk(clk), .rst(rst),
        .in_valid(con_valid), .in_byte(con_byte), .in_ready(out_ready),
        .halted(halted), .code(code),
        .op(bstate == B_FAIL ? {4'd0, lerr} : c_op),
        .pc(bstate == B_FAIL ? 23'd0 : c_pc),
        .tx(uart_tx));
endmodule
