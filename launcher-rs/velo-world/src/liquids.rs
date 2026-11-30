//! Mirrors `Liquids`: finite water and lava that fall, spread and settle; where they meet, stone forms.

use crate::items;
use crate::java::{JRandom, Unseeded};
use crate::level::{key, key_x, key_y};
use std::collections::{HashMap, HashSet, VecDeque};

/// The level a flow runs in. `set` is the game's block change (so the party and the save see it); the flow wakes the
/// neighbours itself right after.
pub trait Flow {
    fn get(&self, x: i32, y: i32) -> i32;
    fn height(&self) -> i32;
    fn set(&mut self, x: i32, y: i32, id: i32);
}

const EMPTY: f32 = 0.02;

pub struct Liquids {
    amounts: HashMap<i64, f32>,
    water: VecDeque<i64>,
    lava: VecDeque<i64>,
    queued: HashSet<i64>,
    random: JRandom,
    water_clock: f64,
    lava_clock: f64,
    scan_clock: f64,
}

pub fn liquid(id: i32) -> bool {
    id == items::WATER || id == items::LAVA
}

impl Default for Liquids {
    fn default() -> Self {
        Liquids {
            amounts: HashMap::new(),
            water: VecDeque::new(),
            lava: VecDeque::new(),
            queued: HashSet::new(),
            random: JRandom::unseeded(Unseeded::Liquids),
            water_clock: 0.0,
            lava_clock: 0.0,
            scan_clock: 0.0,
        }
    }
}

impl Liquids {
    /// How full a liquid cell is (1 = a whole block); `id` is what the level has there.
    pub fn amount_of(&self, id: i32, x: i32, y: i32) -> f32 {
        if !liquid(id) {
            return 0.0;
        }
        self.amounts.get(&key(x, y)).copied().unwrap_or(1.0)
    }

    fn amount(&self, level: &impl Flow, x: i32, y: i32) -> f32 {
        self.amount_of(level.get(x, y), x, y)
    }

    /// Something changed at (x, y): its liquid neighbours may move now.
    pub fn touch(&mut self, height: i32, get: impl Fn(i32, i32) -> i32, x: i32, y: i32) {
        for dx in -1..=1 {
            for dy in -1..=1 {
                self.wake(height, &get, x.wrapping_add(dx), y.wrapping_add(dy));
            }
        }
    }

    fn wake(&mut self, height: i32, get: &impl Fn(i32, i32) -> i32, x: i32, y: i32) {
        if y < 0 || y >= height {
            return;
        }
        let id = get(x, y);
        if !liquid(id) {
            return;
        }
        let k = key(x, y);
        if self.queued.insert(k) {
            if id == items::WATER {
                self.water.push_back(k);
            } else {
                self.lava.push_back(k);
            }
        }
    }

    /// Runs the flow (host / single player only). `x0..x1, y0..y1`: what's on screen, for the scan.
    #[allow(clippy::too_many_arguments)]
    pub fn update(&mut self, level: &mut impl Flow, dt: f64, x0: i32, x1: i32, y0: i32, y1: i32) {
        self.scan_clock -= dt;
        if self.scan_clock <= 0.0 {
            self.scan_clock = 0.5;
            for x in x0..=x1 {
                for y in y0.max(0)..=(level.height() - 2).min(y1) {
                    let id = level.get(x, y);
                    if liquid(id) && (self.open(level, x, y + 1, id) || self.open(level, x - 1, y, id) || self.open(level, x + 1, y, id)) {
                        self.wake(level.height(), &|a, b| level.get(a, b), x, y);
                    }
                }
            }
        }
        self.water_clock += dt;
        while self.water_clock >= 1.0 / 30.0 {
            self.water_clock -= 1.0 / 30.0;
            self.step(level, items::WATER);
        }
        self.lava_clock += dt;
        while self.lava_clock >= 1.0 / 7.0 {
            self.lava_clock -= 1.0 / 7.0;
            self.step(level, items::LAVA);
        }
    }

    /// Room for liquid of type `id` at (x, y): air, or the same liquid not yet full.
    fn open(&self, level: &impl Flow, x: i32, y: i32, id: i32) -> bool {
        if y < 0 || y >= level.height() {
            return false;
        }
        let at = level.get(x, y);
        at == items::AIR || (at == id && self.amount(level, x, y) < 0.99)
    }

    fn step(&mut self, level: &mut impl Flow, id: i32) {
        let queue_len = if id == items::WATER { self.water.len() } else { self.lava.len() };
        for _ in 0..queue_len.min(600) {
            let k = if id == items::WATER { self.water.pop_front() } else { self.lava.pop_front() };
            let Some(k) = k else { break };
            self.queued.remove(&k);
            self.flow(level, key_x(k), key_y(k), id);
        }
    }

