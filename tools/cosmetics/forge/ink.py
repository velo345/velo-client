"""Thorn, Bloom, Reaper, Koi, Torii and Pierced: single motifs without the mark, drawn as flat shapes with black lines on black cloth.

No light and no shading: every part is a flat colour or two, form comes from the lines cut into it.
"""
import numpy as np
import skia
from scipy import ndimage

import prep
from relief import H, INK, Mark, N, TAU, U, W, XX, YY, around, draw, mirror, out, rgb, shape, smoothstep, spline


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


def moved(a, x, y, paper=(0, 0, 0)):
	at = (y * U - 0.5, x * U - 0.5)
	return np.stack([ndimage.map_coordinates(a[..., c], at, order=1, mode="constant", cval=float(paper[c])) for c in range(3)], -1)


PAPER = rgb("#fbfaf8")


def sheet():
	"""White cloth. The gap that put() leaves round a shape becomes its black outline here."""
	return np.ones((H, W, 3), np.float32) * PAPER


def limb(pts, w0, w1, knots=0.0):
	"""A branch: thick at the first point, thin at the last."""
	p, _ = spline(pts, 200)
	k = np.linspace(0, 1, len(p))
	d = np.gradient(p, axis=0)
	d /= np.linalg.norm(d, axis=1, keepdims=True)
	half = (w0 + (w1 - w0) * k ** 0.8) / 2
	left, right = half * (1 + knots * np.sin(k * 23)), half * (1 + knots * np.sin(k * 31 + 2))
	n = np.stack([-d[:, 1], d[:, 0]], 1)
	line = np.vstack([p + n * left[:, None], (p - n * right[:, None])[::-1]])
	return draw(lambda c, paint: c.drawPath(_poly(line), paint))


def _poly(pts):
	s = skia.Path()
	s.addPoly([skia.Point(*map(float, q)) for q in pts], True)
	return s


def petal(a, c, size, turn, fold, pinks, gap=0.06):
	f = lambda x, y: (c[0] + size * (x * np.cos(turn) - y * fold * np.sin(turn)), c[1] + size * (x * np.sin(turn) + y * fold * np.cos(turn)))
	for s, col, g in ((1.0, pinks[2], gap), (0.72, pinks[1], 0)):
		put(a, col, shape((f(-0.6, 0), (f(-0.3 * s, -0.7 * s), f(0.5 * s, -0.7 * s), f(0.55 * s, -0.12)), (f(0.45 * s, 0),), (f(0.55 * s, 0.12),), (f(0.5 * s, 0.7 * s), f(-0.3 * s, 0.7 * s), f(-0.6, 0)))), g)


def seat(scale, y, turn=0.0):
	"""Where each point of the cape looks into a drawing that is scaled, moved down by y and turned (radians)."""
	x, v = (XX - 5) / scale, (YY - 8 - y) / scale
	return 5 + x * np.cos(turn) + v * np.sin(turn), 8 - x * np.sin(turn) + v * np.cos(turn)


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
	SCALE, DOWN = 0.70, 1.7
	RED = ("#7d0b20", "#c9152f", "#f0374a")      # depth, petal, rolled lip
	FLAT = ((0.0, "#c4121f"), (0.21, "#ff5a14"), (0.50, "#ffc42e"))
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

	def fuel(self, w, h):
		"""What burns in prep.burn(): the blossom, never the stem."""
		x, y = seat(self.SCALE, self.DOWN)
		return ndimage.zoom(np.clip((3.3 - np.hypot(x - 5, y - 4.55)) * 20, 0, 1), (h / H, w / W), order=1)

	# flames in front of the petals: root x, height, half width, phase, turns per loop
	TONGUES = ((1.75, 4.6, 0.62, 0.10, 2), (2.95, 3.1, 0.80, 0.55, 3), (4.35, 2.3, 0.78, 0.00, 2), (5.65, 2.9, 0.80, 0.70, 3), (7.05, 2.5, 0.78, 0.30, 2), (8.25, 4.9, 0.62, 0.85, 2))

	def lick(self, p):
		"""Fat curling tongues that grow out of the lower rim of the blossom and run together at their roots."""
		x, y = seat(self.SCALE, self.DOWN)
		total = np.zeros_like(x)
		for bx, tall, half, ph, k in self.TONGUES:
			by = 4.55 + np.sqrt(max(3.55 ** 2 - (bx - 5) ** 2, 0)) + 0.1
			tall = tall * (1 + 0.20 * np.sin(TAU * (k * p + ph)))
			t = (by - y) / tall
			c = np.clip(t, 0, 1)
			mid = bx + (5 - bx) * 0.10 * c + 0.62 * c ** 1.2 * np.sin(TAU * (k * p + ph - 0.62 * c))
			wide = half * (1 + 0.35 * np.sin(np.pi * np.clip(c * 1.5, 0, 1))) * (1 - c ** 1.25)
			f = np.where(t < 1, wide - np.abs(x - mid), -1) - 0.8 * np.clip(-t * tall - 0.1, 0, 9)
			total += np.exp(np.clip(f, -1.5, 2) * 9)
		f = np.log(total) / 9
		f = np.minimum(f, 3.62 + 0.06 * np.sin(5 * x + TAU * p) - np.hypot(x - 5, np.maximum(y - 4.55, 0)) + 0.25 * np.clip(4.55 - y, 0, 9))
		high = np.clip((8.2 - y) / 4.5, 0, 1)
		return [(self.FLAT[k][1], np.clip((f - level - lift * high) * self.SCALE * U + 0.5, 0, 1)) for k, level, lift in ((0, 0.0, 0.0), (1, 0.13, 0.05), (2, 0.36, 0.25))]

	def fire(self, i):
		f = np.minimum(np.load(prep.OUT / f"burn_{i:03d}.npy").astype(np.float32), 1.1)
		f = ndimage.gaussian_filter(f, (5.0, 3.6))
		h, w = f.shape
		f = ndimage.map_coordinates(f, (YY / 16 * h, XX / 10 * w), order=3, mode="nearest")
		up = np.clip((6.0 - YY) / 6.0, 0, 1)
		f = f - 0.17 - 0.22 * up - 0.9 * smoothstep(3.6, 4.7, np.abs(XX - 5)) - 0.5 * smoothstep(0.9, 0.2, YY)
		return [(colour, smoothstep(-0.006, 0.006, f - level * (1 + 0.45 * up))) for level, colour in self.FLAT]

	def frame(self, i):
		p = i / N
		a = self.stem.copy()
		body = np.clip(a.max(-1) * 8, 0, 1)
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
			body = np.maximum(body, side(1.0))
			put(a, self.RED[1], side(0.84), 0)
			# one flat shadow where the next ring sits on the petal
			deep = np.clip((0.80 - np.hypot(u + 0.62 * size, v * 0.85) / size) * size * U + 0.5, 0, 1)
			put(a, self.RED[0], deep * side(0.84), 0)
		put(a, "#000000", dots((4.93, 4.5, 0.10)), 0)
		x, y = seat(self.SCALE, self.DOWN)
		x = x - 0.10 * np.sin(TAU * p) * np.clip((15.5 - y) / 11, 0, 1) ** 1.5
		body = moved(np.repeat(np.maximum(body, around(body, 0.09))[..., None], 3, -1), x, y)
		back = np.zeros((H, W, 3), np.float32)
		for colour, cov in self.fire(i):
			put(back, colour, cov, 0)
		a = back * (1 - body) + moved(a, x, y)
		for k, (colour, cov) in enumerate(self.lick(p)):
			put(a, colour, cov, 0 if k else 0.05)
		return out(a)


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

	SCALE, DOWN, TILT = 0.80, 0.25, 0.10
	TURN = 0.25      # the head looks a little to the left

	def face(self):
		"""Eyes, nose, teeth and ornament drawn from the front: (black, white on top of it)."""
		mouth = both((5, 10.02), ((5.7, 10.02), (6.3, 9.95), (6.62, 9.82)), ((6.85, 10.3), (6.85, 11.0), (6.55, 11.45)), ((6.1, 11.7), (5.5, 11.8), (5, 11.8)))
		teeth = np.zeros_like(mouth)
		x = 0.0
		for w in (0.44, 0.40, 0.38, 0.34):
			for s in (-1, 1):
				cx = 5 + s * (x + w / 2)
				lift = 0.035 * (x + w / 2) ** 2
				for y0, y1 in ((10.12, 10.86), (10.94, 11.62)):
					q = (np.abs(XX - cx) / (w / 2 - 0.03)) ** 4 + (np.abs(YY - (y0 + y1) / 2 + lift * 1.4) / ((y1 - y0) / 2 - 0.03 * x)) ** 4
					teeth = np.maximum(teeth, np.clip((1 - q) * 8, 0, 1))
			x += w
		eyes = both((5.62, 7.35), ((5.68, 6.55), (6.3, 6.15), (6.95, 6.3)), ((7.6, 6.45), (7.82, 7.15), (7.6, 7.75)), ((7.35, 8.35), (6.55, 8.55), (6.08, 8.25)), ((5.75, 8.05), (5.6, 7.75), (5.62, 7.35)))
		nose = both((5.05, 8.5), ((5.3, 8.45), (5.5, 8.95), (5.6, 9.25)), ((5.68, 9.55), (5.4, 9.62), (5.25, 9.5)), ((5.12, 9.42), (5.05, 9.3), (5.05, 9.1)))
		lines = slivers(*twin([
			(((6.0, 6.25), (6.6, 5.88), (7.3, 6.0)), 0.08),
			(curl(5.95, 4.75, 0.42, 0.4, -1.35, ((5.75, 5.6), (5.25, 6.15), (5.06, 6.9))), 0.11),
			(curl(6.75, 4.95, 0.27, 2.6, 1.25, ((6.75, 5.45), (6.2, 5.6), (5.75, 5.75))), 0.085),
			(curl(5.55, 3.72, 0.24, 1.2, -1.2, ((5.65, 4.2), (5.25, 4.35), (5.08, 4.75))), 0.085),
			(curl(5.72, 12.4, 0.22, 3.4, 1.2, ((5.75, 12.8), (5.35, 12.8), (5.08, 12.45))), 0.08),
		]))
		drop = lambda y, h, w: both((5, y), ((5 + w, y + h * 0.45), (5 + w, y + h), (5, y + h)))
		pts = [(6.72 + 1.32 * np.cos(q), 7.32 + 1.32 * np.sin(q), 0.06) for q in np.radians((-62, -38, 34, 58))]
		pts += [(5 + 0.42 * k, 3.30 + 0.05 * k * k, 0.055 + 0.012 * (k % 2)) for k in (1, 2, 3)]
		spots = dots(*pts, *[(10 - x, y, r) for x, y, r in pts])
		black = np.max([mouth, eyes, nose, lines, spots, drop(4.95, 0.85, 0.24), drop(2.75, 0.55, 0.15), drop(12.0, 0.42, 0.13)], 0)
		return black, teeth

	def __init__(self):
		a = np.zeros((H, W, 3), np.float32)
		put(a, INK, shape(((2.45, 10.0), ((2.25, 11.0), (2.4, 11.9), (2.9, 12.6)), ((3.3, 13.25), (4.0, 13.4), (4.6, 13.4)), ((5.6, 13.4), (6.7, 12.7), (7.2, 11.6)), ((7.5, 10.8), (7.65, 9.8), (7.6, 8.7)), ((6.9, 8.7),), ((6.75, 9.7), (6.5, 10.3), (5.9, 10.6)))))
		head = shape(((5.2, 2.1), ((7.5, 2.0), (8.95, 3.6), (8.9, 5.7)), ((8.87, 6.8), (8.35, 7.4), (8.15, 7.9)), ((8.1, 8.5), (7.95, 9.0), (7.5, 9.15)), ((7.0, 9.25), (6.45, 9.4), (6.3, 10.0)), ((6.25, 10.3), (6.2, 10.5), (6.05, 10.8)), ((4.9, 11.05), (3.6, 11.0), (2.75, 10.75)),
		              ((2.65, 10.3), (2.65, 10.0), (2.45, 9.7)), ((1.95, 9.35), (1.7, 8.75), (1.75, 8.25)), ((1.82, 7.9), (1.92, 7.7), (1.8, 7.3)), ((1.55, 6.9), (1.5, 6.5), (1.52, 6.0)), ((1.45, 3.8), (2.9, 2.1), (5.2, 2.1))))
		put(a, INK, head, 0.10)
		# the front drawing is wrapped round the head and turned with it
		black, teeth = self.face()
		r = 3.45 - 0.5 * smoothstep(8.6, 11.5, YY)
		ang = np.arcsin(np.clip((XX - 5) / r, -1, 1)) + self.TURN
		x = np.where((np.abs(XX - 5) < r) & (ang < np.pi / 2), 5 + r * np.sin(ang), -9)
		at = (YY * U - 0.5, x * U - 0.5)
		solid = (a.max(-1) > 0.5) | (YY > 9.7) & (YY < 11.9)
		put(a, "#000000", ndimage.map_coordinates(black, at, order=1) * solid, 0)
		put(a, INK, ndimage.map_coordinates(teeth, at, order=1), 0)
		put(a, "#000000", slivers(
			(((7.75, 8.6), (7.0, 8.75), (6.3, 9.35)), 0.13), (((7.1, 9.0), (6.7, 9.25), (6.45, 9.65)), 0.08),      # under the cheekbone
			(((8.6, 5.3), (8.5, 6.3), (8.0, 7.1)), 0.11), (((8.3, 5.5), (8.2, 6.2), (7.8, 6.8)), 0.07),             # temple
			(((7.3, 9.9), (7.25, 10.9), (6.75, 11.9)), 0.10), (((7.0, 10.5), (6.9, 11.2), (6.45, 11.9)), 0.07),     # jaw
			(((2.55, 11.2), (2.65, 11.9), (3.05, 12.4)), 0.07),
		), 0)
		for r_, t, w in (((7.4, 5.2), (9.0, 7.0), 0.44), ((6.6, 3.6), (5.0, 1.75), 0.46), ((7.6, 3.4), (9.4, 1.9), 0.46)):
			leaf(a, r_, t, w, INK, INK)
		self.skull = a

	def frame(self, i):
		p = i / N
		a = self.skull.copy()
		sway = np.sin(TAU * p)
		# one petal lets go and falls past the head, it is gone before the loop closes
		k = p * 1.12
		if k < 1:
			c = (7.6 + 0.55 * np.sin(TAU * 1.5 * k) + 1.6 * k, 4.6 + 13.5 * k ** 1.25)
			petal(a, c, 0.66, 1.2 + 2.2 * np.sin(TAU * 1.5 * k + 0.6), 0.55 + 0.35 * np.cos(TAU * 2 * k), self.PINK)
		blossom(a, (8.05, 6.0), 0.9, 0.5 - 0.10 * sway, self.PINK)
		blossom(a, (7.15, 4.0), 1.8, -0.25 + 0.06 * sway, self.PINK)
		return out(moved(a, *seat(self.SCALE, self.DOWN, self.TILT)))


