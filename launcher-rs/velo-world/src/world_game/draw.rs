//! `WorldGame` drawing: the world, its creatures and people, the player, and the HUD.

use super::actions::LINES;
use super::{argb_color, Core, WorldGame, REACH, SLOTS, TALL};
use crate::actors;
use crate::backdrop::mix;
use crate::dungeon::{Riddle, Theme};
use crate::fdlibm::pow;
use crate::items;
use crate::java::{self, floor_mod};
use crate::level::{Level, LevelId};
use crate::liquids;
use crate::shared::{label, label_c, label_rcb, Shared};
use crate::sim::Sim;
use crate::skin_rig::SkinRig;
use crate::sprites;
use velo_canvas::{ArcType, Color, CycleMethod, Font, GraphicsContext, LinearGradient, Stop};

impl WorldGame {
    pub(super) fn render_game(&mut self, sh: &mut Shared, g: &mut GraphicsContext, w: f64, h: f64, time: f64) {
        let level = self.core.level;
        let sim = self.sims.get(&level);
        let c = &mut self.core;
        c.view_w = w;
        c.view_h = h;
        c.scale = if h > 1000.0 { 3.0 } else { 2.0 };
        c.block = 16.0 * c.scale;
        if !c.cam_ready {
            c.cam_x = c.px + 1.2;
            c.cam_y = c.py - 1.6;
            c.cam_ready = true;
            c.clamp_camera();
        }
        if let LevelId::Dungeon(i) = level {
            c.dungeon_backdrop(g, w, h, i, time);
        } else {
            sh.backdrop.draw(g, w, h, c.cam_x * c.block, (c.cam_y - 40.0) * c.block, time);
        }
        let x0 = (c.world_x(0.0).floor() as i32).wrapping_sub(1);
        let x1 = (c.world_x(w).floor() as i32).wrapping_add(1);
        let y0 = 0.max((c.world_y(0.0).floor() as i32).wrapping_sub(1));
        let y1 = (c.level_height() - 1).min((c.world_y(h).floor() as i32).wrapping_add(1));
        let (block, scale) = (c.block, c.scale);

        for x in x0..=x1 {
            for y in y0..=y1 {
                let sx = c.screen_x(x as f64);
                let sy = c.screen_y(y as f64);
                let id = c.at(x, y);
                let wall = c.level_ref(level).wall_at(x, y);
                if wall != 0 && !items::solid(id) {
                    g.draw_image_sized(&items::wall(wall), sx, sy, block, block);
                    c.edge_shade(g, x, y, sx, sy, id);
                }
                if id == items::AIR {
                    let decor = c.level_ref(level).decor_at(x, y);
                    if decor >= 0 {
                        g.draw_image_sized(&items::decor(decor), sx, sy, block, block);
                    }
                    continue;
                }
                if id == items::GATE {
                    continue;
                }
                let shake = if sim.map_or(false, |s| id == items::CRUMBLE && s.crumbling(x, y)) { (c.random.next_double() - 0.5) * 3.0 } else { 0.0 };
                let bob = if id == items::KEY_FRAG { (time * 3.0 + x as f64).sin() * 3.0 } else { 0.0 };
                if liquids::liquid(id) {
                    // a liquid shows as full as it is (full under more of itself), water a little see-through
                    let full = c.at(x, y - 1) == id;
                    let amount = if full { 1.0 } else { c.liquids.entry(level).or_default().amount_of(id, x, y) } as f64;
                    let hgt = f64::max(2.0, (amount as f32) as f64 * block);
                    if id == items::WATER {
                        g.set_global_alpha(0.78);
                    }
                    let img = items::tile(id, x, y);
                    let src_top = img.height() * (1.0f32 - amount as f32) as f64;
                    g.draw_image_region(&img, 0.0, src_top, img.width(), img.height() - src_top, sx, sy + block - hgt, block, hgt);
                    g.set_global_alpha(1.0);
                    continue;
                }
                g.draw_image_sized(&items::tile(id, x, y), sx + shake, sy + bob, block, block);
                if items::solid(id) {
                    c.edge_shade(g, x, y, sx, sy, id);
                }
                if id == items::RUNE || id == items::RUNE_LIT {
                    c.draw_rune_symbol(g, x, y, sx, sy, id == items::RUNE_LIT);
                } else if (items::GLYPH..=items::GLYPH_LAST).contains(&id) {
                    c.glyph(g, id - items::GLYPH, sx + block / 2.0, sy + block * 0.6, block * 0.4, Color::web("#E8DEC8"));
                } else if id == items::BRAZIER_LIT {
                    for k in 0..5 {
                        let fl = (time * 9.0 + k as f64 * 1.7 + x as f64).sin().abs();
                        g.set_fill(if k % 2 == 0 { Color::web("#FF8A2E") } else { Color::web("#FFE08A") });
                        g.fill_rect(sx + (4 + k * 2) as f64 * scale, sy + (6.0 - 2.0 - fl * 3.0) * scale, scale * 2.0, (2.0 + fl * 3.0) * scale);
                    }
                } else if id == items::PLATE && c.at(x, y - 1) == items::CRATE {
                    g.set_fill(Color::rgba(0, 0, 0, 0.35));
                    g.fill_rect(sx + 2.0 * scale, sy, block - 4.0 * scale, 2.0 * scale);
                }
            }
        }
        if level == LevelId::World {
            c.draw_canopies(g, x0, x1, time);
        }
        c.draw_gates(sh, g, x0, x1, y0, y1, time);
        if let LevelId::Dungeon(i) = level {
            let (riddle, glyphs, tx, ty) = {
                let d = c.dungeon(i);
                (d.riddle, d.glyph_target, d.target_x, d.target_y)
            };
            if riddle == Riddle::Runes {
                c.draw_plaque(g, i);
            } else if riddle == Riddle::Glyphs {
                for (k, glyph) in glyphs.iter().enumerate() {
                    let (x, y) = (c.screen_x(tx as f64 + k as f64 * 1.2), c.screen_y(ty as f64 + 0.5));
                    c.glyph(g, *glyph, x, y, block * 0.4, Color::rgba(201, 185, 182, 0.28));
                }
            }
        }
        if c.mine_progress > 0.0 && c.mine_x != i32::MIN {
            g.draw_image_sized(&items::crack((c.mine_progress * 4.0) as i32), c.screen_x(c.mine_x as f64), c.screen_y(c.mine_y as f64), block, block);
        }
        if sh.playing {
            let mx = c.world_x(c.mouse_x);
            let my = c.world_y(c.mouse_y);
            if crate::fdlibm::hypot(mx - c.px, my - (c.py - 1.2)) < REACH {
                g.set_stroke(Color::rgba(255, 240, 235, 0.35));
                g.set_line_width(1.5);
                g.stroke_rect(c.screen_x(mx.floor()) + 0.75, c.screen_y(my.floor()) + 0.75, block - 1.5, block - 1.5);
            }
        }
        if let Some(sim) = sim {
            for m in &sim.mobs {
                if m.kind == actors::GOLEM && m.mv == 4 && m.move_t < 0.9 {
                    let n = if m.phase > 1 { 5 } else { 3 };
                    for i in 0..n {
                        let ex = m.nx + (i as f64 - (n - 1) as f64 / 2.0) * 2.6;
                        let pulse = 0.4 + 0.6 * (time * 14.0).sin().abs();
                        sprites::glow(g, c.screen_x(ex), c.screen_y(m.y), block * 1.2, Color::rgba(255, 120, 40, 0.5 * pulse));
                    }
                }
                if m.kind == actors::HERALD && sim.crystals_alive() > 0 {
                    let cx = c.screen_x(m.x);
                    let cy = c.screen_y(m.y - m.tall() / 2.0);
                    for other in &sim.mobs {
                        if other.kind == actors::VOID_CRYSTAL {
                            g.set_stroke(Color::rgba(180, 130, 255, 0.35 + 0.2 * (time * 8.0 + other.id as f64).sin()));
                            g.set_line_width(scale * 1.5);
                            g.stroke_line(c.screen_x(other.x), c.screen_y(other.y - 0.7), cx, cy);
                        }
                    }
                    g.set_stroke(Color::rgba(200, 160, 255, 0.5));
                    g.set_line_width(scale);
                    let r = block * 2.2 + (time * 3.0).sin() * 3.0;
                    g.stroke_oval(cx - r, cy - r * 1.2, r * 2.0, r * 2.4);
                    sprites::glow(g, cx, cy, r * 1.2, Color::rgba(140, 90, 255, 0.12));
                }
                sprites::mob(g, m, c.screen_x(m.x), c.screen_y(m.y), scale, time);
                if m.kind == actors::WARDEN && m.mv == 12 {
                    for k in 0..3 {
                        let a = time * 5.0 + k as f64 * 2.1;
                        g.set_fill(Color::web("#FFE08A"));
                        g.fill_rect(c.screen_x(m.x + a.cos() * 0.9), c.screen_y(m.y - m.tall() - 0.3 + a.sin() * 0.2), scale * 2.0, scale * 2.0);
                    }
                }
                if !m.boss() && !m.friendly() && m.hp < m.max_hp {
                    let bw = m.half_w() * 2.0 * block;
                    g.set_fill(Color::rgba(0, 0, 0, 0.5));
                    g.fill_rect(c.screen_x(m.x) - bw / 2.0, c.screen_y(m.y - m.tall()) - 8.0, bw, 3.0);
                    g.set_fill(Color::web("#E0333A"));
                    g.fill_rect(c.screen_x(m.x) - bw / 2.0, c.screen_y(m.y - m.tall()) - 8.0, bw * 0.max(m.hp) as f64 / m.max_hp as f64, 3.0);
                }
            }
            for m in &sim.mobs {
                if let Some(sp) = c.speech.get(&m.id).copied() {
                    let (x, y) = (c.screen_x(m.x), c.screen_y(m.y - m.tall() - 0.6));
                    c.draw_bubble(g, LINES[sp[0] as usize], x, y, f64::min(1.0, sp[1] * 2.0));
                }
            }
        }
        let name = level.name();
        let others: Vec<_> = c.remotes.values().filter(|r| r.level == name && !r.dead).cloned().collect();
        for r in others {
            if r.hurt > 0.0 {
                g.set_global_alpha(0.5);
            }
            let leg = (r.walk * std::f64::consts::PI).sin() * 38.0 * f64::min(1.0, (r.nx - r.x).abs() * 8.0 + 0.2);
            let (x, y) = (c.screen_x(r.x), c.screen_y(r.y));
            let rig = Core::rig_or_default(r.rig.clone());
            c.draw_player_at(g, &rig, x, y, r.facing, leg, r.swing, r.held, r.armor, r.front, 1.0, false);
            g.set_global_alpha(1.0);
            let label_y = c.screen_y(r.y - TALL - 0.5);
            label_c(g, &r.name, x, label_y, 11.0, Color::web(if c.friendly_fire { "#FF8A8F" } else { "#F4EFEE" }), true);
        }
        c.draw_pickups(g, time);
        if c.dead_timer <= 0.0 {
            c.draw_player(sh, g);
        }
        if let Some(sim) = sim {
            for p in &sim.projectiles {
                sprites::projectile(g, p, c.screen_x(p.x), c.screen_y(p.y), block, time);
            }
        }
        c.draw_motes(g, false);
        c.draw_fog(sh, g, time, false);
        c.draw_darkness(g, sim, x0, x1, y0, y1, time);
        c.draw_fog(sh, g, time, true);
        c.draw_motes(g, true);
        c.draw_rays(g, time);
        if !sh.playing {
            return;
        }
        if c.dead_timer > 0.0 {
            g.set_fill(Color::rgba(20, 4, 6, 0.55));
            g.fill_rect(0.0, 0.0, w, h);
            label_c(g, "YOU FELL", w / 2.0, h / 2.0 - 8.0, 26.0, Color::web("#F4EFEE"), true);
            label_c(g, "back on your feet in a moment", w / 2.0, h / 2.0 + 22.0, 12.0, Color::web("#C9B9B6"), true);
        }
        c.draw_hud(g, w, h, sim);
        for f in &c.floaters {
            let age = f.state[2];
            let alpha = f64::max(0.0, f64::min(1.0, (1.4 - age) * 3.0));
            let fx = f.state[0];
            let fy = f.state[1] - age * 26.0;
            if f.icon != 0 {
                g.set_global_alpha(alpha);
                g.draw_image_sized(&items::icon(f.icon), fx - 34.0, fy - 13.0, 16.0, 16.0);
                g.set_global_alpha(1.0);
            }
            label_c(g, &f.text, fx + if f.icon != 0 { 8.0 } else { 0.0 }, fy, 12.0, Color::web_a("#F4EFEE", alpha), true);
        }
    }
}

