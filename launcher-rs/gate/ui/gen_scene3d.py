#!/usr/bin/env python3
"""Writes corpus/scene3d.json: the 3D engine gate's scenes (read by Dump3D.java and examples/scene3d_gate.rs)."""
import json, os

def lights(amb=150):
    return [
        {"t": "ambient", "color": "#%02x%02x%02x" % (amb, amb, amb)},
        {"t": "point", "color": "#e6e6e6", "translate": [-120, -120, -120]},
        {"t": "point", "color": "#999999", "translate": [120, -48, -120]},
    ]

def cam(z=-40, fov=30):
    return {"t": "camera", "fov": fov, "near": 0.1, "far": 1000, "translate": [0, 0, z]}

def quad(w, h, mat, extra=None):
    hw, hh = w / 2, h / 2
    o = {"t": "mesh", "points": [-hw, -hh, 0, hw, -hh, 0, hw, hh, 0, -hw, hh, 0], "tex": [0, 0, 1, 0, 1, 1, 0, 1],
         "faces": [0, 0, 1, 1, 2, 2, 0, 0, 2, 2, 3, 3], "mat": mat, "cull": "none"}
    o.update(extra or {})
    return o

def tri(pts, mat, cull):
    return {"t": "mesh", "points": [c for p in pts for c in p], "tex": [0, 0, 1, 0, 0, 1], "faces": [0, 0, 1, 1, 2, 2], "mat": mat, "cull": cull}

def cube_mesh(s, smooth, mat, extra=None):
    extra = dict(extra or {})
    uv = extra.pop("uv", False)
    h = s / 2
    pts = [-h, -h, -h, h, -h, -h, h, h, -h, -h, h, -h, -h, -h, h, h, -h, h, h, h, h, -h, h, h]
    quads = [[3, 2, 1, 0], [6, 7, 4, 5], [7, 3, 0, 4], [2, 6, 5, 1], [0, 1, 5, 4], [7, 6, 2, 3]]
    faces = []
    for q in quads:
        for t, ti in (([q[0], q[1], q[2]], [0, 1, 2]), ([q[0], q[2], q[3]], [0, 2, 3])):
            for p, k in zip(t, ti):
                faces += [p, k if uv else 0]
    o = {"t": "mesh", "points": pts, "tex": [0, 0, 1, 0, 1, 1, 0, 1] if uv else [0, 0], "faces": faces, "mat": mat, "cull": "none"}
    if smooth is not None:
        o["smooth"] = [smooth] * 12
    o.update(extra)
    return o

red = {"diffuse": "#c04040"}
blue = {"diffuse": "#4080c0"}
rot = [{"k": "rotate", "a": 30, "axis": "y"}, {"k": "rotate", "a": 20, "axis": "x"}]
S = []
def scene(name, nodes, w=160, h=160, **kw):
    d = {"name": name, "w": w, "h": h, "nodes": [cam(kw.pop("z", -40), kw.pop("fov", 30))] + nodes}
    d.update(kw)
    S.append(d)

scene("box_lit", lights() + [{"t": "box", "w": 10, "h": 10, "d": 10, "mat": red, "transforms": rot}])
scene("box_ambient", lights()[:1] + [{"t": "box", "w": 10, "h": 10, "d": 10, "mat": red, "transforms": rot}])
scene("sphere_spec", lights() + [{"t": "sphere", "r": 6, "mat": dict(blue, spec="#ffffff", power=32)}])
scene("sphere_nospec", lights() + [{"t": "sphere", "r": 6, "mat": blue}])
scene("sphere_spec_dim", lights() + [{"t": "sphere", "r": 6, "mat": dict(blue, spec="#ffffff59", power=18)}])
tris = [tri([(-8, -4, 0), (-2, -4, 0), (-5, 4, 0)], red, "back"), tri([(8, -4, 0), (5, 4, 0), (2, -4, 0)], blue, "back")]
scene("winding_back", [{"t": "ambient", "color": "#808080"}, {"t": "point", "color": "#ffffff", "translate": [0, 0, -100]}] + tris)
tris = [tri([(-8, -4, 0), (-2, -4, 0), (-5, 4, 0)], red, "none"), tri([(8, -4, 0), (5, 4, 0), (2, -4, 0)], blue, "none")]
scene("winding_none_front_light", [{"t": "ambient", "color": "#202020"}, {"t": "point", "color": "#ffffff", "translate": [0, 0, -100]}] + tris)
scene("winding_none_back_light", [{"t": "ambient", "color": "#202020"}, {"t": "point", "color": "#ffffff", "translate": [0, 0, 100]}] + tris)
for n, sm in (("empty", None), ("one", 1), ("zero", 0)):
    scene("cube_smooth_" + n, lights(90) + [cube_mesh(10, sm, dict(red, spec="#ffffff", power=16), {"transforms": rot})])
