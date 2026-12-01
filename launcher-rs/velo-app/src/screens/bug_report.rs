//! `ui/BugReportDialog`: "Report a bug" - the form on the left, your earlier reports and what became of them on the right.

use crate::{data, skeleton, widgets};
use chrono::TimeZone;
use serde_json::{json, Map, Value};
use std::path::{Path, PathBuf};
use velo_system::update_reports::redact_secrets;
use velo_ui::prelude::*;

const AREAS: [(&str, &str); 6] = [
    ("launcher", "Launcher"),
    ("game", "In-game"),
    ("cosmetics", "Cosmetics"),
    ("store", "Store & coins"),
    ("mods", "Mods & profiles"),
    ("other", "Something else"),
];

/// `BugReportDialog.show(owner, presetTitle, context, doctor)`.
pub fn show(ui: &mut Ui, preset_title: Option<&str>, context: Option<Value>, doctor: Option<Value>) {
    let app = crate::app::app();
    let heading = widgets::label(ui, "Report a bug", &["error-dialog-title"]);
    let sub = widgets::label(ui, "Tell us what went wrong - it goes straight to the Velo team.", &["t-muted"]);
    let group = ui.toggle_group();
    let areas = ui.flow(6.0, 6.0, &[]);
    let mut chips = Vec::new();
    for (id, name) in AREAS {
        let chip = ui.toggle_button(name);
        ui.set_toggle_group(chip, group);
        ui.set_classes(chip, &["button", "fchip"]);
        ui.listen(chip, Prop::Selected, move |ui, c| {
            let on = ui.is_selected(c);
            ui.toggle_class(c, "fchip-active", on);
        });
        ui.add(areas, chip);
        chips.push((chip, id));
    }
    ui.set_selected(chips[0].0, true);
    ui.add_class(chips[0].0, "fchip-active");

    let title = ui.text_field(preset_title.unwrap_or(""));
    ui.set_prompt_text(title, "In one line: what's broken?");
    let message = ui.text_area("");
    ui.set_prompt_text(message, "What did you do, what happened, what did you expect? Steps to make it happen again help a lot.");
    ui.set_wrap_text(message, true);
    ui.set_pref_row_count(message, 5);
    let include_log = ui.check_box("Attach logs and system info (recommended)");
    ui.set_selected(include_log, true);
    // what "attach" means, spelled out
    let attached = ui.vbox(0.0, &[]);
    ui.add_class(attached, "report-attached");
    for item in [
        "Launcher log (this run and the one before)",
        "Game log, newest crash report and mod list of the last profile you played",
        "System info: OS, Java, launcher version",
    ] {
        let line = widgets::label(ui, item, &["report-attached-line"]);
        let check = icons::icon_width(ui, "check", 12.0, Rgba::web("#7FEBBE"), 2.6);
        ui.set_graphic(line, Some(check));
        ui.set_graphic_text_gap(line, 10.0);
        ui.set_wrap_text(line, true);
        ui.add(attached, line);
    }
    ui.listen(include_log, Prop::Selected, move |ui, c| {
        let on = ui.is_selected(c);
        ui.set_shown(attached, on);
    });
    let privacy = widgets::label(ui, "Passwords, tokens and your IP are never part of a report.", &["t-muted"]);
    ui.set_style(privacy, "-fx-font-size: 12px;");
    let status = widgets::label(ui, "", &["settings-row-hint"]);
    ui.set_wrap_text(status, true);
    let send = widgets::button(ui, "Send report", &["primary-button"]);
    let spacer = widgets::hspacer(ui);
    let actions = ui.hbox(8.0, &[status, spacer, send]);
    ui.set_alignment(actions, Pos::CenterLeft);
    ui.set_hgrow(status, Priority::Always);
    let sync = move |ui: &mut Ui, _: NodeId| {
        let empty = ui.get_text(title).is_empty() && ui.get_text(message).is_empty();
        ui.set_disable(send, empty);
    };
    ui.listen(title, Prop::Text, sync);
    ui.listen(message, Prop::Text, sync);
    sync(ui, title);

    ui.on_action(send, move |ui, _| {
        let area = chips.iter().find(|(c, _)| ui.is_selected(*c)).map_or("launcher", |(_, id)| *id);
        let typed_title = ui.get_text(title).trim().to_string();
        let typed_message = ui.get_text(message);
        let mut report = Map::new();
        report.insert("kind".into(), json!("bug"));
        report.insert("source".into(), json!("launcher"));
        report.insert("title".into(), json!(if typed_title.is_empty() { first_line(&typed_message) } else { typed_title }));
        report.insert("message".into(), json!(typed_message.trim()));
        report.insert("area".into(), json!(area));
        let with_log = ui.is_selected(include_log);
        let app = crate::app::app();
        let (env, news) = (app.env.clone(), app.net.news.clone());
        let (context, doctor) = (context.clone(), doctor.clone());
        ui.set_disable(send, true);
        ui.set_text(status, "Sending...");
        widgets::background(
            ui,
            move || {
                if with_log {
                    attach_logs(&env, &mut report);
                }
                if let Some(c) = context {
                    report.insert("context".into(), c);
                }
                if let Some(d) = doctor {
                    report.insert("doctor".into(), d);
                    report.insert("area".into(), json!("mods"));
                }
                news.send_report(&Value::Object(report)).map_err(|e| e.to_string())
            },
            move |ui, result| match result {
                Ok(id) => {
                    ui.set_text(status, &format!("Thanks! Report #{id} reached the Velo team."));
                    ui.set_text(send, "Sent");
                }
                Err(e) => {
                    ui.set_disable(send, false);
                    ui.set_text(status, &format!("Couldn't send it: {e}"));
                }
            },
        );
    });

    let area_label = widgets::label(ui, "What is it about?", &["report-label"]);
    let what_label = widgets::label(ui, "What happened?", &["report-label"]);
    // the friendly reminder: a fix is only as good as the report
    let tip = widgets::label(
        ui,
        "A fix can only be as good as the report behind it: how to make it happen again, what you expected, and a screenshot or clip get it fixed on the first try. If something's missing, we may ask you.",
        &["t-muted"],
    );
    ui.set_wrap_text(tip, true);
    let form = ui.vbox(12.0, &[heading, sub, area_label, areas, what_label, title, message, tip, include_log, attached, privacy, actions]);
    ui.set_padding(form, (6.0, 18.0, 6.0, 6.0));
    ui.set_pref_width(form, 520.0);
    ui.set_hgrow(form, Priority::Always);
    let aside = your_reports(ui);
    let root = ui.hbox(0.0, &[form, aside]);
    let dialog = Dialog { title: "Report a bug".into(), content: Some(root), buttons: vec![ButtonType::close()], ..Default::default() };
    let handle = ui.build_dialog(dialog);
    ui.show_dialog(app.shell().win, &handle);
    ui.request_focus(title);
}

