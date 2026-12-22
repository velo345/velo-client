//! The art of each kind of cosmetic and the ready-made tiles of `ui/StoreTiles`, with `ui/PetSheetView` (a pet's
//! still picture and its turntable sheet).

use super::tiles::{self, deal_label, Rarity, State, TileSpec};
use crate::app::app;
use crate::screens::{cosmetic_ui, kit};
use crate::{res, widgets};
use std::cell::RefCell;
use std::collections::HashMap;
use std::rc::Rc;
use velo_core::data::pets::StorePet;
use velo_core::data::store_items::{self, StoreItem};
use velo_core::data::{auras, emotes, kill_fx, shields, wear, wings};
use velo_core::env::EnvRef;
use velo_ui::scene3d::{CullFace, Material, RenderParams, Scene3D, Texture, Transform};
use velo_ui::skin3d::model::y_rotate;
use velo_ui::skin3d::wear3d;
use velo_ui::image::Image;
use velo_ui::pet3d;
use velo_ui::prelude::*;
use velo_ui::render_gate;

thread_local! {
    static PREVIEWS: RefCell<HashMap<String, Image>> = RefCell::default();
}

/// `UiImages.forgetWings`: after the catalog downloaded new art.
pub fn forget_wings() {
    PREVIEWS.with(|p| p.borrow_mut().clear());
}

/// `UiImages.wingPreview`.
pub fn wing_preview(id: &str) -> Option<Image> {
    if let Some(i) = PREVIEWS.with(|p| p.borrow().get(id).cloned()) {
        return Some(i);
    }
    let image = Image::from_bytes(&wings::open_preview(&app().env, id))?;
    PREVIEWS.with(|p| p.borrow_mut().insert(id.to_string(), image.clone()));
    Some(image)
}

pub fn wing_image_view(ui: &mut Ui, id: &str, height: f64) -> NodeId {
    // decoded on the art thread the first time (a PNG each; thirty-eight of them on the UI thread were most of the Wings tab's build)
    let cached = PREVIEWS.with(|p| p.borrow().get(id).cloned());
    let picture = ui.image_view(cached.clone());
    if cached.is_none() {
        let (env, key, key2) = (app().env.clone(), id.to_string(), id.to_string());
        widgets::art_task(ui, move || Image::from_bytes(&wings::open_preview(&env, &key)), move |ui, image| {
            let Some(image) = image else { return };
            PREVIEWS.with(|p| p.borrow_mut().insert(key2, image.clone()));
            if ui.exists(picture) {
                ui.set_image(picture, Some(image));
            }
        });
    }
    ui.set_fit_height(picture, height);
    ui.set_preserve_ratio(picture, true);
    picture
}

/// A wide picture shrinks to its column: a stack would otherwise cut it off on the right (and the live pair, which
/// takes the holder's size, would sit off centre).
pub fn fit_to_column(ui: &mut Ui, holder: NodeId, picture: NodeId) {
    ui.set_min_width(holder, 0.0);
    ui.set_pref_width(holder, 0.0);
    ui.set_max_width(holder, MAX);
    ui.listen(holder, Prop::Width, move |ui, h| {
        let w = ui.width(h);
        if w > 16.0 {
            ui.set_fit_width(picture, w - 16.0);
        }
    });
}

/// While `hover` is under the mouse, the still `picture` in `holder` (a stack) makes way for the pair itself, beating its
/// wings in 3D; the still comes back when the mouse leaves. One live pair at a time, files read off the UI thread.
pub fn wings_on_hover(ui: &mut Ui, holder: NodeId, picture: NodeId, hover: NodeId, id: &str) {
    let live: Rc<std::cell::Cell<Option<NodeId>>> = Rc::default();
    let (l, wid) = (live.clone(), id.to_string());
    ui.on_mouse_entered(hover, move |ui, _| {
        if l.get().is_some() {
            return;
        }
        // only where the mouse stops (~160 ms): sweeping over a grid reads no models
        let dwell = ui.pause_transition(160.0);
        let (wid, l) = (wid.clone(), l.clone());
        ui.set_on_finished(dwell, move |ui| {
            ui.dispose_animation(dwell);
            if l.get().is_some() || !ui.exists(holder) || !ui.is_hover(hover) {
                return;
            }
            let (env, warm_id, id, l) = (app().env.clone(), wid.clone(), wid.clone(), l.clone());
            widgets::art_task(ui, move || velo_ui::wings3d::prewarm(&env, &warm_id), move |ui, ()| {
                if l.get().is_some() || !ui.exists(holder) || !ui.is_hover(hover) {
                    return;
                }
                let (w, h) = (ui.width(holder), ui.height(holder));
                if w < 8.0 || h < 8.0 {
                    return;
                }
                let Some((view, _)) = velo_ui::wings3d::wings_view(ui, &app().env, &id, velo_ui::wings3d::Motion::Fly) else { return };
                widgets::fixed(ui, view, w, h);
                ui.set_mouse_transparent(view, true);
                ui.set_opacity(picture, 0.0);
                ui.add(holder, view);
                l.set(Some(view));
            });
        });
        ui.play(dwell);
    });
    ui.on_mouse_exited(hover, move |ui, _| {
        if let Some(view) = live.take() {
            if let Some(parent) = ui.parent(view) {
                ui.remove(parent, view);
            }
            ui.dispose(view);
        }
        if ui.exists(picture) {
            ui.set_opacity(picture, 1.0);
        }
    });
}

