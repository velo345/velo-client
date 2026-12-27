"""Memes everybody knows. Nyan Cat stays pixel art; the others are flat shapes with black outlines like the motifs of ink.py,
drawn straight on a skia canvas in cape units (10 x 16)."""
import numpy as np
import skia
from PIL import Image

import prep
from pixels import TAU, X, Y, Scene, box, put

FONT = str(prep.ROOT / "design/launcher-redesign/fonts/ArchivoSemiExpanded-ExtraBold.ttf")
N, S = 48, 96                      # frames, canvas pixels per cape unit
BLACK, WHITE, LINE = "#000000", "#f8f7f5", "#0a0a0a"


def tint(c):
	return skia.Color(*(int(c[k:k + 2], 16) for k in (1, 3, 5)))


def ease(t):
	t = min(max(t, 0), 1)
	return t * t * (3 - 2 * t)


def poly(*pts):
	p = skia.Path()
	p.addPoly([skia.Point(float(x), float(y)) for x, y in pts], True)
	return p


def smooth(*pts, closed=True):
	"""A soft curve through the points."""
	q, p, n = np.array(pts, float), skia.Path(), len(pts)
	at = (lambda k: q[k % n]) if closed else (lambda k: q[min(max(k, 0), n - 1)])
	p.moveTo(*map(float, q[0]))
	for k in range(n if closed else n - 1):
		a, b, c, d = at(k - 1), at(k), at(k + 1), at(k + 2)
		p.cubicTo(*map(float, (*(b + (c - a) / 6), *(c - (d - b) / 6), *c)))
	if closed:
		p.close()
	return p


def oval(x, y, rx, ry=None):
	p, ry = skia.Path(), ry or rx
	p.addOval(skia.Rect(x - rx, y - ry, x + rx, y + ry))
	return p


def slab(x, y, w, h, r=0.0):
	p = skia.Path()
	p.addRoundRect(skia.Rect(x, y, x + w, y + h), r, r)
	return p


def join(*paths):
	p = paths[0]
	for q in paths[1:]:
		p = skia.Op(p, q, skia.PathOp.kUnion_PathOp)
	return p


class Toon:
	CLOTH = BLACK

	def frame(self, i):
		if not hasattr(self, "s"):
			self.s = skia.Surface(10 * S, 16 * S)
		self.k = k = self.s.getCanvas()
		k.clear(tint(self.CLOTH))
		k.save()
		k.scale(S, S)
		self.draw(i, i / N)
		k.restore()
		a = self.s.makeImageSnapshot().toarray(colorType=skia.kRGBA_8888_ColorType)[..., :3]
		return Image.fromarray(a).resize((320, 512), Image.BOX)

	def fill(self, p, col):
		self.k.drawPath(p, skia.Paint(AntiAlias=True, Color=tint(col)))

	def line(self, p, col=LINE, w=0.1):
		self.k.drawPath(p, skia.Paint(AntiAlias=True, Color=tint(col), Style=skia.Paint.kStroke_Style, StrokeWidth=w,
		                              StrokeCap=skia.Paint.kRound_Cap, StrokeJoin=skia.Paint.kRound_Join))

	def part(self, p, col, *tones, w=0.2):
		"""A flat shape with a black outline; tones: (path, colour) cut to the shape."""
		self.line(p, w=w)
		self.fill(p, col)
		self.k.save()
		self.k.clipPath(p, True)
		for q, c in tones:
			self.fill(q, c)
		self.k.restore()

	def text(self, s, x, y, size, col):
		"""Centred on x, standing on y."""
		f = skia.Font(skia.Typeface.MakeFromFile(FONT), size * 100)
		self.k.save()
		self.k.translate(x, y)
		self.k.scale(0.01, 0.01)
		self.k.drawString(s, -f.measureText(s) / 2, 0, f, skia.Paint(AntiAlias=True, Color=tint(col)))
		self.k.restore()


class Money(Toon):
	"""Make it rain: notes tumble down, small dark ones behind."""
	# x, lean, turn phase
	BACK = ((1.4, -35, 0.1), (8.4, 28, 0.45), (4.6, 50, 0.7), (9.0, -20, 0.2), (0.9, 40, 0.85), (6.4, -50, 0.55))
	FRONT = ((2.7, -18, 0.0), (7.3, 22, 0.3), (3.4, 26, 0.55), (7.4, -24, 0.8), (2.6, 12, 0.35), (6.8, -12, 0.1))

	def note(self, x, y, lean, turn, k, cols):
		"""A note centred on (x, y). turn: 1 seen from the front, 0 on edge."""
		paper, ink, sign = cols
		c = self.k
		c.save()
		c.translate(x, y)
		c.rotate(lean)
		c.scale(k, k * (0.16 + 0.84 * abs(turn)))
		self.part(slab(-2.3, -1.1, 4.6, 2.2, 0.12), paper, w=0.17)
		self.line(slab(-2.08, -0.88, 4.16, 1.76, 0.1), ink, 0.08)
		self.fill(oval(0, 0, 0.8, 0.7), ink)
		for q in (-1.55, 1.55):
			self.fill(oval(q, 0, 0.2), ink)
		self.text("$", 0, 0.41, 1.15, sign)
		c.restore()

	def draw(self, i, p):
		for lane, start, k, front, back in (
				(self.BACK, 0.08, 0.42, ("#2f7d4a", "#1f5a34", "#5cae76"), ("#276a3e", "#1a4c2c", "#4c9664")),
				(self.FRONT, 0, 0.84, ("#8ed67c", "#2f8f4a", "#d8f8c8"), ("#6cc066", "#27793e", "#c0ecb0"))):
			for q, (x, lean, ph) in enumerate(lane):
				a = TAU * (p + ph)
				turn = np.cos(a)
				self.note(x + 0.45 * np.sin(a), (q / 6 + start + p) % 1 * 20 - 2, lean + 14 * np.sin(a), turn, k, front if turn > 0 else back)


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


