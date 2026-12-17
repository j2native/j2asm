package luvasm;

/** A linked function with 2 parameter(s), called like any Java object. */
public interface Call2<A, B, R> { R call(A a, B b); }
