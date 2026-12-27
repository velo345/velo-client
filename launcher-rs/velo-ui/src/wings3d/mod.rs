//! Port of `ui/Wings3D`: 3D wings on the launcher's player model, animated the way the game does it - a slow
//! open-and-close wingbeat, the outer part trailing the inner; arms that move one by one, glows, shine, particles,
//! gears and living blades. [`rigs`] is the mod's `WingRigs`.

pub mod rigs;

use std::cell::RefCell;
use std::collections::HashMap;
use std::rc::Rc;
use std::sync::{Arc, Mutex, OnceLock};

use velo_core::data::wings::{self as catalog, Settings, WingType};
use velo_core::env::EnvRef;

use crate::color::Rgba;
use crate::image::Image;
use crate::scene3d::view::{while_shown, SubScene};
use crate::scene3d::{Aff, CullFace, Material, MaterialId, Mesh, MeshId, Scene3D, Texture, Transform, TransformId, N3};
use crate::ui::Ui;
use rigs::{round, Arms, Effect, Glow, Particles};

/// What the preview player is doing, like the game's showcase modes.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Motion {
    Idle,
    Walk,
    Fly,
    Glide,
    Sneak,
    Swim,
}

pub struct Half {
    pub side: i32,
    pub geometry: Vec<f32>,
    pub uv: Vec<f32>,
    pub weight: Vec<f32>,
    pub triangles: Vec<i32>,
}

/// A pair's mesh and texture.
pub struct Model {
    pub halves: Vec<Half>,
    texture: Arc<Texture>,
    pixels: Vec<u32>,
    texture_size: (usize, usize),
    /// An animated texture (the pixel wings): per frame what is lit and what glows on top.
    frames: Option<Frames>,
}

struct Frames {
    millis: u32,
    pictures: Vec<(Arc<Texture>, Arc<Texture>)>,
}

/// The "VFR1" part at the end of a `.vmesh`: frame count, milliseconds per frame, the frames below each other as a PNG.
fn read_frames(bytes: &[u8]) -> Option<(usize, u32, &[u8])> {
    let at = bytes.windows(4).rposition(|w| w == b"VFR1")?;
    let mut r = Reader(&bytes[at + 4..]);
    let (count, millis, length) = (r.int()?, r.int()?, r.int()?);
    let sound = (2..=64).contains(&count) && (20..=5000).contains(&millis) && length > 8 && length as usize == r.0.len();
    sound.then_some((count as usize, millis as u32, r.0))
}

/// Cuts the strip apart. A frame's upper half is the picture, its lower half what glows over it (alpha: how much). Returns
/// the pictures with the first frame's pixels and size; they only hold the upper half, so the coordinates' v doubles.
#[allow(clippy::type_complexity)]
fn cut_frames(strip: &Image, count: usize, millis: u32) -> Option<(Frames, Vec<u32>, (usize, usize))> {
    const ZOOM: usize = 4; // the 3D view filters smoothly: enlarged first, the pixels keep their hard edges
    let (w, all) = (strip.width() as usize, strip.height() as usize);
    if w == 0 || w > 512 || all > 16_384 || all % (count * 2) != 0 || all == 0 {
        return None;
    }
    let h = all / count / 2;
    let px = strip.argb_pixels();
    let (zw, zh) = (w * ZOOM, h * ZOOM);
    let mut first = Vec::new();
    let mut pictures = Vec::with_capacity(count);
    for f in 0..count {
        let (mut lit, mut glows) = (vec![0u32; zw * zh], vec![0u32; zw * zh]);
        for y in 0..zh {
            for x in 0..zw {
                let at = |row: usize| px[(f * h * 2 + row) * w + x / ZOOM];
                let (body, glow) = (at(y / ZOOM), at(h + y / ZOOM));
                let k = glow >> 24;
                let dim = |shift: u32| ((body >> shift & 255) * (255 - k) / 255) << shift;
                lit[y * zw + x] = body & 0xFF00_0000 | dim(16) | dim(8) | dim(0);
                glows[y * zw + x] = glow;
            }
        }
        pictures.push((Texture::from_argb(zw, zh, &lit), Texture::from_argb(zw, zh, &glows)));
        if f == 0 {
            first = lit;
        }
    }
    Some((Frames { millis, pictures }, first, (zw, zh)))
}

/// A living pair's files: per half per vertex along / row, per triangle crown or not; its two textures.
struct LivingData {
    along: Vec<Vec<f32>>,
    row: Vec<Vec<f32>>,
    crown: Vec<Vec<bool>>,
    energy: Arc<Texture>,
    crown2: Arc<Texture>,
}

const WRITHE_AMOUNT: f32 = 0.45;
const ATTACH_Y: f32 = 0.30;
const ATTACH_Z: f32 = 0.17;
const SHOULDER_X: f32 = 0.05;
const GLOW_W: usize = 256;
const GLOW_H: usize = 16;
const SHINE_STRIP: usize = 256;
/// Where along a half (0 shoulder, 1 tip) its rigid pose takes the flex.
const BEND_AT: f32 = 0.65;

fn lock<T>(m: &Mutex<T>) -> std::sync::MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

/// Big-endian reader of the launcher's binary files (`DataInputStream`).
struct Reader<'a>(&'a [u8]);

impl Reader<'_> {
    fn take<const N: usize>(&mut self) -> Option<[u8; N]> {
        let (head, rest) = self.0.split_first_chunk::<N>()?;
        let out = *head;
        self.0 = rest;
        Some(out)
    }
    fn int(&mut self) -> Option<i32> {
        self.take().map(i32::from_be_bytes)
    }
    fn float(&mut self) -> Option<f32> {
        self.take().map(f32::from_be_bytes)
    }
    /// A count that the file can still hold.
    fn count(&mut self, bytes_each: usize) -> Option<usize> {
        let n = usize::try_from(self.int()?).ok()?;
        (n.checked_mul(bytes_each)? <= self.0.len()).then_some(n)
    }
}

/// A `.vmesh` file: halves moved to their hinge and scaled into the viewer's space.
pub fn parse_vmesh(bytes: &[u8], scale: f32) -> Option<Vec<Half>> {
    let mut r = Reader(bytes);
    r.take::<4>()?;
    r.int()?;
    let count = r.count(20)?;
    let mut halves = Vec::with_capacity(count);
    for _ in 0..count {
        let hx = r.float()?;
        let hy = r.float()?;
        let hz = r.float()?;
        let span = r.float()?.max(1e-3);
        let n = r.count(32)?;
        let mut g = vec![0.0f32; n * 3];
        let mut uv = vec![0.0f32; n * 2];
        let mut w = vec![0.0f32; n];
        let mut side_sum = 0.0f32;
        for v in 0..n {
            let px = r.float()? - hx;
            let py = r.float()? - hy;
            let pz = r.float()? - hz;
            r.float()?;
            r.float()?;
            r.float()?;
            g[v * 3] = px * scale;
            g[v * 3 + 1] = -py * scale;
            g[v * 3 + 2] = -pz * scale;
            uv[v * 2] = r.float()?;
            uv[v * 2 + 1] = r.float()?;
            w[v] = (px.abs() / span).min(1.0);
            side_sum += px;
        }
        let m = r.count(4)?;
        let mut triangles = Vec::with_capacity(m);
        for _ in 0..m {
            let i = r.int()?;
            if i < 0 || i as usize >= n {
                return None;
            }
            triangles.push(i);
        }
        halves.push(Half { side: if side_sum < 0.0 { -1 } else { 1 }, geometry: g, uv, weight: w, triangles });
    }
    Some(halves)
}

