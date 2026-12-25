//! `doctor/ModScanner`, `doctor/VersionPredicate` and `doctor/ModRequirements`: what the jars in a mods folder say.

use serde_json::{Map, Value};
use std::collections::{BTreeSet, HashMap};
use std::io::{Cursor, Read, Seek};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, OnceLock};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Problem {
    None,
    NotAJar,
    Forge,
    NeoForge,
    QuiltOnly,
    NoMetadata,
}

#[derive(Clone, Debug)]
pub struct ModInfo {
    pub file: PathBuf,
    pub enabled: bool,
    pub id: Option<String>,
    pub name: Option<String>,
    pub version: Option<String>,
    pub environment: Option<String>,
    pub depends: Map<String, Value>,
    pub breaks: Map<String, Value>,
    pub conflicts: Map<String, Value>,
    pub provides: Vec<String>,
    pub mixin_configs: Vec<String>,
    pub packages: BTreeSet<String>,
    pub nested: Vec<ModInfo>,
    pub problem: Problem,
}

impl ModInfo {
    fn broken(file: &Path, enabled: bool, problem: Problem) -> ModInfo {
        ModInfo {
            file: file.to_path_buf(),
            enabled,
            id: None,
            name: None,
            version: None,
            environment: None,
            depends: Map::new(),
            breaks: Map::new(),
            conflicts: Map::new(),
            provides: Vec::new(),
            mixin_configs: Vec::new(),
            packages: BTreeSet::new(),
            nested: Vec::new(),
            problem,
        }
    }

    pub fn display_name(&self) -> String {
        match (&self.name, &self.id) {
            (Some(n), _) if !n.trim().is_empty() => n.clone(),
            (_, Some(id)) => id.clone(),
            _ => self.file.file_name().map(|f| f.to_string_lossy().into_owned()).unwrap_or_default(),
        }
    }

    /// Every id this jar makes available: its own, its "provides", and everything nested.
    pub fn all_ids(&self) -> Vec<String> {
        let mut out: Vec<String> = self.id.iter().cloned().collect();
        out.extend(self.provides.iter().cloned());
        for n in &self.nested {
            out.extend(n.all_ids());
        }
        let mut seen = std::collections::HashSet::new();
        out.retain(|id| seen.insert(id.clone()));
        out
    }
}

/// Gson's lenient reading: comments, trailing commas and raw control characters in strings are accepted.
pub fn lenient_json(text: &str) -> Option<Value> {
    let text = text.strip_prefix('\u{feff}').unwrap_or(text);
    if let Ok(value) = serde_json::from_str(text) {
        return Some(value);
    }
    let mut out = String::with_capacity(text.len());
    let mut chars = text.chars().peekable();
    let mut in_string = false;
    while let Some(c) = chars.next() {
        if in_string {
            match c {
                '\\' => {
                    out.push(c);
                    if let Some(next) = chars.next() {
                        out.push(next);
                    }
                }
                '"' => {
                    in_string = false;
                    out.push(c);
                }
                c if (c as u32) < 0x20 => out.push_str(&format!("\\u{:04x}", c as u32)),
                c => out.push(c),
            }
            continue;
        }
        match c {
            '"' => {
                in_string = true;
                out.push(c);
            }
            '/' if chars.peek() == Some(&'/') => {
                for next in chars.by_ref() {
                    if next == '\n' {
                        break;
                    }
                }
            }
            '/' if chars.peek() == Some(&'*') => {
                chars.next();
                let mut last = ' ';
                for next in chars.by_ref() {
                    if last == '*' && next == '/' {
                        break;
                    }
                    last = next;
                }
            }
            ']' | '}' => {
                let trimmed = out.trim_end().len();
                if out[..trimmed].ends_with(',') {
                    out.truncate(trimmed - 1);
                }
                out.push(c);
            }
            c => out.push(c),
        }
    }
    serde_json::from_str(&out).ok()
}

type Cache = Mutex<HashMap<PathBuf, (u64, std::time::SystemTime, Arc<ModInfo>)>>;

fn cache() -> &'static Cache {
    static CACHE: OnceLock<Cache> = OnceLock::new();
    CACHE.get_or_init(Default::default)
}

/// Every `.jar` and `.jar.disabled` in the folder, sorted by path.
pub fn scan(mods_dir: &Path) -> Vec<Arc<ModInfo>> {
    let mut files: Vec<PathBuf> = std::fs::read_dir(mods_dir)
        .into_iter()
        .flatten()
        .flatten()
        .map(|e| e.path())
        .filter(|p| p.is_file())
        .collect();
    files.sort();
    files
        .into_iter()
        .filter_map(|file| {
            let name = file.file_name()?.to_string_lossy().into_owned();
            let enabled = name.ends_with(".jar");
            (enabled || name.ends_with(".jar.disabled")).then(|| read_cached(&file, enabled))
        })
        .collect()
}

