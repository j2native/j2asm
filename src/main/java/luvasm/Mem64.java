package luvasm;

/** Readable 64-bit memory. */
public sealed interface Mem64 extends Mem, Src64 permits Operand.Read64, Dst64 {}
