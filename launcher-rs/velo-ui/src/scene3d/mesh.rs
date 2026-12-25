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

    /// Per face corner the tangent frame `[tangent, bitangent, normal]`, built like the runtime's `BaseMesh`
    /// (`computeTBNormal`, `MeshVertex.processVertices`, `MeshUtil.fixTSpace`): the shading depends on it wherever
    /// faces share points, because light and eye vectors are interpolated in tangent space. `None` = dead face.
    pub fn corner_frames(&self) -> Vec<Option<[[f32; 3]; 3]>> {
        use super::math::{cross, dot, norm, sub};
        type Frame = [[f64; 3]; 3]; // normal, tangent, bitangent
        struct Vert {
            frame: Frame,
            group: i32,
            tex: i32,
            /// -1 unwelded, -2 averaged, -3 welding, >= 0 done
            index: i64,
            /// welded into another vertex: whose frame it uses
            same_as: usize,
        }
        let n = self.face_count();
        let uv = |t: i32| -> [f64; 2] {
            let t = t.max(0) as usize;
            if self.tex_coords.len() >= (t + 1) * 2 {
                [self.tex_coords[t * 2] as f64, self.tex_coords[t * 2 + 1] as f64]
            } else {
                [0.0, 0.0]
            }
        };
        let all_same = self.smoothing.is_empty() || self.smoothing.iter().all(|&g| g == self.smoothing[0]);
        let all_hard = !self.smoothing.is_empty() && self.smoothing.iter().all(|&g| g == 0);
        let points = self.points.len() / 3;
        let mut chains: Vec<Vec<usize>> = vec![Vec::new(); points];
        let mut verts: Vec<Vert> = Vec::with_capacity(n * 3);
        let mut corner = vec![None; n * 3];
        for f in 0..n {
            let pi = [0, 1, 2].map(|k| self.faces[f * 6 + k * 2]);
            let ti = [0, 1, 2].map(|k| self.faces[f * 6 + k * 2 + 1]);
            if pi[0] == pi[1] || pi[1] == pi[2] || pi[2] == pi[0] || pi.iter().any(|&p| p < 0 || p as usize >= points) {
                continue;
            }
            let p = pi.map(|i| self.point(i as usize));
            let t = ti.map(uv);
            let e1 = sub(p[1], p[0]);
            let e2 = sub(p[2], p[0]);
            let normal = norm(cross(e1, e2));
            let du = [0.0, t[1][0] - t[0][0], t[1][1] - t[0][1]];
            let dv = [0.0, t[2][0] - t[0][0], t[2][1] - t[0][1]];
            let (tan, bit);
            if (du[1] as f32 * dv[2] as f32) == (du[2] as f32 * dv[1] as f32) {
                // no usable texture mapping: along the longer edge
                if dot(e1, e1) > dot(e2, e2) {
                    tan = norm(e1);
                    bit = cross(normal, tan);
                } else {
                    bit = norm(e2);
                    tan = cross(bit, normal);
                }
            } else {
                let mut a = [0.0; 3];
                let mut b = [0.0; 3];
                for axis in 0..3 {
                    let c = cross([e1[axis], du[1], du[2]], [e2[axis], dv[1], dv[2]]);
                    a[axis] = -c[1] / c[0];
                    b[axis] = -c[2] / c[0];
                }
                tan = norm(a);
                bit = norm(b);
            }
            let group = if self.smoothing.is_empty() { 1 } else { self.smoothing[f] };
            for k in 0..3 {
                let at = verts.len();
                verts.push(Vert { frame: [normal, tan, bit], group, tex: ti[k], index: -1, same_as: at });
                chains[pi[k] as usize].push(at);
                corner[f * 3 + k] = Some(at);
            }
        }
        let mut next = 0i64;
        for chain in &mut chains {
            if chain.is_empty() {
                continue;
            }
            // the runtime links new vertices at the head of each point's chain
            chain.reverse();
            if !all_hard {
                if all_same {
                    let mut sum = [0.0; 3];
                    for &v in chain.iter() {
                        for c in 0..3 {
                            sum[c] += verts[v].frame[0][c];
                        }
                    }
                    if dot(sum, sum) > 0.0625 {
                        let s = norm(sum);
                        for &v in chain.iter() {
                            verts[v].frame[0] = s;
                        }
                    }
                } else {
                    // merge the group masks of vertices that share a bit, then average per mask
                    let mut i = 0;
                    while i < chain.len() {
                        let mut changed = false;
                        for j in i + 1..chain.len() {
                            let (a, b) = (verts[chain[i]].group, verts[chain[j]].group);
                            if a & b != 0 && a != b {
                                verts[chain[i]].group = a | b;
                                verts[chain[j]].group = a | b;
                                changed = true;
                            }
                        }
                        if !changed {
                            i += 1;
                        }
                    }
                    for i in 0..chain.len() {
                        let v = chain[i];
                        if verts[v].index != -1 {
                            continue;
                        }
                        let group = verts[v].group;
                        let mut sum = verts[v].frame[0];
                        for &u in &chain[i + 1..] {
                            if verts[u].group == group {
                                verts[u].index = -2;
                                for c in 0..3 {
                                    sum[c] += verts[u].frame[0][c];
                                }
                            }
                        }
                        if dot(sum, sum) > 0.0625 {
                            let s = norm(sum);
                            for &u in &chain[i..] {
                                if verts[u].group == group {
                                    verts[u].frame[0] = s;
                                }
                            }
                        }
                    }
                }
            }
            // weld vertices with the same texture coordinate and nearly the same frame
            for i in 0..chain.len() {
                let v = chain[i];
                if verts[v].index >= 0 {
                    continue;
                }
                let own = verts[v].frame;
                let mut sum = own;
                let mut welded = Vec::new();
                for &u in &chain[i + 1..] {
                    if verts[u].index >= 0 {
                        continue;
                    }
                    let o = verts[u].frame;
                    if verts[v].tex == verts[u].tex && dot(own[0], o[0]) >= 0.9952 && dot(own[1], o[1]) >= 0.866 && dot(own[2], o[2]) >= 0.866 {
                        verts[u].index = -3;
                        welded.push(u);
                        for a in 0..3 {
                            for c in 0..3 {
                                sum[a][c] += o[a][c];
                            }
                        }
                    }
                }
                if !welded.is_empty() && dot(sum[0], sum[0]) >= 0.9952 && dot(sum[1], sum[1]) >= 0.866 && dot(sum[2], sum[2]) >= 0.866 {
                    verts[v].frame = fix_frame(sum);
                    for &u in &welded {
                        verts[u].index = next;
                        verts[u].same_as = v;
                    }
                } else {
                    verts[v].frame = fix_frame(own);
                }
                verts[v].index = next;
                next += 1;
            }
        }
        corner
            .into_iter()
            .map(|at| {
                at.map(|at| {
                    let f = verts[verts[at].same_as].frame;
                    [f[1], f[2], f[0]].map(|v| [v[0] as f32, v[1] as f32, v[2] as f32])
                })
            })
            .collect()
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

/// `MeshUtil.fixTSpace`: unit normal, tangents at right angles to it and to each other.
fn fix_frame(f: [[f64; 3]; 3]) -> [[f64; 3]; 3] {
    use super::math::{cross, dot, len, norm};
    let [n, mut t, mut b] = f;
    let n_len = len(n);
    let ort = |a: [f64; 3], v: [f64; 3]| cross(cross(a, v), a);
    t = ort(n, t);
    b = ort(n, b);
    let (lt, lb) = (len(t), len(b));
    let cos = dot(t, b) / (lt * lb);
    let scale = |v: [f64; 3], s: f64| [v[0] * s, v[1] * s, v[2] * s];
    let add = |a: [f64; 3], c: [f64; 3]| [a[0] + c[0], a[1] + c[1], a[2] + c[2]];
    let (nt, nb);
    if cos.abs() > 0.998 {
        let mut side = norm(cross(n, t));
        if dot(side, b) < 0.0 {
            side = scale(side, -1.0);
        }
        nt = scale(t, 1.0 / lt);
        nb = side;
    } else {
        let a = cos.clamp(-1.0, 1.0).acos();
        let phi = (std::f64::consts::FRAC_PI_2 - a) * 0.5;
        let v1 = (phi.sin(), phi.cos());
        let v2 = ((phi + a).sin(), (phi + a).cos());
        let b1 = ort(t, b);
        let lb1 = len(b1);
        nt = add(scale(t, v1.1 / lt), scale(b1, -v1.0 / lb1));
        nb = add(scale(t, v2.1 / lt), scale(b1, v2.0 / lb1));
    }
    [scale(n, 1.0 / n_len), nt, nb]
}
