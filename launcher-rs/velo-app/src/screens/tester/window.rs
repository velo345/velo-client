//! `ui/TesterWindow`: the frame (nav rail + page area), the test plan and the logs page.
//! Pages: Test plan, Report a bug / idea (`report`), My reports, Known issues, Results (owner) (`lists`), Logs.

use super::{lists, report, str_of};
use crate::app::{app, App};
use crate::screens::running_instance;
use crate::widgets;
use serde_json::Value;
use std::cell::{Cell, RefCell};
use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::rc::Rc;
use velo_ui::icons;
use velo_ui::prelude::*;

const LOG_TAIL: u64 = 1_500_000;

#[derive(Default)]
struct State {
    win: Option<WindowId>,
    content: Option<NodeId>,
    nav: Vec<(&'static str, NodeId)>,
    owner: bool,
    /// The launcher's theme variables, for the pages and the report dialog.
    theme: String,
}

thread_local! {
    static STATE: RefCell<State> = RefCell::default();
    /// Test items opened by a click (the rest stay one compact row).
    static EXPANDED: RefCell<HashSet<String>> = RefCell::default();
}

fn with<R>(f: impl FnOnce(&mut State) -> R) -> R {
    STATE.with(|s| f(&mut s.borrow_mut()))
}

pub fn theme() -> String {
    with(|s| s.theme.clone())
}

/// Opens (or shows) the window behind the launcher's own.
pub fn open(app_: &Rc<App>, ui: &mut Ui) {
    super::mark_opened(app_, ui);
    let theme = ui.style(app_.shell().layers);
    with(|s| s.theme = theme.clone());
    if let Some(win) = with(|s| s.win) {
        ui.window_request(win, WindowRequest::Show);
        return;
    }
    let version = crate::VERSION;
    let brand = widgets::label(ui, "Velo Tester", &["tw-brand"]);
    let build = widgets::label(ui, &format!("BUILD {version}"), &["tw-build"]);
    let head = ui.vbox(3.0, &[brand, build]);
    ui.set_padding(head, (2.0, 10.0, 18.0, 10.0));
    let nav = ui.vbox(4.0, &[head]);
    ui.add_class(nav, "tw-nav");
    ui.set_pref_width(nav, 214.0);
    let mut buttons = Vec::new();
    for (key, text, icon) in [
        ("plan", "Test plan", "check"),
        ("report", "Report a bug / idea", "bug"),
        ("mine", "My reports", "message"),
        ("known", "Known issues", "list"),
        ("logs", "Logs", "terminal"),
        ("results", "Results (owner)", "chart"),
    ] {
        let b = ui.button(text);
        ui.set_max_width(b, f64::MAX);
        ui.set_alignment(b, Pos::CenterLeft);
        ui.set_classes(b, &["button", "tw-nav-item"]);
        let glyph = icons::icon(ui, icon, 15.0, Rgba::web("#C9C2C4"));
        ui.set_graphic(b, Some(glyph));
        ui.set_graphic_text_gap(b, 11.0);
        ui.on_action(b, move |ui, _| show(ui, key));
        if key == "results" {
            ui.set_shown(b, false);
        }
        ui.add(nav, b);
        buttons.push((key, b));
    }
    let content = ui.stack(&[]);
    ui.set_padding(content, (22.0, 26.0, 22.0, 26.0));
    let root = ui.border_pane();
    ui.set_style(root, &theme);
    ui.add_class(root, "tw-root");
    ui.set_left(root, Some(nav));
    ui.set_center(root, Some(content));
    let spec = WindowSpec { title: "Velo Client Tester - Testing".into(), width: 1120.0, height: 800.0, min_width: 860.0, min_height: 600.0, ..Default::default() };
    let win = ui.create_window(spec, root);
    crate::shell::tester_logging::watch(ui, win);
    // closing only hides it: the launcher shows the same window again
    ui.set_on_close_request(win, move |ui| {
        ui.window_request(win, WindowRequest::Hide);
        false
    });
    with(|s| {
        s.win = Some(win);
        s.content = Some(content);
        s.nav = buttons;
    });
    velo_core::log::info("[tester] Tester window opened");
    // the launcher's own window comes back to the front: only after the new one is on screen, which is when it takes
    // the focus (a request made now comes too early)
    let main = app_.shell().win;
    for delay in [250.0, 900.0] {
        let later = ui.pause_transition(delay);
        ui.set_on_finished(later, move |ui| ui.window_request(main, WindowRequest::RequestFocus));
        ui.play(later);
    }
    show(ui, "plan");
    let tester = app().net.tester.clone();
    widgets::background(
        ui,
        move || tester.me().ok().is_some_and(|me| me.get("owner").and_then(Value::as_bool).unwrap_or(false)),
        |ui, owner| {
            with(|s| s.owner = owner);
            if owner {
                let button = with(|s| s.nav.iter().find(|(k, _)| *k == "results").map(|(_, b)| *b));
                if let Some(b) = button.filter(|b| ui.exists(*b)) {
                    ui.set_shown(b, true);
                }
            }
        },
    );
}

pub fn to_front(ui: &mut Ui) {
    if let Some(win) = with(|s| s.win) {
        ui.window_request(win, WindowRequest::Show);
        ui.window_request(win, WindowRequest::RequestFocus);
    }
}

pub fn window() -> Option<WindowId> {
    with(|s| s.win)
}

pub fn show(ui: &mut Ui, key: &str) {
    velo_core::log::info(format!("[tester] page {key}"));
    let (content, nav) = with(|s| (s.content, s.nav.clone()));
    let Some(content) = content else { return };
    for (k, b) in &nav {
        ui.remove_class(*b, "tw-nav-active");
        if *k == key {
            ui.add_class(*b, "tw-nav-active");
        }
    }
    let page = match key {
        "report" => report::page(ui, None, Rc::new(|ui| show(ui, "mine"))),
        "mine" => lists::mine_page(ui),
        "known" => lists::known_page(ui),
        "logs" => logs_page(ui),
        "results" => lists::results_page(ui),
        _ => plan_page(ui),
    };
    ui.rebuild(content, &[page]);
}

pub fn title(ui: &mut Ui, text: &str) -> NodeId {
    widgets::label(ui, text, &["tw-title"])
}

pub fn muted(ui: &mut Ui, text: &str) -> NodeId {
    let l = ui.label(text);
    ui.set_wrap_text(l, true);
    ui.set_style(l, "-fx-text-fill: -velo-text-2; -fx-font-size: 13px;");
    l
}

pub fn card(ui: &mut Ui) -> NodeId {
    let c = ui.vbox(8.0, &[]);
    ui.add_class(c, "tw-card");
    c
}

pub fn button(ui: &mut Ui, text: &str, primary: bool) -> NodeId {
    widgets::button(ui, text, &[if primary { "primary-button" } else { "ghost-button" }])
}

pub fn scroll(ui: &mut Ui, node: NodeId) -> NodeId {
    let sp = ui.scroll_pane(Some(node));
    ui.set_fit_to_width(sp, true);
    ui.set_style(sp, "-fx-background-color: transparent; -fx-background: transparent;");
    sp
}

// ------------------------------------------------------------------ test plan

fn plan_page(ui: &mut Ui) -> NodeId {
    let heading = title(ui, "Test plan");
    let loading = muted(ui, "Loading this build's test plan...");
    let page = ui.vbox(14.0, &[heading, loading]);
    let tester = app().net.tester.clone();
    widgets::background(
        ui,
        move || {
            let me = tester.me().map_err(|e| e.message)?;
            let builds = tester.builds().map_err(|e| e.message)?;
            Ok::<_, String>((me, builds))
        },
        move |ui, result| {
            if !ui.exists(page) {
                return;
            }
            let preview = app().env.root.join("tester-plan-preview.json").is_file();
            match result {
                Ok((me, builds)) => render_plan(ui, page, &me, &builds),
                // the local preview works offline too
                Err(_) if preview => render_plan(ui, page, &Value::Null, &Value::Array(vec![])),
                Err(message) => {
                    let (h, m) = (title(ui, "Test plan"), muted(ui, &format!("Couldn't load the test plan: {message}")));
                    ui.rebuild(page, &[h, m]);
                }
            }
        },
    );
    scroll(ui, page)
}

fn render_plan(ui: &mut Ui, page: NodeId, me: &Value, builds: &Value) {
    let heading = title(ui, "Test plan");
    ui.rebuild(page, &[heading]);
    let version = crate::VERSION;
    let mut build: Option<Value> = None;
    for b in builds.as_array().into_iter().flatten() {
        if build.is_none() || str_of(b, "version") == version {
            build = Some(b.clone());
            if str_of(b, "version") == version {
                break;
            }
        }
    }
    // preview of the next build's plan (owner's machine only): <data folder>/tester-plan-preview.json
    let preview = app().env.root.join("tester-plan-preview.json");
    if preview.is_file() {
        match std::fs::read_to_string(&preview).ok().and_then(|t| serde_json::from_str::<Value>(&t).ok()).filter(Value::is_object) {
            Some(notes) => {
                let v = if notes.get("version").is_some() { str_of(&notes, "version") } else { "next".to_string() };
                build = Some(serde_json::json!({ "version": v, "notes": notes }));
                let tag = widgets::label(ui, &format!("PREVIEW - from {} on this PC only", preview.file_name().unwrap_or_default().to_string_lossy()), &["tw-next"]);
                ui.add(page, tag);
            }
            None => velo_core::log::warn("[tester] plan preview unreadable"),
        }
    }
    let Some(build) = build.filter(|b| b.get("notes").is_some_and(|n| !n.is_null())) else {
        let m = muted(ui, "No test plan for this build yet.");
        ui.add(page, m);
        return;
    };
    let version = str_of(&build, "version");
    let notes = build["notes"].clone();
    let feedback = answers(me, &version);
    if notes.get("title").is_some() {
        let headline = widgets::label(ui, &str_of(&notes, "title"), &["tw-headline"]);
        ui.add(page, headline);
    }
    let items: Rc<Vec<Value>> = Rc::new(notes.get("test").and_then(Value::as_array).cloned().unwrap_or_default());
    // progress: a bar and what was answered how
    let progress_card = card(ui);
    ui.add_class(progress_card, "tw-progress-card");
    let progress = widgets::label(ui, "", &["tw-progress-text"]);
    let counts = widgets::label(ui, "", &["tw-progress-counts"]);
    let grow = ui.region();
    ui.set_hgrow(grow, Priority::Always);
    let progress_head = ui.hbox(10.0, &[progress, grow, counts]);
    ui.set_alignment(progress_head, Pos::CenterLeft);
    let track = ui.stack(&[]);
    ui.add_class(track, "tw-track");
    let fill = ui.region();
    ui.add_class(fill, "tw-track-fill");
    ui.set_child_alignment(fill, Pos::CenterLeft);
    ui.add(track, fill);
    ui.add_all(progress_card, &[progress_head, track]);
    ui.add(page, progress_card);
    let share = Rc::new(Cell::new(0.0f64));
    {
        let share = share.clone();
        let apply = move |ui: &mut Ui| {
            let w = ui.width(track) * share.get();
            ui.set_max_width(fill, w);
            ui.set_min_width(fill, w);
        };
        ui.listen(track, Prop::Width, move |ui, _| apply(ui));
    }
    let list = ui.vbox(10.0, &[]);
    ui.add(page, list);
    let states: Rc<RefCell<Vec<Option<String>>>> = Rc::new(RefCell::new(
        items
            .iter()
            .map(|item| feedback.get(&str_of(item, "id")).and_then(|f| f.get("state")).and_then(Value::as_str).map(str::to_string))
            .collect(),
    ));
    let reopened: Rc<RefCell<HashSet<usize>>> = Rc::default();
    let redraw: Rc<RefCell<Option<Rc<dyn Fn(&mut Ui)>>>> = Rc::default();
    let run = {
        let (items, states, reopened, redraw, share) = (items.clone(), states.clone(), reopened.clone(), redraw.clone(), share.clone());
        move |ui: &mut Ui| {
            let again: Rc<dyn Fn(&mut Ui)> = redraw.borrow().clone().expect("set below");
            let st = states.borrow().clone();
            let (mut done, mut works, mut broken, mut skipped) = (0, 0, 0, 0);
            let mut current: Option<usize> = None;
            for (i, s) in st.iter().enumerate() {
                match s.as_deref() {
                    Some(s) => {
                        done += 1;
                        works += usize::from(s == "works");
                        broken += usize::from(s == "broken");
                        skipped += usize::from(s == "skip");
                    }
                    None if current.is_none() => current = Some(i),
                    None => {}
                }
            }
            let all_done = current.is_none() && !items.is_empty();
            ui.set_text(progress, &format!("{done} of {} checked{}", items.len(), if all_done { " - all done, thank you!" } else { "" }));
            ui.set_text(counts, &format!("{works} work  \u{b7}  {broken} broken  \u{b7}  {skipped} skipped"));
            share.set(if items.is_empty() { 0.0 } else { f64::from(done) / items.len() as f64 });
            let w = ui.width(track) * share.get();
            ui.set_max_width(fill, w);
            ui.set_min_width(fill, w);
            let mut nodes = Vec::new();
            let mut last_group: Option<String> = None;
            for (i, item) in items.iter().enumerate() {
                let group = item.get("group").and_then(Value::as_str).map(str::to_string);
                if let Some(group) = group.as_ref().filter(|g| last_group.as_ref() != Some(*g)) {
                    let in_group = items.iter().filter(|o| o.get("group").and_then(Value::as_str) == Some(group)).count();
                    let done_in_group = items.iter().enumerate().filter(|(k, o)| o.get("group").and_then(Value::as_str) == Some(group) && st[*k].is_some()).count();
                    let g = widgets::label(ui, &group.to_uppercase(), &["tw-group"]);
                    let gc = widgets::label(ui, &format!("{done_in_group} / {in_group}"), &["tw-group-count"]);
                    let gh = ui.hbox(10.0, &[g, gc]);
                    ui.set_alignment(gh, Pos::CenterLeft);
                    ui.set_padding(gh, (if nodes.is_empty() { 2.0 } else { 14.0 }, 0.0, 0.0, 2.0));
                    nodes.push(gh);
                    last_group = Some(group.clone());
                }
                nodes.push(test_card(ui, &version, item, i, &states, current == Some(i), &reopened, again.clone()));
            }
            ui.rebuild(list, &nodes);
        }
    };
    *redraw.borrow_mut() = Some(Rc::new(run));
    let run = redraw.borrow().clone().expect("just set");
    run(ui);
}

/// What this tester answered for `version`'s test plan, including answers from earlier builds of the same release
/// (1.6.0.1 -> 1.6.0.2): a new build adds points to the list, the ones already answered stay answered.
fn answers(me: &Value, version: &str) -> serde_json::Map<String, Value> {
    let mut all = serde_json::Map::new();
    let Some(mine) = me.get("mine").and_then(Value::as_object) else { return all };
    let dot = version.rfind('.');
    let release = match dot {
        Some(d) if d > 0 => &version[..=d],
        _ => version,
    };
    let number_of = |v: &str| -> Option<i64> {
        let rest = v.strip_prefix(release)?;
        (!rest.is_empty() && rest.len() <= 4 && rest.bytes().all(|b| b.is_ascii_digit())).then(|| rest.parse().unwrap_or(0))
    };
    let mut builds: std::collections::BTreeMap<i64, serde_json::Map<String, Value>> = Default::default();
    for (other, stat) in mine {
        let Some(number) = number_of(other) else { continue };
        if other == version || dot.is_some_and(|d| d > 0) && number < number_of(version).unwrap_or(0) {
            if let Some(f) = stat.get("feedback").and_then(Value::as_object) {
                builds.insert(number, f.clone());
            }
        }
    }
    // oldest first: a newer answer wins
    for feedback in builds.into_values() {
        all.extend(feedback);
    }
    all
}

#[allow(clippy::too_many_arguments)]
fn test_card(
    ui: &mut Ui,
    version: &str,
    item: &Value,
    index: usize,
    states: &Rc<RefCell<Vec<Option<String>>>>,
    current: bool,
    reopened: &Rc<RefCell<HashSet<usize>>>,
    redraw: Rc<dyn Fn(&mut Ui)>,
) -> NodeId {
    let c = card(ui);
    ui.add_class(c, "tw-test");
    let id = str_of(item, "id");
    let title_text = if item.get("title").is_some() { str_of(item, "title") } else { id.clone() };
    let state = states.borrow()[index].clone();
    let reopen = reopened.borrow().contains(&index);
    let open = state.is_none() || reopen;
    // less to read: only the next item (or one you clicked) shows its instructions and buttons
    let expanded = open && (current || reopen || EXPANDED.with(|e| e.borrow().contains(&id)));
    if open && !expanded {
        ui.add_class(c, "tw-test-closed");
        let (id, redraw) = (id.clone(), redraw.clone());
        ui.on_mouse_clicked(c, move |ui, _| {
            EXPANDED.with(|e| e.borrow_mut().insert(id.clone()));
            redraw(ui);
        });
    }
    if current {
        ui.add_class(c, "tw-test-current");
    }
    if !open {
        ui.add_class(c, "tw-test-done");
    }
    let number = widgets::label(ui, &(index + 1).to_string(), &["tw-number"]);
    if let Some(s) = &state {
        ui.add_class(number, &format!("tw-number-{s}"));
    }
    let t = widgets::label(ui, &title_text, &["tw-test-title"]);
    let head = ui.hbox(12.0, &[number, t]);
    ui.set_alignment(head, Pos::CenterLeft);
    let grow = ui.region();
    ui.set_hgrow(grow, Priority::Always);
    ui.add(head, grow);
    if let Some(s) = &state {
        let text = match s.as_str() {
            "works" => "WORKS",
            "broken" => "BROKEN",
            _ => "SKIPPED",
        };
        let chip = widgets::label(ui, text, &["tw-state", &format!("tw-state-{s}")]);
        ui.add(head, chip);
        if !open {
            let change = ui.button("Change");
            ui.set_classes(change, &["button", "tw-link"]);
            let (reopened, redraw) = (reopened.clone(), redraw.clone());
            ui.on_action(change, move |ui, _| {
                reopened.borrow_mut().insert(index);
                redraw(ui);
            });
            ui.add(head, change);
        }
    } else if current {
        let next = widgets::label(ui, "NEXT UP", &["tw-next"]);
        ui.add(head, next);
    }
    ui.add(c, head);
    if expanded {
        let body = ui.vbox(10.0, &[]);
        ui.set_padding(body, (0.0, 0.0, 0.0, 40.0));
        if item.get("how").is_some() {
            let how = widgets::label(ui, &str_of(item, "how"), &["tw-how"]);
            ui.set_wrap_text(how, true);
            ui.add(body, how);
        }
        let answer_button = |ui: &mut Ui, text: &str, kind: &str| {
            let b = ui.button(text);
            ui.set_classes(b, &["button", "tw-answer", &format!("tw-answer-{kind}")]);
            b
        };
        let works = answer_button(ui, "Works", "works");
        let broken = answer_button(ui, "Broken", "broken");
        let skip = answer_button(ui, "Skip", "skip");
        for (button, state) in [(works, "works"), (skip, "skip")] {
            let (version, id, title_text, states, reopened, redraw) =
                (version.to_string(), id.clone(), title_text.clone(), states.clone(), reopened.clone(), redraw.clone());
            ui.on_action(button, move |ui, _| {
                reopened.borrow_mut().remove(&index);
                answer(&version, &id, &title_text, state, index, &states);
                redraw(ui);
            });
        }
        {
            let (id, title_text, states, reopened, redraw) = (id.clone(), title_text.clone(), states.clone(), reopened.clone(), redraw.clone());
            ui.on_action(broken, move |ui, _| {
                velo_core::log::info(format!("[tester] test item {id}: broken - report opened"));
                let (states, reopened, redraw) = (states.clone(), reopened.clone(), redraw.clone());
                report::open_dialog(
                    ui,
                    &id,
                    &title_text,
                    Some(Rc::new(move |ui| {
                        reopened.borrow_mut().remove(&index);
                        states.borrow_mut()[index] = Some("broken".into());
                        redraw(ui);
                    })),
                );
            });
        }
        let buttons = ui.hbox(8.0, &[works, broken, skip]);
        ui.set_alignment(buttons, Pos::CenterLeft);
        ui.add_all(body, &[buttons]);
        ui.add(c, body);
    }
    c
}

fn answer(version: &str, id: &str, title: &str, state: &str, index: usize, states: &Rc<RefCell<Vec<Option<String>>>>) {
    velo_core::log::info(format!("[tester] test item {id} ({title}): {state}"));
    let mut event = velo_net::social::TesterApi::event_of("feedback", version);
    event["item"] = id.into();
    event["state"] = state.into();
    app().net.tester.event(event);
    states.borrow_mut()[index] = Some(state.to_string());
}

// ------------------------------------------------------------------ logs

pub fn launcher_log() -> PathBuf {
    app().env.app_dir().join("logs").join("launcher.log")
}

/// The newest game log among all profiles.
pub fn game_log() -> Option<PathBuf> {
    let env = &app().env;
    crate::data::instances(env)
        .iter()
        .map(|i| velo_core::instance::paths::logs_dir(env, crate::data::id_of(i)).join("latest.log"))
        .filter(|p| p.is_file())
        .filter_map(|p| Some((std::fs::metadata(&p).ok()?.modified().ok()?, p)))
        .max_by_key(|(t, _)| *t)
        .map(|(_, p)| p)
}

/// The last `LOG_TAIL` bytes of a log file ("" when there's none).
pub fn tail(file: Option<&Path>) -> String {
    use std::io::{Read, Seek, SeekFrom};
    let Some(file) = file.filter(|f| f.is_file()) else { return String::new() };
    let read = || -> std::io::Result<String> {
        let mut f = std::fs::File::open(file)?;
        let len = f.metadata()?.len();
        let from = len.saturating_sub(LOG_TAIL);
        f.seek(SeekFrom::Start(from))?;
        let mut bytes = Vec::new();
        f.read_to_end(&mut bytes)?;
        Ok(format!("{}{}", if from > 0 { "[... earlier lines cut ...]\n" } else { "" }, String::from_utf8_lossy(&bytes)))
    };
    read().unwrap_or_else(|e| format!("(couldn't read {}: {e})", file.display()))
}

fn logs_page(ui: &mut Ui) -> NodeId {
    let heading = title(ui, "Logs");
    let which = Rc::new(RefCell::new("launcher"));
    let source: Rc<dyn Fn() -> Option<PathBuf>> = {
        let which = which.clone();
        Rc::new(move || match *which.borrow() {
            "game" => game_log(),
            "update" => Some(app().updater.log_file()),
            _ => Some(launcher_log()),
        })
    };
    let launcher = ui.button("Launcher");
    let game = ui.button("Game");
    let update = ui.button("Updater");
    let tabs = [launcher, game, update];
    let seg = ui.hbox(4.0, &[]);
    ui.add_class(seg, "run-seg");
    ui.set_max_width(seg, USE_PREF_SIZE);
    for b in tabs {
        ui.add_classes(b, &["segmented-button", "run-seg-button"]);
        let (which, tabs) = (which.clone(), tabs);
        ui.on_action(b, move |ui, _| {
            *which.borrow_mut() = if b == game { "game" } else if b == update { "update" } else { "launcher" };
            for x in tabs {
                ui.remove_class(x, "segmented-button-active");
            }
            ui.add_class(b, "segmented-button-active");
            velo_core::log::info(format!("[tester] logs: {}", which.borrow()));
        });
    }
    ui.add_class(launcher, "segmented-button-active");
    ui.add_all(seg, &tabs);
    let export = ui.button("Export");
    {
        let (which, source) = (which.clone(), source.clone());
        ui.on_action(export, move |ui, _| {
            let name = format!("velo-{}-{}.log", which.borrow(), crate::VERSION);
            let chooser = FileChooser::new("").initial_file_name(&name);
            let source = source.clone();
            ui.show_save_dialog(chooser, move |_, target| {
                let Some(target) = target else { return };
                let text = velo_system::update_reports::redact_secrets(&tail(source().as_deref()));
                match std::fs::write(&target, text) {
                    Ok(()) => velo_core::log::info(format!("[tester] logs exported to {}", target.display())),
                    Err(e) => velo_core::log::warn(format!("[tester] export failed: {e}")),
                }
            });
        });
    }
    let grow = ui.region();
    ui.set_hgrow(grow, Priority::Always);
    ui.set_classes(export, &["button", "log-action"]);
    let bar = ui.hbox(8.0, &[seg, grow, export]);
    ui.set_alignment(bar, Pos::CenterLeft);
    let viewer = running_instance::log_viewer(ui, source, Rc::default());
    ui.set_vgrow(viewer, Priority::Always);
    let page = ui.vbox(12.0, &[heading, bar, viewer]);
    page
}

// ------------------------------------------------------------------ what the report form needs from the app

/// The Minecraft version of the profile played last (for the report's Minecraft field).
pub fn last_minecraft() -> Option<String> {
    let env = &app().env;
    let last = crate::data::quick_launch(env).into_iter().max_by_key(|e| e.last_launched_epoch_millis)?;
    crate::data::instances(env).iter().find(|i| Some(crate::data::id_of(i)) == last.instance_id.as_deref()).map(|i| crate::data::version_of(i).to_string())
}

/// The newest profile's velo-clips folder (where the game saves clips).
pub fn clips_folder() -> Option<PathBuf> {
    let dirs = std::fs::read_dir(app().env.root.join("instances")).ok()?;
    dirs.flatten()
        .map(|d| d.path().join("velo-clips"))
        .filter(|d| d.is_dir())
        .max_by_key(|d| std::fs::metadata(d).and_then(|m| m.modified()).ok())
}
