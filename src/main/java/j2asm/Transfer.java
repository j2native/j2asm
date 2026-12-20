package j2asm;

import java.util.*;
import j2asm.Val.*;

/** What one instruction does to the verifier's state, and the checks it must pass. Silent until report() switches the messages on. */
final class Transfer {
	final Map<Region, Rule.Has> lengths;
	List<String> errors;
	String where = "", line = "";
	List<Reg> seen;                  // when set, every register that an instruction reads is added here
	Transfer(Map<Region, Rule.Has> lengths) { this.lengths = lengths; }
	List<String> report() { return errors = new ArrayList<>(); }
	void err(String m) { if (errors != null) errors.add(where + line + ": " + m); }

	void returns(State s, Kind k) {
		line = "ret";
		if (k == Kind.INT64 && s.g[0] instanceof Unset) err("rax holds the result and was never written on some path");
		if (k == Kind.INT64 && s.g[0].pointer()) err("rax holds the result and may be a pointer");
		if (k == Kind.FLOAT32 && !s.v[0]) err("xmm0 holds the result and was never written on some path");
	}
	void needFlags(State s, Cond c, String who) {
		var miss = State.reads(c) & ~s.flags;
		if (miss == 0) return;
		var m = new ArrayList<String>();
		for (var f : new Object[][] { { State.CF, "CF" }, { State.ZF, "ZF" }, { State.SF, "SF" }, { State.OF, "OF" }, { State.PF, "PF" } }) if ((miss & (int) f[0]) != 0) m.add((String) f[1]);
		err(who + " on " + c.name() + " reads " + String.join("+", m) + ", which is not set on every path to here");
	}

	void stored(Val x) { if (x.pointer()) err("a pointer is stored to memory, where it could outlive the call"); }
	Val read(State s, R64 r) {
		if (seen != null) seen.add(r);
		var x = s.g[r.code()];
		if (x instanceof Unset) err(r.text() + " is read before anything was written to it");
		return x;
	}
	void readV(State s, Reg r) { if (seen != null) seen.add(r); if (!s.v[r.code()]) err(r.text() + " is read before anything was written to it"); }
	Val read(State s, Src64 x) {
		return switch (x) {
			case Gpr64 r -> read(s, r.reg());
			case Imm i -> new Sum(0, i.v());
			case Mem64 m -> { access(s, m.addr(), 8, false); yield Val.ANY; }
		};
	}
	Val read(State s, Src32 x) {
		return switch (x) {
			case R32 r -> { var v = read(s, R64.values()[r.code()]); yield v instanceof Sum n && s.small(n) && s.upper(n) < 1L << 32 ? v : v instanceof Unset ? v : Val.mix(v, v); }
			case Imm i -> new Sum(0, i.v() & 0xffffffffL);
			case Mem32 m -> { access(s, m.addr(), 4, false); yield Val.ANY; }
		};
	}
	void readV(State s, SsSrc x) { switch (x) { case Xmm r -> readV(s, (Reg) r); case Mem32 m -> access(s, m.addr(), 4, false); } }
	void readV(State s, VSrc<?> x, boolean wide) { switch (x) { case Vec<?> r -> readV(s, r.asReg()); case VMem<?> m -> access(s, m.addr(), wide ? 32 : 16, false); } }

