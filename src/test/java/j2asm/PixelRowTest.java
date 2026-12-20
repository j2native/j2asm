package j2asm;

import java.lang.foreign.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.*;
import static j2asm.Asm.*;
import static org.junit.jupiter.api.Assertions.*;

/** The row of pixels gives the same bytes as plain Java, for every length, for the values at which something saturates, and for every y, u and v there is. */
class PixelRowTest {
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
	/** Runs one row between guards, at an address that is not aligned, and compares. */
	static void same(Call4<MemorySegment, MemorySegment, MemorySegment, Long, Void> row, byte[] y, byte[] u, byte[] v, Arena arena) {
		var n = u.length; var uv = arena.allocate(2 * PixelRow.APART); var ys = arena.allocate(2 * n + 1).asSlice(1);
		ys.copyFrom(MemorySegment.ofArray(y)); uv.copyFrom(MemorySegment.ofArray(u)); uv.asSlice(PixelRow.APART).copyFrom(MemorySegment.ofArray(v));
		var out = arena.allocate(8 * n + 72).asSlice(4); out.fill((byte) 0x5A);
		row.call(ys, uv, out.asSlice(32, 8 * n), (long) n);
		var want = new int[2 * n + 17]; Arrays.fill(want, GUARD); System.arraycopy(plain(y, u, v), 0, want, 8, 2 * n);
		assertArrayEquals(want, out.toArray(JAVA_INT_UNALIGNED), "n=" + n);
	}
	static void lengths(Call4<MemorySegment, MemorySegment, MemorySegment, Long, Void> row) {
		var r = new Random(5); var edges = new int[] { 0, 1, 15, 16, 17, 127, 128, 129, 235, 240, 254, 255 };
		for (var n = 0; n <= 200; n++) try (var arena = Arena.ofConfined()) {
			for (var mode = 0; mode < 2; mode++) {
				byte[] y = new byte[2 * n], u = new byte[n], v = new byte[n];
				for (var a : List.of(y, u, v)) if (mode == 0) r.nextBytes(a); else for (var i = 0; i < a.length; i++) a[i] = (byte) edges[r.nextInt(edges.length)];
				same(row, y, u, v, arena);
			}
		}
	}
	@Test void everyLengthNatively() { try (var jit = new Jit()) { lengths(jit.link(PixelRow.row())); } }
	@Test void everyLengthManaged() { lengths(Managed.link(PixelRow.row())); }
	@Test void everyColourThereIs() {
		try (var jit = new Jit(); var arena = Arena.ofConfined()) {
			var row = jit.link(PixelRow.row()); var n = 128;
			var y = arena.allocate(2 * n); var uv = arena.allocate(2 * PixelRow.APART); var out = arena.allocate(8 * n, 4);
			for (var i = 0; i < 256; i++) y.set(JAVA_BYTE, i, (byte) i);
			for (var u = 0; u < 256; u++) for (var v = 0; v < 256; v++) {
				uv.asSlice(0, n).fill((byte) u); uv.asSlice(PixelRow.APART, n).fill((byte) v);
				row.call(y, uv, out, (long) n);
				for (var i = 0; i < 256; i++) if (out.getAtIndex(JAVA_INT, i) != pixel(i, u, v)) fail("y=" + i + " u=" + u + " v=" + v);
			}
		}
	}
	@Test void nothingIsLeftUnchecked() {
		for (var abi : Abi.values()) { var c = asm(PixelRow.row(), abi); assertEquals(0, c.raw()); assertEquals(Set.of(Feature.AVX, Feature.AVX2), c.needs()); }
		try (var jit = new Jit(); var arena = Arena.ofConfined()) {
			var row = jit.link(PixelRow.row()); long n = PixelRow.APART + 1; var big = arena.allocate(8 * n);
			assertThrows(AsmTrap.class, () -> row.call(big, big, big, n));
			assertThrows(IllegalArgumentException.class, () -> row.call(big, big, big.asSlice(0, 8 * 99), 100L));
		}
	}
	/** The same body with u and v in buffers of their own, five parameters: verified and assembled where five fit in registers, and run in managed mode. */
	@Test void fiveParameters() throws Exception {
		Fn<?> f = new Fn<>(List.of(in(i16), in(i8), in(i8), out(i64), len()), retVoid, a -> {
			Ro<El.I16> y = Asm.as(a[0]); Ro<El.I8> u = Asm.as(a[1]), v = Asm.as(a[2]); Rw<El.I64> out = Asm.as(a[3]); Num n = Asm.as(a[4]);
			return PixelRow.row(y, u, v, 0, out, n).given(y.has(n), u.has(n), v.has(n), out.has(n));
		});
		assertEquals(0, asm(f, Abi.SYSV).raw());
		var regs = Abi.SYSV.assign(f.params); var body = f.body(Abi.SYSV, regs); var r = new Random(6);
		for (var n : new int[] { 0, 1, 7, 8, 9, 16, 23, 100 }) try (var arena = Arena.ofConfined()) {
			byte[] y = new byte[2 * n], u = new byte[n], v = new byte[n]; for (var a : List.of(y, u, v)) r.nextBytes(a);
			var out = arena.allocate(8 * n, 8);
			Managed.run(f, body, regs, Managed.STEPS, new Object[] { arena.allocateFrom(JAVA_BYTE, y), arena.allocateFrom(JAVA_BYTE, u), arena.allocateFrom(JAVA_BYTE, v), out, (long) n });
			assertArrayEquals(plain(y, u, v), out.toArray(JAVA_INT), "n=" + n);
		}
	}
}
