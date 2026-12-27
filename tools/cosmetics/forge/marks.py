"""The sharp Velo mark in front of simple pixel backdrops: few shapes, few colours, calm behind the mark.
The backdrop follows the rules of pixels.py; the mark is laid over it at full texture resolution, in its two flat tones."""
import numpy as np
from PIL import Image

from pixels import BAYER, H, TAU, W, X, Y, Scene, box, c, cloud, disc, dot, mix, mount, pine, poly, put, shift, sky, sprite, stars
from relief import Mark

_MARK = {}


def mark(width):
	"""Outline, whole mark and lit halves as 320 x 512 coverage."""
	if width not in _MARK:
		m = Mark(width, 5, 8)
		_MARK[width] = [np.asarray(Image.fromarray((v.clip(0, 1) * 255).round().astype(np.uint8)).resize((320, 512), Image.BOX), np.float32)[..., None] / 255
		                for v in (m.gap, m.full, m.lit)]
	return _MARK[width]


class Badge(Scene):
	EDGE, DARK, BRIGHT = "#000000", "#c60f2a", "#ee243e"
	WIDTH = 6.8

	def frame(self, i):
		a = np.asarray(super().frame(i), np.float32)
		for m, col in zip(mark(self.WIDTH), (self.EDGE, self.DARK, self.BRIGHT)):
			a = a + (c(col).astype(np.float32) - a) * m
		return Image.fromarray(a.round().astype(np.uint8))


class Sundown(Badge):
	"""A huge sun sinks into the sea behind the mark."""
	EDGE, DARK, BRIGHT = "#3a0f4a", "#a81e62", "#e0357a"
	SEA = 98

	def setup(self, a):
		sky(a, ["#3b1c6e", "#6b2a86", "#a83c8c", "#e2607e", "#ff9470"], 0, self.SEA)
		s = disc(39.5, 64, 35) & (Y < self.SEA)
		put(a, s, "#ffd878")
		put(a, s & (Y < 46), "#fff0a8")
		put(a, s & (Y >= 40) & (Y < 46) & (BAYER < (Y - 40) / 6), "#ffd878")
		put(a, s & (Y >= 82), "#ffbc68")

	def move(self, a, i, p):
		for x0, y, w in ((4, 20, 22), (52, 13, 18), (70, 34, 14), (-6, 74, 15), (72, 80, 16)):
			for wrap in (0, -96):
				x = int(x0 + 96 * p) + wrap if y < 30 else x0 + round(2 * np.sin(TAU * p + y))
				put(a, box(x, y, w, 2) | box(x + 3, y - 1, w - 8, 1) | box(x + 5, y + 2, w - 7, 1), "#c94e8e" if y < 40 else "#ffb088")
		put(a, Y >= self.SEA, "#5a2480")
		put(a, Y >= self.SEA + 14, "#431a6c")
		put(a, box(0, self.SEA, W, 1), "#ff9a80")
		for y in range(self.SEA + 1, H, 2):                     # the path of light
			d = y - self.SEA
			half = 27 - d * 0.45 + 4 * np.sin(y * 1.7 + TAU * (2 * p))
			put(a, box(0, y, W, 1) & (np.abs(X - 39.5 - 1.5 * np.sin(y * 0.9 - TAU * p)) < half), "#ffd070" if d < 10 else "#ff9a70" if d < 20 else "#d85a84")
			for k in range(2):
				x = (y * y * 13 % 96 + k * 48 + 96 * p * (1 if y % 4 == 1 else -1)) % 96 - 8
				put(a, box(int(x), y, 7, 1), "#7c3498")


