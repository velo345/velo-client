//! The bar at the bottom: the pages, the open one spelled out. Beside it, while a game starts or runs and Home is not
//! on screen, the picked profile with its Cancel / Stop. The account chip is built here and sits in the top bar.

use crate::widgets;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::prelude::*;
use velo_ui::ui_motion::EASE_OUT;
use velo_ui::world::{self, World};

pub struct Host {
    pub navigate: fn(&mut Ui, &str),
    pub open_account_menu: fn(&mut Ui, NodeId),
    /// The dock's button: play, cancel the start, or stop the game - whatever it shows.
    pub dock_action: fn(&mut Ui),
}

/// What the dock's button does right now.
#[derive(Clone, Copy, PartialEq, Debug)]
pub enum DockMode {
    Play,
    Cancel,
    Stop,
}

struct Item {
    id: &'static str,
    name: &'static str,
    button: NodeId,
    dot: NodeId,
}

struct Dock {
    node: NodeId,
    thumb: NodeId,
    name: NodeId,
    line: NodeId,
    button: NodeId,
    mode: Cell<DockMode>,
    shown: Cell<bool>,
    moving: Cell<Option<AnimationId>>,
}

struct Account {
    row: NodeId,
    head: NodeId,
    badges: NodeId,
    name: NodeId,
    plan: NodeId,
}

pub struct NavRail {
    /// The whole bottom strip.
    pub node: NodeId,
    items: Vec<Item>,
    dock: Dock,
    account: Account,
    active: RefCell<String>,
    turn: Cell<u64>,
    grow: Cell<Option<AnimationId>>,
}

const PAGES: [(&str, &str, &str); 8] = [
    ("home", "Home", "home"),
    ("servers", "Servers", "server"),
    ("library", "Profiles", "layers"),
    ("friends", "Friends", "users"),
    ("locker", "Locker", "hanger"),
    ("store", "Store", "bag"),
    ("clips", "Clips", "clip"),
    ("testing", "Testing", "bug"),
];

fn dock_glyph(ui: &mut Ui, mode: DockMode) -> NodeId {
    match mode {
        DockMode::Play => icons::icon(ui, "play", 15.0, Rgba::WHITE),
        DockMode::Cancel => icons::icon(ui, "x", 16.0, Rgba::WHITE),
        DockMode::Stop => {
            let square = widgets::region(ui, &["v-stop-square"]);
            widgets::fixed(ui, square, 11.0, 11.0);
            square
        }
    }
}

fn build_dock(ui: &mut Ui, host: &Host) -> Dock {
    let thumb = ui.image_view(None);
    ui.set_smooth(thumb, false);
    ui.set_fit_width(thumb, 40.0);
    ui.set_fit_height(thumb, 40.0);
    let frame = ui.stack(&[thumb]);
    widgets::fixed(ui, frame, 40.0, 40.0);
    widgets::round_clip(ui, frame, 40.0, 40.0, 14.0);
    let name = widgets::label(ui, "", &["v-strong"]);
    let line = widgets::label(ui, "", &["v-small"]);
    let words = ui.vbox(1.0, &[name, line]);
    ui.set_alignment(words, Pos::CenterLeft);
    ui.set_min_width(words, 0.0);
    ui.set_hgrow(words, Priority::Always);
    let button = widgets::button(ui, "", &["v-dock-play"]);
    let glyph = dock_glyph(ui, DockMode::Play);
    ui.set_graphic(button, Some(glyph));
    widgets::tooltip(ui, button, "Play");
    let act = host.dock_action;
    ui.on_action(button, move |ui, _| act(ui));
    let node = ui.hbox(10.0, &[frame, words, button]);
    ui.add_class(node, "v-dock");
    // only while a game starts or runs, off Home
    ui.set_opacity(node, 0.0);
    ui.set_translate_y(node, 16.0);
    ui.set_shown(node, false);
    ui.set_max_width(node, USE_PREF_SIZE);
    ui.set_min_width(node, 220.0);
    ui.set_mouse_transparent(node, true);
    ui.set_disable(button, true);
    let go = host.navigate;
    for part in [frame, words] {
        ui.set_cursor(part, Cursor::Hand);
        ui.on_mouse_clicked(part, move |ui, _| go(ui, "home"));
    }
    Dock { node, thumb, name, line, button, mode: Cell::new(DockMode::Play), shown: Cell::new(false), moving: Cell::new(None) }
}

