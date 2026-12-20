package j2asm;

import java.lang.foreign.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.*;
import static j2asm.Asm.*;
import static j2asm.R64.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Loops whose limit is worked out first (n - k, x - k, n + k) and compared with an index by any of the eight conditions, over a buffer of n longs, called with
 * numbers that make the limit wrap (x near the smallest and largest long). Whatever the verifier accepts must not fault in managed mode, and must agree with the processor.
 * More: -Dj2asm.limitfuzz=200000 -Dj2asm.seed=5
 */
class LimitLoopFuzzTest {
	static final Cond[] CONDS = { Cond.L, Cond.LE, Cond.G, Cond.GE, Cond.B, Cond.BE, Cond.A, Cond.AE };
	static final long[] XS = { 0, 1, 7, 8, 9, 100, -1, -8, -9, Long.MAX_VALUE, Long.MAX_VALUE - 7, Long.MAX_VALUE - 8, Long.MIN_VALUE, Long.MIN_VALUE + 7, Long.MIN_VALUE + 8, Long.MIN_VALUE + 9, 1L << 62, 1L << 61, 1L << 60, (1L << 60) + 3, Integer.MAX_VALUE, Integer.MIN_VALUE };
	final Random rnd = new Random(Long.getLong("j2asm.seed", 1));

	Fn<Call3<MemorySegment, Long, Long, Long>> program() {
		var seed = rnd.nextLong();
		return fn(out(i64), len(), int64(), retI64, (p, n, x) -> {
			var r = new Random(seed);
			var head = new Label("head"); var body = new Label("body"); var done = new Label("done");
			Num source = r.nextInt(3) == 0 ? x : n;
			var k = r.nextInt(17) - 4; // limit = source - k, k from -4 to 12
			var start = r.nextInt(3) == 0 ? r.nextInt(3) : 0;
			var step = 1 + r.nextInt(8);
			var plus = r.nextInt(3) == 0 ? r.nextInt(8) : 0;
			var cond = CONDS[r.nextInt(CONDS.length)];
			var indexFirst = r.nextBoolean();
			var entry = new ArrayList<Straight>(List.of(xor(RAX, RAX), mov(R10, (long) start), mov(R11, source)));
			if (k != 0) entry.add(sub(R11, k));
			var test = indexFirst ? cmp(R10, R11) : cmp(R11, R10);
			return code(
				block(entry.toArray(Straight[]::new)).jmp(head),
				block(head).when(test, cond, done).orElse(body),
				block(body, add(RAX, qword(p, R10, plus)), add(R10, step)).jmp(head),
				block(done).ret()
			).given(p.has(n));
		});
	}
	@Test void whatIsAcceptedIsSafe() {
		int accepted = 0, runs = 0, endless = 0;
		var total = Integer.getInteger("j2asm.limitfuzz", 20_000);
		for (var i = 0; i < total; i++) {
			var f = program();
			boolean ok;
			try { asm(f); ok = true; } catch (AsmError e) { if (!e.getMessage().startsWith("not proven safe")) throw e; ok = false; }
			if (!ok) continue;
			accepted++;
			var managed = Managed.link(f, 20_000);
			try (var arena = Arena.ofConfined(); var jit = new Jit()) {
				var nat = jit.link(f);
				for (var n : new int[] { 0, 1, 2, 7, 8, 9, 16, 17 }) for (var x : XS) {
					var s = arena.allocate(JAVA_LONG, Math.max(n, 1)).asSlice(0, n * 8L);
					for (var j = 0; j < n; j++) s.setAtIndex(JAVA_LONG, j, j * 3 + 1);
					long want;
					try { want = managed.call(s, (long) n, x); }
					catch (AsmFault e) { if (e.getMessage().startsWith("stopped after")) { endless++; continue; } throw new AssertionError("accepted, and then: " + e.getMessage() + " n=" + n + " x=" + x + "\n" + asm(f).gas("f"), e); }
					runs++;
					assertEquals(want, (long) nat.call(s, (long) n, x), "managed and native differ, n=" + n + " x=" + x + "\n" + asm(f).gas("f"));
				}
			}
		}
		System.out.println(total + " loops: " + accepted + " accepted, " + runs + " runs native = managed, " + endless + " endless");
		assertTrue(accepted > total / 50, "the generator makes too few accepted loops to prove anything");
	}
}
