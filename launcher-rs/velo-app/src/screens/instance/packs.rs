//! One pack section of `ui/InstanceDetailView` (Mods / Resource packs / Shaders): the installed list with its rows, update
//! checks and `VersionDropdown`, the "Add" panel with Modrinth search and a drop zone, and the Velo+ Addons card.

use super::install::{self, InstallPlan, Refresh};
use super::selection::PackSelection;
use super::{chips, project_detail};
use crate::screens::{kit, rust_note};
use crate::screens::parts::{self, Kind as Button};
use crate::{data, res, skeleton, widgets};
use super::paging;
use std::cell::{Cell, RefCell};
use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};
use std::rc::Rc;
use std::time::Instant;
use velo_core::data::installed_assets::{self, InstalledAsset, Kind};
use velo_core::instance::Instance;
use velo_core::modrinth::{self, ProjectVersion, SearchHit};
use velo_system::rust_mode::{self, GapKind};
use velo_ui::prelude::*;

const DISABLED_SUFFIX: &str = ".disabled";
const LATEST_TTL_SECS: u64 = 600;

thread_local! {
    static LATEST_CACHE: RefCell<HashMap<String, (Option<ProjectVersion>, Instant)>> = RefCell::default();
    static AUTHORS: RefCell<HashMap<String, String>> = RefCell::default();
    /// per pack folder: the folder stamp its installed list last showed, the view (to know it is still alive) and its refresh
    static LIVE: RefCell<HashMap<PathBuf, (u64, Option<(NodeId, Refresh)>)>> = RefCell::default();
    /// per pack folder: the profile rail's count, recounted whenever the list is
    static COUNT_BADGES: RefCell<HashMap<PathBuf, Rc<dyn Fn(&mut Ui)>>> = RefCell::default();
}

/// What's in a folder right now (names, sizes, times; order-free): cheap enough to poll each second.
pub fn folder_stamp(folder: &Path) -> u64 {
    use std::hash::{Hash, Hasher};
    let Ok(dir) = std::fs::read_dir(folder) else { return 0 };
    dir.flatten().fold(1u64, |acc, e| {
        let mut h = std::collections::hash_map::DefaultHasher::new();
        e.file_name().hash(&mut h);
        if let Ok(m) = e.metadata() {
            m.len().hash(&mut h);
            m.modified().ok().hash(&mut h);
        }
        acc.wrapping_add(h.finish())
    })
}

/// The profile rail registers its count here: every list refresh recounts it.
pub fn on_folder_count(folder: PathBuf, recount: Rc<dyn Fn(&mut Ui)>) {
    COUNT_BADGES.with(|m| m.borrow_mut().insert(folder, recount));
}

/// The folder changed under the page (an add from elsewhere, a file dropped in by hand, the game): the installed list
/// refreshes unless it already shows exactly this.
pub fn folder_changed(ui: &mut Ui, folder: &Path, stamp: u64) {
    let live = LIVE.with(|m| m.borrow().get(folder).cloned());
    if let Some((seen, Some((node, refresh)))) = live {
        if seen != stamp && ui.exists(node) {
            refresh(ui);
        }
    }
}

fn list_shown(ui: &mut Ui, folder: &Path) {
    let stamp = folder_stamp(folder);
    LIVE.with(|m| m.borrow_mut().entry(folder.to_path_buf()).or_insert((0, None)).0 = stamp);
    if let Some(recount) = COUNT_BADGES.with(|m| m.borrow().get(folder).cloned()) {
        recount(ui);
    }
}

pub fn is_disabled(name: &str) -> bool {
    name.ends_with(DISABLED_SUFFIX)
}

/// The filename this file would have (and is recorded under) while enabled.
pub fn enabled_name(name: &str) -> String {
    name.strip_suffix(DISABLED_SUFFIX).unwrap_or(name).to_string()
}

/// Velo Client, Fabric API and the Addons jar are kept up to date by the launcher: never picked, toggled or deleted by hand.
fn is_managed_file(kind: Kind, name: &str) -> bool {
    kind == Kind::Mod && (name.starts_with("velo-client-") || name.starts_with("fabric-api-") || name.starts_with("velo-addons-"))
}

fn noun(kind: Kind) -> &'static str {
    match kind {
        Kind::Mod => "mods",
        Kind::ResourcePack => "resource packs",
        Kind::ShaderPack => "shader packs",
    }
}

fn singular(noun: &str) -> &str {
    noun.strip_suffix('s').unwrap_or(noun)
}

pub fn format_count(n: i64) -> String {
    if n >= 1_000_000 {
        format!("{}M", velo_core::files::java_fixed(n as f64 / 1_000_000.0, 1))
    } else if n >= 1000 {
        format!("{}K", velo_core::files::java_fixed(n as f64 / 1000.0, 1))
    } else {
        n.to_string()
    }
}

fn size_of(file: &Path) -> String {
    std::fs::metadata(file).map(|m| format!("{} MB", velo_core::files::java_fixed(m.len() as f64 / (1024.0 * 1024.0), 1))).unwrap_or_default()
}

pub fn text_color() -> Rgba {
    widgets::argb(crate::app::app().theme().text)
}

/// Decoded project icons kept by address, so a tab shown again has them at once.
const MAX_ICONS: usize = 400;

thread_local! {
    static ICONS: RefCell<HashMap<String, Image>> = RefCell::default();
    static BADGES: RefCell<HashMap<String, Vec<String>>> = RefCell::default();
}

/// `iconView(url, size)`: the logo until the project's own icon is there.
pub fn icon_view(ui: &mut Ui, url: Option<&str>, size: f64) -> NodeId {
    let view = ui.image_view(res::resource("logo.png", size, size));
    ui.set_fit_width(view, size);
    ui.set_fit_height(view, size);
    ui.set_preserve_ratio(view, true);
    let holder = ui.stack(&[view]);
    ui.set_pref_size(holder, size, size);
    ui.set_min_size(holder, size, size);
    ui.add_class(holder, "instance-icon-custom");
    if let Some(url) = url.filter(|u| !u.trim().is_empty()) {
        let (loader, url) = (crate::app::app().net.icons.clone(), url.to_string());
        if let Some(image) = ICONS.with(|i| i.borrow().get(&url).cloned()) {
            ui.set_image(view, Some(image));
            return holder;
        }
        let key = url.clone();
        let done = move |ui: &mut Ui, image: Option<Image>| {
            let Some(image) = image else { return };
            ICONS.with(|i| {
                let mut icons = i.borrow_mut();
                if icons.len() >= MAX_ICONS {
                    icons.clear();
                }
                icons.insert(key, image.clone());
            });
            if ui.exists(view) {
                ui.set_image(view, Some(image));
            }
        };
        // already downloaded: only the decoding is left, in list order; else each download on its own thread
        if let Some(bytes) = loader.cached(&url) {
            widgets::art_task(ui, move || Image::from_bytes(&bytes), done);
        } else {
            widgets::background(ui, move || loader.fetch(&url).and_then(|b| Image::from_bytes(&b)), done);
        }
    }
    holder
}

/// The small "BUILT IN" chip with the Velo logo; hovering says what Velo has instead.
pub fn builtin_badge(ui: &mut Ui, feature: Option<&str>) -> Option<NodeId> {
    let feature = feature?;
    let logo = ui.image_view(res::resource("logo.png", 12.0, 12.0));
    let badge = ui.label("BUILT IN");
    ui.set_graphic(badge, Some(logo));
    ui.set_graphic_text_gap(badge, 5.0);
    ui.add_class(badge, "builtin-badge");
    let tip = Tooltip::new(&format!("Velo already has {feature} - turn it on in game with Right Shift, no extra mod needed.")).show_delay(150);
    ui.install_tooltip(badge, tip);
    Some(badge)
}

fn builtin_hint(ui: &mut Ui, slug: Option<&str>, title: &str) -> Option<NodeId> {
    builtin_badge(ui, velo_core::data::builtins::feature_for(slug, Some(title)))
}

fn row_button(ui: &mut Ui, icon: &str, tip: &str, action: impl Fn(&mut Ui) + 'static) -> NodeId {
    let glyph = icons::icon(ui, icon, 16.0, Rgba::web("#a59ea3"));
    let button = ui.button("");
    ui.set_graphic(button, Some(glyph));
    ui.set_classes(button, &["button", "pk-act", "no-motion"]);
    widgets::tooltip(ui, button, tip);
    ui.on_action(button, move |ui, _| action(ui));
    button
}

/// What can be done with a row or card, side by side: the project on Modrinth, the file in its folder, and remove.
fn row_actions(ui: &mut Ui, file: &Path, project: Option<&str>, remove: Rc<dyn Fn(&mut Ui)>) -> NodeId {
    let actions = ui.hbox(0.0, &[]);
    if let Some(project) = project.map(str::to_string) {
        let open = row_button(ui, "globe", "Open on Modrinth", move |_| widgets::open_external(&format!("https://modrinth.com/project/{project}")));
        ui.add(actions, open);
    }
    let folder = file.parent().map(Path::to_path_buf);
    let show = row_button(ui, "folder", "Show the file", move |_| {
        if let Some(folder) = &folder {
            widgets::open_external(&folder.to_string_lossy());
        }
    });
    let trash = row_button(ui, "trash", "Remove", move |ui| remove(ui));
    ui.add_all(actions, &[show, trash]);
    ui.set_alignment(actions, Pos::CenterRight);
    ui.set_min_width(actions, USE_PREF_SIZE);
    ui.add_class(actions, "mod-actions");
    actions
}

/// The installed list as rows or as cards: one choice for mods, resource packs and shaders, kept between starts.
pub(super) fn grid_view() -> bool {
    std::fs::read_to_string(crate::app::app().env.config().join("pack-view")).is_ok_and(|v| v.trim() == "grid")
}

pub(super) fn set_grid_view(grid: bool) {
    let config = crate::app::app().env.config();
    let _ = std::fs::create_dir_all(&config).and_then(|()| std::fs::write(config.join("pack-view"), if grid { "grid" } else { "list" }));
}

const CARD_MIN: f64 = 220.0;
const CARD_GAP: f64 = 10.0;

