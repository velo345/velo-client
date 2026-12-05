//! `ui/ReferralView` and `LauncherApp.showReferrals`: your code, the reward ladder, everyone you invited with their
//! play time towards the 2 hours that pay out, and (in the first days) a field to enter a friend's code yourself.

use super::tiles;
use crate::app::App;
use crate::screens::{kit, skeleton_more};
use crate::shell::toasts;
use crate::widgets;
use serde_json::Value;
use std::cell::Cell;
use std::rc::Rc;
use velo_ui::prelude::*;

pub const SITE: &str = "https://velo-client.com";

/// `LauncherApp.showReferrals`.
pub fn show(app: &Rc<App>, ui: &mut Ui) {
    if app.session().is_none() {
        app.ask_sign_in(ui, "Sign in to invite friends.");
        return;
    }
    app.set_current_page(show);
    let page = build(ui);
    app.set_content(ui, page);
    app.set_active_page(ui, "");
}

pub fn build(ui: &mut Ui) -> NodeId {
    let content = ui.vbox(22.0, &[]);
    ui.set_padding(content, (4.0, 24.0, 28.0, 4.0));
    ui.set_max_width(content, 1040.0);
    let skeleton = skeleton_more::detail(ui);
    ui.add(content, skeleton);
    load(ui, content);
    let scroll = kit::page_scroll(ui, content);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    let page = ui.vbox(0.0, &[scroll]);
    ui.add_class(page, "page");
    ui.set_vgrow(scroll, Priority::Always);
    page
}

fn load(ui: &mut Ui, content: NodeId) {
    let store = crate::app::app().net.store.clone();
    widgets::background(
        ui,
        move || store.referral().map_err(|e| e.to_string()),
        move |ui, result| {
            if !ui.exists(content) {
                return;
            }
            match result {
                Ok(data) => {
                    let nodes = page(ui, &data, content);
                    ui.rebuild(content, &nodes);
                }
                Err(message) => {
                    let error = widgets::label(ui, &message, &["t-muted"]);
                    ui.rebuild(content, &[error]);
                }
            }
        },
    );
}

fn s<'a>(v: &'a Value, key: &str) -> &'a str {
    v.get(key).and_then(Value::as_str).unwrap_or("")
}

fn i(v: &Value, key: &str) -> i64 {
    v.get(key).and_then(Value::as_i64).unwrap_or(0)
}

fn b(v: &Value, key: &str) -> bool {
    v.get(key).and_then(Value::as_bool).unwrap_or(false)
}

fn array(v: &Value, key: &str) -> Vec<Value> {
    v.get(key).and_then(Value::as_array).cloned().unwrap_or_default()
}

