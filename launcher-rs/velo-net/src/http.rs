//! `java.net.http.HttpClient` as the launcher uses it: the same default headers, redirect policy, timeouts and
//! failure kinds. One difference that can't be avoided: Java speaks HTTP/2 where a server offers it, this HTTP/1.1.

use std::fmt;
use std::io::Read;
use std::path::PathBuf;
use std::sync::OnceLock;
use std::time::Duration;
use ureq::config::AutoHeaderValue;

/// Java sends this when the code sets no User-Agent of its own; set once at start from the bundled Java's version.
static USER_AGENT: OnceLock<String> = OnceLock::new();

pub fn set_java_version(version: &str) {
    let _ = USER_AGENT.set(format!("Java-http-client/{version}"));
}

fn user_agent() -> &'static str {
    USER_AGENT.get_or_init(|| "Java-http-client/25".to_string())
}

#[cfg(any(feature = "gate-ca", debug_assertions))]
static GATE_CA: OnceLock<Vec<u8>> = OnceLock::new();

/// gate/net only: trust the fake server.
#[cfg(any(feature = "gate-ca", debug_assertions))]
pub fn gate_trust(pem: Vec<u8>) {
    let _ = GATE_CA.set(pem);
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ErrorKind {
    UnknownHost,
    Connect,
    Timeout,
    Reset,
    Interrupted,
    BadUri,
    Other,
}

/// A request that got no answer (Java's `IOException` from `HttpClient.send`).
#[derive(Clone, Debug)]
pub struct HttpError {
    pub kind: ErrorKind,
    pub message: String,
    /// For the network kinds: what `Connectivity.isNetwork` looks for in an error chain.
    cause: Option<std::sync::Arc<std::io::Error>>,
}

impl fmt::Display for HttpError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.message)
    }
}

