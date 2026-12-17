package luvasm;

import java.util.*;

/** Whole-function rules that need no path analysis, and the flat list of lines with prologue, epilogue and jumps. */
final class Lower {
	/** trapCell is where the hidden trap argument lies above rsp on entry, or -1 for a native build, where a trap stops the program. */
	static List<Line> lines(Body body, Abi abi, int trapCell) {
		check(body, abi);
		var blocks = body.blocks;
		var out = new ArrayList<Line>();
		var wide = blocks.stream().flatMap(b -> b.body.stream()).anyMatch(i -> i.writes().stream().anyMatch(r -> r instanceof Ymm));
		body.saved.forEach(r -> out.add(new Ctl.Push(r)));
		for (var k = 0; k < blocks.size(); k++) {
			var b = blocks.get(k);
			var next = k + 1 < blocks.size() ? blocks.get(k + 1).label : null;
			out.add(new Ctl.Bind(b.label));
			out.addAll(b.body);
			switch (b.exit) {
				case Exit.Ret r -> leave(out, body, wide);
				case Exit.Goto g -> { if (g.l() != next) out.add(new Ctl.Jump(g.l())); }
				case Exit.Branch br -> {
					if (br.then() == next) out.add(new Ctl.Jcc(br.c().negate(), br.otherwise()));
					else {
						out.add(new Ctl.Jcc(br.c(), br.then()));
						if (br.otherwise() != next) out.add(new Ctl.Jump(br.otherwise()));
					}
				}
				case Exit.Trap t -> {
					if (trapCell < 0) { out.add(new Ctl.Ud2()); break; }
					out.add(new Ctl.Report(trapCell + 8 * body.saved.size(), k + 1));
					leave(out, body, wide);
				}
			}
		}
		return out;
	}
	static void leave(List<Line> out, Body body, boolean wide) {
		if (wide) out.add(new Ctl.Vzeroupper());
		body.saved.reversed().forEach(x -> out.add(new Ctl.Pop(x)));
		out.add(new Ctl.Return());
	}
	static void check(Body body, Abi abi) {
		if (body.blocks.isEmpty()) throw new AsmError("a function needs at least one block");
		var labels = new HashSet<Label>();
		for (var b : body.blocks) if (!labels.add(b.label)) throw new AsmError("two blocks named " + b.label);
		if (new HashSet<>(body.saved).size() != body.saved.size()) throw new AsmError("saving(..) names a register twice");
		for (var r : body.saved) if (!abi.preserved.contains(r) && !otherAbiPreserves(r)) throw new AsmError("saving(" + r + "): it is not callee-saved, restoring it would overwrite the result or an argument");
		for (var b : body.blocks) {
			for (var t : b.targets()) if (!labels.contains(t)) throw new AsmError("jump to a label with no block: " + t);
			for (var i : b.body) for (var w : i.writes()) checkWrite(i, w, body, abi);
		}
	}
	/** rsi and rdi are callee-saved on Windows only; saving them elsewhere is needless but harmless, so one source serves both. */
	static boolean otherAbiPreserves(R64 r) { return r == R64.RSI || r == R64.RDI; }
	static void checkWrite(Op i, Reg w, Body body, Abi abi) {
		if (w instanceof R64 || w instanceof R32) {
			var r = R64.values()[w.code()];
			if (r == R64.RSP) throw new AsmError("rsp may not be written: " + Print.line(i));
			if (abi.preserved.contains(r) && !body.saved.contains(r)) throw new AsmError(r.text() + " is callee-saved on " + abi + ", declare saving(" + r + "): " + Print.line(i));
		} else if (w.code() >= abi.scratchVectors) throw new AsmError(w.text() + " is callee-saved on " + abi + ": " + Print.line(i));
	}
}
