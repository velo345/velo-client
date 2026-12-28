//! The catalog-facing part of `AuraEffects` / `KillFxEffects`: settings, known ids and colours. The animations
//! themselves are not here.

/// Colour choices: 0 = the effect's own colours, then these, then rainbow.
pub const PALETTE: [i32; 9] = [0xFF4D4D, 0xFF8A1F, 0xFFD84D, 0x5CFF7A, 0x3FF0FF, 0x4D7CFF, 0xA65CFF, 0xFF4FD8, 0xF4F6FF];
pub const PALETTE_NAMES: [&str; 9] = ["Red", "Orange", "Gold", "Green", "Cyan", "Blue", "Purple", "Pink", "White"];
pub const RAINBOW: i32 = PALETTE.len() as i32 + 1;
/// A colour picked freely: the RGB value with this bit set.
pub const CUSTOM: i32 = 0x1000000;

pub fn custom(rgb: i32) -> i32 {
    CUSTOM | (rgb & 0xFFFFFF)
}

pub fn is_custom(color: i32) -> bool {
    color & CUSTOM != 0
}

/// `AuraEffects.Settings`, clamped as its constructor does.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Settings {
    pub size: f32,
    pub speed: f32,
    pub density: f32,
    pub color: i32,
}

impl Default for Settings {
    fn default() -> Self {
        Self { size: 1.0, speed: 1.0, density: 1.0, color: 0 }
    }
}

impl Settings {
    pub fn new(size: f32, speed: f32, density: f32, color: i32) -> Self {
        let clamp = |v: f32, min: f32, max: f32| if v.is_finite() { v.clamp(min, max) } else { 1.0 };
        Self {
            size: clamp(size, 0.5, 1.6),
            speed: clamp(speed, 0.25, 2.5),
            density: clamp(density, 0.25, 2.0),
            color: if is_custom(color) {
                custom(color)
            } else if !(0..=RAINBOW).contains(&color) {
                0
            } else {
                color
            },
        }
    }
}

