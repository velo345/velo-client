//! Input: events with capture/bubble dispatch like JavaFX's, picking, hover, focus, drag and drop.

use std::cell::Cell;
use std::collections::HashMap;
use std::path::PathBuf;
use std::rc::Rc;

use crate::geom::Point;
use crate::node::{pseudo, Cursor, Kind, NodeId, Prop};
use crate::ui::{Ui, WindowId};

#[derive(Clone, Copy, PartialEq, Eq, Debug, Hash)]
pub enum EventType {
    MousePressed,
    MouseReleased,
    MouseClicked,
    MouseEntered,
    MouseExited,
    MouseEnteredTarget,
    MouseExitedTarget,
    MouseMoved,
    MouseDragged,
    DragDetected,
    Scroll,
    KeyPressed,
    KeyReleased,
    KeyTyped,
    Action,
    DragOver,
    DragDropped,
    DragEntered,
    DragExited,
    ContextMenuRequested,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug, Hash)]
pub enum MouseButton {
    None,
    Primary,
    Middle,
    Secondary,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug, Default, Hash)]
pub struct Modifiers {
    pub shift: bool,
    pub ctrl: bool,
    pub alt: bool,
    pub meta: bool,
}

impl Modifiers {
    /// `SHORTCUT_DOWN`: Cmd on macOS, Ctrl elsewhere.
    pub fn shortcut(&self) -> bool {
        if cfg!(target_os = "macos") {
            self.meta
        } else {
            self.ctrl
        }
    }
}

/// `javafx.scene.input.KeyCode` (what the launcher reads, plus the editing keys).
#[derive(Clone, Copy, PartialEq, Eq, Debug, Hash)]
pub enum KeyCode {
    Unknown,
    A, B, C, D, E, F, G, H, I, J, K, L, M, N, O, P, Q, R, S, T, U, V, W, X, Y, Z,
    Digit0, Digit1, Digit2, Digit3, Digit4, Digit5, Digit6, Digit7, Digit8, Digit9,
    F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12,
    Enter, Escape, Tab, Space, Backspace, Delete, Insert,
    Left, Right, Up, Down, Home, End, PageUp, PageDown,
    Shift, Control, Alt, Meta,
    Minus, Equals, Comma, Period, Slash, Semicolon, Quote, Backslash, OpenBracket, CloseBracket, BackQuote,
}

#[derive(Clone)]
pub struct Event {
    pub ty: EventType,
    /// The node the event is about (deepest picked node, focus owner, ...).
    pub target: NodeId,
    /// The node whose handler is running now.
    pub source: NodeId,
    pub x: f64,
    pub y: f64,
    pub scene_x: f64,
    pub scene_y: f64,
    pub screen_x: f64,
    pub screen_y: f64,
    pub button: MouseButton,
    pub click_count: u32,
    pub mods: Modifiers,
    pub still_since_press: bool,
    pub key: KeyCode,
    /// Typed characters (`KEY_TYPED`).
    pub character: String,
    pub delta_x: f64,
    pub delta_y: f64,
    /// A scroll from a touchpad (pixel deltas, many small events): applied as it comes, never eased.
    pub precise: bool,
    pub files: Vec<PathBuf>,
    /// For `DragOver`: handler accepts the drop.
    pub accepted: Cell<bool>,
    pub completed: Cell<bool>,
    pub consumed: Cell<bool>,
    pub window: WindowId,
}

impl Event {
    pub fn consume(&self) {
        self.consumed.set(true);
    }
    pub fn is_consumed(&self) -> bool {
        self.consumed.get()
    }
    /// `DragEvent.acceptTransferModes(TransferMode.COPY_OR_MOVE)`
    pub fn accept_transfer(&self) {
        self.accepted.set(true);
    }
    /// `DragEvent.setDropCompleted`
    pub fn set_drop_completed(&self, done: bool) {
        self.completed.set(done);
    }
    pub fn is_shortcut_down(&self) -> bool {
        self.mods.shortcut()
    }
    fn new(ty: EventType, target: NodeId, window: WindowId) -> Event {
        Event {
            ty,
            target,
            source: target,
            x: 0.0,
            y: 0.0,
            scene_x: 0.0,
            scene_y: 0.0,
            screen_x: 0.0,
            screen_y: 0.0,
            button: MouseButton::None,
            click_count: 0,
            mods: Modifiers::default(),
            still_since_press: false,
            key: KeyCode::Unknown,
            character: String::new(),
            delta_x: 0.0,
            delta_y: 0.0,
            precise: false,
            files: Vec::new(),
            accepted: Cell::new(false),
            completed: Cell::new(false),
            consumed: Cell::new(false),
            window,
        }
    }
}

