package luvasm;

/** Writable memory as wide as the vector register W. */
public sealed interface VDst<W> extends VMem<W> permits Operand.WriteV {}
