package j2asm;

/** Unsigned bytes or 16-bit numbers made wider. They read a half or a quarter of what they write, so the memory operand is smaller than the register. */
enum Widening {
	VPMOVZXBW(0x30, 1, 2), VPMOVZXBD(0x31, 1, 4), VPMOVZXWD(0x33, 2, 4);
	final int opc, from, to;
	Widening(int opc, int from, int to) { this.opc = opc; this.from = from; this.to = to; }
	/** How many bytes the form with a ymm (wide) or an xmm destination reads. */
	int bytes(boolean wide) { return (wide ? 32 : 16) * from / to; }
}
