//! `TriangleMesh` and the `Box` / `Sphere` shapes built on it.

use std::f64::consts::PI;

#[derive(Clone, Default)]
pub struct Mesh {
    /// x y z per point
    pub points: Vec<f32>,
    /// u v per texture coordinate
    pub tex_coords: Vec<f32>,
    /// `(p0, t0, p1, t1, p2, t2)` per face (VertexFormat.POINT_TEXCOORD)
    pub faces: Vec<i32>,
    /// one smoothing group bit mask per face; empty = JavaFX's default
    pub smoothing: Vec<i32>,
}

impl Mesh {
    pub fn new() -> Mesh {
        Mesh::default()
    }

    pub fn face_count(&self) -> usize {
        self.faces.len() / 6
    }

    pub fn point(&self, i: usize) -> [f64; 3] {
        [self.points[i * 3] as f64, self.points[i * 3 + 1] as f64, self.points[i * 3 + 2] as f64]
    }

    pub fn bounds(&self) -> Option<([f64; 3], [f64; 3])> {
        if self.points.is_empty() {
            return None;
        }
        let mut lo = [f64::MAX; 3];
        let mut hi = [f64::MIN; 3];
        for p in self.points.chunks(3) {
            for k in 0..3 {
                lo[k] = lo[k].min(p[k] as f64);
                hi[k] = hi[k].max(p[k] as f64);
            }
        }
        Some((lo, hi))
    }

    /// Per face corner: the shading normal (flat per face, averaged over faces in a shared smoothing group).
    pub fn corner_normals(&self) -> Vec<[f32; 3]> {
        use super::math::{cross, norm, sub};
        let n = self.face_count();
        let mut face_n = Vec::with_capacity(n);
        for f in 0..n {
            let p = |k: usize| self.point(self.faces[f * 6 + k * 2] as usize);
            let c = cross(sub(p(1), p(0)), sub(p(2), p(0)));
            face_n.push([c[0] * super::NORMAL_SIGN, c[1] * super::NORMAL_SIGN, c[2] * super::NORMAL_SIGN]);
        }
        let group = |f: usize| -> i32 { if self.smoothing.is_empty() { 0 } else { self.smoothing[f] } };
        // faces per point
        let mut by_point: std::collections::HashMap<i32, Vec<usize>> = std::collections::HashMap::new();
        if !self.smoothing.is_empty() || super::SMOOTH_WHEN_EMPTY {
            for f in 0..n {
                for k in 0..3 {
                    by_point.entry(self.faces[f * 6 + k * 2]).or_default().push(f);
                }
            }
        }
        let mut out = Vec::with_capacity(n * 3);
        for f in 0..n {
            for k in 0..3 {
                let mut s = face_n[f];
                let g = if self.smoothing.is_empty() { -1 } else { group(f) };
                if g != 0 {
                    if let Some(list) = by_point.get(&self.faces[f * 6 + k * 2]) {
                        s = [0.0; 3];
                        for &o in list {
                            if g == -1 || (group(o) & g) != 0 {
                                // faces are weighted by their area through the unnormalised cross product
                                for c in 0..3 {
                                    s[c] += face_n[o][c];
                                }
                            }
                        }
                    }
                }
                let v = norm(s);
                out.push([v[0] as f32, v[1] as f32, v[2] as f32]);
            }
        }
        out
    }

    /// `new Box(w, h, d)`: centred on the origin, flat shaded (colour materials only: one dummy texture coordinate set).
    pub fn cuboid(w: f64, h: f64, d: f64) -> Mesh {
        let (hw, hh, hd) = ((w / 2.0) as f32, (h / 2.0) as f32, (d / 2.0) as f32);
        let points = vec![-hw, -hh, -hd, hw, -hh, -hd, hw, hh, -hd, -hw, hh, -hd, -hw, -hh, hd, hw, -hh, hd, hw, hh, hd, -hw, hh, hd];
        // the sides, each as four corners going round (outward-facing: counter-clockwise on screen, y down)
        let quads: [[i32; 4]; 6] = [[3, 2, 1, 0], [6, 7, 4, 5], [7, 3, 0, 4], [2, 6, 5, 1], [0, 1, 5, 4], [7, 6, 2, 3]];
        let mut faces = Vec::new();
        for q in quads {
            for tri in [[q[0], q[1], q[2]], [q[0], q[2], q[3]]] {
                for p in tri {
                    faces.push(p);
                    faces.push(0);
                }
            }
        }
        Mesh { points, tex_coords: vec![0.0, 0.0], faces, smoothing: (0..12).map(|i| 1 << (i / 2)).collect() }
    }

    /// `new Sphere(r)` with 64 divisions.
    pub fn sphere(r: f64) -> Mesh {
        let div = 64usize;
        let mut points = Vec::new();
        let mut tex = Vec::new();
        for i in 0..=div / 2 {
            let lat = PI * i as f64 / (div as f64 / 2.0);
            for j in 0..div {
                let lon = 2.0 * PI * j as f64 / div as f64;
                points.push((r * lat.sin() * lon.cos()) as f32);
                points.push((-r * lat.cos()) as f32);
                points.push((r * lat.sin() * lon.sin()) as f32);
            }
        }
        tex.extend_from_slice(&[0.0, 0.0]);
        let mut faces = Vec::new();
        for i in 0..div / 2 {
            for j in 0..div {
                let (a, b) = ((i * div + j) as i32, (i * div + (j + 1) % div) as i32);
                let (c, d) = (((i + 1) * div + j) as i32, ((i + 1) * div + (j + 1) % div) as i32);
                for tri in [[a, c, b], [b, c, d]] {
                    for p in tri {
                        faces.push(p);
                        faces.push(0);
                    }
                }
            }
        }
        let n = faces.len() / 6;
        Mesh { points, tex_coords: tex, faces, smoothing: vec![1; n] }
    }
}
