"""The capes that are earned, not bought. Velo Neon is a neon sign (bent tubes with two flat rings of light, no blur);
staff (mark and scan line), booster (rocket) and LuckySMP (lucky block and its lettering) are flat shapes on black."""
import re
from functools import partial

import numpy as np
import skia

import prep
from memes import BLACK, TAU, Toon, poly

SVG = (prep.ROOT / "design/brand/velo-logo.svg").read_text()
# letters as tubes in a box 1 wide and 1.6 high
TUBES = {"V": "0,0 .5,1.6 1,0", "E": "1,0 0,0 0,1.6 1,1.6|0,.8 .8,.8", "L": "0,0 0,1.6 .9,1.6", "O": "0,0 1,0 1,1.6 0,1.6 z"}


def bars(width, cx, cy):
	"""The bars of the brand mark as paths."""
	return [poly(*(tuple((float(v) - 250) / 485.7 * width + c for v, c in zip(q.split(","), (cx, cy))) for q in s.split()))
	        for s in re.findall(r'<polygon points="([^"]+)" fill="#c60f2a"/>', SVG)]


def bent(p, r):
	"""The path with round corners."""
	q = skia.Path()
	skia.CornerPathEffect.Make(r).filterPath(q, p, skia.StrokeRec(skia.StrokeRec.kHairline_InitStyle), skia.Rect(-99, -99, 99, 99))
	return q


def word(s, cy, size, gap):
	"""A word made of tubes, centred on (5, cy): letters size wide with gap between them."""
	out, x = [], 5 - (len(s) * size + (len(s) - 1) * gap) / 2
	for ch in s:
		p = skia.Path()
		for run in TUBES[ch].split("|"):
			dots = [tuple(map(float, d.split(","))) for d in run.split() if d != "z"]
			p.addPoly([skia.Point(x + a * size, cy + (b - 0.8) * size) for a, b in dots], run.endswith("z"))
		out.append(bent(p, 0.42 * size) if ch == "O" else p)
		x += size + gap
	return out


def mix(a, b, t):
	return "#" + "".join(f"{round(int(a[k:k + 2], 16) * (1 - t) + int(b[k:k + 2], 16) * t):02x}" for k in (1, 3, 5))


def rings(col):
	"""Colours of a tube from outside to inside, then the glass when it is off."""
	return mix(BLACK, col, 0.13), mix(BLACK, col, 0.34), col, mix(col, "#ffffff", 0.82), mix(BLACK, col, 0.28)


ICE = ("#141418", "#34343c", "#f4f0ec", "#ffffff", "#2c2c32")


class Sign(Toon):
	CLOTH = BLACK

	def tubes(self, items, hum=0.0):
		"""items: (path, colours, lit). Every ring is drawn for all tubes first, so no tube darkens its neighbour."""
		for step, w in enumerate((0.95, 0.56, 0.27, 0.09)):
			for t, cols, on in items:
				if on:
					self.line(t, cols[step], w + (hum if step < 2 else 0))
				elif step == 2:
					self.line(t, cols[4], 0.2)


class Neon(Sign):
	"""The mark and the name; one tube has a loose contact."""
	def draw(self, i, p):
		if not hasattr(self, "mark"):
			self.mark, self.word, self.red = bars(7.2, 5, 6.6), word("VELO", 12.2, 1.05, 0.62), rings("#ff2a45")
		dead = i in (20, 21, 24, 27, 28, 29, 30, 31, 34)         # frames in which the loose tube is out
		self.tubes([(t, self.red, not (dead and q == 1)) for q, t in enumerate(self.mark)] + [(t, ICE, True) for t in self.word], 0.06 * np.sin(TAU * 3 * p))


def star(x, y, r):
	"""A four-pointed sparkle."""
	return poly(*((x + np.cos(q * TAU / 8) * r * (1 if q % 2 == 0 else 0.24), y + np.sin(q * TAU / 8) * r * (1 if q % 2 == 0 else 0.24)) for q in range(8)))


