//! Pets as real 3D: the mod's `pets/<id>.json.gz` (`dev/pets/PetModel`) with its pictures, posed by the idle clip,
//! as a figure for the place behind Home or as a viewer to turn by hand. The files are the ones the game downloads
//! into the shared cosmetics cache; glow dots and sprites are left out. The glow picture is part of the pet: many
//! faces have their eye glints (the owl: its whole irises) only there.

use std::cell::Cell;
use std::collections::HashMap;
use std::io::Read;
use std::path::PathBuf;
use std::rc::Rc;
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Instant;

use serde_json::Value;
use velo_core::data::wings;
use velo_core::env::{Env, EnvRef};

use crate::image::Image;
use crate::node::NodeId;
use crate::place::gl::{mul, Mat};
use crate::place::Figure;
use crate::scene3d::view::{sub_scene, while_shown_paced};
use crate::scene3d::{CullFace, Material, Mesh, Scene3D, Texture};
use crate::skin3d::model::{viewer_lights, x_rotate, y_rotate};
use crate::ui::Ui;

/// The hashes of the files that are not in the jar, as the mod knows them.
const MANIFEST: &str = include_str!("../../../src/client/resources/assets/velo-client/remote-assets.json");

/// Model pixels to blocks, as the game draws a player.
const PIXEL: f32 = 0.9375 / 16.0;

/// Whose Mini-Me it is.
#[derive(Clone)]
pub struct Wearer {
    pub skin_png: Vec<u8>,
    pub slim: bool,
}

struct Channels {
    p: Vec<f32>,
    q: Vec<f32>,
    s: Vec<f32>,
    v: Vec<f32>,
}

struct Skinned {
    index: Vec<usize>,
    bone: Vec<usize>,
    weight: Vec<f32>,
    bones: Vec<usize>,
    inverses: Vec<Mat>,
}

struct Part {
    parent: Option<usize>,
    /// None = a bone
    material: Option<usize>,
    pos: Vec<f32>,
    uv: Vec<f32>,
    skin: Option<Skinned>,
}

struct Skinning {
    color: Option<Arc<Texture>>,
    glow: Option<Arc<Texture>>,
    /// both added up, for the place (the viewers light the two themselves)
    lit: Option<Arc<Texture>>,
}

/// A loaded pet.
pub struct Pet {
    parts: Vec<Part>,
    materials: Vec<Skinning>,
    root: Channels,
    nodes: Vec<Channels>,
    frames: usize,
    fps: f32,
    /// where it follows you (model pixels); above 0 in y it flies
    follow: [f32; 3],
}

/// Six corners of one face in model pixels (y up, front +z), counter-clockwise from outside.
struct Face {
    material: usize,
    pos: [[f32; 3]; 6],
    uv: [[f32; 2]; 6],
}

fn floats(v: &Value) -> Vec<f32> {
    v.as_array().map_or_else(Vec::new, |a| a.iter().map(|x| x.as_f64().unwrap_or(0.0) as f32).collect())
}

fn ints(v: &Value) -> Vec<usize> {
    v.as_array().map_or_else(Vec::new, |a| a.iter().map(|x| x.as_u64().unwrap_or(0) as usize).collect())
}

fn channels(v: &Value) -> Option<Channels> {
    let c = Channels { p: floats(&v["p"]), q: floats(&v["q"]), s: floats(&v["s"]), v: floats(&v["v"]) };
    (c.p.len() >= 3 && c.q.len() >= 4 && c.s.len() >= 3).then_some(c)
}

