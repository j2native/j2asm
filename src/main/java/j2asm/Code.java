package j2asm;

import java.util.*;

/** An assembled and verified function: machine code bytes, and the same instructions as assembler text for native builds. */
public final class Code {
	final Fn<?> fn;
	final Abi abi;
	final Body body;
	final List<Line> lines;
	final byte[] bytes, hosted;
	final Set<Feature> needs = EnumSet.noneOf(Feature.class);
	int raw;
	Code(Fn<?> fn, Abi abi) {
		this.fn = fn;
		this.abi = abi;
		var regs = abi.assign(fn.params);
		body = fn.body(abi, regs);
		var entry = abi.entry(regs);
		lines = lines(entry, -1);
		Names.check(fn, abi, body);
		new Verifier(fn, regs, body).verify();
		for (var a : entry) if (a.load().needs() != null) needs.add(a.load().needs());
		for (var l : lines) {
			if (!(l instanceof Op o)) continue;
			if (o.needs() != null) needs.add(o.needs());
			if (!(o instanceof Op.Lea) && o.memory() != null && o.memory().region() == null) raw++;
		}
		bytes = encode(lines);
		hosted = traps() ? encode(lines(entry, abi.trapCell(regs.size()))) : bytes;
	}
	List<Line> lines(List<Ctl.Arg> entry, int trapCell) { var out = new ArrayList<Line>(entry); out.addAll(Lower.lines(body, abi, trapCell)); return out; }
	static byte[] encode(List<Line> lines) {
		var e = new Emitter();
		for (var l : lines) Encode.line(e, l);
		e.resolve();
		return e.bytes();
	}
	/** Whether some block ends in a trap. */
	boolean traps() { return body.blocks.stream().anyMatch(b -> b.exit instanceof Exit.Trap); }
	public byte[] bytes() { return bytes.clone(); }
	public int size() { return bytes.length; }
	/** CPU features this code needs. */
	public Set<Feature> needs() { return Set.copyOf(needs); }
	/** How many memory operands went through Raw, where nothing is checked. 0 means every access was proven. */
	public int raw() { return raw; }
	public String hex() { return HexFormat.of().formatHex(bytes); }

	/** GNU/LLVM assembler source defining a global function. The same function always gives the same text. */
	public String gas(String symbol) {
		var names = new HashMap<Label, String>();
		for (var l : lines) if (l instanceof Ctl.Bind b) names.put(b.l(), ".L" + symbol + "_" + names.size() + "_" + b.l().name.replaceAll("\\W", "_"));
		var s = new StringBuilder(".intel_syntax noprefix\n.text\n.globl " + symbol + "\n" + symbol + ":\n");
		for (var l : lines) s.append(l instanceof Ctl.Bind ? "" : "\t").append(Print.line(l, names::get)).append('\n');
		if (abi == Abi.SYSV) s.append(".section .note.GNU-stack,\"\",@progbits\n"); // ELF: no executable stack wanted
		return s.toString();
	}
	/** The C prototype, from the same declaration the registers came from. Native callers must keep the contract themselves. */
	public String prototype(String symbol) { return note() + c(fn.res.kind, null, false) + " " + symbol + "(" + cParams() + ");\n"; }
	/** A C function-pointer type with this function's signature. */
	public String pointerType(String name) { return note() + "typedef " + c(fn.res.kind, null, false) + " (*" + name + ")(" + cParams() + ");\n"; }

	String note() {
		var s = new StringBuilder();
		for (var p : body.contract) s.append(s.isEmpty() ? "/* the caller promises: " : ", ").append(switch (p) {
			case Rule.Has h -> "a" + (h.region().param() + 1) + " holds " + (h.lenParam() < 0 ? h.count() : "a" + (h.lenParam() + 1)) + " elements";
			case Rule.AtLeast a -> "a" + (a.param() + 1) + " >= " + a.k();
		});
		return s.isEmpty() ? "" : s + " */\n";
	}
	String cParams() {
		var s = new ArrayList<String>();
		for (var i = 0; i < fn.params.size(); i++) { var p = fn.params.get(i); s.add(c(p.kind, p.el, p.writable) + " a" + (i + 1)); }
		return String.join(", ", s);
	}
	static String c(Kind k, El<?> el, boolean writable) {
		return switch (k) { case POINTER -> (writable ? "" : "const ") + el.c + "*"; case COUNT, INT64 -> "long long"; case FLOAT32 -> "float"; case NOTHING -> "void"; };
	}
}
