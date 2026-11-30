//! The sign-in handling `LauncherApp` does around these classes: `attemptSilentSignIn` and `requireSignedIn`
//! without their dialogs.

use super::auth_session::AuthSession;
use super::microsoft::MicrosoftAuth;
use super::session::{AuthError, MinecraftSession};
use crate::connectivity::{self, Connectivity};
use std::sync::Arc;
use velo_core::log;

/// What the saved account turned into.
#[derive(Debug)]
pub enum Restored {
    /// No saved account.
    None,
    /// Signed in (refreshed if needed): call `onSignedIn`.
    SignedIn(MinecraftSession),
    /// The refresh failed without the account being at fault: stay signed in with the saved one.
    Kept(MinecraftSession),
    /// The refresh token is dead: that account was removed; switch to `next` if there is one.
    Dead { next: Option<MinecraftSession> },
}

/// `attemptSilentSignIn`. Blocking; call `Core::set_account(load_cached().uuid)` first, as the Java does.
pub fn restore(accounts: &AuthSession, connectivity: &Arc<Connectivity>) -> Restored {
    let Some(cached) = accounts.load_cached() else { return Restored::None };
    let mut restored = cached.clone();
    if restored.is_access_token_expired() {
        match refresh(&restored) {
            Ok(fresh) => {
                accounts.save(&fresh);
                restored = fresh;
            }
            Err(e) => {
                log::warn(format!("Silent sign-in failed: {e}"));
                if !connectivity::account_dead(&e) {
                    if connectivity::keep_account(&e) {
                        connectivity.report_failure(&e);
                    }
                    return Restored::Kept(cached);
                }
                return Restored::Dead { next: accounts.remove(&cached.uuid) };
            }
        }
    }
    Restored::SignedIn(restored)
}

/// `new MicrosoftAuth(CLIENT_ID).signInWithRefreshToken(..)` for a saved session.
pub fn refresh(session: &MinecraftSession) -> Result<MinecraftSession, AuthError> {
    let token = session.microsoft_refresh_token.as_deref().ok_or_else(|| AuthError::new("No refresh token saved"))?;
    MicrosoftAuth::velo().sign_in_with_refresh_token(token)
}

/// The background part of `requireSignedIn` for a session too short for a game.
#[derive(Debug)]
pub enum ForGame {
    /// Fresh session: `onSignedIn`, then start.
    Refreshed(MinecraftSession),
    /// Start with the saved account anyway; show `toast`.
    Kept { toast: &'static str },
    /// Account removed; retry with `next`, or open the sign-in dialog.
    Dead { next: Option<MinecraftSession> },
}

pub fn refresh_for_game(session: &MinecraftSession, accounts: &AuthSession, connectivity: &Arc<Connectivity>) -> ForGame {
    match refresh(session) {
        Ok(fresh) => {
            connectivity.report_success();
            ForGame::Refreshed(fresh)
        }
        Err(e) => {
            log::warn(format!("Sign-in refresh before launch failed: {e}"));
            if !connectivity::account_dead(&e) {
                connectivity.report_failure(&e);
                return ForGame::Kept {
                    toast: if connectivity.offline() {
                        "Offline - starting with your saved account (singleplayer & LAN)"
                    } else {
                        "Microsoft sign-in is down right now - starting with your saved account"
                    },
                };
            }
            ForGame::Dead { next: accounts.remove(&session.uuid) }
        }
    }
}
