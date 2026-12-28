// Generated from KillFxEffects.java by gate/ui/j2r/J2R.java (gate/ui/effects.sh) - do not edit.
use super::java::*;
pub use super::hand::killfx::*;
use super::aura;

#[derive(Clone, Copy, PartialEq, Eq, Debug, Default)]
pub enum Kind {
    #[default]
    SHATTER,
    ORBITAL,
    BLACKHOLE,
    PHOENIX,
    REAPER,
    GLITCH,
    SUPERNOVA,
    FROSTBITE,
    METEOR,
    TORNADO,
    GRAVE,
    THUNDER,
    SHADOW,
    KATANA,
    JACKPOT,
    VOXELBREAK,
    LINECLEAR,
    CUBEROCKET,
    GG,
    VORTEX,
    NUKE,
    HELLFIRE,
    MANEATER,
    TSUNAMI,
    COMBO,
    BONK,
    ZAPPED,
    ABDUCTED,
    HIGHSCORE,
    ASCENDED,
    SAMURAI,
    SEVENS,
    SHARK,
    SWORDRAIN,
    VOLCANO,
    KRAKEN,
    FIREWORKS,
}
impl Kind {
    pub const VALUES: [Kind; 37] = [Kind::SHATTER, Kind::ORBITAL, Kind::BLACKHOLE, Kind::PHOENIX, Kind::REAPER, Kind::GLITCH, Kind::SUPERNOVA, Kind::FROSTBITE, Kind::METEOR, Kind::TORNADO, Kind::GRAVE, Kind::THUNDER, Kind::SHADOW, Kind::KATANA, Kind::JACKPOT, Kind::VOXELBREAK, Kind::LINECLEAR, Kind::CUBEROCKET, Kind::GG, Kind::VORTEX, Kind::NUKE, Kind::HELLFIRE, Kind::MANEATER, Kind::TSUNAMI, Kind::COMBO, Kind::BONK, Kind::ZAPPED, Kind::ABDUCTED, Kind::HIGHSCORE, Kind::ASCENDED, Kind::SAMURAI, Kind::SEVENS, Kind::SHARK, Kind::SWORDRAIN, Kind::VOLCANO, Kind::KRAKEN, Kind::FIREWORKS, ];
}
pub const TAU: f32 = (((std::f64::consts::PI * 2.0f64)) as f32);

#[derive(Default)]
pub struct P {
    pub x: Var<f32>,
    pub y: Var<f32>,
    pub z: Var<f32>,
    pub vx: Var<f32>,
    pub vy: Var<f32>,
    pub vz: Var<f32>,
    pub age: Var<f32>,
    pub life: Var<f32>,
    pub size: Var<f32>,
    pub rot: Var<f32>,
    pub spin: Var<f32>,
    pub seed: Var<f32>,
    pub role: Var<i32>,
    pub gravity: Var<f32>,
    pub drag: Var<f32>,
    pub bounce: Var<bool>,
    pub tilt: Var<f32>,
    pub hold: Var<f32>,
    pub tone: Var<f32>,
    pub pick: Var<i32>,
}

impl P {
    pub fn new() -> Rc<P> {
        let me = Rc::new(P::default());
        me.init__();
        me
    }
    fn init__(&self) {
    }
}
pub const SHARD_BIT: i32 = (1i32);
pub const SPARK: i32 = (2i32);
pub const SMOKE_PUFF: i32 = (3i32);
pub const EMBER: i32 = (4i32);
pub const INFALL: i32 = (5i32);
pub const FEATHER_BIT: i32 = (6i32);
pub const PIXEL_BIT: i32 = (7i32);
pub const BINARY: i32 = (8i32);
pub const SNOW: i32 = (9i32);
pub const WISP: i32 = (10i32);
pub const CHAIN: i32 = (11i32);
pub const ROCK: i32 = (12i32);
pub const SPIRAL: i32 = (13i32);
pub const DIRT: i32 = (14i32);
pub const FOG: i32 = (15i32);
pub const DARK: i32 = (16i32);
pub const PETAL_BIT: i32 = (17i32);
pub const COIN_BIT: i32 = (18i32);
pub const VOXEL: i32 = (19i32);
pub const PHOENIX_RISE: f32 = 0.45f32;
pub const PHOENIX_GONE: f32 = 2.25f32;
pub const METEOR_HIT: f32 = 0.5f32;
thread_local!(pub static STRIKES: Arr<f32> = Arr::of(vec![0.0f32, 0.22f32, 0.5f32]));
pub const BODY_CUBE: f32 = 0.225f32;
pub const LINE_CELL: f32 = 0.3f32;
thread_local!(pub static LINE_PIECE: Arr<i32> = Arr::of(vec![(0i32), (0i32), (0i32), (1i32), (0i32), (2i32), (1i32), (1i32), (2i32), (2i32), (2i32), (1i32)]));
thread_local!(pub static LINE_COLORS: Arr<i32> = Arr::of(vec![(3528434i32), (16240696i32), (11033840i32)]));
pub const LINE_LAND: f32 = 0.26f32;
pub const LINE_GAP: f32 = 0.2f32;
pub const LINE_CLEAR: f32 = 0.94f32;
pub const LINE_STEP: f32 = 0.26f32;
pub const ROCKET_BURST: f32 = 0.6f32;
pub const ROCKET_TOP: f32 = 2.7f32;
pub const GG_PIXEL: f32 = 0.1f32;
thread_local!(pub static GG_ROWS: Arr<i32> = Arr::of(vec![(15i32), (16i32), (23i32), (17i32), (14i32)]));
pub const VORTEX_POP: f32 = 1.58f32;
pub const VOXELS: i32 = (128i32);

#[derive(Default)]
pub struct Burst {
    pub kind: Var<Kind>,
    pub random: Var<Rc<JRandom>>,
    pub seed: Var<i64>,
    pub particles: Var<Rc<JList<Rc<P>>>>,
    pub time: Var<f32>,
    pub before: Var<f32>,
    pub face_x: Var<f32>,
    pub face_z: Var<f32>,
    pub started: Var<bool>,
    pub voxels: Var<Arr<f32>>,
    pub voxel_colors: Var<Arr<i32>>,
    pub voxel_far: Var<Arr<f32>>,
    pub voxel_order: Var<Arr<i32>>,
    pub voxel_count: Var<i32>,
    pub view_x: Var<f32>,
    pub view_y: Var<f32>,
    pub view_z: Var<f32>,
    pub viewed: Var<bool>,
}

impl Burst {
    pub fn new(mut kind: Kind, mut seed: i64) -> Rc<Burst> {
        let me = Rc::new(Burst::default());
        me.init__(kind, seed);
        me
    }
    fn init__(&self, mut kind: Kind, mut seed: i64) {
self.particles.set(JList::new());
self.face_x.set(0.0f32);
self.face_z.set(1.0f32);
self.voxels.set(Arr::<f32>::new((VOXELS).wrapping_mul((8i32))));
self.voxel_colors.set(Arr::<i32>::new(VOXELS));
self.voxel_far.set(Arr::<f32>::new(VOXELS));
self.voxel_order.set(Arr::<i32>::new(VOXELS));
{ let v__ = kind; self.kind.set(v__.clone()); };
{ let v__ = seed; self.seed.set(v__.clone()); };
{ let v__ = JRandom::new(seed); self.random.set(v__.clone()); };
    }

pub fn kind(&self) -> Kind {
return self.kind.get();
}

pub fn turn(&self, mut dx: f64, mut dz: f64) {
let mut l: f64 = math::sqrt_f64(((dx * dx) + (dz * dz)));
if (l > 1.0E-4f64) {
{ let v__ = (((dx / l)) as f32); self.face_x.set(v__.clone()); };
{ let v__ = (((dz / l)) as f32); self.face_z.set(v__.clone()); };
}
}

pub fn card_10(&self, mut out: &dyn Out, mut x: f32, mut y: f32, mut z: f32, mut w: f32, mut h: f32, mut rot: f32, mut cell: i32, mut rgb: i32, mut alpha: f32) {
let _ = self.card_11(out, x, y, z, w, h, rot, cell, rgb, alpha, false);
}

pub fn card_11(&self, mut out: &dyn Out, mut x: f32, mut y: f32, mut z: f32, mut w: f32, mut h: f32, mut rot: f32, mut cell: i32, mut rgb: i32, mut alpha: f32, mut mirrored: bool) {
let mut rx: f32 = (self.face_z.get() * (((if mirrored { (-1i32) } else { (1i32) })) as f32));
let mut rz: f32 = ((-self.face_x.get()) * (((if mirrored { (-1i32) } else { (1i32) })) as f32));
let mut c: f32 = cos(rot);
let mut sn: f32 = sin(rot);
let mut ux: f32 = (((rx * c) * w) / 2.0f32);
let mut uy: f32 = ((sn * w) / 2.0f32);
let mut uz: f32 = (((rz * c) * w) / 2.0f32);
let mut vx: f32 = ((((-rx) * sn) * h) / 2.0f32);
let mut vy: f32 = ((c * h) / 2.0f32);
let mut vz: f32 = ((((-rz) * sn) * h) / 2.0f32);
let _ = out.quad(Arr::of(vec![((x - ux) + vx), ((y - uy) + vy), ((z - uz) + vz), ((x - ux) - vx), ((y - uy) - vy), ((z - uz) - vz), ((x + ux) - vx), ((y + uy) - vy), ((z + uz) - vz), ((x + ux) + vx), ((y + uy) + vy), ((z + uz) + vz)]), cell, rgb, alpha);
}

pub fn time(&self) -> f32 {
return self.time.get();
}

pub fn done(&self) -> bool {
return ((self.time.get() > (duration(self.kind.get()) + 0.6f32)) || ((self.time.get() > duration(self.kind.get())) && self.particles.get().is_empty()));
}

pub fn rnd(&self, mut min: f32, mut max: f32) -> f32 {
return (min + (self.random.get().next_float() * (max - min)));
}

pub fn at(&self, mut mark: f32) -> bool {
return (((self.before.get() < mark) && (self.time.get() >= mark)) || ((((mark == 0.0f32) && (self.before.get() == 0.0f32)) && (self.time.get() > 0.0f32)) && (!self.started.get())));
}

pub fn add(&self, mut x: f32, mut y: f32, mut z: f32, mut life: f32, mut size: f32, mut role: i32) -> Rc<P> {
let mut p: Rc<P> = P::new();
{ let v__ = x; p.clone().x.set(v__.clone()); };
{ let v__ = y; p.clone().y.set(v__.clone()); };
{ let v__ = z; p.clone().z.set(v__.clone()); };
{ let v__ = life; p.clone().life.set(v__.clone()); };
{ let v__ = size; p.clone().size.set(v__.clone()); };
{ let v__ = role; p.clone().role.set(v__.clone()); };
{ let v__ = self.random.get().next_float(); p.clone().seed.set(v__.clone()); };
if (self.particles.get().size() < (600i32)) {
let _ = self.particles.get().add(p.clone());
}
return p.clone();
}

pub fn color(&self, mut s: Settings, mut f: f32, mut hue: f32) -> i32 {
return aura::color_5_isfff(defaults(self.kind.get()), s, f, hue, self.time.get());
}

pub fn update(&self, mut dt: f32, mut s: Settings) {
if (dt <= 0.0f32) {
return;
}
{ let v__ = self.time.get(); self.before.set(v__.clone()); };
{ let t__ = &self.time; let o__ = t__.get(); let v__ = (o__ + dt); t__.set(v__); };
let _ = self.timeline(s);
{ let v__ = true; self.started.set(v__.clone()); };
{
let mut i: i32 = (self.particles.get().size()).wrapping_sub((1i32));
let mut first__ = true;
'l0: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_sub(1i32); i = v__; };
}
first__ = false;
if !((i >= (0i32))) { break 'l0; }
let mut p: Rc<P> = self.particles.get().get(i);
{ let t__ = &p.clone().age; let o__ = t__.get(); let v__ = (o__ + dt); t__.set(v__); };
if (p.clone().age.get() >= p.clone().life.get()) {
let _ = self.particles.get().remove(i);
continue 'l0;
}
let _ = self.move_(p.clone(), dt);
}
}
}

pub fn move_(&self, mut p: Rc<P>, mut t: f32) {
if (p.clone().role.get() == VOXEL) {
if (p.clone().age.get() < p.clone().hold.get()) {
return;
}
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ - (p.clone().gravity.get() * t)); t__.set(v__); };
{ let t__ = &p.clone().x; let o__ = t__.get(); let v__ = (o__ + (p.clone().vx.get() * t)); t__.set(v__); };
{ let t__ = &p.clone().y; let o__ = t__.get(); let v__ = (o__ + (p.clone().vy.get() * t)); t__.set(v__); };
{ let t__ = &p.clone().z; let o__ = t__.get(); let v__ = (o__ + (p.clone().vz.get() * t)); t__.set(v__); };
if ((p.clone().y.get() <= p.clone().size.get()) && (p.clone().vy.get() < 0.0f32)) {
{ let v__ = p.clone().size.get(); p.clone().y.set(v__.clone()); };
if (p.clone().vy.get() > (-1.4f32)) {
{ let v__ = 0.0f32; p.clone().vy.set(v__.clone()); };
let mut k: f32 = math::max_f32(0.0f32, (1.0f32 - (9.0f32 * t)));
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ * k); t__.set(v__); };
{ let t__ = &p.clone().vz; let o__ = t__.get(); let v__ = (o__ * k); t__.set(v__); };
{ let t__ = &p.clone().spin; let o__ = t__.get(); let v__ = (o__ * k); t__.set(v__); };
let mut flat: f32 = (((math::round_f32((p.clone().tilt.get() / (TAU / 4.0f32)))) as f32) * (TAU / 4.0f32));
{ let t__ = &p.clone().tilt; let o__ = t__.get(); let v__ = (o__ + ((flat - p.clone().tilt.get()) * math::min_f32(1.0f32, (14.0f32 * t)))); t__.set(v__); };
} else {
{ let v__ = ((-p.clone().vy.get()) * 0.42f32); p.clone().vy.set(v__.clone()); };
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ * 0.5f32); t__.set(v__); };
{ let t__ = &p.clone().vz; let o__ = t__.get(); let v__ = (o__ * 0.5f32); t__.set(v__); };
{ let t__ = &p.clone().spin; let o__ = t__.get(); let v__ = (o__ * 0.5f32); t__.set(v__); };
}
} else {
{ let t__ = &p.clone().tilt; let o__ = t__.get(); let v__ = (o__ + ((p.clone().spin.get() * 0.8f32) * t)); t__.set(v__); };
}
{ let t__ = &p.clone().rot; let o__ = t__.get(); let v__ = (o__ + (p.clone().spin.get() * t)); t__.set(v__); };
return;
}
if (p.clone().role.get() == INFALL) {
let mut dx: f32 = (-p.clone().x.get());
let mut dy: f32 = (1.0f32 - p.clone().y.get());
let mut dz: f32 = (-p.clone().z.get());
let mut d: f32 = math::max_f32(0.05f32, ((math::sqrt_f64((((((dx * dx) + (dy * dy)) + (dz * dz))) as f64))) as f32));
if (d < 0.12f32) {
{ let v__ = p.clone().life.get(); p.clone().age.set(v__.clone()); };
return;
}
let mut pull: f32 = ((((if (self.kind.get() == Kind::SUPERNOVA) { (9i32) } else { (5i32) })) as f32) / (0.3f32 + d));
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ + ((((dx / d) * pull) - ((dz / d) * 2.5f32)) * t)); t__.set(v__); };
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ + (((dy / d) * pull) * t)); t__.set(v__); };
{ let t__ = &p.clone().vz; let o__ = t__.get(); let v__ = (o__ + ((((dz / d) * pull) + ((dx / d) * 2.5f32)) * t)); t__.set(v__); };
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ * (1.0f32 - (1.2f32 * t))); t__.set(v__); };
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ * (1.0f32 - (1.2f32 * t))); t__.set(v__); };
{ let t__ = &p.clone().vz; let o__ = t__.get(); let v__ = (o__ * (1.0f32 - (1.2f32 * t))); t__.set(v__); };
}
if (p.clone().role.get() == WISP) {
let mut w: f32 = (2.2f32 * t);
let mut x: f32 = ((p.clone().x.get() * cos(w)) - (p.clone().z.get() * sin(w)));
{ let v__ = ((p.clone().x.get() * sin(w)) + (p.clone().z.get() * cos(w))); p.clone().z.set(v__.clone()); };
{ let v__ = x; p.clone().x.set(v__.clone()); };
}
if (p.clone().role.get() == SPIRAL) {
let mut r: f32 = ((math::sqrt_f64(((((p.clone().x.get() * p.clone().x.get()) + (p.clone().z.get() * p.clone().z.get()))) as f64))) as f32);
let mut a: f32 = (((math::atan2_f64(((p.clone().z.get()) as f64), ((p.clone().x.get()) as f64))) as f32) + (7.0f32 * t));
let mut want: f32 = (0.25f32 + (0.4f32 * p.clone().y.get()));
if (self.time.get() > 1.9f32) {
{ let o__ = want; let v__ = (o__ + ((self.time.get() - 1.9f32) * 4.0f32)); want = v__; };
}
{ let o__ = r; let v__ = (o__ + ((want - r) * math::min_f32(1.0f32, (3.0f32 * t)))); r = v__; };
{ let v__ = (r * cos(a)); p.clone().x.set(v__.clone()); };
{ let v__ = (r * sin(a)); p.clone().z.set(v__.clone()); };
{ let t__ = &p.clone().y; let o__ = t__.get(); let v__ = (o__ + (p.clone().vy.get() * t)); t__.set(v__); };
{ let t__ = &p.clone().rot; let o__ = t__.get(); let v__ = (o__ + (p.clone().spin.get() * t)); t__.set(v__); };
return;
}
if ((p.clone().role.get() == PETAL_BIT) && (p.clone().age.get() > 0.6f32)) {
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ + ((sin(((p.clone().age.get() * 2.3f32) + (p.clone().seed.get() * 20.0f32))) * 0.6f32) * t)); t__.set(v__); };
{ let t__ = &p.clone().vz; let o__ = t__.get(); let v__ = (o__ + ((cos(((p.clone().age.get() * 1.9f32) + (p.clone().seed.get() * 13.0f32))) * 0.6f32) * t)); t__.set(v__); };
}
if ((p.clone().role.get() == SNOW) || (p.clone().role.get() == FEATHER_BIT)) {
{ let v__ = (sin(((p.clone().age.get() * 2.1f32) + (p.clone().seed.get() * 20.0f32))) * 0.25f32); p.clone().vx.set(v__.clone()); };
{ let v__ = (cos(((p.clone().age.get() * 1.7f32) + (p.clone().seed.get() * 13.0f32))) * 0.25f32); p.clone().vz.set(v__.clone()); };
}
if ((p.clone().role.get() == PIXEL_BIT) && (p.clone().age.get() < p.clone().spin.get())) {
return;
}
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ - (p.clone().gravity.get() * t)); t__.set(v__); };
if (p.clone().drag.get() > 0.0f32) {
let mut k: f32 = math::max_f32(0.0f32, (1.0f32 - (p.clone().drag.get() * t)));
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ * k); t__.set(v__); };
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ * k); t__.set(v__); };
{ let t__ = &p.clone().vz; let o__ = t__.get(); let v__ = (o__ * k); t__.set(v__); };
}
{ let t__ = &p.clone().x; let o__ = t__.get(); let v__ = (o__ + (p.clone().vx.get() * t)); t__.set(v__); };
{ let t__ = &p.clone().y; let o__ = t__.get(); let v__ = (o__ + (p.clone().vy.get() * t)); t__.set(v__); };
{ let t__ = &p.clone().z; let o__ = t__.get(); let v__ = (o__ + (p.clone().vz.get() * t)); t__.set(v__); };
if ((p.clone().bounce.get() && (p.clone().y.get() < 0.02f32)) && (p.clone().vy.get() < 0.0f32)) {
{ let v__ = 0.02f32; p.clone().y.set(v__.clone()); };
{ let v__ = ((-p.clone().vy.get()) * 0.35f32); p.clone().vy.set(v__.clone()); };
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ * 0.6f32); t__.set(v__); };
{ let t__ = &p.clone().vz; let o__ = t__.get(); let v__ = (o__ * 0.6f32); t__.set(v__); };
{ let t__ = &p.clone().spin; let o__ = t__.get(); let v__ = (o__ * 0.5f32); t__.set(v__); };
}
if ((((p.clone().role.get() == SHARD_BIT) || (p.clone().role.get() == FEATHER_BIT)) || (p.clone().role.get() == ROCK)) || (p.clone().role.get() == PETAL_BIT)) {
{ let t__ = &p.clone().rot; let o__ = t__.get(); let v__ = (o__ + ((p.clone().spin.get() * t) + (if ((p.clone().role.get() == ROCK) && (p.clone().y.get() > 0.05f32)) { (6.0f32 * t) } else { 0.0f32 }))); t__.set(v__); };
}
}

