//! `WorldGame`: the mouse (mine, fight, use, place), dropped items, chests, gates, loot, the inventory and trading.

use super::{Core, Ctx, Floater, Pickup, WorldGame, HALF_W, REACH, SLOTS, TALL};
use crate::actors::{self, Proj};
use crate::dungeon::Theme;
use crate::fdlibm::{hypot, pow};
use crate::gson::{Object, Value};
use crate::items::{self, Recipe, Station};
use crate::java::{self, floor_mod, signum, SplittableRandom};
use crate::level::{Level, LevelId};
use crate::liquids;
use crate::shared::{Request, Shared, TravelTo};
use crate::world;
use velo_canvas::Color;

/// What the map trader sells. `cost`: id, count pairs; `locked`: why it isn't for sale yet.
#[derive(Debug, Clone, PartialEq)]
pub struct Trade {
    pub result: i32,
    pub count: i32,
    pub cost: Vec<i32>,
    pub locked: Option<&'static str>,
}

pub const LINES: [&str; 12] = [
    "They say a hooded trader wanders the caves, selling maps.",
    "Bandits camp out in the Ashlands. Keep your blade close.",
    "The deeper you dig, the stranger the ore gets.",
    "Something old sleeps beneath the crypt. Don't wake it.",
    "Grandpa swears the moon used to set. Nobody believes him.",
    "Touch a thornstalk once. You won't do it twice.",
    "Forge iron at an anvil - a workbench won't do.",
    "Bring me gel and I'll brew you something that heals.",
    "The frost wisps aren't mean. Just... cold.",
    "Heard the Furnace Golem's heart still burns after it falls.",
    "Lock your door at night. Well. If we had nights.",
    "Hearts of crystal - eat one, live a little longer. True story.",
];

/// What a monster leaves behind.
pub fn drops(kind: i32) -> Vec<[i32; 2]> {
    let mut r = SplittableRandom::unseeded();
    let mut out = Vec::new();
    match kind {
        actors::SLIME | actors::CRYPT_SLIME => out.push([items::GEL, 1 + r.next_int(2)]),
        actors::MAGMA_SLIME => {
            out.push([items::GEL, 2]);
            if r.next_double() < 0.3 {
                out.push([items::COAL, 2]);
            }
        }
        actors::BAT => {
            if r.next_double() < 0.5 {
                out.push([items::SINEW, 1]);
            }
        }
        actors::SCUTTLER => {
            out.push([items::SINEW, 1]);
            if r.next_double() < 0.1 {
                out.push([items::RUBY, 1]);
            }
        }
        actors::FROST_WISP => out.push([items::ARROW, 3]),
        actors::REVENANT => out.push([items::IRON, 1 + r.next_int(2)]),
        actors::SKELETON => out.push([items::ARROW, 2 + r.next_int(3)]),
        actors::IMP => {
            out.push([items::COAL, 2]);
            if r.next_double() < 0.15 {
                out.push([items::STRENGTH_TONIC, 1]);
            }
        }
        actors::STALKER => {
            if r.next_double() < 0.3 {
                out.push([items::AETHERITE, 1]);
            }
            if r.next_double() < 0.2 {
                out.push([items::HEAL_POTION, 1]);
            }
        }
        actors::BANDIT => {
            out.push([items::IRON, 1 + r.next_int(2)]);
            if r.next_double() < 0.25 {
                out.push([items::HEAL_POTION, 1]);
            }
        }
        actors::BANDIT_ARCHER => out.push([items::ARROW, 4 + r.next_int(5)]),
        actors::VOID_WISP => {
            if r.next_double() < 0.3 {
                out.push([items::HEAL_POTION, 1]);
            }
        }
        _ => {}
    }
    out
}

fn boss_loot(index: usize) -> Vec<[i32; 2]> {
    match index {
        0 => vec![[items::WARDEN_SIGIL, 2], [items::BONE_BOW, 1], [items::HEART_CRYSTAL, 2], [items::HEAL_POTION, 3]],
        1 => vec![[items::GOLEM_CORE, 2], [items::MAGMA_MAUL, 1], [items::HEART_CRYSTAL, 2], [items::STRENGTH_TONIC, 2]],
        _ => vec![[items::HERALD_EYE, 2], [items::VOID_EDGE, 1], [items::HEART_CRYSTAL, 3], [items::FEATHER, 1]],
    }
}

