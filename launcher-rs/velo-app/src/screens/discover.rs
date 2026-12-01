//! `ui/DiscoverView`: partner servers and worlds hosted with Velo, as a wrapping grid (Servers) or one row (Home).

use crate::widgets;
use crate::screens::skeleton_more as skeleton;
use serde_json::Value;
use std::rc::Rc;
use velo_ui::prelude::*;

/// What clicking does (`DiscoverView.Joiner`): the launcher owns profiles and launching.
pub struct Joiner {
    pub server: Rc<dyn Fn(&mut Ui, &str, NodeId)>,
    pub world: Rc<dyn Fn(&mut Ui, &str, &str, NodeId)>,
}

fn s<'a>(v: &'a Value, key: &str) -> &'a str {
    v.get(key).and_then(Value::as_str).unwrap_or("")
}

fn text<'a>(v: &'a Value, key: &str, fallback: &'a str) -> &'a str {
    v.get(key).and_then(Value::as_str).filter(|t| !t.trim().is_empty()).unwrap_or(fallback)
}

fn n(v: &Value, key: &str) -> i64 {
    v.get(key).and_then(Value::as_i64).unwrap_or(0)
}

fn array<'a>(v: &'a Option<Value>, key: &str) -> Vec<&'a Value> {
    v.as_ref().and_then(|v| v.get(key)).and_then(Value::as_array).map(|a| a.iter().collect()).unwrap_or_default()
}

/// "1,234" (Java's `%,d`).
pub fn grouped(v: i64) -> String {
    let digits = v.unsigned_abs().to_string();
    let mut out = String::new();
    for (i, c) in digits.chars().enumerate() {
        if i > 0 && (digits.len() - i) % 3 == 0 {
            out.push(',');
        }
        out.push(c);
    }
    if v < 0 {
        format!("-{out}")
    } else {
        out
    }
}

pub fn build(ui: &mut Ui, joiner: Rc<Joiner>, row: bool) -> NodeId {
    let title = widgets::label(ui, "Discover", &["t-title-sm"]);
    let sub = widgets::label(ui, "Partner servers and worlds hosted with Velo - no IPs, no port forwarding", &["t-muted"]);
    let head = ui.vbox(2.0, &[title, sub]);
    let boxed = ui.vbox(12.0, &[head]);
    let cards = if row { ui.hbox(12.0, &[]) } else { ui.flow(12.0, 12.0, &[]) };
    if row {
        let strip = ui.scroll_pane(Some(cards));
        ui.set_fit_to_height(strip, true);
        ui.set_vbar_policy(strip, ScrollPolicy::Never);
        ui.set_hbar_policy(strip, ScrollPolicy::AsNeeded);
        ui.set_style(strip, "-fx-background-color: transparent; -fx-background: transparent;");
        // as tall as the cards
        ui.listen(cards, Prop::Height, move |ui, c| {
            let h = ui.height(c);
            ui.set_pref_viewport(strip, velo_ui::prelude::USE_COMPUTED_SIZE, h);
            ui.set_min_viewport(strip, velo_ui::prelude::USE_COMPUTED_SIZE, h);
        });
        ui.add(boxed, strip);
    } else {
        ui.add(boxed, cards);
    }
    let loading = skeleton::grid(ui, if row { 3 } else { 2 }, 340.0, 132.0);
    ui.add(cards, loading);
    let app = crate::app::app();
    let (store, tour) = (app.net.store.clone(), app.tour);
    widgets::background(
        ui,
        move || {
            if tour {
                return (None, None, None);
            }
            (store.partners().ok(), store.joinable_worlds().ok(), store.public_worlds().ok())
        },
        move |ui, (partners, friends, public)| {
            if !ui.exists(cards) {
                return;
            }
            ui.rebuild(cards, &[]);
            for p in array(&partners, "partners") {
                let join = widgets::button(ui, "Join", &["primary-button"]);
                let (joiner2, address) = (joiner.clone(), s(p, "address").to_string());
                ui.on_action(join, move |ui, _| (joiner2.server)(ui, &address, join));
                let card = partner_card(ui, p, join);
                ui.add(cards, card);
            }
            let mut shown = std::collections::HashSet::new();
            for w in array(&friends, "worlds") {
                shown.insert(s(w, "id").to_string());
                let join = widgets::button(ui, "Join", &["primary-button"]);
                let (joiner2, id, version) = (joiner.clone(), s(w, "id").to_string(), s(w, "version").to_string());
                ui.on_action(join, move |ui, _| (joiner2.world)(ui, &id, &version, join));
                let line = format!("Hosted by {}", s(w, "hostName"));
                let meta = format!("{}  \u{b7}  {} playing", s(w, "version"), n(w, "guests"));
                let card = card(ui, "FRIEND", "#3ddc97", s(w, "name"), &line, &meta, join).0;
                ui.add(cards, card);
            }
            for w in array(&public, "worlds") {
                if shown.contains(s(w, "id")) {
                    continue;
                }
                let card = public_card(ui, w, &joiner);
                ui.add(cards, card);
            }
            let empty = ui.children(cards).is_empty();
            if empty && row {
                ui.set_shown(boxed, false);
                return;
            }
            if empty {
                let none = widgets::label(ui, "Nothing to discover right now. With Velo+ you can host your own world for friends - or for everyone.", &["t-muted"]);
                ui.set_wrap_text(none, true);
                ui.add(cards, none);
            }
        },
    );
    boxed
}

