//! `ui/RunningInstanceView` and `showRunningInstance`: a running game's page - its state, the live log and its mods.

use crate::screens::kit;
use crate::shell::toasts;
use crate::{data, widgets};
use chrono::TimeZone;
use regex::Regex;
use std::cell::{Cell, RefCell};
use std::path::PathBuf;
use std::rc::Rc;
use std::sync::{Arc, OnceLock};
use velo_core::data::installed_assets::{self, Kind};
use velo_core::instance::Instance;
use velo_system::running::RunningInstance;
use velo_ui::prelude::*;

const MAX_LINES: usize = 20_000;

/// One log line: time, thread and level when it starts an entry; follow-up lines take the entry's level.
#[derive(Clone)]
struct Line {
    time: String,
    thread: String,
    level: String,
    message: String,
}

impl Line {
    fn warn(&self) -> bool {
        self.level == "WARN"
    }

    fn error(&self) -> bool {
        self.level == "ERROR" || self.level == "FATAL"
    }

    fn head(&self) -> bool {
        !self.time.is_empty() || !self.thread.is_empty()
    }
}

fn parse(raw: &str, last_level: &mut String) -> Line {
    static LINE: OnceLock<Regex> = OnceLock::new();
    static LAUNCHER: OnceLock<Regex> = OnceLock::new();
    let line = LINE.get_or_init(|| Regex::new(r"^\[(\d\d:\d\d:\d\d)(?:\.\d+)?\] \[([^\]]*?)/(\w+)\]:? ?(.*)$").expect("fixed"));
    let launcher = LAUNCHER.get_or_init(|| {
        Regex::new(r"^\[(\d\d:\d\d:\d\d)(?:\.\d+)?\] \[(INFO|WARN|WARNING|ERROR|FATAL|DEBUG|TRACE)\] (?:\[([^\]]{1,24})\] )?(.*)$").expect("fixed")
    });
    if let Some(m) = line.captures(raw) {
        *last_level = m[3].to_uppercase();
        return Line { time: m[1].into(), thread: m[2].into(), level: last_level.clone(), message: m[4].into() };
    }
    if let Some(m) = launcher.captures(raw) {
        *last_level = if &m[2] == "WARNING" { "WARN".into() } else { m[2].into() };
        let thread = m.get(3).map_or("launcher", |t| t.as_str()).to_string();
        return Line { time: m[1].into(), thread, level: last_level.clone(), message: m[4].into() };
    }
    // Java's own logging (also in German: "WARNUNG: ...")
    if let Some(colon) = raw.find(':').filter(|c| *c > 3 && *c < 16) {
        let level = match &raw[..colon] {
            "WARNING" | "WARNUNG" => Some("WARN"),
            "SEVERE" | "SCHWERWIEGEND" => Some("ERROR"),
            _ => None,
        };
        if let Some(level) = level {
            *last_level = level.into();
            return Line { time: String::new(), thread: "java".into(), level: level.into(), message: raw[colon + 1..].trim().into() };
        }
    }
    Line { time: String::new(), thread: String::new(), level: last_level.clone(), message: raw.into() }
}

/// The tail of the log, read off the UI thread.
#[derive(Clone, Default)]
struct Tail {
    file: Option<PathBuf>,
    offset: u64,
    carry: String,
    last_level: String,
}

