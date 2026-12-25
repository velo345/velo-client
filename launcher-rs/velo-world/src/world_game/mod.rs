//! Mirrors `WorldGame`: Velo World, the side-scroller under the Home card. Your own skin, biomes, ores in layers,
//! crafting up to Aetherite, three dungeons with puzzles, traps and bosses, the map trader, and party co-op hosted by
//! the party leader. Split into: this file (state, physics, sims, update), `actions` (mouse, mining, fighting,
//! items, chests, gates, inventory, trading), `atmosphere` (motes, fog, light), `party` (co-op), `draw`, `save`.

mod actions;
mod atmosphere;
mod draw;
pub mod gate;
mod party;
mod save;

pub use actions::{drops, Trade, LINES};
pub use party::Remote;

use crate::actors::{self, Mob, Proj};
use crate::coop::{CoopLink, Social};
use crate::dungeon::{Dungeon, Theme};
use crate::fdlibm::{self, hypot, pow};
use crate::game::MiniGame;
use crate::gson::{Object, Value};
use crate::items;
use crate::java::{self, signum, SplittableRandom};
use crate::jmap::JMap;
use crate::level::{Level, LevelId};
use crate::liquids::{self, Liquids};
use crate::shared::{Key, MouseButton, MouseEvent, MouseKind, Shared};
use crate::sim::{self, Cme, Sim, Target};
use crate::skin_rig::SkinRig;
use crate::world::World;
use std::collections::HashMap;
use std::rc::Rc;
use std::sync::mpsc::Receiver;
use std::sync::Arc;
use velo_canvas::{Color, GraphicsContext, Image, LinearGradient};

pub const GRAVITY: f64 = 40.0;
pub const HALF_W: f64 = 0.3;
pub const TALL: f64 = 1.85;
pub const REACH: f64 = 4.6;
pub const SLOTS: usize = 36;

/// An item lying in the world (dropped with Q, out of the inventory, or by a monster).
#[derive(Debug, Clone)]
pub struct Pickup {
    pub pid: i64,
    pub level: String,
    pub id: i32,
    pub count: i32,
    pub x: f64,
    pub y: f64,
    pub vx: f64,
    pub vy: f64,
    pub age: f64,
    pub wait: f64,
}

#[derive(Debug, Clone)]
pub struct Floater {
    pub text: String,
    pub icon: i32,
    /// {x, y, age}
    pub state: [f64; 3],
}

/// Everything of the game except the sims (which talk back to it while they run).
pub struct Core {
    pub random: SplittableRandom,
    pub world: World,
    pub dungeons: [Option<Dungeon>; 3],
    pub level: LevelId,
    /// Flowing water and lava, per level.
    liquids: HashMap<LevelId, Liquids>,

    // ---- the player ----
    pub px: f64,
    pub py: f64,
    vx: f64,
    vy: f64,
    on_ground: bool,
    facing: i32,
    walk_phase: f64,
    walk_amount: f64,
    coyote: f64,
    jump_buffer: f64,
    jump_held: bool,
    left_key: bool,
    right_key: bool,
    down_key: bool,
    air_jumps: i32,
    step_timer: f64,
    pub health: i32,
    pub max_health: i32,
    pub armor: i32,
    invulnerable: f64,
    since_hurt: f64,
    regen: f64,
    dead_timer: f64,
    swing: f64,
    turn: f64,
    front: f64,
    front_target: f64,
    speed_buff: f64,
    strength_buff: f64,
    hazard_timer: f64,
    return_x: f64,
    return_y: f64,

    // ---- camera / view ----
    cam_x: f64,
    cam_y: f64,
    cam_ready: bool,
    scale: f64,
    block: f64,
    view_w: f64,
    view_h: f64,

    // ---- input ----
    mouse_x: f64,
    mouse_y: f64,
    mouse_left: bool,
    mouse_right: bool,
    mine_x: i32,
    mine_y: i32,
    mine_progress: f64,
    use_cooldown: f64,
    push_cooldown: f64,
    crate_clock: f64,
    attack_cooldown: f64,

    // ---- inventory ----
    pub ids: [i32; SLOTS],
    pub counts: [i32; SLOTS],
    pub selected: usize,
    selected_shown: f64,

    // ---- effects / HUD ----
    floaters: Vec<Floater>,
    announcement: Option<String>,
    announce_timer: f64,
    t: f64,
    save_timer: f64,
    pub hint_seen: bool,
    hint_timer: f64,
    shade_image: Option<Image>,
    /// Set whenever the inventory changed (the shell redraws its inventory window).
    pub inventory_dirty: bool,

    // ---- party co-op ----
    social: Arc<dyn Social>,
    coop: Option<Box<dyn CoopLink>>,
    connecting: Option<Receiver<(bool, Result<Box<dyn CoopLink>, String>)>>,
    coop_connecting: bool,
    coop_retry: f64,
    net_timer: f64,
    joined: bool,
    own_world: Option<World>,
    own_dungeons: Option<[Option<Dungeon>; 3]>,
    coop_status: String,
    remotes: JMap<String, Remote>,
    skins: (std::sync::mpsc::Sender<(String, Vec<u8>, bool)>, Receiver<(String, Vec<u8>, bool)>),
    /// Set by the host: party members can hurt each other.
    pub friendly_fire: bool,
    /// Screenshot tours never join a party.
    pub tour: bool,

