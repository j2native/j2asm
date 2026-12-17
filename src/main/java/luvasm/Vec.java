package luvasm;

/** A vector register; W is its own type, so one generic instruction covers every width and refuses a mixture. */
public sealed interface Vec<W extends Vec<W>> extends VSrc<W> permits Xmm, Ymm {
	default Reg asReg() { return (Reg) this; }
	default boolean wide() { return this instanceof Ymm; }
}
