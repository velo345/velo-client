//! `auth/`: Microsoft sign-in, the saved accounts and the player's own skin.

pub mod auth_session;
pub mod flow;
pub mod loopback;
pub mod microsoft;
pub mod session;
pub mod skin;

pub use auth_session::AuthSession;
pub use microsoft::{Cancel, MicrosoftAuth, MICROSOFT_CLIENT_ID};
pub use session::{AuthError, DeviceCodeInfo, MinecraftSession};
pub use skin::{SkinData, SkinFetcher};
