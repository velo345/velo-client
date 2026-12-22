//! `ui/OwnerPlayers` (Owner panel > Players): type a name, see everything about that player - coins, Velo+ (and for how
//! long), every cosmetic they own with a preview - and manage it in place. A bulk giveaway (several names at once) stays
//! below, collapsed.

use super::{array, flag, int_of, previews, str_or};
use crate::app::app;
use crate::screens::kit;
use crate::widgets;
use serde_json::Value;
use std::collections::HashMap;
use std::rc::Rc;
use std::sync::Arc;
use velo_net::social::StoreApi;
use velo_net::social::store::Answer;
use velo_ui::prelude::*;

struct Players {
    items: HashMap<String, Value>,
    result: NodeId,
    name_field: NodeId,
    status: NodeId,
}

type Action = Box<dyn FnOnce(&StoreApi) -> Answer + Send>;

pub fn build(ui: &mut Ui, catalog: &Value) -> NodeId {
    let items: HashMap<String, Value> = array(catalog, "items").into_iter().map(|i| (str_or(&i, "id", ""), i)).collect();
    let name_field = ui.text_field("");
    ui.set_prompt_text(name_field, "Player name or UUID");
    ui.set_pref_width(name_field, 320.0);
    ui.set_hgrow(name_field, Priority::Always);
    let lookup = widgets::button(ui, "Look up", &["primary-button"]);
    let status = widgets::label(ui, "", &["settings-row-hint"]);
    ui.set_wrap_text(status, true);
    let result = ui.vbox(14.0, &[]);
    let p = Rc::new(Players { items, result, name_field, status });
    let q = p.clone();
    ui.on_action(lookup, move |ui, _| {
        let target = ui.get_text(q.name_field).trim().to_string();
        if target.is_empty() {
            return ui.set_text(q.status, "Enter a player name or UUID");
        }
        perform(ui, &q, Box::new(move |s| if super::demo::on() { Ok(super::demo::player()) } else { s.admin_lookup(&target) }), false);
    });
    let q = p.clone();
    ui.on_action(name_field, move |ui, _| ui.fire(lookup));
    let _ = q;
    let search = ui.hbox(8.0, &[name_field, lookup]);
    ui.set_alignment(search, Pos::CenterLeft);
    let find = title(ui, "Find a player");
    let search_card = ui.vbox(8.0, &[find, search, status]);
    boxed_card(ui, search_card);
    let bulk_body = bulk_card(ui, &p);
    let bulk = fold(ui, "Bulk giveaway (several players at once)", bulk_body);
    ui.vbox(14.0, &[search_card, result, bulk])
}

fn boxed_card(ui: &mut Ui, card: NodeId) {
    ui.add_class(card, "card");
    ui.set_padding(card, (16.0, 18.0, 16.0, 18.0));
}

/// A card that opens on a click on its title.
fn fold(ui: &mut Ui, text: &str, body: NodeId) -> NodeId {
    let heading = title(ui, text);
    let push = widgets::hspacer(ui);
    let chevron = icons::icon(ui, "chevron-down", 14.0, Rgba::web("#A9A9B3"));
    let head = ui.hbox(8.0, &[heading, push, chevron]);
    ui.set_alignment(head, Pos::CenterLeft);
    ui.set_cursor(head, Cursor::Hand);
    ui.set_shown(body, false);
    let open = std::cell::Cell::new(false);
    ui.on_mouse_clicked(head, move |ui, _| {
        open.set(!open.get());
        ui.set_shown(body, open.get());
        let glyph = icons::icon(ui, if open.get() { "chevron-up" } else { "chevron-down" }, 14.0, Rgba::web("#A9A9B3"));
        ui.set_children(head, &[heading, push, glyph]);
    });
    let card = ui.vbox(12.0, &[head, body]);
    boxed_card(ui, card);
    card
}