fn public_card(ui: &mut Ui, w: &Value, joiner: &Rc<Joiner>) -> NodeId {
    let ask = w.get("ask").and_then(Value::as_bool).unwrap_or(false);
    let full = n(w, "guests") >= n(w, "maxPlayers");
    let join = ui.button(if full { "Full" } else if ask { "Ask to join" } else { "Join" });
    ui.add_class(join, if ask { "ghost-button" } else { "primary-button" });
    ui.set_disable(join, full);
    let (id, version) = (s(w, "id").to_string(), s(w, "version").to_string());
    {
        let (joiner, id, version) = (joiner.clone(), id.clone(), version.clone());
        ui.on_action(join, move |ui, _| {
            if !ask {
                (joiner.world)(ui, &id, &version, join);
                return;
            }
            ui.set_disable(join, true);
            ui.set_text(join, "Asking...");
            let (store, id) = (crate::app::app().net.store.clone(), id.clone());
            widgets::background(
                ui,
                move || match store.ask_world(&id) {
                    Ok(a) if a.get("allowed").and_then(Value::as_bool) == Some(true) => "Let in - press Join".to_string(),
                    Ok(_) => "Asked the host".to_string(),
                    Err(e) => e.to_string(),
                },
                move |ui, shown| {
                    if ui.exists(join) {
                        ui.set_text(join, &shown);
                    }
                },
            );
        });
    }
    let description = format!("Hosted by {}", s(w, "hostName"));
    let meta = format!("{version}  \u{b7}  {}/{} playing", n(w, "guests"), n(w, "maxPlayers"));
    let (card, bottom) = card(ui, "PUBLIC", "#5aa9ff", s(w, "name"), text(w, "description", &description), &meta, join);
    // report: what's wrong with it, one click - Velo staff look at it
    let items: Rc<std::cell::Cell<Option<NodeId>>> = Rc::default();
    let menu: Vec<MenuItem> = [
        ("inappropriate", "Inappropriate"),
        ("harassment", "Harassment or hate"),
        ("cheating", "Cheating"),
        ("scam", "Scam"),
        ("spam", "Spam"),
        ("other", "Something else"),
    ]
    .into_iter()
    .map(|(reason, words)| {
        let (id, items) = (id.clone(), items.clone());
        MenuItem::new(words).action(move |ui| {
            let (store, id) = (crate::app::app().net.store.clone(), id.clone());
            let items = items.clone();
            widgets::background(
                ui,
                move || match store.report_world(&id, reason) {
                    Ok(()) => "Reported - staff will take a look".to_string(),
                    Err(e) => e.to_string(),
                },
                move |ui, message| {
                    if let Some(report) = items.get().filter(|r| ui.exists(*r)) {
                        crate::shell::toasts::show(ui, report, "check", "#3DDC97", &message);
                        ui.set_disable(report, true);
                    }
                },
            );
        })
    })
    .collect();
    let report = ui.menu_button("", menu);
    items.set(Some(report));
    let flag = icons::icon(ui, "flag", 14.0, Rgba::web("#A9A9B3"));
    if let Some(words) = ui.menu_label(report) {
        ui.set_graphic(words, Some(flag));
    }
    ui.add_class(report, "ghost-button");
    widgets::tooltip(ui, report, "Report this world");
    let at = ui.children(bottom).len().saturating_sub(1);
    ui.insert(bottom, at, report);
    card
}

