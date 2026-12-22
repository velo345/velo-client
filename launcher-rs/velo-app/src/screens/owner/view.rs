//! `ui/OwnerView`: the owner's panel. A side nav like Settings: Cosmetics (status, price, last day in the store,
//! collection, which collection the store features), Bundles, Collections, Players, Partner servers, Reports.

use super::{demo, array, flag, int_of, partners, players, previews, reports, str_or};
use crate::app::{app, App};
use crate::screens::{kit, store::tiles};
use crate::shell::toasts;
use crate::widgets;
use chrono::{Datelike, NaiveDate, TimeZone};
use serde_json::{json, Map, Value};
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::icons;
use velo_ui::pickers::Date;
use velo_ui::prelude::*;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
enum Tab {
    Cosmetics,
    Bundles,
    Collections,
    Players,
    Partners,
    Reports,
}

const TABS: [Tab; 6] = [Tab::Players, Tab::Cosmetics, Tab::Bundles, Tab::Collections, Tab::Partners, Tab::Reports];

/// Cosmetic rows are built this many at a time: each carries a picture and five controls.
const PAGE: usize = 24;

struct State {
    tab: Tab,
    filter: String,
    query: String,
    /// The bundle being edited (a copy), or None for none; an object without "id" is a new one.
    editing: Option<Value>,
}

thread_local! {
    /// The last catalogue from the server, and whether the next build may show it instead of asking again (a tab or
    /// filter switch changes nothing on the server).
    static CACHE: RefCell<Option<Rc<Value>>> = const { RefCell::new(None) };
    static REUSE: std::cell::Cell<bool> = const { std::cell::Cell::new(false) };
    static STATE: RefCell<State> = RefCell::new(State { tab: Tab::Players, filter: "all".into(), query: String::new(), editing: None });
}

fn with<R>(f: impl FnOnce(&mut State) -> R) -> R {
    STATE.with(|s| f(&mut s.borrow_mut()))
}

fn tab() -> Tab {
    with(|s| s.tab)
}

fn new_bundle() -> Value {
    json!({ "active": true, "items": [] })
}

/// Opens on the Bundles tab next time (with the new-bundle editor open when `new`).
pub fn show_bundles_tab(new: bool) {
    with(|s| {
        s.tab = Tab::Bundles;
        s.editing = new.then(new_bundle);
    });
}

/// `LauncherApp.showOwner`.
pub fn show(app_: &Rc<App>, ui: &mut Ui) {
    app_.set_current_page(show);
    // page state first: set up the other way round (coming from Home) the page had no panel behind it
    app_.set_active_page(ui, "store");
    let page = build(ui, Rc::new(|ui| show(&app(), ui)));
    app_.set_content(ui, page);
}

type Rebuild = Rc<dyn Fn(&mut Ui)>;

fn build(ui: &mut Ui, rebuild: Rebuild) -> NodeId {
    let overline = widgets::label(ui, "OWNER", &["t-overline"]);
    let heading = widgets::label(ui, "Owner panel", &["t-title"]);
    let sub = widgets::label(ui, "Release cosmetics, build bundles, run drops and look after players.", &["t-muted"]);
    let words = ui.vbox(4.0, &[overline, heading, sub]);
    let push = widgets::hspacer(ui);
    let close = crate::screens::parts::close_button(ui);
    let head = ui.hbox(12.0, &[words, push, close]);
    ui.set_alignment(head, Pos::TopLeft);

    let kpis = ui.hbox(12.0, &[]);
    let nav = ui.vbox(2.0, &[]);
    ui.set_min_width(nav, 200.0);
    ui.set_pref_width(nav, 210.0);
    let body = ui.vbox(14.0, &[]);
    ui.set_hgrow(body, Priority::Always);
    let skeleton = crate::skeleton::list(ui, 5);
    ui.add(body, skeleton);
    fill_nav(ui, nav, None, &rebuild);

    let r = rebuild.clone();
    let render: Rc<dyn Fn(&mut Ui, &Value)> = Rc::new(move |ui, data| {
        if !ui.exists(body) {
            return;
        }
        fill_nav(ui, nav, Some(data), &r);
        let items = items(data);
        let count = |s: &str| items.iter().filter(|i| status(i) == s).count() as i64;
        let live = bundles(data).iter().filter(|b| flag(b, "active")).count() as i64;
        let cards = [kpi(ui, "Released", count("released"), "#3DDC97"), kpi(ui, "Testing", count("testing"), "#5AA9FF"), kpi(ui, "Hidden", count("hidden"), "#A9A9B3"), kpi(ui, "Bundles live", live, "#F7C04A")];
        ui.rebuild(kpis, &cards);
        let page = match tab() {
            Tab::Cosmetics => cosmetics(ui, data, &r),
            Tab::Bundles => bundles_tab(ui, data, &r),
            Tab::Collections => collections(ui, data, &r),
            Tab::Players => players::build(ui, data),
            Tab::Partners => partners::build(ui),
            Tab::Reports => reports::build(ui),
        };
        ui.rebuild(body, &[page]);
    });
    match CACHE.with(|c| c.borrow().clone()).filter(|_| REUSE.replace(false)) {
        Some(data) => render(ui, &data),
        None => {
            let store = app().net.store.clone();
            // `-Dvelo.gateOwner`: a made-up catalogue for pictures of this page without a server
            let demo = demo::on();
            kit::run(
                ui,
                move || if demo { Ok(demo::catalogue()) } else { store.admin_cosmetics().map_err(|e| e.message) },
                move |ui, data| {
                    let data = Rc::new(data);
                    CACHE.with(|c| *c.borrow_mut() = Some(data.clone()));
                    render(ui, &data);
                },
                move |ui, error| {
                    if !ui.exists(body) {
                        return;
                    }
                    let failed = widgets::label(ui, &error, &["t-muted"]);
                    ui.set_wrap_text(failed, true);
                    ui.rebuild(body, &[failed]);
                },
            );
        }
    }

    let columns = ui.hbox(28.0, &[nav, body]);
    let root = ui.vbox(20.0, &[head, kpis, columns]);
    ui.set_padding(root, (4.0, 24.0, 24.0, 4.0));
    let scroll = ui.scroll_pane(Some(root));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    let wrapper = ui.vbox(0.0, &[scroll]);
    ui.add_class(wrapper, "page");
    ui.set_vgrow(scroll, Priority::Always);
    ui.set_vgrow(wrapper, Priority::Always);
    wrapper
}

