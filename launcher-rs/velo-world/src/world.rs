//! Mirrors `World`: the endless overworld - three biomes, caves, ores in layers, villages, outposts and dungeon
//! gates. Generated column by column from the seed; only edits are saved.

use crate::items;
use crate::java::{self, floor_div_i, floor_mod_i, JRandom};
use crate::jmap::JMap;
use crate::level::{key, key_x, key_y, Level, LevelId};
use std::cell::RefCell;
use std::collections::HashMap;
use std::rc::Rc;

pub const HEIGHT: i32 = 128;
pub const CHUNK: i32 = 16;
pub const FOREST: i32 = 0;
pub const ASHLANDS: i32 = 1;
pub const FROST: i32 = 2;
pub const VILLAGE: i32 = 1;
pub const OUTPOST: i32 = 2;
const REGION: i32 = 320;

/// A village or bandit outpost: where it is, its flat ground row, and (villages) its houses as {x, width}.
#[derive(Debug, Clone, PartialEq)]
pub struct Structure {
    pub kind: i32,
    pub x0: i32,
    pub width: i32,
    pub ground: i32,
    pub seed: i64,
    pub houses: Vec<[i32; 2]>,
    pub smithy: i32,
}

impl Structure {
    pub fn x1(&self) -> i32 {
        self.x0 + self.width - 1
    }

    pub fn centre(&self) -> f64 {
        self.x0 as f64 + self.width as f64 / 2.0
    }

    fn none() -> Structure {
        Structure { kind: 0, x0: 0, width: 0, ground: 0, seed: 0, houses: Vec::new(), smithy: -1 }
    }
}

pub struct World {
    pub seed: i64,
    /// Which dungeons are beaten (crypt, foundry, spire): unlocks their ore and the harder monsters.
    pub cleared: [bool; 3],
    chunks: RefCell<HashMap<i32, Rc<Vec<i8>>>>,
    structures: RefCell<HashMap<i32, Rc<Structure>>>,
    edits: JMap<i64, i32>,
}

impl World {
    pub fn new(seed: i64) -> World {
        World { seed, cleared: [false; 3], chunks: Default::default(), structures: Default::default(), edits: JMap::new() }
    }

    fn s(&self, add: i64) -> i64 {
        self.seed.wrapping_add(add)
    }

    pub fn set_cleared(&mut self, dungeon: usize, value: bool) {
        if self.cleared[dungeon] != value {
            self.cleared[dungeon] = value;
            self.chunks.get_mut().clear(); // regenerate with the newly unlocked ore (edits stay on top)
        }
    }

    pub fn trim(&self, center_x: f64) {
        let mut chunks = self.chunks.borrow_mut();
        if chunks.len() < 40 {
            return;
        }
        let center = floor_div_i(center_x.floor() as i32, CHUNK);
        chunks.retain(|&c, _| (c.wrapping_sub(center)).wrapping_abs() <= 8);
    }

    pub fn clear_cache(&mut self) {
        self.chunks.get_mut().clear();
    }

    fn chunk(&self, cx: i32) -> Rc<Vec<i8>> {
        if let Some(c) = self.chunks.borrow().get(&cx) {
            return c.clone();
        }
        let chunk = Rc::new(self.generate(cx));
        self.chunks.borrow_mut().insert(cx, chunk.clone());
        chunk
    }

    // ------------------------------------------------------------------ shape

    fn biome_value(&self, x: f64) -> f64 {
        let b = fractal(self.s(77), x / 300.0, 2);
        let near = f64::max(0.0, 1.0 - x.abs() / 60.0);
        b * (1.0 - near) + 0.2 * near // forest around the start
    }

    /// The biome at x, dithered across the border so the two blend into each other.
    pub fn biome(&self, x: i32) -> i32 {
        let b = self.biome_value(x as f64) + (hash(self.s(79), x as i64) - 0.5) * 0.035;
        if b < 0.42 {
            FOREST
        } else if b < 0.6 {
            ASHLANDS
        } else {
            FROST
        }
    }

