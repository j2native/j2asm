package j2asm;

import java.lang.foreign.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.*;
import static j2asm.Asm.*;
import static j2asm.R64.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The test of the verifier itself. Random functions over a buffer of exactly n longs: whatever the verifier accepts must run in managed mode
 * without one fault, for random arguments, and must give the same result and the same memory on the processor.
 * More of them: -Dj2asm.fuzz=1000000 -Dj2asm.seed=7
 */
class FuzzTest {
	static final R64[] SCRATCH = { RAX, R10, R11, RCX, RDX, R8, R9 }, SCRATCH_OF_SIX = { RAX, RBX, R12, RCX, RDX, R8, R9, R10, R11 }, MIXED = { RAX, R10, R11, RCX, RDX, R8, R9, RSI, RDI };
	R64[] scratch = SCRATCH; int often = 12; // one register in so many is any of them, and so perhaps one that holds an argument, here or on the other system
	static final int[] SMALL = { 0, 1, 2, 3, 4, 8, -1, -2 };
	/** Where arithmetic about numbers goes wrong, the verifier's own included. */
	static final long[] EDGE = { Long.MAX_VALUE, Long.MIN_VALUE, 1L << 63 - 3, 1L << 62, 1L << 61, 1L << 60, Integer.MAX_VALUE, Integer.MIN_VALUE, 1L << 32 };
	final Random rnd = new Random(Long.getLong("j2asm.seed", 1));
	<T> T pick(List<T> a) { return a.get(rnd.nextInt(a.size())); }
	R64 r() { return scratch[rnd.nextInt(rnd.nextInt(often) == 0 ? scratch.length : 3)]; } // mostly the registers the entry sets
	int small() { return SMALL[rnd.nextInt(SMALL.length)]; }
	long edge() { return EDGE[rnd.nextInt(EDGE.length)] * (rnd.nextInt(3) == 0 ? -1 : 1) + small(); }
	/** Set for a function over bytes, 16-bit numbers or longs that uses the instructions on them; room is how many bytes the last guard promised. */
	boolean tiny; int elem = 8, room;
	static final int[] STEPS = { 1, 2, 4, 8, 16, 32 };
	final RandomSmall narrow = new RandomSmall(rnd, this::r);

