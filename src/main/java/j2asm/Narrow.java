package j2asm;

/** Readable memory of one or two bytes. movzx widens it into a register. */
public sealed interface Narrow extends Mem permits Mem8, Mem16 {
	default int bytes() { return this instanceof Mem8 ? 1 : 2; }
}
