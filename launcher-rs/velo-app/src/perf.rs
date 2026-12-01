//! `-Dvelo.perfTour=<home idle s>,<static idle s>` with `VELO_PERF=<file>` (gate/perf): after start, idles on Home,
//! visits every page, idles on a page with nothing moving, and quits through the window's own exit. All timing is
//! read from the perf file and `/proc` by `gate/perf/run.sh`; the thread sleeps between steps, so the tour itself
//! causes no wake-ups while it idles. Dev tool, like the Java launcher's `-Dvelo.startupProbe` / `-Dvelo.launcherFps`.

use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;
use velo_ui::perf::mark;
use velo_ui::prelude::*;

static HOME_BUILT: AtomicBool = AtomicBool::new(false);

/// `finish_startup` is through: Home is built, the splash is lifting.
pub fn home_built() {
    mark("home_built");
    HOME_BUILT.store(true, Ordering::SeqCst);
}

/// Pages of the tour: the real pages, without the two dialogs of `gate_c::PAGES`.
fn pages() -> impl Iterator<Item = &'static str> {
    crate::gate_c::PAGES.iter().copied().filter(|p| !matches!(*p, "bug-report" | "new-profile"))
}

pub fn start(ui: &mut Ui) {
    let Some(spec) = velo_system::flags::get("velo.perfTour") else { return };
    if !velo_ui::perf::enabled() {
        return;
    }
    let mut seconds = spec.split(',').filter_map(|s| s.trim().parse::<u64>().ok());
    let (home_idle, static_idle) = (seconds.next().unwrap_or(60), seconds.next().unwrap_or(30));
    let handle = ui.handle();
    let _ = std::thread::Builder::new().name("perf-tour".into()).spawn(move || {
        while !HOME_BUILT.load(Ordering::SeqCst) {
            std::thread::sleep(Duration::from_millis(50));
        }
        std::thread::sleep(Duration::from_millis(2500));
        mark("idle_home_start");
        std::thread::sleep(Duration::from_secs(home_idle));
        mark("idle_home_end");
        for page in pages() {
            handle.run_later(move |ui| {
                velo_ui::render_gate::touch(ui);
                mark(format!("nav {page}"));
                crate::app::app().navigate(ui, page);
                mark(format!("nav_done {page}"));
            });
            std::thread::sleep(Duration::from_millis(2500));
        }
        mark("tour_end");
        handle.run_later(|ui| {
            velo_ui::render_gate::touch(ui);
            crate::app::app().navigate(ui, "settings");
        });
        std::thread::sleep(Duration::from_millis(3000));
        mark("idle_static_start");
        std::thread::sleep(Duration::from_secs(static_idle));
        mark("idle_static_end");
        handle.run_later(|ui| {
            mark("exit");
            ui.exit();
        });
    });
}