impl Core {
    fn draw_bubble(&self, g: &mut GraphicsContext, text: &str, x: f64, y: f64, alpha: f64) {
        let font = Font::new("Monocraft", 11.0);
        g.set_font(font.clone());
        let w = f64::min(320.0, font.measure(text)) + 18.0;
        let h = 24.0;
        let tip = x;
        // keep the bubble on screen, the tail on the speaker
        let x = f64::max(w / 2.0 + 6.0, f64::min(self.view_w - w / 2.0 - 6.0, x));
        g.set_global_alpha(alpha);
        g.set_fill(Color::rgba(16, 11, 12, 0.92));
        g.fill_round_rect(x - w / 2.0, y - h, w, h, 8.0, 8.0);
        g.set_stroke(Color::rgba(255, 236, 236, 0.25));
        g.set_line_width(1.0);
        g.stroke_round_rect(x - w / 2.0 + 0.5, y - h + 0.5, w - 1.0, h - 1.0, 8.0, 8.0);
        g.set_fill(Color::rgba(16, 11, 12, 0.92));
        g.fill_polygon(&[tip - 5.0, tip + 5.0, tip], &[y, y, y + 6.0], 3);
        g.set_global_alpha(1.0);
        label_c(g, text, x, y - 8.0, 11.0, Color::web_a("#F4EFEE", alpha), true);
    }

