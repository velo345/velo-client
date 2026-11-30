//! `launch/MemoryPlanner`: how much memory the game gets and which collector.

use crate::env::Env;
use crate::instance::Instance;
use crate::settings::{GcMode, MemoryMode, Settings};
use serde_json::Value;
use std::path::Path;
use std::time::{Duration, SystemTime};

const BASELINE_MB: i64 = 1700;
const CEILING_MB: i64 = 10240;
const BUNDLED_MODS: i64 = 20;
const SAFETY_MB: i64 = 1024;
const ABSOLUTE_MIN_MB: i64 = 2048;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Gc {
    G1,
    Zgc,
}

#[derive(Clone, Debug)]
pub struct Plan {
    pub max_mb: i64,
    pub min_mb: i64,
    pub gc: Gc,
    pub automatic: bool,
    pub reasons: Vec<String>,
    pub warning: Option<String>,
    pub relaxed_heap: bool,
}

impl Plan {
    pub fn summary(&self) -> String {
        let gc = if self.gc == Gc::Zgc { "ZGC (low-pause)" } else { "G1" };
        format!("{} GB, {gc}", fixed(self.max_mb as f64 / 1024.0, 1))
    }
}

/// Java's `%.Nf`: half up on the shortest decimal form of the value (Rust rounds half to even).
pub fn fixed(value: f64, decimals: usize) -> String {
    let text = format!("{}", value.abs());
    let (whole, fraction) = text.split_once('.').unwrap_or((&text, ""));
    let mut digits: Vec<u8> = whole.bytes().chain(fraction.bytes().chain(std::iter::repeat(b'0')).take(decimals)).map(|b| b - b'0').collect();
    if fraction.as_bytes().get(decimals).is_some_and(|&b| b >= b'5') {
        let mut i = digits.len();
        loop {
            if i == 0 {
                digits.insert(0, 1);
                break;
            }
            i -= 1;
            if digits[i] == 9 {
                digits[i] = 0;
            } else {
                digits[i] += 1;
                break;
            }
        }
    }
    let split = digits.len() - decimals;
    let mut out: String = digits[..split].iter().map(|d| char::from(b'0' + d)).collect();
    if decimals > 0 {
        out.push('.');
        out.extend(digits[split..].iter().map(|d| char::from(b'0' + d)));
    }
    if value < 0.0 {
        format!("-{out}")
    } else {
        out
    }
}

/// What the planner reads about this PC.
#[derive(Clone, Copy, Debug)]
pub struct Machine {
    pub total_mb: i64,
    /// -1 when unknown.
    pub available_mb: i64,
}

pub fn machine() -> Machine {
    #[cfg(target_os = "linux")]
    {
        let info = std::fs::read_to_string("/proc/meminfo").unwrap_or_default();
        let kb = |key: &str| {
            info.lines().find_map(|l| l.strip_prefix(key)).and_then(|v| v.split_whitespace().next()).and_then(|v| v.parse::<i64>().ok())
        };
        Machine { total_mb: kb("MemTotal:").map_or(8192, |v| v / 1024), available_mb: kb("MemAvailable:").map_or(-1, |v| v / 1024) }
    }
    #[cfg(not(target_os = "linux"))]
    {
        let mut system = sysinfo::System::new();
        system.refresh_memory();
        let total = (system.total_memory() / (1024 * 1024)) as i64;
        let available = if cfg!(target_os = "macos") { -1 } else { (system.available_memory() / (1024 * 1024)) as i64 };
        Machine { total_mb: if total > 0 { total } else { 8192 }, available_mb: available }
    }
}

pub fn is_legacy_default(instance: &Instance) -> bool {
    instance.ram_max_mb == Some(4096) && instance.ram_min_mb.is_none_or(|m| m == 4096)
}

