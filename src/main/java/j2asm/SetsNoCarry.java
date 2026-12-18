package j2asm;

/** Sets every flag but carry: inc, dec. */
public sealed interface SetsNoCarry extends Sets permits Op.Bump {}
