//! The one category list of the Store and the Locker: the table, the sidebar both of them draw from it, and the
//! sub-categories that unfold under a category.

use crate::app::app;
use crate::widgets;
use std::cell::RefCell;
use std::collections::HashMap;
use std::rc::Rc;
use velo_core::data::{wear, wings};
use velo_ui::prelude::*;

/// (key, name, icon, group), in the order they are listed. A page shows the ones it has rows for.
const TABLE: [(&str, &str, &str, &str); 17] = [
    ("discover", "Discover", "compass", ""),
    ("wings", "Wings", "wings", "On you"),
    ("cloaks", "Cloaks", "cape", "On you"),
    ("headwear", "Headwear", "hat", "On you"),
    ("bodywear", "Bodywear", "shirt", "On you"),
    ("shields", "Shields", "shield", "On you"),
    ("auras", "Auras", "aura", "Effects"),
    ("emotes", "Emotes", "user", "Effects"),
    ("killfx", "Kill FX", "sword", "Effects"),
    ("pets", "Pets", "paw", "More"),
    ("bundles", "Bundles", "box", "More"),
    ("plus", "Velo+", "crown", "More"),
    ("skin", "Skin", "skin", "Profile"),
    ("namestyle", "Name style", "edit", "Profile"),
    ("badges", "Badges", "badge", "Profile"),
    ("saved", "Saved", "heart", ""),
    ("owned", "Owned", "bag", ""),
];

const SUB_HEIGHT: f64 = 30.0;
const SUB_GAP: f64 = 1.0;
const SUB_PADDING: (f64, f64) = (2.0, 4.0);
const UNFOLD_MS: f64 = 200.0;

/// A sub-category and how many items it holds.
#[derive(Clone)]
pub struct Sub {
    pub key: String,
    pub label: String,
    pub count: usize,
}

/// What a page knows about one of the table's categories.
pub struct Row {
    pub key: &'static str,
    pub count: Option<usize>,
    pub tooltip: Option<String>,
    pub subs: Vec<Sub>,
}

/// A click: the category, and the sub-category (None = all of it).
pub type Pick = Rc<dyn Fn(&mut Ui, &'static str, Option<String>)>;

thread_local! {
    /// The chosen sub-category per page ("store" / "locker").
    static CHOSEN: RefCell<HashMap<&'static str, String>> = RefCell::default();
    /// The category that was unfolded the last time each page drew its list, with its subs (to fold them away).
    static UNFOLDED: RefCell<HashMap<&'static str, (&'static str, Vec<Sub>)>> = RefCell::default();
}

pub fn chosen(page: &str) -> Option<String> {
    CHOSEN.with(|c| c.borrow().get(page).cloned())
}

pub fn choose(page: &'static str, sub: Option<String>) {
    CHOSEN.with(|c| match sub {
        Some(sub) => c.borrow_mut().insert(page, sub),
        None => c.borrow_mut().remove(page),
    });
}

