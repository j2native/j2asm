package luvasm;

/** Readable memory as wide as the vector register W. */
public sealed interface VMem<W> extends Mem, VSrc<W> permits Operand.ReadV, VDst {}
