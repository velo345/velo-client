//! `createEmoteViewer`: your skin doing an emote - every body part in its own group around its joint, posed every
//! frame, with the emote's particles rising as glyphs in the scene. Drag to turn, scroll to zoom.

use std::cell::Cell;
use std::rc::Rc;
use std::sync::Arc;

use velo_canvas::{Canvas, Color, Font};
use velo_core::data::emotes::{Animation, Event, Folds};

use super::bend::{self, BendLimb};
use super::model::*;
use super::Viewer;
use crate::emote_figure::{self, random};
use crate::event::EventType;
use crate::node::NodeId;
use crate::scene3d::view::{sub_scene, while_shown};
use crate::scene3d::{CullFace, Material, Mesh, Scene3D, Texture, TransformId, N3};
use crate::ui::Ui;
use crate::scene3d::Transform;

/// The joint transforms of one body part: `[translate, rotate z, rotate y, rotate x]`.
#[derive(Clone, Copy)]
pub(crate) struct Joint {
    pub lift: TransformId,
    pub rotate: [TransformId; 3],
}

impl Joint {
    pub fn new(s: &mut Scene3D, group: N3, at: [f64; 3]) -> Joint {
        Joint {
            lift: s.add_transform(group, Transform::Translate(at)),
            rotate: [s.add_transform(group, z_rotate(0.0)), s.add_transform(group, y_rotate(0.0)), s.add_transform(group, x_rotate(0.0))],
        }
    }

    pub fn set(&self, s: &mut Scene3D, at: [f64; 3], [z, y, x]: [f64; 3]) {
        s.set_transform(self.lift, Transform::Translate(at));
        s.set_transform(self.rotate[0], z_rotate(z));
        s.set_transform(self.rotate[1], y_rotate(y));
        s.set_transform(self.rotate[2], x_rotate(x));
    }
}

/// Model, its six part groups (with their overlay voxels), joints and the four limbs that can fold (elbows and knees,
/// for emotes with bends). `extra` may add to a part's group.
pub(crate) fn jointed_model(s: &mut Scene3D, skin: &Skin, slim: bool, mut extra: impl FnMut(&mut Scene3D, usize, N3, &Part)) -> (N3, Vec<Joint>, Vec<BendLimb>) {
    let material = s.add_material(Material { diffuse_map: Some(skin.texture()), ..Default::default() });
    let model = s.group();
    let mut joints = Vec::with_capacity(6);
    let mut limbs = Vec::with_capacity(4);
    for (i, p) in parts(slim).into_iter().enumerate() {
        let group = s.group();
        let j = JOINTS[i];
        let local = Part { cx: p.cx - j[0], cy: p.cy - j[1], cz: p.cz - j[2], ..p };
        if i >= 2 {
            limbs.push(bend::add_limb(s, group, material, skin, &local));
        } else {
            add_part(s, group, material, &local);
            if let Some(layer) = layer_voxels(s, skin, &[local]) {
                s.add_child(group, layer);
            }
        }
        extra(s, i, group, &local);
        joints.push(Joint::new(s, group, j));
        s.add_child(model, group);
    }
    (model, joints, limbs)
}

/// The scene of the emote viewer and what moves in it.
pub(crate) struct EmoteScene {
    pub scene: Scene3D,
    pub root: N3,
    pub model: N3,
    pub rig: N3,
    pub camera: N3,
    pub yaw: TransformId,
    pub particles: N3,
    pub joints: Vec<Joint>,
    pub limbs: Vec<BendLimb>,
}

pub(crate) fn emote_scene(skin: &Skin, slim: bool) -> EmoteScene {
    let mut scene = Scene3D::new();
    let (model, joints, limbs) = jointed_model(&mut scene, skin, slim, |_, _, _, _| {});
    let rig = scene.group();
    scene.add_child(rig, model);
    // a little turned, front towards the viewer
    let yaw = scene.add_transform(rig, y_rotate(20.0));
    let camera = scene.camera(30.0, 0.1, 1000.0);
    scene.set_translate_z(camera, -86.0);
    let particles = scene.group();
    let root = scene.group();
    scene.add_children(root, &[rig, particles, camera]);
    viewer_lights(&mut scene, root);
    EmoteScene { scene, root, model, rig, camera, yaw, particles, joints, limbs }
}

