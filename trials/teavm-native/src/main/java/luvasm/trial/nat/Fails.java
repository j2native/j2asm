package luvasm.trial.nat;

import java.lang.annotation.*;

/** The value a C function returns when it fails (NC10). */
@Retention(RetentionPolicy.SOURCE)
public @interface Fails { String value(); }