impl WorldGame {
    pub(super) fn handle_mouse(&mut self, sh: &mut Shared, dt: f64) {
        let c = &mut self.core;
        let mx = c.world_x(c.mouse_x);
        let my = c.world_y(c.mouse_y);
        let tx = mx.floor() as i32;
        let ty = my.floor() as i32;
        let reach = hypot(mx - c.px, my - (c.py - 1.2));
        if (c.mouse_left || c.mouse_right) && (mx - c.px).abs() > 0.2 {
            c.facing_to(if mx > c.px { 1 } else { -1 });
        }
        let held = c.ids[c.selected];
        if c.mouse_left {
            c.front_target = 0.0;
            if items::bow(held) > 0 {
                self.shoot(sh, mx, my);
                return;
            }
            let c = &mut self.core;
            if c.swing >= 1.0 {
                c.swing = 0.0;
                let pitch = 0.9 + c.random.next_double() * 0.2;
                sh.play("swing", 0.5, pitch);
            }
            let target = self.mob_at(sh, mx, my);
            let c = &mut self.core;
            if let Some((id, half_w)) = target {
                if reach < REACH + half_w && c.attack_cooldown <= 0.0 {
                    self.attack(sh, id);
                    return;
                }
            }
            let c = &mut self.core;
            if c.friendly_fire && c.coop.is_some() && c.attack_cooldown <= 0.0 && reach < REACH {
                if let Some(victim) = c.remote_at(mx, my) {
                    c.pvp_hit(sh, &victim);
                    return;
                }
            }
            if reach > REACH {
                c.mine_progress = 0.0;
                return;
            }
            let id = c.at(tx, ty);
            if id == items::RUNE || id == items::RUNE_LIT {
                if c.attack_cooldown <= 0.0 {
                    c.attack_cooldown = 0.4;
                    c.strike_rune(sh, tx, ty);
                }
                return;
            }
            if (items::GLYPH..=items::GLYPH_LAST).contains(&id) {
                if c.attack_cooldown <= 0.0 {
                    c.attack_cooldown = 0.35;
                    c.swing = 0.0;
                    c.set_tile(c.level, tx, ty, items::GLYPH + (id - items::GLYPH + 1) % 4);
                    sh.play("rune", 0.7, 0.8 + (id - items::GLYPH) as f64 * 0.1);
                }
                return;
            }
            let hardness = items::hardness(id);
            if id == items::AIR || hardness < 0.0 || items::needs_tier(id) > items::pick_tier(held) {
                c.mine_progress = 0.0;
                if id != items::AIR && hardness >= 0.0 && c.swing == 0.0 {
                    c.floater("Needs a better pickaxe", 0);
                }
                return;
            }
            if tx != c.mine_x || ty != c.mine_y {
                c.mine_x = tx;
                c.mine_y = ty;
                c.mine_progress = 0.0;
            }
            let speed = if items::needs_tier(id) > 0 {
                0.5 + items::pick_tier(held) as f64 * 0.7
            } else {
                1.0 + items::pick_tier(held) as f64 * 0.25
            };
            let before = c.mine_progress;
            c.mine_progress += dt * speed / hardness;
            if (before * 4.0) as i32 != (c.mine_progress * 4.0) as i32 {
                let pitch = 0.8 + c.random.next_double() * 0.4;
                sh.play("dig", 0.7, pitch);
            }
            if c.mine_progress >= 1.0 {
                c.break_block(sh, tx, ty, id);
            }
        } else {
            c.mine_progress = 0.0;
        }
        let c = &mut self.core;
        if c.mouse_right && c.use_cooldown <= 0.0 {
            c.use_cooldown = 0.22;
            self.right_click(sh, tx, ty, mx, my, reach);
        }
    }

