//! Port of `ui/Wear3D`: bodywear on the player model - each worn item's mesh on its bone, its texture recoloured like
//! in the game. Rebuilds whenever what's worn, a colour or the try-on changes. Meshes and textures load off the UI
//! thread and are cached.

use std::cell::RefCell;
use std::collections::HashMap;
use std::sync::{Arc, Mutex, Once, OnceLock};

use velo_core::data::{wear, wings};
use velo_core::env::EnvRef;
use velo_core::shared::wear_tint;

use crate::color::Rgba;
use crate::image::Image;
use crate::scene3d::{CullFace, Material, Mesh, SubScene, Texture, N3};
use crate::ui::{Ui, UiHandle};

thread_local! {
    static ENV: RefCell<Option<EnvRef>> = const { RefCell::new(None) };
    static HOLDERS: RefCell<Vec<Holder>> = const { RefCell::new(Vec::new()) };
}

#[derive(Clone)]
struct Holder {
    key: u64,
    view: SubScene,
    group: N3,
    /// The idle player's joints (head, body, arms, legs): an item rides on its bone's group instead of `group`.
    bones: Option<[N3; 6]>,
    slim: bool,
    /// (item id, mesh view) of what's on
    shown: Vec<(String, N3)>,
}

/// Where the launcher's files are: set once at start; without it viewers show no bodywear.
pub fn set_env(env: EnvRef) {
    ENV.with(|e| *e.borrow_mut() = Some(env));
}

fn env() -> Option<EnvRef> {
    ENV.with(|e| e.borrow().clone())
}

/// One mesh and its texture, as loaded off the UI thread.
struct Piece {
    id: String,
    bone: String,
    mesh: Mesh,
    texture: Arc<Texture>,
    offset: i32,
    depth: i32,
}

/// Adds the worn bodywear to `model` and keeps it up to date.
pub fn attach(ui: &mut Ui, view: &SubScene, model: N3, slim: bool) {
    attach_to(ui, view, model, None, slim);
}

/// Bodywear on the idle player: every item rides on its bone (`bones` = head, body, right / left arm, right / left
/// leg, each a group that turns around its joint), so it bends and swings with the body.
pub fn attach_bones(ui: &mut Ui, view: &SubScene, model: N3, bones: [N3; 6], slim: bool) {
    attach_to(ui, view, model, Some(bones), slim);
}

fn bone_index(bone: &str) -> usize {
    match bone {
        "body" | "torso" => 1,
        "rightArm" => 2,
        "leftArm" => 3,
        "rightLeg" => 4,
        "leftLeg" => 5,
        _ => 0,
    }
}

fn attach_to(ui: &mut Ui, view: &SubScene, model: N3, bones: Option<[N3; 6]>, slim: bool) {
    if env().is_none() {
        return;
    }
    let group = view.update(ui, |s| {
        let holder = s.group();
        s.add_child(model, holder);
        holder
    });
    static NEXT: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(1);
    let key = NEXT.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
    HOLDERS.with(|h| h.borrow_mut().push(Holder { key, view: view.clone(), group, bones, slim, shown: Vec::new() }));
    // one listener for all viewers: it only knows how to get back onto the UI thread
    static HANDLE: OnceLock<Mutex<Option<UiHandle>>> = OnceLock::new();
    static ONCE: Once = Once::new();
    let slot = HANDLE.get_or_init(Default::default);
    if let Ok(mut s) = slot.lock() {
        *s = Some(ui.handle());
    }
    ONCE.call_once(|| {
        wear::LISTENERS.add(move || {
            if let Some(handle) = HANDLE.get().and_then(|s| s.lock().ok()).and_then(|s| s.clone()) {
                handle.run_later(rebuild_all);
            }
        })
    });
    build(ui, key);
}

fn rebuild_all(ui: &mut Ui) {
    HOLDERS.with(|h| h.borrow_mut().retain(|h| ui.exists(h.view.wrapper())));
    for key in HOLDERS.with(|h| h.borrow().iter().map(|h| h.key).collect::<Vec<_>>()) {
        build(ui, key);
    }
}