fn page(ui: &mut Ui, data: &Value, content: NodeId) -> Vec<NodeId> {
    let mut out = Vec::new();
    let code = s(data, "code").to_string();
    let friend_coins = i(data, "friendCoins");
    let target = i(data, "targetSeconds");
    let max = data.get("maxInvites").and_then(Value::as_i64).unwrap_or(10);
    let paid = i(data, "paidInvites");
    let ladder_data = array(data, "ladder");
    let top = ladder_data.iter().map(|st| i(st, "coins")).max().unwrap_or(0).max(0);

    // ---- hero: code + share ----
    let overline = widgets::label(ui, "INVITE FRIENDS", &["t-overline"]);
    let title = widgets::label(ui, &format!("Up to {top} coins for every friend"), &["t-title"]);
    let sub = widgets::label(ui, &format!("Your friend gets {friend_coins} coins too, once they've played {}.", hours(target)), &["t-body"]);
    ui.set_wrap_text(sub, true);
    let code_label = ui.label(&code);
    ui.set_style(code_label, "-fx-font-family: 'Geist Mono SemiBold'; -fx-font-size: 30px; -fx-text-fill: -velo-text;");
    let code_box = ui.stack(&[code_label]);
    ui.set_padding(code_box, (10.0, 22.0, 10.0, 22.0));
    ui.set_style(
        code_box,
        "-fx-background-color: rgba(255,255,255,0.04); -fx-background-radius: 12; -fx-border-color: -velo-hairline-2; -fx-border-radius: 12; -fx-border-style: segments(6, 5);",
    );
    let copy = widgets::button(ui, "Copy code", &["primary-button"]);
    let glyph = icons::icon(ui, "copy", 14.0, Rgba::WHITE);
    ui.set_graphic(copy, Some(glyph));
    let c = code.clone();
    ui.on_action(copy, move |ui, _| {
        ui.set_clipboard_text(&c);
        toasts::show(ui, copy, "check", "#3DDC97", "Code copied");
    });
    let share = widgets::button(ui, "Copy invite message", &["ghost-button"]);
    let glyph = icons::icon(ui, "share", 14.0, Rgba::WHITE);
    ui.set_graphic(share, Some(glyph));
    let c = code.clone();
    ui.on_action(share, move |ui, _| {
        ui.set_clipboard_text(&format!(
            "Play with me on Velo Client! Enter my code {c} in the launcher and you get {friend_coins} Velo Coins: {SITE}"
        ));
        toasts::show(ui, share, "check", "#3DDC97", "Invite message copied - paste it anywhere");
    });
    let code_row = ui.hbox(12.0, &[code_box, copy, share]);
    ui.set_alignment(code_row, Pos::CenterLeft);
    let gap = ui.region();
    let hero = ui.vbox(10.0, &[overline, title, sub, gap, code_row]);
    ui.set_margin(code_row, (8.0, 0.0, 0.0, 0.0));
    ui.add_class(hero, "card");
    ui.set_padding(hero, (28.0, 30.0, 28.0, 30.0));
    ui.set_style(hero, "-fx-background-color: radial-gradient(center 90% 0%, radius 70%, -velo-accent-soft 0%, transparent 100%), -velo-surface;");
    out.push(hero);

    // ---- stats ----
    let earned = stat(ui, "Earned", &tiles::format(i(data, "earned")), true);
    let friends = stat(ui, "Friends paid out", &format!("{paid} / {max}"), false);
    let next_text = if paid >= max { "Limit reached".to_string() } else { tiles::format(i(data, "nextReward")) };
    let next = stat(ui, "Next friend pays", &next_text, paid < max);
    out.push(ui.hbox(12.0, &[earned, friends, next]));

    // ---- ladder ----
    let ladder = ui.hbox(10.0, &[]);
    for step in &ladder_data {
        let from = i(step, "from");
        let to = i(step, "to");
        let current = paid + 1 >= from && (to == 0 || paid + 1 <= to) && paid < max;
        let done = to != 0 && paid >= to;
        let range_text = if to == 0 {
            format!("Friend {from}+")
        } else if from == to {
            format!("Friend {from}")
        } else {
            format!("Friends {from}-{to}")
        };
        let range = widgets::label(ui, &range_text, &[if current { "t-strong" } else { "t-muted" }]);
        let reward = tiles::price(ui, i(step, "coins"), None, 18.0);
        let each = widgets::label(ui, "each", &["t-muted"]);
        let reward_row = ui.hbox(6.0, &[reward, each]);
        ui.set_alignment(reward_row, Pos::CenterLeft);
        let cell = ui.vbox(8.0, &[range, reward_row]);
        if done {
            let check = widgets::label(ui, "Done", &["badge", "badge-green"]);
            ui.add(cell, check);
        } else if current {
            let now = widgets::label(ui, "You're here", &["badge", "badge-blue"]);
            ui.add(cell, now);
        }
        ui.add_class(cell, "card-2");
        if current {
            ui.add_class(cell, "card-selected");
        }
        ui.set_padding(cell, (14.0, 16.0, 14.0, 16.0));
        ui.set_hgrow(cell, Priority::Always);
        ui.set_max_width(cell, MAX);
        ui.add(ladder, cell);
    }
    let section_sub = format!("Up to {max} friends count. Each one pays out once they've played {}.", hours(target));
    out.push(section(ui, "The more friends, the more each pays", Some(&section_sub), ladder));

    // ---- got a code? / invited by ----
    let invited_by = data.get("invitedBy").filter(|v| v.is_object());
    if let Some(by) = invited_by {
        let rewarded = b(by, "rewarded");
        let played = i(by, "playedSeconds");
        let text = widgets::label(ui, &format!("Invited by {}", s(by, "username")), &["t-strong"]);
        let detail_text = if rewarded {
            "You both got your coins.".to_string()
        } else {
            format!("You get {friend_coins} coins after {} in game - {} so far.", hours(target), minutes(played))
        };
        let detail = widgets::label(ui, &detail_text, &["t-muted"]);
        let face = avatar(ui, s(by, "username"));
        let words = ui.vbox(3.0, &[text, detail]);
        let row = ui.hbox(14.0, &[face, words]);
        ui.set_alignment(row, Pos::CenterLeft);
        ui.add_class(row, "card");
        ui.set_padding(row, (16.0, 18.0, 16.0, 18.0));
        out.push(row);
    } else if b(data, "canRedeem") {
        out.push(redeem_card(ui, friend_coins, target, data, content));
    }

    // ---- invites ----
    let list = ui.vbox(0.0, &[]);
    ui.add_class(list, "card");
    let invites = array(data, "invites");
    if invites.is_empty() {
        let empty = widgets::label(ui, "Nobody yet. Send your code to a friend who plays Minecraft.", &["t-muted"]);
        ui.set_padding(empty, 18.0);
        ui.add(list, empty);
    }
    for (index, invite) in invites.iter().enumerate() {
        if index > 0 {
            let line = widgets::region(ui, &["hairline-h"]);
            ui.add(list, line);
        }
        let row = invite_row(ui, invite, target);
        ui.add(list, row);
    }
    out.push(section(ui, "Your invites", None, list));

    // ---- fair play ----
    let rules = ui.vbox(8.0, &[]);
    let past = format!("Invites past {max} don't pay out, and coins farmed with alt accounts can be taken back.");
    for rule in [
        "Your friend enters your code in the launcher within their first 7 days.",
        "Play time counts in game only, the same time daily quests use.",
        "Every account can have one inviter. Codes can't be swapped back and forth.",
        past.as_str(),
    ] {
        let check = icons::icon_width(ui, "check", 14.0, Rgba::web("#3DDC97"), 2.2);
        let text = wrap(ui, rule);
        let row = ui.hbox(10.0, &[check, text]);
        ui.set_alignment(row, Pos::TopLeft);
        ui.add(rules, row);
    }
    out.push(section(ui, "Fair play", None, rules));
    out
}

