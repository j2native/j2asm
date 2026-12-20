package j2asm;

/** An immediate. It is an int because that is all these encodings hold; the one 64-bit form is mov(reg, long). */
record Imm(int v) implements RI64, RI32, RI16, RI8 {}