/// A pair of wings' preview picture, floating gently.
pub fn wings_art(ui: &mut Ui, kind: &wings::WingType, height: f64) -> NodeId {
    let picture = wing_image_view(ui, &kind.id, height);
    let bob = ui.translate(2600.0, picture, (None, Some(3.0)), (None, Some(-4.0)));
    ui.set_auto_reverse(bob, true);
    ui.set_cycle_count(bob, INDEFINITE);
    let hash = kind.id.encode_utf16().fold(0i32, |h, c| h.wrapping_mul(31).wrapping_add(i32::from(c)));
    ui.set_delay(bob, f64::from(hash & 0x3FF));
    render_gate::gate(ui, bob);
    ui.listen(picture, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_some() {
            ui.play(bob);
        } else {
            ui.stop_animation(bob);
        }
    });
    picture
}

/// An animated cape as a 3D thumbnail (plays while `hover` is hovered).
pub fn cape_art(ui: &mut Ui, item: &StoreItem, hover: Option<NodeId>, size: f64) -> NodeId {
    let spin = kit::spinner(ui, 24.0);
    let holder = ui.stack(&[spin]);
    ui.set_min_size(holder, size, size);
    let hover = hover.unwrap_or(holder);
    let version = store_items::card_sha(&app().env, &item.id).unwrap_or_else(|| "null".into());
    let it = item.clone();
    let source: cosmetic_ui::FrameSource = Rc::new(move |ui, done| cosmetic_ui::item_frames_async(ui, &it, done));
    cosmetic_ui::card_picture(ui, holder, hover, &format!("store:{}", item.id), &version, size, size, size - 8.0, source, true, Some(cosmetic_ui::item_first_frame(item)));
    holder
}

/// An aura, drawn once around a dim player shape (`StoreTiles.auraArt`): yours with your settings, else the defaults.
pub fn aura_art(ui: &mut Ui, kind: &auras::AuraType, width: f64, height: f64) -> NodeId {
    let env = &app().env;
    let settings = if auras::owns(&kind.id) { auras::settings(env, &kind.id) } else { Default::default() };
    let Some(k) = velo_ui::effects::aura::kind(&kind.id) else { return still_view(ui, None, width, height) };
    let (w, h) = (width.floor(), height.floor());
    if let Some(picture) = velo_ui::aura_fx::snapshot_cached(k, settings, w, h) {
        return still_view(ui, Some(picture), width, height);
    }
    // drawn on the art thread (about a millisecond each, thirty on a page)
    let view = still_view(ui, None, width, height);
    let env = env.clone();
    widgets::art_task(ui, move || velo_ui::aura_fx::snapshot(&env, k, settings, w, h), move |ui, picture| {
        if let Some(picture) = picture.filter(|_| ui.exists(view)) {
            ui.set_image(view, Some(picture));
        }
    });
    view
}

/// A kill effect's still (`StoreTiles.killFxArt`).
pub fn kill_fx_art(ui: &mut Ui, kind: &kill_fx::KillFxType, width: f64, height: f64) -> NodeId {
    let env = &app().env;
    let settings = if kill_fx::owns(&kind.id) { kill_fx::settings(env, &kind.id) } else { Default::default() };
    let image = match velo_ui::effects::killfx::kind(&kind.id) {
        None => still_view(ui, None, width, height),
        Some(k) => {
            let (w, h) = (width.floor(), height.floor());
            match velo_ui::aura_fx::kill_fx_snapshot_cached(k, settings, w, h) {
                Some(picture) => still_view(ui, Some(picture), width, height),
                None => {
                    let view = still_view(ui, None, width, height);
                    let env = env.clone();
                    widgets::art_task(ui, move || velo_ui::aura_fx::kill_fx_snapshot(&env, k, settings, w, h), move |ui, picture| {
                        if let Some(picture) = picture.filter(|_| ui.exists(view)) {
                            ui.set_image(view, Some(picture));
                        }
                    });
                    view
                }
            }
        }
    };
    ui.set_mouse_transparent(image, true);
    image
}