fn fill_nav(ui: &mut Ui, nav: NodeId, data: Option<&Value>, rebuild: &Rebuild) {
    let mut entries = Vec::new();
    for t in TABS {
        let (name, icon) = match t {
            Tab::Cosmetics => ("Cosmetics", "wings"),
            Tab::Bundles => ("Bundles", "box"),
            Tab::Collections => ("Collections", "grid"),
            Tab::Players => ("Players", "user"),
            Tab::Partners => ("Partner servers", "globe"),
            Tab::Reports => ("Reports", "shield"),
        };
        let count_text = match (data, t) {
            (Some(d), Tab::Cosmetics) => array(d, "items").len().to_string(),
            (Some(d), Tab::Bundles) => bundles(d).len().to_string(),
            (Some(d), Tab::Collections) => array(d, "collections").len().to_string(),
            _ => String::new(),
        };
        let count = widgets::label(ui, &count_text, &["snav-count"]);
        let spacer = ui.region();
        ui.set_hgrow(spacer, Priority::Always);
        let active = t == tab();
        let glyph = icons::icon(ui, icon, 16.0, Rgba::web(if active { "#FFFFFF" } else { "#A9A9B3" }));
        let label = widgets::label(ui, name, &[if active { "t-strong" } else { "t-muted" }]);
        let graphic = ui.hbox(10.0, &[glyph, label, spacer, count]);
        ui.set_alignment(graphic, Pos::CenterLeft);
        ui.set_max_width(graphic, f64::MAX);
        let entry = ui.button("");
        ui.set_graphic(entry, Some(graphic));
        ui.set_classes(entry, &["button", "snav", "no-motion"]);
        if active {
            ui.add_class(entry, "snav-active");
        }
        ui.listen(entry, Prop::Width, move |ui, e| {
            let w = ui.width(e);
            ui.set_pref_width(graphic, w - 26.0);
        });
        ui.set_max_width(entry, f64::MAX);
        let r = rebuild.clone();
        ui.on_action(entry, move |ui, _| {
            with(|s| s.tab = t);
            REUSE.set(true);
            r(ui);
        });
        entries.push(entry);
    }
    ui.rebuild(nav, &entries);
}

fn kpi(ui: &mut Ui, label: &str, value: i64, color: &str) -> NodeId {
    let number = widgets::label(ui, &value.to_string(), &["t-title-sm"]);
    let dot = ui.region();
    widgets::fixed(ui, dot, 8.0, 8.0);
    ui.set_style(dot, &format!("-fx-background-color: {color}; -fx-background-radius: 4;"));
    let name = widgets::label(ui, label, &["t-muted"]);
    let top = ui.hbox(8.0, &[dot, name]);
    ui.set_alignment(top, Pos::CenterLeft);
    let card = ui.vbox(4.0, &[top, number]);
    ui.add_class(card, "card");
    ui.set_padding(card, (10.0, 16.0, 10.0, 16.0));
    ui.set_min_width(card, 150.0);
    ui.set_hgrow(card, Priority::Always);
    ui.set_max_width(card, f64::MAX);
    card
}

// ---- helpers ----

fn items(data: &Value) -> Vec<Value> {
    array(data, "items")
}

fn item(data: &Value, id: &str) -> Option<Value> {
    items(data).into_iter().find(|i| str_or(i, "id", "") == id)
}

fn bundles(data: &Value) -> Vec<Value> {
    array(data, "bundles")
}

fn status(item: &Value) -> String {
    str_or(item, "status", "testing")
}

fn collection_ids(data: &Value) -> Vec<String> {
    let mut ids = vec![String::new()];
    ids.extend(array(data, "collections").iter().map(|c| str_or(c, "id", "")));
    ids
}

fn hint(ui: &mut Ui, text: &str) -> NodeId {
    let l = widgets::label(ui, text, &["t-muted"]);
    ui.set_wrap_text(l, true);
    l
}

fn field_label(ui: &mut Ui, text: &str) -> NodeId {
    widgets::label(ui, text, &["field-label"])
}

fn labeled(ui: &mut Ui, text: &str, control: NodeId) -> NodeId {
    let l = field_label(ui, text);
    ui.vbox(5.0, &[l, control])
}

