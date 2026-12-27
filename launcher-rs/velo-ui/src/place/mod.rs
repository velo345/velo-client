//! The place behind the launcher's pages: the last visited spot of the game as a real 3D scene, built up block by
//! block, with the player standing in it and a camera that can be turned around them.
//!
//! A [`PlaceView`] is one node. [`PlaceView::load`] reads and meshes a scene on a thread of its own; frames are drawn
//! on the window's GL context ([`render_pending`]). Without GL nothing is drawn (the caller shows a still instead).

pub mod assets;
pub mod gl;
pub mod mesh;
pub mod scene;

use std::cell::{Cell, RefCell};
use std::rc::{Rc, Weak};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::time::Instant;

use skia_safe::gpu::{self, DirectContext};

use crate::node::NodeId;
use crate::scene3d::{Scene3D, Texture, N3};
use crate::ui::Ui;

pub use mesh::{PlaceMesh, Vertex};

static GAME_RUNNING: AtomicBool = AtomicBool::new(false);

/// While a game runs the swaying water and clouds rest, and the game keeps the GPU.
pub fn set_game_running(on: bool) {
    GAME_RUNNING.store(on, Ordering::Relaxed);
}

/// Where the camera stands, measured from the player: right of the first view, forward and up.
#[derive(Clone, Copy, PartialEq, Debug)]
pub struct Shot {
    pub eye: [f32; 3],
    pub to: [f32; 3],
    /// vertical, degrees
    pub fov: f32,
}

impl Shot {
    fn toward(self, goal: Shot, k: f32) -> Shot {
        let mix = |a: f32, b: f32| a + (b - a) * k;
        let v = |a: [f32; 3], b: [f32; 3]| [mix(a[0], b[0]), mix(a[1], b[1]), mix(a[2], b[2])];
        Shot { eye: v(self.eye, goal.eye), to: v(self.to, goal.to), fov: mix(self.fov, goal.fov) }
    }

    fn near(self, other: Shot) -> bool {
        (0..3).all(|i| (self.eye[i] - other.eye[i]).abs() < 0.004 && (self.to[i] - other.to[i]).abs() < 0.004) && (self.fov - other.fov).abs() < 0.02
    }
}

/// The two halves of a picture whose glow is a second one, and the two added up.
type Lit = (std::sync::Weak<Texture>, std::sync::Weak<Texture>, Arc<Texture>);

thread_local! {
    static LIT: RefCell<Vec<Lit>> = const { RefCell::new(Vec::new()) };
}

/// `base` with `glow` added, as the viewers light it; made once per pair (the frames of an animation come round again).
pub(crate) fn lit(base: &Arc<Texture>, glow: &Arc<Texture>) -> Arc<Texture> {
    LIT.with(|held| {
        let mut held = held.borrow_mut();
        if let Some((.., t)) = held.iter().find(|(b, g, _)| b.as_ptr() == Arc::as_ptr(base) && g.as_ptr() == Arc::as_ptr(glow)) {
            return t.clone();
        }
        held.retain(|(b, g, _)| b.strong_count() > 0 && g.strong_count() > 0);
        let (w, h) = (base.width().max(glow.width()), base.height().max(glow.height()));
        let at = |t: &Texture, x: usize, y: usize| t.levels[0].px[(y * t.height() / h) * t.width() + x * t.width() / w];
        let px: Vec<u32> = (0..w * h)
            .map(|i| {
                let (b, g) = (at(base, i % w, i / w), at(glow, i % w, i / w));
                // both premultiplied; the glow only shows where the picture itself is there, as in the viewers
                let a = b[3];
                let c = |k: usize| if a == 0 { 0 } else { ((u32::from(b[k]) + u32::from(g[k])) * 255 / u32::from(a)).min(255) };
                u32::from(a) << 24 | c(0) << 16 | c(1) << 8 | c(2)
            })
            .collect();
        let made = Texture::from_argb(w, h, &px);
        held.push((Arc::downgrade(base), Arc::downgrade(glow), made.clone()));
        made
    })
}

/// A figure standing in the place: its triangles, around the feet, facing +z, in blocks.
#[derive(Clone, Default)]
pub struct Figure {
    triangles: Vec<([f32; 3], [f32; 2], [f32; 3])>,
    /// (texture, first vertex, vertex count)
    runs: Vec<(Arc<Texture>, usize, usize)>,
}

/// The soles of a player model, in model units (y down): the hips are at 4 and the legs 12 long.
const FEET: f64 = 16.0;