/// The picture as an `ImageView` fitted to its size; an empty one of that size when it could not be drawn.
fn still_view(ui: &mut Ui, picture: Option<velo_ui::image::Image>, width: f64, height: f64) -> NodeId {
    match picture {
        Some(image) => {
            let view = ui.image_view(Some(image));
            ui.set_fit_width(view, width);
            ui.set_fit_height(view, height);
            view
        }
        None => blank(ui, width, height),
    }
}

/// An empty `ImageView` of the still's size, so fitting and layout behave as with the picture.
fn blank(ui: &mut Ui, width: f64, height: f64) -> NodeId {
    let (w, h) = (width.max(1.0) as usize, height.max(1.0) as usize);
    let view = ui.image_view(velo_ui::image::Image::from_argb(w, h, &vec![0u32; w * h]));
    ui.set_fit_width(view, width);
    ui.set_fit_height(view, height);
    view
}

/// Downloads a catalog file off the UI thread and shows it in `view`, decoded to at most `limit` px.
fn load_catalog_image(ui: &mut Ui, view: NodeId, sha: Option<String>, limit: f64) {
    let Some(sha) = sha else { return };
    let env = app().env.clone();
    widgets::background(
        ui,
        move || {
            let file = wings::file_or_preview(&env, Some(&sha))?;
            let image = Image::from_path(&file)?;
            Some(if limit > 0.0 && (image.width() > limit || image.height() > limit) { res::scaled(&image, limit, limit) } else { image })
        },
        move |ui, image| {
            if let Some(image) = image.filter(|_| ui.exists(view)) {
                ui.set_image(view, Some(image));
            }
        },
    );
}

/// A bodywear item: its Store picture, else a still of the 3D item; a glyph until either is there, so a tile is
/// never empty.
pub fn wear_art(ui: &mut Ui, kind: &wear::WearType, width: f64) -> NodeId {
    let image = ui.image_view(None);
    ui.set_fit_width(image, width);
    ui.set_preserve_ratio(image, true);
    ui.set_smooth(image, true);
    ui.set_mouse_transparent(image, true);
    let glyph = icons::icon(ui, if wear::headwear(&kind.slot) { "hat" } else { "shirt" }, width * 0.22, Rgba::web("#5A5A63"));
    let boxed = ui.stack(&[glyph, image]);
    ui.set_min_height(boxed, (width * 0.5).round());
    ui.set_mouse_transparent(boxed, true);
    let (env, kind) = (app().env.clone(), kind.clone());
    widgets::background(
        ui,
        move || wear_picture(&env, &kind),
        move |ui, picture| {
            if let Some(picture) = picture.filter(|_| ui.exists(image)) {
                ui.set_image(image, Some(picture));
                ui.set_shown(glyph, false);
            }
        },
    );
    boxed
}

fn wear_picture(env: &EnvRef, kind: &wear::WearType) -> Option<Image> {
    let preview = kind.files.get("preview").and_then(|sha| wings::file_or_preview(env, Some(sha))).and_then(|f| Image::from_path(&f));
    preview.or_else(|| wear_still(env, kind))
}

