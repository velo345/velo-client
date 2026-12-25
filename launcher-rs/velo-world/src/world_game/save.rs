//! `WorldGame`: the world part of arcade.json (v2), and the screenshot tour scenes.

use super::party::{edits, read_edits};
use super::{Core, Ctx, WorldGame, SLOTS};
use crate::actors::{self, Mob};
use crate::gson::{Object, Value};
use crate::items;
use crate::java;
use crate::level::{Level, LevelId};
use crate::shared::Shared;
use crate::sim::{Cme, Target};
use crate::world::{self, World};

impl WorldGame {
    pub(super) fn save_world(&mut self, out: &mut Object) {
        let c = &mut self.core;
        if c.joined && c.own_world.is_some() {
            // a guest saves their own world, not the one they're visiting
            let own = c.own_world.take().expect("checked");
            let own_d = c.own_dungeons.take().unwrap_or([None, None, None]);
            let keep = std::mem::replace(&mut c.world, own);
            let keep_d = std::mem::replace(&mut c.dungeons, own_d);
            let keep_level = c.level;
            c.level = LevelId::World;
            let y = c.world.surface(0) as f64;
            c.save_into(out, "world", 0.5, y);
            c.own_world = Some(std::mem::replace(&mut c.world, keep));
            c.own_dungeons = Some(std::mem::replace(&mut c.dungeons, keep_d));
            c.level = keep_level;
            return;
        }
        let (level, x, y) = (c.level.name(), c.px, c.py);
        c.save_into(out, &level, x, y);
    }

    pub(super) fn load_world(&mut self, input: &Object) -> Result<(), String> {
        if !input.has("seed") || !input.has("v") || input.int("v")? < 2 {
            return Ok(()); // the first (pre-dungeon) format: a fresh world
        }
        let c = &mut self.core;
        c.world = World::new(input.long("seed")?);
        if input.has("cleared") {
            let a = input.array("cleared")?;
            for i in 0..3 {
                c.world.cleared[i] = a.get(i).ok_or("short array")?.as_int()? == 1;
            }
        }
        let world_edits = match input.get("edits") {
            Some(v) => Some(v.as_array()?),
            None => None,
        };
        read_edits(&mut c.world, world_edits)?;
        c.dungeons = [None, None, None];
        if input.has("dungeons") {
            let ds = input.array("dungeons")?;
            for i in 0..3.min(ds.len()) {
                let d = ds[i].as_object()?;
                if d.has("edits") {
                    let dg = c.dungeon(i);
                    read_edits(dg, Some(d.array("edits")?))?;
                    dg.apply_edits();
                    dg.boss_defeated = d.has("boss") && d.bool("boss")?;
                }
            }
        }
        self.sims.clear();
        let inv = match input.get("inventory") {
            Some(v) => Some(v.as_array()?),
            None => None,
        };
        c.ids = [0; SLOTS];
        c.counts = [0; SLOTS];
        if let Some(inv) = inv {
            let mut i = 0;
            while i < SLOTS && i * 2 + 1 < inv.len() {
                let id = inv[i * 2].as_int()?;
                if items::known(id) {
                    c.ids[i] = id;
                    c.counts[i] = inv[i * 2 + 1].as_int()?;
                }
                i += 1;
            }
        }
        let level = if input.has("level") { input.str("level")?.to_string() } else { "world".into() };
        let level = LevelId::parse(&level).ok_or("no such level")?;
        c.level = c.ensure(level);
        c.px = input.double("px")?;
        c.py = input.double("py")?;
        c.return_x = if input.has("rx") { input.double("rx")? } else { 0.0 };
        c.return_y = if input.has("ry") { input.double("ry")? } else { 0.0 };
        c.max_health = if input.has("maxHealth") { input.int("maxHealth")? } else { 10 };
        c.health = if input.has("health") { c.max_health.min(input.int("health")?) } else { c.max_health };
        c.armor = if input.has("armor") { input.int("armor")? } else { 0 };
        let selected = if input.has("selected") { input.int("selected")? } else { 0 };
        // (a broken value would only crash the Java game later; keep it on the hotbar)
        c.selected = if (0..SLOTS as i32).contains(&selected) { selected as usize } else { 0 };
        c.friendly_fire = input.has("friendlyFire") && input.bool("friendlyFire")?;
        c.hint_seen = input.has("hintSeen") && input.bool("hintSeen")?;
        if c.blocked(c.px, c.py) {
            c.respawn();
        }
        c.cam_ready = false;
        Ok(())
    }

    // ------------------------------------------------------------------ screenshot tour

