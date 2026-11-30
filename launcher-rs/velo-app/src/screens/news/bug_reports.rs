//! `ui/BugReportsView`: the owner-only inbox of bug and crash reports players sent - a filterable list on the left,
//! everything about the selected report on the right (message, system, mods, crash, log).

use super::{news_ui, view};
use crate::app::App;
use crate::screens::home::news::{flag, num, text};
use crate::screens::{kit, skeleton_more};
use crate::widgets;
use serde_json::Value;
use std::cell::RefCell;
use std::collections::BTreeMap;
use std::rc::Rc;
use velo_ui::prelude::*;

const FILTERS: [&str; 6] = ["Open", "Grouped by cause", "All", "Crashes", "Bugs", "Fixed"];

struct Inbox {
    list: NodeId,
    detail: NodeId,
    filter: NodeId,
    all: RefCell<Vec<Value>>,
    open_group: RefCell<Option<String>>,
}

fn pretty(v: &Value) -> String {
    serde_json::to_string_pretty(v).unwrap_or_default()
}

fn hint(ui: &mut Ui, words: &str) -> NodeId {
    let l = widgets::label(ui, words, &["empty-state"]);
    ui.set_wrap_text(l, true);
    l
}

fn is_open(r: &Value) -> bool {
    matches!(text(r, "status"), Some("new" | "seen"))
}

/// `BugReportsView.build(host)`.
pub fn build(_app: &Rc<App>, ui: &mut Ui) -> NodeId {
    let back = kit::back_button(ui, "News", None);
    ui.on_action(back, |ui, _| view::show_news(&crate::app::app(), ui));
    let title = widgets::label(ui, "Bug reports", &["page-title"]);
    let spacer = widgets::hspacer(ui);
    let filter = ui.combo_box(&FILTERS);
    ui.set_combo_value(filter, "Open");
    let refresh = widgets::button(ui, "Refresh", &["glass-button"]);
    let export_open = widgets::button(ui, "Export open", &["glass-button"]);
    let top = ui.hbox(10.0, &[back, title, spacer, filter, export_open, refresh]);
    ui.set_alignment(top, Pos::CenterLeft);

    let list = ui.vbox(8.0, &[]);
    ui.set_padding(list, (0.0, 6.0, 10.0, 0.0));
    let list_scroll = kit::page_scroll(ui, list);
    ui.set_pref_width(list_scroll, 340.0);
    ui.set_min_width(list_scroll, 300.0);
    let first = hint(ui, "Pick a report on the left.");
    let detail = ui.stack(&[first]);
    ui.set_hgrow(detail, Priority::Always);
    let body = ui.hbox(16.0, &[list_scroll, detail]);
    ui.set_vgrow(body, Priority::Always);

    let inbox = Rc::new(Inbox { list, detail, filter, all: RefCell::new(Vec::new()), open_group: RefCell::new(None) });
    let i = inbox.clone();
    ui.listen(filter, Prop::Value, move |ui, _| render(ui, &i));
    let i = inbox.clone();
    ui.on_action(refresh, move |ui, _| load(ui, &i));
    let i = inbox.clone();
    ui.on_action(export_open, move |ui, _| export_open_reports(ui, &i, export_open));
    load(ui, &inbox);
    ui.vbox(14.0, &[top, body])
}

fn load(ui: &mut Ui, inbox: &Rc<Inbox>) {
    let news = crate::app::app().net.news.clone();
    let (ok, err) = (inbox.clone(), inbox.clone());
    kit::run(
        ui,
        move || news.reports().map_err(|e| e.to_string()),
        move |ui, reports| {
            *ok.all.borrow_mut() = reports.as_array().cloned().unwrap_or_default();
            render(ui, &ok);
        },
        move |ui, e| {
            let h = hint(ui, &e);
            ui.rebuild(err.list, &[h]);
        },
    );
}

