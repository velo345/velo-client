//! Mirrors `Coop` and `RemoteSkins`: party co-op for Velo World, hosted by the party leader's launcher like Essential
//! does it. Both sides only ever connect out - to the Velo relay (the one World Hosting uses), which checks that
//! everyone is in the same party and then just passes the bytes along. Messages are JSON lines.
//!
//! The game talks to a `CoopLink` and a `Social` (the launcher's party / account state); `TcpCoop` is the real link.

use crate::gson::{self, Object};
use std::collections::{HashMap, VecDeque};
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpStream, ToSocketAddrs};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

/// One side of a party game: the host talks to every guest, a guest talks to the host.
pub trait CoopLink: Send {
    fn is_host(&self) -> bool;
    fn alive(&self) -> bool;
    fn peer_count(&self) -> usize;
    /// Host: to every guest. Guest: to the host.
    fn send(&mut self, msg: &Object);
    fn send_to(&mut self, peer: &str, msg: &Object);
    /// Host: to every guest except one.
    fn send_except(&mut self, peer: &str, msg: &Object);
    /// Host: lets go of a guest.
    fn drop_peer(&mut self, peer: &str);
    /// Everything that arrived since the last call (`_join` / `_leave` are made up by the link).
    fn drain(&mut self) -> Vec<Object>;
    fn close(&mut self);
}

#[derive(Debug, Clone, PartialEq)]
pub struct PartyState {
    /// The members' uuids as the server wrote them.
    pub members: Vec<String>,
    pub leader: String,
}

/// The launcher's account and party state (`LauncherSocial`) plus what the arcade fetches over the network.
pub trait Social: Send + Sync {
    fn party(&self) -> Option<PartyState>;
    fn session_token(&self) -> Option<String>;
    fn my_uuid(&self) -> Option<String>;
    /// `RemoteSkins.myName()`
    fn my_name(&self) -> String {
        "Player".into()
    }
    fn is_party_leader(&self) -> bool {
        match (self.party(), self.my_uuid()) {
            (Some(p), Some(me)) => me == p.leader,
            _ => false,
        }
    }
    /// Blocking: opens the host side (`leader`) or joins the leader's game. Called off the game thread.
    fn connect(&self, leader: bool, token: &str) -> Result<Box<dyn CoopLink>, String> {
        let _ = (leader, token);
        Err("no network".into())
    }
    /// `RemoteSkins.fetch`: {png, slim} or none (default skin / offline). Blocking.
    fn fetch_skin(&self, uuid: &str) -> Option<(Vec<u8>, bool)> {
        let _ = uuid;
        None
    }
}

/// No account, no party: the arcade runs alone.
pub struct NoSocial;

impl Social for NoSocial {
    fn party(&self) -> Option<PartyState> {
        None
    }
    fn session_token(&self) -> Option<String> {
        None
    }
    fn my_uuid(&self) -> Option<String> {
        None
    }
}

// ------------------------------------------------------------------ the TCP link

pub fn relay_host() -> String {
    std::env::var("VELO_ARCADE_RELAY").unwrap_or_else(|_| "api.velo-client.com".into())
}

pub fn relay_port() -> u16 {
    std::env::var("VELO_ARCADE_RELAY_PORT").ok().and_then(|p| p.parse().ok()).unwrap_or(25600)
}

struct Peer {
    id: String,
    stream: Mutex<TcpStream>,
}

type Peers = Arc<Mutex<HashMap<String, Arc<Peer>>>>;
type Inbox = Arc<Mutex<VecDeque<Object>>>;

pub struct TcpCoop {
    host: bool,
    alive: Arc<AtomicBool>,
    control: Option<TcpStream>,
    peers: Peers,
    inbox: Inbox,
}

