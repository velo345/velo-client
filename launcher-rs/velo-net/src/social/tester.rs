//! `social/TesterApi`: the tester programme's server side. Blocking.

use crate::core::Core;
use crate::http::{Body, Client, Redirect, Request, Response};
use crate::json::{self, compact, object};
use serde_json::{json, Value};
use std::fmt;
use std::io::{Read, Write};
use std::path::Path;
use std::sync::Arc;
use std::time::Duration;
use velo_core::modrinth::encode;

#[derive(Clone, Debug)]
pub struct TesterError {
    pub status: i32,
    pub message: String,
}

impl TesterError {
    fn new(status: i32, message: impl Into<String>) -> Self {
        Self { status, message: message.into() }
    }
}

impl fmt::Display for TesterError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.message)
    }
}

impl std::error::Error for TesterError {}

impl From<std::io::Error> for TesterError {
    fn from(e: std::io::Error) -> Self {
        TesterError::new(0, e.to_string())
    }
}

fn unreachable() -> TesterError {
    TesterError::new(0, "Couldn't reach the Velo server")
}

pub struct TesterApi {
    core: Arc<Core>,
    client: Client,
}

fn list(answer: Value, key: &str) -> Value {
    answer.get(key).filter(|v| v.is_array()).cloned().unwrap_or_else(|| json!([]))
}

impl TesterApi {
    pub fn new(core: Arc<Core>) -> TesterApi {
        TesterApi { core, client: Client::secs(10, Redirect::Normal) }
    }

    fn request(&self, path: &str, timeout: u64) -> Result<Request, TesterError> {
        let token = self.core.session_token().ok_or_else(|| TesterError::new(401, "Sign in to the Velo Network first"))?;
        let base = self.core.base_url().ok_or_else(unreachable)?;
        Ok(Request::get(format!("{base}{path}"))
            .timeout(Duration::from_secs(timeout))
            .header("Authorization", format!("Bearer {token}")))
    }

    fn posting(&self, path: &str, timeout: u64, body: Body, content_type: Option<&str>) -> Result<Request, TesterError> {
        let mut request = self.request(path, timeout)?;
        if let Some(content_type) = content_type {
            request = request.header("Content-Type", content_type);
        }
        request.method = "POST";
        request.body = body;
        Ok(request)
    }

    fn send(&self, request: Request) -> Result<Value, TesterError> {
        let response = self.client.send(request).map_err(|_| unreachable())?;
        let status = response.status;
        let body = response.text().map_err(|_| unreachable())?;
        let json = serde_json::from_str::<Value>(&body).ok().filter(Value::is_object).unwrap_or_else(|| json!({}));
        if status / 100 != 2 {
            return Err(TesterError::new(status.into(), json::str_of(&json, "error").unwrap_or_else(|| format!("Server error {status}"))));
        }
        Ok(json)
    }

    fn get(&self, path: &str, timeout: u64) -> Result<Value, TesterError> {
        self.send(self.request(path, timeout)?)
    }

    /// `{tester, owner, mine: {version: stat}}`.
    pub fn me(&self) -> Result<Value, TesterError> {
        self.get("/v1/tester/me", 15)
    }

    /// Every build, newest first: `{version, notes, files: [{name, size}]}`.
    pub fn builds(&self) -> Result<Value, TesterError> {
        Ok(list(self.get("/v1/tester/builds", 15)?, "builds"))
    }

    /// Owners: every tester's stats per build.
    pub fn overview(&self) -> Result<Value, TesterError> {
        self.get("/v1/tester/overview", 20)
    }

    fn fetch(&self, path: &str, timeout: u64) -> Result<Response, TesterError> {
        let response = self.client.send(self.request(path, timeout)?).map_err(|e| TesterError::new(0, e.message))?;
        if response.status != 200 {
            let status = response.status;
            return Err(TesterError::new(status.into(), format!("Download failed ({status})")));
        }
        Ok(response)
    }