    fn right_click(&mut self, sh: &mut Shared, tx: i32, ty: i32, mx: f64, my: f64, reach: f64) {
        let level = self.core.level;
        self.ensure_sim(sh, level);
        let found = self.sims[&level].mobs.iter().position(|m| {
            m.friendly() && (m.x - mx).abs() < 1.0 && my > m.y - m.tall() - 0.3 && my < m.y + 0.3 && (m.x - self.core.px).abs() < 4.0
        });
        if let Some(i) = found {
            let c = &mut self.core;
            c.mouse_right = false;
            let m = &mut self.sims.get_mut(&level).expect("sim").mobs[i];
            if m.kind == actors::TRADER {
                c.shop = c.trades();
                c.shop_title = "MAP TRADER".into();
                c.shop_quote = "\"Maps to the old places, friend. They don't come cheap.\"".into();
            } else if java::floor_mod_i(m.id, 3) == 0 {
                c.shop = c.village_trades();
                c.shop_title = "VILLAGE MERCHANT".into();
                c.shop_quote = format!("\"{}\"", LINES[floor_mod((m.id as i64).wrapping_mul(7), LINES.len() as i64) as usize]);
            } else {
                c.speak(sh, m);
                return;
            }
            sh.play1("trade");
            c.release_all();
            sh.requests.push(Request::OpenTrade);
            return;
        }
        let c = &mut self.core;
        let id = if reach < REACH { c.at(tx, ty) } else { items::AIR };
        match id {
            items::BENCH | items::ANVIL => {
                // right-click a workbench / anvil: open crafting right there
                c.mouse_right = false;
                sh.play1("open");
                c.release_all();
                // (`openCrafting` opens the window, which plays its own "open")
                sh.play1("open");
                sh.requests.push(Request::OpenCrafting);
                return;
            }
            items::GATE => {
                c.mouse_right = false;
                c.use_gate(sh, tx, ty);
                return;
            }
            items::CHEST => {
                c.open_chest(sh, tx, ty);
                return;
            }
            items::BRAZIER => {
                if c.ids[c.selected] == items::TORCH && c.counts[c.selected] > 0 {
                    c.take(c.selected, 1);
                    c.set_tile(c.level, tx, ty, items::BRAZIER_LIT);
                    sh.play1("fire");
                    let (sx, sy) = (c.screen_x(tx as f64 + 0.5), c.screen_y(ty as f64 + 0.3));
                    sh.burst(sx, sy, Color::web("#FF8A2E"), 14, -80.0);
                }
                return;
            }
            items::LEVER => {
                c.set_tile(c.level, tx, ty, items::LEVER_ON);
                sh.play1("lever");
                sh.shake(2.0);
                return;
            }
            _ => {}
        }
        let held = c.ids[c.selected];
        if c.counts[c.selected] <= 0 {
            return;
        }
        match held {
            items::HEAL_POTION => {
                if c.health < c.max_health {
                    c.health = c.max_health.min(c.health + 8);
                    c.take(c.selected, 1);
                    sh.play1("potion");
                    let (sx, sy) = (c.screen_x(c.px), c.screen_y(c.py - 1.0));
                    sh.burst(sx, sy, Color::web("#FF6B70"), 14, -60.0);
                }
                return;
            }
            items::SWIFT_ELIXIR => {
                c.speed_buff = 60.0;
                c.take(c.selected, 1);
                sh.play1("potion");
                return;
            }
            items::STRENGTH_TONIC => {
                c.strength_buff = 60.0;
                c.take(c.selected, 1);
                sh.play1("potion");
                return;
            }
            items::HEART_CRYSTAL => {
                if c.max_health < 30 {
                    c.max_health += 2;
                    c.health = c.max_health.min(c.health + 2);
                    c.take(c.selected, 1);
                    sh.play1("level");
                    let text = format!("Max health {}", c.max_health);
                    c.floater(&text, 0);
                }
                return;
            }
            _ => {}
        }
        if items::defense(held) > 0 {
            let old = c.armor;
            c.armor = held;
            c.take(c.selected, 1);
            if old != 0 {
                c.give(sh, old, 1);
            }
            sh.play1("equip");
            let text = format!("Wearing {}", items::name(held));
            c.floater(&text, 0);
            return;
        }
        if items::is_block(held)
            && reach < REACH
            && (c.at(tx, ty) == items::AIR || liquids::liquid(c.at(tx, ty)))
            && c.can_place(tx, ty, held)
        {
            c.set_tile(c.level, tx, ty, held);
            c.take(c.selected, 1);
            c.swing = 0.0;
            c.front_target = 0.0;
            c.use_cooldown = 0.12;
            let pitch = 0.9 + c.random.next_double() * 0.2;
            sh.play("place", 0.8, pitch);
        }
    }

    fn shoot(&mut self, sh: &mut Shared, mx: f64, my: f64) {
        let c = &mut self.core;
        if c.attack_cooldown > 0.0 {
            return;
        }
        let bow = c.ids[c.selected];
        if c.count(items::ARROW) <= 0 {
            if c.swing >= 1.0 {
                c.floater("No arrows", 0);
                c.swing = 0.0;
            }
            return;
        }
        c.attack_cooldown = if bow == items::VOID_BOW { 0.3 } else { 0.45 };
        c.consume(items::ARROW, 1);
        let sx = c.px;
        let sy = c.py - 1.35;
        let dx = mx - sx;
        let dy = my - sy;
        let len = f64::max(0.1, hypot(dx, dy));
        let speed = 22.0;
        let damage = java::round(items::bow(bow) as f64 * if c.strength_buff > 0.0 { 1.5 } else { 1.0 }) as i32;
        c.swing = 0.0;
        sh.play1("bow");
        if c.authoritative() {
            let level = c.level;
            let p = Proj::new(actors::PLAYER_ARROW, sx, sy, dx / len * speed, dy / len * speed, damage, false);
            self.ensure_sim(sh, level);
            let sim = self.sims.get_mut(&level).expect("sim");
            sim.fire(&mut Ctx { c: &mut self.core, sh }, p);
        } else {
            let mut m = Object::new();
            m.add("t", "shoot");
            m.add("l", c.level.name());
            let a: Vec<Value> = [sx, sy, dx / len * speed, dy / len * speed, damage as f64].iter().map(|&v| Value::from(super::round2(v))).collect();
            m.add("p", a);
            if let Some(coop) = c.coop.as_mut() {
                coop.send(&m);
            }
        }
    }

    fn mob_at(&mut self, sh: &mut Shared, x: f64, y: f64) -> Option<(i32, f64)> {
        let level = self.core.level;
        self.ensure_sim(sh, level);
        self.sims[&level]
            .mobs
            .iter()
            .find(|m| !m.friendly() && (m.x - x).abs() < m.half_w() + 0.35 && y > m.y - m.tall() - 0.35 && y < m.y + 0.35)
            .map(|m| (m.id, m.half_w()))
    }

