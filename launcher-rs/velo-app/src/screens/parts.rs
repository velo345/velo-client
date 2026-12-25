//! The parts of the 2026 look (`design/launcher-redesign/base.css`): every page builds its buttons, tabs, fields, rows,
//! menus, dialogs and toasts here. Colours come from `velo-ui/assets/redesign.css` (`-v-*`), so themes keep working.

use crate::app::app;
use crate::shell::popover::{self, Side};
use crate::widgets;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::prelude::*;
use velo_ui::ui_motion::EASE_OUT;

#[derive(Clone, Copy, PartialEq, Debug)]
pub enum Kind {
    /// The one red action of a page.
    Primary,
    /// The strong action next to a red one.
    White,
    Plain,
    /// No surface until hovered.
    Ghost,
    /// Velo+ only.
    Gold,
    /// Red text: delete, remove, sign out.
    Danger,
}

impl Kind {
    fn class(self) -> Option<&'static str> {
        match self {
            Kind::Primary => Some("v-primary"),
            Kind::White => Some("v-white"),
            Kind::Plain => None,
            Kind::Ghost => Some("v-ghost"),
            Kind::Gold => Some("v-gold-btn"),
            Kind::Danger => Some("v-danger"),
        }
    }

    fn ink(self) -> &'static str {
        match self {
            Kind::White => "#141114",
            Kind::Gold => "#241800",
            _ => "#ffffff",
        }
    }
}

// ---- text ----

pub fn title(ui: &mut Ui, text: &str) -> NodeId {
    widgets::label(ui, text, &["v-h1"])
}
pub fn heading(ui: &mut Ui, text: &str) -> NodeId {
    widgets::label(ui, text, &["v-h2"])
}
pub fn subheading(ui: &mut Ui, text: &str) -> NodeId {
    widgets::label(ui, text, &["v-h3"])
}
pub fn text(ui: &mut Ui, text: &str) -> NodeId {
    widgets::label(ui, text, &["v-text"])
}
pub fn strong(ui: &mut Ui, text: &str) -> NodeId {
    widgets::label(ui, text, &["v-strong"])
}
pub fn mute(ui: &mut Ui, text: &str) -> NodeId {
    widgets::label(ui, text, &["v-mute"])
}
/// 12 px muted: the second line of a row.
pub fn small(ui: &mut Ui, text: &str) -> NodeId {
    widgets::label(ui, text, &["v-small"])
}

// ---- buttons ----

/// 36 px high.
pub fn button(ui: &mut Ui, text: &str, kind: Kind, action: impl Fn(&mut Ui) + 'static) -> NodeId {
    let b = widgets::button(ui, text, &["v-btn"]);
    if let Some(class) = kind.class() {
        ui.add_class(b, class);
    }
    ui.set_min_width(b, USE_PREF_SIZE);
    fixed_height(ui, b, 36.0);
    ui.on_action(b, move |ui, _| action(ui));
    b
}

/// The height is pinned on the node as well as in the CSS, so no state or graphic can change it.
fn fixed_height(ui: &mut Ui, b: NodeId, h: f64) {
    ui.set_min_height(b, h);
    ui.set_pref_height(b, h);
    ui.set_max_height(b, h);
}

pub fn button_icon(ui: &mut Ui, icon: &str, text: &str, kind: Kind, action: impl Fn(&mut Ui) + 'static) -> NodeId {
    let b = button(ui, text, kind, action);
    let glyph = icons::icon(ui, icon, 16.0, Rgba::web(kind.ink()));
    ui.set_graphic(b, Some(glyph));
    b
}

/// 30 px high: inside rows and cards.
pub fn button_small(ui: &mut Ui, text: &str, kind: Kind, action: impl Fn(&mut Ui) + 'static) -> NodeId {
    let b = button(ui, text, kind, action);
    ui.add_class(b, "v-btn-small");
    fixed_height(ui, b, 30.0);
    b
}

