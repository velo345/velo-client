# Running the gates fast

Same command lines, same output files, same numbers as before. Three things changed under the hood; all are switched on by default and have an off switch.

## 1. `gate/lib/cargo-fast` - build once, no lock wait

Every gate used to call `cargo build` / `cargo run`. Cargo's build lock makes you wait for whoever compiles right now, even when your binary is up to date. `cargo-fast` takes the same arguments as cargo (`build`, `run`):

```
gate/lib/cargo-fast build -q -p velo-app
gate/lib/cargo-fast run -q -p velo-ui --example pixels -- out.bin
```

After a successful build it stores a stamp (stat of the artifact + of every file its dep-info lists + manifests + rustc version + the arguments). When the stamp still matches, cargo is not started at all (about 0.1 s instead of waiting for the lock). Any change, a foreign rebuild of the same file, other features or a new rustc: real cargo runs, so you always get what `cargo build` would give. When it does have to wait for another cargo, it polls the lock itself and logs the wait.
`GATE_NO_FAST=1` = plain cargo. `CARGO_BUILD_JOBS` defaults to 4 and `CARGO_INCREMENTAL` to 0 (AGENTS.md). `--workspace`, `--all-targets`, several `-p` are passed to cargo untouched.

Use it in your own scripts. Build only what you need: `--example X`, never `--examples` (each example is a 250 MB debug link; the ui scripts now build one).

Every call appends a line to `~/.cache/velo-rs-gate/speed/timing.log` (`wait` = seconds behind someone else's cargo, `compile` = own cargo time, `skipped`).

## 2. Java reference cache - Java runs only when its input changed

`gate/lib/refcache.py`: the key is the sha1 of the Java source of the dumper, its arguments / input files (corpus, scripts, fixtures, seeds), every jar of the reference launcher (`VELO_GATE_APP`), the JDK release file and the hour of the day (the launcher shows greetings, Advent, Easter by the clock; `VELO_GATE_CACHE_GRAIN=day` = date only). Rust never goes into a key, so Rust edits never invalidate it.

Cached (hit prints `refcache hit <key>` on stderr):

| gate | what is cached |
|---|---|
| `app/ref.sh` (used by `app/run.sh`) | `~/.cache/velo-rs-gate/app/java/` (png + json per step), per steps / script / seed / dumper |
| `ui/kwin-java.sh` (geometry, pixel, 3D, skin, wings, aura, christmas, backdrop gates) | the last argument of the dumper (file or folder) + `ui/java.log` |
| `flows/run.py` | per flow: requests log, java log, dialog texts, file tree |
| `net/run.py` | per scenario: the Java side's result |
| `system/run.py` | per scenario: the Java side's result |
| `doctor/run.py` | per case: the Java side's result |

Also skipped when unchanged: the `javac` of the gate harnesses (flows, net, system, doctor).

Rules: only a Java run that finished cleanly is stored. `VELO_GATE_NOCACHE=1` = neither read nor write (Java runs for real). `FLOW_KEEP=1` and `VELO_GATE_KEEP=1` bypass. The store is `~/.cache/velo-rs-gate/speed/refcache`, at most 3 GB (`VELO_GATE_CACHE_MAX_GB`), least recently used entries go first.
Changed the Java dumper / fixture / script / jar? The key changes, Java runs once, the result is cached again. Did you change a Java *input the key does not see* (an environment variable the dumper reads, a file it opens on its own)? Run once with `VELO_GATE_NOCACHE=1`.

Private work folders for parallel runs (so two agents do not clobber each other): `VELO_GATE_WORK` (app), `VELO_GATE_FLOWS_WORK` / `VELO_GATE_FLOWS_HOMES`, `VELO_GATE_NET_WORK`, `VELO_GATE_SYSTEM_CACHE`, `VELO_GATE_DOCTOR_CACHE`, `VELO_GATE_UI_WORK`.

## 3. `gate/all.sh [fast|full]` - one entry, one table

```
gate/all.sh fast                 # data, ui pixels / interpolators, a few net scenarios, doctor, ui geometry, app pages, two flows
gate/all.sh full                 # + every net scenario, system, data layer, effects, sweep, all flows, smoke, panic guard, world generation
gate/all.sh fast --only ui,app   # only gates whose name contains one of the words
gate/all.sh fast --record        # accept this run's result lines as the new baseline
```

Output: one row per gate (`OK` / `CHANGED` / `FAIL` / `NEW`, seconds, result line). The result line is compared with `gate/BASELINE-ALL.txt`; for the numbers of record see `docs/rust-launcher-parity.md` and `gate/ui/BASELINE.txt`. `CHANGED` is not an error: read the line, and if the number got better run `--record`. Gates without a window run side by side (up to 3) with the window lane; the window lane runs one at a time behind `/tmp/velo-gui.lock`.

## What is not changed (and why)

* The window lock stays one session at a time. Waiting for it was the biggest cost (minutes when four agents queue). With the Java cache most window sessions disappear (a warm `app/run.sh`, `ui/run.sh`, `flows/run.py` need none for Java); Rust-only window gates (`app/smoke.sh`, `flows/panic.sh`, `ui/window.sh`) still need one.
* The leak check: every nested session leaves a `ksecretd` and a `xdg-desktop-portal-kde` behind (they carry the session's own `DBUS_SESSION_BUS_ADDRESS` in their environment, parent systemd --user). `~/.cache/velo-bench/bench/cleanup.sh` still runs after each session.
* The root `Cargo.toml` profile (see the report: `debug = "line-tables-only"` or `0` in `[profile.dev]` would shorten rebuilds by roughly a third; not applied because it forces a full rebuild for everyone while four agents compile).
