//! The networking of the `sandbox/` mini game (Velo World co-op).

pub mod coop;
pub mod remote_skins;

pub use coop::Coop;
pub use remote_skins::{RemoteSkin, RemoteSkins};
