//! `auth/MicrosoftAuth`: browser (authorization code + PKCE on a loopback redirect) or device code -> Xbox Live ->
//! XSTS -> Minecraft Services.

use super::loopback::{self, Callback, Loopback};
use super::session::{now_millis, AuthError, DeviceCodeInfo, MinecraftSession};
use crate::http::{Body, Client, Redirect, Request};
use crate::json::{self, as_int, as_string, compact, object};
use serde_json::{json, Value};
use std::sync::{Arc, Condvar, Mutex};
use std::time::Duration;
use velo_core::modrinth::encode;

/// `LauncherApp.MICROSOFT_CLIENT_ID`.
pub const MICROSOFT_CLIENT_ID: &str = "6cc50134-1c8d-43dc-9265-e107d0540248";

const DEVICE_CODE_URL: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode";
const TOKEN_URL: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
const XBOX_AUTH_URL: &str = "https://user.auth.xboxlive.com/user/authenticate";
const XSTS_AUTH_URL: &str = "https://xsts.auth.xboxlive.com/xsts/authorize";
const MC_LOGIN_URL: &str = "https://api.minecraftservices.com/authentication/login_with_xbox";
const MC_PROFILE_URL: &str = "https://api.minecraftservices.com/minecraft/profile";
const SCOPE: &str = "XboxLive.signin offline_access";

/// Java cancels a sign-in by interrupting its thread; here the dialog keeps one of these and calls `cancel`.
#[derive(Clone, Default)]
pub struct Cancel(Arc<(Mutex<bool>, Condvar)>);

impl Cancel {
    pub fn cancel(&self) {
        *self.0 .0.lock().unwrap_or_else(|e| e.into_inner()) = true;
        self.0 .1.notify_all();
    }

    pub fn is_cancelled(&self) -> bool {
        *self.0 .0.lock().unwrap_or_else(|e| e.into_inner())
    }

    pub(crate) fn sleep(&self, millis: u64) -> Result<(), AuthError> {
        let flag = self.0 .0.lock().unwrap_or_else(|e| e.into_inner());
        let (flag, _) = self
            .0
             .1
            .wait_timeout_while(flag, Duration::from_millis(millis), |cancelled| !*cancelled)
            .unwrap_or_else(|e| e.into_inner());
        if *flag {
            Err(AuthError::interrupted())
        } else {
            Ok(())
        }
    }
}

struct XboxToken {
    token: String,
    user_hash: String,
}

pub struct MicrosoftAuth {
    client: Client,
    client_id: String,
    cancel: Cancel,
    prompt: &'static str,
}

impl MicrosoftAuth {
    pub fn new(client_id: &str) -> MicrosoftAuth {
        MicrosoftAuth { client: Client::secs(10, Redirect::Never), client_id: client_id.to_string(), cancel: Cancel::default(), prompt: loopback::PICK_ACCOUNT }
    }

    /// The launcher's own app registration.
    pub fn velo() -> MicrosoftAuth {
        MicrosoftAuth::new(MICROSOFT_CLIENT_ID)
    }

    /// The browser sign-in starts at Microsoft's email field instead of the browser's own account.
    pub fn other_account(mut self) -> MicrosoftAuth {
        self.prompt = loopback::OTHER_ACCOUNT;
        self
    }

    pub fn cancel_handle(&self) -> Cancel {
        self.cancel.clone()
    }

    /// The whole device code flow; blocks until approved, expired or cancelled. Call from a background thread.
    pub fn sign_in_with_device_code(&self, on_code_ready: impl FnOnce(&DeviceCodeInfo)) -> Result<MinecraftSession, AuthError> {
        let device_code = self.request_device_code()?;
        on_code_ready(&device_code);
        let (access, refresh) = self.poll_for_microsoft_token(&device_code)?;
        self.complete_chain(&access, refresh)
    }