fn build(ui: &mut Ui, key: u64) {
    let Some(env) = env() else { return };
    let Some(slim) = HOLDERS.with(|h| h.borrow().iter().find(|h| h.key == key).map(|h| h.slim)) else { return };
    let handle = ui.handle();
    std::thread::spawn(move || {
        let pieces = load(&env, slim);
        handle.run_later(move |ui| apply(ui, key, pieces));
    });
}

fn load(env: &EnvRef, slim: bool) -> Vec<Piece> {
    let types = wear::all(env);
    let mut out = Vec::new();
    for worn in wear::shown(env) {
        let Some(kind) = types.iter().find(|t| t.id == worn.id) else { continue };
        let Some(texture) = texture_argb(env, kind, worn.color) else { continue };
        let texture = Texture::from_argb(texture.0, texture.1, &texture.2);
        for side in 0..if kind.mirror_bone.is_some() { 2 } else { 1 } {
            let bone = if side == 0 { kind.bone.as_str() } else { kind.mirror_bone.as_deref().unwrap_or("head") };
            let sha = kind.files.get(if side == 0 { "mesh" } else { "mesh_l" });
            let Some(mesh) = mesh(env, sha.map(String::as_str), bone, slim) else { continue };
            out.push(Piece { id: worn.id.clone(), bone: bone.to_string(), mesh, texture: texture.clone(), offset: worn.offset, depth: worn.depth });
        }
    }
    out
}

fn apply(ui: &mut Ui, key: u64, pieces: Vec<Piece>) {
    let Some((view, group, bones)) = HOLDERS.with(|h| h.borrow().iter().find(|h| h.key == key).map(|h| (h.view.clone(), h.group, h.bones))) else { return };
    if !ui.exists(view.wrapper()) {
        HOLDERS.with(|h| h.borrow_mut().retain(|h| h.key != key));
        return;
    }
    let mut shown = Vec::new();
    view.update(ui, |s| {
        // an item's two sides share a material: freeing it twice is harmless
        for parent in std::iter::once(group).chain(bones.into_iter().flatten()) {
            for node in s.children(parent).to_vec() {
                s.free_view(node);
            }
        }
        for p in pieces {
            let mesh = s.add_mesh(p.mesh);
            let material = s.add_material(Material {
                diffuse_map: Some(p.texture),
                specular_color: Some(Rgba::rgb(30, 30, 30)),
                ..Default::default()
            });
            let node = s.mesh_view(mesh, material);
            s.set_cull_face(node, CullFace::None);
            place(s, node, p.offset, p.depth);
            s.add_child(bones.map_or(group, |b| b[bone_index(&p.bone)]), node);
            shown.push((p.id, node));
        }
    });
    HOLDERS.with(|h| {
        if let Some(holder) = h.borrow_mut().iter_mut().find(|h| h.key == key) {
            holder.shown = shown;
        }
    });
}

/// Placement in skin pixels: down, and out from the face (-z).
fn place(s: &mut crate::scene3d::Scene3D, node: N3, offset: i32, depth: i32) {
    s.set_translate_y(node, offset as f64 / 4.0);
    s.set_translate_z(node, -(depth as f64) / 4.0);
}

/// Moves item `id` on every model right away, while a placement slider is dragged (saved when let go).
pub fn nudge(ui: &mut Ui, id: &str, offset: i32, depth: i32) {
    let holders = HOLDERS.with(|h| h.borrow().clone());
    for holder in holders {
        if !ui.exists(holder.view.wrapper()) {
            continue;
        }
        holder.view.update(ui, |s| {
            for (item, node) in &holder.shown {
                if item == id {
                    place(s, *node, offset, depth);
                }
            }
        });
    }
}

/// A bone's pivot in the launcher model's space.
fn pivot(bone: &str) -> [f64; 3] {
    match bone {
        "rightArm" => [-5.0, -6.0, 0.0],
        "leftArm" => [5.0, -6.0, 0.0],
        "rightLeg" => [-2.0, 4.0, 0.0],
        "leftLeg" => [2.0, 4.0, 0.0],
        _ => [0.0, -8.0, 0.0],
    }
}