pub type HandlerFn = Rc<dyn Fn(&mut Ui, &Event)>;

#[derive(Clone)]
pub struct Handler {
    pub ty: EventType,
    /// `addEventFilter` (capture) instead of `addEventHandler` (bubble).
    pub filter: bool,
    pub token: u64,
    pub f: HandlerFn,
}

#[derive(Default)]
pub struct InputState {
    /// Nodes the pointer is over, innermost last.
    hover: Vec<NodeId>,
    pointer: HashMap<usize, (f64, f64)>,
    pressed: Option<NodeId>,
    press_button: Option<MouseButton>,
    press_pos: (f64, f64),
    press_screen: (f64, f64),
    dragging: bool,
    last_click: Option<(std::time::Instant, f64, f64, NodeId, u32)>,
    pub(crate) mods: Modifiers,
    /// The node that got the press (events of a drag go there).
    pub(crate) press_target: Option<NodeId>,
    drag_over: Option<NodeId>,
    next_token: u64,
}

impl InputState {
    pub(crate) fn forget(&mut self, id: NodeId) {
        self.hover.retain(|h| *h != id);
        if self.pressed == Some(id) {
            self.pressed = None;
        }
        if self.press_target == Some(id) {
            self.press_target = None;
        }
    }

    pub(crate) fn unhover_subtree(&mut self, _id: NodeId) {}
}

impl Ui {
    // ---- registering handlers ----

    fn add_handler(&mut self, id: NodeId, ty: EventType, filter: bool, f: impl Fn(&mut Ui, &Event) + 'static) -> u64 {
        self.input.next_token += 1;
        let token = self.input.next_token;
        if let Some(n) = self.get_mut(id) {
            n.handlers.push(Handler { ty, filter, token, f: Rc::new(f) });
        }
        token
    }

    /// `node.addEventHandler(type, f)`; returns a token for [`Ui::remove_handler`].
    pub fn add_event_handler(&mut self, id: NodeId, ty: EventType, f: impl Fn(&mut Ui, &Event) + 'static) -> u64 {
        self.add_handler(id, ty, false, f)
    }

    /// `node.addEventFilter(type, f)` (runs while the event travels down).
    pub fn add_event_filter(&mut self, id: NodeId, ty: EventType, f: impl Fn(&mut Ui, &Event) + 'static) -> u64 {
        self.add_handler(id, ty, true, f)
    }

    pub fn remove_handler(&mut self, id: NodeId, token: u64) {
        if let Some(n) = self.get_mut(id) {
            n.handlers.retain(|h| h.token != token);
        }
    }

    /// `setOnXxx`: replaces the previous one with the same slot (the token of the slot is `slot`).
    fn set_on(&mut self, id: NodeId, ty: EventType, f: impl Fn(&mut Ui, &Event) + 'static) {
        let slot = 0xF000_0000 + ty as u64;
        if let Some(n) = self.get_mut(id) {
            n.handlers.retain(|h| h.token != slot);
            n.handlers.push(Handler { ty, filter: false, token: slot, f: Rc::new(f) });
        }
    }

