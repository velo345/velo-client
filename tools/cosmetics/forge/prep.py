"""Numpy side of the Forge cloaks: the chiselled logo field, fluid simulations and liquid metal, written to build/forge."""
import math
import re
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw
from scipy import ndimage

ROOT = Path(__file__).resolve().parents[3]
OUT = ROOT / "build/forge"
TAU = 2 * math.pi


def outlines():
	svg = (ROOT / "design/brand/velo-logo.svg").read_text()
	return [(np.array([[float(v) for v in q.split(",")] for q in p.split()]) - 250) / 485.7
	        for p in re.findall(r'<polygon points="([^"]+)" fill="#c60f2a"/>', svg)]


def raster(size, width, cx, cy, ss=4):
	"""Antialiased mark (0..1) of {width} px centred on cx, cy in a (w, h) image."""
	im = Image.new("L", (size[0] * ss, size[1] * ss))
	d = ImageDraw.Draw(im)
	for p in outlines():
		d.polygon([((x * width + cx) * ss, (y * width + cy) * ss) for x, y in p], fill=255)
	return np.asarray(im.resize(size, Image.BOX), np.float32) / 255


def logo(res=1100, top=0.41):
	h = int(res * top * 2)
	im = raster((res, h), res, res / 2, h / 2, 3)
	big = raster((res * 2, h * 2), res * 2, res, h, 2) > 0.5
	d = ndimage.distance_transform_edt(big)[::2, ::2] / (2 * res)
	d = ndimage.gaussian_filter(d, 2.2)
	np.savez_compressed(OUT / "logo.npz", h=d.astype(np.float32), mask=im > 0.5, top=top)


# ---- 2D fluid (stable fluids, periodic solve, MacCormack-ish sharpening through vorticity) ----

class Fluid:
	def __init__(self, w, h):
		self.w, self.h = w, h
		self.u = np.zeros((h, w), np.float32)
		self.v = np.zeros((h, w), np.float32)
		ky = np.fft.fftfreq(h)[:, None] * TAU
		kx = np.fft.rfftfreq(w)[None] * TAU
		self.k = (kx, ky, np.maximum(kx * kx + ky * ky, 1e-9))
		self.gy, self.gx = np.mgrid[0:h, 0:w].astype(np.float32)

	def back(self, dt):
		mx, my = self.gx - dt * self.u * 0.5, self.gy - dt * self.v * 0.5
		um = ndimage.map_coordinates(self.u, (my, mx), order=1, mode="nearest")
		vm = ndimage.map_coordinates(self.v, (my, mx), order=1, mode="nearest")
		return self.gy - dt * vm, self.gx - dt * um

	def advect(self, f, at, order=1):
		return ndimage.map_coordinates(f, at, order=order, mode="constant", prefilter=order > 1).astype(np.float32)

	def swirl(self, amount, dt):
		w = np.gradient(self.v, axis=1) - np.gradient(self.u, axis=0)
		gy, gx = np.gradient(ndimage.gaussian_filter(np.abs(w), 1.5))
		n = np.sqrt(gx * gx + gy * gy) + 1e-4
		self.u += dt * amount * gy / n * w
		self.v -= dt * amount * gx / n * w

	def project(self, solid=None):
		if solid is not None:
			self.u *= 1 - solid
			self.v *= 1 - solid
		kx, ky, k2 = self.k
		U, W = np.fft.rfft2(self.u), np.fft.rfft2(self.v)
		d = (U * kx + W * ky) / k2
		self.u = np.fft.irfft2(U - d * kx, (self.h, self.w)).astype(np.float32)
		self.v = np.fft.irfft2(W - d * ky, (self.h, self.w)).astype(np.float32)


def loop(frames, n):
	"""Crossfades the tail beyond n frames into the start, so frame n runs into frame 0."""
	over = len(frames) - n
	out = [f.copy() for f in frames[:n]]
	for i in range(over):
		k = (i + 1) / (over + 1)
		out[i] = np.sqrt(frames[i] ** 2 * k + frames[n + i] ** 2 * (1 - k))
	return out


def noise(shape, sigma, seed):
	n = ndimage.gaussian_filter(np.random.default_rng(seed).standard_normal(shape), sigma, mode="wrap")
	return (n / n.std()).astype(np.float32)


def fire(n=48, extra=12, warm=70, w=400, h=640, source=None, name="fire"):
	"""Real burning: fuel seeps from the edges of the mark, heat rises, cools, tears into tongues. -> fire_###.png"""
	sim = Fluid(w + 80, h + 160)
	mark = np.pad(raster((w, h), w * 0.86, w / 2, h * 0.61875) if source is None else source(w, h), ((80, 80), (40, 40)))
	edge = np.clip(ndimage.gaussian_filter(mark, 4) * 2, 0, 1) * (1 - 0.75 * (ndimage.minimum_filter(mark, 9)))
	T = np.zeros_like(sim.u)
	grain = [noise(T.shape, s, s) for s in (5, 14)]
	keep = []
	for i in range(warm + n + extra):
		for sub in range(3):
			k = i * 3 + sub
			flick = np.clip(0.55 + 0.5 * np.roll(grain[0], (-k * 5, k), (0, 1)) + 0.45 * np.roll(grain[1], (-k * 3, -k * 2), (0, 1)), 0, 1.6)
			T = np.maximum(T, edge * flick)
			sim.v -= 0.62 * T
			sim.u += 0.22 * T * np.roll(grain[1], (-k * 4, k * 2), (0, 1))
			sim.swirl(0.55, 1)
			sim.project()
			sim.u *= 0.985
			sim.v *= 0.985
			at = sim.back(1.0)
			sim.u, sim.v, T = sim.advect(sim.u, at), sim.advect(sim.v, at), sim.advect(T, at)
			T = np.clip(T - 0.0150 - 0.014 * T, 0, 1.4)
		if i >= warm:
			keep.append(T[80:-80, 40:-40].copy())
	for i, f in enumerate(loop(keep, n)):
		np.save(OUT / f"{name}_{i:03d}.npy", f.astype(np.float16))


