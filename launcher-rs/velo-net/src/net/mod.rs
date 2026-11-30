//! `net/`: server list pings and their MOTD.

pub mod motd;
pub mod pinger;
mod srv;

pub use motd::{plain_text, Segment};
pub use pinger::{ping, PingResult};
