package j2asm;

import java.lang.foreign.*;
import java.util.*;
import static j2asm.Asm.*;

/**
 * Checks the verifier's CLAIMS, not only its verdict. A random function is analysed; then it is run on the managed machine, and at every block entry, after every
 * instruction and on every branch edge the concrete registers are compared with what the verifier says it knows there: each "sym + k", each "x + c <= y", each pointer offset,
 * each written register and flag. One false fact is a hole, whether or not this function happens to use it for an access. Every instruction that faults must have been flagged.
 * Buffers are pretended, so counts may be as large as 2^60.
 */
/** A test of what the verifier CLAIMS, not only of what it accepts (see below). -Dj2asm.claims=N functions (40000 before a release: 45 to 90 seconds), -Dj2asm.seed=S. */
final class Claims {
	static final long[] EDGE = { Long.MAX_VALUE, Long.MIN_VALUE, 1L << 62, 1L << 61, 1L << 60, Integer.MAX_VALUE, Integer.MIN_VALUE, 1L << 32, (1L << 32) - 1, -(1L << 60), -(1L << 61), 0, -1, 1 };
	static final int[] IMM = { 0, 1, 2, 3, 4, 7, 8, 9, 16, 17, 32, -1, -2, -8, 127, 128, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE + 1 };
	static final Cond[] SIGNED = { Cond.L, Cond.LE, Cond.G, Cond.GE }, UNSIGNED = { Cond.B, Cond.BE, Cond.A, Cond.AE };
	final Random rnd; final Abi abi;
	final boolean many; // five or six parameters: the fifth and sixth sit in r10 and r11 on Windows, where most of the work is done
	Claims(long seed, boolean many) { rnd = new Random(seed); this.many = many; narrow = new RandomSmall(rnd, () -> p(3) ? r() : w()); abi = rnd.nextInt(3) == 0 ? Abi.SYSV : Abi.WIN64; }
	int i(int n) { return rnd.nextInt(n); }
	boolean p(int oneIn) { return rnd.nextInt(oneIn) == 0; }
	long edge() { return EDGE[i(EDGE.length)] + (p(2) ? i(19) - 9 : 0); }
	int imm() { return p(3) ? IMM[i(IMM.length)] : i(12); }
	Cond cond() { return p(8) ? Cond.of(i(16)) : p(2) ? SIGNED[i(4)] : UNSIGNED[i(4)]; }

