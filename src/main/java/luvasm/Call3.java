package luvasm;

/** A linked function with 3 parameter(s), called like any Java object. */
public interface Call3<A, B, C, R> { R call(A a, B b, C c); }
