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
        "99-smoke" => {
            for page in PAGES {
                app.navigate(ui, page);
                for _ in 0..40 {
                    ui.pulse(Some(16.0));
                    std::thread::sleep(std::time::Duration::from_millis(2));
                }
                eprintln!("smoke: {page}");
            }
        }
        _ => return false,
    }
    true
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
    let app = app.clone();
    let tick = ui.timeline(vec![KeyFrame::new(900.0, vec![]).with_action(move |ui| {
        let shell = app.shell();
        // the splash first
        if ui.opacity(shell.root) < 1.0 {
            waited.set(waited.get() + 1);
            if waited.get() > 40 {
                eprintln!("smoke: the launcher never left the splash");
                let _ = std::fs::write(out.join("smoke.txt"), "FAIL splash\n");
                ui.exit();
            }
            return;
        }
        let i = next.get();
        if i > 0 {
            let _ = ui.save_png(shell.win, &out.join(format!("{:02}-{}.png", i - 1, PAGES[i - 1])));
        }
        if i >= PAGES.len() {
            let _ = std::fs::write(out.join("smoke.txt"), format!("OK {} pages\n", PAGES.len()));
            ui.exit();
            return;
        }
        eprintln!("smoke: {}", PAGES[i]);
        app.navigate(ui, PAGES[i]);
        next.set(i + 1);
    })]);
    ui.set_cycle_count(tick, INDEFINITE);
    ui.play(tick);
}
