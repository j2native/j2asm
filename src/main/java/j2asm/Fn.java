package j2asm;

import java.util.*;

/**
 * A declared function. C is the Java type it is called through, which follows from the declaration. The body is built at each assembly, for the calling
 * convention asked for, so one Fn serves Windows, Linux, the JVM and native builds. To check its registers it is built again, for the other convention too, and once
 * with the parameters in registers that no system uses. It must give the same lines every time, but for the registers, and is refused when it does not (see Names).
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
