package j2asm;

import java.util.function.IntUnaryOperator;

/**
 * Byte and 16-bit lanes of managed mode, cut out of the machine's eight 32-bit ones (lane 0 holds bytes 0 to 3, the lowest first). Packing, interleaving
 * and shuffling never cross from one 128-bit half into the other: the ymm form does to each half what the xmm form does to its one.
 */
final class SmallLanes {
	static int u8(int[] x, int k) { return x[k >> 2] >>> (k & 3) * 8 & 0xff; }
	static int s8(int[] x, int k) { return (byte) u8(x, k); }
	static int u16(int[] x, int k) { return x[k >> 1] >>> (k & 1) * 16 & 0xffff; }
	static int s16(int[] x, int k) { return (short) u16(x, k); }
	/** n lanes of bytes made by f, everything above them zero. */
	static int[] bytes(int n, IntUnaryOperator f) { var out = new int[8]; for (var k = 0; k < n; k++) out[k >> 2] |= (f.applyAsInt(k) & 0xff) << (k & 3) * 8; return out; }
	static int[] words(int n, IntUnaryOperator f) { var out = new int[8]; for (var k = 0; k < n; k++) out[k >> 1] |= (f.applyAsInt(k) & 0xffff) << (k & 1) * 16; return out; }
	static int[] ints(int n, IntUnaryOperator f) { var out = new int[8]; for (var k = 0; k < n; k++) out[k] = f.applyAsInt(k); return out; }
	static int signed16(int x) { return Math.clamp(x, Short.MIN_VALUE, Short.MAX_VALUE); }

	/** The result of op, or null when it works on whole 32-bit lanes. */
	static int[] arith(V op, int[] a, int[] b, boolean wide) {
		int nb = wide ? 32 : 16, nw = nb / 2, nd = nb / 4;
		return switch (op) {
			case VPADDB -> bytes(nb, k -> u8(a, k) + u8(b, k));
			case VPSUBB -> bytes(nb, k -> u8(a, k) - u8(b, k));
			case VPAVGB -> bytes(nb, k -> u8(a, k) + u8(b, k) + 1 >> 1);
			case VPMAXUB -> bytes(nb, k -> Math.max(u8(a, k), u8(b, k)));
			case VPMINUB -> bytes(nb, k -> Math.min(u8(a, k), u8(b, k)));
			case VPSADBW -> ints(nd, k -> { var sum = 0; if (k % 2 == 0) for (var j = 4 * k; j < 4 * k + 8; j++) sum += Math.abs(u8(a, j) - u8(b, j)); return sum; }); // one sum for each 64 bits
			case VPADDW -> words(nw, k -> u16(a, k) + u16(b, k));
			case VPSUBW -> words(nw, k -> u16(a, k) - u16(b, k));
			case VPMULLW -> words(nw, k -> u16(a, k) * u16(b, k));
			case VPMADDWD -> ints(nd, k -> s16(a, 2 * k) * s16(b, 2 * k) + s16(a, 2 * k + 1) * s16(b, 2 * k + 1));
			case VPMADDUBSW -> words(nw, k -> signed16(u8(a, 2 * k) * s8(b, 2 * k) + u8(a, 2 * k + 1) * s8(b, 2 * k + 1))); // a unsigned, b signed
			case VPACKSSDW -> words(nw, k -> signed16((k % 8 < 4 ? a : b)[k / 8 * 4 + k % 4]));
			case VPACKUSWB -> bytes(nb, k -> Math.clamp(s16(k % 16 < 8 ? a : b, k / 16 * 8 + k % 8), 0, 255));
			case VPUNPCKLBW -> bytes(nb, k -> u8(k % 2 == 0 ? a : b, k / 16 * 16 + k % 16 / 2));
			case VPUNPCKHBW -> bytes(nb, k -> u8(k % 2 == 0 ? a : b, k / 16 * 16 + k % 16 / 2 + 8));
			case VPUNPCKLWD -> words(nw, k -> u16(k % 2 == 0 ? a : b, k / 8 * 8 + k % 8 / 2));
			case VPUNPCKHWD -> words(nw, k -> u16(k % 2 == 0 ? a : b, k / 8 * 8 + k % 8 / 2 + 4));
			case VPUNPCKLDQ -> ints(nd, k -> (k % 2 == 0 ? a : b)[k / 4 * 4 + k % 4 / 2]);
			case VPUNPCKHDQ -> ints(nd, k -> (k % 2 == 0 ? a : b)[k / 4 * 4 + k % 4 / 2 + 2]);
			case VPSHUFB -> bytes(nb, k -> (u8(b, k) & 0x80) != 0 ? 0 : u8(a, k / 16 * 16 + (u8(b, k) & 15)));
			default -> null;
		};
	}
	static int[] widen(Widening op, int[] s, boolean wide) {
		var n = (wide ? 32 : 16) / op.to;
		return switch (op) { case VPMOVZXBW -> words(n, k -> u8(s, k)); case VPMOVZXBD -> ints(n, k -> u8(s, k)); case VPMOVZXWD -> ints(n, k -> u16(s, k)); };
	}
	static int[] shift(VShift op, int[] s, int n, boolean wide) {
		int nw = wide ? 16 : 8, nd = wide ? 8 : 4;
		return switch (op) {
			case VPSRLW -> words(nw, k -> u16(s, k) >> n); case VPSRAW -> words(nw, k -> s16(s, k) >> n); case VPSLLW -> words(nw, k -> u16(s, k) << n);
			case VPSRLD -> ints(nd, k -> s[k] >>> n); case VPSRAD -> ints(nd, k -> s[k] >> n); case VPSLLD -> ints(nd, k -> s[k] << n);
		};
	}
	/** The lowest one or two bytes of x into every lane of that size. */
	static int[] spread(int x, int size, boolean wide) { var n = (wide ? 32 : 16) / size; return size == 1 ? bytes(n, k -> x) : words(n, k -> x); }
	/** Two bits of order for each lane of a half say which lane of the same half it gets. */
	static int[] shufd(int[] s, int order, boolean wide) { return ints(wide ? 8 : 4, k -> s[k / 4 * 4 + (order >> 2 * (k % 4) & 3)]); }
	/** Four bits for each half of the result: 0 and 1 are the halves of a, 2 and 3 those of b, and 8 clears it. */
	static int[] perm128(int[] a, int[] b, int pick) { return ints(8, k -> { var p = pick >> k / 4 * 4 & 15; return (p & 8) != 0 ? 0 : ((p & 2) == 0 ? a : b)[(p & 1) * 4 + k % 4]; }); }
}
