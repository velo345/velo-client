"""The ten Forge cloaks. Each scene builds itself once and returns frame(t), called for every phase of the loop."""
import math
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from kit import *  # noqa: E402,F403
from kit import V, TAU, bmesh, bpy, np  # noqa: E402

BUILD = ROOT / "build/forge"
FRAMES = 48


def studio(key=700, rim=900, cool="#dfe8ff", warm="#ffffff"):
	"""Dark studio: hard strip lights that draw thin highlights on metal, everything else falls to black."""
	light((-9, 7, 9), size=(1.2, 14), power=key, colour=cool)
	light((9, 3, 5), size=(0.7, 14), power=rim, colour=warm)
	light((0, 13, 3), size=(12, 0.8), power=rim * 0.7, colour=cool)


def sweeper(power=900, size=(0.9, 16), radius=13, colour="#ffffff"):
	"""A strip light that passes over the front once per loop."""
	o = light((0, 0, radius), size=size, power=power, colour=colour)

	def at(t):
		a = -1.5 + 3.0 * t
		o.location = (math.sin(a) * radius, 2, math.cos(a) * radius)
		o.rotation_euler = (V((0, 0, 0)) - o.location).to_track_quat("-Z", "Y").to_euler()
		o.data.energy = power * math.sin(math.pi * t) ** 1.5
	return at


def sparks(count, seed, mat, up=1, radius=(0.02, 0.05), spread=5.4, z=(-1, 2.5)):
	"""Embers/dust that cross the cape a whole number of times per loop."""
	r = rnd(seed)
	bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=1, radius=1)
	base = bpy.context.object
	me = base.data
	bpy.data.objects.remove(base)
	me.materials.append(mat)
	items = []
	for _ in range(count):
		o = link(bpy.data.objects.new("spark", me))
		items.append((o, r.uniform(-spread, spread), r.random(), r.uniform(*z), r.uniform(*radius), r.uniform(0.15, 0.6), r.random()))

	def at(t):
		for o, x, p, zz, rad, sway, q in items:
			k = (p + t) % 1
			y = (-8.6 + 17.2 * k) * up
			o.location = (x + sway * math.sin(TAU * (2 * k + q)), y, zz)
			o.scale = (rad, rad * 1.7, rad)
	return at


# ---- 1 lightning ----

def bolt(a, b, r, rough=0.17, depth=7):
	pts = [np.array(a, float), np.array(b, float)]
	amp = np.linalg.norm(pts[1] - pts[0]) * rough
	for _ in range(depth):
		new = []
		for p, q in zip(pts, pts[1:]):
			new += [p, (p + q) / 2 + r.normal(0, 1, 3) * amp * [1, 0.7, 0.35]]
		pts = new + [pts[-1]]
		amp *= 0.52
	return np.array(pts)


def lightning_tree(start, end, r, width, level=0):
	"""[(points, width per point)] - a main channel with forks that thin out, like a photographed strike."""
	p = bolt(start, end, r, 0.15 if level == 0 else 0.2, 7 if level == 0 else 5)
	w = width * np.linspace(1, 0.55 if level == 0 else 0.12, len(p))
	out = [(p, w)]
	if level < 3:
		for _ in range([9, 4, 2][level]):
			i = int(r.uniform(0.08, 0.86) * len(p))
			d = p[min(i + 6, len(p) - 1)] - p[i]
			d = np.array(end) - np.array(start) if np.linalg.norm(d) < 1e-6 else d
			ang = r.choice([-1, 1]) * r.uniform(0.35, 1.05)
			d = d / np.linalg.norm(d)
			d = np.array([d[0] * math.cos(ang) - d[1] * math.sin(ang), d[0] * math.sin(ang) + d[1] * math.cos(ang), d[2] * 0.4])
			ln = np.linalg.norm(np.array(end) - np.array(start)) * r.uniform(0.16, 0.42)
			out += lightning_tree(p[i], p[i] + d * ln, r, w[i] * 0.45, level + 1)
	return out


def overvolt():
	reset(80)
	ambient(0.42, 0.02, "#c4ceff")
	logo(8.6, metal("m", "#c3c9d8", 0.16, scratches=0.08), y=-1.6)
	backdrop("#1a1c26", -2.2, 0.7, bump=0.25)
	light((-9, 7, 9), size=(1, 14), power=420, colour="#9db4ff")
	light((9, 3, 5), size=(0.6, 14), power=420, colour="#c9d6ff")
	light((0, -12, 7), size=(10, 1), power=800, colour="#8fa6ff")
	hot = glow("hot", "#cfdcff", 60)
	tips = [(-1.6, 1.6, 0.5), (3.3, 1.6, 0.5), (-3.4, 1.6, 0.5), (1.9, 1.5, 0.5)]
	strikes = []
	for k in range(8):
		r = rnd((40, 41, 42, 57, 44, 45, 46, 47)[k])
		v, f, base = [], [], 0
		top = (r.uniform(-3.4, 3.4), 8.8, 1.0)
		a, b = (top, tips[k % 4]) if k < 6 else ((0.0, -4.5, 0.4), (-3.4 if k == 6 else 3.1, -8.8, 0.6))
		for p, w in lightning_tree(a, b, r, 0.05 if k < 6 else 0.03):
			x, y = sweep(p, np.maximum(w, 0.006), 5)
			v.append(x)
			f.append(y + base)
			base += len(x)
		o = mesh("bolt", np.vstack(v), np.vstack(f), hot)
		strikes.append(o)
	# (strike, first frame, brightness per frame): two flickering discharges, then the cape rests
	plan = {2: (0, 1), 3: (0, .35), 4: (0, .9), 5: (0, .5), 6: (0, .2), 7: (0, .07), 12: (6, .5), 13: (6, .25), 14: (1, .6), 15: (1, .25), 16: (1, .08), 31: (7, .5), 32: (7, .2), 22: (2, .9),
	        23: (3, 1), 24: (3, .5), 25: (3, .85), 26: (3, .35), 27: (3, .12), 28: (3, .04), 36: (4, .6), 37: (4, .25), 38: (5, .7), 39: (5, .3), 40: (5, .08)}
	em = hot.node_tree.nodes["Principled BSDF"].inputs["Emission Strength"]

	def frame(t):
		k, e = plan.get(int(round(t * FRAMES)) % FRAMES, (None, 0))
		for i, o in enumerate(strikes):
			o.hide_render = i != k
		em.default_value = 60 * e
	return frame


