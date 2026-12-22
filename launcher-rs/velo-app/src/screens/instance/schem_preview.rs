//! Preview pictures of schematic files, drawn from their blocks: Velo's `.veloschem`, Litematica's `.litematic` (its own
//! saved picture first, when it has one) and WorldEdit's `.schem`. An isometric view with a flat colour per block.

use std::cell::Cell;
use std::collections::HashMap;
use std::io::Read;
use std::path::Path;
use std::rc::Rc;
use velo_core::world::nbt::{self, Compound, Tag};
use velo_ui::prelude::*;
use velo_ui::scene3d::view::sub_scene;
use velo_ui::scene3d::{Material, Mesh, Scene3D, Texture, Transform};

pub const WIDTH: usize = 480;
pub const HEIGHT: usize = 300;
/// Past this many blocks a side only every n-th block is looked at.
const MAX_SIDE: usize = 96;
/// Bigger than any build worth a picture; keeps a broken or hostile file from eating the memory.
const MAX_BLOCKS: usize = 8_000_000;
const MAX_FILE: u64 = 32 * 1024 * 1024;

type Color = [u8; 4];

/// A build as colours: `cells[(y * sz + z) * sx + x]`, None for air.
struct Voxels {
    sx: usize,
    sy: usize,
    sz: usize,
    cells: Vec<Option<Color>>,
    /// the build's real size, block count and materials (the cells above may only be every n-th block)
    size: (usize, usize, usize),
    blocks: usize,
    materials: Vec<(String, usize)>,
}

impl Voxels {
    /// Counts what a build is made of: `get` gives the palette index of a block, `names` the palette.
    fn counted(mut self, names: &[String], get: impl Fn(usize, usize, usize) -> Option<usize>) -> Voxels {
        let (sx, sy, sz) = self.size;
        let mut counts = vec![0usize; names.len()];
        for y in 0..sy {
            for z in 0..sz {
                for x in 0..sx {
                    if let Some(n) = get(x, y, z).and_then(|i| counts.get_mut(i)) {
                        *n += 1;
                    }
                }
            }
        }
        let mut materials: HashMap<String, usize> = HashMap::new();
        for (name, count) in names.iter().zip(counts) {
            if count > 0 && color_of(name).is_some() {
                *materials.entry(pretty(name)).or_default() += count;
            }
        }
        self.blocks = materials.values().sum();
        self.materials = materials.into_iter().collect();
        self.materials.sort_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
        self
    }

    fn sampled(sx: usize, sy: usize, sz: usize, get: impl Fn(usize, usize, usize) -> Option<Color>) -> Option<Voxels> {
        if sx == 0 || sy == 0 || sz == 0 {
            return None;
        }
        let step = sx.max(sy).max(sz).div_ceil(MAX_SIDE).max(1);
        let (w, h, d) = (sx.div_ceil(step), sy.div_ceil(step), sz.div_ceil(step));
        let mut cells = vec![None; w * h * d];
        for y in 0..h {
            for z in 0..d {
                for x in 0..w {
                    cells[(y * d + z) * w + x] = get((x * step).min(sx - 1), (y * step).min(sy - 1), (z * step).min(sz - 1));
                }
            }
        }
        Some(Voxels { sx: w, sy: h, sz: d, cells, size: (sx, sy, sz), blocks: 0, materials: Vec::new() })
    }

    fn at(&self, x: usize, y: usize, z: usize) -> Option<Color> {
        if x >= self.sx || y >= self.sy || z >= self.sz {
            return None;
        }
        self.cells[(y * self.sz + z) * self.sx + x]
    }
}

/// The picture of a schematic file, None when it can't be read.
pub fn of(file: &Path) -> Option<Image> {
    if std::fs::metadata(file).ok()?.len() > MAX_FILE {
        return None;
    }
    let name = file.file_name()?.to_string_lossy().to_lowercase();
    if name.ends_with(".litematic") {
        let root = nbt::read_gzip_compound(std::fs::File::open(file).ok()?).ok()?;
        return litematic_picture(&root).or_else(|| draw(&litematic(&root)?));
    }
    draw(&read(file)?)
}

