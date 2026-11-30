//! Mirrors `Sprites`: monsters, bosses and projectiles drawn live on the screen's pixel grid, so they can squash,
//! flap, glow and telegraph their moves. (The Java file also holds a set of older rectangle-drawn monsters that
//! nothing calls any more; those are not ported.)

use crate::actors::{self, Mob, Proj};
use crate::boss_art;
use crate::java::roundf;
use crate::mob_art;
use velo_canvas::{BlendMode, Color, CycleMethod, GraphicsContext, Image, RadialGradient, Stop};

pub fn glow(g: &mut GraphicsContext, cx: f64, cy: f64, r: f64, color: Color) {
    // plain alpha blending: SCREEN on a JavaFX canvas made the glow see-through (the launcher showed in it)
    g.set_global_blend_mode(BlendMode::SrcOver);
    g.set_fill(RadialGradient::new(cx, cy, r, false, CycleMethod::NoCycle, &[Stop::new(0.0, color), Stop::new(1.0, Color::TRANSPARENT)]));
    g.fill_rect(cx - r, cy - r, r * 2.0, r * 2.0);
    g.set_global_blend_mode(BlendMode::SrcOver);
}

/// Draws a monster with its feet at screen (x, y); `s` = screen pixels per art pixel.
pub fn mob(g: &mut GraphicsContext, m: &Mob, x: f64, y: f64, s: f64, t: f64) {
    let white = m.hurt > 0.0;
    g.save();
    g.translate(roundf(x), roundf(y));
    if m.facing < 0 {
        g.scale(-1.0, 1.0);
    }
    g.set_fill(Color::rgba(0, 0, 0, 0.25));
    g.fill_oval(-m.half_w() * 16.0 * s, -1.5 * s, m.half_w() * 32.0 * s, 3.0 * s);
    match m.kind {
        actors::WARDEN | actors::GOLEM | actors::HERALD => {}
        actors::VOID_CRYSTAL => {
            crystal(g, m, s, white, t);
            g.restore();
            return;
        }
        _ => {
            art(g, m, s, white, t);
            g.restore();
            return;
        }
    }
    match m.kind {
        actors::WARDEN => warden(g, m, s, white, t),
        actors::GOLEM => golem(g, m, s, white, t),
        actors::HERALD => herald(g, m, s, white, t),
        _ => {}
    }
    g.restore();
}

/// The shaded pixel-art monsters (mob_art), picking the animation frame from what the monster is doing.
fn art(g: &mut GraphicsContext, m: &Mob, s: f64, white: bool, t: f64) {
    let frame = match m.kind {
        actors::SLIME | actors::CRYPT_SLIME | actors::MAGMA_SLIME => {
            if !m.on_ground {
                2
            } else if m.timer < 0.3 {
                0
            } else {
                1
            }
        }
        actors::REVENANT | actors::SKELETON | actors::STALKER | actors::BANDIT | actors::BANDIT_ARCHER => {
            if m.vx.abs() > 0.3 {
                1 + ((m.anim * 7.0) as i32) % 2
            } else {
                0
            }
        }
        actors::VILLAGER => (if m.vx.abs() > 0.2 { 1 + ((m.anim * 6.0) as i32) % 2 } else { 0 }) + crate::java::floor_mod_i(m.id, 3) * 10,
        actors::SCUTTLER => {
            if m.vx.abs() > 0.3 {
                ((m.anim * 12.0) as i32) % 2
            } else {
                0
            }
        }
        actors::TRADER => ((m.anim * 2.5) as i32) % 2,
        _ => ((m.anim * 9.0) as i32) % 2,
    };
    match m.kind {
        actors::MAGMA_SLIME | actors::IMP => glow(g, 0.0, -10.0 * s, 18.0 * s, Color::rgba(255, 120, 40, 0.28)),
        actors::FROST_WISP => glow(g, 0.0, -12.0 * s, 16.0 * s, Color::rgba(160, 220, 255, 0.35)),
        actors::VOID_WISP | actors::STALKER => glow(g, 0.0, -14.0 * s, 20.0 * s, Color::rgba(150, 90, 255, 0.32)),
        actors::TRADER => glow(g, 7.0 * s, -14.0 * s, 26.0 * s, Color::rgba(255, 190, 110, 0.35 + 0.05 * (t * 6.0).sin())),
        _ => {}
    }
    let img = mob_art::frame(m.kind, frame, false);
    let w = img.width() * s;
    let h = img.height() * s;
    let lift = match m.kind {
        actors::BAT | actors::FROST_WISP | actors::VOID_WISP | actors::IMP => -roundf((m.anim * 4.0).sin() * 1.5) * s,
        _ => 0.0,
    };
    if m.kind == actors::STALKER && m.tele > 0.0 {
        g.set_global_alpha(0.4);
    }
    g.draw_image_sized(&img, roundf(-w / 2.0), roundf(-h + lift), w, h);
    if white {
        g.set_global_alpha(0.85);
        g.draw_image_sized(&mob_art::frame(m.kind, frame, true), roundf(-w / 2.0), roundf(-h + lift), w, h);
    }
    g.set_global_alpha(1.0);
}

