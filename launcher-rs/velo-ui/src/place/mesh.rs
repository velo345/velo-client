//! A scene turned into triangles for the GPU: the visible faces of the near blocks with smooth light, the coarse land
//! further out and the water. Every vertex knows its block and when that block arrives in the build-up animation.

use super::assets::{props, Assets, Quad, GRID};
use super::scene::{Atmosphere, Scene, FAR, FAR_START, HEIGHT, NO_HEIGHT, SIZE};

/// One vertex, the layout the shaders read.
#[repr(C)]
#[derive(Clone, Copy)]
pub struct Vertex {
    pub pos: [f32; 3],
    pub uv: [f32; 2],
    /// colour (tint, occlusion and sky light) and block light
    pub color: [u8; 4],
    pub normal: [i8; 4],
    /// the block's middle in half blocks, and its arrival time in milliseconds
    pub cell: [i16; 4],
}

/// What only the GPU needs: taken by the upload, so that it isn't held twice (RAM and VRAM).
#[derive(Default)]
pub struct Geometry {
    /// four vertices per quad
    pub solid: Vec<Vertex>,
    /// Faces hidden inside the finished place; drawn only while it builds up.
    pub inner: Vec<Vertex>,
    pub water: Vec<Vertex>,
    /// glass and ice: blended over the rest
    pub glass: Vec<Vertex>,
    pub atlas: Vec<u8>,
    pub water_tex: Option<(usize, usize, Vec<u8>)>,
    pub cloud_tex: Option<(usize, usize, Vec<u8>)>,
}

pub struct PlaceMesh {
    /// Tells meshes apart for the GPU buffers.
    pub id: u64,
    pub geometry: std::sync::Mutex<Geometry>,
    /// full blocks, y * 96 * 96 + z * 96 + x: what the camera must not go through
    pub full: Vec<bool>,
    /// How high each cell can be stood on (sixteenths, 0 = not at all).
    pub top: Vec<u8>,
    pub spot: [f32; 3],
    pub yaw: f32,
    pub time: u32,
    pub look: Option<Atmosphere>,
    pub dimension: super::scene::Dimension,
    /// when the last block has arrived (seconds)
    pub built_after: f32,
}

struct Info {
    name: String,
    air: bool,
    water: bool,
    full: bool,
    leaf: bool,
    q: Vec<Vec<Quad>>,
}

/// What is seen through: drawn blended, and without the faces between two of the same kind (as the game does).
fn glassy(name: &str) -> bool {
    name.contains("glass") || matches!(name, "ice" | "frosted_ice" | "slime_block" | "honey_block")
}

#[derive(Clone, Copy)]
enum Tint {
    Grass,
    Foliage,
    Dry,
    Water,
    Fixed(u32),
}

fn tint_kind(name: &str) -> Tint {
    match name {
        "spruce_leaves" => Tint::Fixed(0x619961),
        "birch_leaves" => Tint::Fixed(0x80A755),
        "lily_pad" => Tint::Fixed(0x208030),
        "oak_leaves" | "jungle_leaves" | "acacia_leaves" | "dark_oak_leaves" | "mangrove_leaves" | "vine" => Tint::Foliage,
        "leaf_litter" => Tint::Dry,
        n if n.contains("water") => Tint::Water,
        n if ["cherry", "azalea", "pale_"].iter().any(|k| n.contains(k)) => Tint::Fixed(0xFFFFFF),
        _ => Tint::Grass,
    }
}

const PLANTS: [&str; 14] = ["short_grass", "tall_grass", "fern", "large_fern", "dandelion", "poppy", "azure_bluet", "oxeye_daisy", "cornflower", "allium", "sunflower", "bush", "firefly_bush", "sweet_berry_bush"];

fn rgb(c: u32) -> [f32; 3] {
    [(c >> 16 & 255) as f32 / 255.0, (c >> 8 & 255) as f32 / 255.0, (c & 255) as f32 / 255.0]
}

fn hash(x: i32, y: i32, z: i32) -> u32 {
    let mut h = (x as u32).wrapping_mul(0x8DA6B343) ^ (y as u32).wrapping_mul(0xD8163841) ^ (z as u32).wrapping_mul(0xCB1AB31F);
    h ^= h >> 13;
    h = h.wrapping_mul(0x85EBCA6B);
    h ^ (h >> 16)
}

struct Out {
    spot: [f32; 3],
    solid: Vec<Vertex>,
    latest: i16,
}

