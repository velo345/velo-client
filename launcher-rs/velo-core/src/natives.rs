//! `launch/NativesExtractor`: LWJGL 2 style natives, unpacked per profile.

use crate::download;
use crate::env::Env;
use crate::rules;
use anyhow::{anyhow, Result};
use serde_json::Value;
use std::collections::HashSet;
use std::path::{Path, PathBuf};

pub fn prepare(env: &Env, natives_dir: &Path, vanilla: &[Value], loader: &[Value]) -> Result<PathBuf> {
    let dir = cleared(natives_dir);
    std::fs::create_dir_all(&dir)?;
    let none = HashSet::new();
    let os = rules::os_name();
    for library in vanilla {
        if !rules::is_allowed(library.get("rules"), &none) {
            continue;
        }
        let Some(classifier) = classifier_for(library, os) else {
            continue;
        };
        let artifact = &library["downloads"]["classifiers"][&classifier];
        let (Some(path), Some(url)) = (artifact["path"].as_str(), artifact["url"].as_str()) else {
            continue;
        };
        let jar = env.libraries().join(path);
        download::ensure(env, url, &jar, artifact["sha1"].as_str(), artifact["size"].as_i64().unwrap_or(-1), &|_| {})?;
        extract(&jar, &dir)?;
    }
    for library in loader {
        if library.get("downloads").is_some() {
            continue;
        }
        let Some(classifier) = classifier_for(library, os) else {
            continue;
        };
        let Some(name) = library["name"].as_str() else {
            continue;
        };
        let parts: Vec<&str> = name.split(':').collect();
        let [group, artifact, version, ..] = parts[..] else {
            return Err(anyhow!("bad library name {name}"));
        };
        let mut base = library["url"].as_str().unwrap_or("https://maven.fabricmc.net/").to_string();
        if !base.ends_with('/') {
            base.push('/');
        }
        let path = format!("{}/{artifact}/{version}/{artifact}-{version}-{classifier}.jar", group.replace('.', "/"));
        let jar = env.libraries().join(&path);
        download::ensure(env, &format!("{base}{path}"), &jar, None, -1, &|_| {})?;
        extract(&jar, &dir)?;
    }
    Ok(dir)
}

/// The `natives` entry for a system ("natives-windows", "natives-osx", ...); `${arch}` is 64 as in Java.
fn classifier_for(library: &Value, os: &str) -> Option<String> {
    library["natives"][os].as_str().map(|c| c.replace("${arch}", "64"))
}

/// Empties the folder; if something in it is still locked (game closing, antivirus), uses a fresh one next to it.
fn cleared(dir: &Path) -> PathBuf {
    let emptied = !dir.exists() || emptied(dir);
    let name = dir.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    if emptied {
        let prefix = format!("{name}-");
        for old in dir.parent().and_then(|p| std::fs::read_dir(p).ok()).into_iter().flatten().flatten() {
            if old.file_name().to_string_lossy().starts_with(&prefix) {
                let _ = std::fs::remove_dir_all(old.path());
            }
        }
        return dir.to_path_buf();
    }
    let millis = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis());
    let fresh = dir.with_file_name(format!("{name}-{millis}"));
    crate::log::info(format!("A file in {} is still in use - using {}", dir.display(), fresh.display()));
    fresh
}

/// `emptied`: everything below `dir` and `dir` itself deleted, deepest first, each with retries.
fn emptied(dir: &Path) -> bool {
    let mut paths = match crate::files::walk(dir, usize::MAX) {
        Ok(paths) => paths,
        Err(_) => return false,
    };
    paths.sort_by(|a, b| crate::files::path_cmp(b, a));
    let mut all = true;
    for path in paths {
        if !delete_retrying(&path) {
            all = false;
        }
    }
    all
}

/// `deleteRetrying`: five tries with growing pauses (an antivirus scan or a closing game holds a file for a moment on
/// Windows); a folder that still has something in it is not retried.
fn delete_retrying(path: &Path) -> bool {
    let mut pause = std::time::Duration::from_millis(100);
    for _ in 0..5 {
        let is_dir = std::fs::symlink_metadata(path).is_ok_and(|m| m.is_dir());
        match if is_dir { std::fs::remove_dir(path) } else { std::fs::remove_file(path) } {
            Ok(()) => return true,
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => return true,
            Err(e) if e.kind() == std::io::ErrorKind::DirectoryNotEmpty => return false,
            Err(_) => {
                std::thread::sleep(pause);
                pause *= 2;
            }
        }
    }
    false
}

fn extract(jar: &Path, dest: &Path) -> Result<()> {
    let mut zip = zip::ZipArchive::new(std::io::BufReader::new(std::fs::File::open(jar)?))?;
    for i in 0..zip.len() {
        let mut entry = zip.by_index(i)?;
        if entry.is_dir() || entry.name().starts_with("META-INF/") {
            continue;
        }
        let Some(name) = entry.enclosed_name() else {
            continue;
        };
        let target = dest.join(name);
        if let Some(parent) = target.parent() {
            std::fs::create_dir_all(parent)?;
        }
        std::io::copy(&mut entry, &mut std::fs::File::create(target)?)?;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn natives_are_picked_per_system() {
        let lwjgl = json!({"natives": {"linux": "natives-linux", "osx": "natives-osx", "windows": "natives-windows"}});
        assert_eq!(classifier_for(&lwjgl, "windows").as_deref(), Some("natives-windows"));
        assert_eq!(classifier_for(&lwjgl, "osx").as_deref(), Some("natives-osx"));
        assert_eq!(classifier_for(&lwjgl, "linux").as_deref(), Some("natives-linux"));
        // 32 / 64 bit placeholder of old libraries
        let old = json!({"natives": {"windows": "natives-windows-${arch}"}});
        assert_eq!(classifier_for(&old, "windows").as_deref(), Some("natives-windows-64"));
        assert_eq!(classifier_for(&old, "osx"), None);
    }

    #[test]
    fn a_natives_folder_is_emptied_and_old_fresh_ones_go() {
        let base = std::env::temp_dir().join(format!("velo-natives-{}", std::process::id()));
        let dir = base.join("natives");
        std::fs::create_dir_all(dir.join("sub")).unwrap();
        std::fs::write(dir.join("sub/lwjgl.dll"), b"x").unwrap();
        std::fs::create_dir_all(base.join("natives-123")).unwrap();
        assert_eq!(cleared(&dir), dir);
        assert!(!dir.exists() && !base.join("natives-123").exists());
        std::fs::remove_dir_all(&base).unwrap();
    }
}
