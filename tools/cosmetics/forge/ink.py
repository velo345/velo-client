"""Thorn, Bloom and Reaper: single motifs without the mark, drawn as flat shapes with black lines on black cloth.

No light and no shading: every part is one flat colour, form comes from the lines cut into it.
"""
import numpy as np
import skia
from scipy import ndimage

from relief import H, INK, N, TAU, U, W, XX, YY, around, draw, mirror, out, rgb, shape, smoothstep, spline


def put(a, colour, cov, gap=0.07):
	"""Lays a flat shape down with a black line around it."""
	ys, xs = np.where(cov > 0)
	if len(ys) == 0:
		return
	p = int(gap * U) + 4
	b = np.s_[max(ys.min() - p, 0):ys.max() + p, max(xs.min() - p, 0):xs.max() + p]
	c = cov[b]
	t = a[b] * (1 - around(c, gap))[..., None] if gap else a[b]
	a[b] = t + ((rgb(colour) if isinstance(colour, str) else colour) - t) * c[..., None]


def slivers(*items):
	"""Pen strokes (points, width): thin at both ends, thick in the middle."""
	def fn(k, paint):
		for pts, w in items:
			p, _ = spline(pts, 60) if len(pts) < 40 else (np.array(pts), 0)
			d = np.gradient(p, axis=0)
			d /= np.linalg.norm(d, axis=1, keepdims=True)
			n = np.stack([-d[:, 1], d[:, 0]], 1) * (w / 2 * np.sin(np.pi * np.linspace(0.02, 0.98, len(p))) ** 0.8)[:, None]
			s = skia.Path()
			s.addPoly([skia.Point(*map(float, q)) for q in np.vstack([p + n, (p - n)[::-1]])], True)
			k.drawPath(s, paint)
	return draw(fn)


def dots(*items):
	def fn(k, paint):
		for x, y, r in items:
			k.drawCircle(float(x), float(y), float(r), paint)
	return draw(fn)


def both(*path):
	return shape(path, mirror(path))


def twin(items):
	"""Strokes and their mirror images."""
	return [*items, *[([(10 - x, y) for x, y in p], w) for p, w in items]]


def curl(cx, cy, r, start, turns, tail):
	"""A scroll: spiral that runs out into a tail."""
	k = np.linspace(0, 1, 60)
	th = start + TAU * turns * k
	p = np.stack([cx + r * (0.34 + 0.66 * k) * np.cos(th), cy + r * (0.34 + 0.66 * k) * np.sin(th)], 1)
	q, _ = spline((p[-2], p[-1], *tail), 40)
	return np.vstack([p, q[2:]])


def moved(a, x, y):
	at = (y * U - 0.5, x * U - 0.5)
	return np.stack([ndimage.map_coordinates(a[..., c], at, order=1, mode="constant") for c in range(3)], -1)


def leaf(a, root, tip, w, light, dark):
	root, tip = np.array(root, float), np.array(tip, float)
	n = np.linalg.norm(tip - root)
	d = (tip - root) / n
	u = ((XX - root[0]) * d[0] + (YY - root[1]) * d[1]) / n
	v = ((XX - root[0]) * -d[1] + (YY - root[1]) * d[0]) * np.sign(d[0]) + 0.10 * n * np.sin(np.pi * np.clip(u, 0, 1))
	half = w * np.clip(np.sin(np.pi * np.clip(u, 0, 1) ** 0.75), 0, 1) ** 0.85
	cov = np.clip((half - np.abs(v)) * U + 0.5, 0, 1) * (u > 0) * (u < 1)
	put(a, dark, cov, 0.07)
	put(a, light, cov * (v < 0), 0)
	rib = np.abs(((u * n - np.abs(v) * 0.8) / 0.55) % 1 - 0.5) * 0.55 - 0.022
	line = np.minimum(np.abs(v) - 0.032, np.where(np.abs(v) < half * 0.78, rib, 1))
	put(a, "#000000", cov * np.clip(0.5 - line * U, 0, 1) * (u < 0.93), 0)


# ---- rose ----

