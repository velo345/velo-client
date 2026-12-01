//! `ui/CoinsView` and `LauncherApp.showCoins`: buy coin packs (Tebex checkout in the browser) and earn free coins
//! (daily reward streak, daily quests, rewarded ads). Owners also get tools to give / take coins and items. All
//! numbers come from the Velo server.

use super::{sale, tiles};
use crate::app::App;
use crate::screens::{kit, skeleton_more};
use crate::widgets;
use serde_json::Value;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use std::time::{Duration, Instant};
use velo_ui::prelude::*;

/// `LauncherApp.showCoins`.
pub fn show(app: &Rc<App>, ui: &mut Ui) {
    app.set_current_page(show);
    let page = build(app, ui);
    app.set_content(ui, page);
    app.set_active_page(ui, "store");
}

fn s<'a>(v: &'a Value, key: &str) -> &'a str {
    v.get(key).and_then(Value::as_str).unwrap_or("")
}

fn i(v: &Value, key: &str) -> i64 {
    v.get(key).and_then(Value::as_i64).unwrap_or(0)
}

fn f(v: &Value, key: &str) -> f64 {
    v.get(key).and_then(Value::as_f64).unwrap_or(0.0)
}

fn b(v: &Value, key: &str) -> bool {
    v.get(key).and_then(Value::as_bool).unwrap_or(false)
}

fn present(v: &Value, key: &str) -> bool {
    v.get(key).is_some_and(|x| !x.is_null())
}

/// `CoinsView.build(links)`.
pub fn build(_app: &Rc<App>, ui: &mut Ui) -> NodeId {
    let skeleton = skeleton_more::grid(ui, 6, 220.0, 200.0);
    let page = ui.stack(&[skeleton]);
    load(ui, page);
    page
}

fn load(ui: &mut Ui, page: NodeId) {
    let app = crate::app::app();
    let store = app.net.store.clone();
    let env = app.env.clone();
    widgets::background(
        ui,
        move || -> Result<(Value, Option<Value>), String> {
            let catalog = store.catalog().map_err(|e| e.to_string())?;
            store.wallet().map_err(|e| e.to_string())?;
            velo_core::data::store_items::restore_missing(&env);
            let rewards = if store.connected() { Some(store.rewards().map_err(|e| e.to_string())?) } else { None };
            Ok((catalog, rewards))
        },
        move |ui, result| {
            if !ui.exists(page) {
                return;
            }
            match result {
                Err(message) => {
                    let error = widgets::label(ui, &message, &["empty-state"]);
                    ui.rebuild(page, &[error]);
                }
                Ok((catalog, rewards)) => {
                    let content = content(ui, &catalog, rewards.as_ref(), page);
                    kit::keep_scroll_set(ui, page, content);
                }
            }
        },
    );
}

/// The page's own refresh (`reload[0]`).
type Reload = Rc<dyn Fn(&mut Ui)>;

fn content(ui: &mut Ui, catalog: &Value, rewards: Option<&Value>, page: NodeId) -> NodeId {
    let app = crate::app::app();
    let reload: Reload = Rc::new(move |ui| load(ui, page));
    let status = widgets::label(ui, "", &["t-strong"]);
    ui.set_wrap_text(status, true);
    ui.set_shown(status, false);
    ui.listen(status, Prop::Text, |ui, n| {
        let some = !ui.get_text(n).is_empty();
        ui.set_shown(n, some);
    });

    let (packs, code_row) = packs(ui, catalog, status, reload.clone());
    let packs_section = section(ui, "Buy coins", Some("One-time packs, no subscription"), packs);
    let hero = hero(ui);
    if let Some(row) = code_row {
        let title = widgets::label(ui, "CREATOR OR PARTNER CODE", &["aside-title"]);
        let code_box = ui.vbox(8.0, &[title, row]);
        ui.add_class(code_box, "coins-code");
        ui.add(hero, code_box);
    }
    let ways = ways_to_earn(ui);
    let left = ui.vbox(28.0, &[hero, packs_section, ways]);
    ui.set_hgrow(left, Priority::Always);
    let free = match rewards {
        None => note(ui, "Sign in to earn free coins."),
        Some(r) => free_coins(ui, r, status, reload.clone()),
    };
    let free_section = section(ui, "Free every day", None, free);
    let right = ui.vbox(12.0, &[free_section]);
    ui.set_min_width(right, 340.0);
    ui.set_max_width(right, 380.0);
    let columns = ui.hbox(28.0, &[left, right]);

    let root = ui.vbox(18.0, &[status, columns]);
    if app.net.store.is_owner() {
        let tools = owner_tools(ui, catalog, reload);
        ui.add(root, tools);
    }
    ui.set_padding(root, (4.0, 24.0, 28.0, 4.0));
    let scroll = kit::page_scroll(ui, root);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    let page = ui.vbox(0.0, &[scroll]);
    ui.add_class(page, "page");
    ui.set_vgrow(scroll, Priority::Always);
    page
}

