package luvasm;

/** base + index*scale + disp, and the declared buffer it claims to lie in (null: built through Raw, nobody checks it). */
record Addr(R64 base, R64 index, int scale, int disp, Region region) {
	Addr { if (index == R64.RSP) throw new AsmError("rsp cannot be an index"); }
	String text() {
		var s = new StringBuilder("[").append(base.text());
		if (index != null) s.append('+').append(index.text()).append('*').append(scale);
		if (disp != 0) s.append(disp < 0 ? "-" : "+").append(Math.abs((long) disp));
		return s.append(']').toString();
	}
}