# ---- reaper ----

class Reaper:
	RED = "#f0142f"
	DARK = "#1e1e23"
	SCALE, DOWN = 0.84, 0.1

	def cloth(self, a, cov, split, gap=0.09):
		"""Black cloth with a white edge; only what lies left of split is caught by the light."""
		put(a, INK, cov, gap)
		put(a, self.DARK, np.clip(1 - around(1 - cov, 0.065), 0, 1) * np.clip((XX - split) * U + 0.5, 0, 1), 0)

	def __init__(self):
		self.blade = shape(((8.75, 1.25), ((6.6, 0.05), (2.6, 0.1), (0.55, 3.35)), ((2.7, 1.75), (5.6, 1.6), (8.6, 2.35))))
		edge, _ = spline(((0.4, 3.2), (1.2, 2.45), (3.2, 1.30), (5.6, 1.18), (8.9, 1.75)), 300)
		self.back = np.clip(1 - around(1 - self.blade, 0.065), 0, 1) * np.clip((np.interp(XX, edge[:, 0], edge[:, 1]) - YY) * U + 0.5, 0, 1)
		d = np.array([7.75 - 8.45, 15.5 - 0.95])
		n = np.linalg.norm(d)
		d /= n
		u, v = (XX - 8.45) * d[0] + (YY - 0.95) * d[1], (XX - 8.45) * -d[1] + (YY - 0.95) * d[0]
		half = 0.15 + 0.05 * (np.abs(u - 0.95) < 0.42)
		self.pole = np.clip((half - np.abs(v)) * U + 0.5, 0, 1) * (u > 0.6) * (u < n)
		self.grain = np.clip(0.5 - (np.abs(v + 0.045) - 0.018) * U, 0, 1) * (np.sin(u * 2.3) + np.sin(u * 5.1) > -0.5)
		self.hood = both((5, 2.05), ((5.55, 2.75), (7.05, 3.5), (7.25, 5.4)), ((7.32, 6.5), (7.05, 7.5), (6.55, 8.35)), ((6.0, 8.75), (5.5, 8.95), (5, 9.05)))
		self.face = both((5, 3.55), ((5.55, 3.95), (6.4, 4.65), (6.35, 5.75)), ((6.3, 6.8), (5.75, 7.6), (5, 8.15)))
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
		self.cloth(a, cov * (1 - cuts), 3.75 - 0.10 * (YY - 8), 0)
		# left sleeve hangs, right one reaches for the pole
		self.cloth(a, shape(((2.75, 8.2), ((2.0, 8.7), (1.35, 10.0), (1.05, 11.9)), ((1.5, 11.65), (1.7, 12.0), (2.05, 11.75)), ((2.4, 12.1), (2.7, 11.8), (3.1, 12.0)), ((3.0, 10.6), (3.2, 9.6), (3.6, 8.9)))), 2.35 - 0.12 * (YY - 10))
		put(a, "#000000", slivers((((2.6, 8.8), (2.0, 10.0), (1.75, 11.5)), 0.12), (((3.0, 9.0), (2.6, 10.2), (2.5, 11.7)), 0.10)), 0)
		self.cloth(a, self.hood, 3.95 + 0.07 * (YY - 5.4) ** 2, 0.10)
		put(a, "#000000", np.maximum(self.face, self.folds), 0)
		put(a, INK, self.pole, 0.09)
		put(a, "#000000", self.grain * self.pole, 0)
		self.cloth(a, self.blade, 99)
		put(a, self.DARK, self.back, 0)
		self.cloth(a, shape(((6.5, 8.3), ((7.0, 8.4), (7.4, 8.7), (7.75, 9.0)), ((7.6, 9.6), (7.65, 10.3), (7.45, 11.3)), ((7.1, 10.95), (6.95, 11.2), (6.6, 10.9)), ((6.3, 11.0), (6.1, 10.7), (5.9, 10.75)), ((6.2, 10.0), (6.1, 9.3), (6.5, 8.3)))), 0)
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
		return out(moved(a, *seat(self.SCALE, self.DOWN)))


# ---- two carps ----

