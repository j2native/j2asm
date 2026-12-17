package luvasm;

import luvasm.El.*;

/**
 * Memory operands over a declared pointer. Everything counts in elements: dword(a, i, 8) is the element i + 8 of a, and the scale is the
 * element size, so it cannot be written wrong. Over a pointer from out(..) the operand can also be stored to.
 */
public abstract class MemOps {
	static Addr at(Ptr<?> p, Int64 i, int elems) {
		var size = p.region().elem();
		return new Addr(p.reg(), i == null ? null : i.reg(), i == null ? 1 : size, Math.multiplyExact(elems, size), p.region());
	}
	public static <E extends W4> Mem32 dword(Ptr<E> p, int elem) { return new Operand.Read32(at(p, null, elem)); }
	public static <E extends W4> Mem32 dword(Ptr<E> p, Int64 i) { return new Operand.Read32(at(p, i, 0)); }
	public static <E extends W4> Mem32 dword(Ptr<E> p, Int64 i, int plus) { return new Operand.Read32(at(p, i, plus)); }
	public static <E extends W4> Dst32 dword(Rw<E> p, int elem) { return new Operand.Write32(at(p, null, elem)); }
	public static <E extends W4> Dst32 dword(Rw<E> p, Int64 i) { return new Operand.Write32(at(p, i, 0)); }
	public static <E extends W4> Dst32 dword(Rw<E> p, Int64 i, int plus) { return new Operand.Write32(at(p, i, plus)); }
	public static <E extends W8> Mem64 qword(Ptr<E> p, int elem) { return new Operand.Read64(at(p, null, elem)); }
	public static <E extends W8> Mem64 qword(Ptr<E> p, Int64 i) { return new Operand.Read64(at(p, i, 0)); }
	public static <E extends W8> Mem64 qword(Ptr<E> p, Int64 i, int plus) { return new Operand.Read64(at(p, i, plus)); }
	public static <E extends W8> Dst64 qword(Rw<E> p, int elem) { return new Operand.Write64(at(p, null, elem)); }
	public static <E extends W8> Dst64 qword(Rw<E> p, Int64 i) { return new Operand.Write64(at(p, i, 0)); }
	public static <E extends W8> Dst64 qword(Rw<E> p, Int64 i, int plus) { return new Operand.Write64(at(p, i, plus)); }
	public static VMem<Xmm> xmmword(Ptr<?> p, int elem) { return new Operand.ReadV<>(at(p, null, elem)); }
	public static VMem<Xmm> xmmword(Ptr<?> p, Int64 i) { return new Operand.ReadV<>(at(p, i, 0)); }
	public static VMem<Xmm> xmmword(Ptr<?> p, Int64 i, int plus) { return new Operand.ReadV<>(at(p, i, plus)); }
	public static VDst<Xmm> xmmword(Rw<?> p, int elem) { return new Operand.WriteV<>(at(p, null, elem)); }
	public static VDst<Xmm> xmmword(Rw<?> p, Int64 i) { return new Operand.WriteV<>(at(p, i, 0)); }
	public static VDst<Xmm> xmmword(Rw<?> p, Int64 i, int plus) { return new Operand.WriteV<>(at(p, i, plus)); }
	public static VMem<Ymm> ymmword(Ptr<?> p, int elem) { return new Operand.ReadV<>(at(p, null, elem)); }
	public static VMem<Ymm> ymmword(Ptr<?> p, Int64 i) { return new Operand.ReadV<>(at(p, i, 0)); }
	public static VMem<Ymm> ymmword(Ptr<?> p, Int64 i, int plus) { return new Operand.ReadV<>(at(p, i, plus)); }
	public static VDst<Ymm> ymmword(Rw<?> p, int elem) { return new Operand.WriteV<>(at(p, null, elem)); }
	public static VDst<Ymm> ymmword(Rw<?> p, Int64 i) { return new Operand.WriteV<>(at(p, i, 0)); }
	public static VDst<Ymm> ymmword(Rw<?> p, Int64 i, int plus) { return new Operand.WriteV<>(at(p, i, plus)); }
}
