package j2asm;

import java.util.*;
import java.util.function.Supplier;

/** Random instructions on bytes, 16-bit numbers and the vectors of them, for the random tests. Vector registers 0 to 2. */
final class RandomSmall {
	final Random rnd; final Supplier<R64> general;
	RandomSmall(Random rnd, Supplier<R64> general) { this.rnd = rnd; this.general = general; }
	static final V[] INTEGER = Arrays.stream(V.values()).filter(V::integer).toArray(V[]::new);
	<T> T pick(T[] a) { return a[rnd.nextInt(a.length)]; }
	Xmm x() { return Xmm.values()[rnd.nextInt(3)]; }
	Ymm y() { return Ymm.values()[rnd.nextInt(3)]; }
	Vec<?> v(boolean wide) { return wide ? y() : x(); }
	R32 e() { return R32.values()[general.get().code()]; }

	/** One with a memory operand at a, which reaches at most room bytes. */
	Op memory(Addr a, boolean writable, int room) {
		var wide = room >= 32 && rnd.nextBoolean();
		var fit = new ArrayList<Supplier<Op>>();
		var b = new Operand.Write8(a); var w = new Operand.Write16(a); var d = new Operand.Write32(a); var q = new Operand.Write64(a); var m = new Operand.WriteV<Object>(a);
		fit.add(() -> new Op.Movzx(e(), b)); fit.add(() -> new Op.Spread(v(rnd.nextBoolean()), b));
		if (writable) { fit.add(() -> new Op.Store8(b, Reg8.values()[general.get().code()])); fit.add(() -> new Op.Store8(b, new Imm(rnd.nextInt(384) - 128))); }
		if (room >= 2) { fit.add(() -> new Op.Movzx(e(), w)); fit.add(() -> new Op.Spread(v(rnd.nextBoolean()), w)); if (writable) fit.add(() -> new Op.Store16(w, rnd.nextBoolean() ? Reg16.values()[general.get().code()] : new Imm(rnd.nextInt(65536)))); }
		if (room >= 4) { fit.add(() -> new Op.WidenLoad(Widening.VPMOVZXBD, x(), d)); fit.add(() -> new Op.Mov32(e(), d)); if (writable) fit.add(() -> new Op.Store32(d, e())); }
		if (room >= 8) { fit.add(() -> new Op.MovqLoad(x(), q)); fit.add(() -> rnd.nextBoolean() ? new Op.WidenLoad(Widening.VPMOVZXBD, y(), q) : new Op.WidenLoad(rnd.nextBoolean() ? Widening.VPMOVZXBW : Widening.VPMOVZXWD, x(), q)); if (writable) fit.add(() -> new Op.MovqStore(q, x())); }
		if (room >= 16) {
			fit.add(() -> new Op.WidenLoad(rnd.nextBoolean() ? Widening.VPMOVZXBW : Widening.VPMOVZXWD, y(), m)); fit.add(() -> new Op.LoadDq(v(wide), m)); fit.add(() -> new Op.Arith(pick(INTEGER), v(wide), v(wide), m));
			fit.add(() -> wide ? new Op.Perm128(y(), y(), m, rnd.nextInt(256)) : new Op.Shufd(x(), m, rnd.nextInt(256))); if (writable) fit.add(() -> new Op.StoreDq(m, v(wide)));
		}
		return fit.get(rnd.nextInt(3) == 0 ? rnd.nextInt(fit.size()) : Math.max(0, fit.size() - 1 - rnd.nextInt(3))).get(); // the widest most of the time
	}
	/** One between registers; now and then a general one, where a pointer may be. */
	Op registers() {
		var wide = rnd.nextBoolean();
		return switch (rnd.nextInt(16)) {
			case 0, 1 -> new Op.MovqIn(x(), general.get()); case 2, 3 -> new Op.MovqOut(general.get(), x()); case 4 -> new Op.MovqCopy(x(), x());
			case 5 -> new Op.Widen(pick(Widening.values()), v(wide), x()); case 6 -> new Op.SpreadX(1 + rnd.nextInt(2), v(wide), x());
			case 7 -> { var s = pick(VShift.values()); yield new Op.ShiftV(s, v(wide), v(wide), 1 + rnd.nextInt(s.bits - 1)); }
			case 8 -> new Op.Shufd(v(wide), v(wide), rnd.nextInt(256)); case 9 -> new Op.Perm128(y(), y(), y(), rnd.nextInt(256));
			default -> new Op.Arith(pick(INTEGER), v(wide), v(wide), v(wide));
		};
	}
}
