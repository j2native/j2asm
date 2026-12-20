package j2asm;

import java.lang.foreign.*;
import java.util.*;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.*;
import static j2asm.Asm.*;
import static j2asm.Cond.*;
import static j2asm.R32.*;
import static j2asm.R64.*;
import static j2asm.Reg16.*;
import static j2asm.Reg8.*;
import static j2asm.RulesTest.refused;
import static j2asm.Xmm.*;
import static j2asm.Ymm.*;
import static org.junit.jupiter.api.Assertions.*;

/** Buffers of bytes and of 16-bit numbers: the index counts elements, an operand may reach several of them, and each access is checked with its own width. */
class SmallElementsTest {
	interface Linker2 { <C> C link(Fn<C> f); }
	static final Label loop = new Label("loop"), body = new Label("body"), done = new Label("done");
	/** b[i] = 255 - a[i], and the sum of the a[i] as unsigned numbers */
	static Fn<Call3<MemorySegment, MemorySegment, Long, Long>> invertBytes() {
		return fn(in(i8), out(i8), len(), retI64, (a, b, n) -> code(
			block(xor(EAX, EAX), xor(R10D, R10D)).jmp(loop),
			block(loop).when(cmp(R10, n), AE, done).orElse(body),
			block(body, movzx(R11D, byte_(a, R10)), add(RAX, R11), xor(R11, 255), mov(byte_(b, R10), R11B), inc(R10)).jmp(loop),
			block(done).ret()).given(a.has(n), b.has(n)));
	}
	/** b[i] = a[i] + 1 in 16 bits, and the sum of the a[i] as unsigned numbers */
	static Fn<Call3<MemorySegment, MemorySegment, Long, Long>> nextShorts() {
		return fn(in(i16), out(i16), len(), retI64, (a, b, n) -> code(
			block(xor(EAX, EAX), xor(R10D, R10D)).jmp(loop),
			block(loop).when(cmp(R10, n), AE, done).orElse(body),
			block(body, movzx(R11D, word(a, R10)), add(RAX, R11), inc(R11), mov(word(b, R10), R11W), inc(R10)).jmp(loop),
			block(done).ret()).given(a.has(n), b.has(n)));
	}
	/** Every operand width over bytes, all at odd addresses, and the constants. */
	static Fn<Call2<MemorySegment, MemorySegment, Void>> widths() {
		return fn(in(i8), out(i8), retVoid, (a, b) -> code(block(
			mov(byte_(b, 0), 200), mov(byte_(b, 1), -1), mov(word(b, 2), 65535), mov(word(b, 4), -2),
			mov(EAX, dword(a, 1)), mov(dword(b, 7), EAX), mov(RAX, qword(a, 3)), mov(qword(b, 11), RAX), movzx(EAX, word(a, 5)), mov(word(b, 19), AX),
			vmovdqu(XMM0, xmmword(a, 1)), vmovdqu(xmmword(b, 21), XMM0), vmovdqu(YMM0, ymmword(a, 9)), vmovdqu(ymmword(b, 37), YMM0)).ret()).given(a.has(41), b.has(69)));
	}
	static void run(Linker2 l) {
		var bytes = l.link(invertBytes()); var shorts = l.link(nextShorts()); var widths = l.link(widths());
		var r = new Random(3);
		try (var arena = Arena.ofConfined()) {
			for (var n : new int[] { 0, 1, 2, 7, 100 }) {
				var x = new byte[n]; r.nextBytes(x); var a = arena.allocateFrom(JAVA_BYTE, x); var b = arena.allocate(Math.max(n, 1));
				var want = 0L; for (var v : x) want += v & 0xff;
				assertEquals(want, bytes.call(a, b, (long) n));
				for (var i = 0; i < n; i++) assertEquals((byte) ~x[i], b.get(JAVA_BYTE, i));
				var y = new short[n]; for (var i = 0; i < n; i++) y[i] = (short) (i == 0 ? -1 : r.nextInt()); var c = arena.allocateFrom(JAVA_SHORT, y); var d = arena.allocate(JAVA_SHORT, Math.max(n, 1));
				want = 0; for (var v : y) want += v & 0xffff;
				assertEquals(want, shorts.call(c, d, (long) n));
				for (var i = 0; i < n; i++) assertEquals((short) (y[i] + 1), d.getAtIndex(JAVA_SHORT, i));
			}
			var x = new byte[41]; r.nextBytes(x); var a = arena.allocateFrom(JAVA_BYTE, x); var b = arena.allocate(69);
			widths.call(a, b);
			var want = new byte[69]; want[0] = (byte) 200; want[1] = -1; want[2] = -1; want[3] = -1; want[4] = -2; want[5] = -1;
			System.arraycopy(x, 1, want, 7, 4); System.arraycopy(x, 3, want, 11, 8); System.arraycopy(x, 5, want, 19, 2); System.arraycopy(x, 1, want, 21, 16); System.arraycopy(x, 9, want, 37, 32);
			assertArrayEquals(want, b.toArray(JAVA_BYTE));
			assertThrows(IllegalArgumentException.class, () -> shorts.call(a, b.asSlice(0, 40), 21L)); // 41 bytes are 20 elements
		}
	}
	@Test void nativeSmall() { try (var jit = new Jit()) { run(jit::link); } }
	@Test void managedSmall() { run(Managed::link); }
	@Test void arraysWithoutCopy() {
		var a = new byte[] { 1, 2, 3 }; var b = new byte[3];
		try (var jit = new Jit()) { assertEquals(6L, jit.linkCritical(invertBytes()).call(MemorySegment.ofArray(a), MemorySegment.ofArray(b), 3L)); }
		assertArrayEquals(new byte[] { -2, -3, -4 }, b);
	}
	/** Which registers a byte store needs a prefix for is easy to get wrong: each of them once, with a value only its lowest byte has. */
	@Test void everyByteRegister() {
		try (var jit = new Jit(); var arena = Arena.ofConfined()) {
			var b = arena.allocate(2);
			for (var r : Reg8.values()) {
				if (r == SPL) continue;
				var whole = R64.values()[r.code()]; var mayWrite = Abi.host().preserved.contains(whole);
				Fn<Call1<MemorySegment, Void>> f = fn(out(i8), retVoid, p -> code(block(mov(R11, p), mov(whole == R11 ? RAX : whole, 0x1122334455667788L), mov(byte_(whole == R11 ? p : p.in(R11), 1), whole == R11 ? AL : r)).ret()).given(p.has(2)).saving(mayWrite ? new R64[] { whole } : new R64[0]));
				b.fill((byte) 0); jit.link(f).call(b);
				assertEquals(0x8800, b.get(JAVA_SHORT_UNALIGNED, 0) & 0xffff, r.text());
			}
		}
	}
	static void accepted(Fn<?> f) { for (var abi : Abi.values()) asm(f, abi); }
	/** The low part of a register is that register: a movzx into it overwrites the argument there, and a store of its lowest byte reads whatever is in it. rdx holds the second argument on Windows and the third on Linux. */
	@Test void lowPartsOfAnArgumentsRegister() {
		for (var lost : List.<Function<Ro<El.I8>, Straight>>of(p -> movzx(EDX, byte_(p, 0)), p -> movzx(EDX, word(p, 0)))) {
			Fn<?> f = fn(in(i8), int64(), int64(), retI64, (p, a, b) -> code(block(lost.apply(p), mov(RAX, a), add(RAX, b)).ret()).given(p.has(2)));
			refused("reads argument 2, but on Windows that lives in rdx", f); refused("reads argument 3, but on Linux that lives in rdx", f);
			accepted(fn(in(i8), int64(), int64(), retI64, (p, a, b) -> code(block(mov(RAX, a), add(RAX, b), lost.apply(p), add(RAX, RDX)).ret()).given(p.has(2))));
		}
		for (var store : List.<Function<Rw<El.I8>, Straight>>of(p -> mov(byte_(p, 0), DL), p -> mov(word(p, 0), DX), p -> vmovq(XMM0, RDX))) {
			Fn<?> f = fn(out(i8), int64(), int64(), retVoid, (p, a, b) -> code(block(store.apply(p)).ret()).given(p.has(2)));
			refused("reads rdx by that name, and on Windows argument 2 is in it", f); refused("reads rdx by that name, and on Linux argument 3 is in it", f);
			accepted(fn(out(i8), int64(), int64(), retVoid, (p, a, b) -> code(block(mov(RDX, 5L), store.apply(p)).ret()).given(p.has(2))));
		}
		refused("reads argument 2, but on Windows that lives in rdx", fn(in(i8), int64(), retI64, (p, a) -> code(block(vmovq(XMM0, qword(p, 0)), vmovq(RDX, XMM0), mov(RAX, a)).ret()).given(p.has(8))));
		refused("reads rcx by that name", fn(out(i8), len(), retVoid, (p, n) -> code(block(mov(byte_(p, 0), CL)).ret()).given(p.has(1)))); // the pointer itself on Windows
		// vector registers: a float is in xmm1 on Windows, and the first one is in xmm0 on Linux
		refused("reads argument 2, but on Windows that lives in xmm1", fn(out(i8), float32(), retVoid, (p, k) -> code(block(vpmovzxbd(XMM1, dword(p, 0)), vmovss(dword(p, 0), k)).ret()).given(p.has(4))));
		refused("reads xmm1 by that name, and on Windows argument 2 is in it", fn(out(i8), float32(), retVoid, (p, k) -> code(block(vpbroadcastb(YMM4, XMM1), vmovdqu(ymmword(p, 0), YMM4)).ret()).given(p.has(32))));
		Fn<Call3<MemorySegment, Long, Long, Long>> right = fn(out(i8), int64(), int64(), retI64, (p, a, b) -> code(block(
			mov(RAX, a), mov(byte_(p, 0), AL), mov(RAX, b), mov(word(p, 1), AX), movzx(EDX, word(p, 0)), mov(byte_(p, 3), DL), mov(RAX, RDX)).ret()).given(p.has(4)));
		try (var jit = new Jit(); var arena = Arena.ofConfined()) {
			for (var f : List.of(jit.link(right), Managed.link(right, 100, Abi.WIN64), Managed.link(right, 100, Abi.SYSV))) {
				var s = arena.allocate(4); assertEquals(0x7711L, f.call(s, 0xABCD11L, 0xEF6677L)); assertArrayEquals(new byte[] { 0x11, 0x77, 0x66, 0x11 }, s.toArray(JAVA_BYTE));
			}
			for (var abi : Abi.values()) assertTrue(assertThrows(AsmFault.class, () -> Managed.link(fn(out(i8), int64(), int64(), retVoid, (p, a, b) -> code(block(mov(byte_(p, 0), DL)).ret()).given(p.has(1))), 100, abi).call(arena.allocate(1), 1L, 2L)).getMessage().contains("by that name"));
		}
	}
	/** An access counts with its own width, not with the width of an element or of a register. */
	@Test void boundsOfEachWidth() {
		refused("element 1 of 1", fn(in(i8), retI64, p -> code(block(movzx(EAX, byte_(p, 1))).ret()).given(p.has(1))));
		refused("element 1 of 1", fn(in(i8), retI64, p -> code(block(movzx(EAX, word(p, 0))).ret()).given(p.has(1))));
		refused("element 3 of 3", fn(in(i8), retI64, p -> code(block(mov(EAX, dword(p, 0))).ret()).given(p.has(3))));
		refused("element 3 of 3", fn(in(i16), retI64, p -> code(block(mov(RAX, qword(p, 0))).ret()).given(p.has(3))));
		refused("element 31 of 31", fn(in(i8), retVoid, p -> code(block(vmovdqu(YMM0, ymmword(p, 0))).ret()).given(p.has(31))));
		refused("below the start", fn(out(i16), retVoid, p -> code(block(mov(word(p, -1), 5)).ret()).given(p.has(9))));
		for (var f : List.<Fn<?>>of(
			fn(in(i8), retI64, p -> code(block(movzx(EAX, byte_(p, 0))).ret()).given(p.has(1))), fn(in(i8), retI64, p -> code(block(movzx(EAX, word(p, 0))).ret()).given(p.has(2))),
			fn(in(i8), retI64, p -> code(block(mov(EAX, dword(p, 0))).ret()).given(p.has(4))), fn(in(i16), retI64, p -> code(block(mov(RAX, qword(p, 0))).ret()).given(p.has(4))),
			fn(in(i8), retVoid, p -> code(block(vmovdqu(YMM0, ymmword(p, 0))).ret()).given(p.has(32))), fn(in(i16), retVoid, p -> code(block(vmovdqu(YMM0, ymmword(p, 0))).ret()).given(p.has(16))))) asm(f);
		// eight bytes at i need i + 8 <= n, and a compare that promises seven is one too few
		for (var step : new int[] { 7, 8 }) {
			Fn<?> f = fn(in(i8), len(), retI64, (p, n) -> code(block(xor(EAX, EAX), xor(R10D, R10D)).jmp(loop), block(loop, lea(R11, R10, step)).when(cmp(R11, n), A, done).orElse(body),
				block(body, add(RAX, qword(p, R10)), add(R10, 8)).jmp(loop), block(done).ret()).given(p.has(n)));
			if (step == 8) asm(f); else refused("may run past the end of argument 1: needs r10 + 8 <= argument 2", f);
		}
		// a pointer moved by one byte no longer stands at a 16-bit element
		refused("between two elements", fn(in(i16), retI64, p -> code(block(mov(R10, p), inc(R10), movzx(EAX, word(p.in(R10), 0))).ret()).given(p.has(9))));
		asm(fn(in(i8), retI64, p -> code(block(mov(R10, p), inc(R10), movzx(EAX, word(p.in(R10), 0))).ret()).given(p.has(3))));
	}
	@Test void narrowStoresKeepTheRules() {
		refused("a pointer is stored", fn(out(i8), retVoid, p -> code(block(mov(R10, p), mov(byte_(p, 0), R10B)).ret()).given(p.has(1))));
		refused("a pointer is stored", fn(out(i8), retVoid, p -> code(block(mov(R10, p), shr(R10, 16), mov(word(p, 0), R10W)).ret()).given(p.has(2))));
		refused("r10 is read before", fn(out(i8), retVoid, p -> code(block(mov(byte_(p, 0), R10B)).ret()).given(p.has(1))));
		refused("r10 is read before", fn(out(i16), retVoid, p -> code(block(mov(word(p, 0), R10W)).ret()).given(p.has(1))));
		refused("declared in(..)", fn(in(i8), retVoid, p -> code(block(mov(new Operand.Write8(new Addr(p.reg(), null, 1, 0, p.region())), 5)).ret()).given(p.has(4))));
		refused("declared in(..)", fn(in(i16), retVoid, p -> code(block(mov(new Operand.Write16(new Addr(p.reg(), null, 1, 0, p.region())), 5)).ret()).given(p.has(4))));
		try (var arena = Arena.ofConfined()) {
			var s = arena.allocate(8);
			assertThrows(AsmFault.class, () -> Managed.link(fn(out(i8), retVoid, p -> code(block(mov(R10, p), mov(byte_(p, 0), R10B)).ret()).given(p.has(1)))).call(s));
			assertThrows(AsmFault.class, () -> Managed.link(fn(out(i16), retVoid, p -> code(block(mov(R10, p), mov(word(p, 0), R10W)).ret()).given(p.has(1)))).call(s));
			assertThrows(AsmFault.class, () -> Managed.link(fn(out(i8), retVoid, p -> code(block(mov(byte_(p, 0), R10B)).ret()).given(p.has(1)))).call(s));
			assertThrows(AsmFault.class, () -> Managed.link(fn(in(i8), retI64, p -> code(block(movzx(EAX, word(p, 7))).ret()).given(p.has(1)))).call(s));
		}
		// a constant that does not fit is not cut off in silence
		for (var v : new int[] { 256, -129 }) assertThrows(AsmError.class, () -> new Op.Store8(new Operand.Write8(new Addr(RCX, null, 1, 0, null)), new Imm(v)));
		for (var v : new int[] { 65536, -32769 }) assertThrows(AsmError.class, () -> new Op.Store16(new Operand.Write16(new Addr(RCX, null, 1, 0, null)), new Imm(v)));
		Fn<?> raw = fn(int64(), retI64, n -> code(block(mov(R10, n), movzx(EAX, Raw.byte_(R10, 8)), mov(Raw.word(R10, 0), AX)).ret()));
		assertEquals(2, asm(raw).raw());
	}
}
