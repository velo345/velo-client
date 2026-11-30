//! `ui/InstanceEditDialog` (new / edit a profile) and `LauncherApp.createNewProfile` / `editInstance` / `applyIconChoice`.

use crate::screens::version_art;
use crate::{data, profiles, widgets};
use std::cell::{Cell, RefCell};
use std::path::PathBuf;
use std::rc::Rc;
use velo_core::instance::{builtin_icons, paths, store, Icon, Instance};
use velo_core::version;
use velo_ui::prelude::*;

const RAIL_W: f64 = 600.0;
const RAIL_TILE_W: f64 = 172.0;

pub struct EditResult {
    pub name: String,
    pub mc_version: String,
    pub icon: Icon,
    pub custom_icon_source: Option<PathBuf>,
}

fn labeled(ui: &mut Ui, label: &str, control: NodeId) -> NodeId {
    let l = widgets::label(ui, label, &["field-label"]);
    ui.vbox(6.0, &[l, control])
}

fn tile_style(selected: bool) -> String {
    format!(
        "-fx-padding: 3; -fx-background-radius: 12; -fx-border-radius: 12; -fx-border-width: 2; -fx-cursor: hand;{}",
        if selected {
            " -fx-background-color: rgba(255,59,68,0.18); -fx-border-color: #ff3b44;"
        } else {
            " -fx-background-color: transparent; -fx-border-color: rgba(255,255,255,0.08);"
        }
    )
}

fn arrow(ui: &mut Ui, icon: &str, action: impl Fn(&mut Ui) + 'static) -> NodeId {
    let glyph = icons::icon_width(ui, icon, 14.0, Rgba::web("#F4EFEE"), 2.4);
    let button = ui.button("");
    ui.set_graphic(button, Some(glyph));
    ui.add_class(button, "icon-button");
    ui.set_style(
        button,
        "-fx-background-color: rgba(12,10,10,0.82); -fx-background-radius: 9; -fx-border-color: rgba(255,255,255,0.12); -fx-border-radius: 9; -fx-min-width: 32; -fx-min-height: 32; -fx-max-width: 32; -fx-max-height: 32; -fx-cursor: hand;",
    );
    ui.on_action(button, move |ui, _| action(ui));
    button
}