/// A saved item, put into the cached catalogue too, so a later tab switch shows it.
fn remember(saved: &Value) {
    CACHE.with(|c| {
        let mut slot = c.borrow_mut();
        let Some(data) = slot.as_ref() else { return };
        let mut data = (**data).clone();
        if let Some(item) = data.get_mut("items").and_then(Value::as_array_mut).and_then(|l| l.iter_mut().find(|i| i.get("id") == saved.get("id"))) {
            *item = saved.clone();
        }
        *slot = Some(Rc::new(data));
    });
}

/// The call on its own thread, the answer on the UI thread.
fn call(ui: &mut Ui, work: impl FnOnce(&velo_net::social::StoreApi) -> Result<Value, velo_net::social::StoreError> + Send + 'static, ok: impl FnOnce(&mut Ui, Value) + 'static, err: impl FnOnce(&mut Ui, String) + 'static) {
    let store = app().net.store.clone();
    kit::run(ui, move || work(&store).map_err(|e| e.message), ok, err);
}

fn utc(millis: i64) -> NaiveDate {
    chrono::Utc.timestamp_millis_opt(millis).single().map_or(NaiveDate::default(), |t| t.date_naive())
}

/// The last day an item is in the store: stored as the start of the day after (UTC).
fn last_day(until: i64) -> Date {
    let d = utc(until - 1);
    Date { year: d.year(), month: d.month(), day: d.day() }
}

/// The start of the day after `date`, UTC, in epoch milliseconds.
fn day_after(date: Date) -> i64 {
    NaiveDate::from_ymd_opt(date.year, date.month, date.day).and_then(|d| d.succ_opt()).map_or(0, |d| d.and_hms_opt(0, 0, 0).map_or(0, |t| t.and_utc().timestamp_millis()))
}

fn pill(ui: &mut Ui, status: &str) -> NodeId {
    let text = status[..1].to_uppercase() + &status[1..];
    widgets::label(
        ui,
        &text,
        &["badge", match status {
            "released" => "badge-green",
            "testing" => "badge-blue",
            _ => "badge-grey",
        }],
    )
}

// ---- Cosmetics ----

fn cosmetics(ui: &mut Ui, data: &Value, rebuild: &Rebuild) -> NodeId {
    let collection_ids = collection_ids(data);
    let all = items(data);
    let filters = ui.hbox(6.0, &[]);
    ui.set_alignment(filters, Pos::CenterLeft);
    for f in ["all", "testing", "released", "hidden"] {
        let count = if f == "all" { all.len() } else { all.iter().filter(|i| status(i) == f).count() };
        let b = ui.button(&format!("{}{}  {count}", f[..1].to_uppercase(), &f[1..]));
        ui.set_classes(b, &["button", "fchip", "no-motion"]);
        if with(|s| s.filter == f) {
            ui.add_class(b, "fchip-active");
        }
        let r = rebuild.clone();
        ui.on_action(b, move |ui, _| {
            with(|s| s.filter = f.into());
            REUSE.set(true);
            r(ui);
        });
        ui.add(filters, b);
    }
    let search = ui.text_field(&with(|s| s.query.clone()));
    ui.set_prompt_text(search, "Search name or id");
    ui.set_pref_width(search, 220.0);

    let featured_items: Vec<&str> = collection_ids.iter().map(String::as_str).collect();
    let featured = ui.combo_box(&featured_items);
    ui.set_combo_value(featured, &str_or(data, "featured", ""));
    ui.set_combo_prompt(featured, "Newest");
    let featured_result = hint(ui, "");
    let save_featured = widgets::button(ui, "Feature", &["ghost-button"]);
    ui.on_action(save_featured, move |ui, _| {
        // Java sends the box's value as it is: "" for the newest collection, null only when nothing is set at all
        let chosen = ui.combo_value(featured).map(|v| v.to_string());
        let store = app().net.store.clone();
        let c = chosen.clone();
        kit::run(
            ui,
            move || store.admin_featured(c.as_deref()).map_err(|e| e.message),
            move |ui, ()| {
                let name = chosen.as_deref().filter(|c| !c.trim().is_empty()).unwrap_or("the newest collection");
                toasts::show(ui, save_featured, "check", "#3DDC97", &format!("Store now features {name}"))
            },
            move |ui, e| ui.set_text(featured_result, &e),
        );
    });
    let spacer = ui.region();
    ui.set_hgrow(spacer, Priority::Always);
    let fl = field_label(ui, "FEATURED");
    let feature = ui.hbox(8.0, &[fl, featured, save_featured, featured_result]);
    ui.set_alignment(feature, Pos::CenterLeft);
    let toolbar = ui.hbox(12.0, &[search, filters, spacer, feature]);
    ui.set_alignment(toolbar, Pos::CenterLeft);

    let list = ui.vbox(8.0, &[]);
    let mut sorted = all;
    sorted.sort_by(|a, b| {
        let rank = |o: &Value| match status(o).as_str() {
            "testing" => 0,
            "released" => 1,
            _ => 2,
        };
        rank(a).cmp(&rank(b)).then_with(|| str_or(a, "name", "").cmp(&str_or(b, "name", "")))
    });
    let filter = with(|s| s.filter.clone());
    let wanted: Rc<Vec<(String, Value)>> = Rc::new(
        sorted
            .into_iter()
            .filter(|it| filter == "all" || status(it) == filter)
            .map(|it| (format!("{} {}", str_or(&it, "name", ""), str_or(&it, "id", "")).to_lowercase(), it))
            .collect(),
    );
    let more = widgets::button(ui, "Show more", &["ghost-button"]);
    ui.set_max_width(more, MAX);
    // how many matching rows are on screen; more are built as asked for
    let shown: Rc<std::cell::Cell<usize>> = Rc::default();
    let collections = Rc::new(collection_ids);
    let fill: Rc<dyn Fn(&mut Ui, bool)> = {
        let shown = shown.clone();
        Rc::new(move |ui: &mut Ui, restart: bool| {
            let q = with(|s| s.query.trim().to_lowercase());
            let matching: Vec<&Value> = wanted.iter().filter(|(key, _)| q.is_empty() || key.contains(&q)).map(|(_, it)| it).collect();
            if restart {
                ui.rebuild(list, &[]);
                shown.set(0);
            }
            for it in matching.iter().skip(shown.get()).take(PAGE) {
                let row = item_row(ui, it, &collections);
                ui.add(list, row);
            }
            shown.set((shown.get() + PAGE).min(matching.len()));
            let left = matching.len() - shown.get();
            ui.set_shown(more, left > 0);
            ui.set_text(more, &format!("Show more ({left})"));
        })
    };
    let f = fill.clone();
    ui.on_action(more, move |ui, _| f(ui, false));
    let f = fill.clone();
    ui.listen(search, Prop::Text, move |ui, n| {
        let text = ui.get_text(n);
        with(|s| s.query = text);
        f(ui, true);
    });
    fill(ui, true);
    let help = hint(
        ui,
        "Released = in the store (inside its window). Testing = only you hand it out, and everyone sees it on whoever has it. Hidden = out of the store, but owners keep it.",
    );
    let columns = column_header(ui);
    let table = ui.vbox(6.0, &[columns, list]);
    ui.vbox(14.0, &[toolbar, help, table, more])
}

