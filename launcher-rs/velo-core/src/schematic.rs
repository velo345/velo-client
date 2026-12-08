//! `schematic/PhantomMarketClient`, `SchematicMatch` and `SchematicMatchCache`. Only the search endpoint the site's
//! robots.txt allows is ever called; the user goes to the post page for the download.

use crate::{download, gson, modrinth};
use anyhow::{bail, Context, Result};
use indexmap::IndexMap;
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};
use std::time::Duration;

const API_BASE: &str = "https://market.phantom-node.com/api";
const SITE_BASE: &str = "https://market.phantom-node.com";
const USER_AGENT: &str = "VeloClientLauncher/1.0 (github.com/veloclient - contact via repo issues)";

#[derive(Clone, Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Tag {
    pub name: Option<String>,
    pub slug: Option<String>,
    pub color_hex: Option<String>,
}

#[derive(Clone, Debug, Default, Deserialize)]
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
    pub fn thumbnail_url(&self) -> Option<String> {
        let t = self.thumbnail.as_deref().filter(|t| !crate::files::strip(t).is_empty())?;
        Some(format!("https://cdn.phantom-node.com/{t}"))
    }
}

/// The site's post page (singular `/post/<slug>`).
pub fn post_url(slug: &str) -> String {
    format!("{SITE_BASE}/post/{slug}")
}

/// `query` empty for "recent" browsing.
pub fn search(query: &str) -> Result<Vec<SearchHit>> {
    let url = format!("{API_BASE}/posts/search?q={}", modrinth::encode(query));
    let mut response = download::agent(Duration::from_secs(20))
        .get(&url)
        .header("User-Agent", USER_AGENT)
        .call()
        .context("Interrupted contacting PhantomMarket")?;
    let status = response.status().as_u16();
    if status >= 400 {
        bail!("HTTP {status} from PhantomMarket: {url}");
    }
    parse_search(&response.body_mut().with_config().limit(32 * 1024 * 1024).read_to_string()?)
}

pub fn parse_search(body: &str) -> Result<Vec<SearchHit>> {
    let response: serde_json::Value = serde_json::from_str(body)?;
    let object = response.as_object().context("not a JSON object")?;
    match object.get("posts") {
        None => Ok(Vec::new()),
        Some(posts) => posts.as_array().context("posts is not a list")?.iter().map(|p| Ok(gson::from_str(&p.to_string())?)).collect(),
    }
}

/// A best-effort identification of a local schematic file.
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct SchematicMatch {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub title: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub thumbnail_url: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub post_url: Option<String>,
    pub found: bool,
}

/// By file name. `fresh`: the folder had no cache yet, so Java would hold these in a HashMap, whose order is what
/// ends up in the file.
#[derive(Clone, Debug, Default)]
pub struct Matches {
    pub entries: IndexMap<String, SchematicMatch>,
    pub fresh: bool,
}

fn file(folder: &Path) -> PathBuf {
    folder.join(".velo-schematic-matches.json")
}

pub fn load(folder: &Path) -> Matches {
    match std::fs::read_to_string(file(folder)).ok().and_then(|t| gson::from_str(&t).ok()) {
        Some(entries) => Matches { entries, fresh: false },
        None => Matches { entries: IndexMap::new(), fresh: true },
    }
}

pub fn save(folder: &Path, matches: &Matches) {
    let ordered;
    let entries = if matches.fresh {
        ordered = crate::data::wear::hash_map_order(&matches.entries, 0);
        &ordered
    } else {
        &matches.entries
    };
    // best effort: a failed write only means re-matching next time
    if let Ok(mut text) = gson::to_string(entries) {
        // Java writes this one compactly
        if let Ok(value) = serde_json::from_str::<serde_json::Value>(&text) {
            text = compact_html_safe(&value);
        }
        let _ = crate::files::write_in(&file(folder), text);
    }
}

/// `new GsonBuilder().create()`: compact, HTML escaping on, nulls left out.
pub(crate) fn compact_html_safe(value: &serde_json::Value) -> String {
    let mut copy = value.clone();
    gson::strip_nulls(&mut copy);
    let text = gson::compact(&copy).unwrap_or_default();
    text.chars().fold(String::with_capacity(text.len()), |mut out, c| {
        match c {
            '<' => out.push_str("\\u003c"),
            '>' => out.push_str("\\u003e"),
            '&' => out.push_str("\\u0026"),
            '=' => out.push_str("\\u003d"),
            '\'' => out.push_str("\\u0027"),
            _ => out.push(c),
        }
        out
    })
}