fn texture_of(image: &Image) -> (Arc<Texture>, Vec<u32>, (usize, usize)) {
    let (w, h) = (image.width() as usize, image.height() as usize);
    let pixels = image.argb_pixels();
    (Texture::from_argb(w, h, &pixels), pixels, (w, h))
}

/// Drops the models, living files and arms nobody shows any more (the quiet trim, idle mode); what a viewer holds stays.
pub fn trim_caches() {
    lock(models()).clear();
    lock(livings()).clear();
    lock(arms_cache()).clear();
}

type ModelCache = Mutex<HashMap<(std::path::PathBuf, String), Arc<Model>>>;
fn models() -> &'static ModelCache {
    static MODELS: OnceLock<ModelCache> = OnceLock::new();
    MODELS.get_or_init(Default::default)
}
type LivingCache = Mutex<HashMap<(std::path::PathBuf, String), Option<Arc<LivingData>>>>;
fn livings() -> &'static LivingCache {
    static LIVING: OnceLock<LivingCache> = OnceLock::new();
    LIVING.get_or_init(Default::default)
}
type ArmsCache = Mutex<HashMap<String, Arc<Vec<Option<Arc<Arms>>>>>>;
fn arms_cache() -> &'static ArmsCache {
    static ARMS: OnceLock<ArmsCache> = OnceLock::new();
    ARMS.get_or_init(Default::default)
}

fn load(env: &EnvRef, id: &str) -> Option<Arc<Model>> {
    let key = (env.root.clone(), id.to_string());
    let cache = models();
    if let Some(m) = lock(cache).get(&key) {
        return Some(m.clone());
    }
    let kind = catalog::by_id(env, id)?;
    let raw = catalog::open(env, &format!("{id}.vmesh"))?;
    let png = catalog::open(env, &format!("textures/{id}.png"))?;
    let mut halves = parse_vmesh(&raw, kind.scale)?;
    let animated = read_frames(&raw).and_then(|(count, millis, strip)| cut_frames(&Image::from_bytes(strip)?, count, millis));
    let model = if let Some((frames, pixels, texture_size)) = animated {
        for half in &mut halves {
            half.uv.iter_mut().skip(1).step_by(2).for_each(|v| *v *= 2.0);
        }
        Model { halves, texture: frames.pictures[0].0.clone(), pixels, texture_size, frames: Some(frames) }
    } else {
        let (texture, pixels, texture_size) = texture_of(&Image::from_bytes(&png)?);
        Model { halves, texture, pixels, texture_size, frames: None }
    };
    let model = Arc::new(model);
    let mut held = lock(cache);
    // a wing model is tens of MB (mesh, texture, mips): the two last used stay, the pages that used the others are gone
    if held.len() >= 2 {
        held.clear();
    }
    held.insert(key, model.clone());
    Some(model)
}

/// Loads what showing pair `id` will need (model, texture, living files or arms) into the caches, so the viewer that shows it is
/// built from memory: for a background thread. See [`prewarm_later`].
pub fn prewarm(env: &EnvRef, id: &str) {
    let Some(kind) = catalog::by_id(env, id) else { return };
    let Some(model) = load(env, id) else { return };
    let light = velo_core::store::load_settings(&velo_core::paths::Layout::new(env.root.clone())).performance_mode;
    if light {
        return;
    }
    let effect = rigs::effect(id);
    let motion = if kind.style == "tentacle" { Some(rigs::Motion::Writhe) } else { effect.as_ref().map(|e| e.motion) };
    match motion {
        Some(motion) => {
            arms_of(id, &model, motion);
        }
        None if effect.as_ref().and_then(|e| e.glow.as_ref()).is_none() => {
            living(env, id, &model);
        }
        None => {}
    }
}

/// [`prewarm`] on a thread of its own, for the pair the mouse is over now: only the latest one asked for is done (the mouse passes
/// over many cells; the viewer is built for the one it stops on).
pub fn prewarm_later(env: &EnvRef, id: &str) {
    type Slot = (Mutex<Option<(EnvRef, String)>>, std::sync::Condvar);
    static SLOT: OnceLock<Arc<Slot>> = OnceLock::new();
    let slot = SLOT
        .get_or_init(|| {
            let slot: Arc<Slot> = Arc::new((Mutex::new(None), std::sync::Condvar::new()));
            let worker = slot.clone();
            let _ = std::thread::Builder::new().name("velo-prewarm".into()).spawn(move || loop {
                let next = {
                    let mut held = lock(&worker.0);
                    while held.is_none() {
                        held = worker.1.wait(held).unwrap_or_else(|e| e.into_inner());
                    }
                    held.take()
                };
                if let Some((env, id)) = next {
                    prewarm(&env, &id);
                }
            });
            slot
        })
        .clone();
    *lock(&slot.0) = Some((env.clone(), id.to_string()));
    slot.1.notify_one();
}

/// The living files of pair `id` for `model`, or `None` when it has none or they don't fit.
fn living(env: &EnvRef, id: &str, model: &Model) -> Option<Arc<LivingData>> {
    let key = (env.resources.clone(), id.to_string());
    let cache = livings();
    if let Some(found) = lock(cache).get(&key) {
        return found.clone();
    }
    let read = || -> Option<Arc<LivingData>> {
        let dir = env.resources.join("wings/textures/living");
        let bin = std::fs::read(dir.join(format!("{id}_living.bin"))).ok()?;
        let energy = Image::from_path(&dir.join(format!("{id}_energy.png")))?;
        let crown = Image::from_path(&dir.join(format!("{id}_crown.png")))?;
        let mut r = Reader(&bin);
        if r.int()? != 0x564C_5735 || r.int()? as usize != model.halves.len() {
            return None; // not "VLW5"
        }
        let (mut along, mut row, mut crown_triangles) = (Vec::new(), Vec::new(), Vec::new());
        for half in &model.halves {
            let vertices = r.count(12)?;
            let triangles = r.count(1)?;
            if vertices != half.geometry.len() / 3 || triangles * 3 != half.triangles.len() {
                return None;
            }
            along.push((0..vertices).map(|_| r.float()).collect::<Option<Vec<_>>>()?);
            row.push((0..vertices).map(|_| r.float()).collect::<Option<Vec<_>>>()?);
            r.0 = r.0.get(vertices * 4..)?; // the glint coordinate: the launcher's crown shines through its material
            crown_triangles.push((0..triangles).map(|_| r.take::<1>().map(|b| b[0] != 0)).collect::<Option<Vec<_>>>()?);
        }
        Some(Arc::new(LivingData { along, row, crown: crown_triangles, energy: texture_of(&energy).0, crown2: texture_of(&crown).0 }))
    };
    let found = read();
    let mut held = lock(cache);
    if held.len() >= 3 {
        held.clear();
    }
    held.insert(key, found.clone());
    found
}

/// The arms of each half of pair `id`, found once.
fn arms_of(id: &str, model: &Model, motion: rigs::Motion) -> Arc<Vec<Option<Arc<Arms>>>> {
    let cache = arms_cache();
    if let Some(a) = lock(cache).get(id) {
        return a.clone();
    }
    let found = Arc::new(model.halves.iter().map(|h| rigs::arms(&h.geometry, 3, &h.triangles, motion).map(Arc::new)).collect());
    let mut held = lock(cache);
    if held.len() >= 4 {
        held.clear();
    }
    held.insert(id.to_string(), Arc::clone(&found));
    found
}

