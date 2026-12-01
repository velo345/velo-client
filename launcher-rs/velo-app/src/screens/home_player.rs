//! `LauncherApp`'s Home emote handling: B opens the emote wheel (`ui/glass/EmoteWheel`), letting go plays the emote on
//! your Home player (whatever idle viewer stands on Home) and tells your party. The player itself lives in `home`.

use super::emote_wheel;
use crate::app::{app, App};
use std::rc::Rc;
use velo_ui::prelude::*;
use velo_ui::skin3d::IdleControl;

/// Home's 3D player: the idle viewer inside the Home page, if it is built.
pub fn node(ui: &Ui) -> Option<NodeId> {
    ui.lookup_all_where(app().content(), |ui, n| IdleControl::of(ui, n).is_some()).into_iter().next()
}

/// `playHomeEmote`: plays emote `id` on your Home player and tells your party (they see it on their Home).
pub fn play_emote(ui: &mut Ui, id: &str) {
    if let Some(node) = node(ui) {
        emote_wheel::play(ui, node, id);
    }
    let social = app().net.social.clone();
    if social.party().is_some() {
        let id = id.to_string();
        let _ = std::thread::Builder::new().name("velo-party-emote".into()).spawn(move || {
            social.party_emote(&id);
        });
    }
}

/// A backflip (the Konami code).
pub fn backflip(ui: &mut Ui) {
    if let Some(node) = node(ui).filter(|n| ui.window_of(*n).is_some()) {
        emote_wheel::play(ui, node, "backflip");
    }
}

/// B opens the wheel; letting go plays the emote pointed at.
pub fn install(app_: &Rc<App>, ui: &mut Ui) {
    let shell = app_.shell();
    let (layers, win) = (shell.layers, shell.win);
    let root = ui.window_root(win);
    // B on Home: the emote wheel, like in game - you emote on Home, and your party sees it on theirs
    ui.add_event_filter(root, EventType::KeyPressed, move |ui, e| {
        let a = app();
        let typing = ui.focus_owner(win).is_some_and(|n| matches!(ui.type_name(n), "TextField" | "TextArea" | "PasswordField") && !ui.get_text(n).is_empty());
        if e.key != KeyCode::B
            || e.mods.ctrl
            || e.mods.meta
            || e.mods.shift
            || e.mods.alt
            || a.active_page() != "home"
            || a.session().is_none() && velo_system::flags::get("velo.tourSkin").is_none()
            || typing
        {
            return;
        }
        if emote_wheel::is_open() {
            return e.consume(); // held down: key repeat keeps it open
        }
        if ui.children(layers).len() > 2 {
            return; // a dialog is open
        }
        e.consume();
        emote_wheel::toggle(ui, layers, Rc::new(|ui, id| play_emote(ui, id)));
    });
    // letting go of B plays the emote you're pointing at (hold to pick, like in game)
    ui.add_event_filter(root, EventType::KeyReleased, move |ui, e| {
        if e.key == KeyCode::B && emote_wheel::is_open() {
            e.consume();
            emote_wheel::release(ui, layers);
        }
    });
}
