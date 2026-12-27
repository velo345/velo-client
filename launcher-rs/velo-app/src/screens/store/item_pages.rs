//! `ui/ItemPage` and the detail pages (`StoreItemDetailView`, `WingDetailView`, `WearDetailView`, `AuraDetailView`,
//! `EmoteDetailView`, `KillFxDetailView`, `PetDetailView`) with `LauncherApp.show*Detail`.
//! Not ported: `KillFxSound` (the sound and "Play with sound" of a kill effect).

use super::tiles::{self, Rarity};
use super::art;
use super::kill_fx_sound;
use super::view;
use crate::shell::stage;
use crate::app::{app, App};
use crate::screens::parts::{self, Kind};
use crate::screens::{cosmetic_ui, kit, velo_color_picker};
use crate::shell::toasts;
use crate::widgets;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_core::data::cape_library;
use velo_core::data::pets::StorePet;
use velo_core::data::store_items::{self, StoreItem};
use velo_core::data::{auras, emotes, kill_fx, pets, shields, wear, wings};
use velo_core::shared::{fx_colors, wear_tint};
use velo_ui::prelude::*;
use velo_ui::skin3d;
use velo_ui::wings3d::{Motion, Wings3D};
use velo_ui::aura_fx;
use velo_ui::value::{Paint, Stop};

// ---- the common page ----

type Buy = Rc<dyn Fn() -> Box<dyn FnOnce() -> Option<String> + Send>>;

/// How the item is bought and worn. `buy` runs off the UI thread and returns an error message or None.
#[derive(Clone)]
struct Purchase {
    item_id: String,
    price: i64,
    owned: Rc<dyn Fn() -> bool>,
    equipped: Rc<dyn Fn() -> bool>,
    equip: Rc<dyn Fn()>,
    unequip: Rc<dyn Fn()>,
    buy: Buy,
    noun: &'static str,
    giftable: bool,
}

/// The `buy` of an item bought with `StoreApi.buy(itemId)`.
fn buy_item(item_id: String) -> Buy {
    Rc::new(move || {
        let (store, id) = (app().net.store.clone(), item_id.clone());
        Box::new(move || store.buy(&id).err().map(|e| e.to_string()))
    })
}

struct PageSpec<'a> {
    stage: NodeId,
    stage_bottom: Option<NodeId>,
    hint: Option<&'a str>,
    #[allow(dead_code)] // the flat look draws no item colour; callers still pass it
    accent: &'a str,
    breadcrumb: &'a str,
    rarity: Rarity,
    title: &'a str,
    description: &'a str,
    bullets: Vec<String>,
    extra: Option<NodeId>,
}

fn back_to_store(ui: &mut Ui) {
    app().navigate(ui, "store");
}

/// `ItemPage.build`: you wearing it on the left (controls under it), the purchase panel on the right.
fn item_page(ui: &mut Ui, spec: PageSpec<'_>, purchase: Purchase) -> NodeId {
    let left = ui.stack(&[]);
    ui.set_min_width(left, 0.0);
    ui.set_style(left, "-fx-background-color: rgba(255,255,255,0.045); -fx-background-radius: 12;");
    widgets::follow_clip(ui, left, 40.0);
    let floor = ui.shape(Geometry::Ellipse { cx: 0.0, cy: 0.0, rx: 170.0, ry: 26.0 });
    let stops = vec![Stop { offset: 0.0, color: Rgba::web("#000000").with_alpha(0.4) }, Stop { offset: 1.0, color: Rgba::web("#000000").with_alpha(0.0) }];
    ui.set_shape_fill(
        floor,
        Some(Paint::Radial { focus_angle: 0.0, focus_distance: 0.5, center: (0.5, 0.5), radius: 0.5, proportional_center: true, proportional_radius: true, stops }),
    );
    ui.set_mouse_transparent(floor, true);
    ui.set_child_alignment(floor, Pos::BottomCenter);
    ui.set_margin(floor, (0.0, 0.0, 90.0, 0.0));
    ui.add_all(left, &[floor, spec.stage]);
    let back = parts::button_icon(ui, "arrow-left", "Store", Kind::Plain, back_to_store);
    ui.add_classes(back, &["v-store-back", "v-escape"]);
    ui.set_child_alignment(back, Pos::TopLeft);
    ui.set_margin(back, 18.0);
    ui.add(left, back);
    let bottom = ui.vbox(10.0, &[]);
    ui.set_alignment(bottom, Pos::Center);
    ui.set_pick_on_bounds(bottom, false);
    ui.set_max_height(bottom, USE_PREF_SIZE);
    if let Some(b) = spec.stage_bottom {
        ui.add(bottom, b);
    }
    if let Some(hint) = spec.hint {
        let label = parts::mute(ui, hint);
        ui.add(bottom, label);
    }
    ui.set_child_alignment(bottom, Pos::BottomCenter);
    ui.set_margin(bottom, (0.0, 0.0, 20.0, 0.0));
    ui.add(left, bottom);
    ui.set_hgrow(left, Priority::Always);

    let crumb = parts::small(ui, spec.breadcrumb);
    let badge = widgets::label(ui, spec.rarity.label(), &["badge"]);
    let color = spec.rarity.color();
    ui.set_style(badge, &format!("-fx-text-fill: {color}; -fx-background-color: {color}26;"));
    let name = parts::title(ui, spec.title);
    ui.set_wrap_text(name, true);
    let desc = parts::mute(ui, spec.description);
    ui.set_wrap_text(desc, true);
    let panel = ui.vbox(10.0, &[crumb, badge, name, desc]);
    if !spec.bullets.is_empty() {
        let list = features(ui, spec.bullets.iter().map(String::as_str));
        ui.set_margin(list, (6.0, 0.0, 0.0, 0.0));
        ui.add(panel, list);
    }
    if let Some(extra) = spec.extra {
        ui.set_margin(extra, (8.0, 0.0, 0.0, 0.0));
        ui.add(panel, extra);
    }
    let grow = widgets::vspacer(ui);
    let card = purchase_card(ui, purchase, None);
    ui.add_all(panel, &[grow, card]);
    ui.set_padding(panel, 4.0);
    let scroll = kit::page_scroll(ui, panel);
    ui.set_fit_to_height(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_min_width(scroll, 380.0);
    ui.set_pref_width(scroll, 440.0);
    ui.set_max_width(scroll, 460.0);
    let page = ui.hbox(28.0, &[left, scroll]);
    ui.add_classes(page, &["page", "v-store"]);
    ui.set_vgrow(page, Priority::Always);
    page
}

/// The icon a feature line is listed with.
fn feature_icon(line: &str) -> &'static str {
    const BY_WORD: [(&str, &str); 13] = [
        ("seen by", "users"),
        ("around you", "users"),
        ("tricks", "sparkles"),
        ("shoulder", "paw"),
        ("sound", "volume"),
        ("colour", "palette"),
        ("adjustable", "sliders"),
        ("elytra", "wings"),
        ("kill", "sword"),
        ("hold b", "user"),
        ("per slot", "box"),
        ("shield", "shield"),
        ("animated", "sparkles"),
    ];
    let line = line.to_lowercase();
    BY_WORD.iter().find(|(word, _)| line.contains(word)).map_or("check", |(_, icon)| icon)
}

/// What the item does: one row per feature, each with its icon.
fn features<'a>(ui: &mut Ui, lines: impl Iterator<Item = &'a str>) -> NodeId {
    let list = ui.vbox(8.0, &[]);
    for line in lines {
        let glyph = icons::icon(ui, feature_icon(line), 15.0, Rgba::web("#E4E4E8"));
        let chip = ui.stack(&[glyph]);
        ui.set_style(chip, "-fx-background-color: rgba(255,255,255,0.08); -fx-background-radius: 8;");
        widgets::fixed(ui, chip, 28.0, 28.0);
        let words = parts::text(ui, line);
        ui.set_wrap_text(words, true);
        ui.set_min_width(words, 0.0);
        ui.set_hgrow(words, Priority::Always);
        let row = ui.hbox(10.0, &[chip, words]);
        ui.set_alignment(row, Pos::CenterLeft);
        ui.add(list, row);
    }
    list
}

/// With the figure in the place: brings the Store up first if the item was opened from elsewhere.
fn went_to_store(app_: &Rc<App>, ui: &mut Ui, item_id: &str) -> bool {
    if !stage::world() || view::world_up(ui) {
        return false;
    }
    view::set_selected(item_id);
    view::show(app_, ui);
    true
}

/// What the block under the figure says about an item.
struct Info<'a> {
    crumb: &'a str,
    title: &'a str,
    description: &'a str,
    bullets: &'a [&'a str],
    /// colour, size and so on; behind "Customize"
    extra: Option<NodeId>,
    /// motion chips or "Play again", always in sight
    controls: Option<NodeId>,
}

/// The details sheet unfolding over the item's name.
#[derive(Default)]
struct Fold {
    open: Cell<bool>,
    /// how far it is unfolded, 0..1
    at: Cell<f64>,
    /// its full height
    full: Cell<f64>,
    running: Cell<Option<velo_ui::anim::AnimationId>>,
}

