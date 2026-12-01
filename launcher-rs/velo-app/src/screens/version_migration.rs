//! `ui/VersionMigration`: the header's version switcher and moving a profile with its mods, packs and settings to
//! another Minecraft version.

use crate::screens::instance::install;
use crate::shell::popover;
use crate::{data, skeleton, widgets};
use std::cell::{Cell, RefCell};
use std::path::{Path, PathBuf};
use std::rc::Rc;
use velo_core::data::installed_assets::{self, InstalledAsset, Kind};
use velo_core::env::Env;
use velo_core::instance::{store, Instance};
use velo_core::modrinth::{self, ProjectVersion};
use velo_core::version;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

/// One installed file and what happens to it on the target.
#[derive(Clone)]
struct Item {
    kind: Kind,
    file: PathBuf,
    asset: Option<InstalledAsset>,
    disabled: bool,
    target: Option<ProjectVersion>,
    checked: bool,
}

impl Item {
    fn title(&self) -> String {
        match &self.asset {
            Some(a) => a.title.clone().unwrap_or_default(),
            None => file_name(&self.file).replace(".disabled", ""),
        }
    }

    fn moves(&self) -> bool {
        self.target.is_some()
    }

    /// Resource and shader packs work across versions: without a newer download they come along as they are.
    fn pack(&self) -> bool {
        self.kind != Kind::Mod
    }
}

#[derive(Clone)]
struct Plan {
    target_version: String,
    items: Vec<Item>,
    extra_dependencies: Vec<ProjectVersion>,
}

type Done = Rc<dyn Fn(&mut Ui)>;

struct Flow {
    card: NodeId,
    instance: Instance,
    busy: Cell<bool>,
    close: Done,
    done: Done,
}

fn file_name(p: &Path) -> String {
    p.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default()
}

fn index_of(v: &str) -> i64 {
    version::ALL.iter().position(|x| x.id == v).map_or(-1, |i| i as i64)
}

fn heading(ui: &mut Ui, text: &str) -> NodeId {
    let l = widgets::label(ui, text, &["migrate-title"]);
    ui.set_wrap_text(l, true);
    l
}

fn muted(ui: &mut Ui, text: &str) -> NodeId {
    let l = widgets::label(ui, text, &["t-muted"]);
    ui.set_wrap_text(l, true);
    l
}

fn buttons(ui: &mut Ui, list: &[NodeId]) -> NodeId {
    let spacer = widgets::hspacer(ui);
    let row = ui.hbox(8.0, &[spacer]);
    ui.add_all(row, list);
    ui.set_alignment(row, Pos::CenterRight);
    row
}

/// `show(overlayHost, instance, onDone, target)`: `target` picked already goes straight to checking the mods for it.
pub fn show_with(ui: &mut Ui, overlay_host: NodeId, instance: &Instance, done: Done, target: Option<String>) {
    let card = ui.vbox(14.0, &[]);
    ui.add_classes(card, &["glass-panel", "modal-card", "migrate-card"]);
    ui.set_max_width(card, 620.0);
    ui.set_pref_width(card, 620.0);
    ui.set_max_height(card, 640.0);
    // never taller than the window (minus a margin), so the buttons stay reachable
    let fit = move |ui: &mut Ui, host: NodeId| {
        if ui.exists(card) {
            let h = (ui.height(host) - 60.0).min(640.0);
            ui.set_max_height(card, h);
        }
    };
    ui.listen(overlay_host, Prop::Height, fit);
    fit(ui, overlay_host);
    let backdrop = ui.stack(&[card]);
    ui.add_class(backdrop, "modal-backdrop");
    let close: Done = Rc::new(move |ui| {
        if !ui.exists(backdrop) {
            return;
        }
        let out = ui.fade(160.0, backdrop, None, Some(0.0));
        ui.set_on_finished(out, move |ui| {
            ui.remove(overlay_host, backdrop);
            ui.dispose(backdrop);
        });
        ui.play(out);
    });
    let flow = Rc::new(Flow { card, instance: instance.clone(), busy: Cell::new(false), close: close.clone(), done });
    {
        let flow = flow.clone();
        ui.on_mouse_clicked(backdrop, move |ui, e| {
            if e.target == backdrop && !flow.busy.get() {
                (flow.close)(ui);
            }
        });
    }
    ui.add(overlay_host, backdrop);
    if !crate::app::app().tour {
        ui.set_opacity(backdrop, 0.0);
        let fade_in = ui.fade(180.0, backdrop, None, Some(1.0));
        ui.play(fade_in);
        let pop = ui.scale_transition(260.0, card, (Some(0.96), Some(0.96)), (Some(1.0), Some(1.0)));
        ui.set_interpolator(pop, Interpolator::Spline(0.16, 1.0, 0.3, 1.0));
        ui.play(pop);
    }
    match target {
        Some(t) => analyze_step(ui, &flow, t),
        None => pick_step(ui, &flow),
    }
}

