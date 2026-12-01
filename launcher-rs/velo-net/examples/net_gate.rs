//! gate/net: the same calls as gate/net/Net.java, printed the same way. Run by gate/net/run.py inside the fake internet.
//! net_gate <scenario> <resources> <java home> [-Dvelo.x=y ...]

use serde::Serialize;
use serde_json::{json, Value};
use std::fmt::Display;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::mpsc::{channel, Sender};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use velo_core::instance::Instance;
use velo_net::auth::{AuthError, MicrosoftAuth, MinecraftSession, SkinData};
use velo_core::instance::store as instances;
use velo_net::connectivity;
use velo_net::json::{compact, java_double};
use velo_net::net as netmod;
use velo_net::social::Event;
use velo_net::{Hooks, Net, Props};

type Job = Box<dyn FnOnce() + Send>;

struct Ui {
    tx: Mutex<Sender<Job>>,
}

impl Ui {
    fn new() -> Ui {
        let (tx, rx) = channel::<Job>();
        std::thread::spawn(move || {
            for job in rx {
                job();
            }
        });
        Ui { tx: Mutex::new(tx) }
    }

    fn flush(&self) {
        let (done, wait) = channel();
        self.run(Box::new(move || {
            let _ = done.send(());
        }));
        let _ = wait.recv();
    }

    fn run(&self, job: Job) {
        let _ = self.tx.lock().unwrap().send(job);
    }
}

struct Gate {
    ui: Arc<Ui>,
}

impl Hooks for Gate {
    fn run_later(&self, job: Job) {
        self.ui.run(job);
    }
}

static OUT: Mutex<()> = Mutex::new(());

fn out(key: &str, value: impl Display) {
    let _guard = OUT.lock().unwrap_or_else(|e| e.into_inner());
    println!("{key}: {value}");
    let _ = std::io::stdout().flush();
}

fn list<T: Display>(items: impl IntoIterator<Item = T>) -> String {
    format!("[{}]", items.into_iter().map(|i| i.to_string()).collect::<Vec<_>>().join(", "))
}

fn opt<T: Display>(v: &Option<T>) -> String {
    v.as_ref().map_or("null".into(), |v| v.to_string())
}

fn strip_nulls(v: &mut Value) {
    match v {
        Value::Object(m) => {
            m.retain(|_, v| !v.is_null());
            m.values_mut().for_each(strip_nulls);
        }
        Value::Array(a) => a.iter_mut().for_each(strip_nulls),
        _ => {}
    }
}

/// `Gson.toJson`.
fn gson<T: Serialize>(v: &T) -> String {
    let mut value = serde_json::to_value(v).unwrap();
    strip_nulls(&mut value);
    // Gson's default writer escapes these inside strings
    compact(&value).replace('<', "\\u003c").replace('>', "\\u003e").replace('&', "\\u0026").replace('=', "\\u003d").replace('\'', "\\u0027")
}

fn gson_opt<T: Serialize>(v: &Option<T>) -> String {
    v.as_ref().map_or("null".into(), gson)
}

fn jopt(v: &Option<Value>) -> String {
    v.as_ref().map_or("null".into(), compact)
}

fn show(s: Option<&MinecraftSession>) -> String {
    match s {
        None => "none".into(),
        Some(s) => format!(
            "{} {} {} {} {}",
            s.uuid,
            s.username,
            s.minecraft_access_token.as_deref().unwrap_or("null"),
            s.microsoft_refresh_token.as_deref().unwrap_or("null"),
            s.access_token_expires_at_epoch_millis
        ),
    }
}

fn skin(d: &Option<SkinData>) -> String {
    d.as_ref().map_or("none".into(), |d| format!("{} {}", String::from_utf8_lossy(&d.png_bytes), d.slim))
}

const FAR: i64 = 4102444800000;
const ME: &str = "11111111111111111111111111111111";
const DASHED: &str = "22222222-2222-2222-2222-222222222222";

fn session(uuid: &str, name: &str, expires: i64) -> MinecraftSession {
    MinecraftSession {
        minecraft_access_token: Some(format!("fake-mc-token-{name}")),
        access_token_expires_at_epoch_millis: expires,
        microsoft_refresh_token: Some(format!("fake-refresh={name}")),
        uuid: uuid.into(),
        username: name.into(),
    }
}

/// `Net.call` for the answers that are a JSON value or an error with a status.
fn call_status<E: std::fmt::Display>(name: &str, result: Result<String, (i32, E)>) {
    match result {
        Ok(v) => out(name, v),
        Err((status, message)) => out(name, format!("error {status} {message}")),
    }
}

macro_rules! store_call {
    ($name:expr, $e:expr) => {
        call_status($name, $e.map(|v| compact(&v)).map_err(|e| (e.status, e.message)))
    };
}

fn auth_call(name: &str, result: Result<String, AuthError>) {
    match result {
        Ok(v) => out(name, v),
        Err(e) => out(
            name,
            format!(
                "error {} dead={} keep={} network={}",
                e.message,
                connectivity::account_dead(&e),
                connectivity::keep_account(&e),
                connectivity::is_network(&e)
            ),
        ),
    }
}

fn wait_for(ui: &Ui, ready: impl Fn() -> bool) {
    for _ in 0..1500 {
        if ready() {
            break;
        }
        std::thread::sleep(Duration::from_millis(20));
    }
    if !ready() {
        out("timeout", "waiting");
    }
    std::thread::sleep(Duration::from_millis(300));
    ui.flush();
}

fn event_line(e: &Event) -> String {
    format!(
        "{} friend={} request={} message={} from={}",
        e.kind,
        gson_opt(&e.friend),
        gson_opt(&e.request),
        gson_opt(&e.message),
        opt(&e.from_name)
    )
}

