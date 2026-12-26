//! `ui/DoctorPanel` and `ui/DoctorDialog`: the Doctor's findings with their fixes, in the profile section, in the crash
//! dialog and before a start.

use crate::shell::toasts;
use crate::{data, widgets};
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use std::sync::Arc;
use velo_core::instance::Instance;
use velo_doctor::context::Context;
use velo_doctor::diagnosis::{Diagnosis, Fix, Issue, Severity};
use velo_doctor::doctor::{self, Chosen};
use velo_ui::prelude::*;
use velo_ui::value::Paint;

#[derive(Clone, Copy, PartialEq)]
pub enum Mode {
    /// The profile's Doctor section: re-checks by itself whenever mods or packs change.
    Profile,
    /// Right after a crash, inside the crash dialog.
    Crash,
    /// Before starting, when something would crash the game.
    Prelaunch,
}

/// `DoctorPanel.Host`.
#[derive(Clone)]
pub struct Host {
    /// Fixes went in; true = it was "Fix all". The crash / pre-launch views start the game again.
    pub fixed: Rc<dyn Fn(&mut Ui, bool)>,
    /// "Send a bug report".
    pub report: Rc<dyn Fn(&mut Ui, &Diagnosis)>,
    /// Every new result (first check, after fixes, live re-checks).
    pub shown: Rc<dyn Fn(&mut Ui, &Diagnosis)>,
}

impl Default for Host {
    fn default() -> Host {
        Host { fixed: Rc::new(|_, _| {}), report: Rc::new(|_, _| {}), shown: Rc::new(|_, _| {}) }
    }
}

pub type Diagnose = Arc<dyn Fn() -> Result<Diagnosis, String> + Send + Sync>;

struct Inner {
    instance: Instance,
    mode: Mode,
    diagnose: Diagnose,
    host: Host,
    root: NodeId,
    cards: NodeId,
    ring: NodeId,
    headline: NodeId,
    subline: NodeId,
    fix_all: NodeId,
    header_buttons: NodeId,
    current: RefCell<Option<Diagnosis>>,
    busy: Cell<bool>,
    spin: Cell<Option<AnimationId>>,
}

#[derive(Clone)]
pub struct DoctorPanel(Rc<Inner>);

/// `Doctor.check(instance)` for a worker thread.
pub fn check_of(instance: &Instance) -> Diagnose {
    let env = crate::app::app().env.clone();
    let instance = instance.clone();
    Arc::new(move || doctor::check(&Context::new(env.clone()), &instance).map_err(|e| e.to_string()))
}

fn context() -> Context {
    Context::new(crate::app::app().env.clone())
}

fn label(ui: &mut Ui, text: &str, style: &str) -> NodeId {
    widgets::label(ui, text, &[style])
}

fn track(ui: &mut Ui) -> NodeId {
    let track = ui.circle(22.0);
    ui.set_shape_fill(track, None);
    ui.set_stroke(track, Some(Paint::Color(Rgba::web_a("#ffffff", 0.08))));
    ui.set_stroke_width(track, 4.0);
    track
}

fn ring_arc(ui: &mut Ui, color: Rgba, length: f64) -> NodeId {
    let arc = ui.shape(Geometry::Arc { cx: 0.0, cy: 0.0, rx: 22.0, ry: 22.0, start: 90.0, length, kind: ArcType::Open });
    ui.set_shape_fill(arc, None);
    ui.set_stroke(arc, Some(Paint::Color(color)));
    ui.set_stroke_width(arc, 4.0);
    ui.set_stroke_line_cap(arc, LineCap::Round);
    arc
}