/// The cosmetics table's columns after the picture and the name: status, price, last day, collection, save.
const COLUMNS: [f64; 5] = [112.0, 76.0, 160.0, 134.0, 60.0];

/// Gives a cell its column's width, so header and rows line up.
fn cell(ui: &mut Ui, node: NodeId, width: f64) -> NodeId {
    let boxed = ui.hbox(2.0, &[node]);
    ui.set_alignment(boxed, Pos::CenterLeft);
    ui.set_min_width(boxed, width);
    ui.set_pref_width(boxed, width);
    ui.set_max_width(boxed, width);
    boxed
}

fn column_header(ui: &mut Ui) -> NodeId {
    let art = ui.region();
    widgets::fixed(ui, art, 56.0, 1.0);
    let item = field_label(ui, "ITEM");
    ui.set_hgrow(item, Priority::Always);
    ui.set_max_width(item, MAX);
    ui.set_min_width(item, 0.0);
    let row = ui.hbox(10.0, &[art, item]);
    for (text, width) in ["STATUS", "PRICE", "LAST DAY", "COLLECTION", ""].into_iter().zip(COLUMNS) {
        let label = field_label(ui, text);
        let boxed = cell(ui, label, width);
        ui.add(row, boxed);
    }
    ui.set_padding(row, (0.0, 12.0, 0.0, 12.0));
    row
}

