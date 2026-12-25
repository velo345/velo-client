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
    velo_ui::perf::malloc_mark("home_built");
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
    let (gpu_count, gpu_bytes) = velo_ui::app::gpu_cache_usage();
    let skia = format!(
        "skia res={:.0} font={:.0} gpu={gpu_count}/{:.0}",
        velo_ui::skia::graphics::resource_cache_total_bytes_used() as f64 / 1048576.0,
        velo_ui::skia::graphics::font_cache_used() as f64 / 1048576.0,
        gpu_bytes as f64 / 1048576.0
    );
    mark(format!("mem {label} {} | {} | {skia} | threads={threads}", by.join(" "), velo_system::native_memory::report()));
    #[cfg(feature = "alloc-prof")]
    if matches!(label, "home-idle" | "locker" | "store" | "static-end") {
        crate::alloc_prof::dump(label);
    }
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

// ---- `-Dvelo.lagTour=<file>` (gate/perf/lag): scripted use of the Locker / Store ----

/// Where the node `kind:want[#n]` (a `text` or a style `class`) is on screen: its middle. Popups first, hidden ones skipped.
fn lag_find(ui: &mut Ui, win: WindowId, what: &str) -> Option<(f64, f64)> {
    let (kind, want) = what.split_once(':')?;
    let (want, nth) = match want.rsplit_once('#') {
        Some((w, n)) => (w, n.parse().unwrap_or(0)),
        None => (want, 0usize),
    };
    let dump = ui.dump_bounds(win);
    let nodes = dump.as_array()?;
    let visible: std::collections::HashMap<&str, bool> = nodes.iter().map(|n| (n["p"].as_str().unwrap_or(""), n["v"].as_bool().unwrap_or(false))).collect();
    let shown = |p: &str| {
        let mut at = String::new();
        p.split('/').all(|part| {
            if !at.is_empty() {
                at.push('/');
            }
            at.push_str(part);
            visible.get(at.as_str()).copied().unwrap_or(true)
        })
    };
    let hit = |n: &&serde_json::Value| {
        let matches = if kind == "class" { n["c"].as_array().is_some_and(|c| c.iter().any(|c| c.as_str() == Some(want))) } else { n["text"].as_str() == Some(want) };
        matches && shown(n["p"].as_str().unwrap_or(""))
    };
    let mut found: Vec<&serde_json::Value> = nodes.iter().filter(|n| n["p"].as_str().is_some_and(|p| p.starts_with('o'))).filter(hit).collect();
    found.extend(nodes.iter().filter(|n| n["p"].as_str().is_some_and(|p| p.starts_with('0'))).filter(hit));
    let n = found.get(nth)?;
    let at = |k: &str, size: &str| n[k].as_f64().unwrap_or(0.0) + n[size].as_f64().unwrap_or(0.0) / 2.0;
    Some((at("x", "w"), at("y", "h")))
}

