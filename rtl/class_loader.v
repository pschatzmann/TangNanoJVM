// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Streaming hardware class-file loader (JVMS chapter 4, tags as in TinyJVM
// ClassParser.h). Each class is read once from the byte stream
// (byte_src_mux): the raw bytes are copied to the SDRAM class area and the
// index tables below are built alongside. The layout is documented in
// docs/MEMORY_MAP.md ("Class area"); tools/loader_ref.py decodes and checks it.
//
// All addresses are SDRAM byte addresses; multi-word tables are 16-byte
// aligned (two entries per 32-byte cache line).
//
//   class table   CLASS_TAB + 8*id: w0 class record address, w1 class name hash
//                 (the resolver scans the hashes)
//   class record  16 words, see "record" below
//   raw bytes     the .class file verbatim (code is fetched from here)
//   cp table      16 bytes per cp index:
//                   w0 {tag[7:0], abs byte address of the data after the tag}
//                   w1 tag 1: {16'b0, length}      3/4: value
//                      5/6: high word              7/8/16: index
//                      9/10/11/12/17/18: {a, b}    15: {kind, index}
//                   w2 tag 1: {first char, return char, return slots, arg slots}
//                      5/6: low word               others: 0 (resolved cache)
//                   w3 tag 1: djb2a hash of the bytes  6: value as float
//                      others: 0 (resolved cache)
//   iface table   one word per interface: cp class index
//   field table   16 bytes per field:
//                   w0 {access, name_idx}  w1 {desc_idx, ConstantValue idx}
//                   w2 {type char, 0, slot}  (static: static slot index,
//                       instance: slot in this class, superclass not added)
//                   w3 name hash ^ rotl(desc hash, 16)
//   ref bitmap    1 bit per instance slot of this class (1 = reference)
//   method table  32 bytes per method:
//                   w0 {access, name_idx}
//                   w1 {desc_idx, ret char, arg slots}   (receiver not counted)
//                   w2 code byte address (0: no Code attribute)
//                   w3 {max_stack, max_locals}
//                   w4 code length
//                   w5 exception table byte address (first entry)
//                   w6 {exception entries, ret slots[7:0], 8'b0}
//                   w7 name hash ^ rotl(desc hash, 16)
//   record        r0 raw base   r1 raw length   r2 cp base
//                 r3 {cp count, access}         r4 {this idx, super idx}
//                 r5 {interface count, 16'b0}   r6 iface base
//                 r7 field base                 r8 {field count, instance slots}
//                 r9 method base                r10 {method count, clinit index+1}
//                 r11 {static slots, first static slot}
//                 r12 ref bitmap base           r13 class name hash
//                 r14, r15 0: filled by the resolver at link time
//                 (super class id/state, instance slot base)
//
// Superclass layout is resolved later (tinyjvm.Rt.resolve): field slots and the
// bitmap here are relative to this class only.
//
// Control: start_image loads [u32 len][class]... up to [u32 0] (ROM image,
// tools/pack_classes.py); start_one loads one class of one_len bytes
// (ClassLoader.defineClass0). Allocation pointers persist between loads.
// error codes: 1 bad magic, 2 unknown constant-pool tag, 3 class length
// does not match its content, 4 class area full, 5 too many classes,
// 6 too many static slots.
module class_loader #(
    parameter [22:0]  CLASS_TAB   = 23'h001000,
    parameter [22:0]  CLASS_HEAP  = 23'h002000,
    parameter [22:0]  CLASS_END   = 23'h300000,   // 3 MB class area (docs/MEMORY_MAP.md)
    parameter integer MAX_CLASSES = 512,
    parameter integer MAX_STATICS = 16384
) (
    input  wire        clk,
    input  wire        rst,

    input  wire        start_image,
    input  wire        start_one,
    input  wire [22:0] one_len,
    output wire        busy,
    output reg         done,          // one cycle at the end of a load
    output reg  [3:0]  error,         // 0 = ok; valid with done
    output reg  [15:0] last_id,       // id of the last class loaded
    output reg  [15:0] class_count,
    output reg  [15:0] static_used,   // static slots allocated
    output reg  [22:0] cursor,        // next free byte in the class area

    // byte stream
    input  wire [7:0]  in_data,
    input  wire        in_valid,
    output wire        in_ready,

    // mem_bridge data port
    output reg         d_req,
    output reg         d_we,
    output reg  [20:0] d_addr,
    output reg  [31:0] d_wdata,
    output wire [3:0]  d_wmask,
    input  wire        d_ack,
    input  wire [31:0] d_rdata
);
    assign d_wmask = 4'hF;

    localparam [31:0] H_CODE     = 32'h7c813d48;   // djb2a("Code")
    localparam [31:0] H_CONSTVAL = 32'h1050aaf0;   // djb2a("ConstantValue")
    localparam [31:0] H_CLINIT   = 32'h2e6819d2;   // djb2a("<clinit>")

    // Area notes: entry words are generated from parse registers when they
    // are written (no entry buffer), table entries use a running pointer,
    // and allocation, cp reads and raw addresses each share one adder.

    // ------------------------------------------------------------------
    // States
    // ------------------------------------------------------------------
    localparam [5:0]
        S_IDLE      = 6'd0,  S_IMG_LEN   = 6'd1,  S_MAGIC     = 6'd2,
        S_VER       = 6'd3,  S_CPCOUNT   = 6'd4,  S_CP_TAG    = 6'd5,
        S_CP_ULEN   = 6'd6,  S_CP_UBYTES = 6'd7,  S_CP_DATA   = 6'd8,
        S_CP_DATA2  = 6'd9,  S_CP_D2F    = 6'd10, S_CP_EMIT   = 6'd11,
        S_ACCESS    = 6'd12, S_THIS      = 6'd13, S_SUPER     = 6'd14,
        S_ICOUNT    = 6'd15, S_IFACE     = 6'd16, S_FCOUNT    = 6'd17,
        S_M_ACC     = 6'd18, S_M_NAME    = 6'd19, S_M_DESC    = 6'd20,
        S_ATTR_CNT  = 6'd21, S_ATTR_NAME = 6'd22, S_ATTR_HASH = 6'd23,
        S_ATTR_LEN  = 6'd24, S_CV        = 6'd25, S_CODE_MAXS = 6'd26,
        S_CODE_MAXL = 6'd27, S_CODE_LEN  = 6'd28, S_CODE_EX   = 6'd29,
        S_SKIP      = 6'd30, S_ATTR_NEXT = 6'd31, S_MEM_RD1   = 6'd32,
        S_MEM_RD2   = 6'd33, S_MEM_RD3   = 6'd34, S_MEM_EMIT  = 6'd35,
        S_MEM_NEXT  = 6'd36, S_MCOUNT    = 6'd37, S_MEM_POST  = 6'd38,
        S_END       = 6'd39, S_END_RD1   = 6'd40, S_END_RD2   = 6'd41,
        S_END_EMIT  = 6'd42, S_CP_START  = 6'd43, S_WAIT      = 6'd44,
        S_DONE      = 6'd45, S_CLASS_BEGIN = 6'd46, S_FIELDS_BEGIN = 6'd47,
        S_END_TAB   = 6'd48, S_CLASS_DONE = 6'd49, S_CLASS_A   = 6'd50,
        S_CLASS_B   = 6'd51, S_FCOUNT2   = 6'd52;

    localparam [1:0] C_FIELD = 2'd0, C_METHOD = 2'd1, C_CLASS = 2'd2;

    // entry kinds for the word generator
    localparam [2:0] K_CP = 3'd0, K_WORD = 3'd1, K_FIELD = 3'd2,
                     K_METHOD = 3'd3, K_REC = 3'd4, K_TAB = 3'd5;

    reg [5:0]  state, ret;
    reg [23:0] ret_cnt;               // byte count of the item after S_WAIT / S_SKIP
    reg        image;                 // loading a ROM image (several classes)
    reg        in_class;              // stream bytes belong to the class

    // ------------------------------------------------------------------
    // Memory agent state
    // ------------------------------------------------------------------
    reg        raw_pend;
    reg [31:0] raw_word;
    reg [20:0] raw_waddr;             // word address of the pending raw word
    reg [20:0] raw_wptr;              // word address of the next raw word
    reg [31:0] rawbuf;

    reg [2:0]  em_kind;
    reg [4:0]  em_n;                  // words left
    reg [3:0]  em_i;                  // next word of the entry
    reg [20:0] em_wa;                 // word address of the next word

    reg        rd_pend;
    reg [20:0] rd_wa;
    reg [31:0] rd_data;

    localparam [1:0] M_IDLE = 2'd0, M_RAW = 2'd1, M_EM = 2'd2, M_RD = 2'd3;
    reg [1:0] mstate;

    // ------------------------------------------------------------------
    // Parse registers
    // ------------------------------------------------------------------
    reg [23:0] pos, len;              // class bytes taken / class length
    reg [31:0] acc, acc_hi;
    reg [23:0] cnt;                   // bytes left in the current item - 1
    reg [3:0]  err;

    reg [22:0] rec_addr, raw_base, cp_base, iface_base, field_base,
               bm_base, method_base, tab_cursor;
    reg [22:0] ent_ptr;               // next table entry
    reg [22:0] bm_ptr;                // next bitmap word
    reg [15:0] cp_count, idx, access, this_idx, super_idx;
    reg [15:0] icount, fcount, mcount, i;

    // constant-pool entry
    reg [7:0]  tag;
    reg [22:0] cdata;                 // address of the data after the tag
    reg [31:0] cw1, cw2, cw3;         // cw1 also carries single words (K_WORD)

    // Utf8
    reg [31:0] uhash;
    reg [2:0]  dst;                   // descriptor parse state
    reg [7:0]  first_ch, ret_ch, ret_slots, arg_slots;
    reg        ufirst;

    // double -> float (denormal path)
    reg [52:0] dsig;
    reg [5:0]  dshift;
    reg        dsticky;

    // members
    reg [1:0]  ctx;
    reg [15:0] m_acc, m_name, m_desc, a_n, const_idx;
    reg [23:0] attr_end;
    reg [22:0] code_addr, ex_addr;
    reg [15:0] max_s, max_l, ex_cnt, clinit;
    reg [31:0] code_len;
    reg [31:0] n_hash, d_hash;
    reg [15:0] inst_slots, static_first;
    reg [31:0] bm_word;
    reg [15:0] bm_idx;                // bitmap word held in bm_word

    reg [15:0] next_id;
    reg [15:0] static_ptr;

    // ------------------------------------------------------------------
    // Byte intake
    // ------------------------------------------------------------------
    function consuming(input [5:0] s);
        case (s)
        S_IMG_LEN, S_MAGIC, S_VER, S_CPCOUNT, S_CP_TAG, S_CP_ULEN, S_CP_UBYTES,
        S_CP_DATA, S_CP_DATA2, S_ACCESS, S_THIS, S_SUPER, S_ICOUNT, S_IFACE,
        S_FCOUNT, S_M_ACC, S_M_NAME, S_M_DESC, S_ATTR_CNT, S_ATTR_NAME,
        S_ATTR_LEN, S_CV, S_CODE_MAXS, S_CODE_MAXL, S_CODE_LEN, S_CODE_EX,
        S_SKIP, S_MCOUNT: consuming = 1'b1;
        default: consuming = 1'b0;
        endcase
    endfunction

    wire want     = consuming(state) && err == 0;
    // the raw buffer must be free before the 4th byte of a word arrives
    wire stall    = in_class && raw_pend && pos[1:0] == 2'd3;
    wire overrun  = in_class && pos == len;
    assign in_ready = want && !stall && !overrun;
    wire take     = in_ready && in_valid;
    wire [7:0]  b   = in_data;
    wire [31:0] v   = {acc[23:0], b};             // value of a 1..4 byte item
    wire        last = cnt == 0;
    wire [23:0] pos1 = pos + 1'b1;                // position after this byte
    wire [22:0] raw_here = raw_base + pos1[22:0]; // its address in the raw copy

    assign busy = state != S_IDLE;

    function [31:0] hstep(input [31:0] h, input [7:0] c);
        hstep = ((h << 5) + h) ^ {24'd0, c};
    endfunction

    function [31:0] rotl16(input [31:0] x);
        rotl16 = {x[15:0], x[31:16]};
    endfunction

    // ------------------------------------------------------------------
    // Shared adders
    // ------------------------------------------------------------------
    // allocation: tab_cursor + amount, aligned to 16 bytes
    reg  [22:0] alloc_amt;
    always @(*)
        case (state)
        S_CLASS_A: alloc_amt = 23'd64;
        S_CLASS_B: alloc_amt = len[22:0];
        S_CPCOUNT: alloc_amt = {3'd0, v[15:0], 4'd0};
        S_ICOUNT:  alloc_amt = {5'd0, v[15:0], 2'd0};
        S_FCOUNT:  alloc_amt = {3'd0, v[15:0], 4'd0};
        S_FCOUNT2: alloc_amt = {6'd0, (fcount + 16'd15) >> 4, 2'd0};  // 2 slots per field max
        default:   alloc_amt = {2'd0, v[15:0], 5'd0};                 // S_MCOUNT
        endcase
    wire [22:0] alloc_sum = tab_cursor + alloc_amt;
    wire [22:0] tab_next  = {alloc_sum[22:4] + (alloc_sum[3:0] != 0), 4'd0};

    // constant-pool read address: entry k, word w
    reg  [15:0] rd_k;
    reg  [1:0]  rd_w;
    wire [22:0] rd_entry = cp_base + {3'd0, rd_k, 4'd0};

    // next index after the current cp entry
    wire        wide     = tag == 8'd5 || tag == 8'd6;
    wire [15:0] idx_next = idx + (wide ? 16'd2 : 16'd1);
    wire [15:0] i_next   = i + 1'b1;

    // double (acc_hi:acc) -> float, normal range and specials
    wire        dd_s = acc_hi[31];
    wire [10:0] dd_e = acc_hi[30:20];
    wire [51:0] dd_m = {acc_hi[19:0], acc};
    wire signed [12:0] dd_fe = {2'b00, dd_e} - 13'sd896;   // float biased exponent
    wire        dd_inc = dd_m[28] && ((|dd_m[27:0]) || dd_m[29]);
    wire [31:0] dd_norm = {dd_s, dd_fe[7:0], dd_m[51:29]} + {31'd0, dd_inc};

    // ------------------------------------------------------------------
    // Entry word generator (what the memory agent writes)
    // ------------------------------------------------------------------
    wire [15:0] f_slot = m_acc[3] ? static_ptr : inst_slots;    // ACC_STATIC
    wire [31:0] mhash  = n_hash ^ rotl16(d_hash);
    reg  [31:0] gen;
    always @(*) begin
        gen = 32'd0;
        case (em_kind)
        K_CP:
            case (em_i)
            4'd0: gen = {tag, 1'b0, cdata};
            4'd1: gen = cw1;
            4'd2: gen = (tag == 8'd1) ? {first_ch, ret_ch, ret_slots, arg_slots} : cw2;
            4'd3: gen = (tag == 8'd1) ? uhash : cw3;
            default: gen = 32'd0;                 // second slot of long/double
            endcase
        K_WORD: gen = cw1;
        K_FIELD:
            case (em_i[1:0])
            2'd0: gen = {m_acc, m_name};
            2'd1: gen = {m_desc, const_idx};
            2'd2: gen = {rd_data[31:24], 8'd0, f_slot};
            default: gen = mhash;
            endcase
        K_METHOD:
            case (em_i[2:0])
            3'd0: gen = {m_acc, m_name};
            3'd1: gen = {m_desc, rd_data[23:16], rd_data[7:0]};
            3'd2: gen = {9'd0, code_addr};
            3'd3: gen = {max_s, max_l};
            3'd4: gen = code_len;
            3'd5: gen = {9'd0, ex_addr};
            3'd6: gen = {ex_cnt, rd_data[15:8], 8'd0};
            default: gen = mhash;
            endcase
        K_TAB: gen = em_i[0] ? rd_data : {9'd0, rec_addr};  // rd_data: name hash
        default:                                  // K_REC
            case (em_i)
            4'd0:  gen = {9'd0, raw_base};
            4'd1:  gen = {8'd0, len};
            4'd2:  gen = {9'd0, cp_base};
            4'd3:  gen = {cp_count, access};
            4'd4:  gen = {this_idx, super_idx};
            4'd5:  gen = {icount, 16'd0};
            4'd6:  gen = {9'd0, iface_base};
            4'd7:  gen = {9'd0, field_base};
            4'd8:  gen = {fcount, inst_slots};
            4'd9:  gen = {9'd0, method_base};
            4'd10: gen = {mcount, clinit};
            4'd11: gen = {static_ptr - static_first, static_first};
            4'd12: gen = {9'd0, bm_base};
            4'd13: gen = rd_data;                 // class name hash
            default: gen = 32'd0;                 // r14, r15: resolver
            endcase
        endcase
    end

    // ------------------------------------------------------------------
    // Parse FSM helpers
    // ------------------------------------------------------------------
    task go(input [5:0] s, input [23:0] nbytes);
        begin
            state <= s;
            cnt   <= nbytes - 1'b1;
        end
    endtask

    // skip n bytes, then continue in r (an item of rn bytes)
    task skip(input [23:0] n, input [5:0] r, input [23:0] rn);
        begin
            ret     <= r;
            ret_cnt <= rn - 1'b1;
            if (n == 0) go(r, rn);
            else go(S_SKIP, n);
        end
    endtask

    task fail(input [3:0] code);
        begin
            err   <= code;
            state <= S_DONE;
        end
    endtask

    // write n words of kind k from word address wa, then continue in r
    task emit(input [2:0] k, input [4:0] n, input [20:0] wa, input [5:0] r, input [23:0] rn);
        begin
            em_kind <= k;
            em_n    <= n;
            em_i    <= 0;
            em_wa   <= wa;
            ret     <= r;
            ret_cnt <= rn - 1'b1;
            state   <= S_WAIT;
        end
    endtask

    // read word w of cp entry k into rd_data, then continue in r
    task read(input [15:0] k, input [1:0] w, input [5:0] r);
        begin
            rd_pend <= 1'b1;
            rd_k    <= k;
            rd_w    <= w;
            ret     <= r;
            ret_cnt <= 0;
            state   <= S_WAIT;
        end
    endtask

    // ------------------------------------------------------------------
    // Parse FSM
    // ------------------------------------------------------------------
    always @(posedge clk) begin
        done <= 1'b0;
        if (rst) begin
            state       <= S_IDLE;
            err         <= 0;
            error       <= 0;
            in_class    <= 1'b0;
            raw_pend    <= 1'b0;
            em_n        <= 0;
            rd_pend     <= 1'b0;
            next_id     <= 0;
            class_count <= 0;
            static_ptr  <= 0;
            static_used <= 0;
            cursor      <= CLASS_HEAP;
            last_id     <= 16'hFFFF;
            mstate      <= M_IDLE;
            d_req       <= 1'b0;
        end else begin
            // ---------------- byte intake ----------------
            if (take) begin
                acc <= v;
                if (cnt != 0) cnt <= cnt - 1'b1;
                if (in_class) begin
                    pos <= pos1;
                    rawbuf[8 * pos[1:0] +: 8] <= b;
                    if (pos[1:0] == 2'd3) begin
                        raw_pend  <= 1'b1;
                        raw_word  <= {b, rawbuf[23:0]};
                        raw_waddr <= raw_wptr;
                        raw_wptr  <= raw_wptr + 1'b1;
                        rawbuf    <= 32'd0;
                    end
                end
            end

            case (state)
            S_IDLE:
                if (start_image || start_one) begin
                    image <= start_image;
                    err   <= 0;
                    if (start_image) begin
                        in_class <= 1'b0;
                        go(S_IMG_LEN, 4);
                    end else begin
                        len   <= {1'b0, one_len};
                        state <= S_CLASS_BEGIN;
                    end
                end

            S_IMG_LEN:
                if (take && last) begin
                    if (v == 0) state <= S_DONE;
                    else begin
                        len   <= v[23:0];
                        state <= S_CLASS_BEGIN;
                    end
                end

            // ---------------- class start: record, raw copy ----------------
            S_CLASS_BEGIN:
                if (next_id == MAX_CLASSES) fail(5);
                else begin
                    rec_addr     <= cursor;
                    tab_cursor   <= cursor;
                    pos          <= 0;
                    rawbuf       <= 0;
                    clinit       <= 0;
                    inst_slots   <= 0;
                    static_first <= static_ptr;
                    state        <= S_CLASS_A;
                end
            S_CLASS_A: begin
                raw_base   <= tab_next;               // record: 64 bytes
                raw_wptr   <= tab_next[22:2];
                tab_cursor <= tab_next;
                state      <= S_CLASS_B;
            end
            S_CLASS_B: begin
                tab_cursor <= tab_next;               // raw bytes
                in_class   <= 1'b1;
                go(S_MAGIC, 4);
            end

            S_MAGIC:
                if (take && last) begin
                    if (v != 32'hCAFEBABE) fail(1);
                    else go(S_VER, 4);
                end
            S_VER:
                if (take && last) go(S_CPCOUNT, 2);
            S_CPCOUNT:
                if (take && last) begin
                    cp_count   <= v[15:0];
                    cp_base    <= tab_cursor;
                    ent_ptr    <= tab_cursor;
                    tab_cursor <= tab_next;
                    idx        <= 1;
                    if (v[15:0] <= 1) go(S_ACCESS, 2);
                    else state <= S_CP_START;
                end
            S_CP_START: begin
                ent_ptr <= ent_ptr + 23'd16;          // entry 0 is not used
                go(S_CP_TAG, 1);
            end

            // ---------------- constant pool ----------------
            S_CP_TAG:
                if (take) begin
                    tag   <= b;
                    cdata <= raw_here;
                    cw1   <= 0; cw2 <= 0; cw3 <= 0;
                    acc   <= 0;
                    case (b)
                    8'd1:                           go(S_CP_ULEN, 2);
                    8'd3, 8'd4:                     go(S_CP_DATA, 4);
                    8'd5, 8'd6:                     go(S_CP_DATA2, 4);
                    8'd7, 8'd8, 8'd16, 8'd19, 8'd20: go(S_CP_DATA, 2);
                    8'd9, 8'd10, 8'd11, 8'd12, 8'd17, 8'd18: go(S_CP_DATA, 4);
                    8'd15:                          go(S_CP_DATA, 3);
                    default:                        fail(2);
                    endcase
                end
            S_CP_ULEN:
                if (take && last) begin
                    cw1       <= {16'd0, v[15:0]};
                    uhash     <= 32'd5381;
                    dst       <= 3'd0;
                    ufirst    <= 1'b1;
                    first_ch  <= 0;
                    ret_ch    <= 0;
                    ret_slots <= 0;
                    arg_slots <= 0;
                    if (v[15:0] == 0) state <= S_CP_EMIT;
                    else go(S_CP_UBYTES, {8'd0, v[15:0]});
                end
            S_CP_UBYTES:
                if (take) begin
                    uhash  <= hstep(uhash, b);
                    ufirst <= 1'b0;
                    if (ufirst) first_ch <= b;
                    // method descriptor: count argument slots, find the result
                    // dst 0 first char, 1 args, 2 class name, 3 array, 4 result, 5 done
                    case (dst)
                    3'd0: dst <= (b == "(") ? 3'd1 : 3'd5;
                    3'd1, 3'd3:
                        if (b == ")" && dst == 3'd1) dst <= 3'd4;
                        else if (b == "L") begin
                            if (dst == 3'd1) arg_slots <= arg_slots + 1'b1;
                            dst <= 3'd2;
                        end else if (b == "[") begin
                            if (dst == 3'd1) arg_slots <= arg_slots + 1'b1;
                            dst <= 3'd3;
                        end else if (dst == 3'd1)
                            arg_slots <= arg_slots + ((b == "J" || b == "D") ? 8'd2 : 8'd1);
                        else
                            dst <= 3'd1;            // primitive element of an array
                    3'd2: if (b == ";") dst <= 3'd1;
                    3'd4: begin
                        ret_ch    <= b;
                        ret_slots <= (b == "V") ? 8'd0 : (b == "J" || b == "D") ? 8'd2 : 8'd1;
                        dst       <= 3'd5;
                    end
                    default: ;
                    endcase
                    if (last) state <= S_CP_EMIT;
                end
            S_CP_DATA2:                              // long/double high word
                if (take && last) begin
                    acc_hi <= v;
                    acc    <= 0;
                    go(S_CP_DATA, 4);
                end
            S_CP_DATA:
                if (take && last) begin
                    if (wide) begin
                        cw1 <= acc_hi;
                        cw2 <= v;
                        // denormal path: significand with the hidden bit
                        dsig    <= {1'b1, acc_hi[19:0], v};
                        dshift  <= 6'd0;
                        dsticky <= 1'b0;
                        state   <= (tag == 8'd6) ? S_CP_D2F : S_CP_EMIT;
                    end else begin
                        cw1   <= v;
                        state <= S_CP_EMIT;
                    end
                end
            S_CP_D2F:
                // acc_hi:acc hold the double (acc = low word, set by intake)
                if (dd_e == 11'h7FF) begin
                    cw3   <= {dd_s, 8'hFF, (dd_m != 0) ? {1'b1, dd_m[50:29]} : 23'd0};
                    state <= S_CP_EMIT;
                end else if (dd_e == 0) begin
                    cw3   <= {dd_s, 31'd0};
                    state <= S_CP_EMIT;
                end else if (dd_fe >= 255) begin
                    cw3   <= {dd_s, 8'hFF, 23'd0};
                    state <= S_CP_EMIT;
                end else if (dd_fe >= 1) begin
                    cw3   <= dd_norm;
                    state <= S_CP_EMIT;
                end else if ($signed({7'd0, dshift}) < 13'sd29 - dd_fe && dshift < 6'd60) begin
                    // denormal: shift right by 29 - fe, one bit per cycle,
                    // collecting the lost bits in sticky
                    dsticky <= dsticky | dsig[0];
                    dsig    <= {1'b0, dsig[52:1]};
                    dshift  <= dshift + 1'b1;
                end else begin
                    // dsig = significand >> (shift - 1): bit 0 is the guard bit
                    cw3   <= {dd_s, 31'd0} + {9'd0, dsig[23:1]} +
                             {31'd0, dsig[0] && (dsticky || dsig[1])};
                    state <= S_CP_EMIT;
                end
            S_CP_EMIT: begin
                // long/double: 8 words, which also clears the unusable second slot
                if (idx_next >= cp_count)
                    emit(K_CP, wide ? 5'd8 : 5'd4, ent_ptr[22:2], S_ACCESS, 2);
                else
                    emit(K_CP, wide ? 5'd8 : 5'd4, ent_ptr[22:2], S_CP_TAG, 1);
                ent_ptr <= ent_ptr + (wide ? 23'd32 : 23'd16);
                idx     <= idx_next;
            end

            // ---------------- class header ----------------
            S_ACCESS: if (take && last) begin access <= v[15:0]; go(S_THIS, 2); end
            S_THIS:   if (take && last) begin this_idx <= v[15:0]; go(S_SUPER, 2); end
            S_SUPER:  if (take && last) begin super_idx <= v[15:0]; go(S_ICOUNT, 2); end
            S_ICOUNT:
                if (take && last) begin
                    icount     <= v[15:0];
                    iface_base <= tab_cursor;
                    ent_ptr    <= tab_cursor;
                    tab_cursor <= tab_next;
                    i          <= 0;
                    if (v[15:0] == 0) go(S_FCOUNT, 2);
                    else go(S_IFACE, 2);
                end
            S_IFACE:
                if (take && last) begin
                    cw1     <= {16'd0, v[15:0]};
                    i       <= i_next;
                    ent_ptr <= ent_ptr + 23'd4;
                    emit(K_WORD, 1, ent_ptr[22:2], (i_next == icount) ? S_FCOUNT : S_IFACE, 2);
                end

            // ---------------- fields ----------------
            S_FCOUNT:
                if (take && last) begin
                    fcount     <= v[15:0];
                    field_base <= tab_cursor;
                    ent_ptr    <= tab_cursor;
                    tab_cursor <= tab_next;
                    state      <= S_FCOUNT2;
                end
            S_FCOUNT2: begin
                bm_base    <= tab_cursor;
                bm_ptr     <= tab_cursor;
                tab_cursor <= tab_next;
                state      <= S_FIELDS_BEGIN;
            end
            S_FIELDS_BEGIN: begin
                i       <= 0;
                bm_word <= 0;
                bm_idx  <= 0;
                ctx     <= C_FIELD;
                if (fcount == 0) go(S_MCOUNT, 2);
                else go(S_M_ACC, 2);
            end
            S_MCOUNT:
                if (take && last) begin
                    mcount      <= v[15:0];
                    method_base <= tab_cursor;
                    ent_ptr     <= tab_cursor;
                    tab_cursor  <= tab_next;
                    i           <= 0;
                    ctx         <= C_METHOD;
                    if (v[15:0] == 0) begin ctx <= C_CLASS; go(S_ATTR_CNT, 2); end
                    else go(S_M_ACC, 2);
                end

            // member header (field or method)
            S_M_ACC:  if (take && last) begin m_acc <= v[15:0]; go(S_M_NAME, 2); end
            S_M_NAME: if (take && last) begin m_name <= v[15:0]; go(S_M_DESC, 2); end
            S_M_DESC:
                if (take && last) begin
                    m_desc    <= v[15:0];
                    const_idx <= 0;
                    code_addr <= 0;
                    code_len  <= 0;
                    ex_addr   <= 0;
                    ex_cnt    <= 0;
                    max_s     <= 0;
                    max_l     <= 0;
                    go(S_ATTR_CNT, 2);
                end

            // ---------------- attributes ----------------
            S_ATTR_CNT:
                if (take && last) begin
                    a_n <= v[15:0];
                    if (v[15:0] == 0) state <= (ctx == C_CLASS) ? S_END : S_MEM_RD1;
                    else go(S_ATTR_NAME, 2);
                end
            S_ATTR_NAME:
                if (take && last) read(v[15:0], 2'd3, S_ATTR_HASH);
            S_ATTR_HASH:
                go(S_ATTR_LEN, 4);                    // rd_data = name hash
            S_ATTR_LEN:
                if (take && last) begin
                    attr_end <= pos1 + v[23:0];
                    if (ctx == C_FIELD && rd_data == H_CONSTVAL && v == 2)
                        go(S_CV, 2);
                    else if (ctx == C_METHOD && rd_data == H_CODE)
                        go(S_CODE_MAXS, 2);
                    else
                        skip(v[23:0], S_ATTR_NEXT, 1);
                end
            S_CV:
                if (take && last) begin
                    const_idx <= v[15:0];
                    state     <= S_ATTR_NEXT;
                end
            S_CODE_MAXS: if (take && last) begin max_s <= v[15:0]; go(S_CODE_MAXL, 2); end
            S_CODE_MAXL: if (take && last) begin max_l <= v[15:0]; go(S_CODE_LEN, 4); end
            S_CODE_LEN:
                if (take && last) begin
                    code_len  <= v;
                    code_addr <= raw_here;
                    skip(v[23:0], S_CODE_EX, 2);
                end
            S_CODE_EX:
                if (take && last) begin
                    ex_cnt  <= v[15:0];
                    ex_addr <= raw_here;
                    // rest of the Code attribute: entries and sub-attributes
                    skip(attr_end - pos1, S_ATTR_NEXT, 1);
                end
            S_SKIP:
                if (take && last) begin
                    state <= ret;
                    cnt   <= ret_cnt;
                end
            S_ATTR_NEXT: begin
                a_n <= a_n - 1'b1;
                if (a_n == 1) state <= (ctx == C_CLASS) ? S_END : S_MEM_RD1;
                else go(S_ATTR_NAME, 2);
            end

            // ---------------- member entry ----------------
            S_MEM_RD1: read(m_name, 2'd3, S_MEM_RD2);
            S_MEM_RD2: begin n_hash <= rd_data; read(m_desc, 2'd3, S_MEM_RD3); end
            S_MEM_RD3: begin d_hash <= rd_data; read(m_desc, 2'd2, S_MEM_EMIT); end
            S_MEM_EMIT: begin
                // rd_data = descriptor info {first char (field type), ret char,
                // ret slots, arg slots}; slot counters advance in S_MEM_POST
                if (ctx == C_FIELD) begin
                    emit(K_FIELD, 4, ent_ptr[22:2], S_MEM_POST, 1);
                    ent_ptr <= ent_ptr + 23'd16;
                end else begin
                    emit(K_METHOD, 8, ent_ptr[22:2], S_MEM_POST, 1);
                    ent_ptr <= ent_ptr + 23'd32;
                    if (n_hash == H_CLINIT) clinit <= i_next;
                end
            end
            S_MEM_POST: begin
                if (ctx == C_FIELD) begin
                    if (m_acc[3])
                        static_ptr <= static_ptr +
                            ((rd_data[31:24] == "J" || rd_data[31:24] == "D") ? 16'd2 : 16'd1);
                    else begin
                        inst_slots <= inst_slots +
                            ((rd_data[31:24] == "J" || rd_data[31:24] == "D") ? 16'd2 : 16'd1);
                        if (rd_data[31:24] == "L" || rd_data[31:24] == "[")
                            bm_word[inst_slots[4:0]] <= 1'b1;
                    end
                end
                state <= S_MEM_NEXT;
            end
            S_MEM_NEXT:
                // flush the bitmap word when the instance slots moved past it
                if (ctx == C_FIELD && inst_slots[15:5] != bm_idx[10:0]) begin
                    cw1     <= bm_word;
                    bm_word <= 0;
                    bm_idx  <= bm_idx + 1'b1;
                    bm_ptr  <= bm_ptr + 23'd4;
                    emit(K_WORD, 1, bm_ptr[22:2], S_MEM_NEXT, 1);
                end else begin
                    i <= i_next;
                    if (i_next != ((ctx == C_FIELD) ? fcount : mcount))
                        go(S_M_ACC, 2);
                    else if (ctx == C_FIELD) begin
                        if (inst_slots[4:0] != 0) begin
                            // last partial bitmap word
                            cw1     <= bm_word;
                            bm_word <= 0;
                            bm_idx  <= bm_idx + 1'b1;
                            emit(K_WORD, 1, bm_ptr[22:2], S_MCOUNT, 2);
                        end else
                            go(S_MCOUNT, 2);
                    end else begin
                        ctx <= C_CLASS;
                        go(S_ATTR_CNT, 2);
                    end
                end

            // ---------------- end of class ----------------
            S_END:
                if (pos != len) fail(3);
                else if (tab_cursor >= CLASS_END) fail(4);
                else if (static_ptr > MAX_STATICS) fail(6);
                else if (pos[1:0] != 0) begin
                    // last partial raw word (zero padded)
                    cw1 <= rawbuf;
                    emit(K_WORD, 1, raw_wptr, S_END_RD1, 1);
                end else
                    state <= S_END_RD1;
            S_END_RD1: read(this_idx, 2'd1, S_END_RD2);          // Class -> name index
            S_END_RD2: read(rd_data[15:0], 2'd3, S_END_EMIT);    // name hash
            S_END_EMIT:
                emit(K_REC, 16, rec_addr[22:2], S_END_TAB, 1);
            S_END_TAB: begin
                // CLASS_TAB is 4 KB aligned and MAX_CLASSES <= 512: no adder
                emit(K_TAB, 2, {CLASS_TAB[22:12], next_id[8:0], 1'b0}, S_CLASS_DONE, 1);
            end
            S_CLASS_DONE: begin
                in_class    <= 1'b0;
                last_id     <= next_id;
                next_id     <= next_id + 1'b1;
                class_count <= class_count + 1'b1;
                static_used <= static_ptr;
                cursor      <= tab_cursor;
                if (image) go(S_IMG_LEN, 4);
                else state <= S_DONE;
            end

            S_WAIT:
                if (em_n == 0 && !rd_pend && !raw_pend) begin
                    state <= ret;
                    cnt   <= ret_cnt;
                end

            S_DONE: begin
                // a failed class gives back its static slots (the cursor and
                // the class id only advance in S_CLASS_DONE)
                if (in_class) static_ptr <= static_first;
                in_class <= 1'b0;
                error    <= err;
                done     <= 1'b1;
                state    <= S_IDLE;
            end
            default: state <= S_IDLE;
            endcase

            // a class that ends before its content does
            if (want && overrun && state != S_DONE) fail(3);

            // ---------------- memory agent ----------------
            case (mstate)
            M_IDLE:
                if (raw_pend) begin
                    d_req   <= 1'b1; d_we <= 1'b1;
                    d_addr  <= raw_waddr; d_wdata <= raw_word;
                    mstate  <= M_RAW;
                end else if (em_n != 0) begin
                    d_req   <= 1'b1; d_we <= 1'b1;
                    d_addr  <= em_wa; d_wdata <= gen;
                    mstate  <= M_EM;
                end else if (rd_pend) begin
                    d_req   <= 1'b1; d_we <= 1'b0;
                    d_addr  <= {rd_entry[22:4], rd_w};
                    mstate  <= M_RD;
                end
            M_RAW: if (d_ack) begin d_req <= 1'b0; raw_pend <= 1'b0; mstate <= M_IDLE; end
            M_EM:  if (d_ack) begin
                       d_req <= 1'b0;
                       em_i  <= em_i + 1'b1;
                       em_wa <= em_wa + 1'b1;
                       em_n  <= em_n - 1'b1;
                       mstate <= M_IDLE;
                   end
            M_RD:  if (d_ack) begin
                       d_req <= 1'b0; rd_data <= d_rdata; rd_pend <= 1'b0; mstate <= M_IDLE;
                   end
            endcase
        end
    end
endmodule
