//! Port of `ui/PlayerSkin3DView`: the rotatable 3D player (plain / showcase / emote / Home's idle player), the cloak
//! on its back and the cloak thumbnail. Bodywear ([`wear3d`], `ui/Wear3D`) is attached to the plain viewers as in
//! Java, once [`wear3d::set_env`] was called.
//!
//! `velo.no3d`'s flat stand-in is not needed: the 3D here is drawn in software.

pub mod model;
pub(crate) mod bend;
pub(crate) mod limb_fx;
pub mod wear3d;

mod emote;
mod idle;

pub use emote::{create_emote_viewer, emote_still};
pub(crate) use idle::{elbow, LeftArm, HOLD_PITCH};
#[cfg(test)]
pub(crate) use idle::{apply_idle, blend_emote, idle_pose, idle_scene};
#[cfg(test)]
pub(crate) use model::Skin;
pub use idle::{create_idle_viewer, party_hat_on, set_party_hat, understudy, IdleControl, Understudy};

use std::cell::{Cell, RefCell};
use std::rc::Rc;

use velo_core::data::gif_frames;
use velo_core::env::EnvRef;

use crate::color::Rgba;
use crate::event::EventType;
use crate::image::Image;
use crate::node::NodeId;
use crate::scene3d::view::{sub_scene, while_shown};
use crate::scene3d::{Material, MaterialId, RenderParams, Scene3D, SubScene, Transform, TransformId, N3};
use crate::ui::Ui;
use crate::wings3d::Wings3D;

use model::*;

pub(crate) struct BodyBones(pub [N3; 6], pub bool);

/// A live viewer: what AuraFx and the party lobby read from the node's properties (`velo.yaw`, `velo.camera`,
/// `velo.subScene`). Stored on the viewer node: [`viewer`].
#[derive(Clone)]
pub struct Viewer {
    pub view: SubScene,
    pub model: N3,
    pub rig: N3,
    pub camera: N3,
    yaw: TransformId,
    yaw_angle: Rc<Cell<f64>>,
    /// The camera distance what is drawn around the player (an aura's ground circle) needs to stay inside the box;
    /// 0 = nothing asks. Shared by every clone of the viewer.
    needs_distance: Rc<Cell<f64>>,
}

impl Viewer {
    pub(crate) fn new(view: SubScene, model: N3, rig: N3, camera: N3, yaw: TransformId, angle: f64) -> Viewer {
        Viewer { view, model, rig, camera, yaw, yaw_angle: Rc::new(Cell::new(angle)), needs_distance: Rc::new(Cell::new(0.0)) }
    }

    pub fn node(&self) -> NodeId {
        self.view.wrapper()
    }

    /// `yaw.getAngle()` (degrees)
    pub fn yaw(&self) -> f64 {
        self.yaw_angle.get()
    }

    pub fn set_yaw(&self, ui: &mut Ui, angle: f64) {
        self.yaw_angle.set(angle);
        let t = self.yaw;
        self.view.update(ui, |s| s.set_transform(t, y_rotate(angle)));
    }

    /// The camera's field of view (degrees) and position (`velo.camera`).
    pub fn camera(&self) -> (f64, [f64; 3]) {
        let s = self.view.state.borrow();
        (s.scene.camera_fov(self.camera), s.scene.translate_of(self.camera))
    }

    /// Asks the idle viewer's camera to stay at least `distance` away (only ever grows; other viewers ignore it).
    pub fn need_distance(&self, distance: f64) {
        if distance > self.needs_distance.get() {
            self.needs_distance.set(distance);
        }
    }

    pub(crate) fn needed_distance(&self) -> f64 {
        self.needs_distance.get()
    }

    pub fn camera_z(&self) -> f64 {
        self.view.state.borrow().scene.translate_of(self.camera)[2]
    }

    pub fn set_camera_z(&self, ui: &mut Ui, z: f64) {
        let c = self.camera;
        self.view.update(ui, |s| s.set_translate_z(c, z));
    }