class Koi:
	RED = "#ff4a1f"
	DARK = Reaper.DARK
	R, ARC = 2.45, 2.16      # ring they swim on, angle from nose to root of the tail

	def __init__(self):
		self.base = (XX - 5, YY - 8)

	def fish(self, a, turn, sway, light):
		"""One carp bent round the middle: s runs from the nose (0) to the root of the tail (1), v points outwards."""
		c, n = np.cos(turn), np.sin(turn)
		x, y = self.base[0] * c + self.base[1] * n, -self.base[0] * n + self.base[1] * c
		s = ((np.arctan2(y, x) + np.pi) % TAU) / self.ARC
		bend = lambda q: 0.20 * np.sin(TAU * (sway - 0.75 * q)) * np.clip(q, 0, 2) ** 1.4
		v = np.hypot(x, y) - self.R - bend(s)
		skin, line = (INK, "#000000") if light else (rgb(self.DARK), INK)

		def spot(q, w):      # (s, v) back onto the cape, for the parts drawn as outlines
			t, d = q * self.ARC - np.pi, self.R + w + bend(q)
			px, py = d * np.cos(t), d * np.sin(t)
			return 5 + px * c - py * n, 8 + px * n + py * c

		def part(cov, gap=0.08):
			put(a, INK, cov, gap)
			if not light:
				put(a, skin, 1 - around(1 - cov, 0.055), 0)

		def fin(*path, ribs=()):
			f = shape((spot(*path[0]), *[tuple(spot(*q) for q in seg) for seg in path[1:]]))
			part(f)
			put(a, line, f * slivers(*[(tuple(spot(*q) for q in rib), 0.055) for rib in ribs]), 0)

		wag = 0.05 * np.sin(TAU * sway)
		fin((0.96, 0.10), ((1.08, 0.30), (1.22, 0.85 + wag), (1.42, 0.95 + wag)), ((1.34, 0.55), (1.26, 0.25), (1.22, 0.05)), ((1.28, -0.2), (1.36, -0.45), (1.40, -0.85 + wag)), ((1.22, -0.8 + wag), (1.08, -0.3), (0.96, -0.10)),
		    ribs=(((1.02, 0.05), (1.16, 0.32), (1.32, 0.74)), ((1.02, 0.0), (1.12, 0.12), (1.20, 0.25)), ((1.02, -0.05), (1.16, -0.28), (1.31, -0.66)), ((1.02, 0.0), (1.12, -0.10), (1.20, -0.2))))
		for q in (1, -1):
			fin((0.27, 0.55 * q), ((0.30, 1.05 * q), (0.42, (1.45 + wag) * q), (0.52, (1.40 + wag) * q)), ((0.53, 1.05 * q), (0.45, 0.65 * q), (0.38, 0.5 * q)),
			    ribs=(((0.31, 0.65 * q), (0.38, 0.95 * q), (0.47, 1.22 * q)), ((0.34, 0.62 * q), (0.41, 0.82 * q), (0.485, 1.02 * q))))
			fin((0.66, 0.38 * q), ((0.70, 0.70 * q), (0.77, 0.88 * q), (0.82, 0.86 * q)), ((0.82, 0.65 * q), (0.78, 0.45 * q), (0.75, 0.3 * q)), ribs=(((0.69, 0.42 * q), (0.735, 0.58 * q), (0.785, 0.72 * q)),))
		k = np.clip(s, 0, 1)
		half = 0.74 * np.clip(k / 0.20, 0, 1) ** 0.5 * (1 - 0.86 * smoothstep(0.24, 1.08, k)) * np.where(k < 0.2, 0.80 + 0.2 * smoothstep(0, 0.2, k), 1)
		body = np.clip((half - np.abs(v)) * U + 0.5, 0, 1) * (s > 0) * (s < 1.0)
		part(body, 0.09)
		inside = np.clip((half - 0.06 - np.abs(v)) * U + 0.5, 0, 1) * (s > 0.008) * (s < 1.0)
		blot = np.full_like(v, 9.0)
		for bs, bv, rs, rv in ((0.10, 0.0, 0.055, 0.30), (0.36, 0.22, 0.095, 0.52), (0.60, -0.16, 0.080, 0.42), (0.82, 0.05, 0.055, 0.30)):
			t = np.arctan2((v - bv) / rv, (s - bs) / rs)
			blot = np.minimum(blot, (np.hypot((s - bs) / rs, (v - bv) / rv) - 1 - 0.13 * np.sin(3 * t + 9 * bs) - 0.07 * np.sin(5 * t)) * rv)
		put(a, self.RED, inside * np.clip(0.5 - blot * U, 0, 1), 0)
		# scales: staggered arcs that open towards the tail
		ps, pv = 0.072, 0.30
		best = np.full_like(v, 9.0)
		for o in (0, 1):
			ds = ((s / ps - o * 0.5) % 1) * ps * self.ARC * self.R
			dv = ((v / pv + o * 0.5 + 0.5) % 1 - 0.5) * pv
			best = np.minimum(best, np.abs(np.hypot(ds - 0.12, dv * 1.35) - 0.20) + 9 * (ds < 0.12))
		put(a, line, inside * np.clip((0.018 - best) * U + 0.5, 0, 1) * (s > 0.27) * (s < 0.95) * (np.abs(v) < half - 0.1), 0)
		gill = np.abs(s - 0.235 + 0.10 * (v / 0.74) ** 2) * self.ARC * self.R
		put(a, line, inside * np.clip((0.03 - gill) * U + 0.5, 0, 1) * (np.abs(v) < half - 0.08), 0)
		eyes = [(*spot(0.105, 0.40 * q), 0.085) for q in (1, -1)]
		put(a, line, dots(*eyes), 0)
		put(a, INK, slivers(*[(tuple(spot(*w) for w in ((0.02, 0.18 * q), (-0.02, 0.36 * q), (-0.015, 0.58 * q))), 0.07) for q in (1, -1)]), 0)

	def frame(self, i):
		p = i / N
		a = np.zeros((H, W, 3), np.float32)
		d = np.hypot(*self.base)
		th = np.arctan2(self.base[1], self.base[0])
		for r0, w, off in ((4.15, 0.045, 0.0), (4.45, 0.03, 1.1)):      # broken rings on the water
			put(a, INK, np.clip((w * np.clip(1.2 * np.sin(2 * th + off + 0.25 * np.sin(TAU * p)), 0, 1) - np.abs(d - r0 - 0.05 * np.sin(TAU * p + off))) * U + 0.5, 0, 1) * (np.sin(2 * th + off + 0.25 * np.sin(TAU * p)) > 0.02), 0)
		self.fish(a, 0.6, p, True)
		self.fish(a, 0.6 + np.pi, p + 0.5, False)
		return out(a)


# ---- gate before the moon ----

class Torii:
	RED = ("#d8152a", "#8e0c1c")
	SCALE = 0.88

	def __init__(self):
		a = np.zeros((H, W, 3), np.float32)
		beam = lambda y, h, w, lift: both((5, y), ((5 + w * 0.5, y), (5 + w * 0.8, y - lift * 0.35), (5 + w, y - lift)), ((5 + w * 0.97, y + h - lift),), ((5 + w * 0.78, y + h - lift * 0.35), (5 + w * 0.5, y + h), (5, y + h)))
		box = lambda x0, x1, y0, y1, lean=0.0: both((5 + x0, y0), ((5 + x1, y0),), ((5 + x1 + lean, y1),), ((5 + x0 + lean, y1),), ((5 + x0, y0),))
		light, dark = self.RED
		put(a, light, box(0.0, 3.05, 7.35, 7.85))                      # tie beam
		put(a, dark, box(0.0, 3.05, 7.68, 7.85), 0)
		put(a, light, box(0.0, 0.26, 6.2, 7.4))                        # plaque
		put(a, light, box(2.0, 2.52, 6.0, 13.2, 0.28))
		put(a, dark, box(2.34, 2.52, 6.0, 13.2, 0.28), 0)
		put(a, dark, box(1.92, 2.62, 7.95, 8.12, 0.0), 0.05)
		put(a, light, beam(5.72, 0.50, 3.55, 0.35))
		put(a, INK, beam(5.12, 0.50, 4.15, 0.62))                      # roof
		self.gate = a
		self.solid = np.clip(a.max(-1) * 8, 0, 1)
		self.black = np.maximum(self.solid, around(self.solid, 0.09))
		self.moon = np.clip((3.05 - np.hypot(XX - 5, YY - 5.9)) * U + 0.5, 0, 1)

	def bank(self, a, x, y, parts):
		"""A flat bank of cloud from round-ended bars."""
		cov = np.zeros((H, W), np.float32)
		for dx, dy, half, r in parts:
			cov = np.maximum(cov, np.clip((r - np.hypot(np.maximum(np.abs(XX - x - dx) - half, 0), YY - y - dy)) * U + 0.5, 0, 1))
		put(a, INK, cov, 0.09)

	def frame(self, i):
		p = i / N
		a = np.zeros((H, W, 3), np.float32)
		put(a, INK, self.moon, 0)
		drift = 0.22 * np.sin(TAU * p)
		self.bank(a, 7.5 + drift, 3.75, ((0, 0, 1.0, 0.15), (0.45, 0.32, 0.95, 0.15), (-0.35, 0.64, 0.6, 0.15)))
		self.bank(a, 2.3 - drift, 8.3, ((0, 0, 0.9, 0.15), (-0.35, 0.32, 0.8, 0.15), (0.4, 0.64, 0.7, 0.15)))
		a = a * (1 - self.black)[..., None] + self.gate
		# water: rows of ringed scales sliding against each other, cut to a round bowl
		bowl = np.clip((4.25 - np.hypot(XX - 5, YY - 10.3)) * U + 0.5, 0, 1)
		for row in range(6):
			yc, per = 12.3 + 0.44 * row, 1.12
			u = ((XX - 5 - per * (row % 2) / 2 - per * p * (1 if row % 2 else -1)) / per % 1 - 0.5) * per
			d = np.hypot(u, YY - yc)
			clip = np.clip((0.66 - d) * U + 0.5, 0, 1) * ((YY < yc) | (np.abs(YY - yc) < 0.44)) * bowl
			put(a, "#000000", clip, 0)
			ring = np.max([np.clip((w - np.abs(d - q)) * U + 0.5, 0, 1) for q, w in ((0.55, 0.055), (0.355, 0.05), (0.16, 0.055))], 0)
			put(a, INK, clip * ring, 0)
		return out(moved(a, *seat(self.SCALE, -0.1)))


# ---- heart and dagger ----