/// The cards' container: as many columns as fit, all cards the same width.
pub fn card_flow(ui: &mut Ui, list: NodeId, min: f64) -> NodeId {
    let flow = ui.flow(CARD_GAP, CARD_GAP, &[]);
    let fit = move |ui: &mut Ui, _: NodeId| {
        let width = ui.width(list);
        if width <= 0.0 || !ui.exists(flow) {
            return;
        }
        let columns = ((width + CARD_GAP) / (min + CARD_GAP)).floor().max(1.0);
        let card = ((width - (columns - 1.0) * CARD_GAP) / columns).floor();
        ui.set_pref_wrap_length(flow, width);
        for node in ui.children(flow) {
            ui.set_min_width(node, card);
            ui.set_pref_width(node, card);
            ui.set_max_width(node, card);
        }
    };
    ui.listen(flow, Prop::Children, fit);
    ui.listen(flow, Prop::Width, fit);
    flow
}

/// What goes on a card: icon and switch, name, author; one foot with the version and the menu. What it does shows on
/// hover.
struct Card {
    icon: NodeId,
    title: NodeId,
    author: NodeId,
    toggle: Option<NodeId>,
    meta: NodeId,
    foot_left: Vec<NodeId>,
    foot_right: Vec<NodeId>,
}

/// Returns the card and its foot, where the check box goes.
fn card(ui: &mut Ui, c: Card) -> (NodeId, NodeId) {
    ui.set_classes(c.title, &["label", "mod-card-title"]);
    ui.set_min_width(c.title, 0.0);
    ui.set_text_overrun(c.title, Overrun::Ellipsis);
    let push = widgets::hspacer(ui);
    let head = ui.hbox(8.0, &[c.icon, push]);
    if let Some(toggle) = c.toggle {
        ui.add(head, toggle);
    }
    ui.set_alignment(head, Pos::TopLeft);
    let names = ui.vbox(2.0, &[c.title, c.author]);
    ui.set_alignment(c.meta, Pos::CenterLeft);
    ui.set_min_height(c.meta, 18.0);
    let foot = ui.hbox(6.0, &c.foot_left);
    let push = widgets::hspacer(ui);
    ui.add(foot, push);
    ui.add_all(foot, &c.foot_right);
    ui.set_alignment(foot, Pos::CenterLeft);
    ui.set_min_height(foot, 28.0);
    let body = ui.vbox(10.0, &[head, names, c.meta, foot]);
    let card = ui.stack(&[body]);
    ui.add_class(card, "mod-card");
    (card, foot)
}

/// The version in a column of its own, so the versions line up down the list. A download's bar takes its place.
fn version_column(ui: &mut Ui, chip: NodeId, newer: NodeId, update: NodeId, progress: NodeId) -> NodeId {
    let line = ui.hbox(6.0, &[chip, newer, update]);
    ui.set_alignment(line, Pos::CenterRight);
    ui.set_shown(newer, false);
    ui.listen(update, Prop::Visible, move |ui, button| {
        let waiting = ui.is_visible(button);
        ui.set_shown(newer, waiting);
    });
    ui.listen(progress, Prop::Visible, move |ui, bar| {
        let busy = ui.is_visible(bar);
        ui.set_visible(line, !busy);
    });
    // long version numbers are cut off with "..." instead of pushing the button under the toggle
    ui.set_min_width(line, 0.0);
    ui.set_min_width(chip, 0.0);
    ui.set_min_width(newer, 0.0);
    ui.set_min_width(update, USE_PREF_SIZE);
    let column = ui.stack(&[line, progress]);
    ui.set_child_alignment(progress, Pos::CenterRight);
    ui.set_min_width(column, VERSION_COLUMN);
    ui.set_pref_width(column, VERSION_COLUMN);
    ui.set_max_width(column, VERSION_COLUMN);
    column
}

const VERSION_COLUMN: f64 = 280.0;

/// "Update to X", shown once a newer version is known.
fn update_button(ui: &mut Ui) -> NodeId {
    let button = ui.button("");
    ui.set_classes(button, &["button", "pk-update", "no-motion"]);
    let glyph = icons::icon(ui, "download", 13.0, Rgba::web("#a59ea3"));
    ui.set_graphic(button, Some(glyph));
    ui.set_min_width(button, 0.0);
    ui.set_shown(button, false);
    button
}

/// What a card's mod does, on hover.
fn hint(ui: &mut Ui, card: NodeId, text: Option<&str>) {
    if let Some(text) = text.map(str::trim).filter(|t| !t.is_empty()) {
        let mut tip = Tooltip::new(text).show_delay(350);
        tip.wrap_text = true;
        tip.style = Some("-fx-max-width: 320px;".into());
        ui.install_tooltip(card, tip);
    }
}

/// "by someone  0.8 MB": the line under a card's name.
fn line_with_size(ui: &mut Ui, author: NodeId, file: &Path) -> NodeId {
    let weight = widgets::label(ui, &size_of(file), &["mod-stat"]);
    ui.set_min_width(weight, USE_PREF_SIZE);
    let line = ui.hbox(8.0, &[author, weight]);
    ui.set_alignment(line, Pos::CenterLeft);
    ui.set_min_width(line, 0.0);
    line
}

/// A project's numbers on Modrinth: downloads, followers, categories.
type Stats = (i64, i64);

thread_local! {
    static STATS: RefCell<HashMap<String, Stats>> = RefCell::default();
    /// cards waiting for their numbers
    static WAITING: RefCell<Vec<(String, NodeId)>> = RefCell::default();
}

fn stat(ui: &mut Ui, icon: &str, value: i64) -> NodeId {
    let glyph = icons::icon(ui, icon, 12.0, Rgba::web("#8F8B93"));
    let label = widgets::label(ui, &format_count(value), &["mod-stat"]);
    ui.set_graphic(label, Some(glyph));
    ui.set_graphic_text_gap(label, 5.0);
    ui.set_min_width(label, USE_PREF_SIZE);
    label
}

fn fill_stats(ui: &mut Ui, meta: NodeId, stats: &Stats) {
    let nodes = [stat(ui, "download", stats.0), stat(ui, "heart", stats.1)];
    for (i, node) in nodes.into_iter().enumerate() {
        ui.insert(meta, i, node);
    }
}

fn want_stats(ui: &mut Ui, meta: NodeId, project: &str) {
    match STATS.with(|s| s.borrow().get(project).cloned()) {
        Some(stats) => fill_stats(ui, meta, &stats),
        None => WAITING.with(|w| w.borrow_mut().push((project.to_string(), meta))),
    }
}

/// One request for every card that has no numbers yet.
fn fetch_stats(ui: &mut Ui) {
    let waiting = WAITING.with(|w| std::mem::take(&mut *w.borrow_mut()));
    if waiting.is_empty() {
        return;
    }
    let ids: Vec<String> = waiting.iter().map(|(p, _)| p.clone()).collect::<HashSet<_>>().into_iter().collect();
    widgets::background(
        ui,
        move || modrinth::projects(&ids).unwrap_or_default(),
        move |ui, projects| {
            for p in projects {
                STATS.with(|s| s.borrow_mut().insert(p.id.clone(), (p.downloads, p.followers)));
            }
            for (project, meta) in waiting {
                if let (true, Some(stats)) = (ui.exists(meta), STATS.with(|s| s.borrow().get(&project).cloned())) {
                    fill_stats(ui, meta, &stats);
                }
            }
        },
    );
}

type JarInfo = Option<(Option<String>, Option<String>, Option<String>, Option<Vec<u8>>)>;

thread_local! {
    static JAR_INFO: RefCell<HashMap<String, JarInfo>> = RefCell::default();
}

/// `then` with what the jar says: at once when it is known, else from the background.
fn with_jar_info(ui: &mut Ui, file: &Path, then: impl FnOnce(&mut Ui, JarInfo) + 'static) {
    let key = author_key(file);
    if let Some(known) = key.as_ref().and_then(|k| JAR_INFO.with(|m| m.borrow().get(k).cloned())) {
        return then(ui, known);
    }
    let path = file.to_path_buf();
    widgets::jar_task(ui, move || jar_card_info(&path), move |ui, info| {
        if let Some(key) = key {
            JAR_INFO.with(|m| m.borrow_mut().insert(key, info.clone()));
        }
        then(ui, info);
    });
}

/// The server rules a mod breaks, as badges in one box: what was found last shows at once, the jar is read again behind.
fn rule_badges(ui: &mut Ui, file: &Path, asset: &InstalledAsset) -> NodeId {
    let holder = ui.hbox(6.0, &[]);
    ui.set_alignment(holder, Pos::CenterLeft);
    let fill = move |ui: &mut Ui, rules: &[String]| {
        let badges: Vec<NodeId> = rules.iter().map(|rule| widgets::label(ui, rule, &["server-rule-badge"])).collect();
        ui.rebuild(holder, &badges);
        ui.set_shown(holder, !badges.is_empty());
    };
    let key = file.display().to_string();
    fill(ui, &BADGES.with(|b| b.borrow().get(&key).cloned()).unwrap_or_default());
    let (env, file, asset) = (crate::app::app().env.clone(), file.to_path_buf(), asset.clone());
    widgets::jar_task(ui, move || velo_core::data::server_profiles::badges_for(&env, &file, Some(&asset)), move |ui, rules| {
        if ui.exists(holder) && BADGES.with(|b| b.borrow().get(&key) != Some(&rules)) {
            fill(ui, &rules);
            BADGES.with(|b| b.borrow_mut().insert(key, rules));
        }
    });
    holder
}

/// What a jar says about itself (mods Modrinth doesn't know): name, description, version, icon.
fn jar_card_info(file: &Path) -> Option<(Option<String>, Option<String>, Option<String>, Option<Vec<u8>>)> {
    use std::io::Read;
    let mut zip = zip::ZipArchive::new(std::fs::File::open(file).ok()?).ok()?;
    let mut text = String::new();
    zip.by_name("fabric.mod.json").ok()?.read_to_string(&mut text).ok()?;
    let json = velo_core::modinfo::lenient_json(&text)?;
    let word = |key: &str| json.get(key).and_then(|v| v.as_str()).map(str::trim).filter(|v| !v.is_empty() && !v.contains("${")).map(str::to_string);
    let icon = word("icon").and_then(|path| {
        let entry = zip.by_name(&path).ok()?;
        let mut bytes = Vec::new();
        entry.take(2_000_000).read_to_end(&mut bytes).ok()?;
        Some(bytes)
    });
    Some((word("name"), word("description"), word("version"), icon))
}

