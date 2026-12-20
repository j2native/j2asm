package j2asm;

import java.util.*;
import static j2asm.R64.*;

/** A calling convention: where arguments arrive and which registers the caller expects back untouched. */
public enum Abi {
	WIN64(4, List.of(RCX, RDX, R8, R9, R10, R11), 6, EnumSet.of(RBX, RBP, RDI, RSI, R12, R13, R14, R15), 6, 40),
	SYSV(6, List.of(RDI, RSI, RDX, RCX, R8, R9), 8, EnumSet.of(RBX, RBP, R12, R13, R14, R15), 16, 8);

	/** The convention of the system this runs on. Where the system does not say what it is (a TeaVM native exe), name one: asm(fn, Abi.WIN64). */
	public static Abi host() {
		var os = System.getProperty("os.name", "");
		if (os.startsWith("Windows")) return WIN64;
		if (os.startsWith("Linux") || os.startsWith("Mac")) return SYSV;
		throw new AsmError("cannot tell the calling convention of system '" + os + "': pass one, as in asm(fn, Abi.WIN64)");
	}
	final int inRegisters;     // how many integer arguments the caller puts in registers; Windows counts the floats with them
	final List<R64> ints;      // where they are while the body runs: the ones the caller left on the stack are loaded at entry
	final int floats;          // xmm0..floats-1 likewise
	final Set<R64> preserved;
	final int scratchVectors;  // xmm0..scratchVectors-1 are free to overwrite
	final int stack;           // where the first stack argument lies above rsp on entry
	Abi(int inRegisters, List<R64> ints, int floats, Set<R64> preserved, int scratchVectors, int stack) { this.inRegisters = inRegisters; this.ints = ints; this.floats = floats; this.preserved = preserved; this.scratchVectors = scratchVectors; this.stack = stack; }

	/** How many filler integers push one more argument past the registers, onto the stack. */
	int filler(List<P<?, ?>> params) { return Math.max(0, inRegisters - (this == WIN64 ? params.size() : (int) params.stream().filter(p -> p.kind != Kind.FLOAT32).count())); }
	/** How many of n parameters the caller leaves on the stack: on Windows the fifth and the sixth, on System V none, where assign takes only what fits in registers. */
	int onStack(int n) { return this == WIN64 ? Math.max(0, n - inRegisters) : 0; }
	/** Where the hidden trap argument lies above rsp on entry: the first place on the stack after the declared parameters. */
	int trapCell(int n) { return stack + 8 * onStack(n); }
	/** The loads that bring the stack arguments into the registers of assign. They come first, while rsp is still what it was on entry. */
	List<Ctl.Arg> entry(List<Reg> regs) {
		var out = new ArrayList<Ctl.Arg>();
		for (var i = 0; i < onStack(regs.size()); i++) out.add(new Ctl.Arg(regs.get(inRegisters + i), stack + 8 * i));
		return out;
	}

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
