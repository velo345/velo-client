//! `sandbox/Coop`: party co-op for Velo World over the Velo relay. Messages are JSON lines.

use crate::json::{compact, object};
use serde_json::Value;
use std::collections::{HashMap, VecDeque};
use std::io::{self, BufRead, BufReader, Read, Write};
use std::net::{Shutdown, TcpStream, ToSocketAddrs};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, MutexGuard};
use std::time::Duration;

pub const RELAY_HOST: &str = "api.velo-client.com";
pub const RELAY_PORT: u16 = 25600;

#[derive(Clone)]
struct Peer {
    id: String,
    socket: Arc<Mutex<TcpStream>>,
    /// To tell apart a re-connected guest from the stream it replaces.
    serial: u64,
}

struct Inner {
    host: bool,
    token: String,
    relay: (String, u16),
    alive: AtomicBool,
    control: Mutex<Option<TcpStream>>,
    peers: Mutex<HashMap<String, Peer>>,
    inbox: Mutex<VecDeque<Value>>,
    serial: std::sync::atomic::AtomicU64,
}

#[derive(Clone)]
pub struct Coop(Arc<Inner>);

fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(|e| e.into_inner())
}

impl Coop {
    fn new(host: bool, token: &str, relay: (String, u16)) -> Coop {
        Coop(Arc::new(Inner {
            host,
            token: token.to_string(),
            relay,
            alive: AtomicBool::new(true),
            control: Mutex::default(),
            peers: Mutex::default(),
            inbox: Mutex::default(),
            serial: Default::default(),
        }))
    }

    /// The relay from the `-Dvelo.arcadeRelay*` switches, else Velo's.
    pub fn relay(props: &crate::core::Props) -> (String, u16) {
        (props.arcade_relay.clone().unwrap_or_else(|| RELAY_HOST.into()), props.arcade_relay_port.unwrap_or(RELAY_PORT))
    }

    pub fn is_host(&self) -> bool {
        self.0.host
    }

    pub fn alive(&self) -> bool {
        self.0.alive.load(Ordering::SeqCst)
    }

    pub fn peer_count(&self) -> usize {
        lock(&self.0.peers).len()
    }

    /// Opens the host side (blocking). Never log the token.
    pub fn host(token: &str, relay: (String, u16)) -> io::Result<Coop> {
        let coop = Coop::new(true, token, relay);
        let mut socket = coop.open()?;
        socket.write_all(format!("ARCADE HOST {token}\n").as_bytes())?;
        let answer = read_line(&mut socket)?;
        if !answer.as_deref().is_some_and(|a| a.starts_with("OK")) {
            return Err(io::Error::other(answer.unwrap_or_else(|| "relay closed".into())));
        }
        socket.set_read_timeout(None)?;
        let reader = socket.try_clone()?;
        let mut pinger = socket.try_clone()?;
        *lock(&coop.0.control) = Some(socket);
        let host = coop.clone();
        std::thread::Builder::new().name("velo-arcade-host".into()).spawn(move || host.control_loop(reader))?;
        let ping = coop.clone();
        std::thread::Builder::new().name("velo-arcade-ping".into()).spawn(move || {
            while ping.alive() {
                std::thread::sleep(Duration::from_secs(25));
                let _guard = lock(&ping.0.control);
                if pinger.write_all(b"PING\n").is_err() {
                    drop(_guard);
                    ping.close();
                }
            }
        })?;
        Ok(coop)
    }

    /// Connects to the party leader's game (blocking).
    pub fn join(token: &str, relay: (String, u16)) -> io::Result<Coop> {
        let coop = Coop::new(false, token, relay);
        let mut socket = coop.open()?;
        socket.write_all(format!("ARCADE JOIN {token}\n").as_bytes())?;
        let answer = read_line(&mut socket)?;
        if !answer.as_deref().is_some_and(|a| a.starts_with("OK")) {
            return Err(io::Error::other(answer.map_or_else(|| "relay closed".into(), |a| a.replace("ERR ", ""))));
        }
        socket.set_read_timeout(None)?;
        let peer = coop.add_peer("host", socket.try_clone()?);
        let guest = coop.clone();
        std::thread::Builder::new().name("velo-arcade-guest".into()).spawn(move || guest.read_loop(peer, socket))?;
        Ok(coop)
    }

    fn open(&self) -> io::Result<TcpStream> {
        let (host, port) = &self.0.relay;
        let all: Vec<_> = (host.as_str(), *port).to_socket_addrs()?.collect();
        let address = all.iter().find(|a| a.is_ipv4()).or_else(|| all.first()).ok_or_else(|| io::Error::other("unresolved address"))?;
        let socket = TcpStream::connect_timeout(address, Duration::from_secs(6))?;
        socket.set_nodelay(true)?;
        socket.set_read_timeout(Some(Duration::from_secs(12)))?;
        Ok(socket)
    }

    fn add_peer(&self, id: &str, socket: TcpStream) -> Peer {
        let serial = self.0.serial.fetch_add(1, Ordering::SeqCst);
        let peer = Peer { id: id.to_string(), socket: Arc::new(Mutex::new(socket)), serial };
        lock(&self.0.peers).insert(id.to_string(), peer.clone());
        peer
    }

