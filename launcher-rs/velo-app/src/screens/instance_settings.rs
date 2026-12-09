//! A profile's settings, one panel over the launcher: the profile itself (and its versions), the game (graphics, the
//! mods Velo adds, sandbox), and memory and Java. Switches save at once; what is dragged or typed is saved when the panel closes.

use crate::screens::instance::chips;
use crate::{data, profiles, widgets};
use std::cell::Cell;
use std::rc::Rc;
use velo_core::instance::{store, Instance};
use velo_core::{memory, mods};
use velo_ui::prelude::*;

const WIDTH: f64 = 940.0;
const HEIGHT: f64 = 650.0;
const SIDEBAR: f64 = 236.0;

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

/// A line of the window: an icon, what it is with a hint under it, and its controls.
fn line(ui: &mut Ui, page: NodeId, icon: &str, label: &str, hint: &str, controls: &[NodeId]) -> NodeId {
    let glyph = icons::icon(ui, icon, 17.0, Rgba::web("#D9D6DC"));
    let tile = ui.stack(&[glyph]);
    ui.add_class(tile, "ps-icon");
    ui.set_max_height(tile, USE_PREF_SIZE);
    let name = widgets::label(ui, label, &["ps-label"]);
    let hint = widgets::label(ui, hint, &["ps-hint"]);
    ui.set_wrap_text(hint, true);
    let text = ui.vbox(2.0, &[name, hint]);
    ui.set_min_width(text, 0.0);
    ui.set_hgrow(text, Priority::Always);
    let row = ui.hbox(14.0, &[tile, text]);
    for control in controls {
        ui.add(row, *control);
    }
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "ps-row");
    ui.add(page, row);
    row
}

/// A line that is itself the button: its value and a chevron on the right.
fn open_line(ui: &mut Ui, page: NodeId, icon: &str, label: &str, value: &str) -> NodeId {
    let chevron = icons::icon_width(ui, "chevron-right", 15.0, Rgba::web("#8F8B93"), 2.4);
    let row = line(ui, page, icon, label, value, &[chevron]);
    ui.add_class(row, "ps-row-open");
    row
}