class Stonks(Toon):
	"""The arrow only knows one way."""
	CLOTH = WHITE
	WAY = ((0.9, 9.6), (2.4, 8.0), (3.6, 8.9), (5.3, 6.3), (6.3, 7.1), (8.0, 4.4))

	def draw(self, i, p):
		for q, h in enumerate((1.5, 2.3, 2.0, 3.5, 4.8)):        # the bars shoot up one after another
			g = (p - q * 0.05) / 0.22
			grow = ease(g) + 0.12 * np.sin(np.pi * min(max(g - 0.8, 0), 1)) if g > 0 else 0
			h *= grow * (1 - ease((p - 0.86) / 0.13))
			if h > 0.03:
				x, col, dark = 1.15 + q * 1.62, *(("#ff4d5a", "#d42c3e") if q == 2 else ("#35c46a", "#1f9c50"))
				self.part(slab(x, 11.6 - h, 1.2, h, min(0.12, h / 2)), col, (slab(x + 0.85, 0, 1, 16), dark))
		self.line(smooth((0.8, 11.62), (9.2, 11.62), closed=False), LINE, 0.16)
		pts = np.array(self.WAY)
		leg = np.hypot(*np.diff(pts, axis=0).T)
		left, path = ease((p - 0.08) / 0.42) * leg.sum(), [pts[0]]
		for q, s, e in zip(leg, pts, pts[1:]):
			if left <= 0.001:
				break
			path.append(s + (e - s) * min(1, left / q))
			left -= q
		out = max((p - 0.84) / 0.16, 0) ** 2                       # leaves over the top corner
		bob = 0.14 * np.sin(TAU * 5 * p) if 0.5 < p < 0.84 else 0
		path = np.array(path) + np.array([out * 9 + bob * 0.6, -out * 14 - bob])
		if len(path) > 1:
			d = path[-1] - path[-2]
			d /= np.hypot(*d)
			n, tip = np.array([-d[1], d[0]]), path[-1]
			way = skia.Path()
			way.addPoly([skia.Point(*map(float, q)) for q in path], False)
			body = skia.Path()
			skia.Paint(Style=skia.Paint.kStroke_Style, StrokeWidth=0.72, StrokeJoin=skia.Paint.kMiter_Join).getFillPath(way, body)
			arrow = join(body, poly(tip + d * 1.55, tip + n * 1.15 - d * 0.1, tip - n * 1.15 - d * 0.1))
			low = skia.Path(arrow)
			low.offset(-0.2, -0.24)
			self.part(arrow, "#e2540e", (low, "#ff8a1f"), w=0.24)
		self.text("STONKS", 5, 13.75 - (0.1 * abs(np.sin(TAU * 2.5 * p)) if 0.5 < p < 0.84 else 0), 1.72, LINE)