pub fn show(ui: &mut Ui, overlay_host: NodeId, instance: &Instance, done: Done) {
    show_with(ui, overlay_host, instance, done, None);
}

/// The header's version switcher: every version as a tile, the current one marked; "Switch to ..." checks the mods.
pub fn popover(ui: &mut Ui, anchor: NodeId, overlay_host: NodeId, instance: &Instance, done: Done) {
    let title = widgets::label(ui, "Switch version", &["panel-title"]);
    let note = widgets::label(ui, "MODS COME ALONG", &["home-card-note"]);
    let push = widgets::hspacer(ui);
    let head = ui.hbox(0.0, &[title, push, note]);
    ui.set_alignment(head, Pos::BaselineLeft);
    let grid = ui.grid();
    ui.set_hgap(grid, 6.0);
    ui.set_vgap(grid, 6.0);
    let text = widgets::label(ui, "", &["t-muted"]);
    ui.set_wrap_text(text, true);
    ui.set_hgrow(text, Priority::Always);
    let go = widgets::button(ui, "Switch", &["white-pill"]);
    ui.set_disable(go, true);
    ui.set_min_width(go, USE_PREF_SIZE);
    let picked: Rc<RefCell<Option<String>>> = Rc::default();
    let rings: Rc<RefCell<Vec<NodeId>>> = Rc::default();
    let all = &version::ALL;
    for (n, i) in (0..all.len()).rev().enumerate() {
        let id = all[i].id;
        let current = id == data::version_of(instance);
        let shade = widgets::region(ui, &["version-tile-shade"]);
        let name = widgets::label(ui, id, &["version-tile-name"]);
        let tag_text = if current {
            Some("CURRENT")
        } else if i == all.len() - 1 {
            Some("NEWEST")
        } else if id.starts_with("1.8") {
            Some("PVP")
        } else if id.starts_with("1.9") {
            Some("LEGACY")
        } else if id == "1.21.1" {
            Some("LTS")
        } else {
            None
        };
        let legacy = id.starts_with("1.8") || id.starts_with("1.9");
        let sub = widgets::label(ui, if current { "You are here" } else if legacy { "Velo legacy mod" } else { "Mods are checked first" }, &["version-tile-sub"]);
        let words = ui.vbox(1.0, &[name, sub]);
        ui.set_alignment(words, Pos::BottomLeft);
        ui.set_padding(words, (8.0, 10.0, 8.0, 10.0));
        let art = ui.image_view(None);
        ui.set_fit_width(art, 196.0);
        ui.set_fit_height(art, 74.0);
        ui.set_preserve_ratio(art, false);
        crate::screens::version_art::load(ui, id, move |ui, image| {
            if ui.exists(art) {
                ui.set_image(art, Some(image.clone()));
                crate::screens::version_art::crop(ui, art, &image, 196.0 / 74.0);
            }
        });
        let tile = ui.stack(&[art, shade, words]);
        if let Some(tag_text) = tag_text {
            let tag = widgets::label(ui, tag_text, &["version-tile-tag"]);
            ui.add_class(tag, if tag_text == "NEWEST" { "version-tile-tag-new" } else if current { "version-tile-tag-cur" } else { "version-tile-tag-red" });
            ui.set_child_alignment(tag, Pos::TopRight);
            ui.set_margin(tag, 7.0);
            ui.add(tile, tag);
        }
        ui.add_classes(tile, &["version-tile", "no-motion", if current { "version-tile-current" } else { "version-tile-pick" }]);
        let ring = widgets::region(ui, &["version-tile-ring"]);
        ui.set_mouse_transparent(ring, true);
        ui.set_visible(ring, false);
        ui.add(tile, ring);
        ui.set_min_size(tile, 196.0, 74.0);
        ui.set_max_size(tile, 196.0, 74.0);
        widgets::round_clip(ui, tile, 196.0, 74.0, 28.0);
        if !current {
            let (picked, rings) = (picked.clone(), rings.clone());
            ui.on_mouse_clicked(tile, move |ui, _| {
                *picked.borrow_mut() = Some(id.to_string());
                for r in rings.borrow().iter() {
                    ui.set_visible(*r, false);
                }
                ui.set_visible(ring, true);
                ui.set_disable(go, false);
                ui.set_text(go, &format!("Switch to {id}"));
                let words = if legacy { format!("A new {id} profile on the Velo legacy mod") } else { "Your mods are checked first".to_string() };
                ui.set_text(text, &words);
            });
        }
        rings.borrow_mut().push(ring);
        ui.grid_add(grid, tile, n % 2, n / 2, 1, 1);
    }
    // the button first, then what happens
    let foot = ui.hbox(10.0, &[go, text]);
    ui.set_alignment(foot, Pos::CenterLeft);
    ui.add_class(foot, "version-pop-foot");
    let content = ui.vbox(12.0, &[head, grid, foot]);
    let Some(popup) = popover::show(ui, anchor, content, popover::Side::BelowLeft, 430.0) else { return };
    let instance = instance.clone();
    ui.on_action(go, move |ui, _| {
        let target = picked.borrow().clone();
        if let Some(target) = target {
            ui.hide_popup(popup);
            show_with(ui, overlay_host, &instance, done.clone(), Some(target));
        }
    });
}