fn show_node(ui: &mut Ui, n: NodeId, on: bool) {
    ui.set_shown(n, on);
}

/// What the section keeps while the installed list and the project page take turns.
struct Pack {
    instance: Instance,
    kind: Kind,
    folder: PathBuf,
    host: NodeId,
    container: NodeId,
    attempted: RefCell<HashSet<String>>,
    installed: RefCell<Option<(NodeId, Refresh)>>,
    adding: Cell<Option<NodeId>>,
}

/// `buildPackTab`.
pub fn build(ui: &mut Ui, instance: &Instance, kind: Kind, overlay_host: NodeId) -> NodeId {
    let app = crate::app::app();
    let folder = kind.folder(&app.env, data::id_of(instance));
    let container = ui.stack(&[]);
    let pack = Rc::new(Pack { instance: instance.clone(), kind, folder, host: overlay_host, container, attempted: RefCell::default(), installed: RefCell::new(None), adding: Cell::new(None) });

    // the installed view is built once and kept: actions only refresh its rows, so the list keeps its scroll position
    let view = installed_view(ui, &pack);
    let node = view.0;
    *pack.installed.borrow_mut() = Some(view);
    ui.set_children(container, &[node]);
    let installed_refresh: Refresh = {
        let pack = pack.clone();
        Rc::new(move |ui| {
            let view = pack.installed.borrow().clone();
            if let Some((_, refresh)) = view {
                refresh(ui);
            }
        })
    };
    LIVE.with(|m| m.borrow_mut().entry(pack.folder.clone()).or_insert((0, None)).1 = Some((container, installed_refresh.clone())));
    // files dragged anywhere onto the section land in its folder
    ui.on_drag_over(container, |_, e| {
        if !e.files.is_empty() {
            e.accept_transfer();
        }
        e.consume();
    });
    {
        let folder = pack.folder.clone();
        ui.on_drag_dropped(container, move |ui, e| {
            let done = copy_files(ui, &folder, &e.files);
            e.set_drop_completed(done);
            e.consume();
            installed_refresh(ui);
        });
    }
    ui.put_property(container, "velo.ownGlass", true);
    ui.set_min_width(container, 0.0);
    container
}

/// The search on Modrinth in place of the installed list.
fn open_add(ui: &mut Ui, pack: &Rc<Pack>) {
    let Some((list, refresh)) = pack.installed.borrow().clone() else { return };
    let page = match pack.adding.get().filter(|n| ui.exists(*n)) {
        Some(page) => page,
        None => {
            let installed: Refresh = refresh.clone();
            let page = add_panel(ui, pack, installed);
            ui.add(pack.container, page);
            pack.adding.set(Some(page));
            page
        }
    };
    ui.set_shown(list, false);
    ui.set_shown(page, true);
    crate::shell::motion::popover(ui, page);
}

fn close_add(ui: &mut Ui, pack: &Rc<Pack>) {
    let Some((list, refresh)) = pack.installed.borrow().clone() else { return };
    if let Some(page) = pack.adding.get().filter(|n| ui.exists(*n)) {
        ui.set_shown(page, false);
    }
    ui.set_shown(list, true);
    refresh(ui);
    crate::shell::motion::popover(ui, list);
}

/// Opens a project's page over the installed list; its back arrow takes the page away again, and the list is as it
/// was left (search, scroll, order).
fn open_detail(ui: &mut Ui, pack: &Rc<Pack>, project_id: String) {
    let Some((list, refresh)) = pack.installed.borrow().clone() else { return };
    let container = pack.container;
    let behind: Vec<NodeId> = ui.children(container).into_iter().filter(|n| ui.is_visible(*n)).collect();
    for node in &behind {
        ui.set_shown(*node, false);
    }
    let page = ui.stack(&[]);
    ui.add(container, page);
    let back: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| {
        ui.remove(container, page);
        ui.dispose(page);
        for node in &behind {
            ui.set_shown(*node, true);
        }
        refresh(ui);
        crate::shell::motion::popover(ui, *behind.first().unwrap_or(&list));
    });
    project_detail::show(ui, page, &pack.instance, pack.kind, pack.folder.clone(), project_id, back);
}

// ---- the "Add" panel ----

fn add_panel(ui: &mut Ui, pack: &Rc<Pack>, installed: Refresh) -> NodeId {
    let kind = pack.kind;
    let noun = match kind {
        Kind::Mod => "mods",
        Kind::ResourcePack => "resource packs",
        Kind::ShaderPack => "shaders",
    };
    let (search_box, search) = parts::search(ui, &format!("Search {noun} on Modrinth"), |_, _| {});
    ui.set_hgrow(search_box, Priority::Always);
    let results = ui.vbox(8.0, &[]);
    let scroll = ui.scroll_pane(Some(results));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let load: Rc<dyn Fn(&mut Ui, String)> = {
        let (row_pack, installed) = (pack.clone(), installed.clone());
        let list = Rc::new(paging::List {
            results,
            kind: kind.modrinth_project_type(),
            version: Some(data::version_of(&pack.instance).to_string()),
            size: 20,
            offline: false,
            loading: Box::new(|ui| skeleton::list(ui, 4)),
            message: Box::new(|ui, text| {
                let m = ui.label(text);
                ui.set_text_fill(m, text_color());
                m
            }),
            container: Box::new(move |ui| card_flow(ui, results, 360.0)),
            put: Box::new(move |ui, flow, hit, _| {
                let row = search_result_row(ui, &row_pack, hit, Some(installed.clone()));
                ui.add(flow, row);
            }),
            pages: Default::default(),
        });
        Rc::new(move |ui, query| paging::search(ui, &list, query))
    };
    // shortly after the last keystroke
    let debounce = ui.pause_transition(220.0);
    {
        let load = load.clone();
        ui.set_on_finished(debounce, move |ui| {
            let q = ui.get_text(search).trim().to_string();
            load(ui, q);
        });
        ui.listen(search, Prop::Text, move |ui, _| ui.play_from_start(debounce));
    }
    // drop zone: files dragged in land in this section's folder
    let what = if kind == Kind::Mod { ".jar files" } else { ".zip files" };
    let drop_text = widgets::label(ui, &format!("Drop {what} here, or click to choose files"), &["t-muted"]);
    let upload = icons::icon(ui, "upload", 18.0, Rgba::web("#C9C2C3"));
    let drop = ui.hbox(10.0, &[upload, drop_text]);
    ui.set_alignment(drop, Pos::Center);
    ui.add_class(drop, "add-drop");
    ui.set_min_height(drop, 42.0);
    ui.on_drag_over(drop, move |ui, e| {
        if !e.files.is_empty() {
            e.accept_transfer();
            if !ui.has_class(drop, "add-drop-hover") {
                ui.add_class(drop, "add-drop-hover");
            }
        }
        e.consume();
    });
    ui.add_event_handler(drop, EventType::DragExited, move |ui, _| ui.remove_class(drop, "add-drop-hover"));
    {
        let (folder, installed) = (pack.folder.clone(), installed.clone());
        ui.on_drag_dropped(drop, move |ui, e| {
            let done = copy_files(ui, &folder, &e.files);
            e.set_drop_completed(done);
            e.consume();
            installed(ui);
        });
    }
    {
        let (folder, installed) = (pack.folder.clone(), installed.clone());
        ui.on_mouse_clicked(drop, move |ui, _| {
            let chooser = FileChooser::new("Choose files to add");
            let (folder, installed) = (folder.clone(), installed.clone());
            ui.show_open_multiple_dialog(chooser, move |ui, files| {
                if files.is_empty() {
                    return;
                }
                copy_files(ui, &folder, &files);
                installed(ui);
            });
        });
    }
    let back = {
        let pack = pack.clone();
        parts::button_icon(ui, "chevron-left", "Installed", Button::Plain, move |ui| close_add(ui, &pack))
    };
    ui.add_class(back, "v-escape");
    let only = widgets::label(ui, &format!("Only what fits {}", data::version_of(&pack.instance)), &["pk-only"]);
    ui.set_min_width(only, USE_PREF_SIZE);
    let bar = ui.hbox(10.0, &[back, search_box, only]);
    ui.set_alignment(bar, Pos::CenterLeft);
    let panel = ui.vbox(10.0, &[bar, scroll, drop]);
    load(ui, String::new());
    panel
}

fn copy_files(ui: &mut Ui, folder: &Path, files: &[PathBuf]) -> bool {
    let mut done = false;
    for file in files {
        let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
        let copied = std::fs::create_dir_all(folder).and_then(|()| std::fs::copy(file, folder.join(&name)).map(|_| ()));
        match copied {
            Ok(()) => done = true,
            Err(e) => kit::inform(ui, AlertType::Error, &format!("Failed to add {name}"), Some(&format!("Failed to add {name}")), &e.to_string()),
        }
    }
    done
}