class Peaks(Badge):
	"""Blue mountain ranges and slow snow."""
	EDGE, DARK, BRIGHT = "#0c1c48", "#8cc8f4", "#f2fbff"

	def setup(self, a):
		sky(a, ["#142a66", "#1e4488", "#2f68ac", "#5494cc", "#8cc0e2"], 0, 100)
		for px, py, base, wl, wr, seed in ((38, 58, 128, 40, 40, 3), (4, 66, 128, 34, 44, 8), (75, 62, 128, 42, 30, 5)):
			mount(a, px, py, base, wl, wr, ("#4c82c0", "#346099", "#eef8ff", "#a8d0ec"), seed, 11)
		for px, py, wl, wr, seed in ((20, 92, 40, 40, 11), (58, 95, 40, 44, 12)):
			mount(a, px, py, 128, wl, wr, ("#28549a", "#1d407c"), seed)
		put(a, poly((-6, 128), (-6, 112), (10, 109), (28, 115), (48, 111), (66, 115), (90, 107), (90, 128)), "#122c62")
		for x, h in ((-1, 16), (6, 21), (13, 14), (66, 13), (73, 20), (80, 16)):
			pine(a, x, 126, h, "#0a1c44", "#16305e")
		put(a, Y >= 124, "#0a1c44")

	def move(self, a, i, p):
		r = np.random.RandomState(3)
		for k in range(70):
			x0, y0, v = r.randint(W), r.randint(H), 1 + (k % 3 == 0)
			x, y = x0 + 3 * np.sin(TAU * p + k), (y0 + H * p * 0.5 * v * 2 / 2) % H if v == 2 else (y0 + 64 * p) % 64 + 64 * (k % 2)
			dot(a, x % W, y, "#ffffff" if v == 2 else "#b8dcf4")
			if v == 2 and k % 2:
				dot(a, (x + 1) % W, y, "#ffffff")