pub fn timeline(&self, mut s: Settings) {
's1: {
match self.kind.get() {
Kind::SHATTER => {
if self.at(0.0f32) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l2: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (60i32))) { break 'l2; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = self.rnd(0.0f32, 0.3f32);
let mut p: Rc<P> = self.add((r * cos(a)), self.rnd(0.1f32, 1.8f32), (r * sin(a)), self.rnd(1.6f32, 2.3f32), self.rnd(0.1f32, 0.22f32), SHARD_BIT);
let mut v: f32 = self.rnd(1.6f32, 3.8f32);
{ let v__ = (cos(a) * v); p.clone().vx.set(v__.clone()); };
{ let v__ = (sin(a) * v); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(1.0f32, 3.8f32); p.clone().vy.set(v__.clone()); };
{ let v__ = 9.8f32; p.clone().gravity.set(v__.clone()); };
{ let v__ = true; p.clone().bounce.set(v__.clone()); };
{ let v__ = 0.4f32; p.clone().drag.set(v__.clone()); };
{ let v__ = self.rnd((-14.0f32), 14.0f32); p.clone().spin.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
}
}
let _ = self.sparks((30i32), 0.9f32, 3.5f32, 0.9f32);
}
}
Kind::ORBITAL => {
if self.at(0.38f32) {
let _ = self.sparks((50i32), 0.1f32, 6.0f32, 1.3f32);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l3: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (18i32))) { break 'l3; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = self.rnd(0.2f32, 1.4f32);
let mut p: Rc<P> = self.add((r * cos(a)), 0.15f32, (r * sin(a)), self.rnd(1.4f32, 2.2f32), self.rnd(0.35f32, 0.6f32), SMOKE_PUFF);
{ let v__ = self.rnd(0.3f32, 0.8f32); p.clone().vy.set(v__.clone()); };
{ let v__ = (cos(a) * self.rnd(0.3f32, 0.8f32)); p.clone().vx.set(v__.clone()); };
{ let v__ = (sin(a) * self.rnd(0.3f32, 0.8f32)); p.clone().vz.set(v__.clone()); };
{ let v__ = 1.2f32; p.clone().drag.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
}
}
}
if ((self.time.get() > 0.38f32) && (self.time.get() < 1.4f32)) {
let _ = self.embers(s, (30i32), 1.2f32);
}
}
Kind::BLACKHOLE => {
if (self.time.get() < 1.6f32) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l4: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < ((((self.time.get() * 120.0f32)) as i32)).wrapping_sub((((self.before.get() * 120.0f32)) as i32)))) { break 'l4; }
let mut u: f32 = self.rnd((-1.0f32), 1.0f32);
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut rr: f32 = ((math::sqrt_f64((((1.0f32 - (u * u))) as f64))) as f32);
let mut d: f32 = self.rnd(2.2f32, 3.4f32);
let mut p: Rc<P> = self.add(((rr * cos(a)) * d), (1.0f32 + ((u * d) * 0.6f32)), ((rr * sin(a)) * d), 2.0f32, self.rnd(0.04f32, 0.08f32), INFALL);
{ let v__ = (((-rr) * sin(a)) * 1.2f32); p.clone().vx.set(v__.clone()); };
{ let v__ = ((rr * cos(a)) * 1.2f32); p.clone().vz.set(v__.clone()); };
}
}
}
if self.at(1.75f32) {
let _ = self.sparks((40i32), 1.0f32, 5.0f32, 1.2f32);
}
}
Kind::PHOENIX => {
if self.at(0.0f32) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l5: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (30i32))) { break 'l5; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut p: Rc<P> = self.add(self.rnd((-0.2f32), 0.2f32), self.rnd(0.1f32, 0.6f32), self.rnd((-0.2f32), 0.2f32), self.rnd(0.6f32, 1.1f32), self.rnd(0.1f32, 0.2f32), EMBER);
let mut v: f32 = self.rnd(1.0f32, 2.5f32);
{ let v__ = (cos(a) * v); p.clone().vx.set(v__.clone()); };
{ let v__ = (sin(a) * v); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(0.5f32, 2.0f32); p.clone().vy.set(v__.clone()); };
{ let v__ = 2.0f32; p.clone().drag.set(v__.clone()); };
}
}
}
if self.at(PHOENIX_RISE) {
let _ = self.sparks((60i32), 1.3f32, 6.0f32, 1.1f32);
}
if ((self.time.get() > PHOENIX_RISE) && (self.time.get() < PHOENIX_GONE)) {
let mut b: Arr<f32> = Burst::phoenix_at(self.time.get());
let mut n: i32 = ((((self.time.get() * 70.0f32)) as i32)).wrapping_sub((((self.before.get() * 70.0f32)) as i32));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l6: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l6; }
let mut p: Rc<P> = self.add((b.clone().get((0i32)) + self.rnd((-0.9f32), 0.9f32)), (b.clone().get((1i32)) + self.rnd((-0.6f32), 0.3f32)), (b.clone().get((2i32)) + self.rnd((-0.9f32), 0.9f32)), self.rnd(0.6f32, 1.2f32), self.rnd(0.05f32, 0.11f32), EMBER);
{ let v__ = (-self.rnd(0.2f32, 0.9f32)); p.clone().vy.set(v__.clone()); };
{ let v__ = 1.0f32; p.clone().drag.set(v__.clone()); };
}
}
if ((((self.time.get() * 7.0f32)) as i32) != (((self.before.get() * 7.0f32)) as i32)) {
let mut p: Rc<P> = self.add((b.clone().get((0i32)) + self.rnd((-0.8f32), 0.8f32)), b.clone().get((1i32)), (b.clone().get((2i32)) + self.rnd((-0.8f32), 0.8f32)), self.rnd(1.6f32, 2.2f32), self.rnd(0.14f32, 0.2f32), FEATHER_BIT);
{ let v__ = (-0.7f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd((-3.0f32), 3.0f32); p.clone().spin.set(v__.clone()); };
}
}
if self.at(PHOENIX_GONE) {
let mut b: Arr<f32> = Burst::phoenix_at(PHOENIX_GONE);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l7: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (70i32))) { break 'l7; }
let mut u: f32 = self.rnd((-1.0f32), 1.0f32);
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut rr: f32 = ((math::sqrt_f64((((1.0f32 - (u * u))) as f64))) as f32);
let mut p: Rc<P> = self.add(b.clone().get((0i32)), b.clone().get((1i32)), b.clone().get((2i32)), self.rnd(0.7f32, 1.3f32), self.rnd(0.05f32, 0.09f32), SPARK);
let mut v: f32 = self.rnd(2.0f32, 5.0f32);
{ let v__ = ((rr * cos(a)) * v); p.clone().vx.set(v__.clone()); };
{ let v__ = (u * v); p.clone().vy.set(v__.clone()); };
{ let v__ = ((rr * sin(a)) * v); p.clone().vz.set(v__.clone()); };
{ let v__ = 3.0f32; p.clone().gravity.set(v__.clone()); };
{ let v__ = 1.4f32; p.clone().drag.set(v__.clone()); };
}
}
}
}
Kind::REAPER => {
if ((self.time.get() > 0.3f32) && (self.time.get() < 2.2f32)) {
let mut n: i32 = ((((self.time.get() * 18.0f32)) as i32)).wrapping_sub((((self.before.get() * 18.0f32)) as i32));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l8: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l8; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = self.rnd(0.5f32, 1.1f32);
let mut p: Rc<P> = self.add((r * cos(a)), self.rnd(0.0f32, 0.4f32), (r * sin(a)), self.rnd(1.4f32, 2.0f32), self.rnd(0.05f32, 0.09f32), WISP);
{ let v__ = self.rnd(0.8f32, 1.4f32); p.clone().vy.set(v__.clone()); };
}
}
}
if self.at(0.95f32) {
{
let mut c: i32 = (0i32);
let mut first__ = true;
'l9: loop {
if !first__ {
{ let o__ = c; let v__ = (o__).wrapping_add(1i32); c = v__; };
}
first__ = false;
if !((c < (2i32))) { break 'l9; }
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l10: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (7i32))) { break 'l10; }
let mut q: Arr<f32> = Burst::chain_point(c, (((k) as f32) / 7.0f32), 0.95f32);
let mut p: Rc<P> = self.add(q.clone().get((0i32)), q.clone().get((1i32)), q.clone().get((2i32)), self.rnd(0.8f32, 1.2f32), 0.06f32, CHAIN);
{ let v__ = self.rnd((-0.8f32), 0.8f32); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd(0.5f32, 1.5f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd((-0.8f32), 0.8f32); p.clone().vz.set(v__.clone()); };
{ let v__ = 9.0f32; p.clone().gravity.set(v__.clone()); };
{ let v__ = true; p.clone().bounce.set(v__.clone()); };
{ let v__ = ((((c) as f32) * 0.5f32) + (((k) as f32) * 0.4f32)); p.clone().rot.set(v__.clone()); };
}
}
}
}
}
}
Kind::GLITCH => {
if self.at(0.0f32) {
let mut boxes: Arr<Arr<f32>> = Arr::of(vec![Arr::of(vec![(-0.25f32), 0.0f32, (-0.12f32), 0.25f32, 0.75f32, 0.12f32]), Arr::of(vec![(-0.25f32), 0.75f32, (-0.12f32), 0.25f32, 1.5f32, 0.12f32]), Arr::of(vec![(-0.5f32), 0.75f32, (-0.12f32), (-0.25f32), 1.5f32, 0.12f32]), Arr::of(vec![0.25f32, 0.75f32, (-0.12f32), 0.5f32, 1.5f32, 0.12f32]), Arr::of(vec![(-0.25f32), 1.5f32, (-0.25f32), 0.25f32, 2.0f32, 0.25f32])]);
'l11: for mut b in boxes.clone().snapshot() {
{
let mut x: f32 = (b.clone().get((0i32)) + 0.0625f32);
let mut first__ = true;
'l12: loop {
if !first__ {
{ let o__ = x; let v__ = (o__ + 0.125f32); x = v__; };
}
first__ = false;
if !((x < b.clone().get((3i32)))) { break 'l12; }
{
let mut y: f32 = (b.clone().get((1i32)) + 0.0625f32);
let mut first__ = true;
'l13: loop {
if !first__ {
{ let o__ = y; let v__ = (o__ + 0.125f32); y = v__; };
}
first__ = false;
if !((y < b.clone().get((4i32)))) { break 'l13; }
{
let mut z: f32 = (b.clone().get((2i32)) + 0.0625f32);
let mut first__ = true;
'l14: loop {
if !first__ {
{ let o__ = z; let v__ = (o__ + 0.125f32); z = v__; };
}
first__ = false;
if !((z < b.clone().get((5i32)))) { break 'l14; }
if (self.random.get().next_float() > 0.55f32) {
continue 'l14;
}
let mut p: Rc<P> = self.add(x, y, z, self.rnd(1.4f32, 2.1f32), 0.06f32, PIXEL_BIT);
{ let v__ = (((2.1f32 - y) * 0.35f32) + self.rnd(0.0f32, 0.15f32)); p.clone().spin.set(v__.clone()); };
{ let v__ = self.rnd((-0.5f32), 0.5f32); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd(0.6f32, 1.6f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd((-0.5f32), 0.5f32); p.clone().vz.set(v__.clone()); };
{ let t__ = &p.clone().life; let o__ = t__.get(); let v__ = (o__ + p.clone().spin.get()); t__.set(v__); };
}
}
}
}
}
}
}
}
if (self.time.get() < 1.6f32) {
let mut n: i32 = ((((self.time.get() * 26.0f32)) as i32)).wrapping_sub((((self.before.get() * 26.0f32)) as i32));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l15: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l15; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = self.rnd(0.5f32, 1.1f32);
let mut p: Rc<P> = self.add((r * cos(a)), self.rnd(1.8f32, 2.6f32), (r * sin(a)), self.rnd(0.8f32, 1.2f32), 0.1f32, BINARY);
{ let v__ = (-self.rnd(1.5f32, 2.5f32)); p.clone().vy.set(v__.clone()); };
{ let v__ = a; p.clone().rot.set(v__.clone()); };
}
}
}
}
Kind::SUPERNOVA => {
if (self.time.get() < 0.45f32) {
let mut n: i32 = ((((self.time.get() * 220.0f32)) as i32)).wrapping_sub((((self.before.get() * 220.0f32)) as i32));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l16: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l16; }
let mut u: f32 = self.rnd((-1.0f32), 1.0f32);
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut rr: f32 = ((math::sqrt_f64((((1.0f32 - (u * u))) as f64))) as f32);
let mut d: f32 = self.rnd(1.4f32, 2.2f32);
let _ = self.add(((rr * cos(a)) * d), (1.0f32 + ((u * d) * 0.7f32)), ((rr * sin(a)) * d), 0.5f32, self.rnd(0.04f32, 0.07f32), INFALL);
}
}
}
if self.at(0.45f32) {
let _ = self.sparks((70i32), 1.0f32, 7.0f32, 1.6f32);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l17: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (14i32))) { break 'l17; }
let mut u: f32 = self.rnd((-0.6f32), 0.6f32);
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut p: Rc<P> = self.add(0.0f32, 1.0f32, 0.0f32, self.rnd(1.6f32, 2.2f32), self.rnd(0.5f32, 0.9f32), SMOKE_PUFF);
let mut v: f32 = self.rnd(1.2f32, 2.4f32);
{ let v__ = (cos(a) * v); p.clone().vx.set(v__.clone()); };
{ let v__ = (u * v); p.clone().vy.set(v__.clone()); };
{ let v__ = (sin(a) * v); p.clone().vz.set(v__.clone()); };
{ let v__ = 2.0f32; p.clone().drag.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
}
}
}
}
Kind::FROSTBITE => {
if self.at(1.3f32) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l18: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (34i32))) { break 'l18; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = self.rnd(0.1f32, 1.2f32);
let mut p: Rc<P> = self.add((r * cos(a)), self.rnd(0.1f32, 1.8f32), (r * sin(a)), self.rnd(1.2f32, 1.8f32), self.rnd(0.06f32, 0.14f32), SHARD_BIT);
let mut v: f32 = self.rnd(1.5f32, 4.0f32);
{ let v__ = (cos(a) * v); p.clone().vx.set(v__.clone()); };
{ let v__ = (sin(a) * v); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(1.0f32, 3.0f32); p.clone().vy.set(v__.clone()); };
{ let v__ = 9.8f32; p.clone().gravity.set(v__.clone()); };
{ let v__ = true; p.clone().bounce.set(v__.clone()); };
{ let v__ = 0.5f32; p.clone().drag.set(v__.clone()); };
{ let v__ = self.rnd((-12.0f32), 12.0f32); p.clone().spin.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
}
}
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l19: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (10i32))) { break 'l19; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut p: Rc<P> = self.add(self.rnd((-0.4f32), 0.4f32), self.rnd(0.2f32, 1.6f32), self.rnd((-0.4f32), 0.4f32), self.rnd(1.4f32, 2.0f32), self.rnd(0.4f32, 0.7f32), SMOKE_PUFF);
{ let v__ = (cos(a) * self.rnd(0.4f32, 1.0f32)); p.clone().vx.set(v__.clone()); };
{ let v__ = (sin(a) * self.rnd(0.4f32, 1.0f32)); p.clone().vz.set(v__.clone()); };
{ let v__ = 0.2f32; p.clone().vy.set(v__.clone()); };
{ let v__ = 1.5f32; p.clone().drag.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
}
}
let _ = self.sparks((30i32), 1.0f32, 3.0f32, 0.8f32);
}
let mut n: i32 = ((((self.time.get() * 20.0f32)) as i32)).wrapping_sub((((self.before.get() * 20.0f32)) as i32));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l20: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !(((k < n) && (self.time.get() < 2.4f32))) { break 'l20; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = self.rnd(0.0f32, 1.4f32);
let mut p: Rc<P> = self.add((r * cos(a)), self.rnd(2.0f32, 2.6f32), (r * sin(a)), self.rnd(1.8f32, 2.6f32), self.rnd(0.03f32, 0.05f32), SNOW);
{ let v__ = (-self.rnd(0.4f32, 0.7f32)); p.clone().vy.set(v__.clone()); };
}
}
}
Kind::METEOR => {
if (self.time.get() < METEOR_HIT) {
let mut m: Arr<f32> = Burst::meteor_at(self.time.get());
let mut n: i32 = ((((self.time.get() * 90.0f32)) as i32)).wrapping_sub((((self.before.get() * 90.0f32)) as i32));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l21: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l21; }
let mut p: Rc<P> = self.add((m.clone().get((0i32)) + self.rnd((-0.15f32), 0.15f32)), (m.clone().get((1i32)) + self.rnd((-0.15f32), 0.15f32)), (m.clone().get((2i32)) + self.rnd((-0.15f32), 0.15f32)), self.rnd(0.4f32, 0.9f32), self.rnd(0.08f32, 0.16f32), EMBER);
{ let v__ = self.rnd((-0.3f32), 0.3f32); p.clone().vy.set(v__.clone()); };
{ let v__ = 1.0f32; p.clone().drag.set(v__.clone()); };
}
}
if ((((self.time.get() * 30.0f32)) as i32) != (((self.before.get() * 30.0f32)) as i32)) {
let mut p: Rc<P> = self.add(m.clone().get((0i32)), m.clone().get((1i32)), m.clone().get((2i32)), self.rnd(0.9f32, 1.4f32), self.rnd(0.3f32, 0.5f32), DARK);
{ let v__ = 0.2f32; p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
}
}
if self.at(METEOR_HIT) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l22: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (34i32))) { break 'l22; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut p: Rc<P> = self.add(self.rnd((-0.3f32), 0.3f32), 0.3f32, self.rnd((-0.3f32), 0.3f32), self.rnd(1.4f32, 2.1f32), self.rnd(0.06f32, 0.13f32), ROCK);
let mut v: f32 = self.rnd(2.0f32, 5.0f32);
{ let v__ = (cos(a) * v); p.clone().vx.set(v__.clone()); };
{ let v__ = (sin(a) * v); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(2.5f32, 6.0f32); p.clone().vy.set(v__.clone()); };
{ let v__ = 11.0f32; p.clone().gravity.set(v__.clone()); };
{ let v__ = true; p.clone().bounce.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
}
}
let _ = self.sparks((50i32), 0.3f32, 6.0f32, 1.2f32);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l23: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (18i32))) { break 'l23; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut p: Rc<P> = self.add(self.rnd((-0.4f32), 0.4f32), self.rnd(0.2f32, 0.8f32), self.rnd((-0.4f32), 0.4f32), self.rnd(1.5f32, 2.2f32), self.rnd(0.45f32, 0.8f32), DARK);
{ let v__ = (cos(a) * self.rnd(0.6f32, 1.6f32)); p.clone().vx.set(v__.clone()); };
{ let v__ = (sin(a) * self.rnd(0.6f32, 1.6f32)); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(0.5f32, 1.4f32); p.clone().vy.set(v__.clone()); };
{ let v__ = 1.6f32; p.clone().drag.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
}
}
}
}
Kind::TORNADO => {
if (self.time.get() < 2.0f32) {
let mut n: i32 = ((((self.time.get() * 45.0f32)) as i32)).wrapping_sub((((self.before.get() * 45.0f32)) as i32));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l24: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l24; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = self.rnd(0.3f32, 1.1f32);
let mut p: Rc<P> = self.add((r * cos(a)), 0.05f32, (r * sin(a)), self.rnd(1.3f32, 2.0f32), self.rnd(0.04f32, 0.09f32), SPIRAL);
{ let v__ = self.rnd(1.2f32, 2.2f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
{ let v__ = self.rnd((-8.0f32), 8.0f32); p.clone().spin.set(v__.clone()); };
}
}
if ((((self.time.get() * 14.0f32)) as i32) != (((self.before.get() * 14.0f32)) as i32)) {
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut p: Rc<P> = self.add((0.6f32 * cos(a)), 0.1f32, (0.6f32 * sin(a)), self.rnd(1.0f32, 1.5f32), self.rnd(0.35f32, 0.55f32), FOG);
{ let v__ = (cos(a) * 0.8f32); p.clone().vx.set(v__.clone()); };
{ let v__ = (sin(a) * 0.8f32); p.clone().vz.set(v__.clone()); };
{ let v__ = 1.2f32; p.clone().drag.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
}
}
}
Kind::GRAVE => {
if self.at(0.0f32) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l25: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (30i32))) { break 'l25; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut p: Rc<P> = self.add(self.rnd((-0.3f32), 0.3f32), 0.05f32, self.rnd((-0.3f32), 0.3f32), self.rnd(0.8f32, 1.3f32), self.rnd(0.04f32, 0.08f32), DIRT);
let mut v: f32 = self.rnd(0.5f32, 1.8f32);
{ let v__ = (cos(a) * v); p.clone().vx.set(v__.clone()); };
{ let v__ = (sin(a) * v); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(1.5f32, 3.5f32); p.clone().vy.set(v__.clone()); };
{ let v__ = 9.8f32; p.clone().gravity.set(v__.clone()); };
{ let v__ = true; p.clone().bounce.set(v__.clone()); };
}
}
}
if ((self.time.get() < 2.2f32) && ((((self.time.get() * 8.0f32)) as i32) != (((self.before.get() * 8.0f32)) as i32))) {
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = self.rnd(0.3f32, 1.2f32);
let mut p: Rc<P> = self.add((r * cos(a)), 0.1f32, (r * sin(a)), self.rnd(1.6f32, 2.2f32), self.rnd(0.4f32, 0.7f32), FOG);
{ let v__ = self.rnd((-0.2f32), 0.2f32); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd((-0.2f32), 0.2f32); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
}
}
Kind::THUNDER => {
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l26: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (3i32))) { break 'l26; }
if self.at(STRIKES.with(Arr::clone).get(i)) {
let mut g: Arr<f32> = self.strike_at(i);
let _ = self.sparks_at(g.clone().get((0i32)), g.clone().get((1i32)), (26i32), 4.5f32, 0.9f32);
}
}
}
}
Kind::SHADOW => {
if (self.time.get() < 1.7f32) {
let mut n: i32 = ((((self.time.get() * 16.0f32)) as i32)).wrapping_sub((((self.before.get() * 16.0f32)) as i32));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l27: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l27; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = self.rnd(0.0f32, 0.8f32);
let mut p: Rc<P> = self.add((r * cos(a)), self.rnd(0.0f32, 0.5f32), (r * sin(a)), self.rnd(1.2f32, 1.8f32), self.rnd(0.45f32, 0.8f32), DARK);
{ let v__ = self.rnd(0.3f32, 0.8f32); p.clone().vy.set(v__.clone()); };
{ let v__ = (cos(a) * 0.3f32); p.clone().vx.set(v__.clone()); };
{ let v__ = (sin(a) * 0.3f32); p.clone().vz.set(v__.clone()); };
{ let v__ = 0.8f32; p.clone().drag.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
}
}
}
}
Kind::KATANA => {
if self.at(0.34f32) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l28: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (75i32))) { break 'l28; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut p: Rc<P> = self.add(self.rnd((-0.25f32), 0.25f32), self.rnd(0.2f32, 1.8f32), self.rnd((-0.25f32), 0.25f32), self.rnd(1.9f32, 2.5f32), self.rnd(0.06f32, 0.1f32), PETAL_BIT);
let mut v: f32 = self.rnd(1.0f32, 3.2f32);
{ let v__ = (cos(a) * v); p.clone().vx.set(v__.clone()); };
{ let v__ = (sin(a) * v); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(0.5f32, 2.5f32); p.clone().vy.set(v__.clone()); };
{ let v__ = 1.2f32; p.clone().gravity.set(v__.clone()); };
{ let v__ = 1.8f32; p.clone().drag.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
{ let v__ = self.rnd((-6.0f32), 6.0f32); p.clone().spin.set(v__.clone()); };
}
}
}
}
Kind::JACKPOT => {
if ((self.time.get() > 0.3f32) && (self.time.get() < 1.3f32)) {
let mut n: i32 = ((((self.time.get() * 60.0f32)) as i32)).wrapping_sub((((self.before.get() * 60.0f32)) as i32));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l29: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l29; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut p: Rc<P> = self.add(self.rnd((-0.15f32), 0.15f32), 1.2f32, self.rnd((-0.15f32), 0.15f32), self.rnd(1.4f32, 2.0f32), self.rnd(0.09f32, 0.13f32), COIN_BIT);
let mut v: f32 = self.rnd(0.4f32, 1.8f32);
{ let v__ = (cos(a) * v); p.clone().vx.set(v__.clone()); };
{ let v__ = (sin(a) * v); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(3.5f32, 5.5f32); p.clone().vy.set(v__.clone()); };
{ let v__ = 9.8f32; p.clone().gravity.set(v__.clone()); };
{ let v__ = true; p.clone().bounce.set(v__.clone()); };
{ let v__ = self.rnd(8.0f32, 16.0f32); p.clone().spin.set(v__.clone()); };
}
}
}
if self.at(0.3f32) {
let _ = self.sparks((40i32), 1.2f32, 4.0f32, 1.0f32);
}
}
Kind::VOXELBREAK => {
if self.at(0.0f32) {
let _ = self.break_body();
}
}
Kind::LINECLEAR => {
let _ = self.line_clear_crumbs();
}
Kind::CUBEROCKET | Kind::GG | Kind::VORTEX | Kind::HELLFIRE | Kind::ZAPPED | Kind::ABDUCTED | Kind::ASCENDED | Kind::SAMURAI | Kind::SEVENS | Kind::SHARK | Kind::FIREWORKS => {
}
Kind::NUKE => {
if self.at(0.36f32) {
let _ = self.crumbs((16i32), 0.5f32, 5.0f32, 0.09f32);
}
}
Kind::MANEATER => {
if self.at(1.52f32) {
let _ = self.crumbs((7i32), 1.9f32, 3.0f32, 0.08f32);
}
}
Kind::TSUNAMI => {
if self.at(0.74f32) {
let _ = self.crumbs((18i32), 0.6f32, 4.5f32, 0.07f32);
}
}
Kind::COMBO => {
if self.at(0.66f32) {
let _ = self.crumbs((12i32), 1.0f32, 3.0f32, 0.06f32);
}
}
Kind::BONK => {
if self.at(0.38f32) {
let _ = self.crumbs((10i32), 0.1f32, 3.0f32, 0.07f32);
}
}
Kind::HIGHSCORE => {
if self.at(0.66f32) {
let _ = self.crumbs((12i32), 1.0f32, 4.0f32, 0.09f32);
}
}
Kind::SWORDRAIN => {
if self.at(0.8f32) {
let _ = self.crumbs((16i32), 0.1f32, 4.5f32, 0.08f32);
}
}
Kind::VOLCANO => {
if self.at(0.4f32) {
let _ = self.crumbs((12i32), 2.2f32, 4.0f32, 0.08f32);
}
}
Kind::KRAKEN => {
if self.at(0.86f32) {
let _ = self.crumbs((16i32), 0.2f32, 4.5f32, 0.08f32);
}
}
_ => {}
}
}
}

pub fn sparks(&self, mut n: i32, mut y: f32, mut speed: f32, mut life: f32) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l30: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l30; }
let mut u: f32 = self.rnd((-0.4f32), 1.0f32);
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut rr: f32 = ((math::sqrt_f64((((1.0f32 - (u * u))) as f64))) as f32);
let mut p: Rc<P> = self.add(0.0f32, y, 0.0f32, self.rnd((life * 0.6f32), life), self.rnd(0.04f32, 0.08f32), SPARK);
let mut v: f32 = self.rnd((speed * 0.4f32), speed);
{ let v__ = ((rr * cos(a)) * v); p.clone().vx.set(v__.clone()); };
{ let v__ = (u * v); p.clone().vy.set(v__.clone()); };
{ let v__ = ((rr * sin(a)) * v); p.clone().vz.set(v__.clone()); };
{ let v__ = 4.0f32; p.clone().gravity.set(v__.clone()); };
{ let v__ = 1.4f32; p.clone().drag.set(v__.clone()); };
}
}
}

pub fn embers(&self, mut s: Settings, mut per_second: i32, mut radius: f32) {
let mut n: i32 = ((((self.time.get() * ((per_second) as f32))) as i32)).wrapping_sub((((self.before.get() * ((per_second) as f32))) as i32));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l31: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l31; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = self.rnd(0.0f32, radius);
let mut p: Rc<P> = self.add((r * cos(a)), self.rnd(0.0f32, 0.3f32), (r * sin(a)), self.rnd(0.8f32, 1.4f32), self.rnd(0.03f32, 0.06f32), EMBER);
{ let v__ = self.rnd(0.8f32, 1.8f32); p.clone().vy.set(v__.clone()); };
}
}
}

pub fn draw(&self, mut s: Settings, mut out: &dyn Out) {
's32: {
match self.kind.get() {
Kind::SHATTER => {
let _ = self.draw_shatter(s, out);
}
Kind::ORBITAL => {
let _ = self.draw_orbital(s, out);
}
Kind::BLACKHOLE => {
let _ = self.draw_black_hole(s, out);
}
Kind::PHOENIX => {
let _ = self.draw_phoenix(s, out);
}
Kind::REAPER => {
let _ = self.draw_reaper(s, out);
}
Kind::GLITCH => {
let _ = self.draw_glitch(s, out);
}
Kind::SUPERNOVA => {
let _ = self.draw_supernova(s, out);
}
Kind::FROSTBITE => {
let _ = self.draw_frostbite(s, out);
}
Kind::METEOR => {
let _ = self.draw_meteor(s, out);
}
Kind::TORNADO => {
let _ = self.draw_tornado(s, out);
}
Kind::GRAVE => {
let _ = self.draw_grave(s, out);
}
Kind::THUNDER => {
let _ = self.draw_thunder(s, out);
}
Kind::SHADOW => {
let _ = self.draw_shadow(s, out);
}
Kind::KATANA => {
let _ = self.draw_katana(s, out);
}
Kind::JACKPOT => {
let _ = self.draw_jackpot(s, out);
}
Kind::VOXELBREAK => {
}
Kind::LINECLEAR => {
let _ = self.draw_line_clear(s, out);
}
Kind::CUBEROCKET => {
let _ = self.draw_cube_rocket(s, out);
}
Kind::GG => {
let _ = self.draw_gg(s, out);
}
Kind::VORTEX => {
let _ = self.draw_vortex(s, out);
}
Kind::NUKE => {
let _ = self.draw_nuke(s, out);
}
Kind::HELLFIRE => {
let _ = self.draw_hellfire(s, out);
}
Kind::MANEATER => {
let _ = self.draw_maneater(s, out);
}
Kind::TSUNAMI => {
let _ = self.draw_tsunami(s, out);
}
Kind::COMBO => {
let _ = self.draw_combo(s, out);
}
Kind::BONK => {
let _ = self.draw_bonk(s, out);
}
Kind::ZAPPED => {
let _ = self.draw_zapped(s, out);
}
Kind::ABDUCTED => {
let _ = self.draw_abducted(s, out);
}
Kind::HIGHSCORE => {
let _ = self.draw_highscore(s, out);
}
Kind::ASCENDED => {
let _ = self.draw_ascended(s, out);
}
Kind::SAMURAI => {
let _ = self.draw_samurai(s, out);
}
Kind::SEVENS => {
let _ = self.draw_sevens(s, out);
}
Kind::SHARK => {
let _ = self.draw_shark(s, out);
}
Kind::SWORDRAIN => {
let _ = self.draw_swordrain(s, out);
}
Kind::VOLCANO => {
let _ = self.draw_volcano(s, out);
}
Kind::KRAKEN => {
let _ = self.draw_kraken(s, out);
}
Kind::FIREWORKS => {
let _ = self.draw_fireworks(s, out);
}
_ => {}
}
}
'l33: for mut p in self.particles.get().snapshot() {
let _ = self.draw_particle(p.clone(), s, out);
}
let _ = self.draw_voxels(out);
}