impl Out {
    /// When the block at this middle (in blocks) arrives: ground first, spreading out from the player.
    fn arrival(&self, c: [f32; 3]) -> i16 {
        let d = ((c[0] - self.spot[0]).powi(2) + (c[2] - self.spot[2]).powi(2)).sqrt();
        let up = (c[1] - self.spot[1]).clamp(-8.0, 24.0);
        let jitter = (hash(c[0] as i32, c[1] as i32, c[2] as i32) % 1000) as f32 / 1000.0;
        let near = d.min(56.0) * 0.04 + (d - 56.0).max(0.0) * 0.004;
        ((near + (up + 8.0) * 0.022 + jitter * 0.14) * 1000.0).min(30000.0) as i16
    }

    fn quad(&mut self, v: &[[f32; 3]; 4], uv: &[[f32; 2]; 4], tex: u16, normal: [f32; 3], color: &[[u8; 4]; 4], centre: [f32; 3]) {
        let delay = self.arrival(centre);
        self.latest = self.latest.max(delay);
        let cell = [(centre[0] * 2.0) as i16, (centre[1] * 2.0) as i16, (centre[2] * 2.0) as i16, delay];
        let (tx, ty) = ((tex as usize % GRID) as f32, (tex as usize / GRID) as f32);
        let n = [(normal[0] * 127.0) as i8, (normal[1] * 127.0) as i8, (normal[2] * 127.0) as i8, 0];
        // plants are lit like the ground they stand on
        let n = if normal[0].abs() > 0.1 && normal[2].abs() > 0.1 { [0, 127, 0, 0] } else { n };
        for i in 0..4 {
            let inside = |v: f32| v.clamp(0.002, 0.998);
            let uv = [(tx + inside(uv[i][0])) / GRID as f32, (ty + inside(uv[i][1])) / GRID as f32];
            self.solid.push(Vertex { pos: v[i], uv, color: color[i], normal: n, cell });
        }
    }
}

fn byte(v: f32) -> u8 {
    (v.clamp(0.0, 1.0) * 255.0 + 0.5) as u8
}

/// Where figures stand, right and forward of the spot: you, then the two beside you.
pub const STAGE: [(f32, f32); 3] = [(0.0, 0.0), (-1.75, 0.7), (1.6, 0.5)];

/// Clears what would hide the figures: blocks above the ground around the camera and on the way from it to where
/// they stand. Only the copy drawn here changes.
fn cut_view(scene: &mut Scene, yaw: f32, air: u16) {
    let yaw = yaw.to_radians();
    let (f, r) = ([-yaw.sin(), yaw.cos()], [-yaw.cos(), -yaw.sin()]);
    let spot = scene.spot;
    let at = |right: f32, forward: f32, up: f32| [spot[0] + f[0] * forward + r[0] * right, spot[1] + up, spot[2] + f[1] * forward + r[1] * right];
    let eye = at(-1.5, -6.2, 1.55);
    let ends: Vec<[f32; 3]> = STAGE.iter().flat_map(|&(x, z)| [at(x, z, 0.75), at(x, z, 1.6)]).collect();
    let floor = (spot[1] + 0.01).floor() as usize;
    for y in (floor..HEIGHT.min(floor + 8)).rev() {
        for z in 0..SIZE {
            for x in 0..SIZE {
                let c = [x as f32 + 0.5, y as f32 + 0.5, z as f32 + 0.5];
                if (c[0] - spot[0]).abs() > 10.0 || (c[2] - spot[2]).abs() > 10.0 {
                    continue;
                }
                let from = |p: [f32; 3]| (0..3).map(|a| (c[a] - p[a]).powi(2)).sum::<f32>().sqrt();
                let in_the_way = ends.iter().any(|end| {
                    let d = [0, 1, 2].map(|a| end[a] - eye[a]);
                    let t = (0..3).map(|a| (c[a] - eye[a]) * d[a]).sum::<f32>() / d.iter().map(|v| v * v).sum::<f32>();
                    t > 0.0 && t < 0.94 && from([0, 1, 2].map(|a| eye[a] + d[a] * t)) < 0.95
                });
                let in_you = (c[0] - spot[0]).abs() < 0.75 && (c[2] - spot[2]).abs() < 0.75 && c[1] > spot[1] + 0.2 && c[1] < spot[1] + 2.2;
                if in_the_way || in_you || from(eye) < 1.8 {
                    let i = (y * SIZE + z) * SIZE + x;
                    let above = scene.light.get(i + SIZE * SIZE).copied().unwrap_or(15);
                    scene.blocks[i] = air;
                    scene.light[i] = scene.light[i].max(above);
                }
            }
        }
    }
}

