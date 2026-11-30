#!/usr/bin/env python3
"""Contact sheet: sheet.py out.png dirA [dirB ...] [--only name,name] : every PNG name once, one column per directory."""
import sys, os
from PIL import Image, ImageDraw
args = sys.argv[1:]
only = None
if "--only" in args:
    i = args.index("--only"); only = args[i + 1].split(","); del args[i:i + 2]
out, dirs = args[0], args[1:]
names = sorted(n for n in os.listdir(dirs[0]) if n.endswith(".png") and (only is None or n[:-4] in only))
cols = 4 if len(dirs) == 1 else 2
cell = 0
imgs = []
for n in names:
    row = [Image.open(os.path.join(d, n)).convert("RGBA") if os.path.exists(os.path.join(d, n)) else None for d in dirs]
    imgs.append(row)
cw = max(i.width for r in imgs for i in r if i) + 4
ch = max(i.height for r in imgs for i in r if i) + 16
per_row = max(1, cols // len(dirs)) if len(dirs) < cols else 1
per_row = 4 // len(dirs) if len(dirs) <= 4 else 1
per_row = max(per_row, 1)
rows = (len(names) + per_row - 1) // per_row
sheet = Image.new("RGBA", (cw * len(dirs) * per_row, ch * rows), (70, 70, 80, 255))
d = ImageDraw.Draw(sheet)
for k, (n, row) in enumerate(zip(names, imgs)):
    bx, by = (k % per_row) * cw * len(dirs), (k // per_row) * ch
    d.text((bx + 2, by + 1), n[:-4], fill=(255, 255, 255, 255))
    for j, im in enumerate(row):
        if im:
            tile = Image.new("RGBA", im.size, (40, 40, 40, 255)); tile.alpha_composite(im)
            sheet.paste(tile, (bx + j * cw, by + 14))
sheet.convert("RGB").save(out)
print(out, sheet.size)
