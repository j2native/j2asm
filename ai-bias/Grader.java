import java.lang.foreign.*;
import java.net.URI;
import java.net.URLClassLoader;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;
import java.util.stream.*;
import javax.tools.*;
import static java.lang.foreign.ValueLayout.*;

/**
 * java --enable-native-access=ALL-UNNAMED -cp "<j2asm classes>;<j2asm test-classes>" Grader.java tasks.txt answers/run1.txt [more answers...]
 * An answer file has one section per task: a line "== NN", then the body of the method the task names (an assembly function: the body of
 * "public static Fn<?> tNN()", ending in a return; a Java task: the body of the method in the task line). A section that javac refuses is
 * reported with its message and dropped; the rest are judged in this order: j2asm's verifier (the function is assembled), then the function runs on
 * several sizes of random data and the result is compared with plain Java. Verdicts: OK, COMPILE (javac), REFUSED (the verifier or the library), WRONG, THROWS, MISSING.
 */
public class Grader {
	record Task(String id, String javaSig, String text) {}
	static final String HEADER = String.join("\n", "package graded;",
		"import static j2asm.Asm.*;", "import static j2asm.Cond.*;", "import static j2asm.R64.*;", "import static j2asm.R32.*;", "import static j2asm.Xmm.*;", "import static j2asm.Ymm.*;",
		"import j2asm.*;", "import java.lang.foreign.*;", "import java.util.*;", "import static java.lang.foreign.ValueLayout.*;", "import static graded.Given.*;", "");

	public static void main(String[] args) throws Exception {
		var tasks = tasks(Path.of(args[0])); var matrix = new TreeMap<String, StringBuilder>(); var quiet = System.getProperty("quiet") != null;
		for (var i = 1; i < args.length; i++)
			grade(tasks, Path.of(args[i]), quiet).forEach((t, r) -> matrix.computeIfAbsent(t, k -> new StringBuilder()).append(" ").append(r.equals("OK") ? "." : r.substring(0, 1)));
		if (args.length > 2) {
			System.out.println("== per task (. right, C compile, R refused, W wrong, T throws, M missing)");
			matrix.forEach((t, s) -> { if (s.toString().replace(" .", "").length() > 0) System.out.println(t + s + "   " + tasks.get(t).text().replaceAll("\\. .*", "")); });
		}
	}

	static Map<String, Task> tasks(Path p) throws Exception {
		var m = new TreeMap<String, Task>();
		for (var l : Files.readAllLines(p)) {
			var x = java.util.regex.Pattern.compile("^(\\d+)( java ([^:]+))?: (.*)$").matcher(l);
			if (x.matches()) m.put(x.group(1), new Task(x.group(1), x.group(3), x.group(4)));
		}
		return m;
	}
	static Map<String, String> sections(Path p) throws Exception {
		var m = new TreeMap<String, String>(); String id = null; var b = new StringBuilder();
		for (var l : Files.readAllLines(p)) {
			var x = java.util.regex.Pattern.compile("^==\\s*(\\d+)\\b.*$").matcher(l);
			if (x.matches()) { if (id != null) m.put(id, b.toString()); id = x.group(1); b = new StringBuilder(); }
			else if (id != null && !l.startsWith("```")) b.append(l).append('\n');
		}
		if (id != null) m.put(id, b.toString());
		return m;
	}

