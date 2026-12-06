//! Elbows and knees for emotes, the preview side of the game's `emotes/BendyLimbs`: an arm or leg is cut into an upper
//! and a lower half; with the joint straight it is exactly the vanilla box, bent, the halves meet on the bisecting plane
//! of the fold (the joint ring of the upper half turns by half the fold, the ring of the lower half back by half), so
//! there is no gap and nothing sticks through. The fold of the lower half is `Rx(bx) * Rz(bz)`.
//!
//! The geometry works on limb-local points (the limb's pivot is the origin, y down): [`Limb::map`] moves any point of
//! the straight limb to where the bent one has it. The 3D viewers deform the limb's mesh with it every frame
//! ([`BendLimb`]), the flat figure maps the corners of its two halves.

use super::model::{corners, cuboid_faces, layer_voxels_with_mesh, Part, Skin};
use crate::scene3d::{CullFace, MaterialId, Mesh, MeshId, Scene3D, N3};

type V3 = [f64; 3];
type M3 = [[f64; 3]; 3];

/// A fold smaller than this (radians, both angles) counts as straight.
const STRAIGHT: f32 = 1e-4;

fn apply(m: &M3, v: V3) -> V3 {
    [0, 1, 2].map(|r| m[r][0] * v[0] + m[r][1] * v[1] + m[r][2] * v[2])
}

fn transpose(m: &M3) -> M3 {
    std::array::from_fn(|r| std::array::from_fn(|c| m[c][r]))
}

/// A unit quaternion `(x, y, z, w)` as a matrix.
fn matrix([x, y, z, w]: [f64; 4]) -> M3 {
    [
        [1.0 - 2.0 * (y * y + z * z), 2.0 * (x * y - z * w), 2.0 * (x * z + y * w)],
        [2.0 * (x * y + z * w), 1.0 - 2.0 * (x * x + z * z), 2.0 * (y * z - x * w)],
        [2.0 * (x * z - y * w), 2.0 * (y * z + x * w), 1.0 - 2.0 * (x * x + y * y)],
    ]
}

/// One joint's fold: the lower half's rotation, the half of it the joint rings turn by, and its inverse.
pub struct Fold {
    full: M3,
    half: M3,
    back: M3,
}

impl Fold {
    /// `bx`, `bz` in radians: lower = `Rx(bx) Rz(bz)` (`new Quaternionf().rotationX(bx).rotateZ(bz)`).
    pub fn new(bx: f64, bz: f64) -> Fold {
        let (sx, cx) = (bx / 2.0).sin_cos();
        let (sz, cz) = (bz / 2.0).sin_cos();
        // Hamilton product of Rx and Rz
        let mut q = [sx * cz, -sx * sz, cx * sz, cx * cz];
        if q[3] < 0.0 {
            q = q.map(|v| -v);
        }
        // slerp(identity, q, 0.5) is the normalised sum
        let mut h = [q[0], q[1], q[2], q[3] + 1.0];
        let len = h.iter().map(|v| v * v).sum::<f64>().sqrt();
        h = h.map(|v| v / len);
        let half = matrix(h);
        Fold { full: matrix(q), half, back: transpose(&half) }
    }

    pub fn is_straight(bx: f32, bz: f32) -> bool {
        bx.abs() < STRAIGHT && bz.abs() < STRAIGHT
    }
}

/// A limb's straight box in its own frame: centre line `(cx, cz)`, top `top` (the box is 12 tall; the joint is half way).
#[derive(Clone, Copy, Debug)]
pub struct Limb {
    pub cx: f64,
    pub top: f64,
    pub cz: f64,
}

impl Limb {
    pub fn of(part: &Part) -> Limb {
        Limb { cx: part.cx, top: part.cy, cz: part.cz }
    }

    pub fn joint(&self) -> f64 {
        self.top + 6.0
    }