    /// The browser sign-in: listens on `http://localhost:<free port>`, hands `on_url` the Microsoft address (the
    /// caller opens the browser and shows it), waits up to 5 minutes for the redirect, then finishes the chain and
    /// answers the browser with a page saying how it went. Blocks; call from a background thread.
    pub fn sign_in_with_browser(&self, on_url: impl FnOnce(&str)) -> Result<MinecraftSession, AuthError> {
        let server = Loopback::bind().map_err(|e| AuthError {
            no_loopback: true,
            ..AuthError::new(format!("Couldn't start the browser sign-in on this PC: {e}"))
        })?;
        let redirect = loopback::redirect_uri(server.port);
        let token = |what: &str| loopback::random_token().map_err(|e| AuthError::new(format!("No randomness for the {what}: {e}")));
        let (verifier, state) = (token("sign-in key")?, token("sign-in state")?);
        on_url(&loopback::authorize_url(&self.client_id, SCOPE, &redirect, &state, &loopback::challenge(&verifier), self.prompt));
        let (callback, browser) = server.wait(&state, &self.cancel, now_millis() + loopback::TIMEOUT_MILLIS)?;
        drop(server);
        let result = match callback {
            Callback::Error(error, description) => {
                let cancelled = error == "access_denied";
                Err(AuthError { cancelled, ..AuthError::new(loopback::error_message(&error, &description)) })
            }
            Callback::Code(code) => self.redeem_code(&code, &redirect, &verifier).and_then(|(access, refresh)| self.complete_chain(&access, refresh)),
        };
        browser.answer(&match &result {
            Ok(session) => loopback::page(
                true,
                "You're signed in",
                &format!("Signed in as {}. You can close this tab and go back to Velo.", session.username),
            ),
            Err(e) if e.cancelled => loopback::page(false, "Sign-in cancelled", "Nothing was changed. You can close this tab and try again in Velo."),
            Err(e) => loopback::page(false, "Sign-in failed", &format!("{} You can close this tab - Velo shows the same.", e.message)),
        });
        result
    }

    fn redeem_code(&self, code: &str, redirect: &str, verifier: &str) -> Result<(String, Option<String>), AuthError> {
        let form = format!(
            "grant_type=authorization_code&client_id={}&code={}&redirect_uri={}&code_verifier={}&scope={}",
            encode(&self.client_id),
            encode(code),
            encode(redirect),
            encode(verifier),
            encode(SCOPE)
        );
        let response = self.post_form(TOKEN_URL, &form)?;
        if response.get("access_token").is_none() {
            let error = json::str_of(&response, "error").unwrap_or_else(|| "unknown_error".into());
            let description = json::str_of(&response, "error_description").unwrap_or_default();
            return Err(AuthError::new(match error.as_str() {
                "invalid_grant" => "The sign-in from the browser expired or was already used - please sign in again.".to_string(),
                _ => loopback::error_message(&error, &description),
            }));
        }
        Ok((text(&response, "access_token")?, json::str_of(&response, "refresh_token")))
    }

    /// Re-authenticates with a stored Microsoft refresh token, without asking the player.
    pub fn sign_in_with_refresh_token(&self, refresh_token: &str) -> Result<MinecraftSession, AuthError> {
        let form = format!(
            "grant_type=refresh_token&client_id={}&refresh_token={}&scope={}",
            encode(&self.client_id),
            encode(refresh_token),
            encode(SCOPE)
        );
        let response = self.post_form(TOKEN_URL, &form)?;
        if response.get("access_token").is_none() {
            return Err(AuthError::new(format!("Refresh token rejected: {}", compact(&response))));
        }
        let access = text(&response, "access_token")?;
        let refresh = match response.get("refresh_token") {
            Some(_) => text(&response, "refresh_token")?,
            None => refresh_token.to_string(),
        };
        self.complete_chain(&access, Some(refresh))
    }

    fn complete_chain(&self, ms_access_token: &str, ms_refresh_token: Option<String>) -> Result<MinecraftSession, AuthError> {
        let xbl = self.authenticate_xbox_live(ms_access_token)?;
        let xsts = self.authenticate_xsts(&xbl.token)?;
        let (access, expires_in) = self.login_with_xbox(&xsts.user_hash, &xsts.token)?;
        let (uuid, username) = self.fetch_profile(&access)?;
        Ok(MinecraftSession {
            minecraft_access_token: Some(access),
            access_token_expires_at_epoch_millis: now_millis() + i64::from(expires_in) * 1000,
            microsoft_refresh_token: ms_refresh_token,
            uuid,
            username,
        })
    }

    fn request_device_code(&self) -> Result<DeviceCodeInfo, AuthError> {
        let form = format!("client_id={}&scope={}", encode(&self.client_id), encode(SCOPE));
        let response = self.post_form(DEVICE_CODE_URL, &form)?;
        if response.get("device_code").is_none() || response.get("user_code").is_none() {
            let error = json::str_of(&response, "error_description")
                .or_else(|| json::str_of(&response, "error"))
                .unwrap_or_else(|| compact(&response));
            return Err(AuthError::new(format!("Microsoft didn't hand out a sign-in code: {error}")));
        }
        Ok(DeviceCodeInfo {
            device_code: text(&response, "device_code")?,
            user_code: text(&response, "user_code")?,
            verification_uri: text(&response, "verification_uri")?,
            expires_in_seconds: response.get("expires_in").and_then(as_int).ok_or_else(|| missing("expires_in"))?,
            interval_seconds: response.get("interval").and_then(as_int).unwrap_or(5),
            message: json::str_of(&response, "message").unwrap_or_default(),
        })
    }

