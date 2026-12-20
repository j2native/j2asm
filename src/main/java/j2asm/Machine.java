package j2asm;

import java.lang.foreign.*;
import java.util.Arrays;
import static java.lang.foreign.ValueLayout.*;

/** The registers, flags and buffers of one managed run. Every register remembers whether it was written and which buffer it points into. */
final class Machine {
	static final int NONE = -1, UNSET = -2;
	final long[] g = new long[16];
	final int[] from = new int[16];       // the argument a register's pointer came from, NONE for a number, UNSET for nothing
	final int[][] v = new int[16][];      // vector registers as eight 32-bit lanes, null when never written
	final MemorySegment[] buffers;
	int flags, defined;                   // State.CF .. PF: their values, and which of them mean anything
	Op now;
	/** A test may pretend the bytes of buffers whose size is not real (counts up to 2^60): the width asked for in, a scratch slice out. */
	java.util.function.IntFunction<MemorySegment> virtual;

	Machine(int args) { buffers = new MemorySegment[args]; Arrays.fill(from, UNSET); }
	void number(int r, long x) { g[r] = x; from[r] = NONE; }
	void pointer(int r, int arg, MemorySegment s) { buffers[arg] = s; g[r] = s.address(); from[r] = arg; }
	AsmFault fault(String m) { return new AsmFault(now == null ? m : Print.line(now) + ": " + m); }

	long get(R64 r) {
		if (from[r.code()] == UNSET) throw fault(r.text() + " was never written");
		return g[r.code()];
	}
	long get32(R32 r) { return get(R64.values()[r.code()]) & 0xffffffffL; }
	int[] get(Reg r) { if (v[r.code()] == null) throw fault(r.text() + " was never written"); return v[r.code()]; }
	long get(Src64 s) { return switch (s) { case Gpr64 r -> get(r.reg()); case Imm i -> i.v(); case Mem64 m -> at(m.addr(), 8, false).get(JAVA_LONG_UNALIGNED, 0); }; }
	long get(Src32 s) { return switch (s) { case R32 r -> get32(r); case Imm i -> i.v() & 0xffffffffL; case Mem32 m -> at(m.addr(), 4, false).get(JAVA_INT_UNALIGNED, 0) & 0xffffffffL; }; }
	int origin(Src64 s) { return s instanceof Gpr64 r ? from[r.reg().code()] : NONE; }
	Object result(Kind k) {
		now = null;
		if ((k == Kind.INT64 || k == Kind.COUNT) && derived(0)) throw fault("returns a pointer, or a number computed from one");
		return switch (k) { case INT64, COUNT -> get(R64.RAX); case FLOAT32 -> Float.intBitsToFloat(get((Reg) Xmm.XMM0)[0]); case NOTHING, POINTER -> null; };
	}

	/** The bytes an operand reaches, or a fault: the base must be a pointer, and the whole access inside the buffer that pointer came from. */
	MemorySegment at(Addr a, int width, boolean store) {
		var base = get(a.base());
		var index = a.index() == null ? 0 : get(a.index());
		var arg = from[a.base().code()];
		if (arg < 0) throw fault(a.base().text() + " holds the number " + base + ", not a pointer");
		var s = buffers[arg];
		var off = base + index * a.scale() + a.disp() - s.address();
		if (off < 0 || off > s.byteSize() - width) throw fault("reaches byte " + off + " of argument " + (arg + 1) + ", which has " + s.byteSize());
		if (store && s.isReadOnly()) throw fault("argument " + (arg + 1) + " is read-only");
		return virtual == null ? s.asSlice(off, width) : virtual.apply(width);
	}
	int[] lanes(MemorySegment s) {
		var x = new int[8];
		for (var i = 0; i < s.byteSize() / 4; i++) x[i] = s.get(JAVA_INT_UNALIGNED, i * 4L);
		return x;
	}
	int[] lanes(VSrc<?> s, boolean wide) { return switch (s) { case Vec<?> r -> get(r.asReg()); case VMem<?> m -> lanes(at(m.addr(), wide ? 32 : 16, false)); }; }
	void leaks(boolean pointer) { if (pointer) throw fault("stores a pointer, or a number computed from one, to memory"); }
	/** One byte, or 16 bits, read as an unsigned number. */
	static int narrow(MemorySegment s) { return s.byteSize() == 1 ? s.get(JAVA_BYTE, 0) & 0xff : s.get(JAVA_SHORT_UNALIGNED, 0) & 0xffff; }
	/** What a narrow store takes from a register, or its constant. */
	int source(Object s) {
		if (!(s instanceof Reg r)) return ((Imm) s).v();
		leaks(derived(r.code()));
		return (int) get(R64.values()[r.code()]);
	}

