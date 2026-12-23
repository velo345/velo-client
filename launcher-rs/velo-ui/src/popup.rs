//! Popups, tooltips and context menus: `javafx.stage.Popup`, `Tooltip`, `ContextMenu`, dropdown lists and dialogs.
//! They are in-window overlays: a root node placed over the page, drawn and picked first.

use std::rc::Rc;
use std::time::{Duration, Instant};

use crate::geom::{Bounds, Pos};
use crate::node::{NodeId, Prop};
use crate::ui::{Ui, WindowId};

#[derive(Clone, Copy, PartialEq, Eq, Hash, Debug)]
pub struct PopupId(pub usize);

#[derive(Clone)]
pub struct PopupOptions {
    /// Closes on a press outside, on Escape (when `hide_on_escape`) and when the window loses focus.
    pub auto_hide: bool,
    pub hide_on_escape: bool,
    /// Blocks the page behind it (dialogs); `scrim` is a style class for the dimmed layer behind, if any.
    pub modal: bool,
    pub scrim_class: Option<String>,
    /// `popup.show(owner, x, y)` positions are relative to the window scene.
    pub keep_inside: bool,
}

impl Default for PopupOptions {
    fn default() -> Self {
        PopupOptions { auto_hide: false, hide_on_escape: false, modal: false, scrim_class: None, keep_inside: false }
    }
}

pub(crate) struct PopupData {
    pub id: PopupId,
    pub window: WindowId,
    pub root: NodeId,
    pub scrim: Option<NodeId>,
    pub x: f64,
    pub y: f64,
    pub opts: PopupOptions,
    pub owner: Option<NodeId>,
    pub on_hidden: Option<Rc<dyn Fn(&mut Ui)>>,
    pub shown_at: Instant,
}

#[derive(Default)]
pub struct Popups {
    pub(crate) list: Vec<PopupData>,
    next: usize,
    tooltip: TooltipState,
}

#[derive(Default)]
struct TooltipState {
    /// The node the pointer rests on and when it arrived.
    pending: Option<(NodeId, Instant)>,
    shown: Option<(PopupId, NodeId)>,
    pos: (f64, f64),
    window: Option<WindowId>,
}

/// `javafx.scene.control.Tooltip`
#[derive(Clone)]
pub struct Tooltip {
    pub text: Rc<str>,
    pub show_delay_ms: u64,
    pub hide_delay_ms: u64,
    pub wrap_text: bool,
    pub style: Option<Rc<str>>,
}

impl Tooltip {
    pub fn new(text: &str) -> Tooltip {
        Tooltip { text: text.into(), show_delay_ms: 1000, hide_delay_ms: 200, wrap_text: false, style: None }
    }
    pub fn show_delay(mut self, ms: u64) -> Tooltip {
        self.show_delay_ms = ms;
        self
    }
}

/// `MenuItem` / `SeparatorMenuItem` / `CustomMenuItem`.
#[derive(Clone)]
pub struct MenuItem {
    pub text: String,
    pub on_action: Option<Rc<dyn Fn(&mut Ui)>>,
    pub disabled: bool,
    pub separator: bool,
    pub style_classes: Vec<String>,
    pub style: String,
    pub graphic: Option<NodeId>,
    /// A custom node as the whole item (`CustomMenuItem`).
    pub content: Option<NodeId>,
    pub hide_on_click: bool,
}

impl MenuItem {
    pub fn new(text: &str) -> MenuItem {
        MenuItem { text: text.into(), on_action: None, disabled: false, separator: false, style_classes: Vec::new(), style: String::new(), graphic: None, content: None, hide_on_click: true }
    }
    pub fn separator() -> MenuItem {
        MenuItem { separator: true, ..MenuItem::new("") }
    }
    pub fn action(mut self, f: impl Fn(&mut Ui) + 'static) -> MenuItem {
        self.on_action = Some(Rc::new(f));
        self
    }
    pub fn disabled(mut self, d: bool) -> MenuItem {
        self.disabled = d;
        self
    }
}

impl Ui {
    pub(crate) fn wake_loop(&self) {
        self.wake_public();
    }