fn item_row(ui: &mut Ui, it: &Value, collection_ids: &[String]) -> NodeId {
    let id = str_or(it, "id", "");
    let art = previews::thumb(ui, it, 56.0, 44.0);
    let name = widgets::label(ui, &str_or(it, "name", &id), &["t-strong"]);
    let id_label = widgets::label(ui, &id, &["t-mono"]);
    let first_pill = pill(ui, &status(it));
    let title_row = ui.hbox(8.0, &[name, first_pill]);
    ui.set_alignment(title_row, Pos::CenterLeft);
    let names = ui.vbox(2.0, &[title_row, id_label]);
    ui.set_min_width(names, 0.0);
    ui.set_hgrow(names, Priority::Always);

    let status_box = ui.combo_box(&["released", "testing", "hidden"]);
    ui.set_combo_value(status_box, &status(it));
    ui.set_pref_width(status_box, COLUMNS[0]);
    let price = ui.text_field(&int_of(it, "price").to_string());
    ui.set_pref_width(price, COLUMNS[1]);
    ui.set_prompt_text(price, "Price");
    let until = ui.date_picker();
    ui.set_date_prompt(until, "No end");
    ui.set_pref_width(until, 134.0);
    if it.get("availableUntil").is_some_and(|v| !v.is_null()) {
        ui.set_date_value(until, Some(last_day(int_of(it, "availableUntil"))));
    }
    let clear = ui.button("");
    let glyph = icons::icon(ui, "close", 12.0, Rgba::web("#A9A9B3"));
    ui.set_graphic(clear, Some(glyph));
    ui.add_class(clear, "icon-button-flat");
    ui.on_action(clear, move |ui, _| ui.set_date_value(until, None));
    ui.set_visible(clear, ui.date_value(until).is_some());
    ui.listen(until, Prop::Value, move |ui, n| {
        let some = ui.date_value(n).is_some();
        ui.set_visible(clear, some);
    });
    // "None" stands for no collection (Java's button cell shows it for the empty id)
    let names_list: Vec<&str> = collection_ids.iter().map(|c| if c.is_empty() { "None" } else { c.as_str() }).collect();
    let collection = ui.combo_box(&names_list);
    let current = str_or(it, "collection", "");
    ui.set_combo_value(collection, if current.is_empty() { "None" } else { &current });
    ui.set_pref_width(collection, COLUMNS[3]);
    let result = hint(ui, "");
    ui.set_shown(result, false);
    ui.listen(result, Prop::Text, |ui, r| {
        let any = !ui.get_text(r).is_empty();
        ui.set_shown(r, any);
    });
    ui.add(names, result);
    let save = widgets::button(ui, "Save", &["primary-button", "button-sm"]);
    ui.set_min_width(save, USE_PREF_SIZE);
    let (it_name, it_id) = (str_or(it, "name", &id), id.clone());
    ui.on_action(save, move |ui, _| {
        let mut change = Map::new();
        change.insert("id".into(), json!(it_id));
        change.insert("status".into(), json!(ui.combo_value(status_box).map(|v| v.to_string()).unwrap_or_default()));
        let Ok(p) = ui.get_text(price).trim().parse::<i32>() else { return ui.set_text(result, "Price: a whole number") };
        change.insert("price".into(), json!(p));
        let picked = ui.combo_value(collection).map(|v| v.to_string()).unwrap_or_default();
        change.insert("collection".into(), json!(if picked == "None" { String::new() } else { picked }));
        let day = ui.date_value(until);
        let clear_window = day.is_none();
        if let Some(day) = day {
            change.insert("availableUntil".into(), json!(day_after(day)));
        }
        let change = Value::Object(change);
        let name = it_name.clone();
        call(
            ui,
            move |s| s.admin_update_cosmetic(change, clear_window),
            move |ui, saved| {
                if !ui.exists(result) {
                    return;
                }
                ui.set_text(result, "");
                remember(&saved);
                let new_pill = pill(ui, &str_or(&saved, "status", "testing"));
                let old = ui.children(title_row);
                ui.set_children(title_row, &[old[0], new_pill]);
                if let Some(stale) = old.get(1).copied() {
                    ui.dispose(stale);
                }
                toasts::show(ui, save, "check", "#3DDC97", &format!("Saved {name}"));
            },
            move |ui, e| ui.set_text(result, &e),
        );
    });
    let until_box = ui.hbox(2.0, &[until, clear]);
    ui.set_alignment(until_box, Pos::CenterLeft);
    let row = ui.hbox(10.0, &[art, names]);
    for (node, width) in [status_box, price, until_box, collection, save].into_iter().zip(COLUMNS) {
        let boxed = cell(ui, node, width);
        ui.add(row, boxed);
    }
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "card");
    ui.set_padding(row, (8.0, 12.0, 8.0, 12.0));
    row
}

// ---- Bundles ----

fn bundles_tab(ui: &mut Ui, data: &Value, rebuild: &Rebuild) -> NodeId {
    let all = bundles(data);
    let create = widgets::button(ui, "New bundle", &["primary-button"]);
    let glyph = icons::icon(ui, "plus", 14.0, Rgba::WHITE);
    ui.set_graphic(create, Some(glyph));
    let r = rebuild.clone();
    ui.on_action(create, move |ui, _| {
        with(|s| s.editing = Some(new_bundle()));
        r(ui);
    });
    let intro = hint(
        ui,
        if all.is_empty() {
            "No bundles of your own yet, so the store offers every collection as a bundle at 20% off. Your first bundle replaces that."
        } else {
            "Only items that are released and in their window are sold. A player who owns part of a bundle pays the bundle's rate for the rest."
        },
    );
    let spacer = ui.region();
    ui.set_hgrow(spacer, Priority::Always);
    let top = ui.hbox(12.0, &[intro, spacer, create]);
    ui.set_alignment(top, Pos::CenterLeft);
    ui.set_hgrow(intro, Priority::Sometimes);
    let content = ui.vbox(14.0, &[top]);
    let editing = with(|s| s.editing.clone());
    if let Some(editing) = &editing {
        let editor = bundle_editor(ui, data, editing, rebuild);
        ui.add(content, editor);
    }
    let grid = ui.flow(12.0, 12.0, &[]);
    for b in &all {
        if editing.as_ref().is_some_and(|e| str_or(e, "id", "") == str_or(b, "id", "\u{0}")) {
            continue;
        }
        let card = bundle_card(ui, data, b, rebuild);
        ui.add(grid, card);
    }
    if !ui.children(grid).is_empty() {
        ui.add(content, grid);
    }
    content
}

fn last_day_text(until: i64) -> String {
    utc(until - 1).format("%Y-%m-%d").to_string()
}