// ---- step 1: where to ----

fn pick_step(ui: &mut Ui, flow: &Rc<Flow>) {
    let instance = &flow.instance;
    let title = heading(ui, "Change Minecraft version");
    let sub = muted(ui, &format!("Move \"{}\" with its mods, packs and settings. You'll see what works before anything changes.", data::name_of(instance)));
    let targets = ui.flow(10.0, 10.0, &[]);
    let current = index_of(data::version_of(instance));
    let all = &version::ALL;
    for i in (0..all.len()).rev() {
        let id = all[i].id;
        if id == data::version_of(instance) {
            continue;
        }
        let up = i as i64 > current;
        let kind = widgets::label(ui, if up { "Upgrade" } else { "Downgrade" }, &["migrate-target-kind", if up { "migrate-up" } else { "migrate-down" }]);
        // the version's picture on top of the tile (Java builds a number label it never adds)
        let art = crate::screens::version_art::tile(ui, id, false, 200.0);
        let tile = ui.vbox(4.0, &[art, kind]);
        ui.add_class(tile, "migrate-target");
        if i == all.len() - 1 {
            let newest = widgets::label(ui, "Newest", &["version-tag-pill", "version-tag-newest"]);
            ui.add(tile, newest);
        }
        let flow2 = flow.clone();
        ui.on_mouse_clicked(tile, move |ui, _| analyze_step(ui, &flow2, id.to_string()));
        ui.add(targets, tile);
    }
    let cancel = ui.button("Cancel");
    let close = flow.close.clone();
    ui.on_action(cancel, move |ui, _| close(ui));
    // the version tiles scroll when they don't fit
    let scroll = ui.scroll_pane(Some(targets));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "migrate-scroll");
    ui.set_style(scroll, "-fx-background-color: transparent; -fx-background: transparent;");
    ui.set_vgrow(scroll, Priority::Always);
    let row = buttons(ui, &[cancel]);
    ui.rebuild(flow.card, &[title, sub, scroll, row]);
    if !crate::app::app().tour {
        ui_motion::stagger_children(ui, targets, 8);
    }
}

// ---- step 2: what works there ----

