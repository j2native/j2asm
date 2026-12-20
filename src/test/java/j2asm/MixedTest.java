package j2asm;

import java.lang.foreign.*;
import java.nio.ByteBuffer;
import java.util.*;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static j2asm.Asm.*;
import static j2asm.R64.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Random functions of one to six parameters of every kind in every order: several buffers, each with elements of its own size, counts, numbers and floats.
 * FuzzTest has one buffer and no float. Whatever is accepted gives the same result and the same bytes in and around every buffer on the processor and in
 * managed mode of both systems. More of them: -Dj2asm.mixed=100000 -Dj2asm.seed=7
 */
class MixedTest {
	static final List<El<?>> ELEMENTS = List.of(i8, i16, i32, f32, i64, f64);
	static final int AROUND = 32;
	final Random rnd = new Random(Long.getLong("j2asm.seed", 1));
	final RandomSmall small = new RandomSmall(rnd, this::r);
	boolean oneIn(int n) { return rnd.nextInt(n) == 0; }
	<T> T pick(List<T> a) { return a.get(rnd.nextInt(a.size())); }
	/** Nearly always one of the three that are set at the start, now and then one that holds an argument on some system. */
	R64 r() { return oneIn(40) ? pick(List.of(RCX, RDX, R8, R9, R10, R11)) : pick(List.of(RAX, RBX, R12)); }

	P<?, ?> buffer() { var el = pick(ELEMENTS); return oneIn(3) ? in(el) : out(el); }
	Fn<?> function() {
		var params = new ArrayList<P<?, ?>>();
		for (var n = 1 + rnd.nextInt(6); n > 0; n--) params.add(switch (params.isEmpty() ? 0 : rnd.nextInt(8)) { case 0, 1, 2 -> buffer(); case 3, 4 -> len(); case 5 -> int64(); default -> float32(); });
		Collections.shuffle(params, rnd);
		var res = oneIn(3) ? retF32 : retI64; var seed = rnd.nextLong();
		return new Fn<>(params, res, args -> { rnd.setSeed(seed); return body(args, res == retF32); });
	}
	Body body(Object[] args, boolean givesFloat) {
		var buffers = new ArrayList<Ptr<?>>(); var numbers = new ArrayList<Num>(); var floats = new ArrayList<Xmm>(); var given = new ArrayList<Pre>(); var holds = new HashMap<Ptr<?>, Integer>();
		for (var x : args) switch (x) { case Ptr<?> p -> buffers.add(p); case Num n -> numbers.add(n); default -> floats.add((Xmm) x); }
		for (var p : buffers) {
			var count = (16 + rnd.nextInt(60)) / p.region().elem(); holds.put(p, count);
			if (numbers.isEmpty() || oneIn(2)) given.add(p.has(count)); else { var n = pick(numbers); given.add(p.has(n)); given.add(n.atLeast(count)); }
		}
		var first = new ArrayList<Straight>(); var way = new ArrayList<Straight>(); var last = new ArrayList<Straight>();
		for (var r : List.of(RAX, RBX, R12)) first.add(numbers.isEmpty() || oneIn(2) ? mov(r, (long) rnd.nextInt(40)) : mov(r, pick(numbers)));
		var kept = floats.isEmpty() ? -1 : rnd.nextInt(3); // a float argument goes into this register, into its lowest lane or into all
		if (kept >= 0) { var k = pick(floats); first.add(oneIn(2) ? vaddss(Xmm.values()[kept], k, k) : vbroadcastss(Ymm.values()[kept], k)); }
		for (var v = 0; v < 3; v++) if (v != kept && !oneIn(20)) first.add(vpxor(Ymm.values()[v], Ymm.values()[v], Ymm.values()[v]));
		for (var part : List.of(first, way, last)) for (var i = rnd.nextInt(5); i > 0; i--) part.add(line(buffers, numbers, holds));
		last.add(givesFloat ? new Op.BroadcastX(Xmm.XMM0, small.x()) : oneIn(2) ? mov(RAX, r()) : vmovq(RAX, small.x()));
		var b = new Label("way"); var c = new Label("last");
		return code(block(first.toArray(Straight[]::new)).when(cmp(r(), rnd.nextInt(40)), Cond.of(rnd.nextInt(16)), b).orElse(c), block(b, way.toArray(Straight[]::new)).jmp(c), block(c, last.toArray(Straight[]::new)).ret())
			.given(given.toArray(Pre[]::new)).saving(RBX, R12);
	}
	Straight line(List<Ptr<?>> buffers, List<Num> numbers, Map<Ptr<?>, Integer> holds) {
		return switch (rnd.nextInt(10)) {
			case 0, 1, 2, 3 -> {
				var p = pick(buffers); var width = 1 << rnd.nextInt(6); var free = holds.get(p) - Math.ceilDiv(width, p.region().elem());
				yield (Straight) small.memory(MemOps.at(p, null, rnd.nextInt(Math.max(free, 0) + 1) + (oneIn(30) ? 1 : 0)), p.region().writable(), width);
			}
			case 4, 5, 6 -> (Straight) small.registers();
			case 7 -> numbers.isEmpty() ? not(r()) : add(r(), pick(numbers));
			case 8 -> oneIn(8) ? mov(r(), pick(buffers)) : lea(r(), r(), r(), 4, rnd.nextInt(9));
			default -> oneIn(2) ? vmovd(R32.values()[r().code()], small.x()) : vbroadcastss(small.y(), small.x());
		};
	}