/// The aura atlas, decoded once.
pub(crate) fn atlas(env: &EnvRef) -> Arc<(usize, Vec<u32>)> {
    static ATLAS: OnceLock<Mutex<HashMap<std::path::PathBuf, Arc<(usize, Vec<u32>)>>>> = OnceLock::new();
    let cache = ATLAS.get_or_init(Default::default);
    let mut cache = lock(cache);
    cache
        .entry(env.resources.clone())
        .or_insert_with(|| {
            Arc::new(Image::from_path(&env.resources.join("aura/atlas.png")).map(|i| (i.width() as usize, i.argb_pixels())).unwrap_or_default())
        })
        .clone()
}

/// An aura atlas cell tinted `color`, full bright (64 px).
fn sprite(env: &EnvRef, cell: i32, color: i32) -> Arc<Texture> {
    let atlas = atlas(env);
    let (width, src) = (atlas.0, &atlas.1);
    let mut px = vec![0u32; 64 * 64];
    if !src.is_empty() {
        let cell_size = width / 8;
        let x0 = (cell as usize % 8) * cell_size;
        let y0 = (cell as usize / 8) * cell_size;
        let color = color as u32;
        for y in 0..64 {
            for x in 0..64 {
                let a = src.get((y0 + y * cell_size / 64) * width + x0 + x * cell_size / 64).map_or(0, |p| p >> 24);
                let r = ((color >> 16) & 0xFF) * a / 255;
                let g = ((color >> 8) & 0xFF) * a / 255;
                let b = (color & 0xFF) * a / 255;
                px[y * 64 + x] = a << 24 | r << 16 | g << 8 | b;
            }
        }
    }
    Texture::from_argb(64, 64, &px)
}

/// Warms everything a pair needs (atlas, model); call off the UI thread.
pub fn warm(env: &EnvRef, id: Option<&str>) {
    atlas(env);
    if let Some(id) = id {
        load(env, id);
    }
}

fn mesh(points: Vec<f32>, uv: Vec<f32>, triangles: &[i32]) -> Mesh {
    Mesh { points, tex_coords: uv, faces: triangles.iter().flat_map(|&t| [t, t]).collect(), smoothing: Vec::new() }
}

/// A mesh of just the triangles (by first index) `pick`, with its own copy of the points they use.
fn piece(points: &[f32], uv: &[f32], all: &[i32], pick: &[usize]) -> Mesh {
    piece_mapped(points, uv, all, pick).0
}

/// [`piece`], and for each of its points the vertex of the half it was copied from.
fn piece_mapped(points: &[f32], uv: &[f32], all: &[i32], pick: &[usize]) -> (Mesh, Vec<usize>) {
    let mut remap: HashMap<i32, i32> = HashMap::new();
    let mut order = Vec::new();
    let mut local = Vec::with_capacity(pick.len() * 3);
    for &tri in pick {
        for c in 0..3 {
            let v = all[tri + c];
            local.push(*remap.entry(v).or_insert_with(|| {
                order.push(v as usize);
                order.len() as i32 - 1
            }));
        }
    }
    let mut p = Vec::with_capacity(order.len() * 3);
    let mut t = Vec::with_capacity(order.len() * 2);
    for &v in &order {
        p.extend_from_slice(&points[v * 3..v * 3 + 3]);
        t.extend_from_slice(&uv[v * 2..v * 2 + 2]);
    }
    (mesh(p, t, &local), order)
}

/// The points a hair outside the wing, so an overlay doesn't fight it for depth.
fn lifted(points: &[f32]) -> Vec<f32> {
    points.iter().map(|p| p * 1.004).collect()
}

fn length(points: &[f32], v: usize) -> f32 {
    ((points[v * 3] * points[v * 3] + points[v * 3 + 1] * points[v * 3 + 1] + points[v * 3 + 2] * points[v * 3 + 2]) as f64).sqrt() as f32
}

/// Per half, each vertex's glow overlay coordinates: u = its glow key, v = how much it glows.
fn glow_coordinates(m: &Model, glow: &Glow) -> Vec<Vec<f32>> {
    let (tw, th) = m.texture_size;
    m.halves
        .iter()
        .map(|half| {
            let n = half.geometry.len() / 3;
            let mut far = 1e-4f32;
            for v in 0..n {
                far = far.max(length(&half.geometry, v));
            }
            let mut uv = vec![0.0f32; n * 2];
            for v in 0..n {
                let x = ((half.uv[v * 2] * tw as f32) as i64).clamp(0, tw as i64 - 1) as usize;
                let y = ((half.uv[v * 2 + 1] * th as f32) as i64).clamp(0, th as i64 - 1) as usize;
                let argb = m.pixels.get(y * tw + x).copied().unwrap_or(0);
                let mask = rigs::mask(glow, argb);
                let key = rigs::glow_key(glow.pattern, half.geometry[v * 3], half.geometry[v * 3 + 1], half.geometry[v * 3 + 2], half.side, length(&half.geometry, v) / far);
                uv[v * 2] = (key * (GLOW_W - 1) as f32 + 0.5) / GLOW_W as f32;
                uv[v * 2 + 1] = (mask * (GLOW_H - 1) as f32 + 0.5) / GLOW_H as f32;
            }
            uv
        })
        .collect()
}

/// The vertices a half's particles start from (same picking as the game's WingModel).
fn sources(effect: &Effect, half: &Half, glow_uv: Option<&Vec<f32>>) -> Vec<usize> {
    let n = half.geometry.len() / 3;
    let mut far = 1e-4f32;
    for v in 0..n {
        far = far.max(length(&half.geometry, v));
    }
    let picked: Vec<usize> = (0..n)
        .filter(|&v| match effect.source {
            rigs::Source::Glow => glow_uv.is_some_and(|g| (g[v * 2 + 1] * GLOW_H as f32 - 0.5) / (GLOW_H - 1) as f32 > 0.5),
            rigs::Source::Tips => length(&half.geometry, v) / far > 0.6,
            rigs::Source::Any => true,
        })
        .collect();
    if picked.len() < 8 {
        (0..n).collect()
    } else {
        picked
    }
}

/// One half of a living pair: its blade mesh gets texture coordinates per corner, moved every frame.
struct LivingHalf {
    blades: MeshId,
    corners: Vec<usize>,
    half: usize,
}

struct Particle {
    kind: Particles,
    index: i32,
    half: usize,
    transform: TransformId,
}

struct Gear {
    transform: TransformId,
    centre: [f32; 2],
    ratio: f32,
    side: f32,
}

/// Everything of the pair that is on.
struct Pair {
    kind: WingType,
    model: Arc<Model>,
    /// One transform per half; the meshes themselves never change.
    transforms: Vec<TransformId>,
    arms: Option<Arc<Vec<Option<Arc<Arms>>>>>,
    bones: Vec<Vec<Option<TransformId>>>,
    bone_pose: Vec<Vec<f32>>,
    glow: Option<Glow>,
    glow_material: Option<MaterialId>,
    material: MaterialId,
    recolorable: bool,
    living: Option<(Arc<LivingData>, Vec<LivingHalf>)>,
    particles: Vec<Particle>,
    sources: Vec<Vec<usize>>,
    shine: Option<(MaterialId, i32)>,
    gears: Vec<Gear>,
    /// The meshes whose points follow the wingbeat (the outer part trailing the inner, the feathers rippling).
    bent: Vec<Bent>,
    profile: Profile,
    ripple: bool,
    /// what to free when the pair goes
    views: Vec<N3>,
    meshes: Vec<MeshId>,
    materials: Vec<MaterialId>,
}

