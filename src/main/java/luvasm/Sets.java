package luvasm;

/** Leaves flags a branch or cmov can read. */
public sealed interface Sets extends Straight permits SetsAll, SetsNoCarry {}
