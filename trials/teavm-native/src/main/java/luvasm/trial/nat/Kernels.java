package luvasm.trial.nat;

import java.lang.foreign.MemorySegment;
import luvasm.*;
import static luvasm.Asm.*;
import static luvasm.Cond.*;
import static luvasm.R32.*;
import static luvasm.R64.*;
import static luvasm.Xmm.*;
import static luvasm.Ymm.*;

/** The assembly, written once in Java. */
public final class Kernels {
	/** Dot product, for every n. */
	public static Fn<Call3<MemorySegment, MemorySegment, Long, Float>> dot() {
		return fn(in(f32), in(f32), len(), retF32, (a, b, n) -> {
			var head = new Label("head"); var more = new Label("more"); var fold = new Label("fold"); var tail = new Label("tail"); var one = new Label("one"); var done = new Label("done");
			return code(
				block(vxorps(YMM0, YMM0, YMM0), xor(EAX, EAX)).jmp(head),
				block(head, lea(R10, RAX, 8)).when(cmp(R10, n), A, fold).orElse(more),
				block(more, vmovups(YMM1, ymmword(a, RAX)), vfmadd231ps(YMM0, YMM1, ymmword(b, RAX)), add(RAX, 8)).jmp(head),
				block(fold, vextractf128(XMM1, YMM0, 1), vaddps(XMM0, XMM0, XMM1), vhaddps(XMM0, XMM0, XMM0), vhaddps(XMM0, XMM0, XMM0)).jmp(tail),
				block(tail).when(cmp(RAX, n), AE, done).orElse(one),
				block(one, vmovss(XMM1, dword(a, RAX)), vfmadd231ss(XMM0, XMM1, dword(b, RAX)), inc(RAX)).jmp(tail),
				block(done).ret()
			).given(a.has(n), b.has(n));
		});
	}
	/** x * factor + 1, with the factor baked into the code when it is assembled */
	public static Fn<Call1<Long, Long>> scale(long factor) {
		return fn(int64(), retI64, x -> code(block(mov(RAX, factor), imul(RAX, x), add(RAX, 1)).ret()));
	}
	private Kernels() {}
}
