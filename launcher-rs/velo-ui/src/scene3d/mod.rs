//! JavaFX's 3D scene graph (`Group`, `MeshView`, `Box`, `Sphere`, `PhongMaterial`, `AmbientLight`, `PointLight`,
//! `PerspectiveCamera`, the transform classes) drawn by a software rasterizer, offscreen. A `SubScene` becomes
//! [`Scene3D::render`]; [`view::sub_scene`] puts the result into a `Canvas` node.
//!
//! Coordinates are JavaFX's: x right, y down, z into the screen. The shading follows the ES2 Phong shader of
//! the JavaFX runtime (`main*Lights.frag`).

pub mod material;
pub mod math;
pub mod mesh;
pub mod raster;
pub mod texture;
pub mod view;

use std::cell::RefCell;
use std::sync::Arc;

pub use material::Material;
pub use math::{Aff, V3};
pub use mesh::Mesh;
pub use texture::Texture;

use crate::color::Rgba;
use raster::{Corner, Lighting, ShaderLight, Target, Tri, SAMPLES};

/// Probe results (gate/ui/Probe3D*): see gate/ui/NOTES-3d.txt
pub(crate) const COLOR_UNIFORM_PREMULTIPLIED: bool = false;
pub(crate) const SMOOTH_WHEN_EMPTY: bool = true;
/// Sign that turns `(p1-p0) x (p2-p0)` into the face's front normal.
pub(crate) const NORMAL_SIGN: f64 = 1.0;
/// Under `CullFace.BACK`, faces whose screen-space area (y down, formula in `render`) is negative are kept.
pub(crate) const FRONT_AREA_POSITIVE: bool = false;

#[derive(Clone, Copy, PartialEq, Eq, Hash, Debug)]
pub struct N3(pub u32);
#[derive(Clone, Copy, PartialEq, Eq, Hash, Debug)]
pub struct MeshId(pub u32);
#[derive(Clone, Copy, PartialEq, Eq, Hash, Debug)]
pub struct MaterialId(pub u32);
#[derive(Clone, Copy, PartialEq, Eq, Hash, Debug)]
pub struct TransformId(pub u32);

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum CullFace {
    Back,
    Front,
    None,
}

/// A `javafx.scene.transform.Transform` in a node's `getTransforms()`.
#[derive(Clone, Copy, Debug)]
pub enum Transform {
    Translate(V3),
    Rotate { angle: f64, pivot: V3, axis: V3 },
    Scale { factors: V3, pivot: V3 },
    Affine(Aff),
}

impl Transform {
    pub fn matrix(&self) -> Aff {
        match *self {
            Transform::Translate(t) => Aff::translate(t[0], t[1], t[2]),
            Transform::Rotate { angle, pivot, axis } => Aff::rotate_about(angle, pivot, axis),
            Transform::Scale { factors, pivot } => Aff::scale_about(factors, pivot),
            Transform::Affine(a) => a,
        }
    }
}

enum Kind {
    Group,
    MeshView { mesh: MeshId, material: MaterialId, cull: CullFace },
    Ambient(Rgba),
    Point { color: Rgba, attenuation: [f64; 3], range: f64 },
    Camera { fov: f64, near: f64, far: f64 },
}

struct Node {
    kind: Kind,
    parent: Option<N3>,
    children: Vec<N3>,
    translate: V3,
    scale: V3,
    rotate: f64,
    rotation_axis: V3,
    transforms: Vec<TransformId>,
    visible: bool,
    opacity: f64,
    light_on: bool,
}

#[derive(Default)]
pub struct Scene3D {
    nodes: Vec<Node>,
    meshes: Vec<Mesh>,
    normals: RefCell<Vec<Option<Arc<Vec<[f32; 3]>>>>>,
    materials: Vec<Material>,
    transforms: Vec<Transform>,
}

/// A rendered picture: premultiplied `0xAARRGGBB`.
pub struct Frame {
    pub w: usize,
    pub h: usize,
    pub argb: Vec<u32>,
}

