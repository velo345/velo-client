//! `ui/CosmeticUi` (the parts not in `kit`): decoded cape frames, cached 3D cloak thumbnails (memory and disk), the
//! cape card, and the signed-in player's skin fetched once per account. Plus `DressedPlayer.build` / `create`.

use crate::app::app;
use crate::screens::{kit, skeleton_more};
use crate::widgets;
use std::cell::{Cell, RefCell};
use std::collections::HashMap;
use std::rc::Rc;
use std::sync::Arc;
use velo_core::data::cape_library::{self, CapeEntry};
use velo_core::data::gif_frames::{self, Frame};
use velo_core::data::store_items::{self, StoreItem};
use velo_core::data::{auras, wings};
use velo_net::auth::session::MinecraftSession;
use velo_net::auth::skin::SkinData;
use velo_ui::image::Image;
use velo_ui::prelude::*;
use velo_ui::{render_gate, skin3d};

/// Cards: cape pixels at 8 texels.
const CARD_SCALE: u32 = 8;
/// The big 3D viewers.
const HD_SCALE: u32 = 16;

pub type Frames = Arc<Vec<Frame>>;
type Waiting = Vec<Box<dyn FnOnce(&mut Ui, Frames)>>;

#[derive(Default)]
struct Cache {
    frames: HashMap<String, Frames>,
    hd_frames: HashMap<String, Frames>,
    thumbnails: HashMap<String, Image>,
    frame_thumbnails: HashMap<String, Vec<Option<Image>>>,
    waiting: HashMap<String, Waiting>,
    skin: Option<(String, SkinData)>,
}

thread_local! {
    static CACHE: RefCell<Cache> = RefCell::new(Cache::default());
}

fn with<R>(f: impl FnOnce(&mut Cache) -> R) -> R {
    CACHE.with(|c| f(&mut c.borrow_mut()))
}

/// `LauncherCaches.lru`: a crude cap.
fn capped<V>(map: &mut HashMap<String, V>, max: usize, key: String, value: V) {
    if map.len() >= max && !map.contains_key(&key) {
        map.clear();
    }
    map.insert(key, value);
}

fn decode_library(cape: &CapeEntry, scale: u32) -> Vec<Frame> {
    let env = app_env();
    // cards: the server's small card art when there is one
    if scale == CARD_SCALE && cape.animated {
        if let Some(card) = env.as_ref().and_then(|e| store_items::card_sha(e, &cape.id)) {
            if let Some(e) = env.as_ref() {
                let bytes = velo_core::data::wings::open_file(e, Some(&card));
                if let Ok(decoded) = gif_frames::decode_cape(&bytes, scale) {
                    if !decoded.frames.is_empty() {
                        return decoded.frames;
                    }
                }
            }
        }
    }
    if cape.animated {
        return cape_library::gif_bytes(cape).ok().and_then(|b| gif_frames::decode_cape(&b, scale).ok()).map(|d| d.frames).unwrap_or_default();
    }
    cape_library::texture_bytes(cape)
        .ok()
        .and_then(|b| image::load_from_memory(&b).ok())
        .map(|i| vec![Frame { image: i.to_rgba8(), delay_millis: 100 }])
        .unwrap_or_default()
}

fn decode_item(item: &StoreItem, scale: u32) -> Vec<Frame> {
    let Some(env) = app_env() else { return Vec::new() };
    let bytes = if scale == CARD_SCALE { store_items::open_card(&env, item) } else { store_items::open_gif(&env, item) };
    bytes.ok().and_then(|b| gif_frames::decode_cape(&b, scale).ok()).map(|d| d.frames).unwrap_or_default()
}

/// A Store card's first frame only (decoded on the calling thread): its still picture.
pub fn item_first_frame(item: &StoreItem) -> FirstFrame {
    remember_env();
    let item = item.clone();
    Box::new(move || {
        let env = app_env()?;
        let bytes = store_items::open_card(&env, &item).ok()?;
        gif_frames::decode_cape_first(&bytes, CARD_SCALE).ok()?.frames.into_iter().next()
    })
}

pub type FirstFrame = Box<dyn FnOnce() -> Option<Frame> + Send>;

