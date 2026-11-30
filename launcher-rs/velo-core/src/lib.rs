//! The launcher's core, mirroring the Java classes one to one so the two can be compared.
//!
//! One deliberate difference in the data files: fields this version doesn't know are kept on save (Java drops them).

pub mod assets;
pub mod download;
pub mod env;
pub mod graphics;
pub mod gson;
pub mod instance;
pub mod launch;
pub mod libraries;
pub mod log;
pub mod memory;
pub mod meta;
pub mod modinfo;
pub mod modrinth;
pub mod mods;
pub mod natives;
pub mod options;
pub mod paths;
pub mod rules;
pub mod runtime;
pub mod server;
pub mod settings;
pub mod store;
pub mod version;