	boolean holds(Cond c) {
		if ((State.reads(c) & ~defined) != 0) throw fault("condition " + c.name() + " reads a flag nothing has set");
		boolean cf = (flags & State.CF) != 0, zf = (flags & State.ZF) != 0, sf = (flags & State.SF) != 0, of = (flags & State.OF) != 0, pf = (flags & State.PF) != 0;
		var yes = switch (c.code() >> 1) { case 0 -> of; case 1 -> cf; case 2 -> zf; case 3 -> cf || zf; case 4 -> sf; case 5 -> pf; case 6 -> sf != of; default -> zf || sf != of; };
		return yes != ((c.code() & 1) != 0);
	}
	void flags(int mask, boolean cf, boolean of, long r, int bits) {
		var top = r << 64 - bits;
		defined = mask;
		flags = (cf ? State.CF : 0) | (of ? State.OF : 0) | (top == 0 ? State.ZF : 0) | (top < 0 ? State.SF : 0) | ((Integer.bitCount((int) r & 0xff) & 1) == 0 ? State.PF : 0);
	}
	/** One of the six ALU operations on the low bits of a and b; sets every flag. */
	long alu(Alu op, long a, long b, int bits) {
		var up = 64 - bits;
		long x = a << up, y = b << up;
		var r = switch (op) { case ADD -> x + y; case SUB, CMP -> x - y; case AND -> x & y; case OR -> x | y; case XOR -> x ^ y; };
		var cf = switch (op) { case ADD -> Long.compareUnsigned(r, x) < 0; case SUB, CMP -> Long.compareUnsigned(x, y) < 0; default -> false; };
		var of = switch (op) { case ADD -> ((x ^ r) & (y ^ r)) < 0; case SUB, CMP -> ((x ^ y) & (x ^ r)) < 0; default -> false; };
		r >>>= up;
		flags(State.ALL, cf, of, r, bits);
		return r;
	}

