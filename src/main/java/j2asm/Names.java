package j2asm;

import java.util.*;

/**
 * A register that holds a parameter has two names: the parameter's, from the lambda, and its own, such as rdx. Which parameter it holds depends on the
 * system, so a body that writes under one name and reads under the other means one thing on Windows and another on Linux. The rule: whatever is read was last
 * written under the same name, on every path, where the call itself writes the parameters under theirs.
 * <p>
 * An instruction does not say by which name a register came into it. So the body is built for each system, and once more with the parameters in registers that
 * no system gives them. A name is the register on this system together with the one on the other. It is a parameter's when it is that parameter's register in
 * every build, and the body's own otherwise: rdx is rdx on both, and what a body chose by looking at where a parameter lies (reg() is public) may be r8 here and
 * rcx there. The third build is for a body that looks for a free register and forgets a parameter. Both systems give out their registers in order, so what it
 * takes is often that parameter's on both, and there the third build has something else.
 * <p>
 * Why that is enough. Say a read finds on Windows what instruction x wrote last to its register there, and on Linux what instruction y did. Both wrote under the
 * name that is read, so each of them wrote both registers, and neither can have come before the other: x is y. So, step by step, both systems read the same
 * values, write the same and branch the same way. It takes the same instructions in every build, and the same registers when it is built for the same system
 * again, which same(..) sees to: otherwise the body that is looked at is not the one that another link, or the other system, gets.
 * <p>
 * What was written under a parameter's name may also be read by an own name of the same two registers: a first float is in xmm0 on both systems, where a float
 * result goes as well. The other way round the argument is gone. That would be so on both systems alike, and it is refused: something was forgotten, or a helper
 * that gives another name for the parameter has no right answer for the third build.
 */
final class Names {
	/** Marks a name as a parameter's. Below it are five bits for the register on the other system and five for the one on this, vector registers from 16. */
	static final int PARAMETER = 1 << 10;
	/** One instruction: the names it reads and the names it writes. */
	record Use(int[] reads, int[] writes, String where, Op op) {
		String text() { return where + (op == null ? "ret" : Print.line(op)); }
		boolean reads(Reg r) { return has(reads, r); }
		boolean writes(Reg r) { return has(writes, r); }
		private static boolean has(int[] names, Reg r) { for (var n : names) if (here(n) == number(r)) return true; return false; }
	}
	/** For each register the names under which it may have been written last before some point, and by what: an instruction, or null for the call itself. */
	static final class Last {
		/** Three are enough to know that no read can be right: it agrees with two at most, the parameter's name and the own one of the same two registers. */
		static final int KEPT = 3 * 32;
		final int[] name = new int[KEPT]; final Use[] by = new Use[KEPT];
		Last() { Arrays.fill(name, -1); }
		Last copy() { var l = new Last(); l.add(this); return l; }
		boolean add(Last o) { var changed = false; for (var i = 0; i < KEPT; i++) if (o.name[i] >= 0) changed |= may(o.name[i], o.by[i]); return changed; }
		private boolean may(int n, Use u) {
			for (var i = here(n); i < KEPT; i += 32) { if (name[i] == n) return false; if (name[i] < 0) { name[i] = n; by[i] = u; return true; } }
			return false;
		}
		void write(int n, Use u) { for (var i = here(n); i < KEPT; i += 32) name[i] = -1; may(n, u); }
		/** The place of a write under another name that a read under this one may find, or -1. */
		int other(int n) { for (var i = here(n); i < KEPT; i += 32) if (name[i] >= 0 && !finds(n, name[i])) return i; return -1; }
		private static boolean finds(int read, int written) { return read == written || read == (written & ~PARAMETER); }
	}
	static final List<R64> APART = List.of(R64.RBX, R64.RBP, R64.R12, R64.R13, R64.R14, R64.R15);
	/** The text of every register, with its kind. */
	private static final Map<String, Class<?>> KINDS = new HashMap<>();
	static { for (var all : List.<Reg[]>of(R64.values(), R32.values(), Reg16.values(), Reg8.values(), Xmm.values(), Ymm.values())) for (var r : all) KINDS.put(r.text(), r.getClass()); }

	final String system, other; final List<Reg> regs; final Body body; final List<List<Use>> uses = new ArrayList<>();
	/** Where the other system has the parameters, and where the third build has them; and the name of each. */
	private final List<Reg> there, apart; private final int[] parameters;
	private final State any = new State(); private final Transfer transfer = new Transfer(Map.of());

	/** One build of the body, its text, and which one it is. */
	private record Build(Body body, List<List<String>> text, String which) { Build(Body body, String which) { this(body, lines(body), which); } }

