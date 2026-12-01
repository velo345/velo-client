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

/// One `mem` line: resident memory by kind of mapping (from `smaps`; Linux only) and malloc's own numbers, in MB.
fn memory(label: &str) {
    let mut kinds: Vec<(String, u64)> = Vec::new();
    let mut at = String::new();
    for line in std::fs::read_to_string("/proc/self/smaps").unwrap_or_default().lines() {
        let first = line.split_whitespace().next().unwrap_or("");
        if first.contains('-') && !first.ends_with(':') {
            let name = line.split_whitespace().nth(5).unwrap_or("");
            at = if name.is_empty() {
                "anon".into()
            } else if name.starts_with('[') {
                name.to_string()
            } else {
                let file = name.rsplit('/').next().unwrap_or(name);
                if file.starts_with("velo-launcher") { "binary".into() } else if name.starts_with("/dev/") || name.contains("nvidia") || name.contains("libGL") || name.contains("libEGL") || name.contains("mesa") { "gpu".into() } else { "libs".into() }
            };
        } else if let Some(kb) = line.strip_prefix("Rss:") {
            let kb: u64 = kb.trim().trim_end_matches(" kB").trim().parse().unwrap_or(0);
            match kinds.iter_mut().find(|k| k.0 == at) {
                Some(k) => k.1 += kb,
                None => kinds.push((at.clone(), kb)),
            }
        }
    }
    kinds.sort_by_key(|k| std::cmp::Reverse(k.1));
    let by: Vec<String> = kinds.iter().map(|(k, kb)| format!("{k}={}", kb / 1024)).collect();
    let threads = std::fs::read_dir("/proc/self/task").map_or(0, |d| d.count());
    mark(format!("mem {label} {} | {} | threads={threads}", by.join(" "), velo_system::native_memory::report()));
}

/// Pages of the tour: the real pages, without the two dialogs of `gate_c::PAGES`.
fn pages() -> impl Iterator<Item = &'static str> {
    // `-Dvelo.perfPages=locker,skins` visits only those (a quick look at one page)
    let only = velo_system::flags::get("velo.perfPages");
    crate::gate_c::PAGES.iter().copied().filter(|p| !matches!(*p, "bug-report" | "new-profile")).filter(move |p| only.as_ref().is_none_or(|o| o.split(',').any(|x| x == *p)))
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
        memory("home-idle");
        for page in pages() {
            handle.run_later(move |ui| {
                velo_ui::render_gate::touch(ui);
                mark(format!("nav {page}"));
                crate::app::app().navigate(ui, page);
                mark(format!("nav_done {page}"));
            });
            std::thread::sleep(Duration::from_millis(2500));
            memory(page);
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
        memory("static-end");
        handle.run_later(|ui| {
            mark("exit");
            ui.exit();
        });
    });
}
