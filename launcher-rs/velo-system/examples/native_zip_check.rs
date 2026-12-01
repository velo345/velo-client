//! packaging check: does the Rust updater accept the app zip that packaging/package-native.sh made?
//! native_zip_check <zip> <version> <java home>   (run with a throwaway HOME; it unpacks into <HOME>/.velo-client/launcher-native)
use std::path::PathBuf;
use std::sync::Arc;
use velo_core::env::Env;
use velo_system::server::Offline;
use velo_system::update_service::Updater;

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let env = Arc::new(Env::new(args[1].clone(), false, PathBuf::from("/nonexistent"), PathBuf::from(&args[2])));
    let updater = Updater::new(env, None, Arc::new(Offline));
    let zip = PathBuf::from(&args[0]);
    match velo_system::app_update::install_zip(&updater, &zip, &args[1], &|s| println!("status: {s}")) {
        Ok(()) => println!("accepted; staged: {}", velo_system::app_update::is_staged(&updater, &args[1])),
        Err(e) => {
            println!("REJECTED: {e}");
            std::process::exit(1);
        }
    }
}