/// Runs an API call off the UI thread and redraws the player card with the answer.
fn perform(ui: &mut Ui, p: &Rc<Players>, action: Action, affects_launcher: bool) {
    ui.set_text(p.status, "Working...");
    let store = app().net.store.clone();
    let env = app().env.clone();
    let p = p.clone();
    widgets::background(
        ui,
        move || {
            let view = action(&store).map_err(|e| e.message)?;
            if affects_launcher {
                // if you changed your own account, the rest of the launcher sees it right away
                let _ = store.wallet();
                velo_core::data::store_items::restore_missing(&env);
                velo_core::data::wings::refresh(&env);
            }
            Ok::<_, String>(view)
        },
        move |ui, out| {
            if !ui.exists(p.status) {
                return;
            }
            match out {
                Err(message) => ui.set_text(p.status, &message),
                Ok(view) => {
                    ui.set_text(p.status, "");
                    let card = player_card(ui, &p, &view);
                    ui.rebuild(p.result, &[card]);
                }
            }
        },
    );
}

fn title(ui: &mut Ui, text: &str) -> NodeId {
    widgets::label(ui, text, &["settings-card-title"])
}

fn hint(ui: &mut Ui, text: &str) -> NodeId {
    let l = widgets::label(ui, text, &["settings-row-hint"]);
    ui.set_wrap_text(l, true);
    l
}

/// `String.format("%,d")`.
fn grouped(n: i64) -> String {
    crate::screens::store::tiles::format(n)
}

fn date_of(millis: i64) -> String {
    use chrono::TimeZone;
    chrono::Local.timestamp_millis_opt(millis).single().map_or_else(String::new, |t| t.format("%Y-%m-%d").to_string())
}

fn remaining(until: i64) -> String {
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64);
    let left = (until - now).max(0);
    let days = left / 86_400_000;
    if days >= 1 {
        return format!("{days}{}", if days == 1 { " day left" } else { " days left" });
    }
    let hours = (left / 3_600_000).max(1);
    format!("{hours}{}", if hours == 1 { " hour left" } else { " hours left" })
}

fn player_card(ui: &mut Ui, p: &Rc<Players>, view: &Value) -> NodeId {
    let uuid = str_or(view, "uuid", "");
    let name = str_or(view, "username", "");
    let balance = int_of(view, "balance");
    let plus_until = int_of(view, "plusUntil");
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64);
    let plus = plus_until > now;
    let owned = array(view, "owned");
    let addons = flag(view, "addons");

    let name_label = widgets::label(ui, &name, &["profile-name"]);
    let uuid_label = widgets::label(ui, &uuid, &["profile-uuid"]);
    let who = ui.vbox(3.0, &[name_label, uuid_label]);
    ui.set_alignment(who, Pos::CenterLeft);
    let head = widgets::head(ui, &uuid, &name, 64.0);
    let header = ui.hbox(14.0, &[head, who]);
    ui.set_alignment(header, Pos::CenterLeft);

    let tiles = ui.flow(12.0, 12.0, &[]);
    let t = stat(ui, "Coins", &grouped(balance), "balance");
    ui.add(tiles, t);
    let t = if plus_until > 7_258_118_400_000 {
        stat(ui, "Velo+", "Forever", "never runs out")
    } else if plus {
        stat(ui, "Velo+", &remaining(plus_until), &format!("until {}", date_of(plus_until)))
    } else {
        stat(ui, "Velo+", "Not subscribed", "no membership")
    };
    ui.add(tiles, t);
    let t = stat(ui, "Cosmetics", &owned.len().to_string(), if owned.is_empty() { "owns nothing" } else { "owned" });
    ui.add(tiles, t);
    let t = stat(ui, "Addons", if addons { "Access" } else { "No access" }, if addons { "given by the owner" } else { "invite only" });
    ui.add(tiles, t);

    let coins = coins_card(ui, p, &uuid);
    let plus_card = plus_card(ui, p, &uuid, plus);
    let addons_card = addons_card(ui, p, &uuid, addons);
    let cosmetics = cosmetics_card(ui, p, &uuid, &owned);
    let activity = activity_card(ui, &array(view, "ledger"));
    let card = ui.vbox(14.0, &[header, tiles, coins, plus_card, addons_card, cosmetics, activity]);
    boxed_card(ui, card);
    card
}

