package luvasm;

/** Condition codes in two types: inc and dec leave the carry flag as it was, so after them only a NoCarry condition compiles. */
public sealed interface Cond {
	enum NoCarry implements Cond {
		O(0), NO(1), E(4), NE(5), S(8), NS(9), P(10), NP(11), L(12), GE(13), LE(14), G(15);
		final int code;
		NoCarry(int code) { this.code = code; }
		@Override public int code() { return code; }
	}
	/** The unsigned comparisons. */
	enum Carry implements Cond {
		B(2), AE(3), BE(6), A(7);
		final int code;
		Carry(int code) { this.code = code; }
		@Override public int code() { return code; }
	}
	NoCarry E = NoCarry.E, NE = NoCarry.NE, S = NoCarry.S, NS = NoCarry.NS, L = NoCarry.L, GE = NoCarry.GE, LE = NoCarry.LE, G = NoCarry.G, O = NoCarry.O, NO = NoCarry.NO, P = NoCarry.P, NP = NoCarry.NP;
	Carry B = Carry.B, AE = Carry.AE, BE = Carry.BE, A = Carry.A;

	int code();
	String name();
	default String text() { return name().toLowerCase(); }
	default Cond negate() { return of(code() ^ 1); }
	static Cond of(int code) {
		for (var c : NoCarry.values()) if (c.code == code) return c;
		for (var c : Carry.values()) if (c.code == code) return c;
		throw new AsmError("no condition " + code);
	}
}
