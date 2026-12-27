//! Port of the mod's `cosmetics/wings/WingRigs` (shared with the Java launcher): arms that move one by one, glows,
//! particles, gears and the shine. Float / double arithmetic follows the Java expression by expression, checked
//! number for number by `gate/ui/wingrigs.sh`.

use std::f64::consts::PI;

/// A gear on the +x half (mirrored on the other one).
#[derive(Clone, Copy, Debug)]
pub struct Gear {
    pub x: f32,
    pub y: f32,
    pub z: f32,
    pub radius: f32,
    pub teeth: i32,
    pub ratio: f32,
}

/// A pair's gears and where in its texture their faces, edges and hubs take their colour from.
#[derive(Clone, Debug)]
pub struct Rig {
    pub gears: [Gear; 2],
    pub face_uv: [f32; 2],
    pub edge_uv: [f32; 2],
    pub hub_uv: [f32; 2],
}

/// A gear's geometry in body space: `{x, y, z, nx, ny, nz}` per vertex.
pub struct GearMesh {
    pub geometry: Vec<f32>,
    pub uv: Vec<f32>,
    pub triangles: Vec<i32>,
}

pub const TINT_WHITE: i32 = 361;
pub const TINT_RAINBOW: i32 = 362;

/// `Math.round(float)`
pub(crate) fn round(v: f32) -> i32 {
    (v as f64 + 0.5).floor() as i32
}

/// `Math.round(double)`
fn round_long(v: f64) -> i64 {
    (v + 0.5).floor() as i64
}

fn sin_f(x: f64) -> f32 {
    x.sin() as f32
}

fn cos_f(x: f64) -> f32 {
    x.cos() as f32
}

/// Whether pair `id` takes a colour.
pub fn recolorable(id: &str) -> bool {
    id == "neon" || id == "soulfire"
}

/// The colour a pair with grey art has when the wearer kept its own, else -1 (`WingRigs.ownTint`).
pub fn own_tint(id: &str) -> i32 {
    if id == "soulfire" {
        0x2C_7CFF
    } else {
        -1
    }
}

/// `tint(id, code, seconds)`
pub fn tint_of(id: &str, code: i32, seconds: f32) -> i32 {
    let t = tint(code, seconds);
    if t < 0 {
        own_tint(id)
    } else {
        t
    }
}

/// The RGB a colour code stands for at `seconds`, or -1 for the pair's own.
pub fn tint(code: i32, seconds: f32) -> i32 {
    if code <= 0 {
        return -1;
    }
    if code == TINT_WHITE {
        return 0xFFFFFF;
    }
    let hue = if code == TINT_RAINBOW { (seconds * 45.0) % 360.0 } else { (code - 1) as f32 };
    // A neon tube: strongly coloured, a touch of white in its core.
    let s = 0.85f32;
    let h = hue / 60.0;
    let i = (h as f64).floor() as i32 % 6;
    let f = h - (h as f64).floor() as f32;
    let p = 1.0 - s;
    let q = 1.0 - s * f;
    let u = 1.0 - s * (1.0 - f);
    let rgb = match i {
        0 => [1.0, u, p],
        1 => [q, 1.0, p],
        2 => [p, 1.0, u],
        3 => [p, q, 1.0],
        4 => [u, p, 1.0],
        _ => [1.0, p, q],
    };
    round(rgb[0] * 255.0) << 16 | round(rgb[1] * 255.0) << 8 | round(rgb[2] * 255.0)
}

/// `glow` drawn in `rgb` instead of its first colour.
pub fn tinted(glow: &Glow, rgb: i32) -> Glow {
    Glow { color_a: rgb, ..*glow }
}

