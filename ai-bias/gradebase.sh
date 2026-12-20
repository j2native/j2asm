#!/usr/bin/env bash
# gradebase.sh <tasks file> <answers...>: the same answers graded against the original j2asm (commit 5c2dedc).
# J2ASM_BASE is a checkout of that commit, built with `mvn test-compile` (it needs target/classes and target/test-classes).
: "${J2ASM_BASE:?set J2ASM_BASE to a build of the original j2asm}"
t=$1; shift
java --enable-native-access=ALL-UNNAMED -Dquiet=1 -cp "$J2ASM_BASE/target/classes;$J2ASM_BASE/target/test-classes" Grader.java $t "$@"
