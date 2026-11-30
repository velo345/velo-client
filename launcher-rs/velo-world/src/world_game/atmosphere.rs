//! `WorldGame` atmosphere: fireflies, leaves, ash, snow, cave dust and dungeon motes, fog bands, moonlight shafts,
//! the sky tint, and the light map that darkens the world.

use super::{argb_color, Core};
use crate::actors;
use crate::backdrop::mix;
use crate::dungeon::Theme;
use crate::fdlibm::{cos, sin};
use crate::items;
use crate::java::{self, floor_mod};
use crate::level::LevelId;
use crate::shared::Shared;
use crate::sim::Sim;
use crate::world;
use std::rc::Rc;
use velo_canvas::{BlendMode, Color, CycleMethod, GraphicsContext, Image, LinearGradient, RadialGradient, Stop};

const FIREFLY: i32 = 0;
const LEAF: i32 = 1;
const DUST: i32 = 2;
const EMBER: i32 = 3;
const SNOW: i32 = 4;
const CAVE_DUST: i32 = 5;
const RED_MOTE: i32 = 6;
const SPARK: i32 = 7;
const VOID_MOTE: i32 = 8;

#[derive(Debug, Clone, Default)]
pub(super) struct Mote {
    pub kind: i32,
    pub x: f64,
    pub y: f64,
    pub vx: f64,
    pub vy: f64,
    pub life: f64,
    pub max: f64,
    pub phase: f64,
}

impl Core {
    pub(super) fn update_atmosphere(&mut self, sh: &mut Shared, dt: f64) {
        // the sky drifts towards the colour of the biome you're in
        if self.level == LevelId::World {
            let wgt = self.world.biome_weights(self.cam_x);
            let base = sh.backdrop.accent();
            let ash = Color::web("#C8641E");
            let frost = Color::web("#3E7AA6");
            let target = Color::new(
                base.get_red() * wgt[0] + ash.get_red() * wgt[1] + frost.get_red() * wgt[2],
                base.get_green() * wgt[0] + ash.get_green() * wgt[1] + frost.get_green() * wgt[2],
                base.get_blue() * wgt[0] + ash.get_blue() * wgt[1] + frost.get_blue() * wgt[2],
                1.0,
            );
            let tint = match self.sky_tint {
                None => target,
                Some(c) => c.interpolate(target, f64::min(1.0, dt * 1.5)),
            };
            self.sky_tint = Some(tint);
            sh.backdrop.tint(tint);
            sh.backdrop.trees = wgt[0] + wgt[2] * 0.8 + wgt[1] * 0.15;
        }
        let half_w = self.view_w / f64::max(1.0, self.block) / 2.0 + 2.0;
        let half_h = self.view_h / f64::max(1.0, self.block) / 2.0 + 2.0;
        let kinds: &[i32];
        let rate: f64;
        if let LevelId::Dungeon(i) = self.level {
            kinds = match self.dungeon(i).theme {
                Theme::Crypt => &[RED_MOTE, CAVE_DUST, CAVE_DUST],
                Theme::Foundry => &[SPARK, EMBER, CAVE_DUST],
                Theme::Spire => &[VOID_MOTE, VOID_MOTE, CAVE_DUST],
            };
            rate = 14.0;
        } else if self.underground() {
            let depth = (self.cam_y - self.world.surface(self.cam_x.floor() as i32) as f64) as i32;
            kinds = if depth > 50 { &[CAVE_DUST, EMBER] } else { &[CAVE_DUST] };
            rate = 9.0;
        } else {
            let biome = self.world.biome(self.cam_x.floor() as i32);
            kinds = match biome {
                world::ASHLANDS => &[DUST, DUST, DUST, EMBER],
                world::FROST => &[SNOW],
                _ => &[FIREFLY, LEAF, LEAF],
            };
            rate = if biome == world::FROST { 34.0 } else { 14.0 };
        }
        self.mote_clock += dt * rate;
        while self.mote_clock > 1.0 && self.motes.len() < 160 {
            self.mote_clock -= 1.0;
            let r = &mut self.random;
            let mut m = Mote { kind: kinds[r.next_int(kinds.len() as i32) as usize], ..Mote::default() };
            m.x = self.cam_x + (r.next_double() * 2.0 - 1.0) * half_w;
            let falls = m.kind == LEAF || m.kind == SNOW;
            let rises = m.kind == EMBER || m.kind == SPARK || m.kind == VOID_MOTE || m.kind == RED_MOTE;
            m.y = if falls {
                self.cam_y - half_h + r.next_double() * 2.0
            } else if rises {
                self.cam_y + half_h - r.next_double() * 3.0
            } else {
                self.cam_y + (r.next_double() * 2.0 - 1.0) * half_h
            };
            m.phase = r.next_double() * 10.0;
            m.life = match m.kind {
                SPARK => 1.2 + r.next_double(),
                FIREFLY => 5.0 + r.next_double() * 4.0,
                _ => 6.0 + r.next_double() * 6.0,
            };
            m.max = m.life;
            match m.kind {
                LEAF => {
                    m.vy = 1.0 + r.next_double() * 0.8;
                    m.vx = -0.6 - r.next_double();
                }
                SNOW => {
                    m.vy = 1.6 + r.next_double() * 1.2;
                    m.vx = -0.8 - r.next_double() * 0.6;
                }
                DUST => {
                    m.vx = -2.5 - r.next_double() * 2.5;
                    m.vy = (r.next_double() - 0.5) * 0.4;
                }
                EMBER | RED_MOTE | VOID_MOTE => {
                    m.vy = -0.5 - r.next_double() * 0.9;
                    m.vx = (r.next_double() - 0.5) * 0.6;
                }
                SPARK => {
                    m.vy = -3.0 - r.next_double() * 3.0;
                    m.vx = (r.next_double() - 0.5) * 2.0;
                }
                _ => {
                    m.vx = (r.next_double() - 0.5) * 0.3;
                    m.vy = (r.next_double() - 0.5) * 0.3;
                }
            }
            self.motes.push(m);
        }
        let mut motes = std::mem::take(&mut self.motes);
        motes.retain_mut(|m| {
            m.life -= dt;
            m.phase += dt;
            let sway = sin(m.phase * 2.1)
                * if m.kind == LEAF {
                    1.4
                } else if m.kind == SNOW {
                    0.5
                } else if m.kind == FIREFLY {
                    0.8
                } else {
                    0.2
                };
            m.x += (m.vx + sway) * dt;
            m.y += (m.vy + if m.kind == FIREFLY { cos(m.phase * 1.7) * 0.6 } else { 0.0 }) * dt;
            !(m.life <= 0.0
                || (m.x - self.cam_x).abs() > half_w + 6.0
                || (m.y - self.cam_y).abs() > half_h + 6.0
                || (m.kind != FIREFLY && items::solid(self.at(m.x.floor() as i32, m.y.floor() as i32)) && m.kind != SPARK))
        });
        self.motes = motes;
    }