scene("alpha_color", lights() + [{"t": "box", "w": 12, "h": 12, "d": 4, "mat": red, "translate": [2, 0, 2]},
                                 {"t": "box", "w": 10, "h": 10, "d": 4, "mat": {"diffuse": "#40a0ff80"}, "translate": [-3, 0, -3]}])
scene("alpha_node_opacity", lights() + [{"t": "box", "w": 10, "h": 10, "d": 10, "mat": red, "opacity": 0.5, "transforms": rot}])
chk = {"map": "checker:64:8:#ffffff:#303030"}
scene("tex_tilt", lights() + [quad(20, 20, chk, {"transforms": [{"k": "rotate", "a": 70, "axis": "x"}]})], z=-30)
scene("tex_magnify", lights(200) + [quad(24, 24, {"map": "checker:8:1:#ff4040:#4040ff"})], z=-30)
scene("tex_alpha", lights(200) + [quad(20, 20, {"map": "checker:16:4:#ff8040:#00000000"}), {"t": "box", "w": 30, "h": 30, "d": 1, "mat": {"diffuse": "#206020"}, "translate": [0, 0, 4]}], z=-40)
scene("tex_diffuse_tint", lights(200) + [quad(20, 20, {"map": "checker:16:4:#ffffff:#808080", "diffuse": "#ff808080"})])
scene("illum", lights(60) + [cube_mesh(10, 1, {"diffuse": "#303030", "illum": "checker:16:4:#00ff00:#000000", "spec": "#00000000"}, {"transforms": rot, "uv": True})])
scene("group_pivot", lights() + [{"t": "group", "rotate": 35, "axis": "y", "scale": [1.3, 1.3, 1.3], "translate": [3, 0, 0], "children": [
    {"t": "box", "w": 6, "h": 6, "d": 6, "mat": red, "translate": [6, 0, 0]}, {"t": "box", "w": 4, "h": 4, "d": 4, "mat": blue, "translate": [-2, 3, 0]}]}])
scene("box_rotate_pivot", lights() + [{"t": "box", "w": 8, "h": 3, "d": 3, "mat": red, "translate": [4, 0, 0], "rotate": 40}])
scene("aa_off", lights() + [{"t": "box", "w": 10, "h": 10, "d": 10, "mat": red, "transforms": rot}], aa=False)
scene("fill_bg", lights() + [{"t": "sphere", "r": 5, "mat": blue}], fill="#202830ff")
scene("near_clip", lights() + [{"t": "box", "w": 30, "h": 30, "d": 30, "mat": red, "transforms": rot}], z=-12)
scene("hidpi_wide", lights() + [{"t": "box", "w": 10, "h": 10, "d": 10, "mat": red, "transforms": rot}], w=240, h=100)

import math
def cone(seg, mat, extra=None):
    pts = [0, -7, 0]
    tex = [0.5, 0]
    for k in range(seg + 1):
        a = math.pi * 2 * k / seg
        pts += [math.cos(a) * 5, 3, math.sin(a) * 5]
        tex += [k / seg, 1]
    faces = []
    for k in range(seg):
        faces += [0, 0, k + 2, k + 2, k + 1, k + 1]
    o = {"t": "mesh", "points": pts, "tex": tex, "faces": faces, "mat": mat, "cull": "none"}
    o.update(extra or {})
    return o