pub fn draw_particle(&self, mut p: Rc<P>, mut s: Settings, mut out: &dyn Out) {
let mut f: f32 = (p.clone().age.get() / p.clone().life.get());
let mut fade: f32 = clamp01(math::min_f32((p.clone().age.get() * 8.0f32), ((p.clone().life.get() - p.clone().age.get()) * 2.5f32)));
's34: {
match p.clone().role.get() {
SHARD_BIT => {
let mut c: i32 = self.color(s, (p.clone().seed.get() * 0.8f32), p.clone().seed.get());
let _ = out.sprite(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), (p.clone().size.get() * 1.8f32), c, (fade * 0.18f32), aura::GLOW);
let _ = out.sprite_rot(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), p.clone().size.get(), aura::mix(c, (16777215i32), 0.2f32), fade, (aura::SHARD | aura::UPRIGHT), p.clone().rot.get());
}
SPARK => {
let mut c: i32 = aura::mix((16777215i32), self.color(s, (0.4f32 + (0.6f32 * f)), p.clone().seed.get()), math::min_f32(1.0f32, (p.clone().age.get() * 4.0f32)));
let _ = out.beam(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), (p.clone().x.get() - (p.clone().vx.get() * 0.05f32)), (p.clone().y.get() - (p.clone().vy.get() * 0.05f32)), (p.clone().z.get() - (p.clone().vz.get() * 0.05f32)), (p.clone().size.get() * 0.7f32), c, ((1.0f32 - f) * 0.6f32));
let _ = out.sprite(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), (p.clone().size.get() * (1.0f32 - (0.5f32 * f))), c, (1.0f32 - f), aura::SPARKLE);
}
SMOKE_PUFF => {
let mut c: i32 = (if (self.kind.get() == Kind::ORBITAL) { aura::mix(self.color(s, 0.6f32, p.clone().seed.get()), (1710622i32), 0.8f32) } else { (if (self.kind.get() == Kind::FROSTBITE) { aura::mix(self.color(s, 0.0f32, p.clone().seed.get()), (16777215i32), 0.5f32) } else { self.color(s, (0.4f32 + (0.6f32 * f)), p.clone().seed.get()) }) });
let mut alpha: f32 = (if (self.kind.get() == Kind::ORBITAL) { 0.55f32 } else { 0.3f32 });
let _ = out.sprite_rot(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), (p.clone().size.get() * (0.6f32 + (0.8f32 * f))), c, ((fade * alpha) * (1.0f32 - f)), aura::SMOKE, (p.clone().rot.get() + (p.clone().age.get() * 0.5f32)));
}
EMBER => {
let mut c: i32 = self.color(s, math::min_f32(1.0f32, (f * 1.3f32)), p.clone().seed.get());
let _ = out.sprite(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), (p.clone().size.get() * (1.0f32 - (0.5f32 * f))), c, (((math::pow_f64((((1.0f32 - f)) as f64), 1.2f64)) as f32) * (0.7f32 + (0.3f32 * sin(((p.clone().age.get() * 30.0f32) + (p.clone().seed.get() * 40.0f32)))))), aura::GLOW);
}
INFALL => {
let mut c: i32 = self.color(s, (0.3f32 + (0.5f32 * p.clone().seed.get())), p.clone().seed.get());
let mut a: f32 = clamp01((p.clone().age.get() * 5.0f32));
let _ = out.beam(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), (p.clone().x.get() - (p.clone().vx.get() * 0.06f32)), (p.clone().y.get() - (p.clone().vy.get() * 0.06f32)), (p.clone().z.get() - (p.clone().vz.get() * 0.06f32)), (p.clone().size.get() * 0.8f32), c, (a * 0.55f32));
let _ = out.sprite(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), p.clone().size.get(), aura::mix(c, (16777215i32), 0.3f32), a, aura::GLOW);
}
FEATHER_BIT => {
let _ = self.card_10(out, p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), p.clone().size.get(), (p.clone().size.get() * 2.0f32), p.clone().rot.get(), aura::cell(aura::FEATHER), self.color(s, 0.3f32, p.clone().seed.get()), fade);
}
PIXEL_BIT => {
let mut going: bool = (p.clone().age.get() >= p.clone().spin.get());
let mut g: f32 = (if going { ((p.clone().age.get() - p.clone().spin.get()) / (p.clone().life.get() - p.clone().spin.get())) } else { 0.0f32 });
let mut jx: f32 = (if (going && ((((((p.clone().age.get() * 20.0f32) + (p.clone().seed.get() * 7.0f32))) as i32)).wrapping_rem((3i32)) == (0i32))) { 0.04f32 } else { 0.0f32 });
let mut a: f32 = (if going { (1.0f32 - g) } else { 1.0f32 });
let mut split: f32 = (0.025f32 + (0.04f32 * g));
let mut c0: i32 = self.color(s, 0.0f32, p.clone().seed.get());
let mut c1: i32 = self.color(s, 1.0f32, p.clone().seed.get());
let _ = out.sprite(((p.clone().x.get() + jx) - split), p.clone().y.get(), p.clone().z.get(), p.clone().size.get(), c0, (a * 0.7f32), aura::PIXEL);
let _ = out.sprite(((p.clone().x.get() + jx) + split), p.clone().y.get(), p.clone().z.get(), p.clone().size.get(), c1, (a * 0.7f32), aura::PIXEL);
let _ = out.sprite((p.clone().x.get() + jx), p.clone().y.get(), p.clone().z.get(), (p.clone().size.get() * 0.8f32), (16777215i32), (a * (if going { 0.5f32 } else { 0.85f32 })), aura::PIXEL);
}
BINARY => {
let mut g: i32 = (((((p.clone().seed.get() * 2.0f32) + (p.clone().age.get() * 8.0f32))) as i32)).wrapping_rem((2i32));
let mut nx: f32 = cos(p.clone().rot.get());
let mut nz: f32 = sin(p.clone().rot.get());
let _ = out.panel(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), 0.14f32, 0.14f32, nx, nz, (aura::CELL_GLYPH).wrapping_add(g), self.color(s, p.clone().seed.get(), p.clone().seed.get()), (fade * 0.9f32));
let _ = out.panel(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), 0.14f32, 0.14f32, (-nz), nx, (aura::CELL_GLYPH).wrapping_add(g), self.color(s, p.clone().seed.get(), p.clone().seed.get()), (fade * 0.7f32));
}
SNOW => {
let _ = out.sprite(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), p.clone().size.get(), self.color(s, 0.1f32, p.clone().seed.get()), (fade * 0.9f32), (if (p.clone().seed.get() < 0.4f32) { aura::STAR } else { aura::GLOW }));
}
WISP => {
let _ = out.sprite(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), (p.clone().size.get() * (1.0f32 - (0.4f32 * f))), self.color(s, (0.3f32 + (0.6f32 * f)), p.clone().seed.get()), (fade * (0.6f32 + (0.4f32 * sin(((p.clone().age.get() * 12.0f32) + (p.clone().seed.get() * 30.0f32)))))), aura::GLOW);
}
CHAIN => {
let _ = out.sprite_rot(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), p.clone().size.get(), self.color(s, 0.6f32, 0.0f32), (fade * 0.9f32), (aura::HALO | aura::UPRIGHT), p.clone().rot.get());
}
ROCK => {
let mut c: i32 = aura::mix(aura::mix(self.color(s, 0.5f32, p.clone().seed.get()), (16777215i32), 0.2f32), (2761760i32), clamp01((p.clone().age.get() * 1.4f32)));
let _ = out.sprite_rot(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), p.clone().size.get(), c, fade, aura::PIXEL, p.clone().rot.get());
if (p.clone().age.get() < 0.5f32) {
let _ = out.sprite(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), (p.clone().size.get() * 2.5f32), self.color(s, 0.8f32, p.clone().seed.get()), (0.4f32 * (1.0f32 - (p.clone().age.get() * 2.0f32))), aura::GLOW);
}
}
SPIRAL => {
let _ = out.sprite_rot(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), p.clone().size.get(), aura::mix(self.color(s, 0.6f32, p.clone().seed.get()), (5918792i32), 0.4f32), fade, aura::PIXEL, p.clone().rot.get());
}
DIRT => {
let _ = out.sprite_rot(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), p.clone().size.get(), (4864038i32), fade, aura::PIXEL, p.clone().rot.get());
}
FOG => {
let _ = out.sprite_rot(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), (p.clone().size.get() * (0.7f32 + (0.6f32 * f))), aura::mix(self.color(s, 0.0f32, p.clone().seed.get()), (16777215i32), 0.3f32), ((fade * 0.22f32) * (1.0f32 - f)), aura::SMOKE, (p.clone().rot.get() + (p.clone().age.get() * 0.3f32)));
}
DARK => {
let _ = out.sprite_rot(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), (p.clone().size.get() * (0.6f32 + (0.7f32 * f))), aura::mix(self.color(s, 0.0f32, p.clone().seed.get()), (0i32), (if (self.kind.get() == Kind::METEOR) { 0.75f32 } else { 0.3f32 })), ((fade * 0.65f32) * (1.0f32 - (f * 0.7f32))), aura::SMOKE, (p.clone().rot.get() + (p.clone().age.get() * 0.4f32)));
}
PETAL_BIT => {
let _ = out.sprite_rot(p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), p.clone().size.get(), self.color(s, (0.3f32 + (0.7f32 * p.clone().seed.get())), p.clone().seed.get()), fade, (aura::PETAL | aura::UPRIGHT), p.clone().rot.get());
}
COIN_BIT => {
let mut flip: f32 = math::abs_f32(cos((p.clone().age.get() * p.clone().spin.get())));
let mut c: i32 = aura::mix(self.color(s, 1.0f32, p.clone().seed.get()), self.color(s, 0.0f32, p.clone().seed.get()), (flip * 0.5f32));
let _ = self.card_10(out, p.clone().x.get(), p.clone().y.get(), p.clone().z.get(), ((p.clone().size.get() * 2.0f32) * math::max_f32(0.12f32, flip)), (p.clone().size.get() * 2.0f32), 0.0f32, aura::cell(aura::COIN), c, fade);
}
VOXEL => {
if Burst::shows(p.clone().age.get(), p.clone().life.get(), 0.3f32) {
let mut k: f32 = (if (p.clone().age.get() < p.clone().hold.get()) { (ease((p.clone().age.get() / p.clone().hold.get())) * 0.14f32) } else { 0.0f32 });
let mut c: i32 = (if (self.kind.get() == Kind::LINECLEAR) { self.piece_color(s, p.clone().pick.get()) } else { self.color(s, p.clone().tone.get(), p.clone().seed.get()) });
{ c = aura::mix(c, (16777215i32), (if (p.clone().hold.get() > 0.0f32) { (clamp01((1.0f32 - (math::abs_f32((p.clone().age.get() - p.clone().hold.get())) * 7.0f32))) * 0.85f32) } else { 0.0f32 })); };
let mut half: f32 = (p.clone().size.get() * (if (p.clone().age.get() > (p.clone().life.get() - 0.3f32)) { 0.8f32 } else { 1.0f32 }));
let _ = self.voxel(out, (p.clone().x.get() * (1.0f32 - k)), (0.9f32 + ((p.clone().y.get() - 0.9f32) * (1.0f32 - k))), (p.clone().z.get() * (1.0f32 - k)), half, half, half, p.clone().rot.get(), p.clone().tilt.get(), c);
}
}
_ => {
}
}
}
}

pub fn ring(&self, mut out: &dyn Out, mut y: f32, mut t0: f32, mut length: f32, mut r0: f32, mut r1: f32, mut rgb: i32, mut alpha: f32) {
if ((self.time.get() < t0) || (self.time.get() > (t0 + length))) {
return;
}
let mut f: f32 = ((self.time.get() - t0) / length);
let mut r: f32 = (r0 + ((r1 - r0) * ease_out(f)));
let _ = out.sprite(0.0f32, y, 0.0f32, (r / 0.74f32), rgb, (alpha * ((math::pow_f64((((1.0f32 - f)) as f64), 1.3f64)) as f32)), (aura::HALO | aura::FLAT));
}

pub fn flash(&self, mut out: &dyn Out, mut y: f32, mut t0: f32, mut length: f32, mut size: f32, mut rgb: i32, mut alpha: f32) {
let mut a: f32 = fade_after(self.time.get(), t0, length);
if (a > 0.0f32) {
let _ = out.sprite(0.0f32, y, 0.0f32, (size * (0.6f32 + (0.4f32 * (1.0f32 - a)))), rgb, (alpha * a), aura::GLOW);
}
}

pub fn draw_shatter(&self, mut s: Settings, mut out: &dyn Out) {
let _ = self.flash(out, 0.9f32, 0.0f32, 0.35f32, 2.4f32, aura::mix(self.color(s, 0.2f32, 0.0f32), (16777215i32), 0.5f32), 1.0f32);
let mut b: f32 = fade_after(self.time.get(), 0.0f32, 0.45f32);
if (b > 0.0f32) {
let _ = out.sprite_rot(0.0f32, 0.9f32, 0.0f32, (2.2f32 * (1.2f32 - b)), aura::mix(self.color(s, 0.0f32, 0.0f32), (16777215i32), 0.5f32), b, aura::BURST, (self.time.get() * 2.0f32));
}
let _ = self.ring(out, 0.05f32, 0.0f32, 0.5f32, 0.2f32, 3.2f32, self.color(s, 0.4f32, 0.0f32), 0.95f32);
let _ = self.ring(out, 0.9f32, 0.02f32, 0.4f32, 0.2f32, 2.4f32, self.color(s, 0.0f32, 0.0f32), 0.7f32);
let mut g: f32 = fade_after(self.time.get(), 0.0f32, 1.4f32);
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, 1.6f32, self.color(s, 0.8f32, 0.0f32), (0.35f32 * g), aura::DISC);
}

pub fn draw_orbital(&self, mut s: Settings, mut out: &dyn Out) {
let mut c0: i32 = self.color(s, 0.0f32, 0.0f32);
let mut c1: i32 = self.color(s, 1.0f32, 0.0f32);
let mut strike: f32 = 0.38f32;
if (self.time.get() < strike) {
let mut f: f32 = (self.time.get() / strike);
let mut r: f32 = (1.6f32 - (1.1f32 * ease(f)));
let mut blink: f32 = (if (((((self.time.get() * 16.0f32)) as i32)).wrapping_rem((2i32)) == (0i32)) { 1.0f32 } else { 0.5f32 });
let _ = out.sprite(0.0f32, 0.05f32, 0.0f32, (r / 0.74f32), c1, (0.9f32 * blink), (aura::HALO | aura::FLAT));
let mut spin: f32 = (self.time.get() * 4.0f32);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l35: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (4i32))) { break 'l35; }
let mut a: f32 = (spin + ((((k) as f32) * TAU) / 4.0f32));
let _ = out.beam(((r + 0.1f32) * cos(a)), 0.05f32, ((r + 0.1f32) * sin(a)), ((r + 0.45f32) * cos(a)), 0.05f32, ((r + 0.45f32) * sin(a)), 0.06f32, c1, (0.9f32 * blink));
}
}
let _ = out.beam(0.0f32, 40.0f32, 0.0f32, 0.0f32, 0.05f32, 0.0f32, (0.05f32 + (0.1f32 * f)), c1, (0.25f32 + (0.5f32 * f)));
return;
}
let mut t: f32 = (self.time.get() - strike);
let mut beam: f32 = fade_after(t, 0.0f32, 0.9f32);
if (beam > 0.0f32) {
let mut wob: f32 = (1.0f32 + (0.08f32 * sin((t * 60.0f32))));
let _ = out.beam(0.0f32, 48.0f32, 0.0f32, 0.0f32, 0.0f32, 0.0f32, ((2.2f32 * beam) * wob), c1, (0.45f32 * beam));
let _ = out.beam(0.0f32, 48.0f32, 0.0f32, 0.0f32, 0.0f32, 0.0f32, ((0.9f32 * beam) * wob), aura::mix(c1, c0, 0.5f32), (0.8f32 * beam));
let _ = out.beam(0.0f32, 48.0f32, 0.0f32, 0.0f32, 0.0f32, 0.0f32, (0.35f32 * beam), (16777215i32), beam);
}
let _ = self.flash(out, 0.3f32, strike, 0.35f32, 3.2f32, aura::mix(c1, (16777215i32), 0.5f32), 1.0f32);
let _ = self.ring(out, 0.05f32, strike, 0.6f32, 0.3f32, 4.2f32, aura::mix(c1, (16777215i32), 0.3f32), 1.0f32);
let _ = self.ring(out, 0.06f32, (strike + 0.12f32), 0.7f32, 0.2f32, 3.0f32, c1, 0.7f32);
let mut scorch: f32 = (if (t < 0.1f32) { (t / 0.1f32) } else { fade_after(t, 0.6f32, 1.4f32) });
let _ = out.sprite_rot(0.0f32, 0.035f32, 0.0f32, 1.7f32, aura::mix(c1, (16756832i32), 0.3f32), scorch, (aura::CRACKS | aura::FLAT), 0.7f32);
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, 1.5f32, c1, (0.4f32 * scorch), aura::DISC);
}

pub fn draw_black_hole(&self, mut s: Settings, mut out: &dyn Out) {
let mut grow: f32 = ease((self.time.get() / 0.3f32));
let mut collapse: f32 = (if (self.time.get() < 1.6f32) { 1.0f32 } else { (1.0f32 - ease(((self.time.get() - 1.6f32) / 0.15f32))) });
let mut r: f32 = ((0.55f32 * grow) * collapse);
let mut rim: i32 = self.color(s, 0.5f32, 0.0f32);
if (r > 0.01f32) {
let _ = out.sprite(0.0f32, 1.0f32, 0.0f32, (r * 3.2f32), self.color(s, 1.0f32, 0.0f32), 0.5f32, aura::GLOW);
let _ = out.sprite_rot(0.0f32, 1.0f32, 0.0f32, ((r * 1.4f32) / 0.74f32), aura::mix(rim, (16777215i32), 0.3f32), 0.9f32, (aura::HALO | aura::UPRIGHT), (self.time.get() * 0.5f32));
let _ = out.sprite(0.0f32, 1.0f32, 0.0f32, (r * 1.25f32), (328200i32), 0.97f32, aura::GLOW);
let _ = out.sprite(0.0f32, 1.0f32, 0.0f32, (r * 1.0f32), (0i32), 1.0f32, aura::GLOW);
let mut n: i32 = (48i32);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l36: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l36; }
let mut th: f32 = (((((k) as f32) * TAU) / ((n) as f32)) + (self.time.get() * ((((6i32)).wrapping_add((k).wrapping_rem((3i32)))) as f32)));
let mut rr: f32 = (r * (1.8f32 + ((0.5f32 * ((((k).wrapping_mul((7i32))).wrapping_rem((5i32))) as f32)) / 4.0f32)));
let mut x: f32 = (rr * cos(th));
let mut z: f32 = (rr * sin(th));
let mut y: f32 = (1.0f32 - (z * 0.35f32));
let mut x2: f32 = (rr * cos((th - 0.25f32)));
let mut z2: f32 = (rr * sin((th - 0.25f32)));
let mut c: i32 = self.color(s, (((((k).wrapping_mul((3i32))).wrapping_rem((7i32))) as f32) / 6.0f32), (((k) as f32) / ((n) as f32)));
let _ = out.beam(x, y, (z * 0.94f32), x2, (1.0f32 - (z2 * 0.35f32)), (z2 * 0.94f32), 0.05f32, c, 0.85f32);
}
}
}
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, 2.2f32, self.color(s, 1.0f32, 0.0f32), ((0.3f32 * grow) * collapse), aura::DISC);
let _ = self.flash(out, 1.0f32, 1.75f32, 0.35f32, 2.6f32, aura::mix(rim, (16777215i32), 0.6f32), 1.0f32);
let mut b: f32 = fade_after(self.time.get(), 1.75f32, 0.5f32);
if (b > 0.0f32) {
let _ = out.sprite_rot(0.0f32, 1.0f32, 0.0f32, (1.8f32 * (1.3f32 - b)), aura::mix(rim, (16777215i32), 0.4f32), b, aura::BURST, self.time.get());
}
let _ = self.ring(out, 1.0f32, 1.75f32, 0.5f32, 0.2f32, 3.0f32, rim, 0.9f32);
let _ = self.ring(out, 0.05f32, 1.78f32, 0.6f32, 0.2f32, 3.5f32, rim, 0.7f32);
}

pub fn phoenix_at(mut t: f32) -> Arr<f32> {
let mut rise: f32 = ease_out(((t - PHOENIX_RISE) / (PHOENIX_GONE - PHOENIX_RISE)));
return Arr::of(vec![(0.12f32 * sin((t * 2.5f32))), (1.3f32 + (rise * 3.4f32)), (0.12f32 * cos((t * 2.1f32)))]);
}

pub fn phoenix_wing(&self, mut out: &dyn Out, mut root: Arr<f32>, mut w: Arr<f32>, mut h: Arr<f32>, mut span: f32, mut len: f32, mut rgb: i32, mut alpha: f32) {
let mut tx: f32 = ((w.clone().get((0i32)) * span) * 2.0f32);
let mut ty: f32 = ((w.clone().get((1i32)) * span) * 2.0f32);
let mut tz: f32 = ((w.clone().get((2i32)) * span) * 2.0f32);
let mut ax: f32 = (root.clone().get((0i32)) + ((h.clone().get((0i32)) * 0.65f32) * len));
let mut ay: f32 = (root.clone().get((1i32)) + ((h.clone().get((1i32)) * 0.65f32) * len));
let mut az: f32 = (root.clone().get((2i32)) + ((h.clone().get((2i32)) * 0.65f32) * len));
let mut bx: f32 = (root.clone().get((0i32)) - ((h.clone().get((0i32)) * 1.35f32) * len));
let mut by: f32 = (root.clone().get((1i32)) - ((h.clone().get((1i32)) * 1.35f32) * len));
let mut bz: f32 = (root.clone().get((2i32)) - ((h.clone().get((2i32)) * 1.35f32) * len));
let _ = out.quad(Arr::of(vec![ax, ay, az, bx, by, bz, (bx + tx), (by + ty), (bz + tz), (ax + tx), (ay + ty), (az + tz)]), aura::cell(aura::BIRD_WING), rgb, alpha);
}

