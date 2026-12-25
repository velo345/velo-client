#!/bin/bash
# One entry for the gates: runs them, prints a table (status, seconds, result line) and compares the result lines with
# gate/BASELINE-ALL.txt (the numbers of the last accepted run; the parity numbers are in docs/rust-launcher-parity.md).
#
#   gate/all.sh fast              the quick tier: every page and the main gates in reduced form, Java from the cache (< 60 s when warm)
#   gate/all.sh full              everything cheap enough to run in one go (all net scenarios, all flows, doctor, system, data layer, world)
#   gate/all.sh fast --only ui,app   only gates whose name contains one of these words
#   gate/all.sh fast --record     accept this run's result lines as the new baseline (do that only after you checked the table)
#
# Status: OK = exit 0 and the result line equals the baseline; CHANGED = exit 0 but the line differs (read it: a better
# number is fine, then --record); FAIL = a non-zero exit; NEW = no baseline line yet.
# Lanes: gates that need no window (net, system, doctor, data, ui engine) run side by side with the window lane (app, flows, ui geometry),
# one window session at a time (the same /tmp/velo-gui.lock as before). Output of every gate: ~/.cache/velo-rs-gate/speed/all/<name>.out
set -u
here=$(cd "$(dirname "$0")" && pwd)
tier=${1:-fast}; shift || true
record=0; only=
while [ $# -gt 0 ]; do case "$1" in --record) record=1;; --only) shift; only=$1;; esac; shift; done
out=$HOME/.cache/velo-rs-gate/speed/all
mkdir -p "$out"
APP=${VELO_GATE_APP:-$HOME/.velo-client-dev/launcher-app/1.6.2.2}
export VELO_GATE_APP=$APP CARGO_BUILD_JOBS=4 CARGO_INCREMENTAL=0
# all.sh keeps its own work folders, so it never clobbers (or is clobbered by) a gate another agent runs at the same time; the Java cache is shared
P=$HOME/.cache/velo-rs-gate
export VELO_GATE_WORK=$P/app-allrun VELO_GATE_FLOWS_WORK=$P/speed/all-flows VELO_GATE_FLOWS_HOMES=$P/app-allflows VELO_GATE_NET_WORK=$P/speed/all-net \
	VELO_GATE_SYSTEM_CACHE=$P/speed/all-system VELO_GATE_DOCTOR_CACHE=$P/speed/all-doctor VELO_GATE_UI_WORK=$P/speed/all-ui VELO_GATE_DATALAYER_WORK=$P/speed/all-datalayer
mkdir -p "$VELO_GATE_WORK" "$VELO_GATE_FLOWS_WORK/certs" "$VELO_GATE_UI_WORK"

# name | lane (n = no window, w = window) | tiers | command
GATES=(
"data|n|fast full|$here/data.sh $APP"
"ui-pixels|n|fast full|$here/ui/pixels.sh"
"ui-interpolators|n|fast full|$here/ui/interpolators.sh"
"ui-effects|n|full|$here/ui/effects.sh"
"net-fast|n|fast|python3 $here/net/run.py accounts store motd ping"
"net|n|full|python3 $here/net/run.py"
"system|n|full|python3 $here/system/run.py"
"doctor|n|fast full|python3 $here/doctor/run.py"
"datalayer|n|full|$here/datalayer.sh $APP"
"ui-geometry|w|fast full|$here/ui/run.sh screens"
"ui-geometry-sweep|w|full|$here/ui/run.sh sweep"
"app|w|fast full|$here/app/run.sh"
"flows-fast|w|fast|python3 $here/flows/run.py coins restore"
"flows|w|full|python3 $here/flows/run.py"
"app-smoke|w|full|$here/app/smoke.sh"
"panic|w|full|$here/flows/panic.sh"
"world-gen|w|full|$here/world/gen.sh"
)

wanted() { # tiers
	case " $1 " in *" $tier "*) ;; *) return 1;; esac
	[ -z "$only" ] && return 0
	for w in ${only//,/ }; do case "$name" in *"$w"*) return 0;; esac; done
	return 1
}

run_gate() { # name command
	local name=$1 cmd=$2 t0 t1
	t0=$(date +%s.%N)
	timeout 1800 bash -c "$cmd" > "$out/$name.out" 2>&1
	echo $? > "$out/$name.code"
	t1=$(date +%s.%N)
	echo "$t1 - $t0" | LC_ALL=C bc > "$out/$name.secs"
}

rm -f "$out"/*.code "$out"/*.secs
lane_n=(); lane_w=()
for g in "${GATES[@]}"; do
	IFS='|' read -r name lane tiers cmd <<< "$g"
	wanted "$tiers" || continue
	if [ "$lane" = w ]; then lane_w+=("$name|$cmd"); else lane_n+=("$name|$cmd"); fi
done
names=()
t_all=$(date +%s)
( for g in "${lane_w[@]}"; do run_gate "${g%%|*}" "${g#*|}"; done ) &
( # the no-window lane: up to 3 at a time
	for g in "${lane_n[@]}"; do
		while [ "$(jobs -rp | wc -l)" -ge 3 ]; do sleep 0.3; done
		run_gate "${g%%|*}" "${g#*|}" &
	done
	wait
) &
wait
base=$here/BASELINE-ALL.txt
touch "$base"
newbase=$(mktemp)
printf '%-20s %-8s %7s  %s\n' GATE STATUS SECONDS RESULT
bad=0
for g in "${lane_n[@]}" "${lane_w[@]}"; do
	name=${g%%|*}
	code=$(cat "$out/$name.code" 2>/dev/null || echo 99)
	secs=$(cat "$out/$name.secs" 2>/dev/null || echo 0); secs=${secs%%.*}; secs=${secs:-0}
	# the result line: the last line that carries a verdict word or a number; refcache/cargo chatter is not in stdout
	line=$(grep -v '^refcache hit\|^warning\|^$' "$out/$name.out" | tail -n 1 | cut -c1-110)
	old=$(grep -m1 "^$name	" "$base" | cut -f2-)
	if [ "$code" != 0 ]; then st=FAIL; bad=1
	elif [ -z "$old" ]; then st=NEW
	elif [ "$old" = "$line" ]; then st=OK
	else st=CHANGED; fi
	printf '%-20s %-8s %7s  %s\n' "$name" "$st" "$secs" "$line"
	[ "$st" = CHANGED ] && printf '%-20s %-8s %7s  was: %s\n' "" "" "" "$old"
	[ "$code" = 0 ] && printf '%s\t%s\n' "$name" "$line" >> "$newbase"
done
if [ $record = 1 ]; then
	# keep the lines of gates that were not part of this run
	{ grep -v -F -f <(cut -f1 "$newbase" | sed 's/$/\t/') "$base"; cat "$newbase"; } | sort > "$base.tmp" && mv "$base.tmp" "$base"
	echo "baseline updated: $base"
fi
rm -f "$newbase"
echo "total $(( $(date +%s) - t_all )) s ($tier tier)"
exit $bad