fn card(ui: &mut Ui, kind: &str, accent: &str, name: &str, line: &str, meta: &str, action: NodeId) -> (NodeId, NodeId) {
    let tag = ui.label(kind);
    ui.set_style(
        tag,
        &format!("-fx-background-color: {accent}33; -fx-text-fill: {accent}; -fx-background-radius: 6; -fx-padding: 2 7 2 7; -fx-font-size: 10px; -fx-font-weight: 900;"),
    );
    let title = widgets::label(ui, name, &["t-strong"]);
    ui.set_style(title, "-fx-font-size: 15px;");
    let description = widgets::label(ui, line, &["t-muted"]);
    ui.set_wrap_text(description, true);
    ui.set_max_height(description, 36.0);
    let info = ui.label(meta);
    ui.set_style(info, "-fx-text-fill: -velo-text-3; -fx-font-size: 11px;");
    let grow = widgets::vspacer(ui);
    let spacer = widgets::hspacer(ui);
    let bottom = ui.hbox(0.0, &[info, spacer, action]);
    ui.set_alignment(bottom, Pos::CenterLeft);
    let card = ui.vbox(8.0, &[tag, title, description, grow, bottom]);
    ui.add_class(card, "partner-card");
    ui.set_padding(card, 14.0);
    ui.set_pref_size(card, 300.0, 150.0);
    ui.set_min_width(card, 280.0);
    (card, bottom)
}

/// A server list ping from this machine (None = really unreachable).
pub fn ping_locally(ui: &mut Ui, address: &str, done: impl FnOnce(&mut Ui, Option<velo_net::net::pinger::PingResult>) + 'static) {
    let mut host = address.to_string();
    let mut port: u16 = 25565;
    if let Some(colon) = address.rfind(':').filter(|c| *c > 0 && address.find(':') == Some(*c)) {
        host = address[..colon].to_string();
        port = address[colon + 1..].parse().unwrap_or(25565);
    }
    widgets::background(ui, move || velo_net::net::pinger::ping(&host, port).ok(), done);
}

fn icon_box_image(ui: &mut Ui, boxed: NodeId, image: Image, smooth: bool) {
    let icon = ui.image_view(Some(image));
    ui.set_fit_width(icon, 48.0);
    ui.set_fit_height(icon, 48.0);
    ui.set_smooth(icon, smooth);
    widgets::round_clip(ui, icon, 48.0, 48.0, 20.0);
    ui.rebuild(boxed, &[icon]);
}

