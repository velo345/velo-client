//! `TesterWindow`: Known issues, My reports and Results (owner).

use super::window::{self, button, card, muted, scroll, title};
use super::{long_of, str_of, time};
use crate::app::app;
use crate::screens::kit;
use crate::widgets;
use serde_json::Value;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::prelude::*;

fn state_colour(state: &str) -> &'static str {
    match state {
        "New" | "Sending" => "#9AA4B2",
        "Confirmed" => "#7FB2FF",
        "In Progress" => "#F2C14E",
        "Testing" => "#B38CFF",
        "Needs Info" => "#FF9F5A",
        "Fixed" | "Verified" => "#4CD07D",
        _ => "#8A8A95",
    }
}

fn state_hint(state: &str) -> &'static str {
    match state {
        "Sending" => "Still uploading to the team's tracker.",
        "New" => "Waiting for the team to look at it.",
        "Confirmed" => "The team can see it too - it's on the list.",
        "In Progress" => "Someone is working on it right now.",
        "Needs Info" => "The team needs more from you - see the comments and reply below.",
        "Testing" => "Done - please check it in the newest tester build and tell us if it works.",
        "Fixed" => "Fixed.",
        "Verified" => "Fixed and checked.",
        "Can't Reproduce" => "The team couldn't make it happen - more details or a video help.",
        "Duplicate" => "Someone reported the same thing already.",
        "Won't Fix" => "Not something we'll change.",
        _ => "",
    }
}

fn arr(v: &Value) -> Vec<Value> {
    v.as_array().cloned().unwrap_or_default()
}

// ------------------------------------------------------------------ known issues

pub fn known_page(ui: &mut Ui) -> NodeId {
    let heading = title(ui, "Known issues");
    let loading = muted(ui, "Loading...");
    let page = ui.vbox(12.0, &[heading, loading]);
    let tester = app().net.tester.clone();
    widgets::background(
        ui,
        move || tester.open_issues().map_err(|e| e.message),
        move |ui, result| {
            if !ui.exists(page) {
                return;
            }
            match result {
                Ok(issues) => render_known(ui, page, arr(&issues)),
                Err(message) => {
                    let (h, m) = (title(ui, "Known issues"), muted(ui, &format!("Couldn't load: {message}")));
                    ui.rebuild(page, &[h, m]);
                }
            }
        },
    );
    scroll(ui, page)
}

fn render_known(ui: &mut Ui, page: NodeId, issues: Vec<Value>) {
    let heading = title(ui, "Known issues");
    let open = muted(ui, &format!("{} open", issues.len()));
    ui.rebuild(page, &[heading, open]);
    let search = ui.text_field("");
    ui.set_prompt_text(search, "Search known issues...");
    ui.add_class(search, "tw-search");
    let filters = ui.hbox(6.0, &[]);
    ui.set_alignment(filters, Pos::CenterLeft);
    let filter = Rc::new(RefCell::new("All"));
    let list = ui.vbox(8.0, &[]);
    let count = widgets::label(ui, "", &["tw-group-count"]);
    let issues = Rc::new(issues);
    let draw: Rc<dyn Fn(&mut Ui)> = {
        let (filter, issues, search) = (filter.clone(), issues.clone(), search);
        Rc::new(move |ui: &mut Ui| {
            let q = ui.get_text(search).trim().to_lowercase();
            let mut rows = Vec::new();
            let mut shown = 0;
            for i in issues.iter() {
                let (kind, state) = (str_of(i, "type"), str_of(i, "state"));
                let matches = match *filter.borrow() {
                    "Bugs" => kind != "Crash" && kind != "Suggestion" && kind != "Feature Request",
                    "Crashes" => kind == "Crash",
                    "Suggestions" => kind == "Suggestion" || kind == "Feature Request",
                    "In progress" => state == "In Progress" || state == "Confirmed" || state == "Testing",
                    _ => true,
                };
                if !matches || !q.is_empty() && !format!("{} {} {}", str_of(i, "summary"), str_of(i, "id"), str_of(i, "area")).to_lowercase().contains(&q) {
                    continue;
                }
                shown += 1;
                if shown <= 300 {
                    rows.push(known_row(ui, i));
                }
            }
            ui.set_text(count, &format!("{shown} shown"));
            if shown == 0 {
                rows.push(muted(ui, "Nothing matches."));
            }
            ui.rebuild(list, &rows);
        })
    };
    for f in ["All", "Bugs", "Crashes", "Suggestions", "In progress"] {
        let b = ui.button(f);
        ui.set_classes(b, &["button", "tw-filter"]);
        if f == "All" {
            ui.add_class(b, "tw-filter-on");
        }
        let (filter, draw, filters) = (filter.clone(), draw.clone(), filters);
        ui.on_action(b, move |ui, _| {
            *filter.borrow_mut() = f;
            for n in ui.children(filters) {
                ui.remove_class(n, "tw-filter-on");
            }
            ui.add_class(b, "tw-filter-on");
            draw(ui);
        });
        ui.add(filters, b);
    }
    let grow = ui.region();
    ui.set_hgrow(grow, Priority::Always);
    ui.add_all(filters, &[grow, count]);
    let d = draw.clone();
    ui.listen(search, Prop::Text, move |ui, _| d(ui));
    ui.add_all(page, &[search, filters, list]);
    draw(ui);
}