/// The environment for decode threads (set by the first UI-thread call).
static ENV: std::sync::OnceLock<velo_core::env::EnvRef> = std::sync::OnceLock::new();

fn app_env() -> Option<velo_core::env::EnvRef> {
    ENV.get().cloned()
}

fn remember_env() {
    ENV.get_or_init(|| app().env.clone());
}

/// Drops everything decoded for a library cloak (its art was just replaced).
pub fn forget_library_cape(id: &str) {
    let key = format!("lib:{id}");
    with(|c| {
        c.frames.remove(&key);
        c.hd_frames.remove(&key);
        c.thumbnails.retain(|k, _| !k.starts_with(&format!("{key}@")));
        c.frame_thumbnails.retain(|k, _| !k.starts_with(&format!("{key}@")));
    });
}

/// The frames if they're already decoded.
pub fn cached_frames(key: &str) -> Option<Frames> {
    with(|c| c.frames.get(key).cloned())
}

fn load(ui: &mut Ui, hd: bool, key: String, decode: impl FnOnce() -> Vec<Frame> + Send + 'static, done: impl FnOnce(&mut Ui, Frames) + 'static) {
    remember_env();
    if let Some(cached) = with(|c| if hd { c.hd_frames.get(&key) } else { c.frames.get(&key) }.cloned()) {
        return done(ui, cached);
    }
    let wait_key = format!("{}{key}", if hd { "hd:" } else { "" });
    let first = with(|c| {
        let list = c.waiting.entry(wait_key.clone()).or_default();
        list.push(Box::new(done));
        list.len() == 1
    });
    if !first {
        return;
    }
    widgets::background(ui, decode, move |ui, frames| {
        let frames = Arc::new(frames);
        // a failed decode isn't cached: it may work next time
        if !frames.is_empty() {
            let (max, key, frames) = (if hd { 2 } else { 4 }, key.clone(), frames.clone());
            with(|c| capped(if hd { &mut c.hd_frames } else { &mut c.frames }, max, key, frames));
        }
        let waiting = with(|c| c.waiting.remove(&wait_key)).unwrap_or_default();
        for done in waiting {
            done(ui, frames.clone());
        }
    });
}

pub fn frames_async(ui: &mut Ui, cape: &CapeEntry, done: impl FnOnce(&mut Ui, Frames) + 'static) {
    let c = cape.clone();
    load(ui, false, format!("lib:{}", cape.id), move || decode_library(&c, CARD_SCALE), done);
}

pub fn item_frames_async(ui: &mut Ui, item: &StoreItem, done: impl FnOnce(&mut Ui, Frames) + 'static) {
    let i = item.clone();
    load(ui, false, format!("store:{}", item.id), move || decode_item(&i, CARD_SCALE), done);
}

pub fn viewer_frames_async(ui: &mut Ui, cape: &CapeEntry, done: impl FnOnce(&mut Ui, Frames) + 'static) {
    let c = cape.clone();
    load(ui, true, format!("lib:{}", cape.id), move || decode_library(&c, HD_SCALE), done);
}

pub fn item_viewer_frames_async(ui: &mut Ui, item: &StoreItem, done: impl FnOnce(&mut Ui, Frames) + 'static) {
    let i = item.clone();
    load(ui, true, format!("store:{}", item.id), move || decode_item(&i, HD_SCALE), done);
}

/// Blocking full-resolution decode (call off the UI thread).
pub fn viewer_frames_blocking(env: &velo_core::env::EnvRef, cape: &CapeEntry) -> Vec<Frame> {
    ENV.get_or_init(|| env.clone());
    decode_library(cape, HD_SCALE)
}

fn mem_key(key: &str, width: f64, height: f64) -> String {
    format!("{key}@{}x{}", width as i64, height as i64)
}

/// A 3D-rendered cape picture (cached per cape and size).
pub fn thumbnail(key: &str, frames: &[Frame], width: f64, height: f64) -> Option<Image> {
    let first = frames.first()?;
    let k = mem_key(key, width, height);
    if let Some(t) = with(|c| c.thumbnails.get(&k).cloned()) {
        return Some(t);
    }
    let image = skin3d::cape_thumbnail(first, width, height)?;
    with(|c| capped(&mut c.thumbnails, 120, k, image.clone()));
    Some(image)
}

