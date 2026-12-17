package luvasm;

/** Managed mode stopped an instruction that native code would have run into the ground: a bad address, an unset register, an undefined flag. */
public final class AsmFault extends IllegalStateException {
	AsmFault(String m) { super(m); }
}