/// Right column: your earlier reports and what became of them.
fn your_reports(ui: &mut Ui) -> NodeId {
    let title = widgets::label(ui, "YOUR REPORTS", &["aside-title"]);
    let list = ui.vbox(0.0, &[]);
    let loading = skeleton::list(ui, 3);
    ui.add(list, loading);
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_style(scroll, "-fx-background-color: transparent; -fx-background: transparent; -fx-padding: 0;");
    ui.set_vgrow(scroll, Priority::Always);
    let column = ui.vbox(10.0, &[title, scroll]);
    ui.add_class(column, "report-aside");
    ui.set_pref_width(column, 280.0);
    ui.set_min_width(column, 280.0);
    ui.set_max_width(column, 280.0);
    let app = crate::app::app();
    let (news, tour) = (app.net.news.clone(), app.tour);
    widgets::background(
        ui,
        move || {
            if tour {
                // Java's tour asks the (unreachable) server and gets a plain failure
                return Err("Couldn't reach the server".to_string());
            }
            news.my_reports().map_err(|e| e.to_string())
        },
        move |ui, result| {
            if !ui.exists(list) {
                return;
            }
            ui.rebuild(list, &[]);
            match result {
                Err(error) => {
                    let off = widgets::label(
                        ui,
                        if error.contains("Sign in") { "Sign in to see your earlier reports." } else { "Couldn't load your reports right now." },
                        &["t-muted"],
                    );
                    ui.set_wrap_text(off, true);
                    ui.add(list, off);
                }
                Ok(reports) => {
                    let reports = reports.as_array().cloned().unwrap_or_default();
                    if reports.is_empty() {
                        let none = widgets::label(ui, "Nothing sent yet. When you report something, you'll see here when it's looked at and fixed.", &["t-muted"]);
                        ui.set_wrap_text(none, true);
                        ui.add(list, none);
                        return;
                    }
                    for r in reports.iter().take(8) {
                        let row = report_row(ui, r);
                        ui.add(list, row);
                    }
                }
            }
        },
    );
    column
}

