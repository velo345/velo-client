//! The two `ModrinthClient` calls the party code makes, sent exactly as Java sends them (User-Agent only, the
//! rate-limit wait of up to 20 s, three tries).

use super::mod_sync::ModLookup;
use crate::http::{Client, Redirect, Request};
use std::time::Duration;
use velo_core::modrinth::{encode, ProjectVersion};

const API_BASE: &str = "https://api.modrinth.com/v2";
const USER_AGENT: &str = "VeloClientLauncher/1.0 (github.com/veloclient - contact via repo issues)";

pub struct ModrinthHttp {
    client: Client,
}

impl Default for ModrinthHttp {
    fn default() -> Self {
        Self { client: Client::secs(15, Redirect::Never) }
    }
}

impl ModrinthHttp {
    /// `ModrinthClient.send`: waits out 429 up to three times.
    fn get(&self, url: &str) -> Result<String, String> {
        for attempt in 0.. {
            let request = Request::get(url).header("User-Agent", USER_AGENT).timeout_secs(20);
            let response = self.client.send(request).map_err(|e| e.message)?;
            if response.status == 429 && attempt < 3 {
                let wait = ["X-Ratelimit-Reset", "Retry-After"]
                    .iter()
                    .find_map(|h| response.header(h))
                    .map_or(5, |v| v.trim().parse::<i64>().unwrap_or(5));
                std::thread::sleep(Duration::from_secs(wait.clamp(1, 20) as u64));
                continue;
            }
            if response.status >= 400 {
                return Err(format!("HTTP {} from Modrinth: {url}", response.status));
            }
            return response.text().map_err(|e| e.message);
        }
        unreachable!("the loop returns")
    }
}

impl ModLookup for ModrinthHttp {
    fn version_by_sha1(&self, sha1: &str) -> Option<ProjectVersion> {
        let text = self.get(&format!("{API_BASE}/version_file/{}?algorithm=sha1", encode(sha1))).ok()?;
        crate::json::from_value(&serde_json::from_str(&text).ok()?).ok()
    }

    /// `ModrinthClient.versions(slug, mc, "mod", "fabric")`.
    fn versions(&self, project: &str, mc: &str) -> Result<Vec<ProjectVersion>, String> {
        let url = format!(
            "{API_BASE}/project/{}/version?game_versions={}&loaders={}",
            encode(project),
            encode(&format!("[\"{mc}\"]")),
            encode("[\"fabric\"]")
        );
        let value: serde_json::Value = serde_json::from_str(&self.get(&url)?).map_err(|e| e.to_string())?;
        value.as_array().ok_or("not a list")?.iter().map(|v| crate::json::from_value(v).map_err(|e| e.to_string())).collect()
    }
}