impl DoctorPanel {
    /// Builds the panel; with `ready` it shows that, else it runs the first check in the background.
    pub fn create(ui: &mut Ui, instance: &Instance, mode: Mode, ready: Option<Diagnosis>, diagnose: Diagnose, host: Host) -> DoctorPanel {
        let headline = label(ui, "", "doctor-headline");
        let subline = label(ui, "", "doctor-subline");
        ui.set_wrap_text(subline, true);
        let titles = ui.vbox(3.0, &[headline, subline]);
        ui.set_hgrow(titles, Priority::Always);
        let fix_all = widgets::button(ui, "", &["primary-button", "doctor-fix-all"]);
        let zap = icons::icon_width(ui, "zap", 14.0, Rgba::WHITE, 2.2);
        ui.set_graphic(fix_all, Some(zap));
        let header_buttons = ui.hbox(8.0, &[]);
        ui.set_alignment(header_buttons, Pos::CenterRight);
        let recheck = (mode == Mode::Profile).then(|| {
            let recheck = ui.button("Check again");
            let glyph = icons::icon_width(ui, "refresh", 13.0, Rgba::web("#E4E4E8"), 2.2);
            ui.set_graphic(recheck, Some(glyph));
            ui.add(header_buttons, recheck);
            recheck
        });
        ui.add(header_buttons, fix_all);
        let ring = ui.stack(&[]);
        ui.set_min_size(ring, 56.0, 56.0);
        ui.set_max_size(ring, 56.0, 56.0);
        let header = ui.hbox(16.0, &[ring, titles, header_buttons]);
        ui.set_alignment(header, Pos::CenterLeft);
        ui.add_class(header, "doctor-header");
        let cards = ui.vbox(10.0, &[]);
        let root = ui.vbox(14.0, &[header, cards]);
        ui.add_class(root, "doctor");
        let panel = DoctorPanel(Rc::new(Inner {
            instance: instance.clone(),
            mode,
            diagnose,
            host,
            root,
            cards,
            ring,
            headline,
            subline,
            fix_all,
            header_buttons,
            current: RefCell::new(None),
            busy: Cell::new(false),
            spin: Cell::new(None),
        }));
        let p = panel.clone();
        ui.on_action(fix_all, move |ui, _| p.fix_all(ui));
        if let Some(recheck) = recheck {
            let p = panel.clone();
            ui.on_action(recheck, move |ui, _| p.refresh(ui));
        }
        panel.show_checking(ui);
        match ready {
            Some(d) => panel.show(ui, d),
            None => panel.refresh(ui),
        }
        panel
    }

    pub fn node(&self) -> NodeId {
        self.0.root
    }

    /// Takes "Fix all" out of the header so the host can put it with its own buttons; it keeps working.
    pub fn take_fix_all_button(&self, ui: &mut Ui) -> NodeId {
        ui.remove(self.0.header_buttons, self.0.fix_all);
        self.0.fix_all
    }

    pub fn diagnosis(&self) -> Option<Diagnosis> {
        self.0.current.borrow().clone()
    }

    /// Runs the check off the UI thread and shows the result.
    pub fn refresh(&self, ui: &mut Ui) {
        if self.0.busy.get() {
            return;
        }
        let diagnose = self.0.diagnose.clone();
        let p = self.clone();
        widgets::background(ui, move || diagnose(), move |ui, result| {
            if !ui.exists(p.0.root) {
                return;
            }
            match result {
                Ok(d) => p.show(ui, d),
                Err(e) => {
                    ui.set_text(p.0.headline, "Couldn't check this profile");
                    ui.set_text(p.0.subline, &e);
                }
            }
        });
    }

    fn show_checking(&self, ui: &mut Ui) {
        let i = &self.0;
        ui.set_text(i.headline, "Checking");
        ui.set_text(i.subline, "Mods, resource packs, shaders and settings");
        let spinner = ring_arc(ui, Rgba::web("#7dbbff"), 100.0);
        let track = track(ui);
        ui.rebuild(i.ring, &[track, spinner]);
        let spin = ui.rotate_transition(900.0, spinner, None, None, Some(360.0));
        ui.set_cycle_count(spin, INDEFINITE);
        ui.set_interpolator(spin, Interpolator::Linear);
        ui.play(spin);
        i.spin.set(Some(spin));
        ui.set_shown(i.fix_all, false);
    }

