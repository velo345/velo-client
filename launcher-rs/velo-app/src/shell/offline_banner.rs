//! `ui/OfflineBanner`: a small chip beside the Velo logo while there's no internet; it pushes nothing down.

use crate::widgets;
use velo_system::connectivity;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

pub fn build(ui: &mut Ui, retry: fn(&mut Ui)) -> NodeId {
    let icon = icons::icon_width(ui, "wifi-off", 16.0, Rgba::web("#ffc25c"), 2.2);
    let badge = ui.stack(&[icon]);
    ui.add_class(badge, "offline-badge");
    let title = widgets::label(ui, "Offline", &["offline-title"]);
    ui.set_min_width(title, USE_PREF_SIZE);
    let again = widgets::button(ui, "", &["offline-retry"]);
    let arrow = icons::icon_width(ui, "refresh", 14.0, Rgba::web("#f5f3ee"), 2.2);
    ui.set_graphic(again, Some(arrow));
    widgets::tooltip(ui, again, "Try again");
    ui.on_action(again, move |ui, _| {
        ui.set_disable(again, true);
        ui.set_text(title, "Checking...");
        retry(ui);
        widgets::later(ui, 4000.0, move |ui| {
            ui.set_disable(again, false);
            ui.set_text(title, "Offline");
        });
    });
    let chip = ui.hbox(9.0, &[badge, title, again]);
    ui.set_alignment(chip, Pos::CenterLeft);
    ui.add_class(chip, "offline-chip");
    ui.set_min_width(chip, USE_PREF_SIZE);
    widgets::tooltip(ui, title, "Singleplayer and LAN still work. Servers, Store, friends and downloads come back when you're online.");
    let sync = move |ui: &mut Ui| {
        let show = connectivity::offline();
        if show {
            ui.set_shown(chip, true);
            ui.set_opacity(chip, 0.0);
        } else if !ui.is_visible(chip) {
            return;
        }
        let slide = ui.timeline(vec![KeyFrame::new(
            if show { 320.0 } else { 220.0 },
            vec![
                KeyValue::eased(Target::Opacity(chip), if show { 1.0 } else { 0.0 }, ui_motion::EASE_OUT),
                KeyValue::eased(Target::TranslateX(chip), if show { 0.0 } else { -10.0 }, ui_motion::EASE_OUT),
            ],
        )]);
        ui.set_translate_x(chip, if show { -10.0 } else { 0.0 });
        ui.play(slide);
        if !show {
            widgets::later(ui, 240.0, move |ui| {
                if !connectivity::offline() {
                    ui.set_shown(chip, false);
                }
            });
        }
    };
    ui.set_shown(chip, false);
    let handle = std::sync::Mutex::new(ui.handle());
    connectivity::on_change(move || handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(sync));
    ui.run_later(sync);
    chip
}