# ---- 2 flame ---- (hellfire.py)


# ---- 3 space ----

def totality():
	s = reset(96)
	r = rnd(9)
	ambient(0.6, 0.12, "#e8ecff")
	logo(7.0, metal("m", "#d5d8de", 0.2, scratches=0.1), y=0.3, z=2.2, depth=0.7)
	planet = metal("p", "#0a0a0c", 0.8, 0.0, bump=0.9, bump_scale=0.55)
	bpy.ops.mesh.primitive_uv_sphere_add(segments=160, ring_count=80, radius=5.6, location=(0, 0.4, -8))
	globe = bpy.context.object
	bpy.ops.object.shade_smooth()
	globe.data.materials.append(planet)
	# corona: a ring of light just behind the limb, brighter on one side, with fine rays
	n, m = 1440, 60
	a = np.arange(n) / n * TAU
	ray = sum(np.abs(np.sin(a * k + r.uniform(0, 6))) ** 6 * w for k, w in ((7, .5), (11, .4), (23, .3), (41, .2)))
	rr = np.linspace(0, 1, m)
	k = 1 + 8.4 / 38
	co = metal("c", "#000000")
	nt = co.node_tree
	nt.nodes.clear()
	at_ = nt.nodes.new("ShaderNodeVertexColor")
	at_.layer_name = "c"
	em = nt.nodes.new("ShaderNodeEmission")
	nt.links.new(at_.outputs[0], em.inputs[0])
	nt.links.new(em.outputs[0], nt.nodes.new("ShaderNodeOutputMaterial").inputs[0])
	rad = 5.45 + rr[None] * 4.2
	v = np.stack([np.cos(a)[:, None] * rad, np.sin(a)[:, None] * rad + 0.4, np.full((n, m), -8.4)], -1).reshape(-1, 3)
	i, j = np.meshgrid(np.arange(n), np.arange(m - 1), indexing="ij")
	f = np.stack([i * m + j, i * m + j + 1, ((i + 1) % n) * m + j + 1, ((i + 1) % n) * m + j], -1).reshape(-1, 4)
	ring = mesh("corona", v, f, co)
	layer = ring.data.color_attributes.new("c", "FLOAT_COLOR", "POINT")
	light((3.5, 9, -4), size=(5, 2), power=2600, colour="#ffe3bd")
	light((-9, 5, 8), size=(0.9, 14), power=380, colour="#bcd0ff")
	light((9, 6, 2), size=(0.9, 12), power=900, colour="#ffd9a8")
	# asteroid belt: a tilted ring of rocks in front of and behind the mark
	rocks = []
	for q in range(5):
		bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=4, radius=1)
		o = bpy.context.object
		me = o.data
		p = np.empty(len(me.vertices) * 3, np.float32)
		me.vertices.foreach_get("co", p)
		p = p.reshape(-1, 3)
		for _ in range(16):
			d = r.normal(size=3)
			d /= np.linalg.norm(d)
			cutoff = r.uniform(0.55, 0.85)
			over = np.maximum(p @ d - cutoff, 0)
			p -= over[:, None] * d
		p *= r.uniform(0.6, 1.1, 3)
		me.vertices.foreach_set("co", p.ravel())
		me.materials.append(bpy.data.materials.get("rock") or metal("rock", "#5a5652", 0.75, 0.0, bump=1.0, bump_scale=3))
		bpy.data.objects.remove(o)
		rocks.append(me)
	belt = []
	groups = 4
	for q in range(75):
		size = r.choice([0.05, 0.08, 0.12, 0.2, 0.34], p=[.34, .3, .2, .11, .05]) * r.uniform(0.8, 1.2)
		ph, rad_, h, ax, sp = r.random() / groups, r.uniform(5.2, 7.6), r.normal(0, 0.28), r.normal(size=3), r.choice([-1, 1])
		for g in range(groups):
			belt.append((link(bpy.data.objects.new("rock", rocks[q % 5])), ph + g / groups, rad_, h, V(ax).normalized(), sp, size))
	tilt = Matrix.Rotation(math.radians(24), 4, "Z") @ Matrix.Rotation(math.radians(74), 4, "X")
	star = glow("star", "#ffffff", 6)
	bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=1, radius=1)
	sm = bpy.context.object.data
	bpy.data.objects.remove(bpy.context.object)
	sm.materials.append(star)
	for _ in range(150):
		o = link(bpy.data.objects.new("star", sm))
		o.location = (r.uniform(-9, 9), r.uniform(-14, 14), -20)
		o.scale = [r.choice([0.016, 0.026, 0.045], p=[.6, .3, .1])] * 3

	def frame(t):
		glint = np.exp(4.0 * (np.cos(a - 1.05) - 1)) * 1.5 + 0.16
		pulse = 1 + 0.25 * np.sin(a * 5 + TAU * t) * np.sin(a * 3 - TAU * t)
		fall = np.exp(-rr[None] * 34) * 5 + np.exp(-rr[None] * (6.5 - 2.5 * (ray * pulse)[:, None])) * 0.34
		c = (glint * pulse)[:, None] * fall * (1 - rr[None]) ** 1.5
		buf = np.ones((n * m, 4), np.float32)
		buf[:, :3] = c.reshape(-1, 1) * np.array([1.0, 0.72, 0.42]) + np.clip(c.reshape(-1, 1) - 0.8, 0, 3) * 0.4
		layer.data.foreach_set("color", buf.ravel())
		ring.data.update()
		for o, ph, rad_, h, ax, sp, size in belt:
			u = TAU * (ph + t / groups)
			o.matrix_world = Matrix.Translation(tilt @ V((math.cos(u) * rad_, math.sin(u) * rad_, h)) + V((0, 0, 0.4))) @ \
				Matrix.Rotation(TAU * t * sp, 4, ax) @ Matrix.Scale(size, 4)
	return frame