    pub fn on_action(&mut self, id: NodeId, f: impl Fn(&mut Ui, &Event) + 'static) {
        self.set_on(id, EventType::Action, f);
    }
    pub fn on_mouse_clicked(&mut self, id: NodeId, f: impl Fn(&mut Ui, &Event) + 'static) {
        self.set_on(id, EventType::MouseClicked, f);
    }
    pub fn on_mouse_pressed(&mut self, id: NodeId, f: impl Fn(&mut Ui, &Event) + 'static) {
        self.set_on(id, EventType::MousePressed, f);
    }
    pub fn on_mouse_released(&mut self, id: NodeId, f: impl Fn(&mut Ui, &Event) + 'static) {
        self.set_on(id, EventType::MouseReleased, f);
    }
    pub fn on_mouse_entered(&mut self, id: NodeId, f: impl Fn(&mut Ui, &Event) + 'static) {
        self.set_on(id, EventType::MouseEntered, f);
    }
    pub fn on_mouse_exited(&mut self, id: NodeId, f: impl Fn(&mut Ui, &Event) + 'static) {
        self.set_on(id, EventType::MouseExited, f);
    }
    pub fn on_mouse_moved(&mut self, id: NodeId, f: impl Fn(&mut Ui, &Event) + 'static) {
        self.set_on(id, EventType::MouseMoved, f);
    }
    pub fn on_mouse_dragged(&mut self, id: NodeId, f: impl Fn(&mut Ui, &Event) + 'static) {
        self.set_on(id, EventType::MouseDragged, f);
    }
    pub fn on_scroll(&mut self, id: NodeId, f: impl Fn(&mut Ui, &Event) + 'static) {
        self.set_on(id, EventType::Scroll, f);
    }
    pub fn on_key_pressed(&mut self, id: NodeId, f: impl Fn(&mut Ui, &Event) + 'static) {
        self.set_on(id, EventType::KeyPressed, f);
    }
    pub fn on_key_released(&mut self, id: NodeId, f: impl Fn(&mut Ui, &Event) + 'static) {
        self.set_on(id, EventType::KeyReleased, f);
    }
    pub fn on_drag_over(&mut self, id: NodeId, f: impl Fn(&mut Ui, &Event) + 'static) {
        self.set_on(id, EventType::DragOver, f);
    }
    /// `setOnDragExited`
    pub fn on_drag_exited(&mut self, id: NodeId, f: impl Fn(&mut Ui, &Event) + 'static) {
        self.set_on(id, EventType::DragExited, f);
    }
    pub fn on_drag_dropped(&mut self, id: NodeId, f: impl Fn(&mut Ui, &Event) + 'static) {
        self.set_on(id, EventType::DragDropped, f);
    }
    /// `getOnMouseClicked() != null`
    pub fn has_on_mouse_clicked(&self, id: NodeId) -> bool {
        self.get(id).is_some_and(|n| n.handlers.iter().any(|h| h.token == 0xF000_0000 + EventType::MouseClicked as u64))
    }
    pub fn clear_on_mouse_clicked(&mut self, id: NodeId) {
        let slot = 0xF000_0000 + EventType::MouseClicked as u64;
        if let Some(n) = self.get_mut(id) {
            n.handlers.retain(|h| h.token != slot);
        }
    }
    /// `Event.fireEvent(node, new ActionEvent())` / `button.fire()`
    pub fn fire(&mut self, id: NodeId) {
        if self.is_disabled(id) {
            return;
        }
        let w = self.window_of(id).unwrap_or(WindowId(0));
        let e = Event::new(EventType::Action, id, w);
        self.dispatch(id, e);
    }

    // ---- dispatch ----

    fn chain(&self, target: NodeId) -> Vec<NodeId> {
        let mut chain = vec![target];
        let mut at = self.parent(target);
        while let Some(p) = at {
            chain.push(p);
            at = self.parent(p);
        }
        chain.reverse();
        chain
    }

    fn set_local(&self, e: &mut Event, node: NodeId) {
        e.source = node;
        let p = self.scene_to_local(node, e.scene_x, e.scene_y);
        e.x = p.x;
        e.y = p.y;
    }

    /// Capture phase down to the target, handlers on the way back up. Returns true if consumed.
    pub(crate) fn dispatch(&mut self, target: NodeId, mut e: Event) -> Event {
        if self.get(target).is_none() {
            return e;
        }
        let chain = self.chain(target);
        for &n in &chain {
            self.set_local(&mut e, n);
            let found: Vec<HandlerFn> = match self.get(n) {
                Some(x) => x.handlers.iter().filter(|h| h.filter && h.ty == e.ty).map(|h| h.f.clone()).collect(),
                None => continue,
            };
            for f in found {
                f(self, &e);
            }
            if e.is_consumed() {
                return e;
            }
        }
        for &n in chain.iter().rev() {
            if self.get(n).is_none() {
                continue;
            }
            self.set_local(&mut e, n);
            let found: Vec<HandlerFn> = self.n(n).handlers.iter().filter(|h| !h.filter && h.ty == e.ty).map(|h| h.f.clone()).collect();
            for f in found {
                f(self, &e);
            }
            if e.is_consumed() {
                return e;
            }
            self.behave(n, &e);
            if e.is_consumed() {
                return e;
            }
        }
        e
    }

