//! Dev only: the gate steps of the instance / dialog / settings screens (the Java tour's step names).

use crate::app::App;
use crate::data;
use std::rc::Rc;
use velo_ui::prelude::*;

fn first_profile(app: &Rc<App>) -> Option<velo_core::instance::Instance> {
    data::instances(&app.env).into_iter().next()
}

fn tour_sources(clients: &[&str]) -> Vec<velo_core::data::client_import::Source> {
    clients
        .iter()
        .map(|c| velo_core::data::client_import::Source {
            client: (*c).to_string(),
            name: c.split(' ').next().unwrap_or(c).to_string(),
            mc_version: Some("1.21.11".into()),
            loader: Some("fabric".into()),
            game_dir: None,
            mods_dir: None,
            resource_packs_dir: None,
            shader_packs_dir: None,
        })
        .collect()
}

/// The release the Java tour pretends is waiting: this version.
fn tour_release(app: &Rc<App>) -> velo_system::update_service::Release {
    velo_system::update_service::Release {
        version: app.env.app_version.clone(),
        notes: String::new(),
        page_url: String::new(),
        launcher_newer: true,
        installer: None,
        mod_assets: Vec::new(),
        app_zip: None,
    }
}

/// Opens what the Java tour step `name` opens. False when the step is not one of these.
pub fn step(app: &Rc<App>, ui: &mut Ui, name: &str) -> bool {
    match name {
        "02-profile" => {
            let Some(instance) = first_profile(app) else { return false };
            crate::screens::instance::show(app, ui, &instance);
        }
        "06-servers" => app.navigate(ui, "servers"),
        "09-crash" => {
            app.navigate(ui, "home");
            let demo = velo_core::instance::Instance {
                id: Some("tour-demo".into()),
                name: Some("AsteriaSMP".into()),
                mc_version: Some("26.2".into()),
                ..Default::default()
            };
            let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64);
            crate::screens::crash_report::show(ui, demo, 1, now, None, Rc::new(|_, _| {}));
        }
        "10d-bugreport" => {
            app.navigate(ui, "home");
            crate::screens::bug_report::show(ui, None, None, None);
        }
        "23-update-popup" => {
            app.navigate(ui, "home");
            crate::screens::update_popup::show_ready(ui, &tour_release(app));
        }
        "23b-update-available" => {
            let layers = app.shell().layers;
            for n in ui.children(layers) {
                if ui.has_class(n, "update-overlay") {
                    ui.remove(layers, n);
                    ui.dispose(n);
                }
            }
            let release = tour_release(app);
            let post = crate::screens::update_popup::post_for(app.news_feed().as_ref(), &release.version);
            let actions = crate::screens::update_popup::actions(&release, false);
            crate::screens::update_popup::show(
                ui,
                post.as_ref(),
                "UPDATE AVAILABLE",
                &format!("{}  \u{2192}  {}", app.env.app_version, release.version),
                &format!("Velo Client {}", release.version),
                "",
                "Takes about a minute. Your profiles and settings stay as they are.",
                actions,
            );
        }
        "41-launcher-tour" => {
            let at = velo_system::flags::get("velo.tourLauncherTour").and_then(|v| v.parse().ok()).unwrap_or(0);
            crate::screens::launcher_tour::start(app, ui, at)
        }
        step if step.starts_with("13-minsize-") => {
            ui.set_window_size(app.shell().win, 1240.0, 790.0);
            app.navigate(ui, step.trim_start_matches("13-minsize-"));
        }
        step if step.starts_with("03c-customize-") => {
            crate::screens::customize::tour_tab(step.trim_start_matches("03c-customize-"));
            app.navigate(ui, "customize");
        }
        "10b-dialog-server" => {
            crate::screens::servers::edit_dialog(ui, "Add Server", "", "", 25565, None, |_, _| {});
        }
        "10-dialog-profile" => {
            crate::screens::instance_edit::show(ui, "New profile", "", None, None, |_, _| {});
        }
        "09-switch" => app.navigate(ui, "client-import"),
        "08-themes" => app.navigate(ui, "themes"),
        "09b-firstrun" => {
            app.navigate(ui, "home");
            let mut found = velo_core::data::client_import::detect(&app.env);
            if found.is_empty() {
                found = tour_sources(&["Lunar Client", "Minecraft Launcher"]);
            }
            crate::screens::onboarding::show_at_step(ui, found, 0);
        }
        step if step.starts_with("09c-firstrun-step") => {
            let index = step.trim_start_matches("09c-firstrun-step").parse().unwrap_or(1);
            let shell = app.shell();
            for n in ui.children(shell.layers) {
                if ui.has_class(n, "modal-scrim") {
                    ui.remove(shell.layers, n);
                    ui.dispose(n);
                }
            }
            app.navigate(ui, "home");
            crate::screens::onboarding::show_at_step(ui, tour_sources(&["Lunar Client", "Modrinth App"]), index);
        }
        "09d-menu-look-dialog" => {
            app.navigate(ui, "home");
            crate::screens::menu_theme::ask_once(ui);
        }
        "09e-menu-look-chain" => {
            app.navigate(ui, "home");
            crate::screens::screen_style::ask_once_then(ui, |ui| {
                crate::widgets::later(ui, 400.0, crate::screens::menu_theme::ask_once);
            });
        }
        "09f-menu-look-chain-second" => {
            // the menus question answered and closed: the look question follows on its own
            app.navigate(ui, "home");
            crate::screens::screen_style::save(true);
            crate::screens::screen_style::ask_once_then(ui, |ui| {
                crate::widgets::later(ui, 400.0, crate::screens::menu_theme::ask_once);
            });
        }
        "10c-dialog-confirm" => {
            // the Java tour shows the dialog over the page of the step before
            app.navigate(ui, "client-import");
            let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Confirmation);
            dialog.header_text = Some("Delete \"AsteriaSMP\"?".into());
            dialog.content_text = Some("Its mods, worlds and settings are removed from this PC. This can't be undone.".into());
            ui.show_alert(app.shell().win, dialog, |_, _| {});
        }
        _ => return false,
    }
    true
}