    /// A point of the player model (its own space) on the viewer: `(x, y, distance)`.
    pub fn project_model(&self, ui: &Ui, point: [f64; 3]) -> Option<(f64, f64, f64)> {
        self.view.project(ui, self.model, point)
    }
}

/// The viewer behind a node made by this module (`None` for anything else).
pub fn viewer(ui: &Ui, node: NodeId) -> Option<Viewer> {
    ui.data::<Viewer>(node).map(|v| (*v).clone())
}

/// The viewer's figure as it stands right now, for a 3D place. `floor` (model space) is found on the first call and
/// kept, so a jump of an emote stays a jump.
pub fn place_figure(ui: &Ui, node: NodeId, floor: &Cell<Option<f64>>) -> Option<crate::place::Figure> {
    let viewer = viewer(ui, node)?;
    let state = viewer.view.state.borrow();
    Some(crate::place::Figure::standing(&state.scene, viewer.rig, floor))
}

/// What `createViewer`'s long argument list says.
pub struct Options<'a> {
    /// One frame: a still cloak; more animate on their own delays.
    pub cape: Option<&'a [gif_frames::Frame]>,
    /// Drag to orbit, scroll to zoom.
    pub interactive: bool,
    pub initial_yaw: f64,
    /// Turns on its own; resumes 3 s after the last drag.
    pub auto_spin: bool,
    /// Adds more to the player model (wings), in its own space.
    pub decorate: Option<Decorate<'a>>,
}

/// `Consumer<Group> decorate`: gets the viewer and the group to add to.
pub type Decorate<'a> = Box<dyn FnOnce(&mut Ui, &SubScene, N3) + 'a>;

impl Default for Options<'_> {
    fn default() -> Self {
        Options { cape: None, interactive: true, initial_yaw: 20.0, auto_spin: false, decorate: None }
    }
}

/// `createViewer(skin, slim)`: `None` if the skin can't be read.
pub fn create_viewer(ui: &mut Ui, skin_png: &[u8], slim: bool) -> Option<NodeId> {
    create_viewer_with(ui, skin_png, slim, Options::default())
}

/// `createShowcase`: starts with the back to the viewer and slowly spins.
pub fn create_showcase(ui: &mut Ui, skin_png: &[u8], slim: bool, cape: Option<&[gif_frames::Frame]>) -> Option<NodeId> {
    create_viewer_with(ui, skin_png, slim, Options { cape, interactive: true, initial_yaw: 150.0, auto_spin: true, decorate: None })
}

/// `createWingsShowcase`: your skin, turned so the back faces you, slowly spinning, with wings on its back -
/// `on_wings` gets them to pick the pair and the motion.
pub fn create_wings_showcase(
    ui: &mut Ui,
    env: &EnvRef,
    skin_png: &[u8],
    slim: bool,
    on_wings: impl FnOnce(&mut Ui, Wings3D),
) -> Option<NodeId> {
    let env = env.clone();
    let options = Options {
        initial_yaw: 155.0,
        auto_spin: true,
        decorate: Some(Box::new(move |ui, view, model| {
            let wings = Wings3D::new(ui, &env, view, model);
            on_wings(ui, wings);
        })),
        ..Default::default()
    };
    create_viewer_with(ui, skin_png, slim, options)
}

/// The scene of a plain viewer without any interaction: also what thumbnails and gates render.
pub struct Figure {
    pub scene: Scene3D,
    pub root: N3,
    pub model: N3,
    pub rig: N3,
    pub camera: N3,
    pub yaw: TransformId,
    pub cape: Option<CapeModel>,
}

