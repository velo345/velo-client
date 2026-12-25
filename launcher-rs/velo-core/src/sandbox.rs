//! The opt-in game sandbox (off by default, per profile), for trying mods you don't know: the game can write only inside
//! its own profile folder and cannot see the rest of your files. Built on Modrinth's `modrinth-sandbox` (vendored, MIT or
//! Apache-2.0): Bubblewrap on Linux, AppContainer on Windows, Seatbelt on macOS. The network stays on, and a mod can
//! still do what any mod can with the game session itself.
//!
//! The launcher starts a second copy of itself as the "runner": it sets the sandbox up, runs the game in it and exits with
//! the game's code. To the rest of the launcher that is the game process, so watching, logging and stopping it stay as
//! they are. If the sandbox cannot be set up the start fails - it never falls back to running without it.

use crate::launch::Command;
use anyhow::{anyhow, Context, Result};
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;
use std::ffi::OsString;
use std::path::{Path, PathBuf};

/// First argument of the runner.
const FLAG: &str = "--velo-sandbox";

#[derive(Serialize, Deserialize)]
struct Start {
    java: PathBuf,
    args: Vec<String>,
    game_dir: PathBuf,
    env: BTreeMap<String, String>,
}

/// Call first in `main`: handles the runner and the library's own helper starts, and does not return from them.
pub fn run_if_asked() {
    match modrinth_sandbox::helper::run_default() {
        Ok(true) => std::process::exit(0),
        Ok(false) => {}
        Err(e) => {
            eprintln!("[Velo sandbox] {e:#}");
            std::process::exit(1);
        }
    }
    let mut args = std::env::args_os().skip(1);
    if args.next().is_some_and(|a| a == FLAG) {
        let code = args
            .next()
            .ok_or_else(|| anyhow!("no start file"))
            .and_then(|file| run(Path::new(&file)))
            .unwrap_or_else(|e| {
                eprintln!("[Velo sandbox] The sandbox could not start the game: {e:#}");
                eprintln!("[Velo sandbox] Turn Sandbox off in this profile's settings to play without it.");
                1
            });
        std::process::exit(code);
    }
}

/// The runner's command line for this game command; writes the start file next to the log.
pub(crate) fn runner(command: &Command) -> Result<(PathBuf, Vec<OsString>)> {
    let start = Start {
        java: command.program.clone(),
        args: command.args.clone(),
        game_dir: command.cwd.clone(),
        env: command.env_defaults.iter().filter(|(k, _)| std::env::var_os(k).is_none()).map(|(k, v)| (k.clone(), v.clone())).collect(),
    };
    let file = command.log_file.with_extension("sandbox.json");
    std::fs::write(&file, serde_json::to_vec(&start)?).with_context(|| format!("writing {}", file.display()))?;
    let launcher = std::env::current_exe().context("finding the launcher program")?;
    Ok((launcher, vec![FLAG.into(), file.into_os_string()]))
}

/// The pieces of a Java command line the sandbox wants one by one.
struct Parts {
    jvm: Vec<String>,
    classpath: Vec<PathBuf>,
    natives: PathBuf,
    assets: PathBuf,
    main_class: String,
    game: Vec<String>,
    /// Files and folders JVM options point at (shared class archive, logging setup): readable inside.
    named: Vec<PathBuf>,
}