/// A Modrinth hit as a list row: icon, name + BUILT IN, "by author \u{b7} downloads", Add.
fn search_result_row(ui: &mut Ui, pack: &Rc<Pack>, hit: &SearchHit, installed: Option<Refresh>) -> NodeId {
    let icon = icon_view(ui, hit.icon_url.as_deref(), 38.0);
    let title = widgets::label(ui, &hit.title, &["t-strong"]);
    ui.set_min_width(title, 0.0);
    ui.set_text_overrun(title, Overrun::Ellipsis);
    let title_row = ui.hbox(8.0, &[title]);
    ui.set_alignment(title_row, Pos::CenterLeft);
    ui.set_min_width(title_row, 0.0);
    if let Some(b) = builtin_hint(ui, Some(&hit.slug), &hit.title) {
        ui.set_min_width(b, USE_PREF_SIZE);
        ui.add(title_row, b);
    }
    let by = widgets::label(ui, &if hit.author.trim().is_empty() { String::new() } else { format!("by {}", hit.author) }, &["mod-author"]);
    ui.set_min_width(by, 0.0);
    ui.set_text_overrun(by, Overrun::Ellipsis);
    let downloads = widgets::label(ui, &format_count(hit.downloads), &["mod-downloads"]);
    ui.set_min_width(downloads, USE_PREF_SIZE);
    let dot = widgets::label(ui, "\u{b7}", &["mod-downloads"]);
    let meta = ui.hbox(6.0, &[by, dot, downloads]);
    ui.set_alignment(meta, Pos::CenterLeft);
    ui.set_min_width(meta, 0.0);
    ui.install_tooltip(title_row, Tooltip::new(&hit.description));
    let about = widgets::label(ui, &hit.description, &["mod-card-text"]);
    ui.set_min_width(about, 0.0);
    ui.set_text_overrun(about, Overrun::Ellipsis);
    let text = ui.vbox(2.0, &[title_row, about, meta]);
    ui.set_min_width(text, 0.0);
    ui.set_hgrow(text, Priority::Always);
    let progress = ui.progress_bar(0.0);
    ui.set_pref_width(progress, 80.0);
    ui.set_shown(progress, false);
    // already in the profile (added here, installed by the launcher, or dropped in by hand): nothing to add
    let env = crate::app::app().env.clone();
    let have = installed_assets::load_all(&env, data::id_of(&pack.instance), pack.kind).iter().any(|a| a.project_id.as_deref() == Some(hit.project_id.as_str()))
        || pack.kind == Kind::Mod && has_mod(&pack.folder, &hit.slug);
    let add = ui.button(if have { "Installed" } else { "Add" });
    ui.add_classes(add, &[if have { "button-sm" } else { "glass-button" }, "button-sm"]);
    ui.set_min_width(add, 76.0);
    ui.set_disable(add, have);
    if !have {
        wire_install(ui, pack, hit, add, progress, "Added", installed);
    }
    let row = ui.hbox(12.0, &[icon, text, progress, add]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "pk-hit");
    {
        let (p, id) = (pack.clone(), hit.project_id.clone());
        super::project_detail::opens_page(ui, row, Rc::new(move |ui| open_detail(ui, &p, id.clone())));
    }
    row
}

/// `PerformanceModsInstaller.hasMod`: a jar of this project's slug is in the folder.
fn has_mod(folder: &Path, slug: &str) -> bool {
    let slug = slug.to_lowercase();
    std::fs::read_dir(folder).is_ok_and(|d| d.flatten().any(|e| {
        let n = e.file_name().to_string_lossy().to_lowercase();
        n.ends_with(".jar") && n.starts_with(&slug)
    }))
}

/// Install button behaviour for a Modrinth hit: load versions, pick one (with dependencies), install, then flip the label.
fn wire_install(ui: &mut Ui, pack: &Rc<Pack>, hit: &SearchHit, button: NodeId, progress: NodeId, done_text: &'static str, after: Option<Refresh>) {
    let (pack, hit) = (pack.clone(), hit.clone());
    ui.on_action(button, move |ui, _| {
        ui.set_disable(button, true);
        let (project, mc, kind_name) = (hit.project_id.clone(), data::version_of(&pack.instance).to_string(), pack.kind.modrinth_project_type());
        let (pack, hit, after) = (pack.clone(), hit.clone(), after.clone());
        widgets::background(
            ui,
            move || modrinth::versions(&project, Some(&mc), kind_name, "fabric").map_err(|e| e.to_string()),
            move |ui, result| {
                let versions = match result {
                    Ok(v) => v,
                    Err(e) => {
                        ui.set_disable(button, false);
                        kit::inform(ui, AlertType::Error, "Couldn't load versions", Some("Couldn't load versions"), &e);
                        return;
                    }
                };
                if versions.is_empty() {
                    ui.set_disable(button, false);
                    let why = format!(
                        "{} has no version published{}",
                        hit.title,
                        if pack.kind.modrinth_project_type() == "mod" { format!(" for Minecraft {} on Fabric.", data::version_of(&pack.instance)) } else { " at all.".into() }
                    );
                    kit::inform(ui, AlertType::Error, "No compatible version", Some("No compatible version"), &why);
                    return;
                }
                // stay on the results after installing: just flip this row's own button once it is done
                let (pack2, after) = (pack.clone(), after.clone());
                let confirm: Rc<dyn Fn(&mut Ui, InstallPlan)> = Rc::new(move |ui, plan| {
                    let after = after.clone();
                    let done: Refresh = Rc::new(move |ui| {
                        ui.set_text(button, done_text);
                        ui.set_disable(button, true);
                        if let Some(a) = &after {
                            a(ui);
                        }
                    });
                    install::install_with_dependencies(ui, &pack2.instance, pack2.kind, pack2.folder.clone(), plan, None, progress, done);
                });
                install::show_version_picker(ui, pack.host, &pack.instance, &hit.title, versions, None, None, confirm);
            },
        );
    });
}

// ---- the installed view ----

struct Updates {
    pending: RefCell<Vec<(String, InstalledAsset, ProjectVersion)>>,
    on_change: RefCell<Option<Rc<dyn Fn(&mut Ui)>>>,
    /// file names in the order they were first shown
    order: RefCell<Vec<String>>,
}

impl Updates {
    fn changed(&self, ui: &mut Ui) {
        let f = self.on_change.borrow().clone();
        if let Some(f) = f {
            f(ui);
        }
    }
}

fn installed_view(ui: &mut Ui, pack: &Rc<Pack>) -> (NodeId, Refresh) {
    let kind = pack.kind;
    let noun = noun(kind);
    let installed_list = ui.vbox(0.0, &[]);
    ui.add_class(installed_list, "mod-list");
    ui.set_spacing(installed_list, 4.0);
    let scroll = ui.scroll_pane(Some(installed_list));
    ui.set_fit_to_width(scroll, true);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let count = widgets::label(ui, "", &["pack-count"]);
    let who = if kind == Kind::Mod { " or an author" } else { "" };
    let (filter_box, filter) = parts::search(ui, &format!("Search your {noun}{who}"), |_, _| {});
    let updates = Rc::new(Updates { pending: RefCell::default(), on_change: RefCell::new(None), order: RefCell::default() });
    let selection = PackSelection::new(ui, &pack.instance, kind, &pack.folder, noun);
    let update_all = ui.button("");
    ui.set_shown(update_all, false);
    let bulk_progress = ui.progress_bar(0.0);
    ui.set_pref_width(bulk_progress, 120.0);
    ui.set_shown(bulk_progress, false);

    let refresh_cell: Rc<RefCell<Option<Refresh>>> = Rc::default();
    let refresh: Refresh = {
        let (pack, updates, selection, cell) = (pack.clone(), updates.clone(), selection.clone(), refresh_cell.clone());
        Rc::new(move |ui| {
            // keep the exact pixel offset: rows are rebuilt, the viewport shouldn't move
            let content_h = ui.height(installed_list);
            let viewport = ui.viewport_bounds(scroll).h;
            let offset = ui.vvalue(scroll) * (content_h - viewport).max(0.0);
            updates.pending.borrow_mut().clear();
            updates.changed(ui);
            let refresh = cell.borrow().clone().unwrap_or_else(|| Rc::new(|_| {}));
            let query = ui.get_text(filter);
            refresh_installed_list(ui, &pack, installed_list, refresh, &query, &updates, count, &selection);
            if offset > 0.0 {
                restore_scroll(ui, scroll, installed_list, offset);
            }
        })
    };
    *refresh_cell.borrow_mut() = Some(refresh.clone());

    {
        let updates_too = updates.clone();
        *updates.on_change.borrow_mut() = Some(Rc::new(move |ui| {
            let pending = updates_too.pending.borrow();
            let n = pending.len();
            let names: Vec<String> = pending.iter().map(|(_, a, _)| a.title.clone().or_else(|| a.filename.clone()).unwrap_or_default()).collect();
            drop(pending);
            ui.set_text(update_all, &if n == 1 { "Update all (1)".to_string() } else { format!("Update all ({n})") });
            ui.set_shown(update_all, n > 0);
            ui.install_tooltip(update_all, Tooltip::new(&names.join("\n")));
        }));
    }
    {
        let (pack, updates, refresh) = (pack.clone(), updates.clone(), refresh.clone());
        ui.on_action(update_all, move |ui, _| {
            let todo: Vec<(InstalledAsset, ProjectVersion)> = updates.pending.borrow().iter().map(|(_, a, v)| (a.clone(), v.clone())).collect();
            if todo.is_empty() {
                return;
            }
            ui.set_disable(update_all, true);
            show_node(ui, bulk_progress, true);
            let env = crate::app::app().env.clone();
            let (id, kind, folder) = (data::id_of(&pack.instance).to_string(), pack.kind, pack.folder.clone());
            let mc = data::version_of(&pack.instance).to_string();
            let handle = std::sync::Mutex::new(ui.handle());
            let refresh = refresh.clone();
            widgets::background(
                ui,
                move || {
                    let total = todo.len();
                    for (i, (asset, newest)) in todo.iter().enumerate() {
                        let label = format!("Updating {} of {total}", i + 1);
                        handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| ui.set_text(update_all, &label));
                        let sink = |fraction: f64| {
                            let value = (i as f64 + fraction) / total as f64;
                            handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| ui.set_progress(bulk_progress, value));
                        };
                        install::download_and_record_alert(&env, &id, kind, &folder, newest, asset.filename.as_deref(), &sink);
                        // what was just installed is the newest one: the refresh needn't ask Modrinth again
                        let key = cache_key(&id, &mc, kind, asset.project_id.as_deref().unwrap_or(""), Some(&newest.id));
                        let newest = newest.clone();
                        handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |_| {
                            LATEST_CACHE.with(|c| c.borrow_mut().insert(key, (Some(newest), Instant::now())));
                        });
                    }
                },
                move |ui, ()| {
                    show_node(ui, bulk_progress, false);
                    ui.set_disable(update_all, false);
                    refresh(ui);
                },
            );
        });
    }

    {
        let refresh = refresh.clone();
        ui.listen(filter, Prop::Text, move |ui, _| refresh(ui));
    }
    // list or grid
    let view_switch = {
        let buttons = [("list", "List", false), ("grid", "Grid", true)].map(|(icon, tip, grid)| {
            let glyph = icons::icon(ui, icon, 16.0, Rgba::web("#E4E4E8"));
            let button = ui.button("");
            ui.set_graphic(button, Some(glyph));
            ui.set_classes(button, &["button", "view-button", "no-motion"]);
            ui.toggle_class(button, "view-on", grid_view() == grid);
            widgets::tooltip(ui, button, tip);
            button
        });
        for (i, button) in buttons.into_iter().enumerate() {
            let refresh = refresh.clone();
            ui.on_action(button, move |ui, _| {
                set_grid_view(i == 1);
                for (j, other) in buttons.into_iter().enumerate() {
                    ui.toggle_class(other, "view-on", i == j);
                }
                refresh(ui);
            });
        }
        let holder = ui.hbox(2.0, &buttons);
        ui.add_class(holder, "view-switch");
        ui.set_max_height(holder, USE_PREF_SIZE);
        ui.set_min_width(holder, USE_PREF_SIZE);
        holder
    };
    let add = {
        let pack = pack.clone();
        parts::button_icon(ui, "plus", &format!("Add {noun}"), Button::Plain, move |ui| open_add(ui, &pack))
    };
    ui.set_min_width(update_all, USE_PREF_SIZE);
    ui.set_min_width(filter_box, 130.0);
    ui.set_hgrow(filter_box, Priority::Always);
    ui.set_classes(update_all, &["button", "v-btn", "pk-update-all"]);
    let glyph = icons::icon(ui, "download", 15.0, Rgba::web("#f5f1f0"));
    ui.set_graphic(update_all, Some(glyph));
    let toolbar = ui.hbox(8.0, &[filter_box, bulk_progress, update_all, add, view_switch]);
    ui.add(toolbar, selection.mode_button);
    ui.set_min_width(selection.mode_button, USE_PREF_SIZE);
    ui.set_alignment(toolbar, Pos::CenterLeft);
    ui.add_class(toolbar, "pack-toolbar");
    let root = ui.vbox(12.0, &[toolbar]);
    if kind == Kind::Mod {
        let card = super::addons_card::build(ui, &pack.instance, refresh.clone());
        ui.add(root, card);
    }
    ui.add(root, scroll);
    // searching for something you don't have: no empty installed list taking the space
    {
        let sync = move |ui: &mut Ui, _: NodeId| {
            let empty = ui.children(installed_list).is_empty();
            ui.set_shown(scroll, !empty);
        };
        ui.listen(installed_list, Prop::Children, sync);
    }
    selection.set_refresh(refresh.clone());
    refresh(ui);
    let layered = ui.stack(&[root, selection.bar()]);
    ui.set_child_alignment(selection.bar(), Pos::BottomCenter);
    ui.set_margin(selection.bar(), (0.0, 0.0, 14.0, 0.0));
    selection.install_keys(ui, layered);
    (layered, refresh)
}

