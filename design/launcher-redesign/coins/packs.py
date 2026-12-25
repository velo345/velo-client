"""Coin packs for the store: pouch, crate, chest, vault. Coins are dropped with rigid body physics, to settle in the containers.
blender -b -P packs.py -- <outdir> [samples] [names]   (CC0 textures and studio light from Poly Haven in ~/.cache/velo-coinpacks, see README.md)"""

import math
import os
import random
import sys
from math import cos, pi, sin
from math import radians as rad

import bmesh
import bpy
from mathutils import Vector

A = sys.argv[sys.argv.index("--") + 1 :]
OUT = A[0]
SPP = int(A[1]) if len(A) > 1 else 48
ONLY = A[2].split(",") if len(A) > 2 else None
TEX = os.path.expanduser("~/.cache/velo-coinpacks/")
M = {}
V = [
    [(7.15, 58), (176.15, 58), (237.5, 164.26), (204.5, 221.42), (145.94, 120), (42.94, 120)],
    [(58.44, 146.85), (124.44, 146.85), (186, 253.46), (153, 310.62)],
    [
        (278.8, 146.42),
        (260.75, 136),
        (395.85, 58),
        (234.5, 337.47),
        (250, 364.32),
        (426.85, 58),
        (492.85, 58),
        (271.15, 442),
        (228.85, 442),
        (168.5, 337.47),
    ],
]


def lin(h):
    return tuple(((int(h[i : i + 2], 16) / 255) ** 2.2) for i in (1, 3, 5)) + (1,)


def mat(name, col="#ffffff", rough=0.4, metal=0, tex=None, rot=0, scale=0.45, bump=0.25, tint=1, coat=0):
    if name in M:
        return M[name]
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    n = m.node_tree.nodes
    l = m.node_tree.links
    b = n["Principled BSDF"]
    b.inputs["Base Color"].default_value = lin(col)
    b.inputs["Roughness"].default_value = rough
    b.inputs["Metallic"].default_value = metal
    b.inputs["Coat Weight"].default_value = coat
    b.inputs["Coat Roughness"].default_value = 0.18
    if tex:
        tc = n.new("ShaderNodeTexCoord")
        oi = n.new("ShaderNodeObjectInfo")
        mp = n.new("ShaderNodeMapping")
        mp.inputs["Rotation"].default_value = rot if isinstance(rot, tuple) else (0, 0, rot)
        mp.inputs["Scale"].default_value = (scale,) * 3
        ad = n.new("ShaderNodeVectorMath")
        sc = n.new("ShaderNodeVectorMath")
        sc.operation = "SCALE"
        sc.inputs[0].default_value = (7.3, 3.1, 5.7)
        l.new(oi.outputs["Random"], sc.inputs["Scale"])
        l.new(tc.outputs["Object"], mp.inputs[0])
        l.new(mp.outputs[0], ad.inputs[0])
        l.new(sc.outputs[0], ad.inputs[1])

        def im(f, cs):
            t = n.new("ShaderNodeTexImage")
            t.image = bpy.data.images.load(TEX + f, check_existing=True)
            t.image.colorspace_settings.name = cs
            t.projection = "BOX"
            t.projection_blend = 0.15
            l.new(ad.outputs[0], t.inputs[0])
            return t

        r = im(tex + "_r.jpg", "Non-Color")
        bp = n.new("ShaderNodeBump")
        bp.inputs["Strength"].default_value = bump
        bp.inputs["Distance"].default_value = 0.02
        l.new(r.outputs[0], bp.inputs["Height"])
        l.new(bp.outputs[0], b.inputs["Normal"])
        if os.path.exists(TEX + tex + "_d.jpg"):
            d = im(tex + "_d.jpg", "sRGB")
            mx = n.new("ShaderNodeMix")
            mx.data_type = "RGBA"
            mx.blend_type = "MULTIPLY"
            mx.inputs[0].default_value = 1
            l.new(d.outputs[0], mx.inputs[6])
            mx.inputs[7].default_value = lin(col)
            hs = n.new("ShaderNodeHueSaturation")
            mr = n.new("ShaderNodeMapRange")
            mr.inputs[3].default_value = 0.8 * tint
            mr.inputs[4].default_value = 1.25 * tint
            hs.inputs["Saturation"].default_value = 1.15
            l.new(oi.outputs["Random"], mr.inputs[0])
            l.new(mr.outputs[0], hs.inputs["Value"])
            l.new(mx.outputs[2], hs.inputs["Color"])
            l.new(hs.outputs[0], b.inputs["Base Color"])
    M[name] = m
    return m


