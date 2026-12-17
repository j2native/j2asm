package luvasm;

/** What a 64-bit instruction may read: register, immediate or memory. */
public sealed interface Src64 permits RI64, Mem64 {}
