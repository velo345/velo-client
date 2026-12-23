//! Dev only: the gate tour's steps for the social / store / news screens (same names as `LauncherApp.runScreenshotTour`).

use crate::app::App;
use crate::screens::locker::view::Slot;
use crate::screens::news::{editor, view};
use std::rc::Rc;
use velo_ui::prelude::*;

/// Runs the step if it is one of these; false when the name is not ours.
pub fn step(app: &Rc<App>, ui: &mut Ui, name: &str) -> bool {
    // `-Dvelo.gateFriends` (with DumpFriends on the Java side): the Friends demo data of `runFriendsDemo`
    if velo_system::flags::get("velo.gateFriends").is_some() && !app.net.social.is_demo() {
        load_friends_demo(&app.net);
    }
    match name {
        "05-store" => app.navigate(ui, "store-featured"),
        "05k-plus" => app.navigate(ui, "plus"),
        "05l-bundles" | "05m-bundle-page" => {
            crate::screens::store::view::show_bundles_for_tour(name == "05m-bundle-page");
            crate::screens::store::view::show(app, ui);
        }
        "05i-auras" => {
            crate::screens::store::view::show_tab(crate::screens::store::view::Page::Auras);
            crate::screens::store::view::show(app, ui);
        }
        "05j-aura" => {
            let all = velo_core::data::auras::all(&app.env);
            let id = velo_system::flags::get("velo.tourAura").unwrap_or_else(|| "storm".into());
            let Some(aura) = all.iter().find(|a| a.id == id) else { return false };
            crate::screens::store::item_pages::show_aura(app, ui, aura);
        }
        // the sale demo (-Dvelo.tourSale=true): the pop-up and the strip on Home, then the coin packs
        "41-sale-home" => crate::screens::store::sale::check(app, ui),
        "41b-sale-coins" => {
            for child in ui.children(app.shell().layers).into_iter().skip(3) {
                ui.dispose(child);
            }
            app.navigate(ui, "coins");
        }
        "04-cosmetics" => app.navigate(ui, "locker"),
        "04g-badges" => locker_tab(app, ui, Slot::Badge),
        "04b-cosmetics-wings" => locker_tab(app, ui, Slot::Wings),
        "04c-cosmetics-auras" => locker_tab(app, ui, Slot::Aura),
        "04d-cosmetics-skins" => locker_tab(app, ui, Slot::Skin),
        "04e-cosmetics-wear" => locker_tab(app, ui, Slot::Wear),
        "04f-cosmetics-emotes" => locker_tab(app, ui, Slot::Emotes),
        "05b-store-item" => {
            let Some(item) = velo_core::data::store_items::all(&app.env).into_iter().next() else { return false };
            crate::screens::store::item_pages::show_cape(app, ui, &item);
        }
        "05e-wings" => {
            let all = velo_core::data::wings::all(&app.env);
            let Some(w) = all.iter().find(|w| w.id == "shadowfang").or_else(|| all.first()).cloned() else { return false };
            crate::screens::store::item_pages::show_wings(app, ui, &w);
        }
        "07-account" => app.navigate(ui, "account"),
        // the dialog is its own window: its picture is saved here, beside the tour's
        "07b-signin" => {
            let win = crate::screens::account::sign_in::demo(app, ui);
            for _ in 0..90 {
                ui.pulse(Some(16.0));
            }
            if let Some(out) = velo_system::flags::get("velo.gateTour") {
                let _ = ui.save_png(win, &std::path::Path::new(&out).join("07b-signin-window.png"));
            }
        }
        "07d-signin-ask" => {
            let win = crate::screens::account::sign_in::demo_browser(app, ui, false);
            for _ in 0..90 {
                ui.pulse(Some(16.0));
            }
            if let Some(out) = velo_system::flags::get("velo.gateTour") {
                let _ = ui.save_png(win, &std::path::Path::new(&out).join("07d-signin-ask-window.png"));
            }
        }
        "07c-signin-browser" => {
            let win = crate::screens::account::sign_in::demo_browser(app, ui, true);
            for _ in 0..90 {
                ui.pulse(Some(16.0));
            }
            if let Some(out) = velo_system::flags::get("velo.gateTour") {
                let _ = ui.save_png(win, &std::path::Path::new(&out).join("07c-signin-browser-window.png"));
            }
        }
        "05c-friends" => app.navigate(ui, "friends"),
        "05g-party" => app.navigate(ui, "party"),
        "05f-clips" => app.navigate(ui, "clips"),
        // the Advent calendar with the demo data (nothing is claimed): the window, today's door, the present
        "40b-advent-calendar" => {
            let Ok(calendar) = app.net.store.advent() else { return false };
            let host = crate::screens::advent::Host { open_locker: Rc::new(|_| {}), rewards_changed: Rc::new(|_| {}) };
            crate::screens::advent::show(ui, calendar, host, None);
        }
        "40c-advent-present" => crate::screens::advent::tour_open_today(ui),
        "40d-advent-reward" => crate::screens::advent::tour_click_gift(ui),
        "05h-owner" | "08c-owner" => app.navigate(ui, "owner"),
        "08d-owner-bundles" | "08e-owner-bundle-edit" => {
            crate::screens::owner::show_bundles_tab(name == "08e-owner-bundle-edit");
            app.navigate(ui, "owner");
        }
        // the Tester window is its own window: its picture is saved beside the tour's (`<step>-window`)
        "tw-plan" | "tw-report" | "tw-mine" | "tw-known" | "tw-logs" | "tw-results" => {
            crate::screens::tester::open(app, ui);
            crate::screens::tester::show(ui, &name[3..]);
            for _ in 0..90 {
                ui.pulse(Some(16.0));
            }
            let (Some(win), Some(out)) = (crate::screens::tester::window(), velo_system::flags::get("velo.gateTour")) else { return false };
            let out = std::path::Path::new(&out);
            let _ = ui.save_png(win, &out.join(format!("{name}-window.png")));
            let _ = std::fs::write(out.join(format!("{name}-window.json")), ui.dump_bounds(win).to_string());
        }
        "05d-coins" => app.navigate(ui, "coins"),
        "08b-referrals" => app.navigate(ui, "referrals"),
        "01b-news" => view::show_news(app, ui),
        "01c-news-post" => {
            let Some(post) = first_post(app) else { return false };
            view::show_news_post(app, ui, &post);
        }
        "01d-news-editor" => {
            let Some(post) = first_post(app) else { return false };
            let page = editor::build(app, ui, Some(&post));
            app.set_content(ui, page);
        }
        _ => return false,
    }
    true
}