/// The item's own meshes, seen a little from the side (back pieces from behind).
fn wear_still(env: &EnvRef, kind: &wear::WearType) -> Option<Image> {
    const SIZE: usize = 256;
    let (w, h, argb) = wear3d::texture_argb(env, kind, 0)?;
    let mut scene = Scene3D::new();
    let material = scene.add_material(Material { diffuse_map: Some(Texture::from_argb(w, h, &argb)), ..Default::default() });
    let item = scene.group();
    let (mut lo, mut hi) = ([f64::MAX; 3], [f64::MIN; 3]);
    let sides = [("mesh", Some(kind.bone.as_str())), ("mesh_l", kind.mirror_bone.as_deref())];
    for (role, bone) in sides {
        let Some(bone) = bone else { continue };
        let Some(file) = wings::file_or_preview(env, kind.files.get(role).map(String::as_str)) else { continue };
        let Some(mesh) = std::fs::read(file).ok().and_then(|b| wear3d::parse_mesh(&b, bone, false)) else { continue };
        let Some((a, b)) = mesh.bounds() else { continue };
        for i in 0..3 {
            (lo[i], hi[i]) = (lo[i].min(a[i]), hi[i].max(b[i]));
        }
        let mesh = scene.add_mesh(mesh);
        let node = scene.mesh_view(mesh, material);
        scene.set_cull_face(node, CullFace::None);
        scene.add_child(item, node);
    }
    if lo[0] > hi[0] {
        return None;
    }
    scene.add_transform(item, Transform::Translate([0, 1, 2].map(|i| -(lo[i] + hi[i]) / 2.0)));
    let turned = scene.group();
    scene.add_child(turned, item);
    let back = matches!(kind.slot.as_str(), "back");
    scene.add_transform(turned, y_rotate(if back { 205.0 } else { 25.0 }));
    let radius = (0..3).map(|i| (hi[i] - lo[i]).powi(2)).sum::<f64>().sqrt() / 2.0;
    let camera = scene.camera(30.0, 0.1, 1000.0);
    scene.set_translate_z(camera, -radius.max(1.0) * 3.9);
    let light = scene.ambient_light(Rgba::rgb(255, 255, 255));
    let root = scene.group();
    scene.add_children(root, &[turned, camera, light]);
    let params = RenderParams { width: SIZE as f64, height: SIZE as f64, scale: 1.0, camera, fill: Rgba::TRANSPARENT, antialiasing: true };
    let frame = scene.render(root, &params);
    Image::from_argb(frame.w, frame.h, &frame.argb)
}

/// A little figure doing the emote on a loop.
pub fn emote_art(ui: &mut Ui, kind: &emotes::EmoteType, width: f64, height: f64) -> NodeId {
    velo_ui::emote_figure::create(ui, &app().env, kind, width, height)
}

/// [`emote_art`] for a grid: still until the mouse is over it.
pub fn emote_art_still(ui: &mut Ui, kind: &emotes::EmoteType, width: f64, height: f64) -> NodeId {
    velo_ui::emote_figure::create_still(ui, &app().env, kind, width, height)
}

// ---- PetSheetView ----

const COLUMNS: usize = 8;
const ROWS: usize = 6;
const FRAMES: u128 = (COLUMNS * ROWS) as u128;
const MAX_SHEETS: usize = 4;

/// A pet preview: `play` starts / stops the turntable (the still shows while it's stopped or the sheet loads).
#[derive(Clone)]
pub struct PetSheet {
    pub view: NodeId,
    state: Rc<RefCell<SheetState>>,
    sheet_sha: Option<String>,
    key: String,
    frame_size: f64,
}

#[derive(Default)]
struct SheetState {
    /// The 352 px turntable (`sheet_hd`) a big view plays instead of the 176 px one.
    hd_sha: Option<String>,
    still: Option<Image>,
    playing: bool,
    timer: Option<TimerId>,
    /// Frames added to the running turn by dragging; `held` pins one while the button is down.
    offset: u128,
    held: Option<u128>,
    /// Pointer x and frame where the drag began.
    grab: (f64, u128),
    /// Size of one frame of the sheet on screen (0 while the still is shown).
    frame: (f64, f64),
}

fn clock_frame() -> u128 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis()) * 16 / 1000
}

fn show_frame(ui: &mut Ui, view: NodeId, frame: u128, w: f64, h: f64) {
    let frame = (frame % FRAMES) as usize;
    ui.set_viewport(view, Some(Bounds { x: (frame % COLUMNS) as f64 * w, y: (frame / COLUMNS) as f64 * h, w, h }));
}

thread_local! {
    static SHEETS: RefCell<Vec<(String, Image)>> = const { RefCell::new(Vec::new()) };
}

/// A hit counts as use (Java's `SHEETS` is an access-ordered `LinkedHashMap`: the least recently used sheet goes first).
fn sheet_cached(key: &str) -> Option<Image> {
    SHEETS.with(|s| {
        let mut s = s.borrow_mut();
        let at = s.iter().position(|(k, _)| k == key)?;
        let used = s.remove(at);
        let image = used.1.clone();
        s.push(used);
        Some(image)
    })
}

