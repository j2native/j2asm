package luvasm;

/** A linked function with 4 parameter(s), called like any Java object. */
public interface Call4<A, B, C, D, R> { R call(A a, B b, C c, D d); }
