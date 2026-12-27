//! JavaFX's 3D scene graph (`Group`, `MeshView`, `Box`, `Sphere`, `PhongMaterial`, `AmbientLight`, `PointLight`,
//! `PerspectiveCamera`, the transform classes) drawn by a software rasterizer, offscreen. A `SubScene` becomes
//! [`Scene3D::render`]; [`view::sub_scene`] puts the result into a `Canvas` node.
//!
//! Coordinates are JavaFX's: x right, y down, z into the screen. The shading follows the ES2 Phong shader of
//! the JavaFX runtime (`main*Lights.frag`).

pub mod gpu;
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
pub use view::SubScene;

use crate::color::Rgba;
use raster::{Corner, Lighting, ShaderLight, Target, Tri, SAMPLES};

/// Settled against the real pipeline by `gate/ui/scene3d.sh`: colour uniforms are straight, an empty smoothing-group
/// list smooths everything, node opacity does not reach 3D shapes.
pub(crate) const COLOR_UNIFORM_PREMULTIPLIED: bool = false;
/// Under `CullFace.BACK`, faces whose screen-space area (y down, formula in `render`) is negative are kept.
pub(crate) const FRONT_AREA_POSITIVE: bool = false;

thread_local! {
    static BUFFERS: RefCell<(Vec<[u8; 4]>, Vec<u32>)> = const { RefCell::new((Vec::new(), Vec::new())) };
}

/// Drops this thread's kept sample buffers.
pub(crate) fn release_buffers() {
    BUFFERS.with(|b| *b.borrow_mut() = (Vec::new(), Vec::new()));
}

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
    light_on: bool,
}

#[derive(Default)]
pub struct Scene3D {
    nodes: Vec<Node>,
    meshes: Vec<Mesh>,
    frames: RefCell<Vec<Option<Arc<Vec<Option<[[f32; 3]; 3]>>>>>>,
    materials: Vec<Arc<Material>>,
    transforms: Vec<Transform>,
    free_nodes: Vec<u32>,
    free_meshes: Vec<u32>,
    free_materials: Vec<u32>,
}

/// What [`Scene3D::reach`] measures.
#[derive(Clone, Copy, Debug)]
pub struct Reach {
    pub radius: f64,
    pub top: f64,
    pub bottom: f64,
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

/// A prepared frame: its triangles in screen space with their materials.
#[derive(Default)]
pub struct Job {
    w: usize,
    h: usize,
    fill: [u8; 4],
    samples: usize,
    near: f64,
    z_scale: f64,
    tris: Vec<Tri>,
    materials: Vec<Arc<Material>>,
    lighting: Lighting,
}

impl Job {
    pub fn size(&self) -> (usize, usize) {
        (self.w, self.h)
    }