# ---- 4 liquid metal ----

def mercury():
	reset(96)
	m = metal("m", "#e9ebf0", 0.035)
	studio(1500, 1900)
	ambient(1.1, 0.03, bands=((0.06, 0.10), (0.11, 0.85), (0.16, 0.05), (0.30, 0.02), (0.36, 0.55), (0.41, 0.08), (0.50, 0.03), (0.57, 0.12), (0.60, 1.2), (0.68, 1.0)))
	light((3, -11, 6), size=(10, 0.6), power=500, colour="#9fb0ff")
	light((-2, 1, 16), size=(0.5, 9), power=300, roll=0.5)
	light((3, 2, 16), size=(0.25, 9), power=200, roll=0.5)
	state = {}

	def frame(t):
		if "o" in state:
			me = state["o"].data
			bpy.data.objects.remove(state["o"])
			bpy.data.meshes.remove(me)
		d = np.load(BUILD / f"liquid_{int(round(t * FRAMES)) % FRAMES:03d}.npz")
		state["o"] = height_mesh("liquid", d["h"] * 1.25, d["mask"], (-5, 5, 8, -8), m)
	return frame


# ---- 5 razor wire ----

def razorwire():
	reset(96)
	ambient(0.5, 0.06)
	logo(8.4, metal("m", "#d01022", 0.15, 1.0, scratches=0.08), y=0.0)
	backdrop("#010102", -3, 0.7, bump=0.25)
	studio(700, 1000)
	sweep_at = sweeper(1500)
	steel = metal("s", "#c4c8cf", 0.2, scratches=0.15)
	pitch = 1.15
	wires = [((-7, 7.2), (7, 3.4), 1.3, 1), ((-7, 3.2), (7, 6.9), 1.0, -1), ((-7, 1.2), (7, -2.6), 1.5, 1), ((-7, -6.9), (7, -2.6), 1.2, -1),
	         ((-7, -1.6), (7, 2.2), -1.3, 1), ((-7, -3.6), (7, -7.3), 1.0, 1), ((-4.4, 9), (-3.4, -9), -1.5, 1), ((3.4, 9), (4.4, -9), -1.6, -1)]
	groups = []
	for k, (a, b, z, sp) in enumerate(wires):
		a, b = np.array([*a, 0.0]), np.array([*b, 0.0])
		d = (b - a) / np.linalg.norm(b - a)
		up = np.array([-d[1], d[0], 0])
		n = int(np.linalg.norm(b - a) / pitch) + 4
		L = n * pitch
		s = np.linspace(-L / 2, L / 2, n * 60)
		v, f, base = [], [], 0

		def add(p, rad, sides=10):
			nonlocal base
			x, y = sweep(p, rad, sides)
			v.append(x)
			f.append(y + base)
			base += len(x)
		for q in (0, math.pi):   # two strands twisted into one line
			u = TAU * s / (pitch / 3) + q
			add(np.stack([s, 0.052 * np.cos(u), 0.052 * np.sin(u)], 1), 0.055)
		for j in range(n):       # a four-point barb per pitch
			c = -L / 2 + (j + 0.5) * pitch
			u = np.linspace(0, TAU * 2.5, 80)
			add(np.stack([c + (u / u[-1] - 0.5) * 0.3, 0.135 * np.cos(u), 0.135 * np.sin(u)], 1), 0.043, 8)
			for e, ang in ((-1, 0.5), (1, 2.2), (-1, 3.7), (1, 5.3)):
				w = np.linspace(0, 1, 14)[:, None]
				p0 = np.array([c + e * 0.13, 0.1 * math.cos(ang), 0.1 * math.sin(ang)])
				p1 = p0 + np.array([e * 0.26, 0.52 * math.cos(ang), 0.5 * math.sin(ang)])
				add(p0 + (p1 - p0) * w, 0.045 * (1 - w[:, 0]) + 0.002, 8)
		o = mesh("wire", np.vstack(v), np.vstack(f), steel)
		mid = (a + b) / 2
		groups.append((o, mid, d, up, z, sp, k))

	def frame(t):
		for o, mid, d, up, z, sp, k in groups:
			p = mid + d * pitch * sp * t + up * 0.1 * math.sin(TAU * t + k)
			o.matrix_world = Matrix(((d[0], up[0], 0, p[0]), (d[1], up[1], 0, p[1]), (0, 0, 1, z), (0, 0, 0, 1)))
		sweep_at(t)
	return frame


