package luvasm;

/** Leaves some flags undefined: shifts, imul. */
public sealed interface Clobbers extends Straight permits Op.Shift, Op.Imul {}
