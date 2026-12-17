package luvasm;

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
		var args = new Object[regs.size()];
		for (var i = 0; i < args.length; i++) args[i] = params.get(i).make.of(regs.get(i), i);
		return build.of(args);
	}
}
