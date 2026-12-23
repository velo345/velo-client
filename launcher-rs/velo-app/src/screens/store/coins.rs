//! `ui/CoinsView` and `LauncherApp.showCoins`: buy coin packs (Tebex checkout in the browser). You stand in the place
//! while you pick one. Owners also get tools to give / take coins and items. All numbers come from the Velo server.

use super::{sale, tiles};
use crate::app::App;
use crate::screens::parts::{self, Kind};
use crate::screens::{kit, skeleton_more};
use crate::shell::stage;
use crate::widgets;
use serde_json::Value;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use std::time::{Duration, Instant};
use velo_ui::image::Image;
use velo_ui::prelude::*;

/// The rendered pack pictures, smallest pack first.
const PACK_ART: [&[u8]; 4] = [
    include_bytes!("../../../../../design/launcher-redesign/assets/pack_pouch_px.png"),
    include_bytes!("../../../../../design/launcher-redesign/assets/pack_crate_px.png"),
    include_bytes!("../../../../../design/launcher-redesign/assets/pack_chest_px.png"),
    include_bytes!("../../../../../design/launcher-redesign/assets/pack_vault_px.png"),
];

/// The picture of the pack at `index` (bigger packs have bigger containers).
pub fn pack_art(ui: &mut Ui, index: usize, width: f64, height: f64) -> NodeId {
    thread_local! {
        static DECODED: RefCell<[Option<Image>; 4]> = const { RefCell::new([None, None, None, None]) };
    }
    let at = index.min(PACK_ART.len() - 1);
    let image = DECODED.with(|d| {
        let slot = &mut d.borrow_mut()[at];
        if slot.is_none() {
            *slot = Image::from_bytes(PACK_ART[at]);
        }
        slot.clone()
    });
    let view = ui.image_view(image);
    ui.set_fit_width(view, width);
    ui.set_fit_height(view, height);
    ui.set_preserve_ratio(view, true);
    view
}

