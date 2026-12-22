//! The install half of `ui/InstanceDetailView`: `showVersionPicker` (with its dependency checklist), `installWithDependencies`,
//! `installVersion`, `downloadAndRecord`. The download runs on a worker thread; its answers come back to the UI thread.

use super::changelog;
use crate::screens::kit;
use crate::shell::toasts;
use crate::{data, skeleton, widgets};
use std::cell::RefCell;
use std::path::{Path, PathBuf};
use std::rc::Rc;
use std::sync::Mutex;
use velo_core::data::installed_assets::{self, InstalledAsset, Kind};
use velo_core::env::Env;
use velo_core::instance::Instance;
use velo_core::modrinth::{self, Dependency, ProjectVersion};
use velo_ui::prelude::*;

pub type Refresh = Rc<dyn Fn(&mut Ui)>;

/// `InstallPlan`: the version and the dependencies picked with it.
#[derive(Clone)]
pub struct InstallPlan {
    pub version: ProjectVersion,
    pub dependencies: Vec<ProjectVersion>,
}

/// `Downloader.ensure` for one version, then the record in `InstalledAssetStore`; the replaced file is kept in backups.
fn download_and_record_once(
    env: &Env,
    instance_id: &str,
    kind: Kind,
    folder: &Path,
    version: &ProjectVersion,
    old_filename: Option<&str>,
    on_progress: &(dyn Fn(f64) + Sync),
) -> anyhow::Result<()> {
    let Some(file) = version.primary_file() else { return Ok(()) };
    std::fs::create_dir_all(folder)?;
    let dest = folder.join(&file.filename);
    let total = file.size.max(1) as f64;
    let done = std::sync::atomic::AtomicU64::new(0);
    velo_core::download::ensure(env, &file.url, &dest, file.sha1(), file.size, &|n| {
        let sum = done.fetch_add(n, std::sync::atomic::Ordering::Relaxed) + n;
        on_progress((sum as f64 / total).min(1.0));
    })?;
    if let Some(project) = modrinth::project(&version.project_id) {
        let asset = InstalledAsset {
            project_id: Some(project.id.clone()),
            version_id: Some(version.id.clone()),
            filename: Some(file.filename.clone()),
            title: Some(project.title.clone()),
            description: Some(project.description.clone()),
            icon_url: project.icon_url.clone(),
            version_number: version.version_number.clone(),
            project_type: Some(kind.modrinth_project_type().to_string()),
            ..Default::default()
        };
        let _ = installed_assets::record(env, instance_id, kind, asset);
    }
    if let Some(old) = old_filename.filter(|o| *o != file.filename) {
        // Kept (not deleted) so a bad update can be undone by moving it back.
        let old_file = folder.join(old);
        if old_file.exists() {
            let backups = env.instance_dir(instance_id).join("backups").join(folder.file_name().unwrap_or_default());
            std::fs::create_dir_all(&backups)?;
            std::fs::rename(&old_file, backups.join(old))?;
        }
        let _ = installed_assets::forget(env, instance_id, kind, old);
        // the game knows packs by file name: the new file takes the old one's place (on, and where it was in the order)
        velo_core::pack_refs::renamed(&env.instance_dir(instance_id), kind, old, &file.filename);
    }
    Ok(())
}

static ASK: Mutex<Option<UiHandle>> = Mutex::new(None);

/// Lets `downloadAndRecord` (on its worker thread) ask the player a question: called once at start.
pub fn init(ui: &mut Ui) {
    *ASK.lock().unwrap_or_else(|e| e.into_inner()) = Some(ui.handle());
}

/// `askForAccess`: asks (on the UI thread, waiting for the answer) whether Velo may get write access to `folder`. Blocks the
/// calling worker thread: `download_and_record` must never run on the UI thread (every caller is a `widgets::background` job).
fn ask_for_access(folder: &Path, name: &str) -> bool {
    let Some(handle) = ASK.lock().unwrap_or_else(|e| e.into_inner()).clone() else { return false };
    let (answer, wait) = std::sync::mpsc::channel::<bool>();
    let (folder, name) = (folder.display().to_string(), name.to_string());
    handle.run_later(move |ui| {
        let give = ButtonType::new("Give access", 'O');
        let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Confirmation);
        dialog.title = "Permission needed".into();
        dialog.header_text = Some(format!("Velo needs permission to install {name}"));
        dialog.content_text = Some(format!(
            "Windows (or another program) doesn't let Velo write to\n{folder}\n\nGive access? Your system asks once to confirm, then the install runs again."
        ));
        dialog.buttons = vec![give.clone(), ButtonType::cancel()];
        ui.show_alert(crate::app::app().shell().win, dialog, move |_, result| {
            let _ = answer.send(result.as_ref() == Some(&give));
        });
    });
    wait.recv().unwrap_or(false)
}

