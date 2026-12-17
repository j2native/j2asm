package luvasm;

/** A declared parameter. A is what the body gets (a typed register name), J what the Java caller passes. */
public final class P<A, J> {
	interface Make { Object of(Reg reg, int index); }
	final Kind kind;
	final El<?> el;
	final boolean writable;
	final Make make;
	P(Kind kind, El<?> el, boolean writable, Make make) { this.kind = kind; this.el = el; this.writable = writable; this.make = make; }
}