pub struct RenderParams {
    /// the sub scene's size in logical pixels
    pub width: f64,
    pub height: f64,
    /// device pixels per logical pixel
    pub scale: f64,
    pub camera: N3,
    pub fill: Rgba,
    pub antialiasing: bool,
}

impl Frame {
    pub fn to_image(&self) -> Option<crate::image::Image> {
        crate::image::Image::from_argb_premul(self.w, self.h, &self.argb)
    }
}

impl Scene3D {
    pub fn new() -> Scene3D {
        Scene3D::default()
    }

    fn make(&mut self, kind: Kind) -> N3 {
        self.nodes.push(Node {
            kind,
            parent: None,
            children: Vec::new(),
            translate: [0.0; 3],
            scale: [1.0; 3],
            rotate: 0.0,
            rotation_axis: [0.0, 0.0, 1.0],
            transforms: Vec::new(),
            visible: true,
            opacity: 1.0,
            light_on: true,
        });
        N3(self.nodes.len() as u32 - 1)
    }

    // ---- nodes ----
    pub fn group(&mut self) -> N3 {
        self.make(Kind::Group)
    }
    pub fn mesh_view(&mut self, mesh: MeshId, material: MaterialId) -> N3 {
        self.make(Kind::MeshView { mesh, material, cull: CullFace::Back })
    }
    /// `new Box(w, h, d)` with a material
    pub fn cuboid(&mut self, w: f64, h: f64, d: f64, material: MaterialId) -> N3 {
        let m = self.add_mesh(Mesh::cuboid(w, h, d));
        self.mesh_view(m, material)
    }
    /// `new Sphere(r)`
    pub fn sphere(&mut self, r: f64, material: MaterialId) -> N3 {
        let m = self.add_mesh(Mesh::sphere(r));
        self.mesh_view(m, material)
    }
    pub fn ambient_light(&mut self, c: Rgba) -> N3 {
        self.make(Kind::Ambient(c))
    }
    pub fn point_light(&mut self, c: Rgba) -> N3 {
        self.make(Kind::Point { color: c, attenuation: [1.0, 0.0, 0.0], range: f64::MAX })
    }
    /// `new PerspectiveCamera(true)` (vertical field of view in degrees)
    pub fn camera(&mut self, fov: f64, near: f64, far: f64) -> N3 {
        self.make(Kind::Camera { fov, near, far })
    }
    pub fn set_camera(&mut self, cam: N3, fov: f64, near: f64, far: f64) {
        if let Kind::Camera { fov: f, near: n, far: fr } = &mut self.nodes[cam.0 as usize].kind {
            (*f, *n, *fr) = (fov, near, far);
        }
    }
    pub fn set_light_on(&mut self, n: N3, on: bool) {
        self.nodes[n.0 as usize].light_on = on;
    }
    pub fn set_light_color(&mut self, n: N3, c: Rgba) {
        match &mut self.nodes[n.0 as usize].kind {
            Kind::Ambient(x) => *x = c,
            Kind::Point { color, .. } => *color = c,
            _ => {}
        }
    }

    pub fn add_child(&mut self, parent: N3, child: N3) {
        if let Some(old) = self.nodes[child.0 as usize].parent {
            self.nodes[old.0 as usize].children.retain(|c| *c != child);
        }
        self.nodes[child.0 as usize].parent = Some(parent);
        self.nodes[parent.0 as usize].children.push(child);
    }
    pub fn add_children(&mut self, parent: N3, kids: &[N3]) {
        for k in kids {
            self.add_child(parent, *k);
        }
    }
    pub fn remove_child(&mut self, parent: N3, child: N3) {
        self.nodes[parent.0 as usize].children.retain(|c| *c != child);
        if self.nodes[child.0 as usize].parent == Some(parent) {
            self.nodes[child.0 as usize].parent = None;
        }
    }
    pub fn clear_children(&mut self, parent: N3) {
        for c in std::mem::take(&mut self.nodes[parent.0 as usize].children) {
            self.nodes[c.0 as usize].parent = None;
        }
    }
    pub fn children(&self, n: N3) -> &[N3] {
        &self.nodes[n.0 as usize].children
    }
    pub fn parent(&self, n: N3) -> Option<N3> {
        self.nodes[n.0 as usize].parent
    }

