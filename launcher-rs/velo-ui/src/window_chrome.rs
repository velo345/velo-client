//! Port of `ui/WindowChrome` (with `NativeWindowDrag`): the launcher's own frame. The top bar moves the window, a
//! double click maximizes it, every edge and corner resizes it, and minimize / maximize / close sit on the right.
//! Moving, resizing, snapping and maximizing are done by the window manager (winit's drag requests).

use std::cell::Cell;
use std::rc::Rc;

use crate::event::{Event, EventType, MouseButton};
use crate::geom::Pos;
use crate::node::{Cursor, Kind, LabeledKind, NodeId, USE_PREF_SIZE};
use crate::popup::Tooltip;
use crate::ui::{Ui, WindowId, WindowProp, WindowRequest};

const EDGE: f64 = 6.0;
const DRAG_THRESHOLD: f64 = 5.0;

#[derive(Clone, Copy)]
pub struct WindowChrome {
    win: WindowId,
}

fn is_edge_cursor(c: Option<Cursor>) -> bool {
    matches!(
        c,
        Some(Cursor::NResize | Cursor::SResize | Cursor::EResize | Cursor::WResize | Cursor::NeResize | Cursor::NwResize | Cursor::SeResize | Cursor::SwResize)
    )
}

fn edge_cursor(x: f64, y: f64, w: f64, h: f64) -> Option<Cursor> {
    let (left, right, top, bottom) = (x < EDGE, x > w - EDGE, y < EDGE, y > h - EDGE);
    Some(match (top, bottom, left, right) {
        (true, _, true, _) => Cursor::NwResize,
        (true, _, _, true) => Cursor::NeResize,
        (_, true, true, _) => Cursor::SwResize,
        (_, true, _, true) => Cursor::SeResize,
        (_, _, true, _) => Cursor::WResize,
        (_, _, _, true) => Cursor::EResize,
        (true, ..) => Cursor::NResize,
        (_, true, ..) => Cursor::SResize,
        _ => return None,
    })
}

/// A press on a button, a text field or anything marked `no-drag` stays a press.
fn is_control(ui: &Ui, mut at: Option<NodeId>) -> bool {
    while let Some(n) = at {
        let control = match ui.get(n).map(|x| &x.kind) {
            Some(Kind::Labeled(l)) => l.kind != LabeledKind::Label,
            Some(Kind::Menu(_) | Kind::TextInput(_)) => true,
            _ => false,
        };
        if control || ui.has_class(n, "no-drag") {
            return true;
        }
        at = ui.parent(n);
    }
    false
}

impl WindowChrome {
    /// The window must have been created with `undecorated: true`.
    pub fn install(win: WindowId) -> WindowChrome {
        WindowChrome { win }
    }

    pub fn is_maximized(&self, ui: &Ui) -> bool {
        ui.window_maximized(self.win)
    }

    /// `maximizedProperty().addListener`
    pub fn on_maximized(&self, ui: &mut Ui, f: impl Fn(&mut Ui, bool) + 'static) {
        let win = self.win;
        ui.window_listen(win, WindowProp::Maximized, move |ui| {
            let m = ui.window_maximized(win);
            f(ui, m);
        });
    }

    /// Lets `area` (the top bar) move the window; clicks on its buttons and fields still work.
    pub fn drag_with(&self, ui: &mut Ui, area: NodeId) {
        let win = self.win;
        let press = Rc::new(Cell::new(None::<(f64, f64)>));
        let p = press.clone();
        ui.add_event_handler(area, EventType::MousePressed, move |ui, e: &Event| {
            if e.button != MouseButton::Primary || is_control(ui, Some(e.target)) {
                return;
            }
            p.set(Some((e.scene_x, e.scene_y)));
        });
        let p = press.clone();
        ui.add_event_handler(area, EventType::MouseDragged, move |ui, e| {
            let Some((x, y)) = p.get() else { return };
            // a double click or a shaky click mustn't move (or un-maximize) the window
            if (e.scene_x - x).hypot(e.scene_y - y) < DRAG_THRESHOLD {
                return;
            }
            p.set(None);
            if ui.window_maximized(win) {
                // pulling a maximized window down restores its size under the pointer
                ui.set_maximized(win, false);
            }
            ui.window_request(win, WindowRequest::DragMove);
        });
        let p = press;
        ui.add_event_handler(area, EventType::MouseReleased, move |_, _| p.set(None));
        let chrome = *self;
        ui.add_event_handler(area, EventType::MouseClicked, move |ui, e| {
            if e.button == MouseButton::Primary && e.click_count == 2 && e.still_since_press && !is_control(ui, Some(e.target)) {
                chrome.toggle_maximize(ui);
            }
        });
    }

