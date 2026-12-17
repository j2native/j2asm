package luvasm.trial;

import java.lang.foreign.*;
import java.util.concurrent.TimeUnit;
import jdk.incubator.vector.*;
import luvasm.*;
import org.openjdk.jmh.annotations.*;

/** Dot product of two float arrays: plain Java, the Vector API, and luvasm machine code called through FFM in two ways. */
@State(Scope.Thread) @BenchmarkMode(Mode.AverageTime) @OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1) @Measurement(iterations = 4, time = 1)
@Fork(value = 1, jvmArgs = { "--add-modules=jdk.incubator.vector", "--enable-native-access=ALL-UNNAMED", "-Xmx256m" })
public class DotBench {
	static final VectorSpecies<Float> S = FloatVector.SPECIES_256;
	static final Jit jit = new Jit();
	static final Call3<MemorySegment, MemorySegment, Long, Float> plain = jit.link(Samples.dot()), critical = jit.linkCritical(Samples.dot());

	@Param({ "32", "1024", "16384", "1048576" }) int n;
	float[] a, b;
	MemorySegment na, nb, ha, hb;

	@Setup public void setup() {
		a = new float[n]; b = new float[n];
		for (var i = 0; i < n; i++) { a[i] = i % 7; b[i] = i % 5; }
		var arena = Arena.ofAuto();
		na = arena.allocate(n * 4L, 32).copyFrom(MemorySegment.ofArray(a));
		nb = arena.allocate(n * 4L, 32).copyFrom(MemorySegment.ofArray(b));
		ha = MemorySegment.ofArray(a); hb = MemorySegment.ofArray(b);
	}
	@Benchmark public float javaLoop() {
		var s = 0f;
		for (var i = 0; i < a.length; i++) s += a[i] * b[i];
		return s;
	}
	/** Same shape as the assembly: four accumulators, 32 floats a turn. */
	@Benchmark public float vectorApi() {
		FloatVector s0 = FloatVector.zero(S), s1 = s0, s2 = s0, s3 = s0;
		for (var i = 0; i < a.length; i += 32) {
			s0 = FloatVector.fromArray(S, a, i).fma(FloatVector.fromArray(S, b, i), s0);
			s1 = FloatVector.fromArray(S, a, i + 8).fma(FloatVector.fromArray(S, b, i + 8), s1);
			s2 = FloatVector.fromArray(S, a, i + 16).fma(FloatVector.fromArray(S, b, i + 16), s2);
			s3 = FloatVector.fromArray(S, a, i + 24).fma(FloatVector.fromArray(S, b, i + 24), s3);
		}
		return s0.add(s1).add(s2.add(s3)).reduceLanes(VectorOperators.ADD);
	}
	@Benchmark public float luvasmFfm() { return plain.call(na, nb, (long) n); }
	/** critical(true): no thread-state change, and the Java arrays are passed straight from the heap. */
	@Benchmark public float luvasmCriticalHeap() { return critical.call(ha, hb, (long) n); }
}