	// ---- a random function ----
	List<P<?, ?>> params = new ArrayList<>(); List<Reg> regs; List<R64> pool = new ArrayList<>(), ints = new ArrayList<>(), ptrRegs = new ArrayList<>(); List<Ptr<?>> ptrs = new ArrayList<>(); List<Pre> given = new ArrayList<>(); List<R64> saved = new ArrayList<>();
	Fn<?> fn; Body body;
	R64 r() { return pool.get(i(pool.size())); }
	R64 w() { return p(8) ? r() : List.of(R64.RAX, R64.R10, R64.R11).get(i(3)); }
	R64 num() { return p(3) && !ints.isEmpty() ? ints.get(i(ints.size())) : p(8) ? r() : w(); }
	R32 e(R64 r) { return R32.values()[r.code()]; }
	Ptr<?> ptr() { var x = ptrs.get(i(ptrs.size())); return p(4) ? x.in(p(2) ? w() : r()) : x; }
	Addr addr(Ptr<?> q) { return MemOps.at(q, p(5) ? null : num(), p(2) ? 0 : p(2) ? i(10) - 1 : imm() % 40); }
	Vec<?> vec(boolean wide) { var n = i(4); return wide ? Ymm.values()[n] : Xmm.values()[n]; }
	final RandomSmall narrow;
	@SuppressWarnings({ "unchecked", "rawtypes" }) Straight memory() {
		var q = ptr(); var a = addr(q); var out = q.region().writable(); var wide = p(2);
		if (q.region().elem() < 4 || p(6)) return (Straight) narrow.memory(a, out, 1 << i(6));
		if (p(4)) {
			VMem<?> m = out ? new Operand.WriteV<>(a) : new Operand.ReadV<>(a);
			return switch (i(5)) {
				case 0 -> new Op.Load(vec(wide), m); case 1 -> new Op.LoadDq(vec(wide), m);
				case 2 -> m instanceof VDst d ? new Op.Store(d, vec(wide)) : new Op.Load(vec(wide), m); case 3 -> m instanceof VDst d ? new Op.StoreDq(d, vec(wide)) : new Op.LoadDq(vec(wide), m);
				default -> { var v = List.of(V.VADDPS, V.VPXOR, V.VPSUBD, V.VPMULLD, V.VPHADDD, V.VMAXPS, V.VMINPS, V.VXORPS, V.VFMADD231PS).get(i(9)); yield new Op.Arith(v, vec(wide), vec(wide), m); }
			};
		}
		if (q.region().elem() == 4) {
			Mem32 m = out ? new Operand.Write32(a) : new Operand.Read32(a);
			return switch (i(10)) {
				case 0, 1 -> mov(e(w()), m); case 2, 3 -> movsxd(w(), m); case 4 -> new Op.BroadcastI(vec(wide), m); case 5 -> new Op.Broadcast(vec(wide), m);
				case 6 -> new Op.Scalar(p(2) ? V.VSUBSS : V.VADDSS, Xmm.values()[i(4)], Xmm.values()[i(4)], m); case 7 -> new Op.Alu32(Alu.values()[i(6)], e(w()), m);
				case 8 -> m instanceof Dst32 d ? p(2) ? mov(d, e(num())) : vmovss(d, Xmm.values()[i(4)]) : vmovss(Xmm.values()[i(4)], m); default -> m instanceof Dst32 d ? mov(d, imm()) : mov(e(w()), m);
			};
		}
		Mem64 m = out ? new Operand.Write64(a) : new Operand.Read64(a);
		return switch (i(8)) {
			case 0, 1 -> mov(w(), m); case 2 -> new Op.ImulM(w(), m); case 3 -> new Op.Alu64(Alu.values()[i(6)], w(), m); case 4 -> m instanceof Dst64 d ? mov(d, num()) : mov(w(), m);
			case 5 -> m instanceof Dst64 d ? new Op.AluM64(Alu.values()[i(6)], d, num()) : cmp(m, imm()); default -> m instanceof Dst64 d ? mov(d, imm()) : mov(w(), m);
		};
	}
	SetsAll setter() {
		return switch (i(14)) {
			case 0 -> { var x = num(); yield test(x, p(6) ? num() : x); } case 1 -> sub(w(), imm()); case 2 -> add(w(), imm()); case 3 -> new Op.Alu32(Alu.values()[i(6)], e(w()), p(2) ? e(num()) : new Imm(imm()));
			case 4 -> neg(w()); case 5 -> new Op.Alu64(Alu.values()[i(6)], w(), num()); case 6, 7 -> cmp(num(), imm()); default -> cmp(num(), num());
		};
	}
	int focus = -2; long odd;
	Straight any() {
		if (focus == -2) { focus = p(2) ? i(34) : -1; odd = edge(); }
		if (p(12)) return mov(w(), odd);
		return switch (focus >= 0 && p(3) ? focus : i(34)) {
			case 0, 1, 2 -> mov(w(), num()); case 3, 4 -> mov(w(), (long) i(18)); case 5 -> mov(w(), edge()); case 6 -> mov(w(), ptrRegs.get(i(ptrRegs.size())));
			case 7, 8 -> add(w(), p(4) ? imm() : 1 + i(8)); case 9, 10 -> sub(w(), p(4) ? imm() : 1 + i(8)); case 11 -> p(2) ? inc(w()) : dec(w());
			case 12, 13 -> lea(w(), num(), p(4) ? imm() : i(9)); case 14 -> lea(w(), r(), r(), 1 << i(4), imm()); case 15 -> add(w(), num()); case 16 -> sub(w(), num());
			case 17 -> { var x = w(); yield mov(e(x), e(p(2) ? x : num())); } case 18 -> p(2) ? mov(e(w()), imm()) : xor(e(R64.RAX), e(R64.RAX)); case 19 -> { var x = w(); yield p(2) ? xor(x, x) : sub(x, x); }
			case 20, 21 -> new Op.Group(setter(), List.of(cmov(cond(), w(), num()))); case 22 -> p(2) ? and(w(), imm()) : or(w(), num()); case 23 -> p(2) ? neg(w()) : not(w());
			case 24 -> List.of(shl(w(), 1 + i(63)), shr(w(), 1 + i(63)), sar(w(), 1 + i(63))).get(i(3));
			case 25 -> p(2) ? imul(w(), num()) : imul(w(), num(), p(2) ? 1 : imm()); case 26 -> movsxd(w(), e(num()));
			case 27 -> { var v = Xmm.values()[i(4)]; yield switch (i(4)) { case 0 -> vmovd(v, e(num())); case 1 -> vmovd(e(w()), v); case 2 -> vmovq(v, p(2) ? r() : num()); default -> vmovq(w(), v); }; } case 28 -> p(3) ? vpextrd(e(w()), Xmm.values()[i(4)], i(4)) : (Straight) narrow.registers();
			case 29 -> setter(); default -> memory();
		};
	}
	Straight[] some(List<Straight> s) { return s.toArray(Straight[]::new); }
	final boolean[] quiet = new boolean[1];
	List<Straight> noise(int max, int oneIn) { if (quiet[0]) return new ArrayList<>(); var out = new ArrayList<Straight>(); for (var k = i(max + 1); k > 0; k--) if (p(oneIn)) out.add(any()); return out; }