class Thorn:
	SCALE = 0.84
	RED = ("#7d0b20", "#c9152f", "#ee3a4f")      # depth, petal, rolled lip
	GREEN = ("#2f9e55", "#1d7340")

	def __init__(self):
		a = np.zeros((H, W, 3), np.float32)
		stem, _ = spline(((5.0, 6.5), (5.35, 9.2), (4.75, 12.0), (5.15, 15.5)), 400)
		sx = np.interp(YY, stem[:, 1], stem[:, 0])
		cov = np.clip((0.17 - np.abs(XX - sx)) * U + 0.5, 0, 1) * (YY > 6.5) * (YY < 15.5)
		for y, side in ((9.4, 1), (10.5, -1), (12.5, 1), (13.4, -1), (14.4, 1)):
			x = np.interp(y + 0.15, stem[:, 1], stem[:, 0])
			f = lambda p, q: (x + side * p, y + q)
			put(a, self.GREEN[1], shape((f(0, -0.15), (f(0.25, -0.1), f(0.4, -0.18), f(0.66, -0.44)), (f(0.55, 0.1), f(0.3, 0.25), f(0, 0.45)))), 0.05)
		put(a, self.GREEN[1], cov, 0.06)
		put(a, self.GREEN[0], cov * (XX < sx), 0)
		for r, t, w in (((5.15, 10.9), (8.9, 9.0), 0.85), ((4.8, 12.2), (1.2, 10.7), 0.8), ((4.95, 13.3), (7.6, 13.0), 0.52)):
			leaf(a, r, t, w, *self.GREEN)
		self.stem = a
		self.petals = []
		rng = np.random.default_rng(12)
		for ring, (n, r, size) in enumerate(((5, 2.05, 1.85), (5, 1.55, 1.62), (4, 1.08, 1.30), (3, 0.66, 1.0), (3, 0.36, 0.68))):
			for k in range(n):
				self.petals.append((TAU * (k / n + ring * 0.31) + rng.uniform(-0.12, 0.12), r, size, rng.uniform(0, 9), ring))

	def frame(self, i):
		p = i / N
		a = self.stem.copy()
		for ang, r, size, seed, ring in self.petals:
			r = r * (1 + (0.045 - 0.006 * ring) * np.sin(TAU * p - ring * 0.7))
			d = np.array([np.cos(ang), np.sin(ang)])
			o = np.array([5.0, 4.55]) + d * r
			u = (XX - o[0]) * d[0] + (YY - o[1]) * d[1]      # outwards
			v = -(XX - o[0]) * d[1] + (YY - o[1]) * d[0]
			th = np.arctan2(v, u)
			edge = size * (1 + 0.05 * np.sin(3 * th + seed) + 0.03 * np.sin(5 * th + 2 * seed) - 0.10 * np.exp(-(th / 0.22) ** 2))
			q = np.hypot(u * 1.12, v * 0.92) / edge
			side = lambda level: np.clip((level - q) * size * U + 0.5, 0, 1)
			put(a, self.RED[2], side(1.0), 0.06)
			put(a, self.RED[1], side(0.84), 0)
			# one flat shadow where the next ring sits on the petal
			deep = np.clip((0.80 - np.hypot(u + 0.62 * size, v * 0.85) / size) * size * U + 0.5, 0, 1)
			put(a, self.RED[0], deep * side(0.84), 0)
		put(a, "#000000", dots((4.93, 4.5, 0.10)), 0)
		x, y = (XX - 5) / self.SCALE + 5, (YY - 8) / self.SCALE + 8
		x = x - 0.10 * np.sin(TAU * p) * np.clip((15.5 - y) / 11, 0, 1) ** 1.5
		return out(moved(a, x, y))


# ---- skull with a blossom ----

