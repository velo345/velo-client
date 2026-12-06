//! `ui/SaleUi` and `LauncherApp.checkSale`: real-money sales. Everything reads the catalog's `sale` block from the
//! server, so a sale starts and ends without a launcher update. Before it starts it's a teaser (countdown), while it
//! runs the catalog's prices are already the sale prices (`fullPrice` = before).

use super::tiles;
use crate::app::App;
use crate::widgets;
use serde_json::Value;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::prelude::*;
use velo_ui::render_gate;
use velo_ui::ui_motion;

const MONO: &str = "-fx-font-family: 'Geist Mono';";
const DISPLAY: &str = "-fx-font-family: 'Archivo SemiExpanded ExtraBold', 'Archivo SemiExpanded', 'Geist';";

fn now_ms() -> i64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64)
}

fn i(v: &Value, key: &str) -> i64 {
    v.get(key).and_then(Value::as_i64).unwrap_or(0)
}

fn f(v: &Value, key: &str) -> f64 {
    v.get(key).and_then(Value::as_f64).unwrap_or(0.0)
}

fn s<'a>(v: &'a Value, key: &str) -> &'a str {
    v.get(key).and_then(Value::as_str).unwrap_or("")
}

fn b(v: &Value, key: &str, otherwise: bool) -> bool {
    v.get(key).and_then(Value::as_bool).unwrap_or(otherwise)
}

/// The catalog's sale (teaser or running), or None.
pub fn sale(catalog: &Value) -> Option<Value> {
    let sale = catalog.get("sale").filter(|s| s.is_object())?;
    (now_ms() < i(sale, "until")).then(|| sale.clone())
}

fn active(sale: &Value) -> bool {
    b(sale, "active", false) || now_ms() >= i(sale, "from")
}

/// The sale while it takes money off the coin packs right now, or None.
pub fn live_coins(catalog: &Value) -> Option<Value> {
    sale(catalog).filter(|s| b(s, "active", false) && b(s, "coins", false))
}

/// A price crossed out (what it cost before the sale).
pub fn struck(ui: &mut Ui, text: &str, size: f64) -> NodeId {
    let was = ui.text(text);
    // inline style: the root's CSS font beats setFont
    ui.set_style(was, &format!("-fx-font-size: {size}px; -fx-fill: #8E8E98; -fx-strikethrough: true;"));
    was
}

fn what(sale: &Value) -> &'static str {
    let coins = b(sale, "coins", true);
    let plus = b(sale, "plus", true);
    if coins && plus {
        "Velo Coins & Velo+"
    } else if coins {
        "every coin pack"
    } else {
        "Velo+"
    }
}

fn clock_text(millis: i64) -> String {
    let s = (millis / 1000).max(0);
    let d = s / 86400;
    let days = if d > 0 { format!("{d}d ") } else { String::new() };
    format!("{days}{:02}:{:02}:{:02}", s / 3600 % 24, s / 60 % 60, s % 60)
}

fn countdown_text(sale: &Value) -> String {
    let now = now_ms();
    if active(sale) {
        format!("ENDS IN {}", clock_text(i(sale, "until") - now))
    } else {
        format!("IN {}", clock_text(i(sale, "from") - now))
    }
}

fn starts_label(from: i64) -> String {
    use chrono::{Local, TimeZone};
    let Some(at) = Local.timestamp_millis_opt(from).single() else { return "today".into() };
    let days = (at.date_naive() - Local::now().date_naive()).num_days();
    match days {
        ..=0 => "today".into(),
        1 => "tomorrow".into(),
        _ => at.format("%A").to_string(),
    }
}

