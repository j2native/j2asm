import j2asm.*;
import java.lang.invoke.MethodHandleProxies;
import org.junit.jupiter.api.Test;
import static j2asm.Asm.*;
import static j2asm.R64.RAX;
import static org.junit.jupiter.api.Assertions.*;

/** A program without a package, as a short script is: its interface gets the class made for it too. */
class NoPackageTest {
	interface Sum { long of(long a, long b); }
	@Test void anInterfaceOutsideAnyPackage() {
		Fn<?> sum = fn(int64(), int64(), retI64, (a, b) -> code(block(mov(RAX, a), add(RAX, b)).ret()));
		try (var jit = new Jit()) { var f = jit.link(sum, Sum.class); assertEquals(7, f.of(3, 4)); assertFalse(MethodHandleProxies.isWrapperInstance(f)); assertEquals("", f.getClass().getPackageName()); }
	}
}
