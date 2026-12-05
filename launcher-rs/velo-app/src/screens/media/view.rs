//! `ui/MediaView`: Clips & Screenshots from every profile in one gallery - clips play right here with scrubbing and
//! trimming, screenshots open full size; export, copy, open folder, share and delete from the viewer.

use super::player_view::{self, ClipPlayerView};
use crate::app::{app, App};
use crate::screens::{error_dialog, kit, skeleton_more};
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
    clips_tab: NodeId,
    filter: NodeId,
    hint: NodeId,
}

struct View {
    n: Cell<Option<Nodes>>,
    items: RefCell<Rc<Vec<Rc<Item>>>>,
    playback: Cell<Option<TimerId>>,
    pro: RefCell<Option<ClipPlayerView>>,
    /// Decoded thumbnails by file and modified time while the page is open: tabs and the profile filter show them again at once.
    thumbs: RefCell<std::collections::HashMap<(PathBuf, i64), Image>>,
}

pub fn show(app_: &Rc<App>, ui: &mut Ui) {
    app_.set_current_page(|app_, ui| show(app_, ui));
    app_.set_active_page(ui, "clips");
    let page = build(ui);
    app_.set_content(ui, page);
}

pub fn build(ui: &mut Ui) -> NodeId {
    let view = Rc::new(View { n: Cell::new(None), items: RefCell::default(), playback: Cell::new(None), pro: RefCell::default(), thumbs: RefCell::default() });
    let root = ui.stack(&[]);
    // leaving the page (another sidebar entry) must not leave a clip playing in the background
    let v = view.clone();
    ui.listen(root, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_none() {
            v.stop_playback(ui);
        }
    });

    let title = widgets::label(ui, "Clips & Screenshots", &["page-title"]);
    let group = ui.toggle_group();
    let clips_tab = ui.toggle_button("Clips");
    let screenshots_tab = ui.toggle_button("Screenshots");
    for tab in [clips_tab, screenshots_tab] {
        ui.set_toggle_group(tab, group);
        ui.add_class(tab, "glass-button");
    }
    ui.set_selected(clips_tab, true);
    for tab in [clips_tab, screenshots_tab] {
        let v = view.clone();
        ui.on_action(tab, move |ui, _| {
            // a toggle group here always keeps one selected
            ui.set_selected(tab, true);
            v.render(ui);
        });
    }
    let mut names = vec!["All profiles".to_string()];
    names.extend(data::instances(&app().env).iter().map(|i| data::name_of(i).to_string()));
    if screenshot_folder::use_minecraft_folder(&app().env) {
        names.push(MINECRAFT_FOLDER.to_string());
    }
    let filter = ui.combo_box(&names.iter().map(String::as_str).collect::<Vec<_>>());
    ui.set_combo_value(filter, "All profiles");
    let v = view.clone();
    ui.on_action(filter, move |ui, _| v.render(ui));
    let refresh = widgets::button(ui, "Refresh", &["glass-button"]);
    let v = view.clone();
    ui.on_action(refresh, move |ui, _| v.load(ui));
    let spacer = ui.region();
    ui.set_hgrow(spacer, Priority::Always);
    let top = ui.hbox(10.0, &[title, spacer, clips_tab, screenshots_tab, filter, refresh]);
    ui.set_alignment(top, Pos::CenterLeft);
    let hint = widgets::label(ui, "", &["settings-row-hint"]);
    ui.set_wrap_text(hint, true);

    let grid = ui.flow(14.0, 14.0, &[]);
    ui.set_padding(grid, (4.0, 4.0, 16.0, 4.0));
    let scroll = ui.scroll_pane(Some(grid));
    ui.set_fit_to_width(scroll, true);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let gallery = ui.vbox(12.0, &[top, hint, scroll]);
    ui.set_children(root, &[gallery]);
    view.n.set(Some(Nodes { root, gallery, grid, clips_tab, filter, hint }));
    view.load(ui);
    root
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
    if let Some((w, h)) = limit {
        picture = picture.resize(w, h, image::imageops::FilterType::Triangle);
    }
    let rgba = picture.to_rgba8();
    let argb = rgba.pixels().map(|p| u32::from(p[3]) << 24 | u32::from(p[0]) << 16 | u32::from(p[1]) << 8 | u32::from(p[2])).collect();
    Some((rgba.width() as usize, rgba.height() as usize, argb))
}