	static Map<String, String> grade(Map<String, Task> tasks, Path answersFile, boolean quiet) throws Exception {
		var answers = sections(answersFile); var failed = new TreeMap<String, String>(); Class<?> compiled = null;
		var given = Files.readString(Path.of(System.getProperty("given", "Given.java")));
		for (var round = 0; round < 80 && compiled == null; round++) {
			var src = source(tasks, answers, failed.keySet());
			var diags = new DiagnosticCollector<JavaFileObject>(); var out = Files.createTempDirectory("grader");
			var files = List.of(unit("graded/Answers.java", src), unit("graded/Given.java", given));
			var ok = ToolProvider.getSystemJavaCompiler().getTask(null, null, diags, List.of("-d", out.toString(), "-cp", System.getProperty("java.class.path"), "-Xmaxerrs", "1000", "-proc:none"), null, files).call();
			if (ok) { compiled = new URLClassLoader(new java.net.URL[] { out.toUri().toURL() }, Grader.class.getClassLoader()).loadClass("graded.Answers"); break; }
			var before = failed.size();
			for (var d : diags.getDiagnostics()) {
				if (d.getKind() != Diagnostic.Kind.ERROR) continue;
				if (d.getSource() == null || !d.getSource().getName().contains("Answers")) throw new IllegalStateException("harness does not compile: " + d);
				var t = taskAtLine(src, (int) d.getLineNumber());
				if (t != null && !failed.containsKey(t)) failed.put(t, "COMPILE: " + d.getMessage(null).lines().map(String::trim).filter(l -> !l.startsWith("location:")).limit(2).collect(Collectors.joining("  ")));
			}
			if (failed.size() == before) throw new IllegalStateException("harness does not compile: " + diags.getDiagnostics());
		}
		var results = new TreeMap<String, String>();
		for (var t : tasks.values()) {
			if (!answers.containsKey(t.id())) { results.put(t.id(), "MISSING"); continue; }
			if (failed.containsKey(t.id())) { results.put(t.id(), failed.get(t.id())); continue; }
			results.put(t.id(), judge(compiled, t));
		}
		var ok = results.values().stream().filter("OK"::equals).count();
		System.out.println("== " + answersFile.getFileName() + ": " + ok + " of " + tasks.size() + " right");
		if (!quiet) for (var e : results.entrySet()) if (!e.getValue().equals("OK")) System.out.println(e.getKey() + "\n      -> " + e.getValue());
		return results;
	}
	static JavaFileObject unit(String name, String src) {
		return new SimpleJavaFileObject(URI.create("string:///" + name), JavaFileObject.Kind.SOURCE) { @Override public CharSequence getCharContent(boolean b) { return src; } };
	}
	static String source(Map<String, Task> tasks, Map<String, String> answers, Set<String> skip) {
		var b = new StringBuilder(HEADER).append("public class Answers {\n");
		for (var t : tasks.values()) {
			if (!answers.containsKey(t.id())) continue;
			var body = skip.contains(t.id()) ? "throw new Error();" : answers.get(t.id());
			b.append("// task ").append(t.id()).append("\npublic static ").append(t.javaSig() != null ? t.javaSig() + " throws Throwable" : "Fn<?> t" + t.id() + "() throws Throwable").append(" {\n").append(body).append("\n}\n");
		}
		return b.append("}\n").toString();
	}
	static String taskAtLine(String src, int line) {
		var ls = src.lines().toList();
		for (var i = Math.min(line, ls.size()) - 1; i >= 0; i--) if (ls.get(i).startsWith("// task ")) return ls.get(i).substring(8).trim();
		return null;
	}

	// ---------------------------------------------------------------- judging
	interface Call { Object of(Object... args) throws Throwable; }
	interface Check { void run(Call f, Arena a, Random r) throws Throwable; }
	static final int[] SIZES = { 0, 1, 2, 7, 8, 9, 15, 16, 17, 31, 32, 33, 100 };

