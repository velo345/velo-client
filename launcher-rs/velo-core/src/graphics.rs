//! `launch/GraphicsApi`: Vulkan or OpenGL per profile.

use crate::env::Env;
use crate::modinfo;
use std::io;
use std::path::PathBuf;

pub const VULKAN: &str = "vulkan";
pub const OPENGL: &str = "opengl";
pub const DEFAULT: &str = "default";
const KEY: &str = "preferredGraphicsBackend:";

/// Mods that draw with OpenGL themselves: a profile that has one doesn't get Velo's Vulkan by default. The game has the
/// same list and also searches every other mod for OpenGL calls (vulkan/java VkModScan).
const OPENGL_ONLY_MODS: [&str; 15] = [
    "iris", "oculus", "canvas", "vulkanmod", "distanthorizons", "voxy", "nvidium", "flashback", "replaymod", "rrls", "exordium",
    "essential", "essential-container", "essential-loader", "oneconfig",
];
/// 26.2+: the mods that keep the game's "default" on OpenGL (mod: modules/performance/AutoVulkan).
const NATIVE_OPENGL_ONLY_MODS: [&str; 12] = [
    "iris", "oculus", "optifabric", "canvas", "immersive_portals", "vulkanmod", "nvidium", "voxy", "distanthorizons", "flashback",
    "replaymod", "rrls",
];
/// The player's choice on 1.21.11, shared with the game (client/util/RendererChoice). Not `graphics-api.txt`: an "opengl"
/// in there is from the VulkanMod days and never meant "not Velo's renderer".
const RENDERER_FILE: &str = "velo-renderer.txt";
/// What the last start used, written by the game.
const STATUS_FILE: &str = "velo-renderer-status.txt";
/// The game's memory of failed starts (vulkan/java VkState).
const STATE_FILE: &str = "config/velo-vulkan-state.properties";

/// The versions Velo's own Vulkan renderer exists for (1.21.11, and 26.1 through its GpuBackend list).
pub fn own_renderer_version(mc: &str) -> bool {
    mc == "1.21.11" || mc == "26.1"
}

/// Velo's own Vulkan renderer (1.21.11 / 26.1, in builds whose bundled jar carries it). Besides Java's marker file, the Velo
/// jar this launcher installs is asked itself (`velo-vulkan.mixins.json`, what the build's marker stands for): resources
/// copied without the marker must not lose the renderer. On 26.1 the game itself only takes it on a dedicated GPU and falls
/// back to OpenGL in the same launch when it can't start.
pub fn own_renderer(env: &Env, mc: &str) -> bool {
    own_renderer_version(mc) && (env.resources.join("gamejars").join(format!("{mc}.vulkan")).exists() || jar_has_own_vulkan(env, mc))
}

fn jar_has_own_vulkan(env: &Env, mc: &str) -> bool {
    use std::collections::HashMap;
    use std::sync::Mutex;
    static SEEN: Mutex<Option<HashMap<PathBuf, (std::time::SystemTime, u64, bool)>>> = Mutex::new(None);
    let Some(jar) = crate::mods::current_jar_path(env, mc) else {
        return false;
    };
    let Ok(meta) = std::fs::metadata(&jar) else {
        return false;
    };
    let stamp = (meta.modified().unwrap_or(std::time::UNIX_EPOCH), meta.len());
    let mut seen = SEEN.lock().unwrap_or_else(|e| e.into_inner());
    let seen = seen.get_or_insert_with(HashMap::new);
    if let Some(&(m, l, has)) = seen.get(&jar) {
        if (m, l) == stamp {
            return has;
        }
    }
    let has = std::fs::File::open(&jar)
        .ok()
        .and_then(|f| zip::ZipArchive::new(std::io::BufReader::new(f)).ok())
        .is_some_and(|z| z.index_for_name("velo-vulkan.mixins.json").is_some());
    seen.insert(jar, (stamp.0, stamp.1, has));
    has
}