# ---- 6 serpent ----

def serpent():
	reset(96)
	ambient(0.6, 0.08, "#eafff2")
	logo(7.8, metal("m", "#f0b64a", 0.17, scratches=0.08), y=-0.7)
	backdrop("#010102", -4, 0.7, bump=0.25)
	studio(800, 1100, cool="#d8ffe9")
	skin = metal("skin", "#10201a", 0.24, 0.6, coat=0.6)
	path = [(-6.4, -6.0, 0.4), (-3.0, -6.7, 0.7), (1.0, -6.6, 0.8), (3.9, -5.4, 0.6), (3.9, -3.2, -0.3), (1.6, -1.6, -1.6), (-1.6, -1.0, -1.9), (-4.0, 0.2, -1.6),
	        (-4.3, 2.4, -0.9), (-2.2, 3.6, -0.6), (1.2, 3.3, -0.2), (3.7, 3.9, 0.4), (3.6, 5.9, 1.0), (1.4, 6.7, 1.4), (-1.0, 6.2, 1.8), (-1.9, 5.1, 2.1), (-1.5, 4.3, 2.4)]
	n, sides = 2600, 128
	base = smooth_path(path, n)
	s = np.linspace(0, 1, n)
	length = np.linalg.norm(np.diff(base, axis=0), axis=1).sum()
	rad = 0.74 * np.interp(s, [0, 0.35, 0.75, 0.93, 1], [0.75, 1, 0.92, 0.6, 0.56])
	a = np.arange(sides) / sides * TAU
	rows = length / 0.27
	U, A = np.meshgrid(s * rows, a / TAU * 22, indexing="ij")

	def scale_field(U, A):
		"""Overlapping diamond scales: height of the topmost scale at each point."""
		best = np.zeros_like(U)
		for off in (0, 1):
			u, w = U + off * 0.5, A + off * 0.5
			fu, fw = u - np.floor(u) - 0.5, np.abs(w - np.floor(w) - 0.5)
			best = np.maximum(best, np.clip(1 - (np.abs(fu) * 1.02 + fw * 1.02) / 0.52, 0, 1) ** 0.45 * (0.8 + 0.4 * fu))
		return best
	relief = scale_field(U, A)
	gold = metal("eye", "#ffb020", 0.05)
	gold.node_tree.nodes["Principled BSDF"].inputs["Emission Color"].default_value = rgb("#ff9a10")
	gold.node_tree.nodes["Principled BSDF"].inputs["Emission Strength"].default_value = 1.6
	black = metal("pupil", "#000000", 0.1, 0.0)
	red = metal("tongue", "#a01018", 0.3, 0.0)

	# head: lofted rings (distance from the neck, half width, half height, height offset)
	prof = np.array([[-0.25, .42, .40, 0], [0.1, .50, .43, .02], [0.45, .74, .47, .04], [0.8, .80, .47, .05], [1.15, .70, .43, .03], [1.5, .53, .34, -.02], [1.8, .42, .26, -.06],
	                 [2.02, .30, .19, -.09], [2.12, .16, .11, -.10], [2.15, .01, .01, -.10]])
	hs = np.linspace(prof[0, 0], prof[-1, 0], 220)
	hp = [np.interp(hs, prof[:, 0], prof[:, k]) for k in range(4)]
	kern = np.hanning(17) / np.hanning(17).sum()
	hp = [np.concatenate([p[:8], np.convolve(p, kern, "valid"), p[-8:]]) for p in hp]
	ha = np.arange(120) / 120 * TAU
	c_, s_ = np.cos(ha), np.sin(ha)
	shape = lambda v, e: np.sign(v) * np.abs(v) ** e
	hv = np.stack([hp[0][:, None] * np.ones_like(ha), hp[1][:, None] * shape(c_, 0.9), hp[2][:, None] * shape(s_, 0.8) + hp[3][:, None]], -1)
	hrel = scale_field(hs[:, None] / 0.24 * np.ones_like(ha), np.ones_like(hs)[:, None] * ha / TAU * 20)
	fade = np.interp(hs, [0, 0.9, 1.7], [1, 0.75, 0.25])[:, None]
	mouth = np.exp(-((hv[..., 2] + 0.13) / 0.022) ** 2) * (hs[:, None] > 0.55)
	brow = np.exp(-((hs[:, None] - 1.2) / 0.3) ** 2) * np.exp(-((np.abs(c_) - 0.72) / 0.16) ** 2) * (s_ > 0)
	swell = 0.045 * hrel * fade - 0.05 * mouth + 0.12 * brow
	hv[..., 1] += swell * c_
	hv[..., 2] += swell * s_
	hi, hj = np.meshgrid(np.arange(219), np.arange(120), indexing="ij")
	hk = (hj + 1) % 120
	hf = np.stack([hi * 120 + hj, hi * 120 + hk, (hi + 1) * 120 + hk, (hi + 1) * 120 + hj], -1).reshape(-1, 4)
	head = mesh("head", hv.reshape(-1, 3), hf, skin)
	for sgn in (-1, 1):
		for mat, r_, off, sc in ((gold, 0.135, 0.0, (1, 1, 1)), (black, 0.075, 0.088, (0.35, 0.9, 1.25))):
			bpy.ops.mesh.primitive_uv_sphere_add(segments=32, ring_count=16, radius=r_)
			o = bpy.context.object
			bpy.ops.object.shade_smooth()
			o.data.materials.append(mat)
			o.parent = head
			o.location = (1.24, sgn * (0.50 + off * 0.65), 0.235 + off * 0.72)
			o.scale = sc
	w = np.linspace(0, 1, 30)
	tv, tf, tb = [], [], 0
	for sgn in (-1, 1):
		p = np.stack([1.9 + w * 1.25, sgn * np.clip(w - 0.6, 0, 1) ** 1.3 * 0.75, -0.16 - 0.12 * w], 1)
		x, y = sweep(p, 0.035 * (1 - 0.75 * w), 8)
		tv.append(x)
		tf.append(y + tb)
		tb += len(x)
	tongue = mesh("tongue", np.vstack(tv), np.vstack(tf), red)
	tongue.parent = head
	state = {}

	def frame(t):
		c = base.copy()
		amp = 0.13 * np.sin(np.pi * np.clip(s * 1.02, 0, 1))
		c[:, 0] += amp * np.sin(TAU * (3 * s - t))
		c[:, 1] += amp * np.cos(TAU * (3 * s - t) + 0.7)
		sway = np.interp(s, [0.86, 1], [0, 1]) ** 2
		c[:, 0] += sway * 0.28 * math.sin(TAU * t)
		breath = 1 + 0.025 * np.sin(TAU * (2 * s - t))
		v, f = sweep(c, rad * breath, sides)
		nrm = v.reshape(n, sides, 3) - c[:, None]
		nrm /= np.linalg.norm(nrm, axis=2, keepdims=True)
		v = v + (nrm * relief[..., None] * 0.075).reshape(-1, 3)
		if "o" not in state:
			state["o"] = mesh("body", v, f, skin)
		else:
			state["o"].data.vertices.foreach_set("co", v.astype(np.float32).ravel())
			state["o"].data.update()
		d = V(c[-1] - c[-30]).normalized()
		z = (V((0, 0, 1)) - d * d.z).normalized()
		y = z.cross(d)
		p = c[-1]
		head.matrix_world = Matrix(((d.x, y.x, z.x, p[0]), (d.y, y.y, z.y, p[1]), (d.z, y.z, z.z, p[2]), (0, 0, 0, 1))) @ Matrix.Scale(1.2, 4)
		flick = max(0.0, math.sin(TAU * (t * 2))) if t < 0.5 else 0.0
		tongue.scale = (0.72 + 0.28 * flick, 1, 1)
		tongue.location = (0.55 - 0.55 * flick, 0, 0.05 * math.sin(TAU * t * 6) * flick)
	return frame


