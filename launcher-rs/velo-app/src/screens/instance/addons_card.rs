//! `ui/PlusAddonsCard`: the "Addons" card at the top of a profile's Mods tab, only for the players the owner gave the
//! Addons to; for everyone else it never appears, not even as a teaser.

use super::install::Refresh;
use crate::{data, widgets};
use std::cell::RefCell;
use std::rc::Rc;
use velo_core::instance::Instance;
use velo_core::version::GameVersion;
use velo_system::plus_addons::{self, State};
use velo_ui::prelude::*;

struct Card {
    instance: Instance,
    mods: std::path::PathBuf,
    detail: NodeId,
    primary: NodeId,
    toggle: NodeId,
    remove: NodeId,
    problem: RefCell<Option<String>>,
    on_change: Refresh,
}

fn update(ui: &mut Ui, card: &Rc<Card>) {
    if !ui.exists(card.detail) {
        return;
    }
    let state = plus_addons::state(&card.mods);
    let installed = state != State::NotInstalled;
    let mut text = match state {
        State::NotInstalled => "Not in this profile - Addons are opt-in: add them with one click (then kept up to date automatically).",
        State::Enabled => "In this profile and switched on.",
        State::Disabled => "In this profile, switched off.",
        State::Mismatch => "Waiting for Addons that fit this profile's Velo Client - they switch on by themselves once they're out.",
    }
    .to_string();
    if let Some(p) = card.problem.borrow().as_ref() {
        text = format!("{text}\n{p}");
    }
    ui.set_text(card.detail, &text);
    if state == State::Mismatch {
        let mods = card.mods.clone();
        let c = card.clone();
        widgets::background(ui, move || plus_addons::mismatch(&mods), move |ui, found| {
            if let Some((wants, has)) = found {
                if ui.exists(c.detail) && plus_addons::state(&c.mods) == State::Mismatch {
                    ui.set_text(
                        c.detail,
                        &format!("Waiting: the newest Addons are built for Velo Client {wants}, this profile has {has}. They switch on by themselves once matching Addons are out."),
                    );
                }
            }
        });
    }
    ui.set_text(card.primary, "Add to this profile");
    ui.set_shown(card.primary, !installed);
    ui.set_text(card.toggle, match state {
        State::Enabled => "Switch off",
        State::Mismatch => "Check again",
        _ => "Switch on",
    });
    ui.set_shown(card.toggle, installed);
    ui.set_shown(card.remove, installed);
}

/// Adds (or refreshes) the Addons in the background; the button says what is going on.
fn install(ui: &mut Ui, card: &Rc<Card>, button: NodeId, working: &str) {
    ui.set_disable(button, true);
    ui.set_text(button, working);
    let app = crate::app::app();
    let (env, server, mods) = (app.env.clone(), app.net.server(), card.mods.clone());
    let mc = data::version_of(&card.instance).to_string();
    let card = card.clone();
    widgets::background(
        ui,
        move || match GameVersion::by_id(&mc) {
            Ok(version) => plus_addons::install_now(&env, server.as_ref(), &mods, &version),
            Err(e) => Some(format!("Couldn't add the Addons: {e}")),
        },
        move |ui, problem| {
            *card.problem.borrow_mut() = problem;
            if ui.exists(button) {
                ui.set_disable(button, false);
                update(ui, &card);
                (card.on_change)(ui);
            }
        },
    );
}

pub fn build(ui: &mut Ui, instance: &Instance, on_change: Refresh) -> NodeId {
    let badge = ui.label("+");
    ui.set_min_size(badge, 48.0, 48.0);
    ui.set_max_size(badge, 48.0, 48.0);
    ui.set_alignment(badge, Pos::Center);
    ui.set_style(
        badge,
        "-fx-background-color: linear-gradient(to bottom right, #ff4d4d, #c2182b); -fx-background-radius: 12; -fx-text-fill: white; -fx-font-size: 28px; -fx-font-weight: 900;",
    );
    let title = ui.label("Addons");
    ui.set_style(title, "-fx-font-weight: 800; -fx-font-size: 14px; -fx-text-fill: white;");
    let title_row = ui.hbox(8.0, &[title]);
    ui.set_alignment(title_row, Pos::CenterLeft);
    let detail = widgets::label(ui, "", &["settings-row-hint"]);
    ui.set_wrap_text(detail, true);
    let text = ui.vbox(2.0, &[title_row, detail]);
    ui.set_hgrow(text, Priority::Always);
    let primary = widgets::button(ui, "", &["primary-button"]);
    ui.set_shown(primary, false);
    let toggle = widgets::button(ui, "", &["ghost-button"]);
    ui.set_shown(toggle, false);
    let remove = widgets::button(ui, "Remove", &["ghost-button"]);
    ui.set_shown(remove, false);
    let actions = ui.hbox(8.0, &[primary, toggle, remove]);
    ui.set_alignment(actions, Pos::CenterRight);
    let top = ui.hbox(12.0, &[badge, text, actions]);
    ui.set_alignment(top, Pos::CenterLeft);
    let card_node = ui.vbox(8.0, &[top]);
    ui.add_class(card_node, "mod-row");
    ui.set_padding(card_node, (10.0, 12.0, 10.0, 12.0));
    ui.set_style(card_node, "-fx-border-color: rgba(255,77,77,0.45); -fx-border-radius: 12; -fx-background-radius: 12;");
    let holder = ui.stack(&[]);
    ui.set_shown(holder, false);

    let card = Rc::new(Card {
        instance: instance.clone(),
        mods: crate::app::app().env.mods_dir(data::id_of(instance)),
        detail,
        primary,
        toggle,
        remove,
        problem: RefCell::new(None),
        on_change,
    });
    {
        let c = card.clone();
        ui.on_action(primary, move |ui, _| install(ui, &c, primary, "Adding..."));
    }
    {
        let c = card.clone();
        ui.on_action(toggle, move |ui, _| {
            if plus_addons::state(&c.mods) == State::Enabled {
                plus_addons::set_enabled(&c.mods, false);
                update(ui, &c);
                (c.on_change)(ui);
                return;
            }
            // switching on also asks the server for the newest build: a parked jar may have a fitting update by now
            install(ui, &c, toggle, "Switching on...");
        });
    }
    {
        let c = card.clone();
        ui.on_action(remove, move |ui, _| {
            plus_addons::remove(&c.mods);
            update(ui, &c);
            (c.on_change)(ui);
        });
    }
    let app = crate::app::app();
    let (store, tour) = (app.net.store.clone(), app.tour);
    widgets::background(
        ui,
        move || !tour && store.plus_status().is_ok_and(|s| s.get("addons").and_then(|v| v.as_bool()) == Some(true)),
        move |ui, member| {
            if member && ui.exists(holder) {
                ui.rebuild(holder, &[card_node]);
                ui.set_shown(holder, true);
                update(ui, &card);
            } else if ui.exists(holder) {
                ui.dispose(card_node);
            }
        },
    );
    holder
}
