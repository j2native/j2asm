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

	public static Keeps vmovss(Xmm d, Mem32 m) { return new Op.LoadSs(d, m); }
	public static Keeps vmovss(Dst32 m, Xmm s) { return new Op.StoreSs(m, s); }
	public static Keeps vaddss(Xmm d, Xmm a, SsSrc b) { return new Op.Scalar(VADDSS, d, a, b); }
	public static Keeps vmulss(Xmm d, Xmm a, SsSrc b) { return new Op.Scalar(VMULSS, d, a, b); }
	/** d = d + a*b, lowest float only */
	public static Keeps vfmadd231ss(Xmm d, Xmm a, SsSrc b) { return new Op.Scalar(VFMADD231SS, d, a, b); }
}
