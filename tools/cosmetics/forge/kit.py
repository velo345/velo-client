"""Blender side of the Forge cloaks: real geometry, real materials, path traced. Run through make.py.

World: x -5..5, y -8..8 is exactly the outside face of the cape at z = 0, +z points to the camera.
Everything animates on the loop phase t (0..1) with whole-number periods, so the last frame runs into the first.
"""
import math
import re
from pathlib import Path

import bmesh
import bpy
import numpy as np
from mathutils import Matrix, Vector

ROOT = Path(__file__).resolve().parents[3]
TAU = 2 * math.pi
V = Vector


def rnd(seed):
	return np.random.default_rng(seed)


def ease(v):
	v = min(max(v, 0.0), 1.0)
	return v * v * (3 - 2 * v)


# ---- scene ----

def reset(samples=96, size=(640, 1024), exposure=0.0, bounces=8):
	bpy.ops.wm.read_factory_settings(use_empty=True)
	s = bpy.context.scene
	s.render.engine = "CYCLES"
	prefs = bpy.context.preferences.addons["cycles"].preferences
	for kind in ("OPTIX", "CUDA"):
		try:
			prefs.compute_device_type = kind
			prefs.get_devices()
			if any(d.type == kind for d in prefs.devices):
				for d in prefs.devices:
					d.use = d.type == kind
				s.cycles.device = "GPU"
				break
		except TypeError:
			continue
	s.cycles.samples = samples
	s.cycles.use_denoising = True
	s.cycles.max_bounces = bounces
	s.cycles.transparent_max_bounces = 24
	s.cycles.seed = 7
	s.cycles.sample_clamp_indirect = 6
	s.render.use_persistent_data = True
	s.render.resolution_x, s.render.resolution_y = size
	s.render.image_settings.file_format = "PNG"
	s.view_settings.view_transform = "Standard"
	s.view_settings.exposure = exposure
	w = bpy.data.worlds.new("w")
	w.use_nodes = True
	w.node_tree.nodes["Background"].inputs[0].default_value = (0, 0, 0, 1)
	s.world = w
	cam = bpy.data.cameras.new("cam")
	o = link(bpy.data.objects.new("cam", cam))
	dist = 38
	o.location = (0, 0, dist)
	cam.sensor_fit = "VERTICAL"
	cam.angle = 2 * math.atan(8 / dist)
	cam.clip_end = 500
	s.camera = o
	return s


def link(o):
	bpy.context.scene.collection.objects.link(o)
	return o


def rgb(value, k=1.0):
	v = value.lstrip("#")
	f = lambda c: c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4
	return tuple(f(int(v[i:i + 2], 16) / 255) * k for i in (0, 2, 4)) + (1.0,)


def metal(name, colour="#cfd2d8", rough=0.18, metallic=1.0, scratches=0.0, bump=0.0, bump_scale=6.0, coat=0.0):
	"""Physically based metal/lacquer with optional worn roughness and hammered bump."""
	m = bpy.data.materials.new(name)
	m.use_nodes = True
	nt = m.node_tree
	b = nt.nodes["Principled BSDF"]
	b.inputs["Base Color"].default_value = rgb(colour)
	b.inputs["Metallic"].default_value = metallic
	b.inputs["Roughness"].default_value = rough
	b.inputs["Coat Weight"].default_value = coat
	co = nt.nodes.new("ShaderNodeTexCoord")
	if scratches:
		mp = nt.nodes.new("ShaderNodeMapping")
		mp.inputs["Scale"].default_value = (1.5, 5, 1.5)
		mp.inputs["Rotation"].default_value = (0, 0, 0.6)
		n = nt.nodes.new("ShaderNodeTexNoise")
		n.inputs["Scale"].default_value = 2.4
		n.inputs["Detail"].default_value = 5
		r = nt.nodes.new("ShaderNodeMapRange")
		r.inputs["From Min"].default_value, r.inputs["From Max"].default_value = 0.35, 0.7
		r.inputs["To Min"].default_value, r.inputs["To Max"].default_value = max(rough - scratches * 0.4, 0.03), rough + scratches
		nt.links.new(co.outputs["Object"], mp.inputs[0])
		nt.links.new(mp.outputs[0], n.inputs["Vector"])
		nt.links.new(n.outputs["Fac"], r.inputs["Value"])
		nt.links.new(r.outputs[0], b.inputs["Roughness"])
	if bump:
		n = nt.nodes.new("ShaderNodeTexNoise")
		n.inputs["Scale"].default_value = bump_scale
		n.inputs["Detail"].default_value = 8
		u = nt.nodes.new("ShaderNodeBump")
		u.inputs["Strength"].default_value = bump
		u.inputs["Distance"].default_value = 0.08
		nt.links.new(co.outputs["Object"], n.inputs["Vector"])
		nt.links.new(n.outputs["Fac"], u.inputs["Height"])
		nt.links.new(u.outputs[0], b.inputs["Normal"])
	return m


