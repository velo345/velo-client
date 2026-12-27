"""Seraph, Mortis, Thorn and Scorpion: big single motifs without the mark, pure white ink on black cloth.

Same cut as Longsword and Viper in relief.py. A motif is stacked from parts into one tone map; every part keeps a
black line around itself, then the whole map is cut to ink at one level.
"""
import numpy as np
from scipy import ndimage

from relief import H, INK, N, TAU, U, W, XX, YY, around, chisel, cut, glint, light, mirror, out, shape, smoothstep, spline


def stack(tone, part, cov, gap=0.07):
	"""Puts a part on top of the tone map, with its black line."""
	ys, xs = np.where(cov > 0)
	if len(ys) == 0:
		return
	p = int(gap * U) + 4
	b = np.s_[max(ys.min() - p, 0):ys.max() + p, max(xs.min() - p, 0):xs.max() + p]
	t, c = tone[b] * (1 - around(cov[b], gap)), cov[b]
	tone[b] = t + (part[b] - t) * c


def saw(x):
	return x - np.floor(x)


def tri(x):
	return np.abs(saw(x) - 0.5) * 2


def sample(img, x, y):
	return ndimage.map_coordinates(img, (y * U - 0.5, x * U - 0.5), order=1, mode="constant")


def ink(tone, level):
	return out((cut(tone, level))[..., None] * INK)


# ---- wings ----

def feather(tone, root, angle, length, width, bend, rng, base=0.35):
	"""One feather, angle 0 points down; its base is dark so that the row above it reads."""
	d = np.array([np.sin(angle), np.cos(angle)])
	u = (XX - root[0]) * d[0] + (YY - root[1]) * d[1]
	v = (XX - root[0]) * d[1] - (YY - root[1]) * d[0]
	s = u / length
	v = v - bend * length * np.clip(s, 0, 1) ** 2
	half = width / 2 * np.clip(s / 0.10, 0, 1) ** 0.5 * np.sqrt(np.clip(1 - (np.clip(s - 0.62, 0, 1) / 0.38) ** 2, 0, 1)) * (s > 0)
	cov = np.clip((half - np.abs(v)) * U + 0.5, 0, 1) * (half > 0)
	q = np.abs(v) / (width / 2)
	barb = (u - np.abs(v) * 1.5) / 0.32   # finer lines shimmer when the wing moves
	part = np.where(v < 0, 0.95, 0.50) - 0.30 * tri(barb) * (0.35 + 0.65 * q)
	part = part - 0.75 * smoothstep(base, base * 0.35, s)
	part = part * smoothstep(0.012, 0.035, np.abs(v) - 0.012 * (1 - s))
	for _ in range(2 if length > 2.5 else 0):   # split vanes
		at, side = rng.uniform(0.45, 0.88) * length, rng.choice((-1, 1))
		w = u - np.abs(v) * 1.5 - at
		part = part * (1 - (np.sign(v) == side) * smoothstep(0.02, 0.0, np.abs(w) - 0.05 * q) * (q > 0.35))
	stack(tone, part, cov, 0.05)