    fn flow(&mut self, level: &mut impl Flow, x: i32, y: i32, id: i32) {
        if level.get(x, y) != id {
            self.amounts.remove(&key(x, y));
            return;
        }
        let other = if id == items::WATER { items::LAVA } else { items::WATER };
        let mut a = self.amount(level, x, y);
        let start = a;
        let mut moved = false;
        // down first
        if y + 1 < level.height() {
            let below = level.get(x, y + 1);
            if below == items::AIR || below == id {
                let ba = if below == items::AIR { 0.0 } else { self.amount(level, x, y + 1) };
                let m = a.min(1.0 - ba);
                if m > 0.001 {
                    a -= m;
                    self.put(level, x, y + 1, id, ba + m);
                    moved = true;
                }
            } else if below == other {
                // water meets lava: the lava cools to stone
                self.put(level, x, y + if id == items::WATER { 1 } else { 0 }, items::STONE, 0.0);
                if id == items::LAVA {
                    return;
                }
                a = (a - 0.3).max(0.0);
                moved = true;
            }
        }
        // then even out sideways (only standing liquid spreads, and never thinner than a film)
        if a > EMPTY * 2.0 && !(y + 1 < level.height() && self.open(level, x, y + 1, id) && level.get(x, y + 1) == items::AIR) {
            let first = if self.random.next_boolean() { 1 } else { -1 };
            for s in 0..2 {
                let dx = if s == 0 { first } else { -first };
                let side = level.get(x + dx, y);
                if side == other {
                    self.put(level, if id == items::WATER { x + dx } else { x }, y, items::STONE, 0.0);
                    if id == items::LAVA {
                        return;
                    }
                    a = (a - 0.3).max(0.0);
                    moved = true;
                    continue;
                }
                if side != items::AIR && side != id {
                    continue;
                }
                let na = if side == items::AIR { 0.0 } else { self.amount(level, x + dx, y) };
                if a > na + 0.02 {
                    let give = (a - na) / 3.0;
                    if side == items::AIR && give < EMPTY {
                        continue;
                    }
                    a -= give;
                    self.put(level, x + dx, y, id, na + give);
                    moved = true;
                }
            }
        }
        if a != start || moved {
            self.put(level, x, y, if a < EMPTY { items::AIR } else { id }, a);
            let h = level.height();
            self.touch(h, |a, b| level.get(a, b), x, y);
        }
    }

    /// Writes a cell: the block through the game when it changes, the amount here.
    fn put(&mut self, level: &mut impl Flow, x: i32, y: i32, id: i32, amount: f32) {
        let k = key(x, y);
        if !liquid(id) {
            self.amounts.remove(&k);
            if level.get(x, y) != id {
                self.change(level, x, y, id);
            }
            return;
        }
        let clamped = amount.max(0.0).min(1.0);
        if clamped >= 0.995 {
            self.amounts.remove(&k);
        } else {
            self.amounts.insert(k, clamped);
        }
        if level.get(x, y) != id {
            self.change(level, x, y, id);
        }
        let h = level.height();
        self.wake(h, &|a, b| level.get(a, b), x, y);
    }

    fn change(&mut self, level: &mut impl Flow, x: i32, y: i32, id: i32) {
        level.set(x, y, id);
        let h = level.height();
        self.touch(h, |a, b| level.get(a, b), x, y);
    }

    /// For the determinism gate (silent while nothing ever happened in this level's liquids).
    pub fn dump(&self, level: &str, out: &mut String) {
        use crate::gate_fmt::{d, fnv};
        use std::fmt::Write;
        if self.amounts.is_empty() && self.water.is_empty() && self.lava.is_empty() && self.water_clock == 0.0 && self.lava_clock == 0.0 {
            return;
        }
        let mut keys: Vec<_> = self.amounts.keys().copied().collect();
        keys.sort();
        let a: String = keys.iter().map(|k| format!("{k}={:08x};", self.amounts[k].to_bits())).collect();
        let q = |v: &VecDeque<i64>| v.iter().map(|k| format!("{k};")).collect::<String>();
        let _ = writeln!(
            out,
            "L {level} {} {:x} water={} {:x} lava={} {:x} clocks={},{},{}",
            keys.len(),
            fnv(&a),
            self.water.len(),
            fnv(&q(&self.water)),
            self.lava.len(),
            fnv(&q(&self.lava)),
            d(self.water_clock),
            d(self.lava_clock),
            d(self.scan_clock)
        );
    }

    /// Forgets the amounts (a new world).
    pub fn clear(&mut self) {
        self.amounts.clear();
        self.water.clear();
        self.lava.clear();
        self.queued.clear();
    }
}