fn part(v: &Value, at: usize) -> Option<Part> {
    let parent = v["parent"].as_i64().filter(|p| *p >= 0).map(|p| p as usize);
    if parent.is_some_and(|p| p >= at) {
        return None;
    }
    let kind = v["type"].as_str()?;
    let material = (kind != "bone").then(|| v["material"].as_u64().unwrap_or(0) as usize);
    let (pos, uv) = (floats(&v["pos"]), floats(&v["uv"]));
    let corners = pos.len() / 3;
    if uv.len() / 2 < corners || (kind == "box" && corners < 24) {
        return None;
    }
    let skin = if kind == "skin" {
        let inverses = v["boneInverses"].as_array()?.iter().map(|m| <Mat>::try_from(floats(m)).ok()).collect::<Option<Vec<_>>>()?;
        let s = Skinned { index: ints(&v["index"]), bone: ints(&v["skinIndex"]), weight: floats(&v["skinWeight"]), bones: ints(&v["bones"]), inverses };
        let sound = s.index.iter().all(|&i| i < corners)
            && s.bone.len() >= corners * 4
            && s.weight.len() >= corners * 4
            && s.inverses.len() >= s.bones.len()
            && s.bone.iter().all(|&b| b < s.bones.len())
            && s.bones.iter().all(|&b| b < at);
        Some(sound.then_some(s)?)
    } else {
        None
    };
    Some(Part { parent, material, pos, uv, skin })
}

/// Huge atlases are averaged down, tiny pixel art is enlarged (the viewer samples linearly).
fn texture(image: &Image) -> Option<Arc<Texture>> {
    let (w, h) = (image.width() as usize, image.height() as usize);
    let argb = image.argb_pixels();
    if w == 0 || h == 0 || argb.len() != w * h {
        return None;
    }
    let long = w.max(h);
    if long > 1024 {
        let k = long.div_ceil(1024);
        let (tw, th) = ((w / k).max(1), (h / k).max(1));
        let mut out = Vec::with_capacity(tw * th);
        for y in 0..th {
            for x in 0..tw {
                let (mut a, mut c) = (0u32, [0u32; 3]);
                let mut n = 0;
                for yy in y * k..((y + 1) * k).min(h) {
                    for xx in x * k..((x + 1) * k).min(w) {
                        let p = argb[yy * w + xx];
                        let alpha = p >> 24;
                        a += alpha;
                        for i in 0..3 {
                            c[i] += ((p >> (i * 8)) & 255) * alpha;
                        }
                        n += 1;
                    }
                }
                let c = c.map(|v| v.checked_div(a).unwrap_or(0));
                out.push((a / n.max(1)) << 24 | c[2] << 16 | c[1] << 8 | c[0]);
            }
        }
        return Some(Texture::from_argb(tw, th, &out));
    }
    let k = (512 / long).clamp(1, 8);
    let mut out = Vec::with_capacity(w * k * h * k);
    for y in 0..h * k {
        for x in 0..w * k {
            out.push(argb[(y / k) * w + x / k]);
        }
    }
    Some(Texture::from_argb(w * k, h * k, &out))
}

fn dimmed(t: &Texture, by: f32) -> Arc<Texture> {
    let level = &t.levels[0];
    let argb: Vec<u32> = level
        .px
        .iter()
        .map(|p| {
            // premultiplied BGRA or RGBA: from_argb takes straight ARGB
            let [r, g, b, a] = *p;
            let f = |c: u8| (f32::from(c) * by).min(255.0) as u32;
            u32::from(a) << 24 | f(r) << 16 | f(g) << 8 | f(b)
        })
        .collect();
    Texture::from_argb(level.w, level.h, &argb)
}

/// A file of the manifest (path as under `assets/velo-client/`): the launcher's own, else the shared cache; `fetch`
/// downloads it there first, the same request as for every other cosmetic.
fn file(env: &Env, manifest: &Value, path: &str, fetch: bool) -> Option<PathBuf> {
    let own = env.resources.join(path);
    if own.is_file() {
        return Some(own);
    }
    let sha = manifest[path]["sha256"].as_str()?;
    let cached = env.root.join("cache").join("cosmetics").join("files").join(sha);
    if cached.is_file() {
        return Some(cached);
    }
    fetch.then(|| wings::file(env, Some(sha))).flatten()
}