/// Your balance, big, with where to spend it.
fn hero(ui: &mut Ui) -> NodeId {
    let app = crate::app::app();
    let overline = widgets::label(ui, "VELO COINS", &["t-overline"]);
    let balance = widgets::label(ui, &tiles::format(i64::from(app.net.store.balance()).max(0)), &["t-display"]);
    ui.set_style(balance, "-fx-text-fill: -velo-gold;");
    let coin = kit::coin(ui, 44.0);
    let amount = ui.hbox(14.0, &[coin, balance]);
    ui.set_alignment(amount, Pos::CenterLeft);
    let sub = widgets::label(ui, "Spend them on wings, cloaks, auras and bundles. Earn more for free every day.", &["t-body"]);
    ui.set_wrap_text(sub, true);
    let store = widgets::button(ui, "Browse the Store", &["primary-button"]);
    let glyph = icons::icon(ui, "store", 15.0, Rgba::WHITE);
    ui.set_graphic(store, Some(glyph));
    ui.on_action(store, |ui, _| crate::app::app().navigate(ui, "store-featured"));
    let invite = widgets::button(ui, "Invite friends", &["ghost-button"]);
    let glyph = icons::icon(ui, "gift", 15.0, Rgba::web("#F7C04A"));
    ui.set_graphic(invite, Some(glyph));
    ui.on_action(invite, |ui, _| crate::app::app().navigate(ui, "referrals"));
    let actions = ui.hbox(10.0, &[store, invite]);
    let hero = ui.vbox(10.0, &[overline, amount, sub, actions]);
    ui.set_margin(actions, (8.0, 0.0, 0.0, 0.0));
    ui.add_class(hero, "card");
    ui.set_padding(hero, (26.0, 30.0, 26.0, 30.0));
    ui.set_style(
        hero,
        "-fx-background-color: radial-gradient(center 85% 20%, radius 65%, rgba(247,192,74,0.10) 0%, transparent 100%), -velo-glass-tint; -fx-border-color: rgba(247,192,74,0.22);",
    );
    hero
}

/// Other ways to get coins: inviting friends and Velo+.
fn ways_to_earn(ui: &mut Ui) -> NodeId {
    let invite = earn_card(
        ui,
        "gift",
        "#F7C04A",
        "Invite friends",
        "Up to 500 coins for each friend who plays 2 hours. They get 300 too.",
        "Get your code",
        "referrals",
    );
    let plus = earn_card(
        ui,
        "crown",
        "#FF7A7E",
        "Velo+",
        "World Hosting, Cloud Sync, Clips Pro, Name Styles, your own Home background, a monthly coin drop and the + badge.",
        "See Velo+",
        "plus",
    );
    let row = ui.hbox(14.0, &[invite, plus]);
    ui.set_hgrow(invite, Priority::Always);
    ui.set_hgrow(plus, Priority::Always);
    section(ui, "More ways to earn", None, row)
}

fn earn_card(ui: &mut Ui, icon: &str, color: &str, title: &str, text: &str, action: &str, page: &'static str) -> NodeId {
    let glyph = icons::icon(ui, icon, 20.0, Rgba::web(color));
    let badge = ui.stack(&[glyph]);
    widgets::fixed(ui, badge, 42.0, 42.0);
    ui.set_style(badge, &format!("-fx-background-color: {color}22; -fx-background-radius: 12;"));
    let name = widgets::label(ui, title, &["t-heading"]);
    let body = widgets::label(ui, text, &["t-muted"]);
    ui.set_wrap_text(body, true);
    let go = widgets::button(ui, action, &["ghost-button", "button-sm"]);
    ui.on_action(go, move |ui, _| crate::app::app().navigate(ui, page));
    let card = ui.vbox(10.0, &[badge, name, body, go]);
    ui.add_classes(card, &["card", "card-hover"]);
    ui.set_padding(card, 18.0);
    ui.set_max_width(card, MAX);
    ui.on_mouse_clicked(card, move |ui, _| crate::app::app().navigate(ui, page));
    card
}

