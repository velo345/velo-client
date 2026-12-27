"""Pixel art scenes for capes: 80 x 128 real pixels, small palettes, ordered dither, no anti-aliasing. Every class draws its
still parts once and the moving parts per frame; all motion closes after N frames."""
import numpy as np
from PIL import Image, ImageDraw

W, H, N, TAU = 80, 128, 48, 2 * np.pi
Y, X = np.mgrid[0:H, 0:W]
BAYER = (np.tile(np.array([[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]), (H // 4, W // 4)) + 0.5) / 16


def c(v):
	return np.array([int(v[i:i + 2], 16) for i in (1, 3, 5)], np.uint8)


def mix(a, b, t):
	return "#%02x%02x%02x" % tuple(int(round(float(p) + (float(q) - float(p)) * t)) for p, q in zip(c(a), c(b)))


# ---- masks ----

def ink(fn):
	im = Image.new("1", (W, H))
	fn(ImageDraw.Draw(im))
	return np.array(im)


def box(x, y, w, h):
	return (X >= x) & (X < x + w) & (Y >= y) & (Y < y + h)


def poly(*pts):
	return ink(lambda d: d.polygon([tuple(p) for p in pts], fill=1, outline=1))


def line(*pts, w=1):
	return ink(lambda d: d.line([tuple(p) for p in pts], fill=1, width=w))


def disc(x, y, r, ry=None):
	ry = ry or r
	return ((X - x) / (r + 0.35)) ** 2 + ((Y - y) / (ry + 0.35)) ** 2 <= 1


def shift(m, dx, dy):
	o = np.zeros_like(m)
	o[max(dy, 0):H + min(dy, 0), max(dx, 0):W + min(dx, 0)] = m[max(-dy, 0):H + min(-dy, 0), max(-dx, 0):W + min(-dx, 0)]
	return o


# ---- paint ----

def put(a, m, colour):
	a[m] = c(colour)


def dot(a, x, y, colour):
	x, y = int(round(x)), int(round(y))
	if 0 <= x < W and 0 <= y < H:
		a[y, x] = c(colour)


def sky(a, cols, y0, y1, hard=2.4, where=None):
	"""Flat bands with a narrow dithered seam between them."""
	v = np.clip((Y + 0.5 - y0) / (y1 - y0), 0, 0.9999) * (len(cols) - 1)
	idx = np.floor(v) + ((v % 1 - 0.5) * hard + 0.5 > BAYER)
	m = (Y >= y0) & (Y < y1) if where is None else where
	a[m] = np.array([c(q) for q in cols])[idx.astype(int).clip(0, len(cols) - 1)][m]


def light(a, x, y, r, colour, power, steps=4, ry=None):
	"""Stepped, dithered glow."""
	d = np.hypot(X - x, (Y - y) * r / (ry or r)) / r
	k = np.clip(np.floor((1 - d) * steps + BAYER) / steps, 0, 1)[..., None] * power
	a[:] = np.round(a + (c(colour).astype(float) - a) * k).astype(np.uint8)


def sprite(a, x, y, rows, pal, flip=False):
	for j, r in enumerate(rows.split()):
		for i, ch in enumerate(r[::-1] if flip else r):
			if ch in pal:
				dot(a, x + i, y + j, pal[ch])


def stars(a, seed, n, y1, i, cols=("#ffffff", "#a9b4e8", "#6470b0"), keep=None):
	r = np.random.RandomState(seed)
	for k in range(n):
		x, y, t, ph = r.randint(W), r.randint(y1), r.rand(), r.randint(N)
		if keep is not None and not keep[y, x]:
			continue
		blink = (i + ph) % N < 5 and k % 3 == 0
		dot(a, x, y, cols[2] if t < 0.55 or blink else cols[1] if t < 0.88 else cols[0])
		if t > 0.965 and not blink:
			for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
				if 0 <= x + dx < W and 0 <= y + dy < H and (keep is None or keep[y + dy, x + dx]):
					dot(a, x + dx, y + dy, cols[1])


def mount(a, px, py, base, wl, wr, cols, seed, snow=0):
	"""A peak with a lit and a dark face; the ridge between them wanders. cols: lit, dark, snow lit, snow dark."""
	r = np.random.RandomState(seed)
	rid, jl, jr = 0.0, 0, 0
	for y in range(py, min(base, H)):
		t = (y - py) / (base - py)
		rid += r.choice((-1, 0, 1, 1)) * 0.8
		if y % 2:
			jl, jr = r.randint(-1, 2), r.randint(-1, 2)
		l, e = int(px - wl * t ** 0.92 + jl * (t > 0.05)), int(px + wr * t ** 0.92 + jr * (t > 0.05))
		m = int(np.clip(px + rid * 0.9, l, e))
		cap = snow and y - py < snow
		tip = snow and y - py < snow + 4 and not cap
		for x in range(max(l, 0), min(e + 1, W)):
			lit = x <= m
			frosty = cap or (tip and (x * 7 + seed) % 5 < 3 - (y - py - snow) * 0.6)
			a[y, x] = c(cols[(0 if lit else 1) + (2 if frosty else 0)])
		if t > 0.2 and r.rand() < 0.5 and m - l > 4:         # creases on the lit face
			x = r.randint(l + 1, m)
			for q in range(3):
				if 0 <= x - q < W and y + q < min(base, H):
					a[y + q, x - q] = c(cols[1] if not cap else cols[3])


def pine(a, x, base, h, dark, lit=None, snow=None, w=None):
	w = w or h * 0.27
	tier = max(4, h // 6)
	for k in range(h):
		t = k / h
		half = int(round(w * t * (0.55 + 0.45 * ((k % tier) / (tier - 1))) + 0.3))
		y = base - h + k
		for dx in range(-half, half + 1):
			if 0 <= x + dx < W and 0 <= y < H:
				col = dark
				if lit and dx < -half * 0.2 and (dx + k) % 3:
					col = lit
				if snow and (dx <= -half + 1 + half // 4 or dx >= half - half // 6) and k % tier < tier - 1:
					col = snow
				a[y, x + dx] = c(col)
	put(a, box(x, base, 1 + (h > 24), max(2, h // 12)), dark)


def cloud(a, puffs, base, cols):
	"""Round puffs on a flat base. cols: body, lit top, dark belly."""
	m = np.zeros((H, W), bool)
	for x, y, r in puffs:
		m |= disc(x, y, r)
	m &= Y <= base
	put(a, m, cols[0])
	put(a, m & (~shift(m, 1, 2)), cols[1])
	put(a, m & (Y > base - 3) & (shift(m, 0, 2)), cols[2])
	return m


def mirror(a, y0, i, tint, k, wob=1.6, squash=1.0, y1=H):
	"""Water: what is above y0 upside down, broken into rows that sway."""
	src = a.copy()
	for y in range(y0, y1):
		d = y - y0
		s = int(round(wob * min(1, d / 10) * np.sin(d * 0.9 + TAU * 2 * i / N) + (d / 40) * np.sin(d * 0.37 - TAU * i / N)))
		row = src[max(y0 - 1 - int(d * squash), 0)].astype(float)
		a[y] = np.round(np.roll(row, s, 0) * (1 - k) + c(tint) * k).astype(np.uint8)


def rain(a, i, seed, n, speed, long_, colour, slant=0.25, y1=H):
	"""speed must be a multiple of 3: the drops travel 144 rows or a multiple of it per loop."""
	r = np.random.RandomState(seed)
	for _ in range(n):
		x0, y0 = r.randint(W + 30), r.randint(144)
		y = (y0 + i * speed) % 144 - 8
		for q in range(long_):
			if y + q < y1:
				dot(a, x0 - int((y + q) * slant), y + q, colour)


KANA = {
	"ra": ".###. ..... ##### ....# ..##.", "me": "...#. .#.#. ..#.. .#.#. #....", "n": "#.... .#..# ....# ...#. ###..",
	"-": "..#.. ..#.. ..#.. ..#.. ..#..", "sa": ".#.#. ##### .#.#. ...#. ..#..", "ke": ".#... .#### #..#. ...#. ..#..", "ba": "..#.# ..... .#.#. #...# #...#",
}


class Scene:
	def __init__(self):
		self.still = np.zeros((H, W, 3), np.uint8)
		self.setup(self.still)

	def frame(self, i):
		a = self.still.copy()
		self.move(a, i, i / N)
		return Image.fromarray(a).resize((320, 512), Image.NEAREST)


class Alley(Scene):
	"""A wet back street at night: ramen bar, neon, a walker under an umbrella."""
	GROUND = 107

	def setup(self, a):
		sky(a, ["#0d0823", "#1d0f3f", "#3a1860", "#6d2379", "#b03a86"], 0, 92)
		for x, y, w, col in ((26, 44, 8, "#2b1552"), (33, 30, 9, "#24114a"), (41, 52, 7, "#2f1858"), (46, 38, 9, "#27134e")):
			put(a, box(x, y, w, 70), col)
			put(a, box(x, y, 1, 70), mix(col, "#b03a86", 0.35))
			for wy in range(y + 4, 96, 4):
				for wx in range(x + 2, x + w - 1, 3):
					put(a, box(wx, wy, 1, 2), "#d9739f" if (wx * 5 + wy * 3) % 7 < 2 else mix(col, "#b03a86", 0.22))
		put(a, line((37, 30), (37, 20)), "#24114a")
		put(a, box(26, 92, 28, 15), "#1b0d38")
		# left house
		put(a, box(0, 0, 25, 107), "#171230")
		put(a, box(24, 0, 1, 107), "#3a2a63")
		for y in range(2, 86, 4):
			for x in range((y // 4 % 2) * 4 - 2, 24, 8):
				put(a, box(x, y, 5, 1), "#201a40")
		for x, y, on in ((3, 6, 1), (14, 6, 0), (3, 28, 0), (13, 28, 1), (3, 50, 1)):
			self.window(a, x, y, on)
		self.cooler(a, 12, 52)
		# right house
		put(a, box(56, 0, 24, 107), "#131a33")
		put(a, box(56, 0, 1, 107), "#31507a")
		for y in range(3, 84, 6):
			put(a, box(57, y, 23, 1), "#192344")
		for x, y, on in ((60, 12, 0), (70, 12, 1), (60, 34, 1), (70, 34, 0), (70, 56, 1)):
			self.window(a, x, y, on)
		self.cooler(a, 59, 57)
		put(a, box(77, 0, 2, 84), "#0c1124")
		# ramen bar
		put(a, box(0, 78, 26, 29), "#0e0a20")
		put(a, box(1, 85, 23, 16), "#ffb84d")
		put(a, box(1, 85, 23, 4), "#ffdf8c")
		put(a, box(1, 97, 23, 4), "#c96a2b")
		for x in (4, 11, 18):
			put(a, box(x, 88, 1, 9), "#a24a24")
		put(a, box(7, 92, 3, 3) | box(6, 95, 5, 3), "#6b2a26")
		put(a, box(15, 92, 3, 3) | box(14, 95, 5, 3), "#4d2036")
		put(a, box(0, 101, 25, 6), "#5b2c33")
		for x in range(0, 25, 4):
			put(a, box(x, 101, 1, 6), "#3d1c29")
		for k in range(5):
			put(a, box(1 + k * 5, 84, 4, 5 + k % 2), "#c5243e")
			put(a, box(1 + k * 5, 84, 1, 5 + k % 2), "#8a1433")
		put(a, box(0, 78, 27, 5), "#7c1a36")
		put(a, box(0, 78, 27, 1), "#e0405a")
		for k in range(0, 27, 4):
			put(a, box(k, 79, 2, 4), "#f1e6d8")
		# vending machine and door
		put(a, box(69, 82, 11, 25), "#0b1020")
		put(a, box(70, 84, 10, 23), "#28406a")
		put(a, box(71, 86, 6, 8), "#7fb6e6")
		put(a, box(57, 86, 10, 21), "#c7d3e6")
		put(a, box(57, 86, 10, 1), "#ffffff")
		put(a, box(66, 86, 1, 21), "#7886a8")
		put(a, box(58, 88, 7, 9), "#1f2c52")
		for y in (88, 91, 94):
			for k, col in enumerate(("#ff5470", "#ffd15a", "#5ce0a0", "#5ab4ff")):
				put(a, box(58 + k * 2, y, 1, 2), col)
		put(a, box(58, 99, 5, 1) | box(58, 102, 7, 3), "#3a4668")
		# cables
		for p in (((24, 14), (34, 19), (46, 19), (56, 12)), ((24, 20), (36, 27), (47, 25), (56, 18)), ((0, 70), (12, 74), (24, 72))):
			put(a, line(*p), "#0a0618")
		for y in range(107, H):
			a[y] = c("#120c26")

	def window(self, a, x, y, on):
		put(a, box(x, y, 8, 12), "#0a0819")
		put(a, box(x + 1, y + 1, 6, 10), "#ffc566" if on else "#222a55")
		put(a, box(x + 1, y + 1, 6, 3), "#ffe3a1" if on else "#2f3b70")
		put(a, box(x + 4, y + 1, 1, 10) | box(x + 1, y + 5, 6, 1), "#0a0819")
		put(a, box(x - 1, y + 12, 10, 1), "#453a72")

	def cooler(self, a, x, y):
		put(a, box(x, y, 10, 7), "#5a5f86")
		put(a, box(x, y, 10, 1), "#8c92b8")
		put(a, disc(x + 3, y + 3, 2), "#2a2d4c")
		put(a, box(x + 7, y + 2, 2, 4), "#3c4066")
		put(a, box(x, y + 7, 10, 1), "#0a0819")

	def sign(self, a, x, y, words, back, glow, core, on):
		h = len(words) * 7 + 3
		put(a, box(x - 1, y - 1, 11, h + 2), "#07040f")
		put(a, box(x, y, 9, h), back)
		edge = box(x, y, 9, h) & ~box(x + 1, y + 1, 7, h - 2)
		put(a, edge, glow if on else mix(glow, back, 0.65))
		for k, w in enumerate(words):
			sprite(a, x + 2, y + 2 + k * 7, KANA[w], {"#": core if on else mix(glow, back, 0.5)})

	def move(self, a, i, p):
		off = i in (30, 31, 34)
		if not off:
			light(a, 25, 41, 24, "#ff3d8b", 0.42)
		light(a, 56, 52, 20, "#25d5ff", 0.38)
		light(a, 12, 94, 26, "#ff9a3d", 0.35)
		light(a, 61, 94, 13, "#9cc8ff", 0.25)
		put(a, box(24, 30, 3, 1) | box(55, 42, 3, 1), "#0a0618")
		for k, x in enumerate((28, 33)):                       # paper lanterns
			y = 80 + round(0.6 * np.sin(TAU * p + k * 2))
			put(a, line((x, 77), (x, y)), "#0a0618")
			put(a, disc(x, y + 3, 2, 3), "#e8323f")
			put(a, box(x - 1, y + 1, 1, 4), "#ff8a5c")
			dot(a, x, y + 7, "#ffcf6e")
		for k in range(3):                                     # steam from the bar
			q = (p * 2 + k / 3) % 1
			x = 9 + k * 4 + round(1.5 * np.sin(q * 6 + k))
			if q < 0.8:
				dot(a, x, 84 - q * 16, "#8d7aa8")
				dot(a, x + 1, 83 - q * 16, "#6a5a8a")
		# walker
		b = int(i // 6 % 2)
		x, y = 42, 90
		sprite(a, x - 5, y, "...rrrrr... ..rrsrrrrr. .rrsrrrrrrr rrrrrrrrrrr r..r.k.r..r .....k..... ....hhh.... ....hhfk... ...ccccck.. ...ccccc... ...ccccc... ...ccccc... ...ccccc...",
		       {"r": "#e23b52", "s": "#ff8f8f", "k": "#0a0618", "h": "#0f0a1e", "f": "#f2b08c", "c": "#3b4a8c"})
		put(a, box(x - 1 - b, y + 13, 1, 4) | box(x + 1 + b, y + 13, 1, 4), "#6a5a9c")
		a[box(x + 2, y + 9, 1, 4)] = c("#7f92dc")
		mirror(a, self.GROUND, i, "#0a0720", 0.42, 1.4)
		for y in (107, 111, 117, 125):                         # paving
			put(a, box(0, y, W, 1) & (BAYER > 0.45), "#0c0820")
		put(a, box(0, 107, W, 1), "#241a44")
		rain(a, i, 3, 34, 9, 4, "#8d86c8", y1=118)
		rain(a, i, 8, 20, 6, 2, "#5a4f98", y1=112)
		self.sign(a, 21, 25, ("ra", "-", "me", "n"), "#3b0b34", "#ff4f9a", "#ffd6ea", not off)
		self.sign(a, 51, 40, ("sa", "ke"), "#06284a", "#27d3ff", "#d8fbff", True)
		r = np.random.RandomState(5)
		for k in range(12):                                    # rings where drops land
			x, y, ph = r.randint(4, 76), r.randint(110, 126), r.randint(12)
			q = (i + ph) % 12
			if q < 2:
				dot(a, x, y, "#d6d0ff")
			elif q < 5:
				put(a, box(x - q + 1, y, 1, 1) | box(x + q - 1, y, 1, 1), "#8d86c8")


class Lake(Scene):
	"""Sundown over a mountain lake, a canoe on the light."""
	SHORE = 72

	def setup(self, a):
		sky(a, ["#2b1b52", "#4b2468", "#7d2f77", "#b9446f", "#ee6a5b", "#ffa053", "#ffd070"], 0, 70)
		light(a, 40, 46, 34, "#ffd070", 0.55, 5)
		put(a, disc(40, 46, 14), "#ffe28a")
		put(a, disc(39, 45, 12), "#fff2b8")
		for x, y, w, col in ((4, 14, 26, "#a23f78"), (10, 16, 14, "#c9557a"), (48, 22, 30, "#cf5870"), (56, 24, 16, "#f0806c"), (0, 31, 22, "#e0665f"), (0, 33, 12, "#ff9a6a"),
		                     (22, 40, 30, "#ff9f62"), (30, 42, 32, "#ffb56a"), (58, 37, 22, "#ff9a5e"), (45, 8, 16, "#6d2e74")):
			put(a, box(x, y, w, 2) & ~((X == x) & (Y == y)) & ~((X == x + w - 1) & (Y == y)), col)
		mount(a, 10, 40, 73, 26, 24, ("#a8446f", "#82366e", "#ffb48a", "#c9607a"), 4, 5)
		mount(a, 68, 34, 73, 26, 26, ("#a8446f", "#82366e", "#ffb48a", "#c9607a"), 9, 7)
		mount(a, 28, 54, 73, 22, 20, ("#7b2f68", "#5d2660", "#7b2f68", "#5d2660"), 2)
		mount(a, 54, 57, 73, 20, 22, ("#7b2f68", "#5d2660", "#7b2f68", "#5d2660"), 7)
		r = np.random.RandomState(1)
		for x in range(-1, W + 2, 3):
			pine(a, x, 72, r.randint(6, 12) + int(abs(x - 40) / 7), "#3a1a4a" if x % 2 else "#451f52", w=2.4)

	def move(self, a, i, p):
		for k, (x, y) in enumerate(((26, 27), (31, 24), (35, 28), (52, 31))):
			x, y, up = x + round(3 * np.sin(TAU * p + k * 0.4)), y + round(np.sin(TAU * p + k)), (i // 4 + k) % 3
			for dx, dy in ((0, 0), (1, (-1, 0, 1)[up]), (-1, (-1, 0, 1)[up]), (2, (-1, -1, 1)[up]), (-2, (-1, -1, 1)[up])):
				dot(a, x + dx, y + dy, "#3a1a4a")
		mirror(a, self.SHORE, i, "#8a3270", 0.24, 1.5, 0.95)
		put(a, box(0, self.SHORE, W, 1), "#2b1440")
		r = np.random.RandomState(6)
		for y in range(self.SHORE + 2, H, 2):                  # the light on the water
			w = 5 + (y - self.SHORE) * 0.22
			for k in range(3):
				x, ph = 40 + (r.rand() * 2 - 1) * w, r.randint(N)
				if (i * 2 + ph) % N < 27:
					put(a, box(int(x), y, 2 + r.randint(4), 1), "#fff2b8" if k == 0 else "#ffd070")
			if y % 4 == 0:
				x = (r.randint(W) + round(2 * np.sin(TAU * p + y))) % W
				put(a, box(x, y, 5 + r.randint(6), 1), "#d9687a")
		x, y = 40 + round(2.4 * np.sin(TAU * p)), 97
		put(a, box(x - 11, y + 5, 24, 1), "#ffe28a")
		put(a, box(x - 8, y + 6, 18, 2) & (BAYER > 0.35), "#24102f")
		sprite(a, x - 11, y - 8, """..........hhh........... .........hhhhh.......... ..........ss............ .........cccc........... ........cccccc.......... ........cccc.cw.........
			........cccc..w......... k.......ccccc.w........k kkk.....ccccc.w......kkk kkbbbbbbbbbbbbbwbbbbbbkk .kkkkkkkkkkkkkkwkkkkkkk. ..kkkkkkkkkkkkkwkkkkkk.. ....kkkkkkkkkk.wkkkk....""",
		       {"h": "#1c0c28", "s": "#b0506a", "c": "#3a1738", "k": "#24102f", "b": "#8e3a52", "w": "#5a2a48"})
		for x, b, h, w in ((1, 124, 78, 9), (13, 127, 40, 7), (79, 124, 88, 10), (67, 127, 46, 7)):
			pine(a, x, b, h, "#170b22", "#321640", w=w)
		for x in range(W):                                     # near bank with reeds
			top = 122 + round(2.5 * np.sin(x * 0.13 + 1.2) + abs(x - 40) * -0.06)
			a[top:, x] = c("#170b22")
			if (x * 7) % 5 < 2:
				h = 3 + (x * 5) % 6
				for q in range(h):
					dot(a, x + (q > h - 3) * round(0.7 * np.sin(TAU * p + x)), top - q, "#26112f")


class Campfire(Scene):
	"""A tent in the woods below the Milky Way."""

	def setup(self, a):
		sky(a, ["#070a1f", "#0c1433", "#14224d", "#1f3767", "#2f5480"], 0, 92)
		self.way = np.abs((X - 14) * 0.62 - (Y - 4) * 0.62 * 0.72 - 6 + 3 * np.sin(Y * 0.12))
		put(a, (self.way < 13) & (BAYER > 0.35 + self.way * 0.05) & (Y < 72), "#1c2c5e")
		put(a, (self.way < 8) & (BAYER > 0.35 + self.way * 0.08) & (Y < 66), "#39427f")
		put(a, (self.way < 4) & (BAYER > 0.5 + self.way * 0.1) & (Y < 60), "#6a62a4")
		self.free = np.ones((H, W), bool)
		put(a, disc(65, 17, 7), "#f5efcf")
		put(a, disc(68, 15, 6), "#101b40")
		self.free &= ~disc(65, 17, 9)
		mount(a, 22, 56, 96, 36, 30, ("#223a68", "#192c56", "#8fb0d8", "#5a7cb0"), 3, 7)
		mount(a, 62, 50, 96, 32, 34, ("#223a68", "#192c56", "#8fb0d8", "#5a7cb0"), 11, 9)
		r = np.random.RandomState(4)
		for col, lit, b, lo, hi, step in (("#12264a", "#183158", 94, 14, 24, 5), ("#0c1a38", "#122447", 100, 20, 34, 7)):
			for x in range(-2, W + 4, step):
				pine(a, x + r.randint(-1, 2), b, r.randint(lo, hi) + int(abs(x - 40) / 5), col, lit)
		put(a, Y >= 98, "#14203a")
		self.sky = (a[..., 2] > 0) & (Y < 50) & self.free

	def move(self, a, i, p):
		stars(a, 12, 130, 62, i, ("#ffffff", "#b9c4f2", "#7080bc"), self.sky)
		q = (i - 8) / 9
		if 0 <= q <= 1:                                        # shooting star
			for k in range(9):
				x, y = 60 - q * 40 + k, 24 + q * 20 - k * 0.5
				if k * 0.11 < 1.1 - q:
					dot(a, x, y, ("#ffffff", "#ffffff", "#b9c4f2", "#b9c4f2", "#7080bc")[min(k // 2, 4)])
		for y in range(98, H):                                 # grass
			for x in range(W):
				if (x * 5 + y * 11 + (x * y) % 7) % 9 == 0:
					a[y, x] = c("#1d2f4a")
		beat = 0.8 + 0.12 * np.sin(TAU * 3 * p) + 0.08 * np.sin(TAU * 7 * p + 1)
		light(a, 45, 108, 44, "#ff8a2e", 0.50 * beat, 6, 30)
		light(a, 45, 112, 22, "#ffc85a", 0.45 * beat, 4, 11)
		# tent
		put(a, poly((3, 112), (18, 84), (36, 112)), "#c2491f")
		put(a, poly((18, 84), (26, 82), (44, 108), (36, 112)), "#e8752b")
		put(a, line((18, 84), (26, 82), (44, 108)), "#ffb04a")
		put(a, line((3, 112), (18, 84), (36, 112)), "#7a2a1c")
		put(a, poly((12, 112), (18, 90), (26, 112)), "#ffd98a")
		put(a, poly((17, 112), (18, 90), (26, 112)), "#ffb850")
		put(a, line((18, 90), (18, 112)), "#7a2a1c")
		put(a, line((18, 84), (18, 80)) | line((3, 112), (0, 115)) | line((44, 108), (48, 111)), "#5a3a34")
		put(a, box(14, 106, 9, 6) & disc(18, 111, 4), "#8a3b2a")
		# log with a camper and a dog
		put(a, box(56, 113, 20, 5), "#5c3424")
		put(a, box(56, 113, 20, 1), "#c4713a")
		put(a, disc(56, 115, 1, 2), "#d99a5c")
		sprite(a, 59, 98, "...bbbb... ..bbbbbb.. ..bbbbbb.. ..ffbbbb.. ..ffhhhb.. ...ffhh... ..rrrrrr.. .orrrrrrr. orrrrrrrr. orrorrrrr. ffoorrrrr. .orrrrrrr. .ojjjjjjj. ojjjjjjjj. ojjj..jjj. ojj....... ojj....... ojj....... kkk.......",
		       {"b": "#27407c", "f": "#ffbe8a", "h": "#3a2230", "r": "#8a2436", "o": "#ff9a4a", "j": "#222c50", "k": "#160f1c"})
		wag = i // 5 % 2
		sprite(a, 69, 109, "o.o..... oooo.... fkoo.... .oooo... .fooooo. .foooooo .fo..ooo .fo..oo.", {"o": "#a85a2a", "f": "#ffc27a", "k": "#160f1c"})
		dot(a, 77, 113 - wag, "#a85a2a")
		# fire
		put(a, box(38, 117, 15, 2) | line((38, 116), (52, 119)) | line((52, 116), (38, 119)), "#3a1f1c")
		for x in range(37, 55, 3):
			put(a, box(x, 119, 2, 2), "#59607a" if x % 2 else "#444a66")
		for size, col in ((1, "#f0482a"), (0.76, "#ff8f2e"), (0.5, "#ffd257"), (0.26, "#fff6cc")):
			for dx in range(-6, 7):
				u = abs(dx) / (6.4 * (0.45 + 0.55 * size))
				if u < 1:
					h = 19 * size * (1 - u ** 1.4) * (0.78 + 0.16 * np.sin(TAU * 4 * p + dx * 1.3) + 0.16 * np.sin(TAU * 6 * p - dx * 0.8 + size * 3))
					put(a, box(45 + dx + (h > 9) * 0, int(118 - h), 1, int(h) + 1), col)
		r = np.random.RandomState(9)
		for k in range(14):
			ph, x0, sp = r.rand(), r.randint(-4, 5), r.randint(1, 3)
			q = (p * sp + ph) % 1
			if q < 0.75:
				dot(a, 45 + x0 * (1 + q) + 3 * np.sin(q * 7 + k), 104 - q * 52, "#ffd257" if q < 0.3 else "#ff8f2e" if q < 0.55 else "#a8443a")


class Pagoda(Scene):
	"""A five-storey tower before a huge moon, cherry blossom in front."""

	def setup(self, a):
		sky(a, ["#0e1236", "#1c1c52", "#3b2a70", "#6d3c86", "#b05a92", "#ee8f9c"], 0, 106)
		self.free = ~disc(46, 40, 31)
		stars(a, 21, 40, 60, 40, keep=self.free)
		light(a, 46, 40, 40, "#ffcfa8", 0.35, 5)
		put(a, disc(46, 40, 27), "#ffdcae")
		put(a, disc(45, 39, 25), "#fff0cc")
		for x, y, r in ((34, 30, 4), (57, 28, 3), (60, 45, 5), (36, 50, 3), (50, 21, 2)):
			put(a, disc(x, y, r), "#ffe0b4")
			put(a, disc(x, y, r) & ~shift(disc(x, y, r), 1, 1), "#f6c99a")

	def tower(self, a):
		wall, wood, roof, edge, dark = "#c8404a", "#7a1f36", "#2a2350", "#54479a", "#17122e"
		y = 32
		put(a, line((46, 16), (46, 32)), "#e9b04a")
		for k in range(4):
			put(a, box(45, 19 + k * 3, 3, 1), "#e9b04a")
		for k in range(5):
			half = 11 + k * 2.3
			body = half - 5
			for q in range(5):                                 # curved roof, the corners flick up
				e = int(round(half * (0.42 + 0.58 * (q / 4) ** 1.5)))
				put(a, box(46 - e, y + q, 2 * e + 1, 1), roof)
				if q == 0:
					put(a, box(46 - e, y, 2 * e + 1, 1), edge)
			for x in range(46 - int(half) + 3, 46 + int(half) - 2, 3):
				put(a, line((x, y + 4), (46 + (x - 46) * 0.62, y + 1)), "#3c3372")
			e = int(half)
			for s in (-1, 1):
				dot(a, 46 + s * (e + 1), y + 3, edge)
				dot(a, 46 + s * (e + 2), y + 2, edge)
				dot(a, 46 + s * e, y + 5, "#e9b04a")
			put(a, box(46 - e, y + 4, 2 * e + 1, 1), edge)
			put(a, box(46 - e + 2, y + 5, 2 * e - 3, 1), dark)
			b = int(body)
			put(a, box(46 - b, y + 6, 2 * b + 1, 7), wall)
			put(a, box(46 - b, y + 6, 2 * b + 1, 1), wood)
			for x in range(46 - b, 47 + b, 4 if b % 2 == 0 else 5):
				put(a, box(x, y + 6, 1, 7), wood)
			put(a, box(43, y + 7, 7, 5), "#ffcf6b")
			put(a, box(46, y + 7, 1, 5) | box(43, y + 9, 7, 1), "#b0562f")
			put(a, box(46 - b - 1, y + 12, 2 * b + 3, 1), "#e9b04a")
			y += 13
		return y

	def move(self, a, i, p):
		for k, (y, w, sp, col) in enumerate(((48, 24, 1, "#d9a0a8"), (60, 30, -1, "#c07a9a"), (28, 20, 1, "#e8b4a8"))):
			for off in (0, 120):                               # thin clouds pass the moon
				x = (k * 47 + sp * 120 * p) % 120 + off - 120
				put(a, box(x, y, w, 2) | box(x + 5, y - 1, w - 12, 1) | box(x + 8, y + 2, w - 9, 1), col)
		mount(a, 8, 70, 108, 34, 30, ("#5a3a80", "#472e70", "#5a3a80", "#472e70"), 5)
		mount(a, 76, 74, 108, 34, 30, ("#5a3a80", "#472e70", "#5a3a80", "#472e70"), 8)
		self.tower(a)
		put(a, box(24, 97, 45, 4), "#8088a8")
		put(a, box(24, 97, 45, 1), "#c0c6dc")
		put(a, box(20, 101, 53, 5), "#626a8e")
		put(a, box(20, 101, 53, 1), "#98a0c0")
		for x in range(22, 72, 6):
			put(a, box(x, 102, 1, 4), "#4c5376")
		for x in range(-2, W + 6, 6):                          # hedge and trees round the court
			h = 4 + (x * 7) % 5
			put(a, disc(x, 108 - (abs(x - 46) > 26) * h, 6), "#1e1a44")
			put(a, disc(x - 1, 106 - (abs(x - 46) > 26) * h, 4), "#2c2660")
		put(a, Y >= 107, "#1e1a44")
		for k in range(11):                                    # stairs come down to us
			w = 7 + k * 1.1
			put(a, box(46 - w, 106 + k * 2, 2 * w + 1, 1), "#c0c6dc")
			put(a, box(46 - w, 107 + k * 2, 2 * w + 1, 1), "#626a8e")
		for x, y in ((30, 104), (62, 104), (25, 115), (67, 115)):
			glow = 0.45 + 0.06 * np.sin(TAU * 3 * p + x)
			light(a, x, y + 3, 9, "#ffb04a", glow, 3)
			put(a, box(x - 3, y, 7, 1) | box(x - 1, y - 1, 3, 1), "#c0c6dc")
			put(a, box(x - 2, y + 1, 5, 4), "#4c5376")
			put(a, box(x - 1, y + 1, 3, 3), "#ffe28a")
			put(a, box(x - 1, y + 5, 3, 5) | box(x - 2, y + 10, 5, 1), "#8088a8")
		# branch
		sway = round(0.7 * np.sin(TAU * p))
		put(a, line((-1, 34), (8, 28), (16, 26), (26, 18), w=2) | line((8, 28), (12, 18), (20, 9)) | line((16, 26), (24, 28)) | line((-1, 20), (8, 12), (14, 3), w=2), "#2a1630")
		r = np.random.RandomState(14)
		for bx, by, n, s in ((2, 30, 7, 5), (11, 24, 8, 5), (18, 25, 7, 4), (26, 18, 9, 4), (12, 16, 7, 4), (20, 9, 9, 5), (25, 28, 6, 3), (4, 14, 9, 6), (13, 4, 9, 6), (2, 3, 9, 6)):
			for _ in range(n):
				x, y = bx + r.randint(-s, s + 1) + sway * (bx > 9), by + r.randint(-s, s + 1) * 0.7
				put(a, disc(x, y, 1), "#f283ac")
				dot(a, x - 1, y - 1, "#ffd3e2")
				dot(a, x, y - 1, "#ffb0cb")
				dot(a, x, y, "#d9507f" if _ % 3 == 0 else "#ffb0cb")
		for k in range(16):
			x0, y0, sp = r.randint(-10, 80), r.rand(), r.randint(1, 3)
			q = (p * sp + y0) % 1
			x, y = x0 + q * 34 + 3 * np.sin(TAU * 2 * q + k), q * 136 - 4
			dot(a, x, y, "#ffd3e2")
			dot(a, x + ((i // 4 + k) % 2), y + 1 - ((i // 4 + k) % 2), "#f283ac")


class Lighthouse(Scene):
	"""A light that keeps turning through the storm."""

	def setup(self, a):
		sky(a, ["#0a1626", "#10273a", "#1a3d50", "#2b5c69", "#4b8584"], 20, 98)
		a[:20] = c("#0a1626")

	def clouds(self, a, i, flash):
		r = np.random.RandomState(3)
		for y, n, size, sp, cols in ((24, 9, 9, 1, ("#1c3546", "#2c4c5c", "#142836")), (11, 9, 10, -1, ("#142736", "#203c4c", "#0d1b28")), (0, 9, 9, 1, ("#0c1924", "#162c3a", "#08121b"))):
			if flash:
				cols = [mix(q, "#d8f4ff", 0.10 + 0.14 * (y > 5)) for q in cols]
			puffs = []
			for k in range(n):
				x, yy, s = k * 120 / n, y + r.randint(-3, 4), size + r.randint(-3, 3)
				x = (x + sp * 120 * i / N) % 120 - 20
				puffs.append((x, yy, s))
			m = cloud(a, puffs, y + 9, cols)
			del m

	def move(self, a, i, p):
		flash = i in (30, 31, 34)
		if flash:
			a[:] = np.round(a + (c("#bfe8f0").astype(float) - a) * 0.12).astype(np.uint8)
		self.clouds(a, i, flash)
		if flash:
			put(a, line((16, 30), (12, 42), (18, 44), (11, 60), (15, 61), (9, 78)), "#f4fdff")
			put(a, line((12, 52), (6, 60), (8, 66)), "#bfe8f0")
		# the beam turns: wide to one side, towards us, wide to the other side
		lx, ly = 50, 45
		t = np.cos(TAU * p)
		side = np.sign(t) or 1
		reach = abs(t) ** 0.6 * 86
		if reach > 8:
			far = (X - lx) * side
			for spread, k in ((0.30, 0.22), (0.19, 0.28), (0.08, 0.35)):
				m = (far > 0) & (far < reach) & (np.abs(Y - ly - far * 0.05) < 1.5 + far * spread * (0.6 + 0.4 * abs(t)))
				fade = np.clip(1.15 - far / 86, 0, 1)
				m &= fade > BAYER * 0.8
				a[m] = np.round(a[m] + (c("#fff0b0").astype(float) - a[m]) * k).astype(np.uint8)
		# far sea
		put(a, Y >= 92, "#1b4654")
		for y in range(93, 104, 2):
			for x in range(W):
				if (x + y * 5 + (i // 2 if y % 4 == 1 else -(i // 2))) % 12 < 4:
					a[y, x] = c("#33707a")
		# rock
		rock = poly((26, 112), (30, 100), (35, 97), (37, 90), (43, 86), (58, 86), (61, 88), (76, 88), (80, 92), (80, 128), (24, 128))
		put(a, rock, "#22303a")
		for x, y, w, h in ((37, 90, 8, 5), (48, 90, 10, 6), (60, 92, 9, 7), (71, 91, 9, 7), (32, 99, 8, 7), (44, 99, 10, 8), (58, 101, 9, 7), (71, 100, 9, 8), (30, 109, 8, 6), (42, 110, 9, 7), (55, 111, 10, 7), (69, 111, 9, 6)):
			m = poly((x, y + 2), (x + 3, y), (x + w - 1, y), (x + w, y + h - 2), (x + w - 3, y + h), (x + 1, y + h - 1)) & rock
			put(a, m, "#33454f")
			put(a, m & ~shift(m, 0, 1), "#58707a")
			put(a, m & ~shift(m, -1, 0), "#1a252e")
		put(a, box(37, 86, 32, 1) & rock, "#4f7a58")
		put(a, box(43, 85, 18, 2), "#5f9464")
		put(a, box(56, 88, 21, 2) & rock, "#5f9464")
		put(a, box(56, 90, 23, 1) & rock, "#4f7a58")
		# house
		put(a, box(59, 76, 14, 13), "#c9d2d0")
		put(a, box(59, 76, 3, 13), "#97a6a8")
		put(a, box(59, 88, 14, 1), "#6d7b80")
		put(a, poly((57, 77), (61, 70), (72, 70), (75, 77)), "#8a2f36")
		put(a, line((61, 70), (72, 70)), "#c75048")
		put(a, box(68, 66, 3, 5), "#5b3436")
		put(a, box(64, 80, 5, 5), "#ffd070")
		put(a, box(66, 80, 1, 5) | box(64, 82, 5, 1), "#5b3436")
		# tower
		for y in range(52, 87):
			half = 5 + (y - 52) * 0.09
			red = (y - 52) // 7 % 2
			l, e = int(round(lx - half)), int(round(lx + half))
			put(a, box(l, y, e - l + 1, 1), "#d23b40" if red else "#f1ece0")
			put(a, box(l, y, 2, 1), "#ef6a5c" if red else "#ffffff")
			put(a, box(e - 3, y, 4, 1), "#8c2436" if red else "#a9b4b8")
		for y in (58, 71):
			put(a, box(49, y, 2, 4), "#22303a")
		put(a, box(47, 80, 5, 7), "#4a2a30")
		put(a, box(48, 81, 3, 6), "#7a4338")
		put(a, box(42, 50, 17, 2), "#22303a")
		for x in range(42, 59, 2):
			dot(a, x, 48, "#22303a")
		put(a, box(42, 47, 17, 1), "#3d525d")
		put(a, box(46, 40, 9, 10), "#ffe79a")
		put(a, box(46, 40, 1, 10) | box(54, 40, 1, 10) | box(50, 40, 1, 10), "#22303a")
		put(a, poly((44, 40), (48, 35), (52, 35), (56, 40)), "#d23b40")
		put(a, line((44, 40), (48, 35)), "#ef6a5c")
		put(a, box(50, 31, 1, 4), "#22303a")
		near = max(0, 1 - abs(t) * 2.2)
		light(a, lx, ly, 13 + 12 * near, "#fff6cf", 0.45 + 0.5 * near, 4)
		# near waves
		for k, (y, amp, wl, sp, col, foam) in enumerate(((106, 2.0, 40, 1, "#1f5f6a", "#7fc4c0"), (112, 2.6, 26.67, -1, "#174b58", "#a9dcd4"), (119, 3.0, 40, 1, "#103643", "#d6f2ea"))):
			top = y + amp * np.sin(TAU * (X / wl + sp * p) + k) + 1.1 * np.sin(TAU * (X / 16 - sp * 2 * p) + k * 2)
			sea = Y >= np.round(top)
			put(a, sea, col)
			crest = sea & ~shift(sea, 0, 1)
			put(a, crest, foam)
			slope = np.cos(TAU * (X / wl + sp * p) + k) * sp < -0.1
			put(a, sea & ~shift(sea, 0, 3) & slope, mix(col, foam, 0.45))
			put(a, crest & ~slope, mix(col, foam, 0.6))
			put(a, sea & (Y >= np.round(top) + 5) & (Y < np.round(top) + 6) & ((X + k * 7) % 13 < 6), mix(col, foam, 0.35))
		r = np.random.RandomState(2)
		for start, bx in ((6, 28), (30, 33)):                  # breakers on the rock
			q = ((i - start) % N) / 13
			if q < 1:
				for k in range(26):
					vx, vy = r.rand() * 1.6 - 1.0, 0.5 + r.rand()
					x, y = bx + vx * 13 * q, 107 - vy * 34 * q + 34 * q * q
					dot(a, x, y, "#ffffff" if k % 2 else "#a9dcd4")
					if q < 0.5:
						dot(a, x + 1, y, "#d6f2ea")
		rain(a, i, 4, 46, 9, 4, "#7fa9b4", 0.4)
		rain(a, i, 7, 26, 6, 3, "#3f6873", 0.4)


class Falls(Scene):
	"""A waterfall in the jungle, noon light."""

	def setup(self, a):
		sky(a, ["#4fb3e8", "#7fd0f0", "#b4e8f2", "#e4f7ea"], 0, 60)
		cloud(a, [(30, 14, 5), (38, 11, 7), (47, 13, 5), (53, 15, 3)], 17, ("#eefaff", "#ffffff", "#b9e0f0"))
		cloud(a, [(56, 26, 3), (62, 24, 5), (68, 26, 3)], 28, ("#eefaff", "#ffffff", "#b9e0f0"))
		mount(a, 40, 22, 70, 30, 34, ("#7cc0b4", "#5aa3a4", "#7cc0b4", "#5aa3a4"), 6)
		r = np.random.RandomState(8)
		self.tufts(a, r, [(x, 40 + abs(x - 40) * -0.1 + r.randint(-2, 3), 6) for x in range(0, 84, 6)], ("#3f9a5c", "#66bd62", "#2c7a55"))
		put(a, box(20, 38, 40, 62), "#2f3f4a")
		# cliffs left and right of the water
		for y in range(38, 100):
			for side in (0, 1):
				e = 27 + 2.5 * np.sin(y * 0.21) - (y - 38) * 0.05 + (y % 9 < 3) if side == 0 else 52 + 2.5 * np.sin(y * 0.17 + 2) + (y - 38) * 0.05 - (y % 11 < 4)
				xs = range(0, int(e)) if side == 0 else range(int(e), W)
				for x in xs:
					d = abs(x - e)
					k = (y + (x // 7) * 5 + int(2 * np.sin(x * 0.8))) % 13
					a[y, x] = c("#2f3f4a" if k == 0 or (x * 3 + (y // 13) * 7) % 17 == 0 else "#8d9a8a" if k in (1, 2) and d > 1 else "#66786f" if k < 8 else "#4d6060")
		self.tufts(a, r, [(x, 38 + r.randint(-1, 3), 5) for x in (0, 6, 12, 18, 23, 57, 63, 69, 75, 80)], ("#3d9a4a", "#7fd05a", "#24703f"))
		self.tufts(a, r, [(8, 56, 5), (3, 58, 5), (15, 72, 4), (2, 80, 6), (10, 86, 5), (70, 54, 5), (77, 57, 6), (62, 68, 4), (74, 78, 6), (66, 88, 5), (79, 86, 5)], ("#2f8a45", "#66bd4e", "#1f6340"))
		for x, y, n in ((5, 60, 14), (12, 60, 8), (68, 58, 12), (74, 62, 18), (17, 75, 10), (62, 71, 8)):
			for q in range(n):
				dot(a, x + round(np.sin(q * 0.6)), y + q, "#66bd4e" if q % 3 else "#2f8a45")

	def tufts(self, a, r, spots, cols):
		for x, y, s in spots:
			m = disc(x, y, s, s * 0.8)
			put(a, m, cols[0])
			put(a, m & ~shift(m, 1, 2), cols[1])
			put(a, m & ~shift(m, -1, -2), cols[2])
			for _ in range(s * 2):
				dx, dy = r.randint(-s, s + 1), r.randint(-s, s + 1)
				if m[int(np.clip(y + dy, 0, H - 1)), int(np.clip(x + dx, 0, W - 1))]:
					dot(a, x + dx, y + dy, cols[1] if dy < 1 else cols[2])

	def move(self, a, i, p):
		r = np.random.RandomState(1)
		for x in range(25, 55):                                # the fall: every column has its own streaks
			ph, long_ = r.randint(24), r.choice((8, 12, 24))
			top = 37 + int(1.5 * np.sin(x * 0.5))
			for y in range(top, 100):
				l = 28 + 1.5 * np.sin(y * 0.11) - (y - 38) * 0.05
				e = 51 + 1.5 * np.sin(y * 0.09 + 2) + (y - 38) * 0.05
				if l <= x <= e:
					k = (y - i * 2 + ph) % long_ / long_
					edge = min(x - l, e - x)
					col = "#ffffff" if k < 0.34 else "#d5f5ff" if k < 0.62 else "#9fdcf2" if k < 0.85 else "#68bce0"
					if edge < 2:
						col = "#68bce0" if k < 0.5 else "#4497c4"
					elif y < top + 3:
						col = "#ffffff"
					a[y, x] = c(col)
		for x, y, w, h in ((34, 57, 8, 6), (45, 72, 6, 5)):      # stones split it
			m = disc(x, y, w / 2, h / 2)
			put(a, m, "#4d6060")
			put(a, m & ~shift(m, 0, 1), "#7fd05a")
			put(a, m & ~shift(m, 0, -1), "#2f3f4a")
		# pool
		pool = Y >= 97
		sky(a, ["#8fe8e0", "#45c4cc", "#2299b4", "#17709a"], 97, H, where=pool)
		for y in range(99, H, 3):
			for k in range(4):
				x = (r.randint(W) + round(3 * np.sin(TAU * p + y + k))) % W
				if (i // 4 + k + y) % 6 < 4:
					put(a, box(x, y, 3 + r.randint(6), 1), "#d6fbf2" if k % 2 else "#74dcd8")
		for q in ((p * 2) % 1, (p * 2 + 0.5) % 1):               # rings from the impact
			m = disc(40, 100, 12 + 34 * q, 2 + 15 * q)
			ring = m & ~disc(40, 100, 11 + 34 * q, 1 + 15 * q) & pool
			put(a, ring & (BAYER > q * 0.9), "#e9fffb")
		for k in range(20):                                    # spray
			x0, ph = r.randint(-17, 18), r.randint(16)
			q = ((i + ph) % 16) / 16
			put(a, disc(40 + x0 * (1 + q * 0.35), 98 - 9 * np.sin(np.pi * q) * r.rand(), 3.4 * (1 - q) + 0.5), "#ffffff" if k % 3 else "#d5f5ff")
		for x, y, w in ((10, 103, 9), (20, 107, 5), (68, 104, 8), (60, 109, 5)):
			m = disc(x, y, w, w * 0.55)
			put(a, m, "#5d6f6d")
			put(a, m & ~shift(m, 0, 2), "#a4b0a0")
			put(a, m & ~shift(m, 0, -2), "#33454f")
			put(a, m & ~shift(m, 2, 1) & (X < x), "#66bd4e")
		light(a, 16, 0, 90, "#fff7c2", 0.16, 3)
		for k, (x0, y0, col) in enumerate(((22, 80, "#ff9a3d"), (56, 74, "#ff5f8f"), (48, 110, "#ffd84f"))):   # butterflies
			x, y = x0 + 7 * np.sin(TAU * p + k), y0 + 4 * np.sin(TAU * 2 * p + k * 2)
			w = (i // 3 + k) % 2
			dot(a, x, y, "#2a1a24")
			for d in (1, 2)[:2 - w]:
				dot(a, x - d, y - 1, col)
				dot(a, x + d, y - 1, col)
				dot(a, x - 1, y, col)
				dot(a, x + 1, y, col)
		# dark leaves close to us
		sway = np.sin(TAU * p)
		for bx, by, ang, n in ((-2, 128, -1.25, 26), (-2, 126, -0.75, 26), (0, 129, -0.3, 22), (82, 128, -1.9, 28), (82, 126, -2.4, 26), (80, 129, -2.85, 20), (-2, -2, 0.55, 24), (-2, 4, 1.0, 20), (82, -2, 2.6, 26), (82, 4, 2.15, 20)):
			ang += 0.03 * sway
			for q in range(n):
				t = q / n
				x, y = bx + np.cos(ang) * q, by + np.sin(ang) * q + 9 * t * t
				for s in (-1, 1):
					ln = 6.5 * np.sin(np.pi * min(t + 0.15, 1)) * (1 if q % 3 else 0.45)
					nx, ny = -np.sin(ang) * s + np.cos(ang) * 0.6, np.cos(ang) * s + np.sin(ang) * 0.6 + 0.3
					put(a, line((x, y), (x + nx * ln, y + ny * ln)), "#12503a" if s > 0 else "#1c6b42")
				dot(a, x, y, "#3f9a4c")


class Ringworld(Scene):
	"""An astronaut on a small moon below a ringed giant."""

	def setup(self, a):
		sky(a, ["#0a0720", "#120b30", "#1f1046", "#34185c", "#4d2168"], 0, 112)
		band = np.abs(Y - 74 + X * 0.55 + 5 * np.sin(X * 0.12))
		put(a, (band < 16) & (BAYER > 0.25 + band * 0.045) & (Y < 104), "#3f1c66")
		put(a, (band < 9) & (BAYER > 0.35 + band * 0.07) & (Y < 104), "#7a2c80")
		put(a, (band < 4) & (BAYER > 0.55 + band * 0.1) & (Y < 104), "#c24d8f")

	def ring(self, a, i, front):
		cx, cy, tilt = 41, 41, -0.32
		u = (X - cx) * np.cos(tilt) + (Y - cy) * np.sin(tilt)
		v = -(X - cx) * np.sin(tilt) + (Y - cy) * np.cos(tilt)
		d = np.hypot(u, v / 0.24)
		half = v >= 0 if front else v < 0
		ang = np.arctan2(v / 0.24, u) / TAU
		for lo, hi, col in ((26, 28, "#8f5a8a"), (28, 32, "#e8b088"), (32, 33.4, "#a86a86"), (33.4, 37, "#ffd9a8"), (38.2, 40.5, "#b5728c")):
			m = (d >= lo) & (d < hi) & half
			put(a, m, col)
			glit = m & ((np.floor(ang * 40 - i / N * 4 + lo) % 8) < 1)
			put(a, glit, mix(col, "#ffffff", 0.45))
		# shadow of the planet on the far part
		if not front:
			put(a, half & (d >= 26) & (d < 40.5) & (u > 2) & (u < 16) & (BAYER > 0.3), "#3a1c4e")

	def move(self, a, i, p):
		stars(a, 31, 110, 104, i, ("#ffffff", "#d9c4f5", "#8870b8"))
		q = (i - 26) / 14
		if 0 <= q <= 1:
			for k in range(12):
				if k < 14 * (1.1 - q):
					dot(a, 78 - q * 52 + k, 8 + q * 13 - k * 0.25, ("#ffffff", "#bff4ff", "#6fc3e8", "#4a6fb0")[min(k // 3, 3)])
		self.ring(a, i, False)
		ball = disc(41, 41, 21)
		light(a, 41, 41, 31, "#ff9a7a", 0.22, 4)
		self.ring(a, i, False)
		tilt = (Y - 41) - (X - 41) * -0.32
		bands = ("#ffcf8f", "#f7a86a", "#ffbf80", "#e87f5c", "#f59a68", "#ffc58a", "#d9685a", "#ee8a60", "#ffb878", "#c9565a", "#e07a5e")
		wob = np.round(tilt + 0.9 * np.sin(TAU * (X / 20 - p)))
		for k, col in enumerate(bands):
			put(a, ball & (np.floor((wob + 23) / 4.2) == k), col)
		put(a, disc(33 , 47, 4, 2) & ball, "#fff0c8")
		put(a, disc(33, 47, 2, 1) & ball, "#e87f5c")
		sh = np.hypot(X - 34, Y - 34)
		put(a, ball & (sh > 22 + BAYER * 3), "#8f3a5c")
		put(a, ball & (sh > 26 + BAYER * 3), "#4f2050")
		self.ring(a, i, True)
		t = TAU * p                                            # a little moon runs round it
		mx, my = 41 + 33 * np.cos(t) * 0.95 + 8 * np.sin(t) * 0.3, 41 - 33 * np.cos(t) * 0.55 + 7 * np.sin(t)
		m = disc(round(mx), round(my), 3)
		if np.sin(t) < 0:
			m &= ~ball
		put(a, m, "#bfe6e8")
		put(a, m & shift(m, 1, 1), "#7fa8c0")
		put(a, m & shift(m, 3, 2), "#46608c")
		# ground
		edge = 101 + 0.0052 * (X - 34) ** 2 + 0.8 * np.sin(X * 0.5)
		put(a, Y >= edge, "#8a7fb0")
		put(a, (Y >= edge) & (Y < edge + 1.2), "#ded4f2")
		put(a, Y >= edge + 9 + BAYER * 3, "#695f94")
		put(a, Y >= edge + 17 + BAYER * 3, "#4a4274")
		for x, y, w in ((14, 112, 7), (62, 111, 5), (40, 121, 9), (70, 122, 6), (6, 124, 4), (30, 110, 2), (52, 114, 2), (22, 120, 2)):
			m = disc(x, y, w, max(1, w * 0.36))
			put(a, m, "#4a4274")
			put(a, m & ~shift(m, 0, 1), "#2f2954")
			put(a, shift(m, 0, 1) & ~m, "#ded4f2")
		# lander
		put(a, line((9, 97), (5, 106)) | line((23, 97), (27, 106)) | line((13, 97), (12, 104)) | line((19, 97), (20, 104)), "#cfc6e6")
		put(a, box(3, 106, 5, 1) | box(25, 106, 5, 1), "#cfc6e6")
		put(a, box(8, 90, 17, 8), "#e0a040")
		put(a, box(8, 90, 17, 2), "#ffd980")
		put(a, box(20, 90, 5, 8), "#a0602f")
		put(a, poly((10, 89), (12, 80), (20, 80), (22, 89)), "#d8d2ea")
		put(a, poly((18, 89), (18, 80), (20, 80), (22, 89)), "#8f86b4")
		put(a, box(13, 82, 4, 4), "#2c4a86")
		put(a, box(13, 82, 4, 1), "#7fd0ff")
		put(a, line((16, 80), (16, 75)) | box(14, 75, 5, 1), "#cfc6e6")
		if i % 24 < 5:
			light(a, 16, 74, 5, "#ff4a5a", 0.6, 2)
			dot(a, 16, 74, "#ffb0b0")
		# flag and astronaut
		put(a, box(60, 86, 1, 19), "#ded4f2")
		for x in range(12):
			o = round(0.9 * np.sin(TAU * (x / 12 - 2 * p)) * min(1, x / 4))
			put(a, box(61 + x, 86 + o, 1, 8), "#ff5470" if x % 12 < 11 else "#c5304e")
			put(a, box(61 + x, 89 + o, 1, 2), "#ffe9d0")
		b = round(0.5 + 0.5 * np.sin(TAU * p))
		sprite(a, 41, 87 + b, "...wwwwww.... ..wwwwwwwl... ..wbbbbbbwl.. ..bbccbbbbl.. ..bcbbbbpbl.. ..bbbbbppbl.. ..wbbbbbbwl.. ...wwwwwwgg.. ..gwwwwwggpg. .wwwrwwwwgpg. ww.wwwwwggpg. wg.wwbbwwgg.. wg.wwwwwwg... ...wwwggwg... ...www.wwg... ...wwg.wwg...",
		       {"w": "#f7f3ff", "l": "#c5bce0", "g": "#9a90c0", "b": "#27305e", "c": "#aef0ff", "p": "#ff9a7a", "r": "#ff5470"})
		put(a, box(43, 103, 5, 2) | box(48, 103, 4, 2), "#9a90c0")
		put(a, box(42, 105, 12, 1), "#4a4274")


class Viaduct(Scene):
	"""A steam train crosses the valley at dusk."""
	DECK = 68

	def setup(self, a):
		sky(a, ["#22285c", "#3f3a78", "#74508e", "#b86a92", "#f08f86", "#ffc08a", "#ffe0a8"], 0, 74)
		cloud(a, [(6, 26, 6), (15, 22, 8), (26, 25, 6), (34, 28, 4)], 30, ("#d9809a", "#ffc2a2", "#9a5c90"))
		cloud(a, [(50, 40, 4), (58, 36, 7), (68, 38, 6), (78, 40, 5)], 43, ("#ef9a90", "#ffdcae", "#c06f8f"))
		cloud(a, [(48, 12, 3), (55, 10, 5), (63, 12, 4)], 15, ("#7a5492", "#b8709a", "#54427e"))
		mount(a, 18, 42, 100, 34, 36, ("#8a5a8f", "#6a477f", "#ffd0b4", "#b07a9a"), 3, 6)
		mount(a, 64, 48, 100, 34, 30, ("#8a5a8f", "#6a477f", "#ffd0b4", "#b07a9a"), 12, 5)
		r = np.random.RandomState(5)
		for x in range(-2, W + 4, 4):                          # woods on the far slope
			pine(a, x, 92 + r.randint(0, 3), r.randint(9, 15), "#4b3a6c" if x % 8 else "#56417a", w=2.6)
		put(a, Y >= 92, "#3f5a5c")
		for y in range(92, H):
			for x in range(W):
				if (x * 7 + y * 13 + (x // 3) * (y // 2)) % 11 < 2:
					a[y, x] = c("#547a62")
		# river
		for y in range(92, H):
			mid = 40 + 9 * np.sin((y - 92) * 0.11) - (y - 92) * 0.1
			w = 2 + (y - 92) * 0.36
			put(a, box(int(mid - w) - 1, y, int(2 * w) + 3, 1), "#2c3f4e")
			put(a, box(int(mid - w), y, int(2 * w) + 1, 1), "#e89a92" if y < 100 else "#b8759a" if y < 112 else "#7d5c96")
		for x, y in ((9, 98), (17, 101), (66, 99)):              # village
			put(a, box(x, y, 7, 5), "#e8c8a0")
			put(a, box(x + 5, y, 2, 5), "#a87a78")
			put(a, poly((x - 1, y), (x + 2, y - 4), (x + 5, y - 4), (x + 7, y)), "#a03e4a")
			put(a, box(x + 1, y + 1, 2, 2), "#ffe07a")
		# viaduct
		d = self.DECK
		stone, lit, dark = "#b89a92", "#e6c6a8", "#6f5872"
		body = (Y >= d) & (Y < 118)
		for k in range(-1, 5):
			x = k * 20 + 5
			body &= ~((np.abs(X - x - 7.5) < 7.6) & (Y > d + 14)) & ~(np.hypot(X - x - 7.5, Y - d - 14) < 7.6)
		foot = np.round(104 + 8 * np.abs(np.cos((X - 40) * 0.05)))
		body &= Y < foot + 6
		put(a, body, stone)
		for y in range(d + 3, 118):
			for x in range(W):
				if body[y, x]:
					if y % 4 == 0 or (x + (y // 4 % 2) * 3) % 6 == 0:
						a[y, x] = c("#9c7f86")
		put(a, body & ~shift(body, 1, 0), lit)
		put(a, body & ~shift(body, -1, 0), dark)
		put(a, body & ~shift(body, 0, -1) & (Y < d + 26), dark)
		put(a, box(0, d, W, 3), stone)
		put(a, box(0, d, W, 1), "#ffe0b8")
		put(a, box(0, d + 3, W, 1), dark)
		for x in range(-2, W, 4):
			put(a, box(x, d + 4, 2, 1), dark)
		self.front = []
		for x, b, h, w in ((3, 131, 34, 7), (14, 134, 24, 6), (77, 131, 40, 8), (66, 134, 26, 6)):
			self.front.append((x, b, h, w))

	def move(self, a, i, p):
		d = self.DECK
		for y in range(93, H, 2):                              # glitter on the river
			mid, w = 40 + 9 * np.sin((y - 92) * 0.11) - (y - 92) * 0.1, 2 + (y - 92) * 0.36
			for k in range(1 + (y > 104)):
				u = ((y * 7 + k * 5) % 10 / 10 + p) % 1
				put(a, box(int(mid - w + u * 2 * w), y, 2, 1), "#ffe0b8")
		x0 = -8 + 192 * p                                      # nose of the engine; the loop is 192 px long
		for off in (0, -192, 192):
			n = int(round(x0 + off))
			for k in range(26):                                # smoke hangs in the air behind the chimney
				age = k / 26
				x = n - 5 - k * 3.4
				y = d - 15 - 15 * age ** 0.7 + 1.5 * np.sin(k * 1.9)
				m = disc(round(x), round(y), 1.6 + 4.2 * age ** 0.6) & (BAYER > (age - 0.35) * 1.5)
				put(a, m, "#fff0dc" if age < 0.25 else "#f2cfc4" if age < 0.6 else "#cf9fb0")
				put(a, m & ~shift(m, 0, -2), "#c99aa8" if age < 0.6 else "#a87a9c")
			# engine
			put(a, box(n - 20, d - 10, 7, 9), "#23304c")
			put(a, box(n - 21, d - 12, 9, 2), "#c5304e")
			put(a, box(n - 18, d - 9, 4, 4), "#ffe07a")
			put(a, box(n - 13, d - 8, 12, 6), "#2f4468")
			put(a, box(n - 13, d - 8, 12, 1), "#6f90b8")
			put(a, box(n - 9, d - 8, 1, 6) | box(n - 4, d - 8, 1, 6), "#e9b04a")
			put(a, box(n - 5, d - 13, 3, 5), "#1a2238")
			put(a, box(n - 6, d - 14, 5, 1), "#e9b04a")
			put(a, box(n - 10, d - 10, 2, 2), "#e9b04a")
			put(a, box(n - 1, d - 7, 1, 4), "#ffe9a8")
			put(a, box(n - 20, d - 2, 21, 1), "#c5304e")
			for k, w in enumerate((n - 18, n - 13, n - 8, n - 3)):
				put(a, box(w - 1, d - 2, 3, 2), "#141a2c")
				dot(a, w + (i // 2 % 2), d - 1 - (i // 4 % 2), "#c9d2e6")
			light(a, n + 5, d - 5, 7, "#ffe9a8", 0.5, 3)
			for car in range(4):                               # carriages
				x = n - 40 - car * 19
				put(a, box(x + 17, d - 3, 2, 1), "#141a2c")
				put(a, box(x, d - 10, 17, 9), "#a8324a")
				put(a, box(x, d - 5, 17, 1), "#ffd9a0")
				put(a, box(x, d - 2, 17, 1), "#6d1f3c")
				put(a, box(x - 1, d - 11, 19, 1), "#e8d8c8")
				put(a, box(x, d - 12, 17, 1), "#8a7a92")
				for w in range(4):
					put(a, box(x + 1 + w * 4, d - 9, 3, 3), "#ffe07a" if (w + car) % 5 else "#5a3a5c")
					put(a, box(x + 1 + w * 4, d - 9, 3, 1), "#fff3c0" if (w + car) % 5 else "#5a3a5c")
				for w in (x + 3, x + 13):
					put(a, box(w - 1, d - 1, 3, 1), "#141a2c")
		put(a, box(0, d, W, 1), "#ffe0b8")
		for x, b, h, w in self.front:
			pine(a, x, b, h, "#1c2440", "#2f3c5c", w=w)


class Cabin(Scene):
	"""A log cabin in deep snow under the northern lights."""

	def setup(self, a):
		sky(a, ["#060a20", "#0a1433", "#102348", "#18365c", "#24506c"], 0, 88)

	def move(self, a, i, p):
		stars(a, 41, 90, 60, i, ("#ffffff", "#a9c9e8", "#5a7aa8"))
		# aurora: curtains whose lower edge folds, brighter below, violet on top
		for y0, amp, wl, tall, ph, cols in ((44, 6, 44, 30, 0.0, ("#1f8f7c", "#3fd69a", "#b6ffd0")), (28, 5, 32, 22, 2.1, ("#2b7f8f", "#45c8b0", "#a8f5dc"))):
			bot = y0 + amp * np.sin(TAU * (X / wl) + TAU * p + ph) + 2.5 * np.sin(TAU * X / 17 - TAU * p) - X * 0.12
			h = (bot - Y) / (tall * (0.75 + 0.25 * np.sin(X * 0.9 + 2 * np.sin(TAU * p + X * 0.1))))
			on = (h > 0) & (h < 1)
			put(a, on & (h > 0.55) & (BAYER > (h - 0.35) * 1.5), "#5a3a94")
			put(a, on & (h <= 0.75) & (BAYER > (h - 0.1) * 1.4), cols[0])
			put(a, on & (h <= 0.42) & (BAYER > h * 2.0), cols[1])
			put(a, on & (h <= 0.12), cols[2])
		mount(a, 16, 48, 92, 32, 30, ("#3f6a94", "#28486f", "#e0f4ff", "#86b0d4"), 7, 12)
		mount(a, 62, 42, 92, 34, 32, ("#3f6a94", "#28486f", "#e0f4ff", "#86b0d4"), 15, 15)
		r = np.random.RandomState(6)
		for x in range(-2, W + 4, 6):
			pine(a, x, 93, r.randint(14, 24), "#143450", "#1d4664", "#7fa9c8", w=4)
		put(a, Y >= 90 + np.round(1.6 * np.sin(X * 0.09)), "#a9c9e6")
		for x, b, h in ((3, 104, 40), (14, 98, 26), (75, 103, 46), (64, 97, 25)):
			pine(a, x, b, h, "#0f2a42", "#1b4460", "#e6f6ff", w=h * 0.24)
		# smoke
		for k in range(12):
			q = (k / 12 + p) % 1
			m = disc(round(50 + 9 * q + 2 * np.sin(q * 7)), round(72 - 34 * q), 1.2 + 3 * q) & (BAYER > q * 0.95)
			put(a, m, "#c3d6e8" if q < 0.4 else "#7f9cbc")
		# cabin
		put(a, box(47, 72, 6, 13), "#8a5148")
		put(a, box(47, 72, 2, 13), "#b8705c")
		put(a, box(46, 71, 8, 2), "#f4fbff")
		put(a, box(22, 88, 37, 19), "#7a4a34")
		for y in range(88, 107, 3):
			put(a, box(22, y, 37, 1), "#a86a44")
			put(a, box(22, y + 2, 37, 1), "#53302a")
		put(a, poly((22, 88), (32, 76), (42, 88)), "#8a5638")
		for y in range(79, 88, 3):
			put(a, poly((22, 88), (32, 76), (42, 88)) & (Y == y), "#53302a")
		put(a, poly((32, 74), (54, 74), (64, 89), (43, 89)), "#dcefff")
		put(a, poly((32, 74), (54, 74), (55, 76), (34, 76)), "#ffffff")
		put(a, box(43, 88, 22, 2) & poly((32, 74), (54, 74), (65, 90), (43, 90)), "#9cc0e0")
		put(a, line((19, 90), (32, 74), w=2) | line((32, 74), (44, 90), w=2), "#ffffff")
		put(a, line((21, 91), (32, 77)) | line((33, 78), (42, 90)), "#9cc0e0")
		for x in (45, 49, 53, 57, 61):                          # icicles
			put(a, box(x, 90, 1, 2 + x % 3), "#e6f6ff")
		glow = 0.5 + 0.05 * np.sin(TAU * 3 * p)
		for x, y, w, h in ((46, 93, 9, 8), (29, 81, 5, 5)):
			put(a, box(x - 1, y - 1, w + 2, h + 2), "#3a2226")
			put(a, box(x, y, w, h), "#ffc35a")
			put(a, box(x, y, w, h // 2), "#ffe59a")
			put(a, box(x + w // 2, y, 1, h) | box(x, y + h // 2, w, 1), "#3a2226")
		put(a, box(45, 101, 11, 1), "#ffffff")
		put(a, box(29, 94, 8, 13), "#3a2226")
		put(a, box(30, 95, 6, 12), "#b0463c")
		put(a, box(30, 95, 2, 12), "#d0604c")
		dot(a, 34, 101, "#ffe59a")
		put(a, disc(33, 98, 2) & ~disc(33, 98, 0.6), "#3f8a52")
		put(a, Y >= 107 + np.round(1.2 * np.sin(X * 0.13)), "#d3e8f8")
		put(a, Y >= 114 + np.round(2 * np.sin(X * 0.08 + 1)) + BAYER * 2, "#b3d2ec")
		put(a, Y >= 121 + np.round(2 * np.sin(X * 0.1 + 3)) + BAYER * 2, "#8fb6dc")
		light(a, 50, 108, 20, "#ffc35a", glow, 4, 7)
		light(a, 33, 109, 11, "#ffc35a", glow * 0.8, 3, 5)
		for k in range(9):                                     # path
			w = 3 + k * 0.7
			put(a, box(33 + round(3 * np.sin(k * 0.5)) - w, 109 + k * 2, 2 * w, 1), "#86abd2" if k % 2 else "#9cc0e0")
		# snowman
		for y, s in ((113, 5), (106, 4), (100, 3)):
			m = disc(68, y, s)
			put(a, m, "#ffffff")
			put(a, m & ~shift(m, -2, -1), "#a9c9e6")
		put(a, box(64, 97, 9, 1) | box(66, 92, 5, 5), "#1a2238")
		put(a, box(66, 95, 5, 1), "#d0405a")
		put(a, box(65, 102, 7, 1) | box(70, 103, 2, 4), "#d0405a")
		dot(a, 67, 99, "#1a2238")
		dot(a, 69, 99, "#1a2238")
		put(a, box(65, 100, 3, 1), "#ff8f2e")
		put(a, line((64, 105), (59, 101)) | line((72, 105), (76, 100)), "#5a3a34")
		r = np.random.RandomState(17)
		for k in range(64):                                    # snow, near flakes bigger and faster
			x0, y0, sp = r.randint(W), r.randint(H), 1 + (k % 4 == 0)
			y = (y0 + sp * 128 * p) % 128
			x = (x0 + 3 * np.sin(TAU * p + k)) % W
			dot(a, x, y, "#ffffff" if sp == 2 or k % 3 == 0 else "#a9c9e6")
			if sp == 2:
				put(a, box(int(round(x)), int(round(y)), 2, 2), "#ffffff")


class Wreck(Scene):
	"""A whale glides over a sunken ship."""

	def setup(self, a):
		sky(a, ["#8ff0e4", "#4fd0dc", "#2aa6cc", "#1b7cb4", "#155894", "#113c74", "#0d2856"], 0, 118)

	def move(self, a, i, p):
		for k, (x, w, sl) in enumerate(((8, 9, 0.35), (30, 13, 0.22), (56, 8, 0.10), (70, 12, 0.02))):   # shafts of light
			s = 3 * np.sin(TAU * p + k * 1.7)
			m = (X > x + s + Y * sl - Y * 0.03) & (X < x + s + w + Y * sl + Y * 0.05) & (BAYER > Y / 96)
			a[m] = np.round(a[m] + (c("#d8fff0").astype(float) - a[m]) * 0.26).astype(np.uint8)
		for y in range(0, 7, 2):                               # surface
			for x in range(W):
				if (x + 9 * np.sin(y + TAU * p) + y * 7) % 16 < 8 - y:
					a[y, x] = c("#e4fff6")
		# far reef
		for x0, h, w in ((4, 22, 9), (18, 14, 8), (60, 16, 9), (74, 26, 10)):
			put(a, disc(x0, 112, w, h), "#134a80")
		self.whale(a, 40 + 4 * np.sin(TAU * p), 40 + 2 * np.sin(TAU * p + 1.2), p)
		r = np.random.RandomState(3)
		for k in range(15):                                    # a school passes
			x = (r.randint(110) + 110 * p) % 110 - 15
			y = 69 + r.randint(-6, 7) + 1.5 * np.sin(TAU * p * 2 + k)
			t = (i // 3 + k) % 2
			put(a, box(int(x), int(y), 4, 2), "#ffc24a")
			put(a, box(int(x), int(y), 4, 1), "#ffe89a")
			dot(a, x - 1, y + t, "#ff8f3a")
			dot(a, x + 3, y, "#1a2440")
		put(a, Y >= 112 + np.round(1.8 * np.sin(X * 0.1 + 1)), "#d9b97a")
		put(a, Y >= 117 + np.round(1.8 * np.sin(X * 0.13)) + BAYER * 2, "#b08a62")
		put(a, Y >= 123 + BAYER * 3, "#7c5f5c")
		self.ship(a)
		self.reef(a, p)
		for k in range(16):                                    # bubbles
			x0, sp = (24, 31, 62, 12)[k % 4], r.randint(1, 3)
			q = (p * sp + r.rand()) % 1
			x, y = x0 + 2 * np.sin(q * 14 + k), 108 - q * 104
			if k % 3 == 0:
				m = disc(round(x), round(y), 1)
				put(a, m, "#a8f0f0")
				dot(a, round(x), round(y), "#2aa6cc")
				dot(a, round(x) - 1, round(y) - 1, "#ffffff")
			else:
				dot(a, x, y, "#d8fff8")

	def whale(self, a, x, y, p):
		u = X - x
		bend = 3.2 * np.sin(TAU * p * 2 - 0.6) * np.clip((-u - 6) / 22, 0, 1) ** 1.5
		v = Y - y - bend
		top = np.where(u > 0, 9.5 * np.sqrt(np.clip(1 - (u / 25) ** 2, 0, 1)), 9.5 * np.clip(1 - np.abs(u / 31) ** 1.7, 0, 1))
		low = np.where(u > 0, 9 * np.sqrt(np.clip(1 - (u / 25) ** 2, 0, 1)), 9 * np.clip(1 - np.abs(u / 28) ** 1.4, 0, 1))
		body = (v > -top) & (v < low) & (u > -30) & (u < 25)
		body |= (np.abs(v) < 1.6) & (u > -31) & (u < -20)
		put(a, body, "#24487c")
		put(a, body & ~shift(body, 0, 2), "#5a8fc0")
		put(a, body & (v < -top + 5) & (BAYER > 0.6), "#3d6ea4")
		belly = body & (v > 2.5 + np.where(u > 0, -0.06 * u, -0.18 * u))
		put(a, belly, "#b9d8e6")
		put(a, belly & (np.round(v) % 2 == 0) & (u > -4), "#7fa9c8")
		put(a, body & ~shift(body, 0, -1), "#16305c")
		tx, ty = x - 30, y + 3.2 * np.sin(TAU * p * 2 - 0.6)
		f = 4 * np.sin(TAU * p * 2 - 1.4)
		put(a, poly((tx + 3, ty - 1), (tx - 4, ty - 6 + f), (tx - 8, ty - 6 + f), (tx - 4, ty), (tx - 8, ty + 5 + f), (tx - 3, ty + 5 + f), (tx + 3, ty + 1)), "#24487c")
		put(a, line((tx + 3, ty - 1), (tx - 4, ty - 6 + f), (tx - 8, ty - 6 + f)), "#5a8fc0")
		g = 2.5 * np.sin(TAU * p + 2)
		put(a, poly((x + 7, y + 6), (x + 2, y + 14 + g), (x - 3, y + 16 + g), (x, y + 7)), "#1b3868")
		put(a, line((x + 7, y + 6), (x + 2, y + 14 + g)), "#5a8fc0")
		put(a, box(int(round(x)) + 15, int(round(y)) - 1, 2, 2), "#0b1530")
		dot(a, round(x) + 16, round(y) - 1, "#ffffff")
		put(a, line((x + 24, y + 2), (x + 18, y + 3), (x + 13, y + 2)), "#16305c")

	def ship(self, a):
		wood, lit, dark = "#6d4a44", "#a87558", "#3a2836"
		put(a, line((38, 100), (45, 72), w=2) | line((58, 98), (62, 82), w=2), dark)
		put(a, line((38, 100), (45, 72)), lit)
		put(a, line((38, 79), (51, 83)), lit)
		put(a, poly((40, 81), (49, 84), (46, 94), (42, 90), (39, 93)), "#8fb0b4")
		put(a, poly((40, 81), (43, 82), (41, 91), (39, 93)), "#c0d8d2")
		hull = poly((20, 92), (28, 99), (62, 95), (74, 86), (77, 87), (72, 106), (62, 117), (32, 118), (24, 108))
		put(a, hull, wood)
		for k in range(5):
			put(a, line((20 + k * 2, 96 + k * 5), (30 + k, 103 + k * 4), (62 - k, 100 + k * 4), (76 - k * 2, 90 + k * 5)) & hull, dark)
			put(a, line((20 + k * 2, 95 + k * 5), (30 + k, 102 + k * 4), (62 - k, 99 + k * 4), (76 - k * 2, 89 + k * 5)) & hull, lit)
		put(a, line((20, 92), (28, 99), (62, 95), (74, 86), (77, 87), w=2), "#c99468")
		put(a, line((14, 86), (21, 93), w=2), lit)
		hole = poly((36, 106), (40, 103), (45, 105), (49, 103), (51, 108), (48, 113), (43, 111), (38, 113))
		put(a, hole, "#120c20")
		for x, y in ((56, 105), (64, 102)):
			put(a, disc(x, y, 2), "#c99468")
			put(a, disc(x, y, 1), "#120c20")
		put(a, (BAYER > 0.8) & hull & ~hole & (Y > 104), "#4f8a5c")
		# chest
		put(a, box(5, 112, 13, 8), "#8a4a2c")
		put(a, box(5, 112, 13, 1) | box(5, 116, 13, 1) | box(5, 112, 1, 8) | box(17, 112, 1, 8), "#e9b04a")
		put(a, poly((4, 110), (6, 104), (16, 104), (19, 110)), "#6a3626")
		put(a, line((4, 110), (6, 104), (16, 104), (19, 110)), "#e9b04a")
		for x in range(6, 17):
			put(a, box(x, 111 - (x * 5 % 3 > 0), 1, 2), "#ffe07a" if x % 2 else "#ffb83a")
		dot(a, 9, 110, "#ff5470")
		dot(a, 14, 110, "#7fffd4")

	def reef(self, a, p):
		light(a, 11, 108, 8, "#ffe07a", 0.3 + 0.1 * np.sin(TAU * 2 * p), 3)
		for x, h, col, hi in ((1, 26, "#1f7a5c", "#4fb87a"), (4, 18, "#17644f", "#3a9a6c"), (22, 15, "#1f7a5c", "#4fb87a"), (55, 14, "#17644f", "#3a9a6c"), (75, 30, "#1f7a5c", "#4fb87a"), (79, 22, "#17644f", "#3a9a6c"), (71, 17, "#17644f", "#3a9a6c")):
			for q in range(h):
				xx = x + round(2.2 * (q / h) * np.sin(TAU * p + q * 0.28 + x))
				put(a, box(xx, 123 - q, 2, 1), col)
				if q % 4 < 2:
					dot(a, xx + (2 if q % 8 < 4 else -1), 123 - q, hi)
				if q % 3 == 0:
					dot(a, xx, 123 - q, hi)
		for x, y, n, col, hi in ((28, 125, 9, "#e2476c", "#ff9fb0"), (64, 125, 11, "#ff7a3d", "#ffc58a"), (47, 127, 7, "#b04fc0", "#eeb0f8")):
			for dx, up, fork in ((0, 1.0, 0), (-3, 0.75, 1), (3, 0.8, 1), (-6, 0.45, 1), (6, 0.5, 1)):   # arms bend outwards, then up
				top = y - round(n * up)
				put(a, line((x, y), (x + dx, y - round(n * up * 0.35)), (x + dx, top), w=2), col)
				put(a, box(x + dx, top, 1 + (dx == 0), 2), hi)
				if up > 0.7:
					side = 2 if dx >= 0 else -2
					put(a, box(x + dx + side, top + 2, 1, 2) | box(x + dx + side // 2, top + 4, 1, 1), hi if fork else col)


ART = {"alley": Alley, "lake": Lake, "campfire": Campfire, "pagoda": Pagoda, "lighthouse": Lighthouse,
       "falls": Falls, "ringworld": Ringworld, "viaduct": Viaduct, "cabin": Cabin, "wreck": Wreck}
_cache = {}


def frame(name, i):
	if name not in _cache:
		_cache[name] = ART[name]()
	return _cache[name].frame(i)