fn remember_sheet(key: String, image: Image) {
    SHEETS.with(|s| {
        let mut s = s.borrow_mut();
        s.retain(|(k, _)| *k != key);
        s.push((key, image));
        if s.len() > MAX_SHEETS {
            s.remove(0);
        }
    });
}

impl PetSheet {
    pub fn new(ui: &mut Ui, pet: &StorePet, size: f64, always_play: bool) -> PetSheet {
        PetSheet::of(ui, pet.pet.id, pet.preview_sha.clone(), pet.sheet_sha.clone(), size, always_play)
    }

    /// Any item with the same art: a still (`preview`) and an 8 x 6 turntable (`sheet`); `id` keys the sheet cache.
    pub fn of(ui: &mut Ui, id: &str, preview_sha: Option<String>, sheet_sha: Option<String>, size: f64, always_play: bool) -> PetSheet {
        let view = ui.image_view(None);
        ui.set_fit_width(view, size);
        ui.set_fit_height(view, size);
        ui.set_preserve_ratio(view, true);
        ui.set_smooth(view, true);
        ui.set_mouse_transparent(view, true);
        // tiles decode the sheet only as large as they draw it; big views get every pixel there is (the HD sheet's
        // 352 px frames, see with_hd - they used to stretch 176 px frames over 400 px)
        let frame_size = if size >= 300.0 { 352.0 } else if size >= 150.0 { 176.0 } else { (size * 1.5).ceil().min(176.0) };
        let sheet = PetSheet {
            view,
            state: Rc::default(),
            sheet_sha: sheet_sha.clone(),
            key: format!("{id}@{}", frame_size as i64),
            frame_size,
        };
        if let Some(sha) = preview_sha {
            let env = app().env.clone();
            let state = sheet.state.clone();
            widgets::background(
                ui,
                move || {
                    let image = Image::from_path(&wings::file_or_preview(&env, Some(&sha))?)?;
                    Some(res::scaled(&image, size * 2.0, size * 2.0))
                },
                move |ui, image| {
                    let Some(image) = image.filter(|_| ui.exists(view)) else { return };
                    let mut s = state.borrow_mut();
                    s.still = Some(image.clone());
                    if !s.playing {
                        ui.set_image(view, Some(image));
                        ui.set_viewport(view, None);
                    }
                },
            );
        }
        if let Some(sha) = sheet_sha {
            // on disk for the hover later
            let env = app().env.clone();
            std::thread::spawn(move || {
                wings::file_or_preview(&env, Some(&sha));
            });
        }
        if always_play {
            let s = sheet.clone();
            ui.listen(view, Prop::Scene, move |ui, n| {
                let on = ui.window_of(n).is_some();
                s.play(ui, on);
            });
        }
        sheet
    }

    /// The item's HD turntable, used by the big views (ignored by tiles, which never draw that many pixels).
    pub fn with_hd(self, sha: Option<String>) -> PetSheet {
        if self.frame_size > 176.0 {
            if let Some(sha) = sha.clone() {
                let env = app().env.clone();
                std::thread::spawn(move || {
                    wings::file_or_preview(&env, Some(&sha));
                });
            }
            self.state.borrow_mut().hd_sha = sha;
        }
        self
    }

    /// Big views: dragging `area` turns the item by hand; it goes on turning from there.
    pub fn turnable(&self, ui: &mut Ui, area: NodeId) {
        ui.set_cursor(area, Cursor::Hand);
        let state = self.state.clone();
        ui.on_mouse_pressed(area, move |_, e| {
            let mut s = state.borrow_mut();
            let at = (clock_frame() + s.offset) % FRAMES;
            s.grab = (e.scene_x, at);
            s.held = Some(at);
        });
        let (state, view) = (self.state.clone(), self.view);
        ui.on_mouse_dragged(area, move |ui, e| {
            let (frame, (w, h)) = {
                let mut s = state.borrow_mut();
                let turned = ((e.scene_x - s.grab.0) / 8.0).round() as i128;
                let frame = (s.grab.1 as i128 + turned).rem_euclid(FRAMES as i128) as u128;
                s.held = Some(frame);
                (frame, s.frame)
            };
            if w > 0.0 {
                show_frame(ui, view, frame, w, h);
            }
        });
        let state = self.state.clone();
        ui.on_mouse_released(area, move |_, _| {
            let mut s = state.borrow_mut();
            if let Some(held) = s.held.take() {
                s.offset = (held + FRAMES - clock_frame() % FRAMES) % FRAMES;
            }
        });
    }

