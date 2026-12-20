package j2asm;

import java.lang.foreign.MemorySegment;
import j2asm.El.*;
import static j2asm.Asm.*;
import static j2asm.Cond.*;
import static j2asm.R32.*;
import static j2asm.R64.*;
import static j2asm.Xmm.*;
import static j2asm.Ymm.*;

/**
 * One row of brightness y (a byte for each pixel) and colour u, v (a byte for each pair of pixels) to pixels of four bytes: blue, green, red, 255.
 * With c = 298 (y - 16), d = u - 128, e = v - 128: red = c + 459e + 128 >> 8, green = c - 55d - 136e + 128 >> 8, blue = c + 541d + 128 >> 8, each held to 0..255.
 * <p>
 * Everything is declared per pair of pixels: y in elements of 2 bytes, out in elements of 8, u and v in bytes. So one index and one count serve all buffers,
 * and the verifier needs no fact but "i + 8 is at most n". out may not overlap the others.
 */
public final class PixelRow {
	/** How far behind u the v bytes lie in the form with four parameters, and so the longest row it takes, in pairs. */
	public static final int APART = 4096;

	/** n pairs of pixels; uv holds the u bytes from 0 and the v bytes from APART. */
	public static Fn<Call4<MemorySegment, MemorySegment, MemorySegment, Long, Void>> row() {
		return fn(in(i16), in(i8), out(i64), len(), retVoid, (y, uv, out, n) -> row(y, uv, uv, APART, out, n).given(y.has(n), uv.has(2 * APART), out.has(n)));
	}
	/** Two 16-bit factors side by side: vpmaddwd multiplies a pair of numbers by them and adds the products. */
	static int factors(int first, int second) { return first & 0xffff | second << 16; }
	static long two(int low, int high) { return low & 0xffffffffL | (long) high << 32; }

