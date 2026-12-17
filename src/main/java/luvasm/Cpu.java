package luvasm;

import java.lang.foreign.*;
import java.util.*;
import static luvasm.Asm.*;
import static luvasm.R32.*;
import static luvasm.R64.*;

/** What this machine can run. The processor is asked by two luvasm functions, which need nothing beyond the baseline themselves. */
public final class Cpu {
	private Cpu() {}
	public static final boolean X64 = List.of("amd64", "x86_64").contains(System.getProperty("os.arch"));
	static final Set<Feature> HOST = X64 ? detect() : Set.of();
	/** The features present, less any named in -Dluvasm.hide=AVX2,FMA (for trying out fallbacks). */
	public static Set<Feature> features() { return HOST; }

	/** cpuid(leaf, subleaf) into out[0..3] = eax, ebx, ecx, edx */
	static Fn<Call3<Long, Long, MemorySegment, Void>> cpuidFn() {
		return fn(int64(), int64(), out(i32), retVoid, (leaf, sub, out) -> {
			var o = out.in(R11); // cpuid overwrites rdx, which is an argument register on both systems
			return code(block(
				mov(R11, out), mov(R10, sub), mov(RAX, leaf), mov(RCX, R10), cpuid(),
				mov(dword(o, 0), EAX), mov(dword(o, 1), EBX), mov(dword(o, 2), ECX), mov(dword(o, 3), EDX)).ret()
			).given(out.has(4)).saving(RBX);
		});
	}
	/** Which register states the operating system saves. Only to be called when cpuid says OSXSAVE. */
	static Fn<Call1<Long, Long>> xgetbvFn() { return fn(int64(), retI64, n -> code(block(mov(RCX, n), xgetbv()).ret())); }

	static Set<Feature> detect() {
		var found = EnumSet.noneOf(Feature.class);
		try (var jit = new Jit(); var arena = Arena.ofConfined()) {
			var cpuid = jit.link(cpuidFn());
			var r = arena.allocate(ValueLayout.JAVA_INT, 4);
			cpuid.call(0L, 0L, r);
			var last = r.getAtIndex(ValueLayout.JAVA_INT, 0);
			cpuid.call(1L, 0L, r);
			var c = r.getAtIndex(ValueLayout.JAVA_INT, 2);
			// AVX needs the processor (bit 28), and the system saving the ymm state (OSXSAVE, then XCR0 bits 1 and 2)
			if (bit(c, 27) && bit(c, 28) && (jit.link(xgetbvFn()).call(0L) & 6) == 6) {
				found.add(Feature.AVX);
				if (bit(c, 12)) found.add(Feature.FMA);
				if (last >= 7) { cpuid.call(7L, 0L, r); if (bit(r.getAtIndex(ValueLayout.JAVA_INT, 1), 5)) found.add(Feature.AVX2); }
			}
		}
		for (var h : System.getProperty("luvasm.hide", "").split(",")) if (!h.isBlank()) found.remove(Feature.valueOf(h.strip()));
		return Collections.unmodifiableSet(found);
	}
	static boolean bit(int x, int n) { return (x >> n & 1) != 0; }
}