impl Fold {
    fn toggle(self: &Rc<Self>, ui: &mut Ui, sheet: NodeId, details: NodeId) {
        if let Some(old) = self.running.take() {
            ui.dispose_animation(old);
        }
        let open = !self.open.get();
        self.open.set(open);
        // its height is measured before anything shows: shown first, it stood one frame at a scroll pane's own height
        if open && self.at.get() == 0.0 {
            let width = ui.parent(sheet).map_or(0.0, |block| ui.width(block) - 24.0);
            self.full.set(ui.pref_height(details, width).min(320.0));
            self.set(ui, sheet, 0.0);
            ui.set_vbar_policy(sheet, ScrollPolicy::Never);
            ui.set_shown(sheet, true);
        }
        let (set, get) = (self.clone(), self.clone());
        let to = if open { 1.0 } else { 0.0 };
        let target = Target::Double(Rc::new(move |ui: &mut Ui, v| set.set(ui, sheet, v)), Rc::new(move |_: &Ui| get.at.get()));
        let t = ui.timeline(vec![KeyFrame::new(if open { 260.0 } else { 200.0 }, vec![KeyValue::eased(target, to, velo_ui::ui_motion::EASE_OUT)])]);
        let me = self.clone();
        ui.set_on_finished(t, move |ui| {
            me.running.set(None);
            if !me.open.get() {
                ui.set_shown(sheet, false);
            } else if ui.height(details) > 320.0 {
                ui.set_vbar_policy(sheet, ScrollPolicy::AsNeeded);
            }
        });
        self.running.set(Some(t));
        ui.play(t);
    }

    fn set(&self, ui: &mut Ui, sheet: NodeId, at: f64) {
        self.at.set(at);
        ui.set_pref_height(sheet, self.full.get() * at);
        ui.set_max_height(sheet, self.full.get() * at);
        ui.set_opacity(sheet, at);
        // the gap to the name opens with it
        ui.set_margin(sheet, (0.0, 0.0, -8.0 * (1.0 - at), 0.0));
    }
}

/// Where the line, the big name and Buy stand under the figure wearing the item.
fn world_item(ui: &mut Ui, info: Info<'_>, purchase: Purchase, look: stage::Look) {
    view::set_selected(&purchase.item_id);
    let details = ui.vbox(12.0, &[]);
    if !info.description.is_empty() {
        let desc = parts::mute(ui, info.description);
        ui.set_wrap_text(desc, true);
        ui.add(details, desc);
    }
    if !info.bullets.is_empty() {
        let list = features(ui, info.bullets.iter().copied());
        ui.add(details, list);
    }
    let custom = info.extra.is_some();
    if let Some(extra) = info.extra {
        ui.add(details, extra);
    }
    ui.set_padding(details, 14.0);
    // as tall as what it says; only long ones (colour pickers) scroll
    let sheet = kit::page_scroll(ui, details);
    ui.set_fit_to_width(sheet, true);
    ui.set_hbar_policy(sheet, ScrollPolicy::Never);
    ui.set_style(sheet, "-fx-background-color: rgba(255,255,255,0.05); -fx-background-radius: 10;");
    ui.set_min_height(sheet, 0.0);
    ui.set_max_height(sheet, 320.0);
    // wrapped lines are only known once laid out: the sheet then takes the content's real height
    let fold = Rc::new(Fold::default());
    let f = fold.clone();
    ui.listen(details, Prop::Height, move |ui, n| {
        if f.at.get() < 1.0 {
            return;
        }
        let height = ui.height(n);
        ui.set_pref_height(sheet, height);
        ui.set_vbar_policy(sheet, if height > 320.0 { ScrollPolicy::AsNeeded } else { ScrollPolicy::Never });
    });
    ui.set_shown(sheet, false);

    let crumb = widgets::label(ui, info.crumb, &["stage-crumb"]);
    let name = widgets::label(ui, info.title, &["stage-name"]);
    ui.set_wrap_text(name, true);
    ui.set_alignment(name, Pos::Center);
    ui.set_text_alignment(name, TextAlignment::Center);
    let tip = if custom { "Customize" } else { "Details" };
    let more = parts::button_icon(ui, if custom { "sliders" } else { "info" }, "", Kind::Plain, |_| {});
    widgets::tooltip(ui, more, tip);
    ui.on_action(more, move |ui, _| {
        fold.toggle(ui, sheet, details);
        ui.set_style(more, if fold.open.get() { "-fx-background-color: rgba(255,255,255,0.22);" } else { "" });
    });
    let card = purchase_card(ui, purchase, Some(more));
    let block = ui.vbox(8.0, &[sheet, crumb, name, card]);
    ui.set_alignment(block, Pos::Center);
    ui.set_padding(block, 12.0);
    ui.add_class(block, "shop-item");
    ui.set_style(block, "-fx-background-color: rgba(15,16,20,0.87); -fx-background-radius: 14;");
    if let Some(controls) = info.controls {
        let foot = ui.hbox(8.0, &[controls]);
        ui.set_alignment(foot, Pos::Center);
        ui.add(block, foot);
    }
    view::show_info(ui, Some(block), look);
}

fn owned_pill(ui: &mut Ui) -> NodeId {
    let owned = widgets::label(ui, "Owned", &["pill", "pill-green", "v-store-owned"]);
    let check = icons::icon_width(ui, "check", 15.0, Rgba::web("#3DDC97"), 2.6);
    ui.set_graphic(owned, Some(check));
    owned
}

fn capitalized(noun: &str) -> String {
    let mut chars = noun.chars();
    chars.next().map(|c| c.to_uppercase().collect::<String>() + chars.as_str()).unwrap_or_default()
}

/// `more` given: one row under the item's name (ending in that button), for the block under the figure.
fn purchase_card(ui: &mut Ui, purchase: Purchase, more: Option<NodeId>) -> NodeId {
    let compact = more.is_some();
    let price_row = ui.hbox(0.0, &[]);
    ui.set_alignment(price_row, Pos::CenterLeft);
    let balance = parts::small(ui, "");
    let action = parts::button(ui, "", Kind::Primary, |_| {});
    ui.set_max_width(action, MAX);
    let status = widgets::label(ui, "", &["shop-status"]);
    ui.set_wrap_text(status, true);
    ui.set_shown(status, false);
    ui.listen(status, Prop::Text, |ui, n| {
        let some = !ui.get_text(n).is_empty();
        ui.set_shown(n, some);
    });
    let p = purchase.clone();
    let refresh: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui: &mut Ui| {
        let store = app().net.store.clone();
        let coins = i64::from(store.balance());
        let owned = (p.owned)();
        let equipped = (p.equipped)();
        let first = if owned { owned_pill(ui) } else { tiles::price(ui, p.price, store.full_price(&p.item_id).map(i64::from), 26.0) };
        let spacer = widgets::hspacer(ui);
        if let Some(parent) = ui.parent(balance) {
            ui.remove(parent, balance);
        }
        if compact {
            // the button names the price already
            let shown: &[NodeId] = if owned { &[first] } else { &[] };
            ui.rebuild(price_row, shown);
            ui.set_shown(price_row, owned);
        } else {
            ui.rebuild(price_row, &[first, spacer, balance]);
        }
        ui.set_text(balance, &if coins >= 0 { format!("You have {}", tiles::format(coins)) } else { String::new() });
        // the red button buys or wears; "Take off" is the quiet one
        let (words, red) = if equipped {
            (format!("Take {} off", if p.noun.ends_with('s') { "them" } else { "it" }), false)
        } else if owned {
            (format!("Equip {}", p.noun), true)
        } else if store.welcome_gift() {
            ("Claim free - welcome gift".to_string(), true)
        } else if coins >= 0 && coins < p.price {
            (format!("Get {} more coins", tiles::format(p.price - coins)), true)
        } else {
            (format!("Buy for {}", tiles::format(p.price)), true)
        };
        ui.set_text(action, &words);
        ui.toggle_class(action, "v-primary", red);
    });
    refresh(ui);
    let (p, again) = (purchase.clone(), refresh.clone());
    ui.on_action(action, move |ui, _| {
        let store = app().net.store.clone();
        let coins = i64::from(store.balance());
        if (p.equipped)() {
            (p.unequip)();
            ui.set_text(status, "Taken off.");
            again(ui);
            return;
        }
        if (p.owned)() {
            (p.equip)();
            toasts::show(ui, action, "check", "#3DDC97", &format!("{} equipped - shows in your next game", capitalized(p.noun)));
            ui.set_text(status, "");
            again(ui);
            return;
        }
        if !store.welcome_gift() && coins >= 0 && coins < p.price {
            app().navigate(ui, "coins");
            return;
        }
        ui.set_disable(action, true);
        ui.set_text(status, "Buying");
        let buy = (p.buy)();
        let (p, again) = (p.clone(), again.clone());
        widgets::background(ui, buy, move |ui, error| {
            ui.set_disable(action, false);
            match error {
                None => {
                    (p.equip)();
                    ui.set_text(status, "");
                    toasts::show(ui, action, "check", "#3DDC97", "It's yours - added to your Locker and equipped");
                }
                Some(error) => ui.set_text(status, &error),
            }
            again(ui);
        });
    });

    let gift = parts::button_icon(ui, "gift", "Gift", Kind::Plain, |_| {});
    ui.set_max_width(gift, MAX);
    ui.set_hgrow(gift, Priority::Always);
    ui.set_disable(gift, !purchase.giftable);
    let wish = parts::button(ui, "", Kind::Plain, |_| {});
    ui.set_max_width(wish, MAX);
    ui.set_hgrow(wish, Priority::Always);
    let item = purchase.item_id.clone();
    let wish_label: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui: &mut Ui| {
        let on = app().net.store.wishlisted(&item);
        ui.set_text(wish, if compact { "" } else if on { "On your wishlist" } else { "Wishlist" });
        let heart = icons::icon(ui, "heart", 17.0, Rgba::web(if on { "#FF5A68" } else { "#E4E4E8" }));
        if let Some(path) = icons::path_of(ui, heart).filter(|_| on) {
            ui.set_shape_fill(path, Some(Rgba::web("#FF5A68").into()));
        }
        ui.set_graphic(wish, Some(heart));
        ui.toggle_class(wish, "shop-liked", on);
    });
    wish_label(ui);
    let item = purchase.item_id.clone();
    ui.on_action(wish, move |ui, _| {
        let on = app().net.store.toggle_wishlist(&item);
        wish_label(ui);
        // the heart jumps the moment it is pressed
        if let Some(heart) = ui.graphic(wish) {
            ui.set_scale(heart, if on { 0.3 } else { 1.35 });
            let pop = ui.scale_transition(340.0, heart, (None, None), (Some(1.0), Some(1.0)));
            ui.set_interpolator(pop, Interpolator::Spline(0.2, 1.8, 0.4, 1.0));
            ui.play(pop);
        }
        if on {
            toasts::show(ui, wish, "heart", "#FF7A7E", "Added to your wishlist");
        }
    });
    let card = if compact {
        for (button, tip, grow) in [(gift, "Gift", Priority::Never), (wish, "Wishlist", Priority::Never)] {
            widgets::tooltip(ui, button, tip);
            ui.set_hgrow(button, grow);
            ui.set_min_size(button, 44.0, 44.0);
        }
        ui.set_text(gift, "");
        ui.set_min_width(action, 190.0);
        ui.set_min_height(action, 44.0);
        let row = ui.hbox(8.0, &[price_row, action, gift, wish]);
        ui.set_alignment(row, Pos::Center);
        if let Some(more) = more {
            ui.set_min_size(more, 44.0, 44.0);
            ui.add(row, more);
        }
        let card = ui.vbox(6.0, &[row, status]);
        ui.set_alignment(card, Pos::Center);
        card
    } else {
        let secondary = ui.hbox(10.0, &[gift, wish]);
        let card = parts::card(ui, 14.0, &[price_row, action, secondary, status]);
        ui.set_padding(card, 20.0);
        card
    };
    ui.on_action(gift, move |ui, _| gift_dialog(ui, gift, &purchase, refresh.clone()));
    card
}

