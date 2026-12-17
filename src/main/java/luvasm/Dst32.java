package luvasm;

/** Writable 32-bit memory. */
public sealed interface Dst32 extends Mem32 permits Operand.Write32 {}