/// 34 x 34, with a tooltip (also its accessible name).
pub fn icon_button(ui: &mut Ui, icon: &str, tip: &str, action: impl Fn(&mut Ui, NodeId) + 'static) -> NodeId {
    let glyph = icons::icon(ui, icon, 18.0, Rgba::web("#a59ea3"));
    let b = widgets::button(ui, "", &["v-ib"]);
    ui.set_graphic(b, Some(glyph));
    if !tip.is_empty() {
        ui.install_tooltip(b, Tooltip::new(tip).show_delay(300));
    }
    ui.on_action(b, move |ui, _| action(ui, b));
    b
}

// ---- surfaces and rows ----

/// A solid `s1` panel, radius 12, padding 14.
pub fn card(ui: &mut Ui, spacing: f64, children: &[NodeId]) -> NodeId {
    let c = ui.vbox(spacing, children);
    ui.add_class(c, "v-card");
    c
}

/// A hairline between groups.
pub fn line(ui: &mut Ui) -> NodeId {
    widgets::region(ui, &["v-line"])
}

/// A 46 px row: `lead` (icon, head), title over subtitle, then `trailing` at the right end. Clickable when `action` is
/// given.
pub fn row(ui: &mut Ui, lead: Option<NodeId>, title: &str, sub: &str, trailing: &[NodeId], action: Option<Rc<dyn Fn(&mut Ui)>>) -> NodeId {
    let head = strong(ui, title);
    let text = ui.vbox(1.0, &[head]);
    if !sub.is_empty() {
        let sub = small(ui, sub);
        ui.add(text, sub);
    }
    ui.set_alignment(text, Pos::CenterLeft);
    ui.set_min_width(text, 0.0);
    ui.set_hgrow(text, Priority::Always);
    let row = ui.hbox(10.0, &[]);
    if let Some(lead) = lead {
        ui.add(row, lead);
    }
    ui.add(row, text);
    ui.add_all(row, trailing);
    ui.add_class(row, "v-row");
    if let Some(action) = action {
        ui.set_cursor(row, Cursor::Hand);
        ui.on_mouse_clicked(row, move |ui, e| {
            if e.button == MouseButton::Primary {
                action(ui);
            }
        });
    }
    row
}

// ---- segmented tabs ----

struct Segmented {
    items: Vec<(String, NodeId)>,
    pill: NodeId,
    current: RefCell<String>,
    glide: Cell<Option<AnimationId>>,
    /// A bar rebuilt by its own switch: the pill waits on the tab it came from until the first frame.
    from: RefCell<Option<String>>,
}

/// The last switch of tabs: from, to, which way, when.
type Turn = (String, String, i32, std::time::Instant);

thread_local! {
    static TURN: RefCell<Option<Turn>> = RefCell::default();
}

/// Which way the tabs were just switched (1 = to the right), for the content that comes with the new tab.
pub fn turn() -> Option<i32> {
    TURN.with_borrow(|t| t.as_ref().filter(|t| t.3.elapsed().as_millis() < 300).map(|t| t.2))
}

