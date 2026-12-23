//! `createIdleViewer`: Home's player - every body part posed each frame by a calm idle (breathing, arm swing, the
//! head looking around, glances, a bounce), a wave and emotes on request, studio light, the cloak and wings riding
//! on the body. Drag to turn; it eases back.

use std::cell::{Cell, RefCell};
use std::rc::Rc;
use std::sync::Arc;
use std::time::Instant;

use velo_core::data::emotes::{Animation, Folds};
use velo_core::data::gif_frames;

use super::bend::BendLimb;
use super::emote::{jointed_model, Joint};
use super::model::*;
use super::{animate_cape, Decorate, Viewer};
use crate::color::Rgba;
use crate::emote_figure;
use crate::event::EventType;
use crate::node::{Cursor, NodeId};
use crate::scene3d::view::{sub_scene, while_shown};
use crate::scene3d::{CullFace, Material, Mesh, Scene3D, Texture, Transform, TransformId, N3};
use crate::ui::Ui;
use crate::wings3d::Motion;

thread_local! {
    static PARTY_HAT: Cell<bool> = const { Cell::new(false) };
}

/// Set on the player's Velo birthday (`EasterEggs.birthday`): the idle player wears a party hat.
pub fn set_party_hat(on: bool) {
    PARTY_HAT.with(|p| p.set(on));
}

pub fn party_hat_on() -> bool {
    PARTY_HAT.with(Cell::get)
}

/// A striped party hat on the head (`top` is the head's top in head space), slightly tilted, with a pom-pom.
fn party_hat(s: &mut Scene3D, top: f64) -> N3 {
    const SEGMENTS: usize = 24;
    let (radius, height) = (3.1, 7.5);
    let mut mesh = Mesh::new();
    mesh.points.extend_from_slice(&[0.0, (top - height) as f32, 0.0]);
    for k in 0..=SEGMENTS {
        let a = std::f64::consts::PI * 2.0 * k as f64 / SEGMENTS as f64;
        mesh.points.extend_from_slice(&[(a.cos() * radius) as f32, top as f32, (a.sin() * radius) as f32]);
    }
    mesh.tex_coords.extend_from_slice(&[0.5, 0.0]);
    for k in 0..=SEGMENTS {
        mesh.tex_coords.extend_from_slice(&[k as f32 / SEGMENTS as f32, 1.0]);
    }
    for k in 0..SEGMENTS as i32 {
        mesh.faces.extend_from_slice(&[0, 0, k + 2, k + 2, k + 1, k + 1]);
    }
    // diagonal stripes in party colours
    let colours = [0xFFFF_4D6Du32, 0xFFFF_D84D, 0xFF4D_C9FF, 0xFF9D_6BFF];
    let stripes: Vec<u32> = (0..64 * 64).map(|i| colours[((i % 64 + i / 64) / 8) % 4]).collect();
    let mesh = s.add_mesh(mesh);
    let material = s.add_material(Material { diffuse_map: Some(Texture::from_argb(64, 64, &stripes)), ..Default::default() });
    let cone = s.mesh_view(mesh, material);
    s.set_cull_face(cone, CullFace::None);
    let cream = s.add_material(Material::color(Rgba::rgb(0xff, 0xf6, 0xd8)));
    let pompom = s.sphere(0.9, cream);
    s.set_translate_y(pompom, top - height);
    let hat = s.group();
    s.add_children(hat, &[cone, pompom]);
    s.add_transform(hat, Transform::Rotate { angle: -12.0, pivot: [0.0, top, 0.0], axis: [0.0, 0.0, 1.0] });
    hat
}

/// The scene of the idle player.
pub(crate) struct IdleScene {
    pub scene: Scene3D,
    pub root: N3,
    pub model: N3,
    pub rig: N3,
    pub camera: N3,
    pub yaw: TransformId,
    pub joints: Vec<Joint>,
    pub limbs: Vec<BendLimb>,
    /// Rides on the body: cloak and wings.
    pub on_body: N3,
    /// One group per joint (head, body, arms, legs) that turns with it, for bodywear.
    pub bones: [N3; 6],
    /// Lays the whole player down (gliding, swimming), about its middle.
    pub tilt: TransformId,
}

