package luvasm.trial.nat;

import luvasm.*;

public final class Main {
	public static void main(String[] args) {
		// 1. assembled at build time, linked into the exe
		var n = 1027; // not a multiple of 8: the last three go one at a time
		var a = new float[n]; var b = new float[n];
		var want = 0f;
		for (var i = 0; i < n; i++) { a[i] = i % 7; b[i] = i % 5; want += a[i] * b[i]; }
		var na = Mem.floats(a);
		var nb = Mem.floats(b);
		var got = KernelsC.dot(na, nb, n);
		Win.free(na);
		Win.free(nb);
		System.out.println("linked dot = " + got + " expected " + want);

		// 2. assembled at run time, by luvasm itself compiled to native
		var code = Asm.asm(Kernels.scale(args.length > 0 ? Long.parseLong(args[0]) : 6), Abi.WIN64).bytes();
		System.out.println("run-time scale(7) = " + Mem.scale(code).invoke(7) + ", " + code.length + " bytes of code");
	}
}