/// The list itself. `selected` unfolds when it has sub-categories; only that one is ever open.
pub fn sidebar(ui: &mut Ui, page: &'static str, rows: Vec<Row>, selected: &str, pick: Pick) -> NodeId {
    let sub = chosen(page);
    let before = UNFOLDED.with(|u| u.borrow().get(page).cloned());
    let now: Option<(&'static str, Vec<Sub>)> = rows.iter().find(|r| r.key == selected && !r.subs.is_empty()).map(|r| (r.key, r.subs.clone()));
    let changed = before.as_ref().map(|b| b.0) != now.as_ref().map(|n| n.0);

    let nav = ui.vbox(2.0, &[]);
    let mut group_before: Option<&str> = None;
    for (key, name, icon, group) in TABLE {
        let Some(row) = rows.iter().find(|r| r.key == key) else {
            continue;
        };
        if group_before != Some(group) {
            if !group.is_empty() {
                let head = widgets::label(ui, group, &["shop-group"]);
                if group_before.is_none() {
                    ui.add_class(head, "shop-group-first");
                }
                ui.add(nav, head);
            } else if group_before.is_some() {
                let line = crate::screens::parts::line(ui);
                ui.set_margin(line, (10.0, 10.0, 8.0, 10.0));
                ui.add(nav, line);
            }
            group_before = Some(group);
        }
        let on = key == selected;
        let open = on && !row.subs.is_empty();
        let tone = Rgba::web(if on { "#161718" } else { "#cfccc5" });
        let glyph = icons::icon(ui, icon, 17.0, tone);
        let label = widgets::label(ui, name, &["shop-cat-name"]);
        let spacer = widgets::hspacer(ui);
        let line = ui.hbox(10.0, &[glyph, label, spacer]);
        if let Some(n) = row.count.filter(|n| *n > 0) {
            let n = widgets::label(ui, &n.to_string(), &["shop-cat-count"]);
            ui.add(line, n);
        }
        // the arrow keeps its room on every row, so the counts line up
        let arrow = if row.subs.is_empty() {
            let gap = ui.region();
            widgets::fixed(ui, gap, 12.0, 12.0);
            gap
        } else {
            icons::icon(ui, if open { "chevron-down" } else { "chevron-right" }, 12.0, tone)
        };
        ui.add(line, arrow);
        ui.set_alignment(line, Pos::CenterLeft);
        ui.add_class(line, "shop-cat");
        ui.toggle_class(line, "shop-cat-on", on);
        ui.set_cursor(line, Cursor::Hand);
        if let Some(tip) = &row.tooltip {
            widgets::tooltip(ui, line, tip);
        }
        let click = pick.clone();
        let chosen_here = sub.is_some();
        ui.on_mouse_clicked(line, move |ui, _| {
            if !on || chosen_here {
                click(ui, key, None);
            }
        });
        ui.add(nav, line);

        if open {
            let list = sub_list(ui, key, &row.subs, sub.as_deref(), &pick);
            ui.add(nav, list);
            unfold(ui, list, row.subs.len(), changed, true);
        } else if changed {
            if let Some((_, subs)) = before.as_ref().filter(|b| b.0 == key) {
                let list = sub_list(ui, key, subs, None, &pick);
                ui.set_mouse_transparent(list, true);
                ui.add(nav, list);
                unfold(ui, list, subs.len(), true, false);
            }
        }
    }
    UNFOLDED.with(|u| match now {
        Some(now) => u.borrow_mut().insert(page, now),
        None => u.borrow_mut().remove(page),
    });
    nav
}

fn sub_list(ui: &mut Ui, category: &'static str, subs: &[Sub], chosen: Option<&str>, pick: &Pick) -> NodeId {
    let list = ui.vbox(SUB_GAP, &[]);
    ui.set_padding(list, (SUB_PADDING.0, 0.0, SUB_PADDING.1, 0.0));
    for sub in subs {
        let label = widgets::label(ui, &sub.label, &["shop-sub-name"]);
        ui.set_max_width(label, MAX);
        ui.set_hgrow(label, Priority::Always);
        // an empty count is left blank (the Locker lists groups you own nothing of yet)
        let count = if sub.count > 0 { sub.count.to_string() } else { String::new() };
        let count = widgets::label(ui, &count, &["shop-cat-count"]);
        // under the parent's arrow column
        let gap = ui.region();
        widgets::fixed(ui, gap, 16.0, 12.0);
        let line = ui.hbox(6.0, &[label, count, gap]);
        ui.set_alignment(line, Pos::CenterLeft);
        ui.add_class(line, "shop-sub");
        ui.toggle_class(line, "shop-sub-on", chosen == Some(sub.key.as_str()));
        ui.set_min_height(line, SUB_HEIGHT);
        ui.set_pref_height(line, SUB_HEIGHT);
        ui.set_max_height(line, SUB_HEIGHT);
        ui.set_cursor(line, Cursor::Hand);
        let (click, key) = (pick.clone(), sub.key.clone());
        ui.on_mouse_clicked(line, move |ui, _| click(ui, category, Some(key.clone())));
        ui.add(list, line);
    }
    list
}

/// Holds the sub list at its height, or slides it open / shut.
fn unfold(ui: &mut Ui, list: NodeId, rows: usize, animate: bool, open: bool) {
    let full = rows as f64 * SUB_HEIGHT + rows.saturating_sub(1) as f64 * SUB_GAP + SUB_PADDING.0 + SUB_PADDING.1;
    let (from, to) = if open { (0.0, full) } else { (full, 0.0) };
    let start = if animate { from } else { to };
    ui.set_min_height(list, 0.0);
    ui.set_pref_height(list, start);
    ui.set_max_height(list, start);
    widgets::follow_clip(ui, list, 0.0);
    if animate {
        let move_to = ui.timeline(vec![KeyFrame::new(
            UNFOLD_MS,
            vec![
                KeyValue::eased(Target::PrefHeight(list), to, Interpolator::EaseOut),
                KeyValue::eased(Target::MaxHeight(list), to, Interpolator::EaseOut),
            ],
        )]);
        ui.play(move_to);
    }
}

/// The groups of `order` that hold something, counted. A single group is no choice: empty then.
fn counted(order: &[(String, String)], keys: &[String]) -> Vec<Sub> {
    let subs: Vec<Sub> = order
        .iter()
        .map(|(key, label)| Sub { key: key.clone(), label: label.clone(), count: keys.iter().filter(|k| *k == key).count() })
        .filter(|s| s.count > 0)
        .collect();
    if subs.len() < 2 { Vec::new() } else { subs }
}

const WEAR_GROUPS: [&str; 14] = [
    "Hats", "Ears", "Glasses", "Masks", "Headbands", "Backpacks", "Back gear", "Scarves", "Chains", "Gloves", "Watches", "Hand FX", "Shoes",
    "Foot FX",
];

/// The sub-category a wearable is listed under.
pub fn wear_group(item: &wear::WearType) -> &'static str {
    if wear::headwear(&item.slot) {
        return item.category();
    }
    let name = item.name.to_lowercase();
    match item.slot.as_str() {
        "back" if name.contains("pack") && !name.contains("jetpack") => "Backpacks",
        "back" => "Back gear",
        "neck" if name.contains("scarf") => "Scarves",
        "neck" => "Chains",
        "wrist" if item.is_fx() => "Hand FX",
        "wrist" if name.contains("glove") => "Gloves",
        "wrist" => "Watches",
        "feet" => "Shoes",
        _ => "Foot FX",
    }
}