struct State {
    env: EnvRef,
    node: N3,
    pair: Option<Pair>,
    motion: Motion,
    settings: Settings,
    living_seconds: f64,
    writhe_clock: f64,
    fx_seconds: f64,
    shine_seconds: f64,
    gear_angle: f64,
    shown_tint: i32,
    phase: f64,
    sweep: f32,
    amplitude: f32,
    frequency: f32,
    lift: f32,
    last: Option<u64>,
}

/// A pair of wings on a player model. Cheap to clone (a handle).
#[derive(Clone)]
pub struct Wings3D {
    view: SubScene,
    state: Rc<RefCell<State>>,
}

/// Just a pair of wings, no player: seen from behind, beating in `motion`, framed to fill the node (the Store's and the
/// Locker's tiles show one while the mouse is on them). `None` if the pair can't be read. Renders at the node's size.
pub fn wings_view(ui: &mut Ui, env: &EnvRef, id: &str, motion: Motion) -> Option<(crate::node::NodeId, Wings3D)> {
    load(env, id)?;
    let mut scene = Scene3D::new();
    let model = scene.group();
    let turn = scene.group();
    scene.add_child(turn, model);
    scene.add_transform(turn, Transform::Rotate { angle: 180.0, pivot: [0.0; 3], axis: [0.0, 1.0, 0.0] });
    let camera = scene.camera(30.0, 0.1, 1000.0);
    let root = scene.group();
    scene.add_children(root, &[turn, camera]);
    crate::skin3d::model::viewer_lights(&mut scene, root);
    let view = crate::scene3d::view::sub_scene(ui, scene, root, camera);
    let wings = Wings3D::new(ui, env, &view, model);
    wings.motion(motion);
    wings.show(ui, Some(id));
    // the pair at rest, with room for the beat (it opens wider and higher than it rests)
    view.update(ui, |s| {
        let Some(r) = s.reach(turn) else { return };
        let middle = (r.top + r.bottom) / 2.0;
        let extent = (2.0 * r.radius).max(r.bottom - r.top) * 1.15;
        let distance = extent / 2.0 / (15f64).to_radians().tan();
        s.set_translate(camera, 0.0, middle, -distance);
    });
    Some((view.wrapper(), wings))
}

impl Wings3D {
    /// `new Wings3D(model)`: nothing is shown until [`Wings3D::show`]. Animates while the viewer is on screen.
    pub fn new(ui: &mut Ui, env: &EnvRef, view: &SubScene, parent: N3) -> Wings3D {
        let node = view.update(ui, |s| {
            let node = s.group();
            s.add_child(parent, node);
            node
        });
        let state = State {
            env: env.clone(),
            node,
            pair: None,
            motion: Motion::Idle,
            settings: Settings::default(),
            living_seconds: 0.0,
            writhe_clock: 0.0,
            fx_seconds: 0.0,
            shine_seconds: 0.0,
            gear_angle: 0.0,
            shown_tint: -2,
            phase: 0.0,
            sweep: 0.45,
            amplitude: 0.24,
            frequency: 0.28,
            lift: 0.05,
            last: None,
        };
        let me = Wings3D { view: view.clone(), state: Rc::new(RefCell::new(state)) };
        let wings = me.clone();
        crate::scene3d::view::while_shown_paced(ui, view.wrapper(), Some(view.pace()), move |ui, now| wings.step(ui, now));
        me
    }

    pub fn motion(&self, motion: Motion) {
        self.state.borrow_mut().motion = motion;
    }

    /// Shows them the way they're set to be worn (live while the sliders move).
    pub fn settings(&self, settings: Option<Settings>) {
        self.state.borrow_mut().settings = settings.unwrap_or_default();
    }

    /// Shows this pair (`None` hides the wings).
    pub fn show(&self, ui: &mut Ui, id: Option<&str>) {
        let env = self.state.borrow().env.clone();
        let next = id.and_then(|id| catalog::by_id(&env, id));
        let Some(next) = next else {
            let state = &self.state;
            self.view.update(ui, |s| clear(s, &mut state.borrow_mut()));
            return;
        };
        if self.state.borrow().pair.as_ref().is_some_and(|p| p.kind.id == next.id) {
            return;
        }
        let Some(model) = load(&env, &next.id) else { return };
        let state = &self.state;
        self.view.update(ui, |s| {
            let mut st = state.borrow_mut();
            clear(s, &mut st);
            build(s, &mut st, next, model);
            // `step(System.nanoTime())`
            st.advance(s, 0.0);
        });
    }

    /// One frame at `now` (nanoseconds, the animation timer's clock).
    pub fn step(&self, ui: &mut Ui, now: u64) {
        let state = &self.state;
        {
            let mut st = state.borrow_mut();
            if st.pair.is_none() {
                st.last = Some(now);
                return;
            }
        }
        self.view.update(ui, |s| {
            let mut st = state.borrow_mut();
            let dt = st.last.map_or(0.0, |last| ((now as i64 - last as i64) as f32 / 1e9).clamp(0.0, 0.1));
            st.last = Some(now);
            st.advance(s, dt);
        });
    }
}

fn clear(s: &mut Scene3D, st: &mut State) {
    let Some(pair) = st.pair.take() else { return };
    s.clear_children(st.node);
    for v in pair.views {
        s.free_node(v);
    }
    for m in pair.meshes {
        s.free_mesh(m);
    }
    for m in pair.materials {
        s.free_material(m);
    }
}

