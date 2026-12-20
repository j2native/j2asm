package j2asm;

import java.util.*;
import j2asm.Val.*;

/**
 * Proves, before a byte runs, what depends on order and paths: registers are written before they are read, a pointer register still holds its
 * pointer, every access is inside its buffer, flags are set before they are read. It walks the block graph until nothing changes, in the manner
 * of the eBPF and JVM verifiers. Whatever it cannot prove it refuses, and says which fact is missing.
 */
final class Verifier {
	final List<Block> blocks;
	final Res<?> res;
	final Transfer transfer;
	final State start = new State();
	final Map<Label, Integer> index = new HashMap<>();
	final Map<Long, State> edges = new HashMap<>();              // what flows from block p to block b
	static final int MOVES = 17; // a bound that creeps one step a round (a loop over a constant range) settles after as many rounds as it has steps
	final List<Map<Long, Integer>> moved = new ArrayList<>();    // how often each bound has weakened at a block; after MOVES it is given up
	final Map<Integer, Map<Long, Long>> lastJoin = new HashMap<>();
	State[] ins;                                                 // the state at the entry of each block, once settled (read by ClaimsTest)

	Verifier(Fn<?> fn, List<Reg> regs, Body body) {
		blocks = body.blocks;
		res = fn.res;
		Arrays.fill(start.g, Val.UNSET);
		for (var i = 0; i < regs.size(); i++) {
			var p = fn.params.get(i);
			var r = regs.get(i);
			switch (p.kind) {
				case POINTER -> start.g[r.code()] = new To(new Region(i, p.el.size, p.writable), 0);
				case COUNT -> { start.g[r.code()] = new Sum(sym(i), 0); start.learn(0, sym(i), 0); start.learn(sym(i), 0, -State.MAX); }
				case INT64 -> start.g[r.code()] = new Sum(sym(i), 0);
				case FLOAT32 -> { start.v[r.code()] = true; start.part[r.code()] = true; } // the calling convention defines the lowest lane only
				case NOTHING -> {}
			}
		}
		for (var c : body.contract) {
			var pointer = c instanceof Rule.Has h0 ? h0.region().param() : -1;
			var number = c instanceof Rule.Has h1 ? h1.lenParam() : c instanceof Rule.AtLeast a1 ? a1.param() : -1;
			if (pointer >= 0 && (pointer >= fn.params.size() || fn.params.get(pointer).kind != Kind.POINTER)) throw new AsmError("the contract names parameter " + (pointer + 1) + " as a buffer, and it is not one of this function's buffers");
			if (number >= 0 && (number >= fn.params.size() || fn.params.get(number).kind != Kind.COUNT && fn.params.get(number).kind != Kind.INT64)) throw new AsmError("the contract takes a length from parameter " + (number + 1) + ", which is not a number of this function (a count taken from another function's lambda?)");
		}
		var lengths = new HashMap<Region, Rule.Has>();
		for (var c : body.contract) switch (c) {
			case Rule.Has h -> { if (lengths.put(h.region(), h) != null) throw new AsmError("the contract gives the length of " + h.region() + " twice"); }
			case Rule.AtLeast a -> start.learn(0, sym(a.param()), a.k());
		}
		transfer = new Transfer(lengths);
		for (var i = 0; i < blocks.size(); i++) { index.put(blocks.get(i).label, i); moved.add(new HashMap<>()); }
	}
	static int sym(int param) { return 1 + param; }
	/** The symbol for "whatever register reg held when block was last entered". */
	static int phi(int block, int reg) { return 100 + block * 16 + reg; }
	static boolean isPhiOf(int sym, int block) { return sym >= 100 && (sym - 100) / 16 == block; }
	static String name(int s) { return s >= 100 ? R64.values()[(s - 100) % 16].text() : "argument " + s; }

