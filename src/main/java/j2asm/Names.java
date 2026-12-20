package j2asm;

import java.util.*;

/**
 * A register that holds a parameter has two names: the parameter's, from the lambda, and its own, such as rdx. Which parameter it holds depends on the
 * system, so a body that writes under one name and reads under the other means one thing on Windows and another on Linux. The rule: whatever is read was last
 * written under the same name, on every path, where the call itself writes the parameters under theirs. A body that keeps it does on every system what it would
 * do if the parameters had registers of their own.
 * An instruction does not say by which name a register came into it. So the body is built for each system, and once more with the parameters in registers that
 * no system gives them: an operand that is in every build the register of one and the same parameter was written with that parameter's name, and any other with
 * a register's own. A body may choose a register of its own by looking at where a parameter lies (reg() is public). Then the rule holds for what it chose, and
 * two values that have a register each on one system may not share one on the other.
 */
final class Names {
	/** One instruction, with a bit for each register, vector registers from bit 16: read and written by their own names, read and written as parameters. */
	record Use(int reads, int writes, int readsParams, int writesParams, String where, Op op) {
		String text() { return line(where, op); }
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
	/** Where each build has the parameters: the two systems in the order of Abi, then the one with the parameters apart. This object is about build number mine. */
	private final List<List<Reg>> places; private final int mine;
	/** For each register that the body uses by its own name, the one it is on the other system; and what is wrong when that is not one and the same. */
	private final Reg[] twin = new Reg[32]; private String shared;
	private final State any = new State(); private final Transfer transfer = new Transfer(Map.of());

	/**
	 * One for each system the function can be assembled for. What one convention allows and the other does not (xmm8, rsi without saving it) is refused there and
	 * not here. built is the body that is going to run, under the convention host: that one is looked at, since a copy of it may have come out different.
	 */
	static List<Names> of(Fn<?> fn, Abi host, Body built) {
		var places = new ArrayList<List<Reg>>(); var builds = new ArrayList<Body>(); var out = new ArrayList<Names>();
		for (var abi : Abi.values()) { var regs = abi.assign(fn.params); places.add(regs); builds.add(abi == host ? built : fn.body(abi, regs)); }
		var apart = new ArrayList<Reg>(); for (var p : fn.params) apart.add(p.kind == Kind.FLOAT32 ? Xmm.values()[8 + apart.size()] : APART.get(apart.size()));
		places.add(apart); builds.add(fn.body(null, apart));
		for (var abi : Abi.values()) if (allowed(builds.get(abi.ordinal()), abi)) out.add(new Names(fn, abi, places, builds));
		if (out.size() == 2) for (var n : out) if (n.shared != null) throw new AsmError(n.shared);
		return out;
	}
	private static boolean allowed(Body body, Abi abi) { try { Lower.check(body, abi); return true; } catch (AsmError e) { return false; } }
	static void check(Fn<?> fn, Abi host, Body built) {
		var faults = of(fn, host, built).stream().flatMap(n -> n.faults().stream()).toList();
		if (!faults.isEmpty()) throw new AsmError("not proven safe:\n  " + String.join("\n  ", faults));
	}

	private Names(Fn<?> fn, Abi abi, List<List<Reg>> places, List<Body> builds) {
		this.places = places; mine = abi.ordinal(); system = system(mine); regs = places.get(mine); body = builds.get(mine); transfer.seen = new ArrayList<>(); Arrays.fill(any.v, true);
		var other = places.get(1 - mine); var alike = 0; for (var i = 0; i < regs.size(); i++) if (regs.get(i) == other.get(i)) alike |= bit(regs.get(i)); this.alike = alike;
		for (var x : builds) if (x.blocks.size() != body.blocks.size()) throw changed();
		for (var b = 0; b < body.blocks.size(); b++) {
			var block = body.blocks.get(b); var ops = new ArrayList<List<Op>>(); for (var x : builds) ops.add(x.blocks.get(b).body);
			for (var x : ops) if (x.size() != block.body.size()) throw changed();
			var where = block.label + ": "; var list = new ArrayList<Use>(); uses.add(list);
			for (var k = 0; k < block.body.size(); k++) { var at = k; list.add(use(where, ops.stream().map(x -> x.get(at)).toList())); }
			if (!(block.exit instanceof Exit.Ret) || fn.res.kind == Kind.NOTHING) continue;
			var result = fn.res.kind == Kind.FLOAT32 ? Xmm.XMM0 : R64.RAX; own(where, null, result, result); list.add(new Use(bit(result), 0, 0, 0, where, null));
		}
	}
	static AsmError changed() { return new AsmError("the body came out different when it was built a second time: it may depend on its parameters only"); }
	private static String system(int build) { return build == Abi.WIN64.ordinal() ? "Windows" : "Linux"; }
	private static String line(String where, Op op) { return where + (op == null ? "ret" : Print.line(op)); }
	private static int number(Reg r) { return (r instanceof Xmm || r instanceof Ymm ? 16 : 0) + r.code(); }
	static int bit(Reg r) { return 1 << number(r); }

	/** The same instruction of every build. */
	private Use use(String where, List<Op> builds) {
		var op = builds.get(mine); var reads = split(where, op, builds.stream().map(this::operands).toList()); var writes = split(where, op, builds.stream().map(Op::writes).toList());
		if ((reads[0] == 0 || reads[1] == 0) && seen(op).isEmpty()) reads[0] = reads[1] = 0; // xor x, x reads nothing, unless it is one register under two names
		return new Use(reads[0], writes[0], reads[1], writes[1], where, op);
	}
	private int[] split(String where, Op op, List<? extends List<? extends Reg>> builds) {
		var here = builds.get(mine); for (var x : builds) if (x.size() != here.size()) throw changed();
		var out = new int[2];
		for (var k = 0; k < here.size(); k++) if (parameter(builds, k)) out[1] |= bit(here.get(k)); else { out[0] |= bit(here.get(k)); own(where, op, here.get(k), builds.get(1 - mine).get(k)); }
		return out;
	}
	/** Whether operand k is in every build the register of one and the same parameter. */
	private boolean parameter(List<? extends List<? extends Reg>> builds, int k) {
		for (var i = 0; i < regs.size(); i++) { var same = true; for (var b = 0; b < builds.size(); b++) same &= number(places.get(b).get(i)) == number(builds.get(b).get(k)); if (same) return true; }
		return false;
	}
	private void own(String where, Op op, Reg here, Reg there) {
		var first = twin[number(here)]; if (first == null) twin[number(here)] = there;
		if (first != null && number(first) != number(there) && shared == null) shared = line(where, op) + ": on " + system + " " + here.text() + " stands for two values of the function's own, and on " + system(1 - mine)
			+ " each has a register, " + first.text() + " and " + there.text() + ": a register chosen by where the parameters lie must not be one that another value is in";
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
