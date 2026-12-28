"""Builds the Forge cloaks: stencil prints (relief.py, ink.py), pixel scenes (pixels.py, pixels2.py; with the mark: marks.py; memes.py) or path traced drafts (scenes.py in Blender) -> cape GIFs.

    python tools/cosmetics/forge/make.py [--reuse] [cloak ...]

Needs Blender 4.5+ on PATH and numpy, scipy, pillow, imagequant. Writes server/cosmetics-seed/capes/<id>.gif and
build/cape-previews/forge-<id>.png; --reuse keeps already rendered frames (build/forge/render).
"""
import subprocess
import sys
from multiprocessing import Pool
from pathlib import Path

import imagequant
import numpy as np
from PIL import Image
from scipy import ndimage

import prep
import ink as solo
import marks
import memes
import pixels
import pixels2  # noqa: F401  (adds its scenes to pixels.ART)
import relief
import special
import vanilla

ROOT = Path(__file__).resolve().parents[3]
WORK = ROOT / "build/forge"
SEED = ROOT / "server/cosmetics-seed/capes"
PREVIEW = ROOT / "build/cape-previews"
FRAMES, DELAY_MS, PX = 48, 60, 32
MAX_BYTES = 8_000_000   # RemoteCapeCache refuses more than 8 MB

# id: (simulation, lens bloom, lining colour, lining mark colour)
CLOAKS = {
	"longsword": (None, 0.0, "#060606", "#1a1a1a"),
	"viper": (None, 0.0, "#060606", "#1a1a1a"),
	"thorn": ("burn", 0.0, "#060606", "#1a1a1a"),
	"bloom": (None, 0.0, "#060606", "#1a1a1a"),
	"reaper": (None, 0.0, "#060606", "#1a1a1a"),
	"koi": (None, 0.0, "#060606", "#1a1a1a"),
	"torii": (None, 0.0, "#060606", "#1a1a1a"),
	"pierced": (None, 0.0, "#060606", "#1a1a1a"),
	"kitsune": (None, 0.0, "#fbfaf8", "#e4e2dc"),
	"sakura": (None, 0.0, "#fbfaf8", "#e4e2dc"),
	"ace": (None, 0.0, "#fbfaf8", "#e4e2dc"),
	"wave": (None, 0.0, "#fbfaf8", "#e4e2dc"),
	"katana": (None, 0.0, "#fbfaf8", "#e4e2dc"),
	"blackcat": (None, 0.0, "#fbfaf8", "#e4e2dc"),
	"medusa": (None, 0.0, "#070c20", "#0b1230"),
	"eightball": (None, 0.0, "#fbfaf8", "#e4e2dc"),
	"echo": (None, 0.0, "#060606", "#1a1a1a"),
	"drip": (None, 0.0, "#fbfaf8", "#e4e2dc"),
	# pixel scenes: mark = cloth, so the inside stays plain
	"alley": (None, 0.0, "#0c0820", "#0c0820"),
	"lake": (None, 0.0, "#170b22", "#170b22"),
	"campfire": (None, 0.0, "#0b1026", "#0b1026"),
	"pagoda": (None, 0.0, "#1c1540", "#1c1540"),
	"lighthouse": (None, 0.0, "#0e2630", "#0e2630"),
	"falls": (None, 0.0, "#12302c", "#12302c"),
	"ringworld": (None, 0.0, "#120b30", "#120b30"),
	"viaduct": (None, 0.0, "#22285c", "#22285c"),
	"cabin": (None, 0.0, "#0a1433", "#0a1433"),
	"wreck": (None, 0.0, "#0d2856", "#0d2856"),
	"outrun": (None, 0.0, "#170a38", "#170a38"),
	"titanic": (None, 0.0, "#0e2046", "#0e2046"),
	"lofi": (None, 0.0, "#2a1a3e", "#2a1a3e"),
	"samurai": (None, 0.0, "#33282e", "#33282e"),
	"balloons": (None, 0.0, "#8f3434", "#8f3434"),
	"skyland": (None, 0.0, "#3f7fd0", "#3f7fd0"),
	"glowwood": (None, 0.0, "#06202c", "#06202c"),
	"caravan": (None, 0.0, "#8c483c", "#8c483c"),
	"volcano": (None, 0.0, "#1a1030", "#1a1030"),
	"galleon": (None, 0.0, "#0e1c54", "#0e1c54"),
	"sundown": (None, 0.0, "#431a6c", "#6b2a86"),
	"peaks": (None, 0.0, "#142a66", "#1e4488"),
	"blossom": (None, 0.0, "#ffd6dc", "#ffb6ca"),
	"pines": (None, 0.0, "#0c3a3c", "#14524c"),
	"molten": (None, 0.0, "#240b12", "#5e1618"),
	"lagoon": (None, 0.0, "#0c4c74", "#1684a4"),
	"skyline": (None, 0.0, "#0e1848", "#1a2a6c"),
	"nightfall": (None, 0.0, "#24165c", "#3c2280"),
	"autumn": (None, 0.0, "#dc7c34", "#f4ac50"),
	"daydream": (None, 0.0, "#4cacf4", "#94d4fc"),
	"money": (None, 0.0, "#060606", "#1a1a1a"),
	"nyan": (None, 0.0, "#0c3468", "#184c8c"),
	"stonks": (None, 0.0, "#fbfaf8", "#e4e2dc"),
	"deal": (None, 0.0, "#fbfaf8", "#e4e2dc"),
	"fine": (None, 0.0, "#060606", "#1a1a1a"),
	"blush": (None, 0.0, "#060606", "#1a1a1a"),
	"bongo": (None, 0.0, "#060606", "#1a1a1a"),
	"capybara": (None, 0.0, "#fbfaf8", "#e4e2dc"),
	"reverse": (None, 0.0, "#fbfaf8", "#e4e2dc"),
	"booster2": (None, 0.0, "#060606", "#1a1a1a"),
	"neon2": (None, 0.0, "#060606", "#1a1a1a"),
	"lucky2": (None, 0.0, "#060606", "#1a1a1a"),
	"creeper": (None, 0.0, "#0a1f10", "#0a1f10"),
	"enderman": (None, 0.0, "#120a1c", "#120a1c"),
	"heart": (None, 0.0, "#22070a", "#22070a"),
	"wither": (None, 0.0, "#14161d", "#14161d"),
	"diamond": (None, 0.0, "#062a2e", "#062a2e"),
	**{f"staff2_{c}": (None, 0.0, "#060606", "#1a1a1a") for c in ("red", "green", "yellow", "orange", "purple", "blue", "aqua", "pink")},
	"totality": (None, 0.15, "#080706", "#1c1813"),
	"mercury": ("liquid", 0.0, "#070708", "#17181b"),
	"razorwire": (None, 0.0, "#0a0304", "#2a0a0f"),
	"shatter": (None, 0.12, "#0b0204", "#2e0810"),
	"wraith": ("smoke", 0.0, "#070708", "#18181b"),
	"frostbane": (None, 0.30, "#04070b", "#0f1c2a"),
}

