# j2asm guide

j2asm writes x86-64 machine code as a typed Java list. You declare a function, give its blocks, and call the result like a Java object. A verifier proves every memory access stays inside its buffer before a byte runs, and refuses with the missing fact when it cannot.

## Imports

```java
import static j2asm.Asm.*;      // fn, code, block, in, out, len, int64, float32, retI64, retF32, retVoid, i8, i16, i32, i64, f32, byte_, word, dword, qword, ymmword, every instruction
import static j2asm.Cond.*;     // E NE L LE G GE (signed)   B BE A AE (unsigned)   S NS
import static j2asm.R64.*;      // RAX RCX RDX RBX RSI RDI R8 .. R15
import static j2asm.R32.*;      // EAX .. R15D: the 32-bit names. Writing one clears the upper half of the 64-bit register.
import static j2asm.Xmm.*;      // XMM0 .. XMM15
import static j2asm.Ymm.*;      // YMM0 .. YMM15
import static j2asm.Reg8.*;     // AL .. R15B, and j2asm.Reg16.* (AX .. R15W): only as what a byte or 16-bit store takes
import j2asm.*;                 // Label, Jit, Fn, Managed, AsmTrap, AsmError
```

## A function

```java
Fn<Call3<MemorySegment, MemorySegment, Long, Void>> f = fn(in(i32), out(i32), len(), retVoid, (a, b, n) -> {
    var loop = new Label("loop"); var body = new Label("body"); var done = new Label("done");
    return code(
        block(xor(R10D, R10D)).jmp(loop),                                       // R10 is the index
        block(loop).when(cmp(R10, n), AE, done).orElse(body),                   // the test comes first
        block(body, mov(EAX, dword(a, R10)), mov(dword(b, R10), EAX), inc(R10)).jmp(loop),
        block(done).ret()
    ).given(a.has(n), b.has(n));                                                // the contract: both buffers hold at least n elements
});
```

- Parameters, in order, at most six: `in(T)` a read-only buffer, `out(T)` a buffer you may write, `len()` a count (never negative), `int64()` any 64-bit integer, `float32()`. `T` is `i8`, `i16`, `i32`, `i64`, `f32` or `f64`. `i8` and `i16` say only how large an element is; whether it is signed is up to the instruction that reads it. The lambda names them.
- Result: `retI64` (what is in RAX), `retF32` (what is in XMM0), `retVoid`.
- A block is `block(label, instructions...)` or `block(instructions...)`, and ends in exactly one exit: `.ret()`, `.jmp(label)` (also spelled `.goTo(label)`), `.trap()`, or `.when(cmp(x, y), CONDITION, ifTrue).orElse(ifFalse)`. The first block is where the function starts.
- A branch must carry the instruction that sets its flags, as `.when(cmp(..), ..)` or `.when(test(..), ..)`, `dec(..)` and so on. After `inc` and `dec` only the signed conditions and E, NE compile (they leave the carry flag alone), so loops that count with `inc` test with `cmp`.
- `cmov` goes beside the instruction that sets the flags: `on(cmp(RAX, y), cmov(G, RAX, y))` is "if rax > y then rax = y". `cmovg(RAX, y)`, `cmovl`, `cmove`, `cmovne`, `cmovb`, `cmova`, `cmovs`, `cmovns` and the others are the same thing.
- `.given(a.has(n))` says buffer `a` holds at least `n` elements; `a.has(8)` says a fixed count. Every call is checked against it.

## Registers

The safety rules, in short: every access is proven inside its buffer; no pointer, and no number computed from one, is stored, returned or moved into a vector register (a pointer may still be compared, and the answer used, so the rule stops accidents, not a function written to find an address); every register is written before it is read.

