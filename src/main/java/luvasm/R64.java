package luvasm;

public enum R64 implements Reg, Int64 {
	RAX, RCX, RDX, RBX, RSP, RBP, RSI, RDI, R8, R9, R10, R11, R12, R13, R14, R15;
	@Override public R64 reg() { return this; }
}