fn read_new(mut tail: Tail, file: Option<PathBuf>) -> (Tail, bool, Vec<Line>) {
    let mut restart = false;
    if file != tail.file {
        // another file: start over
        tail = Tail { file: file.clone(), last_level: "INFO".into(), ..Default::default() };
        restart = true;
    }
    let mut fresh = Vec::new();
    if let Some(file) = file.filter(|f| f.exists()) {
        use std::io::{Read, Seek, SeekFrom};
        if let Ok(mut f) = std::fs::File::open(file) {
            let size = f.metadata().map_or(0, |m| m.len());
            if size < tail.offset {
                tail.offset = 0; // the file started over
            }
            if size > tail.offset {
                // a huge log: the last 4 MB
                let from = tail.offset.max(size.saturating_sub(4_000_000));
                let mut buf = Vec::new();
                if f.seek(SeekFrom::Start(from)).is_ok() && f.take(size - from).read_to_end(&mut buf).is_ok() {
                    tail.offset = size;
                    let text = format!("{}{}", tail.carry, String::from_utf8_lossy(&buf));
                    match text.rfind('\n') {
                        None => tail.carry = text,
                        Some(end) => {
                            tail.carry = text[end + 1..].to_string();
                            for raw in text[..end].split('\n') {
                                fresh.push(parse(raw.strip_suffix('\r').unwrap_or(raw), &mut tail.last_level));
                            }
                        }
                    }
                }
            }
        }
    }
    (tail, restart, fresh)
}

struct Viewer {
    lines: RefCell<std::collections::VecDeque<(u64, Line)>>,
    next_id: Cell<u64>,
    shown: Rc<RefCell<Vec<Line>>>,
    counts: Rc<Cell<(usize, usize)>>,
    list: NodeId,
    empty: NodeId,
    search: NodeId,
    warns: NodeId,
    errors: NodeId,
    follow: NodeId,
    tail: RefCell<Tail>,
    reading: Cell<bool>,
    source: Rc<dyn Fn() -> Option<PathBuf>>,
}

impl Viewer {
    fn refilter(&self, ui: &mut Ui) {
        let q = ui.get_text(self.search).trim().to_lowercase();
        let (w, e) = (ui.is_selected(self.warns), ui.is_selected(self.errors));
        let mut keys = Vec::new();
        let mut shown = Vec::new();
        for (id, l) in self.lines.borrow().iter() {
            if (!w || l.warn() || l.error())
                && (!e || l.error())
                && (q.is_empty() || l.message.to_lowercase().contains(&q) || l.thread.to_lowercase().contains(&q))
            {
                keys.push(Rc::<str>::from(id.to_string()));
                shown.push(l.clone());
            }
        }
        let n = shown.len();
        *self.shown.borrow_mut() = shown;
        ui.set_list_keys(self.list, keys);
        ui.set_visible(self.empty, n == 0);
        if ui.is_selected(self.follow) && n > 0 {
            ui.scroll_to(self.list, n - 1);
        }
    }

    fn poll(self: &Rc<Self>, ui: &mut Ui) {
        if self.reading.replace(true) {
            return;
        }
        let tail = self.tail.borrow().clone();
        let file = (self.source)();
        let me = self.clone();
        widgets::background(ui, move || read_new(tail, file), move |ui, (tail, restart, fresh)| {
            me.reading.set(false);
            if !ui.exists(me.list) {
                return;
            }
            *me.tail.borrow_mut() = tail;
            if restart {
                me.lines.borrow_mut().clear();
                me.counts.set((0, 0));
            }
            if fresh.is_empty() {
                if restart {
                    me.refilter(ui);
                }
                return;
            }
            let (mut warnings, mut errors) = me.counts.get();
            for l in &fresh {
                if l.head() {
                    if l.warn() {
                        warnings += 1;
                    } else if l.error() {
                        errors += 1;
                    }
                }
            }
            me.counts.set((warnings, errors));
            {
                let mut lines = me.lines.borrow_mut();
                for l in fresh {
                    let id = me.next_id.get();
                    me.next_id.set(id + 1);
                    lines.push_back((id, l));
                }
                while lines.len() > MAX_LINES {
                    lines.pop_front();
                }
            }
            me.refilter(ui);
        });
    }
}

fn chip(ui: &mut Ui, text: &str) -> NodeId {
    let b = ui.toggle_button(text);
    ui.add_class(b, "log-chip");
    b
}

