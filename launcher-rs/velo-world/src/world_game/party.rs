//! `WorldGame`: party co-op - the leader's launcher hosts the game, members connect to it, messages are JSON lines.

use super::{round2, Core, Ctx, Pickup, WorldGame};
use crate::actors::{self, Mob, Proj};
use crate::coop::PartyState;
use crate::gson::{Object, Value};
use crate::items;
use crate::java;
use crate::level::{key, key_x, key_y, Level, LevelId};
use crate::shared::Shared;
use crate::skin_rig::SkinRig;
use crate::world::World;
use std::collections::HashSet;
use std::rc::Rc;
use std::sync::Arc;

/// Another party member in the same game.
#[derive(Clone)]
pub struct Remote {
    pub name: String,
    pub level: String,
    pub x: f64,
    pub y: f64,
    pub nx: f64,
    pub ny: f64,
    pub facing: i32,
    pub walk: f64,
    pub swing: f64,
    pub held: i32,
    pub armor: i32,
    pub dead: bool,
    pub front: f64,
    pub hurt: f64,
    pub rig: Option<Rc<SkinRig>>,
    pub skin_asked: bool,
    /// When we last heard from them (`System.nanoTime`).
    pub seen_at: i64,
}

impl Default for Remote {
    fn default() -> Self {
        Remote {
            name: String::new(),
            level: "world".into(),
            x: 0.0,
            y: 0.0,
            nx: 0.0,
            ny: 0.0,
            facing: 1,
            walk: 0.0,
            swing: 1.0,
            held: 0,
            armor: 0,
            dead: false,
            front: 0.0,
            hurt: 0.0,
            rig: None,
            skin_asked: false,
            seen_at: java::nano_time(),
        }
    }
}

/// Network coordinates far outside any world are ignored (the Java int arithmetic would just wrap around).
const COORD_LIMIT: i32 = 100_000_000;

fn int_array(a: &[Value], i: usize) -> Result<i32, String> {
    a.get(i).ok_or("short array")?.as_int()
}

fn num_array(a: &[Value], i: usize) -> Result<f64, String> {
    a.get(i).ok_or("short array")?.as_double()
}

pub(super) fn edits(l: &dyn Level) -> Vec<Value> {
    let mut a = Vec::new();
    for (&k, &v) in l.edits().iter() {
        a.push(Value::from(key_x(k)));
        a.push(Value::from(key_y(k)));
        a.push(Value::from(v));
    }
    a
}

pub(super) fn read_edits(l: &mut dyn Level, a: Option<&[Value]>) -> Result<(), String> {
    let Some(a) = a else { return Ok(()) };
    let mut i = 0;
    while i + 2 < a.len() {
        let (x, y, v) = (a[i].as_int()?, a[i + 1].as_int()?, a[i + 2].as_int()?);
        l.edits_mut().insert(key(x, y), v);
        i += 3;
    }
    Ok(())
}

impl WorldGame {
    pub(super) fn coop_tick(&mut self, sh: &mut Shared, dt: f64) {
        self.apply_connection();
        self.apply_skins();
        let c = &mut self.core;
        let party = c.social.party();
        let token = c.social.session_token();
        let in_party = party.as_ref().map_or(false, |p| p.members.len() > 1) && token.is_some() && !c.tour;
        let (Some(party), Some(token), true) = (party, token, in_party) else {
            if self.core.coop.is_some() {
                self.leave_coop(sh, "The party ended");
            }
            return;
        };
        let leader = c.social.is_party_leader();
        if let Some(coop) = c.coop.as_ref() {
            if !coop.alive() || coop.is_host() != leader {
                let why = if coop.is_host() { "Hosting stopped" } else { "Lost the connection to the host" };
                self.leave_coop(sh, why);
            }
        }
        let c = &mut self.core;
        c.coop_retry -= dt;
        if c.coop.is_none() && !c.coop_connecting && c.coop_retry <= 0.0 {
            c.coop_connecting = true;
            c.coop_retry = if leader { 10.0 } else { 5.0 };
            let (tx, rx) = std::sync::mpsc::channel();
            c.connecting = Some(rx);
            let social = c.social.clone();
            let spawned = std::thread::Builder::new().name("velo-arcade-connect".into()).spawn(move || {
                let _ = tx.send((leader, social.connect(leader, &token)));
            });
            if spawned.is_err() {
                c.coop_connecting = false;
            }
        }
        if c.coop.is_none() {
            return;
        }
        let messages = c.coop.as_mut().map(|l| l.drain()).unwrap_or_default();
        for m in messages {
            // a bad message: skip it
            let _ = self.on_message(sh, m);
        }
        if self.core.coop.as_ref().map_or(false, |c| c.is_host()) {
            self.drop_gone_members(&party);
        }
        self.core.net_timer -= dt;
        if self.core.net_timer <= 0.0 {
            self.core.net_timer = 1.0 / 12.0;
            self.send_state();
        }
    }