pub(crate) fn idle_scene(skin: &Skin, slim: bool, hat: bool) -> IdleScene {
    let mut scene = Scene3D::new();
    let (model, joints, limbs) = jointed_model(&mut scene, skin, slim, |s, i, group, local| {
        if i == 0 && hat {
            // a part's `cy` is its top; the tilted rim sinks into the hair
            let h = party_hat(s, local.cy + 0.55);
            s.add_child(group, h);
        }
    });
    // the cloak and the wings ride on the body: same joint transforms, then back into model space
    let on_body = scene.group();
    scene.share_transforms(on_body, &[joints[1].lift, joints[1].rotate[0], joints[1].rotate[1], joints[1].rotate[2]]);
    let j = JOINTS[1];
    scene.add_transform(on_body, Transform::Translate([-j[0], -j[1], -j[2]]));
    scene.add_child(model, on_body);
    let bones = std::array::from_fn(|i| {
        let g = scene.group();
        scene.share_transforms(g, &[joints[i].lift, joints[i].rotate[0], joints[i].rotate[1], joints[i].rotate[2]]);
        scene.add_transform(g, Transform::Translate([-JOINTS[i][0], -JOINTS[i][1], -JOINTS[i][2]]));
        scene.add_child(model, g);
        g
    });
    let tilt = scene.add_transform(model, x_rotate(0.0));
    let rig = scene.group();
    scene.add_child(rig, model);
    let yaw = scene.add_transform(rig, y_rotate(18.0));
    let camera = scene.camera(CAMERA_FOV, 0.1, 1000.0);
    // room above the head for the idle bounce and the wave
    scene.set_translate(camera, 0.0, CAMERA_Y, -CAMERA_DISTANCE);
    // fullbright: white ambient light only, so every pixel shows the skin's own colour - lit faces greyed the outer
    // layer and tinted it (VELO-299)
    let ambient = scene.ambient_light(Rgba::rgb(255, 255, 255));
    let root = scene.group();
    scene.add_children(root, &[rig, camera, ambient]);
    IdleScene { scene, root, model, rig, camera, yaw, joints, limbs, on_body, bones, tilt }
}

/// The camera's height and its distance without anything extra on the player (the Java launcher's own values).
const CAMERA_Y: f64 = -0.5;
const CAMERA_DISTANCE: f64 = 93.0;
const CAMERA_FOV: f64 = 22.0;

/// Keeps everything drawn inside the viewer's box. The player sweeps a circle when it turns, the wings flap and the
/// body bounces, so what has been seen is remembered (the camera only ever pulls back, eased) and measured a few times
/// a second from the meshes themselves. Without extras it stays at Java's distance.
#[derive(Default)]
struct Fit {
    seen: Option<crate::scene3d::Reach>,
    measured_at: Option<u64>,
    distance: f64,
}

impl Fit {
    /// The distance to set now, when it changed.
    /// `extra`: the distance something drawn around the player asks for (an aura's ground circle, see
    /// [`super::Viewer::need_distance`]).
    #[allow(clippy::too_many_arguments)]
    fn step(&mut self, view: &crate::scene3d::SubScene, model: N3, now: u64, dt: f64, w: f64, h: f64, extra: f64) -> Option<f64> {
        if w < 1.0 || h < 1.0 {
            return None;
        }
        if self.distance == 0.0 {
            self.distance = CAMERA_DISTANCE;
        }
        if self.measured_at.is_none_or(|at| now - at > 350_000_000) {
            self.measured_at = Some(now);
            if let Some(r) = view.state.borrow().scene.reach(model) {
                let seen = self.seen.get_or_insert(r);
                seen.radius = seen.radius.max(r.radius);
                seen.top = seen.top.min(r.top);
                seen.bottom = seen.bottom.max(r.bottom);
            }
        }
        let tan = (CAMERA_FOV / 2.0).to_radians().tan();
        let mut target = CAMERA_DISTANCE.max(extra);
        if let Some(r) = self.seen {
            // the nearest part of the sweep is up to `radius` closer to the camera than the axis
            let across = r.radius / (tan * (w / h)) + r.radius;
            // (Java's 93 already has the room above the head for the bounce and the wave)
            let up = (CAMERA_Y - r.top).max(r.bottom - CAMERA_Y);
            let along = up / tan;
            target = target.max(across).max(along);
        }
        if (target - self.distance).abs() < 0.01 {
            return None;
        }
        self.distance += (target - self.distance) * (dt * 4.0).min(1.0).max(0.02);
        Some(self.distance)
    }
}

fn lerp(a: f64, b: f64, w: f64) -> f64 {
    a + (b - a) * w
}