/// A log line in fixed columns: time and thread quiet, the level as a coloured tag, the message in mono.
fn log_cell(ui: &mut Ui, l: &Line) -> NodeId {
    let head = l.head();
    let time = widgets::label(ui, if head { &l.time } else { "" }, &["log-time"]);
    let thread = widgets::label(ui, if head { &l.thread } else { "" }, &["log-thread"]);
    ui.set_min_width(time, 58.0);
    ui.set_pref_width(time, 58.0);
    ui.set_min_width(thread, 104.0);
    ui.set_pref_width(thread, 104.0);
    ui.set_max_width(thread, 104.0);
    ui.set_text_overrun(thread, Overrun::Clip);
    let tag = head && l.level != "INFO";
    let level = widgets::label(ui, if tag { &l.level } else { "" }, &["log-level"]);
    ui.add_class(level, &format!("log-level-{}", l.level.to_lowercase()));
    ui.set_shown(level, tag);
    ui.set_min_width(level, USE_PREF_SIZE);
    let message = widgets::label(ui, &l.message, &["log-msg"]);
    ui.add_class(message, if l.error() { "log-msg-error" } else if l.warn() { "log-msg-warn" } else { "log-msg-info" });
    ui.set_min_width(message, 0.0);
    let row = ui.hbox(10.0, &[time, thread, level, message]);
    ui.set_alignment(row, Pos::CenterLeft);
    let cell = ui.label("");
    ui.set_graphic(cell, Some(row));
    ui.add_class(cell, "log-cell");
    if head && l.error() {
        ui.add_class(cell, "log-cell-error");
    } else if head && l.warn() {
        ui.add_class(cell, "log-cell-warn");
    }
    ui.set_pref_width(cell, 0.0);
    cell
}

