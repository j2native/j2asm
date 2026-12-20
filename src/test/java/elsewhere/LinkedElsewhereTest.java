package elsewhere;

import j2asm.*;
import java.lang.invoke.MethodHandleProxies;
import java.lang.ref.WeakReference;
import org.junit.jupiter.api.Test;
import static j2asm.Asm.*;
import static j2asm.R64.RAX;
import static org.junit.jupiter.api.Assertions.*;

/** The name that the class made at run time has too. */
interface Linked { long of(long a, long b); }

/** The class that is made for an interface of a program's own: its name, its end, and calls after close(). */
class LinkedElsewhereTest {
	interface Closed { long of(long a, long b); }
	static final Fn<?> SUM = fn(int64(), int64(), retI64, (a, b) -> code(block(mov(RAX, a), add(RAX, b)).ret()));
	@Test void anInterfaceCalledLinked() {
		try (var jit = new Jit()) { var f = jit.link(SUM, Linked.class); assertEquals(7, f.of(3, 4)); assertFalse(MethodHandleProxies.isWrapperInstance(f)); }
	}
	@Test void afterClose() {
		var jit = new Jit(); var f = jit.link(SUM, Closed.class); for (var i = 0; i < 100_000; i++) assertEquals(i + 4L, f.of(i, 4)); // long enough for the JVM to compile it
		jit.close(); for (var i = 0; i < 3; i++) assertThrows(IllegalStateException.class, () -> f.of(3, 4));
	}
	@Test void theClassGoesWithTheObject() throws Exception {
		try (var jit = new Jit()) {
			var gone = new WeakReference<>(jit.link(SUM, Closed.class).getClass());
			for (var i = 0; i < 100 && gone.get() != null; i++) { System.gc(); Thread.sleep(20); }
			assertNull(gone.get(), "the class is still there");
		}
	}
}
