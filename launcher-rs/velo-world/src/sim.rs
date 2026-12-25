//! Mirrors `Sim`: everything alive in one level - monsters, the boss, projectiles, traps and crumbling ledges. The
//! host (or a solo player) runs it for real; a party guest runs a mirror that only glides the monsters to where the
//! host says they are and flies the projectiles it was told about.

use crate::actors::{self, Mob, Proj};
use crate::fdlibm::{self, atan2, cos, hypot, pow, sin};
use crate::dungeon::{Dungeon, Riddle, Theme};
use crate::items;
use crate::java::{signum, JRandom, SplittableRandom};
use crate::level::LevelId;
use crate::world::{self, World};
use std::collections::HashSet;

/// What a sim needs from the game around it: the blocks of its level, and the game's reactions.
pub trait Host {
    fn sound(&mut self, name: &str, x: f64, y: f64);
    fn burst(&mut self, x: f64, y: f64, argb: u32, n: i32);
    fn shake(&mut self, amount: f64, x: f64, y: f64);
    /// Sets a block and tells the party.
    fn tile(&mut self, level: LevelId, x: i32, y: i32, id: i32);
    /// A projectile was fired (the host tells the guests).
    fn fired(&mut self, level: LevelId, p: &Proj);
    fn killed(&mut self, level: LevelId, mob: &Mob, killer: &str);
    fn boss_down(&mut self, level: LevelId, boss: &Mob, killer: &str);
    fn announce(&mut self, text: &str);
    /// A little word over something (CLANK, EXPOSED...).
    fn text(&mut self, x: f64, y: f64, text: &str);
    /// Far enough along for the map trader (an iron pickaxe or better).
    fn trader_unlocked(&self) -> bool {
        true
    }
    fn get(&self, level: LevelId, x: i32, y: i32) -> i32;
    fn height(&self, level: LevelId) -> i32;
    fn world(&self) -> &World;
    fn dungeon(&self, index: usize) -> &Dungeon;
}

#[derive(Debug, Clone, PartialEq)]
pub struct Target {
    pub who: String,
    pub x: f64,
    pub y: f64,
}

/// Java's `ConcurrentModificationException`: a boss added monsters while the list was being walked, so the rest of
/// that frame's update never ran.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Cme;

const IDLE: i32 = 0;
const CHARGE: i32 = 1;
const LEAP: i32 = 2;
const VOLLEY: i32 = 3;
const ERUPT: i32 = 4;
const SLAM: i32 = 5;
const BARRAGE: i32 = 6;
const TELEPORT: i32 = 7;
const RING: i32 = 8;
const HOMING: i32 = 9;
const SUMMON: i32 = 10;
const DIVE: i32 = 11;
const STUN: i32 = 12;

pub struct Sim {
    pub level: LevelId,
    pub dungeon: Option<usize>,
    pub mobs: Vec<Mob>,
    pub projectiles: Vec<Proj>,
    pub random: SplittableRandom,
    next_id: i32,
    spawn_timer: f64,
    trap_clock: f64,
    crumbles: Vec<[f64; 4]>,
    /// The boss's mob id.
    pub boss: Option<i32>,
    boss_introduced: bool,
    mod_count: u64,
    peopled: HashSet<i32>,
    people_clock: f64,
    minion_clock: f64,
    brazier_clock: f64,
    crystal_timer: f64,
}

fn clamp(v: f64, lo: f64, hi: f64) -> f64 {
    f64::max(lo, f64::min(hi, v))
}

impl Sim {
    pub fn new(level: LevelId) -> Sim {
        Sim::with_random(level, SplittableRandom::unseeded())
    }

    pub fn with_random(level: LevelId, random: SplittableRandom) -> Sim {
        Sim {
            level,
            dungeon: if let LevelId::Dungeon(i) = level { Some(i) } else { None },
            mobs: Vec::new(),
            projectiles: Vec::new(),
            random,
            next_id: 1,
            spawn_timer: 5.0,
            trap_clock: 0.0,
            crumbles: Vec::new(),
            boss: None,
            boss_introduced: false,
            mod_count: 0,
            peopled: HashSet::new(),
            people_clock: 0.0,
            minion_clock: 0.0,
            brazier_clock: 0.0,
            crystal_timer: 0.0,
        }
    }

    fn id(&mut self) -> i32 {
        let id = self.next_id;
        self.next_id += 1;
        id
    }

    fn add(&mut self, m: Mob) {
        self.mobs.push(m);
        self.mod_count += 1;
    }

    /// Dungeon monsters placed at generation (host / solo only).
    pub fn populate(&mut self, h: &dyn Host) {
        let Some(di) = self.dungeon else { return };
        let d = h.dungeon(di);
        let kinds = [[actors::CRYPT_SLIME, actors::SKELETON], [actors::MAGMA_SLIME, actors::IMP], [actors::VOID_WISP, actors::STALKER]];
        for s in &d.spawns {
            let kind = kinds[d.index][s[2] as usize];
            let lift = if actors::stats(kind)[4] == actors::FLY { 2.0 } else { 0.0 };
            let id = self.id();
            let mob = Mob::new(id, kind, s[0] as f64 + 0.5, s[1] as f64 - lift - 1e-3);
            self.add(mob);
        }
    }

    pub fn find(&self, id: i32) -> Option<usize> {
        self.mobs.iter().position(|m| m.id == id)
    }

    pub fn boss_mob(&self) -> Option<&Mob> {
        self.boss.and_then(|id| self.find(id)).map(|i| &self.mobs[i])
    }

    // ------------------------------------------------------------------ update

    pub fn update(&mut self, h: &mut dyn Host, dt: f64, targets: &[Target], authoritative: bool) -> Result<(), Cme> {
        self.update_projectiles(h, dt, authoritative);
        if !authoritative {
            for m in self.mobs.iter_mut() {
                let k = 1.0 - fdlibm::exp(-dt * 12.0);
                m.vx = (m.nx - m.x) / f64::max(dt, 1e-3) * 0.2;
                m.x += (m.nx - m.x) * k;
                m.y += (m.ny - m.y) * k;
                m.anim += dt;
                m.hurt -= dt;
                m.tele -= dt;
            }
            return Ok(());
        }
        if targets.is_empty() {
            return Ok(());
        }
        self.trap_clock += dt;
        self.update_traps(h, targets);
        self.update_crumbles(h, dt, targets);
        self.update_dungeon(h, targets);
        self.spawn(h, dt, targets);
        self.people_structures(h, dt, targets);
        let mut i = 0;
        let mut expected = self.mod_count;
        while i != self.mobs.len() {
            if self.mod_count != expected {
                return Err(Cme);
            }
            let mut m = self.mobs[i].clone();
            m.anim += dt;
            m.hurt -= dt;
            m.tele -= dt;
            m.life -= dt;
            let t = nearest(targets, m.x, m.y).clone();
            let dist = (t.x - m.x).abs();
            let settled = !m.home.is_nan();
            if (self.dungeon.is_none() && dist > (if settled { 95.0 } else { 56.0 }) && !m.boss())
                || m.y > h.height(self.level) as f64 + 4.0
                || m.life <= 0.0
            {
                if settled {
                    self.peopled.remove(&(m.timer2_home as i32));
                }
                self.mobs.remove(i);
                self.mod_count += 1;
                expected = self.mod_count;
                continue;
            }
            m.facing = if t.x >= m.x { 1 } else { -1 };
            match m.behaviour() {
                actors::HOP => self.hop(h, &mut m, &t, dt),
                actors::FLY => self.fly(h, &mut m, &t, dt),
                actors::WALK => self.walk(h, &mut m, &t, dt),
                actors::BOSS => self.boss_update(h, &mut m, &t, dt),
                actors::WANDER => self.wander(h, &mut m, &t, dt),
                actors::FLOAT => {
                    m.vx = 0.0;
                    m.y = m.ny + sin(m.anim * 1.8 + m.id as f64) * 0.3;
                }
                _ => self.stand_still(h, &mut m, dt),
            }
            self.mobs[i] = m;
            i += 1;
        }
        Ok(())
    }