fn section(ui: &mut Ui, title: &str, subtitle: Option<&str>, body: NodeId) -> NodeId {
    let heading = widgets::label(ui, title, &["t-title-sm"]);
    let head = ui.hbox(12.0, &[heading]);
    ui.set_alignment(head, Pos::BaselineLeft);
    if let Some(subtitle) = subtitle {
        let sub = widgets::label(ui, subtitle, &["t-muted"]);
        ui.add(head, sub);
    }
    ui.vbox(14.0, &[head, body])
}

// ---- Coin packs ----

#[derive(Default, Clone)]
struct Code {
    code: String,
    name: String,
    percent: i64,
}

thread_local! {
    /// The partner code entered in this launcher run (kept while switching pages).
    static PARTNER: RefCell<Option<Code>> = const { RefCell::new(None) };
}

fn partner() -> Option<Code> {
    PARTNER.with(|p| p.borrow().clone())
}

fn format_price(price: f64, currency: &str) -> String {
    let symbol = match currency {
        "EUR" => "\u{20ac}".to_string(),
        "USD" => "$".to_string(),
        "GBP" => "\u{a3}".to_string(),
        other => format!("{other} "),
    };
    format!("{symbol}{}", velo_core::files::java_fixed(price, 2))
}

fn packs(ui: &mut Ui, catalog: &Value, status: NodeId, reload: Reload) -> (NodeId, Option<NodeId>) {
    let grid = tiles::grid(ui, 190.0, 14.0);
    let live = sale::live_coins(catalog);
    // a sale and a partner code don't stack (the server ignores the code while a sale runs)
    let codes = live.is_none() && present(catalog, "partnerCodePercent");
    let repricers: Rc<RefCell<Vec<(NodeId, f64, String)>>> = Rc::default();
    let packs: Vec<Value> = catalog.get("coinPacks").and_then(Value::as_array).cloned().unwrap_or_default();
    let currency = s(catalog, "currency").to_string();
    let enabled = b(catalog, "checkoutEnabled");
    let best = packs.len().saturating_sub(1).min(2);
    for (index, pack) in packs.iter().enumerate() {
        let coins = i(pack, "coins");
        let bonus = i(pack, "bonus");
        let price = f(pack, "price");
        let full_price = live.as_ref().filter(|_| present(pack, "fullPrice")).map(|_| f(pack, "fullPrice"));

        let pile = coin_pile(ui, 2 + index * 2);
        let art = ui.stack(&[pile]);
        ui.set_pref_height(art, 104.0);
        ui.set_min_height(art, 104.0);
        let glow = 0.12 + index as f64 * 0.05;
        ui.set_style(
            art,
            &format!("-fx-background-color: radial-gradient(center 50% 60%, radius 60%, rgba(247,192,74,{glow}) 0%, transparent 100%), -velo-surface-2; -fx-background-radius: 12;"),
        );
        let amount = widgets::label(ui, &tiles::format(coins + bonus), &["t-title-sm"]);
        ui.set_style(amount, "-fx-text-fill: -velo-gold;");
        let coins_word = widgets::label(ui, "coins", &["t-muted"]);
        let amount_row = ui.hbox(6.0, &[amount, coins_word]);
        ui.set_alignment(amount_row, Pos::BaselineLeft);
        let extra_text = if bonus > 0 { format!("+{} bonus", tiles::format(bonus)) } else { "Starter pack".into() };
        let extra = widgets::label(ui, &extra_text, &["badge", if bonus > 0 { "badge-green" } else { "badge-grey" }]);
        let buy_text = if enabled { format_price(price, &currency) } else { "Coming soon".into() };
        let buy = widgets::button(ui, &buy_text, &[if index == best { "buy-button" } else { "primary-button" }]);
        ui.set_max_width(buy, MAX);
        ui.set_disable(buy, !enabled);
        let pack_id = s(pack, "id").to_string();
        let again = reload.clone();
        ui.on_action(buy, move |ui, _| start_checkout(ui, &pack_id, buy, status, again.clone()));
        if enabled {
            repricers.borrow_mut().push((buy, price, currency.clone()));
            reprice_one(ui, buy, price, &currency);
        }
        let body = ui.vbox(10.0, &[art, amount_row, extra, buy]);
        if let Some(full) = full_price {
            let was = sale::struck(ui, &format_price(full, &currency), 13.0);
            let percent = live.as_ref().map_or(0, |l| i(l, "percent"));
            let off = ui.label(&format!("-{percent}%"));
            ui.set_style(
                off,
                "-fx-background-color: white; -fx-text-fill: black; -fx-font-family: 'Archivo SemiExpanded ExtraBold'; -fx-font-size: 12px; -fx-padding: 4 7 4 7; -fx-background-radius: 5;",
            );
            ui.set_child_alignment(off, Pos::TopLeft);
            ui.set_margin(off, 8.0);
            ui.add(art, off);
            let name = live.as_ref().map(|l| s(l, "name").to_uppercase()).unwrap_or_default();
            let name = ui.label(&name);
            ui.set_style(name, "-fx-text-fill: #FF6B6F; -fx-font-family: 'Geist Mono'; -fx-font-size: 11px;");
            let line = ui.hbox(8.0, &[was, name]);
            ui.set_alignment(line, Pos::CenterLeft);
            ui.insert(body, 3, line);
        }
        ui.add_class(body, "card");
        ui.set_padding(body, (12.0, 12.0, 14.0, 12.0));
        if index == best {
            ui.set_style(body, "-fx-border-color: rgba(247,192,74,0.55); -fx-border-width: 1.5;");
            let ribbon = widgets::label(ui, "BEST VALUE", &["badge", "badge-gold"]);
            ui.set_child_alignment(ribbon, Pos::TopRight);
            ui.set_margin(ribbon, 8.0);
            ui.add(art, ribbon);
        }
        ui.add(grid, body);
    }
    kit::stagger(ui, grid, 8);
    let lock = icons::icon(ui, "lock", 13.0, Rgba::web("#A9A9B3"));
    let secure_text = note(
        ui,
        if enabled { "Secure checkout by Tebex: cards, PayPal, paysafecard and more. Opens in your browser." } else { "Buying coins isn't open yet." },
    );
    let secure = ui.hbox(8.0, &[lock, secure_text]);
    ui.set_alignment(secure, Pos::CenterLeft);
    let boxed = ui.vbox(12.0, &[grid, secure]);
    if !enabled || !codes {
        PARTNER.with(|p| *p.borrow_mut() = None);
        return (boxed, None);
    }
    // the code field moves up into the coins card at the top of the page
    (boxed, Some(code_row(ui, repricers)))
}