fn month_day(millis: i64) -> String {
    chrono::DateTime::from_timestamp_millis(millis).map(|t| t.with_timezone(&chrono::Local).format("%b %-d").to_string()).unwrap_or_default()
}

fn redeem_card(ui: &mut Ui, friend_coins: i64, target: i64, data: &Value, content: NodeId) -> NodeId {
    let text = widgets::label(ui, "Got a friend's code?", &["t-heading"]);
    let deadline = match data.get("redeemUntil").and_then(Value::as_i64) {
        Some(until) => format!(" until {}", month_day(until)),
        None => String::new(),
    };
    let detail = widgets::label(ui, &format!("Enter it{deadline} and get {friend_coins} coins after {} of play.", hours(target)), &["t-muted"]);
    let field = ui.text_field("");
    ui.set_prompt_text(field, "Code or friend's name");
    ui.set_pref_width(field, 220.0);
    let redeem = widgets::button(ui, "Redeem", &["primary-button"]);
    let result = widgets::label(ui, "", &["t-muted"]);
    // bound to the field being empty while no request runs
    let busy = Rc::new(Cell::new(false));
    ui.set_disable(redeem, true);
    let b2 = busy.clone();
    ui.listen(field, Prop::Text, move |ui, f| {
        if !b2.get() {
            let empty = ui.get_text(f).is_empty();
            ui.set_disable(redeem, empty);
        }
    });
    let go: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui: &mut Ui| {
        busy.set(true);
        ui.set_disable(redeem, true);
        let code = ui.get_text(field).trim().to_string();
        let store = crate::app::app().net.store.clone();
        let busy = busy.clone();
        widgets::background(
            ui,
            move || store.redeem_referral(&code).map(|_| ()).map_err(|e| e.to_string()),
            move |ui, answer| match answer {
                Ok(()) => {
                    toasts::show(ui, redeem, "check", "#3DDC97", &format!("Code saved - play {} to get your coins", hours(target)));
                    load(ui, content);
                }
                Err(error) => {
                    busy.set(false);
                    let empty = ui.get_text(field).is_empty();
                    ui.set_disable(redeem, empty);
                    ui.set_text(result, &error);
                }
            },
        );
    });
    let again = go.clone();
    ui.on_action(redeem, move |ui, _| again(ui));
    ui.on_action(field, move |ui, _| {
        if !ui.get_text(field).trim().is_empty() {
            go(ui);
        }
    });
    let texts = ui.vbox(3.0, &[text, detail]);
    ui.set_hgrow(texts, Priority::Always);
    let form = ui.hbox(8.0, &[field, redeem]);
    ui.set_alignment(form, Pos::CenterRight);
    let gift = icons::icon(ui, "gift", 22.0, Rgba::web("#F7C04A"));
    let row = ui.hbox(16.0, &[gift, texts, form]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.set_shown(result, false);
    ui.listen(result, Prop::Text, |ui, n| {
        let some = !ui.get_text(n).is_empty();
        ui.set_shown(n, some);
    });
    let card = ui.vbox(6.0, &[row, result]);
    ui.add_class(card, "card");
    ui.set_padding(card, (18.0, 20.0, 18.0, 20.0));
    card
}