fn build(s: &mut Scene3D, st: &mut State, next: WingType, m: Arc<Model>) {
    let env = st.env.clone();
    let id = next.id.clone();
    // Performance mode: just the wingbeat.
    let light = velo_core::store::load_settings(&velo_core::paths::Layout::new(env.root.clone())).performance_mode;
    let effect = if light { None } else { rigs::effect(&id) };
    let arm_motion = if light {
        None
    } else if next.style == "tentacle" {
        Some(rigs::Motion::Writhe)
    } else {
        effect.as_ref().map(|e| e.motion)
    };
    let glow = effect.as_ref().and_then(|e| e.glow);
    // Per half, the glow overlay's texture coordinates.
    let glow_uv = glow.as_ref().map(|g| glow_coordinates(&m, g));
    let arms = arm_motion.map(|motion| arms_of(&id, &m, motion));

    let mut views: Vec<N3> = Vec::new();
    let mut meshes: Vec<MeshId> = Vec::new();
    let mut materials: Vec<MaterialId> = Vec::new();
    let mut add_material = |s: &mut Scene3D, material: Material| {
        let id = s.add_material(material);
        materials.push(id);
        id
    };
    // `new MeshView(mesh)`: no culling, its transforms in order
    let view = |s: &mut Scene3D, mesh: MeshId, material: MaterialId, transforms: &[TransformId]| {
        let v = s.mesh_view(mesh, material);
        s.set_cull_face(v, CullFace::None);
        s.share_transforms(v, transforms);
        v
    };
    let mut add_mesh = |s: &mut Scene3D, mesh: Mesh| {
        let id = s.add_mesh(mesh);
        meshes.push(id);
        id
    };
    let rgb = |c: i32| Rgba::rgb((c >> 16) as u8, (c >> 8) as u8, c as u8);

    let mut body = Material { diffuse_map: Some(m.texture.clone()), specular_color: Some(Rgba::rgb(40, 40, 40)), ..Default::default() };
    if let Some(shine) = rigs::shine(&id) {
        // Polished metal: a bright, tight highlight that slides over the feathers as they turn.
        body.specular_color = Some(rgb(shine.color));
        body.specular_power = 22.0;
    }
    if let Some(frames) = &m.frames {
        body.specular_color = None; // pixel art: flat
        body.self_illum_map = Some(frames.pictures[0].1.clone());
    }
    let material = add_material(s, body);
    let rig = rigs::rig(&id);
    let shine = if light { None } else { rigs::shine(&id) };
    // strips redrawn every frame (filled by the first `advance`)
    let lit = Material::default;
    let shine = shine.map(|sh| (add_material(s, lit()), sh.color & 0xFF_FFFF));
    let glow_material = glow.map(|_| add_material(s, lit()));
    // Performance mode: the still texture.
    let living_data = if light || arms.is_some() || glow.is_some() { None } else { living(&env, &id, &m) };
    let living_materials = living_data.as_ref().map(|d| {
        let energy = add_material(s, Material { diffuse_map: Some(d.energy.clone()), specular_color: Some(Rgba::rgb(40, 40, 40)), ..Default::default() });
        let crown = add_material(
            s,
            Material { diffuse_map: Some(d.crown2.clone()), specular_color: Some(Rgba::rgb(170, 170, 180)), specular_power: 24.0, ..Default::default() },
        );
        (energy, crown)
    });
    let mut overlays: Vec<N3> = Vec::new();
    let mut transforms = Vec::new();
    let mut bones: Vec<Vec<Option<TransformId>>> = vec![Vec::new(); m.halves.len()];
    let mut living_halves = Vec::new();
    let mut gears = Vec::new();
    let mut bent: Vec<Bent> = Vec::new();
    for (i, h) in m.halves.iter().enumerate() {
        let half_transform = s.new_transform(Transform::Affine(Aff::IDENTITY));
        transforms.push(half_transform);
        let half_arms = arms.as_ref().and_then(|a| a[i].clone());
        if let Some(half_arms) = &half_arms {
            // One piece per bone (and the body), each moved by its bone's transform.
            let mut pieces: std::collections::BTreeMap<i32, Vec<usize>> = Default::default();
            for tri in (0..h.triangles.len()).step_by(3) {
                pieces.entry(rigs::bone(half_arms, h.triangles[tri] as usize)).or_default().push(tri);
            }
            bones[i] = vec![None; half_arms.arms * Arms::SEGMENTS];
            let up = glow_material.map(|_| lifted(&h.geometry));
            for (bone, tris) in pieces {
                let mut chain = vec![half_transform];
                if bone >= 0 {
                    let t = s.new_transform(Transform::Affine(Aff::IDENTITY));
                    bones[i][bone as usize] = Some(t);
                    chain.push(t);
                }
                let part = add_mesh(s, piece(&h.geometry, &h.uv, &h.triangles, &tris));
                views.push(view(s, part, material, &chain));
                if let (Some(g), Some(up), Some(uv)) = (glow_material, &up, &glow_uv) {
                    let over = add_mesh(s, piece(up, &uv[i], &h.triangles, &tris));
                    overlays.push(view(s, over, g, &chain));
                }
            }
        } else if let (Some(data), Some((energy, crown_material))) = (&living_data, living_materials) {
            // a living pair: the crown with its own texture, the blades with the energy texture moved every frame
            let (crown_tris, blade_tris): (Vec<usize>, Vec<usize>) = (0..data.crown[i].len()).partition(|&t| data.crown[i][t]);
            let crown_tris: Vec<usize> = crown_tris.iter().map(|t| t * 3).collect();
            let (crown_mesh, order) = piece_mapped(&h.geometry, &h.uv, &h.triangles, &crown_tris);
            let part = add_mesh(s, crown_mesh);
            bent.push(Bent { mesh: part, half: i, map: Some(order), lifted: false });
            views.push(view(s, part, crown_material, &[half_transform]));
            let corners: Vec<usize> = blade_tris.iter().flat_map(|&t| (0..3).map(move |k| (t, k))).map(|(t, k)| h.triangles[t * 3 + k] as usize).collect();
            let blades = add_mesh(
                s,
                Mesh {
                    points: h.geometry.clone(),
                    tex_coords: vec![0.0; corners.len() * 2],
                    faces: corners.iter().enumerate().flat_map(|(c, &v)| [v as i32, c as i32]).collect(),
                    smoothing: Vec::new(),
                },
            );
            bent.push(Bent { mesh: blades, half: i, map: None, lifted: false });
            views.push(view(s, blades, energy, &[half_transform]));
            living_halves.push(LivingHalf { blades, corners, half: i });
        } else {
            let whole = add_mesh(s, mesh(h.geometry.clone(), h.uv.clone(), &h.triangles));
            bent.push(Bent { mesh: whole, half: i, map: None, lifted: false });
            views.push(view(s, whole, material, &[half_transform]));
            if let (Some(g), Some(uv)) = (glow_material, &glow_uv) {
                let over = add_mesh(s, mesh(lifted(&h.geometry), uv[i].clone(), &h.triangles));
                bent.push(Bent { mesh: over, half: i, map: None, lifted: true });
                overlays.push(view(s, over, g, &[half_transform]));
            }
        }
        if let (Some((shine_material, _)), true) = (shine, half_arms.is_none()) {
            // A hair outside the wing so it doesn't fight it for depth; u = where across the wing.
            let points = lifted(&h.geometry);
            let mut across = vec![0.0f32; h.uv.len()];
            for v in 0..h.geometry.len() / 3 {
                across[v * 2] = (rigs::band(h.geometry[v * 3], h.geometry[v * 3 + 1], h.side) * (SHINE_STRIP - 1) as f32 + 0.5) / SHINE_STRIP as f32;
                across[v * 2 + 1] = 0.5;
            }
            let over = add_mesh(s, mesh(points, across, &h.triangles));
            bent.push(Bent { mesh: over, half: i, map: None, lifted: true });
            overlays.push(view(s, over, shine_material, &[half_transform]));
        }
        let Some(rig) = &rig else { continue };
        for gear in &rig.gears {
            let g = rigs::gear_mesh(gear, rig, h.side, next.scale);
            let cx = h.side as f32 * gear.x * next.scale;
            let cy = -gear.y * next.scale;
            let cz = -gear.z * next.scale;
            let n = g.uv.len() / 2;
            let mut points = vec![0.0f32; n * 3];
            for v in 0..n {
                points[v * 3] = g.geometry[v * 6] + cx;
                points[v * 3 + 1] = g.geometry[v * 6 + 1] + cy;
                points[v * 3 + 2] = g.geometry[v * 6 + 2] + cz;
            }
            let turn = s.new_transform(Transform::Affine(Aff::IDENTITY));
            let part = add_mesh(s, mesh(points, g.uv, &g.triangles));
            views.push(view(s, part, material, &[half_transform, turn]));
            gears.push(Gear { transform: turn, centre: [cx, cy], ratio: gear.ratio, side: h.side as f32 });
        }
    }
    // Drawn last, over the wings.
    views.append(&mut overlays);
    // The pair's particle quads (one view per particle, hidden until it shows), each moved by its own transform.
    let mut particles = Vec::new();
    let mut particle_sources = vec![Vec::new(); m.halves.len()];
    if let Some(effect) = effect.as_ref().filter(|e| !e.particles.is_empty()) {
        let quad = add_mesh(
            s,
            Mesh {
                points: vec![-1.0, -1.0, 0.0, 1.0, -1.0, 0.0, 1.0, 1.0, 0.0, -1.0, 1.0, 0.0],
                tex_coords: vec![0.0, 0.0, 1.0, 0.0, 1.0, 1.0, 0.0, 1.0],
                faces: vec![0, 0, 1, 1, 2, 2, 0, 0, 2, 2, 3, 3],
                smoothing: Vec::new(),
            },
        );
        for (h, half) in m.halves.iter().enumerate() {
            particle_sources[h] = sources(effect, half, glow_uv.as_ref().map(|g| &g[h]));
            for kind in &effect.particles {
                let map = sprite(&env, rigs::cell(kind.kind), kind.color);
                let sprite_material = add_material(s, Material { diffuse_map: Some(map.clone()), self_illum_map: Some(map), ..Default::default() });
                for k in 0..kind.count {
                    let moves = s.new_transform(Transform::Affine(Aff::scale(1e-4, 1e-4, 1e-4)));
                    views.push(view(s, quad, sprite_material, &[transforms[h], moves]));
                    particles.push(Particle { kind: *kind, index: k, half: h, transform: moves });
                }
            }
        }
    }
    let node = st.node;
    s.add_children(node, &views);
    let living = living_data.map(|d| (d, living_halves));
    let bone_pose = vec![Vec::new(); m.halves.len()];
    st.pair = Some(Pair {
        recolorable: rigs::recolorable(&id),
        kind: next,
        model: m,
        transforms,
        arms,
        bones,
        bone_pose,
        glow,
        glow_material,
        material,
        living,
        particles,
        sources: particle_sources,
        shine,
        gears,
        bent,
        profile: profile(&id),
        ripple: rigs::shine(&id).is_some(),
        views,
        meshes,
        materials,
    });
}

