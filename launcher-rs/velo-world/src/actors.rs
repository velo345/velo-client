//! Mirrors `Actors`: monsters (and the map trader), bosses and projectiles.

pub const SLIME: i32 = 0;
pub const BAT: i32 = 1;
pub const SCUTTLER: i32 = 2;
pub const FROST_WISP: i32 = 3;
pub const REVENANT: i32 = 4;
pub const SKELETON: i32 = 5;
pub const IMP: i32 = 6;
pub const STALKER: i32 = 7;
pub const VOID_WISP: i32 = 8;
pub const MAGMA_SLIME: i32 = 9;
pub const CRYPT_SLIME: i32 = 10;
pub const TRADER: i32 = 11;
pub const VILLAGER: i32 = 12;
pub const BANDIT: i32 = 13;
pub const BANDIT_ARCHER: i32 = 14;
pub const VOID_CRYSTAL: i32 = 15;
pub const WARDEN: i32 = 20;
pub const GOLEM: i32 = 21;
pub const HERALD: i32 = 22;

pub const HOP: i32 = 0;
pub const FLY: i32 = 1;
pub const WALK: i32 = 2;
pub const STAND: i32 = 3;
pub const BOSS: i32 = 4;
pub const WANDER: i32 = 5;
pub const FLOAT: i32 = 6;

/// {hp, damage, halfWidth*100, height*100, behaviour, speed*10}
pub fn stats(kind: i32) -> [i32; 6] {
    match kind {
        SLIME => [6, 1, 45, 70, HOP, 30],
        CRYPT_SLIME => [12, 2, 45, 70, HOP, 34],
        MAGMA_SLIME => [18, 3, 50, 75, HOP, 36],
        BAT => [4, 1, 32, 45, FLY, 42],
        FROST_WISP => [7, 1, 30, 50, FLY, 38],
        VOID_WISP => [20, 3, 32, 55, FLY, 46],
        IMP => [14, 2, 34, 70, FLY, 40],
        SCUTTLER => [8, 2, 55, 50, WALK, 52],
        REVENANT => [16, 2, 32, 180, WALK, 30],
        SKELETON => [14, 2, 30, 180, WALK, 26],
        STALKER => [26, 3, 32, 190, WALK, 40],
        TRADER => [999, 0, 34, 185, STAND, 0],
        VILLAGER => [999, 0, 32, 180, WANDER, 14],
        BANDIT => [18, 3, 32, 180, WALK, 46],
        BANDIT_ARCHER => [14, 2, 30, 180, WALK, 28],
        VOID_CRYSTAL => [14, 0, 40, 140, FLOAT, 0],
        WARDEN => [170, 3, 90, 320, BOSS, 22],
        GOLEM => [240, 4, 120, 360, BOSS, 14],
        HERALD => [280, 4, 80, 230, BOSS, 50],
        _ => [5, 1, 40, 60, HOP, 30],
    }
}

pub fn name(kind: i32) -> &'static str {
    match kind {
        WARDEN => "Crypt Warden",
        GOLEM => "Furnace Golem",
        HERALD => "Void Herald",
        TRADER => "Map Trader",
        VILLAGER => "Villager",
        _ => "",
    }
}

#[derive(Debug, Clone, PartialEq)]
pub struct Mob {
    pub id: i32,
    pub kind: i32,
    pub x: f64,
    pub y: f64,
    pub vx: f64,
    pub vy: f64,
    pub hp: i32,
    pub max_hp: i32,
    pub on_ground: bool,
    pub timer: f64,
    pub timer2: f64,
    pub hurt: f64,
    pub anim: f64,
    pub facing: i32,
    /// Bosses: phase (1 or 2), the current move and how long it has run.
    pub phase: i32,
    pub mv: i32,
    pub move_t: f64,
    pub tele: f64,
    /// Network: where the host last said it is.
    pub nx: f64,
    pub ny: f64,
    pub life: f64,
    /// Villagers and bandits stay around their home column (NaN: none).
    pub home: f64,
    /// Golem: seconds its core stays exposed after a slam.
    pub vent: f64,
    /// Which structure (its left edge) spawned it.
    pub timer2_home: f64,
}

impl Mob {
    pub fn new(id: i32, kind: i32, x: f64, y: f64) -> Mob {
        let s = stats(kind);
        Mob {
            id,
            kind,
            x,
            y,
            vx: 0.0,
            vy: 0.0,
            hp: s[0],
            max_hp: s[0],
            on_ground: false,
            timer: 0.0,
            timer2: 0.0,
            hurt: 0.0,
            anim: 0.0,
            facing: 1,
            phase: 1,
            mv: 0,
            move_t: 0.0,
            tele: 0.0,
            nx: x,
            ny: y,
            life: f64::MAX,
            home: f64::NAN,
            vent: 0.0,
            timer2_home: 0.0,
        }
    }

    pub fn half_w(&self) -> f64 {
        stats(self.kind)[2] as f64 / 100.0
    }

    pub fn tall(&self) -> f64 {
        stats(self.kind)[3] as f64 / 100.0
    }

    pub fn damage(&self) -> i32 {
        stats(self.kind)[1] + if self.phase > 1 { 1 } else { 0 }
    }

    pub fn behaviour(&self) -> i32 {
        stats(self.kind)[4]
    }

    pub fn speed(&self) -> f64 {
        stats(self.kind)[5] as f64 / 10.0 * if self.phase > 1 { 1.35 } else { 1.0 }
    }

    pub fn boss(&self) -> bool {
        self.kind >= WARDEN
    }

    pub fn friendly(&self) -> bool {
        self.kind == TRADER || self.kind == VILLAGER
    }
}

pub const ARROW: i32 = 0;
pub const FIREBALL: i32 = 1;
pub const ORB: i32 = 2;
pub const SHARD: i32 = 3;
pub const WAVE: i32 = 4;
pub const PLAYER_ARROW: i32 = 5;
pub const PILLAR: i32 = 6;

#[derive(Debug, Clone, PartialEq)]
pub struct Proj {
    pub kind: i32,
    pub x: f64,
    pub y: f64,
    pub vx: f64,
    pub vy: f64,
    pub gravity: f64,
    pub life: f64,
    pub damage: i32,
    pub hostile: bool,
    pub homing: bool,
    pub age: f64,
}

impl Proj {
    pub fn new(kind: i32, x: f64, y: f64, vx: f64, vy: f64, damage: i32, hostile: bool) -> Proj {
        let life = match kind {
            PILLAR => 0.9,
            WAVE => 1.6,
            ORB => 6.0,
            _ => 4.0,
        };
        let gravity = match kind {
            ARROW | PLAYER_ARROW => 4.0,
            FIREBALL => 16.0,
            SHARD => 14.0,
            _ => 0.0,
        };
        Proj { kind, x, y, vx, vy, gravity, life, damage, hostile, homing: false, age: 0.0 }
    }

    pub fn radius(&self) -> f64 {
        match self.kind {
            PILLAR => 0.6,
            WAVE => 0.5,
            ORB => 0.32,
            FIREBALL => 0.3,
            _ => 0.18,
        }
    }

    /// Pillars and waves are tall: their hit box reaches up this far.
    pub fn reach(&self) -> f64 {
        match self.kind {
            PILLAR => 3.2,
            WAVE => 1.1,
            _ => 0.0,
        }
    }
}