    /// Handlers on `n` alone (ENTERED / EXITED do not bubble).
    fn dispatch_direct(&mut self, n: NodeId, mut e: Event) {
        if self.get(n).is_none() {
            return;
        }
        self.set_local(&mut e, n);
        let found: Vec<HandlerFn> = self.n(n).handlers.iter().filter(|h| h.ty == e.ty).map(|h| h.f.clone()).collect();
        for f in found {
            f(self, &e);
        }
    }

    // ---- picking ----

    /// `contains()` in local coordinates.
    fn contains_local(&mut self, id: NodeId, x: f64, y: f64) -> bool {
        let n = self.n(id);
        let w = n.width;
        let h = n.height;
        match &n.kind {
            Kind::Group => false,
            Kind::Shape(_) => self.shape_contains(id, x, y),
            Kind::Text(_) | Kind::Image(_) | Kind::Canvas(_) => self.layout_bounds(id).contains(x, y),
            _ => {
                let bounds = match n.pick_on_bounds {
                    Some(v) => v,
                    None => !matches!(n.kind, Kind::Group),
                };
                if bounds {
                    x >= 0.0 && x <= w && y >= 0.0 && y <= h
                } else {
                    self.region_fill_contains(id, x, y)
                }
            }
        }
    }

    /// The deepest node under (x, y) (in the parent's coordinates of `id`).
    fn pick_in(&mut self, id: NodeId, x: f64, y: f64) -> Option<NodeId> {
        let n = self.get(id)?;
        if !n.visible || n.mouse_transparent {
            return None;
        }
        let m = self.transform_of(id).invert()?;
        let p = m.map_point((x as f32, y as f32));
        let (lx, ly) = (p.x as f64, p.y as f64);
        if let Some(clip) = self.n(id).clip {
            if !self.contains_clip(clip, lx, ly) {
                return None;
            }
        }
        // an overflow-hidden scroll viewport clips its content
        let mut kids = self.n(id).children.clone();
        self.sort_paint_order(&mut kids);
        for c in kids.into_iter().rev() {
            if let Some(hit) = self.pick_in(c, lx, ly) {
                return Some(hit);
            }
        }
        if self.contains_local(id, lx, ly) {
            Some(id)
        } else {
            None
        }
    }

    /// What `scene.pick(x, y)` returns for the window: popups first, then the page.
    pub fn pick(&mut self, win: WindowId, x: f64, y: f64) -> Option<NodeId> {
        let overlays: Vec<NodeId> = self.windows.get(win.0)?.overlays.clone();
        for o in overlays.into_iter().rev() {
            if let Some(h) = self.pick_in(o, x, y) {
                return Some(h);
            }
        }
        let root = self.windows.get(win.0)?.root;
        self.pick_in(root, x, y)
    }

    // ---- pointer ----

    fn mouse_event(&self, ty: EventType, target: NodeId, win: WindowId, x: f64, y: f64, button: MouseButton) -> Event {
        let mut e = Event::new(ty, target, win);
        e.scene_x = x;
        e.scene_y = y;
        let pos = self.window_position(win);
        e.screen_x = pos.x + x;
        e.screen_y = pos.y + y;
        e.button = button;
        e.mods = self.input.mods;
        e
    }

    fn hover_chain_of(&self, target: Option<NodeId>) -> Vec<NodeId> {
        match target {
            Some(t) => {
                let mut c = Vec::new();
                let mut at = Some(t);
                while let Some(n) = at {
                    c.push(n);
                    at = self.parent(n);
                }
                c.reverse();
                c
            }
            None => Vec::new(),
        }
    }