/// Per installed build: what counts as an update depends on it (a pack never goes back to an older build).
fn cache_key(id: &str, mc: &str, kind: Kind, project: &str, installed: Option<&str>) -> String {
    format!("{id}|{mc}|{kind:?}|{project}|{}", installed.unwrap_or(""))
}

/// Re-applies a pixel scroll offset once the rebuilt rows have been laid out.
fn restore_scroll(ui: &mut Ui, scroll: NodeId, content: NodeId, offset: f64) {
    let apply = move |ui: &mut Ui| {
        if !ui.exists(scroll) {
            return;
        }
        let range = ui.height(content) - ui.viewport_bounds(scroll).h;
        if range > 0.0 {
            ui.set_vvalue(scroll, (offset / range).min(1.0));
        }
    };
    apply(ui);
    // rows arrive over a few frames: follow the growing list until the offset is reachable
    let follow = ui.listen(content, Prop::Height, move |ui, _| apply(ui));
    widgets::later(ui, 2000.0, move |ui| ui.unlisten(content, follow));
    ui.run_later(apply);
}

#[allow(clippy::too_many_arguments)]
fn refresh_installed_list(ui: &mut Ui, pack: &Rc<Pack>, list: NodeId, refresh: Refresh, filter_text: &str, updates: &Rc<Updates>, count: NodeId, selection: &PackSelection) {
    let (kind, folder, instance) = (pack.kind, &pack.folder, &pack.instance);
    let env = crate::app::app().env.clone();
    ui.rebuild(list, &[]);
    selection.begin_rows();
    let _ = std::fs::create_dir_all(folder);
    let mut files: Vec<PathBuf> = match std::fs::read_dir(folder) {
        Ok(d) => d.flatten().map(|e| e.path()).filter(|p| p.is_file()).collect(),
        Err(e) => {
            let l = ui.label(&format!("Couldn't read folder: {e}"));
            ui.set_text_fill(l, text_color());
            ui.add(list, l);
            return;
        }
    };
    let name_of = |p: &PathBuf| p.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    let before = updates.order.borrow().clone();
    // first time: switched-off ones at the end. Later: where they were, new ones after them.
    files.sort_by_key(|p| {
        let name = name_of(p);
        let plain = enabled_name(&name);
        (before.iter().position(|n| *n == plain).unwrap_or(usize::MAX), is_disabled(&name), plain.to_lowercase())
    });
    *updates.order.borrow_mut() = files.iter().map(|p| enabled_name(&name_of(p))).collect();
    let noun = noun(kind);
    ui.set_text(count, &format!("{} {}", files.len(), if files.len() == 1 { singular(noun) } else { noun }));
    list_shown(ui, folder);
    if files.is_empty() {
        let empty = widgets::label(ui, &format!("Nothing installed yet. \"Add {noun}\" searches Modrinth, and files you downloaded can be dropped here."), &["empty-state"]);
        ui.set_wrap_text(empty, true);
        ui.add(list, empty);
        return;
    }
    let known = installed_assets::as_map(installed_assets::load_all(&env, data::id_of(instance), kind));
    // flagged when the next start of this profile is in Rust mode
    let rust = match kind {
        Kind::Mod => Some(GapKind::Mod),
        Kind::ShaderPack => Some(GapKind::ShaderPack),
        Kind::ResourcePack => None,
    }
    .filter(|_| rust_mode::wanted(&env, instance).is_some());
    // a profile that starts in Java anyway has its shaders
    let rust = rust.filter(|k| *k == GapKind::Mod || !rust_mode::needs_java(&env, instance));
    let needle = filter_text.trim().to_lowercase();
    type Make = Box<dyn FnOnce(&mut Ui)>;
    let mut rows: Vec<Make> = Vec::new();
    let mut unknown_files = Vec::new();
    let cards = grid_view().then(|| card_flow(ui, list, CARD_MIN));
        if let Some(flow) = cards {
        ui.add(list, flow);
    }
    for file in files {
        let file_name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
        let disabled = is_disabled(&file_name);
        let rust = rust.filter(|k| {
            let suffix = if *k == GapKind::Mod { ".jar" } else { ".zip" };
            file_name.ends_with(suffix) && (*k != GapKind::Mod || rust_mode::keeps_java(&velo_core::modinfo::read_jar(&file)))
        });
        let asset = known.get(&enabled_name(&file_name)).cloned();
        if asset.is_none() {
            unknown_files.push(file.clone());
        }
        if !needle.is_empty() {
            let hay = format!("{}{file_name}", asset.as_ref().map(|a| format!("{} ", a.title.clone().unwrap_or_default())).unwrap_or_default()).to_lowercase();
            if !hay.contains(&needle) && !cached_author(&file).to_lowercase().contains(&needle) {
                continue;
            }
        }
        let (pack, refresh, updates, selection) = (pack.clone(), refresh.clone(), updates.clone(), selection.clone());
        match asset {
            Some(asset) => rows.push(Box::new(move |ui| {
                let project = asset.project_id.clone();
                let (row, holder) = known_row(ui, &pack, &file, disabled, &asset, refresh, &updates, cards.is_some(), rust);
                let open = project.map(|id| {
                    let pack = pack.clone();
                    Rc::new(move |ui: &mut Ui| open_detail(ui, &pack, id.clone())) as Rc<dyn Fn(&mut Ui)>
                });
                if cards.is_some() {
                    selection.decorate_card(ui, row, holder, &file, true, open);
                } else {
                    selection.decorate(ui, row, &file, true, open);
                }
                ui.add(cards.unwrap_or(list), row);
            })),
            None => rows.push(Box::new(move |ui| {
                let (row, holder) = unknown_row(ui, &pack, &file, disabled, refresh, cards.is_some(), rust);
                let selectable = !is_managed_file(pack.kind, &enabled_name(&file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default()));
                if cards.is_some() {
                    selection.decorate_card(ui, row, holder, &file, selectable, None);
                } else {
                    selection.decorate(ui, row, &file, selectable, None);
                }
                ui.add(cards.unwrap_or(list), row);
            })),
        }
    }
    {
        let selection = selection.clone();
        rows.push(Box::new(move |ui| {
            selection.end_rows(ui);
            fetch_stats(ui);
        }));
    }
    add_rows_in_batches(ui, list, rows);
    auto_identify(ui, pack, unknown_files, refresh_of(pack, list, updates));
}

fn refresh_of(pack: &Rc<Pack>, _list: NodeId, _updates: &Rc<Updates>) -> Refresh {
    let pack = pack.clone();
    Rc::new(move |ui| {
        let view = pack.installed.borrow().clone();
        if let Some((_, refresh)) = view {
            refresh(ui);
        }
    })
}

thread_local! {
    static ROWS_GENERATION: Cell<u64> = const { Cell::new(0) };
}