fn bundle_card(ui: &mut Ui, data: &Value, bundle: &Value, rebuild: &Rebuild) -> NodeId {
    let thumbs = ui.hbox(-18.0, &[]);
    let mut separate = 0i64;
    let mut shown = 0;
    for e in array(bundle, "items") {
        if let Some(it) = e.as_str().and_then(|id| item(data, id)) {
            separate += int_of(&it, "price");
            if shown < 4 {
                let t = previews::thumb(ui, &it, 64.0, 52.0);
                ui.add(thumbs, t);
                shown += 1;
            }
        }
    }
    let price = int_of(bundle, "price");
    let active = flag(bundle, "active");
    let until = bundle.get("availableUntil").filter(|v| !v.is_null()).map(|_| int_of(bundle, "availableUntil"));
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64);
    let expired = until.is_some_and(|u| u <= now);
    let name = widgets::label(ui, &str_or(bundle, "name", &str_or(bundle, "id", "")), &["t-heading"]);
    let state = widgets::label(ui, if expired { "Ended" } else if active { "Live" } else { "Off" }, &["badge", if expired || !active { "badge-grey" } else { "badge-green" }]);
    let title_row = ui.hbox(8.0, &[name, state]);
    ui.set_alignment(title_row, Pos::CenterLeft);
    let count = array(bundle, "items").len();
    let meta = hint(ui, &format!("{count} items{}", until.map_or(String::new(), |u| format!("  \u{b7}  until {}", last_day_text(u)))));
    let price_node = tiles::price(ui, price, (separate > price).then_some(separate), 15.0);
    let price_row = ui.hbox(8.0, &[price_node]);
    ui.set_alignment(price_row, Pos::CenterLeft);
    if separate > price {
        let off = (100.0 * (separate - price) as f64 / separate as f64 + 0.5).floor() as i64;
        let save = widgets::label(ui, &format!("save {off}%"), &["badge", "badge-green"]);
        ui.add(price_row, save);
    }
    let edit = widgets::button(ui, "Edit", &["ghost-button", "button-sm"]);
    let glyph = icons::icon(ui, "edit", 13.0, Rgba::WHITE);
    ui.set_graphic(edit, Some(glyph));
    let (r, b) = (rebuild.clone(), bundle.clone());
    ui.on_action(edit, move |ui, _| {
        with(|s| s.editing = Some(b.clone()));
        r(ui);
    });
    let toggle = widgets::button(ui, if active { "Turn off" } else { "Turn on" }, &["ghost-button", "button-sm"]);
    let (r, b) = (rebuild.clone(), bundle.clone());
    ui.on_action(toggle, move |ui, _| {
        let mut change = b.clone();
        change["active"] = json!(!active);
        let r = r.clone();
        call(ui, move |s| s.admin_bundle(change), move |ui, _| r(ui), move |ui, m| toasts::show(ui, toggle, "check", "#3DDC97", &m));
    });
    let actions = ui.hbox(8.0, &[edit, toggle]);
    let card = ui.vbox(10.0, &[thumbs, title_row, meta, price_row, actions]);
    ui.add_class(card, "card");
    ui.set_padding(card, 16.0);
    ui.set_pref_width(card, 300.0);
    card
}

