package luvasm;

/** Readable 32-bit memory. */
public sealed interface Mem32 extends Mem, Src32, SsSrc permits Operand.Read32, Dst32 {}