    pub fn tour_setup(&mut self, sh: &mut Shared, scene: &str) {
        {
            let c = &mut self.core;
            c.ids = [0; SLOTS];
            c.counts = [0; SLOTS];
            for (id, n) in [
                (items::IRON_PICK, 1),
                (items::BLOOD_SWORD, 1),
                (items::BONE_BOW, 1),
                (items::TORCH, 24),
                (items::PLANKS, 37),
                (items::ARROW, 40),
                (items::HEAL_POTION, 3),
                (items::RUBY, 4),
                (items::MAP_CRYPT, 1),
                (items::MAP_FOUNDRY, 1),
                (items::ANVIL, 1),
                (items::HEART_CRYSTAL, 2),
            ] {
                c.give(sh, id, n);
            }
            c.armor = items::RUBY_ARMOR;
            c.max_health = 16;
            c.health = 13;
            c.floaters.clear();
            c.hint_seen = true;
            c.selected = 1;
            c.front = 0.0;
            c.front_target = 0.0;
            c.cam_ready = false;
        }
        self.sims.clear();
        match scene {
            "cave" => {
                self.core.level = LevelId::World;
                let mut found = None;
                'outer: for x in 4..400 {
                    let s = self.core.world.surface(x);
                    for y in s + 16..world::HEIGHT - 4 {
                        let w = &self.core.world;
                        if w.get(x, y) == items::AIR && w.get(x, y - 1) == items::AIR && items::solid(w.get(x, y + 1)) {
                            found = Some((x, y));
                            break 'outer;
                        }
                    }
                }
                if let Some((x, y)) = found {
                    self.core.px = x as f64 + 0.5;
                    self.core.py = (y + 1) as f64 - 1e-3;
                    self.core.world.set(x + 3, y - 1, items::TORCH);
                    let sim = self.sim(sh, LevelId::World);
                    sim.mobs.push(Mob::new(900, actors::TRADER, x as f64 - 2.5, (y + 1) as f64 - 1e-3));
                    sim.mobs.push(Mob::new(901, actors::BAT, (x + 4) as f64, y as f64 - 1.5));
                }
            }
            "ash" | "frost" => {
                self.core.level = LevelId::World;
                let want = if scene == "ash" { world::ASHLANDS } else { world::FROST };
                let mut x = 40;
                while x < 6000 {
                    let w = &self.core.world;
                    if w.biome(x) == want && w.biome(x + 30) == want && w.biome(x - 30) == want {
                        let c = &mut self.core;
                        c.px = x as f64 + 0.5;
                        c.py = c.world.surface(x) as f64;
                        while c.blocked(c.px, c.py) {
                            c.py -= 1.0;
                        }
                        let kind = if want == world::ASHLANDS { actors::SCUTTLER } else { actors::FROST_WISP };
                        let px = c.px;
                        let my = if want == world::ASHLANDS { c.world.surface(px as i32 + 6) as f64 } else { c.py - 3.0 };
                        self.sim(sh, LevelId::World).mobs.push(Mob::new(902, kind, px + 6.0, my));
                        break;
                    }
                    x += 7;
                }
            }
            "village" | "outpost" => {
                self.core.level = LevelId::World;
                let want = if scene == "village" { world::VILLAGE } else { world::OUTPOST };
                for r in 1..60 {
                    let st = self.core.world.structure_for(if r % 2 == 0 { r / 2 } else { -(r / 2) - 1 });
                    if st.kind != want {
                        continue;
                    }
                    let c = &mut self.core;
                    c.px = if want == world::VILLAGE {
                        st.houses[1.min(st.houses.len().saturating_sub(1))][0] as f64 - 1.5
                    } else {
                        st.x0 as f64 - 3.5
                    };
                    c.py = c.world.surface(c.px.floor() as i32) as f64;
                    while c.blocked(c.px, c.py) {
                        c.py -= 1.0;
                    }
                    self.ensure_sim(sh, LevelId::World);
                    for _ in 0..90 {
                        let t = [Target { who: "local".into(), x: self.core.px, y: self.core.py }];
                        let sim = self.sims.get_mut(&LevelId::World).expect("sim");
                        let _ = sim.update(&mut Ctx { c: &mut self.core, sh }, 1.0 / 60.0, &t, true);
                    }
                    if want == world::VILLAGE {
                        let villager = self.sims[&LevelId::World]
                            .mobs
                            .iter()
                            .position(|m| m.kind == actors::VILLAGER && java::floor_mod_i(m.id, 3) != 0);
                        if let Some(i) = villager {
                            let c = &mut self.core;
                            let m = &mut self.sims.get_mut(&LevelId::World).expect("sim").mobs[i];
                            c.speak(sh, m);
                        }
                    }
                    break;
                }
            }
            "riddle0" | "riddle1" | "riddle2" => {
                let index = (scene.as_bytes()[6] - b'0') as usize;
                let c = &mut self.core;
                let piece = c.dungeon(index).puzzle[0];
                c.level = LevelId::Dungeon(index);
                c.px = piece[0] as f64 - 2.5;
                c.py = (piece[1] + 1) as f64 - 1e-3;
                let mut up = 0;
                while up < 6 && c.blocked(c.px, c.py) {
                    c.py -= 1.0;
                    up += 1;
                }
                let px = c.px;
                self.sim(sh, LevelId::Dungeon(index)).mobs.retain(|m| (m.x - px).abs() >= 14.0);
                let c = &mut self.core;
                let (title, riddle) = {
                    let d = c.dungeon(index);
                    (d.theme.title(), d.riddle.name().to_lowercase())
                };
                c.say(&format!("{title} \u{b7} {riddle}"));
            }
            "dungeon" | "foundry" | "spire" => {
                let index = match scene {
                    "dungeon" => 0,
                    "foundry" => 1,
                    _ => 2,
                };
                let c = &mut self.core;
                let (sx, sy) = {
                    let d = c.dungeon(index);
                    (d.start_x, d.start_y)
                };
                c.level = LevelId::Dungeon(index);
                c.px = sx as f64 + 0.5;
                c.py = sy as f64 - 1e-3;
                self.ensure_sim(sh, LevelId::Dungeon(index));
            }
            "boss" | "boss1" | "boss2" => {
                let index = match scene {
                    "boss" => 0,
                    "boss1" => 1,
                    _ => 2,
                };
                let level = LevelId::Dungeon(index);
                let c = &mut self.core;
                let (doors, bx, by) = {
                    let d = c.dungeon(index);
                    (d.doors.clone(), d.boss_x, d.boss_y)
                };
                c.level = level;
                for door in doors {
                    c.dungeon(index).set(door[0], door[1], door[2]);
                }
                c.px = bx - 7.0;
                c.py = by;
                self.sim(sh, level).mobs.clear();
                let t = [Target { who: "local".into(), x: self.core.px, y: self.core.py }];
                let sim = self.sims.get_mut(&level).expect("sim");
                let _ = sim.update(&mut Ctx { c: &mut self.core, sh }, 0.016, &t, true);
                if index > 0 {
                    if let Some(i) = sim.boss.and_then(|b| sim.find(b)) {
                        sim.mobs[i].phase = 2; // the screenshots show the enraged look for these two
                    }
                }
            }
            _ => {
                let c = &mut self.core;
                c.level = LevelId::World;
                for x in 6..300 {
                    if c.world.is_tree(x) {
                        c.px = x as f64 - 5.5;
                        c.py = c.world.surface(c.px.floor() as i32) as f64;
                        break;
                    }
                }
                let sx = (c.px + 8.5).floor() as i32;
                let (mx, my) = (c.px + 8.5, c.world.surface(sx) as f64);
                self.sim(sh, LevelId::World).mobs.push(Mob::new(903, actors::SLIME, mx, my));
            }
        }
    }

    /// Tour: let the fight run a little so a boss move is mid-way.
    /// `Err` = the Java `Sim.update` threw a ConcurrentModificationException, which `tourAdvance` does not catch.
    pub fn tour_advance(&mut self, sh: &mut Shared, seconds: f64) -> Result<(), Cme> {
        let level = self.core.level;
        if !self.sims.contains_key(&level) {
            return Ok(());
        }
        let mut s = 0.0;
        while s < seconds {
            let t = [Target { who: "local".into(), x: self.core.px, y: self.core.py }];
            let sim = self.sims.get_mut(&level).expect("sim");
            sim.update(&mut Ctx { c: &mut self.core, sh }, 1.0 / 60.0, &t, true)?;
            s += 1.0 / 60.0;
        }
        Ok(())
    }
}

