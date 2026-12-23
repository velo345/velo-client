//! Dev only: the smoke run (every page of the launcher, no panic, no error in the log) and the gate steps of Home,
//! the Advent calendar and the easter eggs.
//!
//! `-Dvelo.gateSteps=99-smoke` visits the pages without a window (gate/app/run.sh); `-Dvelo.smoke=<folder>` does the
//! same in the real window loop and exits (gate/app/smoke.sh, inside a virtual KWin).

use crate::app::App;
use std::cell::Cell;
use std::path::PathBuf;
use std::rc::Rc;
use velo_system::flags;
use velo_ui::prelude::*;

/// Every page `App::navigate` knows (the dialog-only entries last).
pub const PAGES: &[&str] = &[
    "home",
    "library",
    "profile",
    "servers",
    "store",
    "store-featured",
    "plus",
    "coins",
    "referrals",
    "locker",
    "skins",
    "friends",
    "party",
    "clips",
    "news",
    "customize",
    "owner",
    "account",
    "themes",
    "client-import",
    "settings",
    "bug-report",
    "new-profile",
    "home",
];

/// The gate steps of this file. False when `name` is not one of them.
pub fn step(app: &Rc<App>, ui: &mut Ui, name: &str) -> bool {
    match name {
        "99-smoke" => smoke(app, ui),
        // the Advent calendar on the gate's demo data, as the Java tour's steps of the same names
        "40-advent-home" => app.navigate(ui, "home"),
        "40b-advent-calendar" => {
            app.navigate(ui, "home");
            pulse(ui, 800);
            crate::screens::advent::show_from_home(ui, true);
        }
        "40c-advent-present" => crate::screens::advent::tour_open_today(ui),
        "40d-advent-reward" => crate::screens::advent::tour_click_gift(ui),
        // the whole confetti run, caught half way
        "50-konami" => {
            app.navigate(ui, "library");
            pulse(ui, 800);
            konami(app, ui);
        }
        // Home in the arcade: a key press starts it (the real path through the window's filters)
        "30-arcade-world" => {
            app.navigate(ui, "home");
            pulse(ui, 1500);
            press(app, ui, KeyCode::D);
        }
        // the Home player turned by dragging it, as a hand would (`-Dvelo.gateLook`): front, side, back
        "60-look-front" => look(app, ui, 0.0),
        "61-look-side" => look(app, ui, 150.0),
        "62-look-back" => look(app, ui, 150.0),
        "63-look-other-side" => look(app, ui, 150.0),
        _ => return false,
    }
    true
}

/// Home with the 3D player, turned by `dx` pixels of dragging (0.6 degrees each) on top of what the earlier steps did.
fn look(app: &Rc<App>, ui: &mut Ui, dx: f64) {
    if app.active_page() != "home" || crate::screens::home_player::node(ui).is_none() {
        app.navigate(ui, "home");
        pulse(ui, 6000);
    }
    // the wallet (what the account owns) arrives on a connection the offline gate does not have: ask the demo for it
    if !app.net.store.wallet_loaded() {
        let _ = app.net.store.wallet();
        pulse(ui, 4000);
    }
    let Some(node) = crate::screens::home_player::node(ui) else { return };
    if dx == 0.0 {
        return;
    }
    let win = app.shell().win;
    let b = ui.bounds_in_scene(node);
    let (x, y) = (b.x + b.w / 2.0, b.y + b.h / 2.0);
    ui.pointer_moved(win, Some((x, y)));
    ui.pointer_button(win, MouseButton::Primary, true, Modifiers::default());
    for i in 1..=10 {
        ui.pointer_moved(win, Some((x + dx * i as f64 / 10.0, y)));
        ui.pulse(Some(16.0));
    }
    // held there for a second (each wiggle is a touch)
    for i in 0..40 {
        ui.pointer_moved(win, Some((x + dx + if i % 2 == 0 { 0.5 } else { -0.5 }, y)));
        ui.pulse(Some(16.0));
        std::thread::sleep(std::time::Duration::from_millis(3));
    }
    ui.pointer_button(win, MouseButton::Primary, false, Modifiers::default());
    ui.pointer_moved(win, Some((8.0, 8.0)));
}

fn pulse(ui: &mut Ui, ms: u32) {
    for _ in 0..ms / 16 {
        ui.pulse(Some(16.0));
        std::thread::sleep(std::time::Duration::from_millis(1));
    }
}

