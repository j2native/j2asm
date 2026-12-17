package luvasm;

/** The two-operand instructions that share one encoding pattern. base = opcode of the "r/m8, r8" form, ext = /digit of the immediate form. */
enum Alu {
	ADD(0x00, 0), OR(0x08, 1), AND(0x20, 4), SUB(0x28, 5), XOR(0x30, 6), CMP(0x38, 7);
	final int base, ext;
	Alu(int base, int ext) { this.base = base; this.ext = ext; }
}