class Seraph:
	def __init__(self):
		rng = np.random.default_rng(3)
		t = np.zeros((H, W), np.float32)
		bone, _ = spline(((4.55, 4.7), (4.0, 2.7), (2.7, 1.25), (1.35, 1.5), (0.75, 3.0)), 200)
		at = lambda k: bone[int(np.clip(k, 0, 1) * 199)]
		for k in np.linspace(0, 1, 11):      # flight feathers, the long ones outside
			feather(t, at(0.10 + 0.88 * k) + (0, 0.7), 0.20 - 0.17 * k, 5.6 + 6.3 * k ** 0.8, 0.98, 0.035, rng, 0.42 - 0.1 * k)
		for k in np.linspace(0, 1, 10):
			feather(t, at(0.06 + 0.92 * k) + (0, 0.45), 0.24 - 0.22 * k, 3.6 + 2.6 * k, 0.86, 0.03, rng, 0.40)
		for k in np.linspace(0, 1, 11):
			feather(t, at(0.03 + 0.95 * k) + (0, 0.2), 0.30 - 0.30 * k, 2.2 + 1.1 * k, 0.72, 0.02, rng, 0.42)
		for k in np.linspace(0, 1, 13):
			feather(t, at(k) + (0, -0.05), 0.34 - 0.36 * k, 1.25 + 0.4 * k, 0.56, 0, rng, 0.30)
		for k in np.linspace(0, 1, 17):
			feather(t, at(k) + (0, -0.28), 0.36 - 0.40 * k, 0.72, 0.42, 0, rng, 0.05)
		self.t = t

	def frame(self, i):
		p = i / N
		open_ = 0.5 - 0.5 * np.cos(TAU * p)
		x = np.where(XX < 5, XX, 10 - XX)
		# the wing opens from the shoulder, its tips lag behind
		lag = 0.5 - 0.5 * np.cos(TAU * (p - 0.10 * np.clip((YY - 3) / 12, 0, 1)))
		x = 4.75 - (4.75 - x) * (1.06 + 0.07 * (1 - lag))
		y = YY + 0.16 * open_ * np.clip((4.75 - x) / 4, 0, 1)
		t = sample(self.t, x, y) * (x < 4.98)
		return ink(t, 0.36 - 0.13 * glint(p, 1.2))


# ---- skull ----

def dome(cx, cy, rx, ry, rz, cz=0.0, x=None):
	x = np.abs(XX - 5) if x is None else x
	return cz + rz * np.sqrt(np.clip(1 - ((x - cx) / rx) ** 2 - ((YY - cy) / ry) ** 2, 0, 1)) - 4.0 * np.clip(((x - cx) / rx) ** 2 + ((YY - cy) / ry) ** 2 - 1, 0, 4)


def join(k, *z):
	z = np.stack(z)
	m = z.max(0)
	return m + k * np.log(np.exp((z - m) / k).sum(0))


def bump(cx, cy, sx, sy, a=0.0):
	x, y = np.abs(XX - 5) - cx, YY - cy
	c, s = np.cos(a), np.sin(a)
	return np.exp(-((x * c + y * s) / sx) ** 2 - ((-x * s + y * c) / sy) ** 2)