fn known_row(ui: &mut Ui, i: &Value) -> NodeId {
    let (kind, state) = (str_of(i, "type"), str_of(i, "state"));
    let id = widgets::label(ui, &str_of(i, "id"), &["tw-known-id"]);
    let summary = widgets::label(ui, &str_of(i, "summary"), &["tw-known-title"]);
    ui.set_wrap_text(summary, true);
    let slug: String = {
        let mut out = String::new();
        let mut gap = false;
        for c in kind.to_lowercase().chars() {
            if c.is_ascii_lowercase() {
                out.push(c);
                gap = false;
            } else if !gap {
                out.push('-');
                gap = true;
            }
        }
        out
    };
    let type_chip = widgets::label(ui, &kind.to_uppercase(), &["tw-type", &format!("tw-type-{slug}")]);
    let state_chip = widgets::label(ui, &state.to_uppercase(), &["tw-state"]);
    let colour = state_colour(&state);
    ui.set_style(state_chip, &format!("-fx-text-fill: {colour}; -fx-background-color: {colour}22;"));
    let chips = ui.hbox(6.0, &[type_chip, state_chip]);
    ui.set_alignment(chips, Pos::CenterLeft);
    if !str_of(i, "area").is_empty() {
        let area = widgets::label(ui, &str_of(i, "area"), &["tw-area"]);
        ui.add(chips, area);
    }
    let occurrences = long_of(i, "occurrences");
    if occurrences > 1 {
        let occ = widgets::label(ui, &format!("{occurrences}x"), &["tw-area"]);
        ui.add(chips, occ);
    }
    let top = ui.hbox(10.0, &[id, summary]);
    ui.set_alignment(top, Pos::BaselineLeft);
    let text = ui.vbox(5.0, &[top, chips]);
    ui.set_hgrow(text, Priority::Always);
    let me_too = ui.button("I have this too");
    ui.set_classes(me_too, &["button", "tw-answer", "tw-answer-skip"]);
    ui.set_min_width(me_too, USE_PREF_SIZE);
    let issue = str_of(i, "id");
    ui.on_action(me_too, move |ui, _| {
        ui.set_disable(me_too, true);
        ui.set_text(me_too, "Sending...");
        let (tester, issue) = (app().net.tester.clone(), issue.clone());
        widgets::background(
            ui,
            move || {
                let sent = tester.me_too(&issue, crate::VERSION).is_ok();
                if sent {
                    velo_core::log::info(format!("[tester] me too on {issue}"));
                }
                sent
            },
            move |ui, sent| {
                if !ui.exists(me_too) {
                    return;
                }
                if sent {
                    ui.set_text(me_too, "Thanks - noted");
                } else {
                    ui.set_text(me_too, "Couldn't send");
                    ui.set_disable(me_too, false);
                }
            },
        );
    });
    let row = ui.hbox(14.0, &[text, me_too]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_classes(row, &["tw-card", "tw-known"]);
    row
}

// ------------------------------------------------------------------ my reports

pub fn mine_page(ui: &mut Ui) -> NodeId {
    let heading = title(ui, "My reports");
    let loading = muted(ui, "Loading...");
    let page = ui.vbox(14.0, &[heading, loading]);
    load_mine(ui, page);
    scroll(ui, page)
}

fn load_mine(ui: &mut Ui, page: NodeId) {
    let tester = app().net.tester.clone();
    widgets::background(
        ui,
        move || tester.my_reports(true).map_err(|e| e.message),
        move |ui, result| {
            if !ui.exists(page) {
                return;
            }
            match result {
                Ok(list) => render_mine(ui, page, arr(&list)),
                Err(message) => {
                    let (h, m) = (title(ui, "My reports"), muted(ui, &format!("Couldn't load: {message}")));
                    ui.rebuild(page, &[h, m]);
                }
            }
        },
    );
}

fn render_mine(ui: &mut Ui, page: NodeId, list: Vec<Value>) {
    let refresh = button(ui, "Refresh", false);
    ui.on_action(refresh, move |ui, _| load_mine(ui, page));
    let grow = ui.region();
    ui.set_hgrow(grow, Priority::Always);
    let heading = title(ui, "My reports");
    let head = ui.hbox(10.0, &[heading, grow, refresh]);
    ui.set_alignment(head, Pos::CenterLeft);
    let mut nodes = vec![head];
    if list.is_empty() {
        let empty = card(ui);
        let m = muted(ui, "Nothing reported yet");
        ui.add(empty, m);
        nodes.push(empty);
    } else {
        for r in &list {
            nodes.push(mine_card(ui, r, page));
        }
    }
    ui.rebuild(page, &nodes);
}

fn mine_card(ui: &mut Ui, r: &Value, page: NodeId) -> NodeId {
    let c = card(ui);
    let state = if r.get("state").is_some() { str_of(r, "state") } else { "New".to_string() };
    let issue = str_of(r, "issue");
    let colour = state_colour(&state);
    let state_chip = ui.label(&state.to_uppercase());
    ui.set_style(
        state_chip,
        &format!("-fx-text-fill: {colour}; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 2 8; -fx-background-color: {colour}22; -fx-background-radius: 6;"),
    );
    let id = ui.label(&issue);
    ui.set_style(id, "-fx-text-fill: -velo-text-3; -fx-font-size: 11px; -fx-font-family: 'Geist Mono';");
    let when = ui.label(&format!("{}  \u{b7}  build {}", time(long_of(r, "at")), str_of(r, "version")));
    ui.set_style(when, "-fx-text-fill: -velo-text-3; -fx-font-size: 11px;");
    let grow = ui.region();
    ui.set_hgrow(grow, Priority::Always);
    let top = ui.hbox(8.0, &[state_chip, id, grow, when]);
    ui.set_alignment(top, Pos::CenterLeft);
    let name = str_of(r, "title");
    let t = ui.label(if name.trim().is_empty() { "(no title)" } else { &name });
    ui.set_wrap_text(t, true);
    ui.set_style(t, "-fx-text-fill: -velo-text; -fx-font-size: 14px; -fx-font-weight: bold;");
    let hint = muted(ui, state_hint(&state));
    ui.add_all(c, &[top, t, hint]);
    if r.get("unread").and_then(Value::as_bool).unwrap_or(false) {
        let news = ui.label("NEW ANSWER");
        ui.set_style(
            news,
            "-fx-text-fill: -velo-on-accent; -fx-background-color: -velo-accent; -fx-background-radius: 6; -fx-padding: 2 8; -fx-font-size: 10px; -fx-font-weight: bold;",
        );
        ui.insert(c, 1, news);
    }
    // the conversation
    let thread = ui.vbox(6.0, &[]);
    for m in arr(r.get("comments").unwrap_or(&Value::Null)) {
        let mine = m.get("tester").and_then(Value::as_bool).unwrap_or(false);
        let who = ui.label(&format!("{}  \u{b7}  {}", if mine { "You".to_string() } else { str_of(&m, "author") }, time(long_of(&m, "at"))));
        ui.set_style(who, "-fx-text-fill: -velo-text-3; -fx-font-size: 10.5px;");
        let body = ui.label(&str_of(&m, "text"));
        ui.set_wrap_text(body, true);
        ui.set_max_width(body, 560.0);
        ui.set_style(
            body,
            &format!(
                "-fx-text-fill: {}; -fx-font-size: 12.5px; -fx-padding: 8 11; -fx-background-radius: 10; -fx-background-color: {};",
                if mine { "-velo-on-accent" } else { "-velo-text" },
                if mine { "-velo-accent" } else { "rgba(255,255,255,0.07)" }
            ),
        );
        let bubble = ui.vbox(3.0, &[who, body]);
        ui.set_alignment(bubble, if mine { Pos::CenterRight } else { Pos::CenterLeft });
        ui.add(thread, bubble);
    }
    if !ui.children(thread).is_empty() {
        ui.add(c, thread);
    }
    let reply = ui.text_field("");
    ui.set_prompt_text(reply, if state == "Needs Info" { "Answer the team..." } else { "Add something (more details, it happened again...)" });
    ui.set_hgrow(reply, Priority::Always);
    let send = button(ui, "Reply", true);
    let status = ui.label("");
    ui.set_style(status, "-fx-text-fill: -velo-text-3; -fx-font-size: 11px;");
    let report_id = str_of(r, "id");
    let do_send: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui: &mut Ui| {
        let text = ui.get_text(reply).trim().to_string();
        if text.is_empty() {
            return;
        }
        ui.set_disable(send, true);
        ui.set_text(status, "Sending...");
        let (tester, id) = (app().net.tester.clone(), report_id.clone());
        widgets::background(
            ui,
            move || {
                let sent = tester.reply(&id, &text).map_err(|e| e.message);
                if sent.is_ok() {
                    velo_core::log::info(format!("[tester] replied on report {id}"));
                }
                sent
            },
            move |ui, result| {
                if !ui.exists(status) {
                    return;
                }
                match result {
                    Ok(()) => load_mine(ui, page),
                    Err(message) => {
                        ui.set_text(status, &format!("Couldn't send: {message}"));
                        ui.set_disable(send, false);
                    }
                }
            },
        );
    });
    let d = do_send.clone();
    ui.on_action(send, move |ui, _| d(ui));
    ui.on_action(reply, move |ui, _| do_send(ui));
    let reply_row = ui.hbox(8.0, &[reply, send]);
    ui.set_alignment(reply_row, Pos::CenterLeft);
    let files = r.get("files").and_then(Value::as_array).map_or(0, Vec::len);
    let attached = ui.label(&format!("{files}{} attached (screenshots, videos, logs)", if files == 1 { " file" } else { " files" }));
    ui.set_style(attached, "-fx-text-fill: -velo-text-3; -fx-font-size: 11px;");
    ui.add_all(c, &[reply_row, status, attached]);
    c
}

