package luvasm;

/** Sets every flag: cmp, test, add, sub, and, or, xor, neg. */
public sealed interface SetsAll extends Sets permits Op.Alu64, Op.AluM64, Op.Alu32, Op.Test, Op.Neg {}