/// The first screenful of rows now and the rest over the next frames; a newer refresh cancels an older one.
fn add_rows_in_batches(ui: &mut Ui, list: NodeId, rows: Vec<Box<dyn FnOnce(&mut Ui)>>) {
    let generation = ROWS_GENERATION.with(|g| {
        g.set(g.get() + 1);
        g.get()
    });
    let mut rows = rows.into_iter();
    // about what fits the window
    for row in rows.by_ref().take(12) {
        row(ui);
    }
    let rest: Rc<RefCell<std::vec::IntoIter<Box<dyn FnOnce(&mut Ui)>>>> = Rc::new(RefCell::new(rows.collect::<Vec<_>>().into_iter()));
    if rest.borrow().len() == 0 {
        return;
    }
    fn step(ui: &mut Ui, list: NodeId, generation: u64, rest: Rc<RefCell<std::vec::IntoIter<Box<dyn FnOnce(&mut Ui)>>>>) {
        if ROWS_GENERATION.with(Cell::get) != generation || !ui.exists(list) {
            return;
        }
        let start = Instant::now();
        // ~8 ms of row building per frame keeps scrolling and animations smooth
        loop {
            let next = rest.borrow_mut().next();
            match next {
                Some(row) => row(ui),
                None => return,
            }
            if start.elapsed().as_millis() >= 8 {
                break;
            }
        }
        ui.run_later(move |ui| step(ui, list, generation, rest));
    }
    ui.run_later(move |ui| step(ui, list, generation, rest));
}

/// `clearReadOnly`: files copied over from other launchers are sometimes read-only on Windows, which stops a delete.
fn clear_read_only(file: &Path) {
    #[cfg(windows)]
    if let Ok(meta) = std::fs::metadata(file) {
        let mut permissions = meta.permissions();
        if permissions.readonly() {
            permissions.set_readonly(false);
            let _ = std::fs::set_permissions(file, permissions);
        }
    }
    #[cfg(not(windows))]
    let _ = file;
}

fn set_file_enabled(ui: &mut Ui, pack: &Rc<Pack>, file: &Path, enable: bool, refresh: &Refresh) {
    let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    let target = if enable { enabled_name(&name) } else if is_disabled(&name) { name.clone() } else { format!("{name}{DISABLED_SUFFIX}") };
    if target != name {
        clear_read_only(file);
        if let Err(e) = std::fs::rename(file, file.with_file_name(&target)) {
            explain_file_problem(ui, &pack.instance, file, if enable { "turn on" } else { "turn off" }, &e);
        }
    }
    refresh(ui);
}

fn enabled_toggle(ui: &mut Ui, pack: &Rc<Pack>, file: &Path, disabled: bool, refresh: Refresh) -> NodeId {
    let (pack, file) = (pack.clone(), file.to_path_buf());
    let toggle = parts::toggle(ui, !disabled, move |ui, on| {
        // after the switch has moved: the rebuild takes the row (and the switch) away
        let (pack, file, refresh) = (pack.clone(), file.clone(), refresh.clone());
        widgets::later(ui, 160.0, move |ui| set_file_enabled(ui, &pack, &file, on, &refresh));
    });
    ui.set_max_size(toggle, USE_PREF_SIZE, USE_PREF_SIZE);
    widgets::tooltip(ui, toggle, if disabled { "Disabled - click to enable" } else { "Enabled - click to disable without removing it" });
    toggle
}

/// Deletes a mod/pack file, saying why when it can't.
pub fn delete_file(ui: &mut Ui, instance: &Instance, file: &Path) -> bool {
    clear_read_only(file);
    match std::fs::remove_file(file) {
        Ok(()) => {
            forget_shader_selection(file);
            true
        }
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => {
            forget_shader_selection(file);
            true
        }
        Err(e) => {
            explain_file_problem(ui, instance, file, "remove", &e);
            false
        }
    }
}

/// The game's Video Settings > Shader Packs remembers one pack per profile (`<profile>/config/velo-shaderpack.json`,
/// `{"pack": "<file name>"}`): removing that pack here sets it back to Off, so the game never looks for it.
fn forget_shader_selection(file: &Path) {
    let (Some(folder), Some(name)) = (file.parent(), file.file_name().map(|n| n.to_string_lossy().into_owned())) else { return };
    if folder.file_name().is_none_or(|f| f != "shaderpacks") {
        return;
    }
    let Some(profile) = folder.parent() else { return };
    let saved = profile.join("config").join("velo-shaderpack.json");
    let Ok(text) = std::fs::read_to_string(&saved) else { return };
    let selected = serde_json::from_str::<serde_json::Value>(&text).ok().and_then(|v| v.get("pack").and_then(|p| p.as_str()).map(str::to_string));
    if selected.as_deref() == Some(name.as_str()) || selected.as_deref() == Some(enabled_name(&name).as_str()) {
        let _ = std::fs::write(&saved, r#"{"pack":""}"#);
    }
}

fn explain_file_problem(ui: &mut Ui, instance: &Instance, file: &Path, what: &str, e: &std::io::Error) {
    velo_system::log::warn(format!("Couldn't {what} {}", file.display()), Some(e));
    let running = velo_system::running::count_running(data::id_of(instance)) > 0;
    let message = e.to_string();
    let why = if running {
        "The game is still running with this profile and has the file open - close Minecraft and try again.".to_string()
    } else if e.kind() == std::io::ErrorKind::PermissionDenied || message.contains("used by another process") {
        "Another program has the file open (often a running game or an antivirus scan) - close Minecraft and try again.".to_string()
    } else {
        format!("Windows refused it: {message}")
    };
    let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Warning);
    dialog.header_text = Some(format!("Couldn't {what} {name}"));
    dialog.content_text = Some(why);
    ui.show_alert(crate::app::app().shell().win, dialog, |_, _| {});
}

#[allow(clippy::too_many_arguments)]
fn known_row(ui: &mut Ui, pack: &Rc<Pack>, file: &Path, disabled: bool, asset: &InstalledAsset, refresh: Refresh, updates: &Rc<Updates>, grid: bool, rust: Option<GapKind>) -> (NodeId, NodeId) {
    let (kind, instance) = (pack.kind, &pack.instance);
    let title_text = asset.title.clone().unwrap_or_default();
    let icon = icon_view(ui, asset.icon_url.as_deref(), if grid { 56.0 } else { 44.0 });
    let title = widgets::label(ui, &title_text, &["pk-title"]);
    let chip = version_chip(ui, pack, asset, {
        let (pack, refresh, file) = (pack.clone(), refresh.clone(), file.to_path_buf());
        let old = asset.filename.clone().unwrap_or_default();
        Rc::new(move |ui, version| {
            // picking a version for a disabled one means you want to use it: it comes back enabled
            if disabled {
                let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
                let _ = std::fs::rename(&file, file.with_file_name(enabled_name(&name)));
            }
            install::install_picked(ui, &pack.instance, pack.kind, pack.folder.clone(), version, old.clone(), refresh.clone());
        })
    });
    let author = author_label(ui, file, asset.project_id.as_deref());
    ui.set_min_width(title, 0.0);
    ui.set_text_overrun(title, Overrun::Ellipsis);
    // under the name and version: Rust mode, what Velo already brings, and the server's rules
    let mut notes = Vec::new();
    if let Some(kind) = rust {
        notes.push(rust_note::badge(ui, kind));
    }
    if let Some(b) = builtin_hint(ui, None, &title_text) {
        ui.set_min_width(b, USE_PREF_SIZE);
        ui.set_max_width(b, USE_PREF_SIZE);
        notes.push(b);
    }
    if kind == Kind::Mod {
        notes.push(rule_badges(ui, file, asset));
    }
    let progress = ui.progress_bar(0.0);
    ui.set_pref_width(progress, 90.0);
    ui.set_shown(progress, false);
    let update_badge = update_button(ui);
    if !disabled {
        check_for_update(ui, pack, asset, update_badge, progress, refresh.clone(), updates);
    }
    let remove: Rc<dyn Fn(&mut Ui)> = {
        let (pack, refresh, file) = (pack.clone(), refresh.clone(), file.to_path_buf());
        Rc::new(move |ui| {
            if delete_file(ui, &pack.instance, &file) {
                let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
                let _ = installed_assets::forget(&crate::app::app().env, data::id_of(&pack.instance), pack.kind, &enabled_name(&name));
            }
            refresh(ui);
        })
    };
    let more = row_actions(ui, file, asset.project_id.as_deref(), remove);
    let toggle = enabled_toggle(ui, pack, file, disabled, refresh);
    let (row, holder) = if grid {
        let weight = widgets::label(ui, &size_of(file), &["mod-stat"]);
        ui.set_min_width(weight, USE_PREF_SIZE);
        let meta = ui.hbox(10.0, &[weight]);
        ui.add_all(meta, &notes);
        if let Some(project) = asset.project_id.as_deref() {
            want_stats(ui, meta, project);
        }
        // the update takes the version's place in the foot
        ui.listen(update_badge, Prop::Visible, move |ui, badge| {
            let waiting = ui.is_visible(badge);
            ui.set_shown(chip, !waiting);
        });
        let version = ui.stack(&[chip, update_badge, progress]);
        ui.set_child_alignment(chip, Pos::CenterLeft);
        ui.set_child_alignment(update_badge, Pos::CenterLeft);
        ui.set_child_alignment(progress, Pos::CenterLeft);
        ui.set_min_width(version, 0.0);
        let (made, foot) = card(ui, Card { icon, title, author, toggle: Some(toggle), meta, foot_left: vec![version], foot_right: vec![more] });
        hint(ui, made, asset.description.as_deref());
        (made, foot)
    } else {
        ui.set_min_width(author, 0.0);
        let by = line_with_size(ui, author, file);
        // no author (yet): the size starts the line, with no gap before it
        let named = move |ui: &mut Ui, author: NodeId| {
            let some = !ui.get_text(author).is_empty();
            ui.set_shown(author, some);
        };
        named(ui, author);
        ui.listen(author, Prop::Text, named);
        let head = ui.hbox(8.0, &[title]);
        ui.set_alignment(head, Pos::CenterLeft);
        ui.set_min_width(head, 0.0);
        ui.add_all(head, &notes);
        let info = ui.vbox(3.0, &[head, by]);
        ui.set_alignment(info, Pos::CenterLeft);
        ui.set_min_width(info, 0.0);
        ui.set_hgrow(info, Priority::Always);
        let newer = widgets::label(ui, "", &["pk-new"]);
        // the list shows the new number beside the button, which is only its icon here
        let split = move |ui: &mut Ui, badge: NodeId| {
            if let Some(number) = ui.get_text(badge).strip_prefix("Update to ").map(str::to_string) {
                ui.set_text(newer, &format!("\u{2192} {number}"));
                ui.set_text(badge, "");
            }
        };
        ui.listen(update_badge, Prop::Text, split);
        let version = version_column(ui, chip, newer, update_badge, progress);
        split(ui, update_badge);
        if ui.is_visible(update_badge) {
            ui.set_shown(newer, true);
        }
        ui.set_min_width(more, 90.0);
        let row = ui.hbox(12.0, &[icon, info, version, toggle, more]);
        ui.add_class(row, "mod-row");
        ui.set_alignment(row, Pos::CenterLeft);
        hint(ui, row, asset.description.as_deref());
        (row, row)
    };
    ui.set_opacity(row, if disabled { 0.5 } else { 1.0 });
    let _ = instance;
    (row, holder)
}

