package j2asm;

import java.util.*;

/**
 * A register that holds a parameter has two names: the parameter's, from the lambda, and its own, such as rdx. Which parameter it holds depends on the
 * system, so a body that writes under one name and reads under the other means one thing on Windows and another on Linux. The rule: whatever is read was last
 * written under the same name, on every path, where the call itself writes the parameters under theirs. A body that keeps it does on every system what it would
 * do if the parameters had registers of their own.
 * An instruction does not say by which name a register came into it. So the body is built once more with the parameters in registers that no system gives them:
 * an operand that moved was written with a parameter's name.
 */
final class Names {
	/** One instruction, with a bit for each register, vector registers from bit 16: read and written by their own names, read and written as parameters. */
	record Use(int reads, int writes, int readsParams, int writesParams, String where, Op op) {
		String text() { return where + (op == null ? "ret" : Print.line(op)); }
	}
	/** The writes that may have been the last ones before some point: the registers written as a parameter, and for each register the write by its own name. */
	static final class Last {
		int params; final Use[] own = new Use[32];
		Last copy() { var l = new Last(); l.add(this); return l; }
		boolean add(Last o) {
			var changed = (o.params & ~params) != 0; params |= o.params;
			for (var r = 0; r < 32; r++) if (own[r] == null && o.own[r] != null) { own[r] = o.own[r]; changed = true; }
			return changed;
		}
	}
	static final List<R64> APART = List.of(R64.RBX, R64.RBP, R64.R12, R64.R13, R64.R14, R64.R15);

	final String system; final List<Reg> regs; final Body body; final int alike; final List<List<Use>> uses = new ArrayList<>();
	private final State any = new State(); private final Transfer transfer = new Transfer(Map.of());

	/** One for each system the function can be assembled for. What one convention allows and the other does not (xmm8, rsi without saving it) is refused there and not here. */
	static List<Names> of(Fn<?> fn) {
		var apart = new ArrayList<Reg>(); for (var p : fn.params) apart.add(p.kind == Kind.FLOAT32 ? Xmm.values()[8 + apart.size()] : APART.get(apart.size()));
		var moved = fn.body(null, apart); var out = new ArrayList<Names>();
		for (var abi : Abi.values()) { var regs = abi.assign(fn.params); var body = fn.body(abi, regs); if (allowed(body, abi)) out.add(new Names(fn, abi, regs, body, moved)); }
		return out;
	}
	private static boolean allowed(Body body, Abi abi) { try { Lower.check(body, abi); return true; } catch (AsmError e) { return false; } }
	static void check(Fn<?> fn) {
		var faults = of(fn).stream().flatMap(n -> n.faults().stream()).toList();
		if (!faults.isEmpty()) throw new AsmError("not proven safe:\n  " + String.join("\n  ", faults));
	}

	Names(Fn<?> fn, Abi abi, List<Reg> regs, Body body, Body moved) {
		system = abi == Abi.WIN64 ? "Windows" : "Linux"; this.regs = regs; this.body = body; transfer.seen = new ArrayList<>(); Arrays.fill(any.v, true);
		var other = (abi == Abi.WIN64 ? Abi.SYSV : Abi.WIN64).assign(fn.params); var alike = 0; for (var i = 0; i < regs.size(); i++) if (regs.get(i) == other.get(i)) alike |= bit(regs.get(i)); this.alike = alike;
		if (body.blocks.size() != moved.blocks.size()) throw changed();
		for (var b = 0; b < body.blocks.size(); b++) {
			var ops = body.blocks.get(b).body; var ops2 = moved.blocks.get(b).body; if (ops.size() != ops2.size()) throw changed();
			var where = body.blocks.get(b).label + ": "; var list = new ArrayList<Use>(); uses.add(list);
			for (var k = 0; k < ops.size(); k++) list.add(use(where, ops.get(k), ops2.get(k)));
			if (body.blocks.get(b).exit instanceof Exit.Ret && fn.res.kind != Kind.NOTHING) list.add(new Use(bit(fn.res.kind == Kind.FLOAT32 ? Xmm.XMM0 : R64.RAX), 0, 0, 0, where, null));
		}
	}
	static AsmError changed() { return new AsmError("the body came out different when it was built a second time: it may depend on its parameters only"); }
	static int bit(Reg r) { return 1 << (r instanceof Xmm || r instanceof Ymm ? 16 : 0) + r.code(); }