fn read(file: &Path) -> Option<Voxels> {
    if std::fs::metadata(file).ok()?.len() > MAX_FILE {
        return None;
    }
    let name = file.file_name()?.to_string_lossy().to_lowercase();
    if name.ends_with(".veloschem") {
        return velo(file);
    }
    let root = nbt::read_gzip_compound(std::fs::File::open(file).ok()?).ok()?;
    if name.ends_with(".litematic") {
        litematic(&root)
    } else {
        sponge(&root)
    }
}

// ---- the 3D view ----

/// A build ready to be turned around: its surface as a mesh, and what it is made of.
pub struct Model {
    mesh: Mesh,
    colors: Vec<Color>,
    radius: f64,
    pub size: (usize, usize, usize),
    pub blocks: usize,
    /// (block name, how many), most used first
    pub materials: Vec<(String, usize)>,
}

/// Reads a schematic for the 3D view (slow for big builds: call off the interface thread).
pub fn model(file: &Path) -> Option<Model> {
    let v = read(file)?;
    let mut colors: Vec<Color> = Vec::new();
    // one corner list per face: the corners of a unit cube going round, seen from outside
    const CORNERS: [[f32; 3]; 8] = [[0., 0., 0.], [1., 0., 0.], [1., 1., 0.], [0., 1., 0.], [0., 0., 1.], [1., 0., 1.], [1., 1., 1.], [0., 1., 1.]];
    // (corners, step to the neighbour in blocks, shade): front, back, left, right, top, bottom in mesh space (y down, z flipped)
    const FACES: [([usize; 4], [isize; 3], f64); 6] = [
        ([3, 2, 1, 0], [0, 0, 1], 0.84),
        ([6, 7, 4, 5], [0, 0, -1], 0.72),
        ([7, 3, 0, 4], [-1, 0, 0], 0.62),
        ([2, 6, 5, 1], [1, 0, 0], 0.68),
        ([0, 1, 5, 4], [0, 1, 0], 1.0),
        ([7, 6, 2, 3], [0, -1, 0], 0.5),
    ];
    let mut quads: Vec<(usize, [usize; 3], usize)> = Vec::new();
    for y in 0..v.sy {
        for z in 0..v.sz {
            for x in 0..v.sx {
                let Some(color) = v.at(x, y, z) else { continue };
                let index = colors.iter().position(|c| *c == color).unwrap_or_else(|| {
                    colors.push(color);
                    colors.len() - 1
                });
                for (face, (_, step, _)) in FACES.iter().enumerate() {
                    let next = v.at(x.wrapping_add_signed(step[0]), y.wrapping_add_signed(step[1]), z.wrapping_add_signed(step[2]));
                    // see-through blocks don't hide what is behind them
                    if !next.is_some_and(|n| n[3] == 255 || n == color) {
                        quads.push((face, [x, y, z], index));
                    }
                }
            }
        }
    }
    if quads.is_empty() {
        return None;
    }
    let mut mesh = Mesh::new();
    let n = colors.len() as f32;
    for i in 0..colors.len() {
        for face in 0..FACES.len() {
            mesh.tex_coords.extend([(i as f32 + 0.5) / n, (face as f32 + 0.5) / FACES.len() as f32]);
        }
    }
    let half = [v.sx as f32 / 2.0, v.sy as f32 / 2.0, v.sz as f32 / 2.0];
    for (face, [x, y, z], color) in quads {
        let first = (mesh.points.len() / 3) as i32;
        let at = [x as f32 - half[0], half[1] - y as f32 - 1.0, half[2] - z as f32 - 1.0];
        for corner in FACES[face].0 {
            mesh.points.extend((0..3).map(|k| at[k] + CORNERS[corner][k]));
        }
        let tex = (color * FACES.len() + face) as i32;
        for p in [0, 1, 2, 0, 2, 3] {
            mesh.faces.extend([first + p, tex]);
        }
        mesh.smoothing.extend([0, 0]);
    }
    let shaded: Vec<Color> = FACES
        .iter()
        .flat_map(|(_, _, shade)| colors.iter().map(move |c| {
            let lit = |k: usize| (f64::from(c[k]) * shade * 1.08).min(255.0) as u8;
            [lit(0), lit(1), lit(2), 255]
        }))
        .collect();
    let radius = 0.5 * ((v.sx * v.sx + v.sy * v.sy + v.sz * v.sz) as f64).sqrt();
    Some(Model { mesh, colors: shaded, radius, size: v.size, blocks: v.blocks, materials: v.materials })
}

