//! The launcher's on-disk data, byte-compatible with the Java launcher so both can share one folder.
//!
//! One deliberate difference: fields this version doesn't know are kept on save (Java drops them).

pub mod gson;
pub mod instance;
pub mod paths;
pub mod server;
pub mod settings;
pub mod store;