	Ptr<El.I64> at(Rw<El.I64> p) { return rnd.nextInt(4) == 0 ? p.in(r()) : p; }
	Rw<El.I64> to(Rw<El.I64> p) { return rnd.nextInt(4) == 0 ? p.in(r()) : p; }
	Int64 number(Num n, Num x) { return switch (rnd.nextInt(6)) { case 0 -> n; case 1 -> x; default -> r(); }; }
	SetsAll setter(Num n, Num x) {
		return switch (rnd.nextInt(6)) { case 0 -> test(r(), r()); case 1 -> cmp(number(n, x), small()); case 2 -> sub(r(), small()); default -> cmp(number(n, x), rnd.nextBoolean() ? n : number(n, x)); };
	}
	Straight straight(Rw<El.I64> p, Num n, Num x) {
		if (tiny && rnd.nextInt(2) == 0) return (Straight) (rnd.nextInt(3) == 0 ? narrow.memory(MemOps.at(to(p), rnd.nextInt(3) == 0 ? null : number(n, x), small()), true, STEPS[rnd.nextInt(6)]) : narrow.registers());
		return switch (rnd.nextInt(29)) {
			case 0 -> mov(r(), number(n, x)); case 1 -> mov(r(), (long) small()); case 2 -> mov(r(), p); case 3 -> add(r(), small()); case 4 -> add(r(), 8 * small());
			case 5 -> sub(r(), small()); case 6 -> inc(r()); case 7 -> dec(r()); case 8 -> lea(r(), r(), small()); case 9 -> xor(r(), r());
			case 10 -> on(setter(n, x), cmov(Cond.of(rnd.nextInt(16)), r(), number(n, x)));
			case 11 -> mov(R32.values()[r().code()], R32.values()[r().code()]); case 12 -> and(r(), 7); case 13 -> shr(r(), 1 + rnd.nextInt(60)); case 14 -> imul(r(), r());
			case 15 -> mov(to(p) instanceof Rw<El.I64> q ? qword(q, number(n, x), small()) : null, number(n, x)); case 16 -> add(qword(to(p), small()), 3);
			case 17 -> mov(qword(to(p), r()), rnd.nextInt(100)); case 18 -> neg(r());
			case 19, 20 -> mov(r(), edge()); case 21 -> add(r(), r()); case 22 -> sub(r(), r());
			case 25 -> imul(r(), r(), small()); case 26 -> movsxd(r(), R32.values()[r().code()]); case 27 -> new Op.ImulM(r(), qword(at(p), small())); case 28 -> imul(r(), small());
			default -> mov(r(), rnd.nextInt(3) == 0 ? qword(at(p), small()) : qword(at(p), number(n, x), rnd.nextInt(3) == 0 ? small() : 0));
		};
	}
	/** A compare of an index with the length, and the register it was about: the next block is then likely to use that index. */
	Int64 guarded;
	OpenBranch guard(OpenBlock b, Num n, Num x, Label out) {
		guarded = rnd.nextInt(4) == 0 ? x : r();
		if (rnd.nextInt(4) == 0) { // limit = n (or x) - step; compare an index with the limit, signed or not
			var lim = r();
			var step = tiny ? STEPS[rnd.nextInt(6)] : 1 + rnd.nextInt(9); room = step * elem;
			b = new OpenBlock(b.label, append(append(b.body, mov(lim, rnd.nextBoolean() ? n : x)), sub(lim, step)));
			return b.when(cmp(guarded, lim), pick(List.of(Cond.L, Cond.LE, Cond.G, Cond.GE, Cond.B, Cond.A, Cond.BE, Cond.AE)), out);
		}
		var plus = tiny ? rnd.nextInt(5) == 0 ? 0 : STEPS[rnd.nextInt(6)] : rnd.nextInt(3) == 0 ? 1 + rnd.nextInt(3) : 0; room = Math.max(plus, 1) * elem;
		if (plus > 0) { // lea end, [i + plus]; cmp end, n; ja out
			var end = r();
			b = new OpenBlock(b.label, append(b.body, lea(end, guarded, plus)));
			return b.when(cmp(end, n), rnd.nextInt(6) == 0 ? Cond.AE : Cond.A, out);
		}
		return b.when(cmp(guarded, n), rnd.nextInt(8) == 0 ? Cond.A : rnd.nextInt(8) == 0 ? Cond.GE : Cond.AE, out);
	}
	static List<Straight> append(List<Straight> a, Straight s) { var x = new ArrayList<>(a); x.add(s); return x; }
	Straight guardedUse(Rw<El.I64> p) {
		var plus = rnd.nextInt(4) == 0 ? small() : 0;
		if (tiny) return (Straight) narrow.memory(MemOps.at(p, guarded, plus), true, rnd.nextInt(4) == 0 ? 2 * room : room);
		return switch (rnd.nextInt(3)) { case 0 -> mov(qword(p, guarded, plus), rnd.nextInt(50)); case 1 -> add(r(), qword(p, guarded, plus)); default -> mov(r(), qword(p, guarded, plus)); };
	}

	/** Two functions in five work on bytes, 16-bit numbers or longs with the instructions on them. */
	boolean onBytes() { return rnd.nextInt(5) < 2; }
	P<Rw<El.I64>, MemorySegment> buffer(boolean small) { var el = !small || rnd.nextInt(5) == 0 ? i64 : rnd.nextBoolean() ? i8 : i16; elem = el.size; return Asm.as(out(el)); }