    pub fn play(&self, ui: &mut Ui, on: bool) {
        {
            let mut s = self.state.borrow_mut();
            if on == s.playing {
                return;
            }
            s.playing = on;
        }
        if !on {
            let (still, timer) = {
                let s = self.state.borrow();
                (s.still.clone(), s.timer)
            };
            if let Some(t) = timer {
                ui.stop_timer(t);
            }
            ui.set_image(self.view, still);
            ui.set_viewport(self.view, None);
            return;
        }
        if let Some(sheet) = sheet_cached(&self.key) {
            return self.start(ui, sheet);
        }
        let hd = self.state.borrow().hd_sha.clone();
        let Some(sha) = hd.or_else(|| self.sheet_sha.clone()) else { return };
        let env = app().env.clone();
        let (frame, this) = (self.frame_size, self.clone());
        widgets::background(
            ui,
            move || {
                let image = Image::from_path(&wings::file_or_preview(&env, Some(&sha))?)?;
                Some(res::scaled(&image, frame * COLUMNS as f64, frame * ROWS as f64))
            },
            move |ui, image| {
                let Some(image) = image else { return };
                remember_sheet(this.key.clone(), image.clone());
                if this.state.borrow().playing && ui.exists(this.view) {
                    this.start(ui, image);
                }
            },
        );
    }

    fn start(&self, ui: &mut Ui, sheet: Image) {
        let (w, h) = (sheet.width() / COLUMNS as f64, sheet.height() / ROWS as f64);
        ui.set_image(self.view, Some(sheet));
        let view = self.view;
        self.state.borrow_mut().frame = (w, h);
        let state = self.state.clone();
        let step = move |ui: &mut Ui| {
            let frame = {
                let s = state.borrow();
                s.held.unwrap_or_else(|| clock_frame() + s.offset)
            };
            show_frame(ui, view, frame, w, h);
        };
        step(ui);
        if let Some(old) = self.state.borrow_mut().timer.take() {
            ui.dispose_timer(old);
        }
        let last = std::cell::Cell::new(0u64);
        let timer = ui.animation_timer(move |ui, now| {
            if now.saturating_sub(last.get()) >= 62_500_000 {
                last.set(now);
                if ui.window_of(view).is_some() {
                    step(ui);
                }
            }
        });
        ui.start_timer(timer);
        self.state.borrow_mut().timer = Some(timer);
    }
}

// ---- pets in 3D ----

thread_local! {
    static WEARER: RefCell<Option<pet3d::Wearer>> = const { RefCell::new(None) };
    static ASKED: std::cell::Cell<Option<std::time::Instant>> = const { std::cell::Cell::new(None) };
}

/// Your skin, for Mini-Me: None until it is here (then ask again).
pub fn wearer(ui: &mut Ui) -> Option<pet3d::Wearer> {
    if let Some(path) = velo_system::flags::get("velo.tourSkin").filter(|_| app().session().is_none()) {
        let slim = velo_system::flags::get("velo.tourSlim").is_some_and(|v| v == "true");
        return Some(pet3d::Wearer { skin_png: std::fs::read(path).ok()?, slim });
    }
    if ASKED.get().is_none_or(|t| t.elapsed().as_secs() > 30) {
        ASKED.set(Some(std::time::Instant::now()));
        cosmetic_ui::skin(ui, app().session(), |_, skin| {
            WEARER.set(skin.map(|s| pet3d::Wearer { skin_png: s.png_bytes, slim: s.slim }));
        });
    }
    WEARER.with(|w| w.borrow().clone())
}

/// The pet in 3D (drag to turn) where its model is here or yours to download; `fallback` until then and otherwise.
pub fn pet_preview(ui: &mut Ui, id: &str, size: f64, fallback: NodeId) -> NodeId {
    let boxed = ui.stack(&[fallback]);
    widgets::fixed(ui, boxed, size, size);
    let wearer = (id == "mini").then(|| wearer(ui)).flatten();
    if id == "mini" && wearer.is_none() {
        return boxed;
    }
    let (env, id, fetch) = (app().env.clone(), id.to_string(), velo_core::data::pets::owns(id));
    widgets::background(
        ui,
        move || pet3d::load(&env, &id, wearer.as_ref(), fetch),
        move |ui, pet| {
            let Some(pet) = pet.filter(|_| ui.exists(boxed)) else { return };
            let viewer = pet3d::viewer(ui, pet);
            ui.rebuild(boxed, &[viewer]);
        },
    );
    boxed
}

// ---- ready-made tiles ----