fn analyze_step(ui: &mut Ui, flow: &Rc<Flow>, target: String) {
    let title = heading(ui, &format!("{}  \u{2192}  {target}", data::version_of(&flow.instance)));
    let status = muted(ui, "Checking every mod and pack on Modrinth...");
    let progress = ui.progress_bar(0.0);
    ui.set_max_width(progress, MAX);
    ui.add_class(progress, "migrate-progress");
    let loading = skeleton::list(ui, 5);
    ui.rebuild(flow.card, &[title, status, progress, loading]);
    flow.busy.set(true);
    let env = crate::app::app().env.clone();
    let instance = flow.instance.clone();
    let handle = std::sync::Mutex::new(ui.handle());
    let flow = flow.clone();
    widgets::background(
        ui,
        move || {
            let sink = move |fraction: f64| handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| ui.set_progress(progress, fraction));
            checked(|| analyze(&env, &instance, &target, &sink))
        },
        move |ui, plan| {
            flow.busy.set(false);
            if !ui.exists(flow.card) {
                return;
            }
            match plan {
                Ok(plan) => review_step(ui, &flow, plan),
                // `whenComplete` with no plan: the text and a Back button on the same card
                Err(error) => {
                    ui.set_text(status, &failed_text(Some(&error)));
                    let back = ui.button("Back");
                    let flow2 = flow.clone();
                    ui.on_action(back, move |ui, _| pick_step(ui, &flow2));
                    let row = buttons(ui, &[back]);
                    ui.rebuild(flow.card, &[title, status, row]);
                }
            }
        },
    );
}

/// What a failed check says (`error == null ? "unknown error" : error.getMessage()`).
fn failed_text(error: Option<&str>) -> String {
    format!("Couldn't check the mods ({}).", error.unwrap_or("unknown error"))
}

/// Java's `supplyAsync(...).whenComplete((plan, error) -> ...)`: whatever `analyze` throws ends up as the error text,
/// where a panic on the worker would have left the card busy for good.
fn checked<T>(work: impl FnOnce() -> T) -> Result<T, String> {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(work)).map_err(|payload| {
        payload.downcast_ref::<&str>().map(|s| s.to_string()).or_else(|| payload.downcast_ref::<String>().cloned()).unwrap_or_default()
    })
}

fn managed(name: &str) -> bool {
    name.starts_with("velo-client-") || name.starts_with("fabric-api-") || name.starts_with("velo-addons-")
}

fn newest_first(project: &str, target: &str, kind: Kind) -> anyhow::Result<Vec<ProjectVersion>> {
    let mut v = modrinth::versions(project, Some(target), kind.modrinth_project_type(), "fabric")?;
    v.sort_by(|a, b| b.date_published.cmp(&a.date_published));
    Ok(v)
}

fn analyze(env: &Env, instance: &Instance, target: &str, progress: &(dyn Fn(f64) + Sync)) -> Plan {
    let id = data::id_of(instance);
    let mut todo = Vec::new();
    for kind in [Kind::Mod, Kind::ResourcePack, Kind::ShaderPack] {
        let known = installed_assets::as_map(installed_assets::load_all(env, id, kind));
        let Ok(files) = std::fs::read_dir(kind.folder(env, id)) else { continue };
        let mut files: Vec<PathBuf> = files.flatten().map(|e| e.path()).filter(|p| p.is_file() || kind != Kind::Mod && p.is_dir()).collect();
        files.sort();
        for file in files {
            let name = file_name(&file);
            let enabled = name.strip_suffix(".disabled").unwrap_or(&name).to_string();
            if kind == Kind::Mod && managed(&enabled) {
                continue; // the launcher puts the right ones in for the target
            }
            todo.push((kind, file, known.get(&enabled).cloned(), name.ends_with(".disabled")));
        }
    }
    let total = todo.len().max(1);
    let done = std::sync::atomic::AtomicUsize::new(0);
    // a few lookups at a time
    let next = std::sync::atomic::AtomicUsize::new(0);
    let results: Vec<std::sync::Mutex<Option<Item>>> = todo.iter().map(|_| std::sync::Mutex::new(None)).collect();
    std::thread::scope(|scope| {
        for _ in 0..6 {
            scope.spawn(|| loop {
                let i = next.fetch_add(1, std::sync::atomic::Ordering::SeqCst);
                let Some((kind, file, asset, disabled)) = todo.get(i) else { return };
                let mut item = Item { kind: *kind, file: file.clone(), asset: asset.clone(), disabled: *disabled, target: None, checked: false };
                if let Some(project) = asset.as_ref().and_then(|a| a.project_id.clone()) {
                    if let Ok(versions) = newest_first(&project, target, *kind) {
                        item.target = versions.into_iter().next();
                        item.checked = true;
                    }
                }
                *results[i].lock().unwrap_or_else(|e| e.into_inner()) = Some(item);
                let n = done.fetch_add(1, std::sync::atomic::Ordering::SeqCst) + 1;
                progress(n as f64 / total as f64);
            });
        }
    });
    let items: Vec<Item> = results.into_iter().filter_map(|m| m.into_inner().unwrap_or_else(|e| e.into_inner())).collect();
    // required dependencies of the new versions that nothing in the profile provides yet
    let mut planned: std::collections::HashSet<String> = items.iter().filter_map(|i| i.target.as_ref()).map(|t| t.project_id.clone()).collect();
    let mut extra = Vec::new();
    for item in &items {
        let Some(t) = item.target.as_ref().filter(|_| item.kind == Kind::Mod) else { continue };
        for dep in t.required_dependencies() {
            let Some(project) = dep.project_id.clone() else { continue };
            // already coming along (P7dR8mSH = Fabric API, which the launcher manages)
            if !planned.insert(project.clone()) || project == "P7dR8mSH" {
                continue;
            }
            // the Doctor reports a missing dependency on the first start
            if let Ok(versions) = newest_first(&project, target, Kind::Mod) {
                extra.extend(versions.into_iter().next());
            }
        }
    }
    Plan { target_version: target.to_string(), items, extra_dependencies: extra }
}

