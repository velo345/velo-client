//! Dev only (`-Dvelo.gateTour=<folder>`, run by gate/app/run.sh): the real start without a window, then for every
//! step a picture and the node boxes, as the Java launcher's tour with gate/app/DumpLauncher.java makes them.

use crate::app::{self, Boot};
use std::path::Path;
use std::time::Duration;
use velo_system::flags;
use velo_ui::prelude::*;

/// `ms` of launcher time, with a little real time in between so background work can arrive.
fn pulse(ui: &mut Ui, ms: u32) {
    for _ in 0..ms / 16 {
        ui.pulse(Some(16.0));
        std::thread::sleep(Duration::from_millis(2));
    }
}

fn shoot(ui: &mut Ui, out: &Path, name: &str) {
    let win = app::app().shell().win;
    if let Err(e) = ui.save_png(win, &out.join(format!("{name}.png"))) {
        eprintln!("{name}: {e}");
    }
    let bounds = ui.dump_bounds(win);
    if let Err(e) = std::fs::write(out.join(format!("{name}.json")), bounds.to_string()) {
        eprintln!("{name}: {e}");
    }
}

pub fn run(mut ui: Ui, boot: Boot, out: &Path) -> i32 {
    // never over the owner's own data: the gate runs only in its throwaway home
    if !boot.env.root.to_string_lossy().contains(".cache/velo-rs-gate/app") {
        eprintln!("the gate only runs with HOME inside ~/.cache/velo-rs-gate/app");
        return 2;
    }
    if std::fs::create_dir_all(out).is_err() {
        return 2;
    }
    let app = app::create(&mut ui, boot, true);
    app::begin(&app, &mut ui, Some((1536.0, 940.0)));
    pulse(&mut ui, 200);
    shoot(&mut ui, out, "00-splash");
    pulse(&mut ui, 5000);

    let wanted = flags::get("velo.gateSteps").unwrap_or_else(|| "01-home,01a-library,03-settings".into());
    for step in wanted.split(',') {
        match step {
            "01-home" => app.navigate(&mut ui, "home"),
            "01a-library" => app.navigate(&mut ui, "library"),
            "03-settings" => app.navigate(&mut ui, "settings"),
            "20-popover-profiles" => {
                app.navigate(&mut ui, "home");
                pulse(&mut ui, 2000);
                if let Some(bar) = app.launch_bar() {
                    let play = bar.play_button();
                    crate::shell::menus::show_profile_switcher(&app, &mut ui, play);
                }
            }
            "21-popover-account" => {
                app.navigate(&mut ui, "home");
                pulse(&mut ui, 2000);
                let rail = app.shell().nav_rail;
                crate::shell::menus::show_account_menu(&app, &mut ui, rail.account());
            }
            "22-popover-notifications" => {
                app.navigate(&mut ui, "home");
                pulse(&mut ui, 2000);
                let bar = app.shell().top_bar;
                crate::shell::menus::show_notifications(&app, &mut ui, bar.bell());
            }
            other => {
                if !crate::gate_a::step(&app, &mut ui, other) && !crate::gate_b::step(&app, &mut ui, other) && !crate::gate_c::step(&app, &mut ui, other) {
                    eprintln!("unknown step {other}");
                    continue;
                }
            }
        }
        // (the look steps turn the player by hand: it eases back 4 s after the last touch, so they shoot early)
        // the Java run's pointer sits at the middle of the virtual 1920 x 1080 screen over a window at 192, 70: scene point
        // 768, 470 (gate/app/DumpLauncher.java notes it). Hovered nodes (carousel arrows) are part of the boxes Java dumps
        pulse(&mut ui, if step.starts_with("6") { 400 } else { 5100 });
        let win = app::app().shell().win;
        ui.pointer_moved(win, Some((768.0, 470.0)));
        pulse(&mut ui, 120);
        shoot(&mut ui, out, step);
        crate::shell::popover::hide_current(&mut ui);
    }
    crate::gate_a::script(&app, &mut ui, out);
    0
}