    fn dungeon_backdrop(&mut self, g: &mut GraphicsContext, w: f64, h: f64, index: usize, time: f64) {
        let theme = self.dungeon(index).theme;
        let dark = argb_color(theme.dark());
        let glow = argb_color(theme.glow());
        g.set_fill(LinearGradient::new(
            0.0,
            0.0,
            0.0,
            h,
            false,
            CycleMethod::NoCycle,
            &[Stop::new(0.0, Color::BLACK), Stop::new(0.6, dark), Stop::new(1.0, mix(dark, glow, 0.35))],
        ));
        g.fill_rect(0.0, 0.0, w, h);
        for i in 0..9 {
            let px0 = floor_mod(((i * 211) as f64 - self.cam_x * self.block * 0.25) as i64, (w + 200.0) as i64) as f64 - 100.0;
            let width = 26.0 + ((i % 3) * 14) as f64;
            g.set_fill(mix(dark, glow, 0.12 + (i % 2) as f64 * 0.06));
            g.fill_rect(px0, 0.0, width, h);
            g.set_fill(mix(dark, glow, 0.2));
            g.fill_rect(px0, h * 0.2 + (i * 7) as f64, width, 6.0);
        }
        for i in 0..14 {
            let ox = floor_mod(((i * 97) as f64 - self.cam_x * self.block * 0.1 + time * 6.0) as i64, f64::max(1.0, w) as i64) as f64;
            let oy = ((i * 53) as f64 + time * (8 + i) as f64) % h;
            sprites::glow(g, ox, h - oy, 10.0, glow.derive_color(0.0, 1.0, 1.6, 0.35));
        }
    }