/// The scene graph of `createViewer` (`None` if the skin can't be read).
pub fn figure(skin_png: &[u8], slim: bool, cape: Option<&[gif_frames::Frame]>, initial_yaw: f64) -> Option<Figure> {
    let skin = Skin::from_png(skin_png)?;
    let mut scene = Scene3D::new();
    let model = scene.group();
    let material = scene.add_material(Material { diffuse_map: Some(skin.texture()), ..Default::default() });
    let parts = parts(slim);
    for part in &parts {
        add_part(&mut scene, model, material, part);
    }
    if let Some(layers) = layer_voxels(&mut scene, &skin, &parts) {
        scene.add_child(model, layers);
    }
    let cape = add_cape(&mut scene, model, cape);
    let rig = scene.group();
    scene.add_child(rig, model);
    // Yaw is the only interactive rotation - the model always stays upright.
    let yaw = scene.add_transform(rig, y_rotate(initial_yaw));
    let camera = scene.camera(30.0, 0.1, 1000.0);
    scene.set_translate_z(camera, -80.0);
    let root = scene.group();
    scene.add_children(root, &[rig, camera]);
    viewer_lights(&mut scene, root);
    Some(Figure { scene, root, model, rig, camera, yaw, cape })
}

fn add_cape(scene: &mut Scene3D, parent: N3, frames: Option<&[gif_frames::Frame]>) -> Option<CapeModel> {
    let frames = frames.filter(|f| !f.is_empty())?;
    let width = if frames.len() > 1 { ANIMATED_TEXTURE_WIDTH } else { STILL_TEXTURE_WIDTH };
    let cape = cape_model(scene, &frames[0], width);
    scene.add_child(parent, cape.node);
    Some(cape)
}

/// `addCape`'s timer: the gentle sway, and animated cloaks switching frames.
pub(crate) fn animate_cape(ui: &mut Ui, view: &SubScene, cape: &CapeModel, frames: &[gif_frames::Frame]) -> std::rc::Rc<std::cell::Cell<f64>> {
    // degrees on top of the rest angle: a pose lifts the cloak
    let lift = std::rc::Rc::new(std::cell::Cell::new(0.0f64));
    let extra = lift.clone();
    let (swing, mesh_view) = (cape.swing, cape.mesh_view);
    let frames: Vec<gif_frames::Frame> = frames.to_vec();
    let mut materials: Vec<Option<MaterialId>> = vec![None; frames.len()];
    materials[0] = Some(cape.material);
    let mut index = 0usize;
    let mut frame_start: Option<u64> = None;
    let v = view.clone();
    crate::scene3d::view::while_shown_paced(ui, view.wrapper(), Some(view.pace()), move |ui, now| {
        let angle = CAPE_REST_ANGLE + extra.get() + (now as f64 / 9e8).sin() * 3.5 + (now as f64 / 3.7e8).sin() * 0.8;
        let mut switch = None;
        if frames.len() > 1 {
            match frame_start {
                None => frame_start = Some(now),
                Some(start) => {
                    if ((now - start) / 1_000_000) as i64 >= frames[index].delay_millis as i64 {
                        frame_start = Some(now);
                        index = (index + 1) % frames.len();
                        switch = Some(index);
                    }
                }
            }
        }
        v.update(ui, |s| {
            s.set_transform(swing, x_rotate(angle));
            if let Some(i) = switch {
                let material = *materials[i].get_or_insert_with(|| {
                    s.add_material(Material { diffuse_map: Some(cape_texture(&frames[i], ANIMATED_TEXTURE_WIDTH)), ..Default::default() })
                });
                s.set_material(mesh_view, material);
            }
        });
    });
    lift
}

