//! One pack section of `ui/InstanceDetailView` (Mods / Resource packs / Shaders): the installed list with its rows, update
//! checks and `VersionDropdown`, the "Add" panel with Modrinth search and a drop zone, and the Velo+ Addons card.

use super::install::{self, InstallPlan, Refresh};
use super::selection::PackSelection;
use super::{chips, project_detail};
use crate::screens::kit;
use crate::{data, res, skeleton, widgets};
use std::cell::{Cell, RefCell};
use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};
use std::rc::Rc;
use std::time::Instant;
use velo_core::data::installed_assets::{self, InstalledAsset, Kind};
use velo_core::instance::Instance;
use velo_core::modrinth::{self, ProjectVersion, SearchHit};
use velo_ui::glass::glass;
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
        widgets::background(ui, move || loader.fetch(&url).and_then(|b| Image::from_bytes(&b)), move |ui, image| {
            if let (true, Some(image)) = (ui.exists(view), image) {
                ui.set_image(view, Some(image));
            }
        });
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

fn trash_button(ui: &mut Ui, action: impl Fn(&mut Ui) + 'static) -> NodeId {
    let glyph = icons::icon(ui, "trash", 16.0, Rgba::web("#A9A9B3"));
    let remove = ui.button("");
    ui.set_graphic(remove, Some(glyph));
    ui.add_classes(remove, &["icon-button", "icon-button-flat", "row-remove"]);
    widgets::tooltip(ui, remove, "Remove");
    ui.on_action(remove, move |ui, _| action(ui));
    remove
}

/// The installed list as rows or as cards: one choice for mods, resource packs and shaders, kept between starts.
fn grid_view() -> bool {
    std::fs::read_to_string(crate::app::app().env.config().join("pack-view")).is_ok_and(|v| v.trim() == "grid")
}

fn set_grid_view(grid: bool) {
    let config = crate::app::app().env.config();
    let _ = std::fs::create_dir_all(&config).and_then(|()| std::fs::write(config.join("pack-view"), if grid { "grid" } else { "list" }));
}

const CARD_MIN: f64 = 270.0;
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

/// What goes on a card: icon, name and a line under it, switch; two lines about it; one foot with the version, the
/// numbers, and update and remove at its end.
struct Card {
    icon: NodeId,
    title: NodeId,
    author: NodeId,
    about: NodeId,
    toggle: Option<NodeId>,
    meta: NodeId,
    foot_left: Vec<NodeId>,
    foot_right: Vec<NodeId>,
}

/// Returns the card and its foot, where the check box goes.
fn card(ui: &mut Ui, c: Card) -> (NodeId, NodeId) {
    ui.add_class(c.title, "mod-card-title");
    ui.set_min_width(c.title, 0.0);
    ui.set_text_overrun(c.title, Overrun::Ellipsis);
    let names = ui.vbox(2.0, &[c.title, c.author]);
    ui.set_alignment(names, Pos::CenterLeft);
    ui.set_min_width(names, 0.0);
    ui.set_hgrow(names, Priority::Always);
    let head = ui.hbox(10.0, &[c.icon, names]);
    if let Some(toggle) = c.toggle {
        ui.set_max_height(toggle, USE_PREF_SIZE);
        ui.add(head, toggle);
    }
    ui.set_alignment(head, Pos::CenterLeft);
    ui.add_class(c.about, "mod-card-text");
    ui.set_wrap_text(c.about, true);
    ui.set_text_overrun(c.about, Overrun::Ellipsis);
    ui.set_alignment(c.about, Pos::TopLeft);
    ui.set_min_height(c.about, 34.0);
    ui.set_pref_height(c.about, 34.0);
    ui.set_max_height(c.about, 34.0);
    ui.set_alignment(c.meta, Pos::CenterLeft);
    ui.set_min_width(c.meta, 0.0);
    ui.set_hgrow(c.meta, Priority::Always);
    let foot = ui.hbox(8.0, &c.foot_left);
    ui.add(foot, c.meta);
    ui.add_all(foot, &c.foot_right);
    ui.set_alignment(foot, Pos::CenterLeft);
    ui.set_min_height(foot, 28.0);
    let body = ui.vbox(8.0, &[head, c.about, foot]);
    let card = ui.stack(&[body]);
    ui.add_class(card, "mod-card");
    (card, foot)
}