/// One of the actions on the profile's files: a square tile, icon over its name.
fn action_tile(ui: &mut Ui, icon: &str, label: &str) -> NodeId {
    let glyph = icons::icon(ui, icon, 20.0, Rgba::web("#E4E4E8"));
    let tile = ui.button(label);
    ui.set_classes(tile, &["button", "ps-tile", "no-motion"]);
    ui.set_graphic(tile, Some(glyph));
    ui.set_content_display(tile, ContentDisplay::Top);
    ui.set_graphic_text_gap(tile, 9.0);
    // all the same size: none starts wider because its name is longer
    ui.set_min_width(tile, 0.0);
    ui.set_pref_width(tile, 1.0);
    ui.set_max_width(tile, MAX);
    ui.set_hgrow(tile, Priority::Always);
    tile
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
    let automatic = ui.check_box("");
    ui.set_selected(automatic, initially_auto);
    let automatic_row = line(ui, memory_page, "zap", "Automatic memory", &format!("Right now: {}", auto_plan.summary()), &[automatic]);
    tip(ui, automatic_row, &auto_plan.reasons.join(" - "));

    let slider = |ui: &mut Ui, low: f64, value: i64| {
        let slider = ui.slider(low, system as f64, value as f64);
        ui.set_pref_width(slider, 240.0);
        let readout = widgets::label(ui, &gb(value as f64), &["settings-value"]);
        ui.set_min_width(readout, 60.0);
        ui.set_alignment(readout, Pos::CenterRight);
        let changed = changed.clone();
        ui.listen(slider, Prop::Value, move |ui, s| {
            let v = ui.slider_value(s).round();
            ui.set_text(readout, &gb(v));
            changed();
        });
        (slider, readout)
    };
    let (max_slider, max_readout) = slider(ui, 1024.0, initial_max);
    let max_row = line(ui, memory_page, "chevron-up", "Maximum", &format!("This PC has {}", gb(system as f64)), &[max_slider, max_readout]);
    let (min_slider, min_readout) = slider(ui, 512.0, initial_min);
    let min_row = line(ui, memory_page, "chevron-down", "Minimum", "Reserved at the start", &[min_slider, min_readout]);
    let sync = move |ui: &mut Ui| {
        let on = ui.is_selected(automatic);
        ui.set_disable(min_row, on);
        ui.set_disable(max_row, on);
    };
    sync(ui);

    // Rust only (owner 2026-12-01): a higher heap floor where the PC has room; the decision as Play would make it now
    let reserve = ui.check_box("");
    ui.set_selected(reserve, instance.reserve_memory() != Some(false));
    let pc = memory::machine();
    // an Automatic profile plans the same as `auto_plan`: no second walk of its folders on the UI thread
    let mut now = if initially_auto { auto_plan.clone() } else { memory::plan(&app.env, Some(&instance), &settings, pc) };
    let others = velo_system::running::running().iter().filter(|r| r.is_alive()).count();
    memory::reserve_up_front(&mut now, pc, memory::native_overhead_mb(&app.env, Some(&instance)), &instance.with_reserve_memory(None), &[], others);
    let reserve_row = line(ui, memory_page, "sparkles", "Reserve memory up front", "Fewer short stutters on PCs with 12 GB or more", &[reserve]);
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
    let low = ui.check_box("");
    ui.set_selected(low, instance.low_memory());
    let low_row = line(ui, memory_page, "layers", "Low memory mode", "About 0.6 GB less RAM, but more short stutters", &[low]);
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
    ui.set_pref_width(extra, 260.0);
    line(ui, memory_page, "terminal", "Java arguments", "Added to the start command", &[extra]);
    {
        let changed = changed.clone();
        ui.listen(extra, Prop::Text, move |_, _| changed());
    }

    // ---- mods Velo adds (shown in the Game section) ----
    let state = mods::read_state(&app.env, data::id_of(&instance));
    let perf = ui.check_box("");
    ui.set_selected(perf, state.enabled);
    let horizons = ui.check_box("");
    ui.set_selected(horizons, state.distant_horizons);

    // ---- saving ----
    let commit: Rc<dyn Fn(&mut Ui)> = {
        let (instance, dirty) = (instance.clone(), dirty.clone());
        Rc::new(move |ui| {
            if !dirty.replace(false) {
                return;
            }
            let env = crate::app::app().env.clone();
            let (perf_on, dh_on) = (ui.is_selected(perf), ui.is_selected(horizons));
            let mut state = mods::read_state(&env, data::id_of(&instance));
            if state.enabled != perf_on || state.distant_horizons != dh_on {
                state.enabled = perf_on;
                state.distant_horizons = dh_on;
                mods::write_state(&env, data::id_of(&instance), &state);
            }
            let extra = ui.get_text(extra).trim().to_string();
            let extra = (!extra.is_empty()).then_some(extra);
            let reserve_choice = (!ui.is_selected(reserve)).then_some(false);
            let low_on = ui.is_selected(low);
            // the saved profile, not the panel's older copy: the sandbox switch stays as it is
            let instance = store::load_all(&env).into_iter().find(|i| i.id == instance.id).unwrap_or_else(|| instance.clone());
            let instance = instance.with_reserve_memory(reserve_choice).with_low_memory(low_on);
            let updated = if ui.is_selected(automatic) {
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
    for switch in [automatic, reserve, low, perf, horizons] {
        let (commit, changed) = (commit.clone(), changed.clone());
        ui.on_action(switch, move |ui, _| {
            sync(ui);
            ui.set_disable(reserve_row, ui.is_selected(low));
            changed();
            commit(ui);
        });
    }

    // ---- the frame ----
    let backdrop = ui.stack(&[]);
    ui.add_class(backdrop, "modal-backdrop");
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
                let shrink = ui.scale_transition(150.0, panel, (None, None), (Some(0.965), Some(0.965)));
                ui.set_interpolator(shrink, Interpolator::EaseIn);
                let sink = ui.translate(150.0, panel, (None, None), (None, Some(10.0)));
                ui.set_interpolator(sink, Interpolator::EaseIn);
                ui.play(shrink);
                ui.play(sink);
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

    // ---- the profile ----
    let general = ui.vbox(4.0, &[]);
    let edit = open_line(ui, general, "edit", "Name and icon", data::name_of(&instance));
    let go = leave(with(crate::screens::instance_edit::edit));
    ui.on_mouse_clicked(edit, move |ui, _| go(ui));
    let version = open_line(ui, general, "layers", "Minecraft version", data::version_of(&instance));
    let go = {
        let instance = instance.clone();
        leave(Rc::new(move |ui| crate::screens::version_migration::show(ui, host, &instance, version_changed.clone())))
    };
    ui.on_mouse_clicked(version, move |ui, _| go(ui));
    let loader = chips::loader_chip(ui, &instance);
    ui.set_max_height(loader, USE_PREF_SIZE);
    line(ui, general, "package", "Fabric Loader", "The loader and Fabric API this profile uses", &[loader]);
    let doctor = open_line(ui, general, "pulse", "Doctor", "Check this profile and fix problems");
    let go = {
        let instance = instance.clone();
        leave(Rc::new(move |ui| crate::screens::instance::show_doctor(ui, &instance)))
    };
    ui.on_mouse_clicked(doctor, move |ui, _| go(ui));

    let folder = action_tile(ui, "folder", "Open folder");
    let logs = action_tile(ui, "terminal", "Logs");
    for (node, of_logs) in [(folder, false), (logs, true)] {
        let id = data::id_of(&instance).to_string();
        ui.on_action(node, move |ui, _| {
            let env = crate::app::app().env.clone();
            let dir = if of_logs { velo_core::instance::paths::logs_dir(&env, &id) } else { velo_core::instance::paths::game_dir(&env, &id) };
            open_folder(ui, &dir);
        });
    }
    let code = action_tile(ui, "share", "Share code");
    let zip = action_tile(ui, "download", "Export .zip");
    let duplicate = action_tile(ui, "copy", "Duplicate");
    for (node, then) in [(code, with(crate::screens::profile_code::show_share)), (zip, with(profiles::export)), (duplicate, with(profiles::duplicate))] {
        let go = leave(then);
        ui.on_action(node, move |ui, _| go(ui));
    }
    let overline = widgets::label(ui, "FILES AND SHARING", &["t-overline"]);
    ui.set_padding(overline, (18.0, 0.0, 6.0, 12.0));
    let tiles = ui.hbox(10.0, &[folder, logs, code, zip, duplicate]);
    ui.set_padding(tiles, (0.0, 12.0, 0.0, 12.0));
    ui.add_all(general, &[overline, tiles]);

    // ---- graphics ----
    let graphics = ui.vbox(4.0, &[]);
    let api = match chips::graphics_toggle(ui, &instance) {
        Some(toggle) => toggle,
        None => widgets::label(ui, "OpenGL", &["settings-value"]),
    };
    // pills keep their own height: the row would stretch them
    ui.set_max_height(api, USE_PREF_SIZE);
    line(ui, graphics, "cpu", "Graphics API", "Vulkan is faster on most PCs. OpenGL for Iris shaders and older mods.", &[api]);
    line(ui, graphics, "zap", "Performance mods", "Sodium, Lithium, FerriteCore, EntityCulling, ImmediatelyFast, ModernFix, Wavey Capes", &[perf]);
    line(ui, graphics, "eye", "Distant Horizons", "Terrain far past your render distance. Uses more RAM and CPU.", &[horizons]);
    let sandbox = chips::sandbox_toggle(ui, &instance);
    ui.set_max_height(sandbox, USE_PREF_SIZE);
    line(ui, graphics, "shield", "Sandbox", "Try unknown mods safely: the game can only change this profile's folder.", &[sandbox]);

    // ---- one flat window: the sections in a sidebar, the open one's rows beside it ----
    let sections = [("General", "sliders", general), ("Game", "cpu", graphics), ("Memory & Java", "zap", memory_page)];
    let icon = widgets::instance_icon(ui, &instance, 42.0);
    let name = widgets::label(ui, data::name_of(&instance), &["ps-name"]);
    let sub = widgets::label(ui, &format!("Fabric \u{b7} {}", data::version_of(&instance)), &["ps-hint"]);
    let titles = ui.vbox(1.0, &[name, sub]);
    ui.set_min_width(titles, 0.0);
    let profile = ui.hbox(11.0, &[icon, titles]);
    ui.set_alignment(profile, Pos::CenterLeft);
    ui.set_padding(profile, (0.0, 0.0, 20.0, 8.0));
    let sidebar = ui.vbox(3.0, &[profile]);
    ui.set_min_width(sidebar, SIDEBAR);
    ui.set_pref_width(sidebar, SIDEBAR);
    ui.set_max_width(sidebar, SIDEBAR);
    ui.set_padding(sidebar, (22.0, 14.0, 22.0, 14.0));
    ui.add_class(sidebar, "ps-sidebar");

    let heading = widgets::label(ui, sections[0].0, &["t-title-sm"]);
    ui.set_padding(heading, (0.0, 0.0, 0.0, 12.0));
    let push = widgets::hspacer(ui);
    let glyph = icons::icon_width(ui, "close", 14.0, Rgba::web("#E4E4E8"), 2.4);
    let done = ui.button("");
    ui.set_graphic(done, Some(glyph));
    ui.add_classes(done, &["icon-button", "icon-button-flat"]);
    {
        let close = close.clone();
        ui.on_action(done, move |ui, _| close(ui));
    }
    let head = ui.hbox(12.0, &[heading, push, done]);
    ui.set_alignment(head, Pos::CenterLeft);

    let body = ui.stack(&[]);
    let nav = |ui: &mut Ui, label: &str, icon: &str, color: &str| {
        let glyph = icons::icon(ui, icon, 17.0, Rgba::web(color));
        let item = ui.button(label);
        ui.set_classes(item, &["button", "ps-nav", "no-motion"]);
        ui.set_graphic(item, Some(glyph));
        ui.set_graphic_text_gap(item, 12.0);
        ui.set_max_width(item, MAX);
        item
    };
    let tabs: Vec<NodeId> = sections
        .iter()
        .map(|(name, icon, _)| {
            let tab = nav(ui, name, icon, "#B9B5BD");
            ui.add(sidebar, tab);
            tab
        })
        .collect();
    // deleting is apart from everything else, at the foot of the sidebar
    let push_down = widgets::vspacer(ui);
    let delete = nav(ui, "Delete profile", "trash", "#FF6B70");
    ui.add_class(delete, "ps-nav-danger");
    let go = leave(with(profiles::confirm_delete));
    ui.on_action(delete, move |ui, _| go(ui));
    ui.add_all(sidebar, &[push_down, delete]);
    let tabs = Rc::new(tabs);
    let pages: Vec<NodeId> = sections.iter().map(|(_, _, page)| *page).collect();
    for (i, page) in pages.iter().enumerate() {
        ui.add(body, *page);
        ui.set_child_alignment(*page, Pos::TopLeft);
        ui.set_max_height(*page, USE_PREF_SIZE);
        ui.set_shown(*page, i == 0);
    }
    ui.add_class(tabs[0], "ps-nav-on");
    let scroll = ui.scroll_pane(Some(body));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    for (i, tab) in tabs.iter().enumerate() {
        let (tabs, pages, title) = (tabs.clone(), pages.clone(), sections[i].0);
        ui.on_action(*tab, move |ui, _| {
            for (j, (tab, page)) in tabs.iter().zip(&pages).enumerate() {
                ui.toggle_class(*tab, "ps-nav-on", i == j);
                ui.set_shown(*page, i == j);
            }
            ui.set_text(heading, title);
            ui.set_vvalue(scroll, 0.0);
            if !crate::app::app().tour {
                crate::shell::motion::popover(ui, pages[i]);
            }
        });
    }

    let main = ui.vbox(14.0, &[head, scroll]);
    ui.set_padding(main, (18.0, 18.0, 18.0, 18.0));
    ui.set_hgrow(main, Priority::Always);
    ui.set_min_width(main, 0.0);
    let panel = ui.hbox(0.0, &[sidebar, main]);
    ui.set_style(
        panel,
        "-fx-background-color: #151317; -fx-background-radius: 18; -fx-border-color: rgba(255,255,255,0.10); -fx-border-radius: 18; \
         -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.55), 36, 0.2, 0, 10);",
    );
    // never larger than the window, so the close button stays reachable. The listeners go with the backdrop.
    let fit = move |ui: &mut Ui, area: NodeId| {
        let (w, h) = (ui.width(area), ui.height(area));
        if w > 0.0 && h > 0.0 && ui.exists(panel) {
            let (w, h) = ((w - 60.0).min(WIDTH), (h - 60.0).min(HEIGHT));
            ui.set_pref_width(panel, w);
            ui.set_max_width(panel, w);
            ui.set_pref_height(panel, h);
            ui.set_max_height(panel, h);
        }
    };
    ui.listen(backdrop, Prop::Width, fit);
    ui.listen(backdrop, Prop::Height, fit);
    fit(ui, host);
    window.set(Some(panel));
    ui.add(backdrop, panel);
    ui.set_child_alignment(panel, Pos::Center);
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
    ui.request_focus(done);
    if !app.tour {
        let ease = Interpolator::Spline(0.16, 1.0, 0.3, 1.0);
        ui.set_opacity(backdrop, 0.0);
        let fade = ui.fade(220.0, backdrop, None, Some(1.0));
        ui.play(fade);
        let grow = ui.scale_transition(320.0, panel, (Some(0.94), Some(0.94)), (Some(1.0), Some(1.0)));
        ui.set_interpolator(grow, ease.clone());
        let rise = ui.translate(320.0, panel, (None, Some(18.0)), (None, Some(0.0)));
        ui.set_interpolator(rise, ease);
        ui.play(grow);
        ui.play(rise);
    }
}

fn open_folder(ui: &mut Ui, dir: &std::path::Path) {
    match std::fs::create_dir_all(dir) {
        Ok(()) => widgets::open_external(&dir.to_string_lossy()),
        Err(e) => crate::screens::kit::inform(ui, AlertType::Error, "Couldn't open folder", None, &e.to_string()),
    }
}
