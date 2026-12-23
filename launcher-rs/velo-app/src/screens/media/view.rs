//! `ui/MediaView`: Clips & Screenshots from every profile in one gallery - clips play right here with scrubbing and
//! trimming, screenshots open full size; export, copy, open folder, share and delete from the viewer.

use super::player_view::{self, ClipPlayerView};
use crate::app::{app, App};
use crate::screens::{error_dialog, kit, parts, skeleton_more};
use crate::shell::toasts;
use crate::{data, widgets};
use chrono::TimeZone;
use serde_json::Value;
use std::cell::{Cell, RefCell};
use std::path::{Path, PathBuf};
use std::rc::Rc;
use std::sync::{Arc, Mutex};
use velo_core::data::screenshot_folder;
use velo_core::files::java_fixed;
use velo_core::instance::paths;
use velo_core::media::{clip_tools, mjpeg_avi};
use velo_ui::image::Image;
use velo_ui::prelude::*;

#[derive(Clone)]
struct Item {
    file: PathBuf,
    clip: bool,
    modified: i64,
    thumbnail: PathBuf,
    meta: Option<Value>,
    profile: String,
}

#[derive(Clone, Copy)]
struct Nodes {
    root: NodeId,
    gallery: NodeId,
    grid: NodeId,
    scroll: NodeId,
    filter: NodeId,
    hint: NodeId,
    /// Segmented tabs, profile filter, Refresh: in the top bar while the gallery shows.
    tools: [NodeId; 5],
}

/// The sort menu: newest, oldest, name, longest.
#[derive(Clone, Copy, PartialEq)]
enum Sort {
    Newest,
    Oldest,
    Name,
    Longest,
}

const SORTS: [(Sort, &str, &str); 4] = [(Sort::Newest, "Newest first", "Newest"), (Sort::Oldest, "Oldest first", "Oldest"), (Sort::Name, "Name A-Z", "Name"), (Sort::Longest, "Longest first", "Longest")];

struct Pending {
    card: NodeId,
    thumb: NodeId,
    shimmer: NodeId,
    path: PathBuf,
    modified: i64,
}

struct View {
    pending: RefCell<Vec<Pending>>,
    n: Cell<Option<Nodes>>,
    clips: Cell<bool>,
    query: RefCell<String>,
    sort: Cell<Sort>,
    items: RefCell<Rc<Vec<Rc<Item>>>>,
    playback: Cell<Option<TimerId>>,
    pro: RefCell<Option<ClipPlayerView>>,
    /// Decoded thumbnails by file and modified time while the page is open: tabs and the profile filter show them again at once.
    thumbs: RefCell<std::collections::HashMap<(PathBuf, i64), Image>>,
    /// The gallery's tiles by file: a filter, sort or reload keeps them, so only what changes moves.
    tiles: RefCell<std::collections::HashMap<PathBuf, (NodeId, i64)>>,
    /// Counts the renders: one that still waits for its leaving tiles gives way to a newer one.
    generation: std::cell::Cell<u64>,
    leaving: RefCell<Vec<velo_ui::anim::AnimationId>>,
}

pub fn show(app_: &Rc<App>, ui: &mut Ui) {
    app_.set_current_page(|app_, ui| show(app_, ui));
    app_.set_active_page(ui, "clips");
    let (page, tools) = build(ui);
    let [tabs, rest @ ..] = &tools[..] else { return };
    let header = parts::page_header(ui, "Clips", rest);
    let row = ui.hbox(0.0, &[*tabs]);
    ui.set_vgrow(page, Priority::Always);
    let column = ui.vbox(12.0, &[header, row, page]);
    ui.set_padding(column, (8.0, 8.0, 0.0, 10.0));
    app_.set_content(ui, column);
    app_.shell().top_bar.set_title(ui, "");
    app_.shell().top_bar.set_own_search(ui, true);
}

/// The page and the controls that go into the top bar (set after the page is in: `set_content` clears the bar).
pub fn build(ui: &mut Ui) -> (NodeId, Vec<NodeId>) {
    let view = Rc::new(View { pending: RefCell::default(), n: Cell::new(None), clips: Cell::new(true), query: RefCell::default(), sort: Cell::new(Sort::Newest), items: RefCell::default(), playback: Cell::new(None), pro: RefCell::default(), thumbs: RefCell::default(), tiles: RefCell::default(), generation: Default::default(), leaving: Default::default() });
    let root = ui.stack(&[]);
    // leaving the page (another sidebar entry) must not leave a clip playing in the background
    let v = view.clone();
    ui.listen(root, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_none() {
            v.stop_playback(ui);
        }
    });

    let tabs = parts::segmented(ui, &[("clips", "Clips"), ("shots", "Screenshots")], "clips", {
        let v = view.clone();
        move |ui, id| {
            v.clips.set(id == "clips");
            v.render_from(ui, parts::turn().map_or(0, i32::signum));
        }
    });
    let mut names = vec!["All profiles".to_string()];
    names.extend(data::instances(&app().env).iter().map(|i| data::name_of(i).to_string()));
    if screenshot_folder::use_minecraft_folder(&app().env) {
        names.push(MINECRAFT_FOLDER.to_string());
    }
    let filter = ui.combo_box(&names.iter().map(String::as_str).collect::<Vec<_>>());
    ui.set_combo_value(filter, "All profiles");
    let v = view.clone();
    ui.on_action(filter, move |ui, _| v.render(ui));
    let filter_row = parts::choice(ui, "Profile", filter);
    let refresh = {
        let v = view.clone();
        parts::button(ui, "Refresh", parts::Kind::Ghost, move |ui| v.load(ui))
    };
    let (search_box, _field) = parts::search(ui, "Search clips", {
        let v = view.clone();
        move |ui, text| {
            *v.query.borrow_mut() = text.trim().to_lowercase();
            v.render(ui);
        }
    });
    ui.set_pref_width(search_box, 240.0);
    let sort_button: Rc<Cell<Option<NodeId>>> = Rc::default();
    let sort = {
        let (v, slot) = (view.clone(), sort_button.clone());
        parts::button(ui, "Newest", parts::Kind::Ghost, move |ui| {
            let Some(anchor) = slot.get() else { return };
            let items = SORTS
                .iter()
                .map(|(kind, long, short)| {
                    let (v, kind, short) = (v.clone(), *kind, *short);
                    parts::Item::new(long).selected(v.sort.get() == kind).on(move |ui| {
                        v.sort.set(kind);
                        ui.set_text(anchor, short);
                        v.render(ui);
                    })
                })
                .collect();
            parts::menu(ui, anchor, crate::shell::popover::Side::BelowRight, items);
        })
    };
    sort_button.set(Some(sort));
    let hint = widgets::label(ui, "", &["v-small"]);
    ui.set_wrap_text(hint, true);

    let grid = ui.flow(14.0, 14.0, &[]);
    ui.set_padding(grid, (4.0, 4.0, 16.0, 4.0));
    let scroll = ui.scroll_pane(Some(grid));
    ui.set_fit_to_width(scroll, true);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let gallery = ui.vbox(12.0, &[hint, scroll]);
    ui.set_children(root, &[gallery]);
    view.n.set(Some(Nodes { root, gallery, grid, scroll, filter, hint, tools: [tabs, filter_row, search_box, sort, refresh] }));
    for (node, prop) in [(scroll, Prop::Vvalue), (scroll, Prop::Height), (grid, Prop::Height), (grid, Prop::Width)] {
        let v = view.clone();
        ui.listen(node, prop, move |ui, _| {
            let v = v.clone();
            ui.run_later(move |ui| v.load_visible(ui));
        });
    }
    // whole columns: the space left over goes between them, not to the right edge
    ui.listen(grid, Prop::Width, move |ui, g| {
        let (room, tile) = (ui.width(g) - 20.0, ui.children(g).first().map_or(0.0, |t| ui.width(*t)));
        if tile > 0.0 && room > 2.0 * tile {
            let columns = ((room + 14.0) / (tile + 14.0)).floor().max(2.0);
            let gap = ((room - columns * tile) / (columns - 1.0) - 0.1).floor().clamp(14.0, 60.0);
            ui.run_later(move |ui| if ui.exists(g) { ui.set_hgap(g, gap) });
        }
    });
    view.load(ui);
    (root, vec![tabs, filter_row, search_box, sort, refresh])
}