fn press(app: &Rc<App>, ui: &mut Ui, key: KeyCode) {
    let win = app.shell().win;
    ui.key_event(win, key, true, Modifiers::default());
    ui.key_event(win, key, false, Modifiers::default());
}

fn konami(app: &Rc<App>, ui: &mut Ui) {
    use KeyCode::*;
    for key in [Up, Up, Down, Down, Left, Right, Left, Right, B, A] {
        press(app, ui, key);
    }
}

/// Home's Play card has its button (the card's parts are moved from Home to Home; a freed page must not take them).
fn check_play_card(app: &Rc<App>, ui: &mut Ui, when: &str) {
    let ok = app.launch_bar().is_some_and(|bar| {
        let play = bar.play_button();
        ui.exists(play) && ui.window_of(play).is_some() && ui.is_ancestor(app.content(), play)
    });
    if !ok {
        panic!("smoke: Home has no Play button {when}");
    }
}

/// Everything that can be reached without a pointer, with the animations running (`-Dvelo.motion=true`): a panic ends
/// the process, which is what the smoke script looks for.
fn smoke(app: &Rc<App>, ui: &mut Ui) {
    let out = flags::get("velo.gateTour").map(PathBuf::from);
    let shell = app.shell();
    let count = Cell::new(0);
    let step = |ui: &mut Ui, what: &str, ms: u32| {
        let began = std::time::Instant::now();
        eprintln!("smoke: {what}");
        pulse(ui, ms);
        count.set(count.get() + 1);
        if let Some(out) = &out {
            let name = format!("s{:02}-{}.png", count.get(), what.replace([' ', '+'], "-"));
            let _ = ui.save_png(shell.win, &out.join(name));
        }
        if began.elapsed().as_secs() >= 5 {
            eprintln!("slow: {what} took {} s for {ms} ms of launcher time", began.elapsed().as_secs());
        }
    };
    for page in PAGES {
        app.navigate(ui, page);
        step(ui, page, 700);
        if matches!(*page, "bug-report" | "new-profile") {
            press(app, ui, KeyCode::Escape);
            pulse(ui, 300);
        }
    }
    // page changes faster than their animations: the leaving page is replaced while it still fades
    for _ in 0..3 {
        for page in ["library", "home", "store", "locker", "home", "settings", "home"] {
            app.navigate(ui, page);
            ui.pulse(Some(16.0));
        }
    }
    step(ui, "rapid navigation", 1500);
    app.navigate(ui, "home");
    step(ui, "home again", 2500);
    check_play_card(app, ui, "after page changes");
    assert!(crate::screens::home_player::node(ui).is_some(), "smoke: no 3D player on Home");
    {
        crate::screens::home_player::play_emote(ui, "wave");
        step(ui, "emote on home", 800);
    }
    // popovers
    if let Some(bar) = app.launch_bar() {
        crate::shell::menus::show_profile_switcher(app, ui, bar.play_button());
        step(ui, "profile switcher", 500);
        crate::shell::popover::hide_current(ui);
    }
    let rail = app.shell().nav_rail;
    crate::shell::menus::show_account_menu(app, ui, rail.account());
    step(ui, "account menu", 500);
    crate::shell::popover::hide_current(ui);
    let bar = app.shell().top_bar;
    crate::shell::menus::show_notifications(app, ui, bar.bell());
    step(ui, "notifications", 500);
    crate::shell::popover::hide_current(ui);
    bar.open_search(ui);
    ui.text_typed(app.shell().win, "sur");
    step(ui, "search", 600);
    press(app, ui, KeyCode::Escape);
    // (as in Java, a search field with text in it counts as typing: B and WASD stay with it until it is empty)
    for _ in 0..3 {
        press(app, ui, KeyCode::Backspace);
    }
    press(app, ui, KeyCode::Escape);
    // out of the field, as a click elsewhere would (Up in a focused search field opens its list again)
    ui.request_focus(app.content());
    app.navigate(ui, "library");
    step(ui, "after search", 600);
    // the emote wheel (B held, released) and the Konami code
    app.navigate(ui, "home");
    pulse(ui, 900);
    let win = app.shell().win;
    ui.key_event(win, KeyCode::B, true, Modifiers::default());
    step(ui, "emote wheel", 600);
    ui.key_event(win, KeyCode::B, false, Modifiers::default());
    step(ui, "emote wheel released", 600);
    app.navigate(ui, "library");
    pulse(ui, 600);
    konami(app, ui);
    step(ui, "konami + confetti", 4500);
    // the arcade: start from a key, its menu, back, leave Home
    app.navigate(ui, "home");
    pulse(ui, 900);
    press(app, ui, KeyCode::D);
    step(ui, "arcade started", 2000);
    assert!(crate::screens::home::arcade::playing(), "smoke: a key on Home did not start the arcade");
    press(app, ui, KeyCode::Escape);
    step(ui, "arcade menu", 600);
    press(app, ui, KeyCode::Escape);
    pulse(ui, 400);
    app.navigate(ui, "library");
    step(ui, "left the arcade", 1500);
    assert!(!crate::screens::home::arcade::playing(), "smoke: leaving Home did not stop the arcade");
    app.navigate(ui, "home");
    pulse(ui, 900);
    press(app, ui, KeyCode::Left);
    step(ui, "arcade again", 800);
    crate::screens::home::arcade::dispose(ui);
    step(ui, "arcade disposed", 800);
    // the Advent calendar: open today's door, the present, the reward
    app.navigate(ui, "home");
    pulse(ui, 600);
    crate::screens::advent::show_from_home(ui, true);
    step(ui, "advent calendar", 1500);
    crate::screens::advent::tour_open_today(ui);
    step(ui, "advent door", 2500);
    crate::screens::advent::tour_click_gift(ui);
    step(ui, "advent reward", 3500);
    press(app, ui, KeyCode::Escape);
    step(ui, "advent closed", 600);
    // idle mode: after a while in the background the page is let go; back, it is built again, Play card and player included
    app.navigate(ui, "home");
    pulse(ui, 900);
    app.gate_idle(ui, true);
    step(ui, "idle", 1500);
    assert!(ui.children(app.content()).is_empty(), "smoke: idle mode did not let the page go");
    app.gate_idle(ui, false);
    step(ui, "back from idle", 2500);
    check_play_card(app, ui, "after idle mode");
    assert!(crate::screens::home_player::node(ui).is_some(), "smoke: no 3D player after idle mode");
    // every theme preset, on two pages
    for theme in velo_core::theme::presets() {
        let name = theme.name.clone();
        app.set_theme(ui, theme);
        app.navigate(ui, "settings");
        pulse(ui, 250);
        app.navigate(ui, "home");
        step(ui, &format!("theme {name}"), 400);
        check_play_card(app, ui, "after a theme change");
    }
    eprintln!("smoke: done");
}