pub fn draw_phoenix(&self, mut s: Settings, mut out: &dyn Out) {
let mut hot: i32 = aura::mix(self.color(s, 0.0f32, 0.0f32), (16777215i32), 0.35f32);
let _ = self.ring(out, 0.05f32, 0.0f32, 0.6f32, 0.2f32, 2.6f32, self.color(s, 0.6f32, 0.0f32), 0.9f32);
let mut ground: f32 = (if (self.time.get() < 0.15f32) { (self.time.get() / 0.15f32) } else { fade_after(self.time.get(), 0.7f32, 1.2f32) });
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l37: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (16i32))) { break 'l37; }
let mut a: f32 = ((((k) as f32) * TAU) / 16.0f32);
let mut h: f32 = ((0.2f32 + (0.09f32 * sin(((self.time.get() * 14.0f32) + (((k).wrapping_mul((2i32))) as f32))))) * ground);
let _ = out.sprite((0.75f32 * cos(a)), (h * 0.8f32), (0.75f32 * sin(a)), h, self.color(s, (0.3f32 + (0.4f32 * ((((k).wrapping_rem((3i32))) as f32) / 2.0f32))), (((k) as f32) / 16.0f32)), (0.9f32 * ground), (aura::FLAME | aura::UPRIGHT));
}
}
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, 1.8f32, self.color(s, 0.8f32, 0.0f32), (0.45f32 * ground), aura::DISC);
let mut column: f32 = (if (self.time.get() < PHOENIX_RISE) { ease_out((self.time.get() / PHOENIX_RISE)) } else { fade_after(self.time.get(), PHOENIX_RISE, 0.35f32) });
if (column > 0.0f32) {
let mut height: f32 = (2.8f32 * (if (self.time.get() < PHOENIX_RISE) { column } else { 1.0f32 }));
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l38: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (34i32))) { break 'l38; }
let mut f: f32 = (((i) as f32) / 34.0f32);
let mut a: f32 = ((f * 11.0f32) + (self.time.get() * 9.0f32));
let mut r: f32 = (0.5f32 * (1.0f32 - (f * 0.45f32)));
let mut flick: f32 = (0.85f32 + (0.15f32 * sin(((self.time.get() * 25.0f32) + (((i).wrapping_mul((3i32))) as f32)))));
let _ = out.sprite((r * cos(a)), (f * height), (r * sin(a)), ((0.32f32 * (1.0f32 - (f * 0.4f32))) * flick), self.color(s, (0.2f32 + (0.6f32 * f)), f), (0.9f32 * column), (aura::FLAME | aura::UPRIGHT));
}
}
let _ = out.beam(0.0f32, 0.0f32, 0.0f32, 0.0f32, height, 0.0f32, 1.4f32, self.color(s, 0.5f32, 0.0f32), (0.35f32 * column));
let _ = out.beam(0.0f32, 0.0f32, 0.0f32, 0.0f32, (height * 0.9f32), 0.0f32, 0.45f32, hot, (0.8f32 * column));
}
let _ = self.flash(out, 1.4f32, PHOENIX_RISE, 0.35f32, 3.0f32, hot, 1.0f32);
if (self.time.get() < PHOENIX_RISE) {
return;
}
let mut alpha: f32 = (if (self.time.get() < PHOENIX_GONE) { clamp01(((self.time.get() - PHOENIX_RISE) * 8.0f32)) } else { fade_after(self.time.get(), PHOENIX_GONE, 0.12f32) });
if (alpha <= 0.0f32) {
return;
}
let mut b: Arr<f32> = Burst::phoenix_at(self.time.get());
let mut yaw: f32 = (self.time.get() * 0.9f32);
let mut sx: f32 = cos(yaw);
let mut sz: f32 = sin(yaw);
let _ = out.sprite(b.clone().get((0i32)), b.clone().get((1i32)), b.clone().get((2i32)), 2.4f32, self.color(s, 0.7f32, 0.0f32), (0.3f32 * alpha), aura::GLOW);
let mut beat: f32 = (self.time.get() * 8.5f32);
let mut flap: f32 = (0.25f32 + ((0.6f32 * sin(beat)) * (if (sin(beat) > 0.0f32) { 0.8f32 } else { 1.1f32 })));
let mut span: f32 = 1.25f32;
let mut len: f32 = 0.75f32;
let mut root: Arr<f32> = Arr::of(vec![b.clone().get((0i32)), (b.clone().get((1i32)) + 0.15f32), b.clone().get((2i32))]);
{
let mut side: i32 = (-1i32);
let mut first__ = true;
'l39: loop {
if !first__ {
{ let o__ = side; let v__ = (o__).wrapping_add((2i32)); side = v__; };
}
first__ = false;
if !((side <= (1i32))) { break 'l39; }
let mut w: Arr<f32> = Arr::of(vec![((sx * ((side) as f32)) * cos(flap)), sin(flap), ((sz * ((side) as f32)) * cos(flap))]);
let mut dot: f32 = w.clone().get((1i32));
let mut h: Arr<f32> = Arr::of(vec![((-w.clone().get((0i32))) * dot), (1.0f32 - (w.clone().get((1i32)) * dot)), ((-w.clone().get((2i32))) * dot)]);
let mut hl: f32 = ((math::sqrt_f64((((((h.clone().get((0i32)) * h.clone().get((0i32))) + (h.clone().get((1i32)) * h.clone().get((1i32)))) + (h.clone().get((2i32)) * h.clone().get((2i32))))) as f64))) as f32);
{ let a__ = h.clone(); let i__ = (0i32); let o__ = a__.get(i__); let v__ = (o__ / hl); a__.set(i__, v__); };
{ let a__ = h.clone(); let i__ = (1i32); let o__ = a__.get(i__); let v__ = (o__ / hl); a__.set(i__, v__); };
{ let a__ = h.clone(); let i__ = (2i32); let o__ = a__.get(i__); let v__ = (o__ / hl); a__.set(i__, v__); };
let _ = self.phoenix_wing(out, root.clone(), w.clone(), h.clone(), (span * 1.08f32), (len * 1.12f32), self.color(s, 0.85f32, 0.0f32), (0.35f32 * alpha));
let _ = self.phoenix_wing(out, root.clone(), w.clone(), h.clone(), span, len, self.color(s, 0.4f32, 0.0f32), (0.95f32 * alpha));
let _ = self.phoenix_wing(out, root.clone(), w.clone(), h.clone(), (span * 0.9f32), (len * 0.85f32), hot, (0.35f32 * alpha));
{
let mut k: i32 = (2i32);
let mut first__ = true;
'l40: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k <= (7i32))) { break 'l40; }
let mut f: f32 = (((k) as f32) / 7.0f32);
let mut px: f32 = ((root.clone().get((0i32)) + ((((w.clone().get((0i32)) * span) * 2.0f32) * f) * 0.92f32)) + ((h.clone().get((0i32)) * 0.18f32) * len));
let mut py: f32 = ((root.clone().get((1i32)) + ((((w.clone().get((1i32)) * span) * 2.0f32) * f) * 0.92f32)) + ((h.clone().get((1i32)) * 0.18f32) * len));
let mut pz: f32 = ((root.clone().get((2i32)) + ((((w.clone().get((2i32)) * span) * 2.0f32) * f) * 0.92f32)) + ((h.clone().get((2i32)) * 0.18f32) * len));
let mut flick: f32 = (0.8f32 + (0.2f32 * sin((((self.time.get() * 22.0f32) + (((k).wrapping_mul((3i32))) as f32)) + ((side) as f32)))));
let _ = out.sprite(px, (py + 0.06f32), pz, ((0.14f32 - (0.05f32 * f)) * flick), self.color(s, (0.15f32 + (0.4f32 * f)), 0.0f32), (0.75f32 * alpha), (aura::FLAME | aura::UPRIGHT));
}
}
}
}
{
let mut k: i32 = (-1i32);
let mut first__ = true;
'l41: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k <= (1i32))) { break 'l41; }
let mut prev: Arr<f32> = Arr::of(vec![b.clone().get((0i32)), (b.clone().get((1i32)) - 0.35f32), b.clone().get((2i32))]);
{
let mut j: i32 = (1i32);
let mut first__ = true;
'l42: loop {
if !first__ {
{ let o__ = j; let v__ = (o__).wrapping_add(1i32); j = v__; };
}
first__ = false;
if !((j <= (10i32))) { break 'l42; }
let mut f: f32 = (((j) as f32) / 10.0f32);
let mut spread: f32 = ((((k) as f32) * 0.07f32) * ((j) as f32));
let mut sway: f32 = ((0.05f32 * ((j) as f32)) * sin((((self.time.get() * 4.0f32) + (((j) as f32) * 0.45f32)) + (((k) as f32) * 1.3f32))));
let mut q: Arr<f32> = Arr::of(vec![(b.clone().get((0i32)) + (sx * (spread + sway))), ((b.clone().get((1i32)) - 0.35f32) - (((j) as f32) * 0.16f32)), (b.clone().get((2i32)) + (sz * (spread + sway)))]);
let _ = out.beam(prev.clone().get((0i32)), prev.clone().get((1i32)), prev.clone().get((2i32)), q.clone().get((0i32)), q.clone().get((1i32)), q.clone().get((2i32)), (0.55f32 * (1.0f32 - (f * 0.5f32))), self.color(s, (0.55f32 + (0.35f32 * f)), 0.0f32), (0.22f32 * alpha));
let _ = out.beam(prev.clone().get((0i32)), prev.clone().get((1i32)), prev.clone().get((2i32)), q.clone().get((0i32)), q.clone().get((1i32)), q.clone().get((2i32)), (0.2f32 * (1.0f32 - (f * 0.55f32))), aura::mix(self.color(s, (0.25f32 + (0.5f32 * f)), 0.0f32), (16777215i32), 0.25f32), (0.8f32 * alpha));
if ((j).wrapping_rem((3i32)) == (0i32)) {
let _ = out.sprite(q.clone().get((0i32)), q.clone().get((1i32)), q.clone().get((2i32)), 0.14f32, self.color(s, (0.3f32 + (0.4f32 * f)), 0.0f32), (0.7f32 * alpha), (aura::FLAME | aura::UPRIGHT));
}
{ prev = q.clone(); };
}
}
let _ = self.card_10(out, prev.clone().get((0i32)), (prev.clone().get((1i32)) - 0.22f32), prev.clone().get((2i32)), 0.26f32, 0.5f32, (((std::f64::consts::PI) as f32) + (((k) as f32) * 0.25f32)), aura::cell(aura::FEATHER), self.color(s, 0.5f32, 0.0f32), (0.95f32 * alpha));
let _ = out.sprite(prev.clone().get((0i32)), (prev.clone().get((1i32)) - 0.32f32), prev.clone().get((2i32)), 0.1f32, hot, (0.9f32 * alpha), aura::GLOW);
}
}
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l43: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (5i32))) { break 'l43; }
let mut f: f32 = (((k) as f32) / 4.0f32);
let _ = out.sprite(b.clone().get((0i32)), ((b.clone().get((1i32)) + 0.3f32) - (f * 0.75f32)), b.clone().get((2i32)), (0.5f32 - (0.2f32 * f)), self.color(s, (0.2f32 + (0.3f32 * f)), 0.0f32), (0.75f32 * alpha), aura::GLOW);
}
}
let _ = out.beam(b.clone().get((0i32)), (b.clone().get((1i32)) - 0.45f32), b.clone().get((2i32)), b.clone().get((0i32)), (b.clone().get((1i32)) + 0.35f32), b.clone().get((2i32)), 0.3f32, self.color(s, 0.25f32, 0.0f32), (0.8f32 * alpha));
let _ = out.beam(b.clone().get((0i32)), (b.clone().get((1i32)) - 0.4f32), b.clone().get((2i32)), b.clone().get((0i32)), (b.clone().get((1i32)) + 0.32f32), b.clone().get((2i32)), 0.14f32, hot, alpha);
let mut hy: f32 = (b.clone().get((1i32)) + 0.62f32);
let _ = out.sprite(b.clone().get((0i32)), hy, b.clone().get((2i32)), 0.45f32, self.color(s, 0.3f32, 0.0f32), (0.45f32 * alpha), aura::GLOW);
let _ = self.card_10(out, b.clone().get((0i32)), (hy + 0.05f32), b.clone().get((2i32)), 0.32f32, 0.42f32, 0.0f32, aura::cell(aura::FLAME), aura::mix(self.color(s, 0.1f32, 0.0f32), (16777215i32), 0.3f32), alpha);
{
let mut side: i32 = (-1i32);
let mut first__ = true;
'l44: loop {
if !first__ {
{ let o__ = side; let v__ = (o__).wrapping_add((2i32)); side = v__; };
}
first__ = false;
if !((side <= (1i32))) { break 'l44; }
let _ = out.sprite(((b.clone().get((0i32)) + ((self.face_z.get() * ((side) as f32)) * 0.06f32)) + (self.face_x.get() * 0.12f32)), hy, ((b.clone().get((2i32)) - ((self.face_x.get() * ((side) as f32)) * 0.06f32)) + (self.face_z.get() * 0.12f32)), 0.035f32, (16777215i32), alpha, aura::SPARKLE);
}
}
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l45: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (3i32))) { break 'l45; }
let mut lift: f32 = (0.18f32 + (0.1f32 * ((k) as f32)));
let mut wave: f32 = (0.05f32 * sin(((self.time.get() * 9.0f32) + ((k) as f32))));
let mut tip: Arr<f32> = Arr::of(vec![((b.clone().get((0i32)) - (self.face_x.get() * (0.3f32 + (0.08f32 * ((k) as f32))))) + (wave * self.face_z.get())), (hy + lift), ((b.clone().get((2i32)) - (self.face_z.get() * (0.3f32 + (0.08f32 * ((k) as f32))))) - (wave * self.face_x.get()))]);
let _ = out.beam(b.clone().get((0i32)), (hy + 0.1f32), b.clone().get((2i32)), tip.clone().get((0i32)), tip.clone().get((1i32)), tip.clone().get((2i32)), (0.07f32 - (0.015f32 * ((k) as f32))), self.color(s, (0.3f32 + (0.2f32 * ((k) as f32))), 0.0f32), (0.85f32 * alpha));
let _ = out.sprite(tip.clone().get((0i32)), tip.clone().get((1i32)), tip.clone().get((2i32)), 0.08f32, self.color(s, (0.4f32 + (0.2f32 * ((k) as f32))), 0.0f32), (0.8f32 * alpha), (aura::FLAME | aura::UPRIGHT));
}
}
}

pub fn chain_point(mut c: i32, mut f: f32, mut t: f32) -> Arr<f32> {
let mut a: f32 = (if (c == (0i32)) { 0.6f32 } else { (0.6f32 + ((std::f64::consts::PI) as f32)) });
let mut soul: Arr<f32> = Burst::soul_at(t);
let mut gx: f32 = (1.1f32 * cos(a));
let mut gz: f32 = (1.1f32 * sin(a));
let mut sag: f32 = (0.25f32 * sin((((std::f64::consts::PI) as f32) * f)));
return Arr::of(vec![(gx + ((soul.clone().get((0i32)) - gx) * f)), ((0.02f32 + ((soul.clone().get((1i32)) - 0.02f32) * f)) - sag), (gz + ((soul.clone().get((2i32)) - gz) * f))]);
}

pub fn soul_at(mut t: f32) -> Arr<f32> {
let mut rise: f32 = (if (t < 0.95f32) { (ease(((t - 0.25f32) / 0.7f32)) * 0.5f32) } else { (0.5f32 + (ease_out(((t - 0.95f32) / 1.5f32)) * 2.6f32)) });
return Arr::of(vec![(0.12f32 * sin((t * 5.0f32))), (1.0f32 + math::max_f32(0.0f32, rise)), 0.0f32]);
}

pub fn draw_reaper(&self, mut s: Settings, mut out: &dyn Out) {
let mut c0: i32 = self.color(s, 0.0f32, 0.0f32);
let mut c1: i32 = self.color(s, 1.0f32, 0.0f32);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l46: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (2i32))) { break 'l46; }
let mut t0: f32 = (((k) as f32) * 0.13f32);
let mut f: f32 = ((self.time.get() - t0) / 0.3f32);
if ((f >= 0.0f32) && (f <= 1.0f32)) {
let mut rot: f32 = ((if (k == (0i32)) { (-1.4f32) } else { 1.4f32 }) + ((if (k == (0i32)) { 2.6f32 } else { (-2.6f32) }) * ease_out(f)));
let _ = out.sprite_rot(0.0f32, 1.0f32, 0.0f32, 1.75f32, aura::mix(c0, (16777215i32), 0.4f32), ((1.0f32 - f) * 1.0f32), (aura::SLASH | aura::UPRIGHT), rot);
let _ = out.sprite_rot(0.0f32, 1.0f32, 0.0f32, 1.95f32, c1, ((1.0f32 - f) * 0.6f32), (aura::SLASH | aura::UPRIGHT), (rot - 0.1f32));
}
}
}
let _ = self.flash(out, 1.0f32, 0.05f32, 0.3f32, 1.6f32, c1, 0.8f32);
let mut g: f32 = (clamp01((self.time.get() * 4.0f32)) * fade_after(self.time.get(), 1.6f32, 1.0f32));
let _ = out.sprite(0.0f32, 0.04f32, 0.0f32, (1.2f32 / 0.74f32), c1, (0.8f32 * g), (aura::HALO | aura::FLAT));
let _ = out.sprite(0.0f32, 0.045f32, 0.0f32, (0.75f32 / 0.74f32), c0, (0.6f32 * g), (aura::HALO | aura::FLAT));
let _ = out.sprite_rot(0.0f32, 0.035f32, 0.0f32, 1.4f32, aura::mix(c1, (662034i32), 0.4f32), (0.7f32 * g), (aura::CRACKS | aura::FLAT), (self.time.get() * 0.3f32));
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, 1.6f32, c1, (0.3f32 * g), aura::DISC);
if (self.time.get() < 0.25f32) {
return;
}
let mut soul: Arr<f32> = Burst::soul_at(self.time.get());
let mut a: f32 = (if (self.time.get() < 2.1f32) { clamp01(((self.time.get() - 0.25f32) * 4.0f32)) } else { fade_after(self.time.get(), 2.1f32, 0.5f32) });
if (self.time.get() < 0.95f32) {
{
let mut c: i32 = (0i32);
let mut first__ = true;
'l47: loop {
if !first__ {
{ let o__ = c; let v__ = (o__).wrapping_add(1i32); c = v__; };
}
first__ = false;
if !((c < (2i32))) { break 'l47; }
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l48: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (7i32))) { break 'l48; }
let mut q: Arr<f32> = Burst::chain_point(c, ((((k) as f32) + 0.5f32) / 7.0f32), self.time.get());
let _ = out.sprite_rot(q.clone().get((0i32)), q.clone().get((1i32)), q.clone().get((2i32)), 0.06f32, aura::mix(c1, (16777215i32), 0.2f32), 0.9f32, (aura::HALO | aura::UPRIGHT), ((((c) as f32) * 0.5f32) + (((k) as f32) * 0.4f32)));
}
}
}
}
}
{
let mut k: i32 = (1i32);
let mut first__ = true;
'l49: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k <= (6i32))) { break 'l49; }
let mut q: Arr<f32> = Burst::soul_at((self.time.get() - (((k) as f32) * 0.05f32)));
let _ = out.sprite_rot(q.clone().get((0i32)), (q.clone().get((1i32)) - 0.15f32), q.clone().get((2i32)), (0.25f32 + (((k) as f32) * 0.04f32)), c1, ((0.25f32 * a) * (1.0f32 - (((k) as f32) / 7.0f32))), aura::SMOKE, (((k) as f32) + self.time.get()));
}
}
let _ = out.sprite(soul.clone().get((0i32)), soul.clone().get((1i32)), soul.clone().get((2i32)), 0.85f32, c1, (0.35f32 * a), aura::GLOW);
let _ = out.sprite_rot(soul.clone().get((0i32)), soul.clone().get((1i32)), soul.clone().get((2i32)), 0.55f32, aura::mix(c0, (16777215i32), 0.3f32), (0.95f32 * a), (aura::GHOST | aura::UPRIGHT), (0.15f32 * sin((self.time.get() * 4.0f32))));
}

pub fn draw_glitch(&self, mut s: Settings, mut out: &dyn Out) {
let mut c0: i32 = self.color(s, 0.0f32, 0.0f32);
let mut c1: i32 = self.color(s, 1.0f32, 0.0f32);
let _ = self.flash(out, 1.0f32, 0.0f32, 0.12f32, 1.4f32, (16777215i32), 0.8f32);
let mut bars: Rc<JRandom> = JRandom::new(((self.seed.get()).wrapping_mul((31i64))).wrapping_add((((self.time.get() * 16.0f32)) as i64)));
let mut on: f32 = (if (self.time.get() < 1.2f32) { 1.0f32 } else { fade_after(self.time.get(), 1.2f32, 0.6f32) });
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l50: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (6i32))) { break 'l50; }
let mut y: f32 = (bars.clone().next_float() * 2.2f32);
let mut a: f32 = (bars.clone().next_float() * TAU);
let mut len: f32 = (0.4f32 + (bars.clone().next_float() * 0.9f32));
let mut x0: f32 = (cos(a) * 0.6f32);
let mut z0: f32 = (sin(a) * 0.6f32);
let _ = out.beam((x0 - (sin(a) * len)), y, (z0 + (cos(a) * len)), (x0 + (sin(a) * len)), y, (z0 - (cos(a) * len)), 0.05f32, (if ((k).wrapping_rem((2i32)) == (0i32)) { c0 } else { c1 }), (0.8f32 * on));
}
}
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l51: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (2i32))) { break 'l51; }
let mut f: f32 = (((self.time.get() * 1.4f32) + (((k) as f32) * 0.5f32)) % 1.0f32);
let _ = out.sprite(0.0f32, (f * 2.2f32), 0.0f32, (0.7f32 / 0.74f32), (if (k == (0i32)) { c0 } else { c1 }), ((((math::sin_f64((std::f64::consts::PI * ((f) as f64)))) as f32) * 0.8f32) * on), (aura::HALO | aura::FLAT));
}
}
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, 1.4f32, c0, (0.25f32 * on), aura::DISC);
}

pub fn draw_supernova(&self, mut s: Settings, mut out: &dyn Out) {
let mut boom: f32 = 0.45f32;
if (self.time.get() < boom) {
let mut f: f32 = (self.time.get() / boom);
let mut pulse: f32 = (0.85f32 + (0.15f32 * sin((self.time.get() * 50.0f32))));
let _ = out.sprite(0.0f32, 1.0f32, 0.0f32, ((0.7f32 - (0.45f32 * f)) * pulse), aura::mix(self.color(s, 0.2f32, 0.0f32), (16777215i32), (0.3f32 + (0.6f32 * f))), 1.0f32, aura::GLOW);
let _ = out.sprite(0.0f32, 1.0f32, 0.0f32, (1.4f32 * (1.0f32 - (0.5f32 * f))), self.color(s, 0.6f32, 0.0f32), 0.4f32, aura::GLOW);
let _ = out.sprite_rot(0.0f32, 1.0f32, 0.0f32, (0.5f32 + (0.3f32 * f)), (16777215i32), (0.6f32 * f), aura::SPARKLE, (self.time.get() * 3.0f32));
return;
}
let mut t: f32 = (self.time.get() - boom);
let _ = self.flash(out, 1.0f32, boom, 0.5f32, 4.5f32, (16777215i32), 1.0f32);
let mut b: f32 = fade_after(t, 0.0f32, 1.0f32);
if (b > 0.0f32) {
let _ = out.sprite_rot(0.0f32, 1.0f32, 0.0f32, (3.6f32 * ease_out((t / 0.4f32))), aura::mix(self.color(s, 0.1f32, 0.0f32), (16777215i32), 0.4f32), b, aura::BURST, (t * 0.6f32));
}
let mut rays: Rc<JRandom> = JRandom::new(self.seed.get());
let mut reach: f32 = (ease_out((t / 0.7f32)) * 4.5f32);
let mut ra: f32 = (if (t < 0.15f32) { 1.0f32 } else { fade_after(t, 0.15f32, 0.9f32) });
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l52: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !(((k < (36i32)) && (ra > 0.0f32))) { break 'l52; }
let mut u: f32 = ((rays.clone().next_float() * 2.0f32) - 1.0f32);
let mut a: f32 = (rays.clone().next_float() * TAU);
let mut rr: f32 = ((math::sqrt_f64((((1.0f32 - (u * u))) as f64))) as f32);
let mut len: f32 = (reach * (0.6f32 + (0.4f32 * rays.clone().next_float())));
let mut dx: f32 = (rr * cos(a));
let mut dz: f32 = (rr * sin(a));
let _ = out.beam(((dx * len) * 0.3f32), (1.0f32 + ((u * len) * 0.3f32)), ((dz * len) * 0.3f32), (dx * len), (1.0f32 + (u * len)), (dz * len), 0.08f32, self.color(s, rays.clone().next_float(), ((k) as f32)), (0.8f32 * ra));
}
}
let _ = self.ring(out, 1.0f32, boom, 0.8f32, 0.3f32, 4.5f32, self.color(s, 0.3f32, 0.0f32), 1.0f32);
let _ = self.ring(out, 0.05f32, (boom + 0.1f32), 0.9f32, 0.3f32, 5.0f32, self.color(s, 0.7f32, 0.0f32), 0.8f32);
if (t < 0.7f32) {
let mut f: f32 = (t / 0.7f32);
let _ = out.sprite_rot(0.0f32, 1.0f32, 0.0f32, ((0.3f32 + (3.5f32 * ease_out(f))) / 0.74f32), self.color(s, 0.5f32, 0.0f32), (0.7f32 * (1.0f32 - f)), (aura::HALO | aura::UPRIGHT), t);
}
let mut rem: f32 = (if (t < 0.3f32) { 1.0f32 } else { fade_after(t, 0.3f32, 1.8f32) });
let _ = out.sprite(0.0f32, 1.0f32, 0.0f32, 0.8f32, self.color(s, 0.9f32, 0.0f32), (0.6f32 * rem), aura::GLOW);
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, 3.0f32, self.color(s, 0.8f32, 0.0f32), (0.35f32 * rem), aura::DISC);
}

pub fn draw_frostbite(&self, mut s: Settings, mut out: &dyn Out) {
let mut c0: i32 = self.color(s, 0.0f32, 0.0f32);
let mut c1: i32 = self.color(s, 1.0f32, 0.0f32);
let mut shatter: f32 = 1.3f32;
let mut frost: f32 = (if (self.time.get() < 1.6f32) { ease_out((self.time.get() / 0.4f32)) } else { fade_after(self.time.get(), 1.6f32, 0.8f32) });
let _ = out.sprite_rot(0.0f32, 0.035f32, 0.0f32, (1.9f32 * frost), aura::mix(c0, c1, 0.3f32), (0.85f32 * frost), (aura::CRACKS | aura::FLAT), 1.3f32);
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (2.2f32 * frost), c1, (0.35f32 * frost), aura::DISC);
if (self.time.get() < shatter) {
let mut spikes: Rc<JRandom> = JRandom::new(self.seed.get());
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l53: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (14i32))) { break 'l53; }
let mut a: f32 = (spikes.clone().next_float() * TAU);
let mut r: f32 = (0.45f32 + (spikes.clone().next_float() * 0.85f32));
let mut delay: f32 = (spikes.clone().next_float() * 0.15f32);
let mut full: f32 = (0.45f32 + (spikes.clone().next_float() * 0.45f32));
let mut g: f32 = clamp01(((self.time.get() - delay) / 0.18f32));
let mut h: f32 = (full * (if (g < 1.0f32) { (ease_out(g) * 1.15f32) } else { (1.0f32 + (0.15f32 * ((math::exp_f64(((((-((self.time.get() - delay) - 0.18f32)) * 12.0f32)) as f64))) as f32))) }));
if (h > 0.01f32) {
let _ = out.sprite_rot((r * cos(a)), (h * 0.95f32), (r * sin(a)), h, aura::mix(c0, c1, spikes.clone().next_float()), 0.95f32, (aura::SHARD | aura::UPRIGHT), ((spikes.clone().next_float() - 0.5f32) * 0.5f32));
}
}
}
let mut tomb: f32 = clamp01(((self.time.get() - 0.15f32) * 5.0f32));
if (tomb > 0.0f32) {
let _ = out.sprite(0.0f32, 1.0f32, 0.0f32, (1.3f32 * (0.8f32 + (0.2f32 * tomb))), aura::mix(c0, c1, 0.4f32), (0.5f32 * tomb), (aura::SHARD | aura::UPRIGHT));
let _ = out.sprite(0.0f32, 1.0f32, 0.0f32, 1.6f32, c1, (0.2f32 * tomb), aura::GLOW);
}
}
let _ = self.flash(out, 1.0f32, shatter, 0.3f32, 2.4f32, aura::mix(c0, (16777215i32), 0.5f32), 1.0f32);
let _ = self.ring(out, 0.05f32, shatter, 0.5f32, 0.3f32, 3.0f32, c1, 0.9f32);
let _ = self.ring(out, 1.0f32, shatter, 0.45f32, 0.2f32, 2.2f32, c0, 0.7f32);
}

pub fn meteor_at(mut t: f32) -> Arr<f32> {
let mut f: f32 = ((math::pow_f64(((clamp01((t / METEOR_HIT))) as f64), 1.4f64)) as f32);
return Arr::of(vec![((-5.0f32) + (5.0f32 * f)), (10.0f32 - (9.8f32 * f)), ((-2.5f32) + (2.5f32 * f))]);
}

pub fn strike_at(&self, mut i: i32) -> Arr<f32> {
if (i == (0i32)) {
return Arr::of(vec![0.0f32, 0.0f32]);
}
let mut r: Rc<JRandom> = JRandom::new(((self.seed.get()).wrapping_mul((13i64))).wrapping_add(((i) as i64)));
let mut a: f32 = (r.clone().next_float() * TAU);
let mut d: f32 = (0.9f32 + (r.clone().next_float() * 0.6f32));
return Arr::of(vec![(d * cos(a)), (d * sin(a))]);
}

pub fn sparks_at(&self, mut x: f32, mut z: f32, mut n: i32, mut speed: f32, mut life: f32) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l54: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l54; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut p: Rc<P> = self.add(x, 0.1f32, z, self.rnd((life * 0.6f32), life), self.rnd(0.04f32, 0.07f32), SPARK);
let mut v: f32 = self.rnd((speed * 0.4f32), speed);
{ let v__ = ((cos(a) * v) * 0.7f32); p.clone().vx.set(v__.clone()); };
{ let v__ = (self.rnd(0.4f32, 1.0f32) * v); p.clone().vy.set(v__.clone()); };
{ let v__ = ((sin(a) * v) * 0.7f32); p.clone().vz.set(v__.clone()); };
{ let v__ = 6.0f32; p.clone().gravity.set(v__.clone()); };
{ let v__ = 1.2f32; p.clone().drag.set(v__.clone()); };
}
}
}