    /// Smooth biome weights {forest, ash, frost}.
    pub fn biome_weights(&self, x: f64) -> [f64; 3] {
        let b = self.biome_value(x);
        let ash = smooth(0.39, 0.45, b) * (1.0 - smooth(0.57, 0.63, b));
        let frost = smooth(0.57, 0.63, b);
        [f64::max(0.0, 1.0 - ash - frost), ash, frost]
    }

    // ------------------------------------------------------------------ villages and outposts

    pub fn structure_for(&self, region: i32) -> Rc<Structure> {
        if let Some(s) = self.structures.borrow().get(&region) {
            return s.clone();
        }
        let s = Rc::new(self.make_structure(region));
        self.structures.borrow_mut().insert(region, s.clone());
        s
    }

    fn make_structure(&self, r: i32) -> Structure {
        if r == 0 || r == -1 {
            return Structure::none(); // the start stays open
        }
        let h = hash(self.s(211), r as i64);
        let x0 = r.wrapping_mul(REGION).wrapping_add(40).wrapping_add((hash(self.s(213), r as i64) * 200.0) as i32);
        let biome = self.biome(x0 + 20);
        let kind = if biome == ASHLANDS {
            if h < 0.7 {
                OUTPOST
            } else {
                0
            }
        } else if h < 0.42 {
            VILLAGE
        } else if h < 0.62 {
            OUTPOST
        } else {
            0
        };
        if kind == 0 {
            return Structure::none();
        }
        for i in 0..3 {
            if (self.gate_x(i) - x0).abs() < 70 {
                return Structure::none();
            }
        }
        let sseed = (hash(self.s(217), r as i64) * i64::MAX as f64) as i64;
        let mut rnd = JRandom::new(sseed);
        let width = if kind == VILLAGE { 46 + rnd.next_int(18) } else { 28 + rnd.next_int(8) };
        let ground = self.raw_surface(x0 + width / 2);
        let mut houses = Vec::new();
        let mut smithy = -1;
        if kind == VILLAGE {
            let mut x = x0 + 3;
            loop {
                let hw = 7 + rnd.next_int(3);
                if x + hw > x0 + width - 3 {
                    break;
                }
                houses.push([x, hw]);
                x += hw + 4 + rnd.next_int(4);
            }
            smithy = if houses.is_empty() { -1 } else { rnd.next_int(houses.len() as i32) };
        }
        Structure { kind, x0, width, ground, seed: sseed, houses, smithy }
    }

    /// The structure whose grounds (plus a short ramp each side) include column x.
    pub fn structure_at(&self, x: i32) -> Option<Rc<Structure>> {
        let r = floor_div_i(x, REGION);
        (r - 1..=r).map(|k| self.structure_for(k)).find(|s| s.kind != 0 && x >= s.x0 - 4 && x <= s.x1() + 4)
    }

    /// Structures within `range` of x (for spawning their people).
    pub fn structures_near(&self, x: f64, range: f64) -> Vec<Rc<Structure>> {
        let r = (x / REGION as f64).floor() as i32;
        (r - 1..=r + 1)
            .map(|k| self.structure_for(k))
            .filter(|s| s.kind != 0 && (s.centre() - x).abs() < range + s.width as f64 / 2.0)
            .collect()
    }

    pub fn surface(&self, x: i32) -> i32 {
        let Some(st) = self.structure_at(x) else { return self.raw_surface(x) };
        if x >= st.x0 && x <= st.x1() {
            return st.ground;
        }
        // a short ramp from the natural ground to the flattened grounds
        let edge = if x < st.x0 { st.x0 } else { st.x1() };
        let t = (x - edge).abs() as f64 / 5.0;
        java::round(st.ground as f64 * (1.0 - t) + self.raw_surface(x) as f64 * t) as i32
    }

