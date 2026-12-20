package j2asm;

/** The lowest 16 bits of a general register, as the source of a 16-bit store. */
public enum Reg16 implements Reg, RI16 {
	AX, CX, DX, BX, SP, BP, SI, DI, R8W, R9W, R10W, R11W, R12W, R13W, R14W, R15W
}
