package j2asm;

/** Three-operand VEX instructions. pp: 0 none, 1 = 66, 2 = F3, 3 = F2; map: 1 = 0F, 2 = 0F38. needs = what the 256-bit form needs. */
enum V {
	VADDPS(0, 1, 0x58, true, Feature.AVX), VMULPS(0, 1, 0x59, true, Feature.AVX), VSUBPS(0, 1, 0x5C, false, Feature.AVX), VXORPS(0, 1, 0x57, true, Feature.AVX),
	VHADDPS(3, 1, 0x7C, false, Feature.AVX), VPADDD(1, 1, 0xFE, true, Feature.AVX2), VFMADD231PS(1, 2, 0xB8, false, Feature.FMA),
	VADDSS(2, 1, 0x58, false, Feature.AVX), VMULSS(2, 1, 0x59, false, Feature.AVX), VFMADD231SS(1, 2, 0xB9, false, Feature.FMA),
	VSUBSS(2, 1, 0x5C, false, Feature.AVX), VMAXPS(0, 1, 0x5F, false, Feature.AVX), VMINPS(0, 1, 0x5D, false, Feature.AVX),
	VPXOR(1, 1, 0xEF, true, Feature.AVX2), VPSUBD(1, 1, 0xFA, false, Feature.AVX2), VPMULLD(1, 2, 0x40, true, Feature.AVX2), VPHADDD(1, 2, 0x02, false, Feature.AVX2),
	VPAND(0xDB, true), VPOR(0xEB, true), VPANDN(0xDF, false), VPMAXSD(1, 2, 0x3D, true, Feature.AVX2), VPMINSD(1, 2, 0x39, true, Feature.AVX2), VPMAXUB(0xDE, true), VPMINUB(0xDA, true),
	VPADDB(0xFC, true), VPSUBB(0xF8, false), VPAVGB(0xE0, true), VPSADBW(0xF6, true),
	VPADDW(0xFD, true), VPSUBW(0xF9, false), VPMULLW(0xD5, true), VPMADDWD(0xF5, true), VPMADDUBSW(1, 2, 0x04, false, Feature.AVX2),
	VPACKSSDW(0x6B, false), VPACKUSWB(0x67, false), VPUNPCKLBW(0x60, false), VPUNPCKHBW(0x68, false), VPUNPCKLWD(0x61, false), VPUNPCKHWD(0x69, false), VPUNPCKLDQ(0x62, false), VPUNPCKHDQ(0x6A, false),
	VPSHUFB(1, 2, 0x00, false, Feature.AVX2);
	final int pp, map, opc;
	final boolean commutes;
	final Feature needs;
	V(int pp, int map, int opc, boolean commutes, Feature needs) { this.pp = pp; this.map = map; this.opc = opc; this.commutes = commutes; this.needs = needs; }
	/** An integer instruction with prefix 66 in map 0F, as most are. */
	V(int opc, boolean commutes) { this(1, 1, opc, commutes, Feature.AVX2); }
	/** Integer lanes: the 128-bit form needs only AVX. */
	boolean integer() { return needs == Feature.AVX2; }
	/** d is also an input: d = d + a*b. */
	boolean accumulates() { return this == VFMADD231PS || this == VFMADD231SS; }
}