/// The slots' widths at `t` between where they were and where they go. Whole pixels counted from the left, so
/// the icons don't tremble and the bar's width only moves one way.
fn spread(ui: &mut Ui, moves: &[(NodeId, f64, f64)], t: f64) {
    let (mut sum, mut edge) = (0.0, 0.0f64);
    for &(button, from, to) in moves {
        sum += from + (to - from) * t;
        let width = sum.round() - edge;
        edge = sum.round();
        ui.set_pref_width(button, width);
        ui.set_max_width(button, width);
    }
}

fn build_account(ui: &mut Ui, host: &Host) -> Account {
    let head = ui.stack(&[]);
    widgets::fixed(ui, head, 24.0, 24.0);
    widgets::round_clip(ui, head, 24.0, 24.0, 5.0);
    let name = widgets::label(ui, "", &["v-strong"]);
    let plan = widgets::label(ui, "", &["v-small"]);
    let words = ui.vbox(0.0, &[name, plan]);
    ui.set_alignment(words, Pos::CenterLeft);
    ui.set_min_width(words, USE_PREF_SIZE);
    let chevron = icons::icon(ui, "up", 14.0, Rgba::web("#77707a"));
    ui.set_shown(plan, false);
    ui.set_shown(chevron, false);
    let badges = ui.hbox(0.0, &[]);
    ui.set_alignment(badges, Pos::Center);
    ui.set_min_width(badges, USE_PREF_SIZE);
    ui.set_shown(badges, false);
    let row = ui.hbox(8.0, &[head, badges, words, chevron]);
    ui.add_class(row, "v-side-row");
    ui.set_alignment(row, Pos::CenterLeft);
    ui.set_min_height(row, 34.0);
    ui.set_pref_height(row, 34.0);
    ui.set_max_height(row, 34.0);
    ui.set_focus_traversable(row, true);
    let open = host.open_account_menu;
    ui.on_mouse_clicked(row, move |ui, e| {
        if e.button == MouseButton::Primary {
            open(ui, row);
        }
    });
    ui.on_key_pressed(row, move |ui, e| {
        if matches!(e.key, KeyCode::Space | KeyCode::Enter) {
            e.consume();
            open(ui, row);
        }
    });
    Account { row, head, badges, name, plan }
}

impl NavRail {
    pub fn new(ui: &mut Ui, host: Host, tester: bool) -> Rc<NavRail> {
        let slots = ui.hbox(2.0, &[]);
        ui.add_class(slots, "v-slots");
        ui.set_alignment(slots, Pos::Center);
        ui.set_max_size(slots, USE_PREF_SIZE, USE_PREF_SIZE);
        let go = host.navigate;
        let mut items = Vec::new();
        for (id, name, icon) in PAGES {
            if id == "testing" && !tester {
                continue;
            }
            let button = widgets::button(ui, "", &["v-slot", "no-motion"]);
            let glyph = icons::icon(ui, icon, 21.0, Rgba::web("#cfccc5"));
            ui.set_graphic(button, Some(glyph));
            ui.set_text_overrun(button, Overrun::Clip);
            // the icon stays where it is while the slot opens and closes: the name is uncovered beside it
            ui.set_alignment(button, Pos::CenterLeft);
            ui.on_action(button, move |ui, _| go(ui, id));
            let dot = widgets::region(ui, &["v-nav-dot"]);
            ui.set_mouse_transparent(dot, true);
            ui.set_visible(dot, false);
            let slot = ui.stack(&[button, dot]);
            ui.set_child_alignment(dot, Pos::TopRight);
            ui.set_margin(dot, (8.0, 12.0, 0.0, 0.0));
            ui.add(slots, slot);
            items.push(Item { id, name, button, dot });
        }

        let dock = build_dock(ui, &host);
        let account = build_account(ui, &host);
        let node = ui.hbox(10.0, &[slots, dock.node]);
        ui.set_alignment(node, Pos::Center);
        ui.set_max_size(node, USE_PREF_SIZE, USE_PREF_SIZE);
        ui.set_pick_on_bounds(node, false);
        Rc::new(NavRail { node, items, dock, account, active: RefCell::default(), grow: Cell::new(None), turn: Cell::new(0) })
    }