// ---- Card pictures kept on disk ----

const DISK_THUMB_VERSION: u32 = 1;

fn java_hash(text: &str) -> u32 {
    text.encode_utf16().fold(0i32, |h, c| h.wrapping_mul(31).wrapping_add(i32::from(c))) as u32
}

fn disk_thumb(key: &str) -> std::path::PathBuf {
    let clean: String = key.chars().map(|c| if c.is_ascii_alphanumeric() || "_.-".contains(c) { c } else { '_' }).collect();
    let name = format!("{:x}-{clean}", java_hash(&format!("{key}#{DISK_THUMB_VERSION}")));
    app().env.root.join("cache").join("card-thumbs").join(format!("{name}.png"))
}

fn save_disk_thumb(key: &str, image: Image) {
    let file = disk_thumb(key);
    std::thread::spawn(move || {
        let save = || -> Option<()> {
            let png = image.encode_png()?;
            std::fs::create_dir_all(file.parent()?).ok()?;
            let tmp = file.with_extension("png.tmp");
            std::fs::write(&tmp, png).ok()?;
            std::fs::rename(&tmp, &file).ok()
        };
        // rendered again next time if it fails
        let _ = save();
    });
}

/// `CosmeticUi.version(cape)`: changes when the library file changes.
pub fn version(cape: &CapeEntry) -> String {
    std::fs::metadata(&cape.bundle_file)
        .ok()
        .and_then(|m| Some((m.len(), m.modified().ok()?.duration_since(std::time::UNIX_EPOCH).ok()?.as_millis())))
        .map_or_else(|| "0".into(), |(len, at)| format!("{len}-{at}"))
}

pub type FrameSource = Rc<dyn Fn(&mut Ui, Box<dyn FnOnce(&mut Ui, Frames)>)>;

fn card_view(ui: &mut Ui, image: Option<Image>, fit: f64) -> NodeId {
    let view = ui.image_view(image);
    ui.set_fit_height(view, fit);
    ui.set_preserve_ratio(view, true);
    view
}

/// `cardPicture`: from memory at once, else from the disk cache or decoded and rendered (then saved) - both on the art
/// thread, so a grid of cards costs the UI thread only the cells (46 Store cloaks used to render their 3D pictures in one
/// pulse). Animated capes decode their frames on the first hover only, and only the hovered card plays.
#[allow(clippy::too_many_arguments)]
pub fn card_picture(
    ui: &mut Ui,
    holder: NodeId,
    hover_target: NodeId,
    key: &str,
    version: &str,
    width: f64,
    height: f64,
    fit: f64,
    frames: FrameSource,
    animated: bool,
    first: Option<FirstFrame>,
) {
    let k = mem_key(key, width, height);
    let key = key.to_string();
    if let Some(ready) = with(|c| c.thumbnails.get(&k).cloned()) {
        show_card(ui, holder, hover_target, key, k, ready, width, height, fit, frames, animated);
        return;
    }
    let shimmer = skeleton_more::shimmer(ui, width.min(fit), fit, 10.0);
    ui.rebuild(holder, &[shimmer]);
    let disk_key = format!("{k}~{version}");
    let disk = disk_thumb(&disk_key);
    let from_disk = disk.is_file();
    let source = frames.clone();
    let show = move |ui: &mut Ui, image: Image| {
        with(|c| capped(&mut c.thumbnails, 120, k.clone(), image.clone()));
        if ui.exists(holder) {
            show_card(ui, holder, hover_target, key, k, image, width, height, fit, source, animated);
        }
    };
    if from_disk {
        let (disk_key, again) = (disk_key.clone(), frames);
        widgets::art_task(ui, move || Image::from_path(&disk), move |ui, image| match image {
            Some(image) => show(ui, image),
            // unreadable: render it again
            None => render_card(ui, holder, again, first, disk_key, width, height, Box::new(show)),
        });
        return;
    }
    render_card(ui, holder, frames, first, disk_key, width, height, Box::new(show));
}

