package j2asm;

/** A register as the hardware numbers it. */
public sealed interface Reg permits R64, R32, Reg16, Reg8, Xmm, Ymm {
	int ordinal();
	String name();
	default int code() { return ordinal(); }
	default int low() { return code() & 7; }
	default String text() { return name().toLowerCase(); }
}