    fn attack(&mut self, sh: &mut Shared, mob_id: i32) {
        let level = self.core.level;
        let Some(index) = self.sim(sh, level).find(mob_id) else { return };
        let (mx, my, tall) = {
            let m = &self.sims[&level].mobs[index];
            (m.x, m.y, m.tall())
        };
        let c = &mut self.core;
        c.attack_cooldown = if c.ids[c.selected] == items::MAGMA_MAUL { 0.5 } else { 0.3 };
        c.swing = 0.0;
        let damage = java::round(items::damage(c.ids[c.selected]) as f64 * if c.strength_buff > 0.0 { 1.5 } else { 1.0 }) as i32;
        let dir = signum(mx - c.px);
        sh.shake(2.5);
        let (sx, sy) = (c.screen_x(mx), c.screen_y(my - tall));
        c.floater_at(&format!("-{damage}"), 0, sx, sy);
        if c.authoritative() {
            let sim = self.sims.get_mut(&level).expect("sim");
            sim.hit(&mut Ctx { c: &mut self.core, sh }, mob_id, damage, dir, "local");
        } else {
            self.sims.get_mut(&level).expect("sim").mobs[index].hurt = 0.18;
            sh.play1("hit");
            let mut msg = Object::new();
            msg.add("t", "hit");
            msg.add("l", level.name());
            msg.add("id", mob_id);
            msg.add("dmg", damage);
            msg.add("dir", dir);
            if let Some(coop) = self.core.coop.as_mut() {
                coop.send(&msg);
            }
        }
    }
}

impl Core {
    pub(super) fn speak(&mut self, sh: &mut Shared, m: &mut actors::Mob) {
        let line = floor_mod((m.id as i64 * 31).wrapping_add((self.t / 6.0) as i64), LINES.len() as i64);
        self.speech.insert(m.id, [line as f64, 4.5]);
        let pitch = 0.9 + self.random.next_double() * 0.3;
        sh.play("talk", 0.8, pitch);
        m.facing = if self.px > m.x { 1 } else { -1 };
    }

    fn remote_at(&self, x: f64, y: f64) -> Option<String> {
        let level = self.level.name();
        self.remotes
            .iter()
            .find(|(_, r)| r.level == level && !r.dead && (r.x - x).abs() < 0.7 && y > r.y - TALL - 0.3 && y < r.y + 0.3)
            .map(|(id, _)| id.clone())
    }

    fn pvp_hit(&mut self, sh: &mut Shared, victim: &str) {
        self.attack_cooldown = 0.35;
        self.swing = 0.0;
        let damage = java::round(items::damage(self.ids[self.selected]) as f64 * if self.strength_buff > 0.0 { 1.5 } else { 1.0 }) as i32;
        let Some(r) = self.remotes.get_mut(&victim.to_string()) else { return };
        r.hurt = 0.2;
        let (rx, ry) = (r.x, r.y);
        sh.play1("hit");
        sh.shake(2.5);
        let (sx, sy) = (self.screen_x(rx), self.screen_y(ry - TALL));
        self.floater_at(&format!("-{damage}"), 0, sx, sy);
        let mut m = Object::new();
        m.add("t", "pvp");
        m.add("to", victim);
        m.add("dmg", damage);
        m.add("x", super::round2(self.px));
        if let Some(coop) = self.coop.as_mut() {
            if coop.is_host() {
                coop.send_to(victim, &m);
            } else {
                coop.send(&m);
            }
        }
    }

    fn can_place(&mut self, x: i32, y: i32, id: i32) -> bool {
        if self.level != LevelId::World {
            return id == items::TORCH || id == items::PLATFORM;
        }
        if items::solid(id)
            && self.px + HALF_W > x as f64
            && self.px - HALF_W < x as f64 + 1.0
            && self.py > y as f64
            && self.py - TALL < y as f64 + 1.0
        {
            return false;
        }
        let wall = self.world.wall_at(x, y) != 0;
        wall || self.at(x - 1, y) != items::AIR || self.at(x + 1, y) != items::AIR || self.at(x, y + 1) != items::AIR || self.at(x, y - 1) != items::AIR
    }

    fn strike_rune(&mut self, sh: &mut Shared, x: i32, y: i32) {
        let LevelId::Dungeon(i) = self.level else { return };
        if self.at(x, y) == items::RUNE_LIT {
            return;
        }
        let (puzzle, symbols) = {
            let d = self.dungeon(i);
            (d.puzzle.clone(), d.rune_symbol)
        };
        let mut lit = 0;
        let mut index: i32 = -1;
        for (i, p) in puzzle.iter().enumerate() {
            if self.at(p[0], p[1]) == items::RUNE_LIT {
                lit += 1;
            }
            if p[0] == x && p[1] == y {
                index = i as i32;
            }
        }
        self.swing = 0.0;
        if index >= 0 && symbols[index as usize] == lit {
            self.set_tile(self.level, x, y, items::RUNE_LIT);
            sh.play("rune", 1.0, 1.0 + lit as f64 * 0.12);
            let (sx, sy) = (self.screen_x(x as f64 + 0.5), self.screen_y(y as f64 + 0.5));
            sh.burst(sx, sy, Color::web("#FF8A2E"), 12, 0.0);
        } else {
            for p in &puzzle {
                self.set_tile(self.level, p[0], p[1], items::RUNE);
            }
            sh.play1("rune_wrong");
            sh.shake(5.0);
        }
    }