fn stat(ui: &mut Ui, label: &str, value: &str, sub: &str) -> NodeId {
    let v = title(ui, value);
    ui.set_style(v, "-fx-font-size: 20px;");
    let (l, s) = (hint(ui, label), hint(ui, sub));
    let boxed = ui.vbox(2.0, &[l, v, s]);
    ui.set_min_width(boxed, 190.0);
    ui.set_padding(boxed, (10.0, 14.0, 10.0, 14.0));
    ui.set_style(boxed, "-fx-background-color: rgba(255,255,255,0.05); -fx-background-radius: 10;");
    boxed
}

fn section(ui: &mut Ui, heading: &str, body: NodeId) -> NodeId {
    let h = title(ui, heading);
    let boxed = ui.vbox(8.0, &[h, body]);
    ui.set_padding(boxed, (12.0, 14.0, 12.0, 14.0));
    ui.set_style(boxed, "-fx-background-color: rgba(255,255,255,0.03); -fx-background-radius: 12;");
    boxed
}

fn coins_card(ui: &mut Ui, p: &Rc<Players>, uuid: &str) -> NodeId {
    let quick = ui.flow(6.0, 6.0, &[]);
    for amount in [-1000, -500, -100, 100, 500, 1000, 5000] {
        let b = widgets::button(ui, &format!("{}{}", if amount > 0 { "+" } else { "" }, grouped(amount)), &[if amount > 0 { "ghost-button" } else { "danger-ghost-button" }]);
        let (p, uuid) = (p.clone(), uuid.to_string());
        ui.on_action(b, move |ui, _| {
            let uuid = uuid.clone();
            perform(ui, &p, Box::new(move |s| s.admin_coins(&uuid, amount as i32, "owner panel")), true);
        });
        ui.add(quick, b);
    }
    let custom = ui.text_field("");
    ui.set_prompt_text(custom, "Custom, e.g. 750 or -200");
    ui.set_pref_width(custom, 180.0);
    let note = ui.text_field("");
    ui.set_prompt_text(note, "Note (shown in their history)");
    ui.set_hgrow(note, Priority::Always);
    let apply = widgets::button(ui, "Apply", &["primary-button"]);
    let (q, uuid) = (p.clone(), uuid.to_string());
    ui.on_action(apply, move |ui, _| {
        let Ok(value) = ui.get_text(custom).trim().replace('+', "").parse::<i32>() else {
            return ui.set_text(q.status, "Coins: a whole number, e.g. 500 or -200");
        };
        let (uuid, note) = (uuid.clone(), ui.get_text(note).trim().to_string());
        perform(ui, &q, Box::new(move |s| s.admin_coins(&uuid, value, &note)), true);
    });
    let row = ui.hbox(8.0, &[custom, note, apply]);
    ui.set_alignment(row, Pos::CenterLeft);
    let body = ui.vbox(8.0, &[quick, row]);
    section(ui, "Coins", body)
}