    // ------------------------------------------------------------------ movement helpers

    fn solid(&self, h: &dyn Host, x: i32, y: i32) -> bool {
        items::solid(h.get(self.level, x, y))
    }

    fn box_hits(&self, h: &dyn Host, x0: f64, y0: f64, x1: f64, y1: f64) -> bool {
        for x in (x0.floor() as i32)..=((x1 - 1e-6).floor() as i32) {
            for y in (y0.floor() as i32)..=((y1 - 1e-6).floor() as i32) {
                if self.solid(h, x, y) {
                    return true;
                }
            }
        }
        false
    }

    fn blocked(&self, h: &dyn Host, m: &Mob, x: f64, feet: f64) -> bool {
        self.box_hits(h, x - m.half_w(), feet - m.tall(), x + m.half_w(), feet)
    }

    /// Gravity + collisions (with one-way platforms) for walking/hopping monsters.
    fn physics(&self, h: &dyn Host, m: &mut Mob, dt: f64) {
        m.vy = f64::min(26.0, m.vy + 34.0 * dt);
        let nx = m.x + m.vx * dt;
        if !self.blocked(h, m, nx, m.y) {
            m.x = nx;
        } else if m.on_ground && m.behaviour() == actors::WALK && !self.blocked(h, m, nx, m.y - 1.05) {
            m.y -= 1.05; // step up
            m.x = nx;
        } else {
            m.vx = 0.0;
            m.timer2 += 1.0;
        }
        let before = m.y;
        let ny = m.y + m.vy * dt;
        if m.vy > 0.0 {
            let row = ny.floor() as i32;
            let mut landed = false;
            if row > (before - 1e-6).floor() as i32 || before.floor() == before {
                for x in ((m.x - m.half_w()).floor() as i32)..=((m.x + m.half_w() - 1e-6).floor() as i32) {
                    if h.get(self.level, x, row) == items::PLATFORM && before <= row as f64 + 1e-3 {
                        landed = true;
                    }
                }
            }
            if landed {
                m.y = row as f64 - 1e-4;
                m.vy = 0.0;
                m.on_ground = true;
                return;
            }
        }
        if !self.blocked(h, m, m.x, ny) {
            m.y = ny;
            m.on_ground = false;
        } else {
            if m.vy > 0.0 {
                m.y = ny.floor() - 1e-4;
                m.on_ground = true;
            }
            m.vy = 0.0;
        }
    }

    fn hop(&mut self, h: &mut dyn Host, m: &mut Mob, t: &Target, dt: f64) {
        if m.on_ground {
            m.vx *= pow(0.0005, dt);
            m.timer -= dt;
            if m.timer <= 0.0 {
                m.timer = 0.8 + self.random.next_double() * 1.1;
                let chase = (t.x - m.x).abs() < 22.0;
                m.vy = -8.5 - self.random.next_double() * 3.5 - if m.kind == actors::MAGMA_SLIME { 1.5 } else { 0.0 };
                let dir = if chase {
                    m.facing
                } else if self.random.next_boolean() {
                    1
                } else {
                    -1
                };
                m.vx = dir as f64 * (m.speed() * 0.8 + self.random.next_double() * 1.4);
                m.on_ground = false;
                h.sound("hop", m.x, m.y);
            }
        }
        self.physics(h, m, dt);
    }

    fn walk(&mut self, h: &mut dyn Host, m: &mut Mob, t: &Target, dt: f64) {
        let dx = t.x - m.x;
        let mut want = m.facing as f64 * m.speed();
        if m.kind == actors::SKELETON {
            // keeps its distance and shoots
            let d = dx.abs();
            want = if d < 5.0 {
                -m.facing as f64 * m.speed()
            } else if d > 9.0 {
                m.facing as f64 * m.speed()
            } else {
                0.0
            };
            m.timer -= dt;
            if m.timer <= 0.0 && d < 16.0 {
                m.timer = 1.8 + self.random.next_double();
                self.shoot_at(h, m, t, actors::ARROW, 13.0, 2);
            }
        }
        if m.kind == actors::BANDIT_ARCHER {
            let d = dx.abs();
            want = if d < 6.0 {
                -m.facing as f64 * m.speed()
            } else if d > 11.0 {
                m.facing as f64 * m.speed()
            } else {
                0.0
            };
            m.timer -= dt;
            if m.timer <= 0.0 && d < 17.0 {
                m.timer = 1.6 + self.random.next_double();
                self.shoot_at(h, m, t, actors::ARROW, 15.0, 2);
            }
        }
        if !m.home.is_nan() && dx.abs() > 26.0 {
            // bandits guard their camp: don't chase far
            want = signum(m.home - m.x) * m.speed() * if (m.home - m.x).abs() > 2.0 { 1.0 } else { 0.0 };
        }
        if m.kind == actors::STALKER {
            m.timer -= dt;
            if m.timer <= 0.0 && dx.abs() < 18.0 {
                m.timer = 4.0 + self.random.next_double() * 2.0;
                let tx = t.x - signum(dx) * 2.5;
                if !self.blocked(h, m, tx, t.y) && self.blocked(h, m, tx, t.y + 0.2) {
                    h.burst(m.x, m.y - m.tall() / 2.0, 0xFF6E3FD0, 12);
                    m.x = tx;
                    m.y = t.y;
                    m.tele = 0.35;
                    h.sound("teleport", m.x, m.y);
                    h.burst(m.x, m.y - m.tall() / 2.0, 0xFFB48CFF, 12);
                }
            }
        }
        if dx.abs() > 30.0 {
            want = 0.0;
        }
        m.vx += (want - m.vx) * f64::min(1.0, dt * 8.0);
        if m.on_ground && m.timer2 > 0.0 {
            m.vy = -11.0;
            m.on_ground = false;
            m.timer2 = 0.0;
        }
        self.physics(h, m, dt);
    }