fn reprice_one(ui: &mut Ui, buy: NodeId, price: f64, currency: &str) {
    let text = match partner().filter(|p| p.percent > 0) {
        None => format_price(price, currency),
        Some(p) => format!("{}  (-{}%)", format_price((price * (100 - p.percent) as f64).round() / 100.0, currency), p.percent),
    };
    ui.set_text(buy, &text);
}

fn applied() -> String {
    let p = partner().unwrap_or_default();
    let what = if p.percent > 0 { format!("{}% off", p.percent) } else { "supports them".into() };
    format!("{}'s code  \u{b7}  {what}", p.name)
}

const CODE_HINT: &str = "Got a code from a partner server or creator? Enter it here.";

/// "Partner code" field: a valid code takes a few percent off every coin pack (never Velo+).
fn code_row(ui: &mut Ui, repricers: Rc<RefCell<Vec<(NodeId, f64, String)>>>) -> NodeId {
    let current = partner();
    let field = ui.text_field(current.as_ref().map_or("", |c| c.code.as_str()));
    ui.set_prompt_text(field, "Creator or partner code");
    ui.set_pref_width(field, 180.0);
    ui.listen(field, Prop::Text, |ui, f| {
        let typed = ui.get_text(f);
        let clean: String = typed.to_uppercase().chars().filter(|c| c.is_ascii_uppercase() || c.is_ascii_digit() || *c == '_' || *c == '-').take(24).collect();
        if clean != typed {
            ui.set_text(f, &clean);
        }
    });
    let apply = widgets::button(ui, if current.is_none() { "Apply" } else { "Remove" }, &["ghost-button"]);
    let info = widgets::label(ui, &if current.is_none() { CODE_HINT.to_string() } else { applied() }, &["t-muted"]);
    let reprice = Rc::new(move |ui: &mut Ui| {
        for (buy, price, currency) in repricers.borrow().iter() {
            reprice_one(ui, *buy, *price, currency);
        }
    });
    let submit: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui: &mut Ui| {
        if partner().is_some() {
            PARTNER.with(|p| *p.borrow_mut() = None);
            ui.set_text(field, "");
            ui.set_disable(field, false);
            ui.set_text(apply, "Apply");
            ui.set_text(info, CODE_HINT);
            ui.set_style(info, "");
            reprice(ui);
            return;
        }
        let code = ui.get_text(field).trim().to_string();
        if code.is_empty() {
            return;
        }
        ui.set_disable(apply, true);
        let store = crate::app::app().net.store.clone();
        let reprice = reprice.clone();
        kit::run(
            ui,
            move || store.partner_code(&code).map_err(|e| e.to_string()),
            move |ui, result| {
                ui.set_disable(apply, false);
                let code = Code { code: s(&result, "code").into(), name: s(&result, "partner").into(), percent: i(&result, "percent") };
                ui.set_text(field, &code.code);
                PARTNER.with(|p| *p.borrow_mut() = Some(code));
                ui.set_disable(field, true);
                ui.set_text(apply, "Remove");
                ui.set_text(info, &applied());
                ui.set_style(info, "-fx-text-fill: #4ade80;");
                reprice(ui);
            },
            move |ui, error| {
                ui.set_disable(apply, false);
                let gone = error.contains("doesn't exist") || error.contains("404");
                ui.set_text(info, if gone { "That code doesn't exist" } else { &error });
                ui.set_style(info, "-fx-text-fill: #ff6b73;");
            },
        );
    });
    ui.set_disable(field, current.is_some());
    let again = submit.clone();
    ui.on_action(field, move |ui, _| again(ui));
    ui.on_action(apply, move |ui, _| submit(ui));
    let row = ui.hbox(8.0, &[field, apply, info]);
    ui.set_alignment(row, Pos::CenterLeft);
    row
}

