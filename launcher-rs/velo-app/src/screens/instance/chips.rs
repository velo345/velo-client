//! The banner's chips: `ui/LoaderPicker` (the Fabric Loader chip and its popover) and `ui/GraphicsApiToggle`.

use crate::screens::kit;
use crate::shell::{motion, popover, toasts};
use crate::{data, skeleton, widgets};
use velo_core::instance::Instance;
use velo_core::version::GameVersion;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

const SEGMENT: f64 = 74.0;

fn tag(ui: &mut Ui, text: &str, style: &str) -> NodeId {
    widgets::label(ui, text, &["version-tag-pill", style])
}

/// A row's short slide-and-fade (the lists cascade in, capped so long lists don't take ages).
pub fn cascade(ui: &mut Ui, row: NodeId, index: usize) {
    if index >= 12 || crate::app::app().tour {
        return;
    }
    ui.set_opacity(row, 0.0);
    let fade = ui.fade(180.0, row, None, Some(1.0));
    let slide = ui.translate(220.0, row, (None, Some(6.0)), (None, Some(0.0)));
    ui.set_interpolator(slide, ui_motion::EASE_OUT);
    let both = ui.parallel(vec![fade, slide]);
    ui.set_delay(both, index as f64 * 22.0);
    ui.play(both);
}

/// `LoaderPicker.chip(instance, changed)`.
pub fn loader_chip(ui: &mut Ui, instance: &Instance) -> NodeId {
    let app = crate::app::app();
    let version = GameVersion::by_id(data::version_of(instance)).ok();
    let kind = widgets::label(ui, "FABRIC", &["chip-kind"]);
    let current = version.map(|v| velo_core::meta::loader_for_instance(&app.env, data::id_of(instance), &v)).unwrap_or_default();
    let number = widgets::label(ui, &current, &["chip-value"]);
    let chevron = icons::icon_width(ui, "chevron-down", 12.0, Rgba::WHITE, 2.4);
    let content = ui.hbox(6.0, &[kind, number, chevron]);
    ui.set_alignment(content, Pos::CenterLeft);
    let chip = ui.label("");
    ui.set_graphic(chip, Some(content));
    ui.add_class(chip, "header-chip");
    widgets::tooltip(ui, chip, "Fabric Loader for this profile - click to pick another build");
    let instance = instance.clone();
    ui.on_mouse_clicked(chip, move |ui, _| {
        if let Some(version) = version {
            open_loader_popover(ui, chip, number, &instance, version);
        }
    });
    chip
}

fn version_row(ui: &mut Ui, label: &str, current: bool, tags: Vec<NodeId>) -> NodeId {
    let number = widgets::label(ui, label, &["version-menu-number"]);
    ui.set_hgrow(number, Priority::Always);
    ui.set_max_width(number, MAX);
    let row = ui.hbox(8.0, &[number]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "version-menu-row");
    if current {
        ui.add_class(row, "version-menu-row-current");
    }
    ui.add_all(row, &tags);
    if current {
        let check = icons::icon_width(ui, "check", 16.0, Rgba::web("#7dd3a0"), 2.4);
        ui.add(row, check);
    } else {
        let gap = ui.region();
        ui.set_min_width(gap, 16.0);
        ui.add(row, gap);
    }
    row
}

