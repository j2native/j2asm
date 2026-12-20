package j2asm;

import java.lang.classfile.ClassFile;
import java.lang.constant.*;
import java.lang.foreign.*;
import java.util.*;
import java.util.function.*;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.*;
import static j2asm.Asm.*;
import static j2asm.R64.*;
import static org.junit.jupiter.api.Assertions.*;

/** The classes made at run time: for any interface a caller may have, and with the same answers and exceptions however a function is linked. */
class LinkedTest {
	interface Near { long of(long n); default long twice(long n) { return 2 * of(n); } }
	private interface Own { long of(long n); }
	public interface Same<T> { T of(long n); }
	interface Narrow extends Near { @Override long of(long n); }
	interface Two { long of(long n); long other(long n); }
	sealed interface Closed { long of(long n); }
	static final class Only implements Closed { @Override public long of(long n) { return 0; } }
	abstract static class NoInterface { public abstract long of(long n); }
	interface Fill { void all(MemorySegment a, float x, long n); }
	interface Six { long of(long a, long b, long c, long d, long e, long f); }
	public interface FloatDot { float of(MemorySegment a, MemorySegment b, long n); }

	@Test void anyInterface() {
		for (var jit : List.of(new Jit(), Jit.forever())) {
			var f = Samples.sumTo();
			assertEquals(5050, jit.link(f, Near.class).of(100)); assertEquals(10100, jit.link(f, Near.class).twice(100)); assertEquals(5050, jit.linkCritical(f, Narrow.class).of(100));
			assertEquals(5050, jit.link(f, Own.class).of(100)); assertEquals(5050, jit.link(f, LongUnaryOperator.class).applyAsLong(100)); assertEquals(9, jit.linkCritical(Samples.max(), LongBinaryOperator.class).applyAsLong(-4, 9));
			assertEquals(22, jit.link(ManyParametersTest.six(), Six.class).of(1, 2, 3, 4, 5, 4)); assertThrows(AsmTrap.class, () -> jit.link(ManyParametersTest.six(RBX), Six.class).of(1, 2, 3, 4, 5, 99));
			assertTrue(jit.link(f, Near.class).getClass().isHidden()); assertTrue(jit.link(f, LongUnaryOperator.class).getClass().isHidden()); assertTrue(jit.link(f).getClass().isHidden());
			assertTrue(assertThrows(AsmError.class, () -> jit.link(f, Two.class)).getMessage().contains("exactly one abstract method")); assertTrue(assertThrows(AsmError.class, () -> jit.link(f, Same.class)).getMessage().contains("is not the declared signature"));
			assertThrows(AsmError.class, () -> jit.linkCritical(Samples.max(), Near.class));
			for (var no : List.of(Closed.class, NoInterface.class)) assertThrows(IllegalArgumentException.class, () -> jit.link(f, no));
		}
	}
	/** An interface of another class loader, which this library cannot see by its name, or sees another one of that name: the JDK's proxy takes it when it is public, and refuses it when it is not. */
	@Test void ofAnotherLoader() throws Exception {
		for (var name : List.of("far.Away", "j2asm.LinkedTest$Near")) for (var open : List.of(true, false)) {
			var bytes = ClassFile.of().build(ClassDesc.of(name), c -> c.withFlags((open ? ClassFile.ACC_PUBLIC : 0) | ClassFile.ACC_INTERFACE | ClassFile.ACC_ABSTRACT).withMethod("of", MethodTypeDesc.ofDescriptor("(J)J"), ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT, _ -> { }));
			var type = new ClassLoader(null) { Class<?> made() { return defineClass(name, bytes, 0, bytes.length); } }.made();
			try (var jit = new Jit()) {
				if (!open) { assertTrue(assertThrows(IllegalArgumentException.class, () -> jit.link(Samples.sumTo(), type)).getMessage().contains("not a public interface")); continue; }
				var of = type.getMethod("of", long.class); assertEquals(5050L, of.invoke(jit.link(Samples.sumTo(), type), 100L)); assertEquals(5050L, of.invoke(jit.linkCritical(Samples.sumTo(), type), 100L));
			}
		}
	}
	/** Contract, trap and close(), through each of the four ways to link: the same exceptions. */
	@Test void theSameExceptions() {
		try (var arena = Arena.ofConfined()) {
			var a = JitTest.floats(arena, 8, 1); var jit = new Jit(); var plain = jit.link(Samples.dot()); var critical = jit.linkCritical(Samples.dot()); var own = jit.link(Samples.dot(), FloatDot.class); var ownCritical = jit.linkCritical(Samples.dot(), FloatDot.class);
			var all = List.<FloatDot>of(plain::call, critical::call, own, ownCritical);
			for (var f : all) {
				assertEquals(140f, f.of(a, a, 8));
				assertTrue(assertThrows(IllegalArgumentException.class, () -> f.of(a, a, 9)).getMessage().contains("argument 1 must hold 9 elements, it holds 8")); assertTrue(assertThrows(IllegalArgumentException.class, () -> f.of(a, a, -1)).getMessage().contains("argument 3 is a count"));
				assertTrue(assertThrows(NullPointerException.class, () -> f.of(null, a, 1)).getMessage().contains("argument 1"));
			}
			var heap = MemorySegment.ofArray(new float[] { 1, 2, 3 });
			assertEquals(14f, critical.call(heap, heap, 3L)); assertEquals(14f, ownCritical.of(heap, heap, 3));
			assertTrue(assertThrows(IllegalArgumentException.class, () -> own.of(heap, heap, 3)).getMessage().contains("linkCritical")); assertThrows(NullPointerException.class, () -> plain.call(a, a, null));
			jit.close(); for (var f : all) assertEquals("Already closed", assertThrows(IllegalStateException.class, () -> f.of(a, a, 8)).getMessage());
		}
	}
	/** Code that runs is not freed: close() refuses while a call is inside, and the call ends as it should. */
	@Test void closeWhileInside() throws Exception {
		var jit = new Jit(); var f = jit.link(Samples.sumTo()); var r = new long[1]; var n = 2_000_000_000L;
		var t = Thread.ofPlatform().start(() -> r[0] = f.call(n)); Thread.sleep(100);
		assertTrue(t.isAlive()); assertThrows(IllegalStateException.class, jit::close); t.join(); assertEquals(n / 2 * (n + 1), r[0]);
		jit.close(); assertThrows(IllegalStateException.class, () -> f.call(1L));
	}
	@Test void forever() {
		var jit = Jit.forever(); var f = jit.link(Samples.sumTo()); assertThrows(UnsupportedOperationException.class, jit::close); assertEquals(5050L, f.call(100L));
		try (var arena = Arena.ofConfined()) { assertThrows(AsmTrap.class, () -> jit.link(Samples.checkedGet()).call(arena.allocate(JAVA_LONG, 4), 9L, 4L)); }
	}
	@Test void everyShape() {
		try (var jit = new Jit(); var arena = Arena.ofConfined()) {
			Fn<?> fill = fn(out(f32), float32(), len(), retVoid, (a, x, n) -> { var head = new Label("head"); var one = new Label("one"); var done = new Label("done"); return code(block(xor(R32.EAX, R32.EAX)).jmp(head), block(head).when(cmp(RAX, n), Cond.AE, done).orElse(one), block(one, vmovss(dword(a, RAX), x), inc(RAX)).jmp(head), block(done).ret()).given(a.has(n)); });
			var s = arena.allocate(JAVA_FLOAT, 5); jit.link(fill, Fill.class).all(s, 2.5f, 5); assertArrayEquals(new float[] { 2.5f, 2.5f, 2.5f, 2.5f, 2.5f }, s.toArray(JAVA_FLOAT));
			var x = new float[3]; jit.linkCritical(fill, Fill.class).all(MemorySegment.ofArray(x), -1, 2); assertArrayEquals(new float[] { -1, -1, 0 }, x);
		}
	}
}
