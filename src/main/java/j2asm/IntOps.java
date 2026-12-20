package j2asm;

import static j2asm.Alu.*;

/** Integer instructions. The result type says what each does to the flags. */
public abstract class IntOps extends MemOps {
	public static Keeps mov(Gpr64 d, Src64 s) { return new Op.Mov64(d.reg(), s); }
	public static Keeps mov(Gpr64 d, long v) { return new Op.MovImm(d.reg(), v); }
	public static Keeps mov(R32 d, Src32 s) { return new Op.Mov32(d, s); }
	public static Keeps mov(R32 d, int v) { return new Op.Mov32(d, new Imm(v)); }
	public static Keeps mov(Dst64 d, RI64 s) { return new Op.Store64(d, s); }
	public static Keeps mov(Dst64 d, int v) { return new Op.Store64(d, new Imm(v)); }
	public static Keeps mov(Dst32 d, RI32 s) { return new Op.Store32(d, s); }
	public static Keeps mov(Dst32 d, int v) { return new Op.Store32(d, new Imm(v)); }
	public static Keeps mov(Dst16 d, RI16 s) { return new Op.Store16(d, s); }
	public static Keeps mov(Dst16 d, int v) { return new Op.Store16(d, new Imm(v)); }
	public static Keeps mov(Dst8 d, RI8 s) { return new Op.Store8(d, s); }
	public static Keeps mov(Dst8 d, int v) { return new Op.Store8(d, new Imm(v)); }
	/** d = base + disp, in bytes when base is a pointer; leaves the flags alone. */
	public static Keeps lea(Gpr64 d, Gpr64 base, int disp) { return new Op.Lea(d.reg(), new Addr(base.reg(), null, 1, disp, null)); }
	/** d = base + index*scale + disp */
	public static Keeps lea(Gpr64 d, Gpr64 base, Int64 index, int scale, int disp) {
		if (scale != 1 && scale != 2 && scale != 4 && scale != 8) throw new AsmError("scale must be 1, 2, 4 or 8, not " + scale);
		return new Op.Lea(d.reg(), new Addr(base.reg(), index.reg(), scale, disp, null));
	}
	public static Keeps not(Gpr64 d) { return new Op.Not(d.reg()); }
	/** Writes rax, rbx, rcx and rdx; rbx is callee-saved. */
	public static Keeps cpuid() { return new Op.Cpuid(); }
	/** Not public: a register number the processor does not have ends the process, and nothing in a verified function could stop it. Only Cpu asks, with 0. */
	static Keeps xgetbv() { return new Op.Xgetbv(); }