class Mortis:
	def __init__(self):
		both = lambda *p: shape(p, mirror(p))
		self.cranium = both((5, 1.3), ((6.9, 1.3), (8.75, 2.7), (8.8, 5.0)), ((8.85, 6.1), (8.45, 6.7), (8.25, 7.3)), ((8.2, 7.7), (8.5, 7.9), (8.35, 8.6)),
		                    ((8.2, 9.3), (7.6, 9.5), (7.15, 9.85)), ((6.85, 10.1), (6.85, 10.6), (6.7, 11.2)), ((6.2, 11.45), (5.6, 11.5), (5, 11.5)))
		self.jaw = both((5, 11.2), ((7.0, 11.2),), ((7.25, 10.6), (7.5, 10.2), (7.9, 9.3)), ((8.05, 10.3), (7.95, 11.4), (7.6, 12.1)), ((7.35, 12.5), (6.75, 13.3), (6.45, 14.0)), ((6.2, 14.5), (5.5, 14.45), (5, 14.2)))
		z = join(0.16, dome(0, 4.9, 3.85, 3.75, 2.9), dome(0, 7.6, 2.75, 2.9, 2.75), dome(2.35, 8.35, 1.15, 0.8, 0.9, 1.35), dome(0, 10.2, 1.9, 1.7, 1.0, 1.7))
		z += 0.42 * bump(1.6, 6.15, 1.35, 0.30, -0.50) - 0.30 * bump(3.3, 6.5, 0.5, 0.8) - 0.35 * bump(1.75, 9.7, 0.45, 0.7) - 0.12 * bump(0, 6.6, 0.35, 0.6)
		self.z = ndimage.gaussian_filter(z, 2.5)
		zj = join(0.14, dome(0, 13.4, 1.35, 1.0, 1.0, 1.0), dome(2.45, 11.0, 0.55, 1.7, 0.8, 0.4), dome(0, 12.3, 1.9, 0.75, 0.9, 0.8))
		zj -= 0.45 * bump(1.25, 13.25, 0.42, 0.55, -0.5) + 0.30 * bump(0, 13.05, 0.7, 0.16)
		self.zj = ndimage.gaussian_filter(zj, 2.5)
		self.socket = both((5.42, 7.35), ((6.1, 7.05), (6.9, 6.55), (7.75, 5.95)), ((8.2, 6.3), (8.25, 7.2), (7.95, 7.8)), ((7.6, 8.45), (6.9, 8.75), (6.3, 8.6)), ((5.75, 8.45), (5.42, 8.0), (5.42, 7.35)))
		self.nose = both((5.06, 8.55), ((5.3, 8.6), (5.55, 9.2), (5.72, 9.75)), ((5.78, 10.05), (5.45, 10.1), (5.28, 9.95)), ((5.16, 9.85), (5.08, 9.7), (5.06, 9.5)))
		self.up, self.low = self.teeth(10.55, 11.75, 1), self.teeth(11.85, 12.75, -1)
		crack, _ = spline(((6.9, 1.6), (6.6, 2.4), (7.05, 2.9), (6.55, 3.6), (6.85, 4.1), (6.5, 4.9)), 240)
		d = np.full((H, W), 9, np.float32)
		for k, a in enumerate(crack):
			np.minimum(d, np.hypot(XX - a[0], YY - a[1]) - 0.065 * (1 - k / 300), out=d)
		self.crack = np.clip(0.5 - d * U, 0, 1)
		self.lines = tri((np.hypot((XX - 5) * 0.95, (YY - 6.2)) + 0.05 * np.sin(XX * 3)) / 0.21)

	def teeth(self, y0, y1, up):
		res = []
		x = 0.0
		for w in (0.46, 0.42, 0.42, 0.38, 0.32):
			for sgn in (-1, 1):
				cx = 5 + sgn * (x + w / 2)
				bow = 0.05 * (x + w / 2) ** 2 * up
				h = (y1 - y0) / 2 * (1 - 0.05 * x)
				q = (np.abs(XX - cx) / (w / 2 - 0.025)) ** 3.2 + (np.abs(YY - (y0 + y1) / 2 + bow) / h) ** 3.2
				res.append((np.clip((1 - q) * 9, 0, 1), np.sqrt(np.clip(1 - q, 0, 1)), smoothstep(y0, y0 + 0.35, YY) if up > 0 else smoothstep(y1, y1 - 0.3, YY)))
			x += w
		return res

	def frame(self, i):
		p = i / N
		a = np.sin(TAU * p)   # the lamp swings from the left to the right and back
		key = (0.62 * a, -0.45, 0.80)
		drop = 0.42 * smoothstep(0.55, 0.68, p) * smoothstep(0.92, 0.80, p)
		t = np.zeros((H, W), np.float32)
		hatch = 0.34 * (self.lines - 0.5)
		tone = lambda z: 0.16 + 0.80 * np.clip(light(z, 6, key, (-0.85 * a, 0.25, 0.30)), 0, 1) ** 0.75 + hatch
		contour = lambda m: around(1 - m, 0.075) * m
		jaw = np.maximum(tone(self.zj), contour(self.jaw))
		jt = np.zeros_like(t)
		stack(jt, jaw, self.jaw)
		for cov, z, root in self.low:
			stack(jt, 0.30 + 0.5 * z * root, cov, 0.035)
		jt = ndimage.shift(jt, (drop * U, 0), order=1)
		t = np.maximum(t, jt)
		up = np.maximum(self.cranium, 0)
		head = np.maximum(tone(self.z), contour(self.cranium))
		rim = around(self.socket, 0.10)
		head = np.maximum(head, 0.5 * (rim - self.socket).clip(0, 1) * (YY > 7.6))
		head = head * (1 - np.maximum(np.maximum(self.socket, self.nose), self.crack))
		stack(t, head, up, 0.09)
		for cov, z, root in self.up:
			stack(t, 0.30 + 0.5 * z * root, cov, 0.035)
		return ink(t, 0.40)


