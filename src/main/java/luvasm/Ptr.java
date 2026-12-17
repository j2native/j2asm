package luvasm;

/** A register that holds a pointer into a declared buffer of E. A memory operand can be built on nothing else (except through Raw). */
public sealed interface Ptr<E> extends Gpr64 permits Ro, Rw {
	/** Says that r holds a pointer into this same buffer. The verifier checks the claim on every path. */
	Ptr<E> in(R64 r);
	Region region();
	/** Contract: the buffer holds at least count elements, count being what the caller passes. */
	default Pre has(Num count) { return new Rule.Has(region(), count.param, 0); }
	/** Contract: the buffer holds at least count elements. */
	default Pre has(long count) {
		if (count < 0 || count > State.MAX) throw new AsmError("a buffer cannot hold " + count + " elements");
		return new Rule.Has(region(), -1, count);
	}
}
