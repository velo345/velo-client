//! Mirrors `Dungeon`: one of the three dungeons, generated from the world seed - a grid of rooms joined by a random
//! maze, traps in the theme's style, chests, a puzzle that unseals the boss arena, and the arena itself.

use crate::items;
use crate::java::{JRandom, SplittableRandom};
use crate::jmap::JMap;
use crate::level::{key, key_x, key_y, Level, LevelId};
use crate::world::hash;
use std::collections::HashSet;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Theme {
    Crypt,
    Foundry,
    Spire,
}

impl Theme {
    pub const ALL: [Theme; 3] = [Theme::Crypt, Theme::Foundry, Theme::Spire];

    pub fn title(self) -> &'static str {
        match self {
            Theme::Crypt => "Crimson Crypt",
            Theme::Foundry => "Sunken Foundry",
            Theme::Spire => "Void Spire",
        }
    }

    pub fn boss(self) -> &'static str {
        match self {
            Theme::Crypt => "Crypt Warden",
            Theme::Foundry => "Furnace Golem",
            Theme::Spire => "Void Herald",
        }
    }

    pub fn brick(self) -> i32 {
        match self {
            Theme::Crypt => items::BRICK_CRYPT,
            Theme::Foundry => items::BRICK_FOUNDRY,
            Theme::Spire => items::BRICK_SPIRE,
        }
    }

    pub fn dark(self) -> u32 {
        match self {
            Theme::Crypt => 0xFF1A0C0F,
            Theme::Foundry => 0xFF1A0E08,
            Theme::Spire => 0xFF0C0816,
        }
    }

    pub fn glow(self) -> u32 {
        match self {
            Theme::Crypt => 0xFF3A1418,
            Theme::Foundry => 0xFF4A2410,
            Theme::Spire => 0xFF2A1450,
        }
    }
}

pub const RW: i32 = 22;
pub const RH: i32 = 12;
pub const COLS: i32 = 5;
pub const ROWS: i32 = 3;
pub const AW: i32 = 36;
pub const AH: i32 = 16;

/// The riddle that seals the arena (picked at random per dungeon).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Riddle {
    Levers,
    Runes,
    Keys,
    Plates,
    Braziers,
    Glyphs,
}

impl Riddle {
    const ALL: [Riddle; 6] = [Riddle::Levers, Riddle::Runes, Riddle::Keys, Riddle::Plates, Riddle::Braziers, Riddle::Glyphs];

    pub fn name(self) -> &'static str {
        match self {
            Riddle::Levers => "LEVERS",
            Riddle::Runes => "RUNES",
            Riddle::Keys => "KEYS",
            Riddle::Plates => "PLATES",
            Riddle::Braziers => "BRAZIERS",
            Riddle::Glyphs => "GLYPHS",
        }
    }
}

pub struct Dungeon {
    pub index: usize,
    pub theme: Theme,
    pub width: i32,
    pub height_tiles: i32,
    tiles: Vec<i8>,
    pub start_x: i32,
    pub start_y: i32,
    /// Boss arena bounds (inclusive interior) and where the boss appears.
    pub arena_x0: i32,
    pub arena_x1: i32,
    pub arena_y0: i32,
    pub arena_y1: i32,
    pub boss_x: f64,
    pub boss_y: f64,
    /// Door tiles: {x, y, id when open}.
    pub doors: Vec<[i32; 3]>,
    pub riddle: Riddle,
    /// Levers / runes / key fragments / plates / braziers / tablets, in order.
    pub puzzle: Vec<[i32; 2]>,
    /// Tablets: the symbol each one has to show.
    pub glyph_target: [i32; 4],
    pub target_x: i32,
    pub target_y: i32,
    keep_clear: HashSet<i32>,
    /// The symbol (0-3) on each rune, and where the plaque hangs.
    pub rune_symbol: [i32; 4],
    pub plaque_x: i32,
    pub plaque_y: i32,
    /// Traps: {x, y, dirX, dirY}.
    pub traps: Vec<[i32; 4]>,
    /// Monsters placed at generation: {x, y, kind}.
    pub spawns: Vec<[i32; 3]>,
    pub boss_defeated: bool,
    edits: JMap<i64, i32>,
}