pub fn read_jar(file: &Path) -> Arc<ModInfo> {
    read_cached(file, true)
}

fn read_cached(file: &Path, enabled: bool) -> Arc<ModInfo> {
    let Ok(meta) = std::fs::metadata(file) else {
        return Arc::new(ModInfo::broken(file, enabled, Problem::NotAJar));
    };
    let stamp = (meta.len(), meta.modified().unwrap_or(std::time::SystemTime::UNIX_EPOCH));
    if let Some((size, modified, info)) = cache().lock().unwrap_or_else(|e| e.into_inner()).get(file) {
        if (*size, *modified) == stamp {
            return info.clone();
        }
    }
    let info = Arc::new(match std::fs::File::open(file) {
        Ok(f) => parse(file, enabled, std::io::BufReader::new(f), 0),
        Err(_) => ModInfo::broken(file, enabled, Problem::NotAJar),
    });
    cache().lock().unwrap_or_else(|e| e.into_inner()).insert(file.to_path_buf(), (stamp.0, stamp.1, info.clone()));
    info
}

fn entry_bytes<R: Read + Seek>(zip: &mut zip::ZipArchive<R>, name: &str) -> Option<Vec<u8>> {
    let mut entry = zip.by_name(name).ok()?;
    let mut bytes = Vec::new();
    entry.read_to_end(&mut bytes).ok()?;
    Some(bytes)
}

fn parse<R: Read + Seek>(file: &Path, enabled: bool, raw: R, depth: u32) -> ModInfo {
    let Ok(mut zip) = zip::ZipArchive::new(raw) else {
        return ModInfo::broken(file, enabled, Problem::NotAJar);
    };
    if zip.is_empty() {
        return ModInfo::broken(file, enabled, Problem::NotAJar);
    }
    let (mut forge, mut neoforge, mut quilt) = (false, false, false);
    let mut packages = BTreeSet::new();
    for name in zip.file_names() {
        match name {
            "META-INF/mods.toml" => forge = true,
            "META-INF/neoforge.mods.toml" => neoforge = true,
            "quilt.mod.json" => quilt = true,
            _ if name.ends_with(".class") && depth == 0 => {
                if let Some(last) = name.rfind('/').filter(|&i| i > 0) {
                    // three levels are enough to tell mods apart
                    packages.insert(name[..last].split('/').take(3).collect::<Vec<_>>().join("."));
                }
            }
            _ => {}
        }
    }
    let Some(fmj) = entry_bytes(&mut zip, "fabric.mod.json") else {
        let problem = if neoforge {
            Problem::NeoForge
        } else if forge {
            Problem::Forge
        } else if quilt {
            Problem::QuiltOnly
        } else {
            Problem::NoMetadata
        };
        return ModInfo::broken(file, enabled, problem);
    };
    let Some(Value::Object(json)) = lenient_json(&String::from_utf8_lossy(&fmj)) else {
        return ModInfo::broken(file, enabled, Problem::NoMetadata);
    };
    let mut info = ModInfo::broken(file, enabled, Problem::None);
    info.packages = packages;
    if let Some(jars) = json.get("jars").and_then(Value::as_array) {
        for jar in jars.iter().filter_map(|j| j.get("file").and_then(Value::as_str)) {
            if jar.starts_with("META-INF/jars/") && jar.ends_with(".jar") && depth < 3 {
                if let Some(bytes) = entry_bytes(&mut zip, jar) {
                    let child = parse(file, enabled, Cursor::new(bytes), depth + 1);
                    if child.id.is_some() {
                        info.nested.push(child);
                    }
                }
            }
        }
    }
    for m in json.get("mixins").and_then(Value::as_array).into_iter().flatten() {
        if let Some(name) = m.as_str().or_else(|| m.get("config").and_then(Value::as_str)) {
            info.mixin_configs.push(name.to_string());
        }
    }
    for p in json.get("provides").and_then(Value::as_array).into_iter().flatten() {
        if let Some(p) = p.as_str() {
            info.provides.push(p.to_string());
        }
    }
    let text = |key: &str| match json.get(key) {
        Some(Value::String(s)) => Some(s.clone()),
        Some(Value::Number(n)) => Some(n.to_string()),
        Some(Value::Bool(b)) => Some(b.to_string()),
        _ => None,
    };
    let object = |key: &str| json.get(key).and_then(Value::as_object).cloned().unwrap_or_default();
    info.id = text("id");
    info.name = text("name");
    info.version = text("version");
    info.environment = text("environment");
    info.depends = object("depends");
    info.breaks = object("breaks");
    info.conflicts = object("conflicts");
    info
}

// ---------------------------------------------------------------- version predicates