fn report_row(ui: &mut Ui, r: &Value) -> NodeId {
    let status = r.get("status").and_then(Value::as_str).unwrap_or("new").to_string();
    let title = r.get("title").and_then(Value::as_str).filter(|t| !t.trim().is_empty()).unwrap_or("Report");
    let name = widgets::label(ui, title, &["t-strong"]);
    ui.set_style(name, "-fx-font-size: 13px;");
    ui.set_wrap_text(name, true);
    ui.set_min_width(name, 0.0);
    ui.set_max_height(name, 36.0); // two lines at most
    ui.set_hgrow(name, Priority::Always);
    ui.set_max_width(name, MAX);
    let text = match status.as_str() {
        "fixed" => "FIXED",
        "seen" => "LOOKING",
        "wontfix" => "CLOSED",
        _ => "OPEN",
    };
    let badge = widgets::label(ui, text, &["report-badge"]);
    ui.add_class(badge, &format!("report-badge-{status}"));
    ui.set_min_width(badge, USE_PREF_SIZE);
    let at = r.get("createdAt").and_then(Value::as_i64).unwrap_or(0);
    let sent = chrono::Local.timestamp_millis_opt(at).single().filter(|_| at != 0).map_or_else(String::new, |t| format!("Sent {}", t.format("%-d %b")));
    let when = widgets::label(ui, &sent, &["t-muted"]);
    ui.set_style(when, "-fx-font-size: 11.5px;");
    let top = ui.hbox(10.0, &[name, badge]);
    ui.set_alignment(top, Pos::TopLeft);
    let row = ui.vbox(4.0, &[top, when]);
    ui.set_min_width(row, 0.0);
    ui.add_class(row, "report-row");
    row
}

fn first_line(text: &str) -> String {
    let line = text.trim().lines().next().unwrap_or("Bug report");
    if line.chars().count() > 80 {
        format!("{}...", line.chars().take(80).collect::<String>())
    } else {
        line.to_string()
    }
}

/// System info, the launcher logs and the game side of the profile that ran last.
fn attach_logs(env: &velo_core::env::Env, report: &mut Map<String, Value>) {
    let mut sys = Map::new();
    sys.insert("Velo Launcher".into(), json!(format!("{}{}", env.app_version, if env.dev { " (dev)" } else { "" })));
    sys.insert("OS".into(), json!(os_line()));
    sys.insert("Java (launcher)".into(), json!("none (Rust launcher)"));
    let logs = env.root.join("logs");
    let mut log = tail(&logs.join("launcher.log"), 600, 90_000).unwrap_or_default();
    // the run before this one too: people often report after restarting the launcher
    if let Some(previous) = tail(&logs.join("launcher.log.1"), 300, 45_000).filter(|p| !p.trim().is_empty()) {
        log.push_str("\n\n==== Previous launcher run (launcher.log.1) ====\n");
        log.push_str(&previous);
    }
    last_game(env, report, &mut sys, &mut log);
    report.insert("system".into(), Value::Object(sys));
    report.insert("log".into(), json!(redact_secrets(&log)));
}

pub(crate) fn os_line() -> String {
    let name = match std::env::consts::OS {
        "linux" => "Linux",
        "windows" => "Windows",
        "macos" => "Mac OS X",
        other => other,
    };
    let release = std::fs::read_to_string("/proc/sys/kernel/osrelease").unwrap_or_default();
    let arch = if std::env::consts::ARCH == "x86_64" { "amd64" } else { std::env::consts::ARCH };
    format!("{name} {} ({arch})", release.trim())
}

fn modified(p: &Path) -> Option<std::time::SystemTime> {
    p.metadata().and_then(|m| m.modified()).ok()
}