# ---- 7 shattered crystal ----

def shatter():
	reset(110, bounces=14)
	m = metal("glass", "#d3122c", 0.04, 0.0)
	b = m.node_tree.nodes["Principled BSDF"]
	b.inputs["Transmission Weight"].default_value = 1.0
	b.inputs["Base Color"].default_value = rgb("#ff2238")
	b.inputs["IOR"].default_value = 1.6
	studio(1000, 1300)
	light((0, 0, -7), size=(5, 9), power=700, colour="#ff3a4a")
	light((-3, -10, 5), size=(9, 0.6), power=700, colour="#ff8a94")
	ambient(1.0, 0.25, "#ffd9dd")
	src = slab(8.2, m, 1.1)
	r = rnd(21)
	seeds = []
	bb = [np.array([v.co.x, v.co.y]) for v in src.data.vertices]
	polys = [p * 8.2 for p in outlines()]

	def inside(q):
		for p in polys:
			c = False
			for a, b2 in zip(p, np.roll(p, 1, 0)):
				if (a[1] > q[1]) != (b2[1] > q[1]) and q[0] < (b2[0] - a[0]) * (q[1] - a[1]) / (b2[1] - a[1]) + a[0]:
					c = not c
			if c:
				return True
		return False
	while len(seeds) < 62:
		q = r.uniform([-4.2, -3.5], [4.2, 3.5])
		if inside(q) and all(np.hypot(*(q - o[:2])) > 0.42 for o in seeds):
			seeds.append(np.array([*q, r.uniform(0.15, 0.95)]))
	shards = []
	for i, c in enumerate(seeds):
		bm = bmesh.new()
		bm.from_mesh(src.data)
		bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-4)
		order = sorted(range(len(seeds)), key=lambda j: np.linalg.norm(seeds[j] - c))[1:26]
		for j in order:
			d = seeds[j] - c
			geom = bm.verts[:] + bm.edges[:] + bm.faces[:]
			if not bm.faces:
				break
			res = bmesh.ops.bisect_plane(bm, geom=geom, plane_co=(c + seeds[j]) / 2, plane_no=d, clear_outer=True)
			edges = [e for e in res["geom_cut"] if isinstance(e, bmesh.types.BMEdge)]
			if edges:
				bmesh.ops.holes_fill(bm, edges=edges)
		if len(bm.verts) < 4:
			bm.free()
			continue
		bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
		pts = np.array([v.co[:] for v in bm.verts])
		mid = pts.mean(0)
		bmesh.ops.translate(bm, verts=bm.verts, vec=-V(mid))
		bmesh.ops.bevel(bm, geom=[e for e in bm.edges if e.calc_face_angle(0) > 0.3], offset=0.022, segments=1, affect="EDGES", clamp_overlap=True)
		me = bpy.data.meshes.new("shard")
		bm.to_mesh(me)
		bm.free()
		me.materials.append(m)
		o = link(bpy.data.objects.new("shard", me))
		out = np.array([mid[0], mid[1] * 1.45 + 0.6, 0]) * r.uniform(0.35, 0.95) + r.normal(0, 0.55, 3) + [0, 0, r.uniform(-0.6, 1.8)]
		shards.append((o, mid, out, V(r.normal(size=3)).normalized(), r.uniform(0.6, 2.4) * r.choice([-1, 1]), r.uniform(0, 0.08)))
	bpy.data.objects.remove(src)

	def frame(t):
		for o, mid, out, ax, turn, lag in shards:
			# bursts open fast, hangs, is pulled back together
			k = 0.42 * ease((t - 0.30 - lag * 0.3) / 0.13) ** 0.6 * (1 - ease((t - 0.52 - lag) / 0.30))
			drift = 1 + 0.16 * math.sin(math.pi * min(max((t - 0.35) / 0.4, 0), 1))
			o.location = V(mid + out * k * drift) + V((0, 0, -0.55))
			o.rotation_mode = "AXIS_ANGLE"
			o.rotation_axis_angle = (turn * k * drift, *ax)
	return frame


