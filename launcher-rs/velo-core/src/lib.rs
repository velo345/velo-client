//! The launcher's core, mirroring the Java classes one to one so the two can be compared.
//!
//! One deliberate difference in the data files: fields this version doesn't know are kept on save (Java drops them).

/// Like std's, but a closed stderr is no reason to panic (see velo-system).
macro_rules! eprintln {
    ($($arg:tt)*) => {{
        use std::io::Write as _;
        let _ = writeln!(std::io::stderr(), $($arg)*);
    }};
}

pub mod assets;
pub mod console;
pub mod data;
pub mod download;
pub mod env;
pub mod files;
pub mod gate_rewrite;
pub mod graphics;
pub mod gson;
pub mod instance;
pub mod launch;
pub mod locker_files;
pub mod libraries;
pub mod liveswitch;
pub mod log;
pub mod mac_present;
pub mod media;
pub mod memory;
pub mod meta;
pub mod modinfo;
pub mod modpack;
pub mod modrinth;
pub mod mods;
pub mod natives;
pub mod options;
pub mod os;
pub mod pack_refs;
pub mod paths;
pub mod rules;
pub mod runtime;
pub mod sandbox;
pub mod schematic;
pub mod server;
pub mod services;
pub mod settings;
pub mod shared;
pub mod store;
pub mod theme;
pub mod version;
pub mod world;
pub mod zink;
