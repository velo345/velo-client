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
    /// ZGC's `SoftMaxHeapSize`: what it aims to stay under (it still grows to `max_mb` when the game needs it).
    pub soft_mb: i64,
    /// The profile's "Low memory mode": a tight heap that is handed back to the system.
    pub low: bool,
    /// What [`reserve_up_front`] decided (Rust only); `NotChecked` until it runs.
    pub reserve: Reserve,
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

/// [`machine`] for a launch: free memory is the median of a few reads over ~1.2 s, so a short dip (a build finishing,
/// a browser tab loading) doesn't pick the heap and collector for the whole session. Blocks for that long.
pub fn machine_for_launch() -> Machine {
    let mut pc = machine();
    if pc.available_mb <= 0 {
        return pc;
    }
    let mut reads = vec![pc.available_mb];
    for _ in 0..4 {
        std::thread::sleep(Duration::from_millis(300));
        let read = machine().available_mb;
        if read > 0 {
            reads.push(read);
        }
    }
    pc.available_mb = median(&mut reads);
    pc
}

fn median(values: &mut [i64]) -> i64 {
    values.sort_unstable();
    values[values.len() / 2]
}

pub fn is_legacy_default(instance: &Instance) -> bool {
    instance.ram_max_mb == Some(4096) && instance.ram_min_mb.is_none_or(|m| m == 4096)
}

/// What ZGC costs on top of G1 once it has a soft target, with some margin.
const ZGC_EXTRA_MB: i64 = 768;

/// The heap ZGC aims to stay under: at least 70 % of the maximum, more for big modpacks, never above 80 %.
/// A fixed 1.28 GB sat under the live data of profiles like Distant Horizons + Essential (1.0-1.5 GB), so ZGC collected
/// back to back: 9 of 35 ZGC installs in the perf reports ran 300 to 3,100 collections a minute, and every collection's
/// safepoints stalled the render thread up to 80 ms on a busy CPU. Measured 2026-12-12 (26.2 + Distant Horizons, 3 GB):
/// 1280 MB -> 1,420 collections in 100 s, 48 safepoints over 20 ms, 197 FPS, 1% low 35; 2200 MB -> 90, 2-3, 261 FPS,
/// 1% low 63, the heap's peak only 70 MB higher.
fn soft_heap_mb(max_mb: i64, mods: i64) -> i64 {
    (1024 + 6 * mods).max(1280).max((max_mb as f64 * 0.7) as i64).min((max_mb as f64 * 0.8) as i64)
}

/// The largest heap (256 MB steps, at most `wanted_max`) at which ZGC's footprint fits the free memory: it aims for the
/// soft target, not the maximum, so that is what counts - with its overhead over G1 and the planner's safety margin.
/// `None` when even `floor_max` would not fit.
fn zgc_fit(available: i64, overhead: i64, mods: i64, wanted_max: i64, floor_max: i64) -> Option<i64> {
    let mut max = wanted_max / 256 * 256;
    while max >= floor_max {
        if soft_heap_mb(max, mods) + overhead + SAFETY_MB + ZGC_EXTRA_MB <= available {
            return Some(max);
        }
        max -= 256;
    }
    None
}

/// The collector and heap the last launch of a profile used, kept so one low-memory moment does not flip a profile that
/// ran ZGC back to a small G1 heap (measured 2026-12-13: 3 GB G1 -> 103 collections/min, 2.6 s of pauses, while a minute
/// later 9 GB were free).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Remembered {
    pub zgc: bool,
    pub max_mb: i64,
    pub total_mb: i64,
}

const REMEMBER_DAYS: u64 = 30;

fn remembered_path(env: &Env, id: &str) -> std::path::PathBuf {
    env.instance_dir(id).join("velo").join("heap-plan.json")
}

pub fn read_remembered(env: &Env, id: &str) -> Option<Remembered> {
    let path = remembered_path(env, id);
    let age = std::fs::metadata(&path).ok()?.modified().ok()?.elapsed().unwrap_or_default();
    if age > Duration::from_secs(REMEMBER_DAYS * 86_400) {
        return None;
    }
    let json: Value = serde_json::from_str(&std::fs::read_to_string(path).ok()?).ok()?;
    Some(Remembered { zgc: json["zgc"].as_bool()?, max_mb: json["maxMb"].as_i64()?, total_mb: json["totalMb"].as_i64()? })
}

