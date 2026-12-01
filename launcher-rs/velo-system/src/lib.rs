//! What the Java launcher does around the game: updates, processes and the operating system.
//! Mirrors `launch/` (the parts velo-core doesn't have), `instance/RunningInstanceManager`, `MemoryGuard` and
//! the root classes.

pub mod app_update;
pub mod connectivity;
pub mod engine;
pub mod flags;
pub mod folder_access;
pub mod game;
pub mod game_jars;
pub mod http;
pub mod idle;
pub mod instant_play;
pub mod launch_errors;
pub mod log;
pub mod memory_guard;
pub mod native_crash;
pub mod native_memory;
pub mod open;
pub mod platform;
pub mod plus_addons;
pub mod process;
pub mod properties;
pub mod running;
pub mod server;
pub mod single_instance;
pub mod startup;
pub mod system;
pub mod system_health;
pub mod tester_update;
pub mod update_flow;
pub mod update_reports;
pub mod update_service;
pub mod windows;