/// The "profile" of screenshots in the normal Minecraft folder.
const MINECRAFT_FOLDER: &str = "Minecraft folder";

fn scan(dir: &Path, clip: bool, profile: &str) -> Vec<Item> {
    let Ok(entries) = std::fs::read_dir(dir) else { return Vec::new() };
    entries
        .flatten()
        .map(|e| e.path())
        .filter(|p| {
            let n = p.file_name().map(|n| n.to_string_lossy().to_lowercase()).unwrap_or_default();
            if clip {
                n.ends_with(".avi") || n.ends_with(".mp4") && !n.ends_with(".tmp.mp4")
            } else {
                n.ends_with(".png") || n.ends_with(".jpg")
            }
        })
        .map(|p| {
            let modified = std::fs::metadata(&p)
                .and_then(|m| m.modified())
                .ok()
                .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
                .map_or(0, |d| d.as_millis() as i64);
            let mut thumbnail = p.clone();
            let mut meta = None;
            if clip {
                thumbnail = sibling(&p, ".jpg");
                meta = std::fs::read_to_string(sibling(&p, ".json")).ok().and_then(|t| serde_json::from_str::<Value>(&t).ok()).filter(Value::is_object);
            }
            Item { file: p, clip, modified, thumbnail, meta, profile: profile.to_string() }
        })
        .collect()
}

/// The clip's name without `.avi` / `.mp4`, with `suffix`, next to it.
fn sibling(clip: &Path, suffix: &str) -> PathBuf {
    clip.with_file_name(format!("{}{suffix}", clip_base(clip)))
}

fn clip_base(clip: &Path) -> String {
    let name = file_name(clip);
    name.strip_suffix(".avi").or_else(|| name.strip_suffix(".mp4")).unwrap_or(&name).to_string()
}

fn file_name(path: &Path) -> String {
    path.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default()
}

fn date(millis: i64, pattern: &str) -> String {
    chrono::Local.timestamp_millis_opt(millis).single().map_or_else(String::new, |t| t.format(pattern).to_string())
}

fn when(millis: i64) -> String {
    date(millis, "%-d %b %Y, %H:%M")
}

fn text(o: &Value, key: &str) -> String {
    match o.get(key) {
        Some(Value::String(s)) => s.clone(),
        Some(Value::Null) | None => String::new(),
        Some(other) => other.to_string(),
    }
}

fn int(o: &Value, key: &str) -> i64 {
    o.get(key).and_then(Value::as_f64).map_or(0, |v| v as i64)
}

fn number(o: &Value, key: &str) -> f64 {
    o.get(key).and_then(Value::as_f64).unwrap_or(0.0)
}

/// `String.format("%.1f", value)`.
fn tenths(value: f64) -> String {
    java_fixed(value, 1)
}

fn label(item: &Item) -> String {
    if item.clip {
        if let Some(meta) = &item.meta {
            if let Some(recap) = meta.get("recap").filter(|r| r.is_object()) {
                let outcome = text(recap, "outcome");
                let start = match outcome.as_str() {
                    "WON" => "Won vs ",
                    "LOST" => "Lost vs ",
                    _ => "Fight vs ",
                };
                return format!("{start}{}", text(recap, "opponent"));
            }
            if meta.get("server").is_some() {
                return format!("Clip on {}", text(meta, "server"));
            }
        }
    }
    let name = file_name(&item.file);
    name.rfind('.').map_or(name.clone(), |dot| name[..dot].to_string())
}

fn seconds(item: &Item) -> f64 {
    item.meta.as_ref().map_or(0.0, |m| number(m, "seconds"))
}

/// How many thumbnails decode at the same time (`MediaView.LOADER`: a pool of two).
struct Permit;

static PERMITS: (Mutex<usize>, std::sync::Condvar) = (Mutex::new(2), std::sync::Condvar::new());

impl Permit {
    fn take() -> Permit {
        let mut free = PERMITS.0.lock().unwrap_or_else(|e| e.into_inner());
        while *free == 0 {
            free = PERMITS.1.wait(free).unwrap_or_else(|e| e.into_inner());
        }
        *free -= 1;
        Permit
    }
}

impl Drop for Permit {
    fn drop(&mut self) {
        *PERMITS.0.lock().unwrap_or_else(|e| e.into_inner()) += 1;
        PERMITS.1.notify_one();
    }
}

/// A picture decoded off the UI thread, at most `limit` wide and high (keeping its shape), as ARGB.
fn decode(path: &Path, limit: Option<(u32, u32)>) -> Option<(usize, usize, Vec<u32>)> {
    let bytes = std::fs::read(path).ok()?;
    let mut picture = image::load_from_memory(&bytes).ok()?;
    if let Some((w, h)) = limit.filter(|&(w,h)| picture.width() > w || picture.height() > h) {
        picture = picture.resize(w, h, image::imageops::FilterType::Triangle);
    }
    let rgba = picture.to_rgba8();
    let argb = rgba.pixels().map(|p| u32::from(p[3]) << 24 | u32::from(p[0]) << 16 | u32::from(p[1]) << 8 | u32::from(p[2])).collect();
    Some((rgba.width() as usize, rgba.height() as usize, argb))
}

fn thumbnail(path: &Path, cache: &Path) -> Option<(usize, usize, Vec<u32>)> {
    use std::hash::{Hash, Hasher};
    let meta = path.metadata().ok()?;
    let mut hash = std::collections::hash_map::DefaultHasher::new();
    (path, meta.len(), meta.modified().ok()).hash(&mut hash);
    let id = hash.finish();
    // Bound disk usage to 256 slots. A collision replaces an older entry.
    let slot = cache.join(format!("{:02x}", id % 256));
    if let Ok(bytes) = std::fs::read(&slot) {
        if bytes.len() >= 16 && bytes[..8] == id.to_le_bytes() {
            let w = u32::from_le_bytes(bytes[8..12].try_into().ok()?) as usize;
            let h = u32::from_le_bytes(bytes[12..16].try_into().ok()?) as usize;
            if w > 0 && h > 0 && w <= 464 && h <= 260 && bytes.len() == 16 + w*h*4 {
                return Some((w, h, bytes[16..].chunks_exact(4).map(|p| u32::from_le_bytes(p.try_into().unwrap())).collect()));
            }
        }
    }
    let picture = decode(path, Some((464, 260)))?;
    let mut bytes = id.to_le_bytes().to_vec();
    bytes.extend((picture.0 as u32).to_le_bytes());
    bytes.extend((picture.1 as u32).to_le_bytes());
    bytes.extend(picture.2.iter().flat_map(|p| p.to_le_bytes()));
    let _ = std::fs::create_dir_all(cache);
    let _ = std::fs::write(slot, bytes);
    Some(picture)
}

impl View {
    fn nodes(&self) -> Option<Nodes> {
        self.n.get()
    }

    fn load(self: &Rc<Self>, ui: &mut Ui) {
        let Some(n) = self.nodes() else { return };
        // the gallery's shape while the folders are read; a reload keeps the tiles that are there
        if self.tiles.borrow().is_empty() {
            ui.set_text(n.hint, "Loading...");
            let skeleton = skeleton_more::grid(ui, 8, 232.0, 190.0);
            self.pending.borrow_mut().clear();
            ui.rebuild(n.grid, &[skeleton]);
        }
        let env = app().env.clone();
        let view = self.clone();
        widgets::background(
            ui,
            move || {
                let mut found = Vec::new();
                for instance in data::instances(&env) {
                    let game = paths::game_dir(&env, data::id_of(&instance));
                    found.extend(scan(&game.join("velo-clips"), true, data::name_of(&instance)));
                    found.extend(scan(&game.join("screenshots"), false, data::name_of(&instance)));
                }
                // F2 saves into the normal Minecraft folder by default (the game's Screenshots Folder setting)
                if let Some(minecraft) = screenshot_folder::minecraft_screenshots(&env) {
                    found.extend(scan(&minecraft, false, MINECRAFT_FOLDER));
                }
                found.sort_by_key(|i| std::cmp::Reverse(i.modified));
                found
            },
            move |ui, found: Vec<Item>| {
                *view.items.borrow_mut() = Rc::new(found.into_iter().map(Rc::new).collect());
                view.render(ui);
            },
        );
    }