    /// Motes that don't glow are drawn under the darkness, the glowing ones over it.
    pub(super) fn draw_motes(&self, g: &mut GraphicsContext, glowing: bool) {
        if glowing {
            g.set_global_blend_mode(BlendMode::SrcOver); // SCREEN on a JavaFX canvas wrote see-through pixels
        }
        for m in &self.motes {
            let glow = m.kind == FIREFLY || m.kind == EMBER || m.kind == RED_MOTE || m.kind == SPARK || m.kind == VOID_MOTE;
            if glow != glowing {
                continue;
            }
            let a = f64::min(1.0, f64::min(m.life, m.max - m.life) * 1.5);
            let x = self.screen_x(m.x);
            let y = self.screen_y(m.y);
            let px1 = self.scale;
            match m.kind {
                LEAF => {
                    g.set_fill(Color::rgba(174, 46, 54, 0.85 * a));
                    let flip = (m.phase * 3.0).sin() > 0.0;
                    g.fill_rect(x, y, px1 * if flip { 2.0 } else { 1.0 }, px1 * if flip { 1.0 } else { 2.0 });
                    g.set_fill(Color::rgba(120, 26, 32, 0.85 * a));
                    g.fill_rect(x + px1, y + px1, px1, px1);
                }
                SNOW => {
                    g.set_fill(Color::rgba(240, 246, 255, 0.85 * a));
                    g.fill_rect(x, y, px1 * if m.phase % 3.0 < 1.0 { 2.0 } else { 1.0 }, px1);
                }
                DUST => {
                    g.set_fill(Color::rgba(214, 180, 120, 0.4 * a));
                    g.fill_rect(x, y, px1, px1);
                }
                CAVE_DUST => {
                    g.set_fill(Color::rgba(220, 210, 230, 0.16 * a));
                    g.fill_rect(x, y, px1, px1);
                }
                _ => {
                    let c = match m.kind {
                        FIREFLY => Color::rgb(220, 255, 140),
                        EMBER | SPARK => Color::rgb(255, 150, 60),
                        RED_MOTE => Color::rgb(255, 70, 80),
                        _ => Color::rgb(180, 130, 255),
                    };
                    let pulse = if m.kind == FIREFLY { 0.5 + 0.5 * (m.phase * 4.0).sin() } else { 1.0 };
                    let r = self.block * if m.kind == SPARK { 0.25 } else { 0.45 };
                    g.set_fill(RadialGradient::new(
                        x,
                        y,
                        r,
                        false,
                        CycleMethod::NoCycle,
                        &[Stop::new(0.0, c.derive_color(0.0, 1.0, 1.0, 0.45 * a * pulse)), Stop::new(1.0, Color::TRANSPARENT)],
                    ));
                    g.fill_rect(x - r, y - r, r * 2.0, r * 2.0);
                    g.set_fill(c.derive_color(0.0, 0.6, 1.4, a * pulse));
                    g.fill_rect(java::roundf(x), java::roundf(y), px1, px1);
                }
            }
        }
        g.set_global_blend_mode(BlendMode::SrcOver);
    }