fn tree(net: &Net, name: &str, id: &str) {
    let root = net.core.env.instance_dir(id);
    let mut files = Vec::new();
    fn walk(dir: &Path, base: &Path, files: &mut Vec<String>) {
        if let Ok(entries) = std::fs::read_dir(dir) {
            for e in entries.flatten() {
                let p = e.path();
                if p.is_dir() {
                    walk(&p, base, files);
                } else {
                    files.push(p.strip_prefix(base).unwrap().to_string_lossy().into_owned());
                }
            }
        }
    }
    walk(&root, &root, &mut files);
    files.sort();
    out(name, list(files));
}

fn instance(net: &Net, id: &str) -> Instance {
    instances::load_all(&net.core.env).into_iter().find(|i| i.id.as_deref() == Some(id)).unwrap()
}

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let scenario = args[0].clone();
    let props = Props::from_args(args.iter().skip(3).cloned());
    let java_home = PathBuf::from(&args[2]);
    let ca = std::fs::read(std::env::var("GATE_CA").unwrap()).unwrap();
    velo_net::http::gate_trust(ca);
    let env = Arc::new(velo_core::env::Env::new("1.6.1.5".into(), true, PathBuf::from(&args[1]), java_home));
    let ui = Arc::new(Ui::new());
    let hooks = Arc::new(Gate { ui: ui.clone() });
    let net = Net::new(env.clone(), props, hooks);
    velo_core::data::velo_paths::ensure_directories(&net.core.env).unwrap();
    match scenario.as_str() {
        "auth" => auth(&net),
        "auth_errors" => auth_errors(),
        "accounts" => accounts(&net),
        "skins" => skins(&net, &ui),
        "social" => social(&net, &ui),
        "social_errors" => social_errors(&net, &ui),
        "store" => store(&net),
        "store_demo" => store_demo(&net),
        "news" => news(&net),
        "tester" => tester(&net),
        "party" => party(&net),
        "relaunch" => relaunch(&net, &ui),
        "ping" => ping(),
        "motd" => motd(&args[3]),
        "misc" => misc(&net),
        "coop" => coop(&net),
        "baseurl" => baseurl(&net),
        "share" => share(&net),
        "services" => services(&net),
        "clientimport" => client_import(&net),
        "ipv6" => store_call!("partners", net.store.partners()),
        other => panic!("{other}"),
    }
    ui.flush();
    std::process::exit(0);
}

fn auth(net: &Net) {
    let auth = MicrosoftAuth::new("gate-client id&1");
    auth_call(
        "device",
        auth.sign_in_with_device_code(|d| {
            out(
                "code",
                format!("{} {} {} {} {} {}", d.user_code, d.verification_uri, d.expires_in_seconds, d.interval_seconds, d.message, d.device_code),
            )
        })
        .map(|s| {
            net.accounts.save(&s);
            show(Some(&s))
        }),
    );
    auth_call(
        "refresh",
        MicrosoftAuth::new("gate-client id&1").sign_in_with_refresh_token("M.r+ef/resh=1 &x").map(|s| show(Some(&s))),
    );
}

fn auth_errors() {
    for token in [
        "dead", "ratelimited", "outage", "html400", "noxbox", "child", "region", "adult", "xblfail", "allowlist", "nomctoken", "noprofile",
        "badjson", "dropped",
    ] {
        auth_call(token, MicrosoftAuth::new("c").sign_in_with_refresh_token(token).map(|s| show(Some(&s))));
    }
    auth_call("nocode", MicrosoftAuth::new("nocode").sign_in_with_device_code(|_| {}).map(|_| String::new()));
    for c in ["declined", "expired", "weird"] {
        auth_call(c, MicrosoftAuth::new(c).sign_in_with_device_code(|_| {}).map(|_| String::new()));
    }
}

fn accounts(net: &Net) {
    let a = &net.accounts;
    let file = net.core.env.config().join("account.json");
    out("empty", show(a.load_cached().as_ref()));
    a.save(&session(ME, "Alice", FAR));
    a.save(&session(DASHED, "Bob", 5));
    a.save(&MinecraftSession {
        minecraft_access_token: Some("t<>&='".into()),
        access_token_expires_at_epoch_millis: 7,
        microsoft_refresh_token: None,
        uuid: "3333".into(),
        username: "Cara\u{2028}".into(),
    });
    out("cached", show(a.load_cached().as_ref()));
    out("switch", show(a.switch_to(ME).as_ref()));
    out("switchUnknown", show(a.switch_to("nope").as_ref()));
    out("all", list(a.load_all_accounts().iter().map(|s| s.username.clone())));
    out("remove", show(a.remove(ME).as_ref()));
    out("removeUnknown", show(a.remove("nope").as_ref()));
    std::fs::copy(&file, file.with_file_name("after-remove.json")).unwrap();
    std::fs::write(&file, "{\"accounts\":[").unwrap();
    out("fromBackup", list(a.load_all_accounts().iter().map(|s| s.username.clone())));
    a.save(&session("4444", "Dan", FAR));
    std::fs::write(&file, "garbage").unwrap();
    std::fs::remove_file(file.with_file_name("account.json.bak")).unwrap();
    out("broken", show(a.load_cached().as_ref()));
    a.save(&session("5555", "Eve", FAR));
    std::fs::write(
        &file,
        "{\"minecraftAccessToken\":\"old\",\"accessTokenExpiresAtEpochMillis\":12,\"microsoftRefreshToken\":\"r\",\"uuid\":\"6666\",\"username\":\"Legacy\"}",
    )
    .unwrap();
    out("legacy", show(a.load_cached().as_ref()));
    a.save(&session(ME, "Alice", FAR));
    std::fs::copy(&file, file.with_file_name("migrated.json")).unwrap();
    a.clear();
    out("cleared", a.load_all_accounts().len());
    let now = session("x", "x", velo_net::auth::session::now_millis() + 3_600_000);
    out("expiry", format!("{} {}", now.is_access_token_expired(), now.too_short_for_game()));
}