fn crystal(g: &mut GraphicsContext, m: &Mob, s: f64, white: bool, t: f64) {
    glow(g, 0.0, -10.0 * s, 22.0 * s, Color::rgba(160, 110, 255, 0.4 + 0.15 * (t * 5.0 + m.id as f64).sin()));
    let shards = [[0.0, 22.0, 4.0], [-4.0, 14.0, 3.0], [4.0, 16.0, 3.0]];
    for sh in shards {
        let h = sh[1];
        let w = sh[2];
        let mut y = 0;
        while (y as f64) < h {
            let half = w * (1.0 - (y as f64 - h * 0.55).abs() / (h * 0.55));
            let mut x = -(half.ceil() as i32);
            while x <= half.ceil() as i32 {
                let c = if white {
                    Color::WHITE
                } else if x < 0 {
                    Color::web("#EADCFF")
                } else if x == 0 {
                    Color::web("#B48CFF")
                } else {
                    Color::web("#6E3FD0")
                };
                g.set_fill(c);
                g.fill_rect(roundf((sh[0] + x as f64) * s), roundf((-y - 2) as f64 * s), s.ceil(), s.ceil());
                x += 1;
            }
            y += 1;
        }
    }
    g.set_fill(Color::web("#FFFFFF"));
    g.fill_rect(roundf(-1.0 * s), roundf(-16.0 * s), s, 2.0 * s);
}

// ------------------------------------------------------------------ bosses

fn image(g: &mut GraphicsContext, img: &Image, white_img: &Image, x: f64, y: f64, s: f64, white: bool) {
    let w = img.width() * s;
    let h = img.height() * s;
    g.draw_image_sized(img, roundf(x), roundf(y), w, h);
    if white {
        g.set_global_alpha(0.8);
        g.draw_image_sized(white_img, roundf(x), roundf(y), w, h);
        g.set_global_alpha(1.0);
    }
}

fn boss_image(g: &mut GraphicsContext, part: &str, frame: i32, x: f64, y: f64, s: f64, white: bool) {
    image(g, &boss_art::get(part, frame, false), &boss_art::get(part, frame, true), x, y, s, white);
}