    fn update_hover(&mut self, win: WindowId, x: f64, y: f64, target: Option<NodeId>) {
        let new = self.hover_chain_of(target);
        let old = std::mem::take(&mut self.input.hover);
        let common = old.iter().zip(&new).take_while(|(a, b)| a == b).count();
        // exited: innermost first
        for &n in old[common..].iter().rev() {
            if self.get(n).is_none() {
                continue;
            }
            self.set_pseudo_bit(n, pseudo::HOVER, false);
            self.notify(n, Prop::Hover);
            let e = self.mouse_event(EventType::MouseExitedTarget, n, win, x, y, MouseButton::None);
            self.dispatch(n, e);
            let e = self.mouse_event(EventType::MouseExited, n, win, x, y, MouseButton::None);
            self.dispatch_direct(n, e);
        }
        self.input.hover = new.clone();
        for &n in &new[common..] {
            let disabled = self.is_disabled(n);
            if !disabled {
                self.set_pseudo_bit(n, pseudo::HOVER, true);
            }
            self.notify(n, Prop::Hover);
            let e = self.mouse_event(EventType::MouseEnteredTarget, n, win, x, y, MouseButton::None);
            self.dispatch(n, e);
            let e = self.mouse_event(EventType::MouseEntered, n, win, x, y, MouseButton::None);
            self.dispatch_direct(n, e);
        }
        self.tooltip_hover_changed(win, target);
    }

    /// The pointer moved (or left the window: `None`).
    pub fn pointer_moved(&mut self, win: WindowId, pos: Option<(f64, f64)>) {
        let Some((x, y)) = pos else {
            self.update_hover(win, -1.0, -1.0, None);
            self.input.pointer.remove(&win.0);
            return;
        };
        self.input.pointer.insert(win.0, (x, y));
        let target = self.pick(win, x, y);
        if let Some(pressed) = self.input.press_target.filter(|p| self.exists(*p)) {
            // a drag goes to the node that got the press
            let (px, py) = self.input.press_pos;
            let moved = ((x - px).powi(2) + (y - py).powi(2)).sqrt() > 5.0;
            if !self.input.dragging && moved {
                self.input.dragging = true;
                let mut e = self.mouse_event(EventType::DragDetected, pressed, win, x, y, self.input.press_button.unwrap_or(MouseButton::Primary));
                e.still_since_press = false;
                self.dispatch(pressed, e);
            }
            let mut e = self.mouse_event(EventType::MouseDragged, pressed, win, x, y, self.input.press_button.unwrap_or(MouseButton::Primary));
            e.still_since_press = !self.input.dragging;
            self.dispatch(pressed, e);
            self.update_hover(win, x, y, target);
            return;
        }
        self.update_hover(win, x, y, target);
        if let Some(t) = target {
            if !self.is_disabled(t) {
                let e = self.mouse_event(EventType::MouseMoved, t, win, x, y, MouseButton::None);
                self.dispatch(t, e);
            }
        }
        self.tooltip_pointer_moved(win, x, y);
    }

    pub fn pointer_button(&mut self, win: WindowId, button: MouseButton, down: bool, mods: Modifiers) {
        self.input.mods = mods;
        let Some(&(x, y)) = self.input.pointer.get(&win.0) else { return };
        let target = self.pick(win, x, y);
        if down {
            self.hide_tooltip();
            self.popup_press_outside(win, target);
            let Some(t) = target else { return };
            if self.is_disabled(t) {
                return;
            }
            self.input.press_target = Some(t);
            self.input.press_button = Some(button);
            self.input.press_pos = (x, y);
            self.input.dragging = false;
            let count = match self.input.last_click {
                Some((at, lx, ly, node, c)) if node == t && at.elapsed().as_millis() < 500 && (lx - x).abs() < 4.0 && (ly - y).abs() < 4.0 => c + 1,
                _ => 1,
            };
            let mut e = self.mouse_event(EventType::MousePressed, t, win, x, y, button);
            e.click_count = count;
            self.set_pseudo_bit(t, pseudo::PRESSED, true);
            let mut chain_pressed = Vec::new();
            let mut at = Some(t);
            while let Some(n) = at {
                chain_pressed.push(n);
                at = self.parent(n);
            }
            for n in &chain_pressed {
                self.set_pseudo_bit(*n, pseudo::PRESSED, true);
            }
            let e = self.dispatch(t, e);
            self.input.last_click = Some((std::time::Instant::now(), x, y, t, count));
            // focus follows a press on anything that can take it, unless the press was consumed
            if !e.is_consumed() {
                self.focus_by_mouse(win, t);
            }
            if button == MouseButton::Secondary {
                let e = self.mouse_event(EventType::ContextMenuRequested, t, win, x, y, button);
                self.dispatch(t, e);
            }
        } else {
            let pressed = self.input.press_target.take();
            let Some(p) = pressed else { return };
            let mut at = Some(p);
            while let Some(n) = at {
                self.set_pseudo_bit(n, pseudo::PRESSED, false);
                at = self.parent(n);
            }
            let count = self.input.last_click.map_or(1, |c| c.4);
            let still = !self.input.dragging;
            let mut e = self.mouse_event(EventType::MouseReleased, p, win, x, y, button);
            e.click_count = count;
            e.still_since_press = still;
            self.dispatch(p, e);
            // a click fires on the node under the pointer if it is the pressed node (or inside it)
            if let Some(t) = target {
                let click_target = if self.is_ancestor(p, t) {
                    Some(p)
                } else if self.is_ancestor(t, p) {
                    Some(t)
                } else {
                    None
                };
                if let Some(ct) = click_target {
                    if !self.is_disabled(ct) && !self.input.dragging {
                        let mut e = self.mouse_event(EventType::MouseClicked, ct, win, x, y, button);
                        e.click_count = count;
                        e.still_since_press = true;
                        self.dispatch(ct, e);
                    }
                }
            }
            self.input.dragging = false;
            self.update_hover(win, x, y, target);
        }
    }