fn skins(net: &Net, ui: &Ui) {
    net.heads.on_change(|k| out("changed", k));
    out("fetch", skin(&net.skin.fetch(&session(DASHED, "tok1", FAR))));
    ui.flush();
    out("head", String::from_utf8_lossy(&net.heads.skin(DASHED).wait().unwrap()));
    out("offline", skin(&net.skin.fetch(&session(DASHED, "tok-500", FAR))));
    out("noskin", skin(&net.skin.fetch(&session(DASHED, "tok-noskin", FAR))));
    ui.flush();
    out("other", String::from_utf8_lossy(&net.heads.skin("33333333-3333-3333-3333-333333333333").wait().unwrap()));
    out("otherAgain", String::from_utf8_lossy(&net.heads.skin("33333333333333333333333333333333").wait().unwrap()));
    out("nobody", net.heads.skin("44444444444444444444444444444444").wait().is_none());
    out("noskinOfPlayer", net.heads.skin("55555555555555555555555555555555").wait().is_none());
    net.heads.update(DASHED, b"PNG-new");
    ui.flush();
    out("updated", String::from_utf8_lossy(&net.heads.skin(DASHED).wait().unwrap()));
    net.heads.update(DASHED, b"PNG-new");
    net.heads.refresh("33333333-3333-3333-3333-333333333333");
    ui.flush();
    out("uncachedSlim", skin(&net.skin.fetch(&session("nobody", "tok-500", FAR))));
}

fn social(net: &Net, ui: &Ui) {
    let s = &net.social;
    let events = Arc::new(Mutex::new(Vec::<String>::new()));
    let party = Arc::new(Mutex::new(Vec::<String>::new()));
    let e2 = events.clone();
    s.add_listener(move |e| e2.lock().unwrap().push(event_line(e)));
    let p2 = party.clone();
    s.add_party_listener(move |e| p2.lock().unwrap().push(format!("{} {}", e.kind, compact(&e.data))));
    out("status0", s.status());
    out("offlineAction", opt(&s.send_request("x")));
    s.set_session(Some(session("11111111-1111-1111-1111-111111111111", "Alice", FAR)));
    let count = |events: &Arc<Mutex<Vec<String>>>, prefix: &str| events.lock().unwrap().iter().filter(|e| e.starts_with(prefix)).count();
    wait_for(ui, || {
        count(&events, "message") > 0 && party.lock().unwrap().len() >= 4 && count(&events, "state") >= 3 && count(&events, "web_code") >= 2
    });
    std::thread::sleep(Duration::from_millis(700));
    let mut sorted = events.lock().unwrap().clone();
    sorted.sort();
    sorted.iter().for_each(|e| out("event", e));
    party.lock().unwrap().iter().for_each(|e| out("partyEvent", e));
    out("status", s.status());
    out("token", opt(&s.session_token()));
    out("state", gson_opt(&s.snapshot()));
    out("badge", s.badge_count());
    out("friend", gson_opt(&s.friend("22222222222222222222222222222222")));
    out("conversation", gson(&s.conversation("22222222222222222222222222222222")));
    out("party", jopt(&s.party()));
    out("invites", list(s.party_invites().iter().map(compact)));
    out("myUuid", format!("{} leader={}", opt(&s.my_uuid()), s.is_party_leader()));
    out("plus", net.store.is_plus_cached());
    party.lock().unwrap().clear();
    out("sendRequest", opt(&s.send_request("Bob <b>")));
    out("respond", opt(&s.respond("u1", true)));
    out("cancel", opt(&s.cancel_request("u2")));
    out("unfriend", opt(&s.unfriend("u3")));
    out("block", opt(&s.block("u4")));
    out("unblock", opt(&s.unblock("u5")));
    out("invisible", opt(&s.set_invisible(true)));
    out("sendMessage", opt(&s.send_message("u6", "hi \u{2029} there")));
    out("markRead", opt(&s.mark_read("u7")));
    out("loadConversation", opt(&s.load_conversation("u 8")));
    out("conversation8", gson(&s.conversation("u 8")));
    out("loadBad", opt(&s.load_conversation("bad")));
    out("partyCreate", opt(&s.party_create()));
    out("partyInvite", opt(&s.party_invite("Bob")));
    out("partyRespond", opt(&s.party_respond("p1", false)));
    out("partyKick", opt(&s.party_kick("u1")));
    out("partyTransfer", opt(&s.party_transfer("u1")));
    out("partyChat", opt(&s.party_chat("yo")));
    out("partyEmote", opt(&s.party_emote("wave")));
    out("partySync", opt(&s.party_sync(Some(json!({"profile": "p"})))));
    out("partyUnsync", opt(&s.party_sync(None)));
    out("partyLaunch", opt(&s.party_launch(None, "26.2")));
    out("partyLeave", opt(&s.party_leave()));
    ui.flush();
    let mut after = party.lock().unwrap().clone();
    after.dedup();
    let mut seen = Vec::new();
    for e in after {
        if !seen.contains(&e) {
            out("partyEventAfter", &e);
            seen.push(e);
        }
    }
    out("staffStatus", jopt(&s.staff_panel_status()));
    out("staffSignOut", s.staff_panel_sign_out().map_or_else(|_| "failed".to_string(), |_| "ok".into()));
    s.game_ended();
    std::thread::sleep(Duration::from_millis(500));
    s.shutdown();
    events.lock().unwrap().clear();
    s.set_session(None);
    std::thread::sleep(Duration::from_millis(300));
    ui.flush();
    events.lock().unwrap().iter().for_each(|e| out("signedOut", e));
    out("status2", format!("{} {} {}", s.status(), opt(&s.session_token()), gson_opt(&s.snapshot())));
}