	/**
	 * One for each system the function can be assembled for. What one convention allows and the other does not (xmm8, rsi without saving it) is refused there and
	 * not here. built is the body that is going to run, under the convention host: that one is looked at, since a copy of it may have come out different.
	 */
	static List<Names> of(Fn<?> fn, Abi host, Body built) {
		var places = new ArrayList<List<Reg>>(); var builds = new ArrayList<Build>(); var out = new ArrayList<Names>();
		var runs = host == null ? null : new Build(built, "for " + system(host.ordinal()));
		if (runs != null) same(runs, new Build(fn.body(host, host.assign(fn.params)), "when it was built once more"), true);
		for (var abi : Abi.values()) { var regs = abi.assign(fn.params); places.add(regs); builds.add(abi == host ? runs : new Build(fn.body(abi, regs), "for " + system(abi.ordinal()))); }
		var apart = new ArrayList<Reg>(); for (var p : fn.params) apart.add(p.kind == Kind.FLOAT32 ? Xmm.values()[8 + apart.size()] : APART.get(apart.size()));
		places.add(apart); builds.add(new Build(fn.body(null, apart), "with its parameters in other registers"));
		same(builds.get(0), builds.get(1), false); same(builds.get(0), builds.get(2), false);
		for (var abi : Abi.values()) if (allowed(builds.get(abi.ordinal()).body, abi)) out.add(new Names(fn, abi.ordinal(), places, builds.stream().map(Build::body).toList()));
		return out;
	}
	private static boolean allowed(Body body, Abi abi) { try { Lower.check(body, abi); return true; } catch (AsmError e) { return false; } }
	static void check(Fn<?> fn, Abi host, Body built) {
		var faults = of(fn, host, built).stream().flatMap(n -> n.faults().stream()).toList();
		if (!faults.isEmpty()) throw new AsmError("not proven safe:\n  " + String.join("\n  ", faults));
	}

	// ---- the builds must be the same but for the registers: otherwise what is found out about one says nothing about the other ----
	/** The same text in two builds, but for the registers, or with them when both were built for the same ones. */
	private static void same(Build one, Build two, boolean registers) {
		var x = one.text; var y = two.text;
		if (x.size() != y.size()) throw changed("it has " + x.size() + " blocks " + one.which + " and " + y.size() + " " + two.which);
		if (!one.body.contract.equals(two.body.contract)) throw changed("it has one contract " + one.which + " and another one " + two.which);
		for (var b = 0; b < x.size(); b++) for (var k = 0; k < x.get(b).size(); k++) { // the last line of a block is its exit, and no other line is like one: so none is looked for behind it
			var p = x.get(b).get(k); var q = y.get(b).get(k);
			if (registers ? !p.equals(q) : !alike(p, q)) throw changed("in block '" + one.body.blocks.get(b).label + "' it has '" + p + "' " + one.which + " and '" + q + "' " + two.which);
		}
	}
	private static AsmError changed(String how) {
		return new AsmError("the body came out different: " + how + ". It must give the same lines whatever registers its parameters are in, and every time. No line and no constant may depend on reg(): if the systems need different ones, write two functions and choose outside the lambda. And nothing outside the lambda may change between two builds, as a counter or an iterator does; a list that is only read may lie there");
	}
	/** Each block as text, with its exit as the last line and numbers for the blocks it goes to: what a label is called does not matter. */
	private static List<List<String>> lines(Body body) {
		var at = new HashMap<Label, Integer>(); for (var b : body.blocks) at.put(b.label, at.size() + 1);
		var out = new ArrayList<List<String>>();
		for (var b : body.blocks) {
			var lines = new ArrayList<String>(); out.add(lines); for (var op : b.body) lines.add(Print.line(op));
			lines.add(switch (b.exit) {
				case Exit.Ret _ -> "ret"; case Exit.Trap _ -> "trap"; case Exit.Goto g -> "jmp to block " + at.get(g.l());
				case Exit.Branch j -> "j" + j.c().text() + " to block " + at.get(j.then()) + " or else " + at.get(j.otherwise());
			});
		}
		return out;
	}
	/** Whether two lines differ in nothing but their registers, each of the same kind as its counterpart. */
	private static boolean alike(String a, String b) {
		var x = new StringTokenizer(a, " ,[]+-*", true); var y = new StringTokenizer(b, " ,[]+-*", true);
		while (x.hasMoreTokens() && y.hasMoreTokens()) { var p = x.nextToken(); var q = y.nextToken(); if (!p.equals(q) && (!KINDS.containsKey(p) || KINDS.get(p) != KINDS.get(q))) return false; }
		return x.hasMoreTokens() == y.hasMoreTokens();
	}

