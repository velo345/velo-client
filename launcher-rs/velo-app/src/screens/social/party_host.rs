//! The dialogs of `party/PartyController` (the decisions are velo-net's `PartyController`): pops up invites, asks
//! before switching your mods to the leader's, puts yours back when the party or the sharing ends, and follows the
//! leader's "launch together".

use crate::app::{app, App};
use crate::{data, widgets};
use serde_json::Value;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_core::instance::Instance;
use velo_net::party::PartyAction;
use velo_net::social::PartyEvent;
use velo_ui::prelude::*;

type Controller = Rc<RefCell<velo_net::party::PartyController>>;

thread_local! {
    static CONTROLLER: RefCell<Option<Controller>> = const { RefCell::new(None) };
}

pub fn install(app_: &Rc<App>, ui: &mut Ui) {
    let controller: Controller = Rc::new(RefCell::new(app_.net.party_controller()));
    CONTROLLER.with(|c| *c.borrow_mut() = Some(controller));
    let handle = std::sync::Mutex::new(ui.handle());
    app_.net.social.add_party_listener(move |event: &PartyEvent| {
        let event = event.clone();
        handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
            if let Some(controller) = CONTROLLER.with(|c| c.borrow().clone()) {
                let profile = app().current_profile();
                let actions = controller.borrow_mut().on_party_event(&event, profile.as_ref());
                run(ui, actions);
            }
        });
    });
    let handle = std::sync::Mutex::new(ui.handle());
    app_.net.social.add_listener(move |event| {
        if event.kind != "state" {
            return;
        }
        handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
            if let Some(controller) = CONTROLLER.with(|c| c.borrow().clone()) {
                let profile = app().current_profile();
                let actions = controller.borrow_mut().on_social_state(profile.as_ref());
                run(ui, actions);
            }
        });
    });
}

fn run(ui: &mut Ui, actions: Vec<PartyAction>) {
    for action in actions {
        match action {
            PartyAction::ShowInvite(invite) => show_invite(ui, &invite),
            PartyAction::AskToSync { profile, sync, leader_name } => ask_to_sync(ui, profile, sync, leader_name),
            PartyAction::Restore { instance, reason } => {
                if let Some(controller) = CONTROLLER.with(|c| c.borrow().clone()) {
                    let handle = std::sync::Mutex::new(ui.handle());
                    controller.borrow().restore(instance, reason, move || {
                        handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(|ui| app().refresh_launch_bar(ui));
                    });
                }
            }
            PartyAction::FollowLaunch { profile, leader_name, server } => follow_launch(ui, profile, &leader_name, server),
            PartyAction::Changed => app().refresh_launch_bar(ui),
        }
    }
}

fn str_of(v: &Value, key: &str) -> String {
    v.get(key).and_then(Value::as_str).unwrap_or("").to_string()
}

fn show_invite(ui: &mut Ui, invite: &Value) {
    let from = str_of(invite, "fromName");
    let title = ui.label(&format!("{from} invited you to a party"));
    ui.set_style(title, "-fx-font-size: 16px; -fx-font-weight: bold;");
    let members = invite.get("members").and_then(Value::as_i64).unwrap_or(0);
    let sub = ui.label(&format!(
        "{}'s party \u{b7} {members} in it\nChat together, play with the leader's mods and launch at the same time.",
        str_of(invite, "leaderName")
    ));
    ui.set_wrap_text(sub, true);
    ui.set_style(sub, "-fx-opacity: 0.75;");
    let head = widgets::head(ui, &str_of(invite, "from"), &from, 56.0);
    let words = ui.vbox(6.0, &[title, sub]);
    let content = ui.hbox(16.0, &[head, words]);
    ui.set_alignment(content, Pos::CenterLeft);
    ui.set_pref_width(content, 440.0);
    let join = ButtonType::new("Join party", 'O');
    let later = ButtonType::new("Decline", 'C');
    let dialog = Dialog { title: "Party invite".into(), content: Some(content), buttons: vec![join.clone(), later], ..Default::default() };
    let party = str_of(invite, "party");
    let handle = ui.build_dialog(dialog);
    handle.set_on_result(move |_, choice| {
        let Some(choice) = choice else { return };
        let (social, yes) = (app().net.social.clone(), choice == join);
        std::thread::spawn(move || {
            social.party_respond(&party, yes);
        });
    });
    ui.show_dialog(app().shell().win, &handle);
}