class Pierced:
	RED = ("#8e0c1c", "#d8152a", "#ff4d5a")
	DARK = Reaper.DARK

	def __init__(self):
		a = np.zeros((H, W, 3), np.float32)
		blade = both((5, 14.6), ((5.30, 13.6),), ((5.52, 12.4),), ((5.56, 4.0),), ((5, 4.0),))
		put(a, INK, blade, 0.09)
		put(a, self.DARK, blade * np.clip((XX - 5) * U + 0.5, 0, 1) * (1 - around(1 - blade, 0.06)), 0)
		self.blade = a.copy()
		put(a, INK, both((5, 1.95), ((5.22, 1.95),), ((5.30, 2.5), (5.30, 3.0), (5.20, 3.65)), ((5, 3.65),)), 0.08)      # grip
		put(a, "#000000", slivers(*[(((4.68, y + 0.09), (5.0, y + 0.02), (5.32, y - 0.09)), 0.085) for y in (2.25, 2.55, 2.85, 3.15, 3.42)]), 0)
		put(a, INK, dots((5, 1.62, 0.36)), 0.08)
		put(a, self.RED[1], dots((5, 1.62, 0.18)), 0.05)
		put(a, INK, both((5, 3.58), ((5.6, 3.62), (6.2, 3.75), (6.75, 3.35)), ((7.1, 3.2), (7.25, 3.65), (6.95, 3.85)), ((6.5, 4.25), (5.7, 4.25), (5, 4.45))), 0.08)
		put(a, "#000000", slivers(*twin([(((5.3, 3.95), (5.9, 4.02), (6.6, 3.75)), 0.07)])), 0)
		put(a, self.RED[1], both((5, 3.78), ((5.17, 4.0),), ((5, 4.22),)), 0.05)
		self.dagger = a
		self.over = np.clip(a.max(-1) * 8, 0, 1)

	def heart(self, a, k):
		f = lambda x, y: (5 + (x - 5) * k, 8.8 + (y - 8.8) * k)
		m = lambda *path: (f(*path[0]), *[tuple(f(*q) for q in seg) for seg in path[1:]])
		full = m((5, 6.75), ((5.7, 5.0), (8.55, 5.0), (8.55, 7.65)), ((8.55, 9.8), (6.2, 10.9), (5, 12.75)))
		body = both(*full)
		put(a, self.RED[1], body, 0.10)
		core = shape(m((8.0, 5.9), ((8.4, 8.6), (6.6, 9.9), (3.9, 11.3)), ((5, 13.5),), ((9.5, 11),), ((9.5, 5.9),), ((8.0, 5.9),)))
		put(a, self.RED[0], body * core, 0)
		put(a, self.RED[2], shape(m((2.05, 7.7), ((2.0, 6.7), (2.7, 6.1), (3.5, 6.2)), ((2.95, 6.45), (2.55, 6.9), (2.45, 7.75)), ((2.4, 8.0), (2.1, 8.0), (2.05, 7.7)))), 0)
		put(a, self.RED[2], dots((*f(2.38, 8.45), 0.15 * k)), 0)

	def frame(self, i):
		p = i / N
		a = self.dagger.copy()
		beat = lambda t: np.exp(-(((p - t + 0.5) % 1 - 0.5) / 0.045) ** 2)
		k = 1 + 0.045 * (beat(0.12) + 0.65 * beat(0.28) + beat(0.62) + 0.65 * beat(0.78))
		self.heart(a, k)
		# the blade goes in at the front: its upper part lies over the heart down to the cut
		cut = np.clip((8.05 - 0.35 * np.sqrt(np.clip(1 - ((XX - 5) / 0.8) ** 2, 0, 1)) + 0.35 - YY) * U + 0.5, 0, 1)
		put(a, "#000000", np.clip((1 - np.hypot((XX - 5) / 0.86, (YY - 8.12) / 0.24)) * 24, 0, 1), 0)
		top = self.over * cut
		black = np.maximum(top, around(top, 0.08) * cut)
		a = a * (1 - black[..., None]) + self.dagger * top[..., None]
		# blood gathers at the tip and falls twice per loop
		for t in (0.0, 0.5):
			q = (p - t) % 1
			grow, fall = smoothstep(0.0, 0.45, q), np.clip((q - 0.5) / 0.3, 0, 1)
			y, r = 14.62 + 2.6 * fall ** 2, 0.17 * grow
			if r > 0.02 and fall < 1:
				put(a, self.RED[1], shape(((5, y - r * 2.1), ((5 + r * 0.5, y - r), (5 + r, y - r * 0.4), (5 + r, y + r * 0.1)), ((5 + r, y + r * 1.3), (5 - r, y + r * 1.3), (5 - r, y + r * 0.1)), ((5 - r, y - r * 0.4), (5 - r * 0.5, y - r), (5, y - r * 2.1)))), 0.05)
		return out(moved(a, *seat(0.84, 0.0, 0.16)))


# ---- on white cloth: fox mask, cherry branch, ace of spades ----

class Kitsune:
	RED, DEEP, GOLD, SHADE = "#e0182d", "#9c0f1f", "#ffc02e", "#d6d3cb"

	def __init__(self):
		a = np.zeros((H, W, 3), np.float32)
		face = both((5, 5.45), ((5.6, 5.4), (6.15, 5.3), (6.5, 5.0)), ((6.95, 4.1), (7.45, 3.2), (8.15, 2.3)), ((8.7, 3.8), (8.75, 5.2), (8.4, 6.5)), ((8.5, 7.7), (8.0, 8.7), (7.2, 9.45)), ((6.6, 10.0), (6.45, 10.6), (6.15, 11.1)), ((5.85, 11.65), (5.4, 11.8), (5, 11.8)))
		put(a, "#ffffff", face, 0.0)
		# one flat shadow down the right side
		put(a, self.SHADE, face * shape(((8.3, 2.0), ((8.0, 4.6), (7.75, 5.8), (7.75, 6.7)), ((7.7, 8.3), (6.6, 9.1), (6.1, 10.1)), ((5.8, 10.8), (5.6, 11.3), (5.2, 12.2)), ((9.5, 12.2),), ((9.5, 2.0),), ((8.3, 2.0),))), 0)
		red, black = self.RED, "#000000"
		put(a, red, both((7.05, 5.15), ((7.3, 4.5), (7.65, 3.8), (7.98, 3.3)), ((8.22, 4.3), (8.2, 5.1), (7.98, 5.95)), ((7.75, 5.6), (7.4, 5.3), (7.05, 5.15))), 0.05)
		put(a, red, both((5.55, 8.55), ((5.95, 7.7), (6.9, 7.3), (8.05, 6.45)), ((7.95, 7.5), (7.35, 8.4), (6.6, 8.55)), ((6.2, 8.65), (5.85, 8.6), (5.55, 8.55))), 0)
		put(a, black, both((5.85, 8.38), ((6.2, 7.85), (6.8, 7.6), (7.55, 7.15)), ((7.3, 7.9), (6.95, 8.25), (6.5, 8.35)), ((6.25, 8.42), (6.05, 8.42), (5.85, 8.38))), 0)
		drop = lambda y, h, w: both((5, y), ((5 + w * 0.3, y + h * 0.4), (5 + w, y + h * 0.55), (5 + w, y + h * 0.8)), ((5 + w, y + h), (5 + w * 0.4, y + h), (5, y + h)))
		put(a, red, drop(5.75, 1.25, 0.24), 0)
		put(a, red, both((5.28, 6.95), ((5.62, 6.7), (5.72, 6.25), (5.62, 5.8)), ((5.98, 6.25), (5.95, 6.95), (5.28, 6.95))), 0)
		pts = [(6.15 + 0.32 * k, 6.72 - 0.17 * k, 0.085 - 0.012 * k) for k in range(4)]
		put(a, red, dots(*pts, *[(10 - x, y, r) for x, y, r in pts]), 0)
		put(a, red, slivers(*twin([(((6.35, 9.35), (6.95, 9.15), (7.65, 8.55)), 0.16), (((6.25, 9.75), (6.75, 9.65), (7.2, 9.3)), 0.13)])), 0)
		put(a, black, both((5, 10.25), ((5.25, 10.25), (5.5, 10.3), (5.5, 10.45)), ((5.45, 10.68), (5.2, 10.8), (5, 10.85))), 0)
		put(a, black, slivers(*twin([(((5.0, 10.8), (5.2, 11.15), (5.75, 11.0)), 0.08), (((5.35, 9.0), (5.42, 9.5), (5.35, 9.95)), 0.06)])), 0)
		self.face, self.solid = a, face

	def frame(self, i):
		p = i / N
		a = sheet()
		put(a, self.RED, dots((5, 6.9, 3.75)), 0)
		for side in (-1, 1):
			sway = lambda q: 0.16 * np.sin(TAU * (p - 0.22 * q) + (0.6 if side > 0 else 0)) * q ** 1.3
			at = lambda q, dx=0.0: (5 + side * (3.32 + 0.28 * np.sin(2.2 * q)) + sway(q) + dx, 7.0 + 3.15 * q)
			line = [at(q) for q in np.linspace(0, 1.45, 9)]
			put(a, self.RED, limb(line, 0.16, 0.16), 0.07)
			x, y = at(1.45)
			lean = 0.9 * (at(1.45)[0] - at(1.25)[0])
			put(a, self.RED, shape(((x - 0.17, y), ((x - 0.24, y + 0.5), (x - 0.34 + lean, y + 1.0), (x - 0.40 + lean, y + 1.55)), ((x - 0.1 + lean, y + 1.66), (x + 0.1 + lean, y + 1.66), (x + 0.40 + lean, y + 1.55)), ((x + 0.34 + lean, y + 1.0), (x + 0.24, y + 0.5), (x + 0.17, y)))), 0.07)
			put(a, "#000000", slivers(*[(((x + d * 0.4, y + 0.35), (x + d * 0.7 + lean * 0.5, y + 0.9), (x + d + lean, y + 1.5)), 0.05) for d in (-0.2, 0.0, 0.2)]), 0)
			put(a, self.GOLD, shape(((x - 0.24, y - 0.12), ((x + 0.24, y - 0.12),), ((x + 0.26, y + 0.2),), ((x - 0.26, y + 0.2),))), 0.06)
			bx, by = at(0.62)
			put(a, self.GOLD, dots((bx, by, 0.30)), 0.07)
			put(a, "#000000", np.maximum(slivers((((bx - 0.28, by - 0.02), (bx, by + 0.04), (bx + 0.28, by - 0.02)), 0.06)), dots((bx, by + 0.15, 0.065))), 0)
		a = a * (1 - around(self.solid, 0.10))[..., None]
		a = a * (1 - self.solid)[..., None] + self.face * self.solid[..., None]
		# eyes: a gold slit that opens and narrows
		lid = (0.75 + 0.25 * np.cos(TAU * p)) * (1 - 0.95 * np.exp(-((p - 0.6) / 0.03) ** 2))
		f = lambda x, y: (x, 8.02 - (x - 6.6) * 0.42 + y * lid)
		put(a, self.GOLD, both(f(6.25, 0.05), (f(6.4, -0.20), f(6.75, -0.22), f(7.05, 0.02)), (f(6.8, 0.17), f(6.45, 0.18), f(6.25, 0.05))), 0)
		return out(moved(a, *seat(0.86, 0.1), PAPER))