    /// The connect thread's answer (Java posts it back to the UI thread).
    pub(super) fn apply_connection(&mut self) {
        let c = &mut self.core;
        let Some(rx) = c.connecting.as_ref() else { return };
        let Ok((leader, result)) = rx.try_recv() else { return };
        c.connecting = None;
        c.coop_connecting = false;
        match result {
            Ok(mut link) => {
                if link.is_host() {
                    c.coop_status = "Hosting for your party".into();
                } else {
                    let mut hello = Object::new();
                    hello.add("t", "hello");
                    link.send(&hello);
                    c.coop_status = "Joining the leader's world...".into();
                }
                c.coop = Some(link);
            }
            Err(_) => {
                if !leader {
                    c.coop_status = "Waiting for the party leader to play".into();
                }
            }
        }
    }

    fn apply_skins(&mut self) {
        let c = &mut self.core;
        while let Ok((uuid, png, slim)) = c.skins.1.try_recv() {
            if let Some(r) = c.remotes.get_mut(&uuid) {
                r.rig = Some(Rc::new(SkinRig::from(Some(&png), slim)));
            }
        }
    }

    /// Host: someone who left the party (or went silent - the relay doesn't always close their stream) leaves the
    /// world too.
    fn drop_gone_members(&mut self, party: &PartyState) {
        let c = &mut self.core;
        if c.remotes.is_empty() {
            return;
        }
        let norm = |s: &str| s.replace('-', "").to_lowercase();
        let members: HashSet<String> = party.members.iter().map(|m| norm(m)).collect();
        let now = java::nano_time();
        let gone: Vec<(String, String)> = c
            .remotes
            .iter()
            .filter(|(id, r)| !members.contains(&norm(id)) || now.wrapping_sub(r.seen_at) > 8_000_000_000)
            .map(|(id, r)| (id.clone(), r.name.clone()))
            .collect();
        for (id, name) in gone {
            c.remotes.remove(&id);
            if let Some(coop) = c.coop.as_mut() {
                coop.drop_peer(&id);
            }
            let who = if name.is_empty() { "A player".to_string() } else { name };
            c.say(&format!("{who} left"));
        }
    }

    /// The arcade stops (launch, page change): drop the party link.
    pub fn stop_coop(&mut self, sh: &mut Shared) {
        if self.core.coop.is_some() {
            self.leave_coop(sh, "Stopped playing");
        }
    }

    pub(super) fn stop_coop_silently(&mut self) {
        if let Some(mut coop) = self.core.coop.take() {
            coop.close();
        }
        self.core.connecting = None;
        self.core.coop_connecting = false;
        self.core.remotes.clear();
        self.core.coop_status.clear();
        self.back_to_own_world();
    }

    /// A guest goes home: own world back, sims and drops gone. Returns whether we had joined.
    fn back_to_own_world(&mut self) -> bool {
        let c = &mut self.core;
        if !c.joined {
            return false;
        }
        c.joined = false;
        if let Some(own) = c.own_world.take() {
            c.world = own;
            if let Some(d) = c.own_dungeons.take() {
                c.dungeons = d;
            }
        }
        c.own_dungeons = None;
        self.sims.clear();
        c.pickups.clear();
        c.level = LevelId::World;
        c.respawn();
        c.cam_ready = false;
        true
    }

    fn leave_coop(&mut self, _sh: &mut Shared, why: &str) {
        if let Some(mut coop) = self.core.coop.take() {
            coop.close();
        }
        self.core.remotes.clear();
        self.core.coop_status.clear();
        if self.back_to_own_world() {
            self.core.say(&format!("{why} - back in your own world"));
        }
    }