/// A slim glass bar: the sale's name in display type with a slow light sweep over it, the deal, a tiled countdown and
/// the button. `height`: 52 on a page, 40 in the top bar.
pub fn banner(ui: &mut Ui, sale: &Value, open: Rc<dyn Fn(&mut Ui)>, height: f64) -> NodeId {
    let live = active(sale);
    let slim = height < 48.0;
    let percent = i(sale, "percent");
    let name = ui.label(&s(sale, "name").to_uppercase());
    ui.set_style(name, &format!("{DISPLAY}-fx-font-size: 15px; -fx-text-fill: white;"));
    ui.set_min_width(name, USE_PREF_SIZE);
    let off = ui.label(&format!("{percent}% OFF"));
    ui.set_style(off, &format!("{DISPLAY}-fx-font-size: 12px; -fx-text-fill: -velo-on-accent; -fx-background-color: -velo-accent;-fx-background-radius: 999; -fx-padding: 4 10 4 10;"));
    ui.set_min_width(off, USE_PREF_SIZE);
    let words = if live { format!("on {}", what(sale)) } else { format!("starts {} on {}", starts_label(i(sale, "from")), what(sale)) };
    let text = ui.label(&words);
    ui.set_style(text, "-fx-text-fill: rgba(255,255,255,0.72); -fx-font-size: 13px;");
    ui.set_min_width(text, 0.0);
    ui.set_hgrow(text, Priority::Always);
    ui.set_max_width(text, MAX);

    let clock = ui.hbox(4.0, &[]);
    ui.set_alignment(clock, Pos::Center);
    ui.set_min_width(clock, USE_PREF_SIZE);
    let mut parts = Vec::new();
    let mut tiles_ = Vec::new();
    for unit in ["D", "H", "M", "S"] {
        let value = ui.label("00");
        ui.set_style(value, &format!("{MONO}-fx-font-size: 13px; -fx-text-fill: white;"));
        let unit = ui.label(unit);
        ui.set_style(unit, &format!("{MONO}-fx-font-size: 9px; -fx-text-fill: rgba(255,255,255,0.5);"));
        let tile = ui.hbox(2.0, &[value, unit]);
        ui.set_alignment(tile, Pos::BaselineCenter);
        ui.set_style(tile, "-fx-background-color: rgba(255,255,255,0.08); -fx-background-radius: 999; -fx-padding: 6 9 2 9;");
        parts.push(value);
        tiles_.push(tile);
        ui.add(clock, tile);
    }
    let target = if live { i(sale, "until") } else { i(sale, "from") };
    let day_tile = tiles_[0];
    let update: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| {
        let s = ((target - now_ms()).max(0)) / 1000;
        let v = [s / 86400, s / 3600 % 24, s / 60 % 60, s % 60];
        for (label, value) in parts.iter().zip(v) {
            ui.set_text(*label, &format!("{value:02}"));
        }
        // no days left: hide the day tile
        ui.set_shown(day_tile, v[0] > 0);
    });
    update(ui);
    let ends_in = ui.label(if live { "ENDS IN" } else { "STARTS IN" });
    ui.set_style(ends_in, &format!("{MONO}-fx-font-size: 10px; -fx-text-fill: rgba(255,255,255,0.5);"));
    ui.set_min_width(ends_in, USE_PREF_SIZE);

    let go = widgets::button(ui, if live { "Get the deal" } else { "See the deals" }, &["primary-button"]);
    ui.set_min_width(go, USE_PREF_SIZE);
    let again = open.clone();
    ui.on_action(go, move |ui, _| again(ui));
    let row = ui.hbox(12.0, &[name, off, text, ends_in, clock, go]);
    ui.set_alignment(row, Pos::CenterLeft);
    // the button is a pill inside the pill, with the same gap above, below and at the end
    let button_height = if slim { 30.0 } else { 36.0 };
    let gap = (height - button_height) / 2.0 - 1.0;
    ui.set_min_height(go, button_height);
    ui.set_pref_height(go, button_height);
    ui.set_max_height(go, button_height);
    let small = if slim { " -fx-font-size: 12px;" } else { "" };
    ui.set_style(go, &format!("-fx-background-radius: 999; -fx-border-radius: 999; -fx-background-insets: 0; -fx-padding: 0 15 0 15;{small}"));
    ui.set_padding(row, (gap, gap, gap, if slim { 14.0 } else { 18.0 }));
    ui.set_min_height(row, height);
    ui.set_max_height(row, height);
    if slim {
        ui.set_style(name, &format!("{DISPLAY}-fx-font-size: 13px; -fx-text-fill: white;"));
        ui.set_spacing(row, 10.0);
    }
    ui.set_min_width(row, 0.0);
    ui.set_style(
        row,
        "-fx-background-color: linear-gradient(to right, rgba(0,0,0,0.55), rgba(0,0,0,0.25) 60%, transparent), radial-gradient(center 100% 50%, radius 70%, -velo-accent-soft, transparent), -velo-glass-tint;-fx-background-radius: 999; -fx-border-color: -velo-accent-line; -fx-border-radius: 999; -fx-border-width: 1;",
    );
    ui.add_class(row, "sale-strip");

    // a soft light sweep across the strip every few seconds
    let sweep = ui.region();
    ui.set_mouse_transparent(sweep, true);
    ui.set_managed(sweep, false);
    ui.set_style(sweep, "-fx-background-color: linear-gradient(to right, transparent, rgba(255,255,255,0.10), transparent);");
    let strip = ui.stack(&[row, sweep]);
    ui.set_min_width(strip, 0.0);
    ui.set_max_height(strip, height);
    widgets::follow_clip(ui, strip, height);
    ui.resize(sweep, 140.0, height);
    ui.set_translate_x(sweep, -200.0);
    let tick = update.clone();
    let loop_ = ui.timeline(vec![KeyFrame::new(1000.0, vec![]).with_action(move |ui| tick(ui))]);
    ui.set_cycle_count(loop_, INDEFINITE);
    let moving: Rc<Cell<Option<AnimationId>>> = Rc::default();
    let m = moving.clone();
    let sweep_loop = ui.timeline(vec![KeyFrame::new(6000.0, vec![]).with_action(move |ui| {
        if let Some(old) = m.take() {
            ui.dispose_animation(old);
        }
        let to = ui.width(strip) + 60.0;
        let t = ui.translate(1600.0, sweep, (Some(-200.0), None), (Some(to), None));
        m.set(Some(t));
        ui.play(t);
    })]);
    ui.set_cycle_count(sweep_loop, INDEFINITE);
    render_gate::gate(ui, sweep_loop);
    ui.listen(strip, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_none() {
            ui.stop_animation(loop_);
            ui.stop_animation(sweep_loop);
            if let Some(t) = moving.get() {
                ui.stop_animation(t);
            }
        } else {
            ui.play(loop_);
            ui.play(sweep_loop);
        }
    });
    ui.set_cursor(strip, Cursor::Hand);
    // a click on the bar itself or one of its words opens the deals (the button has its own action)
    ui.on_mouse_clicked(row, move |ui, e| {
        if e.target == row || ui.type_name(e.target) == "Label" {
            open(ui);
        }
    });
    strip
}

