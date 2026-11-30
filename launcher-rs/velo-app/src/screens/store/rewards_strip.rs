//! `ui/RewardsStrip`: free coins right where people shop - today's login reward and the three quests with progress
//! and Claim buttons, and a link to the Velo Coins page. Loads in the background; hidden when signed out.

use crate::app::app;
use crate::screens::kit;
use crate::widgets;
use serde_json::Value;
use std::rc::Rc;
use velo_ui::glass::glass;
use velo_ui::prelude::*;

pub fn build(ui: &mut Ui, open_coins: Rc<dyn Fn(&mut Ui)>) -> NodeId {
    let holder = ui.vbox(0.0, &[]);
    ui.set_shown(holder, false);
    load(ui, holder, open_coins);
    holder
}

fn load(ui: &mut Ui, holder: NodeId, open_coins: Rc<dyn Fn(&mut Ui)>) {
    if !app().net.store.connected() {
        return;
    }
    let store = app().net.store.clone();
    widgets::background(
        ui,
        move || store.rewards().ok(),
        move |ui, r| {
            let Some(r) = r.filter(|_| ui.exists(holder)) else { return };
            let strip = strip(ui, &r, holder, open_coins);
            ui.rebuild(holder, &[strip]);
            ui.set_shown(holder, true);
        },
    );
}

fn i(v: &Value, k: &str) -> i64 {
    v.get(k).and_then(Value::as_i64).unwrap_or(0)
}

fn b(v: &Value, k: &str) -> bool {
    v.get(k).and_then(Value::as_bool).unwrap_or(false)
}

fn s<'a>(v: &'a Value, k: &str) -> &'a str {
    v.get(k).and_then(Value::as_str).unwrap_or("")
}

fn strip(ui: &mut Ui, r: &Value, holder: NodeId, open_coins: Rc<dyn Fn(&mut Ui)>) -> NodeId {
    let mut claimable = 0;
    let row = ui.hbox(10.0, &[]);
    ui.set_alignment(row, Pos::CenterLeft);

    // login reward
    let claimed = b(r, "loginClaimed");
    let can = b(r, "loginClaimable");
    if can {
        claimable += 1;
    }
    let words = if claimed { "Claimed".to_string() } else if can { format!("Claim +{}", i(r, "loginCoins")) } else { "Play 5 min".into() };
    let login = button(ui, &words, can);
    let open = open_coins.clone();
    ui.on_action(login, move |ui, _| claim(ui, login, None, holder, open.clone()));
    let sub = format!("Day {} in a row", i(r, "streak") + i64::from(claimed));
    let t = tile(ui, "Daily reward", &sub, 1.0, login);
    ui.add(row, t);

    // today's quests
    for q in r.get("quests").and_then(Value::as_array).cloned().unwrap_or_default() {
        let progress = i(&q, "progress");
        let target = i(&q, "target").max(1);
        let done = b(&q, "claimed");
        let can = b(&q, "claimable");
        if can {
            claimable += 1;
        }
        let id = s(&q, "id").to_string();
        let coins = i(&q, "coins");
        let words = if done { "Done".to_string() } else if can { format!("Claim +{coins}") } else { format!("+{coins}") };
        let button = button(ui, &words, can);
        let open = open_coins.clone();
        ui.on_action(button, move |ui, _| claim(ui, button, Some(id.clone()), holder, open.clone()));
        let sub = if q.get("hint").is_some_and(|h| !h.is_null()) { s(&q, "hint").to_string() } else { format!("{} / {}", compact(progress), compact(target)) };
        let t = tile(ui, s(&q, "title"), &sub, (progress as f64 / target as f64).min(1.0), button);
        ui.add(row, t);
    }

    let title = ui.label(&if claimable > 0 { format!("Free coins waiting: {claimable}") } else { "Free coins every day".to_string() });
    ui.set_style(title, "-fx-text-fill: -velo-text; -fx-font-size: 14px; -fx-font-weight: bold;");
    let resets = i(r, "resetsInSeconds");
    let sub = ui.label(&format!("Daily reward + 3 quests, new ones in {}h {}m", resets / 3600, (resets % 3600) / 60));
    ui.set_style(sub, "-fx-text-fill: -velo-text-3; -fx-font-size: 11px;");
    let more = widgets::button(ui, "All free coins  \u{203a}", &["ghost-button"]);
    let open = open_coins.clone();
    ui.on_action(more, move |ui, _| open(ui));
    let grow = widgets::hspacer(ui);
    let names = ui.vbox(2.0, &[title, sub]);
    let head = ui.hbox(10.0, &[names, grow, more]);
    ui.set_alignment(head, Pos::CenterLeft);

    let boxed = ui.vbox(10.0, &[head, row]);
    ui.set_padding(boxed, (14.0, 16.0, 14.0, 16.0));
    // glass like every panel; gold only on the edge while something waits
    ui.add_class(boxed, "rewards-strip");
    let edge = if claimable > 0 { "rgba(247,192,74,0.5)" } else { "rgba(255,255,255,0.12)" };
    ui.set_style(boxed, &format!("-fx-border-color: {edge};"));
    ui.run_later(move |ui| {
        if ui.exists(boxed) {
            glass::install(ui, boxed, 22.0);
        }
    });
    boxed
}

