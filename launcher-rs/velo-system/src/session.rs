//! What a report needs to know about one run of the game: how it was started and ended (`runs.json` in the profile's
//! folder), which log, crash report and JVM crash log belong to it, and the parts of those that must survive cutting.

use crate::log;
use regex::Regex;
use serde::{Deserialize, Serialize};
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, OnceLock};
use velo_core::env::Env;

const KEPT_RUNS: usize = 10;
const DAY: i64 = 86_400_000;
const FREEZE: &str = "Velo freeze watchdog:";

/// One run of a profile. Never holds arguments' values, only the names of the player's own JVM flags.
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Run {
    pub run_id: String,
    pub pid: u32,
    pub started: i64,
    /// An Instant Play game nobody has seen yet.
    pub parked: bool,
    pub heap: String,
    pub java: String,
    pub flags: Vec<String>,
    pub ram_total_mb: i64,
    pub ram_free_mb: i64,
    pub ended: Option<i64>,
    pub exit: Option<i32>,
    pub stopped: bool,
    pub played_ms: i64,
    pub ram_free_end_mb: i64,
}

impl Run {
    fn went_wrong(&self) -> bool {
        self.exit.is_some_and(|e| e != 0) && !self.stopped
    }
}

static LOCK: Mutex<()> = Mutex::new(());

pub fn load(dir: &Path) -> Vec<Run> {
    std::fs::read_to_string(dir.join("runs.json")).ok().and_then(|t| serde_json::from_str(&t).ok()).unwrap_or_default()
}

fn change(dir: &Path, change: impl FnOnce(&mut Vec<Run>)) {
    let _guard = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    let mut runs = load(dir);
    change(&mut runs);
    runs.drain(..runs.len().saturating_sub(KEPT_RUNS));
    let tmp = dir.join("runs.json.tmp");
    let written = serde_json::to_vec(&runs).map_err(std::io::Error::other).and_then(|t| std::fs::write(&tmp, t)).and_then(|_| std::fs::rename(&tmp, dir.join("runs.json")));
    if let Err(e) = written {
        log::warn("Couldn't remember this run for reports", Some(&e));
    }
}

/// A game was started with this command.
pub fn started(env: &Env, instance_id: &str, command: &velo_core::launch::Command, own_flags: &str, pid: u32, parked: bool) {
    let pc = velo_core::memory::machine();
    let run = Run {
        run_id: command.run_id.clone(),
        pid,
        started: crate::platform::now_millis(),
        parked,
        heap: command.args.iter().rev().find(|a| a.starts_with("-Xmx")).cloned().unwrap_or_default(),
        java: java(env, &command.program),
        flags: flag_names(own_flags),
        ram_total_mb: pc.total_mb,
        ram_free_mb: pc.available_mb,
        ..Run::default()
    };
    change(&env.instance_dir(instance_id), |runs| {
        runs.retain(|r| !r.parked); // an unseen game that is gone again says nothing
        runs.push(run);
    });
}

/// The waiting game was shown to the player.
pub fn shown(env: &Env, instance_id: &str, run_id: &str) {
    change(&env.instance_dir(instance_id), |runs| runs.iter_mut().filter(|r| r.run_id == run_id).for_each(|r| r.parked = false));
}

pub fn ended(env: &Env, instance_id: &str, run_id: &str, exit: i32, stopped: bool, played_ms: i64) {
    let free = velo_core::memory::machine().available_mb;
    change(&env.instance_dir(instance_id), |runs| {
        for r in runs.iter_mut().filter(|r| r.run_id == run_id) {
            (r.ended, r.exit, r.stopped, r.played_ms, r.ram_free_end_mb) = (Some(crate::platform::now_millis()), Some(exit), stopped, played_ms, free);
        }
    });
}

/// Version and whose Java it is, not where it lies.
fn java(env: &Env, program: &Path) -> String {
    let home = program.parent().and_then(Path::parent).unwrap_or(program);
    let release = std::fs::read_to_string(home.join("release")).unwrap_or_default();
    let version = release.lines().find_map(|l| l.strip_prefix("JAVA_VERSION=")).map_or("unknown version", |v| v.trim_matches('"'));
    let kind = if home == env.java_home {
        "bundled with the launcher"
    } else if home.starts_with(&env.root) || home.starts_with(&env.shared_root) {
        "downloaded by the launcher"
    } else {
        "other"
    };
    format!("{version} ({kind})")
}

