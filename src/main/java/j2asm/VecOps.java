package j2asm;

import static j2asm.V.*;

/** AVX, AVX2 and FMA3. W is the register width; one method covers xmm and ymm, and a mixture does not compile. */
public abstract class VecOps extends IntOps {
	static <W extends Vec<W>> Keeps v(V op, W d, W a, VSrc<W> b) { return new Op.Arith(op, d, a, b); }
	public static <W extends Vec<W>> Keeps vmovups(W d, VMem<W> m) { return new Op.Load(d, m); }
	public static <W extends Vec<W>> Keeps vmovups(VDst<W> m, W s) { return new Op.Store(m, s); }
	public static <W extends Vec<W>> Keeps vbroadcastss(W d, Mem32 m) { return new Op.Broadcast(d, m); }
	/** From the low lane of a register; needs AVX2. */
	public static <W extends Vec<W>> Keeps vbroadcastss(W d, Xmm s) { return new Op.BroadcastX(d, s); }
	public static <W extends Vec<W>> Keeps vaddps(W d, W a, VSrc<W> b) { return v(VADDPS, d, a, b); }
	public static <W extends Vec<W>> Keeps vsubps(W d, W a, VSrc<W> b) { return v(VSUBPS, d, a, b); }
	public static <W extends Vec<W>> Keeps vmulps(W d, W a, VSrc<W> b) { return v(VMULPS, d, a, b); }
	public static <W extends Vec<W>> Keeps vxorps(W d, W a, VSrc<W> b) { return v(VXORPS, d, a, b); }
	public static <W extends Vec<W>> Keeps vhaddps(W d, W a, VSrc<W> b) { return v(VHADDPS, d, a, b); }
	public static <W extends Vec<W>> Keeps vpaddd(W d, W a, VSrc<W> b) { return v(VPADDD, d, a, b); }
	/** d = d + a*b */
	public static <W extends Vec<W>> Keeps vfmadd231ps(W d, W a, VSrc<W> b) { return v(VFMADD231PS, d, a, b); }
	public static Keeps vextractf128(Xmm d, Ymm s, int half) { return new Op.Extract128(d, s, half); }
	public static <W extends Vec<W>> Keeps vmaxps(W d, W a, VSrc<W> b) { return v(VMAXPS, d, a, b); }
	public static <W extends Vec<W>> Keeps vminps(W d, W a, VSrc<W> b) { return v(VMINPS, d, a, b); }
	/** 256-bit integer instructions need AVX2. */
	public static <W extends Vec<W>> Keeps vpxor(W d, W a, VSrc<W> b) { return v(VPXOR, d, a, b); }
	public static <W extends Vec<W>> Keeps vpsubd(W d, W a, VSrc<W> b) { return v(VPSUBD, d, a, b); }
	public static <W extends Vec<W>> Keeps vpmulld(W d, W a, VSrc<W> b) { return v(VPMULLD, d, a, b); }
	/** Adds neighbouring pairs, as vhaddps does for floats. */
	public static <W extends Vec<W>> Keeps vphaddd(W d, W a, VSrc<W> b) { return v(VPHADDD, d, a, b); }
	/** Loads and stores integers. Moves the same bytes as vmovups. */
	public static <W extends Vec<W>> Keeps vmovdqu(W d, VMem<W> m) { return new Op.LoadDq(d, m); }
	public static <W extends Vec<W>> Keeps vmovdqu(VDst<W> m, W s) { return new Op.StoreDq(m, s); }
	public static <W extends Vec<W>> Keeps vpbroadcastd(W d, Mem32 m) { return new Op.BroadcastI(d, m); }
	public static <W extends Vec<W>> Keeps vpbroadcastd(W d, Xmm s) { return new Op.BroadcastI(d, s); }
	public static Keeps vextracti128(Xmm d, Ymm s, int half) { return new Op.ExtractI128(d, s, half); }
	/** The low 32 bits of a general register into lane 0, the other lanes cleared. */
	public static Keeps vmovd(Xmm d, R32 s) { return new Op.MovdIn(d, s); }
	/** Lane 0 into a 32-bit register. */
	public static Keeps vmovd(R32 d, Xmm s) { return new Op.MovdOut(d, s); }
	public static Keeps vpextrd(R32 d, Xmm s, int lane) { return new Op.Pextrd(d, s, lane); }
	public static Keeps vsubss(Xmm d, Xmm a, SsSrc b) { return new Op.Scalar(VSUBSS, d, a, b); }