	interface Call { Object call(Object[] args) throws Throwable; }
	/** The result and every byte of the memory, always from the same start. */
	static List<Object> run(Call f, Object[] args, MemorySegment memory, byte[] start) throws Throwable {
		memory.copyFrom(MemorySegment.ofArray(start)); var result = f.call(args);
		return Arrays.asList(result, ByteBuffer.wrap(memory.toArray(JAVA_BYTE)));
	}
	/** Arguments that keep the contract; each buffer holds exactly what it promises, with some bytes between one and the next. */
	static Object[] arguments(Fn<?> f, List<Pre> contract, Random data, MemorySegment memory) {
		var args = new Object[f.params.size()]; var at = (long) AROUND;
		for (var i = 0; i < args.length; i++) args[i] = f.params.get(i).kind == Kind.FLOAT32 ? (Object) ((data.nextInt(2000) - 1000) / 8f) : (Object) (long) data.nextInt(80);
		for (var c : contract) if (c instanceof Rule.AtLeast a) args[a.param()] = Math.max((long) args[a.param()], a.k());
		for (var c : contract) if (c instanceof Rule.Has h) { var size = h.region().elem() * (h.lenParam() < 0 ? h.count() : (long) args[h.lenParam()]); args[h.region().param()] = memory.asSlice(at, size); at += size + AROUND; }
		return args;
	}
	@Test void theSameEverywhere() throws Throwable {
		int total = Integer.getInteger("j2asm.mixed", 6_000), accepted = 0; var data = new Random(5); var start = new byte[6 * (80 * 8 + AROUND) + AROUND];
		for (var i = 0; i < total; i++) {
			var f = function(); var after = rnd.nextLong();
			try (var arena = Arena.ofConfined(); var jit = new Jit()) {
				var text = asm(f).gas("f"); var memory = arena.allocate(start.length, 8); var nat = jit.handle(f); accepted++;
				for (var k = 0; k < 3; k++) {
					data.nextBytes(start); var abi = Abi.host(); var args = arguments(f, f.body(abi, abi.assign(f.params)).contract, data, memory); var want = run(nat::invokeWithArguments, args, memory, start);
					for (var other : Abi.values()) {
						var regs = other.assign(f.params); var body = f.body(other, regs); var names = Names.of(f, other, body);
						assertEquals(want, assertDoesNotThrow(() -> run(x -> Managed.run(f, body, regs, names, 1_000, x), args, memory, start), () -> "accepted, and then a fault\n" + text), () -> "the processor and managed mode of " + other + " differ, " + Arrays.toString(args) + "\n" + text);
					}
				}
			} catch (AsmError e) { if (!e.getMessage().startsWith("not proven safe")) throw e; }
			rnd.setSeed(after);
		}
		System.out.println(total + " functions with parameters of every kind: " + accepted + " accepted, " + 3 * accepted + " runs native = managed as on either system");
		assertTrue(accepted > total / 5, "the generator makes too few functions that are accepted to prove anything");
	}
}