// ---- step 3: review and go ----

fn group(ui: &mut Ui, title: &str, style: &str, icon: &str, color: &str, items: &[Item], note: &dyn Fn(&Item) -> String) -> NodeId {
    let head = widgets::label(ui, &format!("{title}  \u{b7}  {}", items.len()), &["migrate-group-title"]);
    let glyph = icons::icon_width(ui, icon, 14.0, Rgba::web(color), 2.2);
    ui.set_graphic(head, Some(glyph));
    let rows = ui.vbox(2.0, &[]);
    for item in items {
        let name = widgets::label(ui, &item.title(), &["migrate-row-name"]);
        let kind = widgets::label(ui, match item.kind {
            Kind::ResourcePack => "Pack",
            Kind::ShaderPack => "Shader",
            _ => "Mod",
        }, &["migrate-row-kind"]);
        let spacer = widgets::hspacer(ui);
        let right = widgets::label(ui, &note(item), &["migrate-row-note"]);
        let row = ui.hbox(8.0, &[kind, name, spacer, right]);
        ui.set_alignment(row, Pos::CenterLeft);
        ui.add_class(row, "migrate-row");
        ui.add(rows, row);
    }
    let boxed = ui.vbox(6.0, &[head, rows]);
    ui.add_classes(boxed, &["migrate-group", style]);
    boxed
}