impl Dungeon {
    pub fn new(world_seed: i64, index: usize) -> Dungeon {
        let theme = Theme::ALL[index];
        let width = COLS * RW + AW;
        let height_tiles = ROWS * RH;
        let mut r = SplittableRandom::new(world_seed.wrapping_mul(31).wrapping_add(index as i64 * 7919).wrapping_add(5));
        let riddle = Riddle::ALL[r.next_int(Riddle::ALL.len() as i32) as usize];
        let mut d = Dungeon {
            index,
            theme,
            width,
            height_tiles,
            tiles: vec![theme.brick() as i8; (width * height_tiles) as usize],
            start_x: 0,
            start_y: 0,
            arena_x0: 0,
            arena_x1: 0,
            arena_y0: 0,
            arena_y1: 0,
            boss_x: 0.0,
            boss_y: 0.0,
            doors: Vec::new(),
            riddle,
            puzzle: Vec::new(),
            glyph_target: [0; 4],
            target_x: 0,
            target_y: 0,
            keep_clear: HashSet::new(),
            rune_symbol: [0; 4],
            plaque_x: 0,
            plaque_y: 0,
            traps: Vec::new(),
            spawns: Vec::new(),
            boss_defeated: false,
            edits: JMap::new(),
        };
        let brick = theme.brick();

        // ---- maze over the room grid (random depth-first) ----
        let start_row = r.next_int(ROWS);
        let mut seen = vec![vec![false; ROWS as usize]; COLS as usize];
        let mut degree = vec![vec![0i32; ROWS as usize]; COLS as usize];
        let mut links: Vec<[i32; 4]> = Vec::new();
        let mut stack: Vec<[i32; 2]> = vec![[0, start_row]];
        seen[0][start_row as usize] = true;
        while let Some(&at) = stack.last() {
            let mut next: Vec<[i32; 2]> = Vec::new();
            for dd in [[1, 0], [-1, 0], [0, 1], [0, -1]] {
                let (nx, ny) = (at[0] + dd[0], at[1] + dd[1]);
                if nx >= 0 && nx < COLS && ny >= 0 && ny < ROWS && !seen[nx as usize][ny as usize] {
                    next.push([nx, ny]);
                }
            }
            if next.is_empty() {
                stack.pop();
                continue;
            }
            let go = next[r.next_int(next.len() as i32) as usize];
            seen[go[0] as usize][go[1] as usize] = true;
            links.push([at[0], at[1], go[0], go[1]]);
            degree[at[0] as usize][at[1] as usize] += 1;
            degree[go[0] as usize][go[1] as usize] += 1;
            stack.push(go);
        }
        // a couple of loops so it isn't a pure tree
        for _ in 0..2 {
            let cx = r.next_int(COLS - 1);
            let cy = r.next_int(ROWS);
            links.push([cx, cy, cx + 1, cy]);
        }

        for cx in 0..COLS {
            for cy in 0..ROWS {
                d.carve(cx * RW + 1, cy * RH + 1, cx * RW + RW - 2, cy * RH + RH - 2, items::AIR);
            }
        }
        for link in &links {
            d.connect(*link, &mut r);
        }

        // ---- the arena (bottom right), sealed by a door from the last room ----
        d.arena_x0 = COLS * RW + 1;
        d.arena_x1 = width - 2;
        d.arena_y1 = height_tiles - 2;
        d.arena_y0 = height_tiles - AH + 1;
        d.carve(d.arena_x0, d.arena_y0, d.arena_x1, d.arena_y1, items::AIR);
        let last_floor = (ROWS - 1) * RH + RH - 2;
        for y in last_floor - 2..=last_floor {
            for x in COLS * RW - 1..=COLS * RW {
                d.set0(x, y, items::DOOR);
                d.doors.push([x, y, items::AIR]);
            }
        }
        // arena ledges to dodge onto
        for x in d.arena_x0 + 4..d.arena_x0 + 10 {
            d.set0(x, d.arena_y1 - 4, items::PLATFORM);
        }
        for x in d.arena_x1 - 9..d.arena_x1 - 3 {
            d.set0(x, d.arena_y1 - 4, items::PLATFORM);
        }
        for x in (d.arena_x0 + d.arena_x1) / 2 - 3..=(d.arena_x0 + d.arena_x1) / 2 + 3 {
            d.set0(x, d.arena_y1 - 8, items::PLATFORM);
        }
        d.set0(d.arena_x0 + 1, d.arena_y0 + 2, items::TORCH);
        d.set0(d.arena_x1 - 1, d.arena_y0 + 2, items::TORCH);
        d.boss_x = (d.arena_x0 + d.arena_x1) as f64 / 2.0 + 0.5;
        d.boss_y = (d.arena_y1 + 1) as f64 - 1e-3;

        // ---- start room ----
        let sx0 = 1;
        let sy0 = start_row * RH + 1;
        let floor = start_row * RH + RH - 2;
        d.set0(sx0 + 2, floor, items::GATE);
        d.start_x = sx0 + 6;
        d.start_y = floor + 1;

        // ---- rooms: roles ----
        let mut rooms: Vec<[i32; 3]> = Vec::new();
        for cx in 0..COLS {
            for cy in 0..ROWS {
                if !(cx == 0 && cy == start_row) {
                    rooms.push([cx, cy, degree[cx as usize][cy as usize]]);
                }
            }
        }
        // dead ends first for the riddle pieces
        JRandom::new(r.next_long()).shuffle(&mut rooms);
        rooms.sort_by(|a, b| a[2].cmp(&b[2]));
        let puzzle_rooms = match riddle {
            Riddle::Runes | Riddle::Plates | Riddle::Glyphs => 1,
            Riddle::Braziers => 4,
            _ => 3,
        };
        for i in 0..rooms.len() {
            let room = rooms[i];
            let rx = room[0] * RW + 1;
            let ry = room[1] * RH + 1;
            let rfloor = room[1] * RH + RH - 2;
            let puzzle_room = (i as i32) < puzzle_rooms;
            // riddle rooms stay plain halls so the pieces can be reached and pushed around
            let template = if puzzle_room && matches!(riddle, Riddle::Plates | Riddle::Glyphs | Riddle::Runes) { 0 } else { r.next_int(6) };
            d.shape_room(rx, ry, rfloor, template, &mut r);
            if puzzle_room {
                d.place_puzzle(rx, rfloor, &mut r);
            } else if (i as i32) < puzzle_rooms + 4 {
                let cx = rx + 4 + r.next_int(RW - 10);
                let fy = d.floor_at(cx, rfloor);
                if fy > 0 {
                    d.set0(cx, fy, items::CHEST);
                }
            }
            if !puzzle_room || matches!(riddle, Riddle::Levers | Riddle::Keys | Riddle::Braziers) {
                d.place_traps(rx, ry, rfloor, &mut r);
            }
            for _ in 0..2 {
                let mx = rx + 3 + r.next_int(RW - 8);
                let kind = r.next_int(2);
                let y = d.floor_at(mx, rfloor) + 1;
                d.spawns.push([mx, y, kind]);
            }
        }
        if riddle == Riddle::Runes {
            // the order is scratched into a wall somewhere else in the dungeon
            let pick = (rooms.len() as i32 - 1).min(puzzle_rooms + r.next_int(1.max(rooms.len() as i32 - puzzle_rooms)));
            let room = rooms[pick as usize];
            d.plaque_x = room[0] * RW + 4 + r.next_int(RW - 12);
            d.plaque_y = room[1] * RH + 3;
        } else {
            d.plaque_x = -100;
        }
        if riddle == Riddle::Glyphs {
            for i in 0..4 {
                d.glyph_target[i] = r.next_int(4);
            }
            d.target_x = COLS * RW - 7;
            d.target_y = (ROWS - 1) * RH + 3;
        }
        for t in 0..2 {
            d.set0(sx0 + 4 + t * 10, sy0 + 2, items::TORCH);
        }
        let _ = brick;
        d
    }

