package j2asm;

import java.util.*;

/** Every instruction, one record each. Package-private: programs reach them through the typed factories only. */
sealed interface Op extends Line {
	record Mov64(R64 d, Src64 s) implements Op, Keeps {}
	record MovImm(R64 d, long v) implements Op, Keeps {}
	record Store64(Dst64 d, RI64 s) implements Op, Keeps {}
	record Mov32(R32 d, Src32 s) implements Op, Keeps {}
	record Store32(Dst32 d, RI32 s) implements Op, Keeps {}
	record Lea(R64 d, Addr a) implements Op, Keeps {}
	record Not(R64 d) implements Op, Keeps {}
	record Cpuid() implements Op, Keeps {}
	record Xgetbv() implements Op, Keeps {}
	record Alu64(Alu op, R64 d, Src64 s) implements Op, SetsAll {}
	record AluM64(Alu op, Mem64 d, RI64 s) implements Op, SetsAll {}
	record Alu32(Alu op, R32 d, Src32 s) implements Op, SetsAll {}
	record Test(R64 a, R64 b) implements Op, SetsAll {}
	record Neg(R64 d) implements Op, SetsAll {}
	/** inc (by = 1) and dec (by = -1). */
	record Bump(R64 d, int by) implements Op, SetsNoCarry {}
	record Shift(Sh op, R64 d, int n) implements Op, Clobbers { public Shift { if (n < 1 || n > 63) throw new AsmError("shift count must be 1..63, not " + n); } }
	record Imul(R64 d, R64 s) implements Op, Clobbers {}
	record Cmov(Cond c, R64 d, R64 s) implements Op, Uses {}
	record ImulImm(R64 d, R64 s, int v) implements Op, Clobbers {}
	record ImulM(R64 d, Mem64 m) implements Op, Clobbers {}
	record Vzeroupper() implements Op, Keeps {}
	record Movsxd(R64 d, Src32 s) implements Op, Keeps {}
	record Movzx(R32 d, Narrow m) implements Op, Keeps {}
	record Store8(Dst8 d, RI8 s) implements Op, Keeps { public Store8 { fits(s, 8); } }
	record Store16(Dst16 d, RI16 s) implements Op, Keeps { public Store16 { fits(s, 16); } }
	record BroadcastX(Vec<?> d, Xmm s) implements Op, Keeps {}
	record LoadDq(Vec<?> d, VMem<?> m) implements Op, Keeps {}
	record StoreDq(VDst<?> d, Vec<?> s) implements Op, Keeps {}
	record BroadcastI(Vec<?> d, SsSrc s) implements Op, Keeps {}
	record ExtractI128(Xmm d, Ymm s, int half) implements Op, Keeps { public ExtractI128 { if (half != 0 && half != 1) throw new AsmError("a ymm register has halves 0 and 1, not " + half); } }
	record MovdIn(Xmm d, R32 s) implements Op, Keeps {}
	record MovdOut(R32 d, Xmm s) implements Op, Keeps {}
	record Pextrd(R32 d, Xmm s, int lane) implements Op, Keeps { public Pextrd { if (lane < 0 || lane > 3) throw new AsmError("an xmm register has lanes 0 to 3, not " + lane); } }
	record Arith(V op, Vec<?> d, Vec<?> a, VSrc<?> b) implements Op, Keeps {}
	record Scalar(V op, Xmm d, Xmm a, SsSrc b) implements Op, Keeps {}
	record Load(Vec<?> d, VMem<?> m) implements Op, Keeps {}
	record Store(VDst<?> d, Vec<?> s) implements Op, Keeps {}
	record Broadcast(Vec<?> d, Mem32 m) implements Op, Keeps {}
	record LoadSs(Xmm d, Mem32 m) implements Op, Keeps {}
	record StoreSs(Dst32 d, Xmm s) implements Op, Keeps {}
	record Widen(Widening op, Vec<?> d, Xmm s) implements Op, Keeps {}
	/** m is as wide as the instruction reads, which is less than d. */
	record WidenLoad(Widening op, Vec<?> d, Mem m) implements Op, Keeps {
		public WidenLoad { if (!switch (op.bytes(d.wide())) { case 16 -> m instanceof VMem<?>; case 8 -> m instanceof Mem64; default -> m instanceof Mem32; }) throw new AsmError(op + " into " + d + " reads " + op.bytes(d.wide()) + " bytes"); }
	}
	/** vpbroadcastb and vpbroadcastw, from memory. */
	record Spread(Vec<?> d, Narrow m) implements Op, Keeps {}
	/** The same from the lowest byte or 16 bits of a register. */
	record SpreadX(int bytes, Vec<?> d, Xmm s) implements Op, Keeps {}
	record ShiftV(VShift op, Vec<?> d, Vec<?> s, int n) implements Op, Keeps { public ShiftV { if (n < 1 || n >= op.bits) throw new AsmError("shift count must be 1.." + (op.bits - 1) + ", not " + n); } }
	record Shufd(Vec<?> d, VSrc<?> s, int order) implements Op, Keeps { public Shufd { imm8(order, "the order of the lanes"); } }
	record Perm128(Ymm d, Ymm a, VSrc<?> b, int pick) implements Op, Keeps { public Perm128 { imm8(pick, "the choice of halves"); } }
	record MovqIn(Xmm d, R64 s) implements Op, Keeps {}
	record MovqOut(R64 d, Xmm s) implements Op, Keeps {}
	record MovqLoad(Xmm d, Mem64 m) implements Op, Keeps {}
	record MovqStore(Dst64 d, Xmm s) implements Op, Keeps {}
	record MovqCopy(Xmm d, Xmm s) implements Op, Keeps {}
	record Extract128(Xmm d, Ymm s, int half) implements Op, Keeps { public Extract128 { if (half != 0 && half != 1) throw new AsmError("a ymm register has halves 0 and 1, not " + half); } }
	/** A flag setter and what reads its flags. Lowering takes it apart. */
	record Group(Sets setter, List<AfterFlags> rest) implements Op, Straight {}

