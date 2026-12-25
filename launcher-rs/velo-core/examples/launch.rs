//! Gate tool: prepares a profile like Play does and prints the command as JSON, without starting the game
//! (unless `--start`). `launch <resources> <java home> <profile id> [--server host:port] [--start seconds]`
//! Uses a fixed test session, never a real account.

use velo_core::env::Env;
use velo_core::launch::{self, Listener, Options, Session};
use velo_core::store;

struct Print;

impl Listener for Print {
    fn phase(&self, phase: &str) {
        eprintln!("[phase] {phase}");
    }
    fn progress(&self, _: f64) {}
}

fn main() -> anyhow::Result<()> {
    let args: Vec<String> = std::env::args().collect();
    let option = |name: &str| args.iter().position(|a| a == name).and_then(|i| args.get(i + 1)).cloned();
    let version = option("--version").unwrap_or_else(|| "0.0.0".into());
    let env = Env::new(version, args.iter().any(|a| a == "--dev"), args[1].clone().into(), args[2].clone().into());
    let layout = velo_core::paths::Layout::new(env.root.clone());
    let instance = store::load_instances(&layout)
        .into_iter()
        .find(|i| i.id.as_deref() == Some(args[3].as_str()))
        .ok_or_else(|| anyhow::anyhow!("no profile {}", args[3]))?;
    let settings = store::load_settings(&layout);
    let session = Session {
        access_token: "0".into(),
        uuid: "00000000-0000-0000-0000-0000000000ab".into(),
        username: "Bench".into(),
    };
    let server = option("--server");
    let opts = Options { quick_play: server.as_deref(), ..Default::default() };
    let command = launch::prepare(&env, &instance, &session, &settings, &opts, &Print)?;
    // the heap floor raised by "Reserve memory up front" (Rust only): launch.py accepts that one -Xms difference
    let raised = match command.heap_floor {
        velo_core::memory::Reserve::Raised(mb) => Some(mb),
        _ => None,
    };
    println!(
        "{}",
        serde_json::json!({
            "program": command.program,
            "args": command.args,
            "cwd": command.cwd,
            "env": command.env_defaults,
            "reservedXms": raised,
        })
    );
    if let Some(seconds) = option("--start") {
        let mut child = launch::start(&command)?;
        std::thread::sleep(std::time::Duration::from_secs(seconds.parse()?));
        eprintln!("[exit] {:?}; log {}", child.try_wait()?, command.log_file.display());
        let _ = child.kill();
        let _ = child.wait();
    }
    Ok(())
}