    fn fly(&mut self, h: &mut dyn Host, m: &mut Mob, t: &Target, dt: f64) {
        let tx = t.x + sin(m.anim * 1.3 + m.id as f64) * 2.5;
        let ty = t.y - 1.8 + sin(m.anim * 2.1 + m.id as f64) * 1.2 - if m.kind == actors::IMP { 2.5 } else { 0.0 };
        let max = m.speed();
        m.vx = clamp(m.vx + signum(tx - m.x) * 9.0 * dt, -max, max);
        m.vy = clamp(m.vy + signum(ty - m.y) * 9.0 * dt, -max * 0.8, max * 0.8);
        let nx = m.x + m.vx * dt;
        let ny = m.y + m.vy * dt;
        if self.solid(h, nx.floor() as i32, (m.y - 0.2).floor() as i32) {
            m.vx = -m.vx;
        } else {
            m.x = nx;
        }
        if self.solid(h, m.x.floor() as i32, (ny - 0.2).floor() as i32) || self.solid(h, m.x.floor() as i32, ny.floor() as i32) {
            m.vy = -m.vy;
        } else {
            m.y = ny;
        }
        m.timer -= dt;
        let d = hypot(t.x - m.x, t.y - m.y);
        if m.kind == actors::IMP && m.timer <= 0.0 && d < 14.0 {
            m.timer = 2.2 + self.random.next_double();
            self.shoot_at(h, m, t, actors::FIREBALL, 9.0, 2);
        } else if m.kind == actors::VOID_WISP && m.timer <= 0.0 && d < 12.0 {
            m.timer = 3.0 + self.random.next_double();
            let i = self.shoot_at(h, m, t, actors::ORB, 4.5, 2);
            self.projectiles[i].homing = true;
        } else if m.kind == actors::BAT && self.random.next_double() < dt * 0.3 && d < 10.0 {
            h.sound("bat", m.x, m.y);
        }
    }

    /// Villagers: stroll around their village, stop and look at you when you come close.
    fn wander(&mut self, h: &mut dyn Host, m: &mut Mob, t: &Target, dt: f64) {
        let d = hypot(t.x - m.x, t.y - m.y);
        if d < 3.5 {
            m.vx += (0.0 - m.vx) * f64::min(1.0, dt * 10.0);
        } else {
            m.timer -= dt;
            if m.timer <= 0.0 {
                m.timer = 2.0 + self.random.next_double() * 4.0;
                let home = if m.home.is_nan() { m.x } else { m.home };
                m.move_t = home + (self.random.next_double() - 0.5) * 18.0;
                m.mv = if self.random.next_double() < 0.35 { 0 } else { 1 }; // sometimes just stand
            }
            let want = if m.mv == 1 && (m.move_t - m.x).abs() > 0.5 { signum(m.move_t - m.x) * m.speed() } else { 0.0 };
            m.vx += (want - m.vx) * f64::min(1.0, dt * 6.0);
            if m.vx.abs() > 0.1 {
                m.facing = if m.vx > 0.0 { 1 } else { -1 };
            }
        }
        if m.on_ground && m.timer2 > 0.0 {
            m.vy = -10.0;
            m.on_ground = false;
            m.timer2 = 0.0;
        }
        self.physics(h, m, dt);
    }

    /// Villages and outposts hold their people (by the structure's left edge).
    fn people_structures(&mut self, h: &mut dyn Host, dt: f64, targets: &[Target]) {
        self.people_clock -= dt;
        if self.people_clock > 0.0 || self.dungeon.is_some() {
            return;
        }
        self.people_clock = 1.0;
        for t in targets {
            let near = h.world().structures_near(t.x, 40.0);
            for st in near {
                if !self.peopled.insert(st.x0) {
                    continue;
                }
                let mut r = JRandom::new(st.seed);
                let ground = st.ground;
                if st.kind == world::VILLAGE {
                    let n = 2.max(st.houses.len() as i32);
                    for i in 0..n {
                        let hh = st.houses[(i as usize) % 1.max(st.houses.len())];
                        let id = self.id();
                        let mut v = Mob::new(id, actors::VILLAGER, hh[0] as f64 + hh[1] as f64 / 2.0 + 0.5, ground as f64 - 1e-3);
                        v.home = v.x;
                        v.timer2_home = st.x0 as f64;
                        v.facing = if r.next_boolean() { 1 } else { -1 };
                        self.add(v);
                    }
                } else {
                    let n = 3 + r.next_int(3);
                    for i in 0..n {
                        let kind = if i % 3 == 2 { actors::BANDIT_ARCHER } else { actors::BANDIT };
                        let x = st.x0 as f64 + 4.0 + r.next_double() * (st.width - 8) as f64;
                        let id = self.id();
                        let mut b = Mob::new(id, kind, x, ground as f64 - 1e-3);
                        b.home = st.centre();
                        b.timer2_home = st.x0 as f64;
                        self.add(b);
                    }
                    // one sentry up on the watchtower
                    let id = self.id();
                    let mut sentry = Mob::new(id, actors::BANDIT_ARCHER, st.centre(), ground as f64 - 8.0 - 1e-3);
                    sentry.home = st.centre();
                    sentry.timer2_home = st.x0 as f64;
                    self.add(sentry);
                }
            }
        }
    }

    fn stand_still(&mut self, h: &mut dyn Host, m: &mut Mob, dt: f64) {
        m.vx = 0.0;
        self.physics(h, m, dt);
    }

    /// Fires at a target and returns the index of the new projectile.
    fn shoot_at(&mut self, h: &mut dyn Host, m: &Mob, t: &Target, kind: i32, speed: f64, damage: i32) -> usize {
        let sx = m.x;
        let sy = m.y - m.tall() * 0.65;
        let dx = t.x - sx;
        let dy = (t.y - 1.0) - sy;
        let len = f64::max(0.01, hypot(dx, dy));
        let vx = dx / len * speed;
        let mut vy = dy / len * speed;
        if kind == actors::FIREBALL || kind == actors::ARROW {
            vy -= dx.abs() * if kind == actors::FIREBALL { 0.55 } else { 0.12 }; // lob a little
        }
        let p = Proj::new(kind, sx, sy, vx, vy, damage, true);
        let i = self.fire(h, p);
        h.sound(if kind == actors::ARROW { "bow" } else if kind == actors::FIREBALL { "fire" } else { "orb" }, sx, sy);
        i
    }

    pub fn fire(&mut self, h: &mut dyn Host, p: Proj) -> usize {
        self.projectiles.push(p);
        let i = self.projectiles.len() - 1;
        h.fired(self.level, &self.projectiles[i]);
        i
    }

    // ------------------------------------------------------------------ projectiles

