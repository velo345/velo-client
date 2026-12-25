//! The look of Velo's in-game menus (R-Shift, Edit HUD, module settings, every Velo window): Glass or Classic, written to
//! `config/menu-theme.json` (`{"theme": "glass" | "classic", "chosen": true}`) which the game reads live
//! (`gui/glass/MenuTheme`). Chosen in the first-start setup; no file = Classic.

use crate::{res, widgets};
use serde_json::{Map, Value};
use std::cell::Cell;
use std::rc::Rc;
use velo_ui::prelude::*;

const CARD_W: f64 = 280.0;
const STAGE_H: f64 = 156.0;

fn file() -> std::path::PathBuf {
    crate::app::app().env.config().join("menu-theme.json")
}

fn read() -> Map<String, Value> {
    // anything unreadable: asked again
    std::fs::read_to_string(file())
        .ok()
        .and_then(|t| serde_json::from_str::<Value>(&t).ok())
        .and_then(|v| v.as_object().cloned())
        .unwrap_or_default()
}

fn write(o: &Map<String, Value>) -> std::io::Result<()> {
    let file = file();
    if let Some(dir) = file.parent() {
        std::fs::create_dir_all(dir)?;
    }
    let text = serde_json::to_string(o).map_err(std::io::Error::other)?;
    let tmp = file.with_file_name("menu-theme.json.tmp");
    std::fs::write(&tmp, text)?;
    std::fs::rename(tmp, file)
}

/// True once the player picked (or closed the question).
pub fn chosen() -> bool {
    read().get("chosen").and_then(Value::as_bool) == Some(true)
}

/// The saved look: true = Classic (also when nothing is saved), false only once Glass was picked.
pub fn classic() -> bool {
    !read().get("theme").and_then(Value::as_str).is_some_and(|t| t.trim().eq_ignore_ascii_case("glass"))
}

/// Saves the look and marks the question answered.
pub fn save(classic: bool) {
    let mut o = read();
    o.insert("theme".into(), (if classic { "classic" } else { "glass" }).into());
    o.insert("chosen".into(), true.into());
    if let Err(e) = write(&o) {
        velo_system::log::info(format!("Couldn't save the menu look: {e}"));
    }
}

fn picture(classic: bool) -> Option<Image> {
    let bytes: &[u8] = if classic {
        include_bytes!("../../../../launcher/src/main/resources/net/veloclient/launcher/images/menu-classic.png")
    } else {
        include_bytes!("../../../../launcher/src/main/resources/net/veloclient/launcher/images/menu-glass.png")
    };
    Image::from_bytes(bytes).map(|i| res::scaled(&i, CARD_W - 28.0, STAGE_H - 24.0))
}

fn mark(ui: &mut Ui, card: NodeId, selected: bool) {
    ui.set_style(
        card,
        &format!(
            "-fx-cursor: hand; -fx-background-radius: 14; -fx-border-radius: 14; -fx-border-width: 2; -fx-background-color: rgba(255,255,255,{}); -fx-border-color: {};",
            if selected { "0.07" } else { "0.03" },
            if selected { "-velo-accent" } else { "rgba(255,255,255,0.08)" }
        ),
    );
}

/// One choice: the menu alone (a real in-game render, cut out) floating on a quiet stage, its name and one line.
fn card(ui: &mut Ui, classic: bool, title: &str, text: &str, selected: bool) -> NodeId {
    let view = ui.image_view(picture(classic));
    ui.set_fit_width(view, CARD_W - 28.0);
    ui.set_fit_height(view, STAGE_H - 24.0);
    ui.set_preserve_ratio(view, true);
    ui.set_smooth(view, true);
    let stage = ui.stack(&[view]);
    ui.set_alignment(stage, Pos::Center);
    ui.set_min_size(stage, CARD_W, STAGE_H);
    ui.set_pref_size(stage, CARD_W, STAGE_H);
    ui.set_max_size(stage, CARD_W, STAGE_H);
    // a soft spotlight behind the menu, so the glass reads as glass and the solid one as solid
    ui.set_style(
        stage,
        "-fx-background-radius: 12; -fx-background-color: radial-gradient(center 50% 45%, radius 70%, rgba(255,255,255,0.10) 0%, transparent 100%), linear-gradient(to bottom, rgba(0,0,0,0.22), rgba(0,0,0,0.34));",
    );
    let name = widgets::label(ui, title, &["t-strong"]);
    let sub = widgets::label(ui, text, &["t-muted"]);
    ui.set_wrap_text(sub, true);
    let boxed = ui.vbox(8.0, &[stage, name, sub]);
    ui.set_padding(boxed, 10.0);
    ui.set_max_width(boxed, CARD_W + 20.0);
    mark(ui, boxed, selected);
    boxed
}

/// The two picture cards; `on_pick` gets the choice (already saved, true = Classic).
pub fn cards(ui: &mut Ui, on_pick: Rc<dyn Fn(&mut Ui, bool)>) -> NodeId {
    let current = classic();
    let glass = card(ui, false, "Glass", "Frosted glass over your game, white accents", !current);
    let solid = card(ui, true, "Classic", "Solid dark panels and red accents, like before", current);
    let row = ui.hbox(14.0, &[solid, glass]);
    for (node, choice) in [(glass, false), (solid, true)] {
        let on_pick = on_pick.clone();
        ui.on_mouse_clicked(node, move |ui, _| {
            save(choice);
            on_pick(ui, choice);
            let now = classic();
            mark(ui, glass, !now);
            mark(ui, solid, now);
        });
    }
    row
}

/// Once, for players who had Velo before the choice existed. Closing it keeps Classic (marked as answered).
pub fn ask_once(ui: &mut Ui) {
    if chosen() {
        return;
    }
    let heading = widgets::label(ui, "Pick your menu look", &["error-dialog-title"]);
    let sub = widgets::label(
        ui,
        "Velo's in-game menus (R-Shift, Edit HUD, module settings) now come in two looks. Same menus, same buttons - only the style changes. You can switch any time in the game: R-Shift > Settings > Menu look.",
        &["t-muted"],
    );
    ui.set_wrap_text(sub, true);
    ui.set_max_width(sub, 600.0);
    let done = widgets::button(ui, "Done", &["primary-button"]);
    let actions = ui.hbox(0.0, &[done]);
    ui.set_alignment(actions, Pos::CenterRight);
    let cards = cards(ui, Rc::new(|_, _| {}));
    let root = ui.vbox(14.0, &[heading, sub, cards, actions]);
    let dialog = Dialog { title: "Your menu look".into(), content: Some(root), buttons: vec![ButtonType::close()], ..Default::default() };
    let handle = ui.build_dialog(dialog);
    let h = handle.clone();
    ui.on_action(done, move |ui, _| h.close(ui));
    let closed = Cell::new(false);
    handle.set_on_result(move |_, _| {
        // closed without picking: Glass stays, and the question is answered
        if !closed.replace(true) && !chosen() {
            save(classic());
        }
    });
    ui.show_dialog(crate::app::app().shell().win, &handle);
}
