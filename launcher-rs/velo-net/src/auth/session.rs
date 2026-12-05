//! `auth/MinecraftSession`, `auth/DeviceCodeInfo` and `auth/AuthException`.

use serde::{Deserialize, Serialize};
use std::fmt;

/// Field order is the Java record's (it is the order in `account.json`). Never print it: `Debug` hides the tokens.
#[derive(Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct MinecraftSession {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub minecraft_access_token: Option<String>,
    pub access_token_expires_at_epoch_millis: i64,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub microsoft_refresh_token: Option<String>,
    pub uuid: String,
    pub username: String,
}

impl fmt::Debug for MinecraftSession {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "MinecraftSession({} {})", self.uuid, self.username)
    }
}

pub fn now_millis() -> i64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_millis() as i64).unwrap_or(0)
}

impl MinecraftSession {
    pub fn access_token(&self) -> &str {
        self.minecraft_access_token.as_deref().unwrap_or("")
    }

    pub fn is_access_token_expired(&self) -> bool {
        now_millis() >= self.access_token_expires_at_epoch_millis - 30_000
    }

    /// For starting the game, which keeps the token for the whole session: anything under 6 hours is refreshed first.
    pub fn too_short_for_game(&self) -> bool {
        now_millis() >= self.access_token_expires_at_epoch_millis - 6 * 3_600_000
    }
}

/// The code and address the player needs to approve the sign-in.
#[derive(Clone)]
pub struct DeviceCodeInfo {
    pub device_code: String,
    pub user_code: String,
    pub verification_uri: String,
    pub expires_in_seconds: i32,
    pub interval_seconds: i32,
    pub message: String,
}

/// Any failure in the Microsoft -> Xbox Live -> XSTS -> Minecraft Services chain. `message` is Java's, because
/// `Connectivity` reads it.
#[derive(Debug)]
pub struct AuthError {
    pub message: String,
    pub cause: Option<crate::http::HttpError>,
    /// Seconds a 429 / 503 asked to wait (Retry-After), or -1.
    pub(crate) retry_after_seconds: i32,
    pub cancelled: bool,
    /// The browser sign-in couldn't listen on this PC: the dialog switches to the code instead.
    pub no_loopback: bool,
}

impl AuthError {
    pub fn new(message: impl Into<String>) -> Self {
        Self { message: message.into(), cause: None, retry_after_seconds: -1, cancelled: false, no_loopback: false }
    }

    pub(crate) fn interrupted() -> Self {
        Self { cancelled: true, ..Self::new("Sign-in interrupted.") }
    }
}

impl fmt::Display for AuthError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.message)
    }
}

impl std::error::Error for AuthError {
    fn source(&self) -> Option<&(dyn std::error::Error + 'static)> {
        self.cause.as_ref().map(|c| c as &(dyn std::error::Error + 'static))
    }
}
