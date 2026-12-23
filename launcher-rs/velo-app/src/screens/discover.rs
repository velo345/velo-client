//! `ui/DiscoverView`, the Servers page's Discover tab: partner servers as big picture cards, worlds hosted with Velo under them.

use crate::widgets;
use serde_json::Value;
use std::cell::{Cell, RefCell};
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

type Lists = (Option<Value>, Option<Value>, Option<Value>);

thread_local! {
    /// The last answers, so the tab is filled at once the next time.
    static LAST: RefCell<Option<Lists>> = const { RefCell::new(None) };
}

/// Pictures shipped for a partner (its spawn first); others get their accent colour.
fn art(id: &str) -> &'static [&'static [u8]] {
    macro_rules! jpg {
        ($n:literal) => {
            include_bytes!(concat!("../../assets/partners/", $n, ".jpg"))
        };
    }
    match id {
        "luckysmp" => &[jpg!("luckysmp-1"), jpg!("luckysmp-2"), jpg!("luckysmp-3"), jpg!("luckysmp-4"), jpg!("luckysmp-5")],
        _ => &[],
    }
}

/// What is known without the server: enough for the card and its Join.
fn built_in() -> Value {
    let list: Vec<Value> = crate::screens::servers::BUILT_IN_PARTNERS
        .iter()
        .map(|(name, address)| serde_json::json!({"id": name.to_lowercase(), "name": name, "address": address, "accent": "#f6b81c"}))
        .collect();
    serde_json::json!({ "partners": list })
}

pub fn build(ui: &mut Ui, joiner: Rc<Joiner>) -> NodeId {
    let content = ui.vbox(14.0, &[]);
    let scroll = ui.scroll_pane(Some(content));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    // no bar beside the cards: they keep the toolbar's right edge
    ui.set_vbar_policy(scroll, ScrollPolicy::Never);
    let heroes: Rc<RefCell<Vec<NodeId>>> = Rc::default();
    // a partner card is as tall as the page
    let size = {
        let heroes = heroes.clone();
        move |ui: &mut Ui| {
            let h = ui.height(scroll);
            if h <= 0.0 {
                return;
            }
            let h = (h - 2.0).floor().clamp(380.0, 720.0);
            for &hero in heroes.borrow().iter() {
                ui.set_min_height(hero, h);
                ui.set_pref_height(hero, h);
                ui.set_max_height(hero, h);
            }
        }
    };
    let size = Rc::new(size);
    {
        let size = size.clone();
        ui.listen(scroll, Prop::Height, move |ui, _| size(ui));
    }
    let fill: Rc<dyn Fn(&mut Ui, &Lists)> = Rc::new(move |ui, (partners, friends, public)| {
        heroes.borrow_mut().clear();
        ui.rebuild(content, &[]);
        let known = built_in();
        let mut list = array(partners, "partners");
        if list.is_empty() {
            list = known.get("partners").and_then(Value::as_array).map(|a| a.iter().collect()).unwrap_or_default();
        }
        for p in list {
            let hero = partner_hero(ui, p, &joiner);
            heroes.borrow_mut().push(hero);
            ui.add(content, hero);
        }
        let worlds = ui.flow(12.0, 12.0, &[]);
        let mut shown = std::collections::HashSet::new();
        for w in array(friends, "worlds") {
            shown.insert(s(w, "id").to_string());
            let join = widgets::button(ui, "Join", &["primary-button"]);
            let (joiner2, id, version) = (joiner.clone(), s(w, "id").to_string(), s(w, "version").to_string());
            ui.on_action(join, move |ui, _| (joiner2.world)(ui, &id, &version, join));
            let line = format!("Hosted by {}", s(w, "hostName"));
            let meta = format!("{}  \u{b7}  {} playing", s(w, "version"), n(w, "guests"));
            let card = card(ui, "FRIEND", "#3ddc97", s(w, "name"), &line, &meta, join).0;
            ui.add(worlds, card);
        }
        for w in array(public, "worlds") {
            if !shown.contains(s(w, "id")) {
                let card = public_card(ui, w, &joiner);
                ui.add(worlds, card);
            }
        }
        if !ui.children(worlds).is_empty() {
            let title = widgets::label(ui, "Worlds", &["t-title-sm", "frost", "disc-head"]);
            ui.set_max_width(title, USE_PREF_SIZE);
            ui.add(content, title);
            ui.add(content, worlds);
        }
        size(ui);
    });
    let empty = (None, None, None);
    let cached = LAST.with(|l| l.borrow().clone());
    fill(ui, cached.as_ref().unwrap_or(&empty));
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
        move |ui, lists: Lists| {
            let partners = array(&lists.0, "partners");
            let new: Vec<(&str, &str)> = partners.iter().map(|p| (s(p, "name"), s(p, "address"))).collect();
            crate::screens::servers::seed_partners(&new);
            let same = LAST.with(|l| l.borrow().as_ref() == Some(&lists));
            if lists == (None, None, None) || same || !ui.exists(content) {
                return;
            }
            LAST.with(|l| *l.borrow_mut() = Some(lists.clone()));
            fill(ui, &lists);
        },
    );
    scroll
}

