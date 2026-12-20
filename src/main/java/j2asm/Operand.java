package j2asm;

/** The memory operand implementations. Package-private, so the only way to one is a factory that checks. */
interface Operand {
	record Read8(Addr addr) implements Mem8 {}
	record Write8(Addr addr) implements Dst8 {}
	record Read16(Addr addr) implements Mem16 {}
	record Write16(Addr addr) implements Dst16 {}
	record Read32(Addr addr) implements Mem32 {}
	record Write32(Addr addr) implements Dst32 {}
	record Read64(Addr addr) implements Mem64 {}
	record Write64(Addr addr) implements Dst64 {}
	record ReadV<W>(Addr addr) implements VMem<W> {}
	record WriteV<W>(Addr addr) implements VDst<W> {}
}
