//! The browser sign-in's own parts (no Java class yet): PKCE, the authorize address and the one-shot loopback
//! listener Microsoft redirects the browser to (`http://localhost:<port>?code=..&state=..`).

use super::microsoft::Cancel;
use super::session::{now_millis, AuthError};
use base64::engine::general_purpose::URL_SAFE_NO_PAD;
use base64::Engine;
use sha2::{Digest, Sha256};
use std::io::{self, Read, Write};
use std::net::{Ipv4Addr, Ipv6Addr, SocketAddr, TcpListener, TcpStream};
use std::time::Duration;
use velo_core::modrinth::encode;

pub const AUTHORIZE_URL: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize";
/// How long the listener waits for the browser.
pub const TIMEOUT_MILLIS: i64 = 5 * 60 * 1000;
/// The browser's accounts are listed, one click signs in.
pub const PICK_ACCOUNT: &str = "select_account";
/// Microsoft asks for the email again, whatever the browser is signed in to.
pub const OTHER_ACCOUNT: &str = "login";

/// 32 random bytes as URL-safe base64 (43 characters): the PKCE verifier and the `state`.
pub fn random_token() -> io::Result<String> {
    let mut bytes = [0u8; 32];
    getrandom::fill(&mut bytes).map_err(|e| io::Error::other(e.to_string()))?;
    Ok(URL_SAFE_NO_PAD.encode(bytes))
}

/// The S256 code challenge of a verifier (RFC 7636 4.2).
pub fn challenge(verifier: &str) -> String {
    URL_SAFE_NO_PAD.encode(Sha256::digest(verifier.as_bytes()))
}

/// Exactly the registered `http://localhost` plus the port (Azure ignores the port of a localhost redirect, not the
/// path), so no trailing slash; the browser still asks for `GET /?code=..`.
pub fn redirect_uri(port: u16) -> String {
    format!("http://localhost:{port}")
}

/// `prompt`: [`PICK_ACCOUNT`] or [`OTHER_ACCOUNT`].
pub fn authorize_url(client_id: &str, scope: &str, redirect_uri: &str, state: &str, challenge: &str, prompt: &str) -> String {
    format!(
        "{AUTHORIZE_URL}?client_id={}&response_type=code&redirect_uri={}&response_mode=query&scope={}&state={}\
         &code_challenge={}&code_challenge_method=S256&prompt={prompt}",
        encode(client_id),
        encode(redirect_uri),
        encode(scope).replace('+', "%20"),
        encode(state),
        encode(challenge)
    )
}

/// What came back on the redirect.
#[derive(Debug, PartialEq)]
pub enum Callback {
    Code(String),
    /// `error` and `error_description` from Microsoft.
    Error(String, String),
}

