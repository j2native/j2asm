package luvasm;

import java.util.*;

/** A function's blocks (the first is the entry), its contract, and the callee-saved registers it may use. */
public final class Body {
	final List<Block> blocks;
	final List<Pre> contract;
	final List<R64> saved;
	Body(List<Block> blocks, List<Pre> contract, List<R64> saved) { this.blocks = blocks; this.contract = contract; this.saved = saved; }
	/** What the caller promises. The verifier relies on it and every linked call checks it. */
	public Body given(Pre... clauses) { return new Body(blocks, List.of(clauses), saved); }
	/** The callee-saved registers this function writes; the library emits matching push and pop. */
	public Body saving(R64... rs) { return new Body(blocks, contract, List.of(rs)); }
}