    fn shown(&self, ui: &Ui) -> Vec<Rc<Item>> {
        let Some(n) = self.nodes() else { return Vec::new() };
        let clips = self.clips.get();
        let profile = ui.combo_value(n.filter);
        let query = self.query.borrow().clone();
        let mut list: Vec<Rc<Item>> = self
            .items
            .borrow()
            .iter()
            .filter(|i| i.clip == clips)
            .filter(|i| profile.as_deref().is_none_or(|p| p == "All profiles" || i.profile == p))
            .filter(|i| query.is_empty() || label(i).to_lowercase().contains(&query) || file_name(&i.file).to_lowercase().contains(&query) || i.profile.to_lowercase().contains(&query))
            .cloned()
            .collect();
        match self.sort.get() {
            Sort::Newest => list.sort_by_key(|i| std::cmp::Reverse(i.modified)),
            Sort::Oldest => list.sort_by_key(|i| i.modified),
            Sort::Name => list.sort_by_key(|i| label(i).to_lowercase()),
            Sort::Longest => list.sort_by(|a, b| seconds(b).total_cmp(&seconds(a)).then(b.modified.cmp(&a.modified))),
        }
        list
    }

    fn render(self: &Rc<Self>, ui: &mut Ui) {
        self.render_from(ui, 0);
    }

    /// Shows what the filters ask for. Tiles that drop out fade away first, the ones that stay glide to their new place
    /// and new ones rise in (from the side when a tab further that way was picked).
    fn render_from(self: &Rc<Self>, ui: &mut Ui, way: i32) {
        let Some(n) = self.nodes() else { return };
        if !ui.exists(n.grid) {
            return;
        }
        let generation = self.generation.get() + 1;
        self.generation.set(generation);
        // a tile that was leaving may be wanted again: its way out stops here
        for animation in self.leaving.take() {
            ui.dispose_animation(animation);
        }
        let list = self.shown(ui);
        let clips = self.clips.get();
        let hint = match list.len() {
            0 if !self.query.borrow().is_empty() => "Nothing matches your search.".to_string(),
            0 if clips => "No clips yet. Turn on the Clips module in-game (R-Shift > Quality of Life) and press F8 to save the last 30 seconds, or let Fight Recap save your won fights automatically.".to_string(),
            0 => "No screenshots yet - press F2 in-game.".to_string(),
            count => format!("{count}{} - click one to open it.", if clips { " clips" } else { " screenshots" }),
        };
        ui.set_text(n.hint, &hint);
        let wanted: std::collections::HashSet<&Path> = list.iter().map(|i| i.file.as_path()).collect();
        let gone: Vec<NodeId> = self.tiles.borrow().iter().filter(|(file, (card, _))| !wanted.contains(file.as_path()) && ui.parent(*card) == Some(n.grid)).map(|(_, (card, _))| *card).collect();
        if gone.is_empty() || crate::shell::motion::off() {
            return self.arrange(ui, list, way);
        }
        for card in gone {
            ui.set_mouse_transparent(card, true);
            let fade = ui.fade(140.0, card, None, Some(0.0));
            let to = if way == 0 { (None, Some(10.0)) } else { (Some(-26.0 * f64::from(way)), None) };
            let slide = ui.translate(140.0, card, (None, None), to);
            ui.play(fade);
            ui.play(slide);
            self.leaving.borrow_mut().extend([fade, slide]);
        }
        let view = self.clone();
        let wait = ui.pause_transition(150.0);
        ui.set_on_finished(wait, move |ui| {
            ui.dispose_animation(wait);
            if view.generation.get() == generation && ui.exists(n.grid) {
                view.arrange(ui, list.clone(), way);
            }
        });
        ui.play(wait);
    }

    fn arrange(self: &Rc<Self>, ui: &mut Ui, list: Vec<Rc<Item>>, way: i32) {
        let Some(n) = self.nodes() else { return };
        let moving = !crate::shell::motion::off();
        let mut old = std::mem::take(&mut *self.tiles.borrow_mut());
        let mut cards = Vec::with_capacity(list.len());
        // (tile, where it is seen now), and the tiles that weren't there
        let (mut kept, mut fresh) = (Vec::new(), Vec::new());
        for item in list {
            let (file, modified) = (item.file.clone(), item.modified);
            let card = match old.remove(&file) {
                Some((card, at)) if at == modified && ui.exists(card) => {
                    if ui.parent(card) == Some(n.grid) {
                        kept.push((card, ui.layout_x(card) + ui.translate_x(card), ui.layout_y(card) + ui.translate_y(card)));
                    } else {
                        fresh.push(card);
                    }
                    card
                }
                _ => {
                    let card = self.tile(ui, item);
                    fresh.push(card);
                    card
                }
            };
            self.tiles.borrow_mut().insert(file, (card, modified));
            cards.push(card);
        }
        ui.rebuild(n.grid, &cards);
        // tiles that are filtered out (or stale) are no longer in the grid: free them
        for (card, _) in old.into_values() {
            if ui.exists(card) && ui.parent(card).is_none() {
                ui.dispose(card);
            }
        }
        self.pending.borrow_mut().retain(|job| ui.exists(job.card));
        for &card in &cards {
            ui.set_mouse_transparent(card, false);
            ui.set_opacity(card, 1.0);
            ui.set_translate_x(card, 0.0);
            ui.set_translate_y(card, 0.0);
        }
        if moving {
            ui.layout();
            for (card, x, y) in kept {
                let (dx, dy) = (x - ui.layout_x(card), y - ui.layout_y(card));
                if dx.abs() > 0.5 || dy.abs() > 0.5 {
                    ui.set_translate_x(card, dx);
                    ui.set_translate_y(card, dy);
                    let slide = ui.translate(260.0, card, (Some(dx), Some(dy)), (Some(0.0), Some(0.0)));
                    ui.set_interpolator(slide, velo_ui::ui_motion::EASE_OUT);
                    crate::shell::motion::once(ui, vec![slide]);
                }
            }
            // only the first screenfuls move; what is further down is out of sight anyway
            for (index, card) in fresh.into_iter().take(24).enumerate() {
                let (dx, dy) = if way == 0 { (0.0, 12.0) } else { (26.0 * f64::from(way), 0.0) };
                let delay = 18.0 * index.min(12) as f64;
                ui.set_opacity(card, 0.0);
                ui.set_translate_x(card, dx);
                ui.set_translate_y(card, dy);
                let fade = ui.fade(200.0, card, Some(0.0), Some(1.0));
                let slide = ui.translate(260.0, card, (Some(dx), Some(dy)), (Some(0.0), Some(0.0)));
                ui.set_delay(fade, delay);
                ui.set_delay(slide, delay);
                ui.set_interpolator(slide, velo_ui::ui_motion::EASE_OUT);
                crate::shell::motion::once(ui, vec![fade, slide]);
            }
        }
        let v = self.clone();
        ui.run_later(move |ui| v.load_visible(ui));
    }