    fn on_message(&mut self, sh: &mut Shared, mut m: Object) -> Result<(), String> {
        let kind = m.str("t")?.to_string();
        let from = if m.has("_from") { m.str("_from")?.to_string() } else { String::new() };
        let host = self.core.coop.as_ref().map_or(false, |c| c.is_host());
        match kind.as_str() {
            "_join" => {
                let name = {
                    let r = self.core.remotes.compute_if_absent(from.clone(), Remote::default);
                    r.name = m.str("name")?.to_string();
                    r.name.clone()
                };
                self.core.say(&format!("{name} joined your world"));
                sh.play1("level");
                let welcome = self.welcome();
                if let Some(coop) = self.core.coop.as_mut() {
                    coop.send_to(&from, &welcome);
                }
            }
            "_leave" => {
                if let Some(r) = self.core.remotes.remove(&from) {
                    self.core.say(&format!("{} left", r.name));
                }
            }
            "hello" => {
                if host {
                    let welcome = self.welcome();
                    if let Some(coop) = self.core.coop.as_mut() {
                        coop.send_to(&from, &welcome);
                    }
                }
            }
            "welcome" => self.receive_welcome(sh, &m)?,
            "rules" => {
                self.core.friendly_fire = m.bool("ff")?;
                let text = format!("Friendly fire {}", if self.core.friendly_fire { "on" } else { "off" });
                self.core.say(&text);
            }
            "set" => {
                let l = LevelId::parse(m.str("l")?).ok_or("no such level")?;
                let l = self.core.ensure(l);
                let (x, y, id) = (m.int("x")?, m.int("y")?, m.int("id")?);
                if x.unsigned_abs() < COORD_LIMIT as u32 {
                    self.core.level_mut(l).set(x, y, id);
                }
                if host {
                    if let Some(coop) = self.core.coop.as_mut() {
                        coop.send_except(&from, &m);
                    }
                }
            }
            "me" => {
                self.core.remotes.compute_if_absent(from.clone(), Remote::default);
                m.add("uuid", from.as_str());
                self.core.read_remote(&from, &m)?;
            }
            "players" => {
                let mut seen = HashSet::new();
                let mine = self.core.social.my_uuid().unwrap_or_else(|| "null".into());
                for el in m.array("p")? {
                    let p = el.as_object()?;
                    let uuid = p.str("uuid")?.to_string();
                    if uuid == mine {
                        continue;
                    }
                    seen.insert(uuid.clone());
                    {
                        let r = self.core.remotes.compute_if_absent(uuid.clone(), Remote::default);
                        if p.has("name") {
                            r.name = p.str("name")?.to_string();
                        }
                    }
                    self.core.read_remote(&uuid, p)?;
                }
                self.core.remotes.retain(|k, _| seen.contains(k));
            }
            "sim" => {
                let level = self.core.level;
                if m.str("l")? != level.name() {
                    return Ok(());
                }
                self.ensure_sim(sh, level);
                let sim = self.sims.get_mut(&level).expect("sim");
                let mut alive = HashSet::new();
                for el in m.array("m")? {
                    let a = el.as_array()?;
                    let id = int_array(a, 0)?;
                    alive.insert(id);
                    let index = match sim.find(id) {
                        Some(i) => i,
                        None => {
                            sim.mobs.push(Mob::new(id, int_array(a, 1)?, num_array(a, 2)?, num_array(a, 3)?));
                            sim.mobs.len() - 1
                        }
                    };
                    let mob = &mut sim.mobs[index];
                    mob.nx = num_array(a, 2)?;
                    mob.ny = num_array(a, 3)?;
                    mob.hp = int_array(a, 4)?;
                    mob.max_hp = int_array(a, 5)?;
                    mob.facing = int_array(a, 6)?;
                    mob.phase = int_array(a, 7)?;
                    mob.mv = int_array(a, 8)?;
                    mob.move_t = num_array(a, 9)?;
                    mob.tele = num_array(a, 10)?;
                    mob.on_ground = int_array(a, 11)? == 1;
                    if int_array(a, 12)? == 1 {
                        mob.hurt = 0.18;
                    }
                    if a.len() > 13 {
                        mob.vent = num_array(a, 13)?;
                    }
                    if mob.boss() {
                        sim.boss = Some(id);
                    }
                }
                sim.mobs.retain(|x| alive.contains(&x.id));
                if sim.boss.map_or(false, |b| !alive.contains(&b)) {
                    sim.boss = None;
                }
            }
            "proj" => {
                let level = self.core.level;
                if m.str("l")? != level.name() {
                    return Ok(());
                }
                let a = m.array("p")?;
                let mut p = Proj::new(
                    int_array(a, 0)?,
                    num_array(a, 1)?,
                    num_array(a, 2)?,
                    num_array(a, 3)?,
                    num_array(a, 4)?,
                    int_array(a, 5)?,
                    int_array(a, 6)? == 1,
                );
                p.homing = int_array(a, 7)? == 1;
                p.gravity = num_array(a, 8)?;
                p.life = num_array(a, 9)?;
                self.sim(sh, level).projectiles.push(p);
            }
            "hit" => {
                let name = m.str("l")?;
                let level = LevelId::parse(name).filter(|l| l.name() == name);
                let Some(level) = level else { return Ok(()) };
                let Some(sim) = self.sims.get_mut(&level) else { return Ok(()) };
                let id = m.int("id")?;
                if sim.find(id).is_some() {
                    let (dmg, dir) = (m.int("dmg")?, m.double("dir")?);
                    sim.hit(&mut Ctx { c: &mut self.core, sh }, id, dmg, dir, &from);
                }
            }
            "shoot" => {
                let a = m.array("p")?;
                let level = LevelId::parse(m.str("l")?).ok_or("no such level")?;
                self.ensure_sim(sh, level);
                let p = Proj::new(actors::PLAYER_ARROW, num_array(a, 0)?, num_array(a, 1)?, num_array(a, 2)?, num_array(a, 3)?, int_array(a, 4)?, false);
                let sim = self.sims.get_mut(&level).expect("sim");
                sim.fire(&mut Ctx { c: &mut self.core, sh }, p);
            }
            "pvp" => {
                let to = m.str("to")?.to_string();
                let mine = self.core.social.my_uuid().unwrap_or_else(|| "null".into());
                if !self.core.friendly_fire {
                    return Ok(());
                }
                if !host || to == mine {
                    let (dmg, x) = (m.int("dmg")?, m.double("x")?);
                    self.core.hurt(sh, dmg, x);
                } else if let Some(coop) = self.core.coop.as_mut() {
                    coop.send_to(&to, &m);
                }
            }
            "loot" => {
                let a = m.array("items")?;
                let mut i = 0;
                while i + 1 < a.len() {
                    let (id, n) = (int_array(a, i)?, int_array(a, i + 1)?);
                    self.core.give(sh, id, n);
                    i += 2;
                }
            }
            "boss_dead" => {
                let index = m.int("d")?;
                if !(0..3).contains(&index) {
                    return Err("no such dungeon".into());
                }
                let index = index as usize;
                let (bx, by) = {
                    let d = self.core.dungeon(index);
                    (d.boss_x, d.boss_y)
                };
                self.core.boss_defeated_here(sh, index, bx, by - 2.0);
            }
            "say" => {
                let text = m.str("text")?.to_string();
                self.core.say(&text);
            }
            "drop" => {
                let p = Pickup {
                    pid: m.long("pid")?,
                    level: m.str("l")?.to_string(),
                    id: m.int("id")?,
                    count: m.int("n")?,
                    x: m.double("x")?,
                    y: m.double("y")?,
                    vx: m.double("vx")?,
                    vy: m.double("vy")?,
                    age: 0.0,
                    wait: 0.4,
                };
                if items::known(p.id) {
                    self.core.pickups.push(p);
                }
                if host {
                    if let Some(coop) = self.core.coop.as_mut() {
                        coop.send_except(&from, &m);
                    }
                }
            }
            "took" => {
                let pid = m.long("pid")?;
                self.core.pickups.retain(|p| p.pid != pid);
                if host {
                    if let Some(coop) = self.core.coop.as_mut() {
                        coop.send_except(&from, &m);
                    }
                }
            }
            _ => {}
        }
        Ok(())
    }

