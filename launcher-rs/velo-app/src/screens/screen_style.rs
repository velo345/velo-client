//! `ui/ScreenStyleChoice`: Velo's menus or Minecraft's in the game (`config/velo-screens.json`), asked once.

use crate::{res, widgets};
use serde_json::{Map, Value};
use std::cell::Cell;
use std::rc::Rc;
use velo_ui::prelude::*;

const KEYS: [&str; 9] = ["advancements", "controls", "statistics", "resourcePacks", "title", "pause", "servers", "worlds", "dialogs"];

fn file() -> std::path::PathBuf {
    crate::app::app().env.config().join("velo-screens.json")
}

fn read() -> Map<String, Value> {
    // anything unreadable: asked again
    std::fs::read_to_string(file())
        .ok()
        .and_then(|t| serde_json::from_str::<Value>(&t).ok())
        .and_then(|v| v.as_object().cloned())
        .unwrap_or_default()
}

/// Gson's pretty printing (two spaces, HTML-safe escapes do not matter for these keys and booleans).
fn write(o: &Map<String, Value>, atomic: bool) -> std::io::Result<()> {
    let file = file();
    if let Some(dir) = file.parent() {
        std::fs::create_dir_all(dir)?;
    }
    let text = serde_json::to_string_pretty(o).map_err(std::io::Error::other)?;
    if atomic {
        let tmp = file.with_file_name("velo-screens.json.tmp");
        std::fs::write(&tmp, text)?;
        std::fs::rename(tmp, file)
    } else {
        std::fs::write(file, text)
    }
}

/// True once the player picked (or the question was answered for them).
pub fn chosen() -> bool {
    read().get("chosen").and_then(Value::as_bool) == Some(true)
}

/// Every screen Velo (true) or vanilla (false); marks the question answered.
pub fn save(velo: bool) {
    let mut o = read();
    for key in KEYS {
        o.insert(key.into(), velo.into());
    }
    o.insert("chosen".into(), true.into());
    if let Err(e) = write(&o, true) {
        velo_system::log::info(format!("Couldn't save the menu style: {e}"));
    }
}

fn mark_chosen() {
    let mut o = read();
    o.insert("chosen".into(), true.into());
    // asked again next start if it fails
    let _ = write(&o, false);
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

fn picture(velo: bool) -> Option<Image> {
    let bytes: &[u8] = if velo {
        include_bytes!("../../../../launcher/src/main/resources/net/veloclient/launcher/images/screens-velo.jpg")
    } else {
        include_bytes!("../../../../launcher/src/main/resources/net/veloclient/launcher/images/screens-vanilla.jpg")
    };
    Image::from_bytes(bytes).map(|i| res::scaled(&i, 280.0, 151.0))
}

fn card(ui: &mut Ui, velo: bool, title: &str, text: &str, selected: bool) -> NodeId {
    let view = ui.image_view(picture(velo));
    ui.set_fit_width(view, 280.0);
    ui.set_fit_height(view, 151.0);
    widgets::round_clip(ui, view, 280.0, 151.0, 16.0);
    let name = widgets::label(ui, title, &["t-strong"]);
    let sub = widgets::label(ui, text, &["t-muted"]);
    ui.set_wrap_text(sub, true);
    let boxed = ui.vbox(8.0, &[view, name, sub]);
    ui.set_padding(boxed, 10.0);
    ui.set_max_width(boxed, 300.0);
    ui.set_style(boxed, "-fx-cursor: hand;");
    mark(ui, boxed, selected);
    boxed
}

/// The two picture cards; `on_pick` gets the choice (already saved).
pub fn cards(ui: &mut Ui, on_pick: Rc<dyn Fn(&mut Ui, bool)>) -> NodeId {
    let current = read().get("servers").and_then(Value::as_bool).unwrap_or(true);
    let velo = card(ui, true, "Velo menus", "Glass cards, partner servers, favourites", current);
    let vanilla = card(ui, false, "Minecraft menus", "The screens you know from vanilla", !current);
    let row = ui.hbox(14.0, &[velo, vanilla]);
    for (node, choice) in [(velo, true), (vanilla, false)] {
        let on_pick = on_pick.clone();
        ui.on_mouse_clicked(node, move |ui, _| {
            save(choice);
            on_pick(ui, choice);
            let v = read().get("servers").and_then(Value::as_bool).unwrap_or(choice);
            mark(ui, velo, v);
            mark(ui, vanilla, !v);
        });
    }
    row
}

/// Once, for players who had Velo before the question existed. Closing it keeps Velo's menus.
pub fn ask_once(ui: &mut Ui) {
    ask_once_then(ui, |_| {});
}

/// [`ask_once`], then `then` once the dialog is closed (or right away when there is nothing to ask) - for the next
/// one-time question, so two dialogs never stack.
pub fn ask_once_then(ui: &mut Ui, then: impl FnOnce(&mut Ui) + 'static) {
    if chosen() {
        then(ui);
        return;
    }
    let heading = widgets::label(ui, "New: Velo menus everywhere", &["error-dialog-title"]);
    let sub = widgets::label(
        ui,
        "The server list, world selection and every screen around them now come in Velo's look. Prefer Minecraft's own? Pick it here - you can switch any time in the game (R-Shift > Settings > Velo screens).",
        &["t-muted"],
    );
    ui.set_wrap_text(sub, true);
    ui.set_max_width(sub, 600.0);
    let done = widgets::button(ui, "Done", &["primary-button"]);
    let actions = ui.hbox(0.0, &[done]);
    ui.set_alignment(actions, Pos::CenterRight);
    let cards = cards(ui, Rc::new(|_, _| {}));
    let root = ui.vbox(14.0, &[heading, sub, cards, actions]);
    let dialog = Dialog { title: "Your Minecraft menus".into(), content: Some(root), buttons: vec![ButtonType::close()], ..Default::default() };
    let handle = ui.build_dialog(dialog);
    let h = handle.clone();
    ui.on_action(done, move |ui, _| h.close(ui));
    let closed = Cell::new(false);
    handle.set_on_result(move |ui, _| {
        // closed without picking: everything stays as it was
        if !closed.replace(true) && !chosen() {
            mark_chosen();
        }
        then(ui);
    });
    ui.show_dialog(crate::app::app().shell().win, &handle);
}