fn affine(m: [f32; 12]) -> Transform {
    Transform::Affine(Aff { m: m.map(|v| v as f64) })
}

impl State {
    /// One frame: ease towards the motion's wingbeat, then pose everything.
    fn advance(&mut self, s: &mut Scene3D, dt: f32) {
        let Some(pair) = self.pair.as_mut() else { return };
        let settings = self.settings;
        let (mut target_sweep, mut target_amp, mut target_freq, target_lift): (f32, f32, f32, f32) = match self.motion {
            Motion::Swim => (1.0, 0.2, 0.55, -0.12),
            Motion::Glide => (-0.08, 0.07, 1.2, 0.06),
            Motion::Sneak => (0.95, 0.08, 0.3, -0.2),
            Motion::Fly => (0.1, 0.6, 0.95, 0.1),
            Motion::Walk => (0.33, 0.43, 0.68, 0.05),
            Motion::Idle => (0.45, 0.24, 0.28, 0.05),
        };
        let profile = pair.profile;
        let (amp_scale, speed_scale, flex): (f32, f32, f32) = match pair.kind.style.as_str() {
            "bat" => (1.1, 1.15, 0.6),
            "crystal" => (1.3, 0.9, 0.5),
            "tentacle" => (0.6, 0.8, 0.3),
            _ => (1.0, 1.0, 1.0),
        };
        // each pair its own way of moving on top of the motion (the game's WingAnimator profiles)
        target_amp *= amp_scale * profile.amplitude * settings.flap_strength;
        target_sweep += (settings.spread as f64).to_radians() as f32 + profile.sweep;
        let target_lift = target_lift + profile.lift;
        target_freq *= speed_scale * profile.speed * settings.flap_speed;
        let k = 1.0 - ((-dt / 0.35) as f64).exp() as f32;
        self.sweep += (target_sweep - self.sweep) * k;
        self.amplitude += (target_amp - self.amplitude) * k;
        self.frequency += (target_freq - self.frequency) * k;
        self.lift += (target_lift - self.lift) * k;
        let tau = std::f64::consts::PI * 2.0;
        self.phase = (self.phase + (dt * self.frequency) as f64 * std::f64::consts::PI * 2.0) % tau;
        self.fx_seconds = (self.fx_seconds + dt as f64) % 3400.0;
        let seconds = self.fx_seconds;
        // one beat in the pair's shape, and how fast it moves right now (the lift and the bend follow that)
        let u = (self.phase / tau) as f32;
        let flap = wave(profile.wave, u, seconds);
        let e = 0.01f32;
        let velocity = ((wave(profile.wave, u + e, seconds) - wave(profile.wave, u - e, seconds)) / (2.0 * e) / std::f32::consts::PI).clamp(-2.5, 2.5);
        let pose_sweep = self.sweep + self.amplitude * (flap - 0.35);
        let pose_lift = self.lift - self.amplitude * 0.12 * velocity
            + profile.eight * self.amplitude * (self.phase * 2.0).cos() as f32
            + profile.bob * (seconds * profile.bob_hz as f64 * tau).sin() as f32;
        let bend = -self.amplitude * 0.25 * flex * profile.flex * velocity;

        if let Some(arms) = &pair.arms {
            let speed: f32 = match self.motion {
                Motion::Walk => 0.85,
                Motion::Fly => 1.2,
                Motion::Glide => 1.4,
                Motion::Sneak => 0.4,
                Motion::Swim => 1.2,
                Motion::Idle => 0.55,
            };
            self.writhe_clock = (self.writhe_clock + (dt * speed * settings.flap_speed) as f64) % Arms::LOOP as f64;
            for (h, half_arms) in arms.iter().enumerate() {
                let Some(half_arms) = half_arms else { continue };
                rigs::bones(half_arms, WRITHE_AMOUNT, self.writhe_clock as f32, pair.model.halves[h].side, &mut pair.bone_pose[h]);
                let b = &pair.bone_pose[h];
                for (bone, transform) in pair.bones[h].iter().enumerate() {
                    if let Some(t) = transform {
                        let o = bone * 12;
                        s.set_transform(
                            *t,
                            affine([b[o], b[o + 1], b[o + 2], b[o + 9], b[o + 3], b[o + 4], b[o + 5], b[o + 10], b[o + 6], b[o + 7], b[o + 8], b[o + 11]]),
                        );
                    }
                }
            }
        }
        if let Some((data, halves)) = &pair.living {
            self.living_seconds = (self.living_seconds + dt as f64) % 3400.0;
            let seconds = self.living_seconds as f32;
            // The waves (same as the game's LivingWings).
            let phase = 1.6 * seconds + 0.35 * ((1.1 * seconds) as f64).sin() as f32 + 0.12 * ((2.3 * seconds) as f64).sin() as f32;
            for half in halves {
                let (along, row) = (&data.along[half.half], &data.row[half.half]);
                let coords = &mut s.mesh_mut(half.blades).tex_coords;
                for (t, corners) in half.corners.chunks_exact(3).enumerate() {
                    let mut min = f32::MAX;
                    for &v in corners {
                        min = min.min(phase - along[v]);
                    }
                    let shift = (min as f64).floor() as f32;
                    for (k, &v) in corners.iter().enumerate() {
                        coords[(t * 3 + k) * 2] = (phase - along[v] - shift).min(2.999) / 3.0;
                        coords[(t * 3 + k) * 2 + 1] = row[v];
                    }
                }
            }
        }
        let fx = self.fx_seconds as f32;
        let tint = if pair.recolorable { rigs::tint_of(&pair.kind.id, settings.color, fx) } else { -1 };
        if pair.recolorable && tint != self.shown_tint {
            self.shown_tint = tint;
            let c = if tint < 0 { 0xFF_FFFF } else { tint };
            s.material_mut(pair.material).diffuse_color = Rgba::rgb((c >> 16) as u8, (c >> 8) as u8, c as u8);
        }
        if let Some(frames) = &pair.model.frames {
            let (lit, glows) = &frames.pictures[(seconds * 1000.0) as usize / frames.millis as usize % frames.pictures.len()];
            if !s.material(pair.material).diffuse_map.as_ref().is_some_and(|now| Arc::ptr_eq(now, lit)) {
                let m = s.material_mut(pair.material);
                m.diffuse_map = Some(lit.clone());
                m.self_illum_map = Some(glows.clone());
            }
        }
        if let (Some(glow), Some(material)) = (pair.glow, pair.glow_material) {
            let drawn = if tint >= 0 { rigs::tinted(&glow, tint) } else { glow };
            let mut pixels = vec![0u32; GLOW_W * GLOW_H];
            for y in 0..GLOW_H {
                for x in 0..GLOW_W {
                    let c = rigs::glow_color(&drawn, x as f32 / (GLOW_W as f32 - 1.0), y as f32 / (GLOW_H as f32 - 1.0), fx);
                    let alpha = c >> 24;
                    // Nothing to add where nothing glows.
                    pixels[y * GLOW_W + x] = alpha << 24 | (((c >> 16) & 0xFF) * alpha / 255) << 16 | (((c >> 8) & 0xFF) * alpha / 255) << 8 | ((c & 0xFF) * alpha / 255);
                }
            }
            let strip = Texture::from_argb(GLOW_W, GLOW_H, &pixels);
            let m = s.material_mut(material);
            m.diffuse_map = Some(strip.clone());
            m.self_illum_map = Some(strip);
        }
        let mut out = [0.0f32; 7];
        for p in &pair.particles {
            let h = p.half;
            let sources = &pair.sources[h];
            rigs::particle(&p.kind, p.index, h as i32, fx, sources.len(), &mut out);
            if out[5] < 0.02 || out[4] <= 0.0 {
                s.set_transform(p.transform, Transform::Affine(Aff::scale(1e-4, 1e-4, 1e-4)));
                continue;
            }
            let Some(&v) = sources.get(out[0] as usize) else { continue };
            let rest = &pair.model.halves[h].geometry;
            let (mut x, mut y, mut z) = (rest[v * 3] as f64, rest[v * 3 + 1] as f64, rest[v * 3 + 2] as f64);
            let bone = pair.arms.as_ref().and_then(|a| a[h].as_ref()).map_or(-1, |a| rigs::bone(a, v));
            if bone >= 0 && !pair.bone_pose[h].is_empty() {
                let b = &pair.bone_pose[h];
                let o = bone as usize * 12;
                let row = |i: usize, shift: usize| b[o + i] as f64 * x + b[o + i + 1] as f64 * y + b[o + i + 2] as f64 * z + b[o + shift] as f64;
                let (bx, by, bz) = (row(0, 9), row(3, 10), row(6, 11));
                (x, y, z) = (bx, by, bz);
            }
            // No see-through for 3D shapes: fading is shrinking.
            let size = out[4] as f64 * (0.35 + 0.65 * out[5].min(1.0) as f64);
            let c = (out[6] as f64).cos() * size;
            let sn = (out[6] as f64).sin() * size;
            s.set_transform(
                p.transform,
                Transform::Affine(Aff { m: [c, -sn, 0.0, x + out[1] as f64, sn, c, 0.0, y + out[2] as f64, 0.0, 0.0, size, z + out[3] as f64] }),
            );
        }
        if let Some((material, color)) = pair.shine {
            self.shine_seconds = (self.shine_seconds + dt as f64) % 3400.0;
            let seconds = self.shine_seconds as f32;
            let mut pixels = vec![0u32; SHINE_STRIP];
            for (x, pixel) in pixels.iter_mut().enumerate() {
                let band = x as f32 / (SHINE_STRIP as f32 - 1.0);
                let hot = rigs::glint_core(band, seconds);
                let a = (hot + rigs::glint(band, seconds) * 0.45).min(1.0);
                let alpha = round(a * 235.0);
                // Tinted at the edges, white-hot in the core.
                let white = (hot * 1.4).min(1.0);
                let channel = |shift: i32| {
                    let base = (color >> shift) & 0xFF;
                    round(base as f32 + (255 - base) as f32 * white) * alpha / 255
                };
                *pixel = (alpha << 24 | channel(16) << 16 | channel(8) << 8 | channel(0)) as u32;
            }
            let strip = Texture::from_argb(SHINE_STRIP, 1, &pixels);
            let m = s.material_mut(material);
            m.diffuse_map = Some(strip.clone());
            m.self_illum_map = Some(strip);
        }
        if !pair.gears.is_empty() {
            self.gear_angle = (self.gear_angle + dt as f64 * (0.6 + 4.0 * self.amplitude as f64 * self.frequency as f64) * settings.flap_speed as f64) % (tau * 84.0);
            for g in &pair.gears {
                let (px, py) = (g.centre[0] as f64, g.centre[1] as f64);
                let a = g.side as f64 * self.gear_angle * g.ratio as f64;
                let (sin, c) = a.sin_cos();
                s.set_transform(
                    g.transform,
                    Transform::Affine(Aff { m: [c, -sin, 0.0, px - c * px + sin * py, sin, c, 0.0, py - sin * px - c * py, 0.0, 0.0, 1.0, 0.0] }),
                );
            }
        }

        let attach_y = ATTACH_Y + pair.kind.offset_y + settings.offset_y;
        let attach_z = ATTACH_Z + settings.offset_z;
        let size = settings.scale;
        for (i, half) in pair.model.halves.iter().enumerate() {
            let side = half.side as f32;
            let l = -side * pose_lift;
            let (cos_l, sin_l) = ((l as f64).cos() as f32, (l as f64).sin() as f32);
            // halves with arms bend as a whole; the others bend along the wing (their points, below)
            let rigid = pair.arms.as_ref().is_some_and(|a| a.get(i).is_some_and(|h| h.is_some()));
            let yaw = -side * (pose_sweep + if rigid { bend * BEND_AT * BEND_AT } else { 0.0 });
            let (cy, sy) = ((yaw as f64).cos() as f32, (yaw as f64).sin() as f32);
            // pixels = 16 * (RotY(yaw) * RotZ(lift) * size * p + shoulder) - (0, 8, 0)
            let px = 16.0 * size;
            s.set_transform(
                pair.transforms[i],
                affine([
                    px * cy * cos_l, -px * cy * sin_l, px * sy, 16.0 * side * SHOULDER_X,
                    px * sin_l, px * cos_l, 0.0, 16.0 * attach_y - 8.0,
                    -px * sy * cos_l, px * sy * sin_l, px * cy, 16.0 * attach_z,
                ]),
            );
        }
        bend_points(s, pair, pose_lift, bend, if pair.ripple { fx } else { -1.0 });
    }
}

