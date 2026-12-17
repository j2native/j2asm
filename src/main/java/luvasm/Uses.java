package luvasm;

/** Reads the flags. Not a Straight: it compiles only inside on(setter, ...). */
public sealed interface Uses extends AfterFlags permits Op.Cmov {}