fn open(addr: &(String, u16)) -> std::io::Result<TcpStream> {
    let target = (addr.0.as_str(), addr.1).to_socket_addrs()?.next().ok_or_else(|| std::io::Error::other("no address"))?;
    let s = TcpStream::connect_timeout(&target, Duration::from_secs(6))?;
    s.set_nodelay(true)?;
    s.set_read_timeout(Some(Duration::from_secs(12)))?;
    Ok(s)
}

/// The relay's text lines are short; Java reads them byte by byte and trims.
fn read_line(s: &mut impl Read) -> std::io::Result<Option<String>> {
    let mut sb: Vec<u8> = Vec::new();
    let mut byte = [0u8; 1];
    loop {
        if s.read(&mut byte)? == 0 {
            return Ok(if sb.is_empty() { None } else { Some(latin1(&sb)) });
        }
        if byte[0] == b'\n' {
            return Ok(Some(latin1(&sb).trim().to_string()));
        }
        if sb.len() > 512 {
            return Err(std::io::Error::other("line too long"));
        }
        sb.push(byte[0]);
    }
}

fn latin1(b: &[u8]) -> String {
    b.iter().map(|&c| c as char).collect()
}

impl TcpCoop {
    fn new(host: bool) -> TcpCoop {
        TcpCoop { host, alive: Arc::new(AtomicBool::new(true)), control: None, peers: Default::default(), inbox: Default::default() }
    }

    /// Opens the host side (blocking; call off the game thread).
    pub fn host(token: &str) -> std::io::Result<TcpCoop> {
        TcpCoop::host_at(token, (relay_host(), relay_port()))
    }

    pub fn host_at(token: &str, addr: (String, u16)) -> std::io::Result<TcpCoop> {
        let mut coop = TcpCoop::new(true);
        let mut socket = open(&addr)?;
        socket.write_all(format!("ARCADE HOST {token}\n").as_bytes())?;
        socket.flush()?;
        let answer = read_line(&mut socket)?;
        match answer {
            Some(a) if a.starts_with("OK") => {}
            Some(a) => return Err(std::io::Error::other(a)),
            None => return Err(std::io::Error::other("relay closed")),
        }
        socket.set_read_timeout(None)?;
        let control = socket.try_clone()?;
        coop.control = Some(socket.try_clone()?);
        let (alive, peers, inbox, token) = (coop.alive.clone(), coop.peers.clone(), coop.inbox.clone(), token.to_string());
        let reader = control;
        let a2 = addr.clone();
        std::thread::Builder::new().name("velo-arcade-host".into()).spawn({
            let (alive, peers, inbox) = (alive.clone(), peers.clone(), inbox.clone());
            move || control_loop(reader, alive, peers, inbox, token, a2)
        })?;
        let ping_socket = Arc::new(Mutex::new(socket));
        let ping_alive = alive.clone();
        std::thread::Builder::new().name("velo-arcade-ping".into()).spawn(move || {
            let mut waited = 0;
            while ping_alive.load(Ordering::SeqCst) {
                std::thread::sleep(Duration::from_millis(250));
                waited += 250;
                if waited >= 25_000 {
                    waited = 0;
                    let ok = ping_socket.lock().unwrap().write_all(b"PING\n").is_ok();
                    if !ok {
                        ping_alive.store(false, Ordering::SeqCst);
                    }
                }
            }
        })?;
        Ok(coop)
    }

    /// Connects to the party leader's game (blocking).
    pub fn join(token: &str) -> std::io::Result<TcpCoop> {
        TcpCoop::join_at(token, (relay_host(), relay_port()))
    }

