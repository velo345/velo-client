//! The determinism gate's view of the game state, in the exact format of gate/world/GameGate.java.

use super::{Ctx, WorldGame};
use crate::coop::CoopLink;
use crate::shared::Shared;
use crate::gate_fmt::{b, d, fnv, list};
use crate::level::{Level, LevelId};
use std::fmt::Write;

impl WorldGame {
    pub fn gate_place(&mut self, x: f64, y: f64) {
        self.core.px = x;
        self.core.py = y;
        self.core.cam_ready = false;
    }

    /// The co-op gate: a connected link without the network (what `coopTick`'s connect thread hands over).
    pub fn gate_set_link(&mut self, link: Box<dyn CoopLink>) {
        let (tx, rx) = std::sync::mpsc::channel();
        let _ = tx.send((link.is_host(), Ok(link)));
        self.core.connecting = Some(rx);
        self.core.coop_connecting = true;
        self.apply_connection();
    }

    /// The co-op gate: never start a connect thread (its answer arrives at a moment the script can't control).
    pub fn gate_no_connect(&mut self) {
        self.core.coop_connecting = true;
    }

    pub fn gate_boss_hit(&mut self, sh: &mut Shared, damage: i32, times: i32) {
        let level = self.core.level;
        let Some(sim) = self.sims.get_mut(&level) else { return };
        for i in 0..times {
            let Some(boss) = sim.boss else { break };
            sim.hit(&mut Ctx { c: &mut self.core, sh }, boss, damage, if i % 2 == 0 { 1.0 } else { -1.0 }, "local");
        }
    }

    pub fn gate_mob_hit(&mut self, sh: &mut Shared, damage: i32) {
        let level = self.core.level;
        let Some(sim) = self.sims.get_mut(&level) else { return };
        let ids: Vec<i32> = sim.mobs.iter().filter(|m| !m.boss()).map(|m| m.id).collect();
        for id in ids {
            sim.hit(&mut Ctx { c: &mut self.core, sh }, id, damage, 1.0, "local");
        }
    }

    pub fn gate_dump(&self, out: &mut String) {
        let c = &self.core;
        let _ = writeln!(
            out,
            "W seed={} cleared={}{}{} level={} p={},{} v={},{} g={} f={} walk={},{} coyote={} jb={} keys={}{}{}{} air={} step={}",
            c.world.seed,
            b(c.world.cleared[0]),
            b(c.world.cleared[1]),
            b(c.world.cleared[2]),
            c.level.name(),
            d(c.px),
            d(c.py),
            d(c.vx),
            d(c.vy),
            b(c.on_ground),
            c.facing,
            d(c.walk_phase),
            d(c.walk_amount),
            d(c.coyote),
            d(c.jump_buffer),
            b(c.jump_held),
            b(c.left_key),
            b(c.right_key),
            b(c.down_key),
            c.air_jumps,
            d(c.step_timer)
        );
        let _ = writeln!(
            out,
            "H hp={}/{} armor={} inv={} since={} regen={} dead={} swing={} turn={} front={},{} buffs={},{} hazard={} ret={},{}",
            c.health,
            c.max_health,
            c.armor,
            d(c.invulnerable),
            d(c.since_hurt),
            d(c.regen),
            d(c.dead_timer),
            d(c.swing),
            d(c.turn),
            d(c.front),
            d(c.front_target),
            d(c.speed_buff),
            d(c.strength_buff),
            d(c.hazard_timer),
            d(c.return_x),
            d(c.return_y)
        );
        let _ = writeln!(
            out,
            "C cam={},{},{} mouse={},{},{}{} mine={},{},{} cd={},{},{},{} sel={},{} t={} save={} hint={},{} announce={},{} ff={} track={} motes={} rnd={}",
            d(c.cam_x),
            d(c.cam_y),
            b(c.cam_ready),
            d(c.mouse_x),
            d(c.mouse_y),
            b(c.mouse_left),
            b(c.mouse_right),
            c.mine_x,
            c.mine_y,
            d(c.mine_progress),
            d(c.use_cooldown),
            d(c.push_cooldown),
            d(c.crate_clock),
            d(c.attack_cooldown),
            c.selected,
            d(c.selected_shown),
            d(c.t),
            d(c.save_timer),
            b(c.hint_seen),
            d(c.hint_timer),
            c.announcement.as_deref().unwrap_or("-"),
            d(c.announce_timer),
            b(c.friendly_fire),
            c.biome_track,
            d(c.mote_clock),
            c.random.state()
        );
        if c.coop.is_some() || c.joined {
            let remotes = list(c.remotes.iter().map(|(k, r)| {
                format!(
                    "{k}|{}|{}|{},{}|{},{}|{}|{}|{}|{}|{}|{}|{}|{}",
                    r.name,
                    r.level,
                    d(r.x),
                    d(r.y),
                    d(r.nx),
                    d(r.ny),
                    r.facing,
                    d(r.walk),
                    d(r.swing),
                    r.held,
                    r.armor,
                    b(r.dead),
                    d(r.front),
                    d(r.hurt)
                )
            }));
            let _ = writeln!(out, "O {} joined={} ff={} net={} {remotes}", c.coop_status, b(c.joined), b(c.friendly_fire), d(c.net_timer));
        }
        let _ = writeln!(out, "I {}", list((0..super::SLOTS).map(|i| format!("{}x{}", c.ids[i], c.counts[i]))));
        let _ = writeln!(
            out,
            "F {}",
            list(c.floaters.iter().map(|f| format!("{}|{}|{},{},{}", f.text, f.icon, d(f.state[0]), d(f.state[1]), d(f.state[2]))))
        );
        let motes: String = c
            .motes
            .iter()
            .map(|m| format!("{} {} {} {} {} {} {} {};", m.kind, d(m.x), d(m.y), d(m.vx), d(m.vy), d(m.life), d(m.max), d(m.phase)))
            .collect();
        let _ = writeln!(out, "M {} {:x}", c.motes.len(), fnv(&motes));
        let _ = writeln!(
            out,
            "K {}",
            list(c.pickups.iter().map(|p| format!(
                "{} {} {}x{} {},{} {},{} {} {}",
                p.pid,
                p.level,
                p.id,
                p.count,
                d(p.x),
                d(p.y),
                d(p.vx),
                d(p.vy),
                d(p.age),
                d(p.wait)
            )))
        );
        let mut speech: Vec<_> = c.speech.iter().collect();
        speech.sort_by_key(|s| *s.0);
        let _ = writeln!(out, "Q {}", list(speech.iter().map(|(k, v)| format!("{k}:{},{}", d(v[0]), d(v[1])))));
        for l in [LevelId::World, LevelId::Dungeon(0), LevelId::Dungeon(1), LevelId::Dungeon(2)] {
            if let Some(sim) = self.sims.get(&l) {
                sim.dump(out);
            }
            if let Some(liquids) = c.liquids.get(&l) {
                liquids.dump(&l.name(), out);
            }
            let edits = match l {
                LevelId::World => Some(c.world.edits()),
                LevelId::Dungeon(i) => c.dungeons[i].as_ref().map(|x| x.edits()),
            };
            if let Some(edits) = edits {
                let text: String = edits.iter().map(|(k, v)| format!("{k}={v};")).collect();
                let beaten = match l {
                    LevelId::World => false,
                    LevelId::Dungeon(i) => c.dungeons[i].as_ref().map_or(false, |x| x.boss_defeated),
                };
                let _ = writeln!(out, "E {} {} {:x} {}", l.name(), edits.len(), fnv(&text), b(beaten));
            }
        }
    }
}