fn invite_row(ui: &mut Ui, invite: &Value, target: i64) -> NodeId {
    let name = s(invite, "username");
    let rewarded = b(invite, "rewarded");
    let played = i(invite, "playedSeconds");
    let name_label = widgets::label(ui, name, &["t-strong"]);
    let when = widgets::label(ui, &format!("Joined {}", month_day(i(invite, "joinedAt"))), &["t-muted"]);
    let names = ui.vbox(2.0, &[name_label, when]);
    ui.set_hgrow(names, Priority::Always);
    let right = if rewarded {
        let coins = i(invite, "coins");
        let text = if coins > 0 { format!("+{}", tiles::format(coins)) } else { "Over the limit".into() };
        let plus = widgets::label(ui, &text, &[if coins > 0 { "t-gold" } else { "t-muted" }]);
        ui.set_style(plus, "-fx-font-family: 'Geist Mono SemiBold'; -fx-font-size: 14px;");
        plus
    } else {
        // real progress: play time towards the payout
        let fill = ui.region();
        ui.set_style(fill, "-fx-background-color: -velo-accent; -fx-background-radius: 3;");
        ui.set_pref_width(fill, 120.0 * (played as f64 / target as f64).min(1.0));
        ui.set_min_height(fill, 6.0);
        let track = ui.stack(&[fill]);
        ui.set_child_alignment(fill, Pos::CenterLeft);
        // as in Java: the StackPane stretches the fill (no max width), so the bar reads full
        ui.set_pref_size(track, 120.0, 6.0);
        ui.set_max_size(track, 120.0, 6.0);
        ui.set_style(track, "-fx-background-color: rgba(255,255,255,0.08); -fx-background-radius: 3;");
        let time = widgets::label(ui, &format!("{} / {}", minutes(played), hours(target)), &["t-mono"]);
        let boxed = ui.hbox(10.0, &[track, time]);
        ui.set_alignment(boxed, Pos::CenterRight);
        boxed
    };
    let state = widgets::label(ui, if rewarded { "Paid" } else { "Playing" }, &["badge", if rewarded { "badge-green" } else { "badge-grey" }]);
    let face = avatar(ui, name);
    let row = ui.hbox(14.0, &[face, names, right, state]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.set_padding(row, (12.0, 16.0, 12.0, 16.0));
    row
}

fn avatar(ui: &mut Ui, name: &str) -> NodeId {
    let initial: String = name.chars().next().map_or_else(|| "?".into(), |c| c.to_uppercase().collect());
    let letter = ui.label(&initial);
    ui.set_style(letter, "-fx-font-family: 'Archivo SemiExpanded'; -fx-font-weight: bold; -fx-font-size: 14px; -fx-text-fill: -velo-text;");
    let avatar = ui.stack(&[letter]);
    widgets::fixed(ui, avatar, 36.0, 36.0);
    ui.set_style(avatar, "-fx-background-color: -velo-accent-soft; -fx-background-radius: 10;");
    avatar
}

fn stat(ui: &mut Ui, label: &str, value: &str, coin: bool) -> NodeId {
    let name = widgets::label(ui, label, &["t-muted"]);
    let number = widgets::label(ui, value, &["t-title-sm"]);
    let value_row = ui.hbox(8.0, &[number]);
    ui.set_alignment(value_row, Pos::CenterLeft);
    if coin {
        let c = tiles::coin(ui, 18.0);
        ui.insert(value_row, 0, c);
    }
    let card = ui.vbox(6.0, &[name, value_row]);
    ui.add_class(card, "card");
    ui.set_padding(card, (14.0, 18.0, 14.0, 18.0));
    ui.set_hgrow(card, Priority::Always);
    ui.set_max_width(card, MAX);
    card
}

fn section(ui: &mut Ui, heading: &str, subtitle: Option<&str>, body: NodeId) -> NodeId {
    let title = widgets::label(ui, heading, &["t-heading"]);
    let boxed = ui.vbox(4.0, &[title]);
    if let Some(subtitle) = subtitle {
        let sub = widgets::label(ui, subtitle, &["t-muted"]);
        ui.set_wrap_text(sub, true);
        ui.add(boxed, sub);
    }
    ui.set_margin(body, (10.0, 0.0, 0.0, 0.0));
    ui.add(boxed, body);
    boxed
}

fn wrap(ui: &mut Ui, text: &str) -> NodeId {
    let label = widgets::label(ui, text, &["t-body"]);
    ui.set_wrap_text(label, true);
    label
}

pub fn hours(seconds: i64) -> String {
    let h = seconds / 3600;
    format!("{h}{}", if h == 1 { " hour" } else { " hours" })
}

pub fn minutes(seconds: i64) -> String {
    let m = seconds / 60;
    if m >= 60 {
        format!("{} h {} min", m / 60, m % 60)
    } else {
        format!("{m} min")
    }
}