    fn update_projectiles(&mut self, h: &mut dyn Host, dt: f64, authoritative: bool) {
        let mut i = 0;
        while i < self.projectiles.len() {
            let p = &mut self.projectiles[i];
            p.age += dt;
            p.life -= dt;
            p.vy += p.gravity * dt;
            p.x += p.vx * dt;
            p.y += p.vy * dt;
            let mut dead = p.life <= 0.0;
            let (kind, px, py, pvx) = (p.kind, p.x, p.y, p.vx);
            let age = p.age;
            if kind == actors::WAVE {
                // waves hug the floor; they die at walls
                if self.solid(h, (px + signum(pvx) * 0.4).floor() as i32, (py - 0.5).floor() as i32) {
                    dead = true;
                }
            } else if kind != actors::PILLAR && kind != actors::ORB && self.solid(h, px.floor() as i32, py.floor() as i32) {
                dead = true;
                if kind == actors::FIREBALL {
                    h.burst(px, py, 0xFFFF8A2E, 8);
                }
            } else if kind == actors::ORB && self.solid(h, px.floor() as i32, py.floor() as i32) && age > 0.3 {
                dead = true;
            }
            let (hostile, damage) = (self.projectiles[i].hostile, self.projectiles[i].damage);
            if !dead && !hostile && authoritative {
                let mut target = None;
                for m in &self.mobs {
                    if !m.friendly() && (m.x - px).abs() < m.half_w() + 0.2 && py > m.y - m.tall() && py < m.y + 0.1 {
                        target = Some(m.id);
                        break;
                    }
                }
                if let Some(id) = target {
                    self.hit(h, id, damage, signum(pvx), "arrow");
                    dead = true;
                }
            }
            if dead {
                self.projectiles.remove(i);
            } else {
                i += 1;
            }
        }
    }

    // ------------------------------------------------------------------ hits

    /// A hit on a monster (authoritative side). `killer`: "local", a party member's id, or "arrow".
    pub fn hit(&mut self, h: &mut dyn Host, mob_id: i32, damage: i32, dir: f64, killer: &str) {
        let Some(idx) = self.find(mob_id) else { return };
        let mut damage = damage;
        {
            let m = &mut self.mobs[idx];
            if m.friendly() || m.hp <= 0 {
                return;
            }
            if m.boss() && m.mv == -1 {
                return; // roaring between phases: can't be hurt
            }
        }
        let m = self.mobs[idx].clone();
        if m.kind == actors::WARDEN {
            let front = m.facing == -(signum(dir) as i32);
            if m.mv == STUN {
                damage *= 2;
                h.text(m.x, m.y - m.tall(), "EXPOSED");
            } else if front {
                damage = 1.max(crate::java::round(damage as f64 * 0.3) as i32);
                h.text(m.x, m.y - m.tall(), "CLANK");
                h.burst(m.x - dir * 0.8, m.y - m.tall() * 0.6, 0xFFFFE08A, 6);
                h.sound("clank", m.x, m.y);
            }
        } else if m.kind == actors::GOLEM {
            if m.vent > 0.0 {
                damage = crate::java::round(damage as f64 * 1.5) as i32;
                h.text(m.x, m.y - m.tall(), "CORE HIT");
            } else {
                damage = 1.max(crate::java::round(damage as f64 * 0.2) as i32);
                h.text(m.x, m.y - m.tall(), "TOO HOT");
                h.burst(m.x, m.y - m.tall() * 0.5, 0xFFFF8A2E, 5);
                h.sound("clank", m.x, m.y);
            }
        } else if m.kind == actors::HERALD && self.crystals_alive() > 0 {
            h.text(m.x, m.y - m.tall(), "SHIELDED");
            h.burst(m.x, m.y - m.tall() * 0.5, 0xFFB48CFF, 6);
            h.sound("clank", m.x, m.y);
            return;
        }
        if m.kind == actors::VOID_CRYSTAL && m.hp - damage <= 0 {
            h.sound("shatter", m.x, m.y);
            h.shake(6.0, m.x, m.y);
            self.crystal_timer = if self.boss_mob().map_or(false, |b| b.phase > 1) { 7.0 } else { 8.0 };
        }
        {
            let m = &mut self.mobs[idx];
            m.hp -= damage;
            m.hurt = 0.18;
            if !m.boss() {
                m.vx = dir * 7.0;
                m.vy = -5.0;
                m.on_ground = false;
            }
        }
        h.sound("hit", m.x, m.y);
        let m = self.mobs[idx].clone();
        if m.hp <= 0 {
            self.mobs.remove(idx);
            self.mod_count += 1;
            if m.boss() {
                self.boss = None;
                h.boss_down(self.level, &m, killer);
            } else {
                h.sound("mobdie", m.x, m.y);
                h.burst(m.x, m.y - m.tall() / 2.0, color(m.kind), 16);
                h.killed(self.level, &m, killer);
            }
        } else if m.boss() && m.phase == 1 && m.hp < m.max_hp / 2 {
            // phase two: a roar, a shockwave of particles, faster and meaner
            let b = &mut self.mobs[idx];
            b.phase = 2;
            b.mv = -1;
            b.move_t = 0.0;
            h.sound("roar", m.x, m.y);
            h.shake(14.0, m.x, m.y);
            h.announce(&format!("{} is enraged!", actors::name(m.kind)));
        }
    }

    pub fn color_of(kind: i32) -> u32 {
        color(kind)
    }

    // ------------------------------------------------------------------ spawning

    fn spawn(&mut self, h: &mut dyn Host, dt: f64, targets: &[Target]) {
        self.spawn_timer -= dt;
        if self.spawn_timer > 0.0 || self.dungeon.is_some() {
            return;
        }
        // calmer world (2026-11): fewer, slower spawns
        self.spawn_timer = 7.0 + self.random.next_double() * 6.0;
        let hostile = self.mobs.iter().filter(|m| !m.friendly()).count() as i64;
        if hostile >= 1 + targets.len() as i64 || self.random.next_double() < 0.3 {
            return;
        }
        let t = targets[self.random.next_int(targets.len() as i32) as usize].clone();
        let surface = h.world().surface(t.x.floor() as i32);
        let underground = t.y > (surface + 6) as f64;
        let depth = (t.y - surface as f64) as i32;
        for _attempt in 0..14 {
            let side = if self.random.next_boolean() { 1 } else { -1 };
            let x = (t.x + side as f64 * (15.0 + self.random.next_double() * 10.0)).floor() as i32;
            if underground {
                let y = (t.y - 6.0 + self.random.next_double() * 10.0).floor() as i32;
                if h.get(self.level, x, y) != items::AIR || h.get(self.level, x, y - 1) != items::AIR || y <= h.world().surface(x) + 4 {
                    continue;
                }
                let ground = self.solid(h, x, y + 1);
                if ground && depth > 10 && self.random.next_double() < 0.07 && h.trader_unlocked() && !self.mobs.iter().any(|m| m.friendly()) {
                    let id = self.id();
                    let mut trader = Mob::new(id, actors::TRADER, x as f64 + 0.5, (y + 1) as f64 - 1e-3);
                    trader.life = 120.0;
                    self.add(trader);
                    h.announce("You hear someone humming in the dark...");
                    return;
                }
                let cleared = h.world().cleared;
                let mut kind = actors::BAT;
                if ground {
                    let r = self.random.next_double();
                    if cleared[2] && depth > 40 && r < 0.25 {
                        kind = actors::STALKER;
                    } else if cleared[1] && depth > 30 && r < 0.4 {
                        kind = actors::MAGMA_SLIME;
                    } else if cleared[0] && r < 0.5 {
                        kind = actors::SKELETON;
                    } else if r < 0.65 {
                        kind = actors::SLIME;
                    }
                } else if cleared[2] && self.random.next_double() < 0.25 {
                    kind = actors::VOID_WISP;
                }
                let id = self.id();
                self.add(Mob::new(id, kind, x as f64 + 0.5, if ground { (y + 1) as f64 - 1e-3 } else { y as f64 + 0.8 }));
                return;
            }
            let mut y = 1;
            while y < world::HEIGHT - 1 && !self.solid(h, x, y) {
                y += 1;
            }
            if (y as f64 - t.y).abs() > 14.0 || h.get(self.level, x, y - 1) != items::AIR {
                continue;
            }
            if let Some(st) = h.world().structure_at(x) {
                if st.kind == world::VILLAGE {
                    continue;
                }
            }
            let biome = h.world().biome(x);
            let r = self.random.next_double();
            let mut kind = if biome == world::ASHLANDS {
                actors::SCUTTLER
            } else if biome == world::FROST {
                actors::FROST_WISP
            } else {
                actors::SLIME
            };
            let cleared = h.world().cleared;
            if cleared[2] && r < 0.2 {
                kind = actors::STALKER;
            } else if cleared[1] && r < 0.4 {
                kind = actors::IMP;
            } else if cleared[0] && r < 0.6 {
                kind = actors::REVENANT;
            }
            let flying = actors::stats(kind)[4] == actors::FLY;
            let id = self.id();
            self.add(Mob::new(id, kind, x as f64 + 0.5, if flying { (y - 3) as f64 } else { y as f64 - 1e-3 }));
            return;
        }
    }

