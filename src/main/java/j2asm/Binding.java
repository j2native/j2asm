package j2asm;

import java.lang.foreign.*;
import java.lang.invoke.*;
import java.util.*;

/** From a declaration to a typed Java call: the native signature, the contract checks in front, and the CallN object. Nothing here is written by the user. */
final class Binding {
	static FunctionDescriptor descriptor(Fn<?> fn, Abi abi, boolean traps) {
		var args = new ArrayList<MemoryLayout>();
		for (var p : fn.params) args.add(layout(p.kind));
		if (traps) { for (var i = 0; i < abi.filler(fn.params); i++) args.add(ValueLayout.JAVA_LONG); args.add(ValueLayout.ADDRESS); }
		var a = args.toArray(MemoryLayout[]::new);
		return fn.res.kind == Kind.NOTHING ? FunctionDescriptor.ofVoid(a) : FunctionDescriptor.of(layout(fn.res.kind), a);
	}
	static MemoryLayout layout(Kind k) {
		return switch (k) { case POINTER -> ValueLayout.ADDRESS; case COUNT, INT64 -> ValueLayout.JAVA_LONG; case FLOAT32 -> ValueLayout.JAVA_FLOAT; case NOTHING -> throw new IllegalStateException(); };
	}
	static Class<?> carrier(Kind k) {
		return switch (k) { case POINTER -> MemorySegment.class; case COUNT, INT64 -> long.class; case FLOAT32 -> float.class; case NOTHING -> void.class; };
	}
	/** The Java signature of fn. */
	static MethodType type(Fn<?> fn) { return MethodType.methodType(carrier(fn.res.kind), fn.params.stream().<Class<?>>map(p -> carrier(p.kind)).toList()); }