GOLD = lambda: mat("gold", "#ffbe3c", 0.24, 1)
EMB = lambda: mat("emb", "#8a4d0c", 0.38, 0.75)
STEEL = lambda: mat("steel", "#565a66", 0.36, 1)
DARK = lambda: mat("dark", "#15141a", 0.55, 0.3)
RED = lambda: mat("red", "#c3142c", 0.3, 0, coat=0.6)
OAK = lambda d=0: mat(
    f"oak{d}",
    "#e8a765",
    0.6,
    0,
    "fine_grained_wood",
    (0, 0, 0) if d == 0 else (0, pi / 2, 0),
    0.5,
    0.35,
    1.5,
)
CHERRY = lambda: mat("cherry", "#ff9a78", 0.42, 0, "rosewood_veneer1", 0, 0.4, 0.2, 1.5, 0.35)


def link(o):
    bpy.context.collection.objects.link(o)
    return o


def fin(o, m, bev=0, seg=3, smooth=True, ang=40):
    o.data.materials.clear()
    o.data.materials.append(m)
    for p in o.data.polygons:
        p.use_smooth = smooth
    if bev:
        b = o.modifiers.new("b", "BEVEL")
        b.width = bev
        b.segments = seg
        b.limit_method = "ANGLE"
        b.angle_limit = rad(ang)
        w = o.modifiers.new("w", "WEIGHTED_NORMAL")
        w.keep_sharp = True
    return o


def mesh(name, v, f):
    me = bpy.data.meshes.new(name)
    me.from_pydata(v, [], f)
    me.update()
    bm = bmesh.new()
    bm.from_mesh(me)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.to_mesh(me)
    bm.free()
    return link(bpy.data.objects.new(name, me))


