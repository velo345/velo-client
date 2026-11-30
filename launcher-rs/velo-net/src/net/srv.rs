//! `ServerPinger.resolveSrv` (JNDI's DNS provider in Java): the first `_minecraft._tcp.<host>` record, or None.

#[cfg(not(windows))]
pub fn resolve(host: &str) -> Option<(String, u16)> {
    let config = std::fs::read_to_string("/etc/resolv.conf").ok()?;
    let servers = config.lines().filter_map(|l| {
        let mut words = l.split_whitespace();
        (words.next() == Some("nameserver")).then(|| words.next()).flatten()
    });
    for server in servers {
        let Ok(ip) = server.parse::<std::net::IpAddr>() else { continue };
        if let Some(answer) = query(std::net::SocketAddr::new(ip, 53), host) {
            return answer;
        }
    }
    None
}

/// None: this server didn't answer (try the next). Some(None): it answered, without a record.
#[cfg(not(windows))]
fn query(server: std::net::SocketAddr, host: &str) -> Option<Option<(String, u16)>> {
    let name = format!("_minecraft._tcp.{host}");
    let id = (std::process::id() as u16) ^ (std::time::UNIX_EPOCH.elapsed().ok()?.subsec_nanos() as u16);
    let mut packet = id.to_be_bytes().to_vec();
    packet.extend_from_slice(&[0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0]);
    for label in name.trim_end_matches('.').split('.') {
        if label.is_empty() || label.len() > 63 {
            return Some(None);
        }
        packet.push(label.len() as u8);
        packet.extend_from_slice(label.as_bytes());
    }
    packet.extend_from_slice(&[0, 0, 33, 0, 1]);

    let bind = if server.is_ipv4() { "0.0.0.0:0" } else { "[::]:0" };
    let socket = std::net::UdpSocket::bind(bind).ok()?;
    socket.set_read_timeout(Some(std::time::Duration::from_millis(1500))).ok()?;
    socket.connect(server).ok()?;
    socket.send(&packet).ok()?;
    let mut answer = [0u8; 4096];
    let length = socket.recv(&mut answer).ok()?;
    let answer = &answer[..length];
    if answer.len() < 12 || answer[..2] != id.to_be_bytes() {
        return None;
    }
    Some(first_srv(answer))
}

#[cfg(not(windows))]
fn first_srv(message: &[u8]) -> Option<(String, u16)> {
    let word = |at: usize| -> Option<u16> { Some(u16::from_be_bytes([*message.get(at)?, *message.get(at + 1)?])) };
    let (questions, answers) = (word(4)?, word(6)?);
    if message[3] & 0x0F != 0 {
        return None;
    }
    let mut at = 12;
    for _ in 0..questions {
        at = name_at(message, at)?.1 + 4;
    }
    for _ in 0..answers {
        at = name_at(message, at)?.1;
        let (kind, length) = (word(at)?, usize::from(word(at + 8)?));
        at += 10;
        if kind == 33 {
            // priority, weight, port, target
            let port = word(at + 4)?;
            let target = name_at(message, at + 6)?.0;
            return (!target.is_empty()).then_some((target, port));
        }
        at += length;
    }
    None
}

/// A possibly compressed domain name, and where the data after it starts.
#[cfg(not(windows))]
fn name_at(message: &[u8], start: usize) -> Option<(String, usize)> {
    let (mut at, mut end, mut name, mut jumps) = (start, None, Vec::new(), 0);
    loop {
        let length = usize::from(*message.get(at)?);
        if length == 0 {
            return Some((name.join("."), end.unwrap_or(at + 1)));
        }
        if length & 0xC0 == 0xC0 {
            end.get_or_insert(at + 2);
            at = ((length & 0x3F) << 8) | usize::from(*message.get(at + 1)?);
            jumps += 1;
            if jumps > 16 {
                return None;
            }
            continue;
        }
        name.push(String::from_utf8_lossy(message.get(at + 1..at + 1 + length)?).into_owned());
        at += 1 + length;
    }
}

/// Windows: `DnsQuery_W` (what the system resolver would answer).
#[cfg(windows)]
pub fn resolve(host: &str) -> Option<(String, u16)> {
    use std::ffi::c_void;

    #[repr(C)]
    struct Record {
        next: *mut Record,
        name: *const u16,
        kind: u16,
        data_length: u16,
        flags: u32,
        ttl: u32,
        reserved: u32,
        // DNS_SRV_DATAW
        target: *const u16,
        priority: u16,
        weight: u16,
        port: u16,
        pad: u16,
    }

    #[link(name = "dnsapi")]
    extern "system" {
        fn DnsQuery_W(name: *const u16, kind: u16, options: u32, extra: *mut c_void, result: *mut *mut Record, reserved: *mut c_void) -> i32;
        fn DnsFree(data: *mut c_void, free_type: u32);
    }

    let name: Vec<u16> = format!("_minecraft._tcp.{host}").encode_utf16().chain(Some(0)).collect();
    let mut records: *mut Record = std::ptr::null_mut();
    // SAFETY: `name` is zero terminated; the list is read within its own links and freed once.
    unsafe {
        if DnsQuery_W(name.as_ptr(), 33, 0, std::ptr::null_mut(), &mut records, std::ptr::null_mut()) != 0 {
            return None;
        }
        let mut found = None;
        let mut current = records;
        while !current.is_null() {
            let record = &*current;
            if record.kind == 33 && !record.target.is_null() {
                let length = (0..).take_while(|&i| *record.target.add(i) != 0).count();
                let target = String::from_utf16_lossy(std::slice::from_raw_parts(record.target, length));
                let target = target.trim_end_matches('.').to_string();
                if !target.is_empty() {
                    found = Some((target, record.port));
                }
                break;
            }
            current = record.next;
        }
        if !records.is_null() {
            DnsFree(records.cast(), 1);
        }
        found
    }
}
