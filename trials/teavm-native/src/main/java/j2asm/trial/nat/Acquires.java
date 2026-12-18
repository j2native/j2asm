package j2asm.trial.nat;

import java.lang.annotation.*;

/** What must release the result (NC8). */
@Retention(RetentionPolicy.SOURCE)
public @interface Acquires { String value(); }
