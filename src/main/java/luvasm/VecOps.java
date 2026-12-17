package luvasm;

import static luvasm.V.*;

/** AVX, AVX2 and FMA3. W is the register width; one method covers xmm and ymm, and a mixture does not compile. */
public abstract class VecOps extends IntOps {
	static <W extends Vec<W>> Keeps v(V op, W d, W a, VSrc<W> b) { return new Op.Arith(op, d, a, b); }
	public static <W extends Vec<W>> Keeps vmovups(W d, VMem<W> m) { return new Op.Load(d, m); }
	public static <W extends Vec<W>> Keeps vmovups(VDst<W> m, W s) { return new Op.Store(m, s); }
	public static <W extends Vec<W>> Keeps vbroadcastss(W d, Mem32 m) { return new Op.Broadcast(d, m); }
	public static <W extends Vec<W>> Keeps vaddps(W d, W a, VSrc<W> b) { return v(VADDPS, d, a, b); }
	public static <W extends Vec<W>> Keeps vsubps(W d, W a, VSrc<W> b) { return v(VSUBPS, d, a, b); }
	public static <W extends Vec<W>> Keeps vmulps(W d, W a, VSrc<W> b) { return v(VMULPS, d, a, b); }
	public static <W extends Vec<W>> Keeps vxorps(W d, W a, VSrc<W> b) { return v(VXORPS, d, a, b); }
	public static <W extends Vec<W>> Keeps vhaddps(W d, W a, VSrc<W> b) { return v(VHADDPS, d, a, b); }
	public static <W extends Vec<W>> Keeps vpaddd(W d, W a, VSrc<W> b) { return v(VPADDD, d, a, b); }
	/** d = d + a*b */
	public static <W extends Vec<W>> Keeps vfmadd231ps(W d, W a, VSrc<W> b) { return v(VFMADD231PS, d, a, b); }
	public static Keeps vextractf128(Xmm d, Ymm s, int half) { return new Op.Extract128(d, s, half); }

	public static Keeps vmovss(Xmm d, Mem32 m) { return new Op.LoadSs(d, m); }
	public static Keeps vmovss(Dst32 m, Xmm s) { return new Op.StoreSs(m, s); }
	public static Keeps vaddss(Xmm d, Xmm a, SsSrc b) { return new Op.Scalar(VADDSS, d, a, b); }
	public static Keeps vmulss(Xmm d, Xmm a, SsSrc b) { return new Op.Scalar(VMULSS, d, a, b); }
	/** d = d + a*b, lowest float only */
	public static Keeps vfmadd231ss(Xmm d, Xmm a, SsSrc b) { return new Op.Scalar(VFMADD231SS, d, a, b); }
}
