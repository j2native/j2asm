package j2asm;

import java.lang.foreign.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.*;
import static j2asm.Asm.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

/** The row of pixels gives the same bytes as plain Java, for every length, for the values at which something saturates, and for every y, u and v there is. */
class PixelRowTest {
	interface Row { void of(MemorySegment y, MemorySegment u, MemorySegment v, MemorySegment out, long n); }
	static int held(int x) { return Math.clamp(x, 0, 255); }
	static int pixel(int y, int u, int v) {
		int c = (y - 16) * 298, d = u - 128, e = v - 128;
		return held(c + 541 * d + 128 >> 8) | held(c - 55 * d - 136 * e + 128 >> 8) << 8 | held(c + 459 * e + 128 >> 8) << 16 | 255 << 24;
	}
	static int[] plain(byte[] y, byte[] u, byte[] v) {
		var out = new int[y.length];
		for (var i = 0; i < out.length; i++) out[i] = pixel(y[i] & 0xff, u[i / 2] & 0xff, v[i / 2] & 0xff);
		return out;
	}
	static final int GUARD = 0x5A5A5A5A;
	static MemorySegment odd(Arena arena, byte[] a) { var s = arena.allocate(a.length + 1).asSlice(1); s.copyFrom(MemorySegment.ofArray(a)); return s; }
	/** Runs one row between guards, at addresses that are not aligned, and compares. */
	static void same(Row row, byte[] y, byte[] u, byte[] v, Arena arena) {
		var n = u.length; var out = arena.allocate(8 * n + 72).asSlice(4); out.fill((byte) 0x5A);
		row.of(odd(arena, y), odd(arena, u), odd(arena, v), out.asSlice(32, 8 * n), n);
		var want = new int[2 * n + 17]; Arrays.fill(want, GUARD); System.arraycopy(plain(y, u, v), 0, want, 8, 2 * n);
		assertArrayEquals(want, out.toArray(JAVA_INT_UNALIGNED), "n=" + n);
	}
	static void lengths(Row row) {
		var r = new Random(5); var edges = new int[] { 0, 1, 15, 16, 17, 127, 128, 129, 235, 240, 254, 255 };
		for (var n = 0; n <= 200; n++) try (var arena = Arena.ofConfined()) {
			for (var mode = 0; mode < 2; mode++) {
				byte[] y = new byte[2 * n], u = new byte[n], v = new byte[n];
				for (var a : List.of(y, u, v)) if (mode == 0) r.nextBytes(a); else for (var i = 0; i < a.length; i++) a[i] = (byte) edges[r.nextInt(edges.length)];
				same(row, y, u, v, arena);
			}
		}
	}
	@Test void everyLengthNatively() { try (var jit = new Jit()) { lengths(jit.link(PixelRow.row())::call); lengths(jit.link(PixelRow.row(), Row.class)); } }
	@Test void everyLengthManaged() { lengths(Managed.link(PixelRow.row())::call); }
	/** The calling convention of the other system too: there the arguments sit in other registers, and managed mode does not mind which system it runs on. */
	@Test void everyLengthForEachSystem() {
		for (var abi : Abi.values()) {
			var f = PixelRow.row(); var regs = abi.assign(f.params); var body = f.body(abi, regs);
			lengths((y, u, v, out, n) -> Managed.run(f, body, regs, Names.of(f, abi, body), Managed.STEPS, new Object[] { y, u, v, out, n }));
		}
	}
	@Test void everyColourThereIs() {
		try (var jit = new Jit(); var arena = Arena.ofConfined()) {
			var row = jit.link(PixelRow.row(), Row.class); var n = 128;
			MemorySegment y = arena.allocate(2 * n), us = arena.allocate(n), vs = arena.allocate(n), out = arena.allocate(8 * n, 4);
			for (var i = 0; i < 256; i++) y.set(JAVA_BYTE, i, (byte) i);
			for (var u = 0; u < 256; u++) for (var v = 0; v < 256; v++) {
				us.fill((byte) u); vs.fill((byte) v);
				row.of(y, us, vs, out, n);
				for (var i = 0; i < 256; i++) if (out.getAtIndex(JAVA_INT, i) != pixel(i, u, v)) fail("y=" + i + " u=" + u + " v=" + v);
			}
		}
	}
	@Test void nothingIsLeftUnchecked() {
		for (var abi : Abi.values()) { var c = asm(PixelRow.row(), abi); assertEquals(0, c.raw()); assertEquals(Set.of(Feature.AVX, Feature.AVX2), c.needs()); }
		try (var jit = new Jit(); var arena = Arena.ofConfined()) {
			var row = jit.link(PixelRow.row()); var big = arena.allocate(800);
			for (var k = 0; k < 4; k++) { // each buffer in turn one element short
				var s = new MemorySegment[] { big, big, big, big }; s[k] = big.asSlice(0, new long[] { 199, 99, 99, 799 }[k]);
				assertThrows(IllegalArgumentException.class, () -> row.call(s[0], s[1], s[2], s[3], 100L));
			}
		}
	}
	/** Written out as assembler source with a header, linked into a C program and called from there. */
	@Test void calledFromC() throws Exception {
		var dir = Files.createTempDirectory("j2asm"); var files = new NativeFiles(Abi.host()).function("pixel_row", "pixelRow", PixelRow.row());
		Files.writeString(dir.resolve("pixel_row.s"), files.asm()); Files.writeString(dir.resolve("pixel_row.h"), files.header());
		try (var c = PixelRowTest.class.getResourceAsStream("pixel_row_check.c")) { Files.copy(c, dir.resolve("check.c")); }
		var cc = OracleTest.cc(dir); assumeTrue(cc != null, "no C compiler");
		assertEquals(0, OracleTest.run(dir, cc, "-O1", "-Wall", "-Werror", "check.c", "pixel_row.s", "-o", "check.exe"), () -> OracleTest.log(dir));
		assertEquals(0, OracleTest.run(dir, dir.resolve("check.exe").toString()), () -> OracleTest.log(dir));
	}
}
