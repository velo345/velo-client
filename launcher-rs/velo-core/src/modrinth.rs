//! `modrinth/ModrinthClient`.

use anyhow::{anyhow, bail, Result};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::collections::HashMap;
use std::time::Duration;

const API: &str = "https://api.modrinth.com/v2";
const USER_AGENT: &str = "VeloClientLauncher/1.0 (github.com/veloclient - contact via repo issues)";

#[derive(Clone, Debug, Default, Deserialize, Serialize)]
#[serde(default)]
pub struct FileHashes {
    pub sha1: Option<String>,
    pub sha512: Option<String>,
}

#[derive(Clone, Debug, Default, Deserialize, Serialize)]
#[serde(default)]
pub struct VersionFile {
    pub url: String,
    pub filename: String,
    pub hashes: Option<FileHashes>,
    pub primary: bool,
    pub size: i64,
}

impl VersionFile {
    pub fn sha1(&self) -> Option<&str> {
        self.hashes.as_ref()?.sha1.as_deref()
    }

    /// A jar with a plain file name (nothing that could leave the mods folder).
    pub fn is_plain_jar(&self) -> bool {
        self.filename.ends_with(".jar") && !self.filename.contains(['/', '\\'])
    }
}

#[derive(Clone, Debug, Default, Deserialize)]
#[serde(default)]
pub struct Dependency {
    pub version_id: Option<String>,
    pub project_id: Option<String>,
    pub dependency_type: Option<String>,
}

#[derive(Clone, Debug, Default, Deserialize)]
#[serde(default)]
pub struct ProjectVersion {
    pub id: String,
    pub project_id: String,
    pub version_number: Option<String>,
    pub name: Option<String>,
    pub game_versions: Option<Vec<String>>,
    pub loaders: Option<Vec<String>>,
    pub files: Vec<VersionFile>,
    pub date_published: Option<String>,
    pub dependencies: Option<Vec<Dependency>>,
    pub version_type: Option<String>,
    pub changelog: Option<String>,
}

impl ProjectVersion {
    pub fn primary_file(&self) -> Option<&VersionFile> {
        self.files.iter().find(|f| f.primary).or_else(|| self.files.first())
    }

    pub fn required_dependencies(&self) -> impl Iterator<Item = &Dependency> {
        self.dependencies.iter().flatten().filter(|d| d.dependency_type.as_deref() == Some("required"))
    }
}

#[derive(Clone, Debug, Default, Deserialize)]
#[serde(default)]
pub struct SearchHit {
    pub project_id: String,
    pub slug: String,
    pub title: String,
    pub description: String,
    pub author: String,
    pub icon_url: Option<String>,
    pub downloads: i64,
    pub project_type: String,
    pub display_categories: Option<Vec<String>>,
}

#[derive(Clone, Debug, Default, Deserialize)]
#[serde(default)]
pub struct GalleryImage {
    pub url: String,
    pub featured: bool,
    pub title: Option<String>,
    pub description: Option<String>,
}

#[derive(Clone, Debug, Default, Deserialize)]
#[serde(default)]
pub struct Project {
    pub id: String,
    pub slug: String,
    pub title: String,
    pub description: String,
    pub body: Option<String>,
    pub icon_url: Option<String>,
    pub downloads: i64,
    pub followers: i64,
    pub categories: Option<Vec<String>>,
    pub gallery: Option<Vec<GalleryImage>>,
}

/// `URLEncoder.encode` (form encoding: spaces become +).
pub fn encode(value: &str) -> String {
    let mut out = String::with_capacity(value.len());
    for b in value.bytes() {
        match b {
            b'a'..=b'z' | b'A'..=b'Z' | b'0'..=b'9' | b'.' | b'-' | b'*' | b'_' => out.push(b as char),
            b' ' => out.push('+'),
            _ => out.push_str(&format!("%{b:02X}")),
        }
    }
    out
}

