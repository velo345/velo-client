//! The updater's GET requests, behind a trait so a gate can answer them.

use std::io::{self, Read};
use std::time::Duration;

pub struct Response {
    pub status: u16,
    /// Lower-case names.
    pub headers: Vec<(String, String)>,
    pub body: Box<dyn Read + Send>,
}

impl Response {
    pub fn header(&self, name: &str) -> Option<&str> {
        self.headers.iter().find(|(n, _)| n.eq_ignore_ascii_case(name)).map(|(_, v)| v.as_str())
    }

    pub fn text(mut self) -> io::Result<String> {
        let mut out = String::new();
        self.body.read_to_string(&mut out)?;
        Ok(out)
    }
}

pub trait Http: Send + Sync {
    /// Redirects are followed. `timeout` bounds the wait for the answer; a body that delivers nothing for
    /// [`STALL`] fails with `ErrorKind::TimedOut`.
    fn get(&self, url: &str, headers: &[(&str, String)], timeout: Duration) -> io::Result<Response>;
}

pub const STALL: Duration = Duration::from_secs(30);

pub struct Ureq;

impl Http for Ureq {
    fn get(&self, url: &str, headers: &[(&str, String)], timeout: Duration) -> io::Result<Response> {
        let agent: ureq::Agent = ureq::Agent::config_builder()
            .timeout_connect(Some(Duration::from_secs(10)))
            .timeout_recv_response(Some(timeout))
            .timeout_per_read(Some(STALL))
            .http_status_as_error(false)
            // byte ranges and sizes must be those of the file itself
            .accept_encoding(ureq::config::AutoHeaderValue::None)
            .user_agent(ureq::config::AutoHeaderValue::None)
            .build()
            .into();
        let mut request = agent.get(url);
        for (name, value) in headers {
            request = request.header(*name, value);
        }
        // keep the ureq error inside, so LaunchErrors / Connectivity can tell what it was
        let response = request.call().map_err(|e| match e {
            ureq::Error::Io(io) => io,
            other => io::Error::other(other),
        })?;
        let status = response.status().as_u16();
        let headers = response.headers().iter().map(|(n, v)| (n.as_str().to_string(), v.to_str().unwrap_or("").to_string())).collect();
        Ok(Response { status, headers, body: Box::new(response.into_body().into_reader()) })
    }
}
