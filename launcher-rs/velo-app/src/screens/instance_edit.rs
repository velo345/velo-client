//! `ui/InstanceEditDialog` (new / edit a profile) and `LauncherApp.createNewProfile` / `editInstance` / `applyIconChoice`.

use crate::screens::parts::{self, Kind as Button};
use crate::screens::version_art;
use crate::{data, profiles, widgets};
use std::cell::{Cell, RefCell};
use std::path::PathBuf;
use std::rc::Rc;
use velo_core::instance::{builtin_icons, paths, store, Icon, Instance};
use velo_core::version;
use velo_ui::prelude::*;

pub struct EditResult {
    pub name: String,
    pub mc_version: String,
    pub icon: Icon,
    pub custom_icon_source: Option<PathBuf>,
    /// A Fabric Loader build other than the one Velo is tested with (new profiles only).
    pub loader: Option<String>,
}

const WIDTH: f64 = 724.0;
/// An existing profile's page: as wide as its row of pictures needs.
const EDIT_WIDTH: f64 = 628.0;
const ICON: f64 = 48.0;
const CARD: f64 = 196.0;

/// What the pages of the dialog share.
struct State {
    version: RefCell<String>,
    loader: RefCell<Option<String>>,
    step: Cell<usize>,
}

/// Click, Enter or Space.
fn on_press(ui: &mut Ui, node: NodeId, action: Rc<dyn Fn(&mut Ui)>) {
    ui.set_focus_traversable(node, true);
    ui.set_cursor(node, Cursor::Hand);
    let act = action.clone();
    ui.on_mouse_clicked(node, move |ui, _| act(ui));
    ui.on_key_pressed(node, move |ui, e| {
        if matches!(e.key, KeyCode::Space | KeyCode::Enter) {
            e.consume();
            action(ui);
        }
    });
}

fn scrolled(ui: &mut Ui, content: NodeId) -> NodeId {
    let scroll = ui.scroll_pane(Some(content));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    scroll
}