    fn show(&self, ui: &mut Ui, d: Diagnosis) {
        let i = &self.0;
        let before = i.current.replace(Some(d.clone()));
        (i.host.shown.clone())(ui, &d);
        let serious: Vec<&Issue> = d.issues.iter().filter(|x| x.severity != Severity::Tip).collect();
        let fixable = serious.iter().filter(|x| x.fixable()).count();
        let healthy = serious.is_empty() && !d.needs_report;
        self.paint_ring(ui, healthy, serious.len());
        if i.mode == Mode::Crash {
            ui.set_text(i.headline, &match serious.len() {
                0 => "We couldn't find the cause".to_string(),
                1 => "Found what crashed it".to_string(),
                n => format!("Found {n} problems"),
            });
            ui.set_text(i.subline, d.crash_summary.as_deref().unwrap_or(""));
        } else if healthy {
            ui.set_text(i.headline, "No problems found");
            let tips = d.issues.len();
            ui.set_text(i.subline, &if tips == 0 {
                "Everything here fits together.".to_string()
            } else {
                format!("{tips}{} below - nothing that breaks the game.", if tips == 1 { " tip" } else { " tips" })
            });
        } else {
            ui.set_text(i.headline, &if serious.len() == 1 { "1 problem found".to_string() } else { format!("{} problems found", serious.len()) });
            ui.set_text(i.subline, if i.mode == Mode::Prelaunch {
                "These would stop the game from starting or crash it."
            } else {
                "Fix them here - the game would crash with them."
            });
        }
        ui.set_text(i.fix_all, if i.mode == Mode::Profile {
            "Fix all"
        } else if fixable == 1 {
            "Fix & play"
        } else {
            "Fix all & play"
        });
        ui.set_shown(i.fix_all, fixable > 0);
        ui.set_disable(i.fix_all, false);
        let mut nodes = Vec::new();
        if d.needs_report {
            nodes.push(self.report_banner(ui, &d));
        }
        for issue in &d.issues {
            nodes.push(self.card(ui, issue));
        }
        ui.rebuild(i.cards, &nodes);
        // only animate cards in when the list actually changed: live re-checks shouldn't make it flicker
        if before.is_none_or(|b| !same_issues(&b, &d)) && !crate::app::app().tour {
            for (k, n) in nodes.iter().take(10).enumerate() {
                ui.set_opacity(*n, 0.0);
                let fade = ui.fade(220.0, *n, None, Some(1.0));
                let slide = ui.translate(320.0, *n, (None, Some(10.0)), (None, Some(0.0)));
                ui.set_interpolator(slide, Interpolator::Spline(0.16, 1.0, 0.3, 1.0));
                let both = ui.parallel(vec![fade, slide]);
                ui.set_delay(both, 40.0 * k as f64);
                ui.play(both);
            }
        }
    }

    fn paint_ring(&self, ui: &mut Ui, healthy: bool, problems: usize) {
        if let Some(spin) = self.0.spin.take() {
            ui.dispose_animation(spin);
        }
        let color = Rgba::web(if healthy { "#7dd3a0" } else { "#ff7a7a" });
        let tour = crate::app::app().tour;
        // (a sweep of exactly 360 draws nothing in the engine)
        let arc = ring_arc(ui, color, if tour { -359.99 } else { 0.0 });
        let center = if healthy {
            icons::icon_width(ui, "check", 22.0, color, 3.0)
        } else {
            label(ui, &problems.max(1).to_string(), "doctor-ring-count")
        };
        let glow = ui.stack(&[]);
        ui.add_class(glow, if healthy { "doctor-ring-ok" } else { "doctor-ring-bad" });
        ui.set_max_size(glow, 48.0, 48.0);
        let track = track(ui);
        ui.rebuild(self.0.ring, &[glow, track, arc, center]);
        if tour {
            return;
        }
        // the ring draws itself around, the center pops in
        let length = move |v: f64, ip: Interpolator| {
            let target = Target::Double(
                Rc::new(move |ui: &mut Ui, v| set_arc_length(ui, arc, v)),
                Rc::new(move |ui: &Ui| arc_length(ui, arc)),
            );
            KeyValue::eased(target, v, ip)
        };
        let draw = ui.timeline(vec![
            KeyFrame::new(0.0, vec![length(0.0, Interpolator::Linear)]),
            KeyFrame::new(650.0, vec![length(-359.99, Interpolator::Spline(0.16, 1.0, 0.3, 1.0))]),
        ]);
        ui.play(draw);
        ui.set_scale(center, 0.4);
        let pop = ui.scale_transition(380.0, center, (None, None), (Some(1.0), Some(1.0)));
        ui.set_interpolator(pop, velo_ui::ui_motion::back_out());
        ui.set_delay(pop, 180.0);
        ui.play(pop);
    }