	/** The registers this instruction overwrites. Exhaustive: a new instruction must say. */
	default List<? extends Reg> writes() {
		return switch (this) {
			case Mov64 i -> List.of(i.d); case MovImm i -> List.of(i.d); case Mov32 i -> List.of(i.d); case Lea i -> List.of(i.d); case Not i -> List.of(i.d);
			case Cpuid i -> List.of(R64.RAX, R64.RBX, R64.RCX, R64.RDX); case Xgetbv i -> List.of(R64.RAX, R64.RDX);
			case Alu64 i -> i.op == Alu.CMP ? List.of() : List.of(i.d); case Alu32 i -> i.op == Alu.CMP ? List.of() : List.of(i.d);
			case Neg i -> List.of(i.d); case Bump i -> List.of(i.d); case Shift i -> List.of(i.d); case Imul i -> List.of(i.d); case ImulImm i -> List.of(i.d); case ImulM i -> List.of(i.d); case Vzeroupper i -> List.of(); case Movsxd i -> List.of(i.d); case BroadcastX i -> List.of(i.d.asReg()); case LoadDq i -> List.of(i.d.asReg()); case StoreDq i -> List.of(); case BroadcastI i -> List.of(i.d.asReg()); case ExtractI128 i -> List.of(i.d); case MovdIn i -> List.of(i.d); case MovdOut i -> List.of(i.d); case Pextrd i -> List.of(i.d); case Cmov i -> List.of(i.d);
			case Arith i -> List.of(i.d.asReg()); case Scalar i -> List.of(i.d); case Load i -> List.of(i.d.asReg()); case Broadcast i -> List.of(i.d.asReg());
			case LoadSs i -> List.of(i.d); case Extract128 i -> List.of(i.d);
			case Store64 i -> List.of(); case Store32 i -> List.of(); case AluM64 i -> List.of(); case Test i -> List.of(); case Store i -> List.of(); case StoreSs i -> List.of(); case Movzx i -> List.of(i.d); case Store8 _, Store16 _, MovqStore _ -> List.of();
			case Widen i -> List.of(i.d.asReg()); case WidenLoad i -> List.of(i.d.asReg()); case Spread i -> List.of(i.d.asReg()); case SpreadX i -> List.of(i.d.asReg()); case ShiftV i -> List.of(i.d.asReg()); case Shufd i -> List.of(i.d.asReg()); case Perm128 i -> List.of(i.d);
			case MovqIn i -> List.of(i.d); case MovqOut i -> List.of(i.d); case MovqLoad i -> List.of(i.d); case MovqCopy i -> List.of(i.d);
			case Group i -> throw new IllegalStateException("a group is lowered first");
		};
	}
	/**
	 * The general registers whose VALUE the result of this instruction is computed from (not those that only give an address). Exhaustive: a new
	 * instruction must say. The verifier and managed mode both use it, so that a result computed from a pointer is marked as possibly a pointer, and
	 * may not move into a vector register, without each instruction having to remember.
	 */
	default List<R64> valueSources() {
		return switch (this) {
			case Mov64 i -> i.s instanceof Gpr64 g ? List.of(g.reg()) : List.of();
			case Mov32 i -> i.s instanceof R32 r ? List.of(wide(r)) : List.of();
			case MovImm _, Store64 _, Store32 _, AluM64 _, Test _, Movzx _, Store8 _, Store16 _, Load _, Store _, Broadcast _, LoadSs _, StoreSs _, Extract128 _, LoadDq _, StoreDq _, BroadcastI _, ExtractI128 _, MovdOut _, Pextrd _, Vzeroupper _, Arith _, Scalar _, BroadcastX _ -> List.of();
			case Lea i -> i.a.index() == null ? List.of(i.a.base()) : List.of(i.a.base(), i.a.index());
			case Not i -> List.of(i.d); case Neg i -> List.of(i.d); case Bump i -> List.of(i.d); case Shift i -> List.of(i.d);
			case Cpuid _ -> List.of(R64.RAX, R64.RCX); case Xgetbv _ -> List.of(R64.RCX);
			case Alu64 i -> i.op == Alu.CMP ? List.of() : i.s instanceof Gpr64 g ? List.of(i.d, g.reg()) : List.of(i.d);
			case Alu32 i -> i.op == Alu.CMP ? List.of() : i.s instanceof R32 r ? List.of(wide(i.d), wide(r)) : List.of(wide(i.d));
			case Imul i -> List.of(i.d, i.s); case ImulImm i -> List.of(i.s); case ImulM i -> List.of(i.d);
			case Movsxd i -> i.s instanceof R32 r ? List.of(wide(r)) : List.of();
			case Cmov i -> List.of(i.d, i.s);
			case MovdIn i -> List.of(wide(i.s));
			case MovqIn i -> List.of(i.s); // all 64 bits of it
			case Widen _, WidenLoad _, Spread _, SpreadX _, ShiftV _, Shufd _, Perm128 _, MovqOut _, MovqLoad _, MovqStore _, MovqCopy _ -> List.of(); // vector registers and memory only, and no pointer is ever in those
			case Group _ -> throw new IllegalStateException("a group is lowered first");
		};
	}
	static R64 wide(R32 r) { return R64.values()[r.code()]; }
	/**
	 * The vector registers read as a WHOLE register (every lane that the width of the instruction reaches). Exhaustive: a new instruction must say.
	 * A register that only its lowest lane was written to (a float parameter, or a scalar result computed from one) may not be read this way.
	 */
	default List<Reg> readsWhole() {
		return switch (this) {
			case Arith i -> {
				if ((i.op == V.VXORPS || i.op == V.VPXOR) && i.a == i.b) yield List.of(); // zero, whatever it held
				var out = new ArrayList<Reg>(List.of(i.a.asReg()));
				if (i.op.accumulates()) out.add(i.d.asReg());
				if (i.b instanceof Vec<?> r) out.add(r.asReg());
				yield out;
			}
			case Store i -> List.of(i.s.asReg()); case StoreDq i -> List.of(i.s.asReg());
			case Extract128 i -> List.of(i.s); case ExtractI128 i -> List.of(i.s); case Pextrd i -> List.of(i.s);
			case Mov64 _, MovImm _, Store64 _, Mov32 _, Store32 _, Lea _, Not _, Cpuid _, Xgetbv _, Alu64 _, AluM64 _, Alu32 _, Test _, Neg _, Bump _, Shift _, Imul _, ImulImm _, ImulM _, Cmov _, Movsxd _, Vzeroupper _,
				Scalar _, Load _, LoadDq _, Broadcast _, BroadcastX _, BroadcastI _, LoadSs _, StoreSs _, MovdIn _, MovdOut _, Movzx _, Store8 _, Store16 _ -> List.of();
			case Widen i -> i.op.bytes(i.d.wide()) > 4 ? List.of(i.s) : List.of(); // 8 or 16 bytes; the one that reads 4 stays in the lowest lane
			case ShiftV i -> List.of(i.s.asReg()); case Shufd i -> i.s instanceof Vec<?> r ? List.of(r.asReg()) : List.of();
			case Perm128 i -> i.b instanceof Vec<?> r ? List.of(i.a, r.asReg()) : List.of(i.a);
			case MovqOut i -> List.of(i.s); case MovqStore i -> List.of(i.s); case MovqCopy i -> List.of(i.s); // 64 bits are the lowest two lanes
			case WidenLoad _, Spread _, SpreadX _, MovqIn _, MovqLoad _ -> List.of();
			case Group _ -> throw new IllegalStateException("a group is lowered first");
		};
	}
	/** The vector registers of which only the lowest lane is read. Exhaustive. */
	default List<Reg> readsLow() {
		return switch (this) {
			case Scalar i -> {
				var out = new ArrayList<Reg>(List.of(i.a));
				if (i.op.accumulates()) out.add(i.d);
				if (i.b instanceof Xmm r) out.add(r);
				yield out;
			}
			case StoreSs i -> List.of(i.s); case BroadcastX i -> List.of(i.s); case MovdOut i -> List.of(i.s);
			case BroadcastI i -> i.s instanceof Xmm r ? List.of(r) : List.of();
			case Mov64 _, MovImm _, Store64 _, Mov32 _, Store32 _, Lea _, Not _, Cpuid _, Xgetbv _, Alu64 _, AluM64 _, Alu32 _, Test _, Neg _, Bump _, Shift _, Imul _, ImulImm _, ImulM _, Cmov _, Movsxd _, Vzeroupper _,
				Arith _, Load _, LoadDq _, Broadcast _, LoadSs _, Store _, StoreDq _, Extract128 _, ExtractI128 _, MovdIn _, Pextrd _, Movzx _, Store8 _, Store16 _ -> List.of();
			case Widen i -> i.op.bytes(i.d.wide()) > 4 ? List.of() : List.of(i.s); case SpreadX i -> List.of(i.s);
			case WidenLoad _, Spread _, ShiftV _, Shufd _, Perm128 _, MovqIn _, MovqOut _, MovqLoad _, MovqStore _, MovqCopy _ -> List.of();
			case Group _ -> throw new IllegalStateException("a group is lowered first");
		};
	}
	/**
	 * The vector register whose upper lanes flow into the result unchanged, or null when the instruction writes the whole destination. A scalar float
	 * instruction writes lane 0 and leaves lanes 1 to 3 as they were in its first source (in the accumulator for the fused ones), so the result is
	 * only as defined as that source is. Exhaustive: a new instruction must say.
	 */
	default Reg upperFrom() {
		return switch (this) {
			case Scalar i -> i.op.accumulates() ? i.d : i.a;
			case Arith _, Load _, LoadDq _, Broadcast _, BroadcastX _, BroadcastI _, LoadSs _, Extract128 _, ExtractI128 _, MovdIn _ -> null; // written whole: lanes the instruction does not fill are cleared
			case Mov64 _, MovImm _, Store64 _, Mov32 _, Store32 _, Lea _, Not _, Cpuid _, Xgetbv _, Alu64 _, AluM64 _, Alu32 _, Test _, Neg _, Bump _, Shift _, Imul _, ImulImm _, ImulM _, Cmov _, Movsxd _, Vzeroupper _,
				Store _, StoreDq _, StoreSs _, MovdOut _, Pextrd _, Movzx _, Store8 _, Store16 _ -> null; // no vector register is written
			case Widen _, WidenLoad _, Spread _, SpreadX _, ShiftV _, Shufd _, Perm128 _, MovqIn _, MovqLoad _, MovqCopy _ -> null; // written whole: the lanes above the result are cleared
			case MovqOut _, MovqStore _ -> null; // no vector register is written
			case Group _ -> throw new IllegalStateException("a group is lowered first");
		};
	}
	/** The CPU feature it needs, or null for the baseline. Exhaustive. */
	default Feature needs() {
		return switch (this) {
			case Arith i -> i.op.integer() ? integer(i.d) : i.op.needs;
			case Scalar i -> i.op.needs;
			case Load _, Store _, Broadcast _, LoadSs _, StoreSs _, Extract128 _, Vzeroupper _, LoadDq _, StoreDq _, MovdIn _, MovdOut _, Pextrd _ -> Feature.AVX;
			case BroadcastX _, BroadcastI _, ExtractI128 _, Spread _, SpreadX _, Perm128 _ -> Feature.AVX2;
			case Widen i -> integer(i.d); case WidenLoad i -> integer(i.d); case ShiftV i -> integer(i.d); case Shufd i -> integer(i.d);
			case MovqIn _, MovqOut _, MovqLoad _, MovqStore _, MovqCopy _ -> Feature.AVX;
			case Mov64 _, MovImm _, Store64 _, Mov32 _, Store32 _, Lea _, Not _, Cpuid _, Xgetbv _, Alu64 _, AluM64 _, Alu32 _, Test _, Neg _, Bump _, Shift _, Imul _, ImulImm _, ImulM _, Cmov _, Movsxd _, Movzx _, Store8 _, Store16 _ -> null;
			case Group _ -> throw new IllegalStateException("a group is lowered first");
		};
	}
	/** Its memory operand, or null. Exhaustive: the count of unchecked operands (Code.raw) rests on it. */
	default Addr memory() {
		return switch (this) {
			case Mov64 i -> of(i.s); case Mov32 i -> of(i.s); case Movsxd i -> of(i.s); case Alu64 i -> of(i.s); case Alu32 i -> of(i.s);
			case Arith i -> of(i.b); case Scalar i -> of(i.b); case BroadcastI i -> of(i.s);
			case ImulM i -> i.m.addr(); case LoadDq i -> i.m.addr(); case Load i -> i.m.addr(); case Broadcast i -> i.m.addr(); case LoadSs i -> i.m.addr();
			case Store64 i -> i.d.addr(); case Store32 i -> i.d.addr(); case AluM64 i -> i.d.addr(); case StoreDq i -> i.d.addr(); case Store i -> i.d.addr(); case StoreSs i -> i.d.addr(); case Movzx i -> i.m.addr(); case Store8 i -> i.d.addr(); case Store16 i -> i.d.addr();
			case WidenLoad i -> i.m.addr(); case Spread i -> i.m.addr(); case Shufd i -> of(i.s); case Perm128 i -> of(i.b); case MovqLoad i -> i.m.addr(); case MovqStore i -> i.d.addr();
			case Lea _, MovImm _, Not _, Cpuid _, Xgetbv _, Test _, Neg _, Bump _, Shift _, Imul _, ImulImm _, Cmov _, Vzeroupper _, BroadcastX _, ExtractI128 _, Extract128 _, MovdIn _, MovdOut _, Pextrd _,
				Widen _, SpreadX _, ShiftV _, MovqIn _, MovqOut _, MovqCopy _ -> null; // lea computes an address and reads nothing
			case Group _ -> throw new IllegalStateException("a group is lowered first");
		};
	}
	/** Integer vectors: 256 bits need AVX2, 128 bits only AVX. */
	private static Feature integer(Vec<?> d) { return d.wide() ? Feature.AVX2 : Feature.AVX; }
	private static void imm8(int v, String what) { if (v < 0 || v > 255) throw new AsmError(what + " is a number from 0 to 255, not " + v); }
	private static Addr of(Object operand) { return operand instanceof Mem m ? m.addr() : null; }
	/** A constant that a store of so many bits can hold, read as signed or as unsigned. */
	private static void fits(Object s, int bits) { if (s instanceof Imm i && (i.v() < -(1 << bits - 1) || i.v() >= 1 << bits)) throw new AsmError(i.v() + " does not fit in " + bits + " bits"); }
	/** Groups taken apart, in order. */
	static List<Op> flat(List<? extends Straight> body) {
		var out = new ArrayList<Op>();
		for (var s : body) if (s instanceof Group g) { out.add((Op) g.setter); for (var r : g.rest) out.add((Op) r); } else out.add((Op) s);
		return out;
	}
}