/// `downloadAndRecord`: tried twice; a folder the launcher may not write is explained. Runs off the UI thread.
pub fn download_and_record(
    env: &Env,
    instance_id: &str,
    kind: Kind,
    folder: &Path,
    version: &ProjectVersion,
    old_filename: Option<&str>,
    on_progress: &(dyn Fn(f64) + Sync),
) -> Result<(), String> {
    let name = version.primary_file().map_or_else(|| version.version_number.clone().unwrap_or_default(), |f| f.filename.clone());
    for attempt in 0..2 {
        match download_and_record_once(env, instance_id, kind, folder, version, old_filename, on_progress) {
            Ok(()) => return Ok(()),
            Err(e) => {
                let permission = velo_system::folder_access::is_permission_problem(e.as_ref());
                velo_system::log::warn(format!("Installing {name} into {} failed (attempt {})", folder.display(), attempt + 1), Some(&e));
                if attempt == 0 && permission {
                    if ask_for_access(folder, &name) && velo_system::folder_access::grant(folder) {
                        continue;
                    }
                } else if attempt == 0 {
                    std::thread::sleep(std::time::Duration::from_millis(1500));
                    continue;
                }
                return Err(if permission { format!("Velo isn't allowed to write to {}.", folder.display()) } else { e.to_string() });
            }
        }
    }
    Ok(())
}

/// `downloadAndRecord` for the callers that have no bar of their own (dependencies, "Update all", a picked version, a profile's
/// version change): Java shows "Couldn't install X" itself, from whatever thread.
pub fn download_and_record_alert(
    env: &Env,
    instance_id: &str,
    kind: Kind,
    folder: &Path,
    version: &ProjectVersion,
    old_filename: Option<&str>,
    on_progress: &(dyn Fn(f64) + Sync),
) {
    if let Err(why) = download_and_record(env, instance_id, kind, folder, version, old_filename, on_progress) {
        let name = version.primary_file().map_or_else(|| version.version_number.clone().unwrap_or_default(), |f| f.filename.clone());
        let handle = ASK.lock().unwrap_or_else(|e| e.into_inner()).clone();
        if let Some(handle) = handle {
            handle.run_later(move |ui| {
                let title = format!("Couldn't install {name}");
                kit::inform(ui, AlertType::Error, &title, Some(&title), &why);
            });
        }
    }
}

fn progress_to(ui: &mut Ui, bar: NodeId) -> impl Fn(f64) + Send + Sync + 'static {
    let handle = Mutex::new(ui.handle());
    move |fraction| handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| ui.set_progress(bar, fraction))
}

fn show_bar(ui: &mut Ui, bar: NodeId, on: bool) {
    ui.set_visible(bar, on);
    ui.set_managed(bar, on);
}

/// `installVersion`: one version into `folder`, its bar showing the progress.
pub fn install_version(ui: &mut Ui, instance: &Instance, kind: Kind, folder: PathBuf, version: ProjectVersion, old: Option<String>, bar: NodeId, refresh: Refresh) {
    if version.primary_file().is_none() {
        return;
    }
    ui.set_progress(bar, 0.0);
    show_bar(ui, bar, true);
    let env = crate::app::app().env.clone();
    let id = data::id_of(instance).to_string();
    let progress = progress_to(ui, bar);
    let title = version.primary_file().map(|f| f.filename.clone()).unwrap_or_default();
    widgets::background(
        ui,
        move || download_and_record(&env, &id, kind, &folder, &version, old.as_deref(), &progress),
        move |ui, result| {
            if ui.exists(bar) {
                show_bar(ui, bar, false);
            }
            if let Err(why) = result {
                kit::inform(ui, AlertType::Error, &format!("Couldn't install {title}"), Some(&format!("Couldn't install {title}")), &why);
            }
            refresh(ui);
        },
    );
}