class Sakura:
	EDGE = True      # the branch grows in over the edge, so the side of the cape continues it
	PALE, PINK, DEEP, SUN = "#ffdce9", "#ff9fc6", "#d92f74", "#ffb3cd"
	# x, y, size, turn, how far it is turned away (1 = seen from the front), direction of that
	FLOWERS = ((8.35, 4.75, 0.92, 0.9, 0.72, 0.6), (3.55, 4.25, 0.80, 0.2, 0.80, 2.2), (6.15, 7.35, 0.88, 0.5, 0.66, 1.5), (4.35, 7.45, 0.95, 1.1, 0.78, 2.6), (1.95, 10.35, 0.80, 0.3, 0.70, 2.4),
	           (7.05, 5.15, 1.22, 0.25, 0.96, 0.0), (5.15, 6.35, 1.05, 0.8, 0.94, 1.0), (2.95, 9.55, 1.05, 0.1, 0.95, 0.4))
	# stem from the wood, bud at its end
	BUDS = (((5.9, 3.55), (5.6, 3.0), (5.05, 2.75)), ((4.2, 3.6), (3.4, 3.1), (2.75, 3.15)), ((7.75, 8.0), (8.0, 8.8), (7.85, 9.55)), ((7.75, 8.0), (8.4, 8.5), (8.75, 9.1)),
	        ((2.6, 10.3), (2.75, 11.2), (2.45, 11.95)), ((2.3, 9.3), (1.6, 8.9), (1.25, 8.3)), ((3.6, 8.5), (4.45, 9.0), (4.55, 9.9)))

	def __init__(self):
		a = sheet()
		self.sun = dots((4.7, 7.2, 3.0))
		branch = ((10.6, 2.3), (9.0, 3.5), (7.4, 4.9), (5.7, 6.0), (4.4, 7.7), (3.0, 9.3), (2.1, 10.5))
		wood = np.max([limb(q, w, e, 0.10) for q, w, e in (
			(branch, 0.98, 0.24), (((8.4, 4.1), (6.9, 3.9), (5.6, 3.5), (4.1, 3.6), (3.3, 4.2)), 0.44, 0.13),
			(((6.6, 5.4), (7.0, 6.6), (7.6, 7.5), (7.8, 8.1)), 0.36, 0.11), (((9.3, 3.3), (9.2, 2.4), (8.7, 1.6)), 0.32, 0.09), (((3.9, 8.3), (3.2, 8.7), (2.2, 9.2)), 0.18, 0.08))], 0)
		put(a, "#000000", wood, 0)
		put(a, PAPER, slivers((((9.35, 3.1), (8.75, 3.55), (8.1, 4.1)), 0.07), (((5.3, 6.4), (4.7, 7.2), (4.2, 7.95)), 0.06), (((7.6, 3.97), (6.7, 3.8), (5.9, 3.55)), 0.05)) * wood, 0)
		ends = (*self.BUDS, ((9.0, 2.0), (8.85, 1.75), (8.6, 1.35)))
		put(a, "#000000", np.max([limb(q, 0.075, 0.06) for q in ends], 0), 0)
		for q in ends:
			(x0, y0), (x, y) = q[1], q[2]
			t = np.arctan2(y - y0, x - x0)
			f = lambda u, v: (x + u * np.cos(t) - v * np.sin(t), y + u * np.sin(t) + v * np.cos(t))
			put(a, self.PINK, shape((f(0, 0), (f(0.05, -0.36), f(0.42, -0.34), f(0.72, 0)), (f(0.42, 0.34), f(0.05, 0.36), f(0, 0)))), 0.045)
			put(a, self.PALE, shape((f(0.12, -0.12), (f(0.25, -0.25), f(0.45, -0.18), f(0.62, 0)), (f(0.4, 0.0), f(0.25, -0.02), f(0.12, -0.12)))), 0)
			put(a, self.DEEP, shape((f(-0.12, 0), (f(-0.05, -0.2), f(0.1, -0.24), f(0.3, -0.22)), (f(0.2, -0.05), f(0.2, 0.05), f(0.3, 0.22)), (f(0.1, 0.24), f(-0.05, 0.2), f(-0.12, 0)))), 0.04)
		self.tree = a

	def flower(self, a, c, r, turn, squash, away):
		"""Five petals notched at the tip; squash and away tip the whole blossom out of the plane."""
		ca, sa = np.cos(away), np.sin(away)

		def at(x, y, t):
			x, y = x * np.cos(t) - y * np.sin(t), x * np.sin(t) + y * np.cos(t)
			u, v = (x * ca + y * sa) * squash, -x * sa + y * ca
			return c[0] + r * (u * ca - v * sa), c[1] + r * (u * sa + v * ca)

		def part(t, *path):
			g = lambda q: at(*q, t)
			back = [tuple((x, -y) for x, y in seg) for seg in path[1:]]
			return shape((g(path[0]), *[tuple(map(g, seg)) for seg in path[1:]]), (g(path[0]), *[tuple(map(g, seg)) for seg in back]))
		turns = [turn + TAU * k / 5 for k in (0, 2, 4, 1, 3)]
		for t in turns:
			put(a, self.PALE, part(t, (0.02, 0), ((0.22, -0.10), (0.28, -0.46), (0.64, -0.45)), ((0.90, -0.44), (1.04, -0.24), (1.02, -0.10)), ((0.87, 0),)), 0.045)
			put(a, self.PINK, part(t, (0.02, 0), ((0.2, -0.08), (0.26, -0.27), (0.46, -0.25)), ((0.50, -0.14), (0.58, -0.06), (0.70, 0))), 0)
		for t in turns:
			put(a, self.DEEP, part(t, (0.0, 0), ((0.10, -0.12), (0.20, -0.07), (0.34, 0))), 0)
		fine = [turn + TAU * (k + 0.5) / 5 + d for k in range(5) for d in (-0.2, 0.2)]
		tips = [at(0.44 + 0.07 * (k % 2), 0, t) for k, t in enumerate(fine)]
		put(a, self.DEEP, slivers(*[((at(0.05, 0, t), at(0.25, 0, t), q), 0.045) for t, q in zip(fine, tips)]), 0)
		put(a, self.DEEP, dots(*[(*q, 0.042) for q in tips]), 0)
		put(a, PAPER, dots((*c, 0.075 * r)), 0)

	def frame(self, i):
		p = i / N
		a = self.tree.copy()
		for k, (cx, cy, r, t, squash, away) in enumerate(self.FLOWERS):
			self.flower(a, (cx, cy), r, t + 0.05 * np.sin(TAU * p + k * 1.3), squash, away)
		# the branch nods: nothing moves where it enters, most at its tip
		far = np.clip((9.5 - XX) / 7.5, 0, 1.2) ** 1.5
		a = moved(a, XX - 0.05 * np.sin(TAU * p + 0.8) * far, YY - 0.9 - 0.13 * np.sin(TAU * p) * far, PAPER)
		# the sun stands still behind it: only bare cloth takes its colour
		bare = np.clip(1 - np.abs(a - PAPER).max(-1) * 12, 0, 1) * self.sun
		for k, (sx, sy, size, late) in enumerate(((4.6, 8.1, 0.44, 0.0), (7.2, 7.1, 0.40, 0.42), (6.3, 9.2, 0.36, 0.74), (3.2, 11.1, 0.40, 0.26), (8.6, 6.3, 0.34, 0.60))):
			q = (p + late) % 1
			grow = smoothstep(0, 0.10, q) * smoothstep(1.0, 0.86, q)
			if k == 0:
				a = a + (rgb(self.SUN) - a) * bare[..., None]
			if grow > 0.05:
				w = TAU * (1.4 * q + 0.2 * k)
				petal(a, (sx + 0.55 * np.sin(w) - 1.6 * q, sy + (14.6 - sy) * q ** 1.15), size * grow, 1.0 + 1.6 * np.sin(w + 0.7), 0.6 + 0.3 * np.cos(w * 1.3), (None, self.PINK, self.PALE), 0.045)
		return out(a)


class Ace:
	RED = "#e0182d"

	@staticmethod
	def spade(cx, cy, k, flip=1):
		f = lambda x, y: (cx + flip * k * x, cy + flip * k * y)
		half = ((0, -4.6), ((0.6, -3.0), (3.45, -1.5), (3.45, 1.0)), ((3.45, 2.95), (1.45, 3.4), (0.42, 2.0)), ((0.5, 3.4), (0.95, 4.3), (1.7, 4.75)), ((0, 4.75),))
		m = lambda q: tuple(f(*w) for w in q)
		left = [tuple((-x, y) for x, y in seg) for seg in half[1:]]
		return shape((f(*half[0]), *[m(q) for q in half[1:]]), (f(*half[0]), *[m(q) for q in left]))

	def __init__(self):
		a = sheet()
		big = self.spade(5, 8.0, 0.90)
		put(a, "#000000", big, 0)
		deep = ndimage.distance_transform_edt(big > 0.5) / U
		put(a, INK, np.clip((0.028 - np.abs(deep - 0.22)) * U + 0.5, 0, 1), 0)
		put(a, INK, slivers(*twin([
			(curl(6.15, 6.35, 0.34, 1.9, -1.3, ((5.75, 5.9), (5.3, 5.5), (5.06, 4.9))), 0.10),
			(curl(7.15, 9.75, 0.34, -1.2, 1.3, ((6.7, 10.1), (6.0, 9.95), (5.2, 9.6))), 0.10),
			(curl(6.0, 10.05, 0.0001, 0, 0.1, ((5.6, 10.6), (5.2, 11.0), (5.08, 11.6))), 0.08),
			(((6.6, 6.75), (7.1, 7.0), (7.45, 7.6)), 0.09),
			(((5.35, 12.0), (5.7, 12.05), (6.0, 12.0)), 0.06),
		])), 0)
		pts = [(6.75, 6.2, 0.07), (7.62, 8.95, 0.07), (5.5, 6.45, 0.06), (6.3, 9.55, 0.06)]
		put(a, INK, dots((5, 5.75, 0.09), (5, 5.4, 0.06), *pts, *[(10 - x, y, r) for x, y, r in pts]), 0)
		# index marks of the card
		for cx, cy, f in ((1.35, 1.75, 1), (8.65, 14.25, -1)):
			g = lambda x, y: (cx + f * x, cy + f * y)
			bar = lambda *q: shape((g(*q[0]), *[(g(*w),) for w in q[1:]]))
			letter = np.max([bar((-0.09, -0.8), (0.13, -0.8), (0.62, 0.62), (0.32, 0.62)), bar((-0.13, -0.8), (0.0, -0.8), (-0.42, 0.62), (-0.55, 0.62)), bar((-0.38, 0.05), (0.36, 0.05), (0.40, 0.2), (-0.42, 0.2)),
			                 bar((-0.72, 0.55), (-0.25, 0.55), (-0.25, 0.68), (-0.72, 0.68)), bar((0.15, 0.55), (0.78, 0.55), (0.78, 0.68), (0.15, 0.68))], 0)
			put(a, "#000000", letter, 0)
			put(a, self.RED, self.spade(*g(0, 1.45), 0.13, f), 0)
		self.card = a

	def frame(self, i):
		p = i / N
		a = self.card.copy()
		lid = 1 - 0.96 * (np.exp(-((p - 0.47) / 0.028) ** 2) + np.exp(-((p - 0.94) / 0.028) ** 2))
		look = 0.42 * (smoothstep(0.08, 0.16, p) - 2 * smoothstep(0.44, 0.50, p) + smoothstep(0.90, 0.95, p))
		f = lambda x, y: (5 + x, 8.1 + y * lid)
		eye = both(f(0, -0.92), (f(0.8, -0.92), f(1.45, -0.5), f(1.95, 0.05)), (f(1.4, 0.55), f(0.75, 0.80), f(0, 0.80)))
		put(a, INK, eye, 0)
		iris = np.hypot(XX - 5 - look, YY - 8.05)
		put(a, self.RED, eye * np.clip((0.70 - iris) * U + 0.5, 0, 1), 0)
		put(a, "#000000", eye * np.maximum(np.clip((0.06 - np.abs(iris - 0.70)) * U + 0.5, 0, 1), np.clip((0.32 - iris) * U + 0.5, 0, 1)), 0)
		put(a, INK, eye * dots((5 + look + 0.24, 7.8, 0.12)), 0)
		top = lambda x: 8.1 - (1.12 - 0.30 * (abs(x) / 1.5) ** 2) * (0.35 + 0.65 * lid)
		put(a, INK, slivers(*twin([(((5 + x, top(x)), (5 + x * 1.12, top(x) - 0.2), (5 + x * 1.26, top(x) - 0.42)), 0.09) for x in (0.45, 0.95, 1.42)]), (((5, top(0)), (5, top(0) - 0.24), (5, top(0) - 0.5)), 0.09)), 0)
		# one red tear per loop, down to the foot of the spade
		q = np.clip((p - 0.5) / 0.38, 0, 1)
		size = 0.20 * smoothstep(0, 0.25, q) * smoothstep(1, 0.86, q)
		if size > 0.02:
			y = 9.15 + 2.2 * np.clip((q - 0.25) / 0.75, 0, 1) ** 1.8
			put(a, self.RED, shape(((5, y - size * 1.9), ((5 + size * 0.5, y - size * 0.8), (5 + size, y - size * 0.3), (5 + size, y + size * 0.2)), ((5 + size, y + size * 1.3), (5 - size, y + size * 1.3), (5 - size, y + size * 0.2)), ((5 - size, y - size * 0.3), (5 - size * 0.5, y - size * 0.8), (5, y - size * 1.9)))), 0.04)
		return out(moved(a, *seat(0.88, 0.0), PAPER))