fn start_checkout(ui: &mut Ui, pack_id: &str, button: NodeId, status: NodeId, reload: Reload) {
    ui.set_disable(button, true);
    ui.set_text(status, "Opening secure checkout...");
    let store = crate::app::app().net.store.clone();
    let id = pack_id.to_string();
    let code = partner().map(|p| p.code);
    kit::run(
        ui,
        move || store.checkout(&id, code.as_deref()).map_err(|e| e.to_string()),
        move |ui, result| {
            let order_id = s(&result, "orderId").to_string();
            widgets::open_external(s(&result, "checkoutUrl"));
            ui.set_text(status, "Finish the payment in your browser - your coins appear here automatically.");
            poll_order(ui, order_id, button, status, reload);
            ui.set_disable(button, false);
        },
        move |ui, error| {
            ui.set_text(status, &error);
            ui.set_disable(button, false);
        },
    );
}

/// Polls the order every 4 s until the payment webhook arrives (up to 30 minutes).
fn poll_order(ui: &mut Ui, order_id: String, button: NodeId, status: NodeId, reload: Reload) {
    let started = Instant::now();
    let done = Rc::new(Cell::new(false));
    let timer: Rc<Cell<Option<AnimationId>>> = Rc::default();
    let t2 = timer.clone();
    let poll = ui.timeline(vec![KeyFrame::new(4000.0, vec![]).with_action(move |ui| {
        let store = crate::app::app().net.store.clone();
        let (id, reload, done, t2) = (order_id.clone(), reload.clone(), done.clone(), t2.clone());
        kit::run(
            ui,
            move || store.order(&id).map_err(|e| e.to_string()),
            move |ui, order| {
                if done.get() {
                    return;
                }
                let stop = |ui: &mut Ui| {
                    done.set(true);
                    if let Some(t) = t2.get() {
                        ui.stop_animation(t);
                    }
                };
                match s(&order, "status") {
                    "paid" => {
                        stop(ui);
                        ui.set_text(status, &format!("Payment received - {} coins added. Thank you!", i(&order, "coins")));
                        reload(ui);
                    }
                    "review" => {
                        stop(ui);
                        ui.set_text(status, "Your payment is being checked - the coins arrive once it's confirmed.");
                    }
                    _ => {
                        if started.elapsed() > Duration::from_secs(30 * 60) {
                            stop(ui);
                            ui.set_disable(button, false);
                        }
                    }
                }
            },
            |_, _| {},
        );
    })]);
    timer.set(Some(poll));
    ui.set_cycle_count(poll, INDEFINITE);
    ui.play(poll);
}

/// A small heap of gold coins - bigger packs, bigger heap.
fn coin_pile(ui: &mut Ui, count: usize) -> NodeId {
    let pile = ui.pane(&[]);
    ui.set_pref_size(pile, 120.0, 80.0);
    ui.set_max_size(pile, 120.0, 80.0);
    for n in 0..count.min(9) {
        let coin = kit::coin(ui, 34.0);
        let (column, row) = (n % 3, n / 3);
        ui.set_layout_x(coin, 10.0 + column as f64 * 30.0 + (row % 2) as f64 * 12.0);
        ui.set_layout_y(coin, 42.0 - row as f64 * 18.0 + if column == 1 { -4.0 } else { 0.0 });
        ui.add(pile, coin);
    }
    pile
}

// ---- Free coins ----