/// The gift dialog: what you give, who gets it (a friend or any Minecraft name), and one button.
fn gift_dialog(ui: &mut Ui, gift: NodeId, purchase: &Purchase, refresh: Rc<dyn Fn(&mut Ui)>) {
    let item = purchase.item_id.clone();
    let price = purchase.price;

    let picture = view::item_art(ui, &item, 96.0);
    let title = parts::heading(ui, &view::item_name(&item));
    ui.set_wrap_text(title, true);
    let cost = tiles::price(ui, price, None, 18.0);
    let coins = i64::from(app().net.store.balance());
    let have = widgets::label(ui, &if coins >= 0 { format!("You have {}", tiles::format(coins)) } else { String::new() }, &["gift-have"]);
    let facts = ui.vbox(6.0, &[title, cost, have]);
    ui.set_alignment(facts, Pos::CenterLeft);
    ui.set_hgrow(facts, Priority::Always);
    let preview = ui.hbox(16.0, picture.as_slice());
    ui.add(preview, facts);
    ui.set_alignment(preview, Pos::CenterLeft);
    ui.add_class(preview, "gift-preview");

    let to = widgets::label(ui, "Who is it for?", &["gift-label"]);
    let name = parts::field(ui, "", "Minecraft name");
    let who = ui.vbox(8.0, &[to, name]);

    // friends as one click picks, the ones online first
    let mut friends = app().net.social.snapshot().map(|s| s.friends).unwrap_or_default();
    friends.sort_by_key(|f| (!f.online, f.username.to_lowercase()));
    let chips = ui.flow(6.0, 6.0, &[]);
    let picks: Rc<RefCell<Vec<(NodeId, String)>>> = Rc::default();
    for friend in friends.iter().take(8) {
        let head = widgets::head(ui, &friend.uuid, &friend.username, 20.0);
        let chip = widgets::button(ui, &friend.username, &["gift-friend"]);
        ui.set_graphic(chip, Some(head));
        ui.set_graphic_text_gap(chip, 8.0);
        let username = friend.username.clone();
        ui.on_action(chip, move |ui, _| ui.set_text(name, &username));
        picks.borrow_mut().push((chip, friend.username.clone()));
        ui.add(chips, chip);
    }
    if !friends.is_empty() {
        ui.add(who, chips);
    }

    let error = widgets::label(ui, "", &["gift-error"]);
    ui.set_wrap_text(error, true);
    ui.set_shown(error, false);
    let send = parts::button_icon(ui, "gift", "Send gift", Kind::Primary, |_| {});
    ui.set_max_width(send, MAX);
    ui.set_min_height(send, 44.0);
    ui.set_pref_height(send, 44.0);
    ui.set_max_height(send, 44.0);
    ui.set_disable(send, true);
    ui.listen(name, Prop::Text, move |ui, f| {
        let typed = ui.get_text(f).trim().to_string();
        ui.set_disable(send, typed.is_empty());
        for (chip, username) in picks.borrow().iter() {
            ui.toggle_class(*chip, "gift-friend-on", username.eq_ignore_ascii_case(&typed));
        }
    });
    let body = ui.vbox(18.0, &[preview, who, error, send]);
    let sheet = parts::dialog(ui, "Send a gift", body, 440.0);

    let send_gift: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui: &mut Ui| {
        let to = ui.get_text(name).trim().to_string();
        if to.is_empty() || ui.is_disabled(send) {
            return;
        }
        ui.set_disable(send, true);
        ui.set_text(send, "Sending");
        ui.set_shown(error, false);
        let (sheet, refresh) = (sheet.clone(), refresh.clone());
        let done = move |ui: &mut Ui, failed: Option<String>, to: String| {
            if !ui.exists(body) {
                return;
            }
            match failed {
                None => {
                    gift_sent(ui, body, &sheet, &to);
                    toasts::show(ui, gift, "gift", "#F7C04A", &format!("Gift sent to {to}"));
                    refresh(ui);
                }
                Some(message) => {
                    ui.set_text(error, &message);
                    ui.set_shown(error, true);
                    ui.set_text(send, "Send gift");
                    ui.set_disable(send, false);
                }
            }
        };
        // a screenshot tour only plays the answer: no gift is ever sent from it
        if crate::screens::home_player::tour_skin().is_some() {
            return done(ui, None, to);
        }
        let (store, item, who) = (app().net.store.clone(), item.clone(), to.clone());
        widgets::background(ui, move || store.gift(&item, &who, None).err().map(|e| e.to_string()), move |ui, failed| done(ui, failed, to));
    });
    let s = send_gift.clone();
    ui.on_action(send, move |ui, _| s(ui));
    ui.on_action(name, move |ui, _| send_gift(ui));
    ui.request_focus(name);
}

/// The dialog's last moment: the present pops up, then it closes by itself.
fn gift_sent(ui: &mut Ui, body: NodeId, sheet: &parts::Sheet, to: &str) {
    let glyph = icons::icon(ui, "gift", 56.0, Rgba::web("#F7C04A"));
    let chip = ui.stack(&[glyph]);
    ui.add_class(chip, "gift-done-chip");
    widgets::fixed(ui, chip, 112.0, 112.0);
    let title = parts::heading(ui, "Gift sent");
    let line = widgets::label(ui, &format!("{to} gets it in their Locker."), &["gift-label"]);
    let done = ui.vbox(12.0, &[chip, title, line]);
    ui.set_alignment(done, Pos::Center);
    ui.set_padding(done, (12.0, 0.0, 20.0, 0.0));
    ui.set_min_height(done, ui.height(body));
    ui.rebuild(body, &[done]);
    ui.set_scale(chip, 0.4);
    let pop = ui.scale_transition(420.0, chip, (None, None), (Some(1.0), Some(1.0)));
    ui.set_interpolator(pop, Interpolator::Spline(0.2, 1.6, 0.4, 1.0));
    let fade = ui.fade(260.0, done, Some(0.0), Some(1.0));
    let both = ui.parallel(vec![pop, fade]);
    ui.play(both);
    let sheet = sheet.clone();
    widgets::later(ui, 1800.0, move |ui| sheet.close(ui));
}

/// A detail page replaces the content; Store stays lit. `rebuild` shows it again.
fn present(app_: &Rc<App>, ui: &mut Ui, page: NodeId, rebuild: Rc<dyn Fn(&mut Ui)>) {
    app_.set_current_page_with(rebuild);
    app_.set_content(ui, page);
    app_.set_active_page(ui, "store");
}

fn price_of(item_id: &str, fallback: i32) -> i64 {
    i64::from(app().net.store.price(item_id, fallback))
}

// ---- cloak ----

/// `StorePurchase.buy` imports the cape under a fresh library id: equipping looks that entry up by name.
fn library_id_for(item: &StoreItem) -> Option<String> {
    cape_library::list_all(&app().env).into_iter().filter(|e| e.animated && e.name == item.name).last().map(|e| e.id)
}

