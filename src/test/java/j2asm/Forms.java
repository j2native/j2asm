package j2asm;

import java.lang.foreign.MemorySegment;
import java.util.*;
import static j2asm.Asm.*;
import static j2asm.R64.*;

/**
 * Every form of every instruction that touches a vector register or memory, over a few registers: ymm0 to ymm3, rax, r10 and r11 are loaded from the first
 * buffer, one instruction runs, and all of them are written to the second. Its memory operand is the third buffer.
 */
final class Forms {
	static final int BYTES = 4 * 32 + 3 * 8;
	static final R64[] GENERAL = { RAX, R10, R11 };
	static final List<V> SCALARS = List.of(V.VADDSS, V.VSUBSS, V.VMULSS, V.VFMADD231SS);

	static Fn<Call3<MemorySegment, MemorySegment, MemorySegment, Void>> function(int k, long memory) {
		return fn(in(i8), out(i8), out(i8), retVoid, (p, q, m) -> {
			var s = new ArrayList<Straight>();
			for (var v = 0; v < 4; v++) s.add(vmovdqu(Ymm.values()[v], ymmword(p, 32 * v)));
			for (var g = 0; g < 3; g++) s.add(mov(GENERAL[g], qword(p, 128 + 8 * g)));
			s.add((Straight) all(MemOps.at(m, null, 0)).get(k));
			for (var v = 0; v < 4; v++) s.add(vmovdqu(ymmword(q, 32 * v), Ymm.values()[v]));
			for (var g = 0; g < 3; g++) s.add(mov(qword(q, 128 + 8 * g), GENERAL[g]));
			return code(block(s.toArray(Straight[]::new)).ret()).given(p.has(BYTES), q.has(BYTES), m.has(memory));
		});
	}
	static Xmm x(int n) { return Xmm.values()[n]; }
	static Ymm y(int n) { return Ymm.values()[n]; }
	static List<Op> all(Addr at) {
		var out = new ArrayList<Op>();
		for (var wide : new boolean[] { false, true }) for (var r : new int[][] { { 2, 0, 1 }, { 0, 0, 1 }, { 1, 0, 1 }, { 3, 2, 2 } }) vectors(out, wide, r[0], r[1], r[2], at);
		memory(out, at);
		return out;
	}
	static void vectors(List<Op> out, boolean wide, int nd, int na, int nb, Addr at) {
		var m = new Operand.WriteV<Object>(at); var q = new Operand.Write64(at); var d4 = new Operand.Write32(at); var w = new Operand.Write16(at); var b1 = new Operand.Write8(at);
		Vec<?> d = wide ? y(nd) : x(nd), a = wide ? y(na) : x(na), b = wide ? y(nb) : x(nb); var gd = GENERAL[nd % 3]; var ga = GENERAL[na % 3]; var ed = R32.values()[gd.code()]; var ea = R32.values()[ga.code()];
		for (var v : V.values()) if (!SCALARS.contains(v)) out.addAll(List.of(new Op.Arith(v, d, a, b), new Op.Arith(v, d, a, m)));
		for (var v : Widening.values()) out.addAll(List.of(new Op.Widen(v, d, x(na)), new Op.WidenLoad(v, d, v.bytes(wide) == 16 ? m : v.bytes(wide) == 8 ? q : d4)));
		for (var v : VShift.values()) for (var n : new int[] { 1, 7, v.bits - 1 }) out.add(new Op.ShiftV(v, d, a, n));
		for (var o : new int[] { 0x00, 0x1B, 0x4E, 0xE4, 0xFF }) out.addAll(List.of(new Op.Shufd(d, a, o), new Op.Shufd(d, m, o)));
		out.addAll(List.of(new Op.SpreadX(1, d, x(na)), new Op.SpreadX(2, d, x(na)), new Op.Spread(d, b1), new Op.Spread(d, w), new Op.BroadcastX(d, x(na)), new Op.BroadcastI(d, x(na)), new Op.BroadcastI(d, d4), new Op.Broadcast(d, d4),
			new Op.Load(d, m), new Op.LoadDq(d, m), new Op.Store(m, a), new Op.StoreDq(m, a)));
		if (wide) {
			for (var pick : new int[] { 0x20, 0x31, 0x01, 0x12, 0x83, 0x38, 0x88, 0x75 }) out.addAll(List.of(new Op.Perm128(y(nd), y(na), y(nb), pick), new Op.Perm128(y(nd), y(na), m, pick)));
			for (var half = 0; half < 2; half++) out.addAll(List.of(new Op.Extract128(x(nd), y(na), half), new Op.ExtractI128(x(nd), y(na), half)));
			return;
		}
		for (var v : SCALARS) out.addAll(List.of(new Op.Scalar(v, x(nd), x(na), x(nb)), new Op.Scalar(v, x(nd), x(na), d4)));
		for (var lane = 0; lane < 4; lane++) out.add(new Op.Pextrd(ed, x(na), lane));
		out.addAll(List.of(new Op.MovqIn(x(nd), ga), new Op.MovqOut(gd, x(na)), new Op.MovqLoad(x(nd), q), new Op.MovqStore(q, x(na)), new Op.MovqCopy(x(nd), x(na)), new Op.MovdIn(x(nd), ea), new Op.MovdOut(ed, x(na)), new Op.LoadSs(x(nd), d4), new Op.StoreSs(d4, x(na))));
		out.addAll(List.of(new Op.Mov64(gd, ga), new Op.Mov32(ed, ea), new Op.Not(gd), new Op.Neg(gd), new Op.Bump(gd, 1), new Op.Shift(Sh.RIGHT, gd, 3), new Op.Imul(gd, ga), new Op.ImulImm(gd, ga, 7), new Op.Movsxd(gd, ea), new Op.Lea(gd, new Addr(ga, GENERAL[nb % 3], 2, 5, null))));
		for (var v : Alu.values()) out.addAll(List.of(new Op.Alu64(v, gd, ga), new Op.Alu32(v, ed, ea)));
	}
	static void memory(List<Op> out, Addr at) {
		var q = new Operand.Write64(at); var d = new Operand.Write32(at); var w = new Operand.Write16(at); var b = new Operand.Write8(at);
		out.addAll(List.of(new Op.Movzx(R32.EAX, b), new Op.Movzx(R32.R10D, w), new Op.Store8(b, Reg8.AL), new Op.Store8(b, Reg8.R11B), new Op.Store8(b, new Imm(200)), new Op.Store16(w, Reg16.AX), new Op.Store16(w, Reg16.R10W), new Op.Store16(w, new Imm(40000)),
			new Op.Mov32(R32.EAX, d), new Op.Store32(d, R32.EAX), new Op.Store32(d, new Imm(7)), new Op.Mov64(RAX, q), new Op.Store64(q, RAX), new Op.Store64(q, new Imm(7)), new Op.Movsxd(RAX, d), new Op.ImulM(RAX, q), new Op.Alu64(Alu.ADD, RAX, q), new Op.Alu32(Alu.ADD, R32.EAX, d),
			new Op.AluM64(Alu.ADD, q, RAX), new Op.AluM64(Alu.CMP, q, RAX)));
	}
}
