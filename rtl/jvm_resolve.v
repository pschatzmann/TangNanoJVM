// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Constant-pool resolution (Class, Fieldref, Methodref).
//
// Given the word address of a cp entry and the cp table of its class, the
// resolver looks the target up in the loader's tables (by hash, see
// docs/MEMORY_MAP.md), writes the resolved cache into cp words w2/w3 and
// returns them:
//
//   Class (7)      w2 = {1, 6'b0, class id[8:0], instance slots incl. superclasses[15:0]}
//                  w3 = class record byte address
//   Fieldref (9)   w2 = {static, wide (J/D), 7'b0, address[22:0]}
//                       static: absolute byte address of the static slot
//                       instance: byte offset in the object (header included)
//                  w3 = class id of the declaring class
//   Methodref (10) w2 = {class id[8:0], method entry byte address[22:0]}
//                  w3 = {native id[8:0], callee cp table byte address[22:0]}
//                  Natives from rtl/natives.vh are recognised by their
//                  hashes before any class lookup (so java/lang/Object.<init>
//                  works without an Object class); then w2 = all ones.
//
// Fields are searched up the superclass chain. Linking a class (once,
// cached in record r14 bit 31 / r15) sums the instance slots of all its
// superclasses: the base of its own field slots. A superclass that is not
// loaded (java/lang/Object) ends the chain.
//
// Matching is by hash only (documented limitation). Methods inherited from
// a superclass are not searched yet.
// Errors: 4 class, field or method not found, 5 unsupported cp tag,
// 6 native method not in the table.
module jvm_resolve #(
    parameter [22:0] CLASS_TAB   = 23'h001000,
    parameter [22:0] STATIC_BASE = 23'h100000
) (
    input  wire        clk,
    input  wire        rst,

    input  wire        start,
    input  wire [20:0] entry,         // word address of the cp entry
    input  wire [22:0] cp_base,       // byte address of the cp table
    input  wire [15:0] class_count,
    output reg         done,          // one cycle
    output reg  [3:0]  err,           // valid with done
    output reg  [31:0] w2,
    output reg  [31:0] w3,

    // mem_bridge data port
    output reg         d_req,
    output reg         d_we,
    output reg  [20:0] d_addr,
    output reg  [31:0] d_wdata,
    output wire [3:0]  d_wmask,
    input  wire        d_ack,
    input  wire [31:0] d_rdata
);
    `include "natives.vh"

    localparam [5:0]
        S_IDLE = 6'd0,  S_MEM  = 6'd1,  S_TAG  = 6'd2,  S_E1   = 6'd3,  S_C1   = 6'd4,
        S_C2   = 6'd5,  S_N1   = 6'd6,  S_N2   = 6'd7,  S_N3   = 6'd8,  S_MEMB = 6'd9,
        // class
        S_K1   = 6'd10, S_K2   = 6'd11, S_K3   = 6'd12, S_K4   = 6'd13,
        // method
        S_M1   = 6'd14, S_R2   = 6'd15, S_R9   = 6'd16, S_R10  = 6'd17, S_MT   = 6'd18,
        S_ACC  = 6'd19,
        // field
        S_F1   = 6'd20, S_F2   = 6'd21, S_F3   = 6'd22, S_FT   = 6'd23, S_F4   = 6'd24,
        S_F5   = 6'd25, S_F6   = 6'd26, S_FS1  = 6'd27, S_FS2  = 6'd28, S_FS3  = 6'd29,
        S_FS4  = 6'd30, S_FS5  = 6'd31,
        // results
        S_W2   = 6'd32, S_W3   = 6'd33, S_FIN  = 6'd34,
        // FIND: class by name hash
        S_FD0  = 6'd35, S_FD1  = 6'd36, S_FD2  = 6'd37,
        // LINK: instance slot base
        S_L0   = 6'd38, S_L1   = 6'd39, S_L2   = 6'd40, S_L3   = 6'd41, S_L4   = 6'd42,
        S_L5   = 6'd43, S_L6   = 6'd44, S_L7   = 6'd45, S_L8   = 6'd46, S_L9   = 6'd47,
        S_L10  = 6'd48, S_LF   = 6'd49, S_LF2  = 6'd50, S_LR   = 6'd51;

    reg [5:0]  state, ret, find_ret, link_ret;
    reg [31:0] md;                    // last word read
    reg [20:0] ent;
    reg [7:0]  tag;
    reg [20:0] cpw;                   // cp table word address (of the class being searched)
    reg [15:0] nat, desc;
    reg [31:0] ch, nh, mh;
    reg [8:0]  id;                    // class being resolved / searched
    reg [20:0] rec;                   // its record (word address)
    reg [15:0] n, cnt;
    reg [20:0] mp;                    // method / field entry word address
    reg [22:0] ccp;
    reg [15:0] fslot;
    reg [7:0]  ftype;
    reg        fstatic;

    // FIND
    reg [31:0] fh;
    reg        found;
    reg [8:0]  f_id;
    reg [20:0] f_rec;
    // LINK
    reg [20:0] lrec, lcur, lcp;
    reg [15:0] lsidx;
    reg [15:0] base;

    assign d_wmask = 4'hF;

    function [31:0] rotl16(input [31:0] x);
        rotl16 = {x[15:0], x[31:16]};
    endfunction

    // word w of cp entry k
    function [20:0] cpa(input [15:0] k, input [1:0] w);
        cpa = cpw + {3'd0, k, w};
    endfunction

    task rd(input [20:0] a, input [5:0] r);
        begin
            d_req  <= 1'b1;
            d_we   <= 1'b0;
            d_addr <= a;
            ret    <= r;
            state  <= S_MEM;
        end
    endtask

    task wr(input [20:0] a, input [31:0] v, input [5:0] r);
        begin
            d_req   <= 1'b1;
            d_we    <= 1'b1;
            d_addr  <= a;
            d_wdata <= v;
            ret     <= r;
            state   <= S_MEM;
        end
    endtask

    task fin(input [3:0] e);
        begin
            err   <= e;
            done  <= 1'b1;
            state <= S_IDLE;
        end
    endtask

    task find(input [31:0] h, input [5:0] r);
        begin
            fh       <= h;
            find_ret <= r;
            state    <= S_FD0;
        end
    endtask

    task link(input [20:0] rc, input [5:0] r);
        begin
            lrec     <= rc;
            link_ret <= r;
            state    <= S_L0;
        end
    endtask

    wire [8:0] nid = native_id(ch, mh);

    always @(posedge clk) begin
        done <= 1'b0;
        if (rst) begin
            state <= S_IDLE;
            d_req <= 1'b0;
            d_we  <= 1'b0;
            err   <= 0;
        end else case (state)
        S_IDLE:
            if (start) begin
                ent <= entry;
                cpw <= cp_base[22:2];
                rd(entry, S_TAG);
            end
        S_MEM:
            if (d_ack) begin
                d_req <= 1'b0;
                d_we  <= 1'b0;
                md    <= d_rdata;
                state <= ret;
            end
        S_TAG: begin
            tag <= md[31:24];
            rd(ent + 21'd1, S_E1);
        end
        S_E1:
            if (tag == 8'd7) rd(cpa(md[15:0], 2'd3), S_K1);          // Class -> name hash
            else if (tag == 8'd9 || tag == 8'd10) begin              // {class idx, NameAndType idx}
                nat <= md[15:0];
                rd(cpa(md[31:16], 2'd1), S_C1);
            end else fin(4'd5);
        S_C1: rd(cpa(md[15:0], 2'd3), S_C2);          // Class -> name Utf8 hash
        S_C2: begin
            ch <= md;
            rd(cpa(nat, 2'd1), S_N1);
        end
        S_N1: begin                                   // {name idx, descriptor idx}
            desc <= md[15:0];
            rd(cpa(md[31:16], 2'd3), S_N2);
        end
        S_N2: begin
            nh <= md;
            rd(cpa(desc, 2'd3), S_N3);
        end
        S_N3: begin
            mh    <= nh ^ rotl16(md);
            state <= S_MEMB;
        end
        S_MEMB:
            if (tag == 8'd10 && nid != 0) begin       // hardware native
                w2    <= 32'hFFFF_FFFF;
                w3    <= {nid, 23'd0};
                state <= S_W2;
            end else find(ch, tag == 8'd10 ? S_M1 : S_F1);

        // ---------------- Class ----------------
        S_K1: find(md, S_K2);
        S_K2:
            if (!found) fin(4'd4);
            else begin
                id  <= f_id;
                rec <= f_rec;
                link(f_rec, S_K3);
            end
        S_K3: rd(rec + 21'd8, S_K4);                  // {field count, own instance slots}
        S_K4: begin
            w2    <= {1'b1, 6'd0, id, base + md[15:0]};
            w3    <= {9'd0, rec, 2'b00};
            state <= S_W2;
        end

        // ---------------- Methodref ----------------
        S_M1:
            if (!found) fin(4'd4);
            else begin
                id <= f_id;
                mp <= f_rec;
                rd(f_rec + 21'd2, S_R2);
            end
        S_R2: begin
            ccp <= md[22:0];
            rd(mp + 21'd9, S_R9);
        end
        S_R9: begin
            mp <= md[22:2];
            rd(mp + 21'd10, S_R10);
        end
        S_R10: begin
            cnt <= md[31:16];
            n   <= 0;
            if (md[31:16] == 0) fin(4'd4);
            else rd(mp + 21'd7, S_MT);
        end
        S_MT:                                         // method table scan (w7)
            if (md == mh) rd(mp, S_ACC);
            else if (n + 16'd1 >= cnt) fin(4'd4);
            else begin
                n  <= n + 1'b1;
                mp <= mp + 21'd8;
                rd(mp + 21'd15, S_MT);
            end
        S_ACC: begin                                  // w0 = {access, name idx}
            if (md[24]) fin(4'd6);                    // ACC_NATIVE, not a hardware native
            else begin
                w2    <= {id, mp, 2'b00};
                w3    <= {9'd0, ccp};
                state <= S_W2;
            end
        end

        // ---------------- Fieldref ----------------
        // search the fields of class f_id / f_rec, then its superclasses
        S_F1:
            if (!found) fin(4'd4);
            else begin
                id  <= f_id;
                rec <= f_rec;
                rd(f_rec + 21'd8, S_F2);              // {field count, slots}
            end
        S_F2: begin
            cnt <= md[31:16];
            n   <= 0;
            rd(rec + 21'd7, S_F3);                    // field table
        end
        S_F3: begin
            mp <= md[22:2];
            if (cnt == 0) rd(rec + 21'd4, S_FS1);     // not here: superclass
            else rd(md[22:2] + 21'd3, S_FT);
        end
        S_FT:                                         // field table scan (w3)
            if (md == mh) rd(mp, S_F4);
            else if (n + 16'd1 >= cnt) rd(rec + 21'd4, S_FS1);
            else begin
                n  <= n + 1'b1;
                mp <= mp + 21'd4;
                rd(mp + 21'd7, S_FT);
            end
        S_F4: begin                                   // w0 {access, name}
            fstatic <= md[19];                        // ACC_STATIC
            rd(mp + 21'd2, S_F5);
        end
        S_F5: begin                                   // w2 {type char, 0, slot}
            ftype <= md[31:24];
            fslot <= md[15:0];
            if (fstatic) begin
                w2    <= {1'b1, md[31:24] == "J" || md[31:24] == "D", 7'd0,
                          STATIC_BASE + {5'd0, md[15:0], 2'b00}};
                w3    <= {23'd0, id};
                state <= S_W2;
            end else link(rec, S_F6);
        end
        S_F6: begin
            w2    <= {1'b0, ftype == "J" || ftype == "D", 7'd0,
                      23'd8 + {5'd0, base + fslot, 2'b00}};
            w3    <= {23'd0, id};
            state <= S_W2;
        end
        // superclass of rec: md = {this idx, super idx}
        S_FS1:
            if (md[15:0] == 0) fin(4'd4);
            else begin
                lsidx <= md[15:0];
                rd(rec + 21'd2, S_FS2);               // its cp table
            end
        S_FS2: begin
            cpw <= md[22:2];
            rd(md[22:2] + {3'd0, lsidx, 2'b01}, S_FS3);   // Class -> name idx
        end
        S_FS3: rd(cpa(md[15:0], 2'd3), S_FS4);        // name hash
        S_FS4: find(md, S_FS5);
        S_FS5: if (!found) fin(4'd4); else state <= S_F1;

        // ---------------- write the cache ----------------
        S_W2:  wr(ent + 21'd2, w2, S_W3);
        S_W3:  wr(ent + 21'd3, w3, S_FIN);
        S_FIN: fin(4'd0);

        // ---------------- FIND(fh) -> found, f_id, f_rec ----------------
        S_FD0: begin
            f_id  <= 0;
            found <= 1'b0;
            if (class_count == 0) state <= find_ret;
            else rd({CLASS_TAB[22:12], 9'd0, 1'b1}, S_FD1);
        end
        S_FD1:
            if (md == fh) rd({CLASS_TAB[22:12], f_id, 1'b0}, S_FD2);
            else if ({7'd0, f_id} + 16'd1 >= class_count) state <= find_ret;
            else begin
                f_id <= f_id + 1'b1;
                rd({CLASS_TAB[22:12], f_id + 9'd1, 1'b1}, S_FD1);
            end
        S_FD2: begin
            f_rec <= md[22:2];
            found <= 1'b1;
            state <= find_ret;
        end

        // ---------------- LINK(lrec) -> base ----------------
        S_L0: rd(lrec + 21'd14, S_L1);
        S_L1:
            if (md[31]) rd(lrec + 21'd15, S_LR);      // already linked
            else begin
                base <= 0;
                lcur <= lrec;
                rd(lrec + 21'd4, S_L2);
            end
        S_LR: begin
            base  <= md[15:0];
            state <= link_ret;
        end
        S_L2:                                         // md = {this idx, super idx} of lcur
            if (md[15:0] == 0) state <= S_LF;
            else begin
                lsidx <= md[15:0];
                rd(lcur + 21'd2, S_L3);
            end
        S_L3: begin
            lcp <= md[22:2];
            rd(md[22:2] + {3'd0, lsidx, 2'b01}, S_L4);    // Class -> name idx
        end
        S_L4: rd(lcp + {3'd0, md[15:0], 2'b11}, S_L5);   // name hash
        S_L5: find(md, S_L6);
        S_L6:
            if (!found) state <= S_LF;                // e.g. java/lang/Object
            else begin
                lcur <= f_rec;
                rd(f_rec + 21'd14, S_L7);
            end
        S_L7:
            if (md[31]) rd(lcur + 21'd15, S_L8);      // linked: its base is known
            else rd(lcur + 21'd8, S_L9);
        S_L8: begin
            base <= base + md[15:0];
            rd(lcur + 21'd8, S_L10);
        end
        S_L10: begin
            base  <= base + md[15:0];
            state <= S_LF;
        end
        S_L9: begin
            base <= base + md[15:0];
            rd(lcur + 21'd4, S_L2);                   // continue upwards
        end
        S_LF:  wr(lrec + 21'd15, {16'd0, base}, S_LF2);
        S_LF2: wr(lrec + 21'd14, 32'h8000_0000, link_ret);

        default: state <= S_IDLE;
        endcase
    end
endmodule