/// `-Dvelo.windowScript=<file>` with `-Dvelo.smoke=<folder>`: the gate script (gate_a::script's lines) run in the REAL window
/// loop (virtual KWin, the GPU's 3D path), one step per tick; a picture per line in the folder, then `script.txt` and exit.
pub fn start_window_script(app: &Rc<App>, ui: &mut Ui, file: &str, out: PathBuf) {
    if !app.env.root.to_string_lossy().contains(".cache/velo-rs-gate/app") {
        eprintln!("the window script only runs with HOME inside ~/.cache/velo-rs-gate/app");
        ui.exit();
        return;
    }
    enum Step {
        Act(String),
        Wait(u32),
        Shot(String),
    }
    let _ = std::fs::create_dir_all(&out);
    let mut steps: std::collections::VecDeque<Step> = std::collections::VecDeque::new();
    // 0 for pictures of the startup itself
    steps.push_back(Step::Wait(velo_system::flags::get("velo.windowScriptDelay").and_then(|d| d.parse().ok()).unwrap_or(8000)));
    for line in std::fs::read_to_string(file).unwrap_or_default().lines().filter(|l| !l.trim().is_empty() && !l.starts_with('#')) {
        let Some((name, actions)) = line.split_once(' ') else { continue };
        for action in actions.split(';') {
            if let Some(ms) = action.strip_prefix("wait:") {
                steps.push_back(Step::Wait(ms.parse().unwrap_or(0)));
            } else if let Some(shot) = action.strip_prefix("snap:") {
                steps.push_back(Step::Shot(shot.to_string()));
            } else if let Some(quick) = action.strip_prefix("quick:") {
                steps.push_back(Step::Act(quick.to_string()));
            } else {
                steps.push_back(Step::Act(action.to_string()));
                steps.push_back(Step::Wait(900));
            }
        }
        steps.push_back(Step::Wait(2600));
        steps.push_back(Step::Shot(name.to_string()));
    }
    let steps = std::cell::RefCell::new(steps);
    let wait = Cell::new(0u32);
    let started = Cell::new(false);
    let app = app.clone();
    let tick = ui.timeline(vec![KeyFrame::new(100.0, vec![]).with_action(move |ui| {
        let shell = app.shell();
        if ui.opacity(shell.root) < 1.0 {
            return;
        }
        if !started.replace(true) {
            app.navigate(ui, "home");
        }
        if wait.get() > 0 {
            wait.set(wait.get().saturating_sub(100));
            return;
        }
        let next = steps.borrow_mut().pop_front();
        match next {
            Some(Step::Wait(ms)) => wait.set(ms),
            Some(Step::Act(a)) => crate::gate_a::act(ui, shell.win, &a),
            Some(Step::Shot(name)) => {
                let _ = ui.save_png(shell.win, &out.join(format!("{name}.png")));
            }
            None => {
                let _ = std::fs::write(out.join("script.txt"), "OK\n");
                ui.exit();
            }
        }
    })]);
    ui.set_cycle_count(tick, INDEFINITE);
    ui.play(tick);
}