fn free_coins(ui: &mut Ui, r: &Value, status: NodeId, reload: Reload) -> NodeId {
    let boxed = ui.vbox(0.0, &[]);
    ui.add_class(boxed, "card");

    // daily reward + streak
    let streak = i(r, "streak");
    let claimed = b(r, "loginClaimed");
    let claimable = b(r, "loginClaimable");
    let daily_title = widgets::label(ui, "Daily reward", &["t-strong"]);
    let dots = ui.hbox(5.0, &[]);
    let days = streak + i64::from(claimed);
    let lit_in_week = if days == 0 { 0 } else { (days - 1) % 7 + 1 };
    for d in 0..7i64 {
        let lit = d < lit_in_week;
        let day = ui.label(&if d == 6 { "\u{2605}".to_string() } else { (d + 1).to_string() });
        let fill = if lit { "#1a1406" } else if d == 6 { "-velo-gold" } else { "-velo-text-3" };
        ui.set_style(day, &format!("-fx-font-family: 'Geist Mono Medium'; -fx-font-size: 10px; -fx-text-fill: {fill};"));
        let cell = ui.stack(&[day]);
        widgets::fixed(ui, cell, 24.0, 24.0);
        let back = if lit { "-velo-gold" } else { "rgba(255,255,255,0.06)" };
        let border = if d == 6 && !lit { " -fx-border-color: rgba(247,192,74,0.5); -fx-border-radius: 7;" } else { "" };
        ui.set_style(cell, &format!("-fx-background-radius: 7; -fx-background-color: {back};{border}"));
        ui.add(dots, cell);
    }
    // every 7th day in a row pays a weekly bonus on top
    let weekly = i(r, "weeklyBonus");
    let weekly_today = b(r, "weeklyBonusToday");
    let streak_text = if weekly <= 0 { String::new() } else if weekly_today { "Week bonus!".into() } else { format!("Day 7 pays +{weekly} extra") };
    let streak_label = widgets::label(ui, &streak_text, &["t-muted"]);
    ui.set_min_width(streak_label, USE_PREF_SIZE);
    ui.set_managed(streak_label, !streak_text.is_empty());
    let streak_row = ui.vbox(6.0, &[dots, streak_label]);
    let claim_text = if claimed { "Claimed".to_string() } else if claimable { format!("Claim +{}", i(r, "loginCoins")) } else { "Play 5 min".into() };
    let claim = ui.button(&claim_text);
    ui.set_disable(claim, !claimable);
    ui.add_class(claim, if claimable { "buy-button" } else { "ghost-button" });
    let again = reload.clone();
    ui.on_action(claim, move |ui, _| {
        let store = crate::app::app().net.store.clone();
        let again = again.clone();
        kit::run(
            ui,
            move || store.claim_login().map_err(|e| e.to_string()),
            move |ui, _| {
                ui.set_text(status, "Daily reward claimed!");
                again(ui);
            },
            move |ui, e| ui.set_text(status, &e),
        );
    });
    let left = ui.vbox(8.0, &[daily_title, streak_row]);
    let card = reward_card(ui, left, claim);
    ui.add(boxed, card);
    let quests_head = widgets::label(ui, "TODAY'S QUESTS", &["field-label"]);
    ui.set_padding(quests_head, (14.0, 16.0, 4.0, 16.0));
    let line = hairline(ui);
    ui.add_all(boxed, &[line, quests_head]);

    // today's quests
    for q in r.get("quests").and_then(Value::as_array).cloned().unwrap_or_default() {
        let progress = i(&q, "progress");
        let target = i(&q, "target");
        let done = b(&q, "claimed");
        let can_claim = b(&q, "claimable");
        let name = widgets::label(ui, s(&q, "title"), &["t-strong"]);
        ui.set_wrap_text(name, true);
        let share = if target == 0 { 1.0 } else { (progress as f64 / target as f64).min(1.0) };
        let bar = progress_line(ui, share, done);
        let hint = if present(&q, "hint") { s(&q, "hint").to_string() } else { format!("{} / {}", compact(progress), compact(target)) };
        let hint_label = widgets::label(ui, &hint, &["t-mono"]);
        let coins = i(&q, "coins");
        let words = if done { "Done".to_string() } else if can_claim { format!("Claim +{coins}") } else { format!("+{coins}") };
        let button = ui.button(&words);
        ui.set_disable(button, !can_claim);
        ui.add_class(button, if can_claim { "buy-button" } else { "ghost-button" });
        let id = s(&q, "id").to_string();
        let again = reload.clone();
        ui.on_action(button, move |ui, _| {
            let store = crate::app::app().net.store.clone();
            let (id, again) = (id.clone(), again.clone());
            kit::run(
                ui,
                move || store.claim_quest(&id).map_err(|e| e.to_string()),
                move |ui, _| {
                    ui.set_text(status, "Quest reward claimed!");
                    again(ui);
                },
                move |ui, e| ui.set_text(status, &e),
            );
        });
        let left = ui.vbox(5.0, &[name, bar, hint_label]);
        let card = reward_card(ui, left, button);
        ui.add(boxed, card);
    }

    // rewarded ads - only shown once the server has an ad network set up
    if b(r, "adsEnabled") {
        let card = ad_card(ui, r, status, reload);
        ui.add(boxed, card);
    }

    let resets = i(r, "resetsInSeconds");
    let resets_label = note(ui, &format!("New quests in {}h {}m", resets / 3600, (resets % 3600) / 60));
    ui.set_padding(resets_label, (10.0, 16.0, 14.0, 16.0));
    let line = hairline(ui);
    ui.add_all(boxed, &[line, resets_label]);
    boxed
}

