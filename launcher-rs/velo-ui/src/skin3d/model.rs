//! The pure part of `ui/PlayerSkin3DView`: skin normalising, the vanilla box meshes, the voxel second layer and the
//! cloak model, built into a [`Scene3D`].

use std::collections::HashMap;
use std::sync::Arc;

use velo_core::data::gif_frames;

use crate::color::Rgba;
use crate::image::Image;
use crate::scene3d::{CullFace, Material, MaterialId, Mesh, MeshId, Scene3D, Texture, Transform, TransformId, N3};

/// Power-of-two texture size (8x a 64px skin lands exactly on 512).
const UPSCALE_FACTOR: usize = 8;
const LAYER_THICKNESS: f64 = 0.5;
const LAYER_GAP: f64 = 0.02;
const PALETTE_SIZE: usize = 512;
const PALETTE_CELL: usize = 8;
const PALETTE_COLUMNS: usize = PALETTE_SIZE / PALETTE_CELL;
pub const CAPE_REST_ANGLE: f64 = 9.0;
pub const STILL_TEXTURE_WIDTH: usize = 2048;
pub const ANIMATED_TEXTURE_WIDTH: usize = 512;

/// A skin in the modern square layout (64 x scale), straight ARGB.
pub struct Skin {
    pub size: usize,
    pub argb: Vec<u32>,
}

impl Skin {
    /// All UV / pixel coordinates live in the 64x64 layout; an HD skin just has `scale` texels per unit.
    pub fn scale(&self) -> usize {
        self.size / 64
    }

    pub fn texture(&self) -> Arc<Texture> {
        let factor = (UPSCALE_FACTOR / self.scale()).max(1);
        let (w, h, px) = upscale(&self.argb, self.size, self.size, factor);
        Texture::from_argb(w, h, &px)
    }

    /// Decodes and normalises skin PNG bytes; `None` for anything that isn't a skin.
    pub fn from_png(bytes: &[u8]) -> Option<Skin> {
        let image = Image::from_bytes(bytes)?;
        let (w, h) = (image.width() as usize, image.height() as usize);
        if w < 64 || h < 32 {
            return None;
        }
        normalize(w, h, &image.argb_pixels())
    }
}

/// Any readable skin -> the modern layout: a legacy 64x32 skin gets its left limbs mirrored from the right ones
/// like vanilla does, and its opaque "hat" area is dropped. `None` when the size isn't a known skin size.
pub fn normalize(w: usize, h: usize, source: &[u32]) -> Option<Skin> {
    if w == 0 || w % 64 != 0 || source.len() < w * h {
        return None;
    }
    let scale = w / 64;
    let legacy = h * 2 == w;
    if !legacy && h != w {
        return None;
    }
    let mut out = vec![0u32; w * w];
    out[..w * h].copy_from_slice(&source[..w * h]);
    if legacy {
        let hat_solid = (0..16 * scale).all(|y| (32 * scale..w).all(|x| (source[y * w + x] >> 24) >= 128));
        if hat_solid {
            for y in 0..16 * scale {
                for x in 32 * scale..w {
                    out[y * w + x] = 0;
                }
            }
        }
        const COPIES: [[i64; 6]; 12] = [
            [4, 16, 16, 32, 4, 4], [8, 16, 16, 32, 4, 4], [0, 20, 24, 32, 4, 12], [4, 20, 16, 32, 4, 12],
            [8, 20, 8, 32, 4, 12], [12, 20, 16, 32, 4, 12], [44, 16, -8, 32, 4, 4], [48, 16, -8, 32, 4, 4],
            [40, 20, 0, 32, 4, 12], [44, 20, -8, 32, 4, 12], [48, 20, -16, 32, 4, 12], [52, 20, -8, 32, 4, 12],
        ];
        let s = scale as i64;
        for c in COPIES {
            for dy in 0..c[5] * s {
                for dx in 0..c[4] * s {
                    let (sx, sy) = (c[0] * s + dx, c[1] * s + dy);
                    let tx = (c[0] + c[2]) * s + (c[4] * s - 1 - dx);
                    let ty = (c[1] + c[3]) * s + dy;
                    // the source pixels are the old image's (the copies never read what they wrote)
                    out[ty as usize * w + tx as usize] = if (sy as usize) < h { source[sy as usize * w + sx as usize] } else { 0 };
                }
            }
        }
    }
    // Like vanilla: the base layer is always opaque.
    for r in [[0, 0, 32, 16], [0, 16, 64, 32], [16, 48, 48, 64]] {
        for y in r[1] * scale..r[3] * scale {
            for x in r[0] * scale..r[2] * scale {
                out[y * w + x] |= 0xFF00_0000;
            }
        }
    }
    Some(Skin { size: w, argb: out })
}

