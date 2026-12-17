package luvasm;

/** One clause of a function's contract: the verifier relies on it, and every call checks it before the code runs. */
public sealed interface Pre permits Rule.Has, Rule.AtLeast {}