	/** v is read vAt bytes behind its pointer; when that is not 0, a row longer than vAt traps. */
	static Body row(Ro<I16> y, Ro<I8> u, Ro<I8> v, int vAt, Rw<I64> out, Num n) {
		var start = new Label("start"); var tooLong = new Label("tooLong"); var wide = new Label("wide"); var head = new Label("head"); var last = new Label("last"); var again = new Label("again");
		var one = new Label("one"); var pair = new Label("pair"); var done = new Label("done");
		R64 i = RAX;
		var bias = 128 - 16 * 298; // what c and the rounding add besides 298y
		var begin = block(start,
			// ymm4 = the factors (298 0) (541 459) (-55 -136), ymm5 = what is added for red, green and blue, and 255 255; the same in both halves
			mov(RAX, two(factors(298, 0), factors(-55, -136))), vmovq(XMM4, RAX), mov(RAX, two(factors(541, 459), 0)), vmovq(XMM0, RAX), vpunpckldq(XMM4, XMM4, XMM0), vperm2i128(YMM4, YMM4, YMM4, 0x00),
			mov(RAX, two(bias - 128 * 459, bias - 128 * 541)), vmovq(XMM5, RAX), mov(RAX, two(bias + 128 * (55 + 136), factors(255, 255))), vmovq(XMM0, RAX), vpunpckldq(XMM5, XMM5, XMM0), vperm2i128(YMM5, YMM5, YMM5, 0x00),
			xor(EAX, EAX)).when(cmp(n, 8), B, one).orElse(wide);
		// eight pairs a turn. The first and the second pixels of the pairs are worked on apart; their 298y wait in the part of the row that is written at the end.
		var turn = block(wide,
			vpmovzxbw(YMM0, xmmword(y, i)), vpsrld(YMM1, YMM0, 16), vpshufd(YMM2, YMM4, 0x00), vpmaddwd(YMM0, YMM0, YMM2), vpmaddwd(YMM1, YMM1, YMM2),
			vmovdqu(ymmword(out, i), YMM0), vmovdqu(ymmword(out, i, 4), YMM1),
			// red: 459v
			vpmovzxbd(YMM0, qword(v, i, vAt)), vpslld(YMM0, YMM0, 16), vpshufd(YMM1, YMM4, 0x55), vpmaddwd(YMM2, YMM0, YMM1), vpshufd(YMM3, YMM5, 0x00), vpaddd(YMM2, YMM2, YMM3),
			vpaddd(YMM3, YMM2, ymmword(out, i)), vpaddd(YMM2, YMM2, ymmword(out, i, 4)), vpsrad(YMM3, YMM3, 8), vpsrad(YMM2, YMM2, 8), vpackssdw(YMM3, YMM3, YMM2),
			// blue: 541u
			vpmovzxbd(YMM2, qword(u, i)), vpor(YMM0, YMM0, YMM2), vpmaddwd(YMM2, YMM2, YMM1), vpshufd(YMM1, YMM5, 0xAA), vpaddd(YMM2, YMM2, YMM1),
			vpaddd(YMM1, YMM2, ymmword(out, i)), vpaddd(YMM2, YMM2, ymmword(out, i, 4)), vpsrad(YMM1, YMM1, 8), vpsrad(YMM2, YMM2, 8), vpackssdw(YMM1, YMM1, YMM2), vpackuswb(YMM1, YMM1, YMM3),
			// green: -55u - 136v
			vpshufd(YMM2, YMM4, 0xAA), vpmaddwd(YMM0, YMM0, YMM2), vpshufd(YMM2, YMM5, 0x55), vpaddd(YMM0, YMM0, YMM2),
			vpaddd(YMM2, YMM0, ymmword(out, i)), vpaddd(YMM0, YMM0, ymmword(out, i, 4)), vpsrad(YMM2, YMM2, 8), vpsrad(YMM0, YMM0, 8), vpackssdw(YMM2, YMM2, YMM0), vpshufd(YMM0, YMM5, 0xFF), vpackuswb(YMM2, YMM2, YMM0),
			// in each half ymm1 = 4 blue, 4 blue of the second pixels, the same of red; ymm2 = green likewise, then 255
			vpunpcklbw(YMM0, YMM1, YMM2), vpunpckhbw(YMM1, YMM1, YMM2), vpunpcklwd(YMM2, YMM0, YMM1), vpunpckhwd(YMM0, YMM0, YMM1), vpunpckldq(YMM1, YMM2, YMM0), vpunpckhdq(YMM2, YMM2, YMM0),
			vperm2i128(YMM0, YMM1, YMM2, 0x20), vperm2i128(YMM1, YMM1, YMM2, 0x31), vmovdqu(ymmword(out, i), YMM0), vmovdqu(ymmword(out, i, 4), YMM1),
			add(i, 8)).jmp(head);
		// a row shorter than eight pairs, pair by pair: blue and red in the lanes of xmm3, green and 255 in those of xmm1
		var single = block(pair,
			movzx(R11D, word(y, i)), vmovd(XMM0, R11D), vpmovzxbd(XMM0, XMM0), vpshufd(XMM0, XMM0, 0x50), vpshufd(XMM1, XMM4, 0x00), vpmaddwd(XMM0, XMM0, XMM1),
			movzx(R11D, byte_(u, i)), vmovd(XMM1, R11D), movzx(R11D, byte_(v, i, vAt)), vmovd(XMM2, R11D), vpslld(XMM2, XMM2, 16),
			vpunpckldq(XMM3, XMM1, XMM2), vpshufd(XMM3, XMM3, 0x44), vpor(XMM1, XMM1, XMM2), vpshufd(XMM1, XMM1, 0x00),
			vpshufd(XMM2, XMM4, 0x55), vpmaddwd(XMM3, XMM3, XMM2), vpshufd(XMM2, XMM5, 0x22), vpaddd(XMM3, XMM3, XMM2), vpaddd(XMM3, XMM3, XMM0), vpsrad(XMM3, XMM3, 8),
			vpshufd(XMM2, XMM4, 0xAA), vpmaddwd(XMM1, XMM1, XMM2), vpshufd(XMM2, XMM5, 0xDD), vpaddd(XMM1, XMM1, XMM2), vpaddd(XMM1, XMM1, XMM0), vpsrad(XMM1, XMM1, 8),
			vpackssdw(XMM3, XMM3, XMM1), vpackuswb(XMM3, XMM3, XMM3), vpshufd(XMM1, XMM3, 0x01), vpunpcklbw(XMM3, XMM3, XMM1), vmovq(qword(out, i), XMM3),
			inc(i)).jmp(one);
		var rest = new Block[] { begin, turn,
			block(head, lea(R11, i, 8)).when(cmp(R11, n), BE, wide).orElse(last),
			block(last).when(cmp(i, n), AE, done).orElse(again),
			block(again, mov(i, n), sub(i, 8)).jmp(wide),                  // the last eight pairs once more, some of them for the second time
			block(one).when(cmp(i, n), AE, done).orElse(pair), single,
			block(done).ret() };
		if (vAt == 0) return code(rest);
		var all = new java.util.ArrayList<>(java.util.List.of(block().when(cmp(n, vAt), A, tooLong).orElse(start))); all.addAll(java.util.List.of(rest)); all.add(block(tooLong).trap());
		return code(all.toArray(Block[]::new));
	}
	private PixelRow() {}
}
