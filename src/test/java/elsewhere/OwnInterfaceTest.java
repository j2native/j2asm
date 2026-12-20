package elsewhere;

import j2asm.*;
import java.lang.invoke.MethodHandleProxies;
import java.util.List;
import org.junit.jupiter.api.Test;
import static j2asm.Asm.*;
import static j2asm.R64.RAX;
import static org.junit.jupiter.api.Assertions.*;

/** What a program does that uses the library from a package of its own: its interfaces, public or not, get the class made for them, and not the JDK's proxy. */
class OwnInterfaceTest {
	public interface Open { long of(long a, long b); }
	interface Closed { long of(long a, long b); }
	private interface Hidden { long of(long a, long b); default long twice(long a, long b) { return 2 * of(a, b); } }

	static final Fn<?> SUM = fn(int64(), int64(), retI64, (a, b) -> code(block(mov(RAX, a), add(RAX, b)).ret()));
	@Test void publicOrNot() {
		for (var jit : List.of(new Jit(), Jit.forever())) {
			var open = jit.link(SUM, Open.class); var closed = jit.link(SUM, Closed.class); var critical = jit.linkCritical(SUM, Closed.class); var hidden = jit.link(SUM, Hidden.class);
			assertEquals(List.of(7L, 7L, 7L, 14L), List.of(open.of(3, 4), closed.of(3, 4), critical.of(3, 4), hidden.twice(3, 4)));
			for (var made : List.of(open, closed, critical, hidden)) { assertFalse(MethodHandleProxies.isWrapperInstance(made)); assertEquals("elsewhere", made.getClass().getPackageName()); }
		}
	}
}