fn mesh(env: &EnvRef, sha: Option<&str>, bone: &str, slim: bool) -> Option<Mesh> {
    type Cache = Mutex<HashMap<(String, String, bool), Mesh>>;
    static CACHE: OnceLock<Cache> = OnceLock::new();
    let cache = CACHE.get_or_init(Default::default);
    let key = (sha?.to_string(), bone.to_string(), slim);
    if let Some(m) = cache.lock().ok()?.get(&key) {
        return Some(m.clone());
    }
    let file = wings::file(env, sha)?;
    let mesh = parse_mesh(&std::fs::read(file).ok()?, bone, slim)?;
    let mut held = cache.lock().ok()?;
    if held.len() >= 48 {
        held.clear();
    }
    held.insert(key, mesh.clone());
    Some(mesh)
}

/// The bodywear mesh file: magic, version, vertices (position, normal, uv), indices (big endian).
pub fn parse_mesh(bytes: &[u8], bone: &str, slim: bool) -> Option<Mesh> {
    let mut at = 8; // magic, version
    let mut word = || -> Option<[u8; 4]> {
        let w = bytes.get(at..at + 4)?.try_into().ok();
        at += 4;
        w
    };
    let n = u32::from_be_bytes(word()?) as usize;
    if n > bytes.len() / 32 {
        return None;
    }
    let pivot = pivot(bone);
    // Slim arms are 3 pixels wide: arm items squeeze towards the arm's inner edge, like in the game.
    let squeeze: f32 = match (slim, bone) {
        (true, "leftArm") => -1.0,
        (true, "rightArm") => 1.0,
        _ => 0.0,
    };
    let mut points = Vec::with_capacity(n * 3);
    let mut uv = Vec::with_capacity(n * 2);
    for _ in 0..n {
        let mut f = [0f32; 8];
        for v in f.iter_mut() {
            *v = f32::from_be_bytes(word()?);
        }
        let mut x = f[0];
        if squeeze != 0.0 {
            x = squeeze + (x - squeeze) * 0.75;
        }
        points.push((x as f64 + pivot[0]) as f32);
        points.push((f[1] as f64 + pivot[1]) as f32);
        points.push((f[2] as f64 + pivot[2]) as f32);
        uv.push(f[6]);
        uv.push(f[7]);
    }
    let count = u32::from_be_bytes(word()?) as usize;
    if count > bytes.len() / 4 {
        return None;
    }
    let mut faces = Vec::with_capacity(count * 2);
    for _ in 0..count {
        let index = i32::from_be_bytes(word()?);
        faces.push(index);
        faces.push(index);
    }
    faces.truncate(faces.len() / 6 * 6);
    Some(Mesh { points, tex_coords: uv, faces, smoothing: Vec::new() })
}

/// The item's texture, its mask's pixels recoloured to `code` (the same `WearTint` as the game): `(w, h, argb)`.
pub fn texture_argb(env: &EnvRef, kind: &wear::WearType, code: i32) -> Option<(usize, usize, Vec<u32>)> {
    let c = if kind.tintable() && wear_tint::valid(code) { code } else { 0 };
    let file = wings::file(env, kind.files.get("texture").map(String::as_str))?;
    let mask_file = if c > 0 { Some(wings::file(env, kind.files.get("mask").map(String::as_str))?) } else { None };
    let base = Image::from_path(&file)?;
    let (w, h) = (base.width() as usize, base.height() as usize);
    let mut pixels = base.argb_pixels();
    if let Some(mask_file) = mask_file {
        let mask = Image::from_path(&mask_file)?;
        let (mw, mh) = (mask.width() as usize, mask.height() as usize);
        let mp = mask.argb_pixels();
        let mut amounts = vec![0i32; w * h];
        for y in 0..h {
            for x in 0..w {
                amounts[y * w + x] = ((mp[(y * mh / h) * mw + x * mw / w] >> 16) & 0xFF) as i32;
            }
        }
        wear_tint::colorize(&mut pixels, &amounts, wear_tint::rgb(c));
    }
    Some((w, h, pixels))
}