/// The version in a column of its own, so the versions line up down the list.
fn version_column(ui: &mut Ui, chip: NodeId) -> NodeId {
    let column = ui.hbox(0.0, &[chip]);
    ui.set_alignment(column, Pos::CenterLeft);
    ui.set_min_width(column, 120.0);
    ui.set_pref_width(column, 170.0);
    ui.set_max_width(column, 170.0);
    column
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
}

/// `buildPackTab`.
pub fn build(ui: &mut Ui, instance: &Instance, kind: Kind, overlay_host: NodeId) -> NodeId {
    let app = crate::app::app();
    let folder = kind.folder(&app.env, data::id_of(instance));
    let container = ui.stack(&[]);
    ui.set_padding(container, (14.0, 4.0, 4.0, 4.0));
    let pack = Rc::new(Pack { instance: instance.clone(), kind, folder, host: overlay_host, container, attempted: RefCell::default(), installed: RefCell::new(None) });

    // the installed view is built once and kept: actions only refresh its rows, so the list keeps its scroll position
    let show_installed: Rc<dyn Fn(&mut Ui)> = {
        let pack = pack.clone();
        Rc::new(move |ui| {
            let existing = pack.installed.borrow().clone();
            let node = match existing {
                None => {
                    let view = installed_view(ui, &pack);
                    let node = view.0;
                    *pack.installed.borrow_mut() = Some(view);
                    node
                }
                Some((node, refresh)) => {
                    refresh(ui);
                    node
                }
            };
            ui.set_children(pack.container, &[node]);
            crate::shell::motion::popover(ui, node);
        })
    };
    show_installed_cell(&pack, show_installed.clone());
    show_installed(ui);
    let main = ui.vbox(0.0, &[container]);
    ui.set_vgrow(container, Priority::Always);
    ui.add_class(main, "profile-section-panel");
    ui.set_padding(main, (10.0, 14.0, 14.0, 14.0));
    glass::install(ui, main, 24.0);
    ui.set_hgrow(main, Priority::Always);
    ui.set_min_width(main, 0.0);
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
    let add = add_panel(ui, &pack, installed_refresh);
    let both = ui.hbox(14.0, &[main, add]);
    ui.put_property(both, "velo.ownGlass", true);
    both
}

thread_local! {
    static SHOW_INSTALLED: RefCell<HashMap<String, Rc<dyn Fn(&mut Ui)>>> = RefCell::default();
}

fn pack_key(pack: &Pack) -> String {
    format!("{}|{:?}", data::id_of(&pack.instance), pack.kind)
}

fn show_installed_cell(pack: &Rc<Pack>, f: Rc<dyn Fn(&mut Ui)>) {
    SHOW_INSTALLED.with(|m| m.borrow_mut().insert(pack_key(pack), f));
}

fn show_installed_again(pack: &Rc<Pack>) -> Rc<dyn Fn(&mut Ui)> {
    SHOW_INSTALLED.with(|m| m.borrow().get(&pack_key(pack)).cloned()).unwrap_or_else(|| Rc::new(|_| {}))
}

/// Opens a project's page; its back arrow returns to the installed list.
fn open_detail(ui: &mut Ui, pack: &Rc<Pack>, project_id: String) {
    let back = show_installed_again(pack);
    project_detail::show(ui, pack.container, &pack.instance, pack.kind, pack.folder.clone(), project_id, back);
}

// ---- the "Add" panel ----

