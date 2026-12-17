package luvasm;

import java.util.List;
import org.junit.jupiter.api.Test;
import static luvasm.Asm.*;
import static luvasm.Cond.*;
import static luvasm.R32.*;
import static luvasm.R64.*;
import static luvasm.Xmm.*;
import static luvasm.Ymm.*;
import static org.junit.jupiter.api.Assertions.*;

/** What depends on order and paths: refused when the function is assembled, with a message that names the reason. */
class RulesTest {
	static void refused(String why, Fn<?> f) {
		for (var abi : Abi.values()) {
			var e = assertThrows(AsmError.class, () -> asm(f, abi), why);
			assertTrue(e.getMessage().contains(why), () -> "expected '" + why + "' in: " + e.getMessage());
		}
	}
	static Fn<?> of(Block... blocks) { return fn(int64(), retI64, n -> code(blocks)); }
	static final Label l = new Label("l"), m = new Label("m"), x = new Label("x");

	@Test void shape() {
		refused("declare saving(RBX)", of(block(mov(RBX, 1L), mov(RAX, 1L)).ret()));
		refused("rsp may not be written", of(block(mov(RSP, 1L), mov(RAX, 1L)).ret()));
		refused("no block", of(block(mov(RAX, 1L)).jmp(new Label("gone"))));
		refused("at least one block", of());
		refused("two blocks", of(block(l, mov(RAX, 1L)).jmp(l), block(l).ret()));
		refused("never reached", of(block(mov(RAX, 1L)).ret(), block(mov(RAX, 2L)).ret()));
		refused("not callee-saved", fn(int64(), retI64, n -> code(block(mov(RAX, n)).ret()).saving(RAX)));
		assertThrows(AsmError.class, () -> shl(RAX, 200));
		assertThrows(AsmError.class, () -> vextractf128(XMM0, YMM0, 7));
	}
	@Test void unwritten() {
		refused("r10 is read before", of(block(mov(RAX, R10)).ret()));
		refused("rax holds the result", of(block(mov(R10, 1L)).ret()));
		refused("rax holds the result", fn(int64(), retI64, n -> code(block().when(test(n, n), E, l).orElse(m), block(l, mov(RAX, 1L)).ret(), block(m).ret()))); // one path of two
		refused("xmm0 holds the result", fn(int64(), retF32, n -> code(block().ret())));
		refused("ymm1 is read before", fn(int64(), retI64, n -> code(block(mov(RAX, n), vaddps(YMM0, YMM1, YMM1)).ret())));
		refused("xmm2 is read before", fn(float32(), retI64, a -> code(block(mov(RAX, 1L), vfmadd231ss(XMM2, a, a)).ret()))); // it adds to what is there
	}
	@Test void flags() {
		refused("reads ZF", fn(int64(), retI64, n -> code(block(mov(RAX, n)).whenFlags(E, l).orElse(m), block(l).ret(), block(m).ret())));
		refused("reads ZF", fn(int64(), retI64, n -> code(block(mov(RAX, n), imul(RAX, RAX)).whenFlags(E, l).orElse(m), block(l).ret(), block(m).ret())));
		// dec then ja: javac refuses it in when(..); through whenFlags the verifier does
		refused("reads CF", fn(int64(), retI64, n -> code(block(mov(RAX, n), dec(RAX)).whenFlags(B, l).orElse(m), block(l).ret(), block(m).ret())));
		// a three-way branch on one compare is fine
		assertDoesNotThrow(() -> asm(fn(int64(), retI64, n -> code(block(mov(RAX, 0L)).when(cmp(n, 5), E, l).orElse(m), block(m, mov(RAX, 1L)).whenFlags(L, l).orElse(x), block(x, mov(RAX, 2L)).ret(), block(l).ret()))));
	}
	@Test void pointers() {
		refused("holds a number", fn(in(i64), retI64, p -> code(block(mov(p, 4096L), mov(RAX, qword(p, 0))).ret()).given(p.has(4))));
		refused("holds a number", fn(in(i64), int64(), retI64, (p, n) -> code(block(mov(R10, n), mov(RAX, qword(p.in(R10), 0))).ret()).given(p.has(4))));
		refused("points into argument 2, not into argument 1", fn(in(i64), in(i64), retI64, (p, q) -> code(block(mov(p, q), mov(RAX, qword(p, 0))).ret()).given(p.has(4), q.has(4))));
		// javac already refuses a store through in(..); this forges the operand from inside the package to see the second lock
		refused("declared in(..)", fn(in(i64), retVoid, p -> code(block(mov(new Operand.Write64(new Addr(p.reg(), null, 1, 0, p.region())), 5)).ret()).given(p.has(4))));
		refused("a pointer is stored", fn(out(i64), retVoid, p -> code(block(mov(qword(p, 0), p)).ret()).given(p.has(4))));
		// a pointer on one path only, or hidden in arithmetic (found by FuzzTest)
		refused("a pointer is stored", fn(out(i64), int64(), retVoid, (p, n) -> code(block(mov(R11, n)).when(cmp(n, 0), E, l).orElse(m), block(m, mov(R11, p)).jmp(l), block(l, mov(qword(p, 0), R11)).ret()).given(p.has(4))));
		refused("a pointer is stored", fn(out(i64), int64(), retVoid, (p, n) -> code(block(mov(R11, p), xor(R11, n), mov(qword(p, 0), R11)).ret()).given(p.has(4))));
		refused("may be a pointer", fn(in(i64), retI64, p -> code(block(mov(RAX, p)).ret()).given(p.has(4))));
		refused("element 4 of 4", fn(in(i64), retI64, p -> code(block(mov(RAX, qword(p, 4))).ret()).given(p.has(4))));
		refused("below the start", fn(in(i64), retI64, p -> code(block(mov(RAX, qword(p, -1))).ret()).given(p.has(4))));
		refused("no declared length", fn(in(i64), retI64, p -> code(block(mov(RAX, qword(p, 0))).ret())));
		assertDoesNotThrow(() -> asm(fn(in(i64), retI64, p -> code(block(mov(R10, p), add(R10, 16), mov(RAX, qword(p.in(R10), 1))).ret()).given(p.has(4))))); // a moved pointer, still inside
		refused("element 4 of 4", fn(in(i64), retI64, p -> code(block(mov(R10, p), add(R10, 16), mov(RAX, qword(p.in(R10), 2))).ret()).given(p.has(4))));
	}
	@Test void bounds() {
		refused("may run past the end of argument 1: needs rax + 8 <= argument 2", Samples.overrunningSum());
		// the same guard with a signed compare lets a negative index through
		refused("below the start", fn(in(i64), int64(), len(), retI64, (a, i, n) -> code(block().when(cmp(i, n), GE, l).orElse(m), block(m, mov(RAX, qword(a, i))).ret(), block(l).trap()).given(a.has(n))));
		// both ways to the same block: neither side's fact may be used there
		refused("argument 1", fn(in(i64), int64(), len(), retI64, (a, i, n) -> code(block().when(cmp(i, n), AE, m).orElse(m), block(m, mov(RAX, qword(a, i))).ret()).given(a.has(n))));
		refused("argument 1", fn(in(i64), int64(), len(), retI64, (a, i, n) -> code(block().when(cmp(i, n), B, m).orElse(m), block(m, mov(RAX, qword(a, i))).ret()).given(a.has(n))));
		// -1 is "above 3" unsigned and "below n" signed: the two compares together prove nothing
		refused("below the start", fn(in(i64), int64(), len(), retI64, (a, i, n) -> code(block().when(cmp(i, 3), B, l).orElse(m), block(m).when(cmp(i, n), GE, l).orElse(x), block(x, mov(RAX, qword(a, i))).ret(), block(l).trap()).given(a.has(n))));
		// off by one
		refused("may run past", fn(in(i64), int64(), len(), retI64, (a, i, n) -> code(block().when(cmp(i, n), A, l).orElse(m), block(m, mov(RAX, qword(a, i))).ret(), block(l).trap()).given(a.has(n))));
		refused("may run past", fn(in(i64), len(), retI64, (a, n) -> code(block(mov(RAX, qword(a, 0))).ret()).given(a.has(n))));
		assertDoesNotThrow(() -> asm(fn(in(i64), len(), retI64, (a, n) -> code(block(mov(RAX, qword(a, 0))).ret()).given(a.has(n), n.atLeast(1)))));
	}
	/** The verifier's own arithmetic must not wrap: these were accepted once, and wrote in front of the buffer. */
	@Test void hugeNumbers() {
		for (var big : new long[] { Long.MAX_VALUE, Long.MAX_VALUE - 1, Long.MIN_VALUE, Long.MIN_VALUE + 1, 1L << 62, 1L << 61, -(1L << 62) }) {
			refused("not proven safe", fn(out(i64), retVoid, p -> code(block(mov(RAX, big), mov(qword(p, RAX), 37)).ret()).given(p.has(1))));
			refused("not proven safe", fn(out(i64), retVoid, p -> code(block(mov(R10, big), mov(RAX, 8L), add(RAX, R10), mov(qword(p, RAX), 37)).ret()).given(p.has(1))));
			refused("not proven safe", fn(out(i64), retVoid, p -> code(block(mov(RAX, big), mov(R10, p), add(R10, RAX), mov(qword(p.in(R10), 0), 37)).ret()).given(p.has(1))));
			refused("not proven safe", fn(in(i64), len(), retI64, (p, n) -> code(block(mov(RAX, qword(p, n, -1))).ret()).given(p.has(n), n.atLeast(Math.min(big, 0)))));
			refused("not proven safe", fn(in(i64), int64(), retI64, (p, n) -> code(block(mov(RAX, qword(p, n, -1))).ret()).given(p.has(n), n.atLeast(Math.min(big, 0)))));
		}
		assertThrows(AsmError.class, () -> asm(fn(in(i64), retI64, p -> code(block(mov(RAX, qword(p, 0))).ret()).given(p.has(Long.MAX_VALUE)))));
	}
	@Test void rawIsTrustedAndCounted() {
		Fn<Call1<Long, Long>> f = fn(int64(), retI64, n -> code(block(mov(R10, n), mov(RAX, Raw.qword(R10, 8))).ret()));
		assertEquals(1, asm(f).raw());
		assertTrue(assertThrows(AsmFault.class, () -> Managed.link(f).call(4096L)).getMessage().contains("holds the number 4096")); // would have been a crash
	}
	@Test void managedStopsWhatTheVerifierRefuses() {
		var f = Managed.link(Samples.overrunningSum());
		try (var arena = java.lang.foreign.Arena.ofConfined()) {
			var a = arena.allocate(40);
			assertTrue(assertThrows(AsmFault.class, () -> f.call(a, 10L)).getMessage().contains("reaches byte 32 of argument 1, which has 40"));
		}
		Fn<Call1<Long, Long>> forever = fn(int64(), retI64, n -> code(block(l, mov(RAX, 1L)).jmp(l)));
		assertThrows(AsmFault.class, () -> Managed.link(forever, 1000).call(1L));
	}
	@Test void stackArgumentsAreRefused() {
		Fn<?> f = new Fn<>(List.of(int64(), int64(), int64(), int64(), int64()), retI64, a -> code(block(mov(RAX, 1L)).ret()));
		assertThrows(AsmError.class, () -> asm(f, Abi.WIN64));
		assertDoesNotThrow(() -> asm(f, Abi.SYSV));
	}
}
