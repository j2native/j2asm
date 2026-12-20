package j2asm;

/** Leaves some flags undefined: shifts, imul. */
public sealed interface Clobbers extends Straight permits Op.Shift, Op.Imul, Op.ImulImm, Op.ImulM {}
