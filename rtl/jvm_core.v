// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// JVM interpreter core (step 5). Opcode semantics follow TinyJVM
// Interpreter.h (i.e. the JVMS).
//
// Implemented so far (slices 1-3): constants (incl. ldc/ldc_w/ldc2_w of
// int/float/long/double, and ldc of a String: the object Rt.resolve put in
// the cp entry's w2), local loads/stores (incl. _n forms and wide),
// stack ops, int arithmetic/shifts/logic, iinc, i2l/l2i/i2b/i2c/i2s, all
// conditional branches, goto/goto_w, all four invokes, all returns,
// natives, new, newarray, anewarray, arraylength, array loads and stores of
// every width, getstatic/putstatic/getfield/putfield.
//
// The rest of the JVM is Java code in tinyjvm.Rt (class 0), called by
// method-table index (rtl/natives.vh): Rt.start at boot, Rt.resolve for an
// unresolved cp entry and Rt.dispatch for an inline-cache miss (both
// followed by executing the instruction again), and a trap method for each
// opcode in trap_idx (long arithmetic, checkcast, instanceof, athrow,
// switches, monitorenter/exit). Runtime errors call Rt.hwthrow, which throws the exception.
// Every other opcode halts with panic 1 (unsupported opcode).
//
// Heap (SDRAM, bump allocation from HEAP_BASE, 8-byte granules, zeroed;
// an allocation that would pass the limit calls Rt.allocFail, which runs
// the GC in Java and moves the pointer and limit to a free chunk):
//     ref -> h0 {mark, array, ref array, log2 element size[1:0],
//                class id[8:0] (newarray: atype, anewarray: 1FF),
//                size in granules[17:0]}
//            h1 array length (objects: reserved for the monitor)
//            fields (slot i at ref + 8 + 4*i) / array elements from ref + 8
// References are byte addresses; null is 0. double[] elements are 4 bytes
// (double is held as float). The static area is cleared at boot.
//
// Stack (jvm_stack: BSRAM, two slots per cycle, no top-of-stack cache). One
// frame:
//     lb ->  locals [max_locals]                (arguments first)
//     fr ->  frame record, 4 words:
//              fr+0 {caller class id[8:0], return pc[22:0]}  (pc 0: bottom)
//              fr+1 {caller lb[15:0], caller fr[15:0]}
//              fr+2 caller method entry address
//              fr+3 caller cp table address
//            operand stack [max_stack]          (sp = next free slot)
// An invoke makes the arguments on the caller's operand stack the callee's
// first locals (new lb = sp - arg slots). A return writes the result at the
// callee's lb, which is the caller's stack top after popping the arguments.
//
// Execution: fetch opcode and operand bytes (code port, through the bridge
// line cache), decode, read up to 4 slots (two per cycle, from the stack
// top or from the locals) into t0..t3, compute r0..r5, write up to 6 slots
// (two per cycle). Long/double use two slots, low word first; a double is
// held as a float in the low slot (high slot 0).
//
// Panic codes: 1 unsupported opcode, 2 division by zero, 3 stack overflow,
// 4 no such class/field/method, 5 unsupported constant, 6 unknown native,
// 8 out of memory, 9 negative array size, 10 null pointer,
// 11 array index out of bounds, 12 class cast, 13 uncaught exception,
// 15 deadlock (raised by Rt). 3 becomes a StackOverflowError (RESERVE).
// 2 and 9-12 become exceptions when the exception class is loaded.
module jvm_core #(
    parameter integer STACK_WORDS = 1024,           // stack address space (slots), in SDRAM
    parameter integer CACHE_WORDS = 1024,           // BSRAM stack cache (slots, 32-slot lines)
    parameter [22:0]  STACK_BASE  = 23'h340000,     // SDRAM byte address of slot 0
    parameter [22:0]  CLASS_TAB   = 23'h001000,
    parameter [22:0]  STATIC_BASE = 23'h300000,
    parameter [22:0]  HEAP_BASE   = 23'h380000,
    parameter [23:0]  HEAP_END    = 24'h7FFFF8
) (
    input  wire        clk,
    input  wire        rst,
    input  wire        start,         // classes are loaded: call Rt.start (class 0)
    input  wire [15:0] static_used,   // loader results, passed to Rt
    input  wire [15:0] class_count,

    // code fetch (mem_bridge code port)
    output reg         i_req,
    output reg  [20:0] i_addr,
    input  wire        i_ack,
    input  wire [31:0] i_rdata,

    // data (mem_bridge data port)
    output reg         d_req,
    output reg         d_we,
    output reg  [20:0] d_addr,
    output reg  [31:0] d_wdata,
    output reg  [3:0]  d_wmask,
    input  wire        d_ack,
    input  wire [31:0] d_rdata,

    // console output (tinyjvm.Uart.write)
    output reg         out_valid,
    output reg  [7:0]  out_byte,
    input  wire        out_ready,

    // I/O bus (tinyjvm.Io.io(addr, value) -> int): io_req is held with
    // io_addr/io_wdata until io_ack, which carries io_rdata (jvm_system)
    // timer tick (jvm_system): taken at the next instruction boundary as an
    // upcall to Rt.tick (thread preemption); irq_ack for one cycle
    input  wire        irq,
    output reg         irq_ack,
    output reg         io_req,
    output reg  [7:0]  io_addr,
    output reg  [31:0] io_wdata,
    input  wire        io_ack,
    input  wire [31:0] io_rdata,

    // status
    output wire        running,
    output reg         halted,
    output reg  [3:0]  panic,         // 0: main returned
    output reg  [7:0]  panic_op,
    output reg  [22:0] panic_pc
);
    `include "natives.vh"

    localparam integer SA = $clog2(STACK_WORDS);

    localparam [5:0]
        S_IDLE = 6'd0,  S_MEM  = 6'd1,  S_B1   = 6'd2,  S_B2   = 6'd3,  S_B3   = 6'd4,
        S_B4   = 6'd5,  S_B5   = 6'd6,  S_FETCH= 6'd7,  S_OPND = 6'd8,  S_DEC  = 6'd9,
        S_RD   = 6'd10, S_EX   = 6'd11, S_WR   = 6'd12, S_MD   = 6'd13, S_L1   = 6'd14,
        S_L2   = 6'd15, S_L3   = 6'd16, S_I1   = 6'd17, S_I2   = 6'd18, S_NAT2 = 6'd19,
        S_I3   = 6'd20, S_I4   = 6'd21, S_I5   = 6'd22, S_I6   = 6'd23, S_NAT  = 6'd24,
        S_NAT1 = 6'd25, S_R1   = 6'd26, S_R2   = 6'd27, S_HALT = 6'd28, S_NINV = 6'd29,
        S_CPGO = 6'd30, S_FLD  = 6'd31, S_PS   = 6'd32, S_FG2  = 6'd33, S_FG3  = 6'd34,
        S_FP1  = 6'd35, S_FP2  = 6'd36, S_ARR  = 6'd37, S_ALEN = 6'd38, S_AX   = 6'd39,
        S_AL1  = 6'd40, S_AL2  = 6'd41, S_AS2  = 6'd42, S_ALLOC= 6'd43, S_AH1  = 6'd44,
        S_AZ   = 6'd45, S_V0   = 6'd46, S_V1   = 6'd47, S_V2   = 6'd48, S_N1   = 6'd49,
        S_N2   = 6'd50, S_N3   = 6'd51, S_NRES = 6'd52, S_IO1  = 6'd53, S_IO2  = 6'd54, S_HP   = 6'd55,
        // stack cache miss: write the line back (CWR..CWC), fill it (CFR, CFW)
        S_CWR  = 6'd56, S_CWA  = 6'd57, S_CWB  = 6'd58, S_CWC  = 6'd59, S_CFR  = 6'd60, S_CFW  = 6'd61;

    reg [5:0]  state, ret;
    assign running = state != S_IDLE && state != S_HALT;

    // ---------------- registers ----------------
    reg [22:0] pc, op_pc;
    reg [7:0]  op;
    reg        wpre;                  // wide prefix seen
    reg        wide;                  // current instruction is wide
    reg [31:0] opnd;
    reg [2:0]  nops;
    reg [31:0] cw;                    // code word buffer
    reg [20:0] cwa;
    reg        cwv;

    reg [SA-1:0] sp, lb, fr;
    reg [22:0] meth, cpb;             // current method entry, cp table
    reg [8:0]  cls;

    reg [SA-1:0] rbase, wbase;
    reg [2:0]  rd_n, wr_n;
    reg [1:0]  rj, wj;
    reg        cap, capj, cap1, capj1;   // stack read data arrives two cycles after the address
    reg [5:0]  rd_next, wr_next;
    reg [31:0] t0, t1, t2, t3;
    reg [31:0] r0, r1, r2, r3, r4, r5;
    reg [31:0] f0, f1, f2, f3;

    reg [31:0] md;                    // data word read
    reg [20:0] ent;                   // cp entry word address
    reg [7:0]  tag;
    reg [31:0] mw2, mw3;              // resolved Methodref cache
    reg [7:0]  argslots;
    reg [22:0] code_addr;
    reg [1:0]  rk;                    // return slots
    reg        upc;                   // current invoke is an Rt upcall
    reg [22:0] rt_cp;                 // Rt (class 0): cp table
    reg [20:0] rt_mt;                 //   method table (word address)

    // heap, fields, arrays
    reg [22:0] heap_ptr;
    reg [23:0] heap_lim;                // allocations end below it (Rt.heap)
    reg [SA:0] stk_lim;                 // frames end below it: the thread's stack region
    // the last RESERVE words below stk_lim are kept for throwing a
    // StackOverflowError: the first overflow opens them (ovf) and calls
    // Rt.hwthrow(3); resume (the handler runs) or a new limit closes them
    localparam integer RESERVE = 128;
    reg        ovf;
    wire [SA:0] lim_eff = ovf ? stk_lim : stk_lim - RESERVE[SA:0];
    reg [22:0] faddr;                 // field address / array element address
    reg        fwide;                 // field is long/double
    reg [31:0] ah0, ah1;              // header of the object being allocated
    reg [18:0] agr;                   // its size in granules
    reg [22:0] aaddr;
    reg [19:0] zc, zend;              // word counter for clearing
    reg [22:0] last_arr;              // array length cache
    reg [31:0] last_len;
    reg        lc_valid;

    // the int[] view of the memory passed to Rt: elements start at address 0
    // (ref + 8 wraps), the header holds the loader results and the length
    localparam [22:0] MEM_REF = 23'h7FFFF8;

    // ---------------- stack: SDRAM behind a BSRAM cache ----------------
    // Slot a lives in SDRAM at STACK_BASE + 4a. The BSRAM (pair port: slots
    // addr, addr+1, read data two cycles later) caches CACHE_WORDS slots in
    // direct-mapped 32-slot lines: slot a is at cache address a mod
    // CACHE_WORDS, and the tag RAMs (LUT RAM, asynchronous read) hold the
    // upper address bits of the line held at each index. Every stack access
    // goes through S_RD or S_WR; a miss there (either lane) writes the old
    // line back, fills the new one and retries (S_RD from its first pair,
    // S_WR the same pair; nothing is written before the check). Lines are
    // always written back (no dirty bits): stack lines are nearly always
    // written. At reset every index holds tag 0, i.e. slots 0..CACHE_WORDS-1
    // (contents undefined, like uninitialised stack).
    localparam integer CA = $clog2(CACHE_WORDS);
    localparam integer TW = SA > CA ? SA - CA : 1;    // tag width
    localparam integer NL = CACHE_WORDS / 32;         // lines
    localparam integer IW = CA - 5;                   // line index width

    reg            we0, we1, we0_r, we1_r;
    reg [SA-1:0]   saddr;
    reg [31:0]     wd0, wd1;
    wire [31:0]    rd0, rd1;

    jvm_stack #(.WORDS(CACHE_WORDS)) u_stack (
        .clk(clk), .addr(saddr[CA-1:0]), .we0(we0), .we1(we1),
        .wdata0(wd0), .wdata1(wd1), .rdata0(rd0), .rdata1(rd1));

    reg [TW-1:0]  tga [0:NL-1];          // tag per line index, lane 0 lookup
    reg [TW-1:0]  tgb [0:NL-1];          // the same, lane 1 lookup
    integer ti;
    initial for (ti = 0; ti < NL; ti = ti + 1) begin tga[ti] = 0; tgb[ti] = 0; end

    reg [IW-1:0]  mli;                   // miss: line index
    reg [TW-1:0]  mvt, mnt;              //   tag written back, tag filled
    reg [4:0]     mj;                    //   slot in the line
    reg [5:0]     mret;                  //   S_RD or S_WR
    reg [31:0]    mx1;
    wire [SA-1:0] m_old = ({{SA{1'b0}}, mvt} << CA) | ({{SA{1'b0}}, mli} << 5) | {{SA{1'b0}}, mj};
    wire [SA-1:0] m_new = ({{SA{1'b0}}, mnt} << CA) | ({{SA{1'b0}}, mli} << 5) | {{SA{1'b0}}, mj};
    wire [20:0]   m_old_w = STACK_BASE[22:2] + {{(21-SA){1'b0}}, m_old};
    wire [20:0]   m_new_w = STACK_BASE[22:2] + {{(21-SA){1'b0}}, m_new};

    wire [SA-1:0] sa1   = saddr + 1'b1;
    wire [TW-1:0] stag0 = saddr >> CA;
    wire [TW-1:0] stag1 = sa1 >> CA;
    wire          hit0  = tga[saddr[CA-1:5]] == stag0;
    wire          hit1  = tgb[sa1[CA-1:5]] == stag1;

    wire rd_issue = {1'b0, rj, 1'b0} < {1'b0, rd_n};
    wire wr_last  = {1'b0, wj, 1'b0} + 4'd2 >= {1'b0, wr_n};
    wire need1    = state == S_WR ? we1_r : {1'b0, rj, 1'b1} < {1'b0, rd_n};
    wire smiss    = (state == S_WR || (state == S_RD && rd_issue)) && !(hit0 && (hit1 || !need1));

    always @(*) begin
        we0_r = 1'b0; we1_r = 1'b0;
        saddr = rbase + {rj, 1'b0};
        wd0 = r0; wd1 = r1;
        if (state == S_WR) begin
            saddr = wbase + {wj, 1'b0};
            we0_r = {1'b0, wj, 1'b0} < {1'b0, wr_n};
            we1_r = {1'b0, wj, 1'b1} < {1'b0, wr_n};
            case (wj)
            2'd0:    begin wd0 = r0; wd1 = r1; end
            2'd1:    begin wd0 = r2; wd1 = r3; end
            default: begin wd0 = r4; wd1 = r5; end
            endcase
        end else if (state == S_CWR) begin
            saddr = m_old;                                // read slots mj, mj+1 of the old line
        end else if (state == S_CFW) begin
            saddr = m_new;                                // the filled slot (lane 0)
            we0_r = 1'b1;
            wd0   = md;
        end
    end
    always @(*) begin                                     // nothing is written on a miss
        we0 = we0_r && !smiss;
        we1 = we1_r && !smiss;
    end

    always @(posedge clk)
        if (state == S_CFW && mj == 5'd31) begin
            tga[mli] <= mnt;
            tgb[mli] <= mnt;
        end

    // ---------------- multiplier / divider ----------------
    reg         md_start;
    reg  [1:0]  md_op;
    wire        md_done, md_div0;
    wire [31:0] md_result;

    muldiv u_muldiv (
        .clk(clk), .rst(rst), .start(md_start), .op(md_op), .a(t0), .b(t1),
        .busy(), .done(md_done), .result(md_result), .div0(md_div0));

    // ---------------- code bytes ----------------
    wire       have = cwv && cwa == pc[22:2];
    reg  [7:0] cbyte;
    always @(*)
        case (pc[1:0])
        2'd0: cbyte = cw[7:0];
        2'd1: cbyte = cw[15:8];
        2'd2: cbyte = cw[23:16];
        default: cbyte = cw[31:24];
        endcase

    // operand bytes after the opcode
    function [2:0] opn(input [7:0] o, input w);
        casez (o)
        8'h10, 8'h12, 8'hbc, 8'ha9:                  opn = 3'd1;
        8'h15, 8'h16, 8'h17, 8'h18, 8'h19,
        8'h36, 8'h37, 8'h38, 8'h39, 8'h3a:           opn = w ? 3'd2 : 3'd1;
        8'h84:                                       opn = w ? 3'd4 : 3'd2;
        8'h11, 8'h13, 8'h14, 8'hbb, 8'hbd, 8'hc0, 8'hc1, 8'hc6, 8'hc7: opn = 3'd2;
        8'hc5:                                       opn = 3'd3;
        8'hb9, 8'hba, 8'hc8, 8'hc9:                  opn = 3'd4;
        default:
            if ((o >= 8'h99 && o <= 8'ha8) || (o >= 8'hb2 && o <= 8'hb8)) opn = 3'd2;
            else opn = 3'd0;
        endcase
    endfunction

    // ---------------- decode ----------------
    localparam [2:0] X_NORM = 3'd0, X_LDC = 3'd1, X_INV = 3'd2, X_RET = 3'd3,
                     X_CP   = 3'd4, X_ARR = 3'd5;
    reg        dk_ok, dk_rl, dk_wl;
    reg [2:0]  dk_x;
    reg [2:0]  dk_rn, dk_wn, dk_pop, dk_push;
    reg [15:0] dk_idx;
    wire [15:0] widx = wide ? opnd[15:0] : {8'd0, opnd[7:0]};
    wire [15:0] cpx  = (op == 8'hb9) ? opnd[31:16] : opnd[15:0];   // cp index
    wire        virt = (op == 8'hb6 || op == 8'hb9) && !upc;     // receiver dispatch
    wire [7:0]  g_ld = op - 8'h1a;
    wire [7:0]  g_st = op - 8'h3b;

    always @(*) begin
        dk_ok = 1'b1; dk_rl = 1'b0; dk_wl = 1'b0; dk_x = X_NORM;
        dk_rn = 0; dk_wn = 0; dk_pop = 0; dk_push = 0; dk_idx = widx;
        if (op == 8'h00 || op == 8'ha7 || op == 8'hc8) ;              // nop, goto, goto_w
        else if (op >= 8'h01 && op <= 8'h11) begin                    // constants
            dk_wn = (op == 8'h09 || op == 8'h0a || op == 8'h0e || op == 8'h0f) ? 3'd2 : 3'd1;
            dk_push = dk_wn;
        end else if (op >= 8'h12 && op <= 8'h14) dk_x = X_LDC;
        else if (op >= 8'h15 && op <= 8'h19) begin                    // xload idx
            dk_rl = 1'b1;
            dk_rn = (op == 8'h16 || op == 8'h18) ? 3'd2 : 3'd1;
            dk_wn = dk_rn; dk_push = dk_rn;
        end else if (op >= 8'h1a && op <= 8'h2d) begin                // xload_n
            dk_rl = 1'b1;
            dk_rn = (g_ld[4:2] == 3'd1 || g_ld[4:2] == 3'd3) ? 3'd2 : 3'd1;
            dk_wn = dk_rn; dk_push = dk_rn;
            dk_idx = {14'd0, g_ld[1:0]};
        end else if (op >= 8'h36 && op <= 8'h3a) begin                // xstore idx
            dk_wl = 1'b1;
            dk_rn = (op == 8'h37 || op == 8'h39) ? 3'd2 : 3'd1;
            dk_wn = dk_rn; dk_pop = dk_rn;
        end else if (op >= 8'h3b && op <= 8'h4e) begin                // xstore_n
            dk_wl = 1'b1;
            dk_rn = (g_st[4:2] == 3'd1 || g_st[4:2] == 3'd3) ? 3'd2 : 3'd1;
            dk_wn = dk_rn; dk_pop = dk_rn;
            dk_idx = {14'd0, g_st[1:0]};
        end else case (op)
        8'h57: dk_pop = 3'd1;                                         // pop
        8'h58: dk_pop = 3'd2;                                         // pop2
        8'h59: begin dk_rn = 3'd1; dk_pop = 3'd1; dk_wn = 3'd2; dk_push = 3'd2; end
        8'h5a: begin dk_rn = 3'd2; dk_pop = 3'd2; dk_wn = 3'd3; dk_push = 3'd3; end
        8'h5b: begin dk_rn = 3'd3; dk_pop = 3'd3; dk_wn = 3'd4; dk_push = 3'd4; end
        8'h5c: begin dk_rn = 3'd2; dk_pop = 3'd2; dk_wn = 3'd4; dk_push = 3'd4; end
        8'h5d: begin dk_rn = 3'd3; dk_pop = 3'd3; dk_wn = 3'd5; dk_push = 3'd5; end
        8'h5e: begin dk_rn = 3'd4; dk_pop = 3'd4; dk_wn = 3'd6; dk_push = 3'd6; end
        8'h5f: begin dk_rn = 3'd2; dk_pop = 3'd2; dk_wn = 3'd2; dk_push = 3'd2; end
        8'h60, 8'h64, 8'h68, 8'h6c, 8'h70, 8'h78, 8'h7a, 8'h7c, 8'h7e, 8'h80, 8'h82,
        8'h88:                                                        // binary int ops, l2i
            begin dk_rn = 3'd2; dk_pop = 3'd2; dk_wn = 3'd1; dk_push = 3'd1; end
        8'h74, 8'h91, 8'h92, 8'h93:                                   // ineg, i2b, i2c, i2s
            begin dk_rn = 3'd1; dk_pop = 3'd1; dk_wn = 3'd1; dk_push = 3'd1; end
        8'h85: begin dk_rn = 3'd1; dk_pop = 3'd1; dk_wn = 3'd2; dk_push = 3'd2; end   // i2l
        8'h84: begin                                                  // iinc
            dk_rl = 1'b1; dk_wl = 1'b1; dk_rn = 3'd1; dk_wn = 3'd1;
            dk_idx = wide ? opnd[31:16] : {8'd0, opnd[15:8]};
        end
        8'h99, 8'h9a, 8'h9b, 8'h9c, 8'h9d, 8'h9e, 8'hc6, 8'hc7:     // if<cond>, ifnull
            begin dk_rn = 3'd1; dk_pop = 3'd1; end
        8'h9f, 8'ha0, 8'ha1, 8'ha2, 8'ha3, 8'ha4, 8'ha5, 8'ha6:     // if_icmp, if_acmp
            begin dk_rn = 3'd2; dk_pop = 3'd2; end
        8'hac, 8'had, 8'hae, 8'haf, 8'hb0, 8'hb1: dk_x = X_RET;
        8'hb6, 8'hb7, 8'hb8, 8'hb9: dk_x = X_INV;                     // invokes
        8'hb2, 8'hb3, 8'hb4, 8'hb5, 8'hbb: dk_x = X_CP;              // fields, new
        8'h2e, 8'h2f, 8'h30, 8'h31, 8'h32, 8'h33, 8'h34, 8'h35:       // array loads
            begin dk_x = X_ARR; dk_rn = 3'd2; dk_pop = 3'd2; end
        8'h4f, 8'h51, 8'h53, 8'h54, 8'h55, 8'h56:                     // array stores
            begin dk_x = X_ARR; dk_rn = 3'd3; dk_pop = 3'd3; end
        8'h50, 8'h52:                                                 // lastore, dastore
            begin dk_x = X_ARR; dk_rn = 3'd4; dk_pop = 3'd4; end
        8'hbc, 8'hbd, 8'hbe:                                          // newarray, anewarray, arraylength
            begin dk_x = X_ARR; dk_rn = 3'd1; dk_pop = 3'd1; end
        default: dk_ok = 1'b0;
        endcase
        if (wide && !((op >= 8'h15 && op <= 8'h19) || (op >= 8'h36 && op <= 8'h3a) || op == 8'h84))
            dk_ok = 1'b0;
    end

    // ---------------- execute helpers ----------------
    wire [31:0] inc    = wide ? {{16{opnd[15]}}, opnd[15:0]} : {{24{opnd[7]}}, opnd[7:0]};
    wire [22:0] br_off = (op == 8'hc8) ? opnd[22:0] : {{7{opnd[15]}}, opnd[15:0]};
    wire [31:0] cmp_b  = (op >= 8'h9f && op <= 8'ha6) ? t1 : 32'd0;
    wire        c_eq   = t0 == cmp_b;
    wire        c_lt   = $signed(t0) < $signed(cmp_b);
    reg         taken;
    always @(*)
        case (op)
        8'h99, 8'h9f, 8'ha5, 8'hc6: taken = c_eq;
        8'h9a, 8'ha0, 8'ha6, 8'hc7: taken = !c_eq;
        8'h9b, 8'ha1:               taken = c_lt;
        8'h9c, 8'ha2:               taken = !c_lt;
        8'h9d, 8'ha3:               taken = !c_lt && !c_eq;
        8'h9e, 8'ha4:               taken = c_lt || c_eq;
        8'ha7, 8'hc8:               taken = 1'b1;
        default:                    taken = 1'b0;
        endcase

    // arrays: log2 of the element size (double[] holds floats: 4 bytes)
    reg [1:0] alg;
    always @(*)
        case (op)
        8'h33, 8'h54: alg = 2'd0;                       // byte, boolean
        8'h34, 8'h35, 8'h55, 8'h56: alg = 2'd1;         // char, short
        8'h2f, 8'h50: alg = 2'd3;                       // long
        default: alg = 2'd2;
        endcase
    wire        arr_store = op >= 8'h4f && op <= 8'h56;
    wire        lc_hit    = lc_valid && last_arr == t0[22:0];
    wire [22:0] ea        = t0[22:0] + 23'd8 + (t1[22:0] << alg);
    // newarray: log2 element size of the atype
    wire [1:0]  nlg = (op == 8'hbd) ? 2'd2 :
                      (opnd[7:0] == 8'd4 || opnd[7:0] == 8'd8) ? 2'd0 :
                      (opnd[7:0] == 8'd5 || opnd[7:0] == 8'd9) ? 2'd1 :
                      (opnd[7:0] == 8'd11) ? 2'd3 : 2'd2;
    wire [34:0] nbytes = ({3'd0, t0} << nlg) + 35'd15;   // + header + rounding
    wire [31:0] ngr    = nbytes[34:3];                    // granules
    wire [18:0] ogr    = (mw2[15:0] + 17'd3) >> 1;        // new: granules of 2 + slots words

    // invoke: frame of the callee (computed from the method entry)
    wire [16:0] new_lb  = {{(17-SA){1'b0}}, sp} - {9'd0, argslots};
    wire [16:0] new_fr  = new_lb + {1'b0, md[15:0]};
    wire [16:0] new_top = new_fr + 17'd4 + {1'b0, md[31:16]};
    wire [16:0] lim17   = lim_eff;                        // zero-extended (SA up to 16)
    wire [15:0] lb16    = lb, fr16 = fr;

    // ---------------- helpers ----------------
    task mrd(input [20:0] a, input [5:0] r);
        begin
            d_req  <= 1'b1;
            d_we   <= 1'b0;
            d_addr <= a;
            ret    <= r;
            state  <= S_MEM;
        end
    endtask

    task mwr(input [20:0] a, input [31:0] v, input [3:0] m, input [5:0] r);
        begin
            d_req   <= 1'b1;
            d_we    <= 1'b1;
            d_addr  <= a;
            d_wdata <= v;
            d_wmask <= m;
            ret     <= r;
            state   <= S_MEM;
        end
    endtask

    task push(input [2:0] k);                 // r0 (r1) at sp, then fetch
        begin
            sp <= sp + k;
            stk_wr(sp, k, S_FETCH);
        end
    endtask

    // a stack access in S_RD/S_WR missed: bring in the line of the lane that missed
    task stk_miss(input [5:0] r);
        begin
            mret <= r;
            mj   <= 5'd0;
            if (!hit0) begin
                mli <= saddr[CA-1:5];
                mvt <= tga[saddr[CA-1:5]];
                mnt <= stag0;
            end else begin
                mli <= sa1[CA-1:5];
                mvt <= tgb[sa1[CA-1:5]];
                mnt <= stag1;
            end
            state <= S_CWR;
        end
    endtask

    task stk_rd(input [SA-1:0] base, input [2:0] cnt_, input [5:0] nxt);
        begin
            rbase   <= base;
            rd_n    <= cnt_;
            rj      <= 0;
            cap     <= 1'b0;
            cap1    <= 1'b0;
            rd_next <= nxt;
            state   <= S_RD;
        end
    endtask

    task stk_wr(input [SA-1:0] base, input [2:0] cnt_, input [5:0] nxt);
        begin
            wbase   <= base;
            wr_n    <= cnt_;
            wj      <= 0;
            wr_next <= nxt;
            state   <= S_WR;
        end
    endtask

    // call Rt method idx with nargs argument slots from r0.. pushed first
    task upcall(input [8:0] idx, input [2:0] nargs);
        begin
            mw2 <= {9'd0, rt_mt + {9'd0, idx, 3'b000}, 2'b00};
            mw3 <= {9'd0, rt_cp};
            upc <= 1'b1;
            sp  <= sp + nargs;
            stk_wr(sp, nargs, S_I3);
        end
    endtask

    // runtime error: Rt.hwthrow(code) throws the matching exception (or
    // panics if its class is not loaded); pc - 1 is inside the instruction
    task hwexc(input [3:0] code);
        begin
            r0 <= {28'd0, code};
            pc <= op_pc + 1'b1;
            upcall(T_HWTHROW, 3'd1);
        end
    endtask

    task stop(input [3:0] code);
        begin
            panic    <= code;
            panic_op <= op;
            panic_pc <= op_pc;
            halted   <= 1'b1;
            state    <= S_HALT;
        end
    endtask

    // ---------------- main FSM ----------------
    always @(posedge clk) begin
        md_start  <= 1'b0;
        out_valid <= 1'b0;
        irq_ack   <= 1'b0;
        if (rst) begin
            state  <= S_IDLE;
            io_req <= 1'b0;
            i_req  <= 1'b0;
            d_req  <= 1'b0;
            d_we   <= 1'b0;
            cwv    <= 1'b0;
            heap_ptr <= HEAP_BASE;
            heap_lim <= HEAP_END;
            stk_lim  <= STACK_WORDS;
            ovf      <= 1'b0;
            lc_valid <= 1'b0;
            halted <= 1'b0;
            panic  <= 0;
            wide   <= 1'b0;
            wpre   <= 1'b0;
            op     <= 0;
            op_pc  <= 0;
        end else begin
            // code word fetch (in S_FETCH / S_OPND)
            if (i_req && i_ack) begin
                i_req <= 1'b0;
                cw    <= i_rdata;
                cwa   <= i_addr;
                cwv   <= 1'b1;
            end

            case (state)
            S_IDLE:                                           // memory view header
                if (start) mwr(MEM_REF[22:2], {static_used, class_count}, 4'hF, S_B1);

            S_MEM:
                if (d_ack) begin
                    d_req <= 1'b0;
                    d_we  <= 1'b0;
                    md    <= d_rdata;
                    state <= ret;
                end

            // ---------- boot: call Rt.start(mem) as the bottom frame ----------
            S_B1: mwr(MEM_REF[22:2] + 1'b1, 32'h0020_0000, 4'hF, S_B2);   // length
            S_B2: mrd(CLASS_TAB[22:2], S_B3);                 // class 0 record
            S_B3: begin
                rt_mt <= md[22:2];
                mrd(md[22:2] + 21'd2, S_B4);
            end
            S_B4: begin
                rt_cp <= md[22:0];
                mrd(rt_mt + 21'd9, S_B5);
                sp   <= 0;
                lb   <= 0;
                fr   <= 0;
                pc   <= 0;                                    // return to pc 0: halt
                cls  <= 0;
                meth <= 0;
            end
            S_B5: begin
                rt_mt <= md[22:2];
                cpb   <= md[22:0];                            // (any non-zero)
                r0    <= {9'd0, MEM_REF};
                mw2   <= {9'd0, md[22:2] + {9'd0, T_START, 3'b000}, 2'b00};
                mw3   <= {9'd0, rt_cp};
                upc   <= 1'b1;
                sp    <= 1;
                stk_wr(0, 3'd1, S_I3);
            end

            // ---------- fetch ----------
            S_FETCH:
                if (irq && !wpre && !irq_ack && !ovf) begin           // tick: Rt.tick(), then this
                    irq_ack <= 1'b1;                          // instruction (pc unchanged)
                    upcall(T_TICK, 3'd0);
                end else if (have) begin
                    pc <= pc + 1'b1;
                    if (!wpre) op_pc <= pc;
                    if (cbyte == 8'hc4 && !wpre) wpre <= 1'b1;
                    else begin
                        op    <= cbyte;
                        upc   <= 1'b0;
                        wide  <= wpre;
                        wpre  <= 1'b0;
                        opnd  <= 0;
                        nops  <= opn(cbyte, wpre);
                        state <= opn(cbyte, wpre) == 0 ? S_DEC : S_OPND;
                    end
                end else if (!i_req) begin
                    i_req  <= 1'b1;
                    i_addr <= pc[22:2];
                end
            S_OPND:
                if (have) begin
                    pc   <= pc + 1'b1;
                    opnd <= {opnd[23:0], cbyte};
                    nops <= nops - 1'b1;
                    if (nops == 1) state <= S_DEC;
                end else if (!i_req) begin
                    i_req  <= 1'b1;
                    i_addr <= pc[22:2];
                end

            // ---------- decode ----------
            S_DEC: begin
                if (!dk_ok) begin
                    if (trap_idx(op) == 0 || wide) stop(4'd1);
                    else if (op == 8'hc5 && (opnd[7:0] < 8'd2 || opnd[7:0] > 8'd4)) stop(4'd1);
                    else if (opn(op, 1'b0) != 0) begin        // Rt trap (operands,
                        r0 <= {9'd0, MEM_REF};                //   mem, operand bytes, cp)
                        r1 <= opnd;
                        r2 <= {9'd0, cpb};
                        // multianewarray: Rt.multianewarray<dims> (2..4)
                        upcall(trap_idx(op) + (op == 8'hc5 ? {6'd0, opnd[2:0]} - 9'd2 : 9'd0), 3'd3);
                    end else upcall(trap_idx(op), 3'd0);      // Rt trap (operands)
                end else case (dk_x)
                X_NORM, X_ARR: begin
                    rbase   <= dk_rl ? lb + dk_idx[SA-1:0] : sp - dk_pop;
                    wbase   <= dk_wl ? lb + dk_idx[SA-1:0] : sp - dk_pop;
                    rd_n    <= dk_rn;
                    wr_n    <= dk_wn;
                    rj      <= 0;
                    cap     <= 1'b0;
                    cap1    <= 1'b0;
                    rd_next <= (dk_x == X_ARR) ? S_ARR : S_EX;
                    sp      <= sp - dk_pop + dk_push;
                    state   <= S_RD;
                end
                X_LDC: begin
                    ent <= cpb[22:2] + {(op == 8'h12) ? {8'd0, opnd[7:0]} : opnd[15:0], 2'b00};
                    mrd(cpb[22:2] + {(op == 8'h12) ? {8'd0, opnd[7:0]} : opnd[15:0], 2'b00}, S_L1);
                end
                X_INV, X_CP: begin                           // resolved cache w2 (w3)
                    ent <= cpb[22:2] + {cpx, 2'b00};
                    mrd(cpb[22:2] + {cpx, 2'b10}, S_I1);
                end
                default: begin                                // returns: frame record first
                    rk <= (op == 8'had || op == 8'haf) ? 2'd2 : (op == 8'hb1) ? 2'd0 : 2'd1;
                    stk_rd(fr, 3'd4, S_R1);
                end
                endcase
            end

            // ---------- stack read: rd_n slots from rbase into t0.. ----------
            S_RD: if (smiss) stk_miss(S_RD);
            else begin
                if (cap) begin
                    if (capj) begin t2 <= rd0; t3 <= rd1; end
                    else      begin t0 <= rd0; t1 <= rd1; end
                end
                cap1  <= rd_issue;
                capj1 <= rj[0];
                cap   <= cap1;
                capj  <= capj1;
                if (rd_issue) rj <= rj + 1'b1;
                else if (!cap1) state <= rd_next;
            end

            // ---------- stack write: wr_n slots from wbase ----------
            S_WR: if (smiss) stk_miss(S_WR);
            else begin
                wj <= wj + 1'b1;
                if (wr_last) state <= wr_next;
            end

            // ---------- stack cache miss (see the stack section) ----------
            S_CWR: state <= S_CWA;                            // read slots mj, mj+1
            S_CWA: state <= S_CWB;
            S_CWB: begin
                mx1 <= rd1;
                mwr(m_old_w, rd0, 4'hF, S_CWC);
            end
            S_CWC: begin
                mj <= mj + 5'd2;
                mwr(m_old_w + 1'b1, mx1, 4'hF, mj == 5'd30 ? S_CFR : S_CWR);
            end
            S_CFR: mrd(m_new_w, S_CFW);
            S_CFW: begin                                      // md is written (lane 0)
                mj <= mj + 1'b1;
                if (mj != 5'd31) state <= S_CFR;
                else begin                                    // tags: separate block
                    state <= mret;
                    rj    <= 0;
                    cap   <= 1'b0;
                    cap1  <= 1'b0;
                end
            end

            // ---------- execute ----------
            S_EX: begin
                r0 <= t0; r1 <= t1;
                wr_next <= S_FETCH;
                wj      <= 0;
                state   <= (wr_n == 0) ? S_FETCH : S_WR;
                if (taken) pc <= op_pc + br_off;
                case (op)
                8'h01: r0 <= 32'd0;
                8'h02, 8'h03, 8'h04, 8'h05, 8'h06, 8'h07, 8'h08: r0 <= {24'd0, op} - 32'd3;
                8'h09, 8'h0a: begin r0 <= {31'd0, op[0]^1'b1}; r1 <= 32'd0; end
                8'h0b: r0 <= 32'h0000_0000;
                8'h0c: r0 <= 32'h3f80_0000;
                8'h0d: r0 <= 32'h4000_0000;
                8'h0e: begin r0 <= 32'h0000_0000; r1 <= 32'd0; end
                8'h0f: begin r0 <= 32'h3f80_0000; r1 <= 32'd0; end
                8'h10: r0 <= {{24{opnd[7]}}, opnd[7:0]};
                8'h11: r0 <= {{16{opnd[15]}}, opnd[15:0]};
                8'h59: r1 <= t0;                                          // dup
                8'h5a: begin r0 <= t1; r1 <= t0; r2 <= t1; end            // dup_x1
                8'h5b: begin r0 <= t2; r1 <= t0; r2 <= t1; r3 <= t2; end  // dup_x2
                8'h5c: begin r2 <= t0; r3 <= t1; end                      // dup2
                8'h5d: begin r0 <= t1; r1 <= t2; r2 <= t0; r3 <= t1; r4 <= t2; end
                8'h5e: begin r0 <= t2; r1 <= t3; r2 <= t0; r3 <= t1; r4 <= t2; r5 <= t3; end
                8'h5f: begin r0 <= t1; r1 <= t0; end                      // swap
                8'h60: r0 <= t0 + t1;
                8'h64: r0 <= t0 - t1;
                8'h68, 8'h6c, 8'h70: begin                                // imul, idiv, irem
                    md_start <= 1'b1;
                    md_op    <= (op == 8'h68) ? 2'd0 : (op == 8'h6c) ? 2'd1 : 2'd2;
                    state    <= S_MD;
                end
                8'h74: r0 <= 32'd0 - t0;
                8'h78: r0 <= t0 << t1[4:0];
                8'h7a: r0 <= $signed(t0) >>> t1[4:0];
                8'h7c: r0 <= t0 >> t1[4:0];
                8'h7e: r0 <= t0 & t1;
                8'h80: r0 <= t0 | t1;
                8'h82: r0 <= t0 ^ t1;
                8'h84: r0 <= t0 + inc;                                    // iinc
                8'h85: r1 <= {32{t0[31]}};                                // i2l
                8'h91: r0 <= {{24{t0[7]}}, t0[7:0]};
                8'h92: r0 <= {16'd0, t0[15:0]};
                8'h93: r0 <= {{16{t0[15]}}, t0[15:0]};
                default: ;                                                // loads, stores, l2i, branches
                endcase
            end
            S_MD:
                if (md_done) begin
                    if (md_div0) hwexc(4'd2);
                    else begin
                        r0    <= md_result[31:0];
                        state <= S_WR;
                    end
                end

            // ---------- ldc, ldc_w, ldc2_w ----------
            S_L1: begin                                       // String: w2 = the object
                tag <= md[31:24];
                mrd(ent + ((md[31:24] == 8'd8) ? 21'd2 : 21'd1), S_L2);
            end
            S_L2:
                case (tag)
                8'd3, 8'd4: begin r0 <= md; sp <= sp + 1'b1; stk_wr(sp, 3'd1, S_FETCH); end
                8'd8:
                    if (md == 0) begin                        // not created yet:
                        r0 <= {9'd0, MEM_REF};                // Rt.resolve(mem, entry, cp),
                        r1 <= {9'd0, ent, 2'b00};             // then execute it again
                        r2 <= {9'd0, cpb};
                        pc <= op_pc;
                        upcall(T_RESOLVE, 3'd3);
                    end else begin
                        r0 <= md;
                        sp <= sp + 1'b1;
                        stk_wr(sp, 3'd1, S_FETCH);
                    end
                8'd5:       begin r1 <= md; mrd(ent + 21'd2, S_L3); end    // high, then low
                8'd6:       begin r1 <= 32'd0; mrd(ent + 21'd3, S_L3); end // value as float
                8'd7: begin                                   // Foo.class: Rt.ldcClass
                    r0 <= {9'd0, MEM_REF};                    // (mem, entry, cp) returns
                    r1 <= {9'd0, ent, 2'b00};                 // the Class object
                    r2 <= {9'd0, cpb};
                    upcall(T_LDCCLASS, 3'd3);
                end
                default:    stop(4'd5);
                endcase
            S_L3: begin
                r0 <= md;
                sp <= sp + 2'd2;
                stk_wr(sp, 3'd2, S_FETCH);
            end

            // ---------- cp cache (invokes, fields, new) ----------
            S_I1:
                if (md == 0) begin                            // unresolved:
                    r0 <= {9'd0, MEM_REF};                    // Rt.resolve(mem, entry, cp),
                    r1 <= {9'd0, ent, 2'b00};                 // then execute it again
                    r2 <= {9'd0, cpb};
                    pc <= op_pc;
                    upcall(T_RESOLVE, 3'd3);
                end else begin
                    mw2 <= md;
                    if (op >= 8'hb6 && op <= 8'hb9) mrd(ent + 21'd3, S_I2);
                    else state <= S_CPGO;
                end
            S_I2: begin
                mw3   <= md;
                state <= S_I3;
            end
            S_I3:
                if (mw2 == 32'hFFFF_FFFF) state <= S_NAT;
                else mrd(mw2[22:2] + 21'd1, S_I4);            // {desc, ret char, arg slots}
            S_I4: begin
                argslots <= md[7:0] + ((op == 8'hb7 || virt) && !upc ? 8'd1 : 8'd0);  // receiver
                if (virt) state <= S_V0;
                else mrd(mw2[22:2] + 21'd2, S_I5);            // code address
            end
            // invokevirtual / invokeinterface: the cache is valid for the
            // receiver class in w3[31:23] (1FF: any array); on a miss Rt.dispatch(mem, entry,
            // cp, receiver) refills it and the instruction runs again
            S_V0: stk_rd(sp - {{(SA-8){1'b0}}, argslots}, 3'd1, S_V1);
            S_V1:
                if (t0 == 0) hwexc(4'd10);
                else mrd(t0[22:2], S_V2);                     // receiver header
            S_V2:
                // (arrays: cached as receiver class 1FF, all their methods are Object's)
                if ((md[30] ? 9'h1FF : md[26:18]) == mw3[31:23]) mrd(mw2[22:2] + 21'd2, S_I5);
                else begin
                    r0 <= {9'd0, MEM_REF};
                    r1 <= {9'd0, ent, 2'b00};
                    r2 <= {9'd0, cpb};
                    r3 <= t0;
                    pc <= op_pc;
                    upcall(T_DISPATCH, 3'd4);
                end
            S_I5: begin
                code_addr <= md[22:0];
                mrd(mw2[22:2] + 21'd3, S_I6);                 // {max_stack, max_locals}
            end
            S_I6:
                if (code_addr == 0) stop(4'd4);
                else if (new_top > lim17) begin
                    if (ovf) stop(4'd3);                      // overflow while throwing
                    else begin
                        ovf <= 1'b1;
                        hwexc(4'd3);
                    end
                end
                else begin
                    r0   <= {cls, pc};
                    r1   <= {lb16, fr16};
                    r2   <= {9'd0, meth};
                    r3   <= {9'd0, cpb};
                    lb   <= new_lb[SA-1:0];
                    fr   <= new_fr[SA-1:0];
                    sp   <= new_fr[SA-1:0] + 3'd4;
                    pc   <= code_addr;
                    meth <= mw2[22:0];
                    cpb  <= mw3[22:0];
                    cls  <= mw2[31:23];
                    stk_wr(new_fr[SA-1:0], 3'd4, S_FETCH);
                end

            // ---------- natives ----------
            S_NAT:
                case (mw3[31:23])
                N_UART_WRITE: begin
                    sp <= sp - 1'b1;
                    stk_rd(sp - 1'b1, 3'd1, S_NAT1);
                end
                N_OBJECT_INIT: begin                          // pop the receiver
                    sp    <= sp - 1'b1;
                    state <= S_FETCH;
                end
                N_RT_PACK: state <= S_FETCH;                  // (lo, hi) is the long
                N_RT_PANIC: begin
                    sp <= sp - 1'b1;
                    stk_rd(sp - 1'b1, 3'd1, S_NAT2);
                end
                N_RT_INVOKE: begin                            // (m2, m3); args below
                    sp <= sp - 2'd2;
                    stk_rd(sp - 2'd2, 3'd2, S_NINV);
                end
                N_RT_MEM: begin                               // the int[] memory view
                    r0 <= {9'd0, MEM_REF};
                    push(3'd1);
                end
                N_RT_FRAME: begin                             // fr of the caller
                    r0 <= {{(32-SA){1'b0}}, fr};
                    push(3'd1);
                end
                N_RT_STK: begin                               // stk(slot) -> value
                    sp <= sp - 1'b1;
                    stk_rd(sp - 1'b1, 3'd1, S_N1);
                end
                N_RT_STKW: begin                              // stkw(slot, value)
                    sp <= sp - 2'd2;
                    stk_rd(sp - 2'd2, 3'd2, S_N3);
                end
                N_RT_RESUME: stk_rd(sp - 3'd4, 3'd4, S_NRES); // (cls|pc, lb|fr, meth, cp)
                N_RT_HEAP: begin                              // heap(op, value) -> old
                    sp <= sp - 2'd2;
                    stk_rd(sp - 2'd2, 3'd2, S_HP);
                end
                N_IO_IO: begin                                // io(addr, value) -> int
                    sp <= sp - 2'd2;
                    stk_rd(sp - 2'd2, 3'd2, S_IO1);
                end
                default: stop(4'd6);
                endcase
            S_NAT2: stop(t0[3:0]);
            S_HP: begin                                       // op[2]: stack limit, op[0]: heap
                r0 <= t0[2] ? {{(31-SA){1'b0}}, stk_lim}      //   limit (else pointer), op[1]: write
                    : t0[0] ? {8'd0, heap_lim} : {9'd0, heap_ptr};
                if (t0[1] && t0[2]) begin
                    stk_lim <= t1[SA:0];
                    ovf     <= 1'b0;
                end
                if (t0[1] && !t0[2] && t0[0]) heap_lim <= t1[23:0];
                if (t0[1] && !t0[2] && !t0[0]) heap_ptr <= t1[22:0];
                push(3'd1);
            end
            S_IO1: begin
                io_addr  <= t0[7:0];
                io_wdata <= t1;
                io_req   <= 1'b1;
                state    <= S_IO2;
            end
            S_IO2:
                if (io_ack) begin
                    io_req <= 1'b0;
                    r0     <= io_rdata;
                    push(3'd1);
                end
            S_N1: stk_rd(t0[SA-1:0], 3'd1, S_N2);
            S_N2: begin
                r0 <= t0;
                push(3'd1);
            end
            S_N3: begin
                r0 <= t1;
                stk_wr(t0[SA-1:0], 3'd1, S_FETCH);
            end
            S_NRES: begin                                     // continue in another frame
                pc   <= t0[22:0];                             // (an exception handler; the
                cls  <= t0[31:23];                            // exception is already at fr+4)
                lb   <= t1[16+SA-1:16];
                fr   <= t1[SA-1:0];
                sp   <= t1[SA-1:0] + 3'd5;
                meth <= t2[22:0];
                cpb  <= t3[22:0];
                ovf  <= 1'b0;                                 // back below the limit
                state <= S_FETCH;
            end
            S_NINV: begin
                mw2   <= t0;
                mw3   <= t1;
                state <= S_I3;
            end
            S_NAT1:
                if (out_ready) begin
                    out_valid <= 1'b1;
                    out_byte  <= t0[7:0];
                    state     <= S_FETCH;
                end

            // ---------- returns ----------
            S_R1: begin
                f0 <= t0; f1 <= t1; f2 <= t2; f3 <= t3;
                stk_rd(sp - rk, {1'b0, rk}, S_R2);
            end
            S_R2:
                if (f0[22:0] == 0) stop(4'd0);                // main returned
                else begin
                    r0   <= t0;
                    r1   <= t1;
                    sp   <= lb + rk;
                    pc   <= f0[22:0];
                    cls  <= f0[31:23];
                    lb   <= f1[16+SA-1:16];
                    fr   <= f1[SA-1:0];
                    meth <= f2[22:0];
                    cpb  <= f3[22:0];
                    stk_wr(lb, {1'b0, rk}, S_FETCH);
                end

            // ---------- fields and new (mw2 = resolved cache) ----------
            S_CPGO: begin
                fwide <= mw2[30];
                faddr <= mw2[22:0];
                case (op)
                8'hb2: mrd(mw2[22:2], S_FG2);                                 // getstatic
                8'hb3: begin                                                  // putstatic
                    sp <= sp - (mw2[30] ? 2'd2 : 2'd1);
                    stk_rd(sp - (mw2[30] ? 2'd2 : 2'd1), mw2[30] ? 3'd2 : 3'd1, S_PS);
                end
                8'hb4: begin                                                  // getfield
                    sp <= sp - 1'b1;
                    stk_rd(sp - 1'b1, 3'd1, S_FLD);
                end
                8'hb5: begin                                                  // putfield
                    sp <= sp - (mw2[30] ? 2'd3 : 2'd2);
                    stk_rd(sp - (mw2[30] ? 2'd3 : 2'd2), mw2[30] ? 3'd3 : 3'd2, S_FLD);
                end
                default: begin                                                // new
                    ah0   <= {3'b000, 2'd2, mw2[24:16], ogr[17:0]};
                    ah1   <= 32'd0;
                    agr   <= ogr;
                    state <= S_ALLOC;
                end
                endcase
            end
            S_PS: begin
                r0    <= t0;
                r1    <= t1;
                state <= S_FP1;
            end
            S_FLD:                                            // t0 = object
                if (t0 == 0) hwexc(4'd10);
                else if (op == 8'hb4) begin
                    faddr <= t0[22:0] + faddr;
                    mrd(t0[22:2] + faddr[22:2], S_FG2);
                end else begin
                    faddr <= t0[22:0] + faddr;
                    r0    <= t1;
                    r1    <= t2;
                    state <= S_FP1;
                end
            S_FG2: begin
                r0 <= md;
                if (fwide) mrd(faddr[22:2] + 1'b1, S_FG3);
                else push(3'd1);
            end
            S_FG3: begin
                r1 <= md;
                push(3'd2);
            end
            S_FP1: mwr(faddr[22:2], r0, 4'hF, fwide ? S_FP2 : S_FETCH);
            S_FP2: mwr(faddr[22:2] + 1'b1, r1, 4'hF, S_FETCH);

            // ---------- arrays (operands in t0.., already popped) ----------
            S_ARR:
                case (op)
                8'hbc, 8'hbd:                                 // newarray, anewarray: t0 = count
                    if (t0[31]) hwexc(4'd9);
                    else if (ngr[31:18] != 0) stop(4'd8);
                    else begin
                        ah0   <= {1'b0, 1'b1, op == 8'hbd, nlg,
                                  op == 8'hbd ? 9'h1FF : {1'b0, opnd[7:0]}, ngr[17:0]};
                        ah1   <= t0;
                        agr   <= ngr[18:0];
                        state <= S_ALLOC;
                    end
                default:                                      // arraylength, loads, stores
                    if (t0 == 0) hwexc(4'd10);
                    else if (lc_hit) state <= S_AX;
                    else mrd(t0[22:2] + 1'b1, S_ALEN);
                endcase
            S_ALEN: begin
                last_arr <= t0[22:0];
                last_len <= md;
                lc_valid <= 1'b1;
                state    <= S_AX;
            end
            S_AX:
                if (op == 8'hbe) begin                        // arraylength
                    r0 <= last_len;
                    push(3'd1);
                end else if (t1 >= last_len) hwexc(4'd11);    // unsigned: negative index too
                else begin
                    faddr <= ea;
                    if (!arr_store) mrd(ea[22:2], S_AL1);
                    else case (op)
                    8'h54: mwr(ea[22:2], {4{t2[7:0]}}, 4'b0001 << ea[1:0], S_FETCH);
                    8'h55, 8'h56: mwr(ea[22:2], {2{t2[15:0]}}, ea[1] ? 4'b1100 : 4'b0011, S_FETCH);
                    8'h50: mwr(ea[22:2], t2, 4'hF, S_AS2);   // lastore: low, high
                    default: mwr(ea[22:2], t2, 4'hF, S_FETCH);
                    endcase
                end
            S_AL1:
                case (op)
                8'h2f: begin r0 <= md; mrd(faddr[22:2] + 1'b1, S_AL2); end   // laload
                8'h31: begin r0 <= md; r1 <= 32'd0; push(3'd2); end         // daload
                8'h33: begin                                                 // baload
                    case (faddr[1:0])
                    2'd0: r0 <= {{24{md[7]}},  md[7:0]};
                    2'd1: r0 <= {{24{md[15]}}, md[15:8]};
                    2'd2: r0 <= {{24{md[23]}}, md[23:16]};
                    default: r0 <= {{24{md[31]}}, md[31:24]};
                    endcase
                    push(3'd1);
                end
                8'h34: begin r0 <= {16'd0, faddr[1] ? md[31:16] : md[15:0]}; push(3'd1); end
                8'h35: begin
                    r0 <= faddr[1] ? {{16{md[31]}}, md[31:16]} : {{16{md[15]}}, md[15:0]};
                    push(3'd1);
                end
                default: begin r0 <= md; push(3'd1); end
                endcase
            S_AL2: begin
                r1 <= md;
                push(3'd2);
            end
            S_AS2: mwr(faddr[22:2] + 1'b1, t3, 4'hF, S_FETCH);

            // ---------- allocation: ah0, ah1, agr granules, zeroed ----------
            S_ALLOC:
                if ({1'b0, heap_ptr} + {2'd0, agr, 3'd0} > heap_lim) begin
                    // Rt.allocFail(granules) makes room (GC) or panics, then
                    // the instruction runs again; newarray/anewarray get
                    // their popped count back below the argument
                    pc <= op_pc;
                    if (op == 8'hbc || op == 8'hbd) begin
                        r0 <= ah1;
                        r1 <= {13'd0, agr};
                        upcall(T_ALLOC, 3'd2);
                    end else begin
                        r0 <= {13'd0, agr};
                        upcall(T_ALLOC, 3'd1);
                    end
                end else begin
                    aaddr    <= heap_ptr;
                    heap_ptr <= heap_ptr + {1'b0, agr, 3'd0};
                    zc       <= 20'd2;
                    zend     <= {agr, 1'b0};
                    mwr(heap_ptr[22:2], ah0, 4'hF, S_AH1);
                end
            S_AH1: mwr(aaddr[22:2] + 1'b1, ah1, 4'hF, S_AZ);
            S_AZ:
                if (zc >= zend) begin
                    r0 <= {9'd0, aaddr};
                    push(3'd1);
                end else begin
                    zc <= zc + 1'b1;
                    mwr(aaddr[22:2] + {1'b0, zc}, 32'd0, 4'hF, S_AZ);
                end

            S_HALT: ;
            default: state <= S_HALT;
            endcase
        end
    end
endmodule