class Deal(Toon):
	"""The shiba gets the shades."""
	CLOTH = WHITE
	SHADES = ("################################", ".#ww##ww#######..##ww##ww#######", ".##ww##ww#####....##ww##ww#####.", "..##ww##ww###......##ww##ww###..", "...#########........#########...")

	def draw(self, i, p):
		fur, dark, cream, milk = "#f0a848", "#d48830", "#ffe4b4", "#fffaf0"
		flip = lambda pts: [(10 - x, y) for x, y in pts]
		chest = smooth((2.5, 12.9), (2.9, 11.3), (3.9, 10.2), (6.1, 10.2), (7.1, 11.3), (7.5, 12.9), (6.4, 13.6), (5, 13.8), (3.6, 13.6))
		self.part(chest, fur, (smooth((3.7, 14.2), (3.6, 11.8), (4.3, 10.2), (5.7, 10.2), (6.4, 11.8), (6.3, 14.2)), milk))
		ear, inner = ((1.95, 7.0), (1.75, 4.35), (2.15, 3.95), (4.2, 5.3), (3.9, 7.2)), ((2.4, 6.5), (2.25, 4.85), (2.45, 4.75), (3.6, 5.6), (3.3, 6.6))
		for f in (list, flip):
			self.part(smooth(*f(ear)), fur, (smooth(*f(inner)), "#8a4a24"))
		head = smooth((5, 4.75), (6.7, 5.1), (7.9, 6.2), (8.35, 7.7), (8.45, 9.0), (7.7, 10.4), (6.3, 11.2), (5, 11.4), (3.7, 11.2), (2.3, 10.4), (1.55, 9.0), (1.65, 7.7), (2.1, 6.2), (3.3, 5.1))
		cheek = ((1.2, 8.6), (2.6, 8.35), (3.7, 8.7), (4.4, 8.0), (5, 7.5), (5.6, 8.0), (6.3, 8.7), (7.4, 8.35), (8.8, 8.6), (8.6, 11.9), (1.4, 11.9))
		self.part(head, fur, (smooth(*cheek), cream), (oval(5, 10.1, 1.75, 1.45), milk))
		for s in (-1, 1):
			self.fill(oval(5 + s * 1.55, 6.65, 0.42, 0.3), cream)      # brows
			self.part(oval(5 + s * 1.6, 7.9, 0.52, 0.44), "#ffffff", (oval(5.2 + s * 1.6, 7.92, 0.34, 0.36), "#2a1810"), (oval(5.3 + s * 1.6, 7.78, 0.1), "#ffffff"), w=0.18)
		self.part(smooth((4.35, 9.2), (5, 9.0), (5.65, 9.2), (5.4, 9.7), (5, 9.9), (4.6, 9.7)), "#2a1810", w=0.1)
		self.line(smooth((4.6, 9.25), (4.9, 9.17), closed=False), "#8a7870", 0.1)
		self.line(smooth((5, 9.9), (5, 10.3), closed=False))
		self.line(smooth((3.85, 10.25), (4.3, 10.6), (4.8, 10.55), (5, 10.3), (5.2, 10.55), (5.7, 10.6), (6.15, 10.25), closed=False))
		self.k.save()                                             # the gold chain swings, a glint runs along it
		self.k.rotate(4 * np.sin(TAU * 2 * p), 5, 11.4)
		for q in range(11):
			t = (q - 5) / 5
			self.part(oval(5 + 2.0 * t, 12.55 - 1.15 * t * t, 0.21), "#ffc93c", w=0.16)
		self.part(oval(5, 13.25, 0.72), "#ffc93c", (oval(5.18, 13.4, 0.72), "#e8a020"), (oval(4.92, 13.17, 0.56), "#ffc93c"))
		self.text("$", 5, 13.62, 1.05, "#7a4a08")
		self.fill(oval(3 + 4 * p, 12.5 - 1.15 * (2 * p - 1) ** 2, 0.13 * np.sin(np.pi * p) + 0.01), "#ffffff")
		self.k.restore()
		if p < 0.4:                                             # down, a small bounce, and up again
			y = -1.8 + 9.05 * (p / 0.4)
		elif p < 0.5:
			y = 7.25 - 0.3 * np.sin(np.pi * (p - 0.4) / 0.1)
		else:
			y = 7.25 - 9.3 * ease((p - 0.86) / 0.14)
		u, x0, dark, glint = 0.235, 5 - 16 * 0.235, skia.Path(), skia.Path()
		for j, row in enumerate(self.SHADES):
			for q, ch in enumerate(row):
				if ch != ".":
					(dark if ch == "#" else glint).addRect(skia.Rect(x0 + q * u, y + j * 0.34, x0 + (q + 1) * u + 0.01, y + (j + 1) * 0.34 + 0.01))
					if ch == "w":
						dark.addRect(skia.Rect(x0 + q * u, y + j * 0.34, x0 + (q + 1) * u + 0.01, y + (j + 1) * 0.34 + 0.01))
		self.fill(dark, LINE)
		self.fill(glint, "#ffffff")
		if 0.46 < p < 0.88:
			pop = min((p - 0.46) / 0.06, 1) * min((0.88 - p) / 0.04, 1)
			self.text("DEAL WITH IT", 5, 3.1, 1.12 * pop, LINE)
			g = np.sin(np.pi * min(max((p - 0.5) / 0.2, 0), 1)) * 0.85
			if g > 0.05:
				star = [(8.0 + np.cos(TAU * q / 8) * g * (1 if q % 2 == 0 else 0.22), 7.35 + np.sin(TAU * q / 8) * g * (1 if q % 2 == 0 else 0.22)) for q in range(8)]
				self.part(poly(*star), "#ffd84a", w=0.14)


