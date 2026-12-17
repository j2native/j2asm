package luvasm;

/** The only ways out of a block. A branch names both targets, so there is no accidental fall-through. */
sealed interface Exit {
	record Ret() implements Exit {}
	record Goto(Label l) implements Exit {}
	record Trap() implements Exit {}
	/** setter is null when the flags come from further away; the verifier then proves they are set. */
	record Branch(Sets setter, Cond c, Label then, Label otherwise) implements Exit {}
}
