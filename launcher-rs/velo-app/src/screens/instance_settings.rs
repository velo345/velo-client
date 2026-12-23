//! A profile's settings, a panel under the gear: the profile itself (and its versions, graphics), the game (the mods
//! Velo adds, sandbox), and memory and Java. Switches save at once; what is dragged or typed is saved when the panel closes.

use crate::screens::instance::chips;
use crate::screens::parts::{self, Kind as Button};
use crate::{data, profiles, widgets};
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_core::instance::{store, Instance};
use velo_core::{memory, mods};
use velo_ui::prelude::*;

const WIDTH: f64 = 392.0;

fn total_system_memory_mb() -> i64 {
    let total = memory::machine().total_mb;
    if total > 0 {
        total
    } else {
        16384
    }
}

fn gb(mb: f64) -> String {
    format!("{:.1} GB", mb / 1024.0)
}

/// What a row does when it is clicked, or Enter / Space is pressed on it.
fn on_press(ui: &mut Ui, row: NodeId, action: Rc<dyn Fn(&mut Ui)>) {
    ui.set_focus_traversable(row, true);
    ui.set_cursor(row, Cursor::Hand);
    let act = action.clone();
    ui.on_mouse_clicked(row, move |ui, _| act(ui));
    ui.on_key_pressed(row, move |ui, e| {
        if matches!(e.key, KeyCode::Space | KeyCode::Enter) {
            e.consume();
            action(ui);
        }
    });
}

/// A row that leads somewhere: its name, the value now and a chevron.
fn chevron_row(ui: &mut Ui, page: NodeId, label: &str, value: &str) -> NodeId {
    let name = widgets::label(ui, label, &["st-name"]);
    ui.set_min_width(name, USE_PREF_SIZE);
    let value = widgets::label(ui, value, &["st-value"]);
    ui.set_min_width(value, 0.0);
    ui.set_hgrow(value, Priority::Always);
    ui.set_max_width(value, MAX);
    ui.set_alignment(value, Pos::CenterRight);
    let chevron = icons::icon_width(ui, "chevron-right", 15.0, Rgba::web("#77707a"), 2.2);
    let row = ui.hbox(12.0, &[name, value, chevron]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "st-row");
    ui.add(page, row);
    row
}

/// A plain action of the profile.
fn action_row(ui: &mut Ui, page: NodeId, icon: &str, label: &str, action: Rc<dyn Fn(&mut Ui)>) -> NodeId {
    let glyph = icons::icon(ui, icon, 16.0, Rgba::web(if icon == "trash" { "#ff6b70" } else { "#a59ea3" }));
    let name = widgets::label(ui, label, &["st-name"]);
    let row = ui.hbox(12.0, &[glyph, name]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "st-row");
    if icon == "trash" {
        ui.add_class(row, "st-danger");
    }
    on_press(ui, row, action);
    ui.add(page, row);
    row
}

/// A row with its control at the end: the name and a line about it.
fn control_row(ui: &mut Ui, page: NodeId, label: &str, hint: &str, control: NodeId) -> NodeId {
    let name = widgets::label(ui, label, &["st-name"]);
    let text = ui.vbox(2.0, &[name]);
    if !hint.is_empty() {
        let hint = widgets::label(ui, hint, &["st-hint"]);
        ui.set_wrap_text(hint, true);
        ui.add(text, hint);
    }
    ui.set_alignment(text, Pos::CenterLeft);
    ui.set_min_width(text, 0.0);
    ui.set_hgrow(text, Priority::Always);
    let row = ui.hbox(14.0, &[text, control]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "st-line");
    ui.add(page, row);
    row
}

fn tip(ui: &mut Ui, node: NodeId, text: &str) {
    let mut tip = Tooltip::new(text);
    tip.wrap_text = true;
    tip.style = Some("-fx-max-width: 360px;".into());
    ui.install_tooltip(node, tip);
}

/// The panel for a profile, from anywhere in the launcher.
pub fn show(ui: &mut Ui, instance: Instance) {
    show_in(ui, instance, Rc::new(|ui| crate::app::app().navigate(ui, "library")));
}