fn tile(ui: &mut Ui, name: &str, sub: &str, progress: f64, action: NodeId) -> NodeId {
    let n = ui.label(name);
    ui.set_style(n, "-fx-text-fill: -velo-text; -fx-font-size: 12px; -fx-font-weight: bold;");
    ui.set_max_width(n, 150.0);
    let s = ui.label(sub);
    ui.set_style(s, "-fx-text-fill: -velo-text-3; -fx-font-size: 11px;");
    let track = ui.region();
    ui.set_pref_height(track, 4.0);
    ui.set_max_height(track, 4.0);
    ui.set_style(track, "-fx-background-color: rgba(255,255,255,0.08); -fx-background-radius: 2;");
    let fill = ui.region();
    ui.set_pref_height(fill, 4.0);
    ui.set_max_height(fill, 4.0);
    ui.set_style(fill, "-fx-background-color: -velo-gold; -fx-background-radius: 2;");
    let bar = ui.stack(&[track, fill]);
    ui.set_alignment(bar, Pos::CenterLeft);
    ui.set_max_width(fill, 0.0);
    let share = progress.clamp(0.0, 1.0);
    ui.listen(bar, Prop::Width, move |ui, bar| {
        let w = ui.width(bar);
        ui.set_max_width(fill, w * share);
    });
    let text = ui.vbox(4.0, &[n, s, bar]);
    ui.set_hgrow(text, Priority::Always);
    ui.set_min_width(action, USE_PREF_SIZE);
    let t = ui.hbox(10.0, &[text, action]);
    ui.set_alignment(t, Pos::CenterLeft);
    ui.set_padding(t, (10.0, 12.0, 10.0, 12.0));
    ui.set_style(t, "-fx-background-color: rgba(0,0,0,0.25); -fx-background-radius: 10;");
    ui.set_hgrow(t, Priority::Always);
    ui.set_min_width(t, 0.0);
    t
}

fn button(ui: &mut Ui, text: &str, primary: bool) -> NodeId {
    let b = widgets::button(ui, text, &[if primary { "buy-button" } else { "ghost-button" }]);
    ui.set_disable(b, !primary);
    b
}

fn claim(ui: &mut Ui, button: NodeId, quest: Option<String>, holder: NodeId, open_coins: Rc<dyn Fn(&mut Ui)>) {
    ui.set_disable(button, true);
    let store = app().net.store.clone();
    kit::run(
        ui,
        move || {
            match &quest {
                Some(id) => store.claim_quest(id),
                None => store.claim_login(),
            }
            .map_err(|e| e.to_string())
        },
        move |ui, _| load(ui, holder, open_coins),
        move |ui, message| {
            ui.set_text(button, if message.chars().count() > 24 { "Try later" } else { &message });
            ui.set_disable(button, false);
        },
    );
}

fn compact(n: i64) -> String {
    if n >= 10_000 {
        format!("{}k", velo_core::files::java_fixed(n as f64 / 1000.0, 1))
    } else {
        n.to_string()
    }
}