fn review_step(ui: &mut Ui, flow: &Rc<Flow>, plan: Plan) {
    let instance = &flow.instance;
    let target = plan.target_version.clone();
    let downgrade = index_of(&target) < index_of(data::version_of(instance));
    let pick = |f: &dyn Fn(&Item) -> bool| -> Vec<Item> { plan.items.iter().filter(|i| f(i)).cloned().collect() };
    let moving = pick(&|i| i.moves());
    let missing = pick(&|i| !i.moves() && i.checked && !i.pack());
    let unchecked = pick(&|i| !i.moves() && !i.checked && !i.pack());
    let packs_as_is = pick(&|i| !i.moves() && i.pack());
    let mods = plan.items.iter().filter(|i| i.kind == Kind::Mod).count();
    let mods_moving = moving.iter().filter(|i| i.kind == Kind::Mod).count();
    let title = heading(ui, &format!("{}  \u{2192}  {target}", data::version_of(instance)));
    let extra = plan.extra_dependencies.len();
    let summary = muted(ui, &if mods == 0 {
        "No mods to move - packs and settings come along.".to_string()
    } else {
        let more = if extra == 0 { String::new() } else { format!(", plus {extra} new dependencies they need") };
        format!("{mods_moving} of {mods} mods are available for {target}{more}.")
    });
    let kept = |item: &Item| if item.kind == Kind::Mod { "kept, disabled".to_string() } else { "kept as is".to_string() };
    let groups = ui.vbox(14.0, &[]);
    if !missing.is_empty() {
        let g = group(ui, &format!("Not available for {target} yet"), "migrate-missing", "warning", "#f7c04a", &missing, &kept);
        ui.add(groups, g);
    }
    if !unchecked.is_empty() {
        let g = group(ui, "Can't be checked (not on Modrinth)", "migrate-unknown", "info", "#A9A9B3", &unchecked, &kept);
        ui.add(groups, g);
    }
    if !packs_as_is.is_empty() {
        let g = group(ui, "Coming along as they are", "migrate-ok", "check", "#7dd3a0", &packs_as_is, &|_| format!("pack works on {target}"));
        ui.add(groups, g);
    }
    if !moving.is_empty() {
        let g = group(ui, "Moving", "migrate-ok", "check", "#7dd3a0", &moving, &|item| {
            let from = item.asset.as_ref().map_or_else(String::new, |a| format!("v{}  \u{2192}  ", a.version_number.clone().unwrap_or_default()));
            format!("{from}v{}", item.target.as_ref().and_then(|t| t.version_number.clone()).unwrap_or_default())
        });
        ui.add(groups, g);
    }
    let scroll = ui.scroll_pane(Some(groups));
    ui.set_fit_to_width(scroll, true);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let mode = ui.toggle_group();
    let copy = ui.radio_button(&format!("Make a copy for {target} (recommended - this profile stays as it is)"));
    let in_place = ui.radio_button("Change this profile");
    ui.set_toggle_group(copy, mode);
    ui.set_toggle_group(in_place, mode);
    ui.set_selected(copy, true);
    let worlds = ui.check_box(if downgrade { "Copy worlds too (opening a world in an older version can break it - the originals stay safe)" } else { "Copy worlds too" });
    ui.set_wrap_text(worlds, true);
    let world_note = muted(ui, if downgrade { "Changing this profile backs its worlds up first - an older version can break newer worlds." } else { "" });
    let sync = move |ui: &mut Ui, _: NodeId| {
        let on = ui.is_selected(in_place);
        ui.set_disable(worlds, on);
        ui.set_shown(world_note, on);
    };
    ui.listen(in_place, Prop::Selected, sync);
    sync(ui, in_place);
    let options = ui.vbox(8.0, &[copy, worlds, in_place, world_note]);
    ui.add_class(options, "migrate-options");
    let back = ui.button("Back");
    {
        let flow = flow.clone();
        ui.on_action(back, move |ui, _| pick_step(ui, &flow));
    }
    let go = widgets::button(ui, &format!("{}{target}", if downgrade { "Downgrade to " } else { "Move to " }), &["primary-button"]);
    {
        let (flow, plan) = (flow.clone(), plan.clone());
        ui.on_action(go, move |ui, _| {
            let (copy_on, worlds_on) = (ui.is_selected(copy), ui.is_selected(worlds));
            run_step(ui, &flow, plan.clone(), copy_on, worlds_on);
        });
    }
    let row = buttons(ui, &[back, go]);
    ui.rebuild(flow.card, &[title, summary, scroll, options, row]);
    if !crate::app::app().tour {
        ui_motion::stagger_children(ui, groups, 6);
    }
}

// ---- step 4: do it ----

fn run_step(ui: &mut Ui, flow: &Rc<Flow>, plan: Plan, copy: bool, copy_worlds: bool) {
    let title = heading(ui, &format!("{}{}{}", if copy { "Making your " } else { "Moving to " }, plan.target_version, if copy { " copy" } else { "" }));
    let status = muted(ui, "Starting...");
    let progress = ui.progress_bar(0.0);
    ui.set_max_width(progress, MAX);
    ui.add_class(progress, "migrate-progress");
    ui.rebuild(flow.card, &[title, status, progress]);
    flow.busy.set(true);
    let env = crate::app::app().env.clone();
    let instance = flow.instance.clone();
    let handle = std::sync::Mutex::new(ui.handle());
    let flow = flow.clone();
    let plan2 = plan.clone();
    widgets::background(
        ui,
        move || {
            let report = |text: String, fraction: f64| {
                handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
                    if ui.exists(status) {
                        ui.set_text(status, &text);
                        ui.set_progress(progress, fraction);
                    }
                });
            };
            execute(&env, &instance, &plan2, copy, copy_worlds, &report).map_err(|e| e.to_string())
        },
        move |ui, result| {
            flow.busy.set(false);
            if !ui.exists(flow.card) {
                return;
            }
            match result {
                Ok(result) => done_step(ui, &flow, &result, &plan),
                Err(e) => {
                    ui.set_text(status, &format!("Something went wrong: {e}{}", if copy { " - your original profile is untouched." } else { "" }));
                    let ok = ui.button("Close");
                    let close = flow.close.clone();
                    ui.on_action(ok, move |ui, _| close(ui));
                    let row = buttons(ui, &[ok]);
                    ui.set_children(flow.card, &[title, status, row]);
                    ui.dispose(progress);
                }
            }
        },
    );
}