/// `-Dvelo.gateScript=<file>`: the steps the Java tour doesn't have (gate/app/DumpLauncher.java `drive`): per line
/// "name action;action" with text:Label[#n], class:name[#n], wait:ms and close.
pub fn script(app: &Rc<App>, ui: &mut Ui, out: &std::path::Path) {
    let Some(file) = velo_system::flags::get("velo.gateScript") else { return };
    let Ok(text) = std::fs::read_to_string(file) else { return };
    let win = app.shell().win;
    // the Java driver starts on Home
    app.navigate(ui, "home");
    pulse(ui, 6000);
    for line in text.lines().filter(|l| !l.trim().is_empty() && !l.starts_with('#')) {
        let Some((name, actions)) = line.split_once(' ') else { continue };
        for action in actions.split(';') {
            if let Some(ms) = action.strip_prefix("wait:") {
                pulse(ui, ms.parse().unwrap_or(0));
                continue;
            }
            // snap:<name> - a picture right now (mid-animation); quick:<action> - no settle time after it
            if let Some(shot) = action.strip_prefix("snap:") {
                if let Err(e) = ui.save_png(win, &out.join(format!("{shot}.png"))) {
                    eprintln!("{shot}: {e}");
                }
                continue;
            }
            if let Some(quick) = action.strip_prefix("quick:") {
                act(ui, win, quick);
                continue;
            }
            act(ui, win, action);
            pulse(ui, 900);
        }
        pulse(ui, 2600);
        if let Err(e) = ui.save_png(win, &out.join(format!("{name}.png"))) {
            eprintln!("{name}: {e}");
        }
        let bounds = ui.dump_bounds(win);
        let _ = std::fs::write(out.join(format!("{name}.json")), bounds.to_string());
    }
}

fn pulse(ui: &mut Ui, ms: u32) {
    for _ in 0..ms / 16 {
        ui.pulse(Some(16.0));
        std::thread::sleep(std::time::Duration::from_millis(2));
    }
}