fn social_errors(net: &Net, ui: &Ui) {
    let s = &net.social;
    let refreshes = Arc::new(std::sync::atomic::AtomicI32::new(0));
    let r2 = refreshes.clone();
    s.set_token_refresher(move |expired| {
        let n = r2.fetch_add(1, std::sync::atomic::Ordering::SeqCst) + 1;
        Some(MinecraftSession {
            minecraft_access_token: Some(format!("fresh-token-{n}")),
            access_token_expires_at_epoch_millis: FAR,
            microsoft_refresh_token: Some("r".into()),
            uuid: expired.uuid.clone(),
            username: expired.username.clone(),
        })
    });
    s.set_session(Some(session(ME, "Alice", 1)));
    wait_for(ui, || s.status().starts_with("The Velo server is down"));
    out("status", s.status());
    out("refreshes", refreshes.load(std::sync::atomic::Ordering::SeqCst));
    wait_for(ui, || s.snapshot().is_some());
    out("recovered", s.snapshot().unwrap().seq);
    wait_for(ui, || s.status().starts_with("Velo server error"));
    out("status", s.status());
    out("token", opt(&s.session_token()));
    s.shutdown();
    out("offline", connectivity::offline());
}

fn store(net: &Net) {
    let st = &net.store;
    net.gate_set_token("fake-session-token");
    let wallet = Arc::new(Mutex::new(Vec::<String>::new()));
    let (w2, s2) = (wallet.clone(), st.clone());
    st.on_wallet_changed(move || {
        let owned: std::collections::BTreeSet<_> = s2.owned().into_iter().collect();
        w2.lock().unwrap().push(format!("{} {}", s2.balance(), list(owned)));
    });
    let s3 = st.clone();
    st.on_plus_change(move || out("plusChanged", s3.is_plus_cached()));
    out("connected", format!("{} {} {}", st.connected(), st.balance(), st.wallet_loaded()));
    store_call!("catalog", st.catalog());
    out(
        "prices",
        format!(
            "{} {} {} {} {} {}",
            st.price("a", 1),
            st.price("zz", 1),
            opt(&st.full_price("a")),
            opt(&st.full_price("b")),
            opt(&st.rarity("a")),
            opt(&st.rarity("b"))
        ),
    );
    out("cachedCatalog", jopt(&st.cached_catalog()));
    store_call!("wallet", st.wallet());
    out("after", format!("{} {} {} {}", st.owns("cape_a"), st.is_owner(), st.welcome_gift(), st.welcome_gift_until()));
    store_call!("buyGift", st.buy("cape_b"));
    store_call!("buy", st.buy("cape_c"));
    store_call!("checkout", st.checkout("coins_1", None));
    store_call!("checkoutCode", st.checkout("coins_1", Some("AB C")));
    store_call!("partnerCode", st.partner_code("x y&z"));
    store_call!("order", st.order("o/1"));
    store_call!("advent", st.advent());
    store_call!("openAdvent", st.open_advent());
    store_call!("resetAdvent", st.reset_advent());
    store_call!("rewards", st.rewards());
    store_call!("claimLogin", st.claim_login());
    store_call!("claimQuest", st.claim_quest("q1"));
    call_status("startAd", st.start_ad().map_err(|e| (e.status, e.message)));
    store_call!("adminLookup", st.admin_lookup("Bob"));
    store_call!("adminCoins", st.admin_coins("Bob", -5, "n\"ote"));
    store_call!("adminGrantAll", st.admin_grant_all("Bob"));
    store_call!("adminItem", st.admin_item("Bob", "cape_a", true));
    store_call!("plusStatus", st.plus_status());
    store_call!("plusTrial", st.plus_trial());
    store_call!("plusCheckout", st.plus_checkout(false));
    store_call!("plusYearly", st.plus_checkout(true));
    store_call!("plusToken", st.plus_token());
    store_call!("plusAddons", st.plus_addons());
    call_status("addonJar", st.plus_addon_jar("26.2").map(|b| String::from_utf8_lossy(&b).into_owned()).map_err(|e| (e.status, e.message)));
    call_status("addonJarDenied", st.plus_addon_jar("1.8.9").map(|b| String::from_utf8_lossy(&b).into_owned()).map_err(|e| (e.status, e.message)));
    store_call!("reportPlayer", st.report_player("u", "chat", "why", "dm", true));
    store_call!("staffReports", st.staff_reports("open"));
    store_call!("staffBan", st.staff_resolve("r1", true, 3));
    store_call!("staffDismiss", st.staff_resolve("r2", false, 0));
    store_call!("adminPlus", st.admin_plus("Bob", 30));
    store_call!("adminPlusForever", st.admin_plus_forever("Bob"));
    store_call!("publicWorlds", st.public_worlds());
    store_call!("joinableWorlds", st.joinable_worlds());
    store_call!("askWorld", st.ask_world("w1"));
    call_status("reportWorld", st.report_world("w1", "spam").map(|_| "ok".to_string()).map_err(|e| (e.status, e.message)));
    store_call!("partners", st.partners());
    store_call!("adminPartners", st.admin_partners());
    let partners: Value = serde_json::from_str("[{\"id\":\"p\",\"name\":null,\"accent\":\"#fff\",\"order\":1}]").unwrap();
    store_call!("savePartners", st.save_admin_partners(partners));
    store_call!("adminAddons", st.admin_addons("Bob", false));
    store_call!("liveStats", st.live_stats());
    store_call!("discordStatus", st.discord_status());
    store_call!("discordCode", st.discord_code());
    store_call!("adminCosmetics", st.admin_cosmetics());
    store_call!("updateCosmetic", st.admin_update_cosmetic(json!({"id": "c", "price": 3}), true));
    store_call!("collection", st.admin_collection(json!({"id": "c"})));
    store_call!("bundle", st.admin_bundle(json!({"id": "b"})));
    store_call!("deleteBundle", st.admin_delete_bundle("b"));
    store_call!("referral", st.referral());
    store_call!("redeem", st.redeem_referral("ABC"));
    st.save_pending_referral("  GOOD1 ");
    out("pendingOk", opt(&st.redeem_pending_referral()));
    st.save_pending_referral("BUSY");
    out("pendingBusy", opt(&st.redeem_pending_referral()));
    let pending = net.core.env.config().join("pending-referral.txt");
    out("pendingKept", pending.exists());
    st.save_pending_referral("NOPE");
    out("pendingNope", opt(&st.redeem_pending_referral()));
    out("pendingGone", pending.exists());
    out("pendingNone", opt(&st.redeem_pending_referral()));
    store_call!("gift", st.gift("cape_a", "Bob", None));
    store_call!("webCode", st.web_code());
    call_status("featured", st.admin_featured(None).map(|_| "ok".to_string()).map_err(|e| (e.status, e.message)));
    for name in ["e401", "e500", "e200html", "edrop"] {
        store_call!(name, st.plus_addons());
    }
    for item in ["cape_a", "wings_b", "aura_c", "cape_z", "pet_d", "wear_e", "x1", "x2", "x3", "x4", "x5", "x6", "x7", "x8"] {
        st.toggle_wishlist(item);
    }
    st.toggle_wishlist("wings_b");
    let sorted = |v: Vec<String>| list(v.into_iter().collect::<std::collections::BTreeSet<_>>());
    out("wish", format!("{} {} {}", sorted(st.wishlist()), st.wishlisted("cape_a"), st.wishlisted("wings_b")));
    std::thread::sleep(Duration::from_millis(800));
    velo_core::data::velo_paths::set_account(Some(DASHED));
    st.reset_for_account();
    out("reset", format!("{} {} {} {}", st.balance(), st.wallet_loaded(), st.is_plus_cached(), sorted(st.wishlist())));
    store_call!("plusStatus2", st.plus_status());
    velo_core::data::velo_paths::set_account(Some("66666666666666666666666666666666"));
    st.reset_for_account();
    out("second", format!("{} {}", st.is_plus_cached(), sorted(st.wishlist())));
    wallet.lock().unwrap().iter().for_each(|w| out("walletEvent", w));
}

