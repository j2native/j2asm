package j2asm;

import java.lang.foreign.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static j2asm.Asm.*;
import static j2asm.R32.*;
import static j2asm.R64.*;
import static j2asm.RulesTest.refused;
import static j2asm.TwoNamesTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** Bodies that look at where their parameters lie, or that remember something from one build to the next: they do the same on both systems, or they are refused for the true reason. */
class BothSystemsTest {
	/** Two registers before the one of c is b on Windows. On Linux it is a, and once that was stored there without a word: both lie in the same registers on both systems. */
	@Test void aFloatFoundByWhereAnotherOneLies() {
		Fn<Call4<Float, Float, MemorySegment, Float, Void>> f = fn(float32(), float32(), out(f32), float32(), retVoid, (a, b, p, c) -> code(block(vmovss(dword(p, 0), Xmm.values()[c.ordinal() - 2])).ret()).given(p.has(1)));
		refused("reads xmm1, and on Windows argument 2 is in it; on Linux the body names xmm0 here", f); refused("reads xmm0, and on Linux argument 1 is in it; on Windows the body names xmm1 here", f);
		try (var arena = Arena.ofConfined()) { var m = arena.allocate(4, 4); for (var abi : Abi.values()) assertThrows(AsmFault.class, () -> Managed.link(f, 1000, abi).call(1f, 2f, m, 4f)); }
	}
	/** Once this was 2c on Windows and 2b on Linux. */
	@Test void aFloatChosenByWhereANumberLies() {
		refused("reads xmm2, and on Windows argument 3 is in it; on Linux the body names xmm1 here, and that argument is in xmm2",
			fn(float32(), float32(), float32(), int64(), retF32, (a, b, c, n) -> { var t = n.reg() == RDI ? b : c; return code(block(vaddss(Xmm.XMM0, t, t)).ret()); }));
	}
	/** Once the first link added the elements 0 and 1, and the next one two others. */
	@Test void aCounterOutsideTheLambda() {
		var next = new int[1];
		Fn<Call1<MemorySegment, Long>> f = fn(in(i64), retI64, p -> code(block(mov(RAX, qword(p, next[0]++)), add(RAX, qword(p, next[0]++))).ret()).given(p.has(64)));
		refused("the body came out different: in block 'b' it has 'mov rax, qword ptr [r", f); refused("nothing outside the lambda may change between two builds, as a counter or an iterator does", f);
		assertThrows(AsmError.class, () -> Managed.link(f)); try (var jit = new Jit()) { assertThrows(AsmError.class, () -> jit.link(f)); }
		var table = new long[] { 5, 6 }; gives(19, fn(int64(), int64(), retI64, (a, b) -> code(block(mov(RAX, table[0]), mov(R10, table[1]), add(RAX, R10), add(RAX, a), add(RAX, b)).ret())), 1, 7); // what is only read may lie there
	}
	/** b is not needed any more when u is written. On Linux t and u are both rcx, one after the other, and neither is lost. */
	@Test void twoValuesOneAfterTheOther() {
		gives(19, fn(int64(), int64(), retI64, (a, b) -> { R64 t = free(a, b), u = free(a); return code(block(mov(t, 5L), mov(RAX, b), add(RAX, t), mov(u, 6L), add(RAX, u), add(RAX, a)).ret()); }), 1, 7);
	}
	/** It knows the registers of the two systems only. */
	static R32 low(Num n) { return switch (n.reg()) { case RCX -> ECX; case RDX -> EDX; case R8 -> R8D; case R9 -> R9D; case RDI -> EDI; case RSI -> ESI; default -> EAX; }; }
	@Test void theLowHalfOfAnArgument() {
		gives(7, fn(int64(), int64(), retI64, (a, b) -> code(block(mov(EAX, R32.values()[b.reg().code()])).ret())), 1, 7);
		gives(7, fn(int64(), int64(), retI64, (a, b) -> code(block(mov(EAX, low(b))).ret())), 1, 7);
	}
	/** The helper is right for the two systems and says eax where the parameters are in other registers. To read that is enough. To write it is not: it could as well be a register taken by mistake, as in the next test. */
	@Test void anArgumentCutToItsLowHalf() {
		gives(7, fn(int64(), int64(), retI64, (a, b) -> code(block(mov(R32.values()[b.reg().code()], R32.values()[b.reg().code()]), mov(RAX, b)).ret())), 1, 0x5_0000_0007L);
		refused("If a helper gave you rdx for the argument itself, to read or to write, it has to answer right for every register", fn(int64(), int64(), retI64, (a, b) -> code(block(mov(low(b), low(b)), mov(RAX, b)).ret())));
	}
	/** d was forgotten, and the first free register is the one of d on both systems. */
	@Test void theLastArgumentForgotten() {
		refused("reads argument 4, but on Windows that lives in r9", fn(int64(), int64(), int64(), int64(), retI64, (a, b, c, d) -> { var t = free(a, b, c); return code(block(mov(t, 5L), mov(RAX, d), add(RAX, t)).ret()); }));
	}
	/** An iterator outside the lambda gives out these registers, one at each build. The build for the same system once more shows it, whatever the others get. */
	static void givenOut(R64... registers) {
		for (var abi : Abi.values()) for (var managed : List.of(false, true)) {
			var pool = List.of(registers).iterator();
			Fn<Call2<Long, Long, Long>> f = fn(int64(), int64(), retI64, (a, b) -> { var t = pool.next(); return code(block(mov(t, 5L), mov(RAX, b)).ret()).saving(RSI, RBP); });
			var e = assertThrows(AsmError.class, () -> { if (managed) Managed.link(f, 1000, abi); else asm(f, abi); });
			assertTrue(e.getMessage().contains("and 'mov rsi, 5' when it was built once more"), e.getMessage());
		}
	}
	/** Once this gave 5 on Windows, where rdx and rsi were taken for the two places of b, and b on Linux. */
	@Test void registersGivenOutByAnIterator() { givenOut(RDX, RSI, R10, R11); }
	/** The same with the register that b has in the third build. */
	@Test void andTheThirdBuildAgrees() { givenOut(RDX, RSI, RBP, R11); }
	/** r9 is free on Windows and r8 on Linux, so the first one is right on both. But Abi.host() names this machine in both builds, so on Linux the build for Windows has r8 as well. What to ask instead, the second one shows. */
	@Test void aRegisterChosenByTheSystem() {
		Fn<Call3<Long, Long, Long, Long>> asks = fn(int64(), int64(), int64(), retI64, (a, b, c) -> { var t = Abi.host() == Abi.WIN64 ? R9 : R8; return code(block(mov(t, 5L), mov(RAX, c), add(RAX, t)).ret()); });
		Fn<Call3<Long, Long, Long, Long>> looks = fn(int64(), int64(), int64(), retI64, (a, b, c) -> { var t = c.reg() == R8 ? R9 : R8; return code(block(mov(t, 5L), mov(RAX, c), add(RAX, t)).ret()); });
		accepted(looks); for (var abi : Abi.values()) assertEquals(105L, Managed.link(looks, 1000, abi).call(1L, 2L, 100L));
		try (var jit = new Jit()) {
			assertEquals(105L, jit.link(looks).call(1L, 2L, 100L));
			if (Abi.host() == Abi.WIN64) assertEquals(105L, jit.link(asks).call(1L, 2L, 100L)); else refused("If the body asks Abi.host()", asks);
		}
	}
}