/// `Math.IEEEremainder`
fn ieee_remainder(x: f64, y: f64) -> f64 {
    x - (x / y).round_ties_even() * y
}

/// Blends an angle the short way round (a backflip ends at 360 and must not spin back).
fn blend_angle(from: f64, to: f64, w: f64) -> f64 {
    from + ieee_remainder(to - from, 360.0) * w
}

fn smooth(x: f64) -> f64 {
    let c = x.clamp(0.0, 1.0);
    c * c * (3.0 - 2.0 * c)
}

/// One frame's pose: per part the joint position and the Z / Y / X angles, the figure's yaw and sway.
#[derive(Clone, Copy, Debug)]
pub struct IdlePose {
    pub lifts: [[f64; 3]; 6],
    pub angles: [[f64; 3]; 6],
    pub yaw: f64,
    pub rig: [f64; 2],
    /// Elbows and knees (right arm, left arm, right leg, left leg: `[bx, bz]` in radians); zero unless an emote bends them.
    pub folds: [[f32; 2]; 4],
    /// Degrees the whole player leans forward (90: lying face down).
    pub tilt: f64,
}

/// The layered idle at `t` seconds with `wave` (0..1) at `wave_t` seconds into a wave and the viewer's drag yaw.
pub fn idle_pose(t: f64, wave: f64, wave_t: f64, user_yaw: f64) -> IdlePose {
    use std::f64::consts::PI;
    let breath = (t * 1.3).sin();
    // -1 = weight on the right leg, 1 = on the left
    let shift = (t * 0.85).sin();
    let glance_phase = (t % 9.0) / 9.0;
    let glance = if glance_phase < 0.28 { (glance_phase / 0.28 * PI).sin() } else { 0.0 };
    let glance_dir = if ((t / 9.0) as i64) % 2 == 0 { 1.0 } else { -1.0 };
    let bounce_phase = (t % 16.0) / 16.0;
    let bounce = if bounce_phase > 0.9 { ((bounce_phase - 0.9) / 0.1 * PI).sin() } else { 0.0 };
    let mut lifts = JOINTS;
    // angles[i] = [Z, Y, X]
    let mut a = [[0.0f64; 3]; 6];
    // waving turns them to face you
    let yaw = (18.0 + (t * 0.31).sin() * 20.0 + glance * glance_dir * 12.0) * (1.0 - wave * 0.85) + user_yaw;
    // head: wanders, looks further during a glance, a small nod with the breath
    a[0][1] = (t * 0.53).sin() * 16.0 + (t * 0.21).sin() * 8.0 + glance * glance_dir * 28.0;
    a[0][2] = (t * 0.37).sin() * 5.0 - breath * 1.5 - bounce * 4.0;
    a[0][0] = shift * 2.5;
    // body: rolls towards the standing leg, turns a bit with the glance
    a[1][0] = -shift * 2.2;
    a[1][1] = glance * glance_dir * 9.0;
    for i in 0..4 {
        lifts[i][1] = JOINTS[i][1] - breath * 0.14 - bounce * 0.9;
    }
    // arms: swing against each other, follow the glance
    let swing = (t * 1.05).sin();
    a[2][2] = (swing * 9.0 + glance * glance_dir * 6.0) * (1.0 - wave);
    a[3][2] = -swing * 9.0 + glance * glance_dir * 6.0;
    // right arm: up beside the head, the hand swinging side to side
    let idle_arm = 5.0 + breath * 1.6 + shift.max(0.0) * 2.5 + bounce * 8.0;
    let wave_arm = 148.0 + (wave_t * 10.5).sin() * 16.0;
    a[2][0] = idle_arm * (1.0 - wave) + wave_arm * wave;
    a[3][0] = -5.0 - breath * 1.6 - (-shift).max(0.0) * 2.5 - bounce * 8.0;
    // legs: the free leg bends a little, feet settle
    a[4][2] = (-shift).max(0.0) * -7.0 + bounce * -4.0;
    a[5][2] = shift.max(0.0) * -7.0 + bounce * -4.0;
    a[4][0] = 1.5 + shift * 1.2;
    a[5][0] = -1.5 + shift * 1.2;
    IdlePose { lifts, angles: a, yaw, rig: [shift * 0.35, (t * 1.3 + 0.6).sin() * 0.3 - bounce * 1.2], folds: [[0.0; 2]; 4], tilt: 0.0 }
}

