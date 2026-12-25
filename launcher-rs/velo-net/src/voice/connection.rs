//! Mirrors `voice/VoiceConnection` (game client): one party voice session - the HTTPS key exchange
//! (`/v1/voice/join`), then encrypted UDP to the relay: audio and keepalives out, audio, pongs and kicks in.

use super::crypto::{self, Opener, Sealer};
use crate::social::LauncherSocial;
use base64::Engine as _;
use serde_json::{json, Value};
use std::net::{ToSocketAddrs, UdpSocket};
use std::sync::atomic::{AtomicBool, AtomicI64, AtomicU32, Ordering};
use std::sync::{Arc, Mutex};
use std::thread::JoinHandle;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

pub enum Event {
    /// `speaker` = uuid without dashes; `launcher` = they talk from the launcher.
    Audio { speaker: String, seq: u32, end: bool, launcher: bool, opus: Vec<u8> },
    Kicked(String),
}

pub struct JoinError {
    /// HTTP status (0 = no answer / not signed in)
    pub status: u16,
    pub message: String,
}

pub struct Connection {
    socket: UdpSocket,
    sealer: Mutex<Sealer>,
    open: Arc<AtomicBool>,
    last_pong: Arc<AtomicI64>,
    last_ping_at: Arc<AtomicI64>,
    rtt: Arc<AtomicI64>,
    mates: Arc<AtomicU32>,
    pub keepalive_millis: u64,
    receiver: Mutex<Option<JoinHandle<()>>>,
}

fn now_millis() -> i64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as i64).unwrap_or(0)
}

impl Connection {
    /// Joins party voice as `kind` ("launcher") and opens the UDP path; `listener` runs on the receive thread.
    pub fn open(
        social: &LauncherSocial,
        kind: &str,
        flags: u8,
        listener: impl Fn(Event) + Send + 'static,
    ) -> Result<Connection, JoinError> {
        let bad = |message: &str| JoinError { status: 0, message: message.to_string() };
        let mine = crypto::new_key_pair().ok_or_else(|| bad("No X25519 here"))?;
        let b64 = base64::engine::general_purpose::STANDARD;
        let body = json!({ "key": b64.encode(mine.public), "kind": kind, "flags": flags });
        let r = social.voice_join(&body).map_err(|(status, message)| JoinError { status, message })?;
        let handshake = move || -> Option<(u64, ([u8; 32], [u8; 32]), String, u16, u64)> {
            let session = u64::from_str_radix(r.get("session")?.as_str()?, 16).ok()?;
            let server_key = b64.decode(r.get("key")?.as_str()?).ok()?;
            let host = r.get("host")?.as_str()?.to_string();
            let port = u16::try_from(r.get("port")?.as_u64()?).ok()?;
            let keepalive = r.get("keepalive").and_then(Value::as_u64).unwrap_or(2000);
            let keys = crypto::session_keys(mine, &server_key, session)?;
            Some((session, keys, host, port, keepalive))
        };
        let (session, (c2s, s2c), host, port, keepalive) = handshake().ok_or_else(|| bad("Bad voice handshake"))?;
        let relay = (host.as_str(), port)
            .to_socket_addrs()
            .ok()
            .and_then(|mut a| a.find(|a| a.is_ipv4()).or_else(|| (host.as_str(), port).to_socket_addrs().ok()?.next()))
            .ok_or_else(|| bad("Can't find the voice server"))?;
        let bind = if relay.is_ipv4() { "0.0.0.0:0" } else { "[::]:0" };
        let socket = UdpSocket::bind(bind).map_err(|e| bad(&e.to_string()))?;
        socket.connect(relay).map_err(|e| bad(&e.to_string()))?;
        socket.set_read_timeout(Some(Duration::from_secs(1))).map_err(|e| bad(&e.to_string()))?;
        let sealer = Sealer::new(&c2s, crypto::SALT_C2S, session).ok_or_else(|| bad("Bad voice key"))?;
        let mut opener = Opener::new(&s2c, crypto::SALT_S2C).ok_or_else(|| bad("Bad voice key"))?;

        let open = Arc::new(AtomicBool::new(true));
        let last_pong = Arc::new(AtomicI64::new(0));
        let last_ping_at = Arc::new(AtomicI64::new(0));
        let rtt = Arc::new(AtomicI64::new(-1));
        let mates = Arc::new(AtomicU32::new(0));
        let recv = socket.try_clone().map_err(|e| bad(&e.to_string()))?;
        let (o, lp, lpa, rt, m) = (open.clone(), last_pong.clone(), last_ping_at.clone(), rtt.clone(), mates.clone());
        let receiver = std::thread::Builder::new()
            .name("velo-voice-net".into())
            .spawn(move || {
                let mut buffer = [0u8; 2048];
                while o.load(Ordering::Relaxed) {
                    let length = match recv.recv(&mut buffer) {
                        Ok(n) => n,
                        Err(_) => continue,
                    };
                    let Some(plain) = opener.open(&buffer[..length]) else { continue };
                    match buffer[2] {
                        crypto::S_AUDIO if plain.len() >= 21 => {
                            let speaker: String = plain[..16].iter().map(|b| format!("{b:02x}")).collect();
                            let seq = u32::from_be_bytes([plain[16], plain[17], plain[18], plain[19]]);
                            let flags = plain[20];
                            listener(Event::Audio { speaker, seq, end: flags & 1 != 0, launcher: flags & 2 != 0, opus: plain[21..].to_vec() });
                        }
                        crypto::S_PONG => {
                            let now = now_millis();
                            if plain.len() >= 17 {
                                m.store(plain[16] as u32, Ordering::Relaxed);
                            }
                            let sent = lpa.load(Ordering::Relaxed);
                            rt.store(if sent > 0 { now - sent } else { -1 }, Ordering::Relaxed);
                            lp.store(now, Ordering::Relaxed);
                        }
                        crypto::S_KICK => {
                            o.store(false, Ordering::Relaxed);
                            listener(Event::Kicked(String::from_utf8_lossy(&plain).into_owned()));
                        }
                        _ => {}
                    }
                }
            })
            .map_err(|e| bad(&e.to_string()))?;
        Ok(Connection {
            socket,
            sealer: Mutex::new(sealer),
            open,
            last_pong,
            last_ping_at,
            rtt,
            mates,
            keepalive_millis: keepalive,
            receiver: Mutex::new(Some(receiver)),
        })
    }

