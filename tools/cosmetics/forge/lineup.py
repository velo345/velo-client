"""Players from behind wearing capes, for judging them at game size:
blender -b -P lineup.py -- out.png frame.png[,frame.png...] (cape textures in the 64 x 32 layout)."""
import math
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from kit import *  # noqa: E402,F403
from kit import V, bpy  # noqa: E402

out, files = sys.argv[sys.argv.index("--") + 1:][:2]
files = files.split(",")
row = (len(files) + 1) // 2 if len(files) > 5 else len(files)
rows = math.ceil(len(files) / row)
s = reset(48, (row * 300, rows * 560))
s.world.node_tree.nodes["Background"].inputs[0].default_value = (0.42, 0.47, 0.55, 1)
cam = s.camera
cam.data.type = "ORTHO"
cam.data.sensor_fit = "VERTICAL"
cam.data.ortho_scale = rows * 40
light((-60, 90, 90), size=(40, 40), power=260000)


def box(size, at, mat, uv=None, parent=None):
	x, y, z = (v / 2 for v in size)
	v = [(-x, -y, z), (x, -y, z), (x, y, z), (-x, y, z), (-x, -y, -z), (x, -y, -z), (x, y, -z), (-x, y, -z)]
	f = [(0, 1, 2, 3), (5, 4, 7, 6), (1, 5, 6, 2), (4, 0, 3, 7), (3, 2, 6, 7), (4, 5, 1, 0)]
	o = mesh("box", v, f, mat, False)
	if uv:
		layer = o.data.uv_layers.new(name="uv")
		for p, (a, b, c, d) in zip(o.data.polygons, uv):
			for li, q in zip(p.loop_indices, ((a, d), (c, d), (c, b), (a, b))):
				layer.data[li].uv = (q[0] / 64, 1 - q[1] / 32)
	o.location = at
	o.parent = parent
	return o


tone = lambda n, c: metal(n, c, 0.9, 0.0)
hair, shirt, skin, legs = tone("hair", "#2b211b"), tone("shirt", "#23252b"), tone("skin", "#b98a6a"), tone("legs", "#17181c")
for i, path in enumerate(files):
	root = link(bpy.data.objects.new("player", None))
	root.location = ((i % row - (row - 1) / 2) * 21.4, (rows / 2 - 0.5 - i // row) * 40 - 16, 0)
	root.rotation_euler = (math.radians(8), math.radians(-24), 0)
	box((8, 8, 8), (0, 28, 0), hair, parent=root)
	box((8, 12, 4), (0, 18, 0), shirt, parent=root)
	for sx in (-1, 1):
		box((3.9, 12, 4), (sx * 6, 18, 0), shirt, parent=root)
		box((3.95, 3, 4.05), (sx * 6, 12.4, 0), skin, parent=root)
		box((3.9, 12, 3.9), (sx * 2, 6, 0), legs, parent=root)
	m = tone(f"cape{i}", "#ffffff")
	t = m.node_tree.nodes.new("ShaderNodeTexImage")
	t.image = bpy.data.images.load(path)
	m.node_tree.links.new(t.outputs[0], m.node_tree.nodes["Principled BSDF"].inputs["Base Color"])
	hinge = link(bpy.data.objects.new("hinge", None))
	hinge.parent = root
	hinge.location = (0, 24, 2.6)
	hinge.rotation_euler = (math.radians(-9), 0, 0)
	box((10, 16, 1), (0, -8, 0), m, [(1, 1, 11, 17), (12, 1, 22, 17), (11, 1, 12, 17), (0, 1, 1, 17), (1, 0, 11, 1), (11, 0, 21, 1)], hinge)
s.render.filepath = out
bpy.ops.render.render(write_still=True)
