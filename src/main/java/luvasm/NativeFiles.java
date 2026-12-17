package luvasm;

import java.util.*;

/**
 * What a native build needs, for a set of functions: one assembler file, its C header, and the list of names for a binding generator
 * (jextract-teavm's symbols format). All three come from the declarations, so nothing about the calls is typed twice.
 */
public final class NativeFiles {
	final Abi abi;
	final StringBuilder asm = new StringBuilder(), header = new StringBuilder("#pragma once\n"), symbols = new StringBuilder();
	public NativeFiles(Abi abi) { this.abi = abi; }
	/** A function to assemble now and link; javaName is what the generated binding calls it. */
	public NativeFiles function(String symbol, String javaName, Fn<?> f) {
		var c = Asm.asm(f, abi);
		asm.append(c.gas(symbol));
		header.append(c.prototype(symbol));
		symbols.append(symbol).append(' ').append(javaName).append('\n');
		return this;
	}
	/** Only the call type of a function, for code the program assembles while it runs. */
	public NativeFiles pointerType(String name, String javaName, Fn<?> f) {
		header.append(Asm.asm(f, abi).pointerType(name));
		symbols.append(name).append(' ').append(javaName).append('\n');
		return this;
	}
	public String asm() { return asm.toString(); }
	public String header() { return header.toString(); }
	public String symbols() { return symbols.toString(); }
}