fn open_loader_popover(ui: &mut Ui, chip: NodeId, value: NodeId, instance: &Instance, version: GameVersion) {
    let app = crate::app::app();
    // read here: the background jobs below run off the UI thread, where `app()` doesn't exist
    let tour = app.tour;
    let list = ui.vbox(2.0, &[]);
    let loading = skeleton::list(ui, 4);
    ui.add(list, loading);
    let mc = data::version_of(instance).to_string();
    let header = widgets::label(ui, &format!("Fabric Loader for Minecraft {mc}"), &["version-menu-header"]);
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.set_max_height(scroll, 320.0);
    let note = widgets::label(ui, &format!("Applies on the next start. Velo is tested with {}.", version.fabric_loader), &["t-muted"]);
    ui.set_wrap_text(note, true);
    // Fabric API below the loader: the version in this profile, newer and older builds to switch to
    let api_header = widgets::label(ui, "FABRIC API", &["version-menu-header"]);
    let api_list = ui.vbox(2.0, &[]);
    let loading = skeleton::list(ui, 2);
    ui.add(api_list, loading);
    let content = ui.vbox(6.0, &[header, scroll, note, api_header, api_list]);
    let Some(popup) = popover::show(ui, chip, content, popover::Side::BelowLeft, 320.0) else { return };
    let mods_dir = app.env.mods_dir(data::id_of(instance));
    let installed_api = installed_fabric_api(&mods_dir);
    let mc_api = mc.clone();
    let dir = mods_dir.clone();
    widgets::background(
        ui,
        move || if tour { None } else { velo_core::modrinth::versions("fabric-api", Some(&mc_api), "mod", "fabric").ok() },
        move |ui, versions| {
            if !ui.exists(api_list) {
                return;
            }
            ui.rebuild(api_list, &[]);
            let Some(versions) = versions.filter(|v| !v.is_empty()) else {
                let text = format!("No Fabric API for {mc}");
                let none = widgets::label(ui, &text, &["t-muted"]);
                ui.add(api_list, none);
                return;
            };
            for (i, v) in versions.iter().take(5).enumerate() {
                let number = v.version_number.clone().unwrap_or_default();
                let is_current = installed_api.as_ref().is_some_and(|a| {
                    number.starts_with(a.split('+').next().unwrap_or("")) && a.starts_with(number.split('+').next().unwrap_or(""))
                });
                let mut tags = Vec::new();
                if i == 0 {
                    tags.push(tag(ui, "Newest", "version-tag-newest"));
                }
                let row = version_row(ui, &number, is_current, tags);
                let (v, dir, chip_node) = (v.clone(), dir.clone(), chip);
                ui.on_mouse_clicked(row, move |ui, _| {
                    if is_current {
                        return;
                    }
                    ui.hide_popup(popup);
                    toasts::show(ui, chip_node, "check", "#3DDC97", &format!("Getting Fabric API {}...", v.version_number.clone().unwrap_or_default()));
                    let (v, dir, env) = (v.clone(), dir.clone(), crate::app::app().env.clone());
                    widgets::background(
                        ui,
                        move || change_fabric_api(&env, &v, &dir),
                        move |ui, result| match result {
                            Ok(number) => toasts::show(ui, chip_node, "check", "#3DDC97", &format!("Fabric API {number} - used from the next start")),
                            Err(e) => toasts::show(ui, chip_node, "check", "#3DDC97", &format!("Couldn't change Fabric API: {e}")),
                        },
                    );
                });
                ui.add(api_list, row);
            }
        },
    );
    let current = version_current(instance, &version);
    widgets::background(
        ui,
        move || if tour { None } else { velo_core::meta::available_loaders(&mc_of(&version)).ok() },
        move |ui, builds| {
            if !ui.exists(list) {
                return;
            }
            ui.rebuild(list, &[]);
            // `builds == null ? "Couldn't reach Fabric - try again" : "No loader builds found"`
            let builds_missing = builds.is_none();
            let Some(builds) = builds.filter(|b| !b.is_empty()) else {
                let words = if builds_missing { "Couldn't reach Fabric - try again" } else { "No loader builds found" };
                let none = widgets::label(ui, words, &["t-muted"]);
                ui.add(list, none);
                return;
            };
            for (i, build) in builds.iter().take(40).enumerate() {
                let is_current = build.version == current;
                let mut tags = Vec::new();
                if !build.stable {
                    tags.push(tag(ui, "Beta", "version-tag-beta"));
                }
                if build.version == version.fabric_loader {
                    tags.push(tag(ui, "Recommended", "version-tag-newest"));
                }
                let row = version_row(ui, &build.version, is_current, tags);
                let (number, instance_id) = (build.version.clone(), current_id());
                ui.on_mouse_clicked(row, move |ui, _| {
                    ui.hide_popup(popup);
                    if is_current {
                        return;
                    }
                    let env = crate::app::app().env.clone();
                    match velo_core::meta::set_loader(&env, &instance_id, &version, Some(&number)) {
                        Ok(()) => {
                            ui.set_text(value, &number);
                            toasts::show(ui, chip, "check", "#3DDC97", &format!("Fabric Loader {number} - used from the next start"));
                        }
                        Err(e) => toasts::show(ui, chip, "check", "#3DDC97", &format!("Couldn't change the loader: {e}")),
                    }
                });
                ui.add(list, row);
                chips_cascade(ui, row, i);
            }
        },
    );
    LOADER_CONTEXT.with(|c| *c.borrow_mut() = Some(data::id_of(instance).to_string()));
}

thread_local! {
    static LOADER_CONTEXT: std::cell::RefCell<Option<String>> = const { std::cell::RefCell::new(None) };
}

fn current_id() -> String {
    LOADER_CONTEXT.with(|c| c.borrow().clone().unwrap_or_default())
}

