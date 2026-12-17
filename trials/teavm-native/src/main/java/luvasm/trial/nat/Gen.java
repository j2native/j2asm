package luvasm.trial.nat;

import java.nio.file.*;
import luvasm.*;

/**
 * Build time, on the normal JVM: the assembler file, its C header and the names to bind, all from the declarations in Kernels.
 * jextract-teavm makes the Java binding from them. The header is not called kernels.h: on Windows that is also TeaVM's own Kernels.h.
 */
public final class Gen {
	public static void main(String[] args) throws Exception {
		var dir = Files.createDirectories(Path.of(args[0]));
		var out = new NativeFiles(Abi.WIN64).function("luvasm_dot", "dot", Kernels.dot()).pointerType("luvasm_scale", "Scale", Kernels.scale(1));
		Files.writeString(dir.resolve("kernels.s"), out.asm());
		Files.writeString(dir.resolve("luvasm-kernels.h"), out.header());
		Files.writeString(dir.resolve("kernels.symbols"), out.symbols());
	}
}