/// The aura ids the game can draw (`AuraEffects.kind`) with each one's two own colours.
const AURAS: [(&str, [i32; 2]); 72] = [
    ("orbit", [0x7CC8FF, 0xB47CFF]),
    ("ember", [0xFFD36B, 0xFF4A1C]),
    ("frost", [0xDFF4FF, 0x7CC8FF]),
    ("void", [0x7A2BFF, 0xFF5CF0]),
    ("storm", [0xFFE14D, 0x6FE6FF]),
    ("matrix", [0xD8FFE0, 0x1FD65A]),
    ("inferno", [0xFFF3B0, 0xE8320C]),
    ("bloom", [0x9BE36B, 0xFF9ECF]),
    ("heartbeat", [0xFF9ECF, 0xFF2D55]),
    ("aurora", [0x5CFF9D, 0xB47CFF]),
    ("hologram", [0x3FF0FF, 0x8A5CFF]),
    ("festive", [0xFF3B3B, 0x3BD16F]),
    ("seraph", [0xFFF4D6, 0xFFC23D]),
    ("sakura", [0xFFE3EE, 0xFF6FA8]),
    ("galaxy", [0xC4E6FF, 0xA64DFF]),
    ("crystal", [0xF3E2FF, 0x9447FF]),
    ("soul", [0xD6FFF9, 0x1FB3D1]),
    ("butterfly", [0x8FF7FF, 0xB46CFF]),
    ("bass", [0x3FF0FF, 0xFF3FD8]),
    ("firework", [0xFFE17A, 0xFF4D6D]),
    ("dragon", [0xFFF6E6, 0x7A5CFF]),
    ("ribbon", [0xFFA6E6, 0x7B8CFF]),
    ("raincloud", [0xBFE3FF, 0x5C7CFF]),
    ("koi", [0xFF7A2E, 0xFFF4EA]),
    ("blades", [0xEAF6FF, 0x5AA8FF]),
    ("lantern", [0xFFD27A, 0xFF7A2E]),
    ("chrono", [0xFFE3A3, 0x4DD8FF]),
    ("pyjama", [0xFFE9A8, 0x7C8CFF]),
    ("lucky", [0xFFD23F, 0xC9B0FF]),
    ("payday", [0xA6EE9A, 0x3FBF5F]),
    ("cosmos", [0xFFE9A8, 0x8C7BFF]),
    ("runes", [0x9CFBFF, 0xC77DFF]),
    ("toxic", [0xB6FF4D, 0x3FBF2E]),
    ("stacker", [0x35D6F2, 0xF7D038]),
    ("satellite", [0x7FE3FF, 0x2F6BD9]),
    ("dominoes", [0x35D6F2, 0xB06BFF]),
    ("isles", [0x6CC24A, 0x3F9E3A]),
    ("bees", [0xFFD23F, 0xF08A1C]),
    ("coaster", [0xFFD23F, 0xA8743E]),
    ("library", [0xD9A6FF, 0x7A3FC2]),
    ("hearts", [0xFF1313, 0xFFC8C8]),
    ("bubbles", [0x0094FF, 0x56B8FF]),
    ("reef", [0x8FF0FF, 0x2F7BD9]),
    ("blaze", [0xFFC02E, 0xFF6A1E]),
    ("snowflakes", [0xFFFFFF, 0xA8D4FF]),
    ("gems", [0x4FE3DC, 0xB46BF5]),
    ("wyrm", [0xE86BFF, 0x5A3F8C]),
    ("armory", [0xE4E8F0, 0x8C94A3]),
    ("monarchs", [0xFFC23A, 0xFF5A1C]),
    ("imperial", [0xFFC83A, 0xD8302A]),
    ("jukebox", [0xFF8AD0, 0x7A5CFF]),
    ("levelup", [0xE8F53A, 0x4FC92A]),
    ("wildfire", [0xFFB52A, 0xF2621A]),
    ("riptide", [0x7FD4FF, 0x1F6FD6]),
    ("overgrowth", [0x8FE04F, 0xFF6FA8]),
    ("voltage", [0xFFFFE0, 0xFFD21F]),
    ("spiritfire", [0xE6FDFF, 0x1F86F2]),
    ("crescent", [0xFF7A86, 0xE0203C]),
    ("cyclone", [0xFFFFFF, 0x8FB4CC]),
    ("shade", [0xC08BFF, 0x7A3FE0]),
    ("frostbite", [0xC9F1FF, 0x2E7FC4]),
    ("starburst", [0xFFD21F, 0xFF5CB0]),
    ("blackhole", [0xFF9AE8, 0x8A22C8]),
    ("planets", [0x3F96F4, 0xE8703A]),
    ("nebula", [0x6FB0FF, 0xFF6AD0]),
    ("nightwing", [0xC49CFF, 0x7440C4]),
    ("jellyfish", [0xFF8CE0, 0x49C8F0]),
    ("ufo", [0x5CFF9A, 0xB9C2DA]),
    ("glitch", [0x18E8F0, 0xFF2070]),
    ("ghosts", [0x8F7CFF, 0xF4F6FF]),
    ("arcade", [0x5CFF6A, 0xFF4FD0]),
    ("tempest", [0x98A4C4, 0x4F9CF0]),
];

