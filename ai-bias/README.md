# Measuring what a model writes in j2asm

A small model is given a task list and writes one j2asm function (or one Java call) per task, with nothing compiled and no other file read. A grader then compiles each answer with javac, lets j2asm's verifier judge it, runs it on several sizes of random data and compares the result with plain Java. Each mistake several runs share is fixed in the names first, then in the message, then in the guide; the same answers can be graded again against the original library.

- `tasks.txt`: 30 tasks (loops over memory, flags, vector loops with a tail, calls from Java). `tasks2.txt`: 23 more, kept back and never tuned on; the references (`refs1.txt`, `refs2.txt`) prove each task can be done.
- `Grader.java`, `Given.java`: the grader, and the functions the Java tasks are given. `java --enable-native-access=ALL-UNNAMED -cp "../target/classes;../target/test-classes" Grader.java tasks.txt answers/min1-tasks.txt ...` (`-Dquiet=1` prints only the scores). Verdicts: COMPILE (javac), REFUSED (the verifier or the library), WRONG, THROWS, MISSING.
- `gradebase.sh`: the same answers against the original j2asm (commit 5c2dedc, built beside).
- `answers/`: the answers of every run. `min*` had the README's examples as its only documentation, `gui*` read `../j2asm_guide.md`. Transcripts are kept out of git.
- `runall.sh`: one run after the other (the session runner, with its containment, is not in this repository).
- `results/`: the grader's output of each round.

## Results

Claude Haiku, 2026-12-20, one answer per task, nothing compiled and no file read but the documentation. Right answers per run.

- Tasks 1 to 30 (tuned on). Without the guide, with the README's example as the only documentation: first state 1, 0, 2, 6; after the first names (still the same README example) 2, 1, 5; after the README gained a loop and a conditional-move example, and the second round of names, 18, 17, 10. With the guide: 26, 26, 27 at first, 30, 30, 30 at the end.
- Tasks 31 to 53 (kept back, run once on the final state): without the guide 11, 6, 12 of 23; with it 23, 23, 23. The same answers graded against the original library: without 11, 6, 11; with the guide 19, 18, 17 (the guide teaches the new names).
- Tasks 61 to 67 (the tasks that gaps in the library had replaced or avoided; one run each way): without the guide 3 of 7, with it 6 of 7 (the miss is a model error: float subtraction written with the integer `sub`).

Most of the first gain came from two README examples, not from the names. The first version of the guide was not kept as a file before it was edited. Reversing a buffer cannot be written (the verifier cannot follow `n - 1 - i`), so no task asks for it.

The figures above are those of each round, graded against the library as it was then. Graded again against the library as it is now, the same answers of the last no-guide runs score 26, 18 and 10 of 30 (tasks 1 to 30) and 15, 6 and 12 of 23 (tasks 31 to 53), because instructions added since are ones those answers used; the guided runs score the same.