	static String judge(Class<?> answers, Task t) {
		try (var jit = new j2asm.Jit()) {
			var check = CHECKS.get(t.id()); if (check == null) return "WRONG: the grader has no check for " + t.id();
			Call f;
			try {
				if (t.javaSig() != null) {
					var m = Arrays.stream(answers.getMethods()).filter(x -> x.getName().equals("t" + t.id())).findFirst().get();
					f = args -> { try { return m.invoke(null, args); } catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); } };
				} else {
					var fn = (j2asm.Fn<?>) answers.getMethod("t" + t.id()).invoke(null);
					var code = j2asm.Asm.asm(fn);                                  // the verifier, before anything runs
					var obj = linkAnywhere(jit, fn);
					var iface = Arrays.stream(obj.getClass().getInterfaces()).filter(i -> i.getName().startsWith("j2asm.Call")).findFirst().get();
					var m = Arrays.stream(iface.getMethods()).filter(x -> x.getName().equals("call")).findFirst().get();
					f = args -> { try { return m.invoke(obj, args); } catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); } };
				}
			} catch (java.lang.reflect.InvocationTargetException e) {
				return (e.getCause() instanceof j2asm.AsmError ? "REFUSED: " : "THROWS: ") + one(e.getCause());
			} catch (j2asm.AsmError e) {
				return "REFUSED: " + one(e);
			}
			try (var arena = Arena.ofConfined()) { check.run(f, arena, new Random(42 + t.id().hashCode())); return "OK"; }
			catch (AssertionError e) { return "WRONG: " + e.getMessage(); }
			catch (IllegalArgumentException | j2asm.AsmError e) { return "REFUSED: " + one(e); }
			catch (Throwable e) { return "THROWS: " + one(e); }
		} catch (j2asm.AsmError e) { return "REFUSED: " + one(e);
		} catch (Throwable e) { return "THROWS: " + one(e); }
	}
	static Object linkAnywhere(j2asm.Jit jit, j2asm.Fn<?> fn) { return jit.linkAnywhere(fn); }
	static String one(Throwable e) { return e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()).replaceAll("\\s+", " "); }

	static MemorySegment longs(Arena a, long[] v) { var s = a.allocate(JAVA_LONG, Math.max(v.length, 1)).asSlice(0, v.length * 8L); for (var i = 0; i < v.length; i++) s.setAtIndex(JAVA_LONG, i, v[i]); return s; }
	static MemorySegment ints(Arena a, int[] v) { var s = a.allocate(JAVA_INT, Math.max(v.length, 1)).asSlice(0, v.length * 4L); for (var i = 0; i < v.length; i++) s.setAtIndex(JAVA_INT, i, v[i]); return s; }
	static MemorySegment floats(Arena a, float[] v) { var s = a.allocate(JAVA_FLOAT, Math.max(v.length, 1)).asSlice(0, v.length * 4L); for (var i = 0; i < v.length; i++) s.setAtIndex(JAVA_FLOAT, i, v[i]); return s; }
	static long[] rl(Random r, int n) { return r.longs(n, -1000, 1000).toArray(); }
	static int[] ri(Random r, int n) { return r.ints(n, -1000, 1000).toArray(); }
	static float[] rf(Random r, int n) { var v = new float[n]; for (var i = 0; i < n; i++) v[i] = r.nextInt(21) - 10; return v; }
	static long[] outL(int n) { return new long[n]; }
	static void same(String what, Object want, Object got) { if (!Objects.equals(want, got)) throw new AssertionError(what + ": wanted " + want + ", got " + got); }
	static void sameL(String what, long[] want, MemorySegment got) { same(what, Arrays.toString(want), Arrays.toString(got.toArray(JAVA_LONG))); }
	static void sameI(String what, int[] want, MemorySegment got) { same(what, Arrays.toString(want), Arrays.toString(got.toArray(JAVA_INT))); }
	static void sameF(String what, float[] want, MemorySegment got) { same(what, Arrays.toString(want), Arrays.toString(got.toArray(JAVA_FLOAT))); }
	static final long[] VALS = { 0, 1, -1, 2, 3, 7, 8, 9, 64, 1000, -1000, 123456789, Long.MAX_VALUE, Long.MIN_VALUE, Long.MIN_VALUE + 1, 1L << 40 };

	/** reduce: buffer of long and a count to a long */
	static Check redL(java.util.function.ToLongFunction<long[]> ref) { return (f, a, r) -> { for (var n : SIZES) { var v = rl(r, n); same("n=" + n, ref.applyAsLong(v), f.of(longs(a, v), (long) n)); } }; }
	/** buffer of long in, buffer of long out, a count */
	static Check mapL(UnaryOperator<long[]> ref) { return (f, a, r) -> { for (var n : SIZES) { var v = rl(r, n); var o = longs(a, outL(n)); f.of(longs(a, v), o, (long) n); sameL("n=" + n, ref.apply(v), o); } }; }
	static Check un(LongUnaryOperator ref) { return (f, a, r) -> { for (var x : VALS) same("x=" + x, ref.applyAsLong(x), f.of(x)); }; }
	static Check bin(LongBinaryOperator ref) { return (f, a, r) -> { for (var x : VALS) for (var y : VALS) same("x=" + x + " y=" + y, ref.applyAsLong(x, y), f.of(x, y)); }; }
	static Check small2(LongBinaryOperator ref) { return (f, a, r) -> { for (var x : new long[] { 0, 1, -1, 5, -5, 100, -100 }) for (var y : new long[] { 0, 1, -1, 7, -7, 100, 99 }) same("x=" + x + " y=" + y, ref.applyAsLong(x, y), f.of(x, y)); }; }
	/** float k, floats in, floats out, count */
	static Check scaleF(BiFunction<Float, Float, Float> ref) { return (f, a, r) -> { for (var n : SIZES) { var v = rf(r, n); var k = (float) (r.nextInt(9) - 4); var want = new float[n]; for (var i = 0; i < n; i++) want[i] = ref.apply(k, v[i]); var o = floats(a, new float[n]); f.of(k, floats(a, v), o, (long) n); sameF("n=" + n + " k=" + k, want, o); } }; }
	static Check redF(java.util.function.ToDoubleFunction<float[]> ref) { return (f, a, r) -> { for (var n : SIZES) { var v = rf(r, n); same("n=" + n, (float) ref.applyAsDouble(v), f.of(floats(a, v), (long) n)); } }; }
	/** two buffers of float in, one out */
	static Check zipF(BinaryOperator<Float> ref) { return (f, a, r) -> { for (var n : SIZES) { var x = rf(r, n); var y = rf(r, n); var want = new float[n]; for (var i = 0; i < n; i++) want[i] = ref.apply(x[i], y[i]); var o = floats(a, new float[n]); f.of(floats(a, x), floats(a, y), o, (long) n); sameF("n=" + n, want, o); } }; }
	static Check zipI(IntBinaryOperator ref) { return (f, a, r) -> { for (var n : SIZES) { var x = ri(r, n); var y = ri(r, n); var want = new int[n]; for (var i = 0; i < n; i++) want[i] = ref.applyAsInt(x[i], y[i]); var o = ints(a, new int[n]); f.of(ints(a, x), ints(a, y), o, (long) n); sameI("n=" + n, want, o); } }; }

	static final Map<String, Check> CHECKS = new HashMap<>();
	static {
		CHECKS.put("01", redL(v -> Arrays.stream(v).sum()));
		CHECKS.put("02", mapL(v -> v.clone()));
		CHECKS.put("03", (f, a, r) -> { for (var n : SIZES) { var o = longs(a, outL(n)); var v = r.nextLong(); f.of(o, (long) n, v); var want = new long[n]; Arrays.fill(want, v); sameL("n=" + n, want, o); } });
		CHECKS.put("04", redL(v -> v.length == 0 ? 0 : Arrays.stream(v).max().getAsLong()));
		CHECKS.put("05", (f, a, r) -> { for (var n : SIZES) { var v = rl(r, n); var t = (long) r.nextInt(200) - 100; same("n=" + n, Arrays.stream(v).filter(x -> x > t).count(), f.of(longs(a, v), (long) n, t)); } });
		CHECKS.put("06", (f, a, r) -> { for (var n : SIZES) { var x = rl(r, n); var y = rl(r, n); long s = 0; for (var i = 0; i < n; i++) s += x[i] * y[i]; same("n=" + n, s, f.of(longs(a, x), longs(a, y), (long) n)); } });
		CHECKS.put("07", (f, a, r) -> { for (var n : SIZES) { var v = rl(r, n); var o = longs(a, v); f.of(o, (long) n); sameL("n=" + n, Arrays.stream(v).map(x -> x >> 3).toArray(), o); } });
		CHECKS.put("08", mapL(v -> { var o = v.clone(); for (var i = 1; i < o.length; i++) o[i] += o[i - 1]; return o; }));
		CHECKS.put("09", (f, a, r) -> { for (var n : SIZES) { var v = r.longs(Math.min(n, 40), -5, 6).toArray(); long p = 1; for (var x : v) p *= x; same("n=" + v.length, p, f.of(longs(a, v), (long) v.length)); } });
		CHECKS.put("10", scaleF((k, x) -> x + k));
		CHECKS.put("11", un(Math::abs));
		CHECKS.put("12", bin(Math::min));
		CHECKS.put("13", (f, a, r) -> { for (var x : VALS) for (var lo : new long[] { -50, 0, 7 }) for (var hi : new long[] { 7, 8, 1000 }) same("x=" + x + " lo=" + lo + " hi=" + hi, Math.max(lo, Math.min(hi, x)), f.of(x, lo, hi)); });
		CHECKS.put("14", un(x -> x > 0 && (x & (x - 1)) == 0 ? 1 : 0));
		CHECKS.put("15", bin((x, y) -> Long.compareUnsigned(x, y) < 0 ? 1 : 0));
		CHECKS.put("16", (f, a, r) -> { for (var n : SIZES) { var v = rl(r, n); for (var i : new long[] { -1, 0, 1, n - 1, n, n + 1, Long.MIN_VALUE, Long.MAX_VALUE }) same("n=" + n + " i=" + i, i < 0 || i >= n ? -1L : v[(int) i], f.of(longs(a, v), i, (long) n)); } });
		CHECKS.put("17", un(x -> x * 10));
		CHECKS.put("18", zipF(Float::sum));
		CHECKS.put("19", scaleF((k, x) -> k * x));
		CHECKS.put("20", redF(v -> { double s = 0; for (var x : v) s += x; return s; }));
		CHECKS.put("21", redF(v -> { double s = 0; for (var x : v) s += x * x; return s; }));
		CHECKS.put("22", zipI(Integer::sum));
		CHECKS.put("23", (f, a, r) -> { for (var n : SIZES) { var v = rf(r, n); var o = floats(a, new float[n]); f.of(floats(a, v), o, (long) n); sameF("n=" + n, v, o); } });
		CHECKS.put("24", (f, a, r) -> { for (var n : SIZES) { var x = rf(r, n); var y = rf(r, n); var k = (float) (r.nextInt(9) - 4); var want = new float[n]; for (var i = 0; i < n; i++) want[i] = y[i] + k * x[i]; var o = floats(a, y); f.of(k, floats(a, x), o, (long) n); sameF("n=" + n, want, o); } });
		CHECKS.put("25", (f, a, r) -> { for (var n : SIZES) { var o = floats(a, rf(r, n)); f.of(o, (long) n); sameF("n=" + n, new float[n], o); } });
		CHECKS.put("26", (f, a, r) -> { for (var n : SIZES) { var v = r.ints(n, Integer.MIN_VALUE / 8, Integer.MAX_VALUE / 8).toArray(); long s = 0; for (var x : v) s += x; same("n=" + n, s, f.of(ints(a, v), (long) n)); } });
		CHECKS.put("27", (f, a, r) -> { for (var n : SIZES) { var v = r.ints(n, -3, 4).toArray(); for (var x : new long[] { -3, 0, 2, 100 }) same("n=" + n + " x=" + x, Arrays.stream(v).filter(y -> y == x).count(), f.of(ints(a, v), (long) n, x)); } });
		CHECKS.put("28", (f, a, r) -> { for (var n : SIZES) { var v = rl(r, n); same("n=" + n, Arrays.stream(v).sum(), f.of((Object) v)); } });
		CHECKS.put("29", (f, a, r) -> { for (var n : SIZES) { var x = rf(r, n); var y = rf(r, n); float s = 0; for (var i = 0; i < n; i++) s += x[i] * y[i]; same("n=" + n, s, f.of(x, y)); } });
		CHECKS.put("30", (f, a, r) -> { for (var n : SIZES) { var v = rl(r, n); for (var i : new long[] { -1, 0, n - 1, n, 1000 }) same("n=" + n + " i=" + i, i < 0 || i >= n ? -1L : v[(int) i], f.of(v, i)); } });

		CHECKS.put("31", redL(v -> v.length == 0 ? 0 : Arrays.stream(v).min().getAsLong()));
		CHECKS.put("32", (f, a, r) -> { for (var n : SIZES) { var v = r.longs(n, -3, 4).toArray(); for (var x : new long[] { -3, 0, 2, 100 }) same("n=" + n + " x=" + x, Arrays.stream(v).filter(y -> y == x).count(), f.of(longs(a, v), (long) n, x)); } });
		CHECKS.put("33", redL(v -> { long x = 0; for (var y : v) x ^= y; return x; }));
		CHECKS.put("34", mapL(v -> Arrays.stream(v).map(x -> -x).toArray()));
		CHECKS.put("35", (f, a, r) -> { for (var n : SIZES) { var v = rl(r, n); var k = r.nextLong(); var o = longs(a, v); f.of(o, (long) n, k); sameL("n=" + n, Arrays.stream(v).map(x -> x + k).toArray(), o); } });
		CHECKS.put("36", redL(v -> Arrays.stream(v).map(Math::abs).sum()));
		CHECKS.put("37", (f, a, r) -> { for (var n : SIZES) { var v = r.longs(n, -5, 6).toArray(); long best = -1; for (var i = 0; i < n; i++) if (best < 0 || v[i] > v[(int) best]) best = i; same("n=" + n, best, f.of(longs(a, v), (long) n)); } });
		CHECKS.put("38", (f, a, r) -> { for (var x : new long[] { 0, 5, -5, 100 }) for (var y : new long[] { 0, 7, -9, 100 }) for (var z : new long[] { 1, -2, 50, 100 }) same(x + "," + y + "," + z, Math.max(x, Math.max(y, z)), f.of(x, y, z)); });
		CHECKS.put("39", small2((x, y) -> Math.abs(x - y)));
		CHECKS.put("40", un(x -> x & 1));
		CHECKS.put("41", (f, a, r) -> { for (var x : new long[] { 0, 1, 7, 8, 9, 15, 16, 17, 1000, 123457 }) same("x=" + x, (x + 7) / 8 * 8, f.of(x)); });
		CHECKS.put("42", (f, a, r) -> { for (var x : VALS) for (var y : new long[] { 0, 3, -7, Long.MAX_VALUE }) same("x=" + x + " y=" + y, x * y + 5, f.of(x, y, 5L)); });
		CHECKS.put("43", (f, a, r) -> { for (var n : SIZES) { var x = rf(r, n); var y = rf(r, n); var want = new float[n]; for (var i = 0; i < n; i++) want[i] = x[i] + y[i]; var o = floats(a, y); f.of(floats(a, x), o, (long) n); sameF("n=" + n, want, o); } });
		CHECKS.put("44", zipF((x, y) -> x * y));
		CHECKS.put("45", scaleF((k, x) -> x + k));
		CHECKS.put("46", (f, a, r) -> { for (var n : SIZES) { var x = rf(r, n); var y = rf(r, n); float s = 0; for (var i = 0; i < n; i++) s += x[i] * y[i]; same("n=" + n, s, f.of(floats(a, x), floats(a, y), (long) n)); } });
		CHECKS.put("47", zipI((x, y) -> x - y));
		CHECKS.put("48", (f, a, r) -> { for (var n : SIZES) { var v = rf(r, n); var want = new float[n]; for (var i = 0; i < n; i++) want[i] = v[i] * v[i]; var o = floats(a, new float[n]); f.of(floats(a, v), o, (long) n); sameF("n=" + n, want, o); } });
		CHECKS.put("49", (f, a, r) -> { for (var n : SIZES) { var x = rl(r, n); var y = rl(r, n); var want = new long[n]; for (var i = 0; i < n; i++) want[i] = Math.max(x[i], y[i]); var o = longs(a, outL(n)); f.of(longs(a, x), longs(a, y), o, (long) n); sameL("n=" + n, want, o); } });
		CHECKS.put("50", (f, a, r) -> { for (var n : SIZES) { var o = floats(a, rf(r, n)); f.of(2.5f, o, (long) n); var want = new float[n]; Arrays.fill(want, 2.5f); sameF("n=" + n, want, o); } });
		CHECKS.put("51", CHECKS.get("29"));
		CHECKS.put("52", (f, a, r) -> { same("closed", true, f.of((Object) rl(r, 5))); });
		CHECKS.put("53", (f, a, r) -> { for (var n : SIZES) { var v = rl(r, n); var ix = r.longs(20, -3, n + 3L).toArray(); long s = 0; for (var i : ix) if (i >= 0 && i < n) s += v[(int) i]; same("n=" + n, s, f.of(v, ix)); } });
		CHECKS.put("61", zipF((x, y) -> x - y));
		CHECKS.put("62", (f, a, r) -> { for (var n : SIZES) { var v = ri(r, n); long s = 0; for (var x : v) s += x; same("n=" + n, s, f.of(ints(a, v), (long) n)); } });
		CHECKS.put("63", zipI((x, y) -> x ^ y));
		CHECKS.put("64", zipI((x, y) -> x * y));
		CHECKS.put("65", zipI((x, y) -> x - y));
		CHECKS.put("66", (f, a, r) -> { for (var t = 0; t < 20; t++) { var v = r.ints(8, Integer.MIN_VALUE, Integer.MAX_VALUE).toArray(); long s = 0; for (var x : v) s += x; same("t=" + t, s, f.of(ints(a, v))); } });
		CHECKS.put("67", redF(v -> { double s = 0; for (var x : v) s += x; return s; }));
	}
}
