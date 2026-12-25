#!/bin/bash
# Gathers every preview of the pixel/Blockbench cosmetics batch into one sorted folder for the owner to look through.
# Re-run any time: it mirrors the agents' preview folders (new and changed files come over, removed ones go).
#   tools/cosmetics/collect_previews.sh [target]     default: ~/Dokumente/VSCode/pixel-collection
set -euo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
OUT=${1:-$HOME/Dokumente/VSCode/pixel-collection}
sync() { # <name> <source dir> [rsync filters...]
	local name=$1 src=$2; shift 2
	[ -d "$src" ] || return 0
	mkdir -p "$OUT/$name"
	rsync -a --delete --prune-empty-dirs "$@" --include='*/' --include='*.png' --include='*.gif' --include='*.jpg' --include='*.webp' --exclude='*' "$src"/ "$OUT/$name"/
}
sync "1 Wings" "$REPO/tools/cosmetics/blockwings/preview"
sync "2 Auras" "$HOME/.cache/velo-trailer-work/aura-voxel"
sync "3 Cloaks" "$REPO/build/cape-previews/scenery"
sync "4 Headwear + Back items" "$REPO/tools/cosmetics/blockwear/preview"
sync "5 Pets" "$REPO/tools/cosmetics/blockpets/preview"
sync "6 Shields" "$REPO/tools/cosmetics/shields/preview"
sync "8 Kill effects" "$REPO/tools/cosmetics/killfx/preview"
for d in "$REPO/tools/cosmetics/emotes/work/pv" "$REPO/tools/cosmetics/emotes/preview"; do
	if [ -d "$d" ]; then sync "7 Emotes" "$d"; fi
done
{
	echo "Pixel collection - previews of the new cosmetics (all still 'testing', nothing is live)"
	echo "Updated: $(date '+%Y-%m-%d %H:%M')   refresh with: tools/cosmetics/collect_previews.sh"
	echo
	echo "Start with the overview sheet in each folder:"
	for f in "$OUT"/*/; do
		n=$(basename "$f")
		sheets=$(cd "$f" && ls 2>/dev/null | grep -iE 'contact|compar|reference|sheet' | tr '\n' ' ' || true)
		echo "  $n: $(find "$f" -type f | wc -l) files   overview: ${sheets:-none yet}"
	done
} > "$OUT/README.txt"
cat "$OUT/README.txt"
