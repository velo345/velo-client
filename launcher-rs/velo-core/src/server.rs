//! `data/SavedServer` (with its address clean-up) and `data/QuickLaunchStore.Entry`.

use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

pub const DEFAULT_PORT: i32 = 25565;

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct SavedServer {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    pub host: String,
    pub port: i32,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub instance_id: Option<String>,
    #[serde(flatten)]
    pub unknown: Map<String, Value>,
}

/// Java's `String.trim`.
fn trim(s: &str) -> &str {
    s.trim_matches(|c: char| c <= ' ')
}

impl SavedServer {
    /// Cleans up what people type into the address box; run on every load, as Java's record constructor does.
    pub fn normalize(&mut self) {
        let mut cleaned = trim(&self.host);
        if let Some(i) = cleaned.find("://") {
            cleaned = &cleaned[i + 3..];
        }
        if let Some(i) = cleaned.find('/') {
            cleaned = &cleaned[..i];
        }
        let mut embedded = None;
        if let (true, Some(i)) = (cleaned.starts_with('['), cleaned.find("]:")) {
            embedded = Some(&cleaned[i + 2..]);
            cleaned = &cleaned[..i + 1];
        } else if let Some(i) = cleaned.find(':') {
            if i > 0 && cleaned.rfind(':') == Some(i) {
                embedded = Some(&cleaned[i + 1..]);
                cleaned = &cleaned[..i];
            }
        }
        if let Some(Ok(parsed)) = embedded.map(|p| trim(p).parse::<i32>()) {
            if parsed > 0 && parsed < 65536 && (self.port <= 0 || self.port == DEFAULT_PORT) {
                self.port = parsed;
            }
        }
        self.host = cleaned.to_string();
        if self.port <= 0 || self.port > 65535 {
            self.port = DEFAULT_PORT;
        }
    }

    pub fn address(&self) -> String {
        if self.port == DEFAULT_PORT {
            self.host.clone()
        } else {
            format!("{}:{}", self.host, self.port)
        }
    }
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct QuickLaunch {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub instance_id: Option<String>,
    /// None: the profile starts to the title screen.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub server_address: Option<String>,
    pub last_launched_epoch_millis: i64,
    #[serde(flatten)]
    pub unknown: Map<String, Value>,
}

pub const MAX_QUICK_LAUNCH: usize = 6;

/// Most recently launched first, one entry per (profile, server).
pub fn record_launch(entries: &mut Vec<QuickLaunch>, instance_id: &str, server: Option<&str>, now_millis: i64) {
    entries.retain(|e| !(e.instance_id.as_deref() == Some(instance_id) && e.server_address.as_deref() == server));
    entries.insert(
        0,
        QuickLaunch {
            instance_id: Some(instance_id.to_string()),
            server_address: server.map(str::to_string),
            last_launched_epoch_millis: now_millis,
            unknown: Map::new(),
        },
    );
    entries.truncate(MAX_QUICK_LAUNCH);
}

#[cfg(test)]
mod tests {
    use super::*;

    fn clean(host: &str, port: i32) -> (String, i32) {
        let mut s = SavedServer { host: host.into(), port, ..Default::default() };
        s.normalize();
        (s.host, s.port)
    }

    #[test]
    fn addresses() {
        assert_eq!(clean("mc://play.example.net:25566/", 25565), ("play.example.net".into(), 25566));
        assert_eq!(clean(" play.example.net:25566 ", 19132), ("play.example.net".into(), 19132));
        assert_eq!(clean("[::1]:7", 0), ("[::1]".into(), 7));
        assert_eq!(clean("::1", 0), ("::1".into(), 25565));
        assert_eq!(clean("a:b", 70000), ("a".into(), 25565));
    }

    #[test]
    fn quick_launch_keeps_six_newest() {
        let mut list = Vec::new();
        for i in 0..9 {
            record_launch(&mut list, &format!("p{i}"), None, i);
        }
        record_launch(&mut list, "p5", None, 99);
        assert_eq!(list.len(), MAX_QUICK_LAUNCH);
        assert_eq!(list[0].instance_id.as_deref(), Some("p5"));
        assert_eq!(list.iter().filter(|e| e.instance_id.as_deref() == Some("p5")).count(), 1);
    }
}