    /// A soft, horizontally tileable fog band (white noise in alpha), tinted per colour and cached.
    fn fog(&mut self, c: Color) -> Rc<Image> {
        let key = ((c.get_red() * 255.0) as i32) << 16 | ((c.get_green() * 255.0) as i32) << 8 | (c.get_blue() * 255.0) as i32;
        self.fog_images
            .entry(key)
            .or_insert_with(|| {
                let (w, h) = (256usize, 64usize);
                let mut px = vec![0u32; w * h];
                let rgb = (key & 0xFFFFFF) as u32;
                let pi = std::f64::consts::PI;
                for y in 0..h {
                    let vertical = (pi * y as f64 / (h - 1) as f64).sin();
                    for x in 0..w {
                        let (fx, fy) = (x as f64, y as f64);
                        let a = 0.5
                            + 0.22 * (fx * pi * 2.0 / w as f64 * 2.0 + fy * 0.13).sin()
                            + 0.18 * (fx * pi * 2.0 / w as f64 * 5.0 + fy * 0.31).sin()
                            + 0.1 * (fx * pi * 2.0 / w as f64 * 11.0 - fy * 0.2).sin();
                        let alpha = f64::max(0.0, f64::min(255.0, a * vertical * vertical * 255.0)) as u32;
                        px[y * w + x] = alpha << 24 | rgb;
                    }
                }
                Rc::new(Image::from_argb(w, h, px))
            })
            .clone()
    }

    fn fog_band(&mut self, g: &mut GraphicsContext, c: Color, y: f64, height: f64, scroll: f64, alpha: f64) {
        let img = self.fog(c);
        let tile_w = height * 4.0;
        let offset = -(floor_mod(scroll as i64, f64::max(1.0, tile_w) as i64) as f64);
        g.set_global_alpha(alpha);
        g.set_image_smoothing(true);
        let mut x = offset;
        // (a band without height would never advance)
        while x < self.view_w && tile_w > 0.0 {
            g.draw_image_sized(&img, x, y, tile_w + 1.0, height);
            x += tile_w;
        }
        g.set_image_smoothing(false);
        g.set_global_alpha(1.0);
    }

    pub(super) fn draw_fog(&mut self, sh: &mut Shared, g: &mut GraphicsContext, time: f64, after_dark: bool) {
        let (view_h, block, cam_x) = (self.view_h, self.block, self.cam_x);
        if let LevelId::Dungeon(i) = self.level {
            if after_dark {
                let c = argb_color(self.dungeon(i).theme.glow()).derive_color(0.0, 1.0, 1.8, 1.0);
                self.fog_band(g, c, view_h * 0.62, view_h * 0.42, cam_x * block * 0.6 + time * 10.0, 0.08);
                self.fog_band(g, c, view_h * 0.78, view_h * 0.3, cam_x * block * 0.9 + time * 18.0, 0.07);
            }
            return;
        }
        if self.underground() {
            if after_dark {
                self.fog_band(g, Color::web("#8A7AA0"), view_h * 0.7, view_h * 0.36, cam_x * block * 0.7 + time * 6.0, 0.07);
            }
            return;
        }
        if !after_dark {
            let ground = self.screen_y(self.world.surface(cam_x.floor() as i32) as f64);
            let c = mix(sh.backdrop.background(), self.sky_tint.unwrap_or_else(|| sh.backdrop.accent()), 0.55).derive_color(0.0, 0.8, 1.6, 1.0);
            self.fog_band(g, c, ground - block * 3.2, block * 3.2, cam_x * block * 0.35 + time * 7.0, 0.28);
            self.fog_band(g, c, ground - block * 1.6, block * 2.4, cam_x * block * 0.75 + time * 13.0, 0.2);
        }
    }