    fn load_visible(self: &Rc<Self>, ui: &mut Ui) {
        let Some(n) = self.nodes() else { return };
        if !ui.exists(n.grid) || self.pending.borrow().is_empty() { return; }
        let height = ui.height(n.scroll);
        let top = ui.vvalue(n.scroll) * (ui.height(n.grid) - height).max(0.0);
        if height <= 0.0 { return; }
        let dir = app().env.app_dir().join("cache/media-v1");
        self.pending.borrow_mut().retain(|job| {
            let y = ui.layout_y(job.card);
            if ui.height(job.card) <= 0.0 || y + 200.0 < top || y > top + height { return true; }
            let (thumb, shimmer) = (job.thumb, job.shimmer);
            let path = job.path.clone();
            let key = (path.clone(), job.modified);
            let cache = dir.clone();
            let view = self.clone();
            widgets::background(ui, move || {
                let _permit = Permit::take();
                thumbnail(&path, &cache)
            }, move |ui, picture| {
                if !ui.exists(thumb) { return; }
                if let Some((w, h, argb)) = picture {
                    if let Some(image) = Image::from_argb(w, h, &argb) {
                        view.thumbs.borrow_mut().insert(key, image.clone());
                        if !crate::shell::motion::off() {
                            ui.set_opacity(thumb, 0.0);
                            let fade = ui.fade(220.0, thumb, Some(0.0), Some(1.0));
                            crate::shell::motion::once(ui, vec![fade]);
                        }
                        ui.set_image(thumb, Some(image));
                    }
                }
                skeleton_more::finish(ui, shimmer);
            });
            false
        });
    }

    fn tile(self: &Rc<Self>, ui: &mut Ui, item: Rc<Item>) -> NodeId {
        let thumb = ui.image_view(None);
        ui.set_fit_width(thumb, 232.0);
        ui.set_fit_height(thumb, 130.0);
        ui.set_preserve_ratio(thumb, false);
        ui.set_smooth(thumb, true);
        // a shimmer until the thumbnail is in (decoded in the background)
        let shimmer = skeleton_more::under(ui, thumb, 232.0, 130.0, 8.0);
        let cached = self.thumbs.borrow().get(&(item.thumbnail.clone(), item.modified)).cloned();
        let missing = cached.is_none();
        if let Some(image) = cached {
            ui.set_image(thumb, Some(image));
            skeleton_more::finish(ui, shimmer);
        }
        let frame = ui.stack(&[shimmer, thumb]);
        ui.add_class(frame, "v-clip-frame");
        ui.set_min_size(frame, 232.0, 130.0);
        ui.set_max_size(frame, 232.0, 130.0);
        widgets::round_clip(ui, frame, 232.0, 130.0, 16.0);
        if item.clip {
            let play = ui.label("\u{25b6}");
            ui.add_class(play, "v-clip-play");
            let seconds = item.meta.as_ref().and_then(|m| m.get("seconds")).and_then(Value::as_f64);
            let length = ui.label(&seconds.map_or_else(|| "clip".to_string(), |s| format!("{}s", (s + 0.5).floor() as i64)));
            ui.add_class(length, "v-clip-length");
            ui.set_child_alignment(length, Pos::BottomRight);
            ui.set_margin(length, 6.0);
            ui.add_all(frame, &[play, length]);
        }
        let name = widgets::label(ui, &label(&item), &["v-strong"]);
        ui.set_max_width(name, 208.0);
        let meta = widgets::label(ui, &format!("{}  \u{b7}  {}", when(item.modified), item.profile), &["v-small"]);
        ui.set_max_width(meta, 208.0);
        let foot = ui.vbox(2.0, &[name, meta]);
        ui.set_padding(foot, (9.0, 12.0, 11.0, 12.0));
        let card = ui.vbox(0.0, &[frame, foot]);
        ui.add_class(card, "v-clip-tile");
        if missing {
            self.pending.borrow_mut().push(Pending { card, thumb, shimmer, path: item.thumbnail.clone(), modified: item.modified });
        }
        ui.set_max_width(card, 232.0);
        let view = self.clone();
        ui.on_mouse_clicked(card, move |ui, _| view.open_viewer(ui, item.clone()));
        ui.set_cursor(card, Cursor::Hand);
        card
    }

    // ---- Viewer ----

    /// Shows `viewer` in place of the gallery (or of another viewer, which is thrown away).
    fn set_page(&self, ui: &mut Ui, page: NodeId) {
        let Some(n) = self.nodes() else { return };
        for tool in n.tools {
            ui.set_shown(tool, page == n.gallery);
        }
        let old = ui.children(n.root);
        ui.set_children(n.root, &[page]);
        for &node in &old {
            if node != n.gallery && node != page {
                ui.dispose(node);
            }
        }
        if !old.contains(&page) {
            crate::shell::motion::popover(ui, page);
        }
    }

    fn close_viewer(self: &Rc<Self>, ui: &mut Ui) {
        self.stop_playback(ui);
        if let Some(n) = self.nodes() {
            self.set_page(ui, n.gallery);
        }
    }

    fn stop_playback(&self, ui: &mut Ui) {
        if let Some(timer) = self.playback.take() {
            ui.stop_timer(timer);
        }
        let pro = self.pro.borrow_mut().take();
        if let Some(player) = pro {
            player.release(ui);
        }
    }

    fn top_bar(self: &Rc<Self>, ui: &mut Ui, item: &Item) -> (NodeId, NodeId, NodeId) {
        let back = kit::back_button(ui, "", None);
        let view = self.clone();
        ui.on_action(back, move |ui, _| view.close_viewer(ui));
        let title = widgets::label(ui, &label(item), &["v-h2"]);
        let spacer = ui.region();
        ui.set_hgrow(spacer, Priority::Always);
        (back, title, spacer)
    }

    /// The red Delete button: asks, deletes, goes back and reloads.
    fn delete_button(self: &Rc<Self>, ui: &mut Ui, item: Rc<Item>, question: &'static str) -> NodeId {
        let delete = widgets::button(ui, "Delete", &["v-btn", "v-ghost", "v-danger"]);
        let view = self.clone();
        ui.on_action(delete, move |ui, _| {
            let (view, item) = (view.clone(), item.clone());
            kit::confirm(ui, question, "This can't be undone.", move |ui| {
                remove(&item);
                view.close_viewer(ui);
                // once the gallery is back on screen its tile is seen leaving
                let (view, item) = (view.clone(), item.clone());
                ui.after_first_frame(move |ui| {
                    if item.file.exists() {
                        return view.load(ui);
                    }
                    let left: Vec<Rc<Item>> = view.items.borrow().iter().filter(|i| i.file != item.file).cloned().collect();
                    *view.items.borrow_mut() = Rc::new(left);
                    view.render(ui);
                });
            });
        });
        delete
    }