/// The game's own player poses (the Locker's pose buttons) at `t` seconds, laid over the idle `pose`. Angles are
/// `[Z, Y, X]` for head, body, right arm, left arm, right leg, left leg; negative X swings a limb forward.
pub fn motion_pose(pose: &mut IdlePose, motion: Motion, t: f64, user_yaw: f64) {
    use std::f64::consts::PI;
    if motion == Motion::Idle {
        return;
    }
    let idle = *pose;
    let mut lifts = JOINTS;
    let mut a = [[0.0f64; 3]; 6];
    let breath = (t * 1.6).sin();
    let (mut rig, mut tilt, facing) = ([0.0, 0.0], 0.0, match motion {
        Motion::Walk => 48.0,
        Motion::Fly => 34.0,
        Motion::Glide => 74.0,
        Motion::Sneak => 58.0,
        Motion::Swim => 72.0,
        Motion::Idle => 18.0,
    });
    match motion {
        Motion::Walk => {
            let step = (t * 6.6).cos();
            a[0] = [0.0, idle.angles[0][1] * 0.35, 2.0];
            a[1][1] = step * 4.0;
            a[2] = [4.0, 0.0, -step * 40.0];
            a[3] = [-4.0, 0.0, step * 40.0];
            a[4][2] = step * 46.0;
            a[5][2] = -step * 46.0;
            rig[1] = -(t * 6.6).sin().abs() * 0.8;
        }
        Motion::Fly => {
            // creative flight: afloat and upright, leaning into it, the legs trailing
            tilt = 14.0;
            a[0] = [0.0, idle.angles[0][1] * 0.5, -10.0];
            a[2] = [16.0 + breath * 4.0, 0.0, 6.0];
            a[3] = [-16.0 - breath * 4.0, 0.0, 6.0];
            a[4] = [3.0, 0.0, 12.0 + (t * 2.1).sin() * 6.0];
            a[5] = [-3.0, 0.0, 22.0 - (t * 2.1).sin() * 6.0];
            rig[1] = -5.0 + (t * 2.1).sin() * 1.1;
        }
        Motion::Glide => {
            tilt = 80.0;
            a[0] = [0.0, idle.angles[0][1] * 0.3, -52.0];
            a[2] = [13.0 + breath * 2.0, 0.0, 4.0];
            a[3] = [-13.0 - breath * 2.0, 0.0, 4.0];
            a[4] = [2.0, 0.0, 2.0 + (t * 3.0).sin() * 3.0];
            a[5] = [-2.0, 0.0, 2.0 - (t * 3.0).sin() * 3.0];
            rig = [0.0, -2.0 + (t * 1.4).sin() * 1.4];
        }
        Motion::Sneak => {
            // the game's crouch: the body bent forward, the legs set back, head and arms lowered with it
            lifts[0][1] += 4.2;
            lifts[1][1] += 3.2;
            for i in [2, 3] {
                lifts[i][1] += 3.2;
            }
            for i in [4, 5] {
                lifts[i][1] += 0.2;
                lifts[i][2] += 4.0;
            }
            a[0] = [0.0, idle.angles[0][1] * 0.6, idle.angles[0][2]];
            a[1][2] = 28.6;
            a[2] = [5.0 + breath * 1.5, 0.0, 23.0];
            a[3] = [-5.0 - breath * 1.5, 0.0, 23.0];
        }
        Motion::Swim => {
            tilt = 84.0;
            a[0] = [0.0, 0.0, -48.0];
            // the game's stroke (26 ticks): sweep out from ahead, pull back along the body, reach forward again
            let tick = (t * 20.0) % 26.0;
            let quad = |x: f64| -65.0 * x + x * x;
            let (x, right, left) = if tick < 14.0 {
                let spread = 1.870_796_4 * quad(tick) / quad(14.0);
                (0.0, PI - spread, PI + spread)
            } else if tick < 22.0 {
                let f = (tick - 14.0) / 8.0;
                (PI / 2.0 * f, 1.270_796_3 + 1.870_796_4 * f, 5.012_389 - 1.870_796_4 * f)
            } else {
                let f = (tick - 22.0) / 4.0;
                (PI / 2.0 * (1.0 - f), PI, PI)
            };
            // (the game turns the arms half round and swings them; the same as swinging them the other way)
            a[2] = [right.to_degrees(), 0.0, -x.to_degrees()];
            a[3] = [left.to_degrees(), 0.0, -x.to_degrees()];
            a[4][2] = (t * 6.6).cos() * 18.0;
            a[5][2] = -(t * 6.6).cos() * 18.0;
            rig = [0.0, 1.0 + (t * 4.8).sin() * 0.7];
        }
        Motion::Idle => {}
    }
    *pose = IdlePose { lifts, angles: a, yaw: facing + user_yaw, rig, folds: [[0.0; 2]; 4], tilt };
}

