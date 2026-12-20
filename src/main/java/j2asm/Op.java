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
			case Store64 i -> List.of(); case Store32 i -> List.of(); case AluM64 i -> List.of(); case Test i -> List.of(); case Store i -> List.of(); case StoreSs i -> List.of();
			case Group i -> throw new IllegalStateException("a group is lowered first");
		};
	}
	/** The CPU feature it needs, or null for the baseline. */
	default Feature needs() {
		return switch (this) {
			case Arith i -> i.op.integer() && !i.d.wide() ? Feature.AVX : i.op.needs;
			case Scalar i -> i.op.needs;
			case Load i -> Feature.AVX; case Store i -> Feature.AVX; case Broadcast i -> Feature.AVX; case LoadSs i -> Feature.AVX; case StoreSs i -> Feature.AVX; case Extract128 i -> Feature.AVX; case BroadcastX i -> Feature.AVX2; case Vzeroupper i -> Feature.AVX; case LoadDq i -> Feature.AVX; case StoreDq i -> Feature.AVX; case BroadcastI i -> Feature.AVX2; case ExtractI128 i -> Feature.AVX2; case MovdIn i -> Feature.AVX; case MovdOut i -> Feature.AVX; case Pextrd i -> Feature.AVX;
			default -> null;
		};
	}
	/** Its memory operand, or null. */
	default Addr memory() {
		return switch (this) {
			case Mov64 i when i.s instanceof Mem m -> m.addr(); case Mov32 i when i.s instanceof Mem m -> m.addr(); case Movsxd i when i.s instanceof Mem m -> m.addr(); case ImulM i -> i.m.addr(); case LoadDq i -> i.m.addr(); case StoreDq i -> i.d.addr(); case BroadcastI i when i.s instanceof Mem m -> m.addr();
			case Alu64 i when i.s instanceof Mem m -> m.addr(); case Alu32 i when i.s instanceof Mem m -> m.addr();
			case Arith i when i.b instanceof Mem m -> m.addr(); case Scalar i when i.b instanceof Mem m -> m.addr();
			case Store64 i -> i.d.addr(); case Store32 i -> i.d.addr(); case AluM64 i -> i.d.addr();
			case Load i -> i.m.addr(); case Store i -> i.d.addr(); case Broadcast i -> i.m.addr(); case LoadSs i -> i.m.addr(); case StoreSs i -> i.d.addr();
			default -> null;
		};
	}
	/** Groups taken apart, in order. */
	static List<Op> flat(List<? extends Straight> body) {
		var out = new ArrayList<Op>();
		for (var s : body) if (s instanceof Group g) { out.add((Op) g.setter); for (var r : g.rest) out.add((Op) r); } else out.add((Op) s);
		return out;
	}
}
