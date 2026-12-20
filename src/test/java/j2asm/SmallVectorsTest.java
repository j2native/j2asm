package j2asm;

import java.lang.foreign.*;
import java.lang.reflect.Modifier;
import java.util.*;
import org.junit.jupiter.api.Test;
import static j2asm.Asm.*;
import static j2asm.R32.*;
import static j2asm.R64.*;
import static j2asm.RulesTest.refused;
import static j2asm.Xmm.*;
import static j2asm.Ymm.*;
import static org.junit.jupiter.api.Assertions.*;

/** The vector instructions for bytes and 16-bit numbers: what must be refused. What they compute is compared with the processor in ProcessorTest. */
class SmallVectorsTest {
	/** Ways for a value in ymm0 to go on to ymm1. */
	static List<Straight> onwards() {
		var out = new ArrayList<Straight>();
		for (var v : V.values()) if (v.integer()) { out.add(new Op.Arith(v, YMM1, YMM0, YMM0)); out.add(new Op.Arith(v, XMM1, XMM0, XMM0)); }
		for (var v : VShift.values()) out.add(new Op.ShiftV(v, YMM1, YMM0, 4));
		for (var v : Widening.values()) { out.add(new Op.Widen(v, XMM1, XMM0)); out.add(new Op.Widen(v, YMM1, XMM0)); }
		out.addAll(List.of(vperm2i128(YMM1, YMM0, YMM0, 0x20), vpshufd(YMM1, YMM0, 0xE4), vpshufd(XMM1, XMM0, 0), vpbroadcastb(YMM1, XMM0), vpbroadcastw(XMM1, XMM0), vmovq(XMM1, XMM0)));
		out.removeIf(s -> s instanceof Op.Arith i && i.op() == V.VPXOR); // xor with itself is zero, whatever went in
		return out;
	}
	/** An address, whole or worked on, may not enter a vector register, so no instruction there has to follow one. */
	@Test void noPointerGetsIn() {
		var why = "a pointer is moved into a vector register";
		for (var next : onwards()) {
			refused(why, fn(out(i64), retVoid, p -> code(block(mov(R10, p), vmovq(XMM0, R10), next, vmovq(qword(p, 0), XMM1)).ret()).given(p.has(4))));
			refused(why, fn(in(i64), retI64, p -> code(block(mov(R10, p), vmovq(XMM0, R10), next, vmovq(RAX, XMM1)).ret()).given(p.has(4))));
		}
		refused("vmovq xmm0, r10: " + why, fn(in(i8), retVoid, p -> code(block(mov(R10, p), vmovq(XMM0, R10)).ret()).given(p.has(1))));
		refused(why, fn(in(i8), retVoid, p -> code(block(mov(R10, p), shr(R10, 3), vmovq(XMM0, R10)).ret()).given(p.has(1))));
		refused(why, fn(in(i8), retVoid, p -> code(block(lea(R10, p, 1), vmovq(XMM0, R10)).ret()).given(p.has(1))));
		refused(why, fn(in(i8), retVoid, p -> code(block(mov(R10, p), not(R10), imul(R10, 3), vmovq(XMM0, R10)).ret()).given(p.has(1))));
		refused(why, fn(in(i8), in(i8), retVoid, (p, q) -> code(block(mov(R10, p), sub(R10, q), vmovq(XMM0, R10)).ret()).given(p.has(1), q.has(1)))); // two buffers: not a distance
		// on one path only
		refused(why, fn(in(i8), int64(), retVoid, (p, n) -> { var a = new Label("a"); var b = new Label("b"); return code(block(mov(R10, n)).when(cmp(n, 0), Cond.E, b).orElse(a), block(a, mov(R10, p)).jmp(b), block(b, vmovq(XMM0, R10)).ret()).given(p.has(1)); }));
		try (var arena = Arena.ofConfined()) {
			var s = arena.allocate(64);
			assertTrue(assertThrows(AsmFault.class, () -> Managed.link(fn(out(i64), retVoid, p -> code(block(mov(R10, p), vmovq(XMM0, R10), vmovq(qword(p, 0), XMM0)).ret()).given(p.has(4)))).call(s)).getMessage().contains("moves a pointer into a vector register"));
			assertThrows(AsmFault.class, () -> Managed.link(fn(in(i64), retI64, p -> code(block(mov(R10, p), shr(R10, 1), vmovq(XMM0, R10), vmovq(RAX, XMM0)).ret()).given(p.has(4)))).call(s));
			// the distance between two places of one buffer is a number, and so is what comes back
			Fn<Call1<MemorySegment, Long>> distance = fn(in(i64), retI64, p -> code(block(lea(R10, p, 24), sub(R10, p), vmovq(XMM0, R10), vpaddd(XMM0, XMM0, XMM0), vmovq(RAX, XMM0)).ret()).given(p.has(4)));
			assertEquals(48L, Managed.link(distance).call(s));
			try (var jit = new Jit()) { assertEquals(48L, jit.link(distance).call(s)); }
		}
	}
	/** Above a float parameter nothing was written: every instruction that reads further than the lowest lane is refused, the three that do not are allowed. */
	@Test void lanesNobodyWrote() {
		for (var next : onwards()) {
			var reads = !(next instanceof Op.SpreadX) && !(next instanceof Op.Widen w && w.op() == Widening.VPMOVZXBD && !w.d().wide());
			Fn<?> f = fn(float32(), out(i8), retVoid, (k, b) -> code(block(next, vmovdqu(xmmword(b, 0), XMM1)).ret()).given(b.has(16)));
			if (reads) refused("holds only its lowest lane", f); else for (var abi : Abi.values()) asm(f, abi);
			refused("mm0 is read before", fn(out(i8), retVoid, b -> code(block(next, vmovdqu(xmmword(b, 0), XMM1)).ret()).given(b.has(16))));
		}
		refused("holds only its lowest lane", fn(float32(), retI64, k -> code(block(vmovq(RAX, k)).ret())));
		refused("holds only its lowest lane", fn(float32(), out(i8), retVoid, (k, b) -> code(block(vmovq(qword(b, 0), k)).ret()).given(b.has(8))));
		refused("holds only its lowest lane", fn(float32(), in(i8), out(i8), retVoid, (k, a, b) -> code(block(vmovdqu(YMM1, ymmword(a, 0)), vperm2i128(YMM1, YMM1, YMM0, 0x20), vmovdqu(ymmword(b, 0), YMM1)).ret()).given(a.has(32), b.has(32))));
		refused("holds only its lowest lane", fn(float32(), in(i8), out(i8), retVoid, (k, a, b) -> code(block(vpaddb(YMM1, YMM0, ymmword(a, 0)), vmovdqu(ymmword(b, 0), YMM1)).ret()).given(a.has(32), b.has(32))));
		refused("xmm0 is read before", fn(int64(), retI64, n -> code(block(vmovq(RAX, XMM0)).ret())));
		refused("r10 is read before", fn(int64(), retI64, n -> code(block(vmovq(XMM0, R10), vmovq(RAX, XMM0)).ret())));
	}
	@Test void constantsOutsideTheirRange() {
		for (var n : new int[] { 0, 16, -1 }) assertThrows(AsmError.class, () -> vpsraw(YMM0, YMM0, n));
		for (var n : new int[] { 0, 32, 255 }) assertThrows(AsmError.class, () -> vpslld(XMM0, XMM0, n));
		for (var n : new int[] { -1, 256 }) { assertThrows(AsmError.class, () -> vpshufd(XMM0, XMM0, n)); assertThrows(AsmError.class, () -> vperm2i128(YMM0, YMM0, YMM0, n)); }
		assertThrows(AsmError.class, () -> new Op.WidenLoad(Widening.VPMOVZXBW, YMM0, new Operand.Write64(new Addr(RCX, null, 1, 0, null))));
	}
	@Test void whatTheProcessorNeeds() {
		assertEquals(Set.of(Feature.AVX), asm(fn(in(i8), retVoid, p -> code(block(vpmovzxbw(XMM0, qword(p, 0)), vpsrlw(XMM0, XMM0, 1), vpmaddwd(XMM0, XMM0, XMM0), vpshufd(XMM0, XMM0, 1), vpackuswb(XMM0, XMM0, XMM0), vmovq(RAX, XMM0)).ret()).given(p.has(8)))).needs());
		for (var op : List.of(vpmovzxbw(YMM0, XMM0), vpsrlw(YMM0, YMM0, 1), vpmaddwd(YMM0, YMM0, YMM0), vpshufd(YMM0, YMM0, 1), vperm2i128(YMM0, YMM0, YMM0, 1), vpbroadcastb(XMM0, XMM0), vpbroadcastw(XMM0, XMM0))) assertEquals(Feature.AVX2, ((Op) op).needs());
	}
	/** Every factory makes the instruction it is named after. */
	@Test void namesAreTheMnemonics() throws Exception {
		var at = new Addr(RCX, null, 1, 0, null); var n = 0;
		for (var m : VecOps.class.getDeclaredMethods()) {
			if (!Modifier.isPublic(m.getModifiers())) continue;
			var types = m.getParameterTypes(); var args = new Object[types.length];
			for (var i = 0; i < types.length; i++) args[i] = List.of(YMM2, XMM2, EAX, RAX, 1, new Operand.Write8(at), new Operand.Write16(at), new Operand.Write32(at), new Operand.Write64(at), new Operand.WriteV<>(at)).stream()
				.filter(fits(types[i])).findFirst().orElseThrow();
			var text = Print.line((Op) m.invoke(null, args));
			assertTrue(text.startsWith(m.getName() + " "), m + " made " + text);
			n++;
		}
		assertTrue(n > 80, "only " + n);
	}
	static java.util.function.Predicate<Object> fits(Class<?> t) { return t == int.class ? x -> x instanceof Integer : t::isInstance; }
}