fn chips_cascade(ui: &mut Ui, row: NodeId, i: usize) {
    cascade(ui, row, i);
}

fn mc_of(version: &GameVersion) -> String {
    version.id.to_string()
}

fn version_current(instance: &Instance, version: &GameVersion) -> String {
    velo_core::meta::loader_for_instance(&crate::app::app().env, data::id_of(instance), version)
}

/// The Fabric API version in a mods folder ("0.139.2+26.2"), from its file name.
fn installed_fabric_api(mods_dir: &std::path::Path) -> Option<String> {
    std::fs::read_dir(mods_dir).ok()?.flatten().map(|e| e.file_name().to_string_lossy().into_owned()).find_map(|n| {
        (n.starts_with("fabric-api-") && n.ends_with(".jar")).then(|| n["fabric-api-".len()..n.len() - 4].to_string())
    })
}

fn change_fabric_api(env: &velo_core::env::Env, v: &velo_core::modrinth::ProjectVersion, mods_dir: &std::path::Path) -> Result<String, String> {
    let file = v.primary_file().ok_or("no file")?;
    let temp = mods_dir.join(format!(".velo-download-{}.part", file.filename));
    velo_core::download::ensure(env, &file.url, &temp, None, 0, &|_| {}).map_err(|e| e.to_string())?;
    if let Ok(old) = std::fs::read_dir(mods_dir) {
        for p in old.flatten() {
            let n = p.file_name().to_string_lossy().into_owned();
            if n.starts_with("fabric-api-") && n.ends_with(".jar") {
                let _ = std::fs::remove_file(p.path());
            }
        }
    }
    std::fs::rename(&temp, mods_dir.join(&file.filename)).map_err(|e| e.to_string())?;
    Ok(v.version_number.clone().unwrap_or_default())
}

/// `GraphicsApiToggle.build(instance)`: Vulkan | OpenGL (26.2+), None for versions without the choice.
pub fn graphics_toggle(ui: &mut Ui, instance: &Instance) -> Option<NodeId> {
    let app = crate::app::app();
    let mc = data::version_of(instance).to_string();
    // 1.21.11 only where the installed Velo jar brings Velo's own renderer (no VulkanMod fallback any more)
    if !velo_core::graphics::available(&app.env, &mc) {
        return None;
    }
    let id = data::id_of(instance).to_string();
    let opengl = std::rc::Rc::new(std::cell::Cell::new(velo_core::graphics::effective(&app.env, &id, &mc) == "opengl"));
    let knob = widgets::region(ui, &["gapi-knob"]);
    ui.set_min_size(knob, SEGMENT, 24.0);
    ui.set_max_size(knob, SEGMENT, 24.0);
    ui.set_translate_x(knob, if opengl.get() { SEGMENT } else { 0.0 });
    let vulkan = segment(ui, "Vulkan");
    let gl = segment(ui, "OpenGL");
    let labels = ui.hbox(0.0, &[vulkan, gl]);
    let pill = ui.stack(&[knob, labels]);
    ui.set_child_alignment(knob, Pos::CenterLeft);
    ui.add_class(pill, "gapi-pill");
    ui.set_max_width(pill, USE_PREF_SIZE);
    let note = vulkan_note(&app.env, &mc);
    let text = format!(
        "Graphics API for this profile. Vulkan is faster on most PCs; OpenGL is needed for Iris shaders and some older mods. Applies on the next start.{}",
        note.map(|n| format!("\n\n{n}")).unwrap_or_default()
    );
    ui.install_tooltip(pill, Tooltip::new(&text));
    let paint = {
        let opengl = opengl.clone();
        move |ui: &mut Ui| {
            ui.remove_class(vulkan, "gapi-on");
            ui.remove_class(gl, "gapi-on");
            ui.add_class(if opengl.get() { gl } else { vulkan }, "gapi-on");
        }
    };
    paint(ui);
    let pick = {
        let opengl = opengl.clone();
        move |ui: &mut Ui, to_gl: bool| {
            if to_gl == opengl.get() {
                return;
            }
            let app = crate::app::app();
            let running = velo_system::running::count_running(&id) > 0;
            if let Err(e) = velo_core::graphics::write(&app.env, &id, if to_gl { "opengl" } else { "vulkan" }) {
                toasts::show(ui, pill, "warning", "#ff9a9a", &format!("Couldn't save: {e}"));
                return;
            }
            opengl.set(to_gl);
            let glide = ui.translate(280.0, knob, (None, None), (Some(if to_gl { SEGMENT } else { 0.0 }), None));
            ui.set_interpolator(glide, ui_motion::back_out_soft());
            ui.play(glide);
            paint(ui);
            if running {
                toasts::show(ui, pill, "info", "#7dbbff", &format!("Switches to {} the next time you start this profile", if to_gl { "OpenGL" } else { "Vulkan" }));
            }
        }
    };
    let p = pick.clone();
    ui.on_mouse_clicked(vulkan, move |ui, _| p(ui, false));
    ui.on_mouse_clicked(gl, move |ui, _| pick(ui, true));
    let _ = (kit::inform as fn(&mut Ui, AlertType, &str, Option<&str>, &str), motion::popover as fn(&mut Ui, NodeId));
    Some(pill)
}

