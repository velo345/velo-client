//! Party voice chat from the launcher (mirrors the game's `voice/` package): the packet crypto and one relay session.
//! Audio capture, Opus and playback live in velo-app (`voice.rs`).

pub mod connection;
pub mod crypto;

pub use connection::{Connection, Event, JoinError};
