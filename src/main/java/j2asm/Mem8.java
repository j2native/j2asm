package j2asm;

/** One readable byte. */
public sealed interface Mem8 extends Narrow permits Operand.Read8, Dst8 {}