    pub fn join_at(token: &str, addr: (String, u16)) -> std::io::Result<TcpCoop> {
        let coop = TcpCoop::new(false);
        let mut socket = open(&addr)?;
        socket.write_all(format!("ARCADE JOIN {token}\n").as_bytes())?;
        socket.flush()?;
        let answer = read_line(&mut socket)?;
        match answer {
            Some(a) if a.starts_with("OK") => {}
            Some(a) => return Err(std::io::Error::other(a.replace("ERR ", ""))),
            None => return Err(std::io::Error::other("relay closed")),
        }
        socket.set_read_timeout(None)?;
        let peer = Arc::new(Peer { id: "host".into(), stream: Mutex::new(socket.try_clone()?) });
        coop.peers.lock().unwrap().insert("host".into(), peer.clone());
        let (alive, peers, inbox) = (coop.alive.clone(), coop.peers.clone(), coop.inbox.clone());
        std::thread::Builder::new().name("velo-arcade-guest".into()).spawn(move || read_loop(socket, peer, false, alive, peers, inbox))?;
        Ok(coop)
    }

    fn deliver(peer: &Peer, bytes: &[u8]) {
        let mut s = peer.stream.lock().unwrap();
        if s.write_all(bytes).and_then(|_| s.flush()).is_err() {
            let _ = s.shutdown(std::net::Shutdown::Both);
        }
    }
}

fn control_loop(mut socket: TcpStream, alive: Arc<AtomicBool>, peers: Peers, inbox: Inbox, token: String, addr: (String, u16)) {
    while alive.load(Ordering::SeqCst) {
        let Ok(Some(line)) = read_line(&mut socket) else { break };
        let parts: Vec<&str> = line.splitn(4, ' ').collect();
        if parts[0] == "OPEN" && parts.len() >= 3 {
            let (stream, uuid) = (parts[1].to_string(), parts[2].to_string());
            let name = if parts.len() > 3 { parts[3].to_string() } else { uuid.clone() };
            let (alive, peers, inbox, token, addr) = (alive.clone(), peers.clone(), inbox.clone(), token.clone(), addr.clone());
            let _ = std::thread::Builder::new().spawn(move || accept(stream, uuid, name, alive, peers, inbox, token, addr));
        }
    }
    alive.store(false, Ordering::SeqCst);
    let _ = socket.shutdown(std::net::Shutdown::Both);
    peers.lock().unwrap().clear();
}

#[allow(clippy::too_many_arguments)]
fn accept(stream: String, uuid: String, name: String, alive: Arc<AtomicBool>, peers: Peers, inbox: Inbox, token: String, addr: (String, u16)) {
    let Ok(mut data) = open(&addr) else { return };
    if data.write_all(format!("ARCADE DATA {token} {stream}\n").as_bytes()).and_then(|_| data.flush()).is_err() {
        return;
    }
    let _ = data.set_read_timeout(None);
    let Ok(writer) = data.try_clone() else { return };
    let peer = Arc::new(Peer { id: uuid.clone(), stream: Mutex::new(writer) });
    if let Some(old) = peers.lock().unwrap().insert(uuid.clone(), peer.clone()) {
        let _ = old.stream.lock().unwrap().shutdown(std::net::Shutdown::Both);
    }
    let mut joined = Object::new();
    joined.add("t", "_join");
    joined.add("_from", uuid.as_str());
    joined.add("name", name.as_str());
    inbox.lock().unwrap().push_back(joined);
    read_loop(data, peer, true, alive, peers, inbox);
}

fn read_loop(socket: TcpStream, peer: Arc<Peer>, host: bool, alive: Arc<AtomicBool>, peers: Peers, inbox: Inbox) {
    let mut reader = BufReader::new(socket.try_clone().expect("clone"));
    let mut buf: Vec<u8> = Vec::new();
    while alive.load(Ordering::SeqCst) {
        buf.clear();
        match reader.read_until(b'\n', &mut buf) {
            Ok(0) | Err(_) => break,
            Ok(_) => {}
        }
        let line = String::from_utf8_lossy(&buf);
        let line = line.trim_end_matches(['\n', '\r']);
        if line.chars().count() > 2_000_000 {
            continue;
        }
        if let Ok(mut msg) = gson::parse_object(line) {
            msg.add("_from", peer.id.as_str());
            inbox.lock().unwrap().push_back(msg);
        }
    }
    {
        let mut map = peers.lock().unwrap();
        if map.get(&peer.id).map_or(false, |p| Arc::ptr_eq(p, &peer)) {
            map.remove(&peer.id);
        }
    }
    let _ = socket.shutdown(std::net::Shutdown::Both);
    let mut left = Object::new();
    left.add("t", "_leave");
    left.add("_from", peer.id.as_str());
    inbox.lock().unwrap().push_back(left);
    if !host {
        alive.store(false, Ordering::SeqCst);
    }
}