fn flag_names(flags: &str) -> Vec<String> {
    flags
        .split_whitespace()
        .filter(|f| f.starts_with('-'))
        .map(|f| match f.strip_prefix("-XX:") {
            Some(name) => format!("-XX:{}", name.split('=').next().unwrap_or(name)),
            None if f.starts_with("-X") => f.chars().take_while(|c| !c.is_ascii_digit() && !matches!(c, ':' | '=')).collect(),
            None => f.split(['=', ':']).next().unwrap_or(f).to_string(),
        })
        .collect()
}

/// `-1073741819 (0xC0000005: access violation, ...)`.
pub fn describe_exit(code: i32) -> String {
    let hex = if code < -255 { format!("0x{:08X}: ", code as u32) } else { String::new() };
    match exit_meaning(code) {
        Some(meaning) => format!("{code} ({hex}{meaning})"),
        None if hex.is_empty() => code.to_string(),
        None => format!("{code} ({})", hex.trim_end_matches(": ")),
    }
}

fn exit_meaning(code: i32) -> Option<&'static str> {
    Some(match code as u32 {
        0 => "ended normally",
        1 => "Java ended with an error",
        0xFFFF_FFFF | 255 => "Minecraft crashed and closed itself",
        130 => "SIGINT: interrupted",
        132 => "SIGILL: illegal instruction in native code",
        134 => "SIGABRT: the JVM or a native library gave up",
        135 => "SIGBUS: bad memory access in native code",
        136 => "SIGFPE: arithmetic error in native code",
        137 => "SIGKILL: killed, by the system when memory runs out",
        139 => "SIGSEGV: crash in native code, often the graphics driver",
        143 => "SIGTERM: asked to end by another program or the system",
        0xC000_0005 => "access violation: crash in native code, often the graphics driver",
        0xC000_0017 => "out of memory",
        0xC000_001D => "illegal instruction in native code",
        0xC000_0094 => "division by zero in native code",
        0xC000_00FD => "stack overflow in native code",
        0xC000_0135 => "a DLL is missing",
        0xC000_013A => "interrupted: closed with its console or at log-off",
        0xC000_0142 => "a DLL failed to start",
        0xC000_0374 => "heap corruption in native code",
        0xC000_0409 => "fail-fast: a native library or the driver gave up",
        0xCFFF_FFFF => "ended by Windows because it did not respond",
        0x4001_0004 => "ended with the Windows session",
        _ => return None,
    })
}

fn duration(ms: i64) -> String {
    match ms / 1000 {
        s if s >= 3600 => format!("{} h {} min", s / 3600, s % 3600 / 60),
        s if s >= 60 => format!("{} min {} s", s / 60, s % 60),
        s => format!("{s} s"),
    }
}

fn clock(millis: i64) -> String {
    use chrono::TimeZone;
    chrono::Local.timestamp_millis_opt(millis).single().map_or_else(String::new, |t| t.format("%Y-%m-%d %H:%M:%S").to_string())
}

fn ram(free: i64, total: i64) -> String {
    if free > 0 { format!("{free} of {total} MB free") } else { format!("{total} MB") }
}

/// The run as lines for a report's system info.
pub fn facts(run: &Run) -> Vec<(String, String)> {
    let mut out = vec![
        ("Exit code".to_string(), run.exit.map_or_else(|| "unknown (still running, or the launcher was closed)".into(), describe_exit)),
        ("Started".into(), clock(run.started)),
    ];
    if run.exit.is_some() {
        out.push(("Run time".into(), duration(run.played_ms)));
        out.push(("Stopped by the player".into(), if run.stopped { "yes" } else { "no" }.into()));
    }
    out.push(("Max heap".into(), if run.heap.is_empty() { "Java's default".into() } else { run.heap.clone() }));
    out.push(("Java (game)".into(), run.java.clone()));
    out.push(("Own JVM flags".into(), if run.flags.is_empty() { "none".into() } else { run.flags.join(" ") }));
    if run.ram_total_mb > 0 {
        out.push(("RAM at start".into(), ram(run.ram_free_mb, run.ram_total_mb)));
        if run.ram_free_end_mb > 0 {
            out.push(("RAM at the end".into(), ram(run.ram_free_end_mb, run.ram_total_mb)));
        }
    }
    out
}

