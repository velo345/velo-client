//! `social/StoreApi`: the Velo Coins economy (wallet, store, rewards, Velo+, referrals, owner tools). Calls block.

use super::demo;
use crate::core::Core;
use crate::http::{Body, Client, Redirect, Request};
use crate::json::{self, compact, object};
use serde_json::{json, Value};
use std::collections::{HashMap, HashSet};
use std::fmt;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, MutexGuard};
use std::time::Duration;
use velo_core::data::{velo_paths, wings};
use velo_core::modrinth::encode;

/// A failed request, with the server's own message (shown to the player as is).
#[derive(Clone, Debug)]
pub struct StoreError {
    pub status: i32,
    pub message: String,
}

impl StoreError {
    fn new(status: i32, message: impl Into<String>) -> Self {
        Self { status, message: message.into() }
    }

    fn unreachable() -> Self {
        Self::new(0, "Couldn't reach the Velo server")
    }
}

impl fmt::Display for StoreError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.message)
    }
}

impl std::error::Error for StoreError {}

pub type Answer = Result<Value, StoreError>;
type Listener = Arc<dyn Fn() + Send + Sync>;

#[derive(Default)]
struct Cache {
    balance: Option<i32>,
    owned: HashSet<String>,
    wallet_loaded: bool,
    owner: bool,
    welcome_gift: bool,
    welcome_gift_until: i64,
    prices: HashMap<String, i32>,
    full_prices: HashMap<String, i32>,
    rarities: HashMap<String, String>,
    last_catalog: Option<Value>,
    plus_member: bool,
}

#[derive(Default)]
struct Wishlist {
    loaded: bool,
    items: Vec<String>,
    /// The table size Java's concurrent set would have: it decides the order the file is written in.
    table: usize,
}

pub struct StoreApi {
    core: Arc<Core>,
    client: Client,
    cache: Mutex<Cache>,
    wishlist: Mutex<Wishlist>,
    wallet_listeners: Mutex<Vec<Listener>>,
    plus_listeners: Mutex<Vec<Listener>>,
    plus_refreshing: AtomicBool,
}

fn run_all(listeners: &Mutex<Vec<Listener>>) {
    let all: Vec<Listener> = listeners.lock().unwrap_or_else(|e| e.into_inner()).clone();
    for listener in all {
        listener();
    }
}

impl StoreApi {
    pub fn new(core: Arc<Core>) -> Arc<StoreApi> {
        let store = StoreApi {
            core,
            client: Client::secs(10, Redirect::Never),
            cache: Mutex::default(),
            wishlist: Mutex::default(),
            wallet_listeners: Mutex::default(),
            plus_listeners: Mutex::default(),
            plus_refreshing: AtomicBool::new(false),
        };
        let member = store.plus_flag().exists();
        store.cache().plus_member = member;
        Arc::new(store)
    }