	void verify() {
		var preds = new ArrayList<Set<Integer>>();
		for (var b : blocks) preds.add(new LinkedHashSet<>());
		for (var i = 0; i < blocks.size(); i++) for (var t : blocks.get(i).targets()) preds.get(index.get(t)).add(i);
		ins = new State[blocks.size()];
		var settled = false;
		for (var round = 0; round < 200 && !settled; round++) {
			settled = true;
			for (var b = 0; b < blocks.size(); b++) {
				var in = incoming(b, preds.get(b));
				if (in.isEmpty()) continue;
				var st = preds.get(b).size() + (b == 0 ? 1 : 0) >= 2 ? join(b, in) : in.getFirst().copy();
				if (st.same(ins[b])) continue;
				ins[b] = st;
				settled = false;
				flow(b, st.copy());
			}
		}
		if (!settled) throw new AsmError("could not be verified: the analysis did not settle; make the loops simpler");
		var errors = transfer.report();
		for (var b = 0; b < blocks.size(); b++) {
			if (ins[b] == null) errors.add("block " + blocks.get(b).label + " is never reached");
			else flow(b, ins[b].copy());
		}
		if (!errors.isEmpty()) throw new AsmError("not proven safe:\n  " + String.join("\n  ", errors));
	}
	List<State> incoming(int b, Set<Integer> preds) {
		var in = new ArrayList<State>();
		if (b == 0) in.add(start);
		for (var p : preds) { var e = edges.get(State.key(p, b)); if (e != null) in.add(e); }
		return in;
	}
	/** Runs block b from state s and records what reaches each target. */
	void flow(int b, State s) {
		var blk = blocks.get(b);
		transfer.where = blk.label + ": ";
		for (var i : blk.body) transfer.step(s, i);
		switch (blk.exit) {
			case Exit.Ret r -> transfer.returns(s, res.kind);
			case Exit.Trap t -> {}
			case Exit.Goto g -> edges.put(State.key(b, index.get(g.l())), s);
			case Exit.Branch br -> {
				transfer.needFlags(s, br.c(), "the branch");
				var yes = index.get(br.then());
				var no = index.get(br.otherwise());
				// with one target for both ways nothing is learned: keeping either side's facts would be wrong for the other
				edges.put(State.key(b, yes), yes.equals(no) ? s : s.refined(br.c()));
				if (!yes.equals(no)) edges.put(State.key(b, no), s.refined(br.c().negate()));
			}
		}
	}

	/** Where paths meet only what is true on all of them survives. Registers holding different sums get a fresh symbol, and facts move to it. */
	State join(int b, List<State> in) {
		var out = new State();
		out.flags = State.ALL;
		Arrays.fill(out.v, true);
		var phis = new boolean[16];
		for (var r = 0; r < 16; r++) {
			var first = in.getFirst().g[r];
			boolean same = true, sums = true, unset = false, pointer = false;
			for (var s : in) { same &= s.g[r].equals(first); sums &= s.g[r] instanceof Sum; unset |= s.g[r] instanceof Unset; pointer |= s.g[r].pointer(); out.v[r] &= s.v[r]; out.part[r] |= s.part[r]; }
			if (same && !(first instanceof Sum n && isPhiOf(n.sym(), b))) out.g[r] = first;
			else if (sums) { out.g[r] = new Sum(phi(b, r), 0); phis[r] = true; }
			else out.g[r] = unset ? Val.UNSET : pointer ? Val.MAYBE_POINTER : Val.ANY;
		}
		Map<Long, Long> meet = null;
		for (var s : in) {
			out.flags &= s.flags;
			var t = renamed(b, s, phis);
			if (meet == null) { meet = t; continue; }
			var both = new HashMap<Long, Long>();
			meet.forEach((k, c) -> { var d = t.get(k); if (d != null) both.put(k, Math.min(c, d)); });
			meet = both;
		}
		var old = lastJoin.getOrDefault(b, Map.of());
		meet.forEach((k, c) -> {
			var times = old.containsKey(k) && old.get(k) > c ? moved.get(b).merge(k, 1, Integer::sum) : moved.get(b).getOrDefault(k, 0);
			if (times < MOVES) out.le.put(k, c);
		});
		start.le.forEach((k, c) -> out.le.merge(k, c, Math::max)); // the arguments as they came in: true at every point
		lastJoin.put(b, new HashMap<>(out.le));
		return out;
	}
	/** The facts of s, said about the fresh symbols of block b; facts about its symbols from the previous visit are forgotten. */
	static Map<Long, Long> renamed(int b, State s, boolean[] phis) {
		var src = new HashMap<>(s.le);
		for (var r = 0; r < 16; r++) if (phis[r]) { var n = ((Sum) s.g[r]).sym(); src.putIfAbsent(State.key(n, n), 0L); }
		var out = new HashMap<Long, Long>();
		src.forEach((k, c) -> {
			for (var x = -1; x < 16; x++) for (var y = -1; y < 16; y++) {
				var left = side(b, s, phis, x, State.left(k));
				var right = side(b, s, phis, y, State.right(k));
				if (left == null || right == null || left.sym() == right.sym()) continue;
				var moved = c - left.k() + right.k();
				if (Val.near(moved)) out.merge(State.key(left.sym(), right.sym()), moved, Math::max);
			}
		});
		return out;
	}
	/** Symbol sym kept as it is (r = -1), or said through register r, which holds sym + k. Null when that is not possible. */
	static Sum side(int b, State s, boolean[] phis, int r, int sym) {
		if (r < 0) return isPhiOf(sym, b) ? null : new Sum(sym, 0);
		return phis[r] && s.g[r] instanceof Sum n && n.sym() == sym ? new Sum(phi(b, r), n.k()) : null;
	}
}