/// `version_changed` runs after the profile moved to another Minecraft version.
pub fn show_in(ui: &mut Ui, instance: Instance, version_changed: Rc<dyn Fn(&mut Ui)>) {
    let app = crate::app::app();
    let host = app.shell().layers;
    // the saved profile, not a page's older copy
    let instance = store::load_all(&app.env).into_iter().find(|i| i.id == instance.id).unwrap_or(instance);
    let dirty = Rc::new(Cell::new(false));
    let changed = {
        let dirty = dirty.clone();
        move || dirty.set(true)
    };

    // ---- memory & Java ----
    let system = total_system_memory_mb();
    let settings = data::settings(&app.env);
    let initially_auto = instance.ram_max_mb.is_none() || memory::is_legacy_default(&instance);
    let auto_instance = instance.with_settings(None, None, instance.extra_jvm_args.clone());
    let auto_plan = memory::plan(&app.env, Some(&auto_instance), &settings, memory::machine());
    let initial_max = match instance.ram_max_mb {
        Some(v) if !initially_auto => i64::from(v),
        _ => auto_plan.max_mb,
    };
    // an unset min defaults to max, matching GameLauncher (-Xms = -Xmx avoids heap-resize stutter)
    let initial_min = instance.ram_min_mb.map_or(initial_max, i64::from);

    let memory_page = ui.vbox(4.0, &[]);
    // what a switch does once everything exists
    let on_switch: Rc<RefCell<Option<Rc<dyn Fn(&mut Ui)>>>> = Rc::default();
    let switch = |ui: &mut Ui, on: bool| {
        let on_switch = on_switch.clone();
        let node = parts::toggle(ui, on, move |ui, _| {
            let act = on_switch.borrow().clone();
            if let Some(act) = act {
                act(ui);
            }
        });
        ui.set_max_size(node, USE_PREF_SIZE, USE_PREF_SIZE);
        node
    };
    let automatic = switch(ui, initially_auto);
    let automatic_row = control_row(ui, memory_page, "Automatic memory", &format!("Right now: {}", auto_plan.summary()), automatic);
    tip(ui, automatic_row, &auto_plan.reasons.join(" - "));

    let slider = |ui: &mut Ui, label: &str, hint: &str, low: f64, value: i64| {
        let slider = ui.slider(low, system as f64, value as f64);
        ui.set_max_width(slider, MAX);
        let name = widgets::label(ui, label, &["st-name"]);
        let push = widgets::hspacer(ui);
        let readout = widgets::label(ui, &gb(value as f64), &["st-value"]);
        ui.set_min_width(readout, USE_PREF_SIZE);
        let head = ui.hbox(8.0, &[name, push, readout]);
        let hint = widgets::label(ui, hint, &["st-hint"]);
        let block = ui.vbox(4.0, &[head, slider, hint]);
        ui.add_class(block, "st-line");
        ui.add(memory_page, block);
        let changed = changed.clone();
        ui.listen(slider, Prop::Value, move |ui, s| {
            let v = ui.slider_value(s).round();
            ui.set_text(readout, &gb(v));
            changed();
        });
        (slider, block)
    };
    let (max_slider, max_row) = slider(ui, "Maximum", &format!("This PC has {}", gb(system as f64)), 1024.0, initial_max);
    let (min_slider, min_row) = slider(ui, "Minimum", "Reserved at the start", 512.0, initial_min);
    let sync = move |ui: &mut Ui| {
        let on = parts::is_on(ui, automatic);
        ui.set_shown(min_row, !on);
        ui.set_shown(max_row, !on);
    };
    sync(ui);

    // Rust only (owner 2026-12-01): a higher heap floor where the PC has room; the decision as Play would make it now
    let reserve = switch(ui, instance.reserve_memory() != Some(false));
    let pc = memory::machine();
    // an Automatic profile plans the same as `auto_plan`: no second walk of its folders on the UI thread
    let mut now = if initially_auto { auto_plan.clone() } else { memory::plan(&app.env, Some(&instance), &settings, pc) };
    let others = velo_system::running::running().iter().filter(|r| r.is_alive()).count();
    memory::reserve_up_front(&mut now, pc, memory::native_overhead_mb(&app.env, Some(&instance)), &instance.with_reserve_memory(None), &[], others);
    let reserve_row = control_row(ui, memory_page, "Reserve memory up front", "Fewer short stutters on PCs with 12 GB or more", reserve);
    tip(
        ui,
        reserve_row,
        &format!(
            "Java normally starts with a small heap and collects garbage often (short stutters). With enough free RAM, Velo reserves \
             1.5-3 GB for it at the start, so it collects far less often - but that memory stays with the game until it closes. \
             Only on PCs with 12 GB or more, never next to another running game, and only when 4 GB stays free after the reserved \
             memory. When on, it would now be: {}.",
            now.reserve.describe()
        ),
    );
    let low = switch(ui, instance.low_memory());
    let low_row = control_row(ui, memory_page, "Low memory mode", "About 0.6 GB less RAM, but more short stutters", low);
    tip(
        ui,
        low_row,
        "Only for PCs that run out of memory. The game keeps a tight heap and hands unused memory back, so it collects garbage \
         about three times as often: the slowest frames get noticeably worse (the 1% low frame rate drops by about a quarter). \
         Leave it off if the game runs without running out of RAM.",
    );
    ui.set_disable(reserve_row, instance.low_memory());
    let extra = ui.text_field(instance.extra_jvm_args.as_deref().unwrap_or(""));
    ui.set_prompt_text(extra, "e.g. -XX:+UseG1GC");
    ui.add_class(extra, "v-field");
    let args_name = widgets::label(ui, "Java arguments", &["st-name"]);
    let args_hint = widgets::label(ui, "Added to the start command", &["st-hint"]);
    let args = ui.vbox(4.0, &[args_name, extra, args_hint]);
    ui.add_class(args, "st-line");
    ui.add(memory_page, args);
    {
        let changed = changed.clone();
        ui.listen(extra, Prop::Text, move |_, _| changed());
    }

    // ---- mods Velo adds (shown in the Game section) ----
    let state = mods::read_state(&app.env, data::id_of(&instance));
    let perf = switch(ui, state.enabled);
    let horizons = switch(ui, state.distant_horizons);

    // ---- saving ----
    let commit: Rc<dyn Fn(&mut Ui)> = {
        let (instance, dirty) = (instance.clone(), dirty.clone());
        Rc::new(move |ui| {
            if !dirty.replace(false) {
                return;
            }
            let env = crate::app::app().env.clone();
            let (perf_on, dh_on) = (parts::is_on(ui, perf), parts::is_on(ui, horizons));
            let mut state = mods::read_state(&env, data::id_of(&instance));
            if state.enabled != perf_on || state.distant_horizons != dh_on {
                state.enabled = perf_on;
                state.distant_horizons = dh_on;
                mods::write_state(&env, data::id_of(&instance), &state);
            }
            let extra = ui.get_text(extra).trim().to_string();
            let extra = (!extra.is_empty()).then_some(extra);
            let reserve_choice = (!parts::is_on(ui, reserve)).then_some(false);
            let low_on = parts::is_on(ui, low);
            // the saved profile, not the panel's older copy: the sandbox switch stays as it is
            let instance = store::load_all(&env).into_iter().find(|i| i.id == instance.id).unwrap_or_else(|| instance.clone());
            let instance = instance.with_reserve_memory(reserve_choice).with_low_memory(low_on);
            let updated = if parts::is_on(ui, automatic) {
                instance.with_settings(None, None, extra)
            } else {
                let mut min = ui.slider_value(min_slider).round() as i32;
                let max = (ui.slider_value(max_slider).round() as i32).max(min);
                if max == 4096 && min == 4096 {
                    // 4096/4096 is what old launchers saved without asking (treated as Automatic): a real choice of 4 GB is
                    // stored with a minimum one MB lower so it is kept
                    min = 4095;
                }
                instance.with_settings(Some(min), Some(max), extra)
            };
            if let Err(e) = store::save(&env, &updated) {
                velo_system::log::info(format!("Couldn't save the profile: {e}"));
            }
            crate::app::app().refresh_launch_bar(ui);
        })
    };
    {
        let (commit, changed) = (commit.clone(), changed.clone());
        *on_switch.borrow_mut() = Some(Rc::new(move |ui| {
            sync(ui);
            ui.set_disable(reserve_row, parts::is_on(ui, low));
            changed();
            commit(ui);
        }));
    }

    // ---- the frame ----
    let backdrop = ui.stack(&[]);
    ui.add_class(backdrop, "st-backdrop");
    let closing = Rc::new(Cell::new(false));
    // the window itself, once it is built
    let window: Rc<Cell<Option<NodeId>>> = Rc::default();
    let close: Rc<dyn Fn(&mut Ui)> = {
        let (commit, closing, window) = (commit.clone(), closing.clone(), window.clone());
        Rc::new(move |ui| {
            if !ui.exists(backdrop) || closing.replace(true) {
                return;
            }
            commit(ui);
            if crate::app::app().tour {
                ui.remove(host, backdrop);
                ui.dispose(backdrop);
                return;
            }
            // while it leaves, clicks already go to what is behind it
            ui.set_mouse_transparent(backdrop, true);
            if let Some(panel) = window.get() {
                let lift = ui.translate(150.0, panel, (None, None), (None, Some(-8.0)));
                ui.set_interpolator(lift, Interpolator::EaseIn);
                ui.play(lift);
            }
            let fade = ui.fade(150.0, backdrop, None, Some(0.0));
            ui.set_on_finished(fade, move |ui| {
                ui.remove(host, backdrop);
                ui.dispose(backdrop);
            });
            ui.play(fade);
        })
    };
    // closes the panel, then does something with the profile
    let leave = |then: Rc<dyn Fn(&mut Ui)>| -> Rc<dyn Fn(&mut Ui)> {
        let close = close.clone();
        Rc::new(move |ui| {
            close(ui);
            then(ui);
        })
    };
    let with = |f: fn(&mut Ui, Instance)| -> Rc<dyn Fn(&mut Ui)> {
        let instance = instance.clone();
        Rc::new(move |ui| f(ui, instance.clone()))
    };

    let id = data::id_of(&instance).to_string();
    let title = widgets::label(ui, "Profile settings", &["st-title"]);
    let push = widgets::hspacer(ui);
    let done = parts::icon_button(ui, "close", "Close", {
        let close = close.clone();
        move |ui, _| close(ui)
    });
    ui.add_class(done, "v-escape");
    let head = ui.hbox(8.0, &[title, push, done]);
    ui.set_alignment(head, Pos::CenterLeft);
    let panel = ui.vbox(12.0, &[]);
    ui.add_class(panel, "st-panel");
    ui.set_min_width(panel, WIDTH);
    ui.set_pref_width(panel, WIDTH);
    ui.set_max_width(panel, WIDTH);
    ui.set_max_height(panel, USE_PREF_SIZE);
    let body = ui.stack(&[]);
    let scroll = ui.scroll_pane(Some(body));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);

    // ---- the profile ----
    let general = ui.vbox(2.0, &[]);
    let edit = chevron_row(ui, general, "Name and icon", data::name_of(&instance));
    let go = leave(with(crate::screens::instance_edit::edit));
    on_press(ui, edit, go);
    let version_row = chevron_row(ui, general, "Minecraft", data::version_of(&instance));
    let loader_now = velo_core::version::GameVersion::by_id(data::version_of(&instance))
        .map(|v| velo_core::meta::loader_for_instance(&app.env, &id, &v))
        .unwrap_or_default();
    let loader_row = chevron_row(ui, general, "Fabric Loader", &loader_now);
    let api = match chips::graphics_toggle(ui, &instance) {
        Some(toggle) => toggle,
        None => widgets::label(ui, "OpenGL", &["st-value"]),
    };
    // pills keep their own height: the row would stretch them
    ui.set_max_height(api, USE_PREF_SIZE);
    let graphics_row = control_row(ui, general, "Graphics", "", api);
    tip(ui, graphics_row, "Vulkan is faster on most PCs. OpenGL for Iris shaders and older mods.");
    let rule = widgets::region(ui, &["st-rule"]);
    ui.add(general, rule);
    action_row(ui, general, "copy", "Duplicate", leave(with(profiles::duplicate)));
    action_row(ui, general, "share", "Share code", leave(with(crate::screens::profile_code::show_share)));
    action_row(ui, general, "download", "Export .zip", leave(with(profiles::export)));
    for (icon, label, of_logs) in [("folder", "Open folder", false), ("terminal", "Logs", true)] {
        let id = id.clone();
        action_row(ui, general, icon, label, Rc::new(move |ui| {
            let env = crate::app::app().env.clone();
            let dir = if of_logs { velo_core::instance::paths::logs_dir(&env, &id) } else { velo_core::instance::paths::game_dir(&env, &id) };
            open_folder(ui, &dir);
        }));
    }
    let doctor = {
        let instance = instance.clone();
        leave(Rc::new(move |ui| crate::screens::instance::show_doctor(ui, &instance)))
    };
    action_row(ui, general, "pulse", "Doctor", doctor);
    action_row(ui, general, "trash", "Delete profile", leave(with(profiles::confirm_delete)));

    // ---- the game ----
    let game = ui.vbox(2.0, &[]);
    control_row(ui, game, "Performance mods", "Sodium, Lithium, FerriteCore, EntityCulling, ImmediatelyFast, ModernFix, Wavey Capes", perf);
    control_row(ui, game, "Distant Horizons", "Terrain far past your render distance. Uses more RAM and CPU.", horizons);
    let sandbox = chips::sandbox_toggle(ui, &instance);
    control_row(ui, game, "Sandbox", "Try unknown mods safely: the game can only change this profile's folder.", sandbox);

    // ---- tabs, and the lists a chevron row opens in their place ----
    let pages = [general, game, memory_page];
    for (i, page) in pages.into_iter().enumerate() {
        ui.add(body, page);
        ui.set_child_alignment(page, Pos::TopLeft);
        ui.set_max_height(page, USE_PREF_SIZE);
        ui.set_shown(page, i == 0);
    }
    let tabs = parts::segmented(ui, &[("0", "General"), ("1", "Game"), ("2", "Memory & Java")], "0", move |ui, picked| {
        for (i, page) in pages.into_iter().enumerate() {
            ui.set_shown(page, picked == i.to_string());
            if let (true, Some(way)) = (picked == i.to_string(), parts::turn()) {
                let rows = ui.content_children(page);
                crate::shell::motion::swap(ui, &rows, way);
            }
        }
        ui.set_vvalue(scroll, 0.0);
    });
    ui.add_all(panel, &[head, tabs, scroll]);
    // a list in place of the tabs, with a caret back to them
    let sub: Rc<Cell<Option<NodeId>>> = Rc::default();
    let back: Rc<dyn Fn(&mut Ui)> = {
        let sub = sub.clone();
        Rc::new(move |ui| {
            if let Some(page) = sub.take() {
                ui.remove(panel, page);
                ui.dispose(page);
                ui.set_shown(tabs, true);
                ui.set_shown(scroll, true);
            }
        })
    };
    let open_list: Rc<dyn Fn(&mut Ui, &str, NodeId)> = {
        let (sub, back) = (sub.clone(), back.clone());
        Rc::new(move |ui, title, content| {
            let caret = parts::button_icon(ui, "chevron-left", title, Button::Ghost, {
                let back = back.clone();
                move |ui| back(ui)
            });
            ui.add_class(caret, "v-escape");
            let list = ui.scroll_pane(Some(content));
            ui.set_fit_to_width(list, true);
            ui.set_hbar_policy(list, ScrollPolicy::Never);
            ui.add_class(list, "scroll-pane");
            ui.set_pref_height(list, 380.0);
            ui.set_vgrow(list, Priority::Always);
            let page = ui.vbox(8.0, &[caret, list]);
            ui.set_shown(tabs, false);
            ui.set_shown(scroll, false);
            ui.add(panel, page);
            sub.set(Some(page));
        })
    };
    {
        let (instance, open_list, close) = (instance.clone(), open_list.clone(), close.clone());
        on_press(ui, version_row, Rc::new(move |ui| {
            let list = ui.vbox(2.0, &[]);
            let note = widgets::label(ui, "Your mods move to the new version. You see what works before anything changes.", &["st-hint"]);
            ui.set_wrap_text(note, true);
            ui.add(list, note);
            let now = data::version_of(&instance).to_string();
            for v in velo_core::version::ALL.iter().rev() {
                let target = v.id;
                let row = chevron_row(ui, list, target, if target == now { "Now" } else { "" });
                if target == now {
                    ui.set_disable(row, true);
                    continue;
                }
                let (instance, close, done) = (instance.clone(), close.clone(), version_changed.clone());
                on_press(ui, row, Rc::new(move |ui| {
                    close(ui);
                    crate::screens::version_migration::show_with(ui, host, &instance, done.clone(), Some(target.to_string()));
                }));
            }
            open_list(ui, "Minecraft", list);
        }));
    }
    {
        let (instance, open_list, back) = (instance.clone(), open_list.clone(), back.clone());
        let value = ui.children(loader_row).get(1).copied();
        let id = id.clone();
        on_press(ui, loader_row, Rc::new(move |ui| {
            let after: Rc<dyn Fn(&mut Ui)> = {
                let (back, instance, id) = (back.clone(), instance.clone(), id.clone());
                Rc::new(move |ui| {
                    back(ui);
                    let (instance, id) = (instance.clone(), id.clone());
                    // the pick is saved right after the list closes
                    ui.run_later(move |ui| {
                        let env = crate::app::app().env.clone();
                        if let (Some(value), Ok(v)) = (value, velo_core::version::GameVersion::by_id(data::version_of(&instance))) {
                            ui.set_text(value, &velo_core::meta::loader_for_instance(&env, &id, &v));
                        }
                    });
                })
            };
            if let Some(list) = chips::loader_list(ui, &instance, panel, after) {
                open_list(ui, "Fabric Loader", list);
            }
        }));
    }

    // never taller than the window, so every row stays reachable. The listeners go with the backdrop.
    let fit = move |ui: &mut Ui, area: NodeId| {
        let h = ui.height(area);
        if h > 0.0 && ui.exists(panel) {
            ui.set_max_height(scroll, (h - 250.0).max(200.0));
        }
    };
    ui.listen(backdrop, Prop::Height, fit);
    fit(ui, host);
    window.set(Some(panel));
    ui.add(backdrop, panel);
    // under the gear, at the top right
    ui.set_child_alignment(panel, Pos::TopRight);
    ui.set_margin(panel, (78.0, 40.0, 0.0, 0.0));
    {
        let (close, back, sub) = (close.clone(), back.clone(), sub.clone());
        ui.add_event_filter(backdrop, EventType::KeyPressed, move |ui, e| {
            if e.key == KeyCode::Escape {
                if sub.get().is_some() {
                    back(ui);
                } else {
                    close(ui);
                }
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
    ui.request_focus(done);
    if !app.tour {
        let ease = Interpolator::Spline(0.16, 1.0, 0.3, 1.0);
        ui.set_opacity(backdrop, 0.0);
        let fade = ui.fade(180.0, backdrop, None, Some(1.0));
        ui.play(fade);
        let drop = ui.translate(260.0, panel, (None, Some(-10.0)), (None, Some(0.0)));
        ui.set_interpolator(drop, ease);
        ui.play(drop);
    }
}

fn open_folder(ui: &mut Ui, dir: &std::path::Path) {
    match std::fs::create_dir_all(dir) {
        Ok(()) => widgets::open_external(&dir.to_string_lossy()),
        Err(e) => crate::screens::kit::inform(ui, AlertType::Error, "Couldn't open folder", None, &e.to_string()),
    }
}