/// A fabric.mod.json requirement: a string, or an array of alternatives.
pub fn matches_requirement(requirement: &Value, version: &str) -> bool {
    match requirement {
        Value::Array(any) => any.is_empty() || any.iter().filter_map(Value::as_str).any(|r| matches(r, version)),
        Value::String(s) => matches(s, version),
        _ => true,
    }
}

pub fn matches(requirement: &str, version: &str) -> bool {
    if version == "*" {
        return true; // a version the planner only imagines
    }
    let r = requirement.trim();
    r.is_empty() || r == "*" || r.split_whitespace().all(|part| matches_one(part, version))
}

fn matches_one(part: &str, version: &str) -> bool {
    use std::cmp::Ordering::*;
    if let Some(base) = part.strip_prefix(">=") {
        return compare(version, base) != Less;
    }
    if let Some(base) = part.strip_prefix("<=") {
        return compare(version, base) != Greater;
    }
    if let Some(base) = part.strip_prefix('>') {
        return compare(version, base) == Greater;
    }
    if let Some(base) = part.strip_prefix('<') {
        return compare(version, base) == Less;
    }
    if let Some(base) = part.strip_prefix('=') {
        return compare(version, base) == Equal;
    }
    if let Some(base) = part.strip_prefix('~') {
        let (b, v) = (numbers(base), numbers(version));
        return compare(version, base) != Less && v.len() >= 2 && !b.is_empty() && v[0] == b[0] && (b.len() < 2 || v[1] == b[1]);
    }
    if let Some(base) = part.strip_prefix('^') {
        let (b, v) = (numbers(base), numbers(version));
        return compare(version, base) != Less && !v.is_empty() && !b.is_empty() && v[0] == b[0];
    }
    if part.contains(['x', 'X', '*']) {
        let have: Vec<&str> = core(version).split('.').collect();
        for (i, w) in part.split('.').enumerate() {
            if w.eq_ignore_ascii_case("x") || w == "*" {
                return true;
            }
            if have.get(i) != Some(&w) {
                return false;
            }
        }
        return true;
    }
    compare(version, part) == Equal || core(version) == core(part)
}

pub fn compare(a: &str, b: &str) -> std::cmp::Ordering {
    use std::cmp::Ordering::*;
    let (x, y) = (numbers(a), numbers(b));
    for i in 0..x.len().max(y.len()) {
        let order = x.get(i).unwrap_or(&0).cmp(y.get(i).unwrap_or(&0));
        if order != Equal {
            return order;
        }
    }
    let without_build = |v: &str| v.split('+').next().unwrap_or("").len();
    let pre_a = core(a).len() < without_build(a);
    let pre_b = core(b).len() < without_build(b);
    match (pre_a, pre_b) {
        (true, false) => Less,
        (false, true) => Greater,
        (true, true) => compare_pre(a, b),
        _ => Equal,
    }
}

fn compare_pre(a: &str, b: &str) -> std::cmp::Ordering {
    let x: Vec<&str> = pre(a).split('.').collect();
    let y: Vec<&str> = pre(b).split('.').collect();
    let digits = |s: &str| !s.is_empty() && s.len() <= 12 && s.bytes().all(|c| c.is_ascii_digit());
    for (p, q) in x.iter().zip(&y) {
        let order = if digits(p) && digits(q) {
            p.parse::<u64>().unwrap_or(0).cmp(&q.parse().unwrap_or(0))
        } else {
            p.to_lowercase().cmp(&q.to_lowercase())
        };
        if order.is_ne() {
            return order;
        }
    }
    x.len().cmp(&y.len())
}

fn pre(version: &str) -> &str {
    let v = version.trim().split('+').next().unwrap_or("");
    v.find('-').map_or("", |i| &v[i + 1..])
}

fn core(version: &str) -> &str {
    version.trim().split(['-', '+']).next().unwrap_or("")
}

fn numbers(version: &str) -> Vec<u64> {
    let mut out = Vec::new();
    for piece in core(version).split('.') {
        let digits: String = piece.chars().take_while(char::is_ascii_digit).take(12).collect();
        match digits.parse() {
            Ok(n) => out.push(n),
            Err(_) => break,
        }
    }
    out
}

// ---------------------------------------------------------------- requirements of a folder

fn collect<'a>(info: &'a ModInfo, key: &str, out: &mut Vec<&'a Value>) {
    if let Some(v) = info.depends.get(key) {
        out.push(v);
    }
    for inner in &info.nested {
        collect(inner, key, out);
    }
}

fn accepts(mods_dir: &Path, key: &str, version: &str) -> bool {
    scan(mods_dir).iter().filter(|m| m.enabled).all(|m| {
        let mut found = Vec::new();
        collect(m, key, &mut found);
        found.iter().all(|r| matches_requirement(r, version)) && !declares_broken(m, key, version)
    })
}