/// The build in the middle of its box: drag to turn it, scroll to come closer.
pub fn viewer(ui: &mut Ui, model: Model) -> NodeId {
    let mut scene = Scene3D::new();
    let width = model.colors.len() / 6;
    let pixels: Vec<u32> = model.colors.iter().map(|c| u32::from_be_bytes([c[3], c[0], c[1], c[2]])).collect();
    let palette = Texture::from_argb(width, 6, &pixels);
    let mesh = scene.add_mesh(model.mesh);
    let material = scene.add_material(Material { diffuse_map: Some(palette), ..Default::default() });
    let build = scene.mesh_view(mesh, material);
    let rig = scene.group();
    scene.add_child(rig, build);
    let turn = |angle: f64, axis: [f64; 3]| Transform::Rotate { angle, pivot: [0.0; 3], axis };
    let (start_yaw, start_pitch) = (-38.0, 28.0);
    let pitch = scene.add_transform(rig, turn(start_pitch, [1.0, 0.0, 0.0]));
    let yaw = scene.add_transform(rig, turn(start_yaw, [0.0, 1.0, 0.0]));
    let home = model.radius.max(2.0) * 4.1;
    let camera = scene.camera(30.0, 0.1, home * 6.0);
    scene.set_translate_z(camera, -home);
    let light = scene.ambient_light(Rgba::WHITE);
    let root = scene.group();
    scene.add_children(root, &[rig, camera, light]);
    let view = sub_scene(ui, scene, root, camera);
    let wrapper = view.wrapper();
    ui.set_pick_on_bounds(wrapper, true);
    ui.set_cursor(wrapper, Cursor::Hand);
    let angles = Rc::new(Cell::new((start_yaw, start_pitch)));
    let last = Rc::new(Cell::new((0.0, 0.0)));
    let l = last.clone();
    ui.on_mouse_pressed(wrapper, move |_, e| l.set((e.scene_x, e.scene_y)));
    let v = view.clone();
    ui.on_mouse_dragged(wrapper, move |ui, e| {
        let (x, y) = last.replace((e.scene_x, e.scene_y));
        let (a, b) = angles.get();
        let now = (a + (e.scene_x - x) * 0.5, (b + (e.scene_y - y) * 0.4).clamp(-10.0, 89.0));
        angles.set(now);
        v.update(ui, |s| {
            s.set_transform(yaw, turn(now.0, [0.0, 1.0, 0.0]));
            s.set_transform(pitch, turn(now.1, [1.0, 0.0, 0.0]));
        });
    });
    let distance = Rc::new(Cell::new(home));
    ui.add_event_handler(wrapper, EventType::Scroll, move |ui, e| {
        distance.set((distance.get() - e.delta_y.signum() * home * 0.08).clamp(home * 0.35, home * 1.8));
        view.update(ui, |s| s.set_translate_z(camera, -distance.get()));
        e.consume();
    });
    wrapper
}

// ---- reading ----

