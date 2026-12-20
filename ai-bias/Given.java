package graded;

import java.lang.foreign.MemorySegment;
import static j2asm.Asm.*;
import static j2asm.Cond.*;
import static j2asm.R32.*;
import static j2asm.R64.*;
import j2asm.*;

/** What the call-from-Java tasks are given: functions that already exist, and an interface for one of them. */
public final class Given {
	private Given() {}
	/** a[0] + a[1] + ... + a[n-1] */
	public static final Fn<Call2<MemorySegment, Long, Long>> SUM = fn(in(i64), len(), retI64, (a, n) -> {
		var loop = new Label("loop"); var body = new Label("body"); var done = new Label("done");
		return code(
			block(xor(EAX, EAX), xor(R10D, R10D)).jmp(loop),
			block(loop).when(cmp(R10, n), AE, done).orElse(body),
			block(body, add(RAX, qword(a, R10)), inc(R10)).jmp(loop),
			block(done).ret()
		).given(a.has(n));
	});
	/** The dot product of two float buffers. */
	public static final Fn<Call3<MemorySegment, MemorySegment, Long, Float>> DOT = j2asm.Samples.dot();
	/** a[i], or a trap named outOfRange when i is not inside 0..n-1. */
	public static final Fn<Call3<MemorySegment, Long, Long, Long>> CHECKED = j2asm.Samples.checkedGet();
	/** The same as DOT, as an interface of your own. */
	public interface Dot { float of(MemorySegment a, MemorySegment b, long n); }
}
