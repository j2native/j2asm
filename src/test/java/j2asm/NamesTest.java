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

/** The names a model reaches for, which are also what a person who knows x86 writes: they do what they say, natively and in managed mode. */
public class NamesTest {
	interface Linker2 { <C> C link(Fn<C> f); }
	static void run(Linker2 l) {
		var abs = l.link(fn(int64(), retI64, x -> code(block(mov(RAX, x), mov(R10, x), on(neg(R10), cmovns(RAX, R10))).ret())));
		assertEquals(5L, abs.call(-5L)); assertEquals(5L, abs.call(5L));
		var smaller = l.link(fn(int64(), int64(), retI64, (x, y) -> code(block(mov(RAX, x), on(cmp(RAX, y), cmovg(RAX, y))).ret())));
		assertEquals(-3L, smaller.call(-3L, 4L)); assertEquals(-3L, smaller.call(4L, -3L));
		var larger = l.link(fn(int64(), int64(), retI64, (x, y) -> code(block(mov(RAX, x), on(cmp(RAX, y), cmovl(RAX, y))).ret())));
		assertEquals(4L, larger.call(-3L, 4L));
		var ten = l.link(fn(int64(), retI64, x -> code(block(mov(RAX, x), imul(RAX, 10)).ret())));
		assertEquals(-70L, ten.call(-7L));
		// goTo is jmp, movsxd sign-extends an int, and the sum of ints is a long
		Fn<Call2<MemorySegment, Long, Long>> sum = fn(in(i32), len(), retI64, (a, n) -> {
			var loop = new Label("loop"); var body = new Label("body"); var done = new Label("done");
			return code(
				block(xor(EAX, EAX), xor(R10D, R10D)).goTo(loop),
				block(loop).when(cmp(R10, n), AE, done).orElse(body),
				block(body, movsxd(R11, dword(a, R10)), add(RAX, R11), inc(R10)).goTo(loop),
				block(done).ret()).given(a.has(n));
		});
		var f = l.link(sum);
		try (var arena = Arena.ofConfined()) {
			var s = arena.allocate(JAVA_INT, 3); s.setAtIndex(JAVA_INT, 0, -5); s.setAtIndex(JAVA_INT, 1, 1 << 30); s.setAtIndex(JAVA_INT, 2, -7);
			assertEquals(-5L + (1 << 30) - 7, f.call(s, 3L));
			// a float parameter spread over eight lanes
			var scale = l.link(fn(float32(), in(f32), out(f32), len(), retVoid, (k, a, b, n) -> {
				var head = new Label("head"); var more = new Label("more"); var done = new Label("done");
				return code(
					block(vbroadcastss(YMM5, k), xor(R10D, R10D)).jmp(head),
					block(head, lea(R11, R10, 8)).when(cmp(R11, n), A, done).orElse(more),
					block(more, vmulps(YMM0, YMM5, ymmword(a, R10)), vmovups(ymmword(b, R10), YMM0), add(R10, 8)).jmp(head),
					block(done).ret()).given(a.has(n), b.has(n));
			}));
			var x = arena.allocate(JAVA_FLOAT, 16); var y = arena.allocate(JAVA_FLOAT, 16);
			for (var i = 0; i < 16; i++) x.setAtIndex(JAVA_FLOAT, i, i);
			scale.call(3f, x, y, 16L);
			for (var i = 0; i < 16; i++) assertEquals(3f * i, y.getAtIndex(JAVA_FLOAT, i));
		}
	}
	@Test void nativeNames() { try (var jit = new Jit()) { run(jit::link); } }
	@Test void managedNames() { run(Managed::link); }
}