pub fn plan(env: &Env, instance: Option<&Instance>, settings: &Settings, pc: Machine) -> Plan {
    let Machine { total_mb: total, available_mb: available } = pc;
    let mut reasons = Vec::new();
    let mut warning = None;
    let manual = instance.filter(|i| !is_legacy_default(i)).and_then(|i| i.ram_max_mb);
    let (mut max_mb, need_mb, automatic) = if let Some(max) = manual {
        reasons.push("Set manually for this profile".to_string());
        (max as i64, max as i64, false)
    } else if settings.memory_mode == MemoryMode::Fixed {
        reasons.push("Fixed amount from launcher settings".to_string());
        (settings.fixed_memory_mb as i64, settings.fixed_memory_mb as i64, false)
    } else {
        let (max, need) = automatic_mb(env, instance, total, &mut reasons);
        (max, need, true)
    };
    let overhead = native_overhead_mb(env, instance);
    let gb = |mb: i64| fixed(mb as f64 / 1024.0, 1);
    if available > 0 {
        let budget = available - overhead - SAFETY_MB;
        if automatic && max_mb > budget {
            let rounded = (budget as f64 / 256.0 + 0.5).floor() as i64 * 256;
            let fitted = need_mb.max(rounded);
            if fitted < max_mb {
                reasons.push(format!("Lowered from {} GB to fit free memory ({} GB free)", gb(max_mb), gb(available)));
                max_mb = fitted;
            }
        }
        if max_mb > budget {
            warning = Some(format!(
                "Only {} GB is free right now but this profile needs about {} GB (game + safety margin) - close other programs (browser, Discord...) before playing.",
                gb(available),
                gb(max_mb + overhead + SAFETY_MB)
            ));
        }
    }
    if max_mb + overhead > total - 1536 {
        warning = Some(format!(
            "{} GB for the game is too much for this {} GB PC - it may freeze when memory runs out. Switch to Automatic.",
            gb(max_mb),
            fixed(total as f64 / 1024.0, 0)
        ));
    }
    let gc = match settings.gc {
        GcMode::Zgc => Gc::Zgc,
        GcMode::G1 => Gc::G1,
        GcMode::Auto => {
            let zgc_extra = (max_mb as f64 * 0.45 + 0.5).floor() as i64;
            let roomy = total >= 15_000 && (available <= 0 || available - overhead - SAFETY_MB - max_mb - zgc_extra >= 0);
            if roomy {
                reasons.push("ZGC: smoother frames, enough free memory for it".to_string());
                Gc::Zgc
            } else {
                Gc::G1
            }
        }
    };
    let min_mb = max_mb.min(1024.max(2048.min(max_mb / 3)));
    let relaxed_heap = gc == Gc::G1 && available > 0 && available - overhead - SAFETY_MB - max_mb >= 1536;
    if relaxed_heap {
        reasons.push("Fewer garbage collections: enough free memory for a roomier heap".to_string());
    }
    Plan { max_mb, min_mb, gc, automatic, reasons, warning, relaxed_heap }
}

fn tier_cap_mb(total: i64) -> i64 {
    match total {
        ..=4608 => 1792,
        ..=6656 => 2560,
        ..=8704 => 3584,
        ..=12800 => 4608,
        ..=16896 => 6144,
        ..=25088 => 7168,
        ..=33280 => 8192,
        _ => CEILING_MB,
    }
}

struct Learned {
    peak_live_mb: i64,
    gc_percent: f64,
    near_oom: bool,
}

