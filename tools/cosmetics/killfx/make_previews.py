#!/usr/bin/env python3
"""Offline previews of the voxel kill effects, no game and no launcher: compiles the plain-Java effects with KillShot.java
(a small software rasterizer over the 1.8.9 mesh builder), renders 30 fps frames in two views and packs them into
tools/cosmetics/killfx/preview/killfx_<id>_preview.gif (720x360, looping) plus contact_sheet.png (six moments per effect).

    python3 tools/cosmetics/killfx/make_previews.py [colour] [id,id,...]

With a colour (1-9 the picker's palette, 10 rainbow) only contact_sheet_c<colour>.png is written - a recolour check.
"""
import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
OUT = HERE / "preview"
JAVA = Path("/usr/lib/jvm/java-25-amazon-corretto/bin")
# id, name, the contact sheet's moments (seconds in)
FX = [("voxelbreak", "Voxel Break", [0.0, 0.13, 0.3, 0.6, 1.1, 1.75]), ("lineclear", "Line Clear", [0.15, 0.4, 0.7, 0.98, 1.3, 1.6]),
      ("cuberocket", "Block Rocket", [0.12, 0.4, 0.68, 0.95, 1.4, 1.8]), ("gg", "GG", [0.08, 0.25, 0.6, 1.2, 1.55, 1.85]),
      ("vortex", "Cube Vortex", [0.05, 0.45, 0.85, 1.25, 1.52, 1.75])]
FX += [("nuke", "Pixel Nuke", [0.2, 0.45, 0.8, 1.2, 1.7, 2.2]), ("hellfire", "Hellfire", [0.12, 0.3, 0.6, 1.0, 1.5, 1.8]),
       ("maneater", "Man-Eater", [0.1, 0.25, 0.4, 0.53, 1.0, 1.6]), ("tsunami", "Tidal Wave", [0.15, 0.35, 0.55, 0.72, 0.95, 1.3]),
       ("combo", "Blade Combo", [0.1, 0.24, 0.4, 0.68, 0.78, 0.88]), ("bonk", "Bonk", [0.2, 0.35, 0.42, 0.7, 0.92, 1.4]),
       ("zapped", "Zapped", [0.2, 0.4, 0.47, 0.8, 1.1, 1.4]), ("abducted", "Abducted", [0.15, 0.4, 0.8, 1.2, 1.75, 2.1]),
       ("highscore", "High Score", [0.12, 0.35, 0.72, 0.9, 1.2, 1.6]), ("ascended", "Ascended", [0.1, 0.4, 0.8, 1.2, 1.6, 2.0])]
FX += [("samurai", "Samurai", [0.08, 0.22, 0.38, 0.62, 0.85, 1.5]),
       ("sevens", "Lucky Sevens", [0.15, 0.4, 0.8, 1.0, 1.4, 2.0]),
       ("shark", "Shark Bite", [0.05, 0.12, 0.3, 0.5, 0.86, 1.1]),
       ("swordrain", "Sword Rain", [0.1, 0.3, 0.6, 0.77, 0.86, 1.2]),
       ("volcano", "Volcano", [0.15, 0.35, 0.48, 0.8, 1.3, 1.9]),
       ("kraken", "Kraken", [0.08, 0.2, 0.5, 0.8, 0.95, 1.5]),
       ("fireworks", "Pixel Fireworks", [0.2, 0.45, 0.65, 0.9, 1.45, 1.75])]
CELL = 300


def main():
    colour = sys.argv[1] if len(sys.argv) > 1 else "0"
    suffix = "" if colour == "0" else f"_c{colour}"
    global FX
    if len(sys.argv) > 2:
        FX = [fx for fx in FX if fx[0] in sys.argv[2].split(",")]
    OUT.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory() as work:
        mod = ROOT / "src/client/java/net/veloclient/velo/client/cosmetics"
        subprocess.run([JAVA / "javac", "-nowarn", "-d", f"{work}/classes", mod / "aura/AuraEffects.java", mod / "killfx/KillFxEffects.java",
                        ROOT / "legacy/src/main/java/net/veloclient/legacy/cosmetics/AuraMesh.java", HERE / "KillShot.java"], check=True)
        subprocess.run([JAVA / "java", "-Djava.awt.headless=true", "-cp", f"{work}/classes", "net.veloclient.legacy.cosmetics.KillShot",
                        ROOT / "src/client/resources/assets/velo-client/textures/cosmetics/aura/atlas.png", f"{work}/frames", ",".join(f[0] for f in FX), colour],
                       check=True)
        try:
            font = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 15)
            small = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", 11)
        except OSError:
            font = small = ImageFont.load_default()
        sheet = Image.new("RGB", (CELL * 6, CELL * len(FX)), (19, 20, 25))
        d = ImageDraw.Draw(sheet)
        for row, (fid, name, times) in enumerate(FX):
            frames = [Image.open(f).convert("RGB") for f in sorted(Path(work, "frames", fid + suffix).glob("f*.png"))]
            if not suffix:
                pal = [f.quantize(colors=96, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE) for f in frames]
                pal[0].save(OUT / f"killfx_{fid}_preview.gif", save_all=True, append_images=pal[1:], duration=33, loop=0, disposal=1)
            for k, t in enumerate(times):
                # the frames start 0.3 s before the kill
                f = frames[min(len(frames) - 1, round((t + 0.3) * 30))]
                side = f.size[1]
                sheet.paste(f.crop((0, 0, side, side)).resize((CELL, CELL), Image.LANCZOS), (k * CELL, row * CELL))
                d.text((k * CELL + 8, row * CELL + CELL - 18), f"{t:.2f} s", fill=(150, 155, 170), font=small)
            d.text((10, row * CELL + 8), name, fill=(240, 240, 245), font=font)
        sheet.save(OUT / f"contact_sheet{suffix}.png")
        print("written to", OUT)


if __name__ == "__main__":
    main()
