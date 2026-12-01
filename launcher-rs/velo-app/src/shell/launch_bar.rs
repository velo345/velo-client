//! `ui/LaunchBar`: which profile Play starts, and the Play button that fills up as the launch's progress. Since the
//! glass launcher the bar itself is never shown: its parts sit in Home's play card (`home_card`).

use crate::screens::home::flow_card;
use crate::widgets;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::prelude::*;

/// `LaunchBar.Host`.
pub struct Host {
    pub open_profile_switcher: fn(&mut Ui, NodeId),
    pub open_profile_options: fn(&mut Ui),
    pub play: fn(&mut Ui, NodeId, NodeId, NodeId),
    pub open_play_menu: fn(&mut Ui, NodeId),
    pub relaunch: fn(&mut Ui),
}

/// What the bar shows for the current target.
pub struct Target {
    pub icon: Option<NodeId>,
    pub name: String,
    pub meta: String,
    pub play_label: String,
    pub can_play_menu: bool,
}

type Action = Rc<dyn Fn(&mut Ui)>;

#[derive(Default)]
struct Run {
    timer: Option<AnimationId>,
    stop: Option<Action>,
    kill: Option<Action>,
    kill_mode: bool,
}

#[derive(Clone)]
pub struct LaunchBar {
    pub node: NodeId,
    icon_box: NodeId,
    name: NodeId,
    meta: NodeId,
    social: NodeId,
    social_box: NodeId,
    mods_line: NodeId,
    status_text: NodeId,
    play: NodeId,
    chevron: NodeId,
    play_split: NodeId,
    play_area: NodeId,
    progress_view: NodeId,
    progress: NodeId,
    status: NodeId,
    running_box: NodeId,
    running_text: NodeId,
    stop_button: NodeId,
    relaunch_button: NodeId,
    switcher: NodeId,
    options: NodeId,
    play_title: NodeId,
    play_sub: NodeId,
    home_mode: Rc<Cell<bool>>,
    run: Rc<RefCell<Run>>,
}

