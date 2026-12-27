"""The second ten pixel art scenes; tools and rules are those of pixels.py. Importing this adds them to pixels.ART."""
import numpy as np

from pixels import (ART, BAYER, H, N, TAU, W, X, Y, Scene, box, c, cloud, disc, dot, light, line, mirror, mix, mount, poly, put, shift,
                    sky, sprite, stars)


def blob(a, x, y, rx, ry, cols, seed=0):
	"""A leafy or rocky clump: body, lit upper left, dark lower right, a few loose pixels."""
	m = disc(x, y, rx, ry)
	put(a, m, cols[0])
	put(a, m & ~shift(m, -1, -2), cols[2])
	put(a, m & ~shift(m, 1, 2), cols[1])
	r = np.random.RandomState(seed + int(x) * 7 + int(y))
	for _ in range(int(rx * 2)):
		px, py = int(x + r.randint(-rx, rx + 1)), int(y + r.randint(-ry, ry + 1))
		if 0 <= px < W and 0 <= py < H and m[py, px]:
			a[py, px] = c(cols[1] if py < y else cols[2])


def palm(a, x, y, tx, ty, s, col, hi, sway=0.0):
	"""Trunk from the foot to the crown and seven drooping fronds of length s."""
	tx += sway
	put(a, line((x, y), ((x + tx) / 2 + (x - tx) * 0.2, (y + ty) / 2), (tx, ty), w=2 if s > 6 else 1), col)
	for ang in (-3.1, -2.6, -2.05, -1.45, -0.95, -0.5, 0.0):
		pts = [(tx + np.cos(ang) * s * t, ty + np.sin(ang) * s * 0.75 * t + s * 0.6 * t * t + sway * t) for t in np.linspace(0, 1, 7)]
		put(a, line(*pts), col)
		if s > 6:
			put(a, line(*[(px, py + 1) for px, py in pts[1:6]]) | line(*[(px, py + 2) for px, py in pts[2:5]]), col)
			if hi:
				put(a, line(*pts[1:5]), hi)


class Outrun(Scene):
	"""A sports car on a neon road into a huge sun."""
	HOR = 66

	def setup(self, a):
		sky(a, ["#12082e", "#2a0f52", "#531a78", "#8f2590", "#d9368f", "#ff6a7a"], 0, 66)

	def move(self, a, i, p):
		h = self.HOR
		stars(a, 12, 60, 34, i, ("#ffffff", "#e0a8ff", "#8a55c0"))
		light(a, 40, 44, 38, "#ff5f9a", 0.35, 4)
		sun = disc(40, 44, 23) & (Y < h)
		v = np.clip((Y - 21) / 46, 0, 0.999) * 5
		for k, col in enumerate(("#fff08a", "#ffd45c", "#ffa64f", "#ff7462", "#ff4a86")):
			put(a, sun & (np.floor(v + (BAYER - 0.5) * 0.7).clip(0, 4) == k), col)
		for k in range(6):                                     # slits sink through the sun
			q = (k + p * 2) % 6 / 6
			y = 40 + 27 * q
			put(a, sun & (Y >= round(y)) & (Y < round(y) + 1 + int(q * 3)), mix("#8f2590", "#ff6a7a", q))
		r = np.random.RandomState(4)
		x = -1
		while x < W:                                           # skyline
			w, t = r.randint(4, 8), r.randint(5, 13) + int(abs(x - 38) * 0.32)
			put(a, box(x, h - t, w, t), "#1c0b40")
			put(a, box(x, h - t, w, 1) | box(x, h - t, 1, t), "#6a2c9c")
			for wy in range(h - t + 2, h - 1, 3):
				for wx in range(x + 2, x + w - 1, 2):
					if r.rand() < 0.45:
						dot(a, wx, wy, "#ff9ad0" if r.rand() < 0.5 else "#5fe8ff")
			x += w
		# ground with a running grid
		g = Y >= h
		put(a, g, "#170a38")
		d = np.maximum(Y - h + 1, 1).astype(float)
		z = 90 / d
		rows = np.floor(z * 0.9 + p * 6)
		seam = g & (rows != shift(rows, 0, 1)) & (Y > h)
		put(a, seam, "#a02cc0")
		for k in range(-14, 15):
			put(a, line((40 + k * 2.4, h), (40 + k * 22, H + 2)) & g, "#7a2ab0")
		put(a, box(0, h, W, 1), "#ff8ad8")
		road = g & (np.abs(X - 40) < 1.5 + d * 0.52)
		put(a, road, "#21143f")
		put(a, road & (rows % 2 == 0), "#271949")
		edge = road & (np.abs(X - 40) > 0.6 + d * 0.47)
		put(a, edge, "#5fe8ff")
		put(a, g & (np.abs(X - 40) < 0.4 + d * 0.014) & ((z * 0.9 + p * 6) % 2 < 1), "#ffe9a8")
		for k in range(3):                                     # palms rush past on both sides
			for s in (-1, 1):
				q = ((k + (0.5 if s > 0 else 0)) / 3 + p) % 1
				dd = 3 + 78 * q ** 2.6
				fx, fy, ph = 40 + s * (4 + dd * 0.72), h + dd, dd * 1.05
				if ph > 3:
					palm(a, fx, fy, fx - s * ph * 0.1, fy - ph, ph * 0.34, "#0c0522", None)
		self.car(a, 40, 107 + int(i % 8 == 3), i)

	def car(self, a, x, y, i):
		put(a, box(x - 17, y + 11, 35, 3), "#0b0420")
		put(a, box(x - 16, y + 6, 6, 7) | box(x + 11, y + 6, 6, 7), "#090312")
		put(a, poly((x - 9, y - 7), (x + 9, y - 7), (x + 13, y), (x - 13, y)), "#1a0c34")
		put(a, poly((x - 8, y - 6), (x + 8, y - 6), (x + 11, y - 1), (x - 11, y - 1)), "#4a2a80")
		put(a, poly((x - 7, y - 6), (x - 1, y - 6), (x - 5, y - 1), (x - 10, y - 1)), "#ff8ac0")
		put(a, box(x - 9, y - 8, 19, 1), "#ff6aa8")
		put(a, poly((x - 14, y), (x + 14, y), (x + 17, y + 3), (x + 17, y + 9), (x - 17, y + 9), (x - 17, y + 3)), "#d0265e")
		put(a, box(x - 14, y, 29, 1), "#ff9ab8")
		put(a, box(x - 16, y + 2, 33, 1), "#ff4a80")
		put(a, box(x - 17, y + 8, 35, 2), "#7a1550")
		put(a, box(x - 16, y - 3, 33, 1) | box(x - 13, y - 2, 2, 2) | box(x + 12, y - 2, 2, 2), "#d0265e")
		put(a, box(x - 16, y - 3, 33, 1), "#ff6aa8")
		put(a, box(x - 15, y + 4, 31, 3), "#2a0a2c")
		put(a, box(x - 14, y + 4, 9, 3) | box(x + 6, y + 4, 9, 3), "#ff3040")
		put(a, box(x - 14, y + 5, 9, 1) | box(x + 6, y + 5, 9, 1), "#ffc0a0")
		put(a, box(x - 4, y + 5, 9, 3), "#f4e8ff")
		put(a, box(x - 2, y + 6, 5, 1), "#5a3a80")
		for s in (-9, 9):
			put(a, box(x + s - 1, y + 10, 3, 1), "#c8b8e8")
			light(a, x + s, y + 6, 9, "#ff3040", 0.45, 3)
			if i % 6 < 3:
				dot(a, x + s, y + 11, "#7fe8ff")