class Flat(Toon):
	"""Flat shapes on black; parts that touch are kept apart by a black line."""
	CLOTH = BLACK

	def brand(self, width, cx, cy, dark, bright, gap=0.0):
		"""The exact mark in its two flat tones."""
		num = lambda q: poly(*(tuple((float(v) - 250) / 485.7 * width + c for v, c in zip(d.split(","), (cx, cy))) for d in q.split()))
		full = bars(width, cx, cy)
		for t in full if gap else ():
			self.line(t, BLACK, gap * 2)
			self.fill(t, BLACK)
		for t in full:
			self.fill(t, dark)
		clips = dict(re.findall(r'id="(s\d)"><polygon points="([^"]+)"', SVG))
		for q, n in re.findall(r'<polygon points="([^"]+)" fill="#ee243e" clip-path="url\(#(s\d)\)"/>', SVG):
			self.k.save()
			self.k.clipPath(num(clips[n]), True)
			self.fill(num(q), bright)
			self.k.restore()

	def frame_lines(self, line, corner):
		"""A thin frame with four corner brackets."""
		self.line(poly((0.42, 0.42), (9.58, 0.42), (9.58, 15.58), (0.42, 15.58)), line, 0.09)
		for sx, x in ((1, 0.75), (-1, 9.25)):
			for sy, y in ((1, 0.75), (-1, 15.25)):
				self.fill(poly((x, y), (x + sx * 1.1, y), (x + sx * 1.1, y + sy * 0.17), (x + sx * 0.17, y + sy * 0.17), (x + sx * 0.17, y + sy * 1.1), (x, y + sy * 1.1)), corner)

	def cased(self, items, gap=0.11):
		"""Fills (path, colour) one by one, each cut free from what lies below."""
		for t, col in items:
			self.line(t, BLACK, gap * 2)
			self.fill(t, col)


def box(x0, y0, x1, y1):
	return poly((x0, y0), (x1, y0), (x1, y1), (x0, y1))


class Staff(Flat):
	"""The first staff cape, cleaned up: the mark in the colour of the rank over STAFF; a scan line passes and the mark flares white behind it."""
	def __init__(self, dark, bright):
		self.dark, self.bright = dark, bright

	def draw(self, i, p):
		k = self.k
		self.frame_lines(self.dark, self.bright)
		self.brand(7.3, 5, 6.2, self.dark, self.bright)
		scan = 0.42 + 20.5 * p                              # leaves the frame, then rests until the loop starts again
		for q in range(4):                                  # four flat steps of light behind the line
			k.save()
			k.clipRect(skia.Rect(0, scan - 0.55 * (q + 1), 10, scan - 0.55 * q))
			t = 0.85 - 0.21 * q
			self.brand(7.3, 5, 6.2, mix(self.dark, "#ffffff", t * 0.75), mix(self.bright, "#ffffff", t))
			k.restore()
		self.fill(box(2.2, 10.75, 7.8, 10.85), self.bright)
		self.text("STAFF", 5, 12.9, 1.75, "#f4f0ec")
		if scan < 15.5:
			self.fill(box(0.42, scan - 0.05, 9.58, scan + 0.05), self.bright)