    pub fn pointer_scroll(&mut self, win: WindowId, dx: f64, dy: f64, mods: Modifiers) {
        self.pointer_scroll_with(win, dx, dy, mods, false);
    }

    /// [`Ui::pointer_scroll`]; `precise`: pixel deltas from a touchpad (scrolled as they come, not eased).
    pub fn pointer_scroll_with(&mut self, win: WindowId, dx: f64, dy: f64, mods: Modifiers, precise: bool) {
        self.input.mods = mods;
        let Some(&(x, y)) = self.input.pointer.get(&win.0) else { return };
        let Some(t) = self.pick(win, x, y) else { return };
        let mut e = self.mouse_event(EventType::Scroll, t, win, x, y, MouseButton::None);
        e.delta_x = dx;
        e.delta_y = dy;
        e.precise = precise;
        // what it names is about to move away from under the mouse
        self.hide_tooltip();
        self.dispatch(t, e);
    }

    /// The window manager took the pointer (move / resize): the release never arrives here.
    pub fn pointer_grab_lost(&mut self, _win: WindowId) {
        if let Some(p) = self.input.press_target.take() {
            let mut at = Some(p);
            while let Some(n) = at {
                self.set_pseudo_bit(n, pseudo::PRESSED, false);
                at = self.parent(n);
            }
        }
        self.input.dragging = false;
    }

    /// Where the pointer is, in the window's scene.
    pub fn pointer_position(&self, win: WindowId) -> Option<Point> {
        self.input.pointer.get(&win.0).map(|p| Point::new(p.0, p.1))
    }

    /// The cursor the window should show now.
    pub fn current_cursor(&mut self, win: WindowId) -> Cursor {
        if let Some(c) = self.scene_cursor_override(win) {
            return c;
        }
        if let Some(d) = self.input.press_target.filter(|p| self.exists(*p)) {
            let mut at = Some(d);
            while let Some(n) = at {
                if let Some(c) = self.n(n).style.cursor {
                    return c;
                }
                at = self.parent(n);
            }
        }
        let hover = self.input.hover.clone();
        for n in hover.into_iter().rev() {
            if self.get(n).is_some() {
                if let Some(c) = self.n(n).style.cursor {
                    return c;
                }
            }
        }
        self.windows.get(win.0).and_then(|w| w.cursor).unwrap_or(Cursor::Default)
    }

    // ---- files dragged in from the desktop ----

    pub fn files_hover(&mut self, win: WindowId, files: Vec<PathBuf>) {
        let Some(&(x, y)) = self.input.pointer.get(&win.0) else { return };
        let target = self.pick(win, x, y);
        let Some(t) = target else { return };
        let mut e = self.mouse_event(EventType::DragOver, t, win, x, y, MouseButton::None);
        e.files = files;
        self.dispatch(t, e);
    }