/// Tabs in one bar with a pill that glides to the picked one: `items` = (id, text).
pub fn segmented(ui: &mut Ui, items: &[(&str, &str)], current: &str, on_change: impl Fn(&mut Ui, &str) + 'static) -> NodeId {
    let pill = widgets::region(ui, &["v-seg-pill"]);
    ui.set_managed(pill, false);
    ui.set_mouse_transparent(pill, true);
    let bar = ui.hbox(0.0, &[pill]);
    ui.add_class(bar, "v-seg");
    ui.set_alignment(bar, Pos::CenterLeft);
    ui.set_max_height(bar, USE_PREF_SIZE);
    ui.set_max_width(bar, USE_PREF_SIZE);
    ui.set_min_width(bar, USE_PREF_SIZE);
    let mut buttons = Vec::new();
    for (id, text) in items {
        let b = widgets::button(ui, text, &["v-seg-item"]);
        ui.add(bar, b);
        buttons.push((id.to_string(), b));
    }
    let has = |id: &str| buttons.iter().any(|(i, _)| i == id);
    let from = TURN.with_borrow(|t| t.as_ref().filter(|t| t.3.elapsed().as_millis() < 300 && t.1 == current && has(&t.0)).map(|t| t.0.clone()));
    let from = from.filter(|_| !crate::shell::motion::off());
    let seg = Rc::new(Segmented { items: buttons, pill, current: RefCell::new(current.to_string()), glide: Cell::new(None), from: RefCell::new(from.clone()) });
    let change = Rc::new(on_change);
    for (id, b) in seg.items.clone() {
        let (seg, change) = (seg.clone(), change.clone());
        ui.on_action(b, move |ui, _| {
            if *seg.current.borrow() != id {
                let old = seg.current.borrow().clone();
                let at = |x: &str| seg.items.iter().position(|i| i.0 == x);
                let way = if at(&id) > at(&old) { 1 } else { -1 };
                TURN.set(Some((old, id.clone(), way, std::time::Instant::now())));
                seg.from.take();
                select(ui, &seg, &id, true);
                change(ui, &id);
            }
        });
        // the pill follows its tab when the bar is laid out or a label changes width
        ui.set_data(b, ());
    }
    let s = seg.clone();
    ui.listen(bar, Prop::LayoutPulse, move |ui, _| {
        if s.glide.get().is_none() {
            place(ui, &s);
        }
    });
    for (_, b) in &seg.items {
        let s = seg.clone();
        ui.listen(*b, Prop::Width, move |ui, _| place(ui, &s));
    }
    ui.set_data(bar, seg.clone());
    select(ui, &seg, current, false);
    if from.is_some() {
        let current = current.to_string();
        ui.after_first_frame(move |ui| {
            seg.from.take();
            if ui.exists(seg.pill) {
                select(ui, &seg, &current, true);
            }
        });
    }
    bar
}

/// Picks a tab from outside (no callback).
pub fn set_segment(ui: &mut Ui, bar: NodeId, id: &str) {
    if let Some(seg) = ui.data::<Rc<Segmented>>(bar) {
        select(ui, &seg, id, true);
    }
}

fn place(ui: &mut Ui, seg: &Segmented) {
    let current = seg.from.borrow().clone().unwrap_or_else(|| seg.current.borrow().clone());
    if let Some((_, b)) = seg.items.iter().find(|i| i.0 == current) {
        let (x, y, w, h) = (ui.layout_x(*b), ui.layout_y(*b), ui.width(*b), ui.height(*b));
        if w > 0.0 {
            ui.resize_relocate(seg.pill, x, y, w, h);
        }
    }
}

fn select(ui: &mut Ui, seg: &Rc<Segmented>, id: &str, animate: bool) {
    *seg.current.borrow_mut() = id.to_string();
    for (i, b) in &seg.items {
        ui.toggle_class(*b, "v-seg-item-on", i == id);
    }
    if let Some(old) = seg.glide.take() {
        ui.dispose_animation(old);
    }
    let target = seg.items.iter().find(|i| i.0 == id).map(|i| i.1);
    let Some(b) = target.filter(|b| animate && !crate::shell::motion::off() && ui.width(*b) > 0.0 && ui.width(seg.pill) > 0.0) else {
        place(ui, seg);
        return;
    };
    let from = (ui.layout_x(seg.pill), ui.width(seg.pill));
    let (y, h) = (ui.layout_y(b), ui.height(b));
    let to = (ui.layout_x(b), ui.width(b));
    let at = Rc::new(Cell::new(0.0));
    let (read, pill) = (at.clone(), seg.pill);
    let glide = ui.timeline(vec![KeyFrame::new(
        220.0,
        vec![KeyValue::eased(
            Target::Double(
                Rc::new(move |ui, t| {
                    at.set(t);
                    ui.resize_relocate(pill, from.0 + (to.0 - from.0) * t, y, from.1 + (to.1 - from.1) * t, h);
                }),
                Rc::new(move |_| read.get()),
            ),
            1.0,
            EASE_OUT,
        )],
    )]);
    let s = seg.clone();
    ui.set_on_finished(glide, move |ui| {
        s.glide.set(None);
        place(ui, &s);
    });
    seg.glide.set(Some(glide));
    ui.play(glide);
}