/// The newest `count` files ending in `suffix` changed within `days`, newest first.
pub fn newest(dir: &Path, suffix: &str, count: usize, days: u64) -> Vec<PathBuf> {
    let since = std::time::SystemTime::now() - std::time::Duration::from_secs(days * 86_400);
    let Ok(files) = std::fs::read_dir(dir) else { return Vec::new() };
    let mut found: Vec<(std::time::SystemTime, PathBuf)> = files
        .flatten()
        .map(|e| e.path())
        .filter(|p| p.to_string_lossy().ends_with(suffix))
        .filter_map(|p| modified(&p).filter(|t| *t >= since).map(|t| (t, p)))
        .collect();
    found.sort_by(|a, b| b.0.cmp(&a.0));
    found.into_iter().take(count).map(|(_, p)| p).collect()
}

/// All lines of a log, .gz or not, never failing on its encoding.
fn lines(file: &Path) -> std::io::Result<Vec<String>> {
    let mut bytes = std::fs::read(file)?;
    if file.to_string_lossy().ends_with(".gz") {
        let mut out = Vec::new();
        std::io::Read::read_to_end(&mut flate2::read::GzDecoder::new(&bytes[..]), &mut out)?;
        bytes = out;
    }
    Ok(String::from_utf8_lossy(&bytes).lines().map(str::to_string).collect())
}

fn tail(file: &Path, count: usize, max_chars: usize) -> Option<String> {
    if !file.exists() {
        return None;
    }
    Some(match lines(file) {
        Ok(all) => {
            let text = all[all.len().saturating_sub(count)..].join("\n");
            let n = text.chars().count();
            if n > max_chars {
                text.chars().skip(n - max_chars).collect()
            } else {
                text
            }
        }
        Err(e) => format!("(couldn't read {}: {e})", file.file_name().unwrap_or_default().to_string_lossy()),
    })
}

fn head(file: &Path, count: usize, max_chars: usize) -> String {
    match lines(file) {
        Ok(all) => all[..count.min(all.len())].join("\n").chars().take(max_chars).collect(),
        Err(e) => format!("(couldn't read {}: {e})", file.file_name().unwrap_or_default().to_string_lossy()),
    }
}

fn last_game(env: &velo_core::env::Env, report: &mut Map<String, Value>, sys: &mut Map<String, Value>, log: &mut String) {
    use velo_core::instance::paths;
    let newest_instance = data::instances(env)
        .into_iter()
        .filter_map(|i| modified(&paths::game_dir(env, data::id_of(&i)).join("logs").join("latest.log")).map(|t| (t, i)))
        .max_by_key(|(t, _)| *t);
    let Some((_, instance)) = newest_instance else { return };
    let dir = paths::game_dir(env, data::id_of(&instance));
    sys.insert("Profile".into(), json!(data::name_of(&instance)));
    sys.insert("Minecraft".into(), json!(data::version_of(&instance)));
    log.push_str(&format!("\n\n==== Game log of \"{}\" (latest.log) ====\n", data::name_of(&instance)));
    log.push_str(&tail(&dir.join("logs").join("latest.log"), 1500, 220_000).unwrap_or_default());
    // the start before: the broken start is often not the last one
    if let Some(previous) = newest(&dir.join("logs"), ".log.gz", 1, 7).first() {
        log.push_str(&format!("\n\n==== Previous game log ({}) ====\n", previous.file_name().unwrap_or_default().to_string_lossy()));
        log.push_str(&tail(previous, 600, 90_000).unwrap_or_default());
    }
    // the two newest crash reports of the last week, from the top - that's where the exception is
    for crash in newest(&dir.join("crash-reports"), ".txt", 2, 7) {
        log.push_str(&format!("\n\n==== Crash report ({}) ====\n", crash.file_name().unwrap_or_default().to_string_lossy()));
        log.push_str(&head(&crash, 300, 60_000));
    }
    if let Ok(files) = std::fs::read_dir(dir.join("mods")) {
        let mut mods: Vec<String> =
            files.flatten().map(|e| e.file_name().to_string_lossy().into_owned()).filter(|n| n.ends_with(".jar") || n.ends_with(".disabled")).collect();
        mods.sort();
        report.insert("mods".into(), json!(mods));
    }
    if let Some(modules) = active_modules(&dir) {
        report.insert("modules".into(), json!(modules));
    }
}

/// The Velo modules that were on in this profile's last game.
pub fn active_modules(game_dir: &Path) -> Option<Vec<String>> {
    let text = std::fs::read_to_string(game_dir.join("config").join("velo-client").join("active-modules.txt")).ok()?;
    Some(text.lines().map(str::trim).filter(|l| !l.is_empty()).take(400).map(str::to_string).collect())
}
