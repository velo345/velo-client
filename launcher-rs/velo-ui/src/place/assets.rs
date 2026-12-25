//! Block models and textures, read from the player's own game jar (nothing of the game ships with the launcher):
//! block states -> model variants -> quads, and one atlas of the 16 px textures they use.

use std::collections::HashMap;
use std::io::{Read, Seek};
use std::path::Path;

use serde_json::Value;
use skia_safe::{AlphaType, ColorType, Data, ImageInfo};

pub const TILE: usize = 16;
/// Tiles per atlas row and column.
pub const GRID: usize = 40;

#[derive(Clone)]
pub struct Quad {
    pub v: [[f32; 3]; 4],
    pub uv: [[f32; 2]; 4],
    pub tex: u16,
    pub normal: [f32; 3],
    pub cull: Option<[i32; 3]>,
    pub tint: bool,
}

trait Source: Read + Seek + Send {}
impl<T: Read + Seek + Send> Source for T {}

pub struct Assets {
    zip: zip::ZipArchive<Box<dyn Source>>,
    models: HashMap<String, (HashMap<String, String>, Option<Value>)>,
    textures: HashMap<String, u16>,
    alpha: Vec<bool>,
    /// RGBA, `GRID * TILE` square
    pub atlas: Vec<u8>,
}

fn short(name: &str) -> &str {
    name.rsplit(':').next().unwrap_or(name)
}

/// `name[a=b,c=d]` -> the name without namespace and its properties.
pub fn props(state: &str) -> (&str, HashMap<&str, &str>) {
    let (name, rest) = state.split_once('[').unwrap_or((state, ""));
    let map = rest.trim_end_matches(']').split(',').filter_map(|kv| kv.split_once('=')).collect();
    (short(name), map)
}

/// Decodes a PNG to straight RGBA.
pub fn decode(png: &[u8]) -> Option<(usize, usize, Vec<u8>)> {
    let image = skia_safe::Image::from_encoded(Data::new_copy(png))?;
    let (w, h) = (image.width() as usize, image.height() as usize);
    let info = ImageInfo::new((w as i32, h as i32), ColorType::RGBA8888, AlphaType::Unpremul, None);
    let mut out = vec![0; w * h * 4];
    image.read_pixels(&info, &mut out, w * 4, (0, 0), skia_safe::image::CachingHint::Disallow).then_some((w, h, out))
}

fn matches(cond: &Value, p: &HashMap<&str, &str>) -> bool {
    if let Some(any) = cond.get("OR").and_then(Value::as_array) {
        return any.iter().any(|c| matches(c, p));
    }
    if let Some(all) = cond.get("AND").and_then(Value::as_array) {
        return all.iter().all(|c| matches(c, p));
    }
    cond.as_object().is_some_and(|o| {
        o.iter().all(|(k, v)| {
            let want = v.as_str().map(str::to_string).unwrap_or_else(|| v.to_string()).to_lowercase();
            p.get(k.as_str()).is_some_and(|have| want.split('|').any(|w| w == *have))
        })
    })
}

const DIRS: [(&str, [i32; 3]); 6] = [("down", [0, -1, 0]), ("up", [0, 1, 0]), ("north", [0, 0, -1]), ("south", [0, 0, 1]), ("west", [-1, 0, 0]), ("east", [1, 0, 0])];

fn corners(face: &str, a: [f32; 3], b: [f32; 3]) -> [[f32; 3]; 4] {
    let ([x0, y0, z0], [x1, y1, z1]) = (a, b);
    match face {
        "up" => [[x0, y1, z0], [x0, y1, z1], [x1, y1, z1], [x1, y1, z0]],
        "down" => [[x0, y0, z1], [x0, y0, z0], [x1, y0, z0], [x1, y0, z1]],
        "north" => [[x1, y1, z0], [x1, y0, z0], [x0, y0, z0], [x0, y1, z0]],
        "south" => [[x0, y1, z1], [x0, y0, z1], [x1, y0, z1], [x1, y1, z1]],
        "west" => [[x0, y1, z0], [x0, y0, z0], [x0, y0, z1], [x0, y1, z1]],
        _ => [[x1, y1, z1], [x1, y0, z1], [x1, y0, z0], [x1, y1, z0]],
    }
}

fn default_uv(face: &str, a: [f32; 3], b: [f32; 3]) -> [f32; 4] {
    let ([x0, y0, z0], [x1, y1, z1]) = (a, b);
    match face {
        "up" => [x0, z0, x1, z1],
        "down" => [x0, 16.0 - z1, x1, 16.0 - z0],
        "north" => [16.0 - x1, 16.0 - y1, 16.0 - x0, 16.0 - y0],
        "south" => [x0, 16.0 - y1, x1, 16.0 - y0],
        "west" => [z0, 16.0 - y1, z1, 16.0 - y0],
        _ => [16.0 - z1, 16.0 - y1, 16.0 - z0, 16.0 - y0],
    }
}

