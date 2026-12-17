package luvasm;

/** Sets every flag but carry: inc, dec. */
public sealed interface SetsNoCarry extends Sets permits Op.Bump {}