    fn open_viewer(self: &Rc<Self>, ui: &mut Ui, item: Rc<Item>) {
        self.stop_playback(ui);
        if item.clip && file_name(&item.file).ends_with(".mp4") {
            return self.open_pro_viewer(ui, item);
        }
        let siblings = Rc::new(self.shown(ui));
        let (back, title, spacer) = self.top_bar(ui, &item);
        let folder = widgets::button(ui, "Open folder", &["v-btn"]);
        let parent = item.file.parent().map(Path::to_path_buf).unwrap_or_default();
        ui.on_action(folder, move |_, _| open_folder(&parent));
        let save = widgets::button(ui, if item.clip { "Export clip" } else { "Save as" }, &["v-btn"]);
        let exported = item.clone();
        ui.on_action(save, move |ui, _| export(ui, &exported));
        let delete = self.delete_button(ui, item.clone(), if item.clip { "Delete clip?" } else { "Delete screenshot?" });
        let top = ui.hbox(10.0, &[back, title, spacer, folder, save]);
        ui.set_alignment(top, Pos::CenterLeft);

        let picture = ui.image_view(None);
        ui.set_preserve_ratio(picture, true);
        ui.set_smooth(picture, true);
        let stage = ui.stack(&[picture]);
        ui.add_class(stage, "v-clip-stage");
        ui.set_min_size(stage, 0.0, 0.0);
        ui.set_pref_size(stage, 0.0, 0.0);
        ui.listen(stage, Prop::Width, move |ui, s| {
            let w = ui.width(s);
            ui.set_fit_width(picture, (w - 8.0).max(0.0));
        });
        ui.listen(stage, Prop::Height, move |ui, s| {
            let h = ui.height(s);
            ui.set_fit_height(picture, (h - 8.0).max(0.0));
        });
        ui.set_vgrow(stage, Priority::Always);
        ui.set_hgrow(stage, Priority::Always);

        let controls = ui.hbox(10.0, &[]);
        ui.set_alignment(controls, Pos::CenterLeft);
        let mut body = stage;
        let mut trim_bar = None;
        // I / O while trimming, and the buttons they press
        let mut trim_keys: Option<(Rc<Cell<Option<(i64, i64)>>>, NodeId, NodeId)> = None;
        if item.clip {
            let parts = self.mjpeg_controls(ui, &item, picture, stage, controls, delete);
            trim_bar = Some(parts.0);
            trim_keys = Some(parts.1);
            if let Some(recap) = item.meta.as_ref().and_then(|m| m.get("recap")) {
                let panel = recap_panel(ui, recap);
                body = ui.hbox(14.0, &[stage, panel]);
                ui.set_vgrow(body, Priority::Always);
            }
        } else {
            let file = item.file.clone();
            widgets::background(
                ui,
                move || decode(&file, None),
                move |ui, decoded| {
                    if let (true, Some((w, h, argb))) = (ui.exists(picture), decoded) {
                        ui.set_image(picture, Image::from_argb(w, h, &argb));
                    }
                },
            );
            let previous = widgets::button(ui, "\u{2190} Previous", &["v-btn"]);
            let next = widgets::button(ui, "Next \u{2192}", &["v-btn"]);
            let index = siblings.iter().position(|i| Rc::ptr_eq(i, &item)).map_or(-1, |i| i as i64);
            for (button, step) in [(previous, -1), (next, 1)] {
                let (view, siblings) = (self.clone(), siblings.clone());
                ui.on_action(button, move |ui, _| view.open_sibling(ui, &siblings, index + step));
            }
            let copy = widgets::button(ui, "Copy image", &["v-btn"]);
            let file = item.file.clone();
            ui.on_action(copy, move |ui, _| {
                if let Some(image) = Image::from_path(&file) {
                    ui.set_clipboard_image(&image);
                }
                ui.set_text(copy, "Copied");
            });
            let counter = widgets::label(ui, &format!("{} / {}  \u{b7}  {}", index + 1, siblings.len(), when(item.modified)), &["v-small"]);
            let gap = ui.region();
            ui.set_hgrow(gap, Priority::Always);
            ui.add_all(controls, &[previous, next, counter, gap, copy, delete]);
        }
        let viewer = ui.vbox(12.0, &[top, body, controls]);
        if let Some(bar) = trim_bar {
            ui.add(viewer, bar);
        }
        ui.set_focus_traversable(viewer, true);
        let view = self.clone();
        ui.on_key_pressed(viewer, move |ui, e| {
            let trimming = trim_keys.as_ref().filter(|(trim, ..)| trim.get().is_some());
            if let (Some((_, set_in, set_out)), KeyCode::I | KeyCode::O) = (trimming, e.key) {
                let button = if e.key == KeyCode::I { *set_in } else { *set_out };
                ui.fire(button);
            } else if e.key == KeyCode::Escape {
                e.consume();
                view.close_viewer(ui);
            } else if !item.clip && matches!(e.key, KeyCode::Left | KeyCode::Right) {
                let index = siblings.iter().position(|i| Rc::ptr_eq(i, &item)).map_or(-1, |i| i as i64);
                view.open_sibling(ui, &siblings, index + if e.key == KeyCode::Left { -1 } else { 1 });
            }
        });
        self.set_page(ui, viewer);
        ui.request_focus(viewer);
    }

    fn open_sibling(self: &Rc<Self>, ui: &mut Ui, siblings: &[Rc<Item>], index: i64) {
        if siblings.is_empty() {
            return;
        }
        let at = index.rem_euclid(siblings.len() as i64) as usize;
        self.open_viewer(ui, siblings[at].clone());
    }