pub fn show_cape(app_: &Rc<App>, ui: &mut Ui, item: &StoreItem) {
    if went_to_store(app_, ui, &item.id) {
        return;
    }
    let price = price_of(&item.id, item.price_coins);
    let (owned, equipped, equip) = (item.clone(), item.clone(), item.clone());
    let buy = item.clone();
    let purchase = Purchase {
        item_id: item.id.clone(),
        price,
        owned: Rc::new(move || store_items::owns(&owned.id)),
        equipped: Rc::new(move || library_id_for(&equipped).is_some_and(|id| cape_library::equipped_cape_id(&app().env).as_deref() == Some(&id))),
        equip: Rc::new(move || {
            if let Some(id) = library_id_for(&equip) {
                let _ = cape_library::equip(&app().env, &id);
            }
        }),
        unequip: Rc::new(|| {
            let _ = cape_library::unequip(&app().env);
        }),
        buy: Rc::new(move || {
            let (env, item) = (app().env.clone(), buy.clone());
            Box::new(move || store_items::buy(&env, &item))
        }),
        noun: "cape",
        giftable: item.in_store,
    };
    if stage::world() {
        let look = stage::Look { cloak: Some(stage::Cloak::Item(item.clone())), wings: None, back: true, ..stage::Look::equipped() };
        let info = Info { crumb: "Animated cloak", title: &item.name, description: &item.description, bullets: &["Real cloth physics in game", "Seen by every Velo Client player", "Works with elytra and wings"], extra: None, controls: None };
        world_item(ui, info, purchase, look);
        return;
    }
    let stage = ui.stack(&[]);
    ui.set_min_size(stage, 320.0, 400.0);
    let session = app_.session();
    if session.is_none() {
        let sign_in = widgets::label(ui, "Sign in to preview this on your own skin", &["t-muted"]);
        ui.add(stage, sign_in);
    } else {
        let spin = kit::spinner(ui, 34.0);
        ui.add(stage, spin);
    }
    // the skin and the cape's frames load off the UI thread; the page is already up
    #[derive(Default)]
    struct Loaded {
        frames: Option<cosmetic_ui::Frames>,
        skin: Option<Option<velo_net::auth::skin::SkinData>>,
    }
    let loaded: Rc<RefCell<Loaded>> = Rc::default();
    let key = format!("store:{}", item.id);
    let build: Rc<dyn Fn(&mut Ui)> = {
        let loaded = loaded.clone();
        Rc::new(move |ui| {
            if !ui.exists(stage) {
                return;
            }
            let (frames, skin) = {
                let l = loaded.borrow();
                match (&l.frames, &l.skin) {
                    (Some(f), Some(s)) => (f.clone(), s.clone()),
                    _ => return,
                }
            };
            let cape = (!frames.is_empty()).then(|| frames.as_slice());
            let viewer = skin.and_then(|s| skin3d::create_showcase(ui, &s.png_bytes, s.slim, cape));
            match viewer {
                Some(v) => ui.rebuild(stage, &[v]),
                None if !frames.is_empty() => {
                    let view = ui.image_view(cosmetic_ui::thumbnail(&key, &frames, 300.0, 340.0));
                    ui.rebuild(stage, &[view]);
                }
                None => ui.rebuild(stage, &[]),
            }
        })
    };
    let (l, b) = (loaded.clone(), build.clone());
    cosmetic_ui::item_viewer_frames_async(ui, item, move |ui, f| {
        l.borrow_mut().frames = Some(f);
        b(ui);
    });
    let (l, b) = (loaded.clone(), build.clone());
    cosmetic_ui::skin(ui, session.clone(), move |ui, data| {
        l.borrow_mut().skin = Some(data);
        b(ui);
    });

    let page = item_page(
        ui,
        PageSpec {
            stage,
            stage_bottom: None,
            hint: session.is_some().then_some("Drag to rotate  \u{b7}  scroll to zoom"),
            accent: "#5aa9ff",
            breadcrumb: "Cloaks",
            rarity: Rarity::of(&item.id, price),
            title: &item.name,
            description: &item.description,
            bullets: vec!["Animated, with real cloth physics in-game".into(), "Seen by every Velo Client player".into(), "Works with elytra and wings".into()],
            extra: None,
        },
        purchase,
    );
    let again = item.clone();
    present(app_, ui, page, Rc::new(move |ui| show_cape(&app(), ui, &again)));
}

// ---- wings ----

const MOTIONS: [&str; 6] = ["Idle", "Walk", "Fly", "Glide", "Sneak", "Swim"];
/// The buy button with the three round ones beside it; the row of poses under it is as wide.
const CARD_WIDTH: f64 = 346.0;
const MOTION_VALUES: [Motion; 6] = [Motion::Idle, Motion::Walk, Motion::Fly, Motion::Glide, Motion::Sneak, Motion::Swim];

pub fn show_wings(app_: &Rc<App>, ui: &mut Ui, kind: &wings::WingType) {
    if went_to_store(app_, ui, &kind.item_id()) {
        return;
    }
    let id = kind.item_id();
    let price = price_of(&id, kind.price);
    let env = app_.env.clone();
    let crumb = format!("Wings{}", wings::collection(&env, &kind.collection).map(|c| format!("  \u{b7}  {}", c.name)).unwrap_or_default());
    let feel = match kind.style.as_str() {
        "bat" => "Leathery, snappy wingbeats",
        "crystal" => "Stiff, slow and heavy wingbeats",
        "tentacle" => "Writhing tentacles that curl and whip one by one",
        _ => "Soft, flowing feathers",
    };
    let (owned, equipped, equip) = (id.clone(), kind.id.clone(), kind.id.clone());
    let purchase = Purchase {
        item_id: id.clone(),
        price,
        owned: Rc::new(move || store_items::owns(&owned)),
        equipped: Rc::new(move || wings::equipped(&app().env).as_deref() == Some(equipped.as_str())),
        equip: Rc::new(move || {
            let _ = wings::equip(&app().env, Some(&equip));
        }),
        unequip: Rc::new(|| {
            let _ = wings::equip(&app().env, None);
        }),
        buy: buy_item(id.clone()),
        noun: "wings",
        giftable: kind.in_store,
    };
    if stage::world() {
        let look = stage::Look { wings: Some(kind.id.clone()), cloak: None, motion: Some(Motion::Idle), back: true, ..stage::Look::equipped() };
        let ids: Vec<String> = (0..MOTIONS.len()).map(|i| i.to_string()).collect();
        let items: Vec<(&str, &str)> = ids.iter().map(String::as_str).zip(MOTIONS).collect();
        let chips = parts::segmented(ui, &items, "0", |_, id| {
            if let (Ok(i), Some(model)) = (id.parse::<usize>(), stage::wings()) {
                model.motion(MOTION_VALUES[i]);
            }
        });
        for item in ui.children(chips) {
            // each keeps its word whole and takes a share of what is left (the gliding pill is not one of them)
            if ui.is_managed(item) {
                ui.set_max_width(item, MAX);
                ui.set_hgrow(item, Priority::Always);
            }
        }
        ui.set_pref_width(chips, CARD_WIDTH);
        ui.set_max_width(chips, CARD_WIDTH);
        let info = Info { crumb: &crumb, title: &kind.name, description: &kind.description, bullets: &[feel, "Seen by every Velo Client player", "Size, height, spread and flap speed adjustable in game"], extra: None, controls: Some(chips) };
        world_item(ui, info, purchase, look);
        return;
    }
    let stage = ui.stack(&[]);
    ui.set_min_size(stage, 320.0, 380.0);
    let still = art::wing_image_view(ui, &kind.id, 360.0);
    ui.add(stage, still);
    let model: Rc<RefCell<Option<Wings3D>>> = Rc::default();
    {
        let (id, model, env) = (kind.id.clone(), model.clone(), app_.env.clone());
        cosmetic_ui::skin(ui, app_.session(), move |ui, skin| {
            let Some(skin) = skin.filter(|_| ui.exists(stage)) else { return };
            let viewer = skin3d::create_wings_showcase(ui, &env, &skin.png_bytes, skin.slim, move |ui, w| {
                w.motion(Motion::Fly);
                w.show(ui, Some(&id));
                *model.borrow_mut() = Some(w);
            });
            if let Some(viewer) = viewer {
                ui.rebuild(stage, &[viewer]);
            }
        });
    }
    let motions = ui.hbox(2.0, &[]);
    ui.add_class(motions, "segment-bar");
    ui.set_alignment(motions, Pos::Center);
    ui.set_max_width(motions, USE_PREF_SIZE);
    let chips: Rc<RefCell<Vec<NodeId>>> = Rc::default();
    for (i, motion) in MOTIONS.into_iter().enumerate() {
        let chip = ui.button(motion);
        ui.set_classes(chip, &["button", "segmented-button"]);
        if i == 2 {
            ui.add_class(chip, "segmented-button-active");
        }
        let (all, model) = (chips.clone(), model.clone());
        ui.on_action(chip, move |ui, _| {
            for other in all.borrow().iter() {
                ui.remove_class(*other, "segmented-button-active");
            }
            ui.add_class(chip, "segmented-button-active");
            if let Some(w) = model.borrow().as_ref() {
                w.motion(MOTION_VALUES[i]);
            }
        });
        chips.borrow_mut().push(chip);
        ui.add(motions, chip);
    }
    let page = item_page(
        ui,
        PageSpec {
            stage,
            stage_bottom: Some(motions),
            hint: Some(if app_.session().is_none() { "Sign in to see them on your own skin" } else { "Drag to rotate  \u{b7}  scroll to zoom" }),
            accent: &kind.accent,
            breadcrumb: &crumb,
            rarity: Rarity::of(&id, price),
            title: &kind.name,
            description: &kind.description,
            bullets: vec![format!("{feel}, animated with how you move"), "Seen by every Velo Client player".into(), "Size, height, spread and flap speed adjustable in-game".into()],
            extra: None,
        },
        purchase,
    );
    let again = kind.clone();
    present(app_, ui, page, Rc::new(move |ui| show_wings(&app(), ui, &again)));
}

