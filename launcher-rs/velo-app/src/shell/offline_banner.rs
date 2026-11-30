//! `ui/OfflineBanner`: the strip under the top bar while there's no internet.

use crate::widgets;
use velo_system::connectivity;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

pub fn build(ui: &mut Ui, retry: fn(&mut Ui)) -> NodeId {
    let icon = icons::icon_width(ui, "globe", 15.0, Rgba::web("#f7c04a"), 2.2);
    let title = widgets::label(ui, "You're offline", &["offline-title"]);
    let text = widgets::label(
        ui,
        "Singleplayer and LAN still work with your saved account. Servers, Store, friends and mod downloads come back when you're online.",
        &["offline-text"],
    );
    ui.set_min_width(text, 0.0);
    ui.set_hgrow(text, Priority::Always);
    let again = widgets::button(ui, "Try again", &["offline-retry"]);
    ui.on_action(again, move |ui, _| {
        ui.set_disable(again, true);
        ui.set_text(again, "Checking...");
        retry(ui);
        widgets::later(ui, 4000.0, move |ui| {
            ui.set_disable(again, false);
            ui.set_text(again, "Try again");
        });
    });
    let row = ui.hbox(10.0, &[icon, title, text, again]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "offline-banner");
    let holder = ui.stack(&[row]);
    // the height animates between 0 and the row's; the clip keeps the folding row from drawing outside
    widgets::follow_clip(ui, holder, 0.0);
    ui.set_min_height(holder, 0.0);
    ui.set_pref_height(holder, 0.0);
    ui.set_max_height(holder, USE_PREF_SIZE);
    let sync = move |ui: &mut Ui| {
        let show = connectivity::offline();
        let target = if show { ui.pref_height(row, -1.0).max(40.0) } else { 0.0 };
        let ip = if show { ui_motion::EASE_OUT } else { Interpolator::EaseIn };
        let slide = ui.timeline(vec![KeyFrame::new(if show { 340.0 } else { 240.0 }, vec![KeyValue::eased(Target::PrefHeight(holder), target, ip)])]);
        ui.play(slide);
    };
    let handle = std::sync::Mutex::new(ui.handle());
    connectivity::on_change(move || handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(sync));
    ui.run_later(sync);
    holder
}
