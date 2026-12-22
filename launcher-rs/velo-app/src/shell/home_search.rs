//! `ui/HomeSearch`: the search field of the top bar and its result list.

use crate::widgets;
use std::cell::RefCell;
use std::rc::Rc;
use velo_ui::prelude::*;

const MAX_ROWS: usize = 9;

#[derive(Clone)]
pub struct Entry {
    pub title: String,
    pub subtitle: String,
    pub keywords: String,
    pub choose: Rc<dyn Fn(&mut Ui)>,
    pub icon: Rc<dyn Fn(&mut Ui) -> NodeId>,
}

#[derive(Default)]
struct State {
    selected: usize,
    shown: Vec<Entry>,
    popup: Option<PopupId>,
    list: Option<(NodeId, NodeId)>, // scroll, list
}

pub fn create(ui: &mut Ui, entries: fn(&mut Ui) -> Vec<Entry>) -> NodeId {
    let field = ui.text_field("");
    ui.set_prompt_text(field, "Search profiles & servers...");
    ui.set_pref_width(field, 250.0);
    ui.set_min_width(field, 150.0);
    let state = Rc::new(RefCell::new(State::default()));
    let s = state.clone();
    let refresh: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| refresh(ui, field, &s, entries));
    let r = refresh.clone();
    ui.listen(field, Prop::Focused, move |ui, f| {
        if ui.is_focused(f) {
            let r = r.clone();
            ui.run_later(move |ui| r(ui));
        }
    });
    let r = refresh.clone();
    ui.on_mouse_clicked(field, move |ui, _| r(ui));
    let (r, s) = (refresh.clone(), state.clone());
    ui.listen(field, Prop::Text, move |ui, _| {
        s.borrow_mut().selected = 0;
        r(ui);
    });
    let (r, s) = (refresh, state);
    ui.on_key_pressed(field, move |ui, e| match e.key {
        KeyCode::Down | KeyCode::Up => {
            let (showing, len, selected) = {
                let s = s.borrow();
                (s.popup.is_some_and(|p| ui.popup_showing(p)), s.shown.len(), s.selected)
            };
            if !showing {
                r(ui);
            } else if len > 0 {
                let step = if e.key == KeyCode::Down { 1 } else { len - 1 };
                let next = (selected + step) % len;
                s.borrow_mut().selected = next;
                r(ui);
                let at = if len <= MAX_ROWS { 0.0 } else { next as f64 / (len - 1) as f64 };
                if let Some((scroll, _)) = s.borrow().list {
                    ui.set_vvalue(scroll, at);
                }
            }
            e.consume();
        }
        KeyCode::Enter => {
            let chosen = {
                let s = s.borrow();
                s.shown.get(s.selected).cloned()
            };
            if let Some(entry) = chosen {
                close(ui, field, &s);
                (entry.choose)(ui);
            }
            e.consume();
        }
        KeyCode::Escape => {
            if let Some(p) = s.borrow().popup {
                ui.hide_popup(p);
            }
            e.consume();
        }
        _ => {}
    });
    field
}

fn close(ui: &mut Ui, field: NodeId, state: &Rc<RefCell<State>>) {
    let popup = state.borrow().popup;
    if let Some(p) = popup {
        ui.hide_popup(p);
    }
    ui.set_text(field, "");
}

fn matches(entry: &Entry, query: &str) -> bool {
    let haystack = format!("{} {} {}", entry.title, entry.subtitle, entry.keywords).to_lowercase();
    query.split_whitespace().all(|t| haystack.contains(t))
}