fn rotate(v: [f32; 3], axis: char, degrees: f32) -> [f32; 3] {
    let (s, c) = degrees.to_radians().sin_cos();
    let [x, y, z] = v;
    match axis {
        'x' => [x, y * c - z * s, y * s + z * c],
        'y' => [x * c + z * s, y, -x * s + z * c],
        _ => [x * c - y * s, x * s + y * c, z],
    }
}

fn vec3(v: Option<&Value>) -> [f32; 3] {
    let mut out = [0.0; 3];
    if let Some(a) = v.and_then(Value::as_array) {
        for (o, n) in out.iter_mut().zip(a) {
            *o = n.as_f64().unwrap_or(0.0) as f32;
        }
    }
    out
}

impl Assets {
    pub fn open(jar: &Path) -> Result<Assets, String> {
        let file = std::fs::File::open(jar).map_err(|e| e.to_string())?;
        let source: Box<dyn Source> = Box::new(std::io::BufReader::new(file));
        let zip = zip::ZipArchive::new(source).map_err(|e| e.to_string())?;
        // tile 0: nothing (fully transparent)
        Ok(Assets { zip, models: HashMap::new(), textures: HashMap::new(), alpha: vec![true], atlas: vec![0; GRID * TILE * GRID * TILE * 4] })
    }

    pub fn file(&mut self, path: &str) -> Option<Vec<u8>> {
        let mut entry = self.zip.by_name(&format!("assets/minecraft/{path}")).ok()?;
        let mut out = Vec::with_capacity(entry.size().min(4 << 20) as usize);
        entry.read_to_end(&mut out).ok()?;
        Some(out)
    }

    fn json(&mut self, path: &str) -> Option<Value> {
        serde_json::from_slice(&self.file(path)?).ok()
    }

    /// The atlas tile of a texture (its first animation frame), 0 when it can't be read.
    pub fn texture(&mut self, name: &str) -> u16 {
        let name = short(name).to_string();
        if let Some(&t) = self.textures.get(&name) {
            return t;
        }
        let tile = self.alpha.len();
        let mut index = 0;
        if tile < GRID * GRID {
            if let Some((w, h, px)) = self.file(&format!("textures/{name}.png")).and_then(|p| decode(&p)) {
                let side = w.min(h).max(1);
                let (ox, oy) = ((tile % GRID) * TILE, (tile / GRID) * TILE);
                let mut alpha = false;
                for y in 0..TILE {
                    for x in 0..TILE {
                        let from = ((y * side / TILE) * w + x * side / TILE) * 4;
                        let to = ((oy + y) * GRID * TILE + ox + x) * 4;
                        self.atlas[to..to + 4].copy_from_slice(&px[from..from + 4]);
                        alpha |= px[from + 3] < 250;
                    }
                }
                self.alpha.push(alpha);
                index = tile as u16;
            }
        }
        self.textures.insert(name, index);
        index
    }

    pub fn has_alpha(&self, tile: u16) -> bool {
        self.alpha.get(tile as usize).copied().unwrap_or(true)
    }

    fn model(&mut self, name: &str, depth: usize) -> (HashMap<String, String>, Option<Value>) {
        let name = short(name).to_string();
        if let Some(m) = self.models.get(&name) {
            return m.clone();
        }
        let json = self.json(&format!("models/{name}.json")).unwrap_or(Value::Null);
        let (mut textures, mut elements) = match json.get("parent").and_then(Value::as_str) {
            Some(p) if depth < 12 && !p.starts_with("builtin") => self.model(p, depth + 1),
            _ => Default::default(),
        };
        if let Some(t) = json.get("textures").and_then(Value::as_object) {
            for (k, v) in t {
                // newer jars may give an object with the sprite inside
                let value = v.as_str().or_else(|| v.get("sprite").and_then(Value::as_str)).or_else(|| v.get("texture").and_then(Value::as_str));
                if let Some(value) = value {
                    textures.insert(k.clone(), value.to_string());
                }
            }
        }
        if let Some(e) = json.get("elements") {
            elements = Some(e.clone());
        }
        let out = (textures, elements);
        self.models.insert(name, out.clone());
        out
    }