fn velo(file: &Path) -> Option<Voxels> {
    let mut input = std::io::BufReader::new(flate2::read::GzDecoder::new(std::fs::File::open(file).ok()?));
    fn bytes(input: &mut impl Read, n: usize) -> Option<Vec<u8>> {
        let mut out = vec![0; n];
        input.read_exact(&mut out).ok()?;
        Some(out)
    }
    fn int(input: &mut impl Read) -> Option<usize> {
        usize::try_from(i32::from_be_bytes(bytes(input, 4)?.try_into().ok()?)).ok()
    }
    // the magic is a Java writeUTF (2-byte length), then the version, name, time, size, palette and one index per block
    let magic = u16::from_be_bytes(bytes(&mut input, 2)?.try_into().ok()?);
    bytes(&mut input, usize::from(magic))?;
    int(&mut input)?;
    let name = int(&mut input)?.min(65536);
    bytes(&mut input, name)?;
    bytes(&mut input, 8)?;
    let (sx, sy, sz) = (int(&mut input)?, int(&mut input)?, int(&mut input)?);
    let total = sx.checked_mul(sy)?.checked_mul(sz).filter(|t| *t <= MAX_BLOCKS)?;
    let entries = int(&mut input)?;
    if entries > 100_000 {
        return None;
    }
    let mut names = Vec::with_capacity(entries);
    for _ in 0..entries {
        let length = int(&mut input)?.min(65536);
        names.push(String::from_utf8_lossy(&bytes(&mut input, length)?).into_owned());
    }
    let palette: Vec<Option<Color>> = names.iter().map(|n| color_of(n)).collect();
    let raw = bytes(&mut input, total.checked_mul(4)?)?;
    let indices: Vec<u32> = raw.chunks_exact(4).map(|c| u32::from_be_bytes([c[0], c[1], c[2], c[3]])).collect();
    let index = |x: usize, y: usize, z: usize| indices[(x * sy + y) * sz + z] as usize;
    Some(Voxels::sampled(sx, sy, sz, |x, y, z| palette.get(index(x, y, z)).copied().flatten())?.counted(&names, |x, y, z| Some(index(x, y, z))))
}

fn compound<'a>(of: &'a Compound, key: &str) -> Option<&'a Compound> {
    match of.get(key) {
        Some(Tag::Compound(c)) => Some(c),
        _ => None,
    }
}

fn number(of: &Compound, key: &str) -> Option<i64> {
    match of.get(key)? {
        Tag::Byte(v) => Some(i64::from(*v)),
        Tag::Short(v) => Some(i64::from(*v)),
        Tag::Int(v) => Some(i64::from(*v)),
        Tag::Long(v) => Some(*v),
        _ => None,
    }
}

/// Litematica stores a square picture with the file when the player saved it from the game.
fn litematic_picture(root: &Compound) -> Option<Image> {
    let Some(Tag::IntArray(pixels)) = compound(root, "Metadata")?.get("PreviewImageData") else { return None };
    let side = (pixels.len() as f64).sqrt() as usize;
    if side == 0 || side * side != pixels.len() || side > 1024 {
        return None;
    }
    let rgba: Vec<u8> = pixels.iter().flat_map(|p| [(*p >> 16) as u8, (*p >> 8) as u8, *p as u8, (*p >> 24) as u8]).collect();
    Image::from_rgba(side as u32, side as u32, &rgba)
}

/// The biggest region of a litematic.
fn litematic(root: &Compound) -> Option<Voxels> {
    let regions = compound(root, "Regions")?;
    let mut best: Option<(usize, &Compound, (usize, usize, usize))> = None;
    for tag in regions.values() {
        let Tag::Compound(region) = tag else { continue };
        let size = compound(region, "Size")?;
        let side = |k: &str| number(size, k).map(|v| v.unsigned_abs() as usize);
        let dims = (side("x")?, side("y")?, side("z")?);
        let total = dims.0.saturating_mul(dims.1).saturating_mul(dims.2);
        if total <= MAX_BLOCKS && best.is_none_or(|(t, ..)| total > t) {
            best = Some((total, region, dims));
        }
    }
    let (total, region, (sx, sy, sz)) = best?;
    let Some(Tag::List(states)) = region.get("BlockStatePalette") else { return None };
    let names: Vec<String> = states
        .iter()
        .map(|s| match s {
            Tag::Compound(c) => match c.get("Name") {
                Some(Tag::String(name)) => name.to_string(),
                _ => "air".into(),
            },
            _ => "air".into(),
        })
        .collect();
    let palette: Vec<Option<Color>> = names.iter().map(|n| color_of(n)).collect();
    let Some(Tag::LongArray(longs)) = region.get("BlockStates") else { return None };
    // tightly packed, entries may cross from one long into the next
    let bits = (usize::BITS - (palette.len().max(1) - 1).leading_zeros()).max(2) as usize;
    if longs.len() < (total * bits).div_ceil(64) {
        return None;
    }
    let mask = (1u64 << bits) - 1;
    let index = |i: usize| {
        let bit = i * bits;
        let (word, offset) = (bit / 64, bit % 64);
        let mut value = (longs[word] as u64) >> offset;
        if offset + bits > 64 {
            value |= (longs[word + 1] as u64) << (64 - offset);
        }
        (value & mask) as usize
    };
    let at = |x: usize, y: usize, z: usize| index((y * sz + z) * sx + x);
    Some(Voxels::sampled(sx, sy, sz, |x, y, z| palette.get(at(x, y, z)).copied().flatten())?.counted(&names, |x, y, z| Some(at(x, y, z))))
}