Use RAX, R10 and R11 freely in a function of up to four parameters: no parameter lives there. **With five or six parameters R10 and R11 are taken:** Windows passes the fifth and the sixth on the stack, and the library loads them into R10 and R11 (a `float32()` into XMM4 or XMM5) before your first block runs. You write nothing for it and use their names like the others. Take RAX, and registers the library saves for you: `code(..).given(..).saving(RBX, R12)`. With exactly five parameters R11 is still free. A parameter arrives in a register that depends on the system (Windows: RCX, RDX, R8, R9; Linux: RDI, RSI, RDX, RCX, R8, R9) and you refer to it by its name in the lambda, never by the register. R8 is free only when the function has fewer than 3 parameters, R9 only when it has fewer than 4. A `float32()` parameter sits in the XMM register of its position (XMM2 when it is the third parameter on Windows), so take YMM4 and YMM5 for your own vectors and scalars (unless the fifth or sixth parameter is a `float32()`), and use only YMM0 to YMM5 in all: from YMM6 up the registers are callee-saved on Windows and a function that writes them is refused. Every register must be written before it is read, and a `float32()` parameter defines only the lowest lane of its vector register: the lanes above hold whatever the caller left, so `vmovups(ymmword(b, 0), YMM0)` of such a register is refused. Use it as a scalar (`vaddss(XMM4, XMM4, k)`, `vmovss(dword(b, 0), k)`) or spread it first: `vbroadcastss(YMM5, k)`. A scalar instruction leaves the lanes above lane 0 as they were in its first source, so a register built by `vmovss(XMM4, memory)` (which clears them) and then `vaddss(XMM4, XMM4, k)` is whole again, while `vaddss(XMM4, k, k)` is not. `mov(R10, 1L)` sets a 64-bit constant; `xor(R10D, R10D)` is the way to zero one.

**One register, two names.** The register of a parameter also has a name of its own, such as `RDX`, and on Linux it holds another parameter than on Windows. So read a register under the name it was last written by: an argument only by its name from the lambda, and what you put into `RDX` as `RDX`.

```java
fn(int64(), int64(), retI64, (a, b) -> code(block(mov(RSI, 5L), mov(RAX, b)).ret()).saving(RSI))                 // refused: on Linux b lives in RSI, and 5 has replaced it
fn(int64(), int64(), retI64, (a, b) -> code(block(mov(RAX, b), mov(RSI, 5L), add(RAX, RSI)).ret()).saving(RSI))  // fine: b is read first, from then on the register is yours
```

Both systems are checked on every machine, and the message names the one where it goes wrong. The low part is the same register: reaching for an argument with `mov(byte_(p, 0), DL)` is refused, while `mov(RAX, a), mov(byte_(p, 0), AL)` stores the lowest byte of `a`. `float32()` parameters count apart on Linux: the first one is in XMM0 wherever it stands in the list. The body is built four times, twice for the system that it is assembled for, once for the other one, and once with its parameters in registers that no system uses. It must come out the same each time, line by line, but for the registers: a function is refused when a line or a constant depends on `reg()` (if the systems need different ones, write two functions and choose outside the lambda). Both builds for the one system must have the same registers too: a counter or an iterator outside the lambda that changes from build to build is refused. Leave nothing to chance: a body that walks a `HashSet`, a `Set.of(..)` or anything else without a fixed order can come out differently from one link, or one run of the program, to the next, and that is not always noticed. You may look at a parameter's `reg()` to choose a register of your own. A choice that takes the register of an argument which is still to be read, on either system, is refused. A helper that gives you another name for a parameter, to read or to write, must have the right answer for every register, also for those that no system uses: `R32.values()[a.reg().code()]` and `Ymm.values()[k.ordinal()]` have. `Abi.host()` is no help in a body: it names this machine in every build. Two habits keep you clear of all this: your own values go into RAX, R10, R11 (as far as they are free, see above) and saved registers, and a float result goes into XMM0 last, after the last read of a float parameter.

## Memory