/// `createViewer(skin, slim, capeFrames, interactive, initialYaw, autoSpin, decorate)`
pub fn create_viewer_with(ui: &mut Ui, skin_png: &[u8], slim: bool, options: Options) -> Option<NodeId> {
    let Figure { scene, root, model, rig, camera, yaw, cape } = figure(skin_png, slim, options.cape, options.initial_yaw)?;
    let view = sub_scene(ui, scene, root, camera);
    let me = Viewer::new(view.clone(), model, rig, camera, yaw, options.initial_yaw);
    let wrapper = view.wrapper();
    ui.set_pick_on_bounds(wrapper, options.interactive);
    ui.set_data(wrapper, me.clone());
    if let (Some(cape), Some(frames)) = (&cape, options.cape) {
        animate_cape(ui, &view, cape, frames);
    }
    if let Some(decorate) = options.decorate {
        decorate(ui, &view, model);
    }
    // Your bodywear (and the Store's / Locker's try-on).
    wear3d::attach(ui, &view, model, slim);

    // set by input, turned into a time by the spin timer
    let touched = Rc::new(Cell::new(false));
    if options.interactive {
        let last_x = Rc::new(Cell::new(0.0));
        let (x, t) = (last_x.clone(), touched.clone());
        ui.on_mouse_pressed(wrapper, move |_, e| {
            x.set(e.scene_x);
            t.set(true);
        });
        let (x, t, v) = (last_x, touched.clone(), me.clone());
        ui.on_mouse_dragged(wrapper, move |ui, e| {
            let dx = e.scene_x - x.get();
            v.set_yaw(ui, v.yaw() + dx * 0.5);
            x.set(e.scene_x);
            t.set(true);
        });
        let v = me.clone();
        ui.add_event_handler(wrapper, EventType::Scroll, move |ui, e| {
            let z = v.camera_z() + e.delta_y * 0.15;
            v.set_camera_z(ui, z.clamp(-180.0, -35.0));
            // or the ScrollPane around the viewer would scroll too
            e.consume();
        });
    }
    if options.auto_spin {
        let v = me;
        let last = RefCell::new(0u64);
        let mut interaction: Option<u64> = None;
        while_shown(ui, wrapper, move |ui, now| {
            if touched.replace(false) {
                interaction = Some(now);
            }
            let mut last = last.borrow_mut();
            let dt = if *last == 0 { 0.0 } else { ((now - *last) as f64 / 1e9).min(0.05) };
            *last = now;
            if interaction.is_none_or(|t| now - t > 3_000_000_000) {
                v.set_yaw(ui, v.yaw() + dt * 18.0);
            }
        });
    }
    Some(wrapper)
}

/// A transparent 3D render of just the cloak at a three-quarter angle - for cards and lists, where a live view per
/// item would be wasteful. `width` x `height` pixels.
pub fn cape_thumbnail(texture: &gif_frames::Frame, width: f64, height: f64) -> Option<Image> {
    let (scene, root, camera) = cape_thumbnail_scene(texture, width, height);
    scene.render(root, &RenderParams { width, height, scale: 1.0, camera, fill: Rgba::TRANSPARENT, antialiasing: true }).to_image()
}

pub fn cape_thumbnail_scene(texture: &gif_frames::Frame, width: f64, height: f64) -> (Scene3D, N3, N3) {
    // The cloak covers about half the thumbnail: twice the thumbnail's size is already enough texels.
    let texture_width = (width.max(height) * 2.0).clamp(256.0, 1024.0) as usize;
    let mut s = Scene3D::new();
    let cape = cape_model(&mut s, texture, texture_width);
    s.set_transform(cape.swing, x_rotate(0.0));
    let model = s.group();
    s.add_child(model, cape.node);
    // The outside faces +z (away from the body): turn it towards the camera at a three-quarter angle.
    s.add_transform(model, Transform::Rotate { angle: 180.0 - 32.0, pivot: [0.0; 3], axis: [0.0, 1.0, 0.0] });
    let ambient = s.ambient_light(Rgba::rgb(185, 185, 185));
    let a = key_light(&mut s, [-1.0, -1.0, -1.2], 0.7);
    let b = key_light(&mut s, [1.0, -0.3, -1.0], 0.3);
    let camera = s.camera(26.0, 0.1, 500.0);
    s.set_translate_z(camera, -44.0);
    let root = s.group();
    s.add_children(root, &[model, ambient, a, b, camera]);
    (s, root, camera)
}