fn parts(args: &[String], game_dir: &Path, private: &Path) -> Result<Parts> {
    let at = args.iter().position(|a| a == "-cp" || a == "-classpath").ok_or_else(|| anyhow!("no classpath"))?;
    let (Some(classpath), Some(main_class)) = (args.get(at + 1), args.get(at + 2)) else { return Err(anyhow!("no main class")) };
    let mut jvm = Vec::new();
    let mut named = Vec::new();
    let mut natives = None;
    for arg in &args[..at] {
        if let Some(path) = arg.strip_prefix("-Djava.library.path=") {
            natives = Some(PathBuf::from(path));
            continue;
        }
        // Velo's own shared folder (accounts, saved profiles) stays outside: the sandboxed game gets an empty one
        if arg.starts_with("-Dvelo.home=") {
            jvm.push(format!("-Dvelo.home={}", private.join("velo").display()));
            continue;
        }
        if cfg!(target_os = "linux")
            && ["-Djna.tmpdir=", "-Dorg.lwjgl.system.SharedLibraryExtractPath=", "-Dio.netty.native.workdir="].iter().any(|p| arg.starts_with(p))
        {
            continue; // the sandbox points these at its own /tmp
        }
        if let Some((_, value)) = arg.split_once('=') {
            let value = Path::new(value);
            if value.is_absolute() && value.exists() && !value.starts_with(game_dir) {
                named.push(value.to_path_buf());
            }
        }
        jvm.push(arg.clone());
    }
    let game: Vec<String> = args[at + 3..].to_vec();
    let after = |name: &str| game.iter().position(|a| a == name).and_then(|i| game.get(i + 1)).map(PathBuf::from);
    Ok(Parts {
        jvm,
        classpath: std::env::split_paths(classpath).collect(),
        natives: natives.ok_or_else(|| anyhow!("no natives folder"))?,
        assets: after("--assetsDir").ok_or_else(|| anyhow!("no assets folder"))?,
        main_class: main_class.clone(),
        game,
        named,
    })
}

fn run(file: &Path) -> Result<i32> {
    let start: Start = serde_json::from_slice(&std::fs::read(file)?)?;
    let private = start.game_dir.join("sandbox-home");
    std::fs::create_dir_all(private.join("velo"))?;
    let parts = parts(&start.args, &start.game_dir, &private)?;
    let java_home = start.java.parent().and_then(Path::parent).ok_or_else(|| anyhow!("no Java folder"))?.to_path_buf();
    let runtime = tokio::runtime::Builder::new_current_thread().enable_all().build()?;
    runtime.block_on(async {
        use modrinth_sandbox::minecraft::{setup_minecraft_command, MinecraftCommand};
        use modrinth_sandbox::{SandboxEnv, SandboxStdio};
        let sandbox = SandboxEnv::new().await.context("creating the sandbox")?;
        let mut game = MinecraftCommand::default();
        game.jre_path = java_home;
        game.classpath = parts.classpath;
        game.natives_path = parts.natives;
        game.assets_path = parts.assets;
        game.instance_path = start.game_dir.clone();
        game.persistent_dir = Some(private);
        game.read_only_paths = parts.named;
        game.allow_network = true;
        game.jvm_args = parts.jvm.into_iter().map(|a| OsString::from(a).into()).collect();
        game.main_class = OsString::from(parts.main_class).into();
        game.main_class_args = parts.game.into_iter().map(|a| OsString::from(a).into()).collect();
        game.extra_environment = start.env.into_iter().map(|(k, v)| (OsString::from(k).into(), OsString::from(v).into())).collect();
        game.stdin = SandboxStdio::Inherit;
        game.stdout = SandboxStdio::Inherit;
        game.stderr = SandboxStdio::Inherit;
        let command = setup_minecraft_command(game).await.context("preparing the sandbox")?;
        let mut child = sandbox.spawn(command).await.context("starting Java in the sandbox")?;
        eprintln!("[Velo sandbox] The game runs in the sandbox: it can only change files in its profile folder");
        let status = child.wait().await?;
        Ok(status.code().unwrap_or(1))
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_command_line_comes_apart() {
        let args: Vec<String> = ["-Xmx2G", "-Djava.library.path=/n", "-Dvelo.home=/home/u/.velo", "-cp", "/a.jar", "net.Main", "--assetsDir", "/assets", "--x"]
            .map(String::from)
            .to_vec();
        let p = parts(&args, Path::new("/game"), Path::new("/game/sandbox-home")).unwrap();
        assert_eq!(p.natives, PathBuf::from("/n"));
        assert_eq!(p.assets, PathBuf::from("/assets"));
        assert_eq!(p.main_class, "net.Main");
        assert_eq!(p.game, ["--assetsDir", "/assets", "--x"]);
        assert_eq!(p.jvm, ["-Xmx2G", "-Dvelo.home=/game/sandbox-home/velo"]);
    }
}