/// Crops the view's picture evenly to `w` x `h`, never stretched.
fn crop(ui: &mut Ui, view: NodeId, w: f64, h: f64) {
    let Some(image) = ui.image(view) else { return };
    let (iw, ih) = (image.width(), image.height());
    let scale = (w / iw).max(h / ih);
    let (vw, vh) = (w / scale, h / scale);
    ui.set_viewport(view, Some(Bounds::new((iw - vw) / 2.0, (ih - vh) / 2.0, vw, vh)));
    ui.set_fit_width(view, w);
    ui.set_fit_height(view, h);
    ui.resize_relocate(view, 0.0, 0.0, w, h);
}

/// A picture that fills `frame`.
fn cover(ui: &mut Ui, frame: NodeId, image: &Image) -> NodeId {
    let view = ui.image_view(Some(image.clone()));
    ui.set_managed(view, false);
    ui.set_smooth(view, true);
    ui.add(frame, view);
    let place = move |ui: &mut Ui| {
        let (w, h) = (ui.width(frame), ui.height(frame));
        if w > 0.0 && h > 0.0 && ui.exists(view) {
            crop(ui, view, w, h);
        }
    };
    place(ui);
    ui.listen(frame, Prop::LayoutBounds, move |ui, _| place(ui));
    view
}

/// Another picture into a [`cover`] view.
fn set_cover(ui: &mut Ui, view: NodeId, frame: NodeId, image: &Image) {
    ui.set_image(view, Some(image.clone()));
    let (w, h) = (ui.width(frame), ui.height(frame));
    if w > 0.0 && h > 0.0 {
        crop(ui, view, w, h);
    }
}

fn chip(ui: &mut Ui, icon: &str, text: &str, ink: &str) -> NodeId {
    let glyph = icons::icon(ui, icon, 15.0, Rgba::web(ink));
    let chip = widgets::label(ui, text, &["disc-chip"]);
    ui.set_graphic(chip, Some(glyph));
    ui.set_min_width(chip, USE_PREF_SIZE);
    chip
}