fn render(ui: &mut Ui, inbox: &Rc<Inbox>) {
    let filter = ui.combo_value(inbox.filter).map(|v| v.to_string()).unwrap_or_else(|| "Open".into());
    if filter == "Grouped by cause" {
        return render_groups(ui, inbox);
    }
    let all = inbox.all.borrow().clone();
    let mut rows = Vec::new();
    for r in &all {
        let status = text(r, "status");
        let keep = match filter.as_str() {
            "Open" => is_open(r),
            "Crashes" => text(r, "kind") == Some("crash"),
            "Bugs" => text(r, "kind") == Some("bug"),
            "Fixed" => matches!(status, Some("fixed" | "wontfix")),
            _ => true,
        };
        if keep {
            let i = inbox.clone();
            let r2 = r.clone();
            rows.push(row(ui, r, move |ui| open_report(ui, &i, &r2)));
        }
    }
    if rows.is_empty() {
        rows.push(hint(ui, if all.is_empty() { "No reports yet." } else { "Nothing here." }));
    }
    ui.rebuild(inbox.list, &rows);
}

/// Reports clustered by cause (the server's `group`), biggest open group first. Opening a group lists its reports and
/// offers to mark the whole group fixed at once.
fn render_groups(ui: &mut Ui, inbox: &Rc<Inbox>) {
    let all = inbox.all.borrow().clone();
    let mut groups: Vec<(String, Vec<Value>)> = Vec::new();
    for r in &all {
        let key = text(r, "group").or_else(|| text(r, "id")).unwrap_or("").to_string();
        match groups.iter_mut().find(|g| g.0 == key) {
            Some(g) => g.1.push(r.clone()),
            None => groups.push((key, vec![r.clone()])),
        }
    }
    let open_group = inbox.open_group.borrow().clone();
    if let Some(members) = open_group.as_ref().and_then(|k| groups.iter().find(|g| &g.0 == k)).map(|g| g.1.clone()) {
        let back = kit::back_button(ui, "all groups", None);
        let i = inbox.clone();
        ui.on_action(back, move |ui, _| {
            *i.open_group.borrow_mut() = None;
            render(ui, &i);
        });
        let fix_all = widgets::button(ui, "Mark group fixed", &["glass-button"]);
        let (i, group) = (inbox.clone(), members.clone());
        ui.on_action(fix_all, move |ui, _| {
            ui.set_disable(fix_all, true);
            let news = crate::app::app().net.news.clone();
            let group = group.clone();
            let (again, i) = (i.clone(), i.clone());
            kit::run(
                ui,
                move || {
                    for r in &group {
                        if !matches!(text(r, "status"), Some("fixed" | "wontfix")) {
                            news.report_status(text(r, "id").unwrap_or(""), "fixed").map_err(|e| e.to_string())?;
                        }
                    }
                    Ok(())
                },
                move |ui, _| load(ui, &again),
                move |ui, _| {
                    let _ = &i;
                    ui.set_disable(fix_all, false)
                },
            );
        });
        let spacer = widgets::hspacer(ui);
        let bar = ui.hbox(8.0, &[back, spacer, fix_all]);
        ui.set_alignment(bar, Pos::CenterLeft);
        let mut rows = vec![bar];
        for r in &members {
            let (i, r2) = (inbox.clone(), r.clone());
            rows.push(row(ui, r, move |ui| open_report(ui, &i, &r2)));
        }
        ui.rebuild(inbox.list, &rows);
        return;
    }
    *inbox.open_group.borrow_mut() = None;
    let open_count = |m: &[Value]| m.iter().filter(|r| text(r, "status").is_none() || is_open(r)).count();
    groups.sort_by_key(|g| (std::cmp::Reverse(open_count(&g.1)), std::cmp::Reverse(g.1.len())));
    let mut rows = Vec::new();
    for (key, members) in &groups {
        let first = &members[0];
        let open = open_count(members);
        let mut players: Vec<&str> = members.iter().filter_map(|r| text(r, "username")).collect();
        players.sort_unstable();
        players.dedup();
        let mut versions: Vec<&str> = members.iter().filter_map(|r| text(r, "version")).collect();
        versions.sort_unstable();
        versions.dedup();
        let crash = text(first, "kind") == Some("crash");
        let kind = widgets::label(ui, if crash { "CRASH" } else { "BUG" }, &["news-tag", if crash { "report-kind-crash" } else { "report-kind-bug" }]);
        let count_text = format!("{} {}", members.len(), if members.len() == 1 { "report" } else { "reports" });
        let count = widgets::label(ui, &count_text, &["news-tag", if open > 0 { "report-status-new" } else { "report-status-fixed" }]);
        let spacer = widgets::hspacer(ui);
        let when = widgets::label(ui, &news_ui::date(num(first, "createdAt")), &["news-card-date"]);
        let top = ui.hbox(6.0, &[kind, count, spacer, when]);
        ui.set_alignment(top, Pos::CenterLeft);
        let label = text(first, "groupLabel").filter(|l| !l.trim().is_empty()).or_else(|| text(first, "title")).unwrap_or("");
        let title = widgets::label(ui, label, &["news-card-title"]);
        ui.set_wrap_text(title, true);
        let line = format!(
            "{open} open  \u{b7}  {} {}{}",
            players.len(),
            if players.len() == 1 { "player" } else { "players" },
            if versions.is_empty() { String::new() } else { format!("  \u{b7}  Velo {}", versions.join(", ")) }
        );
        let meta = widgets::label(ui, &line, &["news-card-date"]);
        let card = ui.vbox(6.0, &[top, title, meta]);
        ui.add_class(card, "report-row");
        let (i, key) = (inbox.clone(), key.clone());
        ui.on_mouse_clicked(card, move |ui, _| {
            *i.open_group.borrow_mut() = Some(key.clone());
            render(ui, &i);
        });
        rows.push(card);
    }
    if groups.is_empty() {
        rows.push(hint(ui, "No reports yet."));
    }
    ui.rebuild(inbox.list, &rows);
}