/// `LauncherApp.showCoins`.
pub fn show(app: &Rc<App>, ui: &mut Ui) {
    app.set_current_page(show);
    let (page, figure) = build(ui);
    app.set_active_page(ui, "store");
    app.set_content(ui, page);
    // the same figure as in the Store: it stays where it stands, only the panel beside it is new
    if let Some((holder, tag)) = figure {
        stage::wear(ui, holder, tag, stage::Look::equipped());
    }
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

type Figure = Option<(NodeId, Option<NodeId>)>;

/// `CoinsView.build(links)`: the frame stands at once, only the packs wait for the server.
fn build(ui: &mut Ui) -> (NodeId, Figure) {
    // the way back and the page's name, then what you have
    let back = parts::button_icon(ui, "arrow-left", "Store", Kind::Plain, |ui| crate::app::app().navigate(ui, "store"));
    ui.add_class(back, "v-escape");
    ui.set_min_width(back, USE_PREF_SIZE);
    let name = parts::heading(ui, "Velo Coins");
    ui.set_min_width(name, USE_PREF_SIZE);
    let spacer = widgets::hspacer(ui);
    let coin = kit::coin(ui, 24.0);
    let balance = parts::heading(ui, "");
    ui.add_class(balance, "v-gold");
    ui.set_min_width(balance, USE_PREF_SIZE);
    show_balance(ui, balance);
    let head = ui.hbox(12.0, &[back, name, spacer, coin, balance]);
    ui.set_alignment(head, Pos::CenterLeft);

    let list = skeleton_more::grid(ui, 4, 220.0, 240.0);
    let holder = ui.stack(&[list]);
    let body = ui.vbox(14.0, &[holder]);
    let scroll = kit::page_scroll(ui, body);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_fit_to_width(scroll, true);
    ui.set_vgrow(scroll, Priority::Always);
    let panel = ui.vbox(16.0, &[head, scroll]);
    ui.set_padding(panel, 16.0);
    ui.set_min_width(panel, 480.0);
    ui.set_pref_width(panel, 560.0);
    ui.set_max_width(panel, 600.0);
    load(ui, holder, balance);

    if stage::world() {
        ui.add_classes(panel, &["v-float", "v-from-right"]);
        let (middle, figure) = stage::new(ui, stage::Kind::Store);
        let tag = stage::tag(ui, middle);
        let page = ui.hbox(14.0, &[middle, panel]);
        ui.add_classes(page, &["page", "v-store", "v-staged"]);
        return (page, Some((figure, tag)));
    }
    let page = ui.hbox(0.0, &[panel]);
    ui.set_alignment(page, Pos::TopCenter);
    ui.add_classes(page, &["page", "v-store"]);
    (page, None)
}

fn show_balance(ui: &mut Ui, label: NodeId) {
    let balance = i64::from(crate::app::app().net.store.balance()).max(0);
    ui.set_text(label, &tiles::format(balance));
}

/// Dev (screenshot tour, nobody signed in): the signed-in page with made-up packs. Nothing is asked of the server.
fn tour_catalog() -> Value {
    serde_json::json!({
        "currency": "EUR", "checkoutEnabled": true, "partnerCodePercent": 5,
        "coinPacks": [
            {"id": "tour1", "coins": 1000, "bonus": 0, "price": 3.99},
            {"id": "tour2", "coins": 2500, "bonus": 250, "price": 8.99},
            {"id": "tour3", "coins": 6000, "bonus": 1000, "price": 19.99},
            {"id": "tour4", "coins": 13000, "bonus": 3000, "price": 39.99}
        ]
    })
}

fn load(ui: &mut Ui, holder: NodeId, balance: NodeId) {
    let app = crate::app::app();
    if crate::screens::home_player::tour_skin().is_some() {
        ui.set_text(balance, &tiles::format(1250));
        let content = content(ui, &tour_catalog(), holder, balance);
        ui.rebuild(holder, &[content]);
        return;
    }
    let store = app.net.store.clone();
    let env = app.env.clone();
    widgets::background(
        ui,
        move || -> Result<Value, String> {
            let catalog = store.catalog().map_err(|e| e.to_string())?;
            store.wallet().map_err(|e| e.to_string())?;
            velo_core::data::store_items::restore_missing(&env);
            Ok(catalog)
        },
        move |ui, result| {
            if !ui.exists(holder) {
                return;
            }
            show_balance(ui, balance);
            match result {
                Err(message) => {
                    let error = widgets::label(ui, &message, &["empty-state"]);
                    ui.rebuild(holder, &[error]);
                }
                Ok(catalog) => {
                    let content = content(ui, &catalog, holder, balance);
                    ui.rebuild(holder, &[content]);
                }
            }
        },
    );
}

/// The page's own refresh (`reload[0]`).
type Reload = Rc<dyn Fn(&mut Ui)>;

fn content(ui: &mut Ui, catalog: &Value, holder: NodeId, balance: NodeId) -> NodeId {
    let app = crate::app::app();
    let reload: Reload = Rc::new(move |ui| load(ui, holder, balance));
    let status = parts::strong(ui, "");
    ui.set_wrap_text(status, true);
    ui.set_shown(status, false);
    ui.listen(status, Prop::Text, |ui, n| {
        let some = !ui.get_text(n).is_empty();
        ui.set_shown(n, some);
    });
    let (packs, code_row) = packs(ui, catalog, status, reload.clone());
    let root = ui.vbox(14.0, &[status, packs]);
    if let Some(row) = code_row {
        ui.add(root, row);
    }
    if app.net.store.is_owner() {
        let tools = owner_tools(ui, catalog, reload);
        ui.add(root, tools);
    }
    ui.set_padding(root, (2.0, 0.0, 4.0, 0.0));
    root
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
    let grid = tiles::grid(ui, 200.0, 12.0);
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

        let picture = pack_art(ui, index, 160.0, 128.0);
        let art = ui.stack(&[picture]);
        ui.set_pref_height(art, 136.0);
        ui.set_min_height(art, 136.0);
        ui.add_class(art, "v-store-pack-art");
        let amount = parts::heading(ui, &tiles::format(coins + bonus));
        ui.add_class(amount, "v-gold");
        let coins_word = parts::small(ui, "coins");
        let amount_row = ui.hbox(6.0, &[amount, coins_word]);
        ui.set_alignment(amount_row, Pos::BaselineLeft);
        let extra_text = if bonus > 0 { format!("+{} bonus", tiles::format(bonus)) } else { "Starter pack".into() };
        let extra = widgets::label(ui, &extra_text, &["badge", if bonus > 0 { "badge-green" } else { "badge-grey" }]);
        let buy_text = if enabled { format_price(price, &currency) } else { "Coming soon".into() };
        let buy = parts::button(ui, &buy_text, if index == best { Kind::Primary } else { Kind::Plain }, |_| {});
        ui.set_max_width(buy, MAX);
        ui.set_disable(buy, !enabled);
        let pack_id = s(pack, "id").to_string();
        let again = reload.clone();
        ui.on_action(buy, move |ui, _| start_checkout(ui, &pack_id, buy, status, again.clone()));
        if enabled {
            repricers.borrow_mut().push((buy, price, currency.clone()));
            reprice_one(ui, buy, price, &currency);
        }
        let extras = ui.hbox(6.0, &[extra]);
        ui.set_alignment(extras, Pos::CenterLeft);
        let body = parts::card(ui, 10.0, &[art, amount_row, extras, buy]);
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
        ui.set_padding(body, (12.0, 12.0, 14.0, 12.0));
        if index == best {
            ui.add_class(body, "v-store-best");
            // beside the bonus, not over the chest
            let ribbon = widgets::label(ui, "BEST VALUE", &["badge", "badge-gold"]);
            ui.add(extras, ribbon);
        }
        ui.add(grid, body);
    }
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
    let field = parts::field(ui, current.as_ref().map_or("", |c| c.code.as_str()), "Creator or partner code");
    ui.set_pref_width(field, 180.0);
    ui.listen(field, Prop::Text, |ui, f| {
        let typed = ui.get_text(f);
        let clean: String = typed.to_uppercase().chars().filter(|c| c.is_ascii_uppercase() || c.is_ascii_digit() || *c == '_' || *c == '-').take(24).collect();
        if clean != typed {
            ui.set_text(f, &clean);
        }
    });
    let apply = parts::button(ui, if current.is_none() { "Apply" } else { "Remove" }, Kind::Plain, |_| {});
    let info = parts::small(ui, &if current.is_none() { CODE_HINT.to_string() } else { applied() });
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
    ui.set_wrap_text(info, true);
    ui.set_hgrow(field, Priority::Always);
    let row = ui.hbox(8.0, &[field, apply]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.vbox(6.0, &[row, info])
}

fn start_checkout(ui: &mut Ui, pack_id: &str, button: NodeId, status: NodeId, reload: Reload) {
    ui.set_disable(button, true);
    ui.set_text(status, "Opening secure checkout");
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
