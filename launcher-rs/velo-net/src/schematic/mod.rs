//! `schematic/PhantomMarketClient`: read-only search of PhantomMarket's `/api/posts/search` (the one endpoint its
//! robots.txt allows); the picture and the download stay on the site, `post_url` is where to send the player.

use crate::http::{Client, Redirect, Request};
use serde::{Deserialize, Serialize};
use std::io;

const API_BASE: &str = "https://market.phantom-node.com/api";
const SITE_BASE: &str = "https://market.phantom-node.com";
const USER_AGENT: &str = "VeloClientLauncher/1.0 (github.com/veloclient - contact via repo issues)";

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Tag {
    pub name: Option<String>,
    pub slug: Option<String>,
    pub color_hex: Option<String>,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct SearchHit {
    pub title: Option<String>,
    pub slug: Option<String>,
    pub thumbnail: Option<String>,
    pub author_username: Option<String>,
    pub download_count: i64,
    pub view_count: i64,
    pub display_type: Option<String>,
    pub tags: Option<Vec<Tag>>,
}

impl SearchHit {
    /// The absolute CDN URL of `thumbnail`, or None if this post has none.
    pub fn thumbnail_url(&self) -> Option<String> {
        self.thumbnail.as_deref().filter(|t| !t.trim().is_empty()).map(|t| format!("https://cdn.phantom-node.com/{t}"))
    }
}

/// The site's own page for `slug` (singular `/post/`; the plural 404s).
pub fn post_url(slug: &str) -> String {
    format!("{SITE_BASE}/post/{slug}")
}

pub struct PhantomMarketClient {
    client: Client,
}

impl Default for PhantomMarketClient {
    fn default() -> Self {
        Self { client: Client::secs(15, Redirect::Never) }
    }
}

impl PhantomMarketClient {
    /// `query`: free text, blank for "recent". Blocking.
    pub fn search(&self, query: &str) -> io::Result<Vec<SearchHit>> {
        let url = format!("{API_BASE}/posts/search?q={}", velo_core::modrinth::encode(query));
        let response = self.client.send(Request::get(&url).header("User-Agent", USER_AGENT).timeout_secs(20)).map_err(io::Error::other)?;
        if response.status >= 400 {
            return Err(io::Error::other(format!("HTTP {} from PhantomMarket: {url}", response.status)));
        }
        let body: serde_json::Value = serde_json::from_str(&response.text().map_err(io::Error::other)?).map_err(io::Error::other)?;
        let posts = body.get("posts").and_then(|p| p.as_array()).cloned().unwrap_or_default();
        posts.iter().map(|p| crate::json::from_value(p).map_err(io::Error::other)).collect()
    }
}