// ---- toggle ----

struct Toggle {
    on: Cell<bool>,
    knob: NodeId,
}

/// The 38 x 22 switch.
pub fn toggle(ui: &mut Ui, on: bool, on_change: impl Fn(&mut Ui, bool) + 'static) -> NodeId {
    let knob = widgets::region(ui, &["v-toggle-knob"]);
    ui.set_child_alignment(knob, Pos::CenterLeft);
    ui.set_margin(knob, (0.0, 0.0, 0.0, 3.0));
    let node = ui.stack(&[knob]);
    ui.add_class(node, "v-toggle");
    ui.set_focus_traversable(node, true);
    let t = Rc::new(Toggle { on: Cell::new(!on), knob });
    ui.set_data(node, t.clone());
    flip(ui, node, &t, on, false);
    let change = Rc::new(on_change);
    let (t2, c2) = (t.clone(), change.clone());
    ui.on_mouse_clicked(node, move |ui, e| {
        e.consume();
        let now = !t2.on.get();
        flip(ui, node, &t2, now, true);
        c2(ui, now);
    });
    ui.on_key_pressed(node, move |ui, e| {
        if matches!(e.key, KeyCode::Space | KeyCode::Enter) {
            e.consume();
            let now = !t.on.get();
            flip(ui, node, &t, now, true);
            change(ui, now);
        }
    });
    node
}

/// Sets a switch from outside (no callback).
pub fn set_toggle(ui: &mut Ui, node: NodeId, on: bool) {
    if let Some(t) = ui.data::<Rc<Toggle>>(node) {
        flip(ui, node, &t, on, true);
    }
}

pub fn is_on(ui: &Ui, node: NodeId) -> bool {
    ui.data::<Rc<Toggle>>(node).is_some_and(|t| t.on.get())
}

fn flip(ui: &mut Ui, node: NodeId, t: &Toggle, on: bool, animate: bool) {
    if t.on.replace(on) == on {
        return;
    }
    ui.toggle_class(node, "v-toggle-on", on);
    let x = if on { 16.0 } else { 0.0 };
    if animate && !app().tour {
        let slide = ui.translate(160.0, t.knob, (None, None), (Some(x), None));
        ui.set_interpolator(slide, EASE_OUT);
        ui.play(slide);
    } else {
        ui.set_translate_x(t.knob, x);
    }
}

// ---- fields ----

/// A search box with its icon; returns (box, field). `on_change` gets the text as it is typed.
pub fn search(ui: &mut Ui, prompt: &str, on_change: impl Fn(&mut Ui, &str) + 'static) -> (NodeId, NodeId) {
    let glyph = icons::icon(ui, "search", 16.0, Rgba::web("#a59ea3"));
    let field = ui.text_field("");
    ui.set_prompt_text(field, prompt);
    ui.set_hgrow(field, Priority::Always);
    ui.set_min_width(field, 0.0);
    let node = ui.hbox(8.0, &[glyph, field]);
    ui.add_class(node, "v-search");
    ui.listen(field, Prop::Focused, move |ui, f| {
        let on = ui.is_focused(f);
        ui.toggle_class(node, "v-search-focused", on);
    });
    ui.listen(field, Prop::Text, move |ui, f| {
        let text = ui.get_text(f);
        on_change(ui, &text);
    });
    (node, field)
}

/// A one-line text field, 36 px.
pub fn field(ui: &mut Ui, value: &str, prompt: &str) -> NodeId {
    let f = ui.text_field(value);
    ui.set_prompt_text(f, prompt);
    ui.add_class(f, "v-field");
    f
}

// ---- menu ----

/// One line of a [`menu`].
#[derive(Default)]
pub struct Item {
    text: String,
    icon: Option<String>,
    lead: Option<NodeId>,
    note: String,
    selected: bool,
    danger: bool,
    line: bool,
    action: Option<Rc<dyn Fn(&mut Ui)>>,
}

