package j2asm;

import java.util.*;

/**
 * A declared function. C is the Java type it is called through, which follows from the declaration. The body is built once per assembly,
 * for the calling convention asked for, so one Fn serves Windows, Linux, the JVM and native builds.
 */
public final class Fn<C> {
	interface Build { Body of(Object[] args); }
	final List<P<?, ?>> params;
	final Res<?> res;
	final Build build;
	Fn(List<P<?, ?>> params, Res<?> res, Build build) { this.params = params; this.res = res; this.build = build; }
	Body body(Abi abi, List<Reg> regs) {
		if (params.size() > 4) plainNames();
		return built(regs);
	}
	/**
	 * r10, r11, xmm4 and xmm5 are free in every function of up to four parameters, and on Windows they hold the fifth and the sixth; rsi and rdi may be had on
	 * Windows by saving them, and on Linux they hold the first two. A body that writes one by its plain name would lose that argument on one system and not on
	 * the other, without a word, so it is refused on both. To find such a write the body is built once more with every argument elsewhere: whatever still writes
	 * there used the plain name.
	 */
	void plainNames() {
		var apart = new ArrayList<Reg>(); for (var i = 0; i < params.size(); i++) apart.add(params.get(i).kind == Kind.FLOAT32 ? Xmm.values()[8 + i] : List.of(R64.R8, R64.R9, R64.R12, R64.R13, R64.R14, R64.R15).get(i));
		for (var b : built(apart).blocks) for (var op : b.body) for (var w : op.writes()) { plainName(op, w, Abi.WIN64, "Windows"); plainName(op, w, Abi.SYSV, "Linux"); }
	}
	void plainName(Op op, Reg written, Abi abi, String system) {
		var regs = abi.assign(params);
		for (var i = 0; i < regs.size(); i++) {
			var r = regs.get(i); var held = abi == Abi.WIN64 ? i >= 4 : r == R64.RDI || r == R64.RSI;
			if (held && written.code() == r.code() && (written instanceof Xmm || written instanceof Ymm) == r instanceof Xmm) throw new AsmError(r.text() + " holds argument " + (i + 1) + " on " + system + " and may not be written by that name (take rax, or rbx or r12 to r15 and name them in saving(..)): " + Print.line(op));
		}
	}
	Body built(List<Reg> regs) {
		var args = new Object[regs.size()];
		for (var i = 0; i < args.length; i++) args[i] = params.get(i).make.of(regs.get(i), i);
		return build.of(args);
	}
}