class Booster(Flat):
	"""A rocket under full thrust; the mark is painted on its hull."""
	WHITE, SHADE, DEEP = "#fbf7fd", "#cbbfdf", "#8674ad"
	PINK, ROSE, WINE = "#ff8ad8", "#f04ab8", "#9c2181"

	@staticmethod
	def hull(f, g=None):
		"""The body between two of its meridians: f and g from -1 (left edge) to 1 (right edge)."""
		p = skia.Path()
		g = -f if g is None else g
		p.moveTo(0, -6.3)
		p.cubicTo(1.1 * f, -5.0, 1.8 * f, -3.0, 1.8 * f, -0.9)
		p.cubicTo(1.8 * f, 0.9, 1.45 * f, 2.3, 1.05 * f, 3.4)
		p.quadTo(0.5 * (f + g), 3.4 + 0.3 * (1 - abs(f + g) / 2), 1.05 * g, 3.4)
		p.cubicTo(1.45 * g, 2.3, 1.8 * g, 0.9, 1.8 * g, -0.9)
		p.cubicTo(1.8 * g, -3.0, 1.1 * g, -5.0, 0, -6.3)
		p.close()
		return p

	def flame(self, w, h, sway, col):
		p = skia.Path()
		p.moveTo(-w * 0.62, 3.7)
		p.cubicTo(-w * 1.25, 3.7 + h * 0.35, -w * 0.45 + sway * 0.4, 3.7 + h * 0.62, sway, 3.7 + h)
		p.cubicTo(w * 0.45 + sway * 0.4, 3.7 + h * 0.62, w * 1.25, 3.7 + h * 0.35, w * 0.62, 3.7)
		p.close()
		self.fill(p, col)

	def draw(self, i, p):
		k = self.k
		k.save()
		k.translate(5.15, 7.0)
		k.rotate(14)
		# streaks and stars rush past
		for x, o, n, h in ((-4.4, 0.10, 2, 1.7), (-3.2, 0.62, 3, 1.1), (3.3, 0.35, 2, 1.5), (4.5, 0.80, 3, 1.0), (-2.6, 0.30, 2, 0.8), (2.6, 0.92, 3, 0.8)):
			y = -11 + 22 * ((p * n + o) % 1)
			self.fill(poly((x - 0.055, y), (x, y - h), (x + 0.055, y), (x, y + 0.12)), self.DEEP if n == 2 else self.ROSE)
		for x, o, r in ((-3.7, 0.5, 0.34), (3.9, 0.05, 0.42), (-4.9, 0.95, 0.26)):
			self.fill(star(x, -11 + 22 * ((p + o) % 1), r), self.WHITE)
		k.translate(0.05 * np.sin(TAU * 6 * p), 0.16 * np.sin(TAU * p))
		beat, sway = 0.35 * np.sin(TAU * 6 * p) + 0.2 * np.sin(TAU * 11 * p), 0.16 * np.sin(TAU * 4 * p)
		self.flame(1.35, 5.0 + beat, sway, "#6a1fb0")
		self.flame(1.05, 3.9 + beat, sway * 0.8, self.ROSE)
		self.flame(0.72, 2.7 + 0.7 * beat, sway * 0.5, "#ffb3e6")
		self.flame(0.40, 1.6 + 0.4 * beat, 0, "#ffffff")
		self.cased([(poly((-0.72, 3.3), (0.72, 3.3), (0.95, 4.05), (-0.95, 4.05)), "#5a4a80")])
		self.fill(poly((-0.72, 3.3), (-0.2, 3.3), (-0.28, 4.05), (-0.95, 4.05)), self.SHADE)
		# swept fins, folded along the middle
		for e in (-1, 1):
			fin, fold = skia.Path(), skia.Path()
			for q, inner in ((fin, 0), (fold, 1)):
				q.moveTo(e * 1.5, 0.3)
				q.cubicTo(e * 2.9, 1.2, e * 3.45, 2.9, e * 3.3, 5.3)
				if inner:
					q.cubicTo(e * 2.9, 3.6, e * 2.3, 2.2, e * 1.5, 0.3)
				else:
					q.cubicTo(e * 2.7, 4.2, e * 2.0, 3.5, e * 0.9, 3.2)
				q.close()
			self.cased([(fin, self.ROSE if e < 0 else self.WINE)])
			self.fill(fold, self.PINK if e < 0 else self.ROSE)
		body = self.hull(1)
		self.cased([(body, self.WHITE)])
		self.fill(self.hull(1, 0.36), self.SHADE)
		self.fill(self.hull(1, 0.78), self.DEEP)
		# nose cone and tail band follow the round of the hull
		k.save()
		k.clipPath(body, True)
		for y0, y1 in ((-9, -3.55), (2.5, 5)):
			for f, g, col in ((-1, 0.36, self.ROSE), (0.36, 0.78, "#c42f98"), (0.78, 1.0, self.WINE), (-0.74, -0.5, self.PINK)):
				q = skia.Path()
				q.moveTo(-3, y0)
				q.quadTo(0, y0 + 0.8, 3, y0)
				q.lineTo(3, y1)
				q.quadTo(0, y1 + 0.8, -3, y1)
				q.close()
				k.save()
				k.clipPath(self.hull(g, f), True)
				self.fill(q, col)
				k.restore()
			for y in (y0, y1):
				seam = skia.Path()
				seam.moveTo(-3, y)
				seam.quadTo(0, y + 0.8, 3, y)
				self.line(seam, BLACK, 0.1)
		k.restore()
		self.brand(2.7, -0.15, -0.8, self.WINE, self.ROSE)
		keel = skia.Path()
		keel.moveTo(0, 1.5)
		keel.cubicTo(0.34, 2.6, 0.3, 3.9, 0, 5.0)
		keel.cubicTo(-0.3, 3.9, -0.34, 2.6, 0, 1.5)
		self.cased([(keel, self.PINK)], 0.09)
		k.restore()


# the lettering of LuckySMP, cell by cell
GLYPHS = {"L": "##....|##....|##....|##....|##....|######|######", "U": "##..##|##..##|##..##|##..##|##..##|######|.####.",
          "C": ".#####|######|##....|##....|##....|######|.#####", "K": "##..##|##.##.|####..|####..|##.##.|##..##|##..##",
          "Y": "##..##|##..##|######|.####.|..##..|..##..|..##..", "S": ".#####|######|##....|#####.|....##|######|#####.",
          "M": "##...##|###.###|#######|##.#.##|##...##|##...##|##...##", "P": "#####.|######|##..##|######|#####.|##....|##...."}
ASK = ".#######.|#########|###...###|###...###|.....####|....####.|...###...|...###...|.........|...###...|...###..."


def cells(rows):
	"""A bitmap as one path, a cell is 1 x 1."""
	p = skia.Path()
	for y, row in enumerate(rows.split("|")):
		for run in re.finditer("#+", row):
			p.addRect(skia.Rect(run.start(), y, run.end(), y + 1))
	return skia.Simplify(p)


