package j2asm;

import java.util.function.Function;

/** Line to Intel-syntax text as clang's assembler reads it. */
final class Print {
	static String line(Line line) { return line(line, l -> l.name); }
	static String line(Line line, Function<Label, String> name) {
		return switch (line) {
			case Ctl.Bind l -> name.apply(l.l()) + ":";
			case Ctl.Jump j -> "{disp32} jmp " + name.apply(j.l());
			case Ctl.Jcc j -> "{disp32} j" + j.c().text() + " " + name.apply(j.l());
			case Ctl.Push p -> t("push", p.r());
			case Ctl.Pop p -> t("pop", p.r());
			case Ctl.Vzeroupper v -> "vzeroupper";
			case Ctl.Return r -> "ret";
			case Ctl.Arg a -> op(a.load());
			case Ctl.Ud2 u -> "ud2";
			case Ctl.Report r -> "{disp32} mov r11, qword ptr [rsp+" + r.disp() + "]\n\tmov dword ptr [r11], " + r.id();
			case Op o -> op(o);
		};
	}
	static String op(Op ins) {
		return switch (ins) {
			case Op.Mov64(var d, var s) -> t("mov", d, s);
			case Op.MovImm(var d, var v) -> t(v == (int) (long) v ? "mov" : "movabs", d, v);
			case Op.Store64(var d, var s) -> t("mov", d, s);
			case Op.Mov32(var d, var s) -> t("mov", d, s);
			case Op.Store32(var d, var s) -> t("mov", d, s);
			case Op.Lea(var d, var a) -> t("lea", d, a);
			case Op.Alu64(var a, var d, var s) -> t(a.name(), d, s);
			case Op.AluM64(var a, var d, var s) -> t(a.name(), d, s);
			case Op.Alu32(var a, var d, var s) -> t(a.name(), d, s);
			case Op.Imul(var d, var s) -> t("imul", d, s);
			case Op.ImulImm(var d, var s, var k) -> t("imul", d, s, k);
			case Op.ImulM(var d, var m) -> t("imul", d, m);
			case Op.Vzeroupper z -> "vzeroupper";
			case Op.Movsxd(var d, var s) -> t("movsxd", d, s);
			case Op.Movzx(var d, var m) -> t("movzx", d, m);
			case Op.Store8(var d, var s) -> t("mov", d, s);
			case Op.Store16(var d, var s) -> t("mov", d, s);
			case Op.BroadcastX(var d, var s) -> t("vbroadcastss", d, s);
			case Op.Test(var a, var b) -> t("test", a, b);
			case Op.Shift(var k, var d, var n) -> t(k.mnemonic, d, n);
			case Op.Bump(var d, var by) -> t(by > 0 ? "inc" : "dec", d);
			case Op.Not(var d) -> t("not", d);
			case Op.Neg(var d) -> t("neg", d);
			case Op.Cmov(var c, var d, var s) -> t("cmov" + c.text(), d, s);
			case Op.Cpuid c -> "cpuid";
			case Op.Xgetbv x -> "xgetbv";
			case Op.Arith(var v, var d, var a, var b) -> t(v.name(), d, a, b);
			case Op.Scalar(var v, var d, var a, var b) -> t(v.name(), d, a, b);
			case Op.Load(var d, var m) -> t("vmovups", d, m);
			case Op.Store(var m, var s) -> t("vmovups", m, s);
			case Op.LoadDq(var d, var m) -> t("vmovdqu", d, m);
			case Op.StoreDq(var m, var s) -> t("vmovdqu", m, s);
			case Op.BroadcastI(var d, var s) -> t("vpbroadcastd", d, s);
			case Op.ExtractI128(var d, var s, var h) -> t("vextracti128", d, s, h);
			case Op.MovdIn(var d, var s) -> t("vmovd", d, s);
			case Op.MovdOut(var d, var s) -> t("vmovd", d, s);
			case Op.Pextrd(var d, var s, var l) -> t("vpextrd", d, s, l);
			case Op.Broadcast(var d, var m) -> t("vbroadcastss", d, m);
			case Op.LoadSs(var d, var m) -> t("vmovss", d, m);
			case Op.StoreSs(var m, var s) -> t("vmovss", m, s);
			case Op.Extract128(var d, var s, var half) -> t("vextractf128", d, s, half);
			case Op.Widen(var w, var d, var s) -> t(w.name(), d, s);
			case Op.WidenLoad(var w, var d, var m) -> t(w.name(), d, m instanceof VMem<?> ? operand(m, false) : m); // less wide than the register beside it
			case Op.Spread(var d, var m) -> t(m.bytes() == 1 ? "vpbroadcastb" : "vpbroadcastw", d, m);
			case Op.SpreadX(var size, var d, var s) -> t(size == 1 ? "vpbroadcastb" : "vpbroadcastw", d, s);
			case Op.ShiftV(var k, var d, var s, var n) -> t(k.name(), d, s, n);
			case Op.Shufd(var d, var s, var order) -> t("vpshufd", d, s, order);
			case Op.Perm128(var d, var a, var b, var pick) -> t("vperm2i128", d, a, b, pick);
			case Op.MovqIn(var d, var s) -> t("vmovq", d, s);
			case Op.MovqOut(var d, var s) -> t("vmovq", d, s);
			case Op.MovqLoad(var d, var m) -> t("vmovq", d, m);
			case Op.MovqStore(var m, var s) -> t("vmovq", m, s);
			case Op.MovqCopy(var d, var s) -> t("vmovq", d, s);
			case Op.Group g -> t(op((Op) g.setter()) + " ..");
		};
	}
	static String t(String m, Object... ops) {
		var s = new StringBuilder(m.toLowerCase());
		// the memory operand's width follows from the register beside it
		var wide = false;
		for (var x : ops) wide |= x instanceof Ymm;
		for (var i = 0; i < ops.length; i++) s.append(i == 0 ? " " : ", ").append(operand(ops[i], wide));
		return s.toString();
	}
	static String operand(Object o, boolean wide) {
		return switch (o) {
			case Reg r -> r.text();
			case Gpr64 r -> r.reg().text();
			case Imm i -> Integer.toString(i.v());
			case Addr a -> a.text();
			case Mem64 m -> "qword ptr " + m.addr().text();
			case Mem8 m -> "byte ptr " + m.addr().text();
			case Mem16 m -> "word ptr " + m.addr().text();
			case Mem32 m -> "dword ptr " + m.addr().text();
			case VMem<?> m -> (wide ? "ymmword ptr " : "xmmword ptr ") + m.addr().text();
			default -> o.toString();
		};
	}
}