/// Nearest-neighbour upscale.
pub fn upscale(argb: &[u32], sw: usize, sh: usize, factor: usize) -> (usize, usize, Vec<u32>) {
    if factor <= 1 {
        return (sw, sh, argb.to_vec());
    }
    let (ow, oh) = (sw * factor, sh * factor);
    let mut big = vec![0u32; ow * oh];
    for y in 0..sh {
        let row = y * factor * ow;
        for x in 0..sw {
            big[row + x * factor..row + x * factor + factor].fill(argb[y * sw + x]);
        }
        for dy in 1..factor {
            big.copy_within(row..row + ow, row + dy * ow);
        }
    }
    (ow, oh, big)
}

/// One body part: base UV, size, centre (x, top y, z), overlay UV (negative = none).
#[derive(Clone, Copy, Debug)]
pub struct Part {
    pub u: f64,
    pub v: f64,
    pub w: f64,
    pub h: f64,
    pub d: f64,
    pub cx: f64,
    pub cy: f64,
    pub cz: f64,
    pub ou: f64,
    pub ov: f64,
}

/// Head, body, right arm, left arm, right leg, left leg. Model space is Minecraft's ModelPart convention (x right,
/// y down), shifted up by 8: the neck is at y = -8.
pub fn parts(slim: bool) -> [Part; 6] {
    let arm = if slim { 3.0 } else { 4.0 };
    let p = |u: f64, v: f64, w: f64, h: f64, d: f64, cx: f64, cy: f64, ou: f64, ov: f64| Part { u, v, w, h, d, cx, cy, cz: 0.0, ou, ov };
    [
        p(0.0, 0.0, 8.0, 8.0, 8.0, 0.0, -16.0, 32.0, 0.0),
        p(16.0, 16.0, 8.0, 12.0, 4.0, 0.0, -8.0, 16.0, 32.0),
        p(40.0, 16.0, arm, 12.0, 4.0, -(4.0 + arm / 2.0), -8.0, 40.0, 32.0),
        p(32.0, 48.0, arm, 12.0, 4.0, 4.0 + arm / 2.0, -8.0, 48.0, 48.0),
        p(0.0, 16.0, 4.0, 12.0, 4.0, -2.0, 4.0, 0.0, 32.0),
        p(16.0, 48.0, 4.0, 12.0, 4.0, 2.0, 4.0, 0.0, 48.0),
    ]
}

/// The joints of the six parts: neck, body from the neck, shoulders, hips.
pub const JOINTS: [[f64; 3]; 6] = [[0.0, -8.0, 0.0], [0.0, -8.0, 0.0], [-5.0, -6.0, 0.0], [5.0, -6.0, 0.0], [-1.9, 4.0, 0.0], [1.9, 4.0, 0.0]];

#[derive(Default)]
struct MeshBuilder {
    points: Vec<f64>,
    tex: Vec<f64>,
    faces: Vec<i32>,
}

impl MeshBuilder {
    fn mesh(self) -> Mesh {
        Mesh {
            points: self.points.into_iter().map(|v| v as f32).collect(),
            tex_coords: self.tex.into_iter().map(|v| v as f32).collect(),
            faces: self.faces,
            smoothing: Vec::new(),
        }
    }
}

type P3 = [f64; 3];

/// The eight corners (vanilla's `vertex` .. `vertex8`), centred on x/z with y from 0 down to h.
pub(super) fn corners(w: f64, h: f64, d: f64) -> [P3; 8] {
    let (x0, x1, y0, y1, z0, z1) = (-w / 2.0, w / 2.0, 0.0, h, -d / 2.0, d / 2.0);
    [[x0, y0, z0], [x1, y0, z0], [x1, y1, z0], [x0, y1, z0], [x0, y0, z1], [x1, y0, z1], [x1, y1, z1], [x0, y1, z1]]
}