fn store_demo(net: &Net) {
    let st = &net.store;
    store_call!("catalog", st.catalog());
    store_call!("wallet", st.wallet());
    store_call!("referral", st.referral());
    store_call!("rewards", st.rewards());
    store_call!("plus", st.plus_status());
    store_call!("advent", st.advent());
    store_call!("openAdvent", st.open_advent());
    store_call!("redeem", st.redeem_referral("A"));
    store_call!("partners", st.partners());
    call_status("news", net.news.feed().map(|v| compact(&v)).map_err(|e| (e.status, e.message)));
    out("cached", jopt(&net.news.cached_feed()));
    out("image", net.news.image("0123456789abcdef0123456789abcdef.png").is_none());
    out("connected", st.connected());
}

macro_rules! news_call {
    ($name:expr, $e:expr) => {
        call_status($name, $e.map(|v| compact(&v)).map_err(|e| (e.status, e.message)))
    };
}

macro_rules! ok_call {
    ($name:expr, $e:expr) => {
        call_status($name, $e.map(|_| "ok".to_string()).map_err(|e| (e.status, e.message)))
    };
}

fn news(net: &Net) {
    let n = &net.news;
    net.gate_set_token("fake-session-token");
    out("cachedNone", jopt(&n.cached_feed()));
    news_call!("feed", n.feed());
    news_call!("feedCached", n.feed());
    out("cached", jopt(&n.cached_feed()));
    news_call!("vote", n.vote("p1", &[0, 2]));
    let id = "0123456789abcdef0123456789abcdef.png";
    out("image", String::from_utf8_lossy(&n.image(id).unwrap()));
    out("imageAgain", String::from_utf8_lossy(&n.image(id).unwrap()));
    out("imageBad", n.image("../x.png").is_none());
    out("imageMissing", n.image("ffffffffffffffffffffffffffffffff.jpg").is_none());
    out("imageRedirect", String::from_utf8_lossy(&n.image("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.jpg").unwrap()));
    call_status("upload", n.upload_image(b"uploaded-bytes").map_err(|e| (e.status, e.message)));
    let post: Value = serde_json::from_str("{\"title\":\"T\",\"blocks\":[],\"x\":null,\"n\":1.5}").unwrap();
    news_call!("savePost", n.save_post(post.clone()));
    ok_call!("deletePost", n.delete_post("d"));
    news_call!("savePoll", n.save_poll(post.clone()));
    ok_call!("deletePoll", n.delete_poll("d"));
    news_call!("reports", n.reports());
    news_call!("report", n.report("r 1"));
    ok_call!("reportStatus", n.report_status("r1", "fixed"));
    ok_call!("deleteReport", n.delete_report("r1"));
    news_call!("myReports", n.my_reports());
    news_call!("questions", n.report_questions());
    news_call!("reply", n.reply_to_report("r1", "ok"));
    ok_call!("markRead", n.mark_report_read("r1"));
    for name in ["send", "sendDenied", "sendHtml"] {
        call_status(name, n.send_report(&post).map_err(|e| (e.status, e.message)));
    }
}