/// Poses the six joints from a 36-float pose and folds the elbows and knees (`folds`: right arm, left arm, right leg,
/// left leg; None = straight).
pub(crate) fn apply_pose(s: &mut Scene3D, joints: &[Joint], limbs: &mut [BendLimb], pose: &[f32], folds: Option<&Folds>) {
    for (k, limb) in limbs.iter_mut().enumerate() {
        let [bx, bz] = folds.map_or([0.0, 0.0], |f| f[k]);
        limb.set(s, bx, bz);
    }
    for (i, joint) in joints.iter().enumerate() {
        let o = i * 6;
        let deg = |v: f32| (v as f64).to_degrees();
        joint.set(s, [pose[o] as f64, pose[o + 1] as f64 - 8.0, pose[o + 2] as f64], [deg(pose[o + 5]), deg(pose[o + 4]), deg(pose[o + 3])]);
    }
}

struct Particle {
    node: N3,
    born: u64,
    life: f64,
    x: f64,
    y: f64,
    vx: f64,
    vy: f64,
    material: crate::scene3d::MaterialId,
}


/// A `Text` glyph of the 3D scene as an unlit quad: System Bold 3.2 model units, origin at the baseline's start.
fn glyph_node(s: &mut Scene3D, text: &str, color: Color) -> (N3, crate::scene3d::MaterialId) {
    const PX: f64 = 64.0;
    let font = Font::weighted("System", true, PX);
    let (ascent, descent) = font.metrics();
    let advance = font.measure(text).max(1.0);
    let (w, h) = (advance.ceil(), (ascent + descent).ceil());
    let mut canvas = Canvas::new(w, h);
    if let Some(mut g) = canvas.graphics() {
        g.set_font(font);
        g.set_fill(color);
        g.fill_text(text, 0.0, ascent);
    }
    let coverage = canvas.read_argb();
    // black diffuse keeps the lights out; the colour is self-lit (premultiplied, as the shader writes it)
    let diffuse: Vec<u32> = coverage.iter().map(|p| p & 0xFF00_0000).collect();
    let illum: Vec<u32> = coverage
        .iter()
        .map(|p| {
            let a = p >> 24;
            let c = |sh: u32| ((p >> sh) & 255) * a / 255;
            0xFF00_0000 | c(16) << 16 | c(8) << 8 | c(0)
        })
        .collect();
    let material = s.add_material(Material {
        diffuse_map: Some(Texture::from_argb(w as usize, h as usize, &diffuse)),
        self_illum_map: Some(Texture::from_argb(w as usize, h as usize, &illum)),
        ..Default::default()
    });
    let unit = 3.2 / PX;
    let (x1, y0, y1) = (w * unit, -ascent * unit, (h - ascent) * unit);
    let (x1, y0, y1) = (x1 as f32, y0 as f32, y1 as f32);
    let mesh = s.add_mesh(Mesh {
        points: vec![0.0, y0, 0.0, x1, y0, 0.0, x1, y1, 0.0, 0.0, y1, 0.0],
        tex_coords: vec![0.0, 0.0, 1.0, 0.0, 1.0, 1.0, 0.0, 1.0],
        faces: vec![0, 0, 1, 1, 2, 2, 0, 0, 2, 2, 3, 3],
        smoothing: Vec::new(),
    });
    let node = s.mesh_view(mesh, material);
    s.set_cull_face(node, CullFace::None);
    (node, material)
}

/// An emote particle at a model-space point turned with the viewer's yaw.
fn spawn(s: &mut Scene3D, group: N3, list: &mut Vec<Particle>, e: &Event, point: [f64; 3], yaw: f64, now: u64) {
    for _ in 0..(e.count / 3).clamp(1, 6) {
        let (text, color) = emote_figure::glyph(e);
        let spread = (e.spread * 16.0).max(0.5);
        let x = point[0] + (random() - 0.5) * spread;
        let y = point[1] - 8.0 + (random() - 0.5) * spread;
        let z = point[2] + (random() - 0.5) * spread;
        // the rig turns around Y: same rotation for the particle's start
        let rx = x * yaw.cos() + z * yaw.sin();
        let rz = -x * yaw.sin() + z * yaw.cos();
        let (node, material) = glyph_node(s, &text, color);
        s.set_translate_z(node, rz - 2.0);
        s.add_child(group, node);
        list.push(Particle { node, born: now, life: 0.9 + random() * 0.5, x: rx, y, vx: (random() - 0.5) * 2.0, vy: -3.0 - e.up * 20.0 - random() * 2.0, material });
    }
    let len = list.len();
    if len > 60 {
        for p in list.drain(..len - 60) {
            s.free_view(p.node);
        }
    }
}