/// `Windows 11 Pro (build 26100)`: the short name the reports always had says "10.0" for every Windows.
pub fn os_build() -> String {
    let name = sysinfo::System::long_os_version().unwrap_or_default();
    let kernel = sysinfo::System::kernel_version().unwrap_or_default();
    format!("{name} ({} {kernel})", if cfg!(windows) { "build" } else { "kernel" })
}

/// Graphics card and driver, from what the game itself wrote down.
pub fn gpu<'a>(texts: impl IntoIterator<Item = &'a str>) -> Option<String> {
    static LINES: OnceLock<Option<Regex>> = OnceLock::new();
    let lines = LINES
        .get_or_init(|| Regex::new(r"(?m)(?:OpenGL (?:Vendor|Renderer|Version)|Graphics card #\d+ (?:name|versionInfo)|Backend API|GL Caps|Vulkan device|Using device): *([^\r\n]{2,160})").ok())
        .as_ref()?;
    let mut found: Vec<&str> = Vec::new();
    for text in texts {
        for c in lines.captures_iter(text) {
            let value = c.get(1).map_or("", |m| m.as_str().trim());
            if !value.is_empty() && !found.contains(&value) && found.len() < 6 {
                found.push(value);
            }
        }
    }
    (!found.is_empty()).then(|| found.join("; "))
}

fn modified(p: &Path) -> i64 {
    let time = p.metadata().and_then(|m| m.modified()).ok().and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok());
    time.map_or(0, |d| d.as_millis() as i64)
}

fn files(dir: &Path, wanted: impl Fn(&str) -> bool) -> Vec<PathBuf> {
    let files = std::fs::read_dir(dir).into_iter().flatten().flatten();
    files.filter(|e| wanted(&e.file_name().to_string_lossy())).map(|e| e.path()).collect()
}

fn is_hs_err(name: &str) -> bool {
    name.starts_with("hs_err_pid") && name.ends_with(".log")
}

fn named(p: &Path) -> String {
    p.file_name().unwrap_or_default().to_string_lossy().into_owned()
}

/// The whole text, .gz or not, whatever its encoding.
pub fn read(file: &Path) -> std::io::Result<String> {
    let mut bytes = std::fs::read(file)?;
    if file.extension().is_some_and(|e| e == "gz") {
        let mut out = Vec::new();
        flate2::read::GzDecoder::new(&bytes[..]).read_to_end(&mut out)?;
        bytes = out;
    }
    Ok(String::from_utf8_lossy(&bytes).into_owned())
}

/// The time of day of a log's first line, in ms.
fn first_time(file: &Path) -> Option<i64> {
    static TIME: OnceLock<Option<Regex>> = OnceLock::new();
    let time = TIME.get_or_init(|| Regex::new(r"(?m)^\[(?:\S+ )?(\d{1,2}):(\d{2}):(\d{2})").ok()).as_ref()?;
    let open = std::fs::File::open(file).ok()?;
    let mut head = Vec::new();
    // a log that ends inside its first block still has the lines before
    let _ = if file.extension().is_some_and(|e| e == "gz") {
        flate2::read::GzDecoder::new(open).take(16_384).read_to_end(&mut head)
    } else {
        open.take(16_384).read_to_end(&mut head)
    };
    let head = String::from_utf8_lossy(&head);
    let c = time.captures(&head)?;
    let part = |i: usize| c[i].parse::<i64>().ok();
    Some((part(1)? * 3600 + part(2)? * 60 + part(3)?) * 1000)
}

/// The game log of the run from `from` to `to`: `latest.log`, or the packed one when the game was started again since.
/// A packed log's own time can be the next start, so its first line decides.
pub fn game_log(dir: &Path, from: i64, to: Option<i64>) -> Option<PathBuf> {
    use chrono::{TimeZone, Timelike};
    let start = i64::from(chrono::Local.timestamp_millis_opt(from).single()?.num_seconds_from_midnight()) * 1000;
    // a slow start needs a while until its first line
    let longest = to.map_or(600_000, |to| (to - from + 2000).clamp(2000, 600_000));
    files(&dir.join("logs"), |n| n == "latest.log" || n.ends_with(".log.gz"))
        .into_iter()
        .map(|p| (modified(&p), p))
        .filter(|(time, _)| *time >= from - 2000)
        .filter(|(_, p)| first_time(p).is_some_and(|first| (first - start + 2000).rem_euclid(DAY) <= longest + 2000))
        .min_by_key(|(time, _)| *time)
        .map(|(_, p)| p)
}