/// The log viewer on its own (`logViewer`); `source` may change - it starts over then.
pub fn log_viewer(ui: &mut Ui, source: Rc<dyn Fn() -> Option<PathBuf>>, counts: Rc<Cell<(usize, usize)>>) -> NodeId {
    let search = ui.text_field("");
    ui.set_prompt_text(search, "Search the log");
    ui.add_class(search, "log-search");
    ui.set_hgrow(search, Priority::Always);
    ui.set_max_width(search, 360.0);
    let all = chip(ui, "All");
    let warns = chip(ui, "Warnings");
    let errors = chip(ui, "Errors");
    let level = ui.toggle_group();
    for b in [all, warns, errors] {
        ui.set_toggle_group(b, level);
    }
    ui.set_selected(all, true);
    let follow = chip(ui, "Follow");
    ui.set_selected(follow, true);
    let gap = widgets::hspacer(ui);
    let copy = widgets::button(ui, "Copy", &["log-action"]);
    let glyph = icons::icon(ui, "copy", 13.0, Rgba::web("#d8d4d6"));
    ui.set_graphic(copy, Some(glyph));
    let folder = widgets::button(ui, "Open folder", &["log-action"]);
    let glyph = icons::icon(ui, "folder", 13.0, Rgba::web("#d8d4d6"));
    ui.set_graphic(folder, Some(glyph));
    let bar = ui.hbox(8.0, &[search, all, warns, errors, follow, gap, copy, folder]);
    ui.set_alignment(bar, Pos::CenterLeft);

    let shown: Rc<RefCell<Vec<Line>>> = Rc::default();
    let rows = shown.clone();
    let list = ui.list_view(Vec::new(), move |ui, i, _| {
        let line = rows.borrow().get(i).cloned();
        match line {
            Some(l) => log_cell(ui, &l),
            None => ui.label(""),
        }
    });
    ui.add_class(list, "log-list");
    ui.set_fixed_cell_size(list, 20.0);
    ui.set_focus_traversable(list, false);
    let empty = widgets::label(ui, "Waiting for the game's first lines", &["log-empty"]);
    ui.set_mouse_transparent(empty, true);
    let area = ui.stack(&[list, empty]);
    ui.set_vgrow(area, Priority::Always);
    let card = ui.vbox(10.0, &[bar, area]);
    ui.add_classes(card, &["card", "log-card"]);
    let viewer = Rc::new(Viewer {
        lines: RefCell::default(),
        next_id: Cell::new(0),
        shown,
        counts,
        list,
        empty,
        search,
        warns,
        errors,
        follow,
        tail: RefCell::new(Tail::default()),
        reading: Cell::new(false),
        source: source.clone(),
    });
    {
        let v = viewer.clone();
        ui.listen(search, Prop::Text, move |ui, _| v.refilter(ui));
    }
    for b in [all, warns, errors] {
        let v = viewer.clone();
        ui.on_action(b, move |ui, _| {
            // one is always picked
            ui.set_selected(b, true);
            v.refilter(ui);
        });
    }
    {
        let v = viewer.clone();
        ui.on_action(follow, move |ui, _| {
            let n = v.shown.borrow().len();
            if ui.is_selected(follow) && n > 0 {
                ui.scroll_to(list, n - 1);
            }
        });
    }
    {
        let v = viewer.clone();
        ui.on_action(copy, move |ui, _| {
            let mut text = String::new();
            for l in v.shown.borrow().iter() {
                if !l.time.is_empty() {
                    text.push_str(&format!("[{}] [{}/{}]: ", l.time, l.thread, l.level));
                }
                text.push_str(&l.message);
                text.push('\n');
            }
            ui.set_clipboard_text(&text);
            let (n, total) = (v.shown.borrow().len(), v.lines.borrow().len());
            let message = if n == total { "Log copied".to_string() } else { format!("{n} lines copied") };
            toasts::show(ui, copy, "check", "#5ad17a", &message);
        });
    }
    ui.on_action(folder, move |_, _| {
        if let Some(parent) = source().and_then(|f| f.parent().map(std::path::Path::to_path_buf)) {
            widgets::open_external(&parent.to_string_lossy());
        }
    });
    // scrolling up yourself stops following
    ui.add_event_filter(list, EventType::Scroll, move |ui, e| {
        if e.delta_y > 0.0 {
            ui.set_selected(follow, false);
        }
    });
    viewer.poll(ui);
    let v = viewer.clone();
    let timer = ui.timeline(vec![KeyFrame::new(700.0, vec![]).with_action(move |ui| v.poll(ui))]);
    ui.set_cycle_count(timer, INDEFINITE);
    ui.play(timer);
    ui.listen(card, Prop::Scene, move |ui, c| {
        if ui.window_of(c).is_some() {
            ui.play(timer);
        } else {
            ui.stop_animation(timer);
        }
    });
    card
}

fn mods_list(ui: &mut Ui, instance: &Instance) -> NodeId {
    let env = crate::app::app().env.clone();
    let list = ui.vbox(6.0, &[]);
    ui.set_padding(list, 2.0);
    let mods = installed_assets::load_all(&env, data::id_of(instance), Kind::Mod);
    let enabled: std::collections::HashSet<String> = std::fs::read_dir(env.mods_dir(data::id_of(instance)))
        .map(|d| d.flatten().map(|e| e.file_name().to_string_lossy().into_owned()).filter(|n| !n.ends_with(".disabled")).collect())
        .unwrap_or_default();
    let mut active: Vec<_> = mods.into_iter().filter(|m| m.filename.as_ref().is_some_and(|f| enabled.contains(f))).collect();
    active.sort_by_key(|m| m.title.clone().unwrap_or_default().to_lowercase());
    let head = widgets::label(ui, &if active.len() == 1 { "1 mod active".to_string() } else { format!("{} mods active", active.len()) }, &["run-mods-head"]);
    ui.add(list, head);
    if active.is_empty() {
        let empty = widgets::label(ui, "No mods from the browser are active in this profile.", &["log-empty"]);
        ui.add(list, empty);
    }
    for m in active {
        let name = widgets::label(ui, m.title.as_deref().unwrap_or(""), &["run-mod-name"]);
        let desc = widgets::label(ui, m.description.as_deref().unwrap_or(""), &["run-mod-desc"]);
        ui.set_max_width(desc, 700.0);
        let text = ui.vbox(2.0, &[name, desc]);
        ui.set_hgrow(text, Priority::Always);
        let version = widgets::label(ui, m.version_number.as_deref().unwrap_or(""), &["run-mod-version"]);
        let row = ui.hbox(12.0, &[text, version]);
        ui.add_class(row, "run-mod-row");
        ui.set_alignment(row, Pos::CenterLeft);
        ui.add(list, row);
    }
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.add_classes(scroll, &["card", "log-card", "run-mods"]);
    scroll
}

