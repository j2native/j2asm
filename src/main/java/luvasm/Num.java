package luvasm;

/** A declared integer parameter, in the register the ABI gives it. */
public final class Num implements Int64 {
	final R64 reg;
	final int param;
	Num(R64 reg, int param) { this.reg = reg; this.param = param; }
	@Override public R64 reg() { return reg; }
	/** Contract: the caller passes at least k. */
	public Pre atLeast(long k) { return new Rule.AtLeast(param, k); }
}