# ---- 8 smoke ----

def wraith():
	reset(64)
	ambient(0.9, 0.25)
	logo(8.0, metal("m", "#f4f4f6", 0.22, 0.0, coat=1.0), y=-1.6, z=0.3)
	light((-7, 10, 9), size=(3, 8), power=900)
	light((9, 2, 5), size=(0.7, 14), power=500, colour="#cfd8ff")
	planes = [picture(BUILD / "smoke_000.png", -0.5, 1.0), picture(BUILD / "smoke_000.png", 1.3, 0.16, alpha=True)]
	nodes = [n for o in planes for n in o.data.materials[0].node_tree.nodes if n.type == "TEX_IMAGE"]
	images = [bpy.data.images.load(str(BUILD / f"smoke_{i:03d}.png")) for i in range(FRAMES)]

	def frame(t):
		for n in nodes:
			n.image = images[int(round(t * FRAMES)) % FRAMES]
	return frame


# ---- 9 wings ----

def feather(length, width, seed, mat):
	"""One feather: a curved shaft and two vanes of separate barbs with a few natural splits."""
	r = rnd(seed)
	n = int(46 + length * 16)
	s = np.linspace(0.0, 1, n)
	cx = 0.07 * length * s ** 2
	shaft = np.stack([cx, -s * length, 0.05 * length * np.sin(s * 2.2) * 0.35], 1)
	v, f = sweep(shaft, 0.026 * (1 - 0.85 * s) * (0.6 + length * 0.18), 6)
	v, f = [v], [f]
	base = len(v[0])
	outline = np.clip(np.sin(np.pi * np.clip(s * 0.97 + 0.02, 0, 1) ** 0.62), 0, 1) ** 0.55
	for sgn, wide in ((-1, 0.62), (1, 1.0)):
		gap = np.cumsum(r.normal(0, 0.02, n))
		split = np.zeros(n)
		for _ in range(3):
			c = r.uniform(0.35, 0.95)
			split += np.where(np.abs(s - c) < 0.02, 1, 0)
		for i in range(4, n - 1):
			w = width * wide * outline[i] * (1 - 0.35 * split[i]) * r.uniform(0.94, 1.03)
			p0 = shaft[i]
			back = length * 0.13 * (0.5 + w / width)
			q = np.linspace(0, 1, 6)
			x = p0[0] + sgn * w * q
			y = p0[1] - back * q ** 1.35 - 0.05 * split[i] * q
			z = p0[2] + 0.09 * width * np.sin(q * 2.6) - 0.05 * q ** 2 + 0.012 * (i % 2)
			th = length / n * 0.60 * (1 - 0.55 * q)
			a = np.stack([x, y + th, z + 0.008], 1)
			b = np.stack([x, y - th, z - 0.012], 1)
			v.append(np.vstack([a, b]))
			k = np.arange(5)
			f.append(np.stack([k, k + 6, k + 7, k + 1], 1) + base)
			base += 12
	return mesh("feather", np.vstack(v), np.vstack(f), mat)