fn ad_card(ui: &mut Ui, r: &Value, status: NodeId, reload: Reload) -> NodeId {
    let watched = i(r, "adsWatched");
    let per_day = i(r, "adsPerDay");
    let title = widgets::label(ui, &format!("Watch an ad  +{}", i(r, "adCoins")), &["t-strong"]);
    let count = widgets::label(ui, &format!("{watched} / {per_day} today"), &["t-mono"]);
    let left = watched < per_day;
    let watch = ui.button(if left { "Watch" } else { "Done" });
    ui.set_disable(watch, !left);
    if left {
        ui.add_class(watch, "primary-button");
    }
    ui.on_action(watch, move |ui, _| {
        let store = crate::app::app().net.store.clone();
        let reload = reload.clone();
        kit::run(
            ui,
            move || store.start_ad().map_err(|e| e.to_string()),
            move |ui, url| {
                widgets::open_external(&url);
                ui.set_text(status, "The ad opened in your browser - coins arrive right after it ends.");
                widgets::later(ui, 40_000.0, move |ui| reload(ui));
            },
            move |ui, e| ui.set_text(status, &e),
        );
    });
    let left = ui.vbox(4.0, &[title, count]);
    reward_card(ui, left, watch)
}

fn reward_card(ui: &mut Ui, left: NodeId, action: NodeId) -> NodeId {
    ui.set_hgrow(left, Priority::Always);
    ui.set_min_width(action, USE_PREF_SIZE);
    ui.add_class(action, "button-sm");
    let card = ui.hbox(12.0, &[left, action]);
    ui.set_alignment(card, Pos::CenterLeft);
    ui.set_padding(card, (12.0, 16.0, 12.0, 16.0));
    card
}

fn hairline(ui: &mut Ui) -> NodeId {
    widgets::region(ui, &["hairline-h"])
}

/// A thin progress line (real progress: how far a quest is).
fn progress_line(ui: &mut Ui, fraction: f64, done: bool) -> NodeId {
    let fill = ui.region();
    let color = if done { "-velo-green" } else { "-velo-gold" };
    ui.set_style(fill, &format!("-fx-background-color: {color}; -fx-background-radius: 2;"));
    ui.set_min_height(fill, 4.0);
    ui.set_max_height(fill, 4.0);
    let track = ui.stack(&[fill]);
    ui.set_child_alignment(fill, Pos::CenterLeft);
    ui.set_min_height(track, 4.0);
    ui.set_max_height(track, 4.0);
    ui.set_style(track, "-fx-background-color: rgba(255,255,255,0.07); -fx-background-radius: 2;");
    ui.set_max_width(fill, 0.0);
    ui.listen(track, Prop::Width, move |ui, t| {
        let w = ui.width(t);
        ui.set_max_width(fill, w * fraction);
    });
    track
}

// ---- Owner tools ----