    fn connect(&mut self, link: [i32; 4], r: &mut SplittableRandom) {
        let ax = link[0].min(link[2]);
        let ay = link[1].min(link[3]);
        if link[1] == link[3] {
            // side by side: a doorway at floor level through the double wall
            let floor = ay * RH + RH - 2;
            let wx = ax * RW + RW - 1;
            for y in floor - 2..=floor {
                self.set0(wx, y, items::AIR);
                self.set0(wx + 1, y, items::AIR);
            }
        } else {
            // one above the other: a shaft with platforms every two rows
            let sx = ax * RW + 5 + r.next_int(RW - 12);
            for k in -1..5 {
                self.keep_clear.insert(sx + k);
            }
            let upper_floor = ay * RH + RH - 1;
            let lower_feet = (ay + 1) * RH + RH - 1;
            for x in sx..sx + 3 {
                self.set0(x, upper_floor, items::PLATFORM);
                self.set0(x, upper_floor + 1, items::AIR);
                let mut y = lower_feet - 2;
                while y > upper_floor + 1 {
                    self.set0(x + if (lower_feet - y) / 2 % 2 == 0 { 0 } else { 1 }, y, items::PLATFORM);
                    y -= 2;
                }
            }
        }
    }

    /// The floor's top row at column x in a room (rubble and pits move it), or -1.
    fn floor_at(&self, x: i32, floor: i32) -> i32 {
        for y in floor - 6..=floor + 1 {
            if self.get(x, y) == items::AIR && items::solid(self.get(x, y + 1)) {
                return y;
            }
        }
        -1
    }

