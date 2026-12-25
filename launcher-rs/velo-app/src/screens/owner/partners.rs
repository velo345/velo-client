//! `ui/OwnerPartners` (Owner panel > Partner servers): the servers shown at the top of Discover (launcher and game), in
//! this order. Add, edit, reorder and remove, then Save.

use super::{array, str_or};
use crate::app::app;
use crate::widgets;
use serde_json::{json, Map, Value};
use std::cell::RefCell;
use std::rc::Rc;
use velo_ui::prelude::*;

#[derive(Clone)]
struct Row {
    name: NodeId,
    address: NodeId,
    description: NodeId,
    versions: NodeId,
    accent: NodeId,
    id: Option<String>,
}

fn field(ui: &mut Ui, value: &str, prompt: &str, width: f64) -> NodeId {
    let f = ui.text_field(value);
    ui.set_prompt_text(f, prompt);
    ui.set_pref_width(f, width);
    f
}

fn new_row(ui: &mut Ui, id: Option<&str>, name: &str, address: &str, description: &str, versions: &str, accent: &str) -> Row {
    Row {
        name: field(ui, name, "Name", 160.0),
        address: field(ui, address, "play.example.net", 180.0),
        description: field(ui, description, "One line about it", 260.0),
        versions: field(ui, versions, "1.21.11 - 26.3", 110.0),
        accent: field(ui, accent, "#ff2d3c", 80.0),
        id: id.filter(|i| !i.is_empty()).map(str::to_string),
    }
}

pub fn build(ui: &mut Ui) -> NodeId {
    let rows = ui.vbox(10.0, &[]);
    let list: Rc<RefCell<Vec<Row>>> = Rc::default();
    let status = widgets::label(ui, "Loading...", &["settings-row-hint"]);
    let redraw: Rc<RefCell<Option<Rc<dyn Fn(&mut Ui)>>>> = Rc::default();
    {
        let (list, slot) = (list.clone(), redraw.clone());
        *redraw.borrow_mut() = Some(Rc::new(move |ui: &mut Ui| {
            let again = slot.borrow().clone().expect("set");
            // the text fields live on: only the old rows around them (and their buttons) are thrown away
            for old in ui.children(rows) {
                let fields: Vec<NodeId> = ui.children(old).into_iter().filter(|n| list.borrow().iter().any(|r| [r.name, r.address, r.description, r.versions, r.accent].contains(n))).collect();
                for f in fields {
                    ui.remove(old, f);
                }
            }
            let nodes: Vec<NodeId> = (0..list.borrow().len()).map(|i| row_node(ui, &list, i, again.clone())).collect();
            ui.rebuild(rows, &nodes);
        }));
    }
    let redraw_now = {
        let slot = redraw.clone();
        move |ui: &mut Ui| {
            let again = slot.borrow().clone();
            if let Some(again) = again {
                again(ui);
            }
        }
    };
    let add = widgets::button(ui, "Add partner server", &["ghost-button"]);
    {
        let (list, redraw) = (list.clone(), redraw_now.clone());
        ui.on_action(add, move |ui, _| {
            let row = new_row(ui, None, "", "", "", "", "");
            list.borrow_mut().push(row);
            redraw(ui);
        });
    }
    let save = widgets::button(ui, "Save", &["primary-button"]);
    {
        let list = list.clone();
        ui.on_action(save, move |ui, _| {
            let mut out = Vec::new();
            for r in list.borrow().iter() {
                let mut p = Map::new();
                if let Some(id) = &r.id {
                    p.insert("id".into(), json!(id));
                }
                for (key, node) in [("name", r.name), ("address", r.address), ("description", r.description), ("versions", r.versions)] {
                    p.insert(key.into(), json!(ui.get_text(node).trim()));
                }
                if !ui.get_text(r.accent).trim().is_empty() {
                    p.insert("accent".into(), json!(ui.get_text(r.accent).trim()));
                }
                out.push(Value::Object(p));
            }
            ui.set_text(status, "Saving...");
            let (store, count) = (app().net.store.clone(), out.len());
            widgets::background(
                ui,
                move || match store.save_admin_partners(Value::Array(out)) {
                    Ok(_) => format!("Saved - {count} partner server{} in Discover", if count == 1 { "" } else { "s" }),
                    Err(e) => e.message,
                },
                move |ui, text| {
                    if ui.exists(status) {
                        ui.set_text(status, &text);
                    }
                },
            );
        });
    }
    {
        let store = app().net.store.clone();
        let list = list.clone();
        widgets::background(
            ui,
            move || if super::demo::on() { Some(super::demo::partners()) } else { store.admin_partners().ok() },
            move |ui, json| {
                if !ui.exists(status) {
                    return;
                }
                let Some(json) = json else { return ui.set_text(status, "Couldn't load the partner list") };
                for p in array(&json, "partners") {
                    let row = new_row(
                        ui,
                        Some(&str_or(&p, "id", "")),
                        &str_or(&p, "name", ""),
                        &str_or(&p, "address", ""),
                        &str_or(&p, "description", ""),
                        &str_or(&p, "versions", ""),
                        &str_or(&p, "accent", ""),
                    );
                    list.borrow_mut().push(row);
                }
                ui.set_text(status, if list.borrow().is_empty() { "No partner servers yet - add your first one." } else { "" });
                redraw_now(ui);
            },
        );
    }
    let title = widgets::label(ui, "Partner servers", &["settings-card-title"]);
    let hint = widgets::label(
        ui,
        "Shown first in Discover, in the launcher (Servers page) and in game (title screen > Discover). Players join them directly.",
        &["settings-row-hint"],
    );
    ui.set_wrap_text(hint, true);
    let actions = ui.hbox(8.0, &[add, save]);
    let card = ui.vbox(12.0, &[title, hint, rows, actions, status]);
    ui.add_class(card, "card");
    ui.set_padding(card, (16.0, 18.0, 16.0, 18.0));
    card
}

fn row_node(ui: &mut Ui, list: &Rc<RefCell<Vec<Row>>>, index: usize, redraw: Rc<dyn Fn(&mut Ui)>) -> NodeId {
    let r = list.borrow()[index].clone();
    let count = list.borrow().len();
    let up = widgets::button(ui, "\u{2191}", &["ghost-button"]);
    ui.set_disable(up, index == 0);
    let down = widgets::button(ui, "\u{2193}", &["ghost-button"]);
    ui.set_disable(down, index + 1 == count);
    let remove = widgets::button(ui, "Remove", &["danger-ghost-button"]);
    for (button, kind) in [(up, 0), (down, 1), (remove, 2)] {
        let (list, redraw) = (list.clone(), redraw.clone());
        ui.on_action(button, move |ui, _| {
            {
                let mut l = list.borrow_mut();
                match kind {
                    0 => l.swap(index, index - 1),
                    1 => l.swap(index, index + 1),
                    _ => {
                        l.remove(index);
                    }
                }
            }
            redraw(ui);
        });
    }
    ui.set_hgrow(r.description, Priority::Always);
    let row = ui.hbox(8.0, &[r.name, r.address, r.description, r.versions, r.accent, up, down, remove]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.set_padding(row, (4.0, 0.0, 4.0, 0.0));
    row
}
