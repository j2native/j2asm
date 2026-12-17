package luvasm.trial.nat;

import java.lang.annotation.*;

/** The C type a pointer points to; written by jextract-teavm, read by teavm-native-check (NC6). */
@Retention(RetentionPolicy.SOURCE)
public @interface CType { String value(); }