    fn report_banner(&self, ui: &mut Ui, d: &Diagnosis) -> NodeId {
        let title = label(ui, "We can't fix this one automatically", "doctor-card-title");
        let text = label(
            ui,
            if d.issues.iter().any(|i| i.id == "culprit-velo") {
                "It's a bug in Velo Client. Send the report - it has everything we need to fix it."
            } else {
                "Send us the report and we'll look at it. If you fix it yourself in the meantime, the Doctor remembers what worked."
            },
            "doctor-card-detail",
        );
        ui.set_wrap_text(text, true);
        let send = widgets::button(ui, "Send bug report", &["primary-button"]);
        let bug = icons::icon_width(ui, "bug", 14.0, Rgba::WHITE, 2.2);
        ui.set_graphic(send, Some(bug));
        let (p, d) = (self.clone(), d.clone());
        ui.on_action(send, move |ui, _| (p.0.host.report.clone())(ui, &d));
        let body = ui.vbox(4.0, &[title, text]);
        ui.set_hgrow(body, Priority::Always);
        let glyph = icons::icon_width(ui, "bug", 22.0, Rgba::web("#ffb36b"), 2.2);
        let banner = ui.hbox(14.0, &[glyph, body, send]);
        ui.set_alignment(banner, Pos::CenterLeft);
        ui.add_classes(banner, &["doctor-card", "doctor-report"]);
        banner
    }

    fn card(&self, ui: &mut Ui, issue: &Issue) -> NodeId {
        let sev = match issue.severity {
            Severity::Crash => "doctor-crash",
            Severity::Problem => "doctor-problem",
            Severity::Tip => "doctor-tip",
        };
        let color = match issue.severity {
            Severity::Crash => "#ff7a7a",
            Severity::Problem => "#f7c04a",
            Severity::Tip => "#7dbbff",
        };
        let icon = icons::icon_width(ui, if issue.severity == Severity::Tip { "info" } else { "warning" }, 18.0, Rgba::web(color), 2.2);
        let title = label(ui, &issue.title, "doctor-card-title");
        ui.set_wrap_text(title, true);
        let detail = label(ui, &issue.detail, "doctor-card-detail");
        ui.set_wrap_text(detail, true);
        let body = ui.vbox(5.0, &[title, detail]);
        // one option always stays picked
        let picked: Rc<Cell<usize>> = Rc::default();
        let mut pills_flow = None;
        if !issue.fixes.is_empty() {
            let pills = ui.flow(6.0, 6.0, &[]);
            let group = ui.toggle_group();
            for (i, fix) in issue.fixes.iter().enumerate() {
                let pill = ui.toggle_button(&fix.label);
                ui.set_toggle_group(pill, group);
                ui.set_classes(pill, &["button", "doctor-option"]);
                if let Some(d) = &fix.detail {
                    ui.install_tooltip(pill, Tooltip::new(d));
                }
                if i == 0 {
                    ui.set_selected(pill, true);
                    let rec = label(ui, "Recommended", "doctor-recommended");
                    ui.set_graphic(pill, Some(rec));
                    ui.set_content_display(pill, ContentDisplay::Right);
                }
                let picked = picked.clone();
                ui.on_action(pill, move |ui, _| {
                    ui.set_selected(pill, true);
                    picked.set(i);
                });
                ui.add(pills, pill);
            }
            ui.add(body, pills);
            pills_flow = Some(pills);
        }
        for tried in &issue.tried {
            let t = label(ui, &format!("Tried \"{}\" - didn't help", tried.label), "doctor-tried");
            ui.add(body, t);
        }
        ui.set_hgrow(body, Priority::Always);
        ui.set_min_width(body, 0.0);
        let card = ui.hbox(12.0, &[icon, body]);
        ui.set_alignment(card, Pos::TopLeft);
        ui.add_classes(card, &["doctor-card", sev]);
        if !issue.fixes.is_empty() {
            let fix_button = widgets::button(ui, "Fix", &["doctor-fix"]);
            let (p, issue) = (self.clone(), issue.clone());
            ui.on_action(fix_button, move |ui, _| {
                let fix: Fix = issue.fixes[picked.get().min(issue.fixes.len() - 1)].clone();
                p.run(ui, vec![Chosen { issue: issue.clone(), fix }], vec![card], false);
            });
            match pills_flow {
                // narrow dialogs: the button sits with the options instead of in a column of its own that got cut off
                Some(flow) if self.0.mode != Mode::Profile => ui.add(flow, fix_button),
                _ => ui.add(card, fix_button),
            }
        }
        card
    }

