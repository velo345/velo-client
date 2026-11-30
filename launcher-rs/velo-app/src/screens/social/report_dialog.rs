//! `ui/ReportDialog`: report a friend's messages to the Velo Client team - what it is, a note, and (only if ticked)
//! the recent messages.

use crate::app::app;
use crate::widgets;
use std::cell::Cell;
use std::rc::Rc;
use velo_ui::prelude::*;

const CATEGORIES: [(&str, &str); 6] =
    [("spam", "Spam"), ("scam", "Scam"), ("insult", "Insulting"), ("harassment", "Harassment"), ("inappropriate", "Inappropriate"), ("other", "Other")];

pub fn show(ui: &mut Ui, uuid: &str, name: &str, context: &str) {
    let category = Rc::new(Cell::new("spam"));
    let chips = ui.flow(6.0, 6.0, &[]);
    let buttons: Rc<Vec<(NodeId, &str)>> = Rc::new(CATEGORIES.iter().map(|(id, label)| (ui.button(label), *id)).collect());
    let paint = {
        let (buttons, category) = (buttons.clone(), category.clone());
        Rc::new(move |ui: &mut Ui| {
            for (chip, id) in buttons.iter() {
                let fill = if category.get() == *id { "#d93a3a" } else { "rgba(255,255,255,0.08)" };
                ui.set_style(*chip, &format!("-fx-background-radius: 14; -fx-padding: 5 12 5 12; -fx-cursor: hand; -fx-text-fill: white; -fx-background-color: {fill};"));
            }
        })
    };
    for (chip, id) in buttons.iter() {
        let (category, paint, id) = (category.clone(), paint.clone(), *id);
        ui.on_action(*chip, move |ui, _| {
            category.set(id);
            paint(ui);
        });
        ui.add(chips, *chip);
    }
    paint(ui);
    let note = ui.text_area("");
    ui.set_prompt_text(note, "What happened? (optional)");
    ui.set_pref_row_count(note, 3);
    ui.set_wrap_text(note, true);
    let attach = ui.check_box("Attach the recent messages of this chat for staff to read");
    ui.set_selected(attach, true);
    let disclaimer = widgets::label(
        ui,
        &format!("Chats aren't watched by anyone - chat at your own risk. Reports are read by people, so not every message can be checked or acted on. You can also block {name}."),
        &["settings-row-hint"],
    );
    ui.set_wrap_text(disclaimer, true);
    ui.set_max_width(disclaimer, 420.0);
    let status = ui.label("");
    ui.set_wrap_text(status, true);
    let what = ui.label("What is it?");
    let body = ui.vbox(10.0, &[what, chips, note, attach, disclaimer, status]);
    ui.set_padding(body, (4.0, 0.0, 0.0, 0.0));
    ui.set_pref_width(body, 440.0);
    let send = ButtonType::new("Send report", 'O');
    let title = format!("Report {name}");
    let dialog = Dialog {
        title: title.clone(),
        header_text: Some(title),
        content: Some(body),
        buttons: vec![send.clone(), ButtonType::cancel()],
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    let send_button = handle.button(&send);
    let (uuid, context) = (uuid.to_string(), context.to_string());
    handle.set_button_filter(move |ui, kind| {
        if *kind != send {
            return true;
        }
        let Some(button) = send_button else { return false };
        ui.set_disable(button, true);
        ui.set_text(status, "Sending...");
        let (store, uuid, context) = (app().net.store.clone(), uuid.clone(), context.clone());
        let (cat, text, history) = (category.get(), ui.get_text(note), ui.is_selected(attach));
        widgets::background(
            ui,
            move || store.report_player(&uuid, cat, &text, &context, history).map(|_| ()).map_err(|e| e.to_string()),
            move |ui, answer| match answer {
                Ok(()) => {
                    ui.set_text(status, "Thanks - the Velo Client team will look at it.");
                    ui.set_text(button, "Sent");
                }
                Err(error) => {
                    ui.set_text(status, &error);
                    ui.set_disable(button, false);
                }
            },
        );
        false
    });
    ui.show_dialog(app().shell().win, &handle);
}
