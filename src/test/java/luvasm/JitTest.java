package luvasm;

import java.lang.foreign.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.*;
import static luvasm.Asm.*;
import static luvasm.R64.*;
import static org.junit.jupiter.api.Assertions.*;

/** Every sample run natively and in managed mode, and every way a call can go wrong ending in an exception. */
public class JitTest {
	interface Linker2 { <C> C link(Fn<C> f); }
	public interface Dot { float of(MemorySegment a, MemorySegment b, long n); }
	public interface WrongDot { float of(MemorySegment a, long n, MemorySegment b); }

	static MemorySegment floats(Arena arena, int n, int times) {
		var s = arena.allocate(JAVA_FLOAT, Math.max(n, 1)).asSlice(0, n * 4L);
		for (var i = 0; i < n; i++) s.setAtIndex(JAVA_FLOAT, i, i % 10 * times);
		return s;
	}
	static void samples(Linker2 l) {
		var sum = l.link(Samples.sumTo());
		assertEquals(5050L, sum.call(100L));
		assertEquals(0L, sum.call(-3L));
		assertEquals(9L, l.link(Samples.max()).call(-4L, 9L));
		var dot = l.link(Samples.dot());
		var axpy = l.link(Samples.axpy());
		var get = l.link(Samples.checkedGet());
		try (var arena = Arena.ofConfined()) {
			for (var n : new int[] { 0, 1, 31, 32, 33, 64, 70, 97 }) {
				var a = floats(arena, n, 1); var b = floats(arena, n, 2);
				var want = 0f;
				for (var i = 0; i < n; i++) want += a.getAtIndex(JAVA_FLOAT, i) * b.getAtIndex(JAVA_FLOAT, i);
				assertEquals(want, dot.call(a, b, (long) n), "n=" + n);
				axpy.call(3f, a, b, (long) n);
				for (var i = 0; i < n; i++) assertEquals(i % 10 * 5f, b.getAtIndex(JAVA_FLOAT, i));
			}
			var q = arena.allocate(JAVA_LONG, 4);
			q.setAtIndex(JAVA_LONG, 3, 77);
			assertEquals(77L, get.call(q, 3L, 4L));
			for (var bad : List.of(4L, -1L, Long.MIN_VALUE)) {
				var e = assertThrows(AsmTrap.class, () -> get.call(q, bad, 4L));
				assertTrue(e.getMessage().contains("outOfRange"));
			}
			assertEquals(77L, get.call(q, 3L, 4L), "works again after a trap");
			var a = floats(arena, 8, 1);
			assertThrows(IllegalArgumentException.class, () -> dot.call(a, a, 9L));                    // buffer too short
			assertThrows(IllegalArgumentException.class, () -> dot.call(a, a, -1L));                   // negative count
			assertThrows(NullPointerException.class, () -> dot.call(null, a, 1L));
			assertThrows(IllegalArgumentException.class, () -> axpy.call(1f, a, a.asReadOnly(), 8L));  // written to, but read-only
		}
	}
	@Test void nativeSamples() { try (var jit = new Jit()) { samples(jit::link); } }
	@Test void managedSamples() { samples(Managed::link); }

	@Test void savedRegistersAndTraps() {
		Fn<Call1<Long, Long>> f = fn(int64(), retI64, x -> {
			var bad = new Label("bad"); var ok = new Label("ok");
			return code(block(mov(RBX, x), mov(R12, 5L)).when(cmp(x, 100), Cond.G, bad).orElse(ok),
				block(ok, mov(RAX, RBX), add(RAX, R12)).ret(), block(bad).trap()).saving(RBX, R12);
		});
		try (var jit = new Jit()) {
			var g = jit.link(f);
			for (var i = 0; i < 20_000; i++) { // long enough for the JIT to compile the caller around it
				assertEquals(i % 100 + 5L, g.call((long) (i % 100)));
				assertThrows(AsmTrap.class, () -> g.call(101L));
			}
		}
	}
	@Test void typedInterface() {
		try (var jit = new Jit(); var arena = Arena.ofConfined()) {
			var a = floats(arena, 40, 1);
			assertEquals(jit.link(Samples.dot()).call(a, a, 40L), jit.link(Samples.dot(), Dot.class).of(a, a, 40));
			assertThrows(AsmError.class, () -> jit.link(Samples.dot(), WrongDot.class));
		}
	}
	@Test void heapArraysOnlyWhenCritical() {
		var a = new float[50]; java.util.Arrays.fill(a, 2);
		var s = MemorySegment.ofArray(a);
		try (var jit = new Jit()) {
			assertEquals(200f, jit.linkCritical(Samples.dot()).call(s, s, 50L));
			assertThrows(IllegalArgumentException.class, () -> jit.link(Samples.dot()).call(s, s, 50L));
		}
	}
	@Test void closedCodeThrows() {
		var jit = new Jit();
		var f = jit.link(Samples.sumTo());
		assertEquals(55L, f.call(10L));
		jit.close();
		assertThrows(IllegalStateException.class, () -> f.call(10L));
	}
	@Test void floatParametersTakeTheRightRegister() {
		Fn<Call3<Float, Long, Float, Float>> f = fn(float32(), int64(), float32(), retF32, (x, n, y) -> code(block(vaddss(Xmm.XMM5, x, y), vaddss(Xmm.XMM0, Xmm.XMM5, y)).ret()));
		try (var jit = new Jit()) { assertEquals(1.5f + 2 + 2, jit.link(f).call(1.5f, 99L, 2f)); }
		assertEquals(List.of(Xmm.XMM0, RDX, Xmm.XMM2), Abi.WIN64.assign(f.params));
		assertEquals(List.of(Xmm.XMM0, RDI, Xmm.XMM1), Abi.SYSV.assign(f.params));
	}
	@Test void assembledTwiceIsTheSame() {
		var f = Samples.dot();
		for (var abi : Abi.values()) {
			assertArrayEquals(asm(f, abi).bytes(), asm(f, abi).bytes());
			assertEquals(asm(f, abi).gas("dot"), asm(f, abi).gas("dot"));
		}
		assertEquals(0, asm(f).raw());
		assertEquals(java.util.Set.of(Feature.AVX, Feature.FMA), asm(f).needs());
	}
}
