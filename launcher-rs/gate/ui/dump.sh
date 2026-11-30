#!/bin/bash
# usage: gate/ui/dump.sh <corpus.json> <out dir>   (the Java side of the geometry gate; DUMP_DEBUG=1 walks into skins)
here=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$2"
[ -n "${DUMP_DEBUG:-}" ] && export DUMP_ENV="env DUMP_DEBUG=1"
exec "$here/kwin-java.sh" "$here/DumpUi.java" "$(realpath "$1")" "$(realpath -m "$2")"