/// The sandbox switch beside the graphics one: Off | On, off unless the player turns it on. Same look.
pub fn sandbox_toggle(ui: &mut Ui, instance: &Instance) -> NodeId {
    let id = data::id_of(instance).to_string();
    let on = std::rc::Rc::new(std::cell::Cell::new(saved(&id).is_some_and(|i| i.sandbox())));
    let knob = widgets::region(ui, &["gapi-knob"]);
    ui.set_min_size(knob, SEGMENT, 24.0);
    ui.set_max_size(knob, SEGMENT, 24.0);
    ui.set_translate_x(knob, if on.get() { SEGMENT } else { 0.0 });
    let off_label = segment(ui, "Off");
    let on_label = segment(ui, "On");
    let labels = ui.hbox(0.0, &[off_label, on_label]);
    let pill = ui.stack(&[knob, labels]);
    ui.set_child_alignment(knob, Pos::CenterLeft);
    ui.add_class(pill, "gapi-pill");
    ui.set_max_width(pill, USE_PREF_SIZE);
    ui.install_tooltip(
        pill,
        Tooltip::new(
            "Sandbox - try unknown mods safely. The game can only change files in this profile's folder and cannot see your \
             documents, browser or other apps. The internet stays on. Velo's cosmetics, cloud sync and other profiles are not \
             available inside it, and some links and folder buttons may not open. Applies on the next start.",
        ),
    );
    let paint = {
        let on = on.clone();
        move |ui: &mut Ui| {
            ui.remove_class(off_label, "gapi-on");
            ui.remove_class(on_label, "gapi-on");
            ui.add_class(if on.get() { on_label } else { off_label }, "gapi-on");
        }
    };
    paint(ui);
    let pick = move |ui: &mut Ui, want: bool| {
        if want == on.get() {
            return;
        }
        let env = crate::app::app().env.clone();
        let result = saved(&id).ok_or_else(|| "profile not found".to_string()).and_then(|i| {
            velo_core::instance::store::save(&env, &i.with_sandbox(want)).map_err(|e| e.to_string())
        });
        if let Err(e) = result {
            toasts::show(ui, pill, "warning", "#ff9a9a", &format!("Couldn't save: {e}"));
            return;
        }
        on.set(want);
        let glide = ui.translate(280.0, knob, (None, None), (Some(if want { SEGMENT } else { 0.0 }), None));
        ui.set_interpolator(glide, ui_motion::back_out_soft());
        ui.play(glide);
        paint(ui);
        if velo_system::running::count_running(&id) > 0 {
            toasts::show(ui, pill, "info", "#7dbbff", "Applies the next time you start this profile");
        }
        crate::app::app().refresh_launch_bar(ui);
    };
    let p = pick.clone();
    ui.on_mouse_clicked(off_label, move |ui, _| p(ui, false));
    ui.on_mouse_clicked(on_label, move |ui, _| pick(ui, true));
    pill
}

/// The profile as it is saved now (the page's own copy can be older).
fn saved(id: &str) -> Option<Instance> {
    velo_core::instance::store::load_all(&crate::app::app().env).into_iter().find(|i| i.id.as_deref() == Some(id))
}

fn segment(ui: &mut Ui, text: &str) -> NodeId {
    let label = widgets::label(ui, text, &["gapi-segment"]);
    ui.set_min_width(label, SEGMENT);
    ui.set_pref_width(label, SEGMENT);
    ui.set_alignment(label, Pos::Center);
    label
}

/// `GraphicsApi.vulkanNote`: how Vulkan gets in on this version.
fn vulkan_note(env: &velo_core::env::Env, mc: &str) -> Option<String> {
    velo_core::graphics::own_renderer(env, mc).then(|| {
        format!(
            "Vulkan on {mc} is Velo's own renderer (new), with Sodium, and the default. Shader packs (Iris) need OpenGL: profiles with Iris or another OpenGL-only mod start on OpenGL."
        )
    })
}