class Titanic(Scene):
	"""The Titanic goes down by the bow, lights still on, a distress rocket above her."""
	SEA = 90

	def setup(self, a):
		sky(a, ["#050a20", "#08122e", "#0e2046", "#17345e", "#26507a"], 0, self.SEA)

	def berg(self, a):
		y = self.SEA
		put(a, poly((46, y), (50, y - 6), (55, y - 8), (59, y - 14), (63, y - 17), (68, y - 13), (73, y - 11), (80, y - 4), (80, y)), "#8ab4d4")
		put(a, poly((63, y - 17), (68, y - 13), (73, y - 11), (80, y - 4), (80, y), (66, y), (67, y - 6), (63, y - 11)), "#5684ac")
		put(a, line((46, y), (50, y - 6), (55, y - 8), (59, y - 14), (63, y - 17)), "#e0f2fa")

	def ship(self, a, i, dy, ang):
		co, si, x0, y0 = np.cos(ang), np.sin(ang), 13, self.SEA + 3 + dy
		dx, up = X - x0, y0 - Y
		u, v = dx * co + up * si, up * co - dx * si               # along the ship, up from the keel

		def spot(uu, vv, col):
			dot(a, x0 + uu * co - vv * si, y0 - uu * si - vv * co, col)

		for k, f in enumerate((8, 21, 34, 47)):                  # funnels with a slight rake
			q = u - f + (v - 17) * 0.06
			m = (q >= -0.2) & (q < 6.2) & (v > 16) & (v < 32)
			put(a, m, "#e8a848")
			put(a, m & (q > 3.8), "#b06c34")
			put(a, m & (q < 1.2), "#ffd080")
			put(a, m & (v > 27), "#1a1c2c")
			put(a, m & (v > 27) & (q < 1.2), "#4a5068")
		put(a, (np.abs(u - 61) < 0.6) & (v > 12) & (v < 36), "#c89058")     # mast
		put(a, (u > -30) & (u < 58) & (v >= 12) & (v < 15), "#e8ecf4")
		put(a, (u > -2) & (u < 54) & (v >= 15) & (v < 18), "#ffffff")
		put(a, (u > -30) & (u < 58) & (v >= 14.2) & (v < 15), "#a4b0c8")
		put(a, (u > 61) & (u < 68) & (v >= 12) & (v < 14), "#e8ecf4")
		keel = np.where(u > 58, (u - 58) * 0.62, 0)
		hull = (u > -30) & (u < 73 + (v - 12) * 0.25) & (v >= keel) & (v < 12)
		put(a, hull, "#20263c")
		put(a, hull & (v < 3.4 + keel * 0.2), "#a83438")
		put(a, hull & (v < 1.2 + keel), "#74242e")
		put(a, hull & (v >= 11), "#f0d890")
		put(a, hull & (v >= 8.6) & (v < 9.4), "#3c4664")
		put(a, (u > 61) & (u < 65) & (v > -1.5) & (v < keel), "#74242e")      # rudder
		put(a, (np.abs(u - 58.5) < 0.8) & (np.abs(v + 0.6) < 3.2), "#e0a850")   # propeller
		r = np.random.RandomState(6)
		dim = i in (20, 21, 24)                                 # the lights flicker
		for vv, a0, a1, step in ((16, 1, 53, 3.4), (10, 2, 70, 3.4), (6.6, 4, 66, 4.5)):
			for uu in np.arange(a0, a1, step):
				if r.rand() < 0.88:
					spot(uu, vv, "#8a6a4c" if dim else "#ffd86c" if vv < 12 else "#e89a38")

	def move(self, a, i, p):
		sea, t = self.SEA, TAU * p
		stars(a, 44, 130, 84, i, ("#ffffff", "#b4c8f0", "#5470a4"))
		rx, ry = 58, 18                                          # distress rocket
		if 2 <= i < 12:
			q = (i - 2) / 10
			for k in range(9):
				y = 60 - (60 - ry) * q + k * 1.6
				if y < 60:
					dot(a, rx - 6 * (y - ry) / 42, y, mix("#fff4c8", "#8a5a48", k / 8))
		elif 12 <= i < 32:
			q = (i - 12) / 20
			light(a, rx, ry, 30, "#ffe8c0", 0.55 * (1 - q), 4)
			for k in range(14):
				w = TAU * k / 14
				d = (6 + 6 * (k % 2)) * (1 - (1 - q) ** 3)
				x, y = rx + d * np.cos(w), ry + d * np.sin(w) + 9 * q * q
				if q < 0.75 or (i + k) % 3:
					dot(a, x, y, mix("#ffffff", "#e88848", q))
					if q < 0.5:
						dot(a, x - np.cos(w), y - np.sin(w), "#ffd890")
		self.berg(a)
		ang, dy = np.radians(28), round(0.9 * np.sin(t))
		co, si = np.cos(ang), np.sin(ang)
		for f in (8, 21, 34):                                  # smoke; the fourth funnel was for air only
			sx, sy = 13 + (f + 2) * co - 33 * si, sea + 3 - (f + 2) * si - 33 * co
			for k in range(6):
				q = (k + p * 2) / 6 % 1
				if q < 0.9:
					put(a, disc(round(sx - 14 * q - 3 * q * q), round(sy - 13 * q), 1 + 2.6 * q * (1.3 - q)), mix("#4a5474", "#142444", q))
		self.ship(a, i, dy, ang)
		mirror(a, sea, i, "#0a2444", 0.72)
		put(a, box(0, sea, W, 1), "#2c5c84")
		for k in range(34):                                    # foam where she goes under
			r = np.random.RandomState(k)
			q = (r.rand() + p * 2) % 1
			x = 9 + r.randint(-9, 24)
			dot(a, x, sea + 1 - 3.2 * np.sin(np.pi * q) * r.rand(), "#e8f8ff" if k % 2 else "#94c4dc")
		put(a, box(0, sea, 32, 1) & ((X + i // 3) % 7 < 5), "#d4ecf8")
		for x, y, w, h in ((6, 104, 11, 3), (66, 100, 9, 2), (60, 121, 15, 4), (22, 123, 7, 2)):   # ice floes
			y += round(0.6 * np.sin(t + x))
			put(a, box(x, y, w, h) | box(x + 2, y - 1, w - 4, 1), "#6c9cc0")
			put(a, box(x + 1, y - 1, w - 3, max(1, h - 1)), "#d8eef8")
		for x, y, ph in ((30, 111, 0), (52, 105, 2)):             # lifeboats with a lantern
			y += round(0.7 * np.sin(t + ph))
			light(a, x + 11, y - 3, 7, "#ffc860", 0.5, 3)
			put(a, box(x, y, 13, 1) | box(x + 1, y + 1, 11, 1) | box(x + 2, y + 2, 9, 1), "#f4ecdc")
			put(a, box(x + 1, y + 1, 11, 1) | box(x + 2, y + 2, 9, 1), "#a87850")
			for k in range(3):
				put(a, box(x + 2 + 3 * k, y - 2, 2, 2), ("#38466c", "#6c3c4c", "#3c5c5c")[k])
				dot(a, x + 2 + 3 * k, y - 3, "#e8b890")
			put(a, box(x + 11, y - 4, 1, 4), "#5c4038")
			put(a, box(x + 11, y - 4, 1, 2), "#ffe080")


class Lofi(Scene):
	"""A desk by the window on a rainy night in the city."""

	def setup(self, a):
		put(a, Y >= 0, "#3a2650")
		for x in range(0, W, 8):
			put(a, box(x, 0, 1, 92), "#432d5c")
		# window opening is painted per frame; frame, sill, curtain here
		put(a, box(0, 92, W, 3), "#2a1a3e")

	def move(self, a, i, p):
		win = box(15, 10, 52, 52)
		b = a.copy()
		sky(b, ["#0f1238", "#1b1c54", "#33296f", "#5a3a86", "#8f4f94"], 10, 62)
		put(b, disc(54, 20, 6), "#ffe2a8")
		put(b, disc(54, 20, 6) & disc(52, 18, 6), "#fff4d4")
		r = np.random.RandomState(9)
		for layer, (col, rim, y0) in enumerate((("#2f2768", "#4a3a88", 30), ("#1c1a4a", "#3b3478", 40))):
			x = 13 + layer * 2
			while x < 68:
				w, t = r.randint(5, 10), y0 + r.randint(-6, 8)
				put(b, box(x, t, w, 62 - t), col)
				put(b, box(x, t, w, 1), rim)
				for wy in range(t + 3, 61, 3):
					for wx in range(x + 1, x + w - 1, 2):
						q, ph = r.rand(), r.randint(N)
						if q < 0.42 and not (q < 0.05 and (i + ph) % N < 20):
							dot(b, wx, wy, "#ffd37a" if q < 0.3 else "#ff8fb8" if q < 0.36 else "#7fe0ff")
				x += w + layer
		put(b, box(28, 34, 1, 6), "#1c1a4a")
		dot(b, 28, 33, "#ff5a6a" if i % 24 < 12 else "#7a2c50")
		for k in range(26):                                    # rain and drops on the glass
			x0, y0 = r.randint(15, 70), r.randint(60)
			y = 8 + (y0 + i * 5) % 60
			put(b, line((x0, y), (x0 - 1, y + 3)), "#8fa0e0")
		for k in range(12):
			x0, y0 = r.randint(16, 66), r.randint(52)
			y = 10 + (y0 + 52 * p * (1 + k % 2)) % 52
			put(b, box(x0, int(y), 1, 2), "#d0dcff")
		a[win] = b[win]
		put(a, box(13, 8, 56, 56) & ~win, "#8a5a50")
		put(a, box(13, 8, 56, 1) | box(13, 8, 1, 56), "#c08a68")
		put(a, box(40, 10, 2, 52) | box(15, 34, 52, 2), "#8a5a50")
		put(a, box(40, 10, 1, 52) | box(15, 34, 52, 1), "#c08a68")
		put(a, box(10, 63, 62, 3), "#a8705a")
		put(a, box(10, 63, 62, 1), "#e0a880")
		# fairy lights
		for k in range(10):
			x = 2 + k * 8.6
			y = 3 + 3 * np.sin(np.pi * ((k * 0.5) % 1))
			put(a, line((x, y), (x + 8.6, 3 + 3 * np.sin(np.pi * (((k + 1) * 0.5) % 1)))), "#1e1230")
			on = (i // 12 + k) % 4 != 0
			col = ("#ffd36a", "#ff7f9f", "#7fe0ff")[k % 3]
			put(a, box(int(x), int(y) + 1, 2, 2), col if on else mix(col, "#3a2650", 0.6))
			if on:
				light(a, x + 0.5, y + 2, 5, col, 0.35, 2)
		# poster, shelf
		put(a, box(2, 22, 9, 13), "#f0d8c0")
		put(a, box(3, 23, 7, 11), "#e0607a")
		put(a, disc(6, 28, 2), "#ffe0a0")
		put(a, box(3, 31, 7, 3), "#5a2c60")
		put(a, box(70, 38, 10, 2), "#a8705a")
		for k, (h, col) in enumerate(((8, "#e0607a"), (10, "#5fb0c0"), (7, "#ffd36a"))):
			put(a, box(70 + k * 2, 38 - h, 2, h), col)
			put(a, box(70 + k * 2, 38 - h, 1, h), mix(col, "#ffffff", 0.3))
		put(a, box(76, 35, 4, 3) | box(75, 34, 5, 1), "#c0604a")    # potted cactus
		put(a, box(75, 34, 5, 1), "#e88a68")
		put(a, box(76, 28, 3, 6) | box(77, 27, 1, 1), "#4f9e6a")
		put(a, box(76, 28, 1, 6), "#8fd98a")
		put(a, box(77, 26, 1, 1), "#ff8fb8")
		# cat on the sill, tail and ears move
		cx, cy = 24, 63
		put(a, disc(cx, cy - 4, 5, 4) | disc(cx + 5, cy - 8, 3), "#1a1228")
		put(a, box(cx + 3, cy - 13, 1, 3) | box(cx + 7, cy - 13 + (i % 24 < 3), 1, 3), "#1a1228")
		put(a, box(cx + 4, cy - 12, 1, 1), "#1a1228")
		if not 30 <= i < 33:
			dot(a, cx + 4, cy - 8, "#ffe070")
			dot(a, cx + 7, cy - 8, "#ffe070")
		sw = np.sin(TAU * 2 * p)
		put(a, line((cx - 4, cy - 2), (cx - 7, cy + 3), (cx - 7 + 2 * sw, cy + 9), (cx - 5 + 4 * sw, cy + 12), w=2), "#1a1228")
		# desk
		put(a, box(0, 96, W, 6), "#b87452")
		put(a, box(0, 96, W, 1), "#f0b080")
		put(a, box(0, 101, W, 1), "#6a3a3c")
		put(a, box(0, 102, W, 26), "#7a4644")
		put(a, box(0, 102, W, 2), "#54303a")
		for x in (4, 56):
			for y in (106, 117):
				put(a, box(x, y, 20, 9), "#8f5650")
				put(a, box(x, y, 20, 1), "#b87452")
				put(a, box(x, y + 8, 20, 1), "#54303a")
				put(a, box(x + 8, y + 3, 4, 1), "#ffd36a")
		put(a, box(27, 104, 26, 24), "#2e1b38")
		# monitor with a little running editor
		put(a, box(24, 70, 34, 22), "#191428")
		put(a, box(24, 70, 34, 1), "#4a4064")
		put(a, box(26, 72, 30, 18), "#23305a")
		put(a, box(26, 72, 30, 2), "#4a62a0")
		for k in range(7):
			w = (9, 16, 13, 6, 18, 11, 15)[k]
			n = min(w, max(0, i * 2 - k * 11)) if i < 44 else w if i < 46 else 0
			put(a, box(28 + (k % 3) * 2, 75 + k * 2, n, 1), ("#7fe0ff", "#ff8fb8", "#ffd36a", "#8fd98a")[k % 4])
		put(a, box(38, 92, 6, 3) | box(34, 95, 14, 1), "#191428")
		light(a, 41, 84, 26, "#6a8aff", 0.18, 3)
		put(a, box(30, 98, 21, 2), "#e8dcf0")
		for x in range(31, 50, 2):
			dot(a, x, 98, "#9a8ab8")
		# lamp
		put(a, box(65, 94, 9, 2), "#2a1a3e")
		put(a, line((69, 94), (73, 84), (66, 76)), "#e0607a")
		put(a, poly((60, 81), (64, 74), (68, 76), (69, 82)), "#e0607a")
		put(a, line((60, 81), (64, 74), (68, 76)), "#ff9fae")
		put(a, box(61, 82, 8, 1), "#fff3c0")
		light(a, 64, 92, 17, "#ffd070", 0.45, 4, 13)
		# mug with steam, books
		put(a, box(12, 90, 6, 6), "#f0e4f4")
		put(a, box(17, 90, 1, 6), "#b8a4cc")
		put(a, box(18, 91, 2, 1) | box(19, 92, 1, 2) | box(18, 94, 2, 1), "#f0e4f4")
		put(a, box(13, 92, 3, 2), "#e0607a")
		for k in range(8):
			q = k / 8
			if (k + i // 4) % 4:
				dot(a, 14 + 1.6 * np.sin(k * 0.9 - TAU * 2 * p), 88 - k * 1.5, mix("#d8c8e8", "#3a2650", q))
		put(a, box(1, 93, 10, 3), "#5fb0c0")
		put(a, box(2, 90, 8, 3), "#ffb050")
		put(a, box(1, 95, 10, 1), "#38708a")
		put(a, box(2, 92, 8, 1), "#c0703a")


class Samurai(Scene):
	"""A swordsman under a red maple waits in the wind."""

	def setup(self, a):
		sky(a, ["#f6d9a8", "#f9e3b8", "#fbecc9", "#fbf1d8"], 0, 100)
		sun = disc(47, 50, 24)
		put(a, sun, "#e8463a")
		put(a, sun & ~disc(49, 52, 24), "#f4705a")
		mount(a, 14, 70, 112, 34, 40, ("#c8b8a0", "#aea294"), 5)
		mount(a, 70, 64, 112, 38, 30, ("#c8b8a0", "#aea294"), 8)
		for y in (80, 88, 95):
			put(a, (np.abs(Y - y - 1.5 * np.sin(X * 0.1 + y)) < 2.2) & (BAYER > 0.35), "#f3e4c4")
		hill = Y >= 104 + 7 * np.sin((X + 14) * 0.035 + 2.4)
		put(a, hill, "#4a3a3c")
		put(a, hill & ~shift(hill, 0, 2), "#7a5a48")
		put(a, hill & shift(hill, 0, 11) & (BAYER > 0.4), "#33282e")
		put(a, hill & shift(hill, 0, 17), "#33282e")
		# maple
		put(a, line((6, 110), (9, 92), (7, 76), (13, 60), (11, 42), w=5), "#2e2024")
		put(a, line((9, 74), (20, 60), (31, 54), w=3) | line((12, 58), (24, 42), (34, 34), w=3) | line((11, 48), (3, 34), w=3), "#2e2024")
		put(a, line((4, 108), (7, 92), (5, 76), (11, 60)), "#6a4a42")
		put(a, line((4, 110), (0, 114)) | line((8, 108), (15, 111)), "#2e2024")
		for x, y, rx, ry in ((4, 26, 12, 8), (18, 18, 13, 9), (34, 26, 12, 7), (10, 38, 11, 6), (29, 40, 10, 5), (41, 34, 7, 4), (32, 54, 8, 4), (2, 12, 11, 8), (26, 8, 12, 7), (21, 30, 10, 6), (42, 16, 8, 5)):
			blob(a, x, y, rx, ry, ("#c9302f", "#ee5a3c", "#8a1c30"), 2)

	def move(self, a, i, p):
		for k in range(3):                                     # cranes
			x, y = (30 + k * 9 + 126 * p) % 126 - 20, 26 + k * 5 % 9 + 2 * np.sin(TAU * p + k)
			w = round(2 * np.sin(TAU * 4 * p + k))
			put(a, line((x - 4, y - w), (x, y), (x + 4, y - w)), "#5a4a4c")
		# the man
		x, y = 49, 73
		s = np.sin(TAU * 2 * p)
		dark, mid, hi = "#1c1a28", "#2f3048", "#575a7c"
		for k in range(15):                                    # scarf in the wind
			yy = y + 9 + k * 0.12 + 1.8 * np.sin(k * 0.55 - TAU * 3 * p) * k / 9
			put(a, box(x + 3 + k, int(round(yy)), 1, 3 if k < 11 else 2), "#d6322f" if k % 5 else "#a8202c")
		put(a, poly((x - 5, y + 10), (x + 5, y + 10), (x + 7, y + 21), (x + 9 + s, y + 33), (x - 8, y + 33), (x - 6, y + 20)), mid)
		put(a, poly((x + 1, y + 11), (x + 5, y + 10), (x + 7, y + 21), (x + 9 + s, y + 33), (x + 2, y + 33)), dark)
		put(a, line((x - 5, y + 11), (x - 6, y + 20), (x - 8, y + 33)), hi)
		for d in (-3, 0, 4):
			put(a, line((x + d * 0.5, y + 23), (x + d, y + 33)), dark)
		put(a, box(x - 6, y + 20, 13, 2), "#d6322f")
		put(a, poly((x - 5, y + 10), (x - 9, y + 18), (x - 6, y + 22), (x - 3, y + 15)), mid)
		put(a, line((x - 5, y + 10), (x - 9, y + 18)), hi)
		put(a, box(x - 8, y + 19, 2, 2), "#e8b890")
		put(a, line((x - 12, y + 18), (x + 13, y + 27)), "#0f0e18")   # sheathed sword
		put(a, line((x - 13, y + 17), (x - 8, y + 19)), "#c9a24a")
		put(a, box(x - 8, y + 18, 1, 3), "#ffe08a")
		put(a, box(x - 2, y + 5, 5, 5), "#e8b890")
		put(a, box(x + 1, y + 5, 2, 5), "#b07a60")
		put(a, box(x - 3, y + 8, 7, 3), "#d6322f")
		put(a, poly((x - 11, y + 5), (x, y - 2), (x + 11, y + 5)), "#d9b070")   # straw hat
		put(a, poly((x + 1, y - 1), (x + 11, y + 5), (x + 2, y + 5)), "#a87c4a")
		put(a, line((x - 10, y + 4), (x, y - 2)), "#f6dc9c")
		put(a, box(x - 10, y + 5, 21, 1), "#6a4a36")
		put(a, box(x - 6, y + 34, 5, 1) | box(x + 3, y + 34, 5, 1), "#1c1a28")
		r = np.random.RandomState(6)
		for x in range(0, W, 1):                               # grass
			h, y = r.randint(3, 11), r.randint(114, 131)
			bend = (2.2 + 1.3 * np.sin(TAU * 2 * p - x * 0.13)) * h / 8
			put(a, line((x, y), (x + bend * 0.4, y - h * 0.6), (x + bend, y - h)), ("#d99a4a", "#a8663a", "#e8b860", "#7a4a34")[r.randint(4)])
		for k in range(30):                                    # leaves cross with the wind
			x0, y0, m = r.randint(110), r.randint(16, 120), 1 + (k % 4 == 0)
			q = (x0 / 110 + m * p) % 1
			x, y = q * 110 - 15, y0 + 14 * q + 3 * np.sin(TAU * q * 3 + k)
			col = ("#c9302f", "#ee5a3c", "#8a1c30")[k % 3]
			dot(a, x, y, col)
			dot(a, x + 1, y + ((i // 3 + k) % 3 - 1), col)
			if k % 3 == 0:
				dot(a, x, y + 1, col)


class Balloons(Scene):
	"""Hot air balloons over a red canyon in the morning."""

	def setup(self, a):
		sky(a, ["#5fa8dc", "#86c4e8", "#b4dcea", "#e4ead8", "#ffe2b0", "#ffcf90"], 0, 92)
		cloud(a, [(4, 18, 5), (12, 15, 6), (21, 18, 4)], 20, ("#f4f8f4", "#ffffff", "#cfe4ec"))
		cloud(a, [(60, 60, 4), (68, 57, 5), (76, 59, 5)], 62, ("#fff0d8", "#fffaf0", "#f4d4b0"))
		cloud(a, [(4, 66, 3), (10, 64, 4), (16, 66, 3)], 68, ("#fff0d8", "#fffaf0", "#f4d4b0"))
		self.mesa(a, ((0, 84), (6, 78), (20, 78), (24, 84), (30, 86), (34, 92), (0, 92)), "#dca08a", "#c98a80", 88)
		self.mesa(a, ((46, 88), (50, 80), (68, 79), (72, 84), (80, 84), (80, 94), (44, 94)), "#dca08a", "#c98a80", 90)
		put(a, Y >= 90, "#d08a62")
		put(a, (Y >= 90) & (Y < 94) & (BAYER > 0.5), "#e8b080")
		self.mesa(a, ((-1, 128), (-1, 84), (9, 85), (13, 90), (19, 92), (22, 100), (28, 103), (30, 114), (35, 128)), "#d9643c", "#a03c34", 86)
		self.mesa(a, ((81, 128), (81, 86), (71, 87), (67, 94), (61, 96), (58, 105), (53, 108), (51, 118), (46, 128)), "#c9563a", "#8f3434", 88)
		for y in range(94, H):                                 # river
			m, w = 41 + 6 * np.sin((y - 94) * 0.16), 1 + (y - 94) * 0.17
			put(a, box(int(m - w) - 1, y, int(2 * w) + 3, 1), "#a85a40")
			put(a, box(int(m - w), y, int(2 * w) + 1, 1), "#4fa8c4" if y < 112 else "#3a8cb4")
		for x, y, h in ((9, 85, 7), (72, 87, 8)):
			put(a, box(x, y - h, 2, h) | box(x - 2, y - h + 3, 1, 3) | box(x - 2, y - h + 5, 2, 1) | box(x + 3, y - h + 2, 1, 3) | box(x + 2, y - h + 4, 2, 1), "#4a7a4a")
			put(a, box(x, y - h, 1, h), "#7fae5a")

	def mesa(self, a, pts, lit, dark, y0):
		m = poly(*pts)
		put(a, m, lit)
		w = np.floor((Y - y0) + 0.8 * np.sin(X * 0.4) + 0.6 * np.sin(X * 0.13 + 2))
		for k, col in ((0, mix(lit, "#ffe2b0", 0.55)), (6, mix(lit, dark, 0.35)), (7, mix(lit, dark, 0.35)), (11, dark)):
			put(a, m & (w % 13 == k), col)
		r = np.random.RandomState(int(y0) + len(pts))
		ys, xs = np.nonzero(m)
		for _ in range(len(ys) // 60):
			q = r.randint(len(ys))
			put(a, box(xs[q], ys[q], 1, r.randint(4, 11)) & m, dark)
		put(a, m & ~shift(m, 0, 1), "#ffd9a0")

	def balloon(self, a, x, y, r, cols, i, fire):
		"""Round crown, soft taper to a narrow mouth, mirrored stripes. cols: stripe, stripe, their shaded sides."""
		x, y = round(x), round(y)
		t = (Y - y) / r
		low = np.clip(t / 1.3, 0, 1)
		half = r * np.where(t < 0, np.sqrt(np.clip(1 - t * t, 0, 1)), 0.24 + 0.76 * (0.5 + 0.5 * np.cos(np.pi * low ** 1.25)))
		m = (np.abs(X - x) <= np.round(half)) & (t >= -1) & (t <= 1.3)
		u = (X - x) / np.maximum(half + 0.5, 1)
		k = np.round(np.arcsin(np.clip(u, -1, 1)) / (np.pi / 2) * (3 if r > 8 else 2)).astype(int)
		for q in range(-3, 4):
			put(a, m & (k == q), cols[q % 2 + (2 if q >= (2 if r > 8 else 1) else 0)])
		if r > 5:
			put(a, m & (k == -1) & (t < -0.25) & (t > -0.75), mix(cols[1], "#ffffff", 0.7))
			put(a, m & (t > 1.3 - 1.2 / r), cols[2])
		b, bw = round(y + r * 1.3), max(1, round(r * 0.2))
		g = 3 if r > 8 else 2 if r > 5 else 1
		put(a, box(x - bw, b, 1, g + 1) | box(x + bw, b, 1, g + 1), "#6a4438")
		if fire and r > 8:
			put(a, box(x, b, 1, 2), "#ffe070")
		put(a, box(x - bw, b + g, 2 * bw + 1, max(2, bw + 1)), "#a86a3c")
		put(a, box(x - bw, b + g, 2 * bw + 1, 1), "#e0a868")

	def move(self, a, i, p):
		for k in range(12):                                    # river glitter
			q = (k / 12 + p) % 1
			y = 95 + int(q * 32)
			dot(a, 41 + 6 * np.sin((y - 94) * 0.16) + (k % 3 - 1) * (y - 94) * 0.09, y, "#d8f4f4")
		t = TAU * p
		for k, (x, y, r, cols, ph) in enumerate(((67, 24, 5, ("#f0b43c", "#fff0cc", "#c07c2c", "#dcc4a0"), 0.4), (30, 74, 3, ("#8a64c0", "#f0e4f8", "#64449a", "#c8b4dc"), 2.0), (51, 68, 3, ("#e0504a", "#fff0d8", "#a83440", "#dcc0b0"), 1.0),
		                                         (12, 48, 7, ("#2f98a4", "#f8f0dc", "#1f6a80", "#ccd0c8"), 3.4), (64, 54, 6, ("#f08a3a", "#fff0d8", "#b85a30", "#dcc4a8"), 5.0), (39, 27, 16, ("#dc3a40", "#fff4e0", "#a02840", "#d8c4bc"), 0.0))):
			self.balloon(a, x + 1.6 * np.sin(t + ph), y + 2.4 * np.sin(t + ph * 1.7), r, cols, i, (i + k * 13) % 24 < 9)
		for k in range(4):                                     # birds
			x, y = (k * 6 + 110 * p) % 110 - 15, 80 + (k % 2) * 3 - 8 * p + 4 * np.sin(np.pi * p)
			w = (i // 3 + k) % 2
			put(a, line((x - 2, y - w), (x, y), (x + 2, y - w)), "#6a3a3c")


class Skyland(Scene):
	"""A floating island with a cottage, its brook falls into the clouds."""

	def setup(self, a):
		sky(a, ["#3f7fd0", "#62a4e4", "#8cc6f0", "#b8def4", "#f4e4d4", "#ffd0b8"], 0, 118)
		cloud(a, [(58, 13, 4), (66, 10, 6), (74, 13, 4)], 15, ("#e4f2fc", "#ffffff", "#b4d4ee"))

	def island(self, a, x, y, w, h, seed):
		"""Grass top at y, rock tapering down to y + h."""
		r = np.random.RandomState(seed)
		n = 7 if w > 12 else 3
		under = [(x + w * np.cos(np.pi * k / n), y + h * np.sin(np.pi * k / n) ** 1.3 * (1 if k % 2 else 0.8)) for k in range(n + 1)]
		m = poly(*under)
		put(a, m, "#a8806c")
		put(a, m & (X > x + w * 0.15 + 2 * np.sin(Y * 0.7)), "#7c5a5c")
		put(a, m & (X > x + w * 0.55 + 2 * np.sin(Y * 0.9)), "#5a4050")
		put(a, m & ~shift(m, 2, 0), "#d0a888")
		for _ in range(int(w * h / 28)):
			px, py = int(x + r.uniform(-w, w)), int(y + r.uniform(3, h))
			put(a, box(px, py, r.randint(2, 5), 1) & m, "#5a4050")
			put(a, box(px, py - 1, 2, 1) & m & (X < x + w * 0.2), "#d0a888")
		g = disc(x, y, w + 1, max(2, w * 0.17))
		put(a, g, "#6cc04e")
		put(a, g & (Y < y), "#9ade62")
		edge = np.array([2 + (k * 7 + seed) % 4 for k in range(W)])
		lip = (Y > y) & (Y <= y + edge[X] + w * 0.17 * np.sqrt(np.clip(1 - ((X - x) / (w + 1)) ** 2, 0, 1)) - 1) & (np.abs(X - x) <= w)
		put(a, lip, "#4a9c48")
		put(a, lip & ~shift(lip, 0, -1), "#2f7444")

	def move(self, a, i, p):
		s = np.sin(TAU * p)
		self.puffs(a, p, 100, 12, ("#f8dcd4", "#fff4ec", "#e8b8c0"))
		b = round(1.2 * np.sin(TAU * p + 4))
		self.island(a, 70, 46 + b, 7, 9, 8)
		b = round(1.5 * s)
		y = 66 + b
		self.island(a, 39, y, 30, 40, 3)
		# brook and fall
		put(a, poly((50, y - 3), (54, y - 3), (57, y), (57, y + 5), (52, y + 5), (52, y + 1)), "#6fd0f0")
		for x in range(52, 58):
			for yy in range(y + 3, 118):
				k = (yy - i * 2 + (x * 5) % 12) % 12
				if BAYER[yy, x] > (yy - 96) / 22:
					a[yy, x] = c("#ffffff" if k < 4 else "#c4f0fc" if k < 8 else "#7fcdee")
		# tree
		put(a, line((20, y), (21, y - 9), (19, y - 18), w=4) | line((21, y - 10), (28, y - 18), w=2), "#6a4438")
		put(a, line((19, y), (20, y - 9), (18, y - 16)), "#a87454")
		for k, (x, yy, rx, ry) in enumerate(((13, 21, 8, 6), (27, 21, 8, 6), (20, 27, 11, 8), (15, 33, 6, 5), (25, 34, 6, 4))):
			blob(a, x + round(0.6 * np.sin(TAU * p + k)), y - yy, rx, ry, ("#f08ab4", "#ffc4d8", "#c05a90"), 4)
		# cottage
		put(a, box(35, y - 11, 15, 12), "#f8ecd4")
		put(a, box(45, y - 11, 5, 12), "#d0b8a8")
		put(a, box(35, y - 11, 1, 12) | box(44, y - 11, 1, 12) | box(35, y - 6, 15, 1), "#8a5a44")
		put(a, poly((32, y - 11), (37, y - 20), (48, y - 20), (52, y - 11)), "#d8503f")
		put(a, line((32, y - 11), (37, y - 20), (48, y - 20)), "#ff9a78")
		for q in (-17, -14):
			put(a, box(35, y + q, 15, 1), "#a83440")
		put(a, box(32, y - 11, 21, 1), "#8a2c3c")
		put(a, box(45, y - 24, 3, 6), "#b08478")
		put(a, box(45, y - 24, 3, 1), "#e8c4b0")
		put(a, box(38, y - 6, 4, 7), "#7a4a38")
		dot(a, 41, y - 3, "#ffe07a")
		put(a, box(46, y - 9, 3, 3), "#ffe07a")
		for k in range(4):                                     # chimney smoke
			q = (k / 4 + p) % 1
			put(a, disc(round(47 + 9 * q), round(y - 26 - 17 * q), 2.6 * np.sin(np.pi * min(1, q + 0.2))), "#ffffff")
		for k in range(9):                                     # fence and flowers
			x = 12 + k * 7
			dot(a, x, y + 2 + k % 2, ("#fff4a0", "#ffffff", "#ff8ab0")[k % 3])
		for k in range(4):
			put(a, box(60 + k * 2, y - 3, 1, 3), "#e8c4a0")
		put(a, box(59, y - 2, 9, 1), "#e8c4a0")
		for k in range(3):                                     # birds
			t = TAU * p + k * 0.5
			x, yy, w = 44 + 30 * np.cos(t), 26 + 8 * np.sin(t) + k * 2, round(1.4 * np.sin(TAU * 6 * p + k))
			put(a, line((x - 2, yy - w), (x, yy), (x + 2, yy - w)), "#ffffff")
		r = np.random.RandomState(4)
		for k in range(10):                                    # petals
			q = (p + r.rand()) % 1
			dot(a, 14 + r.randint(16) + 34 * q + 2 * np.sin(q * 9), 46 + 62 * q, "#ffc4d8" if k % 2 else "#f08ab4")
		self.puffs(a, p, 116, 5, ("#fff0e8", "#ffffff", "#f4c8cc"))
		self.puffs(a, -p, 128, 2, ("#ffffff", "#ffffff", "#f8dcdc"))

	def puffs(self, a, p, y0, seed, cols):
		"""A bank of cloud that drifts once round per loop."""
		r = np.random.RandomState(seed)
		m = np.zeros((H, W), bool)
		for k in range(8):
			x, ry = k * 14 + r.randint(-3, 4), r.randint(5, 10)
			q = (x + 112 * p) % 112 - 16
			m |= disc(round(q), y0 + r.randint(0, 4), ry + 2, ry)
		m |= Y > y0 + 4
		put(a, m, cols[0])
		put(a, m & ~shift(m, 1, 2), cols[1])
		put(a, m & shift(m, 0, 9), cols[2])


class Glowwood(Scene):
	"""Giant glowing mushrooms, one of them with a door."""

	def setup(self, a):
		sky(a, ["#04121c", "#06202c", "#08323c", "#0c4a4c", "#126458"], 0, 112)
		r = np.random.RandomState(2)
		for x, w, col in ((4, 7, "#072a34"), (22, 4, "#083840"), (34, 3, "#0a444a"), (50, 4, "#083840"), (62, 3, "#0a444a"), (74, 8, "#072a34")):
			for y in range(0, 108):
				o = round(1.2 * np.sin(y * 0.08 + x))
				put(a, box(x - w // 2 + o, y, w, 1), col)
			for _ in range(3):
				y = r.randint(10, 70)
				s = r.choice((-1, 1))
				put(a, line((x, y), (x + s * 8, y - 6), (x + s * 13, y - 14), w=2 if w > 5 else 1), col)
		for x, y, q in ((6, 0, 12), (24, -3, 11), (44, -4, 12), (62, -2, 11), (78, 1, 12)):
			blob(a, x, y, q, q * 0.7, ("#06222c", "#0c3a40", "#041620"), 5)

	def shroom(self, a, x, y, w, h, stem, cols, glow, spots, seed):
		"""x, y = foot; w, h = half width and height of the cap; stem = its length."""
		body, hi, lo, dotc = cols
		sw = max(1, w * 0.26)
		for q in range(stem + 1):
			t = q / stem
			ww = sw * (0.75 + 0.5 * (1 - t) ** 2)
			o = round(1.5 * np.sin(t * 2.6 + seed) * (stem > 16))
			put(a, (np.abs(X - x - o) <= ww) & (Y == y - q), "#cfe0c0")
			put(a, (X - x - o > ww * 0.3) & (X - x - o <= ww) & (Y == y - q), "#8aa894")
		o = round(1.5 * np.sin(2.6 + seed) * (stem > 16))
		top = y - stem
		cap = (((X - x - o) / (w + 0.4)) ** 2 + ((Y - top) / (h + 0.4)) ** 2 <= 1) & (Y <= top)
		under = (((X - x - o) / (w + 0.4)) ** 2 + ((Y - top) / (h * 0.3 + 0.4)) ** 2 <= 1) & (Y >= top)
		put(a, under, mix(glow, "#ffffff", 0.35))
		put(a, under & ((X - x - o) % 3 == 0), mix(glow, lo, 0.4))
		put(a, cap, body)
		put(a, cap & ~shift(cap, -2, -2) & (X > x), lo)
		put(a, cap & (Y > top - h * 0.28) & (BAYER > 0.5), lo)
		put(a, cap & ~shift(cap, 1, 1), hi)
		for dx, dy, r in spots:
			put(a, disc(x + o + dx * w, top - dy * h, r, r * 0.7) & cap, dotc)
		return x + o, top

	def move(self, a, i, p):
		for k, (x, w) in enumerate(((20, 8), (46, 11), (66, 6))):  # moonlight between the trunks
			m = (X > x + (60 - Y) * 0.25) & (X < x + w + (60 - Y) * 0.25) & (Y < 100) & (BAYER > 0.45 + 0.1 * np.sin(TAU * p + k))
			a[m] = np.round(a[m] + (c("#7fffd0").astype(float) - a[m]) * 0.13).astype(np.uint8)
		g = 0.42 + 0.08 * np.sin(TAU * p)
		g2 = 0.42 + 0.08 * np.sin(TAU * p + 2.2)
		teal = ("#1fa8a0", "#8ffce0", "#0f6470", "#d8fff0")
		pink = ("#c23a8c", "#ff9ad0", "#6e2068", "#ffe0f0")
		self.shroom(a, 9, 104, 9, 6, 34, teal, "#5ff0d0", ((-0.4, 0.4, 1), (0.3, 0.6, 1)), 1)
		light(a, 10, 74, 16, "#5ff0d0", g2 * 0.8, 4)
		self.shroom(a, 71, 106, 10, 7, 46, pink, "#ff8ad0", ((-0.5, 0.3, 1), (0.1, 0.65, 1.5), (0.6, 0.25, 1)), 0.4)
		light(a, 72, 64, 18, "#ff8ad0", g * 0.7, 4)
		put(a, Y >= 104 + np.round(1.6 * np.sin(X * 0.12)), "#0b3a38")
		# the house
		x, y = 40, 112
		put(a, poly((x - 9, y), (x - 7, y - 32), (x + 7, y - 32), (x + 9, y)), "#e4e8c8")
		put(a, poly((x + 3, y), (x + 3, y - 32), (x + 7, y - 32), (x + 9, y)), "#a8bc9c")
		put(a, box(x - 9, y - 2, 19, 2), "#7a9484")
		cap = (((X - x) / 25.4) ** 2 + ((Y - 81) / 27.0) ** 2 <= 1) & (Y <= 81)
		under = (((X - x) / 25.4) ** 2 + ((Y - 81) / 5.4) ** 2 <= 1) & (Y >= 81)
		put(a, under, "#ffe0a8")
		put(a, under & ((X - x) % 3 == 0), "#d08a6a")
		put(a, cap, "#d8403a")
		put(a, cap & ((X - x) * 0.7 + (Y - 70) > 9 + BAYER * 5), "#9c2440")
		put(a, cap & ~shift(cap, 1, 1), "#ff8a6a")
		for dx, dy, r in ((-13, 71, 4), (2, 63, 5), (14, 73, 4), (-2, 77, 2.5), (-7, 60, 2), (20, 78, 2), (-21, 78, 2), (12, 61, 2)):
			m = disc(x + dx, dy, r, r * 0.8) & cap
			put(a, m, "#fff4dc")
			put(a, m & ~shift(m, -1, -1), "#e8b8a8")
		put(a, disc(x, 102, 4) | box(x - 4, 102, 9, 10), "#5a3428")
		put(a, disc(x, 102, 3) | box(x - 3, 102, 7, 10), "#a8643c")
		put(a, box(x - 1, 99, 1, 13) | box(x + 1, 99, 1, 13), "#7a4430")
		dot(a, x + 2, 106, "#ffe07a")
		put(a, disc(x, 91, 2.6), "#5a3428")
		put(a, disc(x, 91, 1.7), "#ffd860")
		put(a, box(x, 89, 1, 5) | box(x - 2, 91, 5, 1), "#5a3428")
		light(a, x, 91, 9, "#ffd860", g, 3)
		put(a, box(x + 11, 98, 1, 14) | box(x + 9, 98, 3, 1), "#5a3428")      # lantern
		put(a, box(x + 8, 99, 3, 4), "#ffd860")
		light(a, x + 9, 101, 10, "#ffd860", g2, 3)
		# floor
		f = Y >= 112 + np.round(1.6 * np.sin(X * 0.1 + 2))
		put(a, f, "#0f4a3e")
		put(a, f & ~shift(f, 0, 1), "#2f8a5c")
		put(a, f & (Y > 118 + BAYER * 5), "#0a3230")
		for k in range(8):                                     # stepping stones
			put(a, disc(x + round(5 * np.sin(k * 0.7)), 114 + k * 2, 3 + k * 0.4, 0.7), "#6a9084" if k % 2 else "#86ac98")
		for x0, y0, w, h, st, cols, gl in ((12, 121, 5, 4, 8, pink, "#ff8ad0"), (20, 124, 3, 2, 4, pink, "#ff8ad0"), (62, 122, 5, 4, 9, teal, "#5ff0d0"), (69, 126, 4, 3, 6, teal, "#5ff0d0"), (4, 127, 4, 3, 7, teal, "#5ff0d0")):
			self.shroom(a, x0, y0, w, h, st, cols, gl, ((-0.3, 0.5, 0.6), (0.4, 0.3, 0.6)), 0)
			light(a, x0, y0 - st, w * 2, gl, g if cols is teal else g2, 3)
		r = np.random.RandomState(8)
		for x0 in range(0, W, 2):                               # grass at the front
			h = r.randint(2, 7)
			put(a, line((x0, 128), (x0 + round(0.8 * np.sin(TAU * p + x0)), 128 - h)), "#06262a" if x0 % 4 else "#16604a")
		for k in range(22):                                    # fireflies
			x0, y0, ph = r.randint(W), r.randint(50, 122), r.randint(N)
			if (i + ph) % N < 34:
				xx, yy = x0 + 4 * np.sin(TAU * p + ph), y0 + 3 * np.cos(TAU * p * (1 + k % 2) + ph)
				if k % 4 == 0:
					light(a, xx, yy, 4, "#e8ff8a", 0.5, 2)
				dot(a, xx, yy, "#f4ffb0")


class Caravan(Scene):
	"""Camels walk along a dune in front of the pyramids and a huge low sun."""
	CAMEL = """
	......rr.........
	.....rrrR........
	.....wwwR....kk..
	.....wwwW...kkkkk
	....hhhhhh..kk.kk
	...khyhyhhk.kk...
	..kkhhhhhhkkkk...
	..kkhyhyhhkkk....
	.kkkkkkkkkkk.....
	.k.kkkkkkkk......"""

	def ridge(self, x):
		return 101 + 4 * np.sin(x * 0.062 + 2.6) + 1.2 * np.sin(x * 0.15)

	def pyramid(self, a, x, base, half, h, edge, lit, dark, seam, shade):
		m = poly((x - half, base), (x, base - h), (x + half, base))
		right = m & (X > x + (Y - base + h) * edge)
		put(a, m, lit)
		put(a, right, dark)
		for y in range(base - 3, base - h + 3, -4):
			put(a, m & ~right & (Y == y), seam)
			put(a, right & (Y == y), shade)
		r = np.random.RandomState(half)
		for _ in range(half * 2):                              # single stones
			x0, y = x + r.randint(-half, half), base - r.randint(0, h // 4) * 4 - 2
			put(a, m & box(x0, y, 1, 3), seam if x0 < x else shade)
		put(a, m & ~right & ~shift(m, 1, 0), mix(lit, "#ffffff", 0.45))

	def setup(self, a):
		sky(a, ["#2c4f8c", "#4a7cae", "#80aebc", "#c8cfae", "#f8d890", "#ffbe6c"], 0, 92)
		light(a, 27, 42, 40, "#fff0b0", 0.5, 4)
		put(a, disc(27, 42, 21), "#fff2c4")
		put(a, disc(27, 42, 21) & (Y > 52) & (Y % 4 == 0), "#ffd98c")
		put(a, Y >= 88, "#e8a254")
		self.pyramid(a, 12, 90, 17, 21, 0.25, "#e0a460", "#a8664c", "#cc8c50", "#955845")
		self.pyramid(a, 50, 92, 37, 50, 0.2, "#f4bc68", "#a45a44", "#dc9c54", "#8c483c")
		far = np.round(90 + 2.2 * np.sin(X * 0.09 + 1))
		put(a, Y >= far, "#eeb060")
		put(a, Y == far, "#ffd890")
		top = np.round(self.ridge(X))
		put(a, Y >= top, "#d98a48")
		put(a, (Y >= top) & (Y < top + 2), "#ffcf80")
		for y0, amp, f, ph, hi, col in ((109, 5, 0.055, 0.4, "#f4b464", "#c47440"), (119, 4, 0.07, 3.6, "#e09a54", "#a25a3a")):
			top = np.round(y0 + amp * np.sin(X * f + ph))
			put(a, Y >= top, col)
			put(a, (Y >= top) & (Y < top + 1), hi)
			put(a, (Y > top + 2) & ((Y - top) % 4 == 0) & ((X + Y * 3) % 17 < 9), mix(col, hi, 0.35))

	def move(self, a, i, p):
		for k, (x, y) in enumerate(((58, 16), (65, 20), (52, 21))):   # birds high up
			q, w = 3 * np.sin(TAU * p + k), (i // 4 + k) % 2
			put(a, line((x + q - 2, y - w), (x + q, y), (x + q + 2, y - w)), "#22365c")
		pal = {"k": "#5a2c34", "h": "#c8383c", "y": "#ffd060", "r": "#f4ead0", "R": "#c8b8a0", "w": "#2c6a8c", "W": "#1e4a68"}
		for k in range(-1, 4):
			x = k * 28 + 28 * p - 8
			x = int(round(x))
			y = int(round(self.ridge(x + 7)))
			for n, lx in enumerate((3, 5, 9, 11)):
				s = np.sin(TAU * (2 * p + (0, 0.5, 0.25, 0.75)[n]))
				foot = x + lx + 1.6 * s
				put(a, line((x + lx, y - 6), (x + lx + 0.8 * s, y - 3), (foot, y - (1 if np.cos(TAU * (2 * p + (0, 0.5, 0.25, 0.75)[n])) > 0.4 else 0))),
				    "#5a2c34" if n % 2 else "#40202c")
			sprite(a, x, y - 15, self.CAMEL, pal)
		r = np.random.RandomState(8)
		for _ in range(16):                                    # drifting sand
			x0, y, v = r.randint(W), r.randint(94, 124), r.randint(1, 3)
			x = (x0 + 80 * v * p) % W
			put(a, box(int(x), int(y + np.sin(TAU * p + x0)), 3, 1), "#ffdc98")


class Volcano(Scene):
	"""An eruption at night, lava runs down to the sea."""

	def setup(self, a):
		sky(a, ["#0c0a1c", "#1a1030", "#321540", "#5a1c44", "#8f2c40"], 0, 96)
		r = np.random.RandomState(7)
		self.flow = []
		for y in range(48, 104):
			t = (y - 48) / 56
			l, e = 32 - 34 * t ** 1.25, 50 + 34 * t ** 1.25
			for x in range(max(0, int(l + r.randint(-1, 2))), min(W, int(e + r.randint(-1, 2)))):
				k = (x * 3 + y * 5 + int(4 * np.sin(x * 0.5 + y * 0.2))) % 13
				a[y, x] = c(("#3c2438" if x < 40 - (y % 5) else "#261828") if k > 2 else "#4e2e40" if x < 40 else "#1c1220")
		for pts, w in ((((41, 50), (39, 58), (43, 67), (38, 77), (41, 88), (35, 98), (36, 106)), 2.6), (((45, 50), (50, 60), (49, 70), (57, 80), (58, 90), (66, 98), (67, 106)), 1.8), (((36, 50), (31, 61), (29, 72), (20, 82), (17, 93), (10, 100), (9, 106)), 1.5)):
			for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
				for y in range(y0, y1):
					self.flow.append((y, x0 + (x1 - x0) * (y - y0) / (y1 - y0), w * (0.7 + (y - 50) / 80)))

	def move(self, a, i, p):
		st = self.still.copy()
		stars(a, 15, 70, 60, i, ("#ffffff", "#e0b8d0", "#7a5080"), (st.sum(2) < 200) & (Y < 60))
		light(a, 41, 40, 44, "#ff5a2a", 0.45, 5)
		for k, (x, y, q) in enumerate(((8, 6, 13), (74, 4, 14), (40, 0, 15), (22, 9, 12), (60, 10, 12), (31, 19, 9), (51, 18, 9), (42, 14, 9), (37, 27, 6), (46, 28, 5))):   # ash cloud boils
			t = TAU * p + k * 1.9
			blob_ = disc(round(x + 1.6 * np.cos(t)), round(y + 1.4 * np.sin(t)), q + 0.8 * np.sin(t + 1))
			heat = min(1, max(0, y / 28))
			put(a, blob_, mix("#3a2440", "#7c3c48", heat))
			put(a, blob_ & ~shift(blob_, 0, -2), mix("#8a3440", "#ff8a3a", heat))
			put(a, blob_ & ~shift(blob_, 1, 2), mix("#5a3a5c", "#a85a54", heat))
		if (i % 24) in (3, 4, 7):                               # lightning in the ash
			s = 1 if i < 24 else -1
			put(a, line((41 + s * 12, 8), (41 + s * 16, 17), (41 + s * 13, 20), (41 + s * 20, 33)), "#f4d8ff")
			light(a, 41 + s * 15, 20, 14, "#c890ff", 0.5, 3)
		for k in range(16):                                    # fountain
			w = 3.4 - k * 0.13 + 0.8 * np.sin(k * 0.9 - TAU * 4 * p)
			put(a, box(int(round(41 - w)), 50 - k, int(round(2 * w)) + 1, 1), "#ff6a2a")
			if w > 1.6:
				put(a, box(int(round(41 - w * 0.55)), 50 - k, int(round(w * 1.1)) + 1, 1), "#ffc84a" if k > 5 else "#fff2a8")
		r = np.random.RandomState(11)
		for k in range(34):                                    # bombs fly in arcs
			vx, vy, ph = r.uniform(-1, 1), r.uniform(0.7, 1.15), r.rand()
			q = (p * 2 + ph) % 1
			x, y = 41 + vx * 40 * q, 44 - vy * 100 * q + 105 * q * q
			col = "#fff2a8" if q < 0.3 else "#ffb03a" if q < 0.6 else "#ff5a2a"
			dot(a, x, y, col)
			if k % 4 == 0:
				put(a, box(int(round(x)), int(round(y)), 2, 2), col)
				dot(a, x - vx * 2, y + 2 - 4 * q, "#c83a2a")
		put(a, box(33, 49, 17, 2), "#ffb03a")
		put(a, box(32, 51, 3, 2) | box(47, 51, 4, 2), "#4e2e40")
		for y, x, w in self.flow:                               # lava
			ww = w + 0.6 * np.sin(y * 0.7)
			put(a, box(int(round(x - ww)) - 1, y, int(round(2 * ww)) + 3, 1), "#8f2420")
			k = (y - i * 0.5) % 12
			put(a, box(int(round(x - ww)), y, int(round(2 * ww)) + 1, 1), "#ff6a2a" if k < 7 else "#ffa03a")
			if w > 1.4 and k > 3:
				put(a, box(int(round(x - ww * 0.4)), y, max(1, int(round(ww))), 1), "#ffd860" if k < 9 else "#fff2a8")
		light(a, 38, 80, 40, "#ff5a2a", 0.16, 3)
		mirror(a, 104, i, "#1a1030", 0.35, 2.0, 1.25)
		put(a, box(0, 104, W, 1), "#5a2434")
		for x in (9, 36, 67):                                   # steam where it meets the water
			light(a, x, 105, 9, "#ffb03a", 0.6, 3, 4)
			for k in range(7):
				q = (k / 7 + p) % 1
				m = disc(round(x + (k % 3 - 1) * 3 + 3 * q), round(105 - 11 * q), 2.6 * np.sin(np.pi * min(1, q + 0.15)))
				put(a, m, "#e8b8a8" if q < 0.35 else "#a87a88")
		for y in range(107, H, 3):
			for k in range(3):
				x = (r.randint(W) + 4 * np.sin(TAU * p + y + k)) % W
				put(a, box(int(x), y, r.randint(3, 8), 1), "#ff8a4a" if (k + y + i // 6) % 4 == 0 else "#7a2c44")
		# palms on the near shore
		put(a, poly((-1, 128), (-1, 119), (10, 117), (22, 121), (33, 128)) | poly((81, 128), (81, 121), (68, 122), (56, 128)), "#0c0814")
		put(a, line((-1, 119), (10, 117), (22, 121), (33, 128)) | line((81, 121), (68, 122), (56, 128)), "#5a2434")
		for bx, by, tx, ty, s in ((8, 118, 14, 88, 13), (13, 119, 5, 98, 10), (72, 122, 66, 94, 12)):
			palm(a, bx, by, tx, ty, s, "#0c0814", "#8a3440", 0.8 * np.sin(TAU * p + bx))


class Galleon(Scene):
	"""A tall ship sails through moonlit clouds and waves."""

	def setup(self, a):
		sky(a, ["#081038", "#0e1c54", "#183478", "#2a589a", "#5088b8", "#8cb8cc"], 0, 98)

	def move(self, a, i, p):
		stars(a, 27, 80, 60, i, ("#ffffff", "#b8d0f4", "#5a78b8"))
		light(a, 56, 26, 32, "#d8ecff", 0.35, 4)
		put(a, disc(56, 26, 13), "#fdf6dc")
		put(a, disc(56, 26, 13) & ~disc(54, 24, 13), "#dcd8c8")
		for x, y, r in ((52, 22, 3), (60, 30, 3), (58, 19, 1), (51, 31, 1), (63, 23, 1)):
			put(a, disc(x, y, r), "#e8e0c4")
		cols = (("#5f88b8", "#c8e0f0", "#3a609a"), ("#83aac8", "#eaf6fa", "#527cae"))
		x = 128 * p
		for x0, y0, s, k in ((8, 44, 1, 0), (72, 52, 1, 0)):
			for wrap in (0, -128):
				q = x0 + x + wrap
				cloud(a, [(q - 9, y0 - 2, 4), (q, y0 - 5, 7), (q + 9, y0 - 3, 5), (q + 16, y0 - 1, 3)], y0, cols[k])
		for x0, y0, s in ((0, 92, 1), (30, 94, 0.8), (62, 91, 1.1), (90, 93, 0.9)):
			for wrap in (0, -128):
				q = x0 + x + wrap
				cloud(a, [(q - 12, y0 - 2, 6 * s), (q, y0 - 6, 10 * s), (q + 12, y0 - 3, 7 * s)], y0 + 6, cols[1])
		sea0 = Y >= 95
		put(a, sea0, "#2c64a0")
		for y in range(96, 106, 2):
			for k in range(6):
				put(a, box(int((k * 19 + y * 7 + 3 * np.sin(TAU * p + k + y)) % W), y, 5, 1), "#8cc4dc" if (k + y // 2) % 3 else "#fdf6dc")
		self.ship(a, 38, 99 + 1.6 * np.sin(TAU * p), 0.045 * np.sin(TAU * p + 1.2), i)
		for k, (y0, amp, wl, col, foam, sp) in enumerate(((104, 1.8, 40, "#1f5088", "#a8e0ec", 1), (111, 2.2, 80 / 3, "#173e74", "#7cc0dc", -1), (118, 2.4, 40, "#102c5c", "#5496c0", 1))):
			top = np.round(y0 + amp * np.sin(TAU * (X / wl + sp * p) + k * 1.7) + 0.7 * np.sin(TAU * (X / 16 - sp * p) + k))
			sea = Y >= top
			put(a, sea, col)
			put(a, sea & ~shift(sea, 0, 1), foam)
			put(a, sea & (Y == top + 1) & (np.cos(TAU * (X / wl + sp * p) + k * 1.7) * sp < 0), mix(col, foam, 0.5))
			put(a, sea & (Y == top + 4) & ((X * 1 + k * 7 + (Y // 1) * 3) % 14 < 5), mix(col, foam, 0.3))
		for k in range(14):                                    # bow wave
			q = (p * 3 + k / 14) % 1
			dot(a, 65 + 9 * q + k % 3, 104 - 7 * np.sin(np.pi * q) * (0.5 + k % 4 / 5), "#ffffff" if k % 2 else "#a8e0ec")
		for k in range(3):                                     # gulls
			t = TAU * p + k * 2.1
			gx, gy, w = 18 + k * 8 + 9 * np.cos(t), 30 + 6 * np.sin(t) + k * 4, round(1.5 * np.sin(TAU * 5 * p + k))
			put(a, line((gx - 3, gy - w), (gx, gy), (gx + 3, gy - w)), "#ffffff")

	def ship(self, a, x, y, roll, i):
		co, si = np.cos(roll), np.sin(roll)
		at = lambda u, v: (x + u * co - v * si, y + u * si + v * co)
		P = lambda *pts: poly(*[at(*q) for q in pts])
		L = lambda *pts, w=1: line(*[at(*q) for q in pts], w=w)
		wood, hi, lo = "#7a4430", "#c47c48", "#46242c"
		b = 0.8 * np.sin(TAU * 2 * i / N)
		for u, top in ((-19, -50), (0, -64), (17, -54)):           # masts
			put(a, L((u, -6), (u, top), w=2), "#5a3430")
		put(a, L((26, -8), (42, -19), w=2), "#5a3430")
		for q in (((-19, -50), (-31, -16)), ((0, -64), (17, -10)), ((0, -64), (-19, -12)), ((17, -54), (42, -19))):
			put(a, L(*q), "#2a2444")
		sail, shade, lit = "#e4dcc8", "#a8a8b8", "#fffaf0"
		for u, rows in ((-19, ((-46, 7, 11), (-33, 9, 14))), (0, ((-60, 7, 11), (-47, 10, 14), (-31, 12, 18))), (17, ((-50, 7, 11), (-37, 9, 15)))):
			for v, w, h in rows:
				f = 4 + b
				m = P((u - w, v), (u + w, v), (u + w + 2 + f * 0.6, v + h * 0.5), (u + w + 2, v + h), (u + 2 + f * 0.4, v + h - 2), (u - w - 1, v + h), (u - w + f * 0.5, v + h * 0.5))
				put(a, m, sail)
				put(a, m & ~shift(m, 4, 1), shade)
				put(a, m & ~shift(m, -2, 0), lit)
				put(a, m & ~shift(m, 0, -1), "#8488a4")
				put(a, L((u - w - 1, v), (u + w + 1, v)), "#46242c")
		m = P((20, -46), (40, -20), (22, -14))
		put(a, m, sail)
		put(a, m & ~shift(m, 3, 0), shade)
		for u, top in ((-19, -50), (0, -64), (17, -54)):           # flags
			fx, fy = at(u, top)
			for q in range(7):
				put(a, box(int(round(fx + 1 + q)), int(round(fy - 3 + 0.7 * np.sin(q * 0.6 - TAU * 3 * i / N))), 1, 3 - q // 4), "#e0384a")
		hull = P((-33, -21), (-22, -20), (-20, -11), (18, -9), (30, -13), (27, 1), (20, 10), (-24, 10), (-30, 0))
		put(a, hull, wood)
		put(a, hull & P((-34, 0), (30, 1), (22, 12), (-28, 12)), lo)
		for v in (-6, -2):
			put(a, L((-31, v - 1), (28, v)) & hull, "#5c3030")
		put(a, L((-33, -21), (-22, -20), (-20, -11), (18, -9), (30, -13), w=2), hi)
		put(a, L((-31, -9), (28, -5)) & hull, "#e8b04a")
		for u in range(-15, 24, 7):                             # gun ports
			gx, gy = at(u, -3)
			put(a, box(int(gx) - 1, int(gy) - 1, 3, 3), "#e8b04a")
			put(a, box(int(gx), int(gy), 1, 1), "#1c1020")
		for u in (-30, -26):
			gx, gy = at(u, -15)
			put(a, box(int(gx), int(gy), 2, 3), "#ffd860")
		lx, ly = at(-34, -25)
		put(a, box(int(lx), int(ly), 2, 3), "#ffe89a")
		light(a, lx + 1, ly + 1, 7, "#ffc84a", 0.5, 3)
		light(a, *at(-27, -14), 8, "#ffc84a", 0.35, 3)


ART.update({"outrun": Outrun, "titanic": Titanic, "lofi": Lofi, "samurai": Samurai, "balloons": Balloons,
            "skyland": Skyland, "glowwood": Glowwood, "caravan": Caravan, "volcano": Volcano, "galleon": Galleon})
