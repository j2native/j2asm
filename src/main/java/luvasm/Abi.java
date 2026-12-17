package luvasm;

import java.util.*;
import static luvasm.R64.*;

/** A calling convention: where arguments arrive and which registers the caller expects back untouched. */
public enum Abi {
	WIN64(List.of(RCX, RDX, R8, R9), 4, EnumSet.of(RBX, RBP, RDI, RSI, R12, R13, R14, R15), 6, 40),
	SYSV(List.of(RDI, RSI, RDX, RCX, R8, R9), 8, EnumSet.of(RBX, RBP, R12, R13, R14, R15), 16, 8);

	/** The convention of the system this runs on. Where the system does not say what it is (a TeaVM native exe), name one: asm(fn, Abi.WIN64). */
	public static Abi host() {
		var os = System.getProperty("os.name", "");
		if (os.startsWith("Windows")) return WIN64;
		if (os.startsWith("Linux") || os.startsWith("Mac")) return SYSV;
		throw new AsmError("cannot tell the calling convention of system '" + os + "': pass one, as in asm(fn, Abi.WIN64)");
	}
	final List<R64> ints;
	final int floats;          // xmm0..floats-1 carry arguments
	final Set<R64> preserved;
	final int scratchVectors;  // xmm0..scratchVectors-1 are free to overwrite
	final int trapCell;        // where the first stack argument lies above rsp on entry; the hidden trap argument is passed there
	Abi(List<R64> ints, int floats, Set<R64> preserved, int scratchVectors, int trapCell) { this.ints = ints; this.floats = floats; this.preserved = preserved; this.scratchVectors = scratchVectors; this.trapCell = trapCell; }

	/** How many filler integers push one more argument past the registers, onto the stack. */
	int filler(List<P<?, ?>> params) { return ints.size() - (this == WIN64 ? params.size() : (int) params.stream().filter(p -> p.kind != Kind.FLOAT32).count()); }

	/** Windows gives argument i the i-th register of its kind; System V counts the two kinds apart. */
	List<Reg> assign(List<P<?, ?>> params) {
		var out = new ArrayList<Reg>();
		int ni = 0, nf = 0;
		for (var i = 0; i < params.size(); i++) {
			var isFloat = params.get(i).kind == Kind.FLOAT32;
			var k = this == WIN64 ? i : isFloat ? nf++ : ni++;
			if (k >= (isFloat ? floats : ints.size())) throw new AsmError("argument " + (i + 1) + " would go on the stack on " + this + ", which is not supported");
			out.add(isFloat ? Xmm.values()[k] : ints.get(k));
		}
		return out;
	}
}
