"""Hellfire, Overvolt, Longsword and Viper: stencil prints, flat ink on black cloth.

Motifs are height maps under a hard light, cut to pure ink or cloth like a woodcut. The mark is flat too: white ink,
or its two original tones in the colour of the cape. Colour only comes as flat areas with clean edges (flames, bolt outline, the mark).
Units are cape pixels: x 0..10, y 0..16 (down).
"""
import re

import numpy as np
import skia
from PIL import Image
from scipy import ndimage
from scipy.spatial import cKDTree

import prep

U, N = 96, 48
W, H = 10 * U, 16 * U
TAU = 2 * np.pi
YY, XX = np.mgrid[0:H, 0:W].astype(np.float32)
XX, YY = (XX + 0.5) / U, (YY + 0.5) / U


def smoothstep(a, b, x):
	x = np.clip((x - a) / (b - a), 0, 1)
	return x * x * (3 - 2 * x)


def draw(fn):
	"""Antialiased coverage of whatever fn draws (canvas is in cape units)."""
	a = np.zeros((H, W, 4), np.uint8)
	c = skia.Surface(a)
	with c as k:
		k.scale(U, U)
		fn(k, skia.Paint(AntiAlias=True, Color=skia.ColorWHITE))
	return a[..., 3].astype(np.float32) / 255


def shape(*paths):
	"""Paths as (start, (c1, c2, end), ...) or (start, (end,), ...)."""
	def fn(k, p):
		for q in paths:
			s = skia.Path()
			s.moveTo(*q[0])
			for seg in q[1:]:
				if len(seg) == 1:
					s.lineTo(*seg[0])
				else:
					s.cubicTo(*seg[0], *seg[1], *seg[2])
			s.close()
			k.drawPath(s, p)
	return draw(fn)


def mirror(path):
	f = lambda p: (10 - p[0], p[1])
	return (f(path[0]), *[tuple(f(p) for p in seg) for seg in path[1:]])


def chisel(mask, cap=9.0, soft=1.0):
	"""Height of a shape cut with a chisel: rises from its outline to a ridge."""
	d = ndimage.distance_transform_edt(mask > 0.5).astype(np.float32) / U
	return ndimage.gaussian_filter(np.minimum(d, cap), soft)


def light(z, gloss=30, key=(-0.62, -0.50, 0.60), rim=(0.85, 0.25, 0.30)):
	"""Tone of a height map (cape units): hard key from the top left, thin rim from the right."""
	gy, gx = np.gradient(z * U)
	n = np.stack([-gx, -gy, np.ones_like(gx)], -1)
	n /= np.linalg.norm(n, axis=-1, keepdims=True)
	out = 0
	for v, dif, spec in ((key, 0.62, 0.75), (rim, 0.16, 0.45)):
		v = np.array(v) / np.linalg.norm(v)
		h = v + np.array([0, 0, 1])
		h /= np.linalg.norm(h)
		out = out + dif * np.clip(n @ v, 0, 1) ** 1.4 + spec * np.clip(n @ h, 0, 1) ** gloss
	return out


INK = np.array([0.945, 0.94, 0.925], np.float32)


def rgb(v):
	return np.array([int(v[i:i + 2], 16) / 255 for i in (1, 3, 5)], np.float32)


def over(a, colour, mask):
	return a + (colour - a) * mask[..., None]


def cut(tone, level):
	"""Tone -> ink or cloth, with a clean antialiased edge."""
	return smoothstep(level - 0.035, level + 0.035, ndimage.gaussian_filter(tone, 1.0))


def around(mask, width):
	"""The mask grown by width: laid down in black it keeps two inked shapes apart."""
	return np.clip((width - ndimage.distance_transform_edt(mask < 0.5).astype(np.float32) / U) * U + 0.5, 0, 1)


def out(a):
	return Image.fromarray((a.clip(0, 1) * 255).round().astype(np.uint8)).resize((320, 512), Image.BOX)