/// The versions as picture cards, newest first; a click picks one and goes on.
fn version_cards(ui: &mut Ui, state: &Rc<State>, then: Rc<dyn Fn(&mut Ui)>) -> NodeId {
    let flow = ui.flow(14.0, 14.0, &[]);
    ui.set_pref_wrap_length(flow, WIDTH - 40.0);
    let all = &version::ALL;
    let cards: Rc<RefCell<Vec<(&'static str, NodeId)>>> = Rc::default();
    for i in (0..all.len()).rev() {
        let id = all[i].id;
        let tile = version_art::tile(ui, id, i == all.len() - 1, CARD);
        ui.add_class(tile, "nw-card");
        ui.toggle_class(tile, "nw-on", *state.version.borrow() == id);
        cards.borrow_mut().push((id, tile));
        let (state, cards, then) = (state.clone(), cards.clone(), then.clone());
        on_press(ui, tile, Rc::new(move |ui| {
            if *state.version.borrow() != id {
                *state.version.borrow_mut() = id.to_string();
                *state.loader.borrow_mut() = None;
            }
            for (other, node) in cards.borrow().iter() {
                ui.toggle_class(*node, "nw-on", *other == id);
            }
            then(ui);
        }));
        ui.add(flow, tile);
    }
    scrolled(ui, flow)
}

/// The loader builds for the picked version: the tested one first, the others below. Picking one goes on.
fn loader_rows(ui: &mut Ui, state: &Rc<State>, then: Rc<dyn Fn(&mut Ui)>) -> NodeId {
    let list = ui.vbox(4.0, &[]);
    let mc = state.version.borrow().clone();
    let Ok(version) = version::GameVersion::by_id(&mc) else { return scrolled(ui, list) };
    let brand = if version.ornithe { "Ornithe, Fabric Loader" } else { "Fabric Loader" };
    let rows: Rc<RefCell<Vec<(Option<String>, NodeId, NodeId)>>> = Rc::default();
    let add: Rc<dyn Fn(&mut Ui, Option<String>, &str, &str)> = {
        let (state, rows, then) = (state.clone(), rows.clone(), then.clone());
        Rc::new(move |ui, pick, number, note| {
            let name = widgets::label(ui, &format!("{brand} {number}"), &["st-name"]);
            let note = widgets::label(ui, note, &["nw-note"]);
            let push = widgets::hspacer(ui);
            let check = icons::icon_width(ui, "check", 16.0, Rgba::web("#f5f3ee"), 2.4);
            let chevron = icons::icon_width(ui, "chevron-right", 15.0, Rgba::web("#77707a"), 2.2);
            let row = ui.hbox(10.0, &[name, note, push, check, chevron]);
            ui.set_alignment(row, Pos::CenterLeft);
            ui.add_class(row, "nw-row");
            let on = *state.loader.borrow() == pick;
            ui.set_shown(check, on);
            ui.toggle_class(row, "nw-on", on);
            rows.borrow_mut().push((pick.clone(), row, check));
            let (state, rows, then) = (state.clone(), rows.clone(), then.clone());
            on_press(ui, row, Rc::new(move |ui| {
                *state.loader.borrow_mut() = pick.clone();
                for (other, node, check) in rows.borrow().iter() {
                    ui.toggle_class(*node, "nw-on", *other == pick);
                    ui.set_shown(*check, *other == pick);
                }
                then(ui);
            }));
            ui.add(list, row);
        })
    };
    add(ui, None, version.fabric_loader, "Recommended");
    let status = widgets::label(ui, "Looking for other builds", &["st-hint"]);
    ui.set_padding(status, (8.0, 0.0, 0.0, 10.0));
    ui.add(list, status);
    let tour = crate::app::app().tour;
    widgets::background(
        ui,
        move || if tour { None } else { velo_core::meta::available_loaders(&mc).ok() },
        move |ui, builds| {
            if !ui.exists(status) {
                return;
            }
            let Some(builds) = builds else {
                ui.set_text(status, "Other builds can't be listed right now.");
                return;
            };
            ui.remove(list, status);
            for build in builds.iter().filter(|b| b.version != version.fabric_loader).take(30) {
                add(ui, Some(build.version.clone()), &build.version, if build.stable { "" } else { "Beta" });
            }
        },
    );
    scrolled(ui, list)
}

/// The built-in pictures and an own PNG; returns the picker, the choices and the chosen file.
#[allow(clippy::type_complexity)]
fn icon_picker(ui: &mut Ui, initial: Option<&Icon>, current: Option<PathBuf>) -> (NodeId, Vec<(NodeId, Icon)>, Rc<RefCell<Option<PathBuf>>>) {
    let app = crate::app::app();
    let accent = widgets::argb(app.theme().accent_start);
    let accent_end = widgets::argb(app.theme().accent_end);
    let group = ui.toggle_group();
    // one row edge to edge: equal tiles, the room between them shared
    let picker = ui.hbox(0.0, &[]);
    ui.set_alignment(picker, Pos::CenterLeft);
    let custom_file: Rc<RefCell<Option<PathBuf>>> = Rc::default();
    let initial_kind = initial.and_then(|i| i.kind.clone());
    let initial_value = initial.and_then(|i| i.value.clone());
    let mut choices: Vec<(NodeId, Icon)> = Vec::new();
    for id in builtin_icons::IDS {
        let button = ui.toggle_button("");
        ui.set_toggle_group(button, group);
        ui.add_class(button, "ie-icon");
        let art = widgets::builtin_icon(ui, id, ICON - 12.0, accent, accent_end);
        ui.set_graphic(button, Some(art));
        if initial_kind.as_deref() == Some("BUILTIN") && initial_value.as_deref() == Some(id) {
            ui.set_selected(button, true);
        }
        let gap = widgets::hspacer(ui);
        ui.set_min_width(gap, 6.0);
        ui.add_all(picker, &[button, gap]);
        choices.push((button, Icon::builtin(id)));
    }
    // the same tile as the others: an upload mark, or your picture once there is one
    let custom = ui.toggle_button("");
    ui.set_toggle_group(custom, group);
    ui.add_class(custom, "ie-icon");
    ui.install_tooltip(custom, Tooltip::new("Own picture"));
    let mark = icons::icon(ui, "upload", 18.0, Rgba::web("#cfccc5"));
    ui.set_graphic(custom, Some(mark));
    let preview = move |ui: &mut Ui, file: &std::path::Path| {
        let view = ui.image_view(None);
        crate::res::file_into(ui, view, file, (ICON - 12.0) * 2.0, (ICON - 12.0) * 2.0);
        ui.set_fit_width(view, ICON - 12.0);
        ui.set_fit_height(view, ICON - 12.0);
        widgets::round_clip(ui, view, ICON - 12.0, ICON - 12.0, 16.0);
        ui.set_graphic(custom, Some(view));
    };
    if let Some(file) = current.filter(|f| initial_kind.as_deref() == Some("CUSTOM") && f.is_file()) {
        preview(ui, &file);
    }
    if initial_kind.as_deref() == Some("CUSTOM") {
        ui.set_selected(custom, true);
    }
    {
        let file = custom_file.clone();
        ui.on_action(custom, move |ui, _| {
            let chooser = FileChooser::new("Choose a profile icon (PNG)").filter("PNG image", &["*.png"]);
            let file = file.clone();
            ui.show_open_dialog(chooser, move |ui, picked| match picked {
                Some(p) => {
                    preview(ui, &p);
                    *file.borrow_mut() = Some(p);
                    ui.set_selected(custom, true);
                }
                None if file.borrow().is_none() => ui.set_selected(custom, false),
                None => {}
            });
        });
    }
    ui.add(picker, custom);
    choices.push((custom, Icon::custom()));
    if !choices.iter().any(|(b, _)| ui.is_selected(*b)) {
        ui.set_selected(choices[0].0, true);
    }
    (picker, choices, custom_file)
}

/// `InstanceEditDialog.show`: a new profile step by step (version, loader, name); an existing one on one page, its
/// version behind a row.
pub fn show(ui: &mut Ui, title: &str, initial_name: &str, initial_version: Option<&str>, initial_icon: Option<Icon>, done: impl FnOnce(&mut Ui, EditResult) + 'static) {
    open(ui, title, initial_name, initial_version, initial_icon, None, done);
}

/// [`show`], with the profile's own picture for its tile.
fn open(ui: &mut Ui, title: &str, initial_name: &str, initial_version: Option<&str>, initial_icon: Option<Icon>, picture: Option<PathBuf>, done: impl FnOnce(&mut Ui, EditResult) + 'static) {
    let app = crate::app::app();
    let host = app.shell().layers;
    let creating = initial_name.trim().is_empty();
    let newest = version::ALL[version::ALL.len() - 1].id;
    let state = Rc::new(State { version: RefCell::new(initial_version.unwrap_or(newest).to_string()), loader: RefCell::new(None), step: Cell::new(if creating { 0 } else { 2 }) });

    let backdrop = ui.stack(&[]);
    ui.add_class(backdrop, "st-backdrop");
    let close: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| {
        if ui.exists(backdrop) {
            ui.remove(host, backdrop);
            ui.dispose(backdrop);
        }
    });

    // ---- the name page ----
    let name = ui.text_field(initial_name);
    ui.set_prompt_text(name, "Profile name, e.g. Survival Modpack");
    ui.add_class(name, "v-field");
    let name_label = widgets::label(ui, "Name", &["st-name"]);
    let icon_label = widgets::label(ui, "Icon", &["st-name"]);
    let (picker, choices, custom_file) = icon_picker(ui, initial_icon.as_ref(), picture);
    // the default icon is the picture of the picked version
    let default_tile = choices.iter().find(|(_, i)| i.value.as_deref() == Some(builtin_icons::DEFAULT)).map(|(b, _)| *b);
    let version_row = {
        let label = widgets::label(ui, "Minecraft", &["st-name"]);
        let push = widgets::hspacer(ui);
        let value = widgets::label(ui, &state.version.borrow(), &["st-value"]);
        let chevron = icons::icon_width(ui, "chevron-right", 15.0, Rgba::web("#77707a"), 2.2);
        let row = ui.hbox(12.0, &[label, push, value, chevron]);
        ui.set_alignment(row, Pos::CenterLeft);
        ui.add_class(row, "nw-row");
        ui.add_class(row, "ie-row");
        ui.set_shown(row, !creating);
        (row, value)
    };
    let summary = widgets::label(ui, "", &["st-hint"]);
    ui.set_shown(summary, creating);
    let name_page = ui.vbox(8.0, &[name_label, name, icon_label, picker, version_row.0, summary]);
    ui.set_margin(icon_label, (6.0, 0.0, 0.0, 0.0));
    ui.set_margin(version_row.0, (6.0, 0.0, 0.0, 0.0));

    // ---- the frame ----
    let heading = widgets::label(ui, title, &["nw-title"]);
    let steps = ui.hbox(6.0, &[]);
    ui.set_alignment(steps, Pos::CenterLeft);
    let step_labels: Vec<NodeId> = ["Version", "Loader", "Name"]
        .iter()
        .enumerate()
        .map(|(i, text)| {
            let l = widgets::label(ui, &format!("{}  {text}", i + 1), &["nw-step"]);
            ui.add(steps, l);
            l
        })
        .collect();
    ui.set_shown(steps, creating);
    let body = ui.stack(&[]);
    ui.set_vgrow(body, Priority::Always);
    let cancel = parts::button(ui, "Cancel", Button::Plain, {
        let close = close.clone();
        move |ui| close(ui)
    });
    let back = parts::button(ui, "Back", Button::Plain, |_| {});
    let next = parts::button(ui, "Next", Button::White, |_| {});
    let finish = parts::button(ui, if creating { "Create profile" } else { "Save" }, Button::Primary, |_| {});
    let push = widgets::hspacer(ui);
    let footer = ui.hbox(8.0, &[push, cancel, back, next, finish]);
    ui.set_alignment(footer, Pos::CenterRight);
    let space = widgets::hspacer(ui);
    let x = parts::icon_button(ui, "x", "Close", {
        let close = close.clone();
        move |ui, _| close(ui)
    });
    ui.add_classes(x, &["v-close", "v-escape"]);
    let top = ui.hbox(10.0, &[heading, space, x]);
    ui.set_alignment(top, Pos::CenterLeft);
    let panel = ui.vbox(14.0, &[top, steps, body, footer]);
    ui.add_class(panel, "st-panel");
    ui.add_class(panel, "nw-panel");
    // The name page is as tall as what is on it; the version and loader lists take the window's height.
    let size: Rc<dyn Fn(&mut Ui)> = {
        let state = state.clone();
        Rc::new(move |ui| {
            if !ui.exists(panel) {
                return;
            }
            let compact = state.step.get() == 2;
            let width = if creating || !compact { WIDTH } else { EDIT_WIDTH };
            ui.set_pref_width(panel, width);
            ui.set_max_width(panel, width);
            let window = ui.height(host);
            let tall = (window - 80.0).min(640.0);
            ui.set_pref_height(panel, if compact || window <= 0.0 { USE_COMPUTED_SIZE } else { tall });
            ui.set_max_height(panel, if compact || window <= 0.0 { USE_PREF_SIZE } else { tall });
        })
    };

    // draws the step the state says
    let draw: Rc<RefCell<Option<Rc<dyn Fn(&mut Ui)>>>> = Rc::default();
    let go: Rc<dyn Fn(&mut Ui, usize)> = {
        let (state, draw) = (state.clone(), draw.clone());
        Rc::new(move |ui, step| {
            state.step.set(step);
            let draw = draw.clone();
            // after the click that asked for it: the page it came from is taken away
            ui.run_later(move |ui| {
                let f = draw.borrow().clone();
                if let Some(f) = f {
                    f(ui);
                }
            });
        })
    };
    // on an existing profile the version page is a detour from the name page
    let picking = Rc::new(Cell::new(false));
    {
        let (state, go, picking, version_value) = (state.clone(), go.clone(), picking.clone(), version_row.1);
        let size = size.clone();
        let draw_now: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| {
            if !ui.exists(body) {
                return;
            }
            let step = state.step.get();
            let page = match step {
                0 => {
                    let go = go.clone();
                    let picking = picking.clone();
                    version_cards(ui, &state, Rc::new(move |ui| {
                        if picking.replace(false) {
                            go(ui, 2);
                        } else {
                            go(ui, 1);
                        }
                    }))
                }
                1 => {
                    let go = go.clone();
                    loader_rows(ui, &state, Rc::new(move |ui| go(ui, 2)))
                }
                _ => {
                    ui.set_text(version_value, &state.version.borrow());
                    let mc = state.version.borrow().clone();
                    let loader = state.loader.borrow().clone().or_else(|| version::GameVersion::by_id(&mc).ok().map(|v| v.fabric_loader.to_string())).unwrap_or_default();
                    ui.set_text(summary, &format!("Minecraft {mc} with Fabric Loader {loader}"));
                    if let Some((tile, art)) = default_tile.and_then(|tile| Some((tile, version_art::square(ui, &mc, ICON - 12.0)?))) {
                        ui.set_graphic(tile, Some(art));
                    }
                    name_page
                }
            };
            for child in ui.children(body) {
                ui.remove(body, child);
                if child != name_page {
                    ui.dispose(child);
                }
            }
            ui.add(body, page);
            size(ui);
            for (i, label) in step_labels.iter().enumerate() {
                ui.toggle_class(*label, "nw-step-on", i == step);
            }
            ui.set_shown(back, step > 0 && creating || picking.get());
            ui.set_shown(next, creating && step < 2);
            ui.set_shown(finish, step == 2);
            // the focus stays in the dialog, or Escape would no longer reach it
            ui.request_focus(if step == 2 { name } else { cancel });
        });
        *draw.borrow_mut() = Some(draw_now.clone());
        draw_now(ui);
    }
    {
        let (state, go) = (state.clone(), go.clone());
        ui.on_action(next, move |ui, _| go(ui, (state.step.get() + 1).min(2)));
    }
    {
        let (state, go, picking) = (state.clone(), go.clone(), picking.clone());
        ui.on_action(back, move |ui, _| {
            if picking.replace(false) {
                go(ui, 2);
            } else {
                go(ui, state.step.get().saturating_sub(1));
            }
        });
    }
    {
        let go = go.clone();
        on_press(ui, version_row.0, Rc::new(move |ui| {
            picking.set(true);
            go(ui, 0);
        }));
    }
    let sync = move |ui: &mut Ui, n: NodeId| {
        let empty = ui.get_text(n).trim().is_empty();
        ui.set_disable(finish, empty);
    };
    ui.listen(name, Prop::Text, sync);
    sync(ui, name);
    let done = RefCell::new(Some(done));
    let submit: Rc<dyn Fn(&mut Ui)> = {
        let (state, close) = (state.clone(), close.clone());
        Rc::new(move |ui| {
            if ui.get_text(name).trim().is_empty() {
                return;
            }
            let icon = choices.iter().find(|(b, _)| ui.is_selected(*b)).map_or_else(|| Icon::builtin(builtin_icons::DEFAULT), |(_, i)| i.clone());
            let custom_icon_source = if icon.kind.as_deref() == Some("CUSTOM") { custom_file.borrow().clone() } else { None };
            let edit = EditResult { name: ui.get_text(name).trim().to_string(), mc_version: state.version.borrow().clone(), icon, custom_icon_source, loader: state.loader.borrow().clone() };
            close(ui);
            if let Some(done) = done.borrow_mut().take() {
                done(ui, edit);
            }
        })
    };
    {
        let submit = submit.clone();
        ui.on_action(finish, move |ui, _| submit(ui));
    }
    ui.on_key_pressed(name, move |ui, e| {
        if e.key == KeyCode::Enter {
            e.consume();
            submit(ui);
        }
    });

    // never taller than the window
    ui.listen(backdrop, Prop::Height, {
        let size = size.clone();
        move |ui, _| size(ui)
    });
    size(ui);
    ui.add(backdrop, panel);
    {
        let close = close.clone();
        ui.add_event_filter(backdrop, EventType::KeyPressed, move |ui, e| {
            if e.key == KeyCode::Escape {
                close(ui);
                e.consume();
            }
        });
    }
    ui.on_mouse_clicked(backdrop, move |ui, e| {
        if e.target == backdrop {
            close(ui);
        }
    });
    ui.add(host, backdrop);
    ui.request_focus(if creating { cancel } else { name });
    if !app.tour {
        ui.set_opacity(backdrop, 0.0);
        let fade = ui.fade(180.0, backdrop, None, Some(1.0));
        ui.play(fade);
    }
}