// ---- emote ----

/// `EmoteDetailView.stage`: your skin doing the emote in 3D (the canvas figure until it is in, or signed out).
pub fn emote_stage(ui: &mut Ui, session: Option<velo_net::auth::session::MinecraftSession>, kind: &emotes::EmoteType, w: f64, h: f64) -> NodeId {
    let stage = kit::stage(ui, w, h);
    ui.add_class(stage, "showcase-stage");
    let figure = art::emote_art(ui, kind, w - 40.0, h - 40.0);
    ui.add(stage, figure);
    let animation: std::sync::Arc<std::sync::Mutex<Option<std::sync::Arc<emotes::Animation>>>> = std::sync::Arc::new(std::sync::Mutex::new(emotes::ready(kind)));
    let slot = animation.clone();
    emotes::load(&app().env, kind, move |a| {
        *slot.lock().unwrap_or_else(|e| e.into_inner()) = Some(a);
    });
    cosmetic_ui::skin(ui, session, move |ui, skin| {
        let Some(skin) = skin.filter(|_| ui.exists(stage)) else { return };
        let viewer = skin3d::create_emote_viewer(ui, &skin.png_bytes, skin.slim, move || animation.lock().unwrap_or_else(|e| e.into_inner()).clone());
        if let Some(viewer) = viewer {
            ui.run_later(move |ui| {
                if ui.exists(stage) {
                    ui.rebuild(stage, &[viewer]);
                }
            });
        }
    });
    stage
}

fn bare_stage(ui: &mut Ui, stage: NodeId) {
    ui.remove_class(stage, "cape-stage");
    ui.remove_class(stage, "showcase-stage");
    ui.set_style(stage, "-fx-background-color: transparent; -fx-border-color: transparent;");
}

pub fn show_emote(app_: &Rc<App>, ui: &mut Ui, kind: &emotes::EmoteType) {
    if went_to_store(app_, ui, &kind.item_id()) {
        return;
    }
    let id = kind.item_id();
    let price = price_of(&id, kind.price);
    let (owned, equipped, equip, unequip) = (kind.id.clone(), kind.id.clone(), kind.id.clone(), kind.id.clone());
    let buy_id = (kind.item_id(), kind.id.clone());
    let purchase = Purchase {
        item_id: id.clone(),
        price,
        owned: Rc::new(move || emotes::owns(&owned)),
        equipped: Rc::new(move || emotes::slot_of(&app().env, &equipped).is_some()),
        equip: Rc::new(move || {
            let _ = emotes::place_on_wheel(&app().env, &equip);
        }),
        unequip: Rc::new(move || {
            let env = app().env.clone();
            if let Some(slot) = emotes::slot_of(&env, &unequip) {
                let _ = emotes::set_slot(&env, slot, None);
            }
        }),
        buy: Rc::new(move || {
            let (store, env, (item, id)) = (app().net.store.clone(), app().env.clone(), buy_id.clone());
            Box::new(move || match store.buy(&item) {
                Ok(_) => {
                    let _ = emotes::place_on_wheel(&env, &id);
                    None
                }
                Err(e) => Some(e.to_string()),
            })
        }),
        noun: "emote",
        giftable: kind.in_store,
    };
    if stage::world() {
        let look = stage::Look { emote: Some(kind.id.clone()), ..stage::Look::equipped() };
        let emote = kind.id.clone();
        let again = parts::button_small(ui, "Play again", parts::Kind::Plain, move |ui| {
            if let Some(holder) = view::holder() {
                stage::play_emote(ui, holder, &emote);
            }
        });
        let info = Info { crumb: "Emote, hold B in game", title: &kind.name, description: &kind.description, bullets: &["Its own particles and sounds", "Seen by every Velo Client player"], extra: None, controls: Some(again) };
        world_item(ui, info, purchase, look);
        return;
    }
    let session = app_.session();
    let stage = emote_stage(ui, session.clone(), kind, 420.0, 480.0);
    bare_stage(ui, stage);
    let page = item_page(
        ui,
        PageSpec {
            stage,
            stage_bottom: None,
            hint: Some(if session.is_none() { "Sign in to see it on your own skin" } else { "Drag to rotate  \u{b7}  scroll to zoom" }),
            accent: &kind.accent,
            breadcrumb: "Emotes",
            rarity: Rarity::of(&id, price),
            title: &kind.name,
            description: &kind.description,
            bullets: vec!["Hold B in game for your emote wheel".into(), "Its own particles and sounds".into(), "Seen by every Velo Client player".into()],
            extra: None,
        },
        purchase,
    );
    let again = kind.clone();
    present(app_, ui, page, Rc::new(move |ui| show_emote(&app(), ui, &again)));
}

// ---- pet ----

pub fn show_pet(app_: &Rc<App>, ui: &mut Ui, pet: &StorePet) {
    if went_to_store(app_, ui, &pet.item_id) {
        return;
    }
    let id = pet.pet.id;
    let price = price_of(&pet.item_id, pet.price);
    let purchase = Purchase {
        item_id: pet.item_id.clone(),
        price,
        owned: Rc::new(move || pets::owns(id)),
        equipped: Rc::new(move || pets::equipped(&app().env).as_deref() == Some(id)),
        equip: Rc::new(move || pets::equip(&app().env, Some(id))),
        unequip: Rc::new(|| pets::equip(&app().env, None)),
        buy: buy_item(pet.item_id.clone()),
        noun: "pet",
        giftable: pet.in_store,
    };
    if stage::world() {
        let look = stage::Look { pet: Some(Some(id.to_string())), ..stage::Look::equipped() };
        let info = Info { crumb: "Pet, walks with you", title: pet.pet.name, description: &pet.description, bullets: &["Does tricks when you stand still", "Rides on your shoulder, celebrates your kills", "Every Velo player around you sees it"], extra: None, controls: None };
        world_item(ui, info, purchase, look);
        return;
    }
    let stage = kit::stage(ui, 420.0, 480.0);
    let sheet = art::PetSheet::new(ui, pet, 400.0, true).with_hd(pet.sheet_hd_sha.clone());
    let turning = ui.stack(&[sheet.view]);
    sheet.turnable(ui, turning);
    let preview = art::pet_preview(ui, pet.pet.id, 400.0, turning);
    ui.add(stage, preview);
    let page = item_page(
        ui,
        PageSpec {
            stage,
            stage_bottom: None,
            hint: Some("Drag to turn"),
            accent: pet.pet.accent,
            breadcrumb: "Pets",
            rarity: Rarity::of(&pet.item_id, price),
            title: pet.pet.name,
            description: &pet.description,
            bullets: vec![
                "Walks and flies with you, does tricks when you stand still".into(),
                "Rides on your shoulder, celebrates your kills".into(),
                "Every Velo player around you sees it".into(),
            ],
            extra: None,
        },
        purchase,
    );
    let again = pet.clone();
    present(app_, ui, page, Rc::new(move |ui| show_pet(&app(), ui, &again)));
}

// ---- shield ----

pub fn show_shield(app_: &Rc<App>, ui: &mut Ui, kind: &shields::ShieldType) {
    if went_to_store(app_, ui, &kind.item_id()) {
        return;
    }
    let id = kind.id.clone();
    let item_id = kind.item_id();
    let price = price_of(&item_id, kind.price);
    let (a, b, c) = (id.clone(), id.clone(), id.clone());
    let purchase = Purchase {
        item_id: item_id.clone(),
        price,
        owned: Rc::new(move || shields::owns(&a)),
        equipped: Rc::new(move || shields::equipped(&app().env).as_deref() == Some(b.as_str())),
        equip: Rc::new(move || {
            let _ = shields::equip(&app().env, Some(&c));
        }),
        unequip: Rc::new(|| {
            let _ = shields::equip(&app().env, None);
        }),
        buy: buy_item(item_id.clone()),
        noun: "shield",
        giftable: kind.in_store,
    };
    if stage::world() {
        let look = stage::Look { shield: Some(id.clone()), ..stage::Look::equipped() };
        let info = Info { crumb: "Shield", title: &kind.name, description: &kind.description, bullets: &["On the shield in your hand, first and third person", "Every Velo player around you sees it"], extra: None, controls: None };
        world_item(ui, info, purchase, look);
        return;
    }
    let stage = kit::stage(ui, 420.0, 480.0);
    let viewer = art::shield_viewer(ui, kind, 400.0, 440.0);
    ui.add(stage, viewer);
    let animated = kind.model.as_ref().is_some_and(|m| m.frames > 1) && kind.files.contains_key("glow");
    let page = item_page(
        ui,
        PageSpec {
            stage,
            stage_bottom: None,
            hint: Some("Drag to turn"),
            accent: &kind.accent,
            breadcrumb: "Shields",
            rarity: Rarity::of(&item_id, price),
            title: &kind.name,
            description: &kind.description,
            bullets: vec![
                "A skin for the shield in your hand - held, blocking, first and third person".into(),
                if animated { "Front and back are both designed, with an animated glow".into() } else { "Front and back are both designed".into() },
                "Every Velo player around you sees it".into(),
            ],
            extra: None,
        },
        purchase,
    );
    let again = kind.clone();
    present(app_, ui, page, Rc::new(move |ui| show_shield(&app(), ui, &again)));
}

