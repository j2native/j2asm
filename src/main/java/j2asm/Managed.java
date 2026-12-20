package j2asm;

import java.lang.foreign.MemorySegment;
import java.lang.invoke.*;
import java.util.*;

/**
 * Runs the same functions with no native code at all: Java carries out each instruction, and a pointer is never just a number, it belongs to the
 * buffer it came from. Whatever would crash or corrupt a process is an AsmFault naming the instruction. The idea is that of GraalVM's managed mode
 * for C. It is slow, works on every machine, and needs no proof: use it to find out what a refused function does, to try code that uses Raw, and as
 * the reference that native runs are compared with.
 */
public final class Managed {
	private Managed() {}
	/** A function that runs away is stopped after this many instructions, unless link is given another number. */
	public static final long STEPS = 10_000_000_000L;

	public static <C> C link(Fn<C> fn) { return link(fn, STEPS); }
	public static <C> C link(Fn<C> fn, long maxSteps) {
		var regs = Abi.host().assign(fn.params);
		var body = fn.body(Abi.host(), regs);
		Lower.check(body, Abi.host());
		var run = MethodHandles.insertArguments(RUN, 0, fn, body, regs, maxSteps).asCollector(Object[].class, regs.size()).asType(Binding.type(fn));
		return Binding.call(fn, Binding.guarded(fn, body.contract, run, true));
	}
	static final MethodHandle RUN = find();
	static MethodHandle find() {
		try { return MethodHandles.lookup().findStatic(Managed.class, "run", MethodType.methodType(Object.class, Fn.class, Body.class, List.class, long.class, Object[].class)); }
		catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
	}
	static Object run(Fn<?> fn, Body body, List<Reg> regs, long maxSteps, Object[] args) {
		var m = new Machine(args.length);
		for (var i = 0; i < args.length; i++) {
			var r = regs.get(i).code();
			var p = fn.params.get(i);
			switch (p.kind) {
				case POINTER -> m.pointer(r, i, p.writable ? (MemorySegment) args[i] : ((MemorySegment) args[i]).asReadOnly());
				case COUNT, INT64 -> m.number(r, (long) args[i]);
				case FLOAT32 -> { m.part[r] = true; m.v[r] = new int[8]; m.v[r][0] = Float.floatToRawIntBits((float) args[i]); }
				case NOTHING -> {}
			}
		}
		var at = new HashMap<Label, Block>();
		for (var x : body.blocks) at.put(x.label, x);
		var b = body.blocks.getFirst();
		for (var left = maxSteps;;) {
			for (var i : b.body) m.step(i);
			if ((left -= b.body.size() + 1) < 0) throw new AsmFault("stopped after " + maxSteps + " instructions, in block " + b.label);
			switch (b.exit) {
				case Exit.Ret r -> { return m.result(fn.res.kind); }
				case Exit.Trap t -> throw new AsmTrap("trap in block " + b.label);
				case Exit.Goto g -> b = at.get(g.l());
				case Exit.Branch br -> b = at.get(m.holds(br.c()) ? br.then() : br.otherwise());
			}
		}
	}
}