    /// Shows `root` as a popup at (x, y) in the window's scene; it is sized to its preferred size.
    pub fn show_popup(&mut self, win: WindowId, root: NodeId, x: f64, y: f64, opts: PopupOptions) -> PopupId {
        let id = PopupId(self.popups.next);
        self.popups.next += 1;
        let mut scrim = None;
        if let Some(class) = &opts.scrim_class {
            let s = self.region();
            self.add_class(s, class);
            self.n_mut(s).internal = true;
            scrim = Some(s);
        }
        let data = PopupData { id, window: win, root, scrim, x, y, opts, owner: None, on_hidden: None, shown_at: Instant::now() };
        self.popups.list.push(data);
        if let Some(s) = scrim {
            self.windows[win.0].overlays.push(s);
        }
        self.windows[win.0].overlays.push(root);
        self.mark_style(root);
        self.request_layout(root);
        self.set_pseudo_bit(root, crate::node::pseudo::SHOWING, true);
        self.request_paint(root);
        self.notify_scene(root);
        id
    }

    pub fn popup_root(&self, id: PopupId) -> Option<NodeId> {
        self.popups.list.iter().find(|p| p.id == id).map(|p| p.root)
    }

    /// The dimming layer of a modal popup.
    pub fn scrim_of(&self, id: PopupId) -> Option<NodeId> {
        self.popups.list.iter().find(|p| p.id == id).and_then(|p| p.scrim)
    }

    pub fn popup_showing(&self, id: PopupId) -> bool {
        self.popups.list.iter().any(|p| p.id == id)
    }

    pub fn set_popup_position(&mut self, id: PopupId, x: f64, y: f64) {
        if let Some(p) = self.popups.list.iter_mut().find(|p| p.id == id) {
            p.x = x;
            p.y = y;
            let r = p.root;
            self.request_layout(r);
        }
    }

    pub fn popup_position(&self, id: PopupId) -> Option<(f64, f64)> {
        self.popups.list.iter().find(|p| p.id == id).map(|p| (p.x, p.y))
    }

    pub fn set_on_popup_hidden(&mut self, id: PopupId, f: impl Fn(&mut Ui) + 'static) {
        if let Some(p) = self.popups.list.iter_mut().find(|p| p.id == id) {
            p.on_hidden = Some(Rc::new(f));
        }
    }

    pub fn hide_popup(&mut self, id: PopupId) {
        let Some(at) = self.popups.list.iter().position(|p| p.id == id) else { return };
        let p = self.popups.list.remove(at);
        if let Some(w) = self.windows.get_mut(p.window.0) {
            w.overlays.retain(|o| *o != p.root && Some(*o) != p.scrim);
            w.needs_paint = true;
        }
        self.set_pseudo_bit(p.root, crate::node::pseudo::SHOWING, false);
        self.detach(p.root);
        self.notify_scene(p.root);
        if let Some(s) = p.scrim {
            self.dispose(s);
        }
        if self.popups.tooltip.shown.map(|t| t.0) == Some(id) {
            self.popups.tooltip.shown = None;
        }
        if let Some(f) = p.on_hidden {
            f(self);
        }
    }

    pub(crate) fn hide_auto_popups(&mut self, win: WindowId) {
        let ids: Vec<PopupId> = self.popups.list.iter().filter(|p| p.window == win && p.opts.auto_hide).map(|p| p.id).collect();
        for id in ids.into_iter().rev() {
            self.hide_popup(id);
        }
    }

    /// A press anywhere: auto-hide popups close when it lands outside them; modal ones swallow it.
    pub(crate) fn popup_press_outside(&mut self, win: WindowId, target: Option<NodeId>) {
        let inside = |ui: &Ui, root: NodeId| target.is_some_and(|t| ui.is_ancestor(root, t));
        let ids: Vec<(PopupId, NodeId, bool)> = self.popups.list.iter().filter(|p| p.window == win && p.opts.auto_hide).map(|p| (p.id, p.root, p.opts.modal)).collect();
        for (id, root, _) in ids.into_iter().rev() {
            if !inside(self, root) {
                // a press on the node that opened the popup is a toggle: the owner sees that it just closed
                self.hide_popup(id);
            }
        }
    }

    /// Escape closes the topmost popup that wants it.
    pub(crate) fn popup_escape(&mut self, win: WindowId) -> bool {
        let top = self.popups.list.iter().rev().find(|p| p.window == win && p.opts.hide_on_escape).map(|p| p.id);
        match top {
            Some(id) => {
                self.hide_popup(id);
                true
            }
            None => false,
        }
    }