fn tester(net: &Net) {
    let t = &net.tester;
    macro_rules! t_call {
        ($name:expr, $e:expr) => {
            call_status($name, $e.map(|v| compact(&v)).map_err(|e| (e.status, e.message)))
        };
    }
    macro_rules! t_ok {
        ($name:expr, $e:expr) => {
            call_status($name, $e.map(|_| "ok".to_string()).map_err(|e| (e.status, e.message)))
        };
    }
    t_call!("noToken", t.me());
    net.gate_set_token("fake-session-token");
    t_call!("me", t.me());
    t_call!("builds", t.builds());
    t_call!("buildsEmpty", t.builds());
    t_call!("overview", t.overview());
    let dir = PathBuf::from(std::env::var("HOME").unwrap()).join("work");
    let target = dir.join("dl").join("velo.jar");
    let mut last = 0.0;
    call_status(
        "download",
        t.download("1.0 a", "velo&.jar", 11, &target, |p| last = p)
            .map(|_| ())
            .map(|_| format!("{} {}", std::fs::read_to_string(&target).unwrap(), java_double(last)))
            .map_err(|e| (e.status, e.message)),
    );
    call_status(
        "downloadRedirect",
        t.download("redirect", "f", 0, &target, |_| {}).map(|_| std::fs::read_to_string(&target).unwrap()).map_err(|e| (e.status, e.message)),
    );
    t_ok!("downloadDenied", t.download("denied", "f", 0, &target, |_| {}));
    let event = velo_net::social::TesterApi::event_of("launch", "1.0");
    let _ = t.event(event.clone()).join();
    call_status("report", t.report(&event).map_err(|e| (e.status, e.message)));
    std::fs::create_dir_all(&dir).unwrap();
    std::fs::write(dir.join("shot 1.png"), "picture").unwrap();
    t_ok!("attach", t.attach("r 1", &dir.join("shot 1.png")));
    t_ok!("attachMissing", t.attach("r1", &dir.join("nope.png")));
    t_call!("reports", t.reports());
    t_call!("myReports", t.my_reports(false));
    t_call!("myReportsRead", t.my_reports(true));
    t_call!("openIssues", t.open_issues());
    t_ok!("meToo", t.me_too("VELO-1", "1.0"));
    t_ok!("reply", t.reply("r1", "text"));
    t_ok!("status", t.report_status("r1", "fixed"));
    let rf = dir.join("rf").join("log.txt");
    call_status("reportFile", t.report_file("r1", "log.txt", &rf).map(|_| std::fs::read_to_string(&rf).unwrap()).map_err(|e| (e.status, e.message)));
    t_call!("denied", t.me());
    t_call!("htmlError", t.me());
}

fn applied(a: &velo_net::party::Applied) -> String {
    format!("Applied[installed={}, missing={}]", a.installed, list(&a.missing))
}

fn party(net: &Net) {
    let sync_value: Value = serde_json::from_str(&std::fs::read_to_string(PathBuf::from(std::env::var("HOME").unwrap()).join("sync.json")).unwrap()).unwrap();
    let mine = instance(net, "mine");
    let m = &net.mod_sync;
    call_status("build", m.build_sync(&instance(net, "leader"), |s| out("status", s)).map(|v| compact(&v)).map_err(|e| (0, e)));
    out("synced", format!("{} {}", m.is_synced(&mine), m.applied_sync_time(&mine)));
    call_status("apply", m.apply(&mine, &sync_value, "Leader <1>", |s| out("status", s)).map(|a| applied(&a)).map_err(|e| (0, e)));
    out(
        "synced",
        format!(
            "{} {} {}",
            m.is_synced(&mine),
            m.applied_sync_time(&mine),
            list(m.synced_instances().iter().map(|i| format!("{} {}", i.id.clone().unwrap(), i.mc_version.clone().unwrap())))
        ),
    );
    tree(net, "applied", "mine");
    call_status("applyAgain", m.apply(&instance(net, "mine"), &sync_value, "Leader <1>", |s| out("status", s)).map(|a| applied(&a)).map_err(|e| (0, e)));
    call_status(
        "restore",
        m.restore(&instance(net, "mine"), |s| out("status", s)).map(|_| instance(net, "mine").mc_version.unwrap()).map_err(|e| (0, e)),
    );
    tree(net, "restored", "mine");
    let odd = json!({"mcVersion": "9.9", "mods": []});
    call_status("unsupported", m.apply(&instance(net, "mine"), &odd, "L", |s| out("status", s)).map(|a| applied(&a)).map_err(|e| (0, e)));
    tree(net, "unsupported", "mine");
    call_status(
        "restore2",
        m.restore(&instance(net, "mine"), |s| out("status", s))
            .and_then(|_| m.restore(&instance(net, "mine"), |s| out("status", s)))
            .map(|_| "ok".to_string())
            .map_err(|e| (0, e)),
    );
}

/// `Net.clientImport`.
fn client_import(net: &Net) {
    use velo_core::data::client_import::{self, Options, Source};
    let home = PathBuf::from(std::env::var("HOME").unwrap());
    let ext = home.join("ext");
    let source = Source {
        client: "Other launchers".into(),
        name: "Gate".into(),
        game_dir: Some(ext.clone()),
        mods_dir: Some(ext.join("mods")),
        mc_version: Some("1.20.1".into()),
        loader: Some("forge".into()),
        resource_packs_dir: None,
        shader_packs_dir: None,
    };
    let mut jars: Vec<PathBuf> = std::fs::read_dir(ext.join("mods")).unwrap().map(|e| e.unwrap().path()).collect();
    jars.sort();
    let identified = client_import::identify(&jars);
    for j in &jars {
        let name = j.file_name().unwrap().to_string_lossy();
        out("identify", match identified.get(j) {
            None => format!("{name} null"),
            Some(p) => format!("{name} {} {}", p.id, p.title),
        });
    }
    let options = Options { settings: false, servers: false, mods: true, configs: false, resource_packs: false, shader_packs: false, worlds: false };
    let result = client_import::import_into(&net.core.env, &source, &options, "mine", "1.21.11", &|l| out("progress", l), &|_| {});
    out("result", result);
    tree(net, "imported", "mine");
}