impl Figure {
    /// A figure from loose faces already in blocks around the feet: (texture, six corners counter-clockwise, uv).
    pub fn from_faces(faces: impl IntoIterator<Item = (Arc<Texture>, [[f32; 3]; 6], [[f32; 2]; 6])>) -> Figure {
        let mut faces: Vec<_> = faces.into_iter().collect();
        faces.sort_by_key(|f| Arc::as_ptr(&f.0) as usize);
        let mut out = Figure::default();
        for (texture, pos, uv) in faces {
            let (a, b) = ([0, 1, 2].map(|i| pos[1][i] - pos[0][i]), [0, 1, 2].map(|i| pos[2][i] - pos[0][i]));
            let n = [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
            let len = (n[0] * n[0] + n[1] * n[1] + n[2] * n[2]).sqrt().max(1e-9);
            let n = n.map(|v| v / len);
            let first = out.triangles.len();
            out.triangles.extend((0..6).map(|i| (pos[i], uv[i], n)));
            match out.runs.last_mut() {
                Some(r) if Arc::ptr_eq(&r.0, &texture) => r.2 += 6,
                _ => out.runs.push((texture, first, 6)),
            }
        }
        out
    }

    /// The figure of a 3D viewer's scene (player, cape, wings...). Its model units are skin pixels, y down.
    pub fn of(scene: &Scene3D, root: N3) -> Figure {
        Figure::standing(scene, root, &Cell::new(None))
    }

    /// [`Figure::of`] with the feet where `floor` says (found and stored when it says nothing).
    pub fn standing(scene: &Scene3D, root: N3, floor: &Cell<Option<f64>>) -> Figure {
        let mut tris: Vec<(Arc<Texture>, [[f64; 3]; 3], [[f32; 2]; 3])> = Vec::new();
        scene.triangles(root, |material, pos, uv| {
            // the glow of a cosmetic is where much of it (and its whole animation) lives
            let picture = match (&material.diffuse_map, &material.self_illum_map) {
                (Some(d), Some(g)) if !Arc::ptr_eq(d, g) => Some(lit(d, g)),
                (d, g) => d.clone().or_else(|| g.clone()),
            };
            if let Some(t) = picture {
                tris.push((t, pos, uv));
            }
        });
        // the feet are where the legs end, whatever hangs lower: measured from the picture, long wings, a tail or a
        // party member caught mid-move lifted the whole figure off the ground
        let floor = floor.get().unwrap_or_else(|| {
            floor.set(Some(FEET));
            FEET
        });
        // skin pixels to blocks, as the game draws a player
        let k = 0.9375 / 16.0;
        tris.sort_by_key(|t| Arc::as_ptr(&t.0) as usize);
        let mut out = Figure::default();
        for (texture, pos, uv) in tris {
            let p = pos.map(|p| [(p[0] * k) as f32, ((floor - p[1]) * k) as f32, (-p[2] * k) as f32]);
            let (a, b) = ([0, 1, 2].map(|i| p[1][i] - p[0][i]), [0, 1, 2].map(|i| p[2][i] - p[0][i]));
            let mut n = [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
            let len = (n[0] * n[0] + n[1] * n[1] + n[2] * n[2]).sqrt().max(1e-9);
            // outwards, whatever the winding
            let middle = [0, 1, 2].map(|i| (p[0][i] + p[1][i] + p[2][i]) / 3.0);
            let out_of = [middle[0], middle[1] - 1.0, middle[2]];
            let sign = if n[0] * out_of[0] + n[1] * out_of[1] * 0.3 + n[2] * out_of[2] < 0.0 { -1.0 } else { 1.0 };
            n = n.map(|v| v / len * sign);
            let first = out.triangles.len();
            for i in 0..3 {
                out.triangles.push((p[i], uv[i], n));
            }
            match out.runs.last_mut() {
                Some(r) if Arc::ptr_eq(&r.0, &texture) => r.2 += 3,
                _ => out.runs.push((texture, first, 3)),
            }
        }
        out
    }
}

/// Where a figure stands: right and forward of the player's spot (first view), and how it is turned from facing back.
/// A new `id` appears with the spawn-in; one that is gone leaves with the reverse of it.
#[derive(Clone)]
pub struct Actor {
    pub id: u64,
    pub figure: Figure,
    pub right: f32,
    pub forward: f32,
    pub turn: f32,
}

/// How long one place takes to turn into the next (seconds): as long as the ring in the shader needs.
/// How fast the blocks arrive (the meshes' delays are some 3.5 s deep: built in about 1.5 s).
const BUILD_PACE: f32 = 2.2;
const SWAP: f32 = 1.75;

/// How long the camera takes to close in on the player (seconds).
const ZOOM: f32 = 0.65;

/// How long a figure takes to come and to go (seconds).
const ARRIVE: f32 = 0.95;
const LEAVE: f32 = 0.6;

/// A figure on the stage and how far it is in or out.
struct Track {
    actor: Actor,
    born: Option<Instant>,
    gone: Option<Instant>,
    /// where it was drawn last: the feet in the world and how it is turned
    placed: Option<([f32; 3], f32)>,
    /// where it stood as a place change began (in the coming place's grid): it glides over from there
    from: Option<([f32; 3], f32)>,
}

struct State {
    node: NodeId,
    canvas: NodeId,
    /// the place before this one and the camera it was last seen with, while the new one takes over block by block
    swap: Option<(gl::Swap, Instant)>,
    /// another place replaced the one on screen: its next frame is the first of the new one
    swapped: bool,
    mesh: Option<Arc<PlaceMesh>>,
    surface: Option<skia_safe::Surface>,
    /// half size, quarter size and blurred quarter of the last frame, for the frosted panels
    frost: Vec<skia_safe::Surface>,
    generation: u64,
    loading: Option<String>,
    key: String,
    /// when the build-up of the mesh on screen began
    since: Instant,
    shot: Shot,
    goal: Shot,
    /// closing in on the player right before the launcher minimizes: where it is and where it goes (0 = the normal view, 1 = close up)
    zoom: (f32, f32),
    /// dragged by the user: around the player (radians) and up (blocks)
    orbit: (f32, f32),
    orbit_goal: (f32, f32),
    /// how far the camera had to come closer to keep blocks out of the way, and go higher
    pull: (f32, f32),
    actors: Vec<Actor>,
    /// Asked every frame for figures that move (your player with its idle and emotes).
    live: Option<Live>,
    cast: Vec<Track>,
    dirty: bool,
    shown: bool,
    paused: bool,
    last: Instant,
    /// last used camera, for projecting tags
    used: Option<([f32; 3], [f32; 3], f32, f32)>,
}

/// Figures that move: asked again for every frame.
pub type Live = Rc<dyn Fn(&mut Ui) -> Vec<Actor>>;

/// The node showing a place.
#[derive(Clone)]
pub struct PlaceView {
    pub node: NodeId,
    state: Rc<RefCell<State>>,
}

thread_local! {
    static VIEWS: RefCell<Vec<Weak<RefCell<State>>>> = const { RefCell::new(Vec::new()) };
    static PACE: RefCell<Option<Rc<Cell<f64>>>> = const { RefCell::new(None) };
}

/// The first view: the player a bit right of the middle, seen whole.
// you in the middle of the picture, high enough to clear Home's Play row
pub const HOME: Shot = Shot { eye: [-0.25, -6.4, 1.2], to: [0.0, 0.0, 1.0], fov: 42.0 };

impl PlaceView {
    pub fn new(ui: &mut Ui) -> PlaceView {
        let canvas = ui.canvas(1.0, 1.0);
        ui.set_managed(canvas, false);
        let node = ui.pane(&[canvas]);
        ui.set_min_size(node, 0.0, 0.0);
        ui.set_mouse_transparent(node, true);
        ui.set_visible(node, false);
        let now = Instant::now();
        let state = Rc::new(RefCell::new(State {
            node,
            canvas,
            swap: None,
            swapped: false,
            mesh: None,
            surface: None,
            frost: Vec::new(),
            generation: 0,
            loading: None,
            key: String::new(),
            since: now,
            shot: HOME,
            goal: HOME,
            zoom: (0.0, 0.0),
            orbit: (0.0, 0.0),
            orbit_goal: (0.0, 0.0),
            pull: (1.0, 0.0),
            actors: Vec::new(),
            live: None,
            cast: Vec::new(),
            dirty: true,
            shown: false,
            paused: false,
            last: now,
            used: None,
        }));
        VIEWS.with(|v| v.borrow_mut().push(Rc::downgrade(&state)));
        for prop in [crate::node::Prop::Width, crate::node::Prop::Height] {
            let s = state.clone();
            ui.listen(node, prop, move |ui, n| {
                let (w, h) = (ui.width(n), ui.height(n));
                ui.set_shape_size(canvas, w, h);
                s.borrow_mut().dirty = true;
                ui.repaint(canvas);
            });
        }
        let pace = Rc::new(Cell::new(16.0));
        let (s, p) = (state.clone(), pace.clone());
        crate::scene3d::view::while_shown_paced(ui, node, Some(pace), move |ui, _| {
            let canvas = {
                let mut s = s.borrow_mut();
                if !s.shown || s.paused || s.mesh.is_none() {
                    return;
                }
                // full rate while something moves, else the sway of water and clouds is enough at 20 fps
                let changing = s.swap.is_some() || s.cast.iter().any(|t| t.gone.is_some() || t.born.is_none_or(|b| b.elapsed().as_secs_f32() < ARRIVE));
                let moving = changing || s.since.elapsed().as_secs_f32() < s.mesh.as_ref().map_or(0.0, |m| m.built_after) || !s.shot.near(s.goal) || s.zoom.0 != s.zoom.1 || (s.orbit.0 - s.orbit_goal.0).abs() > 0.002 || (s.orbit.1 - s.orbit_goal.1).abs() > 0.004;
                let idle = if s.live.is_some() { 33.0 } else { 50.0 };
                p.set(if moving { 16.0 } else { idle });
                // beside a running game only real movement is drawn; the margin: pulses come a little early, and a tight limit
                // would leave out every other frame
                if !moving && (GAME_RUNNING.load(Ordering::Relaxed) || s.last.elapsed().as_secs_f64() * 1000.0 < idle - 7.0) {
                    return;
                }
                s.dirty = true;
                s.canvas
            };
            ui.request_paint(canvas);
        });
        PlaceView { node, state }
    }

    /// Whether 3D places can be drawn here at all.
    pub fn available() -> bool {
        gl::ready()
    }

    /// Shows the place of `key`, read and meshed by `build` on a thread of its own. The same key again does nothing;
    /// a newer call replaces a load still under way. The blocks build up when it arrives.
    pub fn load(&self, ui: &mut Ui, key: &str, build: impl FnOnce() -> Result<PlaceMesh, String> + Send + 'static) {
        let generation = {
            let mut s = self.state.borrow_mut();
            if s.loading.as_deref() == Some(key) || (s.loading.is_none() && s.key == key) {
                return;
            }
            s.generation += 1;
            s.loading = Some(key.to_string());
            s.generation
        };
        let handle = ui.handle();
        let node = self.node;
        ui.set_data(node, self.clone());
        let key = key.to_string();
        std::thread::Builder::new()
            .name("velo-place".into())
            .spawn(move || {
                let mesh = build();
                // the loader's working memory (scene, game jar, pictures) goes back to the system
                #[cfg(all(target_os = "linux", target_env = "gnu"))]
                // SAFETY: no arguments to get wrong
                unsafe {
                    libc::malloc_trim(0);
                }
                handle.run_later(move |ui| {
                    let Some(view) = ui.data::<PlaceView>(node).map(|v| (*v).clone()) else { return };
                    let canvas = {
                        let mut s = view.state.borrow_mut();
                        if s.generation != generation {
                            return;
                        }
                        s.loading = None;
                        s.key = key;
                        match mesh {
                            Ok(mesh) => {
                                // a first place builds up; another one takes over the old one block by block
                                s.swapped = s.mesh.is_some() && s.surface.is_some();
                                let now = Instant::now();
                                s.swap = match (&s.mesh, s.used) {
                                    (Some(from), Some((eye, to, fov, _))) if s.swapped => Some((gl::Swap { time: 0.0, from: from.clone(), eye, to, fov }, now)),
                                    _ => None,
                                };
                                let standing = if s.swapped { mesh.built_after + 2.0 } else { 0.0 };
                                s.mesh = Some(Arc::new(mesh));
                                s.since = Instant::now().checked_sub(std::time::Duration::from_secs_f32(standing)).unwrap_or_else(Instant::now);
                                if !s.swapped {
                                    s.cast.clear();
                                }
                                s.orbit = (0.0, 0.0);
                                s.orbit_goal = (0.0, 0.0);
                                s.pull = (1.0, 0.0);
                                s.dirty = true;
                            }
                            Err(e) => eprintln!("[ui] place: {e}"),
                        }
                        s.canvas
                    };
                    ui.request_paint(canvas);
                });
            })
            .ok();
    }

    /// A place is up or on its way here (false without GL or an installed game: viewers then draw themselves).
    pub fn has_place(&self) -> bool {
        let s = self.state.borrow();
        gl::ready() && (s.mesh.is_some() || s.loading.is_some())
    }

    /// A place is still being read and meshed.
    pub fn loading(&self) -> bool {
        self.state.borrow().loading.is_some()
    }

    /// Plays the build-up again.
    pub fn rebuild(&self, ui: &mut Ui) {
        let canvas = {
            let mut s = self.state.borrow_mut();
            s.since = Instant::now();
            s.swap = None;
            s.swapped = false;
            s.cast.clear();
            s.dirty = true;
            s.canvas
        };
        ui.request_paint(canvas);
    }

    pub fn set_shown(&self, ui: &mut Ui, on: bool) {
        let canvas = {
            let mut s = self.state.borrow_mut();
            if s.shown == on {
                return;
            }
            s.shown = on;
            s.dirty = true;
            if !on {
                s.surface = None;
                s.frost = Vec::new();
                s.swap = None;
            }
            s.canvas
        };
        ui.set_visible(self.node, on);
        if !on {
            ui.frost_source = None;
        }
        if on {
            ui.request_paint(canvas);
        } else {
            ui.set_canvas_image(canvas, None);
        }
    }

    /// No new frames (the window is away or the game runs); the last picture stays.
    pub fn set_paused(&self, on: bool) {
        self.state.borrow_mut().paused = on;
    }

    /// The camera moves over to this shot.
    pub fn set_shot(&self, ui: &mut Ui, shot: Shot) {
        let canvas = {
            let mut s = self.state.borrow_mut();
            if s.goal == shot {
                return;
            }
            s.goal = shot;
            s.dirty = true;
            s.canvas
        };
        ui.request_paint(canvas);
    }

    /// The camera closes in on the player (`ZOOM` seconds), or goes back the same way.
    pub fn zoom(&self, ui: &mut Ui, on: bool) {
        self.zoom_to(ui, if on { 1.0 } else { 0.0 }, false);
    }

    /// The normal view again at once, for when nobody sees it.
    pub fn reset_zoom(&self, ui: &mut Ui) {
        self.zoom_to(ui, 0.0, true);
    }

    fn zoom_to(&self, ui: &mut Ui, goal: f32, at_once: bool) {
        let canvas = {
            let mut s = self.state.borrow_mut();
            s.zoom.1 = goal;
            if at_once {
                s.zoom.0 = goal;
            }
            s.dirty = true;
            s.canvas
        };
        ui.request_paint(canvas);
        if at_once {
            return;
        }
        // on a timer of its own: the usual one rests as soon as the game window takes the focus
        let (state, began, own) = (self.state.clone(), Instant::now(), Rc::new(Cell::new(None)));
        let id = own.clone();
        let timer = ui.animation_timer(move |ui, _| {
            let done = {
                let mut s = state.borrow_mut();
                s.dirty = true;
                s.zoom.0 == s.zoom.1
            };
            ui.request_paint(canvas);
            if done || began.elapsed().as_secs_f32() > ZOOM * 3.0 {
                if let Some(t) = own.get() {
                    ui.dispose_timer(t);
                }
            }
        });
        id.set(Some(timer));
        ui.start_timer(timer);
    }

    /// Turns the camera around the player by a drag of `dx`, `dy` logical pixels.
    pub fn orbit_by(&self, ui: &mut Ui, dx: f64, dy: f64) {
        let canvas = {
            let mut s = self.state.borrow_mut();
            s.orbit_goal.0 += dx as f32 * 0.009;
            s.orbit_goal.1 = (s.orbit_goal.1 + dy as f32 * 0.012).clamp(-0.7, 3.5);
            s.dirty = true;
            s.canvas
        };
        ui.request_paint(canvas);
    }

    /// Turns the camera to `turn` radians around the player and `up` blocks higher (0, 0 = the first view).
    pub fn set_orbit(&self, ui: &mut Ui, turn: f32, up: f32) {
        let canvas = {
            let mut s = self.state.borrow_mut();
            // the short way round, however often it was dragged in circles
            use std::f32::consts::{PI, TAU};
            s.orbit.0 = turn + (s.orbit.0 - turn + PI).rem_euclid(TAU) - PI;
            s.orbit_goal = (turn, up);
            s.dirty = true;
            s.canvas
        };
        ui.request_paint(canvas);
    }

    pub fn set_actors(&self, ui: &mut Ui, actors: Vec<Actor>) {
        let canvas = {
            let mut s = self.state.borrow_mut();
            s.actors = actors;
            s.dirty = true;
            s.canvas
        };
        ui.request_paint(canvas);
    }

    /// Figures that move, drawn besides the ones of [`PlaceView::set_actors`] (None = none).
    pub fn set_live(&self, ui: &mut Ui, live: Option<Live>) {
        let canvas = {
            let mut s = self.state.borrow_mut();
            s.live = live;
            s.dirty = true;
            s.canvas
        };
        ui.request_paint(canvas);
    }

    /// Where the figure `id` really stands: right, forward and height over the spot.
    pub fn standing(&self, id: u64) -> Option<(f32, f32, f32)> {
        let s = self.state.borrow();
        let mesh = s.mesh.as_ref()?;
        let mut taken = Vec::new();
        for t in s.cast.iter().filter(|t| t.gone.is_none()) {
            let at = place_of(mesh, &t.actor, &taken);
            if let Some((r, f, _)) = at {
                taken.push((r, f));
            }
            if t.actor.id == id {
                return at;
            }
        }
        None
    }

    /// How far figure `id` has come together (0 = not there yet, 1 = all of it): what floats around it fades along.
    pub fn arrival(&self, id: u64) -> f32 {
        let s = self.state.borrow();
        let Some(t) = s.cast.iter().find(|t| t.actor.id == id && t.gone.is_none()) else { return 0.0 };
        t.born.map_or(0.0, |b| (b.elapsed().as_secs_f32() / ARRIVE).min(1.0))
    }

    /// Where a point of figure `id`'s own model (the viewer's units, y down, feet at `floor`) is on the node: x, y and
    /// the distance in the same units. None while the figure is not on the stage.
    pub fn project_figure(&self, ui: &Ui, id: u64, floor: f64, point: [f64; 3]) -> Option<(f64, f64, f64)> {
        let s = self.state.borrow();
        let (eye, to, fov, aspect) = s.used?;
        let (at, angle) = s.cast.iter().find(|t| t.actor.id == id)?.placed?;
        let k = 0.9375 / 16.0;
        let l = [(point[0] * k) as f32, ((floor - point[1]) * k) as f32, (-point[2] * k) as f32];
        let (sin, cos) = angle.sin_cos();
        let p = [at[0] + l[0] * cos + l[2] * sin, at[1] + l[1], at[2] - l[0] * sin + l[2] * cos];
        let m = gl::view_projection(eye, to, fov, aspect);
        let c = [0, 1, 2, 3].map(|r| m[r] * p[0] + m[4 + r] * p[1] + m[8 + r] * p[2] + m[12 + r]);
        (c[3] > 0.1).then(|| {
            let x = ((c[0] / c[3] + 1.0) / 2.0) as f64 * ui.width(s.node);
            let y = ((c[1] / c[3] + 1.0) / 2.0) as f64 * ui.height(s.node);
            (x, y, c[3] as f64 / k)
        })
    }

    /// The blocks between the camera and figure `id` that stand higher than its feet, as faces on the node: what has
    /// to be cut out of anything flat drawn around the figure. The flag says the block stands before all of it; without,
    /// it stands beside the figure and hides only what is behind its middle.
    pub fn cover(&self, ui: &Ui, id: u64) -> Vec<(Vec<(f64, f64)>, bool)> {
        let s = self.state.borrow();
        let (Some(mesh), Some((eye, to, fov, aspect))) = (s.mesh.as_ref(), s.used) else { return Vec::new() };
        let Some((at, _)) = s.cast.iter().find(|t| t.actor.id == id).and_then(|t| t.placed) else { return Vec::new() };
        let m = gl::view_projection(eye, to, fov, aspect);
        let (w, h) = (ui.width(s.node), ui.height(s.node));
        // a face reaching behind the camera is cut off at the near plane, not left out: up close it covers the most
        let screen = |corners: [[f32; 3]; 4]| {
            let clip = corners.map(|p| [0, 1, 2, 3].map(|r| m[r] * p[0] + m[4 + r] * p[1] + m[8 + r] * p[2] + m[12 + r]));
            let mut seen = Vec::with_capacity(5);
            for i in 0..4 {
                let (a, b) = (clip[i], clip[(i + 1) % 4]);
                if a[3] > 0.1 {
                    seen.push(a);
                }
                if (a[3] > 0.1) != (b[3] > 0.1) {
                    let t = (0.1 - a[3]) / (b[3] - a[3]);
                    seen.push([0, 1, 2, 3].map(|r| a[r] + (b[r] - a[r]) * t));
                }
            }
            seen.iter().map(|c| (((c[0] / c[3] + 1.0) / 2.0) as f64 * w, ((c[1] / c[3] + 1.0) / 2.0) as f64 * h)).collect::<Vec<_>>()
        };
        let middle = (eye[0] - at[0]).hypot(eye[2] - at[2]);
        let (fx, fy, fz) = (at[0].floor() as i32, at[1].floor() as i32, at[2].floor() as i32);
        let mut out = Vec::new();
        for y in fy - 1..fy + 4 {
            for z in fz - 7..=fz + 7 {
                for x in fx - 7..=fx + 7 {
                    if !(0..96).contains(&x) || !(0..96).contains(&y) || !(0..96).contains(&z) {
                        continue;
                    }
                    let top = mesh.top[(y as usize * 96 + z as usize) * 96 + x as usize];
                    let (x0, y0, z0) = (x as f32, y as f32, z as f32);
                    let (x1, y1, z1) = (x0 + 1.0, y0 + f32::from(top) / 16.0, z0 + 1.0);
                    let away = (eye[0] - x0 - 0.5).hypot(eye[2] - z0 - 0.5);
                    if top == 0 || y1 <= at[1] + 0.05 || away > middle + 0.55 {
                        continue;
                    }
                    let faces = [
                        (eye[1] > y1, [[x0, y1, z0], [x1, y1, z0], [x1, y1, z1], [x0, y1, z1]]),
                        (eye[0] < x0, [[x0, y0, z0], [x0, y0, z1], [x0, y1, z1], [x0, y1, z0]]),
                        (eye[0] > x1, [[x1, y0, z0], [x1, y0, z1], [x1, y1, z1], [x1, y1, z0]]),
                        (eye[2] < z0, [[x0, y0, z0], [x1, y0, z0], [x1, y1, z0], [x0, y1, z0]]),
                        (eye[2] > z1, [[x0, y0, z1], [x1, y0, z1], [x1, y1, z1], [x0, y1, z1]]),
                    ];
                    for (seen, corners) in faces {
                        if seen {
                            let face = screen(corners);
                            if face.len() > 2 {
                                out.push((face, away <= middle - 0.55));
                            }
                        }
                    }
                }
            }
        }
        out
    }

    /// Where a point beside the player (right, forward, up from the spot) is on the node, if it is in front of the camera.
    pub fn project(&self, ui: &Ui, right: f32, forward: f32, up: f32) -> Option<(f64, f64)> {
        let s = self.state.borrow();
        let mesh = s.mesh.as_ref()?;
        let (eye, to, fov, aspect) = s.used?;
        let p = place_at(mesh, right, forward, up);
        let m = gl::view_projection(eye, to, fov, aspect);
        let c = [0, 1, 2, 3].map(|r| m[r] * p[0] + m[4 + r] * p[1] + m[8 + r] * p[2] + m[12 + r]);
        (c[3] > 0.1).then(|| (((c[0] / c[3] + 1.0) / 2.0) as f64 * ui.width(s.node), ((c[1] / c[3] + 1.0) / 2.0) as f64 * ui.height(s.node)))
    }
}

/// How high the ground is at `x`, `z`, looking from a little above `near` downwards.
fn ground(mesh: &PlaceMesh, x: f32, z: f32, near: f32) -> Option<f32> {
    if !(0.0..96.0).contains(&x) || !(0.0..96.0).contains(&z) {
        return None;
    }
    let from = (near + 1.3).floor().clamp(0.0, 95.0) as i32;
    (((near - 3.0).floor().max(0.0) as i32)..=from).rev().find_map(|y| {
        let top = mesh.top[(y as usize * 96 + z as usize) * 96 + x as usize];
        (top > 0).then(|| y as f32 + top as f32 / 16.0)
    })
}

/// The place closest to (right, forward) where a figure stands firmly with room above and can be seen: right,
/// forward and height over the spot. None when there is no such place near.
fn stand(mesh: &PlaceMesh, right: f32, forward: f32, taken: &[(f32, f32)]) -> Option<(f32, f32, f32)> {
    let spot = mesh.spot;
    let eye = place_at(mesh, HOME.eye[0], HOME.eye[1], HOME.eye[2]);
    let mut best: Option<(f32, (f32, f32, f32))> = None;
    // seen from the camera: how far to the side, in blocks at the player's distance
    let aside = |r: f32, f: f32| (r - HOME.eye[0]).atan2(f - HOME.eye[1]) * -HOME.eye[1];
    for ring in 0..10 {
        let radius = ring as f32 * 0.28;
        for turn in 0..if ring == 0 { 1 } else { 10 } {
            let (sin, cos) = (turn as f32 * std::f32::consts::TAU / 10.0).sin_cos();
            let (r, f) = (right + radius * cos, forward + radius * sin);
            // a row further back may peek between the ones in front
            if taken.iter().any(|&(tr, tf)| (aside(r, f) - aside(tr, tf)).abs() < if (f - tf).abs() > 1.2 { 0.75 } else { 1.05 } || (r - tr).hypot(f - tf) < 1.1) {
                continue;
            }
            let p = place_at(mesh, r, f, 0.0);
            let Some(g) = ground(mesh, p[0], p[2], spot[1]) else { continue };
            let level = g - spot[1];
            // both feet on it, not half over an edge
            let firm = [(-0.2, -0.2), (0.2, -0.2), (-0.2, 0.2), (0.2, 0.2)].iter().all(|(dx, dz)| ground(mesh, p[0] + dx, p[2] + dz, spot[1]).is_some_and(|h| (h - g).abs() < 0.1));
            let room = [0.1, 0.9, 1.75].iter().all(|up| {
                let y = (g + up).floor().clamp(0.0, 95.0) as usize;
                let i = (y * 96 + p[2] as usize) * 96 + p[0] as usize;
                !mesh.full[i] && (mesh.top[i] == 0 || y as f32 + mesh.top[i] as f32 / 16.0 <= g + 0.05)
            });
            let seen = [0.35, 1.0, 1.65].iter().all(|up| free(mesh, eye, [p[0], g + up, p[2]]) > 0.9);
            if !firm || !room || !seen || !(-1.3..=1.1).contains(&level) {
                continue;
            }
            let score = -radius - level.abs() * 1.6;
            if best.is_none_or(|b| score > b.0) {
                best = Some((score, (r, f, level)));
            }
        }
        if best.is_some_and(|b| b.0 > -radius - 0.05) {
            break;
        }
    }
    best.map(|b| b.1)
}

/// Feet on the ground of this very place; the player stays where the game left them if nothing better is there.
fn place_of(mesh: &PlaceMesh, a: &Actor, taken: &[(f32, f32)]) -> Option<(f32, f32, f32)> {
    stand(mesh, a.right, a.forward, taken).or_else(|| (a.right == 0.0 && a.forward == 0.0).then_some((0.0, 0.0, 0.0)))
}

/// World position of a point given relative to the player's spot in the first view.
fn place_at(mesh: &PlaceMesh, right: f32, forward: f32, up: f32) -> [f32; 3] {
    let yaw = mesh.yaw.to_radians();
    let (f, r) = ([-yaw.sin(), yaw.cos()], [-yaw.cos(), -yaw.sin()]);
    [mesh.spot[0] + f[0] * forward + r[0] * right, mesh.spot[1] + up, mesh.spot[2] + f[1] * forward + r[1] * right]
}

/// How much of the way from `from` to `to` is free of full blocks (1 = all of it).
fn free(mesh: &PlaceMesh, from: [f32; 3], to: [f32; 3]) -> f32 {
    let d = [to[0] - from[0], to[1] - from[1], to[2] - from[2]];
    let length = (d[0] * d[0] + d[1] * d[1] + d[2] * d[2]).sqrt();
    let steps = (length * 8.0).ceil() as usize;
    for i in 1..=steps {
        let t = i as f32 / steps as f32;
        let p = [from[0] + d[0] * t, from[1] + d[1] * t, from[2] + d[2] * t];
        if p.iter().all(|v| *v >= 0.0 && *v < 96.0) && mesh.full[(p[1] as usize * 96 + p[2] as usize) * 96 + p[0] as usize] {
            return (t - 0.4 / length.max(0.5)).max(0.0);
        }
    }
    1.0
}

/// The frame at a quarter of its size, blurred as `blur(16px) saturate(1.15)`: one small picture for every frosted
/// panel, so a panel costs no more than drawing an image.
fn frost(ctx: &mut DirectContext, surfaces: &mut Vec<skia_safe::Surface>, frame: &skia_safe::Image, scale: f32) -> Option<skia_safe::Image> {
    use skia_safe::{image_filters, color_filters, ColorMatrix, FilterMode, MipmapMode, Paint, Rect, SamplingOptions, TileMode};
    let sizes = [2, 4, 4].map(|d| ((frame.width() / d).max(1), (frame.height() / d).max(1)));
    if surfaces.len() != 3 || surfaces.iter_mut().zip(sizes).any(|(s, z)| (s.width(), s.height()) != z) {
        surfaces.clear();
        for size in sizes {
            let info = skia_safe::ImageInfo::new(size, skia_safe::ColorType::RGBA8888, skia_safe::AlphaType::Premul, None);
            surfaces.push(gpu::surfaces::render_target(ctx, gpu::Budgeted::Yes, &info, 0, gpu::SurfaceOrigin::TopLeft, None, false, false)?);
        }
    }
    let linear = SamplingOptions::new(FilterMode::Linear, MipmapMode::None);
    let mut picture = frame.clone();
    for (i, surface) in surfaces.iter_mut().enumerate() {
        let (w, h) = (surface.width() as f32, surface.height() as f32);
        let mut paint = Paint::default();
        if i == 2 {
            let sigma = 4.0 * scale;
            let whole = Rect::from_wh(w, h);
            paint.set_image_filter(image_filters::blur((sigma, sigma), TileMode::Clamp, None, image_filters::CropRect::from(whole)));
            let mut saturate = ColorMatrix::default();
            saturate.set_saturation(1.15);
            paint.set_color_filter(color_filters::matrix(&saturate, None));
        }
        surface.canvas().draw_image_rect_with_sampling_options(&picture, None, Rect::from_wh(w, h), linear, &paint);
        picture = surface.image_snapshot();
    }
    Some(picture)
}

/// Draws the places that changed (the window's GL context current, before the window is painted).
pub fn render_pending(ui: &mut Ui, ctx: &mut DirectContext) {
    let views: Vec<Rc<RefCell<State>>> = VIEWS.with(|v| {
        v.borrow_mut().retain(|s| s.strong_count() > 0);
        v.borrow().iter().filter_map(Weak::upgrade).collect()
    });
    let mut touched = false;
    for state in views {
        let (canvas, node) = {
            let s = state.borrow();
            (s.canvas, s.node)
        };
        if !ui.exists(node) || !ui.exists(canvas) {
            continue;
        }
        let (w, h) = (ui.width(node), ui.height(node));
        let live = {
            let s = state.borrow();
            s.live.clone().filter(|_| s.shown && s.dirty)
        };
        let moving = live.map_or_else(Vec::new, |f| f(ui));
        let scale = ui.window_of(node).map(|win| ui.window_scale(win)).unwrap_or(1.0);
        let (pw, ph) = ((w * scale).round() as i32, (h * scale).round() as i32);
        let mut s = state.borrow_mut();
        if !s.shown || !s.dirty || pw < 2 || ph < 2 {
            continue;
        }
        let Some(mesh) = s.mesh.clone() else { continue };
        s.dirty = false;
        let dt = s.last.elapsed().as_secs_f32().min(0.05);
        s.last = Instant::now();
        let k = 1.0 - (-dt * 5.0).exp();
        s.shot = if s.shot.near(s.goal) { s.goal } else { s.shot.toward(s.goal, k) };
        s.orbit.0 += (s.orbit_goal.0 - s.orbit.0) * k * 1.4;
        s.orbit.1 += (s.orbit_goal.1 - s.orbit.1) * k * 1.4;

        // the camera: the shot, turned around the player, kept out of the blocks
        let shot = s.shot;
        let mut eye = place_at(&mesh, shot.eye[0], shot.eye[1], shot.eye[2]);
        let mut to = place_at(&mesh, shot.to[0], shot.to[1], shot.to[2]);
        let spot = mesh.spot;
        // a place change begins: everyone is carried over into the coming place's grid, where they are seen now
        if s.swapped {
            let s = &mut *s;
            if let Some((w, _)) = s.swap.as_ref() {
                let fit = gl::grid_fit(&w.from, &mesh);
                for t in &mut s.cast {
                    t.placed = t.placed.map(|(p, angle)| ([0, 1, 2].map(|r| fit[r] * p[0] + fit[4 + r] * p[1] + fit[8 + r] * p[2] + fit[12 + r]), angle - fit[2].atan2(fit[0])));
                    t.from = t.placed;
                }
            }
        }
        let (sin, cos) = (-s.orbit.0).sin_cos();
        for v in [&mut eye, &mut to] {
            let (x, z) = (v[0] - spot[0], v[2] - spot[2]);
            v[0] = spot[0] + x * cos + z * sin;
            v[2] = spot[2] - x * sin + z * cos;
        }
        eye[1] += s.orbit.1;
        // the whole figure must be seen (feet, body, head, both sides), not only its head
        let you = s.cast.iter().find(|t| t.gone.is_none()).and_then(|t| t.placed).map_or(spot, |p| p.0);
        let (dx, dz) = (eye[0] - you[0], eye[2] - you[2]);
        let across = dx.hypot(dz).max(0.01);
        let (sx, sz) = (-dz / across * 0.38, dx / across * 0.38);
        let body = [(0.0, 0.2, 0.0), (0.0, 1.0, 0.0), (0.0, 1.75, 0.0), (sx, 0.55, sz), (-sx, 0.55, -sz), (sx, 1.3, sz), (-sx, 1.3, -sz)]
            .map(|(x, y, z)| [you[0] + x, you[1] + y, you[2] + z]);
        let (mut best, mut lift) = (-1.0f32, 0.0);
        for l in [0.0, 0.5, 1.1, 1.9, 2.9] {
            let k = body.iter().map(|&p| free(&mesh, p, [eye[0], eye[1] + l, eye[2]])).fold(1.0, f32::min);
            if k >= 0.95 {
                (best, lift) = (k, l);
                break;
            }
            if k > best + 0.12 {
                (best, lift) = (k, l);
            }
        }
        let ease = (dt * 7.0).min(1.0);
        let want = best.max(0.3);
        // the first frame of a place starts where it belongs
        let swapped = std::mem::take(&mut s.swapped);
        if swapped || s.since.elapsed().as_millis() < 80 {
            s.pull = (want, lift);
        } else {
            s.pull.0 += (want - s.pull.0) * ease;
            s.pull.1 += (lift - s.pull.1) * ease;
        }
        eye[1] += s.pull.1;
        let mid = [spot[0], spot[1] + 1.0, spot[2]];
        for v in [&mut eye, &mut to] {
            for i in 0..3 {
                v[i] = mid[i] + (v[i] - mid[i]) * s.pull.0;
            }
        }
        // while a place change runs, the one camera glides from where the leaving place was seen to where the coming one is
        let mut fov = shot.fov;
        let mut glide = None;
        if let Some((w, began)) = s.swap.as_ref() {
            let t = if swapped { 0.0 } else { (began.elapsed().as_secs_f32() / SWAP).min(1.0) };
            let a = t * t * (3.0 - 2.0 * t);
            glide = Some(a);
            let fit = gl::grid_fit(&w.from, &mesh);
            let moved = |p: [f32; 3]| [0, 1, 2].map(|r| fit[r] * p[0] + fit[4 + r] * p[1] + fit[8 + r] * p[2] + fit[12 + r]);
            let (was_eye, was_to) = (moved(w.eye), moved(w.to));
            eye = [0, 1, 2].map(|i| was_eye[i] + (eye[i] - was_eye[i]) * a);
            to = [0, 1, 2].map(|i| was_to[i] + (to[i] - was_to[i]) * a);
            fov = w.fov + (fov - w.fov) * a;
        }
        // right before the launcher minimizes: straight in on the player's face
        let step = dt / ZOOM;
        s.zoom.0 += (s.zoom.1 - s.zoom.0).clamp(-step, step);
        if s.zoom.0 > 0.0 {
            let d = s.zoom.0 * s.zoom.0 * (3.0 - 2.0 * s.zoom.0);
            let face = [you[0], you[1] + 1.45, you[2]];
            for i in 0..3 {
                eye[i] += (face[i] - eye[i]) * 0.62 * d;
                to[i] += (face[i] - to[i]) * d;
            }
        }
        s.used = Some((eye, to, fov, pw as f32 / ph as f32));

        let time = s.since.elapsed().as_secs_f32() * BUILD_PACE;
        let yaw = mesh.yaw.to_radians();
        // who is here now: new ones arrive, missing ones leave
        let now = Instant::now();
        {
            let s = &mut *s;
            let here: Vec<&Actor> = s.actors.iter().chain(&moving).collect();
            for actor in &here {
                match s.cast.iter_mut().find(|t| t.actor.id == actor.id) {
                    Some(t) => {
                        if t.gone.take().is_some() {
                            t.born = None;
                        }
                        t.actor = (*actor).clone();
                    }
                    None => s.cast.push(Track { actor: (*actor).clone(), born: None, gone: None, placed: None, from: None }),
                }
            }
            for t in s.cast.iter_mut().filter(|t| t.gone.is_none()) {
                if !here.iter().any(|a| a.id == t.actor.id) {
                    t.gone = Some(now);
                }
            }
            s.cast.retain(|t| t.gone.is_none_or(|g| g.elapsed().as_secs_f32() < LEAVE));
        }
        let mut vertices = Vec::new();
        let mut draws = Vec::new();
        let mut taken = Vec::new();
        // the spots still held by someone on the way out: their successor comes once they are gone, not beside them
        let leaving: Vec<(f32, f32)> = s.cast.iter().filter(|t| t.gone.is_some()).map(|t| (t.actor.right, t.actor.forward)).collect();
        for (i, t) in s.cast.iter_mut().enumerate() {
            let a = &t.actor;
            // figures arrive once the ground under them stands
            if t.born.is_none() {
                if time < 0.9 + i as f32 * 0.15 || leaving.contains(&(a.right, a.forward)) {
                    continue;
                }
                t.born = Some(now);
            }
            let mut p = t.born.map_or(0.0, |b| (b.elapsed().as_secs_f32() / ARRIVE).min(1.0));
            if let Some(g) = t.gone {
                p = p.min(1.0 - g.elapsed().as_secs_f32() / LEAVE);
            }
            let Some((right, forward, level)) = place_of(&mesh, a, &taken) else {
                t.placed = None;
                continue;
            };
            taken.push((right, forward));
            let mut at = place_at(&mesh, right, forward, level);
            // facing back toward the first view's camera
            let mut angle = std::f32::consts::PI - yaw + a.turn;
            match (t.from, glide) {
                // position, height and facing move with the camera
                (Some((was, turned)), Some(g)) => {
                    use std::f32::consts::{PI, TAU};
                    at = [0, 1, 2].map(|i| was[i] + (at[i] - was[i]) * g);
                    angle = turned + ((angle - turned + PI).rem_euclid(TAU) - PI) * g;
                }
                _ => t.from = None,
            }
            t.placed = Some((at, angle));
            let (ts, tc) = angle.sin_cos();
            let base = vertices.len();
            // Negative delay marks a figure. Both passes reveal the same cells around its feet.
            let cell = if p < 1.0 {
                [(at[0] * 2.0).round() as i16, (at[1] * 2.0).round() as i16, (at[2] * 2.0).round() as i16, -1 - (p.max(0.0) * 1000.0) as i16]
            } else {
                [0; 4]
            };
            for (pos, uv, n) in &a.figure.triangles {
                let turned = [pos[0] * tc + pos[2] * ts, pos[1], -pos[0] * ts + pos[2] * tc];
                let normal = [n[0] * tc + n[2] * ts, n[1], -n[0] * ts + n[2] * tc];
                vertices.push(Vertex {
                    pos: [at[0] + turned[0], at[1] + turned[1], at[2] + turned[2]],
                    uv: *uv,
                    color: [255, 255, 255, 0],
                    normal: [(normal[0] * 127.0) as i8, (normal[1] * 127.0) as i8, (normal[2] * 127.0) as i8, 0],
                    cell,
                });
            }
            for (texture, first, count) in &a.figure.runs {
                draws.push(gl::ActorDraw { texture: texture.clone(), first: base + first, count: *count });
            }
        }

        // the change is over once the ring has passed the farthest block
        if s.swap.as_ref().is_some_and(|(_, began)| began.elapsed().as_secs_f32() > SWAP) {
            s.swap = None;
        }
        // its clock starts with the first frame it is drawn in: loading the new buffers must not eat its beginning
        if swapped {
            if let Some((_, began)) = s.swap.as_mut() {
                *began = Instant::now();
            }
        }
        let swap = s.swap.as_ref().map(|(w, began)| gl::Swap { time: began.elapsed().as_secs_f32(), ..w.clone() });
        let info = skia_safe::ImageInfo::new((pw, ph), skia_safe::ColorType::RGBA8888, skia_safe::AlphaType::Premul, None);
        if !s.surface.as_ref().is_some_and(|x| (x.width(), x.height()) == (pw, ph)) {
            s.surface = gpu::surfaces::render_target(ctx, gpu::Budgeted::Yes, &info, 0, gpu::SurfaceOrigin::TopLeft, None, false, false);
        }
        let Some(surface) = s.surface.as_mut() else { continue };
        let texture = gpu::surfaces::get_backend_texture(surface, skia_safe::surface::BackendHandleAccess::FlushRead).and_then(|t| gpu::backend_textures::get_gl_texture_info(&t));
        let Some(texture) = texture else { continue };
        ctx.flush_and_submit();
        touched = true;
        let began = crate::perf::enabled().then(Instant::now);
        let params = gl::FrameParams { swap, eye, to, fov, time, actors: &vertices, draws: &draws };
        let drawn = gl::draw(&mesh, &params, texture.id, pw, ph);
        if let Some(began) = began {
            crate::perf::mark(format!("place {}", began.elapsed().as_micros()));
        }
        match drawn {
            Ok(()) => {
                let Some(surface) = s.surface.as_mut() else { continue };
                // the texture changed behind Skia's back
                surface.notify_content_will_change(skia_safe::surface::ContentChangeMode::Retain);
                let image = surface.image_snapshot();
                // the last blurred picture is let go first, so its surface is drawn over instead of copied
                ui.frost_source = None;
                let frost = frost(ctx, &mut s.frost, &image, scale as f32);
                drop(s);
                ui.frost_source = frost.map(|f| (f, node));
                ui.set_canvas_image(canvas, Some(crate::image::Image::from_skia(image)));
            }
            Err(e) => {
                eprintln!("[ui] no 3D place from now on: {e}");
                gl::give_up();
            }
        }
    }
    if touched {
        ctx.reset(None);
    }
}
