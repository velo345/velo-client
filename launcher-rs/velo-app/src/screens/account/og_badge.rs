//! `ui/OgBadgeDialog`: the thank-you to the first players, once - use the gold OG badge or keep the normal one.

use crate::app::app;
use crate::{res, widgets};
use std::cell::Cell;
use velo_core::data::badges;
use velo_ui::prelude::*;

thread_local! {
    static OPEN: Cell<bool> = const { Cell::new(false) };
}

pub fn show(ui: &mut Ui) {
    let env = app().env.clone();
    if OPEN.with(Cell::get) || badges::og_thanked(&env) {
        return;
    }
    OPEN.with(|o| o.set(true));
    badges::og_set_thanked(&env);

    let badge = ui.image_view(res::resource("badge_og.png", 176.0, 88.0));
    let art = ui.stack(&[badge]);
    ui.set_padding(art, (26.0, 0.0, 22.0, 0.0));
    ui.set_style(art, "-fx-background-color: radial-gradient(center 50% 50%, radius 70%, rgba(247,192,74,0.22), rgba(247,192,74,0.0));-fx-background-radius: 14;");
    let title = widgets::label(ui, "Thank you for being here from the start", &["error-dialog-title"]);
    ui.set_wrap_text(title, true);
    let text = widgets::label(
        ui,
        "You got Velo in its first two weeks - that makes you OG. As a thank-you, your account can show the gold OG badge next to your name instead of the normal one: in chat, the tab list and above your head, for every Velo player.",
        &["error-dialog-message"],
    );
    ui.set_wrap_text(text, true);
    let hint = widgets::label(ui, "It's your choice - switch any time on the Account page or in the game (Velo Network settings).", &["t-muted"]);
    ui.set_wrap_text(hint, true);
    let use_it = widgets::button(ui, "Use the OG badge", &["buy-button"]);
    let keep = widgets::button(ui, "Keep the normal badge", &["ghost-button"]);
    let buttons = ui.hbox(10.0, &[use_it, keep]);
    ui.set_alignment(buttons, Pos::CenterLeft);
    let root = ui.vbox(14.0, &[art, title, text, buttons, hint]);
    ui.set_padding(root, 6.0);
    ui.set_pref_width(root, 480.0);
    // closing with Esc keeps the default (normal badge); the buttons above are the real choice
    let dialog = Dialog { title: "You're OG".into(), content: Some(root), buttons: vec![ButtonType::close()], ..Default::default() };
    let handle = ui.build_dialog(dialog);
    if let Some(close) = handle.button(&ButtonType::close()) {
        ui.set_shown(close, false);
    }
    for (button, value) in [(use_it, true), (keep, false)] {
        let h = handle.clone();
        ui.on_action(button, move |ui, _| {
            crate::widgets::switch_badge("og", value, crate::app::app().net.store.is_plus_cached());
            crate::app::app().refresh_account_badge(ui);
            h.close(ui);
        });
    }
    handle.set_on_result(|_, _| OPEN.with(|o| o.set(false)));
    ui.show_dialog(app().shell().win, &handle);
}