    fn draw_canopies(&self, g: &mut GraphicsContext, x0: i32, x1: i32, time: f64) {
        for x in x0.wrapping_sub(3)..=x1.wrapping_add(3) {
            if !self.world.is_tree(x) {
                continue;
            }
            let top = self.world.tree_top(x);
            if self.world.get(x, top) != items::TRUNK {
                continue;
            }
            let cw = items::CANOPY_W as f64 * self.scale;
            let ch = items::CANOPY_H as f64 * self.scale;
            let sway = java::round((time * 0.9 + x as f64).sin() * 0.6) as f64 * self.scale;
            g.draw_image_sized(
                &items::canopy(self.world.biome(x), java::floor_mod_i(x, 3)),
                self.screen_x(x as f64 + 0.5) - cw / 2.0 + sway,
                self.screen_y(top as f64 + 0.9) - ch,
                cw,
                ch,
            );
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn draw_gates(&mut self, sh: &Shared, g: &mut GraphicsContext, x0: i32, x1: i32, y0: i32, y1: i32, time: f64) {
        for x in x0..=x1 {
            for y in y0..=y1 {
                if self.at(x, y) != items::GATE {
                    continue;
                }
                let cx = self.screen_x(x as f64 + 0.5);
                let cy = self.screen_y(y as f64 - 0.5);
                let tint = match self.level {
                    LevelId::Dungeon(i) => argb_color(self.dungeon(i).theme.glow()).derive_color(0.0, 1.0, 2.2, 1.0),
                    LevelId::World => self.gate_tint(x),
                };
                sprites::glow(g, cx, cy, self.block * 2.6, tint.derive_color(0.0, 1.0, 1.0, 0.45));
                g.save();
                g.translate(cx, cy);
                for ring in 0..3 {
                    let r = ring as f64;
                    g.rotate(time * (40.0 + r * 25.0) * if ring % 2 == 0 { 1.0 } else { -1.0 });
                    g.set_stroke(tint.derive_color(0.0, 1.0, 1.2, 0.8 - r * 0.2));
                    g.set_line_width(self.scale * 2.0);
                    let radius = self.block * (1.1 - r * 0.28);
                    g.stroke_arc(-radius, -radius * 1.3, radius * 2.0, radius * 2.6, r * 40.0, 250.0, ArcType::Open);
                }
                g.restore();
                g.set_fill(Color::rgba(10, 4, 14, 0.85));
                g.fill_oval(cx - self.block * 0.55, cy - self.block * 0.8, self.block * 1.1, self.block * 1.6);
                if crate::fdlibm::hypot(x as f64 + 0.5 - self.px, y as f64 - self.py) < 3.0 && sh.playing {
                    let text = if self.level == LevelId::World { "Right click: enter" } else { "Right click: leave" };
                    label_c(g, text, cx, cy - self.block * 1.7, 11.0, Color::web("#F4EFEE"), true);
                }
            }
        }
    }

    fn gate_tint(&self, x: i32) -> Color {
        for i in 0..3 {
            if self.world.gate_x(i).wrapping_sub(x).wrapping_abs() <= 1 {
                return argb_color(Theme::ALL[i].glow()).derive_color(0.0, 1.0, 2.6, 1.0);
            }
        }
        Color::web("#D7262D")
    }

    fn draw_rune_symbol(&mut self, g: &mut GraphicsContext, x: i32, y: i32, sx: f64, sy: f64, lit: bool) {
        let LevelId::Dungeon(i) = self.level else { return };
        let (puzzle, symbols) = {
            let d = self.dungeon(i);
            (d.puzzle.clone(), d.rune_symbol)
        };
        let mut index = None;
        for (k, p) in puzzle.iter().enumerate() {
            if p[0] == x && p[1] == y {
                index = Some(k);
            }
        }
        let Some(index) = index else { return };
        if lit {
            sprites::glow(g, sx + self.block / 2.0, sy + self.block * 0.6, self.block * 1.2, Color::rgba(255, 150, 60, 0.5));
        }
        self.glyph(
            g,
            symbols[index],
            sx + self.block / 2.0,
            sy + self.block * 0.62,
            self.block * 0.42,
            if lit { Color::web("#FFC27A") } else { Color::web("#9C8C89") },
        );
    }

    /// The four rune glyphs: circle, triangle, square, cross.
    fn glyph(&self, g: &mut GraphicsContext, symbol: i32, cx: f64, cy: f64, size: f64, c: Color) {
        g.set_stroke(c);
        g.set_line_width(f64::max(2.0, self.scale * 1.5));
        let r = size / 2.0;
        match symbol {
            0 => g.stroke_oval(cx - r, cy - r, size, size),
            1 => g.stroke_polygon(&[cx, cx + r, cx - r], &[cy - r, cy + r, cy + r], 3),
            2 => g.stroke_rect(cx - r, cy - r, size, size),
            _ => {
                g.stroke_line(cx - r, cy - r, cx + r, cy + r);
                g.stroke_line(cx + r, cy - r, cx - r, cy + r);
            }
        }
    }

    fn draw_plaque(&mut self, g: &mut GraphicsContext, index: usize) {
        let (px, py) = {
            let d = self.dungeon(index);
            (d.plaque_x, d.plaque_y)
        };
        let sx = self.screen_x(px as f64);
        let sy = self.screen_y(py as f64);
        let h = self.block * 1.6;
        // just four symbols scratched into the wall by the entrance - figuring out what they mean is the riddle
        for i in 0..4 {
            self.glyph(g, i, sx + self.block * (0.7 + i as f64 * 1.2), sy + h / 2.0, self.block * 0.4, Color::rgba(201, 185, 182, 0.28));
        }
    }

    /// Edge light / shadow on blocks next to open space, and soft shadows on the walls under overhangs.
    fn edge_shade(&mut self, g: &mut GraphicsContext, x: i32, y: i32, sx: f64, sy: f64, id: i32) {
        let p = self.scale;
        let block = self.block;
        if items::solid(id) {
            if !items::solid(self.at(x, y - 1)) && id != items::GRASS && id != items::SNOW {
                g.set_fill(Color::rgba(255, 240, 230, 0.12));
                g.fill_rect(sx, sy, block, p);
            }
            if !items::solid(self.at(x, y + 1)) {
                g.set_fill(Color::rgba(0, 0, 0, 0.3));
                g.fill_rect(sx, sy + block - p, block, p);
            }
            if !items::solid(self.at(x - 1, y)) {
                g.set_fill(Color::rgba(255, 240, 230, 0.06));
                g.fill_rect(sx, sy, p, block);
            }
            if !items::solid(self.at(x + 1, y)) {
                g.set_fill(Color::rgba(0, 0, 0, 0.22));
                g.fill_rect(sx + block - p, sy, p, block);
            }
            return;
        }
        if self.level_ref(self.level).wall_at(x, y) == 0 {
            return;
        }
        if items::solid(self.at(x, y - 1)) {
            g.set_fill(self.ao(0));
            g.fill_rect(sx, sy, block, block * 0.55);
        }
        if items::solid(self.at(x - 1, y)) {
            g.set_fill(self.ao(1));
            g.fill_rect(sx, sy, block * 0.4, block);
        }
        if items::solid(self.at(x + 1, y)) {
            g.set_fill(self.ao(2));
            g.fill_rect(sx + block * 0.6, sy, block * 0.4, block);
        }
    }

    fn ao(&mut self, side: i32) -> LinearGradient {
        self.ao_cache
            .entry(side)
            .or_insert_with(|| {
                let (x0, y0, x1, y1, a) = match side {
                    0 => (0.0, 0.0, 0.0, 1.0, 0.55),
                    1 => (0.0, 0.0, 1.0, 0.0, 0.4),
                    _ => (1.0, 0.0, 0.0, 0.0, 0.4),
                };
                LinearGradient::new(
                    x0,
                    y0,
                    x1,
                    y1,
                    true,
                    CycleMethod::NoCycle,
                    &[Stop::new(0.0, Color::rgba(0, 0, 0, a)), Stop::new(1.0, Color::TRANSPARENT)],
                )
            })
            .clone()
    }

    fn draw_pickups(&self, g: &mut GraphicsContext, time: f64) {
        let size = self.block * 0.62;
        let name = self.level.name();
        for p in &self.pickups {
            if p.level != name {
                continue;
            }
            let bob = (time * 3.0 + (p.pid % 7) as f64).sin() * 3.0;
            let cx = self.screen_x(p.x);
            let cy = self.screen_y(p.y) + bob - size / 2.0;
            sprites::glow(g, cx, cy, size, Color::rgba(255, 240, 220, 0.18));
            g.draw_image_sized(&items::icon(p.id), cx - size / 2.0, cy - size / 2.0, size, size);
            if p.count > 1 {
                label_rcb(g, &p.count.to_string(), cx + size / 2.0, cy + size / 2.0, 9.0, Color::web("#F4EFEE"), true, false, true);
            }
        }
    }

    fn draw_player(&self, sh: &Shared, g: &mut GraphicsContext) {
        if self.invulnerable > 0.0 && ((self.invulnerable * 14.0) as i32) % 2 == 0 {
            g.set_global_alpha(0.45);
        }
        let mut leg_swing = (self.walk_phase * std::f64::consts::PI).sin() * 38.0 * self.walk_amount;
        if !self.on_ground {
            leg_swing = if self.vy < 0.0 { 22.0 } else { 12.0 };
        }
        let rig = Core::rig_or_default(sh.rig.clone());
        self.draw_player_at(
            g,
            &rig,
            self.screen_x(self.px),
            self.screen_y(self.py),
            self.facing,
            leg_swing,
            self.swing,
            self.ids[self.selected],
            self.armor,
            self.front,
            self.turn,
            true,
        );
        g.set_global_alpha(1.0);
    }

    #[allow(clippy::too_many_arguments)]
    fn draw_player_at(
        &self, g: &mut GraphicsContext, rig: &SkinRig, x: f64, y: f64, face: i32, leg_swing: f64, swing_t: f64, held: i32, armor_id: i32,
        frontness: f64, turn_amount: f64, local: bool,
    ) {
        let scale = self.scale;
        g.set_fill(Color::rgba(0, 0, 0, 0.28));
        g.fill_oval(x - 6.0 * scale, y - 1.5 * scale, 12.0 * scale, 3.0 * scale);
        let armor_colors = items::armor_colors(armor_id);
        if frontness > 0.5 {
            let squash = f64::min(1.0, (frontness - 0.5) * 2.0);
            rig.draw_front(g, x, y, scale, 0.3 + squash * 0.7);
            if let Some(a) = armor_colors {
                g.set_fill(argb_color(a[1]).derive_color(0.0, 1.0, 1.0, 0.85));
                g.fill_rect(x - 4.0 * scale, y - 24.0 * scale, 8.0 * scale, 12.0 * scale);
                g.set_fill(argb_color(a[0]).derive_color(0.0, 1.0, 1.0, 0.85));
                g.fill_rect(x - 4.0 * scale, y - 33.0 * scale, 8.0 * scale, 3.0 * scale);
            }
            return;
        }
        let squash = f64::min(1.0, (0.5 - frontness) * 2.0) * turn_amount;
        let arm_swing = -leg_swing * 0.8;
        let idle = (self.t * 2.2).sin() * 2.5;
        let mut front_arm = 0.0;
        let bow = items::bow(held) > 0;
        if swing_t < 1.0 {
            let e = 1.0 - pow(1.0 - swing_t, 3.0);
            front_arm = if bow { -90.0 } else { -150.0 + e * 120.0 };
        } else if held != 0 {
            front_arm = if bow { -80.0 } else { -12.0 + arm_swing * 0.3 };
        }
        let mut tilt = 0.0;
        if local {
            let mx = self.world_x(self.mouse_x);
            let my = self.world_y(self.mouse_y);
            tilt = super::clamp(((my - (self.py - 1.6)).atan2((mx - self.px).abs() + 0.5)).to_degrees() * 0.35, -16.0, 14.0);
        }
        let held_image = if held == 0 { None } else { Some(items::icon(held)) };
        rig.draw_side(
            g,
            x,
            y,
            scale,
            face,
            leg_swing,
            arm_swing + idle,
            front_arm,
            tilt,
            squash,
            held_image.as_deref(),
            if bow {
                90.0
            } else if held >= 96 {
                45.0
            } else {
                20.0
            },
        );
        if let Some(a) = armor_colors {
            g.save();
            g.translate(x, y);
            g.scale(face as f64 * f64::max(0.05, squash), 1.0);
            g.set_fill(argb_color(a[1]).derive_color(0.0, 1.0, 1.0, 0.9));
            g.fill_rect(-2.5 * scale, -24.0 * scale, 5.0 * scale, 11.0 * scale);
            g.set_fill(argb_color(a[0]).derive_color(0.0, 1.0, 1.0, 0.9));
            g.fill_rect(-4.5 * scale, -33.0 * scale, 9.0 * scale, 3.0 * scale);
            g.fill_rect(-4.5 * scale, -33.0 * scale, 2.0 * scale, 6.0 * scale);
            g.set_fill(argb_color(a[2]).derive_color(0.0, 1.0, 1.0, 0.9));
            g.fill_rect(-2.5 * scale, -15.0 * scale, 5.0 * scale, 2.0 * scale);
            g.restore();
        }
    }

    fn draw_hud(&mut self, g: &mut GraphicsContext, w: f64, h: f64, sim: Option<&Sim>) {
        for i in 0..self.max_health {
            let x = (18 + (i % 15) * 14) as f64;
            let y = (18 + (i / 15) * 14) as f64;
            g.set_fill(Color::rgba(0, 0, 0, 0.45));
            g.fill_round_rect(x - 1.0, y - 1.0, 12.0, 12.0, 4.0, 4.0);
            g.set_fill(if i < self.health { Color::web("#E0333A") } else { Color::rgba(255, 255, 255, 0.10) });
            g.fill_round_rect(x, y, 10.0, 10.0, 3.0, 3.0);
            if i < self.health {
                g.set_fill(Color::rgba(255, 150, 150, 0.6));
                g.fill_rect(x + 2.0, y + 2.0, 3.0, 2.0);
            }
        }
        let row = (18 + ((self.max_health - 1) / 15 + 1) * 14 + 4) as f64;
        let mut bx0 = 18.0;
        if self.armor != 0 {
            g.draw_image_sized(&items::icon(self.armor), bx0, row, 20.0, 20.0);
            label(g, &items::defense(self.armor).to_string(), bx0 + 22.0, row + 15.0, 11.0, Color::web("#C9C0B8"), false);
            bx0 += 44.0;
        }
        if self.speed_buff > 0.0 {
            g.draw_image_sized(&items::icon(items::SWIFT_ELIXIR), bx0, row, 20.0, 20.0);
            label(g, &format!("{}s", self.speed_buff as i32), bx0 + 22.0, row + 15.0, 10.0, Color::web("#9CE4F0"), false);
            bx0 += 48.0;
        }
        if self.strength_buff > 0.0 {
            g.draw_image_sized(&items::icon(items::STRENGTH_TONIC), bx0, row, 20.0, 20.0);
            label(g, &format!("{}s", self.strength_buff as i32), bx0 + 22.0, row + 15.0, 10.0, Color::web("#FFC27A"), false);
        }
        let mut ty = 24.0;
        if let Some(b) = sim.and_then(|s| s.boss_mob()) {
            if self.level != LevelId::World {
                let bw = f64::min(w - 260.0, 460.0);
                let bxx = (w - bw) / 2.0;
                let name = format!("{}{}", actors::name(b.kind).to_uppercase(), if b.phase > 1 { "  \u{b7}  ENRAGED" } else { "" });
                label_c(g, &name, w / 2.0, ty, 13.0, Color::web(if b.phase > 1 { "#FF6B6F" } else { "#F4EFEE" }), true);
                g.set_fill(Color::rgba(0, 0, 0, 0.55));
                g.fill_round_rect(bxx - 2.0, ty + 8.0, bw + 4.0, 12.0, 6.0, 6.0);
                let frac = 0.max(b.hp) as f64 / b.max_hp as f64;
                g.set_fill(LinearGradient::new(
                    0.0,
                    0.0,
                    1.0,
                    0.0,
                    true,
                    CycleMethod::NoCycle,
                    &[Stop::new(0.0, Color::web("#8A1218")), Stop::new(1.0, Color::web("#FF3B44"))],
                ));
                g.fill_round_rect(bxx, ty + 10.0, bw * frac, 8.0, 4.0, 4.0);
                g.set_fill(Color::rgba(255, 255, 255, 0.5));
                g.fill_rect(bxx + bw / 2.0 - 1.0, ty + 9.0, 2.0, 10.0);
                ty += 34.0;
            }
        }
        let _ = ty;
        let mut ry = 66.0;
        if self.level == LevelId::World {
            for i in 0..3 {
                if self.count(items::MAP_CRYPT + i as i32) == 0 {
                    continue;
                }
                let dx = self.world.gate_x(i) as f64 - self.px;
                let dy = self.world.gate_y(i) as f64 - self.py;
                let arrow = if dx.abs() < 3.0 {
                    "here".to_string()
                } else {
                    format!("{}{}", if dx > 0.0 { "\u{2192} " } else { "\u{2190} " }, dx.abs() as i32)
                };
                let theme = Theme::ALL[i];
                let beaten = self.dungeon(i).boss_defeated;
                let text = format!(
                    "{}  {arrow}  {}{}{}",
                    theme.title(),
                    if dy > 0.0 { "\u{2193} " } else { "\u{2191} " },
                    dy.abs() as i32,
                    if beaten { "  \u{2713}" } else { "" }
                );
                label_rcb(g, &text, w - 16.0, ry, 11.0, argb_color(theme.glow()).derive_color(0.0, 1.0, 3.0, 1.0), true, false, false);
                ry += 17.0;
            }
        }
        if !self.coop_status.is_empty() {
            let n = self.remotes.len() + 1;
            let text = format!(
                "{}{}{}",
                self.coop_status,
                if n > 1 { format!("  \u{b7}  {n} players") } else { String::new() },
                if self.friendly_fire { "  \u{b7}  friendly fire" } else { "" }
            );
            label_rcb(g, &text, w - 16.0, ry, 11.0, Color::web("#9AF5CF"), true, false, false);
        }
        if self.announce_timer > 0.0 {
            if let Some(text) = &self.announcement {
                let a = f64::max(0.0, f64::min(1.0, f64::min(self.announce_timer * 2.0, (3.2 - self.announce_timer) * 4.0)));
                label_c(g, text, w / 2.0, h * 0.3, 22.0, Color::web_a("#F4EFEE", a), true);
            }
        }
        let slot = 40.0;
        let gap = 4.0;
        let total = slot * 9.0 + gap * 8.0;
        let hx = java::roundf((w - total) / 2.0);
        let hy = h - slot - 14.0;
        g.set_fill(Color::rgba(10, 7, 8, 0.72));
        g.fill_round_rect(hx - 6.0, hy - 6.0, total + 12.0, slot + 12.0, 14.0, 14.0);
        for i in 0..9 {
            let x = hx + i as f64 * (slot + gap);
            let sel = i == self.selected;
            g.set_fill(if sel { Color::rgba(215, 38, 45, 0.28) } else { Color::rgba(255, 255, 255, 0.05) });
            g.fill_round_rect(x, hy, slot, slot, 8.0, 8.0);
            if sel {
                g.set_stroke(Color::web("#E0333A"));
                g.set_line_width(2.0);
                g.stroke_round_rect(x + 1.0, hy + 1.0, slot - 2.0, slot - 2.0, 8.0, 8.0);
            }
            if self.counts[i] > 0 {
                g.draw_image_sized(&items::icon(self.ids[i]), x + 4.0, hy + 4.0, 32.0, 32.0);
                if self.counts[i] > 1 {
                    label_rcb(g, &self.counts[i].to_string(), x + slot - 4.0, hy + slot - 4.0, 11.0, Color::web("#F4EFEE"), true, false, true);
                }
            }
            label(g, &(i + 1).to_string(), x + 4.0, hy + 11.0, 9.0, Color::rgba(255, 240, 240, 0.35), false);
        }
        let selected = self.selected.min(SLOTS - 1);
        if self.selected_shown > 0.0 && self.counts[selected] > 0 {
            let a = f64::min(1.0, self.selected_shown * 2.0);
            label_c(g, items::name(self.ids[selected]), w / 2.0, hy - 30.0, 13.0, Color::web_a("#F4EFEE", a), true);
            let text = items::text(self.ids[selected]);
            if !text.is_empty() {
                label_c(g, text, w / 2.0, hy - 14.0, 10.0, Color::web_a("#C9B9B6", a), true);
            }
        }
        if !self.hint_seen && self.hint_timer < 14.0 {
            let a = f64::min(1.0, f64::min(self.hint_timer * 2.0, 14.0 - self.hint_timer));
            label_c(
                g,
                "A/D move \u{b7} Space jump \u{b7} S drop down \u{b7} Left click mine & fight \u{b7} Right click use / place \u{b7} E inventory \u{b7} Esc menu",
                w / 2.0,
                hy - 50.0,
                11.0,
                Color::rgba(244, 239, 238, 0.85 * a),
                true,
            );
        }
    }
}