fn automatic_mb(env: &Env, instance: Option<&Instance>, total: i64, reasons: &mut Vec<String>) -> (i64, i64) {
    let id = instance.and_then(|i| i.id.as_deref());
    let mut need = BASELINE_MB;
    if let Some(id) = id {
        let dir = env.instance_dir(id);
        let mods = count_jars(&dir.join("mods"));
        if mods > BUNDLED_MODS {
            need += (mods - BUNDLED_MODS) * 45;
            reasons.push(format!("{mods} mods installed"));
        }
        let render_distance = render_distance(&dir);
        if render_distance > 12 {
            need += (render_distance - 12) * 90;
            reasons.push(format!("Render distance {render_distance}"));
        }
        let packs = folder_size_mb(&dir.join("resourcepacks"));
        if packs > 50 {
            need += 1536.min((packs as f64 * 0.8) as i64);
            reasons.push(format!("{packs} MB of resource packs"));
        }
        if count_entries(&dir.join("shaderpacks")) > 0 {
            need += 700;
            reasons.push("Shader packs installed".to_string());
        }
    }
    let mut target = (need as f64 * 1.5) as i64;
    let mut minimum = (need as f64 * 1.2) as i64;
    if let Some(learned) = id.and_then(|id| read_learned(env, id)) {
        let headroom = if learned.gc_percent > 3.0 || learned.near_oom { 2.0 } else { 1.7 };
        let learned_target = (learned.peak_live_mb as f64 * headroom) as i64 + 384;
        let learned_need = (learned.peak_live_mb as f64 * if learned.near_oom { 1.6 } else { 1.35 }) as i64 + 384;
        if learned_target > target {
            let why = if learned.near_oom {
                " and nearly ran out".to_string()
            } else if learned.gc_percent > 3.0 {
                format!(" and spent {}% of the time collecting garbage", fixed(learned.gc_percent, 0))
            } else {
                String::new()
            };
            reasons.push(format!("Recent sessions needed up to {} GB{why}", fixed(learned.peak_live_mb as f64 / 1024.0, 1)));
        }
        target = target.max(learned_target);
        minimum = minimum.max(learned_need);
    }
    let pc_floor = match total {
        30_000.. => 6144,
        15_000.. => 4096,
        11_000.. => 3072,
        _ => 0,
    };
    if pc_floor > target {
        target = pc_floor;
        reasons.push(format!("Room to spare on this {} GB PC", fixed(total as f64 / 1024.0, 0)));
    }
    if reasons.is_empty() {
        reasons.push("Standard setup".to_string());
    }
    let oom_floor = id.map_or(0, |id| recent_oom_floor_mb(env, id));
    if oom_floor > minimum {
        minimum = oom_floor;
        target = target.max(oom_floor);
        reasons.push("The last start ran out of memory".to_string());
    }
    let cap = tier_cap_mb(total);
    minimum = ABSOLUTE_MIN_MB.min(cap).max(minimum.min(cap));
    let result = minimum.max(cap.min(target));
    if result == cap && target > cap {
        reasons.push(format!("Capped to keep your {} GB PC responsive", fixed(total as f64 / 1024.0, 0)));
    }
    let round_up = |mb: i64| (mb + 255) / 256 * 256;
    (round_up(result), round_up(minimum))
}

pub fn native_overhead_mb(env: &Env, instance: Option<&Instance>) -> i64 {
    let mut overhead = 1300;
    if let Some(id) = instance.and_then(|i| i.id.as_deref()) {
        overhead += count_jars(&env.mods_dir(id)) * 15;
        if count_entries(&env.instance_dir(id).join("shaderpacks")) > 0 {
            overhead += 450;
        }
    }
    overhead
}

pub fn jvm_args(plan: &Plan, java_feature: u32) -> Vec<String> {
    let mut args = vec![format!("-Xmx{}m", plan.max_mb), format!("-Xms{}m", plan.min_mb), "-XX:MetaspaceSize=192m".to_string()];
    let mut add = |a: &str| args.push(a.to_string());
    if plan.gc == Gc::Zgc && java_feature >= 15 {
        add("-XX:+UseZGC");
        if (21..=22).contains(&java_feature) {
            add("-XX:+ZGenerational");
        }
        add(&format!("-XX:SoftMaxHeapSize={}m", (plan.max_mb as f64 * 0.8) as i64));
    } else {
        let big = plan.max_mb >= 8192;
        add("-XX:+UseG1GC");
        add("-XX:MaxGCPauseMillis=15");
        add("-XX:+UnlockExperimentalVMOptions");
        add(&format!("-XX:G1NewSizePercent={}", if big { 30 } else { 20 }));
        add(&format!("-XX:G1MaxNewSizePercent={}", if big { 40 } else { 50 }));
        add("-XX:G1ReservePercent=20");
        add(&format!(
            "-XX:G1HeapRegionSize={}",
            if plan.max_mb > 8192 { "32M" } else if plan.max_mb > 4096 { "16M" } else { "8M" }
        ));
        add("-XX:G1MixedGCCountTarget=4");
        add("-XX:InitiatingHeapOccupancyPercent=15");
        add("-XX:G1RSetUpdatingPauseTimePercent=5");
        add("-XX:+ParallelRefProcEnabled");
        if java_feature >= 12 {
            add("-XX:G1PeriodicGCInterval=30000");
        }
        add(&format!("-XX:MinHeapFreeRatio={}", if plan.relaxed_heap { 40 } else { 10 }));
        add(&format!("-XX:MaxHeapFreeRatio={}", if plan.relaxed_heap { 70 } else { 30 }));
        add("-XX:+ExplicitGCInvokesConcurrent");
    }
    args
}

