//! The "Getting started" card in Home's corner: replaces the launcher tour after the short first-start setup. Shown on
//! the very first launch only (marker `config/getting-started-shown`), a few one-click shortcuts, closable.

use crate::widgets;
use std::rc::Rc;
use velo_ui::prelude::*;

fn marker() -> std::path::PathBuf {
    crate::app::app().env.config().join("getting-started-shown")
}

pub fn show(ui: &mut Ui) {
    let app = crate::app::app();
    if app.tour || marker().exists() {
        return;
    }
    // once: a failed write shows it again next start - harmless
    let _ = std::fs::write(marker(), "");
    let layers = app.shell().layers;
    let title = widgets::label(ui, "Getting started", &["t-strong"]);
    let x_glyph = icons::icon(ui, "close", 13.0, Rgba::web("#A9A9B3"));
    let close = ui.button("");
    ui.set_graphic(close, Some(x_glyph));
    ui.add_class(close, "icon-button-flat");
    let grow = widgets::hspacer(ui);
    let head = ui.hbox(8.0, &[title, grow, close]);
    ui.set_alignment(head, Pos::CenterLeft);
    let list = ui.vbox(2.0, &[]);
    let items: [(&str, &str, &str); 4] = [
        ("wings", "Pick your cosmetics", "locker"),
        ("sliders", "Choose version and RAM", "library"),
        ("user-plus", "Add your friends", "friends"),
        ("gift", "Got a friend's code?", "referrals"),
    ];
    for (icon, text, page) in items {
        let glyph = icons::icon(ui, icon, 15.0, Rgba::WHITE);
        let label = widgets::label(ui, text, &["t-body"]);
        let fill = widgets::hspacer(ui);
        let chevron = icons::icon(ui, "chevron-right", 13.0, Rgba::web("#6E6E78"));
        let row = ui.hbox(10.0, &[glyph, label, fill, chevron]);
        ui.set_alignment(row, Pos::CenterLeft);
        ui.set_padding(row, (8.0, 8.0, 8.0, 8.0));
        ui.set_style(row, "-fx-background-radius: 9; -fx-background-color: rgba(255,255,255,0.035);");
        ui.set_cursor(row, Cursor::Hand);
        let page = page.to_string();
        ui.on_mouse_clicked(row, move |ui, _| crate::app::app().navigate(ui, &page));
        ui.add(list, row);
    }
    let tour = ui.button("Show me around (1 min)");
    ui.add_class(tour, "v-btn");
    ui.set_max_width(tour, f64::MAX);
    ui.on_action(tour, |ui, _| crate::screens::launcher_tour::start(&crate::app::app(), ui, 0));
    let card = ui.vbox(6.0, &[head, list, tour]);
    ui.add_class(card, "card");
    ui.set_padding(card, (12.0, 12.0, 10.0, 14.0));
    ui.set_max_size(card, 290.0, USE_PREF_SIZE);
    ui.set_pref_width(card, 290.0);
    ui.set_style(card, "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.5), 24, 0.2, 0, 8);");
    // the card is a corner note, not a dialog: it must not count as "something on top" (sale pop-up etc. check that)
    ui.add_class(card, "warm-up-holder");
    ui.set_child_alignment(card, Pos::BottomRight);
    ui.set_margin(card, (0.0, 24.0, 110.0, 0.0));
    ui.add(layers, card);
    ui.set_opacity(card, 0.0);
    let fade = ui.fade(260.0, card, None, Some(1.0));
    ui.play(fade);
    let gone = Rc::new(std::cell::Cell::new(false));
    ui.on_action(close, move |ui, _| {
        if gone.replace(true) {
            return;
        }
        ui.remove(layers, card);
        ui.dispose(card);
    });
}