/// The card's first frame decoded (background) and rendered in 3D (art thread), saved to the disk cache.
#[allow(clippy::too_many_arguments)]
fn render_card(ui: &mut Ui, holder: NodeId, frames: FrameSource, first: Option<FirstFrame>, disk_key: String, width: f64, height: f64, show: Box<dyn FnOnce(&mut Ui, Image)>) {
    let shown = move |ui: &mut Ui, thumb: Option<Image>| {
        let Some(thumb) = thumb else {
            if ui.exists(holder) {
                ui.rebuild(holder, &[]);
            }
            return;
        };
        save_disk_thumb(&disk_key, thumb.clone());
        show(ui, thumb);
    };
    if let Some(first) = first {
        // only the first frame, decoded and rendered on the art thread
        widgets::art_task(ui, move || first().and_then(|f| skin3d::cape_thumbnail(&f, width, height)), shown);
        return;
    }
    frames(
        ui,
        Box::new(move |ui, list| {
            if !ui.exists(holder) {
                return;
            }
            let Some(first) = list.first().cloned() else {
                ui.rebuild(holder, &[]);
                return;
            };
            drop(list);
            widgets::art_task(ui, move || skin3d::cape_thumbnail(&first, width, height), shown);
        }),
    );
}

/// The card's picture in `holder`; an animated cape gets its frames on the first hover and plays while hovered.
#[allow(clippy::too_many_arguments)]
fn show_card(ui: &mut Ui, holder: NodeId, hover_target: NodeId, key: String, k: String, ready: Image, width: f64, height: f64, fit: f64, frames: FrameSource, animated: bool) {
    let view = card_view(ui, Some(ready.clone()), fit);
    ui.rebuild(holder, &[view]);
    if !animated {
        return;
    }
    let asked = Cell::new(false);
    let start = move |ui: &mut Ui| {
        if asked.replace(true) {
            return;
        }
        let (key, k, ready) = (key.clone(), k.clone(), ready.clone());
        frames(
            ui,
            Box::new(move |ui, list| {
                if !list.is_empty() && ui.exists(view) {
                    with(|c| {
                        c.thumbnails.entry(k).or_insert(ready);
                    });
                    animate(ui, hover_target, view, &key, list, width, height, false);
                }
            }),
        );
    };
    let start = Rc::new(start);
    let s = start.clone();
    ui.add_event_handler(hover_target, EventType::MouseEntered, move |ui, _| s(ui));
    // the picture arrived under the mouse
    if ui.is_hover(hover_target) {
        start(ui);
    }
}

fn frame_thumbnail(key: &str, frames: &[Frame], index: usize, width: f64, height: f64) -> Option<Image> {
    if index == 0 {
        return thumbnail(key, frames, width, height);
    }
    let k = mem_key(key, width, height);
    let cached = with(|c| c.frame_thumbnails.get(&k).and_then(|v| v.get(index).cloned()).flatten());
    if cached.is_some() {
        return cached;
    }
    let image = skin3d::cape_thumbnail(frames.get(index)?, width, height)?;
    with(|c| {
        if c.frame_thumbnails.len() >= 4 && !c.frame_thumbnails.contains_key(&k) {
            c.frame_thumbnails.clear();
        }
        let list = c.frame_thumbnails.entry(k).or_insert_with(|| vec![None; frames.len()]);
        if let Some(slot) = list.get_mut(index) {
            *slot = Some(image.clone());
        }
    });
    Some(image)
}

fn frame_ready(key: &str, index: usize, width: f64, height: f64) -> bool {
    let k = mem_key(key, width, height);
    with(|c| {
        if index == 0 {
            c.thumbnails.contains_key(&k)
        } else {
            c.frame_thumbnails.get(&k).and_then(|v| v.get(index)).is_some_and(Option::is_some)
        }
    })
}

