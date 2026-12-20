package j2asm;

/** Vector shifts by a constant, each lane by itself. */
enum VShift {
	VPSRLW(0x71, 2, 16), VPSRAW(0x71, 4, 16), VPSLLW(0x71, 6, 16), VPSRLD(0x72, 2, 32), VPSRAD(0x72, 4, 32), VPSLLD(0x72, 6, 32);
	final int opc, ext, bits;
	VShift(int opc, int ext, int bits) { this.opc = opc; this.ext = ext; this.bits = bits; }
}