    // ---- node properties ----
    pub fn set_translate(&mut self, n: N3, x: f64, y: f64, z: f64) {
        self.nodes[n.0 as usize].translate = [x, y, z];
    }
    pub fn set_translate_x(&mut self, n: N3, v: f64) {
        self.nodes[n.0 as usize].translate[0] = v;
    }
    pub fn set_translate_y(&mut self, n: N3, v: f64) {
        self.nodes[n.0 as usize].translate[1] = v;
    }
    pub fn set_translate_z(&mut self, n: N3, v: f64) {
        self.nodes[n.0 as usize].translate[2] = v;
    }
    pub fn translate_of(&self, n: N3) -> V3 {
        self.nodes[n.0 as usize].translate
    }
    pub fn set_scale(&mut self, n: N3, x: f64, y: f64, z: f64) {
        self.nodes[n.0 as usize].scale = [x, y, z];
    }
    /// `setRotate` / `setRotationAxis`
    pub fn set_rotate(&mut self, n: N3, degrees: f64) {
        self.nodes[n.0 as usize].rotate = degrees;
    }
    pub fn set_rotation_axis(&mut self, n: N3, axis: V3) {
        self.nodes[n.0 as usize].rotation_axis = axis;
    }
    pub fn set_visible(&mut self, n: N3, v: bool) {
        self.nodes[n.0 as usize].visible = v;
    }
    pub fn set_opacity(&mut self, n: N3, o: f64) {
        self.nodes[n.0 as usize].opacity = o;
    }
    pub fn set_cull_face(&mut self, n: N3, c: CullFace) {
        if let Kind::MeshView { cull, .. } = &mut self.nodes[n.0 as usize].kind {
            *cull = c;
        }
    }
    pub fn set_material(&mut self, n: N3, m: MaterialId) {
        if let Kind::MeshView { material, .. } = &mut self.nodes[n.0 as usize].kind {
            *material = m;
        }
    }
    pub fn set_mesh(&mut self, n: N3, m: MeshId) {
        if let Kind::MeshView { mesh, .. } = &mut self.nodes[n.0 as usize].kind {
            *mesh = m;
        }
    }

    /// `getTransforms().add(t)`
    pub fn add_transform(&mut self, n: N3, t: Transform) -> TransformId {
        self.transforms.push(t);
        let id = TransformId(self.transforms.len() as u32 - 1);
        self.nodes[n.0 as usize].transforms.push(id);
        id
    }
    /// A free transform to add to several nodes or set later
    pub fn transform_mut(&mut self, t: TransformId) -> &mut Transform {
        &mut self.transforms[t.0 as usize]
    }
    pub fn set_transform(&mut self, t: TransformId, v: Transform) {
        self.transforms[t.0 as usize] = v;
    }
    pub fn clear_transforms(&mut self, n: N3) {
        self.nodes[n.0 as usize].transforms.clear();
    }

    // ---- data ----
    pub fn add_mesh(&mut self, m: Mesh) -> MeshId {
        self.meshes.push(m);
        self.normals.borrow_mut().push(None);
        MeshId(self.meshes.len() as u32 - 1)
    }
    pub fn mesh_mut(&mut self, id: MeshId) -> &mut Mesh {
        self.normals.borrow_mut()[id.0 as usize] = None;
        &mut self.meshes[id.0 as usize]
    }
    pub fn mesh(&self, id: MeshId) -> &Mesh {
        &self.meshes[id.0 as usize]
    }
    pub fn add_material(&mut self, m: Material) -> MaterialId {
        self.materials.push(m);
        MaterialId(self.materials.len() as u32 - 1)
    }
    pub fn material_mut(&mut self, id: MaterialId) -> &mut Material {
        &mut self.materials[id.0 as usize]
    }