    fn raw_surface(&self, x: i32) -> i32 {
        let wgt = self.biome_weights(x as f64);
        let amp = wgt[0] * 13.0 + wgt[1] * 7.0 + wgt[2] * 19.0;
        let h = 44.0 + (fractal(self.seed, x as f64 / 52.0, 3) - 0.5) * 2.0 * amp + (noise1(self.s(3), x as f64 / 13.0) - 0.5) * 4.0;
        let calm = f64::min(1.0, (x as f64).abs() / 12.0);
        java::round(44.0 + (h - 44.0) * calm) as i32
    }

    pub fn dirt_depth(&self, x: i32) -> i32 {
        3 + (noise1(self.s(5), x as f64 / 9.0) * 3.0) as i32
    }

    fn top_block(biome: i32) -> i32 {
        match biome {
            ASHLANDS => items::SAND,
            FROST => items::SNOW,
            _ => items::GRASS,
        }
    }

    fn sub_block(biome: i32) -> i32 {
        if biome == ASHLANDS {
            items::SANDSTONE
        } else {
            items::DIRT
        }
    }

    // ------------------------------------------------------------------ dungeon gates

    /// Column of dungeon `i`'s gate: far from the start, one each way and one further out.
    pub fn gate_x(&self, i: usize) -> i32 {
        let base = match i {
            0 => -360,
            1 => 560,
            _ => -980,
        };
        base + ((hash(self.s(91), i as i64) - 0.5) * 120.0) as i32
    }

    pub fn gate_y(&self, i: usize) -> i32 {
        let x = self.gate_x(i);
        (HEIGHT - 14).min(self.surface(x) + 30 + i as i32 * 12)
    }

    fn carve_gates(&self, out: &mut [i8], x0: i32) {
        for i in 0..3 {
            let gx = self.gate_x(i);
            if gx + 9 < x0 || gx - 9 >= x0 + CHUNK {
                continue;
            }
            let gy = self.gate_y(i);
            let brick = items::BRICK_CRYPT + i as i32;
            for x in gx - 8..=gx + 8 {
                for y in gy - 6..=gy + 1 {
                    let frame = x == gx - 8 || x == gx + 8 || y == gy - 6 || y == gy + 1;
                    put(out, x0, x, y, if frame { brick } else { items::AIR }, true);
                }
            }
            put(out, x0, gx, gy, items::GATE, true);
            put(out, x0, gx - 6, gy - 3, items::TORCH, true);
            put(out, x0, gx + 6, gy - 3, items::TORCH, true);
            for y in gy - 2..=gy {
                put(out, x0, gx - 8, y, items::AIR, true);
                put(out, x0, gx + 8, y, items::AIR, true);
            }
        }
    }

    // ------------------------------------------------------------------ generation

