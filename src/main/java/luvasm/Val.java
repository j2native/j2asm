package luvasm;

/** What the verifier knows about a register. */
sealed interface Val {
	/** Nothing was written to it on some path. */
	record Unset() implements Val {}
	/** Something unknown. pointer: on some path it is, or was computed from, an address, so it may not reach memory or the caller. */
	record Any(boolean pointer) implements Val {}
	/** The number sym + k; symbol 0 is zero, so Sum(0, k) is the constant k. */
	record Sum(int sym, long k) implements Val {}
	/** A pointer off bytes into a declared buffer. */
	record To(Region r, long off) implements Val {}
	Val UNSET = new Unset(), ANY = new Any(false), MAYBE_POINTER = new Any(true), ZERO = new Sum(0, 0);

	default boolean pointer() { return this instanceof To || this instanceof Any a && a.pointer(); }
	/** The unknown result of computing with a and b. */
	static Val mix(Val a, Val b) { return a.pointer() || b.pointer() ? MAYBE_POINTER : ANY; }
}