impl Item {
    pub fn new(text: &str) -> Item {
        Item { text: text.into(), ..Default::default() }
    }
    /// A hairline between groups.
    pub fn line() -> Item {
        Item { line: true, ..Default::default() }
    }
    pub fn icon(mut self, name: &str) -> Item {
        self.icon = Some(name.into());
        self
    }
    /// A picture instead of an icon (a head, a server icon); 20 px fits.
    pub fn lead(mut self, node: NodeId) -> Item {
        self.lead = Some(node);
        self
    }
    /// Muted text at the right end.
    pub fn note(mut self, text: &str) -> Item {
        self.note = text.into();
        self
    }
    pub fn selected(mut self, on: bool) -> Item {
        self.selected = on;
        self
    }
    pub fn danger(mut self) -> Item {
        self.danger = true;
        self
    }
    pub fn on(mut self, action: impl Fn(&mut Ui) + 'static) -> Item {
        self.action = Some(Rc::new(action));
        self
    }
}

/// Opens a menu at `anchor`; a second click on the anchor closes it.
pub fn menu(ui: &mut Ui, anchor: NodeId, side: Side, items: Vec<Item>) {
    let list = ui.vbox(0.0, &[]);
    for item in items {
        let node = menu_item(ui, item);
        ui.add(list, node);
    }
    ui.set_min_width(list, 190.0);
    popover::show(ui, anchor, list, side, 0.0);
}

fn menu_item(ui: &mut Ui, item: Item) -> NodeId {
    if item.line {
        let l = widgets::region(ui, &["v-menu-line"]);
        ui.set_margin(l, (5.0, 6.0, 5.0, 6.0));
        return l;
    }
    let row = ui.hbox(10.0, &[]);
    ui.add_class(row, "v-menu-item");
    if item.danger {
        ui.add_class(row, "v-menu-bad");
    }
    let lead = match (item.lead, &item.icon) {
        (Some(node), _) => Some(node),
        (None, Some(name)) => Some(icons::icon(ui, name, 16.0, Rgba::web(if item.danger { "#ff6a78" } else { "#a59ea3" }))),
        _ => None,
    };
    if let Some(lead) = lead {
        ui.add(row, lead);
    }
    let text = ui.label(&item.text);
    let space = widgets::hspacer(ui);
    ui.add_all(row, &[text, space]);
    if !item.note.is_empty() {
        let note = widgets::label(ui, &item.note, &["v-menu-note"]);
        ui.add(row, note);
    }
    if item.selected {
        let tick = icons::icon(ui, "check", 15.0, Rgba::web("#a59ea3"));
        ui.add(row, tick);
    }
    if let Some(action) = item.action {
        ui.on_mouse_clicked(row, move |ui, e| {
            if e.button == MouseButton::Primary {
                popover::hide_current(ui);
                action(ui);
            }
        });
    }
    row
}

// ---- dialog ----

/// An open [`dialog`].
#[derive(Clone)]
pub struct Sheet {
    veil: NodeId,
    pub card: NodeId,
    open: Rc<Cell<bool>>,
    keys: Rc<Cell<u64>>,
    on_close: Rc<RefCell<Option<Box<dyn FnOnce(&mut Ui)>>>>,
}

impl Sheet {
    pub fn close(&self, ui: &mut Ui) {
        if !self.open.replace(false) {
            return;
        }
        let layers = app().shell().layers;
        ui.remove_handler(layers, self.keys.get());
        if let Some(f) = self.on_close.borrow_mut().take() {
            f(ui);
        }
        let veil = self.veil;
        ui.set_mouse_transparent(veil, true);
        if app().tour {
            ui.dispose(veil);
            return;
        }
        let out = ui.fade(140.0, veil, None, Some(0.0));
        ui.set_on_finished(out, move |ui| ui.dispose(veil));
        ui.play(out);
    }

    pub fn is_open(&self) -> bool {
        self.open.get()
    }

    pub fn on_close(&self, f: impl FnOnce(&mut Ui) + 'static) {
        *self.on_close.borrow_mut() = Some(Box::new(f));
    }
}