// ---- the pop-up, once per sale once it's running ----

fn seen_file() -> std::path::PathBuf {
    crate::app::app().env.config().join("sales-seen.txt")
}

fn seen(id: &str) -> bool {
    let file = seen_file();
    if !file.exists() {
        return false;
    }
    std::fs::read_to_string(file).map_or(true, |t| t.lines().any(|l| l == id))
}

fn mark_seen(id: &str) {
    use std::io::Write;
    // shown again next start if this fails - harmless
    if let Ok(mut file) = std::fs::OpenOptions::new().create(true).append(true).open(seen_file()) {
        let _ = writeln!(file, "{id}");
    }
}

/// Shows the sale pop-up when the sale runs and this launcher hasn't shown it yet; true if it did.
pub fn maybe_popup(app: &Rc<App>, ui: &mut Ui, catalog: &Value) -> bool {
    if crate::app::FIRST_SESSION.load(std::sync::atomic::Ordering::Relaxed) {
        return false;
    }
    let layers = app.shell().layers;
    let Some(sale) = sale(catalog).filter(|s| b(s, "active", false)) else { return false };
    // Java asks for "more than 1" layer, but the window always has two (backdrop + the launcher), so its pop-up never
    // opened. Here: nothing on top of those two (splash, dialog, update pop-up, onboarding, the arcade all block).
    if app.covered(ui) {
        return false;
    }
    let id = s(&sale, "id").to_string();
    let tour = app.net.core.props.launcher_tour;
    if seen(&id) || tour && !app.net.core.props.tour_sale {
        return false;
    }
    if !tour {
        mark_seen(&id);
    }
    popup(ui, layers, catalog, &sale);
    true
}