# ---- rose ----

class Thorn:
	def __init__(self):
		t = np.zeros((H, W), np.float32)
		stem, _ = spline(((5.0, 6.5), (5.35, 9.2), (4.75, 12.0), (5.15, 15.5)), 400)
		sx = np.interp(YY, stem[:, 1], stem[:, 0])
		wide = 0.17
		cov = np.clip((wide - np.abs(XX - sx)) * U + 0.5, 0, 1) * (YY > 6.5) * (YY < 15.5)
		stack(t, 0.75 - 0.6 * smoothstep(-0.02, 0.06, XX - sx), cov, 0.06)
		for y, side in ((9.4, 1), (10.5, -1), (12.5, 1), (13.4, -1), (14.4, 1)):
			x = np.interp(y + 0.15, stem[:, 1], stem[:, 0]) - 0.08 * side
			k = 0.62 * side
			thorn = shape(((x + 0.1 * side, y - 0.12), ((x + 0.25 * side, y - 0.1), (x + 0.5 * k, y - 0.15), (x + 0.17 * side + k * 0.85, y - 0.42)), ((x + 0.6 * k, y + 0.1), (x + 0.2 * side, y + 0.2), (x + 0.1 * side, y + 0.42))))
			stack(t, 0.75 - 0.6 * smoothstep(0.1, 0.35, YY - y), thorn, 0.05)
		self.leaf(t, (5.15, 10.9), (8.9, 9.0), 1.0)
		self.leaf(t, (4.8, 12.2), (1.2, 10.7), 0.95)
		self.leaf(t, (4.95, 13.3), (7.6, 13.0), 0.62)
		self.stem = t
		self.petals = []
		rng = np.random.default_rng(12)
		c = np.array([5.0, 4.55])
		for ring, (n, r, size) in enumerate(((5, 2.05, 1.85), (5, 1.55, 1.62), (4, 1.08, 1.30), (3, 0.66, 1.0), (3, 0.36, 0.68))):
			for k in range(n):
				a = TAU * (k / n + ring * 0.31) + rng.uniform(-0.12, 0.12)
				self.petals.append((c, a, r, size, rng.uniform(0, 9), ring))

	@staticmethod
	def leaf(t, a, b, w):
		a, b = np.array(a), np.array(b)
		n = np.linalg.norm(b - a)
		d = (b - a) / n
		u = ((XX - a[0]) * d[0] + (YY - a[1]) * d[1]) / n
		v = (XX - a[0]) * -d[1] + (YY - a[1]) * d[0]
		v = v + 0.35 * np.sin(np.pi * np.clip(u, 0, 1)) * np.sign(d[0])
		half = w * np.clip(np.sin(np.pi * np.clip(u, 0, 1) ** 0.75), 0, 1) ** 0.85 * (1 - 0.10 * saw(-u * 9))
		cov = np.clip((half - np.abs(v)) * U + 0.5, 0, 1) * (u > 0) * (u < 1)
		vein = tri((u * n - np.abs(v) * 0.8) / 0.42)
		part = np.where(v * np.sign(d[0]) < 0, 0.95, 0.42) - 0.42 * smoothstep(0.75, 1.0, vein)
		part = part * smoothstep(0.02, 0.05, np.abs(v))
		stack(t, part, cov, 0.07)

	def frame(self, i):
		p = i / N
		t = self.stem.copy()
		flower = np.zeros((H, W), np.float32)
		for c, a, r, size, seed, ring in self.petals:
			breathe = 1 + (0.045 - 0.006 * ring) * np.sin(TAU * p - ring * 0.7)
			d = np.array([np.cos(a), np.sin(a)])
			o = c + d * r * breathe
			u = (XX - o[0]) * d[0] + (YY - o[1]) * d[1]      # outwards
			v = -(XX - o[0]) * d[1] + (YY - o[1]) * d[0]
			th = np.arctan2(v, u)
			edge = size * (1 + 0.05 * np.sin(3 * th + seed) + 0.035 * np.sin(5 * th + 2 * seed) - 0.10 * np.exp(-(th / 0.22) ** 2))
			q = np.hypot(u * 1.12, v * 0.92) / edge
			cov = np.clip((1 - q) * size * U + 0.5, 0, 1)
			out_ = np.clip((u / size + 1) / 2, 0, 1)
			lip = smoothstep(0.80, 0.90, q)
			crease = tri(th * 6.5 + seed + 0.4 * np.sin(q * 4))
			part = 0.12 + 0.62 * out_ ** 1.5 - 0.30 * crease * (1 - lip) + 0.5 * lip * (out_ > 0.25)
			part = part - 0.32 * smoothstep(0.05, 0.0, np.abs(q - 0.80) - 0.012) + 0.16 * (-0.6 * d[0] - 0.7 * d[1])
			stack(flower, part, cov, 0.055)
			t = t * (1 - around(cov, 0.09))
		t = np.maximum(t, flower)
		sway = 0.10 * np.sin(TAU * p) * np.clip((15.5 - YY) / 11, 0, 1) ** 1.5
		return ink(sample(t, XX - sway, YY), 0.34 - 0.10 * glint(p, 1.1))