// ------------------------------------------------------------------ results (owner)

pub fn results_page(ui: &mut Ui) -> NodeId {
    let heading = title(ui, "Results");
    let loading = muted(ui, "Loading every tester's reports...");
    let page = ui.vbox(14.0, &[heading, loading]);
    let tester = app().net.tester.clone();
    widgets::background(
        ui,
        move || {
            let reports = tester.reports().map_err(|e| e.message)?;
            let overview = tester.overview().map_err(|e| e.message)?;
            Ok::<_, String>((reports, overview))
        },
        move |ui, result| {
            if !ui.exists(page) {
                return;
            }
            match result {
                Ok((reports, overview)) => render_results(ui, page, arr(&reports), &overview),
                Err(message) => {
                    let (h, m) = (title(ui, "Results"), muted(ui, &format!("Couldn't load: {message}")));
                    ui.rebuild(page, &[h, m]);
                }
            }
        },
    );
    scroll(ui, page)
}

fn render_results(ui: &mut Ui, page: NodeId, reports: Vec<Value>, overview: &Value) {
    let heading = title(ui, "Results");
    ui.rebuild(page, &[heading]);
    // per tester: what they did with each build
    let testers = card(ui);
    let th = ui.label("Testers");
    ui.set_style(th, "-fx-text-fill: -velo-text; -fx-font-size: 15px; -fx-font-weight: bold;");
    ui.add(testers, th);
    for o in arr(overview.get("testers").unwrap_or(&Value::Null)) {
        let mut line = str_of(&o, "name");
        if let Some(builds) = o.get("builds").and_then(Value::as_object) {
            for (version, st) in builds {
                let (mut works, mut broken, mut skip) = (0, 0, 0);
                for (_, f) in st.get("feedback").and_then(Value::as_object).into_iter().flatten() {
                    match str_of(f, "state").as_str() {
                        "works" => works += 1,
                        "broken" => broken += 1,
                        _ => skip += 1,
                    }
                }
                let minutes = st.get("minutes").and_then(Value::as_f64).unwrap_or(0.0);
                line.push_str(&format!(
                    "   \u{b7}   {version}: {} starts, {} min, {works} \u{2713} {broken} \u{2717} {skip} skipped",
                    long_of(st, "launches"),
                    (minutes + 0.5).floor() as i64
                ));
            }
        }
        let m = muted(ui, &line);
        ui.add(testers, m);
    }
    ui.add(page, testers);
    if reports.is_empty() {
        let m = muted(ui, "No reports yet.");
        ui.add(page, m);
        return;
    }
    for r in &reports {
        let c = report_card(ui, r);
        ui.add(page, c);
    }
}