PRINTS = (*relief.ART, *solo.ART, *pixels.ART, *marks.ART, *memes.ART, *special.ART, *vanilla.ART)   # the rest are unreviewed Blender drafts


def rgb(v):
	return tuple(int(v[i:i + 2], 16) for i in (1, 3, 5))


def lining(base, ink):
	"""Inside of the cloak: small tonal Velo marks."""
	w, h = 10 * PX, 16 * PX
	m = np.zeros((h, w), np.float32)
	for row in range(-1, 9):
		for k in range(-1, 5):
			m = np.maximum(m, prep.raster((w, h), 1.25 * PX, (k * 2.9 + (row % 2) * 1.45 + 0.7) * PX, (row * 2.05 + 0.8) * PX))
	a, b = np.array(rgb(base)), np.array(rgb(ink))
	return Image.fromarray((a + (b - a) * m[..., None]).round().astype(np.uint8))


def finish(path, bloom):
	"""Lens bloom from the brightest parts only, then down to texture size."""
	a = np.asarray(Image.open(path).convert("RGB"), np.float32) / 255
	if bloom:
		hot = np.clip(a - 0.72, 0, 1) / 0.28 * a
		halo = sum(ndimage.gaussian_filter(hot, (s, s, 0)) * k for s, k in ((4, 0.7), (14, 0.7), (42, 0.6)))
		a = 1 - (1 - a) * (1 - np.clip(halo * bloom, 0, 1))
	return Image.fromarray((a * 255).round().astype(np.uint8)).resize((10 * PX, 16 * PX), Image.BOX)