    fn clear_column(&self, x: i32, rx: i32) -> bool {
        self.keep_clear.contains(&x) || x <= rx + 2 || x >= rx + RW - 5
    }

    /// Room shapes: 0 hall with ledges, 1 pillar hall, 2 pit room, 3 collapsed room with rubble, 4 climbing room,
    /// 5 alcoves with candles.
    fn shape_room(&mut self, rx: i32, ry: i32, floor: i32, template: i32, r: &mut SplittableRandom) {
        let brick = self.theme.brick();
        match template {
            1 => {
                for k in 0..3 {
                    let x = rx + 5 + k * 5 + r.next_int(2);
                    if self.clear_column(x, rx) || self.clear_column(x + 1, rx) {
                        continue;
                    }
                    let hanging = r.next_boolean();
                    let from = if hanging { ry } else { floor - 2 };
                    let to = if hanging { floor - 3 } else { floor };
                    for y in from..=to {
                        self.set0(x, y, brick);
                        self.set0(x + 1, y, brick);
                    }
                }
                self.decorate_room(rx, ry, floor, r);
            }
            2 => {
                // raise the middle of the floor and sink a pit in it, bridged by a few platforms
                let a = rx + 4;
                let b = rx + RW - 7;
                let p0 = a + 3 + r.next_int(3);
                let p1 = (b - 2).min(p0 + 6 + r.next_int(4));
                for x in a..=b {
                    if self.keep_clear.contains(&x) {
                        continue;
                    }
                    let pit = x >= p0 && x <= p1;
                    let h = self.hazard();
                    self.set0(x, floor, if pit { h } else { brick });
                    self.set0(x, floor - 1, if pit { items::AIR } else { brick });
                }
                let mut x = p0 + 1;
                while x <= p1 - 1 {
                    self.set0(x, floor - 4, items::PLATFORM);
                    self.set0(x + 1, floor - 4, if self.theme == Theme::Spire { items::CRUMBLE } else { items::PLATFORM });
                    x += 3;
                }
                let tx = rx + 3 + r.next_int(5);
                self.set0(tx, ry + 2, items::TORCH);
            }
            3 => {
                for _ in 0..3 {
                    let cx = rx + 5 + r.next_int(RW - 12);
                    let hgt = 1 + r.next_int(3);
                    for dx in -hgt..=hgt {
                        let x = cx + dx;
                        if self.clear_column(x, rx) {
                            continue;
                        }
                        for y in floor - (hgt - dx.abs()) + 1..=floor {
                            self.set0(x, y, brick);
                        }
                    }
                }
                // a broken chunk of ceiling
                let cx = rx + 6 + r.next_int(RW - 14);
                for x in cx..cx + 3 {
                    if !self.clear_column(x, rx) {
                        self.set0(x, ry, brick);
                        let id = if r.next_boolean() { brick } else { items::AIR };
                        self.set0(x, ry + 1, id);
                    }
                }
            }
            4 => {
                // zigzag of short platforms up to the ceiling (often with a chest up there)
                let mut y = floor - 2;
                let mut k = 0;
                while y > ry + 1 {
                    let x = if k % 2 == 0 { rx + 4 } else { rx + RW - 10 };
                    for dx in 0..4 {
                        if self.get(x + dx, y) == items::AIR {
                            self.set0(x + dx, y, if self.theme == Theme::Spire && k % 3 == 2 { items::CRUMBLE } else { items::PLATFORM });
                        }
                    }
                    y -= 2;
                    k += 1;
                }
                if self.get(rx + RW - 8, ry + 1) == items::AIR && r.next_boolean() {
                    self.set0(rx + RW - 8, ry + 1, items::CHEST);
                    self.set0(rx + RW - 8, ry + 2, items::PLATFORM);
                }
            }
            5 => {
                // niches in the back wall with candles, the floor between kept clear
                for k in 0..4 {
                    let x = rx + 3 + k * 4;
                    self.set0(x, ry + 3, items::TORCH);
                    self.set0(x, ry + 4, items::PLATFORM);
                }
                self.decorate_room(rx, ry, floor, r);
            }
            _ => self.decorate_room(rx, ry, floor, r),
        }
    }