// ---- aura ----

/// `AuraDetailView.stage`: your skin in 3D with the aura around it (the card version until it is in, or signed out).
pub fn aura_stage(ui: &mut Ui, session: Option<velo_net::auth::session::MinecraftSession>, id: &str, live: Rc<Cell<fx_colors::Settings>>, w: f64, h: f64) -> NodeId {
    let env = app().env.clone();
    let stage = kit::stage(ui, w, h);
    ui.add_class(stage, "showcase-stage");
    if let Some(kind) = velo_ui::effects::aura::kind(id) {
        let settings = live.clone();
        let card = aura_fx::card(ui, &env, kind, move || settings.get(), w - 20.0, h - 20.0);
        ui.add(stage, card);
    }
    let id = id.to_string();
    cosmetic_ui::skin(ui, session, move |ui, skin| {
        let Some(skin) = skin.filter(|_| ui.exists(stage)) else { return };
        if let Some(viewer) = skin3d::create_showcase(ui, &skin.png_bytes, skin.slim, None) {
            let env = app().env.clone();
            aura_fx::attach(ui, &env, viewer, move || aura_fx::Shown { id: Some(id.clone()), settings: live.get() });
            ui.rebuild(stage, &[viewer]);
        }
    });
    stage
}

fn argb_of(rgb: i32) -> String {
    format!("#{:06x}", rgb & 0xFF_FFFF)
}

/// The swatch row: own colours, the palette, rainbow, then any colour from the picker.
fn colour_swatches(ui: &mut Ui, own: i32, current: i32, set: Rc<dyn Fn(i32)>) -> NodeId {
    let swatches = ui.hbox(6.0, &[]);
    let cells: Rc<RefCell<Vec<NodeId>>> = Rc::default();
    let chosen = Rc::new(Cell::new(current));
    let fills: Vec<String> = (0..=fx_colors::RAINBOW)
        .map(|i| {
            if i == fx_colors::RAINBOW {
                "linear-gradient(to right, #ff4d4d, #ffd84d, #3ff0ff, #a65cff)".to_string()
            } else {
                argb_of(if i == 0 { own } else { fx_colors::PALETTE[i as usize - 1] })
            }
        })
        .collect();
    let mark: Rc<dyn Fn(&mut Ui)> = {
        let (cells, chosen, fills) = (cells.clone(), chosen.clone(), fills.clone());
        Rc::new(move |ui| {
            for (i, cell) in cells.borrow().iter().enumerate() {
                let border = if i as i32 == chosen.get() { "white" } else { "transparent" };
                ui.set_style(
                    *cell,
                    &format!("-fx-background-color: {}; -fx-background-radius: 6; -fx-border-radius: 6; -fx-border-width: 2; -fx-cursor: hand;-fx-border-color: {border};", fills[i]),
                );
            }
        })
    };
    for i in 0..=fx_colors::RAINBOW {
        let cell = ui.region();
        widgets::fixed(ui, cell, 22.0, 22.0);
        let tip = if i == 0 {
            "Its own colours"
        } else if i == fx_colors::RAINBOW {
            "Rainbow"
        } else {
            fx_colors::PALETTE_NAMES[i as usize - 1]
        };
        widgets::tooltip(ui, cell, tip);
        let (chosen, set, mark) = (chosen.clone(), set.clone(), mark.clone());
        ui.on_mouse_clicked(cell, move |ui, _| {
            chosen.set(i);
            set(i);
            mark(ui);
        });
        cells.borrow_mut().push(cell);
        ui.add(swatches, cell);
    }
    // any colour: the picker after the swatches (stored as custom(rgb) - other Velo players see it too)
    let start = if fx_colors::is_custom(current) { widgets::argb(current | 0xFF00_0000u32 as i32) } else { Rgba::WHITE };
    let picker = velo_color_picker::build(ui, start);
    ui.add_class(picker, "button");
    ui.set_pref_width(picker, 110.0);
    widgets::tooltip(ui, picker, "Any colour");
    let m = mark.clone();
    velo_color_picker::set_on_commit(ui, picker, move |ui, c| {
        let [r, g, b, _] = c.bytes();
        let code = fx_colors::custom(i32::from(r) << 16 | i32::from(g) << 8 | i32::from(b));
        chosen.set(code);
        set(code);
        m(ui);
    });
    ui.add(swatches, picker);
    ui.set_alignment(swatches, Pos::CenterLeft);
    mark(ui);
    swatches
}

/// `AuraDetailView.settingsPanel`: size / speed / density sliders and the colour swatches for one aura.
pub fn aura_settings_panel(ui: &mut Ui, id: &str, live: Rc<dyn Fn(fx_colors::Settings)>) -> NodeId {
    let current = Rc::new(Cell::new(auras::settings(&app().env, id)));
    let boxed = ui.vbox(6.0, &[]);
    let title = widgets::label(ui, "How you wear it", &["t-heading"]);
    ui.add(boxed, title);
    let rows: [(&str, f64, f64); 3] = [("Size", 0.5, 1.6), ("Speed", 0.25, 2.5), ("Density", 0.25, 2.0)];
    let id = id.to_string();
    for (field, (name, min, max)) in rows.into_iter().enumerate() {
        let s = current.get();
        let value = f64::from(match field {
            0 => s.size,
            1 => s.speed,
            _ => s.density,
        });
        let slider = ui.slider(min, max, value);
        ui.set_max_width(slider, MAX);
        let label = widgets::label(ui, "", &["page-subtitle"]);
        let text = move |ui: &mut Ui| {
            let percent = (ui.slider_value(slider) * 100.0).round() as i64;
            ui.set_text(label, &format!("{name}  {percent}%"));
        };
        text(ui);
        let (cur, live2) = (current.clone(), live.clone());
        ui.listen(slider, Prop::Value, move |ui, sl| {
            text(ui);
            let s = cur.get();
            let v = ui.slider_value(sl) as f32;
            let next = fx_colors::Settings::new(
                if field == 0 { v } else { s.size },
                if field == 1 { v } else { s.speed },
                if field == 2 { v } else { s.density },
                s.color,
            );
            cur.set(next);
            live2(next);
        });
        let (cur, id2) = (current.clone(), id.clone());
        ui.on_mouse_released(slider, move |_, _| {
            let _ = auras::set_settings(&app().env, &id2, Some(cur.get()));
        });
        let (cur, id2) = (current.clone(), id.clone());
        ui.on_key_released(slider, move |_, _| {
            let _ = auras::set_settings(&app().env, &id2, Some(cur.get()));
        });
        ui.add_all(boxed, &[label, slider]);
    }
    let colour_label = widgets::label(ui, "Colour", &["page-subtitle"]);
    let own = fx_colors::aura_accent(&id, &fx_colors::Settings::default()).unwrap_or(0xFFFFFF);
    let (cur, live2, id2) = (current.clone(), live.clone(), id.clone());
    let swatches = colour_swatches(
        ui,
        own,
        current.get().color,
        Rc::new(move |color| {
            let s = cur.get();
            let next = fx_colors::Settings::new(s.size, s.speed, s.density, color);
            cur.set(next);
            live2(next);
            let _ = auras::set_settings(&app().env, &id2, Some(next));
        }),
    );
    let note = widgets::label(ui, "Changes show in the game right away - other Velo players see your colour too.", &["stage-hint"]);
    ui.set_wrap_text(note, true);
    ui.add_all(boxed, &[colour_label, swatches, note]);
    boxed
}

pub fn show_aura(app_: &Rc<App>, ui: &mut Ui, kind: &auras::AuraType) {
    if went_to_store(app_, ui, &kind.item_id()) {
        return;
    }
    let id = kind.item_id();
    let price = price_of(&id, kind.price);
    let (owned, equipped, equip) = (kind.id.clone(), kind.id.clone(), kind.id.clone());
    let purchase = Purchase {
        item_id: id.clone(),
        price,
        owned: Rc::new(move || auras::owns(&owned)),
        equipped: Rc::new(move || auras::equipped(&app().env).as_deref() == Some(equipped.as_str())),
        equip: Rc::new(move || {
            let _ = auras::equip(&app().env, Some(&equip));
        }),
        unequip: Rc::new(|| {
            let _ = auras::equip(&app().env, None);
        }),
        buy: buy_item(id.clone()),
        noun: "aura",
        giftable: kind.in_store,
    };
    if stage::world() {
        let settings = auras::settings(&app_.env, &kind.id);
        let look = stage::Look { aura: Some(kind.id.clone()), aura_settings: Some(settings), ..stage::Look::equipped() };
        let panel = aura_settings_panel(ui, &kind.id, Rc::new(|s| stage::aura_live().set(s)));
        let info = Info { crumb: "Aura, stays around you", title: &kind.name, description: &kind.description, bullets: &["Seen by every Velo Client player"], extra: Some(panel), controls: None };
        world_item(ui, info, purchase, look);
        return;
    }
    let session = app_.session();
    let live = Rc::new(Cell::new(auras::settings(&app_.env, &kind.id)));
    let stage = aura_stage(ui, session.clone(), &kind.id, live.clone(), 420.0, 480.0);
    bare_stage(ui, stage);
    let settings = aura_settings_panel(ui, &kind.id, Rc::new(move |s| live.set(s)));
    let page = item_page(
        ui,
        PageSpec {
            stage,
            stage_bottom: None,
            hint: Some(if session.is_none() { "Sign in to see it on your own skin" } else { "Drag to rotate  \u{b7}  scroll to zoom" }),
            accent: &kind.accent,
            breadcrumb: "Auras",
            rarity: Rarity::of(&id, price),
            title: &kind.name,
            description: &kind.description,
            bullets: vec!["Seen by every Velo Client player".into(), "Your colour, size, speed and density".into()],
            extra: Some(settings),
        },
        purchase,
    );
    let again = kind.clone();
    present(app_, ui, page, Rc::new(move |ui| show_aura(&app(), ui, &again)));
}