def glow(name, colour, strength):
	m = bpy.data.materials.new(name)
	m.use_nodes = True
	b = m.node_tree.nodes["Principled BSDF"]
	b.inputs["Base Color"].default_value = (0, 0, 0, 1)
	b.inputs["Emission Color"].default_value = rgb(colour)
	b.inputs["Emission Strength"].default_value = strength
	return m


def ambient(top=0.35, low=0.02, colour="#dfe6ff", bands=None):
	"""A soft sky that only reflections see: keeps metal readable while the background stays black."""
	nt = bpy.context.scene.world.node_tree
	bg = nt.nodes["Background"]
	co, sep, ramp, path, mix = (nt.nodes.new("ShaderNode" + n) for n in ("TexCoord", "SeparateXYZ", "ValToRGB", "LightPath", "Mix"))
	nt.links.new(co.outputs["Generated"], sep.inputs[0])
	nt.links.new(sep.outputs["Y"], ramp.inputs[0])
	c = rgb(colour)
	e = ramp.color_ramp.elements
	e[0].position, e[0].color = 0.0, tuple(v * low for v in c[:3]) + (1,)
	e[1].position, e[1].color = 0.75, tuple(v * top for v in c[:3]) + (1,)
	for at, v in bands or ():   # hard horizon bands: what makes chrome look like chrome
		n = e.new(at)
		n.color = tuple(k * v for k in c[:3]) + (1,)
	mix.data_type = "RGBA"
	nt.links.new(path.outputs["Is Camera Ray"], mix.inputs["Factor"])
	nt.links.new(ramp.outputs[0], mix.inputs["A"])
	mix.inputs["B"].default_value = (0, 0, 0, 1)
	nt.links.new(mix.outputs["Result"], bg.inputs[0])


def light(loc, target=(0, 0, 0), size=(4, 1), power=400, colour="#ffffff", roll=0.0):
	d = bpy.data.lights.new("area", "AREA")
	d.shape = "RECTANGLE"
	d.size, d.size_y = size
	d.energy = power
	d.color = rgb(colour)[:3]
	o = link(bpy.data.objects.new("area", d))
	o.location = loc
	o.rotation_euler = ((V(target) - V(loc)).to_track_quat("-Z", "Y") @ Matrix.Rotation(roll, 4, "Z").to_quaternion()).to_euler()
	o.visible_camera = False
	return o


# ---- geometry ----