/// Lowercases, strips the extension, folds `_-.` into spaces, drops other non-alphanumerics, collapses spaces.
pub fn normalize(name_or_title: &str) -> String {
    let stem = name_or_title.rfind('.').map_or(name_or_title, |i| &name_or_title[..i]);
    let spaced: String = stem.to_lowercase().chars().map(|c| if matches!(c, '_' | '-' | '.') { ' ' } else { c }).collect();
    spaced
        .chars()
        .filter(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || *c == ' ')
        .collect::<String>()
        .split(' ')
        .filter(|w| !w.is_empty())
        .collect::<Vec<_>>()
        .join(" ")
}

/// Only an exact normalized title match counts. A network failure is an error, not a cached "no match".
pub fn identify(file_name: &str) -> Result<SchematicMatch> {
    let target = normalize(file_name);
    if target.is_empty() {
        return Ok(SchematicMatch::default());
    }
    for hit in search(&target)? {
        if hit.title.as_deref().map(normalize).as_deref() == Some(target.as_str()) {
            return Ok(SchematicMatch {
                thumbnail_url: hit.thumbnail_url(),
                post_url: hit.slug.as_deref().map(post_url),
                title: hit.title,
                found: true,
            });
        }
    }
    Ok(SchematicMatch::default())
}

// ---- Velo's community schematics (`/v1/schematics` on the Velo server) ----

/// One shared schematic.
#[derive(Clone, Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Shared {
    pub id: String,
    pub title: String,
    pub description: String,
    pub tags: Vec<String>,
    /// "litematic" or "veloschem"
    pub format: String,
    pub author: String,
    pub downloads: i64,
}

fn community_get(url: &str) -> Result<ureq::http::Response<ureq::Body>> {
    let response = download::agent(Duration::from_secs(20)).get(url).header("User-Agent", USER_AGENT).call().context("Couldn't reach Velo")?;
    let status = response.status().as_u16();
    if status >= 400 {
        bail!("HTTP {status} from Velo");
    }
    Ok(response)
}

pub fn community(base: &str, query: &str) -> Result<Vec<Shared>> {
    let q = if query.trim().is_empty() { String::new() } else { format!("&q={}", modrinth::encode(query.trim())) };
    let body = community_get(&format!("{base}/v1/schematics?sort=hot&page=0{q}"))?.body_mut().with_config().limit(4 * 1024 * 1024).read_to_string()?;
    let json: serde_json::Value = serde_json::from_str(&body)?;
    Ok(serde_json::from_value(json.get("items").cloned().unwrap_or_default())?)
}

pub fn community_preview(base: &str, id: &str) -> Option<Vec<u8>> {
    community_get(&format!("{base}/v1/schematics/{}/preview", modrinth::encode(id))).ok()?.body_mut().with_config().limit(4 * 1024 * 1024).read_to_vec().ok()
}

/// Downloads one into `folder` under the name it was shared with (only a plain file name of the right kind is taken).
pub fn community_download(base: &str, shared: &Shared, folder: &Path) -> Result<()> {
    let mut response = community_get(&format!("{base}/v1/schematics/{}/file", modrinth::encode(&shared.id)))?;
    let extension = if shared.format == "litematic" { ".litematic" } else { ".veloschem" };
    let given = response.headers().get("X-Velo-File-Name").and_then(|v| v.to_str().ok()).unwrap_or(&shared.title).to_string();
    let stem: String = given.trim_end_matches(extension).chars().map(|c| if c.is_alphanumeric() || " ._-()".contains(c) { c } else { '_' }).take(80).collect();
    let stem = stem.trim_matches([' ', '.']);
    let name = format!("{}{extension}", if stem.is_empty() { &shared.id } else { stem });
    let bytes = response.body_mut().with_config().limit(32 * 1024 * 1024).read_to_vec()?;
    std::fs::create_dir_all(folder)?;
    std::fs::write(folder.join(name), bytes)?;
    Ok(())
}