pub fn popup(ui: &mut Ui, layers: NodeId, catalog: &Value, sale: &Value) {
    let scrim = ui.region();
    ui.set_style(scrim, "-fx-background-color: rgba(0,0,0,0.78);");
    let percent = i(sale, "percent");

    let kicker = ui.label(&format!("{}  \u{b7}  LIVE NOW", s(sale, "name").to_uppercase()));
    ui.set_style(kicker, &format!("{MONO}-fx-font-size: 12px; -fx-text-fill: -velo-accent-text; -fx-padding: 6 9 6 9; -fx-border-color: -velo-accent; -fx-border-radius: 6;"));
    let num = ui.label(&format!("{percent}%"));
    ui.set_style(num, &format!("{DISPLAY}-fx-font-size: 104px; -fx-text-fill: linear-gradient(to bottom, #FFFFFF 35%, derive(-velo-accent-text, 30%) 80%, -velo-accent 100%);"));
    let off = ui.label("OFF");
    ui.set_style(off, &format!("{DISPLAY}-fx-font-size: 44px; -fx-text-fill: -velo-accent;"));
    ui.set_min_width(num, USE_PREF_SIZE);
    ui.set_min_width(off, USE_PREF_SIZE);
    let big = ui.hbox(12.0, &[num, off]);
    ui.set_alignment(big, Pos::BottomLeft);
    let sub = ui.label(&format!("Half price on {} - the biggest deal Velo runs this year. Ends with Cyber Monday.", what(sale)));
    ui.set_wrap_text(sub, true);
    ui.set_style(sub, "-fx-text-fill: #C9C9D1; -fx-font-size: 15px;");
    let countdown = ui.label(&countdown_text(sale));
    ui.set_style(countdown, &format!("{MONO}-fx-font-size: 13px; -fx-text-fill: white;"));
    let left = ui.vbox(10.0, &[kicker, big, sub, countdown]);
    ui.set_pref_width(left, 420.0);
    ui.set_min_width(left, 380.0);

    let deals = ui.vbox(10.0, &[]);
    let currency = catalog.get("currency").and_then(Value::as_str).unwrap_or("EUR");
    let symbol = match currency {
        "EUR" => "\u{20ac}",
        "USD" => "$",
        other => other,
    }
    .to_string();
    let packs = catalog.get("coinPacks").and_then(Value::as_array).cloned().unwrap_or_default();
    let mut biggest: Option<&Value> = None;
    for p in &packs {
        if biggest.is_none_or(|big| f(p, "price") > f(big, "price")) {
            biggest = Some(p);
        }
    }
    let root = ui.stack(&[]);
    let tick: Rc<Cell<Option<AnimationId>>> = Rc::default();
    let closing = Rc::new(RefCell::new(false));
    let t2 = tick.clone();
    let close: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| {
        if std::mem::replace(&mut *closing.borrow_mut(), true) {
            return;
        }
        if let Some(t) = t2.get() {
            ui.stop_animation(t);
        }
        let out = ui.fade(200.0, root, None, Some(0.0));
        ui.set_on_finished(out, move |ui| {
            ui.remove(layers, root);
            ui.dispose(root);
        });
        ui.play(out);
    });
    let to_coins: Rc<dyn Fn(&mut Ui)> = {
        let close = close.clone();
        Rc::new(move |ui| {
            close(ui);
            crate::app::app().navigate(ui, "coins");
        })
    };
    let to_plus: Rc<dyn Fn(&mut Ui)> = {
        let close = close.clone();
        Rc::new(move |ui| {
            close(ui);
            crate::app::app().navigate(ui, "plus");
        })
    };
    if let Some(pack) = biggest.filter(|p| p.get("fullPrice").is_some_and(|x| !x.is_null())) {
        let coins = i(pack, "coins") + i(pack, "bonus");
        let title = format!("{} Velo Coins", tiles::format(coins));
        let row = deal(ui, "sparkles", &title, f(pack, "fullPrice"), f(pack, "price"), &symbol, to_coins.clone());
        ui.add(deals, row);
    }
    if let Some(plus) = catalog.get("plus").filter(|p| p.is_object() && p.get("fullPrice").is_some_and(|x| !x.is_null())) {
        let row = deal(ui, "crown", "Velo+ \u{b7} your first month", f(plus, "fullPrice"), f(plus, "price"), &symbol, to_plus);
        ui.add(deals, row);
    }
    let later = widgets::button(ui, "Maybe later", &["ghost-button"]);
    let shop = widgets::button(ui, "Get the deal", &["primary-button", "button-lg"]);
    let buttons = ui.hbox(10.0, &[later, shop]);
    ui.set_alignment(buttons, Pos::CenterRight);
    ui.add(deals, buttons);
    ui.set_alignment(deals, Pos::Center);
    ui.set_pref_width(deals, 330.0);

    let body = ui.hbox(34.0, &[left, deals]);
    ui.set_alignment(body, Pos::CenterLeft);
    ui.set_padding(body, (34.0, 36.0, 32.0, 38.0));
    let card = ui.stack(&[body]);
    ui.set_max_size(card, USE_PREF_SIZE, USE_PREF_SIZE);
    ui.set_style(
        card,
        "-fx-background-color: radial-gradient(center 90% 0%, radius 80%, -velo-accent-line, transparent), -velo-glass-tint;-fx-background-radius: 22; -fx-border-color: rgba(224,38,46,0.45); -fx-border-radius: 22; -fx-border-width: 1;",
    );
    widgets::follow_clip(ui, card, 44.0);
    ui.add_all(root, &[scrim, card]);
    ui.add(layers, root);

    let sale2 = sale.clone();
    let t = ui.timeline(vec![KeyFrame::new(1000.0, vec![]).with_action(move |ui| {
        let text = countdown_text(&sale2);
        ui.set_text(countdown, &text);
    })]);
    ui.set_cycle_count(t, INDEFINITE);
    tick.set(Some(t));
    ui.play(t);
    let c = close.clone();
    ui.on_action(later, move |ui, _| c(ui));
    ui.on_mouse_clicked(scrim, move |ui, _| close(ui));
    ui.on_action(shop, move |ui, _| to_coins(ui));

    ui.set_opacity(root, 0.0);
    ui.set_translate_y(card, 24.0);
    let fade = ui.fade(240.0, root, None, Some(1.0));
    let rise = ui.translate(460.0, card, (None, None), (None, Some(0.0)));
    ui.set_interpolator(rise, ui_motion::back_out_soft());
    let both = ui.parallel(vec![fade, rise]);
    ui.play(both);
}

