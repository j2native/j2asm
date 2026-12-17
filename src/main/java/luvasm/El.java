package luvasm;

/** An element type of a buffer. E is only a tag; its supertype W4 or W8 says which operand widths fit. */
public final class El<E> {
	public interface W4 {}
	public interface W8 {}
	public interface F32 extends W4 {}
	public interface I32 extends W4 {}
	public interface F64 extends W8 {}
	public interface I64 extends W8 {}
	final int size;
	final String c;
	El(int size, String c) { this.size = size; this.c = c; }
}
