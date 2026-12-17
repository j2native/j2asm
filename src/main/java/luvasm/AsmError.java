package luvasm;

/** The program broke a whole-function rule. */
public final class AsmError extends IllegalStateException {
	AsmError(String m) { super(m); }
}
