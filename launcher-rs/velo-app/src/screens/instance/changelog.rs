//! `ui/ChangelogView`: the author's notes for a version (or every version since the installed one).

use crate::{skeleton, widgets};
use regex::Regex;
use std::sync::OnceLock;
use velo_core::modrinth::{self, ProjectVersion};
use velo_ui::prelude::*;

fn re(cell: &'static OnceLock<Regex>, pattern: &str) -> &'static Regex {
    cell.get_or_init(|| Regex::new(pattern).expect("a fixed pattern"))
}

/// Links to their words, no **bold** / `code` / html marks.
fn inline(s: &str) -> String {
    static IMAGE: OnceLock<Regex> = OnceLock::new();
    static LINK: OnceLock<Regex> = OnceLock::new();
    static TAG: OnceLock<Regex> = OnceLock::new();
    let s = re(&IMAGE, r"!\[[^\]]*\]\([^)]*\)").replace_all(s, "");
    let s = re(&LINK, r"\[([^\]]+)\]\([^)]*\)").replace_all(&s, "$1");
    let s = re(&TAG, r"<[^>]+>").replace_all(&s, "");
    s.replace("**", "").replace("__", "").replace('`', "").trim().to_string()
}

fn strip_heading(line: &str) -> &str {
    line.trim_start_matches('#').trim_start()
}

fn bullet(line: &str) -> Option<&str> {
    static BULLET: OnceLock<Regex> = OnceLock::new();
    let m = re(&BULLET, r"^([-*+]|\d+\.)\s+").find(line)?;
    Some(&line[m.end()..])
}

fn plain(changelog: &str) -> String {
    let mut out = String::new();
    for line in changelog.lines() {
        let line = line.trim();
        let line = strip_heading(line);
        let l = match bullet(line) {
            Some(rest) => inline(&format!("\u{2022} {rest}")),
            None => inline(line),
        };
        if !l.trim().is_empty() {
            out.push_str(&l);
            out.push('\n');
        }
    }
    out
}

/// The first lines of a version's notes, for tooltips.
pub fn preview(changelog: Option<&str>, max_chars: usize) -> String {
    let text = plain(changelog.unwrap_or("")).trim().to_string();
    if text.chars().count() > max_chars {
        format!("{}\u{2026}", text.chars().take(max_chars).collect::<String>())
    } else {
        text
    }
}

pub fn markdown(ui: &mut Ui, changelog: Option<&str>) -> NodeId {
    static RULE: OnceLock<Regex> = OnceLock::new();
    let lines = ui.vbox(3.0, &[]);
    let text = changelog.unwrap_or("").trim().to_string();
    if text.is_empty() {
        let none = widgets::label(ui, "No notes from the author for this version.", &["t-muted"]);
        ui.add(lines, none);
        return lines;
    }
    let mut count = 0;
    for raw in text.lines() {
        let line = raw.trim();
        if line.is_empty() || re(&RULE, r"^[-*_]{3,}$").is_match(line) {
            continue;
        }
        count += 1;
        if count > 41 {
            let cut = widgets::label(ui, "\u{2026}", &["t-muted"]);
            ui.add(lines, cut);
            break;
        }
        let label = if line.starts_with('#') {
            widgets::label(ui, &inline(strip_heading(line)), &["changelog-subheading"])
        } else if let Some(rest) = bullet(line) {
            widgets::label(ui, &format!("\u{2022}  {}", inline(rest)), &["changelog-line"])
        } else {
            widgets::label(ui, &inline(line), &["changelog-line"])
        };
        ui.set_wrap_text(label, true);
        ui.add(lines, label);
    }
    lines
}

/// "n days ago" (`VersionDropdown.age`).
pub fn age(iso: Option<&str>) -> String {
    let Some(published) = iso.and_then(|i| chrono::DateTime::parse_from_rfc3339(i).ok()) else { return String::new() };
    let days = (chrono::Utc::now() - published.with_timezone(&chrono::Utc)).num_days();
    match days {
        d if d <= 0 => "today".into(),
        1 => "yesterday".into(),
        d if d < 30 => format!("{d} days ago"),
        d if d < 365 => format!("{}{}", d / 30, if d / 30 == 1 { " month ago" } else { " months ago" }),
        d => format!("{}{}", d / 365, if d / 365 == 1 { " year ago" } else { " years ago" }),
    }
}

/// `ChangelogView.between(...)`: fills itself in the background; `installed_version_id` None = only `target`'s notes.
pub fn between(ui: &mut Ui, project_id: &str, mc: &str, project_type: &str, installed_version_id: Option<&str>, target: &ProjectVersion) -> NodeId {
    let heading = widgets::label(ui, "What's new", &["changelog-heading"]);
    let loading = skeleton::list(ui, 2);
    let boxed = ui.vbox(8.0, &[heading, loading]);
    ui.add_class(boxed, "changelog");
    let (project, mc, kind, installed, target) =
        (project_id.to_string(), mc.to_string(), project_type.to_string(), installed_version_id.map(str::to_string), target.clone());
    widgets::background(
        ui,
        move || {
            let mut out = Vec::new();
            match modrinth::versions(&project, Some(&mc), &kind, "fabric") {
                Ok(mut all) => {
                    all.sort_by(|a, b| b.date_published.cmp(&a.date_published));
                    let installed_date = all.iter().find(|v| Some(&v.id) == installed.as_ref()).and_then(|v| v.date_published.clone());
                    for v in &all {
                        let not_newer = v.date_published <= target.date_published;
                        let newer = match &installed_date {
                            None => v.id == target.id,
                            Some(d) => v.date_published.as_ref() > Some(d),
                        };
                        if not_newer && newer {
                            out.push(v.clone());
                        }
                    }
                }
                Err(_) => out.push(target.clone()),
            }
            if out.is_empty() {
                out.push(target);
            }
            out
        },
        move |ui, versions| {
            if !ui.exists(boxed) {
                return;
            }
            ui.dispose(loading);
            if versions.len() > 1 {
                ui.set_text(heading, &format!("What's new - {} versions since yours", versions.len()));
            }
            for (shown, v) in versions.iter().enumerate() {
                if shown >= 8 {
                    let more = widgets::label(ui, &format!("\u{2026}and {} older versions", versions.len() - 8), &["t-muted"]);
                    ui.add(boxed, more);
                    break;
                }
                let title = widgets::label(ui, &format!("{}  \u{b7}  {}", v.version_number.clone().unwrap_or_default(), age(v.date_published.as_deref())), &["changelog-version"]);
                let notes = markdown(ui, v.changelog.as_deref());
                ui.add_all(boxed, &[title, notes]);
            }
        },
    );
    boxed
}
