package j2asm;

import java.util.*;
import j2asm.Val.*;

/** Everything known at one point of a function: registers, flags, and facts of the one shape "x + c <= y" over symbols (0 is zero). */
final class State {
	/** No count is larger; with it a sum of a count and a displacement provably cannot wrap. Checked at every call. */
	static final long MAX = 1L << 60;
	static final int CF = 1, ZF = 2, SF = 4, OF = 8, PF = 16, ALL = 31;

	Val[] g = new Val[16];
	boolean[] v = new boolean[16];
	boolean[] part = new boolean[16];  // written in its lowest lane only: the lanes above were never written (a float parameter, a scalar result computed from one)
	int flags;                       // which flags are set on every path to here
	Val ca = Val.ANY, cb = Val.ANY;  // the two values last compared
	boolean full;                    // the flags are those of a real compare of ca and cb, not just of a result against zero
	Map<Long, Long> le = new HashMap<>();

	State copy() {
		var s = new State();
		s.g = g.clone(); s.v = v.clone(); s.part = part.clone(); s.flags = flags; s.ca = ca; s.cb = cb; s.full = full; s.le = new HashMap<>(le);
		return s;
	}
	boolean same(State o) { return o != null && Arrays.equals(g, o.g) && Arrays.equals(v, o.v) && Arrays.equals(part, o.part) && flags == o.flags && ca.equals(o.ca) && cb.equals(o.cb) && full == o.full && le.equals(o.le); }

	static long key(int x, int y) { return (long) x << 32 | y; }
	static int left(long key) { return (int) (key >> 32); }
	static int right(long key) { return (int) key; }
	/** Learn x + c <= y. A fact about a number too far away is left out: knowing less is safe. */
	void learn(int x, int y, long c) { if (x != y && Val.near(c)) le.merge(key(x, y), c, Math::max); }
	Long lower(Sum n) {
		if (n.sym() == 0) return n.k();
		var c = le.get(key(0, n.sym()));
		return c == null ? null : c + n.k();
	}
	Long upper(Sum n) {
		if (n.sym() == 0) return n.k();
		Long best = null;
		for (var e : le.entrySet()) if (left(e.getKey()) == n.sym()) {
			var t = right(e.getKey());
			var viaZero = le.get(key(t, 0));
			if (t != 0 && viaZero == null) continue;
			var u = (t == 0 ? 0 : -viaZero) - e.getValue() + n.k();
			if (best == null || u < best) best = u;
		}
		return best;
	}
	/** Known to be a small non-negative number: signed and unsigned comparisons agree on it and adding to it is exact. */
	boolean small(Val x) {
		if (!(x instanceof Sum n)) return false;
		var lo = lower(n);
		var hi = upper(n);
		return lo != null && hi != null && lo >= 0 && hi <= 2 * MAX;
	}
	/** A number that may be negative, but provably lies in a range where adding a small constant cannot wrap: signed comparisons of two such numbers are exact. */
	boolean bounded(Val x) {
		if (!(x instanceof Sum n)) return false;
		var lo = lower(n);
		var hi = upper(n);
		return lo != null && hi != null && lo >= -MAX && hi <= 2 * MAX;
	}
	/** A sum stays tracked only while it provably cannot wrap. */
	Val tracked(Val x) { return bounded(x) ? x : Val.ANY; }
	Val plus(Val x, long k) {
		return switch (x) {
			case Sum n -> tracked(Val.sum(n.sym(), n.k() + k));
			case To p -> Val.near(p.off() + k) ? new To(p.r(), p.off() + k) : Val.MAYBE_POINTER;
			case Any a -> a;
			case Unset u -> Val.ANY;
		};
	}
	void set(int mask, Val a, Val b, boolean full) { flags = mask; ca = a; cb = b; this.full = full; }

	static int reads(Cond c) {
		return switch (c) {
			case Cond.NoCarry n -> switch (n) { case O, NO -> OF; case E, NE -> ZF; case S, NS -> SF; case P, NP -> PF; case L, GE -> SF | OF; case LE, G -> ZF | SF | OF; };
			case Cond.Carry n -> switch (n) { case B, AE -> CF; case BE, A -> CF | ZF; };
		};
	}
	static boolean signed(Cond c) { return c == Cond.L || c == Cond.LE || c == Cond.G || c == Cond.GE; }
	/** What is known once condition c held after the last compare. */
	State refined(Cond c) {
		var s = copy();
		if (!full && c != Cond.E && c != Cond.NE) return s;
		// an unsigned "below" against a small number also proves the left side is not negative: the one-compare bounds check
		if (full && (c == Cond.B || c == Cond.BE) && ca instanceof Sum x && x.k() == 0 && x.sym() != 0 && small(cb)) s.learn(0, x.sym(), 0);
		else if (signed(c) ? !bounded(ca) || !bounded(cb) : !small(ca) || !small(cb)) return s;
		var a = (Sum) ca;
		var b = (Sum) cb;
		if (c == Cond.B || c == Cond.L) s.learn(a.sym(), b.sym(), a.k() - b.k() + 1);
		else if (c == Cond.BE || c == Cond.LE) s.learn(a.sym(), b.sym(), a.k() - b.k());
		else if (c == Cond.AE || c == Cond.GE) s.learn(b.sym(), a.sym(), b.k() - a.k());
		else if (c == Cond.A || c == Cond.G) s.learn(b.sym(), a.sym(), b.k() - a.k() + 1);
		else if (c == Cond.E) { s.learn(a.sym(), b.sym(), a.k() - b.k()); s.learn(b.sym(), a.sym(), b.k() - a.k()); }
		else if (c == Cond.NE && b.equals(Val.ZERO)) s.learn(0, a.sym(), 1 - a.k());
		return s;
	}
}