/// The JVM's crash log of this run: by its process, else by its time.
pub fn hs_err(dir: &Path, pid: u32, from: i64, to: Option<i64>) -> Option<PathBuf> {
    let in_time = |p: &PathBuf| modified(p) >= from - 2000 && to.is_none_or(|to| modified(p) <= to + 60_000);
    let all: Vec<PathBuf> = files(dir, is_hs_err).into_iter().filter(in_time).collect();
    let own = format!("hs_err_pid{pid}.log");
    all.iter().find(|p| named(p) == own).cloned().or_else(|| all.into_iter().max_by_key(|p| modified(p)))
}

fn chars(text: &str, max: usize) -> &str {
    text.char_indices().nth(max).map_or(text, |(i, _)| &text[..i])
}

fn last_chars(text: &str, max: usize) -> &str {
    if max == 0 {
        return "";
    }
    text.char_indices().rev().nth(max - 1).map_or(text, |(i, _)| &text[i..])
}

/// The last lines of a log. A thread dump of the freeze watchdog that would be cut off is kept in front of them.
pub fn log_tail(text: &str, lines: usize, max_chars: usize) -> String {
    let all: Vec<&str> = text.lines().collect();
    let joined = all[all.len().saturating_sub(lines)..].join("\n");
    let tail = last_chars(&joined, max_chars);
    let dumps: Vec<usize> = all.iter().enumerate().filter(|(_, l)| l.contains(FREEZE)).map(|(i, _)| i).collect();
    let Some(&dump) = dumps.last() else { return tail.into() };
    if tail.contains(all[dump]) {
        return tail.into();
    }
    let end = all[dump + 1..].iter().position(|l| l.starts_with('[')).map_or(all.len(), |n| dump + 1 + n);
    let kept = all[dump..end].join("\n");
    // the render thread comes first in it
    format!("==== Thread dump of a freeze earlier in this log ====\n{}\n\n==== The log's last lines ====\n{tail}", chars(&kept, 40_000))
}

/// The parts of a JVM crash log that say what broke: header, problematic frame and the thread's stack always, then the
/// system. The command line, environment and the lists of threads and libraries are left out.
pub fn hs_err_excerpt(text: &str, max: usize) -> String {
    let section = |name: &str| {
        text.match_indices("\n---------------").map(|(i, _)| i + 1).find(|i| text[*i..].lines().next().is_some_and(|l| l.trim_matches(['-', ' ']) == name))
    };
    let Some(process) = section("P R O C E S S") else {
        return chars(text, max).into(); // cut short while it was written, or the launcher's own
    };
    let first = &text[..process];
    let mut out = chars(first, max * 3 / 4).to_string();
    if out.len() < first.len() {
        out.push_str("\n[... cut ...]\n");
        out.extend(first.lines().filter(|l| l.starts_with("siginfo:")).map(|l| format!("{l}\n")));
    }
    let rest = &text[process..];
    for line in rest.lines().filter(|l| ["VM state:", "OutOfMemory", "Heap address:", "Total number of"].iter().any(|k| l.starts_with(k))).take(8) {
        out.push_str(&format!("{line}\n"));
    }
    if let Some(system) = section("S Y S T E M") {
        out.push('\n');
        let left = max.saturating_sub(out.chars().count());
        out.push_str(chars(&text[system..], left));
    }
    out
}

/// What the JVM and native libraries printed, which the game's own log doesn't have.
fn output_end(dir: &Path, run_id: &str) -> Option<String> {
    let text = read(&dir.join("logs").join(format!("launcher_{run_id}.log"))).ok()?;
    let lines: Vec<&str> = text.lines().collect();
    let end = lines[lines.len().saturating_sub(40)..].join("\n");
    (!end.trim().is_empty()).then(|| last_chars(&end, 6000).to_string())
}