fn relaunch(net: &Net, ui: &Ui) {
    let launched = Arc::new(Mutex::new(Vec::<String>::new()));
    let home = PathBuf::from(std::env::var("HOME").unwrap());
    std::fs::copy(home.join("mod-fix.json"), net.core.env.config().join("pending-mod-fix.json")).unwrap();
    let (l1, l2) = (launched.clone(), launched.clone());
    net.mod_fix.start(
        Arc::new(move |i, server| l1.lock().unwrap().push(format!("fix {} {}", i.id.unwrap(), opt(&server)))),
        Arc::new(move |title, text| l2.lock().unwrap().push(format!("message {title} | {text}"))),
    );
    wait_for(ui, || launched.lock().unwrap().len() >= 2);
    launched.lock().unwrap().drain(..).for_each(|l| out("launched", l));
    tree(net, "fixed", "mine");
    std::fs::copy(home.join("world.json"), net.core.env.config().join("pending-world-join.json")).unwrap();
    let (l1, l2) = (launched.clone(), launched.clone());
    net.world_relaunch.start(
        Arc::new(move |i| l1.lock().unwrap().push(format!("world {} {}", i.name.unwrap(), i.mc_version.unwrap()))),
        Arc::new(move |title, text| l2.lock().unwrap().push(format!("message {title} | {text}"))),
    );
    wait_for(ui, || launched.lock().unwrap().len() >= 2);
    launched.lock().unwrap().iter().for_each(|l| out("launched", l));
    let world = instances::load_all(&net.core.env).into_iter().find(|i| i.name.as_deref().is_some_and(|n| n.starts_with("World:"))).unwrap();
    tree(net, "worldProfile", world.id.as_deref().unwrap());
    out("note", std::fs::read_to_string(net.core.env.config().join("pending-world-join.json")).unwrap());
}

fn segment(s: &netmod::Segment) -> String {
    format!(
        "Segment[text={}, argbColor={}, bold={}, italic={}, underlined={}, strikethrough={}]",
        s.text, s.argb_color as i32, s.bold, s.italic, s.underlined, s.strikethrough
    )
}

fn ping() {
    for target in [
        "localhost:25601", "localhost:25602", "localhost:25603", "localhost:25604", "velo.test:25565", "srv.velo.test:25565",
        "other.velo.test:25565", "nowhere.invalid:25601", "localhost:25699",
    ] {
        let (host, port) = target.split_once(':').unwrap();
        match netmod::ping(host, port.parse().unwrap()) {
            Ok(r) => out(
                target,
                format!(
                    "{} {} {}/{} {} {}",
                    list(r.motd.iter().map(segment)),
                    netmod::plain_text(&r.motd),
                    r.online_players,
                    r.max_players,
                    r.version_name,
                    opt(&r.favicon_png_base64)
                ),
            ),
            Err(_) => out(target, "failed"),
        }
    }
}

fn motd(file: &str) {
    for line in std::fs::read_to_string(file).unwrap().lines() {
        let value: Option<Value> = if line.is_empty() { None } else { serde_json::from_str(line).ok() };
        let segments = netmod::motd::parse(value.as_ref());
        out("motd", format!("{} | {}", list(segments.iter().map(segment)), netmod::plain_text(&segments)));
    }
}

fn misc(net: &Net) {
    net.gate_set_token("fake-session-token");
    out("look", jopt(&net.cosmetics.of(ME)));
    out("lookNone", jopt(&net.cosmetics.of("x")));
    let dir = PathBuf::from(std::env::var("HOME").unwrap()).join("work");
    std::fs::create_dir_all(&dir).unwrap();
    let mp4 = dir.join("clip.share.mp4");
    std::fs::write(&mp4, "mp4-bytes").unwrap();
    let jpg = dir.join("clip.jpg");
    std::fs::write(&jpg, "jpg-bytes").unwrap();
    let http = velo_net::http::Client::secs(15, velo_net::http::Redirect::Never);
    let meta = vec![("seconds".to_string(), "12.5".to_string()), ("width".into(), "1280".into()), ("trigger".into(), "key k&=1".into())];
    let shared = |r: std::io::Result<velo_net::media::clip_tools::Shared>| match r {
        Ok(s) => format!("Shared[id={}, url={}, expiresAt={}]", s.id, s.url, s.expires_at),
        Err(_) => "failed".into(),
    };
    let base = "https://api.velo-client.com";
    out("upload", shared(velo_net::media::clip_tools::upload(&http, base, "fake-session-token", &mp4, Some(&jpg), &meta)));
    out(
        "uploadDenied",
        match velo_net::media::clip_tools::upload(&http, base, "fake-session-token", &mp4, None, &meta) {
            Ok(_) => "failed".to_string(),
            Err(e) => format!("refused {e}"),
        },
    );
    out(
        "clipReport",
        velo_net::media::clip_tools::report(&http, base, None, "abc", "nsfw", Some("line\n\"two\"")).map_or("failed".to_string(), |_| "ok".into()),
    );
    use velo_net::media::clip_tools::share_id;
    out(
        "shareId",
        format!(
            "{} {} {}",
            opt(&share_id("https://velo-client.com/c/AbC123xyz9")),
            opt(&share_id("https://velo-client.com/c/short")),
            opt(&share_id("velo-client.com/c/AbC123xyz99"))
        ),
    );
    let clip = dir.join("clip.mp4");
    let s = velo_net::media::clip_tools::Shared { id: "id1".into(), url: "https://velo-client.com/c/AbC123xyz9".into(), expires_at: 5 };
    velo_net::media::clip_sharing::remember(&clip, "clip", &s);
    out("sidecar", std::fs::read_to_string(dir.join("clip.json")).unwrap());
    let mut m: Value = serde_json::from_str(&std::fs::read_to_string(dir.join("clip.json")).unwrap()).unwrap();
    out("sharedUrl", opt(&velo_net::media::clip_sharing::shared_url(Some(&m))));
    m["shareExpires"] = json!(FAR);
    out("sharedUrl2", opt(&velo_net::media::clip_sharing::shared_url(Some(&m))));
    let remote = velo_net::sandbox::RemoteSkins::default();
    out("remoteSkin", remote.fetch("33333333-3333-3333-3333-333333333333").map_or("none".to_string(), |s| format!("{} {}", String::from_utf8_lossy(&s.png), s.slim as i32)));
    out("remoteNone", opt(&remote.fetch("44444444444444444444444444444444").map(|_| "x")));
    out("item", net.cosmetics.item("cape_a b&c").map_or("failed".to_string(), |v| compact(&v)));
    out("itemPlain", net.cosmetics.item_unencoded("cape_x").map_or("failed".to_string(), |v| compact(&v)));
    out("file", net.cosmetics.file("abc123").map_or("failed".to_string(), |b| String::from_utf8_lossy(&b).into_owned()));
}