class Lucky(Flat):
	"""The lucky block and the lettering of LuckySMP in a gold frame, cleaned up from the first LuckySMP cape."""
	GOLD = ("#fff3a0", "#ffdc3c", "#ffc02a", "#f59a12", "#7a2606")
	STEEL = ("#ffffff", "#e6e4ea", "#c4c2cc", "#8f8d9c", "#33323e")

	def letter(self, ch, x, y, size, turn, tones):
		k, g = self.k, cells(GLYPHS[ch])
		wide = len(GLYPHS[ch].split("|")[0])
		k.save()
		k.translate(x + wide * size / 2, y + 3.5 * size)
		k.rotate(turn)
		k.scale(size, size)
		k.translate(-wide / 2, -3.5)
		k.save()                       # the thick lower edge
		for _ in range(5):
			k.translate(0, 0.2)
			self.fill(g, tones[4])
		k.restore()
		k.save()
		k.clipPath(g, False)
		for top, col in ((0, tones[1]), (3, tones[2]), (5, tones[3])):
			self.fill(poly((-1, top), (9, top), (9, 8), (-1, 8)), col)
		k.restore()
		lip = skia.Path(g)             # light on every upper edge
		lip.offset(0, 0.24)
		self.fill(skia.Op(g, lip, skia.PathOp.kDifference_PathOp), tones[0])
		k.restore()

	def word(self, s, y, size, tones, turns, p, o):
		wide = [len(GLYPHS[ch].split("|")[0]) for ch in s]
		x = 5 - (sum(wide) + 0.45 * (len(s) - 1)) * size / 2
		for q, ch in enumerate(s):
			hop = max(0.0, np.sin(TAU * (p * 2 - o - q * 0.07))) ** 8 * 0.24
			self.letter(ch, x, y - hop, size, turns[q], tones)
			x += (wide[q] + 0.45) * size

	def block(self, cx, cy, size, p):
		k = self.k
		k.save()
		k.translate(cx, cy)
		k.scale(size / 18, size / 18)
		k.translate(-9, -9)
		self.fill(box(0, 0, 18, 18), "#8a430a")
		self.fill(box(0, 17, 18, 18), "#5e2a04")
		self.fill(box(17, 0, 18, 18), "#6e3406")
		self.fill(box(1, 1, 17, 17), "#ffcd0a")
		for c in ((1, 1, 17, 2), (1, 1, 2, 17)):
			self.fill(box(*c), "#ffe45c")
		for c in ((1, 16, 17, 17), (16, 1, 17, 17), (14, 15, 16, 16), (15, 13, 16, 15)):
			self.fill(box(*c), "#f59a12")
		for x in (2.5, 14.5):
			for y in (2.5, 14.5):
				self.fill(box(x, y, x + 1, y + 1), "#7a3a08")
		ask = cells(ASK)
		for dx, dy, col in ((5.5, 4.5, "#e58a0c"), (4.5, 3.5, "#ffffff")):
			t = skia.Path(ask)
			t.offset(dx, dy)
			self.fill(t, col)
		k.clipPath(box(0, 0, 18, 18), True)
		x = -14 + 60 * p
		k.drawPath(poly((x, 0), (x + 3.2, 0), (x - 4.8, 18), (x - 8, 18)), skia.Paint(AntiAlias=True, Color=skia.Color(255, 250, 215, 120)))
		k.restore()

	def draw(self, i, p):
		self.frame_lines("#f2a81e", "#f2a81e")
		self.block(5, 5.15 + 0.2 * np.sin(TAU * p), 4.9, p)
		self.word("LUCKY", 9.0, 0.262, self.GOLD, (-3, 3, -3, 3, -2), p, 0.0)
		self.word("SMP", 11.75, 0.235, self.STEEL, (-3, 2, -2), p, 0.35)
		for x, y, o, r in ((1.6, 3.2, 0.0, 0.42), (8.5, 2.6, 0.3, 0.34), (8.45, 7.5, 0.65, 0.44), (1.55, 7.6, 0.85, 0.3), (1.8, 12.9, 0.45, 0.36), (8.3, 13.3, 0.15, 0.3)):
			on = max(0.0, np.sin(TAU * (p + o)))
			if on > 0.1:
				self.fill(star(x, y, r * on), "#fff0b8")


ART = {"booster2": Booster, "neon2": Neon, "lucky2": Lucky,
       **{f"staff2_{n}": partial(Staff, *c) for n, c in (
	("red", ("#c60f2a", "#ee243e")), ("green", ("#149a45", "#2fdc6a")), ("yellow", ("#d69a08", "#ffd02e")), ("orange", ("#cc4e08", "#ff7e22")),
	("purple", ("#6322c8", "#9a55ff")), ("blue", ("#1d4fd0", "#4486ff")), ("aqua", ("#0e9db4", "#30dcf2")), ("pink", ("#cf2f92", "#ff66c4")))}}
_READY = {}


def frame(name, i):
	if name not in _READY:
		_READY[name] = ART[name]()
	return _READY[name].frame(i)
