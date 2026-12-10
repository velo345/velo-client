//! `ui/ReportQuestionsDialog`: the team's question about a bug report, answered right in the launcher.

use crate::widgets;
use serde_json::Value;
use std::cell::{Cell, RefCell};
use std::collections::HashSet;
use velo_ui::prelude::*;

thread_local! {
    /// Shown this session: report id + message count.
    static SHOWN: RefCell<HashSet<String>> = RefCell::default();
    static OPEN: Cell<bool> = const { Cell::new(false) };
    /// The newest list from the server: the notification bell lists the team's replies from it.
    static LAST: RefCell<Vec<Value>> = RefCell::default();
}

/// Conversations whose newest message is the team's, from the last 14 days, newest first (the bell's rows).
pub fn recent_replies() -> Vec<Value> {
    let since = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64) - 14 * 86_400_000;
    LAST.with(|l| {
        l.borrow()
            .iter()
            .filter(|q| q.get("answered").and_then(Value::as_bool) != Some(true))
            .filter(|q| q.get("updated").and_then(Value::as_i64).unwrap_or(0) >= since)
            .cloned()
            .collect()
    })
}

/// Replies the player hasn't opened yet (lights the bell's dot).
pub fn unread_replies() -> usize {
    LAST.with(|l| l.borrow().iter().filter(|q| q.get("unread").and_then(Value::as_bool) == Some(true)).count())
}

fn mark_read_locally(id: &str) {
    LAST.with(|l| {
        for q in l.borrow_mut().iter_mut() {
            if s(q, "id") == id {
                q["unread"] = Value::Bool(false);
            }
        }
    });
}

fn s<'a>(v: &'a Value, key: &str) -> &'a str {
    v.get(key).and_then(Value::as_str).unwrap_or("")
}

fn key(q: &Value) -> String {
    format!("{}:{}", s(q, "id"), q.get("thread").and_then(Value::as_array).map_or(0, Vec::len))
}

fn fill(ui: &mut Ui, thread: NodeId, messages: &[Value]) {
    ui.rebuild(thread, &[]);
    for m in messages {
        let team = s(m, "from") == "team";
        let name = s(m, "name");
        let who = if !team {
            "You".to_string()
        } else if name.trim().is_empty() {
            "Velo team".to_string()
        } else {
            format!("{name} \u{b7} Velo team")
        };
        let who = widgets::label(ui, &who, &["t-muted"]);
        ui.set_style(who, "-fx-font-size: 11px;");
        let text = ui.label(s(m, "text"));
        ui.set_wrap_text(text, true);
        let bubble = ui.vbox(3.0, &[who, text]);
        ui.set_max_width(bubble, 380.0);
        ui.set_style(
            bubble,
            &format!("-fx-padding: 8 11; -fx-background-radius: 10; -fx-background-color: {};", if team { "rgba(255,255,255,0.07)" } else { "rgba(229,72,77,0.28)" }),
        );
        let row = ui.hbox(0.0, &[bubble]);
        ui.set_alignment(row, if team { Pos::CenterLeft } else { Pos::CenterRight });
        ui.add(thread, row);
    }
}