pub fn draw_meteor(&self, mut s: Settings, mut out: &dyn Out) {
let mut c0: i32 = self.color(s, 0.0f32, 0.0f32);
let mut c1: i32 = self.color(s, 1.0f32, 0.0f32);
if (self.time.get() < METEOR_HIT) {
let mut m: Arr<f32> = Burst::meteor_at(self.time.get());
let mut back: Arr<f32> = Burst::meteor_at(math::max_f32(0.0f32, (self.time.get() - 0.12f32)));
let mut dx: f32 = (m.clone().get((0i32)) - back.clone().get((0i32)));
let mut dy: f32 = (m.clone().get((1i32)) - back.clone().get((1i32)));
let mut dz: f32 = (m.clone().get((2i32)) - back.clone().get((2i32)));
let mut l: f32 = math::max_f32(1.0E-4f32, ((math::sqrt_f64((((((dx * dx) + (dy * dy)) + (dz * dz))) as f64))) as f32));
let mut tx: f32 = (m.clone().get((0i32)) - ((dx / l) * 2.6f32));
let mut ty: f32 = (m.clone().get((1i32)) - ((dy / l) * 2.6f32));
let mut tz: f32 = (m.clone().get((2i32)) - ((dz / l) * 2.6f32));
let _ = out.beam(m.clone().get((0i32)), m.clone().get((1i32)), m.clone().get((2i32)), tx, ty, tz, 0.9f32, c1, 0.45f32);
let _ = out.beam(m.clone().get((0i32)), m.clone().get((1i32)), m.clone().get((2i32)), (m.clone().get((0i32)) - ((dx / l) * 1.4f32)), (m.clone().get((1i32)) - ((dy / l) * 1.4f32)), (m.clone().get((2i32)) - ((dz / l) * 1.4f32)), 0.4f32, c0, 0.8f32);
let _ = out.sprite(m.clone().get((0i32)), m.clone().get((1i32)), m.clone().get((2i32)), 1.1f32, c1, 0.55f32, aura::GLOW);
let _ = out.sprite(m.clone().get((0i32)), m.clone().get((1i32)), m.clone().get((2i32)), 0.45f32, aura::mix(c0, (16777215i32), 0.5f32), 1.0f32, aura::GLOW);
let _ = out.sprite_rot(m.clone().get((0i32)), m.clone().get((1i32)), m.clone().get((2i32)), 0.28f32, (2760216i32), 0.9f32, aura::PIXEL, (self.time.get() * 9.0f32));
let mut f: f32 = (self.time.get() / METEOR_HIT);
let _ = out.sprite(0.0f32, 0.04f32, 0.0f32, (0.6f32 + (1.4f32 * f)), c1, ((0.5f32 * f) * f), aura::DISC);
return;
}
let mut t: f32 = (self.time.get() - METEOR_HIT);
let _ = self.flash(out, 0.6f32, METEOR_HIT, 0.4f32, 4.0f32, aura::mix(c0, (16777215i32), 0.5f32), 1.0f32);
let mut fire: f32 = fade_after(t, 0.0f32, 0.8f32);
if (fire > 0.0f32) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l55: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (5i32))) { break 'l55; }
let mut a: f32 = (((((k) as f32) * TAU) / 5.0f32) + 0.4f32);
let mut r: f32 = (0.5f32 * ease_out((t / 0.3f32)));
let _ = out.sprite((r * cos(a)), (0.4f32 + (0.5f32 * ease_out((t / 0.4f32)))), (r * sin(a)), (0.7f32 + (0.9f32 * ease_out((t / 0.5f32)))), self.color(s, (0.3f32 + (0.15f32 * ((k) as f32))), ((k) as f32)), (0.7f32 * fire), aura::GLOW);
}
}
let _ = out.sprite_rot(0.0f32, 0.6f32, 0.0f32, (2.4f32 * (1.2f32 - fire)), aura::mix(c0, (16777215i32), 0.3f32), fire, aura::BURST, t);
}
let _ = self.ring(out, 0.05f32, METEOR_HIT, 0.55f32, 0.3f32, 4.0f32, c1, 1.0f32);
let _ = self.ring(out, 0.06f32, (METEOR_HIT + 0.1f32), 0.6f32, 0.2f32, 2.8f32, c0, 0.7f32);
let mut cool: f32 = clamp01((t / 1.6f32));
let mut a: f32 = (if (t < 0.05f32) { (t / 0.05f32) } else { fade_after(t, 1.1f32, 0.9f32) });
let _ = out.sprite_rot(0.0f32, 0.035f32, 0.0f32, 1.9f32, aura::mix(aura::mix(c1, (16769184i32), 0.3f32), (3807760i32), cool), a, (aura::CRACKS | aura::FLAT), 0.4f32);
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, 1.4f32, c1, ((0.5f32 * a) * (1.0f32 - cool)), aura::DISC);
}

pub fn draw_tornado(&self, mut s: Settings, mut out: &dyn Out) {
let mut grow: f32 = ease_out((self.time.get() / 0.35f32));
let mut end: f32 = 1.9f32;
let mut spread: f32 = (if (self.time.get() > end) { (1.0f32 + ((self.time.get() - end) * 3.0f32)) } else { 1.0f32 });
let mut alpha: f32 = (if (self.time.get() > end) { fade_after(self.time.get(), end, 0.7f32) } else { 1.0f32 });
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l56: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (11i32))) { break 'l56; }
let mut y: f32 = ((((k) as f32) * 0.3f32) * grow);
let mut r: f32 = (((0.22f32 + (0.13f32 * ((k) as f32))) * grow) * spread);
let mut cx: f32 = (0.15f32 * sin(((self.time.get() * 3.0f32) + (((k) as f32) * 0.5f32))));
let mut cz: f32 = (0.15f32 * cos(((self.time.get() * 2.6f32) + (((k) as f32) * 0.4f32))));
let mut spin: f32 = ((self.time.get() * (9.0f32 - (((k) as f32) * 0.4f32))) + (((k) as f32) * 1.3f32));
let mut c: i32 = self.color(s, (((k) as f32) / 10.0f32), ((k) as f32));
{
let mut arc: i32 = (0i32);
let mut first__ = true;
'l57: loop {
if !first__ {
{ let o__ = arc; let v__ = (o__).wrapping_add(1i32); arc = v__; };
}
first__ = false;
if !((arc < (3i32))) { break 'l57; }
let mut a0: f32 = (spin + ((((arc) as f32) * TAU) / 3.0f32));
{
let mut j: i32 = (0i32);
let mut first__ = true;
'l58: loop {
if !first__ {
{ let o__ = j; let v__ = (o__).wrapping_add(1i32); j = v__; };
}
first__ = false;
if !((j < (4i32))) { break 'l58; }
let mut a1: f32 = (a0 + (((j) as f32) * 0.28f32));
let mut a2: f32 = (a1 + 0.28f32);
let mut w: f32 = (0.05f32 + (0.03f32 * ((((3i32)).wrapping_sub(j)) as f32)));
let _ = out.beam((cx + (r * cos(a1))), (y + (0.05f32 * ((j) as f32))), (cz + (r * sin(a1))), (cx + (r * cos(a2))), (y + (0.05f32 * (((j).wrapping_add((1i32))) as f32))), (cz + (r * sin(a2))), w, c, ((0.55f32 * alpha) * (1.0f32 - (((j) as f32) / 4.0f32))));
}
}
}
}
if ((k).wrapping_rem((3i32)) == (0i32)) {
let _ = out.sprite_rot(cx, y, cz, (r * 1.3f32), c, (0.1f32 * alpha), aura::SMOKE, (spin * 0.3f32));
}
}
}
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, ((1.8f32 * grow) * spread), self.color(s, 0.8f32, 0.0f32), (0.3f32 * alpha), aura::DISC);
let _ = self.ring(out, 0.05f32, 0.0f32, 0.6f32, 0.2f32, 2.4f32, self.color(s, 0.3f32, 0.0f32), 0.8f32);
}

pub fn draw_grave(&self, mut s: Settings, mut out: &dyn Out) {
let mut stone: i32 = self.color(s, 0.0f32, 0.0f32);
let mut accent: i32 = self.color(s, 1.0f32, 0.0f32);
let mut earth: f32 = (clamp01((self.time.get() * 6.0f32)) * (if (self.time.get() > 2.1f32) { fade_after(self.time.get(), 2.1f32, 0.5f32) } else { 1.0f32 }));
let _ = out.sprite_rot(0.0f32, 0.035f32, 0.0f32, 1.3f32, (2760728i32), (0.85f32 * earth), (aura::CRACKS | aura::FLAT), 0.9f32);
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, 1.6f32, accent, (0.25f32 * earth), aura::DISC);
let mut rise: f32 = ease_out(((self.time.get() - 0.1f32) / 0.5f32));
let mut sink: f32 = (if (self.time.get() > 2.1f32) { ease(((self.time.get() - 2.1f32) / 0.5f32)) } else { 0.0f32 });
let mut h: f32 = 1.25f32;
let mut y: f32 = ((((-h) / 2.0f32) + ((h * 0.98f32) * rise)) - (h * sink));
let mut wobble: f32 = (((0.08f32 * ((math::exp_f64(((((-math::max_f32(0.0f32, (self.time.get() - 0.6f32))) * 5.0f32)) as f64))) as f32)) * sin((self.time.get() * 30.0f32))) * (((if (self.time.get() > 0.55f32) { (1i32) } else { (0i32) })) as f32));
if (rise > 0.0f32) {
let mut a: f32 = (clamp01(((y + (h / 2.0f32)) / 0.15f32)) * (1.0f32 - sink));
let _ = self.card_11(out, 0.0f32, y, 0.0f32, 1.0f32, h, wobble, aura::cell(aura::TOMB), stone, (0.95f32 * a), false);
let _ = self.card_11(out, 0.0f32, y, 0.0f32, 1.4f32, (h * 1.2f32), wobble, aura::cell(aura::TOMB), accent, (0.18f32 * a), false);
}
let mut lit: f32 = (clamp01(((self.time.get() - 0.55f32) * 4.0f32)) * (1.0f32 - sink));
if (lit > 0.0f32) {
let mut rx: f32 = self.face_z.get();
let mut rz: f32 = (-self.face_x.get());
{
let mut side: i32 = (-1i32);
let mut first__ = true;
'l59: loop {
if !first__ {
{ let o__ = side; let v__ = (o__).wrapping_add((2i32)); side = v__; };
}
first__ = false;
if !((side <= (1i32))) { break 'l59; }
let mut x: f32 = (((rx * ((side) as f32)) * 0.6f32) + (self.face_x.get() * 0.15f32));
let mut z: f32 = (((rz * ((side) as f32)) * 0.6f32) + (self.face_z.get() * 0.15f32));
let mut flick: f32 = (0.85f32 + (0.15f32 * sin(((self.time.get() * 17.0f32) + (((side).wrapping_mul((4i32))) as f32)))));
let _ = out.beam(x, 0.0f32, z, x, 0.18f32, z, 0.07f32, (15590608i32), (0.9f32 * lit));
let _ = out.sprite(x, 0.25f32, z, (0.07f32 * flick), (16765562i32), lit, (aura::FLAME | aura::UPRIGHT));
let _ = out.sprite(x, 0.25f32, z, 0.3f32, (16757575i32), ((0.35f32 * lit) * flick), aura::GLOW);
}
}
{
let mut f: i32 = (0i32);
let mut first__ = true;
'l60: loop {
if !first__ {
{ let o__ = f; let v__ = (o__).wrapping_add(1i32); f = v__; };
}
first__ = false;
if !((f < (3i32))) { break 'l60; }
let mut off: f32 = ((((f).wrapping_sub((1i32))) as f32) * 0.22f32);
let mut x: f32 = ((rx * off) + (self.face_x.get() * 0.4f32));
let mut z: f32 = ((rz * off) + (self.face_z.get() * 0.4f32));
let mut bloom: f32 = (clamp01((((self.time.get() - 0.65f32) - (((f) as f32) * 0.08f32)) * 5.0f32)) * (1.0f32 - sink));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l61: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (5i32))) { break 'l61; }
let mut pa: f32 = (((((k) as f32) * TAU) / 5.0f32) + ((f) as f32));
let _ = out.sprite_rot((x + (0.04f32 * cos(pa))), 0.08f32, (z + (0.04f32 * sin(pa))), (0.045f32 * bloom), accent, (0.9f32 * bloom), (aura::PETAL | aura::FLAT), ((-pa) - (((std::f64::consts::PI) as f32) / 2.0f32)));
}
}
let _ = out.sprite(x, 0.09f32, z, (0.025f32 * bloom), (16774304i32), bloom, (aura::SPARKLE | aura::FLAT));
}
}
}
}

pub fn bolt(&self, mut out: &dyn Out, mut x: f32, mut z: f32, mut bolt_seed: i64, mut alpha: f32, mut glow: i32) {
let mut r: Rc<JRandom> = JRandom::new(bolt_seed);
let mut px: f32 = (x + ((r.clone().next_float() - 0.5f32) * 3.0f32));
let mut py: f32 = 14.0f32;
let mut pz: f32 = (z + ((r.clone().next_float() - 0.5f32) * 3.0f32));
let mut segs: i32 = (14i32);
{
let mut k: i32 = (1i32);
let mut first__ = true;
'l62: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k <= segs)) { break 'l62; }
let mut f: f32 = (((k) as f32) / ((segs) as f32));
let mut nx: f32 = ((px + ((x - px) / ((((segs).wrapping_sub(k)).wrapping_add((1i32))) as f32))) + (if (k == segs) { 0.0f32 } else { ((r.clone().next_float() - 0.5f32) * 0.6f32) }));
let mut ny: f32 = (14.0f32 * (1.0f32 - f));
let mut nz: f32 = ((pz + ((z - pz) / ((((segs).wrapping_sub(k)).wrapping_add((1i32))) as f32))) + (if (k == segs) { 0.0f32 } else { ((r.clone().next_float() - 0.5f32) * 0.6f32) }));
let _ = out.beam(px, py, pz, nx, ny, nz, 0.45f32, glow, (0.5f32 * alpha));
let _ = out.beam(px, py, pz, nx, ny, nz, 0.09f32, (16777215i32), alpha);
if (((k > (3i32)) && (k < (11i32))) && (r.clone().next_float() < 0.3f32)) {
let mut bx: f32 = nx;
let mut by: f32 = ny;
let mut bz: f32 = nz;
let mut dirx: f32 = ((r.clone().next_float() - 0.5f32) * 1.2f32);
let mut dirz: f32 = ((r.clone().next_float() - 0.5f32) * 1.2f32);
{
let mut j: i32 = (0i32);
let mut first__ = true;
'l63: loop {
if !first__ {
{ let o__ = j; let v__ = (o__).wrapping_add(1i32); j = v__; };
}
first__ = false;
if !((j < (4i32))) { break 'l63; }
let mut qx: f32 = ((bx + (dirx * 0.5f32)) + ((r.clone().next_float() - 0.5f32) * 0.3f32));
let mut qy: f32 = (by - 0.6f32);
let mut qz: f32 = ((bz + (dirz * 0.5f32)) + ((r.clone().next_float() - 0.5f32) * 0.3f32));
let _ = out.beam(bx, by, bz, qx, qy, qz, 0.2f32, glow, ((0.35f32 * alpha) * (1.0f32 - (((j) as f32) / 4.0f32))));
let _ = out.beam(bx, by, bz, qx, qy, qz, 0.04f32, (16777215i32), ((0.8f32 * alpha) * (1.0f32 - (((j) as f32) / 4.0f32))));
{ bx = qx; };
{ by = qy; };
{ bz = qz; };
}
}
}
{ px = nx; };
{ py = ny; };
{ pz = nz; };
}
}
}

pub fn draw_thunder(&self, mut s: Settings, mut out: &dyn Out) {
let mut c0: i32 = self.color(s, 0.0f32, 0.0f32);
let mut c1: i32 = self.color(s, 1.0f32, 0.0f32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l64: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (3i32))) { break 'l64; }
let mut t: f32 = (self.time.get() - STRIKES.with(Arr::clone).get(i));
if (t < 0.0f32) {
continue 'l64;
}
let mut g: Arr<f32> = self.strike_at(i);
if (t < 0.2f32) {
let mut flick: f32 = (if ((((((self.time.get() * 40.0f32) + ((i) as f32))) as i32)).wrapping_rem((3i32)) == (0i32)) { 0.35f32 } else { 1.0f32 });
let _ = self.bolt(out, g.clone().get((0i32)), g.clone().get((1i32)), (((self.seed.get()).wrapping_mul((7i64))).wrapping_add((((i).wrapping_mul((101i32))) as i64))).wrapping_add((((t * 12.0f32)) as i64)), (flick * (1.0f32 - (t / 0.25f32))), c1);
}
let mut flash: f32 = fade_after(t, 0.0f32, 0.3f32);
if (flash > 0.0f32) {
let _ = out.sprite(g.clone().get((0i32)), 0.4f32, g.clone().get((1i32)), (2.6f32 * (1.2f32 - flash)), aura::mix(c1, (16777215i32), 0.5f32), flash, aura::GLOW);
}
if (t < 0.5f32) {
let mut f: f32 = (t / 0.5f32);
let _ = out.sprite(g.clone().get((0i32)), 0.05f32, g.clone().get((1i32)), ((0.3f32 + (2.6f32 * ease_out(f))) / 0.74f32), c1, ((1.0f32 - f) * 0.9f32), (aura::HALO | aura::FLAT));
}
let mut scorch: f32 = (if (t < 0.05f32) { (t / 0.05f32) } else { fade_after(t, 0.8f32, 1.2f32) });
let _ = out.sprite_rot(g.clone().get((0i32)), (0.035f32 + (((i) as f32) * 0.002f32)), g.clone().get((1i32)), (0.9f32 + (0.3f32 * (((if (i == (0i32)) { (1i32) } else { (0i32) })) as f32))), aura::mix(c1, c0, 0.4f32), scorch, (aura::CRACKS | aura::FLAT), (((i) as f32) * 2.1f32));
}
}
let mut crawl: f32 = (if (self.time.get() < 1.3f32) { 1.0f32 } else { fade_after(self.time.get(), 1.3f32, 0.5f32) });
let mut r: Rc<JRandom> = JRandom::new(((self.seed.get()).wrapping_mul((3i64))).wrapping_add((((self.time.get() * 24.0f32)) as i64)));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l65: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !(((k < (5i32)) && (crawl > 0.0f32))) { break 'l65; }
let mut a: f32 = (r.clone().next_float() * TAU);
let mut d0: f32 = (r.clone().next_float() * 1.4f32);
let mut px: f32 = (d0 * cos(a));
let mut pz: f32 = (d0 * sin(a));
{
let mut j: i32 = (0i32);
let mut first__ = true;
'l66: loop {
if !first__ {
{ let o__ = j; let v__ = (o__).wrapping_add(1i32); j = v__; };
}
first__ = false;
if !((j < (4i32))) { break 'l66; }
let mut qx: f32 = (px + ((r.clone().next_float() - 0.5f32) * 0.5f32));
let mut qz: f32 = (pz + ((r.clone().next_float() - 0.5f32) * 0.5f32));
let mut y0: f32 = (0.05f32 + (r.clone().next_float() * 0.15f32));
let _ = out.beam(px, y0, pz, qx, (0.05f32 + (r.clone().next_float() * 0.15f32)), qz, 0.12f32, c1, (0.4f32 * crawl));
let _ = out.beam(px, y0, pz, qx, 0.05f32, qz, 0.03f32, (16777215i32), (0.9f32 * crawl));
{ px = qx; };
{ pz = qz; };
}
}
}
}
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, 2.4f32, c1, (0.25f32 * crawl), aura::DISC);
}

pub fn draw_shadow(&self, mut s: Settings, mut out: &dyn Out) {
let mut dark: i32 = self.color(s, 0.0f32, 0.0f32);
let mut glow: i32 = self.color(s, 1.0f32, 0.0f32);
let mut rise: f32 = ease_out((self.time.get() / 0.45f32));
let mut back: f32 = (if (self.time.get() > 1.5f32) { ease(((self.time.get() - 1.5f32) / 0.5f32)) } else { 0.0f32 });
let mut reach: f32 = (rise * (1.0f32 - back));
let mut pool: f32 = (clamp01((self.time.get() * 5.0f32)) * (if (self.time.get() > 1.9f32) { fade_after(self.time.get(), 1.9f32, 0.6f32) } else { 1.0f32 }));
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, 1.9f32, glow, (0.25f32 * pool), aura::DISC);
let _ = out.sprite(0.0f32, 0.035f32, 0.0f32, 1.4f32, aura::mix(dark, (0i32), 0.5f32), (0.9f32 * pool), (aura::GLOW | aura::FLAT));
let _ = out.sprite(0.0f32, 0.04f32, 0.0f32, (1.25f32 / 0.74f32), glow, (0.6f32 * pool), (aura::HALO | aura::FLAT));
if (reach > 0.01f32) {
let mut r: Rc<JRandom> = JRandom::new(self.seed.get());
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l67: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (8i32))) { break 'l67; }
let mut a: f32 = (((((i) as f32) * TAU) / 8.0f32) + (r.clone().next_float() * 0.5f32));
let mut length: f32 = ((1.6f32 + (r.clone().next_float() * 0.7f32)) * reach);
let mut bx: f32 = (0.95f32 * cos(a));
let mut bz: f32 = (0.95f32 * sin(a));
let mut prev: Arr<f32> = Arr::of(vec![bx, 0.02f32, bz]);
{
let mut k: i32 = (1i32);
let mut first__ = true;
'l68: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k <= (10i32))) { break 'l68; }
let mut u: f32 = (((k) as f32) / 10.0f32);
let mut inward: f32 = (1.0f32 - (u * 0.85f32));
let mut wave: f32 = ((0.12f32 * sin((((self.time.get() * 6.0f32) + (((i) as f32) * 1.7f32)) + (u * 5.0f32)))) * u);
let mut q: Arr<f32> = Arr::of(vec![((bx * inward) + ((-bz) * wave)), ((u * length) * 0.9f32), ((bz * inward) + (bx * wave))]);
let mut w: f32 = (0.24f32 * (1.0f32 - (u * 0.8f32)));
let _ = out.beam(prev.clone().get((0i32)), prev.clone().get((1i32)), prev.clone().get((2i32)), q.clone().get((0i32)), q.clone().get((1i32)), q.clone().get((2i32)), (w * 2.4f32), glow, 0.22f32);
let _ = out.beam(prev.clone().get((0i32)), prev.clone().get((1i32)), prev.clone().get((2i32)), q.clone().get((0i32)), q.clone().get((1i32)), q.clone().get((2i32)), w, dark, 0.95f32);
{ prev = q.clone(); };
}
}
}
}
}
let mut eyes: f32 = (clamp01(((self.time.get() - 0.4f32) * 4.0f32)) * (if (self.time.get() > 1.6f32) { fade_after(self.time.get(), 1.6f32, 0.3f32) } else { 1.0f32 }));
let mut blink: f32 = (if (((((self.time.get() * 3.0f32)) as i32)).wrapping_rem((4i32)) == (3i32)) { 0.2f32 } else { 1.0f32 });
if (eyes > 0.0f32) {
let mut rx: f32 = self.face_z.get();
let mut rz: f32 = (-self.face_x.get());
{
let mut side: i32 = (-1i32);
let mut first__ = true;
'l69: loop {
if !first__ {
{ let o__ = side; let v__ = (o__).wrapping_add((2i32)); side = v__; };
}
first__ = false;
if !((side <= (1i32))) { break 'l69; }
let mut x: f32 = ((self.face_x.get() * 0.45f32) + ((rx * ((side) as f32)) * 0.12f32));
let mut z: f32 = ((self.face_z.get() * 0.45f32) + ((rz * ((side) as f32)) * 0.12f32));
let _ = out.sprite(x, 1.35f32, z, 0.25f32, glow, ((0.5f32 * eyes) * blink), aura::GLOW);
let _ = out.sprite(x, 1.35f32, z, 0.08f32, aura::mix(glow, (16777215i32), 0.4f32), (eyes * blink), aura::SPARKLE);
}
}
}
}

pub fn draw_katana(&self, mut s: Settings, mut out: &dyn Out) {
let mut c0: i32 = self.color(s, 0.0f32, 0.0f32);
let mut c1: i32 = self.color(s, 1.0f32, 0.0f32);
let mut angles: Arr<f32> = Arr::of(vec![0.55f32, (-0.6f32), 1.45f32]);
let mut rx: f32 = self.face_z.get();
let mut rz: f32 = (-self.face_x.get());
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l70: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (3i32))) { break 'l70; }
let mut t: f32 = (self.time.get() - (((k) as f32) * 0.1f32));
if ((t < 0.0f32) || (t > 0.35f32)) {
continue 'l70;
}
let mut f: f32 = (t / 0.35f32);
let mut len: f32 = (1.6f32 + (0.4f32 * ease_out(f)));
let mut dx: f32 = (rx * cos(angles.clone().get(k)));
let mut dy: f32 = sin(angles.clone().get(k));
let mut dz: f32 = (rz * cos(angles.clone().get(k)));
let mut cx: f32 = (self.face_x.get() * 0.4f32);
let mut cz: f32 = (self.face_z.get() * 0.4f32);
let _ = out.beam((cx - (dx * len)), (1.0f32 - (dy * len)), (cz - (dz * len)), (cx + (dx * len)), (1.0f32 + (dy * len)), (cz + (dz * len)), (0.35f32 * (1.0f32 - f)), c1, (0.6f32 * (1.0f32 - f)));
let _ = out.beam((cx - (dx * len)), (1.0f32 - (dy * len)), (cz - (dz * len)), (cx + (dx * len)), (1.0f32 + (dy * len)), (cz + (dz * len)), (0.06f32 * (1.0f32 - f)), c0, (1.0f32 - f));
}
}
let _ = self.flash(out, 1.0f32, 0.2f32, 0.25f32, 1.4f32, aura::mix(c1, (16777215i32), 0.5f32), 0.9f32);
let mut ting: f32 = fade_after(self.time.get(), 0.6f32, 0.4f32);
if (ting > 0.0f32) {
let _ = out.sprite_rot((self.face_x.get() * 0.4f32), 1.1f32, (self.face_z.get() * 0.4f32), (0.5f32 * (1.3f32 - ting)), (16777215i32), ting, aura::SPARKLE, (self.time.get() * 4.0f32));
}
let _ = self.ring(out, 0.05f32, 0.34f32, 0.6f32, 0.2f32, 2.6f32, c1, 0.8f32);
}

pub fn draw_jackpot(&self, mut s: Settings, mut out: &dyn Out) {
let mut gold: i32 = self.color(s, 1.0f32, 0.0f32);
let mut light: i32 = self.color(s, 0.0f32, 0.0f32);
let _ = self.flash(out, 1.2f32, 0.28f32, 0.35f32, 2.2f32, aura::mix(light, (16777215i32), 0.4f32), 0.9f32);
let _ = self.ring(out, 0.05f32, 0.3f32, 0.6f32, 0.2f32, 2.8f32, gold, 0.9f32);
let mut rx: f32 = self.face_z.get();
let mut rz: f32 = (-self.face_x.get());
let mut leave: f32 = (if (self.time.get() > 1.6f32) { ease(((self.time.get() - 1.6f32) / 0.5f32)) } else { 0.0f32 });
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l71: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (3i32))) { break 'l71; }
let mut t: f32 = ((self.time.get() - 0.05f32) - (((k) as f32) * 0.1f32));
if (t <= 0.0f32) {
continue 'l71;
}
let mut pop: f32 = (if (t < 0.15f32) { (ease_out((t / 0.15f32)) * 1.25f32) } else { (1.0f32 + ((0.25f32 * ((math::exp_f64(((((-(t - 0.15f32)) * 10.0f32)) as f64))) as f32)) * cos(((t - 0.15f32) * 30.0f32)))) });
let mut off: f32 = ((((k).wrapping_sub((1i32))) as f32) * 0.55f32);
let mut x: f32 = ((rx * off) + (self.face_x.get() * 0.3f32));
let mut z: f32 = ((rz * off) + (self.face_z.get() * 0.3f32));
let mut y: f32 = ((2.45f32 + (0.06f32 * sin(((self.time.get() * 5.0f32) + ((k) as f32))))) + (leave * 0.6f32));
let mut a: f32 = (1.0f32 - leave);
let _ = self.card_11(out, x, y, z, (0.62f32 * pop), (0.62f32 * pop), 0.0f32, (aura::CELL_GLYPH).wrapping_add((6i32)), gold, (0.35f32 * a), true);
let _ = self.card_11(out, x, y, z, (0.5f32 * pop), (0.5f32 * pop), 0.0f32, (aura::CELL_GLYPH).wrapping_add((6i32)), aura::mix(light, (16777215i32), 0.3f32), a, true);
let _ = out.sprite(x, y, z, (0.5f32 * pop), gold, (0.25f32 * a), aura::GLOW);
}
}
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, 1.8f32, gold, ((0.3f32 * clamp01((self.time.get() * 3.0f32))) * (1.0f32 - leave)), aura::DISC);
}