/// The six faces of vanilla's `ModelPart.Cuboid`: corner order and UV rectangle `(u1, v1, u2, v2)`.
pub(super) fn cuboid_faces(u: f64, v: f64, w: f64, h: f64, d: f64) -> [([usize; 4], [f64; 4]); 6] {
    let (j, k, l, m, n, o) = (u, u + d, u + d + w, u + d + w + w, u + d + w + d, u + d + w + d + w);
    let (p, q, r) = (v, v + d, v + d + h);
    [
        ([5, 4, 0, 1], [k, p, l, q]), // down
        ([2, 3, 7, 6], [l, q, m, p]), // up
        ([0, 4, 7, 3], [j, q, k, r]), // west
        ([1, 0, 3, 2], [k, q, l, r]), // north
        ([5, 1, 2, 6], [l, q, n, r]), // east
        ([4, 5, 6, 7], [n, q, o, r]), // south
    ]
}

/// One box in model units, built exactly like `ModelPart.Cuboid`.
pub fn box_mesh(u: f64, v: f64, w: f64, h: f64, d: f64, tex_w: f64, tex_h: f64) -> Mesh {
    let c = corners(w, h, d);
    let mut list = MeshBuilder::default();
    for (idx, [u1, v1, u2, v2]) in cuboid_faces(u, v, w, h, d) {
        let p_base = (list.points.len() / 3) as i32;
        for i in idx {
            list.points.extend_from_slice(&c[i]);
        }
        let t_base = (list.tex.len() / 2) as i32;
        list.tex.extend_from_slice(&[u2 / tex_w, v1 / tex_h, u1 / tex_w, v1 / tex_h, u1 / tex_w, v2 / tex_h, u2 / tex_w, v2 / tex_h]);
        for k in [0, 1, 2, 0, 2, 3] {
            list.faces.extend_from_slice(&[p_base + k, t_base + k]);
        }
    }
    list.mesh()
}

/// `addPart`: a textured box for one body part. Culling is off, as in Java.
pub fn add_part(scene: &mut Scene3D, parent: N3, material: MaterialId, part: &Part) -> N3 {
    let mesh = scene.add_mesh(box_mesh(part.u, part.v, part.w, part.h, part.d, 64.0, 64.0));
    let view = scene.mesh_view(mesh, material);
    scene.set_cull_face(view, CullFace::None);
    scene.set_translate(view, part.cx, part.cy, part.cz);
    scene.add_child(parent, view);
    view
}

/// `buildLayerVoxels`: one mesh with a small block for every opaque overlay pixel of the parts (`None` if none).
pub fn layer_voxels(scene: &mut Scene3D, skin: &Skin, parts: &[Part]) -> Option<N3> {
    layer_voxels_with_mesh(scene, skin, parts).map(|(view, _)| view)
}

