package luvasm;

enum Sh {
	LEFT("shl", 4), RIGHT("shr", 5), RIGHT_SIGNED("sar", 7);
	final String mnemonic;
	final int ext;
	Sh(String mnemonic, int ext) { this.mnemonic = mnemonic; this.ext = ext; }
}