A memory operand is a pointer parameter, an element index, and the element size: `qword(a, i)` (8 bytes), `dword(a, i)` (4 bytes), `xmmword(a, i)` (16 bytes: 4 floats), `ymmword(a, i)` (32 bytes: 8 floats or ints), `word(a, i)` (2 bytes), `byte_(a, i)` (1 byte; the underscore because `byte` is a Java word). The index counts elements of the buffer, not bytes, and `dword(a, i, 3)` is element `i + 3`. A constant index is fine: `qword(a, 0)`.

Over a buffer of bytes (`i8`) or 16-bit numbers (`i16`) an operand may be wider than the element: it starts at element `i` and reaches the ones behind it. `qword(b, i)` over bytes is `b[i]` to `b[i + 7]`, so it needs `i + 8 <= n`, and `xmmword(b, i)` needs `i + 16 <= n`. A buffer may also be declared in larger elements than its content, which keeps one index for several buffers: with `y` two bytes and `out` eight bytes for each `u`, declare `in(i16)`, `out(i64)` and `in(i8)` and give all three the same `i` and `n`.

The verifier knows an index is in range only through a comparison of that register with a count that the contract ties to the buffer. So a loop tests `cmp(i, n)` before it reads, and a vector loop first asks whether eight more fit:

```java
block(head, lea(end, i, 8)).when(cmp(end, n), A, tail).orElse(more),     // fewer than 8 left? (unsigned compare)
block(more, vmovups(YMM0, ymmword(a, i)), vaddps(YMM0, YMM0, ymmword(b, i)), vmovups(ymmword(c, i), YMM0), add(i, 8)).jmp(head),
block(tail).when(cmp(i, n), AE, done).orElse(one),                        // the rest, one at a time
block(one, vmovss(XMM0, dword(a, i)), vaddss(XMM0, XMM0, dword(b, i)), vmovss(dword(c, i), XMM0), inc(i)).jmp(tail),
```

Two more loop shapes are followed. The limit may be worked out first: `mov(R11, n), sub(R11, 8)` and then `.when(cmp(R11, R10), L, done)` leaves the loop when `i > n - 8`, so the body may read eight at `i`. And a loop over a constant range may test at its end when the buffer is declared with `.given(a.has(8))`: `inc(R11)` then `.when(cmp(R11, 8), B, loop)`. A loop that tests at its end over a count that may be 0 or not a multiple of the step is still refused; so is an unsigned compare (`B`, `A`) of `n - 8`, which wraps below zero, and an index worked out as `n - 1 - i` (nothing proves it stays inside).

The rest of a row can also be done by one more vector turn over its last eight elements, some of them for the second time. It needs a row known to have at least eight: after `.when(cmp(n, 8), B, shortRow)` the loop body may be entered again at `n - 8`:

```java
block(wide, /* eight elements at i */ add(i, 8)).jmp(head),
block(head, lea(R11, i, 8)).when(cmp(R11, n), BE, wide).orElse(last),     // eight more fit
block(last).when(cmp(i, n), AE, done).orElse(again),
block(again, mov(i, n), sub(i, 8)).jmp(wide),                             // the last eight, then i is n and the loop ends
```

## Instructions there are

