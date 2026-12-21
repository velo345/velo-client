//! `launch/JavaRuntimeProvider` and `CdsArchive`: the Java a version runs on.

use crate::download;
use crate::env::Env;
use crate::launch::Listener;
use crate::log;
use crate::os::{self, Os};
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

fn java_name(os: Os) -> &'static str {
    if os.is_windows() {
        "java.exe"
    } else {
        "java"
    }
}

/// Where Mojang's runtime keeps `java` (macOS wraps it in a bundle).
fn runtime_binary_for(os: Os, dir: &Path) -> PathBuf {
    if os.is_mac() {
        dir.join("jre.bundle/Contents/Home/bin/java")
    } else {
        dir.join("bin").join(java_name(os))
    }
}

fn runtime_binary(dir: &Path) -> PathBuf {
    runtime_binary_for(Os::current(), dir)
}

/// The launcher's own Java runs every version at least as new, unless a mod wants exactly the version's own.
/// False for the trimmed runtime of the first native installs (updates never replace the runtime).
fn complete(java_home: &Path) -> bool {
    let release = std::fs::read_to_string(java_home.join("release")).unwrap_or_default();
    release
        .lines()
        .find_map(|l| l.strip_prefix("MODULES="))
        .is_none_or(|m| ["java.compiler", "jdk.naming.dns"].iter().all(|need| m.trim_matches('"').split(' ').any(|have| have == *need)))
}

#[derive(Debug, PartialEq)]
enum Pick {
    Own,
    /// Mojang's runtime: a component of our choosing (None: the one the version names) and its Java.
    Mojang(Option<&'static str>, u32),
}

fn pick(has_own: bool, whole: bool, own: u32, required: u32, exact: bool) -> Pick {
    if !has_own || !(own == required || own > required && !exact) {
        return Pick::Mojang(None, required);
    }
    // A trimmed runtime is swapped for Mojang's of the SAME Java: the version's own may be too old to start it (1.8.9).
    if !whole && own == 25 {
        return Pick::Mojang(Some("java-runtime-epsilon"), 25);
    }
    Pick::Own
}

pub fn for_version(env: &Env, version: &Value, listener: &dyn Listener, exact: bool) -> Result<JavaRuntime> {
    let required = required_feature(version);
    let own = env.java_feature;
    let own_binary = env.java_home.join("bin").join(java_name(Os::current()));
    let ours = JavaRuntime { binary: own_binary.clone(), feature: own, bundled: true };
    match pick(own_binary.exists(), complete(&env.java_home), own, required, exact) {
        Pick::Own => Ok(ours),
        Pick::Mojang(None, feature) => {
            if exact && own > required {
                log::info(format!("A mod needs exactly Java {required} - using Mojang's runtime instead of the launcher's Java {own}"));
            }
            let component = version["javaVersion"]["component"].as_str().unwrap_or("java-runtime-delta");
            mojang(env, component, feature, listener)
        }
        Pick::Mojang(Some(component), feature) => {
            log::info("The launcher's Java is missing modules the game needs - using Mojang's runtime");
            // offline and not downloaded yet: the trimmed one still starts most games
            mojang(env, component, feature, listener).or_else(|e| {
                log::warn(format!("Couldn't get Mojang's runtime, using the launcher's Java: {e}"));
                Ok(ours)
            })
        }
    }
}

fn mojang(env: &Env, component: &str, feature: u32, listener: &dyn Listener) -> Result<JavaRuntime> {
    log::info(format!("Using Mojang's {component} (Java {feature}, the launcher has Java {})", env.java_feature));
    let dir = env.shared_root.join("runtimes").join(component);
    let binary = runtime_binary(&dir);
    if dir.join(COMPLETE).exists() && binary.exists() {
        return Ok(JavaRuntime { binary, feature, bundled: false });
    }
    listener.phase(&format!("Downloading Java {feature}..."));
    install(env, component, &dir, listener)?;
    if !binary.exists() {
        bail!("Downloaded Java {feature} but no java binary was found in {}", dir.display());
    }
    Ok(JavaRuntime { binary, feature, bundled: false })
}

fn platform_key() -> &'static str {
    platform_key_for(Os::current(), os::cpu_is_arm(), os::cpu_is_64_bit())
}

/// The name Mojang's runtime index files a platform under.
fn platform_key_for(os: Os, arm: bool, wide: bool) -> &'static str {
    match os {
        Os::Windows if arm => "windows-arm64",
        Os::Windows if wide => "windows-x64",
        Os::Windows => "windows-x86",
        Os::Mac { .. } if arm => "mac-os-arm64",
        Os::Mac { .. } => "mac-os",
        Os::Linux { .. } if wide => "linux",
        Os::Linux { .. } => "linux-i386",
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
        crate::launch::go_on(listener)?;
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
        crate::console::hide(&mut command);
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_trimmed_runtime_is_swapped_for_the_same_java() {
        let epsilon = Pick::Mojang(Some("java-runtime-epsilon"), 25);
        // 1.8.9 (asks for Java 8, runs on ours), 1.21.11 (21) and 26.x (25)
        for required in [8, 21, 25] {
            assert_eq!(pick(true, true, 25, required, false), Pick::Own);
            assert_eq!(pick(true, false, 25, required, false), epsilon);
        }
        assert_eq!(pick(true, false, 25, 21, true), Pick::Mojang(None, 21));
        assert_eq!(pick(false, true, 25, 25, false), Pick::Mojang(None, 25));
    }

    #[test]
    fn a_trimmed_runtime_is_not_used_for_the_game() {
        let dir = std::env::temp_dir().join(format!("velo-release-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        std::fs::write(dir.join("release"), "JAVA_VERSION=\"25\"\nMODULES=\"java.base java.xml jdk.unsupported\"\n").unwrap();
        assert!(!complete(&dir));
        std::fs::write(dir.join("release"), "MODULES=\"java.base java.compiler jdk.naming.dns\"\n").unwrap();
        assert!(complete(&dir));
        std::fs::remove_dir_all(&dir).unwrap();
        assert!(complete(&dir), "no release file: as before");
    }

    #[test]
    fn the_java_binary_per_system() {
        let dir = Path::new("/r/java-runtime-delta");
        assert_eq!(runtime_binary_for(Os::Windows, dir), dir.join("bin").join("java.exe"));
        assert_eq!(runtime_binary_for(Os::Linux { arm: false }, dir), dir.join("bin").join("java"));
        // Mojang's macOS runtime is a bundle
        assert_eq!(runtime_binary_for(Os::Mac { arm: true }, dir), dir.join("jre.bundle/Contents/Home/bin/java"));
    }

    #[test]
    fn mojangs_runtime_index_names() {
        let key = platform_key_for;
        assert_eq!(key(Os::Windows, false, true), "windows-x64");
        assert_eq!(key(Os::Windows, true, true), "windows-arm64");
        assert_eq!(key(Os::Windows, false, false), "windows-x86");
        assert_eq!(key(Os::Mac { arm: true }, true, true), "mac-os-arm64");
        assert_eq!(key(Os::Mac { arm: false }, false, true), "mac-os");
        assert_eq!(key(Os::Linux { arm: false }, false, true), "linux");
        assert_eq!(key(Os::Linux { arm: false }, false, false), "linux-i386");
    }
}