    fn send(&self, kind: u8, plain: &[u8]) {
        if !self.open.load(Ordering::Relaxed) {
            return;
        }
        let packet = self.sealer.lock().unwrap_or_else(|e| e.into_inner()).seal(kind, plain);
        // lossy by design; the keepalive notices a dead path
        let _ = self.socket.send(&packet);
    }

    pub fn send_audio(&self, seq: u32, end: bool, opus: &[u8]) {
        let mut plain = Vec::with_capacity(5 + opus.len());
        plain.extend_from_slice(&seq.to_be_bytes());
        plain.push(end as u8);
        plain.extend_from_slice(opus);
        self.send(crypto::AUDIO, &plain);
    }

    pub fn keepalive(&self, flags: u8) {
        self.last_ping_at.store(now_millis(), Ordering::Relaxed);
        self.send(crypto::PING, &[flags]);
    }

    pub fn healthy(&self) -> bool {
        self.is_open() && now_millis() - self.last_pong.load(Ordering::Relaxed) < (self.keepalive_millis as i64 * 3).max(6000)
    }

    pub fn ever_answered(&self) -> bool {
        self.last_pong.load(Ordering::Relaxed) > 0
    }

    pub fn is_open(&self) -> bool {
        self.open.load(Ordering::Relaxed)
    }

    pub fn rtt(&self) -> i64 {
        self.rtt.load(Ordering::Relaxed)
    }

    pub fn mates(&self) -> u32 {
        self.mates.load(Ordering::Relaxed)
    }

    pub fn shutdown(&self) {
        if self.is_open() {
            self.send(crypto::BYE, &[]);
        }
        self.open.store(false, Ordering::Relaxed);
        if let Some(handle) = self.receiver.lock().unwrap_or_else(|e| e.into_inner()).take() {
            let _ = handle.join();
        }
    }
}

impl Drop for Connection {
    fn drop(&mut self) {
        self.open.store(false, Ordering::Relaxed);
    }
}