fn state_of(equipped: bool, owned: bool, in_store: bool) -> State {
    if equipped {
        State::Equipped
    } else if owned {
        State::Owned
    } else if in_store {
        State::ForSale
    } else {
        State::Locked
    }
}

fn prices(item_id: &str, fallback: i32) -> (i64, Option<i64>) {
    let store = &app().net.store;
    (i64::from(store.price(item_id, fallback)), store.full_price(item_id).map(i64::from))
}

struct Spec<'a> {
    accent: &'a str,
    kind: &'a str,
    name: &'a str,
    state: State,
    item_id: &'a str,
    fallback_price: i32,
}

fn make(ui: &mut Ui, art: NodeId, spec: Spec<'_>, on_click: impl Fn(&mut Ui) + 'static) -> NodeId {
    let (price, full) = prices(spec.item_id, spec.fallback_price);
    tiles::tile(
        ui,
        art,
        TileSpec {
            accent: spec.accent,
            rarity: Rarity::of(spec.item_id, price),
            kind: spec.kind,
            name: spec.name,
            state: spec.state,
            price,
            full_price: full,
            deal_label: deal_label(price, full),
        },
        on_click,
    )
}

pub fn wings_tile(ui: &mut Ui, kind: &wings::WingType, on_click: impl Fn(&mut Ui) + 'static) -> NodeId {
    let id = kind.item_id();
    let owned = store_items::owns(&id);
    let equipped = wings::equipped(&app().env).as_deref() == Some(kind.id.as_str());
    let art = wings_art(ui, kind, 170.0);
    let holder = ui.stack(&[art]);
    fit_to_column(ui, holder, art);
    let state = state_of(equipped, owned, kind.in_store);
    let tile = make(ui, holder, Spec { accent: &kind.accent, kind: "Wings", name: &kind.name, state, item_id: &id, fallback_price: kind.price }, on_click);
    wings_on_hover(ui, holder, art, tile, &kind.id);
    tile
}

pub fn cape_tile(ui: &mut Ui, item: &StoreItem, on_click: impl Fn(&mut Ui) + 'static) -> NodeId {
    let owned = store_items::owns(&item.id);
    // the art animates while the tile is hovered: the hover target is wired once the tile exists
    let holder = ui.stack(&[]);
    ui.set_min_size(holder, 170.0, 170.0);
    let state = if owned { State::Owned } else if item.in_store { State::ForSale } else { State::Locked };
    let tile = make(
        ui,
        holder,
        Spec { accent: "#5aa9ff", kind: "Animated cloak", name: &item.name, state, item_id: &item.id, fallback_price: item.price_coins },
        on_click,
    );
    let art = cape_art(ui, item, Some(tile), 170.0);
    ui.add(holder, art);
    tile
}

pub fn aura_tile(ui: &mut Ui, kind: &auras::AuraType, on_click: impl Fn(&mut Ui) + 'static) -> NodeId {
    let id = kind.item_id();
    let equipped = auras::equipped(&app().env).as_deref() == Some(kind.id.as_str());
    let state = state_of(equipped, auras::owns(&kind.id), kind.in_store);
    let art = aura_art(ui, kind, 220.0, 170.0);
    make(ui, art, Spec { accent: &kind.accent, kind: "Aura", name: &kind.name, state, item_id: &id, fallback_price: kind.price }, on_click)
}

pub fn kill_fx_tile(ui: &mut Ui, kind: &kill_fx::KillFxType, on_click: impl Fn(&mut Ui) + 'static) -> NodeId {
    let id = kind.item_id();
    let equipped = kill_fx::equipped(&app().env).as_deref() == Some(kind.id.as_str());
    let state = state_of(equipped, kill_fx::owns(&kind.id), kind.in_store);
    let art = kill_fx_art(ui, kind, 220.0, 170.0);
    make(ui, art, Spec { accent: &kind.accent, kind: "Kill effect", name: &kind.name, state, item_id: &id, fallback_price: kind.price }, on_click)
}

pub fn wear_tile(ui: &mut Ui, kind: &wear::WearType, on_click: impl Fn(&mut Ui) + 'static) -> NodeId {
    let id = kind.item_id();
    let wearing = wear::equipped(&app().env, &kind.slot).as_deref() == Some(kind.id.as_str());
    let state = state_of(wearing, wear::owns(&kind.id), kind.in_store);
    let art = wear_art(ui, kind, 210.0);
    make(ui, art, Spec { accent: &kind.accent, kind: kind.category(), name: &kind.name, state, item_id: &id, fallback_price: kind.price }, on_click)
}

