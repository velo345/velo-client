//! The sidebar: logo, the pages, the dock (the picked profile with a small Play, on every page but Home) and the account row.

use crate::{res, widgets};
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::prelude::*;
use velo_ui::ui_motion::EASE_OUT;
use velo_ui::world::{self, World};

pub const WIDTH: f64 = 212.0;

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
    name: NodeId,
    plan: NodeId,
}

pub struct NavRail {
    pub node: NodeId,
    nav: NodeId,
    pill: NodeId,
    items: Vec<Item>,
    dock: Dock,
    account: Account,
    active: RefCell<String>,
    glide: Cell<Option<AnimationId>>,
}

const PAGES: [Option<(&str, &str, &str)>; 13] = [
    Some(("home", "Home", "home")),
    Some(("library", "Profiles", "layers")),
    Some(("servers", "Servers", "server")),
    Some(("friends", "Friends", "users")),
    None,
    Some(("locker", "Locker", "hanger")),
    Some(("store", "Store", "bag")),
    None,
    Some(("clips", "Clips", "clip")),
    Some(("news", "News", "news")),
    Some(("customize", "Customize", "palette")),
    Some(("settings", "Settings", "gear")),
    Some(("testing", "Testing", "bug")),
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
    // Home has the big one
    ui.set_opacity(node, 0.0);
    ui.set_translate_y(node, 16.0);
    ui.set_mouse_transparent(node, true);
    ui.set_disable(button, true);
    let go = host.navigate;
    for part in [frame, words] {
        ui.set_cursor(part, Cursor::Hand);
        ui.on_mouse_clicked(part, move |ui, _| go(ui, "home"));
    }
    Dock { node, thumb, name, line, button, mode: Cell::new(DockMode::Play), shown: Cell::new(false), moving: Cell::new(None) }
}

fn build_account(ui: &mut Ui, host: &Host) -> Account {
    let head = ui.stack(&[]);
    widgets::fixed(ui, head, 28.0, 28.0);
    widgets::round_clip(ui, head, 28.0, 28.0, 10.0);
    let name = widgets::label(ui, "", &["v-strong"]);
    let plan = widgets::label(ui, "", &["v-small"]);
    let words = ui.vbox(0.0, &[name, plan]);
    ui.set_alignment(words, Pos::CenterLeft);
    ui.set_min_width(words, 0.0);
    ui.set_hgrow(words, Priority::Always);
    let chevron = icons::icon(ui, "up", 14.0, Rgba::web("#77707a"));
    let row = ui.hbox(10.0, &[head, words, chevron]);
    ui.add_class(row, "v-side-row");
    ui.set_alignment(row, Pos::CenterLeft);
    ui.set_min_height(row, 40.0);
    ui.set_pref_height(row, 40.0);
    ui.set_max_height(row, 40.0);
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
    Account { row, head, name, plan }
}

impl NavRail {
    pub fn new(ui: &mut Ui, host: Host, tester: bool) -> Rc<NavRail> {
        let logo = ui.image_view(res::resource("logo.png", 52.0, 52.0));
        ui.set_fit_width(logo, 26.0);
        ui.set_fit_height(logo, 26.0);
        let word = widgets::label(ui, "Velo", &["v-brand"]);
        let brand = ui.hbox(10.0, &[logo, word]);
        ui.set_alignment(brand, Pos::CenterLeft);
        ui.set_padding(brand, (0.0, 10.0, 0.0, 10.0));
        ui.set_min_height(brand, 36.0);
        ui.set_max_height(brand, 36.0);
        ui.set_margin(brand, (0.0, 0.0, 6.0, 0.0));
        ui.set_cursor(brand, Cursor::Hand);
        let go = host.navigate;
        ui.on_mouse_clicked(brand, move |ui, _| go(ui, "home"));

        let pill = widgets::region(ui, &["v-nav-pill"]);
        ui.set_managed(pill, false);
        ui.set_mouse_transparent(pill, true);
        let nav = ui.vbox(2.0, &[pill]);
        let mut items = Vec::new();
        for page in PAGES {
            let Some((id, name, icon)) = page else {
                // a thin hairline between the groups, no headings
                let line = widgets::region(ui, &["v-line"]);
                ui.set_margin(line, (6.0, 10.0, 6.0, 10.0));
                ui.add(nav, line);
                continue;
            };
            if id == "testing" && !tester {
                continue;
            }
            let button = widgets::button(ui, name, &["v-nav", "no-motion"]);
            let glyph = icons::icon(ui, icon, 18.0, Rgba::web("#a59ea3"));
            ui.set_graphic(button, Some(glyph));
            ui.on_action(button, move |ui, _| go(ui, id));
            let dot = widgets::region(ui, &["v-nav-dot"]);
            ui.set_mouse_transparent(dot, true);
            ui.set_visible(dot, false);
            let row = ui.stack(&[button, dot]);
            ui.set_child_alignment(dot, Pos::CenterRight);
            ui.set_margin(dot, (0.0, 16.0, 0.0, 0.0));
            ui.add(nav, row);
            items.push(Item { id, button, dot });
        }

        let space = widgets::vspacer(ui);
        let dock = build_dock(ui, &host);
        let account = build_account(ui, &host);
        ui.set_margin(account.row, (6.0, 0.0, 0.0, 0.0));
        let node = ui.vbox(0.0, &[brand, nav, space, dock.node, account.row]);
        ui.add_class(node, "v-side");
        ui.set_min_width(node, WIDTH);
        ui.set_pref_width(node, WIDTH);
        ui.set_max_width(node, WIDTH);
        let rail = Rc::new(NavRail { node, nav, pill, items, dock, account, active: RefCell::default(), glide: Cell::new(None) });
        // the pill keeps its row when the window or the font size changes
        let r = rail.clone();
        ui.listen(nav, Prop::Height, move |ui, _| r.place(ui));
        let r = rail.clone();
        ui.listen(nav, Prop::Width, move |ui, _| r.place(ui));
        rail
    }