fn bundle_editor(ui: &mut Ui, data: &Value, bundle: &Value, rebuild: &Rebuild) -> NodeId {
    let is_new = bundle.get("id").is_none();
    let title = widgets::label(ui, &if is_new { "New bundle".to_string() } else { format!("Edit {}", str_or(bundle, "name", "")) }, &["t-heading"]);
    let id = ui.text_field(&str_or(bundle, "id", ""));
    ui.set_prompt_text(id, "e.g. starter_pack");
    ui.set_editable(id, is_new);
    ui.set_pref_width(id, 170.0);
    let name = ui.text_field(&str_or(bundle, "name", ""));
    ui.set_prompt_text(name, "e.g. Starter Pack");
    ui.set_hgrow(name, Priority::Always);
    let price = ui.text_field(&if bundle.get("price").is_some() { int_of(bundle, "price").to_string() } else { String::new() });
    ui.set_prompt_text(price, "Coins");
    ui.set_pref_width(price, 110.0);
    let description = ui.text_area(&str_or(bundle, "description", ""));
    ui.set_prompt_text(description, "One line for the store card");
    ui.set_pref_row_count(description, 2);
    ui.set_wrap_text(description, true);
    let active = ui.check_box("Live in the store");
    ui.set_selected(active, bundle.get("active").is_none() || flag(bundle, "active"));
    let until = ui.date_picker();
    ui.set_date_prompt(until, "No end");
    ui.set_pref_width(until, 150.0);
    if bundle.get("availableUntil").is_some_and(|v| !v.is_null()) {
        ui.set_date_value(until, Some(last_day(int_of(bundle, "availableUntil"))));
    }

    let chosen: Rc<RefCell<Vec<String>>> = Rc::new(RefCell::new(array(bundle, "items").iter().filter_map(|e| e.as_str().map(str::to_string)).collect()));
    let summary = widgets::label(ui, "", &["t-muted"]);
    let suggest = widgets::button(ui, "Use 20% off", &["ghost-button", "button-sm"]);
    let separate_now = Rc::new(Cell::new(0i64));
    let data_rc = Rc::new(data.clone());
    let update: Rc<dyn Fn(&mut Ui)> = {
        let (chosen, separate_now, data) = (chosen.clone(), separate_now.clone(), data_rc.clone());
        Rc::new(move |ui: &mut Ui| {
            let c = chosen.borrow();
            let separate: i64 = c.iter().filter_map(|i| item(&data, i)).map(|i| int_of(&i, "price")).sum();
            let mut text = format!("{}{}  \u{b7}  {} separately", c.len(), if c.len() == 1 { " item" } else { " items" }, tiles::format(separate));
            if let Ok(p) = ui.get_text(price).trim().parse::<i64>() {
                if separate > 0 {
                    let off = (100.0 * (separate - p) as f64 / separate as f64 + 0.5).floor() as i64;
                    text.push_str("  \u{b7}  ");
                    text.push_str(&if off > 0 { format!("save {off}%") } else if off < 0 { "costs more than separately".to_string() } else { "no saving".to_string() });
                }
            }
            ui.set_text(summary, &text);
            separate_now.set(separate);
        })
    };
    {
        let separate_now = separate_now.clone();
        ui.on_action(suggest, move |ui, _| {
            let separate = separate_now.get();
            if separate > 0 {
                let rounded = ((separate as f64 * 0.8 / 10.0) + 0.5).floor() as i64 * 10;
                ui.set_text(price, &rounded.max(10).to_string());
            }
        });
    }
    {
        let u = update.clone();
        ui.listen(price, Prop::Text, move |ui, _| u(ui));
    }

    let picker = ui.flow(10.0, 10.0, &[]);
    let mut all = items(data);
    all.sort_by(|a, b| (status(a) != "released").cmp(&(status(b) != "released")).then_with(|| str_or(a, "name", "").cmp(&str_or(b, "name", ""))));
    for it in &all {
        let item_id = str_or(it, "id", "");
        let item_name = widgets::label(ui, &str_or(it, "name", &item_id), &["t-strong"]);
        ui.set_max_width(item_name, 120.0);
        let meta_text = format!("{}{}", tiles::format(int_of(it, "price")), if status(it) == "released" { String::new() } else { format!("  \u{b7}  {}", status(it)) });
        let item_meta = widgets::label(ui, &meta_text, &["t-muted"]);
        let tick = icons::icon_width(ui, "check", 12.0, Rgba::WHITE, 2.4);
        let check = ui.stack(&[tick]);
        widgets::fixed(ui, check, 20.0, 20.0);
        ui.set_style(check, "-fx-background-color: -velo-accent; -fx-background-radius: 10;");
        let thumb_art = previews::thumb(ui, it, 120.0, 74.0);
        let thumb = ui.stack(&[thumb_art, check]);
        ui.set_child_alignment(check, Pos::TopRight);
        ui.set_margin(check, 6.0);
        let tile = ui.vbox(6.0, &[thumb, item_name, item_meta]);
        ui.add_classes(tile, &["card-2", "card-hover"]);
        ui.set_padding(tile, 8.0);
        ui.set_pref_width(tile, 136.0);
        let paint: Rc<dyn Fn(&mut Ui)> = {
            let (chosen, item_id) = (chosen.clone(), item_id.clone());
            Rc::new(move |ui: &mut Ui| {
                let on = chosen.borrow().contains(&item_id);
                ui.set_visible(check, on);
                ui.remove_class(tile, "card-selected");
                if on {
                    ui.add_class(tile, "card-selected");
                }
            })
        };
        {
            let (chosen, paint, update, item_id) = (chosen.clone(), paint.clone(), update.clone(), item_id.clone());
            ui.on_mouse_clicked(tile, move |ui, _| {
                {
                    let mut c = chosen.borrow_mut();
                    if let Some(at) = c.iter().position(|x| *x == item_id) {
                        c.remove(at);
                    } else {
                        c.push(item_id.clone());
                    }
                }
                paint(ui);
                update(ui);
            });
        }
        paint(ui);
        ui.add(picker, tile);
    }
    update(ui);

    let result = hint(ui, "");
    let save = widgets::button(ui, if is_new { "Create bundle" } else { "Save bundle" }, &["primary-button"]);
    {
        let (chosen, r) = (chosen.clone(), rebuild.clone());
        ui.on_action(save, move |ui, _| {
            let mut body = Map::new();
            body.insert("id".into(), json!(ui.get_text(id).trim().to_lowercase()));
            body.insert("name".into(), json!(ui.get_text(name).trim()));
            body.insert("description".into(), json!(ui.get_text(description).trim()));
            let Ok(p) = ui.get_text(price).trim().parse::<i32>() else { return ui.set_text(result, "Price: a whole number") };
            body.insert("price".into(), json!(p));
            body.insert("items".into(), json!(chosen.borrow().clone()));
            body.insert("active".into(), json!(ui.is_selected(active)));
            if let Some(day) = ui.date_value(until) {
                body.insert("availableUntil".into(), json!(day_after(day)));
            }
            let (body, r) = (Value::Object(body), r.clone());
            call(
                ui,
                move |s| s.admin_bundle(body),
                move |ui, _| {
                    with(|s| s.editing = None);
                    r(ui);
                },
                move |ui, e| ui.set_text(result, &e),
            );
        });
    }
    let cancel = widgets::button(ui, "Cancel", &["ghost-button"]);
    {
        let r = rebuild.clone();
        ui.on_action(cancel, move |ui, _| {
            with(|s| s.editing = None);
            r(ui);
        });
    }
    let actions = ui.hbox(8.0, &[save, cancel]);
    ui.set_alignment(actions, Pos::CenterLeft);
    if !is_new {
        let delete = widgets::button(ui, "Delete", &["danger-button"]);
        let (bundle_id, r) = (str_or(bundle, "id", ""), rebuild.clone());
        ui.on_action(delete, move |ui, _| {
            let (bundle_id, r) = (bundle_id.clone(), r.clone());
            call(
                ui,
                move |s| s.admin_delete_bundle(&bundle_id),
                move |ui, _| {
                    with(|s| s.editing = None);
                    r(ui);
                },
                move |ui, e| ui.set_text(result, &e),
            );
        });
        let gap = ui.region();
        ui.set_hgrow(gap, Priority::Always);
        ui.add_all(actions, &[gap, delete]);
    }
    ui.insert(actions, 2, result);

    let (a, b, c) = (labeled(ui, "ID", id), labeled(ui, "NAME", name), labeled(ui, "PRICE", price));
    let fields = ui.hbox(10.0, &[a, b, c]);
    ui.set_hgrow(b, Priority::Always);
    let last = labeled(ui, "LAST DAY", until);
    let blank = field_label(ui, " ");
    let live = ui.vbox(5.0, &[blank, active]);
    let options = ui.hbox(16.0, &[last, live]);
    ui.set_alignment(options, Pos::BottomLeft);
    let summary_row = ui.hbox(10.0, &[summary, suggest]);
    ui.set_alignment(summary_row, Pos::CenterLeft);
    let desc = labeled(ui, "DESCRIPTION", description);
    let items_label = field_label(ui, "ITEMS");
    let card = ui.vbox(14.0, &[title, fields, desc, options, items_label, picker, summary_row, actions]);
    ui.add_class(card, "card");
    ui.set_style(card, "-fx-border-color: -velo-accent-line;");
    ui.set_padding(card, 18.0);
    card
}