class Mark:
	"""The exact brand mark: coverage and the black gap around it."""

	def __init__(self, width, cx, cy):
		svg = (prep.ROOT / "design/brand/velo-logo.svg").read_text()
		num = lambda s: [tuple(((v - 250) / 485.7 * width + c) for v, c in zip(map(float, q.split(",")), (cx, cy))) for q in s.split()]
		poly = lambda p: shape((p[0], *[(q,) for q in p[1:]]))
		clips = {a: num(b) for a, b in re.findall(r'id="(s\d)"><polygon points="([^"]+)"', svg)}
		self.arm = np.clip(ndimage.gaussian_filter(poly(clips["s4"]), 5) * 8, 0, 1)   # around the long right limb
		self.polys = [num(p) for p in re.findall(r'<polygon points="([^"]+)" fill="#c60f2a"/>', svg)]
		self.full = np.clip(sum(poly(p) for p in self.polys), 0, 1)
		lit = re.findall(r'<polygon points="([^"]+)" fill="#ee243e" clip-path="url\(#(s\d)\)"/>', svg)
		self.lit = np.clip(sum(poly(num(p)) * poly(clips[c]) for p, c in lit), 0, 1)   # the brighter half of every bar
		self.gap = around(self.full, 0.13)
		self.near = np.clip(ndimage.gaussian_filter(self.full, 22) * 1.6, 0, 1)


def brand(a, mark, dark, bright):
	"""Lays the mark down in its two original flat tones, in other colours."""
	return over(over(a, rgb(dark), mark.full), rgb(bright), mark.lit)


def glint(t, width=0.55, start=-3.0, end=25.0):
	"""A band of light that crosses the cape diagonally once per loop."""
	at = start + (end - start) * t
	return np.exp(-(((XX * 0.62 + YY) - at) / width) ** 2)


