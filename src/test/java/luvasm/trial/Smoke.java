package luvasm.trial;

import java.lang.foreign.*;
import luvasm.*;
import static java.lang.foreign.ValueLayout.*;

/** The sample functions on whatever system this is, without a test framework. */
public final class Smoke {
	public static void main(String[] args) {
		try (var jit = new Jit(); var arena = Arena.ofConfined()) {
			var a = arena.allocate(JAVA_FLOAT, 70); var b = arena.allocate(JAVA_FLOAT, 70);
			for (var i = 0; i < 70; i++) { a.setAtIndex(JAVA_FLOAT, i, i); b.setAtIndex(JAVA_FLOAT, i, 2); }
			var sum = jit.link(Samples.sumTo()).call(100L);
			var dot = jit.link(Samples.dot()).call(a, b, 70L);
			jit.link(Samples.axpy()).call(3f, a, b, 70L);
			var trap = "none";
			try { jit.link(Samples.checkedGet()).call(a, -1L, 5L); } catch (AsmTrap t) { trap = t.getMessage(); }
			var ok = sum == 5050 && dot == 4830f && b.getAtIndex(JAVA_FLOAT, 69) == 209f && trap.contains("outOfRange");
			System.out.println(System.getProperty("os.name") + " " + Abi.host() + " " + Cpu.features() + " sum=" + sum + " dot=" + dot + " trap=" + trap + (ok ? " OK" : " WRONG"));
		}
	}
}