    pickups: Vec<Pickup>,
    motes: Vec<atmosphere::Mote>,
    mote_clock: f64,
    sky_tint: Option<Color>,
    fog_images: HashMap<i32, Rc<Image>>,
    ao_cache: HashMap<i32, LinearGradient>,
    biome_track: &'static str,

    /// The open shop (trader or village merchant).
    pub shop: Vec<Trade>,
    pub shop_title: String,
    pub shop_quote: String,
    speech: HashMap<i32, [f64; 2]>,
}

pub struct WorldGame {
    pub core: Core,
    sims: HashMap<LevelId, Sim>,
}

impl std::ops::Deref for WorldGame {
    type Target = Core;
    fn deref(&self) -> &Core {
        &self.core
    }
}

impl std::ops::DerefMut for WorldGame {
    fn deref_mut(&mut self) -> &mut Core {
        &mut self.core
    }
}

pub fn argb_color(argb: u32) -> Color {
    Color::argb(argb)
}

fn clamp(v: f64, lo: f64, hi: f64) -> f64 {
    f64::max(lo, f64::min(hi, v))
}

pub(crate) fn round2(v: f64) -> f64 {
    java::round(v * 100.0) as f64 / 100.0
}

// ------------------------------------------------------------------ blocks of any level

impl Core {
    /// `levelById`: makes sure the level exists and returns its id.
    pub fn ensure(&mut self, id: LevelId) -> LevelId {
        if let LevelId::Dungeon(i) = id {
            self.dungeon(i);
        }
        id
    }

    pub fn dungeon(&mut self, i: usize) -> &mut Dungeon {
        let seed = self.world.seed;
        self.dungeons[i].get_or_insert_with(|| Dungeon::new(seed, i))
    }

    pub fn level_ref(&self, id: LevelId) -> &dyn Level {
        match id {
            LevelId::World => &self.world,
            LevelId::Dungeon(i) => self.dungeons[i].as_ref().expect("dungeon created"),
        }
    }

    pub fn level_mut(&mut self, id: LevelId) -> &mut dyn Level {
        match id {
            LevelId::World => &mut self.world,
            LevelId::Dungeon(i) => self.dungeon(i),
        }
    }

    pub fn get(&self, level: LevelId, x: i32, y: i32) -> i32 {
        self.level_ref(level).get(x, y)
    }

    /// `level.get(x, y)` of the level you're in.
    pub(crate) fn at(&self, x: i32, y: i32) -> i32 {
        self.get(self.level, x, y)
    }

    pub(crate) fn level_height(&self) -> i32 {
        self.level_ref(self.level).height()
    }

    // ------------------------------------------------------------------ tiles (synced)

    pub(crate) fn set_tile(&mut self, l: LevelId, x: i32, y: i32, id: i32) {
        self.level_mut(l).set(x, y, id);
        let mut liquids = self.liquids.remove(&l).unwrap_or_default();
        let level = self.level_ref(l);
        liquids.touch(level.height(), |a, b| level.get(a, b), x, y);
        self.liquids.insert(l, liquids);
        self.send_tile(l, x, y, id);
    }

    fn send_tile(&mut self, l: LevelId, x: i32, y: i32, id: i32) {
        let joined = self.joined;
        if let Some(coop) = self.coop.as_mut() {
            if coop.alive() && (coop.is_host() || joined) {
                let mut m = Object::new();
                m.add("t", "set");
                m.add("l", l.name());
                m.add("x", x);
                m.add("y", y);
                m.add("id", id);
                coop.send(&m);
            }
        }
    }

    // ------------------------------------------------------------------ physics helpers

    fn solid_at(&self, x: i32, y: i32) -> bool {
        items::solid(self.at(x, y))
    }

    pub(crate) fn blocked(&self, x: f64, feet: f64) -> bool {
        self.box_hits(x - HALF_W, feet - TALL, x + HALF_W, feet)
    }

    fn box_hits(&self, x0: f64, y0: f64, x1: f64, y1: f64) -> bool {
        for x in (x0.floor() as i32)..=((x1 - 1e-6).floor() as i32) {
            for y in (y0.floor() as i32)..=((y1 - 1e-6).floor() as i32) {
                if self.solid_at(x, y) {
                    return true;
                }
            }
        }
        false
    }

    pub(crate) fn respawn(&mut self) {
        if let LevelId::Dungeon(i) = self.level {
            let (sx, sy) = {
                let d = self.dungeon(i);
                (d.start_x, d.start_y)
            };
            self.px = sx as f64 + 0.5;
            self.py = sy as f64 - 1e-3;
        } else {
            self.px = 0.5;
            self.py = self.world.surface(0) as f64;
            while self.py > 1.0 && (self.blocked(self.px, self.py) || self.blocked(self.px, self.py - 1.0)) {
                self.py -= 1.0;
            }
        }
        self.vx = 0.0;
        self.vy = 0.0;
        self.health = self.max_health;
    }

    pub(crate) fn authoritative(&self) -> bool {
        self.coop.as_ref().map_or(true, |c| c.is_host()) || !self.joined
    }

    pub fn world_x(&self, sx: f64) -> f64 {
        self.cam_x + (sx - self.view_w / 2.0) / self.block
    }

    pub fn world_y(&self, sy: f64) -> f64 {
        self.cam_y + (sy - self.view_h / 2.0) / self.block
    }

    pub fn screen_x(&self, wx: f64) -> f64 {
        java::roundf((wx - self.cam_x) * self.block + self.view_w / 2.0)
    }

