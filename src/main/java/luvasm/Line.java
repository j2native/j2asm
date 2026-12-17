package luvasm;

/** What a function lowers to: the input of both backends (Encode for bytes, Print for assembler text). */
sealed interface Line permits Op, Ctl {}
