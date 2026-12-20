package j2asm;

import java.lang.foreign.*;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.*;
import static j2asm.Asm.*;
import static j2asm.Cond.*;
import static j2asm.R32.*;
import static j2asm.R64.*;
import static j2asm.Xmm.*;
import static j2asm.Ymm.*;
import static org.junit.jupiter.api.Assertions.*;

/** Integer vectors, the moves between general and vector registers, and the float instructions added with them: native and managed give what Java gives. */
public class IntegerVectorsTest {
	interface Linker2 { <C> C link(Fn<C> f); }
	/** The sum of the ints, as a long: eight lanes at a time, folded without any buffer from the caller, then the rest one at a time. */
	static Fn<Call2<MemorySegment, Long, Long>> sumInts() {
		return fn(in(i32), len(), retI64, (a, n) -> {
			var head = new Label("head"); var more = new Label("more"); var fold = new Label("fold"); var tail = new Label("tail"); var one = new Label("one"); var done = new Label("done");
			return code(
				block(vpxor(YMM0, YMM0, YMM0), xor(R10D, R10D)).jmp(head),
				block(head, lea(R11, R10, 8)).when(cmp(R11, n), A, fold).orElse(more),
				block(more, vpaddd(YMM0, YMM0, ymmword(a, R10)), add(R10, 8)).jmp(head),
				block(fold, vextracti128(XMM1, YMM0, 1), vpaddd(XMM0, XMM0, XMM1), vphaddd(XMM0, XMM0, XMM0), vphaddd(XMM0, XMM0, XMM0), vmovd(EAX, XMM0), movsxd(RAX, EAX)).jmp(tail),
				block(tail).when(cmp(R10, n), AE, done).orElse(one),
				block(one, movsxd(R11, dword(a, R10)), add(RAX, R11), inc(R10)).jmp(tail),
				block(done).ret()
			).given(a.has(n));
		});
	}
	/** out[i] = ((a[i] - a[0]) * a[0]) ^ a[i] for eight ints, and the same through lane moves. */
	static Fn<Call2<MemorySegment, MemorySegment, Void>> eight() {
		return fn(in(i32), out(i32), retVoid, (a, b) -> code(block(
			vmovdqu(YMM0, ymmword(a, 0)), vpbroadcastd(YMM1, dword(a, 0)), vpsubd(YMM2, YMM0, YMM1), vpmulld(YMM2, YMM2, YMM1), vpxor(YMM2, YMM2, YMM0),
			vmovdqu(ymmword(b, 0), YMM2)).ret()).given(a.has(8), b.has(8)));
	}
	static Fn<Call3<MemorySegment, MemorySegment, Float, Void>> floats() {
		return fn(in(f32), out(f32), float32(), retVoid, (a, b, k) -> code(block(
			vmovups(YMM4, ymmword(a, 0)), vbroadcastss(YMM5, k), vmaxps(YMM3, YMM4, YMM5), vminps(YMM1, YMM4, YMM5), vsubps(YMM3, YMM3, YMM1), vmovups(ymmword(b, 0), YMM3),
			vmovss(XMM4, dword(a, 0)), vsubss(XMM4, XMM4, k), vmovss(dword(b, 0), XMM4)).ret()).given(a.has(8), b.has(8)));
	}
	static void run(Linker2 l) {
		var sum = l.link(sumInts());
		var eight = l.link(eight());
		var fl = l.link(floats());
		var lane = l.link(fn(int64(), retI64, x -> code(block(mov(R10, x), vmovd(XMM0, R10D), vpbroadcastd(YMM1, XMM0), vphaddd(YMM2, YMM1, YMM1), vpextrd(EAX, XMM2, 1), movsxd(RAX, EAX)).ret())));
		assertEquals(42L, lane.call(21L)); assertEquals(-10L, lane.call(-5L));
		try (var arena = Arena.ofConfined()) {
			var r = new java.util.Random(7);
			for (var n : new int[] { 0, 1, 7, 8, 9, 15, 16, 17, 100 }) {
				var s = arena.allocate(JAVA_INT, Math.max(n, 1)).asSlice(0, n * 4L); long want = 0;
				for (var i = 0; i < n; i++) { var x = r.nextInt(2_000_000) - 1_000_000; s.setAtIndex(JAVA_INT, i, x); want += x; }
				assertEquals(want, sum.call(s, (long) n), "n=" + n);
			}
			var a = arena.allocate(JAVA_INT, 8); var b = arena.allocate(JAVA_INT, 8);
			for (var i = 0; i < 8; i++) a.setAtIndex(JAVA_INT, i, (i + 3) * (i % 2 == 0 ? 123457 : -98765));
			eight.call(a, b);
			var a0 = a.getAtIndex(JAVA_INT, 0);
			for (var i = 0; i < 8; i++) { var x = a.getAtIndex(JAVA_INT, i); assertEquals(((x - a0) * a0) ^ x, b.getAtIndex(JAVA_INT, i), "lane " + i); }
			var f = arena.allocate(JAVA_FLOAT, 8); var g = arena.allocate(JAVA_FLOAT, 8);
			for (var i = 0; i < 8; i++) f.setAtIndex(JAVA_FLOAT, i, i * 2f - 5);
			fl.call(f, g, 3f);
			for (var i = 1; i < 8; i++) { var x = f.getAtIndex(JAVA_FLOAT, i); assertEquals(Math.max(x, 3f) - Math.min(x, 3f), g.getAtIndex(JAVA_FLOAT, i), "lane " + i); }
			assertEquals(f.getAtIndex(JAVA_FLOAT, 0) - 3f, g.getAtIndex(JAVA_FLOAT, 0));
		}
	}
	@Test void nativeIntegers() { try (var jit = new Jit()) { run(jit::link); } }
	@Test void managedIntegers() { run(Managed::link); }
}