    // ---- geometry ----
    fn local_matrix(&self, n: N3) -> Aff {
        let node = &self.nodes[n.0 as usize];
        let mut m = Aff::translate(node.translate[0], node.translate[1], node.translate[2]);
        let needs_pivot = node.rotate != 0.0 || node.scale != [1.0; 3];
        if needs_pivot {
            let pivot = self.local_bounds(n).map(|(lo, hi)| [(lo[0] + hi[0]) / 2.0, (lo[1] + hi[1]) / 2.0, (lo[2] + hi[2]) / 2.0]).unwrap_or([0.0; 3]);
            if node.rotate != 0.0 {
                m = m.mul(&Aff::rotate_about(node.rotate, pivot, node.rotation_axis));
            }
            if node.scale != [1.0; 3] {
                m = m.mul(&Aff::scale_about(node.scale, pivot));
            }
        }
        for t in &node.transforms {
            m = m.mul(&self.transforms[t.0 as usize].matrix());
        }
        m
    }

    /// The node's bounds in its own coordinates, before its own transform (JavaFX's layout bounds).
    pub fn local_bounds(&self, n: N3) -> Option<(V3, V3)> {
        let node = &self.nodes[n.0 as usize];
        match &node.kind {
            Kind::MeshView { mesh, .. } => self.meshes[mesh.0 as usize].bounds(),
            Kind::Group => {
                let mut lo = [f64::MAX; 3];
                let mut hi = [f64::MIN; 3];
                let mut any = false;
                for &c in &node.children {
                    if !self.nodes[c.0 as usize].visible {
                        continue;
                    }
                    if let Some((l, h)) = self.local_bounds(c) {
                        let m = self.local_matrix(c);
                        for i in 0..8 {
                            let p = [if i & 1 == 0 { l[0] } else { h[0] }, if i & 2 == 0 { l[1] } else { h[1] }, if i & 4 == 0 { l[2] } else { h[2] }];
                            let q = m.apply(p);
                            for k in 0..3 {
                                lo[k] = lo[k].min(q[k]);
                                hi[k] = hi[k].max(q[k]);
                            }
                            any = true;
                        }
                    }
                }
                any.then_some((lo, hi))
            }
            _ => None,
        }
    }

    /// `localToScene` as far as this scene's tree goes.
    pub fn world(&self, n: N3) -> Aff {
        let mut m = self.local_matrix(n);
        let mut cur = self.nodes[n.0 as usize].parent;
        while let Some(p) = cur {
            m = self.local_matrix(p).mul(&m);
            cur = self.nodes[p.0 as usize].parent;
        }
        m
    }

    fn corner_normals(&self, id: MeshId) -> Arc<Vec<[f32; 3]>> {
        let mut cache = self.normals.borrow_mut();
        if let Some(n) = &cache[id.0 as usize] {
            return n.clone();
        }
        let n = Arc::new(self.meshes[id.0 as usize].corner_normals());
        cache[id.0 as usize] = Some(n.clone());
        n
    }

    /// Where a point of the scene lands on the picture (logical pixels) and its distance along the view axis;
    /// `None` behind the camera. (What `localToScene` plus the camera projection give for overlays.)
    pub fn project(&self, camera: N3, width: f64, height: f64, p: V3) -> Option<(f64, f64, f64)> {
        let Kind::Camera { fov, .. } = self.nodes[camera.0 as usize].kind else { return None };
        let inv = self.world(camera).inverse();
        let v = inv.apply(p);
        if v[2] <= 1e-9 {
            return None;
        }
        let f = (height / 2.0) / (fov.to_radians() / 2.0).tan();
        Some((width / 2.0 + f * v[0] / v[2], height / 2.0 + f * v[1] / v[2], v[2]))
    }