/// What the player did in that run (screens, worlds, settings, shader packs), written by the mod's SessionEventsFile.
pub fn events(dir: &Path, run: &Run) -> Option<String> {
    // named <start in ms>-<process id>.txt; in a sandbox the game sees another process id than the launcher
    let started = |p: &PathBuf| named(p).split('-').next().and_then(|n| n.parse::<i64>().ok()).unwrap_or(0);
    let of_run = |p: &PathBuf| started(p) >= run.started - 2000 && run.ended.is_none_or(|e| started(p) <= e);
    let all: Vec<PathBuf> = files(&dir.join("logs").join("velo-events"), |n| n.ends_with(".txt")).into_iter().filter(of_run).collect();
    let own = format!("-{}.txt", run.pid);
    let file = all.iter().find(|p| named(p).ends_with(&own)).cloned().or_else(|| all.into_iter().min_by_key(started))?;
    let text = read(&file).ok()?;
    let (about, events) = text.trim().split_once('\n')?;
    Some(format!("{about}\n{}", last_chars(events, 20_000)))
}

fn part(out: &mut String, title: &str, text: &str) {
    if !text.trim().is_empty() {
        out.push_str(&format!("\n\n==== {title} ====\n{text}"));
    }
}

/// What a crash report's game log gets in front: the JVM's crash log when `crash` isn't it already, and the last output.
pub fn crash_extras(dir: &Path, run: &Run, crash_is_hs_err: bool) -> String {
    let mut out = String::new();
    if let Some(file) = hs_err(dir, run.pid, run.started, run.ended).filter(|_| !crash_is_hs_err) {
        part(&mut out, &format!("JVM crash log ({})", named(&file)), &hs_err_excerpt(&read(&file).unwrap_or_default(), 40_000));
    }
    if let Some(end) = output_end(dir, &run.run_id) {
        part(&mut out, "Last output of the game's process", &end);
    }
    part(&mut out, "Session events before the crash", &events(dir, run).unwrap_or_default());
    out
}