def blossom(a, c, r, turn, pinks, open_=1.0):
	"""Five notched petals, two flat pinks and a pen line, stamens in the middle."""
	deep, main, pale = pinks
	for k in (0, 2, 4, 1, 3):
		t = turn + TAU * k / 5
		s, co = np.sin(t), np.cos(t)
		f = lambda q: (c[0] + r * (q[0] * co - q[1] * s * open_), c[1] + r * (q[0] * s + q[1] * co * open_))
		g = lambda path: shape((f(path[0]), *[tuple(f(q) for q in seg) for seg in path[1:]]))
		put(a, pale, g(((0.05, 0), ((0.25, -0.35), (0.55, -0.62), (0.86, -0.46)), ((1.02, -0.36), (1.02, -0.14), (0.90, 0)), ((1.02, 0.14), (1.02, 0.36), (0.86, 0.46)), ((0.55, 0.62), (0.25, 0.35), (0.05, 0)))), 0.06)
		put(a, main, g(((0.05, 0), ((0.22, -0.28), (0.50, -0.50), (0.76, -0.36)), ((0.88, -0.28), (0.88, -0.10), (0.78, 0)), ((0.88, 0.10), (0.88, 0.28), (0.76, 0.36)), ((0.50, 0.50), (0.22, 0.28), (0.05, 0)))), 0)
		put(a, deep, g(((0.05, 0), ((0.2, -0.16), (0.32, -0.16), (0.56, 0)), ((0.32, 0.16), (0.2, 0.16), (0.05, 0)))), 0)
	put(a, INK, slivers(*[(((c[0], c[1]), (c[0] + 0.2 * r * np.cos(q), c[1] + 0.2 * r * np.sin(q)), (c[0] + 0.4 * r * np.cos(q + 0.1), c[1] + 0.4 * r * np.sin(q + 0.1))), 0.05) for q in turn + 0.63 + TAU * np.arange(5) / 5]), 0)
	put(a, INK, dots(*[(c[0] + 0.4 * r * np.cos(q + 0.1), c[1] + 0.4 * r * np.sin(q + 0.1), 0.055 * r) for q in turn + 0.63 + TAU * np.arange(5) / 5], (*c, 0.11 * r)), 0.03)