    pub fn render(&self, root: N3, p: &RenderParams) -> Frame {
        let w = ((p.width * p.scale).round() as usize).max(1);
        let h = ((p.height * p.scale).round() as usize).max(1);
        let Kind::Camera { fov, near, far } = self.nodes[p.camera.0 as usize].kind else {
            return Frame { w, h, argb: vec![0; w * h] };
        };
        let cam_world = self.world(p.camera);
        let to_view = cam_world.inverse();
        let eye = cam_world.apply([0.0; 3]);
        let focal = (h as f64 / 2.0) / (fov.to_radians() / 2.0).tan();

        // lights and drawables
        let mut ambient = [0.0; 3];
        let mut lights = Vec::new();
        let mut draws: Vec<(N3, Aff, f64)> = Vec::new();
        self.collect(root, &self.parent_world(root), 1.0, &mut ambient, &mut lights, &mut draws);
        lights.truncate(3);
        let lighting = Lighting { ambient: [ambient[0].min(1.0), ambient[1].min(1.0), ambient[2].min(1.0)], lights };

        let mut tris: Vec<Tri> = Vec::new();
        for (n, world, opacity) in &draws {
            let Kind::MeshView { mesh, material, cull } = &self.nodes[n.0 as usize].kind else { continue };
            let m = &self.meshes[mesh.0 as usize];
            let normals = self.corner_normals(*mesh);
            let mat = &self.materials[material.0 as usize];
            let to_view_m = to_view.mul(world);
            for f in 0..m.face_count() {
                let mut c = [Corner::default(); 3];
                let mut view = [[0.0; 3]; 3];
                for k in 0..3 {
                    let pi = m.faces[f * 6 + k * 2] as usize;
                    let ti = m.faces[f * 6 + k * 2 + 1] as usize;
                    let local = m.point(pi);
                    c[k].pos = world.apply(local);
                    view[k] = to_view_m.apply(local);
                    let nl = normals[f * 3 + k];
                    let nw = world.apply_dir([nl[0] as f64, nl[1] as f64, nl[2] as f64]);
                    c[k].nrm = [nw[0] as f32, nw[1] as f32, nw[2] as f32];
                    let uv = if m.tex_coords.len() >= (ti + 1) * 2 { [m.tex_coords[ti * 2] as f64, m.tex_coords[ti * 2 + 1] as f64] } else { [0.0, 0.0] };
                    c[k].uv = uv;
                }
                // clip against the near plane in view space
                let mut poly: Vec<(V3, Corner)> = (0..3).map(|k| (view[k], c[k])).collect();
                poly = clip_near(poly, near);
                if poly.len() < 3 {
                    continue;
                }
                let proj = |(v, mut cr): (V3, Corner)| -> Corner {
                    cr.sx = w as f64 / 2.0 + focal * v[0] / v[2];
                    cr.sy = h as f64 / 2.0 + focal * v[1] / v[2];
                    cr.iz = 1.0 / v[2];
                    cr
                };
                let pc: Vec<Corner> = poly.into_iter().map(proj).collect();
                for i in 1..pc.len() - 1 {
                    let v = [pc[0], pc[i], pc[i + 1]];
                    let area = (v[1].sx - v[0].sx) * (v[2].sy - v[0].sy) - (v[1].sy - v[0].sy) * (v[2].sx - v[0].sx);
                    let front = (area > 0.0) == FRONT_AREA_POSITIVE;
                    let keep = match cull {
                        CullFace::None => true,
                        CullFace::Back => front,
                        CullFace::Front => !front,
                    };
                    if keep {
                        tris.push(Tri { v, material: mat, lighting: &lighting, opacity: *opacity });
                    }
                }
            }
        }

        // buffers: premultiplied fill colour in every sample
        let fill = [p.fill.r * p.fill.a, p.fill.g * p.fill.a, p.fill.b * p.fill.a, p.fill.a].map(|v| (v * 255.0 + 0.5) as u8);
        let spp = if p.antialiasing { SAMPLES } else { 1 };
        let mut color = vec![fill; w * h * SAMPLES];
        let mut depth = vec![0f32; w * h * SAMPLES];
        let threads = std::thread::available_parallelism().map(|n| n.get()).unwrap_or(2).min(8).min((h / 16).max(1));
        let band = h.div_ceil(threads);
        let far_iz = 1.0 / far;
        std::thread::scope(|s| {
            let mut color_rest: &mut [[u8; 4]] = &mut color;
            let mut depth_rest: &mut [f32] = &mut depth;
            for b in 0..threads {
                let y0 = b * band;
                let rows = band.min(h.saturating_sub(y0));
                if rows == 0 {
                    break;
                }
                let (c, cr) = color_rest.split_at_mut(rows * w * SAMPLES);
                let (d, dr) = depth_rest.split_at_mut(rows * w * SAMPLES);
                color_rest = cr;
                depth_rest = dr;
                let tris = &tris;
                s.spawn(move || {
                    let mut t = Target { w, y0, rows, color: c, depth: d, eye, far_iz, samples: spp };
                    for tri in tris.iter() {
                        let (miny, maxy) = tri.v.iter().fold((f64::MAX, f64::MIN), |(lo, hi), v| (lo.min(v.sy), hi.max(v.sy)));
                        if maxy < y0 as f64 - 1.0 || miny > (y0 + rows) as f64 + 1.0 {
                            continue;
                        }
                        raster::draw(&mut t, tri);
                    }
                });
            }
        });
        // resolve
        let mut argb = Vec::with_capacity(w * h);
        for px in 0..w * h {
            let mut acc = [0u32; 4];
            for s in 0..spp {
                let c = color[px * SAMPLES + s];
                for k in 0..4 {
                    acc[k] += c[k] as u32;
                }
            }
            let v = acc.map(|a| (a + spp as u32 / 2) / spp as u32);
            argb.push(v[3] << 24 | v[0] << 16 | v[1] << 8 | v[2]);
        }
        Frame { w, h, argb }
    }

