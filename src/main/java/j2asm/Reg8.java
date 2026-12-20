package j2asm;

/** The lowest byte of a general register, as the source of a byte store. Nothing writes one: movzx fills the whole register. */
public enum Reg8 implements Reg, RI8 {
	AL, CL, DL, BL, SPL, BPL, SIL, DIL, R8B, R9B, R10B, R11B, R12B, R13B, R14B, R15B
}