// ---- Collections ----

fn collections(ui: &mut Ui, data: &Value, rebuild: &Rebuild) -> NodeId {
    let list = ui.vbox(10.0, &[]);
    let all_items = items(data);
    for c in array(data, "collections") {
        let count = all_items.iter().filter(|i| str_or(i, "collection", "") == str_or(&c, "id", "")).count();
        let card = collection_card(ui, &c, count, rebuild);
        ui.add(list, card);
    }
    let blank = collection_card(ui, &json!({}), 0, rebuild);
    ui.add(list, blank);
    list
}

fn collection_card(ui: &mut Ui, c: &Value, item_count: usize, rebuild: &Rebuild) -> NodeId {
    let is_new = c.get("id").is_none();
    let id = ui.text_field(&str_or(c, "id", ""));
    ui.set_prompt_text(id, "e.g. winter");
    ui.set_editable(id, is_new);
    ui.set_pref_width(id, 140.0);
    let name = ui.text_field(&str_or(c, "name", ""));
    ui.set_prompt_text(name, "e.g. Winterfrost");
    let tag = ui.text_field(&str_or(c, "tag", ""));
    ui.set_prompt_text(tag, "e.g. CHRISTMAS COLLECTION");
    ui.set_pref_width(tag, 220.0);
    let description = ui.text_area(&str_or(c, "description", ""));
    ui.set_prompt_text(description, "Shown on the store banner");
    ui.set_pref_row_count(description, 2);
    ui.set_wrap_text(description, true);
    let result = hint(ui, "");
    let save = widgets::button(ui, if is_new { "Create collection" } else { "Save" }, &["primary-button", "button-sm"]);
    let r = rebuild.clone();
    ui.on_action(save, move |ui, _| {
        let body = json!({
            "id": ui.get_text(id).trim().to_lowercase(),
            "name": ui.get_text(name).trim(),
            "tag": ui.get_text(tag).trim(),
            "description": ui.get_text(description).trim(),
        });
        let saved_name = ui.get_text(name).trim().to_string();
        let r = r.clone();
        call(
            ui,
            move |s| s.admin_collection(body),
            move |ui, _| {
                if is_new {
                    r(ui);
                } else {
                    toasts::show(ui, save, "check", "#3DDC97", &format!("Saved {saved_name}"));
                }
            },
            move |ui, e| ui.set_text(result, &e),
        );
    });
    let heading = widgets::label(ui, &if is_new { "New collection".to_string() } else { str_or(c, "name", "") }, &["t-heading"]);
    let title_row = ui.hbox(10.0, &[heading]);
    ui.set_alignment(title_row, Pos::CenterLeft);
    if !is_new {
        let count = widgets::label(ui, &format!("{item_count}{}", if item_count == 1 { " item" } else { " items" }), &["badge", "badge-grey"]);
        ui.add(title_row, count);
    }
    let (a, b, t) = (labeled(ui, "ID", id), labeled(ui, "NAME", name), labeled(ui, "TAG", tag));
    let fields = ui.hbox(10.0, &[a, b, t]);
    ui.set_hgrow(b, Priority::Always);
    let actions = ui.hbox(8.0, &[save, result]);
    ui.set_alignment(actions, Pos::CenterLeft);
    let desc = labeled(ui, "DESCRIPTION", description);
    let card = ui.vbox(12.0, &[title_row, fields, desc, actions]);
    ui.add_class(card, "card");
    if is_new {
        ui.set_style(card, "-fx-border-style: segments(6, 5); -fx-border-color: -velo-hairline-2;");
    }
    ui.set_padding(card, (16.0, 18.0, 16.0, 18.0));
    card
}