impl LaunchBar {
    pub fn new(ui: &mut Ui, host: Host) -> LaunchBar {
        let node = ui.hbox(16.0, &[]);
        ui.add_class(node, "launchbar");
        ui.set_alignment(node, Pos::CenterLeft);

        let icon_box = ui.stack(&[]);
        ui.set_min_size(icon_box, 44.0, 44.0);
        ui.set_max_size(icon_box, 44.0, 44.0);
        widgets::round_clip(ui, icon_box, 44.0, 44.0, 20.0);
        let name = widgets::label(ui, "", &["profile-switcher-name"]);
        let meta = widgets::label(ui, "", &["profile-switcher-meta"]);
        ui.set_min_width(name, USE_PREF_SIZE);
        ui.set_min_width(meta, USE_PREF_SIZE);
        let text = ui.vbox(3.0, &[name, meta]);
        ui.set_alignment(text, Pos::CenterLeft);
        let updown = icons::icon(ui, "chevrons-updown", 16.0, Rgba::web("#8A8A95"));
        let content = ui.hbox(12.0, &[icon_box, text, updown]);
        ui.set_alignment(content, Pos::CenterLeft);
        let switcher = ui.button("");
        ui.set_graphic(switcher, Some(content));
        ui.set_classes(switcher, &["button", "profile-switcher"]);
        widgets::tooltip(ui, switcher, "Switch profile");
        let f = host.open_profile_switcher;
        ui.on_action(switcher, move |ui, _| f(ui, switcher));
        ui.set_min_width(switcher, USE_PREF_SIZE);

        let divider = widgets::region(ui, &["hairline-v"]);
        ui.set_min_height(divider, 30.0);
        ui.set_max_height(divider, 30.0);

        let social = widgets::label(ui, "", &["t-body"]);
        ui.set_style(social, "-fx-font-size: 13px;");
        let social_box = ui.hbox(10.0, &[social]);
        ui.set_alignment(social_box, Pos::CenterLeft);

        let spacer = widgets::hspacer(ui);

        let dot = widgets::region(ui, &["status-square"]);
        let status_text = widgets::label(ui, "", &["t-muted"]);
        ui.set_min_width(status_text, USE_PREF_SIZE);
        let status_box = ui.hbox(8.0, &[dot, status_text]);
        ui.set_alignment(status_box, Pos::CenterLeft);
        // no dot without a status
        let sync = move |ui: &mut Ui, t: NodeId| {
            let on = !ui.get_text(t).is_empty();
            ui.set_shown(status_box, on);
        };
        ui.listen(status_text, Prop::Text, sync);
        sync(ui, status_text);

        let run_dot = widgets::region(ui, &["status-square"]);
        let running_text = widgets::label(ui, "", &["t-strong"]);
        let stop_button = ui.button("Stop");
        ui.set_classes(stop_button, &["button", "button-sm", "danger-button"]);
        let relaunch_button = ui.button("Relaunch");
        ui.set_classes(relaunch_button, &["button", "button-sm", "ghost-button"]);
        let refresh = icons::icon(ui, "refresh", 13.0, Rgba::web("#E4E4E8"));
        ui.set_graphic(relaunch_button, Some(refresh));
        ui.set_min_width(relaunch_button, USE_PREF_SIZE);
        widgets::tooltip(ui, relaunch_button, "Close the game properly and start it again - after changing mods or settings");
        let f = host.relaunch;
        ui.on_action(relaunch_button, move |ui, _| f(ui));
        ui.set_min_width(stop_button, USE_PREF_SIZE);
        ui.set_min_width(running_text, USE_PREF_SIZE);
        let running_box = ui.hbox(10.0, &[run_dot, running_text, relaunch_button, stop_button]);
        ui.add_class(running_box, "running-box");
        ui.set_alignment(running_box, Pos::CenterLeft);
        ui.set_shown(running_box, false);

        // "Mods & packs": an icon tile, the title and a count line, then a chevron
        let boxed = icons::icon(ui, "box", 17.0, Rgba::web("#F4EFEE"));
        let options_icon = ui.stack(&[boxed]);
        ui.add_class(options_icon, "launch-mods-icon");
        let options_title = widgets::label(ui, "Mods & packs", &["launch-mods-title"]);
        let mods_line = widgets::label(ui, "", &["launch-mods-line"]);
        let options_text = ui.vbox(4.0, &[options_title, mods_line]);
        ui.set_alignment(options_text, Pos::CenterLeft);
        let right = icons::icon_width(ui, "chevron-right", 14.0, Rgba::web("#8A8486"), 2.2);
        let options_content = ui.hbox(12.0, &[options_icon, options_text, right]);
        ui.set_alignment(options_content, Pos::CenterLeft);
        let options = ui.button("");
        ui.set_graphic(options, Some(options_content));
        ui.set_classes(options, &["button", "launch-mods"]);
        ui.set_min_width(options, USE_PREF_SIZE);
        widgets::tooltip(ui, options, "This profile's mods, resource packs, worlds and settings");
        let f = host.open_profile_options;
        ui.on_action(options, move |ui, _| f(ui));

        let play = ui.button("");
        ui.set_classes(play, &["button", "play-button"]);
        let glyph = icons::icon(ui, "play", 16.0, Rgba::WHITE);
        ui.set_graphic(play, Some(glyph));
        ui.set_graphic_text_gap(play, 12.0);
        let chevron = ui.button("");
        ui.set_classes(chevron, &["button", "play-chevron"]);
        let up = icons::icon_width(ui, "chevron-up", 15.0, Rgba::WHITE, 2.4);
        ui.set_graphic(chevron, Some(up));
        widgets::tooltip(ui, chevron, "Play into a server directly");
        let f = host.open_play_menu;
        ui.on_action(chevron, move |ui, _| f(ui, chevron));
        let play_split = ui.hbox(0.0, &[play, chevron]);
        ui.set_alignment(play_split, Pos::Center);

        // launch progress: the same footprint as the Play button, filling from left to right
        let track = widgets::region(ui, &["play-progress-track"]);
        let fill = widgets::region(ui, &["play-progress-fill"]);
        ui.set_max_width(fill, 0.0);
        ui.set_child_alignment(fill, Pos::CenterLeft);
        let progress_label = widgets::label(ui, "", &["play-progress-label"]);
        let status = widgets::label(ui, "", &["play-progress-sub"]);
        ui.set_max_width(status, 230.0);
        let progress_text = ui.vbox(1.0, &[progress_label, status]);
        ui.set_alignment(progress_text, Pos::Center);
        let progress_view = ui.stack(&[track, fill, progress_text]);
        ui.set_min_height(progress_view, 50.0);
        widgets::follow_clip(ui, progress_view, 24.0);
        ui.set_visible(progress_view, false);
        let progress = ui.progress_bar(0.0);
        let width = move |ui: &mut Ui, _: NodeId| {
            let w = ui.width(progress_view) * ui.progress(progress).clamp(0.0, 1.0);
            ui.set_max_width(fill, w);
            ui.set_pref_width(fill, w);
        };
        ui.listen(progress_view, Prop::Width, width);
        ui.listen(progress, Prop::Value, width);
        ui.set_text(progress_label, "PREPARING");
        let play_area = ui.stack(&[play_split, progress_view]);
        ui.set_min_width(play_area, 192.0);
        ui.listen(progress, Prop::Visible, move |ui, p| {
            let visible = ui.is_visible(p);
            ui.set_visible(progress_view, visible);
            ui.set_visible(play_split, !visible);
        });
        let host_play = host.play;
        ui.on_action(play, move |ui, _| host_play(ui, play, progress, status));

        // the divider and social line only take room when there's something to say
        let says = move |ui: &mut Ui, s: NodeId| {
            let on = !ui.get_text(s).is_empty();
            ui.set_shown(divider, on);
            ui.set_shown(social_box, on);
        };
        ui.listen(social, Prop::Text, says);
        says(ui, social);
        ui.add_all(node, &[switcher, divider, social_box, spacer, status_box, running_box, options, play_area]);

        let play_title = ui.label("");
        let play_sub = ui.label("");
        let bar = LaunchBar {
            node,
            icon_box,
            name,
            meta,
            social,
            social_box,
            mods_line,
            status_text,
            play,
            chevron,
            play_split,
            play_area,
            progress_view,
            progress,
            status,
            running_box,
            running_text,
            stop_button,
            relaunch_button,
            switcher,
            options,
            play_title,
            play_sub,
            home_mode: Rc::default(),
            run: Rc::default(),
        };
        let b = bar.clone();
        ui.on_action(stop_button, move |ui, _| {
            let (kill_mode, kill, stop) = {
                let r = b.run.borrow();
                (r.kill_mode, r.kill.clone(), r.stop.clone())
            };
            if kill_mode {
                if let Some(kill) = kill {
                    kill(ui);
                }
                return;
            }
            if let Some(stop) = stop {
                stop(ui);
                // stopped but the game may hang on: the same button now ends it for good
                b.show_kill(ui);
            }
        });
        bar
    }