    /// Faint moonlight shafts slanting down from the moon.
    pub(super) fn draw_rays(&self, g: &mut GraphicsContext, time: f64) {
        if self.level != LevelId::World || self.underground() {
            return;
        }
        g.set_global_blend_mode(BlendMode::SrcOver);
        let mx = self.view_w * 0.78;
        let h = self.view_h;
        for i in 0..3 {
            let i = i as f64;
            let a = 0.035 + 0.015 * (time * 0.4 + i * 2.0).sin();
            let spread = 60.0 + i * 70.0;
            g.set_fill(LinearGradient::new(
                0.0,
                0.0,
                0.0,
                h,
                false,
                CycleMethod::NoCycle,
                &[Stop::new(0.0, Color::rgba(255, 225, 215, a)), Stop::new(1.0, Color::TRANSPARENT)],
            ));
            g.fill_polygon(
                &[mx - 10.0 - i * 30.0, mx + 10.0 - i * 30.0, mx - spread * 2.2 - i * 90.0, mx - spread * 3.0 - i * 90.0],
                &[h * 0.17, h * 0.17, h, h],
                4,
            );
        }
        g.set_global_blend_mode(BlendMode::SrcOver);
    }

    #[allow(clippy::too_many_arguments)]
    pub(super) fn draw_darkness(&mut self, g: &mut GraphicsContext, sim: Option<&Sim>, x0: i32, x1: i32, y0: i32, y1: i32, time: f64) {
        let lw = x1 - x0 + 1;
        let lh = y1 - y0 + 1;
        if lw <= 0 || lh <= 0 {
            return;
        }
        let light = self.light(sim, x0, y0, x1, y1);
        let dark_tint = match self.level {
            LevelId::Dungeon(i) => items::shade(self.dungeon(i).theme.dark(), 0.55) & 0xFFFFFF,
            LevelId::World => 0x07060F,
        };
        let (lw, lh) = (lw as usize, lh as usize);
        let mut image = match self.shade_image.take() {
            Some(i) if i.pixel_width() == lw && i.pixel_height() == lh => i,
            _ => Image::new(lw, lh),
        };
        let mut pixels = vec![0u32; lw * lh];
        for i in 0..lw {
            for j in 0..lh {
                let a = (f64::min(0.95, f64::max(0.0, (1.0 - light[i][j]) * 0.97)) * 255.0) as u32;
                pixels[j * lw + i] = (a << 24) | dark_tint;
            }
        }
        image.set_pixels(&pixels);
        g.set_image_smoothing(true);
        g.draw_image_sized(&image, self.screen_x(x0 as f64), self.screen_y(y0 as f64), lw as f64 * self.block, lh as f64 * self.block);
        g.set_image_smoothing(false);
        self.shade_image = Some(image);
        g.set_global_blend_mode(BlendMode::SrcOver);
        for x in x0..=x1 {
            for y in y0..=y1 {
                let id = self.at(x, y);
                let mut c = None;
                let mut r = self.block * 1.3;
                let mut cy = self.screen_y(y as f64 + 0.5);
                if id == items::TORCH {
                    c = Some(Color::rgba(255, 160, 80, 0.32));
                    r = self.block * (2.2 + (time * 9.0 + x as f64).sin() * 0.12);
                    cy = self.screen_y(y as f64 + 0.3);
                } else if items::glow(id) > 0.0 {
                    c = Some(argb_color(items::tone(id)).derive_color(0.0, 1.0, 1.0, 0.26));
                } else if id == items::AIR {
                    let decor = self.level_ref(self.level).decor_at(x, y);
                    if decor == 7 {
                        c = Some(Color::rgba(110, 240, 208, 0.22));
                    } else if decor == 8 {
                        c = Some(Color::rgba(180, 140, 255, 0.24));
                    } else if decor == 12 {
                        c = Some(Color::rgba(255, 130, 50, 0.2));
                    }
                    cy = self.screen_y(y as f64 + 0.7);
                }
                let Some(c) = c else { continue };
                let cx = self.screen_x(x as f64 + 0.5);
                g.set_fill(RadialGradient::new(cx, cy, r, false, CycleMethod::NoCycle, &[Stop::new(0.0, c), Stop::new(1.0, Color::TRANSPARENT)]));
                g.fill_rect(cx - r, cy - r, r * 2.0, r * 2.0);
            }
        }
        g.set_global_blend_mode(BlendMode::SrcOver);
    }

