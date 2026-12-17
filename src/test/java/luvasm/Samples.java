package luvasm;

import java.lang.foreign.MemorySegment;
import static luvasm.Asm.*;
import static luvasm.Cond.*;
import static luvasm.R32.*;
import static luvasm.R64.*;
import static luvasm.Xmm.*;
import static luvasm.Ymm.*;

/** Functions shared by the tests and the trials. Nobody writes a register for an argument, a descriptor or a system here. */
public final class Samples {
	/** n + (n-1) + ... + 1 */
	public static Fn<Call1<Long, Long>> sumTo() {
		return fn(int64(), retI64, n -> {
			var loop = new Label("loop"); var done = new Label("done");
			return code(
				block(xor(EAX, EAX)).when(test(n, n), LE, done).orElse(loop),
				block(loop, add(RAX, n)).when(dec(n), NE, loop).orElse(done),
				block(done).ret());
		});
	}
	/** Dot product for every n: 32 floats a turn while 32 are left, then one at a time. */
	public static Fn<Call3<MemorySegment, MemorySegment, Long, Float>> dot() {
		return fn(in(f32), in(f32), len(), retF32, (a, b, n) -> {
			var head = new Label("head"); var more = new Label("more"); var fold = new Label("fold"); var tail = new Label("tail"); var one = new Label("one"); var done = new Label("done");
			R64 i = RAX, end = R10;
			return code(
				block(vxorps(YMM0, YMM0, YMM0), vxorps(YMM1, YMM1, YMM1), vxorps(YMM2, YMM2, YMM2), vxorps(YMM3, YMM3, YMM3), xor(EAX, EAX)).jmp(head),
				block(head, lea(end, i, 32)).when(cmp(end, n), A, fold).orElse(more),
				block(more,
					vmovups(YMM4, ymmword(a, i)), vfmadd231ps(YMM0, YMM4, ymmword(b, i)),
					vmovups(YMM5, ymmword(a, i, 8)), vfmadd231ps(YMM1, YMM5, ymmword(b, i, 8)),
					vmovups(YMM4, ymmword(a, i, 16)), vfmadd231ps(YMM2, YMM4, ymmword(b, i, 16)),
					vmovups(YMM5, ymmword(a, i, 24)), vfmadd231ps(YMM3, YMM5, ymmword(b, i, 24)),
					add(i, 32)).jmp(head),
				block(fold,
					vaddps(YMM0, YMM0, YMM1), vaddps(YMM2, YMM2, YMM3), vaddps(YMM0, YMM0, YMM2),
					vextractf128(XMM1, YMM0, 1), vaddps(XMM0, XMM0, XMM1), vhaddps(XMM0, XMM0, XMM0), vhaddps(XMM0, XMM0, XMM0)).jmp(tail),
				block(tail).when(cmp(i, n), AE, done).orElse(one),
				block(one, vmovss(XMM1, dword(a, i)), vfmadd231ss(XMM0, XMM1, dword(b, i)), inc(i)).jmp(tail),
				block(done).ret()
			).given(a.has(n), b.has(n));
		});
	}
	/** The same loop testing after it has read: past the end unless n is a multiple of 32. luvasm refuses to assemble it. */
	public static Fn<Call2<MemorySegment, Long, Float>> overrunningSum() {
		return fn(in(f32), len(), retF32, (a, n) -> {
			var loop = new Label("loop"); var done = new Label("done");
			return code(
				block(vxorps(YMM0, YMM0, YMM0), xor(EAX, EAX)).when(test(n, n), LE, done).orElse(loop),
				block(loop, vaddps(YMM0, YMM0, ymmword(a, RAX)), add(RAX, 8)).when(cmp(RAX, n), L, loop).orElse(done),
				block(done).ret()
			).given(a.has(n));
		});
	}
	/** a[i], or a trap when i is outside. One unsigned compare is the whole bounds check: a negative i is a huge unsigned number. */
	public static Fn<Call3<MemorySegment, Long, Long, Long>> checkedGet() {
		return fn(in(i64), int64(), len(), retI64, (a, i, n) -> {
			var bad = new Label("outOfRange"); var ok = new Label("ok");
			return code(
				block().when(cmp(i, n), AE, bad).orElse(ok),
				block(ok, mov(RAX, qword(a, i))).ret(),
				block(bad).trap()
			).given(a.has(n));
		});
	}
	/** y[i] += k * x[i] */
	public static Fn<Call4<Float, MemorySegment, MemorySegment, Long, Void>> axpy() {
		return fn(float32(), in(f32), out(f32), len(), retVoid, (k, x, y, n) -> {
			var head = new Label("head"); var one = new Label("one"); var done = new Label("done");
			return code(
				block(xor(EAX, EAX)).jmp(head),
				block(head).when(cmp(RAX, n), AE, done).orElse(one),
				block(one, vmovss(XMM4, dword(y, RAX)), vfmadd231ss(XMM4, k, dword(x, RAX)), vmovss(dword(y, RAX), XMM4), inc(RAX)).jmp(head),
				block(done).ret()
			).given(x.has(n), y.has(n));
		});
	}
	/** max(x, y), with cmov reading the flags of the cmp beside it */
	public static Fn<Call2<Long, Long, Long>> max() {
		return fn(int64(), int64(), retI64, (x, y) -> code(block(mov(RAX, x), on(cmp(RAX, y), cmov(L, RAX, y))).ret()));
	}
	private Samples() {}
}