/// `installWithDependencies`.
pub fn install_with_dependencies(ui: &mut Ui, instance: &Instance, kind: Kind, folder: PathBuf, plan: InstallPlan, old: Option<String>, bar: NodeId, refresh: Refresh) {
    install_version(ui, instance, kind, folder, plan.version.clone(), old, bar, refresh.clone());
    if plan.dependencies.is_empty() {
        return;
    }
    let env = crate::app::app().env.clone();
    let id = data::id_of(instance).to_string();
    let mods = env.mods_dir(&id);
    widgets::background(
        ui,
        move || {
            for dep in &plan.dependencies {
                download_and_record_alert(&env, &id, Kind::Mod, &mods, dep, None, &|_| {});
            }
        },
        move |ui, ()| refresh(ui),
    );
}

/// `installPicked`: a version picked in a row's dropdown: switches to it and adds the required dependencies it needs.
pub fn install_picked(ui: &mut Ui, instance: &Instance, kind: Kind, folder: PathBuf, version: ProjectVersion, old: String, refresh: Refresh) {
    let app = crate::app::app();
    let number = version.version_number.clone().unwrap_or_default();
    toasts::show(ui, app.content(), "download", "#7dbbff", &format!("Switching to {number}"));
    let env = app.env.clone();
    let (id, mc) = (data::id_of(instance).to_string(), data::version_of(instance).to_string());
    widgets::background(
        ui,
        move || {
            let deps: Vec<ProjectVersion> = if kind == Kind::Mod {
                let required: Vec<Dependency> = version.required_dependencies().cloned().collect();
                resolve_rows(&env, &id, &mc, &required).into_iter().filter(|r| !r.already_installed).filter_map(|r| r.resolved).collect()
            } else {
                Vec::new()
            };
            download_and_record_alert(&env, &id, kind, &folder, &version, Some(&old), &|_| {});
            let mods = env.mods_dir(&id);
            for dep in &deps {
                download_and_record_alert(&env, &id, Kind::Mod, &mods, dep, None, &|_| {});
            }
            deps.len()
        },
        move |ui, deps| {
            let app = crate::app::app();
            let more = match deps {
                0 => String::new(),
                1 => " (+1 dependency)".to_string(),
                n => format!(" (+{n} dependencies)"),
            };
            toasts::show(ui, app.content(), "check", "#7dd3a0", &format!("Now on {number}{more}"));
            refresh(ui);
        },
    );
}

// ---- the version picker ----

struct Row {
    project_id: String,
    title: String,
    resolved: Option<ProjectVersion>,
    already_installed: bool,
}

fn newest_compatible(project: &str, mc: &str) -> Option<ProjectVersion> {
    modrinth::versions(project, Some(mc), "mod", "fabric").ok()?.into_iter().max_by(|a, b| a.date_published.cmp(&b.date_published))
}

fn resolve_rows(env: &Env, instance_id: &str, mc: &str, required: &[Dependency]) -> Vec<Row> {
    let installed: std::collections::HashSet<String> =
        installed_assets::load_all(env, instance_id, Kind::Mod).into_iter().filter_map(|a| a.project_id).collect();
    required
        .iter()
        .filter_map(|dep| {
            let project_id = dep.project_id.clone()?;
            let already = installed.contains(&project_id);
            let title = modrinth::project(&project_id).map_or_else(|| project_id.clone(), |p| p.title);
            let resolved = if already {
                None
            } else {
                match &dep.version_id {
                    Some(v) => modrinth::version(v),
                    None => newest_compatible(&project_id, mc),
                }
            };
            Some(Row { project_id, title, resolved, already_installed: already })
        })
        .collect()
}

/// `DependencyChecklist`: one row per required dependency of the picked version; each has its own check box.
struct Checklist {
    node: NodeId,
    boxes: Rc<RefCell<Vec<(NodeId, ProjectVersion)>>>,
    generation: Rc<std::cell::Cell<u32>>,
}