fn plus_card(ui: &mut Ui, p: &Rc<Players>, uuid: &str, plus: bool) -> NodeId {
    let quick = ui.flow(6.0, 6.0, &[]);
    for days in [1, 7, 14, 30, 90, 365] {
        let b = widgets::button(ui, &format!("+{days}{}", if days == 1 { " day" } else { " days" }), &["ghost-button"]);
        let (p, uuid) = (p.clone(), uuid.to_string());
        ui.on_action(b, move |ui, _| {
            let uuid = uuid.clone();
            perform(ui, &p, Box::new(move |s| s.admin_plus(&uuid, days)), true);
        });
        ui.add(quick, b);
    }
    let custom = ui.text_field("");
    ui.set_prompt_text(custom, "Days");
    ui.set_pref_width(custom, 90.0);
    let give = widgets::button(ui, "Add days", &["primary-button"]);
    {
        let (q, uuid) = (p.clone(), uuid.to_string());
        ui.on_action(give, move |ui, _| {
            let digits: String = ui.get_text(custom).chars().filter(char::is_ascii_digit).collect();
            let Ok(days) = digits.parse::<i32>() else { return ui.set_text(q.status, "Velo+: enter the number of days") };
            if days <= 0 {
                return ui.set_text(q.status, "Days must be more than 0 (use End Velo+ to remove it)");
            }
            let uuid = uuid.clone();
            perform(ui, &q, Box::new(move |s| s.admin_plus(&uuid, days)), true);
        });
    }
    let end = widgets::button(ui, "End Velo+", &["danger-ghost-button"]);
    ui.set_disable(end, !plus);
    {
        let (q, uuid) = (p.clone(), uuid.to_string());
        ui.on_action(end, move |ui, _| {
            let (q, uuid) = (q.clone(), uuid.clone());
            kit::confirm(ui, "End Velo+?", "Their Velo+ membership ends right away.", move |ui| {
                perform(ui, &q, Box::new(move |s| s.admin_plus(&uuid, 0)), true);
            });
        });
    }
    let forever = widgets::button(ui, "Forever", &["ghost-button"]);
    {
        let (q, uuid) = (p.clone(), uuid.to_string());
        ui.on_action(forever, move |ui, _| {
            let (q, uuid) = (q.clone(), uuid.clone());
            kit::confirm(ui, "Velo+ forever?", "Their membership never runs out (monthly coins included) until you end it.", move |ui| {
                perform(ui, &q, Box::new(move |s| s.admin_plus_forever(&uuid)), true);
            });
        });
    }
    let row = ui.hbox(8.0, &[custom, give, forever, end]);
    ui.set_alignment(row, Pos::CenterLeft);
    let note = hint(ui, "Days add to what they have. Coins, badge and the Velo+ features switch on within a minute; the Discord role follows once linked.");
    let body = ui.vbox(8.0, &[quick, row, note]);
    section(ui, "Velo+", body)
}

/// The Addons are invite only: give or take away access (separate from Velo+).
fn addons_card(ui: &mut Ui, p: &Rc<Players>, uuid: &str, addons: bool) -> NodeId {
    let grant = widgets::button(ui, if addons { "Take away access" } else { "Give access" }, &[if addons { "danger-ghost-button" } else { "primary-button" }]);
    let (q, uuid) = (p.clone(), uuid.to_string());
    ui.on_action(grant, move |ui, _| {
        let (q, uuid) = (q.clone(), uuid.clone());
        let run = move |ui: &mut Ui| {
            let uuid = uuid.clone();
            perform(ui, &q, Box::new(move |s| s.admin_addons(&uuid, !addons)), true);
        };
        if addons {
            kit::confirm(ui, "Take away the Addons?", "They're switched off in this player's profiles at their next launch.", run);
        } else {
            run(ui);
        }
    });
    let note = hint(
        ui,
        "Only players you give access see the Addons anywhere (launcher, game, website). Access ends here at once; their proof runs out within a week even offline.",
    );
    let body = ui.vbox(8.0, &[grant, note]);
    section(ui, "Addons", body)
}

