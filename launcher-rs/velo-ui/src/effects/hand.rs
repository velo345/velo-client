//! The methods of the effect classes the translator leaves out: strings, nulls and the one anonymous class.

pub mod aura {
    use super::super::aura::{self as fx, Kind};
    use super::super::java::{Arr, Out, Settings};

    /// `AuraEffects.kind(id)`
    pub fn kind(id: &str) -> Option<Kind> {
        Some(match id {
            "orbit" => Kind::ORBIT,
            "ember" => Kind::EMBER,
            "frost" => Kind::FROST,
            "void" => Kind::VOID,
            "storm" => Kind::STORM,
            "matrix" => Kind::MATRIX,
            "inferno" => Kind::INFERNO,
            "bloom" => Kind::BLOOM,
            "heartbeat" => Kind::HEART,
            "aurora" => Kind::AURORA,
            "hologram" => Kind::HOLOGRAM,
            "festive" => Kind::FESTIVE,
            "seraph" => Kind::SERAPH,
            "sakura" => Kind::SAKURA,
            "galaxy" => Kind::GALAXY,
            "crystal" => Kind::CRYSTAL,
            "soul" => Kind::SOUL,
            "butterfly" => Kind::BUTTERFLY,
            "bass" => Kind::BASS,
            "firework" => Kind::FIREWORK,
            "dragon" => Kind::DRAGON,
            "ribbon" => Kind::RIBBON,
            "raincloud" => Kind::RAIN,
            "koi" => Kind::KOI,
            "blades" => Kind::BLADES,
            "lantern" => Kind::LANTERN,
            "chrono" => Kind::CHRONO,
            "pyjama" => Kind::PYJAMA,
            "lucky" => Kind::LUCKY,
            "payday" => Kind::PAYDAY,
            "cosmos" => Kind::COSMOS,
            "runes" => Kind::RUNES,
            "toxic" => Kind::TOXIC,
            "stacker" => Kind::STACKER,
            "satellite" => Kind::SATELLITE,
            "dominoes" => Kind::DOMINOES,
            "isles" => Kind::ISLES,
            "bees" => Kind::BEES,
            "coaster" => Kind::COASTER,
            "library" => Kind::LIBRARY,
            "hearts" => Kind::HEARTS,
            "bubbles" => Kind::BUBBLES,
            "reef" => Kind::REEF,
            "blaze" => Kind::BLAZE,
            "snowflakes" => Kind::SNOWFLAKES,
            "gems" => Kind::GEMS,
            "wyrm" => Kind::WYRM,
            "armory" => Kind::ARMORY,
            "monarchs" => Kind::MONARCHS,
            "imperial" => Kind::IMPERIAL,
            "jukebox" => Kind::JUKEBOX,
            "levelup" => Kind::LEVELUP,
            "wildfire" => Kind::WILDFIRE,
            "riptide" => Kind::RIPTIDE,
            "overgrowth" => Kind::OVERGROWTH,
            "voltage" => Kind::VOLTAGE,
            "spiritfire" => Kind::SPIRITFIRE,
            "crescent" => Kind::CRESCENT,
            "cyclone" => Kind::CYCLONE,
            "shade" => Kind::SHADE,
            "frostbite" => Kind::FROSTBITE,
            "starburst" => Kind::STARBURST,
            "blackhole" => Kind::BLACKHOLE,
            "planets" => Kind::PLANETS,
            "nebula" => Kind::NEBULA,
            "nightwing" => Kind::NIGHTWING,
            "jellyfish" => Kind::JELLYFISH,
            "phoenix" => Kind::PHOENIX,
            "glitch" => Kind::GLITCH,
            "sharks" => Kind::SHARKS,
            "arcade" => Kind::ARCADE,
            "tempest" => Kind::TEMPEST,
            _ => return None,
        })
    }

    /// The aura's middle colour (RGB), or -1 for an unknown id.
    pub fn glow_color(aura_id: Option<&str>, s: Option<Settings>, time: f32) -> i32 {
        match aura_id.and_then(kind) {
            Some(k) => fx::color_5_ksfff(k, s.unwrap_or_default(), 0.5, 0.3, time),
            None => -1,
        }
    }

    /// `out` with everything moved up by `dy` (blocks).
    pub struct Raised<'a> {
        out: &'a dyn Out,
        dy: f32,
    }

    pub fn raised(out: &dyn Out, dy: f32) -> Raised<'_> {
        Raised { out, dy }
    }

    impl Out for Raised<'_> {
        fn sprite(&self, x: f32, y: f32, z: f32, size: f32, rgb: i32, alpha: f32, shape: i32) {
            self.out.sprite(x, y + self.dy, z, size, rgb, alpha, shape);
        }
        fn sprite_rot(&self, x: f32, y: f32, z: f32, size: f32, rgb: i32, alpha: f32, shape: i32, rot: f32) {
            self.out.sprite_rot(x, y + self.dy, z, size, rgb, alpha, shape, rot);
        }
        fn beam(&self, x1: f32, y1: f32, z1: f32, x2: f32, y2: f32, z2: f32, width: f32, rgb: i32, alpha: f32) {
            self.out.beam(x1, y1 + self.dy, z1, x2, y2 + self.dy, z2, width, rgb, alpha);
        }
        fn panel(&self, x: f32, y: f32, z: f32, w: f32, h: f32, nx: f32, nz: f32, cell: i32, rgb: i32, alpha: f32) {
            self.out.panel(x, y + self.dy, z, w, h, nx, nz, cell, rgb, alpha);
        }
        fn quad(&self, c: Arr<f32>, cell: i32, rgb: i32, alpha: f32) {
            let q = c.deep_clone();
            let mut i = 1;
            while i < q.len() as i32 {
                q.set(i, q.get(i) + self.dy);
                i += 3;
            }
            self.out.quad(q, cell, rgb, alpha);
        }
    }
}

pub mod killfx {
    use super::super::killfx::{Burst, Kind};
    use std::rc::Rc;

    /// `KillFxEffects.kind(id)`
    pub fn kind(id: &str) -> Option<Kind> {
        Kind::VALUES.into_iter().find(|k| format!("{k:?}").to_lowercase() == id)
    }

    /// The sound event id of an effect.
    pub fn sound(kind: Kind) -> String {
        format!("velo-client:killfx.{}", format!("{kind:?}").to_lowercase())
    }

    impl Burst {
        /// Turns the parts that face the viewer towards (dx, dz) from the victim.
        pub fn facing(self: &Rc<Self>, dx: f64, dz: f64) -> Rc<Burst> {
            let l = (dx * dx + dz * dz).sqrt();
            if l > 1e-4 {
                self.face_x.set((dx / l) as f32);
                self.face_z.set((dz / l) as f32);
            }
            self.clone()
        }
    }
}
