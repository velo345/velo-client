//! packaging check: does the Rust updater accept the app zip that packaging/package-native.sh made?
//! native_zip_check <zip> <version> <java home> [windows|macos-arm64|macos-x64]   (the system to pretend to be; default: this one; run with a throwaway HOME; it unpacks into <HOME>/.velo-client/launcher-native)
use std::path::PathBuf;
use std::sync::Arc;
use velo_core::env::Env;
use velo_system::platform::Os;
use velo_system::server::Offline;
use velo_system::update_service::Updater;

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let env = Arc::new(Env::new(args[1].clone(), false, PathBuf::from("/nonexistent"), PathBuf::from(&args[2])));
    let mut updater = Updater::new(env, None, Arc::new(Offline));
    match args.get(3).map(String::as_str) {
        Some("windows") => updater.os = Os::Windows,
        Some("macos-arm64") => updater.os = Os::Mac { arm: true },
        Some("macos-x64") => updater.os = Os::Mac { arm: false },
        _ => {}
    }
    let zip = PathBuf::from(&args[0]);
    match velo_system::app_update::install_zip(&updater, &zip, &args[1], &|s| println!("status: {s}")) {
        Ok(()) => println!("accepted; staged: {}", velo_system::app_update::is_staged(&updater, &args[1])),
        Err(e) => {
            println!("REJECTED: {e}");
            std::process::exit(1);
        }
    }
}