    pub(super) fn light(&self, sim: Option<&Sim>, x0: i32, y0: i32, x1: i32, y1: i32) -> Vec<Vec<f64>> {
        let m = 7;
        let w = (x1 - x0 + 1 + m * 2) as usize;
        let h = (y1 - y0 + 1 + m * 2) as usize;
        let mut l = vec![vec![0.0f64; h]; w];
        let level = self.level_ref(self.level);
        let outdoors = level.outdoors();
        let ambient = level.ambient();
        let mut solid = vec![vec![false; h]; w];
        for i in 0..w {
            let x = x0 - m + i as i32;
            let mut first = -1;
            if outdoors {
                for y in 0..level.height() {
                    if !items::clear(level.get(x, y)) {
                        first = y;
                        break;
                    }
                }
            }
            for j in 0..h {
                let y = y0 - m + j as i32;
                let mut value = ambient;
                if outdoors && (y < 0 || first < 0 || y < first) {
                    value = 1.0;
                } else if outdoors {
                    value = f64::max(ambient, 1.0 - (y - first + 1) as f64 * 0.2);
                }
                let id = level.get(x, y);
                solid[i][j] = items::solid(id);
                let mut glow = items::glow(id);
                if id == items::AIR {
                    let decor = level.decor_at(x, y);
                    if decor == 7 || decor == 8 || decor == 12 {
                        glow = 0.55;
                    }
                }
                l[i][j] = f64::max(value, glow);
            }
        }
        add_light(&mut l, self.px, self.py - 1.0, x0 - m, y0 - m, 0.82);
        let name = self.level.name();
        for r in self.remotes.values() {
            if r.level == name {
                add_light(&mut l, r.x, r.y - 1.0, x0 - m, y0 - m, 0.7);
            }
        }
        if let Some(sim) = sim {
            for p in &sim.projectiles {
                if p.kind == actors::FIREBALL || p.kind == actors::ORB || p.kind == actors::PILLAR {
                    add_light(&mut l, p.x, p.y, x0 - m, y0 - m, 0.7);
                }
            }
            for mob in &sim.mobs {
                if mob.boss() || matches!(mob.kind, actors::TRADER | actors::IMP | actors::MAGMA_SLIME | actors::VOID_WISP) {
                    add_light(&mut l, mob.x, mob.y - mob.tall() / 2.0, x0 - m, y0 - m, if mob.boss() { 0.75 } else { 0.55 });
                }
            }
        }
        for _pass in 0..6 {
            for i in 0..w {
                for j in 0..h {
                    let mut best = l[i][j];
                    let drop = if solid[i][j] { 0.22 } else { 0.11 };
                    if i > 0 {
                        best = f64::max(best, l[i - 1][j] - drop);
                    }
                    if i < w - 1 {
                        best = f64::max(best, l[i + 1][j] - drop);
                    }
                    if j > 0 {
                        best = f64::max(best, l[i][j - 1] - drop);
                    }
                    if j < h - 1 {
                        best = f64::max(best, l[i][j + 1] - drop);
                    }
                    l[i][j] = best;
                }
            }
        }
        let m = m as usize;
        (0..(x1 - x0 + 1) as usize).map(|i| (0..(y1 - y0 + 1) as usize).map(|j| f64::max(0.05, l[i + m][j + m])).collect()).collect()
    }
}

fn add_light(l: &mut [Vec<f64>], x: f64, y: f64, ox: i32, oy: i32, value: f64) {
    let i = (x.floor() as i32).wrapping_sub(ox);
    let j = (y.floor() as i32).wrapping_sub(oy);
    if i >= 0 && (i as usize) < l.len() && j >= 0 && (j as usize) < l[0].len() {
        let (i, j) = (i as usize, j as usize);
        l[i][j] = f64::max(l[i][j], value);
    }
}
