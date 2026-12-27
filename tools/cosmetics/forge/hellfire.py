"""Hellfire: the mark itself is the burning thing. Metal and flames share one heat scale and one colour ramp."""
import re

import numpy as np
from PIL import Image, ImageDraw
from scipy import ndimage

import prep

W, H, S, N = 640, 1024, 3, 48
AT = (W * 0.86, W / 2, H * 0.61875)


def facets():
	"""Coverage of the mark and of its light bevel halves, from the exact brand file."""
	svg = (prep.ROOT / "design/brand/velo-logo.svg").read_text()
	num = lambda s: [tuple(map(float, q.split(","))) for q in s.split()]
	clips = {a: num(b) for a, b in re.findall(r'id="(s\d)"><polygon points="([^"]+)"', svg)}

	def ras(poly):
		im = Image.new("L", (W * S, H * S))
		w, cx, cy = AT
		ImageDraw.Draw(im).polygon([(((x - 250) / 485.7 * w + cx) * S, ((y - 250) / 485.7 * w + cy) * S) for x, y in poly], fill=255)
		return np.asarray(im) > 0
	lit = np.zeros((H * S, W * S), bool)
	for a, c in re.findall(r'<polygon points="([^"]+)" fill="#ee243e" clip-path="url\(#(s\d)\)"', svg):
		lit |= ras(num(a)) & ras(clips[c])
	return prep.raster((W, H), *AT), lit.reshape(H, S, W, S).mean((1, 3)).astype(np.float32)


def ramp(x):
	"""Heat 0..1 -> ember red, orange, yellow-white (display values)."""
	at = [0, 0.12, 0.30, 0.50, 0.70, 0.86, 1.0]
	c = np.array([(0, 0, 0), (26, 3, 2), (122, 14, 4), (222, 52, 8), (255, 128, 24), (255, 205, 92), (255, 246, 214)]) / 255
	return np.stack([np.interp(x, at, c[:, k]) for k in range(3)], -1)


FULL, LIT = facets()
INNER = np.clip(ndimage.distance_transform_edt(FULL > 0.5) / 26, 0, 1)
GRAIN = [np.tile(prep.noise((512, W), s, 60 + s), (2, 1)) for s in (4, 16, 44)]
CRUST = np.tile(1 - np.clip(np.abs(prep.noise((512, W), 9, 5)) * 5, 0, 1), (2, 1))
EMBERS = [tuple(np.random.default_rng(90 + i).random(6)) for i in range(26)]


def frame(i):
	t = i / N
	fire = np.load(prep.OUT / f"fire_{i:03d}.npy").astype(np.float32)
	fire = np.clip(ndimage.zoom(fire, 1.6, order=3), 0, 1.4)
	y = np.arange(H)[:, None] / H
	top, bottom = 0.44, 0.80
	k = np.clip((y - top) / (bottom - top), 0, 1)
	near = np.clip(ndimage.gaussian_filter(FULL, 12) * 1.4, 0, 1)
	calm = 1 - 0.72 * near * np.clip(k * 14, 0, 1)   # burns low inside the mark, so its shape stays clear
	flames = ramp(np.clip(np.minimum(fire, 1.0) * (0.40 + 0.36 * np.clip((y - 0.05) / 0.36, 0, 1)) * calm, 0, 1))
	# the metal: hottest at the top where it burns, cooling to ember red at the tip; heat crawls upwards through it
	move = lambda g, n: np.roll(g, -round(512 * n * t), 0)
	heat = 0.90 - 0.40 * k + 0.045 * move(GRAIN[1], 1) + 0.05 * move(GRAIN[2], 1) + 0.018 * GRAIN[0]
	heat = heat - 0.20 * (1 - LIT) - 0.05 * CRUST * (0.4 + k) + 0.06 * (1 - INNER)
	metal = ramp(np.clip(heat, 0, 1))
	lick = ramp(np.clip(fire * 0.55, 0, 1)) * np.clip(1 - k * 5, 0, 1)[..., None] * 0.45
	metal = 1 - (1 - metal) * (1 - lick)
	a = flames * (1 - FULL[..., None]) + metal * FULL[..., None]
	d = Image.new("L", (W * 2, H * 2))
	p = ImageDraw.Draw(d)
	for x, q, r, sw, ph, b in EMBERS:
		u = (q + t) % 1
		ex, ey, r = (x + 0.05 * np.sin(6.2832 * (2 * u + ph))) * W * 2, (1.02 - 1.05 * u) * H * 2, 2.0 + 2.6 * r
		p.ellipse([ex - r, ey - r * 1.8, ex + r, ey + r * 1.8], fill=int(255 * (0.35 + 0.65 * b) * min(1, 3 * (1 - u))))
	e = np.asarray(d.resize((W, H), Image.BOX), np.float32)[..., None] / 255 * (1 - FULL[..., None])
	a = a + (np.array([1, 0.55, 0.16]) - a) * e
	glow = np.clip(a - 0.35, 0, 1) * a
	halo = sum(ndimage.gaussian_filter(glow, (s, s, 0)) * w for s, w in ((6, 0.22), (24, 0.24), (70, 0.22)))
	a = 1 - (1 - a) * (1 - np.clip(halo * np.array([1, 0.55, 0.35]), 0, 1))
	return Image.fromarray((a.clip(0, 1) * 255).round().astype(np.uint8)).resize((320, 512), Image.BOX)