    /// Where an overlay root goes and how big it is (called during layout).
    pub(crate) fn place_overlay(&mut self, win: WindowId, root: NodeId) {
        let (ww, wh) = (self.windows[win.0].width, self.windows[win.0].height);
        let Some(p) = self.popups.list.iter().find(|p| p.root == root || p.scrim == Some(root)) else { return };
        if p.scrim == Some(root) {
            self.resize_relocate(root, 0.0, 0.0, ww, wh);
            return;
        }
        let (x, y, keep) = (p.x, p.y, p.opts.keep_inside);
        self.apply_css(root);
        let w = {
            let pw = self.pref_width(root, -1.0);
            crate::geom::bounded(self.min_width(root, -1.0), pw, self.max_width(root, -1.0))
        };
        let h = {
            let ph = self.pref_height(root, w);
            crate::geom::bounded(self.min_height(root, w), ph, self.max_height(root, w))
        };
        self.resize(root, w, h);
        let (mut px, mut py) = (x, y);
        if keep {
            px = px.min(ww - w).max(0.0);
            py = py.min(wh - h).max(0.0);
        }
        self.set_layout_x(root, px);
        self.set_layout_y(root, py);
    }

    // ---- tooltips ----

    /// `Tooltip.install(node, tooltip)`
    pub fn install_tooltip(&mut self, id: NodeId, tip: Tooltip) {
        if let Some(n) = self.get_mut(id) {
            n.tooltip = Some(Rc::new(tip));
        }
    }

    pub fn uninstall_tooltip(&mut self, id: NodeId) {
        if let Some(n) = self.get_mut(id) {
            n.tooltip = None;
        }
    }

    /// `setText` on an installed tooltip.
    pub fn set_tooltip_text(&mut self, id: NodeId, text: &str) {
        let Some(n) = self.get_mut(id) else { return };
        if let Some(t) = n.tooltip.clone() {
            let mut t = (*t).clone();
            t.text = text.into();
            n.tooltip = Some(Rc::new(t));
        }
        let shown = self.popups.tooltip.shown;
        if let Some((_, owner)) = shown {
            if owner == id {
                self.hide_tooltip();
            }
        }
    }

    fn tooltip_owner(&self, target: Option<NodeId>) -> Option<NodeId> {
        let mut at = target;
        while let Some(n) = at {
            if self.get(n)?.tooltip.is_some() {
                return Some(n);
            }
            at = self.parent(n);
        }
        None
    }

    pub(crate) fn tooltip_hover_changed(&mut self, win: WindowId, target: Option<NodeId>) {
        let owner = self.tooltip_owner(target).filter(|o| !self.is_disabled(*o));
        match owner {
            Some(o) if self.popups.tooltip.pending.map(|p| p.0) == Some(o) => {}
            Some(o) => {
                self.hide_tooltip();
                self.popups.tooltip.pending = Some((o, Instant::now()));
                self.popups.tooltip.window = Some(win);
                self.arm_timer(Duration::from_millis(self.n(o).tooltip.as_ref().map_or(1000, |t| t.show_delay_ms)));
            }
            None => {
                self.popups.tooltip.pending = None;
                self.hide_tooltip();
            }
        }
    }

    pub(crate) fn tooltip_pointer_moved(&mut self, win: WindowId, x: f64, y: f64) {
        self.popups.tooltip.pos = (x, y);
        let _ = win;
    }

    pub(crate) fn hide_tooltip(&mut self) {
        self.popups.tooltip.pending = None;
        if let Some((id, _)) = self.popups.tooltip.shown.take() {
            self.hide_popup(id);
        }
    }

    /// Called every pulse: shows a tooltip whose delay has passed.
    pub(crate) fn tooltip_tick(&mut self) {
        // no tips over a press or a drag
        if self.input.press_target.is_some() {
            self.hide_tooltip();
            return;
        }
        let Some((owner, since)) = self.popups.tooltip.pending else { return };
        if !self.exists(owner) {
            return;
        }
        // no tips beside an open dropdown, they would lie over it (controls inside it keep theirs)
        let win = self.popups.tooltip.window;
        let covered = self.popups.list.iter().any(|p| Some(p.window) == win && p.opts.auto_hide && !self.is_ancestor(p.root, owner));
        if covered {
            self.hide_tooltip();
            return;
        }
        if self.popups.tooltip.shown.is_some() {
            return;
        }
        let Some(tip) = self.n(owner).tooltip.clone() else { return };
        if since.elapsed() < Duration::from_millis(tip.show_delay_ms) {
            return;
        }
        let Some(win) = self.popups.tooltip.window else { return };
        let label = self.label(&tip.text);
        self.add_class(label, "tooltip");
        self.add_class(label, "tooltip-popup");
        self.set_wrap_text(label, tip.wrap_text);
        if let Some(s) = &tip.style {
            self.set_style(label, s);
        }
        // the stylesheet's `.tooltip` styling applies to the label itself, as for a real Tooltip skin
        self.n_mut(label).style_parent = Some(owner);
        let (px, py) = self.popups.tooltip.pos;
        let opts = PopupOptions { keep_inside: true, ..Default::default() };
        self.n_mut(label).mouse_transparent = true;
        let id = self.show_popup(win, label, px + 10.0, py + 12.0, opts);
        self.popups.tooltip.shown = Some((id, owner));
        self.notify(owner, Prop::Showing);
    }