impl CoopLink for TcpCoop {
    fn is_host(&self) -> bool {
        self.host
    }

    fn alive(&self) -> bool {
        self.alive.load(Ordering::SeqCst)
    }

    fn peer_count(&self) -> usize {
        self.peers.lock().unwrap().len()
    }

    fn send(&mut self, msg: &Object) {
        let bytes = format!("{msg}\n").into_bytes();
        let peers: Vec<Arc<Peer>> = self.peers.lock().unwrap().values().cloned().collect();
        for p in peers {
            TcpCoop::deliver(&p, &bytes);
        }
    }

    fn send_to(&mut self, peer: &str, msg: &Object) {
        let p = self.peers.lock().unwrap().get(peer).cloned();
        if let Some(p) = p {
            TcpCoop::deliver(&p, format!("{msg}\n").as_bytes());
        }
    }

    fn send_except(&mut self, peer: &str, msg: &Object) {
        let bytes = format!("{msg}\n").into_bytes();
        let peers: Vec<Arc<Peer>> = self.peers.lock().unwrap().values().cloned().collect();
        for p in peers {
            if p.id != peer {
                TcpCoop::deliver(&p, &bytes);
            }
        }
    }

    fn drop_peer(&mut self, peer: &str) {
        if let Some(p) = self.peers.lock().unwrap().remove(peer) {
            let _ = p.stream.lock().unwrap().shutdown(std::net::Shutdown::Both);
        }
    }

    fn drain(&mut self) -> Vec<Object> {
        self.inbox.lock().unwrap().drain(..).collect()
    }

    fn close(&mut self) {
        self.alive.store(false, Ordering::SeqCst);
        if let Some(c) = self.control.take() {
            let _ = c.shutdown(std::net::Shutdown::Both);
        }
        for (_, p) in self.peers.lock().unwrap().drain() {
            let _ = p.stream.lock().unwrap().shutdown(std::net::Shutdown::Both);
        }
    }
}

// ------------------------------------------------------------------ party members' skins

/// `RemoteSkins.fetch`: a party member's skin from Mojang's profile service (read-only GETs). {png, slim} or none.
pub fn fetch_skin_from_mojang(uuid: &str) -> Option<(Vec<u8>, bool)> {
    use base64::Engine as _;
    let id = uuid.replace('-', "");
    let agent: ureq::Agent = ureq::Agent::config_builder().timeout_global(Some(Duration::from_secs(10))).build().into();
    let mut profile = agent.get(&format!("https://sessionserver.mojang.com/session/minecraft/profile/{id}")).call().ok()?;
    if profile.status() != 200 {
        return None;
    }
    let json = gson::parse_object(&profile.body_mut().read_to_string().ok()?).ok()?;
    for property in json.array("properties").ok()? {
        let p = property.as_object().ok()?;
        if p.str("name").ok()? != "textures" {
            continue;
        }
        let decoded = base64::engine::general_purpose::STANDARD.decode(p.str("value").ok()?).ok()?;
        let textures = gson::parse_object(&String::from_utf8(decoded).ok()?).ok()?;
        let textures = textures.object("textures").ok()?;
        let skin = textures.object("SKIN").ok()?;
        let slim = skin.object("metadata").ok().and_then(|m| m.str("model").ok().map(|s| s == "slim")).unwrap_or(false);
        let url = skin.str("url").ok()?.replace("http://", "https://");
        let png = agent.get(&url).call().ok()?.body_mut().read_to_vec().ok()?;
        return Some((png, slim));
    }
    None
}
