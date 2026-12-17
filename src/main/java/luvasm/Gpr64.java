package luvasm;

/** Anything that names a 64-bit general register: a bare register, a number parameter or a pointer parameter. */
public sealed interface Gpr64 extends RI64 permits Int64, Ptr { R64 reg(); }