class Fine(Toon):
	"""A small dog, a mug of coffee and a lot of fire."""
	def flames(self, p, base, items, cols):
		for lay, col in enumerate(cols):
			f = 1 - 0.3 * lay
			for x, w, h, ph, sp in items:
				t = TAU * (sp * p + ph)
				h2, w2 = h * f * (1 + 0.13 * np.sin(t)), w * f
				bend, tip = 0.32 * w * np.sin(t - 0.8), 0.75 * w * np.sin(t - 1.8)
				q = skia.Path()
				q.moveTo(x - w2, base)
				q.cubicTo(x - w2 * 1.25, base - h2 * 0.42, x - w2 * 0.15 + bend, base - h2 * 0.5, x + tip, base - h2)
				q.cubicTo(x + w2 * 0.55 + bend, base - h2 * 0.62, x + w2 * 1.35, base - h2 * 0.4, x + w2, base)
				q.close()
				self.fill(q, col)

	def draw(self, i, p):
		hot = ("#e8281c", "#ff7a1a", "#ffc93c")
		self.flames(p, 13.4, ((1.5, 0.95, 4.6, 0.1, 2), (2.9, 0.9, 6.2, 0.55, 3), (4.3, 0.95, 4.6, 0.3, 2), (5.7, 0.95, 5.0, 0.8, 3), (7.2, 0.95, 6.6, 0.45, 2), (8.5, 0.9, 4.8, 0.9, 3)), hot)
		r = np.random.RandomState(2)
		for q in range(9):                                        # sparks
			t = (r.rand() + p) % 1
			self.fill(oval(r.uniform(1.2, 8.8) + 0.3 * np.sin(TAU * t + q), 10 - 6.5 * t, 0.1 * (1 - t) + 0.015), "#ffb02c")
		self.dog(i, p)
		self.flames(p, 13.6, ((1.4, 0.75, 1.7, 0.3, 3), (2.7, 0.7, 1.2, 0.7, 2), (3.9, 0.75, 1.5, 0.05, 3), (5.2, 0.7, 1.15, 0.5, 2), (6.4, 0.7, 1.35, 0.2, 3), (7.5, 0.7, 1.2, 0.85, 2), (8.6, 0.75, 1.8, 0.6, 3)), hot)
		self.fill(slab(0.6, 13.4, 8.8, 0.22, 0.11), "#e8281c")
		bubble = join(slab(1.5, 2.0, 5.4, 2.5, 0.55), poly((3.3, 4.3), (4.5, 4.3), (4.1, 5.35)))
		self.part(bubble, WHITE)
		self.text("THIS IS", 4.2, 3.12, 1.05, LINE)
		self.text("FINE.", 4.2, 4.12, 1.05, LINE)

	def dog(self, i, p):
		fur, dark, wood = "#ffc247", "#e09a28", "#a05a30"
		self.part(slab(2.0, 9.3, 0.38, 4.1, 0.15), wood)
		self.part(slab(4.3, 12.1, 0.32, 1.3, 0.1), wood)
		self.part(slab(2.0, 11.9, 2.75, 0.4, 0.15), wood)
		body = smooth((2.75, 11.9), (2.75, 10.7), (3.1, 9.7), (3.8, 9.3), (4.5, 9.6), (4.85, 10.6), (4.9, 11.9), (3.8, 12.05))
		self.part(body, fur, (smooth((2.4, 12.3), (2.4, 9.8), (3.1, 9.5), (3.25, 10.8), (3.35, 12.3)), dark))
		leg = join(slab(3.3, 11.45, 2.35, 0.72, 0.36), slab(4.98, 11.5, 0.67, 1.85, 0.3), slab(4.98, 12.9, 1.15, 0.45, 0.22))
		self.part(leg, fur)
		self.k.save()
		self.k.rotate(1.6 * np.sin(TAU * p), 3.9, 9.3)
		self.part(join(oval(4.0, 8.2, 1.22, 1.12), slab(4.2, 7.95, 1.95, 1.05, 0.5)), fur)
		self.part(oval(6.15, 8.05, 0.36, 0.32), "#2a1810", (oval(6.05, 7.95, 0.1, 0.07), "#ffffff"), w=0.1)
		self.line(smooth((4.7, 8.62), (5.2, 8.74), (5.75, 8.62), closed=False), w=0.09)
		self.part(smooth((2.95, 7.6), (3.3, 7.5), (3.55, 8.1), (3.5, 9.0), (3.1, 9.3), (2.75, 8.8)), "#a86028")
		shut = i % 24 in (17, 18, 19)
		for x in (4.25, 5.0):
			if shut:
				self.line(smooth((x - 0.28, 7.62), (x, 7.72), (x + 0.28, 7.62), closed=False), w=0.11)
			else:
				self.part(oval(x, 7.55, 0.36, 0.42), "#ffffff", (oval(x + 0.1, 7.6, 0.13, 0.16), LINE), w=0.14)
		self.part(join(slab(3.3, 5.75, 1.6, 1.25, 0.3), slab(2.85, 6.65, 2.5, 0.36, 0.18)), "#6a6488", (slab(3, 6.4, 2.2, 0.26), "#e8384a"))
		self.k.restore()
		self.part(slab(7.0, 12.0, 0.36, 1.4), wood)
		self.part(slab(5.6, 11.75, 3.3, 0.36, 0.16), "#c47a44")
		self.part(slab(7.75, 10.75, 0.7, 0.62, 0.28), WHITE)
		self.part(slab(7.95, 10.93, 0.3, 0.27, 0.13), "#ff7a1a", w=0.12)
		self.part(slab(6.9, 10.5, 1.15, 1.25, 0.16), WHITE, (slab(7.75, 10, 1, 2), "#c8c8d4"))
		for q, x in enumerate((7.25, 7.7)):                         # steam
			t = TAU * (p * 2 + q * 0.4)
			self.line(smooth(*[(x + 0.12 * np.sin(t + k * 1.3), 10.2 - k * 0.24) for k in range(5)], closed=False), WHITE, 0.1)
		self.part(smooth((4.0, 10.2), (4.4, 10.05), (5.3, 10.95), (6.3, 11.0), (6.75, 11.05), (6.8, 11.45), (6.3, 11.6), (5.2, 11.5), (4.2, 10.8)), fur)