/// Sponge schematics (WorldEdit), versions 2 and 3.
fn sponge(root: &Compound) -> Option<Voxels> {
    let body = compound(root, "Schematic").unwrap_or(root);
    let side = |k: &str| number(body, k).map(|v| usize::from(v as u16));
    let (sx, sy, sz) = (side("Width")?, side("Height")?, side("Length")?);
    let total = sx.checked_mul(sy)?.checked_mul(sz).filter(|t| *t <= MAX_BLOCKS)?;
    let blocks = compound(body, "Blocks");
    let names = compound(blocks.unwrap_or(body), "Palette")?;
    let data = match blocks.map_or_else(|| body.get("BlockData"), |b| b.get("Data")) {
        Some(Tag::ByteArray(data)) => data,
        _ => return None,
    };
    let palette: HashMap<u32, Option<Color>> = names.iter().filter_map(|(name, id)| match id {
        Tag::Int(id) => Some((*id as u32, color_of(name))),
        _ => None,
    }).collect();
    let mut indices = Vec::with_capacity(total);
    let (mut value, mut shift) = (0u32, 0);
    for byte in data {
        value |= u32::from(byte & 0x7f) << shift;
        if byte & 0x80 != 0 {
            shift = (shift + 7).min(28);
        } else {
            indices.push(value);
            (value, shift) = (0, 0);
        }
    }
    if indices.len() < total {
        return None;
    }
    let ids: HashMap<u32, usize> = names.iter().enumerate().filter_map(|(i, (_, id))| match id {
        Tag::Int(id) => Some((*id as u32, i)),
        _ => None,
    }).collect();
    let words: Vec<String> = names.iter().map(|(name, _)| name.to_string()).collect();
    let at = |x: usize, y: usize, z: usize| indices[x + z * sx + y * sx * sz];
    Some(Voxels::sampled(sx, sy, sz, |x, y, z| palette.get(&at(x, y, z)).copied().flatten())?.counted(&words, |x, y, z| ids.get(&at(x, y, z)).copied()))
}

// ---- colours ----

/// "minecraft:red_concrete[..]" as "Red concrete".
fn pretty(state: &str) -> String {
    let name = state.split('[').next().unwrap_or(state);
    let name = name.split_once(':').map_or(name, |(_, n)| n).replace('_', " ");
    let mut chars = name.chars();
    chars.next().map(|c| c.to_uppercase().collect::<String>() + chars.as_str()).unwrap_or_default()
}