	static P<?, ?> buffer(boolean in, int size) { var el = List.of(i64, i32, i16, i8, i64, i8).get(size); return in ? in(el) : out(el); }
	void declare() {
		var n = many ? 5 + i(2) : 2 + i(3); var hasLen = new ArrayList<Integer>();
		for (var k = 0; k < n; k++) params.add(k == 0 || p(4) ? buffer(p(3), i(6)) : p(3) ? int64() : len());
		regs = abi.assign(params);
		for (var k = 0; k < n; k++) {
			var kind = params.get(k).kind; var reg = (R64) regs.get(k);
			if (kind == Kind.POINTER) { ptrs.add((Ptr<?>) params.get(k).make.of(reg, k)); ptrRegs.add(reg); } else { ints.add(reg); hasLen.add(k); }
		}
		for (var q : ptrs) given.add(!hasLen.isEmpty() && !p(4) ? new Rule.Has(q.region(), hasLen.get(i(hasLen.size())), 0) : new Rule.Has(q.region(), -1, p(6) ? 1L << 58 : i(20)));
		for (var k : hasLen) if (p(3)) given.add(new Rule.AtLeast(k, p(3) ? edge() : p(3) ? -i(20) : i(10)));
		for (var x : regs) pool.add((R64) x);
		pool.addAll(List.of(R64.RAX, R64.R10, R64.R11));
		if (p(3)) { saved.add(R64.RBX); pool.add(R64.RBX); }
		if (p(5)) { saved.add(R64.R12); pool.add(R64.R12); }
		fn = new Fn<>(params, retI64, x -> body);
	}
	List<Straight> entry() {
		var s = new ArrayList<Straight>();
		for (var x : List.of(R64.RAX, R64.R10, R64.R11)) if (!many || !regs.contains(x) || p(4)) s.add(p(12) ? mov(x, ptrRegs.get(i(ptrRegs.size()))) : p(2) && !ints.isEmpty() ? mov(x, ints.get(i(ints.size()))) : mov(x, p(8) ? edge() : p(2) ? 0L : (long) i(18)));
		if (p(2)) s.add(p(3) ? add(w(), imm()) : sub(w(), p(4) ? imm() : 1 + i(9)));
		if (p(3)) for (var k = 0; k < 4; k++) s.add(vxorps(Ymm.values()[k], Ymm.values()[k], Ymm.values()[k]));
		return s;
	}
	/** Any block to any block. */
	void tangle() {
		var ls = new ArrayList<Label>(); for (var k = 0; k < 2 + i(6); k++) ls.add(new Label("b" + k));
		var out = new ArrayList<Block>();
		for (var l : ls) {
			var s = new ArrayList<Straight>(); if (out.isEmpty()) s.addAll(entry()); for (var k = i(4); k > 0; k--) s.add(any());
			var b = block(l, some(s)); var next = ls.get(Math.min(out.size() + 1, ls.size() - 1)); var to = ls.get(i(ls.size()));
			out.add(out.size() == ls.size() - 1 && !p(4) || p(12) ? b.ret() : p(8) ? b.jmp(to) : p(6) ? b.whenFlags(cond(), to).orElse(next) : p(6) ? b.when(p(2) ? inc(w()) : dec(w()), (Cond.NoCarry) Cond.of(new int[] { 4, 5, 8, 9, 12, 13, 14, 15 }[i(8)]), to).orElse(next) : b.when(setter(), cond(), to).orElse(p(5) ? ls.get(i(ls.size())) : next));
		}
		body = new Body(out, given, saved);
	}
	/** One or two loops with an index, a limit and a step, testing at the head or at the end, each detail drawn at random, with a little noise anywhere. */
	void loops() {
		quiet[0] = p(3);
		var out = new ArrayList<Block>(); var rounds = 1 + i(2);
		var first = new Label("entry"); Label[] heads = { new Label("head0"), new Label("head1"), new Label("done") }; var trap = new Label("away");
		out.add(block(first, some(entry())).jmp(heads[0]));
		var awayUsed = false;
		for (var k = 0; k < rounds; k++) {
			var next = k + 1 < rounds ? heads[k + 1] : heads[2];
			var idx = List.of(R64.RAX, R64.R10, R64.R11).get(i(3)); var lim = p(2) && !ints.isEmpty() ? ints.get(i(ints.size())) : List.of(R64.RAX, R64.R10, R64.R11).get(i(3));
			var test = p(3) ? cmp(idx, p(2) ? i(20) : 1 + i(8)) : p(2) ? cmp(idx, lim) : cmp(lim, idx);
			var work = new Label("body" + k); var mid = new Label("mid" + k);
			var s = new ArrayList<Straight>(noise(1, 3));
			for (var a = i(3); a >= 0; a--) { var q = ptr(); s.add(use(q, idx)); if (p(6)) s.add(any()); }
			if (p(3)) { var other = w(); s.add(add(other, 1 + i(4))); }
			s.add(p(3) ? inc(idx) : p(6) ? sub(idx, 1 + i(3)) : add(idx, 1 + i(8))); s.addAll(noise(1, 4));
			if (p(2)) { // test first
				var h = new ArrayList<Straight>(noise(1, 4)); var other = idx;
				if (p(3)) { other = w(); h.add(lea(other, idx, 1 + i(8))); test = cmp(other, lim); }
				out.add(block(heads[k], some(h)).when(test, cond(), p(2) ? next : work).orElse(p(2) ? work : next));
				if (p(4)) { out.add(block(work).when(setter(), cond(), mid).orElse(next)); out.add(block(mid, some(s)).jmp(heads[k])); } else out.add(block(work, some(s)).jmp(heads[k]));
			} else { out.add(block(heads[k], some(s)).when(test, cond(), p(2) ? heads[k] : next).orElse(p(2) ? next : heads[k])); }
		}
		out.add(block(heads[2], some(noise(2, 2))).ret());
		body = new Body(out, given, saved);
	}
	/** A loop in a loop, both with their own index, limit and step; now and then one jump goes somewhere else. */
	void nested() {
		quiet[0] = p(2);
		R64 x = List.of(R64.RAX, R64.R10, R64.R11).get(i(3)), y = List.of(R64.RAX, R64.R10, R64.R11).get(i(3));
		Label e = new Label("entry"), oh = new Label("outer"), ib = new Label("start"), ih = new Label("inner"), w1 = new Label("work"), ol = new Label("after"), d = new Label("done");
		var all = List.of(oh, ib, ih, w1, ol, d);
		var t1 = p(3) ? cmp(x, i(20)) : p(2) ? cmp(x, num()) : cmp(num(), x); var t2 = p(3) ? cmp(y, i(20)) : p(2) ? cmp(y, p(2) ? x : num()) : cmp(p(2) ? x : num(), y);
		var s1 = new ArrayList<Straight>(List.of(p(2) ? mov(y, p(2) ? 0L : (long) i(9)) : p(2) ? mov(y, x) : lea(y, x, i(9)))); s1.addAll(noise(1, 2)); if (p(3)) s1.clear();
		var s2 = new ArrayList<Straight>(noise(1, 2)); s2.add(use(ptr(), p(2) ? x : y)); if (p(2)) s2.add(use(ptr(), p(2) ? x : y)); s2.add(p(3) ? inc(y) : add(y, p(5) ? -1 - i(3) : 1 + i(4)));
		var s3 = new ArrayList<Straight>(noise(1, 2)); if (p(3)) s3.add(use(ptr(), p(2) ? x : y)); s3.add(p(3) ? inc(x) : p(6) ? mov(x, y) : add(x, p(5) ? -1 - i(3) : 1 + i(4)));
		Cond c1 = cond(), c2 = cond(); var first = p(2);
		java.util.function.UnaryOperator<Label> go = l -> p(12) ? all.get(i(all.size())) : l;
		var out = new ArrayList<Block>(); out.add(block(e, some(entry())).jmp(oh));
		out.add(block(oh, some(noise(1, 4))).when(t1, c1, go.apply(d)).orElse(go.apply(ib)));
		out.add(block(ib, some(s1)).jmp(go.apply(first ? ih : w1)));
		out.add(block(ih, some(noise(1, 5))).when(t2, c2, go.apply(p(2) ? ol : w1)).orElse(go.apply(p(2) ? w1 : ol)));
		out.add(block(w1, some(s2)).jmp(go.apply(ih)));
		out.add(p(4) ? block(ol, some(s3)).when(setter(), cond(), go.apply(oh)).orElse(go.apply(d)) : block(ol, some(s3)).jmp(go.apply(oh)));
		out.add(block(d, some(noise(1, 2))).ret());
		body = new Body(out, given, saved);
	}
	Straight use(Ptr<?> q, R64 idx) {
		var a = MemOps.at(q, idx, p(2) ? 0 : i(8)); var out = q.region().writable();
		if (p(5)) return new Op.Load(vec(p(2)), new Operand.ReadV<Object>(a));
		if (q.region().elem() < 4) return (Straight) narrow.memory(a, out, 1 << i(6));
		if (q.region().elem() == 4) return out && p(2) ? mov(new Operand.Write32(a), 5) : p(2) ? movsxd(p(4) ? w() : R64.RAX, new Operand.Read32(a)) : new Op.Broadcast(vec(true), new Operand.Read32(a));
		return out && p(2) ? mov(new Operand.Write64(a), 5) : p(2) ? add(p(4) ? w() : R64.RAX, new Operand.Read64(a)) : cmp(new Operand.Read64(a), 3);
	}