fn deal(ui: &mut Ui, icon: &str, name: &str, full: f64, now: f64, symbol: &str, open: Rc<dyn Fn(&mut Ui)>) -> NodeId {
    let title = ui.label(name);
    ui.set_style(title, "-fx-text-fill: white; -fx-font-family: 'Geist SemiBold'; -fx-font-size: 14px;");
    let was = struck(ui, &format!("{} {symbol}", velo_core::files::java_fixed(full, 2)), 12.0);
    let price = ui.label(&format!("{} {symbol}", velo_core::files::java_fixed(now, 2)));
    ui.set_style(price, &format!("{DISPLAY}-fx-font-size: 20px; -fx-text-fill: white;"));
    let prices = ui.hbox(8.0, &[was, price]);
    ui.set_alignment(prices, Pos::BaselineLeft);
    let text = ui.vbox(2.0, &[title, prices]);
    let glyph = icons::icon(ui, icon, 22.0, Rgba::web(if icon == "sparkles" { "#F7C04A" } else { "#FF6B6F" }));
    let row = ui.hbox(12.0, &[glyph, text]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.set_padding(row, (12.0, 14.0, 12.0, 14.0));
    ui.set_style(row, "-fx-background-color: rgba(255,255,255,0.04); -fx-background-radius: 12; -fx-border-color: rgba(255,255,255,0.1); -fx-border-radius: 12;");
    ui.set_cursor(row, Cursor::Hand);
    ui.on_mouse_clicked(row, move |ui, _| open(ui));
    row
}

/// `checkSale`: once per start loads the catalog for its sale - Home gets the strip in the top bar, and a running
/// sale its pop-up once.
pub fn check(app: &Rc<App>, ui: &mut Ui) {
    thread_local! {
        static CHECKED: Cell<bool> = const { Cell::new(false) };
    }
    if CHECKED.with(|c| c.replace(true)) {
        return;
    }
    let store = app.net.store.clone();
    widgets::background(
        ui,
        move || store.catalog().ok(),
        |ui, catalog| {
            let Some(catalog) = catalog else { return };
            let Some(found) = sale(&catalog) else { return };
            let app = crate::app::app();
            if app.active_page() == "home" {
                home_strip(&app, ui, &found, true);
            }
            try_popup(ui, catalog, 0);
        },
    );
}

/// The pop-up when the sale runs; something on top of the window (the splash while the launcher starts) makes it look
/// again in a few seconds, like the Advent calendar's auto-open does.
fn try_popup(ui: &mut Ui, catalog: Value, attempt: u32) {
    let app = crate::app::app();
    let covered = app.covered(ui);
    if covered && sale(&catalog).is_some_and(|s| b(&s, "active", false)) {
        if attempt < 40 {
            widgets::later(ui, 3000.0, move |ui| try_popup(ui, catalog.clone(), attempt + 1));
        }
        return;
    }
    maybe_popup(&app, ui, &catalog);
}

/// `insertHomeSale`: the strip in the top bar while Home is shown.
pub fn home_strip(app: &Rc<App>, ui: &mut Ui, sale: &Value, animate: bool) {
    let top = app.shell().top_bar;
    if top.has_promo() {
        return;
    }
    let strip = banner(ui, sale, Rc::new(|ui| crate::app::app().navigate(ui, "coins")), 40.0);
    ui.add_class(strip, "home-sale");
    top.set_promo(ui, Some(strip));
    if animate && !app.tour {
        ui.set_opacity(strip, 0.0);
        ui.set_translate_y(strip, -14.0);
        let fade = ui.fade(320.0, strip, None, Some(1.0));
        let slide = ui.translate(420.0, strip, (None, None), (None, Some(0.0)));
        ui.set_interpolator(slide, Interpolator::Spline(0.2, 0.9, 0.2, 1.0));
        let both = ui.parallel(vec![fade, slide]);
        ui.play(both);
    }
}

/// `showHome`: the strip from the catalog already loaded.
pub fn home_cached(app: &Rc<App>, ui: &mut Ui) {
    if let Some(found) = app.net.store.cached_catalog().as_ref().and_then(sale) {
        home_strip(app, ui, &found, false);
    }
}
