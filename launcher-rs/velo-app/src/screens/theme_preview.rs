//! A theme's sample for the theme picker and the theme editor: the launcher's own nav, profile, switch and Play, styled
//! by the launcher's stylesheet with that theme's colours. No drawn picture of the game.

use crate::{data, widgets};
use velo_core::theme::LauncherTheme;
use velo_ui::prelude::*;

pub fn sample(ui: &mut Ui, t: &LauncherTheme, width: f64) -> NodeId {
    let radius = f64::from(t.corner_radius) * 0.6;
    let nav = ui.hbox(2.0, &[]);
    ui.add_class(nav, "v-slots");
    for (i, name) in ["home", "server", "layers", "hanger"].into_iter().enumerate() {
        let glyph = icons::icon(ui, name, 14.0, Rgba::web(if i == 0 { "#161718" } else { "#c9c9d1" }));
        let slot = ui.stack(&[glyph]);
        ui.add_class(slot, "v-slot");
        if i == 0 {
            ui.add_class(slot, "v-slot-on");
        }
        ui.set_style(slot, &format!("-fx-min-width: 36; -fx-min-height: 28; -fx-pref-height: 28; -fx-max-height: 28; -fx-padding: 0; -fx-background-radius: {radius:.1};"));
        ui.add(nav, slot);
    }
    ui.set_max_size(nav, USE_PREF_SIZE, USE_PREF_SIZE);

    let name = widgets::label(ui, "Survival", &["t-strong"]);
    let version = widgets::label(ui, "Minecraft 1.21.11", &["t-muted"]);
    ui.set_style(version, "-fx-font-size: 11px;");
    let words = ui.vbox(1.0, &[name, version]);
    let space = widgets::hspacer(ui);
    let toggle = crate::screens::parts::toggle(ui, true, |_, _| {});
    ui.set_focus_traversable(toggle, false);
    let card = ui.hbox(8.0, &[words, space, toggle]);
    ui.set_alignment(card, Pos::CenterLeft);
    ui.set_style(card, &format!("-fx-background-color: -v-solid; -fx-background-radius: {radius:.1}; -fx-padding: 7 10 7 10;"));

    let play = widgets::button(ui, "Play", &["v-play"]);
    let glyph = icons::icon(ui, "play", 12.0, widgets::argb(t.on_accent()));
    ui.set_graphic(play, Some(glyph));
    ui.set_focus_traversable(play, false);
    ui.set_max_width(play, MAX);
    ui.set_style(play, &format!("-fx-font-size: 14px; -fx-min-height: 34; -fx-pref-height: 34; -fx-max-height: 34; -fx-background-radius: {radius:.1}; -fx-border-radius: {radius:.1};"));

    let boxed = ui.vbox(8.0, &[nav, card, play]);
    ui.set_alignment(boxed, Pos::TopCenter);
    ui.set_min_width(boxed, width);
    ui.set_pref_width(boxed, width);
    ui.set_max_width(boxed, width);
    let darkness = data::settings(&crate::app::app().env).glass_darkness;
    let colours = velo_ui::theme::theme_style(t, Rgba::rgb(26, 24, 29), darkness);
    ui.set_style(boxed, &format!("{colours} -fx-background-color: -v-ground; -fx-background-radius: 9; -fx-padding: 10;"));
    // a picture of the parts: clicks belong to whatever holds it
    ui.set_mouse_transparent(boxed, true);
    boxed
}
