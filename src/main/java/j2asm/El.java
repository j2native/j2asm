package j2asm;

/** An element type of a buffer. E is only a tag; its supertypes W1 to W8 say which operand widths fit: as wide as the element, and for bytes and 16-bit numbers also the wider ones, which then reach several elements. */
public final class El<E> {
	public interface W1 {}
	public interface W2 {}
	public interface W4 {}
	public interface W8 {}
	public interface I8 extends W1, W2, W4, W8 {}
	public interface I16 extends W2, W4, W8 {}
	public interface F32 extends W4 {}
	public interface I32 extends W4 {}
	public interface F64 extends W8 {}
	public interface I64 extends W8 {}
	final int size;
	final String c;
	El(int size, String c) { this.size = size; this.c = c; }
}
