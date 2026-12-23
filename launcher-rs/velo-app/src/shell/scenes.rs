//! The places behind the backgrounds picked in the settings: each is the bundled grove reworked (other trees, snow,
//! a lake, cabins, another hour), so picking one builds it up block by block over the old one.

use std::collections::HashMap;
use velo_ui::place::scene::{Scene, FAR, FAR_START, HEIGHT, NO_HEIGHT, SIZE};

const DAY: u32 = 6000;
const DUSK: u32 = 12500;

/// Reworks the bundled grove into the place of the background `id` (the ids of `velo_ui::world::ALL`).
pub fn remake(mut scene: Scene, id: &str) -> Scene {
    if id == "cherry" {
        return scene;
    }
    scene.time = if id.ends_with("dusk") { DUSK } else { DAY };
    let mut edit = Edit::new(scene);
    match id {
        "meadow" | "meadow-dusk" => meadow(&mut edit),
        "lake-dusk" => lake(&mut edit),
        "snow" | "snow-dusk" => snow_village(&mut edit),
        _ => {}
    }
    edit.relight();
    edit.scene
}

struct Edit {
    scene: Scene,
    ids: HashMap<String, u16>,
}

/// The block's name without namespace and properties.
fn short(state: &str) -> &str {
    let name = state.split('[').next().unwrap_or(state);
    name.strip_prefix("minecraft:").unwrap_or(name)
}

fn plant(name: &str) -> bool {
    matches!(name, "short_grass" | "tall_grass" | "bush" | "leaf_litter" | "pink_petals" | "dandelion" | "poppy" | "oxeye_daisy" | "cornflower" | "fern")
}

/// Ground to stand on: not air, a plant or part of a tree.
fn ground(name: &str) -> bool {
    !(name == "air" || name == "snow" || plant(name) || name.ends_with("_leaves") || name.ends_with("_log") || name == "bee_nest")
}

/// A steady number 0..100 for a place.
fn chance(x: i32, z: i32) -> u32 {
    let h = (x as u32).wrapping_mul(0x9E37_79B1) ^ (z as u32).wrapping_mul(0x85EB_CA77);
    (h ^ (h >> 15)).wrapping_mul(0x2C1B_3C6D) % 100
}

const N: i32 = SIZE as i32;
const H: i32 = HEIGHT as i32;

impl Edit {
    fn new(scene: Scene) -> Edit {
        let ids = scene.palette.iter().enumerate().map(|(i, s)| (s.clone(), i as u16)).collect();
        Edit { scene, ids }
    }

    fn id(&mut self, state: &str) -> u16 {
        let full = format!("minecraft:{state}");
        if let Some(&i) = self.ids.get(&full) {
            return i;
        }
        let i = self.scene.palette.len() as u16;
        self.scene.palette.push(full.clone());
        self.ids.insert(full, i);
        i
    }

    fn at(x: i32, y: i32, z: i32) -> Option<usize> {
        ((0..N).contains(&x) && (0..H).contains(&y) && (0..N).contains(&z)).then(|| ((y * N + z) * N + x) as usize)
    }

    fn name(&self, x: i32, y: i32, z: i32) -> &str {
        short(&self.scene.palette[self.scene.block(x, y, z) as usize])
    }

    fn set(&mut self, x: i32, y: i32, z: i32, block: u16) {
        if let Some(i) = Self::at(x, y, z) {
            self.scene.blocks[i] = block;
        }
    }

    fn floor(&self, x: i32, z: i32) -> i32 {
        (0..H).rev().find(|&y| ground(self.name(x, y, z))).unwrap_or(0)
    }

    /// Every state of the palette that `to` knows becomes another one, near and far.
    fn swap_states(&mut self, to: impl Fn(&str, &str) -> Option<String>) {
        for state in &mut self.scene.palette {
            let props = state.find('[').map_or("", |i| &state[i..]);
            if let Some(new) = to(short(state), props) {
                *state = format!("minecraft:{new}");
            }
        }
        self.ids = self.scene.palette.iter().enumerate().map(|(i, s)| (s.clone(), i as u16)).collect();
    }

    /// The biome's colours, near and far.
    fn colour(&mut self, grass: u32, foliage: u32) {
        self.scene.tints[0].fill(0xff00_0000 | grass);
        self.scene.tints[1].fill(0xff00_0000 | foliage);
        for (tint, &block) in self.scene.far_tint.iter_mut().zip(&self.scene.far_block) {
            let name = short(&self.scene.palette[block as usize]);
            *tint = 0xff00_0000
                | if name.contains("leaves") {
                    foliage
                } else if name == "water" {
                    0x3f76e4
                } else {
                    grass
                };
        }
    }