/// The captured view direction, turned a little when something stands between the camera and the figures there.
fn clear_view(scene: &Scene, info: &[Info]) -> f32 {
    let blocked = |p: [f32; 3]| {
        let i = &info[scene.block(p[0].floor() as i32, p[1].floor() as i32, p[2].floor() as i32) as usize];
        i.full || i.leaf
    };
    let mut best = (f32::MIN, scene.yaw);
    for turn in [0.0f32, -18.0, 18.0, -36.0, 36.0, -54.0, 54.0] {
        let yaw = (scene.yaw + turn).to_radians();
        let (f, r) = ([-yaw.sin(), yaw.cos()], [-yaw.cos(), -yaw.sin()]);
        let at = |right: f32, forward: f32, up: f32| [scene.spot[0] + f[0] * forward + r[0] * right, scene.spot[1] + up, scene.spot[2] + f[1] * forward + r[1] * right];
        let eye = at(-1.5, -6.2, 1.55);
        let mut score = -turn.abs() / 90.0;
        // you first, then whoever stands beside you
        for (right, forward, weight) in [(0.0, 0.0, 1.5), (-1.75, 0.7, 0.6), (1.6, 0.5, 0.6)] {
            for up in [0.25, 0.9, 1.6] {
                let to = at(right, forward, up);
                let d = [to[0] - eye[0], to[1] - eye[1], to[2] - eye[2]];
                if (1..56).all(|i| !blocked([0, 1, 2].map(|a| eye[a] + d[a] * i as f32 / 56.0))) {
                    score += weight;
                }
            }
        }
        if score > best.0 + 0.01 {
            best = (score, scene.yaw + turn);
        }
    }
    best.1
}

