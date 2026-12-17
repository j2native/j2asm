package luvasm;

/** What may be stored into 64-bit memory: register or immediate, never memory. So mov(mem, mem) does not compile. */
public sealed interface RI64 extends Src64 permits Gpr64, Imm {}
