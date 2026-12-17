package luvasm;

/** What may stand between a flag setter and the last reader of its flags. */
public sealed interface AfterFlags permits Keeps, Uses {}
