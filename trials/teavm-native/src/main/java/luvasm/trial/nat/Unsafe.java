package luvasm.trial.nat;

import java.lang.annotation.*;

/** Raw pointer work the checker cannot prove, with the reason. */
@Retention(RetentionPolicy.SOURCE)
public @interface Unsafe { String value(); }