    fn fix_all(&self, ui: &mut Ui) {
        let Some(current) = self.diagnosis() else { return };
        let instance = self.0.instance.clone();
        let plan = match doctor::plan_all(&context(), &instance, &current) {
            Ok(p) => p,
            Err(e) => {
                toasts::show(ui, self.0.root, "warning", "#ff9a9a", &format!("Fixing failed: {e}"));
                return;
            }
        };
        if plan.is_empty() {
            return;
        }
        let touched: Vec<NodeId> = ui
            .children(self.0.cards)
            .into_iter()
            .filter(|c| !ui.has_class(*c, "doctor-tip") && !ui.has_class(*c, "doctor-report"))
            .collect();
        self.run(ui, plan, touched, true);
    }

    fn run(&self, ui: &mut Ui, chosen: Vec<Chosen>, working: Vec<NodeId>, all: bool) {
        let i = &self.0;
        if i.busy.get() {
            return;
        }
        let Some(diagnosis) = self.diagnosis() else { return };
        i.busy.set(true);
        ui.set_disable(i.fix_all, true);
        let bar = ui.progress_bar(0.0);
        ui.set_max_width(bar, MAX);
        ui.add_class(bar, "doctor-progress");
        let step = label(ui, "Fixing", "doctor-subline");
        let progress = ui.vbox(6.0, &[step, bar]);
        ui.insert(i.root, 1, progress);
        for card in &working {
            ui.add_class(*card, "doctor-working");
            ui.set_disable(*card, true);
        }
        let env = crate::app::app().env.clone();
        let instance = i.instance.clone();
        let handle = std::sync::Mutex::new(ui.handle());
        let p = self.clone();
        widgets::background(
            ui,
            move || {
                let mut report = |text: &str, fraction: f64| {
                    let text = text.to_string();
                    handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
                        if ui.exists(step) {
                            ui.set_text(step, &text);
                            ui.set_progress(bar, fraction);
                        }
                    });
                };
                doctor::apply(&Context::new(env), &instance, &diagnosis, &chosen, &mut report).map_err(|e| e.to_string())
            },
            move |ui, outcome| {
                p.0.busy.set(false);
                if !ui.exists(p.0.root) {
                    return;
                }
                ui.remove(p.0.root, progress);
                ui.dispose(progress);
                let outcome = match outcome {
                    Ok(o) => o,
                    Err(e) => {
                        for card in &working {
                            ui.remove_class(*card, "doctor-working");
                            ui.set_disable(*card, false);
                        }
                        ui.set_disable(p.0.fix_all, false);
                        toasts::show(ui, p.0.root, "warning", "#ff9a9a", &format!("Fixing failed: {e}"));
                        return;
                    }
                };
                if !outcome.failures.is_empty() {
                    toasts::show(ui, p.0.root, "warning", "#f7c04a", &outcome.failures.join(" \u{b7} "));
                }
                // fixed cards fold away with a tick, then the fresh check takes over
                let folds: Vec<AnimationId> = working.iter().filter(|c| ui.exists(**c)).copied().collect::<Vec<_>>().into_iter().map(|c| fold(ui, c)).collect();
                let all_folds = ui.parallel(folds);
                let (p2, after, applied) = (p.clone(), outcome.after.clone(), !outcome.applied.is_empty());
                ui.set_on_finished(all_folds, move |ui| {
                    if p2.0.mode != Mode::Crash {
                        // a crash's own findings can only be re-checked by playing: that view starts the game instead
                        p2.show(ui, after.clone());
                    }
                    if applied {
                        (p2.0.host.fixed.clone())(ui, all);
                    }
                });
                ui.play(all_folds);
            },
        );
    }
}