/// The heap a crash report of the last two weeks ran out of, plus 1 GB.
pub fn recent_oom_floor_mb(env: &Env, id: &str) -> i64 {
    let dir = env.instance_dir(id).join("crash-reports");
    let stats = env.instance_dir(id).join("velo").join("memory-stats.json");
    let mut since = SystemTime::now() - Duration::from_secs(14 * 24 * 3600);
    if let Ok(modified) = std::fs::metadata(stats).and_then(|m| m.modified()) {
        since = since.max(modified);
    }
    let mut floor = 0;
    for entry in std::fs::read_dir(dir).into_iter().flatten().flatten() {
        if !entry.file_name().to_string_lossy().ends_with(".txt") {
            continue;
        }
        let Ok(meta) = entry.metadata() else {
            continue;
        };
        if meta.modified().is_ok_and(|m| m < since) || meta.len() > 4_000_000 {
            continue;
        }
        let Ok(text) = std::fs::read_to_string(entry.path()) else {
            continue;
        };
        if !text.contains("java.lang.OutOfMemoryError: Java heap space") {
            continue;
        }
        if let Some(mb) = first_xmx_mb(&text) {
            floor = floor.max(mb + 1024);
        }
    }
    floor
}

/// The first `-Xmx<number>[mMgG]` in the text, in MB.
fn first_xmx_mb(text: &str) -> Option<i64> {
    text.match_indices("-Xmx").find_map(|(at, _)| {
        let rest = &text[at + 4..];
        let digits: String = rest.chars().take_while(char::is_ascii_digit).collect();
        let unit = rest[digits.len()..].chars().next()?;
        let value: i64 = digits.parse().ok()?;
        match unit {
            'm' | 'M' => Some(value),
            'g' | 'G' => Some(value * 1024),
            _ => None,
        }
    })
}

fn read_learned(env: &Env, id: &str) -> Option<Learned> {
    let text = std::fs::read_to_string(env.instance_dir(id).join("velo").join("memory-stats.json")).ok()?;
    let json: Value = serde_json::from_str(&text).ok()?;
    let long = |v: &Value| v.as_i64().or_else(|| v.as_f64().map(|f| f as i64));
    let mut peak = long(&json["peakLiveAfterGcMb"])?;
    if let Some(recent) = json.get("recentPeakMb") {
        peak = peak.max(long(recent)?);
    }
    (peak > 256).then(|| Learned {
        peak_live_mb: peak,
        gc_percent: json["gcTimePercent"].as_f64().unwrap_or(0.0),
        near_oom: json["nearOom"].as_bool().unwrap_or(false),
    })
}

pub fn render_distance(game_dir: &Path) -> i64 {
    std::fs::read_to_string(game_dir.join("options.txt"))
        .ok()
        .and_then(|text| text.lines().find_map(|l| l.strip_prefix("renderDistance:").and_then(|v| v.trim().parse().ok())))
        .unwrap_or(12)
}

fn count_jars(dir: &Path) -> i64 {
    std::fs::read_dir(dir)
        .map(|d| d.flatten().filter(|e| e.file_name().to_string_lossy().ends_with(".jar")).count() as i64)
        .unwrap_or(0)
}

fn count_entries(dir: &Path) -> i64 {
    std::fs::read_dir(dir).map(|d| d.flatten().count() as i64).unwrap_or(0)
}

fn folder_size_mb(dir: &Path) -> i64 {
    fn walk(dir: &Path) -> u64 {
        std::fs::read_dir(dir)
            .into_iter()
            .flatten()
            .flatten()
            .map(|e| match e.file_type() {
                Ok(t) if t.is_dir() => walk(&e.path()),
                Ok(t) if t.is_file() => e.metadata().map_or(0, |m| m.len()),
                _ => 0,
            })
            .sum()
    }
    (walk(dir) / (1024 * 1024)) as i64
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn java_style_rounding() {
        assert_eq!(fixed(4.25, 1), "4.3");
        assert_eq!(fixed(15.5, 0), "16");
        assert_eq!(fixed(9.96, 1), "10.0");
        assert_eq!(fixed(4.0, 1), "4.0");
        assert_eq!(fixed(0.04, 1), "0.0");
    }

    #[test]
    fn xmx() {
        assert_eq!(first_xmx_mb("JVM: -Xmx4g -Xms1g"), Some(4096));
        assert_eq!(first_xmx_mb("-Xmx2048m"), Some(2048));
    }
}