    fn generate(&self, cx: i32) -> Vec<i8> {
        let mut out = vec![0i8; (CHUNK * HEIGHT) as usize];
        let x0 = cx.wrapping_mul(CHUNK);
        for lx in 0..CHUNK {
            let x = x0 + lx;
            let s = self.surface(x);
            let biome = self.biome(x);
            let dirt = self.dirt_depth(x);
            for y in 0..HEIGHT {
                let mut id;
                let depth = y - s;
                if y >= HEIGHT - 1 || (y == HEIGHT - 2 && hash(self.s(21), x as i64 * 31 + y as i64) < 0.5) {
                    id = items::BEDROCK;
                } else if y < s {
                    id = items::AIR;
                } else if y == s {
                    id = Self::top_block(biome);
                } else if depth <= dirt {
                    id = Self::sub_block(biome);
                    if biome == FROST && depth <= 2 && noise2(self.s(31), x as f64 / 5.0, y as f64 / 3.0) > 0.7 {
                        id = items::ICE;
                    }
                } else {
                    id = if depth > 38 { items::SHALE } else { items::STONE };
                    id = self.ore(x, y, depth, id);
                }
                if id != items::BEDROCK && y > s + 1 && y < HEIGHT - 3 {
                    let threshold = 0.64 - f64::min(0.1, depth as f64 / 300.0);
                    let (fx, fy) = (x as f64, y as f64);
                    let cave = noise2(self.s(9), fx / 15.0, fy / 9.0) * 0.7 + noise2(self.s(13), fx / 6.0, fy / 6.0) * 0.3;
                    if (depth > 5 && cave > threshold) || (depth <= 5 && cave > 0.74) {
                        id = items::AIR;
                        if depth > 58 && cave > threshold + 0.07 && noise2(self.s(57), fx / 7.0, fy / 3.0) > 0.62 {
                            id = items::LAVA;
                        } else if depth > 12 && depth < 50 && cave > threshold + 0.05 && noise2(self.s(71), fx / 9.0, fy / 4.0) > 0.66 {
                            // water pockets in the caves (they pour down once opened, see liquids)
                            id = items::WATER;
                        }
                    }
                }
                out[(lx * HEIGHT + y) as usize] = id as i8;
            }
            if biome == ASHLANDS && hash(self.s(61), x as i64) < 0.06 && x.wrapping_abs() > 6 {
                let h = 2 + (hash(self.s(63), x as i64) * 2.0) as i32;
                for i in 1..=h {
                    if s - i >= 0 {
                        out[(lx * HEIGHT + s - i) as usize] = items::THORN as i8;
                    }
                }
            }
        }
        for tx in x0 - 3..x0 + CHUNK + 3 {
            if !self.is_tree(tx) {
                continue;
            }
            let s = self.surface(tx);
            let trunk = s - self.tree_top(tx);
            for i in 1..=trunk {
                put(&mut out, x0, tx, s - i, items::TRUNK, false);
            }
        }
        self.carve_gates(&mut out, x0);
        for r in floor_div_i(x0, REGION) - 1..=floor_div_i(x0 + CHUNK, REGION) {
            let st = self.structure_for(r);
            if st.kind != 0 && st.x1() + 6 >= x0 && st.x0 - 6 < x0 + CHUNK {
                self.build(&mut out, x0, &st);
            }
        }
        // Thornstalks stand on solid ground only: gates and structures dig or flatten after they were placed.
        for lx in 0..CHUNK {
            for y in (1..=HEIGHT - 2).rev() {
                if out[(lx * HEIGHT + y) as usize] == items::THORN as i8 {
                    let below = out[(lx * HEIGHT + y + 1) as usize] as i32;
                    if below != items::THORN && !items::solid(below) {
                        let mut up = y;
                        while up >= 0 && out[(lx * HEIGHT + up) as usize] == items::THORN as i8 {
                            out[(lx * HEIGHT + up) as usize] = items::AIR as i8;
                            up -= 1;
                        }
                    }
                }
            }
        }
        for (&k, &id) in self.edits.iter() {
            let (x, y) = (key_x(k), key_y(k));
            if x >= x0 && x < x0 + CHUNK && y >= 0 && y < HEIGHT {
                out[((x - x0) * HEIGHT + y) as usize] = id as i8;
            }
        }
        out
    }