/// A dialog in the window over a dark veil: heading, close button, `body`. Escape and a click beside it close it.
/// Buttons go into `body` as the last row ([`actions`]).
pub fn dialog(ui: &mut Ui, title: &str, body: NodeId, width: f64) -> Sheet {
    let layers = app().shell().layers;
    let card = ui.vbox(16.0, &[]);
    ui.add_class(card, "v-dialog");
    ui.set_pref_width(card, width);
    ui.set_max_size(card, width, USE_PREF_SIZE);
    let veil = ui.stack(&[card]);
    ui.add_class(veil, "v-veil");
    ui.set_padding(veil, 24.0);
    let sheet = Sheet { veil, card, open: Rc::new(Cell::new(true)), keys: Rc::default(), on_close: Rc::default() };
    if !title.is_empty() {
        let head = heading(ui, title);
        ui.set_wrap_text(head, true);
        let space = widgets::hspacer(ui);
        let s = sheet.clone();
        let x = icon_button(ui, "x", "Close", move |ui, _| s.close(ui));
        ui.set_margin(x, (-6.0, -8.0, -6.0, 0.0));
        let top = ui.hbox(10.0, &[head, space, x]);
        ui.set_alignment(top, Pos::CenterLeft);
        ui.add(card, top);
    }
    ui.set_vgrow(body, Priority::Always);
    ui.add(card, body);
    let s = sheet.clone();
    ui.on_mouse_pressed(veil, move |ui, e| {
        if e.target == veil {
            s.close(ui);
        }
        e.consume();
    });
    let s = sheet.clone();
    let token = ui.add_event_filter(layers, EventType::KeyPressed, move |ui, e| {
        // only the topmost dialog answers
        if e.key == KeyCode::Escape && ui.children(layers).last() == Some(&s.veil) {
            e.consume();
            s.close(ui);
        }
    });
    sheet.keys.set(token);
    ui.add(layers, veil);
    ui.set_focus_traversable(card, true);
    ui.request_focus(card);
    if !app().tour {
        ui.set_opacity(veil, 0.0);
        ui.set_translate_y(card, 10.0);
        let fade = ui.fade(160.0, veil, None, Some(1.0));
        let up = ui.translate(240.0, card, (None, None), (None, Some(0.0)));
        ui.set_interpolator(up, EASE_OUT);
        let both = ui.parallel(vec![fade, up]);
        ui.play(both);
    }
    sheet
}

/// The button row at the end of a dialog: right aligned, the main action last.
pub fn actions(ui: &mut Ui, buttons: &[NodeId]) -> NodeId {
    let row = ui.hbox(8.0, buttons);
    ui.set_alignment(row, Pos::CenterRight);
    row
}

/// "Are you sure": Cancel and `yes`.
pub fn ask(ui: &mut Ui, title: &str, message: &str, yes: &str, danger: bool, on_yes: impl Fn(&mut Ui) + 'static) {
    let text = mute(ui, message);
    ui.set_wrap_text(text, true);
    let body = ui.vbox(20.0, &[text]);
    let slot: Rc<RefCell<Option<Sheet>>> = Rc::default();
    let s = slot.clone();
    let cancel = button(ui, "Cancel", Kind::Plain, move |ui| {
        let sheet = s.borrow().clone();
        if let Some(sheet) = sheet {
            sheet.close(ui);
        }
    });
    let s = slot.clone();
    let go = button(ui, yes, if danger { Kind::Danger } else { Kind::Primary }, move |ui| {
        let sheet = s.borrow().clone();
        if let Some(sheet) = sheet {
            sheet.close(ui);
        }
        on_yes(ui);
    });
    let row = actions(ui, &[cancel, go]);
    ui.add(body, row);
    *slot.borrow_mut() = Some(dialog(ui, title, body, 420.0));
}

// ---- toasts ----

thread_local! {
    static TOASTS: RefCell<Option<NodeId>> = const { RefCell::new(None) };
}

/// A short note at the bottom of the sidebar; gone after 3 seconds. Two at most.
pub fn toast(ui: &mut Ui, message: &str) {
    show_toast(ui, message, None);
}