/// From one pose to another, `w` of the way.
fn mix(from: &IdlePose, to: &mut IdlePose, w: f64) {
    for i in 0..6 {
        for k in 0..3 {
            to.lifts[i][k] = lerp(from.lifts[i][k], to.lifts[i][k], w);
            to.angles[i][k] = blend_angle(from.angles[i][k], to.angles[i][k], w);
        }
    }
    for (to, from) in to.folds.iter_mut().zip(from.folds) {
        *to = [from[0] + (to[0] - from[0]) * w as f32, from[1] + (to[1] - from[1]) * w as f32];
    }
    to.yaw = blend_angle(from.yaw, to.yaw, w);
    to.rig = [lerp(from.rig[0], to.rig[0], w), lerp(from.rig[1], to.rig[1], w)];
    to.tilt = lerp(from.tilt, to.tilt, w);
}

/// How far the cloak streams out behind in a pose, on top of its rest angle.
fn cape_lift(motion: Motion, t: f64) -> f64 {
    match motion {
        Motion::Idle => 0.0,
        Motion::Walk => 24.0 + (t * 13.2).sin() * 4.0,
        Motion::Fly => 16.0 + (t * 2.1).sin() * 3.0,
        Motion::Glide => 0.0,
        Motion::Sneak => 3.0,
        Motion::Swim => 6.0 + (t * 4.8).sin() * 5.0,
    }
}

/// Blends an emote's pose over the idle one with weight `w`.
pub fn blend_emote(pose: &mut IdlePose, emote: &[f32], folds: Option<&Folds>, w: f64, user_yaw: f64) {
    for i in 0..6 {
        let o = i * 6;
        let at = [emote[o] as f64, emote[o + 1] as f64 - 8.0, emote[o + 2] as f64];
        for k in 0..3 {
            pose.lifts[i][k] = lerp(pose.lifts[i][k], at[k], w);
        }
        for (k, src) in [o + 5, o + 4, o + 3].into_iter().enumerate() {
            pose.angles[i][k] = blend_angle(pose.angles[i][k], (emote[src] as f64).to_degrees(), w);
        }
    }
    if let Some(folds) = folds {
        for (own, fold) in pose.folds.iter_mut().zip(folds) {
            *own = [fold[0] * w as f32, fold[1] * w as f32];
        }
    }
    // emotes face you; the body stands (upright) still under them
    pose.tilt *= 1.0 - w;
    pose.yaw = lerp(pose.yaw, 10.0 + user_yaw, w);
    pose.rig = [lerp(pose.rig[0], 0.0, w), lerp(pose.rig[1], 0.0, w)];
}

#[derive(Default)]
struct Requests {
    wave: bool,
    emote: Option<Arc<Animation>>,
    /// a press or drag since the last frame
    touched: bool,
    pressed: bool,
    motion: Option<Motion>,
}

/// `getProperties().get("velo.wave" / "velo.emote")`: stored on the idle viewer's node.
#[derive(Clone)]
pub struct IdleControl(Rc<RefCell<Requests>>);

impl IdleControl {
    /// A wave of the right hand (Home: when the launcher opens, party members arriving or leaving).
    pub fn wave(&self) {
        self.0.borrow_mut().wave = true;
    }

    /// Plays an emote, blended in from the idle and back out.
    pub fn play_emote(&self, animation: Arc<Animation>) {
        self.0.borrow_mut().emote = Some(animation);
    }

    /// The pose held from now on, blended in ([`Motion::Idle`]: the calm idle again).
    pub fn motion(&self, motion: Motion) {
        self.0.borrow_mut().motion = Some(motion);
    }

    /// A click somewhere else on the stage: a looping emote ends.
    pub fn press(&self) {
        self.0.borrow_mut().pressed = true;
    }

    pub fn of(ui: &Ui, node: NodeId) -> Option<IdleControl> {
        ui.data::<IdleControl>(node).map(|c| (*c).clone())
    }
}

