//! `ui/ScrollKeeper`: keeps scroll positions when a page is rebuilt in place. The offsets are kept in pixels and matched
//! to the new page's scroll panes in the same order; content that grows after the rebuild (async loads) is followed
//! until the player scrolls themselves or 2.5 s passed.

use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::prelude::*;

/// `ScrollKeeper.Offset`.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Offset {
    pub y: f64,
    pub x: f64,
}

/// `setAll(parent, content)`: replaces `parent`'s children with `content`, keeping the scroll positions.
pub fn set_all(ui: &mut Ui, parent: NodeId, content: NodeId) {
    let saved = capture(ui, parent);
    ui.rebuild(parent, &[content]);
    // the rebuilt panels are glass at once (one frame without glass showed them in the plain tint - flicker)
    velo_ui::glass::glass::apply_now(ui, content);
    restore(ui, content, saved);
}

/// `samePage(previous, next)`: the same kind of root, with the same first label.
pub fn same_page(ui: &Ui, previous: Option<NodeId>, next: NodeId) -> bool {
    let Some(previous) = previous.filter(|p| ui.exists(*p)) else { return false };
    if ui.type_name(previous) != ui.type_name(next) {
        return false;
    }
    heading(ui, previous).is_some_and(|a| heading(ui, next).is_some_and(|b| a == b))
}

/// `captureAll(root)`.
pub fn capture(ui: &Ui, root: NodeId) -> Vec<Offset> {
    scroll_panes(ui, root)
        .into_iter()
        .map(|pane| Offset { y: pixels(ui.vvalue(pane), extra(ui, pane, true)), x: pixels(ui.hvalue(pane), extra(ui, pane, false)) })
        .collect()
}

/// `restoreAll(root, saved)`: after the first layout pass, when the new content has a size.
pub fn restore(ui: &mut Ui, root: NodeId, saved: Vec<Offset>) {
    if saved.is_empty() || saved.iter().all(|o| o.y < 1.0 && o.x < 1.0) {
        return;
    }
    ui.run_later(move |ui| {
        if !ui.exists(root) {
            return;
        }
        let panes = scroll_panes(ui, root);
        for (pane, offset) in panes.into_iter().zip(saved) {
            if offset.y >= 1.0 || offset.x >= 1.0 {
                follow(ui, pane, offset);
            }
        }
    });
}

/// Applies the offset now and again while the content grows (lazy loads), until the player scrolls or 2.5 s passed.
fn follow(ui: &mut Ui, pane: NodeId, offset: Offset) {
    let apply = move |ui: &mut Ui| {
        if !ui.exists(pane) {
            return;
        }
        let y = extra(ui, pane, true);
        let x = extra(ui, pane, false);
        if y > 0.0 {
            ui.set_vvalue(pane, (offset.y / y).min(1.0));
        }
        if x > 0.0 {
            ui.set_hvalue(pane, (offset.x / x).min(1.0));
        }
    };
    ui.apply_css_and_layout(pane);
    apply(ui);
    let Some(content) = ui.content(pane) else { return };
    let tokens: Rc<RefCell<Option<(u64, u64, u64)>>> = Rc::new(RefCell::new(None));
    let timeout = ui.pause_transition(2500.0);
    let stopped = Rc::new(Cell::new(false));
    let stop: Rc<dyn Fn(&mut Ui)> = {
        let (tokens, stopped) = (tokens.clone(), stopped.clone());
        Rc::new(move |ui: &mut Ui| {
            if stopped.replace(true) {
                return;
            }
            if let Some((grow, scroll, press)) = tokens.borrow_mut().take() {
                ui.unlisten(content, grow);
                ui.remove_handler(pane, scroll);
                ui.remove_handler(pane, press);
            }
            ui.dispose_animation(timeout);
        })
    };
    let grow = ui.listen(content, Prop::LayoutBounds, move |ui, _| apply(ui));
    let s = stop.clone();
    let scroll = ui.add_event_filter(pane, EventType::Scroll, move |ui, _| s(ui));
    let s = stop.clone();
    let press = ui.add_event_filter(pane, EventType::MousePressed, move |ui, _| s(ui));
    *tokens.borrow_mut() = Some((grow, scroll, press));
    let s = stop;
    ui.set_on_finished(timeout, move |ui| s(ui));
    ui.play(timeout);
}

/// How many pixels the content is larger than the viewport (the scrollable range).
fn extra(ui: &Ui, pane: NodeId, vertical: bool) -> f64 {
    let Some(content) = ui.content(pane) else { return 0.0 };
    let bounds = ui.layout_bounds(content);
    let viewport = ui.viewport_bounds(pane);
    if vertical {
        (bounds.h - viewport.h).max(0.0)
    } else {
        (bounds.w - viewport.w).max(0.0)
    }
}

/// `pixels(value, min, max, range)` with the scroll pane's 0..1 range.
fn pixels(value: f64, range: f64) -> f64 {
    value * range
}

fn scroll_panes(ui: &Ui, root: NodeId) -> Vec<NodeId> {
    let mut out = Vec::new();
    collect(ui, root, &mut out);
    out
}

fn collect(ui: &Ui, node: NodeId, out: &mut Vec<NodeId>) {
    if ui.type_name(node) == "ScrollPane" {
        out.push(node);
        if let Some(content) = ui.content(node) {
            collect(ui, content, out);
        }
        return;
    }
    for child in ui.content_children(node) {
        collect(ui, child, out);
    }
}

/// The first label of a page (its title) - breadth-first, so headings win over deeper labels.
fn heading(ui: &Ui, root: NodeId) -> Option<String> {
    let mut queue = std::collections::VecDeque::from([root]);
    let mut visited = 0;
    while let Some(node) = queue.pop_front() {
        if visited >= 400 {
            break;
        }
        visited += 1;
        if ui.type_name(node) == "Label" {
            let text = ui.get_text(node);
            if !text.trim().is_empty() {
                return Some(text);
            }
        }
        if ui.type_name(node) == "ScrollPane" {
            if let Some(content) = ui.content(node) {
                queue.push_back(content);
            }
        } else {
            queue.extend(ui.content_children(node));
        }
    }
    None
}