impl Core {
    fn save_into(&self, out: &mut Object, level_id: &str, x: f64, y: f64) {
        out.add("v", 2);
        out.add("seed", self.world.seed);
        out.add("level", level_id);
        out.add("px", x);
        out.add("py", y);
        out.add("rx", self.return_x);
        out.add("ry", self.return_y);
        out.add("health", 1.max(self.health));
        out.add("maxHealth", self.max_health);
        out.add("armor", self.armor);
        out.add("selected", self.selected);
        out.add("friendlyFire", self.friendly_fire);
        out.add("hintSeen", self.hint_seen || self.hint_timer > 12.0);
        let mut inv = Vec::with_capacity(SLOTS * 2);
        for i in 0..SLOTS {
            inv.push(Value::from(self.ids[i]));
            inv.push(Value::from(self.counts[i]));
        }
        out.add("inventory", inv);
        out.add("edits", edits(&self.world));
        out.add("cleared", self.world.cleared.iter().map(|&b| Value::from(if b { 1 } else { 0 })).collect::<Vec<_>>());
        let ds: Vec<Value> = (0..3)
            .map(|i| {
                let mut d = Object::new();
                if let Some(dg) = &self.dungeons[i] {
                    d.add("edits", edits(dg));
                    d.add("boss", dg.boss_defeated);
                }
                Value::Object(d)
            })
            .collect();
        out.add("dungeons", ds);
    }
}