def mesh(name, verts, faces, mat=None, smooth=True, uv=None):
	me = bpy.data.meshes.new(name)
	verts = np.asarray(verts, np.float32)
	faces = np.asarray(faces, np.int32) if not isinstance(faces, list) else faces
	if isinstance(faces, list):
		me.from_pydata(verts.tolist(), [], faces)
	else:
		n, k = faces.shape
		me.vertices.add(len(verts))
		me.vertices.foreach_set("co", verts.ravel())
		me.loops.add(n * k)
		me.loops.foreach_set("vertex_index", faces.ravel())
		me.polygons.add(n)
		me.polygons.foreach_set("loop_start", np.arange(n, dtype=np.int32) * k)
	if uv is not None:
		layer = me.uv_layers.new(name="uv")
		idx = np.empty(len(me.loops), np.int32)
		me.loops.foreach_get("vertex_index", idx)
		layer.data.foreach_set("uv", np.asarray(uv, np.float32)[idx].ravel())
	me.update(calc_edges=True)
	me.validate()
	if smooth:
		me.polygons.foreach_set("use_smooth", np.ones(len(me.polygons), bool))
	if mat:
		me.materials.append(mat)
	return link(bpy.data.objects.new(name, me))


def height_mesh(name, h, mask, extent, mat, z=0.0):
	"""A height field (rows top to bottom) as a mesh; extent = (x0, x1, y_top, y_bottom)."""
	H, W = h.shape
	xs = np.linspace(extent[0], extent[1], W)
	ys = np.linspace(extent[2], extent[3], H)
	gx, gy = np.meshgrid(xs, ys)
	idx = np.arange(H * W).reshape(H, W)
	q = mask[:-1, :-1] & mask[1:, :-1] & mask[:-1, 1:] & mask[1:, 1:]
	f = np.stack([idx[:-1, :-1][q], idx[1:, :-1][q], idx[1:, 1:][q], idx[:-1, 1:][q]], 1)
	used = np.unique(f)
	new = np.full(H * W, -1)
	new[used] = np.arange(len(used))
	v = np.stack([gx.ravel(), gy.ravel(), h.ravel() + z], 1)[used]
	return mesh(name, v, new[f], mat)


def sweep(c, radius, sides=16, twist=0.0, squash=1.0):
	"""A tube along centreline c (n, 3) with per-sample radius -> verts, faces, uv. Parallel transported frame."""
	c = np.asarray(c, float)
	n = len(c)
	radius = np.broadcast_to(np.asarray(radius, float), n)
	d = np.gradient(c, axis=0)
	d /= np.linalg.norm(d, axis=1)[:, None]
	up = np.zeros_like(c)
	u = np.cross(d[0], [0.13, 0.2, 1.0])
	for i in range(n):
		u = u - d[i] * (u @ d[i])
		u /= np.linalg.norm(u)
		up[i] = u
	side = np.cross(d, up)
	a = np.arange(sides) / sides * TAU
	ang = a[None, :] + (np.linspace(0, 1, n) * twist)[:, None]
	p = c[:, None] + radius[:, None, None] * (np.cos(ang)[..., None] * up[:, None] + squash * np.sin(ang)[..., None] * side[:, None])
	i, j = np.meshgrid(np.arange(n - 1), np.arange(sides), indexing="ij")
	k = (j + 1) % sides
	f = np.stack([i * sides + j, i * sides + k, (i + 1) * sides + k, (i + 1) * sides + j], -1).reshape(-1, 4)
	return p.reshape(-1, 3), f


def smooth_path(points, samples=300):
	pts = np.array(points, float)
	pts = np.vstack([2 * pts[0] - pts[1], pts, 2 * pts[-1] - pts[-2]])
	out = []
	for i in range(1, len(pts) - 2):
		s = np.linspace(0, 1, 60, endpoint=False)[:, None]
		a, b, c, d = pts[i - 1:i + 3]
		out.append(0.5 * (2 * b + (c - a) * s + (2 * a - 5 * b + 4 * c - d) * s ** 2 + (3 * b - a - 3 * c + d) * s ** 3))
	out = np.vstack(out + [pts[-2][None]])
	length = np.concatenate([[0], np.cumsum(np.linalg.norm(np.diff(out, axis=0), axis=1))])
	at = np.linspace(0, length[-1], samples)
	return np.stack([np.interp(at, length, out[:, k]) for k in range(3)], 1)