/// A polished pair: the colour of its glints.
#[derive(Clone, Copy, Debug)]
pub struct Shine {
    pub color: i32,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Motion {
    Writhe,
    Flicker,
    Flutter,
    Fan,
    Float,
    Flex,
    Wave,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Pattern {
    Flame,
    Pulse,
    Chase,
    Sheen,
    Ember,
    Swirl,
    Blink,
    Circuit,
    Frost,
    Halo,
}

/// A glow over the parts of the texture with this colour.
#[derive(Clone, Copy, Debug)]
pub struct Glow {
    pub pattern: Pattern,
    pub hue: f32,
    pub hue_width: f32,
    pub min_sat: f32,
    pub max_sat: f32,
    pub min_val: f32,
    pub max_val: f32,
    pub color_a: i32,
    pub color_b: i32,
    pub strength: f32,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Kind {
    Ember,
    Flame,
    Snow,
    Feather,
    Spark,
    Glitter,
}

/// Particles of one kind, tinted `color`, `count` per half at a time.
#[derive(Clone, Copy, Debug)]
pub struct Particles {
    pub kind: Kind,
    pub color: i32,
    pub count: i32,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Source {
    Any,
    Glow,
    Tips,
}

/// Everything a pair does on top of its wingbeat.
#[derive(Clone, Debug)]
pub struct Effect {
    pub motion: Motion,
    pub billow: f32,
    pub glow: Option<Glow>,
    pub source: Source,
    pub particles: Vec<Particles>,
}

#[allow(clippy::too_many_arguments)]
fn glow(pattern: Pattern, hue_degrees: f32, hue_width_degrees: f32, min_sat: f32, min_val: f32, a: i32, b: i32, strength: f32) -> Glow {
    Glow {
        pattern,
        hue: if hue_degrees < 0.0 { -1.0 } else { hue_degrees / 360.0 },
        hue_width: hue_width_degrees / 360.0,
        min_sat,
        max_sat: 1.0,
        min_val,
        max_val: 1.0,
        color_a: a,
        color_b: b,
        strength,
    }
}

/// A glow keyed on brightness only (the record's own constructor in Java).
#[allow(clippy::too_many_arguments)]
fn raw_glow(pattern: Pattern, min_sat: f32, max_sat: f32, min_val: f32, max_val: f32, a: i32, b: i32, strength: f32) -> Glow {
    Glow { pattern, hue: -1.0, hue_width: 0.0, min_sat, max_sat, min_val, max_val, color_a: a, color_b: b, strength }
}

fn p(kind: Kind, color: i32, count: i32) -> Particles {
    Particles { kind, color, count }
}

fn fx(motion: Motion, billow: f32, glow: Option<Glow>, source: Source, particles: &[Particles]) -> Option<Effect> {
    Some(Effect { motion, billow, glow, source, particles: particles.to_vec() })
}

fn neon(color: i32) -> Option<Effect> {
    fx(Motion::Fan, 0.0, Some(glow(Pattern::Chase, -1.0, 0.0, 0.0, 0.15, color, 0xFFFFFF, 0.95)), Source::Tips, &[p(Kind::Spark, color, 6)])
}

/// What pair `id` does, or `None`. Tentacle-style pairs writhe whatever this says.
pub fn effect(id: &str) -> Option<Effect> {
    use Kind as K;
    use Motion as M;
    use Pattern as P;
    use Source as S;
    match id {
        "phoenix" => fx(M::Flicker, 0.0, Some(glow(P::Flame, 28.0, 34.0, 0.5, 0.45, 0xFFD848, 0xFF3A0A, 0.85)), S::Glow, &[p(K::Ember, 0xFF9A30, 14), p(K::Flame, 0xFFB040, 8)]),
        "angelic" => fx(M::Flutter, 0.0, Some(glow(P::Halo, 47.0, 14.0, 0.35, 0.5, 0xFFE9A0, 0xFFFFFF, 0.9)), S::Any, &[p(K::Feather, 0xFFFFFF, 5), p(K::Glitter, 0xFFE38A, 8)]),
        "raven" => fx(M::Flutter, 0.0, Some(raw_glow(P::Sheen, 0.0, 1.0, 0.0, 0.45, 0x3A7BFF, 0x9A4BFF, 0.7)), S::Any, &[p(K::Feather, 0x1A1A24, 4)]),
        "shadowfang" => fx(M::Flex, 1.8, Some(glow(P::Pulse, 280.0, 30.0, 0.35, 0.35, 0xC070FF, 0x8030FF, 0.9)), S::Glow, &[]),
        "bonedragon" => fx(M::Flex, 0.0, Some(glow(P::Pulse, 105.0, 40.0, 0.3, 0.35, 0x9CFF6A, 0x3AFF40, 0.9)), S::Glow, &[]),
        "cobweb" => fx(M::Flutter, 1.0, Some(glow(P::Ember, 22.0, 20.0, 0.55, 0.45, 0xFFB040, 0xFF3A00, 0.9)), S::Glow, &[p(K::Ember, 0xFF7A20, 10)]),
        "frost" => fx(M::Float, 0.0, Some(glow(P::Frost, 195.0, 30.0, 0.15, 0.6, 0xE0F8FF, 0x8FE4FF, 0.85)), S::Any, &[p(K::Snow, 0xFFFFFF, 14), p(K::Glitter, 0xC8F0FF, 6)]),
        "wraith" => fx(M::Wave, 0.0, Some(glow(P::Pulse, 275.0, 40.0, 0.3, 0.45, 0xD49BFF, 0x9B4DFF, 0.6)), S::Tips, &[]),
        "candycane" => fx(M::Flutter, 0.0, Some(glow(P::Blink, 48.0, 22.0, 0.5, 0.6, 0xFFE060, 0xFF3030, 0.95)), S::Any, &[p(K::Snow, 0xFFFFFF, 12)]),
        "snowdrift" => fx(M::Flutter, 0.0, Some(raw_glow(P::Frost, 0.0, 0.25, 0.82, 1.0, 0xFFFFFF, 0xCFEFFF, 0.8)), S::Any, &[p(K::Snow, 0xFFFFFF, 18), p(K::Glitter, 0xE0F6FF, 6)]),
        "neon" | "neon_white" => neon(0xFFFFFF),
        "neon_cyan" => neon(0x40F0FF),
        "neon_pink" => neon(0xFF5AC8),
        "neon_purple" => neon(0xB45AFF),
        "neon_red" => neon(0xFF4040),
        "scifi_circuit" => fx(M::Fan, 0.0, Some(glow(P::Circuit, 188.0, 26.0, 0.35, 0.4, 0x5CF4FF, 0xFFFFFF, 0.95)), S::Glow, &[p(K::Spark, 0x5CF4FF, 5)]),
        "ice_star" => fx(M::Float, 0.0, Some(raw_glow(P::Frost, 0.0, 0.35, 0.78, 1.0, 0xE6F8FF, 0xA8E6FF, 0.8)), S::Any, &[p(K::Glitter, 0xD8F4FF, 12), p(K::Snow, 0xFFFFFF, 6)]),
        "nebula" => fx(M::Float, 0.0, Some(glow(P::Swirl, -1.0, 0.0, 0.0, 0.0, 0xA060FF, 0x4A8CFF, 0.55)), S::Any, &[p(K::Glitter, 0xE0D0FF, 10)]),
        "katana" => fx(M::Fan, 0.0, None, S::Tips, &[p(K::Spark, 0xFFFFFF, 3)]),
        _ => None,
    }
}

/// How much (0..1) a texture colour (ARGB) belongs to `glow`'s parts.
pub fn mask(glow: &Glow, argb: u32) -> f32 {
    let r = ((argb >> 16) & 0xFF) as f32 / 255.0;
    let g = ((argb >> 8) & 0xFF) as f32 / 255.0;
    let b = (argb & 0xFF) as f32 / 255.0;
    let max = r.max(g.max(b));
    let min = r.min(g.min(b));
    let sat = if max <= 0.0 { 0.0 } else { (max - min) / max };
    let mut hue = 0.0f32;
    if max > min {
        if max == r {
            hue = ((g - b) / (max - min)) / 6.0;
        } else if max == g {
            hue = (2.0 + (b - r) / (max - min)) / 6.0;
        } else {
            hue = (4.0 + (r - g) / (max - min)) / 6.0;
        }
        if hue < 0.0 {
            hue += 1.0;
        }
    }
    let mut m = ramp(sat, glow.min_sat, 0.08) * ramp(glow.max_sat, sat, 0.08) * ramp(max, glow.min_val, 0.08) * ramp(glow.max_val, max, 0.08);
    if glow.hue >= 0.0 {
        let d = (hue - glow.hue).abs();
        let d = d.min(1.0 - d);
        m *= ramp(glow.hue_width, d, 0.03);
    }
    m
}

/// 0 below `edge`, 1 a `soft` above it, smooth in between.
fn ramp(value: f32, edge: f32, soft: f32) -> f32 {
    let x = ((value - edge) / soft + 0.5).clamp(0.0, 1.0);
    x * x * (3.0 - 2.0 * x)
}

/// A stable 0..1 per spot on the surface.
pub fn hash(x: f32, y: f32, z: f32) -> f32 {
    let h = (round(x * 997.0) as f64 * 12.9898 + round(y * 997.0) as f64 * 78.233 + round(z * 997.0) as f64 * 37.719).sin() * 43758.5453;
    (h - h.floor()) as f32
}

/// What a vertex's glow is keyed on (0..1) in `pattern`.
pub fn glow_key(pattern: Pattern, x: f32, y: f32, z: f32, side: i32, reach: f32) -> f32 {
    match pattern {
        Pattern::Flame | Pattern::Ember | Pattern::Frost | Pattern::Blink => hash(x, y, z),
        Pattern::Pulse | Pattern::Chase | Pattern::Circuit | Pattern::Halo => reach,
        Pattern::Sheen => band(x, y, side),
        Pattern::Swirl => {
            let a = (y as f64).atan2((side as f32 * x) as f64) / (PI * 2.0) + reach as f64 * 0.8;
            (a - a.floor()) as f32
        }
    }
}

/// The glow (ARGB, alpha = how opaque) of a vertex with `key` and `mask` after `seconds`.
pub fn glow_color(g: &Glow, key: f32, mask: f32, seconds: f32) -> u32 {
    if mask <= 0.01 {
        return 0;
    }
    let a;
    let mix;
    match g.pattern {
        Pattern::Flame => {
            let f = ((0.5 + 0.5 * ((seconds * 9.0 + key * 40.0) as f64).sin()) * (0.55 + 0.45 * (seconds as f64 * 5.3 + (key * 23.0) as f64).sin())) as f32;
            a = 0.3 + 0.7 * f;
            mix = 1.0 - f;
        }
        Pattern::Pulse => {
            let f = (0.5 + 0.5 * (seconds as f64 * 3.2 - (key * 7.0) as f64).sin()) as f32;
            a = 0.3 + 0.7 * f * f;
            mix = 1.0 - f;
        }
        Pattern::Halo => {
            let f = (0.5 + 0.5 * (seconds as f64 * 1.6 - key as f64 * 1.5).sin()) as f32;
            a = 0.35 + 0.5 * f;
            mix = f;
        }
        Pattern::Chase => {
            let head = (seconds % 1.4) / 1.4 * 1.3 - 0.1;
            let d = key - head;
            let spot = ((-(d / 0.05) * (d / 0.05)) as f64).exp() as f32;
            let trail = if d < 0.0 { ((d / 0.18) as f64).exp() as f32 * 0.55 } else { 0.0 };
            // Now and then the tube buzzes and dips.
            let buzz = if (seconds as f64 * 37.0).sin() * (seconds as f64 * 11.3).sin() > 0.82 { 0.35f32 } else { 1.0 };
            a = (0.3 + spot + trail) * buzz;
            mix = spot.min(1.0);
        }
        Pattern::Sheen => {
            let front = (seconds % 4.2) / 4.2 * 1.6 - 0.3;
            let d = (key - front) / 0.14;
            a = ((-d * d) as f64).exp() as f32;
            mix = key;
        }
        Pattern::Ember => {
            let f = (0.5 + 0.5 * (seconds as f64 * 1.7 + (key * 50.0) as f64).sin() * (seconds as f64 * 2.9 + (key * 31.0) as f64).sin()) as f32;
            a = 0.2 + 0.8 * f * f;
            mix = 1.0 - f;
        }
        Pattern::Swirl => {
            let f = (0.5 + 0.5 * (key as f64 * PI * 2.0 * 3.0 - seconds as f64 * 1.4).sin()) as f32;
            a = 0.25 + 0.55 * f;
            mix = f;
        }
        Pattern::Blink => {
            let step = (seconds as f64 * 1.8 + (key * 7.0) as f64).floor() as i64;
            let on = ((step.wrapping_add((key * 13.0) as i64)) & 1) == 0;
            a = if on { 1.0 } else { 0.12 };
            mix = (step % 3) as f32 / 2.0;
        }
        Pattern::Circuit => {
            let mut p = (key * 3.0) as f64 - seconds as f64 * 0.9;
            p -= p.floor();
            let spot = (-((p - 0.5) / 0.05) * ((p - 0.5) / 0.05)).exp() as f32;
            a = 0.25 + spot;
            mix = spot;
        }
        Pattern::Frost => {
            let s = (seconds as f64 * 2.1 + (key * 60.0) as f64).sin();
            let f = if s > 0.0 { s.powf(24.0) as f32 } else { 0.0 };
            a = 0.12 + 0.88 * f;
            mix = f;
        }
    }
    let a = a.min(1.0) * mask * g.strength;
    if a < 0.01 {
        return 0;
    }
    let (ca, cb) = (g.color_a, g.color_b);
    let mix = mix.clamp(0.0, 1.0);
    let channel = |shift: i32| {
        let from = (ca >> shift) & 0xFF;
        round(from as f32 + (((cb >> shift) & 0xFF) - from) as f32 * mix)
    };
    (round(a * 255.0) << 24 | channel(16) << 16 | channel(8) << 8 | channel(0)) as u32
}

/// How far (blocks, backwards) a membrane point with `weight` billows.
pub fn billow(billow: f32, amount: f32, weight: f32, time: f32) -> f32 {
    if billow <= 0.0 {
        return 0.0;
    }
    billow * amount * 0.09 * weight * (weight as f64).sqrt() as f32 * sin_f(PI * 2.0 * (3.0f32 / Arms::LOOP) as f64 * time as f64 - (weight * 5.0) as f64)
}

pub const CELL_GLOW: i32 = 0;
pub const CELL_FEATHER: i32 = 24;
pub const CELL_FLAME: i32 = 27;
pub const CELL_SPARKLE: i32 = 28;

/// The aura atlas cell a kind is drawn with.
pub fn cell(kind: Kind) -> i32 {
    match kind {
        Kind::Ember | Kind::Snow => CELL_GLOW,
        Kind::Flame => CELL_FLAME,
        Kind::Feather => CELL_FEATHER,
        Kind::Spark | Kind::Glitter => CELL_SPARKLE,
    }
}

/// Particle `index` of `p` on half `half` at `seconds`: `out` = {source index, dx, dy, dz, size, alpha, turn}.
pub fn particle(p: &Particles, index: i32, half: i32, seconds: f32, sources: usize, out: &mut [f32; 7]) {
    let life: f32 = match p.kind {
        Kind::Ember => 1.6,
        Kind::Flame => 0.55,
        Kind::Snow => 2.6,
        Kind::Feather => 3.2,
        Kind::Spark => 0.6,
        Kind::Glitter => 0.9,
    };
    let t = (seconds / life) as f64 + (index as f64 + 0.5) / p.count as f64 + half as f64 * 0.37;
    let slot = t.floor() as i64;
    let l = (t - slot as f64) as f32;
    let mut h1 = (slot as f64 * 127.1 + index as f64 * 311.7 + half as f64 * 74.7 + p.kind as i32 as f64 * 19.3).sin() * 43758.5453;
    h1 -= h1.floor();
    let mut h2 = (slot as f64 * 269.5 + index as f64 * 183.3 + half as f64 * 246.1).sin() * 43758.5453;
    h2 -= h2.floor();
    out[0] = ((h1 * sources as f64) as i32) as f32;
    let wobble = sin_f((l * 9.0) as f64 + h2 * 20.0);
    let rise = sin_f(PI * l as f64);
    let mut set = |dx: f32, dy: f32, dz: f32, size: f32, alpha: f32, turn: f32| {
        out[1] = dx;
        out[2] = dy;
        out[3] = dz;
        out[4] = size;
        out[5] = alpha;
        out[6] = turn;
    };
    match p.kind {
        Kind::Ember => set(wobble * 0.04, -0.38 * l, 0.12 * l, 0.04 * (1.0 - 0.5 * l), rise, 0.0),
        Kind::Flame => set(0.0, -0.12 * l, 0.02, 0.1 * (1.0 - l * 0.6), rise, (h2 - 0.5) as f32 * 0.6),
        Kind::Snow => set(0.06 * sin_f((l * 6.0) as f64 + h2 * 9.0), 0.55 * l, 0.08 * l, 0.03 + 0.015 * h2 as f32, rise, 0.0),
        Kind::Feather => set(0.14 * sin_f((l * 5.0) as f64 + h2 * 9.0), 0.5 * l, 0.12 * l, 0.09, rise, 0.8 * sin_f((l * 4.0) as f64 + h2 * 7.0)),
        Kind::Spark => {
            let a = h2 * PI * 2.0;
            set(cos_f(a) * 0.28 * l, sin_f(a) * 0.28 * l, 0.1 * l, 0.035 * (1.0 - l), 1.0 - l, a as f32);
        }
        Kind::Glitter => set(0.0, 0.0, 0.03, 0.05 * rise * rise, rise, l * 2.0),
    }
}

/// How pair `id` shines, or `None`.
pub fn shine(id: &str) -> Option<Shine> {
    match id {
        "gold" => Some(Shine { color: 0xFFF0C4 }),
        "silver" => Some(Shine { color: 0xE8F2FF }),
        "katana" => Some(Shine { color: 0xF4F8FF }),
        _ => None,
    }
}

/// Where a point is across the wing, 0..1 along the glint's way.
pub fn band(x: f32, y: f32, side: i32) -> f32 {
    ((side as f32 * x * 0.8 - y * 0.6 + 0.35) / 1.45).clamp(0.0, 1.0)
}

const GLINT_CYCLE: f32 = 3.2;
const GLINT_SWEEP: f32 = 0.45;

fn glint_front(seconds: f32) -> f32 {
    let p = (seconds % GLINT_CYCLE) / GLINT_CYCLE;
    -0.15 + 1.3 * p / GLINT_SWEEP
}

/// The tinted halo of the glint.
pub fn glint(band: f32, seconds: f32) -> f32 {
    let d = (band - glint_front(seconds)) / 0.09;
    ((-d * d) as f64).exp() as f32
}

/// The glint's narrow white-hot core, and a thinner echo just behind it.
pub fn glint_core(band: f32, seconds: f32) -> f32 {
    let front = glint_front(seconds);
    let d = (band - front) / 0.022;
    let e = (band - front + 0.07) / 0.012;
    (((-d * d) as f64).exp() + 0.6 * ((-e * e) as f64).exp()).min(1.0) as f32
}

/// A mirror highlight for a feather facing `nx, ny, nz`.
pub fn specular(nx: f32, ny: f32, nz: f32) -> f32 {
    let len = ((nx * nx + ny * ny + nz * nz) as f64).sqrt() as f32;
    if len < 1e-6 {
        return 0.0;
    }
    let d = (nx * 0.25 - ny * 0.62 + nz * 0.74).abs() / len;
    (d as f64).powf(28.0) as f32
}

pub const STARS: i32 = 7;

/// Star `k` of half `half`: vertex, brightness and turn.
pub fn star(k: i32, half: i32, seconds: f32, vertices: usize, out: &mut [f32; 3]) {
    let t = seconds as f64 * 0.9 + k as f64 * 0.618 + half as f64 * 0.31;
    let slot = t.floor() as i64;
    let life = t - slot as f64;
    let mut h = (slot as f64 * 127.1 + k as f64 * 311.7 + half as f64 * 74.7).sin() * 43758.5453;
    h -= h.floor();
    out[0] = ((h * vertices as f64) as i32) as f32;
    let f = (1.0 - (life - 0.5).abs() / 0.22).max(0.0);
    out[1] = (f * f * (3.0 - 2.0 * f)) as f32;
    out[2] = (life * 1.6) as f32;
}

/// How far a feather is lifted by the ripple.
pub fn ripple(x: f32, y: f32, weight: f32, seconds: f32) -> f32 {
    0.02 * weight * weight * sin_f(seconds as f64 * 5.2 + (x * 16.0) as f64 + (y * 11.0) as f64)
}

/// The gears of pair `id`, or `None`.
pub fn rig(id: &str) -> Option<Rig> {
    (id == "clockwork").then(|| Rig {
        gears: [
            Gear { x: 0.18, y: 0.053, z: -0.075, radius: 0.17, teeth: 14, ratio: 1.0 },
            Gear { x: 0.39, y: 0.255, z: -0.07, radius: 0.148, teeth: 12, ratio: -14.0 / 12.0 },
        ],
        face_uv: [0.2015, 0.6265],
        edge_uv: [0.1373, 0.1441],
        hub_uv: [0.7188, 0.6328],
    })
}

/// The arms of one half: which arm each vertex is on (-1: the body) and how far along it, and how they move.
pub struct Arms {
    pub motion: Motion,
    pub arm: Vec<i32>,
    pub along: Vec<f32>,
    pub arms: usize,
    pub rank: Vec<f32>,
    pub direction: Vec<f32>,
    pub joints: Vec<f32>,
    pub swing_axis: Vec<f32>,
    pub frequency: Vec<f32>,
    pub phase: Vec<f32>,
    pub strength: Vec<f32>,
}

impl Arms {
    pub const SEGMENTS: usize = 8;
    pub const LOOP: f32 = 4.0;
}

/// Below this share of the longest reach, a branch is a bump, not an arm.
const MIN_ARM: f32 = 0.06;

/// `java.util.PriorityQueue<double[]>` ordered by the first value: the same heap, so ties come out in Java's order.
struct JavaQueue(Vec<(f64, usize)>);

impl JavaQueue {
    fn add(&mut self, e: (f64, usize)) {
        let mut k = self.0.len();
        self.0.push(e);
        while k > 0 {
            let parent = (k - 1) >> 1;
            if e.0.total_cmp(&self.0[parent].0) != std::cmp::Ordering::Less {
                break;
            }
            self.0[k] = self.0[parent];
            k = parent;
        }
        self.0[k] = e;
    }

    fn poll(&mut self) -> Option<(f64, usize)> {
        let last = self.0.pop()?;
        if self.0.is_empty() {
            return Some(last);
        }
        let result = self.0[0];
        let n = self.0.len();
        let half = n >> 1;
        let mut k = 0;
        while k < half {
            let mut child = (k << 1) + 1;
            let right = child + 1;
            if right < n && self.0[child].0.total_cmp(&self.0[right].0) == std::cmp::Ordering::Greater {
                child = right;
            }
            if last.0.total_cmp(&self.0[child].0) != std::cmp::Ordering::Greater {
                break;
            }
            self.0[k] = self.0[child];
            k = child;
        }
        self.0[k] = last;
        Some(result)
    }
}

/// The order a `java.util.HashSet<Integer>` filled with these (distinct, in insertion order) iterates them.
fn hash_set_order(values: &mut [usize]) {
    let mut capacity = 16usize;
    while values.len() > capacity * 3 / 4 {
        capacity *= 2;
    }
    // stable: same bucket keeps insertion order (resizes preserve it)
    values.sort_by_key(|v| (v ^ (v >> 16)) & (capacity - 1));
}

fn find(parent: &mut [usize], mut x: usize) -> usize {
    while parent[x] != x {
        parent[x] = parent[parent[x]];
        x = parent[x];
    }
    x
}

/// The real arm a branch counts as: itself, or the one it was swallowed into.
fn resolve(root: usize, significant: &[bool], absorbed_by: &[Option<usize>]) -> Option<usize> {
    let mut x = root;
    while !significant[x] {
        match absorbed_by[x] {
            Some(next) => x = next,
            None => break,
        }
    }
    significant[x].then_some(x)
}

fn length(p: &[f32; 3]) -> f32 {
    ((p[0] * p[0] + p[1] * p[1] + p[2] * p[2]) as f64).sqrt() as f32
}

/// Finds the arms of a half (`stride` floats per vertex, x y z first). `None` when there aren't at least two.
pub fn arms(geometry: &[f32], stride: usize, triangles: &[i32], motion: Motion) -> Option<Arms> {
    let count = geometry.len() / stride;
    // Weld: the model's vertices are split along texture seams, the surface isn't.
    let mut weld = std::collections::HashMap::new();
    let mut node = vec![0usize; count];
    let mut positions: Vec<[f32; 3]> = Vec::new();
    for v in 0..count {
        let (x, y, z) = (geometry[v * stride], geometry[v * stride + 1], geometry[v * stride + 2]);
        let q = |c: f32| round_long(c as f64 * 1e4) & 0x1F_FFFF;
        let key = q(x) << 42 | q(y) << 21 | q(z);
        node[v] = *weld.entry(key).or_insert_with(|| {
            positions.push([x, y, z]);
            positions.len() - 1
        });
    }
    let n = positions.len();
    let mut links: Vec<Vec<usize>> = vec![Vec::new(); n];
    let mut seen: Vec<std::collections::HashSet<usize>> = vec![Default::default(); n];
    let mut t = 0;
    while t + 2 < triangles.len() {
        for c in 0..3 {
            let a = node[triangles[t + c] as usize];
            let b = node[triangles[t + (c + 1) % 3] as usize];
            if a != b {
                if seen[a].insert(b) {
                    links[a].push(b);
                }
                if seen[b].insert(a) {
                    links[b].push(a);
                }
            }
        }
        t += 3;
    }
    for l in links.iter_mut() {
        hash_set_order(l);
    }
    // Distance over the surface from the shoulder.
    let mut dist = vec![f64::MAX; n];
    let mut queue = JavaQueue(Vec::new());
    let mut by_reach: Vec<usize> = (0..n).collect();
    by_reach.sort_by(|&a, &b| length(&positions[a]).total_cmp(&length(&positions[b])));
    for &i in by_reach.iter().take(3) {
        dist[i] = length(&positions[i]) as f64;
        queue.add((dist[i], i));
    }
    loop {
        while let Some((d0, u)) = queue.poll() {
            if d0 > dist[u] {
                continue;
            }
            for &w in &links[u] {
                let (pu, pw) = (positions[u], positions[w]);
                let sq = |a: f32, b: f32| {
                    let v = (a - b) as f64;
                    v * v
                };
                let d = d0 + (sq(pu[0], pw[0]) + sq(pu[1], pw[1]) + sq(pu[2], pw[2])).sqrt();
                if d < dist[w] {
                    dist[w] = d;
                    queue.add((d, w));
                }
            }
        }
        // A loose piece: from its point closest to the shoulder.
        let Some(&loose) = by_reach.iter().find(|&&i| dist[i] == f64::MAX) else { break };
        dist[loose] = length(&positions[loose]) as f64;
        queue.add((dist[loose], loose));
    }
    let longest = dist.iter().filter(|d| **d < f64::MAX).fold(0.0f64, |a, &b| a.max(b));
    if longest <= 0.0 {
        return None;
    }
    // Merge tree: sweep from the far end in.
    let mut order: Vec<usize> = (0..n).collect();
    order.sort_by(|&a, &b| dist[b].total_cmp(&dist[a]));
    let mut parent: Vec<usize> = (0..n).collect();
    let mut label: Vec<Option<usize>> = vec![Some(0); n];
    let mut birth = vec![0.0f64; n];
    let mut death = vec![0.0f64; n];
    let mut absorbed_by: Vec<Option<usize>> = vec![None; n];
    let mut swept = vec![false; n];
    for &u in &order {
        if dist[u] == f64::MAX {
            label[u] = None;
            continue;
        }
        let mut roots: Vec<usize> = Vec::new();
        for &w in &links[u] {
            if swept[w] {
                let r = find(&mut parent, w);
                if !roots.contains(&r) {
                    roots.push(r);
                }
            }
        }
        swept[u] = true;
        if roots.is_empty() {
            birth[u] = dist[u];
            label[u] = Some(u);
            continue;
        }
        let mut survivor = roots[0];
        for &r in &roots {
            if birth[r] > birth[survivor] {
                survivor = r;
            }
        }
        for &r in &roots {
            if r != survivor {
                death[r] = dist[u];
                absorbed_by[r] = Some(survivor);
                parent[r] = survivor;
            }
        }
        parent[u] = survivor;
        label[u] = Some(survivor);
    }
    let min = MIN_ARM as f64 * longest;
    let significant: Vec<bool> = (0..n).map(|i| label[i] == Some(i) && birth[i] - death[i] > min).collect();
    // Where each arm leaves the body.
    let mut base = vec![0.0f64; n];
    for i in 0..n {
        let r = find(&mut parent, i);
        if absorbed_by[r].is_none() {
            base[r] = if base[r] == 0.0 { dist[i] } else { base[r].min(dist[i]) };
        }
    }
    for i in 0..n {
        if label[i] == Some(i) && absorbed_by[i].is_some() {
            base[i] = 0.0;
        }
    }
    for i in 0..n {
        if significant[i] {
            base[i] = base[i].max(death[i]);
            if let Some(by) = absorbed_by[i] {
                if let Some(into) = resolve(by, &significant, &absorbed_by) {
                    base[into] = base[into].max(death[i]);
                }
            }
        }
    }
    let mut arm_of_root: Vec<Option<usize>> = vec![None; n];
    let mut arm_count = 0;
    for i in 0..n {
        if significant[i] {
            arm_of_root[i] = Some(arm_count);
            arm_count += 1;
        }
    }
    if arm_count < 2 {
        return None;
    }
    let mut node_arm = vec![-1i32; n];
    let mut node_along = vec![0.0f32; n];
    for i in 0..n {
        let root = label[i].and_then(|l| resolve(l, &significant, &absorbed_by));
        let Some(root) = root.filter(|&r| dist[i] >= base[r]) else { continue };
        node_arm[i] = arm_of_root[root].map_or(-1, |a| a as i32);
        node_along[i] = ((dist[i] - base[root]) / (birth[root] - base[root]).max(1e-6)).min(1.0) as f32;
    }
    // Each arm's centre line.
    let k = Arms::SEGMENTS;
    let mut joints = vec![0.0f32; arm_count * (k + 1) * 3];
    let mut weights = vec![0.0f32; arm_count * (k + 1)];
    for i in 0..n {
        if node_arm[i] < 0 {
            continue;
        }
        let j = round(node_along[i] * k as f32) as usize;
        let at = node_arm[i] as usize * (k + 1) + j;
        let p = positions[i];
        joints[at * 3] += p[0];
        joints[at * 3 + 1] += p[1];
        joints[at * 3 + 2] += p[2];
        weights[at] += 1.0;
    }
    let mut swing = vec![0.0f32; arm_count * 3];
    let mut direction = vec![0.0f32; arm_count * 3];
    let mut heading = vec![0.0f32; arm_count];
    let mut side_sum = 0.0f32;
    for p in &positions {
        side_sum += p[0];
    }
    let side = if side_sum < 0.0 { -1 } else { 1 };
    for a in 0..arm_count {
        for j in 0..=k {
            let at = a * (k + 1) + j;
            if weights[at] > 0.0 {
                for c in 0..3 {
                    joints[at * 3 + c] /= weights[at];
                }
            }
        }
        // Steps with no points in them: in between their neighbours.
        for j in 0..=k {
            let at = a * (k + 1) + j;
            if weights[at] > 0.0 {
                continue;
            }
            let lo = (0..j).rev().find(|&l| weights[a * (k + 1) + l] != 0.0);
            let hi = (j + 1..=k).find(|&h| weights[a * (k + 1) + h] != 0.0);
            for c in 0..3 {
                let value = |x: usize| joints[(a * (k + 1) + x) * 3 + c];
                let from = lo.map(value).unwrap_or_else(|| hi.map(value).unwrap_or(0.0));
                let to = hi.map(value).unwrap_or(from);
                let f = match (lo, hi) {
                    (Some(lo), Some(hi)) => (j - lo) as f32 / (hi - lo) as f32,
                    _ => 0.0,
                };
                joints[at * 3 + c] = from + (to - from) * f;
            }
        }
        let end = (a * (k + 1) + k) * 3;
        let start = a * (k + 1) * 3;
        let dx = joints[end] - joints[start];
        let dy = joints[end + 1] - joints[start + 1];
        let len = ((dx * dx + dy * dy) as f64).sqrt() as f32;
        swing[a * 3] = if len > 1e-6 { dy / len } else { 1.0 };
        swing[a * 3 + 1] = if len > 1e-6 { -dx / len } else { 0.0 };
        let dz = joints[end + 2] - joints[start + 2];
        let len3 = ((dx * dx + dy * dy + dz * dz) as f64).sqrt() as f32;
        if len3 > 1e-6 {
            direction[a * 3] = dx / len3;
            direction[a * 3 + 1] = dy / len3;
            direction[a * 3 + 2] = dz / len3;
        }
        heading[a] = (dy as f64).atan2((side as f32 * dx) as f64) as f32;
    }
    let rank: Vec<f32> = (0..arm_count)
        .map(|a| {
            let below = (0..arm_count).filter(|&b| heading[b] < heading[a] || heading[b] == heading[a] && b < a).count();
            if arm_count > 1 {
                below as f32 / (arm_count - 1) as f32
            } else {
                0.0
            }
        })
        .collect();
    let arm: Vec<i32> = (0..count).map(|v| node_arm[node[v]]).collect();
    let along: Vec<f32> = (0..count).map(|v| node_along[node[v]]).collect();
    // Spread out like the golden angle, so neighbours never move in step.
    let mut frequency = vec![0.0f32; arm_count];
    let mut phase = vec![0.0f32; arm_count];
    let mut strength = vec![0.0f32; arm_count];
    for a in 0..arm_count {
        let mut g = a as f64 * 0.6180339887;
        g -= g.floor();
        frequency[a] = (3 + a % 3) as f32 / Arms::LOOP;
        phase[a] = (g * PI * 2.0) as f32;
        strength[a] = 0.8 + 0.4 * ((a as f64 * 0.3819660113) % 1.0) as f32;
    }
    Some(Arms { motion, arm, along, arms: arm_count, rank, direction, joints, swing_axis: swing, frequency, phase, strength })
}

/// Bends every arm: writes `src` (x y z and, with stride 6, the normal) posed into `dst`.
pub fn pose(rig: &Arms, amount: f32, time: f32, src: &[f32], stride: usize, dst: &mut [f32], side: i32) {
    let k = Arms::SEGMENTS;
    let (curl, swing, moved) = chain(rig, amount, time, side);
    for v in 0..src.len() / stride {
        let i = v * stride;
        let a = rig.arm[v];
        if a < 0 {
            dst[i..i + stride].copy_from_slice(&src[i..i + stride]);
            continue;
        }
        let a = a as usize;
        let t = rig.along[v] * k as f32;
        let j = (k - 1).min(t as usize);
        let f = t - j as f32;
        let at = a * (k + 1) + j;
        let lerp = |data: &[f32], base: usize| data[base] + (data[base + 3] - data[base]) * f;
        let (cx, cy, cz) = (lerp(&rig.joints, at * 3), lerp(&rig.joints, at * 3 + 1), lerp(&rig.joints, at * 3 + 2));
        let (mx, my, mz) = (lerp(&moved, at * 3), lerp(&moved, at * 3 + 1), lerp(&moved, at * 3 + 2));
        let c = curl[at] + (curl[at + 1] - curl[at]) * f;
        let s = swing[at] + (swing[at + 1] - swing[at]) * f;
        let mut tmp = [src[i] - cx, src[i + 1] - cy, src[i + 2] - cz];
        turn(&mut tmp, c, s, &rig.swing_axis, a);
        dst[i] = mx + tmp[0];
        dst[i + 1] = my + tmp[1];
        dst[i + 2] = mz + tmp[2];
        if stride >= 6 {
            let mut tmp = [src[i + 3], src[i + 4], src[i + 5]];
            turn(&mut tmp, c, s, &rig.swing_axis, a);
            dst[i + 3..i + 6].copy_from_slice(&tmp);
        }
        for e in 6..stride {
            dst[i + e] = src[i + e];
        }
    }
}

/// Which bone a vertex moves with (`arm * SEGMENTS + segment`), or -1 on the body.
pub fn bone(rig: &Arms, vertex: usize) -> i32 {
    let a = rig.arm[vertex];
    if a < 0 {
        -1
    } else {
        a * Arms::SEGMENTS as i32 + (Arms::SEGMENTS as i32 - 1).min((rig.along[vertex] * Arms::SEGMENTS as f32) as i32)
    }
}

/// Every bone as a rigid transform for `time`: per bone 12 floats, the 3 x 3 turn row by row then the shift.
pub fn bones(rig: &Arms, amount: f32, time: f32, side: i32, out: &mut Vec<f32>) {
    let k = Arms::SEGMENTS;
    out.resize(rig.arms * k * 12, 0.0);
    let (curl, swing, moved) = chain(rig, amount, time, side);
    for a in 0..rig.arms {
        for j in 0..k {
            let at = a * (k + 1) + j;
            let c = (curl[at] + curl[at + 1]) / 2.0;
            let s = (swing[at] + swing[at + 1]) / 2.0;
            let o = (a * k + j) * 12;
            for axis in 0..3 {
                let mut col = [0.0f32; 3];
                col[axis] = 1.0;
                turn(&mut col, c, s, &rig.swing_axis, a);
                out[o + axis] = col[0];
                out[o + 3 + axis] = col[1];
                out[o + 6 + axis] = col[2];
            }
            // The bone's middle goes where its moved middle is.
            for r in 0..3 {
                let now = (moved[at * 3 + r] + moved[at * 3 + 3 + r]) / 2.0;
                let rx = (rig.joints[at * 3] + rig.joints[at * 3 + 3]) / 2.0;
                let ry = (rig.joints[at * 3 + 1] + rig.joints[at * 3 + 4]) / 2.0;
                let rz = (rig.joints[at * 3 + 2] + rig.joints[at * 3 + 5]) / 2.0;
                out[o + 9 + r] = now - (out[o + r * 3] * rx + out[o + r * 3 + 1] * ry + out[o + r * 3 + 2] * rz);
            }
        }
    }
}

/// The bone chains for `time`: per arm and joint the turn so far (curl, swing) and where it went.
fn chain(rig: &Arms, amount: f32, time: f32, side: i32) -> (Vec<f32>, Vec<f32>, Vec<f32>) {
    let k = Arms::SEGMENTS;
    let mut curl = vec![0.0f32; rig.arms * (k + 1)];
    let mut swing = vec![0.0f32; rig.arms * (k + 1)];
    let mut moved = vec![0.0f32; rig.arms * (k + 1) * 3];
    // Fans and claws share one slow beat.
    let shared = PI * 2.0 * (2.0f32 / Arms::LOOP) as f64 * time as f64;
    let kf = k as f32;
    for a in 0..rig.arms {
        let w = PI * 2.0 * rig.frequency[a] as f64 * time as f64 + rig.phase[a] as f64;
        let slow = PI * 2.0 * (0.5 / Arms::LOOP as f64) * time as f64 + rig.phase[a] as f64 * 1.7;
        let s = amount * rig.strength[a];
        let rank = rig.rank[a];
        let mut stretch = 0.0f32;
        let at0 = a * (k + 1);
        let mut c = 0.0f32;
        let mut sw = 0.0f32;
        for j in 0..=k {
            if j > 0 {
                let along = (j as f32 - 0.5) / kf;
                let (dc, ds) = match rig.motion {
                    Motion::Flicker => {
                        let f = PI * 2.0 * rig.frequency[a] as f64 * 3.0 * time as f64 + rig.phase[a] as f64;
                        let dc = s * (1.6 / kf) * (0.2 + along) * sin_f(f - (4.0 * along) as f64);
                        let ds = s * (0.7 / kf) * (0.2 + along) * cos_f(f - (3.0 * along) as f64 + 1.0);
                        stretch = 0.22 * s * sin_f(f + 0.7);
                        (dc, ds)
                    }
                    Motion::Flutter => {
                        let f = PI * 2.0 * rig.frequency[a] as f64 * 2.0 * time as f64 + rig.phase[a] as f64;
                        (
                            s * (0.9 / kf) * (0.3 + along) * sin_f(f - (2.0 * along) as f64),
                            s * (0.6 / kf) * (0.3 + along) * sin_f(f + 1.3 - (2.0 * along) as f64),
                        )
                    }
                    Motion::Fan => {
                        // The fan spreads open and closes back to rest, rippling across.
                        let open = (0.5 - 0.5 * (shared - rank as f64 * 0.6).cos()) as f32;
                        (if j == 1 { s * 0.55 * (rank - 0.5) * open } else { 0.0 }, if j == 1 { s * 0.06 * open } else { 0.0 })
                    }
                    Motion::Float => (if j == 1 { s * 0.18 * sin_f(w + 1.0) } else { 0.0 }, if j == 1 { s * 0.12 * cos_f(w * 1.0 + 2.0) } else { 0.0 }),
                    Motion::Flex => {
                        let grip = (0.5 + 0.5 * (shared - rank as f64 * 2.0).sin()) as f32;
                        (s * (2.4 / kf) * along * grip, s * (0.3 / kf) * sin_f(w - along as f64))
                    }
                    Motion::Wave => (
                        s * (1.0 / kf) * (0.3 + along) * sin_f(w - (3.0 * along) as f64),
                        s * (1.8 / kf) * (0.3 + along) * sin_f(w - 3.5 * along as f64 + 1.0),
                    ),
                    Motion::Writhe => (
                        s * (2.2 / kf) * (0.3 + along) * sin_f(w - 2.8 * along as f64) + s * (0.8 / kf) * sin_f(slow),
                        s * (1.4 / kf) * (0.3 + along) * sin_f(w * 1.0 + 1.9 - 2.2 * along as f64),
                    ),
                };
                let (pc, ps) = (c, sw);
                c += side as f32 * dc;
                sw += ds;
                // The bone from the last joint, turned by the average of its two ends.
                let prev = (at0 + j - 1) * 3;
                let here = (at0 + j) * 3;
                let mut tmp = [rig.joints[here] - rig.joints[prev], rig.joints[here + 1] - rig.joints[prev + 1], rig.joints[here + 2] - rig.joints[prev + 2]];
                turn(&mut tmp, (pc + c) / 2.0, (ps + sw) / 2.0, &rig.swing_axis, a);
                let grow = 1.0 + stretch * along;
                tmp[0] *= grow;
                tmp[1] *= grow;
                tmp[2] *= grow;
                moved[here] = moved[prev] + tmp[0];
                moved[here + 1] = moved[prev + 1] + tmp[1];
                moved[here + 2] = moved[prev + 2] + tmp[2];
            } else {
                moved[at0 * 3..at0 * 3 + 3].copy_from_slice(&rig.joints[at0 * 3..at0 * 3 + 3]);
            }
            curl[at0 + j] = c;
            swing[at0 + j] = sw;
        }
        if rig.motion == Motion::Float {
            // Shards drift off along the way they point, and back.
            let off = s * 0.18 * (0.5 + 0.5 * w.sin()) as f32;
            for j in 0..=k {
                for r in 0..3 {
                    moved[(at0 + j) * 3 + r] += rig.direction[a * 3 + r] * off;
                }
            }
        }
    }
    (curl, swing, moved)
}

/// Turns `v` around arm `a`'s in-plane axis by `swing`, then around z (backwards) by `curl`.
fn turn(v: &mut [f32; 3], curl: f32, swing: f32, axes: &[f32], a: usize) {
    let (ax, ay) = (axes[a * 3], axes[a * 3 + 1]);
    let cs = cos_f(swing as f64);
    let ss = sin_f(swing as f64);
    // Rodrigues around (ax, ay, 0).
    let dot = ax * v[0] + ay * v[1];
    let cross_x = ay * v[2];
    let cross_y = -ax * v[2];
    let cross_z = ax * v[1] - ay * v[0];
    let x = v[0] * cs + cross_x * ss + ax * dot * (1.0 - cs);
    let y = v[1] * cs + cross_y * ss + ay * dot * (1.0 - cs);
    let z = v[2] * cs + cross_z * ss;
    let cc = cos_f(curl as f64);
    let sc = sin_f(curl as f64);
    v[0] = x * cc - y * sc;
    v[1] = x * sc + y * cc;
    v[2] = z;
}

/// Builds one gear: a toothed rim, spokes and a raised hub. Mirrored (`side` -1) for the right wing. Flat shaded.
pub fn gear_mesh(gear: &Gear, rig: &Rig, side: i32, scale: f32) -> GearMesh {
    let r = gear.radius * scale;
    let t = 0.018 * scale;
    let n = gear.teeth;
    let root = r * 0.8;
    let inner = r * 0.6;
    let mut b = Builder { rig, vertices: Vec::new() };
    let step = PI / n as f64;
    let polar = |radius: f32, angle: f64| [radius * cos_f(angle), radius * sin_f(angle)];
    let flat = |points: &[[f32; 2]]| -> Vec<f32> { points.iter().flatten().copied().collect() };
    for k in 0..2 * n {
        let a0 = k as f64 * step;
        let a1 = (k + 1) as f64 * step;
        b.prism(&flat(&[polar(inner, a0), polar(root, a0), polar(root, a1), polar(inner, a1)]), -t / 2.0, t / 2.0, false);
    }
    for i in 0..n {
        let c = 2.0 * PI * i as f64 / n as f64;
        let root_half = step * 0.55;
        let tip_half = step * 0.3;
        let inside = root * 0.97;
        b.prism(&flat(&[polar(inside, c - root_half), polar(r, c - tip_half), polar(r, c + tip_half), polar(inside, c + root_half)]), -t / 2.0, t / 2.0, false);
    }
    let hub = r * 0.28;
    let w = r * 0.07;
    for i in 0..4 {
        let c = PI / 2.0 * i as f64 + PI / 4.0;
        let cx = cos_f(c);
        let cy = sin_f(c);
        let px = -cy * w;
        let py = cx * w;
        let h0 = hub * 0.8;
        let h1 = inner * 1.03;
        b.prism(&[cx * h0 - px, cy * h0 - py, cx * h1 - px, cy * h1 - py, cx * h1 + px, cy * h1 + py, cx * h0 + px, cy * h0 + py], -t * 0.4, t * 0.4, false);
    }
    let mut ring = [0.0f32; 20];
    for i in 0..10 {
        let p = polar(hub, 2.0 * PI * i as f64 / 10.0);
        ring[i * 2] = p[0];
        ring[i * 2 + 1] = p[1];
    }
    b.prism(&ring, -t * 0.7, t * 1.2, true);
    b.build(side)
}

/// Collects flat-shaded triangles, wound counter-clockwise around their normal.
struct Builder<'a> {
    rig: &'a Rig,
    vertices: Vec<[f32; 8]>,
}

impl Builder<'_> {
    /// A convex polygon extruded from z0 to z1: front, back and side walls.
    fn prism(&mut self, poly: &[f32], z0: f32, z1: f32, hub: bool) {
        let m = poly.len() / 2;
        let mut mx = 0.0f32;
        let mut my = 0.0f32;
        for i in 0..m {
            mx += poly[i * 2] / m as f32;
            my += poly[i * 2 + 1] / m as f32;
        }
        let face = if hub { self.rig.hub_uv } else { self.rig.face_uv };
        let edge = if hub { self.rig.hub_uv } else { self.rig.edge_uv };
        for i in 1..m - 1 {
            self.triangle([poly[0], poly[1], z1, poly[i * 2], poly[i * 2 + 1], z1, poly[i * 2 + 2], poly[i * 2 + 3], z1], 0.0, 0.0, 1.0, face);
            self.triangle([poly[0], poly[1], z0, poly[i * 2], poly[i * 2 + 1], z0, poly[i * 2 + 2], poly[i * 2 + 3], z0], 0.0, 0.0, -1.0, face);
        }
        for i in 0..m {
            let j = (i + 1) % m;
            let (ax, ay, bx, by) = (poly[i * 2], poly[i * 2 + 1], poly[j * 2], poly[j * 2 + 1]);
            let mut nx = by - ay;
            let mut ny = ax - bx;
            if nx * ((ax + bx) / 2.0 - mx) + ny * ((ay + by) / 2.0 - my) < 0.0 {
                nx = -nx;
                ny = -ny;
            }
            let len = ((nx * nx + ny * ny) as f64).sqrt() as f32;
            if len < 1e-7 {
                continue;
            }
            nx /= len;
            ny /= len;
            self.triangle([ax, ay, z0, bx, by, z0, bx, by, z1], nx, ny, 0.0, edge);
            self.triangle([ax, ay, z0, bx, by, z1, ax, ay, z1], nx, ny, 0.0, edge);
        }
    }

    fn triangle(&mut self, p: [f32; 9], nx: f32, ny: f32, nz: f32, uv: [f32; 2]) {
        let (ux, uy, uz) = (p[3] - p[0], p[4] - p[1], p[5] - p[2]);
        let (vx, vy, vz) = (p[6] - p[0], p[7] - p[1], p[8] - p[2]);
        let dot = (uy * vz - uz * vy) * nx + (uz * vx - ux * vz) * ny + (ux * vy - uy * vx) * nz;
        let order: [usize; 3] = if dot >= 0.0 { [0, 1, 2] } else { [0, 2, 1] };
        for k in order {
            self.vertices.push([p[k * 3], p[k * 3 + 1], p[k * 3 + 2], nx, ny, nz, uv[0], uv[1]]);
        }
    }

    fn build(self, side: i32) -> GearMesh {
        let count = self.vertices.len();
        let mut geometry = vec![0.0f32; count * 6];
        let mut uv = vec![0.0f32; count * 2];
        let mut triangles = vec![0i32; count];
        for (v, s) in self.vertices.iter().enumerate() {
            geometry[v * 6] = s[0] * side as f32;
            geometry[v * 6 + 1] = s[1];
            geometry[v * 6 + 2] = s[2];
            geometry[v * 6 + 3] = s[3] * side as f32;
            geometry[v * 6 + 4] = s[4];
            geometry[v * 6 + 5] = s[5];
            uv[v * 2] = s[6];
            uv[v * 2 + 1] = s[7];
        }
        for i in (0..count).step_by(3) {
            // Mirroring flips the winding: swap two corners back.
            triangles[i] = i as i32;
            triangles[i + 1] = if side < 0 { i + 2 } else { i + 1 } as i32;
            triangles[i + 2] = if side < 0 { i + 1 } else { i + 2 } as i32;
        }
        GearMesh { geometry, uv, triangles }
    }
}