fn cosmetics_card(ui: &mut Ui, p: &Rc<Players>, uuid: &str, owned: &[Value]) -> NodeId {
    let owned_ids: Vec<String> = owned.iter().filter_map(|e| e.as_str().map(str::to_string)).collect();
    let mut available: Vec<&String> = p.items.keys().filter(|id| !owned_ids.contains(id)).collect();
    available.sort();
    let add = ui.combo_box(&available.iter().map(|s| s.as_str()).collect::<Vec<_>>());
    ui.set_combo_prompt(add, "Give a cosmetic...");
    ui.set_pref_width(add, 260.0);
    let give = widgets::button(ui, "Give", &["primary-button"]);
    {
        let (q, uuid) = (p.clone(), uuid.to_string());
        ui.on_action(give, move |ui, _| {
            let Some(item) = ui.combo_value(add) else { return };
            let (uuid, item) = (uuid.clone(), item.to_string());
            perform(ui, &q, Box::new(move |s| s.admin_item(&uuid, &item, true)), true);
        });
    }
    // for testing: everything that isn't hidden (testing items too), in one go
    let all = widgets::button(ui, "Give everything", &["ghost-button"]);
    {
        let (q, uuid) = (p.clone(), uuid.to_string());
        ui.on_action(all, move |ui, _| {
            let (q, uuid) = (q.clone(), uuid.clone());
            kit::confirm(ui, "Give every cosmetic?", "This player gets every cosmetic that isn't hidden - testing ones too. Ones they own stay as they are.", move |ui| {
                perform(ui, &q, Box::new(move |s| s.admin_grant_all(&uuid)), true);
            });
        });
    }
    let add_row = ui.hbox(8.0, &[add, give, all]);
    ui.set_alignment(add_row, Pos::CenterLeft);
    let body = if owned_ids.is_empty() {
        hint(ui, "This player doesn't own any cosmetics.")
    } else {
        let grid = ui.flow(10.0, 10.0, &[]);
        for id in &owned_ids {
            let tile = owned_tile(ui, p, uuid, id);
            ui.add(grid, tile);
        }
        grid
    };
    let boxed = ui.vbox(10.0, &[add_row, body]);
    section(ui, &format!("Cosmetics ({})", owned_ids.len()), boxed)
}

fn owned_tile(ui: &mut Ui, p: &Rc<Players>, uuid: &str, id: &str) -> NodeId {
    let item = p.items.get(id);
    let thumb = match item {
        Some(item) => previews::thumb(ui, item, 132.0, 100.0),
        None => previews::placeholder(ui, id, 132.0, 100.0),
    };
    let shown = item.filter(|i| i.get("name").is_some()).map_or_else(|| id.to_string(), |i| str_or(i, "name", id));
    let name = title(ui, &shown);
    ui.set_max_width(name, 132.0);
    let meta = hint(ui, id);
    ui.set_max_width(meta, 132.0);
    let remove = widgets::button(ui, "Remove", &["danger-ghost-button"]);
    ui.set_max_width(remove, f64::MAX);
    let (q, uuid, id) = (p.clone(), uuid.to_string(), id.to_string());
    ui.on_action(remove, move |ui, _| {
        let (q, uuid, id) = (q.clone(), uuid.clone(), id.clone());
        kit::confirm(ui, &format!("Remove {shown}?"), "It is taken away from this player (they can buy or be given it again).", move |ui| {
            perform(ui, &q, Box::new(move |s| s.admin_item(&uuid, &id, false)), true);
        });
    });
    let tile = ui.vbox(6.0, &[thumb, name, meta, remove]);
    ui.set_pref_width(tile, 150.0);
    ui.set_padding(tile, 9.0);
    ui.set_style(tile, "-fx-background-color: rgba(255,255,255,0.04); -fx-background-radius: 12;");
    tile
}

fn activity_card(ui: &mut Ui, ledger: &[Value]) -> NodeId {
    if ledger.is_empty() {
        let h = hint(ui, "Nothing yet.");
        return section(ui, "Recent activity", h);
    }
    let lines = ui.vbox(3.0, &[]);
    for entry in ledger.iter().take(8) {
        let delta = int_of(entry, "delta");
        let reference = match entry.get("ref") {
            Some(r) if !r.is_null() => format!("   ({})", str_or(entry, "ref", "")),
            _ => String::new(),
        };
        let text = format!("{}{delta}   {}{reference}", if delta >= 0 { "+" } else { "" }, str_or(entry, "reason", ""));
        let l = hint(ui, &text);
        ui.add(lines, l);
    }
    section(ui, "Recent activity", lines)
}

// ---- Bulk giveaway (the several-names form) ----