    /// The account chip (the top bar holds it).
    pub fn account(&self) -> NodeId {
        self.account.row
    }

    /// The page in slot `index`, counted from the left (the number keys).
    pub fn page_at(&self, index: usize) -> Option<&'static str> {
        self.items.get(index).map(|i| i.id)
    }

    /// A page's slot (the launcher tour lights it up).
    pub fn item_node(&self, id: &str) -> Option<NodeId> {
        self.items.iter().find(|i| i.id == id).map(|i| i.button)
    }

    /// Marks the page's slot: it opens up and spells its name, the one left behind closes.
    pub fn set_active(self: &Rc<Self>, ui: &mut Ui, page: &str) {
        let before = self.active.replace(page.to_string());
        self.sync_dock_shown(ui);
        if before == page {
            return;
        }
        if let Some(old) = self.grow.take() {
            ui.dispose_animation(old);
        }
        let turn = self.turn.get() + 1;
        self.turn.set(turn);
        // every slot changes state first, then one layout measures them all: a click in the middle of a move
        // starts from the widths on screen
        let from: Vec<f64> = self.items.iter().map(|i| ui.width(i.button)).collect();
        for item in &self.items {
            let on = item.id == page;
            ui.toggle_class(item.button, "v-slot-on", on);
            ui.set_text(item.button, if on { item.name } else { "" });
            ui.set_pref_width(item.button, USE_COMPUTED_SIZE);
            ui.set_max_width(item.button, USE_COMPUTED_SIZE);
        }
        let shown = from.iter().all(|w| *w > 1.0) && self.items.first().is_some_and(|i| ui.window_of(i.button).is_some());
        if !shown || crate::app::app().tour {
            return;
        }
        ui.layout();
        let moves: Rc<Vec<(NodeId, f64, f64)>> = Rc::new(self.items.iter().zip(&from).map(|(i, w)| (i.button, *w, ui.width(i.button))).collect());
        let at = Rc::new(Cell::new(0.0));
        spread(ui, &moves, 0.0);
        ui.layout();
        // the page is built right after this: the move starts once it has been painted, else its first
        // frames are lost in that long frame
        let rail = self.clone();
        ui.after_first_frame(move |ui| {
            if rail.turn.get() != turn {
                return;
            }
            let (set_at, set_moves) = (at.clone(), moves.clone());
            let set = move |ui: &mut Ui, t: f64| {
                set_at.set(t);
                spread(ui, &set_moves, t);
            };
            let target = Target::Double(Rc::new(set), Rc::new(move |_: &Ui| at.get()));
            let grow = ui.timeline(vec![KeyFrame::new(240.0, vec![KeyValue::eased(target, 1.0, EASE_OUT)])]);
            rail.grow.set(Some(grow));
            ui.play(grow);
        });
    }

    /// Fills a slot with the accent colour: something new there wants a look.
    pub fn set_highlight(&self, ui: &mut Ui, page: &str, on: bool) {
        if let Some(button) = self.item_node(page) {
            if on {
                ui.add_class(button, "v-slot-new");
            } else {
                ui.remove_class(button, "v-slot-new");
            }
        }
    }

    /// A small dot on a page's row (unread news, friend requests).
    pub fn set_dot(&self, ui: &mut Ui, page: &str, show: bool) {
        if let Some(item) = self.items.iter().find(|i| i.id == page) {
            if ui.is_visible(item.dot) == show {
                return;
            }
            ui.set_visible(item.dot, show);
            if show && !crate::app::app().tour && ui.window_of(item.dot).is_some() {
                // appears small and fades in (short, no overshoot)
                ui.set_opacity(item.dot, 0.0);
                ui.set_scale_x(item.dot, 0.4);
                ui.set_scale_y(item.dot, 0.4);
                let fade = ui.fade(160.0, item.dot, None, Some(1.0));
                let sx = ui.scale_transition(160.0, item.dot, (None, None), (Some(1.0), Some(1.0)));
                ui.set_interpolator(sx, EASE_OUT);
                let both = ui.parallel(vec![fade, sx]);
                ui.play(both);
            } else {
                ui.set_opacity(item.dot, 1.0);
                ui.set_scale_x(item.dot, 1.0);
                ui.set_scale_y(item.dot, 1.0);
            }
        }
    }

    pub fn set_account(&self, ui: &mut Ui, head: NodeId, name: &str, plan: &str) {
        ui.rebuild(self.account.head, &[head]);
        ui.set_text(self.account.name, name);
        ui.set_text(self.account.plan, plan);
    }

    /// The worn badges in front of the name; `None` while signed out.
    pub fn set_badges(&self, ui: &mut Ui, badges: Option<NodeId>) {
        ui.set_shown(self.account.badges, badges.is_some());
        ui.rebuild(self.account.badges, badges.as_slice());
    }

    // ---- the dock ----

    fn sync_dock_shown(&self, ui: &mut Ui) {
        let on = self.dock.mode.get() != DockMode::Play && *self.active.borrow() != "home";
        let dock = &self.dock;
        if dock.shown.replace(on) == on {
            return;
        }
        if on {
            ui.set_shown(dock.node, true);
        }
        ui.set_mouse_transparent(dock.node, !on);
        ui.set_disable(dock.button, !on);
        if let Some(old) = dock.moving.take() {
            ui.dispose_animation(old);
        }
        let (opacity, y) = if on { (1.0, 0.0) } else { (0.0, 16.0) };
        if crate::app::app().tour {
            ui.set_opacity(dock.node, opacity);
            ui.set_translate_y(dock.node, y);
            ui.set_shown(dock.node, on);
            return;
        }
        let fade = ui.fade(250.0, dock.node, None, Some(opacity));
        let slide = ui.translate(350.0, dock.node, (None, None), (None, Some(y)));
        ui.set_interpolator(slide, EASE_OUT);
        let both = ui.parallel(vec![fade, slide]);
        if !on {
            let node = dock.node;
            ui.set_on_finished(both, move |ui| ui.set_shown(node, false));
        }
        dock.moving.set(Some(both));
        ui.play(both);
    }

    /// The picked profile: its world, name and version.
    pub fn set_dock_profile(&self, ui: &mut Ui, world: &World, name: &str) {
        ui.set_image(self.dock.thumb, world::thumbnail(world, 40, 40, world::THUMB_FOCUS));
        ui.set_text(self.dock.name, name);
    }

    /// The small line under the name (the version, or what a start is doing) and what the button does.
    pub fn set_dock_state(&self, ui: &mut Ui, line: &str, mode: DockMode) {
        ui.set_text(self.dock.line, line);
        if self.dock.mode.replace(mode) == mode {
            return;
        }
        let glyph = dock_glyph(ui, mode);
        ui.set_graphic(self.dock.button, Some(glyph));
        let tip = match mode {
            DockMode::Play => "Play",
            DockMode::Cancel => "Cancel",
            DockMode::Stop => "Stop the game",
        };
        widgets::tooltip(ui, self.dock.button, tip);
        self.sync_dock_shown(ui);
    }
}