    // ------------------------------------------------------------------ traps and ledges

    fn update_traps(&mut self, h: &mut dyn Host, targets: &[Target]) {
        let Some(di) = self.dungeon else { return };
        let (traps, theme) = {
            let d = h.dungeon(di);
            (d.traps.clone(), d.theme)
        };
        for (i, trap) in traps.iter().enumerate() {
            let period = 2.4;
            let phase = (self.trap_clock + i as f64 * 0.37) % period;
            if phase > 0.02 && phase - 1.0 / 60.0 <= 0.02 {
                let t = nearest(targets, trap[0] as f64, trap[1] as f64).clone();
                if hypot(t.x - trap[0] as f64, t.y - trap[1] as f64) > 15.0 {
                    continue;
                }
                let sx = trap[0] as f64 + 0.5 + trap[2] as f64 * 0.7;
                let sy = trap[1] as f64 + 0.5 + trap[3] as f64 * 0.7;
                let mut p = match theme {
                    Theme::Crypt => Proj::new(actors::ARROW, sx, sy, trap[2] as f64 * 12.0, 0.0, 2, true),
                    Theme::Foundry => Proj::new(actors::FIREBALL, sx, sy, (self.random.next_double() - 0.5) * 2.0, -13.0, 2, true),
                    Theme::Spire => {
                        let dx = t.x - sx;
                        let dy = t.y - 1.0 - sy;
                        let len = f64::max(0.1, hypot(dx, dy));
                        let mut orb = Proj::new(actors::ORB, sx, sy, dx / len * 4.0, dy / len * 4.0, 2, true);
                        orb.homing = true;
                        orb
                    }
                };
                if p.kind == actors::ARROW {
                    p.gravity = 0.0;
                }
                let kind = p.kind;
                self.fire(h, p);
                h.sound(if kind == actors::ARROW { "bow" } else if kind == actors::FIREBALL { "fire" } else { "orb" }, sx, sy);
            }
        }
    }

    fn update_crumbles(&mut self, h: &mut dyn Host, dt: f64, targets: &[Target]) {
        for t in targets {
            let fx = t.x.floor() as i32;
            let fy = (t.y + 0.05).floor() as i32;
            if h.get(self.level, fx, fy) == items::CRUMBLE && !self.crumbles.iter().any(|c| c[0] == fx as f64 && c[1] == fy as f64) {
                self.crumbles.push([fx as f64, fy as f64, 0.55, 0.0]);
                h.sound("crumble", fx as f64, fy as f64);
            }
        }
        let mut i = 0;
        while i < self.crumbles.len() {
            let c = &mut self.crumbles[i];
            c[2] -= dt;
            if c[2] <= 0.0 && c[3] == 0.0 {
                let (cx, cy) = (c[0], c[1]);
                c[3] = 1.0;
                c[2] = 4.0;
                h.tile(self.level, cx as i32, cy as i32, items::AIR);
                h.burst(cx + 0.5, cy + 0.5, 0xFF57515C, 8);
                i += 1;
            } else if c[2] <= 0.0 {
                let (cx, cy) = (c[0], c[1]);
                h.tile(self.level, cx as i32, cy as i32, items::CRUMBLE);
                self.crumbles.remove(i);
            } else {
                i += 1;
            }
        }
    }

    /// For the determinism gate.
    pub fn dump(&self, out: &mut String) {
        use crate::gate_fmt::{b, d, list};
        use std::fmt::Write;
        let _ = writeln!(
            out,
            "Z {} next={} spawn={} trap={} boss={} intro={} people={} clocks={},{},{} crumbles={} rnd={}",
            self.level.name(),
            self.next_id,
            d(self.spawn_timer),
            d(self.trap_clock),
            self.boss.map_or("-".to_string(), |i| i.to_string()),
            b(self.boss_introduced),
            d(self.people_clock),
            d(self.minion_clock),
            d(self.brazier_clock),
            d(self.crystal_timer),
            list(self.crumbles.iter().map(|c| format!("{},{},{},{}", d(c[0]), d(c[1]), d(c[2]), d(c[3])))),
            self.random.state()
        );
        for m in &self.mobs {
            let _ = writeln!(
                out,
                " m {} {} {},{} {},{} {}/{} {} {} {} {} {} f={} ph={} mv={},{} tele={} n={},{} life={} home={} vent={} th={}",
                m.id,
                m.kind,
                d(m.x),
                d(m.y),
                d(m.vx),
                d(m.vy),
                m.hp,
                m.max_hp,
                b(m.on_ground),
                d(m.timer),
                d(m.timer2),
                d(m.hurt),
                d(m.anim),
                m.facing,
                m.phase,
                m.mv,
                d(m.move_t),
                d(m.tele),
                d(m.nx),
                d(m.ny),
                d(m.life),
                d(m.home),
                d(m.vent),
                d(m.timer2_home)
            );
        }
        for p in &self.projectiles {
            let _ = writeln!(
                out,
                " p {} {},{} {},{} {} {} {} {} {} {}",
                p.kind,
                d(p.x),
                d(p.y),
                d(p.vx),
                d(p.vy),
                d(p.gravity),
                d(p.life),
                p.damage,
                b(p.hostile),
                b(p.homing),
                d(p.age)
            );
        }
    }