pub fn viewer(&self, mut x: f64, mut y: f64, mut z: f64) {
{ let v__ = ((x) as f32); self.view_x.set(v__.clone()); };
{ let v__ = ((y) as f32); self.view_y.set(v__.clone()); };
{ let v__ = ((z) as f32); self.view_z.set(v__.clone()); };
{ let v__ = true; self.viewed.set(v__.clone()); };
if (self.kind.get().ordinal() >= Kind::NUKE.ordinal()) {
let _ = self.turn(x, z);
}
}

pub fn voxel(&self, mut out: &dyn Out, mut x: f32, mut y: f32, mut z: f32, mut hx: f32, mut hy: f32, mut hz: f32, mut yaw: f32, mut tilt: f32, mut rgb: i32) {
if (((self.voxel_count.get() >= VOXELS) || (hx <= 0.002f32)) || (hy <= 0.002f32)) {
return;
}
let mut o: i32 = (self.voxel_count.get()).wrapping_mul((8i32));
{ let a__ = self.voxels.get(); let i__ = o; let v__ = x; a__.set(i__, v__.clone()); };
{ let a__ = self.voxels.get(); let i__ = (o).wrapping_add((1i32)); let v__ = y; a__.set(i__, v__.clone()); };
{ let a__ = self.voxels.get(); let i__ = (o).wrapping_add((2i32)); let v__ = z; a__.set(i__, v__.clone()); };
{ let a__ = self.voxels.get(); let i__ = (o).wrapping_add((3i32)); let v__ = hx; a__.set(i__, v__.clone()); };
{ let a__ = self.voxels.get(); let i__ = (o).wrapping_add((4i32)); let v__ = hy; a__.set(i__, v__.clone()); };
{ let a__ = self.voxels.get(); let i__ = (o).wrapping_add((5i32)); let v__ = hz; a__.set(i__, v__.clone()); };
{ let a__ = self.voxels.get(); let i__ = (o).wrapping_add((6i32)); let v__ = yaw; a__.set(i__, v__.clone()); };
{ let a__ = self.voxels.get(); let i__ = (o).wrapping_add((7i32)); let v__ = tilt; a__.set(i__, v__.clone()); };
{ let a__ = self.voxel_colors.get(); let i__ = self.voxel_count.get(); let v__ = rgb; a__.set(i__, v__.clone()); };
{ let t__ = &self.voxel_count; let o__ = t__.get(); let v__ = (o__).wrapping_add(1i32); t__.set(v__); };
}

pub fn draw_voxels(&self, mut out: &dyn Out) {
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l72: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < self.voxel_count.get())) { break 'l72; }
let mut dx: f32 = (self.voxels.get().get((i).wrapping_mul((8i32))) - (if self.viewed.get() { self.view_x.get() } else { (self.face_x.get() * 6.0f32) }));
let mut dy: f32 = (self.voxels.get().get(((i).wrapping_mul((8i32))).wrapping_add((1i32))) - (if self.viewed.get() { self.view_y.get() } else { 1.7f32 }));
let mut dz: f32 = (self.voxels.get().get(((i).wrapping_mul((8i32))).wrapping_add((2i32))) - (if self.viewed.get() { self.view_z.get() } else { (self.face_z.get() * 6.0f32) }));
let mut far: f32 = (((dx * dx) + (dy * dy)) + (dz * dz));
let mut k: i32 = i;
'l73: while ((k > (0i32)) && (self.voxel_far.get().get((k).wrapping_sub((1i32))) < far)) {
{ let a__ = self.voxel_far.get(); let i__ = k; let v__ = self.voxel_far.get().get((k).wrapping_sub((1i32))); a__.set(i__, v__.clone()); };
{ let a__ = self.voxel_order.get(); let i__ = k; let v__ = self.voxel_order.get().get((k).wrapping_sub((1i32))); a__.set(i__, v__.clone()); };
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
{ let a__ = self.voxel_far.get(); let i__ = k; let v__ = far; a__.set(i__, v__.clone()); };
{ let a__ = self.voxel_order.get(); let i__ = k; let v__ = i; a__.set(i__, v__.clone()); };
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l74: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < self.voxel_count.get())) { break 'l74; }
let mut o: i32 = (self.voxel_order.get().get(i)).wrapping_mul((8i32));
let _ = aura::Emitter::cube_12(out, self.voxels.get().get(o), self.voxels.get().get((o).wrapping_add((1i32))), self.voxels.get().get((o).wrapping_add((2i32))), self.voxels.get().get((o).wrapping_add((3i32))), self.voxels.get().get((o).wrapping_add((4i32))), self.voxels.get().get((o).wrapping_add((5i32))), self.voxels.get().get((o).wrapping_add((6i32))), self.voxels.get().get((o).wrapping_add((7i32))), aura::BLOCK, self.voxel_colors.get().get(self.voxel_order.get().get(i)), 1.0f32);
}
}
{ let v__ = (0i32); self.voxel_count.set(v__.clone()); };
}

pub fn shows(mut t: f32, mut end: f32, mut length: f32) -> bool {
return ((t < end) && ((t < (end - length)) || ((((((end - t) * 24.0f32)) as i32)).wrapping_rem((2i32)) == (1i32))));
}

pub fn face_yaw(&self) -> f32 {
return ((math::atan2_f64(((self.face_x.get()) as f64), ((self.face_z.get()) as f64))) as f32);
}

pub fn body_cube(mut i: i32) -> Arr<f32> {
let mut u: f32 = BODY_CUBE;
if (i < (6i32)) {
return Arr::of(vec![(((((i).wrapping_rem((2i32))) as f32) - 0.5f32) * u), (((((i).wrapping_div((2i32))) as f32) + 0.5f32) * u), 0.0f32, 2.0f32]);
}
if (i < (12i32)) {
return Arr::of(vec![((((((i).wrapping_sub((6i32))).wrapping_rem((2i32))) as f32) - 0.5f32) * u), ((((((i).wrapping_sub((6i32))).wrapping_div((2i32))) as f32) + 3.5f32) * u), 0.0f32, 1.0f32]);
}
if (i < (18i32)) {
return Arr::of(vec![(((((((i).wrapping_sub((12i32))).wrapping_rem((2i32))).wrapping_mul((3i32))) as f32) - 1.5f32) * u), ((((((i).wrapping_sub((12i32))).wrapping_div((2i32))) as f32) + 3.5f32) * u), 0.0f32, 1.0f32]);
}
let mut j: i32 = (i).wrapping_sub((18i32));
return Arr::of(vec![(((((j).wrapping_rem((2i32))) as f32) - 0.5f32) * u), (((((j).wrapping_div((4i32))) as f32) + 6.5f32) * u), ((((((j).wrapping_div((2i32))).wrapping_rem((2i32))) as f32) - 0.5f32) * u), 0.0f32]);
}

pub fn break_body(&self) {
let mut yaw: f32 = self.face_yaw();
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l75: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (26i32))) { break 'l75; }
let mut b: Arr<f32> = Burst::body_cube(i);
let mut p: Rc<P> = self.add(((self.face_z.get() * b.clone().get((0i32))) + (self.face_x.get() * b.clone().get((2i32)))), b.clone().get((1i32)), (((-self.face_x.get()) * b.clone().get((0i32))) + (self.face_z.get() * b.clone().get((2i32)))), self.rnd(1.5f32, 2.1f32), (BODY_CUBE / 2.0f32), VOXEL);
{ let v__ = 0.16f32; p.clone().hold.set(v__.clone()); };
{ let v__ = (b.clone().get((3i32)) * 0.5f32); p.clone().tone.set(v__.clone()); };
{ let v__ = yaw; p.clone().rot.set(v__.clone()); };
let mut d: f32 = math::max_f32(0.12f32, ((math::sqrt_f64(((((p.clone().x.get() * p.clone().x.get()) + (p.clone().z.get() * p.clone().z.get()))) as f64))) as f32));
let mut v: f32 = self.rnd(0.4f32, 1.0f32);
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut w: f32 = self.rnd(0.2f32, 0.7f32);
{ let v__ = (((p.clone().x.get() / d) * v) + (cos(a) * w)); p.clone().vx.set(v__.clone()); };
{ let v__ = (((p.clone().z.get() / d) * v) + (sin(a) * w)); p.clone().vz.set(v__.clone()); };
{ let v__ = (self.rnd(2.2f32, 4.0f32) + ((p.clone().y.get() - 0.9f32) * 1.3f32)); p.clone().vy.set(v__.clone()); };
{ let v__ = 15.0f32; p.clone().gravity.set(v__.clone()); };
{ let v__ = self.rnd((-9.0f32), 9.0f32); p.clone().spin.set(v__.clone()); };
}
}
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l76: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (12i32))) { break 'l76; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut p: Rc<P> = self.add(self.rnd((-0.2f32), 0.2f32), self.rnd(0.3f32, 1.6f32), self.rnd((-0.2f32), 0.2f32), self.rnd(0.9f32, 1.5f32), 0.04f32, VOXEL);
{ let v__ = 0.16f32; p.clone().hold.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, 1.0f32); p.clone().tone.set(v__.clone()); };
let mut v: f32 = self.rnd(0.9f32, 2.1f32);
{ let v__ = (cos(a) * v); p.clone().vx.set(v__.clone()); };
{ let v__ = (sin(a) * v); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(2.5f32, 5.0f32); p.clone().vy.set(v__.clone()); };
{ let v__ = 15.0f32; p.clone().gravity.set(v__.clone()); };
{ let v__ = self.rnd((-12.0f32), 12.0f32); p.clone().spin.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
}
}
}

pub fn piece_color(&self, mut s: Settings, mut piece: i32) -> i32 {
return (if (s.color == (0i32)) { LINE_COLORS.with(Arr::clone).get(piece) } else { self.color(s, (((piece) as f32) * 0.5f32), (((piece) as f32) * 0.31f32)) });
}

pub fn line_clear_crumbs(&self) {
let mut rx: f32 = self.face_z.get();
let mut rz: f32 = (-self.face_x.get());
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l77: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (3i32))) { break 'l77; }
if self.at((LINE_LAND + (((k) as f32) * LINE_GAP))) {
{
let mut side: i32 = (-1i32);
let mut first__ = true;
'l78: loop {
if !first__ {
{ let o__ = side; let v__ = (o__).wrapping_add((2i32)); side = v__; };
}
first__ = false;
if !((side <= (1i32))) { break 'l78; }
{
let mut n: i32 = (0i32);
let mut first__ = true;
'l79: loop {
if !first__ {
{ let o__ = n; let v__ = (o__).wrapping_add(1i32); n = v__; };
}
first__ = false;
if !((n < (2i32))) { break 'l79; }
let mut p: Rc<P> = self.add(((rx * ((side) as f32)) * 0.62f32), 0.05f32, ((rz * ((side) as f32)) * 0.62f32), self.rnd(0.4f32, 0.55f32), 0.03f32, VOXEL);
let mut v: f32 = (((side) as f32) * self.rnd(0.8f32, 2.0f32));
{ let v__ = ((rx * v) + (self.face_x.get() * self.rnd((-0.5f32), 0.5f32))); p.clone().vx.set(v__.clone()); };
{ let v__ = ((rz * v) + (self.face_z.get() * self.rnd((-0.5f32), 0.5f32))); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(1.0f32, 2.2f32); p.clone().vy.set(v__.clone()); };
{ let v__ = 12.0f32; p.clone().gravity.set(v__.clone()); };
{ let v__ = k; p.clone().pick.set(v__.clone()); };
{ let v__ = self.rnd((-8.0f32), 8.0f32); p.clone().spin.set(v__.clone()); };
}
}
}
}
}
if self.at((LINE_CLEAR + (((k) as f32) * LINE_STEP))) {
{
let mut col: i32 = (0i32);
let mut first__ = true;
'l80: loop {
if !first__ {
{ let o__ = col; let v__ = (o__).wrapping_add(1i32); col = v__; };
}
first__ = false;
if !((col < (4i32))) { break 'l80; }
let mut x: f32 = ((((col) as f32) - 1.5f32) * LINE_CELL);
let mut p: Rc<P> = self.add((rx * x), (LINE_CELL / 2.0f32), (rz * x), self.rnd(0.55f32, 0.8f32), 0.045f32, VOXEL);
let mut v: f32 = ((((col) as f32) - 1.5f32) * self.rnd(0.6f32, 1.1f32));
{ let v__ = ((rx * v) + (self.face_x.get() * self.rnd((-0.6f32), 0.6f32))); p.clone().vx.set(v__.clone()); };
{ let v__ = ((rz * v) + (self.face_z.get() * self.rnd((-0.6f32), 0.6f32))); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(2.2f32, 3.6f32); p.clone().vy.set(v__.clone()); };
{ let v__ = 13.0f32; p.clone().gravity.set(v__.clone()); };
{ let v__ = LINE_PIECE.with(Arr::clone).get(((k).wrapping_mul((4i32))).wrapping_add(col)); p.clone().pick.set(v__.clone()); };
{ let v__ = self.rnd((-10.0f32), 10.0f32); p.clone().spin.set(v__.clone()); };
}
}
}
}
}
}

pub fn draw_line_clear(&self, mut s: Settings, mut out: &dyn Out) {
let mut rx: f32 = self.face_z.get();
let mut rz: f32 = (-self.face_x.get());
let mut yaw: f32 = self.face_yaw();
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l81: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (12i32))) { break 'l81; }
let mut col: i32 = (i).wrapping_rem((4i32));
let mut row: i32 = (i).wrapping_div((4i32));
let mut piece: i32 = LINE_PIECE.with(Arr::clone).get(i);
let mut land: f32 = (LINE_LAND + (((piece) as f32) * LINE_GAP));
let mut clear: f32 = (LINE_CLEAR + (((row) as f32) * LINE_STEP));
let mut gone: f32 = (clear + (if ((col == (0i32)) || (col == (3i32))) { 0.06f32 } else { 0.0f32 }));
if ((self.time.get() < (land - 0.26f32)) || (self.time.get() >= (gone + 0.08f32))) {
continue 'l81;
}
let mut above: i32 = (if (self.time.get() < land) { (((((land - self.time.get()) / 0.028f32)) as i32)).wrapping_add((1i32)) } else { (0i32) });
let mut below: i32 = (0i32);
{
let mut c: i32 = (0i32);
let mut first__ = true;
'l82: loop {
if !first__ {
{ let o__ = c; let v__ = (o__).wrapping_add(1i32); c = v__; };
}
first__ = false;
if !((c < row)) { break 'l82; }
if (self.time.get() >= ((LINE_CLEAR + (((c) as f32) * LINE_STEP)) + 0.15f32)) {
{ let o__ = below; let v__ = (o__).wrapping_add(1i32); below = v__; };
}
}
}
let mut squash: f32 = (if (self.time.get() > gone) { (1.0f32 - ((self.time.get() - gone) / 0.08f32)) } else { 1.0f32 });
let mut white: bool = ((((self.time.get() >= 0.7f32) && (self.time.get() < 0.88f32)) && ((((((self.time.get() - 0.7f32) * 22.0f32)) as i32)).wrapping_rem((2i32)) == (0i32))) || (self.time.get() >= (clear - 0.09f32)));
let mut h: f32 = (LINE_CELL * 0.47f32);
let mut x: f32 = ((((col) as f32) - 1.5f32) * LINE_CELL);
let _ = self.voxel(out, (rx * x), ((((((row).wrapping_sub(below)).wrapping_add(above)) as f32) + 0.5f32) * LINE_CELL), (rz * x), (h * squash), (h * squash), h, yaw, 0.0f32, (if white { (16777215i32) } else { self.piece_color(s, piece) }));
}
}
}

pub fn draw_cube_rocket(&self, mut s: Settings, mut out: &dyn Out) {
let mut rx: f32 = self.face_z.get();
let mut rz: f32 = (-self.face_x.get());
let mut yaw: f32 = self.face_yaw();
let mut c0: i32 = self.color(s, 0.0f32, 0.0f32);
let mut c1: i32 = self.color(s, 1.0f32, 0.5f32);
let mut launch: f32 = 0.18f32;
if (self.time.get() < (ROCKET_BURST + 0.05f32)) {
let mut y: f32 = ROCKET_TOP;
let mut hx: f32 = 0.22f32;
let mut hy: f32 = 0.22f32;
let mut spin: f32 = 0.0f32;
if (self.time.get() < launch) {
let mut k: f32 = ease((self.time.get() / launch));
{ hy = (0.15f32 * (1.0f32 - (0.45f32 * k))); };
{ hx = (0.15f32 * (1.0f32 + (0.3f32 * k))); };
{ y = (0.45f32 + hy); };
} else {
if (self.time.get() < ROCKET_BURST) {
let mut u: f32 = ((self.time.get() - launch) / (ROCKET_BURST - launch));
{ y = (0.6f32 + ((ROCKET_TOP - 0.6f32) * ease_out(u))); };
{ hy = (0.15f32 * (1.0f32 + (0.7f32 * (1.0f32 - u)))); };
{ hx = (0.15f32 * (1.0f32 - (0.3f32 * (1.0f32 - u)))); };
{ spin = ((TAU / 2.0f32) * ease_out(u)); };
}
}
let _ = self.voxel(out, 0.0f32, y, 0.0f32, hx, hy, hx, (yaw + spin), 0.0f32, (if (self.time.get() >= ROCKET_BURST) { (16777215i32) } else { c0 }));
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l83: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (7i32))) { break 'l83; }
let mut yi: f32 = (0.8f32 + (((i) as f32) * 0.27f32));
let mut ui: f32 = (1.0f32 - ((math::pow_f64((((1.0f32 - ((yi - 0.6f32) / (ROCKET_TOP - 0.6f32)))) as f64), (1.0f64 / 3.0f64))) as f32));
let mut age: f32 = ((self.time.get() - (launch + ((ROCKET_BURST - launch) * ui))) - 0.03f32);
if ((age > 0.0f32) && (age < 0.4f32)) {
let mut h: f32 = (0.05f32 * (1.0f32 - (age / 0.4f32)));
let _ = self.voxel(out, 0.0f32, yi, 0.0f32, h, h, h, (yaw + (((i) as f32) * 0.6f32)), 0.0f32, c1);
}
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l84: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (24i32))) { break 'l84; }
let mut inner: bool = (i >= (16i32));
let mut n: i32 = (if inner { (2i32) } else { (4i32) });
let mut j: i32 = (if inner { (i).wrapping_sub((16i32)) } else { i });
let mut side: i32 = (j).wrapping_div(n);
let mut along: f32 = ((-1.0f32) + (((((j).wrapping_rem(n)) as f32) * 2.0f32) / ((n) as f32)));
let mut a: f32 = (if (side == (0i32)) { along } else { (if (side == (1i32)) { 1.0f32 } else { (if (side == (2i32)) { (-along) } else { (-1.0f32) }) }) });
let mut b: f32 = (if (side == (0i32)) { 1.0f32 } else { (if (side == (1i32)) { (-along) } else { (if (side == (2i32)) { (-1.0f32) } else { along }) }) });
let mut from: f32 = (ROCKET_BURST + (if inner { 0.13f32 } else { 0.04f32 }));
let mut end: f32 = ((if inner { 1.45f32 } else { 1.7f32 }) + ((((((i).wrapping_mul((7i32))).wrapping_rem((16i32))) as f32) / 16.0f32) * 0.3f32));
if ((self.time.get() < from) || (!Burst::shows(self.time.get(), end, 0.25f32))) {
continue 'l84;
}
let mut r: f32 = ((if inner { 0.4f32 } else { 0.85f32 }) * ease_out(((self.time.get() - from) / 0.38f32)));
let mut sag: f32 = (if (self.time.get() > 1.05f32) { (((self.time.get() - 1.05f32) * (self.time.get() - 1.05f32)) * 0.7f32) } else { 0.0f32 });
let mut h: f32 = (if inner { 0.055f32 } else { 0.075f32 });
let mut c: i32 = aura::mix((if inner { c0 } else { c1 }), (16777215i32), clamp01((1.0f32 - ((self.time.get() - from) * 9.0f32))));
let _ = self.voxel(out, ((rx * a) * r), ((ROCKET_TOP + (b * r)) - sag), ((rz * a) * r), h, h, h, (yaw + (self.time.get() * 2.0f32)), 0.0f32, c);
}
}
}

pub fn draw_gg(&self, mut s: Settings, mut out: &dyn Out) {
let mut pop: f32 = (if (self.time.get() < 0.16f32) { (ease_out((self.time.get() / 0.16f32)) * 1.18f32) } else { (1.0f32 + ((0.18f32 * ((math::exp_f64(((((-(self.time.get() - 0.16f32)) * 9.0f32)) as f64))) as f32)) * cos(((self.time.get() - 0.16f32) * 24.0f32)))) });
let mut middle: f32 = (0.35f32 + (1.25f32 * ease_out((self.time.get() / 0.28f32))));
let mut yaw: f32 = (self.face_yaw() + ((1.5f32 * ((math::exp_f64(((((-self.time.get()) * 3.4f32)) as f64))) as f32)) * cos((self.time.get() * 10.5f32))));
let mut cy: f32 = cos(yaw);
let mut sy: f32 = sin(yaw);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l85: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (50i32))) { break 'l85; }
let mut r: i32 = ((i).wrapping_div((5i32))).wrapping_rem((5i32));
let mut col: i32 = (((i).wrapping_div((25i32))).wrapping_mul((6i32))).wrapping_add((i).wrapping_rem((5i32)));
if (((GG_ROWS.with(Arr::clone).get(r)).wrapping_shr((((4i32)).wrapping_sub((i).wrapping_rem((5i32)))) as u32) & (1i32)) == (0i32)) {
continue 'l85;
}
let mut gone: f32 = (((self.time.get() - 1.3f32) - (((col) as f32) * 0.04f32)) - ((((((col).wrapping_mul((3i32))).wrapping_add((r).wrapping_mul((5i32)))).wrapping_rem((4i32))) as f32) * 0.025f32));
if ((gone > 0.0f32) && (!Burst::shows(gone, 0.42f32, 0.2f32))) {
continue 'l85;
}
let mut lift: f32 = (if (gone > 0.0f32) { ((0.35f32 * gone) + ((1.6f32 * gone) * gone)) } else { 0.0f32 });
let mut h: f32 = (((GG_PIXEL / 2.0f32) * pop) * (if (gone > 0.0f32) { (1.0f32 - ((0.7f32 * gone) / 0.42f32)) } else { 1.0f32 }));
let mut lx: f32 = (((((col).wrapping_sub((5i32))) as f32) * GG_PIXEL) * pop);
let mut c: i32 = aura::mix(self.color(s, (((r) as f32) / 4.0f32), (((col) as f32) * 0.1f32)), (16777215i32), clamp01((1.0f32 - (self.time.get() * 4.5f32))));
let _ = self.voxel(out, (cy * lx), ((middle + ((((((2i32)).wrapping_sub(r)) as f32) * GG_PIXEL) * pop)) + lift), ((-sy) * lx), h, h, math::min_f32(h, (GG_PIXEL * 0.45f32)), yaw, 0.0f32, c);
}
}
}

pub fn draw_vortex(&self, mut s: Settings, mut out: &dyn Out) {
let mut yaw: f32 = self.face_yaw();
let mut eaten: i32 = (0i32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l86: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (26i32))) { break 'l86; }
let mut b: Arr<f32> = Burst::body_cube(i);
let mut u: f32 = (((self.time.get() - 0.12f32) - ((((((i).wrapping_mul((7i32))).wrapping_rem((26i32))) as f32) / 26.0f32) * 0.5f32)) / 0.7f32);
if (u >= 0.93f32) {
{ let o__ = eaten; let v__ = (o__).wrapping_add(1i32); eaten = v__; };
continue 'l86;
}
{ u = clamp01(u); };
let mut k: f32 = (u * u);
let mut ox: f32 = ((self.face_z.get() * b.clone().get((0i32))) + (self.face_x.get() * b.clone().get((2i32))));
let mut oz: f32 = (((-self.face_x.get()) * b.clone().get((0i32))) + (self.face_z.get() * b.clone().get((2i32))));
let mut r: f32 = ((((math::sqrt_f64(((((ox * ox) + (oz * oz))) as f64))) as f32) * (1.0f32 - k)) + ((0.55f32 * sin((((std::f64::consts::PI) as f32) * u))) * (1.0f32 - (0.4f32 * u))));
let mut a: f32 = (((math::atan2_f64(((oz) as f64), ((ox) as f64))) as f32) + (6.5f32 * k));
let mut h: f32 = ((BODY_CUBE / 2.0f32) * (1.0f32 - (0.6f32 * k)));
let _ = self.voxel(out, (r * cos(a)), (1.0f32 + ((b.clone().get((1i32)) - 1.0f32) * (1.0f32 - k))), (r * sin(a)), h, h, h, (yaw + (5.0f32 * k)), (3.0f32 * k), self.color(s, (b.clone().get((3i32)) * 0.4f32), (((i) as f32) * 0.07f32)));
}
}
if ((self.time.get() > 0.3f32) && (self.time.get() < VORTEX_POP)) {
let mut h: f32 = (clamp01(((self.time.get() - 0.3f32) / 0.15f32)) * (0.07f32 + ((0.15f32 * ((eaten) as f32)) / 26.0f32)));
let mut white: bool = (self.time.get() > (VORTEX_POP - 0.06f32));
{ let o__ = h; let v__ = (o__ * (if white { 0.75f32 } else { (if (self.time.get() > 1.36f32) { (1.0f32 - (0.45f32 * ease(((self.time.get() - 1.36f32) / 0.16f32)))) } else { 1.0f32 }) })); h = v__; };
let _ = self.voxel(out, 0.0f32, 1.0f32, 0.0f32, h, h, h, (self.time.get() * 4.0f32), (self.time.get() * 2.6f32), (if white { (16777215i32) } else { aura::mix(self.color(s, 1.0f32, 0.0f32), (0i32), 0.35f32) }));
}
if (self.time.get() >= VORTEX_POP) {
let mut f: f32 = (self.time.get() - VORTEX_POP);
let mut d: f32 = ((0.18f32 + (0.6f32 * ease_out((f / 0.32f32)))) * 0.58f32);
let mut c: f32 = cos((yaw + 0.6f32));
let mut sn: f32 = sin((yaw + 0.6f32));
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l87: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (8i32))) { break 'l87; }
if (!Burst::shows(self.time.get(), (2.0f32 + ((((((i).wrapping_mul((3i32))).wrapping_rem((8i32))) as f32) / 8.0f32) * 0.2f32)), 0.25f32)) {
continue 'l87;
}
let mut x: f32 = ((((((i).wrapping_rem((2i32))).wrapping_mul((2i32))).wrapping_sub((1i32))) as f32) * d);
let mut z: f32 = (((((((i).wrapping_div((2i32))).wrapping_rem((2i32))).wrapping_mul((2i32))).wrapping_sub((1i32))) as f32) * d);
let mut y: f32 = ((((((i).wrapping_div((4i32))).wrapping_mul((2i32))).wrapping_sub((1i32))) as f32) * d);
let mut rgb: i32 = aura::mix(self.color(s, (((((i).wrapping_rem((2i32))) as f32) * 0.7f32) + 0.15f32), (((i) as f32) * 0.1f32)), (16777215i32), clamp01((1.0f32 - (f * 8.0f32))));
let _ = self.voxel(out, ((x * c) + (z * sn)), ((1.0f32 + y) - ((0.5f32 * f) * f)), (((-x) * sn) + (z * c)), 0.08f32, 0.08f32, 0.08f32, (yaw + (f * 3.0f32)), (f * 2.0f32), rgb);
}
}
}
}