fn apply_icon_choice(ui: &mut Ui, instance: &Instance, result: &EditResult) {
    let env = &crate::app::app().env;
    let icon_file = paths::icon_file(env, data::id_of(instance));
    let outcome = match (result.icon.kind.as_deref(), &result.custom_icon_source) {
        (Some("CUSTOM"), Some(source)) => std::fs::copy(source, &icon_file).map(|_| ()),
        (Some("BUILTIN"), _) => match std::fs::remove_file(&icon_file) {
            Err(e) if e.kind() != std::io::ErrorKind::NotFound => Err(e),
            _ => Ok(()),
        },
        _ => Ok(()),
    };
    if let Err(e) = outcome {
        crate::app::app().show_placeholder_alert(ui, "Couldn't save icon", &e.to_string());
    }
}

/// `createNewProfile`.
pub fn create_new(ui: &mut Ui) {
    show(ui, "New profile", "", None, Some(Icon::builtin(builtin_icons::DEFAULT)), |ui, result| {
        let app = crate::app::app();
        let name = if result.name.trim().is_empty() { "New Profile".to_string() } else { result.name.clone() };
        let instance = match store::create_new(&app.env, &name, &result.mc_version, result.icon.clone()) {
            Ok(i) => i,
            Err(e) => {
                app.show_placeholder_alert(ui, "Couldn't create the profile", &e.to_string());
                return;
            }
        };
        apply_icon_choice(ui, &instance, &result);
        if let (Some(build), Ok(version)) = (&result.loader, version::GameVersion::by_id(&result.mc_version)) {
            if let Err(e) = velo_core::meta::set_loader(&app.env, data::id_of(&instance), &version, Some(build)) {
                velo_system::log::info(format!("Couldn't set the loader: {e}"));
            }
        }
        profiles::install_mod_loader_jars(&app, ui, &instance);
        // the new profile is the picked one (never-played profiles sit behind the played ones)
        let targets = data::ordered_launch_targets(&app.env);
        let index = targets.iter().position(|t| t.instance.id == instance.id).unwrap_or(0);
        app.set_launch_override(None);
        app.jump_to_home_target(ui, index);
    });
}

/// `editInstance`.
pub fn edit(ui: &mut Ui, instance: Instance) {
    let (name, version, icon) = (data::name_of(&instance).to_string(), data::version_of(&instance).to_string(), instance.icon.clone());
    let picture = paths::icon_file(&crate::app::app().env, data::id_of(&instance));
    open(ui, "Edit profile", &name, Some(&version), icon, Some(picture), move |ui, result| {
        let app = crate::app::app();
        let updated = Instance {
            name: Some(if result.name.trim().is_empty() { data::name_of(&instance).to_string() } else { result.name.clone() }),
            mc_version: Some(result.mc_version.clone()),
            icon: Some(result.icon.clone()),
            ..instance.clone()
        };
        if let Err(e) = store::save(&app.env, &updated) {
            app.show_placeholder_alert(ui, "Couldn't save the profile", &e.to_string());
        }
        apply_icon_choice(ui, &updated, &result);
        profiles::install_mod_loader_jars(&app, ui, &updated);
        app.navigate(ui, "home");
    });
}