fn set_arc_length(ui: &mut Ui, arc: NodeId, v: f64) {
    ui.edit_geometry(arc, |g| {
        if let Geometry::Arc { length, .. } = g {
            *length = v;
        }
    });
}

fn arc_length(ui: &Ui, arc: NodeId) -> f64 {
    match ui.geometry(arc) {
        Some(Geometry::Arc { length, .. }) => length,
        _ => 0.0,
    }
}

fn same_issues(a: &Diagnosis, b: &Diagnosis) -> bool {
    a.issues.len() == b.issues.len()
        && a.needs_report == b.needs_report
        && a.issues.iter().zip(&b.issues).all(|(x, y)| x.id == y.id && x.fixes.len() == y.fixes.len())
}

fn fold(ui: &mut Ui, card: NodeId) -> AnimationId {
    let check = icons::icon_width(ui, "check", 18.0, Rgba::web("#7dd3a0"), 3.0);
    let tick = ui.stack(&[check]);
    ui.add_class(tick, "doctor-tick");
    ui.add(card, tick);
    ui.set_scale(tick, 0.0);
    let pop = ui.scale_transition(260.0, tick, (None, None), (Some(1.0), Some(1.0)));
    ui.set_interpolator(pop, velo_ui::ui_motion::back_out());
    let height = ui.height(card);
    ui.set_min_height(card, USE_PREF_SIZE);
    let pref = move |v: f64, ip: Interpolator| KeyValue::eased(Target::PrefHeight(card), v, ip);
    let collapse = ui.timeline(vec![
        KeyFrame::new(0.0, vec![pref(height, Interpolator::Linear), KeyValue::eased(Target::Opacity(card), 1.0, Interpolator::Linear)]),
        KeyFrame::new(280.0, vec![pref(height, Interpolator::Linear), KeyValue::eased(Target::Opacity(card), 1.0, Interpolator::Linear)]),
        KeyFrame::new(560.0, vec![pref(0.0, Interpolator::EaseIn), KeyValue::eased(Target::Opacity(card), 0.0, Interpolator::EaseIn)]),
    ]);
    ui.parallel(vec![pop, collapse])
}

/// Cheap "did anything change?": names, sizes and times of the files the Doctor reads.
fn folder_stamp(instance: &Instance) -> u64 {
    use std::hash::{Hash, Hasher};
    let env = &crate::app::app().env;
    let id = data::id_of(instance);
    let mut h = std::collections::hash_map::DefaultHasher::new();
    for dir in [env.mods_dir(id), velo_core::instance::paths::resource_packs_dir(env, id), velo_core::instance::paths::shader_packs_dir(env, id)] {
        if let Ok(files) = std::fs::read_dir(dir) {
            for p in files.flatten() {
                p.file_name().hash(&mut h);
                p.metadata().and_then(|m| m.modified()).ok().hash(&mut h);
            }
        }
    }
    velo_core::instance::paths::game_dir(env, id).join("options.txt").metadata().and_then(|m| m.modified()).ok().hash(&mut h);
    h.finish()
}