impl Checklist {
    fn refresh(&self, ui: &mut Ui, instance: &Instance, for_version: &ProjectVersion) {
        self.boxes.borrow_mut().clear();
        let required: Vec<Dependency> = for_version.required_dependencies().cloned().collect();
        let generation = self.generation.get() + 1;
        self.generation.set(generation);
        if required.is_empty() {
            ui.rebuild(self.node, &[]);
            return;
        }
        let checking = ui.label("Checking dependencies");
        ui.rebuild(self.node, &[checking]);
        let env = crate::app::app().env.clone();
        let (id, mc) = (data::id_of(instance).to_string(), data::version_of(instance).to_string());
        let (node, boxes, current) = (self.node, self.boxes.clone(), self.generation.clone());
        widgets::background(
            ui,
            move || resolve_rows(&env, &id, &mc, &required),
            move |ui, rows| {
                if !ui.exists(node) || current.get() != generation {
                    return;
                }
                ui.rebuild(node, &[]);
                if rows.is_empty() {
                    return;
                }
                let header = ui.label("Dependencies");
                ui.set_font(header, FontSpec::new("Geist", 12.0).weight(700));
                ui.add(node, header);
                for row in rows {
                    let line = if row.already_installed {
                        ui.label(&format!("\u{2713} {} (already installed)", row.title))
                    } else if let Some(v) = row.resolved {
                        let check = ui.check_box(&row.title);
                        ui.set_selected(check, true);
                        boxes.borrow_mut().push((check, v));
                        check
                    } else {
                        ui.label(&format!("\u{26a0} {} (no compatible version found)", row.title))
                    };
                    let _ = &row.project_id;
                    ui.add(node, line);
                }
            },
        );
    }

    fn chosen(&self, ui: &Ui) -> Vec<ProjectVersion> {
        self.boxes.borrow().iter().filter(|(c, _)| ui.is_selected(*c)).map(|(_, v)| v.clone()).collect()
    }
}