/// [`layer_voxels`] and its mesh (limbs bend theirs).
pub fn layer_voxels_with_mesh(scene: &mut Scene3D, skin: &Skin, parts: &[Part]) -> Option<(N3, MeshId)> {
    let scale = skin.scale();
    let mut list = MeshBuilder::default();
    let mut order: Vec<u32> = Vec::new();
    let mut index: HashMap<u32, usize> = HashMap::new();
    let texel = |x: i64, y: i64| skin.argb[(y as usize * scale + scale / 2) * skin.size + x as usize * scale + scale / 2];
    let opaque = |x: i64, y: i64| x >= 0 && y >= 0 && x < 64 && y < 64 && (texel(x, y) >> 24) as f64 / 255.0 > 0.05;
    for part in parts {
        if part.ou < 0.0 {
            continue;
        }
        let c = corners(part.w, part.h, part.d);
        let offset = [part.cx, part.cy, part.cz];
        let center = [0.0, part.h / 2.0, 0.0];
        for (idx, [u1, v1, u2, v2]) in cuboid_faces(part.ou, part.ov, part.w, part.h, part.d) {
            let (c0, c1, c2) = (c[idx[0]], c[idx[1]], c[idx[2]]);
            let (min_u, max_u, min_v, max_v) = (u1.min(u2) as i64, u1.max(u2) as i64, v1.min(v2) as i64, v1.max(v2) as i64);
            // Outward normal of this (axis-aligned) face.
            let face_center = [0, 1, 2].map(|i| (c0[i] + c2[i]) / 2.0 - center[i]);
            let [ax, ay, az] = face_center.map(f64::abs);
            let axis = if ax > ay { if ax > az { 0 } else { 2 } } else if ay > az { 1 } else { 2 };
            let mut normal = [0.0; 3];
            normal[axis] = if face_center[axis] > 0.0 { 1.0 } else if face_center[axis] < 0.0 { -1.0 } else { 0.0 };
            let point = |tu: i64, tv: i64| -> P3 {
                let s = (tu as f64 - u1) / (u2 - u1);
                let t = (tv as f64 - v1) / (v2 - v1);
                [0, 1, 2].map(|i| c1[i] + s * (c0[i] - c1[i]) + t * (c2[i] - c1[i]))
            };
            for tv in min_v..max_v {
                for tu in min_u..max_u {
                    if !opaque(tu, tv) {
                        continue;
                    }
                    let inner = [point(tu, tv), point(tu + 1, tv), point(tu + 1, tv + 1), point(tu, tv + 1)]
                        .map(|p| [0, 1, 2].map(|i| p[i] + offset[i] + normal[i] * LAYER_GAP));
                    let outer = inner.map(|p| [0, 1, 2].map(|i| p[i] + normal[i] * LAYER_THICKNESS));
                    let argb = texel(tu, tv) | 0xFF00_0000;
                    // one solid cell per colour: single texels came out greyish through the mipmaps
                    let max = PALETTE_COLUMNS * PALETTE_COLUMNS;
                    let slot = match index.get(&argb) {
                        Some(&i) => i,
                        None if order.len() < max => {
                            index.insert(argb, order.len());
                            order.push(argb);
                            order.len() - 1
                        }
                        None => 0,
                    };
                    let su = (((slot % PALETTE_COLUMNS) * PALETTE_CELL) as f64 + PALETTE_CELL as f64 / 2.0) / PALETTE_SIZE as f64;
                    let sv = (((slot / PALETTE_COLUMNS) * PALETTE_CELL) as f64 + PALETTE_CELL as f64 / 2.0) / PALETTE_SIZE as f64;
                    let uv = [su as f32 as f64, sv as f32 as f64];
                    add_quad(&mut list, outer, uv, Some(normal));
                    // Sides only where the neighbouring pixel on this face is empty.
                    if tv == min_v || !opaque(tu, tv - 1) {
                        add_quad(&mut list, [inner[0], inner[1], outer[1], outer[0]], uv, None);
                    }
                    if tu == max_u - 1 || !opaque(tu + 1, tv) {
                        add_quad(&mut list, [inner[1], inner[2], outer[2], outer[1]], uv, None);
                    }
                    if tv == max_v - 1 || !opaque(tu, tv + 1) {
                        add_quad(&mut list, [inner[2], inner[3], outer[3], outer[2]], uv, None);
                    }
                    if tu == min_u || !opaque(tu - 1, tv) {
                        add_quad(&mut list, [inner[3], inner[0], outer[0], outer[3]], uv, None);
                    }
                }
            }
        }
    }
    if list.points.is_empty() {
        return None;
    }
    let mut palette = vec![0u32; PALETTE_SIZE * PALETTE_SIZE];
    for (i, argb) in order.iter().enumerate() {
        let (x0, y0) = ((i % PALETTE_COLUMNS) * PALETTE_CELL, (i / PALETTE_COLUMNS) * PALETTE_CELL);
        for y in y0..y0 + PALETTE_CELL {
            palette[y * PALETTE_SIZE + x0..y * PALETTE_SIZE + x0 + PALETTE_CELL].fill(*argb);
        }
    }
    let mesh = scene.add_mesh(list.mesh());
    let material = scene.add_material(Material { diffuse_map: Some(Texture::from_argb(PALETTE_SIZE, PALETTE_SIZE, &palette)), ..Default::default() });
    let view = scene.mesh_view(mesh, material);
    scene.set_cull_face(view, CullFace::None);
    Some((view, mesh))
}

/// A quad sampling one texel; when `normal` is given, wound to face along it.
fn add_quad(list: &mut MeshBuilder, mut q: [P3; 4], uv: [f64; 2], normal: Option<P3>) {
    if let Some(n) = normal {
        use crate::scene3d::math::{cross, dot, sub};
        if dot(cross(sub(q[1], q[0]), sub(q[2], q[0])), n) < 0.0 {
            q.swap(1, 3);
        }
    }
    let p_base = (list.points.len() / 3) as i32;
    for p in q {
        list.points.extend_from_slice(&p);
    }
    let t_base = (list.tex.len() / 2) as i32;
    list.tex.extend_from_slice(&uv);
    for k in [0, 1, 2, 0, 2, 3] {
        list.faces.extend_from_slice(&[p_base + k, t_base]);
    }
}

