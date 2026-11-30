//! Velo Doctor, the Java package `net.veloclient.launcher.doctor` class by class: the same findings, texts, fixes and
//! actions for the same profile and crash. Entry points are in [`doctor`]; everything they reach through Java's static
//! classes comes in as a [`Context`].
//!
//! `ModScanner`, `VersionPredicate` and `ModRequirements` live in `velo_core::modinfo`.

pub mod assets;
pub mod builtins;
pub mod cause;
pub mod clash_resolver;
pub mod context;
pub mod crash_analyzer;
pub mod diagnosis;
pub mod doctor;
pub mod doctor_memory;
pub mod fix_runner;
pub mod java;
pub mod learned_rules;
pub mod modrinth_source;
pub mod planner;
pub mod rules;
pub mod snapshot;

pub use cause::cause_of;
pub use context::{Context, Server};
pub use diagnosis::{Action, Diagnosis, Fix, Issue, Severity};
pub use doctor::{
    after_crash, apply, check, files, on_game_exit, plan_all, playing_anyway, report_data, Applied, Chosen,
};
pub use modrinth_source::Modrinth;