/// The game's `WingAnimator.deform` on top of each half's rigid pose: the outer part turns further with the beat (by the
/// square of how far out a point is, in the game's nine bands), feathers of shining pairs ripple (`seconds` < 0: not).
/// In a half's own space: undo the lift, turn by the extra sweep, lift again - the half's transform does the rest.
fn bend_points(s: &mut Scene3D, pair: &Pair, pose_lift: f32, bend: f32, seconds: f32) {
    for (h, half) in pair.model.halves.iter().enumerate() {
        let side = half.side as f32;
        let l = -side * pose_lift;
        let (cl, sl) = ((l as f64).cos() as f32, (l as f64).sin() as f32);
        let mut cos_b = [1.0f32; 9];
        let mut sin_b = [0.0f32; 9];
        for b in 0..9 {
            let w = b as f32 / 8.0;
            let a = -side * bend * w * w;
            cos_b[b] = (a as f64).cos() as f32;
            sin_b[b] = (a as f64).sin() as f32;
        }
        let g = &half.geometry;
        for bent in pair.bent.iter().filter(|b| b.half == h) {
            let points = &mut s.mesh_mut(bent.mesh).points;
            let n = points.len() / 3;
            let grow = if bent.lifted { 1.004 } else { 1.0 };
            for k in 0..n {
                let v = bent.map.as_ref().map_or(k, |m| m[k]);
                let w = half.weight[v];
                let band = (w * 8.0).round().clamp(0.0, 8.0) as usize;
                let (px, py) = (g[v * 3], g[v * 3 + 1]);
                let mut pz = g[v * 3 + 2];
                if seconds >= 0.0 {
                    pz += rigs::ripple(px, py, w, seconds);
                }
                // lift, the band's extra sweep, lift back
                let x = px * cl - py * sl;
                let y = px * sl + py * cl;
                let (c, sn) = (cos_b[band], sin_b[band]);
                let x2 = x * c + pz * sn;
                let z2 = -x * sn + pz * c;
                points[k * 3] = (x2 * cl + y * sl) * grow;
                points[k * 3 + 1] = (-x2 * sl + y * cl) * grow;
                points[k * 3 + 2] = z2 * grow;
            }
        }
    }
}