	private Use use(String where, Op op, Op moved) {
		var reads = split(operands(op), operands(moved)); var writes = split(op.writes(), moved.writes());
		if ((reads[0] == 0 || reads[1] == 0) && seen(op).isEmpty()) reads[0] = reads[1] = 0; // xor x, x reads nothing, unless it is one register under two names
		return new Use(reads[0], writes[0], reads[1], writes[1], where, op);
	}
	private static int[] split(List<? extends Reg> here, List<? extends Reg> moved) {
		if (here.size() != moved.size()) throw changed();
		var out = new int[2]; for (var k = 0; k < here.size(); k++) out[here.get(k) == moved.get(k) ? 0 : 1] |= bit(here.get(k));
		return out;
	}
	/** Operand by operand what an instruction reads, as the verifier sees it, and both operands of those that may be a zeroing. */
	private List<? extends Reg> operands(Op op) {
		return switch (op) {
			case Op.Alu64(var _, var d, Gpr64 s) -> List.of(d, s.reg());
			case Op.Alu32(var _, var d, R32 s) -> List.of(d, s);
			case Op.Arith(var v, var d, var a, Vec<?> b) -> v.accumulates() ? List.of(d.asReg(), a.asReg(), b.asReg()) : List.of(a.asReg(), b.asReg());
			default -> seen(op);
		};
	}
	private List<Reg> seen(Op op) { transfer.seen.clear(); Arrays.fill(any.g, Val.ANY); transfer.apply(any, op); return List.copyOf(transfer.seen); }

	Last start() { var l = new Last(); for (var r : regs) l.params |= bit(r); return l; }
	/** What is wrong with the reads of an instruction, or null. */
	String fault(Last last, Use u) {
		if ((u.reads & ~alike & last.params) == 0 && u.readsParams == 0) return null;
		for (var i = 0; i < regs.size(); i++) {
			var r = regs.get(i); var b = bit(r); var own = last.own[Integer.numberOfTrailingZeros(b)];
			if ((u.readsParams & b) != 0 && own != null) return u.text() + " reads argument " + (i + 1) + ", but on " + system + " that lives in " + r.text() + ", and '" + own.text() + "' has written something else there: keep your own value in another register" + (r instanceof Xmm ? "" : " (rax; r10 and r11 with up to four parameters; rbx and r12 to r15 with saving(..))");
			if ((u.reads & b & ~alike & last.params) != 0) return u.text() + " reads " + r.text() + " by that name, and on " + system + " argument " + (i + 1) + " is in it: use the argument's name from the lambda, which is right on every system";
		}
		return null;
	}
	static void advance(Last last, Use u) {
		last.params = last.params & ~u.writes | u.writesParams;
		for (var w = u.writes; w != 0; w &= w - 1) last.own[Integer.numberOfTrailingZeros(w)] = u;
		for (var w = u.writesParams; w != 0; w &= w - 1) last.own[Integer.numberOfTrailingZeros(w)] = null;
	}
	/** Follows every path until nothing new can be the last write anywhere, then looks at every read. */
	List<String> faults() {
		var index = new HashMap<Label, Integer>(); for (var b : body.blocks) index.put(b.label, index.size());
		var in = new Last[uses.size()]; in[0] = start(); var work = new ArrayDeque<>(List.of(0));
		while (!work.isEmpty()) {
			var b = work.remove(); var l = in[b].copy(); for (var u : uses.get(b)) advance(l, u);
			for (var t : body.blocks.get(b).targets()) { var to = index.get(t); var first = in[to] == null; if (first) in[to] = new Last(); if (in[to].add(l) || first) work.add(to); }
		}
		var out = new ArrayList<String>();
		for (var b = 0; b < in.length; b++) if (in[b] != null) for (var u : uses.get(b)) { var fault = fault(in[b], u); if (fault != null) out.add(fault); advance(in[b], u); }
		return out;
	}
}