fn warden(g: &mut GraphicsContext, m: &Mob, s: f64, white: bool, t: f64) {
    let tele = m.tele > 0.0 || (m.mv == 1 && m.move_t < 0.7);
    let rage = m.phase > 1;
    let walking = m.vx.abs() > 0.4;
    let frame = if tele || (m.mv == 2 && m.move_t < 0.5) {
        3
    } else if walking {
        1 + ((m.anim * 6.0) as i32) % 2
    } else {
        0
    };
    let lean = if m.mv == 1 && m.move_t >= 0.7 { 8.0 } else { 0.0 };
    if rage {
        glow(g, 0.0, -40.0 * s, 56.0 * s, Color::rgba(255, 40, 50, 0.22 + 0.1 * (t * 8.0).sin()));
    }
    g.save();
    g.rotate(lean);
    // the greatsword behind the body when idle, raised for the volley, levelled for the charge
    let arm = if m.mv == 3 {
        200.0 - f64::min(1.0, m.move_t / 0.5) * 60.0
    } else if m.mv == 1 {
        -80.0
    } else {
        160.0 + (t * 2.0).sin() * 6.0
    };
    g.save();
    g.translate(14.0 * s, -44.0 * s);
    g.rotate(arm);
    boss_image(g, "warden_sword", 0, -6.0 * s, -4.0 * s, s, white);
    g.restore();
    let wf = frame + if rage { 10 } else { 0 };
    boss_image(g, "warden", wf, -22.0 * s, -74.0 * s, s, white);
    // glowing visor: brighter while winding up and in the second phase
    let crouch = if frame == 3 { 3.0 } else { 0.0 };
    let eye = if tele || rage { Color::web("#FF3B44") } else { Color::web("#B3232B") };
    g.set_fill(eye);
    g.fill_rect(roundf(-5.0 * s), roundf((-74.0 + 19.0 + crouch) * s), 3.0 * s, s);
    g.fill_rect(roundf(1.0 * s), roundf((-74.0 + 19.0 + crouch) * s), 3.0 * s, s);
    glow(g, 0.0, (-55.0 + crouch) * s, (if tele { 26.0 } else { 16.0 }) * s, eye.derive_color(0.0, 1.0, 1.0, if tele { 0.7 } else { 0.45 }));
    if rage {
        flames(g, s, t, 40.0, 70.0, Color::web("#D7262D"), Color::web("#FFB060"));
        // molten cracks in the armour
        g.set_fill(Color::web("#FF5A3A"));
        let cracks = [[-6, -44], [-5, -43], [-4, -41], [3, -38], [4, -37], [5, -35], [-2, -32], [-1, -31]];
        for c in cracks {
            g.fill_rect(roundf(c[0] as f64 * s), roundf((c[1] as f64 + crouch) * s), s, s);
        }
    }
    g.restore();
}

/// Phase two: flickering flame pixels licking up around the boss.
fn flames(g: &mut GraphicsContext, s: f64, t: f64, width: f64, height: f64, hot: Color, core: Color) {
    for i in 0..18 {
        let seed = i as f64 * 1.7;
        let life = (t * 1.6 + seed) % 1.0;
        let fx = (seed * 3.1).sin() * width / 2.0;
        let fy = -height * (0.15 + 0.85 * ((seed * 0.37) % 1.0)) - life * 18.0;
        let size = f64::max(1.0, roundf((1.0 - life) * 3.0));
        g.set_fill((if life < 0.4 { core } else { hot }).derive_color(0.0, 1.0, 1.0, 1.0 - life));
        g.fill_rect(roundf(fx * s), roundf(fy * s), size * s, size * s);
    }
}

fn golem(g: &mut GraphicsContext, m: &Mob, s: f64, white: bool, t: f64) {
    let tele = m.tele > 0.0;
    let rage = m.phase > 1;
    let core = 0.5 + 0.5 * (t * if rage { 10.0 } else { 4.0 }).sin();
    let arms_up = if m.mv == 5 {
        f64::min(1.0, m.move_t / 0.6)
    } else if m.mv == 6 {
        0.5
    } else {
        0.0
    };
    let walking = m.vx.abs() > 0.3;
    let frame = if walking { 1 + ((m.anim * 4.0) as i32) % 2 } else { 0 };
    glow(g, 0.0, -44.0 * s, (if rage { 70.0 } else { 52.0 }) * s, Color::rgba(255, 110, 40, 0.16 + 0.12 * core));
    arm(g, -1, arms_up, s, white);
    let gf = frame + if rage { 10 } else { 0 };
    boss_image(g, "golem", gf, -28.0 * s, -84.0 * s, s, white);
    // the furnace core behind its grate
    let hot = if m.vent > 0.0 {
        Color::web("#FFFFFF")
    } else if rage {
        Color::web("#FFE6A0")
    } else {
        Color::web("#FF8A2E")
    };
    glow(g, 0.0, -40.0 * s, (16.0 + core * 8.0) * s, hot.derive_color(0.0, 1.0, 1.0, 0.55 + 0.25 * core));
    g.set_fill(hot.derive_color(0.0, 1.0, 1.0, 0.65 + 0.3 * core));
    let mut x = -6;
    while x < 7 {
        g.fill_rect(roundf((x as f64 + 0.5) * s), roundf(-44.0 * s), 2.0 * s, 10.0 * s);
        x += 3;
    }
    // eyes flare white while winding up
    g.set_fill(Color::web(if tele { "#FFFFFF" } else { "#FFE6A0" }));
    g.fill_rect(roundf(-6.0 * s), roundf(-66.0 * s), 4.0 * s, 2.0 * s);
    g.fill_rect(roundf(3.0 * s), roundf(-66.0 * s), 4.0 * s, 2.0 * s);
    if tele {
        glow(g, 0.0, -65.0 * s, 20.0 * s, Color::rgba(255, 230, 160, 0.6));
    }
    arm(g, 1, arms_up, s, white);
    if rage {
        flames(g, s, t, 54.0, 84.0, Color::web("#FF6A2A"), Color::web("#FFE6A0"));
    }
}

