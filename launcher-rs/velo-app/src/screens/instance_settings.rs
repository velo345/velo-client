//! `ui/InstanceSettingsDialog`: a profile's RAM, JVM arguments and performance mods.

use crate::{data, widgets};
use velo_core::instance::{store, Instance};
use velo_core::{memory, mods};
use velo_ui::prelude::*;

fn total_system_memory_mb() -> i64 {
    let total = memory::machine().total_mb;
    if total > 0 {
        total
    } else {
        16384
    }
}

/// Shows the dialog; OK saves the profile (`InstanceStore.save`) and refreshes the Play card.
pub fn show(ui: &mut Ui, instance: Instance) {
    let app = crate::app::app();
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

    let min_slider = ui.slider(512.0, system as f64, initial_min as f64);
    let min_label = ui.label(&format!("{initial_min} MB"));
    ui.listen(min_slider, Prop::Value, move |ui, s| {
        let v = ui.slider_value(s).round();
        ui.set_text(min_label, &format!("{v} MB"));
    });
    let max_slider = ui.slider(1024.0, system as f64, initial_max as f64);
    let max_label = ui.label(&format!("{initial_max} MB"));
    ui.listen(max_slider, Prop::Value, move |ui, s| {
        let v = ui.slider_value(s).round();
        ui.set_text(max_label, &format!("{v} MB"));
    });
    let extra = ui.text_field(instance.extra_jvm_args.as_deref().unwrap_or(""));
    ui.set_prompt_text(extra, "e.g. -XX:+UseG1GC");

    let automatic = ui.check_box(&format!("Automatic memory (recommended) - currently {}", auto_plan.summary()));
    ui.set_selected(automatic, initially_auto);
    let why = widgets::label(ui, &auto_plan.reasons.join(" - "), &["version-tag"]);
    ui.set_wrap_text(why, true);
    let sync = move |ui: &mut Ui| {
        let on = ui.is_selected(automatic);
        ui.set_disable(min_slider, on);
        ui.set_disable(max_slider, on);
    };
    ui.on_action(automatic, move |ui, _| sync(ui));
    sync(ui);

    let grid = ui.grid();
    ui.set_hgap(grid, 12.0);
    ui.set_vgap(grid, 12.0);
    ui.set_padding(grid, 16.0);
    ui.grid_add(grid, automatic, 0, 0, 3, 1);
    ui.grid_add(grid, why, 0, 1, 3, 1);
    // Rust only (owner 2026-12-01): a higher heap floor where the PC has room; the decision as Play would make it now
    let reserve = ui.check_box("Reserve memory up front (smoother FPS) - Automatic");
    ui.set_selected(reserve, instance.reserve_memory() != Some(false));
    let pc = memory::machine();
    // an Automatic profile plans the same as `auto_plan`: no second walk of its folders on the UI thread
    let mut now = if initially_auto { auto_plan.clone() } else { memory::plan(&app.env, Some(&instance), &settings, pc) };
    let others = velo_system::running::running().iter().filter(|r| r.is_alive()).count();
    memory::reserve_up_front(&mut now, pc, memory::native_overhead_mb(&app.env, Some(&instance)), &instance.with_reserve_memory(None), &[], others);
    let reserve_why = widgets::label(
        ui,
        &format!(
            "Java normally starts with a small heap and collects garbage often (short stutters). With enough free RAM, Velo reserves \
             1.5-3 GB for it at the start, so it collects far less often - but that memory stays with the game until it closes. \
             Only on PCs with 12 GB or more, never next to another running game, and only when 4 GB stays free after the reserved \
             memory. When on, it would now be: {}.",
            now.reserve.describe()
        ),
        &["version-tag"],
    );
    ui.set_wrap_text(reserve_why, true);
    ui.grid_add(grid, reserve, 0, 4, 3, 1);
    ui.grid_add(grid, reserve_why, 0, 5, 3, 1);
    for (row, text, field, value) in [(2, "Minimum RAM", min_slider, Some(min_label)), (3, "Maximum RAM", max_slider, Some(max_label)), (6, "Extra JVM args", extra, None)] {
        let l = ui.label(text);
        ui.grid_add(grid, l, 0, row, 1, 1);
        ui.grid_add(grid, field, 1, row, 1, 1);
        if let Some(value) = value {
            ui.grid_add(grid, value, 2, row, 1, 1);
        }
    }
    let info = widgets::label(ui, &format!("This computer has {system} MB of RAM."), &["version-tag"]);
    ui.grid_add(grid, info, 0, 7, 1, 1);
    let state = mods::read_state(&app.env, data::id_of(&instance));
    let perf = ui.check_box("Install recommended mods (Sodium, Lithium, FerriteCore, EntityCulling, ImmediatelyFast, ModernFix, Wavey Capes, Mod Menu)");
    ui.set_selected(perf, state.enabled);
    ui.grid_add(grid, perf, 0, 8, 3, 1);
    let horizons = ui.check_box("Distant Horizons - see terrain far past your render distance (uses more RAM and CPU)");
    ui.set_selected(horizons, state.distant_horizons);
    ui.grid_add(grid, horizons, 0, 9, 3, 1);
    let sandbox = ui.check_box("Sandbox - try unknown mods safely");
    ui.set_selected(sandbox, instance.sandbox());
    ui.grid_add(grid, sandbox, 0, 10, 3, 1);
    let sandbox_why = widgets::label(
        ui,
        "Off by default. The game can only change files in this profile's folder and cannot see your documents, browser or other \
         apps. The internet stays on. Velo's cosmetics, cloud sync and other profiles are not available inside it, and some \
         links and folder buttons may not open.",
        &["version-tag"],
    );
    ui.set_wrap_text(sandbox_why, true);
    ui.grid_add(grid, sandbox_why, 0, 11, 3, 1);

    let save = ButtonType::new("Save", 'O');
    let dialog = Dialog {
        title: format!("{} - Settings", data::name_of(&instance)),
        header_text: Some(format!("{} - RAM & JVM Settings", data::name_of(&instance))),
        content: Some(grid),
        buttons: vec![ButtonType::cancel(), save.clone()],
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    handle.set_on_result(move |ui, result| {
        if result.as_ref() != Some(&save) {
            return;
        }
        let env = crate::app::app().env.clone();
        let (perf_on, dh_on) = (ui.is_selected(perf), ui.is_selected(horizons));
        if state.enabled != perf_on || state.distant_horizons != dh_on {
            let mut changed = state.clone();
            changed.enabled = perf_on;
            changed.distant_horizons = dh_on;
            mods::write_state(&env, data::id_of(&instance), &changed);
        }
        let extra = ui.get_text(extra).trim().to_string();
        let extra = (!extra.is_empty()).then_some(extra);
        let reserve_choice = (!ui.is_selected(reserve)).then_some(false);
        let instance = instance.with_reserve_memory(reserve_choice).with_sandbox(ui.is_selected(sandbox));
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
    });
    ui.show_dialog(app.shell().win, &handle);
}
