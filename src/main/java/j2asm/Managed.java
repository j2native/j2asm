package j2asm;

import java.lang.foreign.MemorySegment;
import java.lang.invoke.*;
import java.util.*;

/**
 * Runs the same functions with no native code at all: Java carries out each instruction, and a pointer is never just a number, it belongs to the
 * buffer it came from. Whatever would crash or corrupt a process is an AsmFault naming the instruction. The idea is that of GraalVM's managed mode
 * for C. It is slow, works on every machine, and needs no proof: use it to find out what a refused function does, to try code that uses Raw, and as
 * the reference that native runs are compared with. A read that would find another value on another system (see Names) is a fault too.
 */
public final class Managed {
	private Managed() {}
	/** A function that runs away is stopped after this many instructions, unless link is given another number. */
	public static final long STEPS = 10_000_000_000L;

	public static <C> C link(Fn<C> fn) { return link(fn, STEPS); }
	public static <C> C link(Fn<C> fn, long maxSteps) { return link(fn, maxSteps, Abi.host()); }
	/** As it would run on the system of abi, whatever this one is. */
	static <C> C link(Fn<C> fn, long maxSteps, Abi abi) {
		var regs = abi.assign(fn.params);
		var body = fn.body(abi, regs);
		Lower.check(body, abi);
		var run = MethodHandles.insertArguments(RUN, 0, fn, body, regs, Names.of(fn, abi, body), maxSteps).asCollector(Object[].class, regs.size()).asType(Binding.type(fn));
		return Binding.call(fn, Binding.guarded(fn, body.contract, run, true));
	}
	static final MethodHandle RUN = find();
	static MethodHandle find() {
		try { return MethodHandles.lookup().findStatic(Managed.class, "run", MethodType.methodType(Object.class, Fn.class, Body.class, List.class, List.class, long.class, Object[].class)); }
		catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
	}
	static Object run(Fn<?> fn, Body body, List<Reg> regs, List<Names> names, long maxSteps, Object[] args) {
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
		var at = new HashMap<Label, Integer>();
		for (var x : body.blocks) at.put(x.label, at.size());
		var last = names.stream().map(Names::start).toList(); var n = 0;
		for (var left = maxSteps;;) {
			var b = body.blocks.get(n);
			for (var k = 0; k < b.body.size(); k++) { named(names, last, n, k); m.step(b.body.get(k)); }
			if ((left -= b.body.size() + 1) < 0) throw new AsmFault("stopped after " + maxSteps + " instructions, in block " + b.label);
			switch (b.exit) {
				case Exit.Ret r -> { named(names, last, n, b.body.size()); return m.result(fn.res.kind); }
				case Exit.Trap t -> throw new AsmTrap("trap in block " + b.label);
				case Exit.Goto g -> n = at.get(g.l());
				case Exit.Branch br -> n = at.get(m.holds(br.c()) ? br.then() : br.otherwise());
			}
		}
	}
	/** Instruction k of block n on each system: a read must find what was last written under the same name. */
	static void named(List<Names> names, List<Names.Last> last, int n, int k) {
		for (var i = 0; i < names.size(); i++) {
			var uses = names.get(i).uses.get(n); if (k == uses.size()) continue; // ret of a function that gives nothing back
			var fault = names.get(i).fault(last.get(i), uses.get(k)); if (fault != null) throw new AsmFault(fault);
			Names.advance(last.get(i), uses.get(k));
		}
	}
}
