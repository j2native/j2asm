package j2asm;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import j2asm.os.win.Kernel32;
import static java.lang.foreign.MemorySegment.NULL;
import static j2asm.os.linux.Mman.*;
import static j2asm.os.win.Kernel32.*;

/**
 * Runs j2asm functions as native code inside a normal JVM. link(fn) verifies and assembles the function, puts the bytes in fresh pages (writable,
 * then executable, never both) and returns a typed Java object to call. Each call first checks the contract, so a call that could reach outside its
 * buffers is an exception, not a crash. After close() every linked function throws instead of running into freed memory.
 * Windows and Linux on x86-64. Every system call here comes from bindings jextract generated (bindings/gen-bindings.cmd).
 */
public final class Jit implements AutoCloseable {
	static final boolean win = System.getProperty("os.name").startsWith("Windows");
	final Arena arena = Arena.ofShared();

	/** Native memory only: pass segments from an Arena. */
	public <C> C link(Fn<C> fn) { return Binding.call(fn, handle(fn)); }
	/** Also takes Java arrays (MemorySegment.ofArray) without copying. For short functions only: the garbage collector waits while one runs, and for ever if it never ends. */
	public <C> C linkCritical(Fn<C> fn) { return Binding.call(fn, handle(fn, Linker.Option.critical(true))); }
	/** Through a public interface of yours with primitive types. Its method must match the declaration, or linking fails. */
	public <I> I link(Fn<?> fn, Class<I> iface) { return Binding.as(fn, handle(fn), iface); }
	/** Native where this machine can run it, else Managed: slower, the same results. */
	public <C> C linkAnywhere(Fn<C> fn) { return Cpu.X64 && Cpu.features().containsAll(Asm.asm(fn).needs()) ? link(fn) : Managed.link(fn); }

	MethodHandle handle(Fn<?> fn, Linker.Option... opts) {
		if (!Cpu.X64) throw new UnsupportedOperationException("this JVM runs on " + System.getProperty("os.arch") + ", and j2asm emits x86-64; use linkAnywhere or Managed");
		var c = Asm.asm(fn);
		if (!c.needs.isEmpty() && !Cpu.features().containsAll(c.needs)) throw new UnsupportedOperationException("needs " + c.needs + ", this processor has " + Cpu.features());
		var h = Linker.nativeLinker().downcallHandle(load(c.hosted), Binding.descriptor(fn, c.abi, c.traps()), opts);
		if (c.traps()) h = Binding.trapping(c, h);
		return Binding.guarded(fn, c.body.contract, h, opts.length > 0);
	}

	/** The entry address, tied to this Jit's arena: FFM refuses to call it once that is closed, and refuses to close while a call is inside. */
	MemorySegment load(byte[] code) {
		if (win) return winLoad(code).reinterpret(code.length, arena, p -> VirtualFree(p, 0, MEM_RELEASE()));
		return linuxLoad(code).reinterpret(code.length, arena, p -> munmap(p, code.length));
	}
	@Override public void close() { arena.close(); }

	static MemorySegment winLoad(byte[] code) {
		var p = VirtualAlloc(NULL, code.length, MEM_COMMIT() | MEM_RESERVE(), PAGE_READWRITE());
		if (p.equals(NULL)) throw new IllegalStateException("VirtualAlloc failed");
		p.reinterpret(code.length).copyFrom(MemorySegment.ofArray(code));
		try (var tmp = Arena.ofConfined()) {
			if (VirtualProtect(p, code.length, PAGE_EXECUTE_READ(), tmp.allocate(Kernel32.C_LONG)) == 0) throw new IllegalStateException("VirtualProtect failed");
		}
		FlushInstructionCache(GetCurrentProcess(), p, code.length);
		return p;
	}
	static MemorySegment linuxLoad(byte[] code) {
		var p = mmap(NULL, code.length, PROT_READ() | PROT_WRITE(), MAP_PRIVATE() | MAP_ANONYMOUS(), -1, 0);
		if (p.address() == MAP_FAILED().address()) throw new IllegalStateException("mmap failed");
		p.reinterpret(code.length).copyFrom(MemorySegment.ofArray(code));
		if (mprotect(p, code.length, PROT_READ() | PROT_EXEC()) != 0) throw new IllegalStateException("mprotect failed");
		return p;
	}
}
