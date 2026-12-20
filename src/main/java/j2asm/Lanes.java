package j2asm;

import java.util.Arrays;

/** Vector arithmetic of managed mode, lane by lane. */
final class Lanes {
	static float f(int x) { return Float.intBitsToFloat(x); }
	static int one(V op, int d, int a, int b) {
		return switch (op) {
			case VADDPS, VADDSS -> Float.floatToRawIntBits(f(a) + f(b));
			case VSUBPS -> Float.floatToRawIntBits(f(a) - f(b));
			case VMULPS, VMULSS -> Float.floatToRawIntBits(f(a) * f(b));
			case VFMADD231PS, VFMADD231SS -> Float.floatToRawIntBits(Math.fma(f(a), f(b), f(d)));
			case VXORPS, VPXOR -> a ^ b;
			case VSUBSS -> Float.floatToRawIntBits(f(a) - f(b));
			case VMAXPS -> f(a) > f(b) ? a : b;
			case VMINPS -> f(a) < f(b) ? a : b;
			case VPSUBD -> a - b;
			case VPMULLD -> a * b;
			case VPADDD -> a + b;
			case VPAND -> a & b;
			case VPOR -> a | b;
			case VPANDN -> ~a & b;
			case VPMAXSD -> Math.max(a, b);
			case VPMINSD -> Math.min(a, b);
			case VHADDPS, VPHADDD, VPADDB, VPSUBB, VPAVGB, VPSADBW, VPMAXUB, VPMINUB, VPADDW, VPSUBW, VPMULLW, VPMADDWD, VPMADDUBSW, VPACKSSDW, VPACKUSWB,
				VPUNPCKLBW, VPUNPCKHBW, VPUNPCKLWD, VPUNPCKHWD, VPUNPCKLDQ, VPUNPCKHDQ, VPSHUFB -> throw new IllegalStateException("not lane by lane");
		};
	}
	static void arith(Machine m, Op.Arith i) {
		var d = i.d().asReg().code();
		if ((i.op() == V.VXORPS || i.op() == V.VPXOR) && i.a() == i.b()) { m.v[d] = new int[8]; return; }
		var old = i.op().accumulates() ? m.get(i.d().asReg()) : new int[8];
		var a = m.get(i.a().asReg());
		var b = m.lanes(i.b(), i.d().wide());
		var small = SmallLanes.arith(i.op(), a, b, i.d().wide());
		if (small != null) { m.v[d] = small; return; }
		var out = new int[8]; // an xmm instruction clears the upper half
		for (var k = 0; k < (i.d().wide() ? 8 : 4); k++) {
			if (i.op() != V.VHADDPS && i.op() != V.VPHADDD) { out[k] = one(i.op(), old[k], a[k], b[k]); continue; }
			var from = k % 4 < 2 ? a : b; // pairs of a, then pairs of b, in each 128-bit half
			var at = k / 4 * 4 + k % 2 * 2;
			out[k] = i.op() == V.VPHADDD ? from[at] + from[at + 1] : Float.floatToRawIntBits(f(from[at]) + f(from[at + 1]));
		}
		m.v[d] = out;
	}
	/** Lane 0 only; lanes 1 to 3 come from a, or from d when it accumulates. */
	static void scalar(Machine m, Op.Scalar i) {
		var a = m.get((Reg) i.a());
		var old = i.op().accumulates() ? m.get((Reg) i.d()) : a;
		var b = switch (i.b()) { case Xmm r -> m.get((Reg) r); case Mem32 x -> m.lanes(m.at(x.addr(), 4, false)); };
		var out = Arrays.copyOf(Arrays.copyOf(old, 4), 8);
		out[0] = one(i.op(), old[0], a[0], b[0]);
		m.v[i.d().code()] = out;
	}
}