scene("cone_shared", lights(100) + [cone(24, dict({"map": "stripes:64:8:#ff4d6d:#ffd84d"}, spec="#808080", power=20), {"transforms": rot})], z=-35)
scene("cone_coarse", lights(80) + [cone(5, dict(blue, spec="#ffffff", power=8), {"transforms": rot})], z=-35)
scene("cube_uv_smooth", lights(90) + [cube_mesh(10, 1, dict(red, spec="#ffffff", power=16), {"transforms": rot, "uv": True})])
scene("cube_smooth_two", lights(90) + [dict(cube_mesh(10, 1, red, {"transforms": rot}), smooth=[1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 2, 2])])
scene("scaled_group", lights(90) + [{"t": "group", "transforms": [{"k": "scale", "v": [1.8, 0.7, 1.2]}], "children": [cube_mesh(7, 1, dict(blue, spec="#ffffff", power=10), {"transforms": rot, "uv": True})]}])

amb = [{"t": "ambient", "color": "#ffffff"}]
def ap(name, mat, **kw):
    scene(name, amb + [quad(20, 20, mat)], w=40, h=40, fill="#404040ff", z=-30, **kw)
ap("ap_color_a50", {"diffuse": "#ff804080"})
ap("ap_map_solid", {"map": "checker:4:4:#ff8040:#ff8040"})
ap("ap_map_tint", {"map": "checker:4:4:#ffffff:#ffffff", "diffuse": "#ff804080"})
ap("ap_map_alpha", {"map": "checker:4:4:#ff804080:#ff804080"})
ap("ap_map_tint_opaque", {"map": "checker:4:4:#c0c0c0:#c0c0c0", "diffuse": "#ff8040"})
ap("ap_map_alpha_tint", {"map": "checker:4:4:#ff804080:#ff804080", "diffuse": "#80ff40c0"})
ap("ap_color_opaque", {"diffuse": "#ff8040"})

# AdventCalendar.Present3D, spelled out (the Rust side builds it with velo_ui::present3d)
def present(name, spin=-28, tilt=0, gift_y=0, scale=(1, 1, 1), lid=(-0.82, 0, 0)):
    spec = "#ffffff59"
    mat = lambda c: {"diffuse": c, "spec": spec, "power": 18}
    box = lambda w, h, d, c, **kw: dict({"t": "box", "w": w, "h": h, "d": d, "mat": mat(c)}, **kw)
    lid_node = {"t": "group", "translate": [0, lid[0], lid[2] if False else lid[1]], "transforms": [{"k": "rotate", "a": lid[2], "axis": "x"}], "children": [
        box(1.76, 0.34, 1.76, "#E0303E"), box(0.32, 0.36, 1.78, "#F2C24A"), box(1.78, 0.36, 0.32, "#F2C24A"),
        box(0.56, 0.3, 0.2, "#F2C24A", translate=[-0.26, -0.3, 0], rotate=-32), box(0.56, 0.3, 0.2, "#F2C24A", translate=[0.26, -0.3, 0], rotate=32),
        box(0.22, 0.22, 0.24, "#D9A633", translate=[0, -0.26, 0])]}
    gift = {"t": "group", "translate": [0, gift_y, 0], "scale": list(scale), "transforms": [{"k": "rotate", "a": tilt, "axis": "z"}, {"k": "rotate", "a": spin, "axis": "y"}], "children": [
        box(1.6, 1.3, 1.6, "#C8202E"), box(0.3, 1.32, 1.62, "#F2C24A"), box(1.62, 1.32, 0.3, "#F2C24A"), lid_node]}
    cam = {"t": "camera", "fov": 32, "near": 0.1, "far": 100, "transforms": [{"k": "rotate", "a": -22, "axis": "x"}, {"k": "translate", "v": [0, 0, -7.4]}]}
    S.append({"name": name, "w": 320, "h": 320, "builtin": {"kind": "present", "spin": spin, "tilt": tilt, "gift_y": gift_y, "scale": list(scale), "lid": list(lid)},
              "nodes": [gift, {"t": "ambient", "color": "#78788c"}, {"t": "point", "color": "#fff0dc", "translate": [-3, -4, -5]},
                        {"t": "point", "color": "#5a8cff", "translate": [4, -1, 3]}, cam]})

present("present_idle")
present("present_turned", spin=140)
present("present_shake", spin=-28, tilt=12, scale=(1.12, 1.12, 1.12))
present("present_landing", gift_y=-1.2, scale=(1.1, 0.82, 1.1))
present("present_pop", spin=-28, lid=(-4.0, 1.4, -70), gift_y=1.6, scale=(0.5, 0.5, 0.5))

path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "corpus", "scene3d.json")
json.dump({"scenes": S}, open(path, "w"))
print(path, len(S), "scenes")
