//! `launch/FirstRunOptions`, `LegacyOptions`, `ImmediatelyFastConfig`, `ForeignClientJars`.

use crate::env::Env;
use crate::log;
use crate::version::GameVersion;
use std::io;
use std::path::Path;

pub(crate) fn lines(file: &Path) -> io::Result<Vec<String>> {
    match std::fs::read_to_string(file) {
        Ok(text) => Ok(text.lines().map(str::to_string).collect()),
        Err(e) if e.kind() == io::ErrorKind::NotFound => Ok(Vec::new()),
        Err(e) => Err(e),
    }
}

/// Writes next to options.txt and renames over it; every line ends with a newline, as Java's `Files.write` does.
pub(crate) fn write_lines(file: &Path, lines: &[String]) -> io::Result<()> {
    if let Some(parent) = file.parent() {
        std::fs::create_dir_all(parent)?;
    }
    let newline = if cfg!(windows) { "\r\n" } else { "\n" };
    let text: String = lines.iter().map(|l| format!("{l}{newline}")).collect();
    let temp = file.with_file_name("options.txt.velo-tmp");
    std::fs::write(&temp, text)?;
    std::fs::rename(temp, file)
}

/// Replaces every line starting with `key` by `line`, or appends it.
pub fn set_line(file: &Path, key: &str, line: &str) -> io::Result<()> {
    let mut all = lines(file)?;
    let mut replaced = false;
    for l in all.iter_mut().filter(|l| l.starts_with(key)) {
        *l = line.to_string();
        replaced = true;
    }
    if !replaced {
        all.push(line.to_string());
    }
    write_lines(file, &all)
}

/// A new profile starts with unlimited FPS and VSync off; on the old versions (their own mod, which doesn't touch
/// video settings) also with fast clouds and no entity shadows. Newer versions get that look from the mod.
pub fn first_run(env: &Env, id: &str, old_version: bool) {
    let marker = env.instance_dir(id).join("velo-first-run-options.done");
    if marker.exists() {
        return;
    }
    let run = || -> io::Result<()> {
        let file = env.instance_dir(id).join("options.txt");
        let mut all = lines(&file)?;
        if !all.iter().any(|l| l.starts_with("maxFps:")) {
            all.push("maxFps:260".into());
            if !all.iter().any(|l| l.starts_with("enableVsync:")) {
                all.push("enableVsync:false".into());
            }
            if old_version {
                for line in ["renderClouds:fast", "entityShadows:false"] {
                    let key = &line[..=line.find(':').unwrap_or(0)];
                    if !all.iter().any(|l| l.starts_with(key)) {
                        all.push(line.into());
                    }
                }
            }
            write_lines(&file, &all)?;
            log::info("New profile: unlimited FPS and VSync off as starting video settings");
        }
        std::fs::create_dir_all(env.instance_dir(id))?;
        std::fs::write(&marker, "1")
    };
    if let Err(e) = run() {
        log::warn(format!("Couldn't write the starting video settings: {e}"));
    }
}

/// 1.8.9 / 1.9.4 without Sarcio: Java's network transport instead of the native one.
pub fn legacy(env: &Env, id: &str, version: &GameVersion, mods_dir: &Path) {
    let has_sarcio = std::fs::read_dir(mods_dir).into_iter().flatten().flatten().any(|e| {
        let name = e.file_name().to_string_lossy().to_ascii_lowercase();
        name.starts_with("sarcio") && name.ends_with(".jar")
    });
    if !version.ornithe || has_sarcio {
        return;
    }
    let file = env.instance_dir(id).join("options.txt");
    let want = "useNativeTransport:false";
    let already = lines(&file).map(|all| all.iter().find(|l| l.starts_with("useNativeTransport:")).map(String::as_str) == Some(want));
    if matches!(already, Ok(true)) {
        return;
    }
    if let Err(e) = set_line(&file, "useNativeTransport:", want) {
        log::warn(format!("Couldn't switch Minecraft {} to Java's network transport: {e}", version.id));
    }
}

pub fn fix_immediately_fast(game_dir: &Path) {
    let file = game_dir.join("config").join("immediatelyfast.json");
    let run = || -> anyhow::Result<()> {
        let mut json: serde_json::Value = if file.is_file() {
            serde_json::from_str(&std::fs::read_to_string(&file)?)?
        } else {
            serde_json::json!({})
        };
        if json.get("fast_text_lookup").and_then(serde_json::Value::as_bool) == Some(false) {
            return Ok(());
        }
        let object = json.as_object_mut().ok_or_else(|| anyhow::anyhow!("not an object"))?;
        object.insert("fast_text_lookup".into(), false.into());
        std::fs::create_dir_all(file.parent().unwrap_or(game_dir))?;
        std::fs::write(&file, crate::gson::to_string(&json)?)?;
        Ok(())
    };
    if let Err(e) = run() {
        log::warn(format!("Couldn't set ImmediatelyFast's fast_text_lookup off: {e}"));
    }
}

const INTERNAL: [&str; 3] = ["net/digitalingot/", "com/moonsworth/", "gg/dawn/"];

/// `ForeignClientJars.isForeignClient`: whether `jar` is another client's internal mod.
pub fn is_foreign_client(jar: &Path) -> bool {
    std::fs::File::open(jar)
        .ok()
        .and_then(|f| zip::ZipArchive::new(io::BufReader::new(f)).ok())
        .is_some_and(|z| z.file_names().any(|n| INTERNAL.iter().any(|p| n.starts_with(p))))
}

/// Other clients' internal mods crash outside their own launcher: turn them off.
pub fn disable_foreign_clients(mods_dir: &Path) -> Vec<String> {
    let mut disabled = Vec::new();
    for entry in std::fs::read_dir(mods_dir).into_iter().flatten().flatten() {
        let jar = entry.path();
        let name = entry.file_name().to_string_lossy().into_owned();
        if !name.ends_with(".jar") {
            continue;
        }
        let foreign = is_foreign_client(&jar);
        if foreign && std::fs::rename(&jar, jar.with_file_name(format!("{name}.disabled"))).is_ok() {
            disabled.push(name);
        }
    }
    if !disabled.is_empty() {
        log::info(format!("Turned off other clients' internal mods (they crash outside their own launcher): {disabled:?}"));
    }
    disabled
}