/// A partner server: icon, live player count, the address (click to copy) and its perks.
fn partner_card(ui: &mut Ui, p: &Value, join: NodeId) -> NodeId {
    let accent = text(p, "accent", "#ff2d3c").to_string();
    let address = s(p, "address").to_string();
    let online = p.get("online").and_then(Value::as_bool).unwrap_or(false);
    let icon_box = ui.stack(&[]);
    ui.set_min_size(icon_box, 48.0, 48.0);
    ui.set_max_size(icon_box, 48.0, 48.0);
    ui.set_style(icon_box, "-fx-background-color: #0f0c0c; -fx-background-radius: 10;");
    let base = crate::app::app().net.core.base_url();
    let has_picture = base.is_some() && p.get("icon").is_some_and(|i| !i.is_null());
    if has_picture {
        let url = format!("{}/v1/partners/icon/{}?s=128&v={}", base.unwrap_or_default(), s(p, "id"), s(p, "icon"));
        let loader = crate::app::app().net.icons.clone();
        widgets::background(ui, move || loader.fetch(&url).and_then(|b| Image::from_bytes(&b)), move |ui, image| {
            if let (true, Some(image)) = (ui.exists(icon_box), image) {
                icon_box_image(ui, icon_box, image, true);
            }
        });
    } else {
        let letter: String = s(p, "name").chars().next().map(|c| c.to_uppercase().collect()).unwrap_or_default();
        let letter = ui.label(&letter);
        ui.set_style(letter, &format!("-fx-text-fill: {accent}; -fx-font-size: 24px; -fx-font-weight: 900;"));
        ui.add(icon_box, letter);
    }
    let tag = widgets::label(ui, "PARTNER", &["partner-tag"]);
    let name = widgets::label(ui, s(p, "name"), &["t-strong"]);
    ui.set_style(name, "-fx-font-size: 15px;");
    let dot = widgets::region(ui, &["status-square"]);
    if !online {
        ui.add_class(dot, "status-square-off");
    }
    let players = ui.label(&if online { format!("{} playing", grouped(n(p, "players"))) } else { "Offline".into() });
    ui.set_style(players, &format!("-fx-text-fill: {}; -fx-font-size: 12px;", if online { "-velo-text" } else { "-velo-text-3" }));
    let live = ui.hbox(7.0, &[dot, players]);
    ui.set_alignment(live, Pos::CenterLeft);
    if !online {
        // the API server's own ping can be blocked by a partner's anti-bot firewall: ask from here before believing it
        ui.set_text(players, "Checking\u{2026}");
        ping_locally(ui, &address, move |ui, result| {
            if !ui.exists(players) {
                return;
            }
            let Some(result) = result else {
                ui.set_text(players, "Offline");
                return;
            };
            ui.remove_class(dot, "status-square-off");
            ui.set_text(players, &format!("{} playing", grouped(i64::from(result.online_players))));
            ui.set_style(players, "-fx-text-fill: -velo-text; -fx-font-size: 12px;");
            if !has_picture {
                if let Some(image) = result.favicon_png_base64.and_then(|b| widgets::decode_base64(&b)).and_then(|b| Image::from_bytes(&b)) {
                    icon_box_image(ui, icon_box, image, false);
                }
            }
        });
    }
    let versions = text(p, "versions", "");
    if !versions.is_empty() {
        let v = ui.label(&format!("\u{b7}  {versions}"));
        ui.set_style(v, "-fx-text-fill: -velo-text-3; -fx-font-size: 11.5px;");
        ui.add(live, v);
    }
    let name_row = ui.hbox(8.0, &[name, tag]);
    ui.set_alignment(name_row, Pos::CenterLeft);
    let words = ui.vbox(4.0, &[name_row, live]);
    let top = ui.hbox(12.0, &[icon_box, words]);
    ui.set_alignment(top, Pos::CenterLeft);
    let description = widgets::label(ui, text(p, "description", ""), &["t-muted"]);
    ui.set_wrap_text(description, false);
    ui.set_text_overrun(description, Overrun::Ellipsis);
    ui.set_max_width(description, MAX);
    let copy = widgets::button(ui, &address, &["ghost-button"]);
    let glyph = icons::icon(ui, "copy", 12.0, Rgba::web("#A9A9B3"));
    ui.set_graphic(copy, Some(glyph));
    ui.set_style(copy, "-fx-font-size: 11.5px; -fx-padding: 4 9 4 9;");
    widgets::tooltip(ui, copy, "Copy the address");
    {
        let address = address.clone();
        ui.on_action(copy, move |ui, _| {
            ui.set_clipboard_text(&address);
            crate::shell::toasts::show(ui, copy, "check", "#3DDC97", "Address copied");
        });
    }
    let spacer = widgets::hspacer(ui);
    let bottom = ui.hbox(8.0, &[copy, spacer, join]);
    ui.set_alignment(bottom, Pos::CenterLeft);
    let card = ui.vbox(9.0, &[top, description]);
    // perks as one quiet line (code + free reward)
    let mut perks = Vec::new();
    if let Some(first) = p.get("codes").and_then(Value::as_array).and_then(|c| c.first()) {
        let off = n(first, "percent");
        let discount = if off > 0 { format!(" \u{b7} {off}% off coins") } else { String::new() };
        perks.push(format!("Code {}{discount}", s(first, "code")));
    }
    if let Some(reward) = p.get("reward").filter(|r| r.is_object()) {
        let minutes = n(reward, "minutes");
        perks.push(if minutes > 0 { format!("Free cosmetic after {minutes} min") } else { "Free cosmetic".into() });
    }
    if !perks.is_empty() {
        let line = widgets::label(ui, &perks.join("   \u{b7}   "), &["partner-perks"]);
        ui.add(card, line);
    }
    // no stretching spacer: the card is only as tall as what it shows
    ui.add(card, bottom);
    ui.set_max_height(card, USE_PREF_SIZE);
    ui.add_class(card, "partner-card");
    ui.set_padding(card, 14.0);
    ui.set_pref_width(card, 360.0);
    ui.set_min_width(card, 300.0);
    ui.set_max_width(card, 420.0);
    ui.on_mouse_entered(card, move |ui, _| ui.set_translate_y(card, -2.0));
    ui.on_mouse_exited(card, move |ui, _| ui.set_translate_y(card, 0.0));
    card
}
