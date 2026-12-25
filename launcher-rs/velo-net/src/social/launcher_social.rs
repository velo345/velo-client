//! `social/LauncherSocial`: the launcher's own session with the Velo server - friends, messages, parties, presence.

use super::store::StoreApi;
use crate::auth::session::now_millis;
use crate::auth::MinecraftSession;
use crate::core::Core;
use crate::http::{Body, Client, HttpError, Redirect, Request};
use crate::json::{self, compact, object};
use serde::{Deserialize, Serialize};
use serde_json::{json, Map, Value};
use std::collections::HashMap;
use std::sync::{Arc, Condvar, Mutex, MutexGuard};
use std::time::Duration;
use velo_core::modrinth::encode;
use velo_core::data::{badges, velo_paths};
use velo_core::{log, store};
use velo_system::connectivity;

/// A launcher left in the background this long counts as "away".
const IDLE_AFTER_MILLIS: i64 = 3 * 60_000;

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct Activity {
    pub kind: Option<String>,
    pub detail: Option<String>,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Friend {
    pub uuid: String,
    pub username: String,
    pub online: bool,
    pub activity: Option<Activity>,
    pub last_seen: i64,
    pub unread: i32,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct FriendRequest {
    pub uuid: String,
    pub username: String,
    pub time: i64,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct PlayerRef {
    pub uuid: String,
    pub username: String,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct Me {
    pub uuid: String,
    pub username: String,
    pub invisible: bool,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct Message {
    pub id: i64,
    pub from: String,
    pub to: String,
    pub text: Option<String>,
    pub time: i64,
    pub kind: Option<String>,
    pub waypoint: Option<Map<String, Value>>,
}

impl Message {
    pub fn is_waypoint(&self) -> bool {
        self.kind.as_deref() == Some("waypoint") && self.waypoint.is_some()
    }
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct State {
    pub me: Option<Me>,
    pub friends: Vec<Friend>,
    pub incoming: Vec<FriendRequest>,
    pub outgoing: Vec<FriendRequest>,
    pub blocked: Vec<PlayerRef>,
    pub seq: i64,
}

/// Types: `state`, `connected`, `message`, `friend_request`, `friend_online`, `presence`, `friend_added`,
/// `og_badge`, `web_code`, `staff_code` (for the codes, `from_name` is the code - never log it).
#[derive(Clone, Default)]
pub struct Event {
    pub kind: String,
    pub friend: Option<Friend>,
    pub request: Option<FriendRequest>,
    pub message: Option<Message>,
    pub from_name: Option<String>,
}

impl Event {
    fn of(kind: &str) -> Event {
        Event { kind: kind.into(), ..Default::default() }
    }
}

/// A party change: `kind` is the server event (`party`, `party_invite`, `party_chat`, `party_launch`...).
#[derive(Clone)]
pub struct PartyEvent {
    pub kind: String,
    pub data: Value,
}

type Listener = Arc<dyn Fn(&Event) + Send + Sync>;
type PartyListener = Arc<dyn Fn(&PartyEvent) + Send + Sync>;
type Refresher = Arc<dyn Fn(&MinecraftSession) -> Option<MinecraftSession> + Send + Sync>;

#[derive(Default)]
struct Inner {
    session: Option<MinecraftSession>,
    state: Option<State>,
    status: String,
    worker: bool,
    /// Bumped when the worker is stopped: an older one notices and leaves.
    generation: u64,
    window_inactive: bool,
    window_inactive_since: i64,
    last_idle_sent: bool,
    demo: bool,
    conversations: HashMap<String, Vec<Message>>,
    party: Option<Value>,
    party_invites: Vec<Value>,
}

#[derive(Debug)]
enum Failure {
    /// The worker was stopped.
    Stopped,
    /// A non-2xx answer; `body` is the server's.
    Status { code: u16, body: String },
    Network(HttpError),
    Other(String),
}

impl std::fmt::Display for Failure {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Failure::Stopped => f.write_str("stopped"),
            Failure::Status { code, .. } => write!(f, "HTTP {code}"),
            Failure::Network(e) => write!(f, "{e}"),
            Failure::Other(m) => f.write_str(m),
        }
    }
}

impl From<HttpError> for Failure {
    fn from(e: HttpError) -> Self {
        Failure::Network(e)
    }
}

fn bad(what: &str) -> Failure {
    Failure::Other(format!("unexpected answer: {what}"))
}

pub struct LauncherSocial {
    core: Arc<Core>,
    store: Arc<StoreApi>,
    client: Client,
    inner: Mutex<Inner>,
    wake: Condvar,
    listeners: Mutex<Vec<(u64, Listener)>>,
    party_listeners: Mutex<Vec<(u64, PartyListener)>>,
    next_listener: std::sync::atomic::AtomicU64,
    refresher: Mutex<Option<Refresher>>,
}

impl LauncherSocial {
    pub fn new(core: Arc<Core>, store: Arc<StoreApi>) -> Arc<LauncherSocial> {
        Arc::new(LauncherSocial {
            core,
            store,
            client: Client::secs(10, Redirect::Never),
            inner: Mutex::new(Inner { status: "Not signed in".into(), ..Default::default() }),
            wake: Condvar::new(),
            listeners: Mutex::default(),
            party_listeners: Mutex::default(),
            next_listener: Default::default(),
            refresher: Mutex::default(),
        })
    }

    fn lock(&self) -> MutexGuard<'_, Inner> {
        self.inner.lock().unwrap_or_else(|e| e.into_inner())
    }

    fn next_id(&self) -> u64 {
        self.next_listener.fetch_add(1, std::sync::atomic::Ordering::SeqCst)
    }

    /// Listeners run on the UI thread. Returns an id for `remove_listener`.
    pub fn add_listener(&self, listener: impl Fn(&Event) + Send + Sync + 'static) -> u64 {
        let id = self.next_id();
        self.listeners.lock().unwrap_or_else(|e| e.into_inner()).push((id, Arc::new(listener)));
        id
    }

    pub fn remove_listener(&self, id: u64) {
        self.listeners.lock().unwrap_or_else(|e| e.into_inner()).retain(|(i, _)| *i != id);
    }

    pub fn add_party_listener(&self, listener: impl Fn(&PartyEvent) + Send + Sync + 'static) -> u64 {
        let id = self.next_id();
        self.party_listeners.lock().unwrap_or_else(|e| e.into_inner()).push((id, Arc::new(listener)));
        id
    }

    pub fn remove_party_listener(&self, id: u64) {
        self.party_listeners.lock().unwrap_or_else(|e| e.into_inner()).retain(|(i, _)| *i != id);
    }

    pub fn session_token(&self) -> Option<String> {
        self.core.session_token()
    }

    pub fn is_demo(&self) -> bool {
        self.lock().demo
    }

    /// Dev only (`-Dvelo.launcherDemo`): shows `fake` without any server.
    pub fn load_demo(&self, fake: State, conversations: HashMap<String, Vec<Message>>) {
        let mut inner = self.lock();
        inner.demo = true;
        inner.state = Some(fake);
        inner.conversations.extend(conversations);
        inner.status = "Demo".into();
    }

    /// Dev only, with [`Self::load_demo`]: the party the demo is in.
    pub fn load_demo_party(&self, party: Option<Value>) {
        self.lock().party = party;
    }

    /// The server can't be reached: nothing to show (the dev demo never came from it, so it stays).
    fn drop_state(&self) {
        let mut inner = self.lock();
        if !inner.demo {
            inner.state = None;
        }
    }

    pub fn snapshot(&self) -> Option<State> {
        self.lock().state.clone()
    }

    pub fn status(&self) -> String {
        self.lock().status.clone()
    }

    pub fn conversation(&self, uuid: &str) -> Vec<Message> {
        self.lock().conversations.get(uuid).cloned().unwrap_or_default()
    }

    pub fn friend(&self, uuid: &str) -> Option<Friend> {
        self.lock().state.as_ref()?.friends.iter().find(|f| f.uuid == uuid).cloned()
    }

    pub fn badge_count(&self) -> usize {
        match &self.lock().state {
            Some(s) => s.incoming.len() + s.friends.iter().map(|f| f.unread.max(0) as usize).sum::<usize>(),
            None => 0,
        }
    }

    /// Swaps an expired Minecraft token for a fresh one (set by the app; blocking, on the social thread).
    pub fn set_token_refresher(&self, refresher: impl Fn(&MinecraftSession) -> Option<MinecraftSession> + Send + Sync + 'static) {
        *self.refresher.lock().unwrap_or_else(|e| e.into_inner()) = Some(Arc::new(refresher));
    }

    /// (Re)starts for `new_session` - call on sign-in and account switch; None signs out.
    pub fn set_session(self: &Arc<Self>, new_session: Option<MinecraftSession>) {
        {
            let mut inner = self.lock();
            if inner.demo {
                inner.session = new_session;
                return;
            }
            let changed = match (&new_session, &inner.session) {
                (Some(new), Some(old)) => new.uuid != old.uuid,
                _ => true,
            };
            inner.session = new_session.clone();
            if new_session.is_some() && !changed {
                return;
            }
        }
        // Everything per account follows the account that is signed in now.
        velo_paths::set_account(new_session.as_ref().map(|s| s.uuid.as_str()));
        self.store.reset_for_account();
        self.core.set_session_token(None);
        {
            let mut inner = self.lock();
            inner.state = None;
            inner.conversations.clear();
        }
        if new_session.is_none() {
            self.lock().status = "Not signed in".into();
            self.stop_worker();
            self.publish(Event::of("state"));
            return;
        }
        let mut inner = self.lock();
        if !inner.worker {
            inner.worker = true;
            let generation = inner.generation;
            let this = Arc::clone(self);
            let _ = std::thread::Builder::new().name("velo-launcher-social".into()).spawn(move || this.run(generation));
        }
    }

    fn stop_worker(&self) {
        let mut inner = self.lock();
        inner.worker = false;
        inner.generation += 1;
        self.wake.notify_all();
    }

    /// At exit (blocking): tells the server the launcher went away.
    pub fn shutdown(&self) {
        let current = self.core.session_token();
        self.stop_worker();
        if let Some(token) = current {
            // on failure it expires on its own
            let _ = self.post_json("/v1/session/end", &object([("sessionToken", token.into())]), None);
        }
    }

    /// The launcher window came to the front / went to the background (focus lost or minimised).
    pub fn set_window_active(&self, active: bool) {
        let mut inner = self.lock();
        if !active && !inner.window_inactive {
            inner.window_inactive_since = now_millis();
        }
        inner.window_inactive = !active;
    }

    fn is_window_idle(&self) -> bool {
        let inner = self.lock();
        inner.window_inactive && now_millis() - inner.window_inactive_since > IDLE_AFTER_MILLIS
    }

    /// The game this launcher started has ended: the server drops its in-game session at once.
    pub fn game_ended(self: &Arc<Self>) {
        let Some(current) = self.core.session_token() else { return };
        if self.core.base_url().is_none() {
            return;
        }
        let this = Arc::clone(self);
        std::thread::spawn(move || {
            // an older server doesn't know this; the session expires on its own
            let _ = this.post_json("/v1/session/end-game", &object([("sessionToken", current.into())]), None);
        });
    }

    fn alive(&self, generation: u64) -> bool {
        let inner = self.lock();
        inner.worker && inner.generation == generation
    }

    fn check_alive(&self, generation: u64) -> Result<(), Failure> {
        if self.alive(generation) {
            Ok(())
        } else {
            Err(Failure::Stopped)
        }
    }

    fn sleep(&self, generation: u64, millis: u64) {
        let inner = self.lock();
        let _unused = self.wake.wait_timeout_while(inner, Duration::from_millis(millis), |i| i.generation == generation);
    }

    fn set_status(&self, status: impl Into<String>) {
        self.lock().status = status.into();
    }

    fn run(self: Arc<Self>, generation: u64) {
        let mut since = 0i64;
        let mut last_heartbeat = 0i64;
        while self.alive(generation) {
            match self.step(generation, &mut since, &mut last_heartbeat) {
                Ok(()) => {}
                Err(Failure::Stopped) => return,
                Err(failure) => {
                    if !self.alive(generation) {
                        return;
                    }
                    if let Failure::Status { code, .. } = failure {
                        if code == 401 {
                            self.core.set_session_token(None);
                        }
                        self.set_status(if code >= 500 {
                            format!("The Velo server is down (HTTP {code}) - retrying")
                        } else {
                            format!("Velo server error (HTTP {code})")
                        });
                        self.drop_state();
                        self.publish(Event::of("state"));
                        self.sleep(generation, if code >= 500 { 15_000 } else { 5_000 });
                    } else {
                        if let Failure::Network(e) = &failure {
                            connectivity::report_failure(e);
                        }
                        self.set_status("Can't reach the Velo server - retrying");
                        log::info(format!("Velo social: {failure}"));
                        self.drop_state();
                        self.publish(Event::of("state"));
                        self.sleep(generation, 15_000);
                    }
                    since = 0;
                }
            }
        }
    }

    /// One turn of the Java loop.
    fn step(self: &Arc<Self>, generation: u64, since: &mut i64, last_heartbeat: &mut i64) -> Result<(), Failure> {
        if self.core.base_url().is_none() {
            self.set_status("Velo Network is disabled in network.json");
            self.sleep(generation, 10_000);
            return Ok(());
        }
        if self.core.session_token().is_none() {
            self.set_status("Connecting...");
            self.authenticate(generation)?;
            *since = 0;
            self.set_status("Connected");
            connectivity::report_success();
            // The website or the staff panel may have asked for a sign-in code while the launcher was closed.
            self.fetch_web_code();
            self.fetch_staff_code();
            self.store.refresh_plus_in_background();
            self.publish(Event::of("connected"));
        }
        let idle_now = self.is_window_idle();
        let idle_sent = self.lock().last_idle_sent;
        if now_millis() - *last_heartbeat > 30_000 || idle_now != idle_sent {
            let body = object([("sessionToken", json!(self.core.session_token())), ("idle", idle_now.into())]);
            let beat = self.post_json("/v1/heartbeat", &body, None)?;
            self.check_alive(generation)?;
            if let Some(og) = beat.get("ogEligible") {
                let og = json::as_bool(og).ok_or_else(|| bad("ogEligible"))?;
                badges::og_set_eligible(&self.core.env, og);
                let thanked = badges::og_thanked(&self.core.env);
                if og && !thanked {
                    self.publish(Event::of("og_badge"));
                }
            }
            if let Some(creator) = beat.get("creatorEligible") {
                let creator = json::as_bool(creator).ok_or_else(|| bad("creatorEligible"))?;
                badges::creator_set_eligible(&self.core.env, creator);
            }
            if let Some(level) = beat.get("staffBadge") {
                badges::staff_set_level(&self.core.env, level.as_str());
            }
            if let Some(list) = beat.get("partnerBadges").and_then(|v| v.as_array()) {
                let list: Vec<&str> = list.iter().filter_map(|v| v.as_str()).collect();
                badges::partner_set_eligible(&self.core.env, &list);
            }
            self.lock().last_idle_sent = idle_now;
            *last_heartbeat = now_millis();
        }
        if self.lock().state.is_none() || *since == 0 {
            self.reload_state(generation)?;
            *since = self.lock().state.as_ref().map_or(0, |s| s.seq);
            self.publish(Event::of("state"));
        }
        let result = self.get_json(&format!("/v1/social/poll?since={since}"), 40)?;
        self.check_alive(generation)?;
        if json::bool_of(&result, "reset") {
            *since = 0;
            return Ok(());
        }
        *since = json::long_of(&result, "seq").ok_or_else(|| bad("seq"))?;
        let mut reload = false;
        for event in result.get("events").and_then(Value::as_array).ok_or_else(|| bad("events"))? {
            reload |= self.handle_event(event)?;
        }
        if reload {
            self.reload_state(generation)?;
            self.publish(Event::of("state"));
        }
        Ok(())
    }

    fn authenticate(self: &Arc<Self>, generation: u64) -> Result<(), Failure> {
        let current = self.lock().session.clone();
        let mut current = current.ok_or_else(|| Failure::Other("not signed in".into()))?;
        // Launchers stay open for days: the 24 h Minecraft token runs out.
        if current.is_access_token_expired() {
            current = self.refresh_token(&current)?;
        }
        match self.authenticate_with(generation, &current) {
            Err(Failure::Status { code: 401 | 403, .. }) => {
                // Mojang refused a token that looked valid: one fresh token, one retry.
                let fresh = self.refresh_token(&current)?;
                self.authenticate_with(generation, &fresh)
            }
            other => other,
        }
    }

    fn refresh_token(&self, current: &MinecraftSession) -> Result<MinecraftSession, Failure> {
        let refresher = self.refresher.lock().unwrap_or_else(|e| e.into_inner()).clone();
        let Some(fresh) = refresher.and_then(|r| r(current)) else {
            self.set_status("Your sign-in expired - sign in again");
            return Err(Failure::Other("access token expired".into()));
        };
        let mut inner = self.lock();
        if inner.session.as_ref().is_some_and(|s| s.uuid == fresh.uuid) {
            inner.session = Some(fresh.clone());
        }
        Ok(fresh)
    }

    fn authenticate_with(&self, generation: u64, current: &MinecraftSession) -> Result<(), Failure> {
        let uuid = current.uuid.replace('-', "").to_lowercase();
        let challenge = object([("uuid", uuid.clone().into()), ("username", current.username.clone().into()), ("kind", "launcher".into())]);
        let answer = self.post_json("/v1/session/challenge", &challenge, None)?;
        let server_id = json::str_of(&answer, "serverId").ok_or_else(|| bad("serverId"))?;
        self.check_alive(generation)?;

        // The access token only ever goes to Mojang.
        let join = object([
            ("accessToken", json!(current.minecraft_access_token)),
            ("selectedProfile", uuid.clone().into()),
            ("serverId", server_id.clone().into()),
        ]);
        let joined = self.client.send(
            Request::post("https://sessionserver.mojang.com/session/minecraft/join", Body::Bytes(compact(&join).into_bytes()))
                .header("Content-Type", "application/json")
                .timeout_secs(15),
        )?;
        if joined.status / 100 != 2 {
            return Err(Failure::Status { code: joined.status, body: "Mojang rejected the sign-in".into() });
        }
        let _ = joined.bytes();

        let verify = object([("uuid", uuid.into()), ("serverId", server_id.into()), ("kind", "launcher".into())]);
        let answer = self.post_json("/v1/session/verify", &verify, None)?;
        let token = json::str_of(&answer, "sessionToken").ok_or_else(|| bad("sessionToken"))?;
        self.check_alive(generation)?;
        self.core.set_session_token(Some(token));
        Ok(())
    }

    /// velo-client.com asked for a sign-in code: publishes a `web_code` event whose `from_name` is the code.
    fn fetch_web_code(self: &Arc<Self>) {
        self.fetch_code("/v1/web/pending", "web_code", "velo-web-code", "Velo website code");
    }

    /// staff.velo-client.com asked for a first sign-in code (`staff_code`).
    fn fetch_staff_code(self: &Arc<Self>) {
        self.fetch_code("/v1/staffpanel/pending", "staff_code", "velo-staff-code", "Velo staff panel code");
    }

    fn fetch_code(self: &Arc<Self>, path: &'static str, kind: &'static str, thread: &str, label: &'static str) {
        let this = Arc::clone(self);
        let _ = std::thread::Builder::new().name(thread.into()).spawn(move || match this.get_json(path, 10) {
            Ok(result) => {
                if let Some(code) = result.get("code").filter(|c| !c.is_null()).and_then(json::as_string) {
                    this.publish(Event { from_name: Some(code), ..Event::of(kind) });
                }
            }
            Err(e) => log::info(format!("{label}: {e}")),
        });
    }

    /// `{team, enrolled, signedIn, lastSignInAt, lastSignInIp, methods, url}`; None when not connected. Blocking.
    pub fn staff_panel_status(&self) -> Option<Value> {
        self.core.session_token()?;
        self.get_json("/v1/staffpanel/launcher-status", 10).map_err(|e| log::info(format!("Velo staff panel status: {e}"))).ok()
    }

    /// Signs out of the staff panel everywhere and wipes its sign-in. Blocking.
    pub fn staff_panel_sign_out(&self) -> Result<(), String> {
        let token = self.core.session_token().ok_or("Not connected to the Velo Network yet")?;
        self.post_json("/v1/staffpanel/launcher-signout", &json!({}), Some(&token)).map(|_| ()).map_err(|e| match e {
            Failure::Status { body, .. } => body,
            other => other.to_string(),
        })
    }

    fn handle_event(self: &Arc<Self>, event: &Value) -> Result<bool, Failure> {
        let kind = json::str_of(event, "type").ok_or_else(|| bad("event type"))?;
        let data = event.get("data").cloned().unwrap_or(Value::Null);
        Ok(match kind.as_str() {
            "web_code" => {
                self.fetch_web_code();
                false
            }
            "staff_code" => {
                self.fetch_staff_code();
                false
            }
            "message" => {
                let message: Message = data.get("message").and_then(|m| json::from_value(m).ok()).ok_or_else(|| bad("message"))?;
                let from_name = json::str_of(&data, "fromName").unwrap_or_else(|| message.from.clone());
                let other = {
                    let mut inner = self.lock();
                    let me = inner.state.as_ref().and_then(|s| s.me.as_ref()).map(|m| m.uuid.clone()).unwrap_or_default();
                    let other = if message.from == me { message.to.clone() } else { message.from.clone() };
                    let list = inner.conversations.entry(other.clone()).or_default();
                    if !list.iter().any(|m| m.id == message.id) {
                        list.push(message.clone());
                    }
                    other
                };
                let friend = self.friend(&other);
                self.publish(Event { friend, message: Some(message), from_name: Some(from_name), ..Event::of("message") });
                true
            }
            "friend_request" => {
                self.publish(Event { request: json::from_value(&data).ok(), ..Event::of(&kind) });
                true
            }
            "friend_online" | "presence" | "friend_added" => {
                self.publish(Event { friend: json::from_value(&data).ok(), ..Event::of(&kind) });
                true
            }
            // a popup for the game; nothing to refresh in the launcher
            "party_follow" => false,
            "party" | "party_invite" | "party_chat" | "party_launch" | "party_ping" | "party_waypoint" | "party_emote" => {
                self.on_party_event(&kind, if data.is_object() { data } else { json!({}) });
                false
            }
            _ => true,
        })
    }

    // ---- Party ----

    /// The party you're in (`id, leader, members, invited, chat, sync, launch`), or None.
    pub fn party(&self) -> Option<Value> {
        self.lock().party.clone()
    }

    /// `GET /v1/voice/party`: `{speaking: [uuid], states: {uuid: voiceState}}` for your party right now (party voice
    /// chat). Polled while the party page is open and someone is in voice; None when off, signed out or in the demo.
    pub fn voice_party(&self) -> Option<Value> {
        if self.is_demo() {
            return None;
        }
        self.get_json("/v1/voice/party", 4).ok()
    }

    /// `POST /v1/voice/join {key, kind, flags}` (the voice key exchange, over HTTPS with the session): the answer
    /// (`session, key, host, port, keepalive, timeout`), or `(HTTP status or 0, message)`.
    pub fn voice_join(&self, body: &Value) -> Result<Value, (u16, String)> {
        if self.is_demo() {
            return Err((0, "Voice chat isn't available in the demo".into()));
        }
        let token = self.core.session_token().ok_or((0, "Not connected to the Velo server".to_string()))?;
        self.post_json("/v1/voice/join", body, Some(&token)).map_err(|e| match &e {
            Failure::Status { code, .. } => (*code, error_text(&e)),
            _ => (0, error_text(&e)),
        })
    }

    /// `POST /v1/voice/leave {kind}`: you left party voice from here.
    pub fn voice_leave(&self, kind: &str) {
        let _ = self.action("/v1/voice/leave", object([("kind", kind.into())]));
    }

    pub fn party_invites(&self) -> Vec<Value> {
        self.lock().party_invites.clone()
    }

    pub fn my_uuid(&self) -> Option<String> {
        self.lock().state.as_ref()?.me.as_ref().map(|m| m.uuid.clone())
    }

    pub fn is_party_leader(&self) -> bool {
        match (self.party(), self.my_uuid()) {
            (Some(party), Some(me)) => json::str_of(&party, "leader").as_deref() == Some(me.as_str()),
            _ => false,
        }
    }

    fn reload_party(&self) {
        // an older server without parties: the feature just stays empty
        if let Ok(state) = self.get_json("/v1/party/state", 15) {
            self.apply_party_state(&state);
        }
    }

    fn apply_party_state(&self, state: &Value) {
        let mut inner = self.lock();
        inner.party = state.get("party").filter(|p| p.is_object()).cloned();
        if let Some(invites) = state.get("invites").and_then(Value::as_array) {
            inner.party_invites = invites.iter().filter(|i| i.is_object()).cloned().collect();
        }
    }

    fn on_party_event(self: &Arc<Self>, kind: &str, data: Value) {
        {
            let mut inner = self.lock();
            match kind {
                "party" => {
                    inner.party = data.get("party").filter(|p| p.is_object()).cloned();
                    if let Some(id) = inner.party.as_ref().and_then(|p| json::str_of(p, "id")) {
                        inner.party_invites.retain(|i| json::str_of(i, "party").as_deref() != Some(id.as_str()));
                    }
                }
                "party_invite" => {
                    let id = json::str_of(&data, "party");
                    inner.party_invites.retain(|i| json::str_of(i, "party") != id);
                    inner.party_invites.push(data.clone());
                }
                "party_chat" => {
                    if let Some(chat) = inner.party.as_mut().and_then(|p| p.get_mut("chat")).and_then(Value::as_array_mut) {
                        chat.push(data.clone());
                    }
                }
                _ => {}
            }
        }
        let event = PartyEvent { kind: kind.to_string(), data };
        let this = Arc::clone(self);
        self.core.run_later(move || {
            let listeners: Vec<_> = this.party_listeners.lock().unwrap_or_else(|e| e.into_inner()).clone();
            for (_, listener) in listeners {
                if std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| listener(&event))).is_err() {
                    log::info("Party listener failed");
                }
            }
        });
    }

    // ---- Actions: blocking; None on success, else the message to show. Use `Net::run` from the UI. ----

    fn party_action(self: &Arc<Self>, path: &str, body: Value) -> Option<String> {
        let error = self.action(path, body);
        self.reload_party();
        self.on_party_event("party_refresh", json!({}));
        error
    }

    pub fn party_create(self: &Arc<Self>) -> Option<String> {
        self.party_action("/v1/party/create", json!({}))
    }

    pub fn party_invite(self: &Arc<Self>, target: &str) -> Option<String> {
        self.party_action("/v1/party/invite", object([("target", target.into())]))
    }

    pub fn party_respond(self: &Arc<Self>, party_id: &str, accept: bool) -> Option<String> {
        self.party_action("/v1/party/respond", object([("party", party_id.into()), ("accept", accept.into())]))
    }

    pub fn party_leave(self: &Arc<Self>) -> Option<String> {
        // gone from the screen on the click, not two requests later; back if the server refuses
        let left = self.lock().party.take();
        self.on_party_event("party_refresh", json!({}));
        let error = self.party_action("/v1/party/leave", json!({}));
        if error.is_some() {
            let mut inner = self.lock();
            if inner.party.is_none() {
                inner.party = left;
            }
            drop(inner);
            self.on_party_event("party_refresh", json!({}));
        }
        error
    }

    pub fn party_kick(self: &Arc<Self>, uuid: &str) -> Option<String> {
        self.party_action("/v1/party/kick", uuid_body(uuid))
    }

    pub fn party_transfer(self: &Arc<Self>, uuid: &str) -> Option<String> {
        self.party_action("/v1/party/transfer", uuid_body(uuid))
    }

    pub fn party_chat(&self, text: &str) -> Option<String> {
        self.action("/v1/party/chat", object([("text", text.into())]))
    }

    /// You emoted on Home: your party sees it on theirs.
    pub fn party_emote(&self, emote_id: &str) -> Option<String> {
        self.action("/v1/party/emote", object([("payload", object([("name", emote_id.into())]))]))
    }

    /// Leader: share (or with None, stop sharing) your mod profile.
    pub fn party_sync(self: &Arc<Self>, sync: Option<Value>) -> Option<String> {
        self.party_action("/v1/party/sync", object([("sync", sync.unwrap_or(Value::Null))]))
    }

    /// Leader: tell everyone you're launching (and where to).
    pub fn party_launch(&self, server: Option<&str>, mc_version: &str) -> Option<String> {
        self.action("/v1/party/launch", object([("server", server.unwrap_or("").into()), ("mcVersion", mc_version.into())]))
    }

    fn reload_state(&self, generation: u64) -> Result<(), Failure> {
        self.reload_party();
        let value = self.get_json("/v1/social/state", 15)?;
        let loaded: State = json::from_value(&value).map_err(|e| Failure::Other(e.to_string()))?;
        self.check_alive(generation)?;
        let invisible = loaded.me.as_ref().is_some_and(|m| m.invisible);
        self.lock().state = Some(loaded);
        self.remember_invisible(invisible);
        Ok(())
    }

    /// Mirrors "appear offline" into `config/social.json` - the file the game reads.
    fn remember_invisible(&self, invisible: bool) {
        // only a display cache; the server keeps the real value
        let _ = std::fs::write(self.core.env.config().join("social.json"), format!("{{\n  \"invisible\": {invisible}\n}}\n"));
    }

    fn publish(self: &Arc<Self>, event: Event) {
        let this = Arc::clone(self);
        self.core.run_later(move || {
            let listeners: Vec<_> = this.listeners.lock().unwrap_or_else(|e| e.into_inner()).clone();
            for (_, listener) in listeners {
                if std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| listener(&event))).is_err() {
                    log::info("Velo social listener failed");
                }
            }
        });
    }

    pub fn send_request(&self, target: &str) -> Option<String> {
        self.action("/v1/social/request", object([("target", target.into())]))
    }

    pub fn respond(&self, uuid: &str, accept: bool) -> Option<String> {
        self.action("/v1/social/respond", object([("uuid", uuid.into()), ("accept", accept.into())]))
    }

    pub fn cancel_request(&self, uuid: &str) -> Option<String> {
        self.action("/v1/social/cancel", uuid_body(uuid))
    }

    pub fn unfriend(&self, uuid: &str) -> Option<String> {
        self.action("/v1/social/unfriend", uuid_body(uuid))
    }

    pub fn block(&self, uuid: &str) -> Option<String> {
        self.action("/v1/social/block", object([("target", uuid.into())]))
    }

    pub fn unblock(&self, uuid: &str) -> Option<String> {
        self.action("/v1/social/unblock", uuid_body(uuid))
    }

    pub fn set_invisible(&self, invisible: bool) -> Option<String> {
        self.remember_invisible(invisible);
        self.action("/v1/social/status", object([("invisible", invisible.into())]))
    }

    pub fn send_message(&self, to: &str, text: &str) -> Option<String> {
        self.action("/v1/social/message", object([("to", to.into()), ("text", text.into())]))
    }

    pub fn mark_read(&self, uuid: &str) -> Option<String> {
        self.action("/v1/social/read", uuid_body(uuid))
    }

    pub fn load_conversation(&self, uuid: &str) -> Option<String> {
        if self.is_demo() {
            return None;
        }
        let loaded = self.get_json(&format!("/v1/social/messages?with={}", encode(uuid)), 15).and_then(|result| {
            let list = result.get("messages").and_then(Value::as_array).ok_or_else(|| bad("messages"))?;
            list.iter().map(|m| json::from_value::<Message>(m).map_err(|e| Failure::Other(e.to_string()))).collect::<Result<Vec<_>, _>>()
        });
        match loaded {
            Ok(messages) => {
                self.lock().conversations.insert(uuid.to_string(), messages);
                None
            }
            Err(e) => Some(error_text(&e)),
        }
    }

    fn action(&self, path: &str, body: Value) -> Option<String> {
        if self.is_demo() {
            return None;
        }
        let Some(token) = self.core.session_token() else {
            return Some("Not connected to the Velo server".into());
        };
        self.post_json(path, &body, Some(&token)).err().map(|e| error_text(&e))
    }

    fn url(&self, path: &str) -> Result<String, Failure> {
        let base = self.core.base_url().ok_or_else(|| Failure::Other("The Velo server is turned off".into()))?;
        Ok(format!("{base}{path}"))
    }

    fn get_json(&self, path: &str, timeout: u64) -> Result<Value, Failure> {
        // Java concatenates a missing token as "null"
        let token = self.core.session_token().unwrap_or_else(|| "null".into());
        let request = Request::get(self.url(path)?)
            .header("Authorization", format!("Bearer {token}"))
            .header("Accept", "application/json")
            .timeout_secs(timeout);
        self.send(request)
    }

    fn post_json(&self, path: &str, body: &Value, bearer: Option<&str>) -> Result<Value, Failure> {
        let mut request = Request::post(self.url(path)?, Body::Bytes(compact(body).into_bytes()))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .timeout_secs(15);
        if let Some(token) = bearer {
            request = request.header("Authorization", format!("Bearer {token}"));
        }
        self.send(request)
    }

    fn send(&self, request: Request) -> Result<Value, Failure> {
        let response = self.client.send(request)?;
        let status = response.status;
        let body = response.text()?;
        if status / 100 != 2 {
            return Err(Failure::Status { code: status, body });
        }
        match serde_json::from_str::<Value>(&body) {
            Ok(v) if v.is_object() => Ok(v),
            _ => Err(bad("not a JSON object")),
        }
    }

    /// `config/launcher-settings.json`, for the party behaviour.
    pub(crate) fn settings(&self) -> velo_core::settings::Settings {
        store::load_settings(&velo_core::paths::Layout::new(self.core.env.root.clone()))
    }
}

fn uuid_body(uuid: &str) -> Value {
    object([("uuid", uuid.into())])
}

fn error_text(e: &Failure) -> String {
    if let Failure::Status { code, body } = e {
        // not JSON: an HTML error page from a proxy
        if let Some(error) = serde_json::from_str::<Value>(body).ok().and_then(|v| json::str_of(&v, "error")) {
            return error;
        }
        return if *code >= 500 { "The Velo server is unavailable right now".into() } else { format!("Request failed (HTTP {code})") };
    }
    "Couldn't reach the Velo server".into()
}