class Wave:
	SEA, LIGHT, SUN = "#1b4fa8", "#6db4f2", "#e8262f"

	def __init__(self):
		self.disc = np.hypot(XX - 5, YY - 8)
		self.hull = shape(((0.95, 9.4), ((2.2, 10.6), (3.9, 10.8), (5.0, 10.0)), ((6.1, 9.1), (6.3, 7.6), (5.3, 6.9)), ((4.5, 6.3), (3.5, 6.5), (2.9, 7.3)), ((2.3, 5.2), (4.0, 3.4), (6.0, 3.6)),
		                   ((8.2, 3.8), (9.2, 6.2), (8.95, 8.6)), ((8.6, 11.0), (7.0, 12.1), (5.0, 12.1)), ((3.0, 12.1), (1.4, 11.2), (0.95, 9.4))))
		self.lines = slivers((((4.2, 11.6), (6.6, 10.7), (7.4, 8.4), (6.6, 6.2), (4.9, 5.5)), 0.42), (((5.6, 11.8), (7.6, 10.6), (8.3, 8.4), (7.7, 6.0), (6.4, 4.9)), 0.34), (((3.4, 11.1), (5.6, 10.3), (6.6, 8.6), (6.2, 7.0), (5.2, 6.3)), 0.22))
		p, _ = spline(((7.7, 4.3), (6.4, 3.65), (4.9, 3.85), (3.6, 4.8), (2.95, 6.1), (2.95, 7.1)), 13)
		self.crest = p
		self.claws = [((6.3, 4.2), (6.0, 5.0), (5.5, 5.35)), ((5.2, 4.4), (5.0, 5.3), (4.45, 5.75)), ((4.4, 4.9), (4.4, 5.9), (3.85, 6.5)), ((3.1, 6.2), (3.2, 7.2), (2.6, 7.85)), ((3.0, 5.6), (2.3, 6.2), (1.75, 6.25))]

	def frame(self, i):
		p = i / N
		a = sheet()
		put(a, self.SUN, dots((3.9, 6.6, 2.9)), 0)
		w = sheet() * 0 + np.array([0, 1, 0], np.float32)      # a key colour, so the wave can lean as one piece
		put(w, self.SEA, self.hull, 0.09)
		put(w, self.LIGHT, self.lines * self.hull, 0)
		foam = dots(*[(x, y, 0.40 + 0.13 * np.sin(k * 2.4) + 0.05 * np.sin(TAU * p + k)) for k, (x, y) in enumerate(self.crest)])
		hooks = [limb((q[0], q[1], (q[2][0] + 0.10 * np.sin(TAU * p + k), q[2][1] + 0.08 * np.cos(TAU * p + k))), 0.62, 0.10) for k, q in enumerate(self.claws)]
		foam = np.maximum(foam, np.max(hooks, 0))
		put(w, PAPER, foam, 0.075)
		put(w, self.LIGHT, slivers(*[(((x + 0.18, y + 0.02), (x + 0.02, y + 0.18), (x - 0.18, y + 0.14)), 0.08) for x, y in self.crest[1:-2:2]]) * foam, 0)
		up = np.clip((11.5 - YY) / 8, 0, 1) ** 1.4
		solid = np.maximum(self.hull, foam)
		solid = np.maximum(solid, around(solid, 0.08))
		x, y = XX + 0.20 * np.sin(TAU * p) * up, YY + 0.12 * np.cos(TAU * p) * up
		cover = moved(np.repeat(solid[..., None], 3, -1), x, y)
		a = a * (1 - cover) + moved(w * solid[..., None], x, y)
		# two low swells run through in front, cut round by the emblem
		round_ = np.clip((4.12 - self.disc) * U + 0.5, 0, 1)
		for y0, h, ph, col in ((10.55, 0.26, 0.0, self.LIGHT), (11.15, 0.24, 0.45, self.SEA)):
			top = y0 + h * np.sin(TAU * (XX / 3.3 + p + ph)) + 0.08 * np.sin(TAU * (XX / 1.65 + 2 * p + ph))
			band = np.clip((YY - top) * U * 0.8 + 0.5, 0, 1) * round_
			put(a, PAPER, band, 0.08)
			put(a, "#000000", np.clip((YY - top - 0.20) * U * 0.8 + 0.5, 0, 1) * round_, 0)
			put(a, col, np.clip((YY - top - 0.28) * U * 0.8 + 0.5, 0, 1) * round_, 0)
		# spray thrown off the crest
		for k, (sx, sy, vx, vy, r) in enumerate(((3.4, 4.3, -1.5, -2.2, 0.15), (4.6, 3.4, -1.2, -2.0, 0.12), (2.6, 5.6, -1.3, -1.4, 0.13), (5.6, 3.2, -1.7, -1.7, 0.10), (2.9, 4.9, -1.9, -1.9, 0.09))):
			q = (p + k * 0.37) % 1
			size = r * smoothstep(0, 0.15, q) * smoothstep(1, 0.75, q)
			if size > 0.02:
				put(a, PAPER, dots((sx + vx * q, sy + vy * q + 2.9 * q * q, size)), 0.055)
		return out(moved(a, *seat(0.94, 0.1), PAPER))


class Medusa:
	NIGHT, PALE, MID, DEEP = "#070c20", "#d6f1ff", "#6cc4ff", "#2a63d9"

	def frame(self, i):
		p = i / N
		a = np.ones((H, W, 3), np.float32) * rgb(self.NIGHT)
		beat = np.sin(TAU * p)
		wide, tall = 1 + 0.07 * beat, 1 - 0.06 * beat
		f = lambda x, y: (5 + x * wide, 6.2 + y * tall)

		def strand(x0, length, sway, ph):
			k = np.linspace(0, 1, 9)
			return list(zip(5 + x0 * wide * (1 - 0.2 * k) + sway * k ** 0.9 * np.sin(TAU * (p - 0.8 * k + ph)), 6.2 + k * length))
		for x0, n, h in ((-2.2, 5.6, 0.0), (-0.75, 7.4, 0.1), (0.75, 7.0, 0.18), (2.2, 5.2, 0.06)):
			put(a, self.DEEP, limb(strand(x0, n, 0.4, h), 0.17, 0.07), 0)
		for x0, n, h in ((-1.45, 5.0, 0.05), (1.45, 4.7, 0.15), (0.0, 6.0, 0.1)):
			put(a, self.MID, limb(strand(x0, n, 0.5, h), 0.80, 0.06), 0.08)
		hem = []
		for k in range(5):
			x1 = 3.0 - 1.2 * (k + 1)
			hem.append((f(x1 + 1.0, 0.65), f(x1 + 0.2, 0.65), f(x1, 0.05)))
		dome = shape((f(-3.0, 0.05), (f(-3.4, -2.5), f(-1.9, -4.1), f(0, -4.1)), (f(1.9, -4.1), f(3.4, -2.5), f(3.0, 0.05)), *hem))
		put(a, self.PALE, dome, 0.08)
		# one flat shadow along the right side and the hem
		lit = shape((f(-4, 1), (f(-4, -5),), (f(1.2, -5),), (f(2.9, -2.6), f(2.2, -0.75), f(-0.2, -0.7)), (f(-1.6, -0.65), f(-2.6, -0.8), f(-4, -1.1)), (f(-4, 1),)))
		low = shape((f(-4, -1.1), (f(-2.6, -0.8), f(-1.6, -0.65), f(-0.2, -0.7)), (f(2.2, -0.75), f(2.9, -2.6), f(1.2, -5)), (f(5, -5),), (f(5, 2),), (f(-4, 2),), (f(-4, -1.1),)))
		put(a, self.MID, dome * np.maximum(low, 1 - np.maximum(lit, low)), 0)
		put(a, "#ffffff", slivers(((f(-2.3, -1.7), f(-1.95, -2.75), f(-1.1, -3.4)), 0.22)), 0)
		x, y = seat(0.84, 0.4 - 0.18 * np.sin(TAU * p - 1.1), 0.16)
		return out(moved(a, x, y, rgb(self.NIGHT)))