	// ---- the check ----
	static long functions, accepted, acceptedTouching, unsettled, runs, steps, facts, phiFacts, sums, faults, flagged, leaksSeen, chance;
	static long now; static Map<String, Integer> leakKinds = new TreeMap<>();
	long[] env; boolean[] known; Machine m; String trail = "";
	final class Hole extends RuntimeException { Hole(String s) { super(s); } }
	long val(int sym) { if (sym == 0) return 0; if (!known[sym]) throw new Hole("symbol " + Verifier.name(sym) + "#" + sym + " has no value yet"); return env[sym]; }
	static boolean le(long x, long c, long y) { var s = x + c; if (((x ^ s) & (c ^ s)) < 0) return c < 0; return s <= y; }
	void check(State s, String at, boolean leaks) {
		point++;
		if (twin) for (var x : suspects.values()) if (x.point == point && (x.lane < 0 ? m.g[x.reg] == x.value : m.v[x.reg] != null && m.v[x.reg][x.lane] == x.value)) same.add(x);
		for (var r = 0; r < 16; r++) {
			var written = m.from[r] != Machine.UNSET;
			switch (s.g[r]) {
				case Val.Unset u -> { }
				case Val.Sum n -> { sums++; var v = val(n.sym()); var t = v + n.k(); if (((v ^ t) & (n.k() ^ t)) < 0 || t != m.g[r] || !written) throw new Hole(at + ": " + R64.values()[r] + " is " + m.g[r] + " but the verifier says " + Verifier.name(n.sym()) + "(" + v + ") + " + n.k()); if (leaks) leak(r, at, "a tracked number"); }
				case Val.To q -> { if (m.from[r] != q.r().param() || m.g[r] != m.buffers[q.r().param()].address() + q.off()) throw new Hole(at + ": " + R64.values()[r] + " is not " + q); }
				case Val.Any a -> { if (!written) throw new Hole(at + ": " + R64.values()[r] + " was never written"); if (!a.pointer() && leaks) leak(r, at, "ANY"); }
			}
			if (s.v[r] && m.v[r] == null) throw new Hole(at + ": vector " + r + " was never written");
		}
		if (leaks) half(at);
		if ((s.flags & ~m.defined) != 0) throw new Hole(at + ": flags " + s.flags + " claimed, " + m.defined + " defined");
		s.le.forEach((k, c) -> { facts++; if (State.left(k) >= 100 || State.right(k) >= 100) phiFacts++; if (!le(val(State.left(k)), c, val(State.right(k)))) throw new Hole(at + ": false fact " + Verifier.name(State.left(k)) + "(" + val(State.left(k)) + ") + " + c + " <= " + Verifier.name(State.right(k)) + "(" + val(State.right(k)) + ")"); });
	}
	/** A value that lies where an address could, though the verifier calls its register a plain number. Any number may lie there by chance, so it only becomes a leak when it moves with the buffers. */
	record Suspect(long point, int reg, int lane, long value, String kind, String text) {}
	final Map<List<Long>, Suspect> suspects = new LinkedHashMap<>(); final Set<Suspect> same = new HashSet<>(); boolean twin, lucky; long point;
	void suspect(int reg, int lane, long value, String as, String text) {
		if (!twin) suspects.putIfAbsent(List.of((long) reg, (long) lane, value), new Suspect(point, reg, lane, value, (m.now == null ? "entry" : m.now.getClass().getSimpleName()) + " -> " + as, text));
	}
	void half(String at) {
		for (var b : m.buffers) if (b != null && b.byteSize() < 1L << 40) for (var r = 0; r < 4; r++) if (m.v[r] != null) for (var k = 0; k < 8; k++) if (m.v[r][k] == (int) b.address()) suspect(r, k, m.v[r][k], "vector", at);
	}
	void leak(int r, String at, String as) {
		for (var b : m.buffers) if (b != null && b.byteSize() < 1L << 40 && (m.g[r] >= b.address() - (1L << 33) && m.g[r] <= b.address() + b.byteSize() + (1L << 33) || m.g[r] == (int) b.address() || m.g[r] == (b.address() & 0xffffffffL)))
			suspect(r, -1, m.g[r], as, at + " r" + r + "=" + m.g[r] + " buffer at " + b.address() + "+" + b.byteSize());
		for (var b : m.buffers) for (var c : m.buffers) if (b != null && c != null && b != c && m.g[r] - b.address() + c.address() < 1L << 33 && m.g[r] - b.address() + c.address() > -1L << 33) suspect(r, -1, m.g[r], as, at + " r" + r + "=" + m.g[r] + ", about the distance of two buffers");
	}
	/** After one of these the verifier's state says nothing more about pointers. The function is refused, and the verifier goes on only to find what else is wrong with it. */
	static boolean lost(String error) { return error.contains("pointer is ") || error.contains("is read before anything was written to it"); }
	/** One run; if something in it looked like an address, the same run once more, with the same arguments and contents and every buffer elsewhere. */
	boolean run(Verifier v, boolean ok) {
		var again = rnd.nextLong(); rnd.setSeed(again); suspects.clear(); same.clear(); twin = false;
		var ran = once(v, ok);
		if (suspects.isEmpty()) return ran;
		twin = true; rnd.setSeed(again); once(v, ok); twin = false; lucky |= !same.isEmpty();
		for (var x : suspects.values()) if (!same.contains(x)) { leaksSeen++; if (leakKinds.merge(x.kind, 1, Integer::sum) == 1) { if (!trail.isEmpty()) System.out.println(trail); System.out.println("seed " + now + " LEAK by " + x.kind + ": " + x.text); } }
		return ran;
	}
	long input(Kind k) {
		if (k == Kind.COUNT) return p(5) ? Math.min(Math.abs(edge() >> 1), State.MAX) : p(8) ? List.of(State.MAX, State.MAX - 1, State.MAX - 8, (long) Integer.MAX_VALUE, 1L << 32, (1L << 32) + 5).get(i(6)) : i(p(2) ? 10 : 40);
		return p(3) ? edge() : p(10) ? rnd.nextLong() : i(30) - 6;
	}
	static final long[] BASE = { 0x1F3579BCE000L, 0x3A86421FD000L, 0x5C13D9A7B000L, 0x7B3E5A1C9000L, 0x6D0C2B1FE000L, 0x2C4D6E8FA000L };
	/** How far each buffer moves for the second run: a distance of its own, with low bits of its own, and none passes another one. */
	static final long[] MOVE = { 0x20012345679L, 0x1A3B5C7D8E3L, 0x23456789ABDL, 0x17F3D5B9A45L, 0x1E2D3C4B5A7L, 0x25A5C3E1F0BL };
	MemorySegment scratch;
	MemorySegment bytes(int width) { for (var k = 0; k < width; k += 4) scratch.set(ValueLayout.JAVA_INT, k, p(3) ? IMM[i(IMM.length)] : i(12)); return scratch.asSlice(0, width); }
	boolean once(Verifier v, boolean ok) {
		point = 0;
		var args = new long[params.size()];
		for (var k = 0; k < args.length; k++) if (params.get(k).kind != Kind.POINTER) args[k] = input(params.get(k).kind);
		m = new Machine(args.length); m.virtual = this::bytes;
		for (var c : given) if (c instanceof Rule.AtLeast a && args[a.param()] < a.k()) { if (a.k() > State.MAX && params.get(a.param()).kind == Kind.COUNT) return false; args[a.param()] = Math.max(args[a.param()], a.k()); }
		env = new long[100 + 16 * (body.blocks.size() + 1)]; known = new boolean[env.length];
		for (var c : given) if (c instanceof Rule.Has h) {
			var q = h.region(); var n = h.lenParam() < 0 ? h.count() : args[h.lenParam()]; if (n > (1L << 62) / q.elem()) return false;
			var s = MemorySegment.ofAddress(BASE[q.param()] + 64L * i(1000) + (twin ? MOVE[q.param()] : 0)).reinterpret(Math.max(n, 0) * q.elem());
			m.pointer(regs.get(q.param()).code(), q.param(), q.writable() ? s : s.asReadOnly());
		}
		for (var k = 0; k < args.length; k++) if (params.get(k).kind != Kind.POINTER) { m.number(regs.get(k).code(), args[k]); env[Verifier.sym(k)] = args[k]; known[Verifier.sym(k)] = true; }
		runs++;
		var b = 0; var leaks = true; var last = new StringBuilder("args " + Arrays.toString(args) + " path");
		try {
			for (var left = 300; left-- > 0;) {
				var blk = body.blocks.get(b); last.append(' ').append(blk.label);
				for (var r = 0; r < 16; r++) { var sym = Verifier.phi(b, r); known[sym] = m.from[r] != Machine.UNSET; env[sym] = m.g[r]; }
				if (v.ins[b] == null) throw new Hole("reached " + blk.label + ", which the verifier calls unreachable");
				m.now = null;
				check(v.ins[b], "entry of " + blk.label, false);
				var s = v.ins[b].copy(); var t = new Transfer(v.transfer.lengths); var errors = t.report();
				for (var op : blk.body) {
					left--; steps++;
					var before = errors.size(); t.step(s, op);
					if (ok && errors.size() > 0) throw new Hole("accepted, but flagged on the second pass: " + errors);
					try { m.step(op); } catch (AsmFault f) { faults++; if (errors.size() == before) throw new Hole("NOT FLAGGED: " + f.getMessage()); flagged++; return true; }
					if (errors.subList(before, errors.size()).stream().anyMatch(Claims::lost)) leaks = false;
					if (System.getProperty("show") != null) trail += Print.line(op) + "   rax=" + m.g[0] + " rdx=" + m.g[2] + " r10=" + m.g[10] + " r11=" + m.g[11] + "   says rdx " + s.g[2] + " r10 " + s.g[10] + "\n";
					check(s, "after " + Print.line(op) + " in " + blk.label, leaks);
				}
				switch (blk.exit) {
					case Exit.Ret x -> { var before = errors.size(); t.returns(s, Kind.INT64); try { m.result(Kind.INT64); } catch (AsmFault f) { if (errors.size() == before) throw new Hole("NOT FLAGGED: " + f.getMessage()); } return true; }
					case Exit.Trap x -> { return true; }
					case Exit.Goto g -> b = v.index.get(g.l());
					case Exit.Branch br -> {
						var before = errors.size(); t.needFlags(s, br.c(), "the branch"); boolean yes;
						try { yes = m.holds(br.c()); } catch (AsmFault f) { if (errors.size() == before) throw new Hole("NOT FLAGGED: " + f.getMessage()); return true; }
						if (br.then() != br.otherwise()) check(s.refined(yes ? br.c() : br.c().negate()), "edge " + br.c().name() + "=" + yes + " out of " + blk.label, leaks);
						b = v.index.get(yes ? br.then() : br.otherwise());
					}
				}
			}
		} catch (Hole h) { throw new Hole(h.getMessage() + "\n  " + last + "\n  given " + given + " abi " + abi); }
		return true;
	}
	String text() { var s = new StringBuilder(); for (var l : Lower.lines(body, abi, -1)) s.append(l instanceof Ctl.Bind b ? b.l() + ":" : "\t" + Print.line(l, Label::toString)).append('\n'); return s.toString(); }