	final boolean[] taint = new boolean[16];  // computed from a pointer, though no longer a pointer into a buffer
	final boolean[] part = new boolean[16];   // only the lowest lane of this vector register was ever written (a float parameter, a scalar result computed from one)
	boolean exact;
	boolean derived(int r) { return from[r] >= 0 || taint[r]; }
	boolean derived(Src64 s) { return s instanceof Gpr64 r && derived(r.reg().code()); }
	/** Every instruction goes through here, as in the verifier: what is computed from a pointer stays marked, and may not move into a vector register. */
	void step(Op ins) {
		exact = false;
		var pointerIn = false;
		for (var r : ins.valueSources()) pointerIn |= derived(r.code());
		for (var r : ins.readsWhole()) if (part[r.code()]) throw fault(r.text() + " holds only its lowest lane; the other lanes were never written");
		var upper = ins.upperFrom(); var partial = upper != null && part[upper.code()];
		apply(ins);
		for (var w : ins.writes()) {
			if (w instanceof Xmm || w instanceof Ymm) { part[w.code()] = partial; if (pointerIn) throw fault("moves a pointer into a vector register"); }
			else taint[w.code()] = pointerIn && !exact && from[w.code()] < 0;
		}
	}
	void apply(Op ins) {
		now = ins;
		switch (ins) {
			case Op.Mov64(var d, var s) -> { var x = get(s); from[d.code()] = origin(s); g[d.code()] = x; }
			case Op.MovImm(var d, var x) -> number(d.code(), x);
			case Op.Mov32(var d, var s) -> number(d.code(), get(s));
			case Op.Store64(var d, var s) -> { leaks(derived(s)); var x = get(s); at(d.addr(), 8, true).set(JAVA_LONG_UNALIGNED, 0, x); }
			case Op.Store32(var d, var s) -> { leaks(s instanceof R32 r && derived(r.code())); var x = get(s); at(d.addr(), 4, true).set(JAVA_INT_UNALIGNED, 0, (int) x); }
			case Op.Lea(var d, var a) -> {
				var x = get(a.base()) + a.disp() + (a.index() == null ? 0 : get(a.index()) * a.scale());
				from[d.code()] = from[a.base().code()];
				g[d.code()] = x;
			}
			case Op.Not(var d) -> number(d.code(), ~get(d));
			case Op.Cpuid c -> throw fault("managed mode has no processor to ask");
			case Op.Xgetbv x -> throw fault("managed mode has no processor to ask");
			case Op.Alu64(var op, var d, var s) -> {
				if ((op == Alu.XOR || op == Alu.SUB) && s instanceof Gpr64 r && r.reg() == d) { exact = true; number(d.code(), 0); alu(op, 0, 0, 64); break; }
				if (op == Alu.SUB && from[d.code()] >= 0 && origin(s) == from[d.code()]) exact = true; // the distance between two pointers of one buffer
				var r = alu(op, get(d), get(s), 64);
				if (op == Alu.CMP) break;
				// a pointer plus or minus a number still points into its buffer; anything else is a number
				if (op != Alu.ADD && op != Alu.SUB || origin(s) != NONE) from[d.code()] = NONE;
				g[d.code()] = r;
			}
			case Op.Alu32(var op, var d, var s) -> {
				if ((op == Alu.XOR || op == Alu.SUB) && s == d) { exact = true; number(d.code(), 0); alu(op, 0, 0, 32); break; }
				var r = alu(op, get32(d), get(s), 32);
				if (op != Alu.CMP) number(d.code(), r);
			}
			case Op.AluM64(var op, var d, var s) -> {
				if (op != Alu.CMP) leaks(derived(s));
				var y = get(s);
				var m = at(d.addr(), 8, op != Alu.CMP);
				var r = alu(op, m.get(JAVA_LONG_UNALIGNED, 0), y, 64);
				if (op != Alu.CMP) m.set(JAVA_LONG_UNALIGNED, 0, r);
			}
			case Op.Test(var a, var b) -> alu(Alu.AND, get(a), get(b), 64);
			case Op.Neg(var d) -> number(d.code(), alu(Alu.SUB, 0, get(d), 64));
			case Op.Bump(var d, var by) -> {
				int had = defined & State.CF, was = flags & State.CF; // inc and dec leave carry alone
				g[d.code()] = alu(by > 0 ? Alu.ADD : Alu.SUB, get(d), 1, 64);
				defined = State.ALL & ~State.CF | had;
				flags = flags & ~State.CF | was;
			}
			case Op.Shift(var k, var d, var n) -> {
				var x = get(d);
				var r = switch (k) { case LEFT -> x << n; case RIGHT -> x >>> n; case RIGHT_SIGNED -> x >> n; };
				var cf = ((k == Sh.LEFT ? x >>> 64 - n : x >>> n - 1) & 1) != 0;
				var of = switch (k) { case LEFT -> r < 0 != cf; case RIGHT -> x < 0; case RIGHT_SIGNED -> false; };
				number(d.code(), r);
				flags(State.ALL & ~State.OF | (n == 1 ? State.OF : 0), cf, of, r, 64);
			}
			case Op.Imul(var d, var s) -> {
				long x = get(d), y = get(s);
				var over = Math.multiplyHigh(x, y) != x * y >> 63;
				number(d.code(), x * y);
				flags(State.CF | State.OF, over, over, 0, 64);
			}
			case Op.ImulImm(var d, var s, var k) -> { long x = get(s); var over = Math.multiplyHigh(x, (long) k) != x * k >> 63; number(d.code(), x * k); flags(State.CF | State.OF, over, over, 0, 64); }
			case Op.ImulM(var d, var m) -> { long x = get(d), y = get(m); var over = Math.multiplyHigh(x, y) != x * y >> 63; number(d.code(), x * y); flags(State.CF | State.OF, over, over, 0, 64); }
			case Op.Vzeroupper z -> { for (var x : v) if (x != null) for (var i = 4; i < 8; i++) x[i] = 0; }
			case Op.Movsxd(var d, var s) -> number(d.code(), (int) get(s));
			case Op.BroadcastX(var d, var s) -> { var x = get((Reg) s)[0]; var y = new int[8]; for (var i = 0; i < (d.wide() ? 8 : 4); i++) y[i] = x; v[d.asReg().code()] = y; }
			case Op.Cmov(var c, var d, var s) -> { var yes = holds(c); get(d); var x = get(s); if (yes) { g[d.code()] = x; from[d.code()] = from[s.code()]; } }
			case Op.Arith i -> Lanes.arith(this, i);
			case Op.Scalar i -> Lanes.scalar(this, i);
			case Op.Load(var d, var m) -> v[d.asReg().code()] = lanes(at(m.addr(), d.wide() ? 32 : 16, false));
			case Op.Store(var m, var s) -> {
				var x = get(s.asReg());
				var to = at(m.addr(), s.wide() ? 32 : 16, true);
				for (var i = 0; i < (s.wide() ? 8 : 4); i++) to.set(JAVA_INT_UNALIGNED, i * 4L, x[i]);
			}
			case Op.Broadcast(var d, var m) -> { var x = lanes(at(m.addr(), 4, false)); for (var i = 1; i < (d.wide() ? 8 : 4); i++) x[i] = x[0]; v[d.asReg().code()] = x; }
			case Op.LoadDq(var d, var m) -> v[d.asReg().code()] = lanes(at(m.addr(), d.wide() ? 32 : 16, false));
			case Op.StoreDq(var m, var s) -> {
				var x = get(s.asReg());
				var to = at(m.addr(), s.wide() ? 32 : 16, true);
				for (var i = 0; i < (s.wide() ? 8 : 4); i++) to.set(JAVA_INT_UNALIGNED, i * 4L, x[i]);
			}
			case Op.BroadcastI(var d, var s) -> { var x = switch (s) { case Xmm r -> get((Reg) r)[0]; case Mem32 m -> lanes(at(m.addr(), 4, false))[0]; }; var y = new int[8]; for (var i = 0; i < (d.wide() ? 8 : 4); i++) y[i] = x; v[d.asReg().code()] = y; }
			case Op.ExtractI128(var d, var s, var half) -> v[d.code()] = Arrays.copyOf(Arrays.copyOfRange(get((Reg) s), half * 4, half * 4 + 4), 8);
			case Op.MovdIn(var d, var s) -> { var y = new int[8]; y[0] = (int) get32(s); v[d.code()] = y; }
			case Op.MovdOut(var d, var s) -> number(d.code(), get((Reg) s)[0] & 0xffffffffL);
			case Op.Pextrd(var d, var s, var lane) -> number(d.code(), get((Reg) s)[lane] & 0xffffffffL);
			case Op.LoadSs(var d, var m) -> v[d.code()] = lanes(at(m.addr(), 4, false));
			case Op.StoreSs(var m, var s) -> { var x = get((Reg) s)[0]; at(m.addr(), 4, true).set(JAVA_INT_UNALIGNED, 0, x); }
			case Op.Extract128(var d, var s, var half) -> v[d.code()] = Arrays.copyOf(Arrays.copyOfRange(get((Reg) s), half * 4, half * 4 + 4), 8);
			case Op.Movzx(var d, var m) -> number(d.code(), narrow(at(m.addr(), m.bytes(), false)));
			case Op.Store8(var d, var s) -> { var x = source(s); at(d.addr(), 1, true).set(JAVA_BYTE, 0, (byte) x); }
			case Op.Store16(var d, var s) -> { var x = source(s); at(d.addr(), 2, true).set(JAVA_SHORT_UNALIGNED, 0, (short) x); }
			case Op.Widen(var op, var d, var s) -> v[d.asReg().code()] = SmallLanes.widen(op, get((Reg) s), d.wide());
			case Op.WidenLoad(var op, var d, var m) -> v[d.asReg().code()] = SmallLanes.widen(op, lanes(at(m.addr(), op.bytes(d.wide()), false)), d.wide());
			case Op.Spread(var d, var m) -> v[d.asReg().code()] = SmallLanes.spread(narrow(at(m.addr(), m.bytes(), false)), m.bytes(), d.wide());
			case Op.SpreadX(var size, var d, var s) -> v[d.asReg().code()] = SmallLanes.spread(get((Reg) s)[0], size, d.wide());
			case Op.ShiftV(var op, var d, var s, var n) -> v[d.asReg().code()] = SmallLanes.shift(op, get(s.asReg()), n, d.wide());
			case Op.Shufd(var d, var s, var order) -> v[d.asReg().code()] = SmallLanes.shufd(lanes(s, d.wide()), order, d.wide());
			case Op.Perm128(var d, var a, var b, var pick) -> v[d.code()] = SmallLanes.perm128(get((Reg) a), lanes(b, true), pick);
			case Op.MovqIn(var d, var s) -> { var x = get(s); v[d.code()] = new int[] { (int) x, (int) (x >>> 32), 0, 0, 0, 0, 0, 0 }; }
			case Op.MovqOut(var d, var s) -> { var x = get((Reg) s); number(d.code(), x[0] & 0xffffffffL | (long) x[1] << 32); }
			case Op.MovqLoad(var d, var m) -> v[d.code()] = lanes(at(m.addr(), 8, false));
			case Op.MovqStore(var m, var s) -> { var x = get((Reg) s); at(m.addr(), 8, true).set(JAVA_LONG_UNALIGNED, 0, x[0] & 0xffffffffL | (long) x[1] << 32); }
			case Op.MovqCopy(var d, var s) -> v[d.code()] = Arrays.copyOf(Arrays.copyOf(get((Reg) s), 2), 8);
			case Op.Group x -> throw new IllegalStateException("a group is lowered first");
		}
	}
}