    fn poll_for_microsoft_token(&self, device_code: &DeviceCodeInfo) -> Result<(String, Option<String>), AuthError> {
        let deadline = now_millis() + i64::from(device_code.expires_in_seconds) * 1000;
        let mut interval_millis = device_code.interval_seconds.max(2) as u64 * 1000;
        let form = format!(
            "grant_type=urn:ietf:params:oauth:grant-type:device_code&client_id={}&device_code={}",
            encode(&self.client_id),
            encode(&device_code.device_code)
        );
        while now_millis() < deadline {
            self.cancel.sleep(interval_millis)?;
            let response = self.post_form(TOKEN_URL, &form)?;
            if response.get("access_token").is_some() {
                let refresh = json::str_of(&response, "refresh_token");
                return Ok((text(&response, "access_token")?, refresh));
            }
            let error = json::str_of(&response, "error").unwrap_or_else(|| "unknown_error".into());
            match error.as_str() {
                "authorization_pending" => {}
                "slow_down" => interval_millis += 5000,
                "expired_token" => return Err(AuthError::new("The sign-in code expired before it was approved.")),
                "authorization_declined" => return Err(AuthError::new("Sign-in was declined.")),
                _ => return Err(AuthError::new(format!("Microsoft sign-in failed: {error}"))),
            }
        }
        Err(AuthError::new("The sign-in code expired before it was approved."))
    }

    fn authenticate_xbox_live(&self, ms_access_token: &str) -> Result<XboxToken, AuthError> {
        let payload = object([
            (
                "Properties",
                json!({"AuthMethod": "RPS", "SiteName": "user.auth.xboxlive.com", "RpsTicket": format!("d={ms_access_token}")}),
            ),
            ("RelyingParty", "http://auth.xboxlive.com".into()),
            ("TokenType", "JWT".into()),
        ]);
        parse_xbox_token(&self.post_json(XBOX_AUTH_URL, &payload)?)
    }

    fn authenticate_xsts(&self, xbl_token: &str) -> Result<XboxToken, AuthError> {
        let payload = object([
            ("Properties", json!({"SandboxId": "RETAIL", "UserTokens": [xbl_token]})),
            ("RelyingParty", "rp://api.minecraftservices.com/".into()),
            ("TokenType", "JWT".into()),
        ]);
        self.post_json(XSTS_AUTH_URL, &payload).and_then(|r| parse_xbox_token(&r)).map_err(translate_xsts_error)
    }

    fn login_with_xbox(&self, user_hash: &str, xsts_token: &str) -> Result<(String, i32), AuthError> {
        let payload = object([("identityToken", format!("XBL3.0 x={user_hash};{xsts_token}").into())]);
        let response = self.post_json(MC_LOGIN_URL, &payload).map_err(translate_minecraft_login_error)?;
        if response.get("access_token").is_none() {
            return Err(translate_minecraft_login_error(AuthError::new(format!("Minecraft sign-in failed: {}", compact(&response)))));
        }
        let expires_in = response.get("expires_in").and_then(as_int).unwrap_or(86400);
        Ok((text(&response, "access_token")?, expires_in))
    }

    fn fetch_profile(&self, mc_access_token: &str) -> Result<(String, String), AuthError> {
        let request = Request::get(MC_PROFILE_URL).header("Authorization", format!("Bearer {mc_access_token}")).timeout_secs(15);
        let response = self.send(request, MC_PROFILE_URL)?;
        if response.get("error").is_some() || response.get("id").is_none() {
            return Err(AuthError::new("This account doesn't own Minecraft (no profile found)."));
        }
        Ok((text(&response, "id")?, text(&response, "name")?))
    }

    fn post_form(&self, url: &str, form: &str) -> Result<Value, AuthError> {
        let request = Request::post(url, Body::Bytes(form.as_bytes().to_vec()))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .timeout_secs(15);
        self.send(request, url)
    }

    fn post_json(&self, url: &str, payload: &Value) -> Result<Value, AuthError> {
        let request = Request::post(url, Body::Bytes(compact(payload).into_bytes()))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .timeout_secs(15);
        self.send(request, url)
    }