/// The real Minecraft cloak model: a 10x16x1 box with the cape template's UV layout, hinged at the shoulders.
pub struct CapeModel {
    pub node: N3,
    pub swing: TransformId,
    pub material: MaterialId,
    pub mesh_view: N3,
}

fn rgba_to_argb(image: &gif_frames::Frame) -> Vec<u32> {
    image.image.as_raw().chunks_exact(4).map(|p| u32::from_le_bytes([p[2], p[1], p[0], p[3]])).collect()
}

/// A cloak frame -> crisp texture, nearest-neighbour upscaled to about `target_width`.
pub fn cape_texture(frame: &gif_frames::Frame, target_width: usize) -> Arc<Texture> {
    let (w, h) = (frame.image.width() as usize, frame.image.height() as usize);
    let (tw, th, px) = upscale(&rgba_to_argb(frame), w, h, (target_width / w.max(1)).max(1));
    Texture::from_argb(tw, th, &px)
}

/// Builds the cloak (the 64x32 layout or its `decode_cape` crop) hinged at y = 0.
pub fn cape_model(scene: &mut Scene3D, frame: &gif_frames::Frame, texture_width: usize) -> CapeModel {
    let region = gif_frames::is_cape_region(&frame.image);
    let tex_w = if region { gif_frames::CAPE_REGION_WIDTH as f64 } else { 64.0 };
    let tex_h = if region { gif_frames::CAPE_REGION_HEIGHT as f64 } else { 64.0 * frame.image.height() as f64 / frame.image.width().max(1) as f64 };
    let mesh = scene.add_mesh(box_mesh(0.0, 0.0, 10.0, 16.0, 1.0, tex_w, tex_h));
    let material = scene.add_material(Material { diffuse_map: Some(cape_texture(frame, texture_width)), ..Default::default() });
    let view = scene.mesh_view(mesh, material);
    scene.set_cull_face(view, CullFace::None);
    // The template's "outside" is its north face; turned around so it points away from the body.
    scene.add_transform(view, Transform::Translate([0.0, 0.0, 0.5]));
    scene.add_transform(view, Transform::Rotate { angle: 180.0, pivot: [0.0; 3], axis: [0.0, 1.0, 0.0] });
    let hinge = scene.group();
    scene.add_child(hinge, view);
    scene.add_transform(hinge, Transform::Translate([0.0, -8.0, 2.05]));
    let swing = scene.add_transform(hinge, x_rotate(CAPE_REST_ANGLE));
    CapeModel { node: hinge, swing, material, mesh_view: view }
}

pub fn x_rotate(angle: f64) -> Transform {
    Transform::Rotate { angle, pivot: [0.0; 3], axis: [1.0, 0.0, 0.0] }
}
pub fn y_rotate(angle: f64) -> Transform {
    Transform::Rotate { angle, pivot: [0.0; 3], axis: [0.0, 1.0, 0.0] }
}
pub fn z_rotate(angle: f64) -> Transform {
    Transform::Rotate { angle, pivot: [0.0; 3], axis: [0.0, 0.0, 1.0] }
}

/// `Color.gray(v)`
pub fn gray(v: f64) -> Rgba {
    Rgba { r: v, g: v, b: v, a: 1.0 }
}

/// A white-ish point light from a direction, 120 units out.
pub fn key_light(scene: &mut Scene3D, dir: [f64; 3], brightness: f64) -> N3 {
    let light = scene.point_light(gray((brightness + 0.1).min(1.0)));
    scene.set_translate(light, dir[0] * 120.0, dir[1] * 120.0, dir[2] * 120.0);
    light
}

/// The two-light studio setup of the plain viewers: a face turned to the camera shows about the skin's own colours (the
/// stronger lights of the old Java viewer burnt light skins to plain white boxes).
pub fn viewer_lights(scene: &mut Scene3D, root: N3) {
    let ambient = scene.ambient_light(Rgba::rgb(150, 150, 150));
    let a = key_light(scene, [-1.0, -1.0, -1.0], 0.42);
    let b = key_light(scene, [1.0, -0.4, -1.0], 0.16);
    scene.add_children(root, &[ambient, a, b]);
}