    fn build(&self, out: &mut [i8], x0: i32, st: &Structure) {
        let g = st.ground;
        let mut rnd = JRandom::new(st.seed);
        // clear the air above the grounds (no stray thorns or trunks)
        for x in st.x0 - 4..=st.x1() + 4 {
            let mut y = (g - 16).max(0);
            while y < self.surface(x) {
                put(out, x0, x, y, items::AIR, true);
                y += 1;
            }
        }
        if st.kind == VILLAGE {
            for (i, h) in st.houses.iter().enumerate() {
                let (hx, hw) = (h[0], h[1]);
                let door_left = rnd.next_boolean();
                for x in hx..hx + hw {
                    put(out, x0, x, g, items::PLANKS, true); // floor
                    let wall = x == hx || x == hx + hw - 1;
                    for y in g - 5..g {
                        let door_side = if door_left { x == hx } else { x == hx + hw - 1 };
                        let door = wall && door_side && y >= g - 2;
                        let window = wall && !door_side && y == g - 3;
                        put(out, x0, x, y, if wall && !door && !window { items::LOG } else { items::AIR }, true);
                    }
                    put(out, x0, x, g - 6, items::PLANKS, true); // ceiling
                }
                // a pitched roof of clay tiles, overhanging by one
                for row in 0..(hw + 2) / 2 + 1 {
                    for x in hx - 1 + row..=hx + hw - row {
                        put(out, x0, x, g - 7 - row, items::ROOF, true);
                    }
                }
                put(out, x0, hx + hw / 2, g - 4, items::TORCH, true);
                if i as i32 == st.smithy {
                    put(out, x0, hx + 1 + if door_left { 1 } else { 0 }, g - 1, items::ANVIL, true);
                    put(out, x0, hx + hw - 3 + if door_left { 0 } else { -1 }, g - 1, items::BENCH, true);
                } else if rnd.next_double() < 0.5 {
                    put(out, x0, if door_left { hx + hw - 2 } else { hx + 1 }, g - 1, items::CHEST, true);
                }
            }
            // lamp posts between the houses
            for i in 0..st.houses.len().saturating_sub(1) {
                let a = st.houses[i];
                let lx = a[0] + a[1] + 1;
                for y in g - 3..g {
                    put(out, x0, lx, y, items::LOG, true);
                }
                put(out, x0, lx, g - 4, items::TORCH, true);
            }
        } else {
            let cx = st.x0 + st.width / 2;
            // palisade at both ends
            for x in [st.x0, st.x0 + 1, st.x1() - 1, st.x1()] {
                for y in g - 4..g {
                    put(out, x0, x, y, items::LOG, true);
                }
                put(out, x0, x, g - 5, items::SPIKES, true);
            }
            for y in g - 2..g {
                put(out, x0, st.x0, y, items::AIR, true); // a gate to walk in through
                put(out, x0, st.x0 + 1, y, items::AIR, true);
                put(out, x0, st.x1() - 1, y, items::AIR, true);
                put(out, x0, st.x1(), y, items::AIR, true);
            }
            // watchtower
            for y in g - 8..g {
                put(out, x0, cx - 2, y, items::LOG, true);
                put(out, x0, cx + 2, y, items::LOG, true);
            }
            for x in cx - 3..=cx + 3 {
                put(out, x0, x, g - 8, items::PLATFORM, true);
                put(out, x0, x, g - 4, items::PLATFORM, true);
                put(out, x0, x, g - 12, items::ROOF, true);
            }
            for x in cx - 2..=cx + 2 {
                put(out, x0, x, g - 13, items::ROOF, true);
            }
            for dy in [11, 10, 9] {
                put(out, x0, cx - 2, g - dy, items::LOG, true);
                put(out, x0, cx + 2, g - dy, items::LOG, true);
            }
            // tents of red cloth
            for t in [st.x0 + 5, st.x1() - 9] {
                for row in 0..4 {
                    for x in t + row..t + 7 - row {
                        put(out, x0, x, g - 1 - row, items::CLOTH, true);
                    }
                }
            }
            put(out, x0, cx - 6, g - 1, items::TORCH, true); // campfire
            put(out, x0, cx + 5, g - 1, items::CHEST, true);
        }
    }

