package luvasm;

/** Names a block. Where it ends up belongs to one assembly run, not to the label, so a function can be assembled many times. */
public final class Label {
	final String name;
	public Label(String name) { this.name = name; }
	public Label() { this("b"); }
	@Override public String toString() { return name; }
}
