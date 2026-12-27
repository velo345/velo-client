#!/usr/bin/env python3
"""Offline previews of the block-model auras, no game and no launcher: compiles AuraEffects with AuraShot.java (a software
rasterizer over the 1.8.9 mesh builder) and writes <id>.gif per aura plus sheet.png into the output folder.

    python3 tools/cosmetics/voxelaura/make_previews.py OUT [ids] [colour] [seconds] [aura size] [walk]

ids: comma separated, "all" for every one. colour: 0 own, 1-9 the picker's palette, 10 rainbow. walk: blocks per second.
"""
import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
JAVA = Path("/usr/lib/jvm/java-25-amazon-corretto/bin")
IDS = "bees,coaster,library,hearts,bubbles,reef,blaze,snowflakes,gems,wyrm,armory,monarchs,imperial,jukebox,levelup," \
    "wildfire,riptide,overgrowth,voltage,spiritfire,crescent,cyclone,shade,frostbite,starburst,sakura," \
    "blackhole,planets,nebula,nightwing,jellyfish,phoenix,glitch,sharks,arcade,tempest"
SIZE = 400


def main():
    args = sys.argv[1:] + [None] * 6
    out = Path(args[0])
    ids = (IDS if args[1] in (None, "all") else args[1]).split(",")
    out.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as work:
        subprocess.run([JAVA / "javac", "-nowarn", "-d", f"{work}/c", ROOT / "src/client/java/net/veloclient/velo/client/cosmetics/aura/AuraEffects.java",
                        ROOT / "legacy/src/main/java/net/veloclient/legacy/cosmetics/AuraMesh.java", HERE / "AuraShot.java"], check=True)
        jobs = [subprocess.Popen([JAVA / "java", "-Djava.awt.headless=true", "-cp", f"{work}/c", "net.veloclient.legacy.cosmetics.AuraShot",
                                  ROOT / "src/client/resources/assets/velo-client/textures/cosmetics/aura/atlas.png", f"{work}/f", i, args[2] or "0", str(SIZE), args[3] or "6",
                                  args[4] or "1", args[5] or "0"]) for i in ids]
        if any(j.wait() for j in jobs):
            sys.exit("a preview failed")
        cols = 3
        sheet = Image.new("RGB", (cols * 2 * SIZE, -(-len(ids) // cols) * SIZE))
        draw = ImageDraw.Draw(sheet)
        for n, i in enumerate(ids):
            frames = [Image.open(f).convert("RGB") for f in sorted(Path(work, "f", i).glob("f*.png"))]
            pal = [f.quantize(colors=128, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE) for f in frames]
            pal[0].save(out / f"{i}.gif", save_all=True, append_images=pal[1:], duration=40, loop=0)
            at = (n % cols * 2 * SIZE, n // cols * SIZE)
            sheet.paste(frames[len(frames) // 2], at)
            draw.text((at[0] + 8, at[1] + 8), i, fill=(240, 240, 245))
        sheet.save(out / "sheet.png")


if __name__ == "__main__":
    main()