fn ask_to_sync(ui: &mut Ui, profile: Instance, sync: Value, leader_name: String) {
    let mods = sync.get("mods").and_then(Value::as_array).map_or(0, Vec::len);
    let version = sync.get("mcVersion").and_then(Value::as_str).unwrap_or(data::version_of(&profile)).to_string();
    let text = ui.label(&format!(
        "Switch \"{}\" to {leader_name}'s {mods} mods (Minecraft {version}) for this party?\n\nYour own mods are kept safe and come back automatically when the party ends or the leader stops sharing.",
        data::name_of(&profile)
    ));
    ui.set_wrap_text(text, true);
    ui.set_max_width(text, 440.0);
    let progress = ui.progress_bar(-1.0);
    ui.set_max_width(progress, MAX);
    ui.set_visible(progress, false);
    let status = ui.label("");
    ui.set_wrap_text(status, true);
    let content = ui.vbox(10.0, &[text, progress, status]);
    let yes = ButtonType::new("Switch my mods", 'O');
    let no = ButtonType::new("Keep mine", 'C');
    let dialog = Dialog {
        title: "Use the leader's mods?".into(),
        header_text: Some(format!("{leader_name} wants everyone on their mods")),
        content: Some(content),
        buttons: vec![yes.clone(), no.clone()],
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    let (yes_button, no_button) = (handle.button(&yes), handle.button(&no));
    handle.set_button_filter(move |ui, kind| {
        if *kind != yes {
            return true;
        }
        for b in [yes_button, no_button].into_iter().flatten() {
            ui.set_disable(b, true);
        }
        ui.set_visible(progress, true);
        let engine = app().net.mod_sync.clone();
        let mut sink = ui.handle();
        let (profile, sync, leader) = (profile.clone(), sync.clone(), leader_name.clone());
        let leader_after = leader_name.clone();
        widgets::background(
            ui,
            move || {
                engine
                    .apply(&profile, &sync, &leader, move |s| sink.run_later(move |ui| ui.set_text(status, &s)))
                    .map_err(|e| e.to_string())
            },
            move |ui, applied| {
                ui.set_visible(progress, false);
                match applied {
                    Err(error) => {
                        velo_system::log::info(format!("Party sync failed: {error}"));
                        ui.set_text(status, &format!("Couldn't switch: {error}"));
                        if let Some(b) = no_button {
                            ui.set_disable(b, false);
                        }
                    }
                    Ok(applied) => {
                        let words = if applied.missing.is_empty() {
                            format!("Done - {} mods installed.", applied.installed)
                        } else {
                            format!(
                                "Installed {} mods. Not on Modrinth (ask {leader_after} for these): {}",
                                applied.installed,
                                applied.missing.join(", ")
                            )
                        };
                        ui.set_text(status, &words);
                        if let Some(b) = no_button {
                            ui.set_disable(b, false);
                            ui.set_text(b, "Close");
                        }
                        app().refresh_launch_bar(ui);
                    }
                }
            },
        );
        false
    });
    ui.show_dialog(app().shell().win, &handle);
}

fn follow_launch(ui: &mut Ui, profile: Instance, leader: &str, server: Option<String>) {
    let header = format!("{leader} is launching{}", server.as_ref().map(|s| format!(" - joining {s}")).unwrap_or_default());
    let countdown = ui.label("");
    let go = ButtonType::new("Launch now", 'O');
    let skip = ButtonType::new("Not this time", 'C');
    let dialog = Dialog {
        title: "Launch together".into(),
        header_text: Some(header),
        content: Some(countdown),
        buttons: vec![go.clone(), skip],
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    let name = data::name_of(&profile).to_string();
    let seconds = Rc::new(Cell::new(8));
    ui.set_text(countdown, &format!("Launching \"{name}\" in 8s..."));
    let (left, dialog_handle, go_type) = (seconds.clone(), handle.clone(), go.clone());
    let timer = ui.timeline(vec![KeyFrame::new(1000.0, vec![]).with_action(move |ui| {
        left.set(left.get() - 1);
        ui.set_text(countdown, &format!("Launching \"{name}\" in {}s...", left.get()));
        if left.get() <= 0 {
            dialog_handle.close_with(ui, Some(go_type.clone()));
        }
    })]);
    ui.set_cycle_count(timer, 8);
    ui.play(timer);
    handle.set_on_result(move |ui, choice| {
        ui.stop_animation(timer);
        if choice.as_ref() == Some(&go) {
            let app = app();
            let id = data::id_of(&profile).to_string();
            let fresh = data::instance(&app.env, &id).unwrap_or_else(|| profile.clone());
            app.navigate(ui, "home");
            crate::launch::with_bar(&app, ui, fresh, server.clone());
        }
    });
    ui.show_dialog(app().shell().win, &handle);
}