    fn apply(&mut self, apply: &Value, out: &mut Vec<Quad>) {
        let Some(model) = apply.get("model").and_then(Value::as_str) else { return };
        let (textures, elements) = self.model(model, 0);
        let Some(Value::Array(elements)) = elements else { return };
        let turn = |k: &str| apply.get(k).and_then(Value::as_f64).unwrap_or(0.0) as f32;
        let turns = [('x', turn("x")), ('y', turn("y"))];
        for e in &elements {
            let (a, b) = (vec3(e.get("from")), vec3(e.get("to")));
            let Some(faces) = e.get("faces").and_then(Value::as_object) else { continue };
            for (face, fd) in faces {
                let Some(&(_, dir)) = DIRS.iter().find(|d| d.0 == face) else { continue };
                let mut vs = corners(face, a, b);
                let mut normal = [dir[0] as f32, dir[1] as f32, dir[2] as f32];
                let u = match fd.get("uv").and_then(Value::as_array) {
                    Some(u) if u.len() == 4 => [0, 1, 2, 3].map(|i| u[i].as_f64().unwrap_or(0.0) as f32),
                    _ => default_uv(face, a, b),
                };
                let mut uv = [[u[0], u[1]], [u[0], u[3]], [u[2], u[3]], [u[2], u[1]]];
                let k = (fd.get("rotation").and_then(Value::as_u64).unwrap_or(0) / 90) as usize;
                uv.rotate_left(k % 4);
                if let Some(r) = e.get("rotation") {
                    if let (Some(axis), Some(angle)) = (r.get("axis").and_then(Value::as_str).and_then(|a| a.chars().next()), r.get("angle").and_then(Value::as_f64)) {
                        let o = vec3(r.get("origin"));
                        let rescale = r.get("rescale").and_then(Value::as_bool).unwrap_or(false);
                        let s = 1.0 / (angle as f32).to_radians().cos();
                        for v in &mut vs {
                            let turned = rotate([v[0] - o[0], v[1] - o[1], v[2] - o[2]], axis, angle as f32);
                            *v = [0, 1, 2].map(|i| {
                                let k = if rescale && "xyz".as_bytes()[i] as char != axis { s } else { 1.0 };
                                turned[i] * k + o[i]
                            });
                        }
                        normal = rotate(normal, axis, angle as f32);
                    }
                }
                let mut cull = fd.get("cullface").and_then(Value::as_str).and_then(|c| DIRS.iter().find(|d| d.0 == c)).map(|d| d.1);
                for (axis, degrees) in turns {
                    if degrees == 0.0 {
                        continue;
                    }
                    for v in &mut vs {
                        let t = rotate([v[0] - 8.0, v[1] - 8.0, v[2] - 8.0], axis, -degrees);
                        *v = [t[0] + 8.0, t[1] + 8.0, t[2] + 8.0];
                    }
                    normal = rotate(normal, axis, -degrees);
                    cull = cull.map(|c| rotate([c[0] as f32, c[1] as f32, c[2] as f32], axis, -degrees).map(|v| v.round() as i32));
                }
                let mut reference = fd.get("texture").and_then(Value::as_str).unwrap_or("").to_string();
                for _ in 0..9 {
                    let Some(key) = reference.strip_prefix('#') else { break };
                    reference = textures.get(key).cloned().unwrap_or_default();
                }
                out.push(Quad {
                    v: vs.map(|v| v.map(|c| c / 16.0)),
                    uv: uv.map(|c| c.map(|c| c / 16.0)),
                    tex: self.texture(&reference),
                    normal,
                    cull,
                    tint: fd.get("tintindex").and_then(Value::as_i64).unwrap_or(-1) >= 0,
                });
            }
        }
    }

    /// The variants a block state can look like (one is picked per position); empty when the jar doesn't know it.
    pub fn block(&mut self, state: &str) -> Vec<Vec<Quad>> {
        let (name, p) = props(state);
        let Some(json) = self.json(&format!("blockstates/{name}.json")) else { return Vec::new() };
        let mut alternatives: Vec<Vec<Value>> = Vec::new();
        if let Some(variants) = json.get("variants").and_then(Value::as_object) {
            let found = variants.iter().find(|(k, _)| k.split(',').filter(|x| !x.is_empty()).all(|x| x.split_once('=').is_some_and(|(k, v)| p.get(k) == Some(&v))));
            if let Some((_, v)) = found {
                alternatives = match v {
                    Value::Array(a) => a.iter().map(|m| vec![m.clone()]).collect(),
                    m => vec![vec![m.clone()]],
                };
            }
        } else if let Some(parts) = json.get("multipart").and_then(Value::as_array) {
            let one = parts
                .iter()
                .filter(|part| part.get("when").is_none_or(|w| matches(w, &p)))
                .filter_map(|part| part.get("apply"))
                .map(|a| a.as_array().and_then(|a| a.first()).unwrap_or(a).clone())
                .collect();
            alternatives.push(one);
        }
        alternatives
            .into_iter()
            .map(|models| {
                let mut quads = Vec::new();
                for m in &models {
                    self.apply(m, &mut quads);
                }
                quads
            })
            .collect()
    }
}