def seraph():
	reset(110)
	ambient(0.6, 0.0)
	logo(6.6, metal("m", "#ffffff", 0.12), y=-0.6, z=1.7, relief=0.5)
	m = metal("f", "#7d8493", 0.45, 0.0)
	m.node_tree.nodes["Principled BSDF"].inputs["Subsurface Weight"].default_value = 0.0
	light((0, 12, 7), size=(9, 1.4), power=1900, colour="#ffffff")
	light((-9, 3, 3.0), size=(0.8, 13), power=600, colour="#cfdcff")
	light((9, 3, 3.0), size=(0.8, 13), power=600, colour="#cfdcff")
	light((0, 1, 16), size=(2, 6), power=300)
	kinds = {}

	def make(length, width, q):
		key = (round(length * 4) / 4, round(width, 1), q % 4)
		if key not in kinds:
			o = feather(key[0], key[1], hash(key) % 999, m)
			kinds[key] = o.data
			bpy.data.objects.remove(o)
		return link(bpy.data.objects.new("f", kinds[key]))
	r = rnd(4)
	# the arm of the right wing: shoulder -> wrist -> tip; feathers fan from pointing down to pointing up and out
	arm = smooth_path([(0.5, 0.6, 0), (1.5, 2.9, 0.1), (2.7, 5.0, 0.2), (3.7, 6.5, 0.1), (4.2, 7.2, 0)], 200)
	rows = [  # count, from, to, length from/to, width, z, angle from/to (0 = down, + = outwards)
		(17, 0.10, 0.97, (4.4, 6.6), 0.46, -0.30, (-8, 16)),
		(17, 0.06, 0.96, (3.1, 4.2), 0.42, -0.12, (-4, 24)),
		(19, 0.04, 0.96, (1.9, 2.5), 0.36, 0.06, (0, 32)),
		(22, 0.02, 0.97, (1.1, 1.4), 0.30, 0.22, (6, 42)),
		(26, 0.0, 0.99, (0.65, 0.8), 0.24, 0.34, (16, 58))]
	plumes = []
	for ri, (count, a, b, (l0, l1), width, z, (d0, d1)) in enumerate(rows):
		for i in range(count):
			k = i / (count - 1)
			at = a + (b - a) * k
			p = arm[int(at * 199)]
			ln = (l0 + (l1 - l0) * k) * r.uniform(0.94, 1.05)
			ang = d0 + (d1 - d0) * k + r.normal(0, 1.4)
			jit = r.normal(0, 0.03)
			for sgn in (-1, 1):
				plumes.append((make(ln, width, i + ri), sgn, p, z + 0.018 * i + jit, ang, k, ri))
	falling = [(make(1.25, 0.24, q), r.uniform(-4, 4), r.random(), r.uniform(2.2, 3.2), r.uniform(-1, 1)) for q in range(4)]

	def frame(t):
		beat = math.sin(TAU * t)
		for o, sgn, p, z, ang, k, ri in plumes:
			lift = math.radians(3.2) * math.sin(TAU * t - k * 0.9)
			open_ = 5.5 * math.sin(TAU * t - 0.5 - k * 1.1) * k
			c, s = math.cos(lift), math.sin(lift)
			x, y = p[0] * c - p[1] * s, p[0] * s + p[1] * c
			o.matrix_world = Matrix.Translation((sgn * (x + 0.05), y - 0.2, z - 0.4 * k * (1 + 0.3 * beat))) @ Matrix.Scale(-1 if sgn < 0 else 1, 4, (1, 0, 0)) @ \
				Matrix.Rotation(math.radians(ang + open_), 4, "Z") @ Matrix.Rotation(math.radians(9), 4, "Y")
		for o, x, ph, z, q in falling:
			u = (ph + t) % 1
			sw = math.sin(TAU * (2 * u + q))
			o.matrix_world = Matrix.Translation((x + 0.7 * sw, 9.2 - 18.4 * u, z)) @ Matrix.Rotation(0.9 * math.cos(TAU * (2 * u + q)) + q, 4, "Z") @ \
				Matrix.Rotation(0.7 * sw, 4, "Y")
	return frame


# ---- 10 frost blade ----

