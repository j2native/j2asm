package luvasm.trial.nat;

import org.teavm.interop.Address;

/** The one class with raw pointer work (raw= in the checker's settings). */
public final class Mem {
	/** A native copy of a float array. */
	public static @Acquires("free") @CType("float") Address floats(float[] a) {
		var p = Win.malloc(a.length * 4L);
		if (p.toLong() == 0) throw new IllegalStateException("out of memory");
		for (var i = 0; i < a.length; i++) p.add(i * 4).putFloat(a[i]);
		return p;
	}
	/** Code bytes in executable memory, which stays for the life of the program. */
	public static Address executable(byte[] code) {
		var page = Win.virtualAlloc(Address.fromLong(0), code.length, Win.MEM_COMMIT | Win.MEM_RESERVE, Win.PAGE_READWRITE);
		if (page.toLong() == 0) throw new IllegalStateException("VirtualAlloc");
		for (var i = 0; i < code.length; i++) page.add(i).putByte(code[i]);
		var old = Win.malloc(4);
		if (old.toLong() == 0) throw new IllegalStateException("out of memory");
		var ok = Win.virtualProtect(page, code.length, Win.PAGE_EXECUTE_READ, old);
		Win.free(old);
		if (ok == 0) throw new IllegalStateException("VirtualProtect");
		return page;
	}
	public static KernelsC.Scale scale(byte[] code) { return (KernelsC.Scale) (Object) executable(code); }
	private Mem() {}
}