	// ---- memory: inside the buffer on every path, or refused ----
	void access(State s, Addr a, int width, boolean store) {
		var base = read(s, a.base());
		var index = a.index() == null ? Val.ZERO : read(s, a.index());
		if (a.region() == null) return; // Raw: the author vouches for it
		if (!(base instanceof To p)) { err(a.base().text() + " is used as a pointer into " + a.region() + " but holds " + (base instanceof Sum ? "a number" : base instanceof Unset ? "nothing" : "an unknown value") + " (a pointer parameter must stay in its register, written by nothing: keep your own values in RAX, R10 and R11, and R8 or R9 only when no parameter arrives there; with five or six parameters R10 and R11 hold the fifth and sixth, so there in RAX and in registers named in saving(..))"); return; }
		if (!p.r().equals(a.region())) { err(a.base().text() + " points into " + p.r() + ", not into " + a.region()); return; }
		var rg = p.r();
		if (store && !rg.writable()) { err("store through " + rg + ", which is declared in(..)"); return; }
		if (!(index instanceof Sum n)) { err("nothing is known about the index " + a.index().text() + ": the verifier learns an index only from comparing it, or it plus the step (lea a copy, add 8), with the len() parameter itself, before the access"); return; }
		var off = p.off() + a.disp();
		if (off % rg.elem() != 0) { err("reaches " + rg + " between two elements"); return; }
		var d = off / rg.elem() + n.k();
		var end = d + (width + rg.elem() - 1) / rg.elem();
		if (!Val.near(d) || !Val.near(end)) { err("reaches far outside " + rg); return; }
		var lo = s.lower(new Sum(n.sym(), d));
		if (lo == null || lo < 0) err("may reach below the start of " + rg + ": needs " + fact(0, -d, n.sym()) + known(s, n.sym(), 0));
		var h = lengths.get(rg);
		if (h == null) { err(rg + " has no declared length: add .given(p.has(..))"); return; }
		if (h.lenParam() < 0) {
			var hi = s.upper(new Sum(n.sym(), end));
			if (hi == null || hi > h.count()) err("may run past the end of " + rg + ": " + (n.sym() == 0 ? "it reaches element " + (end - 1) + " of " + h.count() : "needs " + fact(n.sym(), end - h.count(), 0) + known(s, n.sym(), 0)));
			return;
		}
		var len = Verifier.sym(h.lenParam());
		var c = n.sym() == len ? Long.valueOf(0) : s.le.get(State.key(n.sym(), len));
		if (c == null || c < end) err("may run past the end of " + rg + ": needs " + fact(n.sym(), end, len) + known(s, n.sym(), len));
	}
	static String fact(int x, long c, int y) {
		if (x == 0) return (y == 0 ? "0" : Verifier.name(y)) + " >= " + c;
		if (y == 0) return Verifier.name(x) + " <= " + -c;
		return Verifier.name(x) + (c == 0 ? "" : c > 0 ? " + " + c : " - " + -c) + " <= " + Verifier.name(y);
	}
	static String known(State s, int x, int y) {
		var out = new ArrayList<String>();
		s.le.forEach((k, c) -> { int a = State.left(k), b = State.right(k); if (Math.abs(c) < State.MAX / 2 && (x != 0 && (a == x || b == x) || a == 0 && b == y && y != 0)) out.add(fact(a, c, b)); });
		return "; known: " + (out.isEmpty() ? "nothing" : String.join(", ", out));
	}

