package j2asm;

import java.lang.foreign.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.*;
import static j2asm.Asm.*;
import static j2asm.Cond.*;
import static j2asm.R32.*;
import static j2asm.R64.*;
import static j2asm.RulesTest.refused;
import static j2asm.Xmm.*;
import static j2asm.Ymm.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

/** Five and six parameters. Windows leaves the last two on the stack; they must reach the body, the contract, the hidden trap argument and the native files like the first four, and the verifier must follow them the same way. */
class ManyParametersTest {
	static Object call(Object f, Object... x) {
		return x.length == 5 ? Asm.<Call5<Object, Object, Object, Object, Object, Object>>as(f).call(x[0], x[1], x[2], x[3], x[4]) : Asm.<Call6<Object, Object, Object, Object, Object, Object, Object>>as(f).call(x[0], x[1], x[2], x[3], x[4], x[5]);
	}
	/** A function that gives back parameter j (a float twice over), with k = 2 through registers it has to save. */
	static Fn<?> pick(List<P<?, ?>> params, int j, int k) {
		return params.get(j).kind == Kind.FLOAT32 ? new Fn<>(params, retF32, x -> { var v = (Xmm) x[j]; return code(block(vaddss(XMM0, v, v)).ret()).saving(k > 1 ? new R64[] { RBX } : new R64[0]); })
			: new Fn<>(params, retI64, x -> { var v = (Num) x[j]; return k < 2 ? code(block(mov(RAX, v)).ret()) : code(block(mov(RBX, v), mov(R12, RBX), mov(RAX, R12)).ret()).saving(RBX, RSI, R12); });
	}
	@Test void everyPlaceAndKind() {
		for (var n = 5; n <= 6; n++) for (var mask = 0; mask < 1 << n; mask++) {
			var params = new ArrayList<P<?, ?>>(); var args = new Object[n];
			for (var i = 0; i < n; i++) { var isFloat = (mask >> i & 1) != 0; params.add(isFloat ? float32() : int64()); args[i] = isFloat ? (Object) (i + 1.5f) : (Object) ((i + 1L) * 0x1_0000_0001L); }
			try (var jit = new Jit()) {
				for (var j = 0; j < n; j++) for (var k = 1; k <= 2; k++) {
					var f = pick(params, j, k); var want = args[j] instanceof Float x ? (Object) (x * 2) : args[j];
					assertEquals(want, call(jit.link(f), args), "argument " + (j + 1) + " of " + Arrays.toString(args));
					assertEquals(want, call(jit.linkCritical(f), args)); assertEquals(want, call(Managed.link(f), args));
				}
			}
		}
	}
	@Test void whereTheyLie() {
		var ints = Collections.<P<?, ?>>nCopies(6, int64()); var mixed = List.<P<?, ?>>of(int64(), float32(), int64(), int64(), float32(), int64());
		assertEquals(List.of(RCX, RDX, R8, R9, R10, R11), Abi.WIN64.assign(ints)); assertEquals(List.of(RDI, RSI, RDX, RCX, R8, R9), Abi.SYSV.assign(ints));
		assertEquals(List.of(RCX, XMM1, R8, R9, XMM4, R11), Abi.WIN64.assign(mixed)); assertEquals(List.of(RDI, XMM0, RSI, RDX, XMM1, RCX), Abi.SYSV.assign(mixed));
		Fn<?> f = pick(mixed, 0, 2);
		var windows = asm(f, Abi.WIN64).gas("f"); assertTrue(windows.startsWith(".intel_syntax noprefix\n.text\n.globl f\nf:\n\tvmovss xmm4, dword ptr [rsp+40]\n\tmov r11, qword ptr [rsp+48]\n\tpush rbx\n"), windows);
		assertFalse(asm(f, Abi.SYSV).gas("f").contains("[rsp")); assertEquals(0, asm(f, Abi.WIN64).raw());
		assertEquals(Set.of(Feature.AVX), asm(f, Abi.WIN64).needs(), "the load of a float argument needs it"); assertEquals(Set.of(), asm(f, Abi.SYSV).needs());
		assertEquals(List.of(40, 40, 48, 56), List.of(Abi.WIN64.trapCell(1), Abi.WIN64.trapCell(4), Abi.WIN64.trapCell(5), Abi.WIN64.trapCell(6))); assertEquals(8, Abi.SYSV.trapCell(6));
	}
	/** The sum, or a trap when the last argument is 99; the trap's own argument lies behind the declared ones, below whatever was pushed. */
	static Fn<Call5<Long, Float, Long, Long, Long, Long>> five(R64... saved) {
		return fn(int64(), float32(), int64(), int64(), int64(), retI64, (a, x, b, c, d) -> {
			var bad = new Label("bad"); var ok = new Label("ok");
			return code(block(mov(RAX, a), add(RAX, b)).when(cmp(d, 99), E, bad).orElse(ok), block(ok, add(RAX, c), add(RAX, d)).ret(), block(bad).trap()).saving(saved);
		});
	}
	static Fn<Call6<Long, Long, Long, Long, Long, Long, Long>> six(R64... saved) {
		return fn(int64(), int64(), int64(), int64(), int64(), int64(), retI64, (a, b, c, d, e, f) -> {
			var bad = new Label("bad"); var ok = new Label("ok");
			return code(block(mov(RAX, a), add(RAX, b)).when(cmp(f, 99), E, bad).orElse(ok), block(ok, add(RAX, c), add(RAX, d), add(RAX, e), add(RAX, f), dec(f), add(RAX, f)).ret(), block(bad).trap()).saving(saved);
		});
	}
	@Test void trapsAndSavedRegisters() {
		for (var saved : List.of(new R64[0], new R64[] { RBX }, new R64[] { RBX, R12, RSI, RDI, R15 })) try (var jit = new Jit()) {
			for (var critical : List.of(false, true)) {
				var f = critical ? jit.linkCritical(five(saved)) : jit.link(five(saved)); var g = critical ? jit.linkCritical(six(saved)) : jit.link(six(saved));
				for (var i = 0L; i < 8_000; i++) {
					assertEquals(111 + i % 90, f.call(1L, 5f, 10L, 100L, i % 90)); assertTrue(assertThrows(AsmTrap.class, () -> f.call(1L, 5f, 10L, 100L, 99L)).getMessage().contains("bad"));
					assertEquals(11111 + 2 * (i % 90) - 1, g.call(1L, 10L, 100L, 1000L, 10000L, i % 90)); assertThrows(AsmTrap.class, () -> g.call(1L, 10L, 100L, 1000L, 10000L, 99L));
				}
			}
		}
		assertThrows(AsmTrap.class, () -> Managed.link(six()).call(1L, 2L, 3L, 4L, 5L, 99L)); assertEquals(28L, Managed.link(six(RBX)).call(1L, 2L, 3L, 4L, 5L, 7L));
	}
	/** out[i] = a[i] + b[i] + c[i] + d[i]: five buffers and a count, so on Windows the buffer that is written to and the count come from the stack. */
	static Fn<Call6<MemorySegment, MemorySegment, MemorySegment, MemorySegment, MemorySegment, Long, Void>> sumOfFour() {
		return fn(in(f32), in(f32), in(f32), in(f32), out(f32), len(), retVoid, (a, b, c, d, o, n) -> {
			var head = new Label("head"); var more = new Label("more"); var tail = new Label("tail"); var one = new Label("one"); var done = new Label("done"); R64 i = RAX, end = RBX;
			return code(
				block(xor(EAX, EAX)).jmp(head),
				block(head, lea(end, i, 8)).when(cmp(end, n), A, tail).orElse(more),
				block(more, vmovups(YMM0, ymmword(a, i)), vaddps(YMM0, YMM0, ymmword(b, i)), vaddps(YMM0, YMM0, ymmword(c, i)), vaddps(YMM0, YMM0, ymmword(d, i)), vmovups(ymmword(o, i), YMM0), add(i, 8)).jmp(head),
				block(tail).when(cmp(i, n), AE, done).orElse(one),
				block(one, vmovss(XMM0, dword(a, i)), vaddss(XMM0, XMM0, dword(b, i)), vaddss(XMM0, XMM0, dword(c, i)), vaddss(XMM0, XMM0, dword(d, i)), vmovss(dword(o, i), XMM0), inc(i)).jmp(tail),
				block(done).ret()
			).given(a.has(n), b.has(n), c.has(n), d.has(n), o.has(n)).saving(RBX);
		});
	}
	@Test void buffersAndTheContract() {
		try (var jit = new Jit(); var arena = Arena.ofConfined()) {
			var f = jit.link(sumOfFour()); var m = Managed.link(sumOfFour());
			for (var n : new int[] { 0, 1, 7, 8, 9, 40, 61 }) for (var g : List.of(f, m)) {
				var s = new MemorySegment[4]; for (var k = 0; k < 4; k++) s[k] = JitTest.floats(arena, n, k + 1);
				var o = arena.allocate(JAVA_FLOAT, n + 1L); o.setAtIndex(JAVA_FLOAT, n, -7);
				g.call(s[0], s[1], s[2], s[3], o, (long) n);
				for (var i = 0; i < n; i++) assertEquals(i % 10 * 10f, o.getAtIndex(JAVA_FLOAT, i)); assertEquals(-7, o.getAtIndex(JAVA_FLOAT, n));
			}
			var a = JitTest.floats(arena, 8, 1);
			for (var g : List.of(f, m)) {
				assertTrue(assertThrows(IllegalArgumentException.class, () -> g.call(a, a, a, a, a.asSlice(0, 28), 8L)).getMessage().contains("argument 5 must hold 8"));
				assertTrue(assertThrows(IllegalArgumentException.class, () -> g.call(a, a, a, a, a, -1L)).getMessage().contains("argument 6 is a count"));
				assertTrue(assertThrows(IllegalArgumentException.class, () -> g.call(a, a, a, a, a.asReadOnly(), 8L)).getMessage().contains("argument 5 is written to"));
				assertTrue(assertThrows(NullPointerException.class, () -> g.call(a, a, a, a, null, 8L)).getMessage().contains("argument 5"));
			}
			assertThrows(IllegalArgumentException.class, () -> f.call(a, a, a, a, MemorySegment.ofArray(new float[8]), 8L));
		}
	}
	/** Java arrays, whose addresses the JVM puts on the stack itself: many calls, with the collector moving the arrays in between. */
	@Test void arraysWhenCritical() {
		try (var jit = new Jit()) {
			var f = jit.linkCritical(sumOfFour()); var trash = new Object[64];
			for (var t = 0; t < 30_000; t++) {
				var n = t % 40; var a = new float[n]; var o = new float[n]; Arrays.fill(a, t % 100); trash[t & 63] = new byte[10_000];
				var s = MemorySegment.ofArray(a); f.call(s, s, s, s, MemorySegment.ofArray(o), (long) n);
				for (var x : o) if (x != t % 100 * 4f) fail("call " + t + ": " + Arrays.toString(o));
			}
		}
	}
	/** What is refused for a buffer in the first place is refused for one that comes fifth or sixth, on both systems and for the same reason. */
	@Test void aPointerFromTheStackIsFollowed() {
		refused("a pointer is stored", fn(int64(), int64(), int64(), int64(), out(i64), retVoid, (a, b, c, d, p) -> code(block(mov(qword(p, 0), p)).ret()).given(p.has(4))));
		refused("a pointer is stored", fn(out(i64), int64(), int64(), int64(), int64(), in(i64), retVoid, (o, b, c, d, e, p) -> code(block(mov(qword(o, 0), p)).ret()).given(o.has(4), p.has(4))));
		refused("is stored to memory", fn(int64(), int64(), int64(), int64(), int64(), out(i64), retVoid, (a, b, c, d, e, p) -> code(block(imul(RAX, p, 1), mov(qword(p, 1), RAX)).ret()).given(p.has(4))));
		refused("may be a pointer", fn(int64(), int64(), int64(), int64(), in(i64), retI64, (a, b, c, d, p) -> code(block(mov(RAX, p)).ret()).given(p.has(4))));
		refused("may be a pointer", fn(int64(), int64(), int64(), int64(), int64(), in(i64), retI64, (a, b, c, d, e, p) -> code(block(mov(RAX, p), shr(RAX, 3)).ret()).given(p.has(4))));
		refused("may be a pointer", fn(int64(), int64(), int64(), int64(), in(i64), in(i64), retI64, (a, b, c, d, p, q) -> code(block(mov(RAX, p), sub(RAX, q)).ret()).given(p.has(4), q.has(4))));
		refused("moved into a vector register", fn(int64(), int64(), int64(), int64(), in(i64), retVoid, (a, b, c, d, p) -> code(block(mov(RAX, p), vmovd(XMM0, EAX)).ret()).given(p.has(4))));
		refused("moved into a vector register", fn(int64(), int64(), int64(), int64(), int64(), in(i64), retVoid, (a, b, c, d, e, p) -> code(block(mov(RAX, p), shr(RAX, 32), vmovd(XMM0, EAX)).ret()).given(p.has(4))));
		// overwritten, then used
		refused("holds a number", fn(int64(), int64(), int64(), int64(), in(i64), retI64, (a, b, c, d, p) -> code(block(mov(p, 4096L), mov(RAX, qword(p, 0))).ret()).given(p.has(4))));
		refused("holds a number", fn(int64(), int64(), int64(), int64(), int64(), in(i64), retI64, (a, b, c, d, e, p) -> code(block(mov(p, e), mov(RAX, qword(p, 0))).ret()).given(p.has(4))));
		refused("points into argument 6, not into argument 5", fn(int64(), int64(), int64(), int64(), in(i64), in(i64), retI64, (a, b, c, d, p, q) -> code(block(mov(p, q), mov(RAX, qword(p, 0))).ret()).given(p.has(4), q.has(4))));
		refused("holds an unknown value", fn(int64(), int64(), int64(), in(i64), int64(), in(i64), retI64, (a, b, c, o, e, p) -> code(block(mov(p, qword(o, 0)), mov(RAX, qword(p, 0))).ret()).given(o.has(1), p.has(4))));
		// its bounds
		refused("no declared length", fn(int64(), int64(), int64(), int64(), in(i64), retI64, (a, b, c, d, p) -> code(block(mov(RAX, qword(p, 0))).ret())));
		refused("element 4 of 4", fn(int64(), int64(), int64(), int64(), int64(), in(i64), retI64, (a, b, c, d, e, p) -> code(block(mov(RAX, qword(p, 4))).ret()).given(p.has(4))));
		refused("may run past the end of argument 5", fn(int64(), int64(), int64(), int64(), in(i64), len(), retI64, (a, b, c, d, p, n) -> code(block(mov(RAX, qword(p, n))).ret()).given(p.has(n))));
		refused("nothing is known about the index", fn(in(i64), int64(), int64(), int64(), in(i64), len(), retI64, (o, b, c, d, p, n) -> code(block(mov(n, qword(o, 0)), mov(RAX, qword(p, n, -1))).ret()).given(o.has(1), p.has(n), n.atLeast(1))));
		refused("declared in(..)", fn(int64(), int64(), int64(), int64(), in(i64), retVoid, (a, b, c, d, p) -> code(block(mov(new Operand.Write64(new Addr(p.reg(), null, 1, 0, p.region())), 5)).ret()).given(p.has(4))));
		refused("holds only its lowest lane", fn(out(f32), int64(), int64(), int64(), float32(), retVoid, (o, b, c, d, k) -> code(block(vmovups(xmmword(o, 0), k)).ret()).given(o.has(4))));
	}
	/** A register that is free on one system and holds an argument on the other: what is written there by its own name may not be read as the argument, on both systems. */
	@Test void plainNamesOfTakenRegisters() {
		var r10 = "reads argument 5, but on Windows that lives in r10"; var r11 = "reads argument 6, but on Windows that lives in r11";
		refused(r10, fn(int64(), int64(), int64(), int64(), int64(), retI64, (a, b, c, d, e) -> code(block(mov(R10, 1L), mov(RAX, e)).ret())));
		refused(r10, fn(in(i64), int64(), int64(), int64(), len(), retI64, (p, b, c, d, n) -> code(block(xor(R10D, R10D), mov(RAX, n)).ret())));
		refused("reads r10 by that name, and on Windows argument 5 is in it", fn(int64(), int64(), int64(), int64(), int64(), retI64, (a, b, c, d, e) -> { var l = new Label("l"); return code(block(mov(RAX, e)).when(sub(R10, 1), E, l).orElse(l), block(l).ret()); }));
		refused(r11, fn(int64(), int64(), int64(), int64(), float32(), int64(), retI64, (a, b, c, d, e, f) -> code(block(on(cmp(a, b), cmov(G, R11, a)), mov(RAX, f)).ret())));
		refused("reads argument 5, but on Windows that lives in xmm4", fn(int64(), int64(), int64(), int64(), float32(), retF32, (a, b, c, d, k) -> code(block(vxorps(YMM4, YMM4, YMM4), vaddss(XMM0, k, k)).ret())));
		refused("reads argument 6, but on Windows that lives in xmm5", fn(float32(), float32(), float32(), float32(), float32(), float32(), retF32, (a, b, c, d, e, f) -> code(block(vxorps(XMM5, XMM5, XMM5), vaddss(XMM0, f, f)).ret())));
		refused("reads argument 2, but on Linux that lives in rsi", fn(int64(), int64(), int64(), int64(), int64(), retI64, (a, b, c, d, e) -> code(block(mov(RSI, e), mov(RAX, b)).ret()).saving(RSI)));
		refused("reads argument 2, but on Linux that lives in rdi", fn(float32(), int64(), int64(), int64(), int64(), retI64, (k, b, c, d, e) -> code(block(xor(EDI, EDI), mov(RAX, b)).ret()).saving(RDI)));
		// through the name in the lambda they may be written; r11 is free with five parameters, the general registers when the fifth is a float, saved ones always, and any of them when the argument is done with
		for (var f : List.<Fn<?>>of(
			fn(int64(), int64(), int64(), int64(), int64(), int64(), retI64, (a, b, c, d, e, g) -> code(block(mov(RAX, e), mov(R10, 5L), mov(R11, R10), add(RAX, R11)).ret())),
			fn(int64(), int64(), int64(), int64(), int64(), int64(), retI64, (a, b, c, d, e, g) -> code(block(dec(e), inc(g), mov(RAX, e), add(RAX, g)).ret())),
			fn(int64(), int64(), int64(), int64(), int64(), retI64, (a, b, c, d, e) -> code(block(mov(R11, e), mov(RAX, R11)).ret())),
			fn(int64(), int64(), int64(), int64(), float32(), retI64, (a, b, c, d, k) -> code(block(mov(R10, a), mov(RAX, R10)).ret())),
			fn(int64(), int64(), int64(), int64(), int64(), int64(), retI64, (a, b, c, d, e, g) -> code(block(mov(RBX, g), mov(RAX, RBX)).ret()).saving(RBX)))) for (var abi : Abi.values()) asm(f, abi);
	}
	/** A C program, compiled by clang, calls the assembler file through its header. Skipped when clang is not on PATH. */
	@Test void calledFromC() throws Exception {
		var dir = Files.createTempDirectory("j2asm");
		Fn<?> weigh = fn(int64(), int64(), int64(), int64(), int64(), int64(), retI64, (a, b, c, d, e, f) -> code(block(mov(RBX, e), imul(RBX, RBX, 5), imul(RAX, f, 6), add(RAX, RBX), add(RAX, a), sub(RAX, d)).ret()).saving(RBX));
		Fn<?> mixed = fn(in(f32), int64(), int64(), len(), float32(), float32(), retF32, (p, b, c, n, x, y) -> code(block(vmovss(XMM3, dword(p, 0)), vaddss(XMM3, XMM3, x), vsubss(XMM0, XMM3, y)).ret()).given(p.has(n), n.atLeast(1)));
		var files = new NativeFiles(Abi.host()).function("weigh", "weigh", weigh).function("mixed", "mixed", mixed).function("sum_of_four", "sumOfFour", sumOfFour());
		Files.writeString(dir.resolve("f.s"), files.asm()); Files.writeString(dir.resolve("f.h"), files.header());
		Files.writeString(dir.resolve("m.c"), String.join("\n", "#include <stdio.h>", "#include \"f.h\"", "int main(void) {", "float a[11], o[12]; for (int i = 0; i < 11; i++) a[i] = i; o[11] = -1;", "sum_of_four(a, a, a, a, o, 11);",
			"int ok = weigh(1, 2, 3, 4, 50, 700) == 4447 && mixed(a + 3, 2, 3, 4, 10.5f, 0.25f) == 13.25f && o[11] == -1; for (int i = 0; i < 11; i++) ok &= o[i] == 4 * i;", "puts(ok ? \"right\" : \"wrong\"); return ok ? 0 : 1; }"));
		assumeTrue(OracleTest.run(dir, "clang", "--version") == 0, "no clang");
		assertEquals(0, OracleTest.run(dir, "clang", "-O1", "-mavx", "m.c", "f.s", "-o", "m.exe"), () -> OracleTest.log(dir));
		assertEquals(0, OracleTest.run(dir, dir.resolve("m.exe").toString()), () -> OracleTest.log(dir));
	}
}