fn report_card(ui: &mut Ui, r: &Value) -> NodeId {
    let c = card(ui);
    let id = str_of(r, "id");
    let kind = if r.get("type").is_some() { str_of(r, "type") } else { "bug".to_string() };
    let status = if r.get("status").is_some() { str_of(r, "status") } else { "open".to_string() };
    let item = str_of(r, "item");
    let chip = ui.label(&format!("{}{}", kind.to_uppercase(), if item.is_empty() { String::new() } else { format!(" \u{b7} {item}") }));
    ui.set_style(chip, &format!("-fx-text-fill: {}; -fx-font-size: 10px; -fx-font-weight: bold;", if kind == "suggestion" { "#7FB2FF" } else { "#FF6B73" }));
    let meta = ui.label(&format!("{}  \u{b7}  {}  \u{b7}  {}  \u{b7}  {status}", str_of(r, "name"), str_of(r, "version"), time(long_of(r, "at"))));
    ui.set_style(meta, "-fx-text-fill: -velo-text-3; -fx-font-size: 11px;");
    let t = ui.label(&str_of(r, "title"));
    ui.set_wrap_text(t, true);
    ui.set_style(t, "-fx-text-fill: -velo-text; -fx-font-size: 14px; -fx-font-weight: bold;");
    ui.add_all(c, &[chip, t, meta]);
    if !str_of(r, "text").trim().is_empty() {
        let m = muted(ui, &str_of(r, "text"));
        ui.add(c, m);
    }
    let files = ui.flow(6.0, 6.0, &[]);
    for f in arr(r.get("files").unwrap_or(&Value::Null)) {
        let name = f.as_str().unwrap_or_default().to_string();
        let b = button(ui, &name, false);
        let id = id.clone();
        ui.on_action(b, move |ui, _| download(ui, &id, &name));
        ui.add(files, b);
    }
    ui.add(c, files);
    let actions = ui.hbox(8.0, &[]);
    for s in ["open", "fixed", "wontfix"] {
        let text = if s == "wontfix" { "Won't fix".to_string() } else { s[..1].to_uppercase() + &s[1..] };
        let b = button(ui, &text, s == status);
        let id = id.clone();
        ui.on_action(b, move |ui, _| {
            let (tester, id) = (app().net.tester.clone(), id.clone());
            widgets::background(
                ui,
                move || match tester.report_status(&id, s) {
                    Ok(()) => {
                        velo_core::log::info(format!("[tester] report {id} -> {s}"));
                        true
                    }
                    Err(e) => {
                        velo_core::log::warn(format!("[tester] status change failed: {}", e.message));
                        false
                    }
                },
                |ui, changed| {
                    if changed {
                        window::show(ui, "results");
                    }
                },
            );
        });
        ui.add(actions, b);
    }
    if r.get("youtrack").is_some_and(|y| !y.is_null()) {
        let issue = str_of(r, "youtrack");
        let open = button(ui, &format!("Open {issue} in YouTrack"), false);
        ui.on_action(open, move |_, _| kit::open_url(Some(&format!("https://youtrack.velo-client.com/issue/{issue}"))));
        ui.add(actions, open);
    }
    ui.add(c, actions);
    c
}

fn download(ui: &mut Ui, id: &str, name: &str) {
    let chooser = FileChooser::new("").initial_file_name(&format!("{id}-{name}"));
    let (id, name) = (id.to_string(), name.to_string());
    ui.show_save_dialog(chooser, move |ui, target| {
        let Some(target) = target else { return };
        let tester = app().net.tester.clone();
        let busy = Rc::new(Cell::new(true));
        let _ = busy;
        widgets::background(
            ui,
            move || match tester.report_file(&id, &name, &target) {
                Ok(()) => {
                    velo_core::log::info(format!("[tester] downloaded {name} of report {id}"));
                    Some(target)
                }
                Err(e) => {
                    velo_core::log::warn(format!("[tester] download failed: {}", e.message));
                    None
                }
            },
            |_, target| {
                if let Some(target) = target {
                    widgets::open_external(&target.to_string_lossy());
                }
            },
        );
    });
}
