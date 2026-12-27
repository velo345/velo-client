"""Memes everybody knows, as simple animated pixel art on the 80 x 128 grid of pixels.py."""
import numpy as np

from pixels import H, TAU, W, X, Y, Scene, box, disc, dot, poly, put, shift

FONT = {
	"A": ".###. #...# #...# ##### #...# #...# #...#", "D": "####. #...# #...# #...# #...# #...# ####.",
	"E": "##### #.... #.... ####. #.... #.... #####", "F": "##### #.... #.... ####. #.... #.... #....",
	"H": "#...# #...# #...# ##### #...# #...# #...#", "I": "### .#. .#. .#. .#. .#. ###",
	"K": "#...# #..#. #.#.. ##... #.#.. #..#. #...#", "L": "#.... #.... #.... #.... #.... #.... #####",
	"N": "#...# ##..# ##..# #.#.# #..## #..## #...#", "O": ".###. #...# #...# #...# #...# #...# .###.",
	"S": ".#### #.... #.... .###. ....# ....# ####.", "T": "##### ..#.. ..#.. ..#.. ..#.. ..#.. ..#..",
	"W": "#...# #...# #...# #.#.# #.#.# ##.## #...#", ".": ". . . . . . #", " ": "... ... ... ... ... ... ..."}


DOLLAR = "..#.. .#### #.#.. .###. ..#.# ####. ..#.."


def glyph(a, rows, x, y, colour, k=1):
	for j, row in enumerate(rows.split()):
		for i, ch in enumerate(row):
			if ch == "#":
				put(a, box(x + i * k, y + j * k, k, k), colour)