Integer, 64-bit (constants in `add`, `sub`, `cmp`, `and`, `or`, `xor`, `mov(R32, ..)` are `int`: `add(RAX, 1)`, never `1L`; only `mov(reg, long)` takes a 64-bit constant): `mov`, `lea(d, base, disp)`, `lea(d, base, index, scale, disp)`, `add`, `sub`, `and`, `or`, `xor`, `cmp`, `test`, `neg`, `not`, `inc`, `dec`, `shl`, `shr`, `sar` (by a constant), `imul(reg, reg)`, `imul(reg, constant)`, `imul(reg, reg, constant)`, `imul(reg, memory)`, `cmov`. A few of them exist for the 32-bit registers too (`mov`, `add`, `sub`, `xor`, `cmp`). A 32-bit load is zero-extended; `movsxd(R11, dword(a, i))` sign-extends it into a 64-bit register. Bytes and 16-bit numbers are read with `movzx(EAX, byte_(a, i))` and `movzx(EAX, word(a, i))`, which clear the rest of RAX, and stored from the low part of a register: `mov(byte_(b, i), AL)`, `mov(word(b, i), R10W)`, or a constant, `mov(byte_(b, i), 255)`. There is no other arithmetic on them: work in the 32-bit or 64-bit register.
Floats and vectors: `vmovups`, `vmovss`, `vaddps`, `vsubps`, `vmulps`, `vmaxps`, `vminps`, `vxorps`, `vhaddps`, `vfmadd231ps`, `vaddss`, `vsubss`, `vmulss`, `vfmadd231ss`, `vbroadcastss` (from memory, or from the low lane of an XMM register, such as a `float32()` parameter: `vbroadcastss(YMM5, k)`), `vextractf128`, `vaddss`, `vmulss`, `vfmadd231ss`. Adding up the eight lanes of a float vector: `vextractf128(XMM1, YMM0, 1), vaddps(XMM0, XMM0, XMM1), vhaddps(XMM0, XMM0, XMM0), vhaddps(XMM0, XMM0, XMM0)`.
Integer vectors (256-bit forms need AVX2, 128-bit ones AVX): `vmovdqu`, `vpaddd`, `vpsubd`, `vpmulld`, `vpxor`, `vphaddd`, `vpbroadcastd` (from memory or an XMM register), `vextracti128`, and the moves between a general and a vector register: `vmovd(XMM0, EAX)`, `vmovd(EAX, XMM0)`, `vpextrd(EAX, XMM0, lane)`. Adding up the eight int lanes of YMM0 into EAX: `vextracti128(XMM1, YMM0, 1), vpaddd(XMM0, XMM0, XMM1), vphaddd(XMM0, XMM0, XMM0), vphaddd(XMM0, XMM0, XMM0), vmovd(EAX, XMM0)`, then `movsxd(RAX, EAX)` if you want a long. No extra buffer is needed.
Bytes and 16-bit numbers in vectors, for pixels and sound (the same needs; they take XMM or YMM registers alike, `vmovq` only XMM and `vperm2i128` only YMM; the last source may be memory, but not for shifts):
- Wider: `vpmovzxbw` (bytes to 16 bits), `vpmovzxbd` (bytes to ints), `vpmovzxwd` (16 bits to ints), unsigned, from an XMM register or from memory. The memory is only as wide as what is read: `vpmovzxbw(YMM0, xmmword(a, i))`, `vpmovzxbd(YMM0, qword(a, i))`, `vpmovzxbd(XMM0, dword(a, i))`.
- 16 bits: `vpaddw`, `vpsubw`, `vpmullw` (low half of the product), `vpmaddwd` (signed products added in pairs to ints: `a0*b0 + a1*b1`), `vpmaddubsw` (unsigned bytes of the first times signed bytes of the second, added in pairs). Bytes: `vpaddb`, `vpsubb`, `vpavgb`, `vpsadbw` (sum of differences). Additions wrap round.
- Shifts by a constant: `vpsrlw`, `vpsraw`, `vpsllw` (1 to 15), `vpsrld`, `vpsrad`, `vpslld` (1 to 31), as in `vpsrad(YMM1, YMM0, 8)`.
- Narrower: `vpackssdw` (ints to signed 16 bits), `vpackuswb` (signed 16 bits to bytes 0 to 255). Both hold a value that does not fit at the nearest one that does.
- Interleaving: `vpunpcklbw`, `vpunpckhbw`, `vpunpcklwd`, `vpunpckhwd`, `vpunpckldq`, `vpunpckhdq`. Moving about: `vpshufb` (bytes by a mask), `vpshufd(YMM1, YMM0, 0x55)` (two bits for each int lane; 0x00 spreads the first), `vperm2i128(YMM2, YMM0, YMM1, 0x20)` (0x20 joins the low halves, 0x31 the high ones). **Packs, interleaves and shuffles work in each 128-bit half by itself**, so in YMM registers the result comes out in two halves that `vperm2i128` puts in order.
- Logic, greatest and least: `vpand`, `vpor`, `vpandn` (not the first, and the second), `vpmaxsd`, `vpminsd` (signed ints), `vpmaxub`, `vpminub` (unsigned bytes).
- 64 bits: `vmovq(XMM0, RAX)`, `vmovq(RAX, XMM0)`, `vmovq(XMM0, qword(a, i))`, `vmovq(qword(b, i), XMM0)`, `vmovq(XMM0, XMM1)`. One value in every lane: `vpbroadcastb`, `vpbroadcastw`, from memory or an XMM register.