fn first_post(app: &Rc<App>) -> Option<serde_json::Value> {
    let feed = app.net.news.cached_feed()?;
    crate::screens::home::news::banner_posts(&feed).into_iter().next()
}

pub fn load_friends_demo(net: &velo_net::Net) {
    use velo_net::social::{Friend, FriendRequest, Me, State};
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64);
    let rows = [
        ("069a79f444e94726a5befca90e38aaf5", "Notch", Some("server"), Some("play.hypixel.net")),
        ("853c80ef3c3749fdaa49938b674adae6", "jeb_", Some("singleplayer"), Some("Survival Island")),
        ("61699b2ed3274a019f1e0ea8c3f06bc6", "Dinnerbone", Some("launcher"), None),
        ("e6b5c088068044df9e1b9bf11792291b", "Grumm", None, None),
    ];
    let friends = rows
        .iter()
        .map(|(uuid, name, kind, detail)| Friend {
            uuid: uuid.to_string(),
            username: name.to_string(),
            online: kind.is_some(),
            activity: kind.map(|k| velo_net::social::launcher_social::Activity { kind: Some(k.into()), detail: detail.map(str::to_string) }),
            last_seen: now - 3 * 3_600_000,
            unread: if *name == "jeb_" { 2 } else { 0 },
        })
        .collect();
    let state = State {
        me: Some(Me { uuid: "00000000000040008000000000000001".into(), username: "TestPlayer".into(), invisible: false }),
        friends,
        incoming: vec![FriendRequest { uuid: "7125ba8b1c864508b92bb5c042ccfe2b".into(), username: "KrisJelbring".into(), time: now - 300_000 }],
        ..Default::default()
    };
    let talk = |from: &str, to: &str, text: &str, ago: i64| serde_json::from_value::<velo_net::social::Message>(serde_json::json!({"from": from, "to": to, "text": text, "time": now - ago * 60_000})).unwrap();
    let (me, jeb) = ("00000000000040008000000000000001", "853c80ef3c3749fdaa49938b674adae6");
    let conversation = vec![talk(jeb, me, "you on tonight?", 9), talk(me, jeb, "yeah, give me 10 min", 8), talk(jeb, me, "cool, I'm on Survival Island. Bring the iron we had left over from last time", 2)];
    net.social.load_demo(state, [(jeb.to_string(), conversation)].into());
}

fn locker_tab(app: &Rc<App>, ui: &mut Ui, slot: Slot) {
    crate::screens::locker::view::show_tab(slot);
    app.navigate(ui, "locker");
}