/// `ReportQuestionsDialog.show`.
pub fn show(ui: &mut Ui, question: Value) {
    OPEN.with(|o| o.set(true));
    let id = s(&question, "id").to_string();
    mark_read_locally(&id);
    crate::app::app().refresh_notification_dot(ui);
    let news = crate::app::app().net.news.clone();
    {
        let (news, id) = (news.clone(), id.clone());
        // shown again next start at worst
        std::thread::spawn(move || {
            let _ = news.mark_report_read(&id);
        });
    }
    let heading = widgets::label(ui, "Message from the Velo team", &["error-dialog-title"]);
    let sub = widgets::label(ui, &format!("About your report \"{}\"", s(&question, "title")), &["t-muted"]);
    ui.set_wrap_text(sub, true);
    let thread = ui.vbox(8.0, &[]);
    let scroll = ui.scroll_pane(Some(thread));
    ui.set_fit_to_width(scroll, true);
    ui.set_pref_viewport(scroll, USE_COMPUTED_SIZE, 220.0);
    ui.add_class(scroll, "edge-to-edge");
    let messages = question.get("thread").and_then(Value::as_array).cloned().unwrap_or_default();
    fill(ui, thread, &messages);
    ui.run_later(move |ui| {
        if ui.exists(scroll) {
            ui.set_vvalue(scroll, 1.0);
        }
    });
    let answer = ui.text_area("");
    ui.set_prompt_text(answer, "Your answer - every detail helps us fix it");
    ui.set_wrap_text(answer, true);
    ui.set_pref_row_count(answer, 4);
    let status = widgets::label(ui, "Your answer goes straight to the team working on it.", &["settings-row-hint"]);
    ui.set_wrap_text(status, true);
    let send = widgets::button(ui, "Send answer", &["primary-button"]);
    let sync = move |ui: &mut Ui, a: NodeId| {
        let empty = ui.get_text(a).is_empty();
        ui.set_disable(send, empty);
    };
    ui.listen(answer, Prop::Text, sync);
    sync(ui, answer);
    let spacer = widgets::hspacer(ui);
    ui.set_hgrow(status, Priority::Always);
    let actions = ui.hbox(8.0, &[status, spacer, send]);
    ui.set_alignment(actions, Pos::CenterLeft);
    ui.on_action(send, move |ui, _| {
        let text = ui.get_text(answer).trim().to_string();
        if text.is_empty() {
            return;
        }
        ui.set_disable(send, true);
        ui.set_text(status, "Sending...");
        let (news, id) = (news.clone(), id.clone());
        widgets::background(
            ui,
            move || {
                let list = news.reply_to_report(&id, &text).map_err(|e| e.to_string())?;
                let updated = list
                    .as_array()
                    .and_then(|l| l.iter().find(|q| s(q, "id") == id))
                    .and_then(|q| q.get("thread").and_then(Value::as_array).cloned());
                Ok::<_, String>(updated)
            },
            move |ui, result| {
                if !ui.exists(send) {
                    return;
                }
                match result {
                    Ok(updated) => {
                        ui.set_text(answer, "");
                        ui.set_text(status, "Sent - thanks! The team sees it right away.");
                        if let Some(messages) = updated {
                            fill(ui, thread, &messages);
                            ui.run_later(move |ui| {
                                if ui.exists(scroll) {
                                    ui.set_vvalue(scroll, 1.0);
                                }
                            });
                        }
                    }
                    Err(e) => ui.set_text(status, &format!("Couldn't send it: {e}")),
                }
                let empty = ui.get_text(answer).is_empty();
                ui.set_disable(send, empty);
            },
        );
    });
    let root = ui.vbox(12.0, &[heading, sub, scroll, answer, actions]);
    ui.set_pref_width(root, 500.0);
    let dialog = Dialog { title: "A question about your report".into(), content: Some(root), buttons: vec![ButtonType::close()], ..Default::default() };
    let handle = ui.build_dialog(dialog);
    handle.set_on_result(|_, _| OPEN.with(|o| o.set(false)));
    ui.show_dialog(crate::app::app().shell().win, &handle);
}

fn check(ui: &mut Ui) {
    let app = crate::app::app();
    if app.net.core.session_token().is_none() {
        return;
    }
    let news = app.net.news.clone();
    widgets::background(ui, move || news.report_questions().map_err(|e| e.to_string()), |ui, list| {
        let list = match list {
            Ok(l) => l.as_array().cloned().unwrap_or_default(),
            Err(e) => {
                velo_system::log::info(format!("Report questions: {e}"));
                return;
            }
        };
        LAST.with(|l| *l.borrow_mut() = list.clone());
        crate::app::app().refresh_notification_dot(ui);
        let unread = list
            .into_iter()
            .find(|q| q.get("unread").and_then(Value::as_bool) == Some(true) && !SHOWN.with(|s| s.borrow().contains(&key(q))));
        let Some(question) = unread else { return };
        let win = crate::app::app().shell().win;
        if !OPEN.with(Cell::get) && !ui.window_iconified(win) && ui.window_focused(win) {
            SHOWN.with(|s| s.borrow_mut().insert(key(&question)));
            show(ui, question);
        }
    });
}

/// `watch(stage)`: after 12 s, then every 3 minutes.
pub fn watch(ui: &mut Ui) {
    widgets::later(ui, 12_000.0, |ui| {
        check(ui);
        let timer = ui.timeline(vec![KeyFrame::new(3.0 * 60_000.0, vec![]).with_action(check)]);
        ui.set_cycle_count(timer, INDEFINITE);
        ui.play(timer);
    });
}
