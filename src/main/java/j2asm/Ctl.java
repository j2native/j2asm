package j2asm;

/** Control flow and stack lines. Only lowering makes them. */
sealed interface Ctl extends Line {
	record Bind(Label l) implements Ctl {}
	record Jump(Label l) implements Ctl {}
	record Jcc(Cond c, Label l) implements Ctl {}
	record Push(R64 r) implements Ctl {}
	record Pop(R64 r) implements Ctl {}
	record Vzeroupper() implements Ctl {}
	record Return() implements Ctl {}
	/** An argument the caller left on the stack, loaded from [rsp+disp] into the register it has while the body runs. */
	record Arg(Reg to, int disp) implements Ctl {
		Op load() {
			var from = new Addr(R64.RSP, null, 1, disp, null);
			return to instanceof R64 r ? new Op.Mov64(r, new Operand.Read64(from)) : new Op.LoadSs((Xmm) to, new Operand.Read32(from));
		}
	}
	/** A trap in a native build: nobody to report to, so the program stops. */
	record Ud2() implements Ctl {}
	/** A trap under the JVM: writes number id to the cell whose address is the hidden argument at [rsp+disp], then the function returns. */
	record Report(int disp, int id) implements Ctl {}
}