	// ---- logic, greatest and least ----
	public static <W extends Vec<W>> Keeps vpand(W d, W a, VSrc<W> b) { return v(VPAND, d, a, b); }
	public static <W extends Vec<W>> Keeps vpor(W d, W a, VSrc<W> b) { return v(VPOR, d, a, b); }
	/** (not a) and b */
	public static <W extends Vec<W>> Keeps vpandn(W d, W a, VSrc<W> b) { return v(VPANDN, d, a, b); }
	public static <W extends Vec<W>> Keeps vpmaxsd(W d, W a, VSrc<W> b) { return v(VPMAXSD, d, a, b); }
	public static <W extends Vec<W>> Keeps vpminsd(W d, W a, VSrc<W> b) { return v(VPMINSD, d, a, b); }
	public static <W extends Vec<W>> Keeps vpmaxub(W d, W a, VSrc<W> b) { return v(VPMAXUB, d, a, b); }
	public static <W extends Vec<W>> Keeps vpminub(W d, W a, VSrc<W> b) { return v(VPMINUB, d, a, b); }
	// ---- bytes and 16-bit numbers. Sums wrap round; the packs hold a value that does not fit at the nearest one that does. ----
	public static <W extends Vec<W>> Keeps vpaddb(W d, W a, VSrc<W> b) { return v(VPADDB, d, a, b); }
	public static <W extends Vec<W>> Keeps vpsubb(W d, W a, VSrc<W> b) { return v(VPSUBB, d, a, b); }
	/** (a + b + 1) / 2 of unsigned bytes */
	public static <W extends Vec<W>> Keeps vpavgb(W d, W a, VSrc<W> b) { return v(VPAVGB, d, a, b); }
	/** The sum of |a - b| over eight unsigned bytes, one sum in each 64 bits. */
	public static <W extends Vec<W>> Keeps vpsadbw(W d, W a, VSrc<W> b) { return v(VPSADBW, d, a, b); }
	public static <W extends Vec<W>> Keeps vpaddw(W d, W a, VSrc<W> b) { return v(VPADDW, d, a, b); }
	public static <W extends Vec<W>> Keeps vpsubw(W d, W a, VSrc<W> b) { return v(VPSUBW, d, a, b); }
	/** The low 16 bits of each product. */
	public static <W extends Vec<W>> Keeps vpmullw(W d, W a, VSrc<W> b) { return v(VPMULLW, d, a, b); }
	/** Signed 16-bit products added in pairs: each int is a0*b0 + a1*b1. */
	public static <W extends Vec<W>> Keeps vpmaddwd(W d, W a, VSrc<W> b) { return v(VPMADDWD, d, a, b); }
	/** Unsigned bytes of a times signed bytes of b, added in pairs and held to 16 bits. */
	public static <W extends Vec<W>> Keeps vpmaddubsw(W d, W a, VSrc<W> b) { return v(VPMADDUBSW, d, a, b); }
	/** Ints to signed 16-bit numbers: in each 128-bit half first those of a, then those of b. */
	public static <W extends Vec<W>> Keeps vpackssdw(W d, W a, VSrc<W> b) { return v(VPACKSSDW, d, a, b); }
	/** Signed 16-bit numbers to bytes 0 to 255, in the same order. */
	public static <W extends Vec<W>> Keeps vpackuswb(W d, W a, VSrc<W> b) { return v(VPACKUSWB, d, a, b); }
	// the low (l) or high (h) parts of each 128-bit half, one lane of a and one of b in turn
	public static <W extends Vec<W>> Keeps vpunpcklbw(W d, W a, VSrc<W> b) { return v(VPUNPCKLBW, d, a, b); }
	public static <W extends Vec<W>> Keeps vpunpckhbw(W d, W a, VSrc<W> b) { return v(VPUNPCKHBW, d, a, b); }
	public static <W extends Vec<W>> Keeps vpunpcklwd(W d, W a, VSrc<W> b) { return v(VPUNPCKLWD, d, a, b); }
	public static <W extends Vec<W>> Keeps vpunpckhwd(W d, W a, VSrc<W> b) { return v(VPUNPCKHWD, d, a, b); }
	public static <W extends Vec<W>> Keeps vpunpckldq(W d, W a, VSrc<W> b) { return v(VPUNPCKLDQ, d, a, b); }
	public static <W extends Vec<W>> Keeps vpunpckhdq(W d, W a, VSrc<W> b) { return v(VPUNPCKHDQ, d, a, b); }
	/** Each byte of b picks a byte of a from the same 128-bit half, or zero when its top bit is set. */
	public static <W extends Vec<W>> Keeps vpshufb(W d, W a, VSrc<W> b) { return v(VPSHUFB, d, a, b); }
	/** Two bits of order for each lane, the lowest first, say which int of the same 128-bit half it gets: 0x00 spreads lane 0, 0xE4 changes nothing. */
	public static <W extends Vec<W>> Keeps vpshufd(W d, VSrc<W> s, int order) { return new Op.Shufd(d, s, order); }
	/** The low hex digit of pick chooses the low half of d, the next one the high half: 0 and 1 are the halves of a, 2 and 3 those of b, 8 is zero. */
	public static Keeps vperm2i128(Ymm d, Ymm a, VSrc<Ymm> b, int pick) { return new Op.Perm128(d, a, b, pick); }
	// ---- shifts of each lane by a constant: r to the right with zeros, ra with the sign, l to the left ----
	public static <W extends Vec<W>> Keeps vpsrlw(W d, W s, int n) { return new Op.ShiftV(VShift.VPSRLW, d, s, n); }
	public static <W extends Vec<W>> Keeps vpsraw(W d, W s, int n) { return new Op.ShiftV(VShift.VPSRAW, d, s, n); }
	public static <W extends Vec<W>> Keeps vpsllw(W d, W s, int n) { return new Op.ShiftV(VShift.VPSLLW, d, s, n); }
	public static <W extends Vec<W>> Keeps vpsrld(W d, W s, int n) { return new Op.ShiftV(VShift.VPSRLD, d, s, n); }
	public static <W extends Vec<W>> Keeps vpsrad(W d, W s, int n) { return new Op.ShiftV(VShift.VPSRAD, d, s, n); }
	public static <W extends Vec<W>> Keeps vpslld(W d, W s, int n) { return new Op.ShiftV(VShift.VPSLLD, d, s, n); }
	// ---- unsigned bytes or 16-bit numbers made wider: from the low part of a register, or from memory, which is a half or a quarter of d ----
	public static <W extends Vec<W>> Keeps vpmovzxbw(W d, Xmm s) { return new Op.Widen(Widening.VPMOVZXBW, d, s); }
	public static Keeps vpmovzxbw(Xmm d, Mem64 m) { return new Op.WidenLoad(Widening.VPMOVZXBW, d, m); }
	public static Keeps vpmovzxbw(Ymm d, VMem<Xmm> m) { return new Op.WidenLoad(Widening.VPMOVZXBW, d, m); }
	public static <W extends Vec<W>> Keeps vpmovzxbd(W d, Xmm s) { return new Op.Widen(Widening.VPMOVZXBD, d, s); }
	public static Keeps vpmovzxbd(Xmm d, Mem32 m) { return new Op.WidenLoad(Widening.VPMOVZXBD, d, m); }
	public static Keeps vpmovzxbd(Ymm d, Mem64 m) { return new Op.WidenLoad(Widening.VPMOVZXBD, d, m); }
	public static <W extends Vec<W>> Keeps vpmovzxwd(W d, Xmm s) { return new Op.Widen(Widening.VPMOVZXWD, d, s); }
	public static Keeps vpmovzxwd(Xmm d, Mem64 m) { return new Op.WidenLoad(Widening.VPMOVZXWD, d, m); }
	public static Keeps vpmovzxwd(Ymm d, VMem<Xmm> m) { return new Op.WidenLoad(Widening.VPMOVZXWD, d, m); }
	/** One byte into every lane; needs AVX2. */
	public static <W extends Vec<W>> Keeps vpbroadcastb(W d, Mem8 m) { return new Op.Spread(d, m); }
	public static <W extends Vec<W>> Keeps vpbroadcastb(W d, Xmm s) { return new Op.SpreadX(1, d, s); }
	public static <W extends Vec<W>> Keeps vpbroadcastw(W d, Mem16 m) { return new Op.Spread(d, m); }
	public static <W extends Vec<W>> Keeps vpbroadcastw(W d, Xmm s) { return new Op.SpreadX(2, d, s); }
	/** 64 bits into the lowest two int lanes, the others cleared. A pointer may not go there: for a pointer parameter this does not compile. */
	public static Keeps vmovq(Xmm d, Int64 s) { return new Op.MovqIn(d, s.reg()); }
	public static Keeps vmovq(Xmm d, Mem64 m) { return new Op.MovqLoad(d, m); }
	public static Keeps vmovq(Xmm d, Xmm s) { return new Op.MovqCopy(d, s); }
	/** The lowest 64 bits into a general register or into memory. */
	public static Keeps vmovq(Gpr64 d, Xmm s) { return new Op.MovqOut(d.reg(), s); }
	public static Keeps vmovq(Dst64 m, Xmm s) { return new Op.MovqStore(m, s); }

	public static Keeps vmovss(Xmm d, Mem32 m) { return new Op.LoadSs(d, m); }
	public static Keeps vmovss(Dst32 m, Xmm s) { return new Op.StoreSs(m, s); }
	public static Keeps vaddss(Xmm d, Xmm a, SsSrc b) { return new Op.Scalar(VADDSS, d, a, b); }
	public static Keeps vmulss(Xmm d, Xmm a, SsSrc b) { return new Op.Scalar(VMULSS, d, a, b); }
	/** d = d + a*b, lowest float only */
	public static Keeps vfmadd231ss(Xmm d, Xmm a, SsSrc b) { return new Op.Scalar(VFMADD231SS, d, a, b); }
}
