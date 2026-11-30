//! `launch/GraphicsApi`: Vulkan or OpenGL per profile.

use crate::env::Env;
use crate::modinfo;
use std::io;
use std::path::PathBuf;

pub const VULKAN: &str = "vulkan";
pub const OPENGL: &str = "opengl";
pub const DEFAULT: &str = "default";
const KEY: &str = "preferredGraphicsBackend:";

/// Mods that draw with OpenGL themselves: a profile that has one doesn't get Velo's Vulkan by default.
const OPENGL_ONLY_MODS: [&str; 9] = ["iris", "canvas", "vulkanmod", "distanthorizons", "voxy", "nvidium", "flashback", "replaymod", "rrls"];

/// Velo's own Vulkan renderer (1.21.11, in builds whose bundled jar carries it).
pub fn own_renderer(env: &Env, mc: &str) -> bool {
    mc == "1.21.11" && env.resources.join("gamejars").join(format!("{mc}.vulkan")).exists()
}

pub fn via_vulkan_mod(env: &Env, mc: &str) -> bool {
    mc == "1.21.11" && !own_renderer(env, mc)
}

/// The game's own Vulkan (26.2+).
pub fn native_vulkan(mc: &str) -> bool {
    let mut parts = mc.split(['.', '-']);
    let Some(major) = parts.next().and_then(|p| p.parse::<u32>().ok()) else {
        return false;
    };
    let minor = match parts.next() {
        Some(p) => match p.parse::<u32>() {
            Ok(m) => m,
            Err(_) => return false,
        },
        None => 0,
    };
    major > 26 || major == 26 && minor >= 2
}

pub fn supported(mc: &str) -> bool {
    native_vulkan(mc) || mc == "1.21.11"
}

fn options_file(env: &Env, id: &str) -> PathBuf {
    env.instance_dir(id).join("options.txt")
}

fn choice_file(env: &Env, id: &str) -> PathBuf {
    env.instance_dir(id).join("graphics-api.txt")
}

fn pending_file(env: &Env, id: &str) -> PathBuf {
    env.instance_dir(id).join("graphics-api-pending.txt")
}

fn launcher_choice(env: &Env, id: &str) -> String {
    std::fs::read_to_string(choice_file(env, id)).map(|s| s.trim().to_string()).unwrap_or_else(|_| DEFAULT.into())
}

/// The value in options.txt (default runs OpenGL).
pub fn read(env: &Env, id: &str) -> String {
    std::fs::read_to_string(options_file(env, id))
        .ok()
        .and_then(|text| text.lines().find_map(|l| l.strip_prefix(KEY).map(|v| v.replace('"', "").trim().to_ascii_lowercase())))
        .unwrap_or_else(|| DEFAULT.into())
}

/// What the profile really runs.
pub fn effective(env: &Env, id: &str, mc: &str) -> &'static str {
    let is_vulkan = |v: String| if v == VULKAN { VULKAN } else { OPENGL };
    if own_renderer(env, mc) && launcher_choice(env, id) == DEFAULT {
        let needs_opengl = modinfo::scan(&env.mods_dir(id))
            .iter()
            .any(|m| m.enabled && m.id.as_deref().is_some_and(|i| OPENGL_ONLY_MODS.contains(&i)));
        return if cfg!(target_os = "macos") || needs_opengl { OPENGL } else { VULKAN };
    }
    if mc == "1.21.11" {
        return is_vulkan(launcher_choice(env, id));
    }
    is_vulkan(read(env, id))
}

pub fn is_opengl(env: &Env, id: &str, mc: &str) -> bool {
    !supported(mc) || effective(env, id, mc) == OPENGL
}

fn write_options(env: &Env, id: &str, value: &str) -> io::Result<()> {
    let file = options_file(env, id);
    let line = format!("{KEY}\"{value}\"");
    crate::options::set_line(&file, KEY, &line)
}

pub fn write(env: &Env, id: &str, value: &str) -> io::Result<()> {
    write_options(env, id, value)?;
    std::fs::write(pending_file(env, id), value)?;
    // kept for good: versions without the option drop it from options.txt when the game saves
    std::fs::create_dir_all(env.instance_dir(id))?;
    std::fs::write(choice_file(env, id), value)
}

/// Right before a launch: a choice made while the game was open goes in now (once).
pub fn apply_pending(env: &Env, id: &str) {
    let file = pending_file(env, id);
    if let Ok(value) = std::fs::read_to_string(&file) {
        if write_options(env, id, value.trim()).is_ok() {
            let _ = std::fs::remove_file(file);
        }
    }
}