const KILL_FX: [(&str, [i32; 2]); 37] = [
    ("shatter", [0xE6F7FF, 0x5CC8FF]),
    ("orbital", [0xF0FBFF, 0xFF4D3D]),
    ("blackhole", [0xE2B8FF, 0x7A2BFF]),
    ("phoenix", [0xFFE17A, 0xFF4A1C]),
    ("reaper", [0xC8FFEA, 0x1FCF8A]),
    ("glitch", [0x3FF0FF, 0xFF3FD8]),
    ("supernova", [0xFFF4D6, 0xFF7A3D]),
    ("frostbite", [0xF0FAFF, 0x5CB8FF]),
    ("meteor", [0xFFD27A, 0xFF4A1C]),
    ("tornado", [0xE4F2FF, 0x8FA8C8]),
    ("grave", [0xD8DCE6, 0x8C7CFF]),
    ("thunder", [0xF4F8FF, 0x6F8CFF]),
    ("shadow", [0x2A1638, 0xFF2A4A]),
    ("katana", [0xFFFFFF, 0xFF7FB3]),
    ("jackpot", [0xFFF1A8, 0xFFB52E]),
    ("voxelbreak", [0xDFFFF4, 0x25C7A0]),
    ("lineclear", [0x35D6F2, 0xA85CF0]),
    ("cuberocket", [0xFFE86B, 0xFF4FA0]),
    ("gg", [0xFFF27A, 0xFFA21F]),
    ("vortex", [0xD7B8FF, 0x6A35E8]),
    ("nuke", [0xFFF3B0, 0xF0621A]),
    ("hellfire", [0xFFE872, 0xE8401C]),
    ("maneater", [0xFF5C8A, 0xC42A5C]),
    ("tsunami", [0x8FE0FF, 0x1C6CD0]),
    ("combo", [0xFF5C8A, 0xC81E50]),
    ("bonk", [0xFFC22E, 0xD23A3A]),
    ("zapped", [0x68B4FF, 0x3450E0]),
    ("abducted", [0x5CFF9A, 0xB9C2DA]),
    ("highscore", [0x5CFF6A, 0xFF7A1C]),
    ("ascended", [0xFFF3A0, 0xFFD23A]),
    ("samurai", [0xFFE0EE, 0xF05A96]),
    ("sevens", [0xFFF3B0, 0xE8303A]),
    ("shark", [0x8FE0FF, 0x4E7396]),
    ("swordrain", [0xD6DEEE, 0x3EA8FF]),
    ("volcano", [0xFFE872, 0xE8401C]),
    ("kraken", [0xBE7CF0, 0x8A44C8]),
    ("fireworks", [0xFFB52E, 0xE8408A]),
];

pub fn mix(a: i32, b: i32, t: f32) -> i32 {
    let t = t.clamp(0.0, 1.0);
    let part = |shift: i32| (((a >> shift) & 255) as f32 * (1.0 - t) + ((b >> shift) & 255) as f32 * t + 0.5).floor() as i32;
    (part(16) << 16) | (part(8) << 8) | part(0)
}

pub fn hsv(h: f32, s: f32, v: f32) -> i32 {
    let c = v * s;
    let x = c * (1.0 - ((h * 6.0) % 2.0 - 1.0).abs());
    let m = v - c;
    let (r, g, b) = match ((h * 6.0) as i32) % 6 {
        0 => (c, x, 0.0),
        1 => (x, c, 0.0),
        2 => (0.0, c, x),
        3 => (0.0, x, c),
        4 => (x, 0.0, c),
        _ => (c, 0.0, x),
    };
    let byte = |v: f32| ((v + m) * 255.0 + 0.5).floor() as i32;
    (byte(r) << 16) | (byte(g) << 8) | byte(b)
}

/// Colour at `f` (0..1) between an effect's own two colours, or the chosen colour (lighter towards 0) / rainbow.
pub fn color(defaults: [i32; 2], s: &Settings, f: f32, hue_seed: f32, time: f32) -> i32 {
    if s.color == RAINBOW {
        return hsv((hue_seed * 0.37 + time * 0.08) % 1.0, 0.75, 1.0);
    }
    if is_custom(s.color) {
        let base = s.color & 0xFFFFFF;
        return mix(base, mix(base, 0xFFFFFF, 0.45), 1.0 - f);
    }
    if s.color > 0 {
        let base = PALETTE[s.color as usize - 1];
        return mix(base, mix(base, 0xFFFFFF, 0.45), 1.0 - f);
    }
    mix(defaults[0], defaults[1], f)
}

pub fn aura_defaults(id: &str) -> Option<[i32; 2]> {
    AURAS.iter().find(|a| a.0 == id).map(|a| a.1)
}

pub fn kill_fx_defaults(id: &str) -> Option<[i32; 2]> {
    KILL_FX.iter().find(|a| a.0 == id).map(|a| a.1)
}

/// `AuraEffects.accent(AuraEffects.kind(id), s)`.
pub fn aura_accent(id: &str, s: &Settings) -> Option<i32> {
    aura_defaults(id).map(|d| color(d, s, 0.3, 0.0, 0.0))
}

/// `KillFxEffects.accent(KillFxEffects.kind(id), s)`.
pub fn kill_fx_accent(id: &str, s: &Settings) -> Option<i32> {
    kill_fx_defaults(id).map(|d| color(d, s, 0.7, 0.0, 0.0))
}