/// What the left hand of an idle viewer can carry.
#[derive(Clone)]
pub(crate) struct LeftArm {
    pub(crate) view: crate::scene3d::SubScene,
    pub(crate) bone: N3,
    /// model x of the arm's outer face
    pub(crate) outer: f64,
    /// Set once a shield is held: the two transforms that carry it along when an emote bends the elbow.
    pub(crate) shield: Rc<Cell<Option<[TransformId; 2]>>>,
}

/// The holding arm's pitch in degrees (negative = forward): the game's pose for an item in that hand.
pub(crate) const HOLD_PITCH: f64 = -18.0;

/// `createIdleViewer`; `None` if the skin can't be read. Controls: [`IdleControl::of`].
pub fn create_idle_viewer(ui: &mut Ui, skin_png: &[u8], slim: bool, cape: Option<&[gif_frames::Frame]>, decorate: Option<Decorate>) -> Option<NodeId> {
    let skin = Skin::from_png(skin_png)?;
    let hat = PARTY_HAT.with(Cell::get);
    let IdleScene { mut scene, root, model, rig, camera, yaw, joints, limbs, on_body, bones, tilt } = idle_scene(&skin, slim, hat);
    let cape_model = super::add_cape(&mut scene, on_body, cape);
    let view = sub_scene(ui, scene, root, camera);
    let me = Viewer::new(view.clone(), model, rig, camera, yaw, 18.0);
    let wrapper = view.wrapper();
    ui.set_data(wrapper, me.clone());
    ui.set_data(wrapper, super::BodyBones(bones, slim));
    let shield: Rc<Cell<Option<[TransformId; 2]>>> = Rc::default();
    ui.set_data(wrapper, LeftArm { view: view.clone(), bone: bones[3], outer: if slim { 7.0 } else { 8.0 }, shield: shield.clone() });
    let lift = match (&cape_model, cape) {
        (Some(cape_model), Some(frames)) => animate_cape(ui, &view, cape_model, frames),
        _ => Rc::default(),
    };
    if let Some(decorate) = decorate {
        decorate(ui, &view, on_body);
    }
    // what you wear (bodywear), each piece on its bone - Java's idle viewer has none, the owner wants it (2026-12-01)
    super::wear3d::attach_bones(ui, &view, model, bones, slim);
    // the whole area turns the player (not just its pixels), at any time - also mid-animation
    ui.set_pick_on_bounds(wrapper, true);
    ui.set_cursor(wrapper, Cursor::OpenHand);
    let requests = Rc::new(RefCell::new(Requests::default()));
    ui.set_data(wrapper, IdleControl(requests.clone()));
    let user_yaw = Rc::new(Cell::new(0.0f64));
    let last_x = Rc::new(Cell::new(0.0f64));
    let (x, r) = (last_x.clone(), requests.clone());
    ui.on_mouse_pressed(wrapper, move |_, e| {
        x.set(e.scene_x);
        r.borrow_mut().touched = true;
        e.consume();
    });
    let (u, r) = (user_yaw.clone(), requests.clone());
    ui.on_mouse_dragged(wrapper, move |ui, e| {
        u.set(u.get() + (e.scene_x - last_x.get()) * 0.6);
        last_x.set(e.scene_x);
        r.borrow_mut().touched = true;
        ui.set_cursor(wrapper, Cursor::ClosedHand);
        e.consume();
    });
    ui.on_mouse_released(wrapper, move |ui, _| ui.set_cursor(wrapper, Cursor::OpenHand));
    // a click on the player ends a looping emote too
    let r = requests.clone();
    ui.add_event_handler(wrapper, EventType::MousePressed, move |_, _| r.borrow_mut().pressed = true);

    // every player its own rhythm: a party built at the same moment used to move in lockstep
    let phase = emote_figure::random() * 60.0;
    let tempo = 0.88 + emote_figure::random() * 0.24;
    let tour_wave = std::env::var_os("VELO_TOUR_WAVE").is_some();
    let mut start: Option<u64> = None;
    let mut last: Option<u64> = None;
    let mut touched: Option<u64> = None;
    let mut wave_start: Option<u64> = None;
    let mut fit = Fit::default();
    let mut playing: Option<(Arc<Animation>, u64, Option<u64>)> = None;
    let mut drawn: u64 = 0;
    // the pose held, and the one it is blending from (with the moment it changed)
    let mut motion = Motion::Idle;
    let mut shown: Option<IdlePose> = None;
    let mut from: Option<(IdlePose, u64)> = None;
    let pace = view.pace();
    let limbs = Rc::new(RefCell::new(limbs));
    let clock: Rc<Cell<(f64, Instant)>> = Rc::new(Cell::new((phase, Instant::now())));
    ui.set_data(wrapper, Understudy { me: me.clone(), joints: Rc::new(joints.clone()), limbs: limbs.clone(), tilt, user_yaw: user_yaw.clone(), tempo, clock: clock.clone() });
    crate::scene3d::view::while_shown_paced(ui, wrapper, Some(pace.clone()), move |ui, now| {
        // The quiet breathing is drawn at 30 frames a second: the figure is rasterised on the CPU here (Java: GPU), and
        // every frame repaints the whole window. Anything the player does (wave, emote, drag, easing back) runs at 60.
        let busy = {
            let r = requests.borrow();
            r.wave || r.emote.is_some() || r.touched || r.pressed || r.motion.is_some()
        } || motion != Motion::Idle
            || from.is_some()
            || wave_start.is_some()
            || playing.is_some()
            || touched.is_some_and(|at| now.saturating_sub(at) < 6_000_000_000);
        pace.set(if busy { 16.0 } else { 33.0 });
        if !busy && drawn != 0 && now.saturating_sub(drawn) < 30_000_000 {
            return;
        }
        drawn = now;
        if let Some(next) = requests.borrow_mut().motion.take() {
            if next != motion {
                motion = next;
                // (a viewer that hasn't been drawn yet starts from the idle stance)
                from = Some((shown.unwrap_or_else(|| idle_pose(0.0, 0.0, 0.0, user_yaw.get())), now));
                // the box is measured anew for the new shape
                fit.seen = None;
            }
        }
        let (mut want_wave, request, was_touched, pressed) = {
            let mut r = requests.borrow_mut();
            (std::mem::take(&mut r.wave), r.emote.take(), std::mem::take(&mut r.touched), std::mem::take(&mut r.pressed))
        };
        if was_touched {
            touched = Some(now);
        }
        // a click ends a looping emote that has already started
        if pressed {
            if let Some((_, _, stop @ None)) = &mut playing {
                *stop = Some(now);
            }
        }
        if let Some(a) = request {
            playing = Some((a, now, None));
        }
        let begin = *start.get_or_insert(now);
        // the clock restarts after a pause (hidden viewer), as in Java
        let dt = match last {
            Some(l) if now - l < 200_000_000 => ((now - l) as f64 / 1e9).min(0.05),
            _ => 0.0,
        };
        last = Some(now);
        let t = (now - begin) as f64 / 1e9 * tempo + phase;
        clock.set((t, Instant::now()));
        if wave_start.is_none() && tour_wave {
            want_wave = true;
        }
        if want_wave {
            wave_start = Some(now);
        }
        // 0..1..0 over 2.1 s: raise, wave three times, lower
        let wave_t = wave_start.map_or(-1.0, |w| (now - w) as f64 / 1e9);
        let mut wave = 0.0;
        if (0.0..2.1).contains(&wave_t) {
            wave = if wave_t < 0.35 { smooth(wave_t / 0.35) } else if wave_t > 1.65 { smooth((2.1 - wave_t) / 0.45) } else { 1.0 };
        } else if wave_t >= 2.1 {
            wave_start = None;
        }
        // after a drag the player eases back, the shortest way round
        if touched.is_none_or(|at| now - at > 4_000_000_000) {
            let mut u = ieee_remainder(user_yaw.get(), 360.0);
            u -= u * (dt * 1.2).min(1.0);
            user_yaw.set(u);
        }
        let wave = if motion == Motion::Idle { wave } else { 0.0 };
        let mut pose = idle_pose(t, wave, wave_t, user_yaw.get());
        motion_pose(&mut pose, motion, t, user_yaw.get());
        if let Some((old, at)) = from {
            let w = smooth((now - at) as f64 / 0.4e9);
            mix(&old, &mut pose, w);
            if w >= 1.0 {
                from = None;
            }
        }
        lift.set(cape_lift(motion, t) * from.map_or(1.0, |(_, at)| smooth((now - at) as f64 / 0.4e9)));
        // the shield arm reaches forward a little and hardly swings
        if shield.get().is_some() && motion != Motion::Swim {
            pose.angles[3][2] = HOLD_PITCH + pose.angles[3][2] * 0.2;
        }
        if let Some((a, began, stop)) = playing.clone() {
            let et = (now - began) as f64 / 1e9;
            let mut stop = stop;
            if a.looping && stop.is_none() && touched.is_some_and(|at| at > began) {
                // dragging the player ends a looping emote
                stop = Some(now);
                playing = Some((a.clone(), began, stop));
            }
            let end = stop.map_or(if a.looping { 12.0 } else { a.duration() }, |s| (s - began) as f64 / 1e9);
            if et > end + 0.3 {
                playing = None;
            } else {
                let w = smooth(et / 0.22) * if et > end { 1.0 - smooth((et - end) / 0.3) } else { 1.0 };
                let local = if a.looping { et % a.duration().max(0.05) } else { et.min(a.duration()) };
                let mut e = emote_figure::REST;
                let folds = a.pose_bent(local * a.fps, &mut e);
                blend_emote(&mut pose, &e, folds.as_ref(), w, user_yaw.get());
            }
        }
        shown = Some(pose);
        me.set_yaw(ui, pose.yaw);
        let joints = &joints;
        view.update(ui, |s| {
            apply_idle(s, joints, &mut limbs.borrow_mut(), rig, &pose);
            s.set_transform(tilt, x_rotate(pose.tilt));
            if let Some([about_x, about_z]) = shield.get() {
                let [bx, bz] = pose.folds[1].map(|v| f64::from(v).to_degrees());
                s.set_transform(about_x, elbow(bx, [1.0, 0.0, 0.0]));
                s.set_transform(about_z, elbow(bz, [0.0, 0.0, 1.0]));
            }
        });
        // wings, cloak, bodywear and the swing of it all must fit the box, whatever way the player turns
        let (w, h) = (ui.width(wrapper), ui.height(wrapper));
        if let Some(distance) = fit.step(&view, model, now, dt, w, h, me.needed_distance()) {
            view.update(ui, |s| s.set_translate(camera, 0.0, CAMERA_Y, -distance));
        }
    });
    Some(wrapper)
}