/// `-Dvelo.smoke=<folder>`: once the launcher is up, one page after the other every second, a picture of each in
/// `<folder>`, then `smoke.txt` and exit. A panic ends the process (the script sees it); a page that fails to open
/// logs through the launcher's own log.
pub fn start_smoke(app: &Rc<App>, ui: &mut Ui, out: PathBuf) {
    if !app.env.root.to_string_lossy().contains(".cache/velo-rs-gate/app") {
        eprintln!("the smoke run only runs with HOME inside ~/.cache/velo-rs-gate/app");
        ui.exit();
        return;
    }
    let _ = std::fs::create_dir_all(&out);
    let next = Rc::new(Cell::new(0usize));
    let waited = Rc::new(Cell::new(0u32));
    let held = Rc::new(Cell::new(0u32));
    let app = app.clone();
    let began = std::time::Instant::now();
    let tick = ui.timeline(vec![KeyFrame::new(900.0, vec![]).with_action(move |ui| {
        let shell = app.shell();
        // the splash first
        if ui.opacity(shell.root) < 1.0 {
            waited.set(waited.get() + 1);
            eprintln!("smoke: waiting for the launcher, tick {} after {:.1} s", waited.get(), began.elapsed().as_secs_f64());
            if waited.get() > 40 {
                eprintln!("smoke: the launcher never left the splash");
                let _ = std::fs::write(out.join("smoke.txt"), "FAIL splash\n");
                ui.exit();
            }
            return;
        }
        let i = next.get();
        // Home may play the player's entrance (the name tag drops in ~1 s after the player is built, the sparks go at
        // 2.4 s): its picture waits two more ticks, else it caught the entrance halfway and showed no tag
        if i > 0 && matches!(PAGES[i - 1], "home" | "locker" | "clips" | "friends") && held.get() < 2 {
            held.set(held.get() + 1);
            return;
        }
        held.set(0);
        if i > 0 {
            let _ = ui.save_png(shell.win, &out.join(format!("{:02}-{}.png", i - 1, PAGES[i - 1])));
        }
        if i >= PAGES.len() {
            let _ = std::fs::write(out.join("smoke.txt"), format!("OK {} pages\n", PAGES.len()));
            ui.exit();
            return;
        }
        // a dialog page's window goes away before the next one (in the picture above it was still open)
        if i > 0 && matches!(PAGES[i - 1], "party" | "bug-report" | "new-profile") {
            press(&app, ui, KeyCode::Escape);
        }
        eprintln!("smoke: {} (at {:.1} s)", PAGES[i], began.elapsed().as_secs_f64());
        if PAGES[i] == "friends" && flags::get("velo.gateFriends").is_some() {
            crate::gate_b::load_friends_demo(&app.net);
        }
        app.navigate(ui, PAGES[i]);
        next.set(i + 1);
    })]);
    ui.set_cycle_count(tick, INDEFINITE);
    ui.play(tick);
}