fn color_of(state: &str) -> Option<Color> {
    let name = state.split('[').next().unwrap_or(state);
    let name = name.split_once(':').map_or(name, |(_, n)| n);
    if matches!(name, "air" | "cave_air" | "void_air" | "structure_void" | "barrier" | "light") {
        return None;
    }
    let dyed = ["wool", "concrete", "terracotta", "stained_glass", "carpet", "shulker_box", "glazed", "candle", "banner", "bed"]
        .iter()
        .any(|k| name.contains(k));
    if dyed {
        const DYES: [(&str, [u8; 3]); 16] = [
            ("light_blue", [58, 175, 217]), ("light_gray", [142, 142, 134]), ("white", [230, 232, 232]), ("orange", [240, 118, 19]),
            ("magenta", [190, 68, 180]), ("yellow", [248, 198, 39]), ("lime", [112, 185, 25]), ("pink", [238, 141, 172]),
            ("gray", [68, 73, 78]), ("cyan", [21, 137, 145]), ("purple", [121, 42, 172]), ("blue", [53, 57, 157]),
            ("brown", [114, 71, 40]), ("green", [84, 109, 27]), ("red", [170, 40, 35]), ("black", [28, 28, 33]),
        ];
        if let Some((_, c)) = DYES.iter().find(|(d, _)| name.starts_with(d)) {
            return Some([c[0], c[1], c[2], 255]);
        }
    }
    // first match wins: the narrower words come first
    const COLORS: [(&str, [u8; 4]); 50] = [
        ("water", [55, 105, 220, 150]), ("lava", [232, 112, 28, 255]), ("glass", [180, 220, 235, 110]), ("slime", [115, 190, 90, 190]),
        ("honey", [232, 162, 40, 210]), ("redstone", [188, 34, 24, 255]), ("repeater", [170, 150, 145, 255]), ("comparator", [178, 152, 145, 255]),
        ("observer", [98, 96, 96, 255]), ("piston", [166, 140, 94, 255]), ("hopper", [76, 76, 82, 255]), ("dispenser", [112, 112, 112, 255]),
        ("dropper", [118, 118, 118, 255]), ("chest", [166, 116, 48, 255]), ("barrel", [140, 102, 58, 255]), ("rail", [130, 112, 90, 255]),
        ("torch", [252, 205, 90, 255]), ("lantern", [244, 190, 90, 255]), ("grass_block", [96, 148, 60, 255]), ("leaves", [62, 118, 46, 255]),
        ("kelp", [86, 130, 50, 255]), ("melon", [128, 168, 42, 255]), ("pumpkin", [214, 124, 24, 255]), ("bamboo", [128, 160, 52, 255]),
        ("cactus", [88, 128, 44, 255]), ("petal", [232, 150, 200, 255]), ("flower", [232, 170, 90, 255]), ("deepslate", [78, 78, 84, 255]),
        ("blackstone", [48, 42, 50, 255]), ("obsidian", [32, 22, 46, 255]), ("netherite", [66, 60, 62, 255]), ("nether", [112, 42, 42, 255]),
        ("end_stone", [220, 224, 164, 255]), ("quartz", [234, 229, 220, 255]), ("iron", [214, 214, 214, 255]), ("gold", [245, 206, 62, 255]),
        ("diamond", [96, 220, 214, 255]), ("emerald", [42, 198, 92, 255]), ("copper", [192, 108, 80, 255]), ("prismarine", [98, 162, 150, 255]),
        ("sandstone", [216, 202, 154, 255]), ("sand", [219, 208, 162, 255]), ("spruce", [112, 82, 50, 255]), ("birch", [196, 178, 124, 255]),
        ("dark_oak", [70, 46, 24, 255]), ("oak", [160, 128, 78, 255]), ("dirt", [134, 96, 66, 255]), ("brick", [150, 98, 84, 255]),
        ("cobble", [118, 118, 118, 255]), ("stone", [128, 128, 130, 255]),
    ];
    Some(COLORS.iter().find(|(k, _)| name.contains(k)).map_or([150, 140, 130, 255], |(_, c)| *c))
}

// ---- drawing ----

struct Canvas(Vec<u8>);

