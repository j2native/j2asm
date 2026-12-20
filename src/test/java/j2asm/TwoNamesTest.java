package j2asm;

import java.lang.foreign.MemorySegment;
import java.util.*;
import java.util.function.BiFunction;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import static j2asm.Asm.*;
import static j2asm.Cond.*;
import static j2asm.R32.*;
import static j2asm.R64.*;
import static j2asm.RulesTest.refused;
import static j2asm.Xmm.*;
import static j2asm.Ymm.*;
import static org.junit.jupiter.api.Assertions.*;

/** A register that holds a parameter, written under one name and read under the other: refused for both systems, whichever this one is, and a fault in managed mode. Whatever never reads a lost value stays allowed. */
class TwoNamesTest {
	static void accepted(Fn<?> f) { for (var abi : Abi.values()) asm(f, abi); }
	/** The same answer on this processor and in managed mode of both systems. */
	static void gives(long want, Fn<Call2<Long, Long, Long>> f, long a, long b) {
		accepted(f); for (var abi : Abi.values()) assertEquals(want, Managed.link(f, 1000, abi).call(a, b)); try (var jit = new Jit()) { assertEquals(want, jit.link(f).call(a, b)); }
	}
	static void faults(String why, Fn<Call2<Long, Long, Long>> f, long a, long b) {
		refused(why, f); for (var abi : Abi.values()) { var e = assertThrows(AsmFault.class, () -> Managed.link(f, 1000, abi).call(a, b)); assertTrue(e.getMessage().contains(why), e.getMessage()); }
	}
	/** Once this gave b on Windows and 5 on Linux. */
	@Test void aSavedRegisterThatHoldsAnArgumentElsewhere() {
		faults("mov rax, rsi reads argument 2, but on Linux that lives in rsi, and ", fn(int64(), int64(), retI64, (a, b) -> code(block(mov(RSI, 5L), mov(RAX, b)).ret()).saving(RSI)), 1, 7);
		refused("'l: mov rsi, 5' has written something else there", fn(int64(), int64(), retI64, (a, b) -> code(block(new Label("l"), mov(RSI, 5L), mov(RAX, b)).ret()).saving(RSI)));
		gives(5, fn(int64(), int64(), retI64, (a, b) -> code(block(mov(RSI, 5L), mov(RAX, RSI)).ret()).saving(RSI)), 1, 7);            // the argument is never read
		gives(12, fn(int64(), int64(), retI64, (a, b) -> code(block(mov(RAX, b), mov(RSI, 5L), add(RAX, RSI)).ret()).saving(RSI)), 1, 7); // it is read before
		gives(9, fn(int64(), int64(), retI64, (a, b) -> code(block(mov(RSI, 5L), mov(b, 9L), mov(RAX, b)).ret()).saving(RSI)), 1, 7);    // it is written again
		faults("reads rsi by that name, and on Linux argument 2 is in it", fn(int64(), int64(), retI64, (a, b) -> code(block(mov(RSI, 5L), mov(b, 9L), mov(RAX, RSI)).ret()).saving(RSI)), 1, 7); // and the other value is gone
	}
	/** The read stands before the write, and comes after it when the loop runs again. */
	@Test void roundALoop() {
		faults("add rax, rsi reads argument 2", fn(int64(), int64(), retI64, (a, b) -> {
			var loop = new Label("loop"); var done = new Label("done");
			return code(block(xor(EAX, EAX), mov(R10, 2L)).jmp(loop), block(loop, add(RAX, b), mov(RSI, 5L)).when(dec(R10), NE, loop).orElse(done), block(done).ret()).saving(RSI);
		}), 1, 7);
		gives(19, fn(int64(), int64(), retI64, (a, b) -> {
			var loop = new Label("loop"); var done = new Label("done");
			return code(block(xor(EAX, EAX), mov(R10, 2L)).jmp(loop), block(loop, add(RAX, b)).when(dec(R10), NE, loop).orElse(done), block(done, mov(RSI, 5L), add(RAX, RSI)).ret()).saving(RSI);
		}), 1, 7);
	}
	@Test void onOnePathOfTwo() {
		Fn<Call2<Long, Long, Long>> f = fn(int64(), int64(), retI64, (a, b) -> {
			var write = new Label("write"); var read = new Label("read");
			return code(block().when(cmp(a, 0), E, read).orElse(write), block(write, mov(RSI, 5L)).jmp(read), block(read, mov(RAX, b)).ret()).saving(RSI);
		});
		faults("reads argument 2, but on Linux", f, 1, 7);
		for (var abi : Abi.values()) assertEquals(7L, Managed.link(f, 1000, abi).call(0L, 7L)); // the path that does not write
		for (var a : new long[] { 0, 1 }) gives(a == 0 ? 7 : 5, fn(int64(), int64(), retI64, (x, b) -> {
			var write = new Label("write"); var read = new Label("read");
			return code(block().when(cmp(x, 0), E, read).orElse(write), block(write, mov(RSI, 5L), mov(RAX, RSI)).ret(), block(read, mov(RAX, b)).ret()).saving(RSI);
		}), a, 7);
	}
	@Test void everyRegisterAParameterMayHave() {
		for (var r : List.of(RCX, RDX, R8, R9, R10, R11, RDI, RSI)) {
			refused("has written something else there", fn(int64(), int64(), int64(), int64(), int64(), int64(), retI64, (a, b, c, d, e, f) -> code(block(mov(r, 5L), mov(RAX, a), add(RAX, b), add(RAX, c), add(RAX, d), add(RAX, e), add(RAX, f)).ret()).saving(RSI, RDI)));
			refused("has written something else there", fn(int64(), int64(), int64(), int64(), int64(), int64(), retI64, (a, b, c, d, e, f) -> code(block(mov(R32.values()[r.code()], 5), mov(RAX, a), add(RAX, b), add(RAX, c), add(RAX, d), add(RAX, e), add(RAX, f)).ret()).saving(RSI, RDI)));
			accepted(fn(int64(), int64(), int64(), int64(), int64(), int64(), retI64, (a, b, c, d, e, f) -> code(block(mov(RAX, a), add(RAX, b), add(RAX, c), add(RAX, d), add(RAX, e), add(RAX, f), mov(r, 5L), add(RAX, r)).ret()).saving(RSI, RDI)));
		}
		refused("reads rdx by that name, and on Windows argument 2 is in it", fn(int64(), int64(), int64(), retI64, (a, b, c) -> code(block(mov(RAX, RDX)).ret()))); // argument 2 on Windows, 3 on Linux
		refused("by that name", fn(int64(), int64(), int64(), retI64, (a, b, c) -> code(block(mov(RAX, 1L), xor(b, RDX), mov(RAX, b)).ret())));                  // on Windows that clears b
		accepted(fn(int64(), int64(), int64(), retI64, (a, b, c) -> code(block(xor(b, b), xor(EDX, EDX), mov(RAX, RDX)).ret())));
	}
	@Test void pointersCountsAndFloats() {
		refused("mov rax, qword ptr [rcx] reads argument 1, but on Windows", fn(in(i64), retI64, p -> code(block(mov(RCX, 5L), mov(RAX, qword(p, 0))).ret()).given(p.has(1))));
		refused("reads argument 2, but on Linux that lives in rsi", fn(in(i64), len(), retI64, (p, n) -> { var l = new Label("l"); var m = new Label("m"); return code(block(xor(ESI, ESI)).when(cmp(RSI, n), AE, l).orElse(m), block(m, mov(RAX, qword(p, RSI))).ret(), block(l, mov(RAX, 0L)).ret()).given(p.has(n)).saving(RSI); }));
		accepted(fn(in(i64), len(), retI64, (p, n) -> code(block(mov(RAX, qword(p, 0)), mov(RCX, RAX), mov(RDX, RCX)).ret()).given(p.has(n), n.atLeast(1)))); // the contract is checked before the call: no read
		refused("reads argument 1, but on Windows that lives in xmm0", fn(float32(), float32(), retF32, (x, y) -> code(block(vxorps(YMM0, YMM0, YMM0), vaddss(XMM0, XMM0, x)).ret())));
		refused("reads argument 2, but on Linux that lives in xmm0", fn(int64(), float32(), retF32, (a, k) -> code(block(vmovd(XMM0, EAX(a)), vaddss(XMM0, XMM0, k)).ret())));
		accepted(fn(float32(), float32(), retF32, (x, y) -> code(block(vaddss(XMM0, x, y), vaddss(XMM0, XMM0, y)).ret())));
		accepted(fn(float32(), float32(), retF32, (x, y) -> code(block(vaddss(x, x, y)).ret())));  // the first float is in xmm0 on both systems, so this is the result on both
		accepted(fn(float32(), retF32, x -> code(block().ret())));
		refused("reads xmm0 by that name, and on Linux argument 2 is in it", fn(int64(), float32(), retF32, (a, k) -> code(block().ret())));
		try (var arena = java.lang.foreign.Arena.ofConfined()) {
			Fn<Call2<MemorySegment, Float, Void>> f = fn(out(f32), float32(), retVoid, (p, k) -> code(block(vxorps(XMM0, XMM0, XMM0), vmovss(dword(p, 0), k)).ret()).given(p.has(1)));
			assertThrows(AsmFault.class, () -> Managed.link(f).call(arena.allocate(4), 1f)); refused("xmm0", f);
		}
	}
	private static R32 EAX(Num any) { return R32.EAX; }
	/** What only one system allows is refused there, as ever, and does not keep the other from having it. */
	@Test void forOneSystemOnly() {
		Fn<?> high = fn(float32(), retF32, x -> code(block(vaddss(XMM8, x, x), vaddss(XMM0, XMM8, XMM8)).ret())); asm(high, Abi.SYSV); assertThrows(AsmError.class, () -> asm(high, Abi.WIN64));
		Fn<?> unsaved = fn(int64(), retI64, a -> code(block(mov(RSI, a), mov(RAX, RSI)).ret())); asm(unsaved, Abi.SYSV); assertThrows(AsmError.class, () -> asm(unsaved, Abi.WIN64));
		var e = assertThrows(AsmError.class, () -> asm(fn(int64(), int64(), retI64, (a, b) -> code(block(mov(RSI, 5L), mov(RAX, b)).ret())), Abi.SYSV)); assertTrue(e.getMessage().contains("on Linux"));
	}
	/** The first register that none of these is in: a body may look, and is right when it names every one that is taken. */
	static R64 free(Int64... taken) { return Stream.of(RCX, RDX, R8, R9).filter(r -> Arrays.stream(taken).noneMatch(t -> t.reg() == r)).findFirst().orElseThrow(); }
	static Fn<Call2<Long, Long, Long>> plusFive(BiFunction<Num, Num, R64> choice) {
		return fn(int64(), int64(), retI64, (a, b) -> { var t = choice.apply(a, b); return code(block(mov(t, 5L), mov(RAX, b), add(RAX, t)).ret()).saving(RBP, R12); });
	}
	/** Once the second and the third gave 10 on Windows, where b was in the register they chose, and 12 on Linux. */
	@Test void aRegisterChosenByWhereAParameterLies() {
		gives(12, plusFive((a, b) -> free(a, b)), 1, 7);
		faults("reads argument 2, but on Windows that lives in rdx", plusFive((a, b) -> free(a)), 1, 7);
		for (var other : List.of(RBP, R12, R9)) faults("reads argument 2, but on Windows that lives in rdx", plusFive((a, b) -> a.reg() == RCX ? RDX : other), 1, 7);
		faults("reads argument 2, but on Linux that lives in rsi", fn(int64(), int64(), retI64, (a, b) -> { var t = b.reg() == RSI ? RSI : R9; return code(block(mov(t, 5L), mov(RAX, b), add(RAX, t)).ret()).saving(RSI); }), 1, 7);
		refused("reads argument 2, but on Windows that lives in xmm1", fn(int64(), float32(), retF32, (a, k) -> { var t = k == XMM0 ? XMM2 : XMM1; return code(block(vmovd(t, EAX(a)), vaddss(XMM0, k, k)).ret()); }));
	}
	/** Once this gave 18 on Windows and 19 on Linux, where u was written over t in rcx before t was read. */
	@Test void twoValuesInOneRegister() {
		faults("add rax, rcx: on Linux rcx holds what 'b: mov rcx, 6' has written, which on Windows is in r8, but there this reads rdx",
			fn(int64(), int64(), retI64, (a, b) -> { R64 t = free(a), u = free(a, b); return code(block(mov(RAX, b), mov(t, 5L), mov(u, 6L), add(RAX, t), add(RAX, u)).ret()); }), 1, 7);
		gives(18, fn(int64(), int64(), retI64, (a, b) -> { R64 t = free(a, b), u = free(a, b, t); return code(block(mov(RAX, b), mov(t, 5L), mov(u, 6L), add(RAX, t), add(RAX, u)).ret()); }), 1, 7);
		refused("ret: on Windows rax holds what 'b: mov rax, 5' has written, which on Linux is in r10, but there this reads rax", fn(int64(), int64(), retI64, (a, b) -> code(block(mov(a.reg() == RCX ? RAX : R10, 5L)).ret())));
	}
	/** Registers may differ from one build to the next. Nothing else may: not the number of lines, a constant, a condition, the block that is next, or the contract. */
	@Test void aBodyThatComesOutDifferent() {
		var n = new int[1]; assertTrue(assertThrows(AsmError.class, () -> asm(fn(int64(), retI64, a -> code(n[0]++ % 2 == 0 ? block(mov(RAX, a)).ret() : block(mov(RAX, a), inc(RAX)).ret())))).getMessage().contains("came out different"));
		refused("in block 'b' it has 'mov rax, 1' for Windows and 'mov rax, 2' for Linux. It must give the same lines", fn(int64(), retI64, a -> code(block(mov(RAX, a.reg() == RCX ? 1L : 2L)).ret())));
		refused("in block 'b' it has 'ret' for Windows and 'mov rax, rcx' for Linux", fn(int64(), retI64, a -> { var s = new ArrayList<Straight>(); if (a.reg() != RCX) s.add(mov(RCX, a)); s.add(mov(RAX, RCX)); return code(block(s.toArray(Straight[]::new)).ret()); }));
		refused("it has one contract for Windows and another one for Linux", fn(in(i64), retI64, p -> code(block(mov(RAX, qword(p, 0))).ret()).given(p.has(p.reg() == RCX ? 1 : 2))));
		for (var target : List.of(false, true)) refused(target ? "'jl to block 2 or else 3' for Windows and 'jl to block 3 or else 2' for Linux" : "'jl to block 2 or else 3' for Windows and 'jg to block 2 or else 3' for Linux", fn(int64(), retI64, a -> {
			var one = new Label("one"); var two = new Label("two"); var turned = a.reg() != RCX;
			return code(block(mov(RAX, 1L)).when(cmp(a, 0), turned && !target ? G : L, turned && target ? two : one).orElse(turned && target ? one : two), block(one, mov(RAX, 2L)).ret(), block(two).ret());
		}));
		for (var abi : Abi.values()) for (var managed : List.of(false, true)) { // two lines that are there the first time only, in the body that was going to run: c was lost on Windows
			var once = new ArrayDeque<Straight>(List.of(mov(R8, 5L), mov(R10, R8)));
			Fn<Call3<Long, Long, Long, Long>> f = fn(int64(), int64(), int64(), retI64, (a, b, c) -> { var s = new ArrayList<>(once); once.clear(); s.add(mov(RAX, c)); s.add(add(RAX, R10)); return code(block(s.toArray(Straight[]::new)).ret()); });
			assertTrue(assertThrows(AsmError.class, () -> { if (managed) Managed.link(f, 1000, abi); else asm(f, abi); }).getMessage().contains("came out different"));
		}
	}
}
