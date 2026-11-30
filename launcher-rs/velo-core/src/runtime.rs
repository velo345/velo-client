//! `launch/JavaRuntimeProvider` and `CdsArchive`: the Java a version runs on.

use crate::download;
use crate::env::Env;
use crate::launch::Listener;
use crate::log;
use anyhow::{anyhow, bail, Result};
use serde_json::Value;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};

const RUNTIME_INDEX: &str = "https://launchermeta.mojang.com/v1/products/java-runtime/2ec0cc96c44e5a76b9c8b7c39df7210883d12871/all.json";
const COMPLETE: &str = ".velo-complete";

#[derive(Clone, Debug)]
pub struct JavaRuntime {
    pub binary: PathBuf,
    pub feature: u32,
    pub bundled: bool,
}

pub fn required_feature(version: &Value) -> u32 {
    version["javaVersion"]["majorVersion"].as_u64().map_or(17, |v| v as u32)
}

fn java_name() -> &'static str {
    if cfg!(windows) {
        "java.exe"
    } else {
        "java"
    }
}

fn runtime_binary(dir: &Path) -> PathBuf {
    if cfg!(target_os = "macos") {
        dir.join("jre.bundle/Contents/Home/bin/java")
    } else {
        dir.join("bin").join(java_name())
    }
}

/// The launcher's own Java runs every version at least as new, unless a mod wants exactly the version's own.
pub fn for_version(env: &Env, version: &Value, listener: &dyn Listener, exact: bool) -> Result<JavaRuntime> {
    let required = required_feature(version);
    let own = env.java_feature;
    let own_binary = env.java_home.join("bin").join(java_name());
    if own_binary.exists() && (own == required || own > required && !exact) {
        return Ok(JavaRuntime { binary: own_binary, feature: own, bundled: true });
    }
    if exact && own > required {
        log::info(format!("A mod needs exactly Java {required} - using Mojang's runtime instead of the launcher's Java {own}"));
    }
    let component = version["javaVersion"]["component"].as_str().unwrap_or("java-runtime-delta").to_string();
    log::info(format!("Launcher ships Java {own} but this version needs Java {required} - using Mojang's {component}"));
    let dir = env.shared_root.join("runtimes").join(&component);
    let binary = runtime_binary(&dir);
    if dir.join(COMPLETE).exists() && binary.exists() {
        return Ok(JavaRuntime { binary, feature: required, bundled: false });
    }
    listener.phase(&format!("Downloading Java {required}..."));
    install(env, &component, &dir, listener)?;
    if !binary.exists() {
        bail!("Downloaded Java {required} but no java binary was found in {}", dir.display());
    }
    Ok(JavaRuntime { binary, feature: required, bundled: false })
}

fn platform_key() -> &'static str {
    let arm = cfg!(any(target_arch = "aarch64", target_arch = "arm"));
    let wide = cfg!(target_pointer_width = "64");
    match crate::rules::os_name() {
        "windows" if arm => "windows-arm64",
        "windows" if wide => "windows-x64",
        "windows" => "windows-x86",
        "osx" if arm => "mac-os-arm64",
        "osx" => "mac-os",
        _ if wide => "linux",
        _ => "linux-i386",
    }
}

