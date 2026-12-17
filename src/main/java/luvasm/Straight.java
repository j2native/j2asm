package luvasm;

/**
 * What may stand in a block by itself, sorted by what it does to the flags. Jumps and ret are exits, not instructions;
 * push, pop and anything that moves rsp do not exist here, the library emits them in pairs.
 */
public sealed interface Straight permits Keeps, Sets, Clobbers, Op.Group {}