A constant for all lanes: `mov(EAX, 298), vmovd(XMM4, EAX), vpbroadcastd(YMM4, XMM4)`. With only YMM0 to YMM5 free, four constants fit in one register when each is spread just before its use: `vpshufd(YMM2, YMM4, 0x00)`, `0x55`, `0xAA`, `0xFF`. A complete example, YUV pixels to four bytes each, is `PixelRow.java` in the tests.
What is not there is refused by javac, not guessed: use a scalar loop, or a different instruction.

## Calling it from Java

A `Fn` is only a declaration, usually a static field: it has no `call` method and cannot be called. Link it first, and call what comes back:

```java
static final Fn<Call2<MemorySegment, Long, Long>> SUM = ...;                        // a declaration
try (var jit = new Jit(); var arena = Arena.ofConfined()) {
    var sum = jit.link(SUM);                                                       // now it can be called
    long s = sum.call(segment, (long) n);
    var dot = jit.link(DOT, Dot.class).of(a, b, (long) n);                          // or through an interface of yours
}
```

```java
try (var jit = new Jit(); var arena = Arena.ofConfined()) {
    var call = jit.link(f);                                   // Call3<MemorySegment, MemorySegment, Long, Void>
    var in = arena.allocate(JAVA_INT, n); var out = arena.allocate(JAVA_INT, n);
    call.call(in, out, (long) n);                             // buffers are native memory segments, counts are long
}
```

- A `Jit` owns the code; closing it frees the code, and a function called after that throws `IllegalStateException`. For functions that live as long as the program, `static final Jit JIT = Jit.forever()`: never closed (`close()` throws), and every call is about 5 ns cheaper. Its memory is never given back, so link each function once and not again and again.
- Link once and keep what comes back, in a field or a variable: linking takes a fraction of a millisecond, a call 6 to 14 ns.
- Heap arrays (`MemorySegment.ofArray(array)`) only work through `jit.linkCritical(f)`, which is also about 3 ns cheaper a call. It is for functions that are done in well under a millisecond, because the garbage collector waits while one runs. `jit.link(f)` wants native memory (an `Arena`), or copy with `arena.allocate(bytes).copyFrom(MemorySegment.ofArray(array))`.
- `jit.link(f, MyIface.class)` (any `Fn`, e.g. `jit.link(DOT, Dot.class)`) links through an interface of your own with primitive types: `interface Dot { float of(MemorySegment a, MemorySegment b, long n); }`. `jit.linkCritical(f, MyIface.class)` does the same for a critical call. The interface has one abstract method with exactly the declared types; it may be package-private, unless your program is a named module or has a class loader of its own, as a source file started with `java File.java` has: then it must be public.
- `jit.linkAnywhere(f)` and `Managed.link(f)` (Java carries out each instruction, slow, never crashes) run it where the processor lacks the instructions.
- `.trap()` becomes an `AsmTrap` exception when it runs. A call whose buffer is shorter than the contract, a negative count, or a read-only buffer given to an `out` parameter throws `IllegalArgumentException`.
- The JDK's foreign memory API of JDK 22 and later: `Arena.ofConfined()`, `arena.allocate(JAVA_LONG, count)`, `segment.getAtIndex(JAVA_LONG, i)`, `segment.setAtIndex(..)`, `segment.toArray(JAVA_FLOAT)`. `allocateArray` does not exist.
