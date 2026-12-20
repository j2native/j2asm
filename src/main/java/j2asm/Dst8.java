package j2asm;

/** One writable byte. */
public sealed interface Dst8 extends Mem8 permits Operand.Write8 {}