/// Reads a pet (blocking). `fetch`: download what is missing (for pets you own); else only what is already here.
pub fn load(env: &Env, id: &str, wearer: Option<&Wearer>, fetch: bool) -> Option<Arc<Pet>> {
    static FILES: OnceLock<Value> = OnceLock::new();
    let manifest = FILES.get_or_init(|| serde_json::from_str(MANIFEST).unwrap_or_default());
    let id = if id == "mini" && wearer.is_some_and(|w| !w.slim) { "mini_wide" } else { id };
    let packed = std::fs::read(file(env, manifest, &format!("pets/{id}.json.gz"), fetch)?).ok()?;
    let mut text = String::new();
    flate2::read::GzDecoder::new(&packed[..]).take(64 << 20).read_to_string(&mut text).ok()?;
    let json: Value = serde_json::from_str(&text).ok()?;

    let mut textures = Vec::new();
    for name in json["textures"].as_array()? {
        let found = file(env, manifest, name.as_str()?, fetch)?;
        textures.push(texture(&Image::from_path(&found)?)?);
    }
    let own_skin = wearer.and_then(|w| crate::skin3d::model::Skin::from_png(&w.skin_png).map(|s| s.texture()));
    let materials = json["materials"]
        .as_array()?
        .iter()
        .map(|m| {
            let map = |key: &str| m[key].as_i64().and_then(|i| textures.get(usize::try_from(i).ok()?).cloned());
            let glow = map("emissive").map(|t| dimmed(&t, (m["emissiveIntensity"].as_f64().unwrap_or(1.0) * 0.6).min(1.0) as f32));
            let color = if m["skin"].as_bool() == Some(true) { own_skin.clone().or_else(|| map("color")) } else { map("color") };
            let lit = match (&color, &glow) {
                (Some(c), Some(g)) => Some(crate::place::lit(c, g)),
                _ => color.clone(),
            };
            Skinning { color, glow, lit }
        })
        .collect::<Vec<_>>();

    let parts = json["nodes"].as_array()?.iter().enumerate().map(|(i, n)| part(n, i)).collect::<Option<Vec<_>>>()?;
    let clip = &json["clips"]["idle"];
    let frames = clip["frames"].as_u64()?.max(1) as usize;
    let root = channels(&clip["root"])?;
    let nodes = clip["nodes"].as_array()?.iter().map(channels).collect::<Option<Vec<_>>>()?;
    if nodes.len() != parts.len() || parts.iter().any(|p| p.material.is_some_and(|m| m >= materials.len())) {
        return None;
    }
    let follow = floats(&json["follow"]).try_into().unwrap_or([0.0; 3]);
    let fps = json["fps"].as_f64().unwrap_or(30.0) as f32;
    Some(Arc::new(Pet { parts, materials, root, nodes, frames, fps, follow }))
}

enum Slot {
    Loading,
    Ready(Arc<Pet>),
    Missing(Instant),
}

/// [`load`] without waiting, for something asked every frame: None until it is there (read on a thread of its own,
/// a pet that could not be had is tried again after a minute).
pub fn ready(env: &EnvRef, id: &str, wearer: Option<&Wearer>, fetch: bool) -> Option<Arc<Pet>> {
    static SLOTS: OnceLock<Mutex<HashMap<String, Slot>>> = OnceLock::new();
    let slots = SLOTS.get_or_init(Mutex::default);
    let key = {
        use std::hash::{Hash, Hasher};
        let mut h = std::collections::hash_map::DefaultHasher::new();
        wearer.map(|w| (&w.skin_png, w.slim)).hash(&mut h);
        format!("{id}:{}:{fetch}", h.finish())
    };
    let mut held = slots.lock().unwrap_or_else(|e| e.into_inner());
    match held.get(&key) {
        Some(Slot::Ready(pet)) => return Some(pet.clone()),
        Some(Slot::Loading) => return None,
        Some(Slot::Missing(at)) if at.elapsed().as_secs() < 60 => return None,
        _ => {}
    }
    // one pet at a time is asked for: the others' textures can go
    held.retain(|_, s| !matches!(s, Slot::Ready(_)));
    held.insert(key.clone(), Slot::Loading);
    drop(held);
    let (env, id, wearer) = (env.clone(), id.to_string(), wearer.cloned());
    let _ = std::thread::Builder::new().name("velo-pet".into()).spawn(move || {
        let slot = load(&env, &id, wearer.as_ref(), fetch).map_or_else(|| Slot::Missing(Instant::now()), Slot::Ready);
        slots.lock().unwrap_or_else(|e| e.into_inner()).insert(key, slot);
    });
    None
}