fn refresh(ui: &mut Ui, field: NodeId, state: &Rc<RefCell<State>>, entries: fn(&mut Ui) -> Vec<Entry>) {
    let typed = ui.get_text(field);
    let query = typed.trim().to_lowercase();
    let found: Vec<Entry> = entries(ui).into_iter().filter(|e| query.is_empty() || matches(e, &query)).collect();
    let selected = {
        let mut s = state.borrow_mut();
        s.selected = s.selected.min(found.len().saturating_sub(1));
        s.shown = found.clone();
        s.selected
    };
    let open = state.borrow().popup.filter(|p| ui.popup_showing(*p));
    let (scroll, list) = match (open, state.borrow().list) {
        (Some(_), Some(nodes)) => nodes,
        _ => {
            let list = ui.vbox(2.0, &[]);
            ui.set_padding(list, 6.0);
            ui.set_style(list, "-fx-background-color: #17171d; -fx-background-radius: 10; -fx-border-color: rgba(255,255,255,0.14); -fx-border-radius: 10;");
            let scroll = ui.scroll_pane(Some(list));
            ui.set_fit_to_width(scroll, true);
            ui.set_hbar_policy(scroll, ScrollPolicy::Never);
            ui.set_style(scroll, "-fx-background: transparent; -fx-background-color: transparent;");
            (scroll, list)
        }
    };
    let mut rows = Vec::new();
    if found.is_empty() {
        let none = widgets::label(ui, &format!("Nothing matches \"{}\"", typed.trim()), &["settings-row-hint"]);
        ui.set_padding(none, (6.0, 10.0, 6.0, 10.0));
        rows.push(none);
    }
    for (i, entry) in found.iter().enumerate() {
        rows.push(row(ui, entry, i == selected, field, state));
    }
    ui.rebuild(list, &rows);
    let count = found.len().clamp(1, MAX_ROWS) as f64;
    // the list sits under the whole search box (icon and all), not under the text part of it
    let anchor = ui.parent(field).filter(|p| ui.has_class(*p, "v-search")).unwrap_or(field);
    // rows of 46 with 2 between them, 6 around and the border: one pixel short and it scrolls, cutting the padding
    // with more than fit, the view ends with the last whole row: no half row peeking
    let height = if found.len() > MAX_ROWS { count * 48.0 + 5.0 } else { count * 48.0 + 14.0 };
    if open.is_none() {
        // Ctrl+K shows the field and focuses it in one go: it has no place on screen until the next layout
        ui.layout();
    }
    ui.set_pref_viewport(scroll, ui.width(anchor).max(280.0), height);
    if open.is_none() {
        if let Some(win) = ui.window_of(field) {
            let b = ui.bounds_in_scene(anchor);
            let options = PopupOptions { auto_hide: true, hide_on_escape: true, keep_inside: true, ..Default::default() };
            let popup = ui.show_popup(win, scroll, b.x, b.y + b.h + 4.0, options);
            let mut s = state.borrow_mut();
            s.popup = Some(popup);
            s.list = Some((scroll, list));
        }
    }
}

fn row(ui: &mut Ui, entry: &Entry, highlighted: bool, field: NodeId, state: &Rc<RefCell<State>>) -> NodeId {
    let badge = ui.stack(&[]);
    widgets::fixed(ui, badge, 32.0, 32.0);
    let icon = (entry.icon)(ui);
    ui.add(badge, icon);
    widgets::round_clip(ui, badge, 32.0, 32.0, 10.0);
    let title = ui.label(&entry.title);
    ui.set_style(title, "-fx-font-family: 'Onest SemiBold'; -fx-font-size: 14px; -fx-text-fill: white;");
    let subtitle = ui.label(&entry.subtitle);
    // the popup has no `.root`: the theme's colours can't be looked up here
    ui.set_style(subtitle, "-fx-font-family: 'Onest'; -fx-font-size: 12px; -fx-text-fill: #a59ea3;");
    let text = ui.vbox(1.0, &[title, subtitle]);
    ui.set_alignment(text, Pos::CenterLeft);
    let grow = widgets::hspacer(ui);
    let row = ui.hbox(10.0, &[badge, text, grow]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.set_min_height(row, 46.0);
    ui.set_max_height(row, 46.0);
    ui.set_padding(row, (0.0, 10.0, 0.0, 8.0));
    let base = if highlighted { "rgba(255,255,255,0.12)" } else { "transparent" };
    let resting = format!("-fx-background-radius: 8; -fx-background-color: {base};");
    ui.set_style(row, &resting);
    ui.on_mouse_entered(row, move |ui, _| ui.set_style(row, "-fx-background-radius: 8; -fx-background-color: rgba(255,255,255,0.16);"));
    ui.on_mouse_exited(row, move |ui, _| ui.set_style(row, &resting));
    let (choose, state) = (entry.choose.clone(), state.clone());
    ui.on_mouse_clicked(row, move |ui, _| {
        close(ui, field, &state);
        choose(ui);
    });
    row
}