    fn send_state(&mut self) {
        let Some(coop) = self.core.coop.as_ref() else { return };
        if !coop.is_host() {
            if self.core.joined {
                let mut m = self.core.me();
                m.add("t", "me");
                if let Some(coop) = self.core.coop.as_mut() {
                    coop.send(&m);
                }
            }
            return;
        }
        if coop.peer_count() == 0 {
            return;
        }
        let mut players = Object::new();
        players.add("t", "players");
        let mut list = vec![Value::Object(self.core.me())];
        for (id, r) in self.core.remotes.iter() {
            let mut p = Object::new();
            p.add("uuid", id.as_str());
            p.add("name", r.name.as_str());
            p.add("l", r.level.as_str());
            p.add("x", round2(r.nx));
            p.add("y", round2(r.ny));
            p.add("f", r.facing);
            p.add("w", round2(r.walk));
            p.add("s", round2(r.swing));
            p.add("h", r.held);
            p.add("a", r.armor);
            p.add("d", if r.dead { 1 } else { 0 });
            p.add("fr", round2(r.front));
            list.push(Value::Object(p));
        }
        players.add("p", list);
        if let Some(coop) = self.core.coop.as_mut() {
            coop.send(&players);
        }
        let mut levels: crate::jmap::JMap<String, ()> = crate::jmap::JMap::new();
        for r in self.core.remotes.values() {
            levels.insert(r.level.clone(), ());
        }
        for l in levels.keys() {
            let Some(level) = LevelId::parse(l).filter(|id| id.name() == *l) else { continue };
            let Some(sim) = self.sims.get(&level) else { continue };
            let mut snap = Object::new();
            snap.add("t", "sim");
            snap.add("l", l.as_str());
            let mobs: Vec<Value> = sim
                .mobs
                .iter()
                .map(|mob| {
                    Value::Array(vec![
                        mob.id.into(),
                        mob.kind.into(),
                        round2(mob.x).into(),
                        round2(mob.y).into(),
                        mob.hp.into(),
                        mob.max_hp.into(),
                        mob.facing.into(),
                        mob.phase.into(),
                        mob.mv.into(),
                        round2(mob.move_t).into(),
                        round2(mob.tele).into(),
                        (if mob.on_ground { 1 } else { 0 }).into(),
                        (if mob.hurt > 0.0 { 1 } else { 0 }).into(),
                        round2(mob.vent).into(),
                    ])
                })
                .collect();
            snap.add("m", mobs);
            if let Some(coop) = self.core.coop.as_mut() {
                coop.send(&snap);
            }
        }
    }

