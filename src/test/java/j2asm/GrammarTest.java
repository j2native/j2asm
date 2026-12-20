package j2asm;

import java.net.URI;
import java.util.List;
import javax.tools.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Wrong assembly must not compile. Each snippet is given to javac from outside the package; the good ones prove the harness itself works. */
class GrammarTest {
	static boolean compiles(String expr) {
		var src = "import j2asm.*; import j2asm.El.*; import static j2asm.Asm.*; import static j2asm.Cond.*; import static j2asm.R64.*; import static j2asm.R32.*; import static j2asm.Ymm.*; import static j2asm.Xmm.*; import static j2asm.Reg8.*; import static j2asm.Reg16.*; import java.lang.foreign.MemorySegment;\n"
			+ "class T { static Label l = new Label(); Ro<F32> a; Ro<F32> b; Rw<F32> w; Rw<I64> q; Rw<I8> b8; Ro<I8> r8; Rw<I16> b16; Num n; MemorySegment seg; Call3<MemorySegment, MemorySegment, Long, Float> dot; Object o = " + expr + "; }";
		var file = new SimpleJavaFileObject(URI.create("string:///T.java"), JavaFileObject.Kind.SOURCE) {
			@Override public CharSequence getCharContent(boolean b) { return src; }
		};
		var opts = List.of("-proc:none", "-d", System.getProperty("java.io.tmpdir"), "-cp", "target/classes");
		return ToolProvider.getSystemJavaCompiler().getTask(null, null, new DiagnosticCollector<>(), opts, null, List.of(file)).call();
	}
	@Test void good() {
		for (var s : List.of(
			"mov(RAX, RCX)", "mov(RAX, n)", "mov(RAX, qword(q, 1))", "mov(qword(q, RAX), 5)", "mov(RAX, Raw.qword(RCX, 8))",
			"vmovups(YMM0, ymmword(a, RAX, 8))", "vmovups(ymmword(w, RAX), YMM0)", "vaddps(XMM0, XMM1, XMM2)", "mov(EAX, dword(a.in(R10), RAX))",
			"block(add(a, 128), mov(R10, a)).ret()", "block(l, add(RAX, n)).when(dec(n), NE, l).orElse(l)", "block(l).when(cmp(RAX, n), B, l).orElse(l)",
			"block(on(cmp(RAX, RCX), cmov(G, RAX, RCX), mov(RDX, RAX), cmov(B, RDX, RCX))).ret()", "block(l).whenFlags(E, l).orElse(l)",
			"fn(in(f32), len(), retF32, (p, k) -> code(block(vmovss(XMM0, dword(p, 0))).ret()).given(p.has(k), k.atLeast(1)))",
			"movzx(EAX, byte_(b8, RAX, 3))", "movzx(R11D, word(b16, n))", "mov(byte_(b8, 1), AL)", "mov(word(b16, RAX), R10W)", "mov(byte_(b8, 1), 255)", "mov(RAX, qword(b8, RAX))", "movzx(EAX, word(r8, 5))", "mov(dword(b16, 0), EAX)", "vmovdqu(YMM0, ymmword(r8, RAX))",
			"vpmaddwd(YMM0, YMM1, ymmword(b16, RAX))", "vpackuswb(XMM0, XMM1, XMM2)", "vpmovzxbw(YMM0, xmmword(r8, RAX))", "vpmovzxbw(XMM0, qword(r8, RAX))", "vpmovzxbd(YMM0, qword(r8, n))", "vpmovzxwd(YMM0, XMM1)", "vpsrad(YMM0, YMM1, 8)", "vperm2i128(YMM0, YMM1, YMM2, 0x31)", "vpshufd(XMM0, xmmword(b16, 0), 0x55)", "vpbroadcastb(YMM0, byte_(r8, 0))", "vpbroadcastw(XMM0, word(b16, 0))", "vmovq(XMM0, RAX)", "vmovq(XMM0, n)", "vmovq(qword(b8, 0), XMM0)", "vmovq(RAX, XMM0)",
			"fn(int64(), int64(), int64(), int64(), int64(), out(i64), retI64, (a, b, c, d, e, f) -> code(block(mov(RAX, qword(f, e))).ret()))",
			"dot.call(seg, seg, 64L)")) assertTrue(compiles(s), s);
	}
	@Test void bad() {
		for (var s : List.of(
			// operands
			"mov(RAX, ECX)", "mov(qword(q, 0), qword(q, 1))", "mov(5, RAX)", "vaddps(YMM0, XMM1, YMM2)", "vaddps(YMM0, ymmword(a, 0), YMM1)", "vaddps(YMM0, YMM1, xmmword(a, 0))", "push(RAX)",
			"add(RAX, 1L << 40)",                                         // an immediate the encoding cannot hold
			// memory only over a declared pointer, of its element size, in its direction
			"mov(RAX, qword(RCX, 8))", "mov(EAX, dword(n, 0))", "mov(RAX, qword(a, 0))", "mov(dword(a, 0), EAX)", "vmovups(ymmword(a, RAX), YMM0)",
			"vmovups(YMM0, ymmword(a, b))", "vmovups(YMM0, ymmword(a, EAX))", "a.has(b)",
			"mov(EAX, byte_(b8, 0))", "mov(AL, byte_(b8, 0))", "mov(byte_(b8, 0), EAX)", "mov(byte_(b8, 0), AX)", "mov(word(b16, 0), AL)", "mov(byte_(r8, 0), AL)", "byte_(b16, 0)", "byte_(a, 0)", "word(a, 0)", "word(q, 0)", "movzx(RAX, byte_(b8, 0))", "movzx(EAX, dword(a, 0))", "add(RAX, byte_(b8, 0))",
			// bytes and 16-bit numbers in vectors
			"vpaddw(YMM0, XMM1, YMM2)", "vpackuswb(YMM0, YMM1, xmmword(b8, 0))", "vpmovzxbw(YMM0, ymmword(r8, 0))", "vpmovzxbw(YMM0, YMM1)", "vpmovzxbw(XMM0, xmmword(r8, 0))", "vpmovzxbd(YMM0, xmmword(r8, 0))", "vpmovzxbd(XMM0, qword(r8, 0))", "vpsrlw(YMM0, ymmword(r8, 0), 3)", "vpsrlw(YMM0, YMM1, YMM2)", "vperm2i128(XMM0, XMM1, XMM2, 1)", "vpbroadcastb(YMM0, word(b16, 0))", "vpbroadcastb(YMM0, AL)", "vmovq(YMM0, RAX)", "vmovq(qword(r8, 0), XMM0)",
			"vmovq(XMM0, a)", "vmovq(XMM0, b8)", // a pointer parameter
			// flags
			"block(l, dec(RCX)).when(NE, l)", "block(l).when(dec(RCX), A, l)", "block(l).when(mov(RAX, RCX), E, l)", "block(l).when(shl(RAX, 3), E, l)",
			"block(cmp(RAX, RCX), cmov(G, RAX, RCX))", "on(cmp(RAX, RCX), add(RAX, 1), cmov(G, RAX, RCX))",
			// shape
			"code(block(mov(RAX, 1L)))", "code(block().when(cmp(RAX, 0), E, l))", "block(block().ret())",
			// the back doors
			"new Ro<F32>(RCX)", "new Block(null, null)", "new Op.Shift(null, RAX, 200)", "new Addr(RCX, null, 1, 0, null)", "new Imm(3)", "new Operand.Read64(null)",
			// the call
			"fn(int64(), int64(), int64(), int64(), int64(), int64(), int64(), retI64, (a, b, c, d, e, f, g) -> code(block(mov(RAX, a)).ret()))", // seven
			"dot.call(seg, 64L, seg)", "dot.call(seg, seg)", "(Object) Integer.valueOf(dot.call(seg, seg, 64L))",
			"fn(in(f32), len(), retF32, (p, k) -> code(block(vmovss(dword(p, 0), XMM0)).ret()))"
		)) assertFalse(compiles(s), "should not compile: " + s);
	}
}