pub(crate) fn act(ui: &mut Ui, win: WindowId, action: &str) {
    if action == "close" {
        ui.key_event(win, KeyCode::Escape, true, Modifiers::default());
        ui.key_event(win, KeyCode::Escape, false, Modifiers::default());
        return;
    }
    if action == "enter" {
        ui.key_event(win, KeyCode::Enter, true, Modifiers::default());
        ui.key_event(win, KeyCode::Enter, false, Modifiers::default());
        return;
    }
    // the world and the figures build up again, to look at the arrival
    if action == "rebuild" {
        crate::app::app().shell().place.clone().rebuild(ui);
        return;
    }
    // gate/flows: the calendar's door and present (the same hooks Java's FlowDump calls)
    if action == "advent-door" || action == "advent-gift" {
        if action == "advent-door" { crate::screens::advent::tour_open_today(ui) } else { crate::screens::advent::tour_click_gift(ui) }
        return;
    }
    let Some((kind, want)) = action.split_once(':') else { return };
    if kind == "servers" {
        crate::app::app().navigate(ui, "servers");
        return;
    }
    // Hold the pointer across screenshots to verify the insertion preview.
    if kind == "drag-server" {
        let Some((from, to)) = want.split_once(',') else { return };
        let (Ok(from), Ok(to)) = (from.parse::<usize>(), to.parse::<usize>()) else { return };
        let (_, ids) = ui.dump_bounds_ids(win);
        let cards: Vec<_> = ids.into_iter().filter(|&id| ui.has_class(id, "srv-row") && ui.is_visible(id))
            .map(|id| ui.bounds_in_scene(id)).collect();
        let (Some(a), Some(b)) = (cards.get(from), cards.get(to)) else { return };
        ui.pointer_moved(win, Some((a.x + a.w * 0.4, a.y + a.h * 0.5)));
        ui.pointer_button(win, MouseButton::Primary, true, Modifiers::default());
        ui.pointer_moved(win, Some((b.x + b.w * 0.44, b.y + b.h * 0.6)));
        return;
    }
    // scroll:x,y,dy - the wheel over a point
    if kind == "scroll" {
        let v: Vec<f64> = want.split(',').filter_map(|n| n.parse().ok()).collect();
        let [x, y, dy] = v[..] else { return };
        ui.pointer_moved(win, Some((x, y)));
        ui.pointer_scroll(win, 0.0, dy, Modifiers::default());
        return;
    }
    // drag:x1,y1,x2,y2 - press, move, release (turning a 3D view)
    if kind == "drag" {
        let v: Vec<f64> = want.split(',').filter_map(|n| n.parse().ok()).collect();
        let [x1, y1, x2, y2] = v[..] else { return };
        ui.pointer_moved(win, Some((x1, y1)));
        ui.pointer_button(win, MouseButton::Primary, true, Modifiers::default());
        ui.pointer_moved(win, Some((x2, y2)));
        ui.pointer_button(win, MouseButton::Primary, false, Modifiers::default());
        return;
    }
    // nav:page - open a page; click:x,y - press at a scene point (read it off a picture); hover:x,y
    // demo:friends / demo:party - the social demo data in the real window loop (party: a fake party of three)
    if kind == "demo" {
        let net = &crate::app::app().net;
        crate::gate_b::load_friends_demo(net);
        if want == "party" {
            net.social.load_demo_party(Some(serde_json::json!({
                "members": [
                    {"uuid": "00000000000040008000000000000001", "name": "TestPlayer", "online": true, "leader": true, "activity": "launcher"},
                    {"uuid": "069a79f444e94726a5befca90e38aaf5", "name": "Notch", "online": true, "activity": "server", "detail": "play.hypixel.net"}
                ],
                "invited": [{"uuid": "61699b2ed3274a019f1e0ea8c3f06bc6", "name": "Dinnerbone", "online": true}],
                "chat": [
                    {"kind": "system", "time": 1766400000000i64, "text": "Notch joined the party"},
                    {"from": "069a79f444e94726a5befca90e38aaf5", "name": "Notch", "time": 1766400060000i64, "text": "ready when you are"}
                ]
            })));
        }
        return;
    }
    // item:<store item id> - that item on the figure in the Store
    if kind == "item" {
        crate::screens::store::view::tour_item(ui, want);
        return;
    }
    // fakegame:server - a stand-in process registered as a running game of the first profile
    if kind == "fakegame" {
        let app = crate::app::app();
        let Some(instance) = crate::data::instances(&app.env).into_iter().next() else { return };
        let Ok(child) = std::process::Command::new("sleep").arg("120").spawn() else { return };
        let process = velo_system::process::GameProcess::adopt(child);
        let result = velo_system::game::LaunchResult { process, log_file: app.env.root.join("fake.log"), run_id: "gate".into(), engine: false, engine_failed: false };
        app.games.register(instance, &result, Some(want).filter(|w| !w.is_empty()));
        return;
    }
    if kind == "nav" {
        crate::app::app().navigate(ui, want);
        return;
    }
    if kind == "click" || kind == "hover" {
        let v: Vec<f64> = want.split(',').filter_map(|p| p.trim().parse().ok()).collect();
        if let [x, y] = v[..] {
            ui.pointer_moved(win, Some((x, y)));
            if kind == "click" {
                ui.pointer_button(win, MouseButton::Primary, true, Modifiers::default());
                ui.pointer_button(win, MouseButton::Primary, false, Modifiers::default());
            }
        }
        return;
    }
    // press:x,y - hold the button there (then hover: drags, release: drops)
    if kind == "press" {
        let v: Vec<f64> = want.split(',').filter_map(|p| p.trim().parse().ok()).collect();
        if let [x, y] = v[..] {
            ui.pointer_moved(win, Some((x, y)));
            ui.pointer_button(win, MouseButton::Primary, true, Modifiers::default());
        }
        return;
    }
    if kind == "release" {
        ui.pointer_button(win, MouseButton::Primary, false, Modifiers::default());
        return;
    }
    // wheel:x,y,dy - one wheel notch(es) at a scene point (dy < 0 scrolls down); scrolls: prints every scroll pane's value
    if kind == "wheel" {
        let v: Vec<f64> = want.split(',').filter_map(|p| p.trim().parse().ok()).collect();
        if let [x, y, dy] = v[..] {
            ui.pointer_moved(win, Some((x, y)));
            ui.pointer_scroll_with(win, 0.0, dy, Modifiers::default(), false);
        }
        return;
    }
    // wheelmeasure:x,y,dy - one notch (dy = -120 is 3 notches of 40), then the first pane under the pointer is sampled every
    // 16 ms of real time: prints the pixels it moved, and when it passed 90 % of where it ended up
    if kind == "wheelmeasure" {
        let v: Vec<f64> = want.split(',').filter_map(|p| p.trim().parse().ok()).collect();
        let [x, y, dy] = v[..] else { return };
        let (nodes, ids) = ui.dump_bounds_ids(win);
        let pane = nodes.as_array().into_iter().flatten().zip(ids).find(|(n, _)| n["t"].as_str() == Some("ScrollPane") && n["v"].as_bool() == Some(true) && n["h"].as_f64().unwrap_or(0.0) > 300.0).map(|(_, id)| id);
        let Some(pane) = pane else { return };
        let range = |ui: &Ui| {
            let c = ui.content(pane).map_or(0.0, |c| ui.layout_bounds(c).h);
            (c - ui.viewport_bounds(pane).h).max(1.0)
        };
        let before = ui.vvalue(pane) * range(ui);
        ui.pointer_moved(win, Some((x, y)));
        let start = std::time::Instant::now();
        ui.pointer_scroll_with(win, 0.0, dy, Modifiers::default(), false);
        let mut samples = Vec::new();
        for _ in 0..40 {
            ui.pulse(Some(16.0));
            std::thread::sleep(std::time::Duration::from_millis(16));
            samples.push((start.elapsed().as_secs_f64() * 1000.0, ui.vvalue(pane) * range(ui) - before));
        }
        let end = samples.last().map_or(0.0, |s| s.1);
        let at90 = samples.iter().find(|s| s.1 >= end * 0.9).map_or(-1.0, |s| s.0);
        eprintln!("gate wheelmeasure: moved {end:.1} px, 90% after {at90:.0} ms, samples {:?}", samples.iter().take(8).map(|s| (s.0.round(), s.1.round())).collect::<Vec<_>>());
        return;
    }
    if kind == "scrolls" {
        let (nodes, ids) = ui.dump_bounds_ids(win);
        let mut line = String::new();
        for (n, id) in nodes.as_array().into_iter().flatten().zip(ids) {
            if n["t"].as_str() == Some("ScrollPane") && n["v"].as_bool() == Some(true) {
                line.push_str(&format!(" [{} {:?} h={} v={:.3}]", n["p"].as_str().unwrap_or(""), id, n["h"], ui.vvalue(id)));
            }
        }
        // where the first cell really is (a value that isn't drawn would show here)
        let first = nodes.as_array().into_iter().flatten().find(|n| n["c"].as_array().is_some_and(|c| c.iter().any(|c| c.as_str().is_some_and(|c| c.starts_with("locker-cell")))));
        eprintln!("gate scrolls {want}:{line} first cell y={}", first.map_or(String::from("-"), |n| n["y"].to_string()));
        return;
    }
    // turn:radians - the camera of the place goes round the player
    if kind == "turn" {
        crate::app::app().shell().place.set_orbit(ui, want.parse().unwrap_or(0.0), 0.0);
        return;
    }
    if kind == "dlg" {
        crate::gate_dialogs::open(ui, want);
        return;
    }
    if kind == "webcode" {
        crate::screens::store::web_code::show(ui, want);
        return;
    }
    // type:field#n=text (gate/flows)
    if kind == "type" {
        crate::gate_flow::type_into(ui, win, want);
        return;
    }
    // chromemax: / chromerestore: - the window button of Java's WindowChrome, which fills the screen's usable area (1920 x 1080 in
    // the virtual KWin); here the maximized state is set without a window manager
    if kind == "chromemax" || kind == "chromerestore" {
        thread_local!(static WINDOWED: std::cell::Cell<(f64, f64)> = const { std::cell::Cell::new((0.0, 0.0)) });
        let on = kind == "chromemax";
        if on {
            WINDOWED.with(|w| w.set(ui.window_size(win)));
        }
        ui.simulate_maximized(win, on);
        let (w, h) = if on { (1920.0, 1080.0) } else { WINDOWED.with(std::cell::Cell::get) };
        ui.set_window_size(win, w, h);
        return;
    }
    // key:B - pressed and held (a release would act on it); key:W - pressed and let go
    if kind == "key" {
        if want == "B" {
            ui.key_event(win, KeyCode::B, true, Modifiers::default());
        } else if want == "W" {
            ui.key_event(win, KeyCode::W, true, Modifiers::default());
            ui.key_event(win, KeyCode::W, false, Modifiers::default());
        } else if let Ok(n @ 1..=9) = want.parse::<usize>() {
            // key:3 - a number key, as the rail's hotbar gets it
            let codes = [KeyCode::Digit1, KeyCode::Digit2, KeyCode::Digit3, KeyCode::Digit4, KeyCode::Digit5, KeyCode::Digit6, KeyCode::Digit7, KeyCode::Digit8, KeyCode::Digit9];
            ui.key_event(win, codes[n - 1], true, Modifiers::default());
            ui.key_event(win, codes[n - 1], false, Modifiers::default());
        }
        return;
    }
    // keys:text - typed into whatever has the focus, as the window's keyboard sends it (press, text, release); no focus
    // is moved first, unlike type:
    if kind == "keys" {
        for c in want.chars() {
            ui.key_event(win, KeyCode::Unknown, true, Modifiers::default());
            ui.text_typed(win, &c.to_string());
            ui.key_event(win, KeyCode::Unknown, false, Modifiers::default());
        }
        let focus = ui.focus_owner(win);
        eprintln!("gate keys: focus {:?} {} text {:?}", focus, focus.map_or("-", |f| ui.type_name(f)), focus.map(|f| ui.get_text(f)));
        return;
    }
    let (want, nth) = match want.rsplit_once('#') {
        Some((w, n)) => (w, n.parse().unwrap_or(0)),
        None => (want, 0usize),
    };
    let dump = ui.dump_bounds(win);
    let nodes = dump.as_array().cloned().unwrap_or_default();
    let visible: std::collections::HashMap<String, bool> =
        nodes.iter().map(|n| (n["p"].as_str().unwrap_or("").to_string(), n["v"].as_bool().unwrap_or(false))).collect();
    let shown = |p: &str| {
        let mut at = String::new();
        p.split('/').all(|part| {
            if !at.is_empty() {
                at.push('/');
            }
            at.push_str(part);
            visible.get(&at).copied().unwrap_or(true)
        })
    };
    let hit = |n: &&serde_json::Value| {
        let matches = if kind == "class" {
            n["c"].as_array().is_some_and(|c| c.iter().any(|c| c.as_str() == Some(want)))
        } else {
            n["text"].as_str() == Some(want)
        };
        matches && shown(n["p"].as_str().unwrap_or(""))
    };
    // popups and dialogs first (the topmost last), then the window
    let mut found: Vec<&serde_json::Value> = nodes.iter().filter(|n| n["p"].as_str().is_some_and(|p| p.starts_with('o'))).filter(hit).collect();
    found.extend(nodes.iter().filter(|n| n["p"].as_str().is_some_and(|p| p.starts_with('0'))).filter(hit));
    let Some(n) = found.get(nth) else {
        eprintln!("gate script: nothing matches {action}");
        return;
    };
    // gate/flows: a button is fired where it is, as Java's driver does (a click would miss one below the fold)
    if velo_system::flags::get("velo.flows").is_some() && crate::gate_flow::press(ui, win, n["p"].as_str().unwrap_or("")) {
        return;
    }
    let at = |k: &str, size: &str| n[k].as_f64().unwrap_or(0.0) + n[size].as_f64().unwrap_or(0.0) / 2.0;
    let (x, y) = (at("x", "w"), at("y", "h"));
    ui.pointer_moved(win, Some((x, y)));
    ui.pointer_button(win, MouseButton::Primary, true, Modifiers::default());
    ui.pointer_button(win, MouseButton::Primary, false, Modifiers::default());
}
