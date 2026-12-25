//! `launch/SystemHealth`: a quick look at the PC before the game starts.

use crate::running;
use velo_core::env::Env;
use velo_core::instance::Instance;
use velo_core::memory::{self, fixed};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Level {
    Ok,
    Info,
    Warn,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Finding {
    pub level: Level,
    pub title: String,
    pub detail: String,
}

/// Everything the findings are decided from.
#[derive(Clone, Debug)]
pub struct Inputs {
    pub windows: bool,
    pub plan_warning: Option<String>,
    pub plan_max_mb: i64,
    pub total_mb: i64,
    /// -1 when unknown.
    pub free_mb: i64,
    pub overhead_mb: i64,
    /// -1 when unknown.
    pub swap_mb: i64,
    /// -1 when unknown.
    pub disk_mb: i64,
    /// Games running from this launcher / Minecraft processes of others.
    pub ours: usize,
    pub others: usize,
    pub cores: usize,
}

pub fn findings(i: &Inputs) -> Vec<Finding> {
    let mut out = Vec::new();
    let mut add = |level, title: &str, detail: String| out.push(Finding { level, title: title.into(), detail });
    match &i.plan_warning {
        Some(warning) => add(Level::Warn, "Memory", warning.clone()),
        None => add(
            Level::Ok,
            "Memory",
            format!(
                "{} GB for the game, {} GB free of {} GB.",
                fixed(i.plan_max_mb as f64 / 1024.0, 1),
                if i.free_mb > 0 { fixed(i.free_mb as f64 / 1024.0, 1) } else { "?".into() },
                fixed(i.total_mb as f64 / 1024.0, 0)
            ),
        ),
    }
    // swap / page file: without it a full RAM doesn't slow things down, it freezes the PC
    if i.swap_mb >= 0 {
        let title = if i.windows { "Page file" } else { "Swap" };
        if i.swap_mb < 512 && i.total_mb < 24 * 1024 {
            // only worth interrupting a launch when memory is also tight right now
            let tight = i.free_mb > 0 && i.free_mb < i.plan_max_mb + i.overhead_mb + 2048;
            add(
                if tight { Level::Warn } else { Level::Info },
                title,
                format!(
                    "{} - when RAM runs out the PC freezes instead of slowing down. {}",
                    if i.windows { "The Windows page file is off or tiny" } else { "This system has no swap" },
                    if i.windows {
                        "Set the page file to \"System managed\" (System > Advanced > Performance)."
                    } else {
                        "Adding a 4-8 GB swap file prevents hard freezes."
                    }
                ),
            );
        } else {
            add(Level::Ok, title, format!("{} GB available as a safety net.", fixed(i.swap_mb as f64 / 1024.0, 1)));
        }
    }
    // a full disk corrupts saves
    if i.disk_mb >= 0 {
        let gb = i.disk_mb as f64 / 1024.0;
        if i.disk_mb < 1024 {
            add(
                Level::Warn,
                "Disk space",
                format!("Only {} GB free - worlds can get corrupted when the disk fills up while saving. Free some space first.", fixed(gb, 1)),
            );
        } else if i.disk_mb < 4096 {
            add(Level::Info, "Disk space", format!("{} GB free - getting low.", fixed(gb, 1)));
        } else {
            add(Level::Ok, "Disk space", format!("{} GB free.", fixed(gb, 0)));
        }
    }
    let (ours, others) = (i.ours, i.others);
    if ours + others > 0 {
        let who = if ours > 0 && others > 0 {
            format!("{ours} from Velo and {others} from other launchers")
        } else if ours > 0 {
            format!("{ours} from Velo")
        } else {
            format!("{others} from another launcher")
        };
        let tight = i.free_mb > 0 && i.free_mb < i.plan_max_mb + i.overhead_mb + 1024;
        add(
            if tight { Level::Warn } else { Level::Info },
            "Already running",
            format!(
                "Minecraft is already running ({who}).{}",
                if tight { " There isn't enough free memory for another one - close it first." } else { "" }
            ),
        );
    }
    if i.cores <= 2 {
        add(Level::Info, "CPU", format!("{} CPU threads - pick the Performance mode in-game for steadier FPS.", i.cores));
    }
    out
}

pub fn check(env: &Env, instance: Option<&Instance>) -> Vec<Finding> {
    let settings = velo_core::store::load_settings(&velo_core::paths::Layout::new(&env.root));
    let pc = memory::machine();
    let plan = memory::plan(env, instance, &settings, pc);
    let disk_of = match instance.and_then(|i| i.id.as_deref()) {
        Some(id) => env.instance_dir(id),
        None => env.root.clone(),
    };
    findings(&Inputs {
        windows: cfg!(windows),
        plan_warning: plan.warning.clone(),
        plan_max_mb: plan.max_mb,
        total_mb: pc.total_mb,
        free_mb: pc.available_mb,
        overhead_mb: memory::native_overhead_mb(env, instance),
        swap_mb: total_swap_mb(),
        disk_mb: free_disk_mb(&disk_of),
        ours: running::running().len(),
        others: other_minecraft_processes(),
        cores: std::thread::available_parallelism().map_or(1, |n| n.get()),
    })
}

/// Only the findings worth interrupting a launch for, minus the ones the player silenced.
pub fn warnings(env: &Env, findings: &[Finding]) -> Vec<Finding> {
    let silenced = velo_core::store::load_settings(&velo_core::paths::Layout::new(&env.root)).silenced_checks;
    findings.iter().filter(|f| f.level == Level::Warn && !silenced.contains(&f.title)).cloned().collect()
}

/// "Don't warn me again" for these findings' kinds.
pub fn silence(env: &Env, findings: &[Finding]) -> std::io::Result<()> {
    let layout = velo_core::paths::Layout::new(&env.root);
    let mut settings = velo_core::store::load_settings(&layout);
    for finding in findings {
        if !settings.silenced_checks.contains(&finding.title) {
            settings.silenced_checks.push(finding.title.clone());
        }
    }
    velo_core::store::save_settings(&layout, &settings)
}

fn total_swap_mb() -> i64 {
    if cfg!(target_os = "linux") {
        let text = std::fs::read_to_string("/proc/meminfo").unwrap_or_default();
        return crate::memory_guard::mem_info_mb(&text, "SwapTotal:").unwrap_or(-1);
    }
    if cfg!(windows) {
        // Java reports the commit limit minus RAM here, which is the page file's size
        let mut system = sysinfo::System::new();
        system.refresh_memory();
        return (system.total_swap() / (1024 * 1024)) as i64;
    }
    -1
}

fn free_disk_mb(path: &std::path::Path) -> i64 {
    path.ancestors()
        .find(|p| p.exists())
        .and_then(|p| fs4::available_space(p).ok())
        .map_or(-1, |bytes| (bytes / (1024 * 1024)) as i64)
}

fn is_minecraft(command: &str, args: &str) -> bool {
    command.to_lowercase().contains("java")
        && ["net.minecraft.client.main.Main", "net.fabricmc.loader.impl.launch.knot.KnotClient", "cpw.mods.bootstraplauncher"]
            .iter()
            .any(|k| args.contains(k))
}

/// Java processes running Minecraft that this launcher didn't start.
fn other_minecraft_processes() -> usize {
    let mut skip: Vec<u32> = running::running().iter().map(|r| r.process.pid()).collect();
    skip.push(std::process::id());
    #[cfg(target_os = "linux")]
    {
        std::fs::read_dir("/proc")
            .into_iter()
            .flatten()
            .flatten()
            .filter(|e| e.file_name().to_str().and_then(|n| n.parse::<u32>().ok()).is_some_and(|pid| !skip.contains(&pid)))
            .filter(|e| {
                // other users' processes can't be read, as in Java
                let Ok(exe) = std::fs::read_link(e.path().join("exe")) else {
                    return false;
                };
                let cmdline = std::fs::read(e.path().join("cmdline")).unwrap_or_default();
                let args: Vec<_> = cmdline.split(|b| *b == 0).skip(1).map(String::from_utf8_lossy).collect();
                is_minecraft(&exe.to_string_lossy(), &args.join(" "))
            })
            .count()
    }
    #[cfg(not(target_os = "linux"))]
    {
        let mut system = sysinfo::System::new();
        system.refresh_processes_specifics(
            sysinfo::ProcessesToUpdate::All,
            true,
            sysinfo::ProcessRefreshKind::nothing().with_cmd(sysinfo::UpdateKind::Always).with_exe(sysinfo::UpdateKind::Always),
        );
        system
            .processes()
            .iter()
            .filter(|(pid, _)| !skip.contains(&pid.as_u32()))
            .filter(|(_, p)| {
                let command = p.exe().map(|e| e.to_string_lossy().into_owned()).unwrap_or_default();
                let args: Vec<_> = p.cmd().iter().skip(1).map(|a| a.to_string_lossy()).collect();
                is_minecraft(&command, &args.join(" "))
            })
            .count()
    }
}