/// A note with one button, for things that can be undone: stays 6 seconds.
pub fn toast_action(ui: &mut Ui, message: &str, label: &str, action: impl Fn(&mut Ui) + 'static) {
    show_toast(ui, message, Some((label.to_string(), Rc::new(action))));
}

fn show_toast(ui: &mut Ui, message: &str, act: Option<(String, Rc<dyn Fn(&mut Ui)>)>) {
    let layers = app().shell().layers;
    let holder = TOASTS.with(|t| *t.borrow()).filter(|h| ui.exists(*h) && ui.parent(*h) == Some(layers));
    let holder = holder.unwrap_or_else(|| {
        let h = ui.vbox(8.0, &[]);
        ui.set_alignment(h, Pos::BottomLeft);
        ui.set_max_size(h, 188.0, USE_PREF_SIZE);
        ui.set_pref_width(h, 188.0);
        ui.set_child_alignment(h, Pos::BottomLeft);
        ui.set_margin(h, (0.0, 0.0, 134.0, 12.0));
        ui.set_pick_on_bounds(h, false);
        ui.set_view_order(h, -20.0);
        ui.add(layers, h);
        TOASTS.with(|t| *t.borrow_mut() = Some(h));
        h
    });
    let old = ui.children(holder);
    if old.len() >= 2 {
        ui.dispose(old[0]);
    }
    let text = ui.label(message);
    ui.set_wrap_text(text, true);
    let node = ui.vbox(8.0, &[text]);
    ui.add_class(node, "v-toast");
    let stay = if act.is_some() { 6000.0 } else { 3000.0 };
    let gone = Rc::new(Cell::new(false));
    if let Some((label, action)) = act {
        let g = gone.clone();
        let b = button_small(ui, &label, Kind::Plain, move |ui| {
            if !g.replace(true) {
                action(ui);
                fade_toast(ui, node);
            }
        });
        ui.set_max_width(b, MAX);
        ui.add(node, b);
    } else {
        ui.set_mouse_transparent(node, true);
    }
    ui.add(holder, node);
    if !app().tour {
        ui.set_opacity(node, 0.0);
        ui.set_translate_x(node, -12.0);
        let fade = ui.fade(180.0, node, None, Some(1.0));
        let slide = ui.translate(240.0, node, (None, None), (Some(0.0), None));
        ui.set_interpolator(slide, EASE_OUT);
        let both = ui.parallel(vec![fade, slide]);
        ui.play(both);
    }
    widgets::later(ui, stay, move |ui| {
        if ui.exists(node) && !gone.replace(true) {
            fade_toast(ui, node);
        }
    });
}

fn fade_toast(ui: &mut Ui, node: NodeId) {
    let out = ui.fade(180.0, node, None, Some(0.0));
    ui.set_on_finished(out, move |ui| ui.dispose(node));
    ui.play(out);
}

// ---- top bar ----

/// Puts a page's own controls into the top bar (tabs, New, Add...), left of the search. Call it from the page's
/// `show`; the next page clears them.
pub fn page_tools(ui: &mut Ui, nodes: &[NodeId]) {
    app().shell().top_bar.set_tools(ui, nodes);
}

/// Changes the page title in the top bar (a page's own name is set by the shell).
pub fn page_title(ui: &mut Ui, title: &str) {
    app().shell().top_bar.set_title(ui, title);
}

// ---- page shells ----

/// The X at the top right of every panel opened from the top bar (News, Settings, Customize, ...).
pub fn close_button(ui: &mut Ui) -> NodeId {
    let b = icon_button(ui, "x", "Close", |ui, _| app().close_panel(ui));
    ui.add_class(b, "v-close");
    b
}

/// A page's own header inside its panel: the big title, then `tools` at the right end. Hides the bar's title.
pub fn page_header(ui: &mut Ui, title: &str, tools: &[NodeId]) -> NodeId {
    let head = widgets::label(ui, title, &["pg-title"]);
    ui.set_min_width(head, USE_PREF_SIZE);
    let space = widgets::hspacer(ui);
    let row = ui.hbox(10.0, &[head, space]);
    ui.add_all(row, tools);
    ui.set_alignment(row, Pos::CenterLeft);
    row
}

