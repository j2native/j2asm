<p align="center"><img src="assets/logo.svg" alt="j2native" width="160"></p>

# j2asm

x86-64 machine code written as a typed Java list. The Java compiler checks the grammar, a verifier checks memory safety before a byte runs, and the result is called like any Java object. No compiler, assembler or native library is involved: Java writes the bytes itself.

Part of [j2native](https://github.com/j2native), beside [j2llvm](https://github.com/j2native/j2llvm).

A short guide for a person or an AI assistant is [j2asm_guide.md](j2asm_guide.md). It was measured: Claude Haiku, a small model, wrote all 30 tasks of [ai-bias](ai-bias) right on the first try in each of three runs with the guide, and 23 more tasks that had been kept back right in each of three runs, with nothing compiled in between. Without the guide the same model wrote 10 to 18 of the 30 right. A function that reverses a buffer cannot be written yet, so no task asks for it. Every answer is in [ai-bias](ai-bias).

```java
import static j2asm.Asm.*;
import static j2asm.Cond.*;
import static j2asm.R32.*;
import static j2asm.R64.*;

static final Jit jit = new Jit();

// a[i], or a trap when i is outside. One unsigned compare is the whole bounds check.
static final Call3<MemorySegment, Long, Long, Long> GET = jit.link(
    fn(in(i64), int64(), len(), retI64, (a, i, n) -> {
        var bad = new Label("outOfRange"); var ok = new Label("ok");
        return code(
            block().when(cmp(i, n), AE, bad).orElse(ok),
            block(ok, mov(RAX, qword(a, i))).ret(),
            block(bad).trap()
        ).given(a.has(n));
    }));

long x = GET.call(segment, 3L, 10L);
```


Instruction names are the x86 mnemonics in lower case; the AVX ones keep their `v` (`vmovss`, `vaddps`), and there is no `movss`. Constants in `add`, `sub`, `cmp` are Java ints: `add(RAX, 8)`, never `8L`. A loop tests before it reads, and `.jmp(label)` goes to a block. A conditional move reads the flags of the compare beside it:

```java
// the sum of a[0..n)
fn(in(i64), len(), retI64, (a, n) -> {
    var loop = new Label("loop"); var body = new Label("body"); var done = new Label("done");
    return code(
        block(xor(EAX, EAX), xor(R10D, R10D)).jmp(loop),
        block(loop).when(cmp(R10, n), AE, done).orElse(body),
        block(body, add(RAX, qword(a, R10)), inc(R10)).jmp(loop),
        block(done).ret()
    ).given(a.has(n));
});

// max(x, y)
fn(int64(), int64(), retI64, (x, y) -> code(block(mov(RAX, x), on(cmp(RAX, y), cmov(L, RAX, y))).ret()));
```

Needs JDK 25 and `--enable-native-access=ALL-UNNAMED`. Runs natively on Windows and Linux on x86-64, and in managed mode everywhere.

## Four grades of safety

Safety is not all or nothing here. The same function can run in any of these ways, and you choose:

1. **Managed.** Java carries out each instruction and checks every access. Slow, and a bad access is an exception.
2. **Native in the JVM.** The processor runs the instructions at full speed. What types cannot prove, the verifier proves before the first byte runs, and each call checks the buffers it was given.
3. **Native with `Raw`.** One address is taken out of the checks, by name, where you know better than the verifier.
4. **Native program.** Linked into an exe with no JVM at all. The proofs still hold, and the caller keeps the contract.

## What is checked, and when

**By javac, as you type.** Register widths cannot be mixed. Memory is reached only through a declared pointer, with its element size, and a buffer declared `in(..)` cannot be written. Every block has exactly one exit, and a branch names both targets. A branch carries the instruction that sets its flags, and `dec` followed by an unsigned condition does not compile, because `dec` leaves the carry flag stale. `push`, `pop` and the stack pointer are not offered; `saving(RBX)` makes the library emit matching ones.

**By the verifier, when the function is assembled.** Every register is written before it is read, on every path; a float parameter defines only the lowest lane of its vector register, so the lanes above count as unwritten until something writes the whole register (a load, a broadcast, a zeroing). A pointer register still holds that pointer. A register that holds a parameter has two names, the parameter's and its own (`rdx`), and is read under the one it was last written by; since Windows and Linux put the parameters elsewhere, this is checked for both, wherever you are, as long as the body does not ask which system it is on. A body may look at the register of a parameter to choose one of its own, and that is checked for both as well; a body that comes out different in anything but its registers, or in those too when it is built for the same system again, is refused. Every access is inside its buffer, for every value the arguments can have. No pointer, and no number computed from one (a product, a shift, half of it, a copy through a vector register), is stored to memory, returned, or moved into a vector register, where it would no longer be followed. A pointer plus or minus a number stays a pointer, and the distance between two pointers of one buffer is a plain number. A pointer may still be compared, and the yes or no used or returned. By asking again and again, even inside one call, a function can work an address out, so this rule stops accidents, not a function written to find an address. Such a function still cannot reach outside its buffers. What it cannot prove it refuses, and it says what is missing:

```
loop: vaddps ymm0, ymm0, ymmword ptr [rcx+rax*4]: may run past the end of argument 1: needs rax + 8 <= argument 2; known: ...
```

**At each call.** The contract in `given(..)` is checked against the real segments: long enough, writable, count not negative. This costs a few nanoseconds.

**If it goes wrong anyway.** `.trap()` is an `AsmTrap` exception in Java, not a dead process. A function called after its `Jit` is closed throws. A function that needs AVX2 is not linked on a processor without it.

`Raw.qword(RCX, 8)` is the way out: nobody checks it, it says `Raw` in the source, and `asm(fn).raw()` counts them.

## What a call costs

A function that gives back its argument, called from Java: 14 ns through `link`, 11 ns through `linkCritical`. When the code is never freed (`Jit.forever()` in place of `new Jit()`) it is 8 to 9 ns and 6 to 7 ns. It makes no difference whether the linked object sits in a `static final` field or in an ordinary variable, or whether it is called through an interface of your own (unless that comes from another class loader, as in a source file started with `java File.java`: then the JDK's slower proxy stands in); in the version before, a variable cost 20 to 30 ns. For comparison, a bare `static final` method handle of the JDK to the same code, with nothing checked, costs 6 ns as a critical call, and a Java method that the JVM compiles in place 0.6 ns.

The middle one of nine rounds, taken twice, JDK 25 on Windows, on a processor that was held at 2.0 of its 3.2 GHz, so take the relations rather than the numbers. The 5 ns between `new Jit()` and `Jit.forever()` pay for `close()`: the JVM counts who is inside, so that running code is never freed. Linking makes a small class for each function and takes 0.3 to 0.4 ms (0.12 before), so link once and keep the object.

## Managed mode

`Managed.link(fn)` runs the same function without any native code. Java carries out each instruction, and a pointer always belongs to the buffer it came from, so anything that would crash a process is an `AsmFault` naming the instruction. It is slow. Use it to see what a refused function does, to try code that uses `Raw`, or through `jit.linkAnywhere(fn)`, which falls back to it where the processor cannot run the code.

## Native programs

`NativeFiles` writes the assembler source, the C header and the list of names for a binding generator, all from the declarations. `trials/teavm-native` links them into an exe made by TeaVM's C backend, and also assembles a function at run time inside that exe. There a caller must keep the contract itself, and `.trap()` stops the program.

## Related work

The ideas are not new. Typed Assembly Language (Morrisett and others) gave assembly types that guarantee memory safety; the Linux eBPF verifier showed how to follow every path and track the bounds of every register; GraalVM's managed mode for C gave each pointer its allocation. [ffmasm](https://github.com/YaSuenag/ffmasm) assembled from Java through FFM before this did, and also supports ARM64. Making a class at run time that holds the function as a constant, which is why a call costs the same from a variable, is what [JPassport](https://github.com/boulder-on/JPassport) does for C libraries.

## Not there yet

- Functions with more than six parameters, stack memory, and calls from assembly to other functions.
- Loops that move a pointer instead of an index: the verifier follows `add(p, 16)`, but not a pointer that changes round a loop.
- An index worked out from two others, such as `n - 1 - i` for a reversal: the verifier knows only facts of the shape x + c <= y between two values, and `i + j = n - 1` needs facts about a sum of two values, which it does not keep.
- Vector registers 6 to 15 on Windows: the caller wants them back as they were, and nothing saves them yet.
- Vector instructions beyond the ones listed in `j2asm_guide.md`, such as `vpmovsxwd` (signed numbers made wider), `vpmulhw`, `vpaddusb`, `vpcmpeqb`, `vinserti128`; `movsx`; AVX-512, ARM processors, macOS.
- An end: nothing proves that a loop stops. Native code that never returns cannot be interrupted from Java, and under `linkCritical` it also holds up the garbage collector. `Managed` stops after a number of instructions.
- The wrong result: the verifier proves that code stays inside its buffers, not that it computes what you meant.

## Build

`mvn install`. clang on the PATH lets the encoder test compare against it; without clang that test is skipped. The Windows and Linux bindings under `j2asm.os` are generated from the real system headers by `bindings/gen-bindings.cmd`, never typed.

## How it is tested

- 40,000 random instructions must encode to the same bytes as clang's assembler.
- More than 60 snippets of wrong assembly must be refused by javac, and more than 100 wrong functions by the verifier, for the stated reason.
- What the verifier believes about each instruction (what it reads, what it writes, how many bytes of memory it reaches) is compared with what the processor does, for 1,248 forms: one part of the input is changed at a time, and memory ends at a page that may not be touched.
- 20,000 single accesses near the ends of a buffer: the verifier must accept exactly the ones that run without a fault.
- Random functions (90,000 per build, 20,000 of them with the buffer as the fifth or sixth parameter, two in five on bytes or 16-bit numbers; `-Dj2asm.fuzz=` for more): whatever the verifier accepts must run in managed mode without a fault, and give the same result and memory on the processor, and in managed mode as on the other system. The same for 6,000 functions with one to six parameters of every kind, several buffers with elements of different sizes and floats among them.

In December 2026 an independent review tried to break the check. It found no function that reads or writes outside its buffers. It did find two faults in an earlier version: `xgetbv` with a wrong register number could end the JVM, and the upper lanes of a float parameter counted as written, so leftovers of the JVM could be stored into your buffer. Both were fixed, each with a test.

Two more came to light afterwards, and both are fixed with this version. The second of those fixes had missed one instruction: `vfmadd231ps` also reads the register it adds to, so the upper lanes of a float parameter could still reach your buffer through it, although this page said the fault was closed. And an argument could get lost, on one system only: a function that saved `rsi` for itself, wrote to it and then read its second parameter got the parameter on Windows, but its own value on Linux, where that parameter arrives in `rsi`. The checks of its memory accesses still held, but its result was wrong without a word. Such a function is refused now on both systems, and the message says where the argument lives.

This is strong evidence, not a proof. In its first days the verifier had two holes, both from its own arithmetic overflowing on numbers near 2^63, and the random test missed them because its constants were small. Both are closed, and the test now uses such numbers.