fn coop(net: &Net) {
    use velo_world::coop::Social;
    let world = net.world_social();
    let drained = |link: &mut Box<dyn velo_world::coop::CoopLink>| list(link.drain().iter().map(|o| o.to_string()));
    let mut host = world.connect(true, "fake-party-token").unwrap();
    std::thread::sleep(Duration::from_millis(800));
    out("hostGot", drained(&mut host));
    host.send(&velo_world::gson::parse_object("{\"t\":\"hello\",\"n\":null}").unwrap());
    std::thread::sleep(Duration::from_millis(500));
    host.close();
    let mut guest = world.connect(false, "fake-party-token").unwrap();
    std::thread::sleep(Duration::from_millis(500));
    out("guestGot", drained(&mut guest));
    guest.send(&velo_world::gson::parse_object("{\"t\":\"key\"}").unwrap());
    std::thread::sleep(Duration::from_millis(500));
    guest.close();
    if let Err(e) = world.connect(false, "badtoken") {
        out("joinRefused", e);
    }
}

fn baseurl(net: &Net) {
    let file = net.core.env.config().join("network.json");
    out("default", opt(&net.core.base_url()));
    for text in [
        "{\"serverUrl\":\"https://velo.test/\"}", "{\"serverUrl\":\" https://client.asteriasmp.net/ \"}", "{\"serverUrl\":\"\"}",
        "{\"serverUrl\":null}", "{}", "broken", "{\"serverUrl\":\"http://localhost:8787//\"}",
    ] {
        std::fs::write(&file, text).unwrap();
        out(text, opt(&net.core.base_url()));
    }
    std::env::set_var("VELO_SERVER_URL", "http://localhost:1//");
    out("property", opt(&net.core.base_url()));
}

/// The same needs, asked through the traits the other crates use.
fn services(net: &Net) {
    use velo_system::server::Server;
    let s = velo_core::services::get();
    let server = net.server();
    out("token0", format!("{} {} {}", opt(&s.session_token()), s.balance(), s.wallet_loaded()));
    net.gate_set_token("fake-session-token");
    store_call!("wallet", net.store.wallet());
    let owned: std::collections::BTreeSet<_> = s.owned().into_iter().collect();
    out(
        "view",
        format!(
            "{} {} {} {} {} {} {}",
            opt(&s.session_token()),
            s.owns("cape_a"),
            s.owns("x"),
            list(owned),
            s.balance(),
            s.wallet_loaded(),
            s.is_owner()
        ),
    );
    out("buy", s.buy("cape_b").map_or_else(|e| format!("error 409 {e}"), |_| "ok".to_string()));
    out("buyRefused", s.buy("cape_c").map_or_else(|e| format!("error 409 {e}"), |_| "ok".to_string()));
    s.skin_uploaded(DASHED, b"PNG-uploaded");
    out("head", String::from_utf8_lossy(&net.heads.skin(DASHED).wait().unwrap()));
    out("baseUrl", opt(&server.base_url()));
    macro_rules! server_call {
        ($name:expr, $e:expr) => {
            call_status($name, $e.map_err(|e| (i32::from(e.status), e.message)))
        };
    }
    server_call!("plusStatus", server.plus_status().map(|v| compact(&v)));
    server_call!("plusToken", server.plus_token().map(|v| compact(&v)));
    server_call!("plusAddons", server.plus_addons().map(|v| compact(&v)));
    server_call!("addonJar", server.plus_addon_jar("26.2").map(|b| String::from_utf8_lossy(&b).into_owned()));
    server_call!("builds", server.tester_builds().map(|v| compact(&Value::Array(v))));
    let target = PathBuf::from(std::env::var("HOME").unwrap()).join("work").join("tester.jar");
    let last = std::cell::Cell::new(0.0);
    server_call!(
        "download",
        server
            .tester_download("1.0", "t.jar", 5, &target, &|p| last.set(p))
            .map(|_| format!("{} {}", std::fs::read_to_string(&target).unwrap(), java_double(last.get())))
    );
    server_call!("report", server.send_report(&json!({"kind": "bug"})));
    server.game_ended();
    std::thread::sleep(Duration::from_millis(500));
}

fn share(net: &Net) {
    let dir = PathBuf::from(std::env::var("HOME").unwrap()).join("clips");
    let meta: Value =
        serde_json::from_str("{\"seconds\":1.5,\"width\":320,\"height\":240,\"fps\":30,\"trigger\":\"hot key\"}").unwrap();
    let one = |name: &'static str, clip: &str, meta: Option<&Value>, from: f64, to: f64| {
        let (tx, rx) = channel();
        net.clips.share(
            dir.join(clip),
            meta.cloned(),
            from,
            to,
            Arc::new(move |p: String| {
                out(name, if p.starts_with("Couldn't share: FFmpeg failed") { "Couldn't share: FFmpeg failed".to_string() } else { p })
            }),
            move |s| {
                out(&format!("{name}Done"), s.map_or("none".to_string(), |s| format!("{} {} {}", s.id, s.url, s.expires_at)));
                let _ = tx.send(());
            },
        );
        rx.recv().unwrap();
    };
    one("signedOut", "a.mp4", Some(&meta), -1.0, -1.0);
    net.gate_set_token("fake-session-token");
    one("whole", "a.mp4", Some(&meta), -1.0, -1.0);
    out("sidecar", std::fs::read_to_string(dir.join("a.json")).unwrap());
    one("trimmed", "b.mp4", Some(&meta), 0.2, 1.0);
    out("trimmedSidecar", dir.join("b.json").exists());
    one("refused", "b.mp4", None, -1.0, -1.0);
    one("missing", "nope.mp4", None, 0.1, 0.5);
    out("left", std::fs::read_dir(dir.join(".share")).unwrap().count());
}
