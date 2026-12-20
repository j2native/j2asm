#!/usr/bin/env bash
# runall.sh <tasks file> <suffix> <mode:number>...  e.g. runall.sh tasks.txt tasks min2 min3 gui1 gui2 gui3 : one run after the other, each answer on disk when it ends.
# ASK is the program that runs one fresh session of a small model and writes its answers: ASK <model> <min|guide> <tasks file> <answers file>
# (min: the README's examples are the only documentation; guide: the model reads ../j2asm_guide.md). It is not part of this repository.
: "${ASK:?set ASK to the program that runs one session}"
t=$1; s=$2; shift 2
for r in "$@"; do mode=${r%%[0-9]*}; [ $mode = gui ] && mode=guide
  echo "$(date +%T) $r"; bash "$ASK" haiku $mode $t answers/$r-$s.txt 2>&1 | tail -2
done