    /// Shaking crumbling ledges (for the renderer).
    pub fn crumbling(&self, x: i32, y: i32) -> bool {
        self.crumbles.iter().any(|c| c[0] == x as f64 && c[1] == y as f64 && c[3] == 0.0)
    }

    fn update_dungeon(&mut self, h: &mut dyn Host, targets: &[Target]) {
        let Some(di) = self.dungeon else { return };
        let (riddle, door_open, progress, puzzle) = {
            let d = h.dungeon(di);
            (d.riddle, d.door_open(), d.progress(), d.puzzle.clone())
        };
        if riddle == Riddle::Braziers && !door_open {
            let lit = progress;
            if lit > 0 && (lit as usize) < puzzle.len() {
                self.brazier_clock += 1.0 / 60.0;
                if self.brazier_clock > 35.0 {
                    self.brazier_clock = 0.0;
                    for b in &puzzle {
                        h.tile(self.level, b[0], b[1], items::BRAZIER);
                        h.burst(b[0] as f64 + 0.5, b[1] as f64 + 0.3, 0xFF57515C, 8);
                    }
                    h.sound("rune_wrong", puzzle[0][0] as f64, puzzle[0][1] as f64);
                }
            } else {
                self.brazier_clock = 0.0;
            }
        }
        let (door_open, solved, doors) = {
            let d = h.dungeon(di);
            (d.door_open(), d.solved(), d.doors.clone())
        };
        if !door_open && solved {
            for d in &doors {
                h.tile(self.level, d[0], d[1], d[2]);
                h.burst(d[0] as f64 + 0.5, d[1] as f64 + 0.5, 0xFF8A1218, 6);
            }
            h.sound("unseal", doors[0][0] as f64, doors[0][1] as f64);
            h.shake(8.0, doors[0][0] as f64, doors[0][1] as f64);
        }
        let (defeated, theme, boss_x, boss_y, index) = {
            let d = h.dungeon(di);
            (d.boss_defeated, d.theme, d.boss_x, d.boss_y, d.index)
        };
        if !defeated && self.boss.is_none() {
            for t in targets {
                if h.dungeon(di).in_arena(t.x, t.y) {
                    let kind = actors::WARDEN + index as i32;
                    let id = self.id();
                    let mut boss = Mob::new(id, kind, boss_x, if kind == actors::HERALD { boss_y - 6.0 } else { boss_y });
                    let extra = 0.max(targets.len() as i32 - 1);
                    boss.hp = boss.hp + extra * boss.hp / 2;
                    boss.max_hp = boss.hp;
                    boss.mv = 0;
                    boss.timer = 2.2;
                    boss.tele = 1.6;
                    let (bx, by) = (boss.x, boss.y);
                    self.boss = Some(id);
                    self.add(boss);
                    if !self.boss_introduced {
                        self.boss_introduced = true;
                        h.announce(&theme.boss().to_uppercase());
                    }
                    h.sound("roar", bx, by);
                    h.shake(10.0, bx, by);
                    if kind == actors::HERALD {
                        let b = self.mobs[self.find(id).unwrap()].clone();
                        self.spawn_crystals(h, &b);
                    }
                    break;
                }
            }
        }
    }

    // ------------------------------------------------------------------ bosses

    fn boss_update(&mut self, h: &mut dyn Host, b: &mut Mob, t: &Target, dt: f64) {
        b.move_t += dt;
        if b.kind == actors::GOLEM && b.vent > 0.0 {
            b.vent -= dt;
            if self.random.next_double() < dt * 14.0 {
                h.burst(b.x + (self.random.next_double() - 0.5) * 2.0, b.y - b.tall() * 0.55, 0xFFE8E0E0, 2);
            }
        }
        if b.kind == actors::HERALD && self.crystals_alive() == 0 && b.mv != -1 {
            self.crystal_timer -= dt;
            if self.crystal_timer <= 0.0 {
                self.spawn_crystals(h, b);
            }
        }
        if b.phase > 1 && b.mv != -1 {
            self.minion_clock += dt;
            if self.minion_clock > if b.kind == actors::HERALD { 9.0 } else { 11.0 } {
                self.minion_clock = 0.0;
                self.summon_minions(h, b);
            }
        }
        if b.mv == -1 {
            // enraged roar: stands, glows, then on with it
            b.vx = 0.0;
            if b.kind != actors::HERALD {
                self.physics(h, b, dt);
            }
            if b.move_t > 1.4 {
                b.mv = IDLE;
                b.move_t = 0.0;
                b.timer = 0.6;
                if b.kind == actors::WARDEN {
                    for i in 0..2 {
                        let id = self.id();
                        self.add(Mob::new(id, actors::SKELETON, b.x + if i == 0 { -4.0 } else { 4.0 }, b.y));
                    }
                }
            }
            return;
        }
        match b.kind {
            actors::WARDEN => self.warden(h, b, t, dt),
            actors::GOLEM => self.golem(h, b, t, dt),
            _ => self.herald(h, b, t, dt),
        }
    }

    pub fn crystals_alive(&self) -> i32 {
        self.mobs.iter().filter(|m| m.kind == actors::VOID_CRYSTAL).count() as i32
    }

    /// The Herald's shield: void crystals floating around the arena.
    fn spawn_crystals(&mut self, h: &mut dyn Host, herald: &Mob) {
        let Some(di) = self.dungeon else { return };
        let (ax0, ax1, ay1) = {
            let d = h.dungeon(di);
            (d.arena_x0, d.arena_x1, d.arena_y1)
        };
        let n = if herald.phase > 1 { 4 } else { 3 };
        for i in 0..n {
            let x = ax0 as f64 + 3.0 + (ax1 - ax0 - 6) as f64 * (i as f64 + 0.5) / n as f64;
            let y = ay1 as f64 - 2.0 - (i % 2) as f64 * 5.0;
            let id = self.id();
            let mut c = Mob::new(id, actors::VOID_CRYSTAL, x, y);
            c.ny = y;
            self.add(c);
            h.burst(x, y - 0.7, 0xFFB48CFF, 14);
        }
        h.sound("summon", herald.x, herald.y);
    }

    /// Phase two: the boss calls its own kind of help (never more than three at once).
    fn summon_minions(&mut self, h: &mut dyn Host, b: &Mob) {
        let kind = if b.kind == actors::WARDEN {
            actors::SKELETON
        } else if b.kind == actors::GOLEM {
            actors::MAGMA_SLIME
        } else {
            actors::VOID_WISP
        };
        let alive = self.mobs.iter().filter(|m| m.kind == kind).count() as i32;
        let mut i = 0;
        while i < 2 && alive + i < 3 {
            let side = if i == 0 { -1.0 } else { 1.0 };
            let id = self.id();
            let mut minion = Mob::new(id, kind, b.x + side * 3.0, if kind == actors::VOID_WISP { b.y - 2.0 } else { b.y - 1e-3 });
            minion.hurt = 0.0;
            let (mx, my) = (minion.x, minion.y);
            self.add(minion);
            h.burst(
                mx,
                my - 1.0,
                if kind == actors::SKELETON {
                    0xFFE8DEC8
                } else if kind == actors::MAGMA_SLIME {
                    0xFFFF8A2E
                } else {
                    0xFFB48CFF
                },
                16,
            );
            i += 1;
        }
        h.sound("summon", b.x, b.y);
    }