    fn welcome(&self) -> Object {
        let c = &self.core;
        let mut m = Object::new();
        m.add("t", "welcome");
        m.add("seed", c.world.seed);
        m.add("ff", c.friendly_fire);
        m.add("cleared", c.world.cleared.iter().map(|&b| Value::from(if b { 1 } else { 0 })).collect::<Vec<_>>());
        m.add("world", edits(&c.world));
        let ds: Vec<Value> = (0..3)
            .map(|i| {
                let mut d = Object::new();
                if let Some(dg) = &c.dungeons[i] {
                    d.add("edits", edits(dg));
                    d.add("boss", dg.boss_defeated);
                }
                Value::Object(d)
            })
            .collect();
        m.add("dungeons", ds);
        m.add("x", round2(c.px));
        m.add("y", round2(c.py));
        m.add("l", c.level.name());
        m
    }

    fn receive_welcome(&mut self, sh: &mut Shared, m: &Object) -> Result<(), String> {
        let c = &mut self.core;
        // read the whole message before touching anything that can't be undone
        let friendly_fire = if m.has("ff") { m.bool("ff")? } else { false };
        let mut w = World::new(m.long("seed")?);
        let cleared = m.array("cleared")?;
        for i in 0..3 {
            w.cleared[i] = int_array(cleared, i)? == 1;
        }
        let world_edits = match m.get("world") {
            Some(v) => Some(v.as_array()?),
            None => None,
        };
        read_edits(&mut w, world_edits)?;
        let own = std::mem::replace(&mut c.world, w);
        if !c.joined {
            c.own_world = Some(own);
            c.own_dungeons = Some(std::mem::take(&mut c.dungeons));
        }
        c.joined = true;
        c.friendly_fire = friendly_fire;
        c.dungeons = [None, None, None];
        let ds = m.array("dungeons")?;
        for i in 0..3 {
            let d = ds.get(i).ok_or("short array")?.as_object()?;
            if d.has("edits") {
                let dg = c.dungeon(i);
                read_edits(dg, Some(d.array("edits")?))?;
                dg.apply_edits();
                dg.boss_defeated = d.bool("boss")?;
            }
        }
        self.sims.clear();
        c.pickups.clear();
        let level = LevelId::parse(m.str("l")?).ok_or("no such level")?;
        c.level = c.ensure(level);
        c.px = m.double("x")? + 1.0;
        c.py = m.double("y")?;
        if c.blocked(c.px, c.py) {
            c.px -= 1.0;
        }
        c.cam_ready = false;
        c.coop_status = "In the party leader's world".into();
        c.say("Joined the party's world");
        sh.play1("level");
        Ok(())
    }