    /// The bent position of a point of the straight limb (anything above the joint plane is the upper half's, below it the
    /// lower half's; the two agree on the plane). Points off the box (the overlay layer) ride the same wedge.
    pub fn map(&self, fold: &Fold, p: V3) -> V3 {
        let (jy, d) = (self.joint(), [p[0] - self.cx, 0.0, p[2] - self.cz]);
        let at = [self.cx, jy, self.cz];
        if p[1] <= jy {
            let s = (p[1] - self.top) / 6.0;
            let ring = apply(&fold.half, d);
            let far = [p[0], self.top, p[2]];
            [0, 1, 2].map(|k| far[k] + (at[k] + ring[k] - far[k]) * s)
        } else {
            let s = (p[1] - jy) / 6.0;
            let ring = apply(&fold.back, d);
            let far = [d[0], 6.0, d[2]];
            let v = [0, 1, 2].map(|k| ring[k] + (far[k] - ring[k]) * s);
            let v = apply(&fold.full, v);
            [0, 1, 2].map(|k| at[k] + v[k])
        }
    }
}

/// The limb box as the game cuts it: the upper half without its joint end, the lower half's four sides, and the end
/// of the lower half (the hand or foot) - UV exactly as the whole box has them.
fn limb_mesh(part: &Part) -> Mesh {
    let mut mesh = Mesh::new();
    let mut add = |u: f64, v: f64, h: f64, faces: &[usize], dy: f64| {
        let c = corners(part.w, h, part.d);
        for &f in faces {
            let (idx, [u1, v1, u2, v2]) = cuboid_faces(u, v, part.w, h, part.d)[f];
            let p_base = (mesh.points.len() / 3) as i32;
            for i in idx {
                mesh.points.extend_from_slice(&[(c[i][0] + part.cx) as f32, (c[i][1] + part.cy + dy) as f32, (c[i][2] + part.cz) as f32]);
            }
            let t_base = (mesh.tex_coords.len() / 2) as i32;
            mesh.tex_coords.extend_from_slice(&[
                (u2 / 64.0) as f32,
                (v1 / 64.0) as f32,
                (u1 / 64.0) as f32,
                (v1 / 64.0) as f32,
                (u1 / 64.0) as f32,
                (v2 / 64.0) as f32,
                (u2 / 64.0) as f32,
                (v2 / 64.0) as f32,
            ]);
            for k in [0, 1, 2, 0, 2, 3] {
                mesh.faces.extend_from_slice(&[p_base + k, t_base + k]);
            }
        }
    };
    // face order of `cuboid_faces`: down (the limb's top end), up (its far end), west, north, east, south
    add(part.u, part.v, 6.0, &[0, 2, 3, 4, 5], 0.0);
    add(part.u, part.v + 6.0, 6.0, &[2, 3, 4, 5], 6.0);
    add(part.u, part.v, 0.0, &[1], 12.0);
    mesh
}

/// One arm or leg of a 3D player that can fold: its base box and overlay layer, deformed in place.
pub(crate) struct BendLimb {
    limb: Limb,
    base: MeshId,
    base_rest: Vec<f32>,
    layer: Option<(MeshId, Vec<f32>)>,
    /// The fold on show (None = straight, the rest points).
    shown: Option<[f32; 2]>,
}

/// The limb `part` (in its joint's frame) as a bendable base box and overlay layer in `group`; straight it is the
/// vanilla limb.
pub(crate) fn add_limb(scene: &mut Scene3D, group: N3, material: MaterialId, skin: &Skin, part: &Part) -> BendLimb {
    let mesh = limb_mesh(part);
    let base_rest = mesh.points.clone();
    let base = scene.add_mesh(mesh);
    let view = scene.mesh_view(base, material);
    scene.set_cull_face(view, CullFace::None);
    scene.add_child(group, view);
    let layer = layer_voxels_with_mesh(scene, skin, std::slice::from_ref(part)).map(|(view, mesh)| {
        scene.add_child(group, view);
        (mesh, scene.mesh(mesh).points.clone())
    });
    BendLimb { limb: Limb::of(part), base, base_rest, layer, shown: None }
}