    /// Draws it, on all cores.
    pub fn raster(self) -> Frame {
        if self.tris.is_empty() && self.samples == 0 {
            return Frame { w: self.w, h: self.h, argb: vec![0; self.w * self.h] };
        }
        // buffers: premultiplied fill colour in every sample, kept between frames (fresh pages cost more than drawing)
        let Job { w, h, fill, samples: spp, near, z_scale, ref tris, ref materials, ref lighting } = self;
        let (mut color, mut depth) = BUFFERS.with(|b| std::mem::take(&mut *b.borrow_mut()));
        color.resize(w * h * SAMPLES, [0; 4]);
        depth.resize(w * h * SAMPLES, 0);
        // many narrow bands taken in turn: the figure sits in the middle, equal slices would leave threads idle
        static CAP: std::sync::OnceLock<usize> = std::sync::OnceLock::new();
        let cap = *CAP.get_or_init(|| std::env::var("VELO_3D_THREADS").ok().and_then(|v| v.parse().ok()).unwrap_or(6));
        let threads = std::thread::available_parallelism().map(|n| n.get()).unwrap_or(2).min(cap).min((h / 16).max(1)).max(1);
        let rows_per_band = (h / (threads * 6)).max(8);
        let mut argb = vec![0u32; w * h];
        // what a pixel without any triangle resolves to (every sample holds the fill colour)
        let cleared = {
            let mut acc = [0u32; 4];
            for _ in 0..spp {
                for k in 0..4 {
                    acc[k] += fill[k] as u32;
                }
            }
            let v = acc.map(|a| (a + spp as u32 / 2) / spp as u32);
            v[3] << 24 | v[0] << 16 | v[1] << 8 | v[2]
        };
        {
            let bands: Vec<(usize, &mut [[u8; 4]], &mut [u32], &mut [u32])> = color
                .chunks_mut(rows_per_band * w * SAMPLES)
                .zip(depth.chunks_mut(rows_per_band * w * SAMPLES))
                .zip(argb.chunks_mut(rows_per_band * w))
                .enumerate()
                .map(|(i, ((c, d), out))| (i * rows_per_band, c, d, out))
                .collect();
            let queue = std::sync::Mutex::new(bands);
            let work = || loop {
                let Some((y0, c, d, out)) = queue.lock().unwrap_or_else(|e| e.into_inner()).pop() else { break };
                let rows = c.len() / (w * SAMPLES);
                // a band no triangle reaches is neither cleared nor drawn nor resolved (the figure is a small part of
                // a tall canvas; clearing and resolving every sample of the rest was most of the work)
                let touched = |tri: &&Tri| !(tri.max_y < y0 as f32 - 1.0 || tri.min_y > (y0 + rows) as f32 + 1.0);
                if !tris.iter().any(|tri| touched(&tri)) {
                    out.fill(cleared);
                    continue;
                }
                c.fill(fill);
                d.fill(raster::DEPTH_MAX);
                let mut t = Target { w, y0, rows, color: c, depth: d, near, z_scale, samples: spp };
                for tri in tris.iter().filter(touched) {
                    raster::draw(&mut t, tri, &materials[tri.material as usize], lighting);
                }
                // resolve
                let Target { color: c, .. } = t;
                for (px, pixel) in out.iter_mut().enumerate() {
                    let mut acc = [0u32; 4];
                    for s in 0..spp {
                        let sample = c[px * SAMPLES + s];
                        for k in 0..4 {
                            acc[k] += sample[k] as u32;
                        }
                    }
                    let v = acc.map(|a| (a + spp as u32 / 2) / spp as u32);
                    *pixel = v[3] << 24 | v[0] << 16 | v[1] << 8 | v[2];
                }
            };
            std::thread::scope(|s| {
                for _ in 1..threads {
                    s.spawn(work);
                }
                work();
            });
        }
        BUFFERS.with(|b| *b.borrow_mut() = (color, depth));
        Frame { w, h, argb }
    }
}

impl Scene3D {
    pub fn new() -> Scene3D {
        Scene3D::default()
    }

    fn make(&mut self, kind: Kind) -> N3 {
        let node = Node {
            kind,
            parent: None,
            children: Vec::new(),
            translate: [0.0; 3],
            scale: [1.0; 3],
            rotate: 0.0,
            rotation_axis: [0.0, 0.0, 1.0],
            transforms: Vec::new(),
            visible: true,
            light_on: true,
        };
        match self.free_nodes.pop() {
            Some(i) => {
                self.nodes[i as usize] = node;
                N3(i)
            }
            None => {
                self.nodes.push(node);
                N3(self.nodes.len() as u32 - 1)
            }
        }
    }

    /// Takes a mesh view out for good and gives back its mesh and material (things that come and go: particles,
    /// bodywear). Only for views whose mesh and material nobody else uses.
    pub fn free_view(&mut self, n: N3) {
        if let Some(parent) = self.nodes[n.0 as usize].parent {
            self.remove_child(parent, n);
        }
        if let Kind::MeshView { mesh, material, .. } = self.nodes[n.0 as usize].kind {
            self.free_mesh(mesh);
            self.free_material(material);
        }
        self.nodes[n.0 as usize].kind = Kind::Group;
        self.nodes[n.0 as usize].transforms.clear();
        self.free_nodes.push(n.0);
    }