class Blush(Toon):
	"""The blushing cat from every Discord server: tilted head, huge shiny eyes, pink cheeks with three dashes."""
	def draw(self, i, p):
		k, fur, dark, white = self.k, "#f6cf9c", "#e0a868", "#fffdf8"
		sway = np.sin(TAU * p)
		glow = 0.5 - 0.5 * np.cos(TAU * 2 * p)
		shut = max(0, 1 - abs(p * 48 - 31) / 2.5)                # one blink
		for q in range(5):                                       # hearts float up
			t = (p + q / 5) % 1
			x, z = (1.5, 8.4, 4.9, 2.7, 7.0)[q] + 0.3 * np.sin(TAU * (t + q / 5)), (0.55, 0.62, 0.45, 0.4, 0.42)[q] * np.sin(np.pi * t) ** 0.6
			y = 5.6 - 4.6 * t
			self.fill(join(oval(x - z * 0.46, y, z * 0.54), oval(x + z * 0.46, y, z * 0.54), poly((x - z * 0.93, y + z * 0.27), (x + z * 0.93, y + z * 0.27), (x, y + z * 1.3)), poly((x - z * 0.5, y), (x + z * 0.5, y), (x, y + z))), ("#ff6b84", "#ff9fb0")[q % 2])
		self.part(smooth((2.9, 10.5), (7.1, 10.5), (8.0, 12.6), (8.6, 14.6), (8.9, 17.5), (1.1, 17.5), (1.4, 14.6), (2.0, 12.6)), white,
		          (smooth((7.0, 10), (7.3, 12.6), (7.9, 14.6), (8.0, 18), (10, 18), (10, 10)), "#dfe0ee"), (smooth((3.2, 11.6), (5, 13.2), (7.4, 11.8), (7, 10), (3, 10)), "#dfe0ee"))
		k.save()
		k.translate(0, 0.1 * np.cos(TAU * 2 * p))
		k.rotate(10 + 5 * sway, 5, 11.5)
		for q in (-1, 1):                                        # ears
			tw = 0.16 * max(0, np.sin(TAU * 4 * p)) if q > 0 and p < 0.25 else 0
			self.part(smooth((5 + q * 3.45, 7.4), (5 + q * (3.35 + tw), 5.0), (5 + q * (2.95 + tw), 3.75), (5 + q * 2.55, 3.85), (5 + q * 1.5, 5.1), (5 + q * 0.9, 6.3)), fur,
			          (smooth((5 + q * 3.05, 7.0), (5 + q * (3.0 + tw), 5.3), (5 + q * (2.78 + tw), 4.4), (5 + q * 1.95, 5.3), (5 + q * 1.5, 6.4)), "#ffb4bc"))
		head = smooth((5, 5.3), (6.9, 5.6), (8.2, 6.7), (8.75, 8.4), (8.5, 10.2), (7.3, 11.6), (5, 12.1), (2.7, 11.6), (1.5, 10.2), (1.25, 8.4), (1.8, 6.7), (3.1, 5.6))
		blaze = smooth((5, 5.9), (5.4, 7.0), (6.1, 8.7), (7.4, 9.6), (7.9, 10.8), (7.2, 12.6), (2.8, 12.6), (2.1, 10.8), (2.6, 9.6), (3.9, 8.7), (4.6, 7.0))
		self.part(head, fur, *[(poly((5 + x - 0.2, 4.8), (5 + x + 0.2, 4.8), (5 + x * 0.92, y)), dark) for x, y in ((-1.6, 6.4), (-0.85, 6.6), (0.85, 6.6), (1.6, 6.4))], (blaze, white))
		for q in (-1, 1):
			x = 5 + q * 1.75
			self.fill(oval(5 + q * 2.45, 9.75, 0.98 + 0.08 * glow, 0.6 + 0.06 * glow), "#ffa6b6")
			for d in (-0.42, 0, 0.42):
				self.line(smooth((5 + q * 2.45 + d + 0.09, 9.53), (5 + q * 2.45 + d - 0.09, 9.97), closed=False), w=0.13)
			if shut > 0.6:
				self.line(smooth((x - 0.8, 8.25), (x, 8.55), (x + 0.8, 8.25), closed=False), w=0.2)
			else:
				h = 0.95 * (1 - shut)
				self.fill(oval(x, 8.15, 0.98, h + 0.08), LINE)
				self.fill(oval(x, 8.15, 0.8, h - 0.1), "#54565e")
				self.fill(oval(x, 8.12, 0.56, h * 0.74), LINE)
				if shut < 0.2:
					w = 0.05 * np.sin(TAU * 3 * p)
					self.fill(oval(x - 0.28, 7.75 + w, 0.27), "#ffffff")
					self.fill(oval(x + 0.32, 8.5 - w, 0.13), "#ffffff")
			for y0, y1 in ((9.9, 9.55), (10.3, 10.35), (10.65, 11.1)):   # whiskers
				self.line(smooth((5 + q * 3.05, y0), (5 + q * 4.0, (y0 + y1) / 2 - 0.05), (5 + q * 4.75, y1 + 0.08 * sway), closed=False), "#c9c4c0", 0.07)
		self.part(smooth((4.5, 9.15), (5, 9.02), (5.5, 9.15), (5.3, 9.5), (5, 9.72), (4.7, 9.5)), "#ff8494", w=0.13)
		self.line(smooth((4.2, 10.15), (4.62, 10.36), (5, 10.0), (5.38, 10.36), (5.8, 10.15), closed=False), w=0.15)
		self.line(smooth((5, 9.75), (5, 10.0), closed=False), w=0.13)
		k.restore()


