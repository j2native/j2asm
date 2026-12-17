package luvasm;

/** A memory operand. Made by dword, qword, xmmword, ymmword over a declared pointer, or by Raw. */
public sealed interface Mem permits Mem32, Mem64, VMem { Addr addr(); }