class Bloom:
	PINK = ("#d6317f", "#ff70b0", "#ffb3d5")

	def __init__(self):
		a = np.zeros((H, W, 3), np.float32)
		ink, black = INK, "#000000"
		jaw = both((5, 10.6), ((6.85, 10.5),), ((7.1, 10.2), (7.35, 9.9), (7.65, 9.2)), ((7.72, 10.4), (7.45, 11.5), (6.85, 12.4)), ((6.45, 13.0), (5.85, 13.3), (5, 13.3)))
		put(a, ink, jaw)
		head = both((5, 2.3), ((7.0, 2.3), (8.5, 3.8), (8.45, 5.8)), ((8.42, 6.6), (8.02, 7.0), (8.02, 7.45)), ((8.02, 7.85), (8.25, 8.05), (8.12, 8.55)), ((7.95, 9.2), (7.15, 9.25), (6.92, 9.8)), ((6.82, 10.1), (6.85, 10.4), (6.7, 10.75)), ((6.1, 10.9), (5.5, 10.95), (5, 10.95)))
		put(a, ink, head, 0.10)
		# mouth: a calm closed row of teeth
		put(a, black, both((5, 10.02), ((5.7, 10.02), (6.3, 9.95), (6.62, 9.82)), ((6.85, 10.3), (6.85, 11.0), (6.55, 11.45)), ((6.1, 11.7), (5.5, 11.8), (5, 11.8))), 0)
		x = 0.0
		for w in (0.44, 0.40, 0.38, 0.34):
			for s in (-1, 1):
				cx = 5 + s * (x + w / 2)
				lift = 0.035 * (x + w / 2) ** 2
				for y0, y1 in ((10.12, 10.86), (10.94, 11.62)):
					q = (np.abs(XX - cx) / (w / 2 - 0.03)) ** 4 + (np.abs(YY - (y0 + y1) / 2 + lift * 1.4) / ((y1 - y0) / 2 - 0.03 * x)) ** 4
					put(a, ink, np.clip((1 - q) * 8, 0, 1), 0)
			x += w
		# eyes and nose: soft and round, a little sad
		put(a, black, both((5.62, 7.35), ((5.68, 6.55), (6.3, 6.15), (6.95, 6.3)), ((7.6, 6.45), (7.82, 7.15), (7.6, 7.75)), ((7.35, 8.35), (6.55, 8.55), (6.08, 8.25)), ((5.75, 8.05), (5.6, 7.75), (5.62, 7.35))), 0)
		put(a, black, both((5.05, 8.5), ((5.3, 8.45), (5.5, 8.95), (5.6, 9.25)), ((5.68, 9.55), (5.4, 9.62), (5.25, 9.5)), ((5.12, 9.42), (5.05, 9.3), (5.05, 9.1))), 0)
		lines = [
			(((7.95, 8.75), (7.35, 8.95), (6.75, 9.45)), 0.13), (((7.5, 9.25), (7.15, 9.45), (6.95, 9.8)), 0.08),                      # under the cheekbone
			(((7.45, 10.3), (7.35, 11.2), (6.9, 12.1)), 0.09), (((7.2, 10.9), (7.05, 11.5), (6.75, 12.0)), 0.06),                       # jaw
			(((8.22, 5.0), (8.12, 5.9), (7.75, 6.6)), 0.10), (((8.0, 5.1), (7.9, 5.7), (7.6, 6.2)), 0.06),                              # temple
			(((6.0, 6.25), (6.6, 5.88), (7.3, 6.0)), 0.07),                                                                             # brow
			# ornament on the forehead and the chin
			(curl(5.95, 4.75, 0.42, 0.4, -1.35, ((5.75, 5.6), (5.25, 6.15), (5.06, 6.9))), 0.10),
			(curl(6.75, 4.95, 0.27, 2.6, 1.25, ((6.75, 5.45), (6.2, 5.6), (5.75, 5.75))), 0.075),
			(curl(5.55, 3.72, 0.24, 1.2, -1.2, ((5.65, 4.2), (5.25, 4.35), (5.08, 4.75))), 0.075),
			(curl(5.72, 12.55, 0.22, 3.4, 1.2, ((5.75, 12.95), (5.35, 12.95), (5.08, 12.6))), 0.07),
		]
		put(a, black, slivers(*twin(lines)), 0)
		drop = lambda y, h, w: both((5, y), ((5 + w, y + h * 0.45), (5 + w, y + h), (5, y + h)))
		put(a, black, np.maximum(np.maximum(drop(4.95, 0.85, 0.24), drop(2.75, 0.55, 0.15)), drop(12.05, 0.42, 0.13)), 0)
		ring = [(6.72 + 1.32 * np.cos(q), 7.32 + 1.32 * np.sin(q), 0.055) for q in np.radians((-62, -38, -14, 10, 34, 58))]
		row = [(5 + 0.42 * k, 3.30 + 0.05 * k * k, 0.05 + 0.012 * (k % 2)) for k in (1, 2, 3)]
		pts = [q for q in ring if q[0] < 7.95] + row + [(6.3, 12.35, 0.05), (6.5, 12.1, 0.04)]
		put(a, black, dots(*pts, *[(10 - x, y, r) for x, y, r in pts]), 0)
		# leaves behind the blossom
		for r, t, w in (((7.9, 4.6), (9.55, 6.55), 0.42), ((7.4, 3.6), (5.9, 1.55), 0.46), ((7.9, 3.4), (9.6, 1.75), 0.44)):
			leaf(a, r, t, w, INK, INK)
		self.skull = a

	def frame(self, i):
		p = i / N
		a = self.skull.copy()
		sway = np.sin(TAU * p)
		# one petal lets go and falls past the face, it is gone before the loop closes
		k = p * 1.12
		if k < 1:
			c = (8.1 + 0.55 * np.sin(TAU * 1.5 * k) + 0.4 * k, 4.6 + 12.4 * k ** 1.25)
			t, fold = 1.2 + 2.2 * np.sin(TAU * 1.5 * k + 0.6), 0.55 + 0.35 * np.cos(TAU * 2 * k)
			f = lambda x, y: (c[0] + 0.62 * (x * np.cos(t) - y * fold * np.sin(t)), c[1] + 0.62 * (x * np.sin(t) + y * fold * np.cos(t)))
			for s, col, gap in ((1.0, self.PINK[2], 0.06), (0.72, self.PINK[1], 0)):
				put(a, col, shape((f(-0.6, 0), (f(-0.3 * s, -0.7 * s), f(0.5 * s, -0.7 * s), f(0.55 * s, -0.12)), (f(0.45 * s, 0),), (f(0.55 * s, 0.12),), (f(0.5 * s, 0.7 * s), f(-0.3 * s, 0.7 * s), f(-0.6, 0)))), gap)
		blossom(a, (8.4, 5.5), 0.85, 0.5 - 0.10 * sway, self.PINK)
		blossom(a, (7.75, 3.65), 1.72, -0.25 + 0.06 * sway, self.PINK)
		return out(a)


