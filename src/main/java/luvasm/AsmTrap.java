package luvasm;

/** The function left through a .trap() block: something its author said must never happen, happened. */
public final class AsmTrap extends IllegalStateException {
	AsmTrap(String m) { super(m); }
}