/// Saves every report that isn't marked fixed / won't fix as one JSON file with the full details.
fn export_open_reports(ui: &mut Ui, inbox: &Rc<Inbox>, button: NodeId) {
    let ids: Vec<String> =
        inbox.all.borrow().iter().filter(|r| text(r, "status").is_none() || is_open(r)).map(|r| text(r, "id").unwrap_or("").to_string()).collect();
    if ids.is_empty() {
        ui.set_text(button, "Nothing open");
        return;
    }
    let name = format!("velo-open-reports-{}.json", chrono::Local::now().format("%Y-%m-%d"));
    choose_file(ui, &name, move |ui, target| {
        ui.set_disable(button, true);
        ui.set_text(button, "Exporting...");
        let news = crate::app::app().net.news.clone();
        kit::run(
            ui,
            move || {
                let mut full = Vec::new();
                for id in &ids {
                    full.push(news.report(id).map_err(|e| e.to_string())?);
                }
                std::fs::write(&target, pretty(&Value::Array(full.clone()))).map_err(|e| e.to_string())?;
                Ok(full.len())
            },
            move |ui, count| {
                ui.set_disable(button, false);
                ui.set_text(button, &format!("Exported {count}"));
            },
            move |ui, error| {
                ui.set_disable(button, false);
                ui.set_text(button, "Export failed");
                ui.install_tooltip(button, Tooltip::new(&error));
            },
        );
    });
}

fn choose_file(ui: &mut Ui, suggested: &str, then: impl FnOnce(&mut Ui, std::path::PathBuf) + 'static) {
    let mut chooser = FileChooser::new("Export reports").initial_file_name(suggested).filter("JSON", &["*.json"]);
    if let Some(home) = std::env::var_os("HOME") {
        let downloads = std::path::Path::new(&home).join("Downloads");
        if downloads.is_dir() {
            chooser = chooser.initial_directory(downloads);
        }
    }
    ui.show_save_dialog(chooser, move |ui, file| {
        if let Some(file) = file {
            then(ui, file);
        }
    });
}

fn kind_chip(ui: &mut Ui, crash: bool) -> NodeId {
    widgets::label(ui, if crash { "CRASH" } else { "BUG" }, &["news-tag", if crash { "report-kind-crash" } else { "report-kind-bug" }])
}

fn status_chip(ui: &mut Ui, status: Option<&str>) -> NodeId {
    let words = match status.unwrap_or("new") {
        "seen" => "Seen",
        "fixed" => "Fixed",
        "wontfix" => "Won't fix",
        _ => "New",
    };
    widgets::label(ui, words, &["news-tag", &format!("report-status-{}", status.unwrap_or("new"))])
}