    fn break_block(&mut self, sh: &mut Shared, x: i32, y: i32, id: i32) {
        let had_crown = id == items::TRUNK
            && self.level == LevelId::World
            && self.world.is_tree(x)
            && self.world.get(x, self.world.tree_top(x)) == items::TRUNK;
        self.set_tile(self.level, x, y, items::AIR);
        self.mine_progress = 0.0;
        let pitch = 0.9 + self.random.next_double() * 0.2;
        sh.play("break", 0.8, pitch);
        let color = super::argb_color(items::tone(id));
        for _ in 0..10 {
            let rx = self.random.next_double();
            let sx = self.screen_x(x as f64 + rx);
            let ry = self.random.next_double();
            let sy = self.screen_y(y as f64 + ry);
            let vx = (self.random.next_double() - 0.5) * 160.0;
            let vy = -self.random.next_double() * 160.0;
            let size = 3 + self.random.next_int(3);
            sh.particle(sx, sy, vx, vy, color, size as f64, 600.0, 0.7);
        }
        let drop = items::drop(id, &mut self.random);
        if drop > 0 {
            self.give(sh, drop, 1);
        }
        if id == items::THORN {
            // a thornstalk (cactus) loses everything above the broken block
            let mut above = 0;
            let mut up = y - 1;
            while up > y - 12 && self.at(x, up) == items::THORN {
                self.set_tile(self.level, x, up, items::AIR);
                above += 1;
                for _ in 0..4 {
                    let rx = self.random.next_double();
                    let sx = self.screen_x(x as f64 + rx);
                    let ry = self.random.next_double();
                    let sy = self.screen_y(up as f64 + ry);
                    let vx = (self.random.next_double() - 0.5) * 120.0;
                    let vy = -self.random.next_double() * 120.0;
                    sh.particle(sx, sy, vx, vy, color, 3.0, 500.0, 0.6);
                }
                up -= 1;
            }
            for _ in 0..above {
                let more = items::drop(id, &mut self.random);
                if more > 0 {
                    self.give(sh, more, 1);
                }
            }
        }
        if id == items::TRUNK && self.level == LevelId::World {
            let mut logs = 0;
            let mut up = y - 1;
            while up > y - 10 && self.world.get(x, up) == items::TRUNK {
                self.set_tile(LevelId::World, x, up, items::AIR);
                logs += 1;
                up -= 1;
            }
            if logs > 0 {
                self.give(sh, items::LOG, logs);
            }
        }
        if had_crown && self.world.get(x, self.world.tree_top(x)) != items::TRUNK {
            let top = self.world.tree_top(x);
            let biome = self.world.biome(x);
            let leaf = if biome == world::FROST {
                Color::web("#86AFC4")
            } else if biome == world::ASHLANDS {
                Color::web("#8E7444")
            } else {
                Color::web("#AE2E36")
            };
            for _ in 0..40 {
                let r1 = self.random.next_double();
                let sx = self.screen_x(x as f64 + 0.5 + (r1 - 0.5) * 5.0);
                let r2 = self.random.next_double();
                let sy = self.screen_y((top - 1) as f64 - r2 * 3.5);
                let vx = (self.random.next_double() - 0.5) * 120.0;
                let vy = -self.random.next_double() * 60.0;
                let size = 3 + self.random.next_int(3);
                let life = 0.9 + self.random.next_double() * 0.6;
                sh.particle(sx, sy, vx, vy, leaf, size as f64, 260.0, life);
            }
            if self.random.next_double() < 0.6 {
                let n = 1 + self.random.next_int(2);
                self.give(sh, items::STICK, n);
            }
        }
    }

    // ------------------------------------------------------------------ dropped items

    pub fn drop_selected(&mut self, sh: &mut Shared, whole_stack: bool) {
        if self.counts[self.selected] <= 0 || self.dead_timer > 0.0 {
            return;
        }
        let id = self.ids[self.selected];
        let n = if whole_stack { self.counts[self.selected] } else { 1 };
        self.take(self.selected, n);
        self.throw_item(sh, id, n);
    }

    pub fn drop_stack(&mut self, sh: &mut Shared, id: i32, n: i32) {
        if n > 0 {
            self.throw_item(sh, id, n);
        }
    }

    fn throw_item(&mut self, sh: &mut Shared, id: i32, n: i32) {
        let level = self.level.name();
        self.spawn_pickup(&level, self.px + self.facing as f64 * 0.4, self.py - 1.3, self.facing as f64 * 6.0 + self.vx * 0.5, -4.0, id, n, 1.2, true);
        sh.play("swing", 0.6, 1.3);
        self.swing = 0.0;
    }

    #[allow(clippy::too_many_arguments)]
    pub(super) fn spawn_pickup(&mut self, level: &str, x: f64, y: f64, vx: f64, vy: f64, id: i32, n: i32, wait: f64, broadcast: bool) {
        let p = Pickup { pid: self.random.next_long(), level: level.to_string(), id, count: n, x, y, vx, vy, age: 0.0, wait };
        let joined = self.joined;
        if broadcast {
            if let Some(coop) = self.coop.as_mut() {
                if coop.is_host() || joined {
                    coop.send(&pickup_message(&p));
                }
            }
        }
        self.pickups.push(p);
    }

