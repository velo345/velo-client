#!/bin/bash
# The measuring build: thin LTO + line tables (4 min cold, 1.5-2 min warm) into ~/.cache/velo-rs-gate/lag/target (never target/release).
export CARGO_BUILD_JOBS=4 CARGO_INCREMENTAL=0 CARGO_TARGET_DIR=$HOME/.cache/velo-rs-gate/lag/target CARGO_PROFILE_PERF_INHERITS=release CARGO_PROFILE_PERF_LTO=thin CARGO_PROFILE_PERF_DEBUG=line-tables-only CARGO_PROFILE_PERF_STRIP=false CARGO_PROFILE_PERF_CODEGEN_UNITS=16
cd "$(dirname "$0")/../../.." && exec ~/.cargo/bin/cargo build --profile perf -p velo-app "$@"