/// A partner server: its spawn across the whole card, name, who is playing, Join.
fn partner_hero(ui: &mut Ui, p: &Value, joiner: &Rc<Joiner>) -> NodeId {
    let id = s(p, "id").to_string();
    let accent = text(p, "accent", "#ff2d3c").to_string();
    let address = s(p, "address").to_string();

    let frame = ui.pane(&[]);
    ui.set_min_size(frame, 0.0, 0.0);
    widgets::follow_clip(ui, frame, 8.0);
    let pictures: Vec<Image> = art(&id).iter().filter_map(|b| Image::from_bytes(b)).collect();
    let views = pictures.first().map(|first| (cover(ui, frame, first), cover(ui, frame, first)));
    if views.is_none() {
        ui.set_style(frame, &format!("-fx-background-color: linear-gradient(to bottom right, derive({accent}, -30%), derive({accent}, -80%));"));
    }

    // name, live count, perks
    let icon_box = ui.stack(&[]);
    ui.set_min_size(icon_box, 76.0, 76.0);
    ui.set_max_size(icon_box, 76.0, 76.0);
    widgets::round_clip(ui, icon_box, 76.0, 76.0, 8.0);
    let set_icon = move |ui: &mut Ui, image: Image| {
        let view = ui.image_view(Some(image));
        ui.set_fit_width(view, 76.0);
        ui.set_fit_height(view, 76.0);
        ui.set_smooth(view, true);
        ui.rebuild(icon_box, &[view]);
    };
    let base = crate::app::app().net.core.base_url();
    let shipped = (id == "luckysmp").then(|| Image::from_bytes(include_bytes!("../../assets/partners/luckysmp-icon.png"))).flatten();
    match shipped {
        Some(image) => set_icon(ui, image),
        None => {
            let letter: String = s(p, "name").chars().next().map(|c| c.to_uppercase().collect()).unwrap_or_default();
            let letter = ui.label(&letter);
            ui.set_style(letter, &format!("-fx-text-fill: {accent}; -fx-font-size: 36px; -fx-font-weight: 900;"));
            ui.add(icon_box, letter);
            if let (Some(base), Some(v)) = (base, p.get("icon").and_then(Value::as_str)) {
                let url = format!("{base}/v1/partners/icon/{id}?s=128&v={v}");
                let loader = crate::app::app().net.icons.clone();
                widgets::background(ui, move || loader.fetch(&url).and_then(|b| Image::from_bytes(&b)), move |ui, image| {
                    if let (true, Some(image)) = (ui.exists(icon_box), image) {
                        set_icon(ui, image);
                    }
                });
            }
        }
    }
    let name = widgets::label(ui, s(p, "name"), &["disc-name"]);
    let dot = widgets::region(ui, &["status-square"]);
    let players = widgets::label(ui, "", &["disc-live"]);
    let live = ui.hbox(8.0, &[dot, players]);
    ui.set_alignment(live, Pos::CenterLeft);
    ui.set_min_height(live, 20.0);
    let versions = text(p, "versions", "");
    if !versions.is_empty() {
        let v = widgets::label(ui, &format!("\u{b7}  {versions}"), &["disc-dim"]);
        ui.add(live, v);
    }
    let words = ui.vbox(2.0, &[name, live]);
    ui.set_alignment(words, Pos::CenterLeft);
    let who = ui.hbox(16.0, &[icon_box, words]);
    ui.set_alignment(who, Pos::CenterLeft);
    let api = p.get("online").is_some();
    if p.get("online").and_then(Value::as_bool) == Some(true) {
        ui.set_text(players, &format!("{} playing", grouped(n(p, "players"))));
    } else {
        // the API server's own ping can be blocked by a partner's anti-bot firewall: ask from here before believing it
        ui.set_shown(dot, false);
        ping_locally(ui, &address, move |ui, result| {
            if !ui.exists(players) {
                return;
            }
            match result {
                Some(r) => {
                    ui.set_text(players, &format!("{} playing", grouped(i64::from(r.online_players))));
                    ui.set_shown(dot, true);
                }
                None if api => ui.set_text(players, "Offline"),
                None => {}
            }
        });
    }

    let perks = ui.hbox(8.0, &[]);
    if let Some(reward) = p.get("reward").filter(|r| r.is_object()) {
        let minutes = n(reward, "minutes");
        let line = if minutes > 0 { format!("Free cloak and aura after {minutes} min") } else { "Free cosmetic".into() };
        let c = chip(ui, "gift", &line, "#f6c94c");
        ui.add(perks, c);
    }
    if let Some(first) = p.get("codes").and_then(Value::as_array).and_then(|c| c.first()) {
        let off = n(first, "percent");
        let line = if off > 0 { format!("{}  \u{b7}  {off}% off coins", s(first, "code")) } else { s(first, "code").to_string() };
        let c = chip(ui, "ticket", &line, "#f6c94c");
        ui.add(perks, c);
    }
    let left = ui.vbox(14.0, &[who]);
    ui.set_alignment(left, Pos::BottomLeft);
    if !ui.children(perks).is_empty() {
        ui.add(left, perks);
    }
    ui.set_min_width(left, 0.0);

    // the other pictures, the address and Join
    let thumbs = ui.hbox(8.0, &[]);
    ui.set_alignment(thumbs, Pos::CenterRight);
    if let Some((back, front)) = views {
        ui.set_opacity(front, 0.0);
        let picked: Rc<Cell<usize>> = Rc::default();
        let mut tiles = Vec::new();
        for (i, picture) in pictures.iter().enumerate() {
            let holder = ui.pane(&[]);
            ui.set_min_size(holder, 92.0, 54.0);
            ui.set_max_size(holder, 92.0, 54.0);
            cover(ui, holder, picture);
            widgets::round_clip(ui, holder, 92.0, 54.0, 6.0);
            let tile = ui.stack(&[holder]);
            ui.add_class(tile, "disc-thumb");
            if i == 0 {
                ui.add_class(tile, "disc-thumb-on");
            }
            ui.set_cursor(tile, Cursor::Hand);
            tiles.push(tile);
            ui.add(thumbs, tile);
        }
        for (i, &tile) in tiles.iter().enumerate() {
            let (tiles, picture, picked) = (tiles.clone(), pictures[i].clone(), picked.clone());
            let was = Rc::new(pictures.clone());
            ui.on_mouse_clicked(tile, move |ui, _| {
                let before = picked.replace(i);
                if before == i {
                    return;
                }
                for (k, &t) in tiles.iter().enumerate() {
                    ui.toggle_class(t, "disc-thumb-on", k == i);
                }
                // the old one stays underneath while the new one fades in
                set_cover(ui, back, frame, &was[before]);
                set_cover(ui, front, frame, &picture);
                let fade = ui.fade(260.0, front, Some(0.0), Some(1.0));
                ui.play(fade);
            });
        }
    }
    let copy = widgets::button(ui, &address, &["disc-copy"]);
    let glyph = icons::icon(ui, "copy", 15.0, Rgba::web("#cfccc5"));
    ui.set_graphic(copy, Some(glyph));
    ui.set_min_width(copy, USE_PREF_SIZE);
    widgets::tooltip(ui, copy, "Copy the address");
    {
        let address = address.clone();
        ui.on_action(copy, move |ui, _| {
            ui.set_clipboard_text(&address);
            crate::shell::toasts::show(ui, copy, "check", "#3DDC97", "Address copied");
        });
    }
    let join = widgets::button(ui, "Join", &["disc-join"]);
    let glyph = icons::icon(ui, "play", 16.0, Rgba::WHITE);
    ui.set_graphic(join, Some(glyph));
    ui.set_min_width(join, USE_PREF_SIZE);
    {
        let joiner = joiner.clone();
        ui.on_action(join, move |ui, _| (joiner.server)(ui, &address, join));
    }
    let act = ui.hbox(10.0, &[copy, join]);
    ui.set_alignment(act, Pos::CenterRight);
    ui.add_class(thumbs, "disc-thumbs");
    ui.set_max_size(thumbs, USE_PREF_SIZE, USE_PREF_SIZE);
    ui.set_shown(thumbs, pictures.len() > 1);

    let space = widgets::hspacer(ui);
    let foot = ui.hbox(16.0, &[left, space, act]);
    ui.set_alignment(foot, Pos::CenterLeft);
    ui.add_class(foot, "disc-foot");
    let picture = ui.stack(&[frame, thumbs]);
    ui.set_child_alignment(thumbs, Pos::BottomRight);
    ui.set_margin(thumbs, (0.0, 12.0, 12.0, 0.0));
    ui.set_min_size(picture, 0.0, 0.0);
    ui.set_vgrow(picture, Priority::Always);
    let hero = ui.vbox(0.0, &[picture, foot]);
    ui.add_class(hero, "disc-card");
    ui.set_min_width(hero, 0.0);
    ui.set_pref_width(hero, 0.0);
    hero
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
            ui.set_text(join, "Asking");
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
    ui.add_classes(card, &["partner-card", "frost"]);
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