# ---- reaper ----

class Reaper:
	RED = "#f0142f"

	def __init__(self):
		self.blade = shape(((8.75, 1.25), ((6.6, 0.05), (2.6, 0.1), (0.55, 3.35)), ((2.7, 1.75), (5.6, 1.6), (8.6, 2.35))))
		self.bevel = slivers((((1.2, 2.55), (3.2, 1.22), (5.6, 1.12), (8.3, 1.75)), 0.09))
		d = np.array([7.75 - 8.45, 15.5 - 0.95])
		n = np.linalg.norm(d)
		d /= n
		u, v = (XX - 8.45) * d[0] + (YY - 0.95) * d[1], (XX - 8.45) * -d[1] + (YY - 0.95) * d[0]
		half = 0.15 + 0.05 * (np.abs(u - 0.95) < 0.42)
		self.pole = np.clip((half - np.abs(v)) * U + 0.5, 0, 1) * (u > 0.6) * (u < n)
		self.grain = np.clip(0.5 - (np.abs(v + 0.045) - 0.018) * U, 0, 1) * (np.sin(u * 2.3) + np.sin(u * 5.1) > -0.5)
		self.hood = both((5, 2.55), ((6.2, 2.65), (7.15, 3.9), (7.25, 5.4)), ((7.32, 6.5), (7.05, 7.5), (6.55, 8.35)), ((6.0, 8.75), (5.5, 8.95), (5, 9.05)))
		self.face = both((5, 3.75), ((5.85, 3.85), (6.4, 4.75), (6.35, 5.75)), ((6.3, 6.8), (5.75, 7.6), (5, 8.15)))
		self.folds = slivers(*twin([(((5.12, 2.85), (6.15, 3.45), (6.75, 4.7), (6.85, 6.0)), 0.10), (((6.95, 5.2), (6.98, 6.4), (6.6, 7.6)), 0.09),
		                            (((6.55, 6.3), (6.35, 7.3), (5.6, 8.2)), 0.11), (((6.6, 7.4), (6.2, 8.1), (5.5, 8.6)), 0.08), (((5.3, 3.35), (5.95, 3.75), (6.4, 4.5)), 0.06)]))

	def cloak(self, p):
		"""Cloth from the shoulders to a torn hem: white folds that taper upwards between black ones."""
		drop = np.clip((YY - 7.5) / 7.6, 0, 1.1)
		x = XX - 5 - 0.16 * np.sin(TAU * (p - 0.35 * drop)) * drop ** 1.5
		half = 1.35 + 1.75 * smoothstep(7.0, 9.4, YY) + 0.75 * drop
		s = x / half
		hem = 14.55 + 0.45 * np.cos(np.pi * s) - 0.75 * np.abs(((s * 4.3 + 0.2) % 1) - 0.5) * 2 - 0.30 * np.abs(((s * 9.7 + 0.6) % 1) - 0.5) * 2
		cov = np.clip((half - np.abs(x)) * U + 0.5, 0, 1) * np.clip((hem - YY) * U * 0.5, 0, 1) * (YY > 7.0)
		cuts = np.zeros_like(cov)
		for at, top, w in ((-0.80, 9.3, 0.30), (-0.56, 8.5, 0.24), (-0.33, 10.4, 0.20), (-0.13, 9.0, 0.26), (0.10, 9.8, 0.22), (0.30, 8.9, 0.27), (0.53, 10.6, 0.20), (0.74, 9.2, 0.28)):
			line = (x - at * half * (0.92 + 0.08 * drop) - 0.05 * np.sin(YY * 1.3 + at * 9)) 
			wide = w * np.clip((YY - top) / (15 - top), 0, 1) ** 0.8
			cuts = np.maximum(cuts, np.clip((wide - np.abs(line)) * U + 0.5, 0, 1) * (YY > top))
		return cov, cuts

	def frame(self, i):
		p = i / N
		a = np.zeros((H, W, 3), np.float32)
		cov, cuts = self.cloak(p)
		put(a, INK, cov * (1 - cuts), 0)
		# left sleeve hangs, right one reaches for the pole
		put(a, INK, shape(((2.75, 8.2), ((2.0, 8.7), (1.35, 10.0), (1.05, 11.9)), ((1.5, 11.65), (1.7, 12.0), (2.05, 11.75)), ((2.4, 12.1), (2.7, 11.8), (3.1, 12.0)), ((3.0, 10.6), (3.2, 9.6), (3.6, 8.9)))), 0.09)
		put(a, "#000000", slivers((((2.6, 8.8), (2.0, 10.0), (1.75, 11.5)), 0.12), (((3.0, 9.0), (2.6, 10.2), (2.5, 11.7)), 0.10)), 0)
		put(a, INK, self.hood, 0.10)
		put(a, "#000000", np.maximum(self.face, self.folds), 0)
		put(a, INK, self.pole, 0.09)
		put(a, "#000000", self.grain * self.pole, 0)
		put(a, INK, self.blade, 0.09)
		put(a, "#000000", self.bevel, 0)
		put(a, INK, shape(((6.5, 8.3), ((7.0, 8.4), (7.4, 8.7), (7.75, 9.0)), ((7.6, 9.6), (7.65, 10.3), (7.45, 11.3)), ((7.1, 10.95), (6.95, 11.2), (6.6, 10.9)), ((6.3, 11.0), (6.1, 10.7), (5.9, 10.75)), ((6.2, 10.0), (6.1, 9.3), (6.5, 8.3)))), 0.09)
		put(a, "#000000", slivers((((6.75, 8.8), (6.75, 9.7), (6.45, 10.6)), 0.11), (((7.25, 9.1), (7.2, 10.0), (7.0, 10.8)), 0.11)), 0)
		for k in range(4):      # finger bones round the pole
			y = 9.02 + 0.30 * k
			f = [((7.62, y + 0.10), (8.08, y)), ((8.10, y), (8.45, y + 0.07))]
			for (x0, y0), (x1, y1) in f:
				q = np.clip(((XX - x0) * (x1 - x0) + (YY - y0) * (y1 - y0)) / ((x1 - x0) ** 2 + (y1 - y0) ** 2), 0, 1)
				r = np.hypot(XX - x0 - q * (x1 - x0), YY - y0 - q * (y1 - y0))
				put(a, INK, np.clip((0.085 + 0.045 * np.abs(q * 2 - 1) - r) * U + 0.5, 0, 1), 0.04)
		# the eyes: they narrow slowly and shut once
		lid = (0.85 + 0.15 * np.cos(TAU * p)) * (1 - 0.95 * np.exp(-((p - 0.42) / 0.028) ** 2))
		f = lambda x, y: (5 + x, 5.75 + (y - 0.1) * lid)
		put(a, self.RED, both(f(0.24, 0.22), (f(0.42, 0.0), f(0.70, -0.16), f(0.98, -0.20)), (f(0.95, 0.16), f(0.60, 0.42), f(0.24, 0.22))), 0)
		return out(a)


ART = {"thorn": Thorn, "bloom": Bloom, "reaper": Reaper}
_made = {}


def frame(name, i):
	if name not in _made:
		_made[name] = ART[name]()
	return _made[name].frame(i)