pub fn pic_9(&self, mut s: Settings, mut out: &dyn Out, mut side: f32, mut y: f32, mut front: f32, mut w: f32, mut h: f32, mut n: i32, mut f: f32) {
let _ = self.pic_11(s, out, side, y, front, w, h, n, f, 0.0f32, false);
}

pub fn pic_11(&self, mut s: Settings, mut out: &dyn Out, mut side: f32, mut y: f32, mut front: f32, mut w: f32, mut h: f32, mut n: i32, mut f: f32, mut rot: f32, mut flip: bool) {
let mut x: f32 = ((self.face_z.get() * side) + (self.face_x.get() * front));
let mut z: f32 = (((-self.face_x.get()) * side) + (self.face_z.get() * front));
let mut kept: i32 = aura::keeps(s, n);
if (kept >= (0i32)) {
let _ = self.card_11(out, x, (y + (h / 2.0f32)), z, w, h, rot, kept, (16777215i32), 1.0f32, flip);
}
let _ = self.card_11(out, x, (y + (h / 2.0f32)), z, w, h, rot, aura::picture(s, n), (if aura::dyes(s, n) { self.color(s, f, f) } else { (16777215i32) }), 1.0f32, flip);
}

pub fn step(&self, mut from: f32, mut each: f32, mut n: i32) -> i32 {
let mut k: i32 = ((math::floor_f64(((((self.time.get() - from) / each)) as f64))) as i32);
return (if ((self.time.get() < from) || (k >= n)) { (-1i32) } else { k });
}

pub fn crumbs(&self, mut n: i32, mut y: f32, mut speed: f32, mut size: f32) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l88: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l88; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut v: f32 = (self.rnd(0.3f32, 0.7f32) * speed);
let mut p: Rc<P> = self.add((0.2f32 * cos(a)), y, (0.2f32 * sin(a)), self.rnd(0.7f32, 1.2f32), (self.rnd(0.5f32, 1.0f32) * size), VOXEL);
{ let v__ = (v * cos(a)); p.clone().vx.set(v__.clone()); };
{ let v__ = (v * sin(a)); p.clone().vz.set(v__.clone()); };
{ let v__ = (self.rnd(0.7f32, 1.4f32) * speed); p.clone().vy.set(v__.clone()); };
{ let v__ = 15.0f32; p.clone().gravity.set(v__.clone()); };
{ let v__ = self.rnd((-9.0f32), 9.0f32); p.clone().spin.set(v__.clone()); };
{ let v__ = p.clone().seed.get(); p.clone().tone.set(v__.clone()); };
}
}
}

pub fn draw_nuke(&self, mut s: Settings, mut out: &dyn Out) {
let mut hit: f32 = 0.36f32;
if (self.time.get() < hit) {
let mut w: f32 = (self.time.get() / hit);
let _ = self.pic_9(s, out, 0.0f32, (1.2f32 + (6.0f32 * (1.0f32 - (w * w)))), 0.1f32, 0.85f32, 1.7f32, aura::K_BOMB, 0.8f32);
return;
}
let mut d: i32 = self.step((hit + 0.04f32), 0.09f32, (5i32));
let mut n: i32 = self.step((hit + 0.1f32), 0.165f32, (12i32));
if (n >= (0i32)) {
let _ = self.pic_9(s, out, 0.0f32, 0.0f32, 0.0f32, 5.0f32, 5.0f32, (aura::K_NUKE).wrapping_add(n), 0.35f32);
}
if (d >= (0i32)) {
let _ = self.pic_9(s, out, 0.0f32, 0.0f32, 0.2f32, 5.6f32, 2.8f32, (aura::K_DUST).wrapping_add(d), 0.5f32);
}
let mut b: i32 = self.step(hit, 0.05f32, (4i32));
if (b >= (0i32)) {
let _ = self.pic_9(s, out, 0.0f32, (-1.0f32), 0.3f32, 4.4f32, 4.4f32, (aura::K_BOOM).wrapping_add(b), 0.2f32);
}
}

pub fn pillar(&self, mut s: Settings, mut out: &dyn Out, mut side: f32, mut front: f32, mut from: f32, mut until: f32, mut w: f32, mut h: f32, mut flip: bool) {
let mut n: i32 = self.step(from, 0.06f32, (3i32));
if ((n < (0i32)) && (self.time.get() >= from)) {
{ n = (if (self.time.get() < until) { ((3i32)).wrapping_add((((((self.time.get() - from) * 13.0f32)) as i32)).wrapping_rem((4i32))) } else { (if (self.step(until, 0.07f32, (3i32)) < (0i32)) { (-1i32) } else { ((7i32)).wrapping_add(self.step(until, 0.07f32, (3i32))) }) }); };
}
if (n >= (0i32)) {
let _ = self.pic_11(s, out, side, 0.0f32, front, w, h, (aura::K_PILLAR).wrapping_add(n), 0.4f32, 0.0f32, flip);
}
}

pub fn draw_hellfire(&self, mut s: Settings, mut out: &dyn Out) {
let _ = self.pillar(s, out, (-0.95f32), (-0.3f32), 0.16f32, 1.5f32, 1.4f32, 2.8f32, true);
let _ = self.pillar(s, out, 0.95f32, (-0.3f32), 0.24f32, 1.4f32, 1.3f32, 2.6f32, false);
let _ = self.pillar(s, out, 0.0f32, 0.05f32, 0.04f32, 1.5f32, 2.3f32, 4.4f32, false);
let mut t: f32 = (self.time.get() - 0.42f32);
if ((t > 0.0f32) && Burst::shows(self.time.get(), 2.1f32, 0.3f32)) {
let mut up: f32 = ease_out((t / 0.4f32));
let mut jaw: i32 = (if (t < 0.35f32) { (0i32) } else { Arr::of(vec![(1i32), (2i32), (2i32), (1i32), (0i32)]).get((((((t - 0.35f32) * 15.0f32)) as i32)).wrapping_rem((5i32))) });
let mut shake: f32 = (if (t < 0.35f32) { 0.0f32 } else { (0.05f32 * ((((((self.time.get() * 15.0f32)) as i32)).wrapping_rem((2i32))) as f32)) });
let _ = self.pic_9(s, out, 0.0f32, (((0.4f32 + (1.0f32 * up)) + shake) + (0.25f32 * t)), 0.3f32, 1.8f32, 2.4f32, (aura::K_SKULL).wrapping_add(jaw), 0.4f32);
}
}

pub fn draw_maneater(&self, mut s: Settings, mut out: &dyn Out) {
let mut n: i32;
if (self.time.get() < 0.5f32) {
{ n = math::min_i32((4i32), (((self.time.get() / 0.075f32)) as i32)); };
} else {
if (self.time.get() < 0.56f32) {
{ n = (5i32); };
} else {
if (self.time.get() < 1.5f32) {
{ n = ((6i32)).wrapping_add((((((self.time.get() - 0.56f32) * 8.0f32)) as i32)).wrapping_rem((3i32))); };
} else {
if (self.time.get() < 1.75f32) {
{ n = (9i32); };
} else {
{ n = (if (self.time.get() < 1.92f32) { (6i32) } else { (if (self.time.get() < 2.02f32) { (1i32) } else { (if (self.time.get() < 2.12f32) { (0i32) } else { (-1i32) }) }) }); };
}
}
}
}
if (n >= (0i32)) {
let _ = self.pic_9(s, out, 0.0f32, 0.0f32, 0.15f32, 3.9f32, 3.9f32, (aura::K_CHOMP).wrapping_add(n), 0.4f32);
}
}

pub fn draw_tsunami(&self, mut s: Settings, mut out: &dyn Out) {
let mut hit: f32 = 0.74f32;
if (self.time.get() < hit) {
let mut n: i32 = math::min_i32((6i32), (((self.time.get() / 0.105f32)) as i32));
let _ = self.pic_9(s, out, ((-2.0f32) + (2.0f32 * ease((self.time.get() / 0.6f32)))), 0.0f32, 0.15f32, 4.4f32, 4.4f32, (aura::K_SURF).wrapping_add(n), 0.5f32);
return;
}
let mut t: f32 = (self.time.get() - hit);
let mut n: i32 = (if (t < 0.12f32) { (0i32) } else { (if (t < 0.42f32) { (1i32) } else { (if (t < 0.72f32) { (2i32) } else { (-1i32) }) }) });
if (n >= (0i32)) {
let _ = self.pic_9(s, out, 0.0f32, 0.0f32, 0.15f32, 4.6f32, (4.6f32 * (if (n == (1i32)) { (1.0f32 - (0.25f32 * (t - 0.12f32))) } else { 1.0f32 })), ((aura::K_SURF).wrapping_add((7i32))).wrapping_add(n), 0.5f32);
}
}

pub fn draw_combo(&self, mut s: Settings, mut out: &dyn Out) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l89: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (3i32))) { break 'l89; }
let mut n: i32 = self.step((0.04f32 + (0.15f32 * ((k) as f32))), 0.045f32, (5i32));
if (n >= (0i32)) {
let _ = self.pic_11(s, out, 0.0f32, (if (k == (2i32)) { 0.1f32 } else { (-0.85f32) }), (0.3f32 + (0.05f32 * ((k) as f32))), 3.3f32, 3.3f32, (aura::K_CUT).wrapping_add(n), 0.4f32, Arr::of(vec![0.3f32, (-0.2f32), (-2.3f32)]).get(k), (k == (1i32)));
}
}
}
let mut n: i32 = self.step(0.62f32, 0.06f32, (5i32));
if (n >= (0i32)) {
let _ = self.pic_11(s, out, 0.0f32, (-1.7f32), 0.4f32, 4.8f32, 4.8f32, (aura::K_CUT).wrapping_add(n), 0.6f32, (-0.45f32), false);
}
{ n = self.step(0.62f32, 0.07f32, (4i32)); };
if (n >= (0i32)) {
let _ = self.pic_9(s, out, 0.0f32, (-1.2f32), 0.5f32, 4.6f32, 4.6f32, (aura::K_CLASH).wrapping_add(n), 0.4f32);
}
}

pub fn draw_bonk(&self, mut s: Settings, mut out: &dyn Out) {
let mut hit: f32 = 0.38f32;
let mut flat: bool = (self.time.get() >= hit);
let mut n: i32 = (if (self.time.get() < 0.1f32) { (0i32) } else { (if (self.time.get() < 0.28f32) { (1i32) } else { (if (self.time.get() < 0.33f32) { (2i32) } else { (if (self.time.get() < hit) { (3i32) } else { (if (self.time.get() < 0.8f32) { (4i32) } else { (if (self.time.get() < 0.88f32) { (3i32) } else { (if (self.time.get() < 0.95f32) { (2i32) } else { (if (self.time.get() < 1.02f32) { (0i32) } else { (-1i32) }) }) }) }) }) }) }) });
if (n >= (0i32)) {
let mut hop: f32 = (if (flat && (self.time.get() < 0.55f32)) { ((0.35f32 * ((math::abs_f64(math::sin_f64((((((self.time.get() - hit) / 0.17f32)) as f64) * std::f64::consts::PI)))) as f32)) * (1.0f32 - ((self.time.get() - hit) / 0.17f32))) } else { 0.0f32 });
let _ = self.pic_9(s, out, 1.13f32, hop, 0.2f32, 3.6f32, 3.6f32, (aura::K_HAMMER).wrapping_add(n), 0.6f32);
}
let mut d: i32 = self.step(hit, 0.07f32, (5i32));
if (d >= (0i32)) {
let _ = self.pic_9(s, out, 0.0f32, 0.0f32, 0.3f32, 4.2f32, 2.1f32, (aura::K_DUST).wrapping_add(d), 0.5f32);
}
if (flat && Burst::shows(self.time.get(), 1.05f32, 0.15f32)) {
let mut pop: f32 = (if ((self.time.get() - hit) < 0.1f32) { (0.6f32 + (7.0f32 * (self.time.get() - hit))) } else { (1.3f32 - (0.3f32 * ease_out((((self.time.get() - hit) - 0.1f32) / 0.12f32)))) });
let _ = self.pic_11(s, out, (-0.2f32), (2.7f32 - (0.75f32 * pop)), 0.5f32, (3.0f32 * pop), (1.5f32 * pop), aura::K_BONK, 0.15f32, 0.12f32, false);
}
if ((self.time.get() > 1.0f32) && Burst::shows(self.time.get(), 2.0f32, 0.35f32)) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l90: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (4i32))) { break 'l90; }
let mut a: f32 = ((self.time.get() * 5.0f32) + ((((k) as f32) * TAU) / 4.0f32));
let _ = self.pic_9(s, out, (0.6f32 * cos(a)), (0.55f32 + (0.12f32 * sin(a))), ((-0.4f32) * sin(a)), 0.3f32, 0.3f32, aura::K_STAR, 0.0f32);
}
}
}
}

pub fn draw_zapped(&self, mut s: Settings, mut out: &dyn Out) {
let mut hot: bool = ((self.time.get() > 0.32f32) && (self.time.get() < 1.0f32));
let mut beat: i32 = (((self.time.get() * 14.0f32)) as i32);
if ((self.time.get() < 1.75f32) || Burst::shows(self.time.get(), 2.0f32, 0.25f32)) {
let mut in_: f32 = ease_out((self.time.get() / 0.25f32));
let mut c: i32 = (if (hot && ((beat).wrapping_rem((3i32)) != (2i32))) { ((3i32)).wrapping_add((beat).wrapping_rem((2i32))) } else { ((((self.time.get() * 6.0f32)) as i32)).wrapping_rem((3i32)) });
let _ = self.pic_9(s, out, 0.0f32, (2.55f32 + ((1.0f32 - in_) * 1.2f32)), 0.1f32, (2.3f32 * in_), (2.3f32 * in_), (aura::A_CLOUD).wrapping_add(c), 0.5f32);
}
if hot {
let _ = self.pic_9(s, out, 0.0f32, (-0.75f32), 0.15f32, 1.9f32, 1.9f32, (aura::K_BOOM).wrapping_add((beat).wrapping_rem((3i32))), 0.5f32);
}
let mut b: i32 = self.step(1.0f32, 0.07f32, (8i32));
if (b >= (0i32)) {
let _ = self.pic_9(s, out, 0.0f32, (-1.1f32), 0.25f32, 3.4f32, 3.4f32, (aura::K_BOOM).wrapping_add(b), 0.5f32);
}
if hot {
let mut n: i32 = (beat).wrapping_rem((3i32));
let _ = self.pic_11(s, out, 0.05f32, 0.1f32, 0.2f32, 1.65f32, 3.15f32, (aura::K_STRIKE).wrapping_add(n), 0.5f32, 0.0f32, ((beat).wrapping_rem((2i32)) == (0i32)));
}
}

pub fn draw_abducted(&self, mut s: Settings, mut out: &dyn Out) {
let mut in_: f32 = ease_out((self.time.get() / 0.32f32));
let mut gone: f32 = math::max_f32(0.0f32, (self.time.get() - 1.75f32));
let mut side: f32 = (((-4.5f32) * (1.0f32 - in_)) + ((26.0f32 * gone) * gone));
let mut high: f32 = (((3.1f32 + (1.5f32 * (1.0f32 - in_))) + ((9.0f32 * gone) * gone)) + (0.06f32 * sin((self.time.get() * 6.0f32))));
let mut lit: bool = ((self.time.get() > 0.32f32) && (self.time.get() < 1.35f32));
if lit {
let mut w: f32 = (clamp01(((self.time.get() - 0.32f32) / 0.12f32)) * clamp01(((1.35f32 - self.time.get()) / 0.1f32)));
let _ = self.pic_9(s, out, 0.0f32, 0.0f32, (-0.1f32), (2.3f32 * w), 3.75f32, (aura::A_BEAM).wrapping_add(((((self.time.get() * 10.0f32)) as i32)).wrapping_rem((4i32))), 0.2f32);
}
let mut fall: f32 = (self.time.get() - 1.45f32);
if ((fall > 0.0f32) && Burst::shows(self.time.get(), 2.9f32, 0.3f32)) {
let mut y: f32 = (3.0f32 - ((11.0f32 * fall) * fall));
if (y < 0.0f32) {
let mut t: f32 = (fall - 0.522f32);
{ y = math::max_f32(0.0f32, ((1.6f32 * t) - ((6.0f32 * t) * t))); };
}
let _ = self.pic_9(s, out, 0.0f32, (y - 0.35f32), 0.1f32, 1.7f32, 1.7f32, aura::A_COW, 0.0f32);
}
if (gone < 0.6f32) {
let _ = self.pic_11(s, out, side, high, 0.2f32, 2.9f32, 2.9f32, (aura::A_SAUCER).wrapping_add(((((self.time.get() * 10.0f32)) as i32)).wrapping_rem((6i32))), 0.2f32, (if (gone > 0.0f32) { (-0.35f32) } else { (0.35f32 * (1.0f32 - in_)) }), false);
}
}

pub fn draw_highscore(&self, mut s: Settings, mut out: &dyn Out) {
let mut hit: f32 = 0.66f32;
let mut in_: f32 = ease_out((self.time.get() / 0.18f32));
let mut gone: f32 = math::max_f32(0.0f32, (self.time.get() - 1.35f32));
let mut side: f32 = (if (self.time.get() < 0.6f32) { ((0.7f32 * sin((self.time.get() * 11.0f32))) * in_) } else { ((0.7f32 * sin(6.6f32)) * math::max_f32(0.0f32, (1.0f32 - ((self.time.get() - 0.6f32) * 5.0f32)))) });
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l91: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (4i32))) { break 'l91; }
let mut t: f32 = ((self.time.get() - 0.14f32) - (0.13f32 * ((k) as f32)));
if ((t > 0.0f32) && (t < 0.13f32)) {
let mut from: f32 = (0.7f32 * sin(((0.14f32 + (0.13f32 * ((k) as f32))) * 11.0f32)));
let _ = self.pic_9(s, out, (from * (1.0f32 - (t / 0.13f32))), (3.0f32 - (13.0f32 * t)), 0.15f32, 0.12f32, 0.5f32, (aura::K_PILLAR).wrapping_add((1i32)), 0.2f32);
} else {
if ((t >= 0.13f32) && (t < 0.2f32)) {
let _ = self.pic_9(s, out, (0.2f32 * (((((k).wrapping_rem((2i32))).wrapping_mul((2i32))).wrapping_sub((1i32))) as f32)), 0.75f32, 0.2f32, 1.1f32, 1.1f32, (aura::K_BOOM).wrapping_add((1i32)), 0.3f32);
}
}
}
}
let mut n: i32 = self.step(hit, 0.075f32, (8i32));
if (n >= (0i32)) {
let _ = self.pic_9(s, out, 0.0f32, (-1.2f32), 0.25f32, 4.4f32, 4.4f32, (aura::K_BOOM).wrapping_add(n), 0.3f32);
}
let mut t: f32 = (self.time.get() - 1.04f32);
if ((t > 0.0f32) && Burst::shows(self.time.get(), 2.05f32, 0.3f32)) {
let mut pop: f32 = (if (t < 0.08f32) { (0.5f32 + (9.0f32 * t)) } else { (1.22f32 - (0.22f32 * ease_out(((t - 0.08f32) / 0.12f32)))) });
let _ = self.pic_9(s, out, 0.0f32, (1.3f32 + (0.5f32 * ease_out((t / 0.7f32)))), 0.4f32, (2.6f32 * pop), (1.3f32 * pop), aura::K_SCORE, 0.2f32);
}
if (gone < 0.5f32) {
let _ = self.pic_11(s, out, side, ((3.0f32 + (2.5f32 * (1.0f32 - in_))) + ((14.0f32 * gone) * gone)), 0.1f32, 1.15f32, 1.15f32, (aura::A_SHIP).wrapping_add(((((self.time.get() * 12.0f32)) as i32)).wrapping_rem((3i32))), 0.4f32, (if (gone > 0.0f32) { 0.0f32 } else { ((std::f64::consts::PI) as f32) }), false);
}
}

pub fn draw_ascended(&self, mut s: Settings, mut out: &dyn Out) {
let mut w: f32 = ((2.1f32 * math::min_f32(1.0f32, ((((((self.time.get() * 24.0f32)) as i32)) as f32) / 4.0f32))) * math::min_f32(1.0f32, (((math::max_i32((0i32), ((((2.35f32 - self.time.get()) * 24.0f32)) as i32))) as f32) / 4.0f32)));
if (w > 0.0f32) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l92: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (2i32))) { break 'l92; }
let _ = self.pic_9(s, out, 0.0f32, (4.2f32 * ((k) as f32)), (-0.3f32), w, 4.2f32, (aura::K_RAY).wrapping_add(((((self.time.get() * 6.0f32)) as i32)).wrapping_rem((2i32))), 0.15f32);
}
}
}
let mut t: f32 = (self.time.get() - 0.2f32);
if (t > 0.0f32) {
let mut up: f32 = ((0.2f32 + (0.8f32 * t)) + ((0.75f32 * t) * t));
let mut k: f32 = clamp01((t / 0.12f32));
let _ = self.pic_9(s, out, (0.16f32 * sin((t * 4.0f32))), (up - 0.5f32), 0.1f32, (2.5f32 * k), (2.5f32 * k), (aura::K_ANGEL).wrapping_add(((((self.time.get() * 9.0f32)) as i32)).wrapping_rem((4i32))), 0.1f32);
}
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l93: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (7i32))) { break 'l93; }
let mut n: i32 = self.step((0.25f32 + (0.24f32 * ((k) as f32))), 0.09f32, (4i32));
if (n >= (0i32)) {
let _ = self.pic_9(s, out, (0.95f32 * sin((((k) as f32) * 2.4f32))), ((0.5f32 + (0.35f32 * ((k) as f32))) + (((((k).wrapping_mul((5i32))).wrapping_rem((3i32))) as f32) * 0.3f32)), 0.25f32, 0.5f32, 0.5f32, (aura::K_GLINT).wrapping_add(n), 0.1f32);
}
}
}
}

pub fn draw_samurai(&self, mut s: Settings, mut out: &dyn Out) {
let mut turn: Arr<f32> = Arr::of(vec![0.62f32, (-0.55f32), 1.35f32]);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l94: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (3i32))) { break 'l94; }
let mut from: f32 = (0.05f32 + (0.15f32 * ((k) as f32)));
let mut n: i32 = self.step(from, 0.055f32, (4i32));
if (n >= (0i32)) {
let _ = self.pic_11(s, out, 0.0f32, (-0.6f32), (0.3f32 + (0.04f32 * ((k) as f32))), 5.2f32, 3.2f32, (aura::K_SLASH).wrapping_add(n), 0.5f32, turn.clone().get(k), false);
}
}
}
let mut t: f32 = (self.time.get() - 0.5f32);
if (t < 0.0f32) {
return;
}
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l95: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (34i32))) { break 'l95; }
let mut a: f32 = (((k) as f32) * 2.4f32);
let mut far: f32 = ((0.5f32 + ((1.5f32 * ((((k).wrapping_mul((7i32))).wrapping_rem((10i32))) as f32)) / 10.0f32)) * ease_out((t / 0.7f32)));
let mut swing: f32 = (a + (0.9f32 * t));
let mut y: f32 = (((1.0f32 + ((1.5f32 * sin((((k) as f32) * 1.7f32))) * ease_out((t / 0.5f32)))) - (((0.55f32 * t) * t) * (0.7f32 + (0.1f32 * (((k).wrapping_rem((5i32))) as f32))))) + (0.06f32 * sin(((t * 7.0f32) + ((k) as f32)))));
if ((y < 0.05f32) || (t > (1.25f32 + (0.025f32 * (((k).wrapping_rem((17i32))) as f32))))) {
continue 'l95;
}
let mut size: f32 = (0.24f32 + (0.05f32 * (((k).wrapping_rem((4i32))) as f32)));
let _ = self.pic_11(s, out, (far * cos(swing)), y, (far * sin(swing)), size, size, (aura::K_PETAL).wrapping_add((((((self.time.get() * 8.0f32)) as i32)).wrapping_add(k)).wrapping_rem((3i32))), 0.3f32, (a + ((((((self.time.get() * 8.0f32)) as i32)) as f32) * 0.5f32)), ((k).wrapping_rem((2i32)) == (0i32)));
}
}
if Burst::shows(self.time.get(), 1.75f32, 0.25f32) {
let mut in_: f32 = clamp01((t / 0.1f32));
let _ = self.pic_9(s, out, 0.0f32, 0.1f32, 0.45f32, (2.0f32 * in_), (2.0f32 * in_), aura::K_KATANA, 0.0f32);
let mut g: i32 = self.step(0.72f32, 0.07f32, (4i32));
if (g >= (0i32)) {
let mut q: f32 = ((self.time.get() - 0.72f32) / 0.28f32);
let _ = self.pic_9(s, out, ((-0.15f32) + (0.85f32 * q)), (0.65f32 + (0.85f32 * q)), 0.6f32, 0.9f32, 0.9f32, (aura::K_GLINT).wrapping_add(g), 0.0f32);
}
}
}