    fn hazard(&self) -> i32 {
        if self.theme == Theme::Foundry {
            items::LAVA
        } else {
            items::SPIKES
        }
    }

    fn decorate_room(&mut self, rx: i32, ry: i32, floor: i32, r: &mut SplittableRandom) {
        let ledges = 1 + r.next_int(2);
        for _ in 0..ledges {
            let y = floor - 3 - r.next_int(3);
            let x0 = rx + 2 + r.next_int(RW - 10);
            let len = 4 + r.next_int(4);
            let crumble = self.theme == Theme::Spire && r.next_boolean();
            for x in x0..x0 + len {
                if self.get(x, y) == items::AIR {
                    self.set0(x, y, if crumble { items::CRUMBLE } else { items::PLATFORM });
                }
            }
        }
        let a = rx + 3 + r.next_int(5);
        self.set0(a, ry + 2, items::TORCH);
        let b = rx + RW - 6 - r.next_int(5);
        self.set0(b, ry + 2, items::TORCH);
    }

    fn place_puzzle(&mut self, rx: i32, floor: i32, r: &mut SplittableRandom) {
        let brick = self.theme.brick();
        match self.riddle {
            Riddle::Levers => {
                let x = rx + 5 + r.next_int(RW - 12);
                let fy = self.floor_at(x, floor);
                let y = if fy > 0 { fy } else { floor };
                self.set0(x, y, items::LEVER);
                self.puzzle.push([x, y]);
            }
            Riddle::Runes => {
                let order = shuffled(r);
                for i in 0..4 {
                    let x = rx + 3 + i * 4;
                    self.set0(x, floor, items::RUNE);
                    self.puzzle.push([x, floor]);
                    self.rune_symbol[i as usize] = order[i as usize];
                }
            }
            Riddle::Keys => {
                let x = rx + 5 + r.next_int(RW - 12);
                let y = floor - 4;
                self.set0(x, y, items::KEY_FRAG);
                for dx in -1..=1 {
                    self.set0(x + dx, y + 1, items::PLATFORM);
                }
                self.puzzle.push([x, y]);
            }
            Riddle::Plates => {
                // plates sunk into the floor, crates elsewhere in the room (one up on a ledge)
                let n = 2 + r.next_int(2);
                for i in 0..n {
                    let x = rx + 4 + i * 3;
                    self.set0(x, floor + 1, items::PLATE);
                    self.puzzle.push([x, floor + 1]);
                }
                for i in 0..n {
                    let x = rx + RW - 7 - i * 2;
                    if i == n - 1 {
                        // up on a ledge: has to be pushed off
                        for dx in -2..=1 {
                            self.set0(x - 3 + dx, floor - 1, brick);
                            self.set0(x - 3 + dx, floor, brick);
                        }
                        self.set0(x - 4, floor - 2, items::CRATE);
                    } else {
                        self.set0(x, floor, items::CRATE);
                    }
                }
            }
            Riddle::Braziers => {
                let x = rx + 5 + r.next_int(RW - 12);
                let fy = self.floor_at(x, floor);
                let y = if fy > 0 { fy } else { floor };
                self.set0(x, y, items::BRAZIER);
                self.puzzle.push([x, y]);
            }
            Riddle::Glyphs => {
                for i in 0..4 {
                    let x = rx + 4 + i * 4;
                    let g = items::GLYPH + r.next_int(4);
                    self.set0(x, floor, g);
                    self.puzzle.push([x, floor]);
                }
            }
        }
    }