/// A mesh of a half whose points [`bend_points`] moves: `map` = for each point its vertex of the half (`None`: the same).
struct Bent {
    mesh: MeshId,
    half: usize,
    map: Option<Vec<usize>>,
    lifted: bool,
}

/// The beat shapes of the game's `WingAnimator.Wave`.
#[derive(Clone, Copy)]
enum Wave {
    Smooth,
    Power,
    Double,
    Snap,
    Flare,
    Drift,
}

/// `WingAnimator.Profile`: how a pair moves on top of the shared motion.
#[derive(Clone, Copy)]
struct Profile {
    wave: Wave,
    speed: f32,
    amplitude: f32,
    flex: f32,
    sweep: f32,
    lift: f32,
    bob: f32,
    bob_hz: f32,
    eight: f32,
}

#[allow(clippy::too_many_arguments)]
const fn pr(wave: Wave, speed: f32, amplitude: f32, flex: f32, sweep: f32, lift: f32, bob: f32, bob_hz: f32, eight: f32) -> Profile {
    Profile { wave, speed, amplitude, flex, sweep, lift, bob, bob_hz, eight }
}

/// `WingAnimator.profile(id)`, the game's table.
fn profile(id: &str) -> Profile {
    use Wave::*;
    match id {
        "obsidian_dragon" => pr(Power, 0.72, 1.45, 1.9, 0.02, 0.02, 0.015, 0.21, 0.05),
        "pale_dragon" => pr(Double, 0.6, 1.1, 1.4, -0.04, 0.05, 0.06, 0.17, 0.02),
        "azure" => pr(Smooth, 1.75, 0.55, 0.7, 0.04, 0.04, 0.01, 0.6, 0.08),
        "verdant" => pr(Drift, 0.85, 0.9, 1.3, 0.0, 0.0, 0.045, 0.33, 0.12),
        "blossom" => pr(Double, 1.1, 0.75, 1.1, -0.02, 0.07, 0.05, 0.42, 0.03),
        "amethyst" => pr(Snap, 0.8, 1.15, 0.15, 0.03, 0.03, 0.0, 0.0, 0.0),
        "crimson" => pr(Power, 1.3, 1.05, 1.2, 0.05, -0.02, 0.0, 0.0, 0.06),
        "hellblade" => pr(Smooth, 0.7, 1.15, 0.6, -0.04, 0.05, 0.015, 0.2, 0.0),
        "voidcleaver" => pr(Smooth, 0.6, 1.25, 0.7, -0.02, 0.04, 0.02, 0.17, 0.0),
        "emerald_reaper" => pr(Smooth, 0.78, 1.0, 0.9, 0.0, 0.06, 0.02, 0.23, 0.03),
        "eclipse" => pr(Smooth, 0.55, 1.1, 0.5, 0.06, -0.02, 0.012, 0.15, 0.0),
        "frostblade" => pr(Smooth, 0.72, 1.2, 0.6, -0.06, 0.07, 0.015, 0.21, 0.0),
        "umbra" => pr(Smooth, 0.55, 0.8, 1.5, 0.18, -0.08, 0.02, 0.14, 0.22),
        "solar" => pr(Smooth, 0.45, 0.7, 0.8, -0.12, 0.1, 0.03, 0.2, 0.0),
        _ => pr(Smooth, 1.0, 1.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0),
    }
}

fn ease(x: f32) -> f32 {
    let x = x.clamp(0.0, 1.0);
    x * x * (3.0 - 2.0 * x)
}

/// `WingAnimator.wave`: one beat at `u` (cycles), 0 folded .. 1 open.
fn wave(wave: Wave, u: f32, seconds: f64) -> f32 {
    let u = u - u.floor();
    let cos = |x: f64| x.cos() as f32;
    let tau = std::f64::consts::PI * 2.0;
    match wave {
        Wave::Power => {
            if u < 0.7 {
                ease(u / 0.7)
            } else {
                1.0 - ease((u - 0.7) / 0.3)
            }
        }
        Wave::Double => {
            if u < 0.25 {
                0.5 - 0.5 * cos((u / 0.25) as f64 * tau)
            } else if u < 0.5 {
                0.7 * (0.5 - 0.5 * cos(((u - 0.25) / 0.25) as f64 * tau))
            } else {
                0.0
            }
        }
        Wave::Snap => {
            if u < 0.4 {
                0.0
            } else if u < 0.5 {
                ease(ease((u - 0.4) / 0.1))
            } else if u < 0.88 {
                1.0
            } else {
                1.0 - ease(ease((u - 0.88) / 0.12))
            }
        }
        Wave::Flare => {
            if u < 0.45 {
                ease(u / 0.45)
            } else if u < 0.8 {
                1.0 - 0.035 * (((u - 0.45) * 40.0) as f64).sin() as f32
            } else {
                1.0 - ease(ease((u - 0.8) / 0.2))
            }
        }
        Wave::Drift => {
            let w = 0.5 - 0.5 * cos(u as f64 * tau);
            let wobble = 0.18 * ((u as f64 * std::f64::consts::PI * 4.0 + seconds * 0.7).sin() * (seconds * 0.31).sin()) as f32;
            (w + wobble).clamp(0.0, 1.0)
        }
        Wave::Smooth => 0.5 - 0.5 * cos(u as f64 * tau),
    }
}