    /// The files left the window (or were dropped): `DRAG_EXITED` for every node that listens. Files dragged in from another
    /// program send no pointer events, so there is no node to aim at.
    pub fn files_hover_cancelled(&mut self, win: WindowId) {
        let (x, y) = self.input.pointer.get(&win.0).copied().unwrap_or((0.0, 0.0));
        let root = self.window_root(win);
        let listening = self.lookup_all_where(root, |ui, n| ui.get(n).is_some_and(|x| x.handlers.iter().any(|h| h.ty == EventType::DragExited)));
        for t in listening {
            let e = self.mouse_event(EventType::DragExited, t, win, x, y, MouseButton::None);
            self.dispatch(t, e);
        }
    }

    pub fn files_dropped(&mut self, win: WindowId, files: Vec<PathBuf>) -> bool {
        // dragging from another program sends no pointer events: use the last place, else any drop target on screen
        let (x, y) = self.input.pointer.get(&win.0).copied().unwrap_or((0.0, 0.0));
        let takes = |ui: &Ui, t: NodeId| {
            let mut at = Some(t);
            while let Some(n) = at {
                if ui.get(n).is_some_and(|x| x.handlers.iter().any(|h| h.ty == EventType::DragDropped)) {
                    return true;
                }
                at = ui.parent(n);
            }
            false
        };
        let picked = self.pick(win, x, y).filter(|t| takes(self, *t));
        let fallback = || {
            let root = self.window_root(win);
            self.lookup_all_where(root, |ui, n| ui.get(n).is_some_and(|x| x.visible && x.handlers.iter().any(|h| h.ty == EventType::DragDropped))).pop()
        };
        let Some(t) = picked.or_else(fallback) else { return false };
        let mut e = self.mouse_event(EventType::DragDropped, t, win, x, y, MouseButton::None);
        e.files = files;
        let e = self.dispatch(t, e);
        let completed = e.completed.get();
        self.files_hover_cancelled(win);
        completed
    }

    // ---- focus ----

    pub fn focus_owner(&self, win: WindowId) -> Option<NodeId> {
        self.windows.get(win.0).and_then(|w| w.focus_owner).filter(|n| self.exists(*n))
    }

    /// `node.requestFocus()`
    pub fn request_focus(&mut self, id: NodeId) {
        let Some(win) = self.window_of(id) else { return };
        let old = self.windows[win.0].focus_owner;
        if old == Some(id) {
            return;
        }
        if let Some(o) = old.filter(|o| self.exists(*o)) {
            self.set_pseudo_bit(o, pseudo::FOCUSED, false);
            self.notify(o, Prop::Focused);
            self.set_contains_focus(o, false);
            self.focus_lost(o);
        }
        self.windows[win.0].focus_owner = Some(id);
        self.set_pseudo_bit(id, pseudo::FOCUSED, self.windows[win.0].focused);
        self.notify(id, Prop::Focused);
        self.set_contains_focus(id, true);
        self.notify_window(win, crate::ui::WindowProp::FocusOwner);
        self.focus_gained(id);
    }

    fn set_contains_focus(&mut self, id: NodeId, on: bool) {
        let mut at = self.parent(id);
        while let Some(p) = at {
            self.set_pseudo_bit(p, pseudo::CONTAINS_FOCUS, on);
            at = self.parent(p);
        }
    }

    pub fn clear_focus(&mut self, win: WindowId) {
        if let Some(o) = self.focus_owner(win) {
            self.set_pseudo_bit(o, pseudo::FOCUSED, false);
            self.notify(o, Prop::Focused);
            self.set_contains_focus(o, false);
            self.focus_lost(o);
        }
        if let Some(w) = self.windows.get_mut(win.0) {
            w.focus_owner = None;
        }
        self.notify_window(win, crate::ui::WindowProp::FocusOwner);
    }

    /// The window got or lost the keyboard focus.
    pub fn window_focus_changed(&mut self, win: WindowId, focused: bool) {
        let Some(w) = self.windows.get_mut(win.0) else { return };
        w.focused = focused;
        if let Some(o) = w.focus_owner.filter(|o| self.nodes[o.index as usize].alive) {
            self.set_pseudo_bit(o, pseudo::FOCUSED, focused);
            self.notify(o, Prop::Focused);
        }
        self.notify_window(win, crate::ui::WindowProp::Focused);
        if !focused {
            self.hide_auto_popups(win);
        }
    }