class Blossom(Badge):
	"""Cherry branches on pale pink, petals falling."""
	EDGE, DARK, BRIGHT = "#fff6f4", "#b81848", "#ee4274"

	def setup(self, a):
		sky(a, ["#ffc4d2", "#ffd6dc", "#ffe6e4", "#fff2ea"], 0, H)

	def spray(self, a, pts, flip, s):
		f = (lambda x, y: (W - 1 - x, H - 1 - y)) if flip else (lambda x, y: (x, y))
		for (x0, y0, w0), (x1, y1, w1) in zip(pts, pts[1:]):
			for q in np.linspace(0, 1, 40):
				x, y = f(x0 + (x1 - x0) * q, y0 + (y1 - y0) * q + s * (x0 + (x1 - x0) * q) / 60)
				w = w0 + (w1 - w0) * q
				put(a, disc(round(x), round(y), w), "#6a3a50")

	BLOOM = (("..aa.aa..", ".aaaaaaa.", ".aabbbaa.", "aabbcbbaa", "aabcycbaa", ".abbcbba.", ".aaabaaa.", ".aaa.aaa.", "..a...a.."),
	         (".aa.aa.", "aaabaaa", "aabcbaa", ".bcycb.", "aaabaaa", "aaa.aaa", ".a...a."),
	         (".a.a.", "aabaa", ".byb.", "aabaa", ".a.a."))

	def flowers(self, a, spots, flip, s):
		for k, (x, y, r) in enumerate(spots):
			y = y + s * x / 60
			if flip:
				x, y = W - 1 - x, H - 1 - y
			rows = self.BLOOM[0 if r > 4 else 1 if r > 3 else 2]
			tone = ("#ff9cb8", "#f3769c") if k % 2 else ("#ffb6ca", "#fa86a8")
			d = len(rows) // 2
			for sx, sy, col in ((0, 1, "#d85884"), (0, 0, None)):       # a flat shadow, then the bloom
				for j, row in enumerate(rows):
					for q, ch in enumerate(row):
						if ch != ".":
							dot(a, round(x) - d + q + sx, round(y) - d + j + sy, col or {"a": tone[0], "b": tone[1], "c": "#d84878", "y": "#ffe08a"}[ch])

	def move(self, a, i, p):
		s = 1.4 * np.sin(TAU * p)
		for flip in (False, True):
			self.spray(a, ((-2, 7, 2.2), (14, 11, 1.6), (30, 8, 0.9), (48, 12, 0.4)), flip, s)
			self.spray(a, ((14, 11, 1.2), (20, 20, 0.4)), flip, s)
			self.spray(a, ((3, 8, 1.4), (6, 24, 0.7), (4, 36, 0.3)), flip, s)
			self.flowers(a, ((2, 3, 6), (12, 7, 5), (21, 5, 5), (31, 8, 5), (40, 9, 4), (49, 12, 3), (20, 18, 4), (4, 17, 5), (7, 26, 4), (3, 35, 3)), flip, s)
		r = np.random.RandomState(5)
		for k in range(20):                                    # petals
			x0, y0 = r.randint(W), r.randint(H)
			y = (y0 + H * p) % H
			x = (x0 - 80 * p * (k % 2) + 4 * np.sin(TAU * p * 2 + k)) % W
			f = (i // 6 + k) % 3
			put(a, box(int(x), int(y), 2 if f else 1, 1 if f == 1 else 2), "#f07a9c" if k % 3 else "#ff9cb8")


class Pines(Badge):
	"""A quiet green forest in layers, mist and fireflies."""
	EDGE, DARK, BRIGHT = "#04201e", "#3cc47c", "#b4f78c"

	def setup(self, a):
		sky(a, ["#0c3a3c", "#14524c", "#1f6e5c", "#3a8e6c"], 0, 96)

	def row(self, a, seed, base, h, step, col):
		r = np.random.RandomState(seed)
		for x in range(-4, W + 6, step):
			pine(a, x + r.randint(-1, 2), base, h + r.randint(-5, 6), col)
		put(a, Y >= base - 1, col)

	def mist(self, a, y, p, col, seed):
		top = y + np.round(1.6 * np.sin(TAU * (X / 40 + p) + seed) + 1.2 * np.sin(TAU * (X / 26.667 - p) + seed * 2))
		put(a, (Y >= top) & (Y < top + 12) & ((Y - top) / 12 < 1 - BAYER), col)

	def move(self, a, i, p):
		self.row(a, 1, 84, 32, 9, "#1c5e52")
		self.mist(a, 78, p, "#3a8e6c", 0)
		self.row(a, 2, 106, 36, 12, "#114440")
		self.mist(a, 100, -p, "#24705c", 2)
		self.row(a, 4, 130, 34, 14, "#082a2c")
		r = np.random.RandomState(14)
		for k in range(16):                                    # fireflies
			x = r.randint(3, 77) + 3 * np.sin(TAU * p + k)
			y = r.randint(8, 122) + 3 * np.sin(TAU * p * (1 + k % 2) + k * 2)
			g = np.sin(TAU * (p + r.rand()))
			if g > -0.3:
				for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
					if g > 0.4:
						dot(a, x + dx, y + dy, "#6cb85c")
				dot(a, x, y, "#f0ffa0")


class Molten(Badge):
	"""Dark rock over a lake of lava, embers going up."""
	EDGE, DARK, BRIGHT = "#1a0608", "#ee5a1c", "#ffc43c"

	def setup(self, a):
		sky(a, ["#16080e", "#240b12", "#3c0f16", "#5e1618", "#8a2418"], 0, 104)
		for side in (1, -1):
			for pts, col, rim in ((((0, 0), (17, 0), (13, 16), (15, 30), (9, 46), (12, 62), (7, 78), (10, 104), (0, 104)), "#2c0c12", "#4c141a"),
			                      (((0, 0), (9, 0), (6, 20), (8, 38), (4, 60), (6, 84), (5, 104), (0, 104)), "#14060a", "#2c0c12")):
				m = poly(*[(x if side > 0 else W - 1 - x, y) for x, y in pts])
				put(a, m, col)
				put(a, m & ~shift(m, -side, 0), rim)

	def move(self, a, i, p):
		for k, (y, amp, wl, sp, col, crest) in enumerate(((100, 1.6, 40, 1, "#c8341a", "#ff7a28"), (108, 2.0, 26.667, -1, "#ee5a1c", "#ffa030"), (117, 2.2, 40, 1, "#ffa030", "#ffe070"))):
			top = np.round(y + amp * np.sin(TAU * (X / wl + sp * p) + k) + 0.8 * np.sin(TAU * (X / 16 - sp * p) + k * 2))
			put(a, Y >= top, col)
			put(a, (Y >= top) & (Y < top + 1), crest)
			put(a, (Y >= top + 4) & (Y < top + 5) & ((X + k * 9) % 20 < 8), mix(col, crest, 0.5))
		for x, y, w in ((9, 111, 12), (54, 106, 15), (34, 121, 10)):
			y += round(0.8 * np.sin(TAU * p + x))
			put(a, box(x, y, w, 2) | box(x + 2, y - 1, w - 5, 1), "#3c0f16")
			put(a, box(x + 2, y - 1, w - 5, 1), "#6a1c1c")
		r = np.random.RandomState(21)
		for k in range(34):                                    # embers
			x0, q = r.randint(4, 76), (r.rand() + p * (1 + k % 2)) % 1
			x, y = x0 + 3 * np.sin(TAU * q + k), 102 - q * r.randint(50, 104)
			col = "#ffe070" if q < 0.25 else "#ff8a2a" if q < 0.6 else "#a8301c"
			put(a, box(round(x), round(y), 2, 2) if k % 5 == 0 and q < 0.6 else box(round(x), round(y), 1, 1), col)


class Lagoon(Badge):
	"""Under water: shafts of light, a few fish, sand and weed."""
	EDGE, DARK, BRIGHT = "#04344c", "#28c8cc", "#d4fff0"

	def setup(self, a):
		sky(a, ["#3cc4cc", "#22a4ba", "#1684a4", "#10668c", "#0c4c74"], 0, 116)

	def move(self, a, i, p):
		for k, (x, w) in enumerate(((6, 9), (30, 13), (58, 8), (80, 12))):   # shafts of light
			q = x + 3 * np.sin(TAU * p + k * 1.7)
			m = (X + Y * 0.42 > q + 6) & (X + Y * 0.42 < q + 6 + w + Y * 0.06) & (Y < 96)
			b = a[m].astype(int)
			keep = (BAYER < 1.15 - Y / 96)[m]
			b[keep] += (14, 24, 22)
			a[m] = b.clip(0, 255).astype(np.uint8)
		top = np.round(3 + 1.2 * np.sin(TAU * (X / 20 + p)) + np.sin(TAU * (X / 40 - p)))
		put(a, Y < top, "#a4f0e4")
		put(a, (Y >= top) & (Y < top + 1), "#e8fff4")
		put(a, Y >= 114 + np.round(2 * np.sin(X / 13)), "#1c7c8c")
		put(a, Y >= 118 + np.round(2 * np.sin(X / 9 + 2)), "#2c9c98")
		for x, h, col in ((3, 34, "#0a5a68"), (8, 24, "#0c7070"), (13, 14, "#0a5a68"), (67, 16, "#0a5a68"), (72, 28, "#0c7070"), (77, 38, "#0a5a68")):
			for q in range(h):
				sway = round(q / h * 3 * np.sin(TAU * p - q * 0.16 + x))
				put(a, box(x + sway + (q // 4 % 2), 122 - q, 3 if q < h * 0.8 else 2, 1), col)
		for x0, y0, d, col in ((10, 26, 1, "#ffd45c"), (24, 33, 1, "#ffd45c"), (2, 36, 1, "#ffd45c"), (60, 98, -1, "#ff9a6c"), (72, 104, -1, "#ff9a6c")):
			x, y = round((x0 + d * 96 * p) % 96) - 8, y0 + round(np.sin(TAU * 2 * p + x0))
			fish = ("#.###. ###### #.###.", "...##. ###### ...##.")[i // 4 % 2]
			sprite(a, x, y, fish, {"#": col}, d < 0)
		r = np.random.RandomState(6)
		for k in range(14):
			y = (r.randint(110) - 110 * p) % 110 + 5
			x = r.randint(4, 76) + 1.5 * np.sin(TAU * p * 2 + k)
			dot(a, x, y, "#c8fff0")
			if k % 3 == 0:
				for dx, dy in ((1, -1), (2, 0), (1, 1)):
					dot(a, x + dx, y + dy, "#7cdcd8")


class Skyline(Badge):
	"""A city at night: three rows of towers, lit windows."""
	EDGE, DARK, BRIGHT = "#080c28", "#1e78ff", "#6cd4ff"

	def setup(self, a):
		sky(a, ["#0e1848", "#1a2a6c", "#2c4490", "#4a68b4", "#7c94cc"], 0, 112)
		self.lamps, bare = [], a.copy()
		for seed, top, vary, col, edge, lamp, odds in ((3, 74, 16, "#30488c", "#3c58a0", "#8ca4d8", 0.25), (8, 90, 14, "#1c2c68", "#283c80", "#ffd06c", 0.4), (5, 108, 10, "#0c1438", "#18224e", "#ffb84c", 0.35)):
			r = np.random.RandomState(seed)
			x = -r.randint(1, 5)
			while x < W:
				w, y = r.choice((8, 10, 12, 14)), top + r.randint(-vary, vary)
				put(a, box(x, y, w, H), col)
				put(a, box(x, y, 1, H) | box(x, y, w, 1), edge)
				kind = r.randint(4)
				if kind == 0:
					put(a, box(x + w // 2 - 2, y - 3, 4, 3) | box(x + w // 2, y - 10, 1, 8), col)
				elif kind == 1:
					put(a, box(x + 2, y - 3, w - 4, 3), col)
				for wy in range(y + 3, H, 4):
					for wx in range(x + 2, x + w - 2, 3):
						if r.rand() < odds:
							if r.rand() < 0.3:
								self.lamps.append((wx, wy, lamp, col, r.randint(48)))
							else:
								put(a, box(wx, wy, 1, 2), lamp)
				x += w + (r.randint(3) if seed != 5 else 0)
			# windows of the row behind must not flicker through the row in front
			self.lamps = [q for q in self.lamps if (a[q[1], min(max(q[0], 0), W - 1)] == c(q[3])).all()]

		self.open = (a == bare).all(-1)                          # sky that no tower covers

	def move(self, a, i, p):
		s = np.zeros_like(a)
		stars(s, 4, 34, 52, i, ("#ffffff", "#a8b8e8", "#5c74b8"))
		m = s.any(-1)
		a[m] = s[m]
		for x0, y, w, turns, col in ((0, 12, 40, 1, "#22347c"), (60, 30, 52, 1, "#2c4490"), (100, 58, 44, 2, "#4a68b4"), (30, 72, 56, 1, "#6480c4")):
			for wrap in (-120, 0, 120):                             # thin clouds behind the towers
				x = round((x0 + 120 * turns * p) % 120) + wrap - 30
				put(a, self.open & (box(x, y, w, 3) | box(x + 7, y - 2, w - 22, 2) | box(x + 12, y + 3, w - 18, 2)), col)
		for x, y, col, _, ph in self.lamps:
			if (i + ph) % 48 < 30:
				put(a, box(x, y, 1, 2), col)
		x = round(100 * p) - 10                                  # a plane crosses once
		put(a, box(x, 22, 2, 1), "#c8d4f4")
		if i % 8 < 4:
			dot(a, x - 1, 22, "#ff5c5c")


class Nightfall(Badge):
	"""Above the clouds at night: a crescent moon over a violet sea of clouds."""
	EDGE, DARK, BRIGHT = "#1c0c48", "#9454f0", "#dcb8ff"

	def setup(self, a):
		sky(a, ["#160e40", "#24165c", "#3c2280", "#6034a0", "#9450b8", "#cc78c4"], 0, 104)
		put(a, disc(61, 19, 9) & ~disc(57, 16, 8), "#fff0d0")

	def bank(self, a, seed, y, r0, turns, p, cols):
		"""A bank of round puffs that repeats every 120 px."""
		r = np.random.RandomState(seed)
		m = Y >= y + 3
		for k in range(12):
			x, up, q = k * 10 + r.randint(-2, 3), r.randint(0, r0), r0 + r.randint(-3, 3)
			x = (x + 120 * turns * p) % 120 - 20
			m |= disc(round(x), y + 4 - up, q)
		put(a, m, cols[0])
		put(a, m & ~shift(m, 0, 2), cols[1])
		put(a, m & shift(m, 0, 13), cols[2])

	def move(self, a, i, p):
		s = np.zeros_like(a)
		stars(s, 23, 46, 74, i, ("#ffffff", "#c4b0f4", "#7c60c0"))
		m = s.any(-1) & ~disc(60, 18, 11)
		a[m] = s[m]
		self.bank(a, 2, 96, 7, 1, p, ("#a45cc4", "#d890dc", "#8c4cb4"))
		self.bank(a, 7, 108, 8, 1, -p, ("#6c3ca8", "#a468d4", "#58309a"))
		self.bank(a, 5, 121, 10, 1, p, ("#3c2280", "#6c44b8", "#2c1868"))


class Autumn(Badge):
	"""Golden hills with a few red trees, leaves on the wind."""
	EDGE, DARK, BRIGHT = "#fff4dc", "#b82818", "#f05a2c"

	def tree(self, a, x, y, r, cols):
		put(a, box(x - (r > 6), y - r, 1 + (r > 6) + (r > 9), r + 1), "#6c3420")
		cy = y - r * 1.7
		m = disc(x, cy, r) | disc(x - r * 0.6, cy + r * 0.45, r * 0.68) | disc(x + r * 0.6, cy + r * 0.45, r * 0.68)
		put(a, m, cols[1])
		put(a, m & (disc(x - r * 0.25, cy - r * 0.2, r * 0.85) | disc(x - r * 0.75, cy + r * 0.3, r * 0.5)), cols[0])
		put(a, m & disc(x - r * 0.4, cy - r * 0.45, r * 0.42), cols[2])

	def setup(self, a):
		sky(a, ["#ffcc80", "#ffdc9c", "#ffecc0", "#fff4d8"], 0, 92)
		red, gold = ("#d84a28", "#a83020", "#f47038"), ("#f09030", "#cc6824", "#ffb448")
		for y0, amp, wl, ph, col, trees in (
			(88, 3, 34, 0.5, "#fcd080", ((8, 4, 1), (17, 3, 0), (70, 4, 0), (61, 3, 1))),
			(100, 4, 27, 2.6, "#f4ac50", ((3, 7, 0), (76, 8, 1), (62, 5, 0), (18, 5, 1))),
			(114, 4, 22, 0.4, "#dc7c34", ((13, 11, 0), (69, 10, 0)))):
			edge = np.round(y0 + amp * np.sin(X / wl * 2 + ph))
			put(a, Y >= edge, col)
			put(a, Y == edge, mix(col, "#fff4d8", 0.35))
			for x, r, k in trees:
				self.tree(a, x, int(edge[0, x]) + 1, r, gold if k else red)

	def move(self, a, i, p):
		r = np.random.RandomState(11)
		for k in range(18):
			y = (r.randint(H) + H * p) % H
			x = (r.randint(W) - W * p * (k % 2) + 5 * np.sin(TAU * 2 * p + k)) % W
			f = (i // 6 + k) % 4
			col = ("#e85a2c", "#f49030", "#c43c24")[k % 3]
			put(a, (box(int(x), int(y), 3, 2), box(int(x), int(y), 2, 3), box(int(x), int(y), 3, 1), box(int(x), int(y), 2, 2))[f], col)


class Daydream(Badge):
	"""A clear blue day and slow, fat clouds."""
	EDGE, DARK, BRIGHT = "#ffffff", "#1c54d0", "#3c8cff"

	def setup(self, a):
		sky(a, ["#4cacf4", "#6cc0f8", "#94d4fc", "#bce6ff"], 0, H)

	def move(self, a, i, p):
		for x0, y, k, turns, cols in ((20, 24, 0.6, 1, ("#c8eaff", "#e0f4ff", "#acdcfc")), (76, 46, 0.5, 1, ("#c8eaff", "#e0f4ff", "#acdcfc")), (48, 104, 0.7, 1, ("#d4eeff", "#ecf8ff", "#b4e0fc")),
		                              (66, 16, 1.0, 1, ("#f0faff", "#ffffff", "#b8def8")), (10, 116, 1.2, 1, ("#f0faff", "#ffffff", "#b8def8")), (74, 124, 1.3, 1, ("#f0faff", "#ffffff", "#b8def8"))):
			for wrap in (-120, 0, 120):
				x = round((x0 + 120 * turns * p) % 120) + wrap - 20
				if -30 < x < W + 30:
					cloud(a, [(x + dx * k, y - dy * k, q * k) for dx, dy, q in ((-14, 1, 6), (-5, 5, 9), (6, 7, 10), (16, 2, 7))], round(y + 4 * k), cols)
		bird = i // 6 % 2
		for x0, y in ((8, 36), (16, 32), (22, 39)):
			x = round((x0 + 96 * p) % 96) - 8
			sprite(a, x, y, ("#...# .#.#. ..#..", "..... ##.## ..#..")[bird], {"#": "#2c68b4"})


ART = {"sundown": Sundown, "peaks": Peaks, "blossom": Blossom, "pines": Pines, "molten": Molten,
       "lagoon": Lagoon, "skyline": Skyline, "nightfall": Nightfall, "autumn": Autumn, "daydream": Daydream}
_READY = {}


def frame(name, i):
	if name not in _READY:
		_READY[name] = ART[name]()
	return _READY[name].frame(i)
