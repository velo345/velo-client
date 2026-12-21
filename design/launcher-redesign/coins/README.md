# Render the Velo store bundles

Run from the launcher-redesign directory with Blender, Python and Pillow installed.
The wood, leather roughness and Studio Small 09 lighting are [CC0 assets from Poly Haven](https://polyhaven.com/license).
The coin and its relief are meshes built by the script.

```bash
cache="$HOME/.cache/velo-coinpacks"
mkdir -p "$cache"
base=https://dl.polyhaven.org/file/ph-assets
curl -fsSL "$base/HDRIs/hdr/1k/studio_small_09_1k.hdr" -o "$cache/studio.hdr"
for name in fine_grained_wood rosewood_veneer1 leather_red_02; do
    url="$base/Textures/jpg/1k/$name/$name"
    curl -fsSL "${url}_rough_1k.jpg" -o "$cache/${name}_r.jpg"
    if [ "$name" != leather_red_02 ]; then
        curl -fsSL "${url}_diff_1k.jpg" -o "$cache/${name}_d.jpg"
    fi
done
blender -b -P coins/packs.py -- "$cache" 36
python3 - "$cache" <<'PY'
from pathlib import Path
import sys
from PIL import Image
for name in ('pouch', 'crate', 'chest', 'vault'):
    im = Image.open(Path(sys.argv[1]) / f'{name}.png')
    l, t, r, b = im.getbbox()
    assert min(l, t, im.width-r, im.height-b) >= 8, name
    im = im.crop((l-8, t-8, r+8, b+8))
    im.thumbnail((720, 560), Image.Resampling.LANCZOS)
    im.save(f'assets/pack_{name}.webp', quality=95, method=6)
PY
```