	/** Set by a case whose result is an exact number although its sources may be pointers: zeroing, and the distance between two pointers of one buffer. */
	boolean exact;
	/** Every instruction goes through here: whatever is computed from a pointer is marked as possibly one, and does not move into a vector register. */
	void step(State s, Op ins) {
		exact = false;
		var pointerIn = false;
		for (var r : ins.valueSources()) pointerIn |= s.g[r.code()].pointer();
		for (var r : ins.readsWhole()) if (s.part[r.code()]) err(r.text() + " holds only its lowest lane (a float parameter, or a scalar result computed from one): the other lanes were never written; broadcast or load it first");
		var upper = ins.upperFrom(); var partial = upper != null && s.part[upper.code()];
		apply(s, ins);
		for (var w : ins.writes()) {
			if (w instanceof Xmm || w instanceof Ymm) { s.part[w.code()] = partial; if (pointerIn) err("a pointer is moved into a vector register, where it is no longer followed"); }
			else if (pointerIn && !exact && !s.g[w.code()].pointer()) s.g[w.code()] = Val.MAYBE_POINTER;
		}
	}
	void apply(State s, Op ins) {
		if (errors != null) line = Print.line(ins);
		switch (ins) {
			case Op.Mov64(var d, var x) -> s.g[d.code()] = read(s, x);
			case Op.MovImm(var d, var v) -> s.g[d.code()] = Val.sum(0, v);
			case Op.Mov32(var d, var x) -> s.g[d.code()] = read(s, x);
			case Op.Store64(var d, var x) -> {
				stored(read(s, x));
				access(s, d.addr(), 8, true);
			}
			case Op.Store32(var d, var x) -> { stored(read(s, x)); access(s, d.addr(), 4, true); }
			case Op.Lea(var d, var a) -> {
				var base = read(s, a.base());
				s.g[d.code()] = a.index() != null ? Val.mix(base, read(s, a.index())) : s.plus(base, a.disp());
			}
			case Op.Not(var d) -> { var a = read(s, d); s.g[d.code()] = Val.mix(a, a); }
			case Op.Cpuid c -> { if (read(s, R64.RCX).pointer()) err("cpuid reads rcx (the sub-leaf), which still holds a pointer: set rcx to 0 first, as in xor(ECX, ECX)"); if (read(s, R64.RAX).pointer()) err("cpuid reads rax (the leaf), which holds a pointer: set rax to the leaf number first"); for (var r : c.writes()) s.g[r.code()] = Val.ANY; } // marked by step if a source was a pointer
			case Op.Xgetbv x -> { read(s, R64.RCX); for (var r : x.writes()) s.g[r.code()] = Val.ANY; }
			case Op.Alu64(var op, var d, var x) -> alu64(s, op, d, x);
			case Op.Alu32(var op, var d, var x) -> {
				if ((op == Alu.XOR || op == Alu.SUB) && x == d) { exact = true; s.g[d.code()] = Val.ZERO; s.set(State.ALL, Val.ZERO, Val.ZERO, true); return; }
				var r = Val.mix(read(s, R64.values()[d.code()]), read(s, x));
				if (op != Alu.CMP) s.g[d.code()] = r;
				s.set(State.ALL, Val.ANY, Val.ANY, false);
			}
			case Op.AluM64(var op, var d, var x) -> {
				var v = read(s, x);
				if (op != Alu.CMP) stored(v);
				access(s, d.addr(), 8, op != Alu.CMP);
				s.set(State.ALL, Val.ANY, Val.ANY, false);
			}
			case Op.Test(var a, var b) -> { var x = read(s, a); read(s, b); s.set(State.ALL, a == b ? x : Val.ANY, Val.ZERO, true); }
			case Op.Neg(var d) -> { var a = read(s, d); s.g[d.code()] = Val.mix(a, a); s.set(State.ALL, Val.ANY, Val.ANY, false); }
			case Op.Bump(var d, var by) -> { var r = s.plus(read(s, d), by); s.g[d.code()] = r; s.set(s.flags & State.CF | State.ALL & ~State.CF, r, Val.ZERO, false); }
			case Op.Shift(var k, var d, var n) -> { var a = read(s, d); s.g[d.code()] = Val.mix(a, a); s.set(State.ALL & ~State.OF | (n == 1 ? State.OF : 0), Val.ANY, Val.ANY, false); }
			case Op.Imul(var d, var x) -> { s.g[d.code()] = Val.mix(read(s, d), read(s, x)); s.set(State.CF | State.OF, Val.ANY, Val.ANY, false); }
			case Op.ImulImm(var d, var x, var k) -> { var a = read(s, x); s.g[d.code()] = Val.mix(a, a); s.set(State.CF | State.OF, Val.ANY, Val.ANY, false); }
			case Op.ImulM(var d, var m) -> { var a = read(s, d); access(s, m.addr(), 8, false); s.g[d.code()] = Val.mix(a, a); s.set(State.CF | State.OF, Val.ANY, Val.ANY, false); }
			case Op.Vzeroupper z -> { }
			case Op.Movsxd(var d, var x) -> { var a = read(s, x); s.g[d.code()] = Val.mix(a, a); }
			case Op.BroadcastX(var d, var x) -> { readV(s, (Reg) x); s.v[d.asReg().code()] = true; }
			case Op.Cmov(var c, var d, var x) -> { needFlags(s, c, "cmov"); var a = read(s, d); var b = read(s, x); s.g[d.code()] = a.equals(b) ? a : a instanceof Unset || b instanceof Unset ? Val.UNSET : Val.mix(a, b); }
			case Op.Arith(var v, var d, var a, var b) -> {
				if ((v == V.VXORPS || v == V.VPXOR) && a == b) { s.v[d.asReg().code()] = true; return; } // zero, whatever it held
				if (v.accumulates()) readV(s, d.asReg());
				readV(s, a.asReg());
				switch (b) { case Vec<?> r -> readV(s, r.asReg()); case VMem<?> m -> access(s, m.addr(), d.wide() ? 32 : 16, false); }
				s.v[d.asReg().code()] = true;
			}
			case Op.Scalar(var v, var d, var a, var b) -> { if (v.accumulates()) readV(s, (Reg) d); readV(s, (Reg) a); readV(s, b); s.v[d.code()] = true; }
			case Op.Load(var d, var m) -> { access(s, m.addr(), d.wide() ? 32 : 16, false); s.v[d.asReg().code()] = true; }
			case Op.Store(var m, var x) -> { readV(s, x.asReg()); access(s, m.addr(), x.wide() ? 32 : 16, true); }
			case Op.LoadDq(var d, var m) -> { access(s, m.addr(), d.wide() ? 32 : 16, false); s.v[d.asReg().code()] = true; }
			case Op.StoreDq(var m, var x) -> { readV(s, x.asReg()); access(s, m.addr(), x.wide() ? 32 : 16, true); }
			case Op.BroadcastI(var d, var x) -> { readV(s, x); s.v[d.asReg().code()] = true; }
			case Op.ExtractI128(var d, var x, var half) -> { readV(s, (Reg) x); s.v[d.code()] = true; }
			case Op.MovdIn(var d, var x) -> { read(s, x); s.v[d.code()] = true; } // a pointer in x is refused by step
			case Op.MovdOut(var d, var x) -> { readV(s, (Reg) x); s.g[d.code()] = Val.ANY; }
			case Op.Pextrd(var d, var x, var lane) -> { readV(s, (Reg) x); s.g[d.code()] = Val.ANY; }
			case Op.Broadcast(var d, var m) -> { access(s, m.addr(), 4, false); s.v[d.asReg().code()] = true; }
			case Op.LoadSs(var d, var m) -> { access(s, m.addr(), 4, false); s.v[d.code()] = true; }
			case Op.StoreSs(var m, var x) -> { readV(s, (Reg) x); access(s, m.addr(), 4, true); }
			case Op.Extract128(var d, var x, var half) -> { readV(s, (Reg) x); s.v[d.code()] = true; }
			case Op.Movzx(var d, var m) -> { access(s, m.addr(), m.bytes(), false); s.g[d.code()] = Val.ANY; }
			case Op.Store8(var d, var x) -> { if (x instanceof Reg8 r) stored(read(s, R64.values()[r.code()])); access(s, d.addr(), 1, true); } // one byte of a pointer is refused like a whole one
			case Op.Store16(var d, var x) -> { if (x instanceof Reg16 r) stored(read(s, R64.values()[r.code()])); access(s, d.addr(), 2, true); }
			case Op.Widen(var w, var d, var x) -> { readV(s, (Reg) x); s.v[d.asReg().code()] = true; }
			case Op.WidenLoad(var w, var d, var m) -> { access(s, m.addr(), w.bytes(d.wide()), false); s.v[d.asReg().code()] = true; } // what it reads, not what it writes
			case Op.Spread(var d, var m) -> { access(s, m.addr(), m.bytes(), false); s.v[d.asReg().code()] = true; }
			case Op.SpreadX(var size, var d, var x) -> { readV(s, (Reg) x); s.v[d.asReg().code()] = true; }
			case Op.ShiftV(var k, var d, var x, var n) -> { readV(s, x.asReg()); s.v[d.asReg().code()] = true; }
			case Op.Shufd(var d, var x, var order) -> { readV(s, x, d.wide()); s.v[d.asReg().code()] = true; }
			case Op.Perm128(var d, var a, var b, var pick) -> { readV(s, (Reg) a); readV(s, b, true); s.v[d.code()] = true; }
			case Op.MovqIn(var d, var x) -> { read(s, x); s.v[d.code()] = true; } // a pointer in x is refused by step
			case Op.MovqOut(var d, var x) -> { readV(s, (Reg) x); s.g[d.code()] = Val.ANY; }
			case Op.MovqLoad(var d, var m) -> { access(s, m.addr(), 8, false); s.v[d.code()] = true; }
			case Op.MovqStore(var m, var x) -> { readV(s, (Reg) x); access(s, m.addr(), 8, true); }
			case Op.MovqCopy(var d, var x) -> { readV(s, (Reg) x); s.v[d.code()] = true; }
			case Op.Group g -> throw new IllegalStateException("a group is lowered first");
		}
	}
	Val exactNumber() { exact = true; return Val.ANY; }
	void alu64(State s, Alu op, R64 d, Src64 x) {
		if ((op == Alu.XOR || op == Alu.SUB) && x instanceof Gpr64 r && r.reg() == d) { exact = true; s.g[d.code()] = Val.ZERO; s.set(State.ALL, Val.ZERO, Val.ZERO, true); return; }
		var a = read(s, d);
		var b = read(s, x);
		if (op == Alu.CMP) { s.set(State.ALL, a, b, true); return; }
		var r = (op == Alu.ADD || op == Alu.SUB) && b instanceof Sum n && n.sym() == 0 ? s.plus(a, op == Alu.ADD ? n.k() : -n.k())
			: op == Alu.SUB && a instanceof To p && b instanceof To q && p.r().equals(q.r()) ? exactNumber() // the distance between two pointers is a number
			: Val.mix(a, b);
		s.g[d.code()] = r;
		s.set(State.ALL, r, Val.ZERO, false);
	}
}