fn unknown_row(ui: &mut Ui, pack: &Rc<Pack>, file: &Path, disabled: bool, refresh: Refresh, grid: bool, rust: Option<GapKind>) -> (NodeId, NodeId) {
    let kind = pack.kind;
    let name = enabled_name(&file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default());
    let (is_velo, is_api, is_addons) = (name.starts_with("velo-client-"), name.starts_with("fabric-api-"), name.starts_with("velo-addons-"));
    let protected = kind == Kind::Mod && (is_velo || is_api || is_addons);
    let icon = icon_view(ui, None, if grid { 56.0 } else { 44.0 });
    let suffix = if is_velo {
        "  (Velo Client)"
    } else if is_api {
        "  (Fabric API - required)"
    } else if is_addons {
        "  (Addons - managed in the card above)"
    } else {
        ""
    };
    let label = widgets::label(ui, &format!("{name}{suffix}"), &["pk-title"]);
    let size = widgets::label(ui, &if protected { size_of(file) } else { format!("{}  \u{b7}  not on Modrinth", size_of(file)) }, &["pk-about"]);
    let size_row = ui.hbox(8.0, &[size]);
    ui.set_alignment(size_row, Pos::CenterLeft);
    if kind == Kind::Mod {
        let author = author_label(ui, file, None);
        ui.add(size_row, author);
    }
    ui.set_min_width(label, 0.0);
    ui.set_text_overrun(label, Overrun::Ellipsis);
    let mut remove = None;
    let mut switch = None;
    if !protected {
        let delete: Rc<dyn Fn(&mut Ui)> = {
            let (pack, refresh, file) = (pack.clone(), refresh.clone(), file.to_path_buf());
            Rc::new(move |ui| {
                delete_file(ui, &pack.instance, &file);
                refresh(ui);
            })
        };
        remove = Some(row_actions(ui, file, None, delete));
        switch = Some(enabled_toggle(ui, pack, file, disabled, refresh));
    }
    let managed = protected.then(|| widgets::label(ui, "Managed", &["badge", "badge-grey"]));
    let (row, holder) = if grid {
        let author = author_label(ui, file, None);
        let weight = widgets::label(ui, &size_of(file), &["mod-stat"]);
        ui.set_min_width(weight, USE_PREF_SIZE);
        let version = widgets::label(ui, "", &["mod-stat"]);
        ui.set_shown(version, false);
        let source = widgets::label(ui, if protected { "Part of Velo" } else { "Not on Modrinth" }, &["mod-tag"]);
        ui.set_min_width(source, USE_PREF_SIZE);
        let meta = ui.hbox(10.0, &[weight, source]);
        if let Some(kind) = rust {
            let flag = rust_note::badge(ui, kind);
            ui.add(meta, flag);
        }
        let right: Vec<NodeId> = [managed, remove].into_iter().flatten().collect();
        let (made, foot) = card(ui, Card { icon, title: label, author, toggle: switch, meta, foot_left: vec![version], foot_right: right });
        with_jar_info(ui, file, move |ui, info| {
                let Some((jar_name, description, number, image)) = info else { return };
                if !ui.exists(made) {
                    return;
                }
                if let Some(jar_name) = jar_name {
                    ui.set_text(label, &jar_name);
                }
                hint(ui, made, description.as_deref());
                if let Some(number) = number {
                    ui.set_text(version, &format!("v{number}"));
                    ui.set_shown(version, true);
                }
                if let (Some(view), Some(image)) = (ui.children(icon).first().copied(), image.and_then(|b| Image::from_bytes(&b))) {
                    ui.set_image(view, Some(image));
                }
        });
        (made, foot)
    } else {
        if let Some(kind) = rust {
            let flag = rust_note::badge(ui, kind);
            ui.add(size_row, flag);
        }
        let info = ui.vbox(3.0, &[label, size_row]);
        ui.set_min_width(info, 0.0);
        ui.set_hgrow(info, Priority::Always);
        // the same columns as the other rows: version, switch, menu
        let version = ui.stack(&[]);
        ui.set_min_width(version, VERSION_COLUMN);
        ui.set_pref_width(version, VERSION_COLUMN);
        ui.set_max_width(version, VERSION_COLUMN);
        if let Some(managed) = managed {
            ui.add(version, managed);
            ui.set_child_alignment(managed, Pos::CenterRight);
        }
        let row = ui.hbox(12.0, &[icon, info, version]);
        match switch {
            Some(switch) => ui.add(row, switch),
            None => {
                let gap = ui.region();
                ui.set_min_width(gap, 38.0);
                ui.add(row, gap);
            }
        }
        match remove {
            Some(more) => {
                ui.set_min_width(more, 90.0);
                ui.add(row, more);
            }
            None => {
                let gap = ui.region();
                ui.set_min_width(gap, 90.0);
                ui.add(row, gap);
            }
        }
        ui.add_class(row, "mod-row");
        ui.set_alignment(row, Pos::CenterLeft);
        (row, row)
    };
    ui.set_opacity(row, if disabled { 0.5 } else { 1.0 });
    (row, holder)
}

fn author_key(file: &Path) -> Option<String> {
    let modified = std::fs::metadata(file).and_then(|m| m.modified()).ok()?;
    Some(format!("{}@{}", file.display(), modified.duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis())))
}

/// The author once it was read, for the list's search.
fn cached_author(file: &Path) -> String {
    author_key(file).and_then(|k| AUTHORS.with(|a| a.borrow().get(&k).cloned())).unwrap_or_default()
}

/// "by CaffeineMC" from the mod jar's fabric.mod.json (read once in the background, cached per file and date).
fn author_label(ui: &mut Ui, file: &Path, project_id: Option<&str>) -> NodeId {
    let label = widgets::label(ui, "", &["mod-author"]);
    ui.set_min_width(label, 0.0);
    ui.set_text_overrun(label, Overrun::Ellipsis);
    let Some(key) = author_key(file) else { return label };
    if let Some(cached) = AUTHORS.with(|a| a.borrow().get(&key).cloned()) {
        ui.set_text(label, &if cached.is_empty() { String::new() } else { format!("by {cached}") });
        return label;
    }
    let (file, project) = (file.to_path_buf(), project_id.map(str::to_string));
    let show = move |ui: &mut Ui, key: String, authors: String| {
        AUTHORS.with(|a| a.borrow_mut().insert(key, authors.clone()));
        if ui.exists(label) {
            ui.set_text(label, &if authors.is_empty() { String::new() } else { format!("by {authors}") });
        }
    };
    widgets::jar_task(ui, move || read_authors(&file).unwrap_or_default(), move |ui, authors| {
        // packs, shaders and mods without authors in their file: the Modrinth project's owner
        match project.filter(|_| authors.is_empty()) {
            Some(p) => widgets::background(ui, move || modrinth::owner(&p), move |ui, owner| show(ui, key, owner)),
            None => show(ui, key, authors),
        }
    });
    label
}

fn read_authors(file: &Path) -> Option<String> {
    use std::io::Read;
    let mut zip = zip::ZipArchive::new(std::fs::File::open(file).ok()?).ok()?;
    let mut entry = zip.by_name("fabric.mod.json").ok()?;
    let mut text = String::new();
    entry.read_to_string(&mut text).ok()?;
    let json = velo_core::modinfo::lenient_json(&text)?;
    let names: Vec<String> = json
        .get("authors")?
        .as_array()?
        .iter()
        .filter_map(|a| a.as_str().map(str::to_string).or_else(|| a.get("name").and_then(|n| n.as_str()).map(str::to_string)))
        .collect();
    Some(match names.len() {
        0..=2 => names.join(", "),
        n => format!("{}, {} +{}", names[0], names[1], n - 2),
    })
}

/// Looks every unrecognized file up on Modrinth by sha1 automatically: two requests for all of them.
fn auto_identify(ui: &mut Ui, pack: &Rc<Pack>, files: Vec<PathBuf>, refresh: Refresh) {
    let mut todo = Vec::new();
    for file in files {
        let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
        let enabled = enabled_name(&name);
        if is_managed_file(Kind::Mod, &enabled) && pack.kind == Kind::Mod || enabled.starts_with("velo-client-") || enabled.starts_with("fabric-api-") || enabled.starts_with("velo-addons-") {
            continue;
        }
        if !pack.attempted.borrow_mut().insert(name) {
            continue;
        }
        todo.push(file);
    }
    if todo.is_empty() {
        return;
    }
    let (env, id, kind) = (crate::app::app().env.clone(), data::id_of(&pack.instance).to_string(), pack.kind);
    let pack = pack.clone();
    let names: Vec<String> = todo.iter().map(|f| f.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default()).collect();
    widgets::background(
        ui,
        move || -> Result<bool, ()> {
            let mut by_hash: Vec<(String, PathBuf)> = Vec::new();
            for file in &todo {
                if let Ok(sha) = velo_core::download::sha1_of(file) {
                    // Java's LinkedHashMap: one entry per checksum (the later file wins), in the order first seen
                    match by_hash.iter_mut().find(|(h, _)| *h == sha) {
                        Some(entry) => entry.1 = file.clone(),
                        None => by_hash.push((sha, file.clone())),
                    }
                }
            }
            let hashes: Vec<String> = by_hash.iter().map(|(h, _)| h.clone()).collect();
            let versions = modrinth::versions_by_sha1(&hashes).map_err(|_| ())?;
            let ids: Vec<String> = versions.values().map(|v| v.project_id.clone()).collect::<HashSet<_>>().into_iter().collect();
            let projects: HashMap<String, modrinth::Project> = modrinth::projects(&ids).map_err(|_| ())?.into_iter().map(|p| (p.id.clone(), p)).collect();
            let mut recorded = false;
            for (sha, v) in &versions {
                let Some(project) = projects.get(&v.project_id) else { continue };
                let Some((_, file)) = by_hash.iter().find(|(h, _)| h == sha) else { continue };
                let name = enabled_name(&file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default());
                let asset = InstalledAsset {
                    project_id: Some(project.id.clone()),
                    version_id: Some(v.id.clone()),
                    filename: Some(name),
                    title: Some(project.title.clone()),
                    description: Some(project.description.clone()),
                    icon_url: project.icon_url.clone(),
                    version_number: v.version_number.clone(),
                    project_type: Some(kind.modrinth_project_type().to_string()),
                    ..Default::default()
                };
                let _ = installed_assets::record(&env, &id, kind, asset);
                recorded = true;
            }
            Ok(recorded)
        },
        move |ui, result| match result {
            Ok(true) => refresh(ui),
            Ok(false) => {}
            // offline or throttled: let the next refresh try these again
            Err(()) => {
                let mut attempted = pack.attempted.borrow_mut();
                for n in &names {
                    attempted.remove(n);
                }
            }
        },
    );
}