    /// Resizing from every edge and corner of the window.
    pub fn resize_with(&self, ui: &mut Ui) {
        let win = self.win;
        let root = ui.window_root(win);
        ui.add_event_filter(root, EventType::MouseMoved, move |ui, e| {
            if ui.window_maximized(win) {
                return;
            }
            let (w, h) = ui.window_size(win);
            match edge_cursor(e.scene_x, e.scene_y, w, h) {
                Some(c) => ui.set_scene_cursor_override(win, Some(c)),
                None if is_edge_cursor(ui.scene_cursor_override(win)) => ui.set_scene_cursor_override(win, None),
                None => {}
            }
        });
        ui.add_event_filter(root, EventType::MouseExitedTarget, move |ui, _| {
            if is_edge_cursor(ui.scene_cursor_override(win)) && ui.pointer_position(win).is_none() {
                ui.set_scene_cursor_override(win, None);
            }
        });
        ui.add_event_filter(root, EventType::MousePressed, move |ui, e| {
            if ui.window_maximized(win) || e.button != MouseButton::Primary {
                return;
            }
            let (w, h) = ui.window_size(win);
            let Some(c) = edge_cursor(e.scene_x, e.scene_y, w, h) else { return };
            // the window manager resizes it (the scene follows its real size)
            ui.window_request(win, WindowRequest::DragResize(c));
            e.consume();
        });
    }

    pub fn toggle_maximize(&self, ui: &mut Ui) {
        let m = ui.window_maximized(self.win);
        ui.set_maximized(self.win, !m);
    }

    pub fn maximize(&self, ui: &mut Ui) {
        ui.set_maximized(self.win, true);
    }

    pub fn restore(&self, ui: &mut Ui) {
        ui.set_maximized(self.win, false);
    }

    /// Minimize, maximize/restore and close, for the right end of the top bar.
    pub fn controls(&self, ui: &mut Ui) -> NodeId {
        let chrome = *self;
        let win = self.win;
        let glyph = minimize_glyph(ui);
        let minimize = window_button(ui, glyph, "Minimize", false);
        ui.on_action(minimize, move |ui, _| ui.set_iconified(win, true));
        let max_glyph = ui.stack(&[]);
        let first = if chrome.is_maximized(ui) { restore_glyph(ui) } else { maximize_glyph(ui) };
        ui.add(max_glyph, first);
        let max = window_button(ui, max_glyph, "Maximize", false);
        chrome.on_maximized(ui, move |ui, m| {
            let g = if m { restore_glyph(ui) } else { maximize_glyph(ui) };
            ui.rebuild(max_glyph, &[g]);
            ui.set_tooltip_text(max, if m { "Restore" } else { "Maximize" });
        });
        ui.on_action(max, move |ui, _| chrome.toggle_maximize(ui));
        let glyph = close_glyph(ui);
        let close = window_button(ui, glyph, "Close", true);
        // the same path as the OS close button: the launcher's own close handling runs first
        ui.on_action(close, move |ui, _| ui.request_close(win));
        let row = ui.hbox(2.0, &[minimize, max, close]);
        ui.set_alignment(row, Pos::Center);
        ui.set_min_width(row, USE_PREF_SIZE);
        row
    }
}

fn window_button(ui: &mut Ui, glyph: NodeId, tip: &str, danger: bool) -> NodeId {
    let b = ui.button("");
    ui.set_graphic(b, Some(glyph));
    ui.set_classes(b, &["button", "window-button", "no-motion"]);
    if danger {
        ui.add_class(b, "window-button-close");
    }
    ui.install_tooltip(b, Tooltip::new(tip));
    ui.set_focus_traversable(b, false);
    b
}

fn minimize_glyph(ui: &mut Ui) -> NodeId {
    let line = ui.line(0.0, 0.0, 10.0, 0.0);
    ui.add_class(line, "window-glyph");
    line
}

fn maximize_glyph(ui: &mut Ui) -> NodeId {
    let r = ui.rectangle(10.0, 10.0);
    ui.set_arc(r, 3.0, 3.0);
    ui.add_class(r, "window-glyph");
    r
}

fn restore_glyph(ui: &mut Ui) -> NodeId {
    let back = ui.rectangle(8.0, 8.0);
    ui.set_translate_x(back, 2.0);
    ui.set_translate_y(back, -2.0);
    let front = ui.rectangle(8.0, 8.0);
    ui.set_translate_x(front, -1.0);
    ui.set_translate_y(front, 1.0);
    for r in [back, front] {
        ui.set_arc(r, 3.0, 3.0);
        ui.add_class(r, "window-glyph");
    }
    ui.add_class(front, "window-glyph-front");
    ui.stack(&[back, front])
}

fn close_glyph(ui: &mut Ui) -> NodeId {
    let a = ui.line(0.0, 0.0, 10.0, 10.0);
    let b = ui.line(0.0, 10.0, 10.0, 0.0);
    ui.add_class(a, "window-glyph");
    ui.add_class(b, "window-glyph");
    ui.stack(&[a, b])
}