    fn ore(&self, x: i32, y: i32, depth: i32, stone: i32) -> i32 {
        let (x, y) = (x as f64, y as f64);
        if depth > 66 && self.cleared[2] && noise2(self.s(53), x / 3.0, y / 3.0) > 0.86 {
            return items::AETHER_ORE;
        }
        if depth > 54 && self.cleared[1] && noise2(self.s(51), x / 3.2, y / 3.2) > 0.855 {
            return items::EMBER_ORE;
        }
        if depth > 42 && self.cleared[0] && noise2(self.s(49), x / 3.4, y / 3.4) > 0.85 {
            return items::BLOOD_ORE;
        }
        if depth > 30 && noise2(self.s(47), x / 3.0, y / 3.0) > 0.87 {
            return items::RUBY_ORE;
        }
        if depth > 14 && noise2(self.s(43), x / 3.5, y / 3.5) > 0.83 {
            return items::IRON_ORE;
        }
        if depth > 4 && noise2(self.s(41), x / 4.0, y / 4.0) > 0.80 {
            return items::COAL_ORE;
        }
        stone
    }

    fn raw_tree(&self, x: i32) -> bool {
        let chance = match self.biome(x) {
            ASHLANDS => 0.035,
            FROST => 0.12,
            _ => 0.17,
        };
        hash(self.s(15), x as i64) < chance
    }

    pub fn is_tree(&self, x: i32) -> bool {
        if x.wrapping_abs() < 3 || !self.raw_tree(x) || self.raw_tree(x - 1) || self.raw_tree(x - 2) || self.structure_at(x).is_some() {
            return false;
        }
        let s = self.surface(x);
        (self.surface(x - 1) - s).abs() <= 1 && (self.surface(x + 1) - s).abs() <= 1
    }

    pub fn tree_top(&self, x: i32) -> i32 {
        self.surface(x) - (4 + (hash(self.s(17), x as i64) * 3.0) as i32)
    }
}

impl Level for World {
    fn id(&self) -> LevelId {
        LevelId::World
    }

    fn height(&self) -> i32 {
        HEIGHT
    }

    fn outdoors(&self) -> bool {
        true
    }

    fn get(&self, x: i32, y: i32) -> i32 {
        if y < 0 {
            return items::AIR;
        }
        if y >= HEIGHT {
            return items::BEDROCK;
        }
        self.chunk(floor_div_i(x, CHUNK))[(floor_mod_i(x, CHUNK) * HEIGHT + y) as usize] as i32
    }

    fn set(&mut self, x: i32, y: i32, id: i32) {
        if y < 0 || y >= HEIGHT {
            return;
        }
        let cx = floor_div_i(x, CHUNK);
        let mut chunk = self.chunk(cx);
        self.chunks.get_mut().remove(&cx);
        Rc::make_mut(&mut chunk)[(floor_mod_i(x, CHUNK) * HEIGHT + y) as usize] = id as i8;
        self.chunks.get_mut().insert(cx, chunk);
        self.edits.insert(key(x, y), id);
    }

    fn wall_at(&self, x: i32, y: i32) -> i32 {
        let s = self.surface(x);
        if y <= s {
            if let Some(st) = self.structure_at(x) {
                if st.kind == VILLAGE && y < s && y >= s - 6 && st.houses.iter().any(|h| x > h[0] && x < h[0] + h[1] - 1) {
                    return items::PLANKS;
                }
            }
            return 0;
        }
        let depth = y - s;
        if depth > 38 {
            return items::SHALE;
        }
        if depth > self.dirt_depth(x) {
            return items::STONE;
        }
        Self::sub_block(self.biome(x))
    }

    // ------------------------------------------------------------------ decorations