impl View {
    fn nodes(&self) -> Option<Nodes> {
        self.n.get()
    }

    fn load(self: &Rc<Self>, ui: &mut Ui) {
        let Some(n) = self.nodes() else { return };
        ui.set_text(n.hint, "Loading...");
        // the gallery's shape while the folders are read
        let skeleton = skeleton_more::grid(ui, 8, 232.0, 190.0);
        ui.rebuild(n.grid, &[skeleton]);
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
        let clips = ui.is_selected(n.clips_tab);
        let profile = ui.combo_value(n.filter);
        self.items
            .borrow()
            .iter()
            .filter(|i| i.clip == clips)
            .filter(|i| profile.as_deref().is_none_or(|p| p == "All profiles" || i.profile == p))
            .cloned()
            .collect()
    }

    fn render(self: &Rc<Self>, ui: &mut Ui) {
        let Some(n) = self.nodes() else { return };
        if !ui.exists(n.grid) {
            return;
        }
        let list = self.shown(ui);
        ui.rebuild(n.grid, &[]);
        let clips = ui.is_selected(n.clips_tab);
        if list.is_empty() {
            ui.set_text(
                n.hint,
                if clips {
                    "No clips yet. Turn on the Clips module in-game (R-Shift > Quality of Life) and press F8 to save the last 30 seconds, or let Fight Recap save your won fights automatically."
                } else {
                    "No screenshots yet - press F2 in-game."
                },
            );
            return;
        }
        ui.set_text(n.hint, &format!("{}{} - click one to open it.", list.len(), if clips { " clips" } else { " screenshots" }));
        for item in list {
            let tile = self.tile(ui, item);
            ui.add(n.grid, tile);
        }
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
        if let Some(image) = cached {
            ui.set_image(thumb, Some(image));
            skeleton_more::finish(ui, shimmer);
        } else if item.thumbnail.exists() {
            let path = item.thumbnail.clone();
            let key = (item.thumbnail.clone(), item.modified);
            let view = self.clone();
            widgets::background(
                ui,
                // two at a time, like Java's loader pool (one thread per tile decoded every screenshot of every profile at once)
                move || {
                    let _permit = Permit::take();
                    decode(&path, Some((464, 260)))
                },
                move |ui, picture| {
                    if let Some((w, h, argb)) = picture {
                        if let Some(image) = Image::from_argb(w, h, &argb) {
                            view.thumbs.borrow_mut().insert(key, image.clone());
                            if ui.exists(thumb) {
                                ui.set_image(thumb, Some(image));
                            }
                        }
                    }
                    if ui.exists(thumb) {
                        skeleton_more::finish(ui, shimmer);
                    }
                },
            );
        }
        let frame = ui.stack(&[shimmer, thumb]);
        ui.set_style(frame, "-fx-background-color: rgba(0,0,0,0.25); -fx-background-radius: 8;");
        ui.set_min_size(frame, 232.0, 130.0);
        ui.set_max_size(frame, 232.0, 130.0);
        widgets::round_clip(ui, frame, 232.0, 130.0, 16.0);
        if item.clip {
            let play = ui.label("\u{25b6}");
            ui.set_style(
                play,
                "-fx-text-fill: white; -fx-font-size: 20; -fx-background-color: rgba(0,0,0,0.55); -fx-background-radius: 30; -fx-padding: 6 12 6 14;",
            );
            let seconds = item.meta.as_ref().and_then(|m| m.get("seconds")).and_then(Value::as_f64);
            let length = ui.label(&seconds.map_or_else(|| "clip".to_string(), |s| format!("{}s", (s + 0.5).floor() as i64)));
            ui.set_style(length, "-fx-text-fill: white; -fx-background-color: rgba(0,0,0,0.7); -fx-background-radius: 4; -fx-padding: 1 5;");
            ui.set_child_alignment(length, Pos::BottomRight);
            ui.set_margin(length, 6.0);
            ui.add_all(frame, &[play, length]);
        }
        let name = widgets::label(ui, &label(&item), &["news-card-title"]);
        ui.set_max_width(name, 232.0);
        let meta = widgets::label(ui, &format!("{}  \u{b7}  {}", when(item.modified), item.profile), &["news-card-date"]);
        ui.set_max_width(meta, 232.0);
        let card = ui.vbox(6.0, &[frame, name, meta]);
        ui.add_class(card, "report-row");
        ui.set_padding(card, 8.0);
        let view = self.clone();
        ui.on_mouse_clicked(card, move |ui, _| view.open_viewer(ui, item.clone()));
        ui.set_style(card, "-fx-cursor: hand;");
        card
    }

