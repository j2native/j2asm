package luvasm;

/** A conditional exit still missing its other target. */
public final class OpenBranch {
	final OpenBlock b;
	final Sets setter;
	final Cond c;
	final Label then;
	OpenBranch(OpenBlock b, Sets setter, Cond c, Label then) { this.b = b; this.setter = setter; this.c = c; this.then = then; }
	public Block orElse(Label otherwise) { return new Block(b, new Exit.Branch(setter, c, then, otherwise)); }
}