/// Plays an animated cape's frames in `view` while the mouse is over `hover_target` (or all the time when `always`),
/// back to the first frame afterwards. Static capes are left alone.
#[allow(clippy::too_many_arguments)]
pub fn animate(ui: &mut Ui, hover_target: NodeId, view: NodeId, key: &str, frames: Frames, width: f64, height: f64, always: bool) {
    if frames.len() < 2 {
        return;
    }
    let loop_millis: u64 = frames.iter().map(|f| f.delay_millis.max(20) as u64).sum();
    let start = Rc::new(Cell::new(0u64));
    let shown = Rc::new(Cell::new(0usize));
    let last_render = Cell::new(0u64);
    let key = key.to_string();
    let (f, s, sh, k) = (frames.clone(), start.clone(), shown.clone(), key.clone());
    let timer = ui.animation_timer(move |ui, now| {
        if always && !render_gate::visible(ui, view) {
            return;
        }
        if s.get() == 0 {
            s.set(now);
        }
        let mut into = (((now - s.get()) / 1_000_000) % loop_millis.max(1)) as i64;
        let mut index = 0;
        for (i, frame) in f.iter().enumerate() {
            into -= i64::from(frame.delay_millis.max(20));
            if into < 0 {
                index = i;
                break;
            }
        }
        if index != sh.get() {
            // a frame not rendered yet is a 3D snapshot on this thread: at most one per 40 ms
            if !frame_ready(&k, index, width, height) {
                if now - last_render.get() < 40_000_000 || render_gate::scrolling() {
                    return;
                }
                last_render.set(now);
            }
            sh.set(index);
            ui.set_image(view, frame_thumbnail(&k, &f, index, width, height));
        }
    });
    if always {
        let seen = Cell::new(false);
        ui.listen(view, Prop::Scene, move |ui, v| {
            if ui.window_of(v).is_some() {
                seen.set(true);
                ui.start_timer(timer);
            } else if seen.get() {
                ui.stop_timer(timer);
            }
        });
        if ui.window_of(view).is_some() {
            ui.start_timer(timer);
        }
        return;
    }
    ui.add_event_handler(hover_target, EventType::MouseEntered, move |ui, _| {
        start.set(0);
        ui.start_timer(timer);
    });
    ui.add_event_handler(hover_target, EventType::MouseExited, move |ui, _| {
        ui.stop_timer(timer);
        shown.set(0);
        if ui.exists(view) {
            ui.set_image(view, thumbnail(&key, &frames, width, height));
        }
    });
    if ui.is_hover(hover_target) {
        ui.start_timer(timer);
    }
}

/// Forgets the cached account skin (after equipping a new one).
pub fn forget_skin() {
    with(|c| c.skin = None);
}

/// The account's skin, fetched once and cached; `on_ready` gets None if unavailable.
pub fn skin(ui: &mut Ui, session: Option<MinecraftSession>, on_ready: impl FnOnce(&mut Ui, Option<SkinData>) + 'static) {
    let Some(session) = session else { return on_ready(ui, None) };
    if let Some(skin) = with(|c| c.skin.as_ref().filter(|s| s.0 == session.uuid).map(|s| s.1.clone())) {
        return on_ready(ui, Some(skin));
    }
    let fetcher = app().net.skin.clone();
    let uuid = session.uuid.clone();
    widgets::background(
        ui,
        move || fetcher.fetch(&session),
        move |ui, data| {
            if let Some(d) = &data {
                with(|c| c.skin = Some((uuid, d.clone())));
            }
            on_ready(ui, data);
        },
    );
}

/// The equipped wings (one that exists) and aura of `DressedPlayer`.
pub(crate) fn equipped_wings_and_aura(env: &velo_core::env::EnvRef) -> (Option<String>, Option<String>) {
    let wings = wings::equipped(env).filter(|w| wings::by_id(env, w).is_some());
    (wings, auras::equipped(env))
}

/// Wings on a viewer (`DressedPlayer`: the pair in the way it is worn) and the aura around it.
pub(crate) fn dress(ui: &mut Ui, env: &velo_core::env::EnvRef, viewer: NodeId, aura: Option<String>) {
    if let Some(id) = aura {
        let settings = auras::settings(env, &id);
        velo_ui::aura_fx::attach(ui, env, viewer, move || velo_ui::aura_fx::Shown { id: Some(id.clone()), settings });
    }
}

pub(crate) fn wings_decorate(env: &velo_core::env::EnvRef, id: Option<String>) -> Option<skin3d::Decorate<'static>> {
    let id = id?;
    let env = env.clone();
    Some(Box::new(move |ui, view, model| {
        let w = velo_ui::wings3d::Wings3D::new(ui, &env, view, model);
        w.settings(Some(wings::settings(&env, &id)));
        w.show(ui, Some(&id));
    }))
}