    fn begin(b: &mut Mob, mv: i32) {
        b.mv = mv;
        b.move_t = 0.0;
    }

    fn warden(&mut self, h: &mut dyn Host, b: &mut Mob, t: &Target, dt: f64) {
        let dx = t.x - b.x;
        match b.mv {
            IDLE => {
                b.vx += (signum(dx) * b.speed() - b.vx) * f64::min(1.0, dt * 5.0);
                b.timer -= dt;
                if b.timer <= 0.0 && b.on_ground {
                    let r = self.random.next_double();
                    Self::begin(b, if dx.abs() > 7.0 && r < 0.45 { CHARGE } else if r < 0.75 { LEAP } else { VOLLEY });
                    b.tele = if b.mv == CHARGE { 0.7 } else { 0.5 };
                    h.sound("telegraph", b.x, b.y);
                }
            }
            CHARGE => {
                if b.move_t < 0.7 {
                    b.vx = 0.0;
                    b.facing = if dx >= 0.0 { 1 } else { -1 };
                } else {
                    b.vx = b.facing as f64 * if b.phase > 1 { 17.0 } else { 14.0 };
                    if b.timer2 > 0.0 || b.move_t > 1.5 {
                        b.timer2 = 0.0;
                        if b.move_t < 1.5 {
                            h.shake(12.0, b.x, b.y);
                            h.sound("slam", b.x, b.y);
                            Self::begin(b, STUN);
                            b.vx = 0.0;
                        } else {
                            self.end_move(b);
                        }
                    }
                }
            }
            LEAP => {
                if b.move_t < 0.5 {
                    b.vx = 0.0;
                } else if b.move_t < 0.55 && b.on_ground {
                    b.vy = -16.0;
                    b.vx = clamp(dx * 1.1, -10.0, 10.0);
                    b.on_ground = false;
                } else if b.on_ground && b.move_t > 0.7 {
                    h.shake(14.0, b.x, b.y);
                    h.sound("slam", b.x, b.y);
                    h.burst(b.x, b.y, 0xFFE8DEC8, 20);
                    for s in [-1.0, 1.0] {
                        let w = Proj::new(actors::WAVE, b.x + s * 1.2, b.y - 0.05, s * if b.phase > 1 { 11.0 } else { 9.0 }, 0.0, 3, true);
                        self.fire(h, w);
                    }
                    b.vx = 0.0;
                    self.end_move(b);
                }
            }
            VOLLEY => {
                b.vx = 0.0;
                let volleys = if b.phase > 1 { 2 } else { 1 };
                for v in 0..volleys {
                    let at = 0.55 + v as f64 * 0.55;
                    if b.move_t >= at && b.move_t - dt < at {
                        let n = if b.phase > 1 { 9 } else { 5 };
                        for i in 0..n {
                            let spread = (i as f64 - (n - 1) as f64 / 2.0) * 0.16;
                            let base = atan2(-0.9, signum(dx));
                            let angle = base + spread;
                            let speed = 9.0 + f64::min(6.0, dx.abs() * 0.4);
                            let p = Proj::new(actors::SHARD, b.x, b.y - b.tall() * 0.8, cos(angle) * speed, sin(angle) * speed, 2, true);
                            self.fire(h, p);
                        }
                        h.sound("volley", b.x, b.y);
                    }
                }
                if b.move_t > 0.6 + volleys as f64 * 0.55 {
                    self.end_move(b);
                }
            }
            STUN => {
                b.vx = 0.0;
                if b.move_t > if b.phase > 1 { 0.6 } else { 1.0 } {
                    self.end_move(b);
                }
            }
            _ => self.end_move(b),
        }
        self.physics(h, b, dt);
    }

    fn golem(&mut self, h: &mut dyn Host, b: &mut Mob, t: &Target, dt: f64) {
        let dx = t.x - b.x;
        match b.mv {
            IDLE => {
                b.vx += (signum(dx) * b.speed() - b.vx) * f64::min(1.0, dt * 4.0);
                b.timer -= dt;
                if b.timer <= 0.0 && b.on_ground {
                    let r = self.random.next_double();
                    Self::begin(b, if dx.abs() < 4.0 { SLAM } else if r < 0.45 { BARRAGE } else if r < 0.85 { ERUPT } else { SLAM });
                    b.tele = 0.6;
                    h.sound("telegraph", b.x, b.y);
                }
            }
            BARRAGE => {
                b.vx = 0.0;
                let n = if b.phase > 1 { 7 } else { 4 };
                for i in 0..n {
                    let at = 0.5 + i as f64 * 0.18;
                    if b.move_t >= at && b.move_t - dt < at {
                        let aim = t.x + (self.random.next_double() - 0.5) * 6.0;
                        let flight = 1.1;
                        let vx = (aim - b.x) / flight;
                        let vy = ((t.y - 1.0) - (b.y - b.tall())) / flight - 0.5 * 16.0 * flight;
                        let p = Proj::new(actors::FIREBALL, b.x, b.y - b.tall(), vx, vy, 3, true);
                        self.fire(h, p);
                        h.sound("fire", b.x, b.y);
                    }
                }
                if b.move_t > 0.6 + n as f64 * 0.18 {
                    self.end_move(b);
                }
            }
            ERUPT => {
                b.vx = 0.0;
                if b.move_t < dt * 1.5 {
                    // remember where the pillars come up (marked on the floor while it charges)
                    b.nx = t.x;
                }
                if b.move_t >= 0.9 && b.move_t - dt < 0.9 {
                    let n = if b.phase > 1 { 5 } else { 3 };
                    for i in 0..n {
                        let px = b.nx + (i as f64 - (n - 1) as f64 / 2.0) * 2.6;
                        self.fire(h, Proj::new(actors::PILLAR, px, b.y, 0.0, 0.0, 3, true));
                    }
                    h.shake(10.0, b.x, b.y);
                    h.sound("erupt", b.x, b.y);
                }
                if b.move_t > 1.8 {
                    self.end_move(b);
                    Self::vent(h, b);
                }
            }
            SLAM => {
                b.vx = 0.0;
                if b.move_t >= 0.7 && b.move_t - dt < 0.7 {
                    h.shake(16.0, b.x, b.y);
                    h.sound("slam", b.x, b.y);
                    for s in [-1.0, 1.0] {
                        self.fire(h, Proj::new(actors::WAVE, b.x + s * 1.5, b.y - 0.05, s * 10.0, 0.0, 4, true));
                    }
                    if b.phase > 1 {
                        for i in 0..8 {
                            let a = std::f64::consts::PI + i as f64 * std::f64::consts::PI / 7.0;
                            self.fire(h, Proj::new(actors::FIREBALL, b.x, b.y - b.tall() * 0.6, cos(a) * 8.0, sin(a) * 8.0, 2, true));
                        }
                    }
                }
                if b.move_t > 1.3 {
                    self.end_move(b);
                    Self::vent(h, b);
                }
            }
            _ => self.end_move(b),
        }
        self.physics(h, b, dt);
    }