    pub fn screen_y(&self, wy: f64) -> f64 {
        java::roundf((wy - self.cam_y) * self.block + self.view_h / 2.0)
    }

    pub(crate) fn underground(&self) -> bool {
        self.level == LevelId::World && self.cam_y > (self.world.surface(self.cam_x.floor() as i32) + 7) as f64
    }
}

/// The game as the sims see it (`Sim.Host`).
pub(crate) struct Ctx<'a> {
    pub c: &'a mut Core,
    pub sh: &'a mut Shared,
}

impl sim::Host for Ctx<'_> {
    fn trader_unlocked(&self) -> bool {
        // the map trader only turns up once you've got an iron pickaxe (or something better)
        (items::IRON_PICK..=items::EMBER_PICK).any(|id| self.c.count(id) > 0)
    }

    fn sound(&mut self, name: &str, x: f64, y: f64) {
        let d = hypot(x - self.c.px, y - self.c.py);
        if d < 28.0 {
            let pitch = 0.95 + self.c.random.next_double() * 0.1;
            self.sh.play(name, f64::max(0.15, 1.0 - d / 28.0) as f32, pitch);
        }
    }

    fn burst(&mut self, x: f64, y: f64, argb: u32, n: i32) {
        let (sx, sy) = (self.c.screen_x(x), self.c.screen_y(y));
        self.sh.burst(sx, sy, argb_color(argb), n, 300.0);
    }

    fn shake(&mut self, amount: f64, x: f64, _y: f64) {
        if (x - self.c.px).abs() < 30.0 {
            self.sh.shake(amount);
        }
    }

    fn tile(&mut self, level: LevelId, x: i32, y: i32, id: i32) {
        self.c.set_tile(level, x, y, id);
    }

    fn fired(&mut self, level: LevelId, p: &Proj) {
        if let Some(coop) = self.c.coop.as_mut() {
            if coop.is_host() {
                let mut m = Object::new();
                m.add("t", "proj");
                m.add("l", level.name());
                let values = [
                    p.kind as f64,
                    p.x,
                    p.y,
                    p.vx,
                    p.vy,
                    p.damage as f64,
                    if p.hostile { 1.0 } else { 0.0 },
                    if p.homing { 1.0 } else { 0.0 },
                    p.gravity,
                    p.life,
                ];
                m.add("p", values.iter().map(|&v| Value::from(round2(v))).collect::<Vec<_>>());
                coop.send(&m);
            }
        }
    }

    fn killed(&mut self, level: LevelId, mob: &Mob, _killer: &str) {
        for loot in drops(mob.kind) {
            let vx = (self.c.random.next_double() - 0.5) * 6.0;
            let vy = -5.0 - self.c.random.next_double() * 3.0;
            self.c.spawn_pickup(&level.name(), mob.x, mob.y - mob.tall() / 2.0, vx, vy, loot[0], loot[1], 0.0, true);
        }
    }

    fn boss_down(&mut self, level: LevelId, boss: &Mob, _killer: &str) {
        let LevelId::Dungeon(index) = level else { return };
        let (bx, by) = {
            let d = self.c.dungeon(index);
            (d.boss_x, d.boss_y)
        };
        self.c.set_tile(level, bx.floor() as i32, by.floor() as i32 - 1, items::GATE);
        if let Some(coop) = self.c.coop.as_mut() {
            if coop.is_host() {
                let mut m = Object::new();
                m.add("t", "boss_dead");
                m.add("d", index);
                coop.send(&m);
            }
        }
        self.c.boss_defeated_here(self.sh, index, boss.x, boss.y);
    }

    fn text(&mut self, _x: f64, _y: f64, _text: &str) {
        // no words: the fights are read from the sparks, the steam and the sounds
    }

    fn announce(&mut self, text: &str) {
        self.c.say(text);
        if let Some(coop) = self.c.coop.as_mut() {
            if coop.is_host() {
                let mut m = Object::new();
                m.add("t", "say");
                m.add("text", text);
                coop.send(&m);
            }
        }
    }

    fn get(&self, level: LevelId, x: i32, y: i32) -> i32 {
        self.c.get(level, x, y)
    }

    fn height(&self, level: LevelId) -> i32 {
        self.c.level_ref(level).height()
    }

    fn world(&self) -> &World {
        &self.c.world
    }

    fn dungeon(&self, index: usize) -> &Dungeon {
        self.c.dungeons[index].as_ref().expect("dungeon created")
    }
}

/// The liquid flow of the level you're in; block changes go through the game so the party and the save see them.
struct Flowing<'a> {
    c: &'a mut Core,
    level: LevelId,
}

impl liquids::Flow for Flowing<'_> {
    fn get(&self, x: i32, y: i32) -> i32 {
        self.c.get(self.level, x, y)
    }

    fn height(&self) -> i32 {
        self.c.level_ref(self.level).height()
    }

    fn set(&mut self, x: i32, y: i32, id: i32) {
        self.c.level_mut(self.level).set(x, y, id);
        self.c.send_tile(self.level, x, y, id);
    }
}

