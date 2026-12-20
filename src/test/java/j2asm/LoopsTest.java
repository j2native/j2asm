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

/** Two loop shapes the verifier follows since the facts about a number that may be negative (n - 8) were allowed, each with the near misses that must stay refused. */
public class LoopsTest {
	/** while (i <= n - 8): eight at a time, the limit worked out first; the rest one at a time. */
	static Fn<Call2<MemorySegment, Long, Float>> sumWithLimit(int stepsBack, Cond exit) {
		return fn(in(f32), len(), retF32, (a, n) -> {
			var head = new Label("head"); var body = new Label("body"); var fold = new Label("fold"); var tail = new Label("tail"); var one = new Label("one"); var done = new Label("done");
			return code(
				block(vxorps(YMM0, YMM0, YMM0), xor(R10D, R10D), mov(R11, n), sub(R11, stepsBack)).jmp(head),
				block(head).when(cmp(R11, R10), exit, fold).orElse(body),
				block(body, vaddps(YMM0, YMM0, ymmword(a, R10)), add(R10, 8)).jmp(head),
				block(fold, vextractf128(XMM1, YMM0, 1), vaddps(XMM0, XMM0, XMM1), vhaddps(XMM0, XMM0, XMM0), vhaddps(XMM0, XMM0, XMM0)).jmp(tail),
				block(tail).when(cmp(R10, n), AE, done).orElse(one),
				block(one, vaddss(XMM0, XMM0, dword(a, R10)), inc(R10)).jmp(tail),
				block(done).ret()
			).given(a.has(n));
		});
	}
	/** do { eax = a[i]; sum += eax; i++ } while (i < limit) over a buffer of eight: the test comes at the end. */
	static Fn<Call1<MemorySegment, Long>> sumEight(int limit) {
		return fn(in(i32), retI64, a -> {
			var loop = new Label("loop"); var done = new Label("done");
			return code(
				block(xor(R11D, R11D), xor(EAX, EAX)).jmp(loop),
				block(loop, movsxd(R10, dword(a, R11)), add(RAX, R10), inc(R11)).when(cmp(R11, limit), B, loop).orElse(done),
				block(done).ret()
			).given(a.has(8));
		});
	}
	@Test void limitLoopIsAcceptedAndRight() {
		try (var jit = new Jit(); var arena = Arena.ofConfined()) {
			var nat = jit.link(sumWithLimit(8, L)); var man = Managed.link(sumWithLimit(8, L));
			for (var n = 0; n <= 40; n++) {
				var s = arena.allocate(JAVA_FLOAT, Math.max(n, 1)).asSlice(0, n * 4L); float want = 0;
				for (var i = 0; i < n; i++) { s.setAtIndex(JAVA_FLOAT, i, i % 7 - 3); want += i % 7 - 3; }
				assertEquals(want, nat.call(s, (long) n), "native n=" + n); assertEquals(want, man.call(s, (long) n), "managed n=" + n);
			}
		}
	}
	@Test void limitLoopNearMissesAreRefused() {
		assertTrue(assertThrows(AsmError.class, () -> asm(sumWithLimit(7, L))).getMessage().contains("may run past the end"));   // one element too many
		assertTrue(assertThrows(AsmError.class, () -> asm(sumWithLimit(8, B))).getMessage().contains("nothing is known about the index")); // unsigned: n - 8 wraps for n < 8
		asm(sumWithLimit(8, LE));                                                                                                  // exits one step early: safe, and accepted
		assertTrue(assertThrows(AsmError.class, () -> asm(sumWithLimit(9, G))).getMessage().contains("nothing is known"));        // the wrong way round
	}
	@Test void constantRangeLoopAtItsEnd() {
		try (var jit = new Jit(); var arena = Arena.ofConfined()) {
			var s = arena.allocate(JAVA_INT, 8); long want = 0;
			for (var i = 0; i < 8; i++) { s.setAtIndex(JAVA_INT, i, -5 * i + 3); want += -5 * i + 3; }
			assertEquals(want, jit.link(sumEight(8)).call(s)); assertEquals(want, Managed.link(sumEight(8)).call(s));
		}
		assertTrue(assertThrows(AsmError.class, () -> asm(sumEight(9))).getMessage().contains("may run past the end"));
	}
}