/// `DoctorPanel.section(instance, host)`: the profile's Doctor section, live while it is on screen.
pub fn section(ui: &mut Ui, instance: &Instance, host: Host) -> NodeId {
    let panel = DoctorPanel::create(ui, instance, Mode::Profile, None, check_of(instance), host);
    let scroll = ui.scroll_pane(Some(panel.node()));
    ui.set_fit_to_width(scroll, true);
    ui.add_class(scroll, "scroll-pane");
    ui.set_padding(panel.node(), (14.0, 6.0, 18.0, 4.0));
    let stamp = Rc::new(Cell::new(folder_stamp(instance)));
    let instance = instance.clone();
    let p = panel.clone();
    let watch = ui.timeline(vec![KeyFrame::new(1200.0, vec![]).with_action(move |ui| {
        let now = folder_stamp(&instance);
        if now != stamp.replace(now) {
            p.refresh(ui);
        }
    })]);
    ui.set_cycle_count(watch, INDEFINITE);
    ui.listen(scroll, Prop::Scene, move |ui, s| {
        if ui.window_of(s).is_some() {
            ui.play(watch);
        } else {
            ui.stop_animation(watch);
        }
    });
    if !crate::app::app().tour {
        ui.play(watch);
    }
    scroll
}

/// The findings in a box that scrolls once they are taller than `height`.
pub fn scrolling(ui: &mut Ui, content: NodeId, height: f64) -> NodeId {
    let scroll = ui.scroll_pane(Some(content));
    ui.set_fit_to_width(scroll, true);
    ui.add_class(scroll, "scroll-pane");
    ui.set_max_height(scroll, height);
    // a dialog squeezed by a small window must not shrink the findings to a sliver
    ui.set_min_height(scroll, (height * 0.6).min(280.0));
    scroll
}

/// `DoctorDialog.confirmLaunch`: `done(true)` = start the game now.
pub fn confirm_launch(ui: &mut Ui, instance: &Instance, diagnosis: Diagnosis, done: impl FnOnce(&mut Ui, bool) + 'static) {
    let play = ButtonType::new("Play anyway", 'U');
    let start = Rc::new(Cell::new(false));
    let handle: Rc<RefCell<Option<DialogHandle>>> = Rc::default();
    let panel: Rc<RefCell<Option<DoctorPanel>>> = Rc::default();
    let host = Host {
        fixed: {
            let (panel, start, handle) = (panel.clone(), start.clone(), handle.clone());
            Rc::new(move |ui, _| {
                let still_crashes = panel.borrow().as_ref().and_then(DoctorPanel::diagnosis).is_some_and(|d| d.issues.iter().any(|i| i.severity == Severity::Crash));
                if !still_crashes {
                    // fixed: straight into the game, no extra click
                    start.set(true);
                    let handle = handle.borrow().clone();
                    if let Some(h) = handle {
                        h.close(ui);
                    }
                }
            })
        },
        report: {
            let instance = instance.clone();
            Rc::new(move |ui, d| {
                let data = doctor::report_data(&context(), &instance, Some(d));
                crate::screens::bug_report::show_for(ui, Some(instance.clone()), Some(&format!("Doctor couldn't fix: {}", self::name(&instance))), None, Some(data));
            })
        },
        ..Default::default()
    };
    let made = DoctorPanel::create(ui, instance, Mode::Prelaunch, Some(diagnosis), check_of(instance), host);
    *panel.borrow_mut() = Some(made.clone());
    ui.set_style(made.node(), "-fx-pref-width: 620;");
    let scroll = scrolling(ui, made.node(), 460.0);
    let dialog = Dialog { title: "Velo Doctor".into(), content: Some(scroll), buttons: vec![ButtonType::cancel(), play.clone()], ..Default::default() };
    let h = ui.build_dialog(dialog);
    *handle.borrow_mut() = Some(h.clone());
    let instance = instance.clone();
    let done = RefCell::new(Some(done));
    h.set_on_result(move |ui, result| {
        let go = start.get() || result.as_ref() == Some(&play);
        let left = made.diagnosis();
        if let Some(left) = left.filter(|l| go && l.issues.iter().any(|i| i.severity == Severity::Crash)) {
            doctor::playing_anyway(&context(), &instance, &left);
        }
        let done = done.borrow_mut().take();
        if let Some(done) = done {
            done(ui, go);
        }
    });
    ui.show_dialog(crate::app::app().shell().win, &h);
}

fn name(instance: &Instance) -> &str {
    data::name_of(instance)
}
