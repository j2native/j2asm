package luvasm;

import java.util.*;

/** A label, straight-line code and exactly one exit. Made only through an OpenBlock. */
public final class Block {
	final Label label;
	final List<Op> body;
	final Exit exit;
	Block(OpenBlock b, Exit exit) {
		label = b.label;
		body = Op.flat(b.body);
		if (exit instanceof Exit.Branch br && br.setter() != null) body.add((Op) br.setter());
		this.exit = exit;
	}
	List<Label> targets() {
		return switch (exit) {
			case Exit.Goto g -> List.of(g.l());
			case Exit.Branch br -> List.of(br.then(), br.otherwise());
			case Exit.Ret r -> List.of();
			case Exit.Trap t -> List.of();
		};
	}
}