    // ------------------------------------------------------------------ rules and the pause menu

    pub fn can_set_friendly_fire(&self) -> bool {
        self.core.coop.as_ref().map_or(true, |c| c.is_host())
    }

    /// In a party game (hosting with friends in, or joined to one).
    pub fn in_party(&self) -> bool {
        self.core.coop.as_ref().map_or(false, |c| c.alive() && (!c.is_host() || c.peer_count() > 0))
    }

    pub fn set_friendly_fire(&mut self, sh: &mut Shared, on: bool) {
        if !self.can_set_friendly_fire() {
            return;
        }
        let c = &mut self.core;
        c.friendly_fire = on;
        c.say(&format!("Friendly fire {}", if on { "on" } else { "off" }));
        if let Some(coop) = c.coop.as_mut() {
            let mut m = Object::new();
            m.add("t", "rules");
            m.add("ff", on);
            coop.send(&m);
        }
        sh.save_soon();
    }

    /// For tests and the gate: puts an already open link in place (what the connect thread would hand over).
    pub fn attach_coop(&mut self, link: Box<dyn crate::coop::CoopLink>) {
        self.core.coop = Some(link);
    }

    pub fn set_social(&mut self, social: Arc<dyn crate::coop::Social>) {
        self.core.social = social;
    }
}

impl Core {
    fn read_remote(&mut self, id: &str, p: &Object) -> Result<(), String> {
        let social = self.social.clone();
        let sender = self.skins.0.clone();
        let Some(r) = self.remotes.get_mut(&id.to_string()) else { return Ok(()) };
        r.seen_at = java::nano_time();
        r.level = p.str("l")?.to_string();
        r.nx = p.double("x")?;
        r.ny = p.double("y")?;
        if (r.nx - r.x).abs() > 6.0 || (r.ny - r.y).abs() > 6.0 {
            r.x = r.nx;
            r.y = r.ny;
        }
        r.facing = p.int("f")?;
        r.walk = p.double("w")?;
        let swing = p.double("s")?;
        if swing < r.swing {
            r.swing = swing;
        }
        r.held = p.int("h")?;
        r.armor = p.int("a")?;
        r.dead = p.int("d")? == 1;
        r.front = p.double("fr")?;
        if !r.skin_asked && p.has("uuid") {
            r.skin_asked = true;
            let uuid = p.str("uuid")?.to_string();
            let key = id.to_string();
            let _ = std::thread::Builder::new().spawn(move || {
                if let Some((png, slim)) = social.fetch_skin(&uuid) {
                    let _ = sender.send((key, png, slim));
                }
            });
        }
        Ok(())
    }

    fn me(&self) -> Object {
        let mut p = Object::new();
        p.add("uuid", self.social.my_uuid().unwrap_or_else(|| "null".into()));
        p.add("name", self.social.my_name());
        p.add("l", self.level.name());
        p.add("x", round2(self.px));
        p.add("y", round2(self.py));
        p.add("f", self.facing);
        p.add("w", round2(self.walk_phase * self.walk_amount));
        p.add("s", round2(self.swing));
        p.add("h", self.ids[self.selected]);
        p.add("a", self.armor);
        p.add("d", if self.dead_timer > 0.0 { 1 } else { 0 });
        p.add("fr", round2(self.front));
        p
    }

    pub fn remotes(&self) -> impl Iterator<Item = (&String, &Remote)> {
        self.remotes.iter()
    }
}