    pub(super) fn update_pickups(&mut self, sh: &mut Shared, dt: f64) {
        let mut i = 0;
        while i < self.pickups.len() {
            let mut p = self.pickups[i].clone();
            p.age += dt;
            p.wait -= dt;
            if p.age > 300.0 {
                self.pickups.remove(i);
                continue;
            }
            let l = self.ensure(LevelId::parse(&p.level).unwrap_or(LevelId::World));
            let here = l == self.level;
            let dx = self.px - p.x;
            let dy = (self.py - 0.8) - p.y;
            let d = hypot(dx, dy);
            if here && self.dead_timer <= 0.0 && p.wait <= 0.0 && d < 3.2 {
                // drift into your pocket
                p.vx += dx / f64::max(0.2, d) * 40.0 * dt;
                p.vy += dy / f64::max(0.2, d) * 40.0 * dt;
            } else {
                p.vy = f64::min(16.0, p.vy + 30.0 * dt);
                p.vx *= pow(0.05, dt);
            }
            let nx = p.x + p.vx * dt;
            let ny = p.y + p.vy * dt;
            if items::solid(self.get(l, nx.floor() as i32, p.y.floor() as i32)) {
                p.vx = 0.0;
            } else {
                p.x = nx;
            }
            if items::solid(self.get(l, p.x.floor() as i32, (ny + 0.25).floor() as i32)) {
                p.y = (ny + 0.25).floor() - 0.25;
                p.vy = 0.0;
                p.vx *= 0.8;
            } else {
                p.y = ny;
            }
            if here && self.dead_timer <= 0.0 && p.wait <= 0.0 && d < 0.9 && self.room(p.id, p.count) {
                self.pickups.remove(i);
                self.give(sh, p.id, p.count);
                let joined = self.joined;
                if let Some(coop) = self.coop.as_mut() {
                    if coop.is_host() || joined {
                        let mut m = Object::new();
                        m.add("t", "took");
                        m.add("pid", p.pid);
                        coop.send(&m);
                    }
                }
                continue;
            }
            self.pickups[i] = p;
            i += 1;
        }
    }

    fn room(&self, id: i32, n: i32) -> bool {
        let mut space: i32 = 0;
        for i in 0..SLOTS {
            if self.counts[i] == 0 {
                space = space.wrapping_add(items::max_stack(id));
            } else if self.ids[i] == id {
                space = space.wrapping_add(items::max_stack(id).wrapping_sub(self.counts[i]));
            }
        }
        space >= n
    }

    // ------------------------------------------------------------------ chests, gates, loot

    fn open_chest(&mut self, sh: &mut Shared, x: i32, y: i32) {
        if self.level == LevelId::World {
            self.set_tile(self.level, x, y, items::CHEST_OPEN);
            sh.play1("chest");
            let (sx, sy) = (self.screen_x(x as f64 + 0.5), self.screen_y(y as f64 + 0.3));
            sh.burst(sx, sy, Color::web("#FFE08A"), 20, 200.0);
            let mut r = SplittableRandom::new(self.world.seed.wrapping_mul(13).wrapping_add(x as i64 * 131).wrapping_add(y as i64 * 17));
            let st = self.world.structure_at(x);
            let outpost = st.map_or(false, |s| s.kind == world::OUTPOST);
            let n = 2 + r.next_int(if outpost { 6 } else { 3 });
            self.give(sh, items::IRON, n);
            let n = 6 + r.next_int(12);
            self.give(sh, items::ARROW, n);
            if r.next_double() < if outpost { 0.6 } else { 0.3 } {
                self.give(sh, items::HEAL_POTION, 1);
            }
            if outpost && r.next_double() < 0.45 {
                let n = 1 + r.next_int(2);
                self.give(sh, items::RUBY, n);
            }
            if outpost && r.next_double() < 0.15 {
                self.give(sh, items::HEART_CRYSTAL, 1);
            }
            if !outpost && r.next_double() < 0.5 {
                self.give(sh, items::TORCH, 6);
            }
            return;
        }
        let LevelId::Dungeon(index) = self.level else { return };
        self.set_tile(self.level, x, y, items::CHEST_OPEN);
        sh.play1("chest");
        let (sx, sy) = (self.screen_x(x as f64 + 0.5), self.screen_y(y as f64 + 0.3));
        sh.burst(sx, sy, Color::web("#FFE08A"), 20, 200.0);
        let mut r = SplittableRandom::new(
            self.world.seed.wrapping_mul(7).wrapping_add(x as i64 * 131).wrapping_add(y as i64 * 17).wrapping_add(index as i64),
        );
        let theme = self.dungeon(index).theme;
        let mut loot: Vec<[i32; 2]> = Vec::new();
        match theme {
            Theme::Crypt => {
                loot.push([items::HEAL_POTION, 1 + r.next_int(2)]);
                loot.push([items::ARROW, 10 + r.next_int(12)]);
                loot.push([items::IRON, 3 + r.next_int(4)]);
                if r.next_double() < 0.35 {
                    loot.push([items::CRYPT_BLADE, 1]);
                }
                if r.next_double() < 0.25 {
                    loot.push([items::HEART_CRYSTAL, 1]);
                }
            }
            Theme::Foundry => {
                loot.push([items::STRENGTH_TONIC, 1]);
                loot.push([items::RUBY, 2 + r.next_int(3)]);
                loot.push([items::HEAL_POTION, 1 + r.next_int(2)]);
                if r.next_double() < 0.3 {
                    loot.push([items::HEART_CRYSTAL, 1]);
                }
            }
            Theme::Spire => {
                loot.push([items::SWIFT_ELIXIR, 1 + r.next_int(2)]);
                loot.push([items::HEAL_POTION, 2]);
                loot.push([items::BLOODSTONE, 2 + r.next_int(3)]);
                if r.next_double() < 0.2 {
                    loot.push([items::FEATHER, 1]);
                }
                if r.next_double() < 0.35 {
                    loot.push([items::HEART_CRYSTAL, 1]);
                }
            }
        }
        for l in loot {
            self.give(sh, l[0], l[1]);
        }
    }