/// One request, waiting out the rate limit up to three times.
fn send(url: &str, body: Option<&str>) -> Result<String> {
    let agent = crate::download::agent(Duration::from_secs(20));
    for attempt in 0.. {
        let mut response = match body {
            Some(body) => agent.post(url).header("User-Agent", USER_AGENT).header("Content-Type", "application/json").send(body),
            None => agent.get(url).header("User-Agent", USER_AGENT).call(),
        }
        .map_err(|e| anyhow!("Couldn't contact Modrinth: {e}"))?;
        let status = response.status().as_u16();
        if status == 429 && attempt < 3 {
            let wait = ["X-Ratelimit-Reset", "Retry-After"]
                .iter()
                .find_map(|h| response.headers().get(*h))
                .and_then(|v| v.to_str().ok())
                .map_or(5, |v| v.trim().parse::<u64>().unwrap_or(5));
            std::thread::sleep(Duration::from_secs(wait.clamp(1, 20)));
            continue;
        }
        if status >= 400 {
            bail!("HTTP {status} from Modrinth: {url}");
        }
        return Ok(response.body_mut().with_config().limit(64 * 1024 * 1024).read_to_string()?);
    }
    unreachable!("the loop returns")
}

fn get<T: serde::de::DeserializeOwned>(url: &str) -> Result<T> {
    Ok(serde_json::from_str(&send(url, None)?)?)
}

fn version_sensitive(kind: &str) -> bool {
    matches!(kind, "mod" | "modpack" | "datapack")
}

fn loader_sensitive(kind: &str) -> bool {
    matches!(kind, "mod" | "modpack")
}

/// The Modrinth loader of a profile on `game_version`: Ornithe on 1.8.9 / 1.9.4, Fabric everywhere else.
pub fn loader_for(game_version: &str) -> &'static str {
    crate::version::GameVersion::by_id(game_version).map_or("fabric", |g| g.modrinth_loader())
}

/// Callers that say "fabric" mean "this profile's loader": on an Ornithe version that is "ornithe" - a "fabric"
/// build there is made for another loader (VELO-240: ViaFabric "+legacy" crashed an Ornithe 1.8.9 profile).
fn effective_loader<'a>(loader: &'a str, game_version: Option<&str>) -> &'a str {
    match game_version {
        Some(game) if loader == "fabric" => loader_for(game),
        _ => loader,
    }
}

/// A build is installable on a `loader` profile only when it lists that loader (unknown loaders: as before). A
/// Legacy-Fabric-only build never is; multi-loader jars that also list it stay fine (Pylon and Ksyxis list
/// "legacy-fabric" next to "ornithe").
pub fn fits_loader(version: &ProjectVersion, loader: &str) -> bool {
    version.loaders.as_ref().is_none_or(|l| l.iter().any(|x| x == loader))
}

pub fn versions(project: &str, game_version: Option<&str>, kind: &str, loader: &str) -> Result<Vec<ProjectVersion>> {
    let loader = if kind == "mod" { effective_loader(loader, game_version) } else { loader };
    let mut url = format!("{API}/project/{}/version", encode(project));
    let mut params = Vec::new();
    if let Some(game) = game_version.filter(|_| version_sensitive(kind)) {
        params.push(format!("game_versions={}", encode(&format!("[\"{game}\"]"))));
    }
    if loader_sensitive(kind) {
        params.push(format!("loaders={}", encode(&format!("[\"{loader}\"]"))));
    }
    if !params.is_empty() {
        url.push('?');
        url.push_str(&params.join("&"));
    }
    let all: Vec<ProjectVersion> = get(&url)?;
    Ok(if loader_sensitive(kind) { all.into_iter().filter(|v| fits_loader(v, loader)).collect() } else { all })
}

