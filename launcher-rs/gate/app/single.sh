#!/bin/bash
# One group of tour steps in a work folder of its own (a dialog, an overlay, a launcher-tour stop leaves state behind, so each group runs alone):
#   gate/app/single.sh <tag> <steps, comma separated> [java -D flags] [rust -D flags]
# Java and Rust both run only those steps; prints compare.py's lines. Folder: ~/.cache/velo-rs-gate/app-single-<tag>
set -u
here=$(cd "$(dirname "$0")" && pwd)
tag=$1; steps=$2; jflags=${3:-}; rflags=${4:-}
export VELO_GATE_WORK=$HOME/.cache/velo-rs-gate/app-single-$tag
mkdir -p "$VELO_GATE_WORK"
JAVA_EXTRA="$jflags" "$here/ref.sh" "$steps" > /dev/null || exit 1
VELO_GATE_FLAGS="$rflags" "$here/run.sh" --rust-only "$steps"