    fn vent(h: &mut dyn Host, b: &mut Mob) {
        b.vent = if b.phase > 1 { 2.0 } else { 2.8 };
        b.timer = f64::max(b.timer, b.vent);
        h.sound("vent", b.x, b.y);
        h.text(b.x, b.y - b.tall() - 0.5, "CORE EXPOSED");
    }

    fn herald(&mut self, h: &mut dyn Host, b: &mut Mob, t: &Target, dt: f64) {
        let hx = t.x + sin(b.anim * 0.8) * 6.0;
        let hy = t.y - 5.0 + sin(b.anim * 1.6) * 1.2;
        match b.mv {
            IDLE => {
                b.vx += ((hx - b.x) * 1.5 - b.vx) * f64::min(1.0, dt * 2.0);
                b.vy += ((hy - b.y) * 1.5 - b.vy) * f64::min(1.0, dt * 2.0);
                b.timer -= dt;
                if b.timer <= 0.0 {
                    let r = self.random.next_double();
                    let minions = self.mobs.iter().filter(|m| m.kind == actors::VOID_WISP).count();
                    Self::begin(
                        b,
                        if r < 0.25 {
                            TELEPORT
                        } else if r < 0.5 {
                            RING
                        } else if r < 0.72 {
                            HOMING
                        } else if r < 0.85 && minions < 3 {
                            SUMMON
                        } else {
                            DIVE
                        },
                    );
                    b.tele = 0.6;
                    h.sound("telegraph", b.x, b.y);
                }
            }
            TELEPORT => {
                b.vx *= 0.8;
                b.vy *= 0.8;
                if b.move_t >= 0.45 && b.move_t - dt < 0.45 {
                    if let Some(di) = self.dungeon {
                        let (ax0, ax1, ay0) = {
                            let d = h.dungeon(di);
                            (d.arena_x0, d.arena_x1, d.arena_y0)
                        };
                        h.burst(b.x, b.y - b.tall() / 2.0, 0xFF6E3FD0, 20);
                        b.x = ax0 as f64 + 3.0 + self.random.next_double() * (ax1 - ax0 - 6) as f64;
                        b.y = ay0 as f64 + 4.0 + self.random.next_double() * 5.0;
                        h.sound("teleport", b.x, b.y);
                        h.burst(b.x, b.y - b.tall() / 2.0, 0xFFB48CFF, 20);
                    }
                }
                if b.move_t > 0.9 {
                    Self::begin(b, RING);
                }
            }
            RING => {
                b.vx *= 0.9;
                b.vy *= 0.9;
                let rings = if b.phase > 1 { 3 } else { 1 };
                for k in 0..rings {
                    let at = 0.6 + k as f64 * 0.45;
                    if b.move_t >= at && b.move_t - dt < at {
                        let n = if b.phase > 1 { 16 } else { 12 };
                        for i in 0..n {
                            let a = i as f64 * std::f64::consts::PI * 2.0 / n as f64 + k as f64 * 0.2;
                            self.fire(h, Proj::new(actors::ORB, b.x, b.y - b.tall() / 2.0, cos(a) * 5.5, sin(a) * 5.5, 3, true));
                        }
                        h.sound("orb", b.x, b.y);
                    }
                }
                if b.move_t > 0.8 + rings as f64 * 0.45 {
                    self.end_move(b);
                }
            }
            HOMING => {
                b.vx *= 0.9;
                b.vy *= 0.9;
                let n = if b.phase > 1 { 5 } else { 3 };
                for i in 0..n {
                    let at = 0.5 + i as f64 * 0.25;
                    if b.move_t >= at && b.move_t - dt < at {
                        let pi = self.shoot_at(h, b, t, actors::ORB, 4.0, 3);
                        self.projectiles[pi].homing = true;
                        self.projectiles[pi].life = 7.0;
                    }
                }
                if b.move_t > 0.7 + n as f64 * 0.25 {
                    self.end_move(b);
                }
            }
            SUMMON => {
                b.vx *= 0.9;
                b.vy *= 0.9;
                if b.move_t >= 0.8 && b.move_t - dt < 0.8 {
                    for i in 0..2 {
                        let id = self.id();
                        self.add(Mob::new(id, actors::VOID_WISP, b.x + if i == 0 { -2.0 } else { 2.0 }, b.y - 1.0));
                    }
                    h.sound("summon", b.x, b.y);
                }
                if b.move_t > 1.2 {
                    self.end_move(b);
                }
            }
            DIVE => {
                if b.move_t < 0.6 {
                    b.vx *= 0.85;
                    b.vy = -2.0;
                } else if b.move_t < 0.62 {
                    let dx = t.x - b.x;
                    let dy = (t.y - 1.0) - b.y;
                    let len = f64::max(0.1, hypot(dx, dy));
                    let sp = if b.phase > 1 { 22.0 } else { 18.0 };
                    b.vx = dx / len * sp;
                    b.vy = dy / len * sp;
                    h.sound("dive", b.x, b.y);
                } else if b.move_t > 1.1 {
                    b.vx *= 0.3;
                    b.vy *= 0.3;
                    self.end_move(b);
                }
            }
            _ => self.end_move(b),
        }
        let mut nx = b.x + b.vx * dt;
        let mut ny = b.y + b.vy * dt;
        if let Some(di) = self.dungeon {
            let d = h.dungeon(di);
            nx = clamp(nx, d.arena_x0 as f64 + 1.2, d.arena_x1 as f64 - 0.2);
            ny = clamp(ny, d.arena_y0 as f64 + b.tall() + 0.2, d.arena_y1 as f64 + 0.9);
        }
        b.x = nx;
        b.y = ny;
    }

    fn end_move(&mut self, b: &mut Mob) {
        b.mv = IDLE;
        b.move_t = 0.0;
        b.timer2 = 0.0;
        b.timer = (if b.phase > 1 { 0.9 } else { 1.6 }) + self.random.next_double() * 0.8;
    }
}

fn nearest<'a>(targets: &'a [Target], x: f64, y: f64) -> &'a Target {
    let mut best = &targets[0];
    let mut best_d = f64::MAX;
    for t in targets {
        let d = hypot(t.x - x, t.y - y);
        if d < best_d {
            best_d = d;
            best = t;
        }
    }
    best
}

pub fn color(kind: i32) -> u32 {
    match kind {
        actors::BAT => 0xFF3A2A40,
        actors::SCUTTLER => 0xFFC9A46A,
        actors::FROST_WISP => 0xFFB8E4FF,
        actors::VOID_WISP | actors::STALKER => 0xFF8A5AE0,
        actors::IMP | actors::MAGMA_SLIME => 0xFFFF6A2A,
        actors::REVENANT => 0xFF5E6E4A,
        actors::SKELETON | actors::CRYPT_SLIME => 0xFFE8DEC8,
        _ => 0xFFD7262D,
    }
}