    // ---- context menus ----

    /// Builds the menu's node (Modena's `.context-menu` with `.menu-item` rows).
    pub fn build_menu(&mut self, items: &[MenuItem], close: Rc<dyn Fn(&mut Ui)>) -> NodeId {
        let menu = self.vbox(0.0, &[]);
        self.add_class(menu, "context-menu");
        for item in items {
            if item.separator {
                let sep = self.region();
                self.set_classes(sep, &["separator-menu-item", "menu-item"]);
                let line = self.region();
                self.set_classes(line, &["separator"]);
                let holder = self.stack(&[line]);
                self.set_classes(holder, &["menu-item", "separator-menu-item"]);
                self.add(menu, holder);
                self.dispose(sep);
                continue;
            }
            if let Some(content) = item.content {
                let holder = self.hbox(0.0, &[content]);
                self.set_classes(holder, &["menu-item", "custom-menu-item"]);
                self.add(menu, holder);
                continue;
            }
            let label = self.label(&item.text);
            self.set_classes(label, &["label"]);
            if let Some(g) = item.graphic {
                self.set_graphic(label, Some(g));
            }
            let row = self.hbox(0.0, &[label]);
            self.set_classes(row, &["menu-item"]);
            for c in &item.style_classes {
                self.add_class(row, c);
            }
            if !item.style.is_empty() {
                self.set_style(row, &item.style);
            }
            self.set_alignment(row, Pos::CenterLeft);
            self.set_pref_height(row, crate::node::USE_COMPUTED_SIZE);
            if item.disabled {
                self.set_disable(row, true);
            } else {
                let action = item.on_action.clone();
                let hide = item.hide_on_click;
                let close = close.clone();
                self.on_mouse_released(row, move |ui, e| {
                    if e.button == crate::event::MouseButton::Primary {
                        if hide {
                            close(ui);
                        }
                        if let Some(a) = &action {
                            a(ui);
                        }
                    }
                });
            }
            self.add(menu, row);
        }
        menu
    }

    /// `ContextMenu.show(owner, x, y)`
    pub fn show_context_menu(&mut self, win: WindowId, items: &[MenuItem], x: f64, y: f64) -> PopupId {
        let cell = Rc::new(std::cell::Cell::new(None::<PopupId>));
        let c2 = cell.clone();
        let menu = self.build_menu(items, Rc::new(move |ui| {
            if let Some(id) = c2.get() {
                ui.hide_popup(id);
            }
        }));
        // like a PopupControl, the menu looks colours and fonts up through its owner (here the window)
        let root = self.window_root(win);
        self.n_mut(menu).style_parent = Some(root);
        let id = self.show_popup(win, menu, x, y, PopupOptions { auto_hide: true, hide_on_escape: true, keep_inside: true, ..Default::default() });
        cell.set(Some(id));
        id
    }

    /// Anchors: the rectangle `owner` takes in its window.
    pub fn anchor_of(&self, owner: NodeId) -> Bounds {
        self.bounds_in_scene(owner)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn run(ui: &mut Ui, ms: u64) {
        // tooltips wait in real time
        for _ in 0..ms / 16 {
            ui.pulse(Some(16.0));
            std::thread::sleep(Duration::from_millis(16));
        }
    }

    #[test]
    fn an_open_dropdown_hides_tooltips_beside_it() {
        std::env::set_var("VELO_UI_HEADLESS", "1");
        let mut ui = Ui::new();
        let button = ui.button("Search");
        ui.install_tooltip(button, Tooltip::new("Search (Ctrl K)").show_delay(16));
        let page = ui.vbox(0.0, &[button]);
        let win = ui.offscreen(page, 400.0, 300.0);
        run(&mut ui, 100);
        let b = ui.bounds_in_scene(button);
        ui.pointer_moved(win, Some((b.x + 3.0, b.y + 3.0)));
        run(&mut ui, 100);
        assert!(ui.popups.tooltip.shown.is_some());
        let menu = ui.show_context_menu(win, &[MenuItem::new("From a modpack")], 0.0, 100.0);
        run(&mut ui, 100);
        assert!(ui.popups.tooltip.shown.is_none());
        assert!(ui.popup_showing(menu));
    }
}
