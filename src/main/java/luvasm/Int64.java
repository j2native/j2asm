package luvasm;

/** A 64-bit register used as a number. Only these may be an index; a pointer may not. */
public sealed interface Int64 extends Gpr64 permits R64, Num {}
