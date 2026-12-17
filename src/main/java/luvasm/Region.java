package luvasm;

/** The buffer behind pointer parameter number param (from 0). Its length is in the contract, not here. */
record Region(int param, int elem, boolean writable) {
	@Override public String toString() { return "argument " + (param + 1); }
}