pub fn build(scene: &Scene, assets: &mut Assets) -> PlaceMesh {
    let submerged = scene.look.is_some_and(|l| l.flags & Atmosphere::SUBMERGED != 0);
    let info: Vec<Info> = scene
        .palette
        .iter()
        .map(|state| {
            let (name, p) = props(state);
            let air = matches!(name, "air" | "cave_air" | "void_air" | "light" | "barrier" | "structure_void");
            let water = matches!(name, "water" | "bubble_column");
            let logged = p.get("waterlogged") == Some(&"true") || matches!(name, "seagrass" | "tall_seagrass" | "kelp" | "kelp_plant");
            let q = if air || water || name == "lava" { Vec::new() } else { assets.block(state) };
            let full = q.first().is_some_and(|q| {
                let mut sides: Vec<[i32; 3]> = q
                    .iter()
                    .filter(|x| {
                        let size: f32 = (0..3).map(|a| x.v.iter().map(|v| v[a]).fold(f32::MIN, f32::max) - x.v.iter().map(|v| v[a]).fold(f32::MAX, f32::min)).sum();
                        size > 1.99 && !assets.has_alpha(x.tex)
                    })
                    .filter_map(|x| x.cull)
                    .collect();
                sides.sort_unstable();
                sides.dedup();
                sides.len() == 6
            });
            Info { name: name.to_string(), air, water: water || (logged && !submerged), full, leaf: name.contains("leaves"), q }
        })
        .collect();
    let lava = assets.texture("block/lava_still");

    let (n, h) = (SIZE as i32, HEIGHT as i32);
    let index = |x: i32, y: i32, z: i32| ((y * n + z) * n + x) as usize;
    let inside = |x: i32, y: i32, z: i32| x >= 0 && y >= 0 && z >= 0 && x < n && y < h && z < n;
    let full: Vec<bool> = scene.blocks.iter().map(|&b| info[b as usize].full).collect();
    // air that the sky or the player's spot can see (caves nobody looks into are left out)
    let mut open = vec![false; full.len()];
    let mut stack: Vec<(i32, i32, i32)> = Vec::new();
    for z in 0..n {
        for x in 0..n {
            for y in (0..h).rev() {
                if full[index(x, y, z)] {
                    break;
                }
                open[index(x, y, z)] = true;
                stack.push((x, y, z));
            }
        }
    }
    let here = (scene.spot[0] as i32, scene.spot[1] as i32 + 1, scene.spot[2] as i32);
    open[index(here.0, here.1, here.2)] = true;
    stack.push(here);
    while let Some((x, y, z)) = stack.pop() {
        for (dx, dy, dz) in [(1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)] {
            let (x, y, z) = (x + dx, y + dy, z + dz);
            if inside(x, y, z) && !open[index(x, y, z)] && !full[index(x, y, z)] {
                open[index(x, y, z)] = true;
                stack.push((x, y, z));
            }
        }
    }

    let turned = clear_view(scene, &info);
    let mut info = info;
    let mut scene = scene.clone();
    let air = scene.palette.len() as u16;
    scene.palette.push("minecraft:air".into());
    info.push(Info { name: "air".into(), air: true, water: false, full: false, leaf: false, q: Vec::new() });
    cut_view(&mut scene, turned, air);
    let scene = &scene;
    let spot = scene.spot;
    // how high each cell can be stood on, in sixteenths
    let top: Vec<u8> = {
        let heights: Vec<u8> = info
            .iter()
            .map(|i| {
                if i.full {
                    return 16;
                }
                i.q.first()
                    .into_iter()
                    .flatten()
                    .filter(|q| q.normal[1] > 0.9 && [0, 2].iter().all(|&a| q.v.iter().map(|v| v[a]).fold(f32::MIN, f32::max) - q.v.iter().map(|v| v[a]).fold(f32::MAX, f32::min) > 0.45))
                    .flat_map(|q| q.v.iter().map(|v| (v[1] * 16.0).round().clamp(0.0, 16.0) as u8))
                    .max()
                    .unwrap_or(0)
            })
            .collect();
        scene.blocks.iter().map(|&b| heights[b as usize]).collect()
    };
    let yaw = turned.to_radians();
    let dir = (-yaw.sin(), yaw.cos());
    let mut out = Out { spot, solid: Vec::with_capacity(1 << 19), latest: 0 };
    let mut water = Vec::new();
    let mut inner = Vec::new();
    let mut glass = Vec::new();
    let white = [1.0f32; 3];
    for y in 0..h {
        for z in 0..n {
            for x in 0..n {
                let id = scene.blocks[index(x, y, z)] as usize;
                let i = &info[id];
                if i.air {
                    continue;
                }
                let lava_here = i.name == "lava";
                // where a liquid's side shows: next to air or a partly filled cell that can be seen into
                let shows_side = |dx: i32, dz: i32| {
                    let (nx, nz) = (x + dx, z + dz);
                    if nx < 0 || nz < 0 || nx >= n || nz >= n {
                        return false;
                    }
                    let o = &info[scene.blocks[index(nx, y, nz)] as usize];
                    open[index(nx, y, nz)] && !o.full && !o.water && o.name != "lava"
                };
                if i.water && !i.full {
                    let above = y + 1 < h && info[scene.block(x, y + 1, z) as usize].water;
                    let c = rgb(scene.tint(3, x, z));
                    let (fx, fy, fz) = (x as f32, y as f32, z as f32);
                    let centre = [fx + 0.5, fy + 0.5, fz + 0.5];
                    let delay = out.arrival(centre);
                    for (dx, dz, v) in sides(fx, fy, fz, fy + if above { 1.0 } else { 0.885 }) {
                        if !shows_side(dx, dz) {
                            continue;
                        }
                        let (sky, _) = scene.light_at(x + dx, y, z + dz);
                        let l = (0.35 + 0.65 * sky as f32 / 15.0) * 0.85;
                        for p in v {
                            water.push(Vertex { pos: p, uv: [if dx == 0 { p[0] } else { p[2] }, -p[1]], color: [byte(c[0] * l), byte(c[1] * l), byte(c[2] * l), 0], normal: [(dx * 127) as i8, 0, (dz * 127) as i8, 0], cell: [(centre[0] * 2.0) as i16, (centre[1] * 2.0) as i16, (centre[2] * 2.0) as i16, delay] });
                        }
                    }
                }
                if lava_here {
                    let above = y + 1 < h && info[scene.block(x, y + 1, z) as usize].name == "lava";
                    let tall = if above { 1.0 } else { 0.88 };
                    let (fx, fy, fz) = (x as f32, y as f32, z as f32);
                    for (dx, dz, v) in sides(fx, fy, fz, fy + tall) {
                        if shows_side(dx, dz) {
                            out.quad(&v, &[[0.0, 1.0], [1.0, 1.0], [1.0, 1.0 - tall], [0.0, 1.0 - tall]], lava, [dx as f32, 0.0, dz as f32], &[[255, 255, 255, 255]; 4], [fx + 0.5, fy + 0.5, fz + 0.5]);
                        }
                    }
                }
                if i.water && !info[scene.block(x, y + 1, z) as usize].water && y + 1 < h && open[index(x, y + 1, z)] {
                    let c = rgb(scene.tint(3, x, z));
                    let (sky, _) = scene.light_at(x, y + 1, z);
                    let l = 0.35 + 0.65 * sky as f32 / 15.0;
                    let top = y as f32 + 0.885;
                    let (fx, fz) = (x as f32, z as f32);
                    let centre = [fx + 0.5, y as f32 + 0.5, fz + 0.5];
                    let delay = out.arrival(centre);
                    for p in [[fx, top, fz], [fx, top, fz + 1.0], [fx + 1.0, top, fz + 1.0], [fx + 1.0, top, fz]] {
                        water.push(Vertex { pos: p, uv: [p[0], p[2]], color: [byte(c[0] * l), byte(c[1] * l), byte(c[2] * l), 0], normal: [0, 127, 0, 0], cell: [(centre[0] * 2.0) as i16, (centre[1] * 2.0) as i16, (centre[2] * 2.0) as i16, delay] });
                    }
                }
                let centre = [x as f32 + 0.5, y as f32 + 0.5, z as f32 + 0.5];
                if i.name == "lava" {
                    if open.get(index(x, (y + 1).min(h - 1), z)) == Some(&true) && info[scene.block(x, y + 1, z) as usize].name != "lava" {
                        let top = y as f32 + 0.88;
                        let (fx, fz) = (x as f32, z as f32);
                        let v = [[fx, top, fz], [fx, top, fz + 1.0], [fx + 1.0, top, fz + 1.0], [fx + 1.0, top, fz]];
                        out.quad(&v, &[[0.0, 0.0], [0.0, 1.0], [1.0, 1.0], [1.0, 0.0]], lava, [0.0, 1.0, 0.0], &[[255, 255, 255, 255]; 4], centre);
                    }
                    continue;
                }
                if i.q.is_empty() || (!i.full && !open[index(x, y, z)]) {
                    continue;
                }
                // nothing tall between the camera and the player
                if PLANTS.contains(&i.name.as_str()) {
                    let (ax, az) = (x as f32 + 0.5 - spot[0], z as f32 + 0.5 - spot[2]);
                    let (along, side) = (ax * dir.0 + az * dir.1, (ax * dir.1 - az * dir.0).abs());
                    // The store orbits all the way around the player for wings and cloaks.
                    let orbit = ax * ax + az * az < 6.5 * 6.5 && (centre[1] - spot[1]).abs() < 3.0;
                    if orbit || (along > -8.0 && along < 1.5 && side < 3.2) {
                        continue;
                    }
                }
                let see_through = glassy(&i.name);
                let h_ = hash(x, y, z);
                let quads = &i.q[h_ as usize % i.q.len()];
                let (mut ox, mut oz) = (0.0, 0.0);
                if PLANTS[..11].contains(&i.name.as_str()) {
                    ox = ((h_ >> 8 & 15) as f32 / 15.0 - 0.5) * 0.5;
                    oz = ((h_ >> 16 & 15) as f32 / 15.0 - 0.5) * 0.5;
                }
                if see_through {
                    std::mem::swap(&mut out.solid, &mut glass);
                }
                let before = out.solid.len();
                let mut hidden = Vec::new();
                for q in quads {
                    // a flat piece (petals, plant crosses) comes with both sides in the very same spot: the two fight over
                    // every pixel and flicker, and with no back-face culling one of them shows from both sides
                    let negative = q.normal.iter().sum::<f32>() < 0.0;
                    let twin = |o: &super::assets::Quad| o.normal.iter().zip(q.normal).all(|(a, b)| (a + b).abs() < 0.01) && q.v.iter().all(|v| o.v.iter().any(|w| (0..3).all(|a| (v[a] - w[a]).abs() < 0.001)));
                    if negative && quads.iter().any(twin) {
                        continue;
                    }
                    // no face between two of the same glass (stacked panes show no edge at every block either)
                    let up = (q.normal[1].abs() > 0.9).then(|| [0, q.normal[1].signum() as i32, 0]);
                    if see_through && q.cull.or(up).is_some_and(|c| info[scene.block(x + c[0], y + c[1], z + c[2]) as usize].name == i.name) {
                        continue;
                    }
                    let (cx, cy, cz) = match q.cull {
                        Some(c) => {
                            let (cx, cy, cz) = (x + c[0], y + c[1], z + c[2]);
                            if !inside(cx, cy, cz) {
                                if cy < h {
                                    continue;
                                }
                            } else if full[index(cx, cy, cz)] || !open[index(cx, cy, cz)] {
                                hidden.push(q);
                                continue;
                            } else if i.leaf && c[0] + c[1] + c[2] < 0 && info[scene.block(cx, cy, cz) as usize].leaf {
                                // two leaf blocks share this face and nothing is culled: one of them draws it, or they flicker
                                continue;
                            }
                            (cx, cy, cz)
                        }
                        None => (x, y, z),
                    };
                    let tint = if !q.tint {
                        white
                    } else {
                        match tint_kind(&i.name) {
                            Tint::Grass => rgb(scene.tint(0, x, z)),
                            Tint::Foliage => rgb(scene.tint(1, x, z)),
                            Tint::Dry => rgb(scene.tint(2, x, z)),
                            Tint::Water => rgb(scene.tint(3, x, z)),
                            Tint::Fixed(c) => rgb(c),
                        }
                    };
                    let mut colors = [[0u8; 4]; 4];
                    for (k, v) in q.v.iter().enumerate() {
                        let (ao, sky, block) = match q.cull {
                            Some(c) if i.full || i.leaf => {
                                let axes: Vec<usize> = (0..3).filter(|&a| c[a] == 0).collect();
                                let mut s1 = [0; 3];
                                let mut s2 = [0; 3];
                                s1[axes[0]] = if v[axes[0]] > 0.5 { 1 } else { -1 };
                                s2[axes[1]] = if v[axes[1]] > 0.5 { 1 } else { -1 };
                                let occ = |d: [i32; 3]| inside(cx + d[0], cy + d[1], cz + d[2]) && full[index(cx + d[0], cy + d[1], cz + d[2])];
                                let (a1, a2) = (occ(s1), occ(s2));
                                let a3 = occ([s1[0] + s2[0], s1[1] + s2[1], s1[2] + s2[2]]);
                                let ao = 1.0 - 0.2 * if a1 && a2 { 3.0 } else { (a1 as u8 + a2 as u8 + a3 as u8) as f32 };
                                let mut sum = scene.light_at(cx, cy, cz);
                                let (mut sky, mut block, mut count) = (sum.0 as f32, sum.1 as f32, 1.0);
                                for (skip, d) in [(a1, s1), (a2, s2)] {
                                    if !skip {
                                        sum = scene.light_at(cx + d[0], cy + d[1], cz + d[2]);
                                        sky += sum.0 as f32;
                                        block += sum.1 as f32;
                                        count += 1.0;
                                    }
                                }
                                (ao, sky / count, block / count)
                            }
                            _ => {
                                let (sky, block) = scene.light_at(cx, cy, cz);
                                (1.0, sky as f32, block as f32)
                            }
                        };
                        let l = ao * (0.28 + 0.72 * (sky / 15.0).powf(1.4));
                        colors[k] = [byte(tint[0] * l), byte(tint[1] * l), byte(tint[2] * l), byte(block / 15.0)];
                    }
                    // Separate thin ground cover from the coplanar block below.
                    let lift = if !i.full && q.v.iter().all(|v| v[1].abs() < 0.001) { 0.004 } else { 0.0 };
                    let verts = q.v.map(|v| [v[0] + x as f32 + ox, v[1] + y as f32 + lift, v[2] + z as f32 + oz]);
                    out.quad(&verts, &q.uv, q.tex, q.normal, &colors, centre);
                }
                // the faces two neighbours hide: only seen while the place is still being put together
                if i.full && out.solid.len() > before && (centre[0] - spot[0]).hypot(centre[2] - spot[2]) < 44.0 {
                    std::mem::swap(&mut out.solid, &mut inner);
                    for q in hidden {
                        let tint = match tint_kind(&i.name) {
                            _ if !q.tint => white,
                            Tint::Grass => rgb(scene.tint(0, x, z)),
                            Tint::Foliage => rgb(scene.tint(1, x, z)),
                            Tint::Dry => rgb(scene.tint(2, x, z)),
                            Tint::Water => rgb(scene.tint(3, x, z)),
                            Tint::Fixed(c) => rgb(c),
                        };
                        let c = [byte(tint[0] * 0.7), byte(tint[1] * 0.7), byte(tint[2] * 0.7), 0];
                        let verts = q.v.map(|v| [v[0] + x as f32, v[1] + y as f32, v[2] + z as f32]);
                        out.quad(&verts, &q.uv, q.tex, q.normal, &[c; 4], centre);
                    }
                    std::mem::swap(&mut out.solid, &mut inner);
                }
                if see_through {
                    std::mem::swap(&mut out.solid, &mut glass);
                }
            }
        }
    }
    far_land(scene, assets, &info, &mut out, &mut water, &mut glass);
    // see-through faces are blended in the order they come: the far ones first, seen from about the spot
    let mut quads: Vec<&[Vertex]> = glass.chunks_exact(4).collect();
    quads.sort_by_cached_key(|q| std::cmp::Reverse(q.iter().map(|v| (0..3).map(|a| (v.pos[a] - spot[a]).powi(2)).sum::<f32>()).sum::<f32>() as u32));
    let glass: Vec<Vertex> = quads.into_iter().flatten().cloned().collect();
    static IDS: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(1);
    let geometry = Geometry {
        solid: out.solid,
        inner,
        water,
        glass,
        water_tex: assets.file("textures/block/water_still.png").and_then(|p| super::assets::decode(&p)),
        cloud_tex: assets.file("textures/environment/clouds.png").and_then(|p| super::assets::decode(&p)),
        atlas: std::mem::take(&mut assets.atlas),
    };
    PlaceMesh {
        id: IDS.fetch_add(1, std::sync::atomic::Ordering::Relaxed),
        geometry: std::sync::Mutex::new(geometry),
        built_after: out.latest as f32 / 1000.0 + 0.8,
        full: full.iter().zip(&scene.blocks).map(|(&f, &b)| f || info[b as usize].leaf).collect(),
        top,
        spot,
        yaw: turned,
        time: scene.time,
        look: scene.look,
        dimension: scene.dimension,
    }
}

