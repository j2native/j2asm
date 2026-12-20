package j2asm;

/** Line to bytes. The encodings are chosen to match what clang's assembler picks, so the two can be compared byte for byte. */
final class Encode {
	static void line(Emitter e, Line line) {
		switch (line) {
			case Ctl.Bind l -> e.bind(l.l());
			case Ctl.Jump j -> { e.b(0xE9); e.rel32(j.l()); }
			case Ctl.Jcc j -> { e.b(0x0F, 0x80 + j.c().code()); e.rel32(j.l()); }
			case Ctl.Push p -> { e.rex(false, 0, 0, p.r().code() >> 3); e.b(0x50 + p.r().low()); }
			case Ctl.Pop p -> { e.rex(false, 0, 0, p.r().code() >> 3); e.b(0x58 + p.r().low()); }
			case Ctl.Vzeroupper v -> e.b(0xC5, 0xF8, 0x77);
			case Ctl.Return r -> e.b(0xC3);
			case Ctl.Arg a -> op(e, a.load());
			case Ctl.Ud2 u -> e.b(0x0F, 0x0B);
			case Ctl.Report r -> { e.b(0x4C, 0x8B, 0x9C, 0x24).i32(r.disp()); e.b(0x41, 0xC7, 0x03).i32(r.id()); } // mov r11, [rsp+disp]; mov dword ptr [r11], id
			case Op o -> op(e, o);
		}
	}
	static void op(Emitter e, Op ins) {
		switch (ins) {
			case Op.Mov64(var d, var s) -> {
				switch (s) {
					case Gpr64 r -> e.rr(0, true, o(0x89), r.reg().code(), d.code());
					case Mem64 m -> e.rm(0, true, o(0x8B), d.code(), m.addr());
					case Imm i -> movImm(e, d, i.v());
				}
			}
			case Op.MovImm(var d, var v) -> movImm(e, d, v);
			case Op.Store64(var d, var s) -> {
				switch (s) {
					case Gpr64 r -> e.rm(0, true, o(0x89), r.reg().code(), d.addr());
					case Imm i -> { e.rm(0, true, o(0xC7), 0, d.addr()); e.i32(i.v()); }
				}
			}
			case Op.Mov32(var d, var s) -> {
				switch (s) {
					case R32 r -> e.rr(0, false, o(0x89), r.code(), d.code());
					case Mem32 m -> e.rm(0, false, o(0x8B), d.code(), m.addr());
					case Imm i -> { e.rex(false, 0, 0, d.code() >> 3); e.b(0xB8 + d.low()).i32(i.v()); }
				}
			}
			case Op.Store32(var d, var s) -> {
				switch (s) {
					case R32 r -> e.rm(0, false, o(0x89), r.code(), d.addr());
					case Imm i -> { e.rm(0, false, o(0xC7), 0, d.addr()); e.i32(i.v()); }
				}
			}
			case Op.Lea(var d, var a) -> e.rm(0, true, o(0x8D), d.code(), a);
			case Op.Alu64(var a, var d, var s) -> {
				switch (s) {
					case Gpr64 r -> e.rr(0, true, o(a.base + 1), r.reg().code(), d.code());
					case Mem64 m -> e.rm(0, true, o(a.base + 3), d.code(), m.addr());
					case Imm i -> aluImm(e, true, a, d.code(), i.v());
				}
			}
			case Op.Alu32(var a, var d, var s) -> {
				switch (s) {
					case R32 r -> e.rr(0, false, o(a.base + 1), r.code(), d.code());
					case Mem32 m -> e.rm(0, false, o(a.base + 3), d.code(), m.addr());
					case Imm i -> aluImm(e, false, a, d.code(), i.v());
				}
			}
			case Op.AluM64(var a, var d, var s) -> {
				switch (s) {
					case Gpr64 r -> e.rm(0, true, o(a.base + 1), r.reg().code(), d.addr());
					case Imm i -> {
						var small = i.v() == (byte) i.v();
						e.rm(0, true, o(small ? 0x83 : 0x81), a.ext, d.addr());
						if (small) e.b(i.v()); else e.i32(i.v());
					}
				}
			}
			case Op.Imul(var d, var s) -> e.rr(0, true, o(0x0F, 0xAF), d.code(), s.code());
			case Op.ImulImm(var d, var s, var v) -> { var small = v == (byte) v; e.rr(0, true, o(small ? 0x6B : 0x69), d.code(), s.code()); if (small) e.b(v); else e.i32(v); }
			case Op.ImulM(var d, var m) -> e.rm(0, true, o(0x0F, 0xAF), d.code(), m.addr());
			case Op.Vzeroupper z -> e.b(0xC5, 0xF8, 0x77);
			case Op.Movsxd(var d, var s) -> { switch (s) { case R32 r -> e.rr(0, true, o(0x63), d.code(), r.code()); case Mem32 m -> e.rm(0, true, o(0x63), d.code(), m.addr()); case Imm i -> throw new AsmError("movsxd takes a register or memory, not a constant"); } }
			case Op.Movzx(var d, var m) -> e.rm(0, false, o(0x0F, m instanceof Mem8 ? 0xB6 : 0xB7), d.code(), m.addr());
			case Op.Store8(var d, var s) -> { switch (s) { case Reg8 r -> e.storeByte(r.code(), d.addr()); case Imm i -> { e.rm(0, false, o(0xC6), 0, d.addr()); e.b(i.v()); } } }
			case Op.Store16(var d, var s) -> { switch (s) { case Reg16 r -> e.rm(0x66, false, o(0x89), r.code(), d.addr()); case Imm i -> { e.rm(0x66, false, o(0xC7), 0, d.addr()); e.b(i.v(), i.v() >> 8); } } }
			case Op.BroadcastX(var d, var s) -> e.vexRR(1, 2, false, d.wide(), 0x18, d.asReg().code(), 0, s.code());
			case Op.Test(var a, var b) -> e.rr(0, true, o(0x85), b.code(), a.code());
			case Op.Shift(var k, var d, var n) -> { e.rr(0, true, o(n == 1 ? 0xD1 : 0xC1), k.ext, d.code()); if (n != 1) e.b(n); }
			case Op.Bump(var d, var by) -> e.rr(0, true, o(0xFF), by > 0 ? 0 : 1, d.code());
			case Op.Not(var d) -> e.rr(0, true, o(0xF7), 2, d.code());
			case Op.Neg(var d) -> e.rr(0, true, o(0xF7), 3, d.code());
			case Op.Cmov(var c, var d, var s) -> e.rr(0, true, o(0x0F, 0x40 + c.code()), d.code(), s.code());
			case Op.Cpuid c -> e.b(0x0F, 0xA2);
			case Op.Xgetbv x -> e.b(0x0F, 0x01, 0xD0);
			case Op.Arith(var v, var d, var a, var b) -> {
				switch (b) {
					case Vec<?> r -> vecRR(e, v, d.wide(), d.asReg().code(), a.asReg().code(), r.asReg().code());
					case VMem<?> m -> e.vexRM(v.pp, v.map, false, d.wide(), v.opc, d.asReg().code(), a.asReg().code(), m.addr());
				}
			}
			case Op.Scalar(var v, var d, var a, var b) -> {
				switch (b) {
					case Xmm r -> vecRR(e, v, false, d.code(), a.code(), r.code());
					case Mem32 m -> e.vexRM(v.pp, v.map, false, false, v.opc, d.code(), a.code(), m.addr());
				}
			}
			case Op.Load(var d, var m) -> e.vexRM(0, 1, false, d.wide(), 0x10, d.asReg().code(), 0, m.addr());
			case Op.Store(var m, var s) -> e.vexRM(0, 1, false, s.wide(), 0x11, s.asReg().code(), 0, m.addr());
			case Op.LoadDq(var d, var m) -> e.vexRM(2, 1, false, d.wide(), 0x6F, d.asReg().code(), 0, m.addr());
			case Op.StoreDq(var m, var s) -> e.vexRM(2, 1, false, s.wide(), 0x7F, s.asReg().code(), 0, m.addr());
			case Op.BroadcastI(var d, var s) -> { switch (s) { case Xmm r -> e.vexRR(1, 2, false, d.wide(), 0x58, d.asReg().code(), 0, r.code()); case Mem32 m -> e.vexRM(1, 2, false, d.wide(), 0x58, d.asReg().code(), 0, m.addr()); } }
			case Op.ExtractI128(var d, var s, var half) -> { e.vexRR(1, 3, false, true, 0x39, s.code(), 0, d.code()); e.b(half); }
			case Op.MovdIn(var d, var s) -> e.vexRR(1, 1, false, false, 0x6E, d.code(), 0, s.code());
			case Op.MovdOut(var d, var s) -> e.vexRR(1, 1, false, false, 0x7E, s.code(), 0, d.code());
			case Op.Pextrd(var d, var s, var lane) -> { e.vexRR(1, 3, false, false, 0x16, s.code(), 0, d.code()); e.b(lane); }
			case Op.Broadcast(var d, var m) -> e.vexRM(1, 2, false, d.wide(), 0x18, d.asReg().code(), 0, m.addr());
			case Op.LoadSs(var d, var m) -> e.vexRM(2, 1, false, false, 0x10, d.code(), 0, m.addr());
			case Op.StoreSs(var m, var s) -> e.vexRM(2, 1, false, false, 0x11, s.code(), 0, m.addr());
			case Op.Extract128(var d, var s, var half) -> { e.vexRR(1, 3, false, true, 0x19, s.code(), 0, d.code()); e.b(half); }
			case Op.Widen(var w, var d, var s) -> e.vexRR(1, 2, false, d.wide(), w.opc, d.asReg().code(), 0, s.code());
			case Op.WidenLoad(var w, var d, var m) -> e.vexRM(1, 2, false, d.wide(), w.opc, d.asReg().code(), 0, m.addr());
			case Op.Spread(var d, var m) -> e.vexRM(1, 2, false, d.wide(), m.bytes() == 1 ? 0x78 : 0x79, d.asReg().code(), 0, m.addr());
			case Op.SpreadX(var size, var d, var s) -> e.vexRR(1, 2, false, d.wide(), size == 1 ? 0x78 : 0x79, d.asReg().code(), 0, s.code());
			case Op.ShiftV(var k, var d, var s, var n) -> { e.vexRR(1, 1, false, d.wide(), k.opc, k.ext, d.asReg().code(), s.asReg().code()); e.b(n); }
			case Op.Shufd(var d, var s, var order) -> {
				switch (s) { case Vec<?> r -> e.vexRR(1, 1, false, d.wide(), 0x70, d.asReg().code(), 0, r.asReg().code()); case VMem<?> m -> e.vexRM(1, 1, false, d.wide(), 0x70, d.asReg().code(), 0, m.addr()); }
				e.b(order);
			}
			case Op.Perm128(var d, var a, var b, var pick) -> {
				switch (b) { case Vec<?> r -> e.vexRR(1, 3, false, true, 0x46, d.code(), a.code(), r.asReg().code()); case VMem<?> m -> e.vexRM(1, 3, false, true, 0x46, d.code(), a.code(), m.addr()); }
				e.b(pick);
			}
			case Op.MovqIn(var d, var s) -> e.vexRR(1, 1, true, false, 0x6E, d.code(), 0, s.code());
			case Op.MovqOut(var d, var s) -> e.vexRR(1, 1, true, false, 0x7E, s.code(), 0, d.code());
			case Op.MovqLoad(var d, var m) -> e.vexRM(2, 1, false, false, 0x7E, d.code(), 0, m.addr());
			case Op.MovqStore(var m, var s) -> e.vexRM(1, 1, false, false, 0xD6, s.code(), 0, m.addr());
			case Op.MovqCopy(var d, var s) -> { // the store form turned round saves a byte when only the source is a high register, and clang uses it
				if (s.code() >= 8 && d.code() < 8) e.vexRR(1, 1, false, false, 0xD6, s.code(), 0, d.code()); else e.vexRR(2, 1, false, false, 0x7E, d.code(), 0, s.code());
			}
			case Op.Group g -> throw new IllegalStateException("a group is lowered first");
		}
	}
	static int[] o(int... opcode) { return opcode; }
	static void vecRR(Emitter e, V v, boolean wide, int d, int a, int b) {
		// a high register in the second source costs one more prefix byte; commutative ops swap to avoid it, as clang does
		var swap = v.commutes && v.map == 1 && b >= 8 && a < 8;
		e.vexRR(v.pp, v.map, false, wide, v.opc, d, swap ? b : a, swap ? a : b);
	}
	static void movImm(Emitter e, R64 d, long imm) {
		if (imm == (int) imm) { e.rr(0, true, o(0xC7), 0, d.code()); e.i32((int) imm); }
		else { e.rex(true, 0, 0, d.code() >> 3); e.b(0xB8 + d.low()).i64(imm); }
	}
	static void aluImm(Emitter e, boolean w, Alu a, int reg, int imm) {
		if (imm == (byte) imm) { e.rr(0, w, o(0x83), a.ext, reg); e.b(imm); }
		else if (reg == 0) { e.rex(w, 0, 0, 0); e.b(a.base + 5).i32(imm); }
		else { e.rr(0, w, o(0x81), a.ext, reg); e.i32(imm); }
	}
}