class Bongo(Toon):
	"""The cat that plays the bongos."""
	def draw(self, i, p):
		k, pink = self.k, "#ff9cab"
		hit = [max(0, np.cos(TAU * (4 * p + s / 2))) ** 0.7 for s in (0, 1)]     # 1: paw on the drum
		for q in range(4):                                      # notes float up
			t = (p + q / 4) % 1
			x, y, z = (1.7, 8.2, 3.2, 6.8)[q] + 0.35 * np.sin(TAU * (t + q / 4)), 6.2 - 4.2 * t, np.sin(np.pi * t) ** 0.5
			col = ("#ffc93c", "#ff6b7c", "#4cc8f0", "#7ee08a")[q]
			k.save()
			k.translate(x, y)
			k.scale(z, z)
			self.fill(oval(-0.22, 0.4, 0.3, 0.23), col)
			self.line(smooth((0.03, 0.35), (0.03, -0.65), closed=False), col, 0.12)
			self.line(smooth((0.03, -0.62), (0.4, -0.4), (0.42, -0.05), closed=False), col, 0.14)
			k.restore()
		k.save()
		k.translate(0, 0.1 * np.cos(TAU * 8 * p))
		k.rotate(2 * np.sin(TAU * 4 * p + 0.6) + np.sin(TAU * p), 5, 11)
		body = smooth((2.4, 13.5), (1.75, 9.9), (2.0, 8.2), (2.1, 6.5), (2.55, 6.2), (3.7, 7.15), (5, 6.95), (6.3, 7.15), (7.45, 6.2), (7.9, 6.5), (8.0, 8.2), (8.25, 9.9), (7.6, 13.5))
		self.part(body, "#ffffff", (poly((2.4, 7.5), (2.45, 6.6), (3.3, 7.3)), pink), (poly((7.6, 7.5), (7.55, 6.6), (6.7, 7.3)), pink))
		for x in (-1, 1):
			self.fill(oval(5 + x * 1.45, 8.0, 0.24, 0.3), LINE)
			self.fill(oval(5 + x * 1.38, 7.9, 0.08), "#ffffff")
			self.fill(oval(5 + x * 2.1, 8.55, 0.42, 0.24), pink)
		self.line(smooth((4.3, 8.35), (4.62, 8.7), (5, 8.35), (5.38, 8.7), (5.7, 8.35), closed=False), w=0.15)
		k.restore()
		for s, x in ((0, 3.1), (1, 6.9)):                       # drums
			y = 11.5 + 0.1 * hit[s]
			self.part(join(poly((x - 1.75, y), (x + 1.75, y), (x + 1.35, 14.1), (x - 1.35, 14.1)), oval(x, 14.1, 1.35, 0.35)), "#e8542c",
			          (slab(x + 0.75, 10, 2, 5), "#b83a1c"), (slab(x - 1.35, 10, 0.3, 5), "#ff8a5c"))
			self.part(oval(x, y, 1.75, 0.55), "#ffc93c")
			self.fill(oval(x, y - 0.06, 1.42, 0.38), "#fff0cc")
		for s, x in ((0, 3.1), (1, 6.9)):                       # paws
			up, side = 1 - hit[s], (-1, 1)[s]
			y = 11.15 - 1.15 * up
			paw = smooth((x - 0.62, y + 0.1), (x - 0.55, y - 0.75), (x, y - 1.05), (x + 0.55, y - 0.75), (x + 0.62, y + 0.1), (x + 0.4, y + 0.5), (x, y + 0.58), (x - 0.4, y + 0.5))
			self.part(paw, "#ffffff", (oval(x, y + 0.12, 0.26 * min(1, 2 * up), 0.2 * min(1, 2 * up)), pink))
			if hit[s] > 0.6:
				for a in (-0.5, 0, 0.5):
					c, d = np.cos(a), np.sin(a)
					self.line(smooth((x + side * (1.95 + 0.1 * c), 11.2 + 0.7 * d), (x + side * (1.95 + 0.65 * c * hit[s]), 11.2 + 1.5 * d), closed=False), "#ffffff", 0.12)


class Capybara(Toon):
	"""The calmest animal there is, in a bath, with an orange on its head."""
	CLOTH = WHITE

	def orange(self, x, y, r, lean=0):
		k = self.k
		k.save()
		k.translate(x, y)
		k.rotate(lean)
		self.part(oval(0, 0, r), "#ff9a2c", (oval(r * 0.25, r * 0.3, r), "#f07c14"), (oval(-r * 0.12, -r * 0.12, r * 0.92), "#ff9a2c"), (oval(-r * 0.4, -r * 0.4, r * 0.2), "#ffd08c"))
		self.part(smooth((0, -r * 0.9), (r * 0.5, -r * 1.5), (r * 1.1, -r * 1.25), (r * 0.6, -r * 0.85)), "#4cb050", w=0.15)
		k.restore()

	def wave(self, y, h, ph):
		xs = np.linspace(0.7, 9.3, 40)
		return poly(*[(x, y + h * np.sin(TAU * (x / 4.3 - ph))) for x in xs], (9.3, 13.4), (8.9, 13.9), (1.1, 13.9), (0.7, 13.4))

	def draw(self, i, p):
		k, fur, dark = self.k, "#b87c4c", "#94603a"
		self.text("OK I PULL UP", 5, 3.0, 1.05, LINE)
		b = 0.13 * np.sin(TAU * p)
		k.save()
		k.translate(0, b)
		self.part(smooth((1.3, 13.4), (1.15, 11.0), (1.8, 9.4), (3.4, 8.8), (5.2, 9.0), (6.4, 10.2), (6.8, 13.4)), fur, (smooth((0.8, 14), (0.9, 10.6), (2.0, 11.4), (4, 12), (7, 11.8), (7, 14)), dark))
		k.rotate(1.6 * np.sin(TAU * p + 0.8), 5, 10)
		for x in (3.95, 5.15):
			self.part(oval(x, 6.75, 0.46, 0.5), fur, (oval(x + 0.05, 6.85, 0.24, 0.28), dark))
		head = smooth((3.4, 8.4), (3.6, 7.2), (4.5, 6.75), (5.8, 6.8), (7.4, 7.25), (8.5, 7.6), (8.85, 8.5), (8.75, 9.8), (8.1, 10.4), (6.6, 10.5), (4.8, 10.6), (3.6, 9.9))
		self.part(head, fur, (smooth((7.5, 6.9), (7.35, 8.4), (7.6, 9.4), (7.2, 10.8), (9.4, 10.8), (9.4, 7)), dark))
		if i in range(20, 24):
			self.line(smooth((5.5, 8.15), (5.85, 8.27), (6.25, 8.15), closed=False), w=0.14)
		else:
			self.fill(oval(5.88, 8.1, 0.3, 0.28), LINE)
			self.fill(slab(5.4, 7.6, 1, 0.42), fur)                # sleepy lid
			self.line(smooth((5.48, 8.06), (5.88, 8.0), (6.28, 8.06), closed=False), w=0.14)
			self.fill(oval(5.98, 8.18, 0.07), "#ffffff")
		self.fill(oval(8.3, 8.15, 0.17, 0.12), LINE)
		self.line(smooth((8.6, 9.35), (8.0, 9.6), (7.3, 9.5), closed=False), w=0.13)
		self.fill(oval(6.3, 9.2, 0.42, 0.24), "#e8907c")
		self.orange(4.75, 5.75, 0.95, 3 * np.sin(TAU * p + 2))
		k.restore()
		for q in range(3):                                      # steam
			x, t = (1.5, 2.6, 8.9)[q], (p + q / 3) % 1
			pts = [(x + 0.2 * np.sin(TAU * (v / 1.6 + t)), 8.0 - v - 1.2 * t) for v in np.linspace(0, 1.3, 9)]
			self.line(smooth(*pts, closed=False), "#c4ccd4", 0.01 + 0.15 * np.sin(np.pi * t))
		self.part(self.wave(11.6, 0.14, p), "#4cb8ec", (self.wave(12.05, 0.14, p + 0.35), "#2f98d8"), (self.wave(12.9, 0.12, -p), "#2480c0"))
		self.orange(8.0, 11.65 + 0.14 * np.sin(TAU * (8.0 / 4.3 - p)), 0.62, 8 * np.sin(TAU * p))
		self.orange(1.95, 11.75 + 0.14 * np.sin(TAU * (1.95 / 4.3 - p)), 0.55, -8 * np.sin(TAU * p))