def text(a, s, cx, y, colour, k=1, shade=None):
	"""Block letters, k grid pixels per dot, centred on cx."""
	rows = [FONT[ch].split() for ch in s]
	x = round(cx - (sum(len(r[0]) + 1 for r in rows) - 1) * k / 2)
	for r in rows:
		for d, col in ((k, shade), (0, colour)):
			if col:
				for j, row in enumerate(r):
					for i, ch in enumerate(row):
						if ch == "#":
							put(a, box(x + i * k + (d + 1) // 2, y + j * k + d, k, k), col)
		x += (len(r[0]) + 1) * k


def ease(t):
	t = min(max(t, 0), 1)
	return t * t * (3 - 2 * t)


def outline(a, m, colour):
	put(a, (shift(m, 1, 0) | shift(m, -1, 0) | shift(m, 0, 1) | shift(m, 0, -1)) & ~m, colour)


class Money(Scene):
	"""Make it rain: notes get thrown at you and pile up at the bottom."""
	OUT = "#0a2418"
	# lane, start height, falls per loop, half length, lean, turns, phase
	BACK = ((12, 10, 1, 8, 0.4, 1, 0.1), (66, 34, 1, 8, -0.5, 1, 0.5), (36, 62, 1, 8, 0.3, 2, 0.3), (72, 96, 1, 8, 0.2, 1, 0.8), (8, 122, 1, 8, -0.3, 1, 0.6), (44, 134, 1, 8, 0.5, 1, 0.0))
	FRONT = ((21, 6, 1, 15, -0.35, 1, 0.0), (58, 38, 1, 15, 0.4, 1, 0.35), (18, 76, 1, 15, 0.3, 1, 0.6), (60, 112, 1, 15, -0.3, 1, 0.85), (40, 58, 1, 15, -0.15, 1, 0.2), (39, 133, 1, 15, 0.2, 1, 0.7))
	PILE = ((8, 121, 0.3), (72, 120, -0.35), (39, 118, 0.1), (22, 122, -0.2), (57, 123, 0.2), (4, 128, -0.1), (40, 127, -0.12), (76, 129, 0.15))

	def setup(self, a):
		put(a, Y >= 0, "#12503a")

	def note(self, a, x, y, l, lean, flat, cols, out=None):
		"""A note centred on (x, y), half length l. flat: 1 seen from the front, 0 on edge."""
		x, y = round(x), round(y)
		u, v = (X - x) * np.cos(lean) + (Y - y) * np.sin(lean), (Y - y) * np.cos(lean) - (X - x) * np.sin(lean)
		h = max(l * 0.52 * flat, 1.1)
		v = v + (1 - flat) * 2.5 * np.cos(u / l * 2.2)          # it bends while it turns
		m = (np.abs(u) < l) & (np.abs(v) < h)
		if out:
			outline(a, m, out)
		put(a, m, cols[0])
		if l > 10 and h > 5:
			put(a, (np.abs(u) < l - 1.5) & (np.abs(v) < h - 1.5), cols[1])
			put(a, (np.abs(u) < l - 2.6) & (np.abs(v) < h - 2.6), cols[0])
		if h > 2.5:
			put(a, m & (u * u + (v * l * 0.52 / h) ** 2 < (l * 0.36) ** 2), cols[2])
		if l > 10 and flat > 0.8:
			glyph(a, DOLLAR, x - 2, y - 3, "#f0ffe0")

	def move(self, a, i, p):
		for lanes, cols, out in ((self.BACK, ("#24805a", "#24805a", "#1a6446"), None), (self.FRONT, ("#a8e890", "#58b868", "#2c8c4c"), self.OUT)):
			for x, y, n, l, lean, turns, ph in lanes:
				q = TAU * (turns * p + ph)
				self.note(a, x + 3 * np.sin(q), (y + 152 * n * p) % 152 - 14, l, lean + 0.25 * np.sin(q), abs(np.cos(q)) ** 0.6, cols, out)
		for x, y, lean in self.PILE:
			self.note(a, x, y, 15, lean, 1, ("#a8e890", "#58b868", "#2c8c4c"), self.OUT)


class Nyan(Scene):
	"""The cat with the toast body, rainbow behind."""
	HEAD = """..##........##.. .#gg#......#gg#. .#ggg#....#ggg#. .#gggg####gggg#. .#gggggggggggg#. #gggggggggggggg# #gggw#gggggw#gg#
	#ggg##ggg#g##gg# #gppgggggggggpp# #gppg#gg#gg#gpp# .#ggg#######gg#. ..#gggggggggg#.. ...##########..."""
	TAILS = ("##..... #g##... .#gg### ..##ggg ....###", "....... ..##### ###gggg #gg#### ###....", "....... ....### ..##ggg ##gg### #g##... ##.....")
	PAL = {"#": "#141420", "g": "#a0a0a8", "w": "#ffffff", "p": "#ff9c9c"}

	def setup(self, a):
		put(a, Y >= 0, "#0c3468")

	def big(self, a, x, y, rows):
		"""A sprite with doubled dots."""
		for j, r in enumerate(rows.split()):
			for q, ch in enumerate(r):
				if ch in self.PAL:
					put(a, box(x + q * 2, y + j * 2, 2, 2), self.PAL[ch])

	def move(self, a, i, p):
		for k in range(16):                                     # stars fly past and burst, two to a row
			row = k // 2
			x = round((row * 37 + k % 2 * 48 - 96 * p * (1 + row % 2)) % 96 - 8)
			y, f = 6 + row * 16, (i // 4 + k * 5 // 2) % 6
			if f in (0, 5):
				put(a, box(x, y, 2, 2), "#ffffff")
			elif f in (1, 4):
				put(a, box(x - 2, y, 2, 2) | box(x + 2, y, 2, 2) | box(x, y - 2, 2, 2) | box(x, y + 2, 2, 2), "#ffffff")
			else:
				put(a, box(x - 6, y, 4, 2) | box(x + 4, y, 4, 2) | box(x, y - 6, 2, 4) | box(x, y + 4, 2, 4), "#ffffff")
		step = i // 4 % 2                                       # the whole cat bobs with the rainbow
		up = (0, 2, 2, 0)[i // 2 % 4]
		x0, y0 = 15, 46
		for k, col in enumerate(("#ff2c2c", "#ff9c1c", "#fff02c", "#3cf02c", "#1ca4ff", "#7c48ff")):
			for seg in range(3):
				put(a, box(-4 + seg * 12, y0 + 2 + k * 5 + (2 if (seg + step) % 2 else 0), 12, 5) & (X < x0 + 4), col)
		self.big(a, x0 - 11, y0 + 14 + up, self.TAILS[(0, 1, 2, 1)[i // 3 % 4]])
		for k, fx in enumerate((2, 12, 28, 38)):                # feet
			dx = (0, 2, 4, 2)[(i // 2 + k % 2) % 4]
			put(a, box(x0 + fx + dx - 4, y0 + 32, 10, 10), "#141420")
			put(a, box(x0 + fx + dx - 2, y0 + 34, 6, 6), "#a0a0a8")
		y = y0 + up // 2
		put(a, box(x0 + 2, y, 40, 36) | box(x0, y + 2, 44, 32), "#141420")
		put(a, box(x0 + 2, y + 2, 40, 32), "#fccc98")
		put(a, box(x0 + 6, y + 4, 32, 28) | box(x0 + 4, y + 8, 36, 20), "#ff98fc")
		for fx, fy in ((10, 8), (20, 6), (30, 8), (8, 16), (16, 14), (12, 24), (20, 20), (34, 12), (10, 28), (22, 28)):
			put(a, box(x0 + fx, y + fy, 2, 2), "#ff3498")
		self.big(a, x0 + 24, y0 + 10 + up, self.HEAD)


class Stonks(Scene):
	"""The orange arrow only knows one way."""
	WAY = ((-4, 98), (10, 84), (19, 91), (32, 66), (41, 74), (54, 47), (60, 53), (67, 31))

	def setup(self, a):
		put(a, Y >= 0, "#14306c")

	def move(self, a, i, p):
		grow = ease(p / 0.55) * (1 - ease((p - 0.86) / 0.14))
		for k, h in enumerate((14, 24, 20, 38, 52)):               # bars grow with it
			h = round(h * min(1, grow * 5 / (k + 1)))
			if h:
				put(a, box(4 + k * 15, 100 - h, 11, h), "#2c5cac")
				put(a, box(4 + k * 15, 100 - h, 11, 1), "#4c84d8")
		put(a, box(2, 100, 76, 1), "#4c84d8")
		pts = np.array(self.WAY, float)
		leg = np.hypot(*np.diff(pts, axis=0).T)
		t = p / 0.55
		out = ease((p - 0.86) / 0.14)                             # leaves over the top corner
		go = (t if t < 1 else 1) * leg.sum()
		path, left = [pts[0]], go
		for q, (s, e) in zip(leg, zip(pts, pts[1:])):
			if left <= 0:
				break
			path.append(s + (e - s) * min(1, left / q))
			left -= q
		bob = 1.5 * np.sin(TAU * 4 * p) if t >= 1 else 0
		path = np.array(path) + np.array([out * 95, -out * 130 + bob])
		if len(path) > 1:
			d = path[-1] - path[-2]
			d /= max(np.hypot(*d), 0.01)
			n = np.array([-d[1], d[0]])
			tip = path[-1]
			m = np.zeros((H, W), bool)
			for s, e in zip(path, path[1:]):
				v = e - s
				L = max(float(v @ v), 0.01)
				h = (((X - s[0]) * v[0] + (Y - s[1]) * v[1]) / L).clip(0, 1)
				m |= (X - s[0] - h * v[0]) ** 2 + (Y - s[1] - h * v[1]) ** 2 < 12
			m |= poly(*[tuple(q) for q in (tip + d * 13, tip + n * 10 - d * 1, tip - n * 10 - d * 1)])
			put(a, shift(m, 2, 3), "#081230")
			outline(a, m, "#5c1c0c")
			put(a, m, "#ff7a1c")
			put(a, m & ~shift(m, 1, 2), "#ffbc54")
			put(a, m & ~shift(m, -1, -2), "#d84c10")
		jump = [0, 0, 1, 2, 2, 1][i % 6] if 0.55 < p < 0.86 else 0
		for d, col in ((2, "#081230"), (0, "#ffffff")):          # twice, one dot apart: bold
			text(a, "STONKS", 40 + d / 2, 107 - jump + d, col, 2)
			text(a, "STONKS", 39 + d / 2, 107 - jump + d, col, 2)


class Deal(Scene):
	"""The shiba gets its pixel shades."""
	SHADES = """########################## .##ww#ww####..##ww#ww####. .###ww#ww###..###ww#ww###. ..###ww#ww#....###ww#ww#.. ...#######......#######..."""

	def setup(self, a):
		self.ray = np.arctan2(Y - 66, X - 39.5)
		o, d, cr, wh, out = "#eca048", "#b86c2c", "#fcdca4", "#fffaf0", "#442010"
		self.dog = b = np.zeros_like(a)
		both = lambda *q: poly(*q) | poly(*[(79 - x, y) for x, y in q])
		body = poly((10, 129), (11, 102), (16, 91), (26, 82), (53, 82), (63, 91), (68, 102), (69, 129))
		ears = both((18, 58), (19, 34), (22, 32), (35, 46))
		head = disc(39.5, 62, 20) | disc(32, 71, 14) | disc(47, 71, 14)
		for m in (body, ears, head):
			outline(b, m, out)
			put(b, m, o)
			if m is body:
				put(b, disc(39.5, 94, 14) | box(26, 95, 28, 34), wh)
			if m is ears:
				put(b, both((22, 52), (22, 39), (30, 46)), d)
		put(b, head & (disc(27, 74, 10) | disc(52, 74, 10) | disc(39.5, 78, 12)), cr)
		put(b, disc(39.5, 76, 8), wh)
		for x in (30, 49):
			put(b, disc(x, 52, 2.2), cr)
			put(b, box(x - 2, 57, 4, 5), "#24140c")
			put(b, box(x, 58, 1, 1), "#ffffff")
		put(b, box(36, 70, 8, 3) | box(37, 73, 6, 1) | box(38, 74, 4, 1), "#24140c")
		put(b, box(39, 75, 2, 3) | box(35, 78, 10, 1) | box(34, 77, 1, 1) | box(45, 77, 1, 1), out)
		self.has = b.any(-1)

	def move(self, a, i, p):
		put(a, Y >= 0, "#38b0c8")
		put(a, np.sin(self.ray * 10 + TAU * p) > 0, "#48bcd2")
		a[self.has] = self.dog[self.has]
		for k in range(11):                                     # gold chain
			q = (k - 5) / 5
			x, y = round(39.5 + q * 18), round(101 - 11 * q * q)
			put(a, box(x - 2, y - 2, 5, 5), "#7c440c")
			put(a, box(x - 1, y - 1, 3, 3), "#ffcc40")
			if (k + i // 3) % 8 == 0:
				put(a, box(x - 1, y - 1, 1, 1), "#ffffff")
		put(a, disc(39.5, 109, 8), "#7c440c")
		put(a, disc(39.5, 109, 7), "#ffcc40")
		glyph(a, DOLLAR, 37, 106, "#7c440c")
		if p < 0.42:                                            # down they come, a small bounce, later up again
			y = -12 + 68 * p / 0.42
		elif p < 0.5:
			y = 56 - 3 * np.sin(np.pi * (p - 0.42) / 0.08)
		else:
			y = 56 - 70 * ease((p - 0.88) / 0.12)
		y = round(y)
		for j, row in enumerate(self.SHADES.split()):
			for q, ch in enumerate(row):
				if ch != ".":
					put(a, box(14 + q * 2, y + j * 2, 2, 2), "#0c0c14" if ch == "#" else "#f4f8ff")
		if 0.5 <= p < 0.88:
			text(a, "DEAL", 40, 5, "#ffffff", 1, "#14505c")
			text(a, "WITH IT", 40, 15, "#ffffff", 1, "#14505c")
			if 0.54 < p < 0.68:
				d = 5 if 0.57 < p < 0.65 else 2
				put(a, box(62 - d, 57, 2 * d + 1, 1) | box(62, 57 - d, 1, 2 * d + 1), "#ffffff")


class Fine(Scene):
	"""A dog in a hat, a mug of coffee and a lot of fire."""

	def setup(self, a):
		put(a, Y >= 0, "#5c1a1c")

	def fire(self, a, p, base, tongues, cols):
		"""tongues: x, height, half width, phase."""
		for lay, col in enumerate(cols):
			m = Y >= base
			for x, h, w, ph in tongues:
				t = h * (1 + 0.14 * np.sin(TAU * (2 * p + ph))) * (1 - 0.27 * lay)
				q = ((base - Y) / t).clip(0, 1)
				mid = x + 3 * q * np.sin(TAU * (2 * p + ph - q * 0.5))
				m |= (Y <= base) & (np.abs(X - mid) < w * (1 - 0.2 * lay) * (1 - q) ** 0.8)
			put(a, m, col)

	def move(self, a, i, p):
		self.fire(a, p, 128, ((2, 84, 13, 0), (20, 62, 12, 0.4), (40, 50, 12, 0.7), (60, 66, 12, 0.2), (78, 88, 13, 0.6)), ("#d83420", "#ff7c1c", "#ffc040"))
		out, fur, shade = "#2c1014", "#ffc848", "#e09c2c"

		def part(m, col):
			outline(a, m, out)
			put(a, m, col)
		b = round(0.7 * np.sin(TAU * p))
		part(box(24, 82, 26, 18) | box(26, 78, 22, 4), fur)                                        # body
		put(a, box(24, 84, 4, 16), shade)
		y = 64 + b
		part(disc(37, y, 13) | box(38, y, 16, 10) | disc(53, y + 4.5, 5.4), fur)                   # head and snout
		part(disc(57, y + 1, 3), "#2c1014")
		put(a, box(56, y - 1, 1, 1), "#ffffff")
		part(box(23, y - 5, 7, 16) | box(24, y - 7, 5, 20), "#a05824")                            # ear
		put(a, box(43, y + 8, 11, 1) | box(42, y + 7, 1, 1), out)
		for x in (38, 47):
			if i in (20, 21, 22, 40, 41):
				put(a, box(x - 3, y - 4, 6, 1), out)
			else:
				part(disc(x, y - 4, 3.8), "#ffffff")
				put(a, box(x, y - 5, 2, 3), out)
		part(box(30, y - 21, 15, 9), "#5c4c74")                                                   # hat
		put(a, box(30, y - 15, 15, 2), "#e83c3c")
		part(box(26, y - 12, 23, 3), "#5c4c74")
		part(box(59, 88, 11, 11) | box(70, 90, 3, 6), "#ffffff")                                  # mug
		put(a, box(70, 92, 1, 2), out)
		put(a, box(67, 88, 3, 11), "#c8ccdc")
		for k in range(2):                                                                        # steam
			for q in range(8):
				dot(a, 62 + k * 4 + np.round(np.sin(TAU * (p * 2 + q / 8))), 85 - q, "#ffffff")
		part(box(38, 93, 20, 6), fur)                                                             # arm
		put(a, box(38, 98, 20, 1), shade)
		part(box(4, 100, 72, 5), "#b0683c")                                                       # table
		put(a, box(4, 100, 72, 1), "#d88c54")
		part(box(10, 106, 5, 24) | box(65, 106, 5, 24), "#8c4c2c")
		self.fire(a, p, 130, ((6, 24, 9, 0.3), (24, 18, 9, 0.8), (42, 24, 9, 0.1), (58, 17, 9, 0.5), (75, 25, 9, 0.9)), ("#ff7c1c", "#ffc040"))
		say = box(13, 5, 54, 24) | box(15, 3, 50, 28)
		say |= poly((50, 30), (58, 30), (51, 38))
		part(say, "#ffffff")
		text(a, "THIS IS", 40, 7, out)
		text(a, "FINE.", 40, 18, out)


ART = {"money": Money, "nyan": Nyan, "stonks": Stonks, "deal": Deal, "fine": Fine}
_READY = {}


def frame(name, i):
	if name not in _READY:
		_READY[name] = ART[name]()
	return _READY[name].frame(i)