# ---- the Velo mark ----

def outlines():
	"""The three exact brand polygons, centred, width 1, y up."""
	svg = (ROOT / "design/brand/velo-logo.svg").read_text()
	return [(np.array([[float(v) for v in q.split(",")] for q in p.split()]) - 250) / 485.7 * [1, -1]
	        for p in re.findall(r'<polygon points="([^"]+)" fill="#c60f2a"/>', svg)]


def logo(width, mat, z=0.0, relief=0.42, x=0.0, y=0.0, side=None, depth=0.5):
	"""The mark as chiselled metal: the brand's bevels as real ridges (exact distance field), on a solid base."""
	d = np.load(ROOT / "build/forge/logo.npz")
	h = d["h"] * width * relief * 2
	o = height_mesh("logo", h, d["mask"], (-0.5 * width, 0.5 * width, float(d["top"]) * width, -float(d["top"]) * width), mat)
	b = slab(width, side or mat, depth)
	b.parent = o
	b.location.z = -depth
	o.location = (x, y, z)
	return o


def slab(width, mat, depth=0.5, bevel=0.0):
	cu = bpy.data.curves.new("slab", "CURVE")
	cu.dimensions = "2D"
	cu.fill_mode = "BOTH"
	cu.extrude = depth / 2
	cu.bevel_depth = bevel
	for p in outlines():
		s = cu.splines.new("POLY")
		s.points.add(len(p) - 1)
		for q, (a, b) in zip(s.points, p * width):
			q.co = (a, b, 0, 1)
		s.use_cyclic_u = True
	o = link(bpy.data.objects.new("slab", cu))
	dg = bpy.context.evaluated_depsgraph_get()
	me = bpy.data.meshes.new_from_object(o.evaluated_get(dg))
	bpy.data.objects.remove(o)
	me.transform(Matrix.Translation((0, 0, depth / 2)))
	me.materials.clear()
	me.materials.append(mat)
	return link(bpy.data.objects.new("slab", me))


def backdrop(colour="#050507", z=-6, rough=0.55, bump=0.0):
	m = metal("back", colour, rough, 0.0, bump=bump, bump_scale=0.6)
	m.node_tree.nodes["Principled BSDF"].inputs["Specular IOR Level"].default_value = 0.0
	return mesh("back", [(-30, -30, z), (30, -30, z), (30, 30, z), (-30, 30, z)], [(0, 1, 2, 3)], m, smooth=False)


def picture(path, z, strength=1.0, alpha=False, size=(10, 16), camera=True):
	"""An image plane that emits light (fire, smoke, stars); alpha: black = see-through."""
	k = 1 - z / 38
	w, h = size[0] / 2 * k, size[1] / 2 * k
	m = bpy.data.materials.new("pic")
	m.use_nodes = True
	nt = m.node_tree
	nt.nodes.clear()
	tex = nt.nodes.new("ShaderNodeTexImage")
	tex.image = bpy.data.images.load(str(path))
	tex.extension = "EXTEND"
	em = nt.nodes.new("ShaderNodeEmission")
	em.inputs[1].default_value = strength
	out = nt.nodes.new("ShaderNodeOutputMaterial")
	nt.links.new(tex.outputs[0], em.inputs[0])
	if alpha:
		add = nt.nodes.new("ShaderNodeAddShader")
		nt.links.new(em.outputs[0], add.inputs[0])
		nt.links.new(nt.nodes.new("ShaderNodeBsdfTransparent").outputs[0], add.inputs[1])
		nt.links.new(add.outputs[0], out.inputs[0])
	else:
		nt.links.new(em.outputs[0], out.inputs[0])
	o = mesh("pic", [(-w, -h, z), (w, -h, z), (w, h, z), (-w, h, z)], [(0, 1, 2, 3)], m, False,
	         uv=[(0, 0), (1, 0), (1, 1), (0, 1)])
	o.visible_camera = camera
	return o
