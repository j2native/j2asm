package j2asm;

import java.util.*;

/** Byte sink with the x86-64 prefix, ModRM and VEX rules. Instructions call into it; nobody else should. */
final class Emitter {
	byte[] buf = new byte[64];
	int n;
	record Fixup(int at, Label to) {}
	final List<Fixup> fixups = new ArrayList<>();
	final Map<Label, Integer> bound = new HashMap<>();

	int size() { return n; }
	byte[] bytes() { return Arrays.copyOf(buf, n); }

	Emitter b(int... bs) { for (var x : bs) { grow(1); buf[n++] = (byte) x; } return this; }
	Emitter i32(int v) { return b(v, v >> 8, v >> 16, v >> 24); }
	Emitter i64(long v) { return i32((int) v).i32((int) (v >> 32)); }
	void grow(int k) { if (n + k > buf.length) buf = Arrays.copyOf(buf, Math.max(buf.length * 2, n + k)); }

	void bind(Label l) {
		if (bound.putIfAbsent(l, n) != null) throw new AsmError("label bound twice: " + l);
	}
	/** rel32 to a label, patched at the end. */
	void rel32(Label l) { fixups.add(new Fixup(n, l)); i32(0); }
	void resolve() {
		for (var f : fixups) {
			var at = f.at();
			var l = f.to();
			var to = bound.get(l);
			if (to == null) throw new AsmError("label never bound: " + l);
			var rel = to - (at + 4);
			for (var k = 0; k < 4; k++) buf[at + k] = (byte) (rel >> (8 * k));
		}
	}

	// ---- legacy (REX) encoding ----
	/** [pfx] [REX] opcode modrm(reg-reg). reg goes in the ModRM.reg field, rm in ModRM.rm. */
	void rr(int pfx, boolean w, int[] opc, int reg, int rm) {
		if (pfx != 0) b(pfx);
		rex(w, reg >> 3, 0, rm >> 3);
		b(opc).b(0xC0 | (reg & 7) << 3 | (rm & 7));
	}
	/** [pfx] [REX] opcode modrm(mem). */
	void rm(int pfx, boolean w, int[] opc, int reg, Addr m) {
		if (pfx != 0) b(pfx);
		rex(w, reg >> 3, m.index() == null ? 0 : m.index().code() >> 3, m.base().code() >> 3);
		b(opc);
		modrm(reg, m);
	}
	/** mov byte ptr [mem], reg8. Without a REX prefix the numbers 4 to 7 would mean ah, ch, dh and bh, so spl, bpl, sil and dil always carry one. */
	void storeByte(int reg, Addr m) {
		if (reg < 4 || reg > 7) { rm(0, false, new int[] { 0x88 }, reg, m); return; }
		b(0x40 | (m.index() == null ? 0 : m.index().code() >> 3) << 1 | m.base().code() >> 3, 0x88);
		modrm(reg, m);
	}
	void rex(boolean w, int r, int x, int bb) {
		var v = (w ? 8 : 0) | r << 2 | x << 1 | bb;
		if (v != 0) b(0x40 | v);
	}
	/** ModRM + SIB + displacement for a memory operand; reg is the ModRM.reg field (a register or an opcode extension). */
	void modrm(int reg, Addr m) {
		var base = m.base().low();
		var needSib = m.index() != null || base == 4;
		var mod = m.disp() == 0 && base != 5 ? 0 : (byte) m.disp() == m.disp() ? 1 : 2;
		b(mod << 6 | (reg & 7) << 3 | (needSib ? 4 : base));
		if (needSib) {
			var ss = Integer.numberOfTrailingZeros(m.scale());
			var idx = m.index() == null ? 4 : m.index().low();
			b(ss << 6 | idx << 3 | base);
		}
		if (mod == 1) b(m.disp()); else if (mod == 2) i32(m.disp());
	}

	// ---- VEX encoding (AVX, AVX2, FMA) ----
	/** pp: 0 none, 1 = 66, 2 = F3, 3 = F2. map: 1 = 0F, 2 = 0F38, 3 = 0F3A. */
	void vexRR(int pp, int map, boolean w, boolean l256, int opc, int reg, int vvvv, int rm) {
		vexPrefix(pp, map, w, l256, reg >> 3, 0, rm >> 3, vvvv);
		b(opc, 0xC0 | (reg & 7) << 3 | (rm & 7));
	}
	void vexRM(int pp, int map, boolean w, boolean l256, int opc, int reg, int vvvv, Addr m) {
		vexPrefix(pp, map, w, l256, reg >> 3, m.index() == null ? 0 : m.index().code() >> 3, m.base().code() >> 3, vvvv);
		b(opc);
		modrm(reg, m);
	}
	void vexPrefix(int pp, int map, boolean w, boolean l256, int r, int x, int bb, int vvvv) {
		var l = l256 ? 4 : 0;
		if (map == 1 && !w && x == 0 && bb == 0) {
			b(0xC5, (r ^ 1) << 7 | (~vvvv & 15) << 3 | l | pp);
		} else {
			b(0xC4, (r ^ 1) << 7 | (x ^ 1) << 6 | (bb ^ 1) << 5 | map, (w ? 0x80 : 0) | (~vvvv & 15) << 3 | l | pp);
		}
	}
}
