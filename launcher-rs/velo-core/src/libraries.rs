//! `launch/LibraryResolver`.

use crate::env::Env;
use crate::rules;
use indexmap::IndexMap;
use serde_json::Value;
use std::collections::HashSet;
use std::path::PathBuf;

#[derive(Clone, Debug)]
pub struct Library {
    pub path: PathBuf,
    pub url: String,
    pub sha1: Option<String>,
    pub size: i64,
}

/// Merged in priority order: the first `group:artifact[:classifier]` wins.
pub fn resolve(env: &Env, sources: &[&[Value]]) -> Vec<Library> {
    let mut found: IndexMap<String, Library> = IndexMap::new();
    let none = HashSet::new();
    for library in sources.iter().flat_map(|s| s.iter()) {
        if !rules::is_allowed(library.get("rules"), &none) {
            continue;
        }
        let Some(name) = library["name"].as_str() else {
            continue;
        };
        // natives-only (LWJGL 2): no class jar, the natives step unpacks them
        if library.get("natives").is_some() && library.pointer("/downloads/artifact").is_none() {
            continue;
        }
        let parts: Vec<&str> = name.split(':').collect();
        let key = match parts.len() {
            n if n >= 4 => format!("{}:{}:{}", parts[0], parts[1], parts[3]),
            n if n >= 2 => format!("{}:{}", parts[0], parts[1]),
            _ => name.to_string(),
        };
        if found.contains_key(&key) {
            continue;
        }
        if let Some(library) = one(env, library, &parts) {
            found.insert(key, library);
        }
    }
    found.into_values().collect()
}

fn one(env: &Env, library: &Value, parts: &[&str]) -> Option<Library> {
    let sha1 = |v: &Value| v["sha1"].as_str().map(str::to_string);
    let size = |v: &Value| v["size"].as_i64().unwrap_or(-1);
    if let Some(artifact) = library.pointer("/downloads/artifact") {
        return Some(Library {
            path: env.libraries().join(artifact["path"].as_str()?),
            url: artifact["url"].as_str()?.to_string(),
            sha1: sha1(artifact),
            size: size(artifact),
        });
    }
    // Fabric style: a maven coordinate and a repository url
    let relative = maven_path(parts)?;
    let mut base = library["url"].as_str().unwrap_or("https://maven.fabricmc.net/").to_string();
    if !base.ends_with('/') {
        base.push('/');
    }
    Some(Library { path: env.libraries().join(&relative), url: format!("{base}{relative}"), sha1: sha1(library), size: size(library) })
}

fn maven_path(parts: &[&str]) -> Option<String> {
    let (group, artifact, version) = (parts.first()?.replace('.', "/"), parts.get(1)?, parts.get(2)?);
    let classifier = parts.get(3).map(|c| format!("-{c}")).unwrap_or_default();
    Some(format!("{group}/{artifact}/{version}/{artifact}-{version}{classifier}.jar"))
}