impl WorldGame {
    pub fn new(social: Arc<dyn Social>) -> WorldGame {
        let random = SplittableRandom::unseeded();
        let core = Core {
            random,
            world: World::new(0),
            dungeons: [None, None, None],
            level: LevelId::World,
            liquids: HashMap::new(),
            px: 0.0,
            py: 0.0,
            vx: 0.0,
            vy: 0.0,
            on_ground: false,
            facing: 1,
            walk_phase: 0.0,
            walk_amount: 0.0,
            coyote: 0.0,
            jump_buffer: 0.0,
            jump_held: false,
            left_key: false,
            right_key: false,
            down_key: false,
            air_jumps: 0,
            step_timer: 0.0,
            health: 10,
            max_health: 10,
            armor: 0,
            invulnerable: 0.0,
            since_hurt: 10.0,
            regen: 0.0,
            dead_timer: 0.0,
            swing: 1.0,
            turn: 1.0,
            front: 1.0,
            front_target: 0.0,
            speed_buff: 0.0,
            strength_buff: 0.0,
            hazard_timer: 0.0,
            return_x: 0.0,
            return_y: 0.0,
            cam_x: 0.0,
            cam_y: 0.0,
            cam_ready: false,
            scale: 2.0,
            block: 32.0,
            view_w: 800.0,
            view_h: 400.0,
            mouse_x: 0.0,
            mouse_y: 0.0,
            mouse_left: false,
            mouse_right: false,
            mine_x: i32::MIN,
            mine_y: 0,
            mine_progress: 0.0,
            use_cooldown: 0.0,
            push_cooldown: 0.0,
            crate_clock: 0.0,
            attack_cooldown: 0.0,
            ids: [0; SLOTS],
            counts: [0; SLOTS],
            selected: 0,
            selected_shown: 0.0,
            floaters: Vec::new(),
            announcement: None,
            announce_timer: 0.0,
            t: 0.0,
            save_timer: 0.0,
            hint_seen: false,
            hint_timer: 0.0,
            shade_image: None,
            inventory_dirty: false,
            social,
            coop: None,
            connecting: None,
            coop_connecting: false,
            coop_retry: 0.0,
            net_timer: 0.0,
            joined: false,
            own_world: None,
            own_dungeons: None,
            coop_status: String::new(),
            remotes: JMap::new(),
            skins: std::sync::mpsc::channel(),
            friendly_fire: false,
            tour: false,
            pickups: Vec::new(),
            motes: Vec::new(),
            mote_clock: 0.0,
            sky_tint: None,
            fog_images: HashMap::new(),
            ao_cache: HashMap::new(),
            biome_track: "forest",
            shop: Vec::new(),
            shop_title: String::new(),
            shop_quote: String::new(),
            speech: HashMap::new(),
        };
        let mut game = WorldGame { core, sims: HashMap::new() };
        game.new_world(java::nano_time());
        game
    }

    pub fn new_world(&mut self, seed: i64) {
        let c = &mut self.core;
        c.world = World::new(seed);
        c.dungeons = [None, None, None];
        self.sims.clear();
        c.liquids.clear();
        c.level = LevelId::World;
        c.ids = [0; SLOTS];
        c.counts = [0; SLOTS];
        c.armor = 0;
        c.max_health = 10;
        c.health = 10;
        c.return_x = 0.0;
        c.return_y = 0.0;
        c.respawn();
        c.cam_ready = false;
        c.inventory_dirty = true;
    }

    /// `sim(l)`: the sim of a level, made (and in a dungeon populated) the first time.
    pub(crate) fn ensure_sim(&mut self, sh: &mut Shared, l: LevelId) {
        let l = self.core.ensure(l);
        if !self.sims.contains_key(&l) {
            let mut sim = Sim::new(l);
            if self.core.authoritative() {
                sim.populate(&Ctx { c: &mut self.core, sh });
            }
            self.sims.insert(l, sim);
        }
    }

    pub(crate) fn sim(&mut self, sh: &mut Shared, l: LevelId) -> &mut Sim {
        self.ensure_sim(sh, l);
        self.sims.get_mut(&l).expect("just made")
    }

    /// `sims.get(id)`
    pub fn existing_sim(&self, l: LevelId) -> Option<&Sim> {
        self.sims.get(&l)
    }

    // ------------------------------------------------------------------ update

    fn update_game(&mut self, sh: &mut Shared, dt: f64) -> Result<(), Cme> {
        self.core.t += dt;
        self.core.hint_timer += dt;
        self.core.announce_timer -= dt;
        self.coop_tick(sh, dt);
        self.update_player(sh, dt);
        if self.core.coop.as_ref().map_or(true, |c| !c.alive() || c.is_host()) {
            // liquids flow on the host (or alone); guests get the blocks as they change
            let level = self.core.level;
            let mut liquids = self.core.liquids.remove(&level).unwrap_or_default();
            let (px, py) = (self.core.px.floor() as i32, self.core.py.floor() as i32);
            let mut flow = Flowing { c: &mut self.core, level };
            liquids.update(&mut flow, dt, px - 40, px + 40, py - 25, py + 25);
            self.core.liquids.insert(level, liquids);
        }
        self.update_sims(sh, dt)?;
        self.hazards(sh, dt);
        self.core.update_pickups(sh, dt);
        self.core.update_atmosphere(sh, dt);
        let c = &mut self.core;
        c.selected_shown -= dt;
        c.floaters.retain_mut(|f| {
            f.state[2] += dt;
            f.state[2] <= 1.4
        });
        c.speech.retain(|_, sp| {
            sp[1] -= dt;
            sp[1] > 0.0
        });
        for r in c.remotes.values_mut() {
            let k = 1.0 - fdlibm::exp(-dt * 12.0);
            r.x += (r.nx - r.x) * k;
            r.y += (r.ny - r.y) * k;
            r.swing = f64::min(1.0, r.swing + dt / 0.26);
            r.hurt -= dt;
        }
        let tx = if sh.playing { c.px + c.facing as f64 * 1.2 + c.vx * 0.15 } else { c.px - (c.view_w * 0.235) / f64::max(1.0, c.block) };
        let ty = c.py - 1.6;
        if !c.cam_ready {
            c.cam_x = tx;
            c.cam_y = ty;
            c.cam_ready = true;
        }
        c.cam_x += (tx - c.cam_x) * (1.0 - fdlibm::exp(-dt * 5.0));
        c.cam_y += (ty - c.cam_y) * (1.0 - fdlibm::exp(-dt * 4.0));
        c.clamp_camera();
        c.world.trim(if c.level == LevelId::World { c.cam_x } else { c.return_x });
        c.save_timer += dt;
        if c.save_timer > 45.0 {
            c.save_timer = 0.0;
            sh.save_soon();
        }
        Ok(())
    }