/// Velo's Vulkan choice on this version can really run: the game's own (26.2+) or Velo's renderer in the installed jar.
/// (No version gets Vulkan through VulkanMod any more - 1.21.11 without the renderer runs OpenGL.)
pub fn available(env: &Env, mc: &str) -> bool {
    native_vulkan(mc) || own_renderer(env, mc)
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
    native_vulkan(mc) || own_renderer_version(mc)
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

fn launcher_choice(env: &Env, id: &str, mc: &str) -> String {
    let file = if mc == "1.21.11" { env.instance_dir(id).join(RENDERER_FILE) } else { choice_file(env, id) };
    std::fs::read_to_string(file).map(|s| s.trim().to_string()).unwrap_or_else(|_| DEFAULT.into())
}

/// Velo's own renderer (1.21.11 / 26.1) is there and the player hasn't picked OpenGL for this profile.
pub fn own_vulkan_wanted(env: &Env, id: &str, mc: &str) -> bool {
    !cfg!(target_os = "macos") && own_renderer(env, mc) && launcher_choice(env, id, mc) != OPENGL
}

/// The mods (besides `except`) that keep Velo's own renderer on OpenGL.
pub fn other_opengl_mod(env: &Env, id: &str, except: &str) -> Option<String> {
    modinfo::scan(&env.mods_dir(id))
        .iter()
        .filter(|m| m.enabled)
        .filter_map(|m| m.id.clone())
        .find(|i| i != except && OPENGL_ONLY_MODS.contains(&i.as_str()) && !i.starts_with("essential") && i != "oneconfig")
}

/// The last start ran OpenGL by itself (graphics card, a mod, a crash).
fn fell_back(env: &Env, id: &str) -> bool {
    // a mod that needed OpenGL last time is checked again on every start (it may be gone or set aside now): not a fallback
    std::fs::read_to_string(env.instance_dir(id).join(STATUS_FILE))
        .is_ok_and(|s| s.starts_with(OPENGL) && !s.contains("(needs OpenGL)") && !s.contains("calls OpenGL directly"))
}

fn has_mod(env: &Env, id: &str, ids: &[&str]) -> bool {
    modinfo::scan(&env.mods_dir(id)).iter().any(|m| m.enabled && m.id.as_deref().is_some_and(|i| ids.contains(&i)))
}

/// A game the player ended from the launcher by force is not a crash of the renderer.
pub fn forget_session(game_dir: &std::path::Path) {
    let file = game_dir.join(STATE_FILE);
    if let Ok(text) = std::fs::read_to_string(&file) {
        let text: String = text.lines().map(|l| if l.starts_with("phase=") { "phase=idle\n".to_string() } else { format!("{l}\n") }).collect();
        let _ = std::fs::write(file, text);
    }
}

/// The value in options.txt.
pub fn read(env: &Env, id: &str) -> String {
    std::fs::read_to_string(options_file(env, id))
        .ok()
        .and_then(|text| text.lines().find_map(|l| l.strip_prefix(KEY).map(|v| v.replace('"', "").trim().to_ascii_lowercase())))
        .unwrap_or_else(|| DEFAULT.into())
}

/// What the profile really runs.
pub fn effective(env: &Env, id: &str, mc: &str) -> &'static str {
    let is_vulkan = |v: String| if v == VULKAN { VULKAN } else { OPENGL };
    if own_renderer_version(mc) && !own_renderer(env, mc) {
        return OPENGL; // a jar without Velo's renderer: Vulkan isn't there (VulkanMod isn't installed for it any more)
    }
    if mc == "1.21.11" && own_renderer(env, mc) && fell_back(env, id) {
        return OPENGL;
    }
    if own_renderer(env, mc) && launcher_choice(env, id, mc) == DEFAULT {
        return if cfg!(target_os = "macos") || has_mod(env, id, &OPENGL_ONLY_MODS) { OPENGL } else { VULKAN };
    }
    if own_renderer_version(mc) {
        return is_vulkan(launcher_choice(env, id, mc));
    }
    // 26.2+: the game's own option. "default" is Vulkan wherever the game side finds it safe.
    let option = read(env, id);
    if native_vulkan(mc) && option == DEFAULT {
        let opengl = cfg!(target_os = "macos") || fell_back(env, id) || has_mod(env, id, &NATIVE_OPENGL_ONLY_MODS);
        return if opengl { OPENGL } else { VULKAN };
    }
    is_vulkan(option)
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
    std::fs::write(choice_file(env, id), value)?;
    std::fs::write(env.instance_dir(id).join(RENDERER_FILE), value)?;
    // a choice made now outranks what the game fell back to before; picking Vulkan also forgets earlier failures
    let _ = std::fs::remove_file(env.instance_dir(id).join(STATUS_FILE));
    if value == VULKAN {
        let _ = std::fs::remove_file(env.instance_dir(id).join(STATE_FILE));
    }
    Ok(())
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

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    fn jar(path: &std::path::Path, entries: &[&str]) {
        let mut zip = zip::ZipWriter::new(std::fs::File::create(path).unwrap());
        for e in entries {
            zip.start_file(*e, zip::write::SimpleFileOptions::default()).unwrap();
            zip.write_all(b"{}").unwrap();
        }
        zip.finish().unwrap();
    }

    /// 1.21.11: Vulkan only with Velo's renderer in the jar (marker or jar content), never through VulkanMod.
    #[test]
    fn vulkan_on_1_21_11_is_velos_own_or_none() {
        let home = std::env::var_os("HOME").map(PathBuf::from).unwrap_or_else(std::env::temp_dir);
        let dir = home.join(".cache/velo-rs-gate/vulkan-fix").join(format!("graphics-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(dir.join("res/gamejars")).unwrap();
        let mut env = Env::new("1.6.2".into(), true, dir.join("res"), dir.join("nojava"));
        env.root = dir.join("root");
        let id = "p";
        std::fs::create_dir_all(env.instance_dir(id)).unwrap();
        // "opengl" left from the VulkanMod days must not keep anyone off Velo's renderer
        std::fs::write(env.instance_dir(id).join("graphics-api.txt"), "opengl").unwrap();
        let bundled = dir.join("res/gamejars/1.21.11.jar");
        jar(&bundled, &["fabric.mod.json"]);
        assert!(!own_renderer(&env, "1.21.11") && !available(&env, "1.21.11"));
        assert_eq!(effective(&env, id, "1.21.11"), OPENGL);
        assert!(available(&env, "26.2") && !available(&env, "1.21.10"));
        assert!(supported("26.1") && !own_renderer(&env, "26.1"));
        std::thread::sleep(std::time::Duration::from_millis(20)); // a new mtime for the cache
        jar(&bundled, &["fabric.mod.json", "velo-vulkan.mixins.json", "x/y.class"]);
        assert!(own_renderer(&env, "1.21.11") && available(&env, "1.21.11"));
        assert_eq!(effective(&env, id, "1.21.11"), VULKAN);
        std::fs::create_dir_all(env.instance_dir(id).join("config")).unwrap();
        std::fs::write(env.instance_dir(id).join(STATUS_FILE), "opengl: integrated graphics").unwrap();
        assert_eq!(effective(&env, id, "1.21.11"), OPENGL);
        std::fs::write(env.instance_dir(id).join(STATE_FILE), "off=x\nphase=running\npid=1\n").unwrap();
        forget_session(&env.instance_dir(id));
        assert_eq!(std::fs::read_to_string(env.instance_dir(id).join(STATE_FILE)).unwrap(), "off=x\nphase=idle\npid=1\n");
        write(&env, id, VULKAN).unwrap();
        assert_eq!(effective(&env, id, "1.21.11"), VULKAN);
        assert!(!env.instance_dir(id).join(STATE_FILE).exists());
        write(&env, id, OPENGL).unwrap();
        assert_eq!(effective(&env, id, "1.21.11"), OPENGL);
        // 26.2: "default" is Vulkan unless the game fell back; the player's own pick wins
        std::fs::remove_file(env.instance_dir(id).join("options.txt")).unwrap();
        let expected = if cfg!(target_os = "macos") { OPENGL } else { VULKAN };
        assert_eq!(effective(&env, id, "26.2"), expected);
        std::fs::write(env.instance_dir(id).join(STATUS_FILE), "opengl: no dedicated card").unwrap();
        assert_eq!(effective(&env, id, "26.2"), OPENGL);
        write(&env, id, VULKAN).unwrap();
        assert_eq!(effective(&env, id, "26.2"), VULKAN);
        let _ = std::fs::remove_dir_all(dir);
    }
}