/// `animation` supplies what to play (`None` = standing). `None` if the skin can't be read.
pub fn create_emote_viewer(ui: &mut Ui, skin_png: &[u8], slim: bool, animation: impl Fn() -> Option<Arc<Animation>> + 'static) -> Option<NodeId> {
    let skin = Skin::from_png(skin_png)?;
    let EmoteScene { scene, root, model, rig, camera, yaw, particles, joints, mut limbs } = emote_scene(&skin, slim);
    let view = sub_scene(ui, scene, root, camera);
    let me = Viewer::new(view.clone(), model, rig, camera, yaw, 20.0);
    let wrapper = view.wrapper();
    ui.set_data(wrapper, me.clone());
    let last_x = Rc::new(Cell::new(0.0));
    let x = last_x.clone();
    ui.on_mouse_pressed(wrapper, move |_, e| x.set(e.scene_x));
    let v = me.clone();
    ui.on_mouse_dragged(wrapper, move |ui, e| {
        v.set_yaw(ui, v.yaw() + (e.scene_x - last_x.get()) * 0.5);
        last_x.set(e.scene_x);
    });
    let v = me.clone();
    ui.add_event_handler(wrapper, EventType::Scroll, move |ui, e| {
        v.set_camera_z(ui, (v.camera_z() + e.delta_y * 0.15).clamp(-180.0, -40.0));
        e.consume();
    });

    let mut start = 0u64;
    let mut shown: Option<usize> = None;
    let mut fired = -1.0f64;
    let mut flying: Vec<Particle> = Vec::new();
    let mut first = true;
    while_shown(ui, wrapper, move |ui, now| {
        let a = animation();
        let key = a.as_ref().map(|a| Arc::as_ptr(a) as usize);
        if first || key != shown {
            first = false;
            shown = key;
            start = now;
            fired = -1.0;
        }
        let t = (now - start) as f64 / 1e9;
        let mut pose = emote_figure::REST;
        let mut folds = None;
        let mut due: Vec<(Event, [f64; 3])> = Vec::new();
        if let Some(a) = &a {
            let cycle = a.duration() + if a.looping { 0.0 } else { 0.6 };
            let local = t % cycle;
            if local <= a.duration() {
                folds = a.pose_bent(local * a.fps, &mut pose);
            }
            let from = (fired.max(0.0) / cycle).floor() as i64;
            let to = (t / cycle).floor() as i64;
            for k in from..=to {
                for e in &a.events {
                    let at = k as f64 * cycle + e.t;
                    if at > fired && at <= t {
                        due.push((e.clone(), emote_figure::anchor(&pose, emote_figure::anchor_of(&e.at))));
                    }
                }
            }
            fired = t;
        }
        let turn = me.yaw().to_radians();
        let flying = &mut flying;
        let joints = &joints;
        view.update(ui, |s| {
            for (e, point) in due {
                spawn(s, particles, flying, &e, point, turn, now);
            }
            apply_pose(s, joints, &mut limbs, &pose, folds.as_ref());
            // particles rise and fade
            flying.retain(|p| {
                let age = now.saturating_sub(p.born) as f64 / 1e9;
                if age > p.life {
                    s.free_view(p.node);
                    return false;
                }
                s.set_translate_x(p.node, p.x + p.vx * age);
                s.set_translate_y(p.node, p.y + p.vy * age);
                s.material_mut(p.material).opacity = 1.0 - age / p.life;
                true
            });
        });
    });
    Some(wrapper)
}

/// One frame of an emote on a skin, drawn offscreen (gates): `t` seconds into the animation, `yaw` degrees. Returns
/// width, height and premultiplied ARGB.
pub fn emote_still(skin_png: &[u8], slim: bool, a: &Animation, t: f64, yaw: f64, (w, h): (f64, f64)) -> Option<(usize, usize, Vec<u32>)> {
    let skin = Skin::from_png(skin_png)?;
    let EmoteScene { mut scene, root, rig, camera, yaw: yaw_t, joints, mut limbs, .. } = emote_scene(&skin, slim);
    let _ = rig;
    scene.set_transform(yaw_t, y_rotate(yaw));
    let mut pose = emote_figure::REST;
    let local = if a.looping { t % a.duration().max(0.05) } else { t.min(a.duration()) };
    let folds = a.pose_bent(local * a.fps, &mut pose);
    apply_pose(&mut scene, &joints, &mut limbs, &pose, folds.as_ref());
    let frame = scene.render(
        root,
        &crate::scene3d::RenderParams { width: w, height: h, scale: 1.0, camera, fill: crate::color::Rgba::rgb(36, 38, 48), antialiasing: true },
    );
    Some((frame.w, frame.h, frame.argb))
}