    fn decor_at(&self, x: i32, y: i32) -> i32 {
        if self.get(x, y) != items::AIR {
            return -1;
        }
        let s = self.surface(x);
        let h = hash(self.s(101), (x as i64 * 7919).wrapping_add(y as i64 * 31));
        let below = self.get(x, y + 1);
        let above = self.get(x, y - 1);
        if y == s - 1 && below == Self::top_block(self.biome(x)) && !self.is_tree(x) {
            return match self.biome(x) {
                ASHLANDS => {
                    if h < 0.10 {
                        2
                    } else if h < 0.13 {
                        3
                    } else {
                        -1
                    }
                }
                FROST => {
                    if h < 0.15 {
                        4
                    } else if h < 0.19 {
                        5
                    } else {
                        -1
                    }
                }
                _ => {
                    if h < 0.30 {
                        0
                    } else if h < 0.38 {
                        1
                    } else {
                        -1
                    }
                }
            };
        }
        let depth = y - s;
        if depth < 3 {
            return -1;
        }
        if items::solid(below) {
            if depth > 55 && h < 0.04 {
                return 12;
            }
            if depth > 40 && h < 0.035 {
                return 8;
            }
            if depth > 30 && h < 0.012 {
                return 11;
            }
            if depth > 22 && h < 0.03 {
                return 7;
            }
            if h < 0.045 {
                return 6;
            }
        }
        if items::solid(above) {
            if depth < 14 && h < 0.10 {
                return 10;
            }
            if h < 0.06 {
                return 9;
            }
            if items::solid(self.get(x - 1, y)) && h < 0.075 {
                return 13;
            }
        }
        -1
    }

    fn edits(&self) -> &JMap<i64, i32> {
        &self.edits
    }

    fn edits_mut(&mut self) -> &mut JMap<i64, i32> {
        &mut self.edits
    }
}

fn smooth(a: f64, b: f64, v: f64) -> f64 {
    let t = f64::max(0.0, f64::min(1.0, (v - a) / (b - a)));
    t * t * (3.0 - 2.0 * t)
}

fn put(out: &mut [i8], x0: i32, x: i32, y: i32, id: i32, force: bool) {
    if x < x0 || x >= x0 + CHUNK || !(0..HEIGHT).contains(&y) {
        return;
    }
    let i = ((x - x0) * HEIGHT + y) as usize;
    if force || out[i] as i32 == items::AIR {
        out[i] = id as i8;
    }
}

// ------------------------------------------------------------------ noise

pub fn hash(seed: i64, x: i64) -> f64 {
    let mut z = (seed as u64)
        .wrapping_mul(0x9E37_79B9_7F4A_7C15)
        .wrapping_add((x as u64).wrapping_mul(0xBF58_476D_1CE4_E5B9));
    z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
    z ^= z >> 31;
    (z >> 11) as f64 * (1.0 / (1u64 << 53) as f64)
}

pub fn noise1(seed: i64, x: f64) -> f64 {
    let i = x.floor() as i64;
    let mut f = x - i as f64;
    f = f * f * (3.0 - 2.0 * f);
    hash(seed, i) * (1.0 - f) + hash(seed, i.wrapping_add(1)) * f
}

pub fn fractal(seed: i64, mut x: f64, octaves: i32) -> f64 {
    let mut sum = 0.0;
    let mut amp = 1.0;
    let mut total = 0.0;
    for o in 0..octaves {
        sum += noise1(seed.wrapping_add(o as i64 * 101), x) * amp;
        total += amp;
        amp *= 0.5;
        x *= 2.0;
    }
    sum / total
}

pub fn noise2(seed: i64, x: f64, y: f64) -> f64 {
    let ix = x.floor() as i64;
    let iy = y.floor() as i64;
    let mut fx = x - ix as f64;
    let mut fy = y - iy as f64;
    fx = fx * fx * (3.0 - 2.0 * fx);
    fy = fy * fy * (3.0 - 2.0 * fy);
    let at = |x: i64, y: i64| hash(seed, x.wrapping_mul(73856093) ^ y.wrapping_mul(19349663));
    let a = at(ix, iy);
    let b = at(ix.wrapping_add(1), iy);
    let c = at(ix, iy.wrapping_add(1));
    let d = at(ix.wrapping_add(1), iy.wrapping_add(1));
    (a * (1.0 - fx) + b * fx) * (1.0 - fy) + (c * (1.0 - fx) + d * fx) * fy
}