/// Shows `body` as a panel at the right side of the window, the place behind it free on the left.
pub fn side_page(app: &std::rc::Rc<crate::app::App>, ui: &mut Ui, body: NodeId, width: f64) {
    ui.add_class(body, "pg-panel");
    ui.set_min_width(body, 0.0);
    ui.set_pref_width(body, width);
    ui.set_max_width(body, width);
    let page = ui.hbox(0.0, &[body]);
    ui.set_hgrow(body, Priority::Always);
    ui.set_alignment(page, Pos::TopRight);
    ui.set_pick_on_bounds(page, false);
    app.set_content(ui, page);
    app.unframe(ui);
    app.shell().top_bar.set_title(ui, "");
}

// ---- chevron row for a choice ----

/// What a drop-down would do, as a row value with a chevron that opens the list: `combo` stays the holder of the
/// value (its listeners and action fire as before) and is not shown itself.
pub fn choice(ui: &mut Ui, title: &str, combo: NodeId) -> NodeId {
    // with nothing picked the row shows what is asked for
    let empty = title.to_string();
    let value = ui.combo_value(combo).map_or_else(|| empty.clone(), |v| v.to_string());
    let b = widgets::button(ui, &value, &["v-btn", "v-choice"]);
    let chevron = icons::icon(ui, "chevron-right", 14.0, Rgba::web("#a59ea3"));
    ui.set_graphic(b, Some(chevron));
    ui.set_content_display(b, ContentDisplay::Right);
    ui.set_min_width(b, USE_PREF_SIZE);
    ui.listen(combo, Prop::Value, move |ui, c| {
        let value = ui.combo_value(c).map_or_else(|| empty.clone(), |v| v.to_string());
        if ui.exists(b) {
            ui.set_text(b, &value);
        }
    });
    let title = title.to_string();
    ui.on_action(b, move |ui, _| choice_list(ui, &title, combo));
    b
}

fn choice_list(ui: &mut Ui, title: &str, combo: NodeId) {
    let items = ui.combo_value(combo).map(|v| v.to_string()).unwrap_or_default();
    let slot: Rc<RefCell<Option<Sheet>>> = Rc::default();
    let list = ui.vbox(2.0, &[]);
    let mut picked = None;
    for (i, item) in ui.items(combo).into_iter().enumerate() {
        let name = text(ui, &item);
        let space = widgets::hspacer(ui);
        let line = ui.hbox(10.0, &[name, space]);
        ui.add_class(line, "v-row");
        ui.add_class(line, "pg-choice-row");
        if *item == *items {
            let tick = icons::icon(ui, "check", 15.0, Rgba::web("#f5f1f0"));
            ui.add(line, tick);
            ui.add_class(line, "v-row-on");
            picked = Some(line);
        }
        ui.set_cursor(line, Cursor::Hand);
        ui.set_focus_traversable(line, true);
        let s = slot.clone();
        let pick: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| {
            let sheet = s.borrow().clone();
            if let Some(sheet) = sheet {
                sheet.close(ui);
            }
            ui.select_index(combo, Some(i));
        });
        let p = pick.clone();
        ui.on_mouse_clicked(line, move |ui, e| {
            if e.button == MouseButton::Primary {
                p(ui);
            }
        });
        ui.on_key_pressed(line, move |ui, e| {
            if matches!(e.key, KeyCode::Space | KeyCode::Enter) {
                e.consume();
                pick(ui);
            }
        });
        ui.add(list, line);
    }
    let count = ui.children(list).len();
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    let height = (count as f64 * 42.0 + 4.0).min(420.0);
    ui.set_pref_height(scroll, height);
    ui.set_max_height(scroll, height);
    let sheet = dialog(ui, title, scroll, 400.0);
    *slot.borrow_mut() = Some(sheet);
    if let Some(line) = picked.filter(|_| count > 10) {
        ui.run_later(move |ui| {
            if ui.exists(line) {
                ui.scroll_to_node(scroll, line);
            }
        });
    }
}