/// A pet: its still picture, and its turntable while the tile is hovered.
pub fn pet_tile(ui: &mut Ui, pet: &StorePet, on_click: impl Fn(&mut Ui) + 'static) -> NodeId {
    let owned = velo_core::data::pets::owns(pet.pet.id);
    let out = velo_core::data::pets::equipped(&app().env).as_deref() == Some(pet.pet.id);
    let state = state_of(out, owned, pet.in_store);
    let art = PetSheet::new(ui, pet, 170.0, false);
    let tile = make(
        ui,
        art.view,
        Spec { accent: pet.pet.accent, kind: "Pet", name: pet.pet.name, state, item_id: &pet.item_id, fallback_price: pet.price },
        on_click,
    );
    ui.listen(tile, Prop::Hover, move |ui, t| {
        let on = ui.is_hover(t);
        art.play(ui, on);
    });
    tile
}

/// A shield: its still picture, and its turntable while the tile is hovered.
pub fn shield_tile(ui: &mut Ui, kind: &shields::ShieldType, on_click: impl Fn(&mut Ui) + 'static) -> NodeId {
    let id = kind.item_id();
    let held = shields::equipped(&app().env).as_deref() == Some(kind.id.as_str());
    let state = state_of(held, shields::owns(&kind.id), kind.in_store);
    let art = PetSheet::of(ui, &id, kind.file("preview"), kind.file("sheet"), 170.0, false);
    let tile = make(ui, art.view, Spec { accent: &kind.accent, kind: "Shield", name: &kind.name, state, item_id: &id, fallback_price: kind.price }, on_click);
    ui.listen(tile, Prop::Hover, move |ui, t| {
        let on = ui.is_hover(t);
        art.play(ui, on);
    });
    tile
}

/// A shield's still picture (lists, calendar doors).
pub fn shield_art(ui: &mut Ui, kind: &shields::ShieldType, width: f64) -> NodeId {
    let image = ui.image_view(None);
    ui.set_fit_width(image, width);
    ui.set_preserve_ratio(image, true);
    ui.set_smooth(image, true);
    ui.set_mouse_transparent(image, true);
    load_catalog_image(ui, image, kind.file("preview"), 0.0);
    image
}

/// The shield in 3D (turning, both sides, its glow running; drag to turn): the still picture until its textures are
/// in, and the turntable sheet instead when the item has no model.
pub fn shield_viewer(ui: &mut Ui, kind: &shields::ShieldType, width: f64, height: f64) -> NodeId {
    let size = width.min(height) - 20.0;
    let boxed = ui.stack(&[]);
    widgets::fixed(ui, boxed, width, height);
    let Some(model) = kind.model.clone().filter(|_| kind.files.contains_key("texture")) else {
        let sheet = PetSheet::of(ui, &kind.item_id(), kind.file("preview"), kind.file("sheet"), size, true);
        ui.add(boxed, sheet.view);
        return boxed;
    };
    let still = shield_art(ui, kind, size);
    ui.add(boxed, still);
    let env = app().env.clone();
    let (texture, glow) = (kind.file("texture"), kind.file("glow"));
    widgets::background(
        ui,
        move || {
            // a shield you don't own comes as the server's small watermarked picture: enough for the Store's preview
            let texture = wings::file_or_preview(&env, texture.as_deref())?;
            let glow = glow.and_then(|sha| wings::file_or_preview(&env, Some(&sha)));
            velo_ui::shield3d::load(&model, &texture, glow.as_deref())
        },
        move |ui, art| {
            let Some(art) = art.filter(|_| ui.exists(boxed)) else { return };
            let viewer = velo_ui::shield3d::create(ui, art, true);
            ui.rebuild(boxed, &[viewer]);
        },
    );
    boxed
}

pub fn emote_tile(ui: &mut Ui, kind: &emotes::EmoteType, on_click: impl Fn(&mut Ui) + 'static) -> NodeId {
    let id = kind.item_id();
    let owned = emotes::owns(&kind.id);
    let on_wheel = owned && emotes::slot_of(&app().env, &kind.id).is_some();
    let state = state_of(on_wheel, owned, kind.in_store);
    let art = emote_art(ui, kind, 200.0, 170.0);
    make(ui, art, Spec { accent: &kind.accent, kind: "Emote", name: &kind.name, state, item_id: &id, fallback_price: kind.price }, on_click)
}