/// `DressedPlayer.build`: your skin wearing the equipped cloak, wings and aura (bodywear is attached by the engine).
pub fn dressed_player(ui: &mut Ui, skin: SkinData, interactive: bool, yaw: f64, on_ready: impl FnOnce(&mut Ui, Option<NodeId>) + 'static) {
    remember_env();
    let env = app().env.clone();
    widgets::background(
        ui,
        move || {
            // everything heavy is decoded here, off the UI thread, so the player pops in without a blank frame
            let (wings_id, _) = equipped_wings_and_aura(&env);
            velo_ui::wings3d::warm(&env, wings_id.as_deref());
            let id = cape_library::equipped_cape_id(&env)?;
            let cape = cape_library::list_all(&env).into_iter().find(|c| c.id == id)?;
            Some(viewer_frames_blocking(&env, &cape))
        },
        move |ui, frames| {
            let env = app().env.clone();
            let (wings_id, aura_id) = equipped_wings_and_aura(&env);
            let cape = frames.filter(|f| !f.is_empty());
            let dressed = cape.is_some() || wings_id.is_some() || aura_id.is_some();
            let options = skin3d::Options { cape: cape.as_deref(), interactive, initial_yaw: yaw, auto_spin: dressed, decorate: wings_decorate(&env, wings_id) };
            let viewer = skin3d::create_viewer_with(ui, &skin.png_bytes, skin.slim, options);
            if let Some(viewer) = viewer {
                dress(ui, &env, viewer, aura_id);
            }
            on_ready(ui, viewer);
        },
    );
}

/// A cape card: 3D cape on a stage, a title and a footer node; lifts on hover, shows a ring when selected.
fn card_of(ui: &mut Ui, stage: NodeId, title: &str, footer: Option<NodeId>, selected: bool, on_click: Rc<dyn Fn(&mut Ui)>) -> NodeId {
    let name = widgets::label(ui, title, &["cape-card-title"]);
    ui.set_max_width(name, 150.0);
    let card = ui.vbox(8.0, &[stage, name]);
    if let Some(footer) = footer {
        ui.add(card, footer);
    }
    ui.add_classes(card, &["cape-card", "motion-card"]);
    if selected {
        ui.add_class(card, "cape-card-selected");
    }
    ui.on_mouse_clicked(card, move |ui, _| on_click(ui));
    card
}

fn stage_view(ui: &mut Ui, image: Option<Image>) -> NodeId {
    let view = ui.image_view(image);
    ui.set_fit_width(view, 130.0);
    ui.set_fit_height(view, 140.0);
    ui.set_preserve_ratio(view, true);
    view
}

pub fn cape_card(ui: &mut Ui, thumbnail: Option<Image>, title: &str, footer: Option<NodeId>, selected: bool, on_click: Rc<dyn Fn(&mut Ui)>) -> NodeId {
    let stage = kit::stage(ui, 150.0, 150.0);
    if let Some(t) = thumbnail {
        let view = stage_view(ui, Some(t));
        ui.add(stage, view);
    }
    card_of(ui, stage, title, footer, selected, on_click)
}

/// A card that shows at once with a spinner and fills in when `loader` delivers the frames.
pub fn cape_card_lazy(
    ui: &mut Ui,
    key: &str,
    loader: FrameSource,
    title: &str,
    footer: Option<NodeId>,
    selected: bool,
    on_click: Rc<dyn Fn(&mut Ui)>,
) -> NodeId {
    let stage = kit::stage(ui, 150.0, 150.0);
    let spin = kit::spinner(ui, 26.0);
    ui.add(stage, spin);
    let card = card_of(ui, stage, title, footer, selected, on_click);
    let key = key.to_string();
    loader(
        ui,
        Box::new(move |ui, frames| {
            if !ui.exists(stage) {
                return;
            }
            if frames.is_empty() {
                ui.rebuild(stage, &[]);
                return;
            }
            let view = stage_view(ui, thumbnail(&key, &frames, 150.0, 150.0));
            ui.set_opacity(view, 0.0);
            ui.rebuild(stage, &[view]);
            let fade = ui.fade(220.0, view, None, Some(1.0));
            ui.play(fade);
            animate(ui, card, view, &key, frames, 150.0, 150.0, false);
        }),
    );
    card
}