	static SetsAll a(Alu op, Gpr64 d, Src64 s) { return new Op.Alu64(op, d.reg(), s); }
	static SetsAll a(Alu op, Mem64 d, RI64 s) { return new Op.AluM64(op, d, s); }
	static SetsAll a(Alu op, R32 d, Src32 s) { return new Op.Alu32(op, d, s); }
	public static SetsAll add(Gpr64 d, Src64 s) { return a(ADD, d, s); }
	public static SetsAll add(Gpr64 d, int v) { return a(ADD, d, new Imm(v)); }
	public static SetsAll add(Dst64 d, RI64 s) { return a(ADD, d, s); }
	public static SetsAll add(Dst64 d, int v) { return a(ADD, d, new Imm(v)); }
	public static SetsAll add(R32 d, Src32 s) { return a(ADD, d, s); }
	public static SetsAll add(R32 d, int v) { return a(ADD, d, new Imm(v)); }
	public static SetsAll sub(Gpr64 d, Src64 s) { return a(SUB, d, s); }
	public static SetsAll sub(Gpr64 d, int v) { return a(SUB, d, new Imm(v)); }
	public static SetsAll sub(R32 d, Src32 s) { return a(SUB, d, s); }
	public static SetsAll and(Gpr64 d, Src64 s) { return a(AND, d, s); }
	public static SetsAll and(Gpr64 d, int v) { return a(AND, d, new Imm(v)); }
	public static SetsAll or(Gpr64 d, Src64 s) { return a(OR, d, s); }
	public static SetsAll xor(Gpr64 d, Src64 s) { return a(XOR, d, s); }
	public static SetsAll xor(Gpr64 d, int v) { return a(XOR, d, new Imm(v)); }
	public static SetsAll xor(R32 d, Src32 s) { return a(XOR, d, s); }
	public static SetsAll cmp(Gpr64 d, Src64 s) { return a(CMP, d, s); }
	public static SetsAll cmp(Gpr64 d, int v) { return a(CMP, d, new Imm(v)); }
	public static SetsAll cmp(Mem64 d, RI64 s) { return a(CMP, d, s); }
	public static SetsAll cmp(Mem64 d, int v) { return a(CMP, d, new Imm(v)); }
	public static SetsAll cmp(R32 d, Src32 s) { return a(CMP, d, s); }
	public static SetsAll cmp(R32 d, int v) { return a(CMP, d, new Imm(v)); }
	public static SetsAll test(Gpr64 x, Gpr64 y) { return new Op.Test(x.reg(), y.reg()); }
	public static SetsAll neg(Gpr64 d) { return new Op.Neg(d.reg()); }
	public static SetsNoCarry inc(Gpr64 d) { return new Op.Bump(d.reg(), 1); }
	public static SetsNoCarry dec(Gpr64 d) { return new Op.Bump(d.reg(), -1); }
	public static Clobbers shl(Gpr64 d, int n) { return new Op.Shift(Sh.LEFT, d.reg(), n); }
	public static Clobbers shr(Gpr64 d, int n) { return new Op.Shift(Sh.RIGHT, d.reg(), n); }
	public static Clobbers sar(Gpr64 d, int n) { return new Op.Shift(Sh.RIGHT_SIGNED, d.reg(), n); }
	public static Clobbers imul(Gpr64 d, Gpr64 s) { return new Op.Imul(d.reg(), s.reg()); }
	/** imul d, d, v: d times a constant. */
	public static Clobbers imul(Gpr64 d, int v) { return new Op.ImulImm(d.reg(), d.reg(), v); }
	/** imul d, s, v: s times a constant. */
	public static Clobbers imul(Gpr64 d, Gpr64 s, int v) { return new Op.ImulImm(d.reg(), s.reg(), v); }
	public static Clobbers imul(Gpr64 d, Mem64 m) { return new Op.ImulM(d.reg(), m); }
	/** Clears the upper halves of the ymm registers. The library already does it before every return that used one, so it is only for the sake of code that is read as assembly. */
	public static Keeps vzeroupper() { return new Op.Vzeroupper(); }
	/** Sign-extends a 32-bit register or int in memory into a 64-bit register. */
	public static Keeps movsxd(Gpr64 d, R32 s) { return new Op.Movsxd(d.reg(), s); }
	public static Keeps movsxd(Gpr64 d, Mem32 s) { return new Op.Movsxd(d.reg(), s); }
	/** Reads one byte or 16 bits and clears the rest of the register, its upper half included. */
	public static Keeps movzx(R32 d, Narrow m) { return new Op.Movzx(d, m); }
	/** Compiles only inside on(setter, ...). */
	public static Uses cmov(Cond c, Gpr64 d, Gpr64 s) { return new Op.Cmov(c, d.reg(), s.reg()); }

	public static Uses cmove(Gpr64 d, Gpr64 s) { return cmov(Cond.E, d, s); }
	public static Uses cmovne(Gpr64 d, Gpr64 s) { return cmov(Cond.NE, d, s); }
	public static Uses cmovl(Gpr64 d, Gpr64 s) { return cmov(Cond.L, d, s); }
	public static Uses cmovle(Gpr64 d, Gpr64 s) { return cmov(Cond.LE, d, s); }
	public static Uses cmovg(Gpr64 d, Gpr64 s) { return cmov(Cond.G, d, s); }
	public static Uses cmovge(Gpr64 d, Gpr64 s) { return cmov(Cond.GE, d, s); }
	public static Uses cmovb(Gpr64 d, Gpr64 s) { return cmov(Cond.B, d, s); }
	public static Uses cmovbe(Gpr64 d, Gpr64 s) { return cmov(Cond.BE, d, s); }
	public static Uses cmova(Gpr64 d, Gpr64 s) { return cmov(Cond.A, d, s); }
	public static Uses cmovae(Gpr64 d, Gpr64 s) { return cmov(Cond.AE, d, s); }
	public static Uses cmovs(Gpr64 d, Gpr64 s) { return cmov(Cond.S, d, s); }
	public static Uses cmovns(Gpr64 d, Gpr64 s) { return cmov(Cond.NS, d, s); }
	public static Uses cmovo(Gpr64 d, Gpr64 s) { return cmov(Cond.O, d, s); }
	public static Uses cmovno(Gpr64 d, Gpr64 s) { return cmov(Cond.NO, d, s); }
	public static Uses cmovp(Gpr64 d, Gpr64 s) { return cmov(Cond.P, d, s); }
	public static Uses cmovnp(Gpr64 d, Gpr64 s) { return cmov(Cond.NP, d, s); }
	/** A flag setter followed by what reads its flags; only instructions that leave flags alone may stand between. */
	public static Straight on(SetsAll setter, AfterFlags... rest) { return new Op.Group(setter, java.util.List.of(rest)); }
}