fn copy_file(from: &Path, to: &Path) -> std::io::Result<()> {
    if from.is_file() {
        if let Some(parent) = to.parent() {
            std::fs::create_dir_all(parent)?;
        }
        std::fs::copy(from, to)?;
    }
    Ok(())
}

fn copy_tree(from: &Path, to: &Path) -> std::io::Result<()> {
    if !from.is_dir() {
        return Ok(());
    }
    for entry in std::fs::read_dir(from)? {
        let entry = entry?;
        let dest = to.join(entry.file_name());
        if entry.path().is_dir() {
            copy_tree(&entry.path(), &dest)?;
        } else {
            copy_file(&entry.path(), &dest)?;
        }
    }
    Ok(())
}

fn execute(env: &Env, source: &Instance, plan: &Plan, copy: bool, copy_worlds: bool, status: &dyn Fn(String, f64)) -> anyhow::Result<Instance> {
    use velo_core::instance::paths;
    let source_id = data::id_of(source);
    let target = if copy {
        status("Creating the profile...".into(), 0.02);
        let name = format!("{} ({})", data::name_of(source), plan.target_version);
        let icon = source.icon.clone().unwrap_or_default();
        let made = store::create_new(env, &name, &plan.target_version, icon)?;
        let made = made.with_settings(source.ram_min_mb, source.ram_max_mb, source.extra_jvm_args.clone());
        store::save(env, &made)?;
        let (from, to) = (paths::game_dir(env, source_id), paths::game_dir(env, data::id_of(&made)));
        status("Copying settings, servers and keybinds...".into(), 0.05);
        copy_tree(&from.join("config"), &to.join("config"))?;
        for file in ["options.txt", "servers.dat", "optionsof.txt", "optionsshaders.txt"] {
            copy_file(&from.join(file), &to.join(file))?;
        }
        if copy_worlds {
            status("Copying worlds...".into(), 0.08);
            copy_tree(&paths::saves_dir(env, source_id), &paths::saves_dir(env, data::id_of(&made)))?;
        }
        copy_file(&paths::icon_file(env, source_id), &paths::icon_file(env, data::id_of(&made)))?;
        made
    } else {
        let made = Instance { mc_version: Some(plan.target_version.clone()), ..source.clone() };
        if index_of(&plan.target_version) < index_of(data::version_of(source)) {
            status("Backing up worlds...".into(), 0.05);
            let stamp = velo_net::auth::session::now_millis();
            let backup = env.instance_dir(source_id).join("backups").join(format!("saves-{}-{stamp}", data::version_of(source)));
            copy_tree(&paths::saves_dir(env, source_id), &backup)?;
        }
        made
    };
    let target_id = data::id_of(&target).to_string();
    let total = (plan.items.len() + plan.extra_dependencies.len()).max(1) as f64;
    let mut done = 0.0;
    for item in &plan.items {
        done += 1.0;
        let folder = item.kind.folder(env, &target_id);
        std::fs::create_dir_all(&folder)?;
        let name = file_name(&item.file);
        let enabled = name.strip_suffix(".disabled").unwrap_or(&name).to_string();
        status(format!("{}{}...", if item.moves() { "Downloading " } else { "Keeping " }, item.title()), 0.1 + 0.88 * done / total);
        if let Some(version) = &item.target {
            let old = (!copy).then(|| enabled.clone());
            if !copy && item.disabled {
                // back to its enabled name so the update replaces it cleanly - and stays disabled afterwards
                std::fs::rename(&item.file, item.file.with_file_name(&enabled))?;
            }
            install::download_and_record_alert(env, &target_id, item.kind, &folder, version, old.as_deref(), &|_| {});
            if item.disabled {
                if let Some(f) = version.primary_file() {
                    let file = folder.join(&f.filename);
                    if file.exists() {
                        let _ = std::fs::rename(&file, folder.join(format!("{}.disabled", f.filename)));
                    }
                }
            }
        } else if item.kind == Kind::Mod {
            // made for the old version: kept, but off - it comes back on once there is an update
            let off = folder.join(format!("{enabled}.disabled"));
            if copy {
                std::fs::copy(&item.file, &off)?;
            } else if !item.disabled {
                std::fs::rename(&item.file, &off)?;
            }
            if let Some(asset) = &item.asset {
                let _ = installed_assets::record(env, &target_id, item.kind, asset.clone());
            }
        } else if copy {
            if item.file.is_dir() {
                copy_tree(&item.file, &folder.join(&name))?;
            } else {
                std::fs::copy(&item.file, folder.join(&name))?;
            }
            if let Some(asset) = &item.asset {
                let _ = installed_assets::record(env, &target_id, item.kind, asset.clone());
            }
        }
    }
    for dep in &plan.extra_dependencies {
        done += 1.0;
        status("Adding a dependency...".into(), 0.1 + 0.88 * done / total);
        install::download_and_record_alert(env, &target_id, Kind::Mod, &env.mods_dir(&target_id), dep, None, &|_| {});
    }
    if !copy {
        // the launcher's own jars for the old version go; the right ones are put in at the next start
        if let Ok(files) = std::fs::read_dir(env.mods_dir(&target_id)) {
            for p in files.flatten() {
                if managed(&p.file_name().to_string_lossy()) {
                    std::fs::remove_file(p.path())?;
                }
            }
        }
        store::save(env, &target)?;
    }
    status("Done".into(), 1.0);
    Ok(target)
}