/// The versions as picture tiles on one smooth horizontal rail, newest first; `picked` holds the choice.
fn version_tiles(ui: &mut Ui, picked: Rc<RefCell<String>>) -> NodeId {
    let tiles = ui.hbox(10.0, &[]);
    ui.set_padding(tiles, 2.0);
    let group = ui.toggle_group();
    let all = &version::ALL;
    let mut selected = None;
    for i in (0..all.len()).rev() {
        let id = all[i].id;
        let button = ui.toggle_button("");
        let art = version_art::tile(ui, id, i == all.len() - 1, RAIL_TILE_W);
        ui.set_graphic(button, Some(art));
        ui.set_toggle_group(button, group);
        ui.set_min_width(button, USE_PREF_SIZE);
        ui.set_style(button, &tile_style(false));
        ui.listen(button, Prop::Selected, move |ui, b| {
            let on = ui.is_selected(b);
            ui.set_style(b, &tile_style(on));
        });
        let p = picked.clone();
        ui.on_action(button, move |ui, _| {
            // a choice can't be un-picked
            ui.set_selected(button, true);
            *p.borrow_mut() = id.to_string();
        });
        if *picked.borrow() == id {
            ui.set_selected(button, true);
            ui.set_style(button, &tile_style(true));
            selected = Some(button);
        }
        ui.add(tiles, button);
    }
    let rail = ui.scroll_pane(Some(tiles));
    ui.set_hbar_policy(rail, ScrollPolicy::Never);
    ui.set_vbar_policy(rail, ScrollPolicy::Never);
    ui.set_fit_to_height(rail, true);
    ui.set_pannable(rail, true);
    ui.add_class(rail, "version-rail");
    ui.set_style(rail, "-fx-background-color: transparent; -fx-background: transparent; -fx-padding: 0;");
    let target = Rc::new(Cell::new(0.0f64));
    let glide: Rc<Cell<Option<AnimationId>>> = Rc::default();
    let glide_to: Rc<dyn Fn(&mut Ui, f64)> = {
        let (target, glide) = (target.clone(), glide.clone());
        Rc::new(move |ui, to| {
            target.set(to.clamp(0.0, 1.0));
            if let Some(g) = glide.take() {
                ui.dispose_animation(g);
            }
            let value = Target::Double(Rc::new(move |ui: &mut Ui, v| ui.set_hvalue(rail, v)), Rc::new(move |ui: &Ui| ui.hvalue(rail)));
            let g = ui.timeline(vec![KeyFrame::new(380.0, vec![KeyValue::eased(value, target.get(), Interpolator::Spline(0.2, 0.8, 0.25, 1.0))])]);
            ui.play(g);
            glide.set(Some(g));
        })
    };
    let step = move |ui: &Ui| -> f64 {
        let overflow = ui.width(tiles) - ui.viewport_bounds(rail).w;
        if overflow <= 0.0 {
            1.0
        } else {
            (RAIL_TILE_W + 20.0) * 2.0 / overflow
        }
    };
    {
        // the wheel scrolls sideways, smoothly
        let (glide_to, target, glide) = (glide_to.clone(), target.clone(), glide.clone());
        ui.add_event_filter(rail, EventType::Scroll, move |ui, e| {
            let delta = if e.delta_x.abs() > e.delta_y.abs() { e.delta_x } else { e.delta_y };
            if delta == 0.0 {
                return;
            }
            let running = glide.get().is_some_and(|g| ui.animation_status(g) == velo_ui::anim::Status::Running);
            let from = if running { target.get() } else { ui.hvalue(rail) };
            let s = step(ui);
            glide_to(ui, from - delta.signum() * s / 2.0);
            e.consume();
        });
    }
    let g = glide_to.clone();
    let left = arrow(ui, "chevron-left", move |ui| {
        let to = ui.hvalue(rail) - step(ui);
        g(ui, to);
    });
    let g = glide_to.clone();
    let right = arrow(ui, "chevron-right", move |ui| {
        let to = ui.hvalue(rail) + step(ui);
        g(ui, to);
    });
    let sync = move |ui: &mut Ui, _: NodeId| {
        let v = ui.hvalue(rail);
        ui.set_visible(left, v > 0.01);
        ui.set_visible(right, v < 0.99);
    };
    ui.listen(rail, Prop::Hvalue, sync);
    sync(ui, rail);
    ui.set_child_alignment(left, Pos::CenterLeft);
    ui.set_child_alignment(right, Pos::CenterRight);
    ui.set_margin(left, (0.0, 0.0, 0.0, 6.0));
    ui.set_margin(right, (0.0, 6.0, 0.0, 0.0));
    let holder = ui.stack(&[rail, left, right]);
    ui.set_min_width(holder, 0.0);
    ui.set_pref_width(holder, RAIL_W);
    ui.set_max_width(holder, RAIL_W);
    // the picked version in view (editing an older profile)
    if let Some(selected) = selected {
        ui.run_later(move |ui| {
            if !ui.exists(rail) {
                return;
            }
            let overflow = ui.width(tiles) - ui.viewport_bounds(rail).w;
            if overflow > 0.0 {
                let x = ui.bounds_in_parent(selected).x;
                ui.set_hvalue(rail, ((x - 40.0) / overflow).clamp(0.0, 1.0));
            }
        });
    }
    let hint = widgets::label(ui, "Newest first - Velo picks the right loader (Fabric or Ornithe) for you.", &["t-muted"]);
    ui.set_style(hint, "-fx-font-size: 12px;");
    ui.vbox(8.0, &[holder, hint])
}