class Eightball:
	FIRE = ("#e8261c", "#ff8a14", "#ffd633")
	# x of the root, height, half width, phase, speed
	TONGUES = ((2.75, 4.6, 0.55, 0.1, 1), (3.55, 6.7, 0.72, 0.55, 1), (4.45, 6.0, 0.75, 0.9, 2), (5.25, 8.3, 0.85, 0.3, 1), (6.15, 6.2, 0.75, 0.7, 2), (6.85, 6.9, 0.66, 0.05, 1), (7.4, 4.2, 0.5, 0.45, 1))
	C, R = (5.0, 10.0), 2.75

	def flames(self, p):
		total = np.zeros((H, W), np.float32)
		for bx, tall, half, ph, speed in self.TONGUES:
			tall = tall * (1 + 0.10 * np.sin(TAU * (speed * p + ph)))
			c = (self.C[1] + 0.4 - YY) / tall
			over, c = np.maximum(c - 1, 0) * tall, np.clip(c, 0, 1)
			mid = bx + 0.55 * c ** 1.1 * np.sin(TAU * (speed * p + ph - 0.75 * c))
			wide = half * (1 + 0.4 * np.sin(np.pi * np.clip(c * 1.4, 0, 1))) * (1 - c ** 1.4)
			total += np.exp(np.clip(wide - np.abs(XX - mid) - 2 * over, -4, 2) * 11)
		f = np.log(total) / 11
		ball = self.R + 0.38 - np.hypot(XX - self.C[0], YY - self.C[1])
		# under the middle of the ball the fire only hugs it
		f = f - 1.6 * np.maximum(YY - self.C[1], 0) ** 1.5
		return np.logaddexp(f * 6, ball * 6) / 6

	def frame(self, i):
		p = i / N
		a = sheet()
		f = self.flames(p)
		up = np.clip((9.0 - YY) / 6.5, 0, 1)
		for k, (level, lift) in enumerate(((0.0, 0.0), (0.20, 0.10), (0.42, 0.30))):
			put(a, self.FIRE[k], np.clip((f - level - lift * up) * U + 0.5, 0, 1), 0 if k else 0.09)
		# sparks that come loose from the tips
		for k, (x, r) in enumerate(((3.1, 0.15), (6.9, 0.17), (4.4, 0.12), (6.0, 0.11))):
			q = (p + k * 0.27) % 1
			size = r * smoothstep(0, 0.2, q) * smoothstep(1, 0.6, q)
			if size > 0.03:
				put(a, self.FIRE[1], dots((x + 0.3 * np.sin(TAU * q + k), 4.6 - 2.6 * q, size)), 0.055)
		cx, cy = self.C
		r = np.hypot(XX - cx, YY - cy)
		ball = np.clip((self.R - r) * U + 0.5, 0, 1)
		put(a, "#0b0b0d", ball, 0.05)
		put(a, PAPER, slivers((((cx - 2.25, cy - 0.75), (cx - 1.85, cy - 1.6), (cx - 1.0, cy - 2.2)), 0.30)), 0)
		# the number rocks a little, as if the ball rolled to and fro
		t = 0.16 * np.sin(TAU * p)
		nx, ny = cx + 0.30 + 0.35 * np.sin(TAU * p), cy - 0.05
		put(a, PAPER, dots((nx, ny, 1.32)), 0)
		u, v = (XX - nx) * np.cos(t) + (YY - ny) * np.sin(t), -(XX - nx) * np.sin(t) + (YY - ny) * np.cos(t)
		oval = lambda y0, rx, ry: np.clip((1 - np.hypot(u / rx, (v - y0) / ry)) * min(rx, ry) * U + 0.5, 0, 1)
		eight = np.maximum(oval(-0.42, 0.50, 0.46), oval(0.40, 0.60, 0.54)) * (1 - oval(-0.42, 0.20, 0.21)) * (1 - oval(0.40, 0.26, 0.26))
		put(a, "#0b0b0d", eight, 0)
		return out(moved(a, *seat(0.88, 0.35), PAPER))


class Katana:
	STEEL, KEEN, RED, DARK, GOLD = "#ffffff", "#b4c3d6", "#e3202c", "#9c1020", "#f2b632"

	def __init__(self):
		y = np.linspace(10.5, 1.9, 60)
		mid = 5 + 0.95 * ((10.5 - y) / 9.4) ** 2
		self.mid = lambda v: 5 + 0.95 * ((10.5 - v) / 9.4) ** 2
		poly = lambda l, r, tip: draw(lambda c, paint: c.drawPath(_poly(np.vstack([np.stack([mid + l, y], 1), tip, np.stack([mid + r, y], 1)[::-1]])), paint))
		self.blade = poly(-0.33, 0.33, [(5.62, 1.45), (5.88, 1.05), (6.36, 0.62)])
		self.keen = poly(-0.33, -0.06, [(5.62, 1.45), (5.88, 1.05), (6.36, 0.62), (5.98, 1.35)])
		a = sheet()
		put(a, self.STEEL, self.blade, 0.09)
		put(a, self.KEEN, self.keen, 0)
		groove = [(self.mid(v) + 0.14, v) for v in (9.9, 7.5, 5.0, 3.0)]
		put(a, "#000000", limb(groove, 0.07, 0.04), 0)
		bar = lambda x, y0, y1: shape(((5 - x, y0), ((5 + x, y0),), ((5 + x, y1),), ((5 - x, y1),), ((5 - x, y0),)))
		put(a, self.GOLD, bar(0.50, 10.05, 10.6), 0.07)
		put(a, "#0b0b0d", bar(0.46, 10.9, 15.0), 0.05)
		for k in range(6):
			v = 11.35 + 0.64 * k
			put(a, self.RED, shape(((5, v - 0.27), ((5.27, v),), ((5, v + 0.27),), ((4.73, v),), ((5, v - 0.27),))), 0)
			if k < 5:
				put(a, self.RED, shape(((5.46, v + 0.10), ((5.46, v + 0.54),), ((5.24, v + 0.32),), ((5.46, v + 0.10),)), ((4.54, v + 0.10), ((4.54, v + 0.54),), ((4.76, v + 0.32),), ((4.54, v + 0.10),))), 0)
		put(a, self.GOLD, np.clip((1 - np.hypot((XX - 5) / 1.25, (YY - 10.75) / 0.27)) * 0.27 * U + 0.5, 0, 1), 0.09)
		put(a, self.GOLD, bar(0.52, 14.9, 15.3), 0.08)
		self.sword = a

	def frame(self, i):
		p = i / N
		a = self.sword.copy()
		# a light runs up the steel once per loop
		at = 11.5 - 13 * smoothstep(0.05, 0.60, p)
		band = np.clip((0.42 - np.abs(YY - at + 0.6 * (XX - 5))) * U + 0.5, 0, 1) + np.clip((0.10 - np.abs(YY - at - 0.75 + 0.6 * (XX - 5))) * U + 0.5, 0, 1)
		put(a, "#ff8d95", np.clip(band, 0, 1) * self.blade, 0)
		turn = 0.52
		x, y = seat(0.84, -0.1, -turn)
		a = moved(a, x, y, PAPER)
		# the ribbon is tied to the end of the handle and blows in the wind, so it is drawn upright
		cx, cy = 5 + 0.84 * np.sin(turn) * 7.0, 7.9 + 0.84 * np.cos(turn) * 7.0
		for n, drop, wide, ph, col in ((-4.6, 0.9, 0.46, 0.30, self.DARK), (-5.6, -0.7, 0.54, 0.0, self.RED)):
			k = np.linspace(0, 1, 120)
			amp = 0.55 * k ** 0.8
			q = np.stack([cx + n * k, cy + drop * k + amp * np.sin(TAU * (1.15 * k - p + ph))], 1)
			w = wide / 2 * (0.45 + 0.55 * np.sin(np.pi * np.clip(k * 1.1 + 0.12, 0, 1)) ** 0.7)
			line = np.vstack([q - np.stack([0 * k, w], 1), [q[-1] + (0.35, 0)], (q + np.stack([0 * k, w], 1))[::-1]])
			put(a, col, draw(lambda c, paint, line=line: c.drawPath(_poly(line), paint)), 0.08)
		put(a, self.RED, dots((cx, cy, 0.34)), 0.08)
		return out(a)


class Blackcat:
	GOLD, AMBER = "#ffcf3f", "#f0a21c"

	def frame(self, i):
		p = i / N
		a = sheet()
		moon = dots((5, 8, 3.8)) * (1 - dots((6.15, 6.85, 3.25)))
		put(a, self.AMBER, moon, 0.09)
		put(a, self.GOLD, moon * dots((5.45, 7.55, 3.86)), 0)
		put(a, self.AMBER, dots((2.35, 9.1, 0.24), (3.15, 10.0, 0.16), (2.1, 7.7, 0.14)) * moon, 0)
		for k, (x, y, r) in enumerate(((8.3, 4.5, 0.50), (3.7, 3.9, 0.36), (8.9, 7.3, 0.30), (6.3, 3.0, 0.26))):
			r = r * (0.75 + 0.35 * np.sin(TAU * p + k * 1.9))
			tips = [(x, y - 1.35 * r), (x + r, y), (x, y + 1.35 * r), (x - r, y), (x, y - 1.35 * r)]
			put(a, self.GOLD, shape((tips[0], *[((x + 0.12 * (u[0] - x), y + 0.12 * (u[1] - y)), (x + 0.12 * (v[0] - x), y + 0.12 * (v[1] - y)), v) for u, v in zip(tips, tips[1:])])), 0.06)
		k = 1.18
		breath = 1 + 0.012 * np.sin(TAU * p)
		f = lambda x, y: (6.0 + k * x, 10.12 + k * y * breath)
		sway = np.sin(TAU * p)
		put(a, "#000000", limb((f(0.75, -0.25), f(1.55, 0.15), f(1.75 + 0.10 * sway, 1.1), f(1.45 + 0.35 * sway, 2.0), f(1.75 + 0.75 * sway, 2.75)), 0.46, 0.34), 0)
		put(a, "#000000", dots((*f(1.75 + 0.75 * sway, 2.75), 0.17)), 0)
		body = lambda m: (f(0, -2.8), (f(m * 0.55, -2.7), f(m * 0.72, -2.2), f(m * 0.78, -1.75)), (f(m * 0.95, -1.2), f(m * 1.3, -0.6), f(m * 1.08, 0.02)), (f(m * 0.9, 0.2), f(m * 0.3, 0.2), f(0, 0.12)))
		put(a, "#000000", np.maximum(shape(body(1), body(-1)), limb((f(0, -2.7), f(0, -1.5), f(0, 0.03)), 0.2, 0.2)), 0)
		tilt = 0.07 * np.sin(TAU * p + 0.9)
		hx, hy = f(0, -2.9)
		g = lambda x, y: (hx + k * (x * np.cos(tilt) - y * np.sin(tilt)), hy + k * (x * np.sin(tilt) + y * np.cos(tilt)))
		head = lambda m: (g(0, -0.80), (g(m * 0.2, -0.82), g(m * 0.32, -0.80), g(m * 0.42, -0.76)), (g(m * 0.55, -1.05), g(m * 0.75, -1.4), g(m * 0.92, -1.55)), (g(m * 1.08, -1.1), g(m * 1.16, -0.55), g(m * 1.10, -0.05)), (g(m * 1.0, 0.5), g(m * 0.5, 0.72), g(0, 0.72)))
		put(a, "#000000", np.maximum(shape(head(1), head(-1)), limb((g(0, -0.77), g(0, 0), g(0, 0.69)), 0.2, 0.2)), 0)
		lid = 1 - 0.94 * np.exp(-((p - 0.55) / 0.03) ** 2)
		for m in (1, -1):
			put(a, "#ff7fa6", shape((g(m * 0.60, -0.82), (g(m * 0.88, -1.27),), (g(m * 0.94, -0.70),), (g(m * 0.60, -0.82),))), 0)
			eye = shape((g(m * 0.18, 0.02), (g(m * 0.30, 0.02 - 0.36 * lid), g(m * 0.66, 0.02 - 0.46 * lid), g(m * 0.86, -0.18)), (g(m * 0.80, -0.1 + 0.36 * lid), g(m * 0.40, 0.0 + 0.36 * lid), g(m * 0.18, 0.02))))
			put(a, self.GOLD, eye, 0)
			put(a, "#000000", eye * slivers(((g(m * 0.50, -0.42), g(m * 0.50, -0.05), g(m * 0.50, 0.32)), 0.17)), 0)
		put(a, "#ff7fa6", shape((g(-0.09, 0.26), (g(0.09, 0.26),), (g(0, 0.37),), (g(-0.09, 0.26),))), 0)
		put(a, PAPER, slivers(((f(-0.02, -0.85), f(0.0, -0.4), f(0.0, 0.05)), 0.05), ((f(-0.62, -0.95), f(-0.42, -0.5), f(-0.46, 0.02)), 0.05), ((f(0.62, -0.95), f(0.42, -0.5), f(0.46, 0.02)), 0.05)), 0)
		return out(moved(a, *seat(0.92, 0.1), PAPER))