	static long run(boolean many) {
		leaksSeen = chance = 0; leakKinds.clear(); // each kind of function answers for itself
		var seed = Long.getLong("j2asm.seed", 1); var count = Long.getLong("j2asm.claims", 10000); var holes = 0; var maxHoles = 3;
		try (var arena = Arena.ofConfined()) {
			var scratch = arena.allocate(64, 8);
			for (var done = 0L; done++ < count && holes < maxHoles; seed++) {
				now = seed; var g = new Claims(seed, many); g.scratch = scratch; g.declare(); if (g.p(4)) g.tangle(); else if (g.p(2)) g.nested(); else g.loops();
				Lower.lines(g.body, g.abi, -1);
				var v = new Verifier(g.fn, g.regs, g.body); var ok = true; functions++;
				try { v.verify(); } catch (AsmError e) { ok = false; if (!e.getMessage().startsWith("not proven safe")) { unsettled++; if (!e.getMessage().contains("did not settle") && !e.getMessage().contains("lost track")) throw e; continue; } }
				if (ok) { accepted++; if (g.body.blocks.stream().flatMap(b -> b.body.stream()).anyMatch(o -> o.memory() != null && !(o instanceof Op.Lea))) acceptedTouching++; }
				try { for (var k = 0; k < (ok ? 24 : 5); k++) g.run(v, ok); if (g.lucky) chance++; }
				catch (Hole h) { holes++; System.out.println("HOLE seed " + seed + " accepted=" + ok + ": " + h.getMessage() + "\n" + g.text()); }
			}
		}
		System.out.printf("next seed %d: %,d functions (%,d accepted, %,d of them with memory, %,d not settled), %,d runs, %,d instructions; checked %,d facts (%,d about loop registers) and %,d sums; %,d faults, %,d of them flagged; holes %d; pointer taken for a number %,d %s, functions with a number that only looked like one %,d%n", seed, functions, accepted, acceptedTouching, unsettled, runs, steps, facts, phiFacts, sums, faults, flagged, holes, leaksSeen, leakKinds, chance);
		return holes;
	}
}