impl BendLimb {
    /// Folds the joint by `bx`, `bz` (radians); nothing is touched while it stays as it was.
    pub fn set(&mut self, scene: &mut Scene3D, bx: f32, bz: f32) {
        let straight = Fold::is_straight(bx, bz);
        if straight && self.shown.is_none() || self.shown == Some([bx, bz]) {
            return;
        }
        self.shown = if straight { None } else { Some([bx, bz]) };
        let fold = Fold::new(bx as f64, bz as f64);
        let limb = self.limb;
        let mut write = |scene: &mut Scene3D, id: MeshId, rest: &[f32]| {
            let points = &mut scene.mesh_mut(id).points;
            if straight {
                points.copy_from_slice(rest);
                return;
            }
            for (out, p) in points.chunks_exact_mut(3).zip(rest.chunks_exact(3)) {
                let m = limb.map(&fold, [p[0] as f64, p[1] as f64, p[2] as f64]);
                out[0] = m[0] as f32;
                out[1] = m[1] as f32;
                out[2] = m[2] as f32;
            }
        };
        write(scene, self.base, &self.base_rest);
        if let Some((id, rest)) = &self.layer {
            write(scene, *id, rest);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The two halves meet: the joint ring seen from the upper half and from the lower half is the same set of points,
    /// and the ends keep their place relative to the halves.
    #[test]
    fn rings_coincide() {
        let limb = Limb { cx: -1.0, top: -2.0, cz: 0.0 };
        for (bx, bz) in [(1.2, 0.4), (-1.6, 0.0), (0.0, 0.7), (2.4, -0.9), (-0.3, 0.2)] {
            let fold = Fold::new(bx, bz);
            let jy = limb.joint();
            for (x, z) in [(-3.0, -2.0), (1.0, -2.0), (1.0, 2.0), (-3.0, 2.0), (-1.0, 0.0)] {
                // the lower half's ring as the lower half itself maps it, against the upper half's
                let up = limb.map(&fold, [x, jy - 1e-9, z]);
                let low = limb.map(&fold, [x, jy + 1e-9, z]);
                for k in 0..3 {
                    assert!((up[k] - low[k]).abs() < 1e-6, "gap at ({x},{z}) fold ({bx},{bz}): {up:?} vs {low:?}");
                }
            }
            // the far end of the lower half is the whole limb's lower half turned by `full`
            let end = limb.map(&fold, [limb.cx + 1.0, jy + 6.0, limb.cz + 2.0]);
            let want = apply(&fold.full, [1.0, 6.0, 2.0]);
            for k in 0..3 {
                assert!((end[k] - [limb.cx, jy, limb.cz][k] - want[k]).abs() < 1e-9);
            }
            // the top end of the upper half does not move
            let top = limb.map(&fold, [limb.cx + 1.0, limb.top, limb.cz + 2.0]);
            assert!((top[0] - (limb.cx + 1.0)).abs() < 1e-9 && (top[1] - limb.top).abs() < 1e-9 && (top[2] - (limb.cz + 2.0)).abs() < 1e-9);
        }
    }

    #[test]
    fn straight_is_identity() {
        let limb = Limb { cx: 1.5, top: -2.0, cz: 0.0 };
        let fold = Fold::new(0.0, 0.0);
        for p in [[0.0, -2.0, 1.0], [2.0, 4.0, -2.0], [3.0, 9.0, 2.0], [1.5, 11.5, 0.3]] {
            let m = limb.map(&fold, p);
            for k in 0..3 {
                assert!((m[k] - p[k]).abs() < 1e-9);
            }
        }
    }

    /// The ring seen with the full transform: lower ring rotated by `back` then `full` is `half` of the offset.
    #[test]
    fn half_is_the_square_root() {
        let f = Fold::new(1.2, 0.4);
        let v = [0.7, 0.0, -1.3];
        let twice = apply(&f.half, apply(&f.half, v));
        let full = apply(&f.full, v);
        for k in 0..3 {
            assert!((twice[k] - full[k]).abs() < 1e-9);
        }
    }
}