/// `showVersionPicker(overlayHost, theme, instance, title, versions, installedVersionId, projectType, onConfirm)`.
pub fn show_version_picker(
    ui: &mut Ui,
    overlay_host: NodeId,
    instance: &Instance,
    project_title: &str,
    versions: Vec<ProjectVersion>,
    installed_version_id: Option<String>,
    project_type: Option<String>,
    on_confirm: Rc<dyn Fn(&mut Ui, InstallPlan)>,
) {
    let heading = widgets::label(ui, &format!("Install {project_title}"), &[]);
    ui.set_font(heading, FontSpec::new("Geist", 16.0).weight(700));
    ui.set_text_fill(heading, super::packs::text_color());
    ui.set_wrap_text(heading, true);
    let subheading = widgets::label(ui, "Choose which version to install", &["section-subtitle"]);
    ui.set_text_fill(subheading, super::packs::text_color());
    let picked = Rc::new(std::cell::Cell::new(0usize));
    let row_name = widgets::label(ui, "Version", &["st-name"]);
    let push = widgets::hspacer(ui);
    let first = versions.first().and_then(|v| v.version_number.clone()).unwrap_or_default();
    let value = widgets::label(ui, &first, &["st-value"]);
    let chevron = icons::icon_width(ui, "chevron-right", 15.0, Rgba::web("#77707a"), 2.2);
    let version_row = ui.hbox(12.0, &[row_name, push, value, chevron]);
    ui.set_alignment(version_row, Pos::CenterLeft);
    ui.add_class(version_row, "nw-row");
    ui.set_cursor(version_row, Cursor::Hand);
    ui.set_focus_traversable(version_row, true);
    let node = ui.vbox(6.0, &[]);
    let checklist = Rc::new(Checklist { node, boxes: Rc::default(), generation: Rc::default() });
    let notes = ui.vbox(0.0, &[]);
    let versions = Rc::new(versions);
    let kind = project_type.clone().unwrap_or_else(|| "mod".into());
    let show_changelog = {
        let (versions, notes, installed, instance, at) = (versions.clone(), notes, installed_version_id.clone(), instance.clone(), picked.clone());
        Rc::new(move |ui: &mut Ui| {
            let Some(picked) = versions.get(at.get()) else { return };
            let mc = data::version_of(&instance).to_string();
            let view = changelog::between(ui, &picked.project_id, &mc, &kind, installed.as_deref(), picked);
            ui.rebuild(notes, &[view]);
        })
    };
    checklist.refresh(ui, instance, &versions[0]);
    show_changelog(ui);
    let content = ui.vbox(10.0, &[version_row, node, notes]);
    let scroll = ui.scroll_pane(Some(content));
    ui.set_fit_to_width(scroll, true);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let cancel = ui.button("Cancel");
    let install = widgets::button(ui, "Install", &["title-menu-button", "title-menu-button-primary", "button-compact"]);
    let spacer = widgets::hspacer(ui);
    let buttons = ui.hbox(8.0, &[spacer, cancel, install]);
    let card = ui.vbox(12.0, &[heading, subheading, scroll, buttons]);
    ui.add_classes(card, &["glass-panel", "modal-card"]);
    ui.set_max_width(card, 420.0);
    ui.set_pref_width(card, 420.0);
    ui.set_max_height(card, 560.0);
    let backdrop = ui.stack(&[card]);
    ui.add_class(backdrop, "modal-backdrop");
    ui.set_child_alignment(card, Pos::Center);
    ui.add(overlay_host, backdrop);
    // the other versions are a page of their own inside the card
    let open_list: Rc<dyn Fn(&mut Ui)> = {
        let (versions, picked, checklist, show, instance) = (versions.clone(), picked.clone(), checklist.clone(), show_changelog.clone(), instance.clone());
        Rc::new(move |ui| {
            let list = ui.vbox(4.0, &[]);
            let pages = ui.scroll_pane(Some(list));
            ui.set_fit_to_width(pages, true);
            ui.add_class(pages, "scroll-pane");
            ui.set_vgrow(pages, Priority::Always);
            let back = ui.button("Back");
            let title = widgets::label(ui, "Version", &["st-name"]);
            let head = ui.hbox(10.0, &[back, title]);
            ui.set_alignment(head, Pos::CenterLeft);
            let page = ui.vbox(12.0, &[head, pages]);
            ui.add_classes(page, &["glass-panel", "modal-card"]);
            ui.set_max_width(page, 420.0);
            ui.set_pref_width(page, 420.0);
            ui.set_max_height(page, 560.0);
            let leave: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| {
                ui.run_later(move |ui| {
                    if ui.exists(page) {
                        ui.remove(backdrop, page);
                        ui.dispose(page);
                        ui.set_shown(card, true);
                    }
                });
            });
            for (i, version) in versions.iter().enumerate().take(60) {
                let number = widgets::label(ui, version.version_number.as_deref().unwrap_or(""), &["st-name"]);
                let push = widgets::hspacer(ui);
                let check = icons::icon_width(ui, "check", 16.0, Rgba::web("#f5f3ee"), 2.4);
                ui.set_shown(check, i == picked.get());
                let row = ui.hbox(10.0, &[number, push, check]);
                ui.set_alignment(row, Pos::CenterLeft);
                ui.add_class(row, "nw-row");
                ui.toggle_class(row, "nw-on", i == picked.get());
                ui.set_cursor(row, Cursor::Hand);
                let (versions, picked, checklist, show, instance, leave) = (versions.clone(), picked.clone(), checklist.clone(), show.clone(), instance.clone(), leave.clone());
                ui.on_mouse_clicked(row, move |ui, _| {
                    picked.set(i);
                    let v = &versions[i];
                    ui.set_text(value, v.version_number.as_deref().unwrap_or(""));
                    checklist.refresh(ui, &instance, v);
                    show(ui);
                    leave(ui);
                });
                ui.add(list, row);
            }
            ui.on_action(back, move |ui, _| leave(ui));
            ui.set_shown(card, false);
            ui.set_child_alignment(page, Pos::Center);
            ui.add(backdrop, page);
        })
    };
    {
        let open = open_list.clone();
        ui.on_mouse_clicked(version_row, move |ui, _| open(ui));
    }
    ui.on_key_pressed(version_row, move |ui, e| {
        if matches!(e.key, KeyCode::Space | KeyCode::Enter) {
            e.consume();
            open_list(ui);
        }
    });
    let close = move |ui: &mut Ui| {
        ui.remove(overlay_host, backdrop);
        ui.dispose(backdrop);
    };
    ui.on_action(cancel, move |ui, _| close(ui));
    ui.on_mouse_clicked(backdrop, move |ui, e| {
        if e.target == backdrop {
            close(ui);
        }
    });
    ui.on_action(install, move |ui, _| {
        let Some(version) = versions.get(picked.get()).cloned() else { return };
        let plan = InstallPlan { version, dependencies: checklist.chosen(ui) };
        close(ui);
        on_confirm(ui, plan);
    });
    let _ = skeleton::list;
}