fn row(ui: &mut Ui, r: &Value, on_open: impl Fn(&mut Ui) + 'static) -> NodeId {
    let kind = kind_chip(ui, text(r, "kind") == Some("crash"));
    let status = status_chip(ui, text(r, "status"));
    let spacer = widgets::hspacer(ui);
    let when = widgets::label(ui, &news_ui::date(num(r, "createdAt")), &["news-card-date"]);
    let top = ui.hbox(6.0, &[kind, status, spacer, when]);
    ui.set_alignment(top, Pos::CenterLeft);
    let headline = text(r, "title").filter(|t| !t.trim().is_empty()).or_else(|| text(r, "message")).filter(|t| !t.trim().is_empty());
    let title = widgets::label(ui, headline.unwrap_or("(no message)"), &["news-card-title"]);
    ui.set_wrap_text(title, true);
    ui.set_max_height(title, 40.0);
    let line = format!(
        "{}  \u{b7}  {}{}{}{}",
        text(r, "username").unwrap_or("Anonymous"),
        text(r, "source").unwrap_or("null"),
        text(r, "version").map(|v| format!("  \u{b7}  Velo {v}")).unwrap_or_default(),
        text(r, "minecraft").map(|v| format!("  \u{b7}  MC {v}")).unwrap_or_default(),
        if flag(r, "auto") { "  \u{b7}  auto" } else { "" }
    );
    let meta = widgets::label(ui, &line, &["news-card-date"]);
    let card = ui.vbox(6.0, &[top, title, meta]);
    ui.add_class(card, "report-row");
    ui.on_mouse_clicked(card, move |ui, _| on_open(ui));
    card
}

fn open_report(ui: &mut Ui, inbox: &Rc<Inbox>, summary: &Value) {
    let skeleton = skeleton_more::detail(ui);
    ui.rebuild(inbox.detail, &[skeleton]);
    let id = text(summary, "id").unwrap_or("").to_string();
    let news = crate::app::app().net.news.clone();
    let (ok, err) = (inbox.clone(), inbox.clone());
    let id2 = id.clone();
    kit::run(
        ui,
        move || news.report(&id).map_err(|e| e.to_string()),
        move |ui, report| {
            let page = details(ui, &ok, &report);
            ui.rebuild(ok.detail, &[page]);
            if text(&report, "status") == Some("new") {
                let news = crate::app::app().net.news.clone();
                kit::run(ui, move || news.report_status(&id2, "seen").map_err(|e| e.to_string()), |_, _| {}, |_, _| {});
            }
        },
        move |ui, e| {
            let h = hint(ui, &e);
            ui.rebuild(err.detail, &[h]);
        },
    );
}

fn section_title(ui: &mut Ui, words: &str) -> NodeId {
    widgets::label(ui, &words.to_uppercase(), &["news-section-label"])
}

fn mono(ui: &mut Ui, words: &str, rows: u32) -> NodeId {
    let area = ui.text_area(words);
    ui.set_editable(area, false);
    ui.set_pref_row_count(area, rows);
    ui.add_class(area, "mono-area");
    area
}

