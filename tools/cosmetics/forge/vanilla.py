"""Vanilla style capes: 20 x 32 real pixels (twice the vanilla cape), one big flat motif with a hard shadow, a frame and a woven
hem. Only the glow, the sparks and one small detail of the motif move; everything closes after N frames. Creeper, enderman and
heart are our own Fast Client capes, copied frame by frame (vanilla_faces/<name>.png: 12 x 8 faces); the others follow their look."""
from pathlib import Path

import numpy as np
from PIL import Image

W, H, N, TAU = 20, 32, 96, 2 * np.pi
Y, X = np.mgrid[0:H, 0:W]
HEM = 26


def c(v):
	return np.array([int(v[i:i + 2], 16) for i in (1, 3, 5)], float)


class Cape:
	"""pal: letters of the sprite; tones: top and bottom of the cloth, frame, hem dark, hem bright, spark."""
	at, seed, wide = (3, 7), 1, 7.5

	def rows(self, i):
		return self.art

	def colours(self, i):
		return self.pal

	def over(self, a, i, solid):
		pass

	def draw(self, i):
		top, low, frame, dark, bright, spark = map(c, self.tones)
		v = np.clip(np.floor((Y - 3) / 4) / 5, 0, 1)[..., None]
		a = top + (low - top) * v
		weave = ((X + Y) % 2 == 0) & (Y > 11)
		a[weave] *= 0.8
		pulse = 0.5 - 0.5 * np.cos(TAU * i / N)
		d = np.hypot(X - 9.5, (Y - 13.5) * 0.85) / self.wide
		k = np.clip(np.ceil((1 - d) * 4) / 4, 0, 1)[..., None] * (0.10 + 0.10 * pulse)
		a += (spark - a) * k
		self.sparks(a, i, spark)
		self.hem(a, i, dark, bright)
		solid = self.motif(a, i)
		self.over(a, i, solid)
		a[(X == 0) | (X == W - 1) | (Y == 0) | (Y == H - 1)] = frame
		return a.round().clip(0, 255).astype(np.uint8)

	def sparks(self, a, i, spark):
		r = np.random.RandomState(self.seed)
		for n in range(11):
			x, t = 2 + (n * 7 + r.randint(3)) % 16, (i / N + r.rand()) % 1
			y = int(24 - t * 19)
			x += int(round(np.sin(TAU * (t + r.rand()))))
			if 1 <= x < W - 1:
				a[y, x] += (spark - a[y, x]) * (0.8 * np.sin(np.pi * t))

	def hem(self, a, i, dark, bright):
		a[HEM - 1, 1::2] *= 0.5
		a[HEM:] = dark
		a[HEM] = bright
		a[((Y == HEM + 1) & (X % 6 < 3)) | ((Y == HEM + 2) & ((X - 3) % 6 < 2)) | ((Y == HEM + 3) & ((X - 1) % 6 < 2))] = bright

	def motif(self, a, i):
		pal, solid = self.colours(i), np.zeros((H, W), bool)
		cells = [(self.at[0] + x, self.at[1] + y, ch) for y, row in enumerate(self.rows(i)) for x, ch in enumerate(row) if ch in pal]
		for x, y, _ in cells:
			if x + 1 < W - 1:
				a[y + 1, x + 1] *= 0.22
		for x, y, ch in cells:
			a[y, x] = c(pal[ch])
			solid[y, x] = True
		return solid


class Wither(Cape):
	tones = "#07080b", "#14161d", "#262a35", "#2c313e", "#5a6379", "#9fc4ff"
	pal = {"k": "#6c6f7c", "K": "#474a55", "d": "#31333c", "E": "#ffffff", "e": "#b9c3d6"}
	at, seed = (2, 5), 8
	art = """....kkkkkkkk.... ....kKKKKKKd.... ....KKKKKKKd.... kkkkKEEKKEEdkkkk kKKdKEEKKEEdkKKd EKKEKKKKKKKdEKKE KKKdKeeeeeedKKKd
	KeedKKKKKKKdKeed dddddddddddddddd ...kkkkkkkkkk... ...KKKKKKKKKd... .......kK....... ....kkkkKKKd.... .......kK....... ....kkkkKKKd....
	.......kK....... .......Kd....... ........d.......""".split()

	def colours(self, i):
		hot = 56 <= i < 68 or 74 <= i < 84
		return {**self.pal, "E": "#6fd0ff", "e": "#d8f1ff"} if hot else self.pal


class Diamond(Cape):
	tones = "#021214", "#062a2e", "#0a4148", "#0d5a62", "#22b8b4", "#8ffff0"
	pal = {"W": "#ffffff", "L": "#b4fff4", "C": "#4aedd9", "D": "#1faea4", "d": "#12797a"}
	at, seed = (3, 8), 4
	art = """...LLLLLLLL... ..LWWLCCCCLD.. .LWWLCCCCCCLD. LWWLCCCCCCCCLD LLLLLLLLLLLLLD DCCCDCCCCDDDDd .DCCCDCCCDDDd. ..DCCDCCCDDd..
	...DCCDCDDd... ....DCDCDd.... .....DCDd..... ......Dd......""".split()

	def over(self, a, i, solid):
		s = X + Y - (i - 28) * 0.8
		if 20 <= i < 80:
			a[solid & (s >= 0) & (s < 3)] = c("#ffffff")
			a[solid & (s >= 4) & (s < 5)] = c("#dcfffa")


class Copy:
	def __init__(self, name):
		self.sheet = Image.open(Path(__file__).parent / "vanilla_faces" / f"{name}.png").convert("RGB")

	def draw(self, i):
		x, y = i % 12 * W, i // 12 * H
		return np.asarray(self.sheet.crop((x, y, x + W, y + H)))


ART = {"creeper": lambda: Copy("creeper"), "enderman": lambda: Copy("enderman"), "heart": lambda: Copy("heart"), "wither": Wither, "diamond": Diamond}


def frame(name, i):
	return Image.fromarray(ART[name]().draw(i)).resize((320, 512), Image.NEAREST)