    /// The account row at the bottom.
    pub fn account(&self) -> NodeId {
        self.account.row
    }

    /// A page's row (the launcher tour lights it up).
    pub fn item_node(&self, id: &str) -> Option<NodeId> {
        self.items.iter().find(|i| i.id == id).map(|i| i.button)
    }

    /// Where the active page's row lies in the list.
    fn row(&self, ui: &Ui) -> Option<(f64, f64, f64)> {
        let active = self.active.borrow();
        let holder = self.items.iter().find(|i| i.id == *active).and_then(|i| ui.parent(i.button))?;
        Some((ui.layout_y(holder), ui.width(holder), ui.height(holder)))
    }

    fn place(&self, ui: &mut Ui) {
        if let Some((y, w, h)) = self.row(ui) {
            if let Some(old) = self.glide.take() {
                ui.dispose_animation(old);
            }
            ui.resize_relocate(self.pill, 0.0, y, w, h);
        }
    }

    /// Marks the page's row: the quiet surface glides there. A page without a row leaves nothing marked.
    pub fn set_active(self: &Rc<Self>, ui: &mut Ui, page: &str) {
        *self.active.borrow_mut() = page.to_string();
        for item in &self.items {
            ui.toggle_class(item.button, "v-nav-on", item.id == page);
        }
        self.show_dock(ui, page != "home");
        let Some((y, w, h)) = self.row(ui) else {
            ui.set_visible(self.pill, false);
            return;
        };
        let was_shown = ui.is_visible(self.pill) && ui.height(self.pill) > 0.0;
        ui.set_visible(self.pill, true);
        if !was_shown || h <= 0.0 || crate::app::app().tour {
            self.place(ui);
            return;
        }
        if let Some(old) = self.glide.take() {
            ui.dispose_animation(old);
        }
        let pill = self.pill;
        ui.resize(pill, w, h);
        if (ui.layout_y(pill) - y).abs() < 0.5 {
            return;
        }
        let to = Target::Double(Rc::new(move |ui: &mut Ui, v: f64| ui.set_layout_y(pill, v)), Rc::new(move |ui: &Ui| ui.layout_y(pill)));
        let glide = ui.timeline(vec![KeyFrame::new(200.0, vec![KeyValue::eased(to, y, EASE_OUT)])]);
        self.glide.set(Some(glide));
        ui.play(glide);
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
        ui.set_shown(self.account.plan, !plan.is_empty());
    }

    // ---- the dock ----

    fn show_dock(&self, ui: &mut Ui, on: bool) {
        let dock = &self.dock;
        if dock.shown.replace(on) == on {
            return;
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
            return;
        }
        let fade = ui.fade(250.0, dock.node, None, Some(opacity));
        let slide = ui.translate(350.0, dock.node, (None, None), (None, Some(y)));
        ui.set_interpolator(slide, EASE_OUT);
        let both = ui.parallel(vec![fade, slide]);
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
    }
}
