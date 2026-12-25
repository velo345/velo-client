//! `net/ServerPinger`: the standard Server List Ping, with the `_minecraft._tcp` SRV lookup for port 25565.

use super::motd::{self, Segment};
use super::srv;
use crate::json;
use serde_json::Value;
use std::io::{self, Read, Write};
use std::net::{SocketAddr, TcpStream, ToSocketAddrs};
use std::time::{Duration, Instant};

const TIMEOUT: Duration = Duration::from_millis(4000);
const MAX_ANSWER: i32 = 8 * 1024 * 1024;

#[derive(Clone, Debug)]
pub struct PingResult {
    pub motd: Vec<Segment>,
    pub online_players: i32,
    pub max_players: i32,
    pub version_name: String,
    pub latency_millis: u64,
    /// The base64 of the server's favicon PNG, without the `data:image/png;base64,` prefix.
    pub favicon_png_base64: Option<String>,
}

fn invalid(message: impl Into<String>) -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, message.into())
}

/// IPv4 first, as the JVM picks.
fn resolve(host: &str, port: u16) -> io::Result<SocketAddr> {
    let bare = host.strip_prefix('[').and_then(|h| h.strip_suffix(']')).unwrap_or(host);
    let all: Vec<SocketAddr> = (bare, port).to_socket_addrs()?.collect();
    all.iter().find(|a| a.is_ipv4()).or_else(|| all.first()).copied().ok_or_else(|| io::Error::other("unresolved address"))
}

pub fn ping(host: &str, port: u16) -> io::Result<PingResult> {
    let start = Instant::now();
    // The port box always holds a number, so SRV is tried exactly when it is the default one.
    let target = if port == 25565 { srv::resolve(host) } else { None };
    let address = match &target {
        Some((srv_host, srv_port)) => resolve(srv_host, *srv_port)?,
        None => resolve(host, port)?,
    };
    let mut socket = TcpStream::connect_timeout(&address, TIMEOUT)?;
    socket.set_read_timeout(Some(TIMEOUT))?;
    socket.set_write_timeout(Some(TIMEOUT))?;

    // The typed host (not the SRV target) goes in the handshake: proxies route on it.
    write_packet(&mut socket, &handshake_packet(host, address.port()))?;
    write_packet(&mut socket, &[0x00])?;

    let _length = read_var_int(&mut socket)?;
    let packet_id = read_var_int(&mut socket)?;
    if packet_id != 0x00 {
        return Err(invalid(format!("Unexpected packet id {packet_id}")));
    }
    let text = read_string(&mut socket)?;
    let latency_millis = start.elapsed().as_millis() as u64;

    let root = velo_core::modinfo::lenient_json(&text).filter(Value::is_object).ok_or_else(|| invalid("Bad status answer"))?;
    let motd = motd::parse(root.get("description"));
    let count = |key: &str| root.get("players").and_then(|p| p.get(key)).and_then(json::as_int).unwrap_or(0);
    let version_name = root.get("version").and_then(|v| v.get("name")).and_then(json::as_string).unwrap_or_else(|| "unknown".into());
    let favicon_png_base64 = root
        .get("favicon")
        .and_then(json::as_string)
        .map(|raw| raw.split_once(',').map_or(raw.clone(), |(_, rest)| rest.to_string()));
    Ok(PingResult { motd, online_players: count("online"), max_players: count("max"), version_name, latency_millis, favicon_png_base64 })
}

fn handshake_packet(host: &str, port: u16) -> Vec<u8> {
    let mut data = vec![0x00];
    write_var_int(&mut data, -1);
    write_var_int(&mut data, host.len() as i32);
    data.extend_from_slice(host.as_bytes());
    data.extend_from_slice(&port.to_be_bytes());
    write_var_int(&mut data, 1);
    data
}

fn write_packet(out: &mut TcpStream, payload: &[u8]) -> io::Result<()> {
    let mut framed = Vec::with_capacity(payload.len() + 5);
    write_var_int(&mut framed, payload.len() as i32);
    framed.extend_from_slice(payload);
    out.write_all(&framed)?;
    out.flush()
}

fn write_var_int(out: &mut Vec<u8>, value: i32) {
    let mut value = value as u32;
    loop {
        if value & !0x7F == 0 {
            out.push(value as u8);
            return;
        }
        out.push((value & 0x7F) as u8 | 0x80);
        value >>= 7;
    }
}

fn read_var_int(input: &mut impl Read) -> io::Result<i32> {
    let mut result = 0u32;
    let mut position = 0;
    loop {
        let mut byte = [0u8];
        input.read_exact(&mut byte)?;
        result |= u32::from(byte[0] & 0x7F) << position;
        if byte[0] & 0x80 == 0 {
            return Ok(result as i32);
        }
        position += 7;
        if position >= 32 {
            return Err(invalid("VarInt too big"));
        }
    }
}

fn read_string(input: &mut impl Read) -> io::Result<String> {
    let length = read_var_int(input)?;
    if !(0..=MAX_ANSWER).contains(&length) {
        return Err(invalid("Bad string length"));
    }
    let mut bytes = vec![0u8; length as usize];
    input.read_exact(&mut bytes)?;
    Ok(String::from_utf8_lossy(&bytes).into_owned())
}
