package j2asm;

import java.lang.foreign.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import j2asm.os.linux.Mman;
import j2asm.os.win.Kernel32;
import static java.lang.foreign.ValueLayout.*;
import static j2asm.Asm.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * What the verifier is told about each instruction (which registers it reads, how much of them, what it writes, how many bytes of memory it reaches) compared with
 * what the processor does. Every form runs natively; then one part of its input is changed and whatever changes in the result must have been declared, to the
 * verifier itself and to the rule about the two names of a register.
 */
class ProcessorTest {
	final Random rnd = new Random(11);
	final int count = Forms.all(new Addr(R64.RCX, null, 1, 0, null)).size();
	static String name(Op op) { var t = Print.line(op); return t.substring(0, t.indexOf(' ')) + (op.writes().stream().anyMatch(r -> r instanceof Ymm) || t.contains("ymm") ? " 256" : ""); }
	/** Plain random bytes, or the ones at which saturation and signs turn over. */
	void fill(MemorySegment s, long from, long bytes) {
		var edges = new int[] { 0, 1, 0x7F, 0x80, 0xFF }; var plain = rnd.nextBoolean();
		for (var i = from; i < from + bytes; i++) s.set(JAVA_BYTE, i, (byte) (plain || rnd.nextInt(3) == 0 ? rnd.nextInt() : edges[rnd.nextInt(5)]));
	}
	record Run(byte[] registers, byte[] memory) {}
	Run run(Call3<MemorySegment, MemorySegment, MemorySegment, Void> f, MemorySegment in, MemorySegment mem, Arena arena) {
		var out = arena.allocate(Forms.BYTES, 32); var m = arena.allocate(32, 32).copyFrom(mem);
		f.call(in, out, m);
		return new Run(out.toArray(JAVA_BYTE), m.toArray(JAVA_BYTE));
	}
	/** Where in the result the two runs differ, leaving out registers [from, to), which only still hold what was changed in the input. */
	static BitSet differs(Run a, Run b, int from, int to) {
		var d = new BitSet();
		for (var i = 0; i < Forms.BYTES; i++) if ((i < from || i >= to) && a.registers[i] != b.registers[i]) d.set(i);
		for (var i = 0; i < 32; i++) if (a.memory[i] != b.memory[i]) d.set(Forms.BYTES + i);
		return d;
	}
	@Test void whatItReadsAndWrites() {
		var declared = new TreeSet<String>(); var seen = new TreeSet<String>();
		try (var jit = new Jit()) {
			for (var k = 0; k < count; k++) try (var arena = Arena.ofConfined()) {
				var op = Forms.all(new Addr(R64.RCX, null, 1, 0, null)).get(k); var text = Print.line(op); var name = name(op);
				var f = jit.link(Forms.function(k, 32)); var managed = Managed.link(Forms.function(k, 32));
				var written = new HashSet<Integer>(); for (var r : op.writes()) written.add(r instanceof Xmm || r instanceof Ymm ? 32 * r.code() : 128 + 8 * List.of(Forms.GENERAL).indexOf(R64.values()[r.code()]));
				var rules = Names.of(Forms.function(k, 32), null, null); assertEquals(2, rules.size(), text); // what the rule about names is told, for each system; the instruction is the eighth of its function
				for (var n : rules) {
					var u = n.uses.getFirst().get(7); assertEquals(op.getClass(), u.op().getClass());
					for (var r : op.writes()) assertTrue((u.writes() & Names.bit(r)) != 0, () -> "the rule about names misses that " + r.text() + " is written: " + text);
					if (op.memory() != null && !(op instanceof Op.Lea)) assertTrue((u.readsParams() & Names.bit(n.regs.get(2))) != 0, () -> "the rule about names misses the register of the address: " + text);
				}
				List<Reg> whole = op.readsWhole(), low = op.readsLow(); var upper = op.upperFrom();
				for (var r : whole) declared.add(name + " whole"); for (var r : low) declared.add(name + " low"); for (var r : op.valueSources()) declared.add(name + " general");
				for (var trial = 0; trial < 12; trial++) {
					var in = arena.allocate(Forms.BYTES, 32); var mem = arena.allocate(32, 32); fill(in, 0, Forms.BYTES); fill(mem, 0, 32);
					var base = run(f, in, mem, arena);
					if (!(op instanceof Op.Arith i && !i.op().integer()) && !(op instanceof Op.Scalar)) { // floats: the two may choose different NaNs
						var m = run(managed, in, mem, arena);
						assertArrayEquals(base.registers, m.registers, () -> "managed mode differs from the processor: " + text); assertArrayEquals(base.memory, m.memory, text);
					}
					for (var at = 0; at < Forms.BYTES; at += at < 128 ? 32 : 8) if (!written.contains(at)) assertEquals(-1, Arrays.mismatch(Arrays.copyOfRange(base.registers, at, at + 8), in.asSlice(at, 8).toArray(JAVA_BYTE)), () -> "writes a register it does not declare: " + text);
					for (var r = 0; r < 4; r++) for (var part = 0; part < 2; part++) { // the lowest lane of vector register r, then the lanes above it
						var other = arena.allocate(Forms.BYTES, 32).copyFrom(in); fill(other, 32 * r + 4 * part, part == 0 ? 4 : 28);
						var diff = written.contains(32 * r) ? differs(base, run(f, other, mem, arena), 0, 0) : differs(base, run(f, other, mem, arena), 32 * r, 32 * r + 32);
						if (diff.isEmpty()) continue;
						for (var n : rules) { var v = Xmm.values()[r]; assertTrue((n.uses.getFirst().get(7).reads() & Names.bit(v)) != 0, () -> "the rule about names misses that " + v.text() + " is read: " + text); }
						var reg = r; var isWhole = whole.stream().anyMatch(x -> x.code() == reg); var isLow = low.stream().anyMatch(x -> x.code() == reg);
						if (part == 0) { assertTrue(isWhole || isLow, () -> text + " reads the lowest lane of register " + reg + ", which it does not declare"); seen.add(name + (isLow ? " low" : " whole")); continue; }
						if (isWhole) { seen.add(name + " whole"); continue; }
						assertTrue(upper != null && upper.code() == reg, () -> text + " reads lanes above the lowest of register " + reg + ", which it does not declare");
						var d = op.writes().getFirst().code();
						assertTrue(diff.stream().allMatch(i -> i >= 32 * d + 4 && i < 32 * d + 32), () -> text + ": the upper lanes of register " + reg + " reach more than the upper lanes of the result");
					}
					for (var g = 0; g < 3; g++) {
						var at = 128 + 8 * g; var reg = Forms.GENERAL[g];
						var other = arena.allocate(Forms.BYTES, 32).copyFrom(in); other.set(JAVA_LONG, at, rnd.nextLong());
						var diff = written.contains(at) ? differs(base, run(f, other, mem, arena), 0, 0) : differs(base, run(f, other, mem, arena), at, at + 8);
						if (!diff.isEmpty()) for (var n : rules) assertTrue((n.uses.getFirst().get(7).reads() & Names.bit(reg)) != 0, () -> "the rule about names misses that " + reg.text() + " is read: " + text);
						diff.clear(Forms.BYTES, Forms.BYTES + 32); // what goes to memory is checked at the store itself
						if (diff.isEmpty()) continue;
						assertTrue(op.valueSources().contains(reg), () -> text + " computes its result from " + reg.text() + ", which it does not declare");
						seen.add(name + " general");
					}
				}
			}
		}
		declared.removeAll(seen);
		assertEquals(Set.of(), declared, "declared as read, and never had any influence");
	}
	/** A page that may not be touched on either side of one that may. */
	static MemorySegment island(long page) {
		if (Jit.win) {
			var p = Kernel32.VirtualAlloc(MemorySegment.NULL, 3 * page, Kernel32.MEM_COMMIT() | Kernel32.MEM_RESERVE(), Kernel32.PAGE_READWRITE()).reinterpret(3 * page);
			try (var arena = Arena.ofConfined()) { for (var k : new long[] { 0, 2 }) assertNotEquals(0, Kernel32.VirtualProtect(p.asSlice(k * page, page), page, 1, arena.allocate(Kernel32.C_LONG))); }
			return p.asSlice(page, page);
		}
		var p = Mman.mmap(MemorySegment.NULL, 3 * page, Mman.PROT_READ() | Mman.PROT_WRITE(), Mman.MAP_PRIVATE() | Mman.MAP_ANONYMOUS(), -1, 0).reinterpret(3 * page);
		for (var k : new long[] { 0, 2 }) assertEquals(0, Mman.mprotect(p.asSlice(k * page, page), page, 0));
		return p.asSlice(page, page);
	}
	static boolean accepted(int k, long bytes) { try { asm(Forms.function(k, bytes)); return true; } catch (AsmError e) { assertTrue(e.getMessage().contains("may run past the end"), e.getMessage()); return false; } }
	/**
	 * The width of each access. The verifier asks for w bytes: with exactly w, between two forbidden pages, the instruction must not fault, and the last of them must
	 * matter (a load changes its result, a store writes it). So w is neither too small, which would be a hole, nor the width of the register where less is read.
	 */
	@Test void howManyBytesItReaches() {
		var page = 1 << 14; var island = island(page); var loose = new TreeSet<String>(); var tight = new TreeSet<String>(); var forms = 0;
		try (var jit = new Jit()) {
			for (var k = 0; k < count; k++) try (var arena = Arena.ofConfined()) {
				var op = Forms.all(new Addr(R64.RCX, null, 1, 0, null)).get(k); var text = Print.line(op);
				if (op.memory() == null || op instanceof Op.Lea) continue;
				forms++;
				var w = 1; while (!accepted(k, w)) w *= 2;
				if (w > 1) assertFalse(accepted(k, w - 1), text);
				var f = jit.link(Forms.function(k, w)); var in = arena.allocate(Forms.BYTES, 32);
				for (var trial = 0; trial < 12; trial++) {
					fill(in, 0, Forms.BYTES); var mem = arena.allocate(w); fill(mem, 0, w);
					byte[][] results = new byte[3][];
					for (var where = 0; where < 3; where++) { // at the end of the page, at its start, and at its end with another last byte
						var m = island.asSlice(where == 1 ? 0 : page - w, w).copyFrom(mem); var last = m.get(JAVA_BYTE, w - 1);
						if (where == 2) m.set(JAVA_BYTE, w - 1, last = (byte) ~last);
						var out = arena.allocate(Forms.BYTES, 32); f.call(in, out, m);
						results[where] = out.toArray(JAVA_BYTE);
						if (m.get(JAVA_BYTE, w - 1) != last) tight.add(name(op));
					}
					assertArrayEquals(results[0], results[1], text);
					if (!Arrays.equals(results[0], results[2])) tight.add(name(op));
				}
				loose.add(name(op));
			}
		}
		loose.removeAll(tight);
		loose.removeIf(n -> n.startsWith("vpunpckl")); // these use the low half of each 16 bytes, and the processor's manual still counts all 16 as read
		loose.remove("cmp"); // its result is in the flags
		assertEquals(Set.of(), loose, "asks for more bytes than the instruction uses");
		System.out.println(count + " forms, " + forms + " of them with a memory operand, each as wide as the verifier says");
	}
}