fn check_for_update(ui: &mut Ui, pack: &Rc<Pack>, asset: &InstalledAsset, badge: NodeId, progress: NodeId, refresh: Refresh, updates: &Rc<Updates>) {
    let Some(project) = asset.project_id.clone() else { return };
    let (kind, mc, id) = (pack.kind, data::version_of(&pack.instance).to_string(), data::id_of(&pack.instance).to_string());
    let installed = asset.version_id.clone();
    let key = cache_key(&id, &mc, kind, &project, installed.as_deref());
    let apply: Rc<dyn Fn(&mut Ui, Option<ProjectVersion>)> = {
        let (pack, asset, updates) = (pack.clone(), asset.clone(), updates.clone());
        Rc::new(move |ui, newest| {
            let Some(newest) = newest.filter(|n| Some(&n.id) != asset.version_id.as_ref()) else { return };
            if !ui.exists(badge) {
                return;
            }
            let filename = asset.filename.clone().unwrap_or_default();
            updates.pending.borrow_mut().retain(|(f, ..)| *f != filename);
            updates.pending.borrow_mut().push((filename.clone(), asset.clone(), newest.clone()));
            updates.changed(ui);
            let number = newest.version_number.clone().unwrap_or_default();
            ui.set_text(badge, &format!("Update to {}", short_version(&number).trim_start_matches('v')));
            ui.install_tooltip(badge, Tooltip::new(&format!("Update to {number}")));
            ui.set_shown(badge, true);
            let (pack, asset, updates, refresh, newest) = (pack.clone(), asset.clone(), updates.clone(), refresh.clone(), newest.clone());
            ui.on_action(badge, move |ui, _| {
                ui.set_shown(badge, false);
                updates.pending.borrow_mut().retain(|(f, ..)| *f != filename);
                updates.changed(ui);
                let (pack2, asset2, refresh2) = (pack.clone(), asset.clone(), refresh.clone());
                let confirm: Rc<dyn Fn(&mut Ui, InstallPlan)> = Rc::new(move |ui, plan| {
                    install::install_with_dependencies(ui, &pack2.instance, pack2.kind, pack2.folder.clone(), plan, asset2.filename.clone(), progress, refresh2.clone());
                });
                install::show_version_picker(
                    ui,
                    pack.host,
                    &pack.instance,
                    asset.title.as_deref().unwrap_or(""),
                    vec![newest.clone()],
                    asset.version_id.clone(),
                    Some(kind.modrinth_project_type().to_string()),
                    confirm,
                );
            });
        })
    };
    let cached = LATEST_CACHE.with(|c| c.borrow().get(&key).filter(|(_, at)| at.elapsed().as_secs() < LATEST_TTL_SECS).cloned());
    if let Some((newest, _)) = cached {
        apply(ui, newest);
        return;
    }
    widgets::background(
        ui,
        move || {
            let versions = modrinth::versions(&project, Some(&mc), kind.modrinth_project_type(), "fabric").unwrap_or_default();
            modrinth::update_for(&versions, kind.modrinth_project_type(), &mc, installed.as_deref())
        },
        move |ui, newest| {
            LATEST_CACHE.with(|c| c.borrow_mut().insert(key, (newest.clone(), Instant::now())));
            apply(ui, newest);
        },
    );
}

/// `VersionDropdown.chip`: "v0.6.2" and a chevron; opens every version made for this profile's Minecraft version.
/// "mc26.2-0.9.2-fabric" and "20.0.4+26.2" say the same game version on every row: only the mod's own number stays.
fn short_version(number: &str) -> String {
    let mut v = number.split('+').next().unwrap_or(number);
    for loader in ["-fabric", "-neoforge", "-forge", "-quilt"] {
        v = v.strip_suffix(loader).unwrap_or(v);
    }
    if let Some(rest) = v.strip_prefix("mc").and_then(|r| r.split_once('-')).map(|r| r.1) {
        v = rest;
    }
    let v: String = v.chars().take(14).collect();
    if v.starts_with(|c: char| c.is_ascii_digit()) {
        format!("v{v}")
    } else {
        v
    }
}

fn version_chip(ui: &mut Ui, pack: &Rc<Pack>, asset: &InstalledAsset, on_pick: Rc<dyn Fn(&mut Ui, ProjectVersion)>) -> NodeId {
    // "v1.2.3", but a version that starts with letters ("mc26.2-0.9") stays as it is
    let number = asset.version_number.clone().unwrap_or_default();
    let chip = ui.button(&short_version(&number));
    ui.set_min_width(chip, USE_PREF_SIZE);
    widgets::tooltip(ui, chip, &number);
    let chevron = icons::icon_width(ui, "chevron-down", 12.0, Rgba::web("#A9A9B3"), 2.2);
    ui.set_graphic(chip, Some(chevron));
    ui.set_content_display(chip, ContentDisplay::Right);
    ui.add_class(chip, "version-chip");
    let (pack, asset) = (pack.clone(), asset.clone());
    ui.on_action(chip, move |ui, _| open_version_dropdown(ui, chip, &pack, &asset, on_pick.clone()));
    chip
}

fn open_version_dropdown(ui: &mut Ui, chip: NodeId, pack: &Rc<Pack>, asset: &InstalledAsset, on_pick: Rc<dyn Fn(&mut Ui, ProjectVersion)>) {
    let mc = data::version_of(&pack.instance).to_string();
    let list = ui.vbox(2.0, &[]);
    let loading = skeleton::list(ui, 4);
    ui.add(list, loading);
    let header = widgets::label(ui, &format!("Versions for Minecraft {mc}"), &["version-menu-header"]);
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.set_max_height(scroll, 320.0);
    ui.add_class(scroll, "scroll-pane");
    let content = ui.vbox(6.0, &[header, scroll]);
    let Some(popup) = crate::shell::popover::show(ui, chip, content, crate::shell::popover::Side::BelowRight, 320.0) else { return };
    let (project, kind_name) = (asset.project_id.clone().unwrap_or_default(), pack.kind.modrinth_project_type());
    let current_id = asset.version_id.clone();
    let mc2 = mc.clone();
    widgets::background(
        ui,
        move || {
            modrinth::versions(&project, Some(&mc2), kind_name, "fabric").ok().map(|mut v| {
                v.sort_by(|a, b| b.date_published.cmp(&a.date_published));
                v
            })
        },
        move |ui, versions| {
            if !ui.exists(list) {
                return;
            }
            ui.rebuild(list, &[]);
            let versions_missing = versions.is_none();
            let Some(versions) = versions.filter(|v| !v.is_empty()) else {
                let words = if versions_missing { "Couldn't reach Modrinth - try again".to_string() } else { format!("No versions for Minecraft {mc}") };
                let none = widgets::label(ui, &words, &["t-muted"]);
                ui.add(list, none);
                return;
            };
            for (i, version) in versions.iter().enumerate() {
                let current = Some(&version.id) == current_id.as_ref();
                let row = version_menu_row(ui, version, current, i == 0);
                let (version, on_pick) = (version.clone(), on_pick.clone());
                ui.on_mouse_clicked(row, move |ui, _| {
                    ui.hide_popup(popup);
                    if !current {
                        on_pick(ui, version.clone());
                    }
                });
                ui.add(list, row);
                chips::cascade(ui, row, i);
            }
        },
    );
}

fn version_menu_row(ui: &mut Ui, version: &ProjectVersion, current: bool, newest: bool) -> NodeId {
    let number = widgets::label(ui, version.version_number.as_deref().unwrap_or(""), &["version-menu-number"]);
    let when = widgets::label(ui, &super::changelog::age(version.date_published.as_deref()), &["t-muted"]);
    let text = ui.vbox(1.0, &[number, when]);
    ui.set_hgrow(text, Priority::Always);
    let row = ui.hbox(8.0, &[text]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "version-menu-row");
    if current {
        ui.add_class(row, "version-menu-row-current");
    }
    let kind = version.version_type.clone().unwrap_or_else(|| "release".into());
    if kind != "release" {
        let t = widgets::label(ui, if kind == "beta" { "Beta" } else { "Alpha" }, &["version-tag-pill", "version-tag-beta"]);
        ui.add(row, t);
    }
    if newest {
        let t = widgets::label(ui, "Newest", &["version-tag-pill", "version-tag-newest"]);
        ui.add(row, t);
    }
    if current {
        let check = icons::icon_width(ui, "check", 16.0, Rgba::web("#7dd3a0"), 2.4);
        ui.add(row, check);
    } else {
        let gap = ui.region();
        ui.set_min_width(gap, 16.0);
        ui.add(row, gap);
    }
    let notes = super::changelog::preview(version.changelog.as_deref(), 420);
    if !notes.is_empty() {
        ui.install_tooltip(row, Tooltip::new(&notes).show_delay(250));
    }
    row
}

#[cfg(test)]
mod version_tests {
    #[test]
    fn short_names() {
        assert_eq!(super::short_version("mc26.2-0.9.2-fabric"), "v0.9.2");
        assert_eq!(super::short_version("20.0.4+26.2"), "v20.0.4");
        assert_eq!(super::short_version("v1.5"), "v1.5");
    }
}