    pub fn set_target(&self, ui: &mut Ui, target: Target) {
        let icon = match target.icon {
            Some(icon) => icon,
            None => ui.region(),
        };
        ui.rebuild(self.icon_box, &[icon]);
        ui.set_text(self.name, &target.name);
        ui.set_text(self.meta, &target.meta);
        if self.home_mode.get() {
            let lower = target.play_label.to_lowercase();
            let mut chars = lower.chars();
            let title: String = chars.next().map(|c| c.to_uppercase().chain(chars).collect()).unwrap_or_default();
            ui.set_text(self.play_title, &title);
            ui.set_text(self.play, "");
        } else {
            ui.set_text(self.play, &target.play_label);
        }
        let menu = target.can_play_menu && !self.home_mode.get();
        ui.set_shown(self.chevron, menu);
        ui.toggle_class(self.play, "play-button-solo", !menu);
    }

    pub fn set_social_line(&self, ui: &mut Ui, text: &str) {
        ui.set_children(self.social_box, &[self.social]);
        ui.set_text(self.social, text);
    }

    /// The count line under "Mods & packs".
    pub fn set_mods_line(&self, ui: &mut Ui, text: &str) {
        ui.set_text(self.mods_line, text);
        ui.set_shown(self.mods_line, !text.is_empty());
    }

    pub fn set_status(&self, ui: &mut Ui, text: &str) {
        ui.set_text(self.status_text, text);
    }

    /// While a relaunch waits for the game to close.
    pub fn set_relaunching(&self, ui: &mut Ui, busy: bool) {
        ui.set_disable(self.relaunch_button, busy);
        ui.set_disable(self.stop_button, busy);
        ui.set_text(self.relaunch_button, if busy { "Closing..." } else { "Relaunch" });
    }

    fn show_kill(&self, ui: &mut Ui) {
        let kill = {
            let mut r = self.run.borrow_mut();
            r.kill_mode = r.kill.is_some();
            r.kill_mode
        };
        if kill {
            ui.set_text(self.stop_button, "Kill");
            widgets::tooltip(ui, self.stop_button, "Still running after Stop? End the game process right away (unsaved progress is lost).");
        }
    }

    /// The "Running" box with a timer for the selected profile (`since` = epoch millis), or hidden.
    pub fn set_running(&self, ui: &mut Ui, since: Option<i64>, stop: Option<Action>, kill: Option<Action>, stopped: bool) {
        {
            let mut r = self.run.borrow_mut();
            r.stop = stop;
            r.kill = kill;
            r.kill_mode = false;
            if let Some(t) = r.timer.take() {
                ui.dispose_animation(t);
            }
        }
        ui.set_text(self.stop_button, "Stop");
        ui.uninstall_tooltip(self.stop_button);
        if stopped {
            self.show_kill(ui);
        }
        self.set_relaunching(ui, false);
        ui.set_shown(self.running_box, since.is_some());
        let Some(since) = since else { return };
        let text = self.running_text;
        let tick = move |ui: &mut Ui| {
            let s = ((velo_net::auth::session::now_millis() - since) / 1000).max(0);
            let hours = if s >= 3600 { format!("{}:", s / 3600) } else { String::new() };
            ui.set_text(text, &format!("Running  {hours}{:02}:{:02}", (s % 3600) / 60, s % 60));
        };
        tick(ui);
        let timer = ui.timeline(vec![KeyFrame::new(1000.0, vec![]).with_action(tick)]);
        ui.set_cycle_count(timer, INDEFINITE);
        ui.play(timer);
        self.run.borrow_mut().timer = Some(timer);
    }

