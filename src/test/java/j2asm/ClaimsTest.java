package j2asm;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Every fact the verifier believes at a block entry, after an instruction or on a branch edge, is true when the function runs; see Claims. */
class ClaimsTest {
	@Test void whatTheVerifierClaimsIsTrue() { claims(false); }
	@Test void alsoWithFiveOrSixParameters() { claims(true); }
	static void claims(boolean many) {
		assertEquals(0, Claims.run(many), "the verifier claimed something false: see the HOLE lines above");
		assertEquals(0, Claims.leaksSeen, "a pointer (or half of one) sits in a register or vector that the verifier calls a plain number: " + Claims.leakKinds);
		assertTrue(Claims.chance <= 3 + Long.getLong("j2asm.claims", 10000) / 2000, () -> Claims.chance + " functions with a number that looks like an address and does not move with the buffers: too many for chance, so this test misses something");
	}
}