impl Canvas {
    /// A filled convex quad, blended over what is there.
    fn quad(&mut self, p: [(f64, f64); 4], c: Color, shade: f64) {
        let top = p.iter().map(|p| p.1).fold(f64::MAX, f64::min).floor().max(0.0) as usize;
        let bottom = p.iter().map(|p| p.1).fold(f64::MIN, f64::max).ceil().min(HEIGHT as f64) as usize;
        let rgb = [c[0], c[1], c[2]].map(|v| (f64::from(v) * shade).min(255.0));
        let alpha = f64::from(c[3]) / 255.0;
        for row in top..bottom {
            let y = row as f64 + 0.5;
            let (mut left, mut right) = (f64::MAX, f64::MIN);
            for i in 0..4 {
                let (a, b) = (p[i], p[(i + 1) % 4]);
                if (a.1 <= y && b.1 > y) || (b.1 <= y && a.1 > y) {
                    let x = a.0 + (y - a.1) / (b.1 - a.1) * (b.0 - a.0);
                    left = left.min(x);
                    right = right.max(x);
                }
            }
            if left > right {
                continue;
            }
            let from = (left - 0.35).round().max(0.0) as usize;
            let to = (right + 0.35).round().min(WIDTH as f64).max(0.0) as usize;
            for column in from..to {
                let at = (row * WIDTH + column) * 4;
                let below = f64::from(self.0[at + 3]) / 255.0;
                let out = alpha + below * (1.0 - alpha);
                for k in 0..3 {
                    self.0[at + k] = ((rgb[k] * alpha + f64::from(self.0[at + k]) * below * (1.0 - alpha)) / out.max(0.001)) as u8;
                }
                self.0[at + 3] = (out * 255.0) as u8;
            }
        }
    }
}

fn draw(v: &Voxels) -> Option<Image> {
    // one block: 2u wide on screen, its top u high, its sides u high
    let span_x = (v.sx + v.sz) as f64;
    let span_y = (v.sx + v.sz) as f64 / 2.0 + v.sy as f64;
    let u = ((WIDTH as f64 - 24.0) / span_x).min((HEIGHT as f64 - 24.0) / span_y).min(22.0);
    let origin_x = (WIDTH as f64 - span_x * u) / 2.0 + v.sz as f64 * u;
    let origin_y = (HEIGHT as f64 - span_y * u) / 2.0 + v.sy as f64 * u;
    let project = |x: f64, y: f64, z: f64| (origin_x + (x - z) * u, origin_y + (x + z) * u / 2.0 - y * u);
    let mut canvas = Canvas(vec![0; WIDTH * HEIGHT * 4]);
    let mut any = false;
    // far to near: lower first, then the back rows
    for y in 0..v.sy {
        for sum in 0..(v.sx + v.sz - 1) {
            for x in 0..v.sx.min(sum + 1) {
                let z = sum - x;
                let Some(color) = v.at(x, y, z) else { continue };
                any = true;
                let hidden = |n: Option<Color>| n.is_some_and(|n| n[3] == 255);
                let (fx, fy, fz) = (x as f64, y as f64, z as f64);
                let (x1, y1, z1) = (fx + 1.0, fy + 1.0, fz + 1.0);
                if !hidden(v.at(x, y + 1, z)) {
                    canvas.quad([project(fx, y1, fz), project(x1, y1, fz), project(x1, y1, z1), project(fx, y1, z1)], color, 1.12);
                }
                if !hidden(v.at(x, y, z + 1)) {
                    canvas.quad([project(fx, y1, z1), project(x1, y1, z1), project(x1, fy, z1), project(fx, fy, z1)], color, 0.84);
                }
                if !hidden(v.at(x + 1, y, z)) {
                    canvas.quad([project(x1, y1, z1), project(x1, y1, fz), project(x1, fy, fz), project(x1, fy, z1)], color, 0.66);
                }
            }
        }
    }
    any.then(|| Image::from_rgba(WIDTH as u32, HEIGHT as u32, &canvas.0)).flatten()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn dyes_and_air() {
        assert_eq!(color_of("minecraft:air"), None);
        assert_eq!(color_of("minecraft:light_gray_wool").map(|c| c[0]), Some(142));
        assert_eq!(color_of("minecraft:oak_stairs[facing=north]").map(|c| c[0]), Some(160));
    }

    #[test]
    fn draws_a_block() {
        let v = Voxels::sampled(2, 2, 2, |_, _, _| Some([200, 100, 50, 255])).unwrap();
        assert!(draw(&v).is_some());
    }
}
