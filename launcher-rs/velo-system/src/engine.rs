//! Which launcher engine runs: the Java launcher or this native (Rust) one. No Java class: the switch of
//! `docs/rust-launcher-switch.md`; `launch/NativeHop.java` makes the same decision with the same files.
//!
//! Precedence, written once and implemented the same on both sides, and it never needs the network:
//! 1. `-Dvelo.engine=java|native` / env `VELO_ENGINE` (this run only; the hand-back to Java sets the env var so the two
//!    launchers can't send each other back and forth),
//! 2. the file `<root>/launcher-engine` ("java" or "native", the player's own choice; `--engine=java|native|auto` writes
//!    or - `auto` - deletes it),
//! 3. the server's answer of the last update check (`GET /v1/update-policy`: `engine`, or `testerEngine` in the tester
//!    build), cached in `<root>/launcher-engine-policy`,
//! 4. java.

use crate::flags;
use std::path::{Path, PathBuf};

pub const FILE: &str = "launcher-engine";
pub const POLICY_CACHE: &str = "launcher-engine-policy";
/// A native launcher started by the Java launcher's hop (`-Dvelo.fromJava=true`, with `-Dvelo.installedJava=<java.home>`).
pub const FROM_JAVA: &str = "velo.fromJava";
pub const INSTALLED_JAVA: &str = "velo.installedJava";

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Engine {
    Java,
    Native,
}