class Snake:
	"""The mark on black: its arrow crawls like the snake in the old phone game, out over the top right corner with its
	body following round the bend, and back in down the right limb. The two bars on the left never move."""
	DARK, BRIGHT = "#c60f2a", "#ee243e"
	WIDE, CY = 7.6, 8.3
	HALF = 28.58     # half the width of a limb, in the units of velo-logo.svg like everything below
	LOOP = 1330.0    # way from one snake to the next: long enough that the first is gone when the second is home
	REST = 0.24

	def __init__(self):
		mark = Mark(self.WIDE, 5, self.CY)
		self.bars = sum(shape((q[0], *[(v,) for v in q[1:]])) for q in mark.polys[:2])
		self.bars_lit = mark.lit * (ndimage.maximum_filter(self.bars, 5) > 0.5)
		k = self.WIDE / 485.7
		self.px = k * U
		x, y = (XX - 5) / k + 250, (YY - self.CY) / k + 250
		c, h = 0.5, 0.75 ** 0.5
		low, left = (250.0, 421.5), (201.5, 337.47)   # the two bends of the centre line
		legs = (((459.85, 58.0), (-c, h)), (low, (-c, -h)), (left, (c, -h)))   # down the right limb, up left, up the arrow
		starts = (0.0, (low[1] - 58) / h, (low[1] - 58 + low[1] - left[1]) / h)
		# which leg a pixel belongs to: right of the gap between the limbs, below the second bend, the rest
		inner = np.where(y < 364.32, 250 + (364.32 - y) * c / h - 15.5 * np.clip((364.32 - y) / 27, 0, 1), 250 + (y - 364.32) * 21.15 / 77.68)
		leg = np.where(x > inner, 0, np.where(y > left[1], 1, 2))
		self.along, self.off, self.level = (np.zeros((H, W), np.float32) for _ in range(3))
		for n, ((px, py), (dx, dy)) in enumerate(legs):
			on = leg == n
			self.along[on] = (starts[n] + (x - px) * dx + (y - py) * dy)[on]
			self.off[on] = ((x - px) * dy - (y - py) * dx)[on]      # positive: left hand of the way it crawls
			self.level[on] = (starts[n] + (y - py) / dy)[on]        # the tail is cut level, like the top of the limb
		self.lit = np.clip(np.where(leg == 0, -self.off, self.off) * self.px + 0.5, 0, 1)
		self.straight = leg != 1     # the barb folds in while the head goes round the bend
		self.floor = np.clip((442 - y) * self.px + 0.5, 0, 1)
		at = lambda qx, qy: (starts[2] + (qx - left[0]) * c - (qy - left[1]) * h, (qx - left[0]) * -h - (qy - left[1]) * c)
		self.tip, self.barb = at(395.85, 58.0), at(260.75, 136.0)

	def body(self, s):
		"""Coverage of the snake after it crawled this far."""
		soft = lambda d: np.clip(d * self.px + 0.5, 0, 1)
		u = self.along - s
		(tu, tv), (bu, bv) = self.tip, self.barb
		slope = np.array([tv - bv, bu - tu]) / np.hypot(tu - bu, tv - bv)
		front = soft((u - bu) * slope[0] + (self.off - bv) * slope[1])
		barb = soft(u - bu) * self.straight
		return front * soft(self.off + self.HALF) * np.maximum(soft(self.HALF - self.off), barb) * soft(self.level - s) * self.floor

	def frame(self, i):
		q = np.clip((i / N - self.REST) / (1 - self.REST), 0, 1)
		s = self.LOOP * (0.55 * smoothstep(0, 1, q) + 0.45 * q)
		a = np.zeros((H, W, 3), np.float32)
		snake = self.body(s)
		if s:
			snake = np.maximum(snake, self.body(s - self.LOOP))
		put(a, self.DARK, np.maximum(self.bars, snake), 0)
		put(a, self.BRIGHT, np.maximum(self.bars_lit, snake * self.lit), 0)
		return out(a)


class Drip:
	"""The mark on white like fresh paint: it runs, stretches and lets drops fall."""
	DARK, BRIGHT = "#c60f2a", "#ee243e"
	# where it runs from (in the units of velo-logo.svg), longest run, radius, phase, whether a drop comes loose
	RUNS = ((52, 119, 1.7, 0.20, 0.35, True), (150, 303, 1.9, 0.23, 0.80, True), (204, 214, 0.42, 0.17, 0.10, False), (250, 438, 2.4, 0.30, 0.0, True), (338, 322, 1.5, 0.20, 0.55, True), (424, 172, 2.1, 0.22, 0.20, True))
	WIDE, CY = 7.6, 7.1

	def __init__(self):
		self.mark = Mark(self.WIDE, 5, self.CY)
		m = self.mark.full > 0.5
		self.dist = ((ndimage.distance_transform_edt(m) - ndimage.distance_transform_edt(~m)) / U).astype(np.float32)

	def frame(self, i):
		p = i / N
		a = sheet()
		k = self.WIDE / 485.7
		body, runs, drops, tails = self.dist, [], [], []
		for x, y, most, r, ph, loose in self.RUNS:
			x, y = 5 + (x - 250) * k, self.CY + (y - 250) * k
			q = (p + ph) % 1
			if loose:
				# it grows, lets go at 0.6 and springs back to a short bead
				z = np.clip((q - 0.6) / 0.4, 0, 1)
				grown = 0.30 * most + 0.70 * most * smoothstep(0.0, 0.6, q)
				long_ = grown if q < 0.6 else most * (0.30 + 0.70 * np.exp(-z * 7) * np.cos(z * 9) * (1 - z))
				if q >= 0.6:
					fall = (q - 0.6) / 0.4
					yy = y + most + 9.0 * fall ** 1.7
					size = r * 1.05 * smoothstep(1.0, 0.8, fall)
					if size > 0.03:
						drops.append((x, yy, size))
			else:
				long_ = most * (0.8 + 0.2 * np.sin(TAU * q))
			t = np.clip((YY - y + 0.25) / (long_ + 0.25), 0, 1)
			run = r * (0.62 + 0.38 * t ** 3) - np.hypot(XX - x, YY - (y - 0.25 + t * (long_ + 0.25)))
			body = np.logaddexp(body * 13, run * 13) / 13
			runs.append(run)
			tails.append((x, y + long_, r))
		cover = np.clip(body * U + 0.5, 0, 1)
		tear = [shape(((x, y - 2.3 * s), ((x + 0.35 * s, y - 1.3 * s), (x + s, y - 0.7 * s), (x + s, y)), ((x + s, y + 1.33 * s), (x - s, y + 1.33 * s), (x - s, y)), ((x - s, y - 0.7 * s), (x - 0.35 * s, y - 1.3 * s), (x, y - 2.3 * s)))) for x, y, s in drops]
		cover = np.max([cover, *tear], 0)
		put(a, self.DARK, cover, 0.09)
		put(a, self.BRIGHT, self.mark.lit, 0)
		# every run and drop keeps the two flat tones of the mark: light on the left
		below = np.clip(-self.dist * U + 0.5, 0, 1)
		for x, y, r in tails:
			put(a, self.BRIGHT, cover * below * np.clip((x + 0.02 - XX) * U + 0.5, 0, 1) * (np.abs(XX - x) < 0.6) * (YY < y + r + 0.1) * (YY > y - 3.2), 0)
		for (x, _, _), t in zip(drops, tear):
			put(a, self.BRIGHT, t * np.clip((x + 0.02 - XX) * U + 0.5, 0, 1), 0)
		put(a, PAPER, slivers(*[(((x - 0.45 * r, y - 0.35 * r), (x - 0.52 * r, y), (x - 0.3 * r, y + 0.4 * r)), 0.3 * r) for x, y, r in tails]), 0)
		return out(a)


ART = {"snake": Snake, "drip": Drip, "katana": Katana, "blackcat": Blackcat, "wave": Wave, "medusa": Medusa, "eightball": Eightball, "kitsune": Kitsune, "sakura": Sakura, "ace": Ace, "thorn": Thorn, "bloom": Bloom, "reaper": Reaper, "koi": Koi, "torii": Torii, "pierced": Pierced}
_made = {}


def frame(name, i):
	if name not in _made:
		_made[name] = ART[name]()
	return _made[name].frame(i)