/// `InstanceEditDialog.show`.
pub fn show(ui: &mut Ui, title: &str, initial_name: &str, initial_version: Option<&str>, initial_icon: Option<Icon>, done: impl FnOnce(&mut Ui, EditResult) + 'static) {
    let app = crate::app::app();
    let name = ui.text_field(initial_name);
    ui.set_prompt_text(name, "Profile name, e.g. Survival Modpack");
    let newest = version::ALL[version::ALL.len() - 1].id;
    let version_picked = Rc::new(RefCell::new(initial_version.unwrap_or(newest).to_string()));
    let accent = widgets::argb(app.theme().accent_start);
    let accent_end = widgets::argb(app.theme().accent_end);
    let group = ui.toggle_group();
    let picker = ui.flow(8.0, 8.0, &[]);
    ui.set_pref_wrap_length(picker, RAIL_W);
    let custom_file: Rc<RefCell<Option<PathBuf>>> = Rc::default();
    let initial_kind = initial_icon.as_ref().and_then(|i| i.kind.clone());
    let initial_value = initial_icon.as_ref().and_then(|i| i.value.clone());
    let mut choices: Vec<(NodeId, Icon)> = Vec::new();
    for id in builtin_icons::IDS {
        let button = ui.toggle_button("");
        ui.set_toggle_group(button, group);
        ui.add_class(button, "icon-picker-tile");
        let art = widgets::builtin_icon(ui, id, 44.0, accent, accent_end);
        ui.set_graphic(button, Some(art));
        if initial_kind.as_deref() == Some("BUILTIN") && initial_value.as_deref() == Some(id) {
            ui.set_selected(button, true);
        }
        ui.add(picker, button);
        choices.push((button, Icon::builtin(id)));
    }
    let custom = ui.toggle_button("Custom...");
    ui.set_toggle_group(custom, group);
    ui.add_class(custom, "icon-picker-tile");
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
    let name_row = labeled(ui, "Name", name);
    let tiles = version_tiles(ui, version_picked.clone());
    let version_row = labeled(ui, "Minecraft version", tiles);
    let icon_row = labeled(ui, "Icon", picker);
    let content = ui.vbox(18.0, &[name_row, version_row, icon_row]);
    ui.set_padding(content, (4.0, 0.0, 4.0, 0.0));
    ui.set_pref_width(content, RAIL_W);
    // on a small screen the content scrolls, the buttons always show
    let scroll = ui.scroll_pane(Some(content));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    ui.set_style(scroll, "-fx-background-color: transparent; -fx-background: transparent;");
    let screen_h: f64 = if app.tour { 1080.0 } else { ui.screens().first().map_or(1080.0, |s| s.bounds.h) };
    ui.set_max_height(scroll, (screen_h - 230.0).max(260.0));
    ui.set_pref_viewport(scroll, USE_COMPUTED_SIZE, (screen_h - 230.0).max(260.0).min(430.0));
    let creating = initial_name.trim().is_empty();
    let confirm = ButtonType::new(if creating { "Create profile" } else { "Save" }, 'O');
    let dialog = Dialog {
        title: title.into(),
        header_text: Some(title.into()),
        content: Some(scroll),
        buttons: vec![ButtonType::cancel(), confirm.clone()],
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    // wide enough for two version tiles side by side
    ui.set_pref_width(handle.pane, RAIL_W + 64.0);
    ui.set_min_width(handle.pane, RAIL_W + 64.0);
    if let Some(ok) = handle.button(&confirm) {
        let sync = move |ui: &mut Ui, n: NodeId| {
            let empty = ui.get_text(n).is_empty();
            ui.set_disable(ok, empty);
        };
        ui.listen(name, Prop::Text, sync);
        sync(ui, name);
    }
    let done = RefCell::new(Some(done));
    handle.set_on_result(move |ui, result| {
        if result.as_ref() != Some(&confirm) {
            return;
        }
        let icon = choices.iter().find(|(b, _)| ui.is_selected(*b)).map_or_else(|| Icon::builtin(builtin_icons::DEFAULT), |(_, i)| i.clone());
        let custom_icon_source = if icon.kind.as_deref() == Some("CUSTOM") { custom_file.borrow().clone() } else { None };
        let edit = EditResult { name: ui.get_text(name).trim().to_string(), mc_version: version_picked.borrow().clone(), icon, custom_icon_source };
        if let Some(done) = done.borrow_mut().take() {
            done(ui, edit);
        }
    });
    ui.show_dialog(app.shell().win, &handle);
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
    show(ui, "New Profile", "", None, Some(Icon::builtin(builtin_icons::DEFAULT)), |ui, result| {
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
    show(ui, "Edit Profile", &name, Some(&version), icon, move |ui, result| {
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