fn add_panel(ui: &mut Ui, pack: &Rc<Pack>, installed: Refresh) -> NodeId {
    let kind = pack.kind;
    let noun = match kind {
        Kind::Mod => "mods",
        Kind::ResourcePack => "resource packs",
        Kind::ShaderPack => "shaders",
    };
    let search = ui.text_field("");
    ui.set_prompt_text(search, &format!("Add {noun} from Modrinth"));
    ui.add_class(search, "topbar-search-field");
    let results = ui.vbox(2.0, &[]);
    let scroll = ui.scroll_pane(Some(results));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let generation = Rc::new(Cell::new(0u64));
    let load: Rc<dyn Fn(&mut Ui, String)> = {
        let (pack, generation, installed) = (pack.clone(), generation.clone(), installed.clone());
        Rc::new(move |ui, query| {
            let mine = generation.get() + 1;
            generation.set(mine);
            let loading = skeleton::list(ui, 4);
            ui.rebuild(results, &[loading]);
            let (kind_name, mc) = (pack.kind.modrinth_project_type(), data::version_of(&pack.instance).to_string());
            let (pack, generation, installed) = (pack.clone(), generation.clone(), installed.clone());
            widgets::background(
                ui,
                move || {
                    let sort = if query.trim().is_empty() { "downloads" } else { "relevance" };
                    modrinth::search(&query, kind_name, Some(&mc), sort, 0, 20).ok().map(|r| r.hits)
                },
                move |ui, hits| {
                    if mine != generation.get() || !ui.exists(results) {
                        return;
                    }
                    ui.rebuild(results, &[]);
                    let Some(hits) = hits else {
                        let m = ui.label("Modrinth can't be reached right now.");
                        ui.set_text_fill(m, text_color());
                        ui.add(results, m);
                        return;
                    };
                    for hit in &hits {
                        let row = search_result_row(ui, &pack, hit, Some(installed.clone()));
                        ui.add(results, row);
                    }
                    if hits.is_empty() {
                        let m = ui.label("Nothing found.");
                        ui.set_text_fill(m, text_color());
                        ui.add(results, m);
                    }
                },
            );
        })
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
    let drop_text = widgets::label(ui, &format!("Drop {what} here"), &["t-muted"]);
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
    let panel = ui.vbox(10.0, &[search, scroll, drop]);
    ui.add_classes(panel, &["profile-section-panel", "add-panel"]);
    // the search field level with the installed list's filter
    ui.set_padding(panel, (24.0, 14.0, 14.0, 14.0));
    ui.set_min_height(search, 40.0);
    ui.set_pref_height(search, 40.0);
    ui.set_min_width(panel, 360.0);
    ui.set_pref_width(panel, 404.0);
    ui.set_max_width(panel, 404.0);
    glass::install(ui, panel, 24.0);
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
    ui.set_cursor(icon, Cursor::Hand);
    let project = hit.project_id.clone();
    {
        let (p, id) = (pack.clone(), project.clone());
        ui.on_mouse_clicked(icon, move |ui, _| open_detail(ui, &p, id.clone()));
    }
    let title = widgets::label(ui, &hit.title, &["t-strong"]);
    {
        let (p, id) = (pack.clone(), project.clone());
        ui.on_mouse_clicked(title, move |ui, _| open_detail(ui, &p, id.clone()));
    }
    ui.set_cursor(title, Cursor::Hand);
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
    ui.add_class(row, "friend-row");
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
    /// every row or card with its file name and whether it is switched off
    rows: RefCell<Vec<(NodeId, String, bool)>>,
    off: Cell<usize>,
    /// 0 everything, 1 only what has an update, 2 only what is switched off
    view: Cell<u8>,
}

impl Updates {
    /// Shows the rows the chosen view wants.
    fn apply_view(&self, ui: &mut Ui) {
        let view = self.view.get();
        for (row, name, off) in self.rows.borrow().iter() {
            let wanted = match view {
                1 => self.pending.borrow().iter().any(|(f, ..)| f == name),
                2 => *off,
                _ => true,
            };
            if ui.exists(*row) {
                ui.set_shown(*row, wanted);
            }
        }
    }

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
    // the three views of the list; the first one also says how many there are
    let count = ui.button("");
    let with_update = ui.button("");
    let switched_off = ui.button("");
    for chip in [count, with_update, switched_off] {
        ui.set_classes(chip, &["button", "segment", "no-motion"]);
        ui.set_min_width(chip, USE_PREF_SIZE);
    }
    ui.add_class(count, "segment-on");
    ui.set_shown(with_update, false);
    ui.set_shown(switched_off, false);
    let filter = ui.text_field("");
    ui.set_prompt_text(filter, &format!("Search your {noun}"));
    let updates = Rc::new(Updates { pending: RefCell::default(), on_change: RefCell::new(None), rows: RefCell::default(), off: Cell::new(0), view: Cell::new(0) });
    let selection = PackSelection::new(ui, &pack.instance, kind, &pack.folder, noun);
    let update_all = ui.button("");
    ui.add_class(update_all, "update-all-button");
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
            updates.rows.borrow_mut().clear();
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
            ui.set_text(update_all, &if n == 1 { format!("Update 1 {}", singular(noun)) } else { format!("Update all ({n})") });
            ui.set_shown(update_all, n > 0);
            ui.install_tooltip(update_all, Tooltip::new(&names.join("\n")));
            let off = updates_too.off.get();
            ui.set_text(with_update, &format!("{n} update{}", if n == 1 { "" } else { "s" }));
            ui.set_shown(with_update, n > 0);
            ui.set_text(switched_off, &format!("{off} off"));
            ui.set_shown(switched_off, off > 0);
            // a view that ran empty goes back to everything
            if (updates_too.view.get() == 1 && n == 0) || (updates_too.view.get() == 2 && off == 0) {
                updates_too.view.set(0);
                ui.add_class(count, "segment-on");
                ui.remove_class(with_update, "segment-on");
                ui.remove_class(switched_off, "segment-on");
            }
            updates_too.apply_view(ui);
        }));
    }
    for (i, chip) in [count, with_update, switched_off].into_iter().enumerate() {
        let updates = updates.clone();
        ui.on_action(chip, move |ui, _| {
            updates.view.set(i as u8);
            for (j, other) in [count, with_update, switched_off].into_iter().enumerate() {
                ui.toggle_class(other, "segment-on", i == j);
            }
            updates.apply_view(ui);
        });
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
                        let label = format!("Updating {} of {total}...", i + 1);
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
    let spacer = ui.region();
    ui.set_hgrow(spacer, Priority::Always);
    // next to the sidebar the page is narrower: buttons keep their full label, the search field gives way
    let chips = ui.hbox(2.0, &[count, with_update, switched_off]);
    ui.add_class(chips, "view-switch");
    ui.set_max_height(chips, USE_PREF_SIZE);
    ui.set_min_width(chips, USE_PREF_SIZE);
    ui.set_min_width(update_all, USE_PREF_SIZE);
    ui.set_min_width(filter, 130.0);
    ui.set_hgrow(filter, Priority::Always);
    ui.set_max_width(filter, 320.0);
    ui.set_min_width(spacer, 0.0);
    ui.set_classes(update_all, &["button", "update-bar-button"]);
    let toolbar = ui.hbox(8.0, &[chips, spacer, bulk_progress, update_all, filter, view_switch]);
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
    files.sort_by_key(|p| {
        let name = p.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
        (is_disabled(&name), enabled_name(&name).to_lowercase())
    });
    updates.off.set(files.iter().filter(|p| p.file_name().is_some_and(|n| is_disabled(&n.to_string_lossy()))).count());
    let noun = noun(kind);
    ui.set_text(count, &format!("{} {}", files.len(), if files.len() == 1 { singular(noun) } else { noun }));
    list_shown(ui, folder);
    if files.is_empty() {
        let empty = widgets::label(ui, "Nothing installed yet. Click \"Add\" to browse Modrinth, or \"Import file\" for a file you downloaded.", &["empty-state"]);
        ui.set_wrap_text(empty, true);
        ui.add(list, empty);
        return;
    }
    let known = installed_assets::as_map(installed_assets::load_all(&env, data::id_of(instance), kind));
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
        let asset = known.get(&enabled_name(&file_name)).cloned();
        if asset.is_none() {
            unknown_files.push(file.clone());
        }
        if !needle.is_empty() {
            let hay = format!("{}{file_name}", asset.as_ref().map(|a| format!("{} ", a.title.clone().unwrap_or_default())).unwrap_or_default()).to_lowercase();
            if !hay.contains(&needle) {
                continue;
            }
        }
        let (pack, refresh, updates, selection) = (pack.clone(), refresh.clone(), updates.clone(), selection.clone());
        let updates_too = updates.clone();
        match asset {
            Some(asset) => rows.push(Box::new(move |ui| {
                let project = asset.project_id.clone();
                let (row, holder) = known_row(ui, &pack, &file, disabled, &asset, refresh, &updates, cards.is_some());
                if cards.is_some() {
                    let open = project.map(|id| {
                        let pack = pack.clone();
                        Rc::new(move |ui: &mut Ui| open_detail(ui, &pack, id.clone())) as Rc<dyn Fn(&mut Ui)>
                    });
                    selection.decorate_card(ui, row, holder, &file, true, open);
                } else {
                    selection.decorate(ui, row, &file, true);
                }
                ui.add(cards.unwrap_or(list), row);
                remember_row(ui, &updates, row, &file, disabled);
            })),
            None => rows.push(Box::new(move |ui| {
                let (row, holder) = unknown_row(ui, &pack, &file, disabled, refresh, cards.is_some());
                let selectable = !is_managed_file(pack.kind, &enabled_name(&file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default()));
                if cards.is_some() {
                    selection.decorate_card(ui, row, holder, &file, selectable, None);
                } else {
                    selection.decorate(ui, row, &file, selectable);
                }
                ui.add(cards.unwrap_or(list), row);
                remember_row(ui, &updates_too, row, &file, disabled);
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
    updates.changed(ui);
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

fn remember_row(ui: &mut Ui, updates: &Updates, row: NodeId, file: &Path, off: bool) {
    let name = enabled_name(&file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default());
    updates.rows.borrow_mut().push((row, name, off));
    if updates.view.get() != 0 {
        updates.apply_view(ui);
    }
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
    for row in rows.by_ref().take(24) {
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
    let toggle = ui.check_box("");
    ui.set_selected(toggle, !disabled);
    widgets::tooltip(ui, toggle, if disabled { "Disabled - click to enable" } else { "Enabled - click to disable without removing it" });
    let (pack, file) = (pack.clone(), file.to_path_buf());
    ui.on_action(toggle, move |ui, _| {
        let on = ui.is_selected(toggle);
        set_file_enabled(ui, &pack, &file, on, &refresh);
    });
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
fn known_row(ui: &mut Ui, pack: &Rc<Pack>, file: &Path, disabled: bool, asset: &InstalledAsset, refresh: Refresh, updates: &Rc<Updates>, grid: bool) -> (NodeId, NodeId) {
    let (kind, instance) = (pack.kind, &pack.instance);
    let title_text = asset.title.clone().unwrap_or_default();
    let icon = icon_view(ui, asset.icon_url.as_deref(), if grid { 42.0 } else { 40.0 });
    ui.set_cursor(icon, Cursor::Hand);
    let project = asset.project_id.clone().unwrap_or_default();
    {
        let (p, id) = (pack.clone(), project.clone());
        ui.on_mouse_clicked(icon, move |ui, _| open_detail(ui, &p, id.clone()));
    }
    let title = ui.label(&title_text);
    ui.set_font(title, FontSpec::new("Geist", 13.0).weight(700));
    ui.set_text_fill(title, text_color());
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
    // under the name and version: what Velo already brings, and the server's rules
    let mut notes = Vec::new();
    if let Some(b) = builtin_hint(ui, None, &title_text) {
        ui.set_min_width(b, USE_PREF_SIZE);
        ui.set_max_width(b, USE_PREF_SIZE);
        notes.push(b);
    }
    if kind == Kind::Mod {
        for rule in velo_core::data::server_profiles::badges_for(&crate::app::app().env, file, Some(asset)) {
            notes.push(widgets::label(ui, &rule, &["server-rule-badge"]));
        }
    }
    let progress = ui.progress_bar(0.0);
    ui.set_pref_width(progress, 90.0);
    ui.set_shown(progress, false);
    let update_badge = widgets::button(ui, "", &["row-update-button"]);
    ui.set_shown(update_badge, false);
    if !disabled {
        check_for_update(ui, pack, asset, update_badge, progress, refresh.clone(), updates);
    }
    let remove = {
        let (pack, refresh, file, asset) = (pack.clone(), refresh.clone(), file.to_path_buf(), asset.clone());
        trash_button(ui, move |ui| {
            if delete_file(ui, &pack.instance, &file) {
                let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
                let _ = installed_assets::forget(&crate::app::app().env, data::id_of(&pack.instance), pack.kind, &enabled_name(&name));
                let _ = &asset;
            }
            refresh(ui);
        })
    };
    let toggle = enabled_toggle(ui, pack, file, disabled, refresh);
    let (row, holder) = if grid {
        let file_name = enabled_name(&file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default());
        let about = ui.label(asset.description.as_deref().filter(|d| !d.trim().is_empty()).unwrap_or(&file_name));
        let by = line_with_size(ui, author, file);
        let meta = ui.hbox(8.0, &notes);
        if let Some(project) = asset.project_id.as_deref() {
            want_stats(ui, meta, project);
        }
        ui.listen(update_badge, Prop::Visible, move |ui, badge| {
            let update = ui.is_visible(badge);
            ui.set_visible(meta, !update);
        });
        card(ui, Card { icon, title, author: by, about, toggle: Some(toggle), meta, foot_left: vec![chip], foot_right: vec![progress, update_badge, remove] })
    } else {
        let by = line_with_size(ui, author, file);
        ui.add_all(by, &notes);
        let info = ui.vbox(3.0, &[title, by]);
        ui.set_min_width(info, 0.0);
        ui.set_hgrow(info, Priority::Always);
        let version = version_column(ui, chip);
        let row = ui.hbox(12.0, &[icon, info, version, progress, update_badge, remove, toggle]);
        ui.add_class(row, "mod-row");
        ui.set_alignment(row, Pos::CenterLeft);
        (row, row)
    };
    ui.set_opacity(row, if disabled { 0.5 } else { 1.0 });
    let _ = instance;
    (row, holder)
}

fn unknown_row(ui: &mut Ui, pack: &Rc<Pack>, file: &Path, disabled: bool, refresh: Refresh, grid: bool) -> (NodeId, NodeId) {
    let kind = pack.kind;
    let name = enabled_name(&file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default());
    let (is_velo, is_api, is_addons) = (name.starts_with("velo-client-"), name.starts_with("fabric-api-"), name.starts_with("velo-addons-"));
    let protected = kind == Kind::Mod && (is_velo || is_api || is_addons);
    let icon = icon_view(ui, None, if grid { 42.0 } else { 40.0 });
    let suffix = if is_velo {
        "  (Velo Client)"
    } else if is_api {
        "  (Fabric API - required)"
    } else if is_addons {
        "  (Addons - managed in the card above)"
    } else {
        ""
    };
    let label = ui.label(&format!("{name}{suffix}"));
    ui.set_font(label, FontSpec::new("Geist", 13.0).weight(700));
    ui.set_text_fill(label, text_color());
    let size = widgets::label(ui, &if protected { size_of(file) } else { format!("{}  \u{b7}  not on Modrinth", size_of(file)) }, &["version-tag"]);
    ui.set_text_fill(size, text_color());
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
        remove = Some({
            let (pack, refresh, file) = (pack.clone(), refresh.clone(), file.to_path_buf());
            trash_button(ui, move |ui| {
                delete_file(ui, &pack.instance, &file);
                refresh(ui);
            })
        });
        switch = Some(enabled_toggle(ui, pack, file, disabled, refresh));
    }
    let managed = protected.then(|| widgets::label(ui, "Managed", &["badge", "badge-grey"]));
    let (row, holder) = if grid {
        let author = author_label(ui, file, None);
        let by = line_with_size(ui, author, file);
        // until the jar has said what it is, its file name
        let about = ui.label(&name);
        let version = widgets::label(ui, "", &["mod-stat"]);
        ui.set_shown(version, false);
        let source = widgets::label(ui, if protected { "Part of Velo" } else { "Not on Modrinth" }, &["mod-tag"]);
        ui.set_min_width(source, USE_PREF_SIZE);
        let meta = ui.hbox(8.0, &[source]);
        let path = file.to_path_buf();
        widgets::background(
            ui,
            move || jar_card_info(&path),
            move |ui, info| {
                let Some((jar_name, description, number, image)) = info else { return };
                if !ui.exists(about) {
                    return;
                }
                if let Some(jar_name) = jar_name {
                    ui.set_text(label, &jar_name);
                }
                if let Some(description) = description {
                    ui.set_text(about, &description);
                }
                if let Some(number) = number {
                    ui.set_text(version, &format!("v{number}"));
                    ui.set_shown(version, true);
                }
                if let (Some(view), Some(image)) = (ui.children(icon).first().copied(), image.and_then(|b| Image::from_bytes(&b))) {
                    ui.set_image(view, Some(image));
                }
            },
        );
        let right: Vec<NodeId> = [managed, remove].into_iter().flatten().collect();
        card(ui, Card { icon, title: label, author: by, about, toggle: switch, meta, foot_left: vec![version], foot_right: right })
    } else {
        let info = ui.vbox(3.0, &[label, size_row]);
        ui.set_min_width(info, 0.0);
        ui.set_hgrow(info, Priority::Always);
        let row = ui.hbox(12.0, &[icon, info]);
        let end: Vec<NodeId> = [managed, remove, switch].into_iter().flatten().collect();
        ui.add_all(row, &end);
        ui.add_class(row, "mod-row");
        ui.set_alignment(row, Pos::CenterLeft);
        (row, row)
    };
    ui.set_opacity(row, if disabled { 0.5 } else { 1.0 });
    (row, holder)
}

/// "by CaffeineMC" from the mod jar's fabric.mod.json (read once in the background, cached per file and date).
fn author_label(ui: &mut Ui, file: &Path, project_id: Option<&str>) -> NodeId {
    let label = widgets::label(ui, "", &["mod-author"]);
    ui.set_min_width(label, 0.0);
    ui.set_text_overrun(label, Overrun::Ellipsis);
    let Ok(modified) = std::fs::metadata(file).and_then(|m| m.modified()) else { return label };
    let stamp = modified.duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis());
    let key = format!("{}@{stamp}", file.display());
    if let Some(cached) = AUTHORS.with(|a| a.borrow().get(&key).cloned()) {
        ui.set_text(label, &if cached.is_empty() { String::new() } else { format!("by {cached}") });
        return label;
    }
    let (file, project) = (file.to_path_buf(), project_id.map(str::to_string));
    widgets::background(
        ui,
        move || {
            let mut authors = read_authors(&file).unwrap_or_default();
            if authors.is_empty() {
                // packs, shaders and mods without authors in their file: the Modrinth project's owner
                if let Some(p) = project {
                    authors = modrinth::owner(&p);
                }
            }
            authors
        },
        move |ui, authors| {
            AUTHORS.with(|a| a.borrow_mut().insert(key, authors.clone()));
            if ui.exists(label) {
                ui.set_text(label, &if authors.is_empty() { String::new() } else { format!("by {authors}") });
            }
        },
    );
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
            ui.set_text(badge, "Update");
            ui.install_tooltip(badge, Tooltip::new(&format!("Update to {}", newest.version_number.clone().unwrap_or_default())));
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
fn version_chip(ui: &mut Ui, pack: &Rc<Pack>, asset: &InstalledAsset, on_pick: Rc<dyn Fn(&mut Ui, ProjectVersion)>) -> NodeId {
    // "v1.2.3", but a version that starts with letters ("mc26.2-0.9") stays as it is
    let number = asset.version_number.clone().unwrap_or_default();
    let chip = ui.button(&if number.starts_with(|c: char| c.is_ascii_digit()) { format!("v{number}") } else { number });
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