    fn update_sims(&mut self, sh: &mut Shared, dt: f64) -> Result<(), Cme> {
        if self.core.authoritative() {
            let mut targets: JMap<String, Vec<Target>> = JMap::new();
            if self.core.dead_timer <= 0.0 {
                let t = Target { who: "local".into(), x: self.core.px, y: self.core.py };
                targets.compute_if_absent(self.core.level.name(), Vec::new).push(t);
            }
            let remote: Vec<Target> = Vec::new();
            drop(remote);
            let others: Vec<(String, Target)> = self
                .core
                .remotes
                .iter()
                .filter(|(_, r)| !r.dead)
                .map(|(id, r)| (r.level.clone(), Target { who: id.clone(), x: r.x, y: r.y }))
                .collect();
            for (level, t) in others {
                targets.compute_if_absent(level, Vec::new).push(t);
            }
            let entries: Vec<(String, Vec<Target>)> = targets.iter().map(|(k, v)| (k.clone(), v.clone())).collect();
            for (id, list) in entries {
                let level = LevelId::parse(&id).unwrap_or(LevelId::World);
                self.ensure_sim(sh, level);
                let sim = self.sims.get_mut(&level).expect("sim");
                sim.update(&mut Ctx { c: &mut self.core, sh }, dt, &list, true)?;
            }
            let mine = self.core.level;
            if !targets.contains_key(&mine.name()) {
                if let Some(sim) = self.sims.get_mut(&mine) {
                    sim.update(&mut Ctx { c: &mut self.core, sh }, dt, &[], true)?;
                }
            }
        } else {
            let level = self.core.level;
            self.ensure_sim(sh, level);
            let sim = self.sims.get_mut(&level).expect("sim");
            sim.update(&mut Ctx { c: &mut self.core, sh }, dt, &[], false)?;
        }
        Ok(())
    }

    fn hazards(&mut self, sh: &mut Shared, dt: f64) {
        if self.core.dead_timer > 0.0 {
            return;
        }
        let level = self.core.level;
        self.ensure_sim(sh, level);
        let c = &mut self.core;
        let sim = self.sims.get_mut(&level).expect("sim");
        for m in &sim.mobs {
            if m.friendly() || (m.kind == actors::STALKER && m.tele > 0.2) {
                continue;
            }
            if (m.x - c.px).abs() < m.half_w() + HALF_W && m.y > c.py - TALL && m.y - m.tall() < c.py {
                c.hurt(sh, m.damage(), m.x);
            }
        }
        let mut i = 0;
        while i < sim.projectiles.len() {
            let p = &mut sim.projectiles[i];
            if !p.hostile {
                i += 1;
                continue;
            }
            if p.homing {
                let dx = c.px - p.x;
                let dy = (c.py - 1.0) - p.y;
                let len = f64::max(0.1, hypot(dx, dy));
                let speed = f64::max(3.0, hypot(p.vx, p.vy));
                p.vx += (dx / len * speed - p.vx) * f64::min(1.0, dt * 1.6);
                p.vy += (dy / len * speed - p.vy) * f64::min(1.0, dt * 1.6);
            }
            if p.kind == actors::PILLAR && p.age < 0.12 {
                i += 1;
                continue;
            }
            let r = p.radius();
            let top = p.y - f64::max(r, p.reach());
            if c.px + HALF_W > p.x - r && c.px - HALF_W < p.x + r && c.py > top && c.py - TALL < p.y + r {
                let (damage, x, kind) = (p.damage, p.x, p.kind);
                c.hurt(sh, damage, x);
                if kind != actors::PILLAR && kind != actors::WAVE {
                    sim.projectiles.remove(i);
                    continue;
                }
            }
            i += 1;
        }
        c.hazard_timer -= dt;
        let mut x = (c.px - HALF_W).floor() as i32;
        while x <= (c.px + HALF_W).floor() as i32 {
            let mut y = (c.py - TALL).floor() as i32;
            while y <= (c.py - 0.01).floor() as i32 {
                let id = c.at(x, y);
                if id == items::SPIKES {
                    c.hurt(sh, 2, c.px - c.facing as f64);
                } else if id == items::LAVA && c.hazard_timer <= 0.0 {
                    c.hazard_timer = 0.45;
                    c.hurt(sh, 3, c.px - c.facing as f64);
                    let (sx, sy) = (c.screen_x(c.px), c.screen_y(c.py));
                    sh.burst(sx, sy, Color::web("#FF8A2E"), 6, -100.0);
                } else if id == items::KEY_FRAG {
                    c.set_tile(c.level, x, y, items::AIR);
                    sh.play1("rune");
                    let (sx, sy) = (c.screen_x(x as f64 + 0.5), c.screen_y(y as f64 + 0.5));
                    sh.burst(sx, sy, Color::web("#C9A8FF"), 18, 0.0);
                } else if id == items::THORN {
                    c.hurt(sh, 1, c.px - c.facing as f64);
                }
                y += 1;
            }
            x += 1;
        }
    }
}