    /// The Motion-JPEG clip's controls and trim bar. Returns the trim bar and what the I / O keys need.
    #[allow(clippy::type_complexity)]
    fn mjpeg_controls(
        self: &Rc<Self>,
        ui: &mut Ui,
        item: &Rc<Item>,
        picture: NodeId,
        stage: NodeId,
        controls: NodeId,
        delete: NodeId,
    ) -> (NodeId, (Rc<Cell<Option<(i64, i64)>>>, NodeId, NodeId)) {
        let loading = ui.label("Loading clip...");
        ui.set_style(loading, "-fx-text-fill: #9aa0b0;");
        ui.add(stage, loading);
        let play = widgets::button(ui, "Pause", &["v-btn", "v-primary"]);
        let seek = ui.slider(0.0, 1.0, 0.0);
        let track = ui.region();
        let played = ui.region();
        let kept = ui.region();
        let head = ui.region();
        let ruler = ui.pane(&[]);
        ui.set_style(track, "-fx-background-color: rgba(224,38,46,0.34); -fx-background-radius: 3;");
        ui.set_style(played, "-fx-background-color: -v-red; -fx-background-radius: 3;");
        ui.set_style(head, "-fx-background-color: white;");
        ui.set_style(kept, "-fx-border-color: white; -fx-border-width: 1 4; -fx-border-radius: 3;");
        for part in [track, played, kept, head, ruler] {
            ui.set_managed(part, false);
            ui.set_mouse_transparent(part, true);
        }
        ui.set_visible(kept, false);
        // Keep native keyboard and drag handling under the same ruler as MP4.
        ui.set_opacity(seek, 0.0);
        ui.set_managed(seek, false);
        let seek_box = ui.pane(&[track, played, kept, head, ruler, seek]);
        ui.set_cursor(seek_box, Cursor::Hand);
        ui.set_min_height(seek_box, 62.0);
        ui.set_pref_height(seek_box, 62.0);
        ui.add_class(controls, "clip-controls");
        ui.set_padding(controls, (6.0, 14.0, 6.0, 14.0));
        let progress = move |ui: &mut Ui| {
            let at = ui.width(seek_box) * ui.slider_value(seek);
            ui.resize_relocate(played, 0.0, 31.0, at, 24.0);
            ui.resize_relocate(head, at - 1.0, 17.0, 2.0, 44.0);
        };
        ui.listen(seek, Prop::Value, move |ui, _| progress(ui));
        ui.set_pref_width(seek_box, 0.0);
        ui.set_hgrow(seek_box, Priority::Always);
        let time = widgets::label(ui, "0.0s", &["v-small"]);
        let trim_button = widgets::button(ui, "Trim", &["v-btn"]);
        let glyph = icons::icon(ui, "scissors", 14.0, Rgba::WHITE);
        ui.set_graphic(trim_button, Some(glyph));
        ui.set_disable(trim_button, true);
        ui.add_all(controls, &[play, seek_box, time, trim_button, delete]);

        let range = widgets::label(ui, "", &["t-mono"]);
        let set_in = widgets::button(ui, "Set start", &["v-btn", "v-ghost"]);
        let set_out = widgets::button(ui, "Set end", &["v-btn", "v-ghost"]);
        let save_copy = widgets::button(ui, "Save as new clip", &["v-btn", "v-primary"]);
        let cancel = widgets::button(ui, "Cancel", &["v-btn", "v-ghost"]);
        let trim_hint = widgets::label(ui, "Play or drag to a spot, then set start and end. Keys: I / O.", &["v-small"]);
        let gap = ui.region();
        ui.set_hgrow(gap, Priority::Always);
        let scissors = icons::icon(ui, "scissors", 16.0, Rgba::web("#E4E4E8"));
        let trim_bar = ui.hbox(10.0, &[scissors, set_in, set_out, range, trim_hint, gap, cancel, save_copy]);
        ui.set_alignment(trim_bar, Pos::CenterLeft);
        ui.add_class(trim_bar, "card");
        ui.set_padding(trim_bar, (10.0, 14.0, 10.0, 14.0));
        ui.set_shown(trim_bar, false);

        // the trim range in frames while trimming, the open clip and its playhead (frame index)
        let trim: Rc<Cell<Option<(i64, i64)>>> = Rc::default();
        let clip: Rc<RefCell<Option<Arc<mjpeg_avi::Clip>>>> = Rc::default();
        let position: Rc<Cell<f64>> = Rc::default();
        let paint: Rc<dyn Fn(&mut Ui)> = {
            let (trim, clip) = (trim.clone(), clip.clone());
            Rc::new(move |ui: &mut Ui| {
                let (Some((from, to)), Some(clip)) = (trim.get(), clip.borrow().clone()) else {
                    ui.set_visible(kept, false);
                    return;
                };
                let last = (clip.len() as i64 - 1).max(1) as f64;
                let w = ui.width(seek_box);
                ui.set_visible(kept, true);
                ui.resize_relocate(kept, w * from as f64 / last, 29.0, (w * (to - from) as f64 / last).max(4.0), 28.0);
                let (a, b, length) = (from as f64 / clip.fps, to as f64 / clip.fps, (to - from + 1) as f64 / clip.fps);
                ui.set_text(range, &format!("{}s - {}s  ({}s)", tenths(a), tenths(b), tenths(length)));
            })
        };
        {
            let paint = paint.clone();
            let clip = clip.clone();
            ui.listen(seek_box, Prop::Width, move |ui, b| {
                let w = ui.width(b);
                ui.resize_relocate(seek, 0.0, 0.0, w, 62.0);
                ui.resize_relocate(track, 0.0, 31.0, w, 24.0);
                if let Some(c) = clip.borrow().as_ref() {
                    player_view::draw_ruler(ui, ruler, w, c.seconds());
                }
                progress(ui);
                paint(ui);
            });
        }
        let end_trim: Rc<dyn Fn(&mut Ui)> = {
            let (trim, clip, paint) = (trim.clone(), clip.clone(), paint.clone());
            Rc::new(move |ui: &mut Ui| {
                trim.set(None);
                ui.set_shown(trim_bar, false);
                ui.set_disable(trim_button, clip.borrow().is_none());
                paint(ui);
            })
        };
        {
            let (trim, clip, paint) = (trim.clone(), clip.clone(), paint.clone());
            ui.on_action(trim_button, move |ui, _| {
                let Some(frames) = clip.borrow().as_ref().map(|c| c.len() as i64) else { return };
                trim.set(Some((0, frames - 1)));
                ui.set_shown(trim_bar, true);
                ui.set_disable(trim_button, true);
                paint(ui);
            });
        }
        for (button, start) in [(set_in, true), (set_out, false)] {
            let (trim, position, paint) = (trim.clone(), position.clone(), paint.clone());
            ui.on_action(button, move |ui, _| {
                let Some((from, to)) = trim.get() else { return };
                let at = (position.get() + 0.5).floor() as i64;
                trim.set(Some(if start { (at.min(to - 1), to) } else { (from, at.max(from + 1)) }));
                paint(ui);
            });
        }
        {
            let end_trim = end_trim.clone();
            ui.on_action(cancel, move |ui, _| end_trim(ui));
        }
        {
            let (trim, clip, end_trim) = (trim.clone(), clip.clone(), end_trim.clone());
            let (view, item) = (self.clone(), item.clone());
            ui.on_action(save_copy, move |ui, _| {
                let (Some((from, to)), Some(source)) = (trim.get(), clip.borrow().clone()) else { return };
                ui.set_disable(save_copy, true);
                let file = item.file.clone();
                let (view, end_trim) = (view.clone(), end_trim.clone());
                widgets::background(
                    ui,
                    move || save_trimmed(&file, &source, from.max(0) as usize, to.max(0) as usize).map_err(|e| e.to_string()),
                    move |ui, saved| {
                        if !ui.exists(save_copy) {
                            return;
                        }
                        ui.set_disable(save_copy, false);
                        match saved {
                            Ok(saved) => {
                                end_trim(ui);
                                toasts::show(ui, save_copy, "check", "#3DDC97", &format!("Saved {}", file_name(&saved)));
                                view.load(ui);
                            }
                            Err(e) => {
                                velo_core::log::warn(format!("Couldn't save the trimmed clip: {e}"));
                                toasts::show(ui, save_copy, "check", "#3DDC97", &format!("Couldn't save: {e}"));
                            }
                        }
                    },
                );
            });
        }
        {
            let view = self.clone();
            let file = item.file.clone();
            let (clip, trim, position) = (clip.clone(), trim.clone(), position.clone());
            widgets::background(
                ui,
                move || mjpeg_avi::read(&file).map(Arc::new).map_err(|e| e.to_string()),
                move |ui, read| {
                    if !ui.exists(stage) {
                        return;
                    }
                    match read {
                        Ok(opened) => {
                            ui.dispose(loading);
                            ui.set_disable(trim_button, false);
                            if !opened.is_empty() {
                                player_view::draw_ruler(ui, ruler, ui.width(seek_box), opened.seconds());
                                *clip.borrow_mut() = Some(opened.clone());
                                view.start_playback(ui, opened, Playback { picture, play, seek, time, stage, trim, position });
                            }
                        }
                        Err(e) => ui.set_text(loading, &format!("Couldn't open this clip: {e}")),
                    }
                },
            );
        }
        (trim_bar, (trim, set_in, set_out))
    }

    fn start_playback(self: &Rc<Self>, ui: &mut Ui, clip: Arc<mjpeg_avi::Clip>, p: Playback) {
        let last = (clip.len() - 1) as f64;
        let playing = Rc::new(Cell::new(true));
        {
            let (playing, position) = (playing.clone(), p.position.clone());
            let play = p.play;
            ui.on_action(play, move |ui, _| {
                if !playing.get() && position.get() >= last {
                    position.set(0.0);
                }
                playing.set(!playing.get());
                ui.set_text(play, if playing.get() { "Pause" } else { "Play" });
            });
            ui.on_mouse_clicked(p.stage, move |ui, _| ui.fire(play));
        }
        {
            let position = p.position.clone();
            ui.listen(p.seek, Prop::Value, move |ui, s| {
                if ui.is_value_changing(s) || ui.is_pressed(s) {
                    position.set(ui.slider_value(s) * last);
                }
            });
        }
        let before = Cell::new(0u64);
        let shown = Cell::new(-1i64);
        let timer = ui.animation_timer(move |ui, now| {
            if !ui.exists(p.picture) {
                return;
            }
            let dragging = ui.is_value_changing(p.seek);
            let mut at = p.position.get();
            if before.get() != 0 && playing.get() && !dragging {
                at += now.saturating_sub(before.get()) as f64 / 1e9 * clip.fps;
                match p.trim.get() {
                    // trimming: loop the kept part
                    Some((from, to)) if at > to as f64 || at < from as f64 => at = from as f64,
                    _ if at >= last => {
                        at = last;
                        playing.set(false);
                        ui.set_text(p.play, "Play");
                    }
                    _ => {}
                }
                p.position.set(at);
            }
            before.set(now);
            let index = (at + 0.5).floor() as i64;
            if index != shown.get() {
                shown.set(index);
                if let Ok(jpeg) = clip.frame(index.max(0) as usize) {
                    ui.set_image(p.picture, Image::from_bytes(&jpeg));
                }
            }
            if !dragging && !ui.is_pressed(p.seek) {
                ui.set_slider_value(p.seek, if last == 0.0 { 0.0 } else { at / last });
            }
            ui.set_text(p.time, &format!("{} / {}s", tenths(at / clip.fps), tenths(clip.seconds())));
        });
        self.playback.set(Some(timer));
        ui.start_timer(timer);
    }