/// Whether `info` (or a mod inside it) says it cannot run with this version of `key`. Fabric refuses to start then, so
/// such a pair must never be put together: Sodium 0.9.4 `breaks` BetterBlockEntities up to 1.3.9, and looking only at
/// `depends` installed both (2026-12-08, every new 26.2 profile).
fn declares_broken(info: &ModInfo, key: &str, version: &str) -> bool {
    info.breaks.get(key).is_some_and(|range| matches_requirement(range, version)) || info.nested.iter().any(|n| declares_broken(n, key, version))
}

pub fn accepts_mod(mods_dir: &Path, mod_id: &str, version: &str) -> bool {
    accepts(mods_dir, mod_id, version)
}

pub fn accepts_java(mods_dir: &Path, feature: u32) -> bool {
    accepts(mods_dir, "java", &feature.to_string())
}

pub fn accepts_loader(mods_dir: &Path, version: &str) -> bool {
    accepts(mods_dir, "fabricloader", version)
}

/// Whether an enabled mod (other than the jar named `except`) depends on `mod_id`.
pub fn someone_depends(mods_dir: &Path, mod_id: &str, except: &str) -> bool {
    scan(mods_dir).iter().filter(|m| m.enabled && m.file.file_name().is_none_or(|f| f != except)).any(|m| {
        let mut found = Vec::new();
        collect(m, mod_id, &mut found);
        !found.is_empty()
    })
}

pub fn constrains(mods_dir: &Path, mod_id: &str) -> bool {
    scan(mods_dir).iter().filter(|m| m.enabled).any(|m| {
        let mut found = Vec::new();
        collect(m, mod_id, &mut found);
        !found.is_empty()
    })
}

pub fn version_of(jar: &Path) -> Option<String> {
    read_jar(jar).version.clone()
}

/// Whether the installed mods meet the requirements of `jar`.
pub fn requirements_met(jar: &Path, mods_dir: &Path) -> bool {
    let candidate = read_jar(jar);
    scan(mods_dir)
        .iter()
        .filter(|o| o.enabled && o.id.is_some() && o.id != candidate.id)
        .all(|other| {
            let id = other.id.as_deref().unwrap_or("");
            match (candidate.depends.get(id), &other.version) {
                (Some(range), Some(version)) if !matches_requirement(range, version) => false,
                (_, Some(version)) => !declares_broken(&candidate, id, version),
                _ => true,
            }
        })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn jar(dir: &Path, file: &str, json: &str) -> PathBuf {
        use std::io::Write;
        let path = dir.join(file);
        let mut zip = zip::ZipWriter::new(std::fs::File::create(&path).unwrap());
        zip.start_file("fabric.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
        zip.write_all(json.as_bytes()).unwrap();
        zip.finish().unwrap();
        path
    }

    #[test]
    fn a_mod_that_breaks_another_keeps_it_out() {
        let dir = std::env::temp_dir().join(format!("velo-breaks-{}", std::process::id()));
        let (mods, aside) = (dir.join("mods"), dir.join("aside"));
        std::fs::create_dir_all(&mods).unwrap();
        std::fs::create_dir_all(&aside).unwrap();
        jar(&mods, "sodium.jar", r#"{"id":"sodium","version":"0.9.4+mc26.2","breaks":{"betterblockentities":"<=1.3.9"}}"#);
        // Sodium says no to the old BetterBlockEntities, not to a newer one
        assert!(!accepts_mod(&mods, "betterblockentities", "1.3.9+mc26.2"));
        assert!(accepts_mod(&mods, "betterblockentities", "1.4.0+mc26.2"));
        // and the other way round: a candidate that breaks what is already there
        let candidate = jar(&aside, "other.jar", r#"{"id":"other","version":"1.0.0","breaks":{"sodium":">=0.9.4"}}"#);
        assert!(!requirements_met(&candidate, &mods));
        let fine = jar(&aside, "fine.jar", r#"{"id":"fine","version":"1.0.0","breaks":{"sodium":"<0.9.0"}}"#);
        assert!(requirements_met(&fine, &mods));
        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn predicates() {
        assert!(matches(">=0.19.3", "0.19.5"));
        assert!(matches("~0.8.0", "0.8.14+mc1.21.11"));
        assert!(!matches("~0.8.0", "0.9.0"));
        assert!(matches("1.21.x", "1.21.11"));
        assert!(!matches(">=1.0.0", "1.0.0-beta.1"));
        assert!(matches(">=1.0.0-beta.2 <2", "1.0.0-beta.10"));
        assert!(matches_requirement(&serde_json::json!(["0.8.x", "0.9.x"]), "0.9.1"));
    }

    #[test]
    fn lenient() {
        let v = lenient_json("{ // c\n \"a\": \"x\ny\", /* d */ \"b\": [1,2,], }").unwrap();
        assert_eq!(v["a"], "x\ny");
        assert_eq!(v["b"][1], 2);
    }
}
