//! Rust mode only (not in the Java launcher): the line that says what of a profile won't work, above the profile's
//! sections and over Home's play card, and the flag on a single mod or shader row.

use crate::widgets;
use std::cell::RefCell;
use std::rc::Rc;
use velo_core::instance::Instance;
use velo_system::rust_mode::{self, GapKind};
use velo_ui::prelude::*;

#[derive(Clone)]
pub struct RustNote {
    pub node: NodeId,
    title: NodeId,
    text: NodeId,
    shown: Rc<RefCell<Option<Instance>>>,
}

thread_local! {
    static HOME: RefCell<Option<RustNote>> = RefCell::default();
}

impl RustNote {
    pub fn new(ui: &mut Ui, show: impl Fn(&mut Ui, &Instance) + 'static) -> RustNote {
        let title = widgets::label(ui, "", &["pf-note-title"]);
        ui.set_min_width(title, USE_PREF_SIZE);
        let text = widgets::label(ui, "", &["pf-note-text"]);
        ui.set_min_width(text, 0.0);
        ui.set_text_overrun(text, Overrun::Ellipsis);
        ui.set_hgrow(text, Priority::Always);
        let button = widgets::button(ui, "Show", &["pf-note-show"]);
        ui.set_min_width(button, USE_PREF_SIZE);
        let icon = icons::icon_width(ui, "info", 14.0, Rgba::web("#ffb84d"), 2.2);
        let node = ui.hbox(9.0, &[icon, title, text, button]);
        ui.set_alignment(node, Pos::CenterLeft);
        ui.add_class(node, "pf-note");
        ui.set_shown(node, false);
        let shown: Rc<RefCell<Option<Instance>>> = Rc::default();
        let of = shown.clone();
        ui.on_action(button, move |ui, _| {
            let instance = of.borrow().clone();
            if let Some(instance) = instance {
                show(ui, &instance);
            }
        });
        RustNote { node, title, text, shown }
    }

    /// Looks through the profile again, in the background.
    pub fn set(&self, ui: &mut Ui, instance: Option<&Instance>) {
        *self.shown.borrow_mut() = instance.cloned();
        let Some(instance) = instance.cloned() else {
            ui.set_shown(self.node, false);
            return;
        };
        let (env, note, id) = (crate::app::app().env.clone(), self.clone(), instance.id.clone());
        widgets::background(ui, move || rust_mode::headline(&rust_mode::gaps(&env, &instance)), move |ui, found| {
            // another profile was picked meanwhile
            if !ui.exists(note.node) || note.shown.borrow().as_ref().map(|i| &i.id) != Some(&id) {
                return;
            }
            ui.set_shown(note.node, found.is_some());
            if let Some((title, text)) = found {
                ui.set_text(note.title, &title);
                ui.set_text(note.text, &text);
            }
        });
    }
}

/// Home's line; [`refresh_home`] follows the picked profile.
pub fn home(ui: &mut Ui) -> NodeId {
    let note = RustNote::new(ui, |ui, instance| crate::screens::instance::show_doctor(ui, instance));
    let node = note.node;
    HOME.with(|h| *h.borrow_mut() = Some(note));
    node
}

pub fn refresh_home(ui: &mut Ui, instance: Option<&Instance>) {
    let note = HOME.with(|h| h.borrow().clone()).filter(|n| ui.exists(n.node));
    if let Some(note) = note {
        note.set(ui, instance);
    }
}

/// The flag on a row of the Mods or Shaders list.
pub fn badge(ui: &mut Ui, kind: GapKind) -> NodeId {
    let badge = widgets::label(ui, kind.badge(), &["rust-badge"]);
    ui.set_min_width(badge, USE_PREF_SIZE);
    ui.set_max_width(badge, USE_PREF_SIZE);
    widgets::tooltip(ui, badge, kind.reason());
    badge
}