    /// Takes a node out for good, leaving its mesh and material alone.
    pub fn free_node(&mut self, n: N3) {
        if let Some(parent) = self.nodes[n.0 as usize].parent {
            self.remove_child(parent, n);
        }
        self.nodes[n.0 as usize].kind = Kind::Group;
        self.nodes[n.0 as usize].transforms.clear();
        self.free_nodes.push(n.0);
    }

    pub fn free_mesh(&mut self, id: MeshId) {
        if !self.free_meshes.contains(&id.0) {
            self.meshes[id.0 as usize] = Mesh::default();
            self.frames.borrow_mut()[id.0 as usize] = None;
            self.free_meshes.push(id.0);
        }
    }

    pub fn free_material(&mut self, id: MaterialId) {
        if !self.free_materials.contains(&id.0) {
            self.materials[id.0 as usize] = Arc::default();
            self.free_materials.push(id.0);
        }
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
    pub fn camera_fov(&self, cam: N3) -> f64 {
        match self.nodes[cam.0 as usize].kind {
            Kind::Camera { fov, .. } => fov,
            _ => 30.0,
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
    /// A transform not on any node yet (see `share_transforms`)
    pub fn new_transform(&mut self, t: Transform) -> TransformId {
        self.transforms.push(t);
        TransformId(self.transforms.len() as u32 - 1)
    }
    /// A free transform to add to several nodes or set later
    pub fn transform_mut(&mut self, t: TransformId) -> &mut Transform {
        &mut self.transforms[t.0 as usize]
    }
    pub fn set_transform(&mut self, t: TransformId, v: Transform) {
        self.transforms[t.0 as usize] = v;
    }
    /// Adds transforms that other nodes already have: setting one moves all of them.
    pub fn share_transforms(&mut self, n: N3, transforms: &[TransformId]) {
        self.nodes[n.0 as usize].transforms.extend_from_slice(transforms);
    }
    pub fn clear_transforms(&mut self, n: N3) {
        self.nodes[n.0 as usize].transforms.clear();
    }

    // ---- data ----
    pub fn add_mesh(&mut self, m: Mesh) -> MeshId {
        if let Some(i) = self.free_meshes.pop() {
            self.meshes[i as usize] = m;
            return MeshId(i);
        }
        self.meshes.push(m);
        self.frames.borrow_mut().push(None);
        MeshId(self.meshes.len() as u32 - 1)
    }
    pub fn mesh_mut(&mut self, id: MeshId) -> &mut Mesh {
        self.frames.borrow_mut()[id.0 as usize] = None;
        &mut self.meshes[id.0 as usize]
    }
    pub fn mesh(&self, id: MeshId) -> &Mesh {
        &self.meshes[id.0 as usize]
    }
    pub fn add_material(&mut self, m: Material) -> MaterialId {
        if let Some(i) = self.free_materials.pop() {
            self.materials[i as usize] = Arc::new(m);
            return MaterialId(i);
        }
        self.materials.push(Arc::new(m));
        MaterialId(self.materials.len() as u32 - 1)
    }
    pub fn material(&self, id: MaterialId) -> &Material {
        &self.materials[id.0 as usize]
    }
    pub fn material_mut(&mut self, id: MaterialId) -> &mut Material {
        // a frame being drawn keeps the old one
        Arc::make_mut(&mut self.materials[id.0 as usize])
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

    /// How far everything drawn under `root` reaches, in `root`'s own space (its own transform left out): the largest
    /// distance from the vertical axis through the origin (what a turning figure sweeps), and the lowest / highest
    /// point (y grows downwards). Corners of each mesh's box, so a little generous. `None` for nothing visible.
    pub fn reach(&self, root: N3) -> Option<Reach> {
        fn walk(s: &Scene3D, n: N3, m: Aff, out: &mut Option<Reach>) {
            let node = &s.nodes[n.0 as usize];
            if !node.visible {
                return;
            }
            match &node.kind {
                Kind::MeshView { mesh, .. } => {
                    if let Some((lo, hi)) = s.meshes[mesh.0 as usize].bounds() {
                        for i in 0..8 {
                            let p = m.apply([if i & 1 == 0 { lo[0] } else { hi[0] }, if i & 2 == 0 { lo[1] } else { hi[1] }, if i & 4 == 0 { lo[2] } else { hi[2] }]);
                            let r = (p[0] * p[0] + p[2] * p[2]).sqrt();
                            let e = out.get_or_insert(Reach { radius: 0.0, top: f64::MAX, bottom: f64::MIN });
                            e.radius = e.radius.max(r);
                            e.top = e.top.min(p[1]);
                            e.bottom = e.bottom.max(p[1]);
                        }
                    }
                }
                Kind::Group => {
                    for &c in &node.children {
                        walk(s, c, m.mul(&s.local_matrix(c)), out);
                    }
                }
                _ => {}
            }
        }
        let mut out = None;
        walk(self, root, Aff::IDENTITY, &mut out);
        out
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

    fn corner_frames(&self, id: MeshId) -> Arc<Vec<Option<[[f32; 3]; 3]>>> {
        let mut cache = self.frames.borrow_mut();
        if let Some(n) = &cache[id.0 as usize] {
            return n.clone();
        }
        let n = Arc::new(self.meshes[id.0 as usize].corner_frames());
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
        self.prepare(root, p).raster()
    }

    /// Everything of a frame that needs the scene (transform, light, clip, cull), ready to be drawn on any thread.
    pub fn prepare(&self, root: N3, p: &RenderParams) -> Job {
        let w = ((p.width * p.scale).round() as usize).max(1);
        let h = ((p.height * p.scale).round() as usize).max(1);
        let Kind::Camera { fov, near, far } = self.nodes[p.camera.0 as usize].kind else {
            return Job { w, h, ..Job::default() };
        };
        let cam_world = self.world(p.camera);
        let to_view = cam_world.inverse();
        let eye = cam_world.apply([0.0; 3]);
        let focal = (h as f64 / 2.0) / (fov.to_radians() / 2.0).tan();

        // lights and drawables
        let mut ambient = [0.0; 3];
        let mut lights = Vec::new();
        let mut draws: Vec<(N3, Aff)> = Vec::new();
        self.collect(root, &self.parent_world(root), &mut ambient, &mut lights, &mut draws);
        lights.truncate(3);
        let lighting = Lighting { ambient: [ambient[0].min(1.0), ambient[1].min(1.0), ambient[2].min(1.0)], lights };

        let mut tris: Vec<Tri> = Vec::new();
        let mut materials: Vec<Arc<Material>> = Vec::new();
        for (n, world) in &draws {
            let Kind::MeshView { mesh, material, cull } = &self.nodes[n.0 as usize].kind else { continue };
            let m = &self.meshes[mesh.0 as usize];
            let frames = self.corner_frames(*mesh);
            let slot = materials.len() as u32;
            materials.push(self.materials[material.0 as usize].clone());
            let to_view_m = to_view.mul(world);
            for f in 0..m.face_count() {
                if frames[f * 3].is_none() {
                    continue;
                }
                let mut c = [Corner::default(); 3];
                let mut view = [[0.0; 3]; 3];
                for k in 0..3 {
                    let pi = m.faces[f * 6 + k * 2] as usize;
                    let ti = m.faces[f * 6 + k * 2 + 1] as usize;
                    let local = m.point(pi);
                    let pos = world.apply(local);
                    view[k] = to_view_m.apply(local);
                    // `main.vert`: eye and light vectors in the corner's tangent space (world rows, not normalised)
                    let frame = frames[f * 3 + k].unwrap_or_default().map(|v| world.apply_dir([v[0] as f64, v[1] as f64, v[2] as f64]));
                    let local_of = |g: V3| [math::dot(g, frame[0]), math::dot(g, frame[1]), math::dot(g, frame[2])];
                    c[k].eye = local_of(math::sub(eye, pos));
                    for (i, light) in lighting.lights.iter().enumerate() {
                        c[k].light[i] = local_of(math::sub(light.pos, pos));
                    }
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
                        let min_y = v.iter().fold(f64::MAX, |m, c| m.min(c.sy)) as f32;
                        let max_y = v.iter().fold(f64::MIN, |m, c| m.max(c.sy)) as f32;
                        tris.push(Tri { v, material: slot, min_y, max_y });
                    }
                }
            }
        }

        let fill = [p.fill.r * p.fill.a, p.fill.g * p.fill.a, p.fill.b * p.fill.a, p.fill.a].map(|v| (v * 255.0 + 0.5) as u8);
        let samples = if p.antialiasing { SAMPLES } else { 1 };
        Job { w, h, fill, samples, near, z_scale: far / (far - near), tris, materials, lighting }
    }

    /// Every visible triangle under `root` in world space (y down, as built): its material, corners and texture
    /// coordinates. For drawing a figure inside another renderer (the 3D place behind Home).
    pub(crate) fn triangles(&self, root: N3, mut each: impl FnMut(&Arc<Material>, [V3; 3], [[f32; 2]; 3])) {
        let mut ambient = [0.0; 3];
        let mut lights = Vec::new();
        let mut draws: Vec<(N3, Aff)> = Vec::new();
        self.collect(root, &self.parent_world(root), &mut ambient, &mut lights, &mut draws);
        for (n, world) in &draws {
            let Kind::MeshView { mesh, material, .. } = &self.nodes[n.0 as usize].kind else { continue };
            let m = &self.meshes[mesh.0 as usize];
            let material = &self.materials[material.0 as usize];
            for f in 0..m.face_count() {
                let mut pos = [[0.0; 3]; 3];
                let mut uv = [[0.0; 2]; 3];
                for k in 0..3 {
                    pos[k] = world.apply(m.point(m.faces[f * 6 + k * 2] as usize));
                    let ti = m.faces[f * 6 + k * 2 + 1] as usize;
                    if m.tex_coords.len() >= (ti + 1) * 2 {
                        uv[k] = [m.tex_coords[ti * 2], m.tex_coords[ti * 2 + 1]];
                    }
                }
                each(material, pos, uv);
            }
        }
    }

    fn parent_world(&self, n: N3) -> Aff {
        match self.nodes[n.0 as usize].parent {
            Some(p) => self.world(p),
            None => Aff::IDENTITY,
        }
    }

    fn collect(&self, n: N3, parent: &Aff, ambient: &mut [f64; 3], lights: &mut Vec<ShaderLight>, draws: &mut Vec<(N3, Aff)>) {
        let node = &self.nodes[n.0 as usize];
        if !node.visible {
            return;
        }
        let world = parent.mul(&self.local_matrix(n));
        match &node.kind {
            Kind::Ambient(c) if node.light_on => {
                ambient[0] += c.r;
                ambient[1] += c.g;
                ambient[2] += c.b;
            }
            Kind::Point { color, attenuation, range } if node.light_on => {
                lights.push(ShaderLight { pos: world.apply([0.0; 3]), color: [color.r, color.g, color.b], attn: *attenuation, range: *range });
            }
            Kind::MeshView { .. } => draws.push((n, world)),
            _ => {}
        }
        for &c in &node.children {
            self.collect(c, &world, ambient, lights, draws);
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
                c.eye[k] = mix(ca.eye[k], cb.eye[k]);
                for i in 0..3 {
                    c.light[i][k] = mix(ca.light[i][k], cb.light[i][k]);
                }
            }
            for k in 0..2 {
                c.uv[k] = mix(ca.uv[k], cb.uv[k]);
            }
            out.push((v, c));
        }
    }
    out
}
