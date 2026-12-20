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
		if (params.size() > 4) plainNames(regs);
		return built(regs);
	}
	/**
	 * r10, r11, xmm4 and xmm5 are free in every function of up to four parameters, and on Windows they hold the fifth and the sixth. A body that writes one
	 * by its plain name would lose that argument on Windows and not on Linux, without a word, so it is refused on both. To find such a write the body is
	 * built once more with these two arguments elsewhere: whatever still writes there used the plain name.
	 */
	void plainNames(List<Reg> regs) {
		var win = Abi.WIN64.assign(params); var apart = new ArrayList<>(regs);
		for (var i = 4; i < win.size(); i++) apart.set(i, win.get(i) instanceof Xmm ? Xmm.values()[8 + i] : R64.values()[8 + i]);
		for (var b : built(apart).blocks) for (var op : b.body) for (var w : op.writes()) for (var i = 4; i < win.size(); i++) {
			var r = win.get(i);
			if (w.code() == r.code() && (w instanceof Xmm || w instanceof Ymm) == r instanceof Xmm) throw new AsmError(r.text() + " holds argument " + (i + 1) + " on Windows and may not be written by that name (take rax, or a register named in saving(..)): " + Print.line(op));
		}
	}
	Body built(List<Reg> regs) {
		var args = new Object[regs.size()];
		for (var i = 0; i < args.length; i++) args[i] = params.get(i).make.of(regs.get(i), i);
		return build.of(args);
	}
}
