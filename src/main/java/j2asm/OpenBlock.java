package j2asm;

import java.util.List;

/** A block still missing its exit: a function does not accept it, so forgetting the exit is a compile error. */
public final class OpenBlock {
	final Label label;
	final List<Straight> body;
	OpenBlock(Label label, List<Straight> body) { this.label = label; this.body = body; }
	public Block ret() { return new Block(this, new Exit.Ret()); }
	public Block jmp(Label l) { return new Block(this, new Exit.Goto(l)); }
	/** The same as jmp. */
	public Block goTo(Label l) { return jmp(l); }
	/** Stops the program with an illegal instruction: for what must never happen. */
	public Block trap() { return new Block(this, new Exit.Trap()); }
	/** A conditional exit carries the instruction that sets its flags, so it can never read stale ones. */
	public OpenBranch when(SetsAll setter, Cond c, Label then) { return new OpenBranch(this, setter, c, then); }
	/** After inc or dec the carry flag is stale, so the unsigned conditions do not compile here. */
	public OpenBranch when(SetsNoCarry setter, Cond.NoCarry c, Label then) { return new OpenBranch(this, setter, c, then); }
	/** For flags set further away. The verifier refuses it unless they are set on every path. */
	public OpenBranch whenFlags(Cond c, Label then) { return new OpenBranch(this, null, c, then); }
}