    fn use_gate(&mut self, sh: &mut Shared, x: i32, y: i32) {
        if self.level == LevelId::World {
            for i in 0..3 {
                if (self.world.gate_x(i).wrapping_sub(x)).wrapping_abs() <= 1 && (self.world.gate_y(i).wrapping_sub(y)).wrapping_abs() <= 1 {
                    let title = self.dungeon(i).theme.title().to_uppercase();
                    self.return_x = self.px;
                    self.return_y = self.py;
                    sh.play1("gate");
                    self.release_all();
                    sh.travel(title, TravelTo::Dungeon(i));
                    return;
                }
            }
            return;
        }
        let LevelId::Dungeon(index) = self.level else { return };
        sh.play1("gate");
        self.release_all();
        sh.travel("VELO WORLD".into(), TravelTo::BackToWorld(index));
    }

    /// The `mid` step of a gate transition: the move itself.
    pub fn arrive(&mut self, to: TravelTo) {
        match to {
            TravelTo::Dungeon(i) => {
                let title = self.dungeon(i).theme.title();
                self.level = LevelId::Dungeon(i);
                self.respawn();
                self.cam_ready = false;
                self.say(title);
            }
            TravelTo::BackToWorld(index) => {
                self.level = LevelId::World;
                self.px = self.return_x;
                self.py = self.return_y;
                if (self.return_x == 0.0 && self.return_y == 0.0) || self.blocked(self.px, self.py) {
                    self.px = self.world.gate_x(index) as f64 + 2.5;
                    self.py = (self.world.gate_y(index) + 1) as f64 - 1e-3;
                }
                self.cam_ready = false;
            }
        }
    }

    pub(super) fn boss_defeated_here(&mut self, sh: &mut Shared, index: usize, bx: f64, by: f64) {
        let level = self.level;
        let d = self.dungeon(index);
        let first = !d.boss_defeated || level == LevelId::Dungeon(index);
        d.boss_defeated = true;
        let boss = d.theme.boss();
        self.world.set_cleared(index, true);
        if level == LevelId::Dungeon(index) && first {
            sh.play1("victory");
            sh.shake(18.0);
            for _ in 0..4 {
                let r1 = self.random.next_double();
                let sx = self.screen_x(bx + (r1 - 0.5) * 3.0);
                let r2 = self.random.next_double();
                let sy = self.screen_y(by - r2 * 3.0);
                sh.burst(sx, sy, Color::web("#FFE08A"), 24, 200.0);
            }
            for l in boss_loot(index) {
                self.give(sh, l[0], l[1]);
            }
            self.say(&format!("{boss} defeated!"));
            let unlock = match index {
                0 => "Bloodstone",
                1 => "Emberite",
                _ => "Aetherite",
            };
            self.floater(&format!("{unlock} ore now grows deep underground"), 0);
        }
        sh.save_soon();
    }

    // ------------------------------------------------------------------ inventory

    pub fn give(&mut self, sh: &mut Shared, id: i32, n: i32) {
        let mut left = n;
        let max = items::max_stack(id);
        let mut i = 0;
        while i < SLOTS && left > 0 {
            if self.ids[i] == id && self.counts[i] < max {
                let add = left.min(max.wrapping_sub(self.counts[i]));
                self.counts[i] = self.counts[i].wrapping_add(add);
                left -= add;
            }
            i += 1;
        }
        let mut i = 0;
        while i < SLOTS && left > 0 {
            if self.counts[i] == 0 {
                self.ids[i] = id;
                let add = left.min(max);
                self.counts[i] = add;
                left -= add;
            }
            i += 1;
        }
        if left < n {
            let text = format!("+{} {}", n.wrapping_sub(left), items::name(id));
            self.floater(&text, id);
            sh.play("pickup", 0.7, 1.0);
        }
        if left > 0 {
            self.floater("Inventory full", 0);
        }
        self.inventory_dirty = true;
    }

    pub fn take(&mut self, slot: usize, n: i32) {
        self.counts[slot] = self.counts[slot].wrapping_sub(n);
        if self.counts[slot] <= 0 {
            self.counts[slot] = 0;
            self.ids[slot] = 0;
        }
        self.inventory_dirty = true;
    }