	// ---- what every call checks first: one small typed step per rule, so the JIT folds them into a few compares ----
	static void count(int arg, long n) { if (n < 0 || n > State.MAX) throw new IllegalArgumentException("argument " + arg + " is a count and cannot be " + n); }
	static void pointer(int arg, boolean writable, boolean heapOk, MemorySegment s) {
		if (s == null) throw new NullPointerException("argument " + arg + " is null");
		if (!heapOk && !s.isNative()) throw new IllegalArgumentException("argument " + arg + " is a heap segment (made with MemorySegment.ofArray): jit.link wants native memory. Use jit.linkCritical(fn) to pass arrays, or copy into an Arena: arena.allocate(bytes).copyFrom(segment)");
		if (writable && s.isReadOnly()) throw new IllegalArgumentException("argument " + arg + " is written to, and the segment is read-only");
	}
	static void holds(int arg, int elem, MemorySegment s, long n) {
		if (s.byteSize() / elem < n) throw new IllegalArgumentException("argument " + arg + " must hold " + n + " elements, it holds " + s.byteSize() / elem);
	}
	static void atLeast(int arg, long k, long n) { if (n < k) throw new IllegalArgumentException("argument " + arg + " must be at least " + k + ", it is " + n); }
	static MethodHandle find(String name, MethodType t) {
		try { return MethodHandles.lookup().findStatic(Binding.class, name, t); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
	}
	static MethodHandle step(String name, Class<?>... types) { return find(name, MethodType.methodType(void.class, types)); }
	/** target with the contract of fn checked in front; target has exactly type(fn). */
	static MethodHandle guarded(Fn<?> fn, List<Pre> contract, MethodHandle target, boolean critical) {
		var all = target.type().changeReturnType(void.class);
		var steps = new ArrayList<MethodHandle>();
		for (var i = 0; i < fn.params.size(); i++) {
			var p = fn.params.get(i);
			if (p.kind == Kind.COUNT) steps.add(on(all, MethodHandles.insertArguments(step("count", int.class, long.class), 0, i + 1), i));
			if (p.kind == Kind.POINTER) steps.add(on(all, MethodHandles.insertArguments(step("pointer", int.class, boolean.class, boolean.class, MemorySegment.class), 0, i + 1, p.writable, critical), i));
		}
		for (var c : contract) steps.add(switch (c) {
			case Rule.Has h -> {
				var at = h.region().param();
				var s = MethodHandles.insertArguments(step("holds", int.class, int.class, MemorySegment.class, long.class), 0, at + 1, h.region().elem());
				yield h.lenParam() < 0 ? on(all, MethodHandles.insertArguments(s, 1, h.count()), at) : on(all, s, at, h.lenParam());
			}
			case Rule.AtLeast a -> on(all, MethodHandles.insertArguments(step("atLeast", int.class, long.class, long.class), 0, a.param() + 1, a.k()), a.param());
		});
		for (var s : steps.reversed()) target = MethodHandles.foldArguments(target, s);
		return target;
	}
	/** step as a check on a whole argument list, taking the arguments at pick. */
	static MethodHandle on(MethodType all, MethodHandle step, int... pick) { return MethodHandles.permuteArguments(step, all, pick); }

	// ---- traps: a cell per thread, its address handed to the function as a hidden stack argument ----
	static final ThreadLocal<MemorySegment> CELL = ThreadLocal.withInitial(() -> Arena.ofAuto().allocate(ValueLayout.JAVA_INT));
	static MemorySegment cell() { return CELL.get(); }
	static void trapped(String[] blocks) {
		var c = CELL.get();
		var id = c.get(ValueLayout.JAVA_INT, 0);
		if (id == 0) return;
		c.set(ValueLayout.JAVA_INT, 0, 0);
		throw new AsmTrap("trap in block " + blocks[id - 1]);
	}
	static long trapped(String[] blocks, long r) { trapped(blocks); return r; }
	static float trapped(String[] blocks, float r) { trapped(blocks); return r; }
	/** Hides the filler and the cell of a trapping function's native handle and turns a reported trap into an exception. */
	static MethodHandle trapping(Code c, MethodHandle h) {
		var n = c.fn.params.size();
		h = MethodHandles.insertArguments(h, n, Collections.nCopies(c.abi.filler(c.fn.params), 0L).toArray());
		h = MethodHandles.collectArguments(h, n, find("cell", MethodType.methodType(MemorySegment.class)));
		var r = h.type().returnType();
		var names = c.body.blocks.stream().map(b -> b.label.name).toArray(String[]::new);
		var after = r == void.class ? find("trapped", MethodType.methodType(void.class, String[].class)) : find("trapped", MethodType.methodType(r, String[].class, r));
		return MethodHandles.filterReturnValue(h, after.bindTo(names));
	}

	// ---- the object the user calls ----
	@SuppressWarnings("unchecked") static <C> C call(Fn<C> fn, MethodHandle h) {
		var m = h.asType(MethodType.genericMethodType(fn.params.size()));
		return (C) switch (fn.params.size()) {
			case 1 -> (Call1<Object, Object>) a -> { try { return (Object) m.invokeExact(a); } catch (Throwable t) { throw sneak(t); } };
			case 2 -> (Call2<Object, Object, Object>) (a, b) -> { try { return (Object) m.invokeExact(a, b); } catch (Throwable t) { throw sneak(t); } };
			case 3 -> (Call3<Object, Object, Object, Object>) (a, b, c) -> { try { return (Object) m.invokeExact(a, b, c); } catch (Throwable t) { throw sneak(t); } };
			case 4 -> (Call4<Object, Object, Object, Object, Object>) (a, b, c, d) -> { try { return (Object) m.invokeExact(a, b, c, d); } catch (Throwable t) { throw sneak(t); } };
			case 5 -> (Call5<Object, Object, Object, Object, Object, Object>) (a, b, c, d, e) -> { try { return (Object) m.invokeExact(a, b, c, d, e); } catch (Throwable t) { throw sneak(t); } };
			case 6 -> (Call6<Object, Object, Object, Object, Object, Object, Object>) (a, b, c, d, e, f) -> { try { return (Object) m.invokeExact(a, b, c, d, e, f); } catch (Throwable t) { throw sneak(t); } };
			default -> throw new AsmError("no call type for " + fn.params.size() + " parameters");
		};
	}
	static RuntimeException sneak(Throwable t) { if (t instanceof Error e) throw e; return t instanceof RuntimeException r ? r : new IllegalStateException(t); }
	/** An interface of the caller's, whose one method must have exactly the declared signature. */
	static <I> I as(Fn<?> fn, MethodHandle h, Class<I> iface) {
		var ms = Arrays.stream(iface.getMethods()).filter(m -> java.lang.reflect.Modifier.isAbstract(m.getModifiers())).toList();
		if (ms.size() != 1) throw new AsmError(iface.getSimpleName() + " must have exactly one abstract method");
		var m = ms.getFirst();
		var have = MethodType.methodType(m.getReturnType(), m.getParameterTypes());
		if (!have.equals(type(fn))) throw new AsmError(iface.getSimpleName() + "." + m.getName() + have + " is not the declared signature " + type(fn));
		return MethodHandleProxies.asInterfaceInstance(iface, h);
	}
}