def burn():
	"""The same fire on the blossom of ink.Thorn. -> burn_###.npy"""
	import ink
	fire(source=ink.Thorn().fuel, name="burn")


def smoke(n=48, extra=14, warm=60, w=500, h=800):
	"""The mark written in smoke: dye held by the mark, drawn off by a slow draught. -> smoke_###.png"""
	sim = Fluid(w + 80, h + 160)
	mark = np.pad(raster((w, h), w * 0.80, w / 2, h * 0.60), ((80, 80), (40, 40)))
	D = mark.copy()
	g1, g2 = noise(D.shape, 22, 3), noise(D.shape, 8, 4)
	keep = []
	for i in range(warm + n + extra):
		for sub in range(2):
			k = i * 2 + sub
			breath = np.clip(0.55 + 0.6 * np.roll(g1, (-k * 2, k), (0, 1)), 0.05, 1.3)
			D = np.maximum(D, mark * 0.0) + mark * 0.085 * breath
			sim.v -= 0.075 * D
			sim.u += 0.055 * np.roll(g1, (k * 2, k), (0, 1)) * np.clip(D, 0, 1)
			sim.v += 0.030 * np.roll(g2, (k, -k * 2), (0, 1)) * np.clip(D, 0, 1)
			sim.swirl(0.35, 1)
			sim.project()
			sim.u *= 0.985
			sim.v *= 0.985
			at = sim.back(1.0)
			sim.u, sim.v, D = sim.advect(sim.u, at), sim.advect(sim.v, at), sim.advect(D, at, 3)
			D = np.clip(D, 0, 1.5) * 0.987
		if i >= warm:
			keep.append(D[80:-80, 40:-40].copy())
	for i, f in enumerate(loop(keep, n)):
		x = ndimage.zoom((1 - np.exp(-0.95 * f)) * 0.95, 1.28, order=3).clip(0, 1) ** 1.35
		Image.fromarray((np.stack([x * 0.93, x * 0.95, x], -1) * 255).astype(np.uint8)).save(OUT / f"smoke_{i:03d}.png")


def liquid(n=48, res=560):
	"""Liquid metal: the mark's own surface tension, with beads that let go, orbit and fuse again. -> liquid_###.npz"""
	ppu = res / 10
	w, h = res, int(16 * ppu)
	yy, xx = np.mgrid[0:h, 0:w] / ppu
	mark = raster((w, h), 7.7 * ppu, w / 2, h / 2)
	r = np.random.default_rng(12)
	beads = [(r.uniform(0, TAU), r.choice([1, 1, 2]) * r.choice([-1, 1]), r.uniform(3.4, 4.4), r.uniform(4.2, 6.7), r.uniform(0.16, 0.52),
	          r.uniform(-0.5, 0.5), r.uniform(0, TAU)) for _ in range(13)]
	for i in range(n):
		t = i / n
		a = mark.copy()
		for ph, s, rx, ry, rad, tilt, q in beads:
			u = ph + s * TAU * t
			x = 5 + rx * math.cos(u) + tilt * math.sin(u) * 0.8
			y = 8 + ry * math.sin(u) + 0.3 * math.sin(2 * TAU * t + q)
			a = np.maximum(a, np.clip((rad - np.hypot(xx - x, yy - y)) * ppu + 0.5, 0, 1))
		s = 0.085 * ppu
		g = ndimage.gaussian_filter(a, s)
		wobble = 0.05 * (np.sin(xx * 2.1 + TAU * t) * np.sin(yy * 1.7 - TAU * t + 1.0))
		inside = g > 0.5 - wobble
		d = ndimage.distance_transform_edt(inside) / ppu
		dome = np.sqrt(np.clip(d * (1.5 - d), 0, None))
		dome = ndimage.gaussian_filter(dome, 0.055 * ppu)
		ripple = 0.022 * np.sin(3.2 * xx + 2.2 * yy - 2 * TAU * t) + 0.016 * np.sin(5.1 * yy - 2.4 * xx + TAU * t)
		np.savez_compressed(OUT / f"liquid_{i:03d}.npz", h=(dome + ripple * np.clip(d * 5, 0, 1)).astype(np.float32), mask=inside)


if __name__ == "__main__":
	OUT.mkdir(parents=True, exist_ok=True)
	for name in sys.argv[1:] or ["logo", "fire", "smoke", "liquid"]:
		globals()[name]()