/// The Java loop draws the left arm first and the right one after the body; the right is skipped in the first pass.
fn arm(g: &mut GraphicsContext, side: i32, up: f64, s: f64, white: bool) {
    g.save();
    g.translate(side as f64 * 21.0 * s, -56.0 * s);
    g.rotate(side as f64 * (8.0 + up * 155.0));
    boss_image(g, "golem_arm", 0, -9.0 * s, -2.0 * s, s, white);
    g.restore();
}

fn herald(g: &mut GraphicsContext, m: &Mob, s: f64, white: bool, t: f64) {
    let alpha = if m.mv == 7 { (f64::min(1.0, m.move_t / 0.9) * std::f64::consts::PI).cos().abs() } else { 1.0 };
    g.set_global_alpha(f64::max(0.15, alpha));
    let rage = m.phase > 1;
    let bob = roundf((t * 2.4).sin() * 2.0);
    glow(g, 0.0, (-32.0 + bob) * s, (if rage { 70.0 } else { 54.0 }) * s, Color::rgba(140, 80, 255, 0.28));
    let frame = ((t * 4.0) as i32) % 2 + if rage { 10 } else { 0 };
    boss_image(g, "herald", frame, -25.0 * s, (-68.0 + bob) * s, s, white);
    // the eye in the hood
    let tele = m.tele > 0.0;
    let ey = (-68.0 + bob + 12.0) * s;
    g.set_fill(Color::web("#EADCFF"));
    g.fill_rect(roundf(-4.0 * s), roundf(ey), 8.0 * s, 4.0 * s);
    g.set_fill(Color::web(if tele { "#FF3B44" } else { "#6E3FD0" }));
    g.fill_rect(roundf((-1 + m.facing) as f64 * s), roundf(ey + s), 3.0 * s, 2.0 * s);
    glow(g, 0.0, ey + 2.0 * s, (if tele { 24.0 } else { 14.0 }) * s, if tele { Color::rgba(255, 60, 70, 0.6) } else { Color::rgba(200, 160, 255, 0.45) });
    // two floating clawed hands, reaching while it casts
    let reach = if m.mv == 8 || m.mv == 9 { f64::min(1.0, m.move_t / 0.4) } else { 0.0 };
    for side in [-1.0, 1.0] {
        let hx = side * (22.0 + reach * 6.0) + (t * 2.0 + side).sin() * 2.0;
        let hy = -36.0 + bob + (t * 2.2 + side).cos() * 2.0 - reach * 6.0;
        boss_image(g, "herald_hand", 0, (hx - 7.0) * s, hy * s, s, white);
        if reach > 0.0 {
            glow(g, hx * s, (hy + 7.0) * s, 12.0 * s, Color::rgba(180, 130, 255, 0.5 * reach));
        }
    }
    if rage {
        flames(g, s, t, 46.0, 66.0, Color::web("#8A5AE0"), Color::web("#FF6B70"));
    }
    // a crown of shards orbiting behind the head
    let shards = if rage { 7 } else { 5 };
    for i in 0..shards {
        let a = t * (if rage { 2.6 } else { 1.6 }) + i as f64 * std::f64::consts::PI * 2.0 / shards as f64;
        let ox = a.cos() * 18.0;
        let oy = -60.0 + bob + a.sin() * 5.0;
        g.set_fill(Color::web(if i % 2 == 0 { "#B48CFF" } else { "#EADCFF" }));
        g.fill_rect(roundf((ox - 1.0) * s), roundf((oy - 3.0) * s), 2.0 * s, 5.0 * s);
        g.set_fill(Color::web("#5B3BA8"));
        g.fill_rect(roundf(ox * s), roundf((oy - 3.0) * s), s, 5.0 * s);
    }
    g.set_global_alpha(1.0);
}