    fn place_traps(&mut self, rx: i32, ry: i32, floor: i32, r: &mut SplittableRandom) {
        let brick = self.theme.brick();
        match self.theme {
            Theme::Crypt => {
                let x = rx + 4 + r.next_int(RW - 10);
                for i in 0..3 {
                    if self.get(x + i, floor) == items::AIR {
                        self.set0(x + i, floor, items::SPIKES);
                    }
                }
                let left = r.next_boolean();
                let wx = if left { rx - 1 } else { rx + RW - 2 };
                if self.get(wx, floor - 1) == brick {
                    self.set0(wx, floor - 1, items::TRAP);
                    self.traps.push([wx, floor - 1, if left { 1 } else { -1 }, 0]);
                }
            }
            Theme::Foundry => {
                let x = rx + 4 + r.next_int(RW - 10);
                for i in 0..3 {
                    if self.get(x + i, floor + 1) == brick && self.get(x + i, floor) == items::AIR {
                        self.set0(x + i, floor + 1, items::LAVA);
                    }
                }
                let vx = rx + 3 + r.next_int(RW - 6);
                if self.get(vx, floor + 1) == brick && self.get(vx, floor) == items::AIR {
                    self.set0(vx, floor + 1, items::TRAP);
                    self.traps.push([vx, floor + 1, 0, -1]);
                }
            }
            Theme::Spire => {
                let x = rx + 4 + r.next_int(RW - 10);
                if self.get(x, floor + 1) == brick && self.get(x + 1, floor + 1) == brick {
                    self.set0(x, floor + 1, items::SPIKES);
                    self.set0(x + 1, floor + 1, items::SPIKES);
                }
                let left = r.next_boolean();
                let wx = if left { rx - 1 } else { rx + RW - 2 };
                if self.get(wx, ry + 3) == brick {
                    self.set0(wx, ry + 3, items::TRAP);
                    self.traps.push([wx, ry + 3, if left { 1 } else { -1 }, 0]);
                }
            }
        }
    }

    fn carve(&mut self, x0: i32, y0: i32, x1: i32, y1: i32, id: i32) {
        for x in x0..=x1 {
            for y in y0..=y1 {
                self.set0(x, y, id);
            }
        }
    }

    /// Generation write (not an edit).
    fn set0(&mut self, x: i32, y: i32, id: i32) {
        if x >= 0 && x < self.width && y >= 0 && y < self.height_tiles {
            self.tiles[(y * self.width + x) as usize] = id as i8;
        }
    }