impl Engine {
    pub fn name(self) -> &'static str {
        match self {
            Engine::Java => "java",
            Engine::Native => "native",
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Source {
    /// `-Dvelo.engine` / `VELO_ENGINE`
    Flag,
    File,
    Policy,
    Default,
}

pub fn parse(text: &str) -> Option<Engine> {
    match text.trim().to_ascii_lowercase().as_str() {
        "java" => Some(Engine::Java),
        "native" => Some(Engine::Native),
        _ => None,
    }
}

fn read(path: &Path) -> Option<Engine> {
    parse(&std::fs::read_to_string(path).ok()?)
}

pub fn resolve(root: &Path) -> (Engine, Source) {
    resolve_with(root, flags::get("velo.engine").as_deref())
}

pub fn resolve_with(root: &Path, flag: Option<&str>) -> (Engine, Source) {
    if let Some(e) = flag.and_then(parse) {
        return (e, Source::Flag);
    }
    if let Some(e) = read(&root.join(FILE)) {
        return (e, Source::File);
    }
    if let Some(e) = read(&root.join(POLICY_CACHE)) {
        return (e, Source::Policy);
    }
    (Engine::Java, Source::Default)
}

/// The player's own choice: `Some` writes the file, `None` (`auto`) deletes it so the server's answer decides again.
pub fn set_override(root: &Path, engine: Option<Engine>) -> std::io::Result<()> {
    let file = root.join(FILE);
    match engine {
        Some(e) => {
            std::fs::create_dir_all(root)?;
            std::fs::write(file, e.name())
        }
        None => match std::fs::remove_file(file) {
            Err(e) if e.kind() != std::io::ErrorKind::NotFound => Err(e),
            _ => Ok(()),
        },
    }
}

/// What the server said at the last update check (only written when the answer changed).
pub fn remember_policy(root: &Path, engine: Engine) {
    if read(&root.join(POLICY_CACHE)) != Some(engine) {
        let _ = std::fs::create_dir_all(root);
        let _ = std::fs::write(root.join(POLICY_CACHE), engine.name());
    }
}

/// `--engine=java|native|auto` on the command line: writes the file. Returns what was asked (None: not given / not valid).
pub fn apply_args(root: &Path, args: &[String]) -> Option<String> {
    let value = args.iter().find_map(|a| a.strip_prefix("--engine="))?;
    let choice = if value.eq_ignore_ascii_case("auto") { None } else { Some(parse(value)?) };
    set_override(root, choice).ok()?;
    Some(value.to_string())
}

/// The native launcher was started by the Java launcher and the player (or the server) wants Java: what to start instead.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct HandBack {
    pub exe: PathBuf,
    /// The arguments the Java launcher got, without the hop's own.
    pub args: Vec<String>,
}

/// None: stay native. Some: start the Java launcher again (`--installed-exe=` of the hop) and end this process.
pub fn hand_back(root: &Path, args: &[String]) -> Option<HandBack> {
    if !flags::is_true(FROM_JAVA) || resolve(root).0 != Engine::Java {
        return None;
    }
    let exe = args.iter().find_map(|a| a.strip_prefix(crate::app_update::INSTALLED_ARG))?;
    let args = args
        .iter()
        .filter(|a| {
            !a.starts_with(crate::app_update::HOP_ARG)
                && !a.starts_with(crate::app_update::INSTALLED_ARG)
                && !a.starts_with("-Dvelo.fromJava")
                && !a.starts_with("-Dvelo.installedJava")
                && !a.starts_with("--engine=")
        })
        .cloned()
        .collect();
    Some(HandBack { exe: PathBuf::from(exe), args })
}

/// Starts the Java launcher with `VELO_ENGINE=java` (it must not hop straight back). True: this process has to end.
pub fn perform(back: &HandBack) -> bool {
    let mut command = std::process::Command::new(&back.exe);
    command.args(&back.args).env("VELO_ENGINE", "java");
    #[cfg(unix)]
    {
        use std::os::unix::process::CommandExt;
        let _ = command.exec();
        false
    }
    #[cfg(not(unix))]
    {
        velo_core::console::hide(&mut command);
        command.spawn().is_ok()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn root(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!("velo-engine-test-{name}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn precedence_flag_file_policy_default() {
        let dir = root("precedence");
        assert_eq!(resolve_with(&dir, None), (Engine::Java, Source::Default));
        remember_policy(&dir, Engine::Native);
        assert_eq!(resolve_with(&dir, None), (Engine::Native, Source::Policy));
        set_override(&dir, Some(Engine::Java)).unwrap();
        assert_eq!(resolve_with(&dir, None), (Engine::Java, Source::File), "the player's file beats the server");
        assert_eq!(resolve_with(&dir, Some("NATIVE")), (Engine::Native, Source::Flag), "the flag beats the file");
        assert_eq!(resolve_with(&dir, Some("nonsense")), (Engine::Java, Source::File), "a bad flag is ignored");
        set_override(&dir, None).unwrap();
        assert_eq!(resolve_with(&dir, None), (Engine::Native, Source::Policy), "auto: the server decides again");
        std::fs::write(dir.join(FILE), " Native\n").unwrap();
        assert_eq!(resolve_with(&dir, None), (Engine::Native, Source::File), "case and whitespace do not matter");
        std::fs::write(dir.join(FILE), "rust").unwrap();
        assert_eq!(resolve_with(&dir, None), (Engine::Native, Source::Policy), "garbage in the file is no choice");
        let _ = std::fs::remove_dir_all(dir);
    }

    #[test]
    fn engine_argument_writes_the_file() {
        let dir = root("args");
        let args = |v: &str| vec![format!("--engine={v}")];
        assert_eq!(apply_args(&dir, &args("java")).as_deref(), Some("java"));
        assert_eq!(std::fs::read_to_string(dir.join(FILE)).unwrap(), "java");
        assert!(apply_args(&dir, &args("rust")).is_none());
        assert_eq!(std::fs::read_to_string(dir.join(FILE)).unwrap(), "java", "an invalid value changes nothing");
        assert_eq!(apply_args(&dir, &args("auto")).as_deref(), Some("auto"));
        assert!(!dir.join(FILE).exists());
        assert!(apply_args(&dir, &[]).is_none());
        let _ = std::fs::remove_dir_all(dir);
    }

    #[test]
    fn hand_back_only_from_a_java_hop_that_wants_java() {
        let dir = root("handback");
        flags::set(FROM_JAVA, "true");
        let args: Vec<String> = ["--launch", "pvp", "--app-hop=1.7.0", "--installed-exe=/opt/velo/bin/Velo Client Launcher", "-Dvelo.fromJava=true", "-Dvelo.installedJava=/opt/velo/lib/runtime"]
            .iter()
            .map(|s| s.to_string())
            .collect();
        assert!(hand_back(&dir, &args).is_some(), "nothing says native: Java is the default, so go back");
        remember_policy(&dir, Engine::Native);
        assert_eq!(hand_back(&dir, &args), None, "the server says native: stay");
        set_override(&dir, Some(Engine::Java)).unwrap();
        let back = hand_back(&dir, &args).expect("java wanted");
        assert_eq!(back.exe, PathBuf::from("/opt/velo/bin/Velo Client Launcher"));
        assert_eq!(back.args, vec!["--launch".to_string(), "pvp".to_string()], "the hop's own arguments are dropped");
        flags::set(FROM_JAVA, "false");
        assert_eq!(hand_back(&dir, &args), None, "a natively installed launcher has no Java to go back to");
        let _ = std::fs::remove_dir_all(dir);
    }
}
