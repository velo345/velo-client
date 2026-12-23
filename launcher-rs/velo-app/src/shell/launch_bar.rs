//! The picked profile on Home: its name, the Play bar and the quick icons. The Play bar is Play, then the progress of a start with its
//! real stages, then the running game. The parts live as long as the launcher; Home borrows them (`block`, `take_back`).

use crate::screens::parts;
use crate::shell::nav_rail::DockMode;
use crate::widgets;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::prelude::*;
use velo_ui::render_gate;
use velo_ui::ui_motion::EASE_OUT;

pub struct Host {
    pub open_profile_switcher: fn(&mut Ui, NodeId),
    pub open_profile_options: fn(&mut Ui),
    pub play: fn(&mut Ui, NodeId, NodeId, NodeId),
    /// Where Play leads: the title screen or a server.
    pub open_play_menu: fn(&mut Ui, NodeId),
    /// Brings the running game's window forward.
    pub show_game: fn(&mut Ui),
    pub open_logs: fn(&mut Ui),
}

/// What the block shows for the picked profile.
pub struct Target {
    pub name: String,
    pub meta: String,
    /// "12 mods"; empty hides the button.
    pub mods: String,
    pub play_label: String,
    pub can_pick_server: bool,
    /// The small line in the dock.
    pub version: String,
}

type Action = Rc<dyn Fn(&mut Ui)>;

#[derive(Clone, Copy, PartialEq)]
enum Mode {
    Idle,
    Busy,
    Running,
}

impl Mode {
    fn width(self) -> f64 {
        match self {
            // a running game has its own card above: Play stays where it is
            Mode::Idle | Mode::Running => 184.0,
            Mode::Busy => 480.0,
        }
    }
}

#[derive(Default)]
struct State {
    version: String,
    busy: Option<(u64, Action)>,
    running: bool,
    stop: Option<Action>,
    kill: Option<Action>,
    kill_mode: bool,
    timer: Option<AnimationId>,
    grow: Option<AnimationId>,
}

/// The fill of the progress: where it is and where it goes (None = the stage has no measure).
#[derive(Default)]
struct Fill {
    at: Cell<f64>,
    target: Cell<Option<f64>>,
    timer: Cell<Option<TimerId>>,
}

#[derive(Clone)]
pub struct LaunchBar {
    /// Holds the block while Home is not on screen.
    pub node: NodeId,
    block: NodeId,
    /// "You logged out here ..." and the place's name, big.
    where_line: NodeId,
    place: NodeId,
    count: NodeId,
    name: NodeId,
    meta: NodeId,
    mods: NodeId,
    quick: NodeId,
    area: NodeId,
    split: NodeId,
    play: NodeId,
    more: NodeId,
    busy: NodeId,
    fill: NodeId,
    who: NodeId,
    stage: NodeId,
    detail: NodeId,
    percent: NodeId,
    cancel: NodeId,
    running: NodeId,
    running_title: NodeId,
    running_time: NodeId,
    stop: NodeId,
    /// What a page without own widgets hands to `launch`: never shown.
    progress: NodeId,
    status: NodeId,
    mode: Rc<Cell<Mode>>,
    filling: Rc<Fill>,
    state: Rc<RefCell<State>>,
}

