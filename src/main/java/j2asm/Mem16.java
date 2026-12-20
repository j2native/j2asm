package j2asm;

/** Readable 16-bit memory. */
public sealed interface Mem16 extends Narrow permits Operand.Read16, Dst16 {}