	// ---- the names of one system ----
	private Names(Fn<?> fn, int mine, List<List<Reg>> places, List<Body> builds) {
		system = system(mine); other = system(1 - mine); regs = places.get(mine); there = places.get(1 - mine); apart = places.get(2); body = builds.get(mine); transfer.seen = new ArrayList<>(); Arrays.fill(any.v, true);
		parameters = new int[regs.size()]; for (var i = 0; i < parameters.length; i++) parameters[i] = number(regs.get(i)) | number(there.get(i)) << 5 | PARAMETER;
		for (var b = 0; b < body.blocks.size(); b++) {
			var block = body.blocks.get(b); var second = builds.get(1 - mine).blocks.get(b).body; var third = builds.get(2).blocks.get(b).body;
			var where = block.label + ": "; var list = new ArrayList<Use>(); uses.add(list);
			for (var k = 0; k < block.body.size(); k++) list.add(use(where, block.body.get(k), second.get(k), third.get(k)));
			if (!(block.exit instanceof Exit.Ret) || fn.res.kind == Kind.NOTHING) continue;
			var result = number(fn.res.kind == Kind.FLOAT32 ? Xmm.XMM0 : R64.RAX); list.add(new Use(new int[] { result | result << 5 }, new int[0], where, null));
		}
	}
	private static String system(int build) { return build == Abi.WIN64.ordinal() ? "Windows" : "Linux"; }
	private static int number(Reg r) { return (r instanceof Xmm || r instanceof Ymm ? 16 : 0) + r.code(); }
	private static int here(int name) { return name & 31; }
	private static int there(int name) { return name >> 5 & 31; }
	private static String text(int register) { return register < 16 ? R64.values()[register].text() : Xmm.values()[register - 16].text(); }

	/** The same instruction of three builds: this system's, the other one's, and the one with the parameters apart. */
	private Use use(String where, Op op, Op second, Op third) {
		var reads = names(operands(op), operands(second), operands(third)); var writes = names(op.writes(), second.writes(), third.writes());
		if (reads.length == 2 && reads[0] == reads[1] && seen(op).isEmpty()) reads = new int[0]; // xor x, x reads nothing, unless it is one register under two names
		return new Use(reads, writes, where, op);
	}
	private int[] names(List<? extends Reg> here, List<? extends Reg> second, List<? extends Reg> third) {
		var out = new int[here.size()]; for (var k = 0; k < out.length; k++) out[k] = name(here.get(k), second.get(k), third.get(k));
		return out;
	}
	private int name(Reg here, Reg second, Reg third) {
		var own = number(here) | number(second) << 5;
		for (var i = 0; i < parameters.length; i++) if (parameters[i] == (own | PARAMETER) && number(apart.get(i)) == number(third)) return parameters[i];
		return own;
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

	// ---- the rule ----
	Last start() { var l = new Last(); for (var p : parameters) l.write(p, null); return l; }
	static void advance(Last last, Use u) { for (var n : u.writes) last.write(n, u); }
	/** What is wrong with the reads of an instruction, or null. */
	String fault(Last last, Use u) {
		for (var n : u.reads) { var i = last.other(n); if (i >= 0) return u.text() + why(n, last.name[i], last.by[i]); }
		return null;
	}
	private String why(int read, int written, Use by) {
		var r = text(here(read));
		if ((read & PARAMETER) != 0) return " reads argument " + argument(read) + ", but on " + system + " that lives in " + r + ", and '" + by.text() + "' has written something else there: keep your own value in another register"
			+ (here(read) >= 16 ? "" : " (rax; r10 and r11 with up to four parameters; rbx and r12 to r15 with saving(..)). If the body asks Abi.host() which one to take: that names this machine in the check of either system, so ask for the reg() of a parameter instead")
			+ ((read ^ written) != PARAMETER ? "" : ". If a helper gave you " + r + " for the argument itself, to read or to write, it has to answer right for every register, also for those that no system uses, as " + (here(read) >= 16 ? "Ymm.values()[k.ordinal()]" : "R32.values()[a.reg().code()]") + " does");
		if ((written & PARAMETER) == 0) return ": on " + system + " " + r + " holds what '" + by.text() + "' has written, which on " + other + " is in " + text(there(written)) + ", but there this reads " + text(there(read))
			+ ": a register that you choose by where the parameters lie must keep its value until it is read, on both systems";
		if (here(read) == there(read)) return " reads " + r + " by that name, and on " + system + " argument " + argument(written) + " is in it: use the argument's name from the lambda, which is right on every system";
		return " reads " + r + ", and on " + system + " argument " + argument(written) + " is in it; on " + other + " the body names " + text(there(read)) + " here, and that argument is in " + text(there(written)) + ": take an argument by its name from the lambda, the same one on every system";
	}
	private int argument(int name) { for (var i = 0; i < parameters.length; i++) if (parameters[i] == name) return i + 1; throw new IllegalStateException(); }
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