fn build_busy(ui: &mut Ui) -> [NodeId; 7] {
    let fill = widgets::region(ui, &["v-launch-fill"]);
    ui.set_managed(fill, false);
    ui.set_mouse_transparent(fill, true);
    let who = ui.stack(&[]);
    widgets::fixed(ui, who, 32.0, 32.0);
    widgets::round_clip(ui, who, 32.0, 32.0, 12.0);
    let stage = widgets::label(ui, "", &["v-launch-stage"]);
    let detail = widgets::label(ui, "", &["v-launch-detail"]);
    let words = ui.vbox(1.0, &[stage, detail]);
    ui.set_alignment(words, Pos::CenterLeft);
    ui.set_min_width(words, 0.0);
    ui.set_hgrow(words, Priority::Always);
    let percent = widgets::label(ui, "", &["v-launch-percent"]);
    ui.set_min_width(percent, USE_PREF_SIZE);
    let cancel = widgets::button(ui, "", &["v-ib", "v-launch-cancel"]);
    let x = icons::icon(ui, "x", 18.0, Rgba::WHITE);
    ui.set_graphic(cancel, Some(x));
    widgets::tooltip(ui, cancel, "Cancel");
    let row = ui.hbox(12.0, &[who, words, percent, cancel]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.set_padding(row, (0.0, 10.0, 0.0, 12.0));
    let node = ui.stack(&[fill, row]);
    ui.add_class(node, "v-launch");
    widgets::follow_clip(ui, node, 20.0);
    ui.set_visible(node, false);
    [node, fill, who, stage, detail, percent, cancel]
}

impl LaunchBar {
    pub fn new(ui: &mut Ui, host: Host) -> LaunchBar {
        let where_line = widgets::label(ui, "", &["v-where"]);
        // no line over the server's name (owner)
        ui.set_shown(where_line, false);
        let place = widgets::label(ui, "", &["v-place"]);
        ui.set_min_width(place, 0.0);

        // the picked profile: icon, name, version; a click switches
        let word = widgets::label(ui, "", &["v-profile-name"]);
        let meta = widgets::label(ui, "", &["v-profile-meta"]);
        let words = ui.vbox(0.0, &[word, meta]);
        ui.set_alignment(words, Pos::CenterLeft);
        ui.set_max_width(words, 150.0);
        let glyph = icons::icon(ui, "layers", 20.0, Rgba::web("#f5f3ee"));
        let face = ui.stack(&[glyph]);
        ui.add_class(face, "v-profile-icon");
        widgets::fixed(ui, face, 38.0, 38.0);
        let up = icons::icon(ui, "up", 15.0, Rgba::web("#cbc8c0"));
        let name = ui.hbox(11.0, &[face, words, up]);
        ui.set_alignment(name, Pos::CenterLeft);
        ui.add_class(name, "v-profile-chip");
        ui.set_min_width(name, USE_PREF_SIZE);
        ui.set_cursor(name, Cursor::Hand);
        widgets::tooltip(ui, name, "Switch profile");
        let f = host.open_profile_switcher;
        ui.on_mouse_clicked(name, move |ui, _| f(ui, name));

        // mods & packs: a cube, the number of mods on its corner
        let tile = widgets::button(ui, "", &["v-mods-tile"]);
        let glyph = icons::icon(ui, "box", 26.0, Rgba::web("#f5f3ee"));
        ui.set_graphic(tile, Some(glyph));
        widgets::tooltip(ui, tile, "Mods & packs");
        let f = host.open_profile_options;
        ui.on_action(tile, move |ui, _| f(ui));
        let count = widgets::label(ui, "", &["v-count"]);
        ui.set_mouse_transparent(count, true);
        ui.set_max_size(count, USE_PREF_SIZE, USE_PREF_SIZE);
        let mods = ui.stack(&[tile, count]);
        ui.set_child_alignment(count, Pos::TopRight);
        ui.set_margin(count, (7.0, 7.0, 0.0, 0.0));
        ui.set_max_size(mods, USE_PREF_SIZE, USE_PREF_SIZE);

        let play = widgets::button(ui, "", &["v-play"]);
        let glyph = icons::icon(ui, "play", 18.0, Rgba::WHITE);
        ui.set_graphic(play, Some(glyph));
        ui.set_max_width(play, MAX);
        ui.set_hgrow(play, Priority::Always);
        let more = widgets::button(ui, "", &["v-play", "v-play-more"]);
        let glyph = icons::icon(ui, "up", 18.0, Rgba::WHITE);
        ui.set_graphic(more, Some(glyph));
        widgets::tooltip(ui, more, "Switch profile");
        let f = host.open_play_menu;
        ui.on_action(more, move |ui, _| f(ui, more));
        ui.set_shown(more, false);
        let split = ui.hbox(0.0, &[play]);

        let [busy, fill, who, stage, detail, percent, cancel] = build_busy(ui);

        let dot = widgets::region(ui, &["v-run-dot"]);
        let badge = ui.stack(&[dot]);
        ui.add_class(badge, "run-badge");
        widgets::fixed(ui, badge, 40.0, 40.0);
        let running_title = widgets::label(ui, "Game running", &["v-launch-stage"]);
        let running_time = widgets::label(ui, "", &["v-launch-detail"]);
        ui.set_min_width(running_time, USE_PREF_SIZE);
        let words = ui.vbox(2.0, &[running_title, running_time]);
        ui.set_alignment(words, Pos::CenterLeft);
        ui.set_min_width(words, 0.0);
        ui.set_hgrow(words, Priority::Always);
        let show = parts::button_icon(ui, "external", "Show game", parts::Kind::White, host.show_game);
        let logs = parts::button_icon(ui, "terminal", "Logs", parts::Kind::Plain, host.open_logs);
        let stop = parts::button(ui, "Stop", parts::Kind::Plain, |ui| {
            if let Some(bar) = crate::app::app().launch_bar() {
                bar.stop(ui);
            }
        });
        ui.add_class(stop, "run-stop");
        let running = ui.hbox(8.0, &[badge, words, show, logs, stop]);
        ui.set_alignment(running, Pos::CenterLeft);
        ui.add_class(running, "run-hero");
        ui.set_min_width(running, 540.0);
        ui.set_max_width(running, 540.0);
        ui.set_shown(running, false);

        let area = ui.stack(&[split, busy]);
        ui.set_alignment(area, Pos::CenterLeft);
        widgets::fixed(ui, area, Mode::Idle.width(), 62.0);
        ui.set_shown(play, true);
        let quick = ui.hbox(6.0, &[]);
        ui.add_class(quick, "v-quicks");
        ui.set_alignment(quick, Pos::CenterLeft);
        ui.set_max_width(quick, USE_PREF_SIZE);
        let bar_row = ui.hbox(8.0, &[area, name, mods]);
        ui.set_alignment(bar_row, Pos::CenterLeft);
        let block = ui.vbox(0.0, &[where_line, place, quick, running, bar_row]);
        ui.set_margin(running, (0.0, 0.0, 10.0, 0.0));
        ui.set_margin(place, (4.0, 0.0, 14.0, -3.0));
        ui.set_margin(quick, (0.0, 0.0, 12.0, 0.0));
        ui.set_max_size(block, 720.0, USE_PREF_SIZE);
        ui.set_pick_on_bounds(block, false);
        let node = ui.vbox(0.0, &[block]);

        let progress = ui.progress_bar(0.0);
        let status = ui.label("");
        let bar = LaunchBar {
            node,
            block,
            where_line,
            place,
            count,
            name: word,
            meta,
            mods,
            quick,
            area,
            split,
            play,
            more,
            busy,
            fill,
            who,
            stage,
            detail,
            percent,
            cancel,
            running,
            running_title,
            running_time,
            stop,
            progress,
            status,
            mode: Rc::new(Cell::new(Mode::Idle)),
            filling: Rc::default(),
            state: Rc::default(),
        };
        let f = host.play;
        ui.on_action(play, move |ui, _| f(ui, play, progress, status));
        let b = bar.clone();
        ui.on_action(cancel, move |ui, _| b.cancel(ui));
        let b = bar.clone();
        let timer = ui.animation_timer(move |ui, now| b.move_fill(ui, now));
        ui.set_timer_gated(timer);
        ui.set_timer_pace(timer, Rc::new(Cell::new(33.0)));
        bar.filling.timer.set(Some(timer));
        // the clock and the fill stand still while Home is not on screen
        let b = bar.clone();
        ui.listen(block, Prop::Scene, move |ui, _| b.sync_timers(ui));
        bar
    }

    // ---- the picked profile ----

    pub fn set_target(&self, ui: &mut Ui, target: Target) {
        ui.set_text(self.name, &target.name);
        ui.set_text(self.meta, if target.version.is_empty() { &target.meta } else { &target.version });
        let count: String = target.mods.chars().take_while(char::is_ascii_digit).collect();
        ui.set_shown(self.count, !count.is_empty() && count != "0");
        ui.set_text(self.count, &count);
        ui.set_text(self.play, &target.play_label);
        ui.set_shown(self.more, false);
        self.state.borrow_mut().version = target.version;
        self.sync_dock(ui);
    }

    /// The headline: where Play leads and what happened there. A new place slides in.
    pub fn set_place(&self, ui: &mut Ui, where_line: &str, title: &str) {
        let changed = ui.get_text(self.place) != title;
        ui.set_text(self.where_line, where_line);
        ui.set_text(self.place, title);
        ui.toggle_class(self.place, "v-place-long", title.chars().count() > 11);
        widgets::tooltip(ui, self.place, title);
        if changed && ui.window_of(self.block).is_some() && !crate::app::app().tour {
            for (node, up, delay) in [(self.where_line, 14.0, 0.0), (self.place, 26.0, 60.0)] {
                ui.set_opacity(node, 0.0);
                ui.set_translate_y(node, up);
                let fade = ui.fade(300.0, node, None, Some(1.0));
                let slide = ui.translate(480.0, node, (None, None), (None, Some(0.0)));
                ui.set_interpolator(slide, EASE_OUT);
                let both = ui.parallel(vec![fade, slide]);
                ui.set_delay(both, delay);
                ui.play(both);
            }
        }
    }

    /// The icons of the last profiles beside Play.
    pub fn set_quick(&self, ui: &mut Ui, icons: &[NodeId]) {
        ui.rebuild(self.quick, icons);
    }

    // ---- a start ----

    /// Play turns into the progress of start `id`; `icon` and `name` say where it leads.
    pub fn begin(&self, ui: &mut Ui, id: u64, icon: NodeId, name: &str, cancel: Action) {
        self.state.borrow_mut().busy = Some((id, cancel));
        ui.rebuild(self.who, &[icon]);
        ui.set_disable(self.cancel, false);
        self.filling.at.set(0.0);
        self.filling.target.set(None);
        self.stage(ui, id, "Checking files", name, None);
        self.sync(ui);
    }

    /// The stage start `id` is in; `fraction` only when it is really measured. Another start's words are ignored.
    pub fn stage(&self, ui: &mut Ui, id: u64, stage: &str, detail: &str, fraction: Option<f64>) {
        if !self.owns(id) {
            return;
        }
        ui.set_text(self.stage, stage);
        ui.set_text(self.detail, detail);
        ui.set_shown(self.detail, !detail.is_empty());
        let percent = fraction.map_or_else(String::new, |f| format!("{} %", (f.clamp(0.0, 1.0) * 100.0).floor()));
        ui.set_text(self.percent, &percent);
        let had = self.filling.target.replace(fraction).is_some();
        if fraction.is_some() && !had {
            self.filling.at.set(0.0);
        }
        // nothing eases while the window is in the background: the fill is simply right
        if !render_gate::active() || crate::app::app().tour {
            self.filling.at.set(fraction.unwrap_or(0.0));
            self.place_fill(ui);
        }
        self.sync_dock(ui);
    }

    /// The start is being taken back: nothing left to cancel.
    pub fn cancelling(&self, ui: &mut Ui, id: u64) {
        self.stage(ui, id, "Cancelling", "", None);
        ui.set_disable(self.cancel, true);
    }

    pub fn finish(&self, ui: &mut Ui, id: u64) {
        if self.owns(id) {
            self.state.borrow_mut().busy = None;
            self.sync(ui);
        }
    }

    pub fn owns(&self, id: u64) -> bool {
        self.state.borrow().busy.as_ref().is_some_and(|b| b.0 == id)
    }

    fn cancel(&self, ui: &mut Ui) {
        let cancel = self.state.borrow().busy.as_ref().map(|b| b.1.clone());
        if let Some(cancel) = cancel {
            cancel(ui);
        }
    }

    // ---- the running game ----

    /// The picked profile runs since `since` (epoch millis), or not at all.
    pub fn set_running(&self, ui: &mut Ui, since: Option<i64>, stop: Option<Action>, kill: Option<Action>, stopped: bool) {
        let old = {
            let mut s = self.state.borrow_mut();
            s.running = since.is_some();
            s.stop = stop;
            s.kill = kill;
            s.kill_mode = false;
            s.timer.take()
        };
        if since.is_some() {
            let title = format!("{} is running", ui.get_text(self.name));
            ui.set_text(self.running_title, &title);
            if ui.get_text(self.play) == "Play" {
                ui.set_text(self.play, "Play again");
            }
        }
        ui.set_shown(self.running, since.is_some());
        if let Some(old) = old {
            render_gate::ungate(old);
            ui.dispose_animation(old);
        }
        self.set_relaunching(ui, false);
        ui.uninstall_tooltip(self.stop);
        if stopped {
            self.offer_kill(ui);
        }
        if let Some(since) = since {
            let text = self.running_time;
            let tick = move |ui: &mut Ui| {
                let s = ((velo_net::auth::session::now_millis() - since) / 1000).max(0);
                let hours = if s >= 3600 { format!("{}:", s / 3600) } else { String::new() };
                ui.set_text(text, &format!("{hours}{:02}:{:02}", (s % 3600) / 60, s % 60));
            };
            tick(ui);
            let timer = ui.timeline(vec![KeyFrame::new(1000.0, vec![]).with_action(tick)]);
            ui.set_cycle_count(timer, INDEFINITE);
            self.state.borrow_mut().timer = Some(timer);
        }
        self.sync(ui);
        self.sync_timers(ui);
    }

    /// While a relaunch waits for the game to close.
    pub fn set_relaunching(&self, ui: &mut Ui, busy: bool) {
        ui.set_disable(self.stop, busy);
        ui.set_text(self.stop, if busy { "Closing" } else { "Stop" });
    }

    fn offer_kill(&self, ui: &mut Ui) {
        let kill = {
            let mut s = self.state.borrow_mut();
            s.kill_mode = s.kill.is_some();
            s.kill_mode
        };
        if kill {
            ui.set_text(self.stop, "End now");
            widgets::tooltip(ui, self.stop, "Still running? This ends the game right away; unsaved progress is lost");
        }
    }

    fn stop(&self, ui: &mut Ui) {
        let (kill_mode, kill, stop) = {
            let s = self.state.borrow();
            (s.kill_mode, s.kill.clone(), s.stop.clone())
        };
        if let Some(kill) = kill.filter(|_| kill_mode) {
            kill(ui);
        } else if let Some(stop) = stop {
            stop(ui);
            // asked to close, but it may hang: the same button ends it for good
            self.offer_kill(ui);
        }
    }

    /// The dock's button: does what the bar would do right now.
    pub fn act(&self, ui: &mut Ui) {
        match self.mode.get() {
            Mode::Idle => ui.fire(self.play),
            Mode::Busy => self.cancel(ui),
            Mode::Running => self.stop(ui),
        }
    }

    // ---- showing it ----

    fn sync(&self, ui: &mut Ui) {
        let mode = {
            let s = self.state.borrow();
            match (&s.busy, s.running) {
                (Some(_), _) => Mode::Busy,
                (None, true) => Mode::Running,
                _ => Mode::Idle,
            }
        };
        self.sync_dock_as(ui, mode);
        let before = self.mode.replace(mode);
        if before == mode {
            return;
        }
        // the camera pushes in while the game starts; arriving (and coming back) the place builds up again
        if !crate::app::app().tour {
            let place = crate::app::app().shell().place.clone();
            place.set_dive(ui, mode == Mode::Busy);
            if mode == Mode::Running || before == Mode::Running {
                place.rebuild(ui);
            }
        }
        ui.set_visible(self.split, mode != Mode::Busy);
        ui.set_visible(self.busy, mode == Mode::Busy);
        // one thing at a time: no switching of profiles while one starts
        ui.set_mouse_transparent(self.quick, mode == Mode::Busy);
        crate::screens::home::launching(ui, mode == Mode::Busy);
        self.sync_timers(ui);
        if let Some(old) = self.state.borrow_mut().grow.take() {
            ui.dispose_animation(old);
        }
        let quick = if mode == Mode::Busy { 0.0 } else { 1.0 };
        if crate::app::app().tour || ui.window_of(self.block).is_none() {
            set_width(ui, self.area, mode.width());
            ui.set_opacity(self.quick, quick);
            return;
        }
        let area = self.area;
        let width = velo_ui::anim::Target::Double(Rc::new(move |ui: &mut Ui, w: f64| set_width(ui, area, w)), Rc::new(move |ui: &Ui| ui.width(area)));
        let grow = ui.timeline(vec![KeyFrame::new(
            360.0,
            vec![KeyValue::eased(width, mode.width(), EASE_OUT), KeyValue::eased(velo_ui::anim::Target::Opacity(self.quick), quick, EASE_OUT)],
        )]);
        self.state.borrow_mut().grow = Some(grow);
        ui.play(grow);
    }

    fn sync_timers(&self, ui: &mut Ui) {
        let shown = ui.window_of(self.block).is_some();
        if let Some(timer) = self.filling.timer.get() {
            if shown && self.mode.get() == Mode::Busy {
                ui.start_timer(timer);
            } else {
                ui.stop_timer(timer);
            }
        }
        let clock = self.state.borrow().timer;
        if let Some(clock) = clock {
            if shown && self.state.borrow().running {
                ui.play(clock);
                render_gate::gate(ui, clock);
            } else {
                render_gate::ungate(clock);
                ui.stop_animation(clock);
            }
        }
    }

    fn sync_dock(&self, ui: &mut Ui) {
        self.sync_dock_as(ui, self.mode.get());
    }

    fn sync_dock_as(&self, ui: &mut Ui, mode: Mode) {
        let (line, dock) = match mode {
            Mode::Idle => (self.state.borrow().version.clone(), DockMode::Play),
            Mode::Busy => {
                let (stage, percent) = (ui.get_text(self.stage), ui.get_text(self.percent));
                (if percent.is_empty() { stage } else { format!("{stage} {percent}") }, DockMode::Cancel)
            }
            Mode::Running => ("Running".into(), DockMode::Stop),
        };
        crate::app::app().shell().nav_rail.set_dock_state(ui, &line, dock);
    }

    /// One step of the fill: towards the measured share, or a slow band when there is no measure.
    fn move_fill(&self, ui: &mut Ui, now: u64) {
        match self.filling.target.get() {
            Some(target) => {
                let at = self.filling.at.get();
                if (target - at).abs() < 0.0005 {
                    return;
                }
                self.filling.at.set(at + (target - at) * 0.25);
            }
            None => self.filling.at.set((now as f64 / 1e9 / 2.4).fract()),
        }
        self.place_fill(ui);
    }

    fn place_fill(&self, ui: &mut Ui) {
        let (w, h, at) = (ui.width(self.busy), ui.height(self.busy), self.filling.at.get());
        if self.filling.target.get().is_some() {
            ui.resize_relocate(self.fill, 0.0, 0.0, w * at, h);
        } else {
            let band = w * 0.35;
            ui.resize_relocate(self.fill, at * (w + band) - band, 0.0, band, h);
        }
    }

    // ---- what others use ----

    pub fn play_button(&self) -> NodeId {
        self.play
    }

    /// The progress of a start (shown while one runs).
    pub fn preparing_node(&self) -> NodeId {
        self.busy
    }

    /// Home's play card: the block with the launch chips under it.
    pub fn home_card(&self, ui: &mut Ui, below: NodeId) -> NodeId {
        let block = self.block(ui);
        ui.vbox(10.0, &[block, below])
    }

    pub fn progress(&self) -> NodeId {
        self.progress
    }

    pub fn status_label(&self) -> NodeId {
        self.status
    }

    /// The block for a freshly built Home.
    pub fn block(&self, ui: &mut Ui) -> NodeId {
        if let Some(old) = ui.parent(self.block) {
            ui.remove(old, self.block);
        }
        self.block
    }

    /// Before a page is freed: if the block sits in it, the (never shown) holder takes it back.
    pub fn take_back(&self, ui: &mut Ui, page: NodeId) {
        if ui.exists(page) && ui.is_ancestor(page, self.block) {
            if let Some(old) = ui.parent(self.block) {
                ui.remove(old, self.block);
            }
            ui.add(self.node, self.block);
        }
    }
}

fn set_width(ui: &mut Ui, node: NodeId, w: f64) {
    ui.set_min_width(node, w);
    ui.set_pref_width(node, w);
    ui.set_max_width(node, w);
}
