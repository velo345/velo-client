//! `ui/Popover`: a floating card anchored to a node (profile switcher, notifications, account menu).

use std::cell::RefCell;
use std::time::Instant;
use velo_ui::prelude::*;

#[derive(Clone, Copy, PartialEq)]
pub enum Side {
    BelowLeft,
    BelowRight,
    AboveLeft,
    AboveRight,
}

#[derive(Default)]
struct Open {
    current: Option<(PopupId, NodeId)>,
    closed: Option<(NodeId, Instant)>,
}

thread_local! {
    static OPEN: RefCell<Open> = RefCell::default();
}

pub fn hide(ui: &mut Ui, popup: PopupId) {
    ui.hide_popup(popup);
}

/// Closes the popover that is open, if any.
pub fn hide_current(ui: &mut Ui) {
    if let Some((popup, _)) = OPEN.with(|o| o.borrow().current) {
        ui.hide_popup(popup);
    }
}

/// Shows `content` in a popover card. Only one is ever open: the button that opened it closes it again.
pub fn show(ui: &mut Ui, anchor: NodeId, content: NodeId, side: Side, width: f64) -> Option<PopupId> {
    // the press on the anchor already auto-hid the open popover: that click means "close"
    let just_closed = OPEN.with(|o| o.borrow().closed.is_some_and(|(n, at)| n == anchor && at.elapsed().as_millis() < 300));
    let current = OPEN.with(|o| o.borrow().current);
    if let Some((popup, opener)) = current {
        if ui.popup_showing(popup) {
            ui.hide_popup(popup);
            if opener == anchor {
                ui.dispose(content);
                return None;
            }
        }
    }
    if just_closed {
        OPEN.with(|o| o.borrow_mut().closed = None);
        ui.dispose(content);
        return None;
    }
    let card = ui.vbox(0.0, &[content]);
    ui.add_class(card, "popover");
    if ui.has_class(content, "server-menu") {
        ui.add_class(card, "server-glass");
        velo_ui::glass::glass::install(ui, card, 12.0);
    }
    if width > 0.0 {
        ui.set_pref_width(card, width);
        ui.set_max_width(card, width);
    }
    let win = ui.window_of(anchor)?;
    let root = ui.window_root(win);
    let style = ui.style(root).replace("-fx-background-color: -velo-background;", "");
    ui.set_style(card, &style);
    ui.add_classes(card, &["root"]);
    let a = ui.bounds_in_scene(anchor);
    let options = PopupOptions { auto_hide: true, hide_on_escape: true, keep_inside: true, ..Default::default() };
    let popup = ui.show_popup(win, card, a.x, a.y + a.h + 8.0, options);
    ui.set_on_popup_hidden(popup, move |_| {
        OPEN.with(|o| {
            let mut o = o.borrow_mut();
            o.closed = Some((anchor, Instant::now()));
            if o.current.is_some_and(|(p, _)| p == popup) {
                o.current = None;
            }
        });
    });
    OPEN.with(|o| o.borrow_mut().current = Some((popup, anchor)));
    ui.layout();
    let mut w = ui.pref_width(card, -1.0);
    let mut h = ui.pref_height(card, w);
    if ui.width(card) > 0.0 {
        w = ui.width(card);
        h = ui.height(card);
    }
    let x = match side {
        Side::BelowLeft | Side::AboveLeft => a.x,
        Side::BelowRight | Side::AboveRight => a.x + a.w - w,
    };
    let y = place_y(side, a.y, a.h, h, ui.height(root));
    ui.set_popup_position(popup, x, y);
    crate::shell::motion::popover(ui, card);
    Some(popup)
}

/// The card's top: on the wanted side of the anchor, on the other one if only that has room. Left to the window's
/// clamping alone, a card with no room below would slide up over the button that opened it.
fn place_y(side: Side, anchor_y: f64, anchor_h: f64, h: f64, window_h: f64) -> f64 {
    let below = anchor_y + anchor_h + 8.0;
    let above = anchor_y - h - 8.0;
    let (fits_below, fits_above) = (below + h <= window_h, above >= 0.0);
    match side {
        Side::BelowLeft | Side::BelowRight if !fits_below && fits_above => above,
        Side::BelowLeft | Side::BelowRight => below,
        Side::AboveLeft | Side::AboveRight if !fits_above && fits_below => below,
        Side::AboveLeft | Side::AboveRight => above,
    }
}