/// Translation x rotation (quaternion) x scale, column-major.
fn trs(p: [f32; 3], q: [f32; 4], s: [f32; 3]) -> Mat {
    let [x, y, z, w] = q;
    [
        (1.0 - 2.0 * (y * y + z * z)) * s[0], 2.0 * (x * y + w * z) * s[0], 2.0 * (x * z - w * y) * s[0], 0.0,
        2.0 * (x * y - w * z) * s[1], (1.0 - 2.0 * (x * x + z * z)) * s[1], 2.0 * (y * z + w * x) * s[1], 0.0,
        2.0 * (x * z + w * y) * s[2], 2.0 * (y * z - w * x) * s[2], (1.0 - 2.0 * (x * x + y * y)) * s[2], 0.0,
        p[0], p[1], p[2], 1.0,
    ]
}

fn apply(m: &Mat, p: &[f32]) -> [f32; 3] {
    [0, 1, 2].map(|r| m[r] * p[0] + m[4 + r] * p[1] + m[8 + r] * p[2] + m[12 + r])
}

/// The value of a channel between frames `a` and `b`; one that never changes holds a single value.
fn sample<const N: usize>(c: &[f32], a: usize, b: usize, w: f32) -> [f32; N] {
    let at = |f: usize, k: usize| c.get(f * N + k).or_else(|| c.get(k)).copied().unwrap_or(0.0);
    // quaternions the short way round
    let sign = if N == 4 && (0..N).map(|k| at(a, k) * at(b, k)).sum::<f32>() < 0.0 { -1.0 } else { 1.0 };
    let mut out: [f32; N] = std::array::from_fn(|k| at(a, k) + (at(b, k) * sign - at(a, k)) * w);
    if N == 4 {
        let len = out.iter().map(|v| v * v).sum::<f32>().sqrt().max(1e-6);
        out = out.map(|v| v / len);
    }
    out
}

impl Channels {
    fn matrix(&self, a: usize, b: usize, w: f32) -> Mat {
        trs(sample(&self.p, a, b, w), sample(&self.q, a, b, w), sample(&self.s, a, b, w))
    }
}

impl Pet {
    pub fn flies(&self) -> bool {
        self.follow[1] > 1.0
    }