class Think(Toon):
	"""A macaque seen from below, eyes to the sky, dark hand at the chin."""
	def draw(self, i, p):
		k = self.k
		fur, lite, deep, skin, rose, dark, hand = "#c9a262", "#ecd6a0", "#94683a", "#ecc0a2", "#d2967e", "#4a3226", "#3a2822"
		tap = max(0, np.sin(TAU * 4 * p)) ** 0.7
		look, br = np.sin(TAU * p), 0.07 * np.sin(TAU * 2 * p)
		for q in range(4):                                       # questions rise behind the head
			t = (p + q / 4) % 1
			k.save()
			k.translate((1.5, 8.4, 3.7, 6.5)[q] + 0.25 * np.sin(TAU * (t + q / 4)), 5.6 - 3.6 * t)
			k.rotate((-14, 12, -6, 9)[q])
			self.text("?", 0, 0, 0.05 + (2.1, 2.3, 1.9, 2.0)[q] * np.sin(np.pi * t) ** 0.6, ("#ffc93c", "#4cc8f0", "#ff6b7c", "#7ee08a")[q])
			k.restore()
		self.part(smooth((2.6, 9.6 + br), (1.3, 10.9 + br), (0.5, 13), (0.2, 17.5), (9.6, 17.5), (9.3, 13), (8.3, 10.8 + br), (7.0, 9.6 + br)), fur,
		          (smooth((0.0, 11), (1.5, 11.3), (1.3, 14), (1.5, 18), (-1, 18)), lite),
		          (smooth((3.3, 12.9), (5, 12.5), (6.8, 13.2), (7.4, 18), (2.6, 18), (2.5, 15)), lite),
		          (smooth((2.2, 10.6), (3.4, 11.6), (5, 11.9), (6.8, 11.5), (7.6, 10.4), (7.0, 12.2), (5, 12.7), (3.0, 12.3)), deep))
		k.save()
		k.translate(0, 0.07 * np.cos(TAU * 2 * p))
		k.rotate(-4 + 3 * look, 4.8, 10.5)
		self.part(smooth((4.9, 3.5), (6.5, 3.9), (7.6, 5.2), (7.9, 7.0), (7.95, 8.8), (7.4, 10.4), (6.2, 11.4), (4.7, 11.7), (3.2, 11.3), (2.0, 10.2), (1.6, 8.7), (1.8, 7.0), (2.1, 5.2), (3.2, 3.9)), fur,
		          (smooth((1.2, 7.4), (2.3, 7.8), (2.9, 9.4), (4.7, 10.7), (6.8, 9.8), (7.4, 8.2), (8.6, 8), (8, 12.5), (1.5, 12.5)), lite),
		          (smooth((1.5, 5.4), (2.5, 3.9), (4.9, 3.0), (7.2, 3.6), (8.6, 5.6), (8.5, 7.9), (7.3, 7.7), (7.0, 5.6), (5.9, 4.6), (4.8, 4.75), (3.7, 4.55), (2.6, 5.3), (2.1, 6.6)), deep))
		for q in (-1, 1):                                        # grey cheeks, pale eye hollows
			self.fill(smooth(*((4.8 + q * x, y) for x, y in ((0.4, 6.2), (1.5, 6.5), (2.45, 6.3), (2.5, 7.4), (2.0, 8.4), (1.3, 8.8), (0.8, 7.6)))), "#8a6a50")
			self.fill(smooth(*((4.8 + q * x, y) for x, y in ((0.2, 5.3), (1.1, 4.85), (2.1, 5.2), (2.4, 6.0), (1.9, 6.75), (1.0, 6.8), (0.3, 6.4)))), skin)
		self.part(smooth((4.8, 6.3), (5.5, 6.8), (6.0, 7.9), (6.25, 9.0), (5.9, 10.2), (4.8, 10.7), (3.7, 10.2), (3.35, 9.0), (3.6, 7.9), (4.1, 6.8)), skin,
		          (smooth((3.2, 9.8), (4.8, 10.25), (6.4, 9.8), (6, 11), (3.6, 11)), rose), w=0.14)
		self.part(smooth((4.8, 5.3), (5.25, 6.0), (5.95, 7.2), (6.3, 8.6), (5.75, 7.9), (5.2, 7.1), (4.8, 6.95), (4.4, 7.1), (3.85, 7.9), (3.3, 8.6), (3.65, 7.2), (4.35, 6.0)), dark, w=0.06)
		shut = max(0, 1 - abs(p * 48 - 40) / 2.2)
		for q in (-1, 1):                                        # small brown eyes under heavy lids
			x = 4.8 + q * 1.2
			if shut > 0.5:
				self.line(smooth((x - 0.5, 5.95), (x, 6.12), (x + 0.5, 5.95), closed=False), w=0.16)
			else:
				gx, gy = x + 0.2 + 0.07 * look, 5.72 - 0.03 * look
				eye = smooth((x - 0.58, 5.95 + 0.07 * q), (x - 0.25, 5.56 + 0.03 * q), (x + 0.25, 5.56 - 0.03 * q), (x + 0.58, 5.95 - 0.07 * q), (x, 6.3))
				self.part(eye, "#ffffff", (oval(gx, gy, 0.33), "#5c3018"), (oval(gx, gy, 0.19), LINE), w=0.15)
				self.fill(oval(gx - 0.09, gy - 0.02, 0.07), "#ffffff")
			if q < 0:                                            # one brow down, the other one up
				self.line(smooth((x - 0.75, 5.1), (x, 5.12), (x + 0.65, 5.42), closed=False), dark, 0.32)
			else:
				h = 0.1 * max(0, look)
				self.line(smooth((x - 0.6, 4.95 - h), (x + 0.1, 4.5 - h), (x + 0.85, 4.85 - h), closed=False), dark, 0.32)
		self.fill(smooth((4.8, 7.2), (5.3, 7.4), (5.35, 7.85), (4.8, 8.05), (4.25, 7.85), (4.3, 7.4)), rose)
		for q in (-1, 1):                                        # nostrils from below
			self.fill(oval(4.8 + q * 0.27, 7.68, 0.14, 0.2), LINE)
		self.line(smooth((4.05, 8.88), (4.5, 9.0), (5.0, 8.96), (5.7, 8.84), closed=False), w=0.15)
		self.line(smooth((4.3, 9.24), (4.75, 9.3), (5.2, 9.24), closed=False), rose, 0.13)
		k.restore()
		y = 0.1 * np.cos(TAU * 2 * p)                            # forearm up from the elbow
		self.part(smooth((9.6, 17.5), (9.9, 14.8), (9.3, 12.7), (8.3, 10.8 + y), (7.3, 9.9 + y), (6.2, 11.4 + y), (6.7, 12.6), (7.4, 14.0), (7.7, 15.4), (7.4, 17.5)), dark,
		          (smooth((6.2, 11.9), (7.2, 12.1), (8.4, 13.7), (8.9, 15.2), (8.7, 18), (7, 18), (7.2, 15)), fur))
		self.part(smooth((6.8, 9.2 + y), (7.7, 9.7 + y), (8.4, 10.9 + y), (7.7, 12.2 + y), (6.5, 12.3 + y), (5.8, 11.5 + y), (6.5, 10.4 + y)), hand, w=0.16)
		# index finger at the corner of the mouth, the next ones at and below the chin
		for pts in (((7.0, 11.75), (6.3, 11.7), (5.85, 11.35)), ((7.1, 10.95), (6.3, 10.75), (5.6, 10.6)),
		            ((7.35, 10.1), (6.95, 9.3 - 0.3 * tap), (6.35, 8.85 - 0.3 * tap), (5.65, 8.98 - 0.12 * tap))):
			f = smooth(*((x, v + y) for x, v in pts), closed=False)
			self.line(f, w=0.84)
			self.line(f, hand, 0.68)
			self.k.save()
			self.k.translate(0, -0.14)
			self.line(smooth(*((x, v + y) for x, v in pts[-2:]), closed=False), "#6a4a3e", 0.13)
			self.k.restore()