/// The update a row offers for what's installed, out of a project's `versions` (as [`versions`] returned them): the
/// newest build for this profile, unless that is what's installed. Mods come filtered by game version and loader
/// already. Packs and shaders come unfiltered, so here only builds that list `game_version` count, on a loader the
/// installed build has too (an Iris pack never becomes a Canvas one), and never one older than the installed build.
pub fn update_for(versions: &[ProjectVersion], kind: &str, game_version: &str, installed_id: Option<&str>) -> Option<ProjectVersion> {
    let installed = installed_id.and_then(|id| versions.iter().find(|v| v.id == id));
    let fits = |v: &&ProjectVersion| {
        if version_sensitive(kind) {
            return true;
        }
        let game = v.game_versions.as_ref().is_some_and(|g| g.iter().any(|x| x == game_version));
        let loader = match (installed.and_then(|i| i.loaders.as_ref()), v.loaders.as_ref()) {
            (Some(mine), Some(theirs)) if !mine.is_empty() => theirs.iter().any(|l| mine.contains(l)),
            _ => true,
        };
        game && loader
    };
    let newest = versions.iter().filter(fits).max_by(|a, b| a.date_published.cmp(&b.date_published))?;
    if Some(newest.id.as_str()) == installed_id || installed.is_some_and(|i| i.date_published >= newest.date_published) {
        return None;
    }
    Some(newest.clone())
}

pub struct SearchResult {
    pub hits: Vec<SearchHit>,
    pub total: i64,
}

pub fn search(query: &str, kind: &str, game_version: Option<&str>, sort: &str, offset: usize, limit: usize) -> Result<SearchResult> {
    let mut facets = vec![vec![format!("project_type:{kind}")]];
    if let Some(game) = game_version.filter(|_| version_sensitive(kind)) {
        facets.push(vec![format!("versions:{game}")]);
    }
    if loader_sensitive(kind) {
        facets.push(vec!["categories:fabric".into()]);
    }
    let url = format!(
        "{API}/search?query={}&facets={}&index={}&offset={offset}&limit={limit}",
        encode(query),
        encode(&serde_json::to_string(&facets)?),
        encode(sort)
    );
    let response: Value = get(&url)?;
    let hits: Vec<SearchHit> = serde_json::from_value(response["hits"].clone())?;
    let total = response["total_hits"].as_i64().unwrap_or(hits.len() as i64);
    Ok(SearchResult { hits, total })
}

pub fn version(id: &str) -> Option<ProjectVersion> {
    get(&format!("{API}/version/{}", encode(id))).ok()
}

pub fn version_by_sha1(sha1: &str) -> Option<ProjectVersion> {
    get(&format!("{API}/version_file/{}?algorithm=sha1", encode(sha1))).ok()
}

pub fn project(id: &str) -> Option<Project> {
    get(&format!("{API}/project/{}", encode(id))).ok()
}

pub fn versions_by_sha1(sha1s: &[String]) -> Result<HashMap<String, ProjectVersion>> {
    if sha1s.is_empty() {
        return Ok(HashMap::new());
    }
    let body = json!({"hashes": sha1s, "algorithm": "sha1"}).to_string();
    Ok(serde_json::from_str(&send(&format!("{API}/version_files"), Some(&body))?)?)
}

pub fn latest_for_files(sha1s: &[String], loader: &str, game_version: &str) -> Result<HashMap<String, ProjectVersion>> {
    if sha1s.is_empty() {
        return Ok(HashMap::new());
    }
    let loader = effective_loader(loader, Some(game_version));
    let body = json!({"hashes": sha1s, "algorithm": "sha1", "loaders": [loader], "game_versions": [game_version]}).to_string();
    let mut latest: HashMap<String, ProjectVersion> = serde_json::from_str(&send(&format!("{API}/version_files/update"), Some(&body))?)?;
    latest.retain(|_, v| fits_loader(v, loader));
    Ok(latest)
}

pub fn projects(ids: &[String]) -> Result<Vec<Project>> {
    let mut out = Vec::new();
    for part in ids.chunks(100) {
        out.extend(get::<Vec<Project>>(&format!("{API}/projects?ids={}", encode(&serde_json::to_string(part)?)))?);
    }
    Ok(out)
}