    /// A Clips Pro clip: plays here with its sound. Drag the timeline's ends to trim, then Save trimmed (a new clip next
    /// to it) or Share just that part. Share (Velo+) makes a link to copy or send to a Velo friend, online for 60 days.
    fn open_pro_viewer(self: &Rc<Self>, ui: &mut Ui, item: Rc<Item>) {
        let (back, title, spacer) = self.top_bar(ui, &item);
        let (player, player_node) = player_view::build(ui, &item.file);
        *self.pro.borrow_mut() = Some(player.clone());
        let status = widgets::label(ui, "Space play/pause \u{b7} \u{2190}/\u{2192} 5 s \u{b7} M mute \u{b7} drag the timeline's ends to trim", &["v-small"]);
        let with_icon = |ui: &mut Ui, text: &str, class: &[&str], icon: &str, color: &str| {
            let b = widgets::button(ui, text, class);
            let glyph = icons::icon(ui, icon, 14.0, Rgba::web(color));
            ui.set_graphic(b, Some(glyph));
            b
        };
        let save_trim = with_icon(ui, "Save trimmed", &["v-btn", "v-primary"], "scissors", "#FFFFFF");
        ui.set_shown(save_trim, false);
        let reset_trim = widgets::button(ui, "Reset", &["v-btn", "v-ghost"]);
        ui.set_shown(reset_trim, false);
        let p = player.clone();
        ui.on_action(reset_trim, move |ui, _| p.reset_trim(ui));
        let plus = app().net.store.is_plus_cached();
        let share = with_icon(ui, if plus { "Share" } else { "Share \u{b7} Velo+" }, if plus { &["v-btn", "v-primary"][..] } else { &["v-btn"][..] }, "share", "#FFFFFF");
        let save = with_icon(ui, "Export", &["v-btn"], "download", "#E4E4E8");
        let exported = item.clone();
        ui.on_action(save, move |ui, _| export(ui, &exported));
        let folder = with_icon(ui, "Folder", &["v-btn"], "folder", "#E4E4E8");
        let parent = item.file.parent().map(Path::to_path_buf).unwrap_or_default();
        ui.on_action(folder, move |_, _| open_folder(&parent));
        let delete = self.delete_button(ui, item.clone(), "Delete clip?");
        let glyph = icons::icon(ui, "trash", 14.0, Rgba::web("#FF8A8A"));
        ui.set_graphic(delete, Some(glyph));
        let top = ui.hbox(10.0, &[back, title, spacer, reset_trim, save_trim, share, save, folder, delete]);
        ui.set_alignment(top, Pos::CenterLeft);

        // the link, once there is one: copy it or send it to a friend
        let share_panel = ui.vbox(8.0, &[]);
        ui.add_class(share_panel, "card");
        ui.set_padding(share_panel, (12.0, 14.0, 12.0, 14.0));
        ui.set_shown(share_panel, false);
        let known = velo_core::media::clip_sharing::shared_url(item.meta.as_ref());
        let expires = item.meta.as_ref().and_then(|m| m.get("shareExpires")).and_then(Value::as_f64).map(|v| v as i64);
        if let Some(url) = &known {
            show_link(ui, share_panel, url, expires);
        }
        {
            let (player, item, known) = (player.clone(), item.clone(), known.clone());
            ui.on_action(share, move |ui, _| {
                if !plus {
                    ui.set_text(
                        status,
                        &format!("Share links are part of Velo+ - get it in the Store. Shared clips stay online for {} days.", clip_tools::DEFAULT_RETENTION_DAYS),
                    );
                    return;
                }
                let trimmed = player.trimmed();
                if !trimmed {
                    if let Some(url) = &known {
                        return show_link(ui, share_panel, url, expires);
                    }
                }
                ui.set_disable(share, true);
                let handle = Arc::new(Mutex::new(ui.handle()));
                let said = handle.clone();
                let (from, to) = if trimmed { (player.trim_from(), player.trim_to()) } else { (-1.0, -1.0) };
                app().net.clips.share(
                    item.file.clone(),
                    item.meta.clone(),
                    from,
                    to,
                    Arc::new(move |message: String| {
                        said.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
                            if ui.exists(status) {
                                ui.set_text(status, &message);
                            }
                        });
                    }),
                    move |shared| {
                        handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
                            if !ui.exists(share) {
                                return;
                            }
                            ui.set_disable(share, false);
                            if let Some(shared) = shared {
                                ui.set_clipboard_text(&shared.url);
                                ui.set_text(status, &format!("Link copied: {}", shared.url));
                                show_link(ui, share_panel, &shared.url, Some(shared.expires_at));
                            }
                        });
                    },
                );
            });
        }
        {
            let p = player.clone();
            player.on_trim_changed(move |ui| {
                let trimmed = p.trimmed();
                for b in [save_trim, reset_trim] {
                    ui.set_shown(b, trimmed);
                }
                ui.set_text(share, if !plus { "Share \u{b7} Velo+" } else if trimmed { "Share part" } else { "Share" });
            });
        }
        {
            let (player, item, view) = (player.clone(), item.clone(), self.clone());
            ui.on_action(save_trim, move |ui, _| {
                let Some(ffmpeg) = player_view::ffmpeg() else { return };
                let (from, to) = (player.trim_from(), player.trim_to());
                ui.set_disable(save_trim, true);
                ui.set_text(status, "Saving the trimmed part...");
                let (file, meta) = (item.file.clone(), item.meta.clone());
                let view = view.clone();
                widgets::background(
                    ui,
                    move || trim_pro(&ffmpeg, &file, meta, from, to),
                    move |ui, message: String| {
                        if !ui.exists(save_trim) {
                            return;
                        }
                        ui.set_disable(save_trim, false);
                        ui.set_text(status, &message);
                        toasts::show(ui, save_trim, "check", "#3DDC97", &message);
                        view.load(ui);
                    },
                );
            });
        }

        let mut body = player_node;
        ui.set_vgrow(player_node, Priority::Always);
        if let Some(recap) = item.meta.as_ref().and_then(|m| m.get("recap")) {
            ui.set_hgrow(player_node, Priority::Always);
            let panel = recap_panel(ui, recap);
            body = ui.hbox(14.0, &[player_node, panel]);
            ui.set_vgrow(body, Priority::Always);
        }
        let viewer = ui.vbox(12.0, &[top, share_panel, body, status]);
        let view = self.clone();
        ui.on_key_pressed(viewer, move |ui, e| {
            if e.key == KeyCode::Escape {
                e.consume();
                view.close_viewer(ui);
            }
        });
        self.set_page(ui, viewer);
        player.request_focus(ui);
    }
}

struct Playback {
    picture: NodeId,
    play: NodeId,
    seek: NodeId,
    time: NodeId,
    stage: NodeId,
    trim: Rc<Cell<Option<(i64, i64)>>>,
    position: Rc<Cell<f64>>,
}