/// Keeps a player breathing after its node is gone (the place shows it behind other pages): the same figure, carried
/// on from the moment it was last drawn.
#[derive(Clone)]
pub struct Understudy {
    me: Viewer,
    joints: Rc<Vec<Joint>>,
    limbs: Rc<RefCell<Vec<BendLimb>>>,
    tilt: TransformId,
    user_yaw: Rc<Cell<f64>>,
    tempo: f64,
    /// the idle's own time at its last frame, and when that was
    clock: Rc<Cell<(f64, Instant)>>,
}

impl Understudy {
    pub fn figure(&self, floor: &Cell<Option<f64>>) -> crate::place::Figure {
        let (t, at) = self.clock.get();
        let pose = idle_pose(t + at.elapsed().as_secs_f64() * self.tempo, 0.0, 0.0, self.user_yaw.get());
        let mut state = self.me.view.state.borrow_mut();
        let s = &mut state.scene;
        apply_idle(s, &self.joints, &mut self.limbs.borrow_mut(), self.me.rig, &pose);
        s.set_transform(self.tilt, x_rotate(pose.tilt));
        s.set_transform(self.me.yaw, super::model::y_rotate(pose.yaw));
        crate::place::Figure::standing(&state.scene, self.me.rig, floor)
    }
}

/// The stand-in of a viewer made by [`create_idle_viewer`].
pub fn understudy(ui: &Ui, node: NodeId) -> Option<Understudy> {
    ui.data::<Understudy>(node).map(|v| (*v).clone())
}

/// A turn about the left elbow, for what the hand carries.
pub(crate) fn elbow(angle: f64, axis: [f64; 3]) -> Transform {
    Transform::Rotate { angle, pivot: [JOINTS[3][0], -2.0, 0.0], axis }
}

pub(crate) fn apply_idle(s: &mut Scene3D, joints: &[Joint], limbs: &mut [BendLimb], rig: N3, pose: &IdlePose) {
    for (limb, [bx, bz]) in limbs.iter_mut().zip(pose.folds) {
        limb.set(s, bx, bz);
    }
    for (i, joint) in joints.iter().enumerate() {
        joint.set(s, pose.lifts[i], pose.angles[i]);
    }
    s.set_translate_x(rig, pose.rig[0]);
    s.set_translate_y(rig, pose.rig[1]);
}