type PerTarget = Arc<dyn Fn(&StoreApi, &str) -> Answer + Send + Sync>;

fn bulk_card(ui: &mut Ui, p: &Rc<Players>) -> NodeId {
    let targets = ui.text_field("");
    ui.set_prompt_text(targets, "Names or UUIDs, comma separated");
    let output = ui.text_area("");
    ui.set_editable(output, false);
    ui.set_wrap_text(output, true);
    ui.set_pref_row_count(output, 6);
    ui.set_shown(output, false);
    ui.listen(output, Prop::Text, |ui, o| {
        let any = !ui.get_text(o).is_empty();
        ui.set_shown(o, any);
    });
    let amount = ui.text_field("");
    ui.set_prompt_text(amount, "Coins");
    ui.set_pref_width(amount, 120.0);
    let coins = widgets::button(ui, "Give coins", &["primary-button"]);
    ui.on_action(coins, move |ui, _| match ui.get_text(amount).trim().replace('+', "").parse::<i32>() {
        Ok(value) => each(ui, targets, Arc::new(move |s, t| s.admin_coins(t, value, "giveaway")), output),
        Err(_) => ui.set_text(output, "Coins: a whole number"),
    });
    let mut ids: Vec<&String> = p.items.keys().collect();
    ids.sort();
    let item = ui.combo_box(&ids.iter().map(|s| s.as_str()).collect::<Vec<_>>());
    ui.set_combo_prompt(item, "Cosmetic");
    let give = widgets::button(ui, "Give cosmetic", &["primary-button"]);
    ui.on_action(give, move |ui, _| {
        let Some(id) = ui.combo_value(item) else { return };
        let id = id.to_string();
        each(ui, targets, Arc::new(move |s, t| s.admin_item(t, &id, true)), output);
    });
    let give_all = widgets::button(ui, "Give every cosmetic", &["ghost-button"]);
    ui.on_action(give_all, move |ui, _| {
        kit::confirm(ui, "Give every cosmetic?", "Each of these players gets every cosmetic that isn't hidden - testing ones too.", move |ui| {
            each(ui, targets, Arc::new(|s, t| s.admin_grant_all(t)), output);
        });
    });
    let days = ui.text_field("");
    ui.set_prompt_text(days, "Velo+ days");
    ui.set_pref_width(days, 110.0);
    let plus = widgets::button(ui, "Give Velo+", &["primary-button"]);
    ui.on_action(plus, move |ui, _| {
        let digits: String = ui.get_text(days).chars().filter(char::is_ascii_digit).collect();
        match digits.parse::<i32>() {
            Ok(value) => each(ui, targets, Arc::new(move |s, t| s.admin_plus(t, value)), output),
            Err(_) => ui.set_text(output, "Velo+: number of days"),
        }
    });
    let actions = ui.flow(8.0, 8.0, &[amount, coins, item, give, give_all, days, plus]);
    ui.set_row_valignment(actions, VPos::Center);
    ui.vbox(8.0, &[targets, actions, output])
}

fn each(ui: &mut Ui, field: NodeId, action: PerTarget, output: NodeId) {
    let targets: Vec<String> = ui.get_text(field).split(|c: char| c == ',' || c.is_whitespace()).filter(|p| !p.trim().is_empty()).map(|p| p.trim().to_string()).collect();
    if targets.is_empty() {
        return ui.set_text(output, "Enter at least one player");
    }
    ui.set_text(output, "Working...");
    let store = app().net.store.clone();
    widgets::background(
        ui,
        move || {
            let mut text = String::new();
            for target in &targets {
                match action(&store, target) {
                    Ok(v) => text.push_str(&format!("{}: ok, {} coins\n", str_or(&v, "username", ""), grouped(int_of(&v, "balance")))),
                    Err(e) => text.push_str(&format!("{target}: {}\n", e.message)),
                }
            }
            text.trim().to_string()
        },
        move |ui, text| {
            if ui.exists(output) {
                ui.set_text(output, &text);
            }
        },
    );
}
