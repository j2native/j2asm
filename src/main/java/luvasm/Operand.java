package luvasm;

/** The memory operand implementations. Package-private, so the only way to one is a factory that checks. */
interface Operand {
	record Read32(Addr addr) implements Mem32 {}
	record Write32(Addr addr) implements Dst32 {}
	record Read64(Addr addr) implements Mem64 {}
	record Write64(Addr addr) implements Dst64 {}
	record ReadV<W>(Addr addr) implements VMem<W> {}
	record WriteV<W>(Addr addr) implements VDst<W> {}
}