    /// One build file into `target` (via `.part`); `progress` gets 0..1.
    pub fn download(&self, version: &str, name: &str, size: i64, target: &Path, mut progress: impl FnMut(f64)) -> Result<(), TesterError> {
        let path = format!("/v1/tester/file?version={}&name={}", encode(version), encode(name));
        let response = self.fetch(&path, 20 * 60)?;
        if let Some(parent) = target.parent() {
            std::fs::create_dir_all(parent)?;
        }
        let file_name = target.file_name().unwrap_or_default().to_string_lossy();
        let part = target.with_file_name(format!("{file_name}.part"));
        let mut done = 0u64;
        {
            let mut input = response.reader();
            let mut out = std::fs::File::create(&part)?;
            let mut buffer = vec![0u8; 1 << 16];
            loop {
                let n = input.read(&mut buffer)?;
                if n == 0 {
                    break;
                }
                out.write_all(&buffer[..n])?;
                done += n as u64;
                if size > 0 {
                    progress((done as f64 / size as f64).min(1.0));
                }
            }
        }
        std::fs::rename(&part, target)?;
        Ok(())
    }

    /// Fire and forget: launch / session / seen / feature / feedback.
    pub fn event(self: &Arc<Self>, event: Value) -> std::thread::JoinHandle<()> {
        let this = Arc::clone(self);
        std::thread::spawn(move || {
            // not a tester / offline: nothing to record
            let _ = this
                .posting("/v1/tester/event", 15, Body::Bytes(compact(&event).into_bytes()), Some("application/json"))
                .and_then(|r| this.send(r));
        })
    }

    /// A report from the Tester window; returns its id for `attach`.
    pub fn report(&self, report: &Value) -> Result<String, TesterError> {
        let body = Body::Bytes(compact(&velo_system::scrub::scrub_json(report)).into_bytes());
        let answer = self.send(self.posting("/v1/tester/report", 60, body, Some("application/json"))?)?;
        json::str_of(&answer, "id").ok_or_else(unreachable)
    }

    /// Uploads one screenshot / video for a report.
    pub fn attach(&self, report_id: &str, file: &Path) -> Result<(), TesterError> {
        let name = file.file_name().unwrap_or_default().to_string_lossy();
        let path = format!("/v1/tester/attachment?report={}&name={}", encode(report_id), encode(&name));
        if !file.is_file() {
            // the sign-in check comes first, as in Java
            self.request(&path, 15 * 60)?;
            return Err(TesterError::new(0, format!("File not found: {}", file.display())));
        }
        let request = self.posting(&path, 15 * 60, Body::File(file.to_path_buf()), Some("application/octet-stream"))?;
        self.send(request).map(|_| ())
    }

    /// Owners: every report, newest first.
    pub fn reports(&self) -> Result<Value, TesterError> {
        Ok(list(self.get("/v1/tester/reports", 20)?, "reports"))
    }

    /// Own reports with their state and the team's comments (`read` marks them seen).
    pub fn my_reports(&self, read: bool) -> Result<Value, TesterError> {
        Ok(list(self.get(if read { "/v1/tester/my-reports?read=1" } else { "/v1/tester/my-reports" }, 20)?, "reports"))
    }

    pub fn open_issues(&self) -> Result<Value, TesterError> {
        Ok(list(self.get("/v1/tester/issues", 20)?, "issues"))
    }

    /// "I have this too".
    pub fn me_too(&self, issue: &str, version: &str) -> Result<(), TesterError> {
        let path = format!("/v1/tester/issue/metoo?id={}&version={}", encode(issue), encode(version));
        self.send(self.posting(&path, 20, Body::Empty, None)?).map(|_| ())
    }

    pub fn reply(&self, id: &str, text: &str) -> Result<(), TesterError> {
        let body = Body::Bytes(compact(&object([("id", id.into()), ("text", text.into())])).into_bytes());
        self.send(self.posting("/v1/tester/report/reply", 30, body, Some("application/json"))?).map(|_| ())
    }

    /// Owners: open / fixed / wontfix.
    pub fn report_status(&self, id: &str, status: &str) -> Result<(), TesterError> {
        let path = format!("/v1/tester/report/status?id={}&status={}", encode(id), encode(status));
        self.send(self.posting(&path, 15, Body::Empty, None)?).map(|_| ())
    }

    /// Owners: one file of a report.
    pub fn report_file(&self, id: &str, name: &str, target: &Path) -> Result<(), TesterError> {
        let path = format!("/v1/tester/report/file?id={}&name={}", encode(id), encode(name));
        let response = self.fetch(&path, 10 * 60)?;
        if let Some(parent) = target.parent() {
            std::fs::create_dir_all(parent)?;
        }
        let _ = std::fs::remove_file(target);
        std::io::copy(&mut response.reader(), &mut std::fs::File::create(target)?)?;
        Ok(())
    }

    pub fn event_of(kind: &str, version: &str) -> Value {
        object([("kind", kind.into()), ("version", version.into())])
    }
}