fn stat(ui: &mut Ui, icon: &str, label: &str, value: NodeId, extra: Option<&str>) -> NodeId {
    let glyph = icons::icon(ui, icon, 11.0, Rgba::web("#8e8890"));
    let l = widgets::label(ui, label, &["run-stat-label"]);
    let cap = ui.hbox(6.0, &[glyph, l]);
    ui.set_alignment(cap, Pos::CenterLeft);
    ui.add_class(value, "run-stat-value");
    ui.set_max_width(value, 260.0);
    let boxed = ui.vbox(3.0, &[cap, value]);
    ui.add_class(boxed, "run-stat");
    if let Some(extra) = extra {
        ui.add_class(boxed, extra);
    }
    ui.set_hgrow(boxed, Priority::Sometimes);
    boxed
}

/// `RunningInstanceView.build`.
pub fn build(ui: &mut Ui, running: Arc<RunningInstance>, on_back: Rc<dyn Fn(&mut Ui)>, on_stopped: Rc<dyn Fn(&mut Ui)>) -> NodeId {
    let counts: Rc<Cell<(usize, usize)>> = Rc::default();
    let back = kit::back_button(ui, "", Some(on_back));
    let title = widgets::label(ui, data::name_of(&running.instance), &["run-title"]);
    let dot = widgets::region(ui, &["run-dot"]);
    let state = widgets::label(ui, "Running", &["run-state"]);
    let started = chrono::Local.timestamp_millis_opt(running.started_at_epoch_millis).single().map_or_else(String::new, |t| t.format("%H:%M").to_string());
    let uptime = widgets::label(ui, "", &["run-sub"]);
    let status = ui.hbox(8.0, &[dot, state, uptime]);
    ui.set_alignment(status, Pos::CenterLeft);
    let titles = ui.vbox(4.0, &[title, status]);
    let spacer = widgets::hspacer(ui);
    let stop = widgets::button(ui, "Stop game", &["run-stop"]);
    let glyph = icons::icon(ui, "stop", 13.0, Rgba::web("#ff6b6b"));
    ui.set_graphic(stop, Some(glyph));
    {
        let running = running.clone();
        ui.on_action(stop, move |ui, _| {
            running.stop();
            ui.set_disable(stop, true);
            ui.set_text(stop, "Stopping");
            ui.set_text(state, "Stopping");
            ui.add_class(dot, "run-dot-stopping");
            on_stopped(ui);
        });
    }
    let top = ui.hbox(14.0, &[back, titles, spacer, stop]);
    ui.set_alignment(top, Pos::CenterLeft);
    let target = running.server_address.clone().unwrap_or_else(|| "Singleplayer".into());
    let target_value = ui.label(&target);
    let mc = ui.label(&format!("{} \u{b7} Fabric", data::version_of(&running.instance)));
    let started_value = ui.label(&started);
    let warn_value = ui.label("0");
    let error_value = ui.label("0");
    let s1 = stat(ui, "server", if running.server_address.is_some() { "SERVER" } else { "PLAYING" }, target_value, None);
    let s2 = stat(ui, "layers", "MINECRAFT", mc, None);
    let s3 = stat(ui, "clock", "STARTED", started_value, None);
    let s4 = stat(ui, "warning", "WARNINGS", warn_value, Some("run-stat-warn"));
    let s5 = stat(ui, "warning", "ERRORS", error_value, Some("run-stat-error"));
    let stats = ui.hbox(10.0, &[s1, s2, s3, s4, s5]);
    let head = ui.vbox(14.0, &[top, stats]);
    ui.add_classes(head, &["card", "run-head"]);

    let tick: Rc<dyn Fn(&mut Ui)> = {
        let (running, counts) = (running.clone(), counts.clone());
        Rc::new(move |ui| {
            let secs = ((velo_net::auth::session::now_millis() - running.started_at_epoch_millis) / 1000).max(0);
            let text = if secs >= 3600 {
                format!("{} h {} min", secs / 3600, (secs % 3600) / 60)
            } else if secs >= 60 {
                format!("{} min {} s", secs / 60, secs % 60)
            } else {
                format!("{secs} s")
            };
            ui.set_text(uptime, &format!("for {text}"));
            if !running.is_alive() && ui.get_text(state) != "Closed" {
                ui.set_text(state, "Closed");
                ui.add_class(dot, "run-dot-off");
                ui.set_disable(stop, true);
                ui.set_text(stop, "Closed");
            }
            let (w, e) = counts.get();
            ui.set_text(warn_value, &w.to_string());
            ui.set_text(error_value, &e.to_string());
        })
    };
    tick(ui);

    let logs_tab = widgets::button(ui, "Logs", &["segmented-button", "run-seg-button"]);
    let mods_tab = widgets::button(ui, "Mods", &["segmented-button", "run-seg-button"]);
    let seg = ui.hbox(4.0, &[logs_tab, mods_tab]);
    ui.add_class(seg, "run-seg");
    ui.set_max_width(seg, USE_PREF_SIZE);
    let body = ui.stack(&[]);
    ui.set_vgrow(body, Priority::Always);
    let log_file = running.log_file.clone();
    let logs = log_viewer(ui, Rc::new(move || Some(log_file.clone())), counts.clone());
    let mods: Rc<Cell<Option<NodeId>>> = Rc::default();
    let show_logs = move |ui: &mut Ui| {
        ui.add_class(logs_tab, "segmented-button-active");
        ui.remove_class(mods_tab, "segmented-button-active");
        ui.set_children(body, &[logs]);
    };
    ui.on_action(logs_tab, move |ui, _| {
        let switched = !ui.has_class(logs_tab, "segmented-button-active");
        show_logs(ui);
        if switched {
            crate::shell::motion::swap(ui, &[logs], -1);
        }
    });
    {
        let instance = running.instance.clone();
        ui.on_action(mods_tab, move |ui, _| {
            let switched = !ui.has_class(mods_tab, "segmented-button-active");
            ui.add_class(mods_tab, "segmented-button-active");
            ui.remove_class(logs_tab, "segmented-button-active");
            let view = match mods.get() {
                Some(v) => v,
                None => {
                    let v = mods_list(ui, &instance);
                    mods.set(Some(v));
                    v
                }
            };
            ui.set_children(body, &[view]);
            if switched {
                crate::shell::motion::swap(ui, &[view], 1);
            }
        });
    }
    show_logs(ui);
    let root = ui.vbox(14.0, &[head, seg, body]);
    ui.add_class(root, "run-page");
    let clock = ui.timeline(vec![KeyFrame::new(1000.0, vec![]).with_action(move |ui| tick(ui))]);
    ui.set_cycle_count(clock, INDEFINITE);
    ui.play(clock);
    ui.listen(root, Prop::Scene, move |ui, r| {
        if ui.window_of(r).is_some() {
            ui.play(clock);
        } else {
            ui.stop_animation(clock);
        }
    });
    root
}