class Reverse(Toon):
	"""No u: the reverse card turns over, a new colour each time."""
	CLOTH = WHITE
	COLS = (("#f03c3c", "#c82430"), ("#2f8cf0", "#1c68c8"), ("#3cc060", "#249848"), ("#ffc02c", "#e89c10"))

	def arrows(self, col, z, edge):
		k = self.k
		for turn in (0, 180):
			k.save()
			k.rotate(turn + 38)
			k.scale(z, z)
			a = join(slab(-1.0, -0.4, 0.62, 1.75), poly((-1.6, -0.35), (-0.69, -1.55), (0.22, -0.35)))
			if edge:
				self.part(a, col, w=0.2)
			else:
				self.fill(a, col)
			k.restore()

	def draw(self, i, p):
		k, m = self.k, int(p * 4)
		f = p * 4 - m
		side = np.cos(np.pi * (0.8 * ease((f - 0.35) / 0.65) + 0.2 * f))
		col, dark = self.COLS[(m + (side < 0)) % 4]
		self.text("NO U", 5, 3.3, 1.9, LINE)
		k.save()
		k.translate(5, 9.3 + 0.18 * np.sin(TAU * p))
		k.rotate(10 + 3 * np.sin(TAU * p))
		k.scale(max(abs(side), 0.03), 1)
		self.part(slab(-3.0, -4.5, 6.0, 9.0, 0.7), "#ffffff")
		k.save()
		k.clipPath(slab(-2.6, -4.1, 5.2, 8.2, 0.45), True)
		self.fill(slab(-3, -5, 6, 10), col)
		self.fill(poly((3, -2.5), (3, 5), (-3, 5)), dark)
		k.restore()
		k.save()
		k.rotate(28)
		self.part(oval(0, 0, 2.05, 3.35), "#ffffff", w=0.12)
		k.restore()
		self.arrows(col, 1.12, True)
		for s in (-1, 1):
			k.save()
			k.translate(s * 1.85, s * 3.25)
			self.arrows("#ffffff", 0.36, False)
			k.restore()
		k.restore()


ART = {"money": Money, "nyan": Nyan, "stonks": Stonks, "deal": Deal, "fine": Fine,
       "blush": Blush, "bongo": Bongo, "capybara": Capybara, "think": Think, "reverse": Reverse}
_READY = {}


def frame(name, i):
	if name not in _READY:
		_READY[name] = ART[name]()
	return _READY[name].frame(i)
