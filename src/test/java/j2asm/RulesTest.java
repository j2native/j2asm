package j2asm;

import java.util.List;
import org.junit.jupiter.api.Test;
import static j2asm.Asm.*;
import static j2asm.Cond.*;
import static j2asm.R32.*;
import static j2asm.R64.*;
import static j2asm.Xmm.*;
import static j2asm.Ymm.*;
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
	/** The promise "no pointer is stored or returned" covers a number computed from a pointer too: each of these once leaked, and managed mode must refuse them as well. */
	@Test void pointersDoNotEscape() {
		var returned = "may be a pointer"; var vector = "moved into a vector register";
		record Case(String why, Fn<?> f, boolean managedCanRun) {}
		var cases = List.of(
			new Case(returned, fn(in(i64), retI64, p -> code(block(imul(RAX, p, 1)).ret()).given(p.has(4))), true),
			new Case("is stored to memory", fn(out(i64), retVoid, p -> code(block(imul(RAX, p, 1), mov(qword(p, 1), RAX)).ret()).given(p.has(4))), true),
			new Case(returned, fn(out(i64), retI64, p -> code(block(mov(qword(p, 0), 1), mov(RAX, p), imul(RAX, qword(p, 0))).ret()).given(p.has(4))), true),
			new Case(returned, fn(in(i64), retI64, p -> code(block(mov(R10, p), movsxd(RAX, R10D)).ret()).given(p.has(4))), true),
			new Case(returned, fn(in(i64), retI64, p -> code(block(mov(R10, p), mov(RAX, R10), shr(RAX, 3), not(RAX)).ret()).given(p.has(4))), true),
			new Case(vector, fn(out(i32), retVoid, p -> code(block(mov(R10, p), vmovd(XMM0, R10D), vmovss(dword(p, 0), XMM0)).ret()).given(p.has(8))), true),
			new Case(vector, fn(in(i64), retF32, p -> code(block(mov(R10, p), vmovd(XMM0, R10D)).ret()).given(p.has(4))), true),
			new Case(returned, fn(in(i64), retI64, p -> code(block(mov(RAX, p), mov(RCX, 0L), cpuid()).ret()).given(p.has(4)).saving(RBX)), false));
		for (var c : cases) refused(c.why, c.f);
		// managed mode, the reference the random tests lean on, refuses the same programs when they run
		try (var arena = java.lang.foreign.Arena.ofConfined()) {
			var seg = arena.allocate(64);
			assertThrows(AsmFault.class, () -> ((Call1<java.lang.foreign.MemorySegment, Long>) Managed.link(cases.get(0).f)).call(seg));
			assertThrows(AsmFault.class, () -> ((Call1<java.lang.foreign.MemorySegment, Long>) Managed.link(cases.get(3).f)).call(seg));
			assertThrows(AsmFault.class, () -> ((Call1<java.lang.foreign.MemorySegment, Long>) Managed.link(cases.get(4).f)).call(seg));
			assertThrows(AsmFault.class, () -> ((Call1<java.lang.foreign.MemorySegment, Void>) Managed.link(cases.get(5).f)).call(seg));
		}
		// what stays allowed: the distance between two pointers of one buffer, zeroing, a pointer plus a number
		asm(fn(in(i64), retI64, p -> code(block(lea(R10, p, 8), mov(RAX, R10), sub(RAX, p)).ret()).given(p.has(4))));
		asm(fn(in(i64), retI64, p -> code(block(mov(RAX, p), xor(RAX, RAX)).ret()).given(p.has(4))));
		asm(fn(in(i64), retI64, p -> code(block(mov(R10, p), add(R10, 8), mov(RAX, qword(R10Ptr(p), 0))).ret()).given(p.has(4))));
	}
	static Ptr<El.I64> R10Ptr(Ptr<El.I64> p) { return p.in(R10); }
	/** xgetbv with a number the processor does not have ends the process: it must not be reachable from outside the library. */
	@Test void xgetbvIsNotPublic() throws Exception {
		assertFalse(java.lang.reflect.Modifier.isPublic(IntOps.class.getDeclaredMethod("xgetbv").getModifiers()));
		assertThrows(NoSuchMethodException.class, () -> Asm.class.getMethod("xgetbv"));
	}
	/** A length must be a number of this function: a Num kept from another function's lambda names some other parameter. */
	@Test void lengthFromAnotherFunction() {
		var kept = new Num[1];
		asm(fn(int64(), retI64, n -> { kept[0] = n; return code(block(mov(RAX, n)).ret()); }));
		refused("not a number of this function", fn(in(i64), retI64, p -> code(block(xor(EAX, EAX)).ret()).given(p.has(kept[0]), kept[0].atLeast(100))));
	}
	/** The lanes above a float parameter were never written (the calling convention defines the lowest one): they may not be read, stored or added up. */
	@Test void lanesAboveAFloatParameter() {
		var why = "holds only its lowest lane";
		refused(why, fn(float32(), out(i32), retVoid, (k, b) -> code(block(vmovdqu(ymmword(b, 0), YMM0)).ret()).given(b.has(8))));
		refused(why, fn(float32(), out(f32), retVoid, (k, b) -> code(block(vmovups(ymmword(b, 0), YMM0)).ret()).given(b.has(8))));
		refused(why, fn(float32(), out(f32), retVoid, (k, b) -> code(block(vmovups(xmmword(b, 0), XMM0)).ret()).given(b.has(4))));
		refused(why, fn(float32(), retF32, k -> code(block(vaddps(YMM1, YMM0, YMM0), vmovaps0()).ret())));
		refused(why, fn(float32(), retF32, k -> code(block(vextractf128(XMM1, YMM0, 0)).ret())));
		refused(why, fn(float32(), retI64, k -> code(block(vpextrd(EAX, XMM0, 1), movsxd(RAX, EAX)).ret())));
		// a scalar result inherits what its first source (the accumulator for the fused ones) has above lane 0
		refused(why, fn(float32(), out(i32), retVoid, (k, b) -> code(block(vaddss(XMM4, k, k), vmovdqu(ymmword(b, 0), YMM4)).ret()).given(b.has(8))));
		refused(why, fn(float32(), in(f32), out(i32), retVoid, (k, a, b) -> code(block(vmovss(XMM4, dword(a, 0)), vfmadd231ss(k, XMM4, XMM4), vmovdqu(ymmword(b, 0), YMM0)).ret()).given(a.has(1), b.has(8))));
		// and a vector that is added to keeps every lane it had
		refused(why, fn(float32(), out(f32), retVoid, (k, b) -> code(block(vxorps(YMM4, YMM4, YMM4), vfmadd231ps(YMM0, YMM4, YMM4), vmovups(ymmword(b, 0), YMM0)).ret()).given(b.has(8))));
		// what is allowed: the lowest lane alone, a broadcast, a register that something wrote whole, a scalar built on one that was
		for (var f : List.<Fn<?>>of(
			fn(float32(), out(f32), retVoid, (k, b) -> code(block(vbroadcastss(YMM5, k), vmovups(ymmword(b, 0), YMM5)).ret()).given(b.has(8))),
			fn(float32(), out(f32), retVoid, (k, b) -> code(block(vmovss(dword(b, 0), k)).ret()).given(b.has(1))),
			fn(float32(), in(f32), out(f32), retVoid, (k, a, b) -> code(block(vmovss(XMM4, dword(a, 0)), vaddss(XMM4, XMM4, k), vmovups(xmmword(b, 0), XMM4)).ret()).given(a.has(1), b.has(4))),
			fn(float32(), in(f32), out(f32), retVoid, (k, a, b) -> code(block(vmovss(XMM4, dword(a, 0)), vfmadd231ss(XMM4, k, XMM4), vmovups(ymmword(b, 0), YMM4)).ret()).given(a.has(1), b.has(8))),
			fn(float32(), retF32, k -> code(block(vaddss(XMM0, k, k)).ret())),
			fn(float32(), out(f32), retVoid, (k, b) -> code(block(vxorps(YMM4, YMM4, YMM4), vaddss(XMM4, XMM4, k), vmovups(ymmword(b, 0), YMM4)).ret()).given(b.has(8))))) asm(f);
		// managed mode reads the same lanes as undefined
		try (var arena = java.lang.foreign.Arena.ofConfined()) {
			var seg = arena.allocate(64);
			assertThrows(AsmFault.class, () -> Managed.link(fn(float32(), out(i32), retVoid, (k, b) -> code(block(vmovdqu(ymmword(b, 0), YMM0)).ret()).given(b.has(8)))).call(1f, seg));
		}
	}
	static Straight vmovaps0() { return vxorps(YMM3, YMM3, YMM3); }
	/** Each of these was once accepted by a mistaken copy of the verifier and no test of the project noticed; the program is refused for the stated reason. */
	@Test void mistakesThatNeededALongRandomRun() {
		var index = "nothing is known about the index";
		// a count cut to 32 bits is still the count only while it is below 2^32
		refused(index, fn(in(i64), len(), retI64, (a, n) -> { var bad = new Label("bad"); var ok = new Label("ok"); return code(
			block(mov(R11, 1L << 32), mov(R10, n)).when(cmp(n, R11), A, bad).orElse(ok),
			block(ok, mov(R10D, R10D), mov(RAX, qword(a, R10, -1))).ret(), block(bad).trap()).given(a.has(n), n.atLeast(1)); }));
		// a sign-extended int is not the number it came from
		refused(index, fn(in(i64), len(), retI64, (a, n) -> code(block(mov(R10, n), movsxd(R10, R10D), mov(RAX, qword(a, R10, -1))).ret()).given(a.has(n), n.atLeast(1))));
		// inc keeps the carry flag of the compare before it: no condition that reads carry may be taken for a statement about the incremented number
		for (var c : List.of(BE, B, A, AE, L, LE, G, GE)) refused("", fn(in(i64), len(), retI64, (p, n) -> { var ok = new Label("ok"); var bad = new Label("bad"); return code(
			block(mov(R10, n), mov(RAX, 0L), cmp(RAX, 1), inc(R10)).whenFlags(c, ok).orElse(bad), block(ok, mov(RAX, qword(p, R10))).ret(), block(bad).trap()).given(p.has(1)); }));
		// the distance between pointers into two DIFFERENT buffers is not a number, it is made of two addresses
		refused("may be a pointer", fn(in(i64), in(i64), retI64, (p, q) -> code(block(mov(RAX, p), sub(RAX, q)).ret()).given(p.has(4), q.has(4))));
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