    pub fn count(&self, id: i32) -> i32 {
        (0..SLOTS).filter(|&i| self.ids[i] == id).fold(0i32, |a, i| a.wrapping_add(self.counts[i]))
    }

    pub fn consume(&mut self, id: i32, n: i32) {
        let mut left = n;
        let mut i = SLOTS;
        while i > 0 && left > 0 {
            i -= 1;
            if self.ids[i] == id {
                let used = left.min(self.counts[i]);
                self.counts[i] -= used;
                left -= used;
                if self.counts[i] == 0 {
                    self.ids[i] = 0;
                }
            }
        }
        self.inventory_dirty = true;
    }

    pub fn near(&self, block: i32) -> bool {
        for dx in -4..=4 {
            for dy in -4..=3 {
                if self.at((self.px.floor() as i32).wrapping_add(dx), (self.py.floor() as i32).wrapping_add(dy - 1)) == block {
                    return true;
                }
            }
        }
        false
    }

    pub fn station_ready(&self, station: Station) -> bool {
        match station {
            Station::Hand => true,
            Station::Bench => self.near(items::BENCH) || self.near(items::ANVIL),
            Station::Anvil => self.near(items::ANVIL),
        }
    }

    pub fn can_craft(&self, recipe: &Recipe) -> bool {
        self.station_ready(recipe.station) && recipe.needs.iter().all(|n| self.count(n.id) >= n.count)
    }

    pub fn craft(&mut self, sh: &mut Shared, recipe: &Recipe) -> bool {
        if !self.can_craft(recipe) {
            return false;
        }
        for need in &recipe.needs {
            self.consume(need.id, need.count);
        }
        self.give(sh, recipe.result.id, recipe.result.count);
        sh.play1("craft");
        true
    }

    pub fn village_trades(&self) -> Vec<Trade> {
        let t = |result, count, cost: [i32; 2]| Trade { result, count, cost: cost.to_vec(), locked: None };
        vec![
            t(items::TORCH, 10, [items::COAL, 2]),
            t(items::ARROW, 20, [items::IRON, 2]),
            t(items::HEAL_POTION, 1, [items::GEL, 4]),
            t(items::IRON, 3, [items::LOG, 12]),
            t(items::RUBY, 1, [items::IRON, 6]),
            t(items::HEART_CRYSTAL, 1, [items::RUBY, 8]),
        ]
    }

    pub fn trades(&self) -> Vec<Trade> {
        let t = |result, count, cost: &[i32], locked| Trade { result, count, cost: cost.to_vec(), locked };
        let cleared = self.world.cleared;
        vec![
            t(items::MAP_CRYPT, 1, &[items::IRON, 5, items::COAL, 4], None),
            t(items::MAP_FOUNDRY, 1, &[items::RUBY, 6], if cleared[0] { None } else { Some("After the Crypt Warden") }),
            t(items::MAP_SPIRE, 1, &[items::BLOODSTONE, 6], if cleared[1] { None } else { Some("After the Furnace Golem") }),
            t(items::HEAL_POTION, 2, &[items::IRON, 2], None),
            t(items::SWIFT_ELIXIR, 1, &[items::RUBY, 2], None),
            t(items::ARROW, 20, &[items::COAL, 3], None),
        ]
    }

    pub fn can_buy(&self, trade: &Trade) -> bool {
        trade.locked.is_none() && trade.cost.chunks_exact(2).all(|c| self.count(c[0]) >= c[1])
    }

    pub fn buy(&mut self, sh: &mut Shared, trade: &Trade) -> bool {
        if !self.can_buy(trade) {
            return false;
        }
        for cost in trade.cost.chunks_exact(2) {
            self.consume(cost[0], cost[1]);
        }
        self.give(sh, trade.result, trade.count);
        sh.play1("trade");
        true
    }

    pub fn select(&mut self, sh: &mut Shared, slot: i32) {
        self.selected = java::floor_mod_i(slot, 9) as usize;
        self.selected_shown = 2.2;
        sh.play("click", 0.5, 1.2);
    }

    pub(super) fn floater(&mut self, text: &str, icon: i32) {
        let (x, y) = (self.screen_x(self.px), self.screen_y(self.py - TALL - 0.3));
        self.floater_at(text, icon, x, y);
    }

    pub(super) fn floater_at(&mut self, text: &str, icon: i32, x: f64, y: f64) {
        if self.floaters.iter().any(|f| f.text == text && f.state[2] < 0.5) {
            return;
        }
        let y = y - (self.floaters.len() % 3 * 14) as f64;
        self.floaters.push(Floater { text: text.to_string(), icon, state: [x, y, 0.0] });
    }
}

pub(super) fn pickup_message(p: &Pickup) -> Object {
    let mut m = Object::new();
    m.add("t", "drop");
    m.add("pid", p.pid);
    m.add("l", p.level.as_str());
    m.add("id", p.id);
    m.add("n", p.count);
    m.add("x", super::round2(p.x));
    m.add("y", super::round2(p.y));
    m.add("vx", super::round2(p.vx));
    m.add("vy", super::round2(p.vy));
    m
}