    // ---- Viewer ----

    /// Shows `viewer` in place of the gallery (or of another viewer, which is thrown away).
    fn set_page(&self, ui: &mut Ui, page: NodeId) {
        let Some(n) = self.nodes() else { return };
        let old = ui.children(n.root);
        ui.set_children(n.root, &[page]);
        for node in old {
            if node != n.gallery && node != page {
                ui.dispose(node);
            }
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
        let title = widgets::label(ui, &label(item), &["page-title"]);
        let spacer = ui.region();
        ui.set_hgrow(spacer, Priority::Always);
        (back, title, spacer)
    }

    /// The red Delete button: asks, deletes, goes back and reloads.
    fn delete_button(self: &Rc<Self>, ui: &mut Ui, item: Rc<Item>, question: &'static str) -> NodeId {
        let delete = widgets::button(ui, "Delete", &["danger-ghost-button"]);
        let view = self.clone();
        ui.on_action(delete, move |ui, _| {
            let (view, item) = (view.clone(), item.clone());
            kit::confirm(ui, question, "This can't be undone.", move |ui| {
                remove(&item);
                view.close_viewer(ui);
                view.load(ui);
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
        let folder = widgets::button(ui, "Open folder", &["glass-button"]);
        let parent = item.file.parent().map(Path::to_path_buf).unwrap_or_default();
        ui.on_action(folder, move |_, _| open_folder(&parent));
        let save = widgets::button(ui, if item.clip { "Export clip" } else { "Save as..." }, &["glass-button"]);
        let exported = item.clone();
        ui.on_action(save, move |ui, _| export(ui, &exported));
        let delete = self.delete_button(ui, item.clone(), if item.clip { "Delete clip?" } else { "Delete screenshot?" });
        let top = ui.hbox(10.0, &[back, title, spacer, folder, save]);
        ui.set_alignment(top, Pos::CenterLeft);

        let picture = ui.image_view(None);
        ui.set_preserve_ratio(picture, true);
        ui.set_smooth(picture, true);
        let stage = ui.stack(&[picture]);
        ui.set_style(stage, "-fx-background-color: #0b0b0f; -fx-background-radius: 10;");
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
            let previous = widgets::button(ui, "\u{2190} Previous", &["glass-button"]);
            let next = widgets::button(ui, "Next \u{2192}", &["glass-button"]);
            let index = siblings.iter().position(|i| Rc::ptr_eq(i, &item)).map_or(-1, |i| i as i64);
            for (button, step) in [(previous, -1), (next, 1)] {
                let (view, siblings) = (self.clone(), siblings.clone());
                ui.on_action(button, move |ui, _| view.open_sibling(ui, &siblings, index + step));
            }
            let copy = widgets::button(ui, "Copy image", &["glass-button"]);
            let file = item.file.clone();
            ui.on_action(copy, move |ui, _| {
                if let Some(image) = Image::from_path(&file) {
                    ui.set_clipboard_image(&image);
                }
                ui.set_text(copy, "Copied");
            });
            let counter = widgets::label(ui, &format!("{} / {}  \u{b7}  {}", index + 1, siblings.len(), when(item.modified)), &["settings-row-hint"]);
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
        let play = widgets::button(ui, "Pause", &["primary-button"]);
        let seek = ui.slider(0.0, 1.0, 0.0);
        // the kept part while trimming, drawn behind the seek bar
        let kept = ui.region();
        ui.set_style(
            kept,
            "-fx-background-color: -velo-accent-soft; -fx-border-color: -velo-accent; -fx-border-width: 0 2 0 2; -fx-background-radius: 4; -fx-border-radius: 4;",
        );
        ui.set_managed(kept, false);
        ui.set_visible(kept, false);
        let seek_box = ui.pane(&[kept, seek]);
        ui.set_min_height(seek_box, 24.0);
        ui.set_pref_height(seek_box, 24.0);
        ui.set_pref_width(seek_box, 0.0);
        ui.set_hgrow(seek_box, Priority::Always);
        let time = widgets::label(ui, "0.0s", &["settings-row-hint"]);
        let trim_button = widgets::button(ui, "Trim", &["glass-button"]);
        let glyph = icons::icon(ui, "scissors", 14.0, Rgba::WHITE);
        ui.set_graphic(trim_button, Some(glyph));
        ui.set_disable(trim_button, true);
        ui.add_all(controls, &[play, seek_box, time, trim_button, delete]);

        let range = widgets::label(ui, "", &["t-mono"]);
        let set_in = widgets::button(ui, "Set start", &["ghost-button"]);
        let set_out = widgets::button(ui, "Set end", &["ghost-button"]);
        let save_copy = widgets::button(ui, "Save as new clip", &["primary-button"]);
        let cancel = widgets::button(ui, "Cancel", &["ghost-button"]);
        let trim_hint = widgets::label(ui, "Play or drag to a spot, then set start and end. Keys: I / O.", &["t-muted"]);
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
                ui.resize_relocate(kept, w * from as f64 / last, 2.0, (w * (to - from) as f64 / last).max(4.0), 20.0);
                let (a, b, length) = (from as f64 / clip.fps, to as f64 / clip.fps, (to - from + 1) as f64 / clip.fps);
                ui.set_text(range, &format!("{}s - {}s  ({}s)", tenths(a), tenths(b), tenths(length)));
            })
        };
        {
            let paint = paint.clone();
            ui.listen(seek_box, Prop::Width, move |ui, b| {
                let w = ui.width(b);
                ui.set_pref_width(seek, w);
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
        let status = widgets::label(ui, "Space play/pause \u{b7} \u{2190}/\u{2192} 5 s \u{b7} M mute \u{b7} drag the timeline's ends to trim", &["t-muted"]);
        let with_icon = |ui: &mut Ui, text: &str, class: &str, icon: &str, color: &str| {
            let b = widgets::button(ui, text, &[class]);
            let glyph = icons::icon(ui, icon, 14.0, Rgba::web(color));
            ui.set_graphic(b, Some(glyph));
            b
        };
        let save_trim = with_icon(ui, "Save trimmed", "primary-button", "scissors", "#FFFFFF");
        ui.set_shown(save_trim, false);
        let reset_trim = widgets::button(ui, "Reset", &["ghost-button"]);
        ui.set_shown(reset_trim, false);
        let p = player.clone();
        ui.on_action(reset_trim, move |ui, _| p.reset_trim(ui));
        let plus = app().net.store.is_plus_cached();
        let share = with_icon(ui, if plus { "Share" } else { "Share \u{b7} Velo+" }, if plus { "primary-button" } else { "glass-button" }, "share", "#FFFFFF");
        let save = with_icon(ui, "Export", "glass-button", "download", "#E4E4E8");
        let exported = item.clone();
        ui.on_action(save, move |ui, _| export(ui, &exported));
        let folder = with_icon(ui, "Folder", "glass-button", "folder", "#E4E4E8");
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
    let copy = widgets::button(ui, "Copy link", &["primary-button"]);
    let glyph = icons::icon(ui, "copy", 14.0, Rgba::WHITE);
    ui.set_graphic(copy, Some(glyph));
    let text = url.to_string();
    ui.on_action(copy, move |ui, _| {
        ui.set_clipboard_text(&text);
        toasts::show(ui, copy, "check", "#3DDC97", "Link copied");
    });
    let mut friends = app().net.social.snapshot().map(|s| s.friends).unwrap_or_default();
    friends.sort_by_cached_key(|f| (!f.online, f.username.to_lowercase()));
    let names: Vec<String> = friends.iter().map(|f| format!("{}{}", if f.online { "\u{25cf} " } else { "" }, f.username)).collect();
    let combo = ui.combo_box(&names.iter().map(String::as_str).collect::<Vec<_>>());
    ui.set_combo_prompt(combo, if friends.is_empty() { "Add friends to send it to them" } else { "Send to a friend..." });
    let send = widgets::button(ui, "Send", &["glass-button"]);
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
    let note = widgets::label(ui, &note, &["t-muted"]);
    let glyph = icons::icon(ui, "link", 16.0, Rgba::web("#A9A9B3"));
    let row = ui.hbox(10.0, &[glyph, link, copy, combo, send]);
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
    let opponent = widgets::label(ui, &format!("vs {}", text(recap, "opponent")), &["settings-row-hint"]);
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
        let key = widgets::label(ui, key, &["settings-row-hint"]);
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