impl Core {
    fn clamp_camera(&mut self) {
        if let LevelId::Dungeon(i) = self.level {
            let half_w = self.view_w / f64::max(1.0, self.block) / 2.0;
            let half_h = self.view_h / f64::max(1.0, self.block) / 2.0;
            let (w, h) = {
                let d = self.dungeon(i);
                (d.width as f64, d.height_tiles as f64)
            };
            self.cam_x = if w > half_w * 2.0 { f64::max(half_w, f64::min(w - half_w, self.cam_x)) } else { w / 2.0 };
            self.cam_y = if h > half_h * 2.0 { f64::max(half_h, f64::min(h - half_h, self.cam_y)) } else { h / 2.0 };
        }
    }
}

impl WorldGame {
    fn update_player(&mut self, sh: &mut Shared, dt: f64) {
        let c = &mut self.core;
        c.speed_buff -= dt;
        c.strength_buff -= dt;
        c.use_cooldown -= dt;
        c.push_cooldown -= dt;
        c.crate_clock -= dt;
        if c.crate_clock <= 0.0 && c.level != LevelId::World {
            c.crate_clock = 0.12;
            c.fall_crates(sh);
        }
        c.attack_cooldown -= dt;
        c.invulnerable -= dt;
        c.since_hurt += dt;
        c.regen += dt;
        if c.dead_timer > 0.0 {
            c.dead_timer -= dt;
            if c.dead_timer <= 0.0 {
                c.respawn();
                c.cam_ready = false;
            }
            return;
        }
        if c.since_hurt > 4.0 && c.regen > 3.0 && c.health < c.max_health {
            c.regen = 0.0;
            c.health += 1;
        }
        let dir = (c.right_key as i32) - (c.left_key as i32);
        if dir != 0 {
            c.facing_to(dir);
            c.front_target = 0.0;
        }
        c.front += (c.front_target - c.front) * f64::min(1.0, dt * 14.0);
        c.turn = f64::min(1.0, c.turn + dt * 7.0);
        let target = dir as f64 * 5.4 * if c.speed_buff > 0.0 { 1.4 } else { 1.0 };
        let ice = c.on_ground && c.at(c.px.floor() as i32, (c.py + 0.05).floor() as i32) == items::ICE;
        let accel = if c.on_ground { if ice { 12.0 } else { 46.0 } } else { 24.0 };
        if c.vx < target {
            c.vx = f64::min(target, c.vx + accel * dt);
        } else if c.vx > target {
            c.vx = f64::max(target, c.vx - accel * dt);
        }
        c.coyote = if c.on_ground { 0.09 } else { c.coyote - dt };
        if c.on_ground {
            c.air_jumps = if c.count(items::FEATHER) > 0 { 1 } else { 0 };
        }
        c.jump_buffer -= dt;
        if c.jump_buffer > 0.0 && (c.coyote > 0.0 || c.air_jumps > 0) {
            if c.coyote <= 0.0 {
                c.air_jumps -= 1;
                let (sx, sy) = (c.screen_x(c.px), c.screen_y(c.py));
                sh.burst(sx, sy, Color::rgba(240, 240, 255, 0.7), 8, 0.0);
            }
            c.vy = -12.9;
            c.coyote = 0.0;
            c.jump_buffer = 0.0;
            c.on_ground = false;
            let pitch = 0.95 + c.random.next_double() * 0.1;
            sh.play("jump", 0.8, pitch);
        }
        let body_at = c.at(c.px.floor() as i32, (c.py - 0.5).floor() as i32);
        if body_at == items::WATER || body_at == items::LAVA {
            // in liquid: slow sinking, hold jump to swim up, everything drags
            c.vy = f64::min(if body_at == items::LAVA { 2.5 } else { 4.0 }, c.vy + GRAVITY * 0.25 * dt);
            if c.jump_held {
                c.vy = f64::max(-6.0, c.vy - 30.0 * dt);
            }
            c.vx *= pow(if body_at == items::LAVA { 0.2 } else { 0.5 }, dt);
        } else {
            if !c.jump_held && c.vy < -4.0 {
                c.vy += GRAVITY * 1.4 * dt;
            }
            c.vy = f64::min(28.0, c.vy + GRAVITY * dt);
        }
        c.move_x(sh, c.vx * dt);
        let was_ground = c.on_ground;
        let fall = c.vy;
        c.move_y(c.vy * dt);
        if c.on_ground && !was_ground && fall > 9.0 {
            sh.play("land", 0.7, 1.0);
            let (sx, sy) = (c.screen_x(c.px), c.screen_y(c.py));
            sh.burst(sx, sy, Color::rgba(200, 170, 150, 0.6), 5, 300.0);
            if fall > 25.0 {
                c.hurt(sh, ((fall - 23.0) / 1.5) as i32, c.px);
            }
        }
        if c.on_ground && c.vx.abs() > 0.5 {
            c.walk_phase += c.vx.abs() * dt * 2.3;
            c.walk_amount = f64::min(1.0, c.walk_amount + dt * 6.0);
            c.step_timer -= dt;
            if c.step_timer <= 0.0 {
                c.step_timer = 0.3;
                let pitch = 0.9 + c.random.next_double() * 0.2;
                sh.play("step", 0.6, pitch);
            }
        } else {
            c.walk_amount = f64::max(0.0, c.walk_amount - dt * 6.0);
        }
        if c.py > c.level_height() as f64 + 4.0 {
            c.hurt(sh, 4, c.px);
            c.respawn();
        }
        c.swing = f64::min(1.0, c.swing + dt / 0.26);
        self.handle_mouse(sh, dt);
    }
}