pub fn draw_sevens(&self, mut s: Settings, mut out: &dyn Out) {
let mut in_: f32 = (if (self.time.get() < 0.14f32) { (ease_out((self.time.get() / 0.14f32)) * 1.12f32) } else { (1.0f32 + (0.12f32 * math::max_f32(0.0f32, (1.0f32 - ((self.time.get() - 0.14f32) / 0.08f32))))) });
let mut size: f32 = ((3.0f32 * in_) * clamp01(((2.65f32 - self.time.get()) / 0.12f32)));
let mut won: f32 = (self.time.get() - 1.2f32);
let mut shake: f32 = (if ((self.time.get() > 0.35f32) && (self.time.get() < 1.2f32)) { (0.02f32 * ((((((self.time.get() * 24.0f32)) as i32)).wrapping_rem((2i32))) as f32)) } else { 0.0f32 });
let mut hop: f32 = (if ((won > 0.0f32) && (won < 0.2f32)) { (0.25f32 * sin(((won / 0.2f32) * ((std::f64::consts::PI) as f32)))) } else { 0.0f32 });
if (size <= 0.0f32) {
return;
}
let mut px: f32 = (size / 48.0f32);
let mut lamps: i32 = (if (won > 0.0f32) { (((((self.time.get() * 9.0f32)) as i32)).wrapping_rem((2i32))).wrapping_mul((2i32)) } else { (((((self.time.get() * 5.0f32)) as i32)).wrapping_rem((2i32))).wrapping_mul((2i32)) });
let _ = self.pic_9(s, out, (shake + (3.0f32 * px)), hop, 0.1f32, size, size, (aura::K_SLOT).wrapping_add((if ((self.time.get() > 0.22f32) && (self.time.get() < 0.5f32)) { (1i32) } else { lamps })), 0.6f32);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l96: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (3i32))) { break 'l96; }
let mut stop: f32 = (0.7f32 + (0.22f32 * ((k) as f32)));
let mut drop: f32 = 0.0f32;
let mut n: i32;
if (self.time.get() >= stop) {
{ n = (0i32); };
{ drop = ((0.8f32 * math::max_f32(0.0f32, (1.0f32 - ((self.time.get() - stop) / 0.08f32)))) * px); };
} else {
{ n = (if (self.time.get() < 0.35f32) { ((1i32)).wrapping_add((k).wrapping_rem((2i32))) } else { (if ((((((self.time.get() * 22.0f32) + ((k) as f32))) as i32)).wrapping_rem((2i32)) == (0i32)) { (3i32) } else { (((((self.time.get() * 11.0f32) + ((k) as f32))) as i32)).wrapping_rem((3i32)) }) }); };
}
let _ = self.pic_9(s, out, (shake + ((((((12i32)).wrapping_mul(k)).wrapping_sub((12i32))) as f32) * px)), ((hop + (19.0f32 * px)) + drop), 0.14f32, (12.0f32 * px), (12.0f32 * px), (aura::K_REEL).wrapping_add(n), 0.0f32);
}
}
if (won > 0.0f32) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l97: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (40i32))) { break 'l97; }
let mut t: f32 = (won - (0.028f32 * ((k) as f32)));
if (t <= 0.0f32) {
continue 'l97;
}
let mut tray: bool = ((k).wrapping_rem((4i32)) == (3i32));
let mut way: f32 = (((((k).wrapping_rem((2i32))).wrapping_mul((2i32))).wrapping_sub((1i32))) as f32);
let mut x: f32 = (if tray { ((0.9f32 * sin((((k) as f32) * 2.4f32))) * t) } else { (way * (0.5f32 + ((1.5f32 + ((1.3f32 * ((((k).wrapping_mul((3i32))).wrapping_rem((7i32))) as f32)) / 7.0f32)) * t))) });
let mut y: f32 = (if tray { ((0.4f32 + (1.0f32 * t)) - ((6.0f32 * t) * t)) } else { ((2.5f32 + ((2.0f32 + ((1.8f32 * ((((k).wrapping_mul((3i32))).wrapping_rem((5i32))) as f32)) / 5.0f32)) * t)) - ((6.5f32 * t) * t)) });
if (y > 0.0f32) {
let _ = self.pic_9(s, out, x, y, (0.3f32 + (if tray { (1.2f32 * t) } else { ((0.6f32 * cos((((k) as f32) * 2.4f32))) * t) })), 0.36f32, 0.36f32, (aura::K_COIN).wrapping_add((((((self.time.get() * 14.0f32)) as i32)).wrapping_add(k)).wrapping_rem((4i32))), 0.0f32);
}
}
}
if Burst::shows(self.time.get(), 2.5f32, 0.3f32) {
let mut pop: f32 = (if (won < 0.08f32) { (0.5f32 + (9.0f32 * won)) } else { (1.22f32 - (0.22f32 * ease_out(((won - 0.08f32) / 0.12f32)))) });
let _ = self.pic_9(s, out, 0.0f32, ((3.75f32 - (0.75f32 * pop)) + (0.05f32 * ((((((self.time.get() * 8.0f32)) as i32)).wrapping_rem((2i32))) as f32))), 0.4f32, (3.0f32 * pop), (1.5f32 * pop), aura::K_JACKPOT, 0.1f32);
}
}
}

pub fn draw_shark(&self, mut s: Settings, mut out: &dyn Out) {
let mut n: i32 = (if (self.time.get() < 0.08f32) { (0i32) } else { (if (self.time.get() < 0.16f32) { (1i32) } else { (if (self.time.get() < 0.42f32) { (2i32) } else { (if (self.time.get() < 0.8f32) { (3i32) } else { (if (self.time.get() < 0.92f32) { (4i32) } else { (if (self.time.get() < 1.0f32) { (0i32) } else { (-1i32) }) }) }) }) }) });
if (n >= (0i32)) {
let mut shake: f32 = (if ((self.time.get() > 0.46f32) && (self.time.get() < 0.8f32)) { (0.09f32 * ((((((((self.time.get() * 18.0f32)) as i32)).wrapping_rem((2i32))).wrapping_mul((2i32))).wrapping_sub((1i32))) as f32)) } else { 0.0f32 });
let _ = self.pic_9(s, out, shake, 0.0f32, 0.15f32, 4.2f32, 4.2f32, (aura::K_SHARK).wrapping_add(n), 0.7f32);
}
let mut w: i32 = self.step(0.96f32, 0.17f32, (3i32));
if (w >= (0i32)) {
let _ = self.pic_9(s, out, 0.0f32, 0.0f32, 0.2f32, 3.8f32, (if (w == (0i32)) { 2.6f32 } else { 3.4f32 }), ((aura::K_SURF).wrapping_add((7i32))).wrapping_add(w), 0.4f32);
}
}

pub fn draw_swordrain(&self, mut s: Settings, mut out: &dyn Out) {
let mut sides: Arr<f32> = Arr::of(vec![(-1.25f32), 0.95f32, (-0.45f32), 1.5f32, 0.35f32, (-1.75f32), (-0.9f32)]);
let mut fronts: Arr<f32> = Arr::of(vec![0.2f32, (-0.35f32), (-0.6f32), 0.3f32, 0.55f32, (-0.2f32), 0.6f32]);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l98: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (7i32))) { break 'l98; }
let _ = self.stab(s, out, sides.clone().get(k), fronts.clone().get(k), (0.12f32 + (0.075f32 * ((k) as f32))), (0.9f32 + (0.1f32 * (((k).wrapping_rem((3i32))) as f32))), (0.16f32 * sin((((k) as f32) * 2.1f32))), (1.45f32 + (0.04f32 * ((k) as f32))));
}
}
let _ = self.stab(s, out, 0.0f32, 0.1f32, 0.8f32, 1.9f32, 0.0f32, 1.75f32);
let mut d: i32 = self.step(0.8f32, 0.07f32, (5i32));
if (d >= (0i32)) {
let _ = self.pic_9(s, out, 0.0f32, 0.0f32, 0.35f32, 4.8f32, 2.4f32, (aura::K_DUST).wrapping_add(d), 0.5f32);
}
}

pub fn stab(&self, mut s: Settings, mut out: &dyn Out, mut side: f32, mut front: f32, mut hit: f32, mut w: f32, mut lean: f32, mut until: f32) {
let mut t: f32 = (self.time.get() - hit);
if ((t < (-0.14f32)) || (!Burst::shows(self.time.get(), until, 0.2f32))) {
return;
}
let mut high: f32 = (if (t < 0.0f32) { ((-t) * 34.0f32) } else { 0.0f32 });
let mut quiver: f32 = (if ((t > 0.0f32) && (t < 0.25f32)) { ((0.06f32 * (1.0f32 - (t / 0.25f32))) * ((((((((t * 30.0f32)) as i32)).wrapping_rem((2i32))).wrapping_mul((2i32))).wrapping_sub((1i32))) as f32)) } else { 0.0f32 });
let _ = self.pic_11(s, out, side, (high - (0.12f32 * w)), front, w, (2.0f32 * w), aura::K_SWORD, 0.9f32, (lean + quiver), false);
let mut g: i32 = self.step(hit, 0.05f32, (4i32));
if ((g >= (0i32)) && (w < 1.5f32)) {
let _ = self.pic_9(s, out, side, (-0.3f32), (front + 0.05f32), 0.9f32, 0.9f32, (aura::K_GLINT).wrapping_add(g), 0.0f32);
}
}

pub fn draw_volcano(&self, mut s: Settings, mut out: &dyn Out) {
let mut hit: f32 = 0.4f32;
let mut n: i32 = (if (self.time.get() < 0.1f32) { (0i32) } else { (if (self.time.get() < 0.22f32) { (1i32) } else { (if (self.time.get() < hit) { (2i32) } else { (if (self.time.get() < 0.6f32) { (3i32) } else { (if (self.time.get() < 0.85f32) { (4i32) } else { (if (self.time.get() < 2.05f32) { (5i32) } else { (if (self.time.get() < 2.15f32) { (2i32) } else { (if (self.time.get() < 2.25f32) { (1i32) } else { (if (self.time.get() < 2.33f32) { (0i32) } else { (-1i32) }) }) }) }) }) }) }) }) });
let mut size: f32 = 4.0f32;
let mut top: f32 = ((size * 27.0f32) / 48.0f32);
let mut shake: f32 = (if (self.time.get() < hit) { (0.04f32 * ((((((((self.time.get() * 30.0f32)) as i32)).wrapping_rem((2i32))).wrapping_mul((2i32))).wrapping_sub((1i32))) as f32)) } else { 0.0f32 });
if ((self.time.get() > hit) && (self.time.get() < 2.0f32)) {
let mut f: i32 = (if (self.time.get() < (hit + 0.18f32)) { ((((self.time.get() - hit) / 0.06f32)) as i32) } else { (if (self.time.get() < 1.8f32) { ((3i32)).wrapping_add(((((self.time.get() * 13.0f32)) as i32)).wrapping_rem((4i32))) } else { math::min_i32((9i32), ((7i32)).wrapping_add(((((self.time.get() - 1.8f32) / 0.07f32)) as i32))) }) });
let _ = self.pic_9(s, out, 0.0f32, (top - 0.15f32), 0.05f32, 1.15f32, 2.3f32, (aura::K_PILLAR).wrapping_add(f), 0.4f32);
}
if (n >= (0i32)) {
let _ = self.pic_9(s, out, shake, 0.0f32, 0.1f32, size, size, (aura::K_VOLCANO).wrapping_add(n), 0.5f32);
}
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l99: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (18i32))) { break 'l99; }
let mut t: f32 = ((self.time.get() - hit) - (0.07f32 * ((k) as f32)));
if (t <= 0.0f32) {
continue 'l99;
}
let mut y: f32 = ((top + ((3.6f32 + ((1.6f32 * ((((k).wrapping_mul((3i32))).wrapping_rem((5i32))) as f32)) / 5.0f32)) * t)) - ((6.0f32 * t) * t));
if (y > 0.0f32) {
let mut w: f32 = (0.32f32 + (0.1f32 * (((k).wrapping_rem((3i32))) as f32)));
let _ = self.pic_9(s, out, ((2.0f32 * sin((((k) as f32) * 2.4f32))) * t), y, (0.3f32 + ((1.2f32 * cos((((k) as f32) * 2.4f32))) * t)), w, w, (aura::K_LAVA).wrapping_add((((((self.time.get() * 12.0f32)) as i32)).wrapping_add(k)).wrapping_rem((2i32))), 0.4f32);
}
}
}
let mut b: i32 = self.step(hit, 0.055f32, (4i32));
if (b >= (0i32)) {
let _ = self.pic_9(s, out, 0.0f32, (top - 1.5f32), 0.3f32, 3.0f32, 3.0f32, (aura::K_BOOM).wrapping_add(b), 0.3f32);
}
}

pub fn draw_kraken(&self, mut s: Settings, mut out: &dyn Out) {
let _ = self.arm(s, out, (-0.75f32), (-0.45f32), 0.1f32, 3.2f32, false);
let _ = self.arm(s, out, 0.75f32, (-0.4f32), 0.16f32, 3.2f32, true);
let _ = self.arm(s, out, (-1.15f32), 0.25f32, 0.0f32, 3.7f32, false);
let _ = self.arm(s, out, 1.15f32, 0.3f32, 0.06f32, 3.7f32, true);
let mut d: i32 = self.step(0.86f32, 0.07f32, (5i32));
if (d >= (0i32)) {
let _ = self.pic_9(s, out, 0.0f32, 0.0f32, 0.6f32, 5.0f32, 2.5f32, (aura::K_DUST).wrapping_add(d), 0.5f32);
}
let mut w: i32 = self.step(0.86f32, 0.14f32, (3i32));
if (w >= (0i32)) {
let _ = self.pic_9(s, out, 0.0f32, 0.0f32, 0.0f32, 3.6f32, 3.6f32, ((aura::K_SURF).wrapping_add((7i32))).wrapping_add(w), 0.4f32);
}
}

pub fn arm(&self, mut s: Settings, mut out: &dyn Out, mut side: f32, mut front: f32, mut late: f32, mut size: f32, mut flip: bool) {
let mut t: f32 = (self.time.get() - late);
let mut n: i32;
if (t < 0.0f32) {
return;
}
if (self.time.get() < (0.72f32 + (late / 2.0f32))) {
{ n = (if (t < 0.08f32) { (0i32) } else { (if (t < 0.16f32) { (1i32) } else { ((2i32)).wrapping_add(((((t * 7.0f32)) as i32)).wrapping_rem((2i32))) }) }); };
} else {
if (self.time.get() < (0.82f32 + (late / 2.0f32))) {
{ n = (4i32); };
} else {
let mut u: f32 = ((self.time.get() - 1.35f32) - late);
{ n = (if (u < 0.0f32) { (5i32) } else { (if (u < 0.1f32) { (4i32) } else { (if (u < 0.2f32) { (1i32) } else { (if (u < 0.3f32) { (0i32) } else { (-1i32) }) }) }) }); };
}
}
if (n >= (0i32)) {
let _ = self.pic_11(s, out, (side + ((((((if flip { (-1i32) } else { (1i32) })) as f32) * size) * 14.0f32) / 48.0f32)), 0.0f32, front, size, size, (aura::K_TENTACLE).wrapping_add(n), 0.7f32, 0.0f32, flip);
}
}

pub fn draw_fireworks(&self, mut s: Settings, mut out: &dyn Out) {
let mut sides: Arr<f32> = Arr::of(vec![(-1.05f32), 1.15f32, (-0.2f32), 0.1f32]);
let mut highs: Arr<f32> = Arr::of(vec![2.6f32, 3.1f32, 3.9f32, 2.7f32]);
let mut sizes: Arr<f32> = Arr::of(vec![2.6f32, 2.8f32, 3.0f32, 4.6f32]);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l100: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (4i32))) { break 'l100; }
let mut from: f32 = (if (k == (3i32)) { 0.95f32 } else { (0.2f32 * ((k) as f32)) });
let mut t: f32 = (self.time.get() - from);
if (t < 0.0f32) {
continue 'l100;
}
let mut fly: f32 = 0.36f32;
if (t < fly) {
let mut q: f32 = ease_out((t / fly));
let _ = self.pic_11(s, out, (sides.clone().get(k) * q), ((highs.clone().get(k) - 0.5f32) * q), 0.1f32, 0.45f32, 0.63f32, aura::K_ROCKET, 0.0f32, 0.0f32, false);
if (q > 0.12f32) {
let _ = self.pic_9(s, out, (sides.clone().get(k) * (q - 0.12f32)), (((highs.clone().get(k) - 0.5f32) * (q - 0.12f32)) - 0.2f32), 0.05f32, 0.3f32, 0.3f32, (aura::K_LAVA).wrapping_add(((((self.time.get() * 20.0f32)) as i32)).wrapping_rem((2i32))), 0.3f32);
}
continue 'l100;
}
let mut n: i32 = (if (t < (fly + 0.06f32)) { (0i32) } else { ((1i32)).wrapping_add(self.step(((from + fly) + 0.06f32), (if (k == (3i32)) { 0.15f32 } else { 0.11f32 }), (4i32))) });
if ((n == (0i32)) && (t >= (fly + 0.06f32))) {
continue 'l100;
}
let mut fall: f32 = ((0.35f32 * (t - fly)) * (t - fly));
let _ = self.pic_9(s, out, sides.clone().get(k), ((highs.clone().get(k) - (sizes.clone().get(k) / 2.0f32)) - fall), (0.1f32 + (0.05f32 * ((k) as f32))), sizes.clone().get(k), sizes.clone().get(k), ((aura::K_SHELL).wrapping_add(((k).wrapping_rem((2i32))).wrapping_mul((5i32)))).wrapping_add(n), (((k).wrapping_rem((2i32))) as f32));
if ((k == (3i32)) && (n > (1i32))) {
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l101: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (9i32))) { break 'l101; }
let mut g: i32 = self.step((((from + fly) + 0.22f32) + (0.035f32 * ((i) as f32))), 0.06f32, (4i32));
if (g >= (0i32)) {
let mut a: f32 = (((i) as f32) * 2.4f32);
let mut r: f32 = (0.8f32 + ((0.9f32 * ((((i).wrapping_mul((5i32))).wrapping_rem((9i32))) as f32)) / 9.0f32));
let _ = self.pic_9(s, out, (sides.clone().get(k) + (r * cos(a))), (((highs.clone().get(k) + (r * sin(a))) - 0.25f32) - fall), 0.4f32, 0.5f32, 0.5f32, (aura::K_GLINT).wrapping_add(g), 0.2f32);
}
}
}
}
}
}
}
}

pub fn defaults(mut kind: Kind) -> Arr<i32> {
return (match kind {
Kind::SHATTER => Arr::of(vec![(15136767i32), (6080767i32)]),
Kind::ORBITAL => Arr::of(vec![(15793151i32), (16731453i32)]),
Kind::BLACKHOLE => Arr::of(vec![(14858495i32), (8006655i32)]),
Kind::PHOENIX => Arr::of(vec![(16769402i32), (16730652i32)]),
Kind::REAPER => Arr::of(vec![(13172714i32), (2084746i32)]),
Kind::GLITCH => Arr::of(vec![(4190463i32), (16728024i32)]),
Kind::SUPERNOVA => Arr::of(vec![(16774358i32), (16742973i32)]),
Kind::FROSTBITE => Arr::of(vec![(15792895i32), (6076671i32)]),
Kind::METEOR => Arr::of(vec![(16765562i32), (16730652i32)]),
Kind::TORNADO => Arr::of(vec![(15004415i32), (9414856i32)]),
Kind::GRAVE => Arr::of(vec![(14212326i32), (9207039i32)]),
Kind::THUNDER => Arr::of(vec![(16054527i32), (7310591i32)]),
Kind::SHADOW => Arr::of(vec![(2758200i32), (16722506i32)]),
Kind::KATANA => Arr::of(vec![(16777215i32), (16744371i32)]),
Kind::JACKPOT => Arr::of(vec![(16773544i32), (16758062i32)]),
Kind::VOXELBREAK => Arr::of(vec![(14680052i32), (2475936i32)]),
Kind::LINECLEAR => Arr::of(vec![(3528434i32), (11033840i32)]),
Kind::CUBEROCKET => Arr::of(vec![(16771179i32), (16732064i32)]),
Kind::GG => Arr::of(vec![(16773754i32), (16753183i32)]),
Kind::VORTEX => Arr::of(vec![(14137599i32), (6960616i32)]),
Kind::NUKE => Arr::of(vec![(16774064i32), (15753754i32)]),
Kind::HELLFIRE => Arr::of(vec![(16771186i32), (15220764i32)]),
Kind::MANEATER => Arr::of(vec![(16735370i32), (12855900i32)]),
Kind::TSUNAMI => Arr::of(vec![(9429247i32), (1862864i32)]),
Kind::COMBO => Arr::of(vec![(16735370i32), (13114960i32)]),
Kind::BONK => Arr::of(vec![(16761390i32), (13777466i32)]),
Kind::ZAPPED => Arr::of(vec![(6862079i32), (3428576i32)]),
Kind::ABDUCTED => Arr::of(vec![(6094746i32), (12174042i32)]),
Kind::HIGHSCORE => Arr::of(vec![(6094698i32), (16742940i32)]),
Kind::ASCENDED => Arr::of(vec![(16774048i32), (16765498i32)]),
Kind::SAMURAI => Arr::of(vec![(16769262i32), (15751830i32)]),
Kind::SEVENS => Arr::of(vec![(16774064i32), (15216698i32)]),
Kind::SHARK => Arr::of(vec![(9429247i32), (5141398i32)]),
Kind::SWORDRAIN => Arr::of(vec![(14081774i32), (4106495i32)]),
Kind::VOLCANO => Arr::of(vec![(16771186i32), (15220764i32)]),
Kind::KRAKEN => Arr::of(vec![(12483824i32), (9061576i32)]),
Kind::FIREWORKS => Arr::of(vec![(16758062i32), (15220874i32)]),
});
}

pub fn accent(mut kind: Kind, mut s: Settings) -> i32 {
return aura::color_5_isfff(defaults(kind), s, 0.7f32, 0.0f32, 0.0f32);
}

pub fn duration(mut kind: Kind) -> f32 {
return (match kind {
Kind::PHOENIX | Kind::REAPER | Kind::SUPERNOVA | Kind::GRAVE | Kind::TORNADO => 2.6f32,
Kind::BLACKHOLE | Kind::GG => 2.4f32,
Kind::LINECLEAR | Kind::VORTEX => 2.3f32,
Kind::CUBEROCKET => 2.1f32,
Kind::NUKE => 2.5f32,
Kind::HELLFIRE => 2.2f32,
Kind::MANEATER => 2.2f32,
Kind::TSUNAMI => 1.9f32,
Kind::COMBO => 1.2f32,
Kind::BONK => 2.1f32,
Kind::ZAPPED => 2.0f32,
Kind::ABDUCTED => 2.4f32,
Kind::HIGHSCORE => 2.1f32,
Kind::ASCENDED => 2.4f32,
Kind::SAMURAI => 2.2f32,
Kind::SEVENS => 2.7f32,
Kind::SHARK => 1.5f32,
Kind::SWORDRAIN => 2.0f32,
Kind::VOLCANO => 2.4f32,
Kind::KRAKEN => 1.9f32,
Kind::FIREWORKS => 2.1f32,
_ => 2.2f32,
});
}

pub fn preview_framing(mut kind: Kind) -> Arr<f32> {
return (match kind {
Kind::PHOENIX => Arr::of(vec![2.7f32, 1.55f32]),
Kind::SUPERNOVA | Kind::TORNADO => Arr::of(vec![1.6f32, 1.3f32]),
Kind::JACKPOT | Kind::GRAVE => Arr::of(vec![1.4f32, 1.0f32]),
Kind::CUBEROCKET => Arr::of(vec![1.9f32, 1.3f32]),
Kind::NUKE => Arr::of(vec![2.3f32, 1.45f32]),
Kind::HELLFIRE => Arr::of(vec![2.0f32, 1.25f32]),
Kind::MANEATER => Arr::of(vec![1.5f32, 1.1f32]),
Kind::TSUNAMI => Arr::of(vec![1.7f32, 1.2f32]),
Kind::COMBO => Arr::of(vec![1.3f32, 1.1f32]),
Kind::BONK => Arr::of(vec![1.6f32, 1.15f32]),
Kind::ZAPPED => Arr::of(vec![1.8f32, 1.2f32]),
Kind::ABDUCTED => Arr::of(vec![2.4f32, 1.5f32]),
Kind::HIGHSCORE => Arr::of(vec![1.9f32, 1.25f32]),
Kind::ASCENDED => Arr::of(vec![1.9f32, 1.3f32]),
Kind::SAMURAI => Arr::of(vec![1.5f32, 1.1f32]),
Kind::SEVENS => Arr::of(vec![1.9f32, 1.25f32]),
Kind::SHARK => Arr::of(vec![1.8f32, 1.2f32]),
Kind::SWORDRAIN => Arr::of(vec![1.7f32, 1.2f32]),
Kind::VOLCANO => Arr::of(vec![2.2f32, 1.4f32]),
Kind::KRAKEN => Arr::of(vec![1.7f32, 1.25f32]),
Kind::FIREWORKS => Arr::of(vec![2.5f32, 1.5f32]),
Kind::VOXELBREAK | Kind::LINECLEAR | Kind::GG | Kind::VORTEX => Arr::of(vec![1.2f32, 1.0f32]),
_ => Arr::of(vec![1.6f32, 1.0f32]),
});
}

pub fn highlight(mut kind: Kind) -> f32 {
return (match kind {
Kind::SHATTER | Kind::KATANA => 0.25f32,
Kind::THUNDER => 0.12f32,
Kind::ORBITAL => 0.55f32,
Kind::SUPERNOVA | Kind::METEOR => 0.65f32,
Kind::REAPER => 0.6f32,
Kind::PHOENIX => 1.6f32,
Kind::GRAVE => 1.2f32,
Kind::VOXELBREAK => 0.45f32,
Kind::LINECLEAR => 0.68f32,
Kind::CUBEROCKET | Kind::VORTEX => 0.95f32,
Kind::GG => 0.9f32,
Kind::NUKE => 1.0f32,
Kind::HELLFIRE => 1.05f32,
Kind::MANEATER => 0.4f32,
Kind::TSUNAMI => 0.62f32,
Kind::COMBO => 0.7f32,
Kind::BONK => 0.62f32,
Kind::ZAPPED => 0.4f32,
Kind::ABDUCTED => 0.8f32,
Kind::HIGHSCORE => 0.82f32,
Kind::ASCENDED => 1.1f32,
Kind::SAMURAI => 0.62f32,
Kind::SEVENS => 1.35f32,
Kind::SHARK => 0.34f32,
Kind::SWORDRAIN => 0.85f32,
Kind::VOLCANO => 1.0f32,
Kind::KRAKEN => 0.6f32,
Kind::FIREWORKS => 0.95f32,
_ => 1.0f32,
});
}

pub fn sin(mut a: f32) -> f32 {
return ((math::sin_f64(((a) as f64))) as f32);
}

pub fn cos(mut a: f32) -> f32 {
return ((math::cos_f64(((a) as f64))) as f32);
}

pub fn clamp01(mut x: f32) -> f32 {
return math::max_f32(0.0f32, math::min_f32(1.0f32, x));
}

pub fn ease(mut x: f32) -> f32 {
{ x = clamp01(x); };
return ((x * x) * (3.0f32 - (2.0f32 * x)));
}

pub fn ease_out(mut x: f32) -> f32 {
{ x = clamp01(x); };
return (1.0f32 - (((1.0f32 - x) * (1.0f32 - x)) * (1.0f32 - x)));
}

pub fn fade_after(mut t: f32, mut from: f32, mut length: f32) -> f32 {
return (if (t < from) { 0.0f32 } else { clamp01((1.0f32 - ((t - from) / length))) });
}