    /// The idle loop at `time` seconds.
    fn pose(&self, time: f32) -> Vec<Face> {
        let f = (time * self.fps).rem_euclid(self.frames as f32);
        let a = (f as usize).min(self.frames - 1);
        let (b, w) = ((a + 1) % self.frames, f - a as f32);
        let root = self.root.matrix(a, b, w);
        let mut chain: Vec<Mat> = Vec::with_capacity(self.parts.len());
        let mut shown: Vec<bool> = Vec::with_capacity(self.parts.len());
        for (part, c) in self.parts.iter().zip(&self.nodes) {
            let local = c.matrix(a, b, w);
            chain.push(part.parent.map_or(local, |p| mul(&chain[p], &local)));
            let visible = c.v.get(if w < 0.5 { a } else { b }).or_else(|| c.v.first()).is_none_or(|v| *v > 0.5);
            shown.push(visible && part.parent.is_none_or(|p| shown[p]));
        }
        let mut out = Vec::new();
        for (i, part) in self.parts.iter().enumerate() {
            let Some(material) = part.material.filter(|_| shown[i]) else { continue };
            // three.js UVs have v going up
            let uv = |v: usize| [part.uv[v * 2], 1.0 - part.uv[v * 2 + 1]];
            if let Some(skin) = &part.skin {
                let bones: Vec<Mat> = skin.bones.iter().zip(&skin.inverses).map(|(&n, inv)| mul(&root, &mul(&chain[n], inv))).collect();
                let posed: Vec<[f32; 3]> = (0..part.pos.len() / 3)
                    .map(|v| {
                        let mut at = [0.0; 3];
                        for k in v * 4..v * 4 + 4 {
                            if skin.weight[k] > 0.0 {
                                let p = apply(&bones[skin.bone[k]], &part.pos[v * 3..v * 3 + 3]);
                                for x in 0..3 {
                                    at[x] += p[x] * skin.weight[k];
                                }
                            }
                        }
                        at
                    })
                    .collect();
                for t in skin.index.chunks_exact(3) {
                    let v = [t[0], t[1], t[2], t[0], t[2], t[2]];
                    out.push(Face { material, pos: v.map(|v| posed[v]), uv: v.map(uv) });
                }
            } else {
                let world = mul(&root, &chain[i]);
                for face in 0..6 {
                    // three.js BoxGeometry order, going round the face
                    let v = [0, 2, 3, 0, 3, 1].map(|c| face * 4 + c);
                    out.push(Face { material, pos: v.map(|v| apply(&world, &part.pos[v * 3..v * 3 + 3])), uv: v.map(uv) });
                }
            }
        }
        out
    }

    /// The pet for the place at `time`: standing on the ground, or hovering there if it flies.
    pub fn figure(&self, time: f32) -> Figure {
        let lift = if self.flies() { self.follow[1] * PIXEL * 0.55 + (time * 2.1).sin() * 0.05 } else { 0.0 };
        Figure::from_faces(self.pose(time).into_iter().filter_map(|f| {
            let texture = self.materials[f.material].lit.clone()?;
            Some((texture, f.pos.map(|p| [p[0] * PIXEL, p[1] * PIXEL + lift, p[2] * PIXEL]), f.uv))
        }))
    }

    /// Its middle, how far it reaches around it and half its height (model pixels), over the whole loop.
    fn extent(&self) -> ([f32; 3], f32, f32) {
        let (mut lo, mut hi) = ([f32::MAX; 3], [f32::MIN; 3]);
        let all: Vec<[f32; 3]> = (0..8).flat_map(|i| self.pose(i as f32 * self.frames as f32 / self.fps / 8.0)).flat_map(|f| f.pos).collect();
        for p in &all {
            for k in 0..3 {
                lo[k] = lo[k].min(p[k]);
                hi[k] = hi[k].max(p[k]);
            }
        }
        if all.is_empty() {
            return ([0.0; 3], 8.0, 8.0);
        }
        let middle = [0, 1, 2].map(|k| (lo[k] + hi[k]) / 2.0);
        let around = all.iter().map(|p| (p[0] - middle[0]).hypot(p[2] - middle[2])).fold(1.0, f32::max);
        (middle, around, ((hi[1] - lo[1]) / 2.0).max(1.0))
    }

    /// One mesh per material, in the viewer's space (y down).
    fn meshes(&self, time: f32, middle: [f32; 3]) -> Vec<Mesh> {
        let mut out = vec![Mesh::new(); self.materials.len()];
        for f in self.pose(time) {
            let mesh = &mut out[f.material];
            let first = (mesh.points.len() / 3) as i32;
            for i in 0..6 {
                let p = f.pos[i];
                mesh.points.extend([p[0] - middle[0], middle[1] - p[1], middle[2] - p[2]]);
                mesh.tex_coords.extend(f.uv[i]);
            }
            for tri in [0, 3] {
                for c in tri..tri + 3 {
                    mesh.faces.extend([first + c, first + c]);
                }
                mesh.smoothing.push(1 << ((first / 6) % 31));
            }
        }
        out
    }
}