	/** Random blocks; the entry sets most registers, so that reading them is usually allowed. */
	Fn<Call3<MemorySegment, Long, Long, Long>> function() {
		var small = onBytes(); var buffer = buffer(small); var seed = rnd.nextLong();
		return fn(buffer, len(), int64(), retI64, (p, n, x) -> { var b = body(seed, small, p, n, x); return scratch == MIXED ? b.saving(RSI, RDI) : b; });
	}
	/** The same functions with the buffer fifth and a number sixth, or the number fifth and the buffer sixth. */
	Fn<Call6<Long, Long, Long, Long, MemorySegment, Long, Long>> bufferFifth() { var small = onBytes(); var buffer = buffer(small); var seed = rnd.nextLong(); return fn(int64(), int64(), int64(), len(), buffer, int64(), retI64, (a, b, c, n, p, x) -> body(seed, small, p, n, x).saving(RBX, R12)); }
	Fn<Call6<Long, Long, Long, Long, Long, MemorySegment, Long>> bufferSixth() { var small = onBytes(); var buffer = buffer(small); var seed = rnd.nextLong(); return fn(int64(), int64(), int64(), int64(), len(), buffer, retI64, (a, b, c, x, n, p) -> body(seed, small, p, n, x).saving(RBX, R12)); }
	Body body(long seed, boolean small, Rw<El.I64> p, Num n, Num x) {
		tiny = small;
		rnd.setSeed(seed); // the body is built once per assembly and must come out the same
		var labels = new ArrayList<Label>();
		for (var i = 0; i < 2 + rnd.nextInt(5); i++) labels.add(new Label("b" + i));
		var blocks = new ArrayList<Block>();
		for (var l : labels) {
			var body = new ArrayList<Straight>();
			if (blocks.isEmpty()) for (var r : List.of(scratch[0], scratch[1], scratch[2])) body.add(rnd.nextInt(8) == 0 ? mov(r, p) : rnd.nextBoolean() ? mov(r, rnd.nextInt(6) == 0 ? edge() : 0L) : mov(r, rnd.nextBoolean() ? n : x));
			if (blocks.isEmpty()) guarded = null;
			if (tiny && blocks.isEmpty()) for (var v = 0; v < 3; v++) if (rnd.nextInt(12) != 0) body.add(new Op.Arith(V.VPXOR, Ymm.values()[v], Ymm.values()[v], Ymm.values()[v]));
			if (guarded != null && rnd.nextInt(5) != 0) {
				body.add(guardedUse(p));
				if (rnd.nextBoolean() && guarded instanceof R64 g) body.add(rnd.nextBoolean() ? inc(g) : add(g, 1 + rnd.nextInt(3)));
			} else for (var i = rnd.nextInt(3); i > 0; i--) body.add(straight(p, n, x));
			if (rnd.nextInt(12) == 0) { // through a vector register and back: a pointer must not get through
				body.add(vmovd(Xmm.XMM0, R32.values()[r().code()]));
				body.add(rnd.nextBoolean() ? vmovd(R32.values()[r().code()], Xmm.XMM0) : vpextrd(R32.values()[r().code()], Xmm.XMM0, rnd.nextInt(4)));
			}
			if (tiny && blocks.size() == labels.size() - 1 && rnd.nextBoolean()) body.add(vmovq(RAX, Xmm.XMM0)); // so that the vectors show in the result
			guarded = null;
			var b = block(l, body.toArray(Straight[]::new));
			var last = blocks.size() == labels.size() - 1;
			blocks.add(last || rnd.nextInt(8) == 0 ? b.ret() : rnd.nextInt(12) == 0 ? b.trap() : rnd.nextInt(10) == 0 ? b.jmp(pick(labels))
				: rnd.nextInt(3) != 0 ? guard(b, n, x, rnd.nextInt(3) == 0 ? pick(labels) : labels.getLast()).orElse(rnd.nextInt(6) == 0 ? pick(labels) : labels.get(blocks.size() + 1))
				: rnd.nextInt(5) == 0 ? b.whenFlags(Cond.of(rnd.nextInt(16)), pick(labels)).orElse(labels.get(blocks.size() + 1))
				: b.when(setter(n, x), Cond.of(rnd.nextInt(16)), pick(labels)).orElse(labels.get(blocks.size() + 1)));
		}
		return code(blocks.toArray(Block[]::new)).given(rnd.nextInt(4) == 0 ? p.has(tiny ? 40 : 2) : rnd.nextInt(6) == 0 ? p.has(x) : p.has(n), n.atLeast(rnd.nextInt(4) == 0 ? Math.min(edge(), 2) : rnd.nextInt(3)), x.atLeast(rnd.nextInt(4) == 0 ? rnd.nextInt(2) : Long.MIN_VALUE));
	}
	/** A linked function of any of the three shapes, called with a buffer, its length and a number. */
	static Call3<MemorySegment, Long, Long, Long> three(Object f, int shape) {
		return switch (shape) {
			case 0 -> Asm.as(f);
			case 1 -> { Call6<Long, Long, Long, Long, MemorySegment, Long, Long> g = Asm.as(f); yield (s, n, x) -> g.call(-1L, -2L, -3L, n, s, x); }
			default -> { Call6<Long, Long, Long, Long, Long, MemorySegment, Long> g = Asm.as(f); yield (s, n, x) -> g.call(-1L, -2L, -3L, x, n, s); }
		};
	}
	record Outcome(Object result, java.nio.ByteBuffer memory) {}
	Outcome run(Call3<MemorySegment, Long, Long, Long> f, MemorySegment s, byte[] start, long x) {
		MemorySegment.copy(start, 0, s, JAVA_BYTE, 0, start.length);
		Object r;
		try { r = f.call(s, (long) start.length / elem, x); } catch (AsmTrap t) { r = t.getMessage(); } catch (IllegalArgumentException broken) { r = "contract"; }
		return new Outcome(r, java.nio.ByteBuffer.wrap(s.toArray(JAVA_BYTE)));
	}
	/** A buffer of random size and content: small numbers, or for bytes and 16-bit ones half of the time any at all. */
	byte[] start() {
		if (elem == 8) { var longs = rnd.longs(2 + rnd.nextInt(tiny ? 50 : 9), -3, 12).toArray(); return MemorySegment.ofArray(longs).toArray(JAVA_BYTE); }
		var out = new byte[elem * (2 + rnd.nextInt(rnd.nextBoolean() ? 8 : 70))]; rnd.nextBytes(out);
		if (rnd.nextBoolean()) for (var i = 0; i < out.length; i++) out[i] = (byte) (elem == 2 && i % 2 == 1 ? 0 : (out[i] & 15) - (elem == 1 ? 3 : 0));
		return out;
	}
	@Test void whatIsAcceptedIsSafe() { run(0, Integer.getInteger("j2asm.fuzz", 50_000)); }
	/** Registers that hold an argument, written and read by their own names all the time. */
	@Test void alsoWithTheRegistersOfTheArguments() { scratch = MIXED; often = 3; run(0, Integer.getInteger("j2asm.fuzz", 50_000) * 2 / 5); }
	@Test void alsoWithTheBufferFifth() { scratch = SCRATCH_OF_SIX; run(1, Integer.getInteger("j2asm.fuzz", 50_000) / 5); }
	@Test void alsoWithTheBufferSixth() { scratch = SCRATCH_OF_SIX; run(2, Integer.getInteger("j2asm.fuzz", 50_000) / 5); }
	void run(int shape, int total) {
		int accepted = 0, touching = 0, mixed = 0, looping = 0, runs = 0, endless = 0, refused = 0, refusedAndFaulted = 0, narrowTouching = 0;
		for (var i = 0; i < total; i++) {
			Fn<?> f = switch (shape) { case 0 -> function(); case 1 -> bufferFifth(); default -> bufferSixth(); };
			var after = rnd.nextLong();
			String text = null;
			try { text = asm(f).gas("f"); } catch (AsmError e) { if (!e.getMessage().startsWith("not proven safe")) throw e; if (e.getMessage().contains("in another register") || e.getMessage().contains("by that name")) mixed++; }
			var other = Abi.host() == Abi.WIN64 ? Abi.SYSV : Abi.WIN64; if (text != null) asm(f, other); // accepted here is accepted there
			rnd.setSeed(after);
			var managed = three(Managed.link(f, 5_000), shape); var elsewhere = three(Managed.link(f, 5_000, other), shape);
			rnd.setSeed(after);
			try (var arena = Arena.ofConfined(); var jit = new Jit()) {
				var nat = text == null ? null : three(jit.link(f), shape);
				rnd.setSeed(after);
				if (text != null) { accepted++; if (text.lines().anyMatch(l -> l.contains(" ptr [") && !l.contains("[rsp"))) { touching++; if (tiny) narrowTouching++; } }
				else refused++;
				for (var k = 0; k < 4; k++) {
					var start = start();
					var x = switch (rnd.nextInt(4)) { case 0 -> rnd.nextLong(); case 1 -> -1L; default -> tiny ? start.length / elem - rnd.nextInt(3) : (long) rnd.nextInt(12); }; // for the small elements close to the count, where one too many shows
					var s = arena.allocate(start.length, 8);
					Outcome want;
					try { want = run(managed, s, start, x); }
					catch (AsmFault e) {
						if (e.getMessage().startsWith("stopped after")) { endless++; break; }
						if (text == null) { refusedAndFaulted++; break; }
						throw new AssertionError("accepted, and then: " + e.getMessage() + "\nn=" + start.length / elem + " x=" + x + "\n" + text, e);
					}
					if (nat == null) continue;
					runs++; var what = "n=" + start.length / elem + " x=" + x + "\n" + text;
					assertEquals(want, run(nat, s, start, x), () -> "managed and native differ, " + what);
					assertEquals(want, run(elsewhere, s, start, x), () -> "the other system gives something else, " + what);
				}
			}
		}
		System.out.println(total + " functions: " + accepted + " accepted, " + touching + " of them touching memory (" + narrowTouching + " with the byte and 16-bit instructions), " + runs + " runs native = managed = managed as on the other system, " + endless + " endless; " + refused + " refused, " + mixed + " of them for a register under two names, of which " + refusedAndFaulted + " really faulted in a few tries");
		assertTrue(narrowTouching > total / 300, "too few with the byte and 16-bit instructions");
		assertTrue(touching > total / 100, "the generator makes too few interesting functions to prove anything");
	}
}
