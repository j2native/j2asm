package j2asm;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

/** Random instructions encoded by j2asm and by clang's assembler must give the same bytes. Skipped when clang is not on PATH. */
class OracleTest {
	final Random rnd = new Random(42);
	<T> T pick(T[] a) { return a[rnd.nextInt(a.length)]; }
	R64 r() { return pick(R64.values()); }
	R32 e() { return pick(R32.values()); }
	Ymm y() { return pick(Ymm.values()); }
	Xmm x() { return pick(Xmm.values()); }
	Cond c() { return Cond.of(rnd.nextInt(16)); }
	Imm imm() { return new Imm(pick(new Integer[] { 0, 1, -1, 127, 128, -128, -129, 100000, Integer.MIN_VALUE, rnd.nextInt() })); }
	Addr addr() {
		var index = rnd.nextBoolean() ? null : r();
		if (index == R64.RSP) index = null;
		return new Addr(r(), index, index == null ? 1 : 1 << rnd.nextInt(4), pick(new Integer[] { 0, 8, -8, 127, 128, -129, 4096 }), null);
	}
	/** Integer vectors and the moves between general and vector registers. */
	Op integers() {
		var d = new Operand.Write32(addr()); var m = new Operand.WriteV<Object>(addr());
		var wide = rnd.nextBoolean();
		Vec<?> va = wide ? y() : x(), vb = wide ? y() : x(), vc = wide ? y() : x();
		return switch (rnd.nextInt(10)) {
			case 0, 1, 2 -> new Op.Arith(pick(new V[] { V.VPXOR, V.VPSUBD, V.VPMULLD, V.VPHADDD, V.VMAXPS, V.VMINPS }), va, vb, rnd.nextBoolean() ? vc : m);
			case 3 -> new Op.LoadDq(va, m); case 4 -> new Op.StoreDq(m, va);
			case 5 -> new Op.BroadcastI(va, rnd.nextBoolean() ? x() : d);
			case 6 -> new Op.ExtractI128(x(), y(), rnd.nextInt(2));
			case 7 -> new Op.MovdIn(x(), e()); case 8 -> new Op.MovdOut(e(), x());
			default -> new Op.Pextrd(e(), x(), rnd.nextInt(4));
		};
	}
	/** Loads and stores of one and two bytes. */
	Op small() {
		var b = new Operand.Write8(addr()); var w = new Operand.Write16(addr());
		return switch (rnd.nextInt(5)) {
			case 0 -> new Op.Movzx(e(), rnd.nextBoolean() ? b : w);
			case 1 -> new Op.Store8(b, pick(Reg8.values())); case 2 -> new Op.Store16(w, pick(Reg16.values()));
			case 3 -> new Op.Store8(b, new Imm(rnd.nextInt(384) - 128)); default -> new Op.Store16(w, new Imm(rnd.nextInt(98304) - 32768));
		};
	}
	static final V[] SMALL = Arrays.copyOfRange(V.values(), V.VPAND.ordinal(), V.values().length);
	/** Byte and 16-bit vectors, logic, and the 64-bit moves. */
	Op smallVectors() {
		var m = new Operand.WriteV<Object>(addr()); var q = new Operand.Write64(addr()); var d = new Operand.Write32(addr()); var b = new Operand.Write8(addr()); var w = new Operand.Write16(addr());
		var wide = rnd.nextBoolean();
		Vec<?> va = wide ? y() : x(), vb = wide ? y() : x(), vc = wide ? y() : x();
		return switch (rnd.nextInt(20)) {
			case 0 -> new Op.Widen(pick(Widening.values()), va, x());
			case 1 -> { var op = pick(Widening.values()); yield new Op.WidenLoad(op, va, op.bytes(wide) == 16 ? m : op.bytes(wide) == 8 ? q : d); }
			case 2 -> new Op.Spread(va, rnd.nextBoolean() ? b : w); case 3 -> new Op.SpreadX(1 + rnd.nextInt(2), va, x());
			case 4, 5 -> { var op = pick(VShift.values()); yield new Op.ShiftV(op, va, vb, 1 + rnd.nextInt(op.bits - 1)); }
			case 6, 7 -> new Op.Shufd(va, rnd.nextBoolean() ? vb : m, rnd.nextInt(256)); case 8 -> new Op.Perm128(y(), y(), rnd.nextBoolean() ? y() : m, rnd.nextInt(256));
			case 9 -> new Op.MovqIn(x(), r()); case 10 -> new Op.MovqOut(r(), x()); case 11 -> new Op.MovqLoad(x(), q); case 12 -> new Op.MovqStore(q, x()); case 13 -> new Op.MovqCopy(x(), x());
			default -> new Op.Arith(pick(SMALL), va, vb, rnd.nextBoolean() ? vc : m);
		};
	}
	Op any() {
		var q = new Operand.Write64(addr()); var d = new Operand.Write32(addr());
		var wide = rnd.nextBoolean();
		var m = new Operand.WriteV<Object>(addr());
		Vec<?> va = wide ? y() : x(), vb = wide ? y() : x(), vc = wide ? y() : x();
		return switch (rnd.nextInt(42)) {
			case 0 -> new Op.Mov64(r(), pick(new Src64[] { r(), q, imm() })); case 1 -> new Op.Store64(q, rnd.nextBoolean() ? r() : imm());
			case 2 -> new Op.Mov32(e(), pick(new Src32[] { e(), d, imm() })); case 3 -> new Op.Store32(d, rnd.nextBoolean() ? e() : imm());
			case 4 -> new Op.MovImm(r(), rnd.nextBoolean() ? imm().v() : rnd.nextLong()); case 5 -> new Op.Lea(r(), addr());
			case 6, 7 -> new Op.Alu64(pick(Alu.values()), r(), pick(new Src64[] { r(), q, imm() }));
			case 8 -> new Op.Alu32(pick(Alu.values()), e(), pick(new Src32[] { e(), d, imm() }));
			case 9 -> new Op.AluM64(pick(Alu.values()), q, rnd.nextBoolean() ? r() : imm());
			case 10 -> new Op.Imul(r(), r()); case 11 -> new Op.Test(r(), r()); case 12 -> new Op.Shift(pick(Sh.values()), r(), 1 + rnd.nextInt(63));
			case 13 -> new Op.Bump(r(), rnd.nextBoolean() ? 1 : -1); case 14 -> new Op.Not(r()); case 15 -> new Op.Neg(r()); case 16 -> new Op.Cmov(c(), r(), r());
			case 17, 18, 19 -> new Op.Arith(pick(new V[] { V.VADDPS, V.VMULPS, V.VSUBPS, V.VXORPS, V.VPADDD, V.VHADDPS, V.VFMADD231PS }), va, vb, rnd.nextBoolean() ? vc : m);
			case 20, 21 -> new Op.Scalar(pick(new V[] { V.VADDSS, V.VMULSS, V.VFMADD231SS, V.VSUBSS }), x(), x(), rnd.nextBoolean() ? x() : d);
			case 22 -> new Op.Load(va, m); case 23 -> new Op.Store(m, va); case 24 -> new Op.Broadcast(va, d); case 25 -> new Op.LoadSs(x(), d); case 26 -> new Op.StoreSs(d, x());
			case 27 -> rnd.nextBoolean() ? new Op.Cpuid() : new Op.Xgetbv();
			case 32 -> integers(); case 33, 34 -> small(); case 35, 36, 37, 38, 39, 40, 41 -> smallVectors();
			case 29 -> rnd.nextBoolean() ? new Op.ImulImm(r(), r(), rnd.nextBoolean() ? rnd.nextInt(200) - 100 : rnd.nextInt()) : rnd.nextBoolean() ? new Op.ImulM(r(), q) : new Op.Vzeroupper(); case 30 -> new Op.Movsxd(r(), rnd.nextBoolean() ? e() : d); case 31 -> new Op.BroadcastX(va, x());
			default -> new Op.Extract128(x(), y(), rnd.nextInt(2));
		};
	}
	@Test void sameBytesAsClang() throws Exception {
		var dir = Files.createTempDirectory("j2asm");
		var lines = new ArrayList<Line>();
		for (var i = 0; i < 40000; i++) lines.add(any());
		var end = new Label(".Lend");
		for (var i = 0; i < 16; i++) lines.add(new Ctl.Jcc(Cond.of(i), end));
		lines.add(new Ctl.Jump(end));
		for (var r : R64.values()) { lines.add(new Ctl.Push(r)); lines.add(new Ctl.Pop(r)); }
		for (var r : R64.values()) lines.add(new Ctl.Arg(r, 40)); for (var x : Xmm.values()) lines.add(new Ctl.Arg(x, 48));
		lines.addAll(List.of(new Ctl.Report(40, 3), new Ctl.Bind(end), new Ctl.Vzeroupper(), new Ctl.Ud2(), new Ctl.Return()));

		var em = new Emitter(); var starts = new int[lines.size()];
		var s = new StringBuilder(".intel_syntax noprefix\n.text\n");
		for (var i = 0; i < lines.size(); i++) { starts[i] = em.size(); Encode.line(em, lines.get(i)); s.append(Print.line(lines.get(i))).append('\n'); }
		em.resolve();
		Files.writeString(dir.resolve("t.s"), s);
		assumeTrue(run(dir, "clang", "--version") == 0, "no clang");
		assertEquals(0, run(dir, "clang", "--target=x86_64-unknown-linux-gnu", "-c", "t.s", "-o", "t.o"), () -> log(dir));
		assertEquals(0, run(dir, "llvm-objcopy", "-O", "binary", "-j", ".text", "t.o", "t.bin"), () -> log(dir));
		var want = Files.readAllBytes(dir.resolve("t.bin")); var got = em.bytes();
		var at = Arrays.mismatch(want, got);
		if (at < 0) return;
		var k = 0; while (k + 1 < starts.length && starts[k + 1] <= at) k++;
		var to = Math.min(starts[k] + 12, Math.min(want.length, got.length));
		fail(Print.line(lines.get(k)) + "\n clang  " + HexFormat.of().formatHex(want, starts[k], to) + "\n j2asm " + HexFormat.of().formatHex(got, starts[k], to));
	}
	/** The C compiler there is, clang before gcc, or null. */
	static String cc(Path dir) { for (var c : List.of("clang", "gcc")) if (run(dir, c, "--version") == 0) return c; return null; }
	static int run(Path dir, String... cmd) {
		try { return new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).redirectOutput(dir.resolve("log.txt").toFile()).start().waitFor(); }
		catch (Exception e) { return -1; }
	}
	static String log(Path dir) { try { var t = Files.readString(dir.resolve("log.txt")); return t.substring(0, Math.min(1500, t.length())); } catch (Exception e) { return "" + e; } }
}