    /// Up to three tries: 429, 5xx and a dropped connection happen now and then. Waits as Retry-After says (max 10 s).
    fn send(&self, request: Request, url: &str) -> Result<Value, AuthError> {
        let Request { method, url: target, headers, body, timeout } = request;
        let bytes = match body {
            Body::Bytes(b) => Some(b),
            _ => None,
        };
        let mut last: Option<AuthError> = None;
        for attempt in 0..3 {
            if attempt > 0 {
                self.cancel.sleep(retry_delay(last.as_ref(), attempt))?;
            }
            let request = Request {
                method,
                url: target.clone(),
                headers: headers.clone(),
                body: bytes.clone().map_or(Body::None, Body::Bytes),
                timeout,
            };
            let answer = self.client.send(request).and_then(|response| {
                let status = response.status;
                let retry_after = response.header("Retry-After").map(|v| v.trim().parse::<i32>().unwrap_or(-1)).unwrap_or(-1);
                response.text().map(|body| (status, retry_after, body))
            });
            if self.cancel.is_cancelled() {
                return Err(AuthError::interrupted());
            }
            match answer {
                Ok((status, retry_after, body)) => {
                    // an HTML error page or an empty body from a proxy / outage counts as an empty object
                    let parsed = serde_json::from_str::<Value>(&body).ok().filter(Value::is_object).unwrap_or_else(|| json!({}));
                    let failed = format!("HTTP {status} from {url}: {body}");
                    if status == 429 || status >= 500 {
                        let mut error = AuthError::new(failed);
                        error.retry_after_seconds = retry_after;
                        last = Some(error);
                        continue;
                    }
                    if status >= 400 && parsed.get("error").is_none() && parsed.get("device_code").is_none() {
                        return Err(AuthError::new(failed));
                    }
                    return Ok(parsed);
                }
                Err(e) => {
                    let host = url.split("://").nth(1).and_then(|r| r.split(['/', ':']).next()).unwrap_or(url);
                    let mut error = AuthError::new(format!("Network error talking to {host}"));
                    error.cause = Some(e);
                    last = Some(error);
                }
            }
        }
        Err(last.unwrap_or_else(|| AuthError::new("Sign-in failed")))
    }
}

fn retry_delay(last: Option<&AuthError>, attempt: i32) -> u64 {
    match last {
        Some(e) if e.retry_after_seconds > 0 => e.retry_after_seconds.min(10) as u64 * 1000,
        _ if attempt == 1 => 1200,
        _ => 3500,
    }
}

fn missing(key: &str) -> AuthError {
    AuthError::new(format!("Microsoft sign-in answer without \"{key}\""))
}

fn text(response: &Value, key: &str) -> Result<String, AuthError> {
    response.get(key).and_then(as_string).ok_or_else(|| missing(key))
}

fn parse_xbox_token(response: &Value) -> Result<XboxToken, AuthError> {
    if response.get("Token").is_none() || response.get("DisplayClaims").is_none() {
        return Err(AuthError::new(format!("Xbox Live sign-in failed: {}", compact(response))));
    }
    let user_hash = response["DisplayClaims"]["xui"][0].get("uhs").and_then(as_string).ok_or_else(|| missing("uhs"))?;
    Ok(XboxToken { token: text(response, "Token")?, user_hash })
}

fn translate_xsts_error(original: AuthError) -> AuthError {
    let m = &original.message;
    let said = if m.contains("2148916233") {
        "This Microsoft account has no Xbox Live profile yet. Sign in to xbox.com once with it, then try again."
    } else if m.contains("2148916238") {
        "This is a child account - it needs to be added to a Microsoft Family group with an adult before it can sign in here."
    } else if m.contains("2148916235") {
        "Xbox Live is not available in this account's region."
    } else if m.contains("2148916236") || m.contains("2148916237") {
        "This account needs adult verification on xbox.com before it can sign in here."
    } else {
        return original;
    };
    AuthError::new(said)
}

fn translate_minecraft_login_error(original: AuthError) -> AuthError {
    if original.message.contains("Invalid app registration") {
        return AuthError::new(concat!(
            "This app's client id isn't on Mojang's allow-list yet. Since 2025, Mojang ",
            "manually reviews and approves every new third-party app before it can reach the Java ",
            "Edition auth APIs (anti-phishing measure) - your Azure app registration itself is fine, ",
            "it just needs Mojang's separate approval. Submit it via the form linked from ",
            "https://aka.ms/AppRegInfo and this will start working with no changes needed once approved."
        ));
    }
    original
}
