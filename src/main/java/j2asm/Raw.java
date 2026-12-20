package j2asm;

/** The way out of memory safety: an address on a bare register, which nobody checks. Every use reads "Raw." in the source, and Code.raw() counts them. */
public final class Raw {
	private Raw() {}
	public static Dst8 byte_(R64 base, int disp) { return new Operand.Write8(new Addr(base, null, 1, disp, null)); }
	public static Dst16 word(R64 base, int disp) { return new Operand.Write16(new Addr(base, null, 1, disp, null)); }
	public static Dst32 dword(R64 base, int disp) { return new Operand.Write32(new Addr(base, null, 1, disp, null)); }
	public static Dst64 qword(R64 base, int disp) { return new Operand.Write64(new Addr(base, null, 1, disp, null)); }
	public static VDst<Xmm> xmmword(R64 base, int disp) { return new Operand.WriteV<>(new Addr(base, null, 1, disp, null)); }
	public static VDst<Ymm> ymmword(R64 base, int disp) { return new Operand.WriteV<>(new Addr(base, null, 1, disp, null)); }
}