/// The four upright faces of a cell up to `top`, each with the neighbour it looks at; counter-clockwise from outside.
fn sides(x: f32, y: f32, z: f32, top: f32) -> [(i32, i32, [[f32; 3]; 4]); 4] {
    let (x1, z1) = (x + 1.0, z + 1.0);
    [
        (1, 0, [[x1, y, z1], [x1, y, z], [x1, top, z], [x1, top, z1]]),
        (-1, 0, [[x, y, z], [x, y, z1], [x, top, z1], [x, top, z]]),
        (0, 1, [[x, y, z1], [x1, y, z1], [x1, top, z1], [x, top, z1]]),
        (0, -1, [[x1, y, z], [x, y, z], [x, top, z], [x1, top, z]]),
    ]
}

/// The ring around the detailed area: a column of 2x2 blocks per cell.
fn far_land(scene: &Scene, assets: &mut Assets, info: &[Info], out: &mut Out, water: &mut Vec<Vertex>, glass: &mut Vec<Vertex>) {
    let far = FAR as i32;
    let at = |cx: i32, cz: i32| (cz * far + cx) as usize;
    let woody: Vec<bool> = info.iter().map(|i| i.leaf || i.name.contains("log")).collect();
    // the ground under trees: spread in from the cells around them
    let mut ground: Vec<f32> = scene.far_y.iter().enumerate().map(|(i, &y)| if y == NO_HEIGHT || woody[scene.far_block[i] as usize] { f32::NAN } else { y as f32 }).collect();
    for _ in 0..8 {
        let before = ground.clone();
        for cz in 1..far - 1 {
            for cx in 1..far - 1 {
                if !before[at(cx, cz)].is_nan() {
                    continue;
                }
                let near: Vec<f32> = [(1, 0), (-1, 0), (0, 1), (0, -1)].iter().map(|&(x, z)| before[at(cx + x, cz + z)]).filter(|v| !v.is_nan()).collect();
                if !near.is_empty() {
                    ground[at(cx, cz)] = (near.iter().sum::<f32>() / near.len() as f32).round();
                }
            }
        }
    }
    for (i, g) in ground.iter_mut().enumerate() {
        if g.is_nan() {
            *g = if scene.far_y[i] == NO_HEIGHT { NO_HEIGHT as f32 } else { scene.far_y[i] as f32 - 6.0 };
        }
    }
    let face = |i: &Info, up: bool| -> Option<Quad> { i.q.first()?.iter().find(|q| if up { q.normal[1] > 0.9 } else { q.normal[1].abs() < 0.1 }).cloned() };
    let grass = info.iter().position(|i| i.name == "grass_block");
    let dirt = assets.texture("block/dirt");
    const UV: [[f32; 2]; 4] = [[0.0, 0.0], [0.0, 1.0], [1.0, 1.0], [1.0, 0.0]];
    let colour = |c: [f32; 3]| [[byte(c[0]), byte(c[1]), byte(c[2]), 0]; 4];
    for cz in 1..far - 1 {
        for cx in 1..far - 1 {
            let (x, z) = (FAR_START + cx * 2, FAR_START + cz * 2);
            if x >= -1 && x < SIZE as i32 && z >= -1 && z < SIZE as i32 {
                continue;
            }
            let y = scene.far_y[at(cx, cz)];
            if y == NO_HEIGHT {
                continue;
            }
            let k = scene.far_block[at(cx, cz)] as usize;
            let block = &info[k];
            let tint = rgb(scene.far_tint[at(cx, cz)]);
            let (fx, fz) = (x as f32, z as f32);
            // toward the spot: faces turned away are never seen from there
            let (ax, az) = (fx - scene.spot[0], fz - scene.spot[2]);
            let mut column = |out: &mut Out, top: f32, low: f32, up: &Quad, side: Option<&Quad>, c: [f32; 3], grassy: bool, level: bool| {
                let centre = [fx + 1.0, top - 1.0, fz + 1.0];
                let top_colour = if up.tint { c } else { [1.0; 3] };
                out.quad(&[[fx, top, fz], [fx, top, fz + 2.0], [fx + 2.0, top, fz + 2.0], [fx + 2.0, top, fz]], &UV, up.tex, [0.0, 1.0, 0.0], &colour(top_colour), centre);
                for (sx, sz) in [(1i32, 0i32), (-1, 0), (0, 1), (0, -1)] {
                    if sx as f32 * ax + sz as f32 * az > 0.0 {
                        continue;
                    }
                    let lo = if level { low.max(ground[at(cx + sx, cz + sz)]) } else { low };
                    let mut yy = top;
                    while yy > lo {
                        let yb = lo.max(yy - 2.0);
                        let v = match (sx, sz) {
                            (1, 0) => [[fx + 2.0, yy, fz + 2.0], [fx + 2.0, yb, fz + 2.0], [fx + 2.0, yb, fz], [fx + 2.0, yy, fz]],
                            (-1, 0) => [[fx, yy, fz], [fx, yb, fz], [fx, yb, fz + 2.0], [fx, yy, fz + 2.0]],
                            (0, 1) => [[fx, yy, fz + 2.0], [fx, yb, fz + 2.0], [fx + 2.0, yb, fz + 2.0], [fx + 2.0, yy, fz + 2.0]],
                            _ => [[fx + 2.0, yy, fz], [fx + 2.0, yb, fz], [fx, yb, fz], [fx, yy, fz]],
                        };
                        let (tex, c) = if grassy {
                            (dirt, [if yy < top { 1.0 } else { 0.95 }; 3])
                        } else {
                            let q = side.unwrap_or(up);
                            (q.tex, if q.tint { c } else { [1.0; 3] })
                        };
                        out.quad(&v, &UV, tex, [sx as f32, 0.0, sz as f32], &colour(c), [fx + 1.0, yy - 1.0, fz + 1.0]);
                        yy = yb;
                    }
                }
            };
            if block.water {
                let top = y as f32 - 0.1;
                let centre = [fx + 1.0, top - 0.5, fz + 1.0];
                let delay = out.arrival(centre);
                for p in [[fx, top, fz], [fx, top, fz + 2.0], [fx + 2.0, top, fz + 2.0], [fx + 2.0, top, fz]] {
                    water.push(Vertex { pos: p, uv: [p[0], p[2]], color: [byte(tint[0]), byte(tint[1]), byte(tint[2]), 0], normal: [0, 127, 0, 0], cell: [(centre[0] * 2.0) as i16, (centre[1] * 2.0) as i16, (centre[2] * 2.0) as i16, delay] });
                }
                continue;
            }
            let Some(up) = face(block, true) else { continue };
            let side = face(block, false);
            let see_through = glassy(&block.name);
            if see_through {
                std::mem::swap(&mut out.solid, glass);
            }
            if woody[k] {
                let g = ground[at(cx, cz)];
                if let Some((gu, gs)) = grass.and_then(|i| Some((face(&info[i], true)?, face(&info[i], false)))) {
                    let c = rgb(scene.tint(0, x.clamp(0, 95), z.clamp(0, 95)));
                    column(out, g, g - 14.0, &gu, gs.as_ref(), c, true, true);
                }
                column(out, y as f32, g.max(y as f32 - 5.0), &up, side.as_ref(), tint, false, false);
            } else {
                column(out, y as f32, y as f32 - 40.0, &up, side.as_ref(), tint, block.name == "grass_block", true);
            }
            if see_through {
                std::mem::swap(&mut out.solid, glass);
            }
        }
    }
}
