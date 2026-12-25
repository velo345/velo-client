//! Vulkan on 1.8.9: the game draws with OpenGL (fixed function all over), so it runs on Zink, Mesa's OpenGL on top of
//! Vulkan. Linux has Zink in the system's Mesa; Windows gets Mesa's two DLLs on first use (experimental); macOS has none.

use crate::env::Env;
use std::collections::BTreeMap;
use std::path::PathBuf;

/// The one version that runs on Zink (its Velo mod reports whether the start really drew through it).
pub const VERSION: &str = "1.8.9";

/// The status file line the launcher leaves before a start; the game overwrites it once it has drawn for a while.
pub const STARTING: &str = "vulkan-starting";

/// Whether this computer can run Zink at all.
pub fn available() -> bool {
    if cfg!(windows) {
        return true;
    }
    if !cfg!(target_os = "linux") {
        return false;
    }
    linux_has_zink(&["/usr/lib/x86_64-linux-gnu", "/usr/lib64", "/usr/lib"])
        && ["/usr/share/vulkan/icd.d", "/etc/vulkan/icd.d"]
            .iter()
            .any(|d| std::fs::read_dir(d).is_ok_and(|mut e| e.next().is_some()))
}

/// Zink is a `dri/zink_dri.so` next to the Mesa libraries (Debian, Ubuntu, Fedora, Arch all ship it that way).
fn linux_has_zink(lib_dirs: &[&str]) -> bool {
    lib_dirs.iter().any(|d| PathBuf::from(d).join("dri/zink_dri.so").exists())
}

/// What a Zink start adds to the game's environment and Java options.
pub struct Setup {
    pub env: BTreeMap<String, String>,
    pub jvm: Vec<String>,
}

pub fn setup(env: &Env) -> anyhow::Result<Setup> {
    let mut vars = BTreeMap::new();
    let mut jvm = Vec::new();
    let mut set = |k: &str, v: String| {
        vars.insert(k.to_string(), v);
    };
    set("GALLIUM_DRIVER", "zink".into());
    if cfg!(windows) {
        let dir = windows_mesa(env)?;
        let gl = dir.join("opengl32.dll").display().to_string();
        set("SDL_OPENGL_LIBRARY", gl.clone());
        // Mesa's opengl32.dll pulls in its second DLL from the search path
        let path = std::env::var_os("PATH").unwrap_or_default();
        let joined = std::env::join_paths(std::iter::once(dir.clone()).chain(std::env::split_paths(&path)))?;
        set("PATH", joined.to_string_lossy().into_owned());
        jvm.push(format!("-Dorg.lwjgl.opengl.libname={gl}"));
    } else {
        set("MESA_LOADER_DRIVER_OVERRIDE", "zink".into());
        // with a proprietary driver installed, GL is handed to Mesa first (GLX and EGL each have their own switch)
        set("__GLX_VENDOR_LIBRARY_NAME", "mesa".into());
        let egl = "/usr/share/glvnd/egl_vendor.d/50_mesa.json";
        if std::path::Path::new(egl).exists() {
            set("__EGL_VENDOR_LIBRARY_FILENAMES", egl.into());
        }
        // Mesa's own GL thread halves Zink's frame rate here (RTX 3060, 1.8.9 with Argentum)
        set("mesa_glthread", "false".into());
    }
    Ok(Setup { env: vars, jvm })
}

const MESA_VERSION: &str = "26.3.2";
const MESA_URL: &str = "https://github.com/pal1000/mesa-dist-win/releases/download/26.3.2/mesa3d-26.3.2-release-msvc.7z";
const MESA_SHA256: &str = "c84f03ab5732298821e9d72c9d459f5301a1f1a98ce9a195f0e5fabfc8056d08";
const MESA_FILES: [&str; 2] = ["x64/opengl32.dll", "x64/libgallium_wgl.dll"];

/// Mesa for Windows (MIT), downloaded once into the shared runtimes folder, checked against a pinned hash.
#[cfg(any(windows, test))]
fn windows_mesa(env: &Env) -> anyhow::Result<PathBuf> {
    let dir = env.shared_root.join("runtimes").join(format!("mesa-{MESA_VERSION}"));
    // written last: a folder without it is a half-done download
    let done = dir.join("ok");
    if done.exists() {
        return Ok(dir);
    }
    std::fs::create_dir_all(&dir)?;
    let archive = dir.join("mesa.7z");
    crate::download::ensure(env, MESA_URL, &archive, None, -1, &|_| {})?;
    extract(&archive, MESA_SHA256, &dir)?;
    std::fs::remove_file(&archive)?;
    std::fs::write(done, MESA_VERSION)?;
    Ok(dir)
}

#[cfg(not(any(windows, test)))]
fn windows_mesa(_: &Env) -> anyhow::Result<PathBuf> {
    anyhow::bail!("Mesa for Windows is only fetched on Windows")
}

/// The two DLLs out of the archive, after its hash is checked; a wrong archive is deleted.
#[cfg(any(windows, test))]
fn extract(archive: &std::path::Path, sha256: &str, dir: &std::path::Path) -> anyhow::Result<()> {
    use sha2::{Digest, Sha256};
    let mut hash = Sha256::new();
    std::io::copy(&mut std::fs::File::open(archive)?, &mut hash)?;
    if format!("{:x}", hash.finalize()) != sha256 {
        std::fs::remove_file(archive)?;
        anyhow::bail!("the Mesa download is damaged");
    }
    let mut found = 0;
    let mut reader = sevenz_rust2::ArchiveReader::open(archive, sevenz_rust2::Password::empty())?;
    reader.for_each_entries(|entry, data| {
        if let Some(name) = MESA_FILES.iter().find(|f| entry.name() == **f) {
            let mut file = std::fs::File::create(dir.join(name.rsplit('/').next().unwrap_or(name)))?;
            std::io::copy(data, &mut file)?;
            found += 1;
        } else {
            // a solid archive: skipped entries still have to be read past
            std::io::copy(data, &mut std::io::sink())?;
        }
        Ok(found < MESA_FILES.len())
    })?;
    anyhow::ensure!(found == MESA_FILES.len(), "the Mesa archive misses its OpenGL files");
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn zink_is_found_next_to_mesa() {
        let dir = std::env::temp_dir().join(format!("velo-zink-{}", std::process::id()));
        std::fs::create_dir_all(dir.join("dri")).unwrap();
        let path = dir.to_str().unwrap().to_string();
        assert!(!linux_has_zink(&[&path]));
        std::fs::write(dir.join("dri/zink_dri.so"), "").unwrap();
        assert!(linux_has_zink(&[&path]));
        std::fs::remove_dir_all(dir).unwrap();
    }

    /// `VELO_MESA_7Z=<downloaded release> cargo test -p velo-core mesa_archive -- --ignored`
    #[test]
    #[ignore]
    fn mesa_archive_gives_both_dlls() {
        let archive = PathBuf::from(std::env::var("VELO_MESA_7Z").unwrap());
        let dir = archive.with_file_name("extracted");
        std::fs::create_dir_all(&dir).unwrap();
        extract(&archive, MESA_SHA256, &dir).unwrap();
        for f in MESA_FILES {
            assert!(dir.join(f.trim_start_matches("x64/")).metadata().unwrap().len() > 100_000);
        }
    }
}
