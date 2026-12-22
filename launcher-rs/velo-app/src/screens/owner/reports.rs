//! `ui/OwnerReports` (Owner panel > Reports): chat reports from players, with the attached messages; dismiss or ban the
//! reported player from services.

use super::{array, int_of, str_or};
use crate::app::app;
use crate::screens::{kit, skeleton_more};
use crate::widgets;
use serde_json::Value;
use velo_ui::prelude::*;

pub fn build(ui: &mut Ui) -> NodeId {
    let list = ui.vbox(10.0, &[]);
    let rows = crate::skeleton::list(ui, 5);
    ui.add(list, rows);
    let _ = skeleton_more::detail;
    load(ui, list);
    list
}

fn hint(ui: &mut Ui, text: &str) -> NodeId {
    let l = widgets::label(ui, text, &["settings-row-hint"]);
    ui.set_wrap_text(l, true);
    l
}

fn load(ui: &mut Ui, list: NodeId) {
    let store = app().net.store.clone();
    widgets::background(
        ui,
        move || if super::demo::on() { Ok(super::demo::reports()) } else { store.staff_reports("open").map_err(|e| e.message) },
        move |ui, result| {
            if !ui.exists(list) {
                return;
            }
            let reports = match result {
                Ok(answer) => array(&answer, "reports"),
                Err(error) => {
                    let h = hint(ui, &error);
                    return ui.rebuild(list, &[h]);
                }
            };
            if reports.is_empty() {
                let h = hint(ui, "No open reports. Chat reports from players land here (and in Discord, if the reports webhook is set).");
                return ui.rebuild(list, &[h]);
            }
            let cards: Vec<NodeId> = reports.iter().map(|r| card(ui, r, list)).collect();
            ui.rebuild(list, &cards);
            kit::stagger(ui, list, 12);
        },
    );
}

fn card(ui: &mut Ui, r: &Value, list: NodeId) -> NodeId {
    let id = str_or(r, "id", "");
    let tag = ui.label(&str_or(r, "category", "").to_uppercase());
    ui.set_style(tag, "-fx-background-color: #d93a3a; -fx-background-radius: 8; -fx-padding: 2 8 2 8; -fx-text-fill: white; -fx-font-size: 10px; -fx-font-weight: 800;");
    let target = str_or(r, "targetName", "");
    let who = ui.label(&format!("{}  reported  {target}", str_or(r, "reporterName", "")));
    ui.set_style(who, "-fx-font-weight: 700; -fx-text-fill: white;");
    let at = {
        use chrono::TimeZone;
        chrono::Local.timestamp_millis_opt(int_of(r, "at")).single().map_or_else(String::new, |t| t.format("%b %-d, %H:%M").to_string())
    };
    let context = if str_or(r, "context", "") == "party" { "Party chat" } else { "Direct messages" };
    let meta = hint(ui, &format!("{context}  \u{b7}  {at}"));
    let top = ui.hbox(10.0, &[tag, who]);
    ui.set_alignment(top, Pos::CenterLeft);
    let card = ui.vbox(6.0, &[top, meta]);
    let reason = str_or(r, "reason", "");
    if !reason.trim().is_empty() {
        let note = ui.label(&format!("\u{201c}{reason}\u{201d}"));
        ui.set_wrap_text(note, true);
        ui.set_style(note, "-fx-text-fill: white;");
        ui.add(card, note);
    }
    let messages = array(r, "messages");
    if messages.is_empty() {
        let h = hint(ui, "No messages attached.");
        ui.add(card, h);
    } else {
        let chat = ui.vbox(2.0, &[]);
        ui.set_padding(chat, 8.0);
        ui.set_style(chat, "-fx-background-color: rgba(0,0,0,0.25); -fx-background-radius: 8;");
        for m in &messages {
            let from = str_or(m, "fromName", "");
            let line = ui.label(&format!("{from}: {}", str_or(m, "text", "")));
            ui.set_wrap_text(line, true);
            ui.set_style(line, &format!("-fx-text-fill: {}; -fx-font-size: 12px;", if from == target { "#ffb4b4" } else { "#c8c8d0" }));
            ui.add(chat, line);
        }
        ui.add(card, chat);
    }
    let result = hint(ui, "");
    let dismiss = widgets::button(ui, "Dismiss", &["ghost-button"]);
    let ban7 = widgets::button(ui, "Ban 7 days", &["danger-ghost-button"]);
    let ban_forever = widgets::button(ui, "Ban for good", &["danger-ghost-button"]);
    for (button, ban, days) in [(dismiss, false, 0), (ban7, true, 7), (ban_forever, true, 0)] {
        let id = id.clone();
        ui.on_action(button, move |ui, _| resolve(ui, &id, ban, days, list, result));
    }
    let grow = ui.region();
    ui.set_hgrow(grow, Priority::Always);
    let actions = ui.hbox(8.0, &[result, grow, dismiss, ban7, ban_forever]);
    ui.set_alignment(actions, Pos::CenterLeft);
    ui.add(card, actions);
    let note = hint(ui, &format!("A ban stops their friends system and parties (in game: /velostaff {target} for more)."));
    ui.add(card, note);
    ui.add_class(card, "card");
    ui.set_padding(card, (16.0, 18.0, 16.0, 18.0));
    card
}

fn resolve(ui: &mut Ui, id: &str, ban: bool, days: i32, list: NodeId, result: NodeId) {
    ui.set_text(result, "Working...");
    let (store, id) = (app().net.store.clone(), id.to_string());
    widgets::background(
        ui,
        move || store.staff_resolve(&id, ban, days).map(|_| ()).map_err(|e| e.message),
        move |ui, done| match done {
            Ok(()) => load(ui, list),
            Err(error) => {
                if ui.exists(result) {
                    ui.set_text(result, &error);
                }
            }
        },
    );
}