    fn focus_by_mouse(&mut self, win: WindowId, target: NodeId) {
        let mut at = Some(target);
        while let Some(n) = at {
            if self.get(n).is_some_and(|x| x.focus_traversable) && !self.is_disabled(n) {
                self.request_focus(n);
                return;
            }
            at = self.parent(n);
        }
        // pressing on nothing focusable keeps the focus where it is (JavaFX moves it to the scene root's owner)
        let _ = win;
    }

    pub(crate) fn focus_candidates(&self, root: NodeId) -> Vec<NodeId> {
        let mut out = Vec::new();
        let mut stack = vec![root];
        while let Some(n) = stack.pop() {
            let Some(x) = self.get(n) else { continue };
            if !x.visible {
                continue;
            }
            if x.focus_traversable && !self.is_disabled(n) {
                out.push(n);
            }
            let mut kids = x.children.clone();
            kids.reverse();
            stack.extend(kids);
        }
        out
    }

    /// Tab / Shift+Tab
    pub fn traverse_focus(&mut self, win: WindowId, forward: bool) {
        let Some(root) = self.windows.get(win.0).map(|w| w.root) else { return };
        let overlay = self.windows[win.0].overlays.last().copied();
        let list = self.focus_candidates(overlay.unwrap_or(root));
        if list.is_empty() {
            return;
        }
        let at = self.focus_owner(win).and_then(|f| list.iter().position(|n| *n == f));
        let next = match (at, forward) {
            (Some(i), true) => (i + 1) % list.len(),
            (Some(i), false) => (i + list.len() - 1) % list.len(),
            (None, true) => 0,
            (None, false) => list.len() - 1,
        };
        self.request_focus(list[next]);
    }

    // ---- keyboard ----

    pub fn key_event(&mut self, win: WindowId, key: KeyCode, down: bool, mods: Modifiers) {
        self.input.mods = mods;
        // a closed panel can leave the focus on a node that is no longer on screen: keys go to the window then
        let focus = self.focus_owner(win).filter(|n| self.window_of(*n) == Some(win));
        let target = focus.or_else(|| self.windows.get(win.0).map(|w| w.root)).unwrap_or(NodeId::NONE);
        let target = match self.windows.get(win.0).and_then(|w| w.overlays.last().copied()) {
            Some(o) if !self.is_ancestor(o, target) => o,
            _ => target,
        };
        if self.get(target).is_none() {
            return;
        }
        let mut e = Event::new(if down { EventType::KeyPressed } else { EventType::KeyReleased }, target, win);
        e.key = key;
        e.mods = mods;
        let e = self.dispatch(target, e);
        if down && !e.is_consumed() {
            if key == KeyCode::Escape && self.popup_escape(win) {
            } else if key == KeyCode::Tab && !mods.alt {
                self.traverse_focus(win, !mods.shift);
            } else {
                self.run_accelerator(win, key, mods);
            }
        }
    }

    pub fn text_typed(&mut self, win: WindowId, text: &str) {
        let target = self.focus_owner(win).or_else(|| self.windows.get(win.0).map(|w| w.root)).unwrap_or(NodeId::NONE);
        if self.get(target).is_none() {
            return;
        }
        let mut e = Event::new(EventType::KeyTyped, target, win);
        e.character = text.to_string();
        e.mods = self.input.mods;
        self.dispatch(target, e);
    }

    /// `scene.getAccelerators().put(...)`
    pub fn add_accelerator(&mut self, win: WindowId, key: KeyCode, mods: Modifiers, f: impl Fn(&mut Ui) + 'static) {
        self.accelerators.push((win, key, mods, Rc::new(f)));
    }

    fn run_accelerator(&mut self, win: WindowId, key: KeyCode, mods: Modifiers) {
        let found: Vec<Rc<dyn Fn(&mut Ui)>> = self
            .accelerators
            .iter()
            .filter(|(w, k, m, _)| *w == win && *k == key && (m.shortcut() == mods.shortcut() || (!m.shortcut() && !mods.shortcut())) && m.shift == mods.shift && m.alt == mods.alt)
            .map(|a| a.3.clone())
            .collect();
        for f in found {
            f(self);
        }
    }
}