/// The tour file: per line `name | action;action;... | dwell ms` (`#` starts a comment). Actions: `nav:<page>`,
/// `click:text:Label[#n]` / `click:class:name[#n]`, `move:text:..` / `move:class:..` (hover), `scroll:<dy>:<ticks>:<ms>` (wheel, on the
/// pointer), `wait:<ms>`, `shot:<name>` (a picture next to the perf log). Every step is a `lag_step <name>` line in the perf log; analyze with `gate/perf/lag/lag.py`.
pub fn start_lag_tour(ui: &mut Ui) {
    let Some(file) = velo_system::flags::get("velo.lagTour") else { return };
    if !velo_ui::perf::enabled() {
        return;
    }
    let Ok(text) = std::fs::read_to_string(&file) else { return };
    let handle = ui.handle();
    let _ = std::thread::Builder::new().name("lag-tour".into()).spawn(move || {
        while !HOME_BUILT.load(Ordering::SeqCst) {
            std::thread::sleep(Duration::from_millis(50));
        }
        std::thread::sleep(Duration::from_millis(3000));
        for line in text.lines().map(str::trim).filter(|l| !l.is_empty() && !l.starts_with('#')) {
            let mut parts = line.split('|').map(str::trim);
            let (name, actions, dwell) = (parts.next().unwrap_or("").to_string(), parts.next().unwrap_or("").to_string(), parts.next().and_then(|d| d.parse::<u64>().ok()).unwrap_or(1500));
            mark(format!("lag_step {name}"));
            lag_cpu();
            for action in actions.split(';').map(str::trim).filter(|a| !a.is_empty()) {
                let a = action.to_string();
                if let Some(ms) = a.strip_prefix("wait:") {
                    std::thread::sleep(Duration::from_millis(ms.parse().unwrap_or(0)));
                } else if let Some(rest) = a.strip_prefix("scroll:") {
                    let mut n = rest.split(':');
                    let dy: f64 = n.next().and_then(|v| v.parse().ok()).unwrap_or(-40.0);
                    let ticks: u32 = n.next().and_then(|v| v.parse().ok()).unwrap_or(30);
                    let every: u64 = n.next().and_then(|v| v.parse().ok()).unwrap_or(16);
                    for _ in 0..ticks {
                        handle.run_later(move |ui| {
                            if let Some(win) = crate::app::app().try_shell_win() {
                                ui.pointer_scroll(win, 0.0, dy, Modifiers::default());
                            }
                        });
                        std::thread::sleep(Duration::from_millis(every));
                    }
                } else {
                    let again = handle.clone();
                    handle.run_later(move |ui| {
                        velo_ui::render_gate::touch(ui);
                        if let Some(name) = a.strip_prefix("shot:") {
                            if let (Some(win), Some(dir)) = (crate::app::app().try_shell_win(), std::env::var_os("VELO_PERF").map(std::path::PathBuf::from)) {
                                let _ = ui.save_png(win, &dir.with_file_name(format!("{name}.png")));
                            }
                            return;
                        }
                        if let Some(page) = a.strip_prefix("nav:") {
                            let began = std::time::Instant::now();
                            crate::app::app().navigate(ui, page);
                            mark(format!("lag_action {a} {}", began.elapsed().as_micros()));
                            return;
                        }
                        let Some(win) = crate::app::app().try_shell_win() else { return };
                        let (click, target) = match a.strip_prefix("click:") {
                            Some(t) => (true, t),
                            None => (false, a.strip_prefix("move:").unwrap_or("")),
                        };
                        // finding the node dumps the whole scene (tens of ms): kept out of the timed action
                        let Some((x, y)) = lag_find(ui, win, target) else {
                            mark(format!("lag_missing {a}"));
                            return;
                        };
                        again.run_later(move |ui| {
                            let began = std::time::Instant::now();
                            ui.pointer_moved(win, Some((x, y)));
                            if click {
                                ui.pointer_button(win, MouseButton::Primary, true, Modifiers::default());
                                ui.pointer_button(win, MouseButton::Primary, false, Modifiers::default());
                            }
                            mark(format!("lag_action {a} {}", began.elapsed().as_micros()));
                        });
                    });
                    // one pulse between two actions
                    std::thread::sleep(Duration::from_millis(60));
                }
            }
            std::thread::sleep(Duration::from_millis(dwell));
        }
        lag_cpu();
        mark("lag_end");
        handle.run_later(|ui| {
            mark("exit");
            ui.exit();
        });
    });
}

/// One `lag_cpu` line: CPU ticks (1/100 s) used so far by every thread, grouped by name.
fn lag_cpu() {
    let mut by: Vec<(String, u64)> = Vec::new();
    for t in std::fs::read_dir("/proc/self/task").into_iter().flatten().flatten() {
        let stat = std::fs::read_to_string(t.path().join("stat")).unwrap_or_default();
        let (Some(open), Some(close)) = (stat.find('('), stat.rfind(')')) else { continue };
        let name = stat[open + 1..close].trim_end_matches(|c: char| c.is_ascii_digit() || c == '-').to_string();
        let f: Vec<&str> = stat[close + 2..].split_whitespace().collect();
        let ticks = f.get(11).and_then(|v| v.parse::<u64>().ok()).unwrap_or(0) + f.get(12).and_then(|v| v.parse::<u64>().ok()).unwrap_or(0);
        match by.iter_mut().find(|k| k.0 == name) {
            Some(k) => k.1 += ticks,
            None => by.push((name, ticks)),
        }
    }
    mark(format!("lag_cpu {}", by.iter().map(|(k, v)| format!("{}={v}", k.replace(' ', "_"))).collect::<Vec<_>>().join(" ")));
}
