package j2asm;

import java.lang.foreign.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static j2asm.Asm.*;
import static j2asm.R64.*;
import static j2asm.Ymm.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * One memory instruction at a place known beforehand, near the ends of its buffer. There is nothing to estimate here, so the verifier must accept exactly those
 * functions that run without a fault: one that it accepts and that faults is a hole, one that it refuses and that runs is a width counted too large.
 */
class EdgesTest {
	final Random rnd = new Random(Long.getLong("j2asm.seed", 3));
	@SuppressWarnings({ "unchecked", "rawtypes" }) Fn<Call1<MemorySegment, Void>> function(El<?> el, boolean writable, int holds, int at, long seed) {
		P<? extends Ptr<?>, MemorySegment> buffer = writable ? out((El) el) : in((El) el);
		return fn(buffer, retVoid, p -> {
			var r = new Random(seed); var narrow = new RandomSmall(r, () -> List.of(RAX, R10, R11).get(r.nextInt(3)));
			var address = r.nextBoolean() ? MemOps.at(p, null, at) : MemOps.at(p, R10, r.nextInt(5) - 2);
			var op = (Straight) narrow.memory(address, true, 1 << r.nextInt(6)); // stores also through in(..)
			return code(block(mov(RAX, 3L), mov(R10, (long) at), mov(R11, 5L), vpxor(YMM0, YMM0, YMM0), vpxor(YMM1, YMM1, YMM1), vpxor(YMM2, YMM2, YMM2), op).ret()).given(p.has(holds));
		});
	}
	@Test void theVerdictIsExactAtTheEdges() {
		int accepted = 0, total = Integer.getInteger("j2asm.edges", 20_000);
		try (var arena = Arena.ofConfined()) {
			for (var k = 0; k < total; k++) {
				var el = List.of(i8, i16, i32, i64).get(rnd.nextInt(4)); var holds = rnd.nextInt(45); var seed = rnd.nextLong();
				var f = function(el, rnd.nextInt(4) != 0, holds, rnd.nextInt(6) == 0 ? rnd.nextInt(4) - 2 : holds - rnd.nextInt(1 + 33 / el.size), seed);
				var refusal = (String) null; var fault = (String) null;
				try { asm(f); accepted++; } catch (AsmError e) { refusal = e.getMessage(); }
				try { Managed.link(f).call(arena.allocate((long) holds * el.size, 8)); } catch (AsmFault e) { fault = e.getMessage(); }
				var why = "holds " + holds + " of " + el.size + " bytes, fault: " + fault + ", refusal: " + refusal + ", seed " + seed;
				assertEquals(fault == null, refusal == null, why);
			}
		}
		System.out.println(total + " single accesses near the ends of a buffer: " + accepted + " accepted, the verdict right for each");
		assertTrue(accepted > total / 5 && accepted < total * 4 / 5, "the places are not spread well: " + accepted);
	}
}