impl Core {
    fn move_x(&mut self, sh: &mut Shared, d: f64) {
        let nx = self.px + d;
        if !self.blocked(nx, self.py) {
            self.px = nx;
            return;
        }
        let dir = if d > 0.0 { 1 } else { -1 };
        let cx = (nx + dir as f64 * HALF_W).floor() as i32;
        let cy = (self.py - 0.5).floor() as i32;
        if self.at(cx, cy) == items::CRATE && self.at(cx.wrapping_add(dir), cy) == items::AIR && self.push_cooldown <= 0.0 {
            // push the crate one block along
            self.push_cooldown = 0.18;
            self.set_tile(self.level, cx, cy, items::AIR);
            self.set_tile(self.level, cx.wrapping_add(dir), cy, items::CRATE);
            sh.play("drop", 0.5, 1.4);
            self.vx *= 0.3;
            return;
        }
        if self.on_ground && !self.blocked(nx, self.py - 1.0) && !self.blocked(self.px, self.py - 1.0) {
            self.px = nx;
            self.py -= 1.0;
            return;
        }
        self.px = if d > 0.0 { (nx + HALF_W).floor() - HALF_W - 1e-4 } else { (nx - HALF_W).floor() + 1.0 + HALF_W + 1e-4 };
        if self.blocked(self.px, self.py) {
            self.px -= d;
        }
        self.vx = 0.0;
    }

    fn move_y(&mut self, d: f64) {
        let ny = self.py + d;
        if d > 0.0 && !self.down_key {
            let row = ny.floor() as i32;
            if self.py <= row as f64 + 1e-3 {
                for x in ((self.px - HALF_W).floor() as i32)..=((self.px + HALF_W - 1e-6).floor() as i32) {
                    if self.at(x, row) == items::PLATFORM {
                        self.py = row as f64 - 1e-4;
                        self.vy = 0.0;
                        self.on_ground = true;
                        return;
                    }
                }
            }
        }
        if !self.blocked(self.px, ny) {
            self.py = ny;
            self.on_ground = d >= 0.0 && (self.blocked(self.px, self.py + 0.02) || self.on_platform());
            return;
        }
        if d > 0.0 {
            self.py = ny.floor() - 1e-4;
            if self.blocked(self.px, self.py) {
                self.py = (self.py - TALL).ceil() + TALL - 1e-4;
            }
            self.on_ground = true;
        } else {
            self.py = (ny - TALL).floor() + 1.0 + TALL + 1e-4;
        }
        self.vy = 0.0;
    }

    fn on_platform(&self) -> bool {
        if self.down_key {
            return false;
        }
        let row = (self.py + 0.02).floor() as i32;
        if (self.py + 1e-4 - row as f64).abs() > 0.02 {
            return false;
        }
        ((self.px - HALF_W).floor() as i32..=(self.px + HALF_W - 1e-6).floor() as i32).any(|x| self.at(x, row) == items::PLATFORM)
    }

    /// Crates near you drop one block whenever there's nothing under them.
    fn fall_crates(&mut self, sh: &mut Shared) {
        let x0 = (self.px.floor() as i32).wrapping_sub(20);
        let y0 = (self.py.floor() as i32).wrapping_sub(14);
        let mut y = y0.wrapping_add(28);
        while y >= y0 {
            for x in x0..=x0.wrapping_add(40) {
                if self.at(x, y) == items::CRATE && self.at(x, y + 1) == items::AIR {
                    self.set_tile(self.level, x, y, items::AIR);
                    self.set_tile(self.level, x, y + 1, items::CRATE);
                    if items::solid(self.at(x, y + 2)) {
                        sh.play("land", 0.6, 0.8);
                        sh.shake(1.5);
                    }
                }
            }
            y -= 1;
        }
    }

    fn facing_to(&mut self, dir: i32) {
        if dir != self.facing {
            self.facing = dir;
            self.turn = 0.2;
        }
    }

    // ------------------------------------------------------------------ the player getting hurt

    pub(crate) fn hurt(&mut self, sh: &mut Shared, damage: i32, from_x: f64) {
        if self.invulnerable > 0.0 || self.dead_timer > 0.0 || damage <= 0 {
            return;
        }
        let def = items::defense(self.armor);
        let taken = 1.max(java::round(damage as f64 * (1.0 - def as f64 * 0.06)) as i32);
        self.health = self.health.wrapping_sub(taken);
        self.invulnerable = 0.8;
        self.since_hurt = 0.0;
        self.vx = signum(self.px - from_x) * 8.0;
        self.vy = -6.0;
        self.on_ground = false;
        sh.play1("hurt");
        sh.shake(6.0);
        sh.flash(Color::rgba(215, 38, 45, 0.35));
        if self.health <= 0 {
            self.health = 0;
            self.dead_timer = 2.4;
            sh.play1("death");
            let (sx, sy) = (self.screen_x(self.px), self.screen_y(self.py - 1.0));
            sh.burst(sx, sy, Color::web("#D7262D"), 24, 300.0);
        }
    }

