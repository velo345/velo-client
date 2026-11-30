//! `media/ClipSharing` with its requests as Java sends them. Screens use this one for sharing (velo-core has a copy
//! of the flow whose requests carry other default headers).

pub mod clip_sharing;
pub mod clip_tools;

pub use clip_sharing::ClipSharing;