# ---- scorpion ----

def engraving(mask):
	"""Short lines along the lower right edge of a shape, longest where it faces away from the light."""
	d = ndimage.gaussian_filter(ndimage.distance_transform_edt(mask > 0.5).astype(np.float32) / U, 6)
	gy, gx = np.gradient(d * U)
	away = np.clip(-(0.7 * gx + 0.5 * gy), 0, 1)
	return 0.8 * np.clip(1 - d / np.maximum(0.42 * away, 0.02), 0, 1) ** 0.5 * smoothstep(0.35, 0.75, tri((YY - 0.35 * XX) / 0.15)) * (away > 0.1)


def engrave(mask, cap):
	return 0.44 + 0.55 * light(chisel(mask, cap, 2.0), 14, (-0.36, -0.50, 0.78)) - engraving(mask)


class Scorpion:
	@staticmethod
	def seg(t, a, b, wa, wb, gap=0.06):
		"""A plate of armour between two points."""
		a, b = np.array(a, float), np.array(b, float)
		d = (b - a) / np.linalg.norm(b - a)
		a, b = a - d * 0.06, b + d * 0.06
		n = np.linalg.norm(b - a)
		x0, x1 = (np.clip([min(a[0], b[0]) - 1.6, max(a[0], b[0]) + 1.6], 0, 10) * U).astype(int)
		y0, y1 = (np.clip([min(a[1], b[1]) - 1.6, max(a[1], b[1]) + 1.6], 0, 16) * U).astype(int)
		s = np.s_[y0:y1, x0:x1]
		u = ((XX[s] - a[0]) * d[0] + (YY[s] - a[1]) * d[1]) / n
		v = (XX[s] - a[0]) * -d[1] + (YY[s] - a[1]) * d[0]
		half = (wa + (wb - wa) * np.clip(u, 0, 1)) * (1 - 0.9 * np.abs(np.clip(u, 0, 1) - 0.5) ** 3 * 2)
		q = np.abs(v) / np.maximum(half, 1e-3)
		e = np.maximum(np.abs(u - 0.5) * 2, 0)
		inside = 1 - np.maximum(q ** 2.2 + e ** 6 * 0.6, e)
		cov = np.clip(np.minimum((half - np.abs(v)), (0.5 - np.abs(u - 0.5)) * n) * U + 0.5, 0, 1) * smoothstep(0.0, 0.10, inside + 0.05)
		z = np.sqrt(np.clip(1 - q ** 2, 0, 1)) * half * 0.9 + 0.10 * np.exp(-(v / (0.22 * half + 1e-3)) ** 2) * half
		z = z - 0.12 * smoothstep(0.72, 1.0, u)
		gy, gx = np.gradient(z * U)
		k = 1 / np.sqrt(1 + gx ** 2 + gy ** 2)
		tone = 0.44 + 0.55 * np.clip((0.36 * gx + 0.50 * gy + 0.78) * k, 0, 1) ** 1.6
		# engraved on the side away from the light
		away = np.clip((v * -d[1] * 0.6 + v * d[0] * 0.8) / np.maximum(half, 1e-3), 0, 1)
		tone = tone - 0.75 * smoothstep(0.15, 1.0, away) * smoothstep(0.35, 0.75, tri(u * n / 0.15))
		full, part = np.zeros((H, W), np.float32), np.zeros((H, W), np.float32)
		full[s], part[s] = cov, tone
		stack(t, part, full, gap)

	def claw(self, t, at, ang, side, bite):
		"""The hand: a fat palm and two hooked fingers."""
		c, s = np.cos(ang), np.sin(ang)
		f = lambda q: (at[0] + side * (q[0] * c - q[1] * s), at[1] + q[0] * s + q[1] * c)
		g = lambda q: f((q[0] * np.cos(bite) - (q[1] + 1.1) * np.sin(bite), q[0] * np.sin(bite) + (q[1] + 1.1) * np.cos(bite) - 1.1))
		thumb = ((-0.42, -1.0), ((-0.62, -1.7), (-0.55, -2.4), (0.05, -3.05)), ((-0.10, -2.5), (-0.10, -1.9), (0.10, -1.35)))
		palm = ((-0.12, 0.05), ((-0.65, -0.35), (-0.72, -1.0), (-0.35, -1.45)), ((-0.1, -1.5), (0.1, -1.5), (0.22, -1.62)), ((0.35, -2.1), (0.36, -2.6), (0.12, -3.2)),
		        ((0.85, -2.7), (1.05, -1.9), (0.92, -1.2)), ((0.85, -0.6), (0.5, -0.1), (0.15, 0.05)))
		for path, h in ((thumb, g), (palm, f)):
			m = shape((h(path[0]), *[tuple(h(q) for q in seg) for seg in path[1:]]))
			stack(t, engrave(m, 0.55), m, 0.06)

	def frame(self, i):
		p = i / N
		t = np.zeros((H, W), np.float32)
		w = np.sin(TAU * p)
		for side in (-1, 1):       # legs, pair by pair, in a slow ripple
			for k in range(4):
				r = 0.10 * np.sin(TAU * p + k * 1.5 + (side > 0) * 1.6)
				y = 6.0 + 0.62 * k
				a = (5 + side * 0.75, y)
				b = (5 + side * (2.35 + 0.12 * k), y - 0.75 + 0.50 * k + r)
				c = (5 + side * (3.55 + 0.05 * k), y + 0.25 + 0.72 * k + r * 0.5)
				e = (5 + side * (3.95 - 0.05 * k), y + 1.55 + 0.80 * k)
				self.seg(t, c, e, 0.17, 0.03, 0.04)
				self.seg(t, b, c, 0.25, 0.18, 0.04)
				self.seg(t, a, b, 0.29, 0.27, 0.04)
			o = 0.07 * np.sin(TAU * p + (side > 0) * 1.2)   # arms and claws
			el = (5 + side * (2.35 + o), 4.75)
			wr = (5 + side * (2.75 + o), 3.55)
			self.seg(t, (5 + side * 0.65, 5.35), el, 0.30, 0.38)
			self.seg(t, el, wr, 0.42, 0.36)
			self.claw(t, wr, -0.10 + o, side, 0.20 * max(0, np.sin(TAU * (2 * p + (side > 0) * 0.5))) ** 2)
		# tail: out of the body, round to the side and back over it
		path, _ = spline(((5.0, 9.6), (5.05 + 0.05 * w, 11.0), (5.7 + 0.08 * w, 12.7), (4.9 + 0.12 * w, 14.5), (2.9 + 0.12 * w, 14.55), (2.05 + 0.10 * w, 12.9), (2.75 + 0.16 * w, 11.6)), 700)
		cuts = np.linspace(0, 699, 8).astype(int)
		for k in range(6):
			a, b = path[cuts[k]], path[cuts[k + 1]]
			wd = np.interp(k, (0, 3, 6), (0.74, 0.62, 0.56))
			self.seg(t, a, b, wd * 0.86, wd)
		a, d = path[cuts[6]], path[-1] - path[cuts[6]]
		d /= np.linalg.norm(d)
		f = lambda q: (a[0] + d[0] * q[0] - d[1] * q[1], a[1] + d[1] * q[0] + d[0] * q[1])
		sting = ((-0.05, 0), ((0.0, -0.62), (0.75, -0.72), (1.10, -0.30)), ((1.45, -0.10), (1.85, 0.15), (2.0, 0.85)), ((1.65, 0.45), (1.3, 0.32), (1.05, 0.35)), ((0.7, 0.62), (0.0, 0.55), (-0.05, 0)))
		m = shape((f(sting[0]), *[tuple(f(q) for q in seg) for seg in sting[1:]]))
		stack(t, engrave(m, 0.6), m)
		# back plates, rear to front
		ws = (0.86, 1.08, 1.24, 1.32, 1.34, 1.28, 1.18)
		for k, wd in enumerate(ws):
			y = 9.75 - 0.50 * k
			self.seg(t, (5, y - 0.62), (5, y + 0.05), wd * 1.02, wd * 0.96)
		head = ((5, 4.55), ((5.3, 4.7), (5.55, 4.5), (5.8, 4.62)), ((6.25, 5.2), (6.4, 5.9), (6.2, 6.5)), ((5.6, 6.68), (5.3, 6.7), (5, 6.7)))
		m = shape(head, mirror(head))
		z = chisel(m, 0.5, 2.0) * 1.0 - 0.14 * np.exp(-((XX - 5) / 0.07) ** 2) * (YY > 5.3)
		stack(t, 0.44 + 0.55 * light(z, 14, (-0.36, -0.50, 0.78)) - engraving(m), m)
		for sgn in (-1, 1):
			f = lambda x, y: (5 + sgn * x, y)
			t *= 1 - shape((f(0.16, 5.52), ((f(0.40, 5.44)), f(0.60, 5.26), f(0.74, 5.02)), (f(0.80, 5.30), f(0.52, 5.62), f(0.16, 5.52))))   # eye slits
			t *= 1 - shape((f(0.06, 5.75), (f(0.10, 6.1), f(0.10, 6.3), f(0.05, 6.55)), (f(0.0, 6.55),), (f(0.0, 5.75),)))
			self.seg(t, (5 + sgn * 0.26, 4.72), (5 + sgn * 0.20, 4.15), 0.19, 0.12, 0.05)
		return ink(t, 0.40 - 0.12 * glint(p, 1.1))


ART = {"seraph": Seraph, "mortis": Mortis, "thorn": Thorn, "scorpion": Scorpion}
_made = {}


def frame(name, i):
	if name not in _made:
		_made[name] = ART[name]()
	return _made[name].frame(i)