def strokes(items):
	"""Round lines that taper in three steps: list of (points, width)."""
	def fn(k, paint):
		paint.setStyle(skia.Paint.kStroke_Style)
		paint.setStrokeCap(skia.Paint.kRound_Cap)
		for p, w in items:
			for part, f in ((slice(None), 0.55), (slice(0, len(p) * 2 // 3), 0.8), (slice(0, len(p) // 3), 1.0)):
				s = skia.Path()
				s.addPoly([skia.Point(*map(float, q)) for q in p[part]], False)
				paint.setStrokeWidth(w * f)
				k.drawPath(s, paint)
	return draw(fn)


# ---- lightning ----

def zigzag(a, b, rng, w, steps, side, swing=0.42):
	"""A drawn bolt: few straight runs with hard corners, thick at the start, a needle at the end. Returns (points, widths)."""
	a, b = np.array(a, float), np.array(b, float)
	d = (b - a) / steps
	nrm = np.array([-d[1], d[0]])
	pts = [a]
	for k in range(1, steps):   # long run forward, short cut back: that is what reads as lightning
		pts.append(a + d * (k + (0.22 if k % 2 else -0.22)) + nrm * side * (1 if k % 2 else -1) * swing * rng.uniform(0.75, 1.15))
	pts.append(b)
	return np.array(pts), w * np.linspace(1, 0, steps + 1) ** 0.6


def blades(items, scale=1.0):
	"""Fills bolts as sharp polygons with mitred corners."""
	def fn(k, paint):
		for p, w in items:
			d = np.diff(p, axis=0)
			d /= np.linalg.norm(d, axis=1, keepdims=True)
			n = np.stack([-d[:, 1], d[:, 0]], 1)
			m = np.vstack([n[:1], n[:-1] + n[1:], n[-1:]])
			m /= np.linalg.norm(m, axis=1, keepdims=True)
			c = np.concatenate([[1], np.maximum((m[1:-1] * n[1:]).sum(1), 0.45), [1]])
			off = m * (w * scale / 2 / c)[:, None]
			s = skia.Path()
			s.addPoly([skia.Point(*map(float, q)) for q in np.vstack([p + off, (p - off)[::-1]])], True)
			k.drawPath(s, paint)
	return draw(fn)


STRIKES = ((1, 5), (17, 8), (33, 21))   # frame, seed
LIFE = (1.0, 1.0, 0.7, 1.0, 1.0, 1.0, 0.92, 0.84, 0.74, 0.62, 0.48, 0.34, 0.18)   # thickness of a strike, frame by frame


class Overvolt:
	BLUE = "#1f4dff"

	def __init__(self):
		self.m = Mark(7.6, 5, 8)
		top = self.top = min(p[1] for q in self.m.polys for p in q)
		self.bolts = []
		for (_, seed), (start, hit) in zip(STRIKES, (((6.9, -0.6, 1), (5.2, top + 1.6)), ((3.6, -0.6, -1), (2.6, top + 0.1)), ((6.6, -0.6, -1), (8.3, top + 0.1)))):
			rng = np.random.default_rng(seed)
			p, w = zigzag(start[:2], hit, rng, 0.78, 5, start[2])
			items = [(p, w)]
			for k, run in ((2, 1.7), (3, 1.3)):   # forks shoot straight on where the bolt turns
				d = p[k] - p[k - 1]
				d = d / np.linalg.norm(d) + np.array([0, 0.5])
				items.append(zigzag(p[k], p[k] + d / np.linalg.norm(d) * run, rng, w[k] * 0.6, 3, start[2] * (-1) ** k, 0.22))
			self.bolts.append(items)

	def frame(self, i):
		e = np.zeros((H, W), np.float32)
		for (at, _), items in zip(STRIKES, self.bolts):
			age = (i - at) % N
			if age < len(LIFE):
				e = np.maximum(e, blades(items, LIFE[age]))
		a = np.zeros((H, W, 3), np.float32)
		a = brand(a, self.m, "#1a3fd4", "#3d68ff")
		a = a * (1 - around(e, 0.20))[..., None]      # black keyline, then blue outline, then the white core
		a = over(a, rgb(self.BLUE), around(e, 0.10))
		return out(over(a, INK, e))


# ---- sword ----

class Longsword:
	def __init__(self):
		self.m = Mark(7.7, 5, 7.55)
		tip, base, hw = 15.55, 3.6, 0.80
		s = np.clip((YY - base) / (tip - base), 0, 1)
		half = hw * (1 - 0.30 * s) * np.clip((1 - s) / 0.17, 0, 1) ** 0.72
		d = np.abs(XX - 5)
		self.blade = np.clip((half - d) * U + 0.5, 0, 1) * (YY > base) * (YY < tip)
		z = np.clip(half - d, 0, 0.17) * 1.3 + np.clip(half - 0.17 - d, 0, 1) * 0.42
		fuller = smoothstep(0.17, 0.13, d) * smoothstep(12.2, 11.0, YY)
		z = z - 0.11 * fuller
		grind = ndimage.gaussian_filter(np.random.default_rng(4).normal(size=(H, W)).astype(np.float32), (0.8, 30))
		tone = light(ndimage.gaussian_filter(z, 0.8), 22)
		left = smoothstep(5.02, 4.98, XX)
		self.blade_tone = (tone * 0.75 + 0.34 * left - 0.05) * (1 - 0.45 * fuller) + 0.35 * grind * (0.4 + left)
		# crossguard: gothic points, cut like the blade
		arm = ((5, 2.72), ((5.5, 2.72), (5.7, 2.95), (6.2, 2.92)), ((6.9, 2.88), (7.3, 2.62), (7.75, 2.05)), ((7.85, 2.42), (7.95, 2.6), (8.75, 2.62)),
		       ((8.1, 2.8), (7.95, 3.0), (7.9, 3.5)), ((7.5, 3.2), (7.0, 3.32), (6.4, 3.4)), ((5.9, 3.46), (5.65, 3.6), (5.45, 4.1)), ((5.3, 4.5), (5.1, 4.7), (5, 5.1)))
		guard = shape(arm, mirror(arm))
		# pommel: a small pointed cross
		pom = ((5, 0.08), ((5.08, 0.36), (5.16, 0.46), (5.42, 0.62)), ((5.62, 0.44), (5.72, 0.46), (5.95, 0.72)), ((5.72, 0.98), (5.62, 1.0), (5.42, 0.86)), ((5.3, 1.0), (5.24, 1.1), (5.24, 1.3)), ((5, 1.3),))
		pommel = shape(pom, mirror(pom))
		self.fit = np.maximum(guard, pommel)
		self.fit_tone = light(chisel(self.fit, 0.5) * 1.25, 18)
		g = np.abs(XX - 5)
		gw = 0.235 + 0.035 * np.sin((YY - 1.2) / 1.6 * np.pi)
		self.grip = np.clip((gw - g) * U + 0.5, 0, 1) * (YY > 1.2) * (YY < 2.85)
		wrap = np.abs(((YY - (XX - 5) * 0.55) / 0.19) % 1 - 0.5) * 2
		self.grip_tone = light(np.sqrt(np.clip(gw ** 2 - g ** 2, 0, 1)) + 0.05 * np.sqrt(np.clip(1 - wrap ** 2, 0, 1)), 14) * 0.62

	def frame(self, i):
		t = i / N
		g = glint(t, 0.9)
		a = cut(self.grip_tone, 0.30 - 0.12 * g) * self.grip
		b = cut(self.blade_tone, 0.40 + 0.14 * self.m.near - 0.22 * g) * self.blade
		a = a + (b - a) * self.blade
		a = a * (1 - around(self.fit, 0.07))
		a = np.maximum(a, cut(self.fit_tone, 0.34 - 0.16 * g) * self.fit)
		a = a * (1 - self.m.gap) + self.m.full
		return out(a[..., None] * INK)


# ---- snake ----

def spline(points, n):
	from scipy.interpolate import CubicSpline
	p = np.array(points, float)
	k = np.r_[0, np.cumsum(np.linalg.norm(np.diff(p, axis=0), axis=1) ** 0.5)]
	f = CubicSpline(k, p)
	q = f(np.linspace(0, k[-1], n * 4))
	s = np.r_[0, np.cumsum(np.linalg.norm(np.diff(q, axis=0), axis=1))]
	e = np.linspace(0, s[-1], n)
	return np.stack([np.interp(e, s, q[:, j]) for j in range(2)], 1), s[-1]


class Viper:
	# tail -> neck; the body runs behind the mark and only over its long right limb
	PATH = ((3.3, 15.55), (2.2, 14.9), (2.6, 13.8), (4.6, 13.5), (7.0, 13.2), (8.8, 11.7), (8.7, 9.7), (6.6, 8.75), (4.0, 8.5), (1.7, 7.4), (0.95, 5.3), (1.9, 3.2), (3.9, 2.25), (5.5, 2.9))

	def __init__(self):
		self.m = Mark(7.9, 5, 9.0)

	def part(self, c, length, rad, lo, hi):
		"""Tone and coverage of the stretch lo..hi (indices) of the body."""
		n = len(c)
		tan = np.gradient(c, axis=0)
		tan /= np.linalg.norm(tan, axis=1, keepdims=True)
		p = c[lo:hi]
		x0, y0 = np.maximum(((p.min(0) - 1.2) * U).astype(int), 0)
		x1, y1 = np.minimum(((p.max(0) + 1.2) * U).astype(int), (W, H))
		px = np.stack([XX[y0:y1, x0:x1], YY[y0:y1, x0:x1]], -1)
		dist, idx = cKDTree(p).query(px.reshape(-1, 2), distance_upper_bound=1.0, workers=1)
		miss = ~np.isfinite(dist)
		idx = np.where(miss, 0, idx) + lo
		d = px.reshape(-1, 2) - c[idx]
		along = (d * tan[idx]).sum(1)
		v = d[:, 0] * -tan[idx, 1] + d[:, 1] * tan[idx, 0]
		u = idx / (n - 1) * length + along
		r = np.interp(u, np.linspace(0, length, n), rad)
		sh = px.shape[:2]
		v, u, r = v.reshape(sh), u.reshape(sh), r.reshape(sh)
		gone = (miss | (np.abs(along) > 0.05)).reshape(sh)
		q = np.clip(v / np.maximum(r, 1e-3), -1, 1)
		ang = np.arcsin(q) / np.pi   # -0.5 .. 0.5 across the visible half
		z = np.sqrt(np.clip(1 - q * q, 0, 1)) * r
		# overlapping keeled scales, 14 across the visible half
		size = 0.235 * np.clip(r / 0.62, 0.45, 1.1)
		a, b = u / 0.21, ang * 13
		best, cell = np.zeros(sh, np.float32), np.zeros(sh, np.float32)
		for off in (0, 0.5):
			fa, fb = (a + off) % 1 - 0.5, (b + off) % 1 - 0.5
			h = np.clip(1 - (np.abs(fa) + np.abs(fb)) / 0.5, 0, 1)
			lift = np.where(h > 0, np.minimum(h * 3.2, 1) * (0.55 - 0.7 * fa) + 0.25 * np.exp(-(fb / 0.07) ** 2) * h, 0)
			take = h > 0
			best = np.where(take, lift, best)
			cell = np.where(take, np.floor(a + off) + off, cell)
		tone = light(z * 0.95 + best * size * 0.26, 16)
		# markings follow whole scales: dark saddles down the back
		row = np.abs(ang) * 13
		saddle = np.abs(((cell * 0.21) / 1.5) % 1 - 0.5) * 2
		dark = smoothstep(0.0, 0.10, 0.62 - saddle - row * 0.095)
		tone = tone * (1 - 0.80 * dark) * (0.35 + 0.65 * smoothstep(0, 0.35, 1 - np.abs(q))) * (0.35 + 0.65 * np.clip(best * 1.6, 0, 1))
		cov = np.clip((r - np.abs(v)) * U + 0.5, 0, 1) * ~gone
		full, alpha = np.zeros((H, W), np.float32), np.zeros((H, W), np.float32)
		full[y0:y1, x0:x1], alpha[y0:y1, x0:x1] = tone, cov
		return full, alpha

	def head(self, at, d, flick):
		"""A viper head from above, in its own frame: u to the snout, v across."""
		k = 1.0 / 1.3
		d = d / np.linalg.norm(d)
		u = ((XX - at[0]) * d[0] + (YY - at[1]) * d[1]) * k
		v = (-(XX - at[0]) * d[1] + (YY - at[1]) * d[0]) * k
		av = np.abs(v)
		hu = np.array([-0.5, -0.1, 0.2, 0.5, 0.8, 1.15, 1.5, 1.8, 2.05, 2.2, 2.28])
		hw = np.array([0.40, 0.44, 0.66, 0.86, 0.88, 0.72, 0.54, 0.45, 0.37, 0.22, 0.0])
		from scipy.interpolate import PchipInterpolator
		w = np.where((u > -0.5) & (u < 2.28), PchipInterpolator(hu, hw)(np.clip(u, -0.5, 2.28)), 0).astype(np.float32)
		cov = np.clip((w - av) * U / k + 0.5, 0, 1) * (w > 0)
		q = np.clip(av / np.maximum(w, 1e-3), 0, 1)
		z = 0.42 * np.sqrt(np.clip(1 - q ** 2.6, 0, 1)) * np.minimum(w / 0.6, 1)
		brow = np.exp(-(((av - (0.60 - 0.24 * (u - 0.8))) / 0.075) ** 2)) * smoothstep(0.55, 0.95, u) * smoothstep(1.95, 1.6, u)
		jaw = np.exp(-(((u - 0.42) / 0.36) ** 2 + ((av - 0.52) / 0.26) ** 2))
		groove = np.exp(-(v / 0.10) ** 2) * smoothstep(1.5, 0.6, u) * smoothstep(-0.3, 0.3, u)
		z = z + 0.13 * brow + 0.12 * jaw - 0.06 * groove
		# scales shrink towards the snout
		a, b = u / 0.125, v / 0.125
		best = np.zeros_like(u)
		for off in (0, 0.5):
			fa, fb = (a + off) % 1 - 0.5, (b + off) % 1 - 0.5
			h = np.clip(1 - (np.abs(fa) + np.abs(fb)) / 0.5, 0, 1)
			best = np.where(h > 0, np.minimum(h * 2.6, 1) * (0.6 - 0.5 * fa), best)
		z = z + best * 0.035 * smoothstep(2.1, 1.5, u)
		tone = light(ndimage.gaussian_filter(z, 0.8), 16) * (0.45 + 0.55 * np.clip(best * 1.7, 0, 1))
		stripe = smoothstep(0.03, 0.0, np.abs(av - (0.40 * smoothstep(1.35, 0.2, u) + 0.03)) - 0.075) * smoothstep(1.35, 1.15, u)
		tone = tone * (1 - 0.8 * stripe) * (0.3 + 0.7 * smoothstep(0, 0.22, 1 - q))
		nostril = np.exp(-(((u - 2.0) / 0.045) ** 2 + ((av - 0.17) / 0.035) ** 2))
		tone = tone * (1 - 0.95 * nostril)
		# eyes: slits under the brow
		eu, ev = u - 1.24, av - 0.545
		ca, sa = np.cos(-0.42), np.sin(-0.42)
		eu, ev = eu * ca + ev * sa, -eu * sa + ev * ca
		r = np.sqrt((eu / 0.165) ** 2 + (ev / 0.075) ** 2)
		eye = smoothstep(1.05, 0.92, r)
		socket = smoothstep(1.7, 1.0, r)
		pupil = smoothstep(1.0, 0.6, np.sqrt((eu / 0.028) ** 2 + (ev / 0.085) ** 2))
		tone = tone * (1 - 0.9 * socket * (1 - eye))
		cov = np.maximum(cov, eye)
		# tongue
		tl = 0.35 + 0.75 * flick
		pts = np.linspace(0, 1, 24)
		o = np.array([-d[1], d[0]])
		tip = np.array(at) + d * 2.2 / k
		wob = 0.10 * np.sin(pts * 5) * flick
		lines = []
		for sgn in (-1, 1):
			fork = np.clip(pts - 0.58, 0, 1) ** 1.2 * 0.75 * sgn
			lines.append((tip + d * (pts * tl)[:, None] + o * (wob + fork * tl)[:, None], 0.085))
		tongue = strokes(lines) if flick > 0 else np.zeros((H, W), np.float32)
		return tone, cov, eye * (1 - pupil), tongue

	def frame(self, i):
		t = i / N
		n = 3000
		c, length = spline(self.PATH, n)
		s = np.linspace(0, 1, n)
		tan = np.gradient(c, axis=0)
		tan /= np.linalg.norm(tan, axis=1, keepdims=True)
		nrm = np.stack([-tan[:, 1], tan[:, 0]], 1)
		c = c + nrm * (0.085 * np.sin(np.pi * s) ** 0.5 * np.sin(TAU * (2.5 * s - t)))[:, None]
		c = c + np.array([0.10 * np.sin(TAU * t), 0.05 * np.sin(2 * TAU * t)]) * (smoothstep(0.86, 1, s) ** 1.5)[:, None]
		rad = 0.66 * np.interp(s, [0, 0.12, 0.35, 0.7, 0.93, 1], [0.03, 0.30, 0.80, 1, 0.78, 0.66]) * (1 + 0.02 * np.sin(TAU * (2 * s - t)))
		flick = max(0.0, np.sin(np.pi * np.clip((t - 0.30) / 0.16, 0, 1))) + max(0.0, np.sin(np.pi * np.clip((t - 0.50) / 0.14, 0, 1)))
		g = glint(t, 1.0)
		m = self.m
		tone, cov = self.part(c, length, rad, 0, n)
		skin = cut(tone, 0.21 - 0.07 * g) * cov
		a = skin * (1 - m.gap) + m.full
		a = a * (1 - around(cov, 0.11) * m.arm) + skin * m.arm * cov
		tone, cov, eye, tongue = self.head(c[-1], c[-1] - c[-60], flick)
		a = a * (1 - around(np.maximum(cov, tongue), 0.10))
		a = np.maximum(a, cut(tone, 0.21 - 0.07 * g) * cov * (1 - eye))
		a = np.maximum(a, np.maximum(eye, tongue * (1 - cov)))
		return out(a.clip(0, 1)[..., None] * INK)


# ---- flames ----

class Hellfire:
	"""Real flame shapes from prep.fire(), smoothed and laid out as three flat colours behind the centred orange mark."""
	FLAT = ((0.0, "#c4121f"), (0.21, "#ff5a14"), (0.50, "#ffc42e"))

	def __init__(self):
		self.m = Mark(7.6, 5, 8)
		self.top = min(p[1] for q in self.m.polys for p in q)

	def frame(self, i):
		fire = np.minimum(np.load(prep.OUT / f"fire_{i:03d}.npy").astype(np.float32), 1.1)
		fire = ndimage.gaussian_filter(fire, (5.5, 4.0))
		h, w = fire.shape
		at = ((YY + 7.2 - self.top) / 16 * h, ((XX - 5) / 0.90 + 5) / 10 * w)   # its hearth sits on the top edge of the mark
		fire = ndimage.map_coordinates(fire, at, order=3, mode="constant")
		up = np.clip((self.top - YY) / self.top, 0, 1)
		side = np.abs(XX - 5) / 4.2
		f = fire - 0.17 - 0.16 * up - 0.30 * up * side ** 2 - 0.42 * np.clip(YY - self.top, 0, 3) - 0.9 * smoothstep(0.86, 1.05, side)
		a = np.zeros((H, W, 3), np.float32)
		for level, colour in self.FLAT:
			a = over(a, rgb(colour), smoothstep(-0.006, 0.006, f - level * (1 + 0.45 * up)))
		a = a * (1 - self.m.gap)[..., None]
		return out(brand(a, self.m, "#d63c0a", "#ff6a1e"))


ART = {"hellfire": Hellfire, "overvolt": Overvolt, "longsword": Longsword, "viper": Viper}
_made = {}


def frame(name, i):
	if name not in _made:
		_made[name] = ART[name]()
	return _made[name].frame(i)