    fn cache(&self) -> MutexGuard<'_, Cache> {
        self.cache.lock().unwrap_or_else(|e| e.into_inner())
    }

    fn demo_mode(&self) -> bool {
        self.core.props.launcher_tour && !self.core.props.flow_real_store
    }

    /// True once the wallet (what you own) came from the server this run.
    pub fn wallet_loaded(&self) -> bool {
        self.cache().wallet_loaded
    }

    /// -1 until known.
    pub fn balance(&self) -> i32 {
        self.cache().balance.unwrap_or(-1)
    }

    /// Runs `listener` (on whatever thread fetched it) whenever the balance or owned items change.
    pub fn on_wallet_changed(&self, listener: impl Fn() + Send + Sync + 'static) {
        self.wallet_listeners.lock().unwrap_or_else(|e| e.into_inner()).push(Arc::new(listener));
    }

    fn fire_wallet(&self) {
        run_all(&self.wallet_listeners);
    }

    /// Another account is signed in: forget everything the last one owned.
    pub fn reset_for_account(&self) {
        {
            let mut c = self.cache();
            c.balance = None;
            c.owned.clear();
            c.wallet_loaded = false;
            c.owner = false;
            c.welcome_gift = false;
            c.welcome_gift_until = 0;
        }
        {
            let mut w = self.wishlist.lock().unwrap_or_else(|e| e.into_inner());
            w.items.clear();
            w.loaded = false;
        }
        self.fire_wallet();
        let member = self.plus_flag().exists();
        let changed = std::mem::replace(&mut self.cache().plus_member, member) != member;
        if changed {
            run_all(&self.plus_listeners);
        }
    }

    pub fn owns(&self, item_id: &str) -> bool {
        self.cache().owned.contains(item_id)
    }

    pub fn owned(&self) -> HashSet<String> {
        self.cache().owned.clone()
    }

    pub fn is_owner(&self) -> bool {
        self.cache().owner
    }

    pub fn connected(&self) -> bool {
        self.demo_mode() || self.core.session_token().is_some() && self.core.base_url().is_some()
    }

    pub fn catalog(&self) -> Answer {
        let mut catalog = self.get("/v1/store/catalog")?;
        if self.demo_mode() && self.core.props.tour_sale {
            // Tour only: a running 50% sale.
            let now = crate::auth::session::now_millis();
            catalog["sale"] = json!({"id": "tour_sale", "name": "Black Friday", "percent": 50, "active": true, "coins": true, "plus": true,
                "from": now - 3_600_000, "until": now + 4 * 86_400_000});
            if let Some(packs) = catalog.get_mut("coinPacks").and_then(Value::as_array_mut) {
                for pack in packs {
                    let full = pack.get("price").and_then(json::as_double).unwrap_or(0.0);
                    pack["fullPrice"] = json!(full);
                    pack["price"] = json!((full * 50.0 + 0.5).floor() / 100.0);
                }
            }
            catalog["plus"] = json!({"price": 5.0, "fullPrice": 9.99, "yearlyPrice": 50.0, "fullYearlyPrice": 99.99,
                "monthlyCoins": 2000, "periodDays": 30, "trialDays": 7});
        }
        let mut cache = self.cache();
        if let Some(items) = catalog.get("items").and_then(Value::as_array) {
            let (mut prices, mut full, mut tiers) = (HashMap::new(), HashMap::new(), HashMap::new());
            for item in items {
                if item.get("id").is_none() || item.get("price").is_none() {
                    continue;
                }
                let (Some(id), Some(price)) = (json::str_of(item, "id"), item.get("price").and_then(json::as_int)) else { continue };
                prices.insert(id.clone(), price);
                if let Some(p) = item.get("fullPrice").and_then(json::as_int) {
                    full.insert(id.clone(), p);
                }
                if let Some(r) = json::str_of(item, "rarity") {
                    tiers.insert(id, r);
                }
            }
            cache.prices = prices;
            cache.full_prices = full;
            cache.rarities = tiers;
        }
        cache.last_catalog = Some(catalog.clone());
        Ok(catalog)
    }

    /// The regular price while an item is discounted (daily deal).
    pub fn full_price(&self, item_id: &str) -> Option<i32> {
        self.cache().full_prices.get(item_id).copied()
    }

    /// The rarity the server set ("rare", "epic", ...).
    pub fn rarity(&self, item_id: &str) -> Option<String> {
        self.cache().rarities.get(item_id).cloned()
    }

    /// The last catalog fetched this run.
    pub fn cached_catalog(&self) -> Option<Value> {
        self.cache().last_catalog.clone()
    }

    /// The server's price (after `catalog` ran), else `fallback`.
    pub fn price(&self, item_id: &str, fallback: i32) -> i32 {
        self.cache().prices.get(item_id).copied().unwrap_or(fallback)
    }

    pub fn wallet(&self) -> Answer {
        let wallet = self.get("/v1/store/wallet")?;
        self.apply_wallet(wallet)
    }

    /// Buys `item_id` - or, while the account still has its 1.0 welcome gift, takes a single item as that.
    pub fn buy(&self, item_id: &str) -> Answer {
        let gift = self.welcome_gift() && !item_id.starts_with("bundle:");
        let path = if gift { "/v1/store/welcome-gift" } else { "/v1/store/buy" };
        let wallet = self.post(path, object([("itemId", item_id.into())]))?;
        self.apply_wallet(wallet)
    }

    pub fn welcome_gift(&self) -> bool {
        self.cache().welcome_gift
    }

    pub fn welcome_gift_until(&self) -> i64 {
        self.cache().welcome_gift_until
    }

    /// A coin pack checkout; `code`: a partner code, or None.
    pub fn checkout(&self, pack_id: &str, code: Option<&str>) -> Answer {
        let mut body = object([("packId", pack_id.into())]);
        if let Some(code) = code {
            body["code"] = code.into();
        }
        self.post("/v1/store/checkout", body)
    }

    /// `code, partner, percent`; 404 for an unknown code.
    pub fn partner_code(&self, code: &str) -> Answer {
        self.get(&format!("/v1/store/code?c={}", encode(code)))
    }

    pub fn order(&self, order_id: &str) -> Answer {
        let order = self.get(&format!("/v1/store/order?id={}", encode(order_id)))?;
        let balance = order.get("balance").and_then(json::as_int).ok_or_else(StoreError::unreachable)?;
        self.cache().balance = Some(balance);
        self.fire_wallet();
        Ok(order)
    }

    // ---- Advent calendar ----

    fn advent_query(&self) -> String {
        match self.core.props.advent_day.as_deref().filter(|d| !d.trim().is_empty()) {
            Some(day) => format!("?day={}", encode(day.trim())),
            None => String::new(),
        }
    }

    /// `running, preview, today, openedToday, days[{day, state, reward?}]`.
    pub fn advent(&self) -> Answer {
        if self.demo_mode() {
            return Ok(self.advent_demo(false));
        }
        self.get(&format!("/v1/advent{}", self.advent_query()))
    }

    /// Opens today's door.
    pub fn open_advent(self: &Arc<Self>) -> Answer {
        if self.demo_mode() {
            return Ok(self.advent_demo(true)); // a tour never claims a real reward
        }
        let result = self.post(&format!("/v1/advent/open{}", self.advent_query()), json!({}))?;
        let result = self.track_balance(result);
        if result.get("reward").and_then(|r| json::str_of(r, "type")).as_deref() == Some("plus") {
            self.refresh_plus_in_background();
        }
        Ok(result)
    }

    /// Owners: closes the test calendar's doors again.
    pub fn reset_advent(&self) -> Answer {
        self.post(&format!("/v1/advent/reset{}", self.advent_query()), json!({}))
    }

    fn advent_demo(&self, open: bool) -> Value {
        let today: i32 = self.core.props.advent_day.as_deref().and_then(|d| d.parse().ok()).unwrap_or(21);
        let rewards = [
            r#"{"type":"coins","amount":150,"name":"150 Coins"}"#,
            r#"{"type":"item","id":"wear_santa_hat","itemType":"wear","name":"Santa Hat","amount":1}"#,
            r#"{"type":"plus","amount":3,"name":"3 days of Velo+"}"#,
        ];
        let mut days = Vec::new();
        for day in 1..=24 {
            let mut d = object([("day", day.into())]);
            let opened = day < today && day % 5 != 3 || day == today && open;
            d["state"] = if opened {
                "opened"
            } else if day == today {
                "today"
            } else if day < today {
                "missed"
            } else {
                "locked"
            }
            .into();
            if opened {
                let text = if day == today {
                    r#"{"day":21,"type":"item","id":"cape_silent_night","itemType":"cape","name":"Silent Night","amount":1,"worth":1900}"#
                } else {
                    rewards[day as usize % rewards.len()]
                };
                d["reward"] = serde_json::from_str(text).unwrap_or(Value::Null);
            }
            days.push(d);
        }
        let mut out = object([
            ("running", true.into()),
            ("preview", true.into()),
            ("today", today.into()),
            ("openedToday", open.into()),
        ]);
        let reward = open.then(|| days.get((today - 1) as usize).and_then(|d| d.get("reward")).cloned().unwrap_or(Value::Null));
        out["days"] = Value::Array(days);
        if let Some(reward) = reward {
            out["reward"] = reward;
        }
        out
    }

    pub fn rewards(&self) -> Answer {
        Ok(self.track_balance(self.get("/v1/rewards")?))
    }

    pub fn claim_login(&self) -> Answer {
        Ok(self.track_balance(self.post("/v1/rewards/login", json!({}))?))
    }

    pub fn claim_quest(&self, quest_id: &str) -> Answer {
        Ok(self.track_balance(self.post("/v1/rewards/quest", object([("questId", quest_id.into())]))?))
    }

    pub fn start_ad(&self) -> Result<String, StoreError> {
        let answer = self.post("/v1/rewards/ad", json!({}))?;
        json::str_of(&answer, "url").ok_or_else(StoreError::unreachable)
    }

    pub fn admin_lookup(&self, target: &str) -> Answer {
        self.post("/v1/admin/store/lookup", object([("target", target.into())]))
    }

    pub fn admin_coins(&self, target: &str, amount: i32, note: &str) -> Answer {
        self.post("/v1/admin/store/coins", object([("target", target.into()), ("amount", amount.into()), ("note", note.into())]))
    }

    /// Owner: gives a player every cosmetic that isn't hidden.
    pub fn admin_grant_all(&self, target: &str) -> Answer {
        self.post("/v1/admin/store/grant-all", object([("target", target.into())]))
    }

    pub fn admin_item(&self, target: &str, item_id: &str, grant: bool) -> Answer {
        self.admin_item_or_null(target, Some(item_id), grant)
    }

    /// `adminItem(target, null, grant)`: Gson writes the missing id as `null` (the Owner tools do that with an empty box).
    pub fn admin_item_or_null(&self, target: &str, item_id: Option<&str>, grant: bool) -> Answer {
        self.post("/v1/admin/store/item", object([("target", target.into()), ("itemId", item_id.map_or(Value::Null, Value::from)), ("grant", grant.into())]))
    }

    /// `plus, until, price, currency, monthlyCoins, periodDays, checkoutEnabled`.
    pub fn plus_status(&self) -> Answer {
        let status = self.get("/v1/plus/status")?;
        self.set_plus_member(json::bool_of(&status, "plus"));
        Ok(status)
    }

    fn plus_flag(&self) -> PathBuf {
        let name = match velo_paths::account() {
            Some(account) => format!("plus-member-{account}"),
            None => "plus-member".to_string(),
        };
        self.core.env.root.join("cache").join(name)
    }

    fn set_plus_member(&self, member: bool) {
        if std::mem::replace(&mut self.cache().plus_member, member) == member {
            return;
        }
        let flag = self.plus_flag();
        // only a cache
        let _ = if member {
            flag.parent().map_or(Ok(()), std::fs::create_dir_all).and_then(|_| std::fs::write(&flag, "1"))
        } else {
            std::fs::remove_file(&flag)
        };
        run_all(&self.plus_listeners);
    }

    /// Called (on any thread) when the Velo+ answer changes.
    pub fn on_plus_change(&self, listener: impl Fn() + Send + Sync + 'static) {
        self.plus_listeners.lock().unwrap_or_else(|e| e.into_inner()).push(Arc::new(listener));
    }

    /// Asks the server again in the background (after connecting or switching accounts).
    pub fn refresh_plus_in_background(self: &Arc<Self>) {
        let this = Arc::clone(self);
        self.plus_refreshing.store(true, Ordering::SeqCst);
        let _ = std::thread::Builder::new().name("velo-plus-status".into()).spawn(move || {
            // offline: keep the last answer
            let _ = this.plus_status();
            this.plus_refreshing.store(false, Ordering::SeqCst);
        });
    }

    /// The last known Velo+ answer, kept across starts.
    pub fn is_plus_cached(&self) -> bool {
        self.cache().plus_member
    }

    /// Starts the free Velo+ trial.
    pub fn plus_trial(&self) -> Answer {
        self.post("/v1/plus/trial", json!({}))
    }

    /// Starts the monthly or yearly subscription: `checkoutUrl`.
    pub fn plus_checkout(&self, yearly: bool) -> Answer {
        let body = if yearly { object([("period", "year".into())]) } else { json!({}) };
        self.post("/v1/plus/checkout", body)
    }

    /// A signed proof (`token`) the game checks offline. Never log it.
    pub fn plus_token(&self) -> Answer {
        self.get("/v1/plus/token")
    }

    /// `addons: [{mc, version, sha256, size}]` (members only).
    pub fn plus_addons(&self) -> Answer {
        self.get("/v1/plus/addons")
    }

    /// The Addons jar for a Minecraft version (members only).
    pub fn plus_addon_jar(&self, mc: &str) -> Result<Vec<u8>, StoreError> {
        let request = self.request("GET", &format!("/v1/plus/addons/file?mc={}", encode(mc)))?.timeout(Duration::from_secs(120));
        let response = self.client.send(request).map_err(|_| StoreError::unreachable())?;
        if response.status != 200 {
            let status = response.status;
            return Err(StoreError::new(status.into(), format!("Couldn't download the Addons (HTTP {status})")));
        }
        response.bytes().map_err(|_| StoreError::unreachable())
    }

    /// Reports a player's chat (`context` "dm" or "party").
    pub fn report_player(&self, target: &str, category: &str, reason: &str, context: &str, include_history: bool) -> Answer {
        self.post(
            "/v1/social/report",
            object([
                ("target", target.into()),
                ("category", category.into()),
                ("reason", reason.into()),
                ("context", context.into()),
                ("includeHistory", include_history.into()),
            ]),
        )
    }

    /// Admins: open (or all) player reports.
    pub fn staff_reports(&self, status: &str) -> Answer {
        self.get(&format!("/v1/staff/reports?status={status}"))
    }

    /// Admins: closes a report, optionally banning the player from services for `days` (0 = for good).
    pub fn staff_resolve(&self, id: &str, ban: bool, days: i32) -> Answer {
        let mut body = object([("id", id.into()), ("status", if ban { "actioned" } else { "dismissed" }.into())]);
        if ban {
            body["ban"] = object([("services", json!(["friends", "parties"])), ("days", days.into()), ("reason", "Reported chat".into())]);
        }
        self.post("/v1/staff/reports/resolve", body)
    }

    /// Owner: `days` of Velo+ (more than 0) or ends it (0).
    pub fn admin_plus(&self, target: &str, days: i32) -> Answer {
        self.post("/v1/admin/store/plus", object([("target", target.into()), ("days", days.into())]))
    }

    pub fn admin_plus_forever(&self, target: &str) -> Answer {
        self.post("/v1/admin/store/plus", object([("target", target.into()), ("forever", true.into())]))
    }

    // ---- Discover ----

    /// `worlds: [{id, name, description, hostName, version, guests, maxPlayers, ask}]`.
    pub fn public_worlds(&self) -> Answer {
        self.get("/v1/worlds/public")
    }

    pub fn joinable_worlds(&self) -> Answer {
        self.get("/v1/worlds/joinable")
    }

    pub fn ask_world(&self, world: &str) -> Answer {
        self.post("/v1/worlds/ask", object([("world", world.into())]))
    }

    pub fn report_world(&self, world_id: &str, category: &str) -> Result<(), StoreError> {
        self.post("/v1/worlds/report", object([("world", world_id.into()), ("category", category.into()), ("reason", "".into())])).map(|_| ())
    }

    /// `partners: [{id, name, address, description, versions, accent}]`.
    pub fn partners(&self) -> Answer {
        self.get("/v1/partners")
    }

    pub fn admin_partners(&self) -> Answer {
        self.get("/v1/admin/partners")
    }

    pub fn save_admin_partners(&self, partners: Value) -> Answer {
        self.post("/v1/admin/partners", object([("partners", partners)]))
    }

    pub fn admin_addons(&self, target: &str, granted: bool) -> Answer {
        self.post("/v1/admin/store/addons", object([("target", target.into()), ("granted", granted.into())]))
    }

    /// `online` and `today`.
    pub fn live_stats(&self) -> Answer {
        self.get("/v1/stats/live")
    }

    /// `linked, discordName, inviteUrl`.
    pub fn discord_status(&self) -> Answer {
        self.get("/v1/discord/status")
    }

    /// `code, expiresInSeconds, inviteUrl`.
    pub fn discord_code(&self) -> Answer {
        self.post("/v1/discord/code", json!({}))
    }

    pub fn admin_cosmetics(&self) -> Answer {
        self.get("/v1/admin/cosmetics")
    }

    /// Changes only the fields in `item` (plus its id); `clear_window` drops its time window.
    pub fn admin_update_cosmetic(&self, item: Value, clear_window: bool) -> Answer {
        self.post("/v1/admin/cosmetics/item", object([("item", item), ("clearWindow", clear_window.into())]))
    }

    pub fn admin_collection(&self, collection: Value) -> Answer {
        self.post("/v1/admin/cosmetics/collection", collection)
    }

    pub fn admin_bundle(&self, bundle: Value) -> Answer {
        self.post("/v1/admin/cosmetics/bundle", bundle)
    }

    pub fn admin_delete_bundle(&self, id: &str) -> Answer {
        self.post("/v1/admin/cosmetics/bundle/delete", object([("id", id.into())]))
    }

    pub fn referral(&self) -> Answer {
        self.get("/v1/referral")
    }

    /// Enters a friend's code (or name).
    pub fn redeem_referral(&self, code: &str) -> Answer {
        if self.demo_mode() {
            return Err(StoreError::new(404, "No player has that code"));
        }
        self.post("/v1/referral/redeem", object([("code", code.into())]))
    }

    fn pending_referral_file(&self) -> PathBuf {
        self.core.env.config().join("pending-referral.txt")
    }

    /// Keeps a code entered before signing in, to redeem once the server knows who you are.
    pub fn save_pending_referral(&self, code: &str) {
        let file = self.pending_referral_file();
        // best effort: the Invite page still takes the code later
        let _ = std::fs::create_dir_all(self.core.env.config()).and_then(|_| std::fs::write(file, code.trim_matches(|c: char| c <= ' ')));
    }

    /// Blocking. None when there was nothing to do or it worked, else the server's reason.
    pub fn redeem_pending_referral(&self) -> Option<String> {
        let file = self.pending_referral_file();
        if !file.exists() || !self.connected() {
            return None;
        }
        let code = std::fs::read_to_string(&file).ok()?;
        let code = code.trim_matches(|c: char| c <= ' ');
        if !code.is_empty() {
            if let Err(e) = self.redeem_referral(code) {
                if e.status != 0 && e.status != 401 && e.status / 100 != 5 {
                    let _ = std::fs::remove_file(&file);
                }
                return Some(e.message);
            }
        }
        let _ = std::fs::remove_file(&file);
        None
    }

    /// Buys `item_id` for another player.
    pub fn gift(&self, item_id: &str, to_username: &str, note: Option<&str>) -> Answer {
        let body = object([("itemId", item_id.into()), ("to", to_username.into()), ("note", note.unwrap_or("").into())]);
        Ok(self.track_balance(self.post("/v1/store/gift", body)?))
    }

    // ---- Wishlist ----

    pub fn wishlist(&self) -> Vec<String> {
        self.loaded_wishlist().items.clone()
    }

    pub fn wishlisted(&self, item_id: &str) -> bool {
        self.loaded_wishlist().items.iter().any(|i| i == item_id)
    }

    /// Saves locally at once, tells the server in the background; returns whether the item is on the list now.
    pub fn toggle_wishlist(self: &Arc<Self>, item_id: &str) -> bool {
        let on = {
            let mut list = self.loaded_wishlist();
            let on = match list.items.iter().position(|i| i == item_id) {
                Some(i) => {
                    list.items.remove(i);
                    false
                }
                None => {
                    add(&mut list, item_id.to_string());
                    true
                }
            };
            self.save_wishlist(&list);
            on
        };
        let (this, id) = (Arc::clone(self), item_id.to_string());
        std::thread::spawn(move || {
            // an older server: the local list is enough
            let _ = this.post("/v1/store/wishlist", object([("itemId", id.into()), ("on", on.into())]));
        });
        on
    }

    fn loaded_wishlist(&self) -> MutexGuard<'_, Wishlist> {
        let mut list = self.wishlist.lock().unwrap_or_else(|e| e.into_inner());
        if !list.loaded {
            list.loaded = true;
            // unreadable: start empty
            if let Ok(text) = std::fs::read_to_string(velo_paths::account_config(&self.core.env, "wishlist.json")) {
                if let Ok(Value::Array(items)) = serde_json::from_str(&text) {
                    for item in items.iter().filter_map(json::as_string) {
                        if !list.items.contains(&item) {
                            add(&mut list, item);
                        }
                    }
                }
            }
        }
        list
    }

    fn save_wishlist(&self, list: &Wishlist) {
        let table = list.table.max(16);
        let mut ordered = list.items.clone();
        ordered.sort_by_key(|item| {
            let hash = item.encode_utf16().fold(0i32, |h, c| h.wrapping_mul(31).wrapping_add(i32::from(c))) as u32;
            (hash ^ (hash >> 16)) as usize & (table - 1)
        });
        // not fatal
        let _ = std::fs::write(velo_paths::account_config(&self.core.env, "wishlist.json"), compact(&json!(ordered)));
    }

    /// A 6-digit code for velo-client.com (`code, expiresInSeconds`). Never log it.
    pub fn web_code(&self) -> Answer {
        self.post("/v1/web/code", json!({}))
    }

    /// Which collection the store features (None / blank = the newest).
    pub fn admin_featured(&self, collection_id: Option<&str>) -> Result<(), StoreError> {
        self.post("/v1/admin/cosmetics/featured", object([("collection", json!(collection_id))])).map(|_| ())
    }

    fn apply_wallet(&self, wallet: Value) -> Answer {
        let balance = wallet.get("balance").and_then(json::as_int).ok_or_else(StoreError::unreachable)?;
        let owned = wallet.get("owned").and_then(Value::as_array).ok_or_else(StoreError::unreachable)?;
        {
            let mut c = self.cache();
            c.balance = Some(balance);
            c.owner = json::bool_of(&wallet, "owner") && !self.core.props.tour_not_owner;
            c.welcome_gift = json::bool_of(&wallet, "welcomeGift");
            c.welcome_gift_until = json::long_of(&wallet, "welcomeGiftUntil").unwrap_or(0);
            c.owned = owned.iter().filter_map(json::as_string).collect();
            c.wallet_loaded = true;
        }
        self.fire_wallet();
        Ok(wallet)
    }

    fn track_balance(&self, answer: Value) -> Value {
        if let Some(balance) = answer.get("balance").and_then(json::as_int) {
            self.cache().balance = Some(balance);
            self.fire_wallet();
        }
        answer
    }

    // ---- HTTP ----

    fn demo(&self, path: &str) -> Value {
        let text = match path {
            "/v1/store/catalog" => demo::CATALOG.to_string(),
            "/v1/referral" => demo::REFERRAL.to_string(),
            "/v1/admin/cosmetics" => return self.admin_demo(),
            "/v1/plus/status" => demo::PLUS_STATUS.to_string(),
            "/v1/store/wallet" => demo::WALLET.to_string(),
            _ => demo::REWARDS.to_string(),
        };
        let mut value: Value = serde_json::from_str(&text).unwrap_or(Value::Null);
        if path == "/v1/store/wallet" {
            if let Some(owned) = value.get_mut("owned").and_then(Value::as_array_mut) {
                owned.extend(self.core.props.tour_owned.iter().map(|id| Value::from(id.as_str())));
            }
        }
        value
    }

    /// Tour only owner data: the bundled wings with mixed statuses and one bundle.
    fn admin_demo(&self) -> Value {
        let collections: Vec<Value> = wings::collections(&self.core.env)
            .into_iter()
            .map(|c| {
                object([("id", c.id.into()), ("name", c.name.into()), ("tag", c.tag.into()), ("description", c.description.into())])
            })
            .collect();
        let wings = wings::all(&self.core.env);
        let statuses = ["released", "released", "testing", "released", "hidden"];
        let mut items = Vec::new();
        let mut bundle_items = Vec::new();
        for (i, w) in wings.iter().enumerate() {
            if bundle_items.len() < 3 && i % statuses.len() < 2 {
                bundle_items.push(Value::from(w.item_id()));
            }
            items.push(object([
                ("id", w.item_id().into()),
                ("name", w.name.clone().into()),
                ("price", w.price.into()),
                ("status", statuses[i % statuses.len()].into()),
                ("accent", w.accent.clone().into()),
            ]));
        }
        let bundle = object([
            ("id", "starter".into()),
            ("name", "Starter Pack".into()),
            ("description", "Three favourites for new players".into()),
            ("items", Value::Array(bundle_items)),
            ("price", 4800.into()),
            ("active", true.into()),
        ]);
        object([
            ("featured", "".into()),
            ("collections", Value::Array(collections)),
            ("items", Value::Array(items)),
            ("bundles", Value::Array(vec![bundle])),
        ])
    }

    fn get(&self, path: &str) -> Answer {
        if self.demo_mode() {
            if path.starts_with("/v1/admin/") {
                if let Some(admin) = &self.core.props.admin_token {
                    // Dev only tour against a test server: real owner data.
                    return self.send(self.request("GET", path)?.header("X-Velo-Admin-Token", admin.clone()));
                }
            }
            if path != "/v1/partners" {
                return Ok(self.demo(path));
            }
        }
        self.send(self.request("GET", path)?)
    }

    fn post(&self, path: &str, body: Value) -> Answer {
        self.send(self.request("POST", path)?.json(&body))
    }

    fn request(&self, method: &'static str, path: &str) -> Result<Request, StoreError> {
        let base = self.core.base_url().ok_or_else(|| StoreError::new(0, "The Velo server is turned off in the launcher settings"))?;
        let mut request = Request { method, url: format!("{base}{path}"), headers: Vec::new(), body: Body::None, timeout: None }
            .header("Accept", "application/json")
            .timeout_secs(20);
        if let Some(token) = self.core.session_token() {
            request = request.header("Authorization", format!("Bearer {token}"));
        }
        Ok(request)
    }

    fn send(&self, request: Request) -> Answer {
        let response = self.client.send(request).map_err(|_| StoreError::unreachable())?;
        let status = response.status;
        let body = response.text().map_err(|_| StoreError::unreachable())?;
        let parsed = serde_json::from_str::<Value>(&body).ok().filter(Value::is_object);
        if status / 100 != 2 {
            let mut message = parsed.and_then(|p| json::str_of(&p, "error")).unwrap_or_else(|| format!("Request failed (HTTP {status})"));
            if status == 401 {
                message = "Sign in to use Velo Coins".into();
            }
            return Err(StoreError::new(status.into(), message));
        }
        parsed.ok_or_else(StoreError::unreachable)
    }
}

fn add(list: &mut Wishlist, item: String) {
    list.items.push(item);
    let mut table = list.table.max(16);
    while list.items.len() >= table - table / 4 {
        table *= 2;
    }
    list.table = table;
}
