package j2asm;

/** Writable 16-bit memory. */
public sealed interface Dst16 extends Mem16 permits Operand.Write16 {}
