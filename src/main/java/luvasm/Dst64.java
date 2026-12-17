package luvasm;

/** Writable 64-bit memory. */
public sealed interface Dst64 extends Mem64 permits Operand.Write64 {}