def to_texture(face, inside, plain=False):
	"""Outside + inside art -> the 64 x 32 cape layout; every edge continues the art next to it, or keeps the colour of the cloth if plain."""
	tex = Image.new("RGB", (64 * PX, 32 * PX), face.getpixel((0, 0)) if plain else 0)
	w, h = face.size
	tex.paste(face, (PX, PX))
	tex.paste(inside, (12 * PX, PX))
	if plain:
		return tex
	flip, flop = Image.FLIP_LEFT_RIGHT, Image.FLIP_TOP_BOTTOM
	tex.paste(face.crop((0, 0, PX, h)).transpose(flip), (0, PX))
	tex.paste(face.crop((w - PX, 0, w, h)).transpose(flip), (11 * PX, PX))
	tex.paste(face.crop((0, 0, w, PX)).transpose(flop), (PX, 0))
	tex.paste(face.crop((0, h - PX, w, h)).transpose(flop), (11 * PX, 0))
	return tex


def quantise(frames):
	"""One palette for the whole loop and no dithering, so still areas never shimmer."""
	w, h = frames[0].size
	pick = frames[::4]
	strip = Image.new("RGB", (w, h * len(pick)))
	for i, f in enumerate(pick):
		strip.paste(f, (0, i * h))
	pal = imagequant.quantize_pil_image(strip, dithering_level=0.0, max_colors=255)
	return [f.quantize(palette=pal, dither=Image.Dither.NONE) for f in frames]


def traced(name, sim, bloom, reuse):
	shots = [WORK / "render" / name / f"{i:03d}.png" for i in range(FRAMES)]
	todo = [i for i, p in enumerate(shots) if not (reuse and p.exists())]
	if todo:
		if sim and not reuse:
			getattr(prep, sim)()
		subprocess.run(["blender", "-b", "--factory-startup", "--python-exit-code", "3", "-P", str(Path(__file__).with_name("scenes.py")),
		                "--", name, ",".join(map(str, todo))], check=True, stdout=subprocess.DEVNULL)
	return [finish(p, bloom) for p in shots]


def make(name, reuse):
	sim, bloom, base, ink = CLOAKS[name]
	count = vanilla.N if name in vanilla.ART else FRAMES
	if name in PRINTS:
		if sim and not (reuse and (WORK / f"{sim}_{FRAMES - 1:03d}.npy").exists()):
			getattr(prep, sim)()
		with Pool(6) as pool:
			faces = pool.starmap(next(m for m in (solo, pixels, marks, memes, special, vanilla, relief) if name in m.ART).frame, [(name, i) for i in range(count)], chunksize=8)
	else:
		faces = traced(name, sim, bloom, reuse)
	inside = lining(base, ink)
	textures = [to_texture(f, inside, name in solo.ART and not hasattr(solo.ART[name], "EDGE")) for f in faces]
	if name in vanilla.ART:                                    # twice the frames, a quarter of the pixels
		textures = [t.resize((32 * PX, 16 * PX), Image.NEAREST) for t in textures]
	frames = quantise(textures)
	path = SEED / f"{name}.gif"
	frames[0].save(path, save_all=True, append_images=frames[1:], duration=DELAY_MS, loop=0, disposal=1, optimize=False)
	PREVIEW.mkdir(parents=True, exist_ok=True)
	sheet = Image.new("RGB", (8 * 330, 520), (40, 40, 46))
	for i in range(8):
		sheet.paste(faces[i * count // 8], (i * 330 + 5, 4))
	sheet.save(PREVIEW / f"forge-{name}.png")
	size = path.stat().st_size
	print(f"{name}: {size // 1024} KB{'  TOO BIG' if size > MAX_BYTES else ''}", flush=True)


if __name__ == "__main__":
	WORK.mkdir(parents=True, exist_ok=True)
	if not (WORK / "logo.npz").exists():
		prep.logo()
	for cloak in [a for a in sys.argv[1:] if not a.startswith("--")] or PRINTS:
		make(cloak, "--reuse" in sys.argv)
