#!/usr/bin/env bash
# Compile checks of the whole launcher for Windows and macOS from this Linux PC (nothing can be run there).
#
#   gate/platforms/check.sh [windows] [mac] [test] [package]   (no argument: windows and mac)
#     test     the decisions about Windows / macOS asked from Linux (fake-OS seam), incl. the macOS bundle layout and app-zip hop
#     package  gate/platforms/package.sh: the packaging assembly with stand-in executables, bundle / installer-script checks
#   gate/platforms/check.sh clean                      deletes the scratch folder (several GB) and nothing else
#
# What it needs and where it keeps it (all under ~/.cache/velo-rs-gate/platforms2 or $VELO_PLATFORMS_CACHE, deleted by `clean`):
#  - the rustup targets x86_64-pc-windows-msvc, aarch64-apple-darwin, x86_64-apple-darwin (rustup downloads them, once).
#    Windows is checked as MSVC because Skia only ships ready-made libraries for that target; `cargo check` never links,
#    so no Windows SDK is needed.
#  - a C compiler for the targets (ring's build script compiles C even for `check`): Zig's, from `pip install ziglang`
#    into the scratch folder, behind small wrapper scripts that drop cc-rs's --target flag and use `zig lib` as the archiver.
#  - macOS only: Apple's SDK headers are not here, and cpal's CoreAudio binding (coreaudio-sys) needs them to build. A copy
#    of the workspace is checked instead, with cpal patched to its silent backend. Everything else is the real code.
#    The audio path of macOS is therefore only compiled by CI.
# Rules (AGENTS.md): CARGO_BUILD_JOBS=4, CARGO_INCREMENTAL=0, its own target folder (cross targets are big), no git, no Gradle.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
rs=$(cd "$here/../.." && pwd)
P=${VELO_PLATFORMS_CACHE:-$HOME/.cache/velo-rs-gate/platforms2}
export PATH=$HOME/.cargo/bin:$PATH CARGO_BUILD_JOBS=4 CARGO_INCREMENTAL=0

if [ "${1:-}" = clean ]; then rm -rf "$P"; echo "removed $P"; exit 0; fi
want=("$@"); [ ${#want[@]} -eq 0 ] && want=(windows mac)
has() { for w in "${want[@]}"; do [ "$w" = "$1" ] && return 0; done; return 1; }

mkdir -p "$P/wrap"
rustup target add x86_64-pc-windows-msvc aarch64-apple-darwin x86_64-apple-darwin >/dev/null
if [ ! -x "$P/zigpkg/ziglang/zig" ]; then python3 -m pip install -q --target "$P/zigpkg" ziglang; fi
zig=$P/zigpkg/ziglang/zig
wrapper() { # name zig-target
	printf '#!/bin/sh\nfor a in "$@"; do case "$a" in --target=*) ;; *) set -- "$@" "$a";; esac; shift; done\nexec %s cc -target %s "$@"\n' "$zig" "$2" > "$P/wrap/$1"
	chmod +x "$P/wrap/$1"
}
wrapper zcc-win x86_64-windows-gnu; wrapper zcc-mac-arm aarch64-macos; wrapper zcc-mac-x64 x86_64-macos
printf '#!/bin/sh\nexec %s ar "$@"\n' "$zig" > "$P/wrap/zar"; printf '#!/bin/sh\nexec %s lib "$@"\n' "$zig" > "$P/wrap/zlib"
chmod +x "$P/wrap/zar" "$P/wrap/zlib"
export CARGO_TARGET_DIR=$P/target
export CC_x86_64_pc_windows_msvc=$P/wrap/zcc-win AR_x86_64_pc_windows_msvc=$P/wrap/zlib
export CC_aarch64_apple_darwin=$P/wrap/zcc-mac-arm AR_aarch64_apple_darwin=$P/wrap/zar
export CC_x86_64_apple_darwin=$P/wrap/zcc-mac-x64 AR_x86_64_apple_darwin=$P/wrap/zar

if has windows; then
	# an undecorated window that is maximized must stop above the taskbar: winit 0.30 clamps the client area to the monitor's
	# work area (rcWork) in WM_NCCALCSIZE; the launcher relies on that instead of maximizing by hand. Fail if an update drops it.
	winit=$(ls -d "$HOME"/.cargo/registry/src/*/winit-"$(sed -n '/^name = "winit"/{n;s/version = "\(.*\)"/\1/p}' "$rs/Cargo.lock" | head -1)" | head -1)
	grep -q "monitor_info.monitorInfo.rcWork" "$winit/src/platform_impl/windows/event_loop.rs" \
		&& echo "ok   winit keeps maximized undecorated windows inside the work area ($winit)" \
		|| { echo "FAIL winit no longer clamps a maximized undecorated window to rcWork: the launcher would cover the taskbar"; exit 1; }
	echo "== x86_64-pc-windows-msvc (debug and release)"
	(cd "$rs" && cargo check --target x86_64-pc-windows-msvc --workspace --all-targets && cargo check --release --target x86_64-pc-windows-msvc -p velo-app)
fi
if has mac; then
	# cpal without CoreAudio, and the workspace copied beside a link to the Java launcher (include_bytes! reaches into it)
	if [ ! -d "$P/stubs/cpal" ]; then
		mkdir -p "$P/stubs"; cp -r "$(ls -d "$HOME"/.cargo/registry/src/*/cpal-0.15.3 | head -1)" "$P/stubs/cpal"
		sed -i 's/target_os = "macos"/target_os = "macos_x"/g' "$P/stubs/cpal/src/platform/mod.rs" "$P/stubs/cpal/src/host/mod.rs"
		python3 - "$P/stubs/cpal/Cargo.toml" <<'PY'
import sys
p = sys.argv[1]; s = open(p).read()
i = s.index('[target."cfg(target_os = \\"macos\\")".dependencies.coreaudio-rs]')
j = s.index('[target."cfg(target_os = \\"windows\\")".dependencies.asio-sys]')
open(p, "w").write(s[:i] + s[j:])
PY
	fi
	mkdir -p "$P/vk"; ln -sfn "$rs/../launcher" "$P/vk/launcher"
	rsync -a --delete --exclude target --exclude gate --exclude /Cargo.toml "$rs/" "$P/vk/launcher-rs/"
	{ cat "$rs/Cargo.toml"; printf '\n[patch.crates-io]\ncpal = { path = "%s/stubs/cpal" }\n' "$P"; } > "$P/vk/launcher-rs/Cargo.toml"
	for t in aarch64-apple-darwin x86_64-apple-darwin; do
		echo "== $t"
		(cd "$P/vk/launcher-rs" && cargo check --target "$t" --workspace --all-targets)
	done
fi
if has test; then
	echo "== the tests that ask the platform-specific decisions about Windows and macOS (run here, on Linux)"
	(unset CARGO_TARGET_DIR; cd "$rs" && cargo test -p velo-core --lib -- os:: rules:: paths:: runtime:: natives:: \
		&& cargo test -p velo-system --lib -- open:: platform:: folder_access:: windows:: update_service:: app_update:: \
		&& cargo test -p velo-app -- game_window:: && cargo test -p velo-ui --lib -- manual_resize:: \
		&& cargo test -p velo-system --test macos_layout)
fi
if has package; then
	bash "$here/package.sh"
fi
echo "done; \`gate/platforms/check.sh clean\` removes $P"