def frostbane():
	reset(110)
	ambient(0.6, 0.06, "#cfe2ff")
	logo(8.4, metal("m", "#c9d8e8", 0.16, scratches=0.08), y=-0.6, z=0.9)
	backdrop("#010102", -4, 0.7, bump=0.25)
	studio(620, 1100, cool="#a9ccff")
	sweep_at = sweeper(1700, colour="#dcebff")
	steel = metal("blade", "#dfe6ee", 0.13, scratches=0.12)
	dark = metal("grip", "#101216", 0.45, 0.6, bump=0.4, bump_scale=8)
	trim = metal("trim", "#aab4c0", 0.16, scratches=0.15)
	ice = glow("ice", "#4fb4ff", 5)
	z0 = -0.9
	# blade: tapering diamond section with a fuller
	n = 160
	s = np.linspace(0, 1, n)
	half = np.where(s < 0.9, 0.62 - 0.17 * s / 0.9, 0.45 * (1 - ((s - 0.9) / 0.1) ** 1.5))
	xs = np.array([-1, -0.62, -0.3, -0.2, 0, 0.2, 0.3, 0.62, 1.0])
	hz = np.array([0, 0.62, 1.0, 0.55, 0.45, 0.55, 1.0, 0.62, 0]) * 0.17
	v = np.stack([half[:, None] * xs, np.repeat(4.35 - s[:, None] * 11.6, 9, 1), hz[None] * (half / 0.62)[:, None] + z0], -1)
	i, j = np.meshgrid(np.arange(n - 1), np.arange(8), indexing="ij")
	f = np.stack([i * 9 + j, (i + 1) * 9 + j, (i + 1) * 9 + j + 1, i * 9 + j + 1], -1).reshape(-1, 4)
	mesh("blade", v.reshape(-1, 3), f, steel, smooth=False)
	# guard: two drawn-out points curving to the blade
	for sgn in (-1, 1):
		c = smooth_path([(0, 4.45, z0), (sgn * 1.0, 4.5, z0), (sgn * 2.0, 4.15, z0), (sgn * 2.75, 3.3, z0)], 90)
		w = np.linspace(0, 1, 90)
		x, y = sweep(c, 0.30 * (1 - w) ** 0.55 + 0.012, 4, squash=1.2)
		mesh("guard", x, y, trim, smooth=False)
		c = smooth_path([(sgn * 0.5, 4.6, z0), (sgn * 1.05, 5.05, z0), (sgn * 1.7, 5.3, z0)], 50)
		x, y = sweep(c, 0.15 * (1 - np.linspace(0, 1, 50)) ** 0.7 + 0.008, 4)
		mesh("spike", x, y, trim, smooth=False)
	gy = np.linspace(4.5, 7.0, 260)
	x, y = sweep(np.stack([0 * gy, gy, 0 * gy + z0], 1), 0.2 + 0.035 * np.abs(np.sin((gy - 4.5) * 9)), 20)
	mesh("grip", x, y, dark)
	for loc, r_, mat, sc in (((0, 7.25, z0), 0.36, trim, (1, 1, 0.8)), ((0, 7.25, z0 + 0.24), 0.17, ice, (1, 1, 0.6)), ((0, 4.5, z0 + 0.22), 0.2, ice, (0.8, 1.35, 0.6))):
		bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=2, radius=r_, location=loc)
		bpy.context.object.scale = sc
		bpy.context.object.data.materials.append(mat)
	# runes in the fuller, lit one after another
	runes = []
	glyphs = [[(0, 0, 0, 1), (0, 1, .6, .7), (0, .6, .6, .3)], [(0, 0, 0, 1), (0, .8, .6, .4), (.6, 0, .6, 1)], [(0, 0, .6, 1), (.6, 0, 0, 1)], [(0.3, 0, .3, 1), (.3, 1, 0, .6), (.3, 1, .6, .6)],
	          [(0, 0, 0, 1), (0, 1, .6, .5), (.6, .5, 0, 0)], [(0, .5, .3, 1), (.3, 1, .6, .5), (.6, .5, .3, 0), (.3, 0, 0, .5)], [(0, 1, .6, .66), (.6, .66, 0, .33), (0, .33, .6, 0)]]
	for q in range(9):
		mat = glow(f"rune{q}", "#58bcff", 4)
		v, fc, base = [], [], 0
		y0 = 3.1 - q * 0.86
		for x0, a, x1, b in glyphs[(q * 3) % 7]:
			p = np.linspace([(x0 - .3) * 0.42, y0 + a * 0.5, z0 + 0.115], [(x1 - .3) * 0.42, y0 + b * 0.5, z0 + 0.115], 4)
			x, y = sweep(p, 0.026, 6)
			v.append(x)
			fc.append(y + base)
			base += len(x)
		mesh("rune", np.vstack(v), np.vstack(fc), mat)
		runes.append(mat.node_tree.nodes["Principled BSDF"].inputs["Emission Strength"])
	light((0, -11, 5), size=(8, 1), power=900, colour="#7fb6ff")
	snow = sparks(46, 8, glow("snow", "#dff0ff", 0.9), up=-1, radius=(0.014, 0.036), z=(-2, 3))

	def frame(t):
		sweep_at(t)
		snow(t)
		for q, e in enumerate(runes):
			d = ((t - 0.15 - q * 0.05 + 0.5) % 1) - 0.5
			e.default_value = 0.8 + 11 * math.exp(-(d / (0.05 if d < 0 else 0.16)) ** 2)
	return frame


if __name__ == "__main__":
	import time
	args = sys.argv[sys.argv.index("--") + 1:]
	name, frames = args[0], [int(v) for v in args[1].split(",")] if len(args) > 1 else range(FRAMES)
	frame = globals()[name]()
	out = BUILD / "render" / name
	out.mkdir(parents=True, exist_ok=True)
	for i in frames:
		t0 = time.time()
		frame(i / FRAMES)
		bpy.context.scene.render.filepath = str(out / f"{i:03d}.png")
		bpy.ops.render.render(write_still=True)
		print("FRAME", name, i, round(time.time() - t0, 1), flush=True)