// ---- kill effect ----

/// The kill effects' volume, in the game and here.
pub fn kill_fx_volume(ui: &mut Ui) -> NodeId {
    let label = widgets::label(ui, "", &["page-subtitle"]);
    let slider = ui.slider(0.0, 1.5, f64::from(kill_fx::volume(&app().env)));
    ui.set_max_width(slider, MAX);
    let text = move |ui: &mut Ui| {
        let percent = (ui.slider_value(slider) * 100.0).round() as i64;
        ui.set_text(label, &format!("Volume  {percent}%"));
    };
    text(ui);
    ui.listen(slider, Prop::Value, move |ui, _| text(ui));
    let save = move |ui: &mut Ui| {
        let _ = kill_fx::set_volume(&app().env, ui.slider_value(slider) as f32);
    };
    ui.on_mouse_released(slider, move |ui, _| save(ui));
    ui.on_key_released(slider, move |ui, _| save(ui));
    ui.vbox(4.0, &[label, slider])
}

pub fn kill_fx_colours(ui: &mut Ui, kind: &kill_fx::KillFxType, live: Rc<dyn Fn(fx_colors::Settings)>) -> NodeId {
    let title = widgets::label(ui, "Colour", &["t-heading"]);
    let own = fx_colors::kill_fx_accent(&kind.id, &fx_colors::Settings::default()).unwrap_or(0xFFFFFF);
    let id = kind.id.clone();
    let swatches = colour_swatches(
        ui,
        own,
        kill_fx::color(&app().env, &kind.id),
        Rc::new(move |color| {
            let _ = kill_fx::set_color(&app().env, &id, color);
            live(kill_fx::settings(&app().env, &id));
        }),
    );
    let note = widgets::label(ui, "Saved for the game - it picks it up the next time it starts.", &["stage-hint"]);
    ui.set_wrap_text(note, true);
    ui.vbox(6.0, &[title, swatches, note])
}

pub fn show_kill_fx(app_: &Rc<App>, ui: &mut Ui, kind: &kill_fx::KillFxType) {
    if went_to_store(app_, ui, &kind.item_id()) {
        return;
    }
    let id = kind.item_id();
    let price = price_of(&id, kind.price);
    let (owned, equipped, equip) = (kind.id.clone(), kind.id.clone(), kind.id.clone());
    let purchase = Purchase {
        item_id: id.clone(),
        price,
        owned: Rc::new(move || kill_fx::owns(&owned)),
        equipped: Rc::new(move || kill_fx::equipped(&app().env).as_deref() == Some(equipped.as_str())),
        equip: Rc::new(move || {
            let _ = kill_fx::equip(&app().env, Some(&equip));
        }),
        unequip: Rc::new(|| {
            let _ = kill_fx::equip(&app().env, None);
        }),
        buy: buy_item(id.clone()),
        noun: "kill effect",
        giftable: kind.in_store,
    };
    if stage::world() {
        let current = Rc::new(Cell::new(kill_fx::settings(&app_.env, &kind.id)));
        let sound = Rc::new(Cell::new(false));
        let read = current.clone();
        let kill = stage::Kill { id: kind.id.clone(), settings: Rc::new(move || read.get()), sound: sound.clone() };
        let look = stage::Look { kill: Some(kill), ..stage::Look::equipped() };
        let again = kill_fx_replay(ui, move |ui| {
            sound.set(true);
            stage::replay_kill(ui);
        });
        let volume = kill_fx_volume(ui);
        let colours = kill_fx_colours(ui, kind, Rc::new(move |s| current.set(s)));
        let extra = ui.vbox(8.0, &[volume, colours]);
        let info = Info { crumb: "Plays where your kills fall", title: &kind.name, description: &kind.description, bullets: &["Custom particles and its own sound"], extra: Some(extra), controls: Some(again) };
        world_item(ui, info, purchase, look);
        return;
    }
    let stage = kit::stage(ui, 420.0, 480.0);
    ui.set_style(stage, "-fx-background-color: transparent; -fx-border-color: transparent;");
    let current = Rc::new(Cell::new(kill_fx::settings(&app_.env, &kind.id)));
    let sound = Rc::new(Cell::new(false));
    let mut card = None;
    if let Some(k) = velo_ui::effects::killfx::kind(&kind.id) {
        let settings = current.clone();
        let (pending, id) = (sound.clone(), kind.id.clone());
        let on_start = move |_: &mut Ui| {
            if pending.replace(false) {
                kill_fx_sound::play(&id);
            }
        };
        let node = aura_fx::kill_fx_card(ui, &app_.env, k, move || settings.get(), 420.0, 480.0, on_start, |_| kill_fx_sound::stop());
        ui.add(stage, node);
        card = Some(node);
    }
    let replay = kill_fx_replay(ui, move |ui| {
        // from the top, the sound starting with it
        sound.set(true);
        if let Some(card) = card {
            aura_fx::restart_kill_fx(ui, card);
        }
    });
    let volume = kill_fx_volume(ui);
    let colours = kill_fx_colours(ui, kind, Rc::new(move |s| current.set(s)));
    let extra = ui.vbox(8.0, &[replay, volume, colours]);
    let page = item_page(
        ui,
        PageSpec {
            stage,
            stage_bottom: None,
            hint: Some("Plays where your kills fall in game"),
            accent: &kind.accent,
            breadcrumb: "Kill Effects",
            rarity: Rarity::of(&id, price),
            title: &kind.name,
            description: &kind.description,
            bullets: vec!["Custom particles and its own sound".into(), "Your colour".into(), "Plays on your kills (Kill Effects module in game)".into()],
            extra: Some(extra),
        },
        purchase,
    );
    let again = kind.clone();
    present(app_, ui, page, Rc::new(move |ui| show_kill_fx(&app(), ui, &again)));
}

/// The "Play with sound" button: `again` starts the card over.
pub fn kill_fx_replay(ui: &mut Ui, again: impl Fn(&mut Ui) + 'static) -> NodeId {
    let replay = widgets::button(ui, "Play with sound", &["secondary-button"]);
    ui.on_action(replay, move |ui, _| {
        kill_fx_sound::stop();
        again(ui);
    });
    replay
}

// ---- bodywear ----

fn swatch(ui: &mut Ui, tip: &str) -> NodeId {
    let cell = ui.region();
    widgets::fixed(ui, cell, 22.0, 22.0);
    widgets::tooltip(ui, cell, tip);
    cell
}

/// The colour: its own, a quick pick or any colour from the picker (`WearTint` codes, the same as the game).
pub fn wear_colour(ui: &mut Ui, kind: &wear::WearType) -> NodeId {
    let label = widgets::label(ui, "Colour", &["t-heading"]);
    let name = widgets::label(ui, "", &["stage-hint"]);
    let swatches = ui.flow(6.0, 6.0, &[]);
    let picker = velo_color_picker::build(ui, Rgba::WHITE);
    ui.set_pref_width(picker, 120.0);
    let mut cells: Vec<(NodeId, i32, String)> = Vec::new();
    cells.push((swatch(ui, "Its own colours"), -1, "linear-gradient(to bottom, #8c8c94 50%, #d9d9de 50%)".into()));
    for (i, rgb) in wear_tint::PRESETS.into_iter().enumerate() {
        cells.push((swatch(ui, wear_tint::PRESET_NAMES[i]), rgb, argb_of(rgb)));
    }
    let cells = Rc::new(cells);
    let id = kind.id.clone();
    let mark: Rc<dyn Fn(&mut Ui)> = {
        let (cells, id) = (cells.clone(), id.clone());
        Rc::new(move |ui| {
            let rgb = wear_tint::rgb(wear::color(&app().env, &id));
            let words = if rgb < 0 { "Its own colours".to_string() } else { format!("#{rgb:06X}") };
            ui.set_text(name, &words);
            for (cell, value, fill) in cells.iter() {
                let border = if *value == rgb { "white" } else { "transparent" };
                ui.set_style(*cell, &format!("-fx-background-color: {fill}; -fx-background-radius: 6; -fx-border-radius: 6; -fx-border-width: 2; -fx-cursor: hand; -fx-border-color: {border};"));
            }
        })
    };
    let set: Rc<dyn Fn(&mut Ui, i32)> = {
        let (mark, id) = (mark.clone(), id.clone());
        Rc::new(move |ui, code| {
            let _ = wear::set_color(&app().env, &id, code);
            mark(ui);
        })
    };
    for (cell, value, _) in cells.iter() {
        let code = if *value < 0 { 0 } else { wear_tint::of_rgb(*value) };
        let set = set.clone();
        ui.on_mouse_clicked(*cell, move |ui, _| set(ui, code));
        ui.add(swatches, *cell);
    }
    let current = wear_tint::rgb(wear::color(&app().env, &kind.id));
    if current >= 0 {
        ui.set_color_value(picker, widgets::argb(current | 0xFF00_0000u32 as i32));
    }
    velo_color_picker::set_on_commit(ui, picker, move |ui, c| {
        let [r, g, b, _] = c.bytes();
        set(ui, wear_tint::of_rgb(i32::from(r) << 16 | i32::from(g) << 8 | i32::from(b)));
    });
    mark(ui);
    let note = widgets::label(ui, "Any colour from the picker works too. Saved for the game right away - you can pick it before buying.", &["stage-hint"]);
    ui.set_wrap_text(note, true);
    let head = ui.hbox(8.0, &[label, name]);
    ui.set_alignment(head, Pos::BaselineLeft);
    ui.vbox(8.0, &[head, swatches, picker, note])
}