fn install(env: &Env, component: &str, dir: &Path, listener: &dyn Listener) -> Result<()> {
    let index = download::get_json(RUNTIME_INDEX)?;
    let platform = platform_key();
    let entry = index[platform][component]
        .get(0)
        .ok_or_else(|| anyhow!("Mojang has no {component} Java runtime for {platform}. Install Java {component} yourself and start the launcher with it."))?;
    let manifest = download::get_json(entry["manifest"]["url"].as_str().ok_or_else(|| anyhow!("no runtime manifest"))?)?;
    let _ = std::fs::remove_file(dir.join(COMPLETE));
    std::fs::create_dir_all(dir)?;
    struct Job {
        path: PathBuf,
        url: String,
        sha1: String,
        size: i64,
        executable: bool,
    }
    let mut jobs = Vec::new();
    let mut links = Vec::new();
    for (name, file) in manifest["files"].as_object().into_iter().flatten() {
        if Path::new(name).components().any(|c| !matches!(c, std::path::Component::Normal(_))) {
            continue;
        }
        let path = dir.join(name);
        match file["type"].as_str() {
            Some("directory") => std::fs::create_dir_all(&path)?,
            Some("link") => links.push((path, file["target"].as_str().unwrap_or("").to_string())),
            Some("file") => {
                let raw = &file["downloads"]["raw"];
                jobs.push(Job {
                    path,
                    url: raw["url"].as_str().unwrap_or("").to_string(),
                    sha1: raw["sha1"].as_str().unwrap_or("").to_string(),
                    size: raw["size"].as_i64().unwrap_or(-1),
                    executable: file["executable"].as_bool().unwrap_or(false),
                });
            }
            _ => {}
        }
    }
    let total: u64 = jobs.iter().map(|j| j.size.max(0) as u64).sum();
    let done = AtomicU64::new(0);
    download::parallel(&jobs, |job| {
        download::ensure(env, &job.url, &job.path, Some(&job.sha1), job.size, &|n| {
            let now = done.fetch_add(n, Ordering::Relaxed) + n;
            listener.progress((now as f64 / total.max(1) as f64).min(1.0));
            listener.bytes(now, total);
        })?;
        #[cfg(unix)]
        if job.executable {
            use std::os::unix::fs::PermissionsExt;
            std::fs::set_permissions(&job.path, std::fs::Permissions::from_mode(0o755))?;
        }
        #[cfg(not(unix))]
        let _ = job.executable;
        Ok(())
    })?;
    for (path, target) in links {
        #[cfg(unix)]
        {
            let _ = std::fs::remove_file(&path);
            if let Some(parent) = path.parent() {
                let _ = std::fs::create_dir_all(parent);
            }
            let _ = std::os::unix::fs::symlink(target, path);
        }
        #[cfg(not(unix))]
        let _ = (path, target);
    }
    std::fs::write(dir.join(COMPLETE), entry["version"]["name"].as_str().unwrap_or(""))?;
    Ok(())
}

/// Class data sharing: the classes of the last run come from a memory-mapped archive.
pub fn cds_args(env: &Env, runtime: &JavaRuntime, instance_id: &str, compact_headers: bool) -> Vec<String> {
    if runtime.feature < 19 {
        return Vec::new();
    }
    let Some(home) = runtime.binary.parent().and_then(Path::parent) else {
        return Vec::new();
    };
    let server = home.join("lib").join("server");
    let base = server.join(if compact_headers { "classes_coh.jsa" } else { "classes.jsa" });
    if !base.exists() {
        dump_base_in_background(&runtime.binary, &base, compact_headers);
        return Vec::new();
    }
    let suffix = if compact_headers { "-coh" } else { "" };
    let archive = env.instance_dir(instance_id).join(format!("velo-cds-{}{suffix}.jsa", runtime.feature));
    vec![
        format!("-XX:SharedArchiveFile={}", archive.display()),
        "-XX:+AutoCreateSharedArchive".into(),
        "-Xlog:cds=off".into(),
        "-Xlog:cds+dynamic=off".into(),
    ]
}

fn dump_base_in_background(java: &Path, base: &Path, compact_headers: bool) {
    static DUMPING: std::sync::Mutex<Vec<PathBuf>> = std::sync::Mutex::new(Vec::new());
    let writable = base.parent().is_some_and(|d| std::fs::metadata(d).is_ok_and(|m| m.is_dir() && !m.permissions().readonly()));
    let mut dumping = DUMPING.lock().unwrap_or_else(|e| e.into_inner());
    if !writable || dumping.iter().any(|p| p == base) {
        return;
    }
    dumping.push(base.to_path_buf());
    let (java, base) = (java.to_path_buf(), base.to_path_buf());
    std::thread::spawn(move || {
        let mut command = std::process::Command::new(java);
        if compact_headers {
            command.arg("-XX:+UseCompactObjectHeaders");
        }
        command.args(["--enable-native-access=ALL-UNNAMED", "-Xshare:dump"]);
        command.stdout(std::process::Stdio::null()).stderr(std::process::Stdio::null());
        match command.status() {
            Ok(_) if base.exists() => log::info("Created the Java class-sharing archive (faster game starts from the next launch)"),
            _ => log::info("Couldn't create the Java class-sharing archive - starting without it"),
        }
        DUMPING.lock().unwrap_or_else(|e| e.into_inner()).retain(|p| p != &base);
    });
}