/// The pet alive in its own box: it idles and turns slowly, drag to turn it, the wheel zooms.
pub fn viewer(ui: &mut Ui, pet: Arc<Pet>) -> NodeId {
    let (middle, around, tall) = pet.extent();
    let mut scene = Scene3D::new();
    let rig = scene.group();
    let mut meshes = Vec::new();
    for (mesh, m) in pet.meshes(0.0, middle).into_iter().zip(&pet.materials) {
        let id = scene.add_mesh(mesh);
        let material = scene.add_material(Material { diffuse_map: m.color.clone(), self_illum_map: m.glow.clone(), ..Default::default() });
        let node = scene.mesh_view(id, material);
        scene.set_cull_face(node, CullFace::None);
        scene.set_visible(node, m.color.is_some());
        scene.add_child(rig, node);
        meshes.push(id);
    }
    const START: f64 = 30.0;
    let yaw = scene.add_transform(rig, y_rotate(START));
    // seen a little from above
    let tilt = scene.group();
    scene.add_child(tilt, rig);
    scene.add_transform(tilt, x_rotate(-12.0));
    let camera = scene.camera(30.0, 0.1, 4000.0);
    let home = -f64::from(around.max(tall) * 1.08 / 15f32.to_radians().tan() + around * 0.4);
    scene.set_translate_z(camera, home);
    let root = scene.group();
    scene.add_children(root, &[tilt, camera]);
    viewer_lights(&mut scene, root);
    let view = sub_scene(ui, scene, root, camera);
    let wrapper = view.wrapper();
    ui.set_pick_on_bounds(wrapper, true);

    let angle = Rc::new(Cell::new(START));
    let touched = Rc::new(Cell::new(false));
    let last_x = Rc::new(Cell::new(0.0));
    let (x, t) = (last_x.clone(), touched.clone());
    ui.on_mouse_pressed(wrapper, move |_, e| {
        x.set(e.scene_x);
        t.set(true);
    });
    let (x, t, a) = (last_x, touched.clone(), angle.clone());
    ui.on_mouse_dragged(wrapper, move |_, e| {
        a.set(a.get() + (e.scene_x - x.get()) * 0.5);
        x.set(e.scene_x);
        t.set(true);
    });
    let (v, z) = (view.clone(), Rc::new(Cell::new(home)));
    ui.add_event_handler(wrapper, crate::event::EventType::Scroll, move |ui, e| {
        z.set((z.get() + e.delta_y * 0.15).clamp(home * 1.8, home * 0.55));
        v.update(ui, |s| s.set_translate_z(camera, z.get()));
        e.consume();
    });
    view.pace().set(33.0);
    let v = view.clone();
    let (mut began, mut last, mut held) = (0u64, 0u64, 0u64);
    while_shown_paced(ui, wrapper, Some(view.pace()), move |ui, now| {
        if began == 0 {
            (began, last) = (now, now);
        }
        if now - last < 30_000_000 {
            return;
        }
        let dt = ((now - last) as f64 / 1e9).min(0.05);
        last = now;
        if touched.replace(false) {
            held = now;
        }
        if held == 0 || now - held > 3_000_000_000 {
            angle.set(angle.get() + dt * 24.0);
        }
        let posed = pet.meshes(((now - began) as f64 / 1e9) as f32, middle);
        v.update(ui, |s| {
            s.set_transform(yaw, y_rotate(angle.get()));
            for (id, mesh) in meshes.iter().zip(posed) {
                *s.mesh_mut(*id) = mesh;
            }
        });
    });
    wrapper
}