/// The project owner's user name, else the first member's; empty when unknown.
pub fn owner(project: &str) -> String {
    // `OWNERS.computeIfAbsent`: cached per project, an unknown owner ("") too
    static OWNERS: std::sync::Mutex<Option<HashMap<String, String>>> = std::sync::Mutex::new(None);
    if project.trim().is_empty() {
        return String::new();
    }
    if let Some(known) = OWNERS.lock().unwrap_or_else(|e| e.into_inner()).as_ref().and_then(|m| m.get(project)) {
        return known.clone();
    }
    let found = fetch_owner(project);
    OWNERS.lock().unwrap_or_else(|e| e.into_inner()).get_or_insert_with(HashMap::new).insert(project.to_string(), found.clone());
    found
}

fn fetch_owner(project: &str) -> String {
    let Ok(members) = get::<Vec<Value>>(&format!("{API}/project/{}/members", encode(project))) else {
        return String::new();
    };
    let name = |m: &Value| m["user"]["username"].as_str().unwrap_or("").to_string();
    members
        .iter()
        .find(|m| m["role"].as_str().is_some_and(|r| r.eq_ignore_ascii_case("owner")))
        .or_else(|| members.first())
        .map(name)
        .unwrap_or_default()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn v(id: &str, date: &str, games: &[&str], loaders: &[&str]) -> ProjectVersion {
        ProjectVersion {
            id: id.into(),
            date_published: Some(date.into()),
            game_versions: Some(games.iter().map(|g| g.to_string()).collect()),
            loaders: Some(loaders.iter().map(|l| l.to_string()).collect()),
            ..Default::default()
        }
    }

    #[test]
    fn pack_update_is_the_newest_build_for_the_profiles_version() {
        let all = [
            v("a", "2026-01-01", &["1.21.11"], &["minecraft"]),
            v("b", "2026-02-01", &["1.21.11"], &["minecraft"]),
            v("c", "2026-03-01", &["26.2"], &["minecraft"]),
        ];
        assert_eq!(update_for(&all, "resourcepack", "1.21.11", Some("a")).map(|v| v.id), Some("b".into()));
        assert_eq!(update_for(&all, "resourcepack", "1.21.11", Some("b")).map(|v| v.id), None);
        // a newer build picked by hand is never "updated" back
        assert_eq!(update_for(&all, "resourcepack", "1.21.11", Some("c")).map(|v| v.id), None);
        assert_eq!(update_for(&all, "resourcepack", "26.2", Some("a")).map(|v| v.id), Some("c".into()));
        // nothing made for this version: left alone
        assert_eq!(update_for(&all, "resourcepack", "1.8.9", Some("a")).map(|v| v.id), None);
    }

    #[test]
    fn shader_update_stays_on_the_installed_loader() {
        let all = [
            v("iris1", "2026-01-01", &["1.21.11"], &["iris", "optifine"]),
            v("canvas", "2026-03-01", &["1.21.11"], &["canvas"]),
            v("iris2", "2026-02-01", &["1.21.11"], &["iris"]),
        ];
        assert_eq!(update_for(&all, "shader", "1.21.11", Some("iris1")).map(|v| v.id), Some("iris2".into()));
        // an installed build the list doesn't know: any loader
        assert_eq!(update_for(&all, "shader", "1.21.11", Some("gone")).map(|v| v.id), Some("canvas".into()));
    }

    #[test]
    fn mod_update_is_the_newest_of_the_filtered_list() {
        // the mod list arrives filtered by the API: its game_versions aren't looked at again
        let all = [v("a", "2026-01-01", &["1.21.10"], &["fabric"]), v("b", "2026-02-01", &["1.21.10"], &["fabric"])];
        assert_eq!(update_for(&all, "mod", "1.21.11", Some("a")).map(|v| v.id), Some("b".into()));
        assert_eq!(update_for(&all, "mod", "1.21.11", Some("b")).map(|v| v.id), None);
        assert_eq!(update_for(&all, "mod", "1.21.11", None).map(|v| v.id), Some("b".into()));
        assert_eq!(update_for(&[], "mod", "1.21.11", Some("a")).map(|v| v.id), None);
    }
}
