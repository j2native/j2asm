package luvasm;

/** A declared result; J is the Java type the caller gets. */
public final class Res<J> {
	final Kind kind;
	Res(Kind kind) { this.kind = kind; }
}