fn owner_tools(ui: &mut Ui, _catalog: &Value, reload: Reload) -> NodeId {
    let title = widgets::label(ui, "Owner tools", &["t-heading"]);
    let player = ui.text_field("");
    ui.set_prompt_text(player, "Player name or UUID");
    ui.set_pref_width(player, 200.0);
    let amount = ui.text_field("");
    ui.set_prompt_text(amount, "Amount, e.g. 500 or -200");
    ui.set_pref_width(amount, 170.0);
    let note_field = ui.text_field("");
    ui.set_prompt_text(note_field, "Note (optional)");
    ui.set_hgrow(note_field, Priority::Always);
    let result = widgets::label(ui, "", &["settings-row-hint"]);
    ui.set_wrap_text(result, true);

    /// One admin call whose answer is described in `result`.
    fn admin(ui: &mut Ui, result: NodeId, reload: Option<Reload>, call: impl FnOnce(&velo_net::social::StoreApi) -> Result<Value, String> + Send + 'static) {
        let store = crate::app::app().net.store.clone();
        kit::run(
            ui,
            move || call(&store),
            move |ui, view| {
                ui.set_text(result, &describe(&view));
                if let Some(reload) = reload {
                    reload(ui);
                }
            },
            move |ui, e| ui.set_text(result, &e),
        );
    }
    let give = widgets::button(ui, "Apply coins", &["primary-button"]);
    ui.on_action(give, move |ui, _| {
        let Ok(value) = ui.get_text(amount).trim().replace('+', "").parse::<i32>() else {
            ui.set_text(result, "Enter a whole number, e.g. 500 or -200");
            return;
        };
        let (who, why) = (ui.get_text(player).trim().to_string(), ui.get_text(note_field).trim().to_string());
        admin(ui, result, Some(reload.clone()), move |s| s.admin_coins(&who, value, &why).map_err(|e| e.to_string()));
    });

    // every cosmetic the server has - testing and hidden ones too
    let env = crate::app::app().env.clone();
    let mut ids: Vec<String> = velo_core::data::store_items::all(&env).into_iter().map(|i| i.id).collect();
    let item = ui.combo_box(&ids.iter().map(String::as_str).collect::<Vec<_>>());
    let store = crate::app::app().net.store.clone();
    kit::run(
        ui,
        move || store.admin_cosmetics().map_err(|e| e.to_string()),
        move |ui, all| {
            let Some(items) = all.get("items").and_then(Value::as_array) else { return };
            ids = items.iter().map(|i| s(i, "id").to_string()).collect();
            ui.set_items(item, &ids.iter().map(String::as_str).collect::<Vec<_>>());
        },
        |_, _| {},
    );
    ui.set_combo_prompt(item, "Cosmetic");
    let grant = ui.button("Give item");
    let revoke = widgets::button(ui, "Remove item", &["danger-ghost-button"]);
    for (button, on) in [(grant, true), (revoke, false)] {
        ui.on_action(button, move |ui, _| {
            let who = ui.get_text(player).trim().to_string();
            let what = ui.combo_value(item).map(|v| v.to_string());
            admin(ui, result, None, move |s| s.admin_item_or_null(&who, what.as_deref(), on).map_err(|e| e.to_string()));
        });
    }
    let all = widgets::button(ui, "Give everything", &["ghost-button"]);
    ui.on_action(all, move |ui, _| {
        let who = ui.get_text(player).trim().to_string();
        admin(ui, result, None, move |s| s.admin_grant_all(&who).map_err(|e| e.to_string()));
    });
    let lookup = widgets::button(ui, "Look up", &["ghost-button"]);
    ui.on_action(lookup, move |ui, _| {
        let who = ui.get_text(player).trim().to_string();
        admin(ui, result, None, move |s| s.admin_lookup(&who).map_err(|e| e.to_string()));
    });

    ui.add_class(grant, "ghost-button");
    let row1 = ui.hbox(8.0, &[player, amount, note_field, give]);
    ui.set_alignment(row1, Pos::CenterLeft);
    let row2 = ui.hbox(8.0, &[item, grant, revoke, all, lookup]);
    ui.set_alignment(row2, Pos::CenterLeft);
    let hint = note(ui, "Full catalog, bundles and players live in Store > Owner panel.");
    ui.set_classes(result, &["label", "t-mono"]);
    let head = ui.vbox(2.0, &[title, hint]);
    let card = ui.vbox(12.0, &[head, row1, row2, result]);
    ui.add_class(card, "card");
    ui.set_padding(card, (18.0, 20.0, 18.0, 20.0));
    card
}

fn describe(view: &Value) -> String {
    let owned = view.get("owned").and_then(Value::as_array).map_or(0, Vec::len);
    let mut text = format!("{}: {} coins, owns {owned} item(s)", s(view, "username"), i(view, "balance"));
    for entry in view.get("ledger").and_then(Value::as_array).cloned().unwrap_or_default().iter().take(6) {
        let delta = i(entry, "delta");
        text.push_str(&format!("\n  {}{delta}  {}", if delta >= 0 { "+" } else { "" }, s(entry, "reason")));
        if present(entry, "ref") {
            text.push_str(&format!("  ({})", s(entry, "ref")));
        }
    }
    text
}

fn note(ui: &mut Ui, text: &str) -> NodeId {
    let label = widgets::label(ui, text, &["t-muted"]);
    ui.set_wrap_text(label, true);
    label
}

fn compact(n: i64) -> String {
    if n >= 10_000 {
        format!("{}k", velo_core::files::java_fixed(n as f64 / 1000.0, 1))
    } else {
        tiles::format(n)
    }
}