fn details(ui: &mut Ui, inbox: &Rc<Inbox>, r: &Value) -> NodeId {
    let id = text(r, "id").unwrap_or("").to_string();
    let crash = text(r, "kind") == Some("crash");
    let kind = kind_chip(ui, crash);
    let who = text(r, "username");
    let headline = text(r, "title").filter(|t| !t.trim().is_empty()).unwrap_or(if crash { "Crash report" } else { "Bug report" });
    let title = widgets::label(ui, headline, &["news-article-title"]);
    ui.set_wrap_text(title, true);
    let at = chrono::DateTime::from_timestamp_millis(num(r, "createdAt")).map(|t| t.with_timezone(&chrono::Local).format("%-d %b %Y, %H:%M").to_string()).unwrap_or_default();
    let line = format!("{}  \u{b7}  from the {}  \u{b7}  {at}  \u{b7}  #{id}", who.unwrap_or("Anonymous"), text(r, "source").unwrap_or("null"));
    let meta = widgets::label(ui, &line, &["news-card-date"]);

    let status = ui.combo_box(&["new", "seen", "fixed", "wontfix"]);
    ui.set_combo_value(status, text(r, "status").unwrap_or("new"));
    let (i, rid) = (inbox.clone(), id.clone());
    ui.listen(status, Prop::Value, move |ui, c| {
        let Some(v) = ui.combo_value(c) else { return };
        let (news, rid, i) = (crate::app::app().net.news.clone(), rid.clone(), i.clone());
        let v = v.to_string();
        kit::run(ui, move || news.report_status(&rid, &v).map_err(|e| e.to_string()), move |ui, _| load(ui, &i), |_, _| {});
    });
    let copy = widgets::button(ui, "Copy all", &["glass-button"]);
    let all_text = pretty(r);
    ui.on_action(copy, move |ui, _| {
        ui.set_clipboard_text(&all_text);
        ui.set_text(copy, "Copied");
    });
    let export = widgets::button(ui, "Export", &["glass-button"]);
    let (full, rid) = (pretty(r), id.clone());
    ui.on_action(export, move |ui, _| {
        let full = full.clone();
        choose_file(ui, &format!("velo-report-{rid}.json"), move |ui, target| {
            let done = std::fs::write(&target, &full).is_ok();
            ui.set_text(export, if done { "Exported" } else { "Export failed" });
        });
    });
    let delete = widgets::button(ui, "Delete", &["danger-ghost-button"]);
    let (i, rid) = (inbox.clone(), id.clone());
    ui.on_action(delete, move |ui, _| {
        let (i, rid) = (i.clone(), rid.clone());
        kit::confirm(ui, "Delete this report?", "It can't be restored.", move |ui| {
            let news = crate::app::app().net.news.clone();
            kit::run(ui, move || news.delete_report(&rid).map_err(|e| e.to_string()), move |ui, _| load(ui, &i), |_, _| {});
        });
    });
    let spacer = widgets::hspacer(ui);
    let status_label = ui.label("Status");
    let actions = ui.hbox(8.0, &[kind, spacer, status_label, status, copy, export, delete]);
    ui.set_alignment(actions, Pos::CenterLeft);

    let content = ui.vbox(14.0, &[actions, title, meta]);
    let message = text(r, "message").filter(|m| !m.trim().is_empty()).unwrap_or("(No message - they only sent the technical details.)");
    let said = section_title(ui, "What they said");
    let flow = news_ui::rich_text(ui, Some(message), "news-text");
    let message_box = ui.vbox(6.0, &[said, flow]);
    ui.add_class(message_box, "news-callout");
    ui.add(content, message_box);

    if let Some(system) = r.get("system").and_then(Value::as_object) {
        let grid = ui.grid();
        ui.set_hgap(grid, 18.0);
        ui.set_vgap(grid, 6.0);
        let sorted: BTreeMap<&String, String> = system.iter().map(|(k, v)| (k, v.as_str().map(str::to_string).unwrap_or_else(|| if v.is_null() { String::new() } else { v.to_string() }))).collect();
        for (row, (k, v)) in sorted.iter().enumerate() {
            let key = widgets::label(ui, k, &["news-field-label"]);
            let value = widgets::label(ui, v, &["report-value"]);
            ui.set_wrap_text(value, true);
            ui.grid_add(grid, key, 0, row, 1, 1);
            ui.grid_add(grid, value, 1, row, 1, 1);
        }
        let head = section_title(ui, "System");
        let boxed = ui.vbox(8.0, &[head, grid]);
        ui.add(content, boxed);
    }
    add_list(ui, content, r, "modules", "Enabled Velo modules");
    add_list(ui, content, r, "mods", "Mods");
    add_text(ui, content, text(r, "crash"), "Crash report", true);
    add_text(ui, content, text(r, "log"), "Log (end)", false);

    ui.set_padding(content, (16.0, 18.0, 20.0, 18.0));
    ui.add_class(content, "report-detail");
    kit::page_scroll(ui, content)
}

fn add_list(ui: &mut Ui, content: NodeId, r: &Value, key: &str, title: &str) {
    let Some(items) = r.get(key).and_then(Value::as_array) else { return };
    let lines: Vec<String> = items.iter().filter_map(|e| e.as_str().map(str::to_string)).collect();
    let area = mono(ui, &lines.join("\n"), lines.len().clamp(3, 12) as u32);
    let pane = ui.titled_pane(&format!("{title} ({})", lines.len()), Some(area));
    ui.set_expanded(pane, false);
    ui.add(content, pane);
}

fn add_text(ui: &mut Ui, content: NodeId, words: Option<&str>, title: &str, expanded: bool) {
    let Some(words) = words.filter(|w| !w.trim().is_empty()) else { return };
    let area = mono(ui, words, 18);
    let pane = ui.titled_pane(title, Some(area));
    ui.set_expanded(pane, expanded);
    ui.add(content, pane);
}