    fn control_loop(&self, mut socket: TcpStream) {
        while self.alive() {
            let Ok(Some(line)) = read_line(&mut socket) else { break };
            let parts: Vec<&str> = line.splitn(4, ' ').collect();
            if parts[0] == "OPEN" && parts.len() >= 3 {
                let stream = parts[1].to_string();
                let uuid = parts[2].to_string();
                let name = parts.get(3).map_or_else(|| uuid.clone(), |n| n.to_string());
                let this = self.clone();
                std::thread::spawn(move || this.accept(&stream, &uuid, &name));
            }
        }
        self.close();
    }

    fn accept(&self, stream: &str, uuid: &str, name: &str) {
        // a guest that didn't make it is simply not there
        let accepted = (|| -> io::Result<(Peer, TcpStream)> {
            let mut data = self.open()?;
            data.write_all(format!("ARCADE DATA {} {stream}\n", self.0.token).as_bytes())?;
            data.set_read_timeout(None)?;
            if let Some(old) = lock(&self.0.peers).remove(uuid) {
                close_quietly(&old.socket);
            }
            let writer = data.try_clone()?;
            Ok((self.add_peer(uuid, writer), data))
        })();
        let Ok((peer, data)) = accepted else { return };
        lock(&self.0.inbox).push_back(object([("t", "_join".into()), ("_from", uuid.into()), ("name", name.into())]));
        self.read_loop(peer, data);
    }

    fn read_loop(&self, peer: Peer, socket: TcpStream) {
        let mut reader = BufReader::new(socket.try_clone().unwrap_or(socket));
        let mut line = Vec::new();
        while self.alive() {
            line.clear();
            match reader.read_until(b'\n', &mut line) {
                Ok(0) | Err(_) => break,
                Ok(_) => {}
            }
            if line.len() > 2_000_000 {
                continue;
            }
            // a broken line is skipped
            if let Ok(Value::Object(mut message)) = serde_json::from_str(&String::from_utf8_lossy(&line)) {
                message.insert("_from".into(), peer.id.clone().into());
                lock(&self.0.inbox).push_back(Value::Object(message));
            }
        }
        {
            let mut peers = lock(&self.0.peers);
            if peers.get(&peer.id).is_some_and(|p| p.serial == peer.serial) {
                peers.remove(&peer.id);
            }
        }
        close_quietly(&peer.socket);
        lock(&self.0.inbox).push_back(object([("t", "_leave".into()), ("_from", peer.id.into())]));
        if !self.0.host {
            self.0.alive.store(false, Ordering::SeqCst);
        }
    }

    fn peers(&self) -> Vec<Peer> {
        lock(&self.0.peers).values().cloned().collect()
    }

    /// Host: to every guest. Guest: to the host.
    pub fn send(&self, message: &Value) {
        let bytes = format!("{}\n", compact(message));
        for peer in self.peers() {
            deliver(&peer, bytes.as_bytes());
        }
    }

    pub fn send_to(&self, peer_id: &str, message: &Value) {
        let peer = lock(&self.0.peers).get(peer_id).cloned();
        if let Some(peer) = peer {
            deliver(&peer, format!("{}\n", compact(message)).as_bytes());
        }
    }

    /// Host: to every guest except one.
    pub fn send_except(&self, peer_id: &str, message: &Value) {
        let bytes = format!("{}\n", compact(message));
        for peer in self.peers().into_iter().filter(|p| p.id != peer_id) {
            deliver(&peer, bytes.as_bytes());
        }
    }

    /// Host: lets go of a guest.
    pub fn drop_peer(&self, peer_id: &str) {
        if let Some(peer) = lock(&self.0.peers).remove(peer_id) {
            close_quietly(&peer.socket);
        }
    }

    pub fn drain(&self) -> Vec<Value> {
        lock(&self.0.inbox).drain(..).collect()
    }

    pub fn close(&self) {
        self.0.alive.store(false, Ordering::SeqCst);
        if let Some(control) = lock(&self.0.control).as_ref() {
            let _ = control.shutdown(Shutdown::Both);
        }
        for (_, peer) in lock(&self.0.peers).drain() {
            close_quietly(&peer.socket);
        }
    }
}

fn deliver(peer: &Peer, bytes: &[u8]) {
    let mut socket = lock(&peer.socket);
    if socket.write_all(bytes).and_then(|_| socket.flush()).is_err() {
        let _ = socket.shutdown(Shutdown::Both);
    }
}

fn close_quietly(socket: &Mutex<TcpStream>) {
    let _ = lock(socket).shutdown(Shutdown::Both);
}

/// One line, byte by byte so nothing after it is taken; None at the end of the stream.
fn read_line(input: &mut impl Read) -> io::Result<Option<String>> {
    let mut line = String::new();
    let mut byte = [0u8];
    loop {
        if input.read(&mut byte)? == 0 {
            return Ok((!line.is_empty()).then(|| line.trim().to_string()));
        }
        if byte[0] == b'\n' {
            return Ok(Some(line.trim().to_string()));
        }
        if line.len() > 512 {
            return Err(io::Error::other("line too long"));
        }
        line.push(byte[0] as char);
    }
}