/// `%XX` and `+` decoding of one query value.
pub fn percent_decode(value: &str) -> String {
    let bytes = value.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        match bytes[i] {
            b'+' => out.push(b' '),
            b'%' if i + 2 < bytes.len() && bytes[i + 1].is_ascii_hexdigit() && bytes[i + 2].is_ascii_hexdigit() => {
                let hex = |b: u8| (b as char).to_digit(16).unwrap_or(0) as u8;
                out.push(hex(bytes[i + 1]) << 4 | hex(bytes[i + 2]));
                i += 2;
            }
            b => out.push(b),
        }
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

fn query_value(query: &str, key: &str) -> Option<String> {
    query.split('&').find_map(|pair| {
        let (k, v) = pair.split_once('=').unwrap_or((pair, ""));
        (percent_decode(k) == key).then(|| percent_decode(v))
    })
}

/// Reads the request line `GET /?query HTTP/1.1`: `Some(query)` for the redirect, `None` for anything else
/// (`/favicon.ico`, other methods, garbage).
pub fn redirect_query(request_line: &str) -> Option<&str> {
    let mut parts = request_line.split(' ');
    let (method, target) = (parts.next()?, parts.next()?);
    if method != "GET" {
        return None;
    }
    let (path, query) = target.split_once('?').unwrap_or((target, ""));
    (path == "/").then_some(query)
}

/// The redirect's query, checked against the `state` this sign-in sent. `None`: not a sign-in answer, or one for
/// another state (a page on this PC guessing the port) - ignored.
pub fn parse_callback(query: &str, state: &str) -> Option<Callback> {
    if query_value(query, "state").as_deref() != Some(state) {
        return None;
    }
    if let Some(error) = query_value(query, "error") {
        return Some(Callback::Error(error, query_value(query, "error_description").unwrap_or_default()));
    }
    query_value(query, "code").filter(|c| !c.is_empty()).map(Callback::Code)
}

/// Microsoft's error, said for a player.
pub fn error_message(error: &str, description: &str) -> String {
    match error {
        "access_denied" => "Sign-in was cancelled in the browser.".into(),
        "consent_required" | "interaction_required" => "Microsoft needs you to finish signing in in the browser - please try again.".into(),
        "temporarily_unavailable" | "server_error" => "Microsoft sign-in is having trouble right now - please try again in a minute.".into(),
        _ => {
            // the description starts with an AADSTS code and carries a trace id on later lines
            let first = description.lines().next().unwrap_or("").trim();
            if first.is_empty() {
                format!("Microsoft sign-in failed: {error}")
            } else {
                format!("Microsoft sign-in failed: {first}")
            }
        }
    }
}

/// The listener: 127.0.0.1 on a free port, and [::1] on the same port when it's free (browsers may resolve
/// `localhost` to either). Never any other address.
pub struct Loopback {
    listeners: Vec<TcpListener>,
    pub port: u16,
}

/// The browser's connection, answered once the sign-in is finished.
pub struct Pending(TcpStream);

impl Pending {
    pub fn answer(mut self, page: &str) {
        let response = format!(
            "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {}\r\nCache-Control: no-store\r\n\
             Connection: close\r\n\r\n{page}",
            page.len()
        );
        let _ = self.0.write_all(response.as_bytes());
        let _ = self.0.flush();
    }
}

impl Loopback {
    pub fn bind() -> io::Result<Loopback> {
        let v4 = TcpListener::bind(SocketAddr::from((Ipv4Addr::LOCALHOST, 0)))?;
        let port = v4.local_addr()?.port();
        let mut listeners = vec![v4];
        if let Ok(v6) = TcpListener::bind(SocketAddr::from((Ipv6Addr::LOCALHOST, port))) {
            listeners.push(v6);
        }
        for l in &listeners {
            l.set_nonblocking(true)?;
        }
        Ok(Loopback { listeners, port })
    }

    /// Waits for the redirect with this `state` until `deadline_millis` or a cancel. Other requests get a 404;
    /// a connection that sends nothing (a browser's spare one) is dropped after a second.
    pub fn wait(&self, state: &str, cancel: &Cancel, deadline_millis: i64) -> Result<(Callback, Pending), AuthError> {
        loop {
            if cancel.is_cancelled() {
                return Err(AuthError::interrupted());
            }
            if now_millis() >= deadline_millis {
                return Err(AuthError::new("The sign-in timed out - nothing came back from the browser within 5 minutes."));
            }
            let mut accepted = false;
            for listener in &self.listeners {
                let Ok((stream, _)) = listener.accept() else { continue };
                accepted = true;
                if let Some(found) = handle(stream, state) {
                    return Ok(found);
                }
            }
            if !accepted {
                cancel.sleep(100)?;
            }
        }
    }
}

fn handle(mut stream: TcpStream, state: &str) -> Option<(Callback, Pending)> {
    let _ = stream.set_nonblocking(false);
    let _ = stream.set_read_timeout(Some(Duration::from_millis(1000)));
    let _ = stream.set_write_timeout(Some(Duration::from_secs(5)));
    let mut head = Vec::new();
    let mut buffer = [0u8; 2048];
    while !head.windows(4).any(|w| w == b"\r\n\r\n") && head.len() < 16 * 1024 {
        match stream.read(&mut buffer) {
            Ok(0) | Err(_) => break,
            Ok(n) => head.extend_from_slice(&buffer[..n]),
        }
    }
    let text = String::from_utf8_lossy(&head);
    let line = text.lines().next().unwrap_or("");
    match redirect_query(line).and_then(|q| parse_callback(q, state)) {
        Some(callback) => Some((callback, Pending(stream))),
        None => {
            if !head.is_empty() {
                let _ = stream.write_all(b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
            }
            None
        }
    }
}

fn escape(text: &str) -> String {
    text.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;").replace('"', "&quot;")
}

/// The page the browser shows after the redirect, in the launcher's dark look.
pub fn page(ok: bool, title: &str, message: &str) -> String {
    let (accent, mark) = if ok { ("#7C5CFF", "&#10003;") } else { ("#FF5C7A", "!") };
    format!(
        r#"<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Velo Client - {title}</title><style>
html,body{{margin:0;height:100%;background:#0B0B10;color:#ECECF1;font-family:Inter,"Segoe UI",system-ui,-apple-system,sans-serif}}
body{{display:flex;align-items:center;justify-content:center}}
.card{{width:min(420px,88vw);padding:36px 32px;border-radius:18px;background:#15151C;border:1px solid rgba(255,255,255,.08);
box-shadow:0 24px 60px rgba(0,0,0,.45);text-align:center}}
.mark{{width:56px;height:56px;margin:0 auto 18px;border-radius:50%;display:flex;align-items:center;justify-content:center;
font-size:28px;font-weight:700;color:#fff;background:{accent};box-shadow:0 0 32px {accent}66}}
h1{{margin:0 0 10px;font-size:22px;font-weight:650}}p{{margin:0;color:#A3A3B2;font-size:15px;line-height:1.5}}
.brand{{margin-top:26px;font-size:12px;letter-spacing:.14em;color:#5E5E6E}}
</style></head><body><div class="card"><div class="mark">{mark}</div><h1>{title}</h1><p>{message}</p>
<div class="brand">VELO CLIENT</div></div></body></html>"#,
        title = escape(title),
        message = escape(message),
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn pkce_matches_rfc_7636() {
        assert_eq!(challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"), "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM");
        let a = random_token().unwrap();
        assert_eq!(a.len(), 43);
        assert!(a.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_'));
        assert_ne!(a, random_token().unwrap());
    }

    #[test]
    fn authorize_address() {
        let url = authorize_url("cid", "XboxLive.signin offline_access", &redirect_uri(51234), "st", "ch", PICK_ACCOUNT);
        assert!(authorize_url("cid", "s", "r", "st", "ch", OTHER_ACCOUNT).ends_with("&prompt=login"));
        assert_eq!(
            url,
            "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize?client_id=cid&response_type=code\
             &redirect_uri=http%3A%2F%2Flocalhost%3A51234&response_mode=query&scope=XboxLive.signin%20offline_access\
             &state=st&code_challenge=ch&code_challenge_method=S256&prompt=select_account"
        );
    }

    #[test]
    fn decoding() {
        assert_eq!(percent_decode("a+b%2Fc%3d%"), "a b/c=%");
        assert_eq!(percent_decode("M.C5%2D_x%zz"), "M.C5-_x%zz");
    }

    #[test]
    fn callbacks() {
        assert_eq!(redirect_query("GET /?code=x&state=s HTTP/1.1"), Some("code=x&state=s"));
        assert_eq!(redirect_query("GET /favicon.ico HTTP/1.1"), None);
        assert_eq!(redirect_query("POST /?code=x HTTP/1.1"), None);
        assert_eq!(parse_callback("code=M.C5%2Dab&state=s", "s"), Some(Callback::Code("M.C5-ab".into())));
        assert_eq!(parse_callback("code=abc&state=other", "s"), None);
        assert_eq!(parse_callback("code=abc", "s"), None);
        assert_eq!(parse_callback("state=s", "s"), None);
        assert_eq!(
            parse_callback("error=access_denied&error_description=The+user+has+denied&state=s", "s"),
            Some(Callback::Error("access_denied".into(), "The user has denied".into()))
        );
        assert_eq!(error_message("access_denied", ""), "Sign-in was cancelled in the browser.");
        assert_eq!(error_message("invalid_request", "AADSTS50011: bad redirect\r\nTrace ID: 1"), "Microsoft sign-in failed: AADSTS50011: bad redirect");
    }

    #[test]
    fn page_escapes() {
        let html = page(false, "Sign-in failed", "<script>x</script> & more");
        assert!(html.contains("&lt;script&gt;x&lt;/script&gt; &amp; more"));
        assert!(!html.contains("<script>"));
    }

    fn send(port: u16, text: &str) -> String {
        let mut s = TcpStream::connect((Ipv4Addr::LOCALHOST, port)).unwrap();
        s.write_all(text.as_bytes()).unwrap();
        let mut answer = String::new();
        let _ = s.read_to_string(&mut answer);
        answer
    }

    #[test]
    fn loopback_end_to_end() {
        let server = Loopback::bind().unwrap();
        assert!(server.listeners.iter().all(|l| l.local_addr().unwrap().ip().is_loopback()));
        let port = server.port;
        let browser = std::thread::spawn(move || {
            // a spare connection that never says anything, the favicon, a wrong state, then the real redirect
            let idle = TcpStream::connect((Ipv4Addr::LOCALHOST, port)).unwrap();
            let favicon = send(port, "GET /favicon.ico HTTP/1.1\r\nHost: localhost\r\n\r\n");
            let wrong = send(port, "GET /?code=evil&state=nope HTTP/1.1\r\nHost: localhost\r\n\r\n");
            let real = send(port, "GET /?code=M.good&state=s1 HTTP/1.1\r\nHost: localhost\r\n\r\n");
            drop(idle);
            (favicon, wrong, real)
        });
        let cancel = Cancel::default();
        let (callback, pending) = server.wait("s1", &cancel, now_millis() + 20_000).unwrap();
        assert_eq!(callback, Callback::Code("M.good".into()));
        pending.answer(&page(true, "You're signed in", "Go back to Velo."));
        let (favicon, wrong, real) = browser.join().unwrap();
        assert!(favicon.starts_with("HTTP/1.1 404"));
        assert!(wrong.starts_with("HTTP/1.1 404"));
        assert!(real.starts_with("HTTP/1.1 200") && real.contains("You're signed in"));
    }

    #[test]
    fn loopback_cancel_and_timeout() {
        let server = Loopback::bind().unwrap();
        let cancel = Cancel::default();
        let c = cancel.clone();
        std::thread::spawn(move || {
            std::thread::sleep(Duration::from_millis(150));
            c.cancel();
        });
        let e = server.wait("s", &cancel, now_millis() + 20_000).err().unwrap();
        assert!(e.cancelled);
        let e = server.wait("s", &Cancel::default(), now_millis() - 1).err().unwrap();
        assert!(e.message.contains("timed out"));
    }
}