    /// (right, forward) of the first view, as steps in x and z from the spot.
    fn toward(&self, right: f32, forward: f32) -> (i32, i32) {
        let yaw = self.scene.yaw.to_radians();
        let (fx, fz) = (-yaw.sin(), yaw.cos());
        let [x, _, z] = self.scene.spot;
        ((x + fx * forward - fz * right).round() as i32, (z + fz * forward + fx * right).round() as i32)
    }

    /// Sky light down every open column, so that nothing keeps the shade of what was taken away.
    fn relight(&mut self) {
        for z in 0..N {
            for x in 0..N {
                for y in (0..H).rev() {
                    let name = self.name(x, y, z);
                    if name != "air" && name != "snow" && !plant(name) {
                        break;
                    }
                    let i = Self::at(x, y, z).unwrap();
                    self.scene.light[i] = (self.scene.light[i] & 0xf0) | 15;
                }
            }
        }
    }
}

fn meadow(e: &mut Edit) {
    let petals: Vec<bool> = e.scene.palette.iter().map(|s| short(s) == "pink_petals").collect();
    let flowers = [e.id("dandelion"), e.id("poppy"), e.id("oxeye_daisy"), e.id("short_grass"), 0, 0, 0, 0];
    for i in 0..e.scene.blocks.len() {
        if petals[e.scene.blocks[i] as usize] {
            let (x, z) = ((i % SIZE) as i32, (i / SIZE % SIZE) as i32);
            e.scene.blocks[i] = flowers[chance(x, z) as usize % flowers.len()];
        }
    }
    e.swap_states(|name, props| match name {
        "cherry_leaves" => Some(format!("oak_leaves{props}")),
        "cherry_log" => Some(format!("oak_log{props}")),
        "pink_petals" => Some("air".into()),
        _ => None,
    });
    e.colour(0x91bd59, 0x77ab2f);
}

/// A lake ahead of the spot and mountains on the horizon.
fn lake(e: &mut Edit) {
    meadow(e);
    let level = e.scene.spot[1] as i32 - 2;
    let (water, dirt, grass) = (e.id("water[level=0]"), e.id("dirt"), e.id("grass_block[snowy=false]"));
    let (cx, cz) = e.toward(3.0, 19.0);
    for z in cz - 18..=cz + 18 {
        for x in cx - 18..=cx + 18 {
            let d = (((x - cx).pow(2) + (z - cz).pow(2)) as f32).sqrt() + chance(x / 3, z / 3) as f32 / 50.0;
            if d > 16.0 {
                continue;
            }
            let floor = e.floor(x, z);
            let shore = d > 13.5;
            let top = if shore { floor.min(level) } else { level };
            for y in top + 1..H {
                e.set(x, y, z, 0);
            }
            if shore {
                for y in floor + 1..level {
                    e.set(x, y, z, dirt);
                }
                e.set(x, level, z, grass);
            } else {
                for y in floor.min(level - 3) + 1..=level {
                    e.set(x, y, z, water);
                }
                e.set(x, floor.min(level - 3), z, dirt);
            }
        }
    }
    let (stone, snow) = (e.id("stone"), e.id("snow_block"));
    let [sx, _, sz] = e.scene.spot;
    for cz in 0..FAR {
        for cx in 0..FAR {
            let i = cz * FAR + cx;
            let (x, z) = ((FAR_START + cx as i32 * 2) as f32, (FAR_START + cz as i32 * 2) as f32);
            let (dx, dz) = (x - sx, z - sz);
            let away = (dx * dx + dz * dz).sqrt() - 90.0;
            if away <= 0.0 || e.scene.far_y[i] == NO_HEIGHT {
                continue;
            }
            let ridge = 0.6 + 0.25 * (x * 0.045).sin() * (z * 0.031).cos() + 0.15 * (x * 0.11 + z * 0.083).sin();
            let rise = (away * 0.6).min(48.0) * ridge;
            if rise > 6.0 {
                e.scene.far_y[i] += rise as i16;
                e.scene.far_block[i] = if rise > 26.0 { snow } else { stone };
            }
        }
    }
}