fn show_link(ui: &mut Ui, panel: NodeId, url: &str, expires: Option<i64>) {
    let link = ui.text_field(url);
    ui.set_editable(link, false);
    ui.set_hgrow(link, Priority::Always);
    let copy = widgets::button(ui, "Copy link", &["v-btn", "v-primary"]);
    let glyph = icons::icon(ui, "copy", 14.0, Rgba::WHITE);
    ui.set_graphic(copy, Some(glyph));
    let text = url.to_string();
    ui.on_action(copy, move |ui, _| {
        ui.set_clipboard_text(&text);
        toasts::show(ui, copy, "check", "#3DDC97", "Link copied");
    });
    let mut friends = app().net.social.snapshot().map(|s| s.friends).unwrap_or_default();
    friends.sort_by_cached_key(|f| (!f.online, f.username.to_lowercase()));
    let names: Vec<String> = friends.iter().map(|f| format!("{}{}", f.username, if f.online { " (online)" } else { "" })).collect();
    let combo = ui.combo_box(&names.iter().map(String::as_str).collect::<Vec<_>>());
    ui.set_combo_prompt(combo, if friends.is_empty() { "Add friends to send it to them" } else { "Send to a friend" });
    let friend_pick = parts::choice(ui, if friends.is_empty() { "Add friends to send it to them" } else { "Send to a friend" }, combo);
    ui.set_disable(friend_pick, friends.is_empty());
    let send = widgets::button(ui, "Send", &["v-btn"]);
    let glyph = icons::icon(ui, "send", 14.0, Rgba::web("#E4E4E8"));
    ui.set_graphic(send, Some(glyph));
    ui.set_disable(send, true);
    ui.listen(combo, Prop::Value, move |ui, c| {
        let none = ui.combo_value(c).is_none();
        ui.set_disable(send, none);
    });
    let message = format!("Check out my clip: {url}");
    ui.on_action(send, move |ui, _| {
        let Some(picked) = ui.combo_value(combo) else { return };
        let Some(to) = names.iter().position(|n| **n == *picked).and_then(|i| friends.get(i)) else { return };
        let (uuid, name, message) = (to.uuid.clone(), to.username.clone(), message.clone());
        let social = app().net.social.clone();
        widgets::background(
            ui,
            move || social.send_message(&uuid, &message),
            move |ui, error| {
                if ui.exists(send) {
                    let said = error.map_or_else(|| format!("Sent to {name}"), |e| format!("Couldn't send: {e}"));
                    toasts::show(ui, send, "check", "#3DDC97", &said);
                }
            },
        );
    });
    let days = clip_tools::DEFAULT_RETENTION_DAYS;
    let note = match expires.filter(|e| *e > 0) {
        Some(until) => format!("Online until {} - shared clips are deleted after {days} days", date(until, "%-d %b %Y")),
        None => format!("Shared clips stay online for {days} days, then they're deleted"),
    };
    let note = widgets::label(ui, &note, &["v-small"]);
    let glyph = icons::icon(ui, "link", 16.0, Rgba::web("#A9A9B3"));
    let row = ui.hbox(10.0, &[glyph, link, copy, friend_pick, send]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.rebuild(panel, &[row, note]);
    ui.set_shown(panel, true);
}

/// Cuts `from..to` of a Clips Pro clip into a new one next to it; the message to show.
fn trim_pro(ffmpeg: &Path, file: &Path, meta: Option<Value>, from: f64, to: f64) -> String {
    let run = || -> anyhow::Result<()> {
        let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_secs());
        let name = file_name(file);
        let name = format!("{}-trim-{now}", name.strip_suffix(".mp4").unwrap_or(&name));
        let out = file.with_file_name(format!("{name}.mp4"));
        clip_tools::trim(ffmpeg, file, &out, from, to)?;
        clip_tools::thumbnail(ffmpeg, &out, (to - from) * 2.0 / 3.0, &out.with_file_name(format!("{name}.jpg")))?;
        let mut meta = meta.unwrap_or_else(|| Value::Object(Default::default()));
        if let Value::Object(map) = &mut meta {
            map.shift_remove("shareUrl");
            map.shift_remove("shareExpires");
            map.insert("seconds".into(), (to - from).into());
            map.insert("trimmedFrom".into(), file_name(file).into());
        }
        std::fs::write(out.with_file_name(format!("{name}.json")), serde_json::to_string(&meta)?)?;
        Ok(())
    };
    match run() {
        Ok(()) => format!("Saved the trimmed clip ({} s)", (to - from + 0.5).floor() as i64),
        Err(e) => {
            velo_core::log::warn(format!("Couldn't trim the clip: {e:#}"));
            format!("Couldn't trim: {e}")
        }
    }
}

fn recap_panel(ui: &mut Ui, recap: &Value) -> NodeId {
    let outcome = text(recap, "outcome");
    let (word, color) = match outcome.as_str() {
        "WON" => ("Victory", "#6FE39A"),
        "LOST" => ("Defeat", "#FF5555"),
        _ => ("Fight", "#FFC53D"),
    };
    let headline = ui.label(word);
    ui.set_style(headline, &format!("-fx-font-size: 18; -fx-font-weight: bold; -fx-text-fill: {color};"));
    let opponent = widgets::label(ui, &format!("vs {}", text(recap, "opponent")), &["v-small"]);
    let panel = ui.vbox(6.0, &[headline, opponent]);
    ui.add_class(panel, "settings-card");
    ui.set_pref_width(panel, 220.0);
    ui.set_min_width(panel, 220.0);
    let dealt = int(recap, "hitsDealt");
    let attacks = int(recap, "attacks");
    let reach = |key: &str| if number(recap, key) <= 0.0 { "-".to_string() } else { java_fixed(number(recap, key), 2) };
    let rows = [
        ("Duration", format!("{}s", tenths(number(recap, "durationMillis") / 1000.0))),
        ("Hits dealt", dealt.to_string()),
        ("Hits taken", int(recap, "hitsTaken").to_string()),
        ("Best combo", int(recap, "bestCombo").to_string()),
        ("Crits", int(recap, "crits").to_string()),
        ("Accuracy", if attacks <= 0 { "-".to_string() } else { format!("{}%", ((dealt as f32 * 100.0 / attacks as f32 + 0.5).floor() as i64).min(100)) }),
        ("Avg reach", reach("averageReach")),
        ("Max reach", reach("maxReach")),
        ("Damage dealt", format!("{} \u{2764}", tenths(number(recap, "damageDealt") / 2.0))),
        ("Damage taken", format!("{} \u{2764}", tenths(number(recap, "damageTaken") / 2.0))),
    ];
    for (key, value) in rows {
        let key = widgets::label(ui, key, &["v-small"]);
        let value = widgets::label(ui, &value, &["settings-row-label"]);
        let gap = ui.region();
        ui.set_hgrow(gap, Priority::Always);
        let row = ui.hbox(8.0, &[key, gap, value]);
        ui.add(panel, row);
    }
    panel
}

/// Writes frames `from..=to` as a new clip next to the original ("name-trim.avi", numbered if taken), with the first
/// kept frame as its thumbnail and the original's fight recap.
fn save_trimmed(file: &Path, clip: &mjpeg_avi::Clip, from: usize, to: usize) -> anyhow::Result<PathBuf> {
    let name = file_name(file);
    let base = name.strip_suffix(".avi").unwrap_or(&name).to_string();
    let mut target = file.with_file_name(format!("{base}-trim.avi"));
    let mut n = 2;
    while target.exists() {
        target = file.with_file_name(format!("{base}-trim{n}.avi"));
        n += 1;
    }
    let frames: Vec<Vec<u8>> = (from..=to.min(clip.len().saturating_sub(1))).map(|i| clip.frame(i)).collect::<Result<_, _>>()?;
    mjpeg_avi::write(&target, &frames, clip.fps, clip.width, clip.height)?;
    let new_name = file_name(&target);
    let new_base = new_name.strip_suffix(".avi").unwrap_or(&new_name);
    if let Some(first) = frames.first() {
        std::fs::write(target.with_file_name(format!("{new_base}.jpg")), first)?;
    }
    let meta = file.with_file_name(format!("{base}.json"));
    if meta.exists() {
        std::fs::copy(meta, target.with_file_name(format!("{new_base}.json")))?;
    }
    Ok(target)
}

fn export(ui: &mut Ui, item: &Item) {
    let mut chooser = FileChooser::new("").initial_file_name(&file_name(&item.file));
    if let Some(home) = std::env::var_os(if cfg!(windows) { "USERPROFILE" } else { "HOME" }) {
        chooser = chooser.initial_directory(PathBuf::from(home));
    }
    let file = item.file.clone();
    ui.show_save_dialog(chooser, move |ui, target| {
        let Some(target) = target else { return };
        if let Err(e) = std::fs::copy(&file, &target) {
            velo_core::log::warn(format!("Export failed: {e}"));
            error_dialog::show(ui, "Export failed", &e.to_string(), None, None);
        }
    });
}

fn remove(item: &Item) {
    let mut files = vec![item.file.clone()];
    if item.clip {
        files.push(sibling(&item.file, ".jpg"));
        files.push(sibling(&item.file, ".json"));
    }
    for file in files {
        if let Err(e) = std::fs::remove_file(&file) {
            if e.kind() != std::io::ErrorKind::NotFound {
                velo_core::log::warn(format!("Couldn't delete {}: {e}", item.file.display()));
                return;
            }
        }
    }
}

fn open_folder(folder: &Path) {
    let _ = std::fs::create_dir_all(folder);
    if let Err(e) = velo_system::open::open(&folder.to_string_lossy()) {
        velo_core::log::warn(format!("Couldn't open {}: {e}", folder.display()));
    }
}