// ------------------------------------------------------------------ projectiles

pub fn projectile(g: &mut GraphicsContext, p: &Proj, x: f64, y: f64, block: f64, t: f64) {
    let s = block / 16.0;
    match p.kind {
        actors::ARROW | actors::PLAYER_ARROW => {
            let a = p.vy.atan2(p.vx);
            g.save();
            g.translate(x, y);
            g.rotate(a.to_degrees());
            g.set_fill(Color::web("#8A5A3A"));
            g.fill_rect(-6.0 * s, -0.5 * s, 10.0 * s, 1.5 * s);
            g.set_fill(Color::web(if p.kind == actors::PLAYER_ARROW { "#F4EFEE" } else { "#C9C0B8" }));
            g.fill_rect(4.0 * s, -1.5 * s, 3.0 * s, 3.0 * s);
            g.set_fill(Color::web("#E8E0D0"));
            g.fill_rect(-7.0 * s, -1.5 * s, 2.0 * s, 3.0 * s);
            g.restore();
        }
        actors::FIREBALL => {
            glow(g, x, y, 16.0 * s, Color::rgba(255, 130, 50, 0.55));
            g.set_fill(Color::web("#FF6A2A"));
            g.fill_rect(x - 3.0 * s, y - 3.0 * s, 6.0 * s, 6.0 * s);
            g.set_fill(Color::web("#FFE08A"));
            g.fill_rect(x - 1.5 * s, y - 1.5 * s, 3.0 * s, 3.0 * s);
        }
        actors::ORB => {
            glow(g, x, y, 14.0 * s, Color::rgba(160, 100, 255, 0.6));
            g.set_fill(Color::web("#8A5AE0"));
            g.fill_rect(x - 3.0 * s, y - 3.0 * s, 6.0 * s, 6.0 * s);
            g.set_fill(Color::web("#EADCFF"));
            g.fill_rect(x - 1.0 * s, y - 1.0 * s, 2.0 * s, 2.0 * s);
        }
        actors::SHARD => {
            g.save();
            g.translate(x, y);
            g.rotate(t * 720.0);
            g.set_fill(Color::web("#E8DEC8"));
            g.fill_rect(-1.0 * s, -3.0 * s, 2.0 * s, 6.0 * s);
            g.restore();
        }
        actors::WAVE => {
            let h = 14.0 * s;
            glow(g, x, y - h / 2.0, 16.0 * s, Color::rgba(255, 230, 210, 0.35));
            g.set_fill(Color::rgba(232, 222, 200, 0.85));
            for i in 0..4 {
                let hh = h * (0.4 + 0.6 * (t * 20.0 + i as f64).sin().abs());
                g.fill_rect(x - 6.0 * s + i as f64 * 3.0 * s, y - hh, 2.0 * s, hh);
            }
        }
        actors::PILLAR => {
            let grow = f64::min(1.0, p.age / 0.15);
            let h = 3.2 * block * grow;
            glow(g, x, y - h / 2.0, block * 1.4, Color::rgba(255, 120, 40, 0.5));
            g.set_fill(Color::web("#FF6A2A"));
            g.fill_rect(x - block * 0.45, y - h, block * 0.9, h);
            g.set_fill(Color::web("#FFE08A"));
            g.fill_rect(x - block * 0.2, y - h, block * 0.4, h);
        }
        _ => {}
    }
}