    pub fn play_button(&self) -> NodeId {
        self.play
    }

    pub fn progress(&self) -> NodeId {
        self.progress
    }

    pub fn status_label(&self) -> NodeId {
        self.status
    }

    /// The line under "Play" on Home's play card.
    pub fn set_play_sub(&self, ui: &mut Ui, text: &str) {
        ui.set_text(self.play_sub, text);
        ui.set_shown(self.play_sub, !text.is_empty());
    }

    /// Home's play card: the bar's own parts moved into one glass card, then `below` (the "launch into" chips).
    pub fn home_card(&self, ui: &mut Ui, below: NodeId) -> NodeId {
        if self.home_mode.get() {
            return self.rebuild_home_card(ui, below);
        }
        self.home_mode.set(true);
        for part in [self.switcher, self.options, self.play_area] {
            ui.remove(self.node, part);
        }
        ui.set_classes(self.switcher, &["button", "home-switcher"]);
        ui.set_classes(self.options, &["button", "home-mods"]);
        ui.set_max_width(self.switcher, MAX);
        // both halves of the row as tall as the row
        ui.set_max_height(self.switcher, MAX);
        ui.set_max_height(self.options, MAX);
        ui.set_hgrow(self.switcher, Priority::Always);
        let profile_row = ui.hbox(0.0, &[self.switcher, self.options]);
        ui.add_class(profile_row, "home-profile-row");
        ui.set_fill(profile_row, true);
        // Play: just the icon and "Play", centred
        ui.add_class(self.play_title, "home-play-title");
        let glyph = icons::icon(ui, "play", 24.0, Rgba::WHITE);
        let content = ui.hbox(12.0, &[glyph, self.play_title]);
        ui.set_alignment(content, Pos::Center);
        ui.set_graphic(self.play, Some(content));
        ui.set_text(self.play, "");
        ui.set_min_width(self.play, 0.0);
        ui.set_max_width(self.play, MAX);
        ui.set_classes(self.play, &["button", "home-play"]);
        ui.set_children(self.play_split, &[self.play]);
        ui.set_hgrow(self.play, Priority::Always);
        ui.set_max_width(self.play_split, MAX);
        ui.set_min_width(self.play_area, 0.0);
        ui.set_max_width(self.play_area, MAX);
        ui.set_min_height(self.progress_view, 76.0);
        self.flow(ui, profile_row, below)
    }

    /// The flowing glass card: the profile row as its top tab, Play and `below` in the body.
    fn flow(&self, ui: &mut Ui, profile_row: NodeId, below: NodeId) -> NodeId {
        let card = flow_card::create(ui, below, &[profile_row, self.play_area]);
        let holder = ui.vbox(0.0, &[card]);
        ui.add_class(holder, "home-play-card");
        holder
    }

    /// Puts the card's parts back when Home is rebuilt (the card is made fresh each time).
    fn rebuild_home_card(&self, ui: &mut Ui, below: NodeId) -> NodeId {
        for part in [self.switcher, self.options, self.play_area] {
            if let Some(old) = ui.parent(part) {
                ui.remove(old, part);
            }
        }
        let profile_row = ui.hbox(0.0, &[self.switcher, self.options]);
        ui.add_class(profile_row, "home-profile-row");
        self.flow(ui, profile_row, below)
    }

    /// Before a page is freed: if the card's parts sit in it, the (never shown) bar takes them back. Java's nodes
    /// outlive their Home; here a disposed page would free them and the next Home's card would stay empty.
    pub fn take_back(&self, ui: &mut Ui, page: NodeId) {
        if !ui.exists(page) {
            return;
        }
        for part in [self.switcher, self.options, self.play_area] {
            if ui.is_ancestor(page, part) {
                if let Some(old) = ui.parent(part) {
                    ui.remove(old, part);
                }
                ui.add(self.node, part);
            }
        }
    }

    /// True while a launch prepares (the Play button shows its progress then).
    pub fn preparing_node(&self) -> NodeId {
        self.progress_view
    }
}