/// Snow over everything, spruces, ice and a few lit cabins ahead.
fn snow_village(e: &mut Edit) {
    let (planks, log, glow) = (e.id("spruce_planks"), e.id("spruce_log[axis=y]"), e.id("glowstone"));
    e.swap_states(|name, props| match name {
        "grass_block" => Some("grass_block[snowy=true]".into()),
        "cherry_log" => Some(format!("spruce_log{props}")),
        "water" => Some("ice".into()),
        n if n.ends_with("_leaves") => Some(format!("spruce_leaves{props}")),
        n if plant(n) => Some("air".into()),
        _ => None,
    });
    e.colour(0x80b497, 0x60a17b);
    let white = e.id("snow_block");
    for i in 0..e.scene.far_block.len() {
        if short(&e.scene.palette[e.scene.far_block[i] as usize]) == "grass_block" {
            e.scene.far_block[i] = white;
        }
    }
    let windows: Vec<[i32; 3]> = [(-7.0, 15.0), (6.0, 19.0), (-2.0, 27.0), (14.0, 28.0)].iter().flat_map(|&(r, f)| cabin(e, e.toward(r, f), [planks, log, glow])).collect();
    for [wx, wy, wz] in windows {
        for y in wy - 7..=wy + 7 {
            for z in wz - 7..=wz + 7 {
                for x in wx - 7..=wx + 7 {
                    let lit = 14 - (x - wx).abs() - (y - wy).abs() - (z - wz).abs();
                    if let Some(i) = Edit::at(x, y, z).filter(|_| lit > 0) {
                        let v = e.scene.light[i];
                        e.scene.light[i] = (v & 15) | ((v >> 4).max(lit as u8) << 4);
                    }
                }
            }
        }
    }
    let cover = e.id("snow[layers=1]");
    for z in 0..N {
        for x in 0..N {
            // the topmost block, then whatever ground lies open under it
            let mut open = true;
            for y in (0..H - 1).rev() {
                let name = e.name(x, y, z);
                if name == "air" {
                    continue;
                }
                let lit = e.scene.light_at(x, y + 1, z).0 >= 12;
                if e.name(x, y + 1, z) == "air" && (open || lit) && !matches!(name, "ice" | "glowstone" | "snow") && !name.contains("dripstone") {
                    e.set(x, y + 1, z, cover);
                }
                open = false;
            }
        }
    }
}

/// A 5x5 cabin with a pitched roof; gives back its windows.
fn cabin(e: &mut Edit, (cx, cz): (i32, i32), [planks, log, glow]: [u16; 3]) -> Vec<[i32; 3]> {
    if !(5..N - 5).contains(&cx) || !(5..N - 5).contains(&cz) {
        return Vec::new();
    }
    let base = e.floor(cx, cz).min(H - 12);
    for z in cz - 4..=cz + 4 {
        for x in cx - 4..=cx + 4 {
            for y in base + 1..H {
                e.set(x, y, z, 0);
            }
        }
    }
    for dz in -2i32..=2 {
        for dx in -2i32..=2 {
            for y in e.floor(cx + dx, cz + dz) + 1..=base {
                e.set(cx + dx, y, cz + dz, planks);
            }
            if dx.abs() == 2 || dz.abs() == 2 {
                for y in base + 1..=base + 3 {
                    e.set(cx + dx, y, cz + dz, if dx.abs() == 2 && dz.abs() == 2 { log } else { planks });
                }
            }
        }
    }
    for step in 0..4 {
        for dz in -3..=3 {
            for dx in [-(3 - step), 3 - step] {
                e.set(cx + dx, base + 4 + step, cz + dz, planks);
            }
        }
        for dx in -(2 - step)..=(2 - step) {
            for dz in [-2, 2] {
                e.set(cx + dx, base + 4 + step, cz + dz, planks);
            }
        }
    }
    let windows: Vec<[i32; 3]> = [[-2, 0], [2, 0], [0, -2], [0, 2]].iter().map(|[dx, dz]| [cx + dx, base + 2, cz + dz]).collect();
    for &[x, y, z] in &windows {
        e.set(x, y, z, glow);
    }
    windows
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn every_background_has_its_place() {
        let grove = Scene::read(include_bytes!("default.scene")).unwrap();
        for world in &velo_ui::world::ALL {
            let scene = remake(grove.clone(), world.id);
            assert!(scene.blocks.iter().all(|&b| (b as usize) < scene.palette.len()), "{}", world.id);
        }
    }
}
