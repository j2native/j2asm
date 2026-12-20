package j2asm;

import java.util.List;
import j2asm.El.*;

/**
 * The one thing to static-import. Grammar:
 * <pre>
 * fn(params.., result, (names..) -> code(
 *     block(label, straight..).ret() | .jmp(l) | .trap() | .when(setter, cond, l).orElse(l2) , ..
 * ).given(contract..).saving(registers..))
 * </pre>
 */
public final class Asm extends VecOps {
	private Asm() {}
	public static final El<F32> f32 = new El<>(4, "float");
	public static final El<I8> i8 = new El<>(1, "signed char");
	public static final El<I16> i16 = new El<>(2, "short");
	public static final El<I32> i32 = new El<>(4, "int");
	public static final El<F64> f64 = new El<>(8, "double");
	public static final El<I64> i64 = new El<>(8, "long long");

	public static OpenBlock block(Label l, Straight... body) { return new OpenBlock(l, List.of(body)); }
	public static OpenBlock block(Straight... body) { return block(new Label(), body); }
	public static Body code(Block... blocks) { return new Body(List.of(blocks), List.of(), List.of()); }

	// ---- parameters ----
	/** A buffer the function reads. */
	public static <E> P<Ro<E>, java.lang.foreign.MemorySegment> in(El<E> e) { return new P<>(Kind.POINTER, e, false, (r, i) -> new Ro<E>((R64) r, new Region(i, e.size, false))); }
	/** A buffer the function may write, and read. */
	public static <E> P<Rw<E>, java.lang.foreign.MemorySegment> out(El<E> e) { return new P<>(Kind.POINTER, e, true, (r, i) -> new Rw<E>((R64) r, new Region(i, e.size, true))); }
	/** A count: never negative, checked at every call. */
	public static P<Num, Long> len() { return new P<>(Kind.COUNT, null, false, (r, i) -> new Num((R64) r, i)); }
	/** Any 64-bit integer. */
	public static P<Num, Long> int64() { return new P<>(Kind.INT64, null, false, (r, i) -> new Num((R64) r, i)); }
	public static P<Xmm, Float> float32() { return new P<>(Kind.FLOAT32, null, false, (r, i) -> r); }
	/** Result in rax. */
	public static final Res<Long> retI64 = new Res<>(Kind.INT64);
	/** Result in xmm0. */
	public static final Res<Float> retF32 = new Res<>(Kind.FLOAT32);
	public static final Res<Void> retVoid = new Res<>(Kind.NOTHING);

	// ---- functions ----
	@SuppressWarnings("unchecked") static <T> T as(Object o) { return (T) o; }
	public static <A, JA, R> Fn<Call1<JA, R>> fn(P<A, JA> a, Res<R> r, Body1<A> body) { return new Fn<>(List.of(a), r, x -> body.of(as(x[0]))); }
	public static <A, JA, B, JB, R> Fn<Call2<JA, JB, R>> fn(P<A, JA> a, P<B, JB> b, Res<R> r, Body2<A, B> body) { return new Fn<>(List.of(a, b), r, x -> body.of(as(x[0]), as(x[1]))); }
	public static <A, JA, B, JB, C, JC, R> Fn<Call3<JA, JB, JC, R>> fn(P<A, JA> a, P<B, JB> b, P<C, JC> c, Res<R> r, Body3<A, B, C> body) { return new Fn<>(List.of(a, b, c), r, x -> body.of(as(x[0]), as(x[1]), as(x[2]))); }
	public static <A, JA, B, JB, C, JC, D, JD, R> Fn<Call4<JA, JB, JC, JD, R>> fn(P<A, JA> a, P<B, JB> b, P<C, JC> c, P<D, JD> d, Res<R> r, Body4<A, B, C, D> body) { return new Fn<>(List.of(a, b, c, d), r, x -> body.of(as(x[0]), as(x[1]), as(x[2]), as(x[3]))); }
	public static <A, JA, B, JB, C, JC, D, JD, E, JE, R> Fn<Call5<JA, JB, JC, JD, JE, R>> fn(P<A, JA> a, P<B, JB> b, P<C, JC> c, P<D, JD> d, P<E, JE> e, Res<R> r, Body5<A, B, C, D, E> body) { return new Fn<>(List.of(a, b, c, d, e), r, x -> body.of(as(x[0]), as(x[1]), as(x[2]), as(x[3]), as(x[4]))); }
	public static <A, JA, B, JB, C, JC, D, JD, E, JE, F, JF, R> Fn<Call6<JA, JB, JC, JD, JE, JF, R>> fn(P<A, JA> a, P<B, JB> b, P<C, JC> c, P<D, JD> d, P<E, JE> e, P<F, JF> f, Res<R> r, Body6<A, B, C, D, E, F> body) { return new Fn<>(List.of(a, b, c, d, e, f), r, x -> body.of(as(x[0]), as(x[1]), as(x[2]), as(x[3]), as(x[4]), as(x[5]))); }

	// ---- assembly ----
	/** Check and assemble for this machine's calling convention. */
	public static Code asm(Fn<?> f) { return asm(f, Abi.host()); }
	public static Code asm(Fn<?> f, Abi abi) { return new Code(f, abi); }
}
