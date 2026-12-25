#!/usr/bin/env bash
# Dry run of the native launcher's release / tester pipeline (docs/rust-launcher-switch.md, "What is verified how"). Builds nothing heavy:
# stand-in executables (Zig's linker) are packaged by the real packaging scripts, then everything that came out - names, manifests, hashes,
# the update mirror's releases.json, the policy and tester-build answers - is run through what the launchers parse: the Java launcher in
# the field (the 1.6.2.2 reference build), the new Java bridge (launch/NativeHop.java), the Rust updater (velo-system) and the server
# tests, with launcher-rs/gate/system's fake update server. No Gradle, no git write, no push, no CI, no deploy, no real install or server,
# no window. Needs: JDK 25, cargo, python3, dpkg-deb, the reference build (VELO_GATE_APP, default ~/.velo-client-dev/launcher-app/1.6.2.2).
#   tools/release/native-dry-run.sh [--keep] [--only names|server|package|modes|rust|bridge|hop|engine|updaters] [--no-server]
# Scratch: ~/.cache/velo-rs-gate/pipeline/ (deleted at the end unless --keep). About 1-2 minutes once cargo has built the examples.
set -euo pipefail
here=$(cd "$(dirname "$0")/../.." && pwd)
export PATH=$HOME/.cargo/bin:$PATH CARGO_BUILD_JOBS=4 CARGO_INCREMENTAL=0
exec python3 "$here/launcher-rs/gate/pipeline/run.py" "$@"