/// Called by the launch (not by previews). Only an automatic plan is worth remembering: a manual one says nothing about
/// what the PC can carry.
pub fn remember(env: &Env, instance: &Instance, plan: &Plan, total_mb: i64) {
    let Some(id) = instance.id.as_deref() else { return };
    if !plan.automatic || plan.low {
        return;
    }
    let path = remembered_path(env, id);
    if let Some(dir) = path.parent() {
        let _ = std::fs::create_dir_all(dir);
    }
    let json = serde_json::json!({ "zgc": plan.gc == Gc::Zgc, "maxMb": plan.max_mb, "totalMb": total_mb });
    let _ = std::fs::write(path, json.to_string());
}

/// The smallest heap at which a profile that already ran ZGC keeps it, and the smallest for a fresh pick.
const ZGC_FLOOR_MB: i64 = 3072;
const ZGC_FLOOR_STICKY_MB: i64 = 2560;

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
    let wanted_max_mb = max_mb;
    let mut lowered_reason = None;
    if available > 0 {
        let budget = available - overhead - SAFETY_MB;
        if automatic && max_mb > budget {
            let rounded = (budget as f64 / 256.0 + 0.5).floor() as i64 * 256;
            let fitted = need_mb.max(rounded);
            if fitted < max_mb {
                lowered_reason = Some(reasons.len());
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
    let mods = instance.and_then(|i| i.id.as_deref()).map_or(0, |id| count_jars(&env.mods_dir(id)));
    let remembered = instance.and_then(|i| i.id.as_deref()).and_then(|id| read_remembered(env, id)).filter(|r| (r.total_mb - total).abs() < total / 10);
    let gc = match settings.gc {
        GcMode::Zgc => Gc::Zgc,
        GcMode::G1 => Gc::G1,
        GcMode::Auto => {
            // Measured 2026-12-09 (26.2 spawn): with a soft heap target ZGC costs ~0.4 GB over G1 (not 1.8 GB without
            // one) and about doubles the 0.1% low frame rate, also with only 4 CPU threads - so 12 GB PCs get it too.
            let threads = std::thread::available_parallelism().map_or(1, |n| n.get());
            let eligible = threads >= 4 && if available > 0 { total >= 11_000 } else { total >= 15_000 };
            let sticky = remembered.is_some_and(|r| r.zgc);
            if eligible && available <= 0 {
                reasons.push("ZGC: smoother frames, enough free memory for it".to_string());
                Gc::Zgc
            } else if eligible {
                // ZGC counts with its soft target, so when memory is short it keeps ZGC on a smaller heap (3 GB is
                // measured fine) instead of dropping to G1 on whatever G1 would fit.
                let floor = if automatic { need_mb.max(if sticky { ZGC_FLOOR_STICKY_MB } else { ZGC_FLOOR_MB }) } else { max_mb };
                match zgc_fit(available, overhead, mods, wanted_max_mb, floor.min(wanted_max_mb)) {
                    Some(fit) if automatic || fit >= max_mb => {
                        if fit < wanted_max_mb {
                            if let Some(i) = lowered_reason.take() {
                                reasons.remove(i);
                            }
                            reasons.push(format!("Lowered from {} GB to fit free memory ({} GB free), ZGC kept", gb(wanted_max_mb), gb(available)));
                            if warning.as_deref().is_some_and(|w| w.starts_with("Only ")) {
                                warning = None;
                            }
                        } else {
                            reasons.push("ZGC: smoother frames, enough free memory for it".to_string());
                        }
                        if automatic {
                            max_mb = fit;
                        }
                        Gc::Zgc
                    }
                    _ => Gc::G1,
                }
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
    // Low memory mode (opt-in): measured 2026-12-09, ~0.6 GB less while playing, 1% low frame rate down by a quarter
    let low = instance.is_some_and(|i| i.low_memory());
    let (gc, min_mb, relaxed_heap) = if low {
        reasons.push("Low memory mode: less RAM, more short stutters".to_string());
        (Gc::G1, max_mb.min(384), false)
    } else {
        (gc, min_mb, relaxed_heap)
    };
    Plan { max_mb, min_mb, gc, automatic, reasons, warning, relaxed_heap, soft_mb: soft_heap_mb(max_mb, mods), low, reserve: Reserve::NotChecked }
}

// ---- reserve memory up front (Rust only, owner 2026-12-01; not in Java's MemoryPlanner) ----
//
// Measured 2026-12-01 (26.2 Vulkan, G1, Xmx 3 GB, ~650 MB live): the heap sat at ~1.1 GB and collected 32-38 times in 30 s;
// with -Xms2048m it collected 9 times and the standing 1% low went 311 -> 403 FPS, for ~560 MB more RSS that G1 never gives
// back below -Xms. So: raise -Xms only where the PC has room for that floor and still keeps a reserve for the desktop.

/// Free memory that must stay untouched after the raised heap floor and the game's native memory: the OS, a browser,
/// Discord (and the planner's 1 GB safety margin).
pub const DESKTOP_RESERVE_MB: i64 = 4096;

/// Why the minimum heap was (not) raised.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Reserve {
    NotChecked,
    /// -Xms raised to this many MB.
    Raised(i64),
    /// The profile turned it off.
    Disabled,
    /// The profile's own JVM arguments set the heap (-Xms / -Xmx / ...): ours could clash with them.
    OwnHeapFlags,
    /// ZGC: only G1 was measured with a raised floor.
    Zgc,
    /// Under ~12 GB of RAM.
    SmallPc,
    /// Free memory unknown (macOS).
    Unknown,
    /// Another game is running: its heap can still grow into what is free now.
    OtherGames,
    /// Not enough free memory right now for a higher floor plus the desktop reserve.
    NoRoom,
    /// The heap floor is already as high as the rule would set it.
    AlreadyHigh,
}

impl Reserve {
    /// One line for the profile settings and the launch log.
    pub fn describe(self) -> String {
        match self {
            Reserve::NotChecked => String::new(),
            Reserve::Raised(mb) => format!("{} GB reserved up front", fixed(mb as f64 / 1024.0, 1)),
            Reserve::Disabled => "Off for this profile".to_string(),
            Reserve::OwnHeapFlags => "Off: the extra JVM args set the heap size".to_string(),
            Reserve::Zgc => "Not needed with ZGC".to_string(),
            Reserve::SmallPc => "Off on PCs with less than 12 GB of RAM".to_string(),
            Reserve::Unknown => "Off: free memory can't be read on this PC".to_string(),
            Reserve::OtherGames => "Off while another game is running".to_string(),
            Reserve::NoRoom => "Off right now: not enough free memory".to_string(),
            Reserve::AlreadyHigh => "Already reserved".to_string(),
        }
    }
}

/// The highest heap floor for this PC's size; `None` = never raised.
fn reserve_tier_mb(total: i64) -> Option<i64> {
    match total {
        30_000.. => Some(3072),
        15_000.. => Some(2048),
        11_000.. => Some(1536),
        _ => None,
    }
}

/// Everything [`reserve_heap`] decides on, so it can be tested without a PC.
#[derive(Clone, Copy, Debug)]
pub struct ReserveInputs {
    pub total_mb: i64,
    /// -1 when unknown.
    pub available_mb: i64,
    pub max_mb: i64,
    /// Today's -Xms.
    pub min_mb: i64,
    pub overhead_mb: i64,
    pub gc: Gc,
    /// Games from this launcher that are running now (Instant Play's parked game too).
    pub other_games: usize,
    pub own_heap_flags: bool,
    pub disabled: bool,
}

/// The rule: on G1, PCs with 12 GB+ and nothing else of ours running, -Xms = min(Xmx, max(1024, Xmx / 2), tier) where the
/// tier is 1.5 / 2 / 3 GB for 12 / 16 / 32 GB+ PCs, lowered to what is free right now after the game's native memory and
/// [`DESKTOP_RESERVE_MB`] (in 256 MB steps). Never below today's floor, never above -Xmx.
pub fn reserve_heap(i: ReserveInputs) -> Reserve {
    if i.disabled {
        return Reserve::Disabled;
    }
    if i.own_heap_flags {
        return Reserve::OwnHeapFlags;
    }
    if i.gc != Gc::G1 {
        return Reserve::Zgc;
    }
    let Some(tier) = reserve_tier_mb(i.total_mb) else {
        return Reserve::SmallPc;
    };
    if i.available_mb <= 0 {
        return Reserve::Unknown;
    }
    if i.other_games > 0 {
        return Reserve::OtherGames;
    }
    let target = i.max_mb.min(1024.max(i.max_mb / 2)).min(tier);
    if target <= i.min_mb {
        return Reserve::AlreadyHigh;
    }
    let room = (i.available_mb - i.overhead_mb - DESKTOP_RESERVE_MB).max(0) / 256 * 256;
    let floor = target.min(room);
    if floor <= i.min_mb {
        return Reserve::NoRoom;
    }
    Reserve::Raised(floor)
}

/// True when the arguments set the heap size themselves (any of the forms the JVM takes).
pub fn sets_own_heap(args: &[&str]) -> bool {
    args.iter().any(|a| {
        ["-Xms", "-Xmx", "-XX:InitialHeapSize=", "-XX:MaxHeapSize=", "-XX:MinHeapSize="].iter().any(|p| a.starts_with(p))
    })
}

/// Applies the rule to a plan: raises `min_mb` when it says so and records the decision in `plan.reserve`.
pub fn reserve_up_front(plan: &mut Plan, pc: Machine, overhead_mb: i64, instance: &Instance, extra_jvm: &[String], other_games: usize) {
    if instance.low_memory() {
        plan.reserve = Reserve::Disabled;
        return;
    }
    let own: Vec<&str> = instance.extra_jvm_args.as_deref().unwrap_or("").split_whitespace().chain(extra_jvm.iter().map(String::as_str)).collect();
    let decision = reserve_heap(ReserveInputs {
        total_mb: pc.total_mb,
        available_mb: pc.available_mb,
        max_mb: plan.max_mb,
        min_mb: plan.min_mb,
        overhead_mb,
        gc: plan.gc,
        other_games,
        own_heap_flags: sets_own_heap(&own),
        disabled: instance.reserve_memory() == Some(false),
    });
    if let Reserve::Raised(mb) = decision {
        plan.min_mb = mb;
    }
    plan.reserve = decision;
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
    let mut args = vec![format!("-Xmx{}m", plan.max_mb), format!("-Xms{}m", plan.min_mb), "-XX:MetaspaceSize=512m".to_string()];
    let mut add = |a: &str| args.push(a.to_string());
    if plan.gc == Gc::Zgc && java_feature >= 15 {
        add("-XX:+UseZGC");
        if (21..=22).contains(&java_feature) {
            add("-XX:+ZGenerational");
        }
        add(&format!("-XX:SoftMaxHeapSize={}m", plan.soft_mb));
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
            add(if plan.low { "-XX:G1PeriodicGCInterval=15000" } else { "-XX:G1PeriodicGCInterval=30000" });
        }
        let (free_min, free_max) = if plan.low { (5, 20) } else if plan.relaxed_heap { (40, 70) } else { (10, 30) };
        add(&format!("-XX:MinHeapFreeRatio={free_min}"));
        add(&format!("-XX:MaxHeapFreeRatio={free_max}"));
        if plan.low {
            add("-XX:+UseStringDeduplication");
        }
        add("-XX:+ExplicitGCInvokesConcurrent");
        // Looking for classes to unload stops the game in every marking cycle (a cycle a second on a tight heap): 5.9 ms on
        // average and 17 ms at worst with Velo alone, 20-30 ms in big packs (BUG-197, BUG-198); 0.5 ms without it. The game
        // hardly ever drops classes. A full metaspace would now mean a full collection, hence the 512 MB above.
        add("-XX:-ClassUnloadingWithConcurrentMark");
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
    fn low_memory_mode_is_a_tight_g1_heap() {
        let mut plan = Plan { max_mb: 4096, min_mb: 384, gc: Gc::G1, automatic: true, reasons: vec![], warning: None, relaxed_heap: false, soft_mb: 1280, low: true, reserve: Reserve::NotChecked };
        let args = jvm_args(&plan, 25);
        for flag in ["-Xms384m", "-XX:MaxHeapFreeRatio=20", "-XX:+UseStringDeduplication"] {
            assert!(args.iter().any(|a| a == flag), "{flag} in {args:?}");
        }
        plan.low = false;
        assert!(!jvm_args(&plan, 25).iter().any(|a| a == "-XX:+UseStringDeduplication"));
    }

    #[test]
    fn zgc_soft_target_grows_with_the_mods_and_stays_under_the_maximum() {
        assert_eq!(soft_heap_mb(3072, 20), 2150);
        assert_eq!(soft_heap_mb(3162, 43), 2213);
        assert_eq!(soft_heap_mb(6144, 150), 4300);
        assert_eq!(soft_heap_mb(1536, 200), 1228);
        assert_eq!(soft_heap_mb(1600, 0), 1280);
    }

    #[test]
    fn zgc_fit_keeps_zgc_on_a_smaller_heap() {
        // 43 mods, overhead 1945: the 04:25 case, 6.1 GB free, wanted 6 GB
        assert_eq!(zgc_fit(6100, 1945, 43, 6144, 3072), Some(3328));
        // plenty free: the wanted heap
        assert_eq!(zgc_fit(12_000, 1945, 43, 6144, 3072), Some(6144));
        // really short: below the floor -> G1
        assert_eq!(zgc_fit(4500, 1945, 43, 6144, 3072), None);
    }

    #[test]
    fn a_short_dip_does_not_move_the_median() {
        assert_eq!(median(&mut [9000, 9100, 3000, 8900, 9050]), 9000);
        assert_eq!(median(&mut [3000, 3100, 9000, 3200, 3050]), 3100); // sustained: follows it
    }

    #[test]
    fn remembered_plan_roundtrips() {
        let dir = std::env::temp_dir().join(format!("velo-heap-plan-{}", std::process::id()));
        let mut env = Env::new("1.0.0".into(), true, dir.join("res"), dir.join("nojava"));
        env.root = dir.clone();
        let mut inst = Instance::default();
        inst.id = Some("p1".into());
        let plan = Plan { max_mb: 6144, min_mb: 2048, gc: Gc::Zgc, automatic: true, reasons: vec![], warning: None, relaxed_heap: false, soft_mb: 4300, low: false, reserve: Reserve::NotChecked };
        remember(&env, &inst, &plan, 15_777);
        assert_eq!(read_remembered(&env, "p1"), Some(Remembered { zgc: true, max_mb: 6144, total_mb: 15_777 }));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn java_style_rounding() {
        assert_eq!(fixed(4.25, 1), "4.3");
        assert_eq!(fixed(15.5, 0), "16");
        assert_eq!(fixed(9.96, 1), "10.0");
        assert_eq!(fixed(4.0, 1), "4.0");
        assert_eq!(fixed(0.04, 1), "0.0");
    }

    /// Today's floor for a maximum, as `plan` sets it.
    fn today(max: i64) -> i64 {
        max.min(1024.max(2048.min(max / 3)))
    }

    fn inputs(total: i64, available: i64, max: i64) -> ReserveInputs {
        ReserveInputs {
            total_mb: total,
            available_mb: available,
            max_mb: max,
            min_mb: today(max),
            overhead_mb: 1600,
            gc: Gc::G1,
            other_games: 0,
            own_heap_flags: false,
            disabled: false,
        }
    }

    // MemTotal of real machines: 8 GB ~ 7917, 16 GB ~ 15_800, 32 GB ~ 31_900, 64 GB ~ 64_200 MB
    #[test]
    fn reserve_tiers() {
        // 8 GB: never
        assert_eq!(reserve_heap(inputs(7917, 6000, 3584)), Reserve::SmallPc);
        // 12 GB: 1.5 GB at most
        assert_eq!(reserve_heap(inputs(11_700, 9000, 3072)), Reserve::Raised(1536));
        // 16 GB with plenty free: Xmx 4 GB -> 2 GB (the measured setting)
        assert_eq!(reserve_heap(inputs(15_800, 9000, 4096)), Reserve::Raised(2048));
        // 16 GB, Xmx 3 GB: half of it
        assert_eq!(reserve_heap(inputs(15_800, 9000, 3072)), Reserve::Raised(1536));
        // 32 GB with G1 (ZGC is turned off): 3 GB
        assert_eq!(reserve_heap(inputs(31_900, 20_000, 8192)), Reserve::Raised(3072));
        // 64 GB: same 3 GB tier, Xmx 10 GB
        assert_eq!(reserve_heap(inputs(64_200, 50_000, 10_240)), Reserve::Raised(3072));
        // never above Xmx; Xmx 2 GB: half is the 1 GB it already has
        assert_eq!(reserve_heap(inputs(31_900, 20_000, 2048)), Reserve::AlreadyHigh);
    }

    #[test]
    fn reserve_follows_free_memory() {
        // 16 GB, only 6 GB free: 6000 - 1600 - 4096 = 304 -> 256, below today's 1365: nothing
        assert_eq!(reserve_heap(inputs(15_800, 6000, 4096)), Reserve::NoRoom);
        // 7.5 GB free: 7500 - 1600 - 4096 = 1804 -> 1792
        assert_eq!(reserve_heap(inputs(15_800, 7500, 4096)), Reserve::Raised(1792));
        // the raise never leaves less than the desktop reserve free
        for available in (3000..20_000).step_by(37) {
            let i = inputs(15_800, available, 4096);
            if let Reserve::Raised(mb) = reserve_heap(i) {
                assert!(available - i.overhead_mb - mb >= DESKTOP_RESERVE_MB, "{available}");
                assert!(mb <= i.max_mb && mb > i.min_mb);
            }
        }
        assert_eq!(reserve_heap(inputs(15_800, -1, 4096)), Reserve::Unknown);
    }

    #[test]
    fn reserve_opt_outs() {
        let roomy = inputs(31_900, 20_000, 6144);
        assert_eq!(reserve_heap(ReserveInputs { other_games: 1, ..roomy }), Reserve::OtherGames);
        assert_eq!(reserve_heap(ReserveInputs { other_games: 2, ..roomy }), Reserve::OtherGames);
        assert_eq!(reserve_heap(ReserveInputs { own_heap_flags: true, ..roomy }), Reserve::OwnHeapFlags);
        assert_eq!(reserve_heap(ReserveInputs { disabled: true, ..roomy }), Reserve::Disabled);
        assert_eq!(reserve_heap(ReserveInputs { gc: Gc::Zgc, ..roomy }), Reserve::Zgc);
        assert!(sets_own_heap(&["-Dfoo=bar", "-Xms3g"]));
        assert!(sets_own_heap(&["-Xmx1g"]));
        assert!(sets_own_heap(&["-XX:InitialHeapSize=2147483648"]));
        assert!(!sets_own_heap(&["-Xss4M", "-XX:MaxPermSize=1g", "-XX:+UseG1GC"]));
    }

    #[test]
    fn reserve_on_a_plan() {
        let mut plan = Plan { max_mb: 4096, min_mb: 1365, gc: Gc::G1, automatic: false, reasons: vec![], warning: None, relaxed_heap: true, soft_mb: 3276, low: false, reserve: Reserve::NotChecked };
        let pc = Machine { total_mb: 15_800, available_mb: 10_000 };
        let custom = Instance { extra_jvm_args: Some("-Xms1g -Dfoo=bar".into()), ..Default::default() };
        reserve_up_front(&mut plan, pc, 1600, &custom, &[], 0);
        assert_eq!((plan.min_mb, plan.reserve), (1365, Reserve::OwnHeapFlags));
        reserve_up_front(&mut plan, pc, 1600, &Instance::default(), &["-Xmx2g".into()], 0);
        assert_eq!(plan.reserve, Reserve::OwnHeapFlags);
        let off = Instance::default().with_reserve_memory(Some(false));
        assert_eq!(off.reserve_memory(), Some(false));
        reserve_up_front(&mut plan, pc, 1600, &off, &[], 0);
        assert_eq!((plan.min_mb, plan.reserve), (1365, Reserve::Disabled));
        reserve_up_front(&mut plan, pc, 1600, &Instance::default(), &[], 1);
        assert_eq!(plan.reserve, Reserve::OtherGames);
        reserve_up_front(&mut plan, pc, 1600, &off.with_reserve_memory(None), &[], 0);
        assert_eq!((plan.min_mb, plan.reserve), (2048, Reserve::Raised(2048)));
        assert_eq!(jvm_args(&plan, 25)[1], "-Xms2048m");
        // Automatic writes nothing into the profile file
        assert_eq!(serde_json::to_string(&off.with_reserve_memory(None)).unwrap(), serde_json::to_string(&Instance::default()).unwrap());
    }

    #[test]
    fn xmx() {
        assert_eq!(first_xmx_mb("JVM: -Xmx4g -Xms1g"), Some(4096));
        assert_eq!(first_xmx_mb("-Xmx2048m"), Some(2048));
    }
}
