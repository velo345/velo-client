#!/usr/bin/env python3
"""Builds panel/src/main/resources/web/world.json for the owner panel's Countries page.

Source: Natural Earth admin-0 countries (public domain, https://www.naturalearthdata.com):
  - 1:110m shapes are drawn (Antarctica left out),
  - label points come from 1:50m too, so small countries missing at 110m (Singapore, Malta, Bahrain...) still get a bubble.
Projection: Equal Earth, 1000 units wide. Output: {"w","h","shapes":[[cc, name, d]], "points":{cc:[x,y]}, "names":{cc:name}}.

  python3 tools/server/world_map.py ne_110m_admin_0_countries.geojson ne_50m_admin_0_countries.geojson
"""
import json
import math
import os
import sys

A1, A2, A3, A4 = 1.340264, -0.081106, 0.000893, 0.003796
M = math.sqrt(3) / 2


def equal_earth(lon, lat):
    lam = math.radians(lon)
    th = math.asin(M * math.sin(math.radians(lat)))
    t2, t6 = th * th, th ** 6
    x = 2 * math.sqrt(3) * lam * math.cos(th) / (3 * (9 * A4 * t6 * t2 + 7 * A3 * t6 + 3 * A2 * t2 + A1))
    y = th * (A4 * t6 * t2 + A3 * t6 + A2 * t2 + A1)
    return x, y


XMAX, _ = equal_earth(180, 0)
_, YMAX = equal_earth(0, 90)
W = 1000.0
SCALE = W / (2 * XMAX)
H_FULL = 2 * YMAX * SCALE
TOP_LAT, BOTTOM_LAT = 84, -58  # crop polar space (no Antarctica)
Y_TOP = equal_earth(0, TOP_LAT)[1]
Y_BOTTOM = equal_earth(0, BOTTOM_LAT)[1]
H = (Y_TOP - Y_BOTTOM) * SCALE


def project(lon, lat):
    x, y = equal_earth(lon, lat)
    return round((x + XMAX) * SCALE, 1), round((Y_TOP - y) * SCALE, 1)


def code(props):
    for key in ("ISO_A2_EH", "ISO_A2", "WB_A2"):
        v = props.get(key)
        if v and v != "-99" and len(v) == 2:
            return v.upper()
    return None


def ring_path(ring):
    pts = []
    for lon, lat in ring:
        p = project(lon, lat)
        if not pts or pts[-1] != p:
            pts.append(p)
    if len(pts) < 3:
        return ""
    out = "M" + " ".join(f"{x:g} {y:g}" for x, y in pts[:1])
    out += "L" + " ".join(f"{x:g} {y:g}" for x, y in pts[1:])
    return out + "Z"


def main(f110, f50, out):
    shapes = []
    points = {}
    names = {}
    for path in (f50, f110):  # 110m last: its label points win where both exist
        with open(path, encoding="utf-8") as fh:
            data = json.load(fh)
        for feat in data["features"]:
            props = feat["properties"]
            cc = code(props)
            if not cc or cc == "AQ":
                continue
            name = props.get("NAME_EN") or props.get("NAME") or cc
            names[cc] = name
            lx, ly = props.get("LABEL_X"), props.get("LABEL_Y")
            if lx is not None and ly is not None:
                points[cc] = list(project(lx, ly))
            if path == f110:
                geom = feat["geometry"]
                polys = [geom["coordinates"]] if geom["type"] == "Polygon" else geom["coordinates"]
                d = "".join(ring_path(ring) for poly in polys for ring in poly)
                shapes.append([cc, name, d])
    # Territories DB-IP lists that Natural Earth folds into others or lacks.
    extra = {"HK": (114.17, 22.32, "Hong Kong"), "MO": (113.55, 22.17, "Macao"), "SG": (103.82, 1.35, "Singapore"),
             "GI": (-5.35, 36.14, "Gibraltar"), "RE": (55.53, -21.12, "Réunion"), "GP": (-61.55, 16.25, "Guadeloupe"),
             "MQ": (-61.02, 14.64, "Martinique"), "GF": (-53.1, 3.9, "French Guiana"), "YT": (45.15, -12.82, "Mayotte"),
             "XK": (20.9, 42.6, "Kosovo")}
    for cc, (lon, lat, name) in extra.items():
        points.setdefault(cc, list(project(lon, lat)))
        names.setdefault(cc, name)
    shapes.sort(key=lambda s: s[0])
    with open(out, "w", encoding="utf-8") as fh:
        json.dump({"w": W, "h": round(H, 1), "source": "Natural Earth 1:110m (public domain)", "shapes": shapes,
                   "points": points, "names": names}, fh, separators=(",", ":"), ensure_ascii=False)
    print(f"{out}: {len(shapes)} shapes, {len(points)} points, {os.path.getsize(out) // 1024} KB")


if __name__ == "__main__":
    root = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    main(sys.argv[1], sys.argv[2], os.path.join(root, "panel/src/main/resources/web/world.json"))