impl std::error::Error for HttpError {
    fn source(&self) -> Option<&(dyn std::error::Error + 'static)> {
        self.cause.as_deref().map(|e| e as &(dyn std::error::Error + 'static))
    }
}

impl HttpError {
    pub fn new(kind: ErrorKind, message: impl Into<String>) -> Self {
        use std::io::ErrorKind as K;
        let message = message.into();
        let io = match kind {
            ErrorKind::UnknownHost => Some(K::HostUnreachable),
            ErrorKind::Connect => Some(K::ConnectionRefused),
            ErrorKind::Timeout => Some(K::TimedOut),
            _ => None,
        };
        let cause = io.map(|io| std::sync::Arc::new(std::io::Error::new(io, message.clone())));
        Self { kind, message, cause }
    }

    fn from_io(error: &std::io::Error) -> Self {
        use std::io::ErrorKind as K;
        let kind = match error.kind() {
            K::ConnectionRefused | K::HostUnreachable | K::NetworkDown => ErrorKind::Connect,
            K::NetworkUnreachable => ErrorKind::Connect,
            K::TimedOut | K::WouldBlock => ErrorKind::Timeout,
            K::ConnectionReset => ErrorKind::Reset,
            _ => ErrorKind::Other,
        };
        let message = if kind == ErrorKind::Reset { "Connection reset".to_string() } else { error.to_string() };
        Self::new(kind, message)
    }

    fn from_ureq(error: ureq::Error) -> Self {
        match error {
            ureq::Error::HostNotFound => Self::new(ErrorKind::UnknownHost, "unresolved address"),
            ureq::Error::Timeout(t) => Self::new(ErrorKind::Timeout, format!("request timed out ({t})")),
            ureq::Error::ConnectionFailed => Self::new(ErrorKind::Connect, "connection failed"),
            ureq::Error::Io(e) => Self::from_io(&e),
            ureq::Error::BadUri(u) => Self::new(ErrorKind::BadUri, u),
            other => Self::new(ErrorKind::Other, other.to_string()),
        }
    }
}

pub enum Body {
    None,
    /// `BodyPublishers.noBody()` on a POST: sends `Content-Length: 0`.
    Empty,
    Bytes(Vec<u8>),
    File(PathBuf),
}

pub struct Request {
    pub method: &'static str,
    pub url: String,
    pub headers: Vec<(&'static str, String)>,
    pub body: Body,
    /// `HttpRequest.timeout`: until the answer starts.
    pub timeout: Option<Duration>,
}

impl Request {
    pub fn get(url: impl Into<String>) -> Self {
        Self { method: "GET", url: url.into(), headers: Vec::new(), body: Body::None, timeout: None }
    }

    pub fn post(url: impl Into<String>, body: Body) -> Self {
        Self { method: "POST", url: url.into(), headers: Vec::new(), body, timeout: None }
    }

    pub fn header(mut self, name: &'static str, value: impl Into<String>) -> Self {
        self.headers.push((name, value.into()));
        self
    }

    pub fn timeout(mut self, timeout: Duration) -> Self {
        self.timeout = Some(timeout);
        self
    }

    pub fn timeout_secs(self, seconds: u64) -> Self {
        self.timeout(Duration::from_secs(seconds))
    }

    pub fn json(self, body: &serde_json::Value) -> Self {
        let mut request = self.header("Content-Type", "application/json");
        request.method = "POST";
        request.body = Body::Bytes(crate::json::compact(body).into_bytes());
        request
    }
}

pub struct Response {
    pub status: u16,
    pub uri: String,
    headers: Vec<(String, String)>,
    body: ureq::Body,
}

impl Response {
    pub fn header(&self, name: &str) -> Option<&str> {
        self.headers.iter().find(|(n, _)| n.eq_ignore_ascii_case(name)).map(|(_, v)| v.as_str())
    }

    pub fn bytes(self) -> Result<Vec<u8>, HttpError> {
        let mut out = Vec::new();
        self.reader().read_to_end(&mut out).map_err(|e| HttpError::from_io(&e))?;
        Ok(out)
    }

    pub fn text(self) -> Result<String, HttpError> {
        Ok(String::from_utf8_lossy(&self.bytes()?).into_owned())
    }

    pub fn reader(self) -> impl Read {
        self.body.into_reader()
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Redirect {
    /// The builder's default.
    Never,
    /// Everything but https to http.
    Normal,
    Always,
}

pub struct Client {
    agent: ureq::Agent,
    redirect: Redirect,
    /// Origins that answered before: the JDK retries a GET once when a kept-alive connection turns out dead.
    reused: std::sync::Mutex<std::collections::HashSet<String>>,
}

impl Client {
    /// `HttpClient.newBuilder().connectTimeout(..)`; `None` is `HttpClient.newHttpClient()`.
    pub fn new(connect_timeout: Option<Duration>, redirect: Redirect) -> Client {
        let config = ureq::Agent::config_builder()
            .timeout_connect(connect_timeout)
            .http_status_as_error(false)
            .max_redirects(0)
            .max_redirects_will_error(false)
            .proxy(None)
            .max_idle_age(Duration::from_secs(30))
            .user_agent(AutoHeaderValue::None)
            .accept(AutoHeaderValue::None)
            .accept_encoding(AutoHeaderValue::None);
        #[cfg(any(feature = "gate-ca", debug_assertions))]
        let config = match GATE_CA.get().and_then(|pem| ureq::tls::Certificate::from_pem(pem).ok()) {
            Some(ca) => config.tls_config(ureq::tls::TlsConfig::builder().root_certs(ureq::tls::RootCerts::new_with_certs(&[ca])).build()),
            None => config,
        };
        // test runs stay off the internet: everything goes to a closed local port
        #[cfg(debug_assertions)]
        let config = match std::env::var_os("VELO_GATE_OFFLINE").and_then(|_| ureq::Proxy::new("http://127.0.0.1:9").ok()) {
            Some(closed) => config.proxy(Some(closed)),
            None => config,
        };
        Client { agent: config.build().into(), redirect, reused: Default::default() }
    }

    pub fn secs(connect_timeout: u64, redirect: Redirect) -> Client {
        Client::new(Some(Duration::from_secs(connect_timeout)), redirect)
    }

    /// One request, with the JDK's single retry of a GET on a dead kept-alive connection.
    fn once(&self, method: &str, url: &str, headers: &[(&'static str, String)], body: &Body, timeout: Option<Duration>) -> Result<Response, HttpError> {
        let key = origin(url).to_string();
        let seen = self.reused.lock().unwrap_or_else(|e| e.into_inner()).contains(&key);
        let mut answer = self.once_raw(method, url, headers, body, timeout);
        if method == "GET" && seen && matches!(&answer, Err(e) if matches!(e.kind, ErrorKind::Reset | ErrorKind::Other)) {
            answer = self.once_raw(method, url, headers, body, timeout);
        }
        if answer.is_ok() {
            self.reused.lock().unwrap_or_else(|e| e.into_inner()).insert(key);
        } else {
            self.reused.lock().unwrap_or_else(|e| e.into_inner()).remove(&key);
        }
        answer
    }

    fn once_raw(&self, method: &str, url: &str, headers: &[(&'static str, String)], body: &Body, timeout: Option<Duration>) -> Result<Response, HttpError> {
        if !(url.starts_with("http://") || url.starts_with("https://")) || url.contains([' ', '"', '<', '>', '{', '}', '|', '\\', '^', '`']) {
            return Err(HttpError::new(ErrorKind::BadUri, format!("Illegal character or scheme in URI: {url}")));
        }
        let mut builder = ureq::http::Request::builder().method(method).uri(url);
        if !headers.iter().any(|(n, _)| n.eq_ignore_ascii_case("user-agent")) {
            builder = builder.header("User-Agent", user_agent());
        }
        for (name, value) in headers {
            builder = builder.header(*name, value);
        }
        macro_rules! run {
            ($body:expr) => {{
                let request = builder.body($body).map_err(|e| HttpError::new(ErrorKind::BadUri, e.to_string()))?;
                let configured = self
                    .agent
                    .configure_request(request)
                    .timeout_send_request(timeout)
                    .timeout_send_body(timeout)
                    .timeout_recv_response(timeout)
                    .build();
                self.agent.run(configured)
            }};
        }
        let answer = match body {
            Body::None => run!(()),
            Body::Empty => run!(Vec::<u8>::new()),
            Body::Bytes(bytes) => run!(bytes.as_slice()),
            Body::File(path) => run!(std::fs::File::open(path).map_err(|e| HttpError::from_io(&e))?),
        }
        .map_err(HttpError::from_ureq)?;
        let (parts, body) = answer.into_parts();
        let headers = parts
            .headers
            .iter()
            .map(|(n, v)| (n.as_str().to_string(), String::from_utf8_lossy(v.as_bytes()).into_owned()))
            .collect();
        Ok(Response { status: parts.status.as_u16(), uri: url.to_string(), headers, body })
    }

    /// `HttpClient.send`: any status is an answer.
    pub fn send(&self, request: Request) -> Result<Response, HttpError> {
        let Request { mut method, mut url, headers, mut body, timeout } = request;
        let mut headers = headers;
        for _ in 0..5 {
            let response = self.once(method, &url, &headers, &body, timeout)?;
            if self.redirect == Redirect::Never || !matches!(response.status, 301 | 302 | 303 | 307 | 308) {
                return Ok(response);
            }
            let Some(target) = response.header("location").map(|l| resolve(&url, l)) else {
                return Ok(response);
            };
            if self.redirect == Redirect::Normal && url.starts_with("https:") && target.starts_with("http:") {
                return Ok(response);
            }
            let to_get = response.status == 303 && method != "GET" || matches!(response.status, 301 | 302) && method == "POST";
            if to_get {
                method = "GET";
                body = Body::None;
                headers.retain(|(n, _)| !n.eq_ignore_ascii_case("content-type"));
            }
            // the JDK drops Authorization when the redirect leaves the origin (scheme, host, port)
            if origin(&url) != origin(&target) {
                headers.retain(|(n, _)| !n.eq_ignore_ascii_case("authorization"));
            }
            url = target;
        }
        self.once(method, &url, &headers, &body, timeout)
    }
}

fn origin(url: &str) -> &str {
    let start = url.find("://").map_or(0, |i| i + 3);
    &url[..url[start..].find('/').map_or(url.len(), |i| i + start)]
}

/// `URI.resolve` for a Location header.
fn resolve(base: &str, location: &str) -> String {
    if location.starts_with("http://") || location.starts_with("https://") {
        return location.to_string();
    }
    let scheme_end = base.find("://").map_or(0, |i| i + 3);
    if let Some(rest) = location.strip_prefix("//") {
        return format!("{}{rest}", &base[..scheme_end]);
    }
    let path_start = base[scheme_end..].find('/').map_or(base.len(), |i| i + scheme_end);
    if location.starts_with('/') {
        return format!("{}{location}", &base[..path_start]);
    }
    let path = base.split(['?', '#']).next().unwrap_or(base);
    match path.rfind('/') {
        Some(i) if i >= path_start => format!("{}{location}", &path[..=i]),
        _ => format!("{path}/{location}"),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::auth::AuthError;
    use velo_system::connectivity::{is_network, keep_account};

    /// Real failures must read as "no network" to velo-system's `Connectivity`, as Java's exception types do.
    #[test]
    fn network_failures_are_recognised() {
        let client = Client::secs(2, Redirect::Never);
        // nothing listens on port 1
        let refused = client.send(Request::get("http://127.0.0.1:1/")).err().expect("refused");
        assert!(is_network(&refused), "{refused:?}");
        let unknown = client.send(Request::get("http://nowhere.invalid/")).err().expect("unknown host");
        assert!(is_network(&unknown), "{unknown:?}");
        // accepts, never answers
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let url = format!("http://{}/", listener.local_addr().unwrap());
        let slow = client.send(Request::get(url).timeout_secs(1)).err().expect("timeout");
        assert!(is_network(&slow), "{slow:?}");
        let mut wrapped = AuthError::new("Network error talking to nowhere.invalid");
        wrapped.cause = Some(unknown);
        assert!(is_network(&wrapped) && keep_account(&wrapped));
        assert!(!is_network(&HttpError::new(ErrorKind::Other, "no")));
    }
}