    fn parent_world(&self, n: N3) -> Aff {
        match self.nodes[n.0 as usize].parent {
            Some(p) => self.world(p),
            None => Aff::IDENTITY,
        }
    }

    fn collect(&self, n: N3, parent: &Aff, opacity: f64, ambient: &mut [f64; 3], lights: &mut Vec<ShaderLight>, draws: &mut Vec<(N3, Aff, f64)>) {
        let node = &self.nodes[n.0 as usize];
        if !node.visible {
            return;
        }
        let world = parent.mul(&self.local_matrix(n));
        let opacity = opacity * node.opacity;
        match &node.kind {
            Kind::Ambient(c) if node.light_on => {
                ambient[0] += c.r;
                ambient[1] += c.g;
                ambient[2] += c.b;
            }
            Kind::Point { color, attenuation, range } if node.light_on => {
                lights.push(ShaderLight { pos: world.apply([0.0; 3]), color: [color.r, color.g, color.b], attn: *attenuation, range: *range });
            }
            Kind::MeshView { .. } => draws.push((n, world, opacity)),
            _ => {}
        }
        for &c in &node.children {
            self.collect(c, &world, opacity, ambient, lights, draws);
        }
    }
}

fn clip_near(poly: Vec<(V3, Corner)>, near: f64) -> Vec<(V3, Corner)> {
    let mut out = Vec::with_capacity(poly.len() + 1);
    for i in 0..poly.len() {
        let (a, b) = (&poly[i], &poly[(i + 1) % poly.len()]);
        let (ina, inb) = (a.0[2] >= near, b.0[2] >= near);
        if ina {
            out.push(*a);
        }
        if ina != inb {
            let t = (near - a.0[2]) / (b.0[2] - a.0[2]);
            let mix = |x: f64, y: f64| x + (y - x) * t;
            let v = [mix(a.0[0], b.0[0]), mix(a.0[1], b.0[1]), near];
            let (ca, cb) = (&a.1, &b.1);
            let mut c = Corner::default();
            for k in 0..3 {
                c.pos[k] = mix(ca.pos[k], cb.pos[k]);
                c.nrm[k] = mix(ca.nrm[k] as f64, cb.nrm[k] as f64) as f32;
            }
            for k in 0..2 {
                c.uv[k] = mix(ca.uv[k], cb.uv[k]);
            }
            out.push((v, c));
        }
    }
    out
}