    pub fn release_all(&mut self) {
        self.mouse_left = false;
        self.mouse_right = false;
        self.left_key = false;
        self.right_key = false;
        self.down_key = false;
        self.jump_held = false;
    }

    pub fn say(&mut self, text: &str) {
        self.announcement = Some(text.to_string());
        self.announce_timer = 3.2;
    }

    pub fn coop_status(&self) -> &str {
        &self.coop_status
    }

    /// The player's skin for the HUD or the others.
    pub(crate) fn rig_or_default(rig: Option<Rc<SkinRig>>) -> Rc<SkinRig> {
        rig.unwrap_or_else(crate::shared::default_rig)
    }
}

impl MiniGame for WorldGame {
    fn id(&self) -> &'static str {
        "world"
    }

    fn music(&mut self) -> String {
        let c = &self.core;
        if let LevelId::Dungeon(i) = c.level {
            let d = c.dungeons[i].as_ref().expect("dungeon");
            if self.sims.get(&c.level).map_or(false, |s| s.boss.is_some()) && d.in_arena(c.px, c.py) {
                return format!("boss{i}");
            }
            return match d.theme {
                Theme::Crypt => "crypt",
                Theme::Foundry => "foundry",
                Theme::Spire => "spire",
            }
            .into();
        }
        if c.underground() {
            return "cave".into();
        }
        // the biome you're mostly in (with a little hysteresis so walking along a border doesn't flip the music)
        let wgt = c.world.biome_weights(c.px);
        let now = if wgt[1] > 0.6 {
            "ash"
        } else if wgt[2] > 0.6 {
            "frost"
        } else if wgt[0] > 0.6 {
            "forest"
        } else {
            c.biome_track
        };
        self.core.biome_track = now;
        now.into()
    }

    fn keeps_running(&self) -> bool {
        self.core.coop.as_ref().map_or(false, |c| c.alive() && if c.is_host() { c.peer_count() > 0 } else { self.core.joined })
    }

    fn update(&mut self, sh: &mut Shared, dt: f64) -> Result<(), Cme> {
        self.update_game(sh, dt)
    }

    fn render(&mut self, sh: &mut Shared, g: &mut GraphicsContext, w: f64, h: f64, t: f64) {
        self.render_game(sh, g, w, h, t);
    }

    fn key(&mut self, sh: &mut Shared, code: Key, down: bool) {
        let c = &mut self.core;
        match code {
            Key::A | Key::Left => c.left_key = down,
            Key::D | Key::Right => c.right_key = down,
            Key::S | Key::Down => c.down_key = down,
            Key::W | Key::Up | Key::Space => {
                if down && !c.jump_held {
                    c.jump_buffer = 0.13;
                }
                c.jump_held = down;
            }
            Key::Digit(n) => {
                if down && (1..=9).contains(&n) {
                    c.select(sh, n as i32 - 1);
                }
            }
            _ => {}
        }
        if down {
            c.front_target = 0.0;
        }
    }

    fn mouse(&mut self, _sh: &mut Shared, event: MouseEvent) {
        let c = &mut self.core;
        c.mouse_x = event.x;
        c.mouse_y = event.y;
        if event.kind == MouseKind::Pressed {
            match event.button {
                MouseButton::Primary => c.mouse_left = true,
                MouseButton::Secondary => {
                    c.mouse_right = true;
                    c.use_cooldown = 0.0;
                }
                MouseButton::None => {}
            }
        } else if event.kind == MouseKind::Released {
            match event.button {
                MouseButton::Primary => c.mouse_left = false,
                MouseButton::Secondary => c.mouse_right = false,
                MouseButton::None => {}
            }
        }
    }

    fn scroll(&mut self, sh: &mut Shared, delta_y: f64) {
        if delta_y != 0.0 {
            let c = &mut self.core;
            c.select(sh, c.selected as i32 + if delta_y < 0.0 { 1 } else { -1 });
        }
    }

    fn restful(&self) -> bool {
        if self.keeps_running() {
            return false;
        }
        let c = &self.core;
        let danger = self.sims.get(&c.level).map_or(false, |s| s.mobs.iter().any(|m| !m.friendly() && (m.x - c.px).abs() < 12.0));
        c.on_ground && c.vx.abs() < 0.1 && !danger && c.dead_timer <= 0.0 && !c.mouse_left && !c.mouse_right
    }

    fn rest(&mut self) {
        self.core.front_target = 1.0;
        self.core.release_all();
    }

    fn save(&mut self, out: &mut Object) {
        self.save_world(out);
    }

    fn load(&mut self, _sh: &mut Shared, input: &Object) -> Result<(), String> {
        self.load_world(input)
    }

    fn dispose(&mut self) {
        self.stop_coop_silently();
        self.core.world.clear_cache();
        self.sims.clear();
        self.core.floaters.clear();
        self.core.remotes.clear();
        self.core.pickups.clear();
    }
}