fn done_step(ui: &mut Ui, flow: &Rc<Flow>, result: &Instance, plan: &Plan) {
    let glyph = icons::icon_width(ui, "check", 34.0, Rgba::web("#7dd3a0"), 3.0);
    let badge = ui.stack(&[glyph]);
    ui.add_class(badge, "migrate-done-badge");
    let title = heading(ui, &format!("\"{}\" is on {}", data::name_of(result), plan.target_version));
    let off = plan.items.iter().filter(|i| !i.moves() && i.kind == Kind::Mod).count();
    let note = muted(ui, &match off {
        0 => "Everything came along.".to_string(),
        1 => "1 mod is disabled until it's updated - you'll find them in the Mods list.".to_string(),
        n => format!("{n} mods are disabled until they're updated - you'll find them in the Mods list."),
    });
    let center = ui.vbox(12.0, &[badge, title, note]);
    ui.set_alignment(center, Pos::Center);
    ui.set_padding(center, (16.0, 0.0, 8.0, 0.0));
    let ok = widgets::button(ui, "Done", &["primary-button"]);
    let flow2 = flow.clone();
    ui.on_action(ok, move |ui, _| {
        (flow2.close)(ui);
        (flow2.done)(ui);
    });
    let row = buttons(ui, &[ok]);
    ui.rebuild(flow.card, &[center, row]);
    if !crate::app::app().tour {
        ui.set_scale(badge, 0.0);
        let pop = ui.scale_transition(420.0, badge, (None, None), (Some(1.0), Some(1.0)));
        ui.set_interpolator(pop, ui_motion::back_out());
        let rise = ui.translate(360.0, center, (None, Some(12.0)), (None, Some(0.0)));
        ui.set_interpolator(rise, ui_motion::EASE_OUT);
        let both = ui.parallel(vec![pop, rise]);
        ui.play(both);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_failed_check_says_why_and_never_hangs() {
        assert_eq!(failed_text(Some("boom")), "Couldn't check the mods (boom).");
        assert_eq!(failed_text(None), "Couldn't check the mods (unknown error).");
        assert_eq!(checked(|| 7), Ok(7));
        let hushed = std::panic::take_hook();
        std::panic::set_hook(Box::new(|_| {}));
        let text = checked(|| -> u8 { panic!("{}", "disk gone") });
        let literal = checked(|| -> u8 { panic!("no files") });
        std::panic::set_hook(hushed);
        assert_eq!(text, Err("disk gone".to_string()));
        assert_eq!(literal, Err("no files".to_string()));
    }
}