/// The game side of a bug report on a profile: facts about its last run, and logs. An earlier run that crashed counts
/// more than the last one that didn't: players report after starting again.
pub fn bug_report(dir: &Path, name: &str) -> (Vec<(String, String)>, String) {
    let week = crate::platform::now_millis() - 7 * DAY;
    let runs: Vec<Run> = load(dir).into_iter().filter(|r| !r.parked && r.started >= week).collect();
    let last = runs.last();
    let crashed = runs.iter().rev().find(|r| r.went_wrong());
    let latest = dir.join("logs").join("latest.log");
    let latest_text = read(&latest).unwrap_or_default();
    let mut facts = last.map(facts).unwrap_or_default();
    let mut log = String::new();
    part(&mut log, &format!("Game log of \"{name}\" (latest.log)"), &log_tail(&latest_text, 1500, 180_000));

    let earlier = crashed.filter(|c| last.is_some_and(|l| l.run_id != c.run_id));
    if let Some(run) = earlier {
        let line: Vec<String> = self::facts(run).into_iter().map(|(k, v)| format!("{k}: {v}")).collect();
        facts.push(("Earlier run that crashed".into(), line.join(", ")));
    }
    // a waiting Instant Play game may have replaced latest.log since
    let of_crash = crashed.and_then(|r| game_log(dir, r.started, r.ended)).filter(|p| *p != latest);
    let previous = of_crash.clone().or_else(|| {
        files(&dir.join("logs"), |n| n.ends_with(".log.gz")).into_iter().filter(|p| modified(p) >= week).max_by_key(|p| modified(p))
    });
    let mut previous_text = String::new();
    if let Some(file) = previous {
        previous_text = read(&file).unwrap_or_else(|e| format!("(couldn't read {}: {e})", named(&file)));
        let title = if of_crash.is_some() { "Game log of the run that crashed" } else { "Previous game log" };
        part(&mut log, &format!("{title} ({})", named(&file)), &log_tail(&previous_text, 800, 80_000));
    }
    let mut reports = files(&dir.join("crash-reports"), |n| n.ends_with(".txt"));
    reports.retain(|p| modified(p) >= week);
    reports.sort_by_key(|p| std::cmp::Reverse(modified(p)));
    let mut texts = vec![latest_text, previous_text];
    for file in reports.into_iter().take(2) {
        let text = read(&file).unwrap_or_else(|e| format!("(couldn't read {}: {e})", named(&file)));
        let head: Vec<&str> = text.lines().take(300).collect();
        part(&mut log, &format!("Crash report ({}, {})", named(&file), clock(modified(&file))), chars(&head.join("\n"), 45_000));
        texts.push(text);
    }
    let native = crashed.and_then(|r| hs_err(dir, r.pid, r.started, r.ended));
    let native = native.or_else(|| files(dir, is_hs_err).into_iter().filter(|p| modified(p) >= week).max_by_key(|p| modified(p)));
    if let Some(file) = native {
        let title = format!("JVM crash log ({}, {})", named(&file), clock(modified(&file)));
        part(&mut log, &title, &hs_err_excerpt(&read(&file).unwrap_or_default(), 40_000));
    }
    if let Some(end) = crashed.and_then(|r| output_end(dir, &r.run_id)) {
        part(&mut log, "Last output of the crashed game's process", &end);
    }
    if let Some(events) = earlier.and_then(|r| events(dir, r)) {
        part(&mut log, "Session events of the run that crashed", &events);
    }
    if let Some(events) = last.and_then(|r| events(dir, r)) {
        part(&mut log, "Session events of the last run", &events);
    }
    if let Some(gpu) = gpu(texts.iter().map(String::as_str)) {
        facts.push(("Graphics card".into(), gpu));
    }
    (facts, log)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::scrub::redact_secrets;
    use chrono::TimeZone;
    use std::io::Write;
    use std::time::{Duration, UNIX_EPOCH};

    const HS_ERR: &str = include_str!("../tests/fixtures/hs_err_pid4711.log");

    struct Profile(PathBuf);

    impl Profile {
        fn new(name: &str) -> Profile {
            let dir = std::env::temp_dir().join(format!("velo-session-{}-{name}", std::process::id()));
            let _ = std::fs::remove_dir_all(&dir);
            std::fs::create_dir_all(dir.join("logs").join("velo-events")).unwrap();
            std::fs::create_dir_all(dir.join("crash-reports")).unwrap();
            Profile(dir)
        }

        fn file(&self, name: &str, text: &str, time: i64) {
            let path = self.0.join(name);
            let mut bytes = text.as_bytes().to_vec();
            if name.ends_with(".gz") {
                let mut gz = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::fast());
                gz.write_all(&bytes).unwrap();
                bytes = gz.finish().unwrap();
            }
            std::fs::write(&path, bytes).unwrap();
            std::fs::File::options().write(true).open(&path).unwrap().set_modified(UNIX_EPOCH + Duration::from_millis(time as u64)).unwrap();
        }
    }

    impl Drop for Profile {
        fn drop(&mut self) {
            let _ = std::fs::remove_dir_all(&self.0);
        }
    }

    fn line(time: i64, text: &str) -> String {
        format!("[{}] [Render thread/INFO]: {text}\n", chrono::Local.timestamp_millis_opt(time).unwrap().format("%H:%M:%S"))
    }

    fn dump() -> String {
        "[12:00:00] [Velo freeze watchdog/WARN]: Velo freeze watchdog: the game hasn't drawn a frame or ticked for 10 s - where every thread is (render thread first):\n\n\
         \"Render thread\" RUNNABLE\n\tat org.lwjgl.opengl.GL11C.nglDrawElements(Native Method)\n\n\"main\" WAITING\n\tat java.lang.Object.wait(Native Method)\n"
            .into()
    }

    #[test]
    fn exit_codes() {
        assert_eq!(describe_exit(-1073741819), "-1073741819 (0xC0000005: access violation: crash in native code, often the graphics driver)");
        assert!(describe_exit(137).contains("SIGKILL") && describe_exit(134).contains("SIGABRT") && describe_exit(143).contains("SIGTERM"));
        assert!(describe_exit(-805306369).contains("0xCFFFFFFF: ended by Windows"));
        assert_eq!(describe_exit(77), "77");
        assert_eq!(describe_exit(-1073740000), "-1073740000 (0xC0000720)");
        assert!(describe_exit(-1).starts_with("-1 (Minecraft"));
    }

    #[test]
    fn own_flags_without_values() {
        let names = flag_names("-Xss4M -XX:+UseZGC -XX:HeapDumpPath=/home/anna/x -Dmy.token=abc -javaagent:/home/anna/a.jar stray");
        assert_eq!(names, ["-Xss", "-XX:+UseZGC", "-XX:HeapDumpPath", "-Dmy.token", "-javaagent"]);
    }

    #[test]
    fn a_dump_survives_the_cut() {
        let text = format!("{}{}", dump(), "[12:01:00] [main/INFO]: line\n".repeat(5000));
        let tail = log_tail(&text, 100, 10_000);
        assert!(tail.contains(FREEZE) && tail.contains("GL11C.nglDrawElements") && tail.contains("\"main\" WAITING"), "{tail}");
        assert!(tail.lines().count() < 120 && tail.ends_with("line"));
        let whole = log_tail(&dump(), 100, 10_000);
        assert_eq!(whole.matches(FREEZE).count(), 1);
        assert!(!whole.contains("===="));
    }

    #[test]
    fn hs_err_keeps_what_matters() {
        let long = HS_ERR.replace("Threads class SMR info:", &format!("Threads class SMR info:\n{}", "0x0000 JavaThread \"worker\"\n".repeat(20_000)));
        let excerpt = redact_secrets(&hs_err_excerpt(&long, 8000));
        for kept in ["EXCEPTION_ACCESS_VIOLATION", "Problematic frame:", "[atio6axx.dll+0x1a2b3c]", "Current thread", "Native frames:", "siginfo:", "VM state: not at safepoint", "OS:"] {
            assert!(excerpt.contains(kept), "{kept} is missing in: {excerpt}");
        }
        for secret in ["s3cret-token", "john", "hunter2", "USERPROFILE", "anna@example.com", "JavaThread \"worker\""] {
            assert!(!excerpt.contains(secret), "{secret} is in: {excerpt}");
        }
        assert!(excerpt.chars().count() <= 8000);
        // the stack is so deep that the front part itself is cut
        let deep = HS_ERR.replace("siginfo:", &format!("{}siginfo:", "J 1 c2 a.B.c()V\n".repeat(5000)));
        let excerpt = hs_err_excerpt(&deep, 8000);
        assert!(excerpt.contains("Problematic frame:") && excerpt.contains("siginfo:") && excerpt.contains("OS:"));
    }

    #[test]
    fn logs_of_the_right_run() {
        let now = crate::platform::now_millis() / 1000 * 1000;
        let (first, second) = (now - 1_800_000, now - 600_000);
        let p = Profile::new("runs");
        // log4j packs a log at the next start, a moment after the launcher started that
        p.file("logs/a-1.log.gz", &line(first - 3_600_000, "old"), first + 3000);
        p.file("logs/a-2.log.gz", &line(first + 4000, "crashed here"), second + 3000);
        p.file("logs/latest.log", &line(second + 4000, "all good"), now);
        assert_eq!(game_log(&p.0, first, Some(first + 900_000)).map(|f| named(&f)), Some("a-2.log.gz".into()));
        assert_eq!(game_log(&p.0, second, None).map(|f| named(&f)), Some("latest.log".into()));
        assert_eq!(game_log(&p.0, second - 200_000, Some(second - 190_000)), None, "a run that died before its log");
    }

    #[test]
    fn a_bug_report_after_a_crash_and_a_good_run() {
        let now = crate::platform::now_millis() / 1000 * 1000;
        let (first, second) = (now - 1_800_000, now - 600_000);
        let p = Profile::new("report");
        p.file("logs/a-1.log.gz", &format!("{}{}", line(first + 4000, "OpenGL Renderer: AMD Radeon RX 6600"), line(first + 5000, "[CHAT] <Bob> hello there")), second + 3000);
        p.file("logs/latest.log", &line(second + 4000, "all good"), now);
        p.file("hs_err_pid4711.log", HS_ERR, first + 900_000);
        p.file("logs/launcher_r1.log", "atio6axx assertion failed\n", first + 900_000);
        p.file(&format!("logs/velo-events/{}-4711.txt", first + 20_000), "Session of A\n12:00:00 Shader pack: none -> BSL.zip\n12:00:01 Joined: Server 203.0.113.7\n", first + 890_000);
        p.file(&format!("logs/velo-events/{}-4712.txt", second + 20_000), "Session of B\n12:30:00 Game closed\n", now);
        let run = Run {
            run_id: "r1".into(),
            pid: 4711,
            started: first,
            ended: Some(first + 900_000),
            exit: Some(-1073741819),
            played_ms: 899_000,
            heap: "-Xmx4096m".into(),
            java: "25.0.1 (bundled with the launcher)".into(),
            flags: vec!["-XX:+UseZGC".into()],
            ram_total_mb: 16_000,
            ram_free_mb: 7000,
            ram_free_end_mb: 5000,
            ..Run::default()
        };
        let good = Run { run_id: "r2".into(), pid: 4712, started: second, exit: Some(0), ended: Some(now), played_ms: 600_000, ..run.clone() };
        let waiting = Run { run_id: "r3".into(), started: now, parked: true, ..Run::default() };
        change(&p.0, |runs| runs.extend([run, good, waiting]));
        let (facts, log) = bug_report(&p.0, "Main");
        let log = redact_secrets(&log);
        let fact = |k: &str| facts.iter().find(|(name, _)| name == k).map(|(_, v)| v.as_str()).unwrap_or_default();
        println!("{}\n{log}", facts.iter().map(|(k, v)| format!("{k}: {v}")).collect::<Vec<_>>().join("\n"));
        assert_eq!(fact("Exit code"), "0 (ended normally)");
        assert_eq!(fact("Run time"), "10 min 0 s");
        assert!(fact("Earlier run that crashed").contains("0xC0000005") && fact("Earlier run that crashed").contains("Stopped by the player: no"));
        assert_eq!(fact("Graphics card"), "AMD Radeon RX 6600");
        for kept in ["(latest.log)", "all good", "Game log of the run that crashed (a-1.log.gz)", "JVM crash log (hs_err_pid4711.log", "Problematic frame:", "atio6axx assertion failed"] {
            assert!(log.contains(kept), "{kept} is missing in: {log}");
        }
        assert!(log.contains("Session events of the run that crashed ====\nSession of A\n12:00:00 Shader pack: none -> BSL.zip"), "{log}");
        assert!(log.contains("Session events of the last run ====\nSession of B\n"), "{log}");
        assert!(!log.contains("203.0.113.7") && !log.contains("hello there") && !log.contains("s3cret-token") && !log.contains("john"));
    }

    #[test]
    fn hs_err_belongs_by_process_or_time() {
        let now = crate::platform::now_millis();
        let p = Profile::new("hs");
        p.file("hs_err_pid1.log", "x", now - 500_000);
        p.file("hs_err_pid2.log", "x", now - 400_000);
        let name = |pid, from, to| hs_err(&p.0, pid, from, to).map(|f| named(&f));
        assert_eq!(name(1, now - 600_000, Some(now)), Some("hs_err_pid1.log".into()));
        assert_eq!(name(9, now - 600_000, Some(now)), Some("hs_err_pid2.log".into()));
        assert_eq!(name(9, now - 300_000, None), None);
    }

    #[test]
    fn session_events_of_the_right_run() {
        let now = crate::platform::now_millis();
        let p = Profile::new("events");
        p.file(&format!("logs/velo-events/{}-7.txt", now - 480_000), &format!("Session of X\n{}12:00:09 last\n", "12:00:00 Screen ChatScreen opened\n".repeat(2000)), now - 400_000);
        let run = Run { pid: 7, started: now - 500_000, ended: Some(now - 390_000), ..Run::default() };
        let text = events(&p.0, &run).unwrap();
        assert!(text.starts_with("Session of X\n") && text.ends_with("12:00:09 last") && text.chars().count() < 20_100);
        assert!(crash_extras(&p.0, &run, false).contains("Session events before the crash ====\nSession of X"));
        // a sandboxed game's own process id is another one
        assert!(events(&p.0, &Run { pid: 8, ..run.clone() }).is_some());
        // other runs that had the same process id
        assert_eq!(events(&p.0, &Run { started: now - 300_000, ended: None, ..run.clone() }), None);
        assert_eq!(events(&p.0, &Run { started: now - 900_000, ended: Some(now - 800_000), ..run }), None);
    }

    #[test]
    fn remembers_the_last_runs() {
        let p = Profile::new("json");
        for i in 0..15 {
            change(&p.0, |runs| runs.push(Run { run_id: i.to_string(), ..Run::default() }));
        }
        let runs = load(&p.0);
        assert_eq!((runs.len(), runs[0].run_id.as_str(), runs[9].run_id.as_str()), (10, "5", "14"));
        std::fs::write(p.0.join("runs.json"), "broken").unwrap();
        assert!(load(&p.0).is_empty());
    }
}
