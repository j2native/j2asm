package j2asm;

/** A memory operand. Made by byte_, word, dword, qword, xmmword, ymmword over a declared pointer, or by Raw. */
public sealed interface Mem permits Narrow, Mem32, Mem64, VMem { Addr addr(); }