    /// Re-applies saved / received edits on top of the generated layout.
    pub fn apply_edits(&mut self) {
        let list: Vec<(i64, i32)> = self.edits.iter().map(|(k, v)| (*k, *v)).collect();
        for (k, id) in list {
            let (x, y) = (key_x(k), key_y(k));
            if x >= 0 && x < self.width && y >= 0 && y < self.height_tiles {
                self.tiles[(y * self.width + x) as usize] = id as i8;
            }
        }
    }

    /// True when the riddle that seals the arena is solved (judged from the blocks, so it syncs by itself).
    pub fn solved(&self) -> bool {
        !self.puzzle.is_empty() && self.progress() == self.puzzle.len() as i32
    }

    pub fn progress(&self) -> i32 {
        let mut done = 0;
        for (i, p) in self.puzzle.iter().enumerate() {
            let id = self.get(p[0], p[1]);
            let ok = match self.riddle {
                Riddle::Levers => id == items::LEVER_ON,
                Riddle::Runes => id == items::RUNE_LIT,
                Riddle::Keys => id != items::KEY_FRAG,
                Riddle::Plates => self.get(p[0], p[1] - 1) == items::CRATE,
                Riddle::Braziers => id == items::BRAZIER_LIT,
                Riddle::Glyphs => id == items::GLYPH + self.glyph_target[i],
            };
            if ok {
                done += 1;
            }
        }
        done
    }

    pub fn door_open(&self) -> bool {
        self.doors.is_empty() || self.get(self.doors[0][0], self.doors[0][1]) != items::DOOR
    }

    pub fn in_arena(&self, x: f64, y: f64) -> bool {
        x >= self.arena_x0 as f64 && x <= (self.arena_x1 + 1) as f64 && y >= self.arena_y0 as f64 && y <= self.arena_y1 as f64 + 1.5
    }
}

fn shuffled(r: &mut SplittableRandom) -> [i32; 4] {
    let mut order = [0, 1, 2, 3];
    for i in (1..=3).rev() {
        let j = r.next_int(i as i32 + 1) as usize;
        order.swap(i, j);
    }
    order
}

impl Level for Dungeon {
    fn id(&self) -> LevelId {
        LevelId::Dungeon(self.index)
    }

    fn height(&self) -> i32 {
        self.height_tiles
    }

    fn outdoors(&self) -> bool {
        false
    }

    fn ambient(&self) -> f64 {
        0.12
    }

    fn get(&self, x: i32, y: i32) -> i32 {
        if x < 0 || x >= self.width || y < 0 || y >= self.height_tiles {
            return self.theme.brick();
        }
        self.tiles[(y * self.width + x) as usize] as i32
    }

    fn set(&mut self, x: i32, y: i32, id: i32) {
        if x >= 0 && x < self.width && y >= 0 && y < self.height_tiles {
            self.tiles[(y * self.width + x) as usize] = id as i8;
            self.edits.insert(key(x, y), id);
        }
    }

    fn wall_at(&self, _x: i32, _y: i32) -> i32 {
        self.theme.brick()
    }

    fn decor_at(&self, x: i32, y: i32) -> i32 {
        if self.get(x, y) != items::AIR {
            return -1;
        }
        let h = hash(self.index as i64 * 131 + 7, (x as i64).wrapping_mul(7919).wrapping_add(y as i64 * 31));
        let floor = items::solid(self.get(x, y + 1));
        let ceiling = items::solid(self.get(x, y - 1));
        match self.theme {
            Theme::Crypt => {
                if floor && h < 0.06 {
                    return if h < 0.03 { 11 } else { 3 };
                }
                if ceiling && h < 0.08 {
                    return 13;
                }
            }
            Theme::Foundry => {
                if floor && h < 0.07 {
                    return 12;
                }
                if ceiling && h < 0.05 {
                    return 9;
                }
            }
            Theme::Spire => {
                if floor && h < 0.08 {
                    return 8;
                }
                if ceiling && h < 0.05 {
                    return 9;
                }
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