pub fn wear_subs<'a>(items: impl Iterator<Item = &'a wear::WearType>) -> Vec<Sub> {
    let keys: Vec<String> = items.map(|w| wear_group(w).to_string()).collect();
    let order: Vec<(String, String)> = WEAR_GROUPS.iter().map(|g| (g.to_string(), g.to_string())).collect();
    counted(&order, &keys)
}

/// A wing pair's sub-category: its collection, "" for the ones outside any.
pub fn wing_group(item: &wings::WingType) -> String {
    if wings::collection(&app().env, &item.collection).is_some() { item.collection.clone() } else { String::new() }
}

pub fn wing_subs<'a>(items: impl Iterator<Item = &'a wings::WingType>) -> Vec<Sub> {
    let keys: Vec<String> = items.map(wing_group).collect();
    let mut order: Vec<(String, String)> = wings::collections(&app().env).into_iter().map(|c| (c.id, c.name)).collect();
    // collections with nothing for sale any more still hold what is owned
    for key in &keys {
        if !order.iter().any(|o| &o.0 == key) {
            if let Some(c) = wings::collection(&app().env, key) {
                order.push((c.id, c.name));
            }
        }
    }
    order.push((String::new(), "More wings".into()));
    counted(&order, &keys)
}

/// Which collection each cloak of the Store belongs to (cloaks outside any are "").
pub fn cloak_groups() -> HashMap<String, String> {
    wings::server_items(&app().env, "cape")
        .iter()
        .filter_map(|v| {
            let id = v.get("id")?.as_str()?.to_string();
            Some((id, v.get("collection").and_then(|c| c.as_str()).unwrap_or("").to_string()))
        })
        .collect()
}

pub fn cloak_subs<'a>(groups: &HashMap<String, String>, ids: impl Iterator<Item = &'a str>) -> Vec<Sub> {
    let keys: Vec<String> = ids.map(|id| groups.get(id).cloned().unwrap_or_default()).collect();
    let mut found: Vec<&String> = keys.iter().filter(|k| !k.is_empty()).collect();
    found.sort();
    found.dedup();
    let mut order: Vec<(String, String)> = found
        .into_iter()
        .map(|key| (key.clone(), wings::collection(&app().env, key).map_or_else(|| title_case(key), |c| c.name)))
        .collect();
    order.sort_by(|a, b| a.1.cmp(&b.1));
    order.push((String::new(), "Classics".into()));
    counted(&order, &keys)
}

fn title_case(key: &str) -> String {
    key.split('_')
        .map(|word| {
            let mut chars = word.chars();
            chars.next().map_or_else(String::new, |c| c.to_uppercase().collect::<String>() + chars.as_str())
        })
        .collect::<Vec<_>>()
        .join(" ")
}