def box(x, y, z, sx, sy, sz, m, bev=0.03, rot=(0, 0, 0), par=None):
    a, b, c = sx / 2, sy / 2, sz / 2
    o = mesh(
        "box",
        [(i * a, j * b, k * c) for i in (-1, 1) for j in (-1, 1) for k in (-1, 1)],
        [(0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (0, 2, 6, 4), (1, 5, 7, 3)],
    )
    o.location = (x, y, z)
    o.rotation_euler = rot
    o.parent = par
    return fin(o, m, min(bev, min(sx, sy, sz) * 0.42), 4)


def lathe(prof, N, m, par=None, loc=(0, 0, 0), rot=(0, 0, 0), bev=0):
    v = [(r * cos(2 * pi * i / N), r * sin(2 * pi * i / N), z) for r, z in prof for i in range(N)]
    f = [
        (k * N + i, (k + 1) * N + i, (k + 1) * N + (i + 1) % N, k * N + (i + 1) % N)
        for k in range(len(prof) - 1)
        for i in range(N)
    ]
    f += [tuple(range(N)), tuple((len(prof) - 1) * N + i for i in range(N))]
    o = mesh("lathe", v, f)
    o.location = loc
    o.rotation_euler = rot
    o.parent = par
    fin(o, m)
    o.modifiers.new("e", "EDGE_SPLIT").split_angle = rad(35)
    return o


def cyl(x, y, z, r, h, m, rot=(0, 0, 0), par=None, b=0.015):
    return lathe(
        [(r - b, -h / 2), (r, -h / 2 + b), (r, h / 2 - b), (r - b, h / 2)], 48, m, par, (x, y, z), rot
    )


def torus(x, y, z, R, r, m, rot=(0, 0, 0), par=None):
    N, K = 96, 20
    v = [
        (
            (R + r * cos(2 * pi * k / K)) * cos(2 * pi * i / N),
            (R + r * cos(2 * pi * k / K)) * sin(2 * pi * i / N),
            r * sin(2 * pi * k / K),
        )
        for i in range(N)
        for k in range(K)
    ]
    o = mesh(
        "torus",
        v,
        [
            (i * K + k, ((i + 1) % N) * K + k, ((i + 1) % N) * K + (k + 1) % K, i * K + (k + 1) % K)
            for i in range(N)
            for k in range(K)
        ],
    )
    o.location = (x, y, z)
    o.rotation_euler = rot
    o.parent = par
    return fin(o, m)


def logo(w, h, m, loc=(0, 0, 0), rot=(0, 0, 0), par=None, bev=0.004):
    """raised V, w wide, h high, lying in the xy plane"""
    k = w / 485.7
    c = bpy.data.curves.new("v", "CURVE")
    c.dimensions = "2D"
    c.fill_mode = "BOTH"
    c.extrude = h / 2
    c.bevel_depth = bev
    c.bevel_resolution = 2
    c.offset = -bev
    for p in V:
        s = c.splines.new("POLY")
        s.points.add(len(p) - 1)
        s.use_cyclic_u = True
        for q, (x, y) in zip(s.points, p):
            q.co = ((x - 250) * k, (250 - y) * k, 0, 1)
    o = link(bpy.data.objects.new("v", c))
    dg = bpy.context.evaluated_depsgraph_get()
    me = bpy.data.meshes.new_from_object(o.evaluated_get(dg))
    bpy.data.objects.remove(o)
    o = link(bpy.data.objects.new("v", me))
    o.location = loc
    o.rotation_euler = rot
    o.parent = par
    return fin(o, m, smooth=False)


CR, CH = 0.2, 0.066


def coinmesh():
    if "coin" in bpy.data.meshes:
        return bpy.data.meshes["coin"]
    N = 120
    h = CH / 2
    prof = [
        (CR * 0.80, h * 0.62),
        (CR * 0.82, h * 0.66),
        (CR * 0.845, h * 0.97),
        (CR * 0.87, h),
        (CR * 0.95, h),
        (CR * 0.985, h * 0.86),
        (CR, h * 0.6),
    ]
    prof = prof + [(r, -z) for r, z in reversed(prof)]
    o = lathe(prof, N, GOLD())
    me = o.data
    for v in me.vertices:  # reeded edge
        i = v.index % N
        r = math.hypot(v.co.x, v.co.y)
        if r > CR * 0.99 and i % 2:
            v.co.x *= 0.975
            v.co.y *= 0.975
    t = torus(0, 0, h * 0.62, CR * 0.7, 0.0035, GOLD())
    t2 = torus(0, 0, -h * 0.62, CR * 0.7, 0.0035, GOLD())
    a = logo(CR * 1.02, 0.018, EMB(), (0, 0, h * 0.62 + 0.001), bev=0.003)
    b = logo(CR * 1.02, 0.018, EMB(), (0, 0, -h * 0.62 - 0.001), (pi, 0, 0), bev=0.003)
    o.modifiers.clear()
    bpy.ops.object.select_all(action="DESELECT")
    for x in (o, t, t2, a, b):
        x.select_set(True)
    bpy.context.view_layer.objects.active = o
    bpy.ops.object.join()
    me = o.data
    me.name = "coin"
    for p in me.polygons:
        p.use_smooth = p.material_index == 0
    if hasattr(me, "set_sharp_from_angle"):
        me.set_sharp_from_angle(angle=rad(38))
    me.use_fake_user = True
    bpy.data.objects.remove(o)
    return me


def coin(x, y, z, rot=(0, 0, 0)):
    o = link(bpy.data.objects.new("coin", coinmesh()))
    o.location = (x, y, z)
    o.rotation_euler = rot
    return o


def fall(n, src, seed=1, frames=330, keep=9):
    """src(R)->(x,y); coins fall one after the other from above onto everything already there"""
    R = random.Random(seed)
    S = bpy.context.scene
    solid = [o for o in bpy.data.objects if o.type == "MESH" and not o.get("nophys")]
    bpy.ops.mesh.primitive_plane_add(size=30)
    fl = bpy.context.object
    fl.hide_render = True
    solid.append(fl)
    bpy.ops.rigidbody.world_add()
    w = S.rigidbody_world
    w.substeps_per_frame = 14
    w.solver_iterations = 30
    w.point_cache.frame_start = 1
    w.point_cache.frame_end = frames
    S.frame_end = frames

    def rb(o, t, shape):
        bpy.ops.object.select_all(action="DESELECT")
        o.select_set(True)
        bpy.context.view_layer.objects.active = o
        bpy.ops.rigidbody.object_add(type=t)
        b = o.rigid_body
        b.collision_shape = shape
        b.friction = 0.75
        b.restitution = 0
        b.use_margin = True
        b.collision_margin = 0.002
        return b

    for o in solid:
        rb(o, "PASSIVE", "CYLINDER" if o.name.startswith("coin") else "MESH")
    top = max((o.matrix_world @ Vector(c)).z for o in solid for c in o.bound_box)
    C = []
    for i in range(n):
        x, y = src(R)
        o = coin(
            x, y, top + 0.6 + i * 0.24, (R.uniform(-0.5, 0.5), R.uniform(-0.5, 0.5), R.uniform(-0.7, 0.7))
        )
        b = rb(o, "ACTIVE", "CYLINDER")
        b.mass = 0.2
        b.linear_damping = 0.93
        b.angular_damping = 0.75
        C.append(o)
    for f in range(1, frames + 1):
        S.frame_set(f)
    dg = bpy.context.evaluated_depsgraph_get()
    W = [(o, o.evaluated_get(dg).matrix_world.copy()) for o in C]
    bpy.ops.rigidbody.world_remove()
    k = 0
    for o, m in W:
        o.matrix_world = m
        if m.translation.z < -0.1 or m.translation.z > top + 1.5 or m.translation.xy.length > keep:
            bpy.data.objects.remove(o)
            k += 1
    print("coins", n, "removed", k)
    bpy.data.objects.remove(fl)


def stack(x, y, n, seed=1):
    R = random.Random(seed * 97 + n)
    for i in range(n):
        coin(
            x + R.uniform(-0.012, 0.012),
            y + R.uniform(-0.012, 0.012),
            CH / 2 + i * (CH + 0.0015),
            (0, 0, R.uniform(-0.5, 0.5)),
        )


def fold(a, z, k):
    return 1 + k * (0.055 * sin(a * 9 + 0.6 * sin(a * 2)) + 0.03 * sin(a * 17 + 1.3) + 0.012 * sin(a * 31))


def pouch():
    P = [
        (0, 0.02, 0),
        (0.5, 0, 0),
        (0.76, 0.06, 0),
        (0.93, 0.24, 0),
        (0.97, 0.46, 0.05),
        (0.9, 0.7, 0.18),
        (0.76, 0.9, 0.45),
        (0.62, 1.04, 0.8),
        (0.565, 1.1, 1),
        (0.56, 1.16, 1),
        (0.62, 1.25, 1),
        (0.73, 1.36, 1.1),
        (0.8, 1.44, 1.2),
        (0.79, 1.46, 1.2),
        (0.7, 1.36, 1.1),
        (0.585, 1.25, 1),
        (0.525, 1.16, 1),
        (0.525, 1.08, 1),
        (0.55, 0.95, 0.8),
        (0, 0.93, 0),
    ]
    N = 220
    v = []
    f = []
    for r, z, k in P:
        for i in range(N):
            a = 2 * pi * i / N
            rr = r * fold(a, z, k)
            v.append((rr * cos(a) * 1.04, rr * sin(a) * 0.96, z + (0.035 * sin(a * 9) if z > 1.3 else 0)))
    for j in range(len(P) - 1):
        for i in range(N):
            f.append((j * N + i, j * N + (i + 1) % N, (j + 1) * N + (i + 1) % N, (j + 1) * N + i))
    o = mesh("pouch", v, f)
    fin(o, mat("leather", "#a3121f", 0.5, 0, "leather_red_02", 0, 0.7, 0.5))

    # twisted cord with a knot and two ends
    def cord(path, r):
        for h in (0, pi):
            c = bpy.data.curves.new("c", "CURVE")
            c.dimensions = "3D"
            c.bevel_depth = r * 0.62
            c.bevel_resolution = 5
            s = c.splines.new("POLY")
            L = 0
            pts = []
            for i, p in enumerate(path):
                p = Vector(p)
                L += (p - Vector(path[i - 1])).length if i else 0
                d = (Vector(path[min(i + 1, len(path) - 1)]) - Vector(path[max(i - 1, 0)])).normalized()
                u = d.cross(Vector((0, 0, 1)))
                u = (u if u.length > 0.1 else Vector((1, 0, 0))).normalized()
                w = d.cross(u)
                t = L / r * 0.62 + h
                pts.append(p + (u * cos(t) + w * sin(t)) * r * 0.52)
            s.points.add(len(pts) - 1)
            [setattr(q, "co", (*p, 1)) for q, p in zip(s.points, pts)]
            c.materials.append(mat("cord", "#ffb52e", 0.45, 0.55))
            link(bpy.data.objects.new("cord", c))

    ring = lambda z, e: [
        ((0.565 * fold(a, 1, 1) + 0.045) * cos(a) * 1.04, (0.565 * fold(a, 1, 1) + 0.045) * sin(a) * 0.96, z)
        for a in [2 * pi * i / 500 for i in range(501)]
    ]
    cord(ring(1.1, 0), 0.05)
    cord(ring(1.185, 0), 0.05)
    q = Vector((-0.14, -0.66, 1.13))
    lathe(
        [(0.02, -0.1), (0.085, -0.07), (0.105, 0), (0.085, 0.07), (0.02, 0.1)],
        32,
        mat("cord"),
        None,
        q,
        (0, pi / 2, 0),
    )
    for s, l in ((-1, 0.46), (1, 0.56)):
        path = [
            q
            + Vector(
                (
                    s * (0.05 + 0.2 * t**0.8),
                    -0.03 - 0.33 * math.sqrt(max(0, t)) * 1.0 - 0.0 * t,
                    0.02 + 0.05 * sin(t * pi) - l * t**1.5,
                )
            )
            for t in [i / 60 for i in range(61)]
        ]
        cord(path, 0.04)
        e = path[-1]
        lathe([(0.02, 0.07), (0.06, 0.05), (0.065, -0.05), (0.03, -0.09)], 32, GOLD(), None, e)
    stack(1.12, -0.62, 3)
    coin(-1.02, -0.78, CH / 2, (0, 0, 0.3))
    fall(30, lambda R: (R.uniform(-0.2, 0.2), R.uniform(-0.2, 0.2)), 3, 220)
    s = o.modifiers.new("s", "SUBSURF")
    s.levels = s.render_levels = 2


def crate():
    w, d, h = 1.9, 1.3, 0.98
    n = 3
    ph = h / n
    for k in range(n):
        z = 0.06 + ph * (k + 0.5)
        for s in (-1, 1):
            box(0, s * d / 2, z, w - 0.02, 0.09, ph - 0.018, OAK(), 0.018)
            box(s * (w / 2 - 0.05), 0, z, 0.09, d - 0.1, ph - 0.018, OAK(1), 0.018)
    for k in range(4):
        box(0, -d / 2 + 0.2 + k * 0.3, 0.07, w - 0.2, 0.28, 0.08, OAK(), 0.015)
    for sx in (-1, 1):
        for sy in (-1, 1):
            x, y = sx * w / 2, sy * d / 2
            box(x - sx * 0.09, y + sy * 0.055, h / 2 + 0.06, 0.24, 0.03, h + 0.09, STEEL(), 0.012)
            box(x + sx * 0.015, y - sy * 0.09, h / 2 + 0.06, 0.03, 0.27, h + 0.09, STEEL(), 0.012)
            for z in (0.17, h / 2 + 0.06, h - 0.05):
                lathe(
                    [(0.034, 0), (0.03, 0.014), (0.016, 0.024), (0.002, 0.027)],
                    24,
                    GOLD(),
                    None,
                    (x - sx * 0.09, y + sy * 0.069, z),
                    (-sy * pi / 2, 0, 0),
                )
                lathe(
                    [(0.034, 0), (0.03, 0.014), (0.016, 0.024), (0.002, 0.027)],
                    24,
                    GOLD(),
                    None,
                    (x + sx * 0.029, y - sy * 0.09, z),
                    (0, sx * pi / 2, 0),
                )
    logo(0.62, 0.05, GOLD(), (0, -d / 2 - 0.055, h / 2 + 0.05), (pi / 2, 0, 0), bev=0.008)["nophys"] = True
    stack(1.32, -0.55, 4)
    stack(1.42, -1.0, 1)
    stack(-1.3, -0.72, 2)
    box(0, 0, 0.36, w - 0.2, d - 0.16, 0.5, GOLD(), 0.02)
    fall(92, lambda R: (R.gauss(0, 0.33), R.gauss(0, 0.18)), 4, 330, 2.05)


def chest():
    w, d, h = 2.5, 1.45, 0.9
    n = 4
    ph = (h - 0.08) / n
    for k in range(n):
        z = 0.06 + ph * (k + 0.5)
        for s in (-1, 1):
            box(0, s * (d / 2 - 0.045), z, w - 0.06, 0.09, ph - 0.012, CHERRY(), 0.014)
            box(s * (w / 2 - 0.045), 0, z, 0.09, d - 0.19, ph - 0.012, CHERRY(), 0.014)
    box(0, 0, 0.05, w - 0.1, d - 0.1, 0.08, CHERRY(), 0.01)

    def frame(z, t=0.12):
        for s in (-1, 1):
            box(0, s * (d / 2 + 0.01), z, w + 0.1, 0.07, t, GOLD(), 0.02)
            box(s * (w / 2 + 0.015), 0, z, 0.07, d + 0.08, t, GOLD(), 0.02)

    frame(0.07)
    frame(h)
    X = (-w / 2 + 0.13, -w / 6, w / 6, w / 2 - 0.13)
    for x in X:
        box(x, -d / 2 - 0.012, h / 2, 0.16, 0.04, h - 0.05, GOLD(), 0.014)
    for x in X:
        for z in (0.24, h - 0.2):
            lathe(
                [(0.036, 0), (0.032, 0.016), (0.016, 0.028), (0.002, 0.031)],
                24,
                GOLD(),
                None,
                (x, -d / 2 - 0.03, z),
                (pi / 2, 0, 0),
            )
    e = link(bpy.data.objects.new("lid", None))
    sq = 0.78

    def arc(x0, x1, r0, r1, a0, a1, m, bev, N=24):
        v = []
        for x in (x0, x1):
            for r in (r0, r1):
                v += [
                    (x, cos(a0 + (a1 - a0) * i / N) * r - d / 2, sin(a0 + (a1 - a0) * i / N) * r * sq)
                    for i in range(N + 1)
                ]
        n = N + 1
        f = []
        for i in range(N):
            f += [
                (i, i + 1, n + i + 1, n + i),
                (2 * n + i, 3 * n + i, 3 * n + i + 1, 2 * n + i + 1),
                (i, 2 * n + i, 2 * n + i + 1, i + 1),
                (n + i, n + i + 1, 3 * n + i + 1, 3 * n + i),
            ]
        f += [(0, n, 3 * n, 2 * n), (N, 2 * n + N, 3 * n + N, n + N)]
        o = mesh("arc", v, f)
        o.parent = e
        return fin(o, m, bev, 3)

    R = d / 2
    K = 8
    for k in range(K):
        g = 0.006
        arc(-w / 2 + 0.04, w / 2 - 0.04, R - 0.09, R, pi * k / K + g, pi * (k + 1) / K - g, CHERRY(), 0.01, 6)
    for s in (-1, 1):
        arc(
            s * (w / 2 - 0.09) - 0.03, s * (w / 2 - 0.09) + 0.03, 0.01, R - 0.06, 0.02, pi - 0.02, CHERRY(), 0
        )
    for x in X:
        arc(x - 0.08, x + 0.08, R - 0.01, R + 0.035, 0.0, pi, GOLD(), 0.012, 48)
    for y in (0, -d):
        box(0, y + (-0.01 if y else 0.01), 0.02, w + 0.1, 0.08, 0.12, GOLD(), 0.02, par=e)
    for s in (-1, 1):
        box(s * (w / 2 + 0.015), -d / 2, 0.02, 0.07, d + 0.08, 0.12, GOLD(), 0.02, par=e)
    e.location = (0, d / 2 + 0.02, h + 0.09)
    e.rotation_euler = (rad(-74), 0, 0)
    box(0, -d / 2 - 0.07, h - 0.18, 0.44, 0.09, 0.5, GOLD(), 0.045)
    box(0, -d / 2 - 0.118, h - 0.18, 0.34, 0.02, 0.4, DARK(), 0.03)
    logo(0.28, 0.03, GOLD(), (0, -d / 2 - 0.135, h - 0.18), (pi / 2, 0, 0), bev=0.006)
    stack(1.68, -0.42, 6)
    stack(1.72, -0.9, 3)
    stack(-1.62, -0.7, 2)
    stack(1.22, -1.22, 1)
    stack(-1.05, -1.25, 1)
    box(0, 0, 0.32, w - 0.24, d - 0.24, 0.46, GOLD(), 0.02)
    bpy.context.view_layer.update()
    fall(150, lambda R: (R.gauss(0, 0.45), R.gauss(-0.08, 0.17)), 8, 430, 2.3)


def vault():
    s = 2.3
    dp = 1.6
    t = 0.2
    y0 = 0.45
    f = y0 - dp / 2
    for x in (-1, 1):
        box(x * (s / 2 - t / 2), y0, s / 2 + 0.1, t, dp, s, STEEL(), 0.06)
    box(0, y0, s + 0.1 - t / 2, s - 0.02, dp - 0.01, t, STEEL(), 0.05)
    box(0, y0, 0.1 + t / 2, s - 0.02, dp - 0.01, t, STEEL(), 0.05)
    box(0, y0 + dp / 2 - 0.05, s / 2 + 0.1, s - 0.1, 0.08, s - 0.1, DARK(), 0.02)
    a = s / 2 - t
    for x in (-1, 1):
        box(x * (a + 0.03), f - 0.012, s / 2 + 0.1, 0.075, 0.05, 2 * a + 0.13, GOLD(), 0.016)
    for z in (0.1 + t - 0.03, s + 0.1 - t + 0.03):
        box(0, f - 0.012, z, 2 * a + 0.13, 0.05, 0.075, GOLD(), 0.016)
    for x in (-1, 1):
        for z in (0.22, s / 2 + 0.1, s - 0.02):
            lathe(
                [(0.05, 0), (0.044, 0.02), (0.022, 0.036), (0.002, 0.04)],
                24,
                GOLD(),
                None,
                (x * (s / 2 - t / 2 + 0.02), f - 0.0, z),
                (pi / 2, 0, 0),
            )
        for y in (y0 - 0.5, y0 + 0.5):
            cyl(x * 0.85, y, 0.05, 0.13, 0.12, DARK())
    box(0, y0 + 0.32, 1.32, 2 * a, 0.8, 0.05, STEEL(), 0.012)
    bar = lambda x, y, z: fin(
        mesh(
            "bar",
            [
                (x + i * (0.19 - 0.03 * k), y + j * (0.09 - 0.025 * k), z + k * 0.11)
                for i in (-1, 1)
                for j in (-1, 1)
                for k in (0, 1)
            ],
            [(0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (0, 2, 6, 4), (1, 5, 7, 3)],
        ),
        GOLD(),
        0.012,
        3,
    )
    for lv, cnt in ((0, 4), (1, 3), (2, 2)):
        for i in range(cnt):
            for j in range(3):
                bar((i - (cnt - 1) / 2) * 0.42, y0 + 0.08 + j * 0.2, 1.346 + lv * 0.112)
    e = link(bpy.data.objects.new("door", None))
    dw = 2 * a - 0.03
    H = 2 * a - 0.03
    r = (pi / 2, 0, 0)
    box(dw / 2, 0, 0, dw, 0.2, H, STEEL(), 0.05, par=e)
    box(dw / 2, -0.115, 0, dw - 0.2, 0.05, H - 0.2, RED(), 0.03, par=e)
    box(dw / 2, 0.12, 0, dw - 0.24, 0.05, H - 0.24, DARK(), 0.02, par=e)
    lathe([(0.52, 0), (0.52, 0.03), (0.48, 0.045), (0.02, 0.045)], 96, STEEL(), e, (dw / 2, -0.135, 0), r)
    torus(dw / 2, -0.33, 0, 0.37, 0.045, GOLD(), r, e)
    cyl(dw / 2, -0.25, 0, 0.1, 0.24, GOLD(), r, e)
    for k in range(5):
        q = 2 * pi * k / 5 + pi / 2
        cyl(dw / 2 + cos(q) * 0.2, -0.33, sin(q) * 0.2, 0.03, 0.34, GOLD(), (0, pi / 2 - q, 0), e, 0.008)
        lathe(
            [(0.002, -0.07), (0.045, -0.045), (0.06, 0), (0.045, 0.045), (0.002, 0.07)],
            24,
            GOLD(),
            e,
            (dw / 2 + cos(q) * 0.5, -0.33, sin(q) * 0.5),
            (0, pi / 2 - q, 0),
        )
        cyl(dw / 2 + cos(q) * 0.42, -0.33, sin(q) * 0.42, 0.022, 0.12, GOLD(), (0, pi / 2 - q, 0), e, 0.006)
    for z in (-0.6, 0, 0.6):
        cyl(dw + 0.05, 0, z, 0.055, 0.22, GOLD(), (0, pi / 2, 0), e)
    for x in (0.13, dw - 0.13):
        for z in (-1, 1):
            lathe(
                [(0.05, 0), (0.044, 0.02), (0.022, 0.036), (0.002, 0.04)],
                24,
                GOLD(),
                e,
                (x, -0.14, z * (H / 2 - 0.13)),
                r,
            )
    e.location = (a + 0.09, f - 0.13, s / 2 + 0.1)
    e.rotation_euler = (0, 0, rad(-38))
    bpy.context.view_layer.update()
    for z in (-0.7, 0.7):
        cyl(a + 0.09, f - 0.09, s / 2 + 0.1 + z, 0.06, 0.34, GOLD())
    # sloped false floor, fully buried by the coins
    b = 2 * a - 0.04
    mesh(
        "ramp",
        [
            (-b / 2, f + 0.03, 0.3),
            (b / 2, f + 0.03, 0.3),
            (-b / 2, y0 + 0.6, 0.3),
            (b / 2, y0 + 0.6, 0.3),
            (-b / 2, f + 0.03, 0.42),
            (b / 2, f + 0.03, 0.42),
            (-b / 2, y0 + 0.6, 0.78),
            (b / 2, y0 + 0.6, 0.78),
        ],
        [(0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (0, 2, 6, 4), (1, 5, 7, 3)],
    ).data.materials.append(GOLD())
    stack(-1.45, -0.75, 7)
    stack(-1.72, -1.12, 4)
    stack(-1.28, -1.25, 2)

    def src(R):
        return (
            (R.uniform(-0.6, 0.6), f + R.uniform(0.1, 0.42))
            if R.random() < 0.55
            else (R.gauss(-0.1, 0.32), f - 0.38 + R.gauss(0, 0.13))
        )

    fall2(170, src, 11)


def fall2(n, src, seed):
    """vault: drop inside from just under the shelf, so walls and roof are ignored while falling"""
    roof = [
        o
        for o in bpy.data.objects
        if o.type == "MESH"
        and o.name.startswith(("box", "bar"))
        and (o.matrix_world @ Vector(o.bound_box[0])).z > 1.25
        and o.parent is None
    ]
    for o in roof:
        o["nophys"] = 1
    fall(n, src, seed, 470, 2.25)


CAM = {
    "pouch": (pouch, -10, 24),
    "crate": (crate, -20, 30),
    "chest": (chest, -18, 26),
    "vault": (vault, -9, 17),
}


def light(loc, to, e, size, col=(1, 1, 1)):
    d = bpy.data.lights.new("l", "AREA")
    d.energy = e
    d.size = size
    d.color = col
    o = link(bpy.data.objects.new("l", d))
    o.location = loc
    o.rotation_euler = (Vector(to) - Vector(loc)).to_track_quat("-Z", "Y").to_euler()


for k, (fn, az, el) in CAM.items():
    if ONLY and k not in ONLY:
        continue
    bpy.ops.wm.read_factory_settings(use_empty=True)
    M.clear()
    fn()
    S = bpy.context.scene
    S.render.engine = "CYCLES"
    S.cycles.samples = SPP
    S.cycles.use_denoising = True
    S.cycles.device = "CPU"
    try:
        p = bpy.context.preferences.addons["cycles"].preferences
        p.compute_device_type = "OPTIX"
        p.get_devices()
        [setattr(d, "use", d.type == "OPTIX") for d in p.devices]
        S.cycles.device = "GPU"
    except (TypeError, RuntimeError, KeyError) as x:
        print("cpu", x)
    S.render.film_transparent = True
    S.view_settings.view_transform = "AgX"
    S.view_settings.look = "AgX - Medium High Contrast"
    S.view_settings.exposure = 0.35
    S.render.resolution_x = S.render.resolution_y = 1000
    S.render.image_settings.color_mode = "RGBA"
    wd = bpy.data.worlds.new("w")
    S.world = wd
    wd.use_nodes = True
    n = wd.node_tree
    en = n.nodes.new("ShaderNodeTexEnvironment")
    en.image = bpy.data.images.load(TEX + "studio.hdr")
    n.links.new(en.outputs[0], n.nodes["Background"].inputs[0])
    n.nodes["Background"].inputs[1].default_value = 0.9
    light((-3.4, -4.2, 5), (0, 0, 0.5), 380, 1.8, (1, 0.95, 0.87))
    light((4.2, -1.5, 2.4), (0, 0, 0.8), 120, 2.5, (1, 0.85, 0.72))
    light((1.5, 4, 4.4), (0, 0, 1), 260, 2, (1, 0.85, 0.7))
    c = bpy.data.cameras.new("c")
    o = link(bpy.data.objects.new("c", c))
    S.camera = o
    c.lens = 85
    az = rad(az)
    el = rad(el)
    d = Vector((cos(el) * sin(az), -cos(el) * cos(az), sin(el)))
    o.rotation_euler = (-d).to_track_quat("-Z", "Y").to_euler()
    o.location = d * 12
    bpy.context.view_layer.update()
    pts = [
        x.matrix_world @ Vector(q)
        for x in bpy.data.objects
        if x.type in ("MESH", "CURVE") and not x.hide_render
        for q in x.bound_box
    ]
    loc, _ = o.camera_fit_coords(bpy.context.evaluated_depsgraph_get(), [v for p in pts for v in p])
    o.location = Vector(loc) + d * 0.35
    S.render.filepath = f"{OUT}/{k}.png"
    bpy.ops.render.render(write_still=True)