fn placement_slider(ui: &mut Ui, title: &str, value: i32, into: NodeId) -> NodeId {
    let label = widgets::label(ui, title, &["t-heading"]);
    let shown = widgets::label(ui, "", &["stage-hint"]);
    let max = f64::from(wear::MAX_OFFSET);
    let slider = ui.slider(-max, max, f64::from(value));
    // major tick 4 with 3 minor ticks, snapped: whole steps (the engine has no snapToTicks)
    ui.listen(slider, Prop::Value, move |ui, s| {
        let v = ui.slider_value(s);
        if v != v.round() {
            ui.set_slider_value(s, v.round());
        }
    });
    ui.set_block_increment(slider, 1.0);
    ui.set_max_width(slider, 260.0);
    let show = move |ui: &mut Ui| {
        let px = ui.slider_value(slider).round() / 4.0;
        let words = if px == 0.0 { "As made".to_string() } else { format!("{}{px} px", if px > 0.0 { "+" } else { "" }) };
        ui.set_text(shown, &words);
    };
    show(ui);
    ui.listen(slider, Prop::Value, move |ui, _| show(ui));
    let head = ui.hbox(8.0, &[label, shown]);
    ui.set_alignment(head, Pos::BaselineLeft);
    let boxed = ui.vbox(6.0, &[head, slider]);
    ui.add(into, boxed);
    slider
}

/// Placement: how high (glasses, masks, back items) and how far out from the face (glasses, masks), in quarter
/// pixels - the model moves while you drag, saved when you let go.
pub fn wear_placement(ui: &mut Ui, kind: &wear::WearType) -> NodeId {
    let boxed = ui.vbox(12.0, &[]);
    let env = app().env.clone();
    let height = placement_slider(ui, "Height", -wear::offset(&env, &kind.id), boxed);
    let depth = wear::depth_adjustable(&kind.slot).then(|| placement_slider(ui, "Distance from face", wear::depth(&env, &kind.id), boxed));
    let values = move |ui: &mut Ui| {
        let offset = -(ui.slider_value(height).round() as i32);
        let out = depth.map_or(0, |d| ui.slider_value(d).round() as i32);
        (offset, out)
    };
    let id = kind.id.clone();
    for slider in std::iter::once(height).chain(depth) {
        let live = id.clone();
        ui.listen(slider, Prop::Value, move |ui, _| {
            let (offset, out) = values(ui);
            skin3d::wear3d::nudge(ui, &live, offset, out);
        });
        // saved on release (and a click on the track)
        let save = id.clone();
        ui.on_mouse_released(slider, move |ui, _| {
            let (offset, out) = values(ui);
            let _ = wear::set_placement(&app().env, &save, offset, out);
        });
        let save = id.clone();
        ui.on_key_released(slider, move |ui, _| {
            let (offset, out) = values(ui);
            let _ = wear::set_placement(&app().env, &save, offset, out);
        });
    }
    boxed
}

pub fn show_wear(app_: &Rc<App>, ui: &mut Ui, kind: &wear::WearType) {
    if went_to_store(app_, ui, &kind.item_id()) {
        return;
    }
    let extra_of = |ui: &mut Ui| {
        let extra = ui.vbox(8.0, &[]);
        if kind.tintable() {
            let colour = wear_colour(ui, kind);
            ui.add(extra, colour);
        }
        if wear::adjustable(&kind.slot) {
            let placement = wear_placement(ui, kind);
            ui.add(extra, placement);
        }
        extra
    };
    let id = kind.item_id();
    let price = price_of(&id, kind.price);
    let (owned, equipped, equip) = (kind.id.clone(), (kind.slot.clone(), kind.id.clone()), (kind.slot.clone(), kind.id.clone()));
    let unequip = kind.slot.clone();
    let purchase = Purchase {
        item_id: id.clone(),
        price,
        owned: Rc::new(move || wear::owns(&owned)),
        equipped: Rc::new(move || wear::equipped(&app().env, &equipped.0).as_deref() == Some(equipped.1.as_str())),
        equip: Rc::new(move || {
            let _ = wear::equip(&app().env, &equip.0, Some(&equip.1));
        }),
        unequip: Rc::new(move || {
            let _ = wear::equip(&app().env, &unequip, None);
        }),
        buy: buy_item(id.clone()),
        noun: if wear::headwear(&kind.slot) { "headwear" } else { "bodywear" },
        giftable: kind.in_store,
    };
    if stage::world() {
        let fx = velo_ui::effects::limb::effect(&format!("fx_{}", kind.id.trim_start_matches("fx_"))).filter(|_| kind.is_fx());
        let mut look = stage::Look { back: kind.slot == "back", ..stage::Look::equipped() };
        if let Some(fx) = fx {
            look.limbs = vec![(fx.to_string(), wear_tint::rgb(wear::color(&app_.env, &kind.id)))];
        }
        let crumb = format!("{} \u{b7} {}", wear::group_name(&kind.slot), kind.category());
        let extra = (kind.tintable() || wear::adjustable(&kind.slot)).then(|| extra_of(ui));
        let info = Info { crumb: &crumb, title: &kind.name, description: &kind.description, bullets: &["One per slot, worn together", "Seen by every Velo Client player"], extra, controls: None };
        // the try-on goes on after the selection, which clears the last one
        view::set_selected(&purchase.item_id);
        let preview = (!kind.is_fx()).then(|| (kind.slot.clone(), kind.id.clone()));
        world_item(ui, info, purchase, look);
        if let Some((slot, id)) = preview {
            wear::set_preview(&slot, Some(&id));
        }
        return;
    }
    // a hand or foot effect has no model to try on: its picture shows what it looks like
    if !kind.is_fx() {
        wear::set_preview(&kind.slot, Some(&kind.id));
    }
    let stage = kit::stage(ui, 420.0, 480.0);
    ui.add_class(stage, "showcase-stage");
    ui.set_style(stage, "-fx-background-color: transparent; -fx-border-color: transparent;");
    // leaving the page takes the try-on off again
    let seen = Cell::new(false);
    ui.listen(stage, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_some() {
            seen.set(true);
        } else if seen.get() {
            wear::clear_preview();
        }
    });
    let back = kind.slot == "back";
    // a hand or foot effect is drawn live on the arms or legs of the player
    let fx = velo_ui::effects::limb::effect(&format!("fx_{}", kind.id.trim_start_matches("fx_"))).filter(|_| kind.is_fx());
    let fx_id = kind.id.clone();
    cosmetic_ui::skin(ui, app_.session(), move |ui, skin| {
        let Some(skin) = skin.filter(|_| ui.exists(stage)) else { return };
        let options = skin3d::Options { cape: None, interactive: true, initial_yaw: if back { 160.0 } else { 25.0 }, auto_spin: true, decorate: None };
        if let Some(viewer) = skin3d::create_viewer_with(ui, &skin.png_bytes, skin.slim, options) {
            if let Some(fx) = fx {
                aura_fx::attach_limbs(ui, &app().env, viewer, skin.slim, move || vec![(fx.to_string(), wear_tint::rgb(wear::color(&app().env, &fx_id)))]);
            }
            ui.rebuild(stage, &[viewer]);
        }
    });
    let extra = extra_of(ui);
    let crumb = format!("{} \u{b7} {}", wear::group_name(&kind.slot), kind.category());
    let page = item_page(
        ui,
        PageSpec {
            stage,
            stage_bottom: None,
            hint: Some("Drag to turn it"),
            accent: &kind.accent,
            breadcrumb: &crumb,
            rarity: Rarity::of(&id, price),
            title: &kind.name,
            description: &kind.description,
            bullets: vec![
                "One per slot - wear a hat, glasses, a chain, a watch, shoes and a backpack at once".into(),
                if kind.is_fx() {
                    "Drawn live by the game - it moves with you, recolour it to any colour".into()
                } else if kind.tintable() {
                    "Recolour it to any colour".into()
                } else {
                    "Modelled in full 3D".to_string()
                },
                "Seen by every Velo Client player".into(),
            ],
            extra: Some(extra),
        },
        purchase,
    );
    let again = kind.clone();
    present(app_, ui, page, Rc::new(move |ui| show_wear(&app(), ui, &again)));
}
